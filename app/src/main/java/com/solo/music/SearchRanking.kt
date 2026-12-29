package com.solo.music

import java.text.Normalizer
import java.util.Locale

object SearchRanking {
    private val tamilRange = Regex("[\\u0B80-\\u0BFF]")
    private val tokenPattern = Regex("[\\p{L}\\p{N}]+")
    private val languageHints = listOf(
        "tamil" to listOf("tamil", "tamizh", "தமிழ்", "kollywood"),
        "hindi" to listOf("hindi", "bollywood", "हिन्दी", "हिंदी"),
        "malayalam" to listOf("malayalam", "മലയാളം"),
        "telugu" to listOf("telugu", "తెలుగు"),
        "kannada" to listOf("kannada", "ಕನ್ನಡ"),
        "english" to listOf("english")
    )

    fun rank(query: String, tracks: List<MusicTrack>): List<MusicTrack> {
        val q = normalize(query)
        if (q.isBlank()) return emptyList()
        val queryTokens = tokenPattern.findAll(q).map { it.value }.filter { it.length > 1 }.toSet()
        val explicitLanguage = languageHints.firstOrNull { (_, hints) ->
            hints.any { normalize(it) in q }
        }?.first
        val tamilQuery = tamilRange.containsMatchIn(query) ||
            listOf("tamil", "tamizh", "kollywood").any { normalize(it) in q }

        return tracks.distinctBy { it.id }
            .map { track -> track to score(track, q, queryTokens, explicitLanguage, tamilQuery) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<MusicTrack, Int>> { it.second }
                .thenBy { it.first.title.lowercase(Locale.ROOT) })
            .map { it.first }
    }

    private fun score(
        track: MusicTrack,
        q: String,
        queryTokens: Set<String>,
        explicitLanguage: String?,
        tamilQuery: Boolean
    ): Int {
        val title = normalize(track.title)
        val creator = normalize(track.creator)
        val album = normalize(track.album)
        val aliases = normalize(track.searchAliases)
        val tags = normalize(track.tags)
        val language = normalize(track.language)
        val source = normalize(track.source)
        val combined = "$title $creator $album $aliases $tags $language $source"
        val titleTokens = tokenPattern.findAll(title).map { it.value }.toSet()
        val creatorTokens = tokenPattern.findAll(creator).map { it.value }.toSet()
        val albumTokens = tokenPattern.findAll(album).map { it.value }.toSet()
        val tagTokens = tokenPattern.findAll(tags).map { it.value }.toSet()

        var score = 0
        if (title == q) score += 1200
        if (title.startsWith(q)) score += 700
        if (title.contains(q)) score += 520
        if (creator == q) score += 460
        if (creator.contains(q)) score += 320
        if (album == q) score += 440
        if (album.contains(q)) score += 270
        if (aliases.contains(q)) score += 400
        score += queryTokens.intersect(titleTokens).size * 100
        score += queryTokens.intersect(creatorTokens).size * 55
        score += queryTokens.intersect(albumTokens).size * 45
        score += queryTokens.intersect(tagTokens).size * 25
        if (queryTokens.isNotEmpty() && queryTokens.all { it in combined }) score += 140

        val isTamil = language.contains("tamil") || language == "ta" ||
            tamilRange.containsMatchIn(track.title) || tamilRange.containsMatchIn(track.creator) ||
            tamilRange.containsMatchIn(track.album) || tamilRange.containsMatchIn(track.tags) ||
            listOf("tamil", "tamizh", "kollywood").any { normalize(it) in combined }

        if (explicitLanguage != null) {
            val matches = when (explicitLanguage) {
                "tamil" -> isTamil
                "hindi" -> language.contains("hindi") || "bollywood" in combined
                "malayalam" -> language.contains("malayalam")
                "telugu" -> language.contains("telugu")
                "kannada" -> language.contains("kannada")
                else -> language.contains("english")
            }
            if (matches) score += 700 else score -= 300
        } else if (isTamil && score > 0) {
            score += if (tamilQuery) 250 else 65
        }
        return score
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
}
