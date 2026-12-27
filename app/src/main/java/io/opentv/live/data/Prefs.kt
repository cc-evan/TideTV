// Modified by TideTV contributors on 2026-12-27. GPL-3.0. See NOTICE.
package io.opentv.live.data

import android.content.Context

/**
 * 应用设置。全部用 SharedPreferences 持久化，不依赖任何账号或会员。
 */
class Prefs(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences("freetv", Context.MODE_PRIVATE)

    private val demoStars = HashSet<String>()

    var resumeOnStart: Boolean
        get() = sp.getBoolean("resume_on_start", false)
        set(value) = sp.edit().putBoolean("resume_on_start", value).apply()

    var rememberRecent: Boolean
        get() = sp.getBoolean("remember_recent", true)
        set(value) {
            sp.edit().putBoolean("remember_recent", value).apply()
            if (!value) clearRecent()
        }

    var cinematic: Boolean
        get() = sp.getBoolean("cinematic", true)
        set(value) = sp.edit().putBoolean("cinematic", value).apply()

    var darkMode: Boolean
        get() = sp.getBoolean("dark_mode", false)
        set(value) = sp.edit().putBoolean("dark_mode", value).apply()

    init {
        // 1.1 已配置过来源的用户保留原来的浅色外观。首次安装优先降低夜间大屏亮度。
        if (!sp.contains("dark_mode")) darkMode = !sp.contains("sources") && !sp.contains("last_channel")
    }

    /** 限制额外直播流，不影响用户对预热与预览的原始设置。 */
    var singleConnection: Boolean
        get() = sp.getBoolean("single_connection", false)
        set(value) = sp.edit().putBoolean("single_connection", value).apply()

    var autoRoutes: Boolean
        get() = sp.getBoolean("auto_routes", true)
        set(value) = sp.edit().putBoolean("auto_routes", value).apply()

    val recentIds: List<String>
        get() = if (rememberRecent) sp.getString("recent_ids", null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
            else emptyList()

    fun recordPlaying(channel: Channel) {
        if (DemoCatalog.isSample(channel)) return
        if (!rememberRecent) return
        val updated = ViewingHistory.record(recentIds, channel.id)
        sp.edit().putString("last_channel", channel.id)
            .putString("recent_ids", updated.joinToString(",")).apply()
    }

    fun clearRecent() {
        sp.edit().remove("recent_ids").remove("last_channel").apply()
    }

    /** 启动时自动更新播放源 */
    var autoUpdateOnStart: Boolean
        get() = sp.getBoolean("auto_update", true)
        set(value) = sp.edit().putBoolean("auto_update", value).apply()

    /** 启动时自动更新节目单 */
    var autoUpdateEpg: Boolean
        get() = sp.getBoolean("auto_update_epg", true)
        set(value) = sp.edit().putBoolean("auto_update_epg", value).apply()

    /** 过滤标清源；仅新安装默认关闭，已有用户的设置保持不变 */
    var filterSd: Boolean
        get() = sp.getBoolean("filter_sd", false)
        set(value) = sp.edit().putBoolean("filter_sd", value).apply()

    /** 过滤 AVS/AVS2 编码源；仅新安装默认关闭，已有用户的设置保持不变 */
    var filterAvs: Boolean
        get() = sp.getBoolean("filter_avs", false)
        set(value) = sp.edit().putBoolean("filter_avs", value).apply()

    /** 换台时保留上一画面 */
    var keepLastFrame: Boolean
        get() = sp.getBoolean("keep_last_frame", true)
        set(value) = sp.edit().putBoolean("keep_last_frame", value).apply()

    /** 播放稳定后预热下一个频道，关闭可减少后台流量和解码开销 */
    var preloadNext: Boolean
        get() = sp.getBoolean("preload_next", true)
        set(value) = sp.edit().putBoolean("preload_next", value).apply()

    var previewEnabled: Boolean
        get() = sp.getBoolean("preview_enabled", true)
        set(value) = sp.edit().putBoolean("preview_enabled", value).apply()

    /** 频道列表是否网格模式 */
    var gridMode: Boolean
        get() = sp.getBoolean("grid_mode", true)
        set(value) = sp.edit().putBoolean("grid_mode", value).apply()

    /** 上次播放的频道 */
    var lastChannelId: String
        get() = sp.getString("last_channel", "") ?: ""
        set(value) = sp.edit().putString("last_channel", value).apply()

    /** 当前生效的 EPG 地址（来自播放源或手动设置） */
    var epgUrl: String
        get() = sp.getString("epg_url", "") ?: ""
        set(value) = sp.edit().putString("epg_url", value).apply()

    // 旧版手工设置的地址应继续优先。用户也可以明确关闭节目单。
    var guideMode: String
        get() = sp.getString("guide_mode", null) ?: if (epgUrl.isEmpty()) "auto" else "manual"
        set(value) = sp.edit().putString("guide_mode", value).apply()

    fun useGuide(mode: String, address: String) {
        sp.edit().putString("guide_mode", mode).putString("epg_url", address).apply()
    }

    /** 默认请求头，用于部分需要 UA/Referer 的源 */
    var defaultUserAgent: String
        get() = sp.getString("ua", DEFAULT_UA) ?: DEFAULT_UA
        set(value) = sp.edit().putString("ua", value).apply()

    var defaultReferer: String
        get() = sp.getString("referer", "") ?: ""
        set(value) = sp.edit().putString("referer", value).apply()

    /** 播放源配置（JSON） */
    var sourcesJson: String
        get() = sp.getString("sources", "") ?: ""
        set(value) = sp.edit().putString("sources", value).apply()

    val favorites: Set<String>
        get() = sp.getStringSet("favorites", emptySet()).orEmpty() + demoStars

    fun isFavorite(channelId: String): Boolean =
        channelId in demoStars || sp.getStringSet("favorites", emptySet())?.contains(channelId) == true

    fun clearSampleFavorites() = demoStars.clear()

    /** 返回收藏后的状态 */
    fun toggleFavorite(channelId: String): Boolean {
        if (DemoCatalog.channels.any { it.id == channelId }) {
            if (!demoStars.add(channelId)) demoStars.remove(channelId)
            return channelId in demoStars
        }
        val set = HashSet(sp.getStringSet("favorites", emptySet()).orEmpty())
        val added = if (set.contains(channelId)) {
            set.remove(channelId)
            false
        } else {
            set.add(channelId)
            true
        }
        sp.edit().putStringSet("favorites", set).apply()
        return added
    }

    companion object {
        const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 9; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
    }
}
