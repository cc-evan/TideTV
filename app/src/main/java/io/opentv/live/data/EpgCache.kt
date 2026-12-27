// 2026-12-27 TideTV：按频道流式读写，校验地址、时间顺序与完整性。
package io.opentv.live.data

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.CheckedOutputStream

internal class EpgCache(val source: String, val updatedAt: Long, val guide: EpgGuide) {
    // AtomicFile 由调用方负责关闭；这里不创建包含整份节目的字符串或 JSON 对象树。
    fun writeTo(stream: OutputStream) {
        val crc = CRC32()
        val out = DataOutputStream(CheckedOutputStream(stream.buffered(), crc))
        out.writeInt(VERSION)
        out.writeUTF(source)
        out.writeLong(updatedAt)
        out.writeInt(guide.channels.size)
        guide.channels.forEach { (key, items) ->
            out.writeUTF(key)
            out.writeInt(items.size)
            for (item in items) {
                out.writeUTF(item.title)
                out.writeUTF(item.desc)
                out.writeLong(item.start)
                out.writeLong(item.stop)
            }
        }
        out.writeInt(guide.aliases.size)
        guide.aliases.forEach { (name, key) ->
            out.writeUTF(name)
            out.writeUTF(key)
        }
        out.writeLong(crc.value)
        out.flush()
    }

    companion object {
        private const val VERSION = 1

        /** 切换节目源时不读取或展示其他地址的节目。 */
        fun readFrom(stream: InputStream, expectedSource: String): EpgCache? {
            val crc = CRC32()
            val input = DataInputStream(CheckedInputStream(stream.buffered(), crc))
            require(input.readInt() == VERSION)
            if (input.readUTF() != expectedSource) return null
            val updatedAt = input.readLong()
            val channels = HashMap<String, List<Program>>()
            var count = 0
            repeat(input.readInt().also { require(it in 1..XmltvReader.MAX_CHANNELS) }) {
                val id = input.readUTF()
                val size = input.readInt()
                require(size in 1..(XmltvReader.MAX_PROGRAMS - count))
                count += size
                val programs = ArrayList<Program>(size)
                repeat(size) {
                    val item = Program(id, input.readUTF(), input.readUTF(), input.readLong(), input.readLong())
                    require(item.start < item.stop && (programs.lastOrNull()?.stop ?: 0L) <= item.start)
                    programs.add(item)
                }
                channels[id] = programs
            }
            val aliases = HashMap<String, String>()
            repeat(input.readInt().also { require(it in 0..180_000) }) {
                val name = input.readUTF()
                val id = input.readUTF()
                require(id in channels)
                aliases[name] = id
            }
            val expected = crc.value
            require(input.readLong() == expected && input.read() == -1)
            return EpgCache(expectedSource, updatedAt, EpgGuide(channels, aliases))
        }
    }
}
