package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8189 — A LIFECYCLE HOLD NEEDS RUNNER EVIDENCE.
 *
 * Owner diagnosis of 5.0.8186: 6 live positions, 50 exit-gate evaluations, 0 confirmed sells and 261 lifecycle-hold
 * deferrals. LifecycleHold8065 held every position bought in a lifecycle lane (MOONSHOT / QUALITY / BLUECHIP / CORE)
 * or carrying a runner ticket: its ordinary stops were deferred to the -40% floor, StopAuthority7887 reported the
 * -40% floor as the position's stop, and the scalp ladder (SpikeCapture7943) never ran because the hold sells only its
 * own +100% take. An UNPROVEN loser was therefore held through a loss far past its lane doctrine stop (4-25%,
 * StopAuthority7887), and an unproven winner never banked a rung.
 *
 * The hold now applies only to a position with runner evidence ([Evidence8189]):
 *  - [Evidence8189.PROVEN_PEAK]: the chain-verified, corroborated position peak reached +100%
 *    (RunnerExitContract8136.provenPromotion8136 — position.peakGainPct only ratchets on a corroborated mark);
 *  - [Evidence8189.SEALED_RUNNER_PROVEN_SETUP]: the immutable entry style is a runner style (or RunnerPlan8153 sealed
 *    it a runner) AND the lane's playbook record of the setup it is showing is proven to pay
 *    (LanePlaybook7907.provenSetup8056: 30+ graded labels, mean - SE > 0). A proven setup latches for the position.
 * Anything else is [Evidence8189.UNPROVEN]: it takes its lane's ordinary exits, its lane stop and its profit ladder.
 * Tier-1 exits were never held (LifecycleHold8065.passes8065 / RunnerExitContract8136.emergency8136) and still are not.
 *
 * Every deferral is named ([deferralReason8189]: evidence + exit tier) and a hold that later lets an exit go at a
 * worse gross than the exit it first deferred is counted as REGRET ([regret8189]).
 */
object LifecycleEvidence8189 {

    // V5.0.8695 — RUNNER_TICKET: a runner ticket (RunnerTicket8073) is held as its own contract says.
    enum class Evidence8189 { PROVEN_PEAK, SEALED_RUNNER_PROVEN_SETUP, RUNNER_TICKET, FIRMING_RUNNER_8851, UNPROVEN }

    /** A hold that releases more than this many gross points below its first deferral is regret, not noise. */
    private const val REGRET_PP_8189 = 1.0
    private const val SETUP_RECHECK_MS_8189 = 60_000L
    private const val MAX_KEYS_8189 = 2_000
    private const val MAX_REASON_KEYS_8189 = 48

    // ── pure ──

    /** Pure: the runner evidence of a position. */
    fun evidence8189(sealedRunner: Boolean, setupProven: Boolean, corroboratedPeakPct: Double): Evidence8189 = when {
        RunnerExitContract8136.provenPromotion8136(corroboratedPeakPct) -> Evidence8189.PROVEN_PEAK
        sealedRunner && setupProven -> Evidence8189.SEALED_RUNNER_PROVEN_SETUP
        else -> Evidence8189.UNPROVEN
    }

    /**
     * 8851: an already-sealed runner with an independently corroborated early lift and a FRESH,
     * standing/firming structure need not wait for 30 historical labels on that exact setup
     * before it can survive a routine scalp exit. This is transient evidence, NOT a permanent
     * hold or a live-entry permission. On a reversal, stale mark, red move or lost continuation,
     * it returns false; tier-1 risk exits and the existing loser/give-back releases still pass.
     */
    fun firmingRunner8851(sealed: Boolean, confirmedContinuation: Boolean, verifiedPeakPct: Double,
                          liveGrossPct: Double, priceAgeMs: Long): Boolean =
        sealed && confirmedContinuation && verifiedPeakPct.isFinite() && verifiedPeakPct in 25.0..100_000.0 &&
            liveGrossPct.isFinite() && liveGrossPct >= 15.0 && liveGrossPct >= verifiedPeakPct * 0.75 &&
            priceAgeMs in 0L..5_000L

    /** Pure: may a lifecycle hold apply to a position with this evidence? */
    fun holds8189(e: Evidence8189): Boolean = e != Evidence8189.UNPROVEN

    /** Pure: the named reason a hold deferred [exitReason] (evidence + the exit's authority tier). */
    fun deferralReason8189(e: Evidence8189, exitReason: String): String =
        "LIFECYCLE_HOLD_8189_${e.name}_${RunnerExitContract8136.tierOf8136(exitReason).name}"

