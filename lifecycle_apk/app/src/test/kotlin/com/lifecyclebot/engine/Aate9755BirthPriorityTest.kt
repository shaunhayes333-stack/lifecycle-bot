package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BirthHydrationRequests9310
import com.lifecyclebot.engine.truth.TokenBirthHydrator7441.BirthWalk9755
import com.lifecyclebot.engine.truth.TokenBirthHydrator7441.NewestFirstQueue8509
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class Aate9755BirthPriorityTest {
    private val held = BirthHydrationRequests9310()
    private fun task(mint: String, facts: Boolean = false) = object : BirthWalk9755 {
        override val ticket = held.admit(mint, facts, 2L)!!
        override fun run() { error("Queue operations must never perform a network read") }
    }

    @Test fun lanePromotesOneTicketPastNewerAgeReads() {
        val q = NewestFirstQueue8509(180)
        val judged = task("judged")
        q.offer(judged)
        val ages = List(179) { task("age-$it").also { w -> assertTrue(q.offer(w)) } }
        repeat(3) { assertTrue(held.promote("judged", 9L)) }
        assertSame(judged, q.poll(1L, TimeUnit.SECONDS))
        assertEquals(BirthHydrationRequests9310.Purpose(true, 9L), held.begin(judged.ticket))
        assertFalse(held.finish(judged.ticket))
        assertEquals(179, held.size)
        for (w in ages.asReversed()) assertSame(w, q.poll())
        assertNull(q.poll())
    }

    @Test fun saturationProtectsPromotedWorkAndStillEvictsTheOldestOrdinaryRead() {
        val q = NewestFirstQueue8509(3)
        val promoted = task("promoted")
        val older = task("older")
        val newer = task("newer")
        q.offer(promoted)
        q.offer(older)
        q.offer(newer)
        held.promote("promoted", 3L)
        assertSame(older, q.pollLast())
        val fresh = task("fresh", true)
        assertTrue(q.offer(fresh))
        assertSame(fresh, q.take())
        assertSame(promoted, q.take())
        assertSame(newer, q.take())
    }

    @Test fun storedRecheckCannotEvictLiveOrStealPriority() {
        val saved = task("saved")
        val q = NewestFirstQueue8509(2) { it === saved }
        val facts = task("facts", true)
        val age = task("age")
        q.offer(facts)
        q.offer(age)
        assertFalse(q.admitAfterRejection8287(saved).accepted)
        assertTrue(held.promote("age", 2L))
        val overflow = q.admitAfterRejection8287(task("overflow"))
        assertFalse(overflow.accepted)
        assertNull(overflow.evicted)
        assertSame(age, q.poll())
        assertTrue(q.offer(saved))
        assertSame(facts, q.poll())
        assertSame(saved, q.poll())
    }

    @Test fun aNewFactsRequestCanEvictOlderFactsWhenThereIsNoOrdinaryWork() {
        val q = NewestFirstQueue8509(2)
        val older = task("older", true)
        val later = task("later", true)
        val latest = task("latest", true)
        assertTrue(q.offer(older))
        assertTrue(q.offer(later))
        val result = q.admitAfterRejection8287(latest)
        assertTrue(result.accepted)
        assertSame(older, result.evicted)
        assertSame(latest, q.poll())
        assertSame(later, q.poll())
    }
}
