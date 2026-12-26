package com.lifecyclebot.engine.truth

/**
 * V5.0.9441 §EVERY_LIVE_SELL_CARRIES_ITS_TRIGGER_AND_ITS_FILL — owner, 12 Dec 00:57 ("build all 4 now"): the backtest's stop
 * pockets pass only when a stop fills at its level and fail when it fills at the hold's low, so the live gap between the
 * moment an exit became actionable and the price the sale actually got is the number every stop backtest needs, per coin.
 * The journal's "Fill vs Decision (%)" compares the fill with the CALL mark, which is read when the sell call starts (PUMPCHAN:
 * call mark 0.0 %, 275 s after its trigger, filled -13.7 %). Each live sale now carries the hold's gain at the trigger
 * (ExecTrace9087's decidedMs on the hold path of PositionExcursion8082, the last change point at or before it), its fill gain
 * (exit / entry price), the gap in points and trigger->fill seconds: as journal columns, and the last [KEEP] sales as one
 * report line split by loss-side (stops) and profit-side exits and by trigger->fill time. Measurement only.
 */
object StopFill9441 {
    private const val KEEP = 200
    val COLUMNS_9441 = listOf("Trigger Gain (%)", "Fill vs Trigger (pts)", "Trigger->Fill (s)")

    internal class Sale(val mint: String, val positionId: String, val ts: Long, val sig: String, val entryPx: Double, val fillPx: Double,
                        val receiptNetPct9465: Double = Double.NaN, val receiptUnitSol9465: Double = Double.NaN)
    private val sales = ArrayDeque<Sale>()

    /** Pure: the gain of the last change point at or before [atMs]; NaN when the path starts after it or is empty. */
    internal fun gainAt9441(points: List<Pair<Long, Float>>, atMs: Long): Double {
        if (atMs <= 0L) return Double.NaN
        var g = Double.NaN
        for ((t, p) in points) { if (t <= atMs) g = p.toDouble() else break }
        return g
    }

    /** Pure: (trigger gain, fill gain, gap pts, trigger->fill ms); NaN / -1 where unknown. */
    internal fun row9441(points: List<Pair<Long, Float>>, decidedMs: Long, confirmMs: Long, entryPx: Double, fillPx: Double): DoubleArray {
        val trig = gainAt9441(points, decidedMs)
        val fill = if (entryPx > 0.0 && fillPx > 0.0) (fillPx / entryPx - 1.0) * 100.0 else Double.NaN
        val gap = if (trig.isFinite() && fill.isFinite()) fill - trig else Double.NaN
        val ms = if (decidedMs > 0L && confirmMs >= decidedMs) (confirmMs - decidedMs).toDouble() else -1.0
        return doubleArrayOf(trig, fill, gap, ms)
    }

    /** V5.0.9465 — same denominator on both sides. Raw prices remain available; an unknown/mixed basis has no gap. */
    internal fun row9465(points: List<Pair<Long, Float>>, decidedMs: Long, confirmMs: Long, basis: String,
                         receiptNetPct: Double, entryPx: Double, fillPx: Double,
                         heldDenominator: Double = Double.NaN, receiptDenominator: Double = Double.NaN): DoubleArray {
        // A retained change point is a proxy, not the actual trigger. Never
        // borrow an arbitrarily old gain across a crash or a quote gap.
        val previous = points.lastOrNull { it.first > 0L && it.first <= decidedMs }
        val trig = if (previous != null && decidedMs - previous.first in 0L..5_000L)
            previous.second.toDouble() else Double.NaN
        val fill = ExitReturnBasis9465.comparableVerified(basis, heldDenominator, receiptDenominator, receiptNetPct, entryPx, fillPx)
        val gap = if (trig.isFinite() && fill.isFinite()) fill - trig else Double.NaN
        val ms = if (decidedMs > 0L && confirmMs >= decidedMs) (confirmMs - decidedMs).toDouble() else -1.0
        return doubleArrayOf(trig, fill, gap, ms)
    }

