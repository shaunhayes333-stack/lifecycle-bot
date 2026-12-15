package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionHandoff8144 as H
import com.lifecyclebot.engine.truth.LaunchEvidence8136
import com.lifecyclebot.engine.truth.LaunchLifecycle8136 as L
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AateHeldMigrationEvidenceTest {
    private val t0 = 1_795_000_000_000L
    private val from = "PROJECT_SNIPER"
    private val expanding = "PHASE_HANDOFF_8136_EXPANDING_TO_MOONSHOT"
    private val migrating = "PHASE_HANDOFF_8136_MIGRATION_TO_EXPRESS"
    private val tk = HandoffReceiverTasks8153

    @After fun clear() {
        H.resetForTest8397()
        tk.resetForTests8153()
    }

    @Test fun firstSourceAndSignalClocksSurviveWithoutTakingThePredecessorsTask() {
        val mint = "first-migration"
        val other = "other-migration"
        H.emitHandoff8144(mint, from, "MOONSHOT", expanding, t0)
        val prior = requireNotNull(tk.openTask8153(mint, "MOONSHOT", from, expanding, 704L, t0 + 5, t0 + 5, t0))
        val source = t0 + 20L
        val initial = L.State8136(L.Stage8136.EXPANDING, mapOf(L.Stage8136.EXPANDING to t0), t0, "IMPULSE",
            LaunchEvidence8136.Provenance8136.SWAP_RECORDS)
        val state = L.advance8136(initial, L.Evidence8136(source, 60_000L, true, initial.provenance,
            20, 10, 75.0, true, false, 2.0, false), t0 + 30)
        val route = L.sniperRoute8136(state, 30_000.0, false, 20_000.0)
        assertEquals("EXPRESS", route.handoffLane)
        assertEquals(source, route.phaseEvidenceAtMs8136 ?: 0L)

        // Missing/future evidence is not replaced with wall time and another mint owns no predecessor.
        H.emitHandoff8144(mint, from, "EXPRESS", migrating, t0 + 25)
        H.emitHandoff8144(mint, from, "EXPRESS", migrating, t0 + 26, t0 + 50)
        H.emitHandoff8144(other, from, "EXPRESS", migrating, t0 + 27, source)
        assertNull(H.heldMigrationOf8144(mint, t0 + 28))
        assertNull(H.heldMigrationOf8144(other, t0 + 28))

        H.emitHandoff8144(mint, from, route.handoffLane, route.reason, t0 + 30, route.phaseEvidenceAtMs8136)
        H.emitHandoff8144(mint, from, route.handoffLane, route.reason, t0 + 35, route.phaseEvidenceAtMs8136)
        assertEquals(prior, tk.taskOf8153(mint, t0 + 40))
        assertEquals("MOONSHOT", requireNotNull(H.handoffOf8144(mint, t0 + 40)).named)
        assertNull(H.heldMigrationOf8144(mint, t0 + 29))
        val recorded = requireNotNull(H.heldMigrationOf8144(mint, t0 + 40))
        assertEquals(H.HeldMigration8144(source, t0 + 30, 704L, t0 + 5), recorded)

        // The diagnostic cannot schedule anything after refusal. A later independent submission has its own emission clock.
        tk.onFdgVerdict8153(mint, "MOONSHOT", false, "NO_RUNNER", t0 + 50, 704L)
        H.onFdgVerdict8144(mint, "MOONSHOT", false, "NO_RUNNER", t0 + 50, candidateVersion = 704L)
        assertEquals(recorded, H.heldMigrationOf8144(mint, t0 + 55))
        assertEquals("MOONSHOT", tk.taskOf8153(mint, t0 + 55)?.lane)
        H.emitHandoff8144(mint, from, route.handoffLane, route.reason, t0 + 60, route.phaseEvidenceAtMs8136)
        assertEquals(t0 + 60, requireNotNull(H.handoffOf8144(mint, t0 + 61)).emittedAtMs)
        assertEquals(recorded.copy(laterEmissionAtMs = t0 + 60), H.heldMigrationOf8144(mint, t0 + 61))
        assertNull(H.heldMigrationOf8144(mint, source + H.HANDOFF_TTL_MS_8144 + 1))
    }
    @Test fun actualLifecycleSignalKeepsItsPhaseClockVisibleWhileTaskOwnsMint() {
        val mint = "live-lifecycle-source"
        val now = System.currentTimeMillis()
        val start = now - 1_000L
        val source = now - 100L
        H.emitHandoff8144(mint, from, "MOONSHOT", expanding, start)
        tk.openTask8153(mint, "MOONSHOT", from, expanding, 705L, start + 10, start + 10, start)
        val pc = LaunchEvidence8136.Provenance8136.SWAP_RECORDS
        val state = L.State8136(L.Stage8136.MIGRATION, mapOf(L.Stage8136.MIGRATION to source), source, "GRADUATED", pc)

        L.noteRoute8136(mint, L.sniperRoute8136(state, 30_000.0, false, 20_000.0))

        assertEquals("MOONSHOT", tk.taskOf8153(mint, System.currentTimeMillis())?.lane)
        val line = H.statusLine8144()
        assertTrue(line, line.contains("$mint phaseEvidenceMs=$source firstSignalMs="))
        assertTrue(line, line.contains("predecessorV=705 predecessorCreatedMs=${start + 10} laterHandoffEmittedMs=-"))
    }

}
