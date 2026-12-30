package com.carlyrics.overlay

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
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
import com.carlyrics.overlay.prefs.OverlayPreferences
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
        setupSliders()
        observeServiceState()
    }

    private fun applySystemBarInsets() {
        val extraBottomPx = (120 * resources.displayMetrics.density).toInt()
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
            // If user enables Test Preview Mode and overlay permission is already granted,
            // start the overlay service immediately so they can see the live preview.
            if (isChecked && !LyricsOverlayService.isRunning.value && Settings.canDrawOverlays(this)) {
                LyricsOverlayService.start(this)
            }
        }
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
        }

        binding.sliderPillOpacity.addOnChangeListener { _, value, fromUser ->
            val opacity = value.toInt()
            updatePillOpacityLabel(opacity)
            if (fromUser) {
                preferences.pillOpacityPercent = opacity
            }
        }

        binding.sliderBottomMargin.addOnChangeListener { _, value, fromUser ->
            val marginDp = value.toInt()
            updateBottomMarginLabel(marginDp)
            if (fromUser) {
                preferences.bottomMarginDp = marginDp
            }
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
    }

    private fun observeServiceState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                LyricsOverlayService.isRunning.collect { isRunning ->
                    updateToggleButton(isRunning)
                }
            }
        }
    }

    private fun refreshPermissionsAndControls() {
        val overlayGranted = Settings.canDrawOverlays(this)
        val listenerGranted = MediaNotificationListener.isEnabled(this)
        val notificationsGranted = hasNotificationsPermission()

        stylePermissionBadge(binding.tvPermOverlayStatus, overlayGranted)
        stylePermissionBadge(binding.tvPermListenerStatus, listenerGranted)
        stylePermissionBadge(binding.tvPermNotificationsStatus, notificationsGranted)

        binding.switchPreviewMode.isEnabled = overlayGranted
        updateToggleButton(LyricsOverlayService.isRunning.value)
    }

    private fun updateToggleButton(isRunning: Boolean) {
        val allGranted = areAllRequiredPermissionsGranted()
        binding.btnToggleOverlay.isEnabled = isRunning || allGranted

        when {
            isRunning -> {
                binding.btnToggleOverlay.text = getString(R.string.btn_stop_overlay)
                binding.btnToggleOverlay.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.accent_red)
                )
                binding.btnToggleOverlay.setTextColor(
                    ContextCompat.getColor(this, R.color.text_primary)
                )
            }

            allGranted -> {
                binding.btnToggleOverlay.text = getString(R.string.btn_start_overlay)
                binding.btnToggleOverlay.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.accent_green)
                )
                binding.btnToggleOverlay.setTextColor(0xFF07140B.toInt())
            }

            else -> {
                binding.btnToggleOverlay.text = getString(R.string.btn_grant_permissions_first)
                binding.btnToggleOverlay.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.surface_card_elevated)
                )
                binding.btnToggleOverlay.setTextColor(
                    ContextCompat.getColor(this, R.color.text_muted)
                )
            }
        }
    }

    private fun stylePermissionBadge(badge: TextView, granted: Boolean) {
        val textColor = ContextCompat.getColor(
            this,
            if (granted) R.color.accent_green else R.color.accent_amber
        )
        val bgColor = ContextCompat.getColor(
            this,
            if (granted) R.color.badge_granted_bg else R.color.badge_pending_bg
        )
        badge.text = getString(if (granted) R.string.status_granted else R.string.status_required)
        badge.setTextColor(textColor)
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = resources.displayMetrics.density * 20f
            setColor(bgColor)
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
}
