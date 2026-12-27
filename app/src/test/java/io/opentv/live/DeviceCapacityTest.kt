package io.opentv.live

import org.junit.Assert.*
import org.junit.Test

class DeviceCapacityTest {
    private val mib = 1024L * 1024

    @Test fun oneGiBWithoutAndroidLowRamFlagIsConstrained() {
        val profile = DeviceCapacity(false, 256, 1024 * mib)
        assertTrue(profile.limited)
        assertEquals(1, profile.fetchers)
    }

    @Test fun honoursHeapAndSystemFlagIndependently() {
        assertTrue(DeviceCapacity(true, 384, 4096 * mib).limited)
        assertTrue(DeviceCapacity(false, 96, 2048 * mib).limited)
        assertEquals(1, DeviceCapacity(false, 160, 3072 * mib).fetchers)
    }

    @Test fun normalDevicesCanStillPreload() {
        val profile = DeviceCapacity(false, 256, 2048 * mib)
        assertFalse(profile.limited)
        assertEquals(2, profile.fetchers)
        assertFalse(DeviceCapacity(false, 256, 0).limited)
    }
}
