// 2026-12-27 TideTV。首页背景只使用应用资源与频道墙已经解码的图片。
package io.opentv.live.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.appearance.ArtDecoder
import io.opentv.live.appearance.Scene
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeBackdrop(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val scope = MainScope()
    private val constrained = App.get().capacity.limited
    private val base = context.getColor(R.color.bg)
    private val brush = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val area = RectF()
    private val fog = Paint(Paint.DITHER_FLAG)
    private val corners = Paint(Paint.DITHER_FLAG)
    private val falloff = Paint(Paint.DITHER_FLAG)
    private var wallpaper: Bitmap? = null
    private val washArea = RectF()
    private val overlayPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private var wash: Bitmap? = null
    private var loading = false
    private var welcome = false
    private var expanded = false
    private val bottomEdge get() = if (expanded) .77f else .47f

    fun feature(enabled: Boolean) {
        if (expanded == enabled) return
        expanded = enabled
        clearArt()
        updateShading(width,height)
        invalidate()
    }
    private var current: Bitmap? = null
    private var previous: Bitmap? = null
    private var transition: ValueAnimator? = null
    private var amount = 1f
    private var key = ""
    private var original: Job? = null
    private var thumbnail: Bitmap? = null
    private var detailed = false
    private var revision = -1L

    private fun tint(opacity: Float) = ColorUtils.setAlphaComponent(base, (opacity * 255).toInt())
    private fun updateShading(w: Int, h: Int) {
        if (w < 1 || h < 1) return
        // 标题所在侧和顶部时钟下方都保留足够明暗对比。
        fog.shader = if (welcome) LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(tint(.84f), tint(.76f), tint(.55f), tint(.04f), tint(0f)),
            floatArrayOf(0f, .3f, .52f, .74f, 1f), Shader.TileMode.CLAMP)
        else if (expanded) LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(base,tint(.86f),tint(.74f),tint(.14f),tint(0f)),
            floatArrayOf(0f,.26f,.45f,.65f,.87f),Shader.TileMode.CLAMP)
        else LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(base, base, tint(.88f), tint(ChannelGeometry.SCRIM_ALPHA), tint(.21f), tint(.02f)),
            floatArrayOf(0f, .28f, .41f, ChannelGeometry.TEXT_END, .69f, .89f), Shader.TileMode.CLAMP)
        falloff.shader = if (welcome) LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(tint(.55f), tint(.05f), tint(0f), tint(.52f), tint(.91f)),
            floatArrayOf(0f, .18f, .48f, .83f, 1f), Shader.TileMode.CLAMP)
        else if (expanded) LinearGradient(0f,0f,0f,h.toFloat(),
            intArrayOf(tint(.42f),tint(.04f),tint(0f),tint(.17f),tint(.78f),base),
            floatArrayOf(0f,.13f,.28f,.46f,.62f,bottomEdge),Shader.TileMode.CLAMP)
        else LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(tint(.32f), tint(0f), tint(.12f), tint(.79f), base),
            floatArrayOf(0f, .14f, .22f, .35f, .47f), Shader.TileMode.CLAMP)
        corners.shader = RadialGradient(w * .949f, h * .06f, w * .159f,
            tint(.7f), tint(0f), Shader.TileMode.CLAMP)
        wash = null
        if (welcome) {
            clipBounds = null
        } else {
            val right = w.toFloat()
            val bottom = h * bottomEdge
            washArea.set(if (expanded) 0f else w * .28f, 0f, right, bottom)
            clipBounds = android.graphics.Rect().also { washArea.roundOut(it) }
            if (constrained || Ui.compact(context)) return
            // 三层渐变只在布局尺寸或模式变化时合成一次；过渡时仅重绘上方有画面的区域。
            val sample = minOf(1f, 420f / washArea.width(), 210f / washArea.height())
            val mask = Bitmap.createBitmap((washArea.width() * sample).toInt().coerceAtLeast(1),
                (washArea.height() * sample).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val painter = Canvas(mask)
            painter.scale(mask.width / washArea.width(), mask.height / washArea.height())
            painter.translate(-washArea.left, 0f)
            painter.drawRect(washArea, fog)
            painter.drawRect(washArea, falloff)
            painter.drawRect(washArea, corners)
            wash = mask
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        updateShading(w, h)
    }

    fun showWelcome(enabled: Boolean) {
        if (welcome != enabled) {
            welcome = enabled
            key = ""
            clearArt()
            updateShading(width, height)
            invalidate()
        }
        if (enabled && wallpaper == null && !loading) {
            loading = true
            scope.launch {
                val image = withContext(Dispatchers.Default) {
                    BitmapFactory.decodeResource(resources, R.drawable.coast_dusk,
                        BitmapFactory.Options().apply { inSampleSize = if (constrained) 2 else 1 })
                }
                loading = false
                if (welcome) {
                    wallpaper = image
                    invalidate()
                }
            }
        }
        if (!enabled) wallpaper = null
    }

    fun setArt(id: String, bitmap: Bitmap?) {
        val album = App.get().album
        if (welcome || (key == id && revision == album.revision && (thumbnail === bitmap || detailed))) return
        key = id
        thumbnail = bitmap
        detailed = false
        revision = album.revision
        original?.cancel()
        crossfade(bitmap)
        if (!expanded || constrained || !isShown) return
        val custom = album.artwork(id)?.let(album::resolve)
        val sample = if (id in ChannelAdapter.samplePosters) id.removePrefix("sample_") else null
        if (custom == null && sample == null) return
        // A fast scroll never decodes the full-size originals. Hold only this focused image.
        original = scope.launch {
            delay(185L)
            val full = withContext(Dispatchers.IO) {
                try {
                    if (custom != null) {
                        val cover = ArtDecoder.decode(context.applicationContext,custom,false)
                        (cover as? android.graphics.drawable.BitmapDrawable)?.bitmap
                    } else context.assets.open("gallery/posters/$sample.webp").use { BitmapFactory.decodeStream(it) }
                } catch (_: Exception) { null }
                  catch (_: OutOfMemoryError) { null }
            }
            if (full != null && !welcome && key == id && revision == album.revision &&
                album.wall == Scene.AUTO && isShown && full !== current) {
                detailed = true
                crossfade(full)
            }
        }
    }

    private fun crossfade(bitmap: Bitmap?) {
        transition?.cancel()
        previous = current
        current = bitmap
        if (constrained || App.get().album.reduceMotion || !isShown || !isLaidOut || bitmap == null) {
            previous = null
            amount = 1f
            invalidate()
            return
        }
        amount = 0f
        transition = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 230
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                amount = it.animatedValue as Float
                if (amount == 1f) previous = null
                invalidate()
            }
            start()
        }
    }

    fun clearArt() {
        original?.cancel()
        original = null
        thumbnail = null
        detailed = false
        transition?.cancel()
        transition = null
        key = ""
        current = null
        previous = null
        amount = 1f
        invalidate()
    }

    private fun paintImage(canvas: Canvas, bitmap: Bitmap, opacity: Float) {
        if (bitmap.isRecycled) return
        val w = width.toFloat()
        val h = height.toFloat()
        val minWidth = if (welcome) w else if (expanded) .91f * w else .72f * w
        val minHeight = if (welcome) h else bottomEdge * h
        val scale = maxOf(minWidth / bitmap.width, minHeight / bitmap.height)
        val sw = bitmap.width * scale
        val sh = bitmap.height * scale
        val x = if (welcome) (w - sw) * .5f else w - sw
        val y = if (welcome) (h - sh) * .5f else (bottomEdge * h - sh) * (if (expanded) .22f else .115f)
        area.set(x, y, x + sw, y + sh)
        brush.alpha = (255 * opacity).toInt().coerceIn(0, 255)
        canvas.drawBitmap(bitmap, null, area, brush)
    }

    override fun onDraw(canvas: Canvas) {
        if (welcome) {
            val image = wallpaper ?: return
            paintImage(canvas, image, 1f)
        } else {
            val image = current ?: return
            canvas.save()
            canvas.clipRect(washArea)
            previous?.let { paintImage(canvas, it, 1f) }
            paintImage(canvas, image, amount)
        }
        val mask = wash
        if (mask != null) canvas.drawBitmap(mask, null, washArea, overlayPaint)
        else {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fog)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), falloff)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), corners)
        }
        if (!welcome) canvas.restore()
    }

    override fun onDetachedFromWindow() {
        clearArt()
        wallpaper = null
        scope.cancel()
        super.onDetachedFromWindow()
    }
}
