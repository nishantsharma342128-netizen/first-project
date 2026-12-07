package com.friday.assistant.ui.media

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.R
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class MediaLibraryActivity : BaseFridayActivity() {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private var player: MediaPlayer? = null
    private lateinit var query: EditText
    private lateinit var status: TextView
    private lateinit var results: LinearLayout
    private lateinit var video: VideoView
    private var mode = "audio"
    private var searchItems: List<Item> = emptyList()
    private val localPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) loadLocalSongs() else status.text = "Allow music and audio access to browse phone songs."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_media_library)
        query = findViewById(R.id.mediaQuery); status = findViewById(R.id.mediaStatus)
        results = findViewById(R.id.mediaResults); video = findViewById(R.id.mediaVideo)
        findViewById<Button>(R.id.searchMusicButton).setOnClickListener { mode = "audio"; search() }
        findViewById<Button>(R.id.searchMoviesButton).setOnClickListener { mode = "movies"; search() }
        findViewById<Button>(R.id.stopMediaButton).setOnClickListener { stopPlayback() }
        findViewById<Button>(R.id.browsePhoneMusicButton).setOnClickListener { requestLocalSongs() }
        findViewById<Button>(R.id.openNativeVideoPlayerButton).setOnClickListener { startActivity(Intent(this, KarenVideoPlayerActivity::class.java).putExtra(KarenVideoPlayerActivity.EXTRA_PICK, true)) }
        status.text = "Search openly licensed music and public-domain / Creative Commons films."
        mode = intent.getStringExtra(EXTRA_MODE)?.takeIf { it == "audio" || it == "movies" } ?: "audio"
        val voiceQuery = intent.getStringExtra(EXTRA_QUERY).orEmpty()
        if (voiceQuery.isNotBlank()) {
            query.setText(voiceQuery)
            search()
        }
    }
    private fun requestLocalSongs() {
        val permission = if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) loadLocalSongs()
        else localPermission.launch(permission)
    }

    private fun loadLocalSongs() {
        status.text = "Reading music from this phone…"
        lifecycleScope.launch {
            val tracks = withContext(Dispatchers.IO) {
                val list = mutableListOf<KarenTrack>()
                val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.IS_MUSIC)
                contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection,
                    "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, MediaStore.Audio.Media.TITLE + " ASC")?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    while (cursor.moveToNext() && list.size < 250) {
                        val id = cursor.getLong(idCol)
                        val uri = android.content.ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        list.add(KarenTrack("local:$id", cursor.getString(titleCol) ?: "Unknown track",
                            cursor.getString(artistCol)?.takeUnless { it == "<unknown>" } ?: "On this phone",
                            uri.toString(), "Local device", ""))
                    }
                }
                list
            }
            if (tracks.isEmpty()) status.text = "No local audio tracks found."
            else {
                KarenMusicStore.saveQueue(this@MediaLibraryActivity, tracks, 0)
                MusicEngineService.playQueue(this@MediaLibraryActivity, tracks, 0)
                startActivity(Intent(this@MediaLibraryActivity, MusicPlayerActivity::class.java))
            }
        }
    }

    private data class Item(val id:String,val title:String,val license:String)
    private fun search() {
        val term=query.text.toString().trim()
        if(term.isEmpty()){query.error="Enter a title or keyword";return}
        stopPlayback(); results.removeAllViews(); status.text="Searching Internet Archive…"
        lifecycleScope.launch {
            val found=withContext(Dispatchers.IO){searchArchive(term,mode)}
            status.text=found.first
            searchItems = found.second
            found.second.forEach { item ->
                results.addView(Button(this@MediaLibraryActivity).apply {
                    text=item.title+"\n"+item.license; isAllCaps=false
                    setOnClickListener{openItem(item)}
                })
            }
        }
    }
    private fun searchArchive(term:String,type:String):Pair<String,List<Item>> = try {
        val q=URLEncoder.encode("mediatype:$type AND title:(\""+term.replace("\""," ")+"\")","UTF-8")
        val req=Request.Builder().url("https://archive.org/advancedsearch.php?q=$q&fl[]=identifier,title,licenseurl&rows=30&page=1&output=json").build()
        http.newCall(req).execute().use { res ->
            if(!res.isSuccessful) return "Archive search failed (HTTP ${res.code})." to emptyList()
            val docs=JSONObject(res.body?.string().orEmpty()).getJSONObject("response").getJSONArray("docs")
            val items=(0 until docs.length()).mapNotNull { i ->
                val d=docs.getJSONObject(i); val id=d.optString("identifier")
                val lic=d.optString("licenseurl")
                val ok=lic.contains("publicdomain",true)||lic.contains("creativecommons.org",true)||lic.contains("cc0",true)
                if(id.isBlank()||!ok)null else Item(id,d.optString("title",id),lic)
            }
            "Found ${items.size} openly licensed results. Rights are based on uploader metadata." to items
        }
    } catch(e:Exception) { "Search error: ${e.message ?: "Network unavailable"}" to emptyList() }

    private fun openItem(item:Item) {
        status.text="Checking media files…"
        lifecycleScope.launch {
            if(mode=="audio") {
                status.text="Preparing the listening queue…"
                val prepared = withContext(Dispatchers.IO) {
                    val candidates = (searchItems.ifEmpty { listOf(item) }).take(8)
                    candidates.mapNotNull { candidate ->
                        val stream = resolveUrl(candidate.id, "audio") ?: return@mapNotNull null
                        KarenTrack(candidate.id, candidate.title, "Internet Archive", stream, candidate.license,
                            "https://archive.org/services/img/${candidate.id}")
                    }
                }
                if(prepared.isEmpty()){status.text="No compatible stream file found.";return@launch}
                val selected = prepared.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                MusicEngineService.playQueue(this@MediaLibraryActivity, prepared, selected)
                startActivity(Intent(this@MediaLibraryActivity, MusicPlayerActivity::class.java))
            } else {
                val url=withContext(Dispatchers.IO){resolveUrl(item.id,mode)}
                if(url==null){status.text="No compatible stream file found.";return@launch}
                video.visibility=View.VISIBLE; video.setVideoURI(Uri.parse(url))
                video.setOnPreparedListener{it.start();status.text="Now streaming: ${item.title}"}
                video.setOnErrorListener{_,what,extra->status.text="Video playback error $what/$extra";true}
            }
        }
    }
    private fun resolveUrl(id:String,type:String):String?=try{
        val req=Request.Builder().url("https://archive.org/metadata/$id").build()
        http.newCall(req).execute().use { res ->
            if(!res.isSuccessful)return null
            val files=JSONObject(res.body?.string().orEmpty()).getJSONArray("files")
            val exts=if(type=="audio")listOf(".mp3",".ogg",".m4a")else listOf(".mp4",".webm",".ogv")
            val name=(0 until files.length()).asSequence().map{files.getJSONObject(it)}
                .filter{f->exts.any{f.optString("name").lowercase().endsWith(it)}}
                .filter{it.optString("source")!="metadata"}.sortedBy{it.optString("name").length}
                .map{it.optString("name")}.firstOrNull()?:return null
            "https://archive.org/download/$id/"+Uri.encode(name)
        }
    }catch(_:Exception){null}
    private fun playAudio(url:String,title:String){
        stopPlayback();status.text="Buffering: $title"
        player=MediaPlayer().apply{
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            setDataSource(url);setOnPreparedListener{start();status.text="Now playing: $title"}
            setOnErrorListener{_,w,e->status.text="Audio error $w/$e";true};prepareAsync()
        }
    }
    private fun stopPlayback(){
        runCatching{player?.stop()};player?.release();player=null
        if(::video.isInitialized){video.stopPlayback();video.visibility=View.GONE}
    }
    override fun onStop(){stopPlayback();super.onStop()}

    companion object {
        const val EXTRA_MODE = "karen_media_mode"
        const val EXTRA_QUERY = "karen_media_query"
    }
}