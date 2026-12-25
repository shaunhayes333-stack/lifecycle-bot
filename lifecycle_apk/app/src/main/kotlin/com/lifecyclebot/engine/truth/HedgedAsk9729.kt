package com.lifecyclebot.engine.truth

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9729 — the same question to several nodes: the next node is asked when the one before it fails or has not answered
 * within the hedge time, and the first valid answer is the answer.
 *
 * The mint-authority read of a live buy asked every node in turn and gave each one its whole 6 s: 221 of those asks timed out in
 * one 5.0.9728 session, and a buy's safety read took up to 55.9 s while a node that answers in 200 ms waited behind a dead one.
 * What counts as an answer is unchanged, and no answer is still no answer.
 */
internal object HedgedAsk9729 {
    /** Idle threads end after 20 s; when every one is busy the asker runs the question itself, in turn, as before. */
    private val pool = ThreadPoolExecutor(0, 16, 20, TimeUnit.SECONDS, SynchronousQueue()) { r ->
        Thread(r, "hedged-ask-9729").apply { isDaemon = true }
    }
    private val asked = AtomicLong()
    private val hedged = AtomicLong()
    private val hedgeWon = AtomicLong()
    private val unanswered = AtomicLong()

    /** The first non-null answer of [asks], asked in order with [hedgeMs] between them, or null when all fail or [capMs] passes. */
    fun <V : Any> first(asks: List<() -> V?>, hedgeMs: Long, capMs: Long): V? {
        if (asks.isEmpty()) return null
        asked.incrementAndGet()
        val answers = LinkedBlockingQueue<Pair<Int, V?>>()
        val end = System.nanoTime() + capMs * 1_000_000L
        var next = 0; var open = 0
        while (true) {
            if (next < asks.size) {
                val i = next++
                try {
                    pool.execute { answers.put(i to (try { asks[i]() } catch (_: Throwable) { null })) }
                    open++
                } catch (_: RejectedExecutionException) {
                    val v = try { asks[i]() } catch (_: Throwable) { null }
                    if (v != null) return v
                    answers.poll()?.let { open--; if (it.second != null) return it.second }
                    if (System.nanoTime() >= end) break
                    continue
                }
            } else if (open == 0) break
            val left = (end - System.nanoTime()) / 1_000_000L
            if (left <= 0L) break
            val got = try { answers.poll(if (next < asks.size) minOf(hedgeMs, left) else left, TimeUnit.MILLISECONDS) }
                catch (_: InterruptedException) { Thread.currentThread().interrupt(); return null }
            if (got == null) { if (next < asks.size) hedged.incrementAndGet(); continue }
            open--
            if (got.second != null) { if (got.first > 0) hedgeWon.incrementAndGet(); return got.second }
        }
        unanswered.incrementAndGet()
        return null
    }

    /** Runs [work] beside the caller; the result (null on failure or after [capMs]) is read by calling what this returns. */
    fun <V : Any> beside(work: () -> V?): (capMs: Long) -> V? {
        val f = java.util.concurrent.FutureTask<V?> { try { work() } catch (_: Throwable) { null } }
        try { pool.execute(f) } catch (_: RejectedExecutionException) { f.run() }
        return { cap ->
            try { f.get(cap, TimeUnit.MILLISECONDS) }
            catch (_: InterruptedException) { Thread.currentThread().interrupt(); null }
            catch (_: Throwable) { null }
        }
    }

    fun line(): String = "hedgedAsk9729{asked=${asked.get()} hedged=${hedged.get()} laterNodeAnswered=${hedgeWon.get()} unanswered=${unanswered.get()}}"
}
