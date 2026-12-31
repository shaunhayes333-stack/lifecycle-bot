package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeCore9765
import com.lifecyclebot.engine.truth.WinnerMemory9987 as M
import com.lifecyclebot.engine.truth.WinnerMemory9987.Coin9987
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9987 (R409) — the winner memory, coin by coin. Owner, 31 Dec 2026: "bro every winner the bot ever made needs to go in the
 * l8st"; "build it in rust obviously"; "turn it on but the tokens still go to probation or the watchlist like normal to ensure we
 * actually buy into winners".
 */
class Aate9987WinnerMemoryTest {
    private val seed = File("src/main/assets/${M.SEED_ASSET_9987}").readLines().mapNotNull { M.seedLine9987(it) }
    private val pack = M.pack9987(seed)
    private val now = Long.MAX_VALUE / 2

    private fun chartOf(read: JSONObject): String {
        val w = read.getJSONObject("wave")
        return "%s 60s=%+.1f%% 5m=%+.1f%% high=%.2f wave9735=%db/%.2f/%.2fSOL".format(java.util.Locale.US, read.getString("state"),
            read.getDouble("shortPct"), read.getDouble("longPct"), read.getDouble("share"), w.getInt("buys"), w.getDouble("buySol"), w.getDouble("sellSol"))
    }

    @Test fun theSeedHoldsEveryLiveCloseOfTheSavedReports() {
        assertEquals(216, seed.size)
        assertEquals(45, seed.count { it.netPct > 0.0 })
        assertEquals(61, seed.count { it.chart.isNotBlank() })
        assertTrue(seed.any { it.mint == "3d2rALoreQPAMXNjtq8u9KJCM1jS7wT1aaEuPYqKpump" && it.netPct > 100.0 && it.ownersExit })
    }

    /** Every protected winner, from its own recorded read, against every other coin of the seed: never refused. */
    @Test fun noProtectedWinnerIsRefused() {
        val set = JSONObject(File("../ci/protected_winners_9805.json").readText()).getJSONArray("winners")
        var replayed = 0
        for (i in 0 until set.length()) {
            val o = set.getJSONObject(i)
            val mint = o.getString("mint")
            val chart = if (o.has("read") && !o.isNull("read")) chartOf(o.getJSONObject("read")) else seed.firstOrNull { it.mint == mint && it.chart.isNotBlank() }?.chart ?: continue
            val m = M.match9987(pack, M.print9987(chart).v, M.key9987(mint), now)
            assertNotEquals(mint, 3, m[0]); replayed++
        }
        assertTrue(replayed >= 7)
    }

    /** Every winning close of the seed with a chart read, against every other coin: never refused. */
    @Test fun noSeedWinnerIsRefused() {
        for (c in seed.filter { it.netPct > 0.0 && it.chart.isNotBlank() })
            assertNotEquals(c.name, 3, M.match9987(pack, c.print.v, M.key9987(c.mint), now)[0])
    }

    /** The losers the seed refuses, by name, each on two losing look-alikes. */
    @Test fun theNamedLosersAreRefused() {
        for (prefix in listOf("3yEaii", "E9TE8T")) {
            val c = seed.first { it.mint.startsWith(prefix) && it.chart.isNotBlank() }
            val m = M.match9987(pack, c.print.v, M.key9987(c.mint), now)
            assertEquals(prefix, 3, m[0])
            val d = M.decision9987(pack, m)
            assertTrue(d.refuse); assertEquals(2, d.named.size); assertTrue(d.named.all { it.netPct <= 0.0 })
            assertTrue(d.reason, d.reason.startsWith(M.LOSER_MATCH_9987 + "["))
        }
    }

    private fun coin(mint: String, ret: Double, chart: String, closed: Long = 1_000L, src: String = "LIVE") =
        Coin9987(mint, "MOONSHOT", "BASE", closed - 100L, M.print9987(chart), chart, src, closedAtMs = closed, netPct = ret)
    private val look = "GREEN 60s=+20.0% 5m=+30.0% high=1.00 wave9735=30b/15.00/8.00SOL"
    private val near = "GREEN 60s=+20.5% 5m=+30.5% high=1.00 wave9735=31b/15.20/8.10SOL"
    private val far = "RED 60s=-15.0% 5m=-20.0% high=0.40 wave9735=1b/0.10/4.00SOL"

