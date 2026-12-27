package io.opentv.live.appearance

import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class CompositionTableTest {
    private fun box(type: String, payload: ByteArray, extended: Boolean = false): ByteArray {
        val size = payload.size + if (extended) 16 else 8
        val buf = ByteBuffer.allocate(size)
        buf.putInt(if (extended) 1 else size).put(type.toByteArray(Charsets.US_ASCII))
        if (extended) buf.putLong(size.toLong())
        return buf.put(payload).array()
    }

    private fun container(version: Int, vararg offsets: Int): ByteArray {
        val table = ByteBuffer.allocate(8 + 8 * offsets.size).putInt(version).putInt(offsets.size)
        offsets.forEach { table.putInt(1).putInt(it) }
        val track = listOf("stbl","minf","mdia","trak","moov")
            .fold(box("ctts",table.array())) { data,type -> box(type,box("free",ByteArray(3)) + data) }
        return box("mdat", "ctts".toByteArray(),true) + track
    }

    private fun convert(data: ByteArray): ByteArray {
        val file = File.createTempFile("tide-clip-", ".mp4")
        try {
            file.writeBytes(data)
            CompositionTable.normalize(file)
            val one = file.readBytes()
            CompositionTable.normalize(file)
            assertArrayEquals(one,file.readBytes())
            return one
        } finally { file.delete() }
    }

    @Test fun makesAllOffsetsPositiveWithoutChangingRelativeTimes() {
        assertArrayEquals(container(0,10,13,0,9),convert(container(1,0,3,-10,-1)))
    }

    @Test fun streamWithoutReorderingIsUntouched() {
        val normal = box("mdat",container(1,0,2,-5)) + box("moov",box("trak",box("mdia",byteArrayOf())))
        assertArrayEquals(normal,convert(normal))
        val standard = container(0,0,3,8)
        assertArrayEquals(standard,convert(standard))
    }

    @Test fun rejectsTruncatedOrImpossibleGeneratedTables() {
        val valid = container(1,0,1)
        assertTrue(runCatching { convert(valid.copyOf(valid.size-1)) }.isFailure)
        assertTrue(runCatching { convert(container(1,Int.MIN_VALUE)) }.isFailure)
        assertTrue(runCatching { convert(container(1,*IntArray(901))) }.isFailure)
    }

    @Test fun largePosterRowKeepsSafeMarginsAndPictureRatio() {
        assertTrue(ArtPolicy.supportsCarousel(960,540,false,false))
        assertFalse(ArtPolicy.supportsCarousel(960,540,true,false))
        assertFalse(ArtPolicy.supportsCarousel(640,360,false,true))
        val fit = ArtPolicy.frame(1920,1080,1920,1080,0,true,true)
        assertEquals(1920f,fit.left+fit.zoom*1920,.001f)
        assertTrue(fit.top + fit.zoom*1080 >= .78f*1080)
        for ((w,h) in listOf(960 to 540, 1280 to 720, 800 to 450)) {
            val card = ArtPolicy.featureCard(w,h)
            assertTrue(card * 4 + 3*16 <= w-80)
            assertTrue(h - (64+52+card*9/16+65) >= 150)
        }
    }
}
