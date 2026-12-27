package io.opentv.live.appearance

import android.app.AlertDialog
import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.ScrollView
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.ui.showOnTv

internal class GalleryOptions(val ui: GalleryUi, val changed: () -> Unit) {
    private val context = ui.context
    private val app = App.get()
    private val album = app.album
    private val prefs = app.prefs
    private val compact = ui.compact
    private val panel = ui.rail()
    private val sheet = AlertDialog.Builder(context,R.style.Theme_FreeTV_Dialog)
    private var dialog: AlertDialog? = null
    private val rowHeight = if (compact) 35 else 38
    private val hint = ui.txt("", if (compact) 11 else 12, color = ui.muted, lines = 3)
    private val values = ArrayList<() -> Unit>()

    fun open() {
        val shell = ui.rail().apply {
            clipChildren = true
            background = ui.shape(0xf4202025.toInt(),23,0x39ffffff)
            val pad = ui.dp(13)
            val h = context.resources.configuration.screenHeightDp
            setPadding(pad,pad,pad,pad)
            addView(ui.txt("显示设置", if (compact) 18 else 21, true).apply {
                setPadding(pad,0,pad,0)
            }, ui.line(-1,ui.dp(33)))
            val scroll = ScrollView(context).apply {
                isFocusable = false
                isVerticalScrollBarEnabled = true
                clipChildren = true
                addOnLayoutChangeListener { view,l,t,r,b,_,_,_,_ ->
                    view.clipBounds = android.graphics.Rect(0,0,r-l,b-t)
                }
                addView(panel)
            }
            addView(scroll,ui.line(-1, ui.dp(rowHeight * ((h - 152) / rowHeight).coerceIn(3,10))).apply {
                topMargin = ui.dp(6)
            })
            hint.setPadding(pad,0,pad,0)
            addView(hint,ui.line(-1,ui.dp(if (compact) 57 else 61)))
        }
        option("图片显示", "完整显示可保留竖图。靠左上或右下裁切可调整画面重心。",
            listOf("铺满", "完整显示", "靠左或靠上", "靠右或靠下"), { album.fit }) { album.fit = it }
        option("频道页壁纸", "使用固定壁纸和沉浸式网格时，可把主体移到卡片上方，或在整屏铺开。",
            listOf("顶部主图","全屏铺开"), { if (album.heroArt) 0 else 1 }) { album.heroArt = it == 0 }
        option("背景明暗", "调节首页固定壁纸的遮罩强度。当前预览会同步变化，全屏欣赏保留原图。",
            listOf("明快", "平衡", "柔和"), { album.shade }) { album.shade = it }
        val config = context.resources.configuration
        val wide = ArtPolicy.supportsCarousel(config.screenWidthDp,config.screenHeightDp,app.capacity.limited,compact)
        val layouts = if (wide) listOf(0,ArtPolicy.CAROUSEL,3,4,5,1) else listOf(0,3,4,5,1)
        val layoutHint = if (wide) "横向海报以大图和一排卡片展示频道。左右选台，向上进入分类和搜索。"
            else "屏幕空间或可用内存有限，已收起横向海报。实际列数会根据屏幕宽度调整。"
        option("频道布局", layoutHint, layouts.map {
            when (it) { 0 -> "自动"; ArtPolicy.CAROUSEL -> "横向海报"; 1 -> "大字列表"; else -> "$it 列" }
        }, { layouts.indexOf(if (!prefs.gridMode) 1 else album.columns).coerceAtLeast(0) }) {
            val mode = layouts[it]
            prefs.gridMode = mode != 1
            if (mode == ArtPolicy.CAROUSEL) prefs.cinematic = true
            album.columns = if (prefs.gridMode) mode else 0
        }
        toggle("首页时钟","在首页右上角显示时间。窄屏会自动收起时钟。", { album.showClock }) { album.showClock = it }
        toggle("网格台号","把台号显示在频道名称右侧。关闭后仍可用数字键选台。", { album.numbers }) { album.numbers = it }
        toggle("卡片节目名","在网格封面上显示当前节目。大字列表和上方的节目介绍不受影响。",
            { album.programs }) { album.programs = it }
        toggle("减少动态","让动图和短片保持静止，暂停首页与相框的轮播，关闭卡片缩放。",
            { album.reduceMotion }) { album.reduceMotion = it }
        option("相框轮播","全屏欣赏中按上下键也可更改。个人照片和内置风景各自轮播。",
            listOf("关闭","15 秒","30 秒","1 分钟","5 分钟"),
            { intervals.indexOf(album.frameSeconds) }) { album.frameSeconds = intervals[it] }
        option("相框时钟","全屏欣赏时，菜单键换样式，确认键隐藏或显示时钟。时钟会定时换角落。",
            listOf("简约","玻璃","大字"), { album.clockStyle }) { album.clockStyle = it }
        option("首页壁纸轮播","选用个人壁纸时轮播整个个人相册。内置风景单独轮播。跟随频道、纯色或减少动态时暂停。",
            listOf("关闭","30 秒","1 分钟","5 分钟","15 分钟"),
            { wallIntervals.indexOf(album.wallSeconds) }) { album.wallSeconds = wallIntervals[it] }
        row("恢复显示默认", "恢复跟随频道、自动网格及默认的显示选项。保留相册、频道封面和深浅色偏好。",
            { "恢复" }) {
            AlertDialog.Builder(context,R.style.Theme_FreeTV_Dialog).setTitle("恢复显示默认？")
                .setMessage("相册中的图片和已设置的频道封面会保留。")
                .setNegativeButton("取消",null).setPositiveButton("恢复") { _,_ ->
                    album.restoreDisplay()
                    prefs.gridMode = true
                    prefs.cinematic = true
                    values.forEach { it() }
                    changed()
                    dialog?.dismiss()
                }.showOnTv()
        }
        val box = sheet.setView(shell).create()
        dialog = box
        box.showOnTv()
        box.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(.28f)
            setGravity(Gravity.CENTER_VERTICAL or Gravity.END)
            attributes = attributes.apply { x = ui.dp(if (compact) 15 else 26) }
            setLayout(ui.dp(if (compact) 299 else 347),-2)
        }
        panel.getChildAt(0).requestFocus()
    }

    private fun toggle(title: String, tip: String, read: () -> Boolean, write: (Boolean) -> Unit) {
        option(title,tip,listOf("关闭","开启"),{ if (read()) 1 else 0 }) { write(it == 1) }
    }

    private fun option(title: String, tip: String, choices: List<String>, read: () -> Int, write: (Int) -> Unit) {
        row(title,tip,{ choices[read()] }) { step ->
            write(ArtPolicy.nextIndex(read(), step, choices.size))
            values.forEach { it() }
            changed()
        }
    }

    private fun row(title: String, tip: String, value: () -> String, move: (Int) -> Unit) {
        val holder = ui.rail(true)
        val name = ui.txt(title, if (compact) 12 else 14)
        val state = ui.txt("", if (compact) 12 else 13)
        holder.apply {
            isFocusable = true
            isClickable = true
            background = ui.plate(14, Color.TRANSPARENT)
            setPadding(ui.dp(13),0,ui.dp(13),0)
            addView(name,ui.line(0,-2,1f))
            addView(state,ui.line(-2,-2))
            setOnClickListener { move(1) }
            setOnKeyListener { _,code,event ->
                if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT)
                    return@setOnKeyListener false
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    move(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
                }
                true
            }
            setOnFocusChangeListener { v, focus ->
                name.setTextColor(if (focus) ui.black else ui.white)
                state.setTextColor(if (focus) ui.black else ui.muted)
                if (focus) {
                    hint.text = tip
                    v.post {
                        if (v.isFocused) v.requestRectangleOnScreen(android.graphics.Rect(0,0,v.width,v.height),true)
                    }
                }
            }
        }
        values.add { state.text = if (value()=="恢复") "恢复  ›" else "‹   " + value() + "   ›" }
        values.last().invoke()
        name.setTextColor(ui.white)
        state.setTextColor(ui.muted)
        panel.addView(holder,ui.line(-1,ui.dp(rowHeight)))
        if (panel.childCount == 1) hint.text = tip
    }

    companion object {
        val intervals = listOf(0,15,30,60,300)
        private val wallIntervals = listOf(0,30,60,300,900)
    }
}
