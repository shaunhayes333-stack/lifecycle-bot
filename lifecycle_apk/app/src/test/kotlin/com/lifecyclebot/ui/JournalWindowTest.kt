package com.lifecyclebot.ui

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class JournalWindowTest {
    @Test fun completeHistoryWithoutAccumulatingViews() {
        for (n in listOf(0, 1, 29, 30, 31, 60, 61, 4999, 5000)) {
            val expected = (0 until n).toList()
            val pages = (0..JournalWindow.of(n, Int.MAX_VALUE).index).map {
                val p = JournalWindow.of(n, it)
                assertTrue(p.end - p.start in 0..30)
                expected.subList(p.start, p.end)
            }
            assertEquals(expected, pages.flatten())
            assertEquals(expected.asReversed(), pages.asReversed().flatMap { it.asReversed() })
        }
        assertEquals(0, JournalWindow.of(1, 166).index)
        assertEquals(0, JournalWindow.of(32, -1).start)
    }

    @Test fun correctionWithSameCountAndNewestStillNeedsRendering() {
        assertFalse(JournalWindow.reusable(8, 7, 5000, 5000, "live", "live"))
        assertFalse(JournalWindow.reusable(8, 8, 5000, 5000, "paper", "live"))
        assertFalse(JournalWindow.reusable(-1, -1, 5, 5, null, null))
        assertFalse(JournalWindow.reusable(8, 8, -1, -1, null, null))
        assertTrue(JournalWindow.reusable(8, 8, 5000, 5000, "live", "live"))
    }

    @Test fun sameTimeMayBelongToDifferentReceipts() {
        val k = JournalRowKey("live", "mint", "first", "PARTIAL_SELL", 100, "A")
        val seen = hashSetOf(k)
        assertFalse(seen.add(k.copy()))
        assertTrue(seen.add(k.copy(mode = "paper")))
        assertTrue(seen.add(k.copy(lot = "next")))
        assertTrue(seen.add(k.copy(signature = "B")))
        assertTrue(seen.add(k.copy(side = "SELL")))
        assertTrue(seen.add(k.copy(mint = "Mint")))
    }

    @Test fun staleOrBackgroundQueriesCannotReplaceCurrentSeverity() {
        val requests = DisplayRequests()
        val old = requests.next()
        val selected = requests.next()
        assertFalse(requests.current(old))
        assertTrue(requests.current(selected))
        requests.invalidate()
        assertFalse(requests.current(selected))
        assertTrue(requests.current(requests.next()))
    }

    @Test fun activitiesUseTheBoundedReadersAndEverySeverityIsAvailable() {
        val main = File("src/main")
        val ui = File(main, "kotlin/com/lifecyclebot/ui")
        val error = File(ui, "ErrorLogActivity.kt").readText()
        val layout = File(main, "res/layout/activity_error_log.xml").readText()
        for ((id, level) in listOf("All" to "DEBUG", "Info" to "INFO", "Warn" to "WARN", "Err" to "ERROR", "Crash" to "CRASH")) {
            assertTrue(layout.contains("@+id/sev$id\""))
            assertTrue(error.contains("R.id.sev$id) to ErrorLogger.Level.$level"))
        }
        assertFalse(layout.contains("<Spinner"))
        assertTrue(error.contains("Channel.CONFLATED"))
        assertTrue(error.contains("selection.current(request) && !isFinishing && !isDestroyed"))
        val journal = File(ui, "JournalActivity.kt").readText()
        assertTrue(journal.contains("entries.subList(page.start, page.end)"))
        assertTrue(journal.contains("seenKeys.add(key(t))"))
        assertTrue(journal.indexOf("lastRenderedRev8015 = revision") > journal.indexOf("renderJournalBody(filtered, stats)"))
        assertTrue(journal.substringAfter("override fun onStop()").substringBefore("super.onStop()").contains("pollJob?.cancel()"))
    }
}
