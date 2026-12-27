// 2026-12-27 TideTV：流式解析 XMLTV，限制解压后的大小，复用日期解析器。
package io.opentv.live.data

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

/** 每次读取使用独立解析器。显式偏移量不依赖电视时区；未标时区保留原版的本地时间语义。 */
internal class XmltvClock(defaultZone: TimeZone = TimeZone.getDefault()) {
    private val local = GregorianCalendar(defaultZone, Locale.US).apply { isLenient = false }
    private val utc = GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.US).apply { isLenient = false }

    fun parse(raw: String?): Long? {
        if (raw == null || raw.length !in 12..48) return null
        val match = pattern.matchEntire(raw.trim()) ?: return null
        val digits = match.groupValues[1]
        fun pair(i: Int) = (digits[i] - '0') * 10 + (digits[i + 1] - '0')
        val cal = if (match.groupValues[2].isEmpty()) local else utc
        val sign = match.groupValues[3]
        var offset = 0
        if (sign.isNotEmpty()) {
            val h = match.groupValues[4].toInt()
            val m = match.groupValues[5].toInt()
            if (h > 23 || m > 59) return null
            offset = (h * 60 + m) * if (sign == "-") -1 else 1
        }
        cal.clear()
        cal.set(pair(0) * 100 + pair(2), pair(4) - 1, pair(6), pair(8), pair(10), if (digits.length == 14) pair(12) else 0)
        return try {
            cal.timeInMillis - offset * 60_000L
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        private val pattern = Regex("""([0-9]{12}(?:[0-9]{2})?)\s*(([+-])([0-9]{2}):?([0-9]{2})|UTC|GMT|Z)?""", RegexOption.IGNORE_CASE)
    }
}

internal object XmltvReader {
    private const val MAX_BYTES = 16 * 1024 * 1024
    const val MAX_CHANNELS = 12_000
    const val MAX_PROGRAMS = 160_000
    private const val MAX_NAMES = 48_000

    fun read(stream: InputStream, now: Long, checkActive: () -> Unit = {}): EpgGuide {
        val buffered = stream.buffered()
        buffered.mark(2)
        val gzip = buffered.read() == 0x1f && buffered.read() == 0x8b
        buffered.reset()
        val payload = if (gzip) GZIPInputStream(buffered) else buffered
        val handler = Handler(now)
        // 不依赖地址后缀或压缩前的 Content-Length。
        LimitedInput(payload, checkActive).use { input ->
            val parser = SAXParserFactory.newInstance().newSAXParser()
            parser.parse(input, handler)
        }
        checkActive()
        return EpgGuide.index(handler.channels, handler.names)
    }

    private class LimitedInput(input: InputStream, private val checkActive: () -> Unit) :
        FilterInputStream(input) {
        private var total = 0L
        private fun count(n: Int) {
            checkActive()
            if (n > 0) total += n
            if (total > MAX_BYTES) throw IOException("节目单解压后超过 16 MB")
        }

        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { count(it) }
        override fun skip(n: Long) = super.skip(n.coerceAtMost(MAX_BYTES.toLong())).also { count(it.toInt()) }
    }

    private class Handler(now: Long) : DefaultHandler() {
        val channels = HashMap<String, MutableList<Program>>()
        val names = HashMap<String, MutableList<String>>()
        private val clock = XmltvClock()
        private val horizonStart = now - 12 * 3600_000L
        private val horizonEnd = now + 7 * 24 * 3600_000L
        private var channel = ""
        private var programme = ""
        private var title = ""
        private var desc = ""
        private var start = 0L
        private var stop = 0L
        private var depth = 0
        private var fieldLimit = 0
        private val text = StringBuilder()
        private var totalNames = 0
        private var totalPrograms = 0

        // 接受 XMLTV 常见的 DOCTYPE 声明，但不跟进外部 DTD 或实体地址。
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
            if (++depth > 32) throw IOException("节目单嵌套过深")
            if (depth == 2) {
                when (qName) {
                    "channel" -> channel = id(attrs.getValue("id"))
                    "programme" -> {
                        programme = id(attrs.getValue("channel"))
                        title = ""
                        desc = ""
                        start = clock.parse(attrs.getValue("start")) ?: 0L
                        stop = clock.parse(attrs.getValue("stop")) ?: 0L
                        val latestStop = if (stop > start) stop else start + 6 * 3600_000L
                        if (start <= 0 || start >= horizonEnd || latestStop <= horizonStart) programme = ""
                    }
                }
            } else if (depth == 3) {
                text.setLength(0)
                fieldLimit = when {
                    qName == "display-name" && channel.isNotEmpty() -> 256
                    qName == "title" && programme.isNotEmpty() && title.isEmpty() -> 512
                    qName == "desc" && programme.isNotEmpty() && desc.isEmpty() -> 1024
                    else -> 0
                }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            val remaining = fieldLimit - text.length
            if (remaining > 0) text.append(ch, start, minOf(remaining, length))
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            if (depth == 3 && fieldLimit > 0) {
                val value = text.toString().trim()
                fieldLimit = 0
                when (qName) {
                    "display-name" -> if (value.isNotEmpty() && totalNames++ < MAX_NAMES) {
                        names.getOrPut(channel) { ArrayList() }.add(value)
                    }
                    "title" -> title = value
                    "desc" -> desc = value
                }
            } else if (depth == 2) {
                if (qName == "programme" && programme.isNotEmpty() && title.isNotEmpty()) {
                    val list = channels.getOrPut(programme) { ArrayList() }
                    if (channels.size > MAX_CHANNELS || ++totalPrograms > MAX_PROGRAMS) {
                        throw IOException("节目条目过多")
                    }
                    val key = list.firstOrNull()?.channelKey ?: programme
                    list.add(Program(key, title, desc, start, stop))
                }
                programme = ""
                channel = ""
            }
            depth--
        }

        private fun id(raw: String?) = raw?.trim()?.takeIf { it.length <= 512 }.orEmpty()
    }
}
