package io.opentv.live.appearance

import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextClock
import io.opentv.live.App
import kotlin.math.abs

/** Full-screen viewing is separate from choosing a background. Personal and stock albums never mix. */
internal class PhotoFrame(
    val ui: GalleryUi, private val present: (Scene) -> Unit, private val exit: (Scene) -> Unit
) : FrameLayout(ui.context) {
    private val album = App.get().album
    private val main = Handler(Looper.getMainLooper())
    private val clockGroup = ui.rail()
    private val guide = ui.txt("", if (ui.compact) 11 else 13, true, lines = 2)
    private var scenes: List<Scene> = emptyList()
    private var index = 0
    private var active = false
    private var downX = 0f
    private var downY = 0f
    private val advance = Runnable { if (active && visible) step(1, false) }
    private val hide = Runnable {
        if (album.reduceMotion) guide.alpha = 0f else guide.animate().alpha(0f).setDuration(340).start()
    }
    private val shift = object : Runnable {
        override fun run() {
            if (!visible || !active) return
            val corner = ((System.currentTimeMillis() / 120000) % 4).toInt()
            clockGroup.layoutParams = (clockGroup.layoutParams as LayoutParams).apply {
                gravity = (if (corner < 2) Gravity.START else Gravity.END) or
                    (if (corner % 2 == 0) Gravity.TOP else Gravity.BOTTOM)
            }
            main.postDelayed(this,120000)
        }
    }
    val visible get() = visibility == VISIBLE
    private val interval get() = if (album.reduceMotion || scenes.size < 2) 0 else album.frameSeconds

    init {
        visibility = GONE
        isClickable = true
        isFocusable = true
        setOnClickListener { toggle() }
        val inset = ui.dp(ui.inset)
        setPadding(inset,ui.dp(28),inset,ui.dp(28))
        addView(clockGroup, ui.spec(-2,-2))
        val pad = ui.dp(16)
        guide.gravity = Gravity.CENTER
        guide.setPadding(pad,ui.dp(9),pad,ui.dp(9))
        guide.background = ui.shape(0xb7101015.toInt(),18,0x26ffffff)
        addView(guide,ui.spec(-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    private fun drawClock() {
        val style = album.clockStyle
        val compact = ui.compact
        val glass = style == 1
        val large = style == 2
        val hour = when {
            large -> if (compact) 66 else 96
            glass -> if (compact) 34 else 47
            else -> if (compact) 42 else 63
        }
        val inset = if (glass) ui.dp(if (compact) 13 else 19) else 0
        clockGroup.setPadding(inset,inset*2/3,inset,inset*2/3)
        clockGroup.background = if (glass) ui.shape(0x7e13151d,22,0x44ffffff) else null
        clockGroup.removeAllViews()
        fun clock(pattern: String, size: Int, number: Boolean) = TextClock(context).apply {
            format12Hour = pattern
            format24Hour = pattern
            textSize = size.toFloat()
            setSingleLine(true)
            typeface = Typeface.create(if (large && number) "sans-serif-light" else if (glass) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
            if (number) letterSpacing = if (large) -.058f else -.025f
            includeFontPadding = false
            setTextColor(Color.WHITE)
            setShadowLayer(ui.dp(if (glass) 5 else 14).toFloat(),0f,1f,0xc0000000.toInt())
        }
        val time = clock("HH:mm",hour,true)
        val day = clock(if (glass || large) "yyyy年M月d日" else "M月d日",
            if (compact) 13 else if (glass) 15 else 18,false)
        if (large) clockGroup.addView(day)
        clockGroup.addView(time)
        if (!large) clockGroup.addView(day)
        clockGroup.visibility = if (album.frameClock) VISIBLE else GONE
    }

    fun open(selection: Scene) {
        scenes = album.sequence(selection)
        index = scenes.indexOfFirst { it.key == selection.key }.coerceAtLeast(0)
        visibility = VISIBLE
        requestFocus()
        drawClock()
        clockGroup.layoutParams = (clockGroup.layoutParams as LayoutParams).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        present(scenes[index])
        hint()
        setActive(true)
    }

    fun close() {
        setActive(false)
        guide.animate().cancel()
        main.removeCallbacks(hide)
        visibility = GONE
        exit(scenes[index])
    }

    fun setActive(enabled: Boolean) {
        active = enabled && visible
        main.removeCallbacks(shift)
        if (active) main.postDelayed(shift, 120000)
        schedule()
    }

    private fun schedule() {
        main.removeCallbacks(advance)
        keepScreenOn = active && interval > 0
        if (keepScreenOn) main.postDelayed(advance, interval * 1000L)
    }

    private fun step(delta: Int, manual: Boolean) {
        index = ArtPolicy.nextIndex(index,delta,scenes.size)
        present(scenes[index])
        if (manual) hint()
        schedule()
    }

    private fun hint() {
        val policy = when {
            album.reduceMotion -> "已减少动态"
            scenes.size < 2 -> "相册只有一项"
            interval == 0 -> "上下开启轮播"
            else -> "上下调整轮播 · " + if (interval>=60) "${interval/60} 分钟" else "$interval 秒"
        }
        val nearBottom = (clockGroup.layoutParams as LayoutParams).gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.BOTTOM
        guide.layoutParams = (guide.layoutParams as LayoutParams).apply {
            gravity = Gravity.CENTER_HORIZONTAL or (if (nearBottom) Gravity.TOP else Gravity.BOTTOM)
        }
        guide.text = context.getString(io.opentv.live.R.string.frame_keys,policy)
        main.removeCallbacks(hide)
        guide.animate().cancel()
        guide.alpha = 1f
        main.postDelayed(hide, 3650)
    }

    private fun toggle() {
        album.frameClock = !album.frameClock
        clockGroup.visibility = if (album.frameClock) VISIBLE else GONE
        hint()
    }

    private fun interval(delta: Int) {
        if (!album.reduceMotion && scenes.size >= 2) {
            val choices = GalleryOptions.intervals
            album.frameSeconds = choices[ArtPolicy.nextIndex(choices.indexOf(album.frameSeconds), delta, choices.size)]
        }
        schedule()
        hint()
    }

    fun handle(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code !in keys) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> step(1,true)
                KeyEvent.KEYCODE_DPAD_LEFT -> step(-1,true)
                KeyEvent.KEYCODE_MENU -> {
                    album.frameClock = true
                    album.clockStyle = (album.clockStyle + 1) % 3
                    drawClock()
                    hint()
                }
                KeyEvent.KEYCODE_DPAD_UP -> interval(1)
                KeyEvent.KEYCODE_DPAD_DOWN -> interval(-1)
                KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE -> close()
                else -> toggle()
            }
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { downX = event.x; downY = event.y }
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val dx = event.x - downX
            val dy = event.y - downY
            when {
                abs(dx) > ui.dp(36) && abs(dx) > abs(dy) -> step(if (dx < 0) 1 else -1,true)
                abs(dy) > ui.dp(36) -> interval(if (dy < 0) 1 else -1)
                else -> performClick()
            }
        }
        return true
    }

    override fun performClick() = super.performClick()

    override fun onDetachedFromWindow() {
        main.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }
    companion object {
        private val keys = setOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    }
}
