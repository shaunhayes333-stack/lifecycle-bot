package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.PipelineHealthCollector
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7809 — EXIT HOT PATH: per-position single-flight units on a pool
 * discovery cannot reach.
 *
 * ROOT CAUSE (5.0.7808, 4 live positions, EXIT_COORDINATOR_STALE_RESET with
 * LOCK_AGE_>=10s and normal-stop trigger -> broadcast far past SLA):
 * BotService's 2 s hot-exit manager called Executor.runManageOnly for each
 * open position INLINE. runManageOnly calls requestSell/doSell, and a live
 * sell is synchronous network work (quote ladder, sign, broadcast, confirm
 * polling with Thread.sleep 0.3-3 s retries). One position's sell therefore
 * held the loop past the 10 s watchdog (the stale reset) and every other
 * position's stop waited behind it in the same walk (the latency). Non-
 * emergency sells were also dispatched on Dispatchers.IO, the pool intake
 * and discovery fill with blocking provider calls.
 *
 * FIX. Each position's manage unit runs on [unitDispatcher] with at most one
 * unit in flight per position key; the hot loop only dispatches, so its
 * heartbeat measures the loop itself. Non-emergency exits get their own pool
 * ([normalExitDispatcher]); emergencies keep EmergencyExitDispatcher7807.
 * Oversell protection is unchanged: CloseLease, the per-mint sell lock and
 * SellExecutionLocks still single-flight the SELL itself.
 *
 * Stale recovery stays as the fallback: a unit in flight longer than
 * [UNIT_STUCK_MS_7809] is assumed wedged (hung socket) and a replacement may
 * start; the sell-side locks keep that from ever becoming a second sale.
 * Field Manual L240, L248.
 */
object ExitHotPath7809 {

    // V5.0.7810 — 30s exceeded the protective trigger->broadcast SLA before
    // a wedged network unit could be replaced. Sell locks remain the economic
    // single-flight authority, so a replacement cannot double-sell.
    const val UNIT_STUCK_MS_7809 = 8_000L

    private val inFlight7809 = ConcurrentHashMap<String, Long>()
    private val dispatched7809 = AtomicLong(0L)
    private val coalesced7809 = AtomicLong(0L)
    private val stuckReplaced7809 = AtomicLong(0L)
    private val maxUnitMs7809 = AtomicLong(0L)
    // Report a close that holds the unit for minutes without starting another sell.
    // V5.0.9836 (R292) — nothing is signed in this state, so nothing can land late: 40 s (was 120 s) frees a wedged unit.
    private const val SELL_PENDING_STALE_MS_8174 = 40_000L
    private val staleSellAlerts8174 = AtomicLong(0L)
    private val staleSellKeys8174 = ConcurrentHashMap.newKeySet<String>()

