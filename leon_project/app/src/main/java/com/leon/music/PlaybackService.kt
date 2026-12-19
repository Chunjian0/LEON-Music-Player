package com.leon.music

import androidx.media3.common.ForwardingPlayer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this).build().apply {
            shuffleModeEnabled = getSharedPreferences("leon_player", MODE_PRIVATE)
                .getBoolean("shuffle_enabled", true)
        }
        exoPlayer = player

        // A track change is an explicit request to listen to another song.
        // Always resume playback after Next/Previous, even if the old track was paused.
        // Wrapping the session player makes this consistent for in-app controls,
        // the lock screen, Bluetooth/headset controls and the notification.
        val playbackPlayer = object : ForwardingPlayer(player) {
            override fun seekToNextMediaItem() {
                super.seekToNextMediaItem()
                play()
            }

            override fun seekToPreviousMediaItem() {
                super.seekToPreviousMediaItem()
                play()
            }
        }
        mediaSession = MediaSession.Builder(this, playbackPlayer).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (mediaSession?.player?.isPlaying != true) stopSelf()
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        exoPlayer?.release()
        exoPlayer = null
        super.onDestroy()
    }
}
