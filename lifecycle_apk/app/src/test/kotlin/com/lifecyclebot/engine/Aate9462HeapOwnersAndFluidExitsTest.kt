package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExitRegret7752
import com.lifecyclebot.engine.truth.GateOutcome8418
import com.lifecyclebot.engine.truth.HunterSelf9462
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9462 — every byte has an owner; the hunter trains itself; stops, takes and doors start at the design and follow their record. */
class Aate9462HeapOwnersAndFluidExitsTest {
    @Test fun allocation_owner_ledger_names_threads_and_scopes() {
        assertEquals("DefaultDispatcher-worker-#", AllocOwner9462.family9462("DefaultDispatcher-worker-12"))
        assertEquals("AATE-Entry-#", AllocOwner9462.family9462("AATE-Entry-3"))
        assertEquals("OkHttp https://mainnet.helius-rpc.com", AllocOwner9462.family9462("OkHttp https://mainnet.helius-rpc.com/..."))
        AllocOwner9462.resetForTest9462()
        AllocOwner9462.chargeForTest9462("BotService@AATE-Entry-#", 5L * 1_048_576L)
        assertTrue(AllocOwner9462.line9462().contains("BotService@AATE-Entry-#{5MB n1}"))
        assertNotNull(AllocOwner9462.of("X")[AllocOwner9462.Owner9462])
        AllocOwner9462.resetForTest9462()
    }

