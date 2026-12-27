// 2026-12-27 TideTV 新增：在本机回环地址测试真实扫码服务的完整请求。
package io.opentv.live.data

import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SourceWebServerTest {
    private val host = InetAddress.getByName("127.0.0.1")
    private val received = ConcurrentLinkedQueue<List<String>>()
    private val server = SourceWebServer(
        onAddUrl = { name, url, epg -> received.add(listOf(name, url, epg)) },
        onAddFile = { name, content, epg ->
            content != "bad" && received.add(listOf(name, content, epg))
        },
        onAddStream = { name, url, epg -> received.add(listOf("direct", name, url, epg)) }
    )
    private lateinit var query: String

    @Before fun start() {
        assertTrue(server.start(host))
        query = server.qrUrl.substringAfter('?')
    }

    @After fun stop() = server.stop()

    private fun request(raw: String): String = Socket(host, server.port).use { client ->
        client.soTimeout = 3_000
        client.getOutputStream().write(raw.toByteArray())
        client.shutdownOutput()
        client.getInputStream().bufferedReader().readText()
    }

    private fun post(body: String, length: Int = body.toByteArray().size): String = request(
        "POST /add?$query HTTP/1.1\r\nContent-Type: application/x-www-form-urlencoded\r\n" +
            "Content-Length: $length\r\n\r\n$body"
    )

    private fun String.hasCode(code: Int) {
        assertTrue(lineSequence().first(), startsWith("HTTP/1.1 $code "))
    }

    @Test fun pagesNeedCurrentTokenAndUseItForSubmission() {
        request("GET / HTTP/1.1\r\n\r\n").hasCode(403)
        val page = request("GET /?$query HTTP/1.1\r\n\r\n")
        page.hasCode(200)
        assertTrue(page.contains("/add?$query"))
        val previous = query
        stop()
        start()
        assertNotEquals(previous, query)
        request("POST /add?$previous HTTP/1.1\r\n\r\n").hasCode(403)
        assertTrue(received.isEmpty())
    }

    @Test fun successfulRequestCannotBeReplayed() {
        val body = "name=Home+TV&url=https%3A%2F%2Ftv.test%2Flist%3Fa%3D1%26b%3D%2B"
        val response = post(body)
        response.hasCode(200)
        assertTrue(response.contains("自动刷新"))
        assertFalse(response.contains("再添加一个"))
        post(body).hasCode(409)
        assertEquals(listOf(listOf("Home TV", "https://tv.test/list?a=1&b=+", "")), received.toList())
    }

    @Test fun fileUploadCanRetryAndPreservesItsGuide() {
        post("content=bad").hasCode(422)
        val file = "家庭台,http://tv.test/play\r\n"
        val guide = "https://tv.test/epg.xml.gz"
        post("content=" + URLEncoder.encode(file, "UTF-8") + "&epg=" + guide).hasCode(200)
        assertEquals(listOf("", file, guide), received.single())
    }

    @Test fun refusesNonWebSourcesAndGuides() {
        listOf("file:///test", "content://test", "https://", "http://a:99999/list").forEach {
            post("url=$it").hasCode(400)
            post("url=http://tv.test&epg=$it").hasCode(400)
            post("content=test&epg=$it").hasCode(400)
        }
        assertTrue(received.isEmpty())
    }

    @Test fun rejectsMalformedOrOversizedFormsWithoutSideEffects() {
        post("url=http://tv.test", 200).hasCode(400)
        post("", 30 * 1024 * 1024).hasCode(413)
        post("url=http://tv.test&url=http://tv.test").hasCode(400)
        post("url=http://tv.test&name=%zz").hasCode(400)
        post("url=http://tv.test&name=" + "a".repeat(257)).hasCode(413)
        request("GET /?$query HTTP/1.1\r\nX-Fill: " + "a".repeat(16384) + "\r\n\r\n").hasCode(431)
        assertTrue(received.isEmpty())
    }

    @Test fun stoppingWhileReadingInterruptsTheUploadAndPreventsLateCallbacks() {
        // 两个客户端都只上传部分正文。无论哪边先取得名额，另一边都必须收到 409。
        // 用第一个完成的响应同步，避免探测请求先占用名额导致测试误报。
        val workers = Executors.newFixedThreadPool(2)
        val replies = ExecutorCompletionService<String>(workers)
        try {
            Socket(host, server.port).use { first ->
                Socket(host, server.port).use { second ->
                    val partial = "POST /add?$query HTTP/1.1\r\n" +
                        "Content-Type: application/x-www-form-urlencoded\r\n" +
                        "Content-Length: 1000\r\n\r\nurl=http://tv.test"
                    for (client in listOf(first, second)) {
                        client.soTimeout = 7_000
                        client.getOutputStream().write(partial.toByteArray())
                        replies.submit {
                            try {
                                client.getInputStream().bufferedReader().readText()
                            } catch (_: SocketException) {
                                // 关闭未完成的上传时，系统可能返回 EOF 或重置连接。
                                ""
                            }
                        }
                    }
                    val conflict = checkNotNull(replies.poll(3, TimeUnit.SECONDS))
                    assertTrue(conflict.get().startsWith("HTTP/1.1 409 "))
                    stop()
                    start()
                    val interrupted = checkNotNull(replies.poll(3, TimeUnit.SECONDS))
                    assertEquals("", interrupted.get())
                    assertTrue(received.isEmpty())
                    post("url=https://tv.test/new").hasCode(200)
                    assertEquals("https://tv.test/new", received.single()[1])
                }
            }
        } finally {
            workers.shutdownNow()
        }
    }

    @Test fun closingDialogDuringSubmissionStillDeliversTheResult() {
        lateinit var closing: SourceWebServer
        closing = SourceWebServer({ _, _, _ -> closing.stop() }, { _, _, _ -> false })
        try {
            assertTrue(closing.start(host))
            val body = "url=http://tv.test"
            val token = closing.qrUrl.substringAfter('?')
            Socket(host, closing.port).use { client ->
                client.soTimeout = 3_000
                val raw = "POST /add?$token HTTP/1.1\r\nContent-Type: application/x-www-form-urlencoded\r\n" +
                    "Content-Length: ${body.length}\r\n\r\n$body"
                client.getOutputStream().write(raw.toByteArray())
                client.getInputStream().bufferedReader().readText().hasCode(200)
                assertEquals(0, closing.port)
            }
        } finally {
            closing.stop()
        }
    }

    @Test fun directModeIsOptInAndCannotBeCombinedWithFile() {
        post("single=yes&content=test&url=http://example.org/hls").hasCode(400)
        post("single=yes&url=file:///notallowed").hasCode(400)
        post("url=rtsp://camera.test/live").hasCode(400)
        post("single=yes&name=Cam&url=rtsp://camera.test/live").hasCode(200)
        assertEquals(listOf("direct","Cam","rtsp://camera.test/live",""),received.single())
    }

    @Test fun invalidUploadsCanBeCorrectedWithoutAnotherQrCode() {
        post("content=" + URLEncoder.encode("<html>no channels</html>", "UTF-8")).hasCode(422)
        post("content=" + URLEncoder.encode("#EXTM3U\n#EXT-X-TARGETDURATION:2\nfile.ts","UTF-8")).hasCode(422)
        assertTrue(received.isEmpty())
        val valid = "旅行,#genre#\n海边,http://example.org/a#https://example.org/b"
        post("content=" + URLEncoder.encode(valid,"UTF-8")).hasCode(200)
        assertEquals(listOf("",valid,""), received.single())
    }
}
