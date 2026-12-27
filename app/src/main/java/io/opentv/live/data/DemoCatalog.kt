// TideTV 2026-12-27。仅允许这里登记的本地短片，播放列表无法指向应用内资产。
package io.opentv.live.data

import java.util.Calendar

internal object DemoCatalog {
    private const val ID = "tide-offline"
    private const val SLOT = 30 * 60_000L
    private data class Scene(val key: String, val name: String, val group: String, val titles: List<String>)
    private val scenes = listOf(
        Scene("beacon", "海岸灯塔", "山海", listOf("灯塔守望", "海风与白帆", "日落时分")),
        Scene("balloon", "云上漫游", "旅行", listOf("山谷上空", "清晨飞行", "追逐晨光")),
        Scene("rail", "山间列车", "旅行", listOf("雪峰快车", "沿途秋色", "穿过山林")),
        Scene("aurora", "极光之夜", "山海", listOf("北方小屋", "湖畔星光", "极光漫舞")),
        Scene("wind", "风车花田", "旅行", listOf("薰衣草季", "原野微风", "远方来信")),
        Scene("orbit", "星际旅程", "星空", listOf("行星光环", "漫游星系", "环绕轨道"))
    )
    val source = Source(ID, "离线体验", "", channelCount = scenes.size)
    val channels = scenes.mapIndexed { i, s ->
        Channel("sample_" + s.key, s.name, "", "", s.group,
            "asset:///trial/${s.key}.mp4", ID, i + 1)
    }

    fun isSample(c: Channel) =
        c.sourceId == ID && channels.any { it.id == c.id && it.url == c.url }

    private fun program(channel: Channel, start: Long): Program {
        val scene = scenes.first { channel.id == "sample_" + it.key }
        val index = ((start / SLOT) % scene.titles.size).toInt().let { if (it < 0) it + scene.titles.size else it }
        return Program(channel.id, scene.titles[index], "离线体验 · 循环短片", start, start + SLOT)
    }

    fun nowNext(channel: Channel, now: Long): Pair<Program, Program> {
        val start = now - now % SLOT
        return program(channel, start) to program(channel, start + SLOT)
    }

    fun day(channel: Channel, offset: Int): List<Program> {
        val day = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, offset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = day.timeInMillis
        day.add(Calendar.DAY_OF_YEAR, 1)
        val end = day.timeInMillis
        return (start - start % SLOT until end step SLOT).map { program(channel, it) }
    }
}
