package io.opentv.live.appearance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import io.opentv.live.R
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.util.UUID

/** The original is never read outside this app. Only a small still is bound to each card. */
internal class Album(private val context: Context) {
    private val prefs = context.getSharedPreferences("tide_visuals", Context.MODE_PRIVATE)
    private val base by lazy { File(context.noBackupFilesDir, "art").apply { mkdirs() } }
    private val thumbnails = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    @Volatile private var personal = prefs.getString("album", "").orEmpty()
        .split('|').mapNotNull(Picture::parse).distinctBy { it.key }.take(ArtPolicy.MAX_COUNT)
    @Volatile var revision = 0L
        private set

    val wall: String get() = prefs.getString("wall", Scene.AUTO) ?: Scene.AUTO
    val welcome: String get() = prefs.getString("welcome", null) ?: wall

    enum class Target { BOTH, WELCOME, CHANNELS }

    fun setBackground(key: String, target: Target) {
        val before = welcome
        val screen = if (target == Target.WELCOME) wall else key
        val landing = if (target == Target.CHANNELS) before else key
        prefs.edit().putString("wall", screen)
            .putString("welcome", landing.takeIf { it != screen }).apply()
        revision++
    }
    var heroArt: Boolean
        get() = prefs.getBoolean("hero_art", true)
        set(value) { prefs.edit().putBoolean("hero_art", value).apply(); revision++ }
    var shade: Int
        get() = prefs.getInt("shade", 1).coerceIn(0, 2)
        set(value) { prefs.edit().putInt("shade", value).apply(); revision++ }
    var fit: Int
        get() = prefs.getInt("fit", 0).coerceIn(0, 3)
        set(value) { prefs.edit().putInt("fit", value).apply(); revision++ }
    var columns: Int
        get() = prefs.getInt("columns", 0)
        set(value) { prefs.edit().putInt("columns", value).apply(); revision++ }
    var showClock: Boolean
        get() = prefs.getBoolean("clock", true)
        set(value) { prefs.edit().putBoolean("clock", value).apply(); revision++ }
    var numbers: Boolean
        get() = prefs.getBoolean("numbers", true)
        set(value) { prefs.edit().putBoolean("numbers", value).apply(); revision++ }
    var programs: Boolean
        get() = prefs.getBoolean("programs", true)
        set(value) { prefs.edit().putBoolean("programs", value).apply(); revision++ }
    var reduceMotion: Boolean
        get() = prefs.getBoolean("reduce", false)
        set(value) { prefs.edit().putBoolean("reduce", value).apply(); revision++ }
    var clockStyle: Int
        get() = prefs.getInt("clock_style",0).coerceIn(0,2)
        set(value) { prefs.edit().putInt("clock_style",value).apply() }
    var wallSeconds: Int
        get() = prefs.getInt("wall_seconds",0).takeIf { it in listOf(0,30,60,300,900) } ?: 0
        set(value) { prefs.edit().putInt("wall_seconds",value).apply(); revision++ }
    var frameClock: Boolean
        get() = prefs.getBoolean("frame_clock", true)
        set(value) { prefs.edit().putBoolean("frame_clock", value).apply() }
    var frameSeconds: Int
        get() = prefs.getInt("frame_seconds", 0).takeIf { it in listOf(0, 15, 30, 60, 300) } ?: 0
        set(value) { prefs.edit().putInt("frame_seconds", value).apply() }

    val count get() = personal.size
    val bytes get() = personal.sumOf { it.size }

    fun scenes(cover: Boolean = false): List<Scene> = buildList {
        add(Scene(Scene.AUTO, if (cover) "原始封面" else "跟随频道"))
        addAll(Scene.stock)
        personal.forEachIndexed { i, photo ->
            val fallback = when {
                photo.type == PictureType.MP4 -> "我的视频 "
                photo.type.animated -> "我的动图 "
                else -> "我的照片 "
            } + (personal.size - i)
            add(Scene(photo.key, prefs.getString("label." + photo.key, null) ?: fallback, photo))
        }
        if (!cover) add(Scene(Scene.SOLID, "极简纯色"))
    }

