package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9973 (R510, R511) — 31 Dec 23:55, 5.0.9969 live. Forever (6ycv3s): the curve read that showed the bag 14.9 % under cost,
 * past its 8.95 % stop line, could not answer the stop because it came 1.1 s before the stop's first ask; it was held 11.4 s.
 * Ho6Q8Q: one wallet snapshot without the coin closed the open position in the middle of its trail sale.
 */
class Aate9973FallReadAnswersStopTest {
    @Test fun aReadPastTheLineConfirmsTheStop() {
        assertTrue(StopMarkConfirm8418.venueConfirms9973(-14.874261533465399, -8.954182054751335))   // Forever's 23:55:34 read
        assertFalse(StopMarkConfirm8418.venueConfirms9973(-1.6790414076071718, -8.954182054751335))  // its read before the fall
        assertFalse(StopMarkConfirm8418.venueConfirms9973(-14.9, null))
        assertFalse(StopMarkConfirm8418.venueConfirms9973(null, -8.95))
    }

    @Test fun twoCompleteEmptySnapshotsCloseAHolding() {
        val seen = HashMap<String, Long>()
        val entry = 1_798_724_600_886L
        assertFalse(WalletReconciler.zeroProven9973(seen, "Ho6Q8Q", entry - 1L, entry))   // read before the buy proves nothing
        assertFalse(WalletReconciler.zeroProven9973(seen, "Ho6Q8Q", null, entry))
        assertFalse(WalletReconciler.zeroProven9973(seen, "Ho6Q8Q", entry + 749_000L, entry))  // the first empty snapshot
        assertFalse(WalletReconciler.zeroProven9973(seen, "Ho6Q8Q", entry + 749_000L, entry))  // the same snapshot again
        assertTrue(WalletReconciler.zeroProven9973(seen, "Ho6Q8Q", entry + 764_000L, entry))   // a second, later one
    }

    @Test fun bothStopPathsAskTheFallRead() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/StopMarkConfirm8418.kt").readText()
        assertTrue(src.contains("if (earlierReadConfirms9973(ts, key8631, nowMs, depth9647)) return null"))
        assertTrue(src.contains("if (earlierReadConfirms9973(ts, key9580, nowMs, depth9647)) return true"))
        val rec = File("src/main/kotlin/com/lifecyclebot/engine/WalletReconciler.kt").readText()
        assertTrue(rec.contains("if (!zeroProven9973(zeroSeen9973, ts.mint, evidence9973?.observedAtMs, ts.position.entryTime)) continue"))
    }
}
