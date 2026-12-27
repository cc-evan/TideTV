package io.opentv.live.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelLabelTest {
    @Test fun keepStationCodes() {
        assertEquals("C5+", Ui.shortName("CCTV-5+ 体育赛事"))
        assertEquals("C4K", Ui.shortName("CCTV 4K"))
        assertEquals("HBO", Ui.shortName("HBO HD"))
        assertEquals("BBC", Ui.shortName("BBC One"))
    }

    @Test fun skipDuplicateSuffixesAndPaddedNumbers() {
        assertEquals("海岸", Ui.shortName("海岸 00001"))
        assertEquals("内蒙古", Ui.shortName("内蒙古卫视 1080P"))
        assertEquals("广东", Ui.shortName("广东卫视"))
        assertEquals("新闻", Ui.shortName("新闻频道"))
        assertEquals("频道", Ui.shortName("频道"))
        assertEquals("123", Ui.shortName("123"))
    }

    @Test fun neverSplitSurrogatePairs() {
        assertEquals("城市𠮷", Ui.shortName("城市𠮷光"))
    }
}
