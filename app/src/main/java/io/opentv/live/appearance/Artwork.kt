// 2026-12-27 TideTV. Persistent media keys never contain a phone path or source address.
package io.opentv.live.appearance

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.max

internal enum class PictureType(val title: String, val animated: Boolean = false) {
    JPEG("JPG"), PNG("PNG"), WEBP("WebP"), HEIC("HEIC"), AVIF("AVIF"), GIF("GIF"), MOTION_GIF("GIF 动图", true),
    MOTION_WEBP("WebP 动图", true), MP4("视频", true)
}

internal data class Picture(val key: String, val type: PictureType, val width: Int, val height: Int, val size: Long) {
    fun encode() = listOf(key, type.name, width, height, size).joinToString(":")
    companion object {
        private val valid = Regex("a[0-9a-f]{32}")
        fun parse(text: String): Picture? = runCatching {
            val p = text.split(':')
            require(p.size == 5 && valid.matches(p[0]))
            Picture(p[0], PictureType.valueOf(p[1]), p[2].toInt(), p[3].toInt(), p[4].toLong()).also {
                require(it.width > 0 && it.height > 0 && it.size > 0)
            }
        }.getOrNull()
    }
}

internal data class Scene(val key: String, val name: String, val picture: Picture? = null) {
    val personal get() = picture != null
    val animated get() = key == NORTH || picture?.type?.animated == true
    companion object {
        const val AUTO = "auto"
        const val COAST = "coast"
        const val ALPINE = "alpine"
        const val DUNES = "dunes"
        const val NORTH = "north"
        const val SOLID = "solid"
        val stock = listOf(Scene(COAST, "海岸暮色"), Scene(ALPINE, "雪峰晨光"),
            Scene(DUNES, "流金沙丘"), Scene(NORTH, "极光之夜"))
    }
}

internal object ArtPolicy {
    const val MAX_BYTES = 12 * 1024 * 1024
    const val MAX_UPLOAD = 24 * 1024 * 1024
    const val CLIP_US = 30_000_000L
    const val MAX_TOTAL = 72L * 1024 * 1024
    const val MAX_COUNT = 12
    const val BATCH_LIMIT = 6

    /** Explicit lengths let the receiver stream each original without parsing filenames. */
    fun uploadSizes(value: String?, total: Int): List<Int> {
        require(total in 12..MAX_UPLOAD)
        if (value == null) return listOf(total)
        require(value.length in 1..(9 * BATCH_LIMIT))
        val sizes = value.split(',')
        require(sizes.size in 1..BATCH_LIMIT)
        return sizes.map {
            require(it.length in 1..8 && it.all { c -> c in '0'..'9' })
            it.toInt().also { size -> require(size in 12..MAX_UPLOAD) }
        }.also { require(it.sum() == total) }
    }
    const val MAX_FRAMES = 360
    const val MAX_PIXELS = 40_000_000L
    fun label(input: String): String {
        val clean = input.filterNot { it.isISOControl() || it == '\u2028' || it == '\u2029' }.trim()
        val count = clean.codePointCount(0, clean.length)
        return if (count > 18) clean.substring(0, clean.offsetByCodePoints(0, 18)) else clean
    }

    fun checkSize(width: Int, height: Int) {
        require(width in 1..16384 && height in 1..16384 && width.toLong() * height <= MAX_PIXELS) {
            "图片像素过大或格式无效。请使用 4000 万像素以内的图片。"
        }
    }

    fun checkClip(width: Int, height: Int, duration: Long, fps: Int) {
        require(width in 1..1920 && height in 1..1920 && width.toLong() * height <= 1920L * 1080 &&
            duration in 1L..CLIP_US && fps in 0..30) {
            "请使用 30 秒以内、最高 1080p 和 30 帧/秒的 H.264 MP4。"
        }
    }

    fun checkFrame(count: Int, durationUs: Long) {
        require(durationUs in 1..CLIP_US && count in 1..900 && (count - 1L) * 1_000_000 < durationUs * 30) {
            "请使用不超过 30 帧/秒的普通 MP4。"
        }
    }

