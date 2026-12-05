package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerTokenRank9144
import com.lifecyclebot.engine.truth.PerTokenRank9144.Scorer9144
import com.lifecyclebot.engine.truth.PerTokenRank9144.Verdict9144
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9144 — each token is judged on its own rank; the scorer with the better forward record leads. */
class Aate9144PerTokenRankTest {
    @Test fun verdicts() {
        assertEquals(Verdict9144.STRONG, PerTokenRank9144.verdict9144(0.85, 1.2))
        assertEquals("no forecast: rank alone", Verdict9144.STRONG, PerTokenRank9144.verdict9144(0.85, Double.NaN))
        assertEquals("top rank with a forecast loss is not strong (1.1 % runners on the dataset)", Verdict9144.MIDDLE, PerTokenRank9144.verdict9144(0.85, -0.4))
        assertEquals(Verdict9144.MIDDLE, PerTokenRank9144.verdict9144(0.6, 1.0))
        assertEquals(Verdict9144.WEAK, PerTokenRank9144.verdict9144(0.3, 4.0))
        assertEquals(Verdict9144.UNRANKED, PerTokenRank9144.verdict9144(Double.NaN, 4.0))
    }

    @Test fun lead_scorer_decides_the_rank() {
        assertEquals(0.5, PerTokenRank9144.rankUnder9144(Scorer9144.BLEND, 0.2, 0.8), 1e-9)
        assertEquals(0.8, PerTokenRank9144.rankUnder9144(Scorer9144.V3, 0.2, 0.8), 1e-9)
        assertEquals(0.2, PerTokenRank9144.rankUnder9144(Scorer9144.MODEL, 0.2, 0.8), 1e-9)
        assertEquals("a missing score falls back to the other", 0.2, PerTokenRank9144.rankUnder9144(Scorer9144.V3, 0.2, Double.NaN), 1e-9)
        assertTrue(PerTokenRank9144.rankUnder9144(Scorer9144.BLEND, Double.NaN, Double.NaN).isNaN())
    }

    @Test fun only_aggregate_records_are_passed() {
        assertTrue(PerTokenRank9144.aggregate9144("CANDIDATE_ADMISSION_8136_SETUP_RECORD_LOSING_8136"))
        assertTrue(PerTokenRank9144.aggregate9144("LIVE_DOOR_PROVEN_LOSING_8985"))
        assertTrue(PerTokenRank9144.aggregate9144("NO_SUPPORTED_EDGE_8136"))
        assertFalse(PerTokenRank9144.aggregate9144("EDGE_FORECAST_LOSS_LIVE_9140"))
        assertFalse(PerTokenRank9144.aggregate9144("SAFETY_REFUSED_8136"))
        assertFalse(PerTokenRank9144.aggregate9144("BIG_LOSER_8130"))
        assertFalse(PerTokenRank9144.aggregate9144("MICRO_CAP_HOLDERS_9138"))
        assertFalse(PerTokenRank9144.aggregate9144(null))
    }

    @Test fun age_band_joins_the_blend() {
        assertEquals(1.0, PerTokenRank9144.ageScore9152(2.0), 0.0)
        assertEquals(0.6, PerTokenRank9144.ageScore9152(30.0), 0.0)
        assertEquals(0.2, PerTokenRank9144.ageScore9152(500.0), 0.0)
        assertTrue(PerTokenRank9144.ageScore9152(Double.NaN).isNaN())
        assertEquals(0.75, PerTokenRank9144.rankUnder9144(Scorer9144.BLEND_AGE, 0.4, 0.6, 2.0), 1e-9)
        assertEquals("no age: the blend", 0.5, PerTokenRank9144.rankUnder9144(Scorer9144.BLEND_AGE, 0.4, 0.6), 1e-9)
    }

    @Test fun spearman() {
        val a = DoubleArray(40) { it.toDouble() }
        assertEquals(1.0, PerTokenRank9144.spearman9144(a, DoubleArray(40) { it * 2.0 }), 1e-9)
        assertEquals(-1.0, PerTokenRank9144.spearman9144(a, DoubleArray(40) { -it.toDouble() }), 1e-9)
        assertTrue(PerTokenRank9144.spearman9144(DoubleArray(10), DoubleArray(10)).isNaN())
    }

    @Test fun league_grades_and_line() {
        repeat(240) { i -> PerTokenRank9144.grade9144("coin$i", 1000L + i, "EXPRESS", (i % 7).toDouble(), i.toDouble(), i * 0.5) }
        assertEquals("V3 ranks the outcomes perfectly here, so it leads", Scorer9144.V3, PerTokenRank9144.lead9144("EXPRESS"))
        // V5.0.9152 — an ungraded lane starts on the blend with age (was: Scorer9144.BLEND)
        assertEquals("an ungraded lane starts on the blend with age", Scorer9144.BLEND_AGE, PerTokenRank9144.lead9144("CORE"))
        assertTrue(PerTokenRank9144.line9144().startsWith("perTokenRank9144[strongPassedAggregate="))
    }

    @Test fun wired() {
        val main = "src/main/kotlin/com/lifecyclebot/engine/"
        val adm = File(main + "truth/CandidateAdmission8136.kt").readText()
        assertTrue(adm.indexOf("LiveDiscipline8985.discipline8985(candidate, it, nowMs)") < adm.indexOf("PerTokenRank9144.gate9144(ts, candidate, it, nowMs)"))
        assertTrue(adm.indexOf("PerTokenRank9144.gate9144(ts, candidate, it, nowMs)") < adm.indexOf("MicroCapHolders9138.gate9138(ts, candidate, it, nowMs)"))
        assertTrue(File(main + "truth/LaneAuthority8577.kt").readText().contains("PerTokenRank9144.passesAtGate9144(reason, admission)"))
        // superseded by V5.0.9226 — the league grade carries the coin's cap: (..., s.raw.ageMin, s.raw.mcap)
        assertTrue(File(main + "truth/ForwardReturnLabeler7731.kt").readText().contains("PerTokenRank9144.grade9144(s.mint, s.atMs, s.raw.lane, s.pred, s.raw.v3, edgeNet8915, s.raw.ageMin, s.raw.mcap)"))
        assertTrue(File(main + "truth/LearningResetSweep7781.kt").readText().contains("PerTokenRank9144.load9144(app)"))
        assertEquals(0.80, PerTokenRank9144.STRONG_PCT_9144, 0.0)
        assertEquals(0.50, PerTokenRank9144.WEAK_PCT_9144, 0.0)
        assertTrue(PerTokenRank9144.WINDOW_9144 >= PerTokenRank9144.MIN_WINDOW_9144)
        assertTrue(PerTokenRank9144.LEAGUE_N_9144 >= PerTokenRank9144.MIN_LEAGUE_N_9144)
        assertEquals("PER_TOKEN_STRONG_9144", PerTokenRank9144.ADMIT_STRONG_9144)
        assertEquals("PER_TOKEN_RANK_LOW_9144", PerTokenRank9144.REFUSE_WEAK_9144)
        assertEquals("perTokenStrong9144", PerTokenRank9144.TRACE_9144)
        assertFalse(PerTokenRank9144.passesAtGate9144("SETUP_RECORD_LOSING_8136", null))
    }
}
