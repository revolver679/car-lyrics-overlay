package com.carlyrics.overlay.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.carlyrics.overlay.MainActivity
import com.carlyrics.overlay.R
import com.carlyrics.overlay.lyrics.LrcFetcher
import com.carlyrics.overlay.lyrics.LrcParser
import com.carlyrics.overlay.lyrics.LyricLine
import com.carlyrics.overlay.lyrics.LyricsResult
import com.carlyrics.overlay.media.MediaSessionTracker
import com.carlyrics.overlay.prefs.OverlayPreferences
import com.carlyrics.overlay.prefs.OverlaySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LyricsOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var preferences: OverlayPreferences
    private lateinit var mediaTracker: MediaSessionTracker
    private val lrcFetcher = LrcFetcher()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var overlayView: View? = null
    private var pillContainer: View? = null
    private var tvTrackHeader: TextView? = null
    private var tvActiveLyric: TextView? = null
    private var tvNextLyric: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var syncJob: Job? = null
    private var fetchJob: Job? = null

    private var currentTrackKey: String? = null
    private var currentLines: List<LyricLine> = emptyList()
    private var lyricsStatus: LyricsStatus = LyricsStatus.IDLE
    private var unavailableShownAtMs: Long = 0L

    private var lastRenderedHeader: String? = null
    private var lastRenderedActiveLine: String? = null
    private var lastRenderedNextLine: String? = null

    private var previewStartElapsedMs: Long = 0L

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        val settings = preferences.snapshot()
        applyStyling(settings)
        if (settings.previewModeEnabled && previewStartElapsedMs == 0L) {
            previewStartElapsedMs = SystemClock.elapsedRealtime()
        } else if (!settings.previewModeEnabled) {
            previewStartElapsedMs = 0L
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        preferences = OverlayPreferences(this)
        mediaTracker = MediaSessionTracker(this)
        preferences.registerListener(prefListener)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundNotification()
        attachOverlayIfNeeded()
        applyStyling(preferences.snapshot())
        _isRunning.value = true
        startSyncLoopIfNeeded()

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        _isRunning.value = false
        preferences.unregisterListener(prefListener)
        syncJob?.cancel()
        fetchJob?.cancel()
        serviceScope.cancel()
        detachOverlay()
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LyricsOverlayService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, getString(R.string.action_stop), stopPendingIntent)
            .build()
    }

    private fun attachOverlayIfNeeded() {
        if (overlayView != null) return

        val view = LayoutInflater.from(this).inflate(R.layout.overlay_lyrics, null)
        view.visibility = View.GONE

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dpToPx(preferences.bottomMarginDp)
        }

        windowManager.addView(view, params)

        overlayView = view
        layoutParams = params
        pillContainer = view.findViewById(R.id.pillContainer)
        tvTrackHeader = view.findViewById(R.id.tvTrackHeader)
        tvActiveLyric = view.findViewById(R.id.tvActiveLyric)
        tvNextLyric = view.findViewById(R.id.tvNextLyric)
    }

    private fun detachOverlay() {
        val view = overlayView ?: return
        tvActiveLyric?.animate()?.cancel()
        try {
            windowManager.removeView(view)
        } catch (_: IllegalArgumentException) {
            // View was already detached
        } finally {
            overlayView = null
            pillContainer = null
            tvTrackHeader = null
            tvActiveLyric = null
            tvNextLyric = null
            layoutParams = null
        }
    }

    private fun applyStyling(settings: OverlaySettings) {
        tvActiveLyric?.setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.fontSizeSp)
        val previewSizeSp = (settings.fontSizeSp * 0.70f).coerceIn(12f, 18f)
        tvNextLyric?.setTextSize(TypedValue.COMPLEX_UNIT_SP, previewSizeSp)

        val container = pillContainer
        if (container != null) {
            val alpha = ((settings.pillOpacityPercent / 100f) * 255f).toInt().coerceIn(0, 255)
            val topColor = Color.argb(alpha, 0x20, 0x26, 0x30)
            val bottomColor = Color.argb(alpha, 0x0F, 0x12, 0x18)
            val strokeAlpha = (0x4D + ((settings.pillOpacityPercent - 30) * 0.4f).toInt()).coerceIn(0x3D, 0x70)
            val drawable = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(topColor, bottomColor)
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(48).toFloat()
                setStroke(dpToPx(1), Color.argb(strokeAlpha, 0xFF, 0xFF, 0xFF))
            }
            container.background = drawable
            container.invalidate()
        }

        val params = layoutParams
        val view = overlayView
        if (params != null && view != null && view.isAttachedToWindow) {
            val newMarginPx = dpToPx(settings.bottomMarginDp)
            if (params.y != newMarginPx) {
                params.y = newMarginPx
                try {
                    windowManager.updateViewLayout(view, params)
                } catch (_: IllegalArgumentException) {
                    // Ignore if window is tearing down
                }
            }
        }
    }

    private fun startSyncLoopIfNeeded() {
        if (syncJob?.isActive == true) return
        syncJob = serviceScope.launch {
            while (isActive) {
                tickOverlay()
                delay(SYNC_INTERVAL_MS)
            }
        }
    }

    private fun tickOverlay() {
        val settings = preferences.snapshot()

        if (settings.previewModeEnabled) {
            renderPreviewMode()
            return
        }

        val snapshot = mediaTracker.pollActiveTrack(settings.syncOffsetMs)
        if (snapshot == null || !snapshot.isPlaying) {
            hideOverlay()
            return
        }

        val headerText = buildTrackHeader(snapshot.title, snapshot.artist)

        if (snapshot.trackKey != currentTrackKey) {
            currentTrackKey = snapshot.trackKey
            currentLines = emptyList()
            lyricsStatus = LyricsStatus.LOADING
            unavailableShownAtMs = 0L
            fetchLyricsForTrack(
                trackKey = snapshot.trackKey,
                artist = snapshot.artist,
                title = snapshot.title,
                durationMs = snapshot.durationMs
            )
        }

        when (lyricsStatus) {
            LyricsStatus.READY -> {
                val activeIndex = LrcParser.findActiveIndex(currentLines, snapshot.positionMs)
                val activeText = if (activeIndex >= 0) {
                    currentLines[activeIndex].text
                } else {
                    "• • •"
                }
                val nextText = currentLines.getOrNull(activeIndex + 1)?.text.orEmpty()
                showOverlayContent(headerText, activeText, nextText)
            }

            LyricsStatus.LOADING -> {
                showOverlayContent(headerText, getString(R.string.overlay_loading_lyrics), "")
            }

            LyricsStatus.UNAVAILABLE, LyricsStatus.OFFLINE -> {
                val now = SystemClock.elapsedRealtime()
                if (unavailableShownAtMs == 0L) {
                    unavailableShownAtMs = now
                }
                if (now - unavailableShownAtMs <= UNAVAILABLE_DISPLAY_MS) {
                    val msg = if (lyricsStatus == LyricsStatus.OFFLINE) {
                        getString(R.string.overlay_offline_lyrics)
                    } else {
                        getString(R.string.overlay_lyrics_unavailable)
                    }
                    showOverlayContent(headerText, msg, "")
                } else {
                    hideOverlay()
                }
            }

            LyricsStatus.IDLE -> hideOverlay()
        }
    }

    private fun renderPreviewMode() {
        val now = SystemClock.elapsedRealtime()
        if (previewStartElapsedMs == 0L) {
            previewStartElapsedMs = now
        }
        val elapsedMs = (now - previewStartElapsedMs) % PREVIEW_LOOP_DURATION_MS
        val activeIndex = LrcParser.findActiveIndex(PREVIEW_LYRICS, elapsedMs).coerceAtLeast(0)
        val activeLine = PREVIEW_LYRICS[activeIndex].text
        val nextLine = PREVIEW_LYRICS[(activeIndex + 1) % PREVIEW_LYRICS.size].text

        showOverlayContent(
            header = "♪ Midnight Highway - CarLyrics Preview",
            activeLine = activeLine,
            nextLine = nextLine
        )
    }

    private fun fetchLyricsForTrack(
        trackKey: String,
        artist: String,
        title: String,
        durationMs: Long
    ) {
        fetchJob?.cancel()
        fetchJob = serviceScope.launch {
            val result = lrcFetcher.fetchLyrics(
                artist = artist,
                title = title,
                durationMs = durationMs
            )
            if (currentTrackKey != trackKey) return@launch

            when (result) {
                is LyricsResult.Found -> {
                    currentLines = result.lines
                    lyricsStatus = LyricsStatus.READY
                }
                LyricsResult.OfflineError -> {
                    currentLines = emptyList()
                    lyricsStatus = LyricsStatus.OFFLINE
                    unavailableShownAtMs = SystemClock.elapsedRealtime()
                }
                LyricsResult.NotAvailable -> {
                    currentLines = emptyList()
                    lyricsStatus = LyricsStatus.UNAVAILABLE
                    unavailableShownAtMs = SystemClock.elapsedRealtime()
                }
            }
        }
    }

    private fun showOverlayContent(header: String, activeLine: String, nextLine: String) {
        val root = overlayView ?: return
        if (root.visibility != View.VISIBLE) {
            root.visibility = View.VISIBLE
        }

        if (header != lastRenderedHeader) {
            lastRenderedHeader = header
            tvTrackHeader?.text = header
        }

        if (activeLine != lastRenderedActiveLine) {
            lastRenderedActiveLine = activeLine
            animateActiveLyricChange(activeLine)
        }

        if (nextLine != lastRenderedNextLine) {
            lastRenderedNextLine = nextLine
            val nextView = tvNextLyric
            if (nextView != null) {
                if (nextLine.isBlank()) {
                    nextView.visibility = View.GONE
                } else {
                    nextView.visibility = View.VISIBLE
                    nextView.text = nextLine
                }
            }
        }
    }

    private fun animateActiveLyricChange(newText: String) {
        val lyricView = tvActiveLyric ?: return
        lyricView.animate().cancel()
        lyricView.animate()
            .alpha(0f)
            .setDuration(FADE_HALF_DURATION_MS)
            .withEndAction {
                lyricView.text = newText
                lyricView.animate()
                    .alpha(1f)
                    .setDuration(FADE_HALF_DURATION_MS)
                    .start()
            }
            .start()
    }

    private fun hideOverlay() {
        val root = overlayView ?: return
        if (root.visibility != View.GONE) {
            root.visibility = View.GONE
        }
    }

    private fun buildTrackHeader(title: String, artist: String): String {
        return if (artist.isNotBlank()) {
            "♪ $title - $artist"
        } else {
            "♪ $title"
        }
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private enum class LyricsStatus {
        IDLE,
        LOADING,
        READY,
        UNAVAILABLE,
        OFFLINE
    }

    companion object {
        const val ACTION_START = "com.carlyrics.overlay.action.START"
        const val ACTION_STOP = "com.carlyrics.overlay.action.STOP"

        private const val CHANNEL_ID = "car_lyrics_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        private const val SYNC_INTERVAL_MS = 160L
        private const val FADE_HALF_DURATION_MS = 75L // 150ms total fade transition
        private const val UNAVAILABLE_DISPLAY_MS = 5_000L
        private const val PREVIEW_LOOP_DURATION_MS = 16_000L

        private val PREVIEW_LYRICS = listOf(
            LyricLine(0L, "City lights are fading in the rearview glass"),
            LyricLine(4_000L, "Cruising down the highway as the miles roll past"),
            LyricLine(8_000L, "Every single chorus synced right on the dash"),
            LyricLine(12_000L, "Eyes stay on the road while the melody lasts")
        )

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, LyricsOverlayService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LyricsOverlayService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
