package com.lifecyclebot.engine

import com.lifecyclebot.engine.execution.TxParseHelper
import com.lifecyclebot.engine.truth.HunterSelf9462
import com.lifecyclebot.engine.truth.LaunchAge9073
import com.lifecyclebot.engine.truth.OnChainCost8024
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.math.BigInteger

/** V5.0.9720 — a coin's entry price is what its swap paid; fee, tip and account rent stay in the cost, not in the price. */
class Aate9720EntryPriceWithoutFeesTest {
    private fun move(slot: Long, tok: Long, sol: Long, over: Long = 0L) =
        OnChainCost8024.Move(0L, slot, BigInteger.valueOf(tok), sol, over)

    /** The five live coins of 17-24 Dec that closed on a stop: the fill excess over the quote and what the bot then saw. */
    @Test fun theFiveStoppedCoinsAreMeasuredFromWhatTheirSwapPaid() {
        // name, total paid (SOL), fixed cost (SOL), the loss the bot measured from the full cost
        data class C(val name: String, val paid: Double, val fixed: Double, val seenPct: Double, val realPct: Double)
        val coins = listOf(
            C("64mWsE", 1.0757, 0.0757, -12.6, -6.0), C("4nudep", 1.0860, 0.0860, -8.1, -0.2),
            C("FKw3bY", 1.0755, 0.0755, -13.9, -7.4), C("2ZdKQh", 1.1073, 0.1073, -15.2, -6.1),
            C("5ax5qw", 1.0774, 0.0774, -10.9, -4.0))
        for (c in coins) {
            val scale = 0.0113   // the stake of these buys
            val swap = OnChainCost8024.priceBasisSol9720(c.paid * scale, (c.paid - c.fixed) * scale, 1, 0, null)
            val seenNow = ((1.0 + c.seenPct / 100.0) * c.paid * scale / swap - 1.0) * 100.0
            assertEquals(c.name, c.realPct, seenNow, 0.6)
        }
    }

    @Test fun theReplayKeepsTheFullCostAndTheSwapCostApart() {
        val r = OnChainCost8024.replay8024(listOf(move(1, 1_000, -11_300_000, 1_100_000), move(2, -500, 9_000_000)))
        assertEquals(5_650_000.0, r.costLamports, 1.0)
        assertEquals(5_100_000.0, r.swapLamports9720, 1.0)
        val plain = OnChainCost8024.replay8024(listOf(move(1, 1_000, -11_300_000)))
        assertEquals("nothing known to be overhead: the same number", plain.costLamports, plain.swapLamports9720, 0.0)
        val out = OnChainCost8024.replay8024(listOf(move(1, 10, -100, 40), move(2, -10, 90)))
        assertEquals(0.0, out.swapLamports9720, 0.0)
    }

    @Test fun aTipIsTakenFromTheBotsOwnReceiptAndAnImplausibleReceiptIsNotUsed() {
        val f = OnChainCost8024::priceBasisSol9720
        assertEquals("the bot's own swap amount, below the itemised cost", 0.0105, f(0.0116, 0.0112, 1, 0, 0.0105), 1e-12)
        assertEquals("a receipt above the itemised cost changes nothing", 0.0112, f(0.0116, 0.0112, 1, 0, 0.0115), 1e-12)
        assertEquals("two buys: one receipt does not price them", 0.0220, f(0.0230, 0.0220, 2, 0, 0.0105), 1e-12)
        assertEquals("after a sell the receipt is not the held part", 0.0056, f(0.0058, 0.0056, 1, 1, 0.0052), 1e-12)
        assertEquals("a gap no fixed cost explains is not a fixed cost", 0.0500, f(0.0500, Double.NaN, 1, 0, 0.0300), 1e-12)
        assertEquals("nothing known: the chain cost, as before", 0.0116, f(0.0116, Double.NaN, 1, 0, null), 1e-12)
        assertTrue(f(Double.NaN, 1.0, 1, 0, 1.0).isNaN())
    }

