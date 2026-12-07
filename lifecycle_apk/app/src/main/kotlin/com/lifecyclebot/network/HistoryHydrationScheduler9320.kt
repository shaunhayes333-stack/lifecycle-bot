package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** One claim per mint; a rejected or failed read never receives a successful-read cooldown. */
internal class HistoryHydrationScheduler9320(
    private val completedAt: ConcurrentHashMap<String, Long>,
    private val due: (Long?, Long) -> Boolean,
    private val enqueue: (Runnable) -> Unit,
    private val read: (String, Long) -> Unit,
    private val failed: () -> Unit,
) {
    enum class Admission { NOT_DUE, IN_FLIGHT, ACCEPTED, DEFERRED }
    private class Ticket {
        // Exactly one of the runnable and enqueue-failure cleanup may claim a pending ticket.
        private val state = AtomicInteger(0) // 0 pending, 1 running, 2 done, 3 cancelled before start
        fun start(): Boolean = state.compareAndSet(0, 1)
        fun cancelPending(): Boolean = state.compareAndSet(0, 3)
        fun finish() { check(state.compareAndSet(1, 2)) }
    }
    private val pending = ConcurrentHashMap<String, Ticket>()

    fun request(mint: String, nowMs: Long): Admission {
        if (!due(completedAt[mint], nowMs)) return Admission.NOT_DUE
        val ticket = Ticket()
        if (pending.putIfAbsent(mint, ticket) != null) return Admission.IN_FLIGHT
        if (!due(completedAt[mint], nowMs)) {
            ticket.cancelPending()
            pending.remove(mint, ticket)
            return Admission.NOT_DUE
        }
        try {
            enqueue(Runnable {
                if (!ticket.start()) return@Runnable
                try {
                    read(mint, nowMs)
                    completedAt[mint] = nowMs
                } catch (_: Exception) { failed() }
                finally { ticket.finish(); pending.remove(mint, ticket) }
            })
        } catch (error: Throwable) {
            val cancelled = ticket.cancelPending()
            if (cancelled) pending.remove(mint, ticket)
            // Executor failure may follow queueing or even starting the runnable. A started owner
            // keeps its claim and completion; an unstarted orphan becomes a no-op when later dequeued.
            if (error !is Exception) throw error
            return if (cancelled) Admission.DEFERRED else Admission.ACCEPTED
        }
        return Admission.ACCEPTED
    }
}
