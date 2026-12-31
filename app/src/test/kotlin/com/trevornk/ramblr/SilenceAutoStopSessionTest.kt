package com.trevornk.ramblr

import org.junit.Assert.assertEquals
import org.junit.Test

class SilenceAutoStopSessionTest {
    private var now = 0L
    private var stops = 0
    private val session = SilenceAutoStopSession(1_000L, { stops++ }, { now })

    private fun feed(sample: Int = 0, samples: Int = SilenceAutoStopSession.WINDOW_SIZE) {
        val pcm = ByteArray(2 * samples) { if (it % 2 == 0) sample.toByte() else (sample shr 8).toByte() }
        session.onChunk(pcm, pcm.size)
    }

    @Test fun `speech on either side of zero resets silence and the threshold fires once`() {
        // 327 and 328 are immediately below and above -40 dBFS for PCM16.
        now = 900
        feed(328)
        now = 1_100
        feed(327)
        assertEquals(0, stops)
        now = 1_800
        feed(-328)
        now = 2_799
        feed(-327)
        assertEquals(0, stops)
        now = 2_800
        feed()
        feed()
        assertEquals(1, stops)
    }

    @Test fun `initial silence requires a complete window and resume excludes paused time`() {
        now = 1_000
        feed(samples = 0)
        feed(samples = SilenceAutoStopSession.WINDOW_SIZE - 1)
        assertEquals(0, stops)
        feed(samples = 1)
        assertEquals(1, stops)
        now = 90_000
        session.onResume()
        feed()
        assertEquals(1, stops)
        now += 1_000
        feed()
        assertEquals(2, stops)
        session.release()
        session.onResume()
        now += 1_000
        feed()
        assertEquals(2, stops)
    }
}
