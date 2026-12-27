// Modified by TideTV contributors on 2026-12-27. GPL-3.0. See NOTICE.
package io.opentv.live.ui

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.LayoutInflater
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.data.Channel
import io.opentv.live.appearance.ArtPolicy
import io.opentv.live.appearance.GalleryActivity
import io.opentv.live.appearance.Scene
import io.opentv.live.appearance.SceneView

/**
 * 频道页：按场景呈现全部、收藏和最近观看。离线体验仅在用户主动选择后启动。
 */
class ChannelListView @JvmOverloads constructor(
    context: Context, private val backdrop: HomeBackdrop? = null
) : LinearLayout(context) {

    var onPlay: ((Channel) -> Unit)? = null
    var onRefreshRequest: (() -> Unit)? = null
    var onEnterContent: (() -> Unit)? = null
    var onScan: (() -> Unit)? = null
    var onOpenSources: (() -> Unit)? = null
    var onDemo: ((Boolean) -> Unit)? = null
    var onSettings: (() -> Unit)? = null
    var onAllChannels: (() -> Unit)? = null

    private val repo = App.get().channels
    private val prefs = App.get().prefs
    private val album = App.get().album
    internal var personalWall: SceneView? = null

    private val channelList: RecyclerView
    private val title: TextView
    private val subtitle: TextView
    private val btnCategory: TextView
    private val emptyPanel: View
    private val emptyTitle: TextView
    private val emptyDesc: TextView
    private val emptyAction: TextView

    private val channelAdapter = ChannelAdapter(context, { channel -> onPlay?.invoke(channel) }, { channel -> showChannelMenu(channel) })

    /** 后台抓首帧，给小窗口生成预览图 */
    private val capturer: PreviewCapturer? = (context as? android.app.Activity)?.let { activity ->
        PreviewCapturer(activity) { id -> channelAdapter.notifyChannel(id) }
    }

    private var selectedKey = KEY_ALL
    private var favoritesOnly = false
    private var recentOnly = false
    val selectedGroup: String? get() = selectedKey.takeIf { it != KEY_ALL }
    private var search = ""
    private var channelGroup = KEY_ALL
    private var foreground = false
    private var refreshing = false
    private val canRetry: Boolean
        get() = !refreshing && !repo.inDemo && !repo.hasUnfilteredChannels &&
            repo.sources.any { it.enabled && it.lastError.isNotBlank() }

    fun showUpdate(busy: Boolean) {
        if (refreshing == busy) return
        refreshing = busy
        val icon = findViewById<View>(R.id.btnRefresh)
        if (busy) {
            icon.startAnimation(android.view.animation.RotateAnimation(
                0f, 360f, 1, 0.5f, 1, 0.5f
            ).apply {
                duration = 1100
                repeatCount = android.view.animation.Animation.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
            })
        } else icon.clearAnimation()
        // 保持已加载的频道可用，空屏时才需要同步改写操作按钮。
        if (visibleChannels.isEmpty()) refresh()
    }

    private var windowFocused = false
    private var focusVersion = 0
    private val lowMemory = App.get().capacity.limited
    private val schedulePreview = Runnable { enqueueVisiblePreviews() }
    /** 外部授权：刷新时是否允许把焦点从别处收回列表（用户在页签间浏览时为 false） */
    var canStealFocus: () -> Boolean = { true }
    private var visibleChannels: List<Channel> = emptyList()
    private var gridSpan = 1
    /** 已经生效的排版，用于避免重复重建 LayoutManager */
    private var appliedGrid: Boolean? = null
    private var appliedSpan = 0
    private val compact = Ui.compact(context)
    private var showingSpotlight = false
    private var carousel = false
    private var tallSpotlight = false
    private val posterDp: Int get() = resources.configuration.let {
        ArtPolicy.featureCard(it.screenWidthDp, it.screenHeightDp)
    }
    private var highlighted: Channel? = null
    private var pendingArt: android.graphics.Bitmap? = null
    private val presentArt = Runnable {
        val channel = highlighted
        if (channel != null && showingSpotlight && album.wall == Scene.AUTO) backdrop?.setArt(channel.id, pendingArt)
        pendingArt = null
    }

    private fun highlight(channel: Channel) {
        if (!showingSpotlight) return
        val changed = highlighted?.id != channel.id
        highlighted = channel
        fillSpotlight(channel)
        if (album.wall != Scene.AUTO) return
        val custom = album.artwork(channel.id)
        if (custom != null) {
            scheduleArt(album.cached(custom), changed)
            return
        }
        val bitmap = ChannelAdapter.samplePosters[channel.id]?.let {
            (androidx.appcompat.content.res.AppCompatResources.getDrawable(context, it) as? android.graphics.drawable.BitmapDrawable)?.bitmap
        } ?: PreviewStore.peek(channel.id)
        scheduleArt(bitmap, changed)
    }

    private fun scheduleArt(image: android.graphics.Bitmap?, changed: Boolean) {
        removeCallbacks(presentArt)
        pendingArt = image
        if (changed && channelList.hasFocus() && !album.reduceMotion) postDelayed(presentArt, 90L) else presentArt.run()
    }

    private fun fillSpotlight(c: Channel) {
        val (now, next) = App.get().epg.nowNext(c)
        findViewById<TextView>(R.id.spotKicker).text =
            listOf(c.number.toString().padStart(3, '0'), c.groupName, Ui.resolutionTag(c.name))
                .filter { it.isNotBlank() }.joinToString("   ·   ")
        findViewById<TextView>(R.id.spotName).text = Ui.displayName(c.name)
        findViewById<TextView>(R.id.spotProgram).text = when {
            now != null -> "${Ui.hhmm(now.start)}  ${now.title}" +
                if (next == null) "" else "     接下来  ${next.title}"
            next != null -> "${Ui.hhmm(next.start)}  ${next.title}  ·  即将播出"
            else -> "按确认键播放，长按确认键管理收藏"
        }
        if (!tallSpotlight || now == null || now.stop <= now.start) {
            findViewById<View>(R.id.spotTimeline).visibility = View.GONE
            return
        }
        val time = System.currentTimeMillis()
        val remaining = (now.stop - time).coerceAtLeast(0)
        findViewById<View>(R.id.spotTimeline).visibility = View.VISIBLE
        findViewById<android.widget.ProgressBar>(R.id.spotProgress).progress =
            (1000.0 * (time - now.start) / (now.stop - now.start)).toInt().coerceIn(0,1000)
        findViewById<TextView>(R.id.spotRemaining).text =
            context.getString(R.string.showcase_live, (remaining + 59999) / 60000, Ui.hhmm(now.stop))
    }

    private fun layoutSpotlight(firstRun: Boolean, list: List<Channel>) {
        val enable = list.isNotEmpty() && prefs.gridMode && prefs.cinematic && !lowMemory && !compact
        val background = if (firstRun) album.welcome else album.wall
        val feature = enable && carousel
        backdrop?.feature(feature)
        backdrop?.showWelcome(firstRun && background == Scene.AUTO)
        if (background != Scene.AUTO) backdrop?.clearArt()
        if (enable != showingSpotlight || feature != tallSpotlight) {
            showingSpotlight = enable
            tallSpotlight = feature
            channelAdapter.cinematic = enable
            val height = resources.configuration.screenHeightDp
            val hero = if (feature) (height - 64 - 52 - posterDp * 9 / 16 - 65).coerceAtLeast(135) else 104
            val slim = hero < 185 || resources.configuration.fontScale > 1.15f
            findViewById<View>(R.id.spotlight).apply {
                visibility = if (enable) VISIBLE else GONE
                layoutParams = layoutParams.apply { this.height = Ui.dpi(context,hero.toFloat()) }
            }
            findViewById<TextView>(R.id.spotName).textSize = if (!feature) 32f else if (slim) 34f else 45f
            findViewById<TextView>(R.id.spotKicker).textSize = if (feature && !slim) 14f else 12f
            findViewById<TextView>(R.id.spotProgram).textSize = if (feature && !slim) 16f else 14f
            findViewById<View>(R.id.spotTimeline).visibility = View.GONE
            val header = findViewById<View>(R.id.heading)
            header.layoutParams = header.layoutParams.apply { this.height = Ui.dpi(context, if (enable) 52f else 76f) }
            title.textSize = if (enable) 19f else 27f
            subtitle.textSize = if (enable) 11.5f else 13f
            channelList.post { adjustThumbHeight() }
        }
        syncWallpaper()
        if (enable) {
            val position = channelList.focusedChild?.let(channelList::getChildAdapterPosition) ?: -1
            highlight(list.getOrNull(position) ?: list.first())
        } else {
            highlighted = null
            removeCallbacks(presentArt)
            pendingArt = null
            backdrop?.clearArt()
        }
    }


    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_channel_list, this, true)

        findViewById<View>(R.id.spotlight).apply {
            val end = resources.configuration.screenWidthDp * (1f - ChannelGeometry.TEXT_END)
            setPaddingRelative(paddingStart, paddingTop, Ui.dpi(context, end), paddingBottom)
        }
        channelList = findViewById(R.id.channelList)
        title = findViewById(R.id.title)
        subtitle = findViewById(R.id.subtitle)
        btnCategory = findViewById(R.id.btnCategory)
        emptyPanel = findViewById(R.id.emptyPanel)
        emptyTitle = findViewById(R.id.emptyTitle)
        emptyDesc = findViewById(R.id.emptyDesc)
        emptyAction = findViewById(R.id.emptyAction)
        channelAdapter.onHighlight = { highlight(it) }
        channelAdapter.onPicture = { channel, image ->
            if (showingSpotlight && album.wall == Scene.AUTO && highlighted?.id == channel.id) scheduleArt(image, false)
        }
        if (compact) {
            val inset = Ui.dpi(context, 36f)
            emptyPanel.setPaddingRelative(inset, 0, inset, Ui.dpi(context, 12f))
            emptyDesc.maxWidth = Ui.dpi(context, 360f)
            emptyDesc.textSize = 14f
            for (button in listOf(R.id.emptyAction, R.id.trySample, R.id.otherWays, R.id.wallEntry)) {
                findViewById<TextView>(button).apply {
                    textSize = 13f
                    val pad = Ui.dpi(context, 13f)
                    setPaddingRelative(pad, 0, pad, 0)
                }
            }
        }
        val media = findViewById<View>(R.id.btnArt)
        media.visibility = if (compact) View.GONE else View.VISIBLE
        val entry = findViewById<View>(R.id.wallEntry)
        listOf(media,entry).forEach { button ->
            button.setOnClickListener { GalleryActivity.show(context) }
            var held = false
            button.setOnLongClickListener {
                GalleryActivity.show(context, frameOnly = true)
                held = true
                true
            }
            button.setOnKeyListener { view, code, event ->
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) held = false
                if (event.isLongPress && view.isPressed &&
                    (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                    view.cancelLongPress()
                    view.isPressed = false
                    held || view.performLongClick()
                } else false
            }
            button.contentDescription = context.getString(R.string.open_gallery)
            Ui.focusScale(button)
        }
        emptyAction.setOnClickListener {
            when {
                clearSearch() -> Unit
                repo.sources.isEmpty() && !repo.inDemo -> onScan?.invoke()
                canRetry -> onRefreshRequest?.invoke()
                repo.channels.isEmpty() && !repo.hasUnfilteredChannels -> onOpenSources?.invoke()
                repo.hasUnfilteredChannels && repo.channels.isEmpty() -> onSettings?.invoke()
                recentOnly && !prefs.rememberRecent -> onSettings?.invoke()
                repo.channels.isNotEmpty() && (favoritesOnly || recentOnly) -> onAllChannels?.invoke()
                else -> onOpenSources?.invoke()
            }
        }
        findViewById<View>(R.id.otherWays).setOnClickListener { onOpenSources?.invoke() }
        findViewById<View>(R.id.trySample).setOnClickListener { onDemo?.invoke(true) }
        findViewById<View>(R.id.btnSearch).setOnClickListener { showSearch() }
        emptyAction.isFocusableInTouchMode = true
        Ui.focusScale(emptyAction)
        Ui.focusScale(findViewById(R.id.trySample))
        Ui.focusScale(findViewById(R.id.otherWays))
        Ui.focusScale(findViewById(R.id.btnSearch))
        Ui.focusScale(findViewById(R.id.btnRefresh))

        channelList.adapter = channelAdapter
        channelList.itemAnimator = null
        channelList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                deferPreviews()
            }
        })
        channelList.addOnLayoutChangeListener { _, l, top, r, bottom, oldL, oldTop, oldR, oldBottom ->
            if (r - l != oldR - oldL || bottom - top != oldBottom - oldTop) channelList.post { adjustThumbHeight() }
            deferPreviews()
        }

        btnCategory.setOnClickListener { showCategoryDialog() }
        findViewById<TextView>(R.id.btnSource).setOnClickListener {
            when {
                recentOnly -> confirmHistoryClear()
                repo.inDemo -> onDemo?.invoke(false)
                else -> onOpenSources?.invoke()
            }
        }
        findViewById<ImageView>(R.id.btnRefresh).setOnClickListener { onRefreshRequest?.invoke() }
        Ui.focusScale(findViewById(R.id.btnSource))
        Ui.focusScale(findViewById(R.id.btnCategory))

        refresh()
    }

    private fun applyLayout() {
        val gridMode = prefs.gridMode
        val widthDp = resources.configuration.screenWidthDp
        val wantCarousel = gridMode && prefs.cinematic && album.columns == ArtPolicy.CAROUSEL &&
            ArtPolicy.supportsCarousel(widthDp,resources.configuration.screenHeightDp,lowMemory,compact)
        gridSpan = if (wantCarousel) 0 else ArtPolicy.columns(widthDp, repo.inDemo, album.columns, !gridMode)
        val side = Ui.dpi(context, if (repo.inDemo && gridSpan == 3 && (!prefs.cinematic || lowMemory)) widthDp * .09f else 40f)
        if (channelList.paddingLeft != side) {
            channelList.setPadding(side, channelList.paddingTop, side, channelList.paddingBottom)
            appliedSpan = 0
        }
        // 排版没有变化就不要重建：换 LayoutManager 会清空滚动位置和焦点，
        // 从播放页返回时会跳回列表顶部
        if (appliedGrid == gridMode && appliedSpan == gridSpan) return
        appliedGrid = gridMode
        appliedSpan = gridSpan
        carousel = wantCarousel
        channelAdapter.cardWidth = if (carousel) Ui.dpi(context,posterDp.toFloat()) else LayoutParams.MATCH_PARENT
        channelList.layoutManager = if (carousel) {
            LinearLayoutManager(context,LinearLayoutManager.HORIZONTAL,false)
        } else if (gridMode) {
            GridLayoutManager(context, gridSpan)
        } else {
            LinearLayoutManager(context)
        }
        while (channelList.itemDecorationCount > 0) {
            channelList.removeItemDecorationAt(0)
        }
        channelList.addItemDecoration(GridSpacing(gridSpan, Ui.dpi(context, 16f)))

        if (gridMode) {
            channelList.post { adjustThumbHeight() }
        } else channelAdapter.setGridThumbHeight(0)
    }

    private fun adjustThumbHeight() {
        if (carousel) {
            channelAdapter.setGridThumbHeight(Ui.dpi(context,posterDp * 9f / 16f))
            return
        }
        val width = channelList.width - channelList.paddingStart - channelList.paddingEnd
        if (width <= 0 || gridSpan < 2) return
        val spacing = Ui.dpi(context, 16f) * (gridSpan - 1)
        val thumbWidth = (width - spacing) / gridSpan
        val fit = ChannelGeometry.thumbHeight(thumbWidth, channelList.height, channelList.paddingTop +
            channelList.paddingBottom, Ui.dpi(context, 42f), Ui.dpi(context, 90f),
            repo.inDemo && gridSpan == 3 && !compact)
        channelAdapter.setGridThumbHeight(fit)
    }

    fun restoreFocus(channelId: String?) {
        val position = if (channelId.isNullOrBlank()) -1
            else if (visibleChannels === repo.channels) repo.findById(channelId)?.number?.minus(1) ?: -1
            else visibleChannels.indexOfFirst { it.id == channelId }
        if (position < 0 && channelList.hasFocus()) return
        focusAt(position.coerceAtLeast(0))
    }

    fun focusCurrentVisible() {
        val lm = channelList.layoutManager as? LinearLayoutManager
        focusAt(lm?.findFirstCompletelyVisibleItemPosition()?.coerceAtLeast(0) ?: 0)
    }

    private fun focusAt(position: Int) {
        val version = ++focusVersion
        fun request(retries: Int) {
            if (version != focusVersion || !isShown || !canStealFocus()) return
            if (visibleChannels.isEmpty()) {
                if (emptyAction.isShown) emptyAction.requestFocus()
                else findViewById<View>(R.id.btnSearch).requestFocus()
                return
            }
            val index = position.coerceIn(0, visibleChannels.lastIndex)
            val row = channelList.findViewHolderForAdapterPosition(index)?.itemView
            if (row != null && row.requestFocus()) return
            if (retries > 0) {
                channelList.scrollToPosition(index)
                channelList.postOnAnimation { request(retries - 1) }
            }
        }
        if (channelList.isLaidOut && isShown && !channelList.isComputingLayout && !channelList.hasPendingAdapterUpdates()) {
            request(4)
        } else post { postOnAnimation { request(4) } }
    }

    private var staticSelection = ""
    private var wallpaperRevision = -1L
    private var collection: List<Scene> = emptyList()
    private var wallpaperIndex = 0
    private val nextWallpaper = Runnable {
        if (canRotate()) {
            wallpaperIndex = ArtPolicy.nextIndex(wallpaperIndex,1,collection.size)
            personalWall?.present(collection[wallpaperIndex], rotating = true)
            scheduleWallpaper()
        }
    }

    private fun canRotate() = foreground && windowFocused && isShown && collection.size > 1 &&
        album.wallSeconds > 0 && !album.reduceMotion && staticSelection != Scene.AUTO && staticSelection != Scene.SOLID

    private fun scheduleWallpaper() {
        removeCallbacks(nextWallpaper)
        if (canRotate()) postDelayed(nextWallpaper,album.wallSeconds * 1000L)
    }

    internal fun syncWallpaper() {
        val layer = personalWall ?: return
        val firstRun = repo.sources.isEmpty() && !repo.inDemo
        val value = if (firstRun) album.welcome else album.wall
        val show = value != Scene.AUTO && visibility == View.VISIBLE && foreground
        val wasVisible = layer.visibility == View.VISIBLE
        val changed = staticSelection != value || album.revision != wallpaperRevision
        if (changed) {
            staticSelection = value
            wallpaperRevision = album.revision
            val start = album.resolve(value)
            collection = if (album.wallSeconds > 0 && !album.reduceMotion &&
                start.key != Scene.AUTO && start.key != Scene.SOLID) album.sequence(start) else listOf(start)
            wallpaperIndex = collection.indexOfFirst { it.key == value }.coerceAtLeast(0)
        }
        layer.setActive(show)
        if (show) {
            layer.visibility = View.VISIBLE
            layer.home(firstRun, showingSpotlight, tallSpotlight)
            layer.present(collection[wallpaperIndex])
        } else {
            layer.visibility = View.GONE
            if (!foreground || value == Scene.AUTO) layer.clear()
        }
        if (changed || !show || !wasVisible) scheduleWallpaper()
    }

    fun appearanceChanged() {
        refresh()
        channelAdapter.notifyItemRangeChanged(0,channelAdapter.itemCount)
        updatePrograms()
    }

    fun setForeground(active: Boolean) {
        foreground = active
        syncWallpaper()
        if (active) deferPreviews() else {
            stopPreviews()
            capturer?.release()
        }
    }

    fun windowActive(focused: Boolean) {
        windowFocused = focused
        scheduleWallpaper()
        if (focused && foreground) deferPreviews() else stopPreviews()
    }

    private val videoBackdrop: Boolean get() {
        if (repo.inDemo || !album.wall.startsWith("a") || album.wall == Scene.AUTO) return false
        return collection.any { it.picture?.type == io.opentv.live.appearance.PictureType.MP4 &&
            io.opentv.live.appearance.ArtDecoder.canPlay(it) }
    }

    private fun deferPreviews() {
        removeCallbacks(schedulePreview)
        if (foreground && windowFocused && isShown && !repo.inDemo && prefs.gridMode && prefs.previewEnabled && !prefs.singleConnection && !lowMemory && !videoBackdrop) {
            postDelayed(schedulePreview, 380)
        } else {
            stopPreviews()
        }
    }

    private fun stopPreviews() {
        removeCallbacks(schedulePreview)
        capturer?.stop()
    }

    /** 只抓当前可见频道。快速滚动、后台、列表模式均不发起解码。 */
    private fun enqueueVisiblePreviews() {
        if (!isShown || !foreground || !windowFocused || repo.inDemo || visibleChannels.isEmpty()) return
        val lm = channelList.layoutManager as? LinearLayoutManager ?: return
        val first = lm.findFirstVisibleItemPosition()
        val last = lm.findLastVisibleItemPosition().coerceAtMost(visibleChannels.lastIndex)
        if (first < 0 || last < first) return
        capturer?.start()
        capturer?.enqueue(visibleChannels.subList(first, last + 1).filter { album.artwork(it.id) == null })
    }

    fun isGridFocused(): Boolean = channelList.hasFocus()

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (foreground) deferPreviews()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(nextWallpaper)
        removeCallbacks(presentArt)
        removeCallbacks(schedulePreview)
        capturer?.release()
        super.onDetachedFromWindow()
    }

    fun updatePrograms() {
        if (showingSpotlight) highlighted?.let { fillSpotlight(it) }
        val first = (channelList.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: return
        val last = (channelList.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
        if (first >= 0 && last >= first && last < channelAdapter.itemCount) {
            channelAdapter.notifyItemRangeChanged(first, last - first + 1, ChannelAdapter.PROGRAM)
        }
    }

    fun clearSearch(): Boolean {
        if (search.isEmpty()) return false
        search = ""
        refresh()
        focusAt(0)
        return true
    }

    private fun confirmHistoryClear() {
        if (repo.recentChannels().isEmpty()) return
        AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
            .setTitle("清空最近观看？")
            .setMessage("将清除最近观看和上次播放位置，保留全部频道和收藏。")
            .setNegativeButton("取消", null)
            .setPositiveButton("清空") { _, _ ->
                repo.clearHistory()
                search = ""
                refresh()
                focusAt(0)
            }.showOnTv()
    }

    fun showSearch() {
        onEnterContent?.invoke()
        val input = EditText(context).apply {
            hint = "频道名、分类或台号"
            setSingleLine()
            setText(search)
            selectAll()
            setBackgroundResource(R.drawable.bg_search)
            val pad = Ui.dpi(context, 16f)
            setPadding(pad, pad, pad, pad)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        val dialog = AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
            .setTitle(when {
                favoritesOnly -> "搜索收藏"
                recentOnly -> "搜索最近观看"
                else -> "搜索全部频道"
            })
            .setView(android.widget.FrameLayout(context).apply {
                val inset = Ui.dpi(context, 20f)
                setPadding(inset, Ui.dpi(context, 12f), inset, 0)
                addView(input)
            })
            .setNegativeButton("取消", null)
            .setNeutralButton("清除") { _, _ -> clearSearch() }
            .setPositiveButton("搜索") { _, _ ->
                selectedKey = KEY_ALL
                search = input.text.toString().trim()
                refresh()
                focusAt(0)
            }.create()
        input.setOnEditorActionListener { _, actionId, event ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH ||
                event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER) {
                if (event == null || event.action == android.view.KeyEvent.ACTION_DOWN)
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                true
            } else false
        }
        dialog.showOnTv()
        input.requestFocus()
    }

    private fun showCategoryDialog() {
        onEnterContent?.invoke()
        val groups = buildGroups()
        val labels = groups.map { "${it.label}（${it.count}）" }.toTypedArray()
        val checked = groups.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
        AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
            .setTitle("频道分类")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                dialog.dismiss()
                search = ""
                selectedKey = groups[which].key
                refresh()
                focusAt(0)
            }
            .setNegativeButton("取消", null)
            .showOnTv()
    }

    fun setPage(favorites: Boolean, recent: Boolean) {
        if (favoritesOnly == favorites && recentOnly == recent) return
        if (!favoritesOnly && !recentOnly) channelGroup = selectedKey
        favoritesOnly = favorites
        recentOnly = recent
        search = ""
        selectedKey = if (favorites || recent) KEY_ALL else channelGroup
        refresh()
    }

    /** 数据变化后整体刷新（刷新播放源、收藏变化、设置变化时调用） */
    fun refresh() {
        val focused = channelList.focusedChild
        val position = focused?.let { channelList.getChildAdapterPosition(it) } ?: -1
        val id = visibleChannels.getOrNull(position)?.id
        val wasEmpty = visibleChannels.isEmpty()
        applyLayout()
        if (selectedKey != KEY_ALL && repo.groupSize(selectedKey) == 0) selectedKey = KEY_ALL
        refreshChannels()
        if (wasEmpty && visibleChannels.isNotEmpty() && canStealFocus()) {
            restoreFocus(prefs.lastChannelId)
        } else if (id != null && canStealFocus()) {
            val newIndex = if (visibleChannels.getOrNull(position)?.id == id) position
                else visibleChannels.indexOfFirst { it.id == id }
            if (newIndex != position || !channelList.hasFocus()) {
                focusAt(if (newIndex < 0) position else newIndex)
            }
        }
    }

    private fun buildGroups(): List<GroupEntry> {
        val out = ArrayList<GroupEntry>()
        out.add(GroupEntry(KEY_ALL, "全部频道", repo.channels.size))
        repo.groups.forEach { g ->
            val count = repo.groupSize(g)
            if (count > 0) out.add(GroupEntry(g, g, count))
        }
        return out
    }

    private fun refreshChannels() {
        val group = when (selectedKey) {
            KEY_ALL -> null
            else -> selectedKey
        }
        val list = when {
            !recentOnly -> repo.channelsIn(group, favoritesOnly, search)
            search.isEmpty() -> repo.recentChannels()
            else -> {
                val hits = repo.channelsIn(null, false, search).mapTo(HashSet()) { it.id }
                repo.recentChannels().filter { it.id in hits }
            }
        }
        visibleChannels = list

        channelAdapter.submit(list, prefs.gridMode, prefs.favorites)

        title.text = when {
            search.isNotEmpty() -> "搜索 · $search"
            favoritesOnly -> "我的收藏"
            recentOnly -> "最近观看"
            repo.inDemo && selectedKey == KEY_ALL -> "离线体验"
            selectedKey == KEY_ALL -> "全部频道"
            else -> selectedKey
        }
        btnCategory.visibility = if (favoritesOnly || recentOnly) View.GONE else View.VISIBLE
        btnCategory.text = if (selectedKey == KEY_ALL) "频道分类" else selectedKey
        findViewById<TextView>(R.id.btnSource).apply {
            text = when {
                recentOnly -> "清空记录"
                repo.inDemo -> "退出体验"
                else -> "管理播放源"
            }
            visibility = if (recentOnly && list.isEmpty()) View.GONE else View.VISIBLE
        }
        findViewById<View>(R.id.btnRefresh).visibility =
            if (repo.inDemo || recentOnly) View.GONE else View.VISIBLE
        subtitle.text = when {
            !repo.inDemo && repo.channels.isEmpty() && repo.sources.isNotEmpty() ->
                if (refreshing) "正在更新播放源" else "已启用 ${repo.sources.count { it.enabled }} 个播放源"
            search.isNotEmpty() -> "${list.size} 个结果  ·  按返回键清除"
            recentOnly -> "最近成功播放的 ${list.size} 个频道"
            favoritesOnly -> "${list.size} 个频道  ·  长按确认键管理收藏"
            repo.inDemo -> "${list.size} 段本地短片  ·  确认播放，长按收藏"
            else -> "${list.size} 个频道  ·  确认播放，长按收藏"
        }

        val empty = list.isEmpty()
        emptyPanel.visibility = if (empty) View.VISIBLE else View.GONE
        channelList.visibility = if (empty) View.INVISIBLE else View.VISIBLE

        if (empty) stopPreviews() else deferPreviews()
        val firstRun = repo.sources.isEmpty() && !repo.inDemo
        layoutSpotlight(firstRun, list)
        emptyTitle.textSize = when {
            compact -> if (firstRun) 28f else 23f
            firstRun -> 40f
            else -> 30f
        }
        emptyAction.setCompoundDrawablesRelativeWithIntrinsicBounds(
            if (firstRun) R.drawable.ic_scan else 0, 0, 0, 0)
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
            emptyAction, context.getColorStateList(R.color.button_label_tint))
        listOf(R.id.trySample, R.id.emptyEyebrow, R.id.emptyTip, R.id.wallEntry).forEach {
            findViewById<View>(it).visibility = if (firstRun) View.VISIBLE else View.GONE
        }
        findViewById<View>(R.id.heading).visibility = if (firstRun) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.otherWays).apply {
            visibility = if (firstRun || canRetry) View.VISIBLE else View.GONE
            text = if (firstRun) "手动导入" else "管理播放源"
        }
        if (firstRun) search = ""
        when {
            firstRun -> {
                emptyTitle.text = "添加播放列表"
                emptyDesc.setText(R.string.setup_intro)
            }
            search.isNotEmpty() -> {
                emptyTitle.text = "没有匹配的频道"
                emptyDesc.text = "试试其他频道名、分类或台号。"
            }
            repo.channels.isEmpty() && repo.hasUnfilteredChannels -> {
                emptyTitle.text = "频道已被设置过滤"
                emptyDesc.text = "当前过滤设置隐藏了全部频道，可在「设置 → 频道列表」中关闭相应过滤项。"
            }
            repo.channels.isEmpty() && refreshing -> {
                emptyTitle.text = "正在读取频道…"
                emptyDesc.text = "播放列表较大时需要一些时间。加载完成后，频道会自动显示在这里。"
            }
            canRetry -> {
                emptyTitle.text = "暂时无法读取频道"
                val error = repo.sources.first { it.enabled && it.lastError.isNotBlank() }.lastError
                emptyDesc.text = context.getString(R.string.list_update_failed,error)
            }
            repo.channels.isEmpty() -> {
                emptyTitle.text = if (repo.sources.none { it.enabled }) "播放源均已停用" else "还没有可用频道"
                emptyDesc.text = "请在「管理播放源」中启用播放源，或添加新的播放列表。"
            }
            recentOnly -> {
                emptyTitle.text = if (prefs.rememberRecent) "还没有观看记录" else "观看记录已关闭"
                emptyDesc.text = if (prefs.rememberRecent) "播放频道后，你可以在这里快速回到最近看过的 30 个频道。"
                    else "可在「设置」中开启记住最近观看。"
            }
            favoritesOnly -> {
                emptyTitle.text = "还没有收藏"
                emptyDesc.text = "在频道上长按遥控器确认键，选择「收藏」即可加入收藏夹。"
            }
            else -> {
                emptyTitle.text = "这个分类还没有频道"
                emptyDesc.text = "换一个频道分类看看，或者到设置里更新播放源。"
            }
        }
        emptyAction.visibility = if (empty) View.VISIBLE else View.GONE
        emptyAction.text = when {
            firstRun -> "扫码添加"
            search.isNotEmpty() -> "清除搜索"
            repo.hasUnfilteredChannels && repo.channels.isEmpty() -> "调整过滤设置"
            canRetry -> "立即重试"
            repo.channels.isEmpty() -> "管理播放源"
            recentOnly && !prefs.rememberRecent -> "打开设置"
            repo.channels.isNotEmpty() && (favoritesOnly || recentOnly) -> "去看频道"
            else -> "管理播放源"
        }
    }

    private var channelMenu: AlertDialog? = null

    private fun showChannelMenu(channel: Channel) {
        if (channelMenu?.isShowing == true) return
        val faved = prefs.isFavorite(channel.id)
        val items = arrayOf(
            "播放",
            if (faved) "取消收藏" else "收藏该频道",
            "随机播放",
            "频道信息",
            if (repo.inDemo) "退出体验" else "复制频道地址",
            "自定义封面"
        )
        channelMenu = AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
            .setTitle(channel.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> onPlay?.invoke(channel)
                    1 -> {
                        val added = prefs.toggleFavorite(channel.id)
                        Toast.makeText(context, if (added) "已加入收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
                        refresh()
                    }
                    2 -> visibleChannels.randomOrNull()?.let { onPlay?.invoke(it) }
                    5 -> GalleryActivity.show(context, channel.id, channel.name)
                    4 -> if (repo.inDemo) onDemo?.invoke(false) else {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("channel", channel.url))
                        Toast.makeText(context, "地址已复制", Toast.LENGTH_SHORT).show()
                    }
                    else -> {
                        val (now, next) = App.get().epg.nowNext(channel)
                        val msg = buildString {
                            append("频道号：").append(String.format(java.util.Locale.CHINA, "%03d", channel.number)).append("\n")
                            append("分组：").append(channel.groupName).append("\n")
                            if (repo.inDemo) append("来源：本地体验短片\n")
                            else append("线路数：").append(channel.routeCount).append("\n")
                                .append("主机：").append(android.net.Uri.parse(channel.url).host.orEmpty()).append("\n")
                            if (now != null) append("\n正在播出：").append(now.title)
                            if (next != null) append("\n接下来：").append(next.title)
                        }
                        AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
                            .setTitle("频道信息")
                            .setMessage(msg)
                            .setPositiveButton("知道了", null)
                            .showOnTv()
                    }
                }
            }
            .showOnTv().also { popup ->
                popup.setOnDismissListener { if (channelMenu === popup) channelMenu = null }
            }
    }
}

/** 分类条目 */
data class GroupEntry(val key: String, val label: String, val count: Int)

const val KEY_ALL = "__all__"
