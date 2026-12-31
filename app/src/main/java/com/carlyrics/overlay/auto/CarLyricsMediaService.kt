package com.carlyrics.overlay.auto

import android.graphics.Bitmap
import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.MediaBrowserServiceCompat
import com.carlyrics.overlay.R
import com.carlyrics.overlay.lyrics.LrcFetcher
import com.carlyrics.overlay.lyrics.LrcParser
import com.carlyrics.overlay.lyrics.LyricLine
import com.carlyrics.overlay.lyrics.LyricsResult
import com.carlyrics.overlay.media.MediaNotificationListener
import com.carlyrics.overlay.media.MediaSessionTracker
import com.carlyrics.overlay.prefs.OverlayPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Android Auto MediaBrowserServiceCompat that displays real-time synchronized Spotify lyrics
 * directly on the car head unit — including Coolwalk split-screen right next to Google Maps!
 *
 * Works with sideloaded APKs when "Unknown sources" is enabled in Android Auto Developer Settings.
 * Does NOT request AudioFocus, so Spotify audio playback continues uninterrupted.
 */
class CarLyricsMediaService : MediaBrowserServiceCompat() {

    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var preferences: OverlayPreferences
    private lateinit var mediaTracker: MediaSessionTracker
    private val lrcFetcher = LrcFetcher()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pollJob: Job? = null
    private var fetchJob: Job? = null

    private var currentTrackKey: String? = null
    private var currentLines: List<LyricLine> = emptyList()
    private var lyricsStatus: LyricsStatus = LyricsStatus.IDLE

    private val placeholderArt: Bitmap by lazy { CarArtworkRenderer.renderPlaceholderArt() }
    private val defaultScrimmedBase: Bitmap by lazy { CarArtworkRenderer.prepareScrimmedBaseArt(null) }
    private var currentBaseArt: Bitmap? = null
    private var currentCleanArt: Bitmap? = null

    private var lastTitle: String? = null
    private var lastSubtitle: String? = null
    private var lastAlbum: String? = null
    private var lastPlayingState: Boolean? = null
    private var lastArtKey: String? = null

