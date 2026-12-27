// 2026-12-27 TideTV：XMLTV 节目索引、频道别名与时间轴查询。
package io.opentv.live.data

import java.util.Locale

/** 一次刷新只发布一份索引。每个频道按开始时间排序，无重叠、重复时段。 */
internal class EpgGuide(
    val channels: Map<String, List<Program>>,
    val aliases: Map<String, String>
) {
    fun programsFor(channel: Channel): List<Program> {
        val id = channel.tvgId.trim()
        if (id.isNotEmpty()) {
            channels[id]?.let { return it }
            byName(id)?.let { return it }
        }
        return channels[channel.name] ?: byName(channel.name).orEmpty()
    }

    private fun byName(name: String): List<Program>? {
        val key = compact(name)
        aliases[key]?.let { return channels[it] }
        val short = simplify(key)
        return channels[aliases[short] ?: aliases[short.removeSuffix("频道").removeSuffix("综合")]]
    }

    fun nowNext(channel: Channel, now: Long): Pair<Program?, Program?> {
        val list = programsFor(channel)
        val hit = list.binarySearchBy(now) { it.start }
        val nextIndex = if (hit >= 0) hit + 1 else -hit - 1
        val current = list.getOrNull(nextIndex - 1)?.takeIf { it.stop > now }
        return current to list.getOrNull(nextIndex)
    }

    companion object {
        private val separators = Regex("""[\s._·\-()（）【】\[\]]+""")
        private val quality = Regex("""(?:1080[pi]|720[pi]|2160[pi]|480[pi]|576[pi]|[48]k|[uf]?hd|sd|超高清|高清|标清|超清|高码)+$""")
        private fun compact(name: String) = name.lowercase(Locale.ROOT).replace(separators, "")
        private fun simplify(key: String) = key.replace(quality, "").ifEmpty { key }
        fun normalize(name: String) = simplify(compact(name))

        fun index(
            channels: Map<String, MutableList<Program>>,
            names: Map<String, List<String>>
        ): EpgGuide {
            val aliases = HashMap<String, String>()
            // 同名台不按文件顺序任意选一个。精确匹配优先，次选去画质后缀的别名。
            fun register(key: String, id: String) {
                if (key.isBlank()) return
                val previous = aliases[key]
                aliases[key] = if (previous == null || previous == id) id else ""
            }
            for ((id, list) in channels) {
                order(list)
                register(compact(id), id)
                names[id]?.forEach { register(compact(it), id) }
            }
            val exactKeys = aliases.keys.toHashSet()
            for (key in exactKeys) {
                val short = simplify(key)
                val base = short.removeSuffix("频道").removeSuffix("综合")
                if (short !in exactKeys) register(short, aliases.getValue(key))
                if (base !in exactKeys) register(base, aliases.getValue(key))
            }
            aliases.values.removeAll { it.isEmpty() }
            return EpgGuide(channels, aliases)
        }

        private fun order(list: MutableList<Program>) {
            list.sortBy { it.start }
            var count = 0
            for (item in list) {
                if (count == 0 || item.start != list[count - 1].start) list[count++] = item
            }
            list.subList(count, list.size).clear()
            for (index in list.indices) {
                val item = list[index]
                val next = list.getOrNull(index + 1)?.start ?: Long.MAX_VALUE
                val stop = when {
                    item.stop > item.start -> minOf(item.stop, next)
                    next <= item.start + 6 * 3600_000L -> next
                    else -> item.start + 30 * 60_000L
                }
                if (stop != item.stop) list[index] = item.copy(stop = stop)
            }
        }
    }
}
