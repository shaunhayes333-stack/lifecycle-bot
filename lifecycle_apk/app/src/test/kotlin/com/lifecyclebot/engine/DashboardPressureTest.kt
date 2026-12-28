package com.lifecyclebot.engine

import java.io.File
import java.util.concurrent.ConcurrentLinkedDeque
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class DashboardPressureTest {
    @Test fun doctorKeepsExactlyTheNewestEventsInOriginalOrder() {
        val events = ConcurrentLinkedDeque<Int>()
        for (n in 0..1024) {
            if (n in listOf(0, 1, 199, 200, 201, 1024))
                assertEquals(events.toList().takeLast(200), doctorTail(events))
            events.add(n % 3)
        }
        val source = File("src/main/kotlin/com/lifecyclebot/engine/RuntimeDoctor.kt").readText()
        assertTrue(source.contains("forensicEvents = PipelineHealthCollector.recentDoctorEvents().map"))
    }

    @Test fun platformLabelsAreStaticWithExplicitTypography() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/layout/activity_main.xml"))
        val labels = doc.getElementsByTagName("android.widget.TextView")
        assertTrue(labels.length >= 199)
        for (i in 0 until labels.length) {
            val attrs = labels.item(i).attributes
            for (name in listOf("android:text", "android:textSize", "android:textColor"))
                assertNotNull(attrs.getNamedItem(name))
            for (name in listOf("android:id", "android:clickable", "android:focusable", "style"))
                assertNull(attrs.getNamedItem(name))
            for (j in 0 until attrs.length) assertTrue(attrs.item(j).nodeName.startsWith("android:"))
        }
    }

    @Test fun otherRoutesKeepTheirOwnFeeEvenWithSimilarSpelling() {
        for (route in listOf("", "JUPITER ", "jupiter", "JUPITER_ULTRA_V2", "PUMPPORTAL"))
            assertEquals(CostTrim8151.routeFeePctPerSide8151(route),
                Costs8369.routeFee8391(route, "pressure-test", "SELL", 1L), 0.0)
    }
}
