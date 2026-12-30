package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9520 §PER_COIN_BIND — a forecast built from a lane's pooled record may not cancel one coin's buy until its own calls
 * have been graded. Owner, 14 Dec 22:26: "you keep working on aggregate data which ive banned you from"; 22:29: "youve made it
 * read, scan, judge and score and trade on aggregate data"; 23:12: "any locked rules that no longer make sense modify".
 *
 * The fault this ends (22:01 report, build 9511). PROJECT_SNIPER saw 54 coins and qualified 5; none reached the final buy check.
 * Its buy block ran 46 times and PredictiveEntryOracle6915 answered REFUSE 46 times (SNIPER_ORACLE_REFUSE_BINDING_7406 = 46).
 * That forecast blends the lane's and the book's past results; with the lane's pooled record negative it says no to every coin
 * in the lane, whatever the coin itself shows. Its own proof (OracleEdgeProof7263) read ADVISORY with 0 admitted and 0 refused
 * calls graded. Every other caller (CanonicalAssetEntryContract6551, FinalDecisionGate, LearnedAdmissionAuthority6846) already
 * lets that REFUSE bind only when the proof is PROVEN and the estimator is not degenerate, or when the refusal is a recorded
 * hard-safety fact. The sniper block alone bound on any REFUSE.
 *
 * What stays: a recorded hard-safety refusal (serial-rug creator, tier-B risk read) still zeroes the buy at once. A proven,
 * non-degenerate forecast still binds. Every later check (final decision gate, candidate admission with its per-coin record
 * doors, trade authorizer, sizing, exit safety) still judges the coin itself. Nothing is admitted by this object.
 *
 * Each coin the forecast said no to is kept on its own row (full mint, lane, score, the forecast's reason and the pooled
 * number it used, whether it bound) so the report names them one by one. No average is taken over the rows.
 */
object PerCoinBind9520 {
    private val PATTERN_9764 = Regex("\\s+")   // compiled once
    private const val RULE_9520 = "a pooled forecast cancels a coin's buy only as a recorded hard-safety fact or once its own graded calls " +
        "are PROVEN and not degenerate; otherwise it is advisory and the coin walks on to the checks that read the coin itself"

    /** Pure. The one binding test for a pooled forecast's no. */
    fun forecastBinds9520(refused: Boolean, hardSafety: Boolean, proven: Boolean, degenerate: Boolean): Boolean =
        refused && (hardSafety || (proven && !degenerate))

    /**
     * V5.0.9526 — the coin's own facts at the decision. The replay prices a refused coin from its full mint, its price at the
     * decision and its pool; a row without them cannot be graded on true prices (owner: no reading of totals).
     */
    data class Facts9526(val priceUsd: Double = Double.NaN, val liquidityUsd: Double = Double.NaN, val mcapUsd: Double = Double.NaN,
                         val pool: String = "", val venue: String = "")

    private fun word(s: String) = s.trim().replace(PATTERN_9764, "_").ifBlank { "-" }
    private fun price(v: Double) = if (v.isFinite() && v > 0.0) "%.12f".format(java.util.Locale.US, v).trimEnd('0').trimEnd('.') else "-"
    private fun usd(v: Double) = if (v.isFinite() && v > 0.0) "%.0f".format(java.util.Locale.US, v) else "-"

    /**
     * Pure. The start of every refused-coin row the report prints, key=value, in the decision-census shape: full mint, the
     * decision time, the verdict (REFUSE, or WALKED_ON when the no was advisory), the door that said no, and the coin's own
     * price, liquidity, market cap, pool and venue at that moment.
     */
    /**
     * V5.0.9897 — [shadow]: the row's door did not bind this decision (its proof does not bind), so it is printed SHADOW_ONLY,
     * never REFUSE. 5.0.9891's report printed 44 MANDATE_MOVE_SPENT_9526 rows as REFUSE on proof LIVE_UNGRADED while the
     * admission costed those coins on the full lane number (ELONGATE, 7AUhpG, FpC2Ng, G4y4HS, QUANT, EFQgXo were stopped by
     * other doors; QUANT was bought).
     */
    fun census9526(mint: String, symbol: String, lane: String, decisionMs: Long, bound: Boolean, door: String, f: Facts9526,
                   shadow: Boolean = false): String =
        "mint=$mint sym=${word(symbol)} lane=${word(lane)} decisionMs=$decisionMs verdict=${if (shadow) "SHADOW_ONLY" else if (bound) "REFUSE" else "WALKED_ON"} " +
            "door=${word(door)} priceUsd=${price(f.priceUsd)} liqUsd=${usd(f.liquidityUsd)} mcapUsd=${usd(f.mcapUsd)} " +
            "pool=${word(f.pool)} venue=${word(f.venue)}"

    private const val DOOR_9520 = "SNIPER_FORECAST_REFUSE_9520"

    data class Row9520(
        val mint: String, val symbol: String, val lane: String, val score: Int,
        val reason: String, val pooledPct: Double, val bound: Boolean, val atMs: Long, val facts: Facts9526 = Facts9526(),
    )

    internal const val MAX_ROWS_9520 = 240
    internal const val MAX_PRINT_9520 = 60
    private val rows = java.util.ArrayDeque<Row9520>()
    private val advisory = AtomicLong(0L)
    private val bound = AtomicLong(0L)

    /** One row per forecast no. Bounded; the oldest row leaves first. Never throws into the buy path. */
    fun note9520(mint: String, symbol: String, lane: String, score: Int, reason: String, pooledPct: Double, bound: Boolean, atMs: Long,
                 facts: Facts9526 = Facts9526()) {
        if (mint.isBlank()) return
        if (bound) this.bound.incrementAndGet() else advisory.incrementAndGet()
        synchronized(rows) {
            rows.addLast(Row9520(mint, symbol.take(16), lane, score, reason.take(48), pooledPct, bound, atMs, facts))
            while (rows.size > MAX_ROWS_9520) rows.removeFirst()
        }
    }

    fun rows9520(): List<Row9520> = synchronized(rows) { rows.toList() }

    internal fun reset9520() { synchronized(rows) { rows.clear() }; advisory.set(0L); bound.set(0L) }

    private fun pct(v: Double) = if (v.isFinite()) "%+.1f".format(java.util.Locale.US, v) else "-"

    /** The report line: counts of rows, then the newest coins one by one. Counts only; no average over the rows. */
    fun line9520(): String {
        val all = rows9520()
        val shown = all.takeLast(MAX_PRINT_9520).asReversed()
        val coins = if (shown.isEmpty()) "none yet" else shown.joinToString(" · ") { r ->
            census9526(r.mint, r.symbol, r.lane, r.atMs, r.bound, DOOR_9520, r.facts) +
                " score=${r.score} reason=${word(r.reason)} pooled=${pct(r.pooledPct)}%"
        }
        return "perCoinBind9520[advisory=${advisory.get()} bound=${bound.get()} rows=${all.size}/$MAX_ROWS_9520 " +
            "printed=${shown.size} rule=$RULE_9520 coins{$coins}]"
    }
}
