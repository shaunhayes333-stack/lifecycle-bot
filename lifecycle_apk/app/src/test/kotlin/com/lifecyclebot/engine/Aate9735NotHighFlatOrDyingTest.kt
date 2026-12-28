package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.TradeTape8100
import com.lifecyclebot.engine.truth.TradeTape8100.Print8128
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9735 — a LIVE buy needs buyers now, and is not taken at the top. The shapes are the owner's own buys of 25 and 26 December. */
class Aate9735NotHighFlatOrDyingTest {
    private val cd = ChartDirection9607
    private val now = 1_798_207_298_000L
    private fun p(agoS: Long, px: Double, sol: Double, buy: Boolean) = Print8128(now - agoS * 1_000L, px, sol, buy)
    private fun tape(prints: List<Print8128>) = TradeTape8100.TapeBuf9652().also { q ->
        prints.forEach { q.insertOrdered(it.atMs, it.priceSol, it.sol, it.isBuy, it.priceOnly, 0, 0, it.atMs, 0.0, false, false) }
    }
    private fun wait(prints: List<Print8128>, life: Double = Double.NaN, flowMs: Long = cd.LAUNCH_FLOW_MS_9735) =
        cd.waveWait9735(cd.waveOf9735(tape(prints), now, flowMs, life), life)

    /** Independent copied-list reference: R9735 demand and shape, with R311's explicit per-coin pace amendment. */
    private fun waitOf9735(prints: List<Print8128>, life: Double, flowMs: Long): String? {
        val flow = prints.filter { !it.priceOnly && it.sol > 0.0 && it.atMs <= now && now - it.atMs <= flowMs }
        if (flow.count { it.isBuy } < 3) return cd.NO_BUYERS_REASON_9735
        if (flow.filter { it.isBuy }.sumOf { it.sol } <= flow.filter { !it.isBuy }.sumOf { it.sol }) return cd.SELLERS_REASON_9735
        val seen = prints.filter { it.atMs <= now && now - it.atMs <= 3_900_000L }.map { it.priceSol }
        val at = seen.indices.maxByOrNull { seen[it] } ?: return null
        val top = seen.last() / seen[at] > 0.95 && 1.0 - seen.drop(at).minOf { it } / seen[at] < 0.10
        if (top && !(life.isFinite() && life <= 0.95)) return cd.TOP_REASON_9735
        // R311 (9853): only at the coin's whole-life high, compare this wave to its own tape.
        if (life.isFinite() && life >= 0.95) {
            val full = prints.filter { !it.priceOnly && it.sol.isFinite() && it.sol > 0 && it.atMs in 1L..now }
            val start = full.minOfOrNull { it.atMs }
            val allBuy = full.filter { it.isBuy }.sumOf { it.sol }
            val allSell = full.filter { !it.isBuy }.sumOf { it.sol }
            val buys = flow.filter { it.isBuy }.sumOf { it.sol }
            val sells = flow.filter { !it.isBuy }.sumOf { it.sol }
            if (start != null && now > start && allBuy + allSell > 0 && buys + sells > 0) {
                val pace = allBuy * minOf(1.0, flowMs.toDouble() / (now - start).toDouble())
                fun below(a: Double, b: Double) = a < b - 1e-12 * maxOf(1.0, kotlin.math.abs(a), kotlin.math.abs(b))
                if (below(buys, pace) || below(buys / (buys + sells), allBuy / (allBuy + allSell))) return cd.THIN_AT_TOP_REASON_9852
            }
        }
        return null
    }

