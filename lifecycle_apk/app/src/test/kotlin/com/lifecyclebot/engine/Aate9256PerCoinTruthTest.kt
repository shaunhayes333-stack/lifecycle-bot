package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.EdgeTruth9248
import com.lifecyclebot.engine.truth.LaneAuthority8577
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import com.lifecyclebot.engine.truth.PerCoinTruth9256.Grade9256
import com.lifecyclebot.engine.truth.PerTokenRank9144
import com.lifecyclebot.engine.truth.RepeatReady9176
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9256 — owner, 4 Dec 18:40: "fix where you built code on aggregate data instead of per coin grading". Every refusal
 * resting on a pooled record binds only once the coins it refused did worse on their own prints than the admitted coins.
 */
class Aate9256PerCoinTruthTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val mint = "7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr"   // 44 characters: a mint the grader files

    @Test fun recordDoorsAreTheOnesThatRestOnAPooledRecord() {
        for (d in listOf("SETUP_RECORD_LOSING_8136", "TIMING_ADVERSE_8136", "CELL_PROVEN_LOSING_8136", "SHEET_AVOID_8323",
                RepeatReady9176.REASON_9176, CandidateAdmission8136.FALLING_HOUR_PROVEN_LOSING_8418, LaneAuthority8577.LIVE_STAGE_LOSES_8626,
                LaneAuthority8577.LIVE_SETUP_LOSES_8714, LaneAuthority8577.LIVE_ORIGIN_COHORT_LOSES_8703, "PER_TOKEN_CAP_BAND_LOSES_9226",
                PerTokenRank9144.REFUSE_WEAK_9144, LaneAuthority8577.ROLE_NOT_STRONG_9225))
            assertEquals(d, PerCoinTruth9256.door9256(d))
        assertEquals("a gate's prefixed reason is the same door", LaneAuthority8577.LIVE_STAGE_LOSES_8626,
            PerCoinTruth9256.door9256("CANDIDATE_ADMISSION_8136_LIVE_STAGE_LOSES_8626"))
        for (keep in listOf("SAFETY_REFUSED_8136", "STRUCTURAL_RISK_8136", "EXECUTION_ECONOMICS_8136", "MEME_BUYS_THE_HIGH_8582",
                "DATA_INCOMPLETE_DEFER_8136", "LIVE_DOOR_PROVEN_LOSING_8985", "PRETRADE_HARD_BLOCK_LP_UNLOCKED", "BIG_LOSER_8130", null, ""))
            assertNull("$keep is not a record door", PerCoinTruth9256.door9256(keep))
    }

    @Test fun aDoorBindsOnlyWhenTheCoinsItRefusedDidWorse() {
        fun side(n: Int, mean: Double, sd: Double) = EdgeTruth9248.Side9248().also { s ->
            repeat(n) { i -> s.add(mean + if (i % 2 == 0) sd else -sd) } }
        assertEquals(Grade9256.UNGRADED, PerCoinTruth9256.grade9256(side(199, -10.0, 5.0), side(500, 5.0, 5.0)))
        assertEquals(Grade9256.SEPARATES, PerCoinTruth9256.grade9256(side(300, -10.0, 5.0), side(300, 5.0, 5.0)))
        assertEquals("refused coins doing as well as admitted ones", Grade9256.DOES_NOT_SEPARATE,
            PerCoinTruth9256.grade9256(side(300, 1.0, 50.0), side(300, 0.3, 50.0)))
        assertEquals("the measured stack (refused did better)", Grade9256.DOES_NOT_SEPARATE,
            PerCoinTruth9256.grade9256(EdgeTruth9248.Side9248(25_426L, 20_502.7, 264_027_472.9), EdgeTruth9248.Side9248(4_416L, 1_292.3, 20_063_470.9)))
    }

    @Test fun eachCoinIsGradedOnItsOwnPrints() {
        PerCoinTruth9256.resetForTest9256()
        try {
            val t0 = 1_800_000_000_000L
            PerCoinTruth9256.noteForTest9256(mint, "SETUP_RECORD_LOSING_8136", t0)
            PerCoinTruth9256.noteForTest9256(mint, "SETUP_RECORD_LOSING_8136", t0 + 60_000L)   // deduped inside 10 min
            val prints = listOf(t0 + 6_000L to 1.0, t0 + 60_000L to 2.0, t0 + 120_000L to 1.6)
            PerCoinTruth9256.gradeDue9256(t0 + 10 * 60_000L) { _, _, _ -> prints }
            assertEquals("not due before its horizon", 0L, PerCoinTruth9256.sideForTest9256("SETUP_RECORD_LOSING_8136").n)
            PerCoinTruth9256.gradeDue9256(t0 + 60 * 60_000L) { _, _, _ -> prints }
            val s = PerCoinTruth9256.sideForTest9256("SETUP_RECORD_LOSING_8136")
            assertEquals(1L, s.n)
            assertEquals("+100 %, then the print through the trail (15 % off the high) fills at +60 %, less 3 % cost", 57.0, s.mean(), 1e-9)
        } finally { PerCoinTruth9256.resetForTest9256() }
    }

    @Test fun aTestProcessKeepsEveryDoorsAuthority() {
        assertTrue(PerCoinTruth9256.binds9256("SETUP_RECORD_LOSING_8136", mint, "SHITCOIN"))
        assertTrue(PerCoinTruth9256.binds9256("SAFETY_REFUSED_8136", mint, "SHITCOIN"))
    }

    @Test fun wired() {
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        assertTrue(adm.contains("verifiedRecordDoor8650(d) && PerCoinTruth9256.binds9256(d, c.mint, c.lane, atMs,"))
        assertTrue(adm.contains("protected && !ownNative"))
        assertTrue(adm.contains("c.selectedSetup ?: c.nativeSetup8213 ?: \"UNKNOWN\", if (c.live) \"LIVE\" else \"PAPER\""))
        assertTrue(adm.contains("decide8136(candidate, recordDoor9256(candidate, nowMs)),"))
        assertTrue(adm.contains("PerCoinTruth9256.binds9256(FALLING_HOUR_PROVEN_LOSING_8418, c.mint, c.lane,"))
        assertTrue(adm.contains("if (it.admitted) PerCoinTruth9256.noteAdmitted9256(ts.mint, nowMs)"))
        val la = src("engine/truth/LaneAuthority8577.kt")
        assertTrue(la.contains("if (PerCoinTruth9256.asideAt9256(highRefusal8582, c.mint, c.lane,"))
        assertTrue(la.contains("if (PerCoinTruth9256.asideAt9256(ROLE_NOT_STRONG_9225, c.mint, c.lane,"))
        val rank = src("engine/truth/PerTokenRank9144.kt")
        assertTrue(rank.contains("val similar = history != null && cortex.comparable("))
        assertFalse(rank.contains("terminal = CandidateAdmission8136.Terminal8136.REFUSE"))
        assertTrue(src("engine/truth/LiveEdgeGate7877.kt").contains("(!paper && admission8577?.admitted == true && PerCoinTruth9256.asideAt9256(doors8577, ts.mint, l))"))
        assertTrue(src("engine/TradePath9074.kt").contains("PerCoinTruth9256.statusLine9256()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 361. Every record door graded on the coins it refused (9256)"))
    }
}
