package com.friday.assistant.core.creator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import com.friday.assistant.core.ai.AiBrain
import com.friday.assistant.core.security.SecurityApprovalManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.abs

data class TimelineClip(
    val id: String,
    val uriString: String,
    val displayName: String,
    val startMs: Long,
    val endMs: Long,
    val totalDurationMs: Long,
    val transitionAfter: String = "CROSSFADE",
    val filterPreset: String = "CINEMATIC_NEON"
)

data class SubtitleSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class VideoAnalysisReport(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val detectedJumpCuts: List<Pair<Long, Long>>,
    val suggestedEditPlan: String
)

/**
 * FRIDAY Creator / Video Studio Engine.
 * Inspects real Android video tracks, detects silent jump-cut intervals via MediaExtractor+MediaCodec,
 * trims/muxes MP4 segments with MediaMuxer, exports SRT subtitles, renders 3D/gradient thumbnails,
 * and generates AI creator reel plans + YouTube SEO packs.
 */
class CreatorStudioEngine(
    private val context: Context,
    private val aiBrain: AiBrain,
    private val security: SecurityApprovalManager
) {
    suspend fun inspectAndAnalyzeClip(uri: Uri): Result<VideoAnalysisReport> = withContext(Dispatchers.IO) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1080
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1920
            retriever.release()

            val silenceSegments = detectSilentIntervals(uri, durationMs)
            val cutSummary = if (silenceSegments.isEmpty()) {
                "No extended silent pauses detected; clip pacing looks tight."
            } else {
                "Detected ${silenceSegments.size} low-energy/silent segments suitable for AutoCut jump cuts."
            }

            val aiPlan = aiBrain.completeTaskPrompt(
                "You are FRIDAY Creator Studio Director. Create a concise, actionable editing plan (cuts, pacing, B-roll, color grade, captions).",
                "Clip specs: ${width}x${height}, duration=${durationMs}ms. $cutSummary",
                taskCategory = "FAST_CHAT"
            ).fold(
                onSuccess = { it.content },
                onFailure = { "Smart Edit Plan:\n1. Trim ${silenceSegments.size} silent segments.\n2. Apply subtle cyan-teal cinematic grade.\n3. Add bold animated subtitles & hook title in first 2 seconds." }
            )

            VideoAnalysisReport(durationMs, width, height, silenceSegments, aiPlan)
        }
    }

    /**
     * Real MediaMuxer MP4 trim/export for a timeline clip without bloating APK with native FFmpeg binaries.
     */
    suspend fun exportTrimmedMp4(clip: TimelineClip): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(clip.uriString)
            val outFile = File(security.mediaRoot(), "friday_export_${System.currentTimeMillis()}.mp4")
            val extractor = MediaExtractor()
            extractor.setDataSource(context, uri, null)

            val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackIndexMap = mutableMapOf<Int, Int>()
            var maxBufferSize = 512 * 1024

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    val muxTrack = muxer.addTrack(format)
                    trackIndexMap[i] = muxTrack
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }

            if (trackIndexMap.isEmpty()) {
                muxer.release()
                extractor.release()
                error("No supported audio/video tracks found in source.")
            }

            val startUs = clip.startMs * 1000L
            val endUs = clip.endMs * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            muxer.start()

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val info = MediaCodec.BufferInfo()
            while (true) {
                info.offset = 0
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                val sampleTimeUs = extractor.sampleTime
                if (endUs > startUs && sampleTimeUs > endUs) break
                if (sampleTimeUs >= startUs) {
                    info.presentationTimeUs = sampleTimeUs - startUs
                    info.flags = extractor.sampleFlags
                    val trackIdx = trackIndexMap[extractor.sampleTrackIndex]
                    if (trackIdx != null) {
                        muxer.writeSampleData(trackIdx, buffer, info)
                    }
                }
                extractor.advance()
            }

            muxer.stop()
            muxer.release()
            extractor.release()
            outFile
        }
    }

    fun exportSrtSubtitles(segments: List<SubtitleSegment>, title: String): File {
        val outFile = File(security.exportsRoot(), "${title.replace(Regex("[^a-zA-Z0-9_-]"), "_")}.srt")
        val content = buildString {
            segments.forEachIndexed { idx, seg ->
                appendLine(idx + 1)
                appendLine("${formatSrtTime(seg.startMs)} --> ${formatSrtTime(seg.endMs)}")
                appendLine(seg.text)
                appendLine()
            }
        }
        outFile.writeText(content)
        return outFile
    }

    fun renderThumbnailWith3DTitle(headline: String, subtitle: String, accentColorHex: String = "#00E5FF"): File {
        val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 1280f, 720f,
                Color.parseColor("#060B1E"),
                Color.parseColor("#180E38"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, 1280f, 720f, bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(accentColorHex)
            alpha = 60
        }
        canvas.drawCircle(1040f, 180f, 220f, glowPaint)

        // 3D depth shadow text
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2979FF")
            textSize = 86f
            isFakeBoldText = true
        }
        val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 86f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(accentColorHex)
            textSize = 38f
        }
        canvas.drawText(headline.take(26), 88f, 348f, shadowPaint)
        canvas.drawText(headline.take(26), 80f, 340f, mainPaint)
        canvas.drawText(subtitle.take(48), 84f, 415f, subPaint)

        val outFile = File(security.mediaRoot(), "thumb_${System.currentTimeMillis()}.png")
        FileOutputStream(outFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        bmp.recycle()
        return outFile
    }

    suspend fun generateYouTubeSeoAndFacelessScript(topic: String, style: String): Result<String> {
        return aiBrain.completeTaskPrompt(
            "You are FRIDAY YouTube & Faceless Reel Strategist. Generate: 1) Viral Hook & Scene-by-Scene Script, 2) B-Roll & SFX cues, 3) YouTube Title, Description & SEO Tags.",
            "Topic: $topic\nFormat: $style",
            taskCategory = "REASONING"
        ).map { it.content }
    }

    private fun detectSilentIntervals(uri: Uri, durationMs: Long): List<Pair<Long, Long>> {
        if (durationMs <= 1500L) return emptyList()
        val cuts = mutableListOf<Pair<Long, Long>>()
        runCatching {
            val extractor = MediaExtractor()
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    break
                }
            }
            if (audioTrack >= 0) {
                extractor.selectTrack(audioTrack)
                val buf = ByteBuffer.allocate(32 * 1024)
                var silentStartMs = -1L
                while (true) {
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) break
                    val timeMs = extractor.sampleTime / 1000L
                    var sum = 0L
                    for (i in 0 until size.coerceAtMost(512)) {
                        sum += abs(buf.get(i).toInt())
                    }
                    val avgEnergy = sum / size.coerceAtMost(512).coerceAtLeast(1)
                    if (avgEnergy < 8) {
                        if (silentStartMs < 0) silentStartMs = timeMs
                    } else {
                        if (silentStartMs >= 0 && timeMs - silentStartMs >= 900L) {
                            cuts.add(silentStartMs to timeMs)
                        }
                        silentStartMs = -1L
                    }
                    extractor.advance()
                }
            }
            extractor.release()
        }
        return cuts.take(20)
    }

    private fun formatSrtTime(ms: Long): String {
        val h = ms / 3600000
        val m = (ms % 3600000) / 60000
        val s = (ms % 60000) / 1000
        val millis = ms % 1000
        return String.format("%02d:%02d:%02d,%03d", h, m, s, millis)
    }
}
