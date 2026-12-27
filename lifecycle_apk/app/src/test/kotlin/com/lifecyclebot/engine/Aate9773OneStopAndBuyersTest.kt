package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144
import com.lifecyclebot.engine.truth.ChartTurn9727
import com.lifecyclebot.engine.truth.EntryZone9627
import com.lifecyclebot.engine.truth.HeardClock9075
import com.lifecyclebot.engine.truth.RunnerCapture8017
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9773 — three coins of the owner's 5.0.9771 report (28 Dec 05:00): FT's stop held by the launch window, 4mHwer refused
 * 25 times on a launch-buyer check before its trades were read, and G7zPcj's data wait that named no fact. Plus the heard clock
 * coin by coin.
 */
class Aate9773OneStopAndBuyersTest {
    private val src = "src/main/kotlin/com/lifecyclebot/engine"

    // ── FT (3iJ4r3mUTdQhBXyoRg3zZfiTyEBhJyVGRwDGQUx91oFS) ──

    @Test fun ftsStopThatCoinExitOwnsPassesTheLaunchWindowAtBothDoors() {
        val ex = File("$src/Executor.kt").readText()
        val core = ex.substringAfter("private fun requestSellCore7948(").substringBefore("// V5.0.7768")
        val own = core.indexOf("CoinExit9452.stopOwned9773(ts, reason)")
        assertTrue("the owned stop is read first", own in 1 until core.indexOf("LaunchWindow8379.defer8379(ts, reason)"))
        assertTrue(core.contains("if (!own9452 && try { LaunchWindow8379.defer8379(ts, reason) }"))
        val low = ex.substringAfter("private fun doSellCore9510(").substringBefore("val paperCloseAuthorityActive")
        assertTrue(low.indexOf("CoinExit9452.stopOwned9773(ts, reason)") in 1 until low.indexOf("LaunchWindow8379.defer8379(ts, reason)"))
        assertTrue(low.contains("if (!own9773 && try { LaunchWindow8379.defer8379(ts, reason) }"))
        assertFalse("the window no longer reads the bare own-reason test", low.contains("!CoinExit9452.ownReason9452(reason) && try { LaunchWindow8379"))
    }

    @Test fun onlyAStopCoinExitOwnsCountsAsOwned() {
        val ts = TokenState(mint = "3iJ4r3mUTdQhBXyoRg3zZfiTyEBhJyVGRwDGQUx91oFS", symbol = "FT")
        assertTrue(CoinExit9452.stopOwned9773(ts, "COINEXIT_9452_HARD_STOP_R15_-17PCT"))
        assertFalse("no open lot, no latch: the scheduler's stop is not handed on", CoinExit9452.stopOwned9773(ts, "PROTECTIVE_EXIT_STOP_LOSS_6450_RISKCLOCK"))
        assertFalse(CoinExit9452.stopOwned9773(ts, "DEAD_MONEY_CULL"))
        val code = File("$src/CoinExit9452.kt").readText()
        assertTrue(code.contains("fun stopOwned9773(ts: TokenState, reason: String): Boolean = ownReason9452(reason) || hasOwnedProtectiveStop(ts, reason)"))
    }

    // ── 4mHwer (4mHwerHbBhJQPhuFR4cRoaZ9FJLWW6tNnALn2aKopump) ──

    private fun coin(mint: String, cap: Double) = TokenState(mint = mint, symbol = "4mHwer", lastMcap = cap, lastLiquidityUsd = 1_006.0)

    @Test fun theZoneDoorAsksNoBuyers() {
        // 242 min old, $4.1k, nobody heard: refused 25 times at this door before.
        val ts = coin("4mHwerHbBhJQPhuFR4cRoaZ9FJLWW6tNnALn2aKopump", 4_097.0)
        assertNull(EntryZone9627.refusalFor9627(ts, "SHITCOIN"))
        assertEquals("ENTRY_ZONE_PUMP_LAUNCH_BELOW_FLOOR_9673", EntryZone9627.refusalFor9627(coin("Zone9773AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump", 1_500.0), "SHITCOIN"))
    }

    @Test fun pastItsLaunchHourTheCoinsOwnTradesDecideNotTheLaunchBuyers() {
        val old = EntryZone9627.launchHour9773
        try {
            EntryZone9627.launchHour9773 = { _, _ -> false }
            assertNull("4mHwer at 242 min: R243 reads its trades", EntryZone9627.beforeSigning(coin("4mHwerHbBhJQPhuFR4cRoaZ9FJLWW6tNnALn2aKopump", 4_097.0), 1_798_397_765_000L))
            EntryZone9627.launchHour9773 = { _, _ -> true }
            val launch = "Ltch9773AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"
            val why = EntryZone9627.beforeSigning(coin(launch, 4_097.0), 1_798_397_765_000L)
            assertEquals("a launch nobody heard still waits for its buyers", "ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE", why)
            assertTrue("and its buyers wake it", ChartTurn9727.answerable(why))
            assertTrue(ChartTurn9727.answerable("ENTRY_ZONE_WAIT_FOR_DISTINCT_BUYERS:2"))
            assertNull("at \$10k a launch is past the buyer check", EntryZone9627.beforeSigning(coin(launch, 10_000.0), 1_798_397_765_000L))
        } finally { EntryZone9627.launchHour9773 = old; ChartTurn9727.admitted("Ltch9773AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump") }
        assertFalse(ChartTurn9727.answerable("DATA_INCOMPLETE_DEFER_8136"))
    }

