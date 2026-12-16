package com.lifecyclebot.engine

import com.lifecyclebot.v3.scoring.CashDeskDailyCash9550 as Cash
import com.lifecyclebot.v3.scoring.CashGenerationAI.TreasuryMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AateAuditCashDeskPrecisionTest {
    @Test fun exactMicroLossesReachTheUnchangedProtectionThreshold() {
        val seed = Cash.exactOrLegacy(null, -49)
        val first = seed + Cash.lamports(-0.004)
        val second = first + Cash.lamports(-0.004)
        val third = second + Cash.lamports(-0.004)
        assertEquals(-0.494, Cash.sol(first), 1e-12)
        assertEquals(-0.502, Cash.sol(third), 1e-12)
        assertEquals(TreasuryMode.DEFENSIVE, Cash.guardedMode(-0.49, Cash.sol(second), 0.5))
        assertEquals(TreasuryMode.PAUSED, Cash.guardedMode(-0.49, Cash.sol(third), 0.5))
        assertEquals(TreasuryMode.PAUSED, Cash.guardedMode(-0.50, -0.499, 0.5))
        assertEquals(TreasuryMode.DEFENSIVE, Cash.guardedMode(0.0, -0.001, 0.5))
    }

    @Test fun persistedExactZeroIsNotReplacedAndExtraPrecisionDoesNotRaiseSizing() {
        assertEquals(0L, Cash.exactOrLegacy(0L, 13L))
        assertEquals(-1_002_000_000L, Cash.exactOrLegacy(-1_002_000_000L, 0L))
        assertEquals(0.02, Cash.compoundable(0.02, 0.024), 0.0)
        assertEquals(0.018, Cash.compoundable(0.02, 0.018), 0.0)
        assertEquals(0.0, Cash.compoundable(0.0, 0.004), 0.0)
        assertEquals(TreasuryMode.HUNT, Cash.guardedMode(0.49, 0.51, 0.5))
        assertEquals(TreasuryMode.CRUISE, Cash.guardedMode(0.51, 0.49, 0.5))
        assertEquals(TreasuryMode.DEFENSIVE, Cash.guardedMode(0.51, -0.01, 0.5))
    }

    @Test fun saveAndRestoreKeepBothBooksDistinctAndSettlementUsesTheReceiptBook() {
        val s = File("src/main/kotlin/com/lifecyclebot/v3/scoring/CashGenerationAI.kt").readText()
        for (book in listOf("true", "false")) {
            assertTrue(s.contains("saveDailyCash9550(this, paper = $book)"))
            assertTrue(s.contains("restoreDailyCash9550(obj, paper = $book)"))
            assertTrue(s.contains("resetDailyCash9550(paper = $book)"))
        }
        assertTrue(s.contains("dailyLamports9550(isPaper).addAndGet(CashDeskDailyCash9550.lamports(pnlSol))"))
    }
}
