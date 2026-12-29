package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.LanePlaybook7907 as Book
import com.lifecyclebot.engine.cortex.SetupAuthority8535
import org.junit.Assert.*
import org.junit.Test

class AateMemeEntrySetupsTest {
    private val mint = "FPeKndYjQR4hkcKzut28F1AtG5JiXvfUa7DGKcXtpump"
    private fun frame(age: Double = 2.0, top: Double = 10.0, liq: Double = 25000.0,
                      bp: Double = 63.0, phase: String = "EXPANDING", run: Double = 60.0) =
        Book.F(age, run, 0.85, 15.0, bp, liq, 120000.0, top, 4.0, 5.0, 5.0, 60.0, "", phase,
            tapeCrowd = 44.0, tapeTop3 = 30.0, tapeBuyShare = 63.0, tapeDevSold = 0.0,
            oppSetup = "DIP_RECOVERY", oppPercentile = 0.61, turnover7978 = 4.1, beta7978 = true)
    private fun fire(lane: String, id: String, f: Book.F, run: Boolean) =
        MemeEntrySetups.select(lane, listOf(id), f) { run }

    @Test fun structureUsesCurrentRunAndCannotBeInherited() {
        val f = frame()
        val cases = mapOf("FRESH_DEEP_POOL_8720" to listOf("CYCLIC","TREASURY","PROJECT_SNIPER"),
            "DISTRIBUTED_HOLDERS_8720" to listOf("CASHGEN","TREASURY"),
            "BROAD_DISTRIBUTION" to listOf("SHITCOIN","CYCLIC"))
        for ((id, lanes) in cases) for (lane in lanes) {
            val label = "$lane $id"
            assertTrue(label, Book.matches(lane,f)!!.any { it.id == id })
            assertFalse(label, Book.retired8383(lane,id) || Book.retired8555(lane,id))
            assertFalse(label, SetupAuthority8535.executable8535(id,f))
            assertNull(label, fire(lane,id,f,false))
            val pick = fire(lane,id,f,true)
            assertEquals(label, id, pick?.id)
            assertTrue(label, MemeEntrySetups.confirmedStructure(id,pick))
            assertFalse(label, MemeEntrySetups.confirmedStructure("COPYCAT_BETA",pick))
        }
        assertNull(fire("CYCLIC","FRESH_DEEP_POOL_8720",frame(age=8.0),true))
        assertNull(fire("TREASURY","DISTRIBUTED_HOLDERS_8720",frame(top=18.0),true))
        assertNull(fire("TREASURY","DISTRIBUTED_HOLDERS_8720",frame(liq=9000.0),true))
        assertNull(MemeEntrySetups.select("CYCLIC", listOf("FRESH_DEEP_POOL_8720"), null) { true })
    }

    @Test fun originalLaneTriggersRemainTradableWithoutHistoricalLabels() {
        val named = mapOf("TURNOVER_SPIKE" to "CASHGEN", "COPYCAT_BETA" to "PROJECT_SNIPER",
            "VERIFIED_LAUNCH" to "CASHGEN", "OPP_DIP_RECOVERY" to "DIP_HUNTER",
            "LAUNCH_CONTINUATION" to "TREASURY", "FIRST_PULLBACK_AFTER_RUN" to "EXPRESS",
            "IGNITION_BREAK" to "CASHGEN")
        for ((id,lane) in named) {
            val f = if (id == "IGNITION_BREAK") frame(phase="IGNITION") else frame()
            val label = "$lane $id"
            assertTrue(label, Book.matches(lane,f)!!.any { it.id == id })
            assertFalse(label, Book.retired8383(lane,id) || Book.retired8555(lane,id))
            assertEquals(label, id, fire(lane,id,f,false)?.id)
        }
        assertNull(fire("PROJECT_SNIPER","COPYCAT_BETA",frame(bp=Double.NaN),true))
        assertNull(fire("CASHGEN","TURNOVER_SPIKE",frame(bp=Double.NaN),true))
        assertNull(fire("CASHGEN","NO_TRIGGER",frame(),true))
        assertNull(fire("EXPRESS","UNKNOWN",frame(),true))
        assertNull(fire("EXPRESS","FIRST_PULLBACK_AFTER_RUN",frame(run=15.0),true))
    }

    @Test fun wholeMenuKeepsCrowdTriggerAndARealLaneOwnsEachSetup() {
        val unknown = Double.NaN
        val f = Book.F(2.0, unknown, unknown, unknown, unknown, unknown, 3989.09,
            unknown, unknown, unknown, unknown, unknown, "", "",
            tapeCrowd = 44.0, tapeTop3 = 30.0, tapeBuyShare = 63.0, tapeDevSold = 0.0)
        assertEquals("DEV_HOLDS_CROWD_BUYS", MemeEntrySetups.select("MOONSHOT", f) {
            error("a timed crowd event already fired")
        }?.id)
        assertNull(fire("CRYPTO_MOONSHOT", "DEV_HOLDS_CROWD_BUYS", f, true))
        assertNull(fire("NO_SUCH_LANE", "BROAD_DISTRIBUTION", frame(), true))
    }

    @Test fun onlyTheLiveLaneCanUpdateItsAdmissionDisplay() {
        val setup = "DEV_HOLDS_CROWD_BUYS"
        val time = System.currentTimeMillis()
        fun record(mode: String, at: Long, result: String) =
            MemeEntrySetups.note(mode, "MOONSHOT", mint, setup, result, "test", at)
        record("LIVE", time, "REFUSE")
        record("LIVE", time-1, "ADMIT")
        record("PAPER", time+1, "ADMIT")
        val row = MemeEntrySetups.latest().single { it.lane == "MOONSHOT" }
        assertEquals("REFUSE", row.verdict)
        assertEquals(mint, row.mint)
        assertEquals(setup, row.setup)
    }

    @Test fun originalEventsWinOverStructureAndOtherDesksStaySeparate() {
        assertTrue(MemeEntrySetups.applies(mint,"MOONSHOT"))
        assertFalse(MemeEntrySetups.applies("cg:bitcoin","MOONSHOT"))
        assertFalse(MemeEntrySetups.applies(mint,"CRYPTO_MOONSHOT"))
        val id = "DEV_HOLDS_CROWD_BUYS"
        val list = listOf("FRESH_DEEP_POOL_8720", id, "BROAD_DISTRIBUTION")
        assertEquals(id,MemeEntrySetups.select("MOONSHOT",list,frame()) { error("must not consult a fallback") }?.id)
        assertFalse(MemeEntrySetups.confirmedStructure(id,fire("MOONSHOT",id,frame(),true)))
    }
}
