package io.opentv.live.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import io.opentv.live.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Ui {

    fun compact(context: Context): Boolean = context.resources.configuration.let {
        it.screenWidthDp < 790 * it.fontScale.coerceIn(1f, 1.35f) || it.screenHeightDp < 420
    }

    fun dp(context: Context, value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)

    fun dpi(context: Context, value: Float): Int = dp(context, value).toInt()

    // UI 时间格式化只在主线程执行，避免频道墙每次绑定都创建格式化器。
    private val timeFormatter = SimpleDateFormat("HH:mm", Locale.CHINA)

    fun hhmm(millis: Long): String {
        val zone = java.util.TimeZone.getDefault()
        if (timeFormatter.timeZone.id != zone.id) timeFormatter.timeZone = zone
        return timeFormatter.format(Date(millis))
    }

    fun dateLabel(millis: Long): String =
        SimpleDateFormat("M月d日 EEE", Locale.CHINA).format(Date(millis))

    fun rounded(color: Int, radius: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = radius
    }

    // 画面与台标保持原色。没有预览时只做克制的冷暖区分。
    private val thumbPalette = arrayOf(
        intArrayOf(0xFF65677B.toInt(), 0xFF252734.toInt()),
        intArrayOf(0xFF555E71.toInt(), 0xFF20242E.toInt()),
        intArrayOf(0xFF816D68.toInt(), 0xFF2A2323.toInt()),
        intArrayOf(0xFF6B6075.toInt(), 0xFF27212F.toInt()),
        intArrayOf(0xFF575961.toInt(), 0xFF212225.toInt()),
        intArrayOf(0xFF646373.toInt(), 0xFF25252F.toInt())
    )

    const val CORNER_DP = 11f

    fun logoBackground(context: Context, name: String): GradientDrawable =
        thumbBackground(context, name)

    fun thumbBackground(context: Context, name: String): GradientDrawable {
        val pair = thumbPalette[(name.hashCode() and Int.MAX_VALUE) % thumbPalette.size]
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, pair).apply {
            cornerRadius = dp(context, CORNER_DP)
        }
    }

    /** 按指定圆角裁切子视图，确保缩略图 / 预览图四角都被切圆 */
    fun clipRound(view: View, context: Context, radius: Float = CORNER_DP) {
        val radiusPx = dp(context, radius)
        view.clipToOutline = true
        view.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        view.invalidateOutline()
    }

    /** 无预览时优先显示易识别的台名或地区名。 */
    private val station = Regex("""(?i)cctv[-\s]?(4k|8k|\d+\+?)""")
    private val spaces = Regex("""\s+""")

    private val trailingChannelNumber = Regex("""\s+\d{3,}$""")
    private val stationType = Regex("""(?:卫视|频道|电视台)$""")

    fun shortName(name: String): String {
        val cctv = station.find(name)
        if (cctv != null) return "C" + cctv.groupValues[1].uppercase(Locale.ROOT)
        val title = displayName(name)
        val clean = title.replace(trailingChannelNumber, "").replace(spaces, "")
        val label = clean.replace(stationType, "").ifBlank { clean }
        // 使用码点边界，避免截断生僻汉字或其他非 BMP 字符。
        val count = label.codePointCount(0, label.length)
        return if (count <= 3) label else label.substring(0, label.offsetByCodePoints(0, 3))
    }

    fun chip(context: Context, label: String): TextView {
        val colors = ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_focused),
                intArrayOf(android.R.attr.state_selected),
                intArrayOf()
            ),
            intArrayOf(context.getColor(R.color.on_accent), context.getColor(R.color.on_selected), context.getColor(R.color.text_primary))
        )
        return TextView(context).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(colors)
            setBackgroundResource(R.drawable.bg_tab)
            isFocusable = true
            isClickable = true
            includeFontPadding = false
            setPadding(dpi(context, 16f), dpi(context, 9f), dpi(context, 16f), dpi(context, 9f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dpi(context, 8f) }
        }
    }

    fun actionButton(context: Context, label: String): TextView =
        TextView(context).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(
                ColorStateList(
                    arrayOf(
                        intArrayOf(android.R.attr.state_focused),
                        intArrayOf()
                    ),
                    intArrayOf(context.getColor(R.color.on_accent), context.getColor(R.color.text_primary))
                )
            )
            setBackgroundResource(R.drawable.bg_player_action)
            isFocusable = true
            isClickable = true
            includeFontPadding = false
            setPadding(dpi(context, 16f), dpi(context, 9f), dpi(context, 16f), dpi(context, 9f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dpi(context, 10f) }
        }

    fun label(context: Context, text: String, size: Float, color: Int): TextView =
        TextView(context).apply {
            this.text = text
            textSize = size
            setTextColor(color)
        }

    fun sectionTitle(context: Context, text: String): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setPadding(dpi(context, 4f), dpi(context, 18f), 0, dpi(context, 8f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

    fun focusScale(view: View, scale: Float = 1.04f, onFocus: (() -> Unit)? = null) {
        // 复用刚失焦的卡片时不能把旧的缩放和阴影带到屏幕另一端。
        view.animate().cancel()
        view.scaleX = if (view.isFocused && !io.opentv.live.App.get().album.reduceMotion) scale else 1f
        view.scaleY = view.scaleX
        val shadow = dp(view.context, if (view.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES) 10f else 5f)
        view.elevation = if (view.isFocused) shadow else 0f
        view.setOnFocusChangeListener { v, active ->
            val target = if (active && !io.opentv.live.App.get().album.reduceMotion) scale else 1f
            v.animate().cancel()
            v.animate().scaleX(target).scaleY(target)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f))
                .setDuration(if (active) 180L else 145L).start()
            v.elevation = if (active) shadow else 0f
            if (active) onFocus?.invoke()
        }
    }

    fun enterOverlay(view: View, offsetX: Float, offsetY: Float) {
        view.animate().cancel()
        if (io.opentv.live.App.get().capacity.limited || io.opentv.live.App.get().album.reduceMotion) return
        view.alpha = .62f
        view.translationX = dp(view.context, offsetX)
        view.translationY = dp(view.context, offsetY)
        view.animate().alpha(1f).translationX(0f).translationY(0f)
            .setDuration(170L).setInterpolator(android.view.animation.DecelerateInterpolator(1.5f)).start()
    }

    fun parseColor(hex: String): Int = Color.parseColor(hex)

    private val resSuffix = Regex("""\s*[（(]?\s*(1080[PIpi]|720[PIpi]|2160[PIpi]|4K|8K|UHD|高清|超高清|标清|HD)\s*[)）]?\s*$""")

    /** 去掉频道名末尾的分辨率后缀，避免卡片里被截断 */
    fun displayName(name: String): String {
        val stripped = name.replace(resSuffix, "").trim()
        return stripped.ifBlank { name }
    }

    /** 分辨率标签，用于和同名不同分辨率的频道区分 */
    fun resolutionTag(name: String): String {
        val m = resSuffix.find(name) ?: return ""
        val raw = m.groupValues[1]
        return when {
            raw.contains("4K", true) || raw.contains("2160", true) -> "4K"
            raw.contains("1080", true) -> "1080P"
            raw.contains("720", true) -> "720P"
            raw.contains("标清", true) -> "标清"
            raw.contains("高清", true) || raw.contains("HD", true) -> "高清"
            else -> raw
        }
    }
}