    @Test fun aCoinNobodyIsBuyingIsNotBought() {
        assertEquals("E29Nt8: no trade on the tape", cd.NO_BUYERS_REASON_9735, wait(emptyList()))
        // HJEDWN: 0 buys and 3 sells in the last minute, its buyers minutes ago.
        assertEquals(cd.NO_BUYERS_REASON_9735, wait(listOf(p(200, 1.07, 1.2, true), p(190, 1.05, 1.0, true), p(180, 1.04, 1.5, true),
            p(40, 0.99, 0.4, false), p(30, 0.985, 0.4, false), p(19, 0.98, 0.4, false))))
        assertEquals("two buys are not a crowd", cd.NO_BUYERS_REASON_9735, wait(listOf(p(90, 1.3, 1.0, true), p(20, 1.0, 1.0, true), p(5, 1.1, 1.0, true))))
        val quote = Print8128(now - 1_000L, 1.0, 0.0, true, priceOnly = true)
        assertEquals("a price reading is not a buyer", cd.NO_BUYERS_REASON_9735, wait(listOf(quote, quote, quote, quote)))
    }

    @Test fun aCoinBeingSoldIsNotBought() {
        // 9frRyB: 22.6 SOL bought against 23.8 sold in the minute before the buy; -25 %.
        assertEquals(cd.SELLERS_REASON_9735, wait(listOf(p(95, 4.3, 1.0, true), p(50, 3.4, 8.0, true), p(40, 3.5, 7.6, true), p(30, 3.6, 7.0, true),
            p(20, 3.65, 23.8, false))))
    }

    @Test fun aCoinAtItsTopWaitsForItsPullback() {
        // 71yxWD: x1.28 with no dip, six buys and no sell; -28 %.
        val top = listOf(p(50, 1.00, 0.5, true), p(40, 1.08, 0.6, true), p(30, 1.15, 0.6, true), p(20, 1.22, 0.8, true), p(9, 1.28, 0.9, true))
        assertEquals(cd.TOP_REASON_9735, wait(top))
        // The same coin after a 15 % pullback that turned up again, buyers ahead.
        val turned = top + listOf(p(7, 1.08, 0.3, false), p(5, 1.12, 0.6, true), p(3, 1.17, 0.7, true), p(1, 1.20, 0.8, true))
        assertNull(wait(turned))
        assertNull("a coin well under its whole-life high is not at its top", wait(top, life = 0.70))
    }

    @Test fun anOlderCoinIsReadOverTenMinutes() {
        val slow = listOf(p(900, 1.3, 1.0, true), p(500, 1.0, 0.8, true), p(300, 1.03, 0.8, true), p(120, 1.06, 0.9, true), p(80, 1.05, 0.2, false))
        assertEquals(cd.NO_BUYERS_REASON_9735, wait(slow))
        assertNull(wait(slow, flowMs = cd.OLDER_FLOW_MS_9735))
    }

    @Test fun theLighterReadGivesTheSameAnswer() {
        val r = java.util.Random(9737L)
        val seen = HashMap<String?, Int>()
        repeat(20_000) { k ->
            var px = 1.0; var at = now - (r.nextInt(4_500) * 1_000L)
            val prints = ArrayList<Print8128>()
            repeat(r.nextInt(60)) {
                px *= 1.0 + (r.nextDouble() - 0.46) * 0.12
                at += r.nextInt(if (k % 2 == 0) 4_000 else 200_000)
                val quote = r.nextInt(6) == 0
                prints.add(Print8128(at, px, if (quote) 0.0 else r.nextInt(300) / 100.0, !quote && r.nextInt(5) > 1, priceOnly = quote))
            }
            val life = when (r.nextInt(3)) { 0 -> Double.NaN; 1 -> 0.5 + r.nextDouble() * 0.5; else -> 1.0 }
            val flowMs = if (r.nextBoolean()) cd.LAUNCH_FLOW_MS_9735 else cd.OLDER_FLOW_MS_9735
            val want = waitOf9735(prints, life, flowMs)
            assertEquals("case $k", want, wait(prints, life, flowMs))
            seen[want] = (seen[want] ?: 0) + 1
        }
        assertTrue("the original four answers are still covered: $seen",
            listOf(null, cd.NO_BUYERS_REASON_9735, cd.SELLERS_REASON_9735, cd.TOP_REASON_9735).all { (seen[it] ?: 0) > 200 })
        assertTrue("R311 also has witnesses: $seen", (seen[cd.THIN_AT_TOP_REASON_9852] ?: 0) > 0)
    }

