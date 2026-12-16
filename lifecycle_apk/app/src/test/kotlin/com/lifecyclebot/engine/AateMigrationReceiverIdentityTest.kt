package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionHandoff8144 as H
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A same-mint, same-version EXPANDING receipt may not complete the new MIGRATION handoff. */
class AateMigrationReceiverIdentityTest {
    @After fun clear() {
        H.resetForTest8397()
        HandoffReceiverTasks8153.resetForTests8153()
    }

    @Test fun settledMoonshotTaskInsideSlackIsNotTheExpressMigrationTask() {
        val mint = "migration-receiver-identity"
        val from = "PROJECT_SNIPER"
        val t0 = 1_795_000_000_000L
        val v = 704L
        val expanding = "PHASE_HANDOFF_8136_EXPANDING_TO_MOONSHOT"
        val migrating = "PHASE_HANDOFF_8136_MIGRATION_TO_EXPRESS"
        val tasks = HandoffReceiverTasks8153

        H.emitHandoff8144(mint, from, "MOONSHOT", expanding, t0)
        assertTrue(requireNotNull(tasks.openTask8153(mint, "MOONSHOT", from, expanding, v, t0 + 10, t0 + 10, t0)).pending)
        tasks.onFdgVerdict8153(mint, "MOONSHOT", false, "NO_RUNNER", t0 + 200, v)
        H.onFdgVerdict8144(mint, "MOONSHOT", false, "NO_RUNNER", t0 + 200, candidateVersion = v)

        val migratedAt = t0 + 1_000
        H.emitHandoff8144(mint, from, "EXPRESS", migrating, migratedAt)
        val before = requireNotNull(H.handoffOf8144(mint, migratedAt + 10))
        assertEquals(migratedAt, before.emittedAtMs)
        assertEquals("EXPRESS", before.named)
        assertEquals(H.State8144.EMITTED, before.state)
        H.onFdgVerdict8144(mint, "MOONSHOT", false, "LATE_PREDECESSOR", migratedAt + 15, candidateVersion = v)
        assertEquals(H.State8144.EMITTED, requireNotNull(H.handoffOf8144(mint, migratedAt + 20)).state)

        // The actual next task keeps the existing version and emission, and settles only its own verdict.
        val current = requireNotNull(tasks.openTask8153(mint, "EXPRESS", from, migrating, v, migratedAt + 25, migratedAt + 25, migratedAt))
        assertTrue(current.pending)
        assertEquals(v, current.version)
        H.onFdgVerdict8144(mint, "MOONSHOT", false, "LATE_PREDECESSOR", migratedAt + 26, candidateVersion = v)
        assertEquals(H.State8144.EMITTED, requireNotNull(H.handoffOf8144(mint, migratedAt + 27)).state)
        tasks.onFdgVerdict8153(mint, "EXPRESS", false, "NO_CONTINUATION", migratedAt + 30, v)
        H.onFdgVerdict8144(mint, "EXPRESS", false, "NO_CONTINUATION", migratedAt + 30, candidateVersion = v)
        val settled = requireNotNull(H.handoffOf8144(mint, migratedAt + 35))
        assertEquals(H.State8144.ARRIVED_EVALUATED, settled.state)
        assertEquals(migratedAt, settled.emittedAtMs)
        assertEquals("EXPRESS", settled.receiver)
        assertEquals("FDG_REFUSED:NO_CONTINUATION", settled.verdict)
    }
}
