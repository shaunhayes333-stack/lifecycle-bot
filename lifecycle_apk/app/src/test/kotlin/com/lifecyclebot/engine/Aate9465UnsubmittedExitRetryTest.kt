package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.engine.sell.CloseLease
import com.lifecyclebot.engine.sell.NoSignatureLease8315
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Actual retry owner. The BJL journal motivates liveness; it does not prove which failed attempt had no signature. */
class Aate9465UnsubmittedExitRetryTest {
    private val mint = "BJL6UgRceGFc5JVtX7EPrVQdCbertqNtyVdAFWyHETCH"
    private val reason = "TREASURY_TIME_EXIT_SWEEP"
    private val flights = ArrayList<NoSignatureLease8315.Retry9465>()
    private fun lot(id: String = "LIVE:$mint:74791:4", entry: Long = 1_797_092_809_000L) =
        Position(qtyToken = 3843.369881, entryPrice = 0.001212973279, entryTime = entry,
            costSol = 0.080433, isPaperPosition = false, positionId = id)
    private fun listen() { NoSignatureLease8315.normalRetry9465 = { flights += it } }
    private fun ask(p: Position = lot(), generation: Long = 7L, now: Long = 100_000L) =
        NoSignatureLease8315.retryUnsubmitted9465(mint, p, reason, generation, false, now)

    @After fun cleanup() {
        flights.forEach(NoSignatureLease8315::release9465)
        NoSignatureLease8315.normalRetry9465 = null
        CloseLease.release(mint, "TEST_END")
    }

    @Test fun definitiveOrdinaryFailureKeepsTheNormalCadenceWithoutKeepingABlockingLease() {
        listen()
        assertNotNull(CloseLease.acquire(mint, "BJL6UgRc", reason))
        assertFalse(NoSignatureLease8315.settle8315(mint, reason, "ROUTE_FAILED_NO_SIGNATURE"))
        assertFalse(CloseLease.isLeased(mint))
        assertTrue(ask())
        assertEquals(1, flights.size)
        assertEquals(5_000L, flights.single().dueAtMs - flights.single().queuedAtMs)
        assertFalse("a timer must not re-create a lease", CloseLease.isLeased(mint))
        assertFalse(NoSignatureLease8315.take9465(flights.single(), 104_999L))
        assertTrue(NoSignatureLease8315.take9465(flights.single(), 105_000L))
        assertFalse(NoSignatureLease8315.take9465(flights.single(), 105_001L))
    }

    @Test fun repeatedSignalsCoalesceAndAnOldCompletionCannotEraseTheNextFailedAttempt() {
        listen()
        val p = lot()
        assertTrue(ask(p))
        assertFalse(ask(p, now = 101_000L))
        val old = flights.single()
        assertTrue(NoSignatureLease8315.take9465(old, 105_000L))
        assertTrue(ask(p, now = 106_000L))
        val next = flights.last()
        NoSignatureLease8315.release9465(old)
        assertTrue(NoSignatureLease8315.take9465(next, 111_000L))
    }

    @Test fun partialQuantityDoesNotTransferTheRetryToAReentryOrAnotherRuntime() {
        listen(); val p = lot(); assertTrue(ask(p)); val f = flights.single()
        fun current(q: Position = p, generation: Long = 7L, paper: Boolean = false, running: Boolean = true) =
            NoSignatureLease8315.current9465(f, mint, q, generation, paper, running)
        assertTrue(current())
        assertTrue("same-position partial remains owned", current(p.copy(qtyToken = 1900.0, partialSoldPct = 50.0)))
        assertFalse(current(p.copy(positionId = "LIVE:$mint:74791:5")))
        assertFalse(current(p.copy(entryTime = p.entryTime + 1)))
        assertFalse(current(p.copy(qtyToken = 0.0)))
        assertFalse(current(p.copy(isPaperPosition = true)))
        assertFalse(current(generation = 8L))
        assertFalse(current(paper = true))
        assertFalse(current(running = false))
        assertFalse(NoSignatureLease8315.current9465(f, mint + "different", p, 7L, false, true))
    }