    // ── G7zPcj (G7zPcjd8RyuPEafvGsEr716UjxA4HPgUJ3xN692THARD) ──

    @Test fun aDataWaitNamesItsFacts() {
        val a = AdmissionRunnerTrace8144
        assertEquals("SHITCOIN:DATA_INCOMPLETE_DEFER_8136:economics,price", a.waitedFor9773("shitcoin", "DATA_INCOMPLETE_DEFER_8136", listOf("economics", " price", "price")))
        assertEquals("CORE:DATA_INCOMPLETE_DEFER_8136:unnamed", a.waitedFor9773("CORE", "DATA_INCOMPLETE_DEFER_8136", emptyList()))
        val t = AdmissionRunnerTrace8144.Trace8144("G7zPcjd8RyuPEafvGsEr716UjxA4HPgUJ3xN692THARD", "HARD", "CORE", 663.0, 1L, 1L, "",
            "KNOWN", "", 3_260_000L, 3_148.0, 1L, "SHITCOIN:Y:73:QUALIFIED", "SHITCOIN,EXPRESS", "GRADUATION_APPROACH",
            "", "SHITCOIN", "REFUSED:DATA_INCOMPLETE_DEFER_8136", "", "", "", 1.26e-5, 0L, Double.NaN, false, "", false,
            binding = "DATA_INCOMPLETE_DEFER_8136", waitedFor9773 = "SHITCOIN:DATA_INCOMPLETE_DEFER_8136:proof:RUGCHECK")
        val back = AdmissionRunnerTrace8144.fromJson8144(AdmissionRunnerTrace8144.toJson8144(t))
        assertEquals(t.waitedFor9773, back.waitedFor9773)
        val l = RunnerCapture8017.coinLine9395(t.mint, t.symbol, t.peakPct, t.lane, "DATA_DEFER", "DATA_INCOMPLETE_DEFER_8136", "", "", back, 10_000L)
        assertTrue(l, l.contains("waitedFor=[SHITCOIN:DATA_INCOMPLETE_DEFER_8136:proof:RUGCHECK]"))
        val old = RunnerCapture8017.coinLine9395(t.mint, t.symbol, t.peakPct, t.lane, "DATA_DEFER", "", "", "", back.copy(waitedFor9773 = ""), 10_000L)
        assertTrue("a trace from before 9773 says it kept none", old.contains("waitedFor=[-]"))
        val adm = File("$src/truth/CandidateAdmission8136.kt").readText()
        assertTrue(adm.contains("missing9773 = if (d.terminal == Terminal8136.DEFER_DATA) missingOf8144(d) else emptyList()"))
    }

    // ── heard -> decision, coin by coin ──

    @Test fun eachSlowCoinIsListedWithWhatItsHandoffsEndedOn() {
        val c = HeardClock9075
        val now = 1_798_398_014_000L
        val rows = listOf(
            HeardClock9075.Slow9773("SlowA", "PRINT", now - 300_000L, 244_000L, 2, "PROBATION_WATCHED_9764", 2),
            HeardClock9075.Slow9773("SlowB", "CREATE", now - 700_000L, HeardClock9075.NEVER_9075, 1, "NO_PRICE", 1),
            HeardClock9075.Slow9773("SlowC", "WATCHLIST", now - 10_000L, 6_000L, 1, "-", 0))
        val lines = c.slowLines9773(rows, 2, now, waiting = false)
        assertEquals(2, lines.size)
        assertTrue("never sorts first", lines[0].startsWith("SlowB src=CREATE decidedAfter=never heardAgo=700s handoffs=1 endedWithoutPass=1 lastEnd=NO_PRICE"))
        assertTrue(lines[1].contains("SlowA src=PRINT decidedAfter=244.0s") && lines[1].contains("lastEnd=PROBATION_WATCHED_9764"))
        c.resetForTest9075()
        try {
            c.decided9075("SlowDecided9773AAAAAAAAAAAAAAAAAAAAAAAAAAAA", now, now - 30_000L)
            val per = c.perCoin9773(now + 1_000L)
            assertTrue(per.joinToString("\n"), per.any { it.contains("SlowDecided9773AAAAAAAAAAAAAAAAAAAAAAAAAAAA src=WATCHLIST decidedAfter=30.0s") })
            assertTrue(per.any { it.startsWith("longest waiting now (§9773, 0 open past 5 s)") })
        } finally { c.resetForTest9075() }
        val path = File("$src/TradePath9074.kt").readText()
        assertTrue(path.indexOf("clock.perCoin9773(nowMs)") in 1 until path.indexOf("WalletSpend9514.line9514()"))
    }
}
