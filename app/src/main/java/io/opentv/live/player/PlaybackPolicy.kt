// 2026-12-27 TideTV 新增：换台合并和定时恢复策略。
package io.opentv.live.player

import io.opentv.live.data.Channel

/**
 * 只用于 HLS 起播。视频数据已就绪却迟迟没有首帧时，尽早重启解码。
 * 从首次观察到足够缓冲起再给解码器一段时间，避免把慢网络当成解码卡住。
 */
internal class FirstFrameWatch(private var startMs: Long) {
    private var bufferedSinceMs: Long? = null

    fun suspendUntil(nowMs: Long) {
        startMs = nowMs
        bufferedSinceMs = null
    }

    fun blocked(nowMs: Long, videoSelected: Boolean, bufferedMs: Long): Boolean {
        if (!videoSelected || bufferedMs < MIN_VIDEO_BUFFER_MS) {
            bufferedSinceMs = null
            return false
        }
        val ready = bufferedSinceMs ?: nowMs
        bufferedSinceMs = ready
        return nowMs - startMs >= START_GRACE_MS && nowMs - ready >= DECODE_GRACE_MS
    }

    companion object {
        const val SAMPLE_MS = 200L
        private const val MIN_VIDEO_BUFFER_MS = 1_000L
        private const val START_GRACE_MS = 1_400L
        private const val DECODE_GRACE_MS = 800L
    }
}

/** 生命周期与播放页相同。旧硬解在双解码接管时可能已缓存视频但迟迟不出画。 */
internal class HlsDecoderPolicy(private val sdk: Int) {
    private var singleDecoder = false

    fun decoderStarted(name: String) {
        if (sdk <= 25 && name.startsWith("OMX.MS.", ignoreCase = true)) singleDecoder = true
    }

    /** 在其他机型上，只有预热接管后实际发生有数据无画面，才临时退回单解码。 */
    fun handoffBlocked() {
        singleDecoder = true
    }

    fun direct(hls: Boolean): Boolean = hls && singleDecoder
}

/** 每次连接独立计时。重试预算属于当前频道，短暂进入 READY 不代表已恢复。 */
internal class PlaybackMonitor {
    var retries = 0
        private set
    var exhausted = false
        private set

    private var lastProgressMs = 0L
    private var lastPositionMs: Long? = null
    private var stableSinceMs: Long? = null

    fun begin(nowMs: Long, manual: Boolean) {
        if (manual) {
            retries = 0
            exhausted = false
        }
        lastProgressMs = nowMs
        lastPositionMs = null
        interrupted()
    }

    fun waitForFocus(nowMs: Long) {
        lastProgressMs = nowMs
        interrupted()
    }

    fun interrupted() {
        stableSinceMs = null
    }

    /** 只在前台且用户要求播放时采样。直播窗口滚动后相对时间可能减小。 */
    fun stalled(nowMs: Long, playing: Boolean, positionMs: Long): Boolean {
        if (playing && positionMs != lastPositionMs) {
            val start = stableSinceMs ?: nowMs
            stableSinceMs = start
            if (nowMs - start >= 20_000) retries = 0
            lastProgressMs = nowMs
        } else {
            interrupted()
        }
        lastPositionMs = positionMs
        return nowMs - lastProgressMs >= 15_000
    }

    /** 返回退避时间，null 表示需要用户明确重试。 */
    fun retryDelayMs(firstFrameBlocked: Boolean = false): Long? {
        if (retries >= MAX_RETRIES) {
            exhausted = true
            return null
        }
        retries++
        // 确认有视频数据的起播故障不必等待网络退避。仍共用原来的两次上限。
        if (firstFrameBlocked) return if (retries == 1) 0L else 350L
        return 1_200L * retries
    }

    companion object {
        const val MAX_RETRIES = 2
    }
}

/** 连按以待选频道为基准，只有取出最终目标时才创建媒体源。 */
internal class ChannelStepper {
    private var pending: Channel? = null
    var direction = 1
        private set

    fun step(channels: List<Channel>, current: Channel, delta: Int): Channel? {
        if (channels.isEmpty()) return null
        direction = delta
        val from = pending ?: current
        val index = (from.number - 1).takeIf { channels.getOrNull(it)?.id == from.id }
            ?: channels.indexOfFirst { it.id == from.id }
        val next = if (index < 0) 0 else (index + delta + channels.size) % channels.size
        return channels[next].also { pending = it }
    }

    fun take(): Channel? = pending.also { pending = null }

    fun delayMs(repeated: Boolean): Long = if (repeated) 140L else 70L
}

/** 线路选择与重试次数独立，同一台最多只有两次自动恢复机会。成功线路只在本次播放中记忆。 */
internal class RouteSelection {
    private val preferred = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 64
    }

    var index = 0
        private set

    fun preferredIndex(channel: Channel): Int {
        if (channel.backups.isEmpty()) return 0
        val url = preferred[channel.id] ?: return 0
        return channel.backups.indexOf(url) + 1
    }

    fun select(channel: Channel, requested: Int? = null) {
        index = (requested ?: preferredIndex(channel)).takeIf { it in 0 until channel.routeCount } ?: 0
    }

    fun advance(channel: Channel, automatic: Boolean): Boolean {
        if (!automatic || channel.routeCount < 2) return false
        index = (index + 1) % channel.routeCount
        return true
    }

    fun remember(channel: Channel) {
        if (index == 0) preferred.remove(channel.id)
        else channel.backups.getOrNull(index - 1)?.let { preferred[channel.id] = it }
    }
}

/** 播放入口已明确失效时由应用层切线路，分片和暂时性服务错误仍交给 Media3 处理。 */
internal fun failFastHttp(code: Int, hls: Boolean, manifest: Boolean): Boolean =
    (!hls || manifest) && (code == 400 || code == 401 || code == 403 || code == 404 || code == 410)
