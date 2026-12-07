package com.friday.assistant.core.browser

import com.friday.assistant.core.ai.AiBrain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class WebPageSnapshot(
    val url: String,
    val title: String,
    val extractedText: String,
    val aiSummary: String
)

/**
 * Smart Browser & AI Web Agent: fetches live HTML, strips markup cleanly,
 * and summarizes or answers questions about the page.
 */
class BrowserAgent(private val aiBrain: AiBrain) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun fetchAndAnalyze(url: String, question: String? = null): Result<WebPageSnapshot> = withContext(Dispatchers.IO) {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        runCatching {
            val req = Request.Builder()
                .url(normalized)
                .addHeader("User-Agent", "FRIDAY-WebAgent/2.0 (Android)")
                .build()
            val html = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            val title = Regex("<title>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { normalized }
            val cleanText = html
                .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(7000)

            val prompt = if (question.isNullOrBlank()) {
                "Summarize the key information from this webpage ($title - $normalized):\n\n$cleanText"
            } else {
                "Answer '$question' using only this webpage ($title - $normalized):\n\n$cleanText"
            }

            val summary = aiBrain.completeTaskPrompt(
                "You are FRIDAY Smart Browser Agent. Provide accurate, concise answers grounded in the extracted page text.",
                prompt,
                taskCategory = "FAST_CHAT"
            ).fold(
                onSuccess = { it.content },
                onFailure = { "AI summary unavailable (${it.message}). Extracted text preview:\n${cleanText.take(600)}" }
            )
            WebPageSnapshot(normalized, title, cleanText, summary)
        }
    }
}
