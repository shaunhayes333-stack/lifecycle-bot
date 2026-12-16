package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.LiveDiscipline8985
import com.lifecyclebot.engine.truth.LiveEdgeGate7877
import com.lifecyclebot.engine.truth.MicroCapHolders9138
import com.lifecyclebot.engine.truth.PocketFunnel9125
import com.lifecyclebot.engine.truth.ReadyPocket9161
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9177 — the READY pocket is the one the hour measured (off pump.fun, liq >= $8.7k, forecast >= 0, launch age <= 10 min;
 * bank n1,196 +41.0 %), and a coin carrying its proven record is judged on its own live door, priced by its lower bound when
 * the hand-built move is weaker, and not refused on its top-10 / micro-cap holder reads or a 5-minute spike alone.
 */
class Aate9177MeasuredPocketAuthorityTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val coin = "4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLmeta"

    @Before fun reset() { ReadyPocket9161.resetForTests9161() }
    @After fun clean() { ReadyPocket9161.resetForTests9161() }

    @Test fun thePocketIsTheMeasuredOne() {
        assertTrue(PocketFunnel9125.inPocket9177(coin, 8_700.0, 0.0, 0.0))
        assertTrue("v3 no longer decides", PocketFunnel9125.inPocket9177(coin, 30_000.0, 7.0, 40.0))
        assertFalse("pump.fun", PocketFunnel9125.inPocket9177("4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLpump", 30_000.0, 7.0, 40.0))
        assertFalse("past 10 min", PocketFunnel9125.inPocket9177(coin, 30_000.0, 10.5, 40.0))
        assertFalse("thin", PocketFunnel9125.inPocket9177(coin, 8_000.0, 2.0, 40.0))
        assertFalse("negative forecast", PocketFunnel9125.inPocket9177(coin, 30_000.0, 2.0, -1.0))
    }

    @Test fun thePocketsLowerBoundAnswersAWeakerHandBuiltMove() {
        val pocket = CandidateAdmission8136.Evidence8136(ReadyPocket9161.KIND_9161, "MOONSHOT_READY9161", 60, 30.0, 5.0)
        assertEquals(25.0, pocket.lowerPct, 1e-9)
        assertEquals(31.4, CandidateAdmission8136.pocketGross9177(pocket, 12.0, 6.4)!!, 1e-9)
        assertNull("a stronger move stands", CandidateAdmission8136.pocketGross9177(pocket, 40.0, 6.4))
        assertNull("a missing move is the 8965 fallback's", CandidateAdmission8136.pocketGross9177(pocket, Double.NaN, 6.4))
        assertNull("unknown cost", CandidateAdmission8136.pocketGross9177(pocket, 12.0, Double.NaN))
        assertNull("no pocket", CandidateAdmission8136.pocketGross9177(null, 12.0, 6.4))
        assertNull("another kind", CandidateAdmission8136.pocketGross9177(pocket.copy(kind = "LANE_POCKET_8934"), 12.0, 6.4))
        assertNull("a bound at or below zero", CandidateAdmission8136.pocketGross9177(pocket.copy(meanPct = 4.0), 2.0, 6.4))
        assertEquals("a gross record is not costed twice", 25.0,
            CandidateAdmission8136.pocketGross9177(pocket.copy(netOfCost = false), 12.0, 6.4)!!, 1e-9)
    }

    // superseded by V5.0.9185 — the pocket answers no safety door; was: a carried coin answered the top-10 arm
    @Test fun aCarriedCoinAnswersTheTop10ArmButNotTheSingleWallet() {
        assertFalse(ReadyPocket9161.SAFETY_ANSWERED_9185)
        assertFalse(ReadyPocket9161.answersTop10Pure9177(true, null))
        assertFalse(ReadyPocket9161.answersTop10Pure9177(true, "TOP_HOLDER_CONCENTRATION"))
        assertFalse(ReadyPocket9161.answersTop10Pure9177(false, null))
        val now = System.currentTimeMillis()
        assertEquals("not carried: refused", "TOP_HOLDER_CONCENTRATION", ReadyPocket9161.answerHolder9177("TOP_HOLDER_CONCENTRATION", coin, now))
        ReadyPocket9161.carryForTest9177(coin, now)
        assertTrue(ReadyPocket9161.carries9177(coin, now))
        assertEquals("carried: still refused", "TOP_HOLDER_CONCENTRATION", ReadyPocket9161.answerHolder9177("TOP_HOLDER_CONCENTRATION", coin, now))
        assertEquals("hard safety is never answered", "HARD_BLOCK:x", ReadyPocket9161.answerHolder9177("HARD_BLOCK:x", coin, now))
        assertFalse("the carry lapses after 10 min", ReadyPocket9161.carries9177(coin, now + 10L * 60_000L + 1L))
        assertTrue(ReadyPocket9161.statusLine9161().contains("answered9177{-}"))
    }

    @Test fun theTop10RiskTextIsTheSameFact() {
        val needles = listOf("HONEYPOT", "SINGLE HOLDER", "HIGH OWNERSHIP", "TOP 10")
        assertEquals("HIGH OWNERSHIP", PreTradeHardGate.fatalNeedle9177("TOP 10 HOLDERS HIGH OWNERSHIP", needles, false))
        assertNull(PreTradeHardGate.fatalNeedle9177("TOP 10 HOLDERS HIGH OWNERSHIP", needles, true))
        assertEquals("SINGLE HOLDER", PreTradeHardGate.fatalNeedle9177("SINGLE HOLDER OWNERSHIP|TOP 10", needles, true))
        assertEquals("HONEYPOT", PreTradeHardGate.fatalNeedle9177("HONEYPOT", needles, true))
        assertEquals("one wallet over the limit still refuses", "TOP_HOLDER_CONCENTRATION", PreTradeHardGate.holderBlock9019(0.0, 5.0))
        assertNull(PreTradeHardGate.holderBlock9019(0.0, Double.NaN))
    }

    @Test fun microCapHoldersAndTheLiveDoor() {
        val k = ReadyPocket9161.KIND_9161
        // superseded by V5.0.9185 — the concentration door stands for the pocket too; was assertTrue for CONCENTRATED / UNREAD
        assertFalse(MicroCapHolders9138.pocketAnswers9177(k, MicroCapHolders9138.Verdict9138.CONCENTRATED))
        assertFalse(MicroCapHolders9138.pocketAnswers9177(k, MicroCapHolders9138.Verdict9138.UNREAD))
        assertFalse(MicroCapHolders9138.pocketAnswers9177(k, MicroCapHolders9138.Verdict9138.THIN))
        assertFalse(MicroCapHolders9138.pocketAnswers9177("LANE_POCKET_8934", MicroCapHolders9138.Verdict9138.CONCENTRATED))
        assertFalse(MicroCapHolders9138.pocketAnswers9177(null, MicroCapHolders9138.Verdict9138.UNREAD))
        assertTrue(LiveDiscipline8985.ownDoorOnly9177(k))
        assertFalse(LiveDiscipline8985.ownDoorOnly9177("LANE_POCKET_8934"))
        assertFalse(LiveDiscipline8985.ownDoorOnly9177(null))
    }

    @Test fun theFiveMinuteSpikeAloneIsRecorded() {
        // the pure rule is unchanged; the gate reads it without the 5-minute arm
        assertTrue(LiveEdgeGate7877.chasing8065(10.0, 0.5, 150.0))
        assertFalse(LiveEdgeGate7877.chasing8065(10.0, 0.5, Double.NaN))
        assertTrue("near the high after a big run still refuses", LiveEdgeGate7877.chasing8065(90.0, 0.9, Double.NaN))
        val gate = src("engine/truth/LiveEdgeGate7877.kt")
        assertTrue(gate.contains("val spike8065 = chasing8065(runupFromLowPct, currentVsPeak, Double.NaN)"))
        assertTrue(gate.contains("chasingRunner8468(runupFromLowPct, currentVsPeak, Double.NaN)"))
        assertTrue(gate.contains("CHASE_5M_SPIKE_RECORDED_9177_"))
    }

    @Test fun wired() {
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        val pocketAt = adm.indexOf("yield(ReadyPocket9161.evidence9161(ts, lane, edge8874?.predPct, nowMs))")
        assertTrue("the measured pocket is read first", pocketAt > 0 && pocketAt < adm.indexOf("yield(marketPocket9336(lane, ts.lastMcap, PayingCell8723.evidence8723(ts, lane, nowMs)))"))
        // V5.0.9178 — the LP band answer is read inside it
        assertTrue(adm.contains("safetyRefusal = ReadyPocket9161.answerHolder9177(ReadyPocket9161.answerLpBand9178(safety, ts.safety.hardBlockReasons, ts.mint, nowMs), ts.mint, nowMs)"))
        assertTrue("after the market evidence (argument order)", adm.indexOf("safetyRefusal = ReadyPocket9161.answerHolder9177") > adm.indexOf("marketCell8723 = selectMarketEvidence8961(sequence {"))
        val start = adm.indexOf("val pooledPocketShadow9177 = pocketGross9177(market8723, decisionGross, c.costPct)")
        val economics = adm.indexOf("// 4. execution economics", start)
        assertTrue("the shadow estimate is before the economics test", start >= 0 && economics > start)
        val shadow = adm.substring(start, economics)
        assertTrue(shadow.contains("shadowGrossFromReadyPocket9177"))
        assertFalse("pocket data must not replace token gross", Regex("decisionGross\\s*=").containsMatchIn(shadow))
        assertFalse("pocket data must not replace token net", Regex("\\bnet\\s*=").containsMatchIn(shadow))
        assertTrue(adm.substring(economics).contains("entryClears8030(decisionGross, c.costPct, c.costMargin8391)"))
        val door = src("engine/PreTradeHardGate.kt")
        assertTrue(door.contains("ReadyPocket9161.answersTop10_9177(ts.mint, holderBlock9019(0.0, single9019), probing8705())"))
        assertTrue(door.contains("val fatal = fatalNeedle9177(text, fatalNeedles,"))
        assertTrue(src("engine/truth/MicroCapHolders9138.kt").contains("if (pocketAnswers9177(c.marketCell8723?.kind, v)) {"))
        // superseded by V5.0.9179 — the own-door judgment is counted; was "...) fine else judgedKey8985(fine, coarse, nowMs)"
        assertTrue(src("engine/truth/LiveDiscipline8985.kt").contains("if (ownDoorOnly9177(c.marketCell8723?.kind)) fine.also { ownDoor9177.incrementAndGet() } else judgedKey8985(fine, coarse, nowMs)"))
        assertTrue(src("engine/truth/ReadyPocket9161.kt").contains("inPocket9161(mint, d(\"liq\"), d(\"age\"), d(\"pred\"))"))
    }
}
