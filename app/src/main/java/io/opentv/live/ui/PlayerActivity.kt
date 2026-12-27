// 2026-12-27 TideTV 修改：合并连续换台，约束备机、卡顿恢复及后台任务，支持 RTSP 单播。
package io.opentv.live.ui

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.media.MediaCodecList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnNextLayout
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.opentv.live.App
import io.opentv.live.BuildConfig
import io.opentv.live.R
import io.opentv.live.data.Channel
import io.opentv.live.data.DemoCatalog
import io.opentv.live.player.RouteSelection
import io.opentv.live.player.StreamFactory
import io.opentv.live.player.ChannelStepper
import io.opentv.live.player.FreeTVRenderersFactory
import io.opentv.live.player.FirstFrameWatch
import io.opentv.live.player.PlaybackMonitor
import io.opentv.live.player.HlsDecoderPolicy
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

@UnstableApi
class PlayerActivity : AppCompatActivity() {

    private val repo = App.get().channels
    private val prefs = App.get().prefs
    private val epg = App.get().epg

    private var menu: PlayerMenu? = null
    private lateinit var playerView: PlayerView
    private lateinit var player: ExoPlayer
    private lateinit var loading: View
    private lateinit var loadingText: TextView
    private lateinit var errorText: TextView
    private lateinit var bottomBar: View
    private lateinit var channelNumber: TextView
    private lateinit var channelName: TextView
    private lateinit var channelGroup: TextView
    private lateinit var clock: TextView
    private lateinit var dateText: TextView
    private lateinit var techInfo: TextView
    private lateinit var nowTitle: TextView
    private lateinit var nowTime: TextView
    private lateinit var progress: ProgressBar
    private lateinit var sidePanel: View
    private lateinit var sideList: RecyclerView
    private lateinit var sideCats: LinearLayout
    /** 二级菜单第一级：当前选中的频道分类，null 表示全部 */
    private var sideGroup: String? = null
    private var sideGroupInited = false
    private var sideGroups: List<String>? = null
    private var sideRange = IntRange.EMPTY
    private lateinit var numberBadge: TextView
    private lateinit var toastText: TextView
    private lateinit var actions: LinearLayout

    private val handler = Handler(Looper.getMainLooper())
    private val sideAdapter = SideAdapter()

    private var current: Channel? = null
    private var overlayVisible = false
    private var sideVisible = false
    private val scope = MainScope()
    private val monitor = PlaybackMonitor()
    private val decoderPolicy = HlsDecoderPolicy(Build.VERSION.SDK_INT)
    private val stepper = ChannelStepper()
    private val routes = RouteSelection()
    private var previousId = ""
    private var playingId = ""
    private var scopedIds: List<String>? = null
    private var scopedGroup: String? = null
    private var stopAt = 0L
    private val timedStop = Runnable {
        if (foreground && stopAt > 0L && SystemClock.elapsedRealtime() >= stopAt) finish()
    }
    private var centerPending = false
    private val longCenter = Runnable {
        if (centerPending && foreground) {
            centerPending = false
            consumeCenterUp = true
            showPlayMenu()
        }
    }
    private var foreground = false
    private var userPaused = false
    private var digits = StringBuilder()
    private var aspectIndex = 0
    /** 确认键按下后焦点会移到侧栏或按钮区，抬键不能再点击新焦点 */
    private var consumeCenterUp = false

    private var spare: ExoPlayer? = null
    private var spareChannel: Channel? = null
    private val preloadTask = Runnable { startPreload() }
    private val expireTask = Runnable { clearSpare() }
    private fun onPlaybackConfirmed() {
        val channel = current ?: return
        routes.remember(channel)
        if (channel.id == playingId) return
        if (playingId.isNotEmpty()) previousId = playingId
        playingId = channel.id
        repo.confirmPlayback(channel)
    }

    private fun zapList(): List<Channel> {
        val group = scopedGroup
        val ids = scopedIds
        return when {
            ids != null -> ids.mapNotNull(repo::findById)
            group != null -> repo.channelsIn(group, false, "")
            else -> repo.channels
        }
    }

    private fun previousChannel() {
        val target = repo.findById(previousId) ?: repo.recentChannels().firstOrNull { it.id != current?.id }
        if (target != null) tune(target) else showToast("还没有上一台")
    }

    private var retryFrom: Long? = null
    private val retryTask = Runnable {
        if (foreground && !userPaused && !monitor.exhausted) {
            current?.let { tune(it, manual = false, firstAttempt = retryFrom) }
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            val active = listener ?: return
            if (!foreground || userPaused) return
            val now = SystemClock.elapsedRealtime()
            val start = active.frameWatch
            if (!player.playWhenReady || player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                monitor.waitForFocus(now)
                start?.suspendUntil(now)
                handler.postDelayed(this, active.checkIntervalMs)
                return
            }
            if (start != null) {
                val video = player.videoFormat != null || player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                val surface = playerView.videoSurfaceView as? SurfaceView
                if (video && surface != null && !surface.holder.surface.isValid) {
                    start.suspendUntil(now)
                    monitor.waitForFocus(now)
                    handler.postDelayed(this, active.checkIntervalMs)
                    return
                }
                if (start.blocked(now, video, player.totalBufferedDuration)) {
                    if (active.warm) decoderPolicy.handoffBlocked()
                    fail("已有视频缓冲但未显示首帧。", firstFrameBlocked = true)
                    return
                }
            }
            if (monitor.stalled(now, player.isPlaying, player.currentPosition)) {
                fail("播放长时间没有进展，请检查网络或播放源。")
            } else {
                handler.postDelayed(this, active.checkIntervalMs)
            }
        }
    }

    /** 每次调台新建监听器，延迟到达的旧错误不能触发新频道重连。 */
    private var listener: TuneListener? = null
    private var firstFrameInfo: String? = null