    /** Do not mix user photos with the public, built-in scenery during any rotation. */
    fun sequence(start: Scene): List<Scene> = if (start.personal) scenes().filter { it.personal } else Scene.stock

    fun rename(item: Picture, text: String) {
        if (item !in personal) return
        val label = ArtPolicy.label(text)
        prefs.edit().putString("label." + item.key, label.takeIf { it.isNotEmpty() }).apply()
        revision++
    }

    fun resolve(key: String) = scenes().firstOrNull { it.key == key } ?: Scene(Scene.AUTO, "跟随频道")
    fun artwork(channel: String): String? = prefs.getString("card.$channel", null)
    fun applyTo(channel: String?, key: String) {
        if (channel == null) setBackground(key, Target.BOTH) else {
            val editor = prefs.edit()
            if (key == Scene.AUTO) editor.remove("card.$channel") else editor.putString("card.$channel", key)
            editor.apply()
            revision++
        }
    }

    fun restoreDisplay() {
        val editor = prefs.edit()
        for (item in listOf("wall", "welcome", "hero_art", "shade", "fit", "columns", "clock", "numbers", "programs", "reduce",
            "frame_clock", "frame_seconds", "clock_style", "wall_seconds")) editor.remove(item)
        editor.apply()
        revision++
    }

    fun resource(key: String) = when (key) {
        Scene.ALPINE -> R.drawable.wall_alpine
        Scene.DUNES -> R.drawable.wall_dunes
        else -> R.drawable.coast_dusk
    }

    fun original(photo: Picture) = File(File(base, photo.key), if (photo.type == PictureType.MP4) "motion.mp4" else "image")
    fun cached(key: String) = thumbnails.get(key)
    /** Call from a worker thread. Bundled images and imports share a bounded cache of posters. */
    fun poster(key: String): Bitmap? {
        thumbnails.get(key)?.let { return it }
        val bm = when (key) {
            Scene.NORTH -> context.assets.open("gallery/north.gif").use { BitmapFactory.decodeStream(it) }
            Scene.COAST, Scene.ALPINE, Scene.DUNES, Scene.AUTO ->
                BitmapFactory.decodeResource(context.resources, resource(key), BitmapFactory.Options().apply { inSampleSize = 4 })
            else -> {
                val item = personal.firstOrNull { it.key == key } ?: return null
                val path = File(File(base, item.key), "thumb.jpg")
                BitmapFactory.decodeFile(path.path, BitmapFactory.Options().apply {
                    inSampleSize = if (item.type == PictureType.MP4 && maxOf(item.width,item.height) > 720) 2 else 1
                })
            }
        }
        if (bm != null) thumbnails.put(key, bm)
        return bm
    }

    /** A cancelled phone session may leave no live selection or saved file behind. */
    class Pending(val item: Picture, private val folder: File) : java.io.Closeable {
        internal fun move(target: File) = folder.renameTo(target)
        override fun close() { if (folder.exists()) folder.deleteRecursively() }
    }

