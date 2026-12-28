package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9510FullExitRefusalTest {
    private val reason = "COINEXIT_9452_HARD_STOP_R8_-8PCT"
    private fun token(id: String = "LIVE:mint:one", entry: Long = 10L, paper: Boolean = false) =
        TokenState(mint = "full-mint-9510", position = Position(positionId = id, entryTime = entry, isPaperPosition = paper))
    @After fun clear() { RungRefusal9134.resetForTests9134() }

    @Test fun executorThrowAfterEnqueueCannotRunTheSameExitTwice() {
        val seen = java.util.concurrent.atomic.AtomicInteger()
        lateinit var queued: Runnable
        val pool = java.util.concurrent.Executor { job ->
            queued = job
            throw java.util.concurrent.RejectedExecutionException("worker startup")
        }
        val result = FullExitRefusal9510.dispatchOnce(pool, java.util.concurrent.Callable { seen.incrementAndGet() })
        queued.run()
        assertEquals(1, result.get())
        assertEquals(1, seen.get())
    }

    @Test fun aPoolOwnerOutlivingTheCallerIsSingleFlightEvenAfterSubmissionThrew() {
        val pool = Executors.newSingleThreadExecutor()
        val started = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val sends = java.util.concurrent.atomic.AtomicInteger()
        try {
            val rejecting = java.util.concurrent.Executor { work ->
                pool.execute(work)
                check(started.await(2L, TimeUnit.SECONDS))
                throw java.util.concurrent.RejectedExecutionException("late reject")
            }
            val future = FullExitRefusal9510.dispatchOnce(rejecting, java.util.concurrent.Callable {
                val n = sends.incrementAndGet()
                started.countDown()
                check(release.await(3L, TimeUnit.SECONDS))
                n
            })
            try {
                future.get(1L, TimeUnit.MILLISECONDS)
                fail("caller cannot claim finality")
            } catch (_: java.util.concurrent.TimeoutException) {}
            assertFalse(future.isCancelled)
            release.countDown()
            assertEquals(1, future.get(2L, TimeUnit.SECONDS))
            assertEquals(1, sends.get())
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun aPendingAccountingFailureOrReusedClockCannotBeCountedAsSettlement() {
        val ts = token()
        val before = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position(
            positionId = ts.position.positionId, mode = "live", mint = ts.mint, symbol = "X", lane = "EXPRESS",
            runId = "test", openedAtMs = ts.position.entryTime, entryCostSol = 1.0,
            remainingQtyRaw = BigInteger.TEN, originalQtyRaw = BigInteger.TEN, soldCostBasisSol = 0.0,
            realizedPnlSol = 0.0, realizedProceedsSol = 0.0, feesSol = 0.0, tokenDecimals = 0,
            lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN,
            lastMutationMs = 100L, quarantineReason = "",
        )
        val after = before.copy(
            remainingQtyRaw = BigInteger.ZERO, soldCostBasisSol = 1.0, realizedPnlSol = -0.3,
            realizedProceedsSol = 0.7, lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED,
            lastMutationMs = 130L,
        )
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val attempt = FullExitRefusal9510.begin(ts, ts.position, reason)
        val native = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Delivery8527 {
            calls.incrementAndGet()
            false
        }
        val capture = attempt.captureWithDelivery(native)
        capture.recordApplied8527(before, after, "SELL:${before.positionId}:sig")
        val exact = requireNotNull(capture.receipt)
        attempt.workerCompleted9644("FAILED_RETRYABLE", exact)
        assertEquals("COMPLETED_NO_EXACT_RECEIPT", attempt.receipt("WAIT").workerState9644)
        for (foreign in listOf(token(entry = 11L), token("", 10L), token(entry = 0L), token(paper = true))) {
            val other = FullExitRefusal9510.begin(foreign, foreign.position, reason)
            assertFalse(other.matches(ts.mint, ts.position))
            other.workerCompleted9644("CONFIRMED", exact)
            assertEquals("COMPLETED_NO_EXACT_RECEIPT", other.receipt("WAIT").workerState9644)
        }
        assertFalse(capture.publishSettled8527())
        assertFalse(capture.publishSettled8527())
        assertEquals(1, calls.get())
        assertEquals("APPLIED_EXACT_RECEIPT", attempt.receipt("WAIT").workerState9644)
    }

    @Test fun theOriginalResultAndExactLotTravelWithTheRefusal() {
        val ts = token(); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason, 100L)
        val result = Any()
        FullExitRefusal9510.within(attempt) {
            FullExitRefusal9510.note(ts, "STOP_HELD_AWAITING_VENUE_READ_8631", "firstAskMs=100", 110L)
            assertSame(result, FullExitRefusal9510.result(ts, result, "STOP_VENUE_CHECK_8489"))
        }
        val receipt = attempt.receipt("FAILED_RETRYABLE", 120L)
        assertEquals(ts.mint, receipt.mint); assertEquals(ts.position.positionId, receipt.positionId)
        assertEquals(10L, receipt.entryMs); assertFalse(receipt.paper); assertEquals(reason, receipt.reason)
        assertEquals(100L, receipt.startedMs); assertEquals(110L, receipt.refusedMs); assertEquals(120L, receipt.returnedMs)
        assertEquals("STOP_HELD_AWAITING_VENUE_READ_8631", receipt.door)
        assertNull(FullExitRefusal9510.current())
    }

    @Test fun aSameMintReplacementOrModeCannotSupplyTheOldAttemptsDoor() {
        val ts = token(); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason, 100L)
        FullExitRefusal9510.within(attempt) {
            FullExitRefusal9510.note(token("LIVE:mint:two", 20L), "NEW_LOT")
            FullExitRefusal9510.note(token(paper = true), "PAPER_LOT")
        }
        assertEquals("FULL_EXIT_DOOR_UNRECORDED_9510", attempt.receipt("FAILED_RETRYABLE").door)
        assertEquals(0L, attempt.receipt("FAILED_RETRYABLE").refusedMs)
    }

    @Test fun aLegacyLotUsesItsOriginalEntryTimeAndKeepsPartialContinuity() {
        val ts = token("", 10L); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason)
        FullExitRefusal9510.within(attempt) {
            FullExitRefusal9510.note(token("", 20L), "LATER_ENTRY")
            FullExitRefusal9510.note(ts.copy(position = ts.position.copy(qtyToken = 2.0)), "SAME_LOT")
        }
        assertEquals("SAME_LOT", attempt.receipt("FAILED_RETRYABLE").door)
    }

    @Test fun aWorkerReceivesOnlyTheExplicitAttemptAndClearsItsThreadAfterThrowing() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            val ts = token(); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason)
            FullExitRefusal9510.within(attempt) {
                assertNull(pool.submit<FullExitRefusal9510.Attempt?> { FullExitRefusal9510.current() }.get(2, TimeUnit.SECONDS))
                val inherited = FullExitRefusal9510.current()
                pool.submit {
                    try {
                        FullExitRefusal9510.within(inherited) {
                            FullExitRefusal9510.note(ts, "CLOSE_LEASE_UNAVAILABLE")
                            error("test exception")
                        }
                    } catch (_: IllegalStateException) {}
                }.get(2, TimeUnit.SECONDS)
            }
            assertEquals("CLOSE_LEASE_UNAVAILABLE", attempt.receipt("FAILED_RETRYABLE").door)
            assertNull(pool.submit<FullExitRefusal9510.Attempt?> { FullExitRefusal9510.current() }.get(2, TimeUnit.SECONDS))
        } finally { pool.shutdownNow() }
    }

    @Test fun nestedLotsRestoreTheirOwnersAndCannotShareDoors() {
        val first = token(); val second = token("LIVE:mint:two", 20L)
        val a = FullExitRefusal9510.begin(first, first.position, reason)
        val b = FullExitRefusal9510.begin(second, second.position, reason)
        FullExitRefusal9510.within(a) {
            FullExitRefusal9510.within(b) { FullExitRefusal9510.note(second, "SECOND") }
            assertSame(a, FullExitRefusal9510.current())
            FullExitRefusal9510.note(first, "FIRST")
        }
        assertEquals("FIRST", a.receipt("FAILED_RETRYABLE").door)
        assertEquals("SECOND", b.receipt("FAILED_RETRYABLE").door)
        assertNotEquals(a.id, b.id)
    }

    @Test fun aReturnedSnapshotCannotBeRewrittenByAStillRunningWorker() {
        val ts = token(); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason)
        val before = attempt.receipt("FAILED_RETRYABLE", 200L)
        FullExitRefusal9510.within(attempt) { FullExitRefusal9510.note(ts, "LATER_WORKER_RESULT", nowMs = 300L) }
        assertEquals("FULL_EXIT_DOOR_UNRECORDED_9510", before.door)
        assertEquals(200L, before.returnedMs)
        assertEquals("LATER_WORKER_RESULT", attempt.receipt("FAILED_RETRYABLE").door)
    }

    @Test fun aSupervisorTimeoutReportsTheOriginalWorkerAsInFlightThenItsExactTerminalState() {
        val ts = token(); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason, 100L)
        attempt.workerStarted9644(110L)
        val waiting = attempt.receipt("FAILED_RETRYABLE", 120L)
        assertEquals("FULL_EXIT_WORKER_IN_FLIGHT_9644", waiting.door)
        assertEquals("IN_FLIGHT", waiting.workerState9644)
        assertEquals(110L, waiting.workerStartedMs9644)
        assertEquals(0L, waiting.workerCompletedMs9644)

        attempt.workerCompleted9644("FAILED_RETRYABLE", null, 130L)
        val completed = attempt.receipt("FAILED_RETRYABLE", 140L)
        assertEquals("FULL_EXIT_COMPLETED_NO_EXACT_RECEIPT_9644", completed.door)
        assertEquals("COMPLETED_NO_EXACT_RECEIPT", completed.workerState9644)
        assertEquals(130L, completed.workerCompletedMs9644)
        assertEquals("FAILED_RETRYABLE", completed.authorityResult)
    }

    @Test fun theContinuingWorkerUpgradesTheSameAttemptWithItsExactAppliedCanonicalReceipt() {
        val ts = token(); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason, 100L)
        val before = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position(
            positionId = ts.position.positionId, mode = "live", mint = ts.mint, symbol = "PQC", lane = "EXPRESS",
            runId = "9644", openedAtMs = ts.position.entryTime, entryCostSol = 1.0,
            remainingQtyRaw = BigInteger.TEN, originalQtyRaw = BigInteger.TEN, soldCostBasisSol = 0.0,
            realizedPnlSol = 0.0, realizedProceedsSol = 0.0, feesSol = 0.0, tokenDecimals = 0,
            lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN,
            lastMutationMs = 100L, quarantineReason = "",
        )
        val after = before.copy(
            remainingQtyRaw = BigInteger.ZERO, soldCostBasisSol = 1.0, realizedPnlSol = -0.3,
            realizedProceedsSol = 0.7, lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED,
            lastMutationMs = 130L,
        )
        val exact = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.fromApplied8527(
            applied = true, before = before, after = after, operationId = "PQC-exact-signature",
            confirmedConsumedRaw = BigInteger.TEN, confirmedRemainingRaw = BigInteger.ZERO,
        )
        assertNotNull(exact)
        attempt.workerStarted9644(110L)
        assertEquals("IN_FLIGHT", attempt.receipt("FAILED_RETRYABLE", 120L).workerState9644)
        attempt.workerCompleted9644("FAILED_RETRYABLE", null, 125L)
        assertEquals("COMPLETED_NO_EXACT_RECEIPT", attempt.receipt("FAILED_RETRYABLE", 126L).workerState9644)
        attempt.workerCompleted9644("CONFIRMED", exact, 130L)
        val applied = attempt.receipt("FAILED_RETRYABLE", 140L)
        assertEquals("FULL_EXIT_APPLIED_RECEIPT_9644", applied.door)
        assertEquals("APPLIED_EXACT_RECEIPT", applied.workerState9644)
        assertEquals("CONFIRMED", applied.authorityResult)
        assertEquals("PQC-exact-signature", applied.canonicalOperationId9644)
        assertTrue(applied.confirmsFull("CONFIRMED", exact))
        assertFalse(applied.confirmsFull("ALREADY_CLOSED", exact))
        assertFalse(applied.confirmsFull("PAPER_CONFIRMED", exact))
        assertFalse(applied.confirmsFull("CONFIRMED", null))
        assertFalse(applied.copy(canonicalOperationId9644 = "another").confirmsFull("CONFIRMED", exact))
        assertFalse(applied.copy(workerState9644 = "IN_FLIGHT").confirmsFull("CONFIRMED", exact))
        assertEquals("FAILED_RETRYABLE", applied.firstWorkerAuthority9644)
        assertEquals(125L, applied.firstWorkerCompletedMs9644)
        assertEquals(130L, applied.workerCompletedMs9644)
        attempt.workerCompleted9644("FAILED_RETRYABLE", null, 150L)
        assertEquals(applied, attempt.receipt("WAIT", 140L))
    }

    @Test fun theProductionCaptureCallbackUpgradesAfterTheCallerHasStoppedWaiting() {
        val ts = token(); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason, 100L)
        val before = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position(
            positionId = ts.position.positionId, mode = "live", mint = ts.mint, symbol = "PQC", lane = "EXPRESS",
            runId = "9644", openedAtMs = ts.position.entryTime, entryCostSol = 1.0,
            remainingQtyRaw = BigInteger.TEN, originalQtyRaw = BigInteger.TEN, soldCostBasisSol = 0.0,
            realizedPnlSol = 0.0, realizedProceedsSol = 0.0, feesSol = 0.0, tokenDecimals = 0,
            lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN,
            lastMutationMs = 100L, quarantineReason = "",
        )
        val after = before.copy(
            remainingQtyRaw = BigInteger.ZERO, soldCostBasisSol = 1.0, realizedPnlSol = -0.3,
            realizedProceedsSol = 0.7, lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED,
            lastMutationMs = 130L,
        )
        val capture = attempt.capture9644()
        attempt.workerStarted9644(110L)
        attempt.workerCompleted9644("FAILED_RETRYABLE", null, 120L)
        capture.recordApplied8527(before, after, "PQC-late-callback")
        assertTrue(capture.publishSettled8527())
        val applied = attempt.receipt("FAILED_RETRYABLE", 140L)
        assertEquals("APPLIED_EXACT_RECEIPT", applied.workerState9644)
        assertEquals("PQC-late-callback", applied.canonicalOperationId9644)
        assertEquals("CONFIRMED", applied.authorityResult)
    }

    @Test fun aNonTerminalReceiptCannotClaimThatTheFullExitApplied() {
        val ts = token(); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason, 100L)
        val before = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position(
            positionId = ts.position.positionId, mode = "live", mint = ts.mint, symbol = "PQC", lane = "EXPRESS",
            runId = "9644", openedAtMs = ts.position.entryTime, entryCostSol = 1.0,
            remainingQtyRaw = BigInteger.TEN, originalQtyRaw = BigInteger.TEN, soldCostBasisSol = 0.0,
            realizedPnlSol = 0.0, realizedProceedsSol = 0.0, feesSol = 0.0, tokenDecimals = 0,
            lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN,
            lastMutationMs = 100L, quarantineReason = "",
        )
        val after = before.copy(
            remainingQtyRaw = BigInteger.valueOf(5L), soldCostBasisSol = 0.5, realizedPnlSol = 0.1,
            realizedProceedsSol = 0.6, lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED,
            lastMutationMs = 130L,
        )
        val partial = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.fromApplied8527(
            applied = true, before = before, after = after, operationId = "partial-not-full",
            confirmedConsumedRaw = BigInteger.valueOf(5L), confirmedRemainingRaw = BigInteger.valueOf(5L),
        )
        assertNotNull(partial)
        attempt.workerCompleted9644("CONFIRMED", partial, 130L)
        val receipt = attempt.receipt("FAILED_RETRYABLE", 140L)
        assertEquals("COMPLETED_NO_EXACT_RECEIPT", receipt.workerState9644)
        assertEquals("FULL_EXIT_COMPLETED_NO_EXACT_RECEIPT_9644", receipt.door)
        assertEquals("partial-not-full", receipt.canonicalOperationId9644)
    }

    @Test fun explicitReceiptWinsOverAnUnrelatedLegacyThreadDoorAndKeepsTheFullIdentity() {
        val ts = token(); val attempt = FullExitRefusal9510.begin(ts, ts.position, reason)
        FullExitRefusal9510.within(attempt) { FullExitRefusal9510.note(ts, "CLOSE_LEASE_UNAVAILABLE", nowMs = 110L) }
        RungRefusal9134.begin9134(); RungRefusal9134.door9134("OLD_PARTIAL_DOOR")
        RungRefusal9134.refused9134("BCAT", reason, "FAILED_RETRYABLE", 120L, attempt.receipt("FAILED_RETRYABLE", 120L))
        RungRefusal9134.refused9134("NEXT", reason, "FAILED_RETRYABLE", 130L)
        val line = RungRefusal9134.statusLine9134()
        assertTrue(line, line.contains("CLOSE_LEASE_UNAVAILABLE=1"))
        assertTrue(line, line.contains("FAILED_RETRYABLE=1"))
        assertFalse(line, line.contains("OLD_PARTIAL_DOOR"))
        assertTrue(line, line.contains("mint=${ts.mint} pid=${ts.position.positionId}"))
    }

    @Test fun fractionOneAndVenueBranchesAreWiredWithoutChangingTheirAuthority() {
        val base = File("src/main/kotlin/com/lifecyclebot/engine")
        val executor = base.resolve("Executor.kt").readText()
        val partial = executor.substringAfter("private fun requestPartialSellWithDelivery8527(").substringBefore("// V5.0.8584")
        assertTrue(partial.contains("if (requested8337 >= 1.0 - 1e-9) { fullExitFromPartialDoor8769("))
        val full = executor.substringAfter("private fun fullExitFromPartialDoor8769(").substringBefore("private fun recordUnpricedPartial(")
        assertTrue(full.contains("FullExitRefusal9510.within(attempt9510)"))
        assertTrue(full.contains("expectedLot = lot9510"))
        assertTrue(full.contains("refusal9510 = if (done8769) null else attempt9510.receipt(full8769.name)"))
        assertTrue(executor.contains("FullExitRefusal9510.current()?.takeIf { it.matches(ts.mint, expectedLot) }"))
        assertTrue(executor.contains("FullExitRefusal9510.begin(ts, expectedLot, reason)"))
        assertTrue(executor.contains("val trackedCapture9644 = receiptCapture8527 ?: refusal9510?.capture9644()"))
        assertTrue(executor.contains("refusal9510?.workerCompleted9644(it.name, trackedCapture9644?.receipt)"))
        assertTrue(executor.contains("private fun doSellCore9510"))
        assertTrue(executor.contains("val lot9510 = expectedLot ?: ts.position"))
        assertTrue(executor.contains("doSellCore9510(ts, reason, wallet, walletSol"))
        assertTrue(executor.contains("attempt9510.workerCompleted9644(it.name, capture9510.receipt)"))
        val tracker = base.resolve("FullExitRefusal9510.kt").readText()
        assertTrue(tracker.contains("internal fun capture9644()"))
        assertTrue(tracker.contains("workerCompleted9644(\"CONFIRMED\", receipt)"))
        assertTrue(tracker.contains("if (recorded && (result.terminal ||"))
        assertTrue(tracker.contains("SUPERVISOR_SELL_WAIT_MS_7948"))
        assertTrue(executor.contains("FullExitRefusal9510.result(ts, SellResult.FAILED_RETRYABLE, \"CLOSE_LEASE_UNAVAILABLE\")"))
        val venue = base.resolve("StopMarkConfirm8418.kt").readText()
        assertTrue(venue.contains("FullExitRefusal9510.note(ts, \"STOP_REFUTED_BY_VENUE_8489\""))
        assertTrue(venue.contains("if (!fires && FullExitRefusal9510.current() != null) FullExitRefusal9510.note"))
        assertTrue(venue.contains("return !fires"))
    }

    @Test fun paperBridgeEvidenceNeedsExactWorkerSettlementAndCannotPublish() {
        val id = "PAPER:mint:200:1"
        val ts = token(id,10L,true)
        val attempt = FullExitRefusal9510.begin(ts, ts.position, reason, 100L)
        val before = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position(
            positionId = ts.position.positionId, mode = "paper", mint = ts.mint, symbol = "PQC", lane = "EXPRESS",
            runId = "9644", openedAtMs = ts.position.entryTime, entryCostSol = 1.0,
            remainingQtyRaw = BigInteger.TEN, originalQtyRaw = BigInteger.TEN, soldCostBasisSol = 0.0,
            realizedPnlSol = 0.0, realizedProceedsSol = 0.0, feesSol = 0.0, tokenDecimals = 0,
            lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN,
            lastMutationMs = 100L, quarantineReason = "",
        )
        val after = before.copy(
            remainingQtyRaw = BigInteger.ZERO, soldCostBasisSol = 1.0, realizedPnlSol = -0.3,
            realizedProceedsSol = 0.7, lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED,
            lastMutationMs = 130L,
        )
        val exact = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.fromApplied8527(
            applied = true, before = before, after = after, operationId = "SELL:$id:paper_full_${id}_10",
            confirmedConsumedRaw = BigInteger.TEN, confirmedRemainingRaw = BigInteger.ZERO,
        )
        assertNotNull(exact)
        var delivered = 0
        val carrier = attempt.captureWithDelivery(
            com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Delivery8527 { delivered++; true })
        for (skip in 0..5) {
            val missing = FullExitRefusal9510.begin(ts, ts.position, reason, 100L)
            val slice = when (skip) {
                4 -> null
                5 -> com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.fromApplied8527(
                    true, before, after, "SELL:$id:paper_full_${id}_11", BigInteger.TEN, BigInteger.ZERO)
                else -> exact
            }
            if (skip == 5) assertNotNull(slice)
            missing.observePaperTerminal(skip != 0, skip != 1, skip != 2,
                if (skip == 3) "FAILED" else "GRANTED", slice)
            missing.workerCompleted9644("PAPER_CONFIRMED", null, 125L)
            val row = missing.receipt("WAIT", 126L)
            assertEquals("COMPLETED_NO_EXACT_RECEIPT", row.workerState9644)
            assertTrue(row.canonicalOperationId9644.isEmpty())
        }
        attempt.observePaperTerminal(true, true, true, "GRANTED", exact)
        assertEquals("NOT_STARTED", attempt.receipt("WAIT", 111L).workerState9644)
        attempt.workerCompleted9644("FAILED_RETRYABLE", null, 120L)
        val pending = attempt.receipt("WAIT", 125L)
        assertEquals("COMPLETED_NO_EXACT_RECEIPT", pending.workerState9644)
        assertTrue(pending.canonicalOperationId9644.isEmpty())
        attempt.workerCompleted9644("PAPER_CONFIRMED", null, 140L)
        attempt.workerCompleted9644("PAPER_CONFIRMED", null, 155L)
        val proof = attempt.receipt("PAPER_CONFIRMED", 160L)
        assertEquals("APPLIED_EXACT_RECEIPT", proof.workerState9644)
        assertEquals(exact!!.operationId, proof.canonicalOperationId9644)
        assertEquals(140L, proof.workerCompletedMs9644)
        assertEquals("FAILED_RETRYABLE", proof.firstWorkerAuthority9644)
        assertNull(carrier.receipt)
        assertFalse(proof.confirmsFull("PAPER_CONFIRMED", carrier.receipt))
        assertFalse(carrier.publishSettled8527())
        assertEquals(0, delivered)
        for (other in listOf(token(id,11L,true), token(id,10L,false), token(id+"2",10L,true))) {
            val foreign = FullExitRefusal9510.begin(other, other.position, reason, 110L)
            foreign.observePaperTerminal(true, true, true, "GRANTED", exact)
            foreign.workerCompleted9644(if (other.position.isPaperPosition) "PAPER_CONFIRMED" else "CONFIRMED", null, 140L)
            assertEquals("COMPLETED_NO_EXACT_RECEIPT", foreign.receipt("WAIT", 141L).workerState9644)
        }
        val restart = FullExitRefusal9510.begin(ts, ts.position, reason, 200L)
        restart.workerCompleted9644("PAPER_CONFIRMED", null, 230L)
        assertEquals("COMPLETED_NO_EXACT_RECEIPT", restart.receipt("WAIT", 240L).workerState9644)
    }

    @Test fun paperDelayKeepsItsOriginalDoorAndNeverClaimsAnOperation() {
        val ts = token("PAPER:mint:200:1", 10L, true)
        val attempt = FullExitRefusal9510.begin(ts, ts.position, reason, 100L)
        FullExitRefusal9510.within(attempt) {
            FullExitRefusal9510.note(ts, "PAPER_SETTLE_IN_EXIT_DELAYED", "ageMs=77006 minHoldMs=90000", 101L)
            FullExitRefusal9510.note(ts, "SUPERVISOR_WAIT_TIMEOUT_CONTINUES", nowMs=102L)
        }
        attempt.workerCompleted9644("FAILED_RETRYABLE", null, 104L)
        val r = attempt.receipt("FAILED_RETRYABLE", 105L)
        assertEquals("PAPER_SETTLE_IN_EXIT_DELAYED", r.door)
        assertEquals(101L, r.refusedMs)
        assertEquals("FAILED_RETRYABLE", r.authorityResult)
        assertTrue(r.canonicalOperationId9644.isEmpty())
    }
}
