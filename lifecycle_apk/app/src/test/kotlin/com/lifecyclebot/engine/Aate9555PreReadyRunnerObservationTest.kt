package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.SpecialistCandidateBooks7803 as Books
import com.lifecyclebot.engine.truth.LabelMark8386
import com.lifecyclebot.engine.truth.RunnerPreReady9555 as Watch
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9555PreReadyRunnerObservationTest {
    @Before @After fun reset() { Books.resetForTests(); Watch.resetForTest() }

    private fun mark(mint: String, px: Double, t: Long, venue: String = "pump.curve",
                     proved: Boolean = true) = LabelMark8386(mint, venue, px, t, t, "CURVE_FRAME",
        decimals = 6, independentBasis = proved)

    @Test fun realCandidateBookEntryObservesBeforeReadyAndDoesNotCreateAnOffer() {
        val mint = "first-real-candidate"
        val watch = requireNotNull(Books.publishHunt("MOONSHOT", mint, "RUN"))
        assertEquals(Books.State.WATCHING, watch.state)
        assertEquals(setOf(mint), Watch.activeMints())
        val checked = requireNotNull(Books.markQualified("MOONSHOT", mint, "RUN", 101, 71.0, "native"))
        assertEquals(Books.State.QUALIFIED, checked.state)
        val at = checked.updatedAtMs
        Watch.observe(mint, mark(mint, 1.0, at), at)
        Watch.observe(mint, mark(mint, 4.5, at + 1), at + 1)
        Watch.expire(at + Watch.WATCH_WINDOW_MS + 1)
        assertTrue(Watch.line().contains("MOONSHOT selected=1 active=0 ready=0 noBasis=0 oneMark=0 paired=1 observed4x=1"))
        assertEquals(Books.State.QUALIFIED, Books.entry("MOONSHOT", mint)?.state)
        assertTrue(Watch.section().contains("firstUsd=1.0"))
        assertTrue(Watch.section().contains("peakUsd=4.5"))
    }

    @Test fun laneBaselinesAreIndependentAndReadyStopsOnlyItsOwnShadowClock() {
        val mint = "two-lane"
        Watch.onPublished("MOONSHOT", mint, "WATCHING", "hunter", "", 1000)
        Watch.observe(mint, mark(mint, 1.0, 1100), 1100)
        Watch.onPublished("EXPRESS", mint, "QUALIFIED", "native", "", 1200)
        Watch.observe(mint, mark(mint, 2.0, 1300), 1300)
        Watch.onPublished("MOONSHOT", mint, "READY", "gate", "", 1400)
        Watch.observe(mint, mark(mint, 5.0, 1500), 1500)
        Watch.onPublished("EXPRESS", mint, "READY", "gate", "", 1600)
        val rows = Watch.section().lineSequence().filter { it.startsWith("PRE_READY_MARK_9555") }.toList()
        val moon = rows.single { it.contains("lane=MOONSHOT") }
        val express = rows.single { it.contains("lane=EXPRESS") }
        assertTrue(moon.contains("firstUsd=1.0") && moon.contains("peakUsd=2.0"))
        assertTrue(express.contains("firstUsd=2.0") && express.contains("peakUsd=5.0"))
        assertFalse(moon.contains("peakUsd=5.0"))
    }

    @Test fun preReadyTickUsesOnlyAlreadyPublishedEvidenceDoNotCollectNewMarks() {
        val withoutRoot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt")
        val src = (if (withoutRoot.isFile) withoutRoot else java.io.File("lifecycle_apk/app", withoutRoot.path)).readText()
        val body = src.substringAfter("// Separate from READY study and quote sidecar:")
            .substringBefore("// Dedicated capped quote witness.")
        assertTrue(body.contains("NativePriceEvidence9062.markFor("))
        assertFalse(body.contains("typedMark8386("))
        assertFalse(body.contains("markForTick("))
        assertFalse(body.contains("nominate("))
        assertFalse(body.contains("noteShadowWanted"))
    }

    @Test fun slotsArePerLaneAndUndatedProxyAndWrongVenueDoNotCreateReturns() {
        repeat(10) { Watch.onPublished("EXPRESS", "busy-$it", "WATCHING", "hunter", "", 1000L + it) }
        Watch.onPublished("MOONSHOT", "quiet", "QUALIFIED", "native", "", 2000)
        assertEquals(Watch.PER_LANE + 1, Watch.activeMints().size)
        Watch.observe("quiet", mark("other", 99.0, 2100), 2100)
        Watch.observe("quiet", mark("quiet", 99.0, 2100, proved = false), 2100)
        Watch.observe("quiet", mark("quiet", 1.0, 2100), 2100)
        Watch.observe("quiet", mark("quiet", 9.0, 2100), 2200)
        Watch.observe("quiet", mark("quiet", 9.0, 2300, venue = "a".repeat(32)), 2300)
        Watch.expire(2000 + Watch.WATCH_WINDOW_MS + 1)
        assertTrue(Watch.line().contains("EXPRESS selected=4 active=0 ready=0 noBasis=4 oneMark=0 paired=0 observed4x=0 fullAttempts=6"))
        assertTrue(Watch.line().contains("MOONSHOT selected=1 active=0 ready=0 noBasis=0 oneMark=1 paired=0 observed4x=0"))
        assertTrue(Watch.section().contains("peakUsd=-"))
    }
}