    private inner class TuneListener(
        val startedAt: Long,
        val warm: Boolean,
        var frameWatch: FirstFrameWatch?
    ) : Player.Listener {
        val checkIntervalMs: Long get() = if (frameWatch != null) FirstFrameWatch.SAMPLE_MS else 1_000L

        override fun onPlaybackStateChanged(state: Int) {
            if (listener !== this || !foreground || userPaused) return
            when (state) {
                Player.STATE_BUFFERING -> {
                    handler.removeCallbacks(loadingDelayedCheck)
                    handler.postDelayed(loadingDelayedCheck, if (warm) 1_200L else 700L)
                }
                Player.STATE_READY -> {
                    hideLoading()
                    updateBars()
                    dumpTracks()
                }
                Player.STATE_IDLE -> Unit
                Player.STATE_ENDED -> fail("直播信号已断开。")
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (listener !== this || !foreground || userPaused) return
            if (isPlaying) {
                val tracks = player.currentTracks
                if (!tracks.isTypeSelected(C.TRACK_TYPE_VIDEO) && tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) {
                    frameWatch = null
                    onPlaybackConfirmed()
                }
                // 主画面真正可用再占第二路解码资源，保护首帧和低配电视。
                if (frameWatch == null) schedulePreload()
            } else {
                monitor.interrupted()
                clearSpare()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (listener !== this || !foreground || playWhenReady) return
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                userPaused = true
                detachPlayback()
                clearSpare()
                showToast("已暂停，按确认键继续")
            }
        }

        override fun onRenderedFirstFrame() {
            if (listener !== this || firstFrameInfo != null) return
            val hlsStartup = frameWatch != null
            frameWatch = null
            val cost = SystemClock.elapsedRealtime() - startedAt
            val mode = when {
                warm -> "预热接管"
                decoderPolicy.direct(hlsStartup) -> "兼容直连"
                else -> "直接连接"
            }
            firstFrameInfo = "$cost ms（$mode）"
            onPlaybackConfirmed()
            if (hlsStartup && player.isPlaying) schedulePreload()
            if (BuildConfig.DEBUG) android.util.Log.d("TideTV", "首帧 $firstFrameInfo")
        }

        override fun onPlayerError(error: PlaybackException) {
            if (listener !== this || !foreground || userPaused) return
            val channel = current
            if (channel != null && StreamFactory.detectedHls(player.currentMediaItem, error)) {
                handler.post {
                    if (listener === this && foreground && !userPaused)
                        tune(channel, manual = false, firstAttempt = startedAt)
                }
                return
            }
            val message = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "连接失败，请检查网络和播放地址。"
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> "无法识别视频格式，请检查播放地址或切换线路。"
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> "收到的视频或播放列表不完整，请切换线路。"
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "设备无法解码当前频道，请尝试较低清晰度或其他线路。"
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "解码器启动失败，请开启「单路播放」后重试。"
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "连接超时，请检查网络。"
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "服务器拒绝请求，播放源可能已失效。"
                else -> "无法播放该频道（${error.errorCodeName}）"
            }
            fail(message)
        }
    }

    /** 停止本次连接的所有工作，禁止失败回调相互叠加。 */
    private fun detachPlayback() {
        listener?.let { player.removeListener(it) }
        listener = null
        handler.removeCallbacks(retryTask)
        retryFrom = null
        handler.removeCallbacks(watchdog)
        handler.removeCallbacks(preloadTask)
        hideLoading()
    }

