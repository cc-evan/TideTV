package io.opentv.live.appearance

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ArtPolicyTest {
    private fun inspect(data: ByteArray) = ArtHeader.inspect(ByteArrayInputStream(data), data.size.toLong())
    private fun rejected(action: () -> Unit) {
        val error = runCatching(action).exceptionOrNull()
        assertTrue(error is IllegalArgumentException || error is IOException)
    }

    @Test fun originalMotionPresetHasMultipleFrames() {
        val file = File("src/main/assets/gallery/north.gif")
        assertEquals(PictureType.MOTION_GIF, file.inputStream().use { ArtHeader.inspect(it,file.length()) })
        assertTrue(file.length() in 1024..ArtPolicy.MAX_BYTES)
    }
    @Test fun stockPostersAreStaticWebp() {
        for (name in listOf("wall_dunes","wall_alpine","coast_dusk")) {
            val file = File("src/main/res/drawable-nodpi/$name.webp")
            assertEquals(PictureType.WEBP, file.inputStream().use { ArtHeader.inspect(it,file.length()) })
        }
    }
    @Test fun imageTypeIsTakenFromContents() {
        assertEquals(PictureType.JPEG, inspect(byteArrayOf(-1, -40, -1) + ByteArray(14)))
        rejected { inspect("<html>this is not a photo</html>".toByteArray()) }
        rejected { inspect(byteArrayOf(-1, -40, -1)) }
    }
    @Test fun truncatedPaletteAndFrameSubBlocksAreRejected() {
        val header = "GIF89a".toByteArray() + byteArrayOf(2,0,2,0,0,0,0)
        val one = byteArrayOf(44,0,0,0,0,2,0,2,0,0,2,2,24,1,0)
        assertEquals(PictureType.GIF, inspect(header + one + 59.toByte()))
        assertEquals(PictureType.MOTION_GIF, inspect(header + one + one + 59.toByte()))
        rejected { inspect(header + one) }
        rejected { inspect(header + one.copyOf(12)) }
        rejected { inspect(header + one.clone().apply { this[5]=3 } + 59.toByte()) }
        rejected { inspect(header.copyOf().apply { this[10] = -1 }) }
    }
    @Test fun distinguishesWebpAnimationAndTruncatedChunks() {
        fun ascii(label: String) = label.toByteArray(Charsets.US_ASCII)
        val vp8x = ascii("VP8X") + byteArrayOf(10,0,0,0,2,0,0,0,10,0,0,20,0,0)
        val frame = ascii("ANMF") + byteArrayOf(16,0,0,0) + ByteArray(16)
        val good = ascii("RIFF") + byteArrayOf(46,0,0,0) + ascii("WEBP") + vp8x + frame
        assertEquals(PictureType.MOTION_WEBP,inspect(good))
        rejected { inspect(good.copyOf(good.size-1)) }
        rejected { inspect(good.copyOf().apply { this[20] = 0 }) }
    }
    @Test fun identifiesPngAndDisallowsUndeclaredAnimation() {
        val png = byteArrayOf(-119,80,78,71,13,10,26,10,0,0,0,13) +
            "IHDR".toByteArray() + ByteArray(21)
        assertEquals(PictureType.PNG,inspect(png + "IDAT".toByteArray()))
        rejected { inspect(png + "acTL".toByteArray()) }
    }
    @Test fun dimensionsBoundDecodeWork() {
        ArtPolicy.checkSize(8000,5000)
        rejected { ArtPolicy.checkSize(8000,5001) }
        rejected { ArtPolicy.checkSize(Int.MAX_VALUE, 2) }
        rejected { ArtPolicy.checkSize(0,0) }
        ArtPolicy.checkAnimation(1920,1080,90)
        rejected { ArtPolicy.checkAnimation(1920,1080,120) }
        rejected { ArtPolicy.checkAnimation(64,64,361) }
        rejected { ArtPolicy.checkAnimation(2049, 240, 2) }
    }
    @Test fun olderAndConstrainedDevicesHaveAStillFallback() {
        assertTrue(ArtPolicy.allowMotion(PictureType.MOTION_GIF,640,360,23,true,false))
        assertFalse(ArtPolicy.allowMotion(PictureType.MOTION_GIF,1280,720,23,true,false))
        assertTrue(ArtPolicy.allowMotion(PictureType.MOTION_GIF,1280,720,23,false,false))
        assertFalse(ArtPolicy.allowMotion(PictureType.MOTION_WEBP,480,270,27,false,false))
        assertTrue(ArtPolicy.allowMotion(PictureType.MOTION_WEBP,480,270,28,false,false))
        assertFalse(ArtPolicy.allowMotion(PictureType.MOTION_GIF,480,270,36,false,true))
        assertFalse(ArtPolicy.allowMotion(PictureType.JPEG,640,360,36,false,false))
    }
    @Test fun portraitAndWideCropsNeverStretch() {
        val fit = ArtPolicy.frame(1920,1080,1080,1920,1,false)
        assertEquals(1080f, fit.zoom*1920,.001f)
        assertEquals(0f,fit.top,.001f)
        assertEquals((1920 - fit.zoom*1080) * .5f, fit.left,.001f)
        val upper = ArtPolicy.frame(1920,1080,1080,1920,2,false)
        val lower = ArtPolicy.frame(1920,1080,1080,1920,3,false)
        assertEquals(0f,upper.top,.001f)
        assertEquals(1080f,lower.top + lower.zoom*1920,.001f)
        val center = ArtPolicy.frame(1920,1080,1080,1920,0,false)
        assertEquals(lower.top/2,center.top,.001f)
        val hero = ArtPolicy.frame(1920,1080,1920,1080,0,true)
        assertEquals(1920f,hero.left+hero.zoom*1920,.001f)
        assertTrue(hero.top + hero.zoom * 1080 >= 1080*.49f)
    }
    @Test fun tinyAndTallDecodesAreBounded() {
        assertEquals(1,ArtPolicy.sample(520,600,512))
        assertEquals(16,ArtPolicy.sample(400,8192,512))
        assertEquals(8,ArtPolicy.sample(16384,850,1920))
    }
    @Test fun albumIdsCannotEscapePrivateStorage() {
        val safe = Picture("a"+"f".repeat(32),PictureType.MOTION_WEBP,480,270,190220)
        assertEquals(safe,Picture.parse(safe.encode()))
        for (id in listOf("../../../file","",safe.key + "0","a"+"F".repeat(32),"auto","a"+"/".repeat(32)))
            assertNull(Picture.parse(safe.copy(key = id).encode()))
        assertNull(Picture.parse(safe.copy(size=0).encode()))
    }
    @Test fun carouselLoopsIndependentlyOfTheSize() {
        assertEquals(0, ArtPolicy.nextIndex(1,1,2))
        assertEquals(4, ArtPolicy.nextIndex(0,-1,5))
        assertEquals(0, ArtPolicy.nextIndex(0,-1,1))
        assertEquals(0, ArtPolicy.nextIndex(0,1,0))
    }
    @Test fun gridRespectsReadableWidthAndListMode() {
        assertEquals(3,ArtPolicy.columns(960,true,0,false))
        assertEquals(4,ArtPolicy.columns(960,false,0,false))
        assertEquals(5,ArtPolicy.columns(960,true,5,false))
        assertEquals(2,ArtPolicy.columns(640,false,5,false))
        assertEquals(3,ArtPolicy.columns(840,false,5,false))
        assertEquals(1,ArtPolicy.columns(960,false,4,true))
    }

    @Test fun acceptsOnlyBoundedUploadsAndRecognizedContainers() {
        val sample = File("src/main/assets/trial/rail.mp4")
        assertEquals(PictureType.MP4,sample.inputStream().use { ArtHeader.inspect(it,sample.length()) })
        sample.inputStream().use { rejected { ArtHeader.inspect(it,ArtPolicy.MAX_UPLOAD + 1L) } }
        rejected { inspect("1234ftypnot-an-mp4".toByteArray()) }
        rejected { ArtHeader.inspect(ByteArrayInputStream(byteArrayOf(-1,-40,-1)+ByteArray(12)),ArtPolicy.MAX_BYTES+1L) }
    }

    @Test fun videoBoundsCheckBothOrientationsAndTimeBase() {
        ArtPolicy.checkClip(1080,1920,30_000_000,30)
        ArtPolicy.checkClip(1920,1080,8_000_000,0)
        rejected { ArtPolicy.checkClip(1081,1920,2_000_000,30) }
        rejected { ArtPolicy.checkClip(1280,720,0,24) }
        rejected { ArtPolicy.checkClip(1280,720,30_000_001,24) }
        rejected { ArtPolicy.checkClip(1280,720,1_000_000,60) }
        rejected { ArtPolicy.checkClip(Int.MAX_VALUE,480,1_000_000,24) }
    }

    @Test fun frameCountProtectsAgainstMissingOrIncorrectFrameRate() {
        ArtPolicy.checkFrame(24,1_000_000)
        ArtPolicy.checkFrame(900,30_000_000)
        ArtPolicy.checkFrame(1,33333)
        rejected { ArtPolicy.checkFrame(31,1_000_000) }
        rejected { ArtPolicy.checkFrame(901,30_000_000) }
        rejected { ArtPolicy.checkFrame(1,Long.MAX_VALUE) }
    }

    @Test fun videoRespectsReducedMotionAndDeviceBudget() {
        assertTrue(ArtPolicy.allowMotion(PictureType.MP4,1080,1920,28,false,false))
        assertFalse(ArtPolicy.allowMotion(PictureType.MP4,960,540,36,false,true))
        assertFalse(ArtPolicy.allowMotion(PictureType.MP4,960,540,23,true,false))
        assertFalse(ArtPolicy.allowMotion(PictureType.MP4,3840,2160,36,false,false))
    }

    @Test fun customNameUsesCodePointsAndStaysOnOneLine() {
        assertEquals("晚霞与海",ArtPolicy.label(" \n晚霞\r与\u2028海\t  "))
        assertEquals("",ArtPolicy.label("  \u0000\u2029"))
        assertEquals("🌄".repeat(18),ArtPolicy.label("🌄".repeat(19)))
        assertEquals("潮汐 TV",ArtPolicy.label("  潮汐 TV   "))
    }

    @Test fun commonStillPhoneBrandsStaySeparateFromVideo() {
        for (brand in listOf("heic","heix","mif1"))
            assertEquals(PictureType.HEIC, inspect("1234ftyp$brand".toByteArray()))
        assertEquals(PictureType.AVIF,inspect("1234ftypavif".toByteArray()))
        rejected { inspect("1234ftypavis".toByteArray()) }
        rejected { inspect("1234ftyphevc".toByteArray()) }
    }
}
