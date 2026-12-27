package io.opentv.live.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.opentv.live.R
import io.opentv.live.appearance.GalleryActivity

/** Answers follow the focus so exploring a topic never opens a second modal window. */
internal class HelpPanel(private val context: Context, private val sources: () -> Unit) {
    enum class Route { SOURCES, GALLERY, SETTINGS }
    data class Topic(val title: String, val description: String, val icon: Int, val destination: Route = Route.SETTINGS)

    private val short = Ui.compact(context)
    private val config = context.resources.configuration
    private fun dp(n: Int) = Ui.dpi(context,n.toFloat())
    private fun layout(w: Int,h: Int,weight: Float=0f) = LinearLayout.LayoutParams(w,h,weight)
    private fun stack() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun label(size: Int, bold: Boolean = false) = TextView(context).apply {
        textSize = size.toFloat()
        includeFontPadding = false
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setTextColor(context.getColor(if (bold) R.color.text_primary else R.color.text_secondary))
    }

    fun show(topics: List<Topic>) {
        val width = (config.screenWidthDp * .887f).toInt().coerceAtMost(920)
        val height = (config.screenHeightDp * .844f).toInt().coerceAtMost(510)
        val edge = if (short) 13 else 22
        val gap = if (short) 12 else 23
        val row = if (short) 35 else 42
        val shell = stack().apply {
            setPadding(dp(edge),dp(edge),dp(edge),dp(edge))
            background = Ui.rounded(context.getColor(R.color.panel),dp(22).toFloat())
        }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val heading = label(if (short) 17 else 23,true).apply { setText(R.string.tide_help) }
        val indicator = label(if (short) 11 else 14)
        header.addView(heading,layout(0,-2,1f))
        header.addView(indicator,layout(-2,-2))
        shell.addView(header,layout(-1,dp(if (short) 26 else 34)))
        val panes = LinearLayout(context)
        shell.addView(panes,layout(-1,0,1f).apply { topMargin=dp(gap) })
        val rows = stack()
        val rowGap = dp(if (short) 2 else 5)
        val area = dp(height) - dp(edge)*2 - dp(gap) - dp(if (short) 26 else 34)
        val visibleCount = ((area + rowGap)/(dp(row)+rowGap)).coerceIn(3,topics.size)
        val pitch = (area + rowGap)/visibleCount
        val scroll = ScrollView(context).apply {
            isFocusable = false
            isSmoothScrollingEnabled = false
            setFadingEdgeLength(0)
            isVerticalScrollBarEnabled = true
            addView(rows)
        }
        panes.addView(scroll,layout(0,visibleCount*pitch-rowGap,.43f))
        val answer = stack().apply {
            background = Ui.rounded(context.getColor(R.color.soft),dp(18).toFloat())
            setPadding(dp(edge),dp(edge),dp(edge),dp(edge))
        }
        panes.addView(answer,layout(0,-1,.57f).apply { leftMargin=dp(gap) })
        val icon = ImageView(context).apply { setColorFilter(context.getColor(R.color.text_primary)) }
        val diameter = dp(if (short) 24 else 38)
        answer.addView(icon,layout(diameter,diameter))
        val title = label(if (short) 16 else 21,true)
        val body = label(if (short) 12 else 15).apply {
            setLineSpacing(dp(if (short) 3 else 6).toFloat(),1f)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val content = stack()
        content.addView(title,layout(-1,-2))
        content.addView(body,layout(-1,-2).apply { topMargin=dp(if (short) 7 else 12) })
        val page = ScrollView(context).apply { isFocusable=false; addView(content) }
        answer.addView(page,layout(-1,0,1f).apply { topMargin=dp(gap); bottomMargin=dp(5) })
        val go = Ui.chip(context,"").apply {
            id = View.generateViewId()
            textSize = if (short) 12f else 14f
            setPadding(dp(16),0,dp(16),0)
        }
        answer.addView(go,layout(-2,dp(row)))
        val dialog = AlertDialog.Builder(context,R.style.Theme_FreeTV_Dialog).setView(shell).create()
        var selected = 0
        fun select(index: Int) {
            selected = index
            val topic = topics[index]
            icon.setImageResource(topic.icon)
            indicator.text = context.getString(R.string.help_progress,index+1,topics.size)
            title.text = topic.title
            body.text = topic.description
            page.scrollTo(0,0)
            go.setText(when (topic.destination) {
                Route.SOURCES -> R.string.help_sources
                Route.GALLERY -> R.string.gallery_name
                Route.SETTINGS -> R.string.help_back
            })
            go.nextFocusLeftId = rows.getChildAt(index).id
            for (i in topics.indices) rows.getChildAt(i)?.isSelected = i == index
            rows.post {
                if (index == selected) {
                    val first = (scroll.scrollY + pitch/2) / pitch
                    val from = first.coerceIn((index-visibleCount+1).coerceAtLeast(0),index)
                    scroll.scrollTo(0,from*pitch)
                }
            }
        }
        fun open() {
            dialog.dismiss()
            when (topics[selected].destination) {
                Route.SOURCES -> sources()
                Route.GALLERY -> GalleryActivity.show(context)
                Route.SETTINGS -> Unit
            }
        }
        go.setOnClickListener { open() }
        go.setOnKeyListener { _,code,event ->
            if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN) page.smoothScrollBy(0,dp(if (code == KeyEvent.KEYCODE_DPAD_DOWN) 55 else -55))
            true
        }
        for ((index,topic) in topics.withIndex()) {
            val entry = Ui.chip(context,topic.title).apply {
                id = View.generateViewId()
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(if (short) 11 else 17),0,dp(7),0)
                background = android.graphics.drawable.StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused),Ui.rounded(context.getColor(R.color.accent),dp(15).toFloat()))
                    addState(intArrayOf(android.R.attr.state_selected),Ui.rounded(context.getColor(R.color.selected),dp(15).toFloat()))
                    addState(intArrayOf(),android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                }
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                textSize = if (short) 12f else 14f
                nextFocusRightId = go.id
                setOnFocusChangeListener { _,focus -> if (focus) select(index) }
                setOnClickListener {
                    if (selected != index || !isFocused) {
                        requestFocusFromTouch()
                        select(index)
                    } else go.requestFocus()
                }
            }
            rows.addView(entry,layout(-1,pitch-rowGap).apply {
                if (index != 0) topMargin=rowGap
                rightMargin=dp(6)
            })
        }
        select(0)
        dialog.showOnTv()
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(dp(width),dp(height))
            setDimAmount(.6f)
        }
        rows.getChildAt(0).requestFocus()
    }
}
