<div align="center">

<img src="assets/leon-logo.svg" width="150" alt="LEON Music Player logo">

# LEON Music Player

**Your music. Your space. Your sound.**

> **LEON is a local/offline MP3 music player for Android.** It plays audio files already stored on your phone. It is not a music streaming or song-downloading app.

A personal Android music player with a clean neon interface, local music library, playlists and custom backgrounds.

[![Latest Release](https://img.shields.io/badge/Release-V1.2-43E8F5?style=for-the-badge&labelColor=080B13)](https://github.com/Chunjian0/LEON-Music-Player/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B-43E8F5?style=for-the-badge&labelColor=080B13)](#compatibility)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-B49AFF?style=for-the-badge&labelColor=080B13)](#build-from-source)

### <a href="https://github.com/Chunjian0/LEON-Music-Player/releases/latest/download/LEON-v1.2.apk">⬇ Download LEON V1.2 APK</a>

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
| 📱 Android media controls | Playback notification and lock-screen controls. |

## Screenshots

_Add screenshots here when ready._

## Download & install

1. Open the **[LEON V1.2 release page](https://github.com/Chunjian0/LEON-Music-Player/releases/tag/v1.2)**.
2. Download **LEON-v1.2.apk**.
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

- Current release: **LEON V1.2**
- Android version code: **13**
- V1.2 includes the centred light-cyan launcher logo refresh.
- Long song titles in the lower Now Playing panel slowly scroll after a short pause, making the full title readable without rushing.
- The expanded Now Playing screen wraps long song titles and artist names onto additional centred lines instead of cutting them off.
- The V1.2 release is the latest release; future feature updates will use V1.3 or later.

## Feedback

Found a bug or have an idea? [Open an issue](https://github.com/Chunjian0/LEON-Music-Player/issues).

---

<div align="center">

**LEON Music Player · Made for your own music library**

</div>
