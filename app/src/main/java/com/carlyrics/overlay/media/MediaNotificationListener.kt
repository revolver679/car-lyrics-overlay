package com.carlyrics.overlay.media

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService

/**
 * Required NotificationListenerService declaration so MediaSessionManager.getActiveSessions()
 * can read active media controllers (Spotify, YouTube Music, Apple Music, etc.) without root.
 */
class MediaNotificationListener : NotificationListenerService() {

    companion object {
        fun componentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, MediaNotificationListener::class.java)
        }

        fun isEnabled(context: Context): Boolean {
            val enabledListeners = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false

            val flatName = componentName(context).flattenToString()
            val shortFlatName = componentName(context).flattenToShortString()
            return enabledListeners.split(":").any { entry ->
                entry.equals(flatName, ignoreCase = true) ||
                    entry.equals(shortFlatName, ignoreCase = true)
            }
        }
    }
}
