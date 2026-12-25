package com.lifecyclebot.engine.truth

import android.content.Context
import com.lifecyclebot.engine.ErrorLogger

/**
 * V5.0.7781 — RESET ALL LEARNING actually goes back to zero.
 *
 * Operator: "ive reset learning. its meant to reset back to 0. it hasnt. im
 * trying to give us a clean start."
 *
 * LearningPersistence.resetAll() zeroed the learning_kv table and ~30 in-memory
 * learners, but roughly fifty learners persist to their own SharedPreferences
 * file and reload it on boot. The 5.0.7779 snapshot after a reset still read
 * PROJECT_SNIPER n=68, lane shadow proof on 7 lanes, 1545 restored forward
 * labels, oracle historyCloses=206, TradingMemory 83 bad tokens, and a live
 * pause window that kept vetoing every buy (DISCIPLINE_VETO_V4132=94).
 *
 * Fix, in two halves so nothing can resurrect old state:
 *  1. requestFullReset() — clears the stores that have in-memory resets now,
 *     wipes the journal through the historical journal-clear routine
 *     (fresh cohort), clears every learning prefs file, and arms a marker.
 *  2. applyPendingAtBoot() — runs first in AATEApp.onCreate, before any learner
 *     loads. If the marker is armed it clears the same files again (a learner
 *     still holding old memory may have saved it back before the restart),
 *     then disarms.
 *
 * NEVER touched: wallet, keys, config, open positions, fill/finality/idempotency
 * ledgers, paper and treasury balances, and real-world safety facts (rug-mint
 * blacklist, rugged contracts, banned tokens, dead-token quarantine, hard
 * scanner rejects, TradingMemory rug patterns and creator blacklist).
 * Field Manual: a fresh start relearns edges, it does not forget who rugged.
 */
object LearningResetSweep7781 {

    private const val MARKER_PREFS = "aate_learning_reset_7781"
    private const val KEY_PENDING = "pending"

    /** Learning-only stores. Each reloads on boot, so each must be cleared. */
    internal val LEARNING_PREFS_7781: List<String> = listOf(
        // discipline windows that veto/size live entries
        "live_pause_button", "lane_timeout_gate", "scanner_lane_bridge",
        "crypto_live_pause_button", "crypto_lane_timeout_gate", "crypto_scanner_lane_bridge",
        "live_entry_governor_window_6328", "live_lane_governor_v6247", "moonshot_adaptive_gate",
        // proof / label / oracle stores
        "forward_return_labeler_7731", "lane_shadow_proof_7307", "fresh_launch_selector_7737",
        "aate_signal_source_proof_7291", "aate_oracle_edge_proof_7287", "aate_lane_hunter_7297",
        // memories and brains
        "token_win_memory", "education_sublayer_ai", "behavior_ai_state", "live_win_dna_v6238",
        "bot_brain_decay", "bot_brain_memory", "bot_brain_thresholds", "layer_brains",
        "forward_outcome_model", "unified_policy_head", "unified_exit_policy_head",
        "strategy_hypothesis_engine", "autonomous_meta_policy", "ml_logit_weights", "ml_norm_stats",
        "pattern_classifier_v1", "pattern_auto_tuner", "smart_sizer_state", "symbolic_rule_trust",
        "scanner_source_brain", "scanner_learning", "adaptive_learning", "llm_trade_score",
        "ai_trust_network_v1", "exec_cost_predictor_v1", "session_edge_v1", "operator_fingerprint_v1",
        "personality_memory_v1", "collective_learning_cache",
        "edge_learning", "entry_intelligence", "exit_intelligence", "liquidity_depth_ai",
        "market_regime_ai", "momentum_predictor_ai", "narrative_detector_ai", "time_optimization_ai",
        "whale_tracker_ai", "ai_crosstalk",
        "fluid_learning", "fluid_learning_alts", "fluid_learning_markets",
        // lane trader brains (thresholds and stats only; positions live elsewhere)
        "bluechip_trader_ai", "moonshot_trader_ai", "project_sniper_ai", "quality_trader_ai",
        "shitcoin_express_ai", "shitcoin_trader_ai",
        "perps_learning_bridge", "perps_heatmap", "perps_trader_ai", "crypto_brain_v1",
        // journal lifetime totals (clearAllTrades deliberately keeps these)
        "trade_history_store",
        // V5.0.7975 — the 79xx learners that keep their own prefs
        "cell_allocator_7962",
    )

