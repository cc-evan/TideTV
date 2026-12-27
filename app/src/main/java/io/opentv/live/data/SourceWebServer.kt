// 2026-12-27 TideTV 修改：一次性扫码会话、请求与上传限额、手机端导入节目单。
package io.opentv.live.data

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.FilterInputStream
import io.opentv.live.appearance.ArtPolicy
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * 极简局域网收单服务。
 *
 * 电视上展示二维码，手机扫码后打开本服务提供的网页，在手机上粘贴订阅地址提交，
 * 电视端即时收到并保存，省去在遥控器上敲一长串 URL。
 */
class SourceWebServer(
    private val onAddUrl: (name: String, url: String, epg: String) -> Unit,
    private val onAddFile: (name: String, content: String, epg: String) -> Boolean,
    private val onAddStream: ((name: String, url: String, epg: String) -> Unit)? = null,
    private val photoPage: PhotoPage? = null
) {
    interface Upload : java.io.Closeable {
        fun accept()
    }
    class PhotoPage(val html: String, val stage: (InputStream, List<Int>) -> Upload)

    private class Session(bindAddress: InetAddress?) {
        val server = ServerSocket(0, 4, bindAddress)
        val token = UUID.randomUUID().toString().replace("-", "")
        val clients = mutableSetOf<Socket>()
        val submitting = AtomicBoolean(false)
        var accepted: Socket? = null
    }

    @Volatile private var active: Session? = null
    val port: Int get() = active?.server?.localPort ?: 0

    /** 二维码优先使用排序后的第一个地址，其余候选地址展示给用户手动尝试。 */
    val addresses: List<String>
        get() = lanIps().ifEmpty { listOf("127.0.0.1") }.map { "http://$it:$port" }

    val address: String get() = addresses.first()
    val qrUrl: String get() = accessUrls.first()
    val accessUrls: List<String>
        get() = addresses.map { "$it/?t=${active?.token.orEmpty()}" }

    @Synchronized
    fun start(bindAddress: InetAddress? = null): Boolean {
        if (active != null) return true
        val session = try {
            Session(bindAddress)
        } catch (_: IOException) {
            return false
        }
        active = session
        thread(isDaemon = true, name = "TideTV-QR") {
            while (active === session) {
                val client = try {
                    session.server.accept()
                } catch (_: IOException) {
                    break
                }
                val allow = synchronized(this) {
                    active === session && session.clients.size < 3 && session.clients.add(client)
                }
                if (!allow) {
                    runCatching { client.close() }
                    continue
                }
                thread(isDaemon = true, name = "TideTV-QR-client") {
                    try {
                        client.use { handle(session, it) }
                    } catch (_: IOException) {
                        // 手机断开、超时或电视关闭扫码页。
                    } finally {
                        synchronized(this) { session.clients.remove(client) }
                    }
                }
            }
        }
        return true
    }

    @Synchronized
    fun stop() {
        val session = active ?: return
        active = null
        runCatching { session.server.close() }
        // 电视收到后会立即关闭弹窗，已经提交的这个请求仍须写完成功页面。
        for (socket in session.clients) {
            if (socket !== session.accepted) runCatching { socket.close() }
        }
    }

    private class Rejected(val status: String, val detail: String) : Exception()

    private fun handle(session: Session, socket: Socket) {
        socket.soTimeout = 8_000
        val input = BufferedInputStream(socket.getInputStream())
        val deadline = System.nanoTime() + if (photoPage != null) 75_000_000_000L else 30_000_000_000L
        try {
            val lines = readHead(input, deadline)
            val request = lines.first().split(' ', limit = 3)
            require(request.size == 3)
            val target = request[1]
            if (target.substringAfter('?', "") != "t=${session.token}") {
                throw Rejected("403 Forbidden", "请在电视上重新打开「扫码添加」，使用新的二维码。")
            }
            val path = target.substringBefore('?')
            when {
                request[0] == "GET" && (path == "/" || path == "/index.html") ->
                    respond(socket, (photoPage?.html ?: PAGE).replace("QR_TOKEN", session.token))
                photoPage != null && request[0] == "POST" && path == "/picture" -> {
                    transfer(photoPage, session, socket, input, lines, deadline)
                    respond(socket, resultPage(true, "已存入电视相册。请在电视上确认应用。"))
                }
                photoPage == null && request[0] == "POST" && path == "/add" -> {
                    // 同时只读一份大表单。失败释放名额，成功后本次二维码失效。
                    if (!session.submitting.compareAndSet(false, true)) {
                        throw Rejected("409 Conflict", "此二维码已提交。需要添加其他播放源时，请重新扫码。")
                    }
                    try {
                        val form = readForm(input, lines, deadline)
                        submit(session, socket, form)
                    } finally {
                        if (session.accepted == null) session.submitting.set(false)
                    }
                    respond(socket, resultPage(true, "电视将自动刷新频道，现在可以关闭此页面。"))
                }
                else -> throw Rejected("404 Not Found", "找不到此页面，请重新扫码。")
            }
        } catch (e: Rejected) {
            respond(socket, resultPage(false, e.detail), e.status)
        } catch (_: IllegalArgumentException) {
            respond(socket, resultPage(false, "提交的数据不完整或格式有误。"), "400 Bad Request")
        }
    }

    /** A picture session can only stage a picture. It cannot read photos or edit sources. */
    private fun transfer(page: PhotoPage, session: Session, socket: Socket, input: InputStream,
                         lines: List<String>, deadline: Long) {
        if (!session.submitting.compareAndSet(false, true))
            throw Rejected("409 Conflict", "这次上传已提交。请重新扫码。")
        try {
            val headers = lines.drop(1).groupBy { it.substringBefore(':').trim().lowercase() }
            require("transfer-encoding" !in headers)
            fun value(key: String) = headers[key]?.singleOrNull()?.substringAfter(':', "")?.trim()
            require(value("content-type").equals("application/octet-stream", true))
            if ("content-length" !in headers) throw Rejected("411 Length Required", "文件大小未知。")
            require(headers["content-length"]?.size == 1)
            val size = requireNotNull(value("content-length")?.toIntOrNull())
            if (size !in 12..ArtPolicy.MAX_UPLOAD) throw Rejected("413 Payload Too Large", "每次发送不能超过 24 MB。")
            require("x-tide-sizes" !in headers || headers["x-tide-sizes"]?.size == 1)
            val sizes = ArtPolicy.uploadSizes(value("x-tide-sizes"), size)
            val bounded = object : FilterInputStream(input) {
                private var remaining = size
                private fun checkTime() {
                    if (active !== session || System.nanoTime() > deadline) throw IOException("Transfer stopped")
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    checkTime()
                    if (remaining == 0) return -1
                    val n = super.read(b, off, minOf(remaining, len))
                    if (n < 0) throw EOFException()
                    remaining -= n
                    return n
                }
                override fun read(): Int {
                    checkTime()
                    if (remaining == 0) return -1
                    val b = super.read()
                    if (b < 0) throw EOFException()
                    remaining--
                    return b
                }
                fun complete() = remaining == 0
            }
            try {
                page.stage(bounded, sizes).use { staged ->
                    require(bounded.complete())
                    synchronized(this) {
                        if (active !== session) throw IOException("Session closed")
                        session.accepted = socket
                        try { staged.accept() } catch (ex: Exception) {
                            session.accepted = null
                            throw ex
                        }
                    }
                }
            } catch (e: IllegalArgumentException) {
                val reason = e.message?.takeIf { it.length < 120 && it.any { c -> c in '一'..'龥' } &&
                    '<' !in it && '>' !in it && '&' !in it } ?: "文件损坏或格式不支持，请重新选择。"
                throw Rejected("422 Unprocessable Entity", reason)
            } catch (_: Exception) {
                throw Rejected("422 Unprocessable Entity", "电视未能读取所选文件，请检查文件和存储空间。")
            } catch (_: OutOfMemoryError) {
                throw Rejected("413 Payload Too Large", "设备内存不足，请尝试较小的文件。")
            }
        } finally {
            if (session.accepted == null) session.submitting.set(false)
        }
    }

    private fun submit(session: Session, socket: Socket, form: Map<String, String>) {
        val name = form["name"].orEmpty().trim()
        val epg = form["epg"].orEmpty().trim()
        val url = form["url"].orEmpty().trim()
        val content = form["content"].orEmpty()
        require(name.length <= 64 && name.none { it.isISOControl() })
        if (epg.isNotEmpty() && !isHttpUrl(epg)) {
            throw Rejected("400 Bad Request", "节目单地址应为完整的 HTTP 或 HTTPS 链接。")
        }
        val file = content.isNotBlank()
        val direct = form["single"] == "yes"
        if (direct && (file || onAddStream == null || !SourceBatch.isMediaUrl(url))) {
            throw Rejected("400 Bad Request", "单频道需要完整的 HTTP、HTTPS 或 RTSP 视频地址。")
        }
        if ((file && url.isNotEmpty()) || (!file && !direct && !isHttpUrl(url))) {
            throw Rejected("400 Bad Request", "请选择一种方式，填写订阅地址、上传文件或粘贴频道文本。")
        }
        if (file && !M3uParser.hasPlayableLink(content)) {
            throw Rejected("422 Unprocessable Entity", "没有找到可播放地址。请粘贴完整的 HTTP、HTTPS 或 RTSP 单播地址。")
        }

        // 与 stop 互斥，只在最后提交时检查会话，旧连接不能写入新扫码会话。
        synchronized(this) {
            if (active !== session) throw IOException("Session closed")
            session.accepted = socket
            val added = try {
                if (file) onAddFile(name, content, epg)
                else {
                    if (direct) onAddStream!!.invoke(name, url, epg) else onAddUrl(name, url, epg)
                    true
                }
            } catch (_: Exception) {
                false
            }
            if (!added) {
                session.accepted = null
                throw Rejected("422 Unprocessable Entity", "电视未能保存播放源，请检查文件后重试。")
            }
        }
    }

    private fun readHead(input: InputStream, deadline: Long): List<String> {
        val lines = ArrayList<String>()
        val line = StringBuilder()
        repeat(16 * 1024) {
            val b = input.read()
            if (b == -1) throw EOFException()
            if (System.nanoTime() > deadline) throw IOException("Timeout")
            if (b == '\n'.code) {
                val value = line.toString().removeSuffix("\r")
                if (value.isEmpty()) {
                    require(lines.isNotEmpty())
                    return lines
                }
                require(lines.size < 100)
                lines.add(value)
                line.setLength(0)
            } else {
                line.append(b.toChar())
            }
        }
        throw Rejected("431 Request Header Fields Too Large", "请求头过大。")
    }

    private fun readForm(input: InputStream, head: List<String>, deadline: Long): Map<String, String> {
        var length: Int? = null
        var isForm = false
        for (line in head.drop(1)) {
            val value = line.substringAfter(':', "").trim()
            when (line.substringBefore(':').trim().lowercase()) {
                "content-length" -> {
                    require(length == null)
                    length = value.toInt()
                }
                "content-type" -> isForm = value.substringBefore(';').trim()
                    .equals("application/x-www-form-urlencoded", ignoreCase = true)
                "transfer-encoding" -> throw IllegalArgumentException()
            }
        }
        val size = length ?: throw Rejected("411 Length Required", "缺少请求长度。")
        require(size > 0 && isForm)
        if (size > MAX_FILE * 3 + 64 * 1024) throw tooLarge()
        val data = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val count = input.read(data, offset, size - offset)
            require(count > 0)
            if (System.nanoTime() > deadline) throw IOException("Timeout")
            offset += count
        }

        // 直接在原缓冲区解码表单，避免把整份百分号编码上传内容复制成多份大字符串。
        val fields = mutableMapOf<String, String>()
        var pos = 0
        while (pos < size) {
            val keyStart = pos
            while (pos < size && data[pos] != '='.code.toByte()) pos++
            require(pos < size && pos - keyStart in 1..7)
            val key = String(data, keyStart, pos - keyStart, Charsets.US_ASCII)
            require(key !in fields)
            val limit = when (key) {
                "single" -> 3
                "name" -> 256
                "url", "epg" -> 8192
                "content" -> MAX_FILE
                else -> throw IllegalArgumentException()
            }
            val start = ++pos
            var end = start
            while (pos < size && data[pos] != '&'.code.toByte()) {
                if (end - start >= limit) throw tooLarge()
                data[end++] = when (val b = data[pos++]) {
                    '+'.code.toByte() -> ' '.code.toByte()
                    '%'.code.toByte() -> {
                        require(pos + 1 < size)
                        val hi = Character.digit(data[pos++].toInt(), 16)
                        val lo = Character.digit(data[pos++].toInt(), 16)
                        require(hi >= 0 && lo >= 0)
                        (hi * 16 + lo).toByte()
                    }
                    else -> b
                }
            }
            fields[key] = String(data, start, end - start, Charsets.UTF_8)
            pos++
        }
        return fields
    }

    private fun tooLarge() = Rejected("413 Payload Too Large", "文件请限制在 8 MB 内，地址请限制在 8192 字节内。")

    private fun respond(socket: Socket, html: String, status: String = "200 OK") {
        val body = html.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            val preview = if (photoPage != null) "img-src blob:; media-src blob:; " else ""
            append("Content-Security-Policy: default-src 'none'; ${preview}style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; form-action 'self'; frame-ancestors 'none'\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }

    /** 收集所有可用 IPv4，二维码使用常见家庭网段，其余网卡地址作为备用 */
    private fun lanIps(): List<String> {
        return try {
            val candidates = ArrayList<String>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        candidates.add(addr.hostAddress ?: continue)
                    }
                }
            }
            candidates.distinct().sortedWith(
                compareBy<String> { ip ->
                    when {
                        ip.startsWith("192.168.") -> 0
                        ip.startsWith("10.") -> 1
                        ip.startsWith("172.") -> 2
                        else -> 3
                    }
                }.thenBy { it }
            )
        } catch (e: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val MAX_FILE = 8 * 1024 * 1024

        fun isHttpUrl(value: String): Boolean = runCatching {
            val uri = URI(value)
            uri.scheme?.lowercase() in listOf("http", "https") &&
                !uri.host.isNullOrBlank() && uri.port in -1..65535 && uri.port != 0
        }.getOrDefault(false)

        private val HEADER = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>潮汐 TV · 添加播放源</title>
<style>
:root{color-scheme:light dark;--bg:#f2f2f7;--fg:#141416;--sub:#606069;--card:#fff;--field:#f5f5f7;--rule:#d6d6dd;--mode:#eaeaf0;--select:#fff;--action:#151518;--label:#fff;--blue:#0064cf;--error:#c02a25}
@media(prefers-color-scheme:dark){:root{--bg:#08080a;--fg:#f6f6f7;--sub:#b7b7bf;--card:#1c1c20;--field:#27272d;--rule:#42424c;--mode:#303036;--select:#58585e;--action:#f8f8fb;--label:#111114;--blue:#69aeff;--error:#ff9288}}
*{box-sizing:border-box}
[hidden]{display:none!important}
body{margin:0;padding:22px 18px;color:var(--fg);background:var(--bg);font:16px/1.5 -apple-system,"PingFang SC","Microsoft YaHei",sans-serif}
main{max-width:480px;margin:auto}
header{display:flex;align-items:center;gap:9px;font-size:17px;font-weight:700}
.logo{width:32px;height:32px;display:block;flex-shrink:0}
h1{margin:28px 0 6px;font-size:30px;line-height:1.25;letter-spacing:-.5px}
p{margin:0 0 22px;color:var(--sub);font-size:14px}
form,#success{padding:21px;background:var(--card);border-radius:24px;box-shadow:0 6px 32px #00000009}
label{display:block;margin:16px 0 7px;font-weight:600;font-size:15px}
small{font-size:12px;font-weight:400;color:var(--sub)}
input,textarea{width:100%;min-width:0;padding:12px;font:inherit;border-radius:12px;border:1px solid var(--rule);background:var(--field);color:inherit}
input:focus,textarea:focus,button:focus-visible{outline:2px solid var(--blue);outline-offset:2px}
.modes{display:flex;gap:3px;background:var(--mode);padding:4px;border-radius:17px;margin-bottom:20px}
.modes button{flex:1;background:none;color:var(--sub);white-space:nowrap;font-size:14px;margin:0;padding:9px 3px;border-radius:13px}
.modes button[aria-pressed=true]{background:var(--select);color:var(--fg);box-shadow:0 2px 6px #00000013}
.optional{font-size:14px;color:var(--sub);margin:20px 0 0}
#single{width:18px;height:18px;margin:0 9px 0 0;accent-color:var(--blue)}
.check{display:flex;align-items:center;margin-top:10px;color:var(--sub)}
#status{font-size:14px;color:var(--error);margin:10px 0 0;overflow-wrap:anywhere}
#status:empty,#picked:empty{display:none}
textarea{min-height:130px;font-size:16px;line-height:1.5;resize:vertical}
#success{padding:32px 24px;margin-top:30px}
.tick{display:inline-block;background:var(--action);color:var(--label);border-radius:28px;padding:7px 17px;font-weight:bold}
#file{padding:20px 12px;border:1px dashed var(--rule);font-size:13px}
input::file-selector-button{background:var(--action);color:var(--label);border:0;padding:9px 12px;border-radius:18px;margin-right:9px}
button{width:100%;margin-top:20px;padding:15px;font-size:16px;font-weight:600;border:0;border-radius:50px;background:var(--action);color:var(--label)}
button:active{opacity:.78}button:disabled{opacity:.6}
.hint{margin:16px 4px;font-size:13px}
#picked{margin-top:7px;font-size:13px;color:var(--sub);overflow-wrap:anywhere}
@media(max-width:360px){body{padding:15px 12px}form{padding:15px}.modes button{font-size:13px}.check{font-size:13px}}
</style>
</head>
<body>
<main>
<header><svg class="logo" aria-hidden="true" viewBox="0 0 32 32" fill="currentColor">
<path fill-rule="evenodd" d="M1 20C7 20 11 7 20 7C24 7 28 9 31 13C22 11 20 25 10 25C6 25 3 23 1 20ZM13 10L22 16L13 22Z"/></svg>潮汐 TV</header>
""".trimIndent()

        private val PAGE = HEADER + """
<section id="pane">
<h1>添加播放源</h1>
<p>手机发送，电视自动更新。请保持电视扫码窗口开启。</p>
<form id="f" method="post" action="/add?t=QR_TOKEN">
<div class="modes" role="group" aria-label="添加方式">
<button type="button" id="linkMode" aria-pressed="true">订阅地址</button>
<button type="button" id="fileMode" aria-pressed="false">上传文件</button>
<button type="button" id="textMode" aria-pressed="false">粘贴文本</button>
</div>
<div id="linkPanel">
<label for="url" id="linkLabel">播放列表地址</label>
<input type="url" name="url" id="url" placeholder="https://example.com/live.m3u" autocomplete="off" autocapitalize="none" spellcheck="false" maxlength="8192">
<label class="check"><input type="checkbox" name="single" value="yes" id="single">这是单个频道的视频地址</label>
</div>
<div id="filePanel" hidden>
<label for="file">选择播放列表 <small>　M3U、M3U8、TXT · 最大 8 MB</small></label>
<input type="file" id="file" accept=".m3u,.m3u8,.txt,text/plain,application/vnd.apple.mpegurl">
</div>
<div id="textPanel" hidden>
<label for="plain">频道文本 <small>　每行一个，也可以粘贴 M3U</small></label>
<textarea id="plain" placeholder="频道名,https://example.com/live.m3u8" autocapitalize="none" spellcheck="false"></textarea>
</div>
<div id="picked" role="status"></div>
<input type="hidden" name="content" id="content">
<label for="name">名称 <small>　选填</small></label>
<input id="name" name="name" maxlength="64" placeholder="例如 家庭电视" autocomplete="off">
<details class="optional"><summary>添加节目单地址（选填）</summary>
<label for="epg">XMLTV 地址</label>
<input type="url" id="epg" name="epg" placeholder="https://example.com/epg.xml.gz" autocomplete="off" autocapitalize="none" spellcheck="false">
</details>
<div id="status" role="alert"></div>
<button type="submit" id="send">发送到电视</button>
</form>
<p class="hint">请在可信局域网内操作。一次提交成功后，二维码立即失效。如需再次添加，请重新扫码。</p>
</section>
<section id="success" hidden><span class="tick">✓ 已发送到电视</span>
<h1>请看电视上的频道列表</h1>
<p>电视会自动刷新。若看不到频道，请在「管理播放源」查看更新结果。</p></section>
<script>
function el(id){return document.getElementById(id)}
var file=el('file'),nameEl=el('name'),url=el('url'),content=el('content'),picked=el('picked'),send=el('send')
var mode='link',fileText='',busy=false,reading=false
function error(text){el('status').textContent=text}
function displayCount(text){
  var matches=text.match(/(?:^|[,，#])\s*(?:https?|rtsp):\/\//gim)
  picked.textContent=matches?'已识别 '+matches.length+' 个地址，频道数以电视为准。':''
}
function select(next){
  if(busy)return
  mode=next;error('')
  ;['link','file','text'].forEach(function(x){
    el(x+'Panel').hidden=x!==mode
    el(x+'Mode').setAttribute('aria-pressed',String(x===mode))
  })
  url.disabled=el('single').disabled=mode!=='link'
  send.disabled=mode==='file'&&reading
  displayCount(mode==='file'?fileText:mode==='text'?el('plain').value:'')
}
;['link','file','text'].forEach(function(x){el(x+'Mode').onclick=function(){select(x)}})
el('single').onchange=function(){
  el('linkLabel').textContent=this.checked?'单频道地址':'播放列表地址'
  url.placeholder=this.checked?'https://example.com/video.m3u8':'https://example.com/live.m3u'
}
el('plain').oninput=function(){displayCount(this.value);error('')}
file.onchange=function(){
  var f=file.files[0]
  fileText='';reading=false;send.disabled=false;error('');picked.textContent=''
  if(!f)return
  if(!f.size||f.size>8388608){error('请选择不超过 8 MB 的非空文件');return}
  reading=true;send.disabled=true;picked.textContent='读取中…'
  var reader=new FileReader()
  reader.onload=function(){
    if(file.files[0]!==f)return
    try{
      var buf=new Uint8Array(reader.result),text=new TextDecoder('utf-8').decode(buf)
      if(text.indexOf('\uFFFD')>=0)text=new TextDecoder('gb18030').decode(buf)
      if(!text.trim())throw Error()
      fileText=text
      if(!nameEl.value)nameEl.value=f.name.replace(/\.(m3u8?|txt)$/i,'').slice(0,64)
      if(mode==='file')displayCount(text)
    }catch(e){error('无法读取，请选择 UTF-8 或 GBK 文本文件')}
    reading=false;send.disabled=false
  }
  reader.onerror=function(){if(file.files[0]===f){reading=false;send.disabled=false;error('读取失败，请重新选择文件')}}
  reader.readAsArrayBuffer(f)
}
el('f').onsubmit=function(e){
  e.preventDefault();error('')
  if(busy||send.disabled)return
  var text=mode==='file'?fileText:mode==='text'?el('plain').value.trim():''
  if(mode==='link'?!url.value.trim():!text.trim()){error('请先填写地址、选择文件或粘贴文本。');return}
  if(new Blob([text]).size>8388608){error('转成 UTF-8 后超过 8 MB，请缩小文件。');return}
  content.value=text
  if(!window.fetch||!window.URLSearchParams){this.submit();return}
  var form=new URLSearchParams()
  form.append('name',nameEl.value);form.append('epg',el('epg').value.trim())
  if(mode==='link'){form.append('url',url.value.trim());if(el('single').checked)form.append('single','yes')}
  else form.append('content',text)
  busy=true;send.disabled=true;send.textContent='正在发送…'
  fetch(this.action,{method:'POST',body:form.toString(),headers:{'Content-Type':'application/x-www-form-urlencoded;charset=UTF-8'}})
  .then(function(r){
    if(r.ok){el('pane').hidden=true;el('success').hidden=false;return}
    return r.text().then(function(html){
      var p=new DOMParser().parseFromString(html,'text/html').querySelector('p')
      error(p?p.textContent:'发送失败，请核对信息后再试。')
    })
  }).catch(function(){error('未能确认结果，请查看电视。如未收到，请重新扫码。')})
  .then(function(){busy=false;send.disabled=false;send.textContent='发送到电视'})
}
</script>
</main></body></html>
""".trimIndent()

        private fun resultPage(ok: Boolean, message: String): String {
            val title = if (ok) "已发送到电视" else "未能添加"
            return HEADER + "<h1>$title</h1><p>$message</p></main></body></html>"
        }
    }
}
