package com.friday.assistant.ui.media

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.friday.assistant.ui.common.BaseFridayActivity

class KarenVideoPlayerActivity : BaseFridayActivity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var status: TextView
    private lateinit var speedLabel: TextView
    private var selectedUri: Uri? = null

    private val videoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            play(uri)
        }
    }
    private val subtitlePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            attachSubtitle(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(5, 10, 22)
        window.navigationBarColor = android.graphics.Color.rgb(5, 10, 22)
        buildScreen()
        intent?.data?.let { play(it) }
        if (intent?.getBooleanExtra(EXTRA_PICK, false) == true) pickVideo()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun label(value: String, size: Float = 14f, action: (() -> Unit)? = null) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(android.graphics.Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setBackgroundColor(android.graphics.Color.rgb(19, 35, 60))
        if (action != null) setOnClickListener { action() }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(android.graphics.Color.rgb(5, 10, 22))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("‹", 26f) { finish() })
        header.addView(TextView(this).apply {
            text = "KAREN CINEMA"
            textSize = 18f
            setTextColor(0xFF55E8FF.toInt())
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(label("OPEN", 12f) { pickVideo() })
        root.addView(header)

        playerView = PlayerView(this).apply {
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        root.addView(playerView, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(12); bottomMargin = dp(12)
        })
        status = TextView(this).apply {
            text = "Choose a video from your phone or cloud storage."
            textSize = 12f
            setTextColor(0xFF9CB2D5.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(status, LinearLayout.LayoutParams(-1, dp(42)))

        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER }
        controls.addView(label("−10s") { player?.let { p -> p.seekTo((p.currentPosition - 10000).coerceAtLeast(0)) } },
            LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(label("SUB") { pickSubtitle() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(6) })
        speedLabel = label("1.0×") { chooseSpeed() }
        controls.addView(speedLabel, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(6) })
        controls.addView(label("+10s") { player?.let { p -> p.seekTo((p.currentPosition + 10000).coerceAtMost(if (p.duration > 0) p.duration else Long.MAX_VALUE)) } },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(6) })
        root.addView(controls)
        val tracks = LinearLayout(this).apply { gravity = Gravity.CENTER }
        tracks.addView(label("AUDIO TRACK") { chooseTrack(C.TRACK_TYPE_AUDIO) },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { topMargin = dp(8) })
        tracks.addView(label("SUBTITLE TRACK") { chooseTrack(C.TRACK_TYPE_TEXT) },
            LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(6); topMargin = dp(8) })
        root.addView(tracks)
        setContentView(root)
    }

    private fun pickVideo() { videoPicker.launch(arrayOf("video/*")) }
    private fun pickSubtitle() { subtitlePicker.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream")) }

    private fun play(uri: Uri) {
        selectedUri = uri
        val p = player ?: ExoPlayer.Builder(this).build().also { created ->
            player = created
            playerView.player = created
            created.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    status.text = when (state) {
                        Player.STATE_BUFFERING -> "Buffering video…"
                        Player.STATE_READY -> "Ready to play"
                        Player.STATE_ENDED -> "Playback finished"
                        else -> "KAREN CINEMA"
                    }
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    status.text = "Can't play this file: " + error.errorCodeName
                }
            })
        }
        p.setMediaItem(MediaItem.fromUri(uri))
        p.prepare()
        p.playWhenReady = true
        status.text = "Opening video…"
    }

    private fun attachSubtitle(uri: Uri) {
        val current = selectedUri ?: run {
            Toast.makeText(this, "Open a video first.", Toast.LENGTH_SHORT).show()
            return
        }
        val name = uri.lastPathSegment.orEmpty().lowercase()
        val mime = if (name.endsWith(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
        val subtitle = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime).setLanguage("und").setLabel("External subtitles")
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        player?.setMediaItem(MediaItem.Builder().setUri(current).setSubtitleConfigurations(listOf(subtitle)).build())
        player?.prepare()
        player?.playWhenReady = true
        status.text = "External subtitles attached."
    }

    private fun chooseSpeed() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val names = speeds.map { it.toString() + "×" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Playback speed")
            .setItems(names) { _, which ->
                player?.setPlaybackSpeed(speeds[which])
                speedLabel.text = names[which]
            }.show()
    }

    private fun chooseTrack(type: Int) {
        val p = player ?: return
        val choices = mutableListOf<Pair<String, TrackSelectionOverride>>()
        p.currentTracks.groups.forEach { group ->
            if (group.type == type) for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val name = format.label ?: format.language ?: ("Track " + (i + 1))
                choices.add(name to TrackSelectionOverride(group.mediaTrackGroup, listOf(i)))
            }
        }
        if (choices.isEmpty()) {
            Toast.makeText(this, "No alternate tracks available.", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(if (type == C.TRACK_TYPE_AUDIO) "Audio tracks" else "Subtitle tracks")
            .setItems(choices.map { it.first }.toTypedArray()) { _, which ->
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setOverrideForType(choices[which].second).build()
            }.setNegativeButton("Cancel", null).show()
    }

    override fun onStop() {
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        playerView.player = null
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object { const val EXTRA_PICK = "karen_pick_video" }
}
