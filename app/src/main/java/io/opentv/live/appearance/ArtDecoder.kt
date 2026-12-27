package io.opentv.live.appearance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.exifinterface.media.ExifInterface
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import io.opentv.live.App
import java.io.File
import kotlin.math.max

internal object ArtDecoder {
    fun still(file: File, photo: Picture, edge: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) return Modern.still(file, edge)
        val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = ArtPolicy.sample(photo.width, photo.height, edge)
        }) ?: return null
        if (photo.type != PictureType.JPEG) return raw
        val orientation = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(1)
        if (orientation !in 2..8) return raw
        val matrix = Matrix().apply {
            when (orientation) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> setScale(1f, -1f)
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
        }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also { if (it !== raw) raw.recycle() }
    }

    fun canPlay(scene: Scene): Boolean {
        if (!scene.animated) return false
        val app = App.get()
        val item = scene.picture
        return ArtPolicy.allowMotion(item?.type ?: PictureType.MOTION_GIF, item?.width ?: 640,
            item?.height ?: 360, Build.VERSION.SDK_INT, app.capacity.limited, app.album.reduceMotion)
    }

    @Suppress("DEPRECATION")
    fun decode(context: Context, scene: Scene, animate: Boolean): Drawable? {
        val app = App.get()
        val album = app.album
        val file = scene.picture?.let(album::original)
        if (file != null && scene.picture.type == PictureType.MP4) {
            val cover = BitmapFactory.decodeFile(File(file.parentFile,"thumb.jpg").path) ?: return null
            return BitmapDrawable(context.resources, cover)
        }
        val edge = if (app.capacity.limited) 1024 else 1920
        if (scene.animated && animate && canPlay(scene)) {
            if (Build.VERSION.SDK_INT >= 28) {
                val src = if (file == null) ImageDecoder.createSource(context.assets, "gallery/north.gif")
                    else ImageDecoder.createSource(file)
                return Modern.decode(src, if (app.capacity.limited) 640 else 1280)
            }
            val movie = if (file == null) context.assets.open("gallery/north.gif").use {
                android.graphics.Movie.decodeStream(it)
            } else android.graphics.Movie.decodeFile(file.path)
            if (movie != null && movie.duration() > 0) return LegacyGif(movie)
        }
        val image = when {
            file != null -> still(file, scene.picture, if (scene.animated) minOf(edge, 960) else edge)
            scene.key == Scene.NORTH -> album.poster(scene.key)
            scene.key == Scene.SOLID -> null
            else -> BitmapFactory.decodeResource(context.resources, album.resource(scene.key),
                BitmapFactory.Options().apply { inSampleSize = if (app.capacity.limited) 2 else 1 })
        }
        return image?.let { BitmapDrawable(context.resources, it) }
    }

    @RequiresApi(28)
    private object Modern {
        private fun limit(edge: Int) = ImageDecoder.OnHeaderDecodedListener { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            ArtPolicy.checkSize(w, h)
            if (max(w, h) > edge) {
                decoder.setTargetSize(max(1, w * edge / max(w, h)), max(1, h * edge / max(w, h)))
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        fun still(file: File, edge: Int) =
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), limit(edge))
        fun decode(source: ImageDecoder.Source, edge: Int): Drawable =
            ImageDecoder.decodeDrawable(source, limit(edge)).let {
                if (it !is AnimatedImageDrawable) it else {
                    it.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    if (Build.VERSION.SDK_INT == 28) PieAnimation(it) else it
                }
            }
    }

    // Some Android 9 TV renderers show a blank hardware drawable or stop requesting frames.
    // Compose into one buffer at the source resolution, never a software copy of the full screen.
    @RequiresApi(28)
    private class PieAnimation(private val source: AnimatedImageDrawable) : Drawable(), Animatable, Runnable {
        private val buffer = Bitmap.createBitmap(source.intrinsicWidth, source.intrinsicHeight, Bitmap.Config.ARGB_8888)
        private val offscreen = Canvas(buffer)
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private var playing = false
        private var dirty = true
        init { source.setBounds(0,0,buffer.width,buffer.height) }
        override fun getIntrinsicWidth() = buffer.width
        override fun getIntrinsicHeight() = buffer.height
        override fun start() {
            if (playing) return
            playing = true
            source.start()
            run()
        }
        override fun stop() {
            playing = false
            unscheduleSelf(this)
            source.stop()
        }
        override fun isRunning() = playing
        override fun run() {
            if (!playing) return
            dirty = true
            invalidateSelf()
            scheduleSelf(this,SystemClock.uptimeMillis() + if (App.get().capacity.limited) 96L else 62L)
        }
        override fun draw(canvas: Canvas) {
            if (dirty) {
                buffer.eraseColor(0)
                source.draw(offscreen)
                dirty = false
            }
            canvas.drawBitmap(buffer,null,bounds,paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Suppress("DEPRECATION")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Android 6–8. The movie writes into one reusable bitmap even on a hardware canvas. */
    @Suppress("DEPRECATION")
    private class LegacyGif(private val movie: android.graphics.Movie) : Drawable(), Animatable, Runnable {
        private val buffer = Bitmap.createBitmap(movie.width(), movie.height(), Bitmap.Config.ARGB_8888)
        private val software = Canvas(buffer)
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private var playing = false
        private var zero = 0L
        private var elapsed = 0L
        private var last = -1

        override fun start() {
            if (playing) return
            playing = true
            zero = SystemClock.uptimeMillis() - elapsed
            run()
        }
        override fun stop() {
            if (!playing) return
            elapsed = (SystemClock.uptimeMillis() - zero) % movie.duration()
            playing = false
            unscheduleSelf(this)
        }
        override fun isRunning() = playing
        override fun run() {
            if (!playing) return
            invalidateSelf()
            scheduleSelf(this, SystemClock.uptimeMillis() + if (App.get().capacity.limited) 84L else 50L)
        }
        override fun draw(canvas: Canvas) {
            val at = if (playing) (SystemClock.uptimeMillis() - zero) % movie.duration() else elapsed
            if (last != at.toInt()) {
                last = at.toInt()
                buffer.eraseColor(0)
                movie.setTime(last)
                movie.draw(software, 0f, 0f)
            }
            canvas.drawBitmap(buffer, null, bounds, paint)
        }
        override fun getIntrinsicWidth() = buffer.width
        override fun getIntrinsicHeight() = buffer.height
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
