package com.carlyrics.overlay.auto

import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/**
 * Android Auto entry point so CarLyrics appears directly on car head units
 * (including Coolwalk split-screen alongside Google Maps) when connected via USB/wireless.
 */
class CarLyricsCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    }

    override fun onCreateSession(): Session {
        return CarLyricsSession()
    }
}
