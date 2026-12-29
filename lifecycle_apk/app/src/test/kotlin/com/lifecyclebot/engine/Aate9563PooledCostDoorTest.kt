package com.lifecyclebot.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9563PooledCostDoorTest {
    @Test fun onlyThePooledComparisonBecomesLiveAdvisoryAfterSealing() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val body = source.substringAfter("private fun costExceedsEdge7162(").substringBefore("\n    /**")
        val move = body.indexOf("movedSinceDecisionRefused8094(ts, lane)")
        val pooled = body.indexOf("LiveBreakEvenGuard.expectedEdgePct(laneKey, score)")
        val advisory = body.indexOf("blocked && sealedMode9563.equals(\"LIVE\", ignoreCase = true)")
        val paperReturn = body.lastIndexOf("\n            false")
        assertFalse(body.contains("cellOrKindProven8094"))
        assertTrue(body.contains("POOLED_COST_EDGE_PAPER_ADVISORY_9879"))
        assertTrue(move >= 0 && move < pooled && pooled < advisory && advisory < paperReturn)
        assertTrue(body.substring(move, pooled).contains("return true"))
        assertTrue(body.substring(advisory, paperReturn).contains("POOLED_COST_EDGE_LIVE_ADVISORY_9563"))
        assertTrue(body.substring(advisory, paperReturn).contains("return false"))
        assertTrue(source.contains("costExceedsEdge7162(ts, effSol, score, laneTag, sealedDispatch9555.mode)"))
        assertTrue(source.contains("security.validateQuote(BuyImpact9228.forGuard9228("))
        assertTrue(source.contains("ExecutableEntryFloor8521.minimumOut8521(out, null, slipBps, null)"))
    }
}
