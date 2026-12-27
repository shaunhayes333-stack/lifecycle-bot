package com.lifecyclebot.engine.lab

import android.content.Context
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.GeminiCopilot
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.SentienceHooks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/**
 * V5.9.402 — LLM Lab orchestrator.
 *
 * The Lab is the LLM's mini-universe. It owns:
 *   • A pool of LLM-invented strategies (LabStrategy)
 *   • Its own synthetic paper bankroll (default 100 SOL)
 *   • A pending real-money approval queue (LabApproval)
 *
 * The Lab is fully wired through the AATE universe:
 *   • Reads `SentienceHooks.crossEngineBias` to size against engine sentiment.
 *   • Calls `SentienceHooks.recordEngineOutcome("LAB", …)` on every close so
 *     the universe sees Lab outcomes too.
 *   • Reads regimes from `CrossMarketRegimeAI` when available.
 *
 * Tick cadence (cheap, gated per call):
 *   • CREATION cycle:    every 4h while LLM available + < strategy cap
 *   • EVALUATION cycle:  every 30s — paper position TP/SL/timeout sweep
 *   • CULL cycle:        every 1h — archive losers, request promote on winners
 */
object LlmLabEngine {
    private const val TAG = "LlmLabEngine"

    // ── Tuning knobs ────────────────────────────────────────────────────────
    // V5.9.408 — cranked aggression: lab trades constantly so promoted ideas
    // can pass into the main universe quickly.
    private const val CREATION_INTERVAL_MS         = 12L * 60L * 1000L          // 12min steady (5/hr)
    private const val CREATION_FAST_INTERVAL_MS    = 3L * 60L * 1000L           // 3min in bootstrap (20/hr)
    private const val CREATION_FAST_WINDOW_MS      = 90L * 60L * 1000L          // first 90min after install
    private const val EVAL_INTERVAL_MS             = 10_000L                    // 10s (was 30s) → 3× the trade volume
    private const val CULL_INTERVAL_MS             = 5L * 60L * 1000L           // 5min (V5.0.7293, was 20)
    private const val HEARTBEAT_INTERVAL_MS        = 60_000L                    // 60s heartbeat

    private const val MAX_LIVE_STRATEGIES   = 36       // 24 → 36 (more variety)
    private const val MAX_OPEN_POSITIONS    = 24       // 16 → 24
    private const val MAX_PER_STRATEGY_OPEN = 1

    // ── State ───────────────────────────────────────────────────────────────
    private val lastEvalMs       = AtomicLong(0)
    private val lastCullMs       = AtomicLong(0)
    private val lastHeartbeatMs  = AtomicLong(0)
    private val firstStartMs     = AtomicLong(0)
    private val autoPivotSeededAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var ctxRef: Context? = null
    private data class ExternalOutcome6078(
        val lane: String,
        val style: String,
        val pnlPct: Double,
        val pnlSol: Double,
        val trainable: Boolean,
        val accepted: Boolean,
        val paper: Boolean,
        val atMs: Long,
    )
    private val externalOutcomes6078 = ConcurrentLinkedDeque<ExternalOutcome6078>()

    private val canonicalExternalIds6486 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Allows the finalized bus to treat idempotent retries as successful delivery. */
    fun hasCanonicalOutcome6486(positionId: String): Boolean = canonicalExternalIds6486.contains(positionId)

    fun recordCanonicalOutcome6486(
        positionId: String, lane: String, tactic: String, pnlPct: Double,
        pnlSol: Double, paper: Boolean,
    ): Boolean {
        if (positionId.isBlank() || !canonicalExternalIds6486.add(positionId)) return false
        recordExternalOutcome6078(lane, tactic, pnlPct, pnlSol, trainable = true, accepted = true, paper = paper)
        try { PipelineHealthCollector.labelInc("LLM_LAB_CANONICAL_OUTCOME_CONSUMED_6486") } catch (_: Throwable) {}
        return true
    }

    fun recordExternalOutcome6078(
        lane: String,
        style: String,
        pnlPct: Double,
        pnlSol: Double,
        trainable: Boolean,
        accepted: Boolean,
        paper: Boolean,
    ) {
        externalOutcomes6078.addFirst(ExternalOutcome6078(lane.take(32), style.take(64), pnlPct, pnlSol, trainable, accepted, paper, System.currentTimeMillis()))
        while (externalOutcomes6078.size > 240) externalOutcomes6078.pollLast()
    }

    fun externalOutcomeSummary6078(): String = try {
        val rows = externalOutcomes6078.toList()
        if (rows.isEmpty()) "externalResults=0"
        else {
            val acc = rows.count { it.accepted }
            val train = rows.count { it.trainable }
            val wr = rows.count { it.pnlPct > 0.0 } * 100.0 / rows.size
            val byLane = rows.groupBy { it.lane.ifBlank { "UNKNOWN" } }.entries
                .sortedByDescending { it.value.size }
                .take(4)
                .joinToString(",") { e -> "${e.key}:${e.value.size}/${"%+.1f".format(e.value.sumOf { it.pnlPct } / e.value.size)}%" }
            "externalResults=${rows.size} accepted=$acc trainable=$train WR=${"%.0f".format(wr)}% lanes=[$byLane]"
        }
    } catch (_: Throwable) { "externalResults=unavailable" }

    // ────────────────────────────────────────────────────────────────────────
    // Lifecycle
    // ────────────────────────────────────────────────────────────────────────
    fun start(context: Context) {
        if (ctxRef != null) return
        ctxRef = context.applicationContext
        LlmLabStore.init(context)
        firstStartMs.set(System.currentTimeMillis())
        ErrorLogger.info(TAG, "🧪 LlmLab started — ${LlmLabStore.summary()}")
        // Seed a default strategy so the lab isn't empty on first run.
        seedDefaultsIfEmpty()
    }

