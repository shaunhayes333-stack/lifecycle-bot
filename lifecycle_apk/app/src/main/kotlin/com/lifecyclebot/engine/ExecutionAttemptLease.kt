package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.3895 — deterministic per-mint/per-side execution lease + retry backoff.
 *
 * This is deliberately provider/route agnostic and Helius-free. It stops one bad
 * mint from generating hundreds of live EXEC attempts while preserving sell
 * recoverability. Terminal outcomes clear the active lease; failures schedule a
 * side-specific backoff that can only be bypassed by a changed provider/route
 * processor key or expiry.
 */
object ExecutionAttemptLease {
    data class Verdict(
        val allowed: Boolean,
        val key: String,
        val reason: String = "",
        val backoffMs: Long = 0L,
    )

    private data class State(
        val activeUntilMs: Long,
        val backoffUntilMs: Long,
        val failures: Int,
        val lastProcessor: String,
        val lastReason: String,
        val generation: Long,
        val mode: String,
        val side: String,
        val mint: String,
        val symbol: String = "",
        val createdAtMs: Long = System.currentTimeMillis(),
        val failedAtMs: Long = 0L,
    )

    /**
     * A BUY's failure count outlives its backoff for this long, so the backoff escalates per mint (5 s, 15 s, 45 s, 5 min).
     * The count was pruned the moment each backoff ended and deleted on every non-network failure (slippage 6001, no route),
     * so every retry of a mint started again at failure 1: the ladder never reached its cap.
     */
    private const val BUY_FAILURE_MEMORY_MS = 10 * 60_000L
    /** From this many failures the mint's backoff binds every processor (a changed route no longer resets the cap). */
    private const val BUY_CAP_FAILURES = 4

    private fun remembered(st: State, nowMs: Long): Boolean =
        st.side.equals("BUY", true) && st.failures > 0 && nowMs - st.failedAtMs < BUY_FAILURE_MEMORY_MS

    private val states = ConcurrentHashMap<String, State>()
    /** A lease is an individual attempt, not a reusable processor identity. */
    private val leaseSequence = AtomicLong(0L)

    private fun now() = System.currentTimeMillis()
    private fun key(generation: Long, mode: String, side: String, mint: String, processor: String): String =
        "${generation}:${mode.uppercase()}:${side.uppercase()}:${mint}:${processor.uppercase()}:${leaseSequence.incrementAndGet()}"

    private fun baseKey(generation: Long, mode: String, side: String, mint: String): String =
        "${generation}:${mode.uppercase()}:${side.uppercase()}:${mint}"

    private fun isRetryableTerminal(reason: String): Boolean {
        val r = reason.uppercase()
        return r.contains("NETWORK") || r.contains("TIMEOUT") || r.contains("HTTP_503") ||
            r.contains("HTTP_429") || r.contains("HTTP_5") || r.contains("PROVIDER_RETRY") ||
            r.contains("RPC") || r.contains("BLOCKHASH") || r.contains("RATE_LIMIT")
    }

    fun pruneExpired(nowMs: Long = now()): Int {
        var pruned = 0
        states.entries.removeIf { e ->
            val st = e.value
            val expiry = maxOf(st.activeUntilMs, st.backoffUntilMs)
            val expired = expiry <= nowMs && !remembered(st, nowMs)
            if (expired) {
                pruned++
                emit(
                    "EXEC_LEASE_PRUNED_EXPIRED",
                    st.side,
                    st.mint,
                    st.symbol,
                    "lane=${st.lastProcessor} ttlMs=${expiry - nowMs} ageMs=${nowMs - st.createdAtMs}"
                )
            }
            expired
        }
        return pruned
    }

    fun visibleNegativeTtlCount(): Int {
        val n = now()
        pruneExpired(n)
        return states.values.count { maxOf(it.activeUntilMs, it.backoffUntilMs) - n < 0L && !remembered(it, n) }
    }

