package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ProtectiveObservationTest {
    private val reason = "PROTECTIVE_EXIT_CATASTROPHE_6450_RISKCLOCK"
    private fun attempt(paper: Boolean) =
        FullExitRefusal9510.Attempt(42L, "mint", "position", 123L, paper, reason, 200L)

    @Test fun shortRefusalIsVisibleWithoutAnotherRequestOrReceipt() {
        for (paper in listOf(false, true)) {
            val a = attempt(paper)
            val evidence = FullExitRefusal9510.Observation().apply { attempt = a }
            a.workerStarted9644(201L)
            a.note("LAUNCH_WINDOW_8379", "private detail", 201L)
            a.note("GENERIC", "", 202L)
            a.workerCompleted9644("FAILED_RETRYABLE", null, 203L)
            val prior = a.receipt("FAILED_RETRYABLE", 204L)
            val proof = evidence.fields("mint", "position", 123L, paper, reason, "FAILED_RETRYABLE", 204L)
            assertEquals("attempt=42 entryMs=123 startedMs=200 door=LAUNCH_WINDOW_8379 refusedMs=201 " +
                "exitWorker=COMPLETED_NO_EXACT_RECEIPT workerDoneMs=203", proof)
            assertEquals(prior, a.receipt("FAILED_RETRYABLE", 204L))
            assertFalse(prior.confirmsFull("CONFIRMED", null))
        }
    }

    @Test fun missingAndConflictingIdentityNeverBorrowARefusal() {
        val obs = FullExitRefusal9510.Observation()
        fun read(m: String = "mint", p: String = "position", e: Long = 123L,
                 paper: Boolean = true, r: String = reason) = obs.fields(m,p,e,paper,r,"FAILED_RETRYABLE",205L)
        assertEquals("attempt=UNKNOWN door=UNOBSERVED", read())
        val a = attempt(true)
        obs.attempt = a
        a.workerStarted9644(201L)
        assertTrue(read().contains("exitWorker=IN_FLIGHT workerDoneMs=UNKNOWN"))
        a.note("CLOSE_LEASE_UNAVAILABLE", "", 203L)
        for (bad in listOf(read(m="x"), read(p=""), read(p="later"), read(e=124L),
                read(paper=false), read(r="MANUAL"))) assertEquals("attempt=UNKNOWN door=IDENTITY_CONFLICT", bad)
        assertTrue(read().contains("door=CLOSE_LEASE_UNAVAILABLE"))
    }

    @Test fun requestRestoresItsCallerEvenOnExceptionAndNeverRetries() {
        val caller = attempt(false)
        val observed = FullExitRefusal9510.Observation().apply { attempt = attempt(true) }
        var calls = 0
        FullExitRefusal9510.within(caller) {
            val failure = runCatching {
                FullExitRefusal9510.within(observed.attempt) {
                    calls++
                    assertSame(observed.attempt, FullExitRefusal9510.current())
                    throw IllegalStateException("worker stopped")
                }
            }
            assertEquals("worker stopped", failure.exceptionOrNull()?.message)
            assertSame(caller, FullExitRefusal9510.current())
        }
        assertEquals(1, calls)
    }

    @Test fun activeRequestSharesTheSameObservationWithBothReports() {
        val root = File("src/main/kotlin/com/lifecyclebot/engine")
        val executor = File(root, "Executor.kt").readText().substringAfter("fun requestSell(ts:")
            .substringBefore("return FullExitRefusal9510.within(attempt9510)")
        assertTrue(executor.contains("FullExitRefusal9510.current()?.takeIf { it.matches(ts.mint, expectedLot) }"))
        assertTrue(executor.contains("inherited9510 ?: FullExitRefusal9510.begin(ts, expectedLot, reason)"))
        val service = File(root, "BotService.kt").readText().substringAfter("private fun dispatchProtectiveExit7176(")
            .substringBefore("PROTECTIVE_HANDOFF_DISPATCH_FAILED_9311")
        assertTrue(service.contains("attempt = FullExitRefusal9510.begin(ts, flight9311.lot, reason9311)"))
        val call = service.substringAfter("outcome9311 = FullExitRefusal9510.within(observation9510?.attempt) {")
            .substringBefore("}")
        assertTrue(call.contains("executor.requestSell(ts, reason9311, wallet9311, balance9311,"))
        assertTrue(call.contains("expectedLot = flight9311.lot"))
        assertTrue(service.contains("triggerAt=\$requestIntentAt9497 queuedAt="))
        assertTrue(service.contains("reason9311, outcome9311, proof9510)"))
        assertTrue(service.contains("outcome=\$outcome9311 \$proof9510"))
        assertTrue(File(root, "ExitAudit9497.kt").readText().contains("result=\${rule(outcome)} \$evidence"))
    }
}
