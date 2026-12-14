package com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Aate9510FullExitRefusalTest {
    private val reason = "COINEXIT_9452_HARD_STOP_R8_-8PCT"
    private fun token(id: String = "LIVE:mint:one", entry: Long = 10L, paper: Boolean = false) =
        TokenState(mint = "full-mint-9510", position = Position(positionId = id, entryTime = entry, isPaperPosition = paper))
    @After fun clear() { RungRefusal9134.resetForTests9134() }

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
        assertTrue(executor.contains("FullExitRefusal9510.result(ts, SellResult.FAILED_RETRYABLE, \"CLOSE_LEASE_UNAVAILABLE\")"))
        val venue = base.resolve("StopMarkConfirm8418.kt").readText()
        assertTrue(venue.contains("FullExitRefusal9510.note(ts, \"STOP_REFUTED_BY_VENUE_8489\""))
        assertTrue(venue.contains("if (!fires && FullExitRefusal9510.current() != null) FullExitRefusal9510.note"))
        assertTrue(venue.contains("return !fires"))
    }
}
