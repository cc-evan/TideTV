// TideTV 2026-12-27：按源缓存未过滤快照，刷新/启停隔离，组与频道 ID 建立索引。
package io.opentv.live.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/** 源管理和频道缓存。网络、磁盘及解析均在 IO 线程执行，再整体替换可见列表。 */
class ChannelRepository(
    private val context: Context, private val prefs: Prefs, private val maxFetchers: Int = 2
) {
    @Volatile
    private var catalog = ChannelCatalog(emptyList(), emptyMap(), false, false)
    private var raw = emptyMap<String, List<Channel>>()
    private var revision = 0L

    val channels: List<Channel> get() = catalog.channels
    val groups: List<String> get() = catalog.groups
    val hasUnfilteredChannels: Boolean get() = catalog.hasUnfilteredChannels

    @Volatile
    var sources: List<Source> = emptyList()
        private set

    @Volatile var sessionLast = ""
        private set
    private var sampleHistory = emptyList<String>()

    fun confirmPlayback(channel: Channel) {
        sessionLast = channel.id
        if (DemoCatalog.isSample(channel)) {
            if (prefs.rememberRecent) sampleHistory = ViewingHistory.record(sampleHistory, channel.id)
        } else prefs.recordPlaying(channel)
    }

    fun clearHistory() {
        sessionLast = ""
        sampleHistory = emptyList()
        prefs.clearRecent()
    }

    private fun leaveDemo() {
        inDemo = false
        sampleHistory = emptyList()
        sessionLast = ""
        prefs.clearSampleFavorites()
    }

    @Volatile var inDemo = false
        private set

    @Synchronized
    fun setDemo(enabled: Boolean) {
        if (enabled && sources.isEmpty()) inDemo = true else if (inDemo) leaveDemo()
        reloadFilters()
    }

    fun recentChannels(): List<Channel> {
        val snapshot = catalog
        return ViewingHistory.visible(if (inDemo) sampleHistory else prefs.recentIds, snapshot::byId)
    }

    @Synchronized
    fun loadSources() {
        val json = prefs.sourcesJson
        val parsed = if (json.isBlank()) emptyList() else runCatching { parseSources(json) }.getOrElse { return }
        val cleaned = parsed.filterNot { it.id == LEGACY_BUILTIN_ID || it.url.startsWith("asset://") }
        if (cleaned != sources) {
            sources = cleaned
            revision++
        }
        if (cleaned.size != parsed.size) saveSources()
    }

    private fun saveSources() {
        prefs.sourcesJson = buildSourcesJson(sources)
        if (prefs.guideMode == "auto") prefs.useGuide("auto", SourceBatch.guide(sources))
    }

    @Synchronized
    fun upsertSource(source: Source) {
        val idx = sources.indexOfFirst { it.id == source.id }
        val enabledChanged = idx >= 0 && sources[idx].enabled != source.enabled
        sources = if (idx >= 0) {
            sources.toMutableList().also { it[idx] = source.copy(channelCount = it[idx].channelCount) }
        } else {
            sources + source
        }
        revision++
        saveSources()
        val leavingDemo = inDemo
        if (leavingDemo) leaveDemo()
        if (leavingDemo || enabledChanged) reloadFilters()
    }

    @Synchronized
    fun removeSource(id: String) {
        val removed = sources.firstOrNull { it.id == id } ?: return
        sources = sources.filterNot { it.id == id }
        revision++
        saveSources()
        raw = raw - id
        reloadFilters()
        cacheFile(id).delete()
        legacyFile(id).delete()
        // 只移除扫码上传后保存到应用私有目录的副本，文件选择器提供的原件保持不变。
        if (removed.isFile && removed.url.startsWith("file://")) runCatching {
            val imported = File(removed.url.removePrefix("file://")).canonicalFile
            val home = File(context.filesDir, "imports").canonicalFile
            if (imported.parentFile == home && imported.extension == "m3u" &&
                sources.none { it.url == removed.url }) imported.delete()
        }
    }

    private fun cacheFile(id: String) = File(context.filesDir, "channels_$id.bin")
    private fun legacyFile(id: String) = File(context.filesDir, "pl_$id.m3u")

    private fun readCache(src: Source): List<Channel> {
        val file = cacheFile(src.id)
        if (file.isFile) runCatching { PlaylistFiles.readCache(file, src.id) }.getOrNull()?.let { return it }
        val old = legacyFile(src.id)
        if (!old.isFile) return emptyList()
        return runCatching {
            val text = old.inputStream().use { PlaylistFiles.readText(it) }
            M3uParser.parse(text, src.id, src.url, src.name).channels
        }.getOrDefault(emptyList())
    }

    /** 在后台调用。发生并发更新时只补齐仍存在、且没有更新快照的源。 */
    fun loadCache() {
        loadSources()
        val loaded = sources.associate { it.id to readCache(it) }
        synchronized(this) {
            raw = sources.associate { it.id to (raw[it.id] ?: loaded[it.id].orEmpty()) }
            reloadFilters()
        }
    }

    @Synchronized
    fun reloadFilters() {
        catalog = if (inDemo && sources.isEmpty()) {
            val source = DemoCatalog.source
            ChannelCatalog(listOf(source), mapOf(source.id to DemoCatalog.channels), false, false)
        } else ChannelCatalog(sources, raw, prefs.filterSd, prefs.filterAvs)
    }

    data class RefreshResult(val ok: Int, val failed: Int, val updated: List<Source>, val epgUrl: String)

    private data class Snapshot(val source: Source, val channels: List<Channel>)
    private data class Response(
        val result: M3uParser.Result, val etag: String = "", val modified: String = ""
    )

    /** 未改动的订阅使用条件请求。只在提交所有更新时加锁，网络与解析均可并行。 */
    suspend fun refreshAll(only: String? = null, onProgress: (String) -> Unit = {}): RefreshResult =
        withContext(Dispatchers.IO) {
            val (version, inputs, before) = synchronized(this@ChannelRepository) {
                loadSources()
                revision++
                Triple(revision, sources, raw)
            }
            val staged = ConcurrentHashMap<String, File>()
            try {
                val fetched = SourceBatch.load(inputs, only, maxFetchers) { src ->
                    onProgress("更新 ${src.name}")
                    val old = before[src.id] ?: readCache(src)
                    try {
                        val response = fetchAndParse(src, old)
                        coroutineContext.ensureActive()
                        val channels = response?.result?.channels ?: old
                        if (channels.isEmpty()) throw PlaylistException("未解析到可用频道")
                        if (channels != old || !cacheFile(src.id).exists()) {
                            staged[src.id] = PlaylistFiles.stage(cacheFile(src.id), channels)
                        }
                        val autoGuide = src.guideFromPlaylist || src.epgUrl.isBlank()
                        val guide = if (!autoGuide || response == null) src.epgUrl else response.result.epgUrl.orEmpty()
                        Snapshot(src.copy(
                            channelCount = channels.size, lastUpdate = System.currentTimeMillis(), lastError = "",
                            epgUrl = guide, guideFromPlaylist = autoGuide && guide.isNotBlank(),
                            etag = response?.etag ?: src.etag, modified = response?.modified ?: src.modified
                        ), if (old == channels) old else channels)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val error = when (e) {
                            is PlaylistException -> e.message.orEmpty()
                            is SocketTimeoutException -> "请求超时"
                            is java.net.UnknownHostException -> "域名无法解析"
                            is java.net.ConnectException -> "连接失败，请检查网络和端口"
                            is java.io.FileNotFoundException, is SecurityException -> "文件不可用，请重新导入"
                            else -> "无法读取或保存播放列表"
                        }
                        Snapshot(src.copy(channelCount = old.size, lastError = error +
                            if (old.isEmpty()) "" else "，已使用缓存"), old)
                    }
                }
                coroutineContext.ensureActive()
                synchronized(this@ChannelRepository) {
                    coroutineContext.ensureActive()
                    if (revision != version) throw CancellationException("播放源已变更")
                    val next = raw.toMutableMap()
                    val updated = inputs.toMutableList()
                    val touched = mutableListOf<Source>()
                    for ((i, result) in fetched.withIndex()) {
                        if (result == null) continue
                        val id = inputs[i].id
                        val tmp = staged[id]
                        if (tmp != null && !tmp.renameTo(cacheFile(id))) {
                            updated[i] = inputs[i].copy(lastError = "无法保存频道缓存")
                        } else {
                            next[id] = result.channels
                            updated[i] = result.source
                        }
                        touched.add(updated[i])
                    }
                    sources = updated
                    saveSources()
                    val changed = raw != next
                    raw = next
                    if (changed) reloadFilters()
                    val failed = touched.count { it.lastError.isNotEmpty() }
                    RefreshResult(touched.size - failed, failed, touched, prefs.epgUrl)
                }
            } finally {
                staged.values.forEach { it.delete() }
            }
        }

    private suspend fun fetchAndParse(src: Source, cached: List<Channel>): Response? {
        if (src.isStream) return Response(SourceBatch.direct(src))
        var etag = ""
        var modified = ""
        val raw = src.url.trim()
        val jobContext = coroutineContext
        val checkActive = { jobContext.ensureActive() }
        var baseUrl = raw
        val text = when {
            raw.startsWith("content://") ->
                context.contentResolver.openInputStream(Uri.parse(raw))?.use { PlaylistFiles.readText(it, checkActive) }
                    ?: throw PlaylistException("无法读取本地文件")
            raw.startsWith("/") || raw.startsWith("file://") ->
                File(raw.removePrefix("file://")).inputStream().use { PlaylistFiles.readText(it, checkActive) }
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> {
                val conn = URL(raw).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 15000
                    conn.readTimeout = 25000
                    conn.instanceFollowRedirects = true
                    conn.setRequestProperty("User-Agent", src.userAgent.ifBlank { prefs.defaultUserAgent })
                    val ref = src.referer.ifBlank { prefs.defaultReferer }
                    if (ref.isNotBlank()) conn.setRequestProperty("Referer", ref)
                    conn.setRequestProperty("Accept", "*/*")
                    parseHeaders(src.headers).forEach { (k, v) -> conn.setRequestProperty(k, v) }
                    if (cached.isNotEmpty()) {
                        if (src.etag.isNotEmpty()) conn.setRequestProperty("If-None-Match", src.etag)
                        if (src.modified.isNotEmpty()) conn.setRequestProperty("If-Modified-Since", src.modified)
                    }
                    val code = conn.responseCode
                    if (code == 304 && cached.isNotEmpty()) return null
                    if (code !in 200..299 || code == 206) {
                        throw PlaylistException(when (code) {
                            401, 403 -> "订阅验证失败，请检查权限或链接有效期（HTTP $code）"
                            404, 410 -> "未找到播放列表，请检查地址（HTTP $code）"
                            else -> "HTTP $code"
                        })
                    }
                    etag = conn.getHeaderField("ETag").orEmpty().take(1024)
                    modified = conn.getHeaderField("Last-Modified").orEmpty().take(128)
                    baseUrl = conn.url.toString()
                    conn.inputStream.use { PlaylistFiles.readText(it, checkActive) }
                } finally {
                    conn.disconnect()
                }
            }
            else -> throw PlaylistException("请填写 HTTP 或 HTTPS 订阅地址")
        }
        checkActive()
        if (text.isBlank()) throw PlaylistException("内容为空")
        val result = M3uParser.parse(text, src.id, baseUrl, src.name, directUrl = raw)
        if (result.channels.isNotEmpty() && result.channels.none { ch ->
                ch.url.startsWith("http://", true) || ch.url.startsWith("https://", true) ||
                    ch.url.startsWith("rtsp://", true) || ch.backups.isNotEmpty()
            }) throw PlaylistException("请使用 HTTP、HTTPS 或 RTSP 单播地址")
        return Response(result, etag, modified)
    }

    fun channelsIn(group: String?, favoritesOnly: Boolean, query: String): List<Channel> =
        catalog.search(group, if (favoritesOnly) prefs.favorites else null, query)

    fun groupSize(group: String): Int = catalog.groupSize(group)
    fun findById(id: String): Channel? = catalog.byId(id)
    fun indexOf(channel: Channel): Int = catalog.byId(channel.id)?.number?.minus(1) ?: -1

    // ---------------- JSON ----------------

    private fun buildSourcesJson(list: List<Source>): String {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("url", s.url)
                    .put("kind", s.kind)
                    .put("epgUrl", s.epgUrl)
                    .put("userAgent", s.userAgent)
                    .put("referer", s.referer)
                    .put("headers", s.headers)
                    .put("enabled", s.enabled)
                    .put("channelCount", s.channelCount)
                    .put("lastUpdate", s.lastUpdate)
                    .put("lastError", s.lastError)
                    .put("etag", s.etag)
                    .put("modified", s.modified)
                    .put("guideFromPlaylist", s.guideFromPlaylist)
            )
        }
        return arr.toString()
    }

    private fun parseSources(json: String): List<Source> {
        val arr = JSONArray(json)
        val out = ArrayList<Source>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                Source(
                    id = o.getString("id"),
                    name = o.optString("name", "播放源"),
                    url = o.getString("url"),
                    kind = o.optString("kind", Source.KIND_URL),
                    epgUrl = o.optString("epgUrl"),
                    userAgent = o.optString("userAgent"),
                    referer = o.optString("referer"),
                    headers = o.optString("headers"),
                    enabled = o.optBoolean("enabled", true),
                    channelCount = o.optInt("channelCount"),
                    lastUpdate = o.optLong("lastUpdate"),
                    lastError = o.optString("lastError"),
                    etag = o.optString("etag"),
                    modified = o.optString("modified"),
                    guideFromPlaylist = o.optBoolean("guideFromPlaylist")
                )
            )
        }
        return out
    }

    companion object {
        const val GROUP_ALL = "全部频道"

        /** 老版本内置演示源的固定 id，仅用于升级时清理 */
        private const val LEGACY_BUILTIN_ID = "builtin"

        /** 解析 "Key: Value" 每行一条的自定义请求头 */
        fun parseHeaders(raw: String): Map<String, String> {
            if (raw.isBlank()) return emptyMap()
            val out = HashMap<String, String>()
            raw.lineSequence().forEach { line ->
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim()
                    val value = line.substring(idx + 1).trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) out[key] = value
                }
            }
            return out
        }
    }
}
