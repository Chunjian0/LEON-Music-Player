package com.leon.music

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTuningTest {
    @Test fun audioBufferWindowIsPositiveAndOrdered() {
        assertTrue(PlaybackTuning.MIN_BUFFER_MS > 0)
        assertTrue(PlaybackTuning.MAX_BUFFER_MS >= PlaybackTuning.MIN_BUFFER_MS)
        assertTrue(PlaybackTuning.START_PLAYBACK_BUFFER_MS > 0)
        assertTrue(PlaybackTuning.REBUFFER_MS >= PlaybackTuning.START_PLAYBACK_BUFFER_MS)
    }

    @Test fun audioTrackBufferWindowIsPositiveAndOrdered() {
        assertTrue(PlaybackTuning.AUDIO_TRACK_MIN_PCM_BUFFER_US > 0)
        assertTrue(PlaybackTuning.AUDIO_TRACK_MAX_PCM_BUFFER_US >= PlaybackTuning.AUDIO_TRACK_MIN_PCM_BUFFER_US)
        assertTrue(PlaybackTuning.AUDIO_TRACK_PCM_MULTIPLIER > 0)
        assertTrue(PlaybackTuning.AUDIO_TRACK_PASSTHROUGH_BUFFER_US > 0)
    }

    @Test fun shuffleStartsWithRepeatAll() {
        assertEquals(Player.REPEAT_MODE_ALL, PlaybackTuning.initialRepeatMode(true))
    }

    @Test fun nonShuffleStartsWithRepeatOff() {
        assertEquals(Player.REPEAT_MODE_OFF, PlaybackTuning.initialRepeatMode(false))
    }
}
