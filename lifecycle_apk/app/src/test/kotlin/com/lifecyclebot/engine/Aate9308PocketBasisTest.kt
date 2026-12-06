package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LanePocketBasis9308
import org.junit.Assert.*
import org.junit.Test

class Aate9308PocketBasisTest {
    @Test fun aMissingManagedExitCannotBorrowAFavorableEndpoint() {
        assertNull(LanePocketBasis9308.outcome("MOONSHOT", 3_600_000L, 3_600_000L, 1100.0, null))
        assertNull(LanePocketBasis9308.outcome("QUALITY", 3_600_000L, 3_600_000L, 50.0, Double.NaN))
        assertNull(LanePocketBasis9308.outcome("EXPRESS", 3_600_000L, 1_200_000L, 50.0, Double.POSITIVE_INFINITY))
    }

    @Test fun witnessedManagedResultKeepsItsOwnSignAndMagnitude() {
        assertEquals(-18.0, LanePocketBasis9308.outcome("MOONSHOT", 3_600_000L, 3_600_000L, 1100.0, -18.0)!!, 0.0)
        assertEquals(600.0, LanePocketBasis9308.outcome("MOONSHOT", 3_600_000L, 3_600_000L, -10.0, 600.0)!!, 0.0)
        assertEquals(1100.0, LanePocketBasis9308.outcome("MOONSHOT", 3_600_000L, 3_600_000L, 1100.0, 1100.0)!!, 0.0)
    }

    @Test fun declaredEndpointResearchIsNotConvertedToACompletedLongHold() {
        assertEquals(12.0, LanePocketBasis9308.outcome("BLUECHIP", 14_400_000L, 28_800_000L, 12.0, null)!!, 0.0)
        assertEquals(14.0, LanePocketBasis9308.outcome("CORE", 14_400_000L, 7_200_000L, 14.0, 99.0)!!, 0.0)
        assertEquals(14.0, LanePocketBasis9308.outcome("CORE", 3_600_000L, 7_200_000L, 14.0, null)!!, 0.0)
        assertEquals(6.0, LanePocketBasis9308.outcome("CRYPTO_CORE", 3_600_000L, null, 6.0, null)!!, 0.0)
        assertNull(LanePocketBasis9308.outcome("CRYPTO_CORE", 3_600_000L, null, Double.NaN, null))
    }
}