    /**
     * V5.0.6315 — SUPERVISOR ATOMIC FORCE-RELEASE (§15).
     *
     * Force-drop every lease/backoff for the given mint (both BUY and SELL,
     * all processors, all generations). Called by supervisorForceReleaseLeaseAndCancel
     * so a wedged worker cancel is atomically mirrored by the exec-lease
     * map. Prevents the classic supervisor-timeout leak where the coroutine
     * was cancelled but the mint's exec lease continued blocking retries
     * for 5 minutes.
     */
    fun forceReleaseForMint(mint: String, reason: String): Int {
        if (mint.isBlank()) return 0
        var dropped = 0
        states.entries.removeIf { e ->
            if (e.value.mint == mint) {
                dropped++
                try {
                    emit(
                        "SUPERVISOR_FORCE_RELEASE_ATOMIC_OK",
                        e.value.side,
                        e.value.mint,
                        e.value.symbol,
                        "reason=$reason processor=${e.value.lastProcessor}",
                    )
                } catch (_: Throwable) {}
                true
            } else false
        }
        if (dropped == 0) {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SUPERVISOR_FORCE_RELEASE_NO_LEASE_6315")
            } catch (_: Throwable) {}
        } else {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SUPERVISOR_FORCE_RELEASE_ATOMIC_OK")
            } catch (_: Throwable) {}
        }
        return dropped
    }

    private fun backoffFor(failures: Int, side: String): Long {
        if (side.equals("SELL", true)) return when {
            failures <= 1 -> 5_000L
            failures == 2 -> 15_000L
            failures == 3 -> 45_000L
            else -> 60_000L
        }
        return when {
            failures <= 1 -> 5_000L
            failures == 2 -> 15_000L
            failures == 3 -> 45_000L
            else -> 300_000L
        }
    }

    @Synchronized
    fun acquire(
        side: String,
        mint: String,
        symbol: String,
        processor: String,
        mode: String,
        generation: Long,
        leaseMs: Long = if (side.equals("SELL", true)) 90_000L else 30_000L,
    ): Verdict {
        val n = now()
        pruneExpired(n)
        val groupPrefix = baseKey(generation, mode, side, mint) + ":"
        val current = states.entries.firstOrNull { it.key.startsWith(groupPrefix) }?.let { it.key to it.value }
        if (current != null) {
            val (existingKey, st) = current
            if (st.activeUntilMs > n) {
                emit("EXEC_DUPLICATE_SUPPRESSED", side, mint, symbol, "processor=$processor active=${st.lastProcessor} ttlMs=${st.activeUntilMs - n}")
                return Verdict(false, existingKey, "ACTIVE_LEASE", st.activeUntilMs - n)
            }
            if (st.backoffUntilMs > n && (st.lastProcessor.equals(processor, true) || st.failures >= BUY_CAP_FAILURES)) {
                emit("EXEC_RETRY_BACKOFF_ACTIVE", side, mint, symbol, "processor=$processor failures=${st.failures} ttlMs=${st.backoffUntilMs - n} last=${st.lastReason}")
                if (side.equals("BUY", true)) count8702(buyBackoffHits8702, st.lastReason)
                return Verdict(false, existingKey, "BACKOFF_ACTIVE", st.backoffUntilMs - n)
            }
            if (st.activeUntilMs <= n) {
                emit("EXEC_LEASE_EXPIRED", side, mint, symbol, "processor=${st.lastProcessor} ageExpiredMs=${n - st.activeUntilMs}")
                states.remove(existingKey)
            }
        }
        val k = key(generation, mode, side, mint, processor)
        val previousFailures = current?.second?.failures ?: 0
        states[k] = State(
            activeUntilMs = n + leaseMs,
            backoffUntilMs = 0L,
            failures = previousFailures,
            lastProcessor = processor,
            lastReason = "ACTIVE",
            generation = generation,
            mode = mode,
            side = side,
            mint = mint,
            symbol = symbol,
            createdAtMs = n,
        )
        emit("EXEC_LEASE_SET", side, mint, symbol, "processor=$processor leaseMs=$leaseMs failures=$previousFailures")
        return Verdict(true, k)
    }

    fun terminalOk(key: String, side: String, mint: String, symbol: String, reason: String) {
        states.remove(key)
        emit("${side.uppercase()}_TERMINAL_OK", side, mint, symbol, reason)
        emit("EXEC_LEASE_CLEARED", side, mint, symbol, "terminal=OK reason=$reason")
    }

    fun releaseNonTerminal(key: String, side: String, mint: String, symbol: String, reason: String) {
        states.remove(key)
        if (side.equals("BUY", ignoreCase = true)) try { PendingLiveBuy8094.note8094(mint) } catch (_: Throwable) {}  // V5.0.8094
        emit("${side.uppercase()}_NON_TERMINAL_RELEASE", side, mint, symbol, "reason=$reason")
        emit("EXEC_LEASE_CLEARED", side, mint, symbol, "terminal=NON_TERMINAL reason=$reason")
    }

    /** Local authorization expiry spent no provider attempt. Preserve any earlier genuine failure/backoff exactly. */
    fun releaseForRevalidation9043(key: String, side: String, mint: String, symbol: String, reason: String) {
        states.computeIfPresent(key) { _, old -> old.copy(activeUntilMs = 0L, lastReason = reason, symbol = symbol) }
        emit("${side.uppercase()}_REVALIDATION_RELEASE_9043", side, mint, symbol, "reason=$reason no_new_failure=true no_new_backoff=true")
    }

    fun terminalFail(key: String, side: String, mint: String, symbol: String, reason: String, processor: String) {
        val n = now()
        pruneExpired(n)
        val old = states[key]
        val failures = (old?.failures ?: 0) + 1
        if (!isRetryableTerminal(reason) && !side.equals("BUY", true)) {
            states.remove(key)
            emit("${side.uppercase()}_TERMINAL_FAIL", side, mint, symbol, "reason=$reason processor=$processor failures=$failures backoffMs=0 deterministic=true")
            emit("EXEC_LEASE_CLEARED", side, mint, symbol, "terminal=FAIL_NO_BACKOFF reason=$reason")
            return
        }
        if (side.equals("BUY", true)) { count8702(buyFails8702, reason); noteBuyTerminal8726(n, mint, symbol, processor, reason) }
        // V5.0.9131 — a chase / pre-broadcast economics refusal keeps the price it was refused at (RefusalAnchor9131)
        if (side.equals("BUY", true)) try {
            com.lifecyclebot.engine.truth.RefusalAnchor9131.note9131(mint, reason,
                com.lifecyclebot.engine.BotService.status.tokens[mint]?.lastPrice ?: Double.NaN, n)
        } catch (_: Throwable) {}
        // V5.0.9041 §MISSING_DATA_IS_NOT_A_FAILED_COIN — 9039 (27 Nov 02:51): six DEFERRED_DATA_SAFETY_PROOF_8270 and four
        // DEFERRED_DATA_TOKEN_MAP_8080 endings set this backoff (failures 4, 296 s left on 2mp24h), and the backoff then ended
        // 30 later sealed tickets on the same coins (backoffEndedTicketAfter8702: 18 + 12) — of 27 SHITCOIN and 7 EXPRESS
        // tickets dropped after FDG approval, the largest cause. Nothing was quoted, built or sent on a data deferral: a
        // proof or a route that has not arrived yet says nothing about the coin, and when it lands (TicketRetry8327's
        // proof resume) the backoff still refused the buy. A data ending now closes the attempt with no backoff and no
        // failure counted; a failure the mint already carries (a real route, chase or economics failure) keeps its own
        // backoff and count untouched. The ticket still ends and its claim is still released (Executor.buyTerminalFail).
        if (side.equals("BUY", true) && dataEnding9041(reason)) {
            if (old != null) states[key] = old.copy(activeUntilMs = 0L, lastReason = reason, symbol = symbol)
            dataEndings9041.incrementAndGet()
            emit("BUY_TERMINAL_DATA_NO_BACKOFF_9041", side, mint, symbol, "reason=$reason processor=$processor failures=${old?.failures ?: 0}")
            emit("EXEC_LEASE_CLEARED", side, mint, symbol, "terminal=DATA_NO_BACKOFF reason=$reason")
            return
        }
        // V5.0.9592 §A_STALE_DECISION_IS_NOT_A_FAILED_COIN — a buy that ended because its decision aged past 30 s or the
        // price left the 2 % band (DecisionWindow9145) says the decision is out of date, not that the coin failed: nothing
        // was sent. It closes with no backoff and no failure counted, so the coin is decided again on its current price on
        // the next cycle by every gate as usual. Bounded: three such endings a minute per coin, then the ordinary backoff.
        if (side.equals("BUY", true) && staleDecisionEnding9592(reason) && staleRoom9592(mint, n)) {
            if (old != null) states[key] = old.copy(activeUntilMs = 0L, lastReason = reason, symbol = symbol)
            staleEndings9592.incrementAndGet()
            emit("BUY_TERMINAL_STALE_DECISION_NO_BACKOFF_9592", side, mint, symbol, "reason=$reason processor=$processor failures=${old?.failures ?: 0}")
            emit("EXEC_LEASE_CLEARED", side, mint, symbol, "terminal=STALE_DECISION_NO_BACKOFF reason=$reason")
            return
        }
        // V5.0.9731 (R031) — a size the wallet can no longer carry says nothing about the coin either: nothing was quoted, built
        // or sent. Same treatment and the same bound as a stale decision (three a minute per coin), then the ordinary backoff.
        if (side.equals("BUY", true) && walletSizeEnding9731(reason) && staleRoom9592(mint, n)) {
            if (old != null) states[key] = old.copy(activeUntilMs = 0L, lastReason = reason, symbol = symbol)
            emit("BUY_TERMINAL_WALLET_SIZE_NO_BACKOFF_9731", side, mint, symbol, "reason=$reason processor=$processor failures=${old?.failures ?: 0}")
            emit("EXEC_LEASE_CLEARED", side, mint, symbol, "terminal=WALLET_SIZE_NO_BACKOFF reason=$reason")
            return
        }
        val backoff = backoffFor(failures, side)
        if (old != null) {
            states[key] = old.copy(
                activeUntilMs = 0L,
                backoffUntilMs = n + backoff,
                failures = failures,
                lastProcessor = processor,
                lastReason = reason,
                symbol = symbol,
                failedAtMs = n,
            )
        }
        emit("${side.uppercase()}_TERMINAL_FAIL", side, mint, symbol, "reason=$reason processor=$processor failures=$failures backoffMs=$backoff")
        emit("EXEC_RETRY_BACKOFF_SET", side, mint, symbol, "reason=$reason processor=$processor failures=$failures backoffMs=$backoff")
    }

    /** Pure (V5.0.9041): a buy that ended on data that had not arrived (a named DEFERRED_DATA outcome), not on the coin. */
    internal fun dataEnding9041(reason: String): Boolean = reason.trim().startsWith("DEFERRED_DATA_")
    private val dataEndings9041 = AtomicLong(0L)
    fun dataEndings9041(): Long = dataEndings9041.get()

    /** Pure (V5.0.9592): a buy that ended on DecisionWindow9145's age or price-band check. */
    internal fun staleDecisionEnding9592(reason: String): Boolean =
        reason.contains(DecisionWindow9145.LATE_9145) || reason.contains(DecisionWindow9145.MOVED_9145)
    /** Pure (V5.0.9731): a buy that ended because the wallet, not the coin, no longer fits the sealed size. */
    internal fun walletSizeEnding9731(reason: String): Boolean = reason.trim().let {
        it == "SEALED_SIZE_EXCEEDS_CURRENT_CAP_7835" || it == "SEALED_SIZE_BELOW_CURRENT_MINIMUM_7835" ||
            it == "SEALED_INTENT_INVALIDATED_CAPACITY_CHANGED_7868" }
    /** Pure (V5.0.9592): room for another no-backoff stale ending: under three inside the coin's current minute. */
    internal fun staleRoomPure9592(windowStartMs: Long, count: Int, nowMs: Long): Boolean =
        nowMs - windowStartMs !in 0L..STALE_WINDOW_MS_9592 || count < STALE_MAX_9592
    private const val STALE_WINDOW_MS_9592 = 60_000L
    private const val STALE_MAX_9592 = 3
    private val staleSeen9592 = java.util.concurrent.ConcurrentHashMap<String, LongArray>()
    private val staleEndings9592 = AtomicLong(0L)
    private fun staleRoom9592(mint: String, nowMs: Long): Boolean {
        var ok = false
        staleSeen9592.compute(mint) { _, v ->
            val w = if (v == null || nowMs - v[0] !in 0L..STALE_WINDOW_MS_9592) longArrayOf(nowMs, 0L) else v
            ok = staleRoomPure9592(w[0], w[1].toInt(), nowMs)
            if (ok) w[1] = w[1] + 1L
            w
        }
        if (staleSeen9592.size > 2_000) staleSeen9592.entries.removeIf { nowMs - it.value[0] > STALE_WINDOW_MS_9592 }
        return ok
    }
    /** DiagnosisBrief8438: stale-decision endings that set no backoff. */
    fun staleLine9592(): String = "staleDecision9592[noBackoff=${staleEndings9592.get()} rule=a buy ended by the 30 s / 2 % decision window sets no backoff and counts no failure (three a minute per coin): the coin is decided again on its current price]"

    fun isActiveKey6514(key: String): Boolean {
        val n = now(); pruneExpired(n)
        return key.isNotBlank() && states[key]?.activeUntilMs?.let { it > n } == true
    }

    // Read-only: while any paper buy of the mint owns a lease, expiry must not cancel its ticket.
    internal fun hasActivePaperBuy9866(mint: String, nowMs: Long): Boolean =
        states.values.any { it.mint == mint && it.mode.equals("PAPER", true) &&
            it.side.equals("BUY", true) && it.activeUntilMs > nowMs }

    fun activeBuyLeases(): Int { val n = now(); pruneExpired(n); return states.values.count { it.side.equals("BUY", true) && it.activeUntilMs > n } }
    fun activeSellLeases(): Int { val n = now(); pruneExpired(n); return states.values.count { it.side.equals("SELL", true) && it.activeUntilMs > n } }
    /**
     * V5.0.8717 — how long a LIVE buy of [mint] by [processor] would still be refused by the backoff a failed attempt set
     * (0 = none). The same test [acquire] applies, read without acquiring: admission asks it before a ticket is spent.
     */
    fun buyBackoffLeftMs8717(mint: String, processor: String, nowMs: Long = now()): Long =
        states.values.filter { it.side.equals("BUY", true) && it.mode.equals("LIVE", true) && it.mint == mint && it.backoffUntilMs > nowMs &&
            (it.lastProcessor.equals(processor, true) || it.failures >= BUY_CAP_FAILURES) }
            .maxOfOrNull { it.backoffUntilMs - nowMs } ?: 0L

    fun activeBackoffs(): Int { val n = now(); pruneExpired(n); return states.values.count { it.backoffUntilMs > n } }

    fun formatForReport(): String {
        val n = now()
        pruneExpired(n)
        val buy = activeBuyLeases()
        val sell = activeSellLeases()
        val backs = activeBackoffs()
        val top = states.values.sortedByDescending { maxOf(it.activeUntilMs, it.backoffUntilMs) }.take(5)
            .joinToString(" · ") { st -> "${st.side}:${st.mint.take(6)}:${st.lastProcessor}:f${st.failures}:ttl=${maxOf(st.activeUntilMs, st.backoffUntilMs) - n}ms" }
        return "buy=$buy sell=$sell backoff=$backs" + (if (top.isNotBlank()) " | $top" else "") +
            " buyFails8702{${line8702(buyFails8702)}} backoffEndedTicketAfter8702{${line8702(buyBackoffHits8702)}} dataEndingsNoBackoff9041=${dataEndings9041.get()}"
    }

    // ── V5.0.8726 — each failed LIVE buy, with the facts it failed on ──
    // 8720: six tickets, six terminal failures, and the report held two reason names and two counts. Which coin, which
    // pool, what lock the provider reported, how far the quote had moved against which cap: none of it survived, so the
    // owner's "trace each of the six failures" could not be answered from the capture. The last [BUY_TERMINALS_KEPT_8726]
    // are kept with the coin's safety and pool facts at that moment and the chase check's own numbers.
    private const val BUY_TERMINALS_KEPT_8726 = 32
    private val buyTerminals8726 = java.util.ArrayDeque<String>()

    /** Pure: one kept line. */
    internal fun buyTerminalLine8726(atMs: Long, mint: String, symbol: String, processor: String, reason: String, facts: String): String =
        "${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(atMs))} ${mint.take(10)} ${symbol.take(12)} $processor ${reason.take(140)} | ${facts.ifBlank { "-" }}"

    private fun noteBuyTerminal8726(atMs: Long, mint: String, symbol: String, processor: String, reason: String) {
        val facts = try {
            val ts = com.lifecyclebot.engine.BotService.status.tokens[mint]
            val chase = try { com.lifecyclebot.engine.truth.EntryEconomics8329.lastChaseDetail8726(mint) } catch (_: Throwable) { null }
            if (ts == null) chase.orEmpty() else {
                val sf = ts.safety
                val ageMin = try { com.lifecyclebot.engine.truth.CanonicalTokenBirthTime7440.launchAgeMs7767(ts, atMs)?.let { it / 60_000L } } catch (_: Throwable) { null }
                "lpLock=${sf.lpLockPct} safetyAgeS=${if (sf.checkedAt > 0L) (atMs - sf.checkedAt) / 1000L else -1L} tier=${sf.tier} pool=${ts.tokenMap.poolAddress.ifBlank { ts.pairAddress }.take(10)} " +
                    "liq=${ts.lastLiquidityUsd.toLong()} mcap=${ts.lastMcap.toLong()} ageMin=${ageMin ?: "?"} priceAgeS=${if (ts.lastPriceUpdate > 0L) (atMs - ts.lastPriceUpdate) / 1000L else -1L}" +
                    (if (chase != null) " chase[$chase]" else "") +
                    // V5.0.9607 — the pre-trade gate's own figures for this refusal (the pool and the reading it refused on)
                    ((try { com.lifecyclebot.engine.PreTradeHardGate.lastBlockDetail9607(mint, reason, atMs) } catch (_: Throwable) { null })
                        ?.let { " gate[$it]" } ?: "")
            }
        } catch (_: Throwable) { "" }
        synchronized(buyTerminals8726) {
            buyTerminals8726.addLast(buyTerminalLine8726(atMs, mint, symbol, processor, reason, facts))
            while (buyTerminals8726.size > BUY_TERMINALS_KEPT_8726) buyTerminals8726.removeFirst()
        }
    }

    /** V5.0.9767 — an approved buy the entry zone stopped is named here too: 11 of the 47 tickets of 28 Dec had a reason and no coin. */
    internal fun noteNotOpened9767(mint: String, symbol: String, lane: String, reason: String) =
        noteBuyTerminal8726(now(), mint, symbol, lane, reason)

    /** The report's block: the last failed live buys, oldest first. */
    fun buyTerminalsForReport8726(): String = synchronized(buyTerminals8726) {
        if (buyTerminals8726.isEmpty()) "none" else buyTerminals8726.joinToString("\n    ", prefix = "\n    ")
    }

    // ── V5.0.8702 — which failed buy set each backoff ──
    // 8689: 30 sealed LIVE tickets, 5 buys. 9 tickets ended on a lease backoff (BUY_LEASE_BACKOFF_ENDS_TICKET_8545) set by
    // an earlier failed attempt on the same coin, and 18 BUY_TERMINAL_FAILs were counted with no reason beside them.
    private val buyFails8702 = ConcurrentHashMap<String, AtomicLong>()
    private val buyBackoffHits8702 = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: a failure reason's family — its first two ':' segments, without the per-coin detail after them. */
    internal fun reasonFamily8702(reason: String): String =
        reason.trim().split(':').take(2).joinToString(":").replace(com.lifecyclebot.engine.Rx9764.of("[^A-Za-z0-9_:]"), "_").take(64).ifBlank { "UNNAMED" }

    private fun count8702(into: ConcurrentHashMap<String, AtomicLong>, reason: String) {
        if (into.size > 200) return
        into.computeIfAbsent(reasonFamily8702(reason)) { AtomicLong(0) }.incrementAndGet()
    }

    private fun line8702(from: ConcurrentHashMap<String, AtomicLong>): String =
        from.entries.sortedByDescending { it.value.get() }.take(8).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "none" }

    private fun emit(tag: String, side: String, mint: String, symbol: String, detail: String) {
        try { PipelineHealthCollector.labelInc(tag) } catch (_: Throwable) {}
        try { ForensicLogger.lifecycle(tag, "side=$side mint=${mint.take(10)} symbol=$symbol $detail") } catch (_: Throwable) {}
    }
}
