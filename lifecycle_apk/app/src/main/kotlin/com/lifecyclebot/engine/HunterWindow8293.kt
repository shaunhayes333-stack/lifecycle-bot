package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.MarketSweep7297
import com.lifecyclebot.engine.market.OpportunityRoute8293

/**
 * V5.0.8293 — the opportunity ranking shapes what is evaluated first.
 *
 * 8286: the opportunity intelligence's leaders (JONATHAN BREAKOUT_EXPANSION 90-99, Alpenglow, PHP) were never bought.
 * Once a leader was on the watchlist it waited for the 128-mint rotating priority window and the cycle slice like any
 * cold-tail token. It now rides both the way a hand-off target does: inside the window, and in the cycle slice when its
 * last evaluation is at least [REVISIT_MS_8293] old — at most [OpportunityRoute8293.MAX_WINDOW_TARGETS_8293] leaders.
 * Ordering only: the lane scorers, FDG, sizing and every safety gate still decide.
 */
object HunterWindow8293 {
    private const val REVISIT_MS_8293 = 15_000L

    /** BotService priority window: the hand-off targets plus the watched opportunity leaders among [all]. */
    fun windowTargets8293(all: Collection<String>, nowMs: Long = System.currentTimeMillis()): List<String> =
        (runnerPicks9230(all, nowMs) + HandoffPriority8190.windowTargets8190(all, nowMs) + floorCrossers8856(all, nowMs) + MovingTokenRecheck8847.targets8847(all, nowMs) +
            leaders8293(all, nowMs, 0L)).distinct()

    /** V5.0.8856 — the coins that just crossed the floor (FloorWatch8856) ride the window and head the cycle slice. */
    private fun floorCrossers8856(pool: Collection<String>, nowMs: Long): List<String> =
        try { com.lifecyclebot.engine.truth.FloorWatch8856.targets8856(pool, nowMs) } catch (_: Throwable) { emptyList() }

    /** BotService.selectOrderedMintsForCycle: the due hand-off targets plus the leaders due a re-evaluation. */
    fun dueTargets8293(otherMints: List<String>, nowMs: Long = System.currentTimeMillis()): List<String> {
        val leaders = leaders8293(otherMints, nowMs, REVISIT_MS_8293)
        val movers = MovingTokenRecheck8847.targets8847(otherMints, nowMs)
        if (leaders.isNotEmpty()) try { PipelineHealthCollector.labelAdd("OPPORTUNITY_TOP_CYCLE_SLOT_8293", leaders.size.toLong()) } catch (_: Throwable) {}
        if (movers.isNotEmpty()) try { PipelineHealthCollector.labelAdd("MOVING_TOKEN_CYCLE_SLOT_8847", movers.size.toLong()) } catch (_: Throwable) {}
        val crossers = floorCrossers8856(otherMints, nowMs)
        if (crossers.isNotEmpty()) try { PipelineHealthCollector.labelAdd("FLOOR_CROSS_CYCLE_SLOT_8856", crossers.size.toLong()) } catch (_: Throwable) {}
        val runners9230 = runnerPicks9230(otherMints, nowMs)
        if (runners9230.isNotEmpty()) try { PipelineHealthCollector.labelAdd("RUNNER_HUNTER_CYCLE_SLOT_9230", runners9230.size.toLong()) } catch (_: Throwable) {}
        return (runners9230 + HandoffPriority8190.dueTargets8190(otherMints, nowMs) + crossers + movers + leaders).distinct()
    }

    /** V5.0.9230 — a runner-hunter pick inside its window heads the window and the cycle slice (its edge decays in seconds). */
    private fun runnerPicks9230(pool: Collection<String>, nowMs: Long): List<String> =
        try { com.lifecyclebot.engine.truth.RunnerHunter9230.targets9230(pool, nowMs) } catch (_: Throwable) { emptyList() }

    /**
     * V5.0.8631 §NO_FORCED_LEADERS — DIAG_AND_BUILD_8629 Step 1.4 (audit_discovery_now D4): the opportunity "leaders" are
     * top-of-move coins from trending lists, forced into every cycle slice every 15 s with no forward record of their own;
     * runner-lane hunted rows lose in every 1 h-move band (8622 export: PF 0.23-0.54) and the forced slots starve fresh
     * launches. Off until the leader cohort earns it; what it would have forced is still counted.
     */
    @Volatile var forceLeaders8631: Boolean = false

    private fun leaders8293(pool: Collection<String>, nowMs: Long, revisitMs: Long): List<String> {
        val picked = leadersPicked8293(pool, nowMs, revisitMs)
        if (forceLeaders8631 || picked.isEmpty()) return picked
        try { PipelineHealthCollector.labelAdd("OPPORTUNITY_LEADER_NOT_FORCED_8631", picked.size.toLong()) } catch (_: Throwable) {}
        return emptyList()
    }

    private fun leadersPicked8293(pool: Collection<String>, nowMs: Long, revisitMs: Long): List<String> = try {
        val top = MarketSweep7297.topOpportunities8293()
        if (top.isEmpty() || pool.isEmpty()) emptyList()
        else OpportunityRoute8293.select8293(top, pool.toHashSet(), { m ->
            try { GlobalTradeRegistry.getEntry(m)?.lastProcessedAt ?: 0L } catch (_: Throwable) { 0L }
        }, nowMs, revisitMs)
    } catch (_: Throwable) { emptyList() }
}
