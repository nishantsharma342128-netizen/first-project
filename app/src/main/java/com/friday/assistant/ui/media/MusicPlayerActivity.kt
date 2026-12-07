package com.friday.assistant.ui.media

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.friday.assistant.ui.common.BaseFridayActivity
import java.net.URL

class MusicPlayerActivity : BaseFridayActivity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var seek: SeekBar
    private lateinit var artwork: ImageView
    private var loadedArtworkId = ""
    private lateinit var timeNow: TextView
    private lateinit var timeEnd: TextView
    private lateinit var play: TextView
    private lateinit var fav: TextView
    private lateinit var shuffle: TextView
    private lateinit var repeat: TextView
    private lateinit var queueBox: LinearLayout
    private var dragging = false
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { render(); handler.postDelayed(this, 700) }
    }
    private val changed: () -> Unit = { runOnUiThread { render() } }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
    private fun card() = GradientDrawable().apply {
        cornerRadius = dp(22).toFloat(); setColor(Color.rgb(15, 27, 52))
        setStroke(dp(1), Color.rgb(39, 75, 112))
    }
    private fun button(label: String, size: Int, bg: Int = Color.TRANSPARENT, fg: Int = Color.WHITE, action: () -> Unit) =
        TextView(this).apply {
            text = label; textSize = size.toFloat(); gravity = Gravity.CENTER
            setTextColor(fg); background = GradientDrawable().apply {
                cornerRadius = dp(48).toFloat(); setColor(bg)
            }
            isClickable = true; isFocusable = true; setOnClickListener { action() }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        MusicEngineService.addListener(changed)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        MusicEngineService.removeListener(changed)
        super.onPause()
    }

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(18))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(7, 48, 62), Color.rgb(4, 7, 17), Color.rgb(4, 7, 17)))
        }
        setContentView(root)
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(button("‹", 32, Color.rgb(20, 34, 58)) { finish() },
            LinearLayout.LayoutParams(dp(46), dp(46)))
        val heading = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        heading.addView(text("NOW PLAYING", 11f, Color.rgb(0, 229, 255), true))
        status = text("KAREN MUSIC", 12f, Color.rgb(158, 178, 212))
        heading.addView(status)
        top.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(button("🎙", 20, Color.rgb(20, 34, 58)) {
            startActivity(android.content.Intent(this, com.friday.assistant.ui.chat.ChatVoiceActivity::class.java)
                .putExtra(com.friday.assistant.ui.chat.ChatVoiceActivity.EXTRA_START_LISTENING, true))
        }, LinearLayout.LayoutParams(dp(46), dp(46)))
        root.addView(top)

        val scroll = android.widget.ScrollView(this).apply { isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(10), dp(10), dp(10), dp(18)) }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val artFrame = android.widget.FrameLayout(this).apply { background = card(); clipToOutline = true; elevation = dp(8).toFloat() }
        artwork = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageResource(com.friday.assistant.R.drawable.ic_friday_orb) }
        artFrame.addView(artwork, android.widget.FrameLayout.LayoutParams(-1, -1))
        body.addView(artFrame, LinearLayout.LayoutParams(-1, dp(300)).apply { topMargin = dp(14); bottomMargin = dp(22) })

        val trackRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title = text("Choose a song", 22f, Color.WHITE, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        artist = text("Search openly licensed music to start listening", 14f, Color.rgb(158, 178, 212))
        names.addView(title); names.addView(artist, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        trackRow.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        fav = button("♡", 28, Color.TRANSPARENT, Color.rgb(0, 229, 255)) { toggleFavourite() }
        trackRow.addView(fav, LinearLayout.LayoutParams(dp(48), dp(48)))
        trackRow.addView(button("⊘", 22, Color.TRANSPARENT, Color.rgb(255, 120, 140)) { dislikeCurrent() }, LinearLayout.LayoutParams(dp(42), dp(48)))
        body.addView(trackRow, LinearLayout.LayoutParams(-1, -2))

        seek = SeekBar(this).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(0, 229, 255))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.rgb(0, 229, 255))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) timeNow.text = formatTime((MusicEngineService.live?.duration() ?: 0) * p / 1000)
                }
                override fun onStartTrackingTouch(s: SeekBar?) { dragging = true }
                override fun onStopTrackingTouch(s: SeekBar?) {
                    dragging = false
                    val service = MusicEngineService.live ?: return
                    service.seekTo(service.duration() * (s?.progress ?: 0) / 1000)
                }
            })
        }
        body.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        val times = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        timeNow = text("0:00", 12f, Color.rgb(158, 178, 212))
        timeEnd = text("0:00", 12f, Color.rgb(158, 178, 212))
        times.addView(timeNow, LinearLayout.LayoutParams(0, -2, 1f)); times.addView(timeEnd)
        body.addView(times)

        val controls = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(10)) }
        shuffle = button("⤨", 24, Color.TRANSPARENT, Color.LTGRAY) {
            val on = !KarenMusicStore.shuffle(this@MusicPlayerActivity)
            KarenMusicStore.setShuffle(this@MusicPlayerActivity, on); render()
        }
        controls.addView(shuffle, LinearLayout.LayoutParams(dp(48), dp(52)))
        controls.addView(button("⏮", 27) { MusicEngineService.command(this@MusicPlayerActivity, MusicEngineService.ACTION_PREVIOUS) },
            LinearLayout.LayoutParams(dp(56), dp(56)))
        play = button("▶", 28, Color.rgb(0, 190, 220), Color.rgb(3, 12, 24)) {
            MusicEngineService.command(this@MusicPlayerActivity, MusicEngineService.ACTION_TOGGLE)
        }
        controls.addView(play, LinearLayout.LayoutParams(dp(72), dp(72)))
        controls.addView(button("⏭", 27) { MusicEngineService.command(this@MusicPlayerActivity, MusicEngineService.ACTION_NEXT) },
            LinearLayout.LayoutParams(dp(56), dp(56)))
        repeat = button("↻", 24, Color.TRANSPARENT, Color.LTGRAY) {
            KarenMusicStore.setRepeat(this@MusicPlayerActivity, (KarenMusicStore.repeat(this@MusicPlayerActivity) + 1) % 3); render()
        }
        controls.addView(repeat, LinearLayout.LayoutParams(dp(48), dp(52)))
        body.addView(controls)

        val chips = LinearLayout(this).apply { gravity = Gravity.CENTER }
        chips.addView(button("♥ Favourites", 13, Color.rgb(15, 27, 52), Color.rgb(0, 229, 255)) { showSaved(KarenMusicStore.favourites(this@MusicPlayerActivity), "Favourites") },
            LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) })
        chips.addView(button("◷ History", 13, Color.rgb(15, 27, 52), Color.rgb(0, 229, 255)) { showSaved(KarenMusicStore.history(this@MusicPlayerActivity), "Recently played") },
            LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) })
        chips.addView(button("✦ For You", 13, Color.rgb(15, 27, 52), Color.rgb(0, 229, 255)) { playForYouMix() },
            LinearLayout.LayoutParams(0, dp(42), 1f))
        body.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        body.addView(text("UP NEXT • SAME-VIBE AUTOPLAY", 12f, Color.rgb(0, 229, 255), true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24); bottomMargin = dp(8) })
        queueBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = card(); setPadding(dp(12), dp(8), dp(12), dp(8)) }
        body.addView(queueBox, LinearLayout.LayoutParams(-1, -2))
        render()
    }

    private fun toggleFavourite() {
        val track = MusicEngineService.live?.track() ?: return
        KarenMusicStore.toggleFavourite(this, track); render()
    }

    private fun dislikeCurrent() {
        val track = MusicEngineService.live?.track() ?: return
        KarenMusicStore.dislike(this, track)
        android.widget.Toast.makeText(this, "Noted. I will avoid this track in your mixes.", android.widget.Toast.LENGTH_SHORT).show()
        MusicEngineService.command(this, MusicEngineService.ACTION_NEXT)
    }

    private fun showSaved(list: List<KarenTrack>, heading: String) {
        if (list.isEmpty()) { android.widget.Toast.makeText(this, "No saved tracks yet", android.widget.Toast.LENGTH_SHORT).show(); return }
        val names = list.map { it.title }.toTypedArray()
        android.app.AlertDialog.Builder(this).setTitle(heading).setItems(names) { _, which ->
            KarenMusicStore.saveQueue(this, list, which)
            MusicEngineService.play(this, list[which])
        }.setNegativeButton("Close", null).show()
    }

    private fun render() {
        val service = MusicEngineService.live
        val track = service?.track()
        if (track == null) {
            status.text = "KAREN MUSIC READY"; title.text = "Choose a song"; artist.text = "Search openly licensed music to start listening"
            play.text = "▶"; fav.text = "♡"; queueBox.removeAllViews()
            return
        }
        status.text = if (service.playing()) "PLAYING • ONLINE" else "PAUSED"
        title.text = track.title; artist.text = track.artist.ifBlank { track.license }
        if (loadedArtworkId != track.id) {
            loadedArtworkId = track.id
            artwork.setImageResource(com.friday.assistant.R.drawable.ic_friday_orb)
            if (track.artwork.startsWith("https://")) {
                val requestedId = track.id
                Thread {
                    val bitmap = runCatching {
                        val connection = URL(track.artwork).openConnection()
                        connection.connectTimeout = 5000; connection.readTimeout = 7000
                        connection.getInputStream().use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                    if (bitmap != null) runOnUiThread {
                        if (MusicEngineService.live?.track()?.id == requestedId) artwork.setImageBitmap(bitmap)
                    }
                }.start()
            }
        }
        play.text = if (service.playing()) "Ⅱ" else "▶"
        fav.text = if (KarenMusicStore.isFavourite(this, track)) "♥" else "♡"
        shuffle.text = if (KarenMusicStore.shuffle(this)) "⤨" else "⤨"
        repeat.text = when (KarenMusicStore.repeat(this)) { 1 -> "↻¹"; 2 -> "↻"; else -> "↻" }
        val d = service.duration(); val p = service.position()
        if (!dragging) seek.progress = if (d > 0) (p * 1000 / d).coerceIn(0, 1000) else 0
        timeNow.text = formatTime(p); timeEnd.text = formatTime(d)
        queueBox.removeAllViews()
        val q = service.tracks()
        val idx = q.indexOfFirst { it.id == track.id }
        q.drop((idx + 1).coerceAtLeast(0)).take(8).forEachIndexed { i, next ->
            val row = TextView(this).apply {
                text = "${i + 1}.  ${next.title}\n     ${next.artist}"
                textSize = 14f; setTextColor(Color.rgb(210, 225, 245)); setPadding(dp(8), dp(10), dp(8), dp(10))
                setOnClickListener {
                    KarenMusicStore.setIndex(this@MusicPlayerActivity, idx + 1 + i)
                    MusicEngineService.live?.setQueue(q, idx + 1 + i, true)
                }
            }
            queueBox.addView(row)
        }
        if (q.size <= idx + 1) queueBox.addView(text("No more tracks in queue", 12f, Color.rgb(100, 121, 158)))
    }

    private fun playForYouMix() {
        val mix = KarenMusicIntelligence.forYou(
            KarenMusicStore.favourites(this),
            KarenMusicStore.history(this),
            KarenMusicStore.disliked(this),
            30
        )
        if (mix.isEmpty()) {
            android.widget.Toast.makeText(this, "Listen to or favourite a few tracks first.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        MusicEngineService.playQueue(this, mix, 0)
    }

    private fun formatTime(ms: Int): String {
        val seconds = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }
}
