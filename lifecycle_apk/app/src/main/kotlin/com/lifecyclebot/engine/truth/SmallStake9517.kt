package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9517 §SMALL_STAKE (R142). Owner, 14 December Brisbane, choosing between "Small stake: when the learnt stake says skip,
 * buy at the 0.0151 SOL minimum" and "Keep 0.05 SOL": "Small stake". Earlier the same evening: "buy size is meant to be fluid
 * not locked".
 *
 *   wall      the smallest order whose fixed round trip (fees and tips, both legs) is 5 % of it (CostLanding8169's ceiling):
 *             fixed / 5 %. At the measured 0.000756 SOL that is 0.0151 SOL. It replaces the $3 / 0.05 SOL route minimum.
 *   learnt    FluidSize9513's stake for the coin's lane, from that lane's last 7 days of live closes at the current balance.
 *             0 (skip) when no stake grows the balance at mean - 1 SE, or the lane has fewer than 8 closes.
 *   stake     learnt when it is above 0, otherwise the wall. The risk sizer's own safe size (loss at the stop, lane cap,
 *             depth, tradeable cash) is never exceeded, and the sealed minimum (wall plus the 3 % seal headroom) is never cut.
 *
 * The 7-day replay that backs the choice is FluidSize9513.replay9513 (its PROBE book is this rule). The lanes are re-read
 * at most once a minute from the canonical close census (in memory), so a buy never waits on it.
 */
object SmallStake9517 {
    private const val REFRESH_MS_9517 = 60_000L
    private const val DAY_MS_9517 = 86_400_000L

    @Volatile private var lanes9517: Map<String, DoubleArray> = emptyMap()
    @Volatile private var readAtMs9517 = 0L
    private val atWall9517 = AtomicLong(0)
    private val atLearnt9517 = AtomicLong(0)
    private val keptRisk9517 = AtomicLong(0)
    @Volatile private var lastStake9517 = Double.NaN

    /** Pure: the fixed-cost wall for round trip [fixedSol]; NaN unknown. */
    fun wallSol9517(fixedSol: Double): Double =
        if (!fixedSol.isFinite() || fixedSol <= 0.0) Double.NaN
        else fixedSol * 100.0 / com.lifecyclebot.engine.CostLanding8169.MAX_FIXED_SHARE_PCT_8169

    /** The round trip's fixed legs now: the cost meter's, else the planned constants. */
    private fun fixedNow9517(): Double {
        val measured = try { com.lifecyclebot.engine.CostMeter8151.roundTripFixedSol8151() } catch (_: Throwable) { Double.NaN }
        return if (measured.isFinite() && measured > 0.0) measured
        else try { CapitalThroughput7951.fixedRoundTripSol7951() } catch (_: Throwable) { Double.NaN }
    }

    /** The wall now (SmartSizerV3's route minimum, R142). */
    fun wallNow9517(): Double = wallSol9517(fixedNow9517())

    /** Pure: the stake for one lane: its learnt stake when above 0, otherwise the wall. */
    fun stakeFor9517(ms: DoubleArray?, equitySol: Double, fixedSol: Double): Double {
        val wall = wallSol9517(fixedSol)
        val learnt = if (ms == null || !equitySol.isFinite() || equitySol <= 0.0) 0.0
            else FluidSize9513.size9513(ms, equitySol, fixedSol).stakeSol
        return if (learnt.isFinite() && learnt > 0.0) learnt else wall
    }

    /**
     * Pure: the size to seal. [riskSol] is the risk sizer's safe size, [floorSol] the sealed minimum. The stake is lifted to
     * the floor and never above [riskSol]; an unknown stake leaves [riskSol] as it is.
     */
    fun capped9517(riskSol: Double, stakeSol: Double, floorSol: Double): Double =
        if (!riskSol.isFinite() || riskSol <= 0.0 || !stakeSol.isFinite() || stakeSol <= 0.0) riskSol
        else minOf(riskSol, maxOf(stakeSol, if (floorSol.isFinite()) floorSol else 0.0))

    /** Pure: each lane's returns after proportional cost, from 7 days of live closes. */
    internal fun lanes9517(closes: List<FluidSize9513.Close9513>, fixedSol: Double): Map<String, DoubleArray> =
        closes.groupBy { it.lane }.mapValues { e ->
            e.value.sortedBy { it.atMs }.map { FluidSize9513.beforeFixed9513(it, fixedSol) }.filter { it.isFinite() }.toDoubleArray()
        }

    private fun refreshed9517(nowMs: Long, fixedSol: Double): Map<String, DoubleArray> {
        if (nowMs - readAtMs9517 in 0L until REFRESH_MS_9517) return lanes9517
        readAtMs9517 = nowMs
        val census = try {
            CanonicalFinalizedTradeBus6464.reportTerminalCensus9330("live", nowMs - 7L * DAY_MS_9517)
        } catch (_: Throwable) { null } ?: return lanes9517
        val closes = census.map {
            FluidSize9513.Close9513(it.atMs, LiveRiskPolicy7807.canonicalLane(it.lane),
                FluidSize9513.stake9513(it.realizedPnlSol, it.realizedReturnPct), it.realizedPnlSol, ExitEvidence9483.manual(it.exitReason))
        }
        return lanes9517(closes, fixedSol).also { lanes9517 = it }
    }

    /** FinalDecisionGate's live seal: the small stake for [lane] applied to the risk sizer's [riskSol]. */
    fun seal9517(lane: String, riskSol: Double, floorSol: Double, cashSol: Double): Double {
        val fixed = fixedNow9517()
        val equity = try { LiveRiskPolicy7807.liveEquitySol(cashSol) } catch (_: Throwable) { cashSol }
        val ms = refreshed9517(System.currentTimeMillis(), fixed)[LiveRiskPolicy7807.canonicalLane(lane)]
        val stake = stakeFor9517(ms, equity, fixed)
        val out = capped9517(riskSol, stake, floorSol)
        val wall = wallSol9517(fixed)
        if (out < riskSol - 1e-12) { if (stake == wall) atWall9517.incrementAndGet() else atLearnt9517.incrementAndGet() }
        else keptRisk9517.incrementAndGet()
        lastStake9517 = out
        return out
    }

    fun line9517(): String {
        val wall = wallNow9517()
        return "smallStake9517{recordOnly9725 wall=${if (wall.isFinite()) "%.4f".format(java.util.Locale.US, wall) else "-"} " +
            "atWall=${atWall9517.get()} atLearnt=${atLearnt9517.get()} keptRiskSize=${keptRisk9517.get()} " +
            "last=${if (lastStake9517.isFinite()) "%.4f".format(java.util.Locale.US, lastStake9517) else "-"} " +
            "lanes=${lanes9517.entries.joinToString(",") { "${it.key}:${it.value.size}" }.ifBlank { "-" }}}"
    }
}
