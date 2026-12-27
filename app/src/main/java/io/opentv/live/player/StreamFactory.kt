// TideTV 2026-12-27。主播放器、预热和频道墙使用同一套协议、请求头与错误处理。
package io.opentv.live.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import io.opentv.live.App
import io.opentv.live.data.Channel
import io.opentv.live.data.ChannelRepository
import io.opentv.live.data.DemoCatalog
import java.util.Locale

@UnstableApi
internal object StreamFactory {
    // 仅限进程内，最多缓存 128 个响应已证明是 HLS 的地址。换签后重新识别。
    private val discovered = object : android.util.LruCache<String, Long>(128) {}
    private const val MAX_AGE = 20 * 60_000L
    private class Probe(val address: String) {
        @Volatile var detected = false
    }

    private class ObservingDataSource(
        private val delegate: DataSource, private val probe: Probe
    ) : DataSource by delegate {
        private var observer: HlsRecognition? = null
        override fun open(dataSpec: DataSpec): Long {
            val size = delegate.open(dataSpec)
            if (dataSpec.position == 0L && !probe.detected) {
                val type = delegate.responseHeaders.entries.firstOrNull { it.key.equals("Content-Type", true) }
                    ?.value?.firstOrNull()
                observer = HlsRecognition().apply { header(type, delegate.uri?.path) }
                if (observer?.matched == true) probe.detected = true
            } else observer = null
            return size
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = delegate.read(buffer, offset, length)
            if (!probe.detected) observer?.let { header ->
                header.accept(buffer, offset, count)
                if (header.matched) probe.detected = true
            }
            return count
        }
    }

    /** 只有普通容器解析器拒绝了已识别的清单时才换解析器。HLS 请求本身不带 Probe，不会循环。 */
    fun detectedHls(item: MediaItem?, error: PlaybackException): Boolean {
        val probe = item?.localConfiguration?.tag as? Probe ?: return false
        if (!probe.detected || error.errorCode != PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED &&
            error.errorCode != PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED) return false
        discovered.put(probe.address, android.os.SystemClock.elapsedRealtime())
        return true
    }

    fun isHls(channel: Channel): Boolean = channel.isHls || discovered.get(channel.url)?.let {
        android.os.SystemClock.elapsedRealtime() - it < MAX_AGE
    } == true

    fun create(channel: Channel, preview: Boolean = false): MediaSource? {
        val app = App.get()
        val uri = Uri.parse(channel.url.trim())
        val builder = MediaItem.Builder().setUri(uri).setMediaId(channel.id)
        if (DemoCatalog.isSample(channel)) {
            if (preview) return null
            return ProgressiveMediaSource.Factory(DefaultDataSource.Factory(app)).createMediaSource(builder.build())
        }
        if (uri.host.isNullOrBlank()) return null
        when (uri.scheme?.lowercase(Locale.ROOT)) {
            "rtsp" -> return if (preview) null else RtspMediaSource.Factory().createMediaSource(builder.build())
            "http", "https" -> Unit
            else -> return null
        }
        val source = app.channels.sources.firstOrNull { it.id == channel.sourceId }
        val headers = java.util.TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
        headers.putAll(ChannelRepository.parseHeaders(source?.headers.orEmpty()))
        val ref = channel.referer.ifBlank { headers["Referer"].orEmpty() }
            .ifBlank { source?.referer.orEmpty() }.ifBlank { app.prefs.defaultReferer }
        if (ref.isNotEmpty()) headers["Referer"] = ref
        val ua = channel.userAgent.ifBlank { headers["User-Agent"].orEmpty() }
            .ifBlank { source?.userAgent.orEmpty() }.ifBlank { app.prefs.defaultUserAgent }
        headers.remove("User-Agent")
        val ds = DefaultHttpDataSource.Factory()
            .setUserAgent(ua)
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(if (preview) 5_000 else 10_000)
            .setReadTimeoutMs(if (preview) 5_000 else 20_000)
        val hls = isHls(channel)
        val policy = EntryPolicy(hls, preview)
        return if (hls) {
            HlsMediaSource.Factory(ds).setAllowChunklessPreparation(true)
                .setLoadErrorHandlingPolicy(policy).createMediaSource(builder.build())
        } else {
            val probe = Probe(channel.url)
            val input = DataSource.Factory { ObservingDataSource(ds.createDataSource(), probe) }
            ProgressiveMediaSource.Factory(input).setLoadErrorHandlingPolicy(policy)
                .createMediaSource(builder.setTag(probe).build())
        }
    }

    private class EntryPolicy(val hls: Boolean, val preview: Boolean) : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            if (preview) return C.TIME_UNSET
            val error = info.exception as? HttpDataSource.InvalidResponseCodeException
            if (error != null && failFastHttp(error.responseCode, hls, info.mediaLoadData.dataType == C.DATA_TYPE_MANIFEST))
                return C.TIME_UNSET
            return super.getRetryDelayMsFor(info)
        }
    }
}
