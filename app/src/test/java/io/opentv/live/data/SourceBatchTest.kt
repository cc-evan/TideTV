package io.opentv.live.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Test

class SourceBatchTest {
    private val sources = (1..5).map {
        Source("s$it", "台$it", "https://example.org/$it", enabled = it != 1)
    }

    @Test fun refreshOneDoesNotTouchOthers() = runBlocking {
        val visited = ArrayList<String>()
        val output = SourceBatch.load(sources, "s4", 2) { visited.add(it.id); it.id }
        assertEquals(listOf("s4"), visited)
        assertEquals(listOf(null,null,null,"s4",null), output)
    }

    @Test fun lowMemoryUsesOneWorkerAndNormalDevicesLimitTwo() = runBlocking {
        for (bound in 1..2) {
            var pending = 0
            var peak = 0
            val output = SourceBatch.load(sources, null, bound) {
                pending++
                peak = maxOf(peak, pending)
                delay(if (it.id == "s2") 9L else 1L)
                pending--
                it.id
            }
            assertEquals(bound, peak)
            assertEquals(listOf(null,"s2","s3","s4","s5"), output)
        }
    }

    @Test fun cancelledJobsLeaveNoWorkers() = runBlocking {
        var pending = 0
        val result = withTimeoutOrNull(25L) {
            SourceBatch.load(sources, null, 2) {
                try { pending++; delay(400L); it.id } finally { pending-- }
            }
        }
        assertNull(result)
        assertEquals(0, pending)
    }

    @Test fun directChannelUsesStableIdAfterEditingAndRejectsOtherSchemes() {
        val source = sources[1]
        val first = SourceBatch.direct(source).channels.single()
        val updated = SourceBatch.direct(source.copy(url="rtsp://192.0.2.1/camera", name="新名称")).channels.single()
        assertEquals(first.id, updated.id)
        assertEquals("单频道", updated.group)
        assertTrue(SourceBatch.isMediaUrl("https://example.org/a?name=a%20b"))
        listOf("file:///a", "rtsp://", "content://bad", "http://h:0/", "https://h:99999/", "udp://h").forEach {
            assertFalse(SourceBatch.isMediaUrl(it))
        }
    }

    @Test fun followsFirstEnabledGuideIgnoringDisabledSources() {
        val withGuide = sources.map { it.copy(epgUrl = it.url + ".xml") }
        assertEquals(withGuide[1].epgUrl, SourceBatch.guide(withGuide))
        assertEquals("", SourceBatch.guide(withGuide.map { it.copy(enabled=false) }))
    }
}
