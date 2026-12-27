// TideTV 2026-12-27：订阅兼容性、稳定标识和筛选索引回归测试。
package io.opentv.live.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelCatalogTest {
    private val source = Source("main", "测试", "https://example.org/list/main.m3u")

    @Test fun mixedQuotesRelativeLinksAndMetadata() {
        val result = M3uParser.parse("\uFEFF" + """
            #EXTM3U X-Tvg-Url="../epg.xml.gz,backup.xml"
            #EXTINF:-1 group-title='电影,剧集' tvg-name="默认名称" tvg-id=ch1 tvg-logo="/img/icon.png",剧场,特别篇
            #EXTVLCOPT:http-user-agent=Test
            ../tv/live.m3u8?sign=a=b
            #EXTINF:-1 tvg-name="新闻",
            #EXTGRP:资讯
            rtsp://example.org/live
        """.trimIndent(), source.id, source.url)
        assertEquals("https://example.org/epg.xml.gz", result.epgUrl)
        assertEquals(2, result.channels.size)
        val first = result.channels.first()
        assertEquals("剧场,特别篇", first.name)
        assertEquals("电影,剧集", first.group)
        assertEquals("ch1", first.tvgId)
        assertEquals("https://example.org/img/icon.png", first.logo)
        assertEquals("https://example.org/tv/live.m3u8?sign=a=b", first.url)
        assertEquals("新闻", result.channels.last().name)
        assertEquals("资讯", result.channels.last().group)
    }

    @Test fun playlistGuideMayOnlyResolveToHttpOrHttps() {
        for (address in listOf("file:///data/private", "content://provider/file", "ftp://server/epg", "http://")) {
            val text = "#EXTM3U url-tvg=\"$address\"\n测试,http://example.org/news"
            assertNull(M3uParser.parse(text, source.id, source.url).epgUrl)
            assertNull(M3uParser.parse(text, source.id).epgUrl)
        }
        val local = "#EXTM3U url-tvg=\"http://example.org/guide.xml\""
        assertEquals("http://example.org/guide.xml", M3uParser.parse(local, source.id).epgUrl)
    }

    @Test fun txtGenreDedupAndMultipleRoutes() {
        val result = M3uParser.parse("""
            财经,#genre#
            市场，https://example.org/live#https://example.org/backup
            市场,https://example.org/live
            市场,https://example.org/alternate
            动画,#GENRE#
            星空 UHD,http://example.org/uhd
            无效,hello
        """.trimIndent(), source.id).channels
        assertEquals(listOf("财经", "财经", M3uParser.GROUP_4K), result.map { it.group })
        assertEquals(3, result.map { it.id }.toSet().size)
        assertEquals("https://example.org/live", result.first().url)
    }

    @Test fun idsSurviveTokenRotationRenamesAndReordering() {
        val before = M3uParser.parse("""
            #EXTINF:-1 tvg-id="stable",旧名称
            https://example.org/1?token=old
            未改名,https://example.org/2?token=old
            https://example.org/3
            https://example.org/3
        """.trimIndent(), source.id).channels
        val after = M3uParser.parse("""
            https://example.org/3
            未改名,https://example.org/new-stream
            #EXTINF:-1 tvg-id="stable",新名称
            https://example.org/1?token=new
        """.trimIndent(), source.id).channels
        assertEquals(3, before.size)
        assertEquals(before.map { it.id }, after.reversed().map { it.id })
        assertNotEquals(after.first().id, M3uParser.parse("https://example.org/3", "other").channels.single().id)
    }

    @Test fun directHlsIsOneChannelAndDoesNotCacheCdnRedirectTarget() {
        val hls = listOf(
            "#EXT-X-STREAM-INF:BANDWIDTH=800000\nvideo/low.m3u8",
            "#EXT-X-TARGETDURATION:10\n#EXTINF:10,\nhttps://example.org/1.ts"
        )
        for (content in hls) {
            val list = M3uParser.parse("#EXTM3U\n$content", "main",
                "https://cdn.example.org/new.m3u8", "直播间", source.url).channels
            assertEquals(source.url, list.single().url)
            assertEquals("直播间", list.single().name)
            assertTrue(list.single().isHls)
        }
    }

    @Test fun disabledOrDeletedSourcesDisappearAndFilteringIsReversible() {
        val other = source.copy(id = "other")
        val raw = mapOf(
            source.id to M3uParser.parse("""
                高清 4K,http://a/1
                动画,#genre#
                星空 SD,http://a/2
                星空 AVS2,http://a/3
                星球 ABC,http://a/4
            """.trimIndent(), source.id).channels,
            other.id to M3uParser.parse("另一个,http://b/1", other.id).channels
        )
        val enabled = listOf(source, other.copy(enabled = false))
        val filtered = ChannelCatalog(enabled, raw, filterSd = true, filterAvs = true)
        assertEquals(listOf("动画", M3uParser.GROUP_4K), filtered.groups)
        assertEquals(1, filtered.groupSize("动画"))
        assertEquals(listOf(1, 2), filtered.channels.map { it.number })
        val last = filtered.channels.last()
        assertEquals(last, filtered.byId(last.id))
        assertEquals(last, filtered.search("动画", setOf(last.id), "abc").single())
        assertEquals(last, filtered.search(null, null, "002").single())
        assertTrue(filtered.search(null, emptySet(), "动画").isEmpty())
        assertTrue(filtered.hasUnfilteredChannels)
        assertFalse(ChannelCatalog(emptyList(), raw, false, false).hasUnfilteredChannels)
        assertEquals(4, ChannelCatalog(enabled, raw, false, false).channels.size)
        assertEquals(5, ChannelCatalog(listOf(source, other), raw, false, false).channels.size)
    }

    @Test fun largeListItemNumbersAndIndexesRemainConsistent() {
        val text = buildString {
            for (i in 1..10000) {
                if (i % 100 == 1) appendLine("类别$i,#genre#")
                appendLine("频道$i,http://example.org/$i")
            }
        }
        val raw = M3uParser.parse(text, source.id).channels
        val catalog = ChannelCatalog(listOf(source), mapOf(source.id to raw), false, false)
        assertEquals(10000, catalog.channels.size)
        assertEquals(100, catalog.groups.size)
        assertEquals(100, catalog.groupSize("类别9901"))
        assertEquals(10000, catalog.byId(raw.last().id)?.number)
    }
}
