package com.lifecyclebot.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9134 — every profit rung sale that comes back not applied names the exit door that refused it. */
class Aate9134RungRefusalTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    @After fun clean() { RungRefusal9134.resetForTests9134() }

    @Test fun theRefusingDoorIsNamed() {
        assertEquals("NET_PROFIT", RungRefusal9134.cause9134("NET_PROFIT", "NOT_APPLIED"))
        assertEquals("a door-less refusal keeps the receipt's result", "ALREADY_CLOSED", RungRefusal9134.cause9134(null, "ALREADY_CLOSED"))
        assertEquals("NOT_APPLIED", RungRefusal9134.cause9134("", ""))
        RungRefusal9134.begin9134(); RungRefusal9134.door9134("UNECONOMIC")
        RungRefusal9134.refused9134("AISLOP", "SPIKE_CAPTURE_7943_T1", "NOT_APPLIED", 0L)
        RungRefusal9134.begin9134()
        RungRefusal9134.refused9134("QI", "RUNNER_GRAB_7967_T1", "NOT_APPLIED", 0L)
        val line = RungRefusal9134.statusLine9134()
        assertTrue(line, line.contains("UNECONOMIC=1") && line.contains("NOT_APPLIED=1") && line.contains("AISLOP SPIKE_CAPTURE_7943_T1 UNECONOMIC"))
    }

    @Test fun wired() {
        assertTrue(src("engine/Executor.kt").contains("try { RungRefusal9134.door9134(door) } catch (_: Throwable) {}"))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("if (!receipt9134.applied && !paper) try { RungRefusal9134.refused9134(ts.symbol, reason, receipt9134.authorityResult, refusal9510 = receipt9134.refusal9510) }"))
        assertTrue(bot.indexOf("RungRefusal9134.begin9134()") < bot.indexOf("val receipt9134 = executor.requestPartialSellConfirmed6566"))
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("RungRefusal9134.statusLine9134()"))
    }
}
