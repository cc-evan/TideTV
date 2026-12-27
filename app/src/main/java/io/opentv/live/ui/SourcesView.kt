// Modified by TideTV contributors on 2026-12-27. GPL-3.0. See NOTICE.
package io.opentv.live.ui

import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.data.Source
import io.opentv.live.data.SourceWebServer
import io.opentv.live.data.SourceBatch
import java.io.File
import java.util.UUID

/**
 * 播放源管理页：添加/编辑/删除订阅源，导入本地播放列表。
 */
class SourcesView(context: Context) : LinearLayout(context) {

    var onRefreshRequest: ((String?) -> Unit)? = null
    var onChanged: (() -> Unit)? = null
    var onClose: (() -> Unit)? = null

    private val repo = App.get().channels
    private val inflater = LayoutInflater.from(context)
    private val adapter = SourceAdapter()

    private val list: RecyclerView
    private val status: TextView

    private val expireQr = Runnable {
        closeQrDialog()
        Toast.makeText(context, "二维码已过期，请重新打开扫码添加", Toast.LENGTH_LONG).show()
    }

    /** 扫码添加时临时启动的局域网服务 */
    private var qrServer: SourceWebServer? = null
    private var qrDialog: AlertDialog? = null
    private var addressDialog: AlertDialog? = null
    private var updating = false

    fun showUpdate(busy: Boolean) {
        updating = busy
        updateStatus()
    }

