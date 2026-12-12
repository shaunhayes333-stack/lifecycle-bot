package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexGradeBook8144
import com.lifecyclebot.engine.cortex.CortexGradeRecord8144
import com.lifecyclebot.engine.cortex.LaneSetupEpisodes8372
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Actual cap owner and actual model books, with only mode/pressure observations supplied by the harness. */
class LiveHeadroomIntegrationTest {
    @Before fun resetInputs() = HeadroomServiceInputs9464.reset()
    @After fun restoreInputs() = HeadroomServiceInputs9464.reset()

    @Test fun actualOwnerCutsOnlyLivePressureAndKeepsSmallBooks() {
        for (pressure in HeadroomServiceInputs9464.Pressure.values()) {
            HeadroomServiceInputs9464.pressure = pressure
            HeadroomServiceInputs9464.paper = true
            assertEquals("PAPER keeps its designed capacity at $pressure", 6_000, LiveHeadroom9464.cap9464(6_000))
            HeadroomServiceInputs9464.paper = false
            assertEquals("LIVE capacity at $pressure", if (pressure == HeadroomServiceInputs9464.Pressure.NORMAL) 6_000 else 2_000,
                LiveHeadroom9464.cap9464(6_000))
        }
        assertEquals("A book below the minimum is not enlarged", 3, LiveHeadroom9464.cap9464(3))
        assertEquals("An empty-cap book stays empty", 0, LiveHeadroom9464.cap9464(0))
    }

    @Test fun unavailableServiceObservationDoesNotInventPressure() {
        HeadroomServiceInputs9464.paper = false
        HeadroomServiceInputs9464.pressure = HeadroomServiceInputs9464.Pressure.HARD
        HeadroomServiceInputs9464.modeUnavailable = true
        assertEquals(6_000, LiveHeadroom9464.cap9464(6_000))
        HeadroomServiceInputs9464.modeUnavailable = false
        HeadroomServiceInputs9464.pressureUnavailable = true
        assertEquals(6_000, LiveHeadroom9464.cap9464(6_000))
        HeadroomServiceInputs9464.pressureUnavailable = false
        assertEquals("A later successful observation reaches the real owner", 2_000, LiveHeadroom9464.cap9464(6_000))
    }

    private fun capture(book: LaneSetupEpisodes8372, index: Int): Boolean =
        book.capture("headroom-$index", "EXPRESS", 1_000L + index, "EXPRESS", "IGNITION", "NOW")

    @Test fun pressureTransitionTrimsActualPendingBookByDecisionAge() {
        val book = LaneSetupEpisodes8372(capacity = 192)
        repeat(128) { assertTrue(capture(book, it)) }
        HeadroomServiceInputs9464.paper = false
        HeadroomServiceInputs9464.pressure = HeadroomServiceInputs9464.Pressure.SOFT
        assertTrue(capture(book, 128))
        assertEquals(64, book.pendingCount())
        for (index in 0..64) {
            assertNull("Old pending decision $index was evicted", book.pending("headroom-$index", "EXPRESS", 1_000L + index))
            assertFalse("Observation follows the same cap", book.observed("headroom-$index", "EXPRESS", 1_000L + index))
        }
        for (index in 65..128) assertNotNull(book.pending("headroom-$index", "EXPRESS", 1_000L + index))
        assertFalse("A delayed older decision cannot displace a newer one", capture(book, -1))
        assertEquals(64, book.pendingCount())
        assertEquals("No synthetic grades are made by trimming", 0, book.gradeCount())
    }

    @Test fun paperPressureAndLiveNormalKeepDesignedPendingCapacity() {
        for (paper in listOf(true, false)) {
            HeadroomServiceInputs9464.paper = paper
            HeadroomServiceInputs9464.pressure = if (paper) HeadroomServiceInputs9464.Pressure.CRITICAL else HeadroomServiceInputs9464.Pressure.NORMAL
            val book = LaneSetupEpisodes8372(capacity = 192)
            repeat(129) { assertTrue(capture(book, it)) }
            assertEquals(129, book.pendingCount())
            assertNotNull(book.pending("headroom-0", "EXPRESS", 1_000L))
        }
    }

    private fun decision(index: Int, executable: Boolean) = CortexGradeRecord8144(
        kind = 'D', id = "grade-$index|EXPRESS|${1_000L + index}", episode = "grade-$index|EXPRESS",
        atMs = 1_000L + index, lane = "EXPRESS", setup = "IGNITION", regime = "RANGE", timing = "NOW",
        costBand = "C0_3", cohort = "MC_LT10K", bucket = 0, predictedEdgePct = 12.0,
        admitted = executable, executable = executable, repeat = false,
    )

    @Test fun actualGradeBookPreservesItsEvidencePriorityUnderReducedCap() {
        val book = CortexGradeBook8144(maxDecisions = 192)
        val evidence = (0..63).map { decision(it, true) }
        val observedOnly = (64..128).map { decision(it, false) }
        evidence.forEach { assertTrue(book.addDecision(it)) }
        observedOnly.dropLast(1).forEach { assertTrue(book.addDecision(it)) }
        HeadroomServiceInputs9464.paper = false
        HeadroomServiceInputs9464.pressure = HeadroomServiceInputs9464.Pressure.HARD
        assertTrue(book.addDecision(observedOnly.last()))
        assertEquals(64, book.size())
        evidence.forEach { assertSame("Existing evidence preference is preserved", it, book.decision(it.id)) }
        observedOnly.forEach { assertNull(book.decision(it.id)) }
        assertEquals("Trimming observations does not create a live trade", 0, book.tradeCount())
        evidence.forEach { assertTrue("No outcome is invented", it.observedNetPct.isNaN()) }
    }
}
