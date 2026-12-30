package com.carlyrics.overlay.media

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock

data class TrackPlaybackSnapshot(
    val packageName: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val positionMs: Long,
    val isPlaying: Boolean
) {
    val trackKey: String
        get() = "${artist.lowercase().trim()}|${title.lowercase().trim()}"
}

class MediaSessionTracker(context: Context) {

    private val appContext = context.applicationContext
    private val mediaSessionManager =
        appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager

    /**
     * Queries active media sessions, prioritizing Spotify and falling back to other active
     * music players (YouTube Music, Apple Music, etc.), then computes interpolated playback position.
     */
    fun pollActiveTrack(userSyncOffsetMs: Int): TrackPlaybackSnapshot? {
        if (!MediaNotificationListener.isEnabled(appContext)) return null

        val controllers = try {
            mediaSessionManager.getActiveSessions(MediaNotificationListener.componentName(appContext))
        } catch (_: SecurityException) {
            return null
        } catch (_: Exception) {
            return null
        }

        if (controllers.isEmpty()) return null

        val selectedController = selectPreferredController(controllers) ?: return null
        val playbackState = selectedController.playbackState ?: return null
        val metadata = selectedController.metadata ?: return null

        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
        if (title.isEmpty()) return null

        val artist = (metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: "")
            .trim()
        val durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
        val isPlaying = playbackState.state == PlaybackState.STATE_PLAYING

        val positionMs = calculateInterpolatedPositionMs(playbackState, userSyncOffsetMs)

        return TrackPlaybackSnapshot(
            packageName = selectedController.packageName,
            title = title,
            artist = artist,
            durationMs = durationMs,
            positionMs = positionMs,
            isPlaying = isPlaying
        )
    }

    /**
     * Fetches the current track's album art bitmap from the active media session (only call on track change).
     */
    fun getActiveAlbumArt(): android.graphics.Bitmap? {
        val controller = getPreferredController() ?: return null
        val metadata = controller.metadata ?: return null
        return metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    }

    fun togglePlayPause() {
        val controller = getPreferredController() ?: return
        val isPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING
        if (isPlaying) {
            controller.transportControls.pause()
        } else {
            controller.transportControls.play()
        }
    }

    fun skipToNext() {
        val controller = getPreferredController() ?: return
        controller.transportControls.skipToNext()
    }

    fun skipToPrevious() {
        val controller = getPreferredController() ?: return
        controller.transportControls.skipToPrevious()
    }

    private fun getPreferredController(): MediaController? {
        if (!MediaNotificationListener.isEnabled(appContext)) return null
        val controllers = try {
            mediaSessionManager.getActiveSessions(MediaNotificationListener.componentName(appContext))
        } catch (_: SecurityException) {
            return null
        } catch (_: Exception) {
            return null
        }
        if (controllers.isEmpty()) return null
        return selectPreferredController(controllers)
    }

    private fun selectPreferredController(controllers: List<MediaController>): MediaController? {
        val validControllers = controllers.filter { controller ->
            if (controller.packageName == appContext.packageName) return@filter false
            val title = controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            !title.isNullOrBlank()
        }
        if (validControllers.isEmpty()) return null

        // 1. Actively playing Spotify session takes highest priority
        validControllers.firstOrNull {
            it.packageName == SPOTIFY_PACKAGE && it.playbackState?.state == PlaybackState.STATE_PLAYING
        }?.let { return it }

        // 2. Actively playing known music player (YouTube Music, Apple Music, etc.)
        validControllers.firstOrNull {
            it.packageName in FALLBACK_MUSIC_PACKAGES &&
                it.playbackState?.state == PlaybackState.STATE_PLAYING
        }?.let { return it }

        // 3. Any actively playing media session
        validControllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        }?.let { return it }

        // 4. Non-playing Spotify session (so caller sees isPlaying == false and auto-hides)
        validControllers.firstOrNull { it.packageName == SPOTIFY_PACKAGE }?.let { return it }

        return validControllers.firstOrNull()
    }

    companion object {
        const val SPOTIFY_PACKAGE = "com.spotify.music"

        private val FALLBACK_MUSIC_PACKAGES = setOf(
            "com.google.android.apps.youtube.music",
            "com.apple.android.music",
            "com.amazon.mp3",
            "deezer.android.app",
            "com.aspiro.tidal",
            "com.soundcloud.android"
        )

        fun calculateInterpolatedPositionMs(
            state: PlaybackState,
            userSyncOffsetMs: Int,
            nowElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
        ): Long {
            val basePosition = state.position.coerceAtLeast(0L)
            val elapsed = if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0L) {
                ((nowElapsedRealtimeMs - state.lastPositionUpdateTime).coerceAtLeast(0L) * state.playbackSpeed).toLong()
            } else {
                0L
            }
            return (basePosition + elapsed + userSyncOffsetMs).coerceAtLeast(0L)
        }
    }
}
