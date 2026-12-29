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
        val queryTokens = tokenPattern.findAll(q).map { it.value }.filter { it.length > 1 }.toSet()
        val explicitLanguage = languageHints.firstOrNull { (_, hints) ->
            hints.any { normalize(it) in q }
        }?.first
        val tamilQuery = tamilRange.containsMatchIn(query) ||
            listOf("tamil", "tamizh", "kollywood").any { normalize(it) in q }

        return tracks.distinctBy { it.id }.sortedWith(
            compareByDescending<MusicTrack> { track ->
                val title = normalize(track.title)
                val creator = normalize(track.creator)
                val combined = "$title $creator ${normalize(track.source)}"
                val titleTokens = tokenPattern.findAll(title).map { it.value }.toSet()
                val creatorTokens = tokenPattern.findAll(creator).map { it.value }.toSet()
                var score = 0
                if (title == q) score += 1000
                if (title.startsWith(q)) score += 650
                if (title.contains(q)) score += 500
                if (creator == q) score += 450
                if (creator.contains(q)) score += 300
                score += queryTokens.intersect(titleTokens).size * 90
                score += queryTokens.intersect(creatorTokens).size * 45
                if (queryTokens.isNotEmpty() && queryTokens.all { it in combined }) score += 120
                val isTamil = tamilRange.containsMatchIn(track.title) || tamilRange.containsMatchIn(track.creator) ||
                    listOf("tamil", "tamizh", "kollywood").any { normalize(it) in normalize(track.title + " " + track.creator) }
                if (explicitLanguage != null) {
                    val matches = when (explicitLanguage) {
                        "tamil" -> isTamil
                        "hindi" -> "hindi" in combined || "bollywood" in combined
                        "malayalam" -> "malayalam" in combined
                        "telugu" -> "telugu" in combined
                        "kannada" -> "kannada" in combined
                        else -> "english" in combined
                    }
                    if (matches) score += 700 else score -= 250
                } else if (isTamil) score += if (tamilQuery) 250 else 65
                score
            }.thenBy { it.title.lowercase(Locale.ROOT) }
        )
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}
