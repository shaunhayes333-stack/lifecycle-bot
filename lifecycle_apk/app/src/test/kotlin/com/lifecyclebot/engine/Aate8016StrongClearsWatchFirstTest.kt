package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate8016StrongClearsWatchFirstTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aProvenStrongReadClearsWatchFirst() {
        val g = src("engine/truth/LiveEdgeGate7877.kt")
        val wf = g.substringAfter("private fun watchFirst7994(").substringBefore("private val planSkips7995")
        assertFalse(wf.contains("overrulesEdgeRefusal"))   // V5.0.9923 (R609): no pooled Cortex clearance
        // Strong still clears a soft watch refusal. The earlier watched counter now belongs to a
        // certified compatible negative, which must survive that exemption.
        HistoricalSourceContracts9330.strongWatch(g)
    }

    @Test fun theRefusalReasonSurvivesARestart() {
        val f = src("engine/truth/ForwardReturnLabeler7731.kt")
        assertTrue(f.contains("f(clean9728(o.reason7967))") &&
            f.contains("private fun clean9728(v: String) = v.replace(FIELD_SEP_7735, ' ').replace(ROW_SEP_7735, ' ')"))
        assertTrue(f.contains("if (f.size >= 32) o.reason7967 = f[31]"))
    }
}