    @Test fun theParserReadsTheFeeAndTheRentOfTheAccountTheBuyOpened() {
        fun tok(i: Int, amount: String) = JSONObject().put("accountIndex", i).put("mint", "coin").put("owner", "wallet")
            .put("uiTokenAmount", JSONObject().put("amount", amount).put("decimals", 6))
        fun tx(preAccount: Long) = JSONObject().put("slot", 5L).put("blockTime", 6L)
            .put("transaction", JSONObject().put("message", JSONObject().put("accountKeys", JSONArray(listOf("wallet", "ata")))))
            .put("meta", JSONObject().put("err", JSONObject.NULL).put("fee", 15_000L)
                .put("preBalances", JSONArray(listOf(100_000_000L, preAccount))).put("postBalances", JSONArray(listOf(87_000_000L, 2_039_280L)))
                .put("preTokenBalances", JSONArray()).put("postTokenBalances", JSONArray().put(tok(1, "1000"))))
        val opened = TxParseHelper.parseTransaction8090("wallet", "sig", tx(0L))!!
        assertEquals(2_039_280L, opened.rentLamports9720); assertEquals(15_000L, opened.feeLamports)
        val existed = TxParseHelper.parseTransaction8090("wallet", "sig", tx(2_039_280L))!!
        assertEquals("an account that was already there cost no rent", 0L, existed.rentLamports9720)
    }

    @Test fun theFullLaunchBookCanBePackedInTheHeadroomThePhoneHad() {
        // 24 Dec: 40,000 rows, 483 of 512 MB used, pack put off because it asked for 34 MB
        assertTrue(LaunchAge9073.packReserve9720(40_000) < 29L * 1024 * 1024)
        assertTrue(LaunchAge9073.packReserve9720(40_000) > 4L * 1024 * 1024)
    }

    @Test fun hunterRowsReadBackEqualWithOneCopyOfEachRepeatedName() {
        fun row(i: Int) = HunterSelf9462.Row9462(floatArrayOf(i.toFloat()), 1f, i.toLong(), HunterSelf9462.Observation9465("m$i", 1L, 2L, 3L, 4, "r$i",
            "feature", "target", "producer", "market", true, doubleArrayOf(i.toDouble()), 5.0, 6.0))
        val bytes = ByteArrayOutputStream()
        HunterSelf9462.writeRows9465(DataOutputStream(bytes), List(3) { row(it) })
        val got = HunterSelf9462.readRows9465(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))!!
        assertEquals(listOf("m0", "m1", "m2"), got.map { it.observation9465!!.mint })
        assertEquals(listOf("target", "target", "target"), got.map { it.observation9465!!.targetRecipe })
        assertSame(got[0].observation9465!!.targetRecipe, got[2].observation9465!!.targetRecipe)
        assertSame(got[0].observation9465!!.featureRecipe, got[1].observation9465!!.featureRecipe)
    }

    @Test fun theRecoveredPositionKeepsItsFullCostAndIsPricedFromTheSwap() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveCanonicalRecovery6686.kt").readText()
        val fn = src.substringAfter("private fun chainBasis8024(").substringBefore("private data class Basis(")
        assertTrue(fn.contains("entryCostSol = r.costSol,"))
        assertTrue(fn.contains("entryPriceUsd = priceSol9720 * solUsd / qty,"))
        assertFalse("an observed mark is never a receipt", src.substringAfter("OWN_BUY_RECEIPTS_9720 = setOf(").substringBefore(")").contains("OBSERVED_MARK"))
    }

    @Test fun largeStoredTextIsNeverBoundAsAStringAndIsStoredAsText() {
        val w = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LearningPersistence.kt").readText()
            .substringAfter("private fun writeRow8086(").substringBefore("internal fun splitRow8086(")
        assertFalse(w.contains("bindString(2"))
        assertEquals("both payload writes", 2, Regex("CAST\\(\\? AS TEXT\\)").findAll(w).count())
    }
}
