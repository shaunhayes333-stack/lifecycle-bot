package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9727 (P1-07) — EXPRESS scores the share of buys; the share alone never ends the ride. */
class Aate9727ExpressFlowTest {
    private val src: String by lazy {
        listOf("src/main/kotlin", "app/src/main/kotlin", "lifecycle_apk/app/src/main/kotlin")
            .map { File(it, "com/lifecyclebot/v3/scoring/ShitCoinExpress.kt") }.first { it.exists() }.readText()
    }

    @Test fun theBuyShareIsScoredOnceAndNeverVetoes() {
        assertFalse(src.contains("return noRide(\"WEAK_BUYS"))
        assertTrue("a weak share still earns nothing", src.contains("buyPressurePct >= fluidMinBuyPressure -> 8\n            else -> 0"))
        assertTrue("a flat or falling price still ends the ride", src.contains("return noRide(\"NO_CONTINUATION:"))
    }
}
