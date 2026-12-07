package com.friday.assistant.ui.chat

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.friday.assistant.R
import com.friday.assistant.core.agent.AgentIntent
import com.friday.assistant.core.ai.PersonaRegistry
import com.friday.assistant.core.ai.model.StreamEvent
import com.friday.assistant.core.voice.GeminiLiveTranscriber
import com.friday.assistant.core.security.SecureVault
import com.friday.assistant.core.voice.VoiceEngine
import com.friday.assistant.core.voice.VoiceState
import com.friday.assistant.data.local.entity.ConversationEntity
import com.friday.assistant.data.local.entity.MessageEntity
import com.friday.assistant.databinding.ActivityChatVoiceBinding
import com.friday.assistant.databinding.ItemMessageBinding
import com.friday.assistant.ui.common.AnimatedAiOrbView
import com.friday.assistant.ui.common.BaseFridayActivity
import com.friday.assistant.service.FridayAccessibilityService
import com.friday.assistant.ui.automation.AutomationDashboardActivity
import com.friday.assistant.ui.builder.AppBuilderActivity
import com.friday.assistant.ui.coding.CodingStudioActivity
import com.friday.assistant.ui.creator.CreatorStudioActivity
import com.friday.assistant.ui.dashboard.MainDashboardActivity
import com.friday.assistant.ui.history.TaskHistoryActivity
import com.friday.assistant.ui.media.MediaLibraryActivity
import com.friday.assistant.ui.media.KarenMusicStore
import com.friday.assistant.ui.media.KarenMusicIntelligence
import com.friday.assistant.ui.media.MusicEngineService
import com.friday.assistant.ui.media.MusicPlayerActivity
import com.friday.assistant.ui.memory.MemoryManagerActivity
import com.friday.assistant.ui.models.ModelManagerActivity
import com.friday.assistant.ui.permissions.PermissionsManagerActivity
import com.friday.assistant.ui.personas.PersonasActivity
import com.friday.assistant.ui.projects.ProjectsManagerActivity
import com.friday.assistant.ui.settings.SettingsApiActivity
import com.friday.assistant.ui.tools.ToolsDashboardActivity
import com.friday.assistant.ui.webstudio.WebsiteStudioActivity
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ChatVoiceActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityChatVoiceBinding
    private lateinit var adapter: MessageAdapter
    private var activeConversationId: Long = -1L

    private val micPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceCapture()
        else Toast.makeText(this, "Microphone permission required for voice input.", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatVoiceBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = MessageAdapter()
        binding.chatRecyclerView.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        binding.chatRecyclerView.adapter = adapter

        setupVoiceEngine()
        initSession()
        bindActions()

        if (intent.getBooleanExtra(EXTRA_START_LISTENING, false)) {
            checkMicAndListen()
        }
    }

    private fun initSession() {
        lifecycleScope.launch {
            val convDao = locator.database.conversationDao()
            val settings = locator.preferences.current()
            var latest = convDao.getLatest()
            if (latest == null) {
                val id = convDao.insert(ConversationEntity(title = "KAREN Primary Session", personaId = settings.activePersonaId))
                latest = ConversationEntity(id = id, title = "KAREN Primary Session", personaId = settings.activePersonaId)
                convDao.insertMessage(
                    MessageEntity(
                        conversationId = id,
                        role = "assistant",
                        content = PersonaRegistry.getById(settings.activePersonaId).greeting,
                        personaId = settings.activePersonaId,
                        modelUsed = "system"
                    )
                )
            }
            activeConversationId = latest.id
            convDao.observeMessages(activeConversationId).collectLatest { list ->
                adapter.submit(list)
                if (list.isNotEmpty()) binding.chatRecyclerView.scrollToPosition(list.size - 1)
            }
        }

        lifecycleScope.launch {
            locator.preferences.settingsFlow.collectLatest { s ->
                binding.chipPersonaCycle.text = "Persona: ${s.activePersonaId}"
                binding.chatHeaderTitle.text = "${s.activePersonaId} • ${s.languageMode}"
                binding.chipContinuousVoice.isChecked = s.continuousConversation
            }
        }
    }

    private fun setupVoiceEngine() {
        locator.voiceEngine.setCallback(object : VoiceEngine.VoiceCallback {
            override fun onTranscript(text: String, isFinal: Boolean) {
                binding.chatInputEdit.setText(text)
                binding.chatInputEdit.setSelection(text.length)
                if (isFinal) {
                    sendUserMessage(text)
                }
            }

            override fun onWakeWordDetected(phrase: String) {
                startVoiceCapture()
            }

            override fun onVoiceError(message: String) {
                binding.chatVoiceStatus.text = message
            }
        })

        lifecycleScope.launch {
            locator.voiceEngine.state.collectLatest { st ->
                binding.chatVoiceStatus.text = when (st) {
                    VoiceState.LISTENING -> "LISTENING • SPEAK YOUR COMMAND"
                    VoiceState.WAKE_STANDBY -> "KAREN WAKE-WORD STANDBY"
                    VoiceState.SPEAKING -> "KAREN IS SPEAKING"
                    VoiceState.ERROR -> "VOICE ERROR • CHECK MICROPHONE"
                    else -> "KAREN READY"
                }
                binding.chatOrbView.setMode(
                    when (st) {
                        VoiceState.LISTENING, VoiceState.WAKE_STANDBY -> AnimatedAiOrbView.OrbMode.LISTENING
                        VoiceState.SPEAKING -> AnimatedAiOrbView.OrbMode.SPEAKING
                        else -> AnimatedAiOrbView.OrbMode.IDLE
                    }
                )
            }
        }

        lifecycleScope.launch {
            locator.voiceEngine.rmsLevel.collectLatest { rms ->
                binding.chatOrbView.setVoiceAmplitude(rms)
            }
        }
    }

    private fun bindActions() {
        binding.btnSend.setOnClickListener {
            val text = binding.chatInputEdit.text.toString().trim()
            if (text.isNotEmpty()) sendUserMessage(text)
        }
        binding.btnMic.setOnClickListener {
            locator.voiceEngine.bargeInStopSpeaking() // immediate barge-in
            checkMicAndListen()
        }
        binding.btnBargeInStop.setOnClickListener {
            locator.voiceEngine.bargeInStopSpeaking()
            locator.voiceEngine.stopListening()
        }
        binding.chipPersonaCycle.setOnClickListener {
            lifecycleScope.launch {
                val ids = PersonaRegistry.personas.map { it.id }
                val curr = locator.preferences.current().activePersonaId
                val next = ids[(ids.indexOf(curr) + 1) % ids.size]
                val p = PersonaRegistry.getById(next)
                locator.preferences.updateSettings {
                    it.copy(activePersonaId = next, voicePitch = p.defaultPitch, voiceRate = p.defaultRate, voiceStyle = p.defaultVoiceStyle)
                }
            }
        }
        binding.chipContinuousVoice.setOnCheckedChangeListener { _, checked ->
            lifecycleScope.launch {
                locator.preferences.updateSettings { it.copy(continuousConversation = checked) }
            }
        }
        binding.chipClearChat.setOnClickListener {
            lifecycleScope.launch {
                val persona = locator.preferences.current().activePersonaId
                val newId = locator.database.conversationDao().insert(
                    ConversationEntity(title = "Session ${System.currentTimeMillis() % 10000}", personaId = persona)
                )
                activeConversationId = newId
                Toast.makeText(this@ChatVoiceActivity, "Started fresh conversation session.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onPause() {
        GeminiLiveTranscriber.stop()
        super.onPause()
    }

    private fun checkMicAndListen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVoiceCapture()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoiceCapture() {
        val liveEnabled = getSharedPreferences("karen_gemini_live", MODE_PRIVATE).getBoolean("enabled", false)
        val liveKey = locator.vault.getSecret(SecureVault.SecretKey.GEMINI_API_KEY).orEmpty()
        if (liveEnabled && liveKey.isNotBlank()) {
            locator.voiceEngine.stopListening()
            binding.chatVoiceStatus.text = "GEMINI LIVE - CONNECTING"
            val started = GeminiLiveTranscriber.start(this, liveKey, object : GeminiLiveTranscriber.Listener {
                override fun onPartial(text: String) {
                    binding.chatInputEdit.setText(text)
                    binding.chatInputEdit.setSelection(text.length)
                    binding.chatVoiceStatus.text = "GEMINI LIVE - LISTENING"
                }
                override fun onFinal(text: String) {
                    binding.chatInputEdit.setText(text)
                    binding.chatInputEdit.setSelection(text.length)
                    if (text.isNotBlank()) sendUserMessage(text)
                    else binding.chatVoiceStatus.text = "GEMINI LIVE - NO SPEECH"
                }
                override fun onError(message: String) {
                    binding.chatVoiceStatus.text = "Gemini Live unavailable; switching to phone speech."
                    lifecycleScope.launch {
                        val continuous = locator.preferences.current().continuousConversation
                        locator.voiceEngine.startListening(wakeStandby = false, continuous = continuous)
                    }
                }
            })
            if (started) return
        }
        lifecycleScope.launch {
            val continuous = locator.preferences.current().continuousConversation
            locator.voiceEngine.startListening(wakeStandby = false, continuous = continuous)
        }
    }

    private fun sendUserMessage(text: String) {
        binding.chatInputEdit.setText("")
        lifecycleScope.launch {
            val settings = locator.preferences.current()
            val convDao = locator.database.conversationDao()
            convDao.insertMessage(
                MessageEntity(conversationId = activeConversationId, role = "user", content = text, personaId = settings.activePersonaId)
            )
            convDao.touch(activeConversationId, text.take(40))
            locator.memoryEngine.learnFromConversationTurn(text)

            val musicControlReply = resolveMusicControlCommand(text)
            if (musicControlReply != null) {
                convDao.insertMessage(
                    MessageEntity(conversationId = activeConversationId, role = "assistant", content = musicControlReply, personaId = settings.activePersonaId, modelUsed = "KAREN music voice control")
                )
                if (settings.voiceOutputEnabled) locator.voiceEngine.speak(musicControlReply)
                return@launch
            }

            val mediaRequest = resolveMediaVoiceRequest(text)
            if (mediaRequest != null) {
                val mediaType = if (mediaRequest.first == "audio") "music" else "movies"
                val reply = if (mediaRequest.second.isBlank()) "Opening the $mediaType library."
                    else "Searching the $mediaType library for ${mediaRequest.second}."
                convDao.insertMessage(
                    MessageEntity(conversationId = activeConversationId, role = "assistant", content = reply, personaId = settings.activePersonaId, modelUsed = "KAREN media voice")
                )
                if (settings.voiceOutputEnabled) locator.voiceEngine.speak(reply)
                startActivity(
                    Intent(this@ChatVoiceActivity, MediaLibraryActivity::class.java)
                        .putExtra(MediaLibraryActivity.EXTRA_MODE, mediaRequest.first)
                        .putExtra(MediaLibraryActivity.EXTRA_QUERY, mediaRequest.second)
                )
                return@launch
            }

            val navigation = resolveModuleCommand(text)
            if (navigation != null) {
                val reply = "Opening ${navigation.second}."
                convDao.insertMessage(
                    MessageEntity(conversationId = activeConversationId, role = "assistant", content = reply, personaId = settings.activePersonaId, modelUsed = "KAREN voice router")
                )
                if (settings.voiceOutputEnabled) locator.voiceEngine.speak(reply)
                startActivity(Intent(this@ChatVoiceActivity, navigation.first))
                return@launch
            }

            val controlReply = handleAgentControlCommand(text)
            if (controlReply != null) {
                convDao.insertMessage(
                    MessageEntity(conversationId = activeConversationId, role = "assistant", content = controlReply, personaId = settings.activePersonaId, modelUsed = "KAREN voice control")
                )
                if (settings.voiceOutputEnabled) locator.voiceEngine.speak(controlReply)
                return@launch
            }

            val intent = locator.intentRecognizer.classify(text)
            if (binding.chipAgentMode.isChecked || intent != AgentIntent.CONVERSATION) {
                binding.chatOrbView.setMode(AnimatedAiOrbView.OrbMode.EXECUTING)
                val plan = locator.taskPlanner.createPlan(text, intent)
                val taskId = locator.multiStepExecutor.startTask(text.take(40), text, plan) { update ->
                    runOnUiThread { binding.chatVoiceStatus.text = update }
                }
                val summary = "Planned ${plan.size} autonomous step(s) [Task ${taskId.take(8)}]:\n" +
                    plan.joinToString("\n") { "${it.index + 1}. ${it.title} (${it.riskLevel})" }
                convDao.insertMessage(
                    MessageEntity(conversationId = activeConversationId, role = "assistant", content = summary, personaId = settings.activePersonaId, modelUsed = "agent-planner")
                )
                if (settings.voiceOutputEnabled) locator.voiceEngine.speak("Starting ${plan.size} step task plan.")
                return@launch
            }

            binding.chatOrbView.setMode(AnimatedAiOrbView.OrbMode.THINKING)
            binding.streamingPreviewText.visibility = View.VISIBLE
            binding.streamingPreviewText.text = "..."
            val buffer = StringBuilder()

            locator.aiBrain.streamReply(activeConversationId, text).collectLatest { event ->
                when (event) {
                    is StreamEvent.Token -> {
                        buffer.append(event.text)
                        binding.streamingPreviewText.text = buffer.toString()
                    }
                    is StreamEvent.Completed -> {
                        binding.streamingPreviewText.visibility = View.GONE
                        binding.chatOrbView.setMode(AnimatedAiOrbView.OrbMode.IDLE)
                        convDao.insertMessage(
                            MessageEntity(
                                conversationId = activeConversationId,
                                role = "assistant",
                                content = event.response.content,
                                personaId = settings.activePersonaId,
                                modelUsed = "${event.response.providerUsed.name}/${event.response.modelUsed}"
                            )
                        )
                        if (settings.voiceOutputEnabled) {
                            locator.voiceEngine.speak(event.response.content)
                        }
                    }
                    is StreamEvent.Error -> {
                        binding.streamingPreviewText.visibility = View.GONE
                        binding.chatOrbView.setMode(AnimatedAiOrbView.OrbMode.IDLE)
                        convDao.insertMessage(
                            MessageEntity(
                                conversationId = activeConversationId,
                                role = "assistant",
                                content = event.message,
                                personaId = settings.activePersonaId,
                                modelUsed = "error"
                            )
                        )
                    }
                }
            }
        }
    }

    private fun resolveMusicControlCommand(raw: String): String? {
        val command = raw.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("hey karen ").removePrefix("karen ").trim()
        val service = MusicEngineService.live
        return when {
            command in setOf("pause music", "pause song", "pause", "stop for a moment") -> {
                if (service == null) "Abhi koi music nahi chal raha." else {
                    MusicEngineService.command(this, MusicEngineService.ACTION_PAUSE); "Music pause kar diya."
                }
            }
            command in setOf("resume music", "resume song", "continue music", "continue song", "play music again") -> {
                if (service == null) "Abhi koi track loaded nahi hai. Pehle gaana search karo." else {
                    MusicEngineService.command(this, MusicEngineService.ACTION_TOGGLE); "Music resume kar diya."
                }
            }
            command in setOf("next song", "next track", "skip song", "agla gaana", "next") -> {
                if (service == null) "Queue mein abhi koi gaana nahi hai." else {
                    MusicEngineService.command(this, MusicEngineService.ACTION_NEXT); "Agla gaana chala raha hoon."
                }
            }
            command in setOf("previous song", "previous track", "pichla gaana", "last song") -> {
                if (service == null) "Queue mein abhi koi gaana nahi hai." else {
                    MusicEngineService.command(this, MusicEngineService.ACTION_PREVIOUS); "Pichla gaana chala raha hoon."
                }
            }
            command in setOf("stop music", "stop song", "band karo music", "music band karo") -> {
                if (service == null) "Abhi music playback active nahi hai." else {
                    MusicEngineService.command(this, MusicEngineService.ACTION_STOP); "Music playback band kar diya."
                }
            }
            command in setOf("like this song", "favourite this song", "add to favourites", "save this song") -> {
                val track = service?.track()
                if (track == null) "Abhi koi gaana nahi chal raha." else {
                    val added = KarenMusicStore.toggleFavourite(this, track)
                    if (added) "Is gaane ko favourites mein save kar diya." else "Is gaane ko favourites se hata diya."
                }
            }
            command in setOf("play favourites", "play my favourites", "play favourite songs", "mere favourite gaane chalao") -> {
                val saved = KarenMusicStore.favourites(this)
                if (saved.isEmpty()) "Abhi favourites list khaali hai." else {
                    KarenMusicStore.saveQueue(this, saved, 0)
                    MusicEngineService.play(this, saved.first())
                    startActivity(Intent(this, MusicPlayerActivity::class.java))
                    "Tumhare favourite gaane chala raha hoon."
                }
            }
            command in setOf("shuffle music", "shuffle on", "turn shuffle on") -> {
                KarenMusicStore.setShuffle(this, true); "Shuffle on kar diya."
            }
            command in setOf("shuffle off", "turn shuffle off") -> {
                KarenMusicStore.setShuffle(this, false); "Shuffle off kar diya."
            }
            command in setOf("repeat music", "repeat mode", "repeat on", "repeat badhao") -> {
                KarenMusicStore.setRepeat(this, (KarenMusicStore.repeat(this) + 1) % 3)
                when (KarenMusicStore.repeat(this)) { 1 -> "Repeat all on."; 2 -> "Repeat one on."; else -> "Repeat off." }
            }
            command in setOf("open player", "open music player", "show player", "now playing screen", "player kholo", "music player kholo") -> {
                startActivity(Intent(this, MusicPlayerActivity::class.java))
                "Music player khol diya."
            }
            command in setOf("what is playing", "whats playing", "what s playing", "what song is playing", "which song is playing", "now playing", "kaunsa gaana chal raha hai", "kya chal raha hai") -> {
                val track = service?.track()
                if (track == null) "Abhi koi gaana nahi chal raha."
                else "Abhi " + track.title + " chal raha hai" + (if (track.artist.isNotBlank()) " by " + track.artist else "") + "."
            }
            command in setOf("dislike this song", "i dont like this song", "i don t like this song", "dont like this song", "skip and dislike", "ye gaana pasand nahi", "yeh gaana pasand nahi", "isko mat chalana", "bekar gaana") -> {
                val track = service?.track()
                if (track == null) "Abhi koi gaana nahi chal raha."
                else {
                    KarenMusicStore.dislike(this, track)
                    MusicEngineService.command(this, MusicEngineService.ACTION_NEXT)
                    "Samajh gaya. Is gaane ko tumhari recommendations se hata diya."
                }
            }
            command in setOf("play history", "play my history", "play recently played", "recent songs chalao", "history ke gaane chalao") -> {
                val saved = KarenMusicStore.history(this).filterNot { KarenMusicStore.isDisliked(this, it) }
                if (saved.isEmpty()) "Abhi listening history khaali hai."
                else {
                    MusicEngineService.playQueue(this, saved, 0)
                    startActivity(Intent(this, MusicPlayerActivity::class.java))
                    "Recently played gaane chala raha hoon."
                }
            }
            command in setOf("play for you", "play my mix", "my mix chalao", "mere liye gaane chalao", "recommendations chalao", "personalised mix") -> {
                val mix = KarenMusicIntelligence.forYou(KarenMusicStore.favourites(this), KarenMusicStore.history(this), KarenMusicStore.disliked(this), 30)
                if (mix.isEmpty()) "Pehle kuch gaane suno ya favourites mein add karo, phir main tumhara mix bana dunga."
                else {
                    MusicEngineService.playQueue(this, mix, 0)
                    startActivity(Intent(this, MusicPlayerActivity::class.java))
                    "Tumhara personalised music mix chala raha hoon."
                }
            }
            command in setOf("volume up", "increase volume", "music volume up", "awaaz badhao", "volume badhao", "sound tez karo") -> {
                getSystemService(android.media.AudioManager::class.java)?.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_RAISE, android.media.AudioManager.FLAG_SHOW_UI)
                "Music volume badha diya."
            }
            command in setOf("volume down", "decrease volume", "music volume down", "awaaz kam karo", "volume kam karo", "sound dheema karo") -> {
                getSystemService(android.media.AudioManager::class.java)?.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_LOWER, android.media.AudioManager.FLAG_SHOW_UI)
                "Music volume kam kar diya."
            }
            else -> null
        }
    }

    private fun resolveMediaVoiceRequest(raw: String): Pair<String, String>? {
        val command = raw.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("hey karen ")
            .removePrefix("karen ")
            .trim()
        return when {
            command in setOf("play similar songs", "play songs like this", "same vibe", "aise hi gaane chalao", "isi jaise gaane chalao", "more like this") -> {
                val current = MusicEngineService.live?.track()
                if (current == null) return null
                "audio" to KarenMusicIntelligence.fallbackQuery(current)
            }
            command == "play music" || command == "open music" || command == "open music library" ->
                "audio" to ""
            command == "play movies" || command == "open movies" || command == "open movies library" ->
                "movies" to ""
            command.startsWith("play song ") -> "audio" to command.removePrefix("play song ").trim()
            command.startsWith("play music ") -> "audio" to command.removePrefix("play music ").trim()
            command.startsWith("search song ") -> "audio" to command.removePrefix("search song ").trim()
            command.startsWith("search music ") -> "audio" to command.removePrefix("search music ").trim()
            command.startsWith("bajao ") -> "audio" to command.removePrefix("bajao ").trim()
            command.startsWith("play ") && command != "play music" && command != "play movies" -> "audio" to command.removePrefix("play ").trim()
            command.startsWith("gaana chalao ") -> "audio" to command.removePrefix("gaana chalao ").trim()
            command.startsWith("play movie ") -> "movies" to command.removePrefix("play movie ").trim()
            command.startsWith("search movie ") -> "movies" to command.removePrefix("search movie ").trim()
            command.startsWith("search movies ") -> "movies" to command.removePrefix("search movies ").trim()
            else -> null
        }
    }

    private fun resolveModuleCommand(raw: String): Pair<Class<out Activity>, String>? {
        val command = raw.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("hey karen ")
            .removePrefix("karen ")
            .removePrefix("please ")
            .trim()

        if (command in setOf("open notifications", "show notifications", "open quick settings", "show quick settings", "go back", "press back", "back")) return null

        val isNavigation = command.startsWith("open ") || command.startsWith("go to ") ||
            command.startsWith("show ") || command.startsWith("launch ") ||
            command.startsWith("take me to ")
        if (!isNavigation) return null

        return when {
            listOf("music", "movie", "movies", "media").any { command.contains(it) } ->
                MediaLibraryActivity::class.java to "Music & Movies Library"
            command.contains("app builder") || command.contains("app review") ->
                AppBuilderActivity::class.java to "App Builder"
            command.contains("coding") || command.contains("code studio") ->
                CodingStudioActivity::class.java to "Coding Studio"
            command.contains("website") || command.contains("web studio") ->
                WebsiteStudioActivity::class.java to "Website Studio"
            command.contains("creator") || command.contains("video studio") ->
                CreatorStudioActivity::class.java to "Creator Studio"
            command.contains("tool") || command.contains("vision") ->
                ToolsDashboardActivity::class.java to "Tools & Vision"
            command.contains("identity") || command.contains("persona") ->
                PersonasActivity::class.java to "KAREN Identity"
            command.contains("project") ->
                ProjectsManagerActivity::class.java to "Projects Manager"
            command.contains("automation") || command.contains("bridge") ->
                AutomationDashboardActivity::class.java to "Automation"
            command.contains("memory") ->
                MemoryManagerActivity::class.java to "Memory Manager"
            command.contains("history") || command.contains("logs") ->
                TaskHistoryActivity::class.java to "Task History"
            command.contains("model") || command.contains("provider") ->
                ModelManagerActivity::class.java to "AI Models"
            command.contains("permission") ->
                PermissionsManagerActivity::class.java to "Permissions Manager"
            command.contains("setting") || command.contains("api") ->
                SettingsApiActivity::class.java to "Settings"
            command.contains("dashboard") || command.contains("home") || command == "open karen" ->
                MainDashboardActivity::class.java to "KAREN Dashboard"
            else -> null
        }
    }

    private suspend fun handleAgentControlCommand(raw: String): String? {
        val command = raw.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return when {
            command in setOf("pause task", "pause current task", "karen pause task") -> {
                locator.multiStepExecutor.pause()
                "Pausing the current task."
            }
            command in setOf("resume task", "continue task", "karen resume task") -> {
                locator.multiStepExecutor.resume()
                "Resuming the current task."
            }
            command in setOf("stop task", "cancel task", "karen stop task") -> {
                locator.multiStepExecutor.cancel()
                "Stopping the current task."
            }
            command in setOf("stop speaking", "karen stop speaking", "mute karen") -> {
                locator.voiceEngine.bargeInStopSpeaking()
                "Voice output stopped."
            }
            command in setOf("enable continuous voice", "turn on continuous voice") -> {
                locator.preferences.updateSettings { it.copy(continuousConversation = true) }
                "Continuous voice mode enabled."
            }
            command in setOf("disable continuous voice", "turn off continuous voice") -> {
                locator.preferences.updateSettings { it.copy(continuousConversation = false) }
                "Continuous voice mode disabled."
            }
            command in setOf("enable voice output", "turn on voice output") -> {
                locator.preferences.updateSettings { it.copy(voiceOutputEnabled = true) }
                "Voice responses enabled."
            }
            command in setOf("disable voice output", "turn off voice output") -> {
                locator.preferences.updateSettings { it.copy(voiceOutputEnabled = false) }
                "Voice responses disabled."
            }
            command in setOf("go back", "press back", "back") -> {
                val service = FridayAccessibilityService.instance
                if (service?.executeGlobalCommand("BACK") == true) "Going back."
                else "To use voice navigation outside KAREN, enable KAREN Screen & Automation in Android Accessibility settings."
            }
            command in setOf("open notifications", "show notifications") -> {
                val service = FridayAccessibilityService.instance
                if (service?.executeGlobalCommand("NOTIFICATIONS") == true) "Opening notifications."
                else "Enable KAREN Screen & Automation in Android Accessibility settings first."
            }
            command in setOf("open quick settings", "show quick settings") -> {
                val service = FridayAccessibilityService.instance
                if (service?.executeGlobalCommand("QUICK_SETTINGS") == true) "Opening quick settings."
                else "Enable KAREN Screen & Automation in Android Accessibility settings first."
            }
            else -> null
        }
    }

    override fun onDestroy() {
        locator.voiceEngine.setCallback(null)
        super.onDestroy()
    }

    private class MessageAdapter : RecyclerView.Adapter<MessageAdapter.VH>() {
        private val items = mutableListOf<MessageEntity>()
        fun submit(newItems: List<MessageEntity>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        class VH(val b: ItemMessageBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemMessageBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val msg = items[position]
            val isUser = msg.role == "user"
            val parentLayout = holder.b.root as LinearLayout
            parentLayout.gravity = if (isUser) Gravity.END else Gravity.START
            holder.b.messageBubbleContainer.setBackgroundResource(
                if (isUser) R.drawable.bg_bubble_user else R.drawable.bg_bubble_ai
            )
            holder.b.messageMetaText.text = if (isUser) "YOU" else "${msg.personaId} • ${msg.modelUsed ?: "core"}"
            holder.b.messageBodyText.text = msg.content
        }
    }

    companion object {
        const val EXTRA_START_LISTENING = "start_listening"
    }
}
