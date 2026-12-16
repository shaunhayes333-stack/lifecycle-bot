package com.lifecyclebot.engine.truth

import kotlin.math.exp
import kotlin.math.ln

/**
 * V5.0.9513 §FLUID_SIZE_REPLAY. Owner, 14 December Brisbane: "buy size is meant to be fluid not locked" (and 7127: "the live
 * floor trade size is meant to be fluid and balance aware!"). Today the route minimum sets about 96 % of live stakes
 * (r3 binding8136 ROUTE_MIN_PROMOTED=73 of 76) while the growth sizer asks 0. R135 lets a binding sizing change in only with
 * a backtest and the owner's approval, and the reports carry no per-trade sizer rows, so this file is that backtest, run on the
 * phone over the live closes themselves. It sizes nothing.
 *
 *   m       a close's return after proportional costs: (realised SOL + fixed round trip) / stake. Re-netting at another stake S
 *           gives S*m - F, so the fixed fee is a constant inside the log: G(S) = mean ln(1 + (S/E)*m - F/E).
 *   S_min   the smallest stake whose growth, read at mean - 1 SE, is above zero; none when no stake gets there.
 *   S_q     the fluid stake: the smallest S >= S_min with G(S) >= k(2-k) G(S*), k = 0.25 n/(n+30) (quarter-Kelly's margin).
 *   replay  walk forward in time from $25: each close is sized only from its own lane's earlier closes. STRICT trades S_q or
 *           skips; PROBE trades the fixed-cost wall (F / 5 %) when STRICT skips. Both are set beside what the bot actually did.
 */
object FluidSize9513 {
    private const val START_USD_9513 = 25.0
    private const val FIXED_SHARE_WALL_9513 = 0.05
    private const val MAX_EQUITY_FRAC_9513 = 0.30
    private const val GRID_9513 = 60
    private const val MIN_HISTORY_9513 = 8
    private const val MIN_STAKE_PCT_9513 = 1.0

    data class Close9513(val atMs: Long, val lane: String, val stakeSol: Double, val sol: Double, val manual: Boolean)

    /** Pure: the stake a close was taken at, from its realised SOL and %; NaN when the % is too small to divide by. */
    fun stake9513(sol: Double, pct: Double): Double =
        if (!sol.isFinite() || !pct.isFinite() || kotlin.math.abs(pct) < MIN_STAKE_PCT_9513) Double.NaN else kotlin.math.abs(sol / (pct / 100.0))

    /** Pure: the close's return after proportional costs only (its fixed round trip added back). */
    fun beforeFixed9513(c: Close9513, fixedSol: Double): Double =
        if (!c.stakeSol.isFinite() || c.stakeSol <= 0.0 || !c.sol.isFinite()) Double.NaN else (c.sol + fixedSol) / c.stakeSol

    /** Pure: per-close log-growth terms at stake [sizeSol] from balance [equitySol]. */
    internal fun terms9513(ms: DoubleArray, sizeSol: Double, equitySol: Double, fixedSol: Double): List<Double> =
        ms.map { ln(maxOf(1e-6, 1.0 + sizeSol / equitySol * it - fixedSol / equitySol)) }

    /** Pure: the stake grid from the fixed-cost wall to 30 % of the balance, log-spaced; empty when the wall is above it. */
    internal fun grid9513(equitySol: Double, fixedSol: Double): List<Double> {
        val lo = fixedSol / FIXED_SHARE_WALL_9513
        val hi = equitySol * MAX_EQUITY_FRAC_9513
        if (!lo.isFinite() || !hi.isFinite() || lo <= 0.0 || hi < lo) return emptyList()
        return (0..GRID_9513).map { lo * exp(ln(hi / lo) * it / GRID_9513) }
    }

    data class Size9513(val n: Int, val minSol: Double, val stakeSol: Double)

    /** Pure: S_min and the fluid stake for one lane's returns [ms]; stake 0 means skip. */
    fun size9513(ms: DoubleArray, equitySol: Double, fixedSol: Double): Size9513 {
        val n = ms.size
        if (n < MIN_HISTORY_9513 || !(equitySol > 0.0) || !fixedSol.isFinite()) return Size9513(n, Double.NaN, 0.0)
        val grid = grid9513(equitySol, fixedSol)
        if (grid.isEmpty()) return Size9513(n, Double.NaN, 0.0)
        val g = grid.map { GrowthObjective9512.stats9512(terms9513(ms, it, equitySol, fixedSol)) }
        val first = g.indexOfFirst { it.meanLog - it.se > 0.0 }
        if (first < 0) return Size9513(n, Double.NaN, 0.0)
        val best = g.maxOf { it.meanLog }
        val k = 0.25 * n / (n + 30.0)
        val target = k * (2.0 - k) * best
        val pick = (first until grid.size).firstOrNull { g[it].meanLog >= target } ?: first
        return Size9513(n, grid[first], grid[pick])
    }

