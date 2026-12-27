package io.opentv.live.player

import io.opentv.live.data.Channel
import org.junit.Assert.*
import org.junit.Test

class RouteTest {
    private val ch = Channel("station", "频道", "", "", "", "https://s/0", "test",
        backups = listOf("https://s/1", "https://s/2"))

    @Test fun onlyTwoAutomaticRetriesEvenIfThereAreAlternates() {
        val monitor = PlaybackMonitor()
        val routes = RouteSelection()
        routes.select(ch)
        monitor.begin(0, manual = true)
        val requested = mutableListOf(0)
        repeat(12) { step ->
            if (monitor.retryDelayMs() != null) {
                assertTrue(routes.advance(ch, true))
                requested += routes.index
                monitor.begin(step.toLong(), manual = false)
            }
        }
        assertTrue(monitor.exhausted)
        assertEquals(listOf(0,1,2), requested)
    }

    @Test fun remembersOnlyConfirmedRouteAndChecksCurrentUrl() {
        val routes = RouteSelection()
        routes.select(ch)
        routes.advance(ch, true)
        assertEquals(0, routes.preferredIndex(ch))
        routes.remember(ch)
        assertEquals(1, routes.preferredIndex(ch))
        assertEquals(0, routes.preferredIndex(ch.copy(id="other")))
        assertEquals(2, routes.preferredIndex(ch.copy(backups=ch.backups.reversed())))
        assertEquals(0, routes.preferredIndex(ch.copy(backups=listOf("https://s/new"))))
        routes.select(ch, 0)
        routes.remember(ch)
        assertEquals(0, routes.preferredIndex(ch))
    }

    @Test fun manualAndDisabledSwitchesRespectPreferences() {
        val routes = RouteSelection()
        routes.select(ch, 2)
        assertFalse(routes.advance(ch,false))
        assertEquals(2, routes.index)
        assertTrue(routes.advance(ch,true))
        assertEquals(0, routes.index)
        routes.select(ch, 55)
        assertEquals(0, routes.index)
        assertFalse(routes.advance(ch.copy(backups=emptyList()),true))
    }
    @Test fun httpFailuresOnlyShortCircuitPermanentlyMissingEntryPoints() {
        listOf(400,401,403,404,410).forEach {
            assertTrue(failFastHttp(it, true, true))
            assertTrue(failFastHttp(it, false, false))
            assertFalse(failFastHttp(it, true, false))
        }
        listOf(408,429,500,503).forEach { assertFalse(failFastHttp(it, true, true)) }
    }

    @Test fun transientLossOfAudioFocusDoesNotCountAsStalledPlayback() {
        val monitor = PlaybackMonitor()
        monitor.begin(0, true)
        monitor.waitForFocus(180_000)
        assertFalse(monitor.stalled(181_000, false, 1_000))
        assertTrue(monitor.stalled(195_000, false, 1_000))
    }
}
