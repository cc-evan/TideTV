package io.opentv.live.appearance

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.container.Mp4OrientationData
import androidx.media3.muxer.Mp4Muxer
import android.os.Build
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** Only the first local AVC video track is copied. No audio, subtitles or location metadata. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object ClipImport {
    fun prepare(folder: File, original: File, key: String): Picture {
        val out = File(folder, "motion.mp4")
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(original.path)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_AVC
            } ?: throw IllegalArgumentException("请使用 H.264 编码的 MP4 短视频。")
            val format = extractor.getTrackFormat(index)
            val w = format.getInteger(MediaFormat.KEY_WIDTH)
            val h = format.getInteger(MediaFormat.KEY_HEIGHT)
            val duration = format.getLong(MediaFormat.KEY_DURATION)
            val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) format.getInteger(MediaFormat.KEY_FRAME_RATE) else 0
            ArtPolicy.checkClip(w,h,duration,fps)
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION))
                format.getInteger(MediaFormat.KEY_ROTATION) else 0
            require(rotation in listOf(0,90,180,270))
            extractor.selectTrack(index)
            // API 23–24 platform MediaMuxer can stall on out-of-order B frames.
            // Use the same local reconciliation of composition timestamps on all releases.
            val muxer = Mp4Muxer.Builder(out.outputStream())
                .setAttemptStreamableOutputEnabled(false)
                .setLastFrameDurationBehavior(Mp4Muxer.LAST_FRAME_DURATION_BEHAVIOR_DUPLICATE_PREV_DURATION)
                .build()
            try {
                val dst = muxer.addTrack(MediaFormatUtil.createFormatFromMediaFormat(format))
                muxer.addMetadataEntry(Mp4OrientationData(rotation))
                val data = ByteBuffer.allocateDirect(4 * 1024 * 1024)
                val info = MediaCodec.BufferInfo()
                var frames = 0
                var bytes = 0L
                val startTime = extractor.sampleTime
                while (true) {
                    data.clear()
                    val size = extractor.readSampleData(data,0)
                    if (size < 0) break
                    val relative = extractor.sampleTime - startTime
                    require(size in 1..data.capacity() && relative in 0..ArtPolicy.CLIP_US) {
                        "视频时间或帧大小超出支持范围。"
                    }
                    require(extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0) {
                        "请选择不需要授权播放的本地视频。"
                    }
                    val sync = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    frames++
                    bytes += size
                    require(bytes <= ArtPolicy.MAX_UPLOAD && (frames > 1 || sync)) { "视频过大或缺少起始关键帧。" }
                    ArtPolicy.checkFrame(frames,duration)
                    data.position(0)
                    data.limit(size)
                    info.set(0,size,relative,if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(dst,data,info)
                    if (!extractor.advance()) break
                }
                require(frames >= 2)
            } finally {
                muxer.close()
            }
            require(out.length() in 1..ArtPolicy.MAX_UPLOAD.toLong())
            if (!original.delete()) throw IOException("Could not remove the temporary upload")
            val rotated = rotation == 90 || rotation == 270
            val item = Picture(key,PictureType.MP4,if (rotated) h else w,if (rotated) w else h,out.length())
            CompositionTable.normalize(out)
            val poster = poster(out, item) ?: throw IllegalArgumentException("电视无法生成视频封面，请选择兼容的 H.264 视频。")
            try {
                File(folder, "thumb.jpg").outputStream().buffered().use {
                    if (!poster.compress(Bitmap.CompressFormat.JPEG, 91, it)) throw IOException("Cover failed")
                }
            } finally { poster.recycle() }
            return item
        } finally { extractor.release() }
    }

    private fun poster(file: File, item: Picture): Bitmap? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.path)
            val edge = maxOf(item.width,item.height)
            val scale = minOf(1f,960f / edge)
            val w = (item.width * scale).toInt().coerceAtLeast(1)
            val h = (item.height * scale).toInt().coerceAtLeast(1)
            if (Build.VERSION.SDK_INT >= 27) {
                reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,w,h)
            } else {
                val frame = reader.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
                if (maxOf(frame.width,frame.height) <= 960) frame
                else Bitmap.createScaledBitmap(frame,w,h,true).also { if (it !== frame) frame.recycle() }
            }
        } finally { reader.release() }
    }
}
