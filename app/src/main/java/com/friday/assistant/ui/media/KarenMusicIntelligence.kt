package com.friday.assistant.ui.media

/**
 * Personalised, lightweight music ranking adapted from the supplied reference project's
 * Taste/MusicVibe rules. It only ranks tracks already discovered by KAREN; it never
 * fabricates a stream URL or bypasses a provider's playback rules.
 */
object KarenMusicIntelligence {
    fun forYou(
        favourites: List<KarenTrack>,
        history: List<KarenTrack>,
        disliked: List<KarenTrack>,
        limit: Int = 30
    ): List<KarenTrack> {
        val blocked = disliked.map { it.id }.toSet()
        val favIds = favourites.map { it.id }.toSet()
        val recentRank = history.mapIndexed { index, track -> track.id to index }.toMap()
        val candidates = (favourites + history)
            .filterNot { it.id in blocked }
            .distinctBy { it.id }
        val ranked = candidates.sortedByDescending { track ->
            (if (track.id in favIds) 1000 else 0) +
                (history.size - (recentRank[track.id] ?: history.size)) * 4 +
                if (track.artist.isNotBlank()) 2 else 0
        }
        return interleaveArtists(ranked).take(limit)
    }

    fun sameVibe(
        seed: KarenTrack,
        candidates: List<KarenTrack>,
        history: List<KarenTrack>,
        queue: List<KarenTrack>,
        disliked: List<KarenTrack>,
        limit: Int = 12
    ): List<KarenTrack> {
        val blocked = (history + queue + disliked).map { it.id }.toSet()
        val artist = mainArtist(seed.artist)
        val tokens = words(seed.title)
        return candidates.asSequence()
            .filter { it.id != seed.id && it.id !in blocked }
            .map { it to similarity(seed, artist, tokens, it) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.id }
            .take(limit)
            .toList()
    }

    fun fallbackQuery(seed: KarenTrack): String {
        val artist = mainArtist(seed.artist)
        if (artist.isNotBlank() && !artist.equals("Internet Archive", true)) return "$artist songs"
        val clean = seed.title.replace(Regex("(?i)\\b(official|video|lyrics?|audio|full song)\\b"), " ")
            .replace(Regex("[^a-zA-Z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        return if (clean.isBlank()) "similar music" else "$clean similar songs"
    }

    private fun similarity(seed: KarenTrack, seedArtist: String, seedWords: Set<String>, other: KarenTrack): Int {
        var score = 0
        val artist = mainArtist(other.artist)
        if (seedArtist.isNotBlank() && artist.equals(seedArtist, true)) score += 100
        val overlap = words(other.title).intersect(seedWords).size
        score += overlap * 12
        if (other.artist.isNotBlank() && seed.artist.isNotBlank() &&
            other.artist.equals(seed.artist, true)) score += 40
        return score
    }

    private fun mainArtist(value: String): String =
        value.split(Regex("\\s*(?:,|&| and | x | feat\\.? | ft\\.? )\\s*", RegexOption.IGNORE_CASE))
            .firstOrNull { it.isNotBlank() && !it.equals("Various Artists", true) }?.trim().orEmpty()

    private fun words(value: String): Set<String> =
        value.lowercase().split(Regex("[^a-z0-9]+"))
            .filter { it.length > 2 && it !in setOf("the", "and", "official", "song", "audio", "video", "lyrics") }
            .toSet()

    private fun interleaveArtists(input: List<KarenTrack>): List<KarenTrack> {
        val remaining = input.toMutableList()
        val output = mutableListOf<KarenTrack>()
        var lastArtist = ""
        while (remaining.isNotEmpty()) {
            val index = remaining.indexOfFirst { !it.artist.equals(lastArtist, true) }
                .takeIf { it >= 0 } ?: 0
            val next = remaining.removeAt(index)
            output += next
            lastArtist = next.artist
        }
        return output
    }
}