    /** Called periodically from BotService.botLoop. Gated; cheap. */
    fun tick(universeFeed: () -> List<LabUniverseTick>) {
        if (!LlmLabStore.isEnabled()) return
        val now = System.currentTimeMillis()

        // Heartbeat — proves the Lab is alive in the logs even if it's not
        // firing trades yet.
        if (now - lastHeartbeatMs.get() >= HEARTBEAT_INTERVAL_MS) {
            lastHeartbeatMs.set(now)
            ErrorLogger.info(TAG, "🧪 heartbeat — ${LlmLabStore.summary()}")
        }

        // 1. CREATION — fast cadence (10min) during the first hour after start,
        //    steady (4h) afterward. Async, never blocks the loop.
        val sinceStart = now - firstStartMs.get()
        val creationGap = if (sinceStart < CREATION_FAST_WINDOW_MS) CREATION_FAST_INTERVAL_MS else CREATION_INTERVAL_MS
        if (now - LlmLabStore.getLastCreationMs() >= creationGap) {
            LlmLabStore.markCreated()  // mark pre-emptively to avoid re-entry on parallel ticks
            GlobalScope.launch(Dispatchers.IO) { runCatching { runCreationCycle() } }
        }

        // 2. EVALUATION — every 30s, in-line (no LLM call, just price math).
        if (now - lastEvalMs.get() >= EVAL_INTERVAL_MS) {
            lastEvalMs.set(now)
            runCatching { runEvaluationCycle(universeFeed()) }
        }

        // 3. CULL + promotion proposals — every 1h.
        if (now - lastCullMs.get() >= CULL_INTERVAL_MS) {
            lastCullMs.set(now)
            runCatching { runCullCycle() }
        }

        // 4. V5.0.8755 — the honest grade: mine, train the runner head, grade every Solana-meme strategy (background, hourly)
        runCatching { StrategyLab8755.maybeRun8755(now) }
    }

    /**
     * V5.0.7104 — the Lab's line in the operator report.
     *
     * There was none. The Lab is the stack's evolution engine — the only place
     * a strategy nobody wrote comes into existence — and the one artefact the
     * operator actually reads said nothing about it whatsoever. It could be ON,
     * ticking, and inventing nothing for want of an LLM provider, and every
     * snapshot would look entirely normal.
     *
     * `maxGen` is the number that answers "is this thing evolving". Generation 1
     * is the three seeded genesis strategies. A maxGen that stays at 1 means the
     * population is only being selected from, never extended — self-tuning
     * inside a fixed set, which is a different and much smaller claim.
     *
     * `llm` states whether the evolution step can run at all. Read-only.
     */
    fun statusLine7104(): String = try {
        val all = LlmLabStore.allStrategies()
        val active = all.count { it.status == LabStrategyStatus.ACTIVE }
        val promoted = all.count { it.status == LabStrategyStatus.PROMOTED }
        val archived = all.count { it.status == LabStrategyStatus.ARCHIVED }
        val maxGen = all.maxOfOrNull { it.generation } ?: 0
        val trades = all.sumOf { it.paperTrades }
        val pnl = all.sumOf { it.paperPnlSol }
        val configured = try { GeminiCopilot.isConfigured() } catch (_: Throwable) { false }
        val degraded = try { GeminiCopilot.isAIDegraded() } catch (_: Throwable) { true }
        val llm = when {
            !configured -> "NO_PROVIDER"
            degraded -> "DEGRADED"
            else -> "ok"
        }
        val ageMin = ((System.currentTimeMillis() - LlmLabStore.getLastCreationMs()) / 60_000L)
            .coerceAtLeast(0L)
        "enabled=${LlmLabStore.isEnabled()} llm=$llm strategies=${all.size} " +
            "(active=$active promoted=$promoted archived=$archived) maxGen=$maxGen " +
            "paperTrades=$trades paperPnl=${"%+.3f".format(pnl)} lastCreationMinAgo=$ageMin"
    } catch (t: Throwable) {
        "unavailable(${t.javaClass.simpleName})"
    }

    // ────────────────────────────────────────────────────────────────────────
    // Tick payload from BotService — the universe-wide view the lab sees.
    // ────────────────────────────────────────────────────────────────────────
    data class LabUniverseTick(
        val symbol: String,
        val mint: String,
        val asset: LabAssetClass,
        val price: Double,
        val score: Int,        // 0..100 — composite AATE score for the symbol
        val regime: String,    // "BULL" | "BEAR" | "CHOP" | "ANY"
        val observedAtMs8492: Long = 0L,
    )

