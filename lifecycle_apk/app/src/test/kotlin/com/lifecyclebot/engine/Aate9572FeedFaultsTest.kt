package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440
import com.lifecyclebot.engine.truth.PrintWitness8750
import com.lifecyclebot.engine.truth.TradeTape8100
import com.lifecyclebot.engine.truth.TruePathLabel9264
import com.lifecyclebot.engine.truth.VaultFollow9076
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.GradStream9447
import com.lifecyclebot.network.PumpSwapTape8307
import com.lifecyclebot.network.QuoteTruth8952
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9572 — the feed faults of the 14 December 22:01 and 23:49 Brisbane captures, each read coin by coin: births from a
 * heard or restored create, prints stamped ahead of their arrival, REST backfill kept out of live, paired (non-SOL) curves
 * priced from their quote coin's own print, stream slots ranked per coin, one RugCheck door for every caller, the truePath
 * "noTape" count split by cause and venue, and the vault follow paced from a coin's latest decision. Code names carry 9515.
 */
class Aate9572FeedFaultsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    // ── births ──
    @Test fun a_heard_create_is_a_proven_birth() {
        val now = 1_765_000_000_000L
        val r = CanonicalTokenBirthTime7440.savedCreateOf9515(Pair(now - 60_000L, "sig"), now)
        assertEquals(CanonicalTokenBirthTime7440.Resolution(now - 60_000L, CanonicalTokenBirthTime7440.Source.PROGRAM_CREATE_TIME_9465), r)
        assertNull(CanonicalTokenBirthTime7440.savedCreateOf9515(null, now))
        assertNull("no signature, no proof", CanonicalTokenBirthTime7440.savedCreateOf9515(Pair(now - 60_000L, ""), now))
        assertNull("a create stamped in the future is not a birth", CanonicalTokenBirthTime7440.savedCreateOf9515(Pair(now + 120_000L, "sig"), now))
        assertTrue(CanonicalTokenBirthTime7440.storesProven9515(CanonicalTokenBirthTime7440.Source.PROGRAM_CREATE_TIME_9465))
        assertFalse(CanonicalTokenBirthTime7440.storesProven9515(CanonicalTokenBirthTime7440.Source.PUMP_CREATE_EVENT))
    }

    @Test fun births_are_wired() {
        val c = src("engine/truth/CanonicalTokenBirthTime7440.kt")
        assertTrue(c.contains("savedCreate9515(m, nowMs, candidates.isEmpty())"))
        assertTrue(c.contains("TokenBirthHydrator7441.request(m)"))
        assertTrue(src("engine/truth/LaunchFacts8840.kt").contains("fun heardCreate9515(mint: String): Pair<Long, String>?"))
        val s = src("engine/truth/StoredBirth8418.kt")
        assertTrue(s.contains("queue: (String) -> Unit = { m -> TokenBirthHydrator7441.requestRecheck9515(m) }"))
        assertTrue(s.contains("if (savedInstead9515(m, heardCreate9515)) requeueSaved9515.incrementAndGet()"))
        val h = src("engine/truth/TokenBirthHydrator7441.kt")
        assertTrue(h.contains("fun requestRecheck9515(mint: String) = request9310(mint, launchFacts = false, recheck9515 = true)"))
        assertTrue(h.contains("private val joinsTail9515: (Runnable) -> Boolean = { false },"))
    }

    // ── stamps and backfill ──
    @Test fun a_print_stamped_ahead_is_held_to_its_arrival_or_refused() {
        assertEquals(5_000L, TradeTape8100.FUTURE_STAMP_TOL_MS_9515)
        assertEquals(1_000L, TradeTape8100.stampAt9515(1_000L, 2_000L))
        assertEquals("up to 5 s ahead takes the arrival time", 2_000L, TradeTape8100.stampAt9515(6_000L, 2_000L))
        assertEquals("more than 5 s ahead is refused", -1L, TradeTape8100.stampAt9515(8_000L, 2_000L))
    }

    @Test fun stamps_and_backfill_are_wired() {
        val t = src("engine/truth/TradeTape8100.kt")
        assertTrue(t.contains("val at9515 = admitStamp9515(eventMs, recvMs)"))
        assertTrue(t.contains("if (at9515 < 0L) return PrintWitness8750.Verdict.OUT_OF_BAND"))
        assertTrue(src("engine/truth/HeliusSwapCandles7819.kt").contains("backfill9515 = true)) backfillTaped8307.incrementAndGet()"))
        assertTrue(src("engine/truth/LaunchSniper8748.kt").contains("fun noteBackfillLag9515(eventMs: Long, recvMs: Long)"))
        val c = src("network/HeliusCurveTape8354.kt")
        assertTrue(c.contains("TradeTape8100.admitStamp9515(PumpSwapTape8307.eventMs8307(ev.timestampSec, nowMs), nowMs)"))
        assertTrue(c.contains("if (eventMs8748 < 0L) { bad8952(\"FUTURE_STAMP_9515\"); return false }"))
    }

    // ── paired (non-SOL quoted) curves ──
    @Test fun a_paired_print_is_priced_from_its_quote_coins_own_fresh_print() {
        assertEquals(1e-6, PumpSwapTape8307.witnessedRate9515(Pair(1e-6, 1_000L), 30_000L), 0.0)
        assertTrue("older than a minute is no rate", PumpSwapTape8307.witnessedRate9515(Pair(1e-6, 1_000L), 100_000L).isNaN())
        assertTrue(PumpSwapTape8307.witnessedRate9515(null, 30_000L).isNaN())
        assertTrue(PumpSwapTape8307.witnessedRate9515(Pair(0.0, 1_000L), 30_000L).isNaN())
        assertFalse("an unpaired coin never takes the paired-curve band", PrintWitness8750.pairedCurveOk9515(false, 1e-7, 1e-7, 1e9))
        assertNull("a short buffer is no paired event", ChainLaunchFeed8179.pairedQuote9515(ByteArray(10)))
        assertEquals("pairedMints9515{Q=[a,b,c,d,+2]}", QuoteTruth8952.fullMints9515(listOf("Q" to listOf("a", "b", "c", "d", "e", "f"))))
        assertEquals("pairedMints9515{-}", QuoteTruth8952.fullMints9515(emptyList()))
    }

    @Test fun paired_pricing_is_wired() {
        assertTrue(src("engine/truth/PrintWitness8750.kt").contains("if (!pairedCurveOk9515(paired, priceSol, curveSol, curveSupplyWhole)) return false"))
        assertTrue(src("network/PumpSwapTape8307.kt").contains("return rated9515(RATE_POOL_9515, mark.quoteSol / mark.baseTokens)"))
        assertTrue(src("network/QuoteTruth8952.kt").contains("fullMints9515(rows.take(12).map { it.key to it.value.coins })"))
        assertTrue(src("network/ChainLaunchFeed8179.kt").contains("fun decodeTradeEvent8952(b: ByteArray, replay9515: Boolean = false, quoteSol8952: (String) -> Double)"))
        assertTrue(src("network/HeliusCurveTape8354.kt").contains("PumpSwapTape8307.bufferPaired9515(quote, t.bytes, tx.sig.trim(), nowMs)"))
    }

    // ── stream slots ──
    @Test fun a_stream_slot_goes_to_the_lowest_ranked_coin_below_the_asker() {
        assertEquals(GradStream9447.RANK_HELD_9515, GradStream9447.slotRank9515(true, false, false, false))
        assertEquals(GradStream9447.RANK_GRAD_DECISION_9515, GradStream9447.slotRank9515(false, true, true, false))
        assertEquals(GradStream9447.RANK_CURVE_DECISION_9515, GradStream9447.slotRank9515(false, false, true, false))
        assertEquals(GradStream9447.RANK_PROMOTED_9515, GradStream9447.slotRank9515(false, false, false, true))
        assertEquals(GradStream9447.RANK_DISCOVERY_9515, GradStream9447.slotRank9515(false, true, false, false))
        assertEquals("the eldest of the lowest", "a", GradStream9447.victim9515(listOf("a" to 0, "b" to 2, "c" to 0), 1))
        assertEquals("b", GradStream9447.victim9515(listOf("a" to 3, "b" to 1), 3))
        assertNull("nobody gives up a slot to a lower or equal rank", GradStream9447.victim9515(listOf("h" to 4, "p" to 1), 1))
        assertTrue(GradStream9447.releasable9515(true, false))
        assertFalse(GradStream9447.releasable9515(true, true))
        assertFalse(GradStream9447.releasable9515(false, false))
    }

    @Test fun stream_slots_are_wired_and_the_held_only_fallback_is_gone() {
        val w = src("network/HeliusWebSocket.kt")
        assertTrue(w.contains("?: GradStream9447.victim9515(evictable7921.map { it to slotRankOf9515(it, now8397) }, askerRank9515)"))
        assertFalse(w.contains("?: if (mint in pinned) evictable7921.firstOrNull() else null"))
        assertTrue(w.contains("val shared9515 = HeliusSocketShare8191.offer8191(text)"))
        val s = src("network/HeliusSocketShare8191.kt")
        assertTrue(s.contains("set(value) { field = metered9515(value, CHAIN_LAUNCH_9515) }"))
        assertTrue(s.contains("set(value) { field = metered9515(value, CURVE_TAPE_9515) }"))
        assertTrue(src("network/GradStream9447.kt").contains("if (mint.isNotBlank()) outcome9515(mint, why)"))
    }

    // ── one RugCheck door ──
    @Test fun rugcheck_honours_retry_after_and_shares_one_answer_per_coin() {
        assertEquals(60_000L, RugcheckScore8399.SUMMARY_SHARED_MS_9515)
        assertEquals(30_000L, RugcheckScore8399.retryAfterMs9515("30"))
        assertEquals(0L, RugcheckScore8399.retryAfterMs9515("0"))
        assertEquals(0L, RugcheckScore8399.retryAfterMs9515(null))
        assertEquals(0L, RugcheckScore8399.retryAfterMs9515("soon"))
        assertEquals(RugcheckScore8399.BACKOFF_MAX_MS_9074, RugcheckScore8399.retryAfterMs9515("99999"))
        assertTrue(RugcheckScore8399.summaryOpen9515(100L, 50L, 50L))
        assertFalse(RugcheckScore8399.summaryOpen9515(100L, 200L, 0L))
        assertFalse(RugcheckScore8399.summaryOpen9515(100L, 0L, 200L))
    }

    @Test fun every_rugcheck_caller_uses_the_one_door() {
        assertTrue(src("engine/SolanaMarketScanner.kt").contains("RugcheckScore8399.summary9515(mint, \"SCANNER\", fast = true)"))
        assertFalse("the scanner's own RugCheck client is gone", src("engine/SolanaMarketScanner.kt").contains("rugcheckHttp"))
        assertTrue(src("engine/DataPipeline.kt").contains("RugcheckScore8399.summary9515(mint, \"DATA_PIPELINE\")"))
        assertTrue(src("network/HeliusCreatorHistory.kt").contains("RugcheckScore8399.summary9515(mint, \"CREATOR_HISTORY\")"))
        assertTrue(src("v4/meta/ExternalAlphaFeeds.kt").contains("RugcheckScore8399.summary9515(mint, \"ALPHA_FEEDS\")"))
        assertTrue(src("engine/TokenSafetyChecker.kt").contains("RugcheckScore8399.noteRetryAfter9515(resp.code, resp.header(\"Retry-After\"), System.currentTimeMillis())"))
        assertTrue(src("engine/RugcheckScore8399.kt").contains(".newCall(req).execute().use { r ->"))
    }

    // ── truePath and the vault follow ──
    @Test fun a_row_with_no_path_names_its_cause_and_venue() {
        assertEquals("notFollowed9515", TruePathLabel9264.emptyCause9515(null, 0L, null))
        assertEquals("noPrints9515", TruePathLabel9264.emptyCause9515(null, 0L, 0))
        assertEquals("vaultSparse9515", TruePathLabel9264.emptyCause9515(emptyList(), 0L, 3))
        val at = 1_765_000_000_000L
        assertEquals("noEntry9515", TruePathLabel9264.emptyCause9515(listOf((at - 1_000L) to 1.0), at, 3))
        assertEquals("PUMPSWAP", TruePathLabel9264.venue9515(Double.NaN, true, true))
        assertEquals("PUMP_CURVE", TruePathLabel9264.venue9515(Double.NaN, true, false))
        assertEquals("UNREAD", TruePathLabel9264.venue9515(Double.NaN, false, false))
    }

    @Test fun a_quiet_curve_enters_at_its_standing_price_only_when_proven() {
        val at = 1_765_000_000_000L
        val prints = listOf((at + 2_000L) to 1e-7)
        val carried = TruePathLabel9264.quietCarry9515(prints, at, Pair(1e-7, at + 2_000L), 1e-7)
        assertNotNull(carried)
        assertEquals((at + 5_000L) to 1e-7, carried!!.last())
        assertEquals(prints, carried.base9515)
        assertNull("the curve no longer stands at that price", TruePathLabel9264.quietCarry9515(prints, at, Pair(1e-7, at + 2_000L), 2e-7))
        assertNull("the last print is past the entry", TruePathLabel9264.quietCarry9515(listOf((at + 6_000L) to 1e-7), at, Pair(1e-7, at + 6_000L), 1e-7))
        assertNull("no standing price read", TruePathLabel9264.quietCarry9515(prints, at, Pair(1e-7, at + 2_000L), null))
    }

    @Test fun the_vault_follow_paces_from_the_latest_decision() {
        assertEquals(10L, VaultFollow9076.latestDecisionOf9515(10L, 1_000L))
        assertEquals(VaultFollow9076.HOLD_MS_9076, VaultFollow9076.latestDecisionOf9515(0L, 2L * VaultFollow9076.HOLD_MS_9076))
        assertTrue(VaultFollow9076.decidedRecently9515(1_000L, 1_000L + VaultFollow9076.RECENT_DECISION_MS_9515))
        assertFalse(VaultFollow9076.decidedRecently9515(1_000L, 1_001L + VaultFollow9076.RECENT_DECISION_MS_9515))
        assertTrue("an hour on, a new decision follows at the fast cadence again", VaultFollow9076.refollows9515(0L, 3_600_000L))
        assertFalse(VaultFollow9076.refollows9515(0L, 1_000L))
        assertFalse(VaultFollow9076.refollows9515(5_000L, 1_000L))
    }

    @Test fun truepath_and_follow_are_wired() {
        val t = src("engine/truth/TruePathLabel9264.kt")
        assertTrue(t.contains("val c = columns9264(withQuietCarry9515(mint, prints, atMs), atMs)"))
        assertTrue(t.contains("if (c.isEmpty()) noteEmpty9515(mint, prints, atMs, venueCode9515)"))
        assertTrue(src("engine/truth/VaultFollow9076.kt").contains("redecided9515(s, atMs)"))
    }
}