    /**
     * V5.0.7975 — learning databases / files wiped at boot. The Cortex, lane playbooks,
     * exit profiles, timing / exit cortex and stop authority live in learning_kv.db
     * (LearningPersistence): resetAll() cleared it once, but those learners still held
     * their ledgers in memory and saved them back before the restart, so a reset kept
     * every "PROVEN_LOSING" refusal (5.0.7972 after a reset: PLAYBOOK_NO_TRIGGER_PROVEN_LOSING
     * 230, CORTEX C3 234) while the positive evidence was gone — and the bot would not trade.
     * Deleting them at boot, before anything opens them, makes the reset final.
     */
    internal val LEARNING_DBS_7975: List<String> = listOf("learning_kv.db", "shadow_cold_8397.db")
    // V5.0.8169 — the learned lane stops are learning too (a reset left 5.0.8168's 5% BLUECHIP / QUALITY stops in force).
    internal val LEARNING_FILES_7975: List<String> = listOf("specialists7972.bin", "specialists8064.bin", "specialists8076.bin", "specialists8521.bin", "specialists8527.bin", "specialists8663.bin", "runner_grab_7989.txt", "tail_hunter_7996.txt", "tail_hunter_birth_8527.txt", "stop_learner_8042.txt",
        // V5.0.8819 — the edge model's sufficient statistics and the colour/shape setup table are learning too: a reset
        // left the model's pre-reset weights in force (its replay is the dataset; the model file is only its cache).
        // V5.0.8842 — the old stacked-mind file was missed by the 8819 clean rebuild. Keep the legacy file
        // in future archive/reset plans, and reset the new epoch-bound model alongside the other learners.
        "edge_model_8722.bin", "colour_shape_8816.json", "mind_8746.json", "mind_8842.json")

    @Volatile private var bootSweeps = 0
    @Volatile private var requestSweeps = 0

    fun requestFullReset(ctx: Context) {
        val app = ctx.applicationContext
        try {
            app.getSharedPreferences(MARKER_PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_PENDING, true).commit()
        } catch (_: Throwable) {}
        fun z(name: String, block: () -> Unit) {
            try { block() } catch (e: Throwable) { ErrorLogger.warn("LearningReset7781", "$name: ${e.message}") }
        }
        // 8093: the economic journal is an audit trail, not a learning cache.
        // Keep canonical blockchain fills, trade rows and signed transaction
        // identities durable; a fresh learning run is defined by its epoch,
        // not by deleting financial history (including historical LIVE exits).
        z("JOURNAL_COHORT") {
            val generation = try { com.lifecyclebot.engine.BotRuntimeController.currentGeneration() }
                catch (_: Throwable) { System.currentTimeMillis() }
            JournalCohort6389.beginNewCohort(generation)
        }
        z("LEARNING_EPOCH_8164") { LearningEpoch8164.mark8164(app) }  // V5.0.8164 — journal replays stop at this line
        z("LIVE_PAUSE") { com.lifecyclebot.engine.LivePauseButton.reset() }
        z("LANE_TIMEOUT") { com.lifecyclebot.engine.LaneTimeoutGate.reset() }
        z("SCANNER_BRIDGE") { com.lifecyclebot.engine.ScannerLaneBridge.reset() }
        z("TOKEN_WIN_MEMORY") { com.lifecyclebot.engine.TokenWinMemory.reset() }
        z("TRADING_MEMORY") { com.lifecyclebot.engine.TradingMemory.clearLearned7781() }
        z("SEALED_LAYER_TRUST") { com.lifecyclebot.v3.scoring.SealedLayerTrust.clear() }
        z("EDUCATION") { com.lifecyclebot.v3.scoring.EducationSubLayerAI.resetAllLearning() }
        // 8093: a CLEAN run needs to zero its own 30D proof counters.
        // Neither the paper nor live history is removed from canonical economic records.
        z("30D_PROOF_RUN") { com.lifecyclebot.engine.RunTracker30D.reset() }
        // Re-anchor a NEW explicit run to today's observed marked LIVE equity.
        // Keep on-chain losses, risk cooldown and explicit operator halt intact.
        z("RISK_RUN_BASELINE") { com.lifecyclebot.engine.KillSwitch.reanchorExplicitProofRun8093(app) }
        wipe(app)
        requestSweeps++
        ErrorLogger.info("LearningReset7781", "Reset armed: ${LEARNING_PREFS_7781.size} stores cleared; finishes on next app start")
    }

