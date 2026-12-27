// Modified by TideTV contributors on 2026-12-27. GPL-3.0. See NOTICE.
package io.opentv.live.ui

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import io.opentv.live.App
import io.opentv.live.BuildConfig
import io.opentv.live.R

/**
 * 设置页：左侧操作指引，右侧分组卡片列表。
 */
class SettingsView(context: Context) : LinearLayout(context) {

    var onChanged: (() -> Unit)? = null
    var onOpenSources: (() -> Unit)? = null
    var onRefreshRequest: (() -> Unit)? = null

    private val prefs = App.get().prefs
    private val container: LinearLayout
    private enum class Option(val label: String, val icon: Int, val tip: String) {
        Sources("管理播放源", R.drawable.ic_option_source,
            "用手机扫码添加订阅或上传文件。选中已有的播放源按确认键，可以修改地址、刷新或停用。"),
        Dark("深色模式", R.drawable.ic_option_moon,
            "晚上看电视时可以使用深色背景。关闭后改用浅色，白天看文字更清楚。"),
        History("记住最近观看", R.drawable.ic_option_history,
            "只在这台电视上保留最近看过的 30 个频道。关闭会清空记录，已收藏的频道继续保留。"),
        Resume("启动时继续观看", R.drawable.ic_option_play,
            "下次打开应用时直接播放上次看过的频道。需要同时开启「记住最近观看」。"),
        Single("单路播放", R.drawable.ic_option_single,
            "如果一换台就掉线，或订阅只允许一台设备观看，请开启此项。画面预览和预热会暂停。"),
        Appearance("外观与壁纸", R.drawable.ic_art_wallpaper,
            "用手机或本地文件添加照片、动图和短视频，调整频道布局、背景明暗和时钟，或开启全屏相框。"),
        Help("使用帮助", R.drawable.ic_option_help,
            "查看如何添加频道、用遥控器换台与收藏，以及遇到卡顿或节目单为空时的处理方法。"),
        Guide("节目单地址", R.drawable.ic_option_guide,
            "默认跟随播放源。也可以手动填写 XMLTV 或 XMLTV.GZ 地址，或关闭节目单。"),
        UpdateGuide("立即更新节目单", R.drawable.ic_option_update,
            "手动下载最新的节目安排。若更新失败，仍保留同一地址之前成功下载的节目。"),
        FilterSd("隐藏标清 / 低清晰度频道", R.drawable.ic_option_filter,
            "根据播放列表的频道名称过滤。找不到某个频道时，可以先关闭这两项过滤。"),
        FilterAvs("隐藏 AVS / AVS2 编码频道", R.drawable.ic_option_codec,
            "如果标有 AVS 的频道只有声音或无法播放，可以隐藏这类频道。"),
        Cinematic("沉浸式背景", R.drawable.ic_option_preview,
            "把选中频道的已有预览铺在页面上方。不会为背景单独连接直播源。窄屏、低内存设备和大字列表使用紧凑布局。"),
        Grid("频道网格视图", R.drawable.ic_option_grid,
            "喜欢看频道预览时使用网格。离电视较远时，关闭网格可切换到大字列表。"),
        Preview("频道画面预览", R.drawable.ic_option_preview,
            "停在频道页时，依次读取可见频道的画面。按流量计费、网络较慢时建议关闭。"),
        Refresh("启动时更新播放源", R.drawable.ic_option_update,
            "打开应用先显示已保存的频道，再从订阅获取更新。更新失败时保留已有的频道。"),
        GuideRefresh("启动时更新节目单", R.drawable.ic_option_guide,
            "打开应用时自动检查节目安排。需要先设置节目单地址或导入自带节目单的播放列表。"),
        Routes("自动切换备用线路", R.drawable.ic_option_routes,
            "同一频道有多条线路时，连接失败会尝试备用地址。自动重试用完后，可按确认键手动重试。"),
        Frames("换台保留上一画面", R.drawable.ic_option_frames,
            "等待新画面时保留上一台的最后一帧，减少闪黑。下次打开播放页生效。"),
        Next("下一频道预热", R.drawable.ic_option_next,
            "播放稳定后，提前连接换台方向上的下一台。会多用流量和连接。低内存设备暂停预热，部分旧电视播放 HLS 时自动使用兼容直连。"),
        Headers("默认 UA / Referer", R.drawable.ic_option_tune,
            "仅当服务提供方要求时填写。单独设置的频道和播放源请求头优先使用。"),
        Version("版本", R.drawable.ic_option_info,
            ""),
        Engine("播放引擎", R.drawable.ic_option_codec,
            ""),
        License("开源许可", R.drawable.ic_option_info,
            "")
    }
    private val focusRows = linkedMapOf<Option, View>()

