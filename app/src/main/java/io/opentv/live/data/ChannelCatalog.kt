// TideTV 2026-12-27：一次构建筛选结果、分组和索引，刷新时作为同一份快照发布。
package io.opentv.live.data

/** 保留每个源未过滤的频道，启停、显示标清等操作不必重新联网。 */
internal class ChannelCatalog(
    sources: List<Source>,
    raw: Map<String, List<Channel>>,
    filterSd: Boolean,
    filterAvs: Boolean
) {
    private val byId = HashMap<String, Channel>()
    private val byGroup = LinkedHashMap<String, MutableList<Channel>>()
    val channels: List<Channel>
    val groups: List<String>
    val hasUnfilteredChannels: Boolean

    init {
        val visible = ArrayList<Channel>()
        var hasChannels = false
        for (source in sources) {
            if (!source.enabled) continue
            val all = raw[source.id].orEmpty()
            if (all.isNotEmpty()) hasChannels = true
            for (channel in all) {
                if (filterSd && isSd(channel.name)) continue
                if (filterAvs && channel.name.contains("AVS", true)) continue
                val item = channel.copy(number = visible.size + 1)
                visible.add(item)
                byId[item.id] = item
                byGroup.getOrPut(item.groupName) { ArrayList() }.add(item)
            }
        }
        channels = visible
        groups = byGroup.keys.toMutableList().apply {
            if (remove(M3uParser.GROUP_4K)) add(M3uParser.GROUP_4K)
        }
        hasUnfilteredChannels = hasChannels
    }

    fun byId(id: String): Channel? = byId[id]
    fun groupSize(group: String): Int = byGroup[group]?.size ?: 0

    fun search(group: String?, favorites: Set<String>?, query: String): List<Channel> {
        val base = if (group.isNullOrBlank() || group == ChannelRepository.GROUP_ALL) channels
            else byGroup[group].orEmpty()
        val q = query.trim()
        if (q.isEmpty() && favorites == null) return base
        val number = q.toIntOrNull()
        return base.filter {
            (favorites == null || it.id in favorites) &&
                (q.isEmpty() || it.number == number || it.name.contains(q, true) ||
                    it.groupName.contains(q, true) || it.tvgId.contains(q, true))
        }
    }

    companion object {
        private val sdRegex = Regex("""(^|[^A-Z0-9])(SD|480[PI]|576[PI]|360P)($|[^A-Z0-9])""", RegexOption.IGNORE_CASE)

        private fun isSd(name: String): Boolean {
            if (name.contains("1080") || name.contains("4K", true) || name.contains("高清")) return false
            return name.contains("标清") || sdRegex.containsMatchIn(name)
        }
    }
}
