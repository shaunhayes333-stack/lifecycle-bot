package com.lifecyclebot.engine

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * V5.9.438 — LEARNING PERSISTENCE
 *
 * User report (Feb 2026): "absolutely every learnt edge behaviour
 * sentience llm symbolic reasoning is all meant to be persistent."
 *
 * V5.9.435/436 shipped three outcome-attribution trackers
 * (ScoreExpectancyTracker, HoldDurationTracker, ExitReasonTracker) but
 * they held their rolling windows purely in memory — a reboot wiped
 * days of edge. This layer mirrors all three to a tiny SQLite kv table.
 *
 * Design:
 *   - One row per (tracker, key) — value is a JSON array of pnlPct doubles.
 *   - saveAll() called every N records + on orderly shutdown.
 *   - loadAll() called at boot from TradeHistoryStore.init().
 *
 * Fail-open everywhere: persistence errors NEVER block trading.
 */
object LearningPersistence {

    private const val TAG = "LearningPersist"

    /** Save to disk after this many total tracker record() calls. */
    private const val SAVE_EVERY_N = 50

    private val recordCounter = AtomicInteger(0)

    @Volatile private var db: SQLiteDatabase? = null
    private var appCtx: Context? = null   // V5.9.1353 — stashed for resetAll() (FluidLearningAI needs a Context)

    // 8093 — canonical executed-entry evidence is NOT learning. It must survive
    // LearningResetSweep7781 deleting learning_kv.db. Store by immutable positionId
    // in a separately named private preferences namespace excluded from resets.
    private const val IMMUTABLE_EXECUTION_PREFS_8093 = "canonical_entry_evidence_8093"

    fun saveImmutableExecutionEvidence8093(positionId: String, payload: String): Boolean {
        if (positionId.isBlank() || payload.isBlank()) return false
        val app = appCtx ?: return false
        return try {
            OffloadedPrefs8501.of(app, IMMUTABLE_EXECUTION_PREFS_8093)
                .edit().putString(positionId, payload).commit()
        } catch (_: Throwable) { false }
    }

    fun loadImmutableExecutionEvidence8093(positionId: String): String? {
        if (positionId.isBlank()) return null
        return try {
            appCtx?.let { OffloadedPrefs8501.of(it, IMMUTABLE_EXECUTION_PREFS_8093) }
                ?.getString(positionId, null)
        } catch (_: Throwable) { null }
    }

    /** Pending attempt binding cannot replace evidence merely because its store could not be read. */
    internal fun loadImmutableExecutionEvidenceStrict9311(positionId: String): String? {
        require(positionId.isNotBlank())
        val app = checkNotNull(appCtx) { "IMMUTABLE_EXECUTION_STORE_UNAVAILABLE_9311" }
        return OffloadedPrefs8501.readStringStrict9311(
            OffloadedPrefs8501.ofStrict9311(app, IMMUTABLE_EXECUTION_PREFS_8093), positionId)
    }

