// TideTV 2026-12-27。首页与播放器共用台号解析，允许补零。
package io.opentv.live.ui

internal object ChannelNumber {
    fun maxDigits(count: Int): Int = maxOf(3, count.toString().length)

    fun target(input: String, count: Int): Int? =
        input.toIntOrNull()?.takeIf { input.all { digit -> digit in '0'..'9' } && it in 1..count }

    /** 只有仍可能补成更长台号的前缀才需要等待，含 0、00 等补零输入。 */
    fun waitMs(input: String, count: Int): Long {
        if (input.length >= maxDigits(count)) return 0L
        val value = input.toIntOrNull() ?: return 0L
        return when {
            value > count -> 380L
            value == 0 || value <= count / 10 -> 1_500L
            else -> 0L
        }
    }
}