    /** Pure: the exit a hold finally let go was worse than the exit it first deferred. */
    fun regret8189(grossAtFirstDeferral: Double, grossAtRelease: Double): Boolean =
        grossAtFirstDeferral.isFinite() && grossAtRelease.isFinite() && grossAtRelease < grossAtFirstDeferral - REGRET_PP_8189

    // ── live evidence ──

    private class Setup8189(val proven: Boolean, val atMs: Long)
    private val setups = ConcurrentHashMap<String, Setup8189>()

    private fun key8189(ts: TokenState) = "${ts.mint}|${ts.position.entryTime}"

    /** The evidence of [ts]'s open position ([lane] = its canonical lane). Cheap: the setup read is cached per position. */
    fun evidenceFor8189(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis()): Evidence8189 {
        // V5.0.9465 — a recorded economic peak and a raw-price current are not the same evidence.
        val profit9465 = if (ts.position.isPaperPosition) null else com.lifecyclebot.engine.truth.PositionDisplayTruth8078.profitReturn9465(ts, nowMs)
        val peak = if (ts.position.isPaperPosition) ts.position.peakGainPct else profit9465?.peakPct ?: Double.NaN
        if (RunnerExitContract8136.provenPromotion8136(peak)) return Evidence8189.PROVEN_PEAK
        // V5.0.8695 §A_TICKET_IS_HELD_LIKE_A_TICKET — RunnerTicket8073's contract is a small, budgeted buy "held under the
        // lifecycle rules ... so most tickets lose and the few that run pay for all of them". 8189 put this evidence test
        // ahead of the ticket check in LifecycleHold8065.holding8065, so a ticket took its lane's ordinary stops and was cut
        // on noise before it could run: 8689 tickets paid 0 / died 3, live closes held 1-4 minutes at -4 .. -15 %, while the
        // same lane's labels are negative at 5 minutes and positive at the hour (8680 MOONSHOT 60 m +5.8 %, runner-carried).
        // The ticket is bounded by its own budget (<= 10 % of equity) and record door (SelectionDoors8310), and the hold
        // still releases a ticket that never ran (LifecycleHold8065.unprovenLoser8109: -20 %, or red for 45 minutes), whose
        // metrics collapsed, or that hits a tier-1 / structural exit.
        if (try { RunnerTicket8073.isTicket8073(ts.mint, nowMs) } catch (_: Throwable) { false }) return Evidence8189.RUNNER_TICKET
        if (!sealedRunner8189(ts)) return Evidence8189.UNPROVEN
        if (setupProven8189(ts, lane, nowMs)) return Evidence8189.SEALED_RUNNER_PROVEN_SETUP
        // 8114 allowed runner-lane protection from entry. 8189 correctly removed it for unproven
        // LOSERS, but also dropped a runner showing proven early lift and live standing structure.
        // Restore the narrow firming window, not blanket lane-based -40% holds.
        val gross = if (!ts.position.isPaperPosition) profit9465?.pnlPct ?: Double.NaN
            else if (ts.position.entryPrice > 0.0 && ts.lastPrice > 0.0) (ts.lastPrice / ts.position.entryPrice - 1.0) * 100.0 else Double.NaN
        val sealed = try { RunnerLive8153.plan8153(ts) == RunnerPlan8153.Plan8153.RUNNER_SEALED } catch (_: Throwable) { false }
        val continuing = try { RunnerLive8153.continuationConfirmed8153(ts) } catch (_: Throwable) { false }
        if (firmingRunner8851(sealed, continuing, peak, gross, nowMs - (profit9465?.markAtMs ?: ts.lastPriceUpdate))) {
            try { PipelineHealthCollector.labelInc("LIFECYCLE_FIRMING_RUNNER_HELD_8851") } catch (_: Throwable) {}
            return Evidence8189.FIRMING_RUNNER_8851
        }
        return Evidence8189.UNPROVEN
    }

    private fun sealedRunner8189(ts: TokenState): Boolean {
        val style = try { TradeExitContract8077.sealedStyle8136(ts) } catch (_: Throwable) { "" }
        if (RunnerExitContract8136.sealedRunnerStyle8136(style)) return true
        return try { RunnerLive8153.plan8153(ts) == RunnerPlan8153.Plan8153.RUNNER_SEALED } catch (_: Throwable) { false }
    }