    @Test fun fullMintSeparatesEvenWhenThePositionSuffixIsTheSame() {
        listen(); val p = lot("same-local-suffix")
        assertTrue(ask(p))
        assertTrue(NoSignatureLease8315.retryUnsubmitted9465(mint + "X", p, reason, 7L, false, 100_000L))
        assertEquals(2, flights.size)
        assertTrue(NoSignatureLease8315.take9465(flights[0], 105_000L))
        assertTrue(NoSignatureLease8315.take9465(flights[1], 105_000L))
    }

    @Test fun aSignedOrUnknownFinalityAttemptNeverUsesTheUnsubmittedRetry() {
        listen()
        assertFalse(NoSignatureLease8315.eligible9465(reason, "ROUTE_FAILED_NO_SIGNATURE", true, false))
        assertFalse(NoSignatureLease8315.retryUnsubmitted9465(mint, lot(), reason, 7L, true))
        for (outcome in listOf("WAITING_BALANCE_PROOF", "FAILED_RETRYABLE", "SIGNAL_INVALIDATED", "CONFIRMED", "ALREADY_CLOSED", "FAILED_FATAL"))
            assertFalse(outcome, NoSignatureLease8315.eligible9465(reason, outcome, false, false))
        assertTrue(flights.isEmpty())
    }

    @Test fun emergencyPaperMissingIdentityAndUnknownGenerationKeepTheirExistingOwners() {
        listen()
        assertFalse(NoSignatureLease8315.retryUnsubmitted9465(mint, lot(), "PROTECTIVE_EXIT_CATASTROPHE_6450_RISKCLOCK", 7L, false))
        assertFalse(ask(lot().copy(isPaperPosition = true)))
        assertFalse(ask(lot().copy(entryTime = 0L)))
        assertFalse(ask(generation = -1L))
        assertTrue(flights.isEmpty())
    }

    @Test fun aMissingOrRejectedWorkerDoesNotLeakTheRetryClaim() {
        NoSignatureLease8315.normalRetry9465 = null
        assertFalse(ask())
        NoSignatureLease8315.normalRetry9465 = { throw IllegalStateException("worker unavailable") }
        assertFalse(ask())
        listen(); assertTrue(ask())
        NoSignatureLease8315.release9465(flights.single())
        assertTrue(ask(now = 200_000L))
    }

    @Test fun executorOnlySchedulesTheDefinitiveProviderFailureAndWorkerRevalidatesTheLot() {
        val executor = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val call = "NoSignatureLease8315.retryUnsubmitted9465("
        assertEquals("one producer, not dust or proof-wait returns", 1, executor.split(call).size - 1)
        val producer = executor.substringAfter("if (routeCls == com.lifecyclebot.engine.sell.SellRouteErrorClassifier.Class.NO_SIGNATURE)")
            .substringBefore("return SellResult.ROUTE_FAILED_NO_SIGNATURE")
        assertTrue(producer.contains(call))
        assertTrue(producer.contains("SignedTxLedger8085.unresolvedFor(ts.mint, \"SELL\")"))
        assertTrue(producer.contains("TradeVerifier.activeSellSig(ts.mint)"))
        assertTrue("capture before provider waits, never relabel a failure after restart",
            executor.indexOf("val routeGeneration9465 = BotRuntimeController.currentGeneration()") < executor.indexOf(call))
        assertTrue(producer.contains("ts.mint, pos, reason, routeGeneration9465, signatureMayLand9465"))
        val service = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val worker = service.substringAfter("private fun normalUnsubmittedSell9465(").substringBefore("private val RAPID_WAKE_PCT_8008")
        assertTrue(worker.contains("expectedLot = retry.lot"))
        assertTrue(worker.contains("if (!current9465() || pendingSignature9465()) return@launch"))
        assertTrue(worker.indexOf("val sol9465 = wallet.getSolBalance()") < worker.lastIndexOf("if (!current9465() || pendingSignature9465()) return@launch"))
        assertTrue(service.contains("NoSignatureLease8315.normalRetry9465 = { normalUnsubmittedSell9465(it) }"))
        assertTrue(service.substringAfter("override fun onDestroy()").contains(
            "if (instance === this) com.lifecyclebot.engine.sell.NoSignatureLease8315.normalRetry9465 = null"))
    }
}
