package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class Aate9031ReadBudgetTest {
    private class Probe(val index: Int, val trace: MutableList<Int>) : Thread() {
        override fun getState() = State.RUNNABLE
        override fun getStackTrace(): Array<StackTraceElement> {
            trace.add(index)
            return when (index % 3) {
                0 -> arrayOf(StackTraceElement("java.lang.Object", "wait", "Ignore", 1))
                1 -> emptyArray()
                else -> throw SecurityException("unavailable")
            }
        }
    }

    @Test fun attemptsConsumeTheBudgetAndTheNextPassContinues() {
        val trace = mutableListOf<Int>()
        val limit = HotFrames9031.MAX_STACKS_9031
        val a = Array<Thread?>(limit * 3) { Probe(it, trace) }
        var cursor = 0
        repeat(3) { pass ->
            cursor = HotFrames9031.sampleWindow9031(a, a.size, Thread.currentThread(), cursor)
            assertEquals((pass + 1) * limit, trace.size)
        }
        assertEquals(a.indices.toList(), trace)
        assertEquals(0, cursor)
    }

    @Test fun emptyAndShrinkingSetsSkipSelfAndNonRunnableThreads() {
        val trace = mutableListOf<Int>()
        val self = Thread.currentThread()
        val arr = arrayOf<Thread?>(null, self, Thread(), Probe(3, trace))
        assertEquals(0, HotFrames9031.sampleWindow9031(arr, 0, self, 10))
        HotFrames9031.sampleWindow9031(arr, 4, self, 10)
        assertEquals(listOf(3), trace)
    }
}
