package com.leon.music

import android.content.Context
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

@OptIn(UnstableApi::class)
private class LeonAudioRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        // A moderately larger AudioTrack buffer helps absorb brief CPU scheduling
        // delays when other apps become active, without changing the music data.
        val bufferProvider = DefaultAudioTrackBufferSizeProvider.Builder()
            .setMinPcmBufferDurationUs(PlaybackTuning.AUDIO_TRACK_MIN_PCM_BUFFER_US)
            .setMaxPcmBufferDurationUs(PlaybackTuning.AUDIO_TRACK_MAX_PCM_BUFFER_US)
            .setPcmBufferMultiplicationFactor(PlaybackTuning.AUDIO_TRACK_PCM_MULTIPLIER)
            .setPassthroughBufferDurationUs(PlaybackTuning.AUDIO_TRACK_PASSTHROUGH_BUFFER_US)
            .build()

        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioTrackBufferSizeProvider(bufferProvider)
            .build()
    }
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Keep a useful safety buffer for local-file playback while allowing
        // a newly selected track to start without waiting for a large buffer.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                PlaybackTuning.MIN_BUFFER_MS,
                PlaybackTuning.MAX_BUFFER_MS,
                PlaybackTuning.START_PLAYBACK_BUFFER_MS,
                PlaybackTuning.REBUFFER_MS
            )
            .build()

        val player = ExoPlayer.Builder(this)
            .setRenderersFactory(LeonAudioRenderersFactory(this))
            .setLoadControl(loadControl)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                shuffleModeEnabled = getSharedPreferences("leon_player", MODE_PRIVATE)
                    .getBoolean("shuffle_enabled", PlaybackTuning.SHUFFLE_ENABLED_BY_DEFAULT)
                // Shuffle should keep producing another randomized cycle instead
                // of stopping after every item in the current shuffle order was played.
                if (shuffleModeEnabled) {
                    repeatMode = PlaybackTuning.initialRepeatMode(shuffleModeEnabled)
                }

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

        // Handle both legacy and media-item navigation calls. Some controllers
        // use seekToNext()/seekToPrevious(), while others use the media-item forms.
        val playbackPlayer = object : ForwardingPlayer(player) {
            override fun seekToNext() {
                super.seekToNext()
                play()
            }

            override fun seekToPrevious() {
                super.seekToPrevious()
                play()
            }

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
