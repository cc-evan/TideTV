// TideTV 2026-12-27：限制解压后的列表大小，独立保存每个源的未过滤快照。
package io.opentv.live.data

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.util.zip.GZIPInputStream

internal class PlaylistException(message: String) : IOException(message)

internal object PlaylistFiles {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val FORMAT_VERSION = 3

    fun readText(input: InputStream, checkActive: () -> Unit = {}): String {
        val buffer = input.buffered()
        buffer.mark(2)
        val gzip = buffer.read() == 0x1f && buffer.read() == 0x8b
        buffer.reset()
        val out = ByteArrayOutputStream()
        val data = ByteArray(16384)
        (if (gzip) GZIPInputStream(buffer) else buffer).use { decoded ->
            while (true) {
                checkActive()
                val count = decoded.read(data)
                if (count == -1) break
                if (out.size() + count > MAX_BYTES) throw PlaylistException("解压后的播放列表超过 8 MB")
                out.write(data, 0, count)
            }
        }
        val utf8 = out.toString("UTF-8")
        return if ('\uFFFD' in utf8) out.toString("GB18030") else utf8
    }

    /** 先完整写入同目录临时文件，最终提交时仅需一次 rename，不截断原文件。 */
    fun stage(target: File, channels: List<Channel>): File {
        require(channels.isNotEmpty())
        val temp = File.createTempFile("playlist-", ".tmp", target.parentFile)
        try {
            temp.outputStream().use { stream ->
                val out = DataOutputStream(stream.buffered())
                out.writeInt(FORMAT_VERSION)
                out.writeInt(channels.size)
                for (c in channels) {
                    out.writeUTF(c.id)
                    out.writeUTF(c.name)
                    out.writeUTF(c.tvgId)
                    out.writeUTF(c.logo)
                    out.writeUTF(c.group)
                    out.writeUTF(c.url)
                    out.writeBoolean(c.isHls)
                    out.writeUTF(c.userAgent)
                    out.writeUTF(c.referer)
                    require(c.backups.size <= Channel.MAX_BACKUPS)
                    out.writeByte(c.backups.size)
                    c.backups.forEach { out.writeUTF(it) }
                }
                out.flush()
                stream.fd.sync()
            }
            return temp
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    fun readCache(file: File, sourceId: String): List<Channel> =
        DataInputStream(file.inputStream().buffered()).use { input ->
            val version = input.readInt()
            check(version in 1..FORMAT_VERSION)
            val count = input.readInt()
            check(count in 1..M3uParser.MAX_CHANNELS)
            List(count) {
                val channel = Channel(
                    id = input.readUTF(), name = input.readUTF(), tvgId = input.readUTF(),
                    logo = input.readUTF(), group = input.readUTF(), url = input.readUTF(),
                    sourceId = sourceId
                )
                val isHls = if (version == 1) channel.isHls else input.readBoolean()
                if (version < 3) {
                    if (isHls == channel.isHls) channel else channel.copy(isHls = isHls)
                } else {
                    val ua = input.readUTF()
                    val ref = input.readUTF()
                    val routes = input.readUnsignedByte()
                    check(routes <= Channel.MAX_BACKUPS)
                    val backups = if (routes == 0) emptyList() else List(routes) { input.readUTF() }
                    channel.copy(isHls = isHls, userAgent = ua, referer = ref, backups = backups)
                }
            }
        }
}
