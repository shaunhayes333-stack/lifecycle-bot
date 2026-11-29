package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LanePocket8934
import com.lifecyclebot.engine.truth.PocketHunt8961
import org.junit.Assert.*
import org.junit.Test

class Aate9091PocketTimingTest {
    private val base = listOf("stage=BASE_START", "setup=HIGHER_LOW_PULLBACK")
    private val exhaustion = listOf("stage=PEAK_EXHAUSTION", "setup=TX_VELOCITY_BREAK")
    private val liquidity = listOf("liq=20-100k")

    @Test fun laterSetupLearnsFromItsOwnEarliestObservationAndOnlyOncePerMint() {
        val coins = (0 until 80).map { i ->
            val t = i * 1000L + 1
            fun row(offset: Long, context: List<String>, net: Double) =
                LanePocket8934.Coin8934(t + offset, context + liquidity, net)
            val later = row(70, base, 500.0)
            val original = row(0, exhaustion, -20.0)
            val firstBase = row(20, base, 15.0)
            listOf(original, firstBase, later).fold(later, LanePocket8934::retainDecision)
        }
        val proven = LanePocket8934.mine8934(coins, 40_000L)
        val timed = proven.single { it.conds == base }
        assertEquals(80, timed.n)
        assertEquals(15.0, timed.mean, 0.001)
        assertFalse(proven.any { it.conds == liquidity || it.conds == exhaustion })
    }

    @Test fun aFreshUnprovenNativeSetupGetsOneDiscoveryPlaceAcrossResearchPicks() {
        fun research(setup: List<String>, at: Long) = PocketHunt8961.formingResearch(
            PocketHunt8961.Observation(setup.toSet(), at), 200_000, 200_001)
        val forming = research(base, 200_000)
        assertEquals(PocketHunt8961.Match.FORMING_RESEARCH, forming)
        assertEquals(PocketHunt8961.Match.NONE, research(base, 1))
        assertEquals(PocketHunt8961.Match.NONE, research(exhaustion, 200_000))
        assertEquals(PocketHunt8961.Match.NONE, research(listOf("stage=BASE_START", "setup=NO_TRIGGER"), 200_000))
        val cold = mapOf("a" to forming, "b" to forming)
        assertEquals(listOf("a"), PocketHunt8961.deliveryPicks(listOf("a","b"), emptyList(), cold, emptySet(), 4))
        assertEquals(listOf("b"), PocketHunt8961.recoveryPicks(listOf("a","b"), cold, setOf("a"), cold.keys))
        val ranks = mapOf("a" to forming, "b" to forming, "broad" to PocketHunt8961.Match.MATCHED,
            "proven" to PocketHunt8961.Match.FORMING_SETUP)
        assertEquals(listOf("proven", "a", "broad", "b"), PocketHunt8961.prioritize(
            listOf("broad", "a", "b", "proven"), ranks, 3))
    }

    @Test fun aFormingPocketGetsAFreshReadBeforeItsNativeTriggerFires() {
        val pending = setOf("stage=BASE_START", "setup=NO_TRIGGER")
        val watch = PocketHunt8961.match(base, pending, 1000, 1001)
        assertEquals(PocketHunt8961.Match.FORMING_WATCH, watch)
        assertEquals(listOf("pending", "broad"), PocketHunt8961.prioritize(
            listOf("broad", "pending"), mapOf("broad" to PocketHunt8961.Match.MATCHED, "pending" to watch), 1))
        assertFalse(LanePocket8934.fits9003(base, pending, false))
        assertEquals(PocketHunt8961.Match.NONE, PocketHunt8961.match(base, pending, 1000, 122000))
        assertEquals(PocketHunt8961.Match.NONE, PocketHunt8961.match(base,
            setOf("stage=BASE_START", "setup=OTHER_TRIGGER"), 1000, 1001))
    }

    @Test fun hunterPrefersTheFormingSetupAndBroadLiquidityCannotAnswerExhaustion() {
        fun match(conditions: List<String>, observed: List<String>) =
            PocketHunt8961.match(conditions, observed.toSet(), 1000, 1001)
        assertEquals(PocketHunt8961.Match.NONE, match(liquidity, exhaustion + liquidity))
        assertFalse(LanePocket8934.fits9003(liquidity, (exhaustion + liquidity).toSet(), false))
        val ranks = mapOf("broad" to match(liquidity, liquidity), "late" to match(exhaustion, exhaustion),
            "forming" to match(base, base))
        assertEquals(listOf("forming", "broad", "late"),
            PocketHunt8961.prioritize(listOf("broad", "late", "forming"), ranks, 1))
        assertEquals(PocketHunt8961.Match.TIMED_SETUP, ranks["late"])
        assertEquals(PocketHunt8961.Match.FORMING_SETUP, ranks["forming"])
        assertNull(PocketHunt8961.timingPair(listOf("stage=BASE_START", "setup=NO_TRIGGER")))
    }
}
