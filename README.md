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
| ▶️ Playback | Play/pause, previous/next, seek, shuffle and repeat. |
| 🔎 Search | Find tracks by title, artist or album. |
| 💙 Favourites | Keep favourite tracks saved between sessions. |
| 📂 Playlists | Create playlists, add or remove songs, and browse translucent playlist cards. |
| ✨ Now Playing | Full-screen player with animated visual details, gentle automatic scrolling for long titles in the compact player, and fully wrapped song and artist names in the expanded player. |
| 🖼️ Custom backgrounds | Choose your own image and personalise the player. |
| 🧩 Artwork handling | Validate each track's cover independently and clear stale artwork from the Android lock screen before loading the next cover. |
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
- Android version code: **17**
- V1.3 refines the expanded Now Playing title area with a fixed two-line layout and very slow horizontal scrolling for overflow. Scrolling pauses with playback and resumes from the same position; artist names stay on one line with ellipsis.
- The compact Now Playing panel remains unchanged.
- App artwork and Android lock-screen artwork are handled separately: LEON keeps each track's local cover URI for the in-app player, while tracks without a cover receive explicit LEON fallback artwork in the media metadata. The app no longer mutates the active playback queue during cover changes. The Now Playing artwork supports animated GIF/WebP sources on Android 9+ and retains the gentle breathing animation while playing.
- V1.3 stability refinements: send explicit fallback artwork for tracks without local covers, keep the app's artwork source separate from lock-screen metadata, avoid replacing the active media item during track transitions, build playback queues off the UI thread, and keep decorative motion lighter in battery-saver mode.
- Dismissing LEON from Recent Apps does not stop active playback; the media session and system playback controls remain available while music is playing.
- The expanded Now Playing screen shows long song titles in a fixed two-line area, with very slow horizontal scrolling when needed. Artist names remain on one line and use an ellipsis when too long.
- The V1.3 release is the latest release; future feature updates will use V1.3 or later.

## Feedback

Found a bug or have an idea? [Open an issue](https://github.com/Chunjian0/LEON-Music-Player/issues).

---

<div align="center">

**LEON Music Player · Made for your own music library**

</div>
