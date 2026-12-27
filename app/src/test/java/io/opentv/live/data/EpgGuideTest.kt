// 2026-12-27 TideTV：脱离 Android 和网络，验证 XMLTV 解析、索引与磁盘格式。
package io.opentv.live.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.util.TimeZone
import java.util.concurrent.CancellationException
import java.util.zip.GZIPOutputStream

class EpgGuideTest {
    private val now = 1_767_225_600_000L // 2026-01-01 00:00:00 UTC
    private val channel = Channel("1", "CCTV-1 综合（超高清）", "", "", "", "", "")
    private val fixture = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv>
          <channel id="one">
            <display-name>一套</display-name>
            <display-name>CCTV-1</display-name>
          </channel>
          <programme start="20260101090000 +0800" stop="20260101093000 +0800" channel="one">
            <title>第二档</title>
          </programme>
          <programme start="202601010800 +08:00" channel="one">
            <title>早间<![CDATA[节目]]> &amp; 资讯</title>
            <desc>甲<![CDATA[乙]]></desc>
          </programme>
          <programme start="20260101000000Z" channel="one"><title>重复项</title></programme>
          <programme start="20260101020000Z" channel="one"><title>第三档</title></programme>
          <programme start="20260201020000Z" channel="one"><title>一个月以后</title></programme>
        </tv>
    """.trimIndent()

    @Test fun parsesLocalTimeUtcAndSignedOffsetsStrictly() {
        val clock = XmltvClock(TimeZone.getTimeZone("GMT+08:00"))
        for (raw in listOf(
            "202601010800", "20260101080000 +0800", "202601010800+08:00",
            "20251231183000 -0530", "20260101000000 UTC", "202601010000Z"
        )) assertEquals(raw, now, clock.parse(raw))
        for (raw in listOf("202602290800", "20260101000000 +0060", "202601010800 +25:00", "202601010800 xxx")) {
            assertNull(raw, clock.parse(raw))
        }
    }

    @Test fun readsGzipWhenHeaderIsSplitAndPreservesAllNames() {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(fixture.toByteArray()) }
        val source = object : ByteArrayInputStream(bytes.toByteArray()) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 1))
        }
        val guide = XmltvReader.read(source, now)
        val schedule = guide.programsFor(channel)
        assertEquals(3, schedule.size)
        assertEquals("早间节目 & 资讯", schedule.first().title)
        assertEquals("甲乙", schedule.first().desc)
        assertEquals(now + 3600_000L, schedule.first().stop)
        assertEquals(schedule, guide.programsFor(channel.copy(name = "一套高清")))
        assertEquals(schedule, guide.programsFor(channel.copy(name = "", tvgId = "one")))
        assertEquals(schedule, guide.programsFor(channel.copy(name = "", tvgId = "CCTV-1")))
        assertEquals(schedule, guide.programsFor(channel.copy(name = "CCTV 1 HD")))
    }

    @Test fun currentAndNextRespectGapsAndExactBoundaries() {
        val guide = XmltvReader.read(fixture.byteInputStream(), now)
        val list = guide.programsFor(channel)
        assertEquals(null to list[0], guide.nowNext(channel, now - 1))
        assertEquals(list[0] to list[1], guide.nowNext(channel, now))
        assertEquals(list[1] to list[2], guide.nowNext(channel, list[0].stop))
        assertEquals(null to list[2], guide.nowNext(channel, list[1].stop))
        assertEquals(null to null, guide.nowNext(channel, list.last().stop))
    }

    @Test fun overlapEndsAtTheNextProgrammeAndInvalidDatesAreSkipped() {
        val xml = """
          <tv>
            <programme channel="one" start="202601010000Z" stop="202601010200Z"><title>A</title></programme>
            <programme channel="one" start="202601010099Z"><title>坏时间</title></programme>
            <programme channel="one" start="202601010030Z"><title>B</title></programme>
          </tv>
        """
        val items = XmltvReader.read(xml.byteInputStream(), now).channels.getValue("one")
        assertEquals(2, items.size)
        assertEquals(items.last().start, items.first().stop)
        assertEquals(now + 3600_000L, items.last().stop)
    }

    @Test fun boundsInflatedBytesAndHonoursCancellation() {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { gzip ->
            gzip.write("<tv>".toByteArray())
            val chunk = ByteArray(8192) { 32 }
            repeat(2048) { gzip.write(chunk) }
            gzip.write("</tv>".toByteArray())
        }
        assertThrows(IOException::class.java) {
            XmltvReader.read(bytes.toByteArray().inputStream(), now)
        }
        assertThrows(CancellationException::class.java) {
            XmltvReader.read(fixture.byteInputStream(), now) { throw CancellationException() }
        }
    }

    @Test fun exactIdsWinAndAmbiguousNamesAreIgnored() {
        val xml = """
          <tv>
            <channel id="a"><display-name>城市高清</display-name></channel>
            <channel id="b"><display-name>城市标清</display-name></channel>
            <programme channel="a" start="202601010000Z"><title>甲</title></programme>
            <programme channel="b" start="202601010000Z"><title>乙</title></programme>
          </tv>
        """
        val guide = XmltvReader.read(xml.byteInputStream(), now)
        assertTrue(guide.programsFor(channel.copy(name = "城市")).isEmpty())
        assertEquals("乙", guide.programsFor(channel.copy(name = "城市标清")).single().title)
        assertEquals("甲", guide.programsFor(channel.copy(name = "城市标清", tvgId = "a")).single().title)
    }

    @Test fun streamsCacheWithSourceIsolationAndIntegrityChecks() {
        val guide = XmltvReader.read(fixture.byteInputStream(), now)
        val bytes = ByteArrayOutputStream().apply { EpgCache("source", now, guide).writeTo(this) }.toByteArray()
        val saved = EpgCache.readFrom(bytes.inputStream(), "source")!!
        assertEquals(now, saved.updatedAt)
        assertEquals(guide.programsFor(channel), saved.guide.programsFor(channel))
        assertNull(EpgCache.readFrom(bytes.inputStream(), "different"))
        assertThrows(EOFException::class.java) {
            EpgCache.readFrom(bytes.copyOf(bytes.size - 5).inputStream(), "source")
        }
        bytes[bytes.lastIndex] = bytes.last().inc()
        assertThrows(IllegalArgumentException::class.java) {
            EpgCache.readFrom(bytes.inputStream(), "source")
        }
    }
}
