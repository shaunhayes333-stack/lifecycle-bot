package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9236 — 01:35 report: RUNNER_HUNTER_9230 evidence COINS=7 REFUSE=7, why{MICRO_CAP_HOLDERS_9138=6}. The picks were
 * trained and graded on the launch tape's own holder facts (LaunchFacts8840 top1), not the provider's top-10 read.
 * Walk-forward picks, 20 s fill: largest wallet >= 10 % n15 -23.7 %, < 10 % n357 +16.5 %, top-5 19 %+ n14 negative.
 * A live pick is now read as a launch fire (PreTradeHardGate.launchSingleRead9219): one unnamed wallet at 10 %+ refuses,
 * the top-10 arm and the holder-data wait do not apply; thin liquidity still refuses (MicroCapHolders9138).
 */
class Aate9236RunnerPickHolderReadTest {
    @Test fun aPickIsReadAsALaunch() {
        val g = File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        val i = g.indexOf("internal fun launchSingleRead9219(mint: String, nowMs: Long): Double? {")
        val j = g.indexOf("return singleHolderPct9019(mint).takeIf", i)
        assertTrue(i > 0 && j > i)
        assertTrue(g.substring(i, j).contains("if (!firing) return null"))
        assertTrue(g.substring(i, j).contains("if (!singleJudged9020(witnessed.top1Pct, witnessed.top1UnnamedPct).isFinite()) return null"))
        assertTrue(g.substring(i, j).contains("com.lifecyclebot.engine.truth.RunnerHunter9230.earnedFire9727(mint, nowMs)"))
        assertTrue(PreTradeHardGate.launchHolderBlock9219(12.0) == "TOP_HOLDER_CONCENTRATION")
        assertTrue(PreTradeHardGate.launchHolderBlock9219(6.0) == null)
    }

    @Test fun aPickWithNoTapeReadIsAnsweredByTheChainReadOrTheGenericRule9349() {
        val g = File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        assertTrue(g.contains("?: return pickChainSingle9349(mint, nowMs)"))
        val i = g.indexOf("internal fun pickChainSingle9349(mint: String, nowMs: Long): Double? {")
        val body = g.substring(i, g.indexOf("\n    }", i))
        assertTrue("only a live pick", body.contains("RunnerHunter9230.earnedFire9727(mint, nowMs)") && body.contains("return null"))
        assertTrue("only a fresh complete chain read", body.contains("OnChainHolderConcentration7379.peek8522(mint, SAFETY_FRESH_MS, nowMs)?.top1UnnamedPct"))
        assertTrue("a coin that is not a live pick has no such read", PreTradeHardGate.pickChainSingle9349("NotAPick1111111111111111111111111111111pump", System.currentTimeMillis()) == null)
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 341. A runner pick's holders are read as a launch's (9236)"))
    }
}
