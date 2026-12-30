package com.carlyrics.overlay.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcParserTest {

    @Test
    fun parse_supportsCentisecondsMillisecondsAndMultiTimestamps() {
        val raw = """
            [ti:Test Song]
            [ar:Test Artist]
            [00:10.50]First line
            [00:15.250]Second line
            [00:05.00][00:25.10]Chorus line
        """.trimIndent()

        val parsed = LrcParser.parse(raw)

        assertEquals(4, parsed.size)
        assertEquals(LyricLine(5_000L, "Chorus line"), parsed[0])
        assertEquals(LyricLine(10_500L, "First line"), parsed[1])
        assertEquals(LyricLine(15_250L, "Second line"), parsed[2])
        assertEquals(LyricLine(25_100L, "Chorus line"), parsed[3])
    }

    @Test
    fun findActiveIndex_binarySearchReturnsExpectedLine() {
        val lines = listOf(
            LyricLine(5_000L, "Line 1"),
            LyricLine(10_000L, "Line 2"),
            LyricLine(15_000L, "Line 3")
        )

        assertEquals(-1, LrcParser.findActiveIndex(lines, 4_999L))
        assertEquals(0, LrcParser.findActiveIndex(lines, 5_000L))
        assertEquals(0, LrcParser.findActiveIndex(lines, 9_999L))
        assertEquals(1, LrcParser.findActiveIndex(lines, 10_000L))
        assertEquals(2, LrcParser.findActiveIndex(lines, 99_000L))
    }

    @Test
    fun cleanTrackTitle_stripsRemasteredFeatAndLiveSuffixes() {
        assertEquals(
            "Bohemian Rhapsody",
            LrcParser.cleanTrackTitle("Bohemian Rhapsody - Remastered 2011")
        )
        assertEquals(
            "Blinding Lights",
            LrcParser.cleanTrackTitle("Blinding Lights (feat. Someone)")
        )
        assertEquals(
            "Hotel California",
            LrcParser.cleanTrackTitle("Hotel California (Live)")
        )
    }
}