    @Test fun previousDirectionClearCannotEraseCurrentFlow() {
        // 9736 report line 1611: D4wKoM at 120s, [60,120] only. No price path inferred.
        val thin = ChartDirection9607.Wave9735(1, 0.03, 1.88, Double.NaN, Double.NaN)
        assertEquals(cd.NO_BUYERS_REASON_9735, cd.recheck9735(null, cd.waveWait9735(thin, Double.NaN)))
        // Same mint, first 60s (four disjoint buckets), sellers behind. Unknown high is not a fake price.
        val demand = ChartDirection9607.Wave9735(51, 79.98, 66.34, Double.NaN, Double.NaN)
        assertNull(cd.recheck9735(null, cd.waveWait9735(demand, Double.NaN)))
        assertEquals(cd.RED_REASON_9607, cd.recheck9735(cd.RED_REASON_9607, null))
        for (why in listOf(cd.TOP_REASON_9735, cd.SELLERS_REASON_9735, cd.NO_BUYERS_REASON_9735))
            assertEquals(why, cd.recheck9735(null, why))
    }

    /** V5.0.9742 — "stalled at its high" passes a launch door, so it may not hide that nobody is buying. 26 Dec, 5.0.9739. */
    @Test fun aStalledLaunchStillNeedsBuyers() {
        // DkTQGi (Gemini): 4 trades in its life, 2 of them buys (0.04 SOL), flat; bought at 31 s; creator price gone at 38 s; -52.0 %.
        // The two buys are both put before the buy here, which is the reading kindest to the coin.
        val gemini = wait(listOf(p(31, 1.0, 0.02, true), p(5, 1.0, 0.02, true)), life = 1.0)
        assertEquals(cd.NO_BUYERS_REASON_9735, gemini)
        val now9742 = cd.recheck9735(cd.HIGH_REASON_9607, gemini)
        assertEquals(cd.NO_BUYERS_REASON_9735, now9742)
        assertFalse("the launch door does not pass it", LaneAuthority8577.fireAdvisory9025(now9742))
        assertEquals(cd.SELLERS_REASON_9735, cd.recheck9735(cd.HIGH_REASON_9607, cd.SELLERS_REASON_9735))
        // A launch holding at its high with buyers ahead keeps R20's pass, topped or not.
        assertEquals(cd.HIGH_REASON_9607, cd.recheck9735(cd.HIGH_REASON_9607, null))
        assertEquals(cd.HIGH_REASON_9607, cd.recheck9735(cd.HIGH_REASON_9607, cd.TOP_REASON_9735))
        assertTrue(LaneAuthority8577.fireAdvisory9025(cd.HIGH_REASON_9607))
        // RED stays RED and is not read twice.
        assertEquals(cd.RED_REASON_9607, cd.recheck9735(cd.RED_REASON_9607, cd.NO_BUYERS_REASON_9735))
        assertTrue(cd.readsWave9742(null)); assertTrue(cd.readsWave9742(cd.HIGH_REASON_9607)); assertTrue("V5.0.9816 (R276): a fall is read for buyers reclaiming", cd.readsWave9742(cd.RED_REASON_9607))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
            .contains("val wave = if (readsWave9742(direction)) waveOfCoin9735("))
    }

    @Test fun noDoorWalksPastIt() {
        for (r in listOf(cd.NO_BUYERS_REASON_9735, cd.SELLERS_REASON_9735, cd.TOP_REASON_9735)) {
            val full = "CANDIDATE_ADMISSION_8136_$r"
            assertFalse("a launch fire does not pass $r", LaneAuthority8577.fireAdvisory9025(full))
            assertFalse("a pick does not pass $r", LaneAuthority8577.pickAdvisory9022(full))
            assertTrue("binding $r", LaneAuthority8577.binding8577(full))
        }
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChartDirection9607.kt").readText()
        assertTrue(src.contains("val unheld = wait9607(read, share, pastFirstHour = old) ?: waveWait"))
        assertTrue(src.contains("val reason = recheck9735(direction, waveWait)"))
        assertFalse("no copy of the tape per admission", src.contains("observedPrints8287("))
    }
}