    fun focusedOption(): String? = focusRows.entries.firstOrNull { it.value.hasFocus() }?.key?.name

    fun restoreOption(name: String) {
        focusRows.entries.firstOrNull { it.key.name == name }?.value?.requestFocus()
    }
    private val suspendedStates = ArrayList<() -> Unit>()
    private val lowMemory = App.get().capacity.limited

    init {
        orientation = HORIZONTAL
        android.view.LayoutInflater.from(context).inflate(R.layout.view_settings, this, true)
        container = findViewById(R.id.settingsContainer)
        if (Ui.compact(context)) {
            findViewById<ImageView>(R.id.hintVisual).visibility = GONE
            findViewById<TextView>(R.id.hintTitle).textSize = 19f
            findViewById<TextView>(R.id.hintDetail).apply {
                textSize = 14f
                setLineSpacing(Ui.dp(context, 6f), 1f)
            }
        }
    }

    fun focusFirstRow() {
        (container.getChildAt(1) as? LinearLayout)?.getChildAt(0)?.requestFocus()
    }

    fun refresh() {
        suspendedStates.clear()
        focusRows.clear()
        container.removeAllViews()
        val repo = App.get().channels

        group("直播")
        row(Option.Sources, "${repo.sources.size} 个源") { onOpenSources?.invoke() }
        switchRow(Option.Dark, "夜间观看时降低界面亮度", prefs.darkMode) { enabled ->
            prefs.darkMode = enabled
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                if (enabled) androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                else androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
            )
        }
        switchRow(Option.History, "仅在本机保存，关闭后清空", prefs.rememberRecent) { checked ->
            prefs.rememberRecent = checked
            if (!checked) repo.clearHistory()
            suspendedStates.forEach { it() }
            onChanged?.invoke()
        }
        switchRow(Option.Resume, "记住最近观看时生效", prefs.resumeOnStart) { checked ->
            prefs.resumeOnStart = checked
        }
        switchRow(Option.Single, "暂停预览抓帧和预热，适合限制连接数的订阅", prefs.singleConnection) { checked ->
            prefs.singleConnection = checked
            suspendedStates.forEach { it() }
            onChanged?.invoke()
        }
        row(Option.Help, "遥控器与常见问题") { showHelp() }
        group("外观")
        row(Option.Appearance, App.get().album.let { if (it.welcome != it.wall) "已分别设置" else it.resolve(it.wall).name }) {
            io.opentv.live.appearance.GalleryActivity.show(context)
        }
        group("节目单")
        row(Option.Guide, when (prefs.guideMode) {
            "off" -> "已关闭"
            "manual" -> "手动设置"
            else -> "跟随订阅"
        }) { showEpgDialog() }
        row(Option.UpdateGuide, "XMLTV") { onRefreshRequest?.invoke() }

        group("频道列表")
        switchRow(Option.FilterSd, "按频道名称中的清晰度标记筛选", prefs.filterSd) { checked ->
            prefs.filterSd = checked
            applyFilterAndNotify()
        }
        switchRow(Option.FilterAvs, "多数盒子无法硬解", prefs.filterAvs) { checked ->
            prefs.filterAvs = checked
            applyFilterAndNotify()
        }
        switchRow(Option.Grid, "关闭后使用大字列表", prefs.gridMode) { checked ->
            prefs.gridMode = checked
            suspendedStates.forEach { it() }
            // 频道页需要重建布局，但设置页本身不重建，避免焦点丢失
            onChanged?.invoke()
        }

