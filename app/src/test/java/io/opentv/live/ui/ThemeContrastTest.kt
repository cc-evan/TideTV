package io.opentv.live.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/** 静态配色的文字对比度。透明遮罩下的实景内容另做电视截图检查。 */
class ThemeContrastTest {
    private fun colors(folder: String): Map<String, String> {
        val xml = File("src/main/res/$folder/colors.xml")
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml).getElementsByTagName("color")
        return (0 until nodes.length).associate {
            val node = nodes.item(it)
            node.attributes.getNamedItem("name").nodeValue to node.textContent.trim()
        }
    }

    private fun luma(value: String): Double {
        require(value.length == 7)
        fun component(start: Int): Double {
            val channel = value.substring(start, start+2).toInt(16) / 255.0
            return if (channel <= 0.04045) channel / 12.92 else ((channel + .055) / 1.055).pow(2.4)
        }
        return .2126 * component(1) + .7152 * component(3) + .0722 * component(5)
    }

    private fun checkPair(foreground: String, background: String, minimum: Double = 4.5) {
        for (folder in listOf("values", "values-night")) {
            val values = colors(folder)
            val a = luma(values.getValue(foreground))
            val b = luma(values.getValue(background))
            val ratio = (maxOf(a,b)+.05) / (minOf(a,b)+.05)
            assertTrue("$folder $foreground / $background = $ratio",ratio >= minimum)
        }
    }

    @Test fun selectedButtonsRetainContrast() {
        checkPair("on_accent", "accent")
        checkPair("focus_label", "focus_surface")
        checkPair("focus_muted", "focus_surface")
        checkPair("nav_focused_text", "nav_focused")
        checkPair("on_selected", "selected")
    }

    @Test fun textOnOrdinaryPanels() {
        checkPair("text_primary", "bg")
        checkPair("text_secondary", "panel")
        checkPair("text_secondary", "guide_cell")
        checkPair("text_primary", "guide_active")
        checkPair("text_disabled", "panel")
        checkPair("warning", "panel")
    }

    @Test fun essentialFocusRing() {
        checkPair("ring", "bg", 3.0)
        checkPair("accent", "panel", 3.0)
    }

    @Test fun evenExtremePreviewFramesKeepTheSpotlightReadable() {
        // 白色视频叠在深色主题、黑色视频叠在浅色主题，覆盖两种最不利的取值。
        val alpha = (ChannelGeometry.SCRIM_ALPHA * 255).toInt()
        for (folder in listOf("values", "values-night")) {
            val values = colors(folder)
            val opposite = if (folder == "values-night") 255 else 0
            val blended = values.getValue("bg").drop(1).chunked(2).joinToString("", "#") {
                val c = (it.toInt(16) * alpha + opposite * (255 - alpha)) / 255
                c.toString(16).padStart(2, '0')
            }
            val a = luma(blended)
            val b = luma(values.getValue("hero_muted"))
            assertTrue("$folder $blended", (maxOf(a, b) + .05) / (minOf(a, b) + .05) >= 4.5)
        }
    }
}
