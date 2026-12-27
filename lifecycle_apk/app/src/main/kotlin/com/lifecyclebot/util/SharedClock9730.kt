package com.lifecyclebot.util

import java.util.ArrayDeque
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Callable
import java.util.concurrent.Delayed
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * V5.0.9730 §A_TIMER_IS_NOT_A_THREAD — Java never lets a scheduled executor's thread go while a task is due later, so every
 * background timer (a flush each minute, a claim each hour) held a thread and its stack for the life of the app, and each
 * collection stops and walks every one (344 live, 5.0.9728, 25 Dec). One clock thread now only hands a due task to its lane;
 * the lane runs its tasks one at a time, in order, on a thread borrowed from a pool that ends idle threads. A slow or blocked
 * lane never delays another, and the borrowed thread carries the lane's name and priority while it runs.
 * Sells, stops, buys, finality and coin discovery keep their own timers and are not built here.
 */
internal object SharedClock9730 {
    private val clock = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "aate-clock-9730").apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true }
    private val workers = ThreadPoolExecutor(0, Int.MAX_VALUE, 20L, TimeUnit.SECONDS, SynchronousQueue<Runnable>()) { r ->
        Thread(r, "aate-lane-9730").apply { isDaemon = true }
    }

    /** A drop-in for Executors.newSingleThreadScheduledExecutor: one task at a time, in the order given. */
    fun lane(name: String, priority: Int = Thread.NORM_PRIORITY): ScheduledExecutorService = Lane(name, priority)

    /** V5.0.9765 — run on a borrowed thread just before it takes a lane's name and just before it gives it back (the memory meter). */
    @Volatile internal var laneChange9765: Runnable? = null

    internal fun workerCount(): Int = workers.poolSize

    /** True when [lane] is timed by this clock, whose queue lets a cancelled task go at once. */
    internal fun dropsCancelled(lane: ScheduledExecutorService): Boolean = lane is Lane && clock.removeOnCancelPolicy
    internal fun waitingCount(): Int = clock.queue.size

    private class Lane(private val name: String, private val priority: Int) : AbstractExecutorService(), ScheduledExecutorService {
        private val queue = ArrayDeque<Runnable>()
        private var running = false
        @Volatile private var stopped = false
        private var ended = false
        private val lock = Object()

        override fun execute(command: Runnable) {
            synchronized(lock) {
                if (stopped) throw RejectedExecutionException("lane $name is shut down")
                queue.addLast(command)
                if (running) return
                running = true
            }
            try { workers.execute(::drain) } catch (t: Throwable) { synchronized(lock) { running = false; queue.removeLastOccurrence(command) }; throw t }
        }

        private fun drain() {
            val t = Thread.currentThread()
            laneChange9765?.run()   // the last lane's bytes are not this lane's
            t.name = name
            if (t.priority != priority) t.priority = priority
            try {
                while (true) {
                    val next = synchronized(lock) {
                        queue.pollFirst() ?: run { running = false; if (stopped) { ended = true; lock.notifyAll() }; return }
                    }
                    try { next.run() } catch (_: Throwable) {}   // a plain task's failure ends that task, never the lane
                }
            } finally {
                Thread.interrupted()
                laneChange9765?.run()   // charged while the thread still carries this lane's name
                t.name = "aate-lane-9730"
                t.priority = Thread.NORM_PRIORITY
            }
        }

        private inner class Due<V>(task: Callable<V>, private val everyMs: Long, private val fixedRate: Boolean) : FutureTask<V>(task), ScheduledFuture<V> {
            @Volatile private var timer: ScheduledFuture<*>? = null
            private var dueAt = 0L

            fun arm(delayMs: Long) {
                dueAt = System.nanoTime() + delayMs.coerceAtLeast(0L) * 1_000_000L
                timer = clock.schedule({ try { execute(this) } catch (_: RejectedExecutionException) { cancel(false) } }, delayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
                if (isCancelled) timer?.cancel(false)
            }

            override fun run() {
                if (everyMs <= 0L) { super.run(); return }
                if (stopped || isCancelled) return
                val due = dueAt
                // As in Java's own scheduler, a repeating task that throws is not run again.
                if (!runAndReset() || stopped || isCancelled) return
                arm(if (fixedRate) (due + everyMs * 1_000_000L - System.nanoTime()) / 1_000_000L else everyMs)
            }

            override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
                val done = super.cancel(mayInterruptIfRunning)
                timer?.cancel(false)
                return done
            }

            override fun getDelay(unit: TimeUnit): Long = unit.convert(dueAt - System.nanoTime(), TimeUnit.NANOSECONDS)
            override fun compareTo(other: Delayed): Int = getDelay(TimeUnit.NANOSECONDS).compareTo(other.getDelay(TimeUnit.NANOSECONDS))
        }

        private fun <V> due(task: Callable<V>, delayMs: Long, everyMs: Long, fixedRate: Boolean): ScheduledFuture<V> {
            if (stopped) throw RejectedExecutionException("lane $name is shut down")
            return Due(task, everyMs, fixedRate).also { it.arm(delayMs) }
        }

        override fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*> =
            due(Callable<Any?> { command.run(); null }, unit.toMillis(delay), 0L, false)
        override fun <V> schedule(callable: Callable<V>, delay: Long, unit: TimeUnit): ScheduledFuture<V> =
            due(callable, unit.toMillis(delay), 0L, false)
        override fun scheduleAtFixedRate(command: Runnable, initialDelay: Long, period: Long, unit: TimeUnit): ScheduledFuture<*> =
            due(Callable<Any?> { command.run(); null }, unit.toMillis(initialDelay), unit.toMillis(period).coerceAtLeast(1L), true)
        override fun scheduleWithFixedDelay(command: Runnable, initialDelay: Long, delay: Long, unit: TimeUnit): ScheduledFuture<*> =
            due(Callable<Any?> { command.run(); null }, unit.toMillis(initialDelay), unit.toMillis(delay).coerceAtLeast(1L), false)

        override fun shutdown() {
            synchronized(lock) { stopped = true; if (!running) { ended = true; lock.notifyAll() } }
        }

        override fun shutdownNow(): MutableList<Runnable> = synchronized(lock) {
            val left = ArrayList(queue)
            queue.clear()
            shutdown()
            left
        }

        override fun isShutdown(): Boolean = stopped
        override fun isTerminated(): Boolean = synchronized(lock) { ended }
        override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = synchronized(lock) {
            val until = System.nanoTime() + unit.toNanos(timeout)
            while (!ended) {
                val leftMs = (until - System.nanoTime()) / 1_000_000L
                if (leftMs <= 0L) return false
                lock.wait(leftMs)
            }
            true
        }
    }
}