    /** Call first in Application.onCreate, before any learner loads. */
    fun applyPendingAtBoot(ctx: Context) {
        val app = ctx.applicationContext
        // V5.0.8819 — once: archive every learning store, set the clean learning epoch, arm this reset (CleanRebuild8819).
        try { CleanRebuild8819.armOnce8819(app) } catch (_: Throwable) {}
        // V5.0.8164 — every boot: learners must know the reset line before the journal reconciler replays closes.
        try { LearningEpoch8164.load8164(app) } catch (_: Throwable) {}
        try { PaperMirror8757.load8761(app) } catch (_: Throwable) {}
        try { SurvivorFollow9582.load(app.filesDir) } catch (_: Throwable) {}   // V5.0.9582
        try { GovernorRecovery6388.load8770(app) } catch (_: Throwable) {}
        try { CoinGrades9286.start(); TruePathLabel9264.start9266(); ResearchRows8877.file8877()?.let(CoinGrades9286::importRetained) } catch (_: Exception) {}
        try { RunnerHunter9230.load9230(app) } catch (_: Throwable) {}   // V5.0.9230 — the runner hunter's model and forward record
        try { com.lifecyclebot.network.JitoTipFetcher.getDynamicTip(0L) } catch (_: Throwable) {}   // V5.0.9231 — the tip floor is fetched in the background before the first buy
        try { CryptoSpotPaperBacking8788.load8788(app) } catch (_: Throwable) {}   // V5.0.8788 — the backing's loss stop survives restarts   // V5.0.8770 — a probation earned by losses survives restarts   // V5.0.8761 — the mirror's loss stop survives restarts (not a learning store)
        val marker = try { app.getSharedPreferences(MARKER_PREFS, Context.MODE_PRIVATE) } catch (_: Throwable) { return }
        if (!marker.getBoolean(KEY_PENDING, false)) return
        if (LearningEpoch8164.epochMs8164() <= 0L) try { LearningEpoch8164.mark8164(app) } catch (_: Throwable) {}
        wipe(app)
        // V5.0.8144 — confirmed transaction evidence (journal, fills, signatures, lineage) is never deleted by a reset.
        for (db in LEARNING_DBS_7975) if (ReconcileEvidenceStores8144.resettable8144(db)) try { app.deleteDatabase(db) } catch (_: Throwable) {}
        for (f in LEARNING_FILES_7975) if (ReconcileEvidenceStores8144.resettable8144(f)) try { java.io.File(app.filesDir, f).delete() } catch (_: Throwable) {}
        // Recreate the new-cohort marker AFTER reboot: the journal stays
        // immutable, but pre-reset positions cannot masquerade as fresh proof.
        try {
            val generation = com.lifecyclebot.engine.BotRuntimeController.currentGeneration()
            JournalCohort6389.beginNewCohort(generation)
        } catch (_: Throwable) {}
        bootSweeps++
        try { marker.edit().putBoolean(KEY_PENDING, false).commit() } catch (_: Throwable) {}
        ErrorLogger.info("LearningReset7781", "Reset completed at boot: ${LEARNING_PREFS_7781.size} stores cleared")
    }

    /** V5.0.8819 — arm the boot reset without the in-process sweep (nothing has loaded yet; this boot completes it). */
    internal fun armAtBoot8819(ctx: Context) {
        try {
            ctx.applicationContext.getSharedPreferences(MARKER_PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_PENDING, true).commit()
        } catch (_: Throwable) {}
    }

    private fun wipe(app: Context) {
        for (name in LEARNING_PREFS_7781) {
            if (!ReconcileEvidenceStores8144.resettable8144(name)) continue // V5.0.8144 — evidence stores are not learning
            try { app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit() } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.OffloadedPrefs8501.clear8501(app, name) } catch (_: Throwable) {}   // V5.0.8501 — offloaded rows too
        }
    }

    fun statusLine(): String = "requests=$requestSweeps bootSweeps=$bootSweeps stores=${LEARNING_PREFS_7781.size}+db${LEARNING_DBS_7975.size}+files${LEARNING_FILES_7975.size}" +
        (if (requestSweeps > 0 && bootSweeps == 0) " PENDING_RESTART(close and reopen AATE to finish the reset)" else "") +
        " " + (try { CleanRebuild8819.statusLine8819() } catch (_: Throwable) { "cleanRebuild8819[-]" })
}
