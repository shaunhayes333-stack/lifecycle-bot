package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6835 §MISSING_MARK_EXIT_VETO — operator diagnosis (Feb 2026):
 *
 *   "Many recent trades are being closed at effectively 100% loss,
 *    including UNIVERSAL_HARD_FLOOR_-99PCT, despite normal-looking entry
 *    values. That pattern strongly points at price/mark failure being
 *    interpreted as economic collapse rather than genuine price
 *    movement.
 *
 *    canonicalOpen=83, exitVisible=83, missingMark=71 — extremely poor
 *    mark coverage for an active portfolio. Many marks shown in the
 *    event stream are 2–8 minutes old against a 60-second freshness
 *    requirement."
 *
 * PURPOSE — refuse to produce a catastrophic terminal exit
 * (UNIVERSAL_HARD_FLOOR / CATASTROPHIC_HARD_BACKSTOP / anything with a
 * -N% suffix meaning the position has ostensibly lost near everything)
 * when the mark that would justify that closure is missing or stale.
 * Instead, defer the exit and emit EXIT_DEFERRED_MISSING_MARK_6835.
 *
 * WHY THIS IS THE CORRECT PLACE — the ledger, journal and adaptive
 * learners all consume terminal closures. Once a synthetic -100% enters
 * the stream it poisons every downstream surface (strategy expectancy,
 * losing-pattern memory, forward-outcome model, unified policy head).
 * The only economically safe response to a missing mark on a
 * catastrophic threshold is to WAIT for a live mark; genuine
 * catastrophic moves recur repeatedly and will trigger the veto to
 * lift on the very next fresh tick.
 *
 * SCOPE
 *   * Blocks: UNIVERSAL_HARD_FLOOR_*, CATASTROPHIC_HARD_BACKSTOP_*,
 *             UNIVERSAL_PEAK_LOCK_* when signal is stale.
 *   * Does NOT block: THIN_LIQ_*, LIQ_DRAIN_*, RUG_* (these read
 *             liquidity, not mark price — different failure surface).
 *   * Price-based STOP/SL, TRAIL and TARGET_HIT siblings share the same
 *             freshness contract, even when computed by another exit path.
 *   * Does NOT block: MANUAL_* (operator liquidation is independent of marks).
 *
 * WIRING — Executor.doHardStops() line 7078+ and
 *          BotService.universalExitSweep() line 19570+.
 */
object MissingMarkExitVeto6835 {

    /** Marks are considered stale beyond this age. Operator directive
     *  cited a 60-second freshness requirement. */
    private const val MARK_MAX_AGE_MS = 60_000L

    // Stop-loss aliases use SL as a complete reason token (STRICT_SL_-8,
    // LANE_HARD_15PCT_SL_CORE), not the word STOP. Cache the classifier.
    private val STOP_LOSS_ALIAS_7836 = Regex("(?:^|_)SL(?:_|$)")

    /** If MarkPriceFreshnessTelemetry6832 says the numeric price value
     *  has not changed for this long, the mark is treated as frozen
     *  (carry-forward pocket) regardless of `markUpdatedAtMs`. This is
     *  the actual poisoning surface documented in 6832. */
    private const val MARK_FROZEN_MS = 120_000L

