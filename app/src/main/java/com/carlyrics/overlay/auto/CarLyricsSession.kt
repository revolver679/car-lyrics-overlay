package com.carlyrics.overlay.auto

import android.content.Intent
import androidx.car.app.Screen
import androidx.car.app.Session

class CarLyricsSession : Session() {

    override fun onCreateScreen(intent: Intent): Screen {
        return CarLyricsScreen(carContext)
    }
}
