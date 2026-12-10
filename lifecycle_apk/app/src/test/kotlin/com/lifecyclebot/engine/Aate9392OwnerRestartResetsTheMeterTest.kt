package com.lifecyclebot.engine

import com.lifecyclebot.network.DataBudget9369
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9392 — the owner's Stop then Start begins the day's data count and the report's meters again; other restarts do not. */
class Aate9392OwnerRestartResetsTheMeterTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun onlyTheOwnersStopArmsTheReset() {
        val b = src("engine/BotService.kt")
        val stop = b.indexOf("val operatorStop7928 = explicitLiquidationStop7433 || source == \"ui_stop_button\"")
        assertTrue(stop > 0 && b.indexOf("if (operatorStop7928) try { com.lifecyclebot.network.DataBudget9369.noteOwnerStop9392() }") in stop until stop + 400)
        val start = b.indexOf("    fun startBot() {")
        assertTrue(b.indexOf("com.lifecyclebot.network.DataBudget9369.ownerRestart9392()") in start until start + 300)
    }

    @Test fun theResetBeginsEveryMeter() {
        val d = src("network/DataBudget9369.kt")
        assertTrue(d.contains("used = 0L; lastRaw = raw(); offBytes9389 = 0L"))
        assertTrue(d.contains("try { NetBytes9368.reset9392() }") && d.contains("try { WireSockets9391.reset9392() }"))
        DataBudget9369.ownerRestart9392()   // no owner stop noted: nothing to reset, never throws
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9392."))
    }
}