    fun prepare(input: InputStream, expected: Int? = null): Pending {
        require(count < ArtPolicy.MAX_COUNT) { "相册已满。请先在「管理相册」删除一个项目。" }
        val key = "a" + UUID.randomUUID().toString().replace("-", "")
        val folder = File(base, "pending-$key")
        if (!folder.mkdir()) throw IOException("Storage unavailable")
        try {
            val file = File(folder, "image")
            val buffer = ByteArray(32 * 1024)
            var total = 0
            file.outputStream().use { out ->
                while (expected == null || total < expected) {
                    val limit = if (expected == null) buffer.size else minOf(buffer.size, expected - total)
                    val n = input.read(buffer, 0, limit)
                    if (n < 0) break
                    if (n == 0) throw IOException("Empty read")
                    total += n
                    require(total <= ArtPolicy.MAX_UPLOAD) { "上传文件不能超过 24 MB。" }
                    out.write(buffer, 0, n)
                }
            }
            require(expected == null || total == expected) { "传输未完成，请重新发送。" }
            require(bytes + total <= ArtPolicy.MAX_TOTAL) { "相册空间不足。请先删除不需要的内容。" }
            val type = file.inputStream().use { ArtHeader.inspect(it, file.length()) }
            if (type == PictureType.MP4) return Pending(ClipImport.prepare(folder,file,key),folder)
            require(type != PictureType.MOTION_WEBP || Build.VERSION.SDK_INT >= 28) {
                "此电视需要 GIF 动图。动态 WebP 需要 Android 9 或更新系统。"
            }
            require(type != PictureType.HEIC || Build.VERSION.SDK_INT >= 28) {
                "此电视不支持 HEIC。请在手机上把照片另存为 JPG。"
            }
            require(type != PictureType.AVIF || Build.VERSION.SDK_INT >= 31) {
                "AVIF 需要 Android 12 或更新系统，请另存为 JPG。"
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (type == PictureType.HEIC || type == PictureType.AVIF) {
                require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                    "此电视无法读取该 ${type.title} 文件，请在手机上另存为 JPG 后重试。"
                }
            }
            ArtPolicy.checkSize(bounds.outWidth, bounds.outHeight)
            val photo = Picture(key, type, bounds.outWidth, bounds.outHeight, total.toLong())
            val thumb = ArtDecoder.still(file, photo, 512)
            require(thumb != null) { "此图片无法解码，请尝试另一张。" }
            try {
                File(folder, "thumb.jpg").outputStream().buffered().use {
                    if (!thumb.compress(Bitmap.CompressFormat.JPEG, 90, it)) throw IOException("Thumbnail failed")
                }
            } finally { thumb.recycle() }
            return Pending(photo, folder)
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw e
        }
    }

    fun commit(pending: Pending): Picture = commitBatch(listOf(pending)).first()

    /** Files are staged outside the commit lock. A failed batch leaves no published references. */
    @Synchronized fun commitBatch(items: List<Pending>): List<Picture> {
        require(items.size in 1..ArtPolicy.BATCH_LIMIT)
        val incoming = items.map { it.item }
        require(count + incoming.size <= ArtPolicy.MAX_COUNT && bytes + incoming.sumOf { it.size } <= ArtPolicy.MAX_TOTAL) {
            "相册空间不足，请减少所选文件或在「管理相册」中删除部分内容。"
        }
        val moved = ArrayList<File>(items.size)
        try {
            for (pending in items) {
                val target = File(base,pending.item.key)
                if (target.exists() || !pending.move(target)) throw IOException("Could not save file")
                moved.add(target)
            }
            val next = incoming + personal
            prefs.edit().putString("album", next.joinToString("|") { it.encode() }).apply()
            personal = next
            revision++
            return incoming
        } catch (e: Throwable) {
            moved.forEach { it.deleteRecursively() }
            throw e
        }
    }

    @Synchronized fun remove(item: Picture) {
        require(personal.any { it == item })
        val next = personal.filterNot { it.key == item.key }
        val editor = prefs.edit().putString("album", next.joinToString("|") { it.encode() })
        editor.remove("label." + item.key)
        val nextWelcome = if (welcome == item.key) Scene.AUTO else welcome
        val nextWall = if (wall == item.key) Scene.AUTO else wall
        editor.putString("wall", nextWall).putString("welcome", nextWelcome.takeIf { it != nextWall })
        for ((k, v) in prefs.all) {
            if (k.startsWith("card.") && v == item.key) editor.remove(k)
        }
        editor.apply()
        personal = next
        revision++
        thumbnails.remove(item.key)
        File(base, item.key).deleteRecursively()
    }

    @Synchronized fun prune() {
        val existing = personal.filter { original(it).isFile }
        if (existing != personal) (personal - existing.toSet()).forEach { remove(it) }
        val inUse = personal.map { it.key }.toSet()
        base.listFiles()?.filter { it.isDirectory && it.name !in inUse &&
            Regex("(?:pending-)?a[0-9a-f]{32}").matches(it.name) &&
            System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.deleteRecursively() }
    }
}