    fun checkAnimation(width: Int, height: Int, frames: Int) {
        checkSize(width, height)
        require(max(width, height) <= 2048 && width.toLong() * height <= 2_073_600L &&
                frames in 1..MAX_FRAMES && width.toLong() * height * frames <= 200_000_000L) {
            "这张动图过大或帧数过多，请改用较短的 720p 动图。"
        }
    }

    fun allowMotion(type: PictureType, w: Int, h: Int, api: Int, limited: Boolean, reduced: Boolean): Boolean {
        if (!type.animated || reduced || w <= 0 || h <= 0) return false
        if (type == PictureType.MP4) return !limited && w.toLong()*h <= 1920L * 1080
        if (type == PictureType.MOTION_WEBP && api < 28) return false
        val maxArea = if (limited) 640L * 480 else if (api < 28) 1280L * 720 else 1920L * 1080
        return w.toLong() * h <= maxArea
    }

    fun sample(width: Int, height: Int, edge: Int): Int {
        require(edge > 0)
        var step = 1
        while (max(width, height) / step > edge * 1.5) step *= 2
        return step
    }

    data class Frame(val zoom: Float, val left: Float, val top: Float)

    fun frame(width: Int, height: Int, iw: Int, ih: Int, fit: Int, banner: Boolean, feature: Boolean = false): Frame {
        require(width > 0 && height > 0 && iw > 0 && ih > 0)
        val full = fit == 1
        val boxW = width * when {
            !banner -> 1f
            feature -> if (full) .6f else .92f
            else -> if (full) .46f else .72f
        }
        val boxH = height * when {
            !banner -> 1f
            feature -> if (full) .62f else .78f
            else -> if (full) .405f else .49f
        }
        val sx = boxW / iw
        val sy = boxH / ih
        val scale = if (full) minOf(sx,sy) else maxOf(sx,sy)
        val x = boxW - iw * scale
        val y = boxH - ih * scale
        val bias = when (fit) { 2 -> 0f; 3 -> 1f; else -> .5f }
        val yy = if (banner && fit == 0) .24f else bias
        return Frame(scale, width - boxW + x * bias, y * yy)
    }

    const val CAROUSEL = -1
    fun supportsCarousel(width: Int, height: Int, limited: Boolean, compact: Boolean) =
        !limited && !compact && width >= 790 && height >= 435

    /** Keep one complete row above the TV safe area, with a peek of the next poster. */
    fun featureCard(width: Int, height: Int) =
        minOf(((width - 128) / 4.28f).toInt(), (height * .40f).toInt()).coerceAtLeast(142)

    fun columns(screenWidth: Int, demo: Boolean, preference: Int, list: Boolean): Int {
        if (list) return 1
        val ceiling = when {
            screenWidth < 720 -> 2
            screenWidth < 900 -> 3
            screenWidth < 940 -> 4
            else -> 5
        }
        val desired = if (preference in 3..5) preference else if (demo) 3 else 4
        return minOf(ceiling, desired)
    }

    fun nextIndex(index: Int, step: Int, size: Int): Int =
        if (size < 2) 0 else ((index + step) % size + size) % size
}