    private val unitExecutor7809: java.util.concurrent.ExecutorService =
        java.util.concurrent.ThreadPoolExecutor(
            12, 12, 30L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue<Runnable>(64),
            { r -> Thread(r, "AATE-ExitUnit-7809").apply { isDaemon = true; priority = Thread.NORM_PRIORITY + 2 } },
            java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
    private val normalExitExecutor7809: java.util.concurrent.ExecutorService =
        java.util.concurrent.ThreadPoolExecutor(
            8, 8, 30L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue<Runnable>(64),
            { r -> Thread(r, "AATE-NormalExit-7809").apply { isDaemon = true; priority = Thread.NORM_PRIORITY + 1 } },
            java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }

    /** Pool for per-position hot-exit manage units. */
    val unitDispatcher: CoroutineDispatcher = unitExecutor7809.asCoroutineDispatcher()

    /** Pool for non-emergency exit sells (never Dispatchers.IO). */
    val normalExitDispatcher: CoroutineDispatcher = normalExitExecutor7809.asCoroutineDispatcher()

    /**
     * Claim the unit for [key]. True = caller must run the unit and call [end]
     * with the same [nowMs]. False = a unit for this position is already in
     * flight (younger than [UNIT_STUCK_MS_7809]); this tick is coalesced.
     */
    fun tryBegin(key: String, nowMs: Long = System.currentTimeMillis(), sellInFlight7948: Boolean = false, signedSellPending8189: Boolean = true): Boolean {
        if (key.isBlank()) return false
        val prior = inFlight7809.putIfAbsent(key, nowMs)
        if (prior == null) {
            dispatched7809.incrementAndGet()
            return true
        }
        if (nowMs - prior < UNIT_STUCK_MS_7809) {
            coalesced7809.incrementAndGet()
            return false
        }
        // V5.0.7948 — a unit past 8 s whose mint holds an in-flight close is selling
        // (broadcast + 60 s verify), not wedged. A replacement can only bounce off
        // that CloseLease, so it is coalesced instead (5.0.7947: 131 "stuck"
        // replacements feeding 285 sell redispatches).
        // V5.0.8189 — 5.0.8186 held one unit 278 s: the close lease said "in flight" while no signed sell was pending
        // (no active verify signature, no unresolved SELL row), so nothing was selling and nothing could replace it.
        if (sellInFlight7948 && wedgedClose8189(nowMs - prior, signedSellPending8189)) {
            if (!inFlight7809.replace(key, prior, nowMs)) return false
            staleSellKeys8174.remove(key)
            // The wedged lease would block every sell of the mint for its 10 min TTL; nothing is signed, so it is freed.
            try { CloseLease.release(key, "WEDGED_NO_SIGNED_SELL_8189") } catch (_: Throwable) {}
            wedgedReplaced8189.incrementAndGet()
            dispatched7809.incrementAndGet()
            try { PipelineHealthCollector.labelInc("HOT_EXIT_WEDGED_CLOSE_REPLACED_8189") } catch (_: Throwable) {}
            return true
        }
        if (sellInFlight7948) {
            if (nowMs - prior >= SELL_PENDING_STALE_MS_8174 && staleSellKeys8174.add(key)) {
                staleSellAlerts8174.incrementAndGet()
                try { PipelineHealthCollector.labelInc("HOT_EXIT_SELL_INFLIGHT_STALE_8174") } catch (_: Throwable) {}
            }
            coalesced7809.incrementAndGet()
            try { PipelineHealthCollector.labelInc("HOT_EXIT_UNIT_SELLING_NOT_REPLACED_7948") } catch (_: Throwable) {}
            return false
        }
        if (!inFlight7809.replace(key, prior, nowMs)) return false
        stuckReplaced7809.incrementAndGet()
        dispatched7809.incrementAndGet()
        try { PipelineHealthCollector.labelInc("HOT_EXIT_UNIT_STUCK_REPLACED_7809") } catch (_: Throwable) {}
        return true
    }

    private val wedgedReplaced8189 = AtomicLong(0L)

    /**
     * V5.0.8189 — pure: a unit whose close lease reads "in flight" is wedged, not selling, once it has been held
     * [SELL_PENDING_STALE_MS_8174] with no signed sell pending. A pending signature always keeps it (its verify owns it);
     * the sell locks stay the single-flight authority, so a replacement can never become a second sale.
     */
    fun wedgedClose8189(heldMs: Long, signedSellPending: Boolean): Boolean =
        !signedSellPending && heldMs >= SELL_PENDING_STALE_MS_8174

    /** V5.0.8189 — a signed sell of [mint] is pending: an active verify signature or an unresolved SELL row. */
    fun signedSellPending8189(mint: String): Boolean =
        (try { com.lifecyclebot.engine.TradeVerifier.activeSellSig(mint) != null } catch (_: Throwable) { true }) ||
            (try { com.lifecyclebot.network.SignedTxLedger8085.unresolvedFor(mint, "SELL") != null } catch (_: Throwable) { true })

    /** Release the claim made at [startedAtMs]; a newer replacement claim is left alone. */
    fun end(key: String, startedAtMs: Long, nowMs: Long = System.currentTimeMillis()) {
        if (key.isBlank()) return
        if (inFlight7809.remove(key, startedAtMs)) {
            staleSellKeys8174.remove(key)
            val took = (nowMs - startedAtMs).coerceAtLeast(0L)
            maxUnitMs7809.accumulateAndGet(took) { a, b -> maxOf(a, b) }
        }
    }

    fun inFlightCount(): Int = inFlight7809.size

    fun statusLine(nowMs: Long = System.currentTimeMillis()): String {
        val oldestClaim8174 = inFlight7809.entries.minByOrNull { it.value }
        val oldest = oldestClaim8174?.let { (nowMs - it.value).coerceAtLeast(0L) } ?: 0L
        return "hotExitUnits7809 inFlight=${inFlight7809.size} oldestMs=$oldest dispatched=${dispatched7809.get()} " +
            "coalesced=${coalesced7809.get()} stuckReplaced=${stuckReplaced7809.get()} maxUnitMs=${maxUnitMs7809.get()} " +
            "oldestKey8174=${oldestClaim8174?.key?.takeLast(14) ?: "-"} staleSellInFlight8174=${staleSellAlerts8174.get()} wedgedReplaced8189=${wedgedReplaced8189.get()}"
    }

    internal fun resetForTest() {
        inFlight7809.clear()
        dispatched7809.set(0L)
        coalesced7809.set(0L)
        stuckReplaced7809.set(0L)
        maxUnitMs7809.set(0L)
        staleSellAlerts8174.set(0L)
        staleSellKeys8174.clear()
        wedgedReplaced8189.set(0L)
    }
}
