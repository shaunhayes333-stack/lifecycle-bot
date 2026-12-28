package com.lifecyclebot.network

import com.lifecyclebot.engine.truth.HeardClock9075
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/** V5.0.9726 — Mayhem coins are banned on the program's own mark; coins without the `pump` ending and paired coins are priced from birth. */
class Aate9726PumpEcosystemTest {
    private val recorded = JSONObject(File("src/test/resources/mayhem_marks_9726.json").readText())
    private fun src(name: String) = File("src/main/kotlin/com/lifecyclebot/$name").readText()
    private fun bytes(key: String): ByteArray = java.util.Base64.getDecoder().decode(recorded.getString(key).substring(14))
    private val coin = "79BZeJ1MWJP5s5gdp2L4SRvGZt7yyzSB9Z6gpukGpump"

    @Before fun before() { MayhemMark9726.resetForTest(); LaunchTraded9726.resetForTest() }
    @After fun after() { MayhemMark9726.resetForTest(); LaunchTraded9726.resetForTest() }

    @Test fun recordedMessagesCarryTheProgramsMark() {
        assertEquals(true, MayhemMark9726.tradeMark(bytes("mayhemTrade")))
        assertEquals(false, MayhemMark9726.tradeMark(bytes("cleanTrade")))
        assertEquals(true, ChainLaunchFeed8179.decodeCreateEventLine8840(recorded.getString("mayhemCreate"))!!.mayhem9726)
        assertEquals(false, ChainLaunchFeed8179.decodeCreateEventLine8840(recorded.getString("cleanCreate"))!!.mayhem9726)
    }

    @Test fun anEventThatStatesNoMarkIsNotJudged() {
        val b = bytes("cleanTrade")
        assertNull("older than the field", MayhemMark9726.tradeMark(b.copyOf(250)))
        assertNull(MayhemMark9726.tradeMark(b.copyOf(262)))
        assertNull("neither 0 nor 1", MayhemMark9726.mark(7))
        assertNull(MayhemMark9726.stated(coin)); assertFalse(MayhemMark9726.banned(coin))
    }

    @Test fun aMarkedCoinIsBannedOnceAndLeavesTheWatchlist() {
        val left = ArrayList<String>()
        MayhemMark9726.onBanned = { left.add(it) }
        MayhemMark9726.note(coin, true); MayhemMark9726.note(coin, true)
        assertTrue(MayhemMark9726.banned(coin)); assertEquals(listOf(coin), left)
        assertTrue("its trades are dropped", HeliusCurveTape8354.dropMayhem9726(coin, null))
        assertFalse("a clean coin's are not", HeliusCurveTape8354.dropMayhem9726("11111111111111111111111111111112pump", false))
    }

    @Test fun noRuleLetsAMayhemCoinThrough() {
        val s = src("engine/SpikeCapture7943.kt")
        assertFalse(s.contains("MAYHEM_GOOD_SPECIALIST_PASSED_7979"))
        assertTrue(s.indexOf("MayhemMark9726.banned(ts.mint)) {") in 1 until s.indexOf("when (verdict7947(onChain, implied, since))"))
        val bot = src("engine/BotService.kt")
        assertTrue("paper and live", bot.contains("return cycleExit8869(\"MAYHEM_BANNED_9726\")"))
        assertTrue("a held coin is never taken off", bot.contains("if (GlobalTradeRegistry.isMintHeldAnywhere(mint)) return\n            GlobalTradeRegistry.removeFromWatchlist(mint, \"MAYHEM_BANNED_9726\")"))
    }

    @Test fun aLaunchNobodyTradedWaitsAndALateCopyCannotUndoItsFirstTrade() {
        val t = 1_800_000_000_000L
        LaunchTraded9726.launched(coin, tradedAtBirth = false, nowMs = t)
        assertFalse("a silent trade stream holds nothing back", LaunchTraded9726.untraded(coin, t))
        LaunchTraded9726.traded("other", t)
        assertTrue(LaunchTraded9726.untraded(coin, t + 1_000L))
        assertFalse(LaunchTraded9726.untraded(coin, t + 11_000L))
        LaunchTraded9726.traded(coin, t + 2_000L)
        LaunchTraded9726.launched(coin, tradedAtBirth = false, nowMs = t + 3_000L)
        assertFalse(LaunchTraded9726.untraded(coin, t + 3_000L))
        LaunchTraded9726.launched("bought at birth", tradedAtBirth = true, nowMs = t + 3_000L)
        assertFalse(LaunchTraded9726.untraded("bought at birth", t + 3_000L))
    }

