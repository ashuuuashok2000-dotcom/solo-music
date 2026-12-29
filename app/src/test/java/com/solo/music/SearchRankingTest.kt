package com.solo.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRankingTest {
    private fun track(
        id: String,
        title: String,
        creator: String = "Artist",
        album: String = "",
        language: String = "",
        aliases: String = "",
        tags: String = ""
    ) = MusicTrack(
        id = id,
        title = title,
        creator = creator,
        audioUrl = "https://audio.example.org/$id.mp3",
        source = "Test catalog",
        license = "CC BY 4.0",
        licenseUrl = "https://creativecommons.org/licenses/by/4.0/",
        landingUrl = "https://catalog.example.org/$id",
        album = album,
        language = language,
        searchAliases = aliases,
        tags = tags
    )

    @Test
    fun exactTitleRanksBeforePartialMatch() {
        val exact = track("exact", "Anbe Sivam")
        val partial = track("partial", "Anbe Sivam Theme")
        val result = SearchRanking.rank("Anbe Sivam", listOf(partial, exact))
        assertEquals(listOf("exact", "partial"), result.map { it.id })
    }

    @Test
    fun unrelatedTracksAreFiltered() {
        val related = track("related", "Anbe Sivam", language = "Tamil")
        val unrelated = track("unrelated", "Ocean Waves", language = "English")
        val result = SearchRanking.rank("Anbe Sivam", listOf(unrelated, related))
        assertEquals(listOf("related"), result.map { it.id })
    }

    @Test
    fun tamilLanguageQueryPrioritizesTamilMetadata() {
        val tamil = track("tamil", "Song One", language = "Tamil")
        val hindi = track("hindi", "Song One", language = "Hindi")
        val result = SearchRanking.rank("Tamil songs", listOf(hindi, tamil))
        assertTrue(result.isNotEmpty())
        assertEquals("tamil", result.first().id)
    }

    @Test
    fun albumAndAliasMetadataCanMatch() {
        val item = track("album", "Track 01", album = "Vinnaithaandi Varuvaayaa",
            language = "Tamil", aliases = "VTV soundtrack", tags = "A R Rahman")
        val result = SearchRanking.rank("VTV soundtrack", listOf(item))
        assertEquals(listOf("album"), result.map { it.id })
    }
}
