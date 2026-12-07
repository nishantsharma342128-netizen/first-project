package com.friday.assistant.ui.tools

import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.core.security.RiskLevel
import com.friday.assistant.databinding.ActivityToolsDashboardBinding
import com.friday.assistant.service.MusicPlaybackService
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ToolsDashboardActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityToolsDashboardBinding
    private var torchOn = false

    private val pdfPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        binding.toolOutputText.text = "Extracting PDF pages..."
        lifecycleScope.launch {
            val res = locator.visionEngine.readPdfText(uri)
            res.fold(
                onSuccess = { text ->
                    val q = binding.toolParamEdit.text.toString().trim()
                    if (q.isNotBlank()) {
                        val aiAns = locator.aiBrain.completeTaskPrompt(
                            "Answer the user question from this PDF content.",
                            "Question: $q\n\nPDF Text:\n${text.take(6000)}"
                        )
                        binding.toolOutputText.text = aiAns.fold(
                            onSuccess = { "${it.content}\n\n--- Extracted PDF Text ---\n${text.take(1500)}" },
                            onFailure = { "Extracted PDF Text:\n$text" }
                        )
                    } else {
                        binding.toolOutputText.text = text
                    }
                },
                onFailure = { binding.toolOutputText.text = "PDF error: ${it.message}" }
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityToolsDashboardBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.sceneWebView.settings.javaScriptEnabled = true

        binding.btnCameraVision.setOnClickListener { startActivity(Intent(this, VisionScannerActivity::class.java)) }
        binding.btnSmartBrowser.setOnClickListener {
            val url = binding.toolParamEdit.text.toString().trim().ifBlank { "https://example.com" }
            startActivity(Intent(this, SmartBrowserActivity::class.java).putExtra(SmartBrowserActivity.EXTRA_URL, url))
        }
        binding.btnPickPdf.setOnClickListener { pdfPicker.launch(arrayOf("application/pdf")) }

        binding.btnWebSearch.setOnClickListener {
            val q = binding.toolParamEdit.text.toString().trim().ifBlank { "Android Kotlin Jetpack" }
            runTool("web_search", mapOf("query" to q))
        }
        binding.btnWeather.setOnClickListener {
            val city = binding.toolParamEdit.text.toString().trim().ifBlank { "New Delhi" }
            runTool("weather_live", mapOf("city" to city))
        }
        binding.btnCurrency.setOnClickListener {
            runTool("currency_markets", mapOf("from" to "USD", "to" to "INR", "amount" to "1"))
        }
        binding.btnCricket.setOnClickListener { runTool("cricket_scores", emptyMap()) }
        binding.btnDeviceInfo.setOnClickListener { runTool("device_info", emptyMap()) }
        binding.btnFlashlight.setOnClickListener {
            torchOn = !torchOn
            runTool("flashlight", mapOf("enabled" to torchOn.toString()))
        }

        binding.btnGenerate3D.setOnClickListener {
            val shape = binding.toolParamEdit.text.toString().trim().ifBlank { "Neural Core Cube" }
            lifecycleScope.launch {
                val tool = locator.toolRegistry.get("generate_3d_scene") ?: return@launch
                val res = tool.execute(mapOf("shape" to shape, "color" to "#00E5FF"))
                binding.toolOutputText.text = res.output
                val htmlPath = res.artifacts["htmlPath"]
                if (!htmlPath.isNullOrBlank()) {
                    binding.sceneWebView.visibility = View.VISIBLE
                    binding.sceneWebView.loadUrl("file://$htmlPath")
                }
            }
        }

        binding.btnImageGen.setOnClickListener {
            val prompt = binding.toolParamEdit.text.toString().trim().ifBlank { "Futuristic cyberpunk AI orb dark navy" }
            binding.toolOutputText.text = "Generating image..."
            lifecycleScope.launch {
                val tool = locator.toolRegistry.get("image_generate") ?: return@launch
                val res = tool.execute(mapOf("prompt" to prompt))
                binding.toolOutputText.text = res.output
                val imgPath = res.artifacts["imagePath"]
                if (!imgPath.isNullOrBlank() && File(imgPath).exists()) {
                    binding.generatedImageView.visibility = View.VISIBLE
                    binding.generatedImageView.setImageBitmap(BitmapFactory.decodeFile(imgPath))
                }
            }
        }

        binding.btnMusicSearch.setOnClickListener {
            val q = binding.toolParamEdit.text.toString().trim()
            lifecycleScope.launch {
                val tool = locator.toolRegistry.get("music_search") ?: return@launch
                val res = tool.execute(mapOf("query" to q))
                binding.toolOutputText.text = res.output
                val firstPath = Regex("\\[(.*?)\\]").find(res.output)?.groupValues?.getOrNull(1)
                if (!firstPath.isNullOrBlank()) {
                    startService(
                        Intent(this@ToolsDashboardActivity, MusicPlaybackService::class.java)
                            .setAction(MusicPlaybackService.ACTION_PLAY)
                            .putExtra(MusicPlaybackService.EXTRA_TRACK_PATH, firstPath)
                            .putExtra(MusicPlaybackService.EXTRA_TRACK_TITLE, q.ifBlank { "Local Track" })
                    )
                }
            }
        }

        binding.btnSetWallpaper.setOnClickListener { applyFuturisticWallpaper() }

        binding.btnReadScreen.setOnClickListener {
            val res = locator.automationAgent.readCurrentScreenText()
            binding.toolOutputText.text = res.fold({ it }, { it.message ?: "Enable Accessibility Service in Permissions." })
        }
    }

    private fun runTool(id: String, args: Map<String, String>) {
        binding.toolOutputText.text = "Executing $id..."
        lifecycleScope.launch {
            val tool = locator.toolRegistry.get(id)
            if (tool == null) {
                binding.toolOutputText.text = "Tool '$id' not found."
                return@launch
            }
            val res = tool.execute(args)
            binding.toolOutputText.text = res.output
        }
    }

    private fun applyFuturisticWallpaper() {
        lifecycleScope.launch {
            val approved = locator.security.requestApproval(
                title = "Apply FRIDAY Wallpaper",
                description = "Render and set a futuristic dark-navy neon orb wallpaper on your home screen?",
                actionType = "SET_WALLPAPER",
                riskLevel = RiskLevel.SENSITIVE,
                targetSummary = "System Home Wallpaper"
            )
            if (!approved) return@launch
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
                    val c = Canvas(bmp)
                    val bg = Paint().apply {
                        shader = LinearGradient(0f, 0f, 1080f, 1920f, Color.parseColor("#040711"), Color.parseColor("#11214A"), Shader.TileMode.CLAMP)
                    }
                    c.drawRect(0f, 0f, 1080f, 1920f, bg)
                    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 8f
                        color = Color.parseColor("#00E5FF")
                    }
                    c.drawCircle(540f, 920f, 240f, ring)
                    ring.color = Color.parseColor("#8C52FF")
                    c.drawCircle(540f, 920f, 170f, ring)
                    WallpaperManager.getInstance(this@ToolsDashboardActivity).setBitmap(bmp)
                    bmp.recycle()
                    "Applied custom FRIDAY Neon Orb wallpaper."
                }
            }
            binding.toolOutputText.text = result.fold({ it }, { "Wallpaper error: ${it.message}" })
        }
    }
}
