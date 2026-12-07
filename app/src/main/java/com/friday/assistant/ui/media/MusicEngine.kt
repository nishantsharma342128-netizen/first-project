package com.friday.assistant.ui.media

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.friday.assistant.FridayApplication
import com.friday.assistant.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import kotlin.random.Random

data class KarenTrack(
    val id: String,
    val title: String,
    val artist: String,
    val url: String,
    val license: String = "Open license metadata",
    val artwork: String = ""
) {
    fun json() = JSONObject().put("id", id).put("title", title).put("artist", artist)
        .put("url", url).put("license", license).put("artwork", artwork)
    companion object {
        fun from(o: JSONObject) = KarenTrack(
            o.optString("id"), o.optString("title"), o.optString("artist"),
            o.optString("url"), o.optString("license"), o.optString("artwork")
        )
    }
}

object KarenMusicStore {
    private const val PREF = "karen_music_library"
    private fun prefs(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    fun queue(c: Context): List<KarenTrack> = runCatching {
        val a = JSONArray(prefs(c).getString("queue", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(KarenTrack::from) }
    }.getOrDefault(emptyList())
    fun saveQueue(c: Context, tracks: List<KarenTrack>, index: Int) {
        prefs(c).edit().putString("queue", JSONArray().apply { tracks.forEach { put(it.json()) } }.toString())
            .putInt("index", index.coerceIn(0, (tracks.size - 1).coerceAtLeast(0))).apply()
    }
    fun index(c: Context) = prefs(c).getInt("index", 0)
    fun setIndex(c: Context, i: Int) { prefs(c).edit().putInt("index", i).apply() }
    fun favourites(c: Context): List<KarenTrack> = readList(c, "favourites")
    fun history(c: Context): List<KarenTrack> = readList(c, "history")
    private fun readList(c: Context, key: String): List<KarenTrack> = runCatching {
        val a = JSONArray(prefs(c).getString(key, "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(KarenTrack::from) }
    }.getOrDefault(emptyList())
    private fun writeList(c: Context, key: String, list: List<KarenTrack>) {
        prefs(c).edit().putString(key, JSONArray().apply { list.forEach { put(it.json()) } }.toString()).apply()
    }
    fun toggleFavourite(c: Context, track: KarenTrack): Boolean {
        val old = favourites(c).toMutableList()
        val exists = old.any { it.id == track.id }
        if (exists) old.removeAll { it.id == track.id } else old.add(0, track)
        writeList(c, "favourites", old.take(300))
        return !exists
    }
    fun remember(c: Context, track: KarenTrack) {
        writeList(c, "history", (listOf(track) + history(c).filterNot { it.id == track.id }).take(100))
    }
    fun isFavourite(c: Context, track: KarenTrack) = favourites(c).any { it.id == track.id }
    fun disliked(c: Context): List<KarenTrack> = readList(c, "disliked")
    fun isDisliked(c: Context, track: KarenTrack) = disliked(c).any { it.id == track.id }
    fun dislike(c: Context, track: KarenTrack) {
        writeList(c, "disliked", (listOf(track) + disliked(c).filterNot { it.id == track.id }).take(300))
        writeList(c, "favourites", favourites(c).filterNot { it.id == track.id })
    }
    fun shuffle(c: Context) = prefs(c).getBoolean("shuffle", false)
    fun setShuffle(c: Context, value: Boolean) { prefs(c).edit().putBoolean("shuffle", value).apply() }
    fun repeat(c: Context) = prefs(c).getInt("repeat", 0) // 0 off, 1 all, 2 one
    fun setRepeat(c: Context, value: Int) { prefs(c).edit().putInt("repeat", value.coerceIn(0, 2)).apply() }
}

class MusicEngineService : Service() {
    private var player: MediaPlayer? = null
    private var queue: List<KarenTrack> = emptyList()
    private var index = 0
    private var isPrepared = false
    private var isPlaying = false
    private var vibeSeed: KarenTrack? = null
    @Volatile private var refillInProgress = false
    private var queueGeneration = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private val progressTicker = object : Runnable {
        override fun run() {
            if (isPlaying) {
                updateNotification()
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }
    private val binder = LocalBinder()

    private fun startProgressTicker() {
        mainHandler.removeCallbacks(progressTicker)
        mainHandler.postDelayed(progressTicker, 1000L)
    }

    private fun stopProgressTicker() {
        mainHandler.removeCallbacks(progressTicker)
    }

    inner class LocalBinder : Binder() { fun service() = this@MusicEngineService }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        live = this
        queue = KarenMusicStore.queue(this)
        index = KarenMusicStore.index(this)
        vibeSeed = queue.getOrNull(index) ?: queue.firstOrNull()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: ACTION_TOGGLE) {
            ACTION_PLAY -> {
                val encoded = intent?.getStringExtra(EXTRA_TRACK)
                if (!encoded.isNullOrBlank()) {
                    val track = runCatching { KarenTrack.from(JSONObject(encoded)) }.getOrNull()
                    if (track != null) {
                        queue = KarenMusicStore.queue(this).ifEmpty { listOf(track) }
                        index = queue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
                        KarenMusicStore.setIndex(this, index)
                        vibeSeed = current()
                        queueGeneration++
                        refillInProgress = false
                        playCurrent()
                    }
                } else {
                    queue = KarenMusicStore.queue(this)
                    index = KarenMusicStore.index(this)
                    vibeSeed = current()
                    if (queue.isNotEmpty()) playCurrent()
                }
            }
            ACTION_PAUSE -> pause()
            ACTION_TOGGLE -> if (isPlaying) pause() else resume()
            ACTION_NEXT -> next()
            ACTION_PREVIOUS -> previous()
            ACTION_STOP -> stopPlayback()
        }
        return START_STICKY
    }

    private fun current() = queue.getOrNull(index)
    private fun playCurrent() {
        val track = current() ?: return
        releasePlayer()
        KarenMusicStore.setIndex(this, index)
        KarenMusicStore.remember(this, track)
        startForeground(NOTIFICATION_ID, notification(track, false, "Loading…"))
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            setOnPreparedListener {
                isPrepared = true
                it.start()
                this@MusicEngineService.isPlaying = true
                updateNotification()
                startProgressTicker()
                listeners.toList().forEach { callback -> runCatching { callback() } }
            }
            setOnCompletionListener { next() }
            setOnErrorListener { _, what, extra ->
                this@MusicEngineService.isPlaying = false
                updateNotification("Playback error $what/$extra")
                listeners.toList().forEach { callback -> runCatching { callback() } }
                true
            }
            runCatching {
                if (track.url.startsWith("content://")) setDataSource(this@MusicEngineService, Uri.parse(track.url))
                else setDataSource(track.url)
                prepareAsync()
            }.onFailure {
                updateNotification("Could not open this stream")
            }
        }
        listeners.toList().forEach { callback -> runCatching { callback() } }
        maybeRefillSameVibe()
    }

    private fun maybeRefillSameVibe() {
        if (KarenMusicStore.repeat(this) != 0 || queue.isEmpty() || queue.size - index - 1 > 2 || refillInProgress) return
        val seed = vibeSeed ?: current() ?: return
        val generation = queueGeneration
        val seedId = seed.id
        val excluded = (queue + KarenMusicStore.history(this) + KarenMusicStore.disliked(this)).map { it.id }.toSet()
        refillInProgress = true
        Thread {
            val additions = KarenArchiveMusicSource.discoverSimilar(seed, excluded, 8)
            mainHandler.post {
                refillInProgress = false
                if (generation != queueGeneration || vibeSeed?.id != seedId) return@post
                val known = queue.map { it.id }.toSet()
                val fresh = additions.filterNot { it.id in known }
                if (fresh.isNotEmpty()) {
                    queue = queue + fresh
                    KarenMusicStore.saveQueue(this, queue, index)
                    updateNotification("Added ${fresh.size} similar tracks")
                    notifyChanged()
                }
            }
        }.start()
    }

    fun pause() {
        if (isPrepared && player?.isPlaying == true) player?.pause()
        isPlaying = false
        stopProgressTicker()
        updateNotification()
        notifyChanged()
    }

    fun resume() {
        if (player == null) { playCurrent(); return }
        if (isPrepared) { runCatching { player?.start() }; isPlaying = true; updateNotification(); startProgressTicker(); notifyChanged() }
    }

    fun next() {
        if (queue.isEmpty()) return
        val repeat = KarenMusicStore.repeat(this)
        if (repeat == 2) { player?.seekTo(0); if (!isPlaying) resume(); return }
        val shuffle = KarenMusicStore.shuffle(this)
        val nextIndex = if (shuffle && queue.size > 1) {
            (queue.indices.filter { it != index }).random()
        } else index + 1
        if (nextIndex >= queue.size) {
            if (repeat == 1) index = 0 else { stopPlayback(); return }
        } else index = nextIndex
        playCurrent()
    }

    fun previous() {
        if (queue.isEmpty()) return
        if ((player?.currentPosition ?: 0) > 5000) { player?.seekTo(0); return }
        index = if (index > 0) index - 1 else if (KarenMusicStore.repeat(this) == 1) queue.lastIndex else 0
        playCurrent()
    }

    fun seekTo(ms: Int) { if (isPrepared) runCatching { player?.seekTo(ms.coerceAtLeast(0)) } }
    fun position() = if (isPrepared) runCatching { player?.currentPosition ?: 0 }.getOrDefault(0) else 0
    fun duration() = if (isPrepared) runCatching { player?.duration ?: 0 }.getOrDefault(0) else 0
    fun playing() = isPlaying
    fun track() = current()
    fun tracks() = queue

    fun setQueue(tracks: List<KarenTrack>, startIndex: Int = 0, autoplay: Boolean = true) {
        queue = tracks
        index = startIndex.coerceIn(0, (tracks.size - 1).coerceAtLeast(0))
        vibeSeed = queue.getOrNull(index)
        queueGeneration++
        refillInProgress = false
        KarenMusicStore.saveQueue(this, queue, index)
        if (autoplay) playCurrent() else notifyChanged()
    }

    private fun stopPlayback() {
        stopProgressTicker()
        releasePlayer()
        isPlaying = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        notifyChanged()
    }

    private fun releasePlayer() {
        isPrepared = false
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    private fun notification(track: KarenTrack, playing: Boolean, sub: String = "") =
        NotificationCompat.Builder(this, FridayApplication.CHANNEL_MEDIA)
            .setSmallIcon(R.drawable.ic_friday_orb)
            .setContentTitle(track.title)
            .setContentText(if (sub.isNotBlank()) sub else track.artist.ifBlank { "KAREN Music" })
            .setOnlyAlertOnce(true).setOngoing(playing)
            .setProgress(1000, if (duration() > 0) (position().toLong() * 1000L / duration().toLong()).toInt().coerceIn(0, 1000) else 0, duration() <= 0)
            .addAction(0, "Previous", actionIntent(ACTION_PREVIOUS, 31))
            .addAction(0, if (playing) "Pause" else "Play", actionIntent(ACTION_TOGGLE, 32))
            .addAction(0, "Next", actionIntent(ACTION_NEXT, 33))
            .setContentIntent(PendingIntent.getActivity(this, 34,
                Intent(this, MusicPlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()

    private fun actionIntent(action: String, code: Int) =
        PendingIntent.getService(this, code, Intent(this, MusicEngineService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun updateNotification(message: String = "") {
        val track = current() ?: return
        runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification(track, isPlaying, message)) }
    }

    private fun notifyChanged() { listeners.toList().forEach { callback -> runCatching { callback() } } }

    override fun onTaskRemoved(rootIntent: Intent?) { if (!isPlaying) stopSelf(); super.onTaskRemoved(rootIntent) }

    override fun onDestroy() {
        stopProgressTicker()
        releasePlayer()
        if (live === this) live = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "com.friday.assistant.music.PLAY"
        const val ACTION_PAUSE = "com.friday.assistant.music.PAUSE"
        const val ACTION_TOGGLE = "com.friday.assistant.music.TOGGLE"
        const val ACTION_NEXT = "com.friday.assistant.music.NEXT"
        const val ACTION_PREVIOUS = "com.friday.assistant.music.PREVIOUS"
        const val ACTION_STOP = "com.friday.assistant.music.STOP"
        const val EXTRA_TRACK = "track_json"
        const val NOTIFICATION_ID = 2401
        @Volatile var live: MusicEngineService? = null
            private set
        private val listeners = Collections.synchronizedSet(mutableSetOf<() -> Unit>())
        fun addListener(listener: () -> Unit) { listeners.add(listener) }
        fun removeListener(listener: () -> Unit) { listeners.remove(listener) }
        fun command(context: Context, action: String) {
            val i = Intent(context, MusicEngineService::class.java).setAction(action)
            if (action == ACTION_PLAY || action == ACTION_TOGGLE) context.startForegroundService(i) else context.startService(i)
        }
        fun play(context: Context, track: KarenTrack) {
            val i = Intent(context, MusicEngineService::class.java).setAction(ACTION_PLAY)
                .putExtra(EXTRA_TRACK, track.json().toString())
            context.startForegroundService(i)
        }
        fun playQueue(context: Context, tracks: List<KarenTrack>, startIndex: Int = 0) {
            if (tracks.isEmpty()) return
            KarenMusicStore.saveQueue(context, tracks, startIndex)
            val i = Intent(context, MusicEngineService::class.java).setAction(ACTION_PLAY)
            context.startForegroundService(i)
        }
    }
}