    /**
     * V5.0.6882 §DEFERRAL_IS_NOT_A_DISPOSITION — bound on how long a single
     * position may be held open by this veto.
     *
     * The 6835 design rests on one premise, stated in its own header:
     * "genuine catastrophic moves recur repeatedly and will trigger the veto
     * to lift on the very next fresh tick." That premise holds for a feed
     * blip. It fails for the case the veto fires on most: a token whose pool
     * has actually been drained. There is no next fresh tick — the mark is
     * gone for good — so the veto became an unbounded hold. The position
     * could never close, its basis stayed in openCost forever, and it
     * permanently consumed a slot against POSITION_HARD_CAP.
     *
     * Operator 5.0.6881 shows the end state of that: 103 open positions,
     * cash 6.10 of 41.38 equity, ORDER_SIZE_BLOCKED_EXIT_THROUGHPUT_6758=873,
     * POSITION_HARD_CAP_EXIT_THROUGHPUT=120, CASH_STARVED_EXIT_THROUGHPUT=60.
     * Inventory that cannot be released is inventory that cannot compound.
     *
     * The bound keeps the veto's actual purpose intact — it still refuses to
     * mint a synthetic -N% economic terminal from a bad mark — while giving
     * the deferral a terminal disposition. Past the bound the close is
     * allowed but flagged `markUntrusted6882`, the caller appends
     * MARK_UNTRUSTED_6882 to the reason, and Executor's `accountingTrainable`
     * refuses to train on it. Capital comes back; the learners never see it.
     *
     * Both conditions must hold, so a 1–2 minute provider blip cannot trip
     * the release: the deferral must be older than MAX_DEFER_MS *and* have
     * been retried at least MIN_DEFER_ATTEMPTS times.
     *
     * V5.0.6893 §THE_BOUND_NEEDED_A_CEILING — operator 5.0.6892 measured the
     * 6882 bound doing almost nothing:
     *   vetoed=599 boundReleased6882=1 heldNow=11 oldestHeld=1789s
     * One release. Eleven positions held, the oldest for thirty minutes against
     * a ten-minute bound. The `AND attempts >= 20` is the reason: this veto is
     * only consulted when a catastrophic exit reason is actually proposed, and
     * the universal sweep walks a rotating 24-of-100 slice, so a position can
     * sit half an hour without being consulted twenty times. The condition that
     * was meant to stop a provider blip tripping the release also stopped the
     * release from ever happening for a slowly-visited position.
     *
     * Consequence, straight from the same snapshot: 100 open positions,
     * POSITION_HARD_CAP_EXIT_THROUGHPUT as the top hard block,
     * ORDER_SIZE_BLOCKED_EXIT_THROUGHPUT_6758=1849, BLUECHIP with 480 pending
     * intents and sized=0, CORE holding 0.0 of a 4.3 SOL target. Inventory that
     * cannot be released is inventory that cannot compound.
     *
     * HARD_DEFER_MS is an unconditional ceiling on top of the existing rule.
     * Past it the position is released on age alone, however rarely it has been
     * consulted. Twenty minutes is still far longer than any credible provider
     * blip, so the protection 6882 was built for is intact.
     */
    private const val MAX_DEFER_MS = 600_000L
    private const val MIN_DEFER_ATTEMPTS = 20L
    private const val HARD_DEFER_MS = 1_200_000L

    private const val CATASTROPHE_RETRY_MS_8008 = 10L * 60_000L
    private val freshCatastrophe8008 = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val vetoCount = AtomicLong(0L)
    private val allowCount = AtomicLong(0L)
    private val freshBypassCount = AtomicLong(0L)
    private val boundReleaseCount = AtomicLong(0L)

    private class Deferral(val firstAtMs: Long) {
        val attempts = AtomicLong(0L)
    }

    private val deferrals = ConcurrentHashMap<String, Deferral>()

    data class Verdict(
        val allow: Boolean,
        val reason6835: String,
        /** V5.0.6882 — true when `allow` is only granted because the
         *  deferral bound expired, NOT because the mark became fresh. The
         *  resulting closure is economically untrustworthy and must not
         *  reach any learner. */
        val markUntrusted6882: Boolean = false,
    )

    /** A floor evaluated on the held quote must be rechecked on that same
     * basis. Raw chart telemetry has no clock or freeze authority over a
     * separately verified live quote. No timeout release for this path. */
    internal fun heldLock9499(ts: com.lifecyclebot.data.TokenState, reason: String): Verdict? {
        val lock = com.lifecyclebot.engine.LiveProfitLock9499
        if (!lock.isLock(reason)) return null
        return if (lock.validRequest(ts, reason)) Verdict(true, "HELD_NET_FLOOR_CONFIRMED_9499")
            else Verdict(false, "HELD_NET_FLOOR_INVALIDATED_9499")
    }

