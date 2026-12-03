package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.FirePrice9217
import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9223 — 3 Dec 14:36 on 5.0.9220: FDG/DATA_INCOMPLETE_DEFER_8136 307; deferCause8700 MOONSHOT|FALLING_HOUR=460,
 * MOONSHOT|MOVE_UNREAD=458, SHITCOIN|FALLING_HOUR=162, MOONSHOT|PRICE_STALE=135, EXPRESS|PRICE_STALE=72,
 * SHITCOIN|MOVE_UNREAD=64, SHITCOIN|PRICE_STALE=58. Two of the three are not fetches at all: an unread move is a setup with
 * no expected-move record and the falling hour waits for the hour to turn, so both came back every cycle.
 */
class Aate9223MissingDataIsAnsweredTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun stat(n: Int, mean: Double, se: Double) = ForwardReturnLabeler7731.CellStat("STAGE|MOONSHOT|BASE_START", n, mean, 0.2, 0.19, se, 0)

    @Test fun aRolePickIsPricedByTheLowerBoundOfItsLanesOwnStageRecord() {
        assertEquals(14.9 - 2 * 1.8, CandidateAdmission8136.roleLower9223("MOONSHOT", "BASE_START", stat(1173, 14.9, 1.8))!!, 1e-9)
        assertNull("not proven", CandidateAdmission8136.roleLower9223("MOONSHOT", "BASE_START", stat(1173, 3.0, 1.6)))
        assertNull("too few", CandidateAdmission8136.roleLower9223("MOONSHOT", "BASE_START", stat(59, 20.0, 1.0)))
        assertNull("a danger stage", CandidateAdmission8136.roleLower9223("MOONSHOT", "DUMPING", stat(1300, 20.0, 1.0)))
        assertNull("no record", CandidateAdmission8136.roleLower9223("MOONSHOT", "BASE_START", null))
        val a = src("engine/truth/CandidateAdmission8136.kt")
        val role = a.indexOf("var grossFromRole9223 = false")
        val falling = a.indexOf("if ((!decisionGross.isFinite() || grossFromModel8868 || grossFromCell8965 || grossFromRole9223) && moveWaitChosen8418")
        assertTrue("priced before the falling hour is read", role in 1 until falling)
        assertTrue("the proven-losing hour still refuses first", a.indexOf("return done(Terminal8136.REFUSE, FALLING_HOUR_PROVEN_LOSING_8418, true, chosen)") in falling until
            a.indexOf("roleStageProven9223"))
        assertTrue(a.contains("if (!decisionGross.isFinite() && !c.expectedGrossPct.isFinite() && c.live && specialistQualified8539(c) &&"))
    }

    @Test fun aPumpCoinsCandidateIsBuiltOnItsNewestTapePrint() {
        assertTrue(FirePrice9217.newerPrint9223(2_000L, 1_000L))
        assertTrue("nothing written yet", FirePrice9217.newerPrint9223(2_000L, 0L))
        assertFalse(FirePrice9217.newerPrint9223(1_000L, 1_000L))
        assertFalse(FirePrice9217.newerPrint9223(900L, 1_000L))
        assertFalse(FirePrice9217.newerPrint9223(0L, 0L))
        assertTrue(FirePrice9217.tapeRefreshedCount9223() >= 0L)
        val a = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(a.indexOf("FirePrice9217.refreshFromTape9223(ts, nowMs)") in 1 until a.indexOf("val inputPrice9067 = ts.lastPrice"))
    }

    @Test fun theDataMapCarriesTheChange() {
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 329. The waits that were not missing data (9223)"))
    }
}