    private val prefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == OverlayPreferences.KEY_AUTO_CARD_THEME || key == OverlayPreferences.KEY_SYNC_OFFSET_MS) {
            pollAndUpdate(force = true)
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferences = OverlayPreferences(this)
        preferences.registerListener(prefListener)
        mediaTracker = MediaSessionTracker(this)

        mediaSession = MediaSessionCompat(this, "CarLyricsAutoMediaSession").apply {
            setCallback(sessionCallback)
            isActive = true
        }
        sessionToken = mediaSession.sessionToken

        publishIdleState()
        startPolling()
    }

    override fun onDestroy() {
        preferences.unregisterListener(prefListener)
        pollJob?.cancel()
        fetchJob?.cancel()
        serviceScope.cancel()
        mediaSession.isActive = false
        mediaSession.release()
        currentBaseArt = null
        currentCleanArt = null
        super.onDestroy()
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?
    ): BrowserRoot {
        return BrowserRoot(ROOT_ID, null)
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<MutableList<MediaBrowserCompat.MediaItem>>
    ) {
        if (parentId != ROOT_ID) {
            result.sendResult(mutableListOf())
            return
        }

        val offsetStr = formatOffset(preferences.syncOffsetMs)
        val liveSubtitle = if (!MediaNotificationListener.isEnabled(this)) {
            "Aktifkan Notification Access di HP terlebih dahulu"
        } else {
            "Tampilkan lirik besar Spotify real-time di kartu samping Maps"
        }

        val items = mutableListOf(
            buildPlayableItem(
                id = ITEM_LIVE_LYRICS,
                title = "Live Spotify Lyrics",
                subtitle = liveSubtitle
            ),
            buildPlayableItem(
                id = ITEM_SYNC_MINUS,
                title = "Sync Offset -200 ms",
                subtitle = "Saat ini: $offsetStr (geser - jika audio BT delay)"
            ),
            buildPlayableItem(
                id = ITEM_SYNC_PLUS,
                title = "Sync Offset +200 ms",
                subtitle = "Saat ini: $offsetStr (geser + jika lirik telat)"
            )
        )
        result.sendResult(items)
    }

    private val sessionCallback = object : MediaSessionCompat.Callback() {
        override fun onPlay() {
            mediaTracker.togglePlayPause()
            startPolling()
        }

        override fun onPause() {
            mediaTracker.togglePlayPause()
        }

        override fun onSkipToNext() {
            mediaTracker.skipToNext()
        }

        override fun onSkipToPrevious() {
            mediaTracker.skipToPrevious()
        }

        override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
            when (mediaId) {
                ITEM_SYNC_MINUS -> adjustSyncOffset(-200)
                ITEM_SYNC_PLUS -> adjustSyncOffset(200)
                else -> {
                    startPolling()
                    pollAndUpdate(force = true)
                }
            }
        }

        override fun onCustomAction(action: String?, extras: Bundle?) {
            when (action) {
                ACTION_SYNC_MINUS -> adjustSyncOffset(-200)
                ACTION_SYNC_PLUS -> adjustSyncOffset(200)
            }
        }
    }

    private fun adjustSyncOffset(deltaMs: Int) {
        preferences.syncOffsetMs = (preferences.syncOffsetMs + deltaMs)
            .coerceIn(OverlayPreferences.MIN_SYNC_OFFSET_MS, OverlayPreferences.MAX_SYNC_OFFSET_MS)
        notifyChildrenChanged(ROOT_ID)
        pollAndUpdate(force = true)
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = serviceScope.launch {
            while (isActive) {
                pollAndUpdate(force = false)
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun pollAndUpdate(force: Boolean) {
        if (!MediaNotificationListener.isEnabled(this)) {
            publishMetadataIfChanged(
                title = "Aktifkan Notification Access",
                subtitle = "Buka CarLyrics Overlay di HP lalu beri izin",
                album = getString(R.string.app_name),
                durationMs = 0L,
                positionMs = 0L,
                isPlaying = false,
                artKey = "placeholder",
                artProvider = { placeholderArt },
                force = force
            )
            return
        }

        val snapshot = mediaTracker.pollActiveTrack(
            preferences.syncOffsetMs + VISUAL_LEAD_COMPENSATION_MS
        )

        if (snapshot == null) {
            publishIdleState(force)
            return
        }

        val trackLabel = if (snapshot.artist.isNotBlank()) {
            "${snapshot.title} • ${snapshot.artist}"
        } else {
            snapshot.title
        }

        if (snapshot.trackKey != currentTrackKey) {
            currentTrackKey = snapshot.trackKey
            currentLines = emptyList()
            lyricsStatus = LyricsStatus.LOADING
            refreshAlbumArt()
            fetchLyrics(snapshot.trackKey, snapshot.artist, snapshot.title, snapshot.durationMs)
        } else if (currentBaseArt == null || currentCleanArt == null) {
            refreshAlbumArt()
        }

        val baseArt = currentBaseArt ?: defaultScrimmedBase
        val progress = if (snapshot.durationMs > 0L) {
            (snapshot.positionMs.toFloat() / snapshot.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        val displayTitle: String
        val displaySubtitle: String
        val cardPrevLine: String
        val cardActiveLine: String
        val cardNextLine: String

        when (lyricsStatus) {
            LyricsStatus.READY -> {
                val activeIndex = LrcParser.findActiveIndex(currentLines, snapshot.positionMs)
                val prevLine = if (activeIndex > 0) currentLines[activeIndex - 1].text else ""
                val activeLine = if (activeIndex >= 0) currentLines[activeIndex].text else "• • •"
                val nextLine = currentLines.getOrNull(activeIndex + 1)?.text.orEmpty()
                displayTitle = "♪ $activeLine"
                displaySubtitle = nextLine.ifBlank { trackLabel }
                cardPrevLine = prevLine
                cardActiveLine = activeLine
                cardNextLine = nextLine
            }

            LyricsStatus.LOADING -> {
                val msg = getString(R.string.overlay_loading_lyrics)
                displayTitle = msg
                displaySubtitle = trackLabel
                cardPrevLine = ""
                cardActiveLine = msg
                cardNextLine = snapshot.artist
            }

            LyricsStatus.UNAVAILABLE -> {
                val msg = getString(R.string.overlay_lyrics_unavailable)
                displayTitle = msg
                displaySubtitle = trackLabel
                cardPrevLine = ""
                cardActiveLine = msg
                cardNextLine = snapshot.artist
            }

            LyricsStatus.OFFLINE -> {
                val msg = getString(R.string.overlay_offline_lyrics)
                displayTitle = msg
                displaySubtitle = trackLabel
                cardPrevLine = ""
                cardActiveLine = msg
                cardNextLine = snapshot.artist
            }

            LyricsStatus.IDLE -> {
                displayTitle = snapshot.title
                displaySubtitle = snapshot.artist.ifBlank { getString(R.string.app_name) }
                cardPrevLine = ""
                cardActiveLine = snapshot.title
                cardNextLine = snapshot.artist
            }
        }

        val selectedTheme = preferences.autoCardTheme
        val artKey = if (selectedTheme == com.carlyrics.overlay.prefs.AutoCardTheme.ALBUM_ART) {
            "${selectedTheme.key}|${snapshot.trackKey}|${currentCleanArt != null}"
        } else {
            "${selectedTheme.key}|${snapshot.trackKey}|${currentBaseArt != null}|$cardPrevLine|$cardActiveLine|$cardNextLine"
        }

        publishMetadataIfChanged(
            title = displayTitle,
            subtitle = displaySubtitle,
            album = "$trackLabel (${formatOffset(preferences.syncOffsetMs)})",
            durationMs = snapshot.durationMs,
            positionMs = snapshot.positionMs,
            isPlaying = snapshot.isPlaying,
            artKey = artKey,
            artProvider = {
                CarArtworkRenderer.renderLyricCard(
                    theme = selectedTheme,
                    baseArt = baseArt,
                    cleanArt = currentCleanArt,
                    trackHeader = snapshot.title,
                    prevLyric = cardPrevLine,
                    activeLyric = cardActiveLine,
                    nextLyric = cardNextLine,
                    progressFraction = progress
                )
            },
            force = force
        )
    }

    private fun publishIdleState(force: Boolean = false) {
        publishMetadataIfChanged(
            title = "Putar lagu di Spotify",
            subtitle = "Lirik sinkron akan tampil otomatis di sini",
            album = getString(R.string.app_name),
            durationMs = 0L,
            positionMs = 0L,
            isPlaying = false,
            artKey = "placeholder",
            artProvider = { placeholderArt },
            force = force
        )
    }

    private fun publishMetadataIfChanged(
        title: String,
        subtitle: String,
        album: String,
        durationMs: Long,
        positionMs: Long,
        isPlaying: Boolean,
        artKey: String,
        artProvider: () -> Bitmap,
        force: Boolean
    ) {
        val metadataChanged = force ||
            title != lastTitle ||
            subtitle != lastSubtitle ||
            album != lastAlbum ||
            artKey != lastArtKey

        if (metadataChanged) {
            lastTitle = title
            lastSubtitle = subtitle
            lastAlbum = album
            lastArtKey = artKey

            val metadata = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, subtitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, album)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs)
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, artProvider())
                .build()
            mediaSession.setMetadata(metadata)
        }

        if (metadataChanged || isPlaying != lastPlayingState) {
            lastPlayingState = isPlaying
            val state = if (isPlaying) {
                PlaybackStateCompat.STATE_PLAYING
            } else {
                PlaybackStateCompat.STATE_PAUSED
            }
            val playbackState = PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                )
                .addCustomAction(
                    PlaybackStateCompat.CustomAction.Builder(
                        ACTION_SYNC_MINUS,
                        "-200 ms",
                        R.drawable.ic_sync_minus
                    ).build()
                )
                .addCustomAction(
                    PlaybackStateCompat.CustomAction.Builder(
                        ACTION_SYNC_PLUS,
                        "+200 ms",
                        R.drawable.ic_sync_plus
                    ).build()
                )
                .setState(state, positionMs, if (isPlaying) 1.0f else 0f)
                .build()
            mediaSession.setPlaybackState(playbackState)
        }
    }

    private fun refreshAlbumArt() {
        val rawArt = mediaTracker.getActiveAlbumArt()
        currentCleanArt = rawArt?.let { CarArtworkRenderer.renderCleanAlbumArt(it) }
        currentBaseArt = rawArt?.let { CarArtworkRenderer.prepareScrimmedBaseArt(it) }
    }

    private fun fetchLyrics(
        trackKey: String,
        artist: String,
        title: String,
        durationMs: Long
    ) {
        fetchJob?.cancel()
        fetchJob = serviceScope.launch {
            val result = lrcFetcher.fetchLyrics(artist, title, durationMs)
            if (currentTrackKey != trackKey) return@launch
            when (result) {
                is LyricsResult.Found -> {
                    currentLines = result.lines
                    lyricsStatus = LyricsStatus.READY
                }
                LyricsResult.OfflineError -> {
                    currentLines = emptyList()
                    lyricsStatus = LyricsStatus.OFFLINE
                }
                LyricsResult.NotAvailable -> {
                    currentLines = emptyList()
                    lyricsStatus = LyricsStatus.UNAVAILABLE
                }
            }
            pollAndUpdate(force = true)
        }
    }

    private fun buildPlayableItem(
        id: String,
        title: String,
        subtitle: String
    ): MediaBrowserCompat.MediaItem {
        val desc = MediaDescriptionCompat.Builder()
            .setMediaId(id)
            .setTitle(title)
            .setSubtitle(subtitle)
            .build()
        return MediaBrowserCompat.MediaItem(desc, MediaBrowserCompat.MediaItem.FLAG_PLAYABLE)
    }

    private fun formatOffset(offsetMs: Int): String {
        return if (offsetMs > 0) "+$offsetMs ms" else "$offsetMs ms"
    }

    private enum class LyricsStatus {
        IDLE,
        LOADING,
        READY,
        UNAVAILABLE,
        OFFLINE
    }

    companion object {
        private const val ROOT_ID = "carlyrics_root"
        private const val ITEM_LIVE_LYRICS = "live_lyrics"
        private const val ITEM_SYNC_MINUS = "sync_minus_200"
        private const val ITEM_SYNC_PLUS = "sync_plus_200"
        private const val ACTION_SYNC_MINUS = "com.carlyrics.overlay.auto.SYNC_MINUS"
        private const val ACTION_SYNC_PLUS = "com.carlyrics.overlay.auto.SYNC_PLUS"
        private const val POLL_INTERVAL_MS = 120L
        private const val VISUAL_LEAD_COMPENSATION_MS = 120
    }
}
