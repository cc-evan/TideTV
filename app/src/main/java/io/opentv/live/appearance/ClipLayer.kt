package io.opentv.live.appearance

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.view.View
import io.opentv.live.App
import java.io.FileInputStream

/** A local, explicitly silent, disposable decoder. The still behind it survives any playback error. */
internal class ClipLayer(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private var decoder: MediaPlayer? = null
    private var clip: Picture? = null
    private var banner = false
    private var feature = false
    private var fit = 0
    private var failed: String? = null
    var failure: (() -> Unit)? = null

    init {
        isOpaque = false
        visibility = View.GONE
        surfaceTextureListener = this
    }

    fun setClip(next: Picture?, fit: Int, banner: Boolean, feature: Boolean = false) {
        this.feature = feature
        this.fit = fit
        this.banner = banner
        if (clip == next) {
            if (next != null) position()
            return
        }
        stop()
        clip = next
        failed = null
        if (next == null) {
            visibility = GONE
            return
        }
        alpha = 0f
        visibility = VISIBLE
        position()
        surfaceTexture?.let { prepare(it) }
    }

    private fun position() {
        val source = clip ?: return
        if (width <= 0 || height <= 0) return
        val crop = ArtPolicy.frame(width,height,source.width,source.height,fit,banner,feature)
        setTransform(Matrix().apply {
            setScale(crop.zoom * source.width / width, crop.zoom * source.height / height)
            postTranslate(crop.left, crop.top)
        })
    }

    private fun prepare(texture: SurfaceTexture) {
        val source = clip ?: return
        if (failed == source.key || decoder != null) return
        try {
            val player = MediaPlayer()
            decoder = player
            player.setVolume(0f,0f)
            FileInputStream(App.get().album.original(source)).use { player.setDataSource(it.fd) }
            val surface = Surface(texture)
            try { player.setSurface(surface) } finally { surface.release() }
            player.isLooping = true
            player.setOnErrorListener { p,_,_ ->
                if (p === decoder) fallback(source)
                true
            }
            player.setOnPreparedListener { p ->
                if (p === decoder && clip == source) {
                    try {
                        p.setVolume(0f,0f)
                        p.start()
                    } catch (_: RuntimeException) { fallback(source) }
                }
            }
            player.setOnInfoListener { p, event, _ ->
                if (p === decoder && event == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) alpha = 1f
                true
            }
            player.prepareAsync()
            postDelayed({
                if (player === decoder && alpha == 0f) fallback(source)
            }, 6000L)
        } catch (_: Exception) { fallback(source) }
    }

    private fun fallback(item: Picture) {
        failed = item.key
        alpha = 0f
        stop()
        failure?.invoke()
    }

    private fun stop() {
        val previous = decoder
        decoder = null
        previous?.let {
            it.setOnPreparedListener(null)
            it.setOnInfoListener(null)
            it.setOnErrorListener(null)
            it.release()
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        position()
        prepare(surface)
    }
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = position()
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stop()
        return true
    }
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        if (decoder != null && clip != null && alpha == 0f && runCatching { decoder?.isPlaying }.getOrNull() == true) alpha = 1f
    }
    override fun onDetachedFromWindow() {
        stop()
        clip = null
        super.onDetachedFromWindow()
    }
}
