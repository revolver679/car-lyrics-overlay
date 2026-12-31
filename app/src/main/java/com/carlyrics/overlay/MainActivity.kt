package com.carlyrics.overlay

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.carlyrics.overlay.databinding.ActivityMainBinding
import com.carlyrics.overlay.media.MediaNotificationListener
import com.carlyrics.overlay.overlay.LyricsOverlayService
import com.carlyrics.overlay.prefs.AutoCardTheme
import com.carlyrics.overlay.prefs.OverlayPreferences
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var preferences: OverlayPreferences

    private val requestNotificationsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionsAndControls()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applySystemBarInsets()
        preferences = OverlayPreferences(this)

        setupPermissionCards()
        setupPrimaryControls()
        setupAutoThemeSelector()
        setupPresets()
        setupSliders()
        observeServiceState()
    }

    private fun setupAutoThemeSelector() {
        binding.btnThemeMinimal.setOnClickListener { selectAutoTheme(AutoCardTheme.PURE_MINIMAL) }
        binding.btnThemeGlass.setOnClickListener { selectAutoTheme(AutoCardTheme.MIDNIGHT_GLASS) }
        binding.btnThemeKaraoke.setOnClickListener { selectAutoTheme(AutoCardTheme.KARAOKE_CENTER) }
        binding.btnThemeNeon.setOnClickListener { selectAutoTheme(AutoCardTheme.NEON_COCKPIT) }
        updateAutoThemeHighlight()
    }

    private fun selectAutoTheme(theme: AutoCardTheme) {
        preferences.autoCardTheme = theme
        updateAutoThemeHighlight()
    }

    private fun updateAutoThemeHighlight() {
        val selected = preferences.autoCardTheme
        stylePresetChip(binding.btnThemeMinimal, selected == AutoCardTheme.PURE_MINIMAL)
        stylePresetChip(binding.btnThemeGlass, selected == AutoCardTheme.MIDNIGHT_GLASS)
        stylePresetChip(binding.btnThemeKaraoke, selected == AutoCardTheme.KARAOKE_CENTER)
        stylePresetChip(binding.btnThemeNeon, selected == AutoCardTheme.NEON_COCKPIT)
    }

    private fun applySystemBarInsets() {
        val extraBottomPx = dpToPx(110)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom + extraBottomPx)
            insets
        }
        binding.root.clipToPadding = false
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionsAndControls()
    }

    private fun setupPermissionCards() {
        binding.cardPermOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        binding.cardPermListener.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            binding.cardPermNotifications.visibility = View.VISIBLE
            binding.cardPermNotifications.setOnClickListener {
                if (!hasNotificationsPermission()) {
                    requestNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        } else {
            binding.cardPermNotifications.visibility = View.GONE
        }
    }

    private fun setupPrimaryControls() {
        binding.btnToggleOverlay.setOnClickListener {
            if (LyricsOverlayService.isRunning.value) {
                LyricsOverlayService.stop(this)
            } else if (areAllRequiredPermissionsGranted()) {
                LyricsOverlayService.start(this)
            }
        }

        binding.switchPreviewMode.isChecked = preferences.previewModeEnabled
        binding.switchPreviewMode.setOnCheckedChangeListener { _, isChecked ->
            preferences.previewModeEnabled = isChecked
            if (isChecked && !LyricsOverlayService.isRunning.value && Settings.canDrawOverlays(this)) {
                LyricsOverlayService.start(this)
            }
        }
    }

    private fun setupPresets() {
        binding.chipPresetCompact.setOnClickListener {
            applyPreset(fontSizeSp = 17f, opacityPercent = 75, bottomMarginDp = 16)
        }
        binding.chipPresetBalanced.setOnClickListener {
            applyPreset(fontSizeSp = 20f, opacityPercent = 85, bottomMarginDp = 24)
        }
        binding.chipPresetBigScreen.setOnClickListener {
            applyPreset(fontSizeSp = 24f, opacityPercent = 90, bottomMarginDp = 36)
        }
    }

    private fun applyPreset(fontSizeSp: Float, opacityPercent: Int, bottomMarginDp: Int) {
        preferences.fontSizeSp = fontSizeSp
        preferences.pillOpacityPercent = opacityPercent
        preferences.bottomMarginDp = bottomMarginDp
        loadSliderValuesFromPrefs()
    }

    private fun setupSliders() {
        loadSliderValuesFromPrefs()

        binding.sliderSyncOffset.addOnChangeListener { _, value, fromUser ->
            val offsetMs = value.toInt()
            updateSyncOffsetLabel(offsetMs)
            if (fromUser) {
                preferences.syncOffsetMs = offsetMs
            }
        }

        binding.sliderFontSize.addOnChangeListener { _, value, fromUser ->
            updateFontSizeLabel(value)
            if (fromUser) {
                preferences.fontSizeSp = value
            }
            updateMiniPreview()
            updatePresetHighlight()
        }

        binding.sliderPillOpacity.addOnChangeListener { _, value, fromUser ->
            val opacity = value.toInt()
            updatePillOpacityLabel(opacity)
            if (fromUser) {
                preferences.pillOpacityPercent = opacity
            }
            updateMiniPreview()
            updatePresetHighlight()
        }

        binding.sliderBottomMargin.addOnChangeListener { _, value, fromUser ->
            val marginDp = value.toInt()
            updateBottomMarginLabel(marginDp)
            if (fromUser) {
                preferences.bottomMarginDp = marginDp
            }
            updateMiniPreview()
            updatePresetHighlight()
        }

        binding.btnResetDefaults.setOnClickListener {
            preferences.syncOffsetMs = OverlayPreferences.DEFAULT_SYNC_OFFSET_MS
            preferences.fontSizeSp = OverlayPreferences.DEFAULT_FONT_SIZE_SP
            preferences.pillOpacityPercent = OverlayPreferences.DEFAULT_PILL_OPACITY_PERCENT
            preferences.bottomMarginDp = OverlayPreferences.DEFAULT_BOTTOM_MARGIN_DP
            loadSliderValuesFromPrefs()
        }
    }

    private fun loadSliderValuesFromPrefs() {
        val syncOffset = preferences.syncOffsetMs
        val fontSize = preferences.fontSizeSp
        val opacity = preferences.pillOpacityPercent
        val bottomMargin = preferences.bottomMarginDp

        binding.sliderSyncOffset.value = syncOffset.toFloat()
        updateSyncOffsetLabel(syncOffset)

        binding.sliderFontSize.value = fontSize
        updateFontSizeLabel(fontSize)

        binding.sliderPillOpacity.value = opacity.toFloat()
        updatePillOpacityLabel(opacity)

        binding.sliderBottomMargin.value = bottomMargin.toFloat()
        updateBottomMarginLabel(bottomMargin)

        updateMiniPreview()
        updatePresetHighlight()
    }

    private fun updateMiniPreview() {
        val fontSizeSp = binding.sliderFontSize.value
        val opacityPercent = binding.sliderPillOpacity.value.toInt()
        val bottomMarginDp = binding.sliderBottomMargin.value.toInt()

        // Scale active lyric preview proportionally inside the compact map stage
        val miniActiveSp = (fontSizeSp * 0.72f).coerceIn(12f, 20f)
        val miniNextSp = (miniActiveSp * 0.72f).coerceIn(9.5f, 13f)
        binding.tvMiniActive.setTextSize(TypedValue.COMPLEX_UNIT_SP, miniActiveSp)
        binding.tvMiniNext.setTextSize(TypedValue.COMPLEX_UNIT_SP, miniNextSp)

        // Render live frosted-glass gradient matching the actual overlay pill
        val alpha = ((opacityPercent / 100f) * 255f).toInt().coerceIn(0, 255)
        val topColor = Color.argb(alpha, 0x20, 0x26, 0x30)
        val bottomColor = Color.argb(alpha, 0x0F, 0x12, 0x18)
        val strokeAlpha = (0x4D + ((opacityPercent - 30) * 0.4f).toInt()).coerceIn(0x3D, 0x70)
        binding.miniPreviewPill.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(topColor, bottomColor)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(32).toFloat()
            setStroke(dpToPx(1), Color.argb(strokeAlpha, 0xFF, 0xFF, 0xFF))
        }

        // Map 0..150dp bottom margin to 6..34dp inside the 132dp preview stage
        val scaledBottomDp = 6 + ((bottomMarginDp / 150f) * 28f).toInt()
        val lp = binding.miniPreviewPill.layoutParams as? ViewGroup.MarginLayoutParams
        if (lp != null && lp.bottomMargin != dpToPx(scaledBottomDp)) {
            lp.bottomMargin = dpToPx(scaledBottomDp)
            binding.miniPreviewPill.layoutParams = lp
        }
    }

    private fun updatePresetHighlight() {
        val font = binding.sliderFontSize.value.toInt()
        val opacity = binding.sliderPillOpacity.value.toInt()
        val margin = binding.sliderBottomMargin.value.toInt()

        stylePresetChip(binding.chipPresetCompact, font == 17 && opacity == 75 && margin == 16)
        stylePresetChip(binding.chipPresetBalanced, font == 20 && opacity == 85 && margin == 24)
        stylePresetChip(binding.chipPresetBigScreen, font == 24 && opacity == 90 && margin == 36)
    }

    private fun stylePresetChip(chip: MaterialButton, selected: Boolean) {
        val bgColor = ContextCompat.getColor(
            this,
            if (selected) R.color.badge_granted_bg else R.color.chip_bg
        )
        val strokeColor = ContextCompat.getColor(
            this,
            if (selected) R.color.accent_green else R.color.stroke_card
        )
        val textColor = ContextCompat.getColor(
            this,
            if (selected) R.color.accent_green else R.color.text_primary
        )
        chip.backgroundTintList = ColorStateList.valueOf(bgColor)
        chip.strokeColor = ColorStateList.valueOf(strokeColor)
        chip.setTextColor(textColor)
    }

    private fun observeServiceState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                LyricsOverlayService.isRunning.collect { isRunning ->
                    updateToggleButtonAndStatus(isRunning)
                }
            }
        }
    }

    private fun refreshPermissionsAndControls() {
        val overlayGranted = Settings.canDrawOverlays(this)
        val listenerGranted = MediaNotificationListener.isEnabled(this)
        val notificationsGranted = hasNotificationsPermission()
        val allGranted = overlayGranted && listenerGranted && notificationsGranted

        stylePermissionBadge(binding.tvPermOverlayStatus, overlayGranted)
        stylePermissionBadge(binding.tvPermListenerStatus, listenerGranted)
        stylePermissionBadge(binding.tvPermNotificationsStatus, notificationsGranted)

        binding.tvPermissionsSummary.text = getString(
            if (allGranted) R.string.perm_summary_ready else R.string.perm_summary_needed
        )
        stylePillBadge(
            badge = binding.tvPermissionsSummary,
            textColorRes = if (allGranted) R.color.accent_green else R.color.accent_amber,
            bgColorRes = if (allGranted) R.color.badge_granted_bg else R.color.badge_pending_bg
        )

        binding.switchPreviewMode.isEnabled = overlayGranted
        updateToggleButtonAndStatus(LyricsOverlayService.isRunning.value)
    }

    private fun updateToggleButtonAndStatus(isRunning: Boolean) {
        val allGranted = areAllRequiredPermissionsGranted()
        binding.btnToggleOverlay.isEnabled = isRunning || allGranted

        when {
            isRunning -> {
                binding.btnToggleOverlay.text = getString(R.string.btn_stop_overlay)
                binding.btnToggleOverlay.setIconResource(R.drawable.ic_stop_overlay)
                binding.btnToggleOverlay.iconTint = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.text_primary)
                )
                binding.btnToggleOverlay.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.accent_red)
                )
                binding.btnToggleOverlay.setTextColor(
                    ContextCompat.getColor(this, R.color.text_primary)
                )

                binding.tvServiceStatusBadge.text = getString(R.string.status_active)
                stylePillBadge(
                    binding.tvServiceStatusBadge,
                    R.color.accent_green,
                    R.color.badge_active_bg
                )
            }

            allGranted -> {
                binding.btnToggleOverlay.text = getString(R.string.btn_start_overlay)
                binding.btnToggleOverlay.setIconResource(R.drawable.ic_play_overlay)
                binding.btnToggleOverlay.iconTint = ColorStateList.valueOf(0xFF07140B.toInt())
                binding.btnToggleOverlay.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.accent_green)
                )
                binding.btnToggleOverlay.setTextColor(0xFF07140B.toInt())

                binding.tvServiceStatusBadge.text = getString(R.string.status_standby)
                stylePillBadge(
                    binding.tvServiceStatusBadge,
                    R.color.text_secondary,
                    R.color.badge_standby_bg
                )
            }

            else -> {
                binding.btnToggleOverlay.text = getString(R.string.btn_grant_permissions_first)
                binding.btnToggleOverlay.icon = null
                binding.btnToggleOverlay.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.surface_card_elevated)
                )
                binding.btnToggleOverlay.setTextColor(
                    ContextCompat.getColor(this, R.color.text_muted)
                )

                binding.tvServiceStatusBadge.text = getString(R.string.status_setup)
                stylePillBadge(
                    binding.tvServiceStatusBadge,
                    R.color.accent_amber,
                    R.color.badge_pending_bg
                )
            }
        }
    }

    private fun stylePermissionBadge(badge: TextView, granted: Boolean) {
        badge.text = getString(if (granted) R.string.status_granted else R.string.status_required)
        stylePillBadge(
            badge = badge,
            textColorRes = if (granted) R.color.accent_green else R.color.accent_amber,
            bgColorRes = if (granted) R.color.badge_granted_bg else R.color.badge_pending_bg
        )
    }

    private fun stylePillBadge(badge: TextView, textColorRes: Int, bgColorRes: Int) {
        badge.setTextColor(ContextCompat.getColor(this, textColorRes))
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = resources.displayMetrics.density * 20f
            setColor(ContextCompat.getColor(this@MainActivity, bgColorRes))
        }
    }

    private fun areAllRequiredPermissionsGranted(): Boolean {
        return Settings.canDrawOverlays(this) &&
            MediaNotificationListener.isEnabled(this) &&
            hasNotificationsPermission()
    }

    private fun hasNotificationsPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun updateSyncOffsetLabel(offsetMs: Int) {
        binding.tvSyncOffsetValue.text = when {
            offsetMs > 0 -> "+$offsetMs ms"
            else -> "$offsetMs ms"
        }
    }

    private fun updateFontSizeLabel(fontSizeSp: Float) {
        binding.tvFontSizeValue.text = "${fontSizeSp.toInt()} sp"
    }

    private fun updatePillOpacityLabel(opacityPercent: Int) {
        binding.tvPillOpacityValue.text = "$opacityPercent%"
    }

    private fun updateBottomMarginLabel(marginDp: Int) {
        binding.tvBottomMarginValue.text = "$marginDp dp"
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
