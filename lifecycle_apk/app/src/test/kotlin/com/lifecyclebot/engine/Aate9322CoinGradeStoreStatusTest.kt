package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinGrades9286
import org.junit.Assert.*
import org.junit.Test

/** The report consumer's persistent identity contract survives added queue diagnostics. */
class Aate9322CoinGradeStoreStatusTest {
    // ci/runtime_device_checks_8418.py uses this exact identity token to compare restarts.
    private val persistentToken = Regex("coinGradeStore\\[identity=([0-9a-f]{32})\\]")

    private fun withIdentity(identity: String, block: () -> Unit) {
        val slot = CoinGrades9286::class.java.getDeclaredField("storeIdentity9320").apply { isAccessible = true }
        val old = slot.get(null)
        try { slot.set(null, identity); block() } finally { slot.set(null, old) }
    }

    @Test fun loaded_identity_remains_readable_without_losing_queue_diagnostics() {
        val identity = "0dd60f95b5cb6dcad22a423f2f8ba687"
        withIdentity(identity) {
            val status = CoinGrades9286.storeStatus()
            val token = requireNotNull(persistentToken.find(status)) { "runtime restart reader cannot find the store" }
            assertEquals(identity, token.groupValues[1])
            val queue = status.substring(token.range.last + 1)
            for (field in listOf("pending", "producerWaiting", "producerWaits", "producerWaitMs", "producerWaitMaxMs", "producerInterrupts")) {
                assertTrue("missing independent queue field $field", Regex("\\b$field=\\d+\\b").containsMatchIn(queue))
            }
        }
    }

    @Test fun unloaded_store_is_unavailable_and_status_does_not_load_sqlite() {
        val owner = CoinGrades9286::class.java
        val delegates = listOf("store\$delegate", "storeIdentity\$delegate").map { name ->
            owner.getDeclaredField(name).apply { isAccessible = true }.get(null) as Lazy<*>
        }
        val before = delegates.map { it.isInitialized() }
        withIdentity("NOT_LOADED") {
            val status = CoinGrades9286.storeStatus()
            assertNull("unknown identity must not certify restart continuity", persistentToken.find(status))
            assertTrue(status.contains("identity=NOT_LOADED"))
            assertTrue(status.contains("pending="))
        }
        assertEquals("a report must not open SQLite", before, delegates.map { it.isInitialized() })
    }
}
