package com.lifecyclebot.engine.truth

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Bounds the admission work preceding the existing, separately budgeted Helius candle reads. */
internal class StageReadQueue9310(
    private val capacity: Int = 128,
    private val maxQueueAgeMs: Long = 8_000L,
    private val clockNs: () -> Long = System::nanoTime,
) : AutoCloseable {
    internal enum class Declined { FULL, EXPIRED, STALE, NOT_SCHEDULED, FAILED, CLOSED }
    private val counts = Array(Declined.values().size) { AtomicLong() }
    private val executor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue<Runnable>(capacity), { job ->
            Thread(job, "stage-read-8950").apply { isDaemon = true }
        }, ThreadPoolExecutor.AbortPolicy()).also { com.lifecyclebot.util.IdleThreads9728.release(it) }

    init { require(capacity > 0 && maxQueueAgeMs in 1L..60_000L) }

    private inner class Task(
        private val queuedNs: Long,
        private val current: () -> Boolean,
        private val notScheduled: (Declined) -> Unit,
        private val work: () -> Boolean,
    ) : Runnable {
        private val claimed = AtomicBoolean()
        private fun declined(reason: Declined) {
            counts[reason.ordinal].incrementAndGet()
            notScheduled(reason)
        }
        fun discard(reason: Declined) { if (claimed.compareAndSet(false, true)) declined(reason) }
        override fun run() {
            if (!claimed.compareAndSet(false, true)) return
            val reason = try {
                val ageNs = clockNs() - queuedNs
                when {
                    ageNs < 0L || ageNs >= maxQueueAgeMs * 1_000_000L -> Declined.EXPIRED
                    !current() -> Declined.STALE
                    !work() -> Declined.NOT_SCHEDULED
                    else -> null
                }
            } catch (_: Exception) { Declined.FAILED }
            if (reason != null) declined(reason)
        }
    }

    /** A refused or stale task releases its caller's exact claim; acceptance is not a provider answer. */
    fun offer(current: () -> Boolean, notScheduled: (Declined) -> Unit, work: () -> Boolean): Boolean {
        val task = Task(clockNs(), current, notScheduled, work)
        return try { executor.execute(task); true }
        catch (_: RejectedExecutionException) {
            task.discard(if (executor.isShutdown) Declined.CLOSED else Declined.FULL)
            false
        }
    }

    internal fun pendingCount(): Int = executor.queue.size
    internal fun declinedCount(reason: Declined): Long = counts[reason.ordinal].get()
    fun statusLine(): String = "stageQueue9310{pending=${executor.queue.size} active=${executor.activeCount}" +
        " capacity=$capacity maxWaitMs=$maxQueueAgeMs " +
        Declined.values().joinToString(" ") { "${it.name.lowercase()}=${counts[it.ordinal].get()}" } + "}"

    override fun close() {
        executor.shutdownNow().forEach { (it as? StageReadQueue9310.Task)?.discard(Declined.CLOSED) }
    }
}
