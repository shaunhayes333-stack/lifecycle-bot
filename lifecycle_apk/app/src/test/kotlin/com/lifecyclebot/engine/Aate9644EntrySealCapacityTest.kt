package com.lifecyclebot.engine
import com.lifecyclebot.engine.cortex.CortexEntrySeal8395
import com.lifecyclebot.engine.cortex.CortexEntrySeal8395.State
import org.junit.Assert.*
import org.junit.Test

class Aate9644EntrySealCapacityTest {
    private val key = "synthetic|LIVE|EXPRESS"
    private fun full(pending: Boolean = false) = CortexEntrySeal8395<String>().apply {
        for (i in 1L..4000L) check(seal(key, i, if (pending && i == 1L) null else "original-$i", i))
    }

    @Test fun oldestDuplicateCannotRewriteTheApprovedRead() {
        val s = full()
        val accepted = s.seal(key, 1, "later", 6000)
        assertFalse(accepted)
        assertEquals("original-1", s.resolve(key, 1).read)
        assertEquals(4000, s.size())
    }

    @Test fun unrelatedVersionsSurviveANewestDuplicate() {
        val s = full()
        assertFalse(s.seal(key, 4000, "later", 7000))
        assertEquals(4000, s.size())
        for (i in 1L..4000L) assertEquals("original-$i", s.resolve(key,i).read)
    }

    @Test fun aDuplicateRestoreCannotCompleteAPendingPrediction() {
        val s = full(true)
        s.restore(key, 1, "not the pending forecast", 10_000)
        assertEquals(State.PENDING, s.resolve(key,1).state)
        assertFalse(s.fillExact(key, 1, "late", 5010, 5000))
        assertTrue(s.fillExact(key, 1, "exact", 2, 5000))
        assertEquals("exact", s.resolve(key, 1).read)
    }

    @Test fun newEntryAtLimitKeepsExistingEvictionPolicyAndMode() {
        val s = full()
        assertTrue(s.seal("synthetic|PAPER|EXPRESS", 4000, "paper", 6000))
        assertEquals(3601,s.size())
        for (i in 1L..400L) assertEquals(State.UNSEALED,s.resolve(key,i).state)
        for (i in 401L..4000L) assertEquals("original-$i",s.resolve(key,i).read)
        assertEquals("paper",s.resolve("synthetic|PAPER|EXPRESS",4000).read)
        s.release(key,4000)
        assertEquals(State.UNSEALED,s.resolve(key,4000).state)
        assertEquals("paper",s.resolve("synthetic|PAPER|EXPRESS",4000).read)
    }
}