    /**
     * Consult before emitting any terminal catastrophic exit reason.
     *  * mintKey            — canonical mint key for
     *                         MarkPriceFreshnessTelemetry6832 lookup.
     *  * markPrice          — the price value about to be used to
     *                         compute the -N% closure.
     *  * markUpdatedAtMs    — publish time of that price on the
     *                         position (0 if unknown).
     *  * exitReason         — the terminal reason being proposed.
     */
    fun evaluate(
        mintKey: String,
        markPrice: Double,
        markUpdatedAtMs: Long,
        exitReason: String,
    ): Verdict {
        val nowMs = System.currentTimeMillis()

        val reason = exitReason.uppercase()
        val independentSafety = listOf("MANUAL", "RUG", "LIQ_DRAIN", "THIN_LIQ").any(reason::contains)
        val priceBased = !independentSafety && (
            STOP_LOSS_ALIAS_7836.containsMatchIn(reason) ||
                listOf("STOP", "HARD_FLOOR", "CATASTROPH", "TRAIL", "TAKE_PROFIT", "PEAK_LOCK", "PROFIT_LOCK", "TARGET_HIT",
                    // V5.0.7884 — price-based siblings that sold on the same stale mark the
                    // veto refuses for a stop. STALE_PRICE_FORCED stays exempt on purpose:
                    // its trigger is the dark feed itself, not a price.
                    "FLUID_FLOOR", "EARLY_CUT", "CORTEX_EXIT_7897").any(reason::contains)
            )
        if (!priceBased) {
            allowCount.incrementAndGet()
            return Verdict(true, "NON_PRICE_REASON_7835")
        }

        // V5.0.8008 — a catastrophe that already fired on a FRESH mark is not vetoed on its retries:
        // a rugged curve stops trading, so the mark freezes at the crash price and every retry of
        // the stop used to be held for up to 20 minutes as "stale".
        val catastrophe8008 = reason.contains("CATASTROPH")
        if (catastrophe8008) {
            val firedAt = freshCatastrophe8008[mintKey]
            if (firedAt != null && nowMs - firedAt <= CATASTROPHE_RETRY_MS_8008) {
                allowCount.incrementAndGet()
                return Verdict(true, "CATASTROPHE_RETRY_AFTER_FRESH_FIRE_8008")
            }
        }

        // Mark price must be a legal number.
        if (!markPrice.isFinite() || markPrice <= 0.0) {
            return deferOrRelease(mintKey, exitReason, nowMs, "MARK_NONFINITE_OR_NONPOSITIVE", "MARK_NONFINITE_OR_NONPOSITIVE")
        }

        // markUpdatedAtMs freshness gate.
        val markAgeMs = if (markUpdatedAtMs > 0L) (nowMs - markUpdatedAtMs).coerceAtLeast(0L) else Long.MAX_VALUE
        if (markAgeMs > MARK_MAX_AGE_MS) {
            return deferOrRelease(
                mintKey, exitReason, nowMs,
                "MARK_AGE_${markAgeMs / 1000L}s_EXCEEDS_${MARK_MAX_AGE_MS / 1000L}s",
                "MARK_STALE_${markAgeMs / 1000L}s",
            )
        }

        // MarkPriceFreshnessTelemetry6832 frozen check — the price may
        // have been touched (markUpdatedAtMs is fresh) but the numeric
        // value hasn't changed in a very long time. That's the
        // carry-forward pocket documented in 6832.
        val frozen6882 = try {
            val snap = MarkPriceFreshnessTelemetry6832.snapshot(mintKey)
            val ageSinceChange = snap.ageSinceChangeMs
            if (ageSinceChange >= 0L && ageSinceChange > MARK_FROZEN_MS) {
                Pair(ageSinceChange, snap.carryForwardCount)
            } else null
        } catch (_: Throwable) {
            // Telemetry not initialised — fall through to allow.
            null
        }
        if (frozen6882 != null) {
            val (ageSinceChange, carryFwd) = frozen6882
            return deferOrRelease(
                mintKey, exitReason, nowMs,
                "MARK_FROZEN_${ageSinceChange / 1000L}s_carryFwd=$carryFwd",
                "MARK_FROZEN_${ageSinceChange / 1000L}s",
            )
        }

        // Fresh mark — the deferral (if any) has served its purpose and is
        // discarded so a later unrelated stall starts its own clock.
        deferrals.remove(mintKey)
        freshBypassCount.incrementAndGet()
        if (catastrophe8008) {
            if (freshCatastrophe8008.size > 500) freshCatastrophe8008.entries.removeIf { nowMs - it.value > CATASTROPHE_RETRY_MS_8008 }
            freshCatastrophe8008[mintKey] = nowMs
        }
        return Verdict(true, "MARK_FRESH_${markAgeMs / 1000L}s")
    }

