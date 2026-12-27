// TideTV 2026-12-27：缓存提交、压缩格式和读取上限回归测试。
package io.opentv.live.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaylistFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun newSnapshotRemainsInvisibleUntilPublishedAndEmptyInputIsRejected() {
        val target = File(temp.root, "source.bin")
        val before = M3uParser.parse("旧台,http://example.org/1", "src").channels
        val after = M3uParser.parse("新台,http://example.org/2", "src").channels
        assertTrue(PlaylistFiles.stage(target, before).renameTo(target))
        val staged = PlaylistFiles.stage(target, after)
        assertEquals(before, PlaylistFiles.readCache(target, "src"))
        assertEquals(after, PlaylistFiles.readCache(staged, "src"))
        assertTrue(staged.delete())
        assertThrows(IllegalArgumentException::class.java) { PlaylistFiles.stage(target, emptyList()) }
        assertEquals(before, PlaylistFiles.readCache(target, "src"))
    }

    @Test fun extensionlessHlsSurvivesCacheReloadWithoutChangingSignedUrl() {
        val uri = "https://example.org/watch?token=123"
        val hls = M3uParser.parse("#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\n1.ts", "src", uri)
        val staged = PlaylistFiles.stage(File(temp.root, "source.bin"), hls.channels)
        val saved = PlaylistFiles.readCache(staged, "src").single()
        assertEquals(uri, saved.url)
        assertTrue(saved.isHls)
    }

    @Test fun compressedGb18030AndPlainUtf8() {
        val text = "本地台,http://example.org/1"
        val compressed = ByteArrayOutputStream()
        GZIPOutputStream(compressed).use { it.write(text.toByteArray(charset("GB18030"))) }
        assertEquals(text, PlaylistFiles.readText(compressed.toByteArray().inputStream()))
        assertEquals(text, PlaylistFiles.readText(text.byteInputStream()))
    }

    @Test fun decompressedSizeIsBounded() {
        val compressed = ByteArrayOutputStream()
        GZIPOutputStream(compressed).use { out ->
            val block = ByteArray(16384)
            repeat(513) { out.write(block) }
        }
        assertThrows(PlaylistException::class.java) {
            PlaylistFiles.readText(compressed.toByteArray().inputStream())
        }
    }
}
