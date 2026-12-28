package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9133 §A_RESEARCH_ENGINE_EARNS_ITS_RUN — owner, 1 Dec 02:51: "we have to start making the paper trader shadow traders
 * etc actually worth them being there at all. if they aren't helping with tuning trade timing, pockets, entries zones, holds,
 * anything of actual value to the live trader. otherwise its just a nice idea and burns data and battery"; 02:53, asked how
 * engines that serve nothing should run: "Earn a budget".
 *
 * The 1 Dec 02:30 report (5.0.9128, 74 min up): background jobs allocated up to ~158 GB (launch replay 47 GB in 3 runs, one
 * 21 GB / 540 s; strategy lab 7.5 GB; catch head 4.1 GB), heap peak 100 % with 54 hard trims, the lab process killed for
 * low memory 4 times, the last crash an OutOfMemoryError in the launch replay, the decision loop 7.4 s a cycle (budget 5 s).
 * Against that: base replay 1,440 rules proven none, signal replay 24 signals proven none, smart money armed 0 / served 0,
 * colour-shape proven none / served 0, strategy lab live cells 0, launch age SHADOW (test -10.1 %), catch head unfit, the
 * Hyperliquid desk paper -$107 over 406 trips, xStocks paper -$35 and BRAIN_NOT_ARMED, the multi-chain lane NO_GAS on 7
 * chains.
 *
 * Rule: an engine whose own record is ARMED / PROVEN (its live output can reach a live decision) runs on its normal
 * schedule. An engine that is not runs only while the phone is charging AND the decision loop is not behind (recent cycle
 * within [CYCLE_BUDGET_MS_9133] and memory pressure not HARD / CRITICAL). The moment its record proves, the next check runs
 * it on its normal schedule again. Nothing is deleted; an engine's state, files and status lines are untouched; a desk's
 * live-position risk handling always runs.
 */
object EngineBudget9133 {
    internal const val CYCLE_BUDGET_MS_9133 = 5_000L

    private class Row(val armed: () -> Boolean) {
        val ranArmed = AtomicLong(); val ranCharging = AtomicLong(); val skipped = AtomicLong()
        @Volatile var lastArmed: Boolean = false
    }
    private val rows = ConcurrentHashMap<String, Row>()

    /** The engines bound by this rule and the record that arms each (its output reaches a live decision when true). */
    private val PROBES_9133: Map<String, () -> Boolean> = mapOf(
        "strategyLab" to { com.lifecyclebot.engine.lab.StrategyLab8755.armed9133() },
        "catchHead9069" to { com.lifecyclebot.engine.truth.CatchHead9069.armed9133() },
        "launchAge9073" to { com.lifecyclebot.engine.truth.LaunchAge9073.armed9133() },
        "colourShape8807" to { com.lifecyclebot.engine.chart.ColourShape8807.hasProven8816(System.currentTimeMillis()) },
        "baseFamily8754" to { com.lifecyclebot.engine.truth.BaseFamily8754.proven8754() != null },
        "smartMoney8756" to { com.lifecyclebot.engine.truth.SmartMoney8756.armed9133() },
        "signalReplay8828" to { com.lifecyclebot.engine.truth.SignalReplay8828.proven8828() != null },
        "hlDesk" to { com.lifecyclebot.hyperliquid.HlDesk.armed9133() },
        "xsDesk" to { com.lifecyclebot.xstocks.XsDesk.armed9133() },
        "multiChainLane" to { com.lifecyclebot.perps.crypto.MultiChainMemeLane7962.armed9133() },
    )
    internal fun boundNames9133(): Set<String> = PROBES_9133.keys

    /**
     * V5.0.9171 §A_LEARNER_THAT_ARMS_BY_RUNNING_ALWAYS_RUNS — owner, 2 Dec 04:03: "the bot is supposed to be doing this
     * itself in real time. from trade 1"; 04:16: "if youve been reading the data wrong ... coding the bot wrong too. fix
     * it". 2 Dec 02:50 (5.0.9162): launchAge9073 — the head that decides on a launch at 20/30/60/90/120 s of its life, with
     * its own fast lane — was "not-run", scored 0; catchHead9069 skipped 17,761 times: this rule held them for not being
     * armed, while the only way either can arm is to run and grade its own launches. Those two learn the live entry models
     * from the tape, so they run on their schedule whatever their record, held back only when memory pressure is HARD or
     * CRITICAL. The desks, the lab and the replay evaluators stay under the rule.
     */
    /**
     * V5.0.9842 (R301) — the two desks join them: the xStocks desk (and the Hyperliquid desk, whose HIP-3 book holds the other
     * stocks) arms only by running its own daily evaluation, so under this rule it never ran and never armed (5.0.9833:
     * xsDesk ran=0 skipped=6, gecko and quotes never asked, history 0 d). Each runs on its schedule, held back only when memory
     * pressure is HARD or CRITICAL; live entries still need the owner's switch and the coin's own arming.
     */
    /**
     * V5.0.9855 — the wallet grader joins them. SmartMoney8756 arms only when its own held-out test record clears the bar, and
     * it gets a record only by running: under this rule it ran only while the phone was charging, so every report read
     * smartMoney8756[not-run SHADOW liveWallets=0] and walletLedger8860[not loaded], and smartBuyers5m reached 0 % of 14,443
     * decisions (29 Dec 01:16). It grades each wallet trade by trade on every coin it bought, at the bot's own latency and
     * cost, on the launch replay's schedule; held back only when memory pressure is HARD or CRITICAL. What an armed grade may
     * do (watchlist and admission evidence) is unchanged.
     */
    // Declared first: an object initialises its fields in order, and the set below reads this one.
    internal val WALLET_GRADER_LEARNERS_9855: Set<String> = setOf("smartMoney8756")
    internal val LIVE_LEARNERS_9171: Set<String> = setOf("launchAge9073", "catchHead9069", "pathShelf9575", "xsDesk", "hlDesk") + WALLET_GRADER_LEARNERS_9855

