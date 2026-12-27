// 2026-12-27 TideTV：基于 Bolt IPTV 改为按地址隔离、后台解析和原子替换的节目单缓存。
package io.opentv.live.data

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.xml.sax.SAXException
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import kotlin.coroutines.coroutineContext

/** XMLTV 电子节目单。网络和磁盘操作在 IO 线程，界面只读取最新的完整快照。 */
class EpgRepository(private val context: Context, private val prefs: Prefs) {
    private val cacheFile = AtomicFile(File(context.filesDir, "epg.bin"))
    private val diskLock = Any()
    private val refreshLock = Mutex()

    @Volatile private var snapshot: EpgCache? = null
    private val current: EpgCache? get() = snapshot?.takeIf { it.source == prefs.epgUrl.trim() }

    val loaded: Boolean get() = current != null
    val hasData: Boolean get() = loaded
    val updatedAt: Long get() = current?.updatedAt ?: 0L
    @Volatile var lastError: String = ""
        private set

    /** 在 IO 线程调用。缓存失效不覆盖内存中已可用的节目。 */
    fun loadCache() {
        val url = prefs.epgUrl.trim()
        if (url.isEmpty()) return
        synchronized(diskLock) {
            if (loaded) return
            try {
                val saved = cacheFile.openRead().use { EpgCache.readFrom(it, url) } ?: return
                if (url == prefs.epgUrl.trim()) snapshot = saved
            } catch (_: FileNotFoundException) {
                // 首次启动
            } catch (_: Exception) {
                lastError = "节目单缓存损坏，请刷新"
            }
        }
    }

    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        refreshLock.withLock {
            val url = prefs.epgUrl.trim()
            if (url.isBlank()) {
                lastError = "未设置节目单地址"
                return@withLock false
            }
            if (!force && loaded && System.currentTimeMillis() - updatedAt in 0 until STALE_MS) {
                return@withLock true
            }
            try {
                val jobContext = coroutineContext
                val guide = withStream(url) { stream ->
                    XmltvReader.read(stream, System.currentTimeMillis()) { jobContext.ensureActive() }
                }
                jobContext.ensureActive()
                if (guide.channels.isEmpty()) {
                    lastError = "当前日期范围内没有有效节目"
                    return@withLock false
                }
                val result = EpgCache(url, System.currentTimeMillis(), guide)
                synchronized(diskLock) {
                    jobContext.ensureActive()
                    if (url != prefs.epgUrl.trim()) return@withLock false
                    snapshot = result
                    lastError = ""
                    try {
                        saveCache(result)
                    } catch (_: IOException) {
                        // 磁盘不足时保留上一份缓存，本次仍可从内存使用节目单。
                        lastError = "本次节目单未能保存到本地"
                    }
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                lastError = when (e) {
                    is SAXException -> "XMLTV 格式错误"
                    is java.net.SocketTimeoutException -> "连接节目单超时"
                    is IOException -> e.message?.takeIf {
                        it.startsWith("节目") || it.matches(Regex("""HTTP \d{3}"""))
                    } ?: "无法读取节目单，请检查地址和网络"
                    else -> "无法解析节目单，请检查地址和格式"
                }
                false
            }
        }
    }

    private fun withStream(url: String, read: (InputStream) -> EpgGuide): EpgGuide {
        if (url.startsWith("content://")) {
            return context.contentResolver.openInputStream(Uri.parse(url))?.use(read)
                ?: throw IOException("节目单文件不可用")
        }
        if (url.startsWith("/") || url.startsWith("file://")) {
            return File(url.removePrefix("file://")).inputStream().use(read)
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", prefs.defaultUserAgent)
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.use(read)
        } finally {
            conn.disconnect()
        }
    }

    private fun saveCache(cache: EpgCache) {
        val out = cacheFile.startWrite()
        try {
            cache.writeTo(out)
            cacheFile.finishWrite(out)
        } catch (e: Exception) {
            cacheFile.failWrite(out)
            throw e
        }
    }

    fun normalize(name: String): String = EpgGuide.normalize(name)

    fun programsFor(channel: Channel): List<Program> = current?.guide?.programsFor(channel).orEmpty()

    fun nowNext(channel: Channel): Pair<Program?, Program?> =
        if (DemoCatalog.isSample(channel)) DemoCatalog.nowNext(channel, System.currentTimeMillis())
        else current?.guide?.nowNext(channel, System.currentTimeMillis()) ?: (null to null)

    fun programsForDay(channel: Channel, dayOffset: Int): List<Program> {
        if (DemoCatalog.isSample(channel)) return DemoCatalog.day(channel, dayOffset)
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, dayOffset)
        }
        val start = calendar.timeInMillis
        calendar.add(Calendar.DAY_OF_YEAR, 1)
        val end = calendar.timeInMillis
        return programsFor(channel).filter { it.stop > start && it.start < end }
    }

    companion object {
        private const val STALE_MS = 6 * 3600_000L
    }
}
