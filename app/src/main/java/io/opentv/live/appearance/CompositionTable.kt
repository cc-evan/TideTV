package io.opentv.live.appearance

import java.io.File
import java.io.RandomAccessFile

/**
 * Normalize the *output* of Media3 1.4.1, never a supplied file. With re-ordered
 * AVC, this version writes signed ctts offsets with its version in the flags byte.
 * Older TV extractors only handle version 0. Use non-negative offsets, preserving
 * relative presentation times. There is a single track and no audio clock to sync.
 */
internal object CompositionTable {
    private val track = listOf("moov", "trak", "mdia", "minf", "stbl", "ctts").map { tag ->
        tag.fold(0) { value, c -> (value shl 8) or c.code }
    }

    fun normalize(file: File) {
        RandomAccessFile(file, "rw").use { stream ->
            val (offset, length) = stream.findTable(0, file.length(), 0) ?: return
            require(length >= 8)
            stream.seek(offset)
            if (stream.readInt() != 1) return
            val count = stream.readInt()
            require(count in 1..900 && 8L + 8L * count <= length)
            val offsets = IntArray(count) {
                require(stream.readInt() in 1..900)
                stream.readInt().also { require(it in -3_000_000..3_000_000) }
            }
            val min = minOf(0, offsets.minOrNull() ?: 0)
            stream.seek(offset)
            stream.writeInt(0)
            offsets.forEachIndexed { i, value ->
                stream.seek(offset + 12L + 8L * i)
                stream.writeInt(value - min)
            }
        }
    }

    private fun RandomAccessFile.findTable(start: Long, end: Long, level: Int): Pair<Long, Long>? {
        var at = start
        while (at + 8 <= end) {
            seek(at)
            val size = readInt().toLong() and 0xffffffffL
            val type = readInt()
            val bytes = if (size == 1L) readLong() else size
            val head = if (size == 1L) 16L else 8L
            require(bytes in head..(end - at))
            if (type == track[level]) return if (level == track.lastIndex) at + head to bytes - head
                else findTable(at + head, at + bytes, level + 1)
            at += bytes
        }
        return null
    }
}
