package com.lifecyclebot.engine.truth

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9574 R159 — a coin's worker never cuts its own live buy once the buy is sent.
 *
 * BotService runs each coin's cycle (processTokenCycle) on a supervisor worker ("AATE-Entry-6647") with a 15 s budget
 * that ends in Thread.interrupt (runInterruptible). An entry buy runs inline on that worker. 7948 moved live SELLS off
 * those threads for exactly this reason (a sell past the budget was killed mid broadcast / verify); buys were left on
 * them. 23:49 report, build 9514 live: BOWIE (2rfqNmyo9r) BUY confirmed on chain at 23:37:47 after a 6.4 s buy, the
 * worker for BOWIE was cut by the 15 s budget once (SUPERVISOR_TIMEOUT_PER_MINT|2rfqNmyo9r count=1), the fill was never
 * booked (BUY ok=2, journal rows 2, three buys on chain), and the wallet scan then filed the coin as the owner's own
 * holding (OWNER_MANUAL_7976, HOST_TRACKS_UNOWNED_HOLDING), so the bot's exits do not manage it.
 *
 * This replaces the worker's fixed budget (BotService's withTimeoutOrNull around runInterruptible): the budget still ends
 * a stuck cycle, except while a live buy on that coin has a signed transaction sent (SignedTxLedger8085
 * SUBMIT_ATTEMPTED) and the buy call has not returned. Then the worker waits for the buy to finish its confirmation and
 * booking, up to [MAX_HOLD_MS_9574] past the budget, and only then is cut. A buy that has not sent is cut as before.
 */
object WorkerBudget9574 {
    const val MAX_HOLD_MS_9574 = 90_000L
    private const val POLL_MS_9574 = 250L

    private class Entry(val enteredMs: Long) { @Volatile var sentMs = 0L }
    private val inBuy = ConcurrentHashMap<String, Entry>()
    private val waited = AtomicLong()
    private val cutWhileSent = AtomicLong()
    private val cutBeforeSend = AtomicLong()
    private val longestWaitMs = AtomicLong()
    @Volatile private var lastWaited = ""

    /** Executor.liveBuy: [block] is the live buy for [mint]; while it runs and once it has sent, its worker is not cut. */
    fun <T> hold9574(mint: String, block: () -> T): T {
        if (mint.isBlank()) return block()
        val e = Entry(System.currentTimeMillis())
        inBuy[mint] = e
        try { return block() } finally { inBuy.remove(mint, e) }
    }

    /** SignedTxLedger8085: a signed transaction for [mint] changed state; a BUY sent marks the coin's buy as money in flight. */
    fun onTx9574(mint: String, side: String, state: String, nowMs: Long = System.currentTimeMillis()) {
        if (side != "BUY" || state != "SUBMIT_ATTEMPTED") return
        val e = inBuy[mint] ?: return
        if (e.sentMs == 0L) e.sentMs = nowMs
    }

    /** True while [mint]'s live buy call is running and has sent a signed transaction. */
    fun sent9574(mint: String): Boolean = (inBuy[mint]?.sentMs ?: 0L) > 0L

    /** Pure: at the end of the worker's budget, keep waiting (true) or cut (false). */
    fun keepWaiting9574(buySent: Boolean, elapsedMs: Long, budgetMs: Long): Boolean =
        buySent && elapsedMs < budgetMs + MAX_HOLD_MS_9574

    /**
     * The worker's budget: [block]'s result, or null when it was cut. Cut at [budgetMs] unless the coin's live buy has sent
     * ([sent], default [sent9574]); then it is waited on in [POLL_MS_9574] steps up to [MAX_HOLD_MS_9574] past the budget.
     */
    suspend fun <T : Any> run9574(mint: String, budgetMs: Long, nowMs: () -> Long,
                                  sent: (String) -> Boolean = ::sent9574, block: suspend () -> T): T? = coroutineScope {
        val startMs = nowMs()
        val work = async { block() }
        var waitMs = budgetMs
        var held = false
        while (true) {
            val r = withTimeoutOrNull(waitMs) { work.await() }
            if (r != null) {
                if (held) noteWait(mint, nowMs() - startMs - budgetMs)
                return@coroutineScope r
            }
            val elapsed = nowMs() - startMs
            if (keepWaiting9574(sent(mint), elapsed, budgetMs)) {
                held = true
                waitMs = POLL_MS_9574
                continue
            }
            if (held || sent(mint)) cutWhileSent.incrementAndGet()
            else if (inBuy.containsKey(mint)) cutBeforeSend.incrementAndGet()
            work.cancel()
            return@coroutineScope null
        }
        @Suppress("UNREACHABLE_CODE") null
    }

    private fun noteWait(mint: String, overMs: Long) {
        waited.incrementAndGet()
        longestWaitMs.accumulateAndGet(overMs.coerceAtLeast(0L)) { a, b -> maxOf(a, b) }
        lastWaited = mint.take(10)
    }

    fun line9574(): String = "workerBudget9574{boughtPastBudget=${waited.get()} longestOverMs=${longestWaitMs.get()} " +
        "last=${lastWaited.ifBlank { "-" }} cutWhileSent=${cutWhileSent.get()} cutBeforeSend=${cutBeforeSend.get()} " +
        "inBuy=${inBuy.size} rule=a coin's worker is cut at its budget unless its live buy has sent; then it waits for the " +
        "buy to book, up to ${MAX_HOLD_MS_9574 / 1000}s more}"
}