    @Test fun oneLosingLookAlikeNeverRefuses() {
        val p = M.pack9987(listOf(coin("L1", -20.0, near), coin("W1", 50.0, far)))
        assertNotEquals(3, M.match9987(p, M.print9987(look).v, M.key9987("Q"), 5_000L)[0])
    }

    @Test fun twoLosingLookAlikesRefuseUnlessAWinnerStandsAsNear() {
        val refused = M.pack9987(listOf(coin("L1", -20.0, near), coin("L2", -5.0, near), coin("W1", 50.0, far)))
        assertEquals(3, M.match9987(refused, M.print9987(look).v, M.key9987("Q"), 5_000L)[0])
        val kept = M.pack9987(listOf(coin("L1", -20.0, near), coin("L2", -5.0, near), coin("W1", 50.0, near)))
        assertNotEquals(3, M.match9987(kept, M.print9987(look).v, M.key9987("Q"), 5_000L)[0])
        // the coin's own earlier trades are not its look-alikes; a close after the decision is not known yet
        assertNotEquals(3, M.match9987(refused, M.print9987(look).v, M.key9987("L1"), 5_000L)[0])
        assertEquals(0, M.match9987(refused, M.print9987(look).v, M.key9987("Q"), 500L)[0])
    }

    @Test fun twoWinningLookAlikesSizeUpInsideTheDepth() {
        val p = M.pack9987(listOf(coin("W1", 60.0, near), coin("W2", 30.0, near), coin("L1", -20.0, far)))
        val m = M.match9987(p, M.print9987(look).v, M.key9987("Q"), 5_000L)
        assertEquals(2, m[0])
        val d = M.decision9987(p, m)
        assertEquals(0.03, M.sized9987(0.02, d, 0.05), 1e-12)
        assertEquals(0.025, M.sized9987(0.02, d, 0.025), 1e-12)
        assertEquals("never below the proposal", 0.02, M.sized9987(0.02, d, 0.01), 1e-12)
        val one = M.pack9987(listOf(coin("W1", 60.0, near), coin("L1", -20.0, far)))
        assertEquals(1, M.match9987(one, M.print9987(look).v, M.key9987("Q"), 5_000L)[0])
        assertEquals(0.02, M.sized9987(0.02, M.decision9987(one, M.match9987(one, M.print9987(look).v, M.key9987("Q"), 5_000L)), 0.05), 0.0)
    }

    @Test fun paperIsKeptButNeverMatched() {
        val p = M.pack9987(listOf(coin("L1", -20.0, near, src = "PAPER"), coin("L2", -5.0, near, src = "PAPER")))
        assertTrue(p.coins.isEmpty())
    }

    @Test fun rustAnswersTheSameAsTheReference() {
        assertTrue(NativeCore9765.loadFileForTest(File("src/main/jniLibs/x86_64/libaate_core.so").absolutePath))
        val rnd = java.util.Random(9987)
        fun v(scale: Double) = if (rnd.nextInt(6) == 0) Double.NaN else (rnd.nextDouble() - 0.4) * scale
        val coins = (0 until 800).map { i ->
            val chart = if (i % 40 == 0) "" else "GREEN 60s=%+.1f%% 5m=%+.1f%% high=%.2f wave9735=%db/%.2f/%.2fSOL".format(java.util.Locale.US,
                v(10.0), v(10.0), 0.8 + rnd.nextDouble() * 0.2, rnd.nextInt(6), rnd.nextDouble() * 3, rnd.nextDouble() * 3)
            Coin9987("MINT${i % 300}", "CORE", "BASE", 0L, M.print9987(chart, v(30.0), v(20.0), v(5.0), v(100.0), v(10.0)), chart, "LIVE",
                closedAtMs = 1_000_000L + (i * 7919L) % 50_000L, netPct = if (i % 9 == 0) Double.NaN else v(60.0))
        }
        val p = M.pack9987(coins)
        for (q in 0 until 2_000) {
            val chart = "GREEN 60s=%+.1f%% 5m=%+.1f%% high=%.2f wave9735=%db/%.2f/%.2fSOL".format(java.util.Locale.US,
                v(10.0), v(10.0), 0.8 + rnd.nextDouble() * 0.2, rnd.nextInt(6), rnd.nextDouble() * 3, rnd.nextDouble() * 3)
            val print = M.print9987(chart, v(30.0), v(20.0), v(5.0), v(100.0), v(10.0)).v
            val key = M.key9987("MINT${rnd.nextInt(400)}")
            val at = 1_000_000L + rnd.nextInt(60_000)
            assertEquals("query $q", M.match9987(p, print, key, at).toList(), M.nativeMatch9987(p, print, key, at)!!.toList())
        }
        for (c in seed.filter { it.chart.isNotBlank() })
            assertEquals(c.name, M.match9987(pack, c.print.v, M.key9987(c.mint), now).toList(), M.nativeMatch9987(pack, c.print.v, M.key9987(c.mint), now)!!.toList())
    }

