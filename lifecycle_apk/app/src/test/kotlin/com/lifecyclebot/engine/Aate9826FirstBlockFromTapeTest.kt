package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchFacts8840
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max

/**
 * V5.0.9826 — each launch's first block is read from the bot's own decoded trades (LaunchFacts8840) by the same rule the paid
 * Helius scan used (BundleDetector.classify9826), so every reader of the bundle analysis gets it for coins the tape saw from birth.
 */
class Aate9826FirstBlockFromTapeTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    private data class Row(val wallet: String, val slot: Long, val sec: Long, val tokens: Double, val out: Boolean)

    /** The 5.0.9824 performAnalysis body after the page checks, verbatim apart from its row type: the reference. */
    private data class Legacy(val buyers: Int, val supplyPct: Double, val largestPct: Double, val unique10: Int, val sold: Int,
                              val holding: Int, val avgHold: Double, val rug: Boolean, val pump: Boolean, val snipers: Boolean,
                              val type: BundleDetector.BundleType, val risk: BundleDetector.BundleRisk, val has: Boolean,
                              val recommendation: String, val reason: String)

    private fun legacy(transactions: List<Row>): Legacy? {
        val txsBySlot = transactions.groupBy { it.slot }
        val firstSlot = txsBySlot.keys.minOrNull() ?: 0L
        val firstBlockTxs = txsBySlot[firstSlot].orEmpty()
        if (firstBlockTxs.isEmpty()) return null
        val firstBlockWalletTotals = firstBlockTxs.filter { !it.out }.groupBy { it.wallet }.mapValues { (_, txs) -> txs.sumOf { max(0.0, it.tokens) } }
        val firstBlockTotalFlow = firstBlockWalletTotals.values.sum().coerceAtLeast(1.0)
        val firstBlockBuyers = firstBlockWalletTotals.size
        val largestBundlePct = ((firstBlockWalletTotals.values.maxOrNull() ?: 0.0) / firstBlockTotalFlow * 100.0).coerceIn(0.0, 100.0)
        val firstBlockSupplyPct = firstBlockWalletTotals.values.sortedDescending().take(3).sum().let { it / firstBlockTotalFlow * 100.0 }.coerceIn(0.0, 100.0)
        val uniqueWalletsFirst10 = transactions.take(10).map { it.wallet }.distinct().size
        val bundleWallets = firstBlockWalletTotals.keys
        val bundledWalletsSold = bundleWallets.count { wallet -> transactions.any { it.wallet == wallet && it.out && it.slot > firstSlot } }
        val bundledWalletsHolding = (bundleWallets.size - bundledWalletsSold).coerceAtLeast(0)
        val sellHoldDurationsMin = bundleWallets.mapNotNull { wallet ->
            val entryTx = firstBlockTxs.firstOrNull { it.wallet == wallet }
            val firstOutbound = transactions.firstOrNull { it.wallet == wallet && it.out && it.slot > firstSlot }
            if (entryTx != null && firstOutbound != null && firstOutbound.sec > 0 && entryTx.sec > 0)
                ((firstOutbound.sec - entryTx.sec).toDouble() / 60.0).coerceAtLeast(0.0) else null
        }
        val avgHoldTimeMinutes = if (sellHoldDurationsMin.isNotEmpty()) sellHoldDurationsMin.average() else 0.0
        val concentrationTop3Pct = firstBlockSupplyPct
        val rapidExitRatio = if (bundleWallets.isNotEmpty()) bundledWalletsSold.toDouble() / bundleWallets.size.toDouble() else 0.0
        val distributedEntry = firstBlockBuyers >= 6 && largestBundlePct < 35.0
        val concentratedEntry = firstBlockBuyers <= 4 || largestBundlePct >= 45.0 || concentrationTop3Pct >= 80.0
        val isLikelyRug = concentratedEntry && rapidExitRatio >= 0.5 &&
            (avgHoldTimeMinutes in 0.0..30.0 || avgHoldTimeMinutes == 0.0 && bundledWalletsSold >= 2)
        val isLikelyPump = distributedEntry && bundledWalletsHolding >= max(3, bundledWalletsSold * 2) && largestBundlePct < 30.0
        val isLikelySnipers = firstBlockBuyers >= 4 && firstBlockBuyers <= 12 && rapidExitRatio >= 0.5 && !isLikelyRug
        val bundleType = when {
            firstBlockBuyers <= 1 && largestBundlePct >= 70.0 -> BundleDetector.BundleType.DEV_BUNDLE
            isLikelyRug -> BundleDetector.BundleType.DEV_BUNDLE
            isLikelySnipers -> BundleDetector.BundleType.SNIPER_BUNDLE
            isLikelyPump -> BundleDetector.BundleType.PUMP_BUNDLE
            concentratedEntry && rapidExitRatio < 0.5 -> BundleDetector.BundleType.MIXED
            firstBlockBuyers >= 10 && uniqueWalletsFirst10 <= 4 -> BundleDetector.BundleType.VOLUME_BUNDLE
            else -> BundleDetector.BundleType.NONE
        }
        val bundleRisk = when {
            isLikelyRug -> BundleDetector.BundleRisk.HIGH
            concentratedEntry || isLikelySnipers -> BundleDetector.BundleRisk.MEDIUM
            else -> BundleDetector.BundleRisk.LOW
        }
        val hasBundles = firstBlockBuyers >= 2 || largestBundlePct >= 20.0
        val reason = when {
            isLikelyRug -> "Highly concentrated early flow with fast exits from first-slot wallets"
            isLikelyPump -> "Distributed first-slot accumulation with mostly holding behavior"
            isLikelySnipers -> "Clustered early entrants with elevated fast-exit behavior"
            concentratedEntry -> "Early flow heavily concentrated across few wallets"
            hasBundles -> "Some early clustering detected, but no severe dump pattern yet"
            else -> "No meaningful early clustering detected"
        }
        val rec = when (bundleRisk) { BundleDetector.BundleRisk.HIGH -> "AVOID"; BundleDetector.BundleRisk.MEDIUM -> "CAUTION"
            BundleDetector.BundleRisk.LOW -> "SAFE"; BundleDetector.BundleRisk.UNKNOWN -> "UNKNOWN" }
        return Legacy(firstBlockBuyers, firstBlockSupplyPct, largestBundlePct, uniqueWalletsFirst10, bundledWalletsSold,
            bundledWalletsHolding, avgHoldTimeMinutes, isLikelyRug, isLikelyPump, isLikelySnipers, bundleType, bundleRisk, hasBundles, rec, reason)
    }

    private fun of(a: BundleDetector.BundleAnalysis) = Legacy(a.firstBlockBuyers, a.firstBlockSupplyPct, a.largestBundlePct,
        a.uniqueWalletsFirst10, a.bundledWalletsSold, a.bundledWalletsHolding, a.avgHoldTimeMinutes, a.isLikelyRug, a.isLikelyPump,
        a.isLikelySnipers, a.bundleType, a.bundleRisk, a.hasBundles, a.recommendation, a.reason)

    @Test fun theScanIsClassifiedExactlyAsBefore() {
        val r = java.util.Random(9826)
        var compared = 0
        repeat(4_000) {
            val wallets = 1 + r.nextInt(14)
            val n = 1 + r.nextInt(60)
            val rows = (0 until n).map {
                val slot = 100L + r.nextInt(6)
                Row("W" + r.nextInt(wallets), slot, if (r.nextInt(20) == 0) 0L else 1_700_000_000L + slot * 2 + r.nextInt(400),
                    if (r.nextInt(15) == 0) -r.nextDouble() else r.nextDouble() * 1e6, r.nextInt(3) == 0)
            }.sortedBy { it.slot }
            val want = legacy(rows)
            val fb = BundleDetector.scanFirstBlock9826(rows.map { BundleDetector.TokenTx("s", it.slot, it.sec, it.wallet, it.tokens, it.out) })
            if (want == null) { assertNull(fb); return@repeat }
            assertEquals(want, of(BundleDetector.classify9826("M", "S", fb!!)))
            compared++
        }
        assertTrue(compared > 3_000)
    }

    @Test fun theTapeReadsTheFirstBlockOfALaunchItSawFromBirth() {
        val p = 3.0e-8
        val t0 = 1_700_000_000_000L
        val f = LaunchFacts8840.Fold8840("DEV", "SIGC")
        f.add(t0, p, 1.0, true, "DEV", "SIGC")                 // the create transaction: the creator's buy
        f.add(t0 + 300L, p, 0.6, true, "A", "S1")              // same chain second
        f.add(t0 + 700L, p, 0.2, true, "A", "S2")              // A again, same second: one wallet, both buys
        f.add(t0 + 900L, p, 0.4, true, "B", "S3")              // same second
        f.add(t0 + 1_500L, p, 0.3, true, "C", "S4")            // next second: not the first block
        f.add(t0 + 90_000L, p, 0.5, false, "A", "S5")          // A sells 90 s after its entry
        assertNull("the creation second's prints may still be landing", f.firstBlock9826(t0 + 4_000L, 5_000L))
        val fb = f.firstBlock9826(t0 + 120_000L, 5_000L)!!
        val tok = { sol: Double -> sol / p }
        assertEquals(3, fb.walletTokens.size)
        val got = fb.walletTokens.sorted()
        listOf(tok(0.4), tok(0.6) + tok(0.2), tok(1.0)).forEachIndexed { i, w -> assertEquals(w, got[i], 1e-3) }
        assertEquals(1, fb.sold.count { it })
        val held = fb.holdMin.filter { it.isFinite() }
        assertEquals(listOf((90_000.0 - 300.0) / 60_000.0), held)
        assertEquals(4, fb.uniqueFirst10)
        val a = BundleDetector.classify9826("M", "", fb, fromTape = true)
        assertEquals(3, a.firstBlockBuyers); assertEquals(1, a.bundledWalletsSold); assertTrue(a.fromTape9826)
        assertEquals(100.0, a.firstBlockSupplyPct, 1e-9)   // three wallets: the top three are the whole block
        assertEquals(100.0 / 2.2, a.largestBundlePct, 1e-9)
    }

    @Test fun noCreatePrintOrAnOverflowedFirstSecondIsNoRead() {
        val p = 3.0e-8; val t0 = 1_700_000_000_000L
        val noCreate = LaunchFacts8840.Fold8840("DEV", "SIGC").apply { add(t0, p, 1.0, true, "A", "S1"); add(t0 + 200L, p, 1.0, true, "B", "S2") }
        assertNull("the create transaction's print was never folded", noCreate.firstBlock9826(t0 + 60_000L, 5_000L))
        val anon = LaunchFacts8840.Fold8840("", "").apply { add(t0, p, 1.0, true, "A", "S1") }
        assertNull(anon.firstBlock9826(t0 + 60_000L, 5_000L))
    }

    @Test fun aSafetyReportMadeBeforeTheFirstBlockIsRedoneOnceItLands() {
        assertTrue(TokenSafetyChecker.bundleLanded9826("UNKNOWN", landed = true))
        assertFalse("already read", TokenSafetyChecker.bundleLanded9826("LOW", landed = true))
        assertFalse("nothing landed", TokenSafetyChecker.bundleLanded9826("UNKNOWN", landed = false))
        assertTrue(src("engine/TokenSafetyChecker.kt").contains("bundleLanded9826(c.bundleRisk, (try { BundleDetector.cachedFresh7763(mint)?.bundleRisk }"))
    }

    @Test fun everyReaderGetsTheTapeReadThroughTheOneCachedAnalysis() {
        val b = src("engine/BundleDetector.kt")
        assertTrue(b.contains("return paid?.takeIf { it.bundleRisk != BundleRisk.UNKNOWN } ?: tape9826(mint) ?: paid"))
        assertTrue("one rule for both producers", b.contains("return classify9826(mint, symbol, fb9826, supplyTokens = pumpSupply9838(mint))"))
        assertTrue(b.contains("classify9826(mint, \"\", fb, fromTape = true, analyzedAt = nowMs,"))   // 9838 — and the coin's supply
        assertFalse("the tape read is never saved as a paid scan", b.contains("analysisCache[mint] = classify9826"))
    }
}
