// 2026-12-27 TideTV。对没有后缀的直播入口，只观察播放器已经读取的响应，不额外发送探测请求。
package io.opentv.live.player

/** 字节可能分多次到达。只在开头检查 M3U 签名，不在二进制视频分片里搜索。 */
internal class HlsRecognition {
    var matched = false
        private set
    private var finished = false
    private var position = 0
    private var bomPosition = 0
    private var padding = 0

    fun header(contentType: String?, redirectedPath: String?) {
        if (contentType?.substringBefore(';')?.trim()?.lowercase() in TYPES ||
            redirectedPath?.endsWith(".m3u8", ignoreCase = true) == true) {
            matched = true
            finished = true
        }
    }

    fun accept(bytes: ByteArray, offset: Int, count: Int) {
        if (finished || count <= 0) return
        for (i in offset until offset + count) {
            val b = bytes[i].toInt() and 0xff
            if (position == 0) {
                if ((bomPosition == 0 && b == 0xef) || bomPosition in 1..2) {
                    if (b != BOM[bomPosition++]) {
                        finished = true
                        return
                    }
                    continue
                }
                if (b == 9 || b == 10 || b == 13 || b == 32) {
                    if (++padding > 64) {
                        finished = true
                        return
                    }
                    continue
                }
            }
            if (b != SIGNATURE[position].code) {
                finished = true
                return
            }
            if (++position == SIGNATURE.length) {
                matched = true
                finished = true
                return
            }
        }
    }

    companion object {
        private const val SIGNATURE = "#EXTM3U"
        private val BOM = intArrayOf(0xef, 0xbb, 0xbf)
        private val TYPES = setOf("application/vnd.apple.mpegurl", "application/x-mpegurl",
            "audio/mpegurl", "audio/x-mpegurl", "application/mpegurl")
    }
}
