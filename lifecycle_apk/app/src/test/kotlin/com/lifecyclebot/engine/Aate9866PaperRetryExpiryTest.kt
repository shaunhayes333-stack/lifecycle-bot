package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.*
import org.junit.Test

class Aate9866PaperRetryExpiryTest {
    private val gate = ExecutableOpenGate
    @Suppress("UNCHECKED_CAST")
    private fun tickets(): ConcurrentHashMap<String, ExecutableOpenGate.ExecutionIntent> =
        gate.javaClass.getDeclaredField("executionTickets").apply { isAccessible = true }.get(gate)
            as ConcurrentHashMap<String, ExecutableOpenGate.ExecutionIntent>

    private fun sealed(mint: String): ExecutableOpenGate.ExecutionIntent {
        val now = System.currentTimeMillis()
        val id = gate.canonicalExecutionKey(mint, mode = "PAPER", lane = "STANDARD")
        return ExecutableOpenGate.ExecutionIntent(
            attemptId = id, candidateId = id, candidateVersion = 1L, mint = mint,
            mode = "PAPER", canonicalLane = "STANDARD", fdgVerdict = "BUY", fdgAllowed = true,
            authorityVersion = 1L, resolvedSize = 0.05, createdAt = now, symbol = "TEST",
            expiresAtMs6613 = now + 60_000L,
        ).also { tickets()[id] = it }
    }

    @Test fun retryClockCannotResurrectExpiredSealAndReleaseIsExact() {
        val mint = "11111111111111111111111111111112"
        val old = sealed(mint)
        val another = sealed("11111111111111111111111111111113")
        try {
            gate.releaseAttemptNonTerminal6514(old.attemptId, mint, old.canonicalLane, "TOKEN_MAP_PENDING")
            assertEquals(old.attemptId, gate.retryPendingAt9866(mint, System.currentTimeMillis())?.attemptId)
            // Retried shortly after original seal; retry TTL is longer than this seal.
            val now = old.expiresAtMs6613 + 1
            assertNull(gate.retryPendingAt9866(mint, now))
            assertNull(tickets()[old.attemptId])
            assertEquals(another, tickets()[another.attemptId])
            assertFalse(mint in gate.paperRetainedTicketMints9863())
        } finally {
            gate.terminalizeAttempt6514(old.attemptId, mint, old.canonicalLane)
            gate.terminalizeAttempt6514(another.attemptId, another.mint, another.canonicalLane)
        }
    }

    @Test fun activePaperLeasePreservesTicketDespiteExpiredSeal() {
        val mint = "11111111111111111111111111111114"
        val old = sealed(mint)
        val lease = ExecutionAttemptLease.acquire("BUY", mint, "TEST", "PAPER_BUY_STANDARD", "PAPER",
            generation = 1L, leaseMs = 120_000L)
        assertTrue(lease.allowed)
        try {
            gate.releaseAttemptNonTerminal6514(old.attemptId, mint, old.canonicalLane, "TOKEN_MAP_PENDING")
            assertNull(gate.retryPendingAt9866(mint, old.expiresAtMs6613 + 1L))
            assertEquals(old, tickets()[old.attemptId])
            assertTrue(mint in gate.paperRetainedTicketMints9863())
            // An expired seal may not be dispatched; never revoke an active lease to clean it.
            assertTrue(ExecutionAttemptLease.isActiveKey6514(lease.key))
        } finally {
            ExecutionAttemptLease.releaseNonTerminal(lease.key, "BUY", mint, "TEST", "test")
            gate.terminalizeAttempt6514(old.attemptId, mint, old.canonicalLane)
        }
    }
}