/** Reads bounded container metadata only. Decode is always delegated to the platform. */
internal object ArtHeader {
    fun inspect(stream: InputStream, bytes: Long): PictureType {
        require(bytes in 12..ArtPolicy.MAX_UPLOAD.toLong())
        val input = DataInputStream(stream.buffered())
        val prefix = ByteArray(12)
        input.readFully(prefix)
        fun tag(start: Int, size: Int) = String(prefix, start, size, Charsets.ISO_8859_1)
        if (tag(4,4) == "ftyp" && tag(8,4) in setOf("isom","mp41","mp42","avc1","iso2","iso4","iso5","iso6","M4V ")) {
            return PictureType.MP4
        }
        require(bytes <= ArtPolicy.MAX_BYTES) { "单张图片不能超过 12 MB。" }
        return when {
            tag(4,4) == "ftyp" && tag(8,4) == "avif" -> PictureType.AVIF
            tag(4,4) == "ftyp" && tag(8,4) in setOf("heic","heix","mif1") -> PictureType.HEIC
            prefix[0] == (-1).toByte() && prefix[1] == (-40).toByte() && prefix[2] == (-1).toByte() -> PictureType.JPEG
            tag(0, 8) == "\u0089PNG\r\n\u001a\n" -> {
                require(input.readInt() == 0x49484452 && tag(8, 4) == "\u0000\u0000\u0000\r")
                input.advance(17)
                while (true) {
                    val length = input.readInt()
                    require(length in 0..ArtPolicy.MAX_BYTES)
                    val chunk = input.readInt()
                    require(chunk != 0x6163544c) { "暂不支持 APNG，请先转成 GIF 或动态 WebP。" }
                    if (chunk == 0x49444154) break
                    input.advance(length + 4)
                }
                PictureType.PNG
            }
            tag(0, 6) in setOf("GIF87a", "GIF89a") -> {
                val width = (prefix[6].toInt() and 255) + ((prefix[7].toInt() and 255) shl 8)
                val height = (prefix[8].toInt() and 255) + ((prefix[9].toInt() and 255) shl 8)
                ArtPolicy.checkSize(width, height)
                input.advance(1)
                input.colors(prefix[10].toInt())
                var frames = 0
                while (true) {
                    when (input.readUnsignedByte()) {
                        0x3b -> break
                        0x21 -> { input.advance(1); input.blocks() }
                        0x2c -> {
                            val left = input.le16()
                            val top = input.le16()
                            val w = input.le16()
                            val h = input.le16()
                            require(w > 0 && h > 0 && left + w <= width && top + h <= height)
                            input.colors(input.readUnsignedByte())
                            input.advance(1)
                            input.blocks()
                            frames++
                            if (frames > 1) ArtPolicy.checkAnimation(width, height, frames)
                        }
                        else -> throw IllegalArgumentException("GIF 文件不完整。")
                    }
                }
                require(frames > 0)
                if (frames == 1) PictureType.GIF else PictureType.MOTION_GIF
            }
            tag(0, 4) == "RIFF" && tag(8, 4) == "WEBP" -> {
                val declared = (0..3).sumOf { (prefix[4 + it].toLong() and 255L) shl (8 * it) }
                require(declared + 8 == bytes)
                var remaining = bytes - 12
                var frames = 0
                var w = 0
                var h = 0
                var motion = false
                while (remaining >= 8) {
                    val chunk = input.readInt()
                    val n = Integer.reverseBytes(input.readInt())
                    require(n >= 0 && n + 8L <= remaining)
                    val padded = n + (n and 1)
                    when (chunk) {
                        0x56503858 -> { // VP8X
                            require(n == 10)
                            motion = input.readUnsignedByte() and 2 != 0
                            input.advance(3)
                            w = input.le24() + 1
                            h = input.le24() + 1
                            ArtPolicy.checkSize(w, h)
                        }
                        0x414e4d46 -> { // ANMF
                            require(motion && n >= 16)
                            ArtPolicy.checkAnimation(w, h, ++frames)
                            input.advance(padded)
                        }
                        else -> input.advance(padded)
                    }
                    remaining -= padded + 8L
                }
                require(remaining == 0L && (!motion || frames > 0))
                if (motion) PictureType.MOTION_WEBP else PictureType.WEBP
            }
            else -> throw IllegalArgumentException("请选择 JPG、PNG、WebP、GIF 或 H.264 MP4。")
        }
    }

    private fun DataInputStream.le16() = readUnsignedByte() or (readUnsignedByte() shl 8)
    private fun DataInputStream.le24() = le16() or (readUnsignedByte() shl 16)
    private fun DataInputStream.colors(flag: Int) {
        if ((flag and 128) != 0) advance(3 * (2 shl (flag and 7)))
    }
    private fun DataInputStream.blocks() {
        while (true) {
            val part = readUnsignedByte()
            if (part == 0) return
            advance(part)
        }
    }
    private fun DataInputStream.advance(count: Int) {
        require(count in 0..ArtPolicy.MAX_BYTES)
        var left = count
        while (left > 0) {
            val n = skipBytes(left)
            if (n == 0) { readUnsignedByte(); left-- } else left -= n
        }
    }
}
