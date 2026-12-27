package io.opentv.live.appearance

import io.opentv.live.data.SourceWebServer
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class PictureTransferTest {
    private val host = InetAddress.getByName("127.0.0.1")
    private val bytes = "GIF89a-test-upload".toByteArray()
    private val written = AtomicInteger()
    private val cleaned = AtomicInteger()
    private val discarded = CountDownLatch(1)
    private val entered = CountDownLatch(1)
    private val proceed = CountDownLatch(1)
    @Volatile private var pause = false
    private val server = SourceWebServer({ _,_,_ -> error("Cannot add source") },
        { _,_,_ -> error("Cannot add source") },photoPage = SourceWebServer.PhotoPage("POST /picture?t=QR_TOKEN") { input, sizes ->
            val value = input.readBytes()
            require(sizes.all { it == bytes.size } && value.contentEquals(sizes.fold(ByteArray(0)) {acc,_ -> acc + bytes}))
            if (pause) {
                entered.countDown()
                proceed.await(4,TimeUnit.SECONDS)
            }
            object : SourceWebServer.Upload {
                override fun accept() { written.incrementAndGet() }
                override fun close() { cleaned.incrementAndGet(); discarded.countDown() }
            }
        })
    private lateinit var token: String

    @Before fun start() {
        assertTrue(server.start(host))
        token = server.qrUrl.substringAfter('?')
    }
    @After fun stop() { proceed.countDown(); server.stop() }

    private fun request(headers: String, body: ByteArray = ByteArray(0)) = Socket(host,server.port).use {
        it.soTimeout = 4000
        it.getOutputStream().apply { write((headers + "\r\n\r\n").toByteArray());write(body) }
        it.shutdownOutput()
        it.getInputStream().bufferedReader().readText()
    }
    private fun post(path: String = "picture", data: ByteArray = bytes, size: Int = data.size,
                     key: String = token, type: String = "application/octet-stream") =
        request("POST /$path?$key HTTP/1.1\r\nContent-Type: $type\r\nContent-Length: $size",data)
    private fun String.status(code: Int) = assertTrue(lineSequence().first(), startsWith("HTTP/1.1 $code "))

    @Test fun separateCapabilities() {
        request("GET /?$token HTTP/1.1").apply {
            status(200)
            assertTrue(contains("img-src blob:"))
            assertTrue(contains("/picture?$token"))
            assertTrue(contains("Cache-Control: no-store"))
        }
        request("GET /picture?$token HTTP/1.1").status(404)
        post("add").status(404)
        post(key = "t=stale").status(403)
        post(type = "text/plain").status(400)
        assertEquals(0,written.get())
    }

    @Test fun failedSelectionCanBeReplacedOnce() {
        post(data=ByteArray(20)).status(422)
        post().status(200)
        post().status(409)
        assertEquals(1,written.get())
        assertEquals(1,cleaned.get())
    }

    @Test fun rejectExcessiveOrAmbiguousLengthBeforeSaving() {
        request("POST /picture?$token HTTP/1.1\r\nContent-Type: application/octet-stream").status(411)
        post(data=ByteArray(0),size=ArtPolicy.MAX_UPLOAD+1).status(413)
        post(data=ByteArray(0),size=1).status(413)
        request("POST /picture?$token HTTP/1.1\r\nContent-Type: application/octet-stream\r\nContent-Length: 15\r\nContent-Length: 17").status(400)
        request("POST /picture?$token HTTP/1.1\r\nContent-Type: application/octet-stream\r\nTransfer-Encoding: chunked").status(400)
        assertEquals(0,written.get())
    }

    @Test fun closingDialogStopsAStagedImport() {
        pause = true
        val pending = thread { runCatching { post() } }
        assertTrue(entered.await(3,TimeUnit.SECONDS))
        post().status(409)
        server.stop()
        proceed.countDown()
        // stop() unblocks the client first. Wait for the server worker's use/finally too.
        assertTrue(discarded.await(3,TimeUnit.SECONDS))
        pending.join(3000)
        assertFalse(pending.isAlive)
        assertEquals(0,written.get())
        assertEquals(1,cleaned.get())
    }

    @Test fun previousTokenCannotBeReusedOnReopen() {
        val first = token
        stop()
        start()
        assertNotEquals(first, token)
        post(key=first).status(403)
        post().status(200)
        assertEquals(1,written.get())
    }

    @Test fun oneRequestAcceptsSeveralCompleteFiles() {
        val body = bytes + bytes
        val size = bytes.size
        val headers = "POST /picture?$token HTTP/1.1\r\nContent-Type: application/octet-stream\r\n" +
            "Content-Length: ${body.size}\r\nX-Tide-Sizes: "
        request(headers + "$size,$size",body).status(200)
        assertEquals(1,written.get())
        post().status(409)
    }

    @Test fun malformedBatchNeverConsumesTheSlot() {
        val body = bytes + bytes
        val size = bytes.size
        val headers = "POST /picture?$token HTTP/1.1\r\nContent-Type: application/octet-stream\r\n" +
            "Content-Length: ${body.size}\r\nX-Tide-Sizes: "
        for (field in listOf("0,0","12,,12","-1,33","1,10000000000000","$size,1","$size,$size\r\nX-Tide-Sizes: 17")) {
            request(headers + field,body).status(400)
        }
        assertEquals(0,written.get())
        request(headers + "$size,$size",bytes+ByteArray(size)).status(422)
        assertEquals(0,written.get())
        post().status(200)
    }
}
