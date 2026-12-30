package com.carlyrics.overlay.auto

import android.graphics.Bitmap
import android.text.SpannableString
import android.text.Spanned
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ForegroundCarColorSpan
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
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
 * Android Auto template screen displaying live synchronized lyrics from Spotify,
 * rounded album art, highlighted active lyric line, direct Play/Pause & Next controls
 * in the header ActionStrip, and quick -200ms / +200ms sync offset buttons.
 */
class CarLyricsScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private val preferences = OverlayPreferences(carContext)
    private val mediaTracker = MediaSessionTracker(carContext)
    private val lrcFetcher = LrcFetcher()

    private val screenScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pollJob: Job? = null
    private var fetchJob: Job? = null

    private var currentTrackKey: String? = null
    private var currentLines: List<LyricLine> = emptyList()
    private var lyricsStatus: LyricsStatus = LyricsStatus.IDLE

    private val placeholderArt: Bitmap by lazy { CarArtworkRenderer.renderPlaceholderArt() }
    private var currentArtBitmap: Bitmap? = null

    private var uiState: AutoLyricsUiState = AutoLyricsUiState.Idle

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        startPolling()
    }

    override fun onStop(owner: LifecycleOwner) {
        pollJob?.cancel()
        pollJob = null
    }

    override fun onDestroy(owner: LifecycleOwner) {
        pollJob?.cancel()
        fetchJob?.cancel()
        screenScope.cancel()
        currentArtBitmap = null
    }

    override fun onGetTemplate(): Template {
        if (!MediaNotificationListener.isEnabled(carContext)) {
            return MessageTemplate.Builder(
                "Aktifkan izin Notification Access di aplikasi CarLyrics Overlay pada HP agar lirik Spotify dapat dibaca."
            )
                .setTitle(carContext.getString(R.string.app_name))
                .setHeaderAction(Action.APP_ICON)
                .build()
        }

        val state = uiState
        val offsetLabel = formatOffset(preferences.syncOffsetMs)
        val isPlaying = state !is AutoLyricsUiState.Idle

        val artworkBitmap = if (isPlaying) {
            currentArtBitmap ?: placeholderArt
        } else {
            placeholderArt
        }
        val artworkIcon = CarIcon.Builder(IconCompat.createWithBitmap(artworkBitmap)).build()

        val paneBuilder = Pane.Builder().setImage(artworkIcon)
        val headerTitle: String

        when (state) {
            is AutoLyricsUiState.Idle -> {
                headerTitle = carContext.getString(R.string.app_name)
                paneBuilder.addRow(
                    Row.Builder()
                        .setTitle(highlightAccent("♪ Putar lagu di Spotify"))
                        .addText("Lirik sinkron & cover album akan tampil otomatis")
                        .build()
                )
                paneBuilder.addRow(
                    Row.Builder()
                        .setTitle("Bluetooth Sync Offset")
                        .addText(offsetLabel)
                        .build()
                )
            }

            is AutoLyricsUiState.Loading -> {
                headerTitle = state.trackHeader
                paneBuilder.addRow(
                    Row.Builder()
                        .setTitle(highlightAccent("♪ ${carContext.getString(R.string.overlay_loading_lyrics)}"))
                        .addText("Mengambil lirik sinkron dari LRCLIB")
                        .build()
                )
            }

            is AutoLyricsUiState.Unavailable -> {
                headerTitle = state.trackHeader
                paneBuilder.addRow(
                    Row.Builder()
                        .setTitle(
                            if (state.isOffline) {
                                carContext.getString(R.string.overlay_offline_lyrics)
                            } else {
                                carContext.getString(R.string.overlay_lyrics_unavailable)
                            }
                        )
                        .addText("Coba lagu lain atau periksa koneksi internet")
                        .build()
                )
            }

            is AutoLyricsUiState.Showing -> {
                headerTitle = state.trackHeader

                // Row 1: Highlighted Active Lyric + Next Lyric Preview
                val activeRowBuilder = Row.Builder()
                    .setTitle(highlightActiveLyric(state.activeLine))
                if (state.nextLine.isNotBlank()) {
                    activeRowBuilder.addText(state.nextLine)
                }
                paneBuilder.addRow(activeRowBuilder.build())

                // Row 2: Upcoming Line + Sync Offset
                val secondRowBuilder = Row.Builder()
                if (state.followingLine.isNotBlank()) {
                    secondRowBuilder.setTitle(state.followingLine)
                    secondRowBuilder.addText("Sync offset: $offsetLabel")
                } else {
                    secondRowBuilder.setTitle("Sync offset: $offsetLabel")
                }
                paneBuilder.addRow(secondRowBuilder.build())
            }
        }

        paneBuilder.addAction(
            Action.Builder()
                .setTitle("-200 ms")
                .setOnClickListener {
                    adjustSyncOffset(-200)
                }
                .build()
        )

        paneBuilder.addAction(
            Action.Builder()
                .setTitle("+200 ms")
                .setBackgroundColor(CarColor.PRIMARY)
                .setOnClickListener {
                    adjustSyncOffset(200)
                }
                .build()
        )

        // Header ActionStrip: Play/Pause + Next Track directly from the Toyota touchscreen
        val playPauseIcon = CarIcon.Builder(
            IconCompat.createWithResource(
                carContext,
                if (isPlaying) R.drawable.ic_auto_pause else R.drawable.ic_auto_play
            )
        ).build()

        val nextIcon = CarIcon.Builder(
            IconCompat.createWithResource(carContext, R.drawable.ic_auto_next)
        ).build()

        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setIcon(playPauseIcon)
                    .setOnClickListener {
                        mediaTracker.togglePlayPause()
                    }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setIcon(nextIcon)
                    .setOnClickListener {
                        mediaTracker.skipToNext()
                    }
                    .build()
            )
            .build()

        return PaneTemplate.Builder(paneBuilder.build())
            .setTitle(headerTitle)
            .setHeaderAction(Action.APP_ICON)
            .setActionStrip(actionStrip)
            .build()
    }

    private fun highlightActiveLyric(lyric: String): CharSequence {
        val text = "♪ $lyric"
        return SpannableString(text).apply {
            setSpan(
                ForegroundCarColorSpan.create(CarColor.GREEN),
                0,
                1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    private fun highlightAccent(text: String): CharSequence {
        return SpannableString(text).apply {
            setSpan(
                ForegroundCarColorSpan.create(CarColor.GREEN),
                0,
                text.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    private fun adjustSyncOffset(deltaMs: Int) {
        preferences.syncOffsetMs = (preferences.syncOffsetMs + deltaMs)
            .coerceIn(OverlayPreferences.MIN_SYNC_OFFSET_MS, OverlayPreferences.MAX_SYNC_OFFSET_MS)
        invalidate()
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = screenScope.launch {
            while (isActive) {
                pollAndUpdate()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun pollAndUpdate() {
        val snapshot = mediaTracker.pollActiveTrack(
            preferences.syncOffsetMs + VISUAL_LEAD_COMPENSATION_MS
        )

        if (snapshot == null || !snapshot.isPlaying) {
            updateUiState(AutoLyricsUiState.Idle)
            return
        }

        val header = if (snapshot.artist.isNotBlank()) {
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
        } else if (currentArtBitmap == null) {
            // Spotify occasionally attaches album art slightly after track metadata arrives
            refreshAlbumArt()
        }

        val nextState = when (lyricsStatus) {
            LyricsStatus.READY -> {
                val activeIndex = LrcParser.findActiveIndex(currentLines, snapshot.positionMs)
                val activeLine = if (activeIndex >= 0) currentLines[activeIndex].text else "• • •"
                val nextLine = currentLines.getOrNull(activeIndex + 1)?.text.orEmpty()
                val followingLine = currentLines.getOrNull(activeIndex + 2)?.text.orEmpty()
                AutoLyricsUiState.Showing(
                    trackHeader = header,
                    activeLine = activeLine,
                    nextLine = nextLine,
                    followingLine = followingLine,
                    hasArt = currentArtBitmap != null
                )
            }

            LyricsStatus.LOADING -> AutoLyricsUiState.Loading(header, currentArtBitmap != null)
            LyricsStatus.UNAVAILABLE -> AutoLyricsUiState.Unavailable(header, isOffline = false, hasArt = currentArtBitmap != null)
            LyricsStatus.OFFLINE -> AutoLyricsUiState.Unavailable(header, isOffline = true, hasArt = currentArtBitmap != null)
            LyricsStatus.IDLE -> AutoLyricsUiState.Idle
        }

        updateUiState(nextState)
    }

    private fun refreshAlbumArt() {
        val rawArt = mediaTracker.getActiveAlbumArt()
        currentArtBitmap = rawArt?.let { CarArtworkRenderer.renderRoundedAlbumArt(it) }
    }

    private fun fetchLyrics(
        trackKey: String,
        artist: String,
        title: String,
        durationMs: Long
    ) {
        fetchJob?.cancel()
        fetchJob = screenScope.launch {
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
            pollAndUpdate()
        }
    }

    private fun updateUiState(newState: AutoLyricsUiState) {
        if (newState != uiState) {
            uiState = newState
            invalidate()
        }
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

    private sealed interface AutoLyricsUiState {
        data object Idle : AutoLyricsUiState
        data class Loading(val trackHeader: String, val hasArt: Boolean) : AutoLyricsUiState
        data class Unavailable(
            val trackHeader: String,
            val isOffline: Boolean,
            val hasArt: Boolean
        ) : AutoLyricsUiState

        data class Showing(
            val trackHeader: String,
            val activeLine: String,
            val nextLine: String,
            val followingLine: String,
            val hasArt: Boolean
        ) : AutoLyricsUiState
    }

    companion object {
        private const val POLL_INTERVAL_MS = 200L
        private const val VISUAL_LEAD_COMPENSATION_MS = 120
    }
}
