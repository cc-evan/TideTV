package io.opentv.live.appearance

import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.data.SourceWebServer
import io.opentv.live.ui.QrCode
import io.opentv.live.ui.showOnTv

/** The capability shown to the owner of this TV is valid only while this dialog is open. */
internal class PictureTransfer(private val ui: GalleryUi, private val imported: (Picture, Int) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val context = ui.context
    private val album = App.get().album
    private var dialog: AlertDialog? = null
    private val expire = Runnable {
        close()
        note("二维码已过期，请重新选择「手机上传」。")
    }
    private fun note(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    fun close() {
        main.removeCallbacks(expire)
        dialog?.dismiss()
        dialog = null
        current?.stop()
        current = null
    }

    private var current: SourceWebServer? = null
    fun open() {
        close()
        lateinit var server: SourceWebServer
        val page = context.assets.open("gallery/upload.html").bufferedReader().use { it.readText() }
            .replace("TV_AVAILABLE", (ArtPolicy.MAX_COUNT - album.count).toString())
            .replace("TV_CAPACITY", (ArtPolicy.MAX_TOTAL - album.bytes).coerceAtLeast(0).toString())
            .replace("TV_BATCH", ArtPolicy.BATCH_LIMIT.toString())
            .replace("TV_ANDROID",android.os.Build.VERSION.SDK_INT.toString())
        server = SourceWebServer({ _,_,_ -> }, { _,_,_ -> false },
            photoPage = SourceWebServer.PhotoPage(page) { stream, sizes ->
                require(sizes.size + album.count <= ArtPolicy.MAX_COUNT &&
                    sizes.sum() + album.bytes <= ArtPolicy.MAX_TOTAL) { "相册空间不足，请减少所选文件。" }
                val staged = ArrayList<Album.Pending>(sizes.size)
                try {
                    sizes.forEachIndexed { index, length ->
                        try {
                            staged.add(album.prepare(stream,length))
                        } catch (e: IllegalArgumentException) {
                            if (sizes.size == 1) throw e
                            val reason = e.message?.takeIf { text -> text.any { it in '一'..'龥' } } ?: "请检查格式。"
                            throw IllegalArgumentException("第 ${index + 1} 项无法导入，整组未保存。$reason")
                        }
                    }
                } catch (e: Throwable) {
                    staged.forEach { it.close() }
                    throw e
                }
                object : SourceWebServer.Upload {
                    override fun accept() {
                        val saved = album.commitBatch(staged)
                        main.post {
                            if (server === current) {
                                this@PictureTransfer.close()
                                imported(saved.first(), saved.size)
                            }
                        }
                    }
                    override fun close() = staged.forEach { it.close() }
                }
            })
        if (!server.start() || server.addresses.all { it.startsWith("http://127.") }) {
            server.stop()
            note("未检测到局域网。请连接网络，或使用「本地文件」。")
            return
        }
        current = server
        val brief = ui.compact
        val size = ui.dp(if (brief) 155 else 207)
        val pad = ui.dp(if (brief) 18 else 25)
        val wrap = ui.rail(true).apply {
            setPadding(pad,pad,pad,pad)
            background = ui.shape(0xff1d1d21.toInt(),24,0x36ffffff)
        }
        val code = ImageView(context).apply {
            setImageBitmap(QrCode.render(server.qrUrl, size))
            contentDescription = "手机上传二维码"
        }
        wrap.addView(code,ui.line(size,size))
        val instructions = ui.rail().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ui.txt("手机上传", if (brief) 19 else 24, true),ui.line(-1,-2))
            addView(ui.txt("手机与电视连上同一网络。扫码选择照片、动图或短片，每次最多 6 项。", if (brief) 12 else 14,
                color = ui.muted, lines = 3),ui.line(-1,-2).apply { topMargin = ui.dp(9) })
            addView(ui.txt("单张图片不超过 12 MB，每批共 24 MB。二维码 5 分钟内有效，提交后失效。",
                if (brief) 11 else 12,color = ui.muted,lines = 3),ui.line(-1,-2).apply { topMargin=ui.dp(7) })
            addView(ui.button("关闭") { close() },ui.line(ui.dp(92),ui.dp(35)).apply { topMargin=ui.dp(13) })
        }
        wrap.addView(instructions,ui.line(ui.dp(if (brief) 235 else 285),-2).apply { leftMargin=pad })
        val box = AlertDialog.Builder(context,R.style.Theme_FreeTV_Dialog).setView(wrap).create()
        box.setOnDismissListener {
            server.stop()
            if (current === server) {
                main.removeCallbacks(expire)
                current = null
                dialog = null
            }
        }
        dialog = box
        box.showOnTv(sensitive = true)
        box.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(.65f)
            setLayout(size + ui.dp(if (brief) 235 else 285) + pad * 3, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        main.postDelayed(expire, 300_000L)
    }
}
