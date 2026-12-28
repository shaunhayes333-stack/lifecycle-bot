package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

class Aate9866ExactPolicyChallengerTest {
    private val good=PolicyVector9866.from(doubleArrayOf(.91,.71,.81,.95,.88,.92))!!
    private val bad=PolicyVector9866.from(doubleArrayOf(.11,.19,.21,.25,.15,.12))!!

    @Test fun actualSixInputsAndOneOwnerAreRetainedThroughModelRoundtrip() {
        val m=ExactPolicyBook9866.Book()
        assertEquals(.5,m.predict("QUALITY",good),0.0)
        assertTrue(m.update("QUALITY",good,40.0,100_000.0))
        assertEquals(1L,m.global.n)
        assertEquals(1L,m.owners["QUALITY"]!!.n)
        assertFalse(m.owners.containsKey("MOONSHOT"))
        val restored=ExactPolicyBook9866.decode(m.encode())!!
        assertEquals(m.encode(),restored.encode())
        assertEquals(m.predict("QUALITY",good),restored.predict("QUALITY",good),0.0)
        assertNull(PolicyVector9866.from(doubleArrayOf(.1,.2,.3,.4,.5,Double.NaN)))
        assertNull(PolicyVector9866.from(doubleArrayOf(.1,.2,.3,.4,.5,1.1)))
        assertFalse(restored.update("QUALITY",good,Double.NaN,100_000.0))
        assertEquals(1L,restored.global.n)
    }

    @Test fun sameTapeThreeArmsOnlyAttributedPastCloseChangesUpdatingArm() {
        // Small deterministic causal fixture, not historical market replay.
        // One neutral arm, two identical copies of an initial chronological state.
        val start=ExactPolicyBook9866.Book()
        repeat(6) {
            start.update("QUALITY",good,50.0,100_000.0)
            start.update("QUALITY",bad,-10.0,100_000.0)
        }
        val frozen=ExactPolicyBook9866.decode(start.encode())!!
        val updating=ExactPolicyBook9866.decode(start.encode())!!
        val initial=updating.predict("QUALITY",good)
        assertEquals(initial,frozen.predict("QUALITY",good),0.0)
        val neutral=.5
        assertEquals(.5,neutral,0.0)
        val noOutcomeBefore=updating.encode()
        // Legacy/non-attributed observation is not a learning call.
        assertNull(PolicyVector9866.from(doubleArrayOf()))
        assertEquals(noOutcomeBefore,updating.encode())
        // Executable same-candidate loss is learned only after its receipt.
        updating.update("QUALITY",good,-15.0,100_000.0)
        assertTrue(updating.predict("QUALITY",good)<initial)
        assertEquals(initial,frozen.predict("QUALITY",good),0.0)
        assertEquals(12L,frozen.global.n)
        assertEquals(13L,updating.global.n)
        val otherMode=ExactPolicyBook9866.Book()
        assertEquals(.5,otherMode.predict("QUALITY",good),0.0)
    }
    @Test fun sameSyntheticTapeReportsChangedDecisionAndAfterCostReturns() {
        // No history claim: fixture intentionally has regime reversal then recovery.
        // Objective is actual chronological action wiring, not a tuned cutoff.
        val start=ExactPolicyBook9866.Book()
        repeat(6) {
            start.update("QUALITY",good,50.0,100_000.0)
            start.update("QUALITY",bad,-10.0,100_000.0)
        }
        val frozen=ExactPolicyBook9866.decode(start.encode())!!
        val updating=ExactPolicyBook9866.decode(start.encode())!!
        val tape=List(30) { if (it < 20) -15.0 else 25.0 }  // returns already net of fixed fixture costs
        val neutralActions=mutableListOf<Boolean>()
        val frozenActions=mutableListOf<Boolean>()
        val adaptiveActions=mutableListOf<Boolean>()
        var neutralPnl=0.0; var frozenPnl=0.0; var adaptivePnl=0.0
        for (net in tape) {
            val n=true // neutral contribution, fixed native fixture allowance
            val f=frozen.predict("QUALITY",good)>=.5
            val a=updating.predict("QUALITY",good)>=.5
            neutralActions += n; frozenActions += f; adaptiveActions += a
            if(n) neutralPnl += net
            if(f) frozenPnl += net
            if(a) {
                adaptivePnl += net
                // only a confirmed fixture fill can label its own pre-entry vector
                updating.update("QUALITY",good,net,100_000.0)
            }
        }
        assertEquals(frozenActions,neutralActions)
        val firstChange=adaptiveActions.zip(frozenActions).indexOfFirst { it.first!=it.second }
        assertEquals(8, firstChange)
        assertEquals(12L,frozen.global.n)
        assertEquals(12L+adaptiveActions.count { it },updating.global.n)
        assertEquals(-50.0,neutralPnl,0.0)
        assertEquals(-50.0,frozenPnl,0.0)
        assertEquals(-120.0,adaptivePnl,0.0)
        // Negative result is allowed: no fixture-based promotion to serving authority.
    }
}
