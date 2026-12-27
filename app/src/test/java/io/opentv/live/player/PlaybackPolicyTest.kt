// 2026-12-27 TideTV 新增：不依赖真实时钟、网络和解码器的播放策略测试。
package io.opentv.live.player

import io.opentv.live.data.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPolicyTest {
    private val monitor = PlaybackMonitor()

    @Test fun shortPlaybackCannotCauseInfiniteRetries() {
        monitor.begin(0, manual = true)
        assertEquals(1_200L, monitor.retryDelayMs())
        monitor.begin(1_200, manual = false)
        for (i in 1L..19L) assertFalse(monitor.stalled(i * 1_000 + 1_200, true, i * 1_000))
        assertEquals(2_400L, monitor.retryDelayMs())
        monitor.begin(22_600, manual = false)
        assertFalse(monitor.stalled(23_600, true, 500))
        assertNull(monitor.retryDelayMs())
        assertTrue(monitor.exhausted)

        monitor.begin(24_000, manual = true)
        assertFalse(monitor.exhausted)
        assertEquals(1_200L, monitor.retryDelayMs())
    }

    @Test fun retryBudgetRequiresTwentyUninterruptedSecondsOfProgress() {
        monitor.begin(0, manual = true)
        monitor.retryDelayMs()
        monitor.begin(1_200, manual = false)
        for (i in 2L..18L) monitor.stalled(i * 1_000, true, i * 1_000)
        // 中断即使发生在两次采样之间也必须重新计时。
        monitor.interrupted()
        for (i in 19L..38L) monitor.stalled(i * 1_000, true, i * 1_000)
        assertEquals(1, monitor.retries)
        monitor.stalled(39_000, true, 39_000)
        assertEquals(0, monitor.retries)
    }

    @Test fun bufferingAndFrozenPlaybackBothTimeOut() {
        monitor.begin(100, manual = true)
        assertFalse(monitor.stalled(15_099, false, 0))
        assertTrue(monitor.stalled(15_100, false, 0))
        monitor.begin(20_000, manual = false)
        assertFalse(monitor.stalled(21_000, true, 500))
        assertFalse(monitor.stalled(35_999, true, 500))
        assertTrue(monitor.stalled(36_000, true, 500))
    }

    @Test fun slidingWindowProgressAndNewConnectionRestartTimeout() {
        monitor.begin(10_000, manual = true)
        assertFalse(monitor.stalled(11_000, true, 60_000))
        assertFalse(monitor.stalled(25_000, true, 5_000))
        assertFalse(monitor.stalled(39_000, false, 5_000))
        monitor.begin(40_000, manual = false)
        assertFalse(monitor.stalled(54_999, false, 0))
    }

    private val channels = (1..5).map {
        Channel("c$it", "频道 $it", "", "", "", "https://example.com/$it", "s", it)
    }

    @Test fun rapidStepsCoalesceAndWrapInBothDirections() {
        val stepper = ChannelStepper()
        val current = channels.last()
        assertEquals(channels.first(), stepper.step(channels, current, 1))
        stepper.step(channels, current, 1)
        stepper.step(channels, current, 1)
        stepper.step(channels, current, -1)
        assertEquals(-1, stepper.direction)
        assertEquals(channels[1], stepper.take())
        assertNull(stepper.take())
        assertEquals(current, stepper.step(channels, channels.first(), -1))
    }

    @Test fun pendingSelectionUsesIdentityWhenPlaylistChanges() {
        val stepper = ChannelStepper()
        val current = channels.first()
        stepper.step(channels, current, 1)
        assertEquals(channels[2], stepper.step(channels.drop(1), current, 1))
        stepper.take()
        assertEquals(channels.last(), stepper.step(channels.takeLast(1), current, -1))
    }
}