    /**
     * V5.0.9575 — the chart library's path shelf (ChartReader7950.learnLaunch9575) reads every coin from its first seconds
     * against named coins. It is shadow: its record arms nothing, so its probe is never true. Its forward rows exist only if
     * it runs, so it is a live learner under 9171: on the launch replay's schedule, held back only when memory pressure is
     * HARD or CRITICAL.
     */
    private val NEVER_ARMED_9575: Map<String, () -> Boolean> = mapOf("pathShelf9575" to { false })

    @Volatile internal var chargingForTest9133: Boolean? = null
    @Volatile internal var behindForTest9133: Boolean? = null

    /** [name]'s live record: true when its output is armed / proven to reach a live decision. Re-registering replaces it. */
    fun register9133(name: String, armed: () -> Boolean) {
        rows.compute(name) { _, old -> Row(armed).also { r -> old?.let { r.ranArmed.set(it.ranArmed.get()); r.ranCharging.set(it.ranCharging.get()); r.skipped.set(it.skipped.get()) } } }
    }

    /** Pure: may an engine run now? */
    internal fun decide9133(armed: Boolean, charging: Boolean, behind: Boolean): Boolean = armed || (charging && !behind)

    /** Pure: is the decision loop behind (recent mean cycle past the budget, or memory pressure HARD / CRITICAL)? */
    internal fun behind9133(recentCycleMs: Long, pressure: String): Boolean =
        recentCycleMs > CYCLE_BUDGET_MS_9133 || pressure.equals("HARD", true) || pressure.equals("CRITICAL", true)

    /** Charging now; with no app context (no device to spare: a JVM test) the rule does not bind. */
    private fun charging(): Boolean {
        chargingForTest9133?.let { return it }
        return try {
            val ctx = com.lifecyclebot.AATEApp.appContextOrNull() ?: return true
            val bm = ctx.getSystemService(android.content.Context.BATTERY_SERVICE) as? android.os.BatteryManager
            bm?.isCharging ?: false
        } catch (_: Throwable) { false }
    }

    private fun behind(): Boolean = behindForTest9133 ?: try {
        behind9133(PipelineHealthCollector.recentAvgCycleMs8448(), (if (RuntimeModeAuthority.isPaper()) MemoryGuard7977.pressure8144().name else LiveFirst9269.pressureNow9269()))
    } catch (_: Throwable) { false }

    /**
     * V5.0.9581 — is memory pressure HARD or CRITICAL (paper: MemoryGuard7977; live: LiveFirst9269's own read)? The one answer
     * the live learners are held by, and since 9581 the launch replay's own start (LaunchReplay8744.tick9581). Was written
     * inline in [mayRun9133].
     */
    internal fun memoryHard9581(): Boolean = behindForTest9133 ?: try {
        (if (RuntimeModeAuthority.isPaper()) MemoryGuard7977.pressure8144().name else LiveFirst9269.pressureNow9269())
            .let { it.equals("HARD", true) || it.equals("CRITICAL", true) }
    } catch (_: Throwable) { false }

    /**
     * May [name] run now? An unregistered name always may (the rule binds only engines registered here). Each answer is
     * counted: armed runs, idle runs while charging, skipped.
     */
    fun mayRun9133(name: String): Boolean {
        // V5.0.9575 — a shadow learner has a row too (its probe is never true), so memory pressure can hold it; was PROBES_9133 only
        val row = rows[name] ?: (PROBES_9133[name] ?: NEVER_ARMED_9575[name])?.let { p -> rows.computeIfAbsent(name) { Row(p) } } ?: return true
        val armed = try { row.armed() } catch (_: Throwable) { false }
        row.lastArmed = armed
        if (name in LIVE_LEARNERS_9171 && !armed) {   // V5.0.9171 — a live learner arms only by running
            val memHard = memoryHard9581()
            if (memHard) row.skipped.incrementAndGet() else row.ranCharging.incrementAndGet()
            return !memHard
        }
        val ok = decide9133(armed, if (armed) false else charging(), if (armed) false else behind())
        when {
            armed -> row.ranArmed.incrementAndGet()
            ok -> row.ranCharging.incrementAndGet()
            else -> row.skipped.incrementAndGet()
        }
        return ok
    }

    fun statusLine9133(): String = "engineBudget9133{" + rows.entries.sortedBy { it.key }.joinToString(" ") { (n, r) ->
        "$n:${if (r.lastArmed) "ARMED" else "IDLE"}[ran=${r.ranArmed.get()} charging=${r.ranCharging.get()} skipped=${r.skipped.get()}]"
    }.ifBlank { "-" } + " rule=an engine not armed / proven runs only while charging and the decision loop is within ${CYCLE_BUDGET_MS_9133 / 1000}s and " +
        "memory is not HARD/CRITICAL; proven runs on its schedule; a desk's live risk always runs; the live learners ${LIVE_LEARNERS_9171.joinToString("/")} always run unless memory is HARD/CRITICAL (9171)}"

    internal fun resetForTests9133() { rows.clear(); chargingForTest9133 = null; behindForTest9133 = null }
}
