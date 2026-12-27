package io.opentv.live.ui

internal object ChannelGeometry {
    // 频道名和节目信息只排在渐变的深色或浅色保护区。
    const val TEXT_END = .52f
    const val SCRIM_ALPHA = .74f

    /** 匹配本地封面的主体位置，比例不变，只在多出的高度内移动。 */
    fun posterTop(channelId: String, viewport: Int, artwork: Float): Float {
        val fraction = when (channelId) {
            "sample_beacon" -> .17f
            "sample_rail" -> .18f
            "sample_balloon", "sample_orbit" -> .29f
            "sample_wind" -> .34f
            else -> .5f
        }
        return (viewport - artwork).coerceAtMost(0f) * fraction
    }

    /** 固定间距与标题高度后，为离线体验的两排短片留下完整空间。 */
    fun thumbHeight(width: Int, viewport: Int, inset: Int, rowExtras: Int, minimum: Int, twoRows: Boolean): Int {
        val natural = width * 9 / 16
        val available = (viewport - inset).coerceAtLeast(0) / 2 - rowExtras
        val wanted = if (twoRows && viewport > inset + 2 * rowExtras) minOf(natural, available) else natural
        return wanted.coerceAtLeast(minimum)
    }
}