    data class Replay9513(val n: Int, val strictTaken: Int, val probeTaken: Int,
                          val actualSol: Double, val actualEndUsd: Double,
                          val strictEndUsd: Double, val probeEndUsd: Double)

    /** Pure: walk forward from $25 through [closes] (any order), each sized from its lane's earlier closes only. */
    fun replay9513(closes: List<Close9513>, fixedSol: Double, solUsd: Double): Replay9513? {
        if (!fixedSol.isFinite() || !solUsd.isFinite() || solUsd <= 0.0) return null
        val rows = closes.filter { it.sol.isFinite() }.sortedBy { it.atMs }
        val start = EconomicUnitInvariant7061.usdToSol(START_USD_9513, solUsd)
        if (!start.isFinite()) return null
        val wall = fixedSol / FIXED_SHARE_WALL_9513
        val seen = HashMap<String, ArrayList<Double>>()
        var strict = start; var probe = start; var actualSum = 0.0; var actualEq = start
        var st = 0; var pr = 0
        for (c in rows) {
            actualSum += c.sol
            // What the bot did: the same trades at the same stakes, from $25.
            if (actualEq > 0.0) actualEq = maxOf(0.0, actualEq + c.sol)
            val m = beforeFixed9513(c, fixedSol)
            val hist = seen[c.lane]
            if (m.isFinite()) {
                val s = if (strict > wall) size9513(hist?.toDoubleArray() ?: DoubleArray(0), strict, fixedSol).stakeSol else 0.0
                if (s > 0.0) { strict = maxOf(0.0, strict + s * m - fixedSol); st++ }
                val sp = if (probe > wall) size9513(hist?.toDoubleArray() ?: DoubleArray(0), probe, fixedSol).stakeSol.takeIf { it > 0.0 } ?: wall else 0.0
                if (sp > 0.0) { probe = maxOf(0.0, probe + sp * m - fixedSol); pr++ }
                seen.getOrPut(c.lane) { ArrayList() }.add(m)
            }
        }
        return Replay9513(rows.size, st, pr, actualSum, actualEq * solUsd, strict * solUsd, probe * solUsd)
    }

    /** Pure: each lane's fluid stake now, from all its closes at the current balance. */
    private fun lanesNow9513(closes: List<Close9513>, equitySol: Double, fixedSol: Double): String {
        val byLane = closes.groupBy { it.lane }.mapValues { e -> e.value.map { beforeFixed9513(it, fixedSol) }.filter { it.isFinite() } }
        if (byLane.isEmpty()) return "none"
        return byLane.entries.sortedByDescending { it.value.size }.joinToString(" ") { (lane, ms) ->
            val s = size9513(ms.toDoubleArray(), equitySol, fixedSol)
            val mean = if (ms.isEmpty()) Double.NaN else ms.average() * 100.0
            "$lane{n=${ms.size} m=${if (mean.isFinite()) "%+.1f%%".format(mean) else "-"} " +
                "min=${if (s.minSol.isFinite()) "%.4f".format(s.minSol) else "none"} fluid=${if (s.stakeSol > 0.0) "%.4f".format(s.stakeSol) else "SKIP"}}"
        }
    }

    /** Pure: the report line. */
    fun block9513(closes: List<Close9513>, equitySol: Double, fixedSol: Double, solUsd: Double): String {
        val r = replay9513(closes, fixedSol, solUsd)
        val usd = { v: Double -> if (v.isFinite()) "$%.2f".format(v) else "-" }
        return "fluidSize9513 F=${if (fixedSol.isFinite()) "%.6f".format(fixedSol) else "-"} SOL wall=${if (fixedSol.isFinite()) "%.4f".format(fixedSol / FIXED_SHARE_WALL_9513) else "-"} | " +
            (if (r == null) "replay=- (no fee or SOL price read)" else
                "replay from \$25 over ${r.n} closes: actual net ${"%+.4f".format(r.actualSol)} SOL ends ${usd(r.actualEndUsd)}; STRICT took ${r.strictTaken} ends ${usd(r.strictEndUsd)}; " +
                    "PROBE took ${r.probeTaken} ends ${usd(r.probeEndUsd)}") +
            " | lanes now ${lanesNow9513(closes, equitySol, fixedSol)}"
    }
}
