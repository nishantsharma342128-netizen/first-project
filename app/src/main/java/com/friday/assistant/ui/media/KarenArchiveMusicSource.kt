package com.friday.assistant.ui.media

import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Internet Archive streaming provider used for background same-vibe discovery.
 * Results are restricted to records whose uploader metadata declares CC/public-domain.
 * This is metadata-based filtering, not independent legal verification.
 */
object KarenArchiveMusicSource {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    fun discoverSimilar(seed: KarenTrack, excludedIds: Set<String>, limit: Int = 10): List<KarenTrack> {
        val query = KarenMusicIntelligence.fallbackQuery(seed)
        val terms = listOf(query, seed.title).distinct().filter { it.isNotBlank() }
        for (term in terms) {
            val records = search(term, limit * 2)
            val playable = records.asSequence()
                .filterNot { it.first in excludedIds }
                .mapNotNull { (id, title, license) ->
                    val stream = resolve(id) ?: return@mapNotNull null
                    KarenTrack(
                        id = id,
                        title = title,
                        artist = "Internet Archive",
                        url = stream,
                        license = license,
                        artwork = "https://archive.org/services/img/$id"
                    )
                }.toList()
            val ranked = KarenMusicIntelligence.sameVibe(
                seed = seed,
                candidates = playable,
                history = emptyList(),
                queue = emptyList(),
                disliked = emptyList(),
                limit = limit
            )
            if (ranked.isNotEmpty()) return ranked
            if (playable.isNotEmpty()) return playable.take(limit)
        }
        return emptyList()
    }

    private fun search(term: String, limit: Int): List<Triple<String, String, String>> = try {
        val safe = term.replace("\"", " ").trim()
        val q = URLEncoder.encode("mediatype:audio AND title:($safe)", "UTF-8")
        val request = Request.Builder()
            .url("https://archive.org/advancedsearch.php?q=$q&fl[]=identifier,title,licenseurl&rows=$limit&page=1&output=json")
            .header("User-Agent", "KAREN-AI-Music/1.0")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val docs = JSONObject(response.body?.string().orEmpty())
                .optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
            (0 until docs.length()).mapNotNull { index ->
                val item = docs.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("identifier")
                val title = item.optString("title", id)
                val license = item.optString("licenseurl")
                val allowed = license.contains("publicdomain", true) ||
                    license.contains("creativecommons.org", true) ||
                    license.contains("cc0", true)
                if (id.isBlank() || title.isBlank() || !allowed) null else Triple(id, title, license)
            }
        }
    } catch (_: Throwable) { emptyList() }

    private fun resolve(id: String): String? = try {
        val request = Request.Builder()
            .url("https://archive.org/metadata/$id")
            .header("User-Agent", "KAREN-AI-Music/1.0")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val files = JSONObject(response.body?.string().orEmpty()).optJSONArray("files") ?: return null
            val name = (0 until files.length()).asSequence()
                .mapNotNull { files.optJSONObject(it) }
                .filter { file ->
                    val n = file.optString("name").lowercase()
                    file.optString("source") != "metadata" &&
                        (n.endsWith(".mp3") || n.endsWith(".ogg") || n.endsWith(".m4a"))
                }
                .sortedBy { it.optString("name").length }
                .map { it.optString("name") }
                .firstOrNull() ?: return null
            "https://archive.org/download/$id/" + Uri.encode(name)
        }
    } catch (_: Throwable) { null }
}
