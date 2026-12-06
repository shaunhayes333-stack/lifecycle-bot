package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FormingRunProof9302
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class Aate9302FormingDiagnosticsTest {
    private val at = 1_800_000_000_000L
    private val due = at + FormingRunProof9302.DUE_MS
    private val lane = "MOONSHOT"

    private fun field(name: String) = PerCoinTruth9256::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun book() = field("formingProof9302").get(null) as FormingRunProof9302
    private fun written() = field("formingWritten9302").get(null) as AtomicLong
    private fun queued() = field("formingWriteQueued9302").get(null) as AtomicBoolean

    @Before fun reset() { PerCoinTruth9256.resetForTest9256(); queued().set(false) }
    @After fun cleanup() { PerCoinTruth9256.resetForTest9256(); queued().set(false) }

    private fun mint(i: Int): String {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        return "1".repeat(31) + if (i < 58) alphabet[i] else "${alphabet[i / 58]}${alphabet[i % 58]}"
    }

    private fun completedHundred() {
        repeat(100) { assertTrue(book().offer(mint(it + 1), lane, at, true)) }
        book().due(due).forEachIndexed { i, entry -> assertTrue(book().complete(entry, if (i % 2 == 0) 15.0 else 25.0, due)) }
    }

    @Test fun notLoadedRemainsUnknownAndTheActualReportSupplierDoesNotLoadOrGrade() {
        assertTrue(book().offer(mint(1), lane, at, true))
        field("formingLoaded9302").setBoolean(null, false)
        val before = book().encode()
        val workerBefore = field("worker").get(null)
        val snapshot = PerCoinTruth9256.formingDiagnostics9302(due)
        val payload = AutoDiagnostics9302.formingProofPayload9302(snapshot)
        val report = TradePath9074.newestLazy9276().first().invoke()
        assertEquals(due, snapshot.sampledAtMs)
        assertFalse(snapshot.loaded)
        assertTrue(snapshot.lanes.isEmpty())
        assertEquals("NOT_LOADED", payload.getString("state"))
        assertTrue(payload.isNull("bookRevision"))
        assertTrue(payload.isNull("writtenRevision"))
        assertTrue(payload.isNull("writePending"))
        assertTrue(report.startsWith("formingRunProof9302["))
        assertTrue(report.contains("state=NOT_LOADED"))
        assertFalse(field("formingLoaded9302").getBoolean(null))
        assertEquals(before, book().encode())
        assertSame(workerBefore, field("worker").get(null))
        assertEquals(0L, written().get())
        assertFalse(queued().get())
    }

    @Test fun statisticallyValidButUndurableProofIsReportedWithoutPromotingIt() {
        completedHundred()
        val before = book().encode()
        val snapshot = PerCoinTruth9256.formingDiagnostics9302(due)
        val s = snapshot.lanes.single { it.lane == lane }
        val side = book().evidence(lane, due).side
        assertEquals(100L, s.n)
        assertEquals(side.mean(), s.meanNetPct!!, 0.0)
        assertEquals(side.mean() - 2.0 * Math.sqrt(side.variance() / side.n), s.lowerBoundNetPct!!, 0.0)
        assertEquals(PerCoinTruth9256.passProvenPure9257(side), s.statisticallyProven)
        assertTrue(s.statisticallyProven)
        assertFalse(s.durable)
        assertFalse(s.proven)
        assertTrue("an idle or failed writer still leaves an outstanding revision", snapshot.writePending)
        assertFalse(snapshot.writeQueuedOrRunning)
        queued().set(true)
        assertTrue(PerCoinTruth9256.formingDiagnostics9302(due).writeQueuedOrRunning)
        written().set(book().revision())
        val saved = PerCoinTruth9256.formingDiagnostics9302(due)
        assertFalse(saved.writePending)
        assertTrue("a finishing queued writer is not an outstanding durable revision", saved.writeQueuedOrRunning)
        assertTrue(saved.lanes.single { it.lane == lane }.proven)
        assertEquals(before, book().encode())
    }

    @Test fun maturityAndMissingCoverageRemainSeparateFromStatisticsAndPersistence() {
        completedHundred()
        assertTrue(book().offer(mint(101), lane, due, true))
        written().set(book().revision())
        val immature = PerCoinTruth9256.formingDiagnostics9302(due).lanes.single { it.lane == lane }
        assertEquals(1, immature.pending)
        assertEquals(0, immature.unresolvedMatured)
        assertTrue(immature.proven)
        val matureAt = due + FormingRunProof9302.DUE_MS
        val before = book().encode()
        val mature = PerCoinTruth9256.formingDiagnostics9302(matureAt).lanes.single { it.lane == lane }
        assertEquals(1, mature.pending)
        assertEquals(0, mature.missing)
        assertEquals(1, mature.unresolvedMatured)
        assertTrue(mature.statisticallyProven)
        assertTrue(mature.durable)
        assertFalse(mature.proven)
        assertEquals("diagnostics cannot grade the now-mature identity", before, book().encode())
        assertTrue(book().complete(book().due(matureAt).single(), null, matureAt))
        written().set(book().revision())
        val missing = PerCoinTruth9256.formingDiagnostics9302(matureAt)
        val m = missing.lanes.single { it.lane == lane }
        assertEquals(0, m.pending)
        assertEquals(1, m.missing)
        assertEquals(1, m.unresolvedMatured)
        assertFalse(m.proven)
        val json = AutoDiagnostics9302.formingProofPayload9302(missing)
        val row = (0 until json.getJSONArray("lanes").length()).map { json.getJSONArray("lanes").getJSONObject(it) }
            .single { it.getString("lane") == lane }
        assertEquals(matureAt, json.getLong("sampledAtMs"))
        assertEquals(100L, row.getLong("n"))
        assertEquals(1, row.getInt("missing"))
        assertEquals(1, row.getInt("unresolvedMatured"))
        assertTrue(row.getBoolean("durable"))
        assertFalse(row.getBoolean("proven"))
    }

    @Test fun futureGradesCannotAppearInAnEarlierDiagnosticClock() {
        completedHundred()
        written().set(book().revision())
        val snapshot = PerCoinTruth9256.formingDiagnostics9302(due - 1L)
        val s = snapshot.lanes.single { it.lane == lane }
        assertEquals(0L, s.n)
        assertEquals(100, s.pending)
        assertNull(s.meanNetPct)
        assertNull(s.lowerBoundNetPct)
        assertFalse(s.proven)
    }

    @Test fun oldPooledCountsCannotBecomeProofOrExpandTheFixedThreeLanePayload() {
        repeat(500) { PerCoinTruth9256.sideForTest9256("FORMING_RUN_PASS_OLD_$it").add(1000.0) }
        val snapshot = PerCoinTruth9256.formingDiagnostics9302(due)
        assertEquals(FormingRunProof9302.LANES, snapshot.lanes.map { it.lane }.toSet())
        assertEquals(3, snapshot.lanes.size)
        assertTrue(snapshot.lanes.all { it.n == 0L && !it.proven })
        val json = AutoDiagnostics9302.formingProofPayload9302(snapshot)
        assertFalse(json.getBoolean("legacyPooledAuthority"))
        assertEquals(3, json.getJSONArray("lanes").length())
        repeat(3) { i ->
            val s = json.getJSONArray("lanes").getJSONObject(i)
            assertTrue(s.isNull("meanNetPct"))
            assertTrue(s.isNull("lowerBoundNetPct"))
        }
        val report = TradePath9074.newestLazy9276().first().invoke()
        assertTrue(report.startsWith("formingRunProof9302["))
        assertTrue(report.contains("legacyPooledAuthority=false"))
        for (l in FormingRunProof9302.LANES) assertTrue("all three lane records survive the old 900-character clip", report.contains("$l{n=0"))
        assertTrue(report.endsWith("currentExecutableCostStillBinds=true]"))
        assertTrue("fixed three-lane status is bounded", report.length <= 2048)
    }
}