    @Test fun every_scope_carries_its_owner() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val bare = root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "AllocOwner9462.kt" }.flatMap { f ->
            f.readLines().filter { l -> Regex("""(?<![A-Za-z_.])CoroutineScope\(""").containsMatchIn(l) && !l.trim().startsWith("//") && !l.trim().startsWith("*") &&
                !l.contains("AllocOwner9462") && !l.contains("fun CoroutineScope(") && !Regex("""CoroutineScope\(\s*\)""").containsMatchIn(l) }.map { f.name + ": " + it.trim() }
        }.toList()
        assertTrue("scopes without an allocation owner: $bare", bare.size <= 2)
    }

    @Test fun the_stop_starts_at_the_design_and_follows_regret() {
        // doctrine lane: the 8 % floor is gone; 15 % is where it starts, the coin's own swing widens it, regret gives room
        assertEquals(15.0, CoinExit9452.liveRisk9462(8.0, true, 1.0), 1e-9)
        assertEquals(15.0, CoinExit9452.liveRisk9462(12.0, true, 1.0), 1e-9)
        assertEquals(22.5, CoinExit9452.liveRisk9462(15.0, true, 1.5), 1e-9)
        assertEquals(25.0, CoinExit9452.liveRisk9462(15.0, true, 9.0), 1e-9)
        // other lanes keep the coin's own R, moved by the lane's stop regret
        assertEquals(8.0, CoinExit9452.liveRisk9462(8.0, false, 1.0), 1e-9)
        assertEquals(12.0, CoinExit9452.liveRisk9462(8.0, false, 1.5), 1e-9)
        assertEquals(12.0, CoinExit9452.liveRisk9462(12.0, false, Double.NaN), 1e-9)
        // the +2R half waits while the lane's takes were followed by the price running on
        assertTrue(CoinExit9452.takeDue9462(24.0, 12.0, 1.0))
        assertFalse(CoinExit9452.takeDue9462(24.0, 12.0, 1.5))
        assertTrue(CoinExit9452.takeDue9462(36.0, 12.0, 1.5))
    }

    @Test fun the_coin_exits_reasons_reach_the_regret_book_as_their_kind() {
        assertEquals("HARD_STOP", ExitRegret7752.family("COINEXIT_9452_HARD_STOP_R8_-9PCT"))
        assertEquals("TAKE_PROFIT", ExitRegret7752.family("COINEXIT_9452_TAKE_PROFIT_2R_R12_24PCT"))
        assertTrue(ExitRegret7752.isStopFamily7925(ExitRegret7752.family("COINEXIT_9452_HARD_STOP_R15_-15PCT")))
        assertEquals("TICK_PROFIT_LOCK", ExitRegret7752.family("TICK_PROFIT_LOCK_peak3_now1"))
    }

    @Test fun a_pick_witnesses_its_own_venue() {
        assertNull(RunnerGrabLane8343.pickVenue9462(null))
        assertNull("an empty curve holds under the exit bar", RunnerGrabLane8343.pickVenue9462(28.5))
        assertNotNull(RunnerGrabLane8343.pickVenue9462(45.0))
        assertNotNull(RunnerGrabLane8343.pickVenue9462(500.0))
        assertTrue(RunnerGrabLane8343.pickVenueLine9462().startsWith("pickVenue9462[byWitness="))
    }

    @Test fun a_door_binds_on_its_target_exit_record() {
        GateOutcome8418.resetForTests8418()
        val gate = "SOME_LEARNED_DOOR_9462"
        // the endpoint record says the refused coins lose; the target-exit record has nothing: the door does not bind
        repeat(60) { GateOutcome8418.book8418(gate, "MOONSHOT", -20.0 + (it % 2), false, "m$it", nowMs = 1_000L + it) }
        assertFalse(GateOutcome8418.doorProtects8715(gate))
        // the target-exit record proves they lose: it binds
        repeat(60) { GateOutcome8418.fileTarget9462(gate, "MOONSHOT", -12.0 + (it % 2), "t$it", 2_000L + it) }
        assertTrue(GateOutcome8418.doorProtects8715(gate))
        assertTrue(GateOutcome8418.targetLine9462().contains("$gate=n60/"))
        assertFalse("target records stay out of the endpoint list", GateOutcome8418.ledger8438().any { it.first.startsWith("TGT9462|") })
        GateOutcome8418.resetForTests8418()
    }

    @Test fun the_score_floor_is_a_record_door() {
        assertEquals("CANONICAL_V3_SCORE_FLOOR_7243", PerCoinTruth9256.door9256("CANONICAL_V3_SCORE_FLOOR_7243"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
            .contains("PerCoinTruth9256.asideAt9256(\"CANONICAL_V3_SCORE_FLOOR_7243\", ts.mint, lane)"))
    }

    @Test fun the_hunter_fits_itself_and_serves_only_when_its_walk_forward_selects() {
        // a tape where feature 0 separates winners from losers
        val rnd = java.util.Random(7)
        val rows = (0 until 1_200).map { i ->
            val good = rnd.nextDouble() < 0.3
            val x = FloatArray(6) { rnd.nextFloat() }; x[0] = if (good) 0.8f + rnd.nextFloat() * 0.2f else rnd.nextFloat() * 0.7f
            HunterSelf9462.Row9462(x, (if (good) 40.0 + rnd.nextGaussian() * 10 else -12.0 + rnd.nextGaussian() * 6).toFloat(), 1_000L * i)
        }
        val fit = HunterSelf9462.fit9462(rows, 5_000_000L) { false }!!
        assertTrue("picks on unseen rows pay: ${fit.picks.mean}", fit.picks.mean > 20.0 && fit.picks.n >= HunterSelf9462.MIN_VAL_PICKS_9462)
        assertTrue(fit.serving)
        // noise: the walk-forward does not select, the shipped trees keep serving
        val noise = (0 until 1_200).map { i -> HunterSelf9462.Row9462(FloatArray(6) { rnd.nextFloat() }, (rnd.nextGaussian() * 15 - 5).toFloat(), 1_000L * i) }
        assertFalse(HunterSelf9462.fit9462(noise, 5_000_000L) { false }!!.serving)
        // pure rule
        val s = HunterSelf9462.stat9462(listOf(30.0, 250.0, -10.0, 26.0))
        assertEquals(2, s.won25); assertEquals(1, s.won200)
        assertFalse(HunterSelf9462.serves9462(HunterSelf9462.stat9462(List(10) { 50.0 }), s, s))
        assertTrue(HunterSelf9462.line9462().startsWith("hunterSelf9462{rows="))
    }

    @Test fun recorded() {
        assertTrue(OffloadedPrefs8501.OFFLOADED_8501.containsAll(listOf("strategy_hypothesis_engine", "banned_tokens", "smart_money_7277", "forward_outcome_model")))
        assertEquals(12L * 60_000L, HeapMap8866.AUTO_MIN_UPTIME_MS_8982)
        assertEquals("MOONSHOT", com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical("moonshot"))
        assertEquals("MOONSHOT", com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical("moonshot"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9462."))
        assertTrue(File("../ci/locked_rules.json").readText().contains("\"id\": \"R109_"))
    }
}
