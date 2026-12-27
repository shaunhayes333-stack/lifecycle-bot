package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.BirthHydrationRequests9310
import com.lifecyclebot.engine.truth.TokenBirthHydrator7441
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class Aate8509BirthPriorityTest {
    private class TicketWalk(val ticket: BirthHydrationRequests9310.Ticket) : Runnable {
        override fun run() = Unit
    }

    @Test fun duplicateStoredRequestCannotDemoteALiveWalk() {
        val q = TokenBirthHydrator7441.NewestFirstQueue8509(2) { (it as TicketWalk).ticket.recheck }
        val requests = BirthHydrationRequests9310()
        val live = requests.admit("live", false, 0L)!!
        assertNull(requests.admit("live", false, 0L, recheck = true))
        assertFalse(live.recheck)
        val stored = requests.admit("stored", false, 0L, recheck = true)!!
        assertTrue(q.offer(TicketWalk(stored)))
        assertTrue(q.offer(TicketWalk(live)))
        val otherLive = requests.admit("other-live", false, 0L)!!
        val result = q.admitAfterRejection8287(TicketWalk(otherLive))
        assertSame(stored, (result.evicted as TicketWalk).ticket)
        assertSame(otherLive, (q.poll() as TicketWalk).ticket)
        assertSame(live, (q.poll() as TicketWalk).ticket)
    }

    @Test fun liveBirthPriorityPromotesTheExactStoredTicketOnlyOnce() {
        val q = TokenBirthHydrator7441.NewestFirstQueue8509(2) { (it as TicketWalk).ticket.recheck }
        var promotions = 0
        val requests = BirthHydrationRequests9310 { ticket ->
            if (q.promoteFirstMatching9515 { (it as TicketWalk).ticket === ticket }) promotions++
        }
        val live = requests.admit("other-live", false, 0L)!!
        val stored = requests.admit("promoted", false, 0L, recheck = true)!!
        assertTrue(q.offer(TicketWalk(live)))
        assertTrue(q.offer(TicketWalk(stored)))
        assertTrue(requests.promote("promoted", 0L, launchFacts = false))
        assertNull(requests.admit("promoted", false, 0L, recheck = true))
        assertTrue(requests.promote("promoted", 42L))
        assertEquals(1, promotions)
        assertFalse(stored.recheck)
        assertSame(stored, (q.poll() as TicketWalk).ticket)
        assertEquals(BirthHydrationRequests9310.Purpose(true, 42L), requests.begin(stored))
        assertFalse(requests.finish(stored))
        assertEquals(1, requests.size)
    }

    @Test fun completedOrDroppedTicketCannotLeaveStoredPriorityOnItsReplacement() {
        val requests = BirthHydrationRequests9310()
        val completed = requests.admit("mint", false, 0L, recheck = true)!!
        assertNotNull(requests.begin(completed))
        assertFalse(requests.finish(completed))
        val dropped = requests.admit("mint", false, 0L, recheck = true)!!
        requests.drop(dropped)
        val fresh = requests.admit("mint", false, 0L)!!
        assertFalse(fresh.recheck)
        requests.drop(dropped)
        assertNotNull(requests.begin(fresh))
        assertFalse(requests.finish(fresh))
        assertEquals(0, requests.size)
    }

    @Test fun latestBirthWalkIsQueuedAheadOfOlderUnstartedWalks() {
        val q = TokenBirthHydrator7441.NewestFirstQueue8509(3)
        val old = Runnable {}
        val mid = Runnable {}
        val fresh = Runnable {}
        assertTrue(q.offer(old))
        assertTrue(q.offer(mid))
        assertTrue(q.offer(fresh))
        assertSame(fresh, q.poll())
        assertSame(mid, q.poll())
        assertSame(old, q.poll())
    }

    @Test fun fullQueueCanDiscardOldestWithoutDroppingNewArrival() {
        val q = TokenBirthHydrator7441.NewestFirstQueue8509(2)
        val old = Runnable {}
        val mid = Runnable {}
        val fresh = Runnable {}
        assertTrue(q.offer(old))
        assertTrue(q.offer(mid))
        assertFalse(q.offer(fresh))
        val result = q.admitAfterRejection8287(fresh)
        assertSame(old, result.evicted)
        assertTrue(result.accepted)
        assertSame(fresh, q.poll())
        assertSame(mid, q.poll())
    }

    @Test fun storedRecheckCannotDisplaceLiveWorkAtCapacity() {
        val live = Runnable {}
        val recheck = Runnable {}
        val q = TokenBirthHydrator7441.NewestFirstQueue8509(1) { it === recheck }
        assertTrue(q.offer(live))
        assertFalse(q.offer(recheck))
        val refused = q.admitAfterRejection8287(recheck)
        assertFalse(refused.accepted)
        assertNull(refused.evicted)
        assertSame(live, q.poll())
        assertTrue(q.admitAfterRejection8287(recheck).accepted)
        assertSame(recheck, q.poll())
    }

    @Test fun liveWorkReplacesStoredRecheckBeforeAnOlderLiveAsk() {
        val oldestLive = Runnable {}
        val recheck = Runnable {}
        val newLive = Runnable {}
        val q = TokenBirthHydrator7441.NewestFirstQueue8509(2) { it === recheck }
        assertTrue(q.offer(oldestLive))
        assertTrue(q.offer(recheck))
        val result = q.admitAfterRejection8287(newLive)
        assertTrue(result.accepted)
        assertSame(recheck, result.evicted)
        assertSame(newLive, q.poll())
        assertSame(oldestLive, q.poll())
    }

    @Test fun anotherProducerCannotConsumeAPromotedWalksSlot() {
        val old = Runnable {}
        val other = Runnable {}
        val newcomer = Runnable {}
        val q = TokenBirthHydrator7441.NewestFirstQueue8509(2) { it === old }
        assertTrue(q.offer(other))
        assertTrue(q.offer(old))
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val competing = CountDownLatch(1)
        val promoted = AtomicBoolean()
        val accepted = AtomicBoolean(true)
        val first = thread {
            promoted.set(q.promoteFirstMatching9515 {
                if (it === old) {
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                } else false
            })
        }
        val producer = thread {
            if (entered.await(5, TimeUnit.SECONDS)) {
                competing.countDown()
                accepted.set(q.offer(newcomer))
            }
        }
        try {
            assertTrue(competing.await(5, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            first.join(5000L)
            producer.join(5000L)
        }
        assertTrue(promoted.get())
        assertFalse(accepted.get())
        assertSame(old, q.poll())
        assertSame(other, q.poll())
    }
}
