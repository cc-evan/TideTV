package io.opentv.live.appearance

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.ui.Ui
import kotlinx.coroutines.*

internal class GalleryStrip(
    val ui: GalleryUi, private val scope: CoroutineScope,
    private val preview: (Scene) -> Unit, private val apply: (Scene) -> Unit
) : HorizontalScrollView(ui.context) {
    private val album = App.get().album
    private val entries = ui.rail(horizontal = true)
    private val cards = linkedMapOf<String, View>()
    private val marks = mutableMapOf<String, View>()
    private var posters: Job? = null
    private val spacing = ui.dp(if (ui.compact) 10 else 14)
    private val room = resources.configuration.screenWidthDp - 2 * ui.inset
    private val count = when {
        room >= 735 -> 6
        room >= 600 -> 5
        else -> 4
    }
    private val cardWidth = (ui.dp(room) - spacing * (count - 1)) / count
    private val cardHeight = minOf(ui.dp(if (ui.compact) 75 else 96), cardWidth * 11 / 16)

    init {
        isFocusable = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        clipToPadding = true
        clipChildren = false
        val edge = ui.dp(6)
        setPadding(ui.dp(ui.inset)-edge, 0, ui.dp(ui.inset)-edge, 0)
        entries.setPadding(edge, ui.dp(8), edge, ui.dp(10))
        addView(entries, LayoutParams(-2, -2))
    }

    fun focus(key: String) {
        val v = cards[key] ?: cards.values.firstOrNull() ?: return
        v.requestFocus()
        position(v, true)
    }

    private fun position(v: View, immediate: Boolean) {
        post {
            if (!v.isAttachedToWindow || !v.hasFocus()) return@post
            val room = width - paddingLeft - paddingRight
            val x = when {
                v.left - entries.paddingLeft < scrollX -> v.left - entries.paddingLeft
                v.right + entries.paddingRight > scrollX + room -> v.right + entries.paddingRight - room
                else -> scrollX
            }
            if (immediate || album.reduceMotion) scrollTo(x, 0) else smoothScrollTo(x, 0)
        }
    }

    fun mark(key: String) {
        for ((id, view) in marks) {
            view.visibility = if (id == key) VISIBLE else GONE
            cards[id]?.isSelected = id == key
        }
    }

    fun rebuild(scenes: List<Scene>, key: String, above: Int, below: Int) {
        posters?.cancel()
        cards.clear()
        marks.clear()
        entries.removeAllViews()
        val requests = ArrayList<Pair<String, ImageView>>()
        for ((idx, item) in scenes.withIndex()) {
            val card = FrameLayout(context).apply {
                isFocusable = true
                isClickable = true
                contentDescription = item.name + if (item.animated) "，动态" else ""
                id = generateViewId()
                nextFocusUpId = above
                nextFocusDownId = below
                background = ui.shape(0xff272730.toInt(), 11)
                foreground = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), ui.shape(Color.TRANSPARENT, 11).apply {
                        setStroke(Ui.dpi(context, 2.4f), Color.WHITE)
                    })
                    addState(intArrayOf(),ui.shape(Color.TRANSPARENT,11,0x38ffffff))
                }
                Ui.clipRound(this, context, 11f)
            }
            val art = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            card.addView(art, ui.spec(-1, -1))
            if (item.key == Scene.AUTO) {
                art.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xff626074.toInt(),0xff272934.toInt()))
                art.setImageResource(R.drawable.ic_nav_channels)
                art.scaleType = ImageView.ScaleType.FIT_CENTER
                art.setPadding(0, ui.dp(if (ui.compact) 14 else 20), 0, ui.dp(if (ui.compact) 28 else 35))
            } else if (item.key == Scene.SOLID) {
                art.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xff292931.toInt(),0xff0a0a0e.toInt()))
            } else requests.add(item.key to art)
            card.addView(View(context).apply {
                background = ui.gradient(Color.TRANSPARENT,0xc009090c.toInt())
            },ui.spec(-1,cardHeight/2,Gravity.BOTTOM))
            card.addView(ui.txt(item.name, if (ui.compact) 11 else 13, true).apply {
                setPadding(ui.dp(11), 0, ui.dp(6), 0)
            },ui.spec(-1,ui.dp(if (ui.compact) 29 else 33),Gravity.BOTTOM))

            if (item.animated) card.addView(ui.txt(if (item.picture?.type == PictureType.MP4) "视频" else "动态", 10, true).apply {
                gravity = Gravity.CENTER
                background = ui.shape(0xb3101016.toInt(), 7)
            },ui.spec(ui.dp(34),ui.dp(18)).apply { leftMargin=ui.dp(8); topMargin=ui.dp(8) })

            val mark = ImageView(context).apply {
                background = ui.shape(ui.white)
                setImageResource(R.drawable.ic_art_tick)
                setColorFilter(ui.black)
                val p = ui.dp(3)
                setPadding(p,p,p,p)
            }
            card.addView(mark,ui.spec(ui.dp(20),ui.dp(20),Gravity.TOP or Gravity.END).apply {
                rightMargin = ui.dp(8)
                topMargin = ui.dp(8)
            })
            cards[item.key] = card
            marks[item.key] = mark
            card.setOnFocusChangeListener { v, focused ->
                ui.lift(v, focused)
                if (focused) {
                    position(v, false)
                    preview(item)
                }
            }
            card.setOnClickListener {
                if (!card.hasFocus()) card.requestFocusFromTouch()
                preview(item)
                apply(item)
            }
            entries.addView(card,ui.line(cardWidth,cardHeight).apply {
                if (idx > 0) leftMargin = spacing
            })
        }
        mark(key)
        posters = scope.launch {
            for ((id, image) in requests) {
                val bitmap = withContext(Dispatchers.IO) { runCatching { album.poster(id) }.getOrNull() }
                if (bitmap != null) image.setImageBitmap(bitmap)
            }
        }
    }
}