    @Test fun theClockHoldsAnUntradedLaunchAndClosesABannedOne() {
        LaunchTraded9726.launched(coin, tradedAtBirth = false, nowMs = 1L)
        LaunchTraded9726.traded("other", 1_000L)
        assertEquals("the clock asks the trade record", true, HeardClock9075.untradedLaunch9726?.invoke(coin, 1_000L))
        val scheduler = src("engine/truth/HeardClock9075.kt").substringAfter("internal fun sweep9075(")
        val guard = scheduler.indexOf("if (untradedLaunch9726?.invoke(m, nowMs) == true) {")
        assertTrue("hold precedes both first and fallback selection", guard in 0 until scheduler.indexOf("if (!h.attempted9321)"))
        val hold = scheduler.substring(guard).substringAfter('{').substringBefore('}')
            .lineSequence().map { it.substringBefore("//").trim() }.filter { it.isNotEmpty() }.toList()
        assertEquals("record the observation and skip this mint", listOf("h.sawUntraded = true", "continue"), hold)
        val before = HeardClock9075.decidedTotal9075()
        val m = "Mayhem9726ClockTestCoin1111111111111111pump"
        HeardClock9075.heard9075(m, System.currentTimeMillis(), "CREATE")
        assertNotNull(HeardClock9075.strictBudgetRemaining9642(m))
        MayhemMark9726.note(m, true)
        assertNull(HeardClock9075.strictBudgetRemaining9642(m))
        assertEquals("never counted as a decision", before, HeardClock9075.decidedTotal9075())
    }

    @Test fun theProgramsFrameCompletesALaunchFiledWithoutAPrice() {
        assertTrue(PumpFunWS.completes9726(filedUnpriced = true, paired = false, vSol = 31.0, vTokens = 1.0e9))
        assertTrue(PumpFunWS.completes9726(filedUnpriced = false, paired = true, vSol = 31.0, vTokens = 1.0e9))
        assertFalse("already priced", PumpFunWS.completes9726(filedUnpriced = false, paired = false, vSol = 31.0, vTokens = 1.0e9))
        assertFalse("states no price", PumpFunWS.completes9726(filedUnpriced = true, paired = false, vSol = Double.NaN, vTokens = 1.0e9))
        assertTrue(src("network/PumpFunWS.kt").contains("else completeLaunch9726(mint, j)"))
    }

    @Test fun aPairedLaunchStatesItsReservesInSol() {
        val j = JSONObject()
        assertTrue(OwnFeed9723.pairedFrame9726(j, 41.5, 1_000_000_000.0, 7.8, 1_000_000_000.0))
        assertEquals(41.5, j.getDouble("vSolInBondingCurve"), 0.0)
        assertEquals("the real side as stated, not virtual less 30", 7.8, j.getDouble("realSolInCurve9726"), 0.0)
        assertEquals(41.5, j.getDouble("marketCapSol"), 1e-9)
        val none = JSONObject()
        assertFalse("no rate, no price", OwnFeed9723.pairedFrame9726(none, Double.NaN, 1.0e9, 0.0, 1.0e9))
        assertFalse(none.has("vSolInBondingCurve"))
    }

    @Test fun aQuoteAssetInUseIsReReadBeforeItsRateLapses() {
        val t = 1_800_000_000_000L
        val asked = mapOf("fresh" to t, "stale" to t - 1_000L, "older" to t - 60_000L, "unused" to t - 11 * 60_000L)
        assertEquals(listOf("stale", "older"), PumpSwapTape8307.warmDue9726(asked, t) { it == "fresh" })
        assertTrue(PumpSwapTape8307.WARM_AFTER_MS_9726 < 60_000L)
        assertEquals(40, PumpSwapTape8307.warmDue9726((1..90).associate { "q$it" to t }, t) { false }.size)
    }

    @Test fun pairedCoinsTakeTheirOwnTapesPrice() {
        assertFalse(src("engine/truth/FirePrice9217.kt").contains("isPumpMint8658(ts.mint) || com.lifecyclebot.network.QuoteTruth8952.nonSol8952(ts.mint)) false"))
        assertTrue(src("engine/BotService.kt").contains("seedPairedFromTape9726(mint)\n                    seedPriceFromTape9217(mint)"))
    }

    @Test fun theCompilerThreadIsLiftedBeforeAnythingElseRuns() {
        val c = com.lifecyclebot.engine.CompilerPriority9726
        assertEquals(listOf(12), c.compilerThreads9726(listOf(11 to "DefaultDispatch\n", 12 to "Jit thread pool\n", 13 to "HeapTaskDaemon\n")))
        assertTrue("above the workers, below the visible app's main thread", c.NICE_9726 in -9..-1)
        val app = src("AATEApp.kt")
        assertTrue(app.indexOf("CompilerPriority9726.raise9726()") in 1 until app.indexOf("isLabProcess8906(this)) return"))
    }
}
