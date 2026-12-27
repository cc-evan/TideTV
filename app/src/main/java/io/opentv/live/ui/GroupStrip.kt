// 2026-12-27 TideTV。只创建选中分组附近的少量按钮。
package io.opentv.live.ui

internal object GroupStrip {
    const val MAX_VISIBLE = 11
    fun range(size: Int, index: Int): IntRange {
        if (size <= 0) return IntRange.EMPTY
        val count = minOf(size, MAX_VISIBLE)
        val start = (index - count / 2).coerceIn(0, size - count)
        return start until start + count
    }

    fun advance(size: Int, index: Int, delta: Int): Int {
        if (size <= 0) return -1
        return (index + delta).coerceIn(0, size - 1)
    }
}