    private class KvHelper(ctx: Context) :
        SQLiteOpenHelper(ctx, "learning_kv.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS kv (
                    tracker TEXT NOT NULL,
                    bucket  TEXT NOT NULL,
                    payload TEXT NOT NULL,
                    updated INTEGER NOT NULL,
                    PRIMARY KEY (tracker, bucket)
                )
            """.trimIndent())
        }
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}
    }

    /** Init DB and restore every tracker's rolling window state. */
    fun init(ctx: Context) {
        // V5.9.1036 — operator V5.9.1034b ANR triage: top main-thread offender
        // (14 ANR samples, ~3000-lesson JSON parse) was TradeLessonRecorder
        // .importState called synchronously from loadAll() during onCreate.
        // Split open-DB (synchronous, ~5-10ms — required so callers' putBlob
        // /getBlob calls work immediately) from loadAll() (background — every
        // brain consumer guards a not-yet-loaded state via try/?.let so
        // missing blobs return empty defaults until restoration completes).
        appCtx = ctx.applicationContext
        // V5.0.8086 — BotService and MainActivity both call init(). A second call opened a second
        // handle and ran a second loadAll() that re-imported disk over the session's learning.
        if (db != null) return
        try {
            db = KvHelper(ctx).writableDatabase
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "init db error: ${e.message}")
            return
        }
        GlobalScope.launch(Dispatchers.IO) {
            try {
                loadAll()
                ErrorLogger.info(TAG, "✅ Learning persistence ready — trackers restored from disk (off-main).")
            } catch (e: Throwable) {
                ErrorLogger.warn(TAG, "init loadAll error: ${e.message}")
            } finally {
                // Every restore step is individually guarded, so reaching here means each learner either
                // loaded or had its row held read-only / quarantined; saving is now safe.
                restoreComplete8086 = true
                // V5.0.9465: complete the existing off-thread startup handoff after loadAll released its DB work.
                // Mode readers never do I/O, so an earlier Mode.init must not strand a durable entry-fact book.
                try { ModeLearning.hydrate9465() } catch (_: Throwable) {}
            }
        }
    }

    /**
     * Invoked by each tracker's record(...) call. When counter crosses
     * SAVE_EVERY_N we flush all trackers to disk. Non-blocking for
     * callers beyond the occasional SQLite write (millisecond-scale).
     */
    /**
     * V5.9.999 — operator triage: ANR storm fix.
     * Pre-V5.9.999 onRecord() called saveAll() synchronously on the caller's
     * thread. Every Nth record this would:
     *   - 27 exportState() calls (JSON serialize each AI's brain state)
     *   - 27 putBlob() SQLite writes inside a transaction
     *   - Plus 6 sub-trader save(force=true) calls
     * The pipeline dump captured this taking 682 ms on the main thread alone,
     * driving the operator's 33-ANR storm + 'stopBot did not complete in 30s'
     * timeout. saveAll IS already fail-safe (try/catch + endTransaction in
     * finally) so it is safe to dispatch to a background IO coroutine. The
     * shutdownSave() path (called from BotService.stopBot) intentionally
     * still calls saveAll() directly so persistence completes before exit.
     */
    private val saveMutex = Mutex()
    fun onRecord() {
        val n = recordCounter.incrementAndGet()
        if (n % SAVE_EVERY_N == 0) {
            GlobalScope.launch(Dispatchers.IO) {
                if (saveMutex.tryLock()) {
                    try { saveAll() } catch (_: Throwable) {}
                    finally { saveMutex.unlock() }
                }
                // If a save is already in flight we just skip this tick;
                // the next Nth record will catch up. Prevents overlapping
                // SQLite transactions if onRecord fires faster than the
                // background save can finish.
            }
        }
    }

    /** Force-flush all trackers. Call on onDestroy / shutdown.
     * V5.0.4501 — main-safe source contract: never serialize/export every
     * brain on the Android UI thread. Runtime reports showed
     * TradeLessonRecorder.exportState and RegimeTransitionAI.exportState in
     * ANR stacks. If a lifecycle/UI path reaches saveAll(), redirect to a
     * bounded background save instead of blocking MainActivity/onCreate. */
    fun saveAll() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            requestSaveAllAsync("main_thread_redirect_4501")
            try { PipelineHealthCollector.labelInc("LEARNING_PERSIST_REDIRECTED_OFF_MAIN_4501") } catch (_: Throwable) {}
            try { ErrorLogger.warn(TAG, "LEARNING_PERSIST_REDIRECTED_OFF_MAIN_4501 saveAll called on main; queued IO save") } catch (_: Throwable) {}
            return
        }
        saveAllBlockingInternal()
    }

    fun requestSaveAllAsync(reason: String = "async_request") {
        GlobalScope.launch(Dispatchers.IO) {
            if (saveMutex.tryLock()) {
                try {
                    saveAllBlockingInternal()
                    try { PipelineHealthCollector.labelInc("LEARNING_PERSIST_ASYNC_SAVE_4501") } catch (_: Throwable) {}
                } catch (_: Throwable) {
                } finally { saveMutex.unlock() }
            } else {
                try { PipelineHealthCollector.labelInc("LEARNING_PERSIST_ASYNC_SAVE_SKIPPED_IN_FLIGHT_4501") } catch (_: Throwable) {}
            }
        }
    }

    private fun saveAllBlockingInternal() {
        val d = db ?: return
        // V5.0.8086 — a save before the boot restore finished exported the empty in-memory
        // learners and replaced the real brain on disk (every restart looked like a reset).
        if (!restoreComplete8086 || importAwaitingRestart8086) {
            try { PipelineHealthCollector.labelInc("LEARNING_SAVE_SKIPPED_BEFORE_RESTORE_8086") } catch (_: Throwable) {}
            return
        }
        try {
            d.beginTransaction()
            saveTracker(d, "SCORE", ScoreExpectancyTracker.exportState())
            saveTracker(d, "HOLD",  HoldDurationTracker.exportState())
            saveTracker(d, "EXIT",  ExitReasonTracker.exportState())
            // V5.9.439 — generic brain-state blobs.
            com.lifecyclebot.v3.scoring.SealedLayerTrust.let { putBlob(it.KEY, it.exportState()) }
            putBlob("FLUID_LEARNING", com.lifecyclebot.v3.scoring.FluidLearningAI.exportState())
            putBlob("SENTIENCE",      com.lifecyclebot.engine.SentienceOrchestrator.exportState())
            try { putBlob("DAMAGE_CONTROL_WINDOW", com.lifecyclebot.engine.runtime.DamageControlGate.exportState()) } catch (_: Throwable) {}  // V5.9.1357
            // V5.9.949 — persist the rest of the brain. Each was previously
            // wiped on every restart, forcing the bot to relearn from zero.
            try { putBlob("BEHAVIOR_LEARNING", com.lifecyclebot.engine.BehaviorLearning.exportState()) } catch (_: Throwable) {}
            try { putBlob("LAYER_READINESS",   com.lifecyclebot.engine.LayerReadinessRegistry.exportState()) } catch (_: Throwable) {}
            try { putBlob("CANONICAL_COUNTERS", com.lifecyclebot.engine.CanonicalLearningCounters.exportState()) } catch (_: Throwable) {}
            try { putBlob("CREATOR_HISTORY", com.lifecyclebot.network.HeliusCreatorHistory.exportState()) } catch (_: Throwable) {}
            try { putBlob("META_COGNITION",  com.lifecyclebot.v3.scoring.MetaCognitionAI.exportState()) } catch (_: Throwable) {}
            try { putBlob("AUTONOMOUS_META_POLICY", com.lifecyclebot.engine.AutonomousMetaPolicy.exportState()) } catch (_: Throwable) {}  // V5.9.1260
            try { putBlob("FORWARD_OUTCOME_MODEL", com.lifecyclebot.engine.ForwardOutcomeModel.exportState()) } catch (_: Throwable) {}  // V5.9.1261
            try { putBlob("EXPERT_TRADER_KNOWLEDGE_7813", com.lifecyclebot.engine.ExpertTraderKnowledge7813.exportState()) } catch (_: Throwable) {}
            try { putBlob("SUPER_INTELLIGENCE_CALIBRATION_7637", com.lifecyclebot.engine.SuperIntelligenceCalibration7636.exportState()) } catch (_: Throwable) {}
            try { putBlob("SUPER_POLICY_BANDIT_7644", com.lifecyclebot.engine.SuperPolicyBandit7644.exportState()) } catch (_: Throwable) {}
            try { putBlob("SUPER_CAUSAL_POLICY_7647", com.lifecyclebot.engine.SuperCausalPolicyEvaluator7647.exportState()) } catch (_: Throwable) {}
            try { putBlob("SUPER_LATENT_TRANSITIONS_7648", com.lifecyclebot.engine.SuperLatentTransitionModel7648.exportState()) } catch (_: Throwable) {}
            try { putBlob("AUTO_COMPOUND", com.lifecyclebot.engine.AutoCompoundEngine.exportState()) } catch (_: Throwable) {}  // V5.9.1481
            try { putBlob("SIGNAL_QUALITY", com.lifecyclebot.engine.SignalQualityTracker.exportState()) } catch (_: Throwable) {}  // V5.9.1271
            try { putBlob("UNIFIED_POLICY_HEAD", com.lifecyclebot.engine.UnifiedPolicyHead.exportState()) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.TokenWinMemory.save() } catch (_: Throwable) {} // V5.0.6477 off-main lifecycle flush  // V5.9.1262
            try { putBlob("STRATEGY_HYPOTHESIS", com.lifecyclebot.engine.StrategyHypothesisEngine.exportState()) } catch (_: Throwable) {}  // V5.9.1263
            try { putBlob("ASYNC_STRATEGY_LAB", com.lifecyclebot.engine.AsyncStrategyLab.exportState()) } catch (_: Throwable) {}  // V5.0.4236
            try { putBlob("SEMANTIC_PATTERN_GRAPH", com.lifecyclebot.engine.SemanticPatternGraph.exportState()) } catch (_: Throwable) {}  // V5.0.4238
            try { putBlob("COUNTERFACTUAL_REPLAY", com.lifecyclebot.engine.CounterfactualReplayEngine.exportState()) } catch (_: Throwable) {}  // V5.0.4239
            try { putBlob("RESEARCH_SCOUT", com.lifecyclebot.engine.ResearchScout.exportState()) } catch (_: Throwable) {}  // V5.0.4240
            try { putBlob("REFLECTIVE_OPTIMIZER_GEPA", com.lifecyclebot.engine.ReflectiveOptimizerGEPA.exportState()) } catch (_: Throwable) {}  // V5.0.4243
            try { putBlob("MULTIPLIER_ATTRIBUTION", com.lifecyclebot.engine.MultiplierAttributionLedger.exportState()) } catch (_: Throwable) {}  // V5.0.4272
            try { putBlob("EXIT_COST_MICROBRAIN", com.lifecyclebot.engine.ExitCostMicrobrain.exportState()) } catch (_: Throwable) {}  // V5.0.4275
            try { putBlob("CAPITAL_EFFICIENCY", com.lifecyclebot.engine.CapitalEfficiencyBrain.exportState()) } catch (_: Throwable) {}  // V5.0.4281
            try { putBlob("SOURCE_FAMILY_SCORECARD", com.lifecyclebot.engine.SourceFamilyOpportunityScorecard.exportState()) } catch (_: Throwable) {}  // V5.0.4287
            try { putBlob("RUNNER_EXIT_SHADOW_LEDGER", com.lifecyclebot.engine.RunnerExitShadowLedger.exportState()) } catch (_: Throwable) {}  // V5.0.4289
            try { putBlob("LIVE_WALLET_GROWTH_GOVERNOR", com.lifecyclebot.engine.LiveWalletGrowthGovernorReport.exportState()) } catch (_: Throwable) {}  // V5.0.4290
            try { putBlob("ULTIMATE_EDGE_ENGINE", com.lifecyclebot.engine.UltimateEdgeEngine.exportState()) } catch (_: Throwable) {}  // V5.0.4331
            // V5.9.984 — persist CollectiveIntelligenceAI counters + thresholds.
            try { putBlob("COLLECTIVE_INTEL", com.lifecyclebot.v3.scoring.CollectiveIntelligenceAI.exportState()) } catch (_: Throwable) {}
            // V5.9.985 — close DipHunterAI + SolanaArbAI amnesia.
            try { putBlob("DIP_HUNTER",     com.lifecyclebot.v3.scoring.DipHunterAI.exportState()) } catch (_: Throwable) {}
            try { putBlob("SOLANA_ARB",     com.lifecyclebot.v3.scoring.SolanaArbAI.exportState()) } catch (_: Throwable) {}

            // V5.0.4205 — Tier 2A amnesia close for live v3 scorer brains.
            // These classes had saveToJson/loadFromJson hooks but no callers,
            // while their analyze()/score() outputs now feed UnifiedScorer and
            // AICrossTalk. Persist them here so restart does not erase order
            // flow, smart-money, volatility, liquidity-cycle, or hold-time edge.
            try { putBlob("HOLD_TIME_OPTIMIZER", com.lifecyclebot.v3.scoring.HoldTimeOptimizerAI.saveToJson().toString()) } catch (_: Throwable) {}
            try { putBlob("ORDER_FLOW_IMBALANCE", com.lifecyclebot.v3.scoring.OrderFlowImbalanceAI.saveToJson().toString()) } catch (_: Throwable) {}
            try { putBlob("SMART_MONEY_DIVERGENCE", com.lifecyclebot.v3.scoring.SmartMoneyDivergenceAI.saveToJson().toString()) } catch (_: Throwable) {}
            try { putBlob("VOLATILITY_REGIME", com.lifecyclebot.v3.scoring.VolatilityRegimeAI.saveToJson().toString()) } catch (_: Throwable) {}
            try { putBlob("LIQUIDITY_CYCLE", com.lifecyclebot.v3.scoring.LiquidityCycleAI.saveToJson().toString()) } catch (_: Throwable) {}

            // V5.0.4208 — compact persistence for narrative/exit learners that
            // now influence entry/exit scoring but previously reset on restart.
            try { putBlob("MEME_NARRATIVE", com.lifecyclebot.v3.scoring.MemeNarrativeAI.exportState()) } catch (_: Throwable) {}
            try { putBlob("CULT_MOMENTUM", com.lifecyclebot.v3.scoring.CultMomentumAI.exportState()) } catch (_: Throwable) {}
            try { putBlob("SELL_OPTIMIZATION", com.lifecyclebot.v3.scoring.SellOptimizationAI.exportState()) } catch (_: Throwable) {}
            try { putBlob("REGIME_TRANSITION", com.lifecyclebot.v3.scoring.RegimeTransitionAI.exportState()) } catch (_: Throwable) {}
            try { putBlob("REFLEX_AI", com.lifecyclebot.v3.scoring.ReflexAI.exportState()) } catch (_: Throwable) {}
            try { putBlob("INSIDER_TRACKER", com.lifecyclebot.v3.scoring.InsiderTrackerAI.exportState()) } catch (_: Throwable) {}

            // V5.9.988 — final amnesia close: 5 learners (Doctrine #25)
            // SentienceHooks + NetworkSignalAutoBuyer are SAFETY-FIRST per
            // Doctrine #3.36 (paused-strategy list + daily auto-buy budget
            // must survive process restarts).
            try { putBlob("SENTIENCE_HOOKS",   com.lifecyclebot.engine.SentienceHooks.exportState()) } catch (_: Throwable) {}
            try { putBlob("NET_AUTO_BUYER",    com.lifecyclebot.perps.NetworkSignalAutoBuyer.exportState()) } catch (_: Throwable) {}
            try { putBlob("SHADOW_LEARNING",   com.lifecyclebot.engine.ShadowLearningEngine.exportState()) } catch (_: Throwable) {}
            try { putBlob("EFFICIENCY_LAYER",  com.lifecyclebot.engine.EfficiencyLayer.exportState()) } catch (_: Throwable) {}
            try { putBlob("PERPS_REPLAY",      com.lifecyclebot.perps.PerpsAutoReplayLearner.exportState()) } catch (_: Throwable) {}
            // V5.9.991 — TradeLessonRecorder causal-chain learning corpus
            try { putBlob("TRADE_LESSONS",     com.lifecyclebot.v4.meta.TradeLessonRecorder.exportState()) } catch (_: Throwable) {}
            try { putBlob("LANE_EXIT_TUNER",   com.lifecyclebot.engine.learning.LaneExitTuner.exportState()) } catch (_: Throwable) {}  // V5.9.1379
            try { putBlob("COLD_STREAK_DAMPER", com.lifecyclebot.engine.runtime.ColdStreakDamper.exportState()) } catch (_: Throwable) {}  // V5.9.1381
            // V5.0.6855 — immutable entry-lane attribution. Without this the ledger
            // died with the process and every position rebuilt after a restart
            // resolved to UNRESOLVED_OWNER_6741, which is where the operator's
            // UNKNOWN lane cohort came from.
            try { putBlob("LANE_ATTRIBUTION_6427", com.lifecyclebot.engine.truth.LaneAttributionLedger6427.exportState()) } catch (_: Throwable) {}
            // V5.9.964 — wire the 6 theatrical-persistence V3 trader lanes.
            // Pre-V5.9.964 these had save()/restore() defined and init() wired
            // so restore() ran at boot, but save() was NEVER called. Lifetime
            // milestones (10x/100x/1000x counts, lifetime PnL, learning
            // progress) accumulated in memory and died on every restart.
            // Force=true bypasses the per-trader throttle so we always flush
            // alongside the global save cadence.
            try { com.lifecyclebot.v3.scoring.MoonshotTraderAI.save(force = true) } catch (_: Throwable) {}
            try { com.lifecyclebot.v3.scoring.ShitCoinTraderAI.save(force = true) } catch (_: Throwable) {}
            try { com.lifecyclebot.v3.scoring.BlueChipTraderAI.save(force = true) } catch (_: Throwable) {}
            try { com.lifecyclebot.v3.scoring.ProjectSniperAI.save(force = true) } catch (_: Throwable) {}
            try { com.lifecyclebot.v3.scoring.ShitCoinExpress.save(force = true) } catch (_: Throwable) {}
            try { com.lifecyclebot.v3.scoring.QualityTraderAI.save(force = true) } catch (_: Throwable) {}
            d.setTransactionSuccessful()
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "saveAll error: ${e.message}")
        } finally {
            try { d.endTransaction() } catch (_: Exception) {}
        }
    }

    /** Restore every tracker from the kv table. */
    private fun loadAll() {
        val d = db ?: return
        // V5.0.8086 — one learner failing to import must not abort the rest of the restore.
        try { ScoreExpectancyTracker.importState(loadTracker(d, "SCORE")) } catch (e: Throwable) { ErrorLogger.warn(TAG, "restore SCORE: ${e.message}") }
        try { HoldDurationTracker.importState(loadTracker(d, "HOLD")) } catch (e: Throwable) { ErrorLogger.warn(TAG, "restore HOLD: ${e.message}") }
        try { ExitReasonTracker.importState(loadTracker(d, "EXIT")) } catch (e: Throwable) { ErrorLogger.warn(TAG, "restore EXIT: ${e.message}") }
        // V5.9.439 — restore every brain-state blob.
        try { com.lifecyclebot.v3.scoring.SealedLayerTrust.let { getBlob(it.KEY)?.let(it::importState) } } catch (e: Throwable) { decodeFailed8086(com.lifecyclebot.v3.scoring.SealedLayerTrust.KEY, e) }
        try { getBlob("FLUID_LEARNING")?.let { com.lifecyclebot.v3.scoring.FluidLearningAI.importState(it) } } catch (e: Throwable) { decodeFailed8086("FLUID_LEARNING", e) }
        try { getBlob("SENTIENCE")?.let      { com.lifecyclebot.engine.SentienceOrchestrator.importState(it) } } catch (e: Throwable) { decodeFailed8086("SENTIENCE", e) }
        try { getBlob("DAMAGE_CONTROL_WINDOW")?.let { com.lifecyclebot.engine.runtime.DamageControlGate.importState(it) } } catch (_: Throwable) {}  // V5.9.1357
        try { getBlob("AUTONOMOUS_META_POLICY")?.let { com.lifecyclebot.engine.AutonomousMetaPolicy.importState(it) } } catch (_: Throwable) {}  // V5.9.1260
        try { getBlob("FORWARD_OUTCOME_MODEL")?.let { com.lifecyclebot.engine.ForwardOutcomeModel.importState(it) } } catch (_: Throwable) {}  // V5.9.1261
        try { getBlob("EXPERT_TRADER_KNOWLEDGE_7813")?.let { com.lifecyclebot.engine.ExpertTraderKnowledge7813.importState(it) } } catch (_: Throwable) {}
        try { getBlob("SUPER_INTELLIGENCE_CALIBRATION_7637")?.let { com.lifecyclebot.engine.SuperIntelligenceCalibration7636.importState(it) } } catch (_: Throwable) {}
        try { getBlob("SUPER_POLICY_BANDIT_7644")?.let { com.lifecyclebot.engine.SuperPolicyBandit7644.importState(it) } } catch (_: Throwable) {}
        try { getBlob("SUPER_CAUSAL_POLICY_7647")?.let { com.lifecyclebot.engine.SuperCausalPolicyEvaluator7647.importState(it) } } catch (_: Throwable) {}
        try { getBlob("SUPER_LATENT_TRANSITIONS_7648")?.let { com.lifecyclebot.engine.SuperLatentTransitionModel7648.importState(it) } } catch (_: Throwable) {}
        try { getBlob("AUTO_COMPOUND")?.let { com.lifecyclebot.engine.AutoCompoundEngine.importState(it) } } catch (_: Throwable) {}  // V5.9.1481
        try { getBlob("SIGNAL_QUALITY")?.let { com.lifecyclebot.engine.SignalQualityTracker.importState(it) } } catch (_: Throwable) {}  // V5.9.1271
        try { getBlob("UNIFIED_POLICY_HEAD")?.let { com.lifecyclebot.engine.UnifiedPolicyHead.importState(it) } } catch (_: Throwable) {}  // V5.9.1262
        try { getBlob("STRATEGY_HYPOTHESIS")?.let { com.lifecyclebot.engine.StrategyHypothesisEngine.importState(it) } } catch (_: Throwable) {}  // V5.9.1263
        try { getBlob("ASYNC_STRATEGY_LAB")?.let { com.lifecyclebot.engine.AsyncStrategyLab.importState(it) } } catch (_: Throwable) {}  // V5.0.4236
        try { getBlob("SEMANTIC_PATTERN_GRAPH")?.let { com.lifecyclebot.engine.SemanticPatternGraph.importState(it) } } catch (_: Throwable) {}  // V5.0.4238
        try { getBlob("COUNTERFACTUAL_REPLAY")?.let { com.lifecyclebot.engine.CounterfactualReplayEngine.importState(it) } } catch (_: Throwable) {}  // V5.0.4239
        try { getBlob("RESEARCH_SCOUT")?.let { com.lifecyclebot.engine.ResearchScout.importState(it) } } catch (_: Throwable) {}  // V5.0.4240
        try { getBlob("REFLECTIVE_OPTIMIZER_GEPA")?.let { com.lifecyclebot.engine.ReflectiveOptimizerGEPA.importState(it) } } catch (_: Throwable) {}  // V5.0.4243
        try { getBlob("MULTIPLIER_ATTRIBUTION")?.let { com.lifecyclebot.engine.MultiplierAttributionLedger.importState(it) } } catch (_: Throwable) {}  // V5.0.4272
        try { getBlob("EXIT_COST_MICROBRAIN")?.let { com.lifecyclebot.engine.ExitCostMicrobrain.importState(it) } } catch (_: Throwable) {}  // V5.0.4275
        try { getBlob("CAPITAL_EFFICIENCY")?.let { com.lifecyclebot.engine.CapitalEfficiencyBrain.importState(it) } } catch (_: Throwable) {}  // V5.0.4281
        try { getBlob("SOURCE_FAMILY_SCORECARD")?.let { com.lifecyclebot.engine.SourceFamilyOpportunityScorecard.importState(it) } } catch (_: Throwable) {}  // V5.0.4287
        try { getBlob("RUNNER_EXIT_SHADOW_LEDGER")?.let { com.lifecyclebot.engine.RunnerExitShadowLedger.importState(it) } } catch (_: Throwable) {}  // V5.0.4289
        try { getBlob("LIVE_WALLET_GROWTH_GOVERNOR")?.let { com.lifecyclebot.engine.LiveWalletGrowthGovernorReport.importState(it) } } catch (_: Throwable) {}  // V5.0.4290
        try { getBlob("ULTIMATE_EDGE_ENGINE")?.let { com.lifecyclebot.engine.UltimateEdgeEngine.importState(it) } } catch (_: Throwable) {}  // V5.0.4331
        // V5.9.949 — restore the rest of the brain.
        try { getBlob("BEHAVIOR_LEARNING")?.let { com.lifecyclebot.engine.BehaviorLearning.importState(it) } } catch (_: Throwable) {}
        try { getBlob("LAYER_READINESS")?.let { com.lifecyclebot.engine.LayerReadinessRegistry.importState(it) } } catch (_: Throwable) {}
        try { getBlob("CANONICAL_COUNTERS")?.let { com.lifecyclebot.engine.CanonicalLearningCounters.importState(it) } } catch (_: Throwable) {}
        try { getBlob("CREATOR_HISTORY")?.let { com.lifecyclebot.network.HeliusCreatorHistory.importState(it) } } catch (_: Throwable) {}
        try { getBlob("META_COGNITION")?.let { com.lifecyclebot.v3.scoring.MetaCognitionAI.importState(it) } } catch (_: Throwable) {}
        try { getBlob("COLLECTIVE_INTEL")?.let { com.lifecyclebot.v3.scoring.CollectiveIntelligenceAI.importState(it) } } catch (_: Throwable) {}
        try { getBlob("DIP_HUNTER")?.let     { com.lifecyclebot.v3.scoring.DipHunterAI.importState(it) } } catch (_: Throwable) {}
        try { getBlob("SOLANA_ARB")?.let     { com.lifecyclebot.v3.scoring.SolanaArbAI.importState(it) } } catch (_: Throwable) {}

        // V5.0.4205 — restore v3 scorer-brain blobs before runtime scoring.
        try { getBlob("HOLD_TIME_OPTIMIZER")?.let { com.lifecyclebot.v3.scoring.HoldTimeOptimizerAI.loadFromJson(JSONObject(it)) } } catch (_: Throwable) {}
        try { getBlob("ORDER_FLOW_IMBALANCE")?.let { com.lifecyclebot.v3.scoring.OrderFlowImbalanceAI.loadFromJson(JSONObject(it)) } } catch (_: Throwable) {}
        try { getBlob("SMART_MONEY_DIVERGENCE")?.let { com.lifecyclebot.v3.scoring.SmartMoneyDivergenceAI.loadFromJson(JSONObject(it)) } } catch (_: Throwable) {}
        try { getBlob("VOLATILITY_REGIME")?.let { com.lifecyclebot.v3.scoring.VolatilityRegimeAI.loadFromJson(JSONObject(it)) } } catch (_: Throwable) {}
        try { getBlob("LIQUIDITY_CYCLE")?.let { com.lifecyclebot.v3.scoring.LiquidityCycleAI.loadFromJson(JSONObject(it)) } } catch (_: Throwable) {}

        // V5.0.4208 — restore narrative/exit learner state.
        try { getBlob("MEME_NARRATIVE")?.let { com.lifecyclebot.v3.scoring.MemeNarrativeAI.importState(it) } } catch (_: Throwable) {}
        try { getBlob("CULT_MOMENTUM")?.let { com.lifecyclebot.v3.scoring.CultMomentumAI.importState(it) } } catch (_: Throwable) {}
        try { getBlob("SELL_OPTIMIZATION")?.let { com.lifecyclebot.v3.scoring.SellOptimizationAI.importState(it) } } catch (_: Throwable) {}
        try { getBlob("REGIME_TRANSITION")?.let { com.lifecyclebot.v3.scoring.RegimeTransitionAI.importState(it) } } catch (_: Throwable) {}
        try { getBlob("REFLEX_AI")?.let { com.lifecyclebot.v3.scoring.ReflexAI.importState(it) } } catch (_: Throwable) {}
        try { getBlob("INSIDER_TRACKER")?.let { com.lifecyclebot.v3.scoring.InsiderTrackerAI.importState(it) } } catch (_: Throwable) {}

        // V5.9.988 — SAFETY-FIRST restore order (Doctrine #3.36):
        // Pause list + daily auto-buy budget restored BEFORE other learners
        // so any start-time decision path sees the prior-process safety state.
        try { getBlob("SENTIENCE_HOOKS")?.let  { com.lifecyclebot.engine.SentienceHooks.importState(it) } } catch (_: Throwable) {}
        try { getBlob("NET_AUTO_BUYER")?.let   { com.lifecyclebot.perps.NetworkSignalAutoBuyer.importState(it) } } catch (_: Throwable) {}
        try { getBlob("SHADOW_LEARNING")?.let  { com.lifecyclebot.engine.ShadowLearningEngine.importState(it) } } catch (_: Throwable) {}
        try { getBlob("EFFICIENCY_LAYER")?.let { com.lifecyclebot.engine.EfficiencyLayer.importState(it) } } catch (_: Throwable) {}
        try { getBlob("PERPS_REPLAY")?.let     { com.lifecyclebot.perps.PerpsAutoReplayLearner.importState(it) } } catch (_: Throwable) {}
        // V5.9.991 — TradeLessonRecorder causal-chain learning corpus
        try { getBlob("TRADE_LESSONS")?.let    { com.lifecyclebot.v4.meta.TradeLessonRecorder.importState(it) } } catch (_: Throwable) {}
        try { getBlob("LANE_EXIT_TUNER")?.let  { com.lifecyclebot.engine.learning.LaneExitTuner.importState(it) } } catch (_: Throwable) {}  // V5.9.1379
        try { getBlob("COLD_STREAK_DAMPER")?.let { com.lifecyclebot.engine.runtime.ColdStreakDamper.importState(it) } } catch (_: Throwable) {}  // V5.9.1381
        // V5.0.6855 — restore entry-lane attribution. Import is putIfAbsent, so a
        // first-hand attribution made this run always wins over the restored blob
        // and the ledger's immutability contract survives the round trip; that also
        // means it is safe regardless of whether this restore lands before or after
        // the startup position replay.
        try { getBlob("LANE_ATTRIBUTION_6427")?.let { com.lifecyclebot.engine.truth.LaneAttributionLedger6427.importState(it) } } catch (_: Throwable) {}
    }

    // ═════════════════════════════════════════════════════════════════
    // V5.9.439 — GENERIC BRAIN-STATE KV API
    //   Any object can mirror its in-memory state to disk by providing
    //   a JSON string via exportState()/importState() and piggy-backing
    //   on this shared kv table instead of its own SQLiteOpenHelper.
    //   Used for FluidLearningAI meme counters + SentienceOrchestrator
    //   reflection log so the full brain survives reboots.
    // ═════════════════════════════════════════════════════════════════

    /** V5.0.7930 — true once the store is open; a load before then reads nothing, it does not mean "empty". */
    fun ready(): Boolean = db != null

    /** V5.9.1321 — public KV save (delegates to internal blob put). */
    fun save(key: String, json: String) = putBlob(key, json)

    /** V5.9.1321 — public KV load (delegates to internal blob get). */
    fun load(key: String): String? = getBlob(key)

    /** Capture inside the same DB transaction as periodic saves; never commit an older detached lesson snapshot. */
    fun checkpointTradeLesson8492(lessonId: String): Boolean {
        val d = db ?: return false
        if (!restoreComplete8086 || importAwaitingRestart8086 || lessonId.isBlank() ||
            Looper.getMainLooper()?.thread == Thread.currentThread() || d.inTransaction()) return false
        return try {
            d.beginTransaction()
            try {
                if (writeRefused8086("TRADE_LESSONS")) false else {
                    val json = com.lifecyclebot.v4.meta.TradeLessonRecorder.exportState()
                    val rows = org.json.JSONObject(json).optJSONArray("lessons")
                    if (rows == null || (0 until rows.length()).none { rows.optJSONObject(it)?.optString("id") == lessonId }) false
                    else {
                        writeRow8086(d, "TRADE_LESSONS", json, System.currentTimeMillis())
                        d.setTransactionSuccessful()
                        true
                    }
                }
            } finally { d.endTransaction() }
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "V4 lesson checkpoint retry: ${e.javaClass.simpleName}")
            false
        }
    }

    enum class Commit8090 { COMMITTED, ALREADY_COMMITTED, RETRY }

    /**
     * V5.0.8818 — is [receipt] already durable? The same indexed read [commitOnce8090] starts with, without a transaction or
     * a write; false when the store is closed, on the main thread, or the read fails (the caller then commits as before).
     */
    fun receiptCommitted8818(receipt: String): Boolean {
        val d = db ?: return false
        if (Looper.getMainLooper()?.thread == Thread.currentThread()) return false
        return try { d.rawQuery("SELECT 1 FROM kv WHERE tracker = 'BLOB' AND bucket = ?", arrayOf(receipt)).use { it.moveToFirst() } } catch (_: Exception) { false }
    }

    /** A terminal reward and its receipt commit together. Never acknowledge an async or failed write. */
    fun commitOnce8090(receipt: String, blobs: Map<String, CharSequence>): Commit8090 {
        val d = db ?: return Commit8090.RETRY
        if (Looper.getMainLooper()?.thread == Thread.currentThread() || d.inTransaction()) return Commit8090.RETRY
        var result = Commit8090.RETRY
        try {
            d.beginTransaction()
            try {
                val exists = d.rawQuery("SELECT 1 FROM kv WHERE tracker = 'BLOB' AND bucket = ?", arrayOf(receipt)).use { it.moveToFirst() }
                if (exists) result = Commit8090.ALREADY_COMMITTED
                else if (!writeRefused8086(receipt) && blobs.keys.none { writeRefused8086(it) }) {
                    val now = System.currentTimeMillis()
                    for ((key, value) in blobs) writeRow8086(d, key, value, now)
                    writeRow8086(d, receipt, "{\"committed\":true}", now)
                    result = Commit8090.COMMITTED
                }
                if (result != Commit8090.RETRY) d.setTransactionSuccessful()
            } finally { d.endTransaction() }
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "terminal reward commit failed: ${e.javaClass.simpleName}")
            return Commit8090.RETRY
        }
        return result
    }

    /** Paired learning books and revision receipts must survive or roll back together. */
    /** Synchronous all-or-nothing checkpoint for ordered writers. Never queues a stale snapshot behind a newer one. */
    fun saveTogetherVerified8386(blobs: Map<String, CharSequence>): Boolean {
        val d = db ?: return false
        if (Looper.getMainLooper()?.thread == Thread.currentThread() || d.inTransaction()) return false  // V5.0.8418 test seam: null-safe (JVM has no main looper), same as Commit8090 above
        return try {
            d.beginTransaction()
            try {
                if (blobs.keys.any { writeRefused8086(it) }) false else {
                    val now = System.currentTimeMillis()
                    blobs.forEach { (name, json) -> writeRow8086(d, name, json, now) }
                    d.setTransactionSuccessful(); true
                }
            } finally { d.endTransaction() }
        } catch (e: Exception) { ErrorLogger.warn(TAG, "ordered checkpoint retry: ${e.message}"); false }
          catch (oom: OutOfMemoryError) { ErrorLogger.warn(TAG, "ordered checkpoint OOM retry: ${oom.message}"); false }
    }

    /** V5.0.9669 — produce, write and release one blob at a time inside a single atomic transaction to halve/third peak heap. */
    internal fun saveTogetherLazy9669(keys: List<String>, produce: (String) -> String?): Boolean {
        val d = db ?: return false
        if (Looper.getMainLooper()?.thread == Thread.currentThread() || d.inTransaction()) return false
        return try {
            d.beginTransaction()
            try {
                if (keys.any { writeRefused8086(it) }) false else {
                    val now = System.currentTimeMillis()
                    for (name in keys) {
                        val json = produce(name) ?: continue
                        writeRow8086(d, name, json, now)
                    }
                    d.setTransactionSuccessful(); true
                }
            } finally { d.endTransaction() }
        } catch (e: Exception) { ErrorLogger.warn(TAG, "lazy checkpoint retry: ${e.message}"); false }
          catch (oom: OutOfMemoryError) { ErrorLogger.warn(TAG, "lazy checkpoint OOM retry: ${oom.message}"); false }
    }

    fun saveTogether8076(blobs: Map<String, String>) {
        val d = db ?: return
        if (Looper.getMainLooper().thread == Thread.currentThread()) {
            GlobalScope.launch(Dispatchers.IO) { saveTogether8076(blobs) }
            return
        }
        try {
            d.beginTransaction()
            try {
                val now = System.currentTimeMillis()
                // V5.0.8086 — a pair is all-or-nothing: if either half is held unread, write neither.
                if (blobs.keys.any { writeRefused8086(it) }) return
                for ((name, json) in blobs) writeRow8086(d, name, json, now)
                d.setTransactionSuccessful()
            } finally { d.endTransaction() }
        } catch (e: Exception) { ErrorLogger.warn(TAG, "paired learning checkpoint failed: ${e.message}") }
    }

    /**
     * Concurrent admissions can reach SQLite in the reverse order of capture. Drain the newest
     * immutable image under the database writer lock. No model lock is acquired from SQLite.
     * Only an outermost successful commit can release the exact image it wrote.
     */
    internal fun saveLatest9497(name: String, pending: java.util.concurrent.atomic.AtomicReference<String?>) {
        val d = db ?: return
        if (pending.get() == null || writeRefused8086(name)) return
        val own = !d.inTransaction()
        if (own && Looper.getMainLooper()?.thread == Thread.currentThread()) {
            GlobalScope.launch(Dispatchers.IO) { saveLatest9497(name, pending) }
            return
        }
        try {
            if (own) d.beginTransaction()
            val saved = try {
                val image = pending.get()
                if (image != null && !writeRefused8086(name)) {
                    writeRow8086(d, name, image, System.currentTimeMillis())
                    if (own) d.setTransactionSuccessful()
                    image
                } else null
            } finally { if (own) d.endTransaction() }
            if (own && saved != null) pending.compareAndSet(saved, null)
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "saveLatest9497($name) error: ${e.message}")
        }
    }

    private fun putBlob(name: String, json: String) {
        val d = db ?: return
        if (Looper.getMainLooper().thread == Thread.currentThread() && !d.inTransaction()) {
            GlobalScope.launch(Dispatchers.IO) { putBlob(name, json) }
            try { PipelineHealthCollector.labelInc("LEARNING_PERSISTENCE_PUTBLOB_OFFMAIN") } catch (_: Throwable) {}
            return
        }
        if (writeRefused8086(name)) return
        val own = !d.inTransaction()
        try {
            if (own) d.beginTransaction()
            try {
                writeRow8086(d, name, json, System.currentTimeMillis())
                if (own) d.setTransactionSuccessful()
            } finally { if (own) d.endTransaction() }
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "putBlob($name) error: ${e.message}")
        }
    }

    // ── V5.0.8086 — learning that survives restarts ──
    //
    // Android reads a row through a 2 MB CursorWindow. The Cortex ledgers, lane books and pending
    // labels outgrow that, the read threw, getBlob() answered null, the learner started empty and
    // its next save replaced the real book with the empty one. A row is now written in bounded
    // parts and read back in bounded slices (old oversized rows included, via substr), and a key
    // whose read failed this session is never overwritten until it has been read.

    private const val ROW_CHARS_8086 = 256_000
    private const val BYTES_BOUND_CHARS_9720 = 8_000
    private const val PART_PREFIX_8086 = "@@PARTS_8086:"
    @Volatile private var restoreComplete8086 = false
    private val unreadable8086 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val readFailAtMs8086 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val READ_RETRY_GAP_MS_8086 = 60_000L

    @Volatile private var importAwaitingRestart8086 = false

    /**
     * V5.0.8086 — the whole learning store (Cortex ledgers, lane books, pending labels, every brain
     * blob and tracker) for the uninstall-safe backup. The old backup carried four small JSON files
     * and none of this, so a reinstall always started the Cortex from zero.
     */
    fun exportRows8086(): JSONArray? {
        val d = db ?: return null
        val out = JSONArray()
        val keys = ArrayList<Pair<String, String>>()
        d.rawQuery("SELECT tracker, bucket FROM kv", null).use { c -> while (c.moveToNext()) keys.add(c.getString(0) to c.getString(1)) }
        for ((t, b) in keys) {
            if (b.endsWith("#corrupt_8086")) continue
            val payload = readSliced8086(d, t, b) ?: continue
            out.put(JSONArray().put(t).put(b).put(payload))
        }
        return out
    }

    /** Replaces the learning store from a backup; in-memory learners may not save until the app restarts. */
    fun importRows8086(rows: JSONArray): Int {
        val d = db ?: return 0
        var n = 0
        d.beginTransaction()
        try {
            d.execSQL("DELETE FROM kv")
            val now = System.currentTimeMillis()
            for (i in 0 until rows.length()) {
                val r = rows.optJSONArray(i) ?: continue
                val t = r.optString(0); val b = r.optString(1); val p = r.optString(2)
                if (t.isBlank() || b.isBlank()) continue
                if (t == "BLOB" && !p.startsWith(PART_PREFIX_8086)) writeRow8086(d, b, p, now)
                else d.execSQL("INSERT OR REPLACE INTO kv (tracker, bucket, payload, updated) VALUES (?,?,?,?)", arrayOf(t, b, p, now))
                n++
            }
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
        importAwaitingRestart8086 = true
        unreadable8086.clear()
        try { PipelineHealthCollector.labelInc("LEARNING_STORE_IMPORTED_8086") } catch (_: Throwable) {}
        return n
    }

    /** True once the boot restore has run; saves before then would replace disk with empty state. */
    fun restoreComplete8086(): Boolean = restoreComplete8086

    /** V5.0.9465: new entry-fact consumers cannot mix imported disk state with a pre-restart resident book. */
    fun currentStoreReady9465(): Boolean = db != null && restoreComplete8086 && !importAwaitingRestart8086

    /** A key that failed to read stays read-only until a read succeeds. */
    fun readFailed8086(name: String): Boolean = name in unreadable8086

    private fun writeRefused8086(name: String): Boolean {
        if (importAwaitingRestart8086) {
            try { PipelineHealthCollector.labelInc("LEARNING_WRITE_HELD_IMPORT_AWAITING_RESTART_8086") } catch (_: Throwable) {}
            return true
        }
        if (name !in unreadable8086) return false
        try { PipelineHealthCollector.labelInc("LEARNING_OVERWRITE_REFUSED_UNREAD_8086") } catch (_: Throwable) {}
        return true
    }

    /**
     * A learner whose stored state would not decode: keep the bytes under a quarantine key for
     * forensics, then let it save again (the original row is not silently replaced first).
     */
    fun decodeFailed8086(name: String, e: Throwable) {
        val d = db ?: return
        try {
            d.execSQL("INSERT OR REPLACE INTO kv (tracker, bucket, payload, updated) SELECT tracker, bucket || '#corrupt_8086', payload, updated FROM kv WHERE tracker IN ('BLOB','BLOBPART') AND (bucket = ? OR bucket LIKE ?)", arrayOf(name, "$name#p%"))
            try { PipelineHealthCollector.labelInc("LEARNING_DECODE_FAILED_QUARANTINED_8086") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "LEARNING_DECODE_FAILED_8086 $name kept as $name#corrupt_8086: ${e.message}")
        } catch (q: Throwable) {
            unreadable8086.add(name)
            ErrorLogger.warn(TAG, "LEARNING_DECODE_FAILED_8086 $name could not be quarantined; key held read-only: ${q.message}")
        }
    }

    /**
     * V5.0.8324 — the quarantined copy of [name] that [decodeFailed8086] kept (`name#corrupt_8086`, its parts
     * `name#p<i>#corrupt_8086`): a learner restores from it instead of starting over. Null when there is none.
     */
    fun loadQuarantined8324(name: String): String? {
        val d = db ?: return null
        return try {
            val head = readSliced8086(d, "BLOB", "$name#corrupt_8086") ?: return null
            if (!head.startsWith(PART_PREFIX_8086)) head else {
                val n = head.removePrefix(PART_PREFIX_8086).toInt()
                val sb = StringBuilder()
                for (i in 0 until n) sb.append(readSliced8086(d, "BLOBPART", "$name#p$i#corrupt_8086") ?: return null)
                sb.toString()
            }
        } catch (_: Throwable) { null }
    }

    /** One logical row. Large payloads go to BLOBPART rows `name#p<i>`; the BLOB row holds the part count. */
    private fun writeRow8086(d: SQLiteDatabase, name: String, body9729: CharSequence, now: Long) {
        // V5.0.9729 — a text held outside the heap goes to the store piece by piece and is never one String
        if (body9729 is com.lifecyclebot.engine.truth.NativeText9729 && body9729.utf8Length() > ROW_CHARS_8086) return writeNativeRow9729(d, name, body9729, now)
        val json = body9729.toString()
        // V5.0.9669 — read the prior part count from the single BLOB header (O(1)) instead of scanning all
        // BLOBPART rows with LIKE on every write; only fall back to LIKE when the prior header isn't a part count.
        val prevParts: Int? = priorParts9729(d, name)
        // V5.0.9029 §ONE_PIECE_AT_A_TIME — each piece is cut, written and dropped one at a time.
        val parts = if (json.length <= ROW_CHARS_8086) 0 else {
            // V5.0.9720 §SQLITE_KEEPS_BOUND_TEXT — Android's connection keeps the arguments of its last 20 statements (its operation
            // log); a String stays alive there, a byte[] is replaced by an empty one. The 24 Dec 13:52 heap map (5.0.9719) traced
            // 6.3 MB to 26 of these 256 KB pieces. Bound as UTF-8 bytes and cast back, the stored row is the same text.
            val insSql = "INSERT OR REPLACE INTO kv (tracker, bucket, payload, updated) VALUES ('BLOBPART',?,CAST(? AS TEXT),?)"
            val ins = try { d.compileStatement(insSql) } catch (_: Throwable) { null }
            if (ins != null) {
                try {
                    eachPiece9029(json) { i, piece ->
                        ins.clearBindings()
                        ins.bindString(1, "$name#p$i")
                        ins.bindBlob(2, piece.toByteArray(Charsets.UTF_8))
                        ins.bindLong(3, now)
                        check(ins.executeInsert() != -1L) { "BLOBPART insert failed" }
                    }
                } finally { ins.close() }
            } else {
                eachPiece9029(json) { i, piece ->
                    d.execSQL(insSql, arrayOf<Any>("$name#p$i", piece.toByteArray(Charsets.UTF_8), now))
                }
            }
        }
        if (parts == 0 && json.length > BYTES_BOUND_CHARS_9720) d.execSQL(   // V5.0.9720 — a large single row, bound as its pieces are
            "INSERT OR REPLACE INTO kv (tracker, bucket, payload, updated) VALUES ('BLOB',?,CAST(? AS TEXT),?)",
            arrayOf<Any>(name, json.toByteArray(Charsets.UTF_8), now),
        ) else d.execSQL(
            "INSERT OR REPLACE INTO kv (tracker, bucket, payload, updated) VALUES ('BLOB',?,?,?)",
            arrayOf(name, if (parts == 0) json else "$PART_PREFIX_8086$parts", now),
        )
        pruneParts9729(d, name, prevParts, parts)
    }

    /** Bounded pieces that never split a surrogate pair (a lone half would not survive UTF-8). */
    internal fun splitRow8086(json: String, max: Int = ROW_CHARS_8086): List<String> {
        val out = ArrayList<String>()
        eachPiece9029(json, max) { _, piece -> out.add(piece) }
        return out
    }

    /** V5.0.9729 — [writeRow8086] for a text outside the heap: the same rows, through one reused piece buffer. */
    private fun writeNativeRow9729(d: SQLiteDatabase, name: String, text: com.lifecyclebot.engine.truth.NativeText9729, now: Long) {
        val prevParts = priorParts9729(d, name)
        val ins = d.compileStatement("INSERT OR REPLACE INTO kv (tracker, bucket, payload, updated) VALUES ('BLOBPART',?,CAST(? AS TEXT),?)")
        val parts = try {
            text.pieces(ROW_CHARS_8086) { i, piece ->
                ins.clearBindings()
                ins.bindString(1, "$name#p$i")
                ins.bindBlob(2, piece)   // copied by SQLite when it runs, before the buffer is filled again
                ins.bindLong(3, now)
                check(ins.executeInsert() != -1L) { "BLOBPART insert failed" }
            }
        } finally { ins.close() }
        d.execSQL("INSERT OR REPLACE INTO kv (tracker, bucket, payload, updated) VALUES ('BLOB',?,?,?)", arrayOf<Any>(name, "$PART_PREFIX_8086$parts", now))
        pruneParts9729(d, name, prevParts, parts)
    }

    /** How many parts the stored row has: 0 = one plain row or none, null = its header does not say. */
    private fun priorParts9729(d: SQLiteDatabase, name: String): Int? =
        d.rawQuery(
            "SELECT payload FROM kv WHERE tracker = 'BLOB' AND bucket = ? AND payload LIKE ?",
            arrayOf(name, "$PART_PREFIX_8086%"),
        ).use { c ->
            if (c.moveToNext()) c.getString(0)?.removePrefix(PART_PREFIX_8086)?.toIntOrNull() else 0
        }

    private fun pruneParts9729(d: SQLiteDatabase, name: String, prevParts: Int?, parts: Int) {
        // Parts beyond the new count belong to an older, longer version.
        if (prevParts != null) {
            if (prevParts > parts) {
                val delSql = "DELETE FROM kv WHERE tracker = 'BLOBPART' AND bucket = ?"
                val del = try { d.compileStatement(delSql) } catch (_: Throwable) { null }
                if (del != null) {
                    try {
                        for (idx in parts until prevParts) {
                            del.clearBindings()
                            del.bindString(1, "$name#p$idx")
                            del.executeUpdateDelete()
                        }
                    } finally { del.close() }
                } else {
                    for (idx in parts until prevParts) d.execSQL(delSql, arrayOf("$name#p$idx"))
                }
            }
        } else {
            d.rawQuery("SELECT bucket FROM kv WHERE tracker = 'BLOBPART' AND bucket LIKE ?", arrayOf("$name#p%")).use { c ->
                val stale = ArrayList<String>()
                while (c.moveToNext()) {
                    val b = c.getString(0)
                    val idx = b.substringAfterLast("#p").toIntOrNull() ?: continue
                    if (b.substringBeforeLast("#p") == name && idx >= parts) stale.add(b)
                }
                for (b in stale) d.execSQL("DELETE FROM kv WHERE tracker = 'BLOBPART' AND bucket = ?", arrayOf(b))
            }
        }
    }

    /** V5.0.9029 — [splitRow8086]'s pieces handed to [use] one at a time, in order; returns how many. */
    internal fun eachPiece9029(json: String, max: Int = ROW_CHARS_8086, use: (Int, String) -> Unit): Int {
        var i = 0; var n = 0
        while (i < json.length) {
            var end = minOf(json.length, i + max)
            if (end < json.length && Character.isHighSurrogate(json[end - 1])) end--
            use(n, json.substring(i, end))
            i = end; n++
        }
        return n
    }

    /** Reads a row in slices so no single cursor row exceeds the CursorWindow. */
    private fun readSliced8086(d: SQLiteDatabase, tracker: String, bucket: String): String? {
        val len = d.rawQuery("SELECT length(payload) FROM kv WHERE tracker = ? AND bucket = ?", arrayOf(tracker, bucket)).use { c ->
            if (c.moveToNext()) c.getLong(0) else return null
        }
        if (len <= ROW_CHARS_8086) {
            d.rawQuery("SELECT payload FROM kv WHERE tracker = ? AND bucket = ?", arrayOf(tracker, bucket)).use { c ->
                return if (c.moveToNext()) c.getString(0) else null
            }
        }
        val sb = StringBuilder(len.toInt())
        var start = 1L
        while (start <= len) {
            d.rawQuery("SELECT substr(payload, ?, ?) FROM kv WHERE tracker = ? AND bucket = ?",
                arrayOf(start.toString(), ROW_CHARS_8086.toString(), tracker, bucket)).use { c ->
                if (!c.moveToNext()) return null
                sb.append(c.getString(0))
            }
            start += ROW_CHARS_8086
        }
        try { PipelineHealthCollector.labelInc("LEARNING_OVERSIZE_ROW_READ_SLICED_8086") } catch (_: Throwable) {}
        return sb.toString()
    }

    // V5.0.8440 — the largest persisted states, by the characters read back. 8439: heap 506/512 MB with 352 MB the memory census
    // could not attribute, and it appears in the first three minutes of a boot (8438: 264 MB at 204 s) — the restore. A
    // learner's in-memory graph is several times its JSON, so the biggest blobs name the heaviest restores.
    private val blobChars8440 = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun noteBlobSize8440(name: String, chars: Int) {
        if (blobChars8440.size >= 256 && !blobChars8440.containsKey(name)) return
        blobChars8440.merge(name, chars) { a, b -> maxOf(a, b) }
    }

    /** V5.0.8440 — "name:KB,..." the largest blobs read this process (UTF-16 in memory: about 2 bytes per character). */
    fun largestBlobs8440(n: Int = 8): String =
        blobChars8440.entries.sortedByDescending { it.value }.take(n).joinToString(",") { "${it.key}:${it.value / 1024}Kc" }.ifBlank { "-" }

    /** V5.0.8440 — total characters across every blob read this process. */
    fun blobCharsTotal8440(): Long = blobChars8440.values.sumOf { it.toLong() }

    private fun getBlob(name: String): String? {
        val d = db ?: return null
        // A held key is retried at most once a minute, never on every hot-path ensureLoaded().
        if (name in unreadable8086 && System.currentTimeMillis() - (readFailAtMs8086[name] ?: 0L) < READ_RETRY_GAP_MS_8086) return null
        try {
            val head = readSliced8086(d, "BLOB", name) ?: run { unreadable8086.remove(name); return null }
            val out = if (!head.startsWith(PART_PREFIX_8086)) head else {
                val n = head.removePrefix(PART_PREFIX_8086).toInt()
                val sb = StringBuilder()
                for (i in 0 until n) sb.append(readSliced8086(d, "BLOBPART", "$name#p$i") ?: throw IllegalStateException("missing part $i/$n"))
                sb.toString()
            }
            unreadable8086.remove(name)
            noteBlobSize8440(name, out.length)
            return out
        } catch (e: Throwable) {
            // Unreadable is not absent: hold the key read-only so the empty fallback cannot replace it.
            unreadable8086.add(name)
            readFailAtMs8086[name] = System.currentTimeMillis()
            try { PipelineHealthCollector.labelInc("LEARNING_READ_FAILED_HELD_8086") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "getBlob($name) error — key held read-only: ${e.message}")
        }
        return null
    }

    private fun saveTracker(d: SQLiteDatabase, tracker: String, state: Map<String, List<Double>>) {
        // Clear tracker's rows then insert all buckets. Single TX = atomic.
        d.execSQL("DELETE FROM kv WHERE tracker = ?", arrayOf(tracker))
        val now = System.currentTimeMillis()
        state.forEach { (bucket, pnls) ->
            val payload = JSONArray()
            pnls.forEach { payload.put(it) }
            d.execSQL(
                "INSERT OR REPLACE INTO kv (tracker, bucket, payload, updated) VALUES (?,?,?,?)",
                arrayOf(tracker, bucket, payload.toString(), now),
            )
        }
    }

    private fun loadTracker(d: SQLiteDatabase, tracker: String): Map<String, List<Double>> {
        val out = mutableMapOf<String, List<Double>>()
        try {
            d.rawQuery("SELECT bucket, payload FROM kv WHERE tracker = ?", arrayOf(tracker)).use { c ->
                while (c.moveToNext()) {
                    val bucket = c.getString(0)
                    val payload = c.getString(1)
                    val arr = JSONArray(payload)
                    val pnls = ArrayList<Double>(arr.length())
                    for (i in 0 until arr.length()) pnls.add(arr.getDouble(i))
                    out[bucket] = pnls
                }
            }
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "loadTracker($tracker) error: ${e.message}")
        }
        return out
    }

    /**
     * V5.9.1353 — TRUE RESET ALL LEARNING (single source of truth).
     *
     * ROOT-CAUSE FIX: "Reset Learning" only called FluidLearningAI.resetAllLearning()
     * + BehaviorAI.reset() — leaving the canonical counters (1755), the outcome bus,
     * the layer-readiness registry (n=1200 layers), and ~25 other persisted stores
     * untouched on disk. On next boot loadAll() reloaded them all, so the totals
     * came straight back and new trades stacked on top ("double counting").
     *
     * This wipes BOTH halves so they can never drift again:
     *   (1) the entire kv table on disk (every blob + tracker), and
     *   (2) the in-memory state of every store that saveAll() persists.
     * The store list below MIRRORS saveAll() exactly — keep them in lockstep.
     */
    fun resetAll() {
        // ── (1) wipe disk so a reboot can't resurrect old totals ──
        try {
            db?.execSQL("DELETE FROM kv")
            unreadable8086.clear()
            ErrorLogger.info(TAG, "🧹 resetAll: kv table cleared")
        } catch (e: Exception) { ErrorLogger.warn(TAG, "resetAll db wipe error: ${e.message}") }

        // ── (2) zero every in-memory store (mirrors saveAll order) ──
        fun z(name: String, block: () -> Unit) { try { block() } catch (e: Throwable) { ErrorLogger.warn(TAG, "resetAll $name: ${e.message}") } }
        z("SCORE") { ScoreExpectancyTracker.reset() }
        z("HOLD")  { HoldDurationTracker.reset() }
        z("EXIT")  { ExitReasonTracker.reset() }
        z("FLUID") { com.lifecyclebot.v3.scoring.FluidLearningAI.resetAllLearning(appCtx ?: return@z) }
        z("BEHAVIOR_LEARNING") { com.lifecyclebot.engine.BehaviorLearning.clear() }
        z("LAYER_READINESS")   { com.lifecyclebot.engine.LayerReadinessRegistry.reset() }
        z("CANONICAL_COUNTERS"){ com.lifecyclebot.engine.CanonicalLearningCounters.reset() }
        z("CANONICAL_BUS")     { com.lifecyclebot.engine.CanonicalOutcomeBus.reset() }
        z("META_COGNITION")    { com.lifecyclebot.v3.scoring.MetaCognitionAI.reset() }
        z("AUTONOMOUS_META")   { com.lifecyclebot.engine.AutonomousMetaPolicy.reset() }
        z("FORWARD_OUTCOME")   { com.lifecyclebot.engine.ForwardOutcomeModel.reset() }
        z("EXPERT_TRADER_KNOWLEDGE_7813"){ com.lifecyclebot.engine.ExpertTraderKnowledge7813.reset() }
        z("ORACLE_EDGE_PROOF") { com.lifecyclebot.engine.truth.OracleEdgeProof7263.resetAllLearning7535() }
        z("UNIFIED_POLICY")    { com.lifecyclebot.engine.UnifiedPolicyHead.resetAllLearning7535() }
        z("SIGNAL_QUALITY")    { com.lifecyclebot.engine.SignalQualityTracker.reset() }
        z("STRATEGY_HYPOTHESIS"){ com.lifecyclebot.engine.StrategyHypothesisEngine.reset() }
        z("ASYNC_STRATEGY_LAB"){ com.lifecyclebot.engine.AsyncStrategyLab.reset() }
        z("SEMANTIC_PATTERN_GRAPH"){ com.lifecyclebot.engine.SemanticPatternGraph.reset() }
        z("COUNTERFACTUAL_REPLAY"){ com.lifecyclebot.engine.CounterfactualReplayEngine.reset() }
        z("RESEARCH_SCOUT"){ com.lifecyclebot.engine.ResearchScout.reset() }
        z("REFLECTIVE_OPTIMIZER_GEPA"){ com.lifecyclebot.engine.ReflectiveOptimizerGEPA.reset() }
        z("MULTIPLIER_ATTRIBUTION"){ com.lifecyclebot.engine.MultiplierAttributionLedger.reset() }
        z("EXIT_COST_MICROBRAIN"){ com.lifecyclebot.engine.ExitCostMicrobrain.reset() }
        z("RUNNER_RETENTION_OPTIMIZER"){ com.lifecyclebot.engine.RunnerRetentionOptimizer.reset() }
        z("CAPITAL_EFFICIENCY"){ com.lifecyclebot.engine.CapitalEfficiencyBrain.reset() }
        z("SOURCE_FAMILY_SCORECARD"){ com.lifecyclebot.engine.SourceFamilyOpportunityScorecard.reset() }
        z("ULTIMATE_EDGE_ENGINE"){ com.lifecyclebot.engine.UltimateEdgeEngine.reset() }
        z("RUNNER_EXIT_SHADOW_LEDGER"){ com.lifecyclebot.engine.RunnerExitShadowLedger.reset() }
        z("LIVE_WALLET_GROWTH_GOVERNOR"){ com.lifecyclebot.engine.LiveWalletGrowthGovernorReport.reset() }
        z("COLLECTIVE_INTEL")  { com.lifecyclebot.v3.scoring.CollectiveIntelligenceAI.reset() }
        // V5.0.7535 — admission-affecting oracle proof + UnifiedPolicy have
        // explicit resets above; neither may retain authority after this action.
        ErrorLogger.info(TAG, "✅ resetAll: all learning stores zeroed (disk + memory)")
    }

}

/**
 * V5.0.8086 — learner files are replaced, never truncated in place: a kill mid-write used to leave
 * a half file that the next boot read as the whole brain.
 */
fun java.io.File.writeTextAtomic8086(text: String) {
    val tmp = java.io.File(parentFile, "$name.tmp8086")
    tmp.writeText(text)
    if (!tmp.renameTo(this)) { delete(); if (!tmp.renameTo(this)) { writeText(text); tmp.delete() } }
}
