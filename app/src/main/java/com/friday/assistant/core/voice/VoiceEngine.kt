package com.friday.assistant.core.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.friday.assistant.data.preferences.FridayPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

enum class VoiceState {
    IDLE,
    LISTENING,
    WAKE_STANDBY,
    SPEAKING,
    ERROR
}

/**
 * Full-duplex Voice Engine supporting Text-to-Speech personas, multi-locale SpeechRecognizer
 * (English, Hindi, Hinglish), barge-in interruption, continuous conversation, and wake-word loop.
 */
class VoiceEngine(
    private val context: Context,
    private val preferences: FridayPreferences
) : TextToSpeech.OnInitListener {

    interface VoiceCallback {
        fun onTranscript(text: String, isFinal: Boolean)
        fun onWakeWordDetected(phrase: String)
        fun onVoiceError(message: String)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var callback: VoiceCallback? = null
    private var wakeModeActive = false
    private var continuousModeRequested = false

    private val _state = MutableStateFlow(VoiceState.IDLE)
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    init {
        tts = TextToSpeech(context.applicationContext, this)
    }

    fun setCallback(cb: VoiceCallback?) {
        callback = cb
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _state.value = VoiceState.SPEAKING
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        if (_state.value == VoiceState.SPEAKING) {
                            _state.value = VoiceState.IDLE
                        }
                        if (continuousModeRequested) {
                            startListening(wakeStandby = false)
                        } else if (wakeModeActive) {
                            startListening(wakeStandby = true)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        _state.value = VoiceState.IDLE
                    }
                }
            })
        }
    }

    fun speak(text: String, languageCode: String? = null) {
        val clean = text.replace(Regex("[*#`_]"), " ").trim()
        if (clean.isEmpty() || !ttsReady) return

        scope.launch {
            val settings = preferences.current()
            if (!settings.voiceOutputEnabled) return@launch

            val locale = when {
                languageCode != null -> Locale.forLanguageTag(languageCode)
                containsDevanagari(clean) -> Locale("hi", "IN")
                settings.languageMode == "HINDI" -> Locale("hi", "IN")
                settings.voiceStyle == "MALE_DEEP" -> Locale.UK
                else -> Locale("en", "IN")
            }

            tts?.language = locale
            tts?.setPitch(settings.voicePitch)
            tts?.setSpeechRate(settings.voiceRate)

            // Barge-in readiness: stop recognizer before TTS or keep listening only if headset
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        }
    }

    fun bargeInStopSpeaking() {
        if (tts?.isSpeaking == true) {
            tts?.stop()
        }
        if (_state.value == VoiceState.SPEAKING) {
            _state.value = VoiceState.IDLE
        }
    }

    fun startListening(wakeStandby: Boolean = false, continuous: Boolean = false) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _state.value = VoiceState.ERROR
                callback?.onVoiceError("On-device/Google SpeechRecognizer is not available on this device.")
                return@post
            }

            bargeInStopSpeaking()
            wakeModeActive = wakeStandby
            continuousModeRequested = continuous

            destroyRecognizer()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            speechRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.value = if (wakeStandby) VoiceState.WAKE_STANDBY else VoiceState.LISTENING
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    _rmsLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    _rmsLevel.value = 0f
                    if (wakeModeActive && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                        mainHandler.postDelayed({
                            if (wakeModeActive) startListening(wakeStandby = true, continuous = false)
                        }, 350)
                    } else {
                        _state.value = VoiceState.IDLE
                        if (error != SpeechRecognizer.ERROR_CLIENT && error != SpeechRecognizer.ERROR_NO_MATCH) {
                            callback?.onVoiceError("Speech recognition error code: $error")
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    _rmsLevel.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val best = matches.firstOrNull().orEmpty().trim()
                    if (best.isEmpty()) {
                        _state.value = VoiceState.IDLE
                        if (wakeModeActive) startListening(wakeStandby = true)
                        return
                    }

                    if (wakeStandby) {
                        scope.launch {
                            val wakePhrase = preferences.current().wakeWordPhrase.lowercase()
                            val lower = best.lowercase()
                            if (lower.contains(wakePhrase) || lower.contains("friday") || lower.contains("jarvis") || lower.contains("isha")) {
                                callback?.onWakeWordDetected(best)
                                _state.value = VoiceState.IDLE
                            } else if (wakeModeActive) {
                                startListening(wakeStandby = true)
                            }
                        }
                    } else {
                        _state.value = VoiceState.IDLE
                        callback?.onTranscript(best, isFinal = true)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (wakeStandby) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) {
                        callback?.onTranscript(partial, isFinal = false)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            scope.launch {
                val settings = preferences.current()
                val localeTag = when (settings.languageMode) {
                    "HINDI" -> "hi-IN"
                    "ENGLISH" -> "en-US"
                    else -> "en-IN"
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, !wakeStandby)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }
                recognizer.startListening(intent)
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            wakeModeActive = false
            continuousModeRequested = false
            destroyRecognizer()
            _rmsLevel.value = 0f
            if (_state.value != VoiceState.SPEAKING) {
                _state.value = VoiceState.IDLE
            }
        }
    }

    fun shutdown() {
        stopListening()
        bargeInStopSpeaking()
        tts?.shutdown()
        tts = null
    }

    private fun destroyRecognizer() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun containsDevanagari(text: String): Boolean {
        return text.any { it in '\u0900'..'\u097F' }
    }
}
