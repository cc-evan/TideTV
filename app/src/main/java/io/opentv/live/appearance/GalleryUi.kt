package io.opentv.live.appearance

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import io.opentv.live.App
import io.opentv.live.ui.Ui

/** The editing controls always sit on top of a dark scrim, including in daytime mode. */
internal class GalleryUi(val context: Context) {
    val compact = Ui.compact(context)
    val white = Color.rgb(251, 251, 253)
    val muted = Color.rgb(210, 210, 218)
    val black = Color.rgb(16, 16, 20)
    val inset = if (compact) 28 else 43
    val height = if (compact) 36 else 42

    fun dp(n: Int) = Ui.dpi(context, n.toFloat())
    fun spec(w: Int, h: Int, g: Int = Gravity.START or Gravity.TOP) = FrameLayout.LayoutParams(w, h, g)
    fun line(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    fun shape(color: Int, radius: Int = 32, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1).coerceAtLeast(1), stroke)
    }
    fun gradient(vararg stops: Int) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, stops)
    fun states(focused: Int, normal: Int) = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
        intArrayOf(focused, focused, normal)
    )
    fun plate(radius: Int, fill: Int): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), shape(white, radius))
        addState(intArrayOf(android.R.attr.state_pressed), shape(white, radius))
        addState(intArrayOf(), shape(fill, radius, if (fill == Color.TRANSPARENT) null else 0x24ffffff))
    }
    fun txt(copy: String, size: Int, bold: Boolean = false, color: Int = white, lines: Int = 1) =
        TextView(context).apply {
            text = copy
            textSize = size.toFloat()
            includeFontPadding = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
            if (lines > 1) setLineSpacing(dp(4).toFloat(), 1f)
        }

    fun button(copy: String, icon: Int = 0, small: Boolean = false, click: () -> Unit): TextView {
        val iconSize = dp(if (compact) 16 else 18)
        val image = if (icon != 0) AppCompatResources.getDrawable(context, icon)?.mutate() else null
        image?.setBounds(0, 0, iconSize, iconSize)
        image?.setTint(white)
        return txt(copy, if (compact) 12 else 14, true).apply {
            id = View.generateViewId()
            isFocusable = true
            isFocusableInTouchMode = false
            gravity = Gravity.CENTER
            val horizontal = if (small) 0 else dp(if (compact) 11 else 18)
            setPadding(horizontal, 0, horizontal, 0)
            background = plate(32, 0xb435353d.toInt())
            setTextColor(states(black, white))
            if (image != null) {
                setCompoundDrawablesRelative(image, null, null, null)
                compoundDrawablePadding = if (small) 0 else dp(if (compact) 5 else 8)
                if (small) setPaddingRelative((dp(this@GalleryUi.height)-iconSize)/2,0,0,0)
            }
            setOnClickListener { click() }
            setOnFocusChangeListener { v, yes ->
                image?.setTint(if (yes) black else white)
                lift(v, yes, 1.035f)
            }
        }
    }

    fun lift(v: View, yes: Boolean, factor: Float = 1.055f) {
        v.animate().cancel()
        val scale = if (yes && !App.get().album.reduceMotion) factor else 1f
        if (App.get().album.reduceMotion) {
            v.scaleX = scale
            v.scaleY = scale
        } else v.animate().scaleX(scale).scaleY(scale).setDuration(if (yes) 170 else 125)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.4f)).start()
        v.elevation = if (yes) dp(6).toFloat() else 0f
    }

    fun rail(horizontal: Boolean = false) = LinearLayout(context).apply {
        orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        clipToPadding = false
        clipChildren = false
        gravity = if (horizontal) Gravity.CENTER_VERTICAL else Gravity.START
    }
}
