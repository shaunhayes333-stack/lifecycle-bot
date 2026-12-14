package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9526 §THE_MANDATE_MINUS_THE_RUN_IS_A_LEARNED_VERDICT — owner, 14 Dec 22:29: "youve made it read, scan, judge and score
 * and trade on aggregate data"; 23:12: "any locked rules that no longer make sense modify"; 13 Dec 00:33 (9461): "everything is
 * meant to be built from a first trade mindset and then self improve from there. we seem to be locking in behaviour instead of
 * it staying fluid."
 *
 * The fault this ends (22:01 report, build 9511, the runner rows coin by coin). The entry test compares the coin's expected
 * move with its round-trip cost. When the move is priced on the lane's fixed mandate (basis MANDATE: one number per lane,
 * the same for every coin in it), StrategyMove8153.remaining8529 subtracts the coin's own run from its low and keeps what is
 * "left": a coin that has run as far as the lane's number and sits at its high is given 0 %, and 0 % never clears a cost. A
 * forming runner is exactly that coin. 27 of the 141 named 4x runners were scored at exactly 0.0 % this way. On 10 of them
 * the row shows no safety, structure or creator refusal beside it: JEMO +909 %, EED2GB +795 %, 29U4x7 +734 %, HhRJEB +626 %,
 * 9Rnuds +613 %, the coin printed as a diamond +428 %, GyUL6h +428 %, AUGMENTE +322 %, 2q7Wap +322 %, 645w4D +312 %. The other
 * 17 (XRPUP +2124 %, WANGCAI +478 %, NASA +471 % ...) also carry one of those refusals, which this build leaves in force.
 * The subtraction assumes every coin in a lane moves the lane's number in total and no further. That is a verdict about
 * buying a coin that already ran, the same family as MEME_BUYS_THE_HIGH_8582 and CHASING_SPIKE_8065, which 9461 made learned
 * doors; this one stayed bound on every coin because it sits inside the cost arithmetic (EXECUTION_ECONOMICS_8136).
 *
 * The rule now. When the cut is what refuses the entry (the lane mandate clears the coin's cost and the cut number does not),
 * the coin is filed under [DOOR_9526] and graded on its own path (PerCoinTruth9256.binds9256, the record every learned door
 * uses). The cut applies once that record proves the coins it refuses lose; until then the coin is priced on the mandate and
 * walks on to the checks that read the coin itself (safety, structure, the chase rule, the buy-the-high door, the final
 * decision gate, sizing). A lane with no grading design keeps the cut, because nothing could ever lift or confirm it there.
 *
 * What stays: a move priced on the coin's own hour (basis RANGE / H1 / RANGE_SPARSE) keeps its spent-move read unchanged: that
 * is the coin's own chart. The cost itself is never changed. No test process and no paper decision changes (binds9256 binds
 * without the app). Nothing is admitted by this object.
 *
 * Each coin the cut refused is kept on its own row in the decision-census shape (PerCoinBind9520.census9526: full mint, the
 * decision time, verdict, door, the coin's price, liquidity, market cap, pool and venue), then its run from its low, room to
 * its high, the lane mandate, what the cut left and its cost. Counts of rows only; no average is taken over the rows.
 */
object SpentMove9526 {
    const val DOOR_9526 = "MANDATE_MOVE_SPENT_9526"
    const val ADVISORY_BASIS_9526 = "MANDATE_RUN_ADVISORY_9526"
    private const val RULE_9526 = "the lane mandate minus the coin's own run refuses an entry only once the coins it refuses " +
        "are graded losers on their own paths; until then the coin is priced on the mandate and walks on to the coin's own checks"

    /**
     * Pure. Is the lane-mandate cut the thing refusing this entry? The read is priced on the lane's fixed mandate, the cut
     * lowered the number ([leftPct] under [uncutPct]), the number before the cut clears the coin's cost and the cut one does not.
     */
    fun cutDecides9526(basis: String, uncutPct: Double, leftPct: Double, uncutClears: Boolean, leftClears: Boolean): Boolean =
        basis == "MANDATE" && uncutPct.isFinite() && leftPct.isFinite() && leftPct < uncutPct && uncutClears && !leftClears

    /**
     * Pure. Does the cut number stand for this coin? Yes when the cut is not what decides, when the lane has no grading
     * design (its record could never be read), or when the coin's own graded record binds the door.
     */
    fun cutStands9526(decides: Boolean, laneGraded: Boolean, recordBinds: Boolean): Boolean =
        !decides || !laneGraded || recordBinds

    data class Row9526(
        val mint: String, val symbol: String, val lane: String, val runFromLowPct: Double, val roomToHighPct: Double,
        val mandatePct: Double, val leftPct: Double, val costPct: Double, val bound: Boolean, val atMs: Long,
        val facts: PerCoinBind9520.Facts9526 = PerCoinBind9520.Facts9526(),
    )

    internal const val MAX_ROWS_9526 = 240
    internal const val MAX_PRINT_9526 = 60
    private val rows = LinkedHashMap<String, Row9526>()
    private val advisory = AtomicLong(0L)
    private val bound = AtomicLong(0L)

    /** One row per coin and lane; a repeat read of the same coin replaces its row. Bounded; the oldest coin leaves first. */
    fun note9526(mint: String, symbol: String, lane: String, runFromLowPct: Double, roomToHighPct: Double, mandatePct: Double,
                 leftPct: Double, costPct: Double, bound: Boolean, atMs: Long,
                 facts: PerCoinBind9520.Facts9526 = PerCoinBind9520.Facts9526()) {
        if (mint.isBlank()) return
        val key = "$lane|$mint"
        synchronized(rows) {
            val was = rows.remove(key)
            if (was == null) { if (bound) this.bound.incrementAndGet() else advisory.incrementAndGet() }
            else if (was.bound != bound) {
                if (bound) { this.bound.incrementAndGet(); advisory.decrementAndGet() }
                else { advisory.incrementAndGet(); this.bound.decrementAndGet() }
            }
            rows[key] = Row9526(mint, symbol.take(16), lane, runFromLowPct, roomToHighPct, mandatePct, leftPct, costPct, bound, atMs, facts)
            while (rows.size > MAX_ROWS_9526) {
                val oldest = rows.entries.iterator().next()
                rows.remove(oldest.key)
                if (oldest.value.bound) this.bound.decrementAndGet() else advisory.decrementAndGet()
            }
        }
    }

    fun rows9526(): List<Row9526> = synchronized(rows) { rows.values.toList() }

    internal fun reset9526() { synchronized(rows) { rows.clear() }; advisory.set(0L); bound.set(0L) }

    private fun pct(v: Double) = if (v.isFinite()) "%+.1f".format(java.util.Locale.US, v) else "-"

    /** The report line: counts of coins held, then the newest coins one by one. Counts only; no average over the rows. */
    fun line9526(): String {
        val all = rows9526()
        val shown = all.takeLast(MAX_PRINT_9526).asReversed()
        val coins = if (shown.isEmpty()) "none yet" else shown.joinToString(" · ") { r ->
            PerCoinBind9520.census9526(r.mint, r.symbol, r.lane, r.atMs, r.bound, DOOR_9526, r.facts) +
                " run=${pct(r.runFromLowPct)}% room=${pct(r.roomToHighPct)}% mandate=${pct(r.mandatePct)}% " +
                "left=${pct(r.leftPct)}% cost=${pct(r.costPct)}%"
        }
        return "spentMove9526[advisoryCoins=${advisory.get()} boundCoins=${bound.get()} rows=${all.size}/$MAX_ROWS_9526 " +
            "printed=${shown.size} door=$DOOR_9526 rule=$RULE_9526 coins{$coins}]"
    }
}
