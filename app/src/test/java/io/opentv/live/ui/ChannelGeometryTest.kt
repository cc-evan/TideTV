package io.opentv.live.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelGeometryTest {
    @Test fun standardGridPreservesAspect() {
        assertEquals(180, ChannelGeometry.thumbHeight(320, 550, 24, 84, 120, false))
    }

    @Test fun twoDemoRowsLeaveRoomForBothCaptions() {
        for (height in 310..480) {
            val thumb = ChannelGeometry.thumbHeight(282, height, 13, 42, 90, true)
            assertTrue(thumb <= 282 * 9 / 16)
            assertTrue(2 * (thumb + 42) + 13 <= height)
        }
    }

    @Test fun unmeasuredOrCompactGridStillHasATarget() {
        assertEquals(180, ChannelGeometry.thumbHeight(320, 0, 40, 84, 128, true))
        assertEquals(100, ChannelGeometry.thumbHeight(100, 0, 0, 42, 100, false))
    }

    @Test fun wideTileKeepsTheLighthouseAndBoatInsideTheCrop() {
        // 640 × 360 画面中的塔尖在 30px，船身底部约为 260px。
        val top = ChannelGeometry.posterTop("sample_beacon", 248, 360f)
        assertTrue(top + 30f > 0 && top + 260f < 248)
        assertEquals(0f, ChannelGeometry.posterTop("sample_beacon", 380, 360f), .001f)
        for (id in listOf("sample_beacon", "sample_balloon", "sample_wind", "other")) {
            for (height in 120..360) {
                val y = ChannelGeometry.posterTop(id, height, 360f)
                assertTrue(y <= 0 && y + 360 >= height)
            }
        }
    }
}
