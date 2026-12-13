package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ReconciliationPassRunner9304
import com.lifecyclebot.engine.truth.ReconciliationPublication8372
import com.lifecyclebot.engine.truth.SettlementWake9472
import org.junit.Assert.*
import org.junit.Test

class Aate9472SettlementWakeTest {
    @Test fun settlementBeforeRegistrationStillWakesExactlyOnce() {
        val wake = SettlementWake9472()
        val generation = wake.beforeRead()
        var requests = 0
        wake.settled()
        wake.awaitSettlement(generation) { requests++ }
        wake.settled()
        assertEquals(1, requests)
    }
    @Test fun unchangedIncompletePassDoesNotPollOrPublish() {
        val wake = SettlementWake9472()
        val publication = ReconciliationPublication8372()
        val queued = mutableListOf<Runnable>()
        var passes = 0
        val runner = ReconciliationPassRunner9304<String>(publication, { queued.add(it) }, {
            assertNull(it)
            passes++
            val lease = publication.claim("same")!!
            publication.finish(lease, "same", false)
            false
        })
        repeat(4) { wake.awaitSettlement(wake.beforeRead()) { runner.requestAfterSettlement9472() } }
        assertTrue(queued.isEmpty())
        wake.settled()
        wake.settled()
        assertEquals(0, passes)
        assertEquals(1, queued.size)
        queued.removeAt(0).run()
        assertEquals(1, passes)
        assertTrue(queued.isEmpty())
        assertNotNull(publication.claim("same"))
    }
    @Test fun resetAndUnrelatedCommitsDoNothing() {
        val wake = SettlementWake9472()
        wake.settled()
        var resumed = false
        wake.awaitSettlement(wake.beforeRead()) { resumed = true }
        wake.clear()
        wake.settled()
        assertFalse(resumed)
    }
}
