package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LabelBasis8180
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9186 — a horizon read of a pulled pool (2 Dec: Warren 1.028e-13 against a 4.73e-6 entry) was refused as a basis error by
 * the 20x guard; a fall is booked now unless it sits on the SOL/USD unit factor.
 */
class Aate9186CollapseIsBookedTest {
    @Test fun aFallIsBookedUnlessItIsTheSolUnitFactor() {
        val sol = 72.0
        assertTrue("Warren's pulled pool", LabelBasis8180.collapseBookable9186(4.7277e-6, 1.028e-13, sol))
        assertTrue("-97 %", LabelBasis8180.collapseBookable9186(4.81e-6, 1.41e-7, sol))
        assertFalse("price in SOL read as USD", LabelBasis8180.collapseBookable9186(1.0, 1.0 / sol, sol))
        assertFalse("within 25 % of that factor", LabelBasis8180.collapseBookable9186(1.0, 1.2 / sol, sol))
        assertFalse("a rise is not this rule's", LabelBasis8180.collapseBookable9186(1.0, 30.0, sol))
        assertFalse("SOL price unknown", LabelBasis8180.collapseBookable9186(1.0, 1e-6, Double.NaN))
        assertTrue("the vanished-mark path books it", LabelBasis8180.bookable8180(4.7277e-6, 1.028e-13, 44_420.0, 0.0, sol))
        assertFalse("a 1000x rise still needs its run proven", LabelBasis8180.bookable8180(0.001, 1.0, 2_000_000.0, 2_000_000_000.0, 150.0))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText().contains("LabelBasis8180.line9186()"))
    }
}
