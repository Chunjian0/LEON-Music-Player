package com.leon.music

import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()

        // Keep the CPU awake while audio is actively playing with the screen off.
        // Audio focus is handled by Media3 so interruptions are coordinated with Android.
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                shuffleModeEnabled = getSharedPreferences("leon_player", MODE_PRIVATE)
                    .getBoolean("shuffle_enabled", true)

                // Keep lightweight diagnostics so real audio underruns and decoder errors
                // can be distinguished from UI animation/frame drops during testing.
                addAnalyticsListener(object : AnalyticsListener {
                    override fun onAudioUnderrun(
                        eventTime: AnalyticsListener.EventTime,
                        bufferSize: Int,
                        bufferSizeMs: Long,
                        elapsedSinceLastFeedMs: Long
                    ) {
                        Log.w(
                            TAG,
                            "Audio underrun: bufferSize=$bufferSize, bufferMs=$bufferSizeMs, " +
                                "elapsedSinceLastFeedMs=$elapsedSinceLastFeedMs"
                        )
                    }

                    override fun onAudioDecoderInitialized(
                        eventTime: AnalyticsListener.EventTime,
                        decoderName: String,
                        initializedTimestampMs: Long,
                        initializationDurationMs: Long
                    ) {
                        Log.i(TAG, "Audio decoder initialized: $decoderName in ${initializationDurationMs}ms")
                    }

                    override fun onAudioCodecError(
                        eventTime: AnalyticsListener.EventTime,
                        audioCodecError: Exception
                    ) {
                        Log.e(TAG, "Audio codec error", audioCodecError)
                    }

                    override fun onAudioSinkError(
                        eventTime: AnalyticsListener.EventTime,
                        audioSinkError: Exception
                    ) {
                        Log.e(TAG, "Audio sink error", audioSinkError)
                    }
                })

                addListener(object : Player.Listener {
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        Log.e(TAG, "Playback error: ${error.errorCodeName}", error)
                    }
                })
            }
        exoPlayer = player

        // A track change is an explicit request to listen to another song.
        // Always resume playback after Next/Previous, including lock-screen,
        // notification and supported external media controls.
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

    private companion object {
        const val TAG = "LEONPlayback"
    }
}
