package com.leon.music

import androidx.media3.common.Player

/** Centralized playback tuning values covered by local JVM regression tests. */
internal object PlaybackTuning {
    const val MIN_BUFFER_MS = 10_000
    const val MAX_BUFFER_MS = 30_000
    const val START_PLAYBACK_BUFFER_MS = 250
    const val REBUFFER_MS = 750
    const val AUDIO_TRACK_MIN_PCM_BUFFER_US = 500_000
    const val AUDIO_TRACK_MAX_PCM_BUFFER_US = 1_000_000
    const val AUDIO_TRACK_PCM_MULTIPLIER = 4
    const val AUDIO_TRACK_PASSTHROUGH_BUFFER_US = 500_000
    const val SHUFFLE_ENABLED_BY_DEFAULT = true

    fun initialRepeatMode(shuffleEnabled: Boolean): Int =
        if (shuffleEnabled) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
}
