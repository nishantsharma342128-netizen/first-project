package com.friday.assistant.core.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gemini Live streaming transcription. Audio is captured locally at 16 kHz PCM,
 * streamed over TLS, and transcript callbacks are routed through KAREN's normal command pipeline.
 */
object GeminiLiveTranscriber {
    interface Listener {
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(message: String)
    }

    private const val MODEL = "gemini-3.5-transcribe-live"
    private const val RATE = 16000
    private const val CHUNK = 3200
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    @Volatile private var active: Session? = null

    private class Session(val listener: Listener) {
        val running = AtomicBoolean(true)
        val setup = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        val transcript = StringBuilder()
        @Volatile var socket: WebSocket? = null
        @Volatile var recorder: AudioRecord? = null
        @Volatile var lastTextAt = System.currentTimeMillis()
    }

    fun start(context: Context, apiKey: String, listener: Listener): Boolean {
        if (apiKey.isBlank()) return false
        stop()
        val s = Session(listener)
        active = s
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=" +
            URLEncoder.encode(apiKey.trim(), "UTF-8")
        val request = Request.Builder().url(url).build()
        s.socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = JSONObject().put("setup", JSONObject()
                    .put("model", "models/$MODEL")
                    .put("generationConfig", JSONObject().put("responseModalities", org.json.JSONArray().put("TEXT")))
                    .put("inputAudioTranscription", JSONObject()))
                webSocket.send(setup.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (active !== s || s.finished.get()) return
                runCatching {
                    val json = JSONObject(text)
                    if (json.has("setupComplete")) {
                        s.setup.set(true)
                        startMic(s)
                        return
                    }
                    val content = json.optJSONObject("serverContent") ?: return
                    val transcript = content.optJSONObject("inputTranscription")
                    val interim = content.optJSONObject("interimInputTranscription")
                    val value = transcript?.optString("text").orEmpty().ifBlank { interim?.optString("text").orEmpty() }
                    if (value.isNotBlank()) {
                        synchronized(s.transcript) {
                            if (transcript != null) s.transcript.append(value)
                            else {
                                // Interim text is surfaced but not accumulated, avoiding duplicated hypotheses.
                            }
                            s.lastTextAt = System.currentTimeMillis()
                        }
                        post { listener.onPartial(if (transcript != null) s.transcript.toString().trim() else value) }
                    }
                    if (content.optBoolean("turnComplete") || transcript?.optBoolean("finished") == true) finish(s)
                    if (json.has("error")) fail(s, "Gemini Live rejected the session.")
                }.onFailure { fail(s, "Could not parse Gemini Live response.") }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                fail(s, "Gemini Live connection failed: " + (t.message ?: "network error"))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!s.finished.get()) finish(s)
            }
        })
        main.postDelayed({
            if (active === s && !s.setup.get()) fail(s, "Gemini Live setup timed out. Check API key and internet.")
        }, 12000L)
        return true
    }

    @SuppressLint("MissingPermission")
    private fun startMic(s: Session) {
        try {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) { fail(s, "Microphone is unavailable."); return }
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, CHUNK * 4))
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release(); fail(s, "Microphone is busy."); return
            }
            s.recorder = rec
            rec.startRecording()
            Thread({
                val bytes = ByteArray(CHUNK)
                while (s.running.get() && !s.finished.get()) {
                    val n = rec.read(bytes, 0, bytes.size)
                    if (n < 0) { fail(s, "Microphone stream stopped."); break }
                    if (n == 0) continue
                    val encoded = Base64.encodeToString(bytes, 0, n, Base64.NO_WRAP)
                    val audio = JSONObject().put("mimeType", "audio/pcm;rate=$RATE").put("data", encoded)
                    if (s.socket?.send(JSONObject().put("realtimeInput", JSONObject().put("audio", audio)).toString()) != true) {
                        fail(s, "Gemini Live socket closed."); break
                    }
                }
            }, "karen-gemini-live-mic").apply { isDaemon = true; start() }
            Thread({
                while (s.running.get() && !s.finished.get()) {
                    Thread.sleep(250)
                    val hasText = synchronized(s.transcript) { s.transcript.isNotBlank() }
                    if (hasText && System.currentTimeMillis() - s.lastTextAt > 1800L) { finish(s); break }
                }
            }, "karen-gemini-live-watch").apply { isDaemon = true; start() }
        } catch (e: Throwable) {
            fail(s, e.message ?: "Unable to start microphone.")
        }
    }

    fun stop() {
        val s = active ?: return
        active = null
        s.running.set(false)
        s.finished.set(true)
        teardown(s)
    }

    private fun finish(s: Session) {
        if (!s.finished.compareAndSet(false, true)) return
        s.running.set(false)
        if (active === s) active = null
        val result = synchronized(s.transcript) { s.transcript.toString().trim() }
        teardown(s)
        post { if (result.isNotBlank()) s.listener.onFinal(result) else s.listener.onError("No speech detected.") }
    }

    private fun fail(s: Session, message: String) {
        if (!s.finished.compareAndSet(false, true)) return
        s.running.set(false)
        if (active === s) active = null
        teardown(s)
        post { s.listener.onError(message) }
    }

    private fun teardown(s: Session) {
        runCatching { s.recorder?.stop() }
        runCatching { s.recorder?.release() }
        s.recorder = null
        runCatching { s.socket?.close(1000, "complete") }
        s.socket = null
    }

    private fun post(block: () -> Unit) { main.post(block) }
}