    // ────────────────────────────────────────────────────────────────────────
    // 1. Creation cycle
    // ────────────────────────────────────────────────────────────────────────
    private fun seedDefaultsIfEmpty() {
        if (LlmLabStore.allStrategies().isNotEmpty()) return
        // V5.9.405 — seed THREE distinct personalities so the lab feels alive
        // from the first second instead of just one Genesis. Each has a
        // different risk/reward archetype to give the LLM diverse parents
        // to evolve from.
        val seeds = listOf(
            LabStrategy(
                id = LlmLabStore.newStrategyId(),
                name = "Genesis · Hunter",
                rationale = "Aggressive momentum hunter — high TP, tight SL, fast hold. Catches launches.",
                asset = LabAssetClass.MEME,
                entryScoreMin = 55,  entryRegime = "ANY",
                takeProfitPct = 25.0, stopLossPct = -8.0, maxHoldMins = 60,
                sizingSol = 0.20,   generation = 1, status = LabStrategyStatus.ACTIVE,
            ),
            LabStrategy(
                id = LlmLabStore.newStrategyId(),
                name = "Genesis · Sniper",
                rationale = "Quality-gated sniper — only top-30% scores, asymmetric R/R, lets winners ride.",
                asset = LabAssetClass.ANY,
                entryScoreMin = 70,  entryRegime = "ANY",
                takeProfitPct = 50.0, stopLossPct = -10.0, maxHoldMins = 180,
                sizingSol = 0.30,   generation = 1, status = LabStrategyStatus.ACTIVE,
            ),
            LabStrategy(
                id = LlmLabStore.newStrategyId(),
                name = "Genesis · Scalper",
                rationale = "Quick scalper — lower scores, tiny targets, churn for high frequency wins.",
                asset = LabAssetClass.ANY,
                entryScoreMin = 50,  entryRegime = "ANY",
                takeProfitPct = 8.0, stopLossPct = -5.0, maxHoldMins = 30,
                sizingSol = 0.15,   generation = 1, status = LabStrategyStatus.ACTIVE,
            ),
        )
        seeds.forEach { LlmLabStore.addStrategy(it) }
        ErrorLogger.info(TAG, "🧪 SEEDED ${seeds.size} genesis strategies — Hunter, Sniper, Scalper")
    }

    // ────────────────────────────────────────────────────────────────────────
    // Manual user actions (exposed via UI)
    // ────────────────────────────────────────────────────────────────────────

    /** Force an immediate creation cycle — ignores the rate limit. */
    fun forceSpawn() {
        ErrorLogger.info(TAG, "🧪 FORCE SPAWN requested by user")
        LlmLabStore.markCreated()
        GlobalScope.launch(Dispatchers.IO) { runCatching { runCreationCycle() } }
    }

    /** Mutate the top paper performer — birth a child strategy with tweaked params. */
    fun mutateBest() {
        val parent = LlmLabStore.allStrategies()
            .filter { it.paperTrades >= 5 }
            .maxByOrNull { it.paperPnlSol } ?: run {
                ErrorLogger.info(TAG, "🧪 MUTATE skipped — no parent with ≥5 trades")
                return
            }
        // 80%-of-parent params with random nudges (+/- 20%)
        fun jitter(d: Double, pct: Double = 0.20): Double {
            val delta = d * pct * (Math.random() * 2 - 1)
            return d + delta
        }
        val child = LabStrategy(
            id = LlmLabStore.newStrategyId(),
            name = parent.name.replaceFirst(com.lifecyclebot.engine.Rx9764.of("\\s*·\\s*Mut\\d+$"), "") + " · Mut${parent.generation}",
            rationale = "Mutation of ${parent.name}: jittered TP/SL/hold to explore the local optimum.",
            asset = parent.asset,
            entryScoreMin = (parent.entryScoreMin + (-5..5).random()).coerceIn(40, 95),
            entryRegime = parent.entryRegime,
            takeProfitPct = jitter(parent.takeProfitPct).coerceIn(3.0, 100.0),
            stopLossPct = jitter(parent.stopLossPct).coerceIn(-50.0, -2.0),
            maxHoldMins = jitter(parent.maxHoldMins.toDouble()).toInt().coerceIn(15, 480),
            sizingSol = jitter(parent.sizingSol).coerceIn(0.05, 1.0),
            parentId = parent.id,
            generation = parent.generation + 1,
            status = LabStrategyStatus.ACTIVE,
        )
        LlmLabStore.addStrategy(child)
        ErrorLogger.info(TAG, "🧪 MUTATED ${parent.name} → ${child.name}")
    }

    /**
     * V5.0.3822 — AUTONOMOUS_LAB_PIVOT_SEED.
     *
     * Safe AI/autonomy upgrade: when TacticSwitcher proves a tactic has failed,
     * the lab gets a paper-only ACTIVE strategy derived from that lane/bucket/tactic.
     * This is NOT an LLM hot-path call, NOT live trading, NOT a lane disable, and
     * NOT a promotion. The lab may paper-test the idea inside its sandbox. Only if
     * normal lab proof later promotes it does LabPromotedFeed expose a read-only
     * nudge to the normal operating loop; the lab never directly controls trading.
     */
    fun seedFromTacticFailure(lane: String, scoreBand: String, failedTactic: String, nextTactic: String, reason: String) {
        try {
            if (!LlmLabStore.isEnabled()) return
            val key = "${lane.uppercase().take(18)}|${scoreBand.uppercase().take(8)}|${nextTactic.uppercase().take(16)}"
            val now = System.currentTimeMillis()
            val last = autoPivotSeededAt[key] ?: 0L
            if (now - last < 20L * 60_000L) return
            if (LlmLabStore.activeStrategies().size >= MAX_LIVE_STRATEGIES) return
            autoPivotSeededAt[key] = now

            fun midScore(b: String): Int = when (b.uppercase()) {
                "S0-10" -> 8; "S11-25" -> 18; "S26-40" -> 33; "S41-60" -> 50; "S61+" -> 70; else -> 45
            }
            val tactic = nextTactic.uppercase()
            val params = when {
                tactic.contains("PULLBACK") -> Triple(12.0, -5.0, 45)
                tactic.contains("REACCUM") -> Triple(18.0, -7.0, 90)
                tactic.contains("BREAKOUT") -> Triple(30.0, -9.0, 150)
                tactic.contains("LAB") -> Triple(22.0, -6.0, 90)
                else -> Triple(10.0, -5.0, 35)
            }
            val asset = when {
                lane.contains("MOON", true) || lane.contains("SHIT", true) || lane.contains("SNIPER", true) || lane.contains("MANIP", true) -> LabAssetClass.MEME
                lane.contains("BLUE", true) || lane.contains("QUALITY", true) -> LabAssetClass.ALT
                else -> LabAssetClass.ANY
            }
            val strategy = LabStrategy(
                id = LlmLabStore.newStrategyId(),
                name = "AutoPivot · ${lane.uppercase().take(10)} ${scoreBand.take(6)} ${nextTactic.take(6)}",
                rationale = "Auto-seeded after tactic failure: $lane/$scoreBand $failedTactic→$nextTactic ($reason). ACTIVE lab paper experiment only; not promoted/live-authorized.",
                asset = asset,
                entryScoreMin = midScore(scoreBand).coerceIn(8, 95),
                entryRegime = "ANY",
                takeProfitPct = params.first,
                stopLossPct = params.second,
                maxHoldMins = params.third,
                sizingSol = 0.05,
                parentId = null,
                generation = 1,
                status = LabStrategyStatus.ACTIVE,
            )
            LlmLabStore.addStrategy(strategy)
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LAB_AUTOPIVOT_STRATEGY_SEEDED") } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.SentienceOrchestrator.noteRuntimeEvent("LAB_AUTOPIVOT_SEED", strategy.rationale, "INFO") } catch (_: Throwable) {}
            ErrorLogger.info(TAG, "🧪 AUTOPIVOT seeded ${strategy.name}: ${strategy.rationale.take(120)}")
        } catch (e: Throwable) {
            ErrorLogger.debug(TAG, "autopivot seed skipped: ${e.message}")
        }
    }

