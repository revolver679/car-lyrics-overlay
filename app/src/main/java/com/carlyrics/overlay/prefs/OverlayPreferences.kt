package com.carlyrics.overlay.prefs

import android.content.Context
import android.content.SharedPreferences

enum class AutoCardTheme(val key: String) {
    ALBUM_ART("album_art"),
    PURE_MINIMAL("pure_minimal"),
    MIDNIGHT_GLASS("midnight_glass"),
    KARAOKE_CENTER("karaoke_center"),
    NEON_COCKPIT("neon_cockpit");

    companion object {
        val DEFAULT = ALBUM_ART

        fun fromKey(key: String?): AutoCardTheme {
            return entries.firstOrNull { it.key == key } ?: DEFAULT
        }
    }
}

data class OverlaySettings(
    val syncOffsetMs: Int,
    val fontSizeSp: Float,
    val pillOpacityPercent: Int,
    val bottomMarginDp: Int,
    val previewModeEnabled: Boolean,
    val autoCardTheme: AutoCardTheme
)

class OverlayPreferences(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    var syncOffsetMs: Int
        get() = prefs.getInt(KEY_SYNC_OFFSET_MS, DEFAULT_SYNC_OFFSET_MS)
            .coerceIn(MIN_SYNC_OFFSET_MS, MAX_SYNC_OFFSET_MS)
        set(value) {
            prefs.edit()
                .putInt(KEY_SYNC_OFFSET_MS, value.coerceIn(MIN_SYNC_OFFSET_MS, MAX_SYNC_OFFSET_MS))
                .apply()
        }

    var fontSizeSp: Float
        get() = prefs.getFloat(KEY_FONT_SIZE_SP, DEFAULT_FONT_SIZE_SP)
            .coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)
        set(value) {
            prefs.edit()
                .putFloat(KEY_FONT_SIZE_SP, value.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP))
                .apply()
        }

    var pillOpacityPercent: Int
        get() = prefs.getInt(KEY_PILL_OPACITY_PERCENT, DEFAULT_PILL_OPACITY_PERCENT)
            .coerceIn(MIN_PILL_OPACITY_PERCENT, MAX_PILL_OPACITY_PERCENT)
        set(value) {
            prefs.edit()
                .putInt(
                    KEY_PILL_OPACITY_PERCENT,
                    value.coerceIn(MIN_PILL_OPACITY_PERCENT, MAX_PILL_OPACITY_PERCENT)
                )
                .apply()
        }

    var bottomMarginDp: Int
        get() = prefs.getInt(KEY_BOTTOM_MARGIN_DP, DEFAULT_BOTTOM_MARGIN_DP)
            .coerceIn(MIN_BOTTOM_MARGIN_DP, MAX_BOTTOM_MARGIN_DP)
        set(value) {
            prefs.edit()
                .putInt(
                    KEY_BOTTOM_MARGIN_DP,
                    value.coerceIn(MIN_BOTTOM_MARGIN_DP, MAX_BOTTOM_MARGIN_DP)
                )
                .apply()
        }

    var previewModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_PREVIEW_MODE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_PREVIEW_MODE, value).apply()
        }

    var autoCardTheme: AutoCardTheme
        get() = AutoCardTheme.fromKey(prefs.getString(KEY_AUTO_CARD_THEME, AutoCardTheme.DEFAULT.key))
        set(value) {
            prefs.edit().putString(KEY_AUTO_CARD_THEME, value.key).apply()
        }

    fun snapshot(): OverlaySettings = OverlaySettings(
        syncOffsetMs = syncOffsetMs,
        fontSizeSp = fontSizeSp,
        pillOpacityPercent = pillOpacityPercent,
        bottomMarginDp = bottomMarginDp,
        previewModeEnabled = previewModeEnabled,
        autoCardTheme = autoCardTheme
    )

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val PREFS_NAME = "car_lyrics_overlay_prefs"

        const val KEY_SYNC_OFFSET_MS = "sync_offset_ms"
        const val KEY_FONT_SIZE_SP = "font_size_sp"
        const val KEY_PILL_OPACITY_PERCENT = "pill_opacity_percent"
        const val KEY_BOTTOM_MARGIN_DP = "bottom_margin_dp"
        const val KEY_PREVIEW_MODE = "preview_mode"
        const val KEY_AUTO_CARD_THEME = "auto_card_theme"

        const val MIN_SYNC_OFFSET_MS = -2000
        const val MAX_SYNC_OFFSET_MS = 2000
        const val STEP_SYNC_OFFSET_MS = 100
        const val DEFAULT_SYNC_OFFSET_MS = 0

        const val MIN_FONT_SIZE_SP = 16f
        const val MAX_FONT_SIZE_SP = 28f
        const val DEFAULT_FONT_SIZE_SP = 20f

        const val MIN_PILL_OPACITY_PERCENT = 30
        const val MAX_PILL_OPACITY_PERCENT = 95
        const val DEFAULT_PILL_OPACITY_PERCENT = 80

        const val MIN_BOTTOM_MARGIN_DP = 0
        const val MAX_BOTTOM_MARGIN_DP = 150
        const val DEFAULT_BOTTOM_MARGIN_DP = 24
    }
}
