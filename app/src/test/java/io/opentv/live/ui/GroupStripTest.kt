package io.opentv.live.ui

import org.junit.Assert.*
import org.junit.Test

class GroupStripTest {
    @Test fun shortStripIsComplete() {
        assertEquals(0..4, GroupStrip.range(5, 2))
        assertTrue(GroupStrip.range(0, 1).isEmpty())
        assertEquals(-1, GroupStrip.advance(0, 0, 1))
    }

    @Test fun tenThousandGroupsStayBoundedAtBothEdges() {
        val count = 10_003
        for (i in 0 until count) {
            val strip = GroupStrip.range(count, i)
            assertTrue(i in strip)
            assertTrue(strip.first >= 0 && strip.last < count)
            assertTrue(strip.last - strip.first < GroupStrip.MAX_VISIBLE)
        }
        assertEquals(count - 1, GroupStrip.advance(count, count - 5, 10))
        assertEquals(0, GroupStrip.advance(count, 3, -10))
    }

    @Test fun pagingDoesNotSkipGroupsWhenChangingDirection() {
        assertEquals(11, GroupStrip.advance(15, 10, 1))
        assertTrue(10 in GroupStrip.range(15, 11))
        assertEquals(10, GroupStrip.advance(15, 11, -1))
    }
}