    /** V5.0.7723 — an ACTIVE strategy with no paper trade this long after creation yields its slot. */
    private const val IDLE_RETIRE_MS_7723 = 24L * 60L * 60_000L

    /** V5.0.7723 — see runCreationCycle. Archives at most one strategy; never a PROMOTED one. */
    private fun retireForSlot7723() {
        try {
            val now = System.currentTimeMillis()
            val active = LlmLabStore.allStrategies().filter { it.status == LabStrategyStatus.ACTIVE }
            val idle = active
                .filter { it.paperTrades == 0 && it.lastTradeAt <= 0L && now - it.createdAt >= IDLE_RETIRE_MS_7723 }
                .minByOrNull { it.createdAt }
            val loser = active
                .filter { it.paperTrades >= LlmLabStore.MIN_TRADES_FOR_PAPER_PROMOTION_7293 && it.paperPnlSol < 0.0 }
                .minByOrNull { it.paperPnlSol / it.paperTrades }
            val victim = idle ?: loser ?: run {
                try { PipelineHealthCollector.labelInc("LAB_SLOT_NOT_FREED_NO_CANDIDATE_7723") } catch (_: Throwable) {}
                return
            }
            val why = if (victim === idle) "IDLE" else "LOSER"
            LlmLabStore.archiveStrategy(
                victim.id,
                "V5.0.7723 slot freed ($why): trades=${victim.paperTrades} wr=${"%.0f".format(victim.winRatePct())}% " +
                    "pnl=${"%.3f".format(victim.paperPnlSol)} ageH=${(now - victim.createdAt) / 3_600_000L}",
            )
            try {
                PipelineHealthCollector.labelInc("LAB_SLOT_FREED_7723")
                PipelineHealthCollector.labelInc("LAB_SLOT_FREED_7723_$why")
                ForensicLogger.lifecycle(
                    "LAB_SLOT_FREED_7723",
                    "strategy=${victim.name.take(32)} gen=${victim.generation} why=$why trades=${victim.paperTrades} " +
                        "pnl=${"%.3f".format(victim.paperPnlSol)} ageH=${(now - victim.createdAt) / 3_600_000L} " +
                        "action=population_evolves_past_the_cap",
                )
            } catch (_: Throwable) {}
        } catch (_: Throwable) {}
    }

    /** Permanently delete all archived strategies. */
    fun purgeArchived(): Int {
        val archived = LlmLabStore.allStrategies().filter { it.status == LabStrategyStatus.ARCHIVED }
        archived.forEach { LlmLabStore.removeStrategy(it.id) }
        if (archived.isNotEmpty()) ErrorLogger.info(TAG, "🧪 PURGED ${archived.size} archived strategies")
        return archived.size
    }

    /** Top-up the lab paper bankroll by N SOL (paper-only — costs nothing). */
    fun topUpBankroll(amountSol: Double) {
        LlmLabStore.adjustPaperBalance(amountSol)
        ErrorLogger.info(TAG, "🧪 TOPUP +${amountSol}◎ paper bankroll")
    }