    /** The journal's columns for one live sale row. */
    fun columns9441(leg: ExecTrace9087.Leg9087?, positionId: String, entryPx: Double, fillPx: Double,
                    receiptNetPct9465: Double = Double.NaN, receiptUnitSol9465: Double = Double.NaN): List<String> {
        if (leg == null || leg.side != "SELL") return List(COLUMNS_9441.size) { "" }
        // superseded by V5.0.9465 — row9441's price-only fill cannot be subtracted from a held SOL-economic return.
        val hold = PositionExcursion8082.hold9397(positionId)
        val basis = hold?.returnBasis9465 ?: ExitReturnBasis9465.UNKNOWN
        val r = row9465(PositionExcursion8082.points9441(positionId), leg.reportedDecisionMs9745, leg.confirmMs,
            basis, receiptNetPct9465, entryPx, fillPx, hold?.denominator9465 ?: Double.NaN,
            if (basis == ExitReturnBasis9465.NET_SOL_ON_COST) receiptUnitSol9465 else entryPx)
        fun f(v: Double) = if (v.isFinite()) "%.2f".format(java.util.Locale.US, v) else ""
        return listOf(f(r[0]), f(r[2]), if (r[3] >= 0.0) "%.1f".format(java.util.Locale.US, r[3] / 1000.0) else "")
    }

    /** Executor's trade write: one live sale (whole or partial) of [positionId]. */
    fun noteSell(mint: String, positionId: String, ts: Long, signature: String, entryPx: Double, fillPx: Double) {
        if (mint.isBlank() || positionId.isBlank() || !(entryPx > 0.0) || !(fillPx > 0.0)) return
        synchronized(sales) { sales.addLast(Sale(mint, positionId, ts, signature, entryPx, fillPx)); while (sales.size > KEEP) sales.removeFirst() }
    }

    /** Executor's actual signed receipt. No requested share, current mark, or whole-position cost is substituted. */
    fun noteSell(trade: com.lifecyclebot.data.Trade) {
        if (!trade.mode.equals("live", true) || !trade.side.contains("SELL", true) || trade.mint.isBlank() || trade.positionId.isBlank()) return
        val pct = ExitReturnBasis9465.receiptNetPct(trade.soldCostBasisSol, trade.netPnlSol, trade.proofState, trade.sig)
        val unit = ExitReturnBasis9465.receiptUnitCost(trade.soldCostBasisSol, trade.canonicalConsumedRaw, trade.tokenDecimals, trade.soldQtyToken)
        synchronized(sales) {
            sales.addLast(Sale(trade.mint, trade.positionId, trade.ts, trade.sig, trade.entryPriceSnapshot, trade.price, pct, unit))
            while (sales.size > KEEP) sales.removeFirst()
        }
    }

    /** Pure: "n= gapP50= gapP10=" over [gaps] (pts; p10 = the worse tail). */
    internal fun summary9441(gaps: List<Double>): String {
        if (gaps.isEmpty()) return "n=0"
        val s = gaps.sorted()
        fun q(p: Double) = "%+.1f".format(java.util.Locale.US, s[kotlin.math.floor((s.size - 1) * p).toInt()])
        return "n=${s.size} gapP50=${q(0.5)} gapP10=${q(0.1)} worst=${"%+.1f".format(java.util.Locale.US, s.first())}"
    }

    fun statusLine(): String {
        val snap = synchronized(sales) { sales.toList() }
        val rows = snap.mapNotNull { sale ->
            // superseded by V5.0.9465 — a nearby partial or re-entry cannot lend its trigger/signature to this receipt.
            val leg = try { ExecTrace9087.journalLeg9278(sale.mint, "SELL", sale.sig) }
                catch (_: Throwable) { null } ?: return@mapNotNull null
            val hold = PositionExcursion8082.hold9397(sale.positionId)
            val basis = hold?.returnBasis9465 ?: ExitReturnBasis9465.UNKNOWN
            row9465(PositionExcursion8082.points9441(sale.positionId), leg.reportedDecisionMs9745, leg.confirmMs,
                basis, sale.receiptNetPct9465, sale.entryPx, sale.fillPx, hold?.denominator9465 ?: Double.NaN,
                if (basis == ExitReturnBasis9465.NET_SOL_ON_COST) sale.receiptUnitSol9465 else sale.entryPx).takeIf { it[2].isFinite() }
        }
        val loss = rows.filter { it[0] < 0.0 }; val win = rows.filter { it[0] >= 0.0 }
        fun by(lo: Double, hi: Double) = summary9441(loss.filter { it[3] >= lo && it[3] < hi }.map { it[2] })
        return "stopFill9441[sales=${snap.size} measured=${rows.size} lossSide{${summary9441(loss.map { it[2] })}} profitSide{${summary9441(win.map { it[2] })}} " +
            "lossSideByTriggerToFill{<=5s{${by(0.0, 5_001.0)}} 5-20s{${by(5_001.0, 20_001.0)}} >20s{${by(20_001.0, Double.MAX_VALUE)}}} " +
            "rule=gap compares the signed fill with a retained hold point up to 5s before the decision. Missing or incomparable observations omitted. This is a proxy.]"
    }

    internal fun resetForTest() { synchronized(sales) { sales.clear() } }
}
