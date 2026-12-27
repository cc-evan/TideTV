// TideTV 2026-12-27：单独记录通过清单内容识别的 HLS，保留原始请求地址。
package io.opentv.live.data

/** 一个直播频道 */
data class Channel(
    val id: String,
    val name: String,
    val tvgId: String,
    val logo: String,
    val group: String,
    val url: String,
    val sourceId: String,
    val number: Int = 0,
    val isHls: Boolean = url.contains(".m3u8", ignoreCase = true),
    val backups: List<String> = emptyList(),
    val userAgent: String = "",
    val referer: String = ""
) {
    val routeCount: Int get() = 1 + backups.size

    fun routeAt(index: Int): Channel {
        val address = backups.getOrNull(index - 1) ?: return this
        return copy(url = address, isHls = address.contains(".m3u8", true))
    }

    val groupName: String
        get() = group.ifBlank { DEFAULT_GROUP }

    companion object {
        const val DEFAULT_GROUP = "未分组"
        const val MAX_BACKUPS = 7
    }
}

/** 播放源。kind = url 表示远程订阅地址，file 表示本地导入的文件 */
data class Source(
    val id: String,
    val name: String,
    val url: String,
    val kind: String = KIND_URL,
    val epgUrl: String = "",
    val userAgent: String = "",
    val referer: String = "",
    /** 自定义请求头，每行 "Key: Value" */
    val headers: String = "",
    val enabled: Boolean = true,
    val channelCount: Int = 0,
    val lastUpdate: Long = 0L,
    val lastError: String = "",
    val etag: String = "",
    val modified: String = "",
    val guideFromPlaylist: Boolean = false
) {
    val isFile: Boolean get() = kind == KIND_FILE
    val isStream: Boolean get() = kind == KIND_STREAM

    companion object {
        const val KIND_URL = "url"
        const val KIND_FILE = "file"
        const val KIND_STREAM = "stream"
    }
}

/** 节目单中的一条节目 */
data class Program(
    val channelKey: String,
    val title: String,
    val desc: String,
    val start: Long,
    val stop: Long
)
