package com.lifecyclebot.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** V5.0.9133 — a research engine whose record is not armed / proven runs only while charging and the loop keeps up. */
class Aate9133EngineBudgetTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Before fun reset() { EngineBudget9133.resetForTests9133() }
    @After fun clean() { EngineBudget9133.resetForTests9133() }

    @Test fun theRule() {
        assertTrue("armed runs on its schedule", EngineBudget9133.decide9133(armed = true, charging = false, behind = true))
        assertTrue("idle runs while charging and the loop keeps up", EngineBudget9133.decide9133(false, charging = true, behind = false))
        assertFalse("idle, charging but the loop is behind", EngineBudget9133.decide9133(false, charging = true, behind = true))
        assertFalse("idle, on battery", EngineBudget9133.decide9133(false, charging = false, behind = false))
        assertTrue(EngineBudget9133.behind9133(7_418L, "SOFT"))   // 1 Dec 02:30: avgCycle 7.4 s
        assertTrue(EngineBudget9133.behind9133(3_000L, "HARD"))
        assertFalse(EngineBudget9133.behind9133(4_000L, "NORMAL"))
    }

    @Test fun anEngineEarnsItsRunBackTheMomentItArms() {
        var armed = false
        EngineBudget9133.register9133("probe9133") { armed }
        EngineBudget9133.chargingForTest9133 = false; EngineBudget9133.behindForTest9133 = false
        assertFalse(EngineBudget9133.mayRun9133("probe9133"))
        EngineBudget9133.chargingForTest9133 = true
        assertTrue(EngineBudget9133.mayRun9133("probe9133"))
        EngineBudget9133.chargingForTest9133 = false
        armed = true
        assertTrue(EngineBudget9133.mayRun9133("probe9133"))
        assertTrue(EngineBudget9133.statusLine9133().contains("probe9133:ARMED[ran=1 charging=1 skipped=1]"))
        assertTrue("an engine not bound by the rule always runs", EngineBudget9133.mayRun9133("notBound9133"))
    }

    @Test fun theBoundEnginesAndTheirSites() {
        assertEquals(setOf("strategyLab", "catchHead9069", "launchAge9073", "colourShape8807", "baseFamily8754", "smartMoney8756",
            "signalReplay8828", "hlDesk", "xsDesk", "multiChainLane"), EngineBudget9133.boundNames9133())
        val replay = src("engine/truth/LaunchReplay8744.kt")
        assertTrue(replay.contains("if (budget.mayRun9133(\"baseFamily8754\")) try { BaseFamily8754.evaluate8754(set, solUsd, cost, need) }"))
        assertTrue(replay.contains("if (budget.mayRun9133(\"smartMoney8756\")) try { SmartMoney8756.evaluate8756(set, walletNames, cost, need) }"))
        assertTrue(replay.contains("if (budget.mayRun9133(\"signalReplay8828\")) try { SignalReplay8828.evaluate8828(set, solUsd, cost, need) }"))
        assertTrue("the armed runner model is not budgeted", replay.contains("                    try { RunnerModel8861.evaluate8861(cost, need, nowMs) }"))
        assertTrue("nor the lane exit grade", replay.contains("                    try { LaneExitGrade8888.evaluate8888("))
        assertTrue(src("engine/lab/StrategyLab8755.kt").contains("EngineBudget9133.mayRun9133(\"strategyLab\")"))
        assertTrue(src("engine/truth/CatchHead9069.kt").contains("EngineBudget9133.mayRun9133(\"catchHead9069\")"))
        val hl = src("hyperliquid/HlDesk.kt")
        assertTrue("live risk still runs on a held desk", hl.contains("if (now - riskAt >= RISK_EVERY_MS) { riskAt = now; liveRisk(now, today) }\n            status = \"held: engineBudget9133"))
        // V5.0.9842 (R301) — both desks arm only by running: they are live learners, held back by HARD / CRITICAL memory only
        assertTrue(EngineBudget9133.LIVE_LEARNERS_9171.containsAll(setOf("xsDesk", "hlDesk")))
        val xs = src("xstocks/XsDesk.kt")
        assertTrue("live risk runs before the budget", xs.indexOf("serviceLiveRisk8957()\n        // V5.0.9133") > 0)
        assertTrue(src("perps/crypto/MultiChainMemeLane7962.kt").contains("if (now - idleChainCheckMs9133 >= 30L * 60_000L) { idleChainCheckMs9133 = now; refreshChains(now) }"))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("EngineBudget9133.statusLine9133()"))
    }
}
