package com.lifecyclebot.engine

import com.lifecyclebot.network.FundingQuote
import java.util.concurrent.Executors
import org.junit.Assert.*
import org.junit.Test

class RunnerDispatchTest {
    @Test fun concurrentDiscretionaryExitsHaveOneOwnerPerLot() {
        val dispatch = RunnerDispatch(20000)
        val pool = Executors.newFixedThreadPool(8)
        try {
            for (paper in listOf(true, false)) {
                val k = RunnerIdentity9043.positionKey("mint", 1L, paper, "lot")
                val results = (1..64).map { pool.submit<Boolean> { dispatch.claim(k, 1000) } }
                assertEquals(1, results.count { it.get() })
                dispatch.trim(1050)
                assertFalse(dispatch.claim(k, 1100))
                assertTrue(dispatch.claim(RunnerIdentity9043.positionKey("mint", 1L, paper, "new"), 1201))
                assertTrue(dispatch.claim(k, 21200))
            }
        } finally { pool.shutdownNow() }
    }

    @Test fun exactMinimumMustCoverStableEntryAtQuoteAndBuild() {
        assertTrue(FundingQuote.withinLimit(10000, 9850, 150))
        assertFalse(FundingQuote.withinLimit(10000, 9849, 150))
        assertFalse(FundingQuote.withinLimit(10000, null, 150))
        assertFalse(FundingQuote.withinLimit(10000, 0, 150))
        assertTrue(FundingQuote.withinLimit(Long.MAX_VALUE, Long.MAX_VALUE - 1, 150))
        assertFalse(FundingQuote.withinLimit(Long.MAX_VALUE, Long.MAX_VALUE - 1, 0))
    }
}