    private fun runCreationCycle() {
        // V5.0.7104 §AN_EVOLUTION_ENGINE_THAT_IS_NOT_EVOLVING_MUST_SAY_SO.
        //
        // Creation is THE evolution step: it is the only place a strategy that
        // nobody wrote comes into existence. Everything else in this object —
        // evaluation, culling, promotion — operates on a population that already
        // exists. So if creation stops, the Lab stops evolving and starts merely
        // selecting among the three seeded genesis strategies, which is
        // self-TUNING inside a fixed population, not self-evolution.
        //
        // Both ways that happens were reported with ErrorLogger.info and no
        // counter, and there is no Lab section in the operator report at all.
        // The Lab could therefore be inert for want of an LLM key for an entire
        // session and every snapshot would look normal. That is the same defect
        // this codebase keeps producing — a capability that cannot report its
        // own absence — and it is worst here, because this is the capability the
        // whole "self-evolving" claim rests on.
        // V5.0.7723 — at the cap the Lab stopped inventing: 5.0.7720 read
        // strategies=36 (active=34 promoted=2 archived=0) maxGen=2 with 79 paper
        // trades across 36 strategies, and the only cull needs 30 trades on one
        // strategy (ARCHIVE_LOSER_AFTER_TRADES), which none will reach. The
        // population was frozen at generation 2. A slot is freed before each
        // creation attempt: an ACTIVE strategy that has taken no paper trade in
        // 24 h since creation is not being tested; failing that, the worst ACTIVE
        // loser with a paper-promotion-sized sample. PROMOTED is never retired here.
        if (LlmLabStore.activeStrategies().size >= MAX_LIVE_STRATEGIES) retireForSlot7723()
        val live = LlmLabStore.activeStrategies().size
        if (live >= MAX_LIVE_STRATEGIES) {
            try { PipelineHealthCollector.labelInc("LAB_CREATION_SKIPPED_AT_CAP_7104") } catch (_: Throwable) {}
            ErrorLogger.info(TAG, "🧪 Creation skipped — at cap ($live/$MAX_LIVE_STRATEGIES)")
            return
        }
        if (!GeminiCopilot.isConfigured() || GeminiCopilot.isAIDegraded()) {
            // Two different facts, and they call for different answers: no
            // provider is configured at all, versus configured providers that
            // are all failing. The first is setup, the second is an outage.
            val configured7104 = try { GeminiCopilot.isConfigured() } catch (_: Throwable) { false }
            try {
                PipelineHealthCollector.labelInc(
                    if (!configured7104) "LAB_CREATION_SKIPPED_NO_LLM_PROVIDER_7104"
                    else "LAB_CREATION_SKIPPED_LLM_DEGRADED_7104"
                )
                ForensicLogger.lifecycle(
                    "LAB_CREATION_SKIPPED_7104",
                    "configured=$configured7104 activeStrategies=$live " +
                        "action=no_new_strategy_invented_lab_is_selecting_not_evolving",
                )
            } catch (_: Throwable) {}
            ErrorLogger.info(TAG, "🧪 Creation skipped — LLM unavailable")
            return
        }

        val recent = LlmLabStore.allStrategies()
            .sortedByDescending { it.lastEvaluatedAt }
            .take(8)
            .joinToString("\n") { s ->
                "- ${s.name} (${s.asset}, gen ${s.generation}) trades=${s.paperTrades} wr=${"%.0f".format(s.winRatePct())}% pnl=${"%.2f".format(s.paperPnlSol)}◎ status=${s.status}"
            }

        // V5.0.8755 — the strategist is briefed with MEASURED evidence (the discovery split of the bot's own labelled decisions
        // and the witnessed replays) and answers with a typed hypothesis the lab can grade on data it has not seen.
        val evidence8755 = try { StrategyLab8755.brief8755() } catch (_: Throwable) { "" }
        val honest8755 = LlmLabStore.allStrategies().filter { it.honestAt8755 > 0L }.sortedByDescending { it.honestAt8755 }.take(8)
            .joinToString("\n") { s -> "- ${s.name}: ${s.spec8755.take(140)} graded n=${s.honestN8755} exTop3=${"%.1f".format(s.honestExTop3_8755)}%±${"%.1f".format(s.honestSe8755)} status=${s.status}" }
        // V5.0.8825 — which way each signal points on this phone's own labels (SignalTruth8825), so a hypothesis is not built on
        // a burst reading the labels say marks the top
        val directions8825 = try { com.lifecyclebot.engine.truth.SignalTruth8825.promptLine8825() } catch (_: Throwable) { "" }
        // V5.0.8826 — bring the owner's 300 handwritten hypotheses into the actual lab research prompt. This is *not* an
        // entry classifier or a sixth live-authority family: the Lab must express a candidate in an existing typed family,
        // observe its inputs and pass the same held-out after-cost bar before authority. Rotate families to avoid prompt bloat.
        val bible8826 = try {
            com.lifecyclebot.engine.truth.SignalBible300.researchBrief(System.currentTimeMillis() / CREATION_INTERVAL_MS)
        } catch (_: Throwable) { "" }
        // V5.0.8828 — the same signals as measured on this phone's launches (SignalReplay8828): the measurement, not the text,
        // is what a hypothesis may lean on
        val signals8828 = try { com.lifecyclebot.engine.truth.SignalReplay8828.labLine8828() } catch (_: Throwable) { "" }
        val prompt = """
You are the AATE Lab strategist for Solana memecoins. Most new memecoins lose: in the evidence below the typical decision
loses after costs and profit comes from a few runners. Propose ONE new hypothesis, different from those already graded,
that the evidence suggests could earn money NET OF COST without relying on its 3 best trades. Output STRICT JSON only.

MEASURED EVIDENCE (15-minute executable net per decision; exTop3 = mean without the 3 best):
$evidence8755

ALREADY GRADED (held-out / replay):
$honest8755

$directions8825

$bible8826

$signals8828

The handwritten setups are RESEARCH IDEAS, not validated buy signals. Do not assume a positive buyer/volume reading predicts
profit: the measured directions above take precedence. Express only a hypothesis that the available typed features and
replay can genuinely grade. If a recipe needs unavailable wallet provenance, sell-route, event-time or venue facts, do not
claim it is implemented. No new mandatory gates or live authority arise from this library.

ANSWER WITH ONE OF THESE FAMILIES (preferred), plus name and rationale:
  {"name","rationale","family":"CELL","lane":"ANY|<LANE>","source":"ANY|<SOURCE>","conds":[{"f":"<feature>","lo":<num>,"hi":<num>}, ... up to 3]}
     features: liq mcap age(minutes) runup dd bp chg5m chg1h top txVel turnover curve pxPeak cost volAccel v3 newBuyers15s8666
  {"name","rationale","family":"BASE","peakCapUsd":5000..200000,"pullback":0.2..0.9,"baseWinMs":30000..900000,"maxRange":1.05..3,"minBuys":0..60,"mode":"IN_BASE|BREAKOUT","ladder":"DOCTRINE|HALF_TRAIL|MOONBAG|LIFECYCLE","delayMs":10000..60000}
  {"name","rationale","family":"LAUNCH","capUsd":3000..60000,"minBuys":1..60,"totalBuys":0..500,"takeX":1.5..10,"stopPct":5..60,"ladder":"DOCTRINE|HALF_TRAIL|MOONBAG|LIFECYCLE","delayMs":10000..60000}
  {"name","rationale","family":"RUNNER","pct":90|95|98}
Only DOCTRINE-ladder LAUNCH / BASE rules at the bot's real latency can be traded live; others are graded for insight.
  (LAUNCH: minBuys = live buys in the 60 s before the cap is crossed; totalBuys = live buys since birth before it.)

LEGACY PAPER STRATEGIES (non-meme assets only) still use the old fields below.

EXISTING STRATEGIES:
$recent

LEGACY OUTPUT JSON FIELDS:
  name           short tag, <= 32 chars
  rationale      one sentence, <= 120 chars
  asset          one of: MEME, ALT, MARKETS, STOCK, FOREX, METAL, COMMODITY, ANY
  entryScoreMin  integer 50..95
  entryRegime    one of: ANY, BULL, BEAR, CHOP
  takeProfitPct  number 3..50
  stopLossPct    number -3..-30 (negative)
  maxHoldMins    integer 15..480
  sizingSol      number 0.05..1.0

Reply with just the JSON object, nothing else.
        """.trimIndent()

        val raw = try {
            GeminiCopilot.rawText(
                userPrompt = prompt,
                systemPrompt = "You are a quantitative strategist. Reply with strict JSON only.",
                temperature = 0.9,
                maxTokens = 400
            )
        } catch (e: Throwable) {
            // V5.0.7104 — a failed creation call is a generation that did not
            // happen. Counted, not just warned.
            try { PipelineHealthCollector.labelInc("LAB_CREATION_LLM_CALL_FAILED_7104") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "Creation LLM call failed: ${e.message}")
            null
        } ?: run {
            try { PipelineHealthCollector.labelInc("LAB_CREATION_LLM_EMPTY_REPLY_7104") } catch (_: Throwable) {}
            return
        }

        val parsed = parseStrategyJson(raw) ?: run {
            // V5.0.7104 — the LLM answered and we could not use it. That is a
            // different fault from it not answering, and a persistently high
            // count here means the prompt contract has drifted from the model.
            try { PipelineHealthCollector.labelInc("LAB_CREATION_PARSE_FAILED_7104") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "🧪 Strategy parse failed; reply: ${raw.take(160)}")
            return
        }

        // Pick a parent (best paper performer if any) for lineage.
        val parent = LlmLabStore.allStrategies()
            .filter { it.paperTrades >= 5 }
            .maxByOrNull { it.paperPnlSol }
        val gen = (parent?.generation ?: 0) + 1

        val s = parsed.copy(
            id = LlmLabStore.newStrategyId(),
            parentId = parent?.id,
            generation = gen,
            status = LabStrategyStatus.ACTIVE,
        )
        LlmLabStore.addStrategy(s)
        // V5.0.7104 — the denominator. Without a success counter the skip
        // counters above cannot be read as a rate, and "0 skips" is
        // indistinguishable from "the cycle never ran".
        try {
            PipelineHealthCollector.labelInc("LAB_STRATEGY_CREATED_7104")
            ForensicLogger.lifecycle(
                "LAB_STRATEGY_CREATED_7104",
                "name=${s.name.take(40)} asset=${s.asset} gen=$gen parent=${parent?.name?.take(30) ?: "none"} " +
                    "entryScoreMin=${s.entryScoreMin} regime=${s.entryRegime} tp=${s.takeProfitPct} " +
                    "sl=${s.stopLossPct} holdMins=${s.maxHoldMins} sizeSol=${s.sizingSol}",
            )
        } catch (_: Throwable) {}
        ErrorLogger.info(TAG, "🧪 LLM created strategy: ${s.name} (${s.asset}, gen=$gen, parent=${parent?.name ?: "none"})")
    }

