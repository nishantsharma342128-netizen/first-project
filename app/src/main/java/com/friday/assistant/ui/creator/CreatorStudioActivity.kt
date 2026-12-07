package com.friday.assistant.ui.creator

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.friday.assistant.core.creator.SubtitleSegment
import com.friday.assistant.core.creator.TimelineClip
import com.friday.assistant.databinding.ActivityCreatorStudioBinding
import com.friday.assistant.ui.common.BaseFridayActivity
import kotlinx.coroutines.launch
import java.util.UUID

class CreatorStudioActivity : BaseFridayActivity() {

    private lateinit var binding: ActivityCreatorStudioBinding
    private val clips = mutableListOf<TimelineClip>()

    private val videoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        binding.creatorOutputText.text = "Analyzing audio waveform for jump cuts & AI edit plan..."
        lifecycleScope.launch {
            val res = locator.creatorStudio.inspectAndAnalyzeClip(uri)
            res.fold(
                onSuccess = { report ->
                    val clip = TimelineClip(
                        id = UUID.randomUUID().toString(),
                        uriString = uri.toString(),
                        displayName = "Clip_${clips.size + 1}",
                        startMs = 0L,
                        endMs = report.durationMs,
                        totalDurationMs = report.durationMs
                    )
                    clips.add(clip)
                    binding.timelineSummaryText.text =
                        "Timeline (${clips.size} clip): ${report.width}x${report.height} • ${report.durationMs / 1000}s • ${report.detectedJumpCuts.size} auto jump-cuts detected"
                    binding.creatorOutputText.text = buildString {
                        appendLine("Detected Silent Jump-Cut Segments: ${report.detectedJumpCuts.size}")
                        report.detectedJumpCuts.take(8).forEach { (s, e) -> appendLine("• Cut ${s}ms -> ${e}ms") }
                        appendLine("\nAI Smart Edit Plan:\n${report.suggestedEditPlan}")
                    }
                },
                onFailure = { binding.creatorOutputText.text = "Video analysis failed: ${it.message}" }
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCreatorStudioBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnPickVideoClip.setOnClickListener { videoPicker.launch("video/*") }

        binding.btnExportClipMp4.setOnClickListener {
            val clip = clips.firstOrNull()
            if (clip == null) {
                binding.creatorOutputText.text = "Import a video clip first."
                return@setOnClickListener
            }
            binding.creatorOutputText.text = "Muxing trimmed MP4 export..."
            lifecycleScope.launch {
                val trimClip = if (clip.totalDurationMs > 3000) clip.copy(endMs = clip.totalDurationMs - 500) else clip
                val res = locator.creatorStudio.exportTrimmedMp4(trimClip)
                binding.creatorOutputText.text = res.fold(
                    onSuccess = { "Exported MP4 via Android MediaMuxer:\n${it.absolutePath}" },
                    onFailure = { "MP4 export error: ${it.message}" }
                )
            }
        }

        binding.btnRenderThumbnail.setOnClickListener {
            val headline = binding.creatorHeadlineEdit.text.toString().trim().ifBlank { "AI FUTURE 2026" }
            val file = locator.creatorStudio.renderThumbnailWith3DTitle(headline, "Created with FRIDAY Creator Studio")
            binding.thumbnailPreviewImage.visibility = View.VISIBLE
            binding.thumbnailPreviewImage.setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
            binding.creatorOutputText.text = "Rendered 1280x720 3D Title Thumbnail:\n${file.absolutePath}"
        }

        binding.btnExportSrt.setOnClickListener {
            val headline = binding.creatorHeadlineEdit.text.toString().trim().ifBlank { "Welcome to FRIDAY Creator Studio" }
            val srtFile = locator.creatorStudio.exportSrtSubtitles(
                listOf(
                    SubtitleSegment(0, 2500, headline),
                    SubtitleSegment(2600, 5500, "Auto-timed captions generated locally.")
                ),
                "friday_captions"
            )
            binding.creatorOutputText.text = "Exported SRT subtitle track:\n${srtFile.absolutePath}"
        }

        binding.btnGenerateYouTubeSeo.setOnClickListener {
            val topic = binding.creatorHeadlineEdit.text.toString().trim().ifBlank { "How AI Agents Build Android Apps" }
            binding.creatorOutputText.text = "Generating Faceless Reel script & YouTube SEO pack..."
            lifecycleScope.launch {
                val res = locator.creatorStudio.generateYouTubeSeoAndFacelessScript(topic, "Faceless Tech Short / Reel")
                binding.creatorOutputText.text = res.fold({ it }, { "SEO generation failed: ${it.message}" })
            }
        }
    }
}
