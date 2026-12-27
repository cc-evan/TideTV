// TideTV 2026-12-27。按源刷新，限制并发并保留原始顺序。
package io.opentv.live.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal object SourceBatch {
    fun guide(sources: List<Source>): String =
        sources.firstOrNull { it.enabled && it.epgUrl.isNotBlank() }?.epgUrl.orEmpty()

    fun shouldFetch(source: Source, only: String?): Boolean =
        source.enabled && (only == null || source.id == only)

    fun direct(source: Source): M3uParser.Result {
        require(isMediaUrl(source.url))
        // 台名和地址都可编辑，不影响单频道源的收藏与观看历史。
        val channel = Channel(M3uParser.channelId(source.id, "single", ""), source.name, "", "",
            "单频道", source.url, source.id)
        return M3uParser.Result(listOf(channel), null)
    }

    fun isMediaUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme?.lowercase() in listOf("http", "https", "rtsp") &&
            !uri.host.isNullOrBlank() && uri.port in -1..65535 && uri.port != 0
    }.getOrDefault(false)

    suspend fun <T> load(
        sources: List<Source>, only: String?, maxParallel: Int, run: suspend (Source) -> T
    ): List<T?> = coroutineScope {
        val permits = Semaphore(maxParallel)
        sources.map { source ->
            async { if (shouldFetch(source, only)) permits.withPermit { run(source) } else null }
        }.awaitAll()
    }
}
