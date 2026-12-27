// Modified by TideTV contributors on 2026-12-27. GPL-3.0. See NOTICE.
package io.opentv.live.ui

import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.util.UnstableApi
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.data.Channel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(UnstableApi::class)
class MainActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var refreshJob: Job? = null

    private lateinit var content: android.widget.FrameLayout
    private lateinit var navPill: android.widget.FrameLayout
    private lateinit var navCursor: View
    private var epgJob: Job? = null
    private var clockJob: Job? = null
    private var returningFromPlayer = false
    private var firstFocus = true
    private var sourceOrigin = TAB_SETTINGS
    private var interacted = false
    private var resumingAfterLoad = false
    private lateinit var navItems: List<LinearLayout>
    /** 顶部导航游标的滑动动画，连续切换时先取消上一段 */
    private var cursorAnim: ValueAnimator? = null
    /** 用户是否正在顶部页签之间左右浏览 */
    private var navBrowsing = false

    private lateinit var channelView: ChannelListView
    private lateinit var epgView: EpgView
    private lateinit var sourcesView: SourcesView
    private lateinit var settingsView: SettingsView

    private val channelDigits = StringBuilder()
    private var consumeKeyUp = false
    private val selectNumber = Runnable {
        val channels = App.get().channels.channels
        val target = ChannelNumber.target(channelDigits.toString(), channels.size)
        clearNumber()
        if (target == null) showStatus("没有这个台号，当前共有 ${channels.size} 个频道")
        else openPlayer(channels[target - 1], direct = true)
    }

    private fun clearNumber() {
        channelDigits.setLength(0)
        content.removeCallbacks(selectNumber)
        findViewById<View>(R.id.homeNumber).visibility = View.GONE
    }

    private fun dial(keyCode: Int): Boolean {
        val digit = when (keyCode) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
            else -> -1
        }
        if (digit < 0 && channelDigits.isEmpty()) return false
        val channels = App.get().channels.channels
        if (channels.isEmpty()) {
            clearNumber()
            return false
        }
        if (digit < 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
                keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                consumeKeyUp = true
                selectNumber.run()
                return true
            }
            clearNumber()
            return keyCode == KeyEvent.KEYCODE_BACK
        }
        channelDigits.append(digit)
        val input = channelDigits.toString()
        val position = ChannelNumber.target(input, channels.size)
        val name = if (position != null) channels[position - 1].name else "输入台号"
        findViewById<android.widget.TextView>(R.id.homeNumber).apply {
            text = context.getString(R.string.channel_dial,input,name)
            visibility = View.VISIBLE
        }
        content.removeCallbacks(selectNumber)
        content.postDelayed(selectNumber, ChannelNumber.waitMs(input, channels.size))
        return true
    }

    private var artRevision = -1L
    private var currentTab = 0
    /** 切页过程中页面隐藏会把焦点踢回导航栏，这时的焦点变化不应再触发自动切页 */
    private var suppressAutoSwitch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // 立刻切回普通主题，否则 setContentView 会用 Launcher 主题的 windowBackground
        setTheme(R.style.Theme_FreeTV)
        super.onCreate(savedInstanceState)
        // 部分桌面在 LAUNCHER 和 LEANBACK_LAUNCHER 间切换时会把新的首页压在播放器上。
        // 保留已有任务里的播放、暂停和定时状态，不重复建首页或再次触发自动播放。
        if (savedInstanceState == null && !isTaskRoot && intent.action == Intent.ACTION_MAIN &&
            (intent.hasCategory(Intent.CATEGORY_LAUNCHER) || intent.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER))) {
            finish()
            return
        }
        setContentView(R.layout.activity_main)

        if (resources.configuration.screenWidthDp < 730) {
            findViewById<View>(R.id.brandTitle).visibility = View.GONE
            findViewById<View>(R.id.wallClock).visibility = View.GONE
        }
        content = findViewById(R.id.content)
        navPill = findViewById(R.id.navPill)
        navCursor = findViewById(R.id.navCursor)
        navItems = listOf(
            findViewById(R.id.navChannels),
            findViewById(R.id.navFavorites),
            findViewById(R.id.navRecent),
            findViewById(R.id.navEpg),
            findViewById(R.id.navSettings)
        )

        channelView = ChannelListView(this, findViewById(R.id.homeBackdrop)).apply {
            personalWall = this@MainActivity.findViewById(R.id.personalWall)
            onPlay = { openPlayer(it) }
            onRefreshRequest = { refreshAll(manual = true) }
            onOpenSources = { openSources() }
            onDemo = { preview -> toggleDemo(preview) }
            onAllChannels = { switchTab(TAB_CHANNELS) }
            onSettings = { switchTab(TAB_SETTINGS) }
            onEnterContent = { navBrowsing = false }
            onScan = { sourcesView.showQrDialog() }
            // 用户正在顶部页签间移动时，禁止列表刷新把焦点抢下去
            canStealFocus = { !navBrowsing && currentTab in TAB_CHANNELS..TAB_RECENT }
        }
        epgView = EpgView(this).apply {
            onPlay = { openPlayer(it) }
            onRefreshRequest = { refreshEpg(manual = true) }
        }
        sourcesView = SourcesView(this).apply {
            onClose = { closeSources() }
            onRefreshRequest = { id -> refreshAll(manual = true, sourceId = id) }
            onChanged = {
                channelView.refresh()
                updatePrograms()
                epgView.onChannelsChanged()
                syncSubscriptionGuide()
            }
        }
        settingsView = SettingsView(this).apply {
            onChanged = {
                channelView.refresh()
                channelView.updatePrograms()
                epgView.onChannelsChanged()
            }
            onOpenSources = { openSources() }
            onRefreshRequest = { refreshEpg(manual = true) }
        }

        listOf(channelView, epgView, sourcesView, settingsView).forEach {
            it.visibility = View.GONE
            content.addView(it, android.widget.FrameLayout.LayoutParams(-1, -1))
        }

        buildNav()
        val restoredTab = savedInstanceState?.getInt("tab")?.takeIf { it in TAB_CHANNELS..TAB_SETTINGS }
        switchTab(restoredTab ?: TAB_CHANNELS)
        savedInstanceState?.getString("option")?.let { name ->
            settingsView.post { if (currentTab == TAB_SETTINGS && !interacted) settingsView.restoreOption(name) }
        }
        // 首次布局完成后把游标放到当前页，此后只做平滑滑动
        navPill.post { updateNavCursor(animate = false) }

        val app = App.get()
        scope.launch {
            app.channelCache.await()
            channelView.refresh()
            if (currentTab == TAB_CHANNELS && app.channels.channels.isNotEmpty() && !navBrowsing && !interacted)
                channelView.restoreFocus(app.prefs.lastChannelId)
            if (savedInstanceState == null && app.prefs.rememberRecent && app.prefs.resumeOnStart &&
                app.channels.sources.isNotEmpty()) {
                resumingAfterLoad = true
                tryResumeLast()
            }
            epgView.onChannelsChanged()
            if (app.channels.sources.any { it.enabled } &&
                (app.channels.channels.isEmpty() || app.prefs.autoUpdateOnStart)
            ) refreshAll(manual = false, silent = true)
        }
        activeGuide = app.prefs.epgUrl
        epgJob = scope.launch {
            if (!app.epg.loaded) withContext(Dispatchers.IO) { app.epg.loadCache() }
            updatePrograms()
            if (app.prefs.autoUpdateEpg && app.prefs.epgUrl.isNotBlank()) {
                refreshEpg(manual = false, silent = true)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::channelView.isInitialized) return
        val album = App.get().album
        if (album.revision != artRevision) {
            findViewById<View>(R.id.wallClock).visibility =
                if (album.showClock && resources.configuration.screenWidthDp >= 730) View.VISIBLE else View.GONE
            if (artRevision >= 0) {
                channelView.appearanceChanged()
                if (currentTab == TAB_SETTINGS) {
                    val previous = settingsView.focusedOption()
                    settingsView.refresh()
                    if (previous != null) settingsView.restoreOption(previous)
                }
            }
            artRevision = album.revision
        }
        channelView.setForeground(true)
        tryResumeLast()
        if (returningFromPlayer) {
            returningFromPlayer = false
            channelView.refresh()
            val app = App.get()
            channelView.restoreFocus(app.channels.sessionLast.ifEmpty { app.prefs.lastChannelId })
            updatePrograms()
        }
        clockJob = scope.launch {
            while (isActive) {
                delay(60_000 - System.currentTimeMillis() % 60_000)
                updatePrograms()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::channelView.isInitialized) channelView.windowActive(hasFocus)
        if (hasFocus && firstFocus && ::channelView.isInitialized) {
            firstFocus = false
            tryResumeLast()
            if (currentTab == TAB_CHANNELS && !navBrowsing && !interacted) {
                channelView.restoreFocus(App.get().channels.sessionLast.ifBlank { App.get().prefs.lastChannelId })
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab", if (currentTab == TAB_SOURCES) sourceOrigin else currentTab)
        if (currentTab == TAB_SETTINGS) outState.putString("option", settingsView.focusedOption())
        super.onSaveInstanceState(outState)
    }

    private fun tryResumeLast() {
        if (!resumingAfterLoad || interacted || currentTab != TAB_CHANNELS || !hasWindowFocus()) return
        val app = App.get()
        val last = app.channels.findById(app.prefs.lastChannelId) ?: return
        resumingAfterLoad = false
        openPlayer(last)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) interacted = true
        return super.dispatchTouchEvent(event)
    }

    override fun onPause() {
        consumeKeyUp = false
        if (::channelView.isInitialized) {
            clearNumber()
            channelView.setForeground(false)
        }
        clockJob?.cancel()
        super.onPause()
    }

    override fun onStop() {
        if (::sourcesView.isInitialized) sourcesView.closeQrDialog()
        super.onStop()
    }

    private fun updatePrograms() {
        epgView.onEpgUpdated()
        channelView.updatePrograms()
    }

    override fun onDestroy() {
        cursorAnim?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNav() {
        val tabs = listOf(TAB_CHANNELS, TAB_FAVORITES, TAB_RECENT, TAB_EPG, TAB_SETTINGS)
        navItems.forEachIndexed { index, item ->
            item.setOnClickListener {
                switchTab(tabs[index], fromNav = true)
                enterPage()
            }
            // 焦点（光标）移到哪一项就直接切到对应页面，不需要再按确定键
            item.setOnFocusChangeListener { _, hasFocus ->
                navCursor.isSelected = hasFocus || navItems.any { it.hasFocus() }
                if (hasFocus) {
                    if (suppressAutoSwitch) return@setOnFocusChangeListener
                    navBrowsing = true
                    switchTab(tabs[index], fromNav = true)
                }
            }
        }
    }

    /** 游标按当前激活项的位置和宽度滑动，效果参考胶囊滑块 */
    private fun updateNavCursor(animate: Boolean) {
        val index = navItems.indexOfFirst { it.isActivated }
        if (index < 0) return
        val target = navItems[index]
        // 首次布局还没完成，等 onCreate 里的 post 定位
        if (target.width == 0) return
        val endX = (target.parent as View).left + target.left
        val endW = target.width

        cursorAnim?.cancel()
        if (!animate || App.get().album.reduceMotion || navCursor.width == 0) {
            applyCursor(endX.toFloat(), endW.toFloat())
            return
        }
        val startX = navCursor.x
        val startW = navCursor.width * navCursor.scaleX
        cursorAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 165
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                applyCursor(
                    startX + (endX - startX) * f,
                    startW + (endW - startW) * f
                )
            }
            start()
        }
    }

    private fun applyCursor(x: Float, width: Float) {
        // 游标动画只改渲染属性，避免每帧请求整页重新布局。
        if (navCursor.width == 0) {
            navCursor.layoutParams = navCursor.layoutParams.apply { this.width = width.toInt() }
            navCursor.pivotX = 0f
        } else navCursor.scaleX = width / navCursor.width
        navCursor.translationX = x - navPill.paddingLeft
    }

    private fun switchTab(tab: Int, fromNav: Boolean = false) {
        if (tab == currentTab) return
        if (fromNav && suppressAutoSwitch) return
        suppressAutoSwitch = true
        currentTab = tab
        if (tab in TAB_CHANNELS..TAB_RECENT) channelView.setPage(tab == TAB_FAVORITES, tab == TAB_RECENT)
        channelView.visibility =
            if (tab in TAB_CHANNELS..TAB_RECENT) View.VISIBLE else View.GONE
        findViewById<View>(R.id.homeBackdrop).visibility = channelView.visibility
        channelView.syncWallpaper()
        findViewById<View>(R.id.homeFrame).setBackgroundResource(
            if (channelView.visibility == View.VISIBLE) R.color.bg else R.drawable.bg_main)
        epgView.visibility = if (tab == TAB_EPG) View.VISIBLE else View.GONE
        sourcesView.visibility = if (tab == TAB_SOURCES) View.VISIBLE else View.GONE
        settingsView.visibility = if (tab == TAB_SETTINGS) View.VISIBLE else View.GONE

        navItems.forEachIndexed { index, item ->
            item.isActivated = index + 1 == tab || (tab == TAB_SOURCES && index + 1 == TAB_SETTINGS)
        }
        updateNavCursor(animate = navCursor.width > 0)
        if (tab == TAB_SETTINGS) settingsView.refresh()
        if (tab == TAB_EPG) epgView.onShow()
        if (tab == TAB_SOURCES) sourcesView.refresh()
        suppressAutoSwitch = false

        if (!fromNav) enterPage()
    }

    private fun enterPage() {
        navBrowsing = false
        when (currentTab) {
            TAB_CHANNELS, TAB_FAVORITES, TAB_RECENT -> channelView.focusCurrentVisible()
            TAB_EPG -> epgView.findViewById<LinearLayout>(R.id.dayChips).getChildAt(0).requestFocus()
            TAB_SETTINGS -> settingsView.focusFirstRow()
            TAB_SOURCES -> sourcesView.findViewById<View>(R.id.btnAddUrl).requestFocus()
        }
    }

    /**
     * 频道/收藏页：焦点在「频道分类、随机播放、刷新」等头部按钮上按上键，统一回到当前页签的胶囊。
     * 不能交给系统 FocusFinder：这些按钮靠右，系统会按横向距离选中「设置」，把页面直接切走。
     * 焦点落在当前页签上时 switchTab 因 tab 相同直接返回，所以只是移动胶囊、不会再切页。
     * 网格内不拦截，保持「卡片 → 头部按钮 → 胶囊」的逐级上移。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 页签之间左右移动由这里接管：系统的焦点搜索会在某些页面上
        // 把焦点甩到下方内容区，导致只是换个页签却跳到频道卡片上
        if (event.action == KeyEvent.ACTION_UP && consumeKeyUp) {
            consumeKeyUp = false
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            interacted = true
            if (event.keyCode == KeyEvent.KEYCODE_MENU && currentTab in TAB_CHANNELS..TAB_RECENT) {
                if (event.repeatCount == 0) {
                    clearNumber()
                    io.opentv.live.appearance.GalleryActivity.show(this)
                }
                return true
            }
            if (currentTab in TAB_CHANNELS..TAB_EPG && event.repeatCount == 0 && dial(event.keyCode)) return true
            if (currentTab in TAB_CHANNELS..TAB_RECENT && event.keyCode == KeyEvent.KEYCODE_SEARCH &&
                App.get().channels.channels.isNotEmpty()) {
                if (event.repeatCount == 0) channelView.showSearch()
                return true
            }
            val navIndex = navItems.indexOfFirst { it.hasFocus() }
            if (navIndex >= 0) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        navItems.getOrNull(navIndex - 1)?.requestFocus()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        navItems.getOrNull(navIndex + 1)?.requestFocus()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER -> {
                        if (event.repeatCount == 0) enterPage()
                        return true
                    }
                }
            }
        }
        val onChannelPage = currentTab in TAB_CHANNELS..TAB_RECENT
        if (event.action == KeyEvent.ACTION_DOWN &&
            event.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
            onChannelPage &&
            !channelView.isGridFocused() &&
            navItems.none { it.hasFocus() }
        ) {
            navItems[currentTab - 1].requestFocus()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        // 播放源已并入设置，返回键回到设置页
        if (currentTab == TAB_SOURCES) {
            closeSources()
            return
        }
        if (currentTab in TAB_CHANNELS..TAB_RECENT && channelView.clearSearch()) return
        if (App.get().channels.inDemo && navItems.any { it.hasFocus() }) {
            toggleDemo(false)
            return
        }
        // 第一次返回：焦点收回顶部页签，避免误触直接退出
        if (navItems.none { it.hasFocus() }) {
            navItems.getOrNull(currentTab - 1)?.requestFocus()
            return
        }
        // 焦点已在页签上，再按一次才询问是否退出
        showExitConfirm()
    }

    private fun showExitConfirm() {
        AlertDialog.Builder(this, R.style.Theme_FreeTV_Dialog)
            .setTitle("退出潮汐 TV")
            .setMessage("确定要退出吗？")
            .setNegativeButton("取消", null)
            .setPositiveButton("退出") { _, _ -> finish() }
            .showOnTv()
    }

    private fun toggleDemo(enabled: Boolean) {
        val repo = App.get().channels
        repo.setDemo(enabled)
        navBrowsing = false
        channelView.clearSearch()
        if (currentTab != TAB_CHANNELS) switchTab(TAB_CHANNELS)
        channelView.refresh()
        epgView.onChannelsChanged()
        channelView.post {
            if (currentTab == TAB_CHANNELS) {
                navBrowsing = false
                channelView.restoreFocus(null)
            }
        }
    }

    private fun openSources() {
        sourceOrigin = currentTab
        switchTab(TAB_SOURCES)
    }

    private fun closeSources() {
        val dest = if (sourceOrigin == TAB_SETTINGS) TAB_SETTINGS else TAB_CHANNELS
        switchTab(dest)
        if (dest == TAB_CHANNELS) channelView.restoreFocus(App.get().prefs.lastChannelId)
    }

    private fun openPlayer(channel: Channel, direct: Boolean = false) {
        if (returningFromPlayer) return
        if (currentTab in TAB_CHANNELS..TAB_RECENT) navBrowsing = false
        resumingAfterLoad = false
        returningFromPlayer = true
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_CHANNEL_ID, channel.id)
            putExtra(PlayerActivity.EXTRA_FAVORITES, !direct && currentTab == TAB_FAVORITES)
            putExtra(PlayerActivity.EXTRA_DEMO, App.get().channels.inDemo)
            if (!direct && currentTab == TAB_CHANNELS) putExtra(PlayerActivity.EXTRA_GROUP, channelView.selectedGroup)
        })
    }

    private var activeGuide = ""

    private fun syncSubscriptionGuide() {
        val app = App.get()
        val address = app.prefs.epgUrl
        if (activeGuide != address) {
            epgJob?.cancel()
            activeGuide = address
            updatePrograms()
        }
        if (app.prefs.autoUpdateEpg && address.isNotBlank() && !app.epg.loaded && epgJob?.isActive != true)
            refreshEpg(manual = false, silent = true)
    }

    private fun refreshAll(manual: Boolean, silent: Boolean = false, sourceId: String? = null) {
        if (App.get().channels.sources.isEmpty()) {
            if (!silent) showStatus("还没有播放源，请先在「设置 → 管理播放源」中添加")
            return
        }
        val pending = refreshJob?.isActive == true
        if (pending && (!manual || sourceId == null)) return
        // 添加第二个源时不能让仍在下载的第一个源落空。
        val target = if (pending) null else sourceId
        refreshJob?.cancel()
        refreshJob = scope.launch {
            channelView.showUpdate(true)
            sourcesView.showUpdate(true)
            val result = try {
                App.get().channelCache.await()
                App.get().channels.refreshAll(target)
            } finally {
                if (isActive) {
                    channelView.showUpdate(false)
                    sourcesView.showUpdate(false)
                }
            }
            tryResumeLast()
            channelView.refresh()
            sourcesView.refresh()
            epgView.onChannelsChanged()
            val app = App.get()
            syncSubscriptionGuide()
            if (!silent) {
                when {
                    result.ok + result.failed == 0 -> showStatus("所有播放源均已停用")
                    target != null && result.ok == 1 -> showStatus("已更新 ${result.updated.single().channelCount} 个频道")
                    result.ok > 0 && result.failed == 0 -> showStatus("已更新 ${app.channels.channels.size} 个频道")
                    result.ok > 0 -> showStatus("${result.ok} 个源更新成功，${result.failed} 个失败（已保留旧列表）")
                    app.channels.channels.isNotEmpty() || currentTab !in TAB_CHANNELS..TAB_RECENT ->
                        showStatus("更新失败：${result.updated.firstOrNull { it.enabled }?.lastError.orEmpty()}")
                }
            }
        }
    }

    private fun refreshEpg(manual: Boolean, silent: Boolean = false) {
        if (App.get().prefs.epgUrl.isBlank()) {
            if (!silent) showStatus("请先在设置中填写节目单地址")
            return
        }
        epgJob?.cancel()
        activeGuide = App.get().prefs.epgUrl
        epgJob = scope.launch {
            if (!silent) showStatus("正在更新节目单…")
            val ok = App.get().epg.refresh(force = manual)
            updatePrograms()
            if (!silent) {
                showStatus(if (ok) "节目单已更新" else "节目单更新失败：${App.get().epg.lastError}")
            }
        }
    }

    private fun showStatus(msg: String) {
        if (msg.isBlank()) return
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val TAB_CHANNELS = 1
        private const val TAB_FAVORITES = 2
        private const val TAB_RECENT = 3
        private const val TAB_EPG = 4
        private const val TAB_SETTINGS = 5
        private const val TAB_SOURCES = 6
    }
}
