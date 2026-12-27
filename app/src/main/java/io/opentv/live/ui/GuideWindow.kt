// 2026-12-27 TideTV：整个节目表共用一个时间窗口，方向键和触摸都只调整这个窗口。
package io.opentv.live.ui

import io.opentv.live.data.Program

internal class GuideWindow(val start: Long, val end: Long, initial: Long) {
    private var duration = 0L
    var cursor = initial.coerceIn(start, end - 1)
        private set
    var left = start
        private set
    val right: Long get() = left + duration

    fun resize(span: Long) {
        val value = span.coerceIn(1L, end - start)
        if (duration == value) return
        duration = value
        left = (cursor - duration / 4).coerceIn(start, end - duration)
    }

    fun drag(delta: Long) {
        val updated = (left + delta).coerceIn(start, end - duration)
        cursor += updated - left
        left = updated
    }

    /** 返回正在选中的节目，空档时返回插入点的按位取反值。 */
    fun position(programs: List<Program>): Int {
        val hit = programs.binarySearchBy(cursor) { it.start }
        if (hit >= 0) return hit
        val prior = -hit - 2
        return if (prior >= 0 && programs[prior].stop > cursor) prior else hit
    }

    fun move(programs: List<Program>, forward: Boolean) {
        val index = position(programs)
        val destination = when {
            index >= 0 -> if (forward) index + 1 else index - 1
            forward -> -index - 1
            else -> -index - 2
        }
        val target = programs.getOrNull(destination)
        if (target == null) {
            if (programs.isEmpty()) drag(if (forward) duration / 2 else -duration / 2)
            return
        }
        val from = maxOf(target.start, start)
        val to = minOf(target.stop, end)
        cursor = from + (to - from) / 2
        left = when {
            to - from >= duration -> cursor - duration / 2
            from < left -> from
            to > right -> to - duration
            else -> left
        }.coerceIn(start, end - duration)
    }
}
