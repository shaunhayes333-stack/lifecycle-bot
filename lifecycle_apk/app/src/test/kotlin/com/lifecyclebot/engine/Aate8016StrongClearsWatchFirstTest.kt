package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate8016StrongClearsWatchFirstTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aProvenStrongReadClearsWatchFirst() {
        val g = src("engine/truth/LiveEdgeGate7877.kt")
        val wf = g.substringAfter("private fun watchFirst7994(").substringBefore("private val planSkips7995")
        assertTrue(wf.contains("Cortex7885.overrulesEdgeRefusal(ts, l, why)"))
        // Strong still clears a soft watch refusal. The earlier watched counter now belongs to a
        // certified compatible negative, which must survive that exemption.
        HistoricalSourceContracts9330.strongWatch(g)
        assertTrue(src("engine/cortex/Cortex7885.kt").contains("refusal.contains(\"CELL_NEGATIVE\") || refusal.contains(\"BAND_NEGATIVE\")"))
        assertTrue(src("engine/cortex/Cortex7885.kt").contains("(provenRefusal && fraction < 1.0)"))
    }

    @Test fun theRefusalReasonSurvivesARestart() {
        val f = src("engine/truth/ForwardReturnLabeler7731.kt")
        assertTrue(f.contains("f(clean9728(o.reason7967))") &&
            f.contains("private fun clean9728(v: String) = v.replace(FIELD_SEP_7735, ' ').replace(ROW_SEP_7735, ' ')"))
        assertTrue(f.contains("if (f.size >= 32) o.reason7967 = f[31]"))
    }
}
