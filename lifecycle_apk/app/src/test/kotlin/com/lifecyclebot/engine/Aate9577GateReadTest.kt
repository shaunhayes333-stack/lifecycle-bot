package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionHandoff8144.LaneRead8144
import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144
import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144.Trace8144
import com.lifecyclebot.engine.truth.GateRead9577
import com.lifecyclebot.engine.truth.RunnerCapture8017
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9577 (R161) — every runner row keeps the number each gate read, and says `unread` for an input the coin never had.
 * The cases are the rows of the 15 Dec 16:29 report (5.0.9546) that could not answer "what did the gate read".
 */
class Aate9577GateReadTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aLiquidityFloorKeepsItsReadingAndItsFloor() {
        // GAZ +4,086 % / pruple +3,599 %: the row printed LANE_LIQ_BELOW_FLOOR_8140_SH and lost "$7 < $500"
        val r = GateRead9577.reason9577("LANE_LIQ_BELOW_FLOOR_8140_SHITCOIN: \$7 < \$500")
        assertTrue(r, r.endsWith(":\$7<\$500"))
        assertTrue(r, r.startsWith("LANE_LIQ_BELOW_FLOOR_8140_SHITCOIN"))
        val long = GateRead9577.reason9577("LANE_LIQ_BELOW_FLOOR_8140_PROJECT_SNIPER_WITH_A_LONG_TAIL: \$1234567 < \$7654321")
        assertTrue(long, long.endsWith(":\$1234567<\$7654321"))
        assertTrue("the label gives way, never the reading", long.length <= GateRead9577.REASON_MAX_9577)
    }

    @Test fun aMarketCapFloorKeepsItsReading() {
        // AYRI +4,432 %: MCAP_TOO_LOW: $287 < $500 at 113 s old
        assertEquals("MCAP_TOO_LOW:\$287<\$500", GateRead9577.reason9577("MCAP_TOO_LOW: \$287 < \$500"))
    }

    @Test fun aReasonWithoutAReadingKeepsItsLabel() {
        assertEquals("PREIGNITION_FLOW_NOT_PROVEN", GateRead9577.reason9577("PREIGNITION_FLOW_NOT_PROVEN "))
        assertEquals("score_33_below_35_(base=32_w", GateRead9577.reason9577("score_33_below_35_(base=32_with_more_text_after_it"))
        assertEquals("QUALIFIED:liq+3_buy+11_mom-4_and_a_t", GateRead9577.reason9577("QUALIFIED: liq+3 buy+11 mom-4 and a tail"))
        assertFalse("a lane separator never survives inside a reason", GateRead9577.reason9577("A;B: \$1 < \$2").contains(";"))
    }

    @Test fun theRefusingLanesAreNotTheOnesCut() {
        // GAZ's row was cut at 260 characters inside its last, refusing lane (MANIPULATED:N:0:MCAP_TOO_LO)
        val reads = listOf("SHITCOIN", "EXPRESS", "MOONSHOT", "MANIPULATED", "PROJECT_SNIPER", "CORE", "QUALITY", "TREASURY").map {
            LaneRead8144(it, false, 0, "LANE_LIQ_BELOW_FLOOR_8140_$it: \$7 < \$500")
        }
        val natives = GateRead9577.natives9577(reads)
        assertEquals(8, natives.split(";").size)
        assertTrue(natives.length <= GateRead9577.NATIVES_PRINT_MAX_9577)
        assertTrue(natives.split(";").all { it.endsWith(":\$7<\$500") })
    }

    @Test fun anAbsentInputPrintsUnreadNeverZero() {
        // Gzt8az +58,133 %: refused NATIVE_MCAP_TOO_LOW with no price, no liquidity and no market cap on record
        assertEquals("px=unread liq=unread mcap=unread route=none",
            GateRead9577.inputs9577(0.0, 0L, 0.0, 0.0, curve = false, pool = false, atMs = 1_000_000L))
        assertEquals("px=unread liq=unread mcap=unread route=none",
            GateRead9577.inputs9577(Double.NaN, 0L, Double.NaN, Double.NaN, curve = false, pool = false, atMs = 1_000_000L))
        // AYRI: the coin's own reading, shown with the age of the price it rests on
        val own = GateRead9577.inputs9577(0.00000028, 997_000L, 2.0, 287.0, curve = true, pool = false, atMs = 1_000_000L)
        assertEquals("px=2.80e-07@3s liq=\$2 mcap=\$287 route=CURVE", own)
        assertTrue("a price never timed says so", GateRead9577.inputs9577(1.0, 0L, 5.0, 9.0, false, true, 1_000L).startsWith("px=1.00@? "))
    }

    @Test fun aHolderRefusalKeepsTheSharesItRead() {
        // Elves +7,458 % at 5 s old, inu +7,011 % at 2 s: the row kept the label alone
        assertEquals("TOP_HOLDER_CONCENTRATION top10=78.0%/RPC_TOP10@4s oneWallet=6.2%",
            GateRead9577.safety9577("TOP_HOLDER_CONCENTRATION", 78.0, "RPC_TOP10", 4_000L, 6.2))
        assertEquals("TOP_HOLDER_CONCENTRATION top10=unread oneWallet=unread",
            GateRead9577.safety9577("TOP_HOLDER_CONCENTRATION", -1.0, "", -1L, Double.NaN))
        assertEquals("another finding is kept as the check named it", "LP_LOCK_BELOW_REQUIRED_8522",
            GateRead9577.safety9577("LP_LOCK_BELOW_REQUIRED_8522", 78.0, "RPC_TOP10", 4_000L, 6.2))
    }

    @Test fun theRowPrintsTheFirstReadAndSurvivesARestart() {
        val t0 = 1_700_000_000_000L
        val t = Trace8144(
            mint = "GAZ9577pump", symbol = "GAZ", lane = "SHITCOIN", peakPct = 4_086.0, detectedAtMs = t0 + 600_000L,
            firstSeenMs = t0, source = "PUMP_FUN_NEW", birthKind = "UNKNOWN", birthSource = "", birthAgeMs = 0L,
            liquidityUsd = 0.0, nativeAtMs = t0 + 19_000L,
            natives = GateRead9577.natives9577(listOf(LaneRead8144("SHITCOIN", false, 0, "LANE_LIQ_BELOW_FLOOR_8140_SHITCOIN: \$7 < \$500"))),
            qualified = "", setup = "", admission = "", fdgLane = "", fdgVerdict = "", handoff = "",
            refusedBy = "NATIVE_LANE_LIQ_BELOW_FLOOR", downstream = "", markPx = 1.0e-6, windowAtMs = 0L, windowCostPct = Double.NaN,
            windowCostMeasured = false, route = "", held = false,
            safety9114 = GateRead9577.safety9577("TOP_HOLDER_CONCENTRATION", 61.5, "RPC_TOP10", 2_000L, Double.NaN),
            read9577 = GateRead9577.inputs9577(0.0, 0L, 0.0, 0.0, curve = true, pool = false, atMs = t0 + 19_000L),
        )
        val back = AdmissionRunnerTrace8144.fromJson8144(AdmissionRunnerTrace8144.toJson8144(t))
        assertEquals(t.read9577, back.read9577)
        assertEquals(t.safety9114, back.safety9114)
        val l = RunnerCapture8017.coinLine9395(t.mint, t.symbol, t.peakPct, t.lane, "GATE_REFUSED", "NATIVE_LANE_LIQ_BELOW_FLOOR", "", "", back, t0 + 900_000L)
        for (part in listOf("liq=unread", "read9577=[px=unread liq=unread mcap=unread route=CURVE]",
            "natives=[SHITCOIN:N:0:LANE_LIQ_BELOW_FLOOR_8140_SHITCOIN:\$7<\$500]",
            "safety=TOP_HOLDER_CONCENTRATION top10=61.5%/RPC_TOP10@2s oneWallet=unread"))
            assertTrue(part + " in " + l, l.contains(part))
        val old = RunnerCapture8017.coinLine9395(t.mint, t.symbol, t.peakPct, t.lane, "GATE_REFUSED", "", "", "", back.copy(read9577 = ""), t0 + 900_000L)
        assertTrue("a trace written before 9577 says its first read was not kept", old.contains("read9577=[not kept]"))
    }

    @Test fun theTraceRecordsThroughTheOnePlace() {
        val trace = src("engine/truth/AdmissionRunnerTrace8144.kt")
        assertTrue(trace.contains("e.natives = GateRead9577.natives9577(reads)"))
        assertTrue(trace.contains("e.read9577 = firstRead9577(ts, atMs)"))
        assertTrue(trace.contains("e.safety9114 = safetyRead9577(mint, finding9114)"))
        assertFalse("the 28 character cut is gone", trace.contains("it.reason.take(28)"))
        assertFalse("the label-only finding is gone", trace.contains("e.safety9114 = finding9114.take(160)"))
        val row = src("engine/truth/RunnerCapture8017.kt")
        assertFalse("the 260 character cut is gone", row.contains("t.natives.take(260)"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## Every runner row keeps the number its gate read (9577)"))
    }
}
