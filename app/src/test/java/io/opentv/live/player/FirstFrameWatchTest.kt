package io.opentv.live.player

import org.junit.Assert.*
import org.junit.Test

class FirstFrameWatchTest {
    @Test fun bufferedAvcWithoutPictureRecoversBeforeOrdinaryStallTimeout() {
        val clock = FirstFrameWatch(100)
        val budget = PlaybackMonitor()
        budget.begin(100, manual = true)
        for (now in 300L..1_499L step FirstFrameWatch.SAMPLE_MS) {
            assertFalse(clock.blocked(now, videoSelected = true, bufferedMs = 19_981))
        }
        assertTrue(clock.blocked(1_500, true, 19_981))
        assertFalse(budget.stalled(1_500, false, 0))
        assertEquals(0L, budget.retryDelayMs(firstFrameBlocked = true))
    }

    @Test fun slowOrIntermittentMediaGetsDecodeTimeAfterArrival() {
        val clock = FirstFrameWatch(0)
        assertFalse(clock.blocked(3_000, true, 999))
        assertFalse(clock.blocked(5_000, true, 1_000))
        assertFalse(clock.blocked(5_600, true, 400))
        assertFalse(clock.blocked(5_800, true, 1_100))
        assertFalse(clock.blocked(6_599, true, 1_200))
        assertTrue(clock.blocked(6_600, true, 1_200))
    }

    @Test fun audioOnlyNoTrackAndFocusLossCannotTriggerPrematureReset() {
        val clock = FirstFrameWatch(100)
        assertFalse(clock.blocked(1_000, true, 10_000))
        assertFalse(clock.blocked(2_000, false, 10_000))
        assertFalse(clock.blocked(25_000, false, 10_000))
        assertFalse(clock.blocked(25_200, true, 10_000))
        clock.suspendUntil(72_000)
        assertFalse(clock.blocked(72_200, true, 10_000))
        assertFalse(clock.blocked(73_399, true, 10_000))
        assertTrue(clock.blocked(73_400, true, 10_000))
    }

    @Test fun quickAndNetworkRecoveryShareOneBoundedBudget() {
        val m = PlaybackMonitor()
        m.begin(0, manual = true)
        assertEquals(0L, m.retryDelayMs(true))
        m.begin(1_400, manual = false)
        assertEquals(350L, m.retryDelayMs(true))
        m.begin(3_200, manual = false)
        assertNull(m.retryDelayMs(false))
        assertTrue(m.exhausted)
        m.begin(5_000, manual = true)
        assertEquals(1_200L, m.retryDelayMs(false))
        m.begin(6_200, manual = false)
        assertEquals(350L, m.retryDelayMs(true))
        assertNull(m.retryDelayMs(true))
    }

    @Test fun onlyAffectedLegacyHardwareUsesOneHlsDecoderByDefault() {
        val tv = HlsDecoderPolicy(23)
        assertFalse(tv.direct(true))
        tv.decoderStarted("OMX.google.h264.decoder")
        assertFalse(tv.direct(true))
        tv.decoderStarted("OMX.MS.AVC.Decoder")
        assertTrue(tv.direct(true))
        assertFalse(tv.direct(false))
        val modern = HlsDecoderPolicy(33)
        modern.decoderStarted("OMX.MS.AVC.Decoder")
        assertFalse(modern.direct(true))
    }

    @Test fun failedHandoffOnlyAffectsCurrentHlsSession() {
        val tv = HlsDecoderPolicy(29)
        tv.handoffBlocked()
        assertTrue(tv.direct(true))
        assertFalse(tv.direct(false))
        assertFalse(HlsDecoderPolicy(29).direct(true))
    }

    @Test fun keepHeldKeyDebounce() {
        val stepper = ChannelStepper()
        assertEquals(70L, stepper.delayMs(repeated = false))
        assertEquals(140L, stepper.delayMs(repeated = true))
    }
}