    /**
     * Lenient JSON parser — strips fences, extracts the first {...} block.
     */
    private fun parseStrategyJson(reply: String): LabStrategy? {
        val cleaned = reply.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = cleaned.indexOf('{')
        val end   = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val o = JSONObject(cleaned.substring(start, end + 1))
            LabStrategy(
                id = "",   // filled by caller
                name = o.optString("name").ifBlank { return null }.take(32),
                rationale = o.optString("rationale").take(140),
                asset = LabAssetClass.parse(o.optString("asset")),
                entryScoreMin = o.optInt("entryScoreMin", 70).coerceIn(40, 99),
                entryRegime = o.optString("entryRegime", "ANY").uppercase(),
                takeProfitPct = o.optDouble("takeProfitPct", 10.0).coerceIn(2.0, 100.0),
                stopLossPct = o.optDouble("stopLossPct", -8.0).coerceIn(-50.0, -2.0),
                maxHoldMins = o.optInt("maxHoldMins", 90).coerceIn(10, 720),
                sizingSol = o.optDouble("sizingSol", 0.25).coerceIn(0.05, 2.0),
                generation = 1,
                status = LabStrategyStatus.ACTIVE,
            ).let { s ->
                // V5.0.8755 — a typed hypothesis (family + parameters) is a Solana-meme strategy graded by StrategyLab8755
                val spec = if (o.has("family")) StrategyLab8755.specOf8755(o) else null
                if (spec == null) s else s.copy(asset = LabAssetClass.MEME, spec8755 = StrategyLab8755.specJson8755(spec))
            }
        } catch (e: Throwable) {
            ErrorLogger.warn(TAG, "JSON parse error: ${e.message}")
            null
        }
    }

    // ────────────────────────────────────────────────────────────────────────
    // 2. Evaluation cycle — fast, no LLM
    // ────────────────────────────────────────────────────────────────────────
    internal fun exitPrice8492(pos: LabPosition, universe: List<LabUniverseTick>,
        mark: com.lifecyclebot.engine.truth.LabelMark8386?, nowMs: Long): Double? {
        val solana = pos.asset == LabAssetClass.MEME || pos.asset == LabAssetClass.ANY
        if (solana && mark != null && mark.mint == pos.mint && mark.known() &&
            nowMs - mark.observedAtMs in 0L..com.lifecyclebot.engine.truth.CandidateMarkFresh8094.FRESH_MS_8094 &&
            com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.liveMark8454(mark.source, mark.independentBasis)) return mark.usd
        val tick = universe.firstOrNull { it.mint == pos.mint } ?: return null
        if (!tick.price.isFinite() || tick.price <= 0.0) return null
        if (solana && (tick.observedAtMs8492 <= 0L ||
            nowMs - tick.observedAtMs8492 !in 0L..com.lifecyclebot.engine.truth.CandidateMarkFresh8094.FRESH_MS_8094)) return null
        return tick.price
    }

    private fun runEvaluationCycle(universe: List<LabUniverseTick>) {
        // Held Lab experiments retain exact-mint exit coverage after candidate-cap/watchlist eviction.
        // Use the existing off-watch fetch lane; no synchronous provider calls or fabricated close price.
        val now = System.currentTimeMillis()
        val openPositions = LlmLabStore.allPositions()
        for (pos in openPositions) {
            val solana = pos.asset == LabAssetClass.MEME || pos.asset == LabAssetClass.ANY
            val mark = if (solana) {
                com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.noteShadowWanted8442(pos.mint, now + 120_000L)
                com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.typedMark8386(pos.mint, { null }, now)
            } else null
            val live = exitPrice8492(pos, universe, mark, now) ?: continue
            LlmLabTrader.checkExit(pos, live)
        }

        // Maybe open a new position for ACTIVE strategies that don't have one.
        if (universe.isEmpty()) return
        if (LlmLabStore.allPositions().size >= MAX_OPEN_POSITIONS) return
        val active = LlmLabStore.activeStrategies()
        if (active.isEmpty()) return

        for (s in active) {
            if (s.spec8755.isNotBlank()) continue   // V5.0.8755 — typed hypotheses are graded on evidence, not traded on lab paper
            val openForStrategy = LlmLabStore.positionsForStrategy(s.id).size
            if (openForStrategy >= MAX_PER_STRATEGY_OPEN) continue

            val candidate = pickCandidate(s, universe) ?: continue
            // Bias size by symbiosis cross-engine multiplier.
            val biasMult = try {
                SentienceHooks.crossEngineBias(when (s.asset) {
                    LabAssetClass.ALT -> "ALTS"
                    LabAssetClass.MEME -> "MEME"
                    else -> "MARKETS"
                })
            } catch (_: Throwable) { 1.0 }

            val sized = (s.sizingSol * biasMult).coerceIn(s.sizingSol * 0.5, s.sizingSol * 1.5)
            if (sized > LlmLabStore.getPaperBalance()) continue
            LlmLabTrader.openPaper(s, candidate, sized)
        }
    }

    private fun pickCandidate(s: LabStrategy, universe: List<LabUniverseTick>): LabUniverseTick? {
        val pool = universe.filter { tick ->
            (s.asset == LabAssetClass.ANY || tick.asset == s.asset) &&
            tick.score >= s.entryScoreMin &&
            (s.entryRegime == "ANY" || tick.regime == s.entryRegime) &&
            tick.price > 0.0 &&
            LlmLabStore.openPosition(s.id, tick.mint) == null
        }
        if (pool.isEmpty()) return null
        return pool.maxByOrNull { it.score }
    }

    // ────────────────────────────────────────────────────────────────────────
    // 3. Cull + AUTO-PROMOTION (proven strategies graduate into the live flow)
    // ────────────────────────────────────────────────────────────────────────
    private fun runCullCycle() {
        for (s in LlmLabStore.allStrategies()) {
            if (s.status == LabStrategyStatus.ARCHIVED) continue
            // V5.0.8755 — typed hypotheses are promoted, demoted and archived by StrategyLab8755 alone
            if (s.spec8755.isNotBlank()) continue
            // V5.0.8755 — a legacy Solana-meme strategy keeps PROMOTED only while its honest held-out record passes
            val meme8755 = s.asset == LabAssetClass.MEME || s.asset == LabAssetClass.ANY
            if (meme8755 && s.status == LabStrategyStatus.PROMOTED && s.honestAt8755 > 0L && !StrategyLab8755.honestPass8755(s)) {
                LlmLabStore.updateStrategy(s.copy(status = LabStrategyStatus.ACTIVE))
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LAB_DEMOTED_BY_HONEST_RECORD_8755") } catch (_: Throwable) {}
                continue
            }

            // Loser cull
            if (s.paperTrades >= LlmLabStore.ARCHIVE_LOSER_AFTER_TRADES &&
                s.winRatePct() < LlmLabStore.ARCHIVE_LOSER_BELOW_WR_PCT) {
                LlmLabStore.archiveStrategy(s.id, "WR ${"%.0f".format(s.winRatePct())}% < ${LlmLabStore.ARCHIVE_LOSER_BELOW_WR_PCT}% after ${s.paperTrades} trades")
                continue
            }

            // AUTO-PROMOTION — once a strategy proves itself in paper, it
            // graduates into PROMOTED status and starts nudging the live
            // engine via LabPromotedFeed. No user approval needed for paper
            // proving → live influence; the real-money guardrail still kicks
            // in inside Executor.doBuy via LabPromotedFeed.requireLiveApproval.
            // V5.0.7293 — promotion INTO PAPER needs 8 trades, WR >= 33% and
            // positive paper PnL; the 30-trade bar remains the LIVE proof
            // (LabPromotedFeed.isLiveAuthorised / 7106). A promoted strategy
            // that turns net-negative after 16 trades returns to ACTIVE.
            if (s.status == LabStrategyStatus.PROMOTED &&
                s.paperTrades >= LlmLabStore.DEMOTE_PAPER_AFTER_TRADES_7293 &&
                s.paperPnlSol < 0.0
            ) {
                LlmLabStore.updateStrategy(s.copy(status = LabStrategyStatus.ACTIVE))
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LAB_PAPER_DEMOTED_7293") } catch (_: Throwable) {}
                continue
            }
            if (s.status == LabStrategyStatus.ACTIVE &&
                s.paperTrades >= LlmLabStore.MIN_TRADES_FOR_PAPER_PROMOTION_7293 &&
                s.winRatePct() >= LlmLabStore.MIN_WR_FOR_PROMOTION_PCT &&
                s.paperPnlSol > 0.0 &&
                (!meme8755 || StrategyLab8755.honestPass8755(s))   // V5.0.8755 paper alone no longer promotes a meme strategy
            ) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LAB_PAPER_PROMOTED_7293") } catch (_: Throwable) {}
                LlmLabStore.updateStrategy(s.copy(status = LabStrategyStatus.PROMOTED))
                ErrorLogger.info(TAG, "🧪 AUTO-PROMOTED ${s.name} → live influence " +
                    "(${s.paperTrades} trades · WR ${"%.0f".format(s.winRatePct())}% · " +
                    "PnL ${"%+.3f".format(s.paperPnlSol)}◎)")
            }
        }
    }

    // ────────────────────────────────────────────────────────────────────────
    // User decisions on approvals
    // ────────────────────────────────────────────────────────────────────────
    fun approveApproval(approvalId: String) {
        val a = LlmLabStore.allApprovals().firstOrNull { it.id == approvalId } ?: return
        if (a.status != LabApprovalStatus.PENDING) return
        LlmLabStore.decideApproval(approvalId, LabApprovalStatus.APPROVED)
        when (a.kind) {
            LabApprovalKind.PROMOTE_TO_LIVE -> {
                val s = LlmLabStore.getStrategy(a.strategyId ?: "") ?: return
                // Strategy already auto-promoted to PROMOTED; this approval grants
                // live (real-money) spend authority via LabPromotedFeed.
                LabPromotedFeed.grantLiveAuthority(s.id)
                ErrorLogger.info(TAG, "🧪 LIVE SPEND AUTHORISED for ${s.name}")
            }
            LabApprovalKind.SINGLE_LIVE_TRADE -> {
                ErrorLogger.info(TAG, "🧪 SINGLE LIVE TRADE approved (id=$approvalId) — strategy=${a.strategyId} symbol=${a.symbol}")
                a.strategyId?.let { LabPromotedFeed.grantLiveAuthority(it) }
            }
            LabApprovalKind.TRANSFER_TO_MAIN_PAPER -> {
                // V5.0.6486 — simulated Lab rewards are not executed proceeds and
                // cannot mint canonical paper wallet cash. Strategy promotion is
                // allowed; capital changes require a typed BUY/SELL/REFUND event.
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LLM_LAB_FAKE_CASH_TRANSFER_REJECTED_6486") } catch (_: Throwable) {}
                ErrorLogger.warn(TAG, "🧪 TRANSFER rejected: Lab paper is learning telemetry, not canonical wallet cash")
            }
        }
    }

    fun denyApproval(approvalId: String) {
        LlmLabStore.decideApproval(approvalId, LabApprovalStatus.DENIED)
    }

    /**
     * Manual entry point for the LLM (or chat layer) to request a real-money
     * trade on a specific symbol. Always queued for user approval — never
     * executes immediately.
     */
    fun requestSingleLiveTrade(strategyId: String, symbol: String, amountSol: Double, reason: String) {
        LlmLabStore.addApproval(LabApproval(
            id = LlmLabStore.newApprovalId(),
            kind = LabApprovalKind.SINGLE_LIVE_TRADE,
            strategyId = strategyId,
            symbol = symbol,
            amountSol = amountSol,
            reason = reason.take(200),
        ))
    }

    /** LLM-initiated transfer of lab paper SOL into the main paper wallet. */
    fun requestTransferToMainPaper(amountSol: Double, reason: String) {
        LlmLabStore.addApproval(LabApproval(
            id = LlmLabStore.newApprovalId(),
            kind = LabApprovalKind.TRANSFER_TO_MAIN_PAPER,
            strategyId = null, symbol = null,
            amountSol = max(0.0, amountSol),
            reason = reason.take(200),
        ))
    }

    fun statusLine(): String = LlmLabStore.summary() + " | " + externalOutcomeSummary6078()
}
