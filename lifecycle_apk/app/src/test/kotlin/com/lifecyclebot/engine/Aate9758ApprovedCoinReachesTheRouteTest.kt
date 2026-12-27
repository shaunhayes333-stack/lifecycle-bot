package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9758 — an approved coin is not lost at the send to a price that did not move, and a zone stop is named on its ticket. */
class Aate9758ApprovedCoinReachesTheRouteTest {
    private val t0 = 1_800_000_000_000L
    private fun band(approved: Double, route: Double, impact: Double) = DecisionWindow9145.refusal9145(t0, t0 + 2_000L, route, approved, impact)

    @Test fun aQuoteUnderItsDecisionIsNotAFallMadeOfImpact() {
        // Hu7o93, 27 Dec 18:26: 0.2 % under its decision, refused as moved for every reported impact of about 1.8 % and up
        for (impact in listOf(0.0, 1.8, 2.5, 3.0, 9.0, Double.NaN)) assertNull("impact $impact", band(2.0174388766602984E-4, 2.0130245997121099E-4, impact))
        assertNull("a small rise under its own impact", band(1.0, 1.005, 3.0))
    }

    @Test fun everyRealMoveTheBandStoppedStillStops() {
        val moved = listOf(
            "DoPhad" to (3.0918522712549317E-6 to 3.319600708116214E-6), "7jz4gi" to (2.4450839851314425E-6 to 2.5678486154277627E-6),
            "EbbzMs" to (5.652E-5 to 5.833100802709987E-5), "8UN2oS" to (1.202E-4 to 1.24004842451918E-4),
            "7Nd49L" to (4.356200949892563E-6 to 4.7437293706177475E-6), "Djaaob" to (4.428406413017533E-6 to 4.646468068692454E-6),
            "HNsxvk" to (2.5036963771787482E-6 to 2.054217559642008E-6), "BR97qv" to (3.3140644006744565E-6 to 1.924733432856354E-6))
        for ((coin, p) in moved) assertEquals(coin, DecisionWindow9145.MOVED_9145, band(p.first, p.second, 0.0))
        assertEquals("a real fall is not hidden by impact", DecisionWindow9145.MOVED_9145, band(1.0, 0.979, 3.0))
        assertEquals("impact still explains at most 3 points of a rise", DecisionWindow9145.MOVED_9145, band(1.0, 1.06, 9.0))
        assertEquals(DecisionWindow9145.LATE_9145, DecisionWindow9145.refusal9145(t0, t0 + 30_001L, 1.0, 1.0, 2.0))
    }

    @Test fun theZoneStopIsNamedOnItsTicket() {
        val src = { p: String -> File("src/main/kotlin/com/lifecyclebot/$p").readText() }
        val buy = src("engine/Executor.kt").substringAfter("val zone9627 =").substringBefore("return liveBuyHeld9627(")
        assertTrue(buy.indexOf("lastLiveBuyStop8252[ts.mint] = zone9627") in 0 until buy.indexOf("return false"))
    }
}
