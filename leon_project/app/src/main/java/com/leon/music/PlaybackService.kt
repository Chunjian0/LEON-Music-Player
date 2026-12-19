package com.leon.music

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val exoPlayer = ExoPlayer.Builder(this).build()
        // Shuffle is enabled on first launch, so playback is already random without opening LEON.
        exoPlayer.shuffleModeEnabled = getSharedPreferences("leon_player", MODE_PRIVATE)
            .getBoolean("shuffle_enabled", true)
        mediaSession = MediaSession.Builder(this, exoPlayer).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    // Keep the foreground media session alive when the user swipes LEON from Recents.
    // Android's media notification remains the playback surface while audio is active.
    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (mediaSession?.player?.isPlaying != true) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.let { session ->
            session.player.release()
            session.release()
        }
        mediaSession = null
        super.onDestroy()
    }
}