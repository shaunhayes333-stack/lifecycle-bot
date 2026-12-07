package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Ledger lock must never synchronously perform the complete journal projection. */
class Aate8794LedgerCompleteIsolationTest {
    @Test fun everySynchronizedEconomicMutationPublishesOffLock() {
        val ledger = File("src/main/kotlin/com/lifecyclebot/engine/truth/PaperAccountLedger6430.kt").readText()
        val publisher = File("src/main/kotlin/com/lifecyclebot/engine/truth/JournalEconomicAuthority6616.kt").readText()
        assertFalse(ledger.contains("JournalEconomicAuthority6616.notifyEconomicMutation(\""))
        for (event in listOf(
            "INITIALIZE", "RESET_6618", "BUY", "ROLLBACK_BUY", "PURGE",
            "SELL", "TREASURY_DEPOSIT_7294", "TREASURY_BACKFUND_7294",
        )) {
            assertTrue("Ledger notification must be asynchronous: $event",
                ledger.contains("notifyEconomicMutationAsync8077(\"$event\")"))
        }
        val async = publisher.substringAfter("fun notifyEconomicMutationAsync8077(")
            .substringBefore("fun refreshAfterDurableJournal()")
        // The revision shares the publication CAS so an in-flight display cannot commit
        // across this mutation. Advancing it must stay cheap and precede the coalesced work.
        assertTrue(async.contains("advanceEconomicRevision9319()"))
        assertTrue(async.contains("snapshotWork8077.request(kind)"))
        assertTrue(async.indexOf("advanceEconomicRevision9319()") <
            async.indexOf("snapshotWork8077.request(kind)"))
        assertFalse(async.contains("publish9319("))
        assertFalse(async.contains("JournalEconomicReplay6619.replay("))
        assertFalse(async.contains("ForensicReconciliation6635.reconcile6635("))
        val advance = publisher.substringAfter("internal fun advanceEconomicRevision9319()")
            .substringBefore("fun notifyEconomicMutationAsync8077(")
        assertTrue(advance.contains("val before = cached.get()"))
        assertTrue(advance.contains("before.copy(revision = before.revision + 1L)"))
        assertTrue(advance.contains("cached.compareAndSet(before, after)"))
        assertFalse(advance.contains("JournalEconomicReplay6619.replay("))
        assertFalse(advance.contains("PaperAccountLedger6430."))
    }
}
