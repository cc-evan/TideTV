// Modified by TideTV contributors on 2026-12-27. GPL-3.0. See NOTICE.
package io.opentv.live.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.opentv.live.R
import io.opentv.live.data.Channel
import io.opentv.live.player.StreamFactory

/**
 * 用一台静音的后台播放器依次给频道抓首帧，作为频道卡片的小窗口预览。
 * 一次只开一路流，抓完立刻释放，避免影响正常播放和局域网带宽。
 */
@OptIn(UnstableApi::class)
class PreviewCapturer(
    private val activity: Activity,
    private val onReady: (String) -> Unit
) {

    private val handler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<Channel>()

    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var texture: TextureView? = null
    private var active: Channel? = null
    private var running = false
    private var attempts = 0

    private val timeout = Runnable { finish(false) }
    private val grab = Runnable { grabFrame() }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY && active != null) {
                handler.removeCallbacks(grab)
                // 再等一小会儿，跳过刚起播时的黑场/台标动画
                handler.postDelayed(grab, 700)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val engine = player
            val channel = active
            if (engine != null && channel != null && StreamFactory.detectedHls(engine.currentMediaItem, error)) {
                handler.post {
                    if (player !== engine || active !== channel || !running) return@post
                    val source = StreamFactory.create(channel, preview = true) ?: return@post finish(false)
                    engine.setMediaSource(source)
                    engine.prepare()
                    engine.play()
                }
                return
            }
            finish(false)
        }
    }

    /** 滚动后直接替换待办队列；离屏流不再占用解码器。 */
    fun enqueue(channels: List<Channel>) {
        queue.clear()
        if (active != null && channels.none { it.id == active?.id }) finish(false, cancelled = true)
        channels.forEach { channel ->
            if (active?.id == channel.id || PreviewStore.has(channel.id) ||
                PreviewStore.isFailed(channel.id)) return@forEach
            queue.addLast(channel)
        }
        if (running) next()
    }

    fun start() {
        if (running) return
        running = true
        next()
    }

    fun stop() {
        if (!running) return
        running = false
        queue.clear()
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(grab)
        active = null
        player?.stop()
        player?.clearMediaItems()
    }

    fun release() {
        stop()
        player?.release()
        player = null
        playerView?.let { view -> (view.parent as? ViewGroup)?.removeView(view) }
        playerView = null
        texture = null
    }

    private fun next() {
        if (!running || active != null) return
        while (true) {
            val channel = queue.removeFirstOrNull() ?: return
            if (PreviewStore.has(channel.id) || PreviewStore.isFailed(channel.id)) continue
            val source = StreamFactory.create(channel, preview = true) ?: continue
            active = channel
            attempts = 0
            val p = ensurePlayer()
            p.setMediaSource(source)
            p.prepare()
            p.playWhenReady = true
            handler.postDelayed(timeout, 7_000)
            return
        }
    }

    private fun finish(ok: Boolean, cancelled: Boolean = false) {
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(grab)
        val channel = active ?: return
        if (!ok && !cancelled) PreviewStore.markFailed(channel.id)
        active = null
        player?.let {
            it.stop()
            it.clearMediaItems()
        }
        next()
    }

    private fun grabFrame() {
        val channel = active ?: return
        val bitmap = texture?.getBitmap(PreviewStore.WIDTH, PreviewStore.HEIGHT)
        if (bitmap != null && bitmap.width > 0) {
            PreviewStore.put(channel.id, bitmap)
            onReady(channel.id)
            finish(true)
        } else if (attempts < 6) {
            attempts++
            handler.postDelayed(grab, 260)
        } else {
            finish(false)
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }

        // 只看画面不听声音，播放器放在屏幕外，抓完帧就停
        val host = activity.findViewById<ViewGroup>(android.R.id.content)
        val view = LayoutInflater.from(activity)
            .inflate(R.layout.view_preview_host, host, false) as PlayerView
        view.isFocusable = false
        view.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        view.translationX = -10_000f
        view.translationY = -10_000f
        host.addView(
            view,
            ViewGroup.LayoutParams(
                PreviewStore.WIDTH,
                PreviewStore.HEIGHT
            )
        )

        val exo = ExoPlayer.Builder(
            activity,
            DefaultRenderersFactory(activity).setEnableDecoderFallback(true)
        ).build()
        exo.volume = 0f
        // 抓帧只要画面，关掉音频轨道解码，省 CPU 也避免占用音频输出
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true)
            .build()
        exo.addListener(listener)
        view.player = exo

        player = exo
        playerView = view
        texture = view.videoSurfaceView as? TextureView
        return exo
    }

}