        switchRow(Option.Cinematic, "跟随焦点显示频道背景和节目", prefs.cinematic) { checked ->
            prefs.cinematic = checked
            if (!checked && App.get().album.columns == io.opentv.live.appearance.ArtPolicy.CAROUSEL) {
                App.get().album.columns = 0
            }
            onChanged?.invoke()
        }
        switchRow(Option.Preview, "网格停稳后抓帧，关闭可节省流量", prefs.previewEnabled, extraStream = true) { checked ->
            prefs.previewEnabled = checked
            onChanged?.invoke()
        }

        group("更新")
        switchRow(Option.Refresh, "失败保留旧列表", prefs.autoUpdateOnStart) { checked ->
            prefs.autoUpdateOnStart = checked
        }
        switchRow(Option.GuideRefresh, "需已设置节目单地址", prefs.autoUpdateEpg) { checked ->
            prefs.autoUpdateEpg = checked
        }

        group("播放")
        switchRow(Option.Routes, "多个地址共用两次自动重试", prefs.autoRoutes) { checked ->
            prefs.autoRoutes = checked
        }
        switchRow(Option.Frames, "切换时不闪黑屏", prefs.keepLastFrame) { checked ->
            prefs.keepLastFrame = checked
            Toast.makeText(context, "下次进入播放页生效", Toast.LENGTH_SHORT).show()
        }
        switchRow(Option.Next, "稳定后按方向预热，低内存设备停用", prefs.preloadNext, extraStream = true) { checked ->
            prefs.preloadNext = checked
        }
        row(Option.Headers, if (prefs.defaultReferer.isNotBlank()) "已自定义" else "默认") { showUaDialog() }

        group("关于")
        row(Option.Version, "v${BuildConfig.VERSION_NAME}", chevron = false)
        row(Option.Engine, "Media3 / ExoPlayer", chevron = false)
        row(Option.License, "GNU GPL v3") {
            AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
                .setTitle("潮汐 TV · 开源许可")
                .setMessage(R.string.license_notice)
                .setPositiveButton("关闭", null)
                .showOnTv()
        }