    private val picker = (context as AppCompatActivity).registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) onFilePicked(uri)
    }

    init {
        orientation = VERTICAL
        inflater.inflate(R.layout.view_sources, this, true)

        list = findViewById(R.id.sourceList)
        status = findViewById(R.id.sourceStatus)
        if (Ui.compact(context)) {
            val title = findViewById<TextView>(R.id.sourceTitle)
            title.textSize = 21f
            val group = title.parent as LinearLayout
            group.orientation = HORIZONTAL
            group.gravity = android.view.Gravity.CENTER_VERTICAL
            (status.layoutParams as LayoutParams).marginStart = Ui.dpi(context, 16f)
            val header = findViewById<LinearLayout>(R.id.sourceHeader)
            header.layoutParams.height = Ui.dpi(context, 60f)
            val actions = findViewById<LinearLayout>(R.id.sourceActions)
            header.removeView(actions)
            val inset = Ui.dpi(context, 28f)
            actions.setPadding(inset, 0, inset, Ui.dpi(context, 8f))
            (header.parent as LinearLayout).addView(actions, 1, LayoutParams(-1, -2))
            for (i in 0 until actions.childCount) {
                val button = actions.getChildAt(i) as TextView
                button.setSingleLine()
                button.setPadding(0, 0, 0, 0)
                button.layoutParams = LayoutParams(0, Ui.dpi(context, 42f), 1f).apply {
                    if (i != 0) marginStart = Ui.dpi(context, 8f)
                }
            }
            findViewById<TextView>(R.id.btnAddFile).text = context.getString(R.string.import_file_short)
        }

        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        list.itemAnimator = null

        findViewById<TextView>(R.id.btnAddUrl).setOnClickListener { showEditDialog(null) }
        findViewById<TextView>(R.id.btnBack).setOnClickListener { onClose?.invoke() }
        findViewById<TextView>(R.id.btnAddQr).setOnClickListener { showQrDialog() }
        findViewById<TextView>(R.id.btnAddFile).setOnClickListener {
            runCatching { picker.launch(arrayOf("application/octet-stream", "text/*", "*/*")) }
                .onFailure { Toast.makeText(context, "当前设备没有文件选择器", Toast.LENGTH_SHORT).show() }
        }
        findViewById<TextView>(R.id.btnRefreshAll).setOnClickListener { onRefreshRequest?.invoke(null) }

        refresh()
    }

    fun refresh() {
        repo.loadSources()
        adapter.submit(repo.sources)
        updateStatus()
    }

    private fun updateStatus() {
        val enabled = repo.sources.count { it.enabled }
        status.text = if (repo.sources.isEmpty()) "在此添加订阅、单频道或文件"
            else if (updating) "正在读取播放列表…"
            else "启用 $enabled / ${repo.sources.size}  ·  共 ${repo.channels.size} 个频道"
    }

    /** 电视上展示二维码，手机扫码后可粘贴订阅地址，也可上传 m3u / txt 文件 */
    fun closeQrDialog() {
        removeCallbacks(expireQr)
        addressDialog?.dismiss()
        addressDialog = null
        qrServer?.stop()
        qrDialog?.dismiss()
    }

    fun showQrDialog() {
        closeQrDialog()
        lateinit var server: SourceWebServer
        server = SourceWebServer(
            onAddUrl = { name, url, epg ->
                registerSource(
                    Source(
                        id = UUID.randomUUID().toString(),
                        name = name.ifBlank { "订阅源 ${repo.sources.size + 1}" },
                        url = url,
                        epgUrl = epg
                    ), server
                )
            },
            onAddFile = { name, content, epg -> importUploadedFile(name, content, epg, server) },
            onAddStream = { name, url, epg ->
                registerSource(Source(UUID.randomUUID().toString(), name.ifBlank { "我的频道" },
                    url, kind = Source.KIND_STREAM, epgUrl = epg), server)
            }
        )
        if (!server.start()) {
            Toast.makeText(context, "局域网服务启动失败，请改用「添加订阅地址」", Toast.LENGTH_LONG).show()
            return
        }
        qrServer = server
        val addresses = server.addresses
        if (addresses.all { it.startsWith("http://127.") }) {
            server.stop()
            qrServer = null
            Toast.makeText(context, "未检测到局域网，请先联网，或选择其他方式导入", Toast.LENGTH_LONG).show()
            return
        }

        val compact = Ui.compact(context)
        val size = minOf(resources.configuration.screenHeightDp * 0.42f, if (compact) 168f else 244f)
        val qrSize = Ui.dpi(context, size)
        val pad = Ui.dpi(context, if (compact) 14f else 24f)
        val box = LinearLayout(context).apply {
            orientation = if (compact) HORIZONTAL else VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        box.addView(ImageView(context).apply {
            setImageBitmap(QrCode.render(server.qrUrl, qrSize))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LayoutParams(qrSize, qrSize))

        val instructions = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        fun line(textValue: String, fontSize: Float, colorId: Int, margin: Float) {
            instructions.addView(TextView(context).apply {
                text = textValue
                textSize = fontSize
                gravity = if (compact) android.view.Gravity.START else android.view.Gravity.CENTER
                setTextColor(context.getColor(colorId))
            }, LayoutParams(-1, -2).apply { topMargin = Ui.dpi(context, margin) })
        }
        line("手机与电视连接同一网络，用浏览器扫码", if (compact) 13f else 15f, R.color.text_primary, if (compact) 0f else 16f)
        line(if (compact) "支持地址、文件或文本。\n10 分钟内有效，提交一次后失效。"
            else "支持订阅地址、文件或粘贴频道文本\n本次二维码 10 分钟内可用，提交一次后失效",
            if (compact) 12f else 13f, R.color.text_secondary, 8f)
        box.addView(instructions, if (compact) LayoutParams(0, -2, 1f).apply { marginStart = pad }
            else LayoutParams(-1, -2))

        val dialog = AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
            .setTitle("扫码添加播放源")
            .setView(ScrollView(context).apply { isFocusable = false; addView(box) })
            .setNeutralButton("手动连接", null)
            .setNegativeButton("关闭", null)
            .create()
        dialog.setOnDismissListener {
            removeCallbacks(expireQr)
            server.stop()
            if (qrServer === server) qrServer = null
            if (qrDialog === dialog) {
                addressDialog?.dismiss()
                addressDialog = null
                qrDialog = null
            }
        }
        qrDialog = dialog
        dialog.showOnTv()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            addressDialog = AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
                .setTitle("在手机浏览器中打开以下地址")
                .setMessage(server.accessUrls.joinToString("\n\n") + "\n\n只在可信网络内使用，请勿分享链接。")
                .setPositiveButton("返回二维码", null).showOnTv()
        }
        postDelayed(expireQr, 10 * 60_000L)
    }

    /** 入库并刷新界面，可在任意线程调用 */
    private fun registerSource(source: Source, server: SourceWebServer) {
        post {
            if (qrServer !== server || !isAttachedToWindow) return@post
            repo.upsertSource(source)
            refresh()
            onChanged?.invoke()
            onRefreshRequest?.invoke(source.id)
            qrDialog?.dismiss()
        }
    }

    /** 把手机上传的 m3u / txt 内容落盘成本地播放列表 */
    private fun importUploadedFile(name: String, content: String, epg: String, server: SourceWebServer): Boolean {
        return try {
            val dir = File(context.filesDir, "imports").apply { mkdirs() }
            val safe = name.ifBlank { "手机上传" }
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .take(40)
            val file = File(dir, "${safe}_${System.currentTimeMillis()}.m3u")
            file.writeText(content)
            registerSource(
                Source(
                    id = UUID.randomUUID().toString(),
                    name = safe,
                    url = "file://${file.absolutePath}",
                    epgUrl = epg,
                    kind = Source.KIND_FILE
                ), server
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun onFilePicked(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val name = queryName(uri) ?: "本地播放列表"
        val source = Source(
            id = UUID.randomUUID().toString(),
            name = name.substringBeforeLast('.').ifBlank { "本地播放列表" },
            url = uri.toString(),
            kind = Source.KIND_FILE
        )
        repo.upsertSource(source)
        refresh()
        onChanged?.invoke()
        onRefreshRequest?.invoke(source.id)
    }

    private fun queryName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()

    private fun showEditDialog(existing: Source?) {
        val pad = Ui.dpi(context, 22f)
        val container = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(pad, pad, pad, 0)
        }

        val nameInput = addField(container, "名称", existing?.name.orEmpty().ifBlank { "我的订阅源" })
        val single = android.widget.CheckBox(context).apply {
            setText(R.string.direct_stream)
            isChecked = existing?.isStream == true
            textSize = 13f
            setTextColor(context.getColor(R.color.text_primary))
            visibility = if (existing?.isFile == true) View.GONE else View.VISIBLE
        }
        container.addView(single)
        val urlInput = addField(container, "订阅地址或单频道地址", existing?.url.orEmpty())
        val epgInput = addField(container, "XMLTV 节目单地址（可留空）", existing?.epgUrl.orEmpty())
        val uaInput = addField(container, "User-Agent（留空使用默认）", existing?.userAgent.orEmpty())
        val refererInput = addField(container, "Referer（可留空）", existing?.referer.orEmpty())
        val headersInput = addField(
            container,
            "自定义请求头（每行一条，如 Cookie: abc=1）",
            existing?.headers.orEmpty(),
            singleLine = false
        )

        if (existing?.isFile == true) {
            urlInput.setText(existing.url)
            urlInput.isEnabled = false
            urlInput.alpha = 0.6f
        }

        val scroll = ScrollView(context).apply { addView(container) }

        val dialog = AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
            .setTitle(if (existing == null) "添加播放源" else "编辑播放源")
            .setView(scroll)
            .setPositiveButton("保存", null)
            .setNegativeButton("取消", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text.toString().trim()
                val url = urlInput.text.toString().trim()
                val guide = epgInput.text.toString().trim()
                val stream = single.isChecked || url.startsWith("rtsp://", true)
                val valid = if (stream) SourceBatch.isMediaUrl(url) else SourceWebServer.isHttpUrl(url)
                if ((existing?.isFile != true && !valid) || (guide.isNotEmpty() && !SourceWebServer.isHttpUrl(guide))) {
                    Toast.makeText(context, "请输入完整地址，订阅和节目单需使用 HTTP 或 HTTPS", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val src = Source(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    name = name.ifBlank { "播放源" },
                    url = url,
                    kind = when {
                        existing?.isFile == true -> Source.KIND_FILE
                        stream -> Source.KIND_STREAM
                        else -> Source.KIND_URL
                    },
                    epgUrl = epgInput.text.toString().trim(),
                    userAgent = uaInput.text.toString().trim(),
                    referer = refererInput.text.toString().trim(),
                    headers = headersInput.text.toString().trim(),
                    enabled = existing?.enabled ?: true,
                    lastUpdate = existing?.lastUpdate ?: 0L,
                    lastError = "",
                    guideFromPlaylist = existing?.guideFromPlaylist == true && existing.epgUrl == guide
                )
                repo.upsertSource(src)
                dialog.dismiss()
                refresh()
                onChanged?.invoke()
                if (src.enabled) onRefreshRequest?.invoke(src.id)
            }
        }
        dialog.showOnTv()
    }

    private fun addField(
        parent: LinearLayout,
        label: String,
        value: String,
        singleLine: Boolean = true
    ): EditText {
        parent.addView(TextView(context).apply {
            text = label
            textSize = 12f
            setTextColor(context.getColor(R.color.text_secondary))
            setPadding(0, Ui.dpi(context, 10f), 0, Ui.dpi(context, 4f))
        })
        val input = EditText(context).apply {
            setText(value)
            textSize = 13f
            setTextColor(context.getColor(R.color.text_primary))
            setBackgroundResource(R.drawable.bg_search)
            if (singleLine) {
                maxLines = 1
                setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            } else {
                minLines = 3
                gravity = android.view.Gravity.TOP
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            }
            setPadding(Ui.dpi(context, 14f), Ui.dpi(context, 10f), Ui.dpi(context, 14f), Ui.dpi(context, 10f))
        }
        parent.addView(input, LinearLayout.LayoutParams(-1, -2))
        return input
    }

    private fun showSourceMenu(source: Source) {
        val items = arrayListOf<String>()
        items.add("刷新该源")
        items.add(if (source.enabled) "停用该源" else "启用该源")
        items.add("编辑")
        if (!source.isFile) items.add("复制地址")
        items.add("删除")

        AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
            .setTitle(source.name)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "刷新该源" -> {
                        repo.upsertSource(source.copy(enabled = true))
                        onRefreshRequest?.invoke(source.id)
                    }
                    "停用该源", "启用该源" -> {
                        repo.upsertSource(source.copy(enabled = !source.enabled))
                        refresh()
                        onChanged?.invoke()
                        if (!source.enabled && source.channelCount == 0) onRefreshRequest?.invoke(source.id)
                    }
                    "编辑" -> showEditDialog(source)
                    "复制地址" -> {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("playlist", source.url))
                        Toast.makeText(context, "地址已复制", Toast.LENGTH_SHORT).show()
                    }
                    "删除" -> {
                        AlertDialog.Builder(context, R.style.Theme_FreeTV_Dialog)
                            .setTitle("删除播放源？")
                            .setMessage("删除后该源的频道会被移除，其它源不受影响。")
                            .setPositiveButton("删除") { _, _ ->
                                repo.removeSource(source.id)
                                refresh()
                                onChanged?.invoke()
                            }
                            .setNegativeButton("取消", null)
                            .showOnTv()
                    }
                }
            }
            .showOnTv()
    }

    private inner class SourceAdapter : RecyclerView.Adapter<SourceAdapter.Holder>() {

        private var items: List<Source> = emptyList()

        inner class Holder(val root: View) : RecyclerView.ViewHolder(root)

        fun submit(list: List<Source>) {
            val before = items
            if (before == list) return
            val changes = androidx.recyclerview.widget.DiffUtil.calculateDiff(
                object : androidx.recyclerview.widget.DiffUtil.Callback() {
                    override fun getOldListSize() = before.size
                    override fun getNewListSize() = list.size
                    override fun areItemsTheSame(old: Int, new: Int) = before[old].id == list[new].id
                    override fun areContentsTheSame(old: Int, new: Int) = before[old] == list[new]
                }, false)
            items = list.toList()
            changes.dispatchUpdatesTo(this)
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(inflater.inflate(R.layout.item_source, parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val s = items[position]
            val v = holder.root
            v.findViewById<TextView>(R.id.name).text = s.name
            val state = v.findViewById<TextView>(R.id.state)
            state.text = when {
                !s.enabled -> "已停用"
                s.lastError.isNotBlank() -> "更新失败"
                else -> "${s.channelCount} 个频道"
            }
            state.setTextColor(
                when {
                    !s.enabled -> context.getColorStateList(R.color.row_secondary)
                    s.lastError.isNotBlank() -> context.getColorStateList(R.color.row_warning)
                    else -> context.getColorStateList(R.color.row_primary)
                }
            )
            val detail = v.findViewById<TextView>(R.id.detail)
            detail.text = buildString {
                append(when {
                    s.isFile -> "本地文件"
                    s.isStream -> "单频道"
                    else -> "订阅地址"
                })
                if (s.lastUpdate > 0) append(" · 更新于 ").append(Ui.hhmm(s.lastUpdate))
                if (s.epgUrl.isNotBlank()) append(" · 含节目单")
                if (s.lastError.isNotBlank()) append(" · ").append(s.lastError)
                if (!s.isFile) append(" · ").append(Uri.parse(s.url).host.orEmpty())
            }
            v.setOnClickListener { showSourceMenu(s) }
            Ui.focusScale(v, 1.016f)
        }
    }
}
