# LEON Music Player

<p align="center">
  <strong>LEON</strong><br/>
  <em>A personal music interface.</em>
</p>

A clean, cyberpunk-inspired Android music player for your own music library. LEON combines a dark neon interface with practical playback controls, personalisation, and playlist management.

## Download LEON V1.1

**The latest release is here, with improved playlist management and a refreshed translucent playlist interface.**

- **[Download LEON V1.1 APK](https://github.com/Chunjian0/LEON-Music-Player/releases/latest/download/LEON-v1.1.apk)**
- [View all GitHub Releases](https://github.com/Chunjian0/LEON-Music-Player/releases)

Download the APK to your Android phone, open it, and approve installation from your browser or file manager if Android asks. This is a direct GitHub download; Google Play is not required.

> Android may show an installation warning because this APK is distributed directly rather than through Google Play. The GitHub Release is the official download source for this project.

## Features

- **Your local music library** — scan and play audio stored on your Android device.
- **Playback controls** — play/pause, previous/next, seek, shuffle, and repeat.
- **Search** — find tracks by title, artist, or album.
- **Favourites** — save favourite tracks between sessions.
- **Playlists** — create playlists, add or remove songs, and browse them in translucent horizontal cards that keep your custom wallpaper visible.
- **Now Playing** — dedicated full-screen player with animated visual details.
- **Personal backgrounds** — choose an image from your device and change the app wallpaper.
- **Custom player interface** — translucent panels, adaptive app icon, and a dark neon LEON theme.
- **Android media integration** — playback notification and lock-screen media controls.

## Compatibility

- Android 8.0 (API 26) or newer.
- Requires permission to access your device's audio library.
- Designed for phones; interface adapts to available screen space.

## Privacy

LEON is designed around music stored on your device. It does not require an account. Your selected wallpaper and music preferences are stored locally by the app. The player does not need an online music catalogue to play your local tracks.

## Project structure

The Android Studio project is in `leon_project/`.

## Build from source

Requirements:
- JDK 17
- Android SDK 35
- Gradle 8.9 (the GitHub Actions workflow sets this up automatically)

Build a debug APK:

```bash
cd leon_project
gradle --no-daemon assembleDebug
```

The APK is generated at:

`app/build/outputs/apk/debug/app-debug.apk`

## Versioning

- **Public release:** LEON V1.1
- Android `versionCode`: 11, so existing test installations can update to this public build.
- Future public updates will use V1.2, V1.3, and so on.

## Feedback

Found a bug or have an idea? Please open an issue in the [GitHub repository](https://github.com/Chunjian0/LEON-Music-Player/issues).
