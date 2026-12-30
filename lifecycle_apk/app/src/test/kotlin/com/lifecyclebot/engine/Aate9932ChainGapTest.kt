package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainGap9932
import com.lifecyclebot.network.ChainLaunchFeed8179
import io.github.novacrypto.base58.Base58
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9932 (R612) — a coin heard after its birth gets the trades of its gap (chain birth to the first heard trade) read once
 * from the curve's own history on the free nodes: only that window, only successful transactions, only the pump.fun program's
 * own TradeEvents of that coin, oldest first; past the caps the opening and the end are read and the gap is PARTIAL.
 */
class Aate9932ChainGapTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()
    private val MINT = "B6DfUsHYvvDjunsCWFiYcJSNMghfW7W3Hr82wSGqpump"
    private val OTHER = "EcZndAERfzNhLirHwfsy44dAyPSZazjDU83pa6RApump"
    private val USER = "4Nd1mBQtrMJVYVfKf2PJy9NZUZdTAsp7D4xWLs4gDB4T"
    private val PUMP = "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P"
    private val birthSec = 1_760_000_000L

    private fun u64(v: Long) = ByteArray(8) { i -> ((v ushr (8 * i)) and 0xFF).toByte() }
    private fun event(mint: String, isBuy: Boolean, tsSec: Long, vSol: Long = 41_500_000_000L, vTok: Long = 775_000_000_000_000L): String {
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(189.toByte(), 219.toByte(), 127, 211.toByte(), 78, 230.toByte(), 97, 238.toByte()))
        out.write(Base58.base58Decode(mint)); out.write(u64(1_500_000_000L)); out.write(u64(52_000_000_000_000L))
        out.write(byteArrayOf(if (isBuy) 1 else 0)); out.write(Base58.base58Decode(USER)); out.write(u64(tsSec))
        out.write(u64(vSol)); out.write(u64(vTok)); out.write(u64(vSol - 30_000_000_000L)); out.write(u64(vTok - 280_000_000_000_000L))
        return "Program data: " + java.util.Base64.getEncoder().encodeToString(out.toByteArray())
    }
    private fun tx(vararg lines: String, err: Boolean = false) = JSONObject().put("meta", JSONObject()
        .put("err", if (err) JSONObject().put("x", 1) else JSONObject.NULL)
        .put("logMessages", JSONArray(listOf("Program $PUMP invoke [1]") + lines.toList() + listOf("Program $PUMP success"))))
    private fun row(sig: String, t: Long, err: Boolean = false) =
        JSONObject().put("signature", sig).put("blockTime", t).put("err", if (err) JSONObject().put("x", 1) else JSONObject.NULL)

    @Test fun theGapStartsAtTheChainBirthAndOnlyForACoinHeardLate() {
        val now = (birthSec + 10_000) * 1000L
        assertEquals(0L, ChainGap9932.gapFrom9932(birthSec * 1000L, birthSec * 1000L + 29_000L, now))   // heard from birth
        assertEquals(birthSec * 1000L, ChainGap9932.gapFrom9932(birthSec * 1000L, birthSec * 1000L + 3_600_000L, now))
        assertEquals(0L, ChainGap9932.gapFrom9932(0L, now, now))   // no chain birth: nothing to read from
        // a birth older than the 48 h store is read from 47 h back only
        val old = now - 60L * 3_600_000L
        assertEquals(now - 47L * 3_600_000L, ChainGap9932.gapFrom9932(old, now - 1_000L, now))
    }

    @Test fun theWalkKeepsTheGapsSuccessfulTransactionsOldestFirstAndKnowsWhenItReachedTheBirth() {
        val calls = ArrayList<String>()
        val newest = (0 until 1000).map { row("n$it", birthSec + 5_000 - it) }   // one full page past and into the gap
        val older = listOf(row("a", birthSec + 3), row("bad", birthSec + 2, err = true), row("b", birthSec), row("pre", birthSec - 5))
        val get: (String, JSONArray) -> Any? = { m, p ->
            calls += m
            if (p.getJSONObject(1).has("before")) JSONArray(older) else JSONArray(newest)
        }
        val w = ChainGap9932.signatures9932("curve", birthSec, birthSec + 4_500, get)!!
        assertTrue(w.reached)
        assertEquals(2, calls.size)
        assertEquals("b", w.sigs.first().first)                  // the create's second first
        assertFalse(w.sigs.any { it.first == "bad" || it.first == "pre" })
        assertTrue(w.sigs.all { it.second in birthSec..birthSec + 4_500 })
        assertEquals(w.sigs.sortedBy { it.second }, w.sigs)
        assertEquals(null, ChainGap9932.signatures9932("curve", birthSec, birthSec + 10, { _, _ -> null }))
    }

    @Test fun pastTheCapTheOpeningAndTheEndAreReadNotTheMiddle() {
        val sigs = (0 until 10).map { "s$it" to (birthSec + it) }
        assertEquals(sigs, ChainGap9932.pick9932(sigs, 10))
        val p = ChainGap9932.pick9932(sigs, 4)
        assertEquals(listOf("s0", "s1", "s8", "s9"), p.map { it.first })
    }

    @Test fun onlyThisCoinsProgramEmittedTradesOfSuccessfulTransactionsReachTheRecordAndAFullGapIsFilled() {
        val txs = mapOf(
            "b" to tx(event(MINT, true, birthSec)),
            "a" to tx(event(MINT, false, birthSec + 3), event(OTHER, true, birthSec + 3)),
            "x" to tx(event(MINT, true, birthSec + 4), err = true),
        )
        val get: (String, JSONArray) -> Any? = { m, p ->
            if (m == "getSignaturesForAddress") JSONArray(listOf(row("a", birthSec + 3), row("x", birthSec + 4), row("b", birthSec)))
            else txs[p.getString(0)]
        }
        val got = ArrayList<Pair<ChainLaunchFeed8179.TradeEvent8179, String>>()
        val state = ChainGap9932.read9932(MINT, birthSec * 1000L, (birthSec + 60) * 1000L, birthSec * 1000L, get) { e, s -> got += e to s }
        assertEquals(ChainGap9932.GAP_FILLED_9932, state)
        assertEquals(listOf("b", "a"), got.map { it.second })
        assertTrue(got.all { it.first.mint == MINT })
        assertEquals(listOf(true, false), got.map { it.first.isBuy })
        assertEquals(USER, got[0].first.user)
        assertEquals(1.5, got[0].first.sol, 1e-12)
        // a transaction no node served leaves the gap PARTIAL, never FILLED
        val partial = ChainGap9932.read9932(MINT, birthSec * 1000L, (birthSec + 60) * 1000L, birthSec * 1000L,
            { m, p -> if (m == "getSignaturesForAddress") JSONArray(listOf(row("a", birthSec + 3), row("b", birthSec))) else if (p.getString(0) == "a") null else txs[p.getString(0)] }) { _, _ -> }
        assertEquals(ChainGap9932.GAP_PARTIAL_9932, partial)
        // no answer for the history at all is a failed read (asked again later)
        assertEquals(ChainGap9932.GAP_FAILED_9932, ChainGap9932.read9932(MINT, birthSec * 1000L, (birthSec + 60) * 1000L, birthSec * 1000L, { _, _ -> null }) { _, _ -> })
    }

    @Test fun itRunsWhenALaneFirstLooksReadsTheFreeNodesOnlyAndFilesHistory() {
        val tape = src("network/HeliusCurveTape8354.kt")
        assertTrue(tape.contains("ChainGap9932.request9932(mint, nowMs)"))
        val print = tape.substringAfter("internal fun gapPrint9932(").substringBefore("\n    }\n")
        assertTrue(print.contains("historyOnly8751 = true"))
        assertFalse(print.contains("noteSwap8136("))   // history never marks the coin as trading now
        val gap = src("engine/truth/ChainGap9932.kt")
        assertTrue(gap.contains("KeylessRpc8359.KEYLESS_8359"))
        assertTrue(gap.contains("if (!KeylessRpc8359.isKeyless8359(url)"))
        assertFalse(gap.contains("post8359("))   // that ladder leads with Helius
        assertTrue(src("engine/truth/CoinRecord9909.kt").contains("fun gapState9932("))
    }
}
