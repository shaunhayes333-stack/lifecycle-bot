package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ReconcileLineageLedger8144
import java.math.BigInteger
import org.junit.Assert.*
import org.junit.Test

class Aate9100LossLineageTest {
    @Test fun walletAdoptionCannotImposeTheBotsLongLossMemory() {
        val ledger = ReconcileLineageLedger8144
        val mint = "Bq8t7KDUF6iABDCywSLRWV9JU69TjT79qb5PLqe5pump"
        fun record(id: String, run: String) = ledger.note8144(id, mint, "live", BigInteger.TEN, 0.04,
            "CHAIN", run, "fill", false)
        try {
            ledger.resetForTest8144()
            assertFalse(RebuyLockout8019.hasEntryForLoss9100(mint, ""))
            record("adopted9100", "WALLET_RECOVERY")
            record("bought9100", "EXECUTOR")
            assertFalse(RebuyLockout8019.hasEntryForLoss9100(mint, "adopted9100"))
            assertTrue(RebuyLockout8019.hasEntryForLoss9100(mint, "bought9100"))
            assertFalse(RebuyLockout8019.hasEntryForLoss9100("C7LySzSkWge4mXbB9eW3jtnZJEYC9bRKSoiCA3ukpump", "bought9100"))
        } finally { ledger.resetForTest8144() }
    }
}
