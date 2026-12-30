# CarLyrics Overlay

Native Android application (Kotlin, Gradle Kotlin DSL) that displays real-time synchronized song lyrics from Spotify (with fallback to YouTube Music, Apple Music, etc.) as a sleek, semi-transparent, click-through frosted-glass pill overlay on top of Google Maps or any navigation app.

Built for car head units, Android AI Boxes, and landscape dashboard mounts — **no root required**.

## Features
- **Real-Time Media Detection:** Uses `NotificationListenerService` + `MediaSessionManager` with smooth playback position interpolation (`160ms` sync loop) and automatic hide when playback pauses or stops.
- **Synced Lyrics via LRCLIB:** Fetches `.lrc` synced lyrics with automatic title cleaning (`- Remastered`, `(feat. ...)`, `(Live)`, etc.), `/api/search` fallback, and a 64-track in-memory LRU cache.
- **Click-Through Frosted Pill Overlay:** `WindowManager` overlay (`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_IN_SCREEN`) so map pan/zoom/tap gestures pass straight through to Google Maps.
- **Material 3 Dark Dashboard (Portrait & Landscape):**
  - Auto-refreshing permission checklist (Display Over Other Apps, Notification Access, Android 13+ Notifications)
  - Start / Stop Overlay toggle & persistent notification with quick **Stop** button
  - **Test Preview Mode** to tune styling without playing music
  - Live customization sliders: Bluetooth Sync Offset (`-2000ms` to `+2000ms`), Font Size (`16sp`–`28sp`), Pill Opacity (`30%`–`95%`), and Bottom Margin (`0dp`–`150dp`).

## Build
```bash
./gradlew testDebugUnitTest assembleDebug
```
The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