    private fun fail(message: String, firstFrameBlocked: Boolean = false) {
        val failed = listener ?: return
        detachPlayback()
        player.stop()
        clearSpare()
        val delay = monitor.retryDelayMs(firstFrameBlocked)
        if (delay == null) {
            errorText.text = getString(R.string.play_failed_limit,message)
            errorText.visibility = View.VISIBLE
            if (!sideVisible) hideBars()
        } else {
            val channel = current ?: return
            // 首次有数据无画面时原线路立即重开。第二次仍可按偏好切备用线路。
            val restart = firstFrameBlocked && monitor.retries == 1
            val switched = !restart && routes.advance(channel, prefs.autoRoutes)
            val status = when {
                switched -> "正在切换到线路 ${routes.index + 1}"
                firstFrameBlocked -> "正在恢复画面"
                else -> "播放中断，正在重连"
            }
            showToast("$status（${monitor.retries}/${PlaybackMonitor.MAX_RETRIES}）")
            retryFrom = failed.startedAt.takeIf { firstFrameInfo == null }
            handler.postDelayed(retryTask, if (switched) 350L else delay)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        hideSystemUi()

        playerView = findViewById(R.id.player)
        loading = findViewById(R.id.loading)
        loadingText = findViewById(R.id.loadingText)
        errorText = findViewById(R.id.errorText)
        bottomBar = findViewById(R.id.bottomBar)
        channelNumber = findViewById(R.id.channelNumber)
        channelName = findViewById(R.id.channelName)
        channelGroup = findViewById(R.id.channelGroup)
        clock = findViewById(R.id.clock)
        dateText = findViewById(R.id.dateText)
        techInfo = findViewById(R.id.techInfo)
        nowTitle = findViewById(R.id.nowTitle)
        nowTime = findViewById(R.id.nowTime)
        if (Ui.compact(this)) {
            channelName.textSize = 20f
            channelName.maxWidth = Ui.dpi(this, 210f)
            nowTitle.textSize = 14f
            dateText.visibility = View.GONE
            clock.textSize = 18f
            techInfo.maxWidth = Ui.dpi(this, 120f)
            techInfo.maxLines = 1
            techInfo.ellipsize = android.text.TextUtils.TruncateAt.END
        }
        progress = findViewById(R.id.progress)
        sidePanel = findViewById(R.id.sidePanel)
        Ui.clipRound(sidePanel, this)
        sideList = findViewById(R.id.sideList)
        sideCats = findViewById(R.id.sideCats)
        numberBadge = findViewById(R.id.numberBadge)
        toastText = findViewById(R.id.toastText)
        actions = findViewById(R.id.actions)

        sideList.layoutManager = LinearLayoutManager(this)
        sideList.adapter = sideAdapter
        sideList.itemAnimator = null

        playerView.setKeepContentOnPlayerReset(prefs.keepLastFrame)
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        // 触屏设备单击画面唤起/收起控制条；侧栏打开时单击画面只关闭侧栏
        playerView.setOnClickListener {
            when {
                sideVisible -> hideSide()
                overlayVisible -> hideBars()
                else -> showBars(focusActions = true)
            }
        }
        // 侧栏保持电视端的 400dp 上限，窄屏则使用扣除边距后的可用宽度
        sidePanel.layoutParams = sidePanel.layoutParams.apply {
            width = minOf(
                Ui.dpi(this@PlayerActivity, 400f),
                resources.displayMetrics.widthPixels - Ui.dpi(this@PlayerActivity, 32f)
            )
        }

        player = buildPlayer()
        playerView.player = player

        buildActions()
        hideBars()

        // 系统可能直接恢复播放页，此时首页还没有完成频道缓存加载。
        val id = savedInstanceState?.getString(EXTRA_CHANNEL_ID)
            ?: intent.getStringExtra(EXTRA_CHANNEL_ID).orEmpty()
        userPaused = savedInstanceState?.getBoolean(STATE_PAUSED) == true
        stopAt = savedInstanceState?.getLong("stop_at") ?: 0L
        scope.launch {
            App.get().channelCache.await()
            if (isFinishing) return@launch
            if (intent.getBooleanExtra(EXTRA_DEMO, false) && repo.sources.isEmpty()) repo.setDemo(true)
            current = repo.findById(id) ?: repo.findById(prefs.lastChannelId) ?: repo.channels.firstOrNull()
            scopedGroup = intent.getStringExtra(EXTRA_GROUP)
            if (intent.getBooleanExtra(EXTRA_FAVORITES, false)) {
                scopedIds = repo.channelsIn(null, true, "").map { it.id }
            }
            val target = current
            if (target == null) {
                finish()
                return@launch
            }
            routes.select(target, savedInstanceState?.getInt("route"))
            resumePlayback()
        }
    }

    private val clockTask = object : Runnable {
        override fun run() {
            updateClock()
            updateEpgProgress()
            handler.postDelayed(this, 20_000)
        }
    }

    private fun buildActions() {
        actions.removeAllViews()
        listOf(
            "频道列表" to { toggleSide() },
            "音轨" to { showAudioTracks() },
            "画面比例" to { cycleAspect() },
            "播放信息" to { showPlayInfo() },
            "收藏" to { toggleFavorite() },
            "更多" to { showPlayMenu() }
        ).forEach { (label, action) ->
            val tv = Ui.actionButton(this, label)
            tv.setOnClickListener { action() }
            actions.addView(tv)
        }
    }

    private val lowRam = App.get().capacity.limited

    // 跟随播放器实例记录实际初始化的解码器，预热机接管时仍然准确。
    private class DecoderState(private val policy: HlsDecoderPolicy) : AnalyticsListener {
        var video: String? = null
        var audio: String? = null
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long
        ) {
            video = decoderName
            policy.decoderStarted(decoderName)
        }
        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long
        ) { audio = decoderName }
        override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
            if (video == decoderName) video = null
        }
        override fun onAudioDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
            if (audio == decoderName) audio = null
        }
    }

    private val decoders = java.util.IdentityHashMap<ExoPlayer, DecoderState>()

    private fun buildPlayer(): ExoPlayer {
        val renderers = FreeTVRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
        val loadControl = DefaultLoadControl.Builder()
            // 主备可互换，两台使用相同的起播阈值，避免接管后下一次冷启动变慢。
            .setBufferDurationsMs(1_500, if (lowRam) 8_000 else 15_000, 400, 1_000)
            .setTargetBufferBytes(if (lowRam) 12 * 1024 * 1024 else 24 * 1024 * 1024)
            .build()
        return ExoPlayer.Builder(this, renderers)
            .setLoadControl(loadControl)
            .setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build().also { engine ->
                val decoderState = DecoderState(decoderPolicy)
                decoders[engine] = decoderState
                engine.addAnalyticsListener(decoderState)
            }
    }

    private fun tune(
        requested: Channel, manual: Boolean = true, route: Int? = null, firstAttempt: Long? = null
    ) {
        if (!foreground) return
        // 首页异步刷新可能已更新签名地址，按稳定 ID 取最新可用的频道。
        val channel = repo.findById(requested.id) ?: requested
        val attemptAt = SystemClock.elapsedRealtime()
        val startedAt = firstAttempt ?: attemptAt
        detachPlayback()
        if (manual) {
            cancelSelection()
            if (sideVisible) hideSide()
            sideGroupInited = false
        }
        if (manual || routes.index !in 0 until channel.routeCount) routes.select(channel, route)
        if (scopedGroup != null && channel.groupName != scopedGroup) scopedGroup = null
        if (scopedIds?.contains(channel.id) == false) scopedIds = null
        // 每次连接单独计时。信息页保留从本次调台开始到实际出画的总等待。
        monitor.begin(attemptAt, manual)
        firstFrameInfo = null
        current = channel
        userPaused = false
        errorText.visibility = View.GONE
        toastText.visibility = View.GONE
        handler.removeCallbacks(toastRunnable)
        handler.removeCallbacks(expireTask)
        val stream = channel.routeAt(routes.index)
        val hls = StreamFactory.isHls(stream)
        val singleDecoder = decoderPolicy.direct(hls)
        val warm = !singleDecoder && promoteSpare(stream)
        if (!warm) {
            clearSpare()
            val mediaSource = StreamFactory.create(stream)
            if (mediaSource == null) {
                // 地址不支持也必须停掉上一频道，避免错误画面下仍播出旧声音。
                player.stop()
                player.clearMediaItems()
                updateBars()
                if (channel.routeCount > 1 && prefs.autoRoutes && monitor.retries < PlaybackMonitor.MAX_RETRIES) {
                    routes.advance(channel, true)
                    val wait = monitor.retryDelayMs() ?: return
                    retryFrom = startedAt
                    showToast("线路不支持，尝试线路 ${routes.index + 1}")
                    handler.postDelayed(retryTask, minOf(350L, wait))
                } else {
                    errorText.setText(R.string.unsupported_source)
                    errorText.visibility = View.VISIBLE
                }
                return
            }
            if (singleDecoder && player.playbackState != Player.STATE_IDLE) {
                player.stop()
            }
            player.setMediaSource(mediaSource)
        }

        player.repeatMode = if (DemoCatalog.isSample(channel)) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        startPlayback(startedAt, warm, prepare = !warm, watchFrame = hls)
    }

    private fun startPlayback(startedAt: Long, warm: Boolean, prepare: Boolean, watchFrame: Boolean) {
        val watch = if (watchFrame) FirstFrameWatch(SystemClock.elapsedRealtime()) else null
        val active = TuneListener(startedAt, warm, watch)
        listener = active
        player.addListener(active)
        handler.postDelayed(watchdog, active.checkIntervalMs)
        if (prepare) player.prepare()
        player.play()
        // setMediaSource 可立即切换到 BUFFERING，接管备机又可能直接是 READY。
        // 两种状态均可能在注册监听器之前发生。
        active.onPlaybackStateChanged(player.playbackState)
        if (listener !== active) return
        updateBars()
        if (!sideVisible && menu == null && !focusInsideOverlay()) showBars(focusActions = false)
    }

    /** 只接管已准备完成且来源未变的频道，旧主机静音停流后留作备机。 */
    private fun promoteSpare(channel: Channel): Boolean {
        val warm = spare ?: return false
        if (channel != spareChannel || warm.playbackState != Player.STATE_READY ||
            warm.playerError != null || prefs.singleConnection || !prefs.preloadNext) return false

        val old = player
        old.pause()
        old.stop()
        old.clearMediaItems()
        old.volume = 0f
        spare = old
        spareChannel = null
        warm.trackSelectionParameters = old.trackSelectionParameters
        warm.volume = 1f
        player = warm
        playerView.player = warm
        return true
    }

    private fun schedulePreload() {
        handler.removeCallbacks(preloadTask)
        if (!lowRam && !prefs.singleConnection && prefs.preloadNext && monitor.retries == 0) {
            handler.postDelayed(preloadTask, PRELOAD_DELAY_MS)
        } else {
            clearSpare()
        }
    }

    private fun clearSpare() {
        handler.removeCallbacks(preloadTask)
        handler.removeCallbacks(expireTask)
        spare?.let { decoders.remove(it); it.release() }
        spare = null
        spareChannel = null
    }

    /** 主机实际播放一段时间后再预热。备机只在短时间内保留，避免直播陈旧、长连占流量。 */
    private fun startPreload() {
        val cur = current ?: return
        val list = zapList()
        val idx = if (list === repo.channels) repo.indexOf(cur) else list.indexOfFirst { it.id == cur.id }
        if (!foreground || !player.isPlaying || !prefs.preloadNext || prefs.singleConnection || lowRam ||
            list.size < 2 || idx !in list.indices || cur.url.startsWith("rtsp:", true)) {
            clearSpare()
            return
        }
        val candidate = list[(idx + stepper.direction + list.size) % list.size]
        val next = candidate.routeAt(routes.preferredIndex(candidate))
        if (decoderPolicy.direct(StreamFactory.isHls(next))) {
            clearSpare()
            return
        }
        // 避免提前建立摄像头会话，也不重复连接同一条流。
        val src = if (next.url.startsWith("rtsp:", true) || next.url == cur.url) null
            else StreamFactory.create(next)
        if (src == null) {
            clearSpare()
            return
        }
        val p = spare ?: buildPlayer().also { spare = it }
        p.volume = 0f
        p.playWhenReady = false
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .build()
        p.setMediaSource(src)
        p.prepare()
        spareChannel = next
        handler.removeCallbacks(expireTask)
        handler.postDelayed(expireTask, 12_000)
    }

    private fun dumpTracks() {
        if (!BuildConfig.DEBUG) return
        val desc = player.currentTracks.groups.joinToString(" | ") { g ->
            "type=${g.type}" + (0 until g.length).joinToString("") { i ->
                "[${g.getTrackFormat(i).sampleMimeType} supported=${g.isTrackSupported(i)}]"
            }
        }
        android.util.Log.d("TideTV", "tracks => $desc")
    }

    private val loadingDelayedCheck = Runnable {
        if (foreground && !userPaused && listener != null && player.playbackState == Player.STATE_BUFFERING) {
            showLoading()
        }
    }

    private fun showLoading(text: String = "正在连接…") {
        loadingText.text = text
        loading.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        handler.removeCallbacks(loadingDelayedCheck)
        loading.visibility = View.GONE
    }

    private fun updateBars() {
        val c = current ?: return
        channelNumber.text = String.format(Locale.CHINA, "%03d", c.number)
        channelName.text = c.name
        findViewById<TextView>(R.id.broadcastTag).apply {
            val sample = DemoCatalog.isSample(c)
            text = if (sample) "体验" else "直播"
            setBackgroundResource(if (sample) R.drawable.bg_badge else R.drawable.bg_live_chip)
        }
        channelGroup.text = when {
            DemoCatalog.isSample(c) -> "离线体验 · 循环播放"
            c.routeCount > 1 -> "${c.groupName}  ·  线路 ${routes.index + 1}/${c.routeCount}"
            scopedIds != null -> "我的收藏  ·  ${c.groupName}"
            else -> c.groupName
        }
        (actions.getChildAt(4) as? TextView)?.text = if (prefs.isFavorite(c.id)) "取消收藏" else "收藏"
        updateClock()
        techInfo.text = techSummary()
        updateEpgProgress()
    }

    private fun updateClock() {
        val now = System.currentTimeMillis()
        clock.text = Ui.hhmm(now)
        dateText.text = java.text.SimpleDateFormat("EEE M月d日", Locale.CHINA).format(java.util.Date(now))
    }

    /** 右下角技术信息：分辨率 · 帧率 · 编码 · 声道 · 码率 */
    private fun techSummary(): String {
        val video = player.videoFormat
        val audio = player.audioFormat
        val compact = Ui.compact(this)
        val parts = ArrayList<String>()
        video?.let { f ->
            if (f.height > 0) parts.add(resolutionText(f.height, f.width))
            if (!compact && f.frameRate > 0) parts.add("${f.frameRate.toInt()}帧")
            videoCodec(f.sampleMimeType)?.let { parts.add(it) }
            if (!compact && f.bitrate > 0) parts.add(String.format(Locale.CHINA, "%.1f Mbps", f.bitrate / 1_000_000f))
        }
        if (!compact || parts.isEmpty()) audio?.let { f ->
            when (val channels = f.channelCount) {
                1 -> parts.add("单声道")
                2 -> parts.add("立体声")
                in 3..32 -> parts.add("$channels 声道")
                else -> Unit
            }
        }
        return parts.joinToString(" · ")
    }

    private fun resolutionText(height: Int, width: Int): String = when {
        height >= 2000 -> "4K"
        height >= 1000 -> "1080p"
        height >= 700 -> "720p"
        height in 1..699 -> "${height}p"
        else -> "${width}×${height}"
    }

    private fun videoCodec(mime: String?): String? = when (mime) {
        androidx.media3.common.MimeTypes.VIDEO_H264 -> "H.264"
        androidx.media3.common.MimeTypes.VIDEO_H265 -> "H.265"
        androidx.media3.common.MimeTypes.VIDEO_AV1 -> "AV1"
        androidx.media3.common.MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
        androidx.media3.common.MimeTypes.VIDEO_MP4V -> "MPEG-4"
        else -> null
    }

    private fun updateEpgProgress() {
        val c = current ?: return
        val (now, next) = epg.nowNext(c)
        if (now == null) {
            nowTitle.text = ""
            nowTime.setText(R.string.no_program)
            progress.visibility = View.GONE
            return
        }
        progress.visibility = View.VISIBLE
        nowTitle.text = now.title
        val range = "${Ui.hhmm(now.start)} - ${Ui.hhmm(now.stop)}"
        nowTime.text = if (Ui.compact(this)) range else next?.let { "$range · 接下来 ${Ui.hhmm(it.start)} ${it.title}" } ?: range
        val total = (now.stop - now.start).coerceAtLeast(1)
        val pos = (System.currentTimeMillis() - now.start).coerceIn(0, total)
        progress.progress = (pos * 1000 / total).toInt()
    }

    private fun showBars(focusActions: Boolean = true) {
        if (!overlayVisible) Ui.enterOverlay(bottomBar, 0f, 9f)
        overlayVisible = true
        bottomBar.visibility = View.VISIBLE
        val controller = findViewById<View>(R.id.actionStrip)
        controller.visibility = if (focusActions) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.remoteHint).apply {
            visibility = if (focusActions) View.GONE else View.VISIBLE
            text = if (stopAt > 0L) "定时停止  ·  剩余 ${(stopAt - SystemClock.elapsedRealtime() + 59_999) / 60_000} 分钟"
                else "上下换台    ·    确认选台    ·    长按确认打开播放选项"
        }
        // 自动亮出的信息条不抢焦点，否则上下键会被按钮吃掉，无法连续换台
        (bottomBar as android.view.ViewGroup).descendantFocusability =
            if (focusActions) android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            else android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        if (focusActions) actions.getChildAt(0)?.requestFocus()
        scheduleHide()
    }

    /** 焦点是否在叠加层的按钮上（此时 D-pad 应交给控件自己导航） */
    private fun focusInsideOverlay(): Boolean {
        val f = currentFocus ?: return false
        var p: android.view.ViewParent? = f.parent
        while (p != null) {
            if (p === bottomBar || p === sidePanel) return true
            p = p.parent
        }
        return false
    }

    private fun hideBars() {
        overlayVisible = false
        bottomBar.visibility = View.GONE
        handler.removeCallbacks(hideRunnable)
        currentFocus?.clearFocus()
    }

    private val hideRunnable = Runnable {
        if (!sideVisible) hideBars()
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, 3000)
    }

    private fun toggleSide() {
        sideVisible = !sideVisible
        sidePanel.visibility = if (sideVisible) View.VISIBLE else View.GONE
        if (sideVisible) Ui.enterOverlay(sidePanel, -18f, 0f)
        if (sideVisible) {
            // 首次打开时默认定位到当前频道所在分类
            if (!sideGroupInited) {
                sideGroupInited = true
                sideGroup = if (scopedIds != null) FAVORITE_GROUP else scopedGroup
            }
            sideGroup = sideGroup?.takeIf { it in repo.groups || it == FAVORITE_GROUP || it == RECENT_GROUP }
            buildSideCats()
            updateSideList()
            // 打开时默认操作频道列表；分类行要按上键才接管焦点
            setSideChipsFocusable(false)
            hideBars()
            val index = sideAdapter.indexOf(current?.id.orEmpty()).coerceAtLeast(0)
            focusSideRow(index)
            sideCats.doOnNextLayout {
                if (!sideVisible) return@doOnNextLayout
                val selected = (0 until sideCats.childCount)
                    .map { sideCats.getChildAt(it) }.firstOrNull { it.isSelected }
                (sideCats.parent as? android.widget.HorizontalScrollView)?.scrollTo(selected?.left ?: 0, 0)
            }
        } else {
            setSideChipsFocusable(false)
            sideList.clearFocus()
        }
    }

    /** 分类芯片默认不可聚焦，避免打开侧栏时被系统自动选中而误切分类 */
    private fun setSideChipsFocusable(on: Boolean) {
        for (i in 0 until sideCats.childCount) {
            sideCats.getChildAt(i).isFocusable = on
        }
    }

    /** 二级菜单第一级：频道分类，光标移到哪就切到哪一类 */
    private fun groupKey(index: Int, groups: List<String>): String? = when (index) {
        0 -> null
        1 -> FAVORITE_GROUP
        2 -> RECENT_GROUP
        else -> groups[index - 3]
    }

    private fun buildSideCats() {
        val groups = repo.groups
        val index = when (sideGroup) {
            null -> 0
            FAVORITE_GROUP -> 1
            RECENT_GROUP -> 2
            else -> groups.indexOf(sideGroup) + 3
        }
        if (sideGroups != groups || index !in sideRange) {
            sideGroups = groups
            sideRange = GroupStrip.range(groups.size + 3, index)
            sideCats.removeAllViews()
            for (i in sideRange) {
                val key = groupKey(i, groups)
                val label = when (key) {
                    null -> "全部"
                    FAVORITE_GROUP -> "收藏"
                    RECENT_GROUP -> "最近"
                    else -> key
                }
                addSideChip(label, key)
            }
        }
        syncSideCats()
    }

    /** 只同步选中态，不重建视图，避免重建时焦点被自动塞给某个芯片 */
    private fun syncSideCats() {
        for (i in 0 until sideCats.childCount) {
            val chip = sideCats.getChildAt(i)
            chip.isSelected = chip.tag == sideGroup
        }
    }

    private fun addSideChip(label: String, key: String?) {
        val chip = Ui.chip(this, label)
        chip.maxWidth = Ui.dpi(this, 230f)
        chip.setSingleLine()
        chip.ellipsize = android.text.TextUtils.TruncateAt.END
        chip.tag = key
        chip.isSelected = sideGroup == key
        chip.isFocusable = false
        chip.setOnClickListener { selectSideGroup(key) }
        chip.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) selectSideGroup(key)
        }
        sideCats.addView(chip)
    }

    private fun selectSideGroup(key: String?) {
        if (sideGroup == key) return
        sideGroup = key
        syncSideCats()
        updateSideList()
        (sideList.layoutManager as? LinearLayoutManager)?.scrollToPosition(0)
    }

    private fun updateSideList() {
        val channels = sideChannels()
        sideAdapter.submit(channels, current?.id.orEmpty())
        findViewById<TextView>(R.id.sideTitle).text = when {
            channels.isNotEmpty() -> "${channels.size} 个频道   ·   左右切换分组，上下选台"
            sideGroup == FAVORITE_GROUP -> "还没有收藏  ·  长按播放画面的确认键可收藏"
            sideGroup == RECENT_GROUP && !prefs.rememberRecent -> "观看记录已关闭，可在设置中开启"
            else -> "暂无频道  ·  按左右键切换分组"
        }
    }

    /** 等待 RecyclerView 真正布局完成，避免延时固定毫秒数后仍无法取得目标行。 */
    private fun focusSideRow(index: Int) {
        if (index !in 0 until sideAdapter.itemCount) {
            focusSideChips()
            return
        }
        val group = sideGroup
        val lm = sideList.layoutManager as LinearLayoutManager
        sideList.doOnNextLayout {
            if (!foreground || !sideVisible || group != sideGroup) return@doOnNextLayout
            if (lm.findViewByPosition(index)?.requestFocus() == true) {
                setSideChipsFocusable(false)
            }
        }
        lm.scrollToPositionWithOffset(index, if (index == 0) 0 else Ui.dpi(this, 64f))
    }

    private fun sideChannels(): List<Channel> = when (sideGroup) {
        FAVORITE_GROUP -> repo.channelsIn(null, true, "")
        RECENT_GROUP -> repo.recentChannels()
        else -> repo.channelsIn(sideGroup, false, "")
    }

    /** 焦点是否落在分类芯片行上 */
    private fun focusInSideCats(): Boolean = currentFocus?.parent === sideCats

    /** 芯片行内左右移动分类；到头就停住，不让焦点逃出侧栏 */
    private fun moveSideChip(delta: Int) {
        if (!focusInSideCats()) focusSideChips()
        if (!focusInSideCats()) return
        val chip = currentFocus ?: return
        val i = sideCats.indexOfChild(chip)
        if (i < 0) return
        val groups = sideGroups ?: return
        val index = i + sideRange.first
        val next = GroupStrip.advance(groups.size + 3, index, delta)
        if (next == index) return
        if (next in sideRange) {
            sideCats.getChildAt(next - sideRange.first).requestFocus()
        } else {
            selectSideGroup(groupKey(next, groups))
            buildSideCats()
            focusSideChips()
            sideCats.doOnNextLayout {
                val focused = sideCats.focusedChild ?: return@doOnNextLayout
                (sideCats.parent as? android.widget.HorizontalScrollView)?.scrollTo(focused.left, 0)
            }
        }
    }

    /**
     * 在频道列表内逐行移动焦点。到达边界返回 false，由调用方决定是否进入分类行。
     * 目标行尚未布局时先滚动，再在下一帧把焦点落过去。
     */
    private fun moveSideChannel(delta: Int): Boolean {
        val focused = sideList.findFocus() ?: return false
        val holder = sideList.findContainingViewHolder(focused) ?: return false
        val position = holder.bindingAdapterPosition
        if (position == RecyclerView.NO_POSITION) return false
        val target = position + delta
        if (target !in 0 until sideAdapter.itemCount) return false

        val lm = sideList.layoutManager as? LinearLayoutManager ?: return false
        lm.findViewByPosition(target)?.let { return it.requestFocus() }
        lm.scrollToPosition(target)
        val group = sideGroup
        sideList.doOnNextLayout {
            if (foreground && sideVisible && group == sideGroup && !focusInSideCats()) {
                lm.findViewByPosition(target)?.requestFocus()
            }
        }
        return true
    }

    /** 从频道列表第一行按上键进入分类行，落在当前选中的分类上 */
    private fun focusSideChips() {
        setSideChipsFocusable(true)
        val target = (0 until sideCats.childCount)
            .map { sideCats.getChildAt(it) }
            .firstOrNull { it.tag == sideGroup }
            ?: sideCats.getChildAt(0)
        if (!target.requestFocus()) setSideChipsFocusable(false)
    }

    private fun hideSide() {
        sideVisible = false
        sidePanel.visibility = View.GONE
        setSideChipsFocusable(false)
        sideList.clearFocus()
    }

    private fun cycleAspect() {
        aspectIndex = (aspectIndex + 1) % 3
        playerView.resizeMode = when (aspectIndex) {
            0 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
            1 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
        val label = when (aspectIndex) {
            0 -> "适应画面"
            1 -> "铺满裁切"
            else -> "拉伸填满"
        }
        showToast("画面比例：$label")
    }

    private fun toggleFavorite() {
        val c = current ?: return
        val added = prefs.toggleFavorite(c.id)
        if (scopedIds != null) scopedIds = if (added) repo.channelsIn(null, true, "").map { it.id } else null
        updateBars()
        showToast(if (added) "已收藏 ${c.name}" else "已取消收藏 ${c.name}")
    }

    private fun cancelSelection() {
        handler.removeCallbacks(zapTask)
        handler.removeCallbacks(numberRunnable)
        stepper.take()
        digits.setLength(0)
        numberBadge.visibility = View.GONE
    }

    /** 命中备机直接接管，冷切时短暂等候，长按只请求最后停留的频道。 */
    private fun zap(delta: Int, repeated: Boolean) {
        val choices = zapList()
        if (choices.size == 1 && (scopedGroup != null || scopedIds != null)) {
            showToast("这个分组只有一台，按确认键切换分组")
            return
        }
        val next = stepper.step(choices, current ?: return, delta) ?: return
        digits.setLength(0)
        handler.removeCallbacks(numberRunnable)
        handler.removeCallbacks(zapTask)
        if (next.id == spareChannel?.id && spare?.playbackState == Player.STATE_READY) {
            zapTask.run()
        } else {
            numberBadge.text = String.format(Locale.CHINA, "%03d", next.number)
            numberBadge.visibility = View.VISIBLE
            handler.postDelayed(zapTask, stepper.delayMs(repeated))
        }
    }

    private val zapTask = Runnable {
        numberBadge.visibility = View.GONE
        val next = stepper.take() ?: return@Runnable
        if (next.id != current?.id || listener == null || userPaused) tune(next)
    }

    private fun onDigit(digit: Char) {
        handler.removeCallbacks(zapTask)
        stepper.take()
        digits.append(digit)
        numberBadge.text = digits.toString()
        numberBadge.visibility = View.VISIBLE
        handler.removeCallbacks(numberRunnable)
        val wait = ChannelNumber.waitMs(digits.toString(), repo.channels.size)
        if (wait == 0L) numberRunnable.run() else handler.postDelayed(numberRunnable, wait)
    }

    private val numberRunnable = Runnable {
        val input = digits.toString()
        val channels = repo.channels
        val value = ChannelNumber.target(input, channels.size)
        cancelSelection()
        if (value != null) tune(channels[value - 1]) else showToast("没有 $input 号频道")
    }

    private fun adjustVolume(up: Boolean) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        showToast("音量 ${cur * 100 / max}%")
    }

    private fun showToast(text: String) {
        toastText.text = text
        toastText.visibility = View.VISIBLE
        handler.removeCallbacks(toastRunnable)
        handler.postDelayed(toastRunnable, 2200)
    }

    private val toastRunnable = Runnable {
        if (userPaused) {
            toastText.text = "已暂停，按确认键继续"
        } else {
            toastText.visibility = View.GONE
        }
    }

    private fun showAudioTracks() {
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (groups.isEmpty()) {
            showToast("当前频道没有可切换的音轨")
            return
        }
        val labels = ArrayList<String>()
        labels.add("自动选择")
        val refs = ArrayList<Pair<androidx.media3.common.TrackGroup, Int>>()
        groups.forEach { group ->
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val lang = format.language?.let { Locale.forLanguageTag(it).displayLanguage } ?: "未知语言"
                val channels = if (format.channelCount > 0) "${format.channelCount} 声道" else ""
                labels.add("${lang} · ${format.sampleMimeType ?: "音频"} $channels".trim())
                refs.add(group.mediaTrackGroup to i)
            }
        }
        showMenu("选择音轨", labels) { which ->
            val params = player.trackSelectionParameters.buildUpon()
            if (which == 0) {
                params.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                params.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            } else {
                val (group, index) = refs[which - 1]
                params.setOverrideForType(TrackSelectionOverride(group, index))
            }
            player.trackSelectionParameters = params.build()
            showToast("音轨已切换：${labels[which]}")
        }
    }

    private fun showPlayInfo() {
        val c = current ?: return
        val active = decoders[player]
        val sb = StringBuilder()
        sb.append("频道　").append(c.name).append('\n')
        sb.append("分组　").append(c.groupName).append('\n')
        // RTSP 用户名和密码以及 HTTP 鉴权参数不在大屏上展示。
        if (DemoCatalog.isSample(c)) sb.append("来源　内置离线体验短片\n")
        else sb.append("主机　").append(Uri.parse(c.routeAt(routes.index).url).host.orEmpty()).append('\n')
        if (c.routeCount > 1) sb.append("线路　${routes.index + 1} / ${c.routeCount}\n")
        sb.append("状态　").append(if (userPaused) "已暂停" else stateName()).append('\n')
        sb.append("首帧　").append(firstFrameInfo ?: "尚未显示").append('\n')
        sb.append("重试　").append(monitor.retries).append(" / ").append(PlaybackMonitor.MAX_RETRIES).append('\n')

        player.videoFormat?.let { f ->
            sb.append("\n视频　").append(f.sampleMimeType ?: "未知").append('\n')
            if (f.width > 0) sb.append("分辨率　").append(f.width).append('x').append(f.height).append('\n')
            if (f.frameRate > 0) sb.append("帧率　").append(String.format(Locale.CHINA, "%.2f fps", f.frameRate)).append('\n')
            if (f.bitrate > 0) sb.append("码率　").append(f.bitrate / 1000).append(" kbps\n")
            sb.append("解码　").append(decoderName(active?.video)).append('\n')
        }
        player.audioFormat?.let { f ->
            sb.append("\n音频　").append(f.sampleMimeType ?: "未知").append('\n')
            if (f.channelCount > 0) sb.append("声道　").append(f.channelCount).append('\n')
            if (f.sampleRate > 0) sb.append("采样率　").append(f.sampleRate).append(" Hz\n")
            if (f.bitrate > 0) sb.append("码率　").append(f.bitrate / 1000).append(" kbps\n")
            sb.append("语言　").append(f.language ?: "未标注").append('\n')
            sb.append("解码　").append(decoderName(active?.audio)).append('\n')
        }
        val buffered = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0)
        sb.append("\n缓冲　").append(buffered).append(" ms\n")
        sb.append("播放器　Media3 / ExoPlayer\n")
        sb.append("应用版本　").append(io.opentv.live.BuildConfig.VERSION_NAME)

        showMenu("播放信息", listOf("关闭"), sb.toString()) { }
    }

    /** 复用播放窗口，避免部分电视新建 Dialog 时焦点没有交给新窗口。 */
    private fun showMenu(title: String, options: List<String>, info: String? = null, choose: (Int) -> Unit) {
        showChoices(title, options.mapIndexed { i, text -> PlayerMenu.Choice(text, 0) { choose(i) } }, info)
    }

    private fun showChoices(title: String, options: List<PlayerMenu.Choice>, info: String? = null) {
        cancelSelection()
        hideSide()
        hideBars()
        menu?.dismiss()
        menu = PlayerMenu(this, title, options, info) { menu = null }
    }

    private fun stateName(): String = when (player.playbackState) {
        Player.STATE_BUFFERING -> "缓冲中"
        Player.STATE_READY -> if (player.isPlaying) "播放中" else "已暂停"
        Player.STATE_ENDED -> "已结束"
        else -> "空闲"
    }

    private fun decoderName(name: String?): String {
        if (name.isNullOrBlank()) return "尚未报告"
        val type = when {
            name == "Mp2Decoder" -> "（JLayer 软解）"
            name.startsWith("OMX.google.") || name.startsWith("c2.android.") -> "（软解）"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> runCatching {
                val info = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { it.name == name }
                when {
                    info?.isHardwareAccelerated == true -> "（硬解）"
                    info?.isSoftwareOnly == true -> "（软解）"
                    else -> ""
                }
            }.getOrDefault("")
            else -> ""
        }
        return name + type
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val center = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (centerPending && center) {
            if (event.isLongPress) {
                handler.removeCallbacks(longCenter)
                longCenter.run()
                return true
            }
            if (event.action == KeyEvent.ACTION_UP) {
                handler.removeCallbacks(longCenter)
                centerPending = false
                if (!event.isCanceled) toggleSide()
            }
            return true
        }
        if (consumeCenterUp && (event.action == KeyEvent.ACTION_UP || event.repeatCount > 0) &&
            event.keyCode in listOf(
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER
            )
        ) {
            if (event.action == KeyEvent.ACTION_UP) consumeCenterUp = false
            return true
        }
        if (!center && centerPending && event.action == KeyEvent.ACTION_DOWN) {
            centerPending = false
            handler.removeCallbacks(longCenter)
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            val visibleMenu = menu
            if (visibleMenu != null) {
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
                    event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) consumeCenterUp = true
                if (visibleMenu.handle(event)) return true
            }
            if (current == null) return super.dispatchKeyEvent(event)
            val overlayFocus = focusInsideOverlay()
            if (overlayFocus && !sideVisible) scheduleHide()
            if (numberBadge.visibility == View.VISIBLE) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_BACK -> {
                        cancelSelection()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (digits.isEmpty()) zapTask.run() else numberRunnable.run()
                        consumeCenterUp = true
                        return true
                    }
                }
            }
            // 侧栏打开时方向键全部由侧栏接管：上=分类行、下=频道列表、左右=切分类
            if (sideVisible) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
                    KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        val up = event.keyCode == KeyEvent.KEYCODE_PAGE_UP || event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP
                        val delta = if (up) -1 else 1
                        if (focusInSideCats()) {
                            moveSideChip(delta * (GroupStrip.MAX_VISIBLE - 1))
                        } else if (sideAdapter.itemCount > 0) {
                            val position = sideList.focusedChild?.let { sideList.getChildAdapterPosition(it) } ?: 0
                            val page = (sideList.childCount - 1).coerceAtLeast(1)
                            focusSideRow(GroupStrip.advance(sideAdapter.itemCount, position, delta * page))
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        moveSideChip(-1)
                        return true
                    }

                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        moveSideChip(1)
                        return true
                    }

                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (focusInSideCats()) return true
                        // 列表内逐行向上；只有已经在第一行时才进入分类行
                        if (moveSideChannel(-1)) return true
                        focusSideChips()
                        return true
                    }

                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (focusInSideCats()) focusSideRow(0) else moveSideChannel(1)
                        return true
                    }
                }
            }
            when (event.keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    when {
                        sideVisible -> hideSide()
                        // 自动显示的节目提示不占用返回键，只有用户主动展开的控件才需要收起。
                        overlayVisible && findViewById<View>(R.id.actionStrip).isShown -> hideBars()
                        else -> return super.dispatchKeyEvent(event)
                    }
                    return true
                }

                KeyEvent.KEYCODE_LAST_CHANNEL -> {
                    if (event.repeatCount == 0) previousChannel()
                    return true
                }
                KeyEvent.KEYCODE_MENU -> {
                    hideBars()
                    showPlayMenu()
                    return true
                }

                KeyEvent.KEYCODE_INFO -> {
                    showPlayInfo()
                    return true
                }

                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                    if (!sideVisible && !overlayFocus) {
                        zap(-1, event.repeatCount > 0)
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    if (!sideVisible && !overlayFocus) {
                        zap(1, event.repeatCount > 0)
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!sideVisible && !overlayFocus) {
                        adjustVolume(false)
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!sideVisible && !overlayFocus) {
                        adjustVolume(true)
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (sideVisible || overlayFocus) {
                        scheduleHide()
                        return super.dispatchKeyEvent(event)
                    }
                    if (monitor.exhausted || userPaused) {
                        if (event.repeatCount == 0) playManually()
                        consumeCenterUp = true
                        return true
                    }
                    // 同一按键的行为与信息条显示时间无关。短按打开侧栏，长按显示所有操作。
                    if (event.repeatCount == 0) {
                        centerPending = true
                        handler.postDelayed(longCenter, 560)
                    }
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (event.repeatCount != 0) return true
                    cancelSelection()
                    val pause = event.keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE ||
                        (event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && !userPaused && !monitor.exhausted)
                    if (pause && !monitor.exhausted) {
                        userPaused = true
                        detachPlayback()
                        player.pause()
                        clearSpare()
                        showToast("已暂停，按确认键继续")
                    } else if (!pause) {
                        playManually()
                    }
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    zap(1, event.repeatCount > 0)
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    zap(-1, event.repeatCount > 0)
                    return true
                }

                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                    if (event.repeatCount == 0) onDigit((event.keyCode - KeyEvent.KEYCODE_0).toString()[0])
                    return true
                }

                in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> {
                    if (event.repeatCount == 0) onDigit((event.keyCode - KeyEvent.KEYCODE_NUMPAD_0).toString()[0])
                    return true
                }
            }
            if (!sideVisible && !overlayFocus && event.keyCode != KeyEvent.KEYCODE_BACK) {
                // 任何其它按键响起时收起条子，避免遮挡
                if (overlayVisible) hideBars()
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun showPlayMenu() {
        val channel = current ?: return
        val options = ArrayList<PlayerMenu.Choice>()
        fun entry(label: String, icon: Int, onSelect: () -> Unit) {
            options.add(PlayerMenu.Choice(label, icon, onSelect))
        }
        entry("频道列表", R.drawable.ic_nav_channels) { toggleSide() }
        val favorite = if (prefs.isFavorite(channel.id)) "取消收藏" else "收藏频道"
        entry(favorite, R.drawable.ic_nav_favorites) { toggleFavorite() }
        if (channel.routeCount > 1) entry("切换线路 · ${routes.index + 1}/${channel.routeCount}", R.drawable.ic_option_routes) {
            val labels = (0 until channel.routeCount).map { index ->
                val host = Uri.parse(channel.routeAt(index).url).host.orEmpty()
                "线路 ${index + 1}   $host" + if (index == routes.index) "  ·  当前" else ""
            }
            showMenu("选择线路", labels) { tune(channel, route = it) }
        }
        entry("上一台", R.drawable.ic_prev_channel) { previousChannel() }
        entry("画面比例", R.drawable.ic_screen_ratio) { cycleAspect() }
        entry("音轨切换", R.drawable.ic_audio_wave) { showAudioTracks() }
        entry("播放信息", R.drawable.ic_option_info) { showPlayInfo() }
        entry("重新连接", R.drawable.ic_refresh) { tune(channel, route = routes.index) }
        val remaining = (stopAt - SystemClock.elapsedRealtime() + 59_999) / 60_000
        val timer = if (remaining > 0) "定时停止 · 还剩 $remaining 分钟" else "定时停止"
        entry(timer, R.drawable.ic_sleep_timer) { showStopTimer() }
        showChoices("播放选项", options)
    }

    private fun showStopTimer() {
        val minutes = listOf(15, 30, 60, 90, 0)
        showMenu("停止播放并返回频道页", minutes.map { if (it == 0) "关闭定时" else "$it 分钟后" }) {
            val duration = minutes[it]
            stopAt = if (duration == 0) 0L else SystemClock.elapsedRealtime() + duration * 60_000L
            scheduleStop()
            showToast(if (duration == 0) "已关闭定时" else "$duration 分钟后停止播放")
        }
    }

    private fun scheduleStop() {
        handler.removeCallbacks(timedStop)
        if (stopAt > 0L) handler.postDelayed(timedStop, (stopAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
    }

    private fun hideSystemUi() {
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun playManually() {
        val channel = current ?: return
        if (!foreground || listener != null) return
        userPaused = false
        if (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING) {
            // 遥控器暂停后直接继续，保留已有缓冲。
            val now = SystemClock.elapsedRealtime()
            monitor.begin(now, manual = true)
            startPlayback(now, warm = false, prepare = false,
                watchFrame = firstFrameInfo == null && StreamFactory.isHls(channel.routeAt(routes.index)))
            showToast("继续播放")
        } else {
            tune(channel)
        }
    }

    private fun resumePlayback() {
        val channel = current ?: return
        if (!foreground || listener != null || monitor.exhausted) return
        if (userPaused) {
            updateBars()
            showBars(focusActions = false)
            showToast("已暂停，按确认键继续")
        } else {
            // 回到前台重新接到直播位置，避免旧的 HLS 窗口过期。
            tune(channel, manual = false)
        }
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        handler.post(clockTask)
        if (stopAt > 0L && stopAt <= SystemClock.elapsedRealtime()) {
            finish()
            return
        }
        scheduleStop()
        resumePlayback()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(EXTRA_CHANNEL_ID, current?.id)
        outState.putBoolean(STATE_PAUSED, userPaused)
        outState.putLong("stop_at", stopAt)
        outState.putInt("route", routes.index)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        foreground = false
        centerPending = false
        menu?.dismiss()
        consumeCenterUp = false
        cancelSelection()
        detachPlayback()
        handler.removeCallbacksAndMessages(null)
        toastText.visibility = View.GONE
        clearSpare()
        player.stop()
        player.clearMediaItems()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        clearSpare()
        playerView.player = null
        player.release()
        decoders.clear()
        super.onDestroy()
    }

    private inner class SideAdapter : RecyclerView.Adapter<SideAdapter.Holder>() {

        private var items: List<Channel> = emptyList()
        private var currentId: String = ""

        inner class Holder(val root: View) : RecyclerView.ViewHolder(root)

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Channel>, currentId: String) {
            this.items = list
            this.currentId = currentId
            notifyDataSetChanged()
        }

        fun indexOf(id: String): Int = items.indexOfFirst { it.id == id }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder =
            Holder(layoutInflater.inflate(R.layout.item_side_channel, parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val channel = items[position]
            val v = holder.root
            v.findViewById<TextView>(R.id.number).text = String.format(Locale.CHINA, "%03d", channel.number)
            v.findViewById<TextView>(R.id.name).text = channel.name
            v.findViewById<TextView>(R.id.fav).visibility =
                if (prefs.isFavorite(channel.id)) View.VISIBLE else View.GONE
            v.isActivated = channel.id == currentId
            v.setOnClickListener {
                scopedIds = if (sideGroup == FAVORITE_GROUP) sideChannels().map { it.id } else null
                scopedGroup = sideGroup?.takeIf { it != FAVORITE_GROUP && it != RECENT_GROUP }
                if (channel.id != current?.id || listener == null) tune(channel)
                else updateBars()
                hideSide()
            }
            // 侧栏窄，缩放会把高亮描边顶出面板被裁切，这里只提亮不放大
            v.setOnFocusChangeListener { view, hasFocus ->
                view.elevation = if (hasFocus) Ui.dp(view.context, 6f) else 0f
            }
        }
    }

    companion object {
        const val EXTRA_CHANNEL_ID = "channel_id"
        const val EXTRA_GROUP = "selected_group"
        const val EXTRA_FAVORITES = "favorites_only"
        const val EXTRA_DEMO = "offline_demo"

        /** 起播稳定后多久开始预热下一个频道 */
        private const val PRELOAD_DELAY_MS = 900L
        private const val FAVORITE_GROUP = "\u0000favorites"
        private const val RECENT_GROUP = "\u0000recent"
        private const val STATE_PAUSED = "user_paused"
    }
}
