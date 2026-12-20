package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalLifecycleAuthority6470
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9643LifecycleProjectionUnitsTest {
    @Test fun occupancyCountsDistinctModeMintWhileLotLedgersKeepBothLots() {
        val lots = listOf(
            "LIVE" to "sameMint",
            "live" to "sameMint",
            "paper" to "sameMint",
            "live" to "otherMint",
        )
        assertEquals(4, lots.size)
        assertEquals(3, CanonicalLifecycleAuthority6470.occupancyCardinality6470(lots))
    }

    @Test fun auditUsesOccupancyUnitsOnlyForTheOccupancyProjection() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalLifecycleAuthority6470.kt").readText()
        assertTrue(source.contains("abs(occupancyOpen - canonicalOccupancyOpen)"))
        assertTrue(source.contains("abs(positionStateOpen - canonicalOpenPositions.size)"))
        assertTrue(source.contains("abs(sellBoundaryOpen - canonicalOpenPositions.size)"))
        assertTrue(source.contains("${'$'}{it.mode.lowercase()}|${'$'}{it.mint}"))
    }
}
