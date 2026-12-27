// TideTV 2026-12-27。整行接收焦点，指示器不产生额外的遥控器停靠位置。
package io.opentv.live.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import io.opentv.live.R

internal class SettingSwitch(context: Context) : View(context) {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator? = null
    private var position = 0f

    fun update(enabled: Boolean, animate: Boolean) {
        contentDescription = context.getString(if (enabled) R.string.toggle_on else R.string.toggle_off)
        val end = if (enabled) 1f else 0f
        animator?.cancel()
        if (animate && isAttachedToWindow) {
            animator = ValueAnimator.ofFloat(position, end).apply {
                duration = 165
                interpolator = DecelerateInterpolator()
                addUpdateListener { position = it.animatedValue as Float; invalidate() }
                start()
            }
        } else {
            position = end
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        brush.color = ColorUtils.blendARGB(context.getColor(R.color.toggle_off), context.getColor(R.color.toggle_on), position)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, brush)
        brush.color = Color.WHITE
        canvas.drawCircle(r + (width - height) * position, r, r - Ui.dp(context, 2f), brush)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
