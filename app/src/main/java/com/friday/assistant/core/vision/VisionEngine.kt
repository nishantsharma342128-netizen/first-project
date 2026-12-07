package com.friday.assistant.core.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import com.friday.assistant.core.ai.ModelRouter
import com.friday.assistant.core.ai.model.AiRequest
import com.friday.assistant.core.ai.model.ChatTurn
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

data class VisionAnalysisResult(
    val extractedOcrText: String,
    val aiExplanation: String
)

/**
 * Vision, OCR, and PDF Document Analysis engine.
 * Combines ML Kit on-device OCR, Android PdfRenderer, and multimodal cloud reasoning.
 */
class VisionEngine(
    private val context: Context,
    private val modelRouter: ModelRouter
) {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun recognizeText(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                cont.resume(visionText.text.trim())
            }
            .addOnFailureListener {
                cont.resume("")
            }
    }

    suspend fun analyzeBitmapWithQuestion(
        bitmap: Bitmap,
        question: String
    ): Result<VisionAnalysisResult> = withContext(Dispatchers.IO) {
        val ocrText = recognizeText(bitmap)
        val scaled = scaleBitmap(bitmap, maxDim = 1024)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        val base64Jpeg = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

        val prompt = buildString {
            appendLine("User question about the captured scene/image:")
            appendLine(question.ifBlank { "Describe what you see and summarize any readable text." })
            if (ocrText.isNotBlank()) {
                appendLine()
                appendLine("On-device OCR detected text:")
                appendLine(ocrText)
            }
        }

        val aiRes = modelRouter.complete(
            AiRequest(
                messages = listOf(
                    ChatTurn("system", "You are FRIDAY Vision Engine. Analyze the provided image and OCR text accurately."),
                    ChatTurn("user", prompt)
                ),
                taskCategory = "MULTIMODAL",
                imageBase64Jpeg = base64Jpeg
            )
        )

        aiRes.map { resp ->
            VisionAnalysisResult(
                extractedOcrText = ocrText,
                aiExplanation = resp.content
            )
        }
    }

    suspend fun readPdfText(uri: Uri, maxPages: Int = 12): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r")
                ?: throw IllegalStateException("Unable to open PDF file descriptor.")
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val pageCount = renderer.pageCount.coerceAtMost(maxPages)
                    val out = StringBuilder()
                    for (i in 0 until pageCount) {
                        renderer.openPage(i).use { page ->
                            val bmp = Bitmap.createBitmap(
                                (page.width * 1.5f).toInt().coerceAtLeast(600),
                                (page.height * 1.5f).toInt().coerceAtLeast(800),
                                Bitmap.Config.ARGB_8888
                            )
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val pageText = recognizeText(bmp)
                            bmp.recycle()
                            out.appendLine("=== Page ${i + 1} ===")
                            out.appendLine(pageText.ifBlank { "[No selectable/OCR text detected on page ${i + 1}]" })
                            out.appendLine()
                        }
                    }
                    if (renderer.pageCount > maxPages) {
                        out.appendLine("... (${renderer.pageCount - maxPages} additional pages truncated)")
                    }
                    out.toString().trim()
                }
            }
        }
    }

    suspend fun loadBitmapFromUri(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()
    }

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val ratio = minOf(maxDim.toFloat() / src.width, maxDim.toFloat() / src.height)
        if (ratio >= 1f) return src
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }
}