    @Test fun aCoinSurvivesTheFileAndTheOldBookCarriesOver() {
        val c = coin("ROUND", 42.5, look).copy(peakPct = 61.0, dipBeforePeakPct = -6.5, minutesToPeak = 3.5, exit = "MANUAL", ownersExit = true)
        assertEquals(c, M.decode9987(M.encode9987(c)))
        val old = M.oldBookLine9987("""{"mint":"OLD","lane":"CORE","setup":"BASE","at":1,"age":3.0,"buyers":12,"net":1.5,"share":70,"mins":4,"pos":"P","closed":9,"peak":30,"ret":12.5,"dip":-3}""")!!
        assertTrue(old.closed); assertEquals(12.5, old.netPct, 0.0); assertEquals(70.0 / 25.0, old.print.v[10], 1e-12)
    }

    @Test fun theJournalSeedsFromTheBuyLegsOwnChartRead() {
        val legs = M.buyCharts9987(sequenceOf(
            """{"side":"BUY","mint":"A","callMs":1000,"chart9607":"GREEN 60s=+5.0% 5m=+9.0% tape=40 high=1.00 wave9735=8b/2.00/1.00SOL read 0.3s before the call"}""",
            """{"side":"SELL","mint":"A","callMs":5000,"chart9607":""}""",
            """{"side":"BUY","mint":"A","callMs":90000000,"chart9607":"RED 60s=-5.0% 5m=-9.0%"}"""))
        assertEquals(2, legs["A"]!!.size)
        val chart = M.chartFor9987(legs["A"], 61_000L, 60_000L)
        assertTrue(chart.startsWith("GREEN"))
        val p = M.print9987(chart)
        assertEquals(0.5, p.v[0], 1e-12); assertEquals(0.9, p.v[1], 1e-12); assertEquals(0.0, p.v[2], 1e-12)
        assertEquals("", M.chartFor9987(null, 61_000L, 60_000L))
    }

    @Test fun theMemoryListsItsCoinsAndHandsTheExitsNothingWithoutAMatch() {
        try {
            M.resetForTest9987()
            val print: M.Print9987 = M.print9987(look)
            M.addForTest9987(coin("KEPT", 12.0, look).copy(print = print))
            assertEquals(listOf("KEPT"), M.coins9987().map { it.mint })
            org.junit.Assert.assertNull(M.plan9987("KEPT"))
            assertTrue(M.line9987().contains("winners=1"))
        } finally { M.resetForTest9987() }
    }

    @Test fun theHoldOfAWinnerIsKept() {
        val (dip, toPeak) = M.hold9987(listOf(0L to 0f, 60_000L to -8f, 120_000L to 20f, 180_000L to 70f, 240_000L to -30f))
        assertEquals(-8.0, dip, 1e-9); assertEquals(3.0, toPeak, 1e-9)
    }

    @Test fun wiredAfterProbationAtTheFinalGate() {
        val fdg = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("if (memory9987.refuse) return TicketExec8304.fdgSizeZero8304(lane, memory9987.reason)"))
        assertTrue(fdg.contains("riskSized = com.lifecyclebot.engine.truth.WinnerMemory9987.sized9987(riskSized, memory9987, minOf(depthCap, curveCap))"))
        assertTrue(fdg.indexOf("WinnerMemory9987.decide(ts, lane,") < fdg.indexOf("val laneStake9725 ="))
        assertFalse(fdg.contains("CaseBook9794"))
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/WinnerMemory9987.kt").readText()
        assertTrue(src.contains("StageTrail9806.noteBuy(ts.mint, lane, setup, nowMs)"))
        assertTrue(src.contains("BuyTape9805.saveClose(c.mint, c.lane, c.setup, env.positionId, c.atMs, env.atMs, env.realizedReturnPct, env.mfePct)"))
        assertFalse(File("src/main/kotlin/com/lifecyclebot/engine/truth/CaseBook9794.kt").exists())
        assertFalse(File("../native/aate_core/src/cases.rs").exists())
    }
}
