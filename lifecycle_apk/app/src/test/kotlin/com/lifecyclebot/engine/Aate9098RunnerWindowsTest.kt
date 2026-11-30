package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeZoneSequence9058.Mark
import com.lifecyclebot.engine.truth.RunnerWindows9098
import org.junit.Assert.*
import org.junit.Test

class Aate9098RunnerWindowsTest {
    private val at = 1_000_000L
    private fun mark(mint: String, delta: Long, price: Double) =
        Mark(mint,"venue",6,at+delta,at+delta,price,"chain")
    private fun enroll(w: RunnerWindows9098,mint: String) {
        w.enroll(RunnerWindows9098.Decision("MOONSHOT",at,mark(mint,0,1.0),5_000,10.0,2.0,doubleArrayOf(1.0)))
    }
    @Test fun tracksEachMintFromReachableMarkThroughTargetAndStop() {
        val w=RunnerWindows9098()
        for (asset in listOf("runner","loser")) {
            enroll(w,asset)
            w.mark(mark(asset,3000,0.1),at+3000)
            w.mark(mark(asset,5000,2.0),at+5000)
        }
        w.mark(mark("runner",6000,200.0).copy(venue="wrong"),at+6000)
        w.mark(mark("runner",7000,2.65),at+7000)
        w.mark(mark("runner",8000,1.60),at+8000)
        w.mark(mark("loser",8000,1.60),at+8000)
        val results=w.drain().associate { it.row.asset to it.row }
        val runner=results.getValue("runner")
        assertEquals(at+8000,runner.available)
        assertArrayEquals(intArrayOf(1,0,0,0,0,0,1,0,0,0,0,0,1,0,0,0,0,0,1,0,0,1,0,0,1,0,0),runner.labels)
        assertTrue(results.getValue("loser").labels.all { it==0 })
        assertTrue(w.drain().isEmpty())
    }

    @Test fun witnessedPrefixSurvivesGapAndUnresolvedTargetsStayUnknown() {
        val w=RunnerWindows9098()
        enroll(w,"gap"); enroll(w,"neverFilled")
        w.mark(mark("gap",5000,1.0),at+5000)
        w.mark(mark("gap",6000,1.99),at+6000)
        w.mark(mark("gap",22000,0.1),at+22000)
        w.expire(at+70000)
        val row=w.drain().single().row
        assertEquals("gap",row.asset)
        assertArrayEquals(intArrayOf(1,1,-1,-1,-1,-1,1,1,-1,-1,-1,-1,1,1,-1,-1,-1,-1,1,-1,-1,1,-1,-1,1,-1,-1),row.labels)
        assertFalse(w.active("neverFilled"))
    }
}
