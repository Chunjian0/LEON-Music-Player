<div align="center">

<img src="assets/leon-logo.svg" width="150" alt="LEON Music Player logo">

# LEON Music Player

**Your music. Your space. Your sound.**

> **LEON is a local/offline MP3 music player for Android.** It plays audio files already stored on your phone. It is not a music streaming or song-downloading app.

A personal Android music player with a clean neon interface, local music library, playlists and custom backgrounds.

[![Latest Release](https://img.shields.io/badge/Release-V1.3-43E8F5?style=for-the-badge&labelColor=080B13)](https://github.com/Chunjian0/LEON-Music-Player/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B-43E8F5?style=for-the-badge&labelColor=080B13)](#compatibility)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-B49AFF?style=for-the-badge&labelColor=080B13)](#build-from-source)

### <a href="https://github.com/Chunjian0/LEON-Music-Player/releases/latest/download/LEON-v1.3.apk">⬇ Download LEON V1.3 APK</a>

</div>

---

## What's LEON?

LEON is an offline-first music player for Android. It focuses on your own audio library and gives it a personalised, dark neon listening space. No account or online music catalogue is required.

## Features

| Feature | Description |
|---|---|
| 🎵 Local music library | Scan and play audio stored on your Android device. |
| ▶️ Playback | Play/pause, previous/next, seek, shuffle and repeat. Next/Previous always starts the selected track, even if playback was paused. |
| 🔎 Search | Find tracks by title, artist or album. |
| 💙 Favourites | Keep favourite tracks saved between sessions. |
| 📂 Playlists | Create playlists, add or remove songs, and browse translucent playlist cards. |
| ✨ Now Playing | Full-screen player with animated visual details, gentle automatic scrolling for long titles in the compact player, and fully wrapped song and artist names in the expanded player. |
| 🖼️ Custom backgrounds | Choose your own image and personalise the player. |
| 🧩 Artwork handling | Keep in-app artwork separate from Android lock-screen artwork and prevent stale covers from carrying over between tracks. |
| 📱 Android media controls | Playback notification and lock-screen controls. |

## Screenshots

_Add screenshots here when ready._

## Download & install

1. Open the **[LEON V1.3 release page](https://github.com/Chunjian0/LEON-Music-Player/releases/tag/v1.3)**.
2. Download **LEON-v1.3.apk**.
3. Open the APK on your Android phone and approve installation if Android asks.

> Android may display a warning for apps installed outside Google Play. Only download the APK from this repository's Releases page.

## Compatibility

- Android 8.0 (API 26) or newer.
- Requires permission to access audio files on your device.
- Designed for Android phones.

## Privacy

- No account required.
- Music playback uses audio stored on your device.
- Wallpaper and player preferences are stored locally.
- No online music catalogue is needed for playback.

## Build from source

**Requirements**
- JDK 17
- Android SDK 35
- Gradle 8.9

Build a debug APK:

```bash
cd leon_project
gradle --no-daemon assembleDebug
```

Output:

`app/build/outputs/apk/debug/app-debug.apk`

## Version

- Current release: **LEON V1.3**
- Android version code: **25**
- Next/Previous always starts playback, even when the current song was paused (including when triggered from the lock screen or notification controls). The same behavior is applied at the MediaSession level so in-app, lock-screen, notification and supported external media controls behave consistently.
- The compact Now Playing panel remains unchanged.
- App artwork and Android lock-screen artwork are handled separately. Lock-screen artwork is validated separately before being sent to Android. If a track has no readable local cover, LEON sends an explicit fallback image so the previous track's cover is not reused. In-app album artwork loading and display are unchanged.
- The Now Playing artwork supports animated GIF/WebP sources on Android 9+ and retains the gentle breathing animation while playing.
- Playback reliability: ExoPlayer uses local wake mode during active screen-off playback, explicit media audio attributes with Android audio-focus handling, and automatic pause when a wired/Bluetooth headset is disconnected. Build 25 increases the PCM AudioTrack buffer window to help absorb brief scheduling delays when other apps become active, and pauses animated album-art rendering while LEON is not in the foreground to reduce background CPU/GPU competition. Lightweight audio-underrun, decoder and audio-sink diagnostics are available in Android logs for troubleshooting. Build 23 also tunes the local-audio startup/rebuffer thresholds and applies consistent auto-resume behavior to both MediaSession Next/Previous navigation call paths. These changes aim to reduce track-start delay while retaining a practical buffer against interruptions.
- Shuffle behavior: enabling Shuffle also enables Repeat All when repeat was off, so playback continues into another randomized cycle instead of stopping after the current shuffle order is exhausted. The Repeat control remains available to change the repeat mode.
- Playback performance improvements: MediaStore library scans now run off the UI thread; the playback queue is built once per library refresh and reused for track selection; rapid taps while the first queue is building are coalesced into the latest selection; artwork decoding is capped at 512 px while preserving animated covers on Android 9+.
- V1.3 stability refinements include off-main-thread queue preparation, reduced UI polling, and lighter decorative motion in battery-saver mode. The LEON AUDIO equalizer continues animating during playback, including when Android battery saver is enabled.
- Dismissing LEON from Recent Apps does not stop active playback; the media session and system playback controls remain available while music is playing.
- The expanded Now Playing screen shows long song titles in a fixed two-line area, with very slow horizontal scrolling when needed. Artist names remain on one line and use an ellipsis when too long.

## Feedback

Found a bug or have an idea? [Open an issue](https://github.com/Chunjian0/LEON-Music-Player/issues).

---

<div align="center">

**LEON Music Player · Made for your own music library**

</div>