        container.addView(TextView(context).apply {
            text = context.getString(R.string.app_footer,repo.channels.size)
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.text_disabled))
            setPadding(0, Ui.dpi(context, 18f), 0, 0)
        })
    }

    private fun group(title: String) {
        container.addView(TextView(context).apply {
            text = title
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setPadding(Ui.dpi(context, 8f), Ui.dpi(context, 18f), 0, Ui.dpi(context, 8f))
        })
        container.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            background = ContextCompat.getDrawable(context, R.drawable.bg_card)
            clipToOutline = true
            setPadding(Ui.dpi(context, 6f), Ui.dpi(context, 6f), Ui.dpi(context, 6f), Ui.dpi(context, 6f))
            layoutParams = LayoutParams(-1, -2)
        })
    }

    private fun currentCard(): LinearLayout = container.getChildAt(container.childCount - 1) as LinearLayout

    private fun row(
        option: Option,
        value: String,
        chevron: Boolean = true,
        action: (() -> Unit)? = null
    ) {
        val card = currentCard()
        if (card.childCount > 0) card.addView(divider())
        val v = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_setting_row)
            setPadding(Ui.dpi(context, 10f), 0, Ui.dpi(context, 12f), 0)
            layoutParams = LayoutParams(-1, Ui.dpi(context, if (Ui.compact(context)) 62f else 52f))
            isFocusable = action != null
            isClickable = action != null
            if (action != null) setOnClickListener { action() }
        }
        addOption(v, option)
        v.addView(TextView(context).apply {
            text = option.label
            textSize = 14f
            isDuplicateParentStateEnabled = true
            setTextColor(context.getColorStateList(R.color.row_primary))
            layoutParams = LayoutParams(0, -2, 1f).apply { marginStart = Ui.dpi(context, 14f) }
        })
        v.addView(TextView(context).apply {
            text = value
            textSize = 12f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            isDuplicateParentStateEnabled = true
            setTextColor(context.getColorStateList(R.color.row_secondary))
            maxWidth = Ui.dpi(context, 150f)
        })
        if (chevron) {
            v.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron_right)
                isDuplicateParentStateEnabled = true
                imageTintList = context.getColorStateList(R.color.row_secondary)
                layoutParams = LayoutParams(Ui.dpi(context, 16f), Ui.dpi(context, 16f)).apply {
                    marginStart = Ui.dpi(context, 6f)
                }
            })
        }
        card.addView(v)
    }

    private fun switchRow(
        option: Option, subtitle: String, checked: Boolean,
        extraStream: Boolean = false, onToggle: (Boolean) -> Unit
    ) {
        val card = currentCard()
        if (card.childCount > 0) card.addView(divider())
        var isOn = checked
        val indicator = SettingSwitch(context).apply {
            layoutParams = LayoutParams(Ui.dpi(context, 35f), Ui.dpi(context, 21f)).apply {
                marginStart = Ui.dpi(context, 10f)
            }
            update(isOn, false)
        }
        val stateText = TextView(context).apply {
            textSize = 11f
            isDuplicateParentStateEnabled = true
            setTextColor(context.getColorStateList(R.color.row_secondary))
            visibility = GONE
        }
        val v = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_setting_row)
            setPadding(Ui.dpi(context, 10f), 0, Ui.dpi(context, 12f), 0)
            layoutParams = LayoutParams(-1, Ui.dpi(context, if (Ui.compact(context)) 62f else 52f))
            isFocusable = true
            isClickable = true
            setOnClickListener {
                if (option == Option.Cinematic && (lowMemory || Ui.compact(context) || !prefs.gridMode)) {
                    val hint = if (!prefs.gridMode) "请先开启频道网格视图" else "此设备使用紧凑布局"
                    Toast.makeText(context, hint, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (option == Option.Resume && !prefs.rememberRecent) {
                    Toast.makeText(context, "请先开启「记住最近观看」", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (extraStream && (lowMemory || prefs.singleConnection)) {
                    val hint = if (lowMemory) "低内存设备已暂停额外解码" else "请先关闭「单路播放」"
                    Toast.makeText(context, hint, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                isOn = !isOn
                indicator.update(isOn, true)
                onToggle(isOn)
            }
        }
        addOption(v, option)
        val texts = LinearLayout(context).apply {
            isDuplicateParentStateEnabled = true
            orientation = VERTICAL
            layoutParams = LayoutParams(0, -2, 1f).apply { marginStart = Ui.dpi(context, 14f) }
        }
        texts.addView(TextView(context).apply {
            text = option.label
            textSize = 14f
            isDuplicateParentStateEnabled = true
            setTextColor(context.getColorStateList(R.color.row_primary))
        })
        texts.addView(TextView(context).apply {
            text = subtitle
            textSize = 11f
            isDuplicateParentStateEnabled = true
            setTextColor(context.getColorStateList(R.color.row_secondary))
            setPadding(0, Ui.dpi(context, 2f), 0, 0)
        })
        v.addView(texts)
        v.addView(stateText)
        v.addView(indicator)
        if (extraStream || option == Option.Resume || option == Option.Cinematic) {
            val applyState = {
                val paused = when (option) {
                    Option.Resume -> !prefs.rememberRecent
                    Option.Cinematic -> lowMemory || Ui.compact(context) || !prefs.gridMode
                    else -> lowMemory || prefs.singleConnection
                }
                stateText.setText(R.string.suspended)
                stateText.visibility = if (paused) VISIBLE else GONE
                indicator.visibility = if (paused) GONE else VISIBLE
                if (!paused) indicator.update(isOn, false)
            }
            suspendedStates.add(applyState)
            applyState()
        }
        card.addView(v)
    }

    private fun addOption(v: LinearLayout, option: Option) {
        v.addView(ImageView(context).apply {
            setImageResource(option.icon)
            isDuplicateParentStateEnabled = true
            imageTintList = context.getColorStateList(R.color.row_primary)
            layoutParams = LayoutParams(Ui.dpi(context, 22f), Ui.dpi(context, 22f))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        if (!v.isFocusable) return
        focusRows[option] = v
        v.clipChildren = false
        val hintTitle = findViewById<TextView>(R.id.hintTitle)
        val hint = findViewById<TextView>(R.id.hintDetail)
        v.setOnFocusChangeListener { _, focused ->
            if (focused) v.post {
                if (v.isFocused && v.isAttachedToWindow) {
                    // 选中的设置不能紧贴屏幕边缘。继续露出相邻行，便于判断还能否向下移动。
                    val clearance = Ui.dpi(context, 44f)
                    v.requestRectangleOnScreen(android.graphics.Rect(0, -clearance, v.width, v.height + clearance), true)
                }
            }
            findViewById<ImageView>(R.id.hintVisual).setImageResource(if (focused) option.icon else R.drawable.ic_nav_settings)
            val heading = if (!Ui.compact(context)) option.label else when (option) {
                Option.FilterSd -> "清晰度过滤"
                Option.FilterAvs -> "编码过滤"
                Option.Resume -> "继续观看"
                Option.GuideRefresh -> "自动更新节目单"
                Option.Refresh -> "自动更新播放源"
                else -> option.label
            }
            hintTitle.text = if (focused) heading else context.getString(R.string.settings_shortcuts)
            hint.text = if (focused) option.tip else context.getString(R.string.remote_steps)
        }
    }

    private fun divider(): View = View(context).apply {
        setBackgroundColor(ContextCompat.getColor(context, R.color.divider))
        layoutParams = LayoutParams(-1, Ui.dpi(context, 1f)).apply {
            marginStart = Ui.dpi(context, 46f)
            marginEnd = Ui.dpi(context, 8f)
        }
    }

    private fun applyFilterAndNotify() {
        App.get().channels.reloadFilters()
        // 只刷新频道页，设置页保持不动
        onChanged?.invoke()
    }

    private fun showHelp() {
        val topics = listOf(
            HelpPanel.Topic("如何添加自己的频道？",
                "在「管理播放源」扫码，手机和电视需连接同一可信网络。可发送订阅地址、M3U 或 TXT 文件，也可粘贴频道文本。只有一个地址时勾选「单个频道」。",
                R.drawable.ic_option_source, HelpPanel.Route.SOURCES),
            HelpPanel.Topic("遥控器没有菜单键怎么办？",
                "播放时长按确认键，打开收藏、上一台、画面比例、播放信息和定时停止。短按确认展开频道列表，左右切换分组，上下选择频道。频道加减键可在侧栏翻页。",
                R.drawable.ic_option_play),
            HelpPanel.Topic("怎样快速回到常看的台？",
                "在频道卡片上长按确认键，选择收藏。也可以从「最近」进入上次看过的频道。在首页直接输入台号即可播放，输错时按返回键取消。",
                R.drawable.ic_option_history),
            HelpPanel.Topic("如何换壁纸或频道封面？",
                "首页按菜单键，选「手机上传」。在同一可信网络扫码，每次最多 6 项、合计 24 MB。左右预览，确认应用。只改一台时，长按频道卡片选「自定义封面」。",
                R.drawable.ic_art_wallpaper, HelpPanel.Route.GALLERY),
            HelpPanel.Topic("怎样切换横向海报？",
                "进入「外观与壁纸 → 显示设置 → 频道布局」，左右切换布局。横向海报用左右键选台，按上键进入分类和搜索。窄屏或低内存设备自动收起此布局。",
                R.drawable.ic_option_grid, HelpPanel.Route.GALLERY),
            HelpPanel.Topic("怎样用电视当相框？",
                "长按首页的外观按钮，或在壁纸库选择「全屏欣赏」。左右切图，上下调整轮播，确认键切换时钟，菜单键换样式。个人相册与内置风景分开轮播。",
                R.drawable.ic_art_expand, HelpPanel.Route.GALLERY),
            HelpPanel.Topic("动图或视频为什么静止？",
                "请先检查「显示设置 → 减少动态」。低内存电视会显示视频封面，可改用 640 × 360 的 GIF。频道卡片始终使用静态封面。",
                R.drawable.ic_option_preview, HelpPanel.Route.GALLERY),
            HelpPanel.Topic("画面卡顿或频繁掉线怎么办？",
                "先开启「单路播放」，关闭额外抓帧和预热。若频道有备用地址，长按确认键选择「切换线路」。打开播放信息可查看连接方式、首帧耗时与解码器。",
                R.drawable.ic_option_single),
            HelpPanel.Topic("为什么看不到节目单？",
                "在设置里检查 XMLTV 地址，或选择「跟随订阅」，再更新节目单。频道的 tvg-id 或台名需要与节目单匹配。请检查电视日期、时间和时区。",
                R.drawable.ic_option_guide),
            HelpPanel.Topic("如何保护观看记录？",
                "最近观看只在本机保存。进入「最近」选择清空记录，也可在设置里关闭「记住最近观看」。订阅地址和二维码不要分享给他人。",
                R.drawable.ic_option_history),
        )
        HelpPanel(context) { onOpenSources?.invoke() }.show(topics)
    }

    private fun showEpgDialog() {
        val input = EditTextFactory.urlInput(context, prefs.epgUrl)
        fun apply(mode: String, url: String) {
            prefs.useGuide(mode, url)
            onChanged?.invoke()
            refresh()
            if (url.isNotEmpty()) onRefreshRequest?.invoke()
        }
        val dialog = AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
            .setTitle("节目单地址")
            .setView(EditTextFactory.wrap(context, input, "输入 XMLTV 地址或选择跟随订阅，清空后保存可关闭。"))
            .setNeutralButton("跟随订阅") { _, _ ->
                apply("auto", io.opentv.live.data.SourceBatch.guide(App.get().channels.sources))
            }
            .setPositiveButton("保存", null)
            .setNegativeButton("取消", null).showOnTv(sensitive = true)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val url = input.text.toString().trim()
            if (url.isNotEmpty() && !io.opentv.live.data.SourceWebServer.isHttpUrl(url)) {
                input.error = "需要完整的 HTTP 或 HTTPS 地址"
                return@setOnClickListener
            }
            dialog.dismiss()
            apply(if (url.isBlank()) "off" else "manual", url)
        }
    }

    private fun showUaDialog() {
        val ua = EditTextFactory.urlInput(context, prefs.defaultUserAgent)
        val ref = EditTextFactory.urlInput(context, prefs.defaultReferer)
        val box = EditTextFactory.wrap(
            context, ua, "默认 User-Agent",
            ref, "默认 Referer（可留空）"
        )
        AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
            .setTitle("默认请求头")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                prefs.defaultUserAgent = ua.text.toString().trim().ifBlank {
                    io.opentv.live.data.Prefs.DEFAULT_UA
                }
                prefs.defaultReferer = ref.text.toString().trim()
                refresh()
            }
            .setNegativeButton("取消", null)
            .showOnTv(sensitive = true)
    }
}

/** 简单输入框构造工具，减少重复代码 */
private object EditTextFactory {

    fun urlInput(context: Context, value: String): EditText =
        EditText(context).apply {
            setText(value)
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setBackgroundResource(R.drawable.bg_search)
            maxLines = 1
            setSingleLine(true)
            privateInput()
            setPadding(Ui.dpi(context, 14f), Ui.dpi(context, 10f), Ui.dpi(context, 14f), Ui.dpi(context, 10f))
        }

    fun wrap(
        context: Context,
        input1: View,
        caption1: String,
        input2: View? = null,
        caption2: String? = null
    ): LinearLayout {
        val pad = Ui.dpi(context, 22f)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Ui.dpi(context, 12f), pad, 0)
            addView(TextView(context).apply {
                text = caption1
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setPadding(0, 0, 0, Ui.dpi(context, 6f))
            })
            addView(input1, LinearLayout.LayoutParams(-1, -2))
            if (input2 != null) {
                addView(TextView(context).apply {
                    text = caption2.orEmpty()
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                    setPadding(0, Ui.dpi(context, 14f), 0, Ui.dpi(context, 6f))
                })
                addView(input2, LinearLayout.LayoutParams(-1, -2))
            }
        }
    }
}
