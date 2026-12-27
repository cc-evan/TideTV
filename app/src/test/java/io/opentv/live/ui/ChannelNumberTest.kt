package io.opentv.live.ui

import org.junit.Assert.*
import org.junit.Test

class ChannelNumberTest {
    @Test fun leadingZerosAndInvalidInput() {
        assertEquals(1, ChannelNumber.target("001", 2))
        assertEquals(10000, ChannelNumber.target("10000", 10000))
        for (bad in listOf("", "0", "-1", "x", "99", "999999999999999")) assertNull(ChannelNumber.target(bad, 10))
    }

    @Test fun allowTimeToCompletePrefixes() {
        assertEquals(1500L, ChannelNumber.waitMs("1", 10))
        assertEquals(1500L, ChannelNumber.waitMs("0", 5))
        assertEquals(0L, ChannelNumber.waitMs("8", 12))
        assertEquals(0L, ChannelNumber.waitMs("008", 999))
        assertEquals(1500L, ChannelNumber.waitMs("200", 2000))
        assertEquals(0L, ChannelNumber.waitMs("10000", 10000))
    }

    @Test fun dialAsSoonAsNumberIsUnambiguous() {
        for (prefix in listOf("0", "00", "1", "2", "3", "4", "03", "04")) {
            assertEquals(prefix, 1500L, ChannelNumber.waitMs(prefix, 41))
        }
        for (number in listOf("5", "05", "9", "10", "38", "39", "039", "40", "41", "041")) {
            assertEquals(number, 0L, ChannelNumber.waitMs(number, 41))
        }
        assertEquals(380L, ChannelNumber.waitMs("42", 41))
        assertEquals(1500L, ChannelNumber.waitMs("39", 390))
        assertEquals(0L, ChannelNumber.waitMs("39", 389))
    }
}
