package io.opentv.live.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkPrivacyTest {
    @Test fun statusOnlyShowsTheTransport() {
        assertEquals("HTTPS", transportLabel("https://media.test/folder?item=example"))
        assertEquals("HTTP", transportLabel("HTTP://media.test/live"))
        assertEquals("RTSP", transportLabel("rtsp://media.test/path"))
    }

    @Test fun unsupportedValuesAreNeverUsedAsLabels() {
        for (value in listOf("", "media.test", "file:///example", "other://media.test")) {
            assertEquals("媒体", transportLabel(value))
        }
    }

    @Test fun onlyLocalPlaybackCanMatchTheLoopbackTestLabel() {
        assertEquals("HTTP · 本机", transportLabel("http://127.0.0.1:8080/test"))
        assertEquals("HTTP", transportLabel("http://127.0.0.1:65536/test"))
        assertEquals("HTTP", transportLabel("http://127.0.0.1.example.test:8080/test"))
    }
}
