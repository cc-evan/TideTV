// 2026-12-27 TideTV。播放窗口内的遥控器菜单。
package io.opentv.live.ui

import android.app.Activity
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.opentv.live.R

internal class PlayerMenu(
    activity: Activity,
    title: String,
    options: List<Choice>,
    info: String?,
    private val onDismiss: () -> Unit
) {
    data class Choice(val label: String, @androidx.annotation.DrawableRes val icon: Int, val select: () -> Unit)

    private val root = activity.findViewById<ViewGroup>(android.R.id.content)
    private val shade = FrameLayout(activity)
    private val scroll = ScrollView(activity)
    private val buttons = ArrayList<TextView>()
    private val pageStep = Ui.dpi(activity, 80f)
    private var selected = 0

    init {
        fun dp(value: Int) = Ui.dpi(activity, value.toFloat())
        val short = activity.resources.configuration.screenHeightDp <= 410
        val rowHeight = if (short) 32 else 43
        val margin = dp(if (short) 10 else 22)
        shade.setBackgroundColor(0x89040406.toInt())
        shade.setOnClickListener { dismiss() }
        shade.setPadding(dp(18), margin, dp(18), margin)
        scroll.isFocusable = false
        scroll.clipToOutline = true
        scroll.setBackgroundResource(R.drawable.bg_overlay_panel)
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val inset = dp(if (short) 10 else 16)
            setPadding(dp(12), inset, dp(12), inset)
            isClickable = true
            isFocusable = false
        }
        panel.addView(TextView(activity).apply {
            text = title
            textSize = if (short) 17f else 20f
            setTextColor(activity.getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(14), 0, dp(14), dp(if (short) 6 else 12))
        })
        if (info != null) {
            panel.addView(TextView(activity).apply {
                text = info.trimEnd()
                textSize = 12f
                setTextColor(activity.getColor(R.color.text_primary))
                setPadding(dp(14), 0, dp(14), dp(if (short) 6 else 12))
            })
        }
        options.forEachIndexed { index, option ->
            val button = TextView(activity).apply {
                text = option.label
                textSize = if (short) 14f else 15f
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                val tint = activity.getColorStateList(R.color.row_primary)
                setTextColor(tint)
                val icon = if (option.icon == 0) null else
                    androidx.appcompat.content.res.AppCompatResources.getDrawable(activity, option.icon)?.mutate()
                if (icon != null) {
                    icon.setBounds(0, 0, dp(19), dp(19))
                    icon.setTint(tint.defaultColor)
                    setCompoundDrawablesRelative(icon, null, null, null)
                    compoundDrawablePadding = dp(13)
                }
                setPaddingRelative(dp(14), 0, dp(14), 0)
                setBackgroundResource(R.drawable.bg_row)
                isFocusable = true
                isFocusableInTouchMode = true
                setOnFocusChangeListener { v, focused ->
                    // 部分 Android 6 设备不刷新相对位置的复合图标颜色，直接同步焦点色。
                    icon?.setTint(if (focused) activity.getColor(R.color.focus_label) else tint.defaultColor)
                    if (focused) {
                        selected = index
                        // ScrollView 的默认定位会把圆角紧贴裁剪边界。两端始终留出可见边距。
                        if (options.size > 1) v.post {
                            if (!v.isFocused || !v.isAttachedToWindow) return@post
                            val edge = dp(10)
                            val top = v.top - edge
                            val bottom = v.bottom + edge
                            when {
                                index == 0 -> scroll.scrollTo(0, 0)
                                top < scroll.scrollY -> scroll.scrollTo(0, top)
                                bottom > scroll.scrollY + scroll.height -> scroll.scrollTo(0, bottom - scroll.height)
                            }
                        }
                    }
                }
                setOnClickListener {
                    dismiss()
                    option.select()
                }
            }
            buttons.add(button)
            panel.addView(button, LinearLayout.LayoutParams(-1, dp(rowHeight)).apply { topMargin = dp(if (short) 1 else 2) })
        }
        scroll.addView(panel)
        val width = minOf(activity.resources.displayMetrics.widthPixels - dp(36), dp(if (info == null) 350 else 500))
        shade.addView(scroll, FrameLayout.LayoutParams(width, -2, Gravity.CENTER))
        root.addView(shade, ViewGroup.LayoutParams(-1, -1))
        Ui.enterOverlay(scroll, 0f, 9f)
        buttons.first().requestFocus()
        scroll.post { scroll.scrollTo(0, 0) }
    }

    fun dismiss() {
        root.removeView(shade)
        onDismiss()
    }

    fun handle(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> dismiss()
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val step = if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                if (buttons.size == 1) scroll.smoothScrollBy(0, step * pageStep)
                else buttons.getOrNull(selected + step)?.requestFocus()
            }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER ->
                if (event.repeatCount == 0) buttons[selected].performClick()
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> return false
        }
        return true
    }
}
