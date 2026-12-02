package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.ReadyPocket9161
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9161 — a READY meme coin in the measured pocket (liq >= $8.7k, V3 >= 35, forecast >= +2.1 %) carries its lane's
 * pocket record as admission evidence once that record is proven on the device's own labels (1 Dec: n511 +34.0 % at 15 min,
 * first decision per coin n253 +20.5 % at the hour; live pocket9125 seen 21 -> executed 0).
 */
class Aate9161ReadyPocketTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    // superseded by V5.0.9177 — the pocket is off pump.fun (PocketFunnel9125.inPocket9177); was "4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLpump"
    private val mint = "4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLmeta"

    @Before fun reset() { ReadyPocket9161.resetForTests9161() }
    @After fun clean() { ReadyPocket9161.resetForTests9161() }

    @Test fun thePocket() {
        // superseded by V5.0.9177 — (mint, liq, launch age min, forecast): off pump.fun, liq >= 8.7k, age <= 10, forecast >= 0
        assertTrue(ReadyPocket9161.inPocket9161(mint, 8_700.0, 10.0, 0.0))
        assertFalse(ReadyPocket9161.inPocket9161(mint, 8_699.0, 5.0, 20.0))
        assertFalse("past 10 minutes", ReadyPocket9161.inPocket9161(mint, 20_000.0, 10.1, 20.0))
        assertFalse("an unknown age", ReadyPocket9161.inPocket9161(mint, 20_000.0, Double.NaN, 20.0))
        assertFalse("a negative forecast", ReadyPocket9161.inPocket9161(mint, 20_000.0, 3.0, -0.1))
        assertFalse("a pump.fun coin", ReadyPocket9161.inPocket9161("4tE4fQb2C4pFRG4H3SrfjKY3kUkEWUqN5GETbrrLpump", 20_000.0, 3.0, 20.0))
        assertFalse("an EVM desk coin", ReadyPocket9161.inPocket9161("bsc|0xabc", 20_000.0, 3.0, 5.0))
        assertEquals("MOONSHOT_READY9161", ReadyPocket9161.key9161("moonshot"))
        assertNull("not a meme lane", ReadyPocket9161.key9161("CRYPTO_MOONSHOT"))
    }

    @Test fun aLaneAdmitsOnlyOnceItsOwnRecordIsProven() {
        // 29 labels: not yet a record
        for (i in 0 until 29) ReadyPocket9161.addForTest9161("m$i", "EXPRESS", 1_000_000L + i * 1_000L, if (i % 3 == 0) -10.0 else 40.0)
        assertNull(ReadyPocket9161.evidenceOf9161("EXPRESS_READY9161", ReadyPocket9161.recordForTest9161("EXPRESS")))
        for (i in 29 until 60) ReadyPocket9161.addForTest9161("m$i", "EXPRESS", 1_000_000L + i * 1_000L, if (i % 3 == 0) -10.0 else 40.0)
        val e = ReadyPocket9161.evidenceOf9161("EXPRESS_READY9161", ReadyPocket9161.recordForTest9161("EXPRESS"))
        assertNotNull(e)
        assertEquals(ReadyPocket9161.KIND_9161, e!!.kind)
        assertTrue(e.meanPct > 20.0 && e.n >= 30)
        // a lane whose pocket loses never admits
        for (i in 0 until 60) ReadyPocket9161.addForTest9161("x$i", "SHITCOIN", 1_000_000L + i * 1_000L, if (i % 3 == 0) 5.0 else -12.0)
        assertNull(ReadyPocket9161.evidenceOf9161("SHITCOIN_READY9161", ReadyPocket9161.recordForTest9161("SHITCOIN")))
        // the same coin within 15 min is one label
        val before = ReadyPocket9161.recordForTest9161("EXPRESS")!![0]
        ReadyPocket9161.addForTest9161("m59", "EXPRESS", 1_000_000L + 59 * 1_000L + 60_000L, 40.0)
        assertEquals(before, ReadyPocket9161.recordForTest9161("EXPRESS")!![0], 0.0)
    }

    @Test fun theSeedFilesOnlyReadyPocketRows() {
        // superseded by V5.0.9177 — the row's launch age ("age", minutes) decides, not its v3
        fun row(admitted: Boolean, liq: Double, t: Long) = JSONObject().put("t", t).put("mint", mint).put("lane", "MOONSHOT")
            .put("liq", liq).put("age", 4.0).put("pred", 4.0).put("admitted", admitted).put("net", 30.0)
        ReadyPocket9161.seedRow8863(row(false, 20_000.0, 1L))
        assertNull("not READY", ReadyPocket9161.recordForTest9161("MOONSHOT"))
        ReadyPocket9161.seedRow8863(row(true, 5_000.0, 2L))
        assertNull("outside the pocket", ReadyPocket9161.recordForTest9161("MOONSHOT"))
        ReadyPocket9161.seedRow8863(row(true, 20_000.0, 3L))
        // superseded by V5.0.9203 — a dataset row carries no mark count, so nothing is seeded; was n1 / "MOONSHOT=n1/+30.0%"
        assertNull("a seed row never files", ReadyPocket9161.recordForTest9161("MOONSHOT"))
        assertTrue(ReadyPocket9161.statusLine9161().contains("seedSkipped9203="))
    }

    @Test fun itIsWiredLikeTheOtherProvenPockets() {
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(adm.contains("yield(ReadyPocket9161.evidence9161(ts, lane, edge8874?.predPct, nowMs))"))
        assertTrue(CandidateAdmission8136.POCKET_KINDS_8971.contains(ReadyPocket9161.KIND_9161))
        assertTrue(LaneAuthority8577.answersPriors8874(ReadyPocket9161.KIND_9161))
        assertTrue(adm.contains("ReadyPocket9161.noteAdmission9161(it.terminal.name, it.reason)"))
        val edge = src("engine/truth/EdgeModel8537.kt")
        // superseded by V5.0.9177 — the learner files the launch age; was "... s.raw.liq, s.raw.v3, s.pred ..."
        assertTrue(edge.contains("ReadyPocket9161.learn9161(s.mint, s.raw.lane, s.raw.liq, s.raw.ageMin, s.pred, s.admitted, netPct, s.atMs)"))
        val replay = src("engine/truth/DatasetReplay8863.kt")
        assertTrue(replay.contains("{ o -> ReadyPocket9161.seedRow8863(o) }"))
        assertTrue(replay.contains("ReadyPocket9161.readSeed9043(input)") && replay.contains("ReadyPocket9161.writeSeed9043(out)") &&
            replay.contains("ReadyPocket9161.clearSeed9043()"))
        // superseded by V5.0.9176 — a seventh ledger (RepeatReady9176) joined the policy; was ";ledgers=9161\""
        // superseded by V5.0.9177 — the READY pocket is re-seeded on its measured definition; was ";ledgers=9161,9176\""
        // superseded by V5.0.9203 — the seeded record is dropped once; was ";ledgers=9177,9176\""
        assertTrue("an older checkpoint without this ledger is rebuilt", replay.contains(";ledgers=9177,9176;readyPocket=9203"))   // V5.0.9204 — the policy continues (;paysSeen=9204)
        assertTrue(src("engine/DiagnosisBrief8438.kt").contains("ReadyPocket9161.statusLine9161()"))
    }
}
