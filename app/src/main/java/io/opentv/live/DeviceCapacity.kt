// TideTV 2026-12-27。旧盒子可能报告很大的应用堆，却未设置 Android 低内存标记。
package io.opentv.live

internal class DeviceCapacity(lowRamFlag: Boolean, heapMiB: Int, totalBytes: Long) {
    val limited = lowRamFlag || heapMiB in 1..127 || totalBytes in 1L..(1280L * 1024 * 1024)
    val fetchers = if (limited || heapMiB in 1..191) 1 else 2
}