    /**
     * V5.0.6882 — the single veto exit point. Defers while the bound holds;
     * once the bound expires, releases the position with
     * `markUntrusted6882 = true` so the caller can tag the closure and keep
     * it out of learning.
     */
    private fun deferOrRelease(
        mintKey: String,
        exitReason: String,
        nowMs: Long,
        detail: String,
        verdictReason: String,
    ): Verdict {
        // V5.0.8288 — the trade tape's newest executed print proves the stop: no hold for a feed that will not refresh.
        if (StopMark8288.tapeConfirmsStop8288(mintKey, exitReason, nowMs)) {
            deferrals.remove(mintKey)
            allowCount.incrementAndGet()
            return Verdict(true, "TAPE_PRINT_CONFIRMS_STOP_8288_$verdictReason")
        }
        val d = deferrals.computeIfAbsent(mintKey) { Deferral(nowMs) }
        val attempts = d.attempts.incrementAndGet()
        val heldMs = (nowMs - d.firstAtMs).coerceAtLeast(0L)
        // V5.0.6893 — age alone releases past HARD_DEFER_MS. See the constant's
        // note: the attempt count starves for positions the rotating exit slice
        // rarely reaches, which is exactly the population that most needs
        // releasing.
        val ceilingHit6893 = heldMs > HARD_DEFER_MS
        if ((heldMs > MAX_DEFER_MS && attempts >= MIN_DEFER_ATTEMPTS) || ceilingHit6893) {
            deferrals.remove(mintKey)
            boundReleaseCount.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("EXIT_DEFERRAL_BOUND_RELEASED_6882")
                // V5.0.6893 — distinguish the two release paths so the operator
                // can see whether the attempt-counted rule or the age ceiling is
                // doing the work. If the ceiling dominates, the rotating exit
                // slice is not reaching these positions often enough and THAT is
                // the thing to fix next.
                if (ceilingHit6893) {
                    PipelineHealthCollector.labelInc("EXIT_DEFERRAL_AGE_CEILING_RELEASED_6893")
                }
                ForensicLogger.lifecycle(
                    "EXIT_DEFERRAL_BOUND_RELEASED_6882",
                    "mint=${mintKey.take(10)} proposedReason=$exitReason detail=$detail " +
                        "heldMs=$heldMs attempts=$attempts boundMs=$MAX_DEFER_MS " +
                        "ceiling6893=$ceilingHit6893 ceilingMs=$HARD_DEFER_MS " +
                        "action=release_position_mark_untrusted_excluded_from_learning",
                )
            } catch (_: Throwable) {}
            return Verdict(true, "DEFERRAL_BOUND_EXCEEDED_${heldMs / 1000L}s_$verdictReason", markUntrusted6882 = true)
        }
        vetoCount.incrementAndGet()
        emitVeto(mintKey, exitReason, "${detail}_held${heldMs / 1000L}s_try$attempts")
        return Verdict(false, verdictReason)
    }

    private fun emitVeto(mintKey: String, exitReason: String, detail: String) {
        // V5.0.8950 — an exit appraisal with no mark reads the price from the chain now (curve reserves / pool vaults)
        try { ChainConfirm8950.confirmMint8950(mintKey, listOf("PRICE"), "EXIT") } catch (_: Throwable) {}
        try {
            PipelineHealthCollector.labelInc("EXIT_DEFERRED_MISSING_MARK_6835")
            PipelineHealthCollector.labelInc("EXIT_DEFERRED_MISSING_MARK_6835_${
                exitReason.take(48).replace(com.lifecyclebot.engine.Rx9764.of("[^A-Za-z0-9_]"), "_")
            }")
            ForensicLogger.lifecycle(
                "EXIT_DEFERRED_MISSING_MARK_6835",
                "mint=${mintKey.take(10)} proposedReason=$exitReason detail=$detail " +
                    "action=defer_terminal_close_until_fresh_mark",
            )
        } catch (_: Throwable) {}
    }

    data class Summary(
        val vetoed: Long,
        val allowed: Long,
        val freshBypass: Long,
        val boundReleased: Long,
        val heldNow: Int,
        val oldestHeldMs: Long,
    )

    fun summary(): Summary {
        val nowMs = System.currentTimeMillis()
        val oldest = deferrals.values.minOfOrNull { it.firstAtMs } ?: 0L
        return Summary(
            vetoed = vetoCount.get(),
            allowed = allowCount.get(),
            freshBypass = freshBypassCount.get(),
            boundReleased = boundReleaseCount.get(),
            heldNow = deferrals.size,
            oldestHeldMs = if (oldest > 0L) (nowMs - oldest).coerceAtLeast(0L) else 0L,
        )
    }

    /**
     * V5.0.6882 — this line had zero callers, so an authority capable of
     * holding every protective exit open was completely invisible in the
     * operator snapshot. Now rendered by PipelineHealthCollector.
     */
    fun statusLine(): String {
        val s = summary()
        return "vetoed=${s.vetoed} allowedNonCatastrophic=${s.allowed} " +
            "freshCatastrophicAllowed=${s.freshBypass} boundReleased6882=${s.boundReleased} " +
            "heldNow=${s.heldNow} oldestHeld=${s.oldestHeldMs / 1000L}s held=[${heldNames8027()}]"
    }

    /** V5.0.8027 — owner: "what coin is unmanaged. give me a name". Each held coin: symbol, mint, seconds held. */
    private fun heldNames8027(nowMs: Long = System.currentTimeMillis()): String =
        deferrals.entries.sortedBy { it.value.firstAtMs }.take(8).joinToString(" · ") { (mint, d) ->
            val sym = try { com.lifecyclebot.engine.BotService.status.tokens[mint]?.symbol } catch (_: Throwable) { null }
            "${sym ?: "?"} $mint ${(nowMs - d.firstAtMs).coerceAtLeast(0L) / 1000L}s"
        }.ifEmpty { "-" }

    /** V5.0.8094 — a position retired after its canonical close is no longer held (EMUZCh read heldNow=1 for 1,890 s). */
    fun release8094(mintKey: String) { deferrals.remove(mintKey) }
    internal fun finalized9292(mint: String, closedAt: Long) {
        val d = deferrals[mint] ?: return
        if (d.firstAtMs <= closedAt) deferrals.remove(mint, d)
    }


    internal fun clearForTest() {
        vetoCount.set(0L); allowCount.set(0L); freshBypassCount.set(0L)
        boundReleaseCount.set(0L); deferrals.clear(); freshCatastrophe8008.clear()
    }
}
