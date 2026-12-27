// 2026-12-27 TideTV：基于 Bolt IPTV 节目单，改为按行绘制可见时段、共享时间窗口和焦点。
package io.opentv.live.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.data.Channel
import io.opentv.live.data.Program
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

class EpgView(context: Context) : LinearLayout(context) {
    var onPlay: ((Channel) -> Unit)? = null
    var onRefreshRequest: (() -> Unit)? = null

    private val epg = App.get().epg
    private val repo = App.get().channels
    private val timeline: RecyclerView
    private val status: TextView
    private val dayChips: LinearLayout
    private val groupChips: LinearLayout
    private val emptyView: TextView
    private var dayOffset = 0
    private var group: String? = null
    private var groupNames = emptyList<String?>()
    private var rows: List<Channel> = emptyList()
    private val adapter = RowAdapter()
    private var window = dayWindow(0)
    private var displayedUpdate = 0L

    private val unit = resources.displayMetrics.density
    private val labelWidth = 174f * unit
    private val pixelsPerMs = 3.6f * unit / 60_000f
    private val accent = context.getColor(R.color.accent)
    private val primary = context.getColor(R.color.text_primary)
    private val secondary = context.getColor(R.color.text_secondary)
    private val panel = context.getColor(R.color.guide_cell)
    private val liveTint = context.getColor(R.color.guide_active)
    private val focusedText = if (ColorUtils.calculateLuminance(accent) < 0.36) 0xffffffff.toInt() else 0xff101419.toInt()
    private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val labels = HashMap<Long, String>()

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_epg, this, true)
        timeline = findViewById(R.id.timeline)
        status = findViewById(R.id.epgStatus)
        dayChips = findViewById(R.id.dayChips)
        groupChips = findViewById(R.id.groupChips)
        emptyView = findViewById(R.id.epgEmpty)
        val compact = Ui.compact(context)
        val refreshButton = findViewById<TextView>(R.id.btnRefreshEpg)
        if (compact) {
            findViewById<TextView>(R.id.guideHeading).textSize = 21f
            (dayChips.parent as View).layoutParams.height = Ui.dpi(context, 62f)
            refreshButton.setText(R.string.refresh)
            refreshButton.setPadding(Ui.dpi(context, 10f), 0, Ui.dpi(context, 10f), 0)
            (refreshButton.layoutParams as LayoutParams).marginStart = Ui.dpi(context, 4f)
        }
        refreshButton.setOnClickListener { onRefreshRequest?.invoke() }

        timeline.layoutManager = LinearLayoutManager(context)
        timeline.adapter = adapter
        timeline.itemAnimator = null
        timeline.clipToPadding = false
        timeline.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            window.resize(((r - l - labelWidth) / pixelsPerMs).toLong())
        }

        listOf("今天", "明天", "后天", "+3", "+4", "+5", "+6").forEachIndexed { index, title ->
            dayChips.addView(Ui.chip(context, title).apply {
                if (compact) {
                    val inset = Ui.dpi(context, 7f)
                    setPadding(inset, paddingTop, inset, paddingBottom)
                    (layoutParams as LayoutParams).marginEnd = Ui.dpi(context, 4f)
                }
                isSelected = index == dayOffset
                setOnClickListener {
                    dayChips.getChildAt(dayOffset).isSelected = false
                    dayOffset = index
                    isSelected = true
                    selectDay()
                }
            })
        }
    }

    private fun buildGroupChips() {
        val choices = listOf<String?>(null) + repo.groups
        if (groupNames == choices) return
        val hadFocus = groupChips.hasFocus()
        val previous = groupChips.focusedChild?.let { groupNames.getOrNull(groupChips.indexOfChild(it)) }
        groupNames = choices
        groupChips.removeAllViews()
        if (group !in choices) group = null
        if (choices.size > 14) {
            // 数千个分组时用虚拟列表取代数千个常驻的文本控件。
            val selector = Ui.chip(context, group ?: "全部频道 · 选择分类")
            selector.setOnClickListener {
                android.app.AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
                    .setTitle("节目单分类")
                    .setSingleChoiceItems(choices.map { it ?: "全部频道" }.toTypedArray(),
                        choices.indexOf(group)) { dialog, index ->
                        group = choices[index]
                        selector.text = group ?: "全部频道 · 选择分类"
                        refresh()
                        dialog.dismiss()
                    }
                    .setNegativeButton("取消", null).showOnTv()
            }
            groupChips.addView(selector)
            if (hadFocus) selector.requestFocus()
            return
        }
        choices.forEach { choice ->
            groupChips.addView(Ui.chip(context, choice ?: "全部频道").apply {
                isSelected = choice == group
                setOnClickListener {
                    group = choice
                    for (i in choices.indices) groupChips.getChildAt(i).isSelected = choices[i] == group
                    refresh()
                }
            })
        }
        if (hadFocus) {
            val target = if (previous in choices) previous else group
            groupChips.getChildAt(choices.indexOf(target)).requestFocus()
        }
    }

    fun onShow() {
        buildGroupChips()
        if (dayWindow(dayOffset).start != window.start ||
            dayOffset == 0 && System.currentTimeMillis() !in window.left until window.right
        ) selectDay()
        refresh()
        val last = repo.sessionLast.ifEmpty { App.get().prefs.lastChannelId }
        val index = rows.indexOfFirst { it.id == last }
        if (index >= 0) {
            // 首屏已能容纳的频道无需滚动，避免把前几行裁成半行。
            val count = ((timeline.height - timeline.paddingBottom) / (76 * unit)).toInt().coerceAtLeast(4)
            val top = if (index < count) 0 else index - 1
            (timeline.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(top, 0)
        }
    }

    fun onChannelsChanged() {
        if (!isShown) return
        buildGroupChips()
        refresh()
    }

    fun onEpgUpdated() {
        if (!isShown) return
        // MainActivity 的整分时钟也调用此方法；内容没变时不重绑行。
        if (epg.updatedAt != displayedUpdate) refresh()
        else if (isShown) refreshNowLine()
    }

    fun refreshNowLine() {
        if (dayWindow(dayOffset).start != window.start) selectDay() else redraw()
    }

    fun refresh() {
        displayedUpdate = epg.updatedAt
        val next = repo.channelsIn(group, false, "")
        val previousSize = rows.size
        rows = next
        // The guide can change for every row at once. Preserve the visible row views
        // and only insert/remove the changed tail, even when switching large groups.
        val shared = minOf(previousSize,rows.size)
        if (previousSize > shared) adapter.notifyItemRangeRemoved(shared,previousSize-shared)
        if (rows.size > shared) adapter.notifyItemRangeInserted(shared,rows.size-shared)
        if (shared > 0) adapter.notifyItemRangeChanged(0,shared,"guide")
        val visible = (repo.inDemo || epg.hasData) && rows.isNotEmpty()
        findViewById<TextView>(R.id.btnRefreshEpg).visibility = if (repo.inDemo) View.GONE else View.VISIBLE
        timeline.visibility = if (visible) View.VISIBLE else View.GONE
        emptyView.visibility = if (visible) View.GONE else View.VISIBLE
        status.text = when {
            repo.inDemo -> "离线体验 · 示例节目单"
            visible -> "${rows.size} 个频道 · 更新于 ${Ui.hhmm(epg.updatedAt)}"
            epg.hasData -> "当前分组没有频道"
            App.get().prefs.epgUrl.isBlank() -> "未配置节目单地址"
            else -> "节目单尚未加载"
        }
        emptyView.text = when {
            epg.hasData -> "请先添加播放源或切换频道分组"
            App.get().prefs.epgUrl.isBlank() -> "在「设置」里填写 XMLTV 地址，或导入带节目单的订阅源。"
            else -> "暂时没有节目数据，请检查地址后刷新节目单。"
        }
    }

    private fun dayWindow(offset: Int): GuideWindow {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, offset)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        return GuideWindow(start, cal.timeInMillis, if (offset == 0) System.currentTimeMillis() else start)
    }

    private fun selectDay() {
        window = dayWindow(dayOffset)
        window.resize(((timeline.width - labelWidth) / pixelsPerMs).toLong())
        clock.timeZone = TimeZone.getDefault()
        labels.clear()
        adapter.notifyItemRangeChanged(0, rows.size, "day")
    }

    private fun redraw() {
        for (i in 0 until timeline.childCount) timeline.getChildAt(i).invalidate()
    }

    private inner class RowAdapter : RecyclerView.Adapter<RowAdapter.Holder>() {
        inner class Holder(val view: ProgramRow) : RecyclerView.ViewHolder(view)
        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = Holder(ProgramRow(parent.context))
        override fun onBindViewHolder(holder: Holder, position: Int) = holder.view.bind(rows[position])
    }

    /** 每行只有一个焦点，跨频道移动时保持同一时刻。整天的节目不再各自创建 View。 */
    private inner class ProgramRow(context: Context) : View(context) {
        private lateinit var channel: Channel
        private var programs = emptyList<Program>()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var lastX = 0f
        private var dragging = false

        init {
            layoutParams = RecyclerView.LayoutParams(-1, (76 * unit).toInt())
            isFocusable = true
            setOnClickListener { onPlay?.invoke(channel) }
        }

        fun bind(item: Channel) {
            channel = item
            programs = if (repo.inDemo) epg.programsForDay(item, dayOffset)
                else epg.programsFor(item).filter { it.stop > window.start && it.start < window.end }
            describe()
            invalidate()
        }

        private fun describe() {
            val current = programs.getOrNull(window.position(programs))
            contentDescription = if (current == null) channel.name else "${channel.name}  ${time(current.start)}  ${current.title}"
        }

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            if (gainFocus) describe()
            invalidate()
        }

        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                window.move(programs, keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                describe()
                redraw()
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = false
                    lastX = event.x
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = lastX - event.x
                    if (dragging || abs(dx) > touchSlop) {
                        parent.requestDisallowInterceptTouchEvent(true)
                        dragging = true
                        window.drag((dx / pixelsPerMs).toLong())
                        lastX = event.x
                        redraw()
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) performClick()
            }
            return true
        }

        private fun time(start: Long): String = labels.getOrPut(start) { clock.format(Date(start)) }

        override fun onDraw(canvas: Canvas) {
            val y = height / 2f
            val selected = if (isFocused) window.position(programs) else -1
            if (isFocused) {
                paint.color = if (selected < 0) accent else liveTint
                canvas.drawRoundRect(10 * unit, 3 * unit, labelWidth - 5 * unit, height - 3 * unit, 9 * unit, 9 * unit, paint)
            }
            drawLabel(canvas, channel.name, 22 * unit, y + 5 * unit, labelWidth - 34 * unit,
                if (isFocused && selected < 0) focusedText else primary, 14f, true)
            if (programs.isEmpty()) {
                drawLabel(canvas, "暂无节目信息", labelWidth + 12 * unit, y + 4 * unit, width - labelWidth, secondary, 13f)
                return
            }
            val now = System.currentTimeMillis()
            val hit = programs.binarySearchBy(window.left) { it.start }
            var index = if (hit >= 0) hit else maxOf(0, -hit - 2)
            while (index < programs.size) {
                val p = programs[index]
                if (p.start >= window.right) break
                if (p.stop > window.left) {
                    val x = maxOf(labelWidth, labelWidth + (p.start - window.left) * pixelsPerMs)
                    val end = minOf(width.toFloat(), labelWidth + (p.stop - window.left) * pixelsPerMs) - 3 * unit
                    if (end > x) drawBlock(canvas, p, x, end, selected == index, now)
                }
                index++
            }
        }

        private fun drawBlock(canvas: Canvas, p: Program, x: Float, end: Float, focused: Boolean, now: Long) {
            val live = p.start <= now && now < p.stop
            paint.color = when {
                focused -> accent
                live -> liveTint
                else -> panel
            }
            canvas.drawRoundRect(x, 3 * unit, end, height - 3 * unit, 9 * unit, 9 * unit, paint)
            if (live && end - x > 24 * unit) {
                val playhead = labelWidth + (now - window.left) * pixelsPerMs
                val left = x + 9 * unit
                val right = end - 9 * unit
                val progress = playhead.coerceIn(left, right)
                val y = height - 10 * unit
                paint.color = if (focused) ColorUtils.setAlphaComponent(focusedText, 64) else context.getColor(R.color.track)
                canvas.drawRoundRect(left, y, right, y + 2 * unit, unit, unit, paint)
                paint.color = if (focused) focusedText else accent
                canvas.drawRoundRect(left, y, progress, y + 2 * unit, unit, unit, paint)
                canvas.drawCircle(progress, y + unit, 2.5f * unit, paint)
            }
            val space = end - x - 18 * unit
            if (space <= 0f) return
            val inset = x + 9 * unit
            drawLabel(canvas, time(p.start), inset, 28 * unit, space, if (focused) focusedText else secondary, 12f)
            drawLabel(canvas, p.title, inset, 53 * unit, space, if (focused) focusedText else primary, 14f, live || focused)
        }

        private fun drawLabel(canvas: Canvas, text: String, x: Float, y: Float, maxWidth: Float, color: Int, size: Float, bold: Boolean = false) {
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.color = color
            paint.textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)
            if (paint.measureText(text) <= maxWidth) {
                canvas.drawText(text, x, y, paint)
            } else {
                val available = maxWidth - paint.measureText("…")
                if (available < 0) return
                val count = paint.breakText(text, true, available, null)
                canvas.drawText(text, 0, count, x, y, paint)
                canvas.drawText("…", x + paint.measureText(text, 0, count), y, paint)
            }
        }
    }
}
