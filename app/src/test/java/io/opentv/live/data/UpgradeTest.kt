package io.opentv.live.data

import java.io.DataOutputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpgradeTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun cacheVersionTwoFrom110KeepsIdHlsAndNumbering() {
        val old = files.newFile()
        DataOutputStream(old.outputStream()).use {
            it.writeInt(2)
            it.writeInt(1)
            listOf("stable", "旧台", "guide", "", "综合", "https://example.org/stream?key=x").forEach(it::writeUTF)
            it.writeBoolean(true)
        }
        val oldChannels = PlaylistFiles.readCache(old, "src")
        val catalog = ChannelCatalog(listOf(Source("src", "小区", "")), mapOf("src" to oldChannels), false, false)
        val channel = catalog.search(null, setOf("stable"), "").single()
        assertEquals("旧台", channel.name)
        assertEquals(1, channel.number)
        assertEquals(1, channel.routeCount)
        assertTrue(channel.isHls)
        assertEquals("stable", channel.id)
    }

    @Test fun multipleLinksArePreservedWithoutBreakingHashFragments() {
        val list = M3uParser.parse("""
            财经,http://a.test/a#https://b.test/b.m3u8#aa#rtsp://c.test/video#http://a.test/a
            动画,http://example.org/file#ordinary
            新闻,https://example.org/r?token=a%23b
        """.trimIndent(), "src").channels
        assertEquals(3, list.size)
        assertEquals("http://a.test/a", list.first().url)
        assertEquals(listOf("https://b.test/b.m3u8#aa", "rtsp://c.test/video"), list.first().backups)
        assertTrue(list.first().routeAt(1).isHls)
        assertFalse(list.first().routeAt(2).isHls)
        assertSame(list.first(), list.first().routeAt(3))
        assertEquals("http://example.org/file#ordinary", list[1].url)
        assertEquals("https://example.org/r?token=a%23b", list.last().url)
    }

    @Test fun maxRoutesAndNoDuplicateRequests() {
        val links = (0..30).joinToString("#") { "https://example.org/live/$it" }
        val channel = M3uParser.parse("测试,$links", "src").channels.single()
        assertEquals(8, channel.routeCount)
        assertEquals(7, channel.backups.toSet().size)
        val plain = M3uParser.parse("测试,https://example.org/live/0", "src").channels.single()
        assertEquals(plain.id, channel.id)
    }

    @Test fun perChannelOptionsAreLimitedAndSurviveCaching() {
        val list = M3uParser.parse("""
            #EXTINF:-1,测试台
            #EXTVLCOPT:http-user-agent=Box 12.0
            #EXTVLCOPT:http-referrer=https://example.org/page?name=a=b
            http://example.org/a#http://example.org/b
            #EXTINF:-1,其他
            #EXTVLCOPT:http-referer=file:///bad
            http://example.org/c
        """.trimIndent(), "src").channels
        assertEquals("Box 12.0", list.first().userAgent)
        assertEquals("https://example.org/page?name=a=b", list.first().referer)
        assertEquals("", list.last().userAgent)
        assertEquals("", list.last().referer)
        val file = PlaylistFiles.stage(File(files.root,"cache"), list)
        assertEquals(list, PlaylistFiles.readCache(file, "src"))
    }

    @Test fun recentListIsBoundedOrderedAndIndependentOfStreamUrls() {
        val all = (1..60).map { Channel("$it", "台$it", "", "", "", "https://example.org/$it", "test") }
        val ids = all.fold(emptyList<String>()) { recent, channel -> ViewingHistory.record(recent, channel.id) }
        assertEquals(30, ids.size)
        val next = ViewingHistory.record(ids, "50")
        assertEquals(30, next.distinct().size)
        assertEquals(listOf("50","60","59"), next.take(3))
        val eligible = all.filter { it.id != "60" }.associateBy { it.id }
        assertEquals(listOf("50","59"), ViewingHistory.visible(next, eligible::get).take(2).map { it.id })
    }

    @Test fun demoOnlyAcceptsExactKnownAssetsAndProvidesAContinuousGuide() {
        val now = System.currentTimeMillis()
        assertEquals(6, DemoCatalog.channels.size)
        for (sample in DemoCatalog.channels) {
            assertTrue(DemoCatalog.isSample(sample))
            assertFalse(DemoCatalog.isSample(sample.copy(url = "asset:///local/private")))
            assertFalse(DemoCatalog.isSample(sample.copy(sourceId = "subscription")))
            val (a,b) = DemoCatalog.nowNext(sample, now)
            assertTrue(now in a.start until a.stop)
            assertEquals(a.stop, b.start)
            assertTrue(a in DemoCatalog.day(sample,0))
            assertTrue(DemoCatalog.day(sample,1).zipWithNext().all { (p,q) -> p.stop == q.start })
        }
    }
}
