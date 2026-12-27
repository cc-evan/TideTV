// 2026-12-27 TideTV，最近观看仅保存成功播放的频道标识。
package io.opentv.live.data

internal object ViewingHistory {
    const val LIMIT = 30

    fun record(old: List<String>, id: String): List<String> = buildList {
        add(id)
        for (entry in old) {
            if (size == LIMIT) break
            if (entry.isNotBlank() && entry !in this) add(entry)
        }
    }

    fun visible(ids: List<String>, lookup: (String) -> Channel?): List<Channel> =
        ids.distinct().mapNotNull(lookup)
}
