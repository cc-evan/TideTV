package io.opentv.live.appearance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.animation.ValueAnimator
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.graphics.drawable.BitmapDrawable
import android.widget.FrameLayout
import android.widget.ImageView
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Animatable
import android.os.Build
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.ColorUtils
import io.opentv.live.App
import io.opentv.live.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A single full-screen media layer. Only the foreground activity is allowed to animate it. */
internal class SceneView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    FrameLayout(context, attrs) {
    private val image = AppCompatImageView(context)
    val drawable: Drawable? get() = image.drawable
    private var movie: ClipLayer? = null
    var videoFallback: (() -> Unit)? = null
    private var ready = false
    private var transition: ValueAnimator? = null
    private var outgoing: BitmapDrawable? = null
    private val outgoingMatrix = Matrix()
    private val album = App.get().album
    private val scope = MainScope()
    private val area = Rect()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var task: Job? = null
    private var active = false
    private var hasWindow = false
    private var scene: Scene? = null
    private var playingAllowed = false
    private var home = false
    private var banner = false
    private var feature = false
    private var welcome = false
    private var dim = -1
    private var mask: Bitmap? = null
    private val feather = Paint(Paint.DITHER_FLAG)
    private val ambience = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply { alpha = 135 }
    private var ambient: Bitmap? = null
    private var ambientSource: Bitmap? = null
    private var fit = 0

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        image.scaleType = ImageView.ScaleType.MATRIX
        addView(image,LayoutParams(-1,-1))
        setBackgroundColor(Color.rgb(9, 9, 12))
    }

    fun home(welcome: Boolean, spotlight: Boolean, feature: Boolean) {
        val showBanner = !welcome && spotlight && album.heroArt
        val changed = !home || this.welcome != welcome || this.feature != feature || banner != showBanner || dim != album.shade
        this.welcome = welcome
        this.feature = feature
        banner = showBanner
        dim = album.shade
        home = true
        setBackgroundColor(context.getColor(R.color.bg))
        if (changed) remakeMask()
    }

    fun present(next: Scene, allowAnimation: Boolean = true, delayed: Boolean = false,
                rotating: Boolean = false, onReady: ((Boolean) -> Unit)? = null) {
        fit = album.fit
        val animateIt = allowAnimation && ArtDecoder.canPlay(next)
        if (scene == next && playingAllowed == animateIt && (drawable != null || task?.isActive == true)) {
            layoutImage()
            syncMotion()
            if (drawable != null && ready) onReady?.invoke(true)
            return
        }
        ready = false
        scene = next
        playingAllowed = animateIt
        movie?.setClip(null,fit,banner)
        finishTransition()
        task?.cancel()
        (drawable as? Animatable)?.stop()
        if (next.key == Scene.SOLID) {
            image.setImageDrawable(null)
            ambient = null
            ambientSource = null
            feather.shader = null
            onReady?.invoke(true)
            return
        }
        task = scope.launch {
            if (delayed) delay(95)
            val image = withContext(Dispatchers.IO) {
                fun load(motion: Boolean) = try {
                    ArtDecoder.decode(context.applicationContext, next, motion)
                } catch (e: CancellationException) { throw e }
                  catch (_: Exception) { null }
                  catch (_: OutOfMemoryError) { null }
                load(animateIt) ?: if (animateIt) load(false) else null
            }
            if (scene != next) return@launch
            replacePicture(image, delayed, rotating)
            ready = image != null
            layoutImage()
            syncMotion()
            onReady?.invoke(image != null)
        }
    }

    private fun replacePicture(next: Drawable?, browsing: Boolean, rotating: Boolean) {
        val previous = drawable as? BitmapDrawable
        if ((!home || rotating) && active && !album.reduceMotion && !App.get().capacity.limited &&
            previous != null && next != null && !previous.bitmap.isRecycled && isLaidOut) {
            outgoing = BitmapDrawable(resources, previous.bitmap).apply { bounds = previous.bounds }
            outgoingMatrix.set(image.imageMatrix)
            transition = ValueAnimator.ofInt(255,0).apply {
                duration = if (rotating) 680L else if (browsing) 220L else 400L
                addUpdateListener {
                    val opacity = it.animatedValue as Int
                    outgoing?.alpha = opacity
                    if (opacity == 0) outgoing = null
                    invalidate()
                }
                start()
            }
        }
        image.setImageDrawable(next)
    }

    private fun finishTransition() {
        transition?.cancel()
        transition = null
        outgoing = null
    }

    fun previewImage(value: Bitmap?) {
        clear()
        fit = 0
        image.setImageBitmap(value)
        layoutImage()
    }

    fun setActive(enable: Boolean) {
        active = enable
        if (!enable) finishTransition()
        syncMotion()
    }

    fun clear() {
        task?.cancel()
        task = null
        finishTransition()
        ready = false
        movie?.setClip(null,fit,banner)
        (drawable as? Animatable)?.stop()
        image.setImageDrawable(null)
        scene = null
        ambient = null
        ambientSource = null
        feather.shader = null
    }

    private fun syncMotion() {
        if (scene == null) return
        val systemAllows = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()
        val shouldPlay = playingAllowed && active && ready && isShown && hasWindow && systemAllows
        val custom = scene?.picture
        if (custom?.type == PictureType.MP4 && shouldPlay) {
            val layer = movie ?: ClipLayer(context).also {
                it.failure = { videoFallback?.invoke() }
                movie = it
                addView(it, LayoutParams(-1,-1))
            }
            layer.setClip(custom,fit,banner,feature)
        } else movie?.setClip(null, fit,banner)
        val anim = drawable as? Animatable ?: return
        if (shouldPlay) {
            if (!anim.isRunning) { anim.start(); image.invalidate() }
        } else anim.stop()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        hasWindow = hasWindowFocus
        if (!hasWindowFocus) syncMotion() else post { syncMotion() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        hasWindow = hasWindowFocus()
        post { syncMotion() }
    }

    override fun onVisibilityChanged(changedView: android.view.View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        syncMotion()
    }

    override fun onDetachedFromWindow() {
        clear()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        area.set(0, 0, w, h)
        layoutImage()
        remakeMask()
    }

    private fun layoutImage() {
        val image = drawable
        if (image == null) {
            feather.shader = null
            ambient = null
            ambientSource = null
            return
        }
        if (width == 0 || height == 0 || image.intrinsicWidth < 1 || image.intrinsicHeight < 1) return
        val frame = ArtPolicy.frame(width, height, image.intrinsicWidth, image.intrinsicHeight, fit, banner, feature)
        // In fit mode use a tiny, softly filtered colour field to fill side margins.
        // Never make a second animation or a second full-resolution copy.
        val bitmap = (image as? BitmapDrawable)?.bitmap
        val bars = fit == 1 && bitmap != null &&
            (frame.left > 2 || frame.top > 2 || image.intrinsicWidth*frame.zoom < width - 2)
        if (bars && ambientSource !== bitmap && bitmap != null) {
            ambientSource = bitmap
            ambient = Bitmap.createScaledBitmap(bitmap, 5, 4, true)
        } else if (!bars) {
            ambientSource = null
            ambient = null
        }
        feather.shader = if (banner && fit == 1 && frame.left > 1) {
            val base = context.getColor(R.color.bg)
            LinearGradient(frame.left,0f,frame.left + width*.16f,0f,
                base,ColorUtils.setAlphaComponent(base,0),Shader.TileMode.CLAMP)
        } else null
        this.image.imageMatrix = Matrix().apply {
            setScale(frame.zoom, frame.zoom)
            postTranslate(frame.left, frame.top)
        }
    }

    /** Merge readability gradients into one small mask when the theme or aspect changes. */
    private fun remakeMask() {
        if (!home || area.isEmpty) return
        val base = context.getColor(R.color.bg)
        val image = Bitmap.createBitmap(400, 225, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        fun tint(value: Float) = ColorUtils.setAlphaComponent(base, (value.coerceIn(0f, 1f) * 255).toInt())
        val intensity = when (dim) { 0 -> 0f; 2 -> .40f; else -> .13f }
        val layer = Paint(Paint.DITHER_FLAG)
        val edge = if (resources.configuration.screenWidthDp < 790) .60f else .51f
        layer.shader = LinearGradient(0f, 0f, 400f, 0f,
            intArrayOf(tint(.88f), tint(.81f), tint(.74f), tint(.08f), tint(0f)),
            floatArrayOf(0f, .21f, edge, .76f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPaint(layer)
        if (banner && !feature) {
            layer.shader = LinearGradient(112f,0f,295f,0f,tint(1f),tint(0f),Shader.TileMode.CLAMP)
            canvas.drawPaint(layer)
        }
        layer.shader = if (welcome) LinearGradient(0f, 0f, 0f, 225f,
            intArrayOf(tint(.63f),tint(.04f),tint(0f),tint(.24f),tint(.86f)),
            floatArrayOf(0f,.19f,.53f,.80f,1f),Shader.TileMode.CLAMP)
        else if (feature) LinearGradient(0f,0f,0f,225f,
            intArrayOf(tint(.46f),tint(.08f),tint(.03f),tint(.13f),tint(.79f),if (banner) base else tint(.91f)),
            floatArrayOf(0f,.13f,.23f,.44f,.63f,.77f),Shader.TileMode.CLAMP)
        else if (banner) LinearGradient(0f, 0f, 0f, 225f,
            intArrayOf(tint(.44f),tint(.03f),tint(.11f),tint(.77f),base),
            floatArrayOf(0f,.13f,.23f,.37f,.48f),Shader.TileMode.CLAMP)
        else LinearGradient(0f, 0f, 0f, 225f,
            intArrayOf(tint(.61f),tint(.06f),tint(.14f),tint(.76f),tint(.89f),tint(.94f)),
            floatArrayOf(0f,.13f,.23f,.39f,.57f,1f), Shader.TileMode.CLAMP)
        canvas.drawPaint(layer)
        layer.shader = android.graphics.RadialGradient(377f, 16f, 49f, tint(.8f), tint(0f), Shader.TileMode.CLAMP)
        canvas.drawPaint(layer)
        canvas.drawColor(tint(intensity))
        mask = image
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (banner) {
            canvas.save()
            canvas.clipRect(0,0,width,(height*(if (feature) .78f else .49f)).toInt())
            ambient?.let { canvas.drawBitmap(it, null, area, ambience) }
            super.dispatchDraw(canvas)
            if (feather.shader != null) canvas.drawRect(area,feather)
            canvas.restore()
        } else {
            ambient?.let { canvas.drawBitmap(it, null, area, ambience) }
            super.dispatchDraw(canvas)
        }
        outgoing?.let {
            canvas.save()
            if (banner) canvas.clipRect(0,0,width,(height*(if (feature) .78f else .49f)).toInt())
            canvas.concat(outgoingMatrix)
            it.draw(canvas)
            canvas.restore()
        }
        if (home) mask?.let { canvas.drawBitmap(it, null, area, paint) }
    }
}
