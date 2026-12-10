package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CurveTruth9352 as C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9406 — a promoted coin's hour volume is the larger of the trade tape's and its own launch record's crowd trades. */
class Aate9406HeardCoinCarriesItsTradesTest {
    @Test fun theVolume() {
        assertEquals("an unwatched launch: the tape saw nothing, its launch record saw 3.2 SOL", 3.2, C.hourSol9406(0.0, 3.2), 0.0)
        assertEquals("a watched coin: the tape is the reading", 5.0, C.hourSol9406(5.0, 3.2), 0.0)
        assertEquals("nobody traded: still 0, still parked as before", 0.0, C.hourSol9406(0.0, 0.0), 0.0)
        assertEquals(0.0, C.hourSol9406(Double.NaN, Double.NaN), 0.0)
        assertEquals("an unknown mint has no launch record", 0.0, com.lifecyclebot.engine.market.LaunchTape7921.crowdSol9406("NotAMint"), 0.0)
    }

    @Test fun theWiring() {
        val c = File("src/main/kotlin/com/lifecyclebot/engine/truth/CurveTruth9352.kt").readText()
        assertTrue(c.contains("volumeUsd9352(hourSol9406(tape, launch), solUsd)"))
        assertTrue(c.contains("com.lifecyclebot.engine.market.LaunchTape7921.crowdSol9406(m, nowMs)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9406."))
    }
}
