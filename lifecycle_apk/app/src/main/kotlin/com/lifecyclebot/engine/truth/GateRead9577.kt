package com.lifecyclebot.engine.truth

/**
 * V5.0.9577 §EVERY_RUNNER_ROW_KEEPS_THE_NUMBER_ITS_GATE_READ (R161) — owner, 14 Dec 2026: "you have to make it read the
 * data correctly too. youve made it read, scan, judge and score and trade on aggregate data"; 15 Dec, on the 16:29 report
 * (5.0.9546): "this is fucking bullshit". That report could not answer, coin by coin, what a refusing gate had read:
 *   - a lane's reason was cut at 28 characters, so `LANE_LIQ_BELOW_FLOOR_8140_SHITCOIN: $7 < $500` printed as
 *     `LANE_LIQ_BELOW_FLOOR_8140_SH` on all 18 liquidity-floor runner rows (GAZ +4,086 %, pruple +3,599 %) — the label
 *     survived, the reading and the floor did not;
 *   - the row's lane list was cut at 260 characters from the highest score down, so the refusing lanes (score 0, last)
 *     were the ones cut (GAZ: `MANIPULATED:N:0:MCAP_TOO_LO`);
 *   - 33 runner rows named TOP_HOLDER_CONCENTRATION and none kept a percentage (Elves +7,458 % at 5 s old, inu +7,011 %
 *     at 2 s, ERUC +4,316 % at 1 s): the admission's finding is a label, and the per-coin holder record
 *     (HolderRefusal9442) is in memory only and was empty 371 s after a restart;
 *   - 127 of 170 runner rows held no priced, routed window at the first decision and the row did not say whether the
 *     price, liquidity and market cap the lanes read were the coin's own or absent (Gzt8az +58,133 %: no reading of any
 *     kind; AYRI +4,432 %: a $287 market cap on a coin 113 s old).
 * This object is the one place the runner trace turns a gate's read into text: the reading is never cut, an absent input
 * prints `unread` (never 0), and a holder refusal carries the shares it read, their source and their age. Pure functions,
 * measurement only: no gate reads them and nothing is admitted or refused here.
 */
object GateRead9577 {
    /** A lane reason's label is cut to fit this many characters in all; its reading is kept whole (up to [READING_MAX_9577]). */
    internal const val REASON_MAX_9577 = 46
    internal const val READING_MAX_9577 = 26
    /** A reason that carries no reading keeps the row's earlier label length. */
    internal const val LABEL_ONLY_MAX_9577 = 28
    /** The row prints its whole lane list: eight lanes of `LANE:Y:100:` plus a reason of [REASON_MAX_9577]. */
    internal const val NATIVES_PRINT_MAX_9577 = 560
    internal const val SAFETY_MAX_9577 = 220
    internal const val SAFETY_PRINT_MAX_9577 = 200

    private val READING_9577 = Regex(""":\s+(\S.*)$""")

    /**
     * Pure: one lane's reason as the row keeps it. A reason of the form `LABEL: reading` (a lane floor's
     * `LANE_LIQ_BELOW_FLOOR_8140_SHITCOIN: $7 < $500`, `MCAP_TOO_LOW: $287 < $500`) keeps the reading whole (`$7<$500`; any
     * other space becomes `_`) and gives up label characters instead; a reason with no reading keeps its first [LABEL_ONLY_MAX_9577].
     * `;` separates lanes in the stored list, so it never survives inside a reason.
     */
    fun reason9577(reason: String): String {
        val r = reason.trim().replace(';', ',')
        val m = READING_9577.find(r)
        val reading = m?.groupValues?.get(1)?.takeIf { t -> t.any { it.isDigit() } }
            ?.replace(" < ", "<")?.replace(' ', '_')?.take(READING_MAX_9577)
            ?: return r.take(LABEL_ONLY_MAX_9577)
        val label = r.substring(0, m.range.first)
        return label.take((REASON_MAX_9577 - reading.length - 1).coerceAtLeast(8)) + ":" + reading
    }

    /** Pure: the stored lane list — every lane in scope, highest score first, each `LANE:Y|N:score:reason`. */
    fun natives9577(reads: Collection<AdmissionHandoff8144.LaneRead8144>): String =
        reads.sortedByDescending { it.score }.take(8)
            .joinToString(";") { "${it.lane}:${if (it.eligible) "Y" else "N"}:${it.score}:${reason9577(it.reason)}" }

    private fun usd9577(v: Double): String = if (v.isFinite() && v > 0.0) "$" + "%.0f".format(java.util.Locale.US, v) else "unread"
    private fun pct9577(v: Double): String = if (v.isFinite() && v >= 0.0) "%.1f%%".format(java.util.Locale.US, v) else "unread"
    private fun age9577(ms: Long): String = if (ms >= 0L) "${ms / 1000L}s" else "?"

    /**
     * Pure: the coin's own inputs at its first lane read. A price of 0 / NaN, a liquidity of 0 and a market cap of 0 are the
     * token state's "never written" values, so each prints `unread`; a written price carries the age of its last write, and
     * the route is the live pump.fun curve key, a real pool address, or `none`.
     */
    fun inputs9577(priceUsd: Double, priceWriteMs: Long, liquidityUsd: Double, mcapUsd: Double, curve: Boolean, pool: Boolean,
                   atMs: Long): String {
        val px = if (priceUsd.isFinite() && priceUsd > 0.0)
            "%.3g".format(java.util.Locale.US, priceUsd) + "@" + (if (priceWriteMs in 1L..atMs) age9577(atMs - priceWriteMs) else "?")
        else "unread"
        return "px=$px liq=${usd9577(liquidityUsd)} mcap=${usd9577(mcapUsd)} route=${when { curve -> "CURVE"; pool -> "POOL"; else -> "none" }}"
    }

    /** Pure: does a hard safety finding name the holder check? */
    fun holderFinding9577(finding: String): Boolean = finding.uppercase().contains("HOLDER")

    /**
     * Pure: a safety finding as the row keeps it. A holder finding carries the shares the check had at that moment: the
     * top-ten share with its source and the age of the read ([top10Pct] below 0 / NaN = no read), and the largest single
     * wallet from the launch's own trades ([oneWalletPct] NaN = the launch was not followed). Any other finding is kept
     * as the check named it.
     */
    fun safety9577(finding: String, top10Pct: Double, top10Source: String, top10AgeMs: Long, oneWalletPct: Double): String {
        val f = finding.trim()
        if (f.isBlank() || !holderFinding9577(f)) return f.take(SAFETY_MAX_9577)
        val top = if (top10Pct.isFinite() && top10Pct >= 0.0)
            "${pct9577(top10Pct)}/${top10Source.ifBlank { "source?" }.take(16)}@${age9577(top10AgeMs)}" else "unread"
        // V5.0.9730 — ten wallets cannot hold a share while the largest holds none: a launch joined late has seen only dust
        // buys, so its "0.0%" is no reading (25 Dec: four refused runners printed top10 54-67 % beside oneWallet 0.0 %).
        val joinedLate9730 = oneWalletPct.isFinite() && oneWalletPct < 0.05 && top10Pct.isFinite() && top10Pct >= 1.0
        return ("${f.take(120)} top10=$top oneWallet=${pct9577(if (joinedLate9730) Double.NaN else oneWalletPct)}").take(SAFETY_MAX_9577)
    }
}
