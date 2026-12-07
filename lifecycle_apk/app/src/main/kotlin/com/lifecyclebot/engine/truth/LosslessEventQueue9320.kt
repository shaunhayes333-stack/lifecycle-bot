package com.lifecyclebot.engine.truth

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Bounded handoff only: producers never execute storage work. Saturation applies observable backpressure. */
internal class LosslessEventQueue9320<T>(capacity: Int) {
    private val queue = ArrayBlockingQueue<T>(capacity)
    private val waits = AtomicLong()
    private val waiting = AtomicLong()
    private val waitNs = AtomicLong()
    private val maxWaitNs = AtomicLong()
    private val interrupts = AtomicLong()

    /** Once submitted, cancellation cannot discard an event; restore the caller's interrupt after admission. */
    fun put(value: T) {
        if (queue.offer(value)) return
        waits.incrementAndGet()
        waiting.incrementAndGet()
        val began = System.nanoTime()
        var interrupted = false
        try {
            while (true) {
                try { queue.put(value); return }
                catch (_: InterruptedException) { interrupted = true; interrupts.incrementAndGet() }
            }
        } finally {
            val elapsed = (System.nanoTime() - began).coerceAtLeast(0L)
            waitNs.addAndGet(elapsed)
            maxWaitNs.updateAndGet { maxOf(it, elapsed) }
            waiting.decrementAndGet()
            if (interrupted) Thread.currentThread().interrupt()
        }
    }
    fun take(): T = queue.take()
    fun drainTo(target: MutableCollection<in T>, max: Int): Int = queue.drainTo(target, max)
    fun offer(value: T, timeout: Long, unit: TimeUnit): Boolean = queue.offer(value, timeout, unit)
    fun status(): String = "pending=${queue.size} producerWaiting=${waiting.get()} producerWaits=${waits.get()} " +
        "producerWaitMs=${TimeUnit.NANOSECONDS.toMillis(waitNs.get())} " +
        "producerWaitMaxMs=${TimeUnit.NANOSECONDS.toMillis(maxWaitNs.get())} producerInterrupts=${interrupts.get()}"
}
