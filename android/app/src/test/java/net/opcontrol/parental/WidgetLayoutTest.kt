// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class WidgetLayoutTest {
    // RemoteViews only inflates these classes; anything else (even a plain View)
    // makes the launcher show "Can't load widget".
    private val allowed = setOf(
        "LinearLayout", "FrameLayout", "RelativeLayout", "GridLayout",
        "TextView", "ImageView", "Button", "ImageButton", "ProgressBar",
        "Chronometer", "TextClock", "AnalogClock", "ViewFlipper", "ListView", "GridView", "StackView"
    )

    @Test
    fun widgetLayoutsUseOnlyRemoteViewsClasses() {
        val dir = listOf(File("src/main/res/layout"), File("app/src/main/res/layout")).first { it.isDirectory }
        val files = dir.listFiles { f -> f.name.startsWith("widget_") && f.extension == "xml" }!!
        assertTrue(files.isNotEmpty())
        val bad = files.flatMap { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("*")
            (0 until nodes.length).map { nodes.item(it).nodeName }.filter { it !in allowed }.map { "${file.name}: $it" }
        }
        assertEquals(emptyList<String>(), bad)
    }
}
