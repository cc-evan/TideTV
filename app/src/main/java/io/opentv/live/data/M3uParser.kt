// TideTV 2026-12-27：兼容 TXT 分组、相对路径、HLS 直播清单，改进频道去重与标识。
package io.opentv.live.data

import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/** M3U 与「频道名,地址」TXT。基地址使用订阅重定向后的地址。 */
object M3uParser {
    const val GROUP_4K = "4K专区"
    internal const val MAX_CHANNELS = 50000
    data class Result(val channels: List<Channel>, val epgUrl: String?)

    private val attrRegex = Regex("""([A-Za-z0-9_-]{1,64})\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,"']+))""")
    private val schemes = listOf("http://", "https://", "rtp://", "rtsp://", "udp://", "rtmp://", "rtmps://", "file://")
    // 只有 # 后跟完整流协议才是新线路。普通 URL 的片段与查询参数保持原样。
    private val routeBreak = Regex("""#\s*(?=(?:https?|rtsp)://)""", RegexOption.IGNORE_CASE)
    private const val HEX = "0123456789abcdef"

    /** 轻量预检，避免把网页、空文件或只有分片的本地 HLS 清单保存为播放源。 */
    fun hasPlayableLink(text: String): Boolean {
        var found = false
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.startsWith("#EXT-X-TARGETDURATION:", true) ||
                line.startsWith("#EXT-X-STREAM-INF:", true)) return false
            if (found || line.startsWith("#") || line.isEmpty() || line.length > 16384) continue
            val link = if (isUrl(line)) line else {
                val split = line.indexOfAny(charArrayOf(',', '，'))
                if (split <= 0) continue
                line.substring(split + 1).trim()
            }
            found = routeBreak.split(link).any { SourceBatch.isMediaUrl(it.trim()) }
        }
        return found
    }

    fun parse(
        raw: String,
        sourceId: String,
        baseUrl: String? = null,
        sourceName: String = "",
        directUrl: String? = baseUrl
    ): Result {
        val base = baseUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            ?.let { runCatching { URL(it) }.getOrNull() }
        val channels = ArrayList<Channel>()
        val seen = HashSet<Pair<String, String>>()
        val digest = MessageDigest.getInstance("SHA-256")
        var epgUrl: String? = null
        var directHls = false
        var pending: Pending? = null
        var group = ""

        fun add(info: Pending, link: String, unnamed: Boolean = false) {
            val name = info.name.trim().trimEnd(',').trim()
            if (name.isEmpty()) return
            val links = if ('#' in link) routeBreak.split(link) else listOf(link)
            val url = resolve(base, links.first().trim())
            if (!isUrl(url)) return
            val backups = if (links.size == 1) emptyList() else links.asSequence().drop(1)
                .map { it.trim() }.filter { it != url && isUrl(it) }
                .distinct().take(Channel.MAX_BACKUPS).toList()
            if (!seen.add((if (unnamed) "" else name) to url)) return
            if (channels.size >= MAX_CHANNELS) throw PlaylistException("单个播放源超过 5 万个频道")
            channels.add(Channel(
                id = if (unnamed) channelId(sourceId, "", url, digest) else "",
                name = name, tvgId = info.tvgId, sourceId = sourceId, url = url,
                logo = resolve(base, info.logo), group = normalizeGroup(info.group.ifBlank { group }, name),
                backups = backups, userAgent = info.userAgent, referer = info.referer
            ))
        }

        for (rawLine in raw.lineSequence()) {
            val line = rawLine.removePrefix("\uFEFF").trim()
            if (line.isEmpty() || line.length > 16 * 1024) continue
            when {
                line.startsWith("#EXTM3U", true) -> {
                    val attrs = parseAttrs(line)
                    val guide = (attrs["url-tvg"] ?: attrs["x-tvg-url"] ?: attrs["tvg-url"])
                        ?.substringBefore(',')?.trim().orEmpty()
                    if (guide.isNotEmpty()) {
                        epgUrl = resolve(base, guide).takeIf { SourceWebServer.isHttpUrl(it) }
                    }
                }
                line.startsWith("#EXT-X-TARGETDURATION:", true) ||
                    line.startsWith("#EXT-X-STREAM-INF:", true) -> {
                    // HLS 媒体分片/自适应码率变体不是频道，交给播放器处理整份清单。
                    channels.clear()
                    seen.clear()
                    directHls = true
                    if (base != null) add(Pending(sourceName.ifBlank { "直播" }), directUrl ?: base.toString())
                    break
                }
                line.startsWith("#EXTINF:", true) -> pending = parseExtInf(line)
                line.startsWith("#EXTVLCOPT:", true) -> {
                    val item = pending ?: continue
                    val option = line.substringAfter(':').substringBefore('=').trim().lowercase(Locale.ROOT)
                    val value = line.substringAfter('=', "").trim()
                    if (value.isEmpty() || value.length > 1024 || value.any { it.isISOControl() }) continue
                    pending = when (option) {
                        "http-user-agent" -> item.copy(userAgent = value)
                        "http-referrer", "http-referer" ->
                            if (SourceWebServer.isHttpUrl(value)) item.copy(referer = value) else item
                        else -> item
                    }
                }
                line.startsWith("#EXTGRP:", true) -> {
                    val value = line.substringAfter(':').trim()
                    val info = pending
                    if (info == null) group = value else pending = info.copy(group = value)
                }
                line.startsWith("#") -> continue
                pending != null -> {
                    add(pending, line)
                    pending = null
                }
                isUrl(line) -> add(Pending("频道 " + (channels.size + 1)), line, unnamed = true)
                else -> {
                    val comma = line.indexOfAny(charArrayOf(',', '，'))
                    if (comma <= 0) continue
                    val name = line.substring(0, comma).trim()
                    val link = line.substring(comma + 1).trim()
                    if (link.equals("#genre#", true)) group = name
                    else if (isUrl(link.substringBefore('#').trim())) {
                        add(Pending(name), link)
                    }
                }
            }
        }
        // 先去重再计算身份。唯一 tvg-id 优先，其次是唯一台名；只有同名多线路才依赖地址。
        // 这样订阅换签、CDN 切换或频道重排时，单线路的收藏、上次播放和焦点都能保留。
        val ids = channels.groupingBy { it.tvgId }.eachCount()
        val names = channels.groupingBy { it.name }.eachCount()
        for (i in channels.indices) {
            val channel = channels[i]
            if (channel.id.isNotEmpty()) continue
            val id = when {
                channel.tvgId.isNotBlank() && ids[channel.tvgId] == 1 ->
                    channelId(sourceId, "tvg:" + channel.tvgId, "", digest)
                names[channel.name] == 1 -> channelId(sourceId, "name:" + channel.name, "", digest)
                else -> channelId(sourceId, channel.name, channel.url, digest)
            }
            channels[i] = channel.copy(id = id, isHls = directHls || channel.isHls)
        }
        return Result(channels, epgUrl)
    }

    private fun parseExtInf(line: String): Pending {
        // 属性值可能带逗号或等号；标题里的「=」不应被当成新的属性。
        var quote: Char? = null
        var comma = line.length
        for ((i, ch) in line.withIndex()) {
            if (quote != null) {
                if (quote == ch) quote = null
            } else if (ch == '"' || ch == '\'') {
                quote = ch
            } else if (ch == ',') {
                comma = i
                break
            }
        }
        val attrs = parseAttrs(line.substring(0, comma))
        val title = if (comma < line.length) line.substring(comma + 1).trim() else ""
        return Pending(
            name = title.ifBlank { attrs["tvg-name"].orEmpty() },
            tvgId = attrs["tvg-id"].orEmpty(),
            logo = attrs["tvg-logo"].orEmpty().ifBlank { attrs["logo"].orEmpty() },
            group = attrs["group-title"].orEmpty()
        )
    }

    private fun parseAttrs(line: String): Map<String, String> {
        val map = HashMap<String, String>()
        for (match in attrRegex.findAll(line)) {
            val value = match.groups[2] ?: match.groups[3] ?: match.groups[4] ?: continue
            map[match.groupValues[1].lowercase(Locale.ROOT)] = value.value.trim()
        }
        return map
    }

    private fun normalizeGroup(group: String, name: String): String {
        if (name.contains("4K", true) || name.contains("UHD", true)) return GROUP_4K
        return group.trim().ifBlank { Channel.DEFAULT_GROUP }
    }

    private fun resolve(base: URL?, value: String): String {
        if (base == null || value.isBlank() || value.contains("://")) return value
        return runCatching { URL(base, value).toString() }.getOrDefault("")
    }

    private fun isUrl(value: String): Boolean =
        (value.startsWith("/") || schemes.any { value.startsWith(it, true) && value.length > it.length }) &&
            value.none { it.isWhitespace() || it.isISOControl() }

    fun channelId(sourceId: String, name: String, url: String): String =
        channelId(sourceId, name, url, MessageDigest.getInstance("SHA-256"))

    private fun channelId(sourceId: String, name: String, url: String, digest: MessageDigest): String {
        // 与 32 位 String.hashCode 不同，较大的频道表也不易把两个频道误认为同一项。
        val bytes = digest.digest((sourceId + "\u0000" + name + "\u0000" + url).toByteArray())
        return buildString(32) {
            for (i in 0 until 16) {
                val b = bytes[i].toInt()
                append(HEX[(b ushr 4) and 15])
                append(HEX[b and 15])
            }
        }
    }

    private data class Pending(
        val name: String,
        val tvgId: String = "",
        val logo: String = "",
        val group: String = "",
        val userAgent: String = "",
        val referer: String = ""
    )
}