    private fun setupProven8189(ts: TokenState, lane: String, nowMs: Long): Boolean {
        val k = key8189(ts)
        val seen = setups[k]
        if (seen != null && (seen.proven || nowMs - seen.atMs in 0L until SETUP_RECHECK_MS_8189)) return seen.proven
        val proven = try { com.lifecyclebot.engine.cortex.LanePlaybook7907.provenSetup8056(ts, lane, nowMs) != null } catch (_: Throwable) { false }
        if (setups.size > MAX_KEYS_8189 && !setups.containsKey(k)) setups.clear()
        setups[k] = Setup8189(proven, nowMs)
        return proven
    }

    /** Test seam / restore: record the setup verdict of [ts]'s position. */
    internal fun noteSetupProven8189(ts: TokenState, proven: Boolean, nowMs: Long = System.currentTimeMillis()) {
        setups[key8189(ts)] = Setup8189(proven, nowMs)
    }

    // ── deferral audit ──

    private class Deferral8189(val firstGross: Double, val firstAtMs: Long) { @Volatile var count = 0 }
    private val deferrals = ConcurrentHashMap<String, Deferral8189>()
    private val byReason = ConcurrentHashMap<String, AtomicLong>()
    private val unprovenNotHeld = AtomicLong(0)
    private val released = AtomicLong(0)
    private val regrets = AtomicLong(0)
    private var regretPpSum = 0.0

    /** LifecycleHold8065.defer8065: the hold deferred an exit of the position [key] under [reasonName] at [grossPct]. */
    fun noteDeferral8189(key: String, reasonName: String, grossPct: Double, nowMs: Long = System.currentTimeMillis()) {
        if (deferrals.size > MAX_KEYS_8189 && !deferrals.containsKey(key)) deferrals.clear()
        deferrals.computeIfAbsent(key) { Deferral8189(grossPct, nowMs) }.count++
        if (byReason.size < MAX_REASON_KEYS_8189 || byReason.containsKey(reasonName)) byReason.computeIfAbsent(reasonName) { AtomicLong(0) }.incrementAndGet()
        try { PipelineHealthCollector.labelInc(reasonName) } catch (_: Throwable) {}
    }

    /**
     * LifecycleHold8065.defer8065: an exit of [key] passes the hold at [grossPct]. When the hold had deferred earlier
     * exits, the episode settles: true = regret (worse than the first deferred exit), false = not, null = never deferred.
     */
    fun noteRelease8189(key: String, grossPct: Double): Boolean? {
        val d = deferrals.remove(key) ?: return null
        released.incrementAndGet()
        val regret = regret8189(d.firstGross, grossPct)
        if (regret) {
            regrets.incrementAndGet()
            synchronized(this) { regretPpSum += d.firstGross - grossPct }
            try { PipelineHealthCollector.labelInc("LIFECYCLE_HOLD_REGRET_8189") } catch (_: Throwable) {}
        }
        return regret
    }

    /** LifecycleHold8065.defer8065: a lifecycle-lane position was not held because it has no runner evidence. */
    fun noteUnprovenNotHeld8189() {
        unprovenNotHeld.incrementAndGet()
        try { PipelineHealthCollector.labelInc("LIFECYCLE_UNPROVEN_NOT_HELD_8189") } catch (_: Throwable) {}
    }

    /** The current deferral episode of [key]: (deferrals, gross at the first one), or null. For the proof table. */
    fun deferralOf8189(key: String): Pair<Int, Double>? = deferrals[key]?.let { it.count to it.firstGross }

    fun statusLine8189(): String {
        val top = byReason.entries.sortedByDescending { it.value.get() }.take(6)
            .joinToString(",") { "${it.key.removePrefix("LIFECYCLE_HOLD_8189_")}=${it.value.get()}" }.ifBlank { "-" }
        val n = regrets.get()
        val mean = if (n > 0L) "%.1f".format(synchronized(this) { regretPpSum } / n) else "-"
        return "evidence8189[deferring=${deferrals.size} released=${released.get()} regret=$n meanRegretPp=$mean " +
            "unprovenNotHeld=${unprovenNotHeld.get()} reasons=[$top]]"
    }

    internal fun resetForTest8189() {
        setups.clear(); deferrals.clear(); byReason.clear()
        unprovenNotHeld.set(0); released.set(0); regrets.set(0)
        synchronized(this) { regretPpSum = 0.0 }
    }
}
