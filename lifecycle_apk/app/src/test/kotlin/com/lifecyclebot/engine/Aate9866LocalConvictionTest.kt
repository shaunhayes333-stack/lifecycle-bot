package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryConvictionRegistry6909
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test

class Aate9866LocalConvictionTest {
    private val r = EntryConvictionRegistry6909
    @Before fun clear() = r.clearForTest()
    @After fun cleanup() = r.clearForTest()

    @Test fun exactParityOfOldResolverSelectionAcrossEveryBoundary() {
        val values = doubleArrayOf(Double.NaN, Double.NEGATIVE_INFINITY, -0.1, 0.0, 0.001, .1, .4, .8, .99999, 1.0, 1.1, Double.POSITIVE_INFINITY)
        for (explicit in values) for (local in values)
            for (mint in listOf(false, true)) for (paper in listOf(false,true)) {
                val prior = when {
                    explicit.isFinite() && explicit < 1.0 -> explicit
                    mint -> local
                    else -> 1.0
                }
                assertEquals(prior.toBits(), r.resolveLocal9866(explicit, local, mint, paper).toBits())
            }
    }

    @Test fun sameMintCandidatesAndModesNeverReadEachOthersConviction() {
        // Legacy map intentionally holds a dramatically different value.
        r.stamp6909("m", .01, "QUALITY", "LIVE")
        assertEquals(.91, r.resolveLocal9866(1.0, .91, true, false), 0.0)
        assertEquals(.4, r.resolveLocal9866(1.0, .4, true, true), 0.0)
        assertEquals(.2, r.resolveLocal9866(.2, .8, true, true), 0.0)
        assertEquals(1.0, r.resolveLocal9866(1.0, .01, false, false), 0.0)
        val s = r.statusLine()
        for (x in listOf("tracked=1", "stamps=1", "reads=0", "localLive9866=1", "localPaper9866=1", "explicit9866=1", "unknown9866=1"))
            assertTrue(x, s.contains(x))
    }

    @Test fun repeatedResolutionDoesNotRetainMintSizedEntries() {
        repeat(5000) { r.resolveLocal9866(1.0, it / 5000.0, true, it % 2 == 0) }
        val s = r.statusLine()
        assertTrue(s.contains("tracked=0 stamps=0 reads=0"))
        assertTrue(s.contains("localLive9866=2500 localPaper9866=2500"))
    }
}
