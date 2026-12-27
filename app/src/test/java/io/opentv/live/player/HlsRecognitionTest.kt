package io.opentv.live.player

import org.junit.Assert.*
import org.junit.Test

class HlsRecognitionTest {
    @Test fun fragmentedBomAndSignature() {
        val bytes = "\uFEFF \r\n#EXTM3U\n#EXT-X-VERSION:4".toByteArray()
        for (split in 0..bytes.size) {
            val probe = HlsRecognition()
            probe.accept(bytes, 0, split)
            probe.accept(bytes, split, bytes.size - split)
            assertTrue("split at $split", probe.matched)
        }
    }

    @Test fun nonZeroOffsetsAndEof() {
        val buf = "ignore#EXTM3U".toByteArray()
        val probe = HlsRecognition()
        for (i in 6 until buf.size) probe.accept(buf, i, 1)
        probe.accept(buf, 0, -1)
        assertTrue(probe.matched)
    }

    @Test fun binaryAndHtmlAreNeverManifests() {
        for (bad in listOf("\u0000#EXTM3U","<html>#EXTM3U</html>", " ".repeat(65)+"#EXTM3U", "#EXT-X-TARGETDURATION", "ID3#EXTM3U")) {
            val bytes = bad.toByteArray()
            val probe = HlsRecognition()
            probe.header("application/octet-stream", "/path/opaque")
            probe.accept(bytes, 0, bytes.size)
            assertFalse(probe.matched)
        }
    }

    @Test fun caseInsensitiveResponseTypesAndRedirect() {
        assertTrue(HlsRecognition().apply { header("Application/Vnd.Apple.MpegURL; charset=utf-8",null) }.matched)
        assertTrue(HlsRecognition().apply { header(null, "/live/Index.M3U8") }.matched)
        assertFalse(HlsRecognition().apply { header("video/mp4", "/movie.m3u8.mp4") }.matched)
    }
}
