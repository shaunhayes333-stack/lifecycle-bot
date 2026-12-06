package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.8776 — code audit (data P1-2, P1-7): the paper / shadow books and the labels read only what was observed. */
class Aate8776PaperMarksTest {
    @Test fun the_shadow_and_paper_marks_refuse_seeds_and_unwitnessed_prints() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/ShadowMark8360.kt").readText()
        // Superseded by V5.0.9311: the same seed/witness rules now retain source/venue and reject a proven retired curve.
        assertTrue(s.contains("ts.mint == mint && !TokenFacts.seedPrice8559(ts.lastPriceSource)"))
        assertTrue(s.contains("TradeTape8100.lastObservation9311(mint)?.takeIf"))
        assertTrue(s.contains("PrintWitness8750.witnessedPrint8750(mint, it.atMs, it.priceSol)"))
        assertTrue(s.contains("!LaunchpadMigration8911.completedCurve9311(mint, it.source, it.pool)"))
        assertTrue(s.contains("return observedTimed8372(ts, mint, nowMs)?.let { it.priceUsd to it.source }"))
    }

    // superseded by V5.0.8786 — the off-watch rule is the flat-booking rule only (flatBookable8785); it is still a fresh price.
    @Test fun an_unchanged_off_watch_snapshot_does_not_book_a_flat_label() {
        assertTrue(ForwardReturnLabeler7731.liveMark8454("OFFWATCH", false))
        assertFalse(ForwardReturnLabeler7731.flatBookable8785("OFFWATCH", false))
        assertTrue("a chain witness still books", ForwardReturnLabeler7731.flatBookable8785("OFFWATCH", true))
        assertTrue(ForwardReturnLabeler7731.flatBookable8785("CURVE_ACCOUNT", false))
    }
}
