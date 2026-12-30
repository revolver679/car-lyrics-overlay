package com.carlyrics.overlay.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs

sealed class LyricsResult {
    data class Found(val lines: List<LyricLine>) : LyricsResult()
    data object NotAvailable : LyricsResult()
    data object OfflineError : LyricsResult()
}

class LrcFetcher(
    private val client: OkHttpClient = defaultClient()
) {

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<String, LyricsResult>(CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsResult>?): Boolean {
            return size > CACHE_CAPACITY
        }
    }

    suspend fun fetchLyrics(
        artist: String,
        title: String,
        durationMs: Long = 0L
    ): LyricsResult = withContext(Dispatchers.IO) {
        val normalizedArtist = artist.trim()
        val normalizedTitle = title.trim()
        if (normalizedTitle.isEmpty()) return@withContext LyricsResult.NotAvailable

        val cacheKey = buildCacheKey(normalizedArtist, normalizedTitle)
        synchronized(cacheLock) {
            lruCache[cacheKey]?.let { cached ->
                return@withContext cached
            }
        }

        val fetched = try {
            val directLines = fetchDirect(normalizedArtist, normalizedTitle)
            if (!directLines.isNullOrEmpty()) {
                LyricsResult.Found(directLines)
            } else {
                val fallbackLines = fetchFallbackSearch(normalizedArtist, normalizedTitle, durationMs)
                if (!fallbackLines.isNullOrEmpty()) {
                    LyricsResult.Found(fallbackLines)
                } else {
                    LyricsResult.NotAvailable
                }
            }
        } catch (_: IOException) {
            LyricsResult.OfflineError
        } catch (_: Exception) {
            LyricsResult.NotAvailable
        }

        // Cache successful hits and confirmed NotAvailable; avoid caching transient offline errors
        if (fetched !is LyricsResult.OfflineError) {
            synchronized(cacheLock) {
                lruCache[cacheKey] = fetched
            }
        }

        fetched
    }

    private fun fetchDirect(artist: String, title: String): List<LyricLine>? {
        val url = "$BASE_URL/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("artist_name", artist)
            .addQueryParameter("track_name", title)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            val json = JSONObject(body)
            val synced = json.optString("syncedLyrics", "")
            if (synced.isBlank() || synced == "null") return null
            return LrcParser.parse(synced).takeIf { it.isNotEmpty() }
        }
    }

    private fun fetchFallbackSearch(
        artist: String,
        title: String,
        durationMs: Long
    ): List<LyricLine>? {
        val cleanedTitle = LrcParser.cleanTrackTitle(title)
        val cleanedArtist = LrcParser.cleanArtistName(artist)
        val query = listOf(cleanedArtist, cleanedTitle)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        if (query.isBlank()) return null

        val url = "$BASE_URL/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            val array = JSONArray(body)
            return selectBestSearchMatch(array, cleanedArtist, cleanedTitle, durationMs)
        }
    }

    private fun selectBestSearchMatch(
        results: JSONArray,
        cleanedArtist: String,
        cleanedTitle: String,
        durationMs: Long
    ): List<LyricLine>? {
        var bestLines: List<LyricLine>? = null
        var bestScore = Int.MIN_VALUE
        val targetDurationSec = if (durationMs > 0L) durationMs / 1000.0 else -1.0
        val lowerArtist = cleanedArtist.lowercase()
        val lowerTitle = cleanedTitle.lowercase()

        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val synced = item.optString("syncedLyrics", "")
            if (synced.isBlank() || synced == "null") continue

            val parsed = LrcParser.parse(synced)
            if (parsed.isEmpty()) continue

            var score = 0
            val itemArtist = item.optString("artistName", "").lowercase()
            val itemTrack = item.optString("trackName", "").lowercase()
            val itemDurationSec = item.optDouble("duration", -1.0)

            if (lowerTitle.isNotEmpty() && (itemTrack == lowerTitle || itemTrack.contains(lowerTitle))) {
                score += 50
            }
            if (lowerArtist.isNotEmpty() && (itemArtist == lowerArtist || itemArtist.contains(lowerArtist))) {
                score += 40
            }
            if (targetDurationSec > 0 && itemDurationSec > 0) {
                val diffSec = abs(targetDurationSec - itemDurationSec)
                score += when {
                    diffSec <= 2.0 -> 30
                    diffSec <= 5.0 -> 15
                    diffSec <= 10.0 -> 5
                    else -> -20
                }
            }

            if (score > bestScore) {
                bestScore = score
                bestLines = parsed
            }
        }
        return bestLines
    }

    fun clearCache() {
        synchronized(cacheLock) {
            lruCache.clear()
        }
    }

    fun cacheSize(): Int = synchronized(cacheLock) { lruCache.size }

    private fun buildCacheKey(artist: String, title: String): String {
        return "${artist.lowercase()}|${title.lowercase()}"
    }

    companion object {
        private const val BASE_URL = "https://lrclib.net"
        private const val USER_AGENT = "CarLyricsOverlay/1.0"
        private const val CACHE_CAPACITY = 64

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }
}
