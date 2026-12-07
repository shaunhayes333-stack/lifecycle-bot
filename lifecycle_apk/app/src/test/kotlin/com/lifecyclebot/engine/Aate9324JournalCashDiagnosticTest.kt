package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalPaperReplay6464
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.JournalEconomicReplay6619 as Replay
import com.lifecyclebot.engine.truth.PaperAccountLedger6430 as Ledger
import com.lifecyclebot.engine.truth.RevisionedReplayMemo8372
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Whole-history journal cash includes the treasury; the diagnostic must compare the same owned cash. */
class Aate9324JournalCashDiagnosticTest {
    @Before fun setup() {
        Replay.resetForTest()
        CanonicalPaperReplay6464.resetForTest()
        Ledger.resetForTest()
        Ledger.initialize(10.0)
    }

    @After fun cleanup() {
        Replay.resetForTest()
        CanonicalPaperReplay6464.resetForTest()
        Ledger.resetForTest()
    }

    private fun publish(cash: Double) {
        Replay::class.java.getDeclaredMethod("publishLedgerDivergence7343", Double::class.javaPrimitiveType,
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType).apply { isAccessible = true }.invoke(Replay, cash, 1, 1, 0, 0)
    }

    private fun body(): String = File("src/main/kotlin/com/lifecyclebot/engine/truth/JournalEconomicReplay6619.kt")
        .readText().substringAfter("private fun publishLedgerDivergence7343(")
        .substringBefore("internal fun terminalRemainder8760")

    @Test fun aTreasuryTransferDoesNotCreateMissingJournalCash() {
        publish(10.0)
        assertEquals(0.0, Replay.latestLedgerDivergenceSol(), 1e-9)
        assertEquals(0.019382, Ledger.moveCashToTreasury7294(0.019382, "9324-diagnostic"), 1e-9)
        assertEquals(9.980618, Ledger.cashSol(), 1e-9)
        publish(10.0)
        assertEquals(0.0, Replay.latestLedgerDivergenceSol(), 1e-9)
        Ledger.moveTreasuryToCash7294(0.019382, "9324-diagnostic")
        publish(10.0)
        assertEquals(0.0, Replay.latestLedgerDivergenceSol(), 1e-9)
    }

    @Test fun missingCashStillProducesTheActualDeficitWithTreasuryPresent() {
        // A ledger debit without the matching journal row must remain visible.
        Ledger.setForTest8924(10.0, 9.75, 0.25)
        Ledger.moveCashToTreasury7294(0.019382, "9324-diagnostic")
        val before = PipelineHealthCollector.labelCountSnapshot("PAPER_LEDGER_VS_JOURNAL_DIVERGENCE_6619")
        publish(10.0)
        assertEquals(-0.25, Replay.latestLedgerDivergenceSol(), 1e-9)
        assertEquals(before + 1, PipelineHealthCollector.labelCountSnapshot("PAPER_LEDGER_VS_JOURNAL_DIVERGENCE_6619"))
    }

    @Test fun bothCashBucketsComeFromExactlyOneAtomicSnapshot() {
        val source = body()
        assertEquals(1, Regex("PaperAccountLedger6430\\.snapshotAtomic6643\\(\\)").findAll(source).count())
        assertTrue(source.contains("val ledgerCash = ledger9324.cashSol + ledger9324.treasurySol"))
        assertFalse(source.contains("PaperCapitalAuthority6577.cashSol()"))
        assertFalse(source.contains("treasurySol7294()"))
    }

    @Test fun aMemoHitRefreshesTheDiagnosticWithoutChangingTheReplayValue() {
        val revision = TradeHistoryStore.journalRevision7343()
        val quarantine = CanonicalPositionAuthority6441.quarantinedPositionIds6635("paper")
        val key = "$revision|10.0|${quarantine.size}:${quarantine.hashCode()}"
        val result = Replay.ReplayResult(10.0, 0.0, 0.0, 0.0, 10.0, 10.0, 0, 0, 0, 0,
            System.currentTimeMillis(), journalRevision8358 = revision)
        @Suppress("UNCHECKED_CAST")
        val memo = Replay::class.java.getDeclaredField("replayMemo8372").apply { isAccessible = true }
            .get(Replay) as RevisionedReplayMemo8372<Replay.ReplayResult>
        assertTrue(memo.publish(key, revision, result))
        Ledger.moveCashToTreasury7294(0.019382, "9324-diagnostic")
        assertSame(result, Replay.replay())
        assertEquals(0.0, Replay.latestLedgerDivergenceSol(), 1e-9)
        Ledger.setForTest8924(10.0, Ledger.cashSol() - 0.25, 0.25)
        assertSame(result, Replay.replay())
        assertEquals(-0.25, Replay.latestLedgerDivergenceSol(), 1e-9)
        assertEquals(10.0, result.cashSol, 0.0)
    }

    @Test fun anUnavailableAtomicReadCannotUseAZeroOrJournalCashFallback() {
        val source = body()
        val capture = source.indexOf("val ledger9324 = PaperAccountLedger6430.snapshotAtomic6643()")
        val publish = source.indexOf("ledgerDivergenceLast.set(delta)")
        assertTrue(source.indexOf("try {") < capture && capture < publish)
        assertTrue(source.contains("} catch (_: Throwable) {}"))
        assertFalse(source.contains("?: 0.0"))
        assertFalse(source.contains("?: cash"))
        assertEquals(1, Regex("ledgerDivergenceLast\\.set\\(").findAll(source).count())
    }
}
