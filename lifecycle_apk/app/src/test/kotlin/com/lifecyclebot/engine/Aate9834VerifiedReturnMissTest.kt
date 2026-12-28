package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9834 — the live profit floor's waiting line names the link of the verified return that failed. */
class Aate9834VerifiedReturnMissTest {
    @Test fun eachRefusalIsNamed() {
        val pd = File("src/main/kotlin/com/lifecyclebot/engine/truth/PositionDisplayTruth8078.kt").readText()
        for (w in listOf("NO_HELD_SELL_QUOTE", "BASIS_", "MARK_AGE_", "MARK_OLDER_THAN_WITNESS", "PEAK_STEP_REFUSED", "WITNESS_NOT_THIS_MARK"))
            assertTrue(w, pd.contains("\"$w"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/LiveProfitLock9499.kt").readText()
            .contains("p == null -> \"NO_VERIFIED_RETURN_\" + PositionDisplayTruth8078.miss9834(ts.mint)"))
        assertEquals("UNKNOWN", com.lifecyclebot.engine.truth.PositionDisplayTruth8078.miss9834("never-seen-mint"))
    }
}
