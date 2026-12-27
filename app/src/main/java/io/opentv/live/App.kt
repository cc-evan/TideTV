// Modified by TideTV contributors on 2026-12-27. GPL-3.0. See NOTICE.
package io.opentv.live

import android.app.Application
import io.opentv.live.data.ChannelRepository
import io.opentv.live.data.EpgRepository
import io.opentv.live.data.Prefs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

class App : Application() {

    lateinit var channelCache: Deferred<Unit>
        private set

    internal val capacity by lazy {
        val manager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        val memory = android.app.ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        DeviceCapacity(manager.isLowRamDevice, manager.memoryClass, memory.totalMem)
    }

    internal val album by lazy { io.opentv.live.appearance.Album(this) }

    lateinit var prefs: Prefs
        private set
    lateinit var channels: ChannelRepository
        private set
    lateinit var epg: EpgRepository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
            if (prefs.darkMode) androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
            else androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
        )
        channels = ChannelRepository(this, prefs, capacity.fetchers)
        epg = EpgRepository(this, prefs)
        channels.loadSources()
        channelCache = CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
            channels.loadCache()
            runCatching { album.prune() }
        }
    }

    companion object {
        private lateinit var instance: App
        fun get(): App = instance
    }
}
