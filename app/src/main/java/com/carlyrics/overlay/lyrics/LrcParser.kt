package com.carlyrics.overlay.lyrics

data class LyricLine(
    val timeMs: Long,
    val text: String
)

object LrcParser {

    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?]""")
    private val OFFSET_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

    private val PAREN_SUFFIX_REGEX = Regex(
        """\s*[\(\[]\s*(?:feat\.?|ft\.?|featuring|remaster(?:ed)?|live|deluxe|radio\s+edit|single\s+version|album\s+version|explicit|bonus\s+track|acoustic|mono|stereo|\d{4}\s+remaster(?:ed)?|version)[^\)\]]*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val DASH_SUFFIX_REGEX = Regex(
        """\s+[-–—]\s*(?:(?:\d{4}\s+)?remaster(?:ed)?(?:\s+.*)?|live(?:\s+.*)?|radio\s+edit|single\s+version|deluxe(?:\s+.*)?|acoustic(?:\s+.*)?|bonus\s+track|mono|stereo|from\s+.*|feat\.?\s+.*|ft\.?\s+.*)$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Parses standard LRC format supporting [mm:ss.xx], [mm:ss.xxx], [mm:ss],
     * multiple timestamps per line, and optional [offset:±ms] header tag.
     */
    fun parse(lrcContent: String): List<LyricLine> {
        if (lrcContent.isBlank()) return emptyList()

        var globalOffsetMs = 0L
        val lines = mutableListOf<LyricLine>()

        lrcContent.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach

            val offsetMatch = OFFSET_REGEX.find(trimmed)
            if (offsetMatch != null) {
                globalOffsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }

            val matches = TIMESTAMP_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) return@forEach

            val lyricText = trimmed.replace(TIMESTAMP_REGEX, "").trim()
            if (lyricText.isEmpty()) return@forEach

            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = match.groupValues[3]
                val millis = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val timestampMs = (minutes * 60_000L + seconds * 1_000L + millis - globalOffsetMs)
                    .coerceAtLeast(0L)
                lines.add(LyricLine(timeMs = timestampMs, text = lyricText))
            }
        }

        return lines.sortedBy { it.timeMs }
    }

    /**
     * Binary search for the active lyric line index at [positionMs].
     * Returns -1 if [positionMs] is before the first lyric line or [lines] is empty.
     */
    fun findActiveIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || positionMs < lines[0].timeMs) return -1

        var low = 0
        var high = lines.lastIndex
        var result = -1

        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    /**
     * Strips common streaming metadata suffixes like "- Remastered", "(feat. ...)", "(Live)", etc.
     * to improve fallback search hit rates on LRCLIB.
     */
    fun cleanTrackTitle(rawTitle: String): String {
        var cleaned = rawTitle.trim()
        cleaned = cleaned.replace(PAREN_SUFFIX_REGEX, "")
        cleaned = cleaned.replace(DASH_SUFFIX_REGEX, "")
        cleaned = cleaned.replace(Regex("""\s{2,}"""), " ").trim()
        return cleaned.ifEmpty { rawTitle.trim() }
    }

    /**
     * Extracts the primary artist name if multiple artists are comma-separated.
     */
    fun cleanArtistName(rawArtist: String): String {
        val primary = rawArtist.split(",", ";", " feat.", " ft.", ignoreCase = true)
            .firstOrNull()
            ?.trim()
        return if (!primary.isNullOrEmpty()) primary else rawArtist.trim()
    }
}
