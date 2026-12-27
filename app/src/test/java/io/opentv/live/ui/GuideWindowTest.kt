// 2026-12-27 TideTV：节目单横向选台与跨频道焦点。
package io.opentv.live.ui

import io.opentv.live.data.Program
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideWindowTest {
    private val schedule = listOf(
        Program("channel", "早间", "", -10, 50),
        Program("channel", "午间", "", 100, 130),
        Program("channel", "晚间", "", 140, 210)
    )

    @Test fun startsAtCurrentTimeAndKeepsSelectedPeriodVisible() {
        val window = GuideWindow(0, 200, 101)
        window.resize(40)
        assertEquals(91, window.left)
        assertEquals(1, window.position(schedule))
        window.move(schedule, true)
        assertEquals(2, window.position(schedule))
        assertTrue(window.cursor in window.left until window.right)
        window.move(schedule, false)
        assertEquals(100, window.left)
        assertEquals(1, window.position(schedule))
    }

    @Test fun gapSelectsAdjacentProgrammeInRequestedDirection() {
        for (direction in listOf(true, false)) {
            val window = GuideWindow(0, 200, 60)
            window.resize(80)
            assertTrue(window.position(schedule) < 0)
            window.move(schedule, direction)
            assertEquals(if (direction) 1 else 0, window.position(schedule))
        }
    }

    @Test fun panningAndResizingStayInsideDayBounds() {
        val window = GuideWindow(0, 200, 197)
        window.resize(40)
        assertEquals(200, window.right)
        window.drag(-1000)
        assertEquals(0, window.left)
        window.drag(1000)
        assertEquals(200, window.right)
        window.resize(600)
        assertEquals(0, window.left)
        assertEquals(200, window.right)
    }
}
