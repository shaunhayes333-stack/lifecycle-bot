package com.lifecyclebot.engine.cortex

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.*

class AssessmentReadTest {
    @Test fun eightFieldsOneObservationEvenWhenAbsent() {
        var calls = 0
        val read = AssessmentRead { _, _ -> (++calls).takeUnless { it == 1 } }
        read.within("a", 1) { repeat(8) { assertNull(read.read("a", 1)) } }
        read.within("a", 1) { repeat(8) { assertEquals(2, read.read("a", 1)) } }
        assertEquals(2, calls)
    }

    @Test fun nestedFailureRestoresOuterAndNextAssessmentRefreshes() {
        var calls = 0
        val read = AssessmentRead { _, _ -> ++calls }
        read.within("a", 1) {
            assertEquals(1, read.read("a", 1))
            assertEquals(2, read.read("b", 1))
            assertEquals(3, read.read("a", 2))
            runCatching { read.within("a", 1) { read.read("a", 1); error("worker") } }
            assertEquals(1, read.read("a", 1))
        }
        assertEquals(5, read.read("a", 1))
    }

    @Test fun separateWorkersAndNoEagerRead() {
        val barrier = CyclicBarrier(2)
        val pool = Executors.newFixedThreadPool(2)
        val read = AssessmentRead { _, _ -> Thread.currentThread().id }
        try {
            val jobs = List(2) { pool.submit<Long> {
                read.within("same", 22) {
                    barrier.await(3, TimeUnit.SECONDS)
                    read.read("same", 22)!!
                }
            } }
            assertNotEquals(jobs[0].get(), jobs[1].get())
            AssessmentRead<Int> { _, _ -> error("unused") }.within("same", 22) { Unit }
        } finally { pool.shutdownNow() }
    }
}
