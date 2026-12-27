// Modified by TideTV contributors on 2026-12-27. GPL-3.0. See NOTICE.
package io.opentv.live.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import io.opentv.live.App
import java.io.File
import java.util.concurrent.Executors

/** 主线程只查内存。单个 IO 线程串行读写 JPEG，避免读取尚未写完的文件。 */
object PreviewStore {
    // 每个频道仍只抓一次，较大的屏幕直接复用同一张清晰预览。
    private val highDetail = App.get().capacity.fetchers > 1
    val WIDTH = if (highDetail) 512 else 320
    val HEIGHT = WIDTH * 9 / 16
    private const val VALIDITY_MS = 24L * 60 * 60 * 1000
    private const val MAX_FILES = 400
    private val memory = object : LruCache<String, Bitmap>((if (highDetail) 8 else 5) * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val failed = LruCache<String, Long>(512)
    private val timestamps = LruCache<String, Long>(1024)
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val dir by lazy { File(App.get().cacheDir, "previews").apply { mkdirs() } }
    private var writes = 0

    // 大背景命中内存才取图，避免快速移动焦点时插入额外磁盘与网络工作。
    fun peek(id: String): Bitmap? = memory.get(id)

    fun load(id: String, ready: (Bitmap?) -> Unit) {
        memory.get(id)?.let { ready(it); return }
        if (timestamps.get(id) == 0L) { ready(null); return }
        io.execute {
            val file = File(dir, "$id.jpg")
            val stamp = file.lastModified()
            val decoded = if (stamp > 0L) BitmapFactory.decodeFile(file.path) else null
            main.post {
                val latest = memory.get(id)
                if (latest == null) {
                    timestamps.put(id, if (decoded == null) 0L else stamp)
                    if (decoded != null) memory.put(id, decoded)
                }
                ready(latest ?: decoded)
            }
        }
    }

    fun has(id: String): Boolean {
        val time = timestamps.get(id) ?: return false
        return System.currentTimeMillis() - time in 0 until VALIDITY_MS
    }

    fun put(id: String, bitmap: Bitmap) {
        memory.put(id, bitmap)
        timestamps.put(id, System.currentTimeMillis())
        io.execute {
            runCatching {
                File(dir, "$id.jpg").outputStream().buffered().use {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it)
                }
                if (++writes % 32 == 1) dir.listFiles()?.sortedByDescending { it.lastModified() }
                    ?.drop(MAX_FILES)?.forEach { it.delete() }
            }
        }
    }

    fun isFailed(id: String): Boolean =
        System.currentTimeMillis() - (failed.get(id) ?: 0L) in 0 until 300_000L

    fun markFailed(id: String) {
        failed.put(id, System.currentTimeMillis())
    }
}
