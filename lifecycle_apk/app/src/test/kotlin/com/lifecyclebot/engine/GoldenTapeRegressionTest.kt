Y��x-���jם��i��+��j[h��ܢ������_v�n�o+^����םpackage com.lifecyclebot.engine

import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5.9.1562 — Golden-tape blocker taxonomy harness.
 *
 * This is the first CI regression net for the exact choke/unchoke oscillation
 * the operator has been fighting:
 *   UNKNOWN/PENDING          => penalty / size reduction, never blacklist
 *   LOW BUT EXITABLE         => reduced-size preflight, not hard block
 *   CONFIRMED FATAL / NO EXIT=> hard block
 *   UNPROFITABLE AFTER COSTS => cost reject, not safety blacklist
 *
 * The tape is deliberately tiny and pure-JVM. It is not trying to model all
 * markets yet; it pins the behavioral contract so future leaf patches cannot
 * silently collapse soft states back into WATCHLIST_PROTECT_BLACKLISTED_TOKEN.
 */
class GoldenTapeRegressionTest {

    private val softMint = "SoftPendingMint111111111111111111111111111111"
    private val trueMint = "TrueFatalMint1111111111111111111111111111111"

    @After
    fun cleanup() {
        TokenBlacklist.clear()
        RuntimeModeAuthority.publishConfig(paperMode = true, autoTrade = false)
    }

    private fun token(
        symbol: String,
        liq: Double,
        score: Double,
        phase: String = "MOMENTUM",
        tp: Double = 25.0,
        safety: SafetyReport = SafetyReport(tier = SafetyTier.CAUTION),
    ): TokenState {
        return TokenState(
            mint = symbol.padEnd(36, 'A'),
            symbol = symbol,
        ).also { ts ->
            ts.lastLiquidityUsd = liq
            ts.entryScore = score
            ts.phase = phase
            ts.safety = safety
            ts.position = Position(
                treasuryTakeProfit = tp,
                blueChipTakeProfit = tp,
                shitCoinTakeProfit = tp,
                isPaperPosition = false,
            )
        }
    }

    @Test
    fun golden_tape_has_distinct_intake_phases() {
        val phases = LiveTradeLogStore.Phase.values().map { it.name }.toSet()
        assertTrue(phases.contains("INTAKE_RISK_PENALTY"))
        assertTrue(phases.contains("INTAKE_SIZE_REDUCED"))
        assertTrue(phases.contains("INTAKE_PENDING_RUGCHECK"))
        assertTrue(phases.contains("INTAKE_TRUE_HARD_BLOCK"))
        assertTrue(phases.contains("INTAKE_COST_REJECT"))
    }

    @Test
    fun legacy_false_blacklist_reasons_self_rehabilitate() {
        val falseReasons = listOf(
            "Safety: Rugcheck pending — live mode, no high-score override",
            "Safety: Rugcheck API timeout (live: PENDING_REVIEW)",
            "Safety: SAFETY_RUN_FAILED_PARTIAL_DATA: timeout",
            "Safety: LOW_LIQUIDITY: \$900 < \$1200",
            "Safety: Liquidity \$900 < \$1,200 live exit-safety floor — un-exitable",
            "Rug detected: price -96%",
            "UNCONFIRMED_PRICE_COLLAPSE: price -96%",
        )

        for ((i, reason) in falseReasons.withIndex()) {
            val mint = softMint + i
            TokenBlacklist.block(mint, reason)
            assertFalse("false safety blacklist must rehabilitate: $reason", TokenBlacklist.isBlocked(mint))
        }
    }

    @Test
    fun true_blacklist_reasons_remain_blocked() {
        TokenBlacklist.block(trueMint, "Known malicious dev / verified blacklist")
        assertTrue(TokenBlacklist.isBlocked(trueMint))

        TokenBlacklist.block(trueMint + "B", "Honeypot / cannot sell / sell simulation fails")
        assertTrue(TokenBlacklist.isBlocked(trueMint + "B"))

        TokenBlacklist.block(trueMint + "C", "CONFIRMED_RUG_COLLAPSE: price -96% liqProof=DATA_CONFLICT")
        assertTrue(TokenBlacklist.isBlocked(trueMint + "C"))
    }

    @Test
    fun rugcheck_pending_caution_is_not_hard_blocked_by_live_admission_boundary() {
        val pending = SafetyReport(
            tier = SafetyTier.CAUTION,
            hardBlockReasons = emptyList(),
            softPenalties = listOf(
                "Rugcheck pending (live risk penalty, no hard block)" to 12,
                "RUGCHECK_UNKNOWN_MAX_SIZE_MULT=0.35" to 0,
            ),
            entryScorePenalty = 12,
            rugcheckStatus = "PENDING_REVIEW",
            checkedAt = 1_700_000_000_000L,
        )

        assertFalse("pending Rugcheck must not be SafetyReport.isBlocked", pending.isBlocked)
        assertTrue(pending.hardBlockReasons.isEmpty())
        assertEquals(SafetyTier.CAUTION, pending.tier)
    }

    @Test
    fun low_but_exitable_liquidity_reduces_size_and_can_pass_cost_preflight() {
        val ts = token(symbol = "LOWLIQ", liq = 900.0, score = 90.0, tp = 45.0)
        val penalty = LiveRestoreExecutionPolicy.Penalty(
            scorePenalty = -10,
            sizeMultiplier = 0.35,
            reason = "LOW_LIQUIDITY_SIZE_REDUCED",
            liquidityOverrideUsd = 900.0,
        )

        val be = LiveRestoreExecutionPolicy.breakEvenCheck(
            ts = ts,
            requestedSizeSol = 0.05,
            penalty = penalty,
            walletSol = 1.0,
        )

        assertTrue("low-but-exitable liquidity should pass as reduced size; got ${be.decision}", be.allowed)
        assertTrue("size should be reduced", be.sizeSol < 0.05)
        assertTrue("all-in cost should include slippage/fees/giveback", be.allInCostPct > 10.0)
    }

    @Test
    fun dust_no_exit_depth_hard_rejects_as_route_failure_not_blacklist() {
        val ts = token(symbol = "DUST", liq = 80.0, score = 95.0, tp = 80.0)
        val be = LiveRestoreExecutionPolicy.breakEvenCheck(
            ts = ts,
            requestedSizeSol = 0.02,
            penalty = LiveRestoreExecutionPolicy.NONE,
            walletSol = 1.0,
        )

        assertFalse(be.allowed)
        assertEquals("NO_VALID_SELL_ROUTE", be.decision)
    }

    @Test
    fun weak_edge_rejects_as_not_profitable_after_costs() {
        val ts = token(symbol = "NOEDGE", liq = 900.0, score = 15.0, phase = "IDLE", tp = 0.0)
        val penalty = LiveRestoreExecutionPolicy.Penalty(
            scorePenalty = -10,
            sizeMultiplier = 0.35,
            reason = "LOW_LIQUIDITY_SIZE_REDUCED",
            liquidityOverrideUsd = 900.0,
        )
        val be = LiveRestoreExecutionPolicy.breakEvenCheck(
            ts = ts,
            requestedSizeSol = 0.05,
            penalty = penalty,
            walletSol = 1.0,
        )

        assertFalse(be.allowed)
        assertEquals("NOT_PROFITABLE_AFTER_COSTS", be.decision)
    }

    @Test
    fun live_runtime_canonical_open_includes_confirmed_pending_balance_not_stale_local_only() {
        // V5.0.3760 ASTRO fix: physical walletHeld remains proof-only, but a
        // confirmed buy signature is canonical open/sell-managed while token
        // account indexing catches up.
        val source = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeStateSnapshot.kt").readText()
        assertTrue(source.contains("canonical LIVE truth is MANAGED live truth"))
        assertTrue(source.contains("TokenLifecycleTracker.liveMemeOpenCount()") && source.contains("raw TokenLifecycleTracker.openCount() includes stale"))
        assertTrue(source.contains("val managedLiveOpen = maxOf(localLiveOpen, hostOpen, lifecyclePendingConfirmed, lifecycleOpen)"))
        assertTrue(source.contains("val heldMints = try { HostWalletTokenTracker.getActuallyHeldMints()"))
    }

    @Test
    fun paper_fdg_circuit_blocks_soft_allow_instead_of_hard_veto() {
        val source = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(source.contains("PAPER_CIRCUIT_SOFT_ALLOW"))
        assertTrue(source.contains("circuitPaperMode && globalPause?.active != true"))
    }

    @Test
    fun forced_open_reaper_evicts_all_subtrader_stores() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("CashGenerationAI.evictGhost"))
        assertTrue(bot.contains("MoonshotTraderAI.evictGhost"))
        assertTrue(bot.contains("ShitCoinTraderAI.evictGhost"))
        assertTrue(bot.contains("QualityTraderAI.evictGhost"))
        assertTrue(bot.contains("ManipulatedTraderAI.evictGhost"))
    }

    @Test
    fun paper_model_rug_fatal_does_not_early_return_before_subtraders() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("V3_PAPER_MODEL_RUG_FATAL_SOFTENED"))
        assertTrue(bot.contains("paperModelRugFatal"))
    }

    @Test
    fun executable_open_gate_bypasses_learnable_paper_v3_fatals_all_lanes() {
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertTrue(gate.contains("paperLearnableV3Fatal"))
        assertFalse("RC_PENDING bypass must not be CYCLIC-only", gate.contains("requestedLane == \"CYCLIC\" && rug == 1"))
        assertTrue(gate.contains("PAPER_API_BUDGET_LOCKDOWN_BYPASSED"))
    }

    @Test
    fun paper_slot_health_forced_open_fail_open() {
        val source = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SlotHealthGate.kt").readText()
        assertTrue(source.contains("PAPER_FORCED_OPEN_FAIL_OPEN"))
        assertTrue(source.contains("RuntimeModeAuthority.isPaper()"))
    }

    @Test
    fun express_records_fdg_before_authorizer_finality() {
        val source = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        // V5.0.7835 — Express hands its FDG decision to TradeAuthorizer, which seals it through
        // SpecialistPreauthSeal7834 -> ExecutableOpenGate.recordFdgAndGetIntent6533 before authorizer finality.
        val recordIdx = source.indexOf("// V5.9.688 — FDG gate for Express path")
        val authIdx = source.indexOf("TradeAuthorizer.authorize(", recordIdx)
        assertTrue(recordIdx >= 0)
        assertTrue(authIdx > recordIdx)
        assertTrue(source.substring(authIdx, minOf(source.length, authIdx + 200)).contains("fdgDecision7835 = expressFdg"))
        val authorizer = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeAuthorizer.kt").readText()
        val seal = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SpecialistPreauthSeal7834.kt").readText()
        assertTrue(authorizer.contains("SpecialistPreauthSeal7834.ensure(tokenState7835, fdgDecision7835!!, requestedBook.name, preResolvedSizeSol)"))
        assertTrue(seal.contains("ExecutableOpenGate.recordFdgAndGetIntent6533("))
    }

    @Test
    fun wr_recovery_tuning_uses_learned_bucket_multiplier() {
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("learnedBucketMult"))
        assertTrue(fdg.contains("LosingPatternMemory.recommendedSizeMult"))
        assertTrue(fdg.contains("minOf(genericPressure, learnedBucketMult)"))
    }

    @Test
    fun wr_recovery_tuning_tightens_shitcoin_never_green_and_express_floor() {
        val shit = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ShitCoinTraderAI.kt").readText()
        val exp = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ShitCoinExpress.kt").readText()
        assertTrue(shit.contains("fun neverGreenCut8555(): Pair<Long, Double> = 90L to -8.0")) // superseded by V5.0.9155 — both books 90 s / -8 %; was: "= 30L to -3.5" (8555)
        assertTrue(shit.contains("if (ageSec >= ngSec8555 && pos.peakPnlPct <= 0.0 && pnlPct < ngPct8555)"))
        assertTrue(exp.contains("EXPRESS_SCORE_BOOTSTRAP = 10"))
        assertTrue(exp.contains("coerceIn(0.01, MAX_POSITION_SOL)"))
    }

    @Test
    fun forced_open_positions_never_enter_discovery_supervisor() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val selector = bot.substringAfter("private fun selectOrderedMintsForCycle(").substringBefore("private fun emitWatchlistCapTrace")
        assertTrue(selector.contains("val forcedOpenForSupervisor: List<String> = emptyList()"))
        assertTrue(selector.contains("val mustInclude = mutableListOf<String>()"))
        assertFalse("canonical opens must never consume discovery supervisor slots", selector.contains("val mustInclude = forcedOpenMints.toMutableList()"))
        assertFalse("forced opens must not inflate discovery admission capacity", java.io.File("src/main/kotlin/com/lifecyclebot/engine/SupervisorAdmissionPlanner.kt").readText().contains("forcedOpenCount"))
    }

    @Test
    fun open_mint_supervisor_timeouts_cooldown_without_touching_exits() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("open mints no longer bypass supervisor timeout cooldown"))
        assertTrue(bot.contains("SUPERVISOR_TIMEOUT_COOLDOWN_MS: Long = 90_000L"))
        assertTrue(bot.contains("val cooldownMs = if (open) 45_000L else SUPERVISOR_TIMEOUT_COOLDOWN_MS"))
        assertFalse("open mints must not bypass timeout cooldown and monopolise supervisor", bot.contains("if (supervisorMintIsOpen(mint)) return false"))
    }

    @Test
    fun drawdown_circuit_reads_canonical_journal_truth() {
        val dd = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/DrawdownCircuitAI.kt").readText() +
            java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/DrawdownMode9305.kt").readText()
        assertTrue(dd.contains("TradeHistoryStore.getAllSells"))
        assertTrue(dd.contains("minOf(balanceAgg, journalAgg)"))
        assertTrue(dd.contains("diagnosticLine"))
        assertTrue(dd.contains("lossStreak"))
        assertTrue(dd.contains("profitFactor"))
    }

    @Test
    fun sentient_diagnostic_does_not_call_drawdown_normal_without_journal_context() {
        val sent = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SentientPersonality.kt").readText()
        assertTrue(sent.contains("DrawdownCircuitAI.diagnosticLine"))
        assertTrue(sent.contains("DRAWDOWN CIRCUIT: 🛡️ DEFENSIVE"))
        assertTrue(sent.contains("Trust map is partially blind during defensive drawdown"))
    }

    @Test
    fun strategy_trust_is_damped_by_drawdown_circuit_softly() {
        val trust = java.io.File("src/main/kotlin/com/lifecyclebot/v4/meta/StrategyTrustAI.kt").readText()
        assertTrue(trust.contains("V5.9.1573"))
        assertTrue(trust.contains("DrawdownCircuitAI.getAggression"))
        assertTrue(trust.contains("base * symFactor * ddFactor"))
        assertTrue(trust.contains("coerceIn(0.15, 1.25)"))
    }

    @Test
    fun express_execution_uses_fdg_final_size() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("val expressFinalSize = expressFdg?.sizeSol") && bot.contains("?: expressSignal.positionSizeSol.coerceAtLeast(0.01)"))
        assertTrue(bot.contains("sizeSol = expressFinalSize"))
        assertTrue(bot.contains("entrySol = expressFinalSize"))
        val start = bot.indexOf("val expressFinalSize")
        val end = bot.indexOf("addLog(\"💩🚂 EXPRESS:", start)
        assertTrue(start >= 0 && end > start)
        val executionBlock = bot.substring(start, end)
        assertFalse("Express must not execute/board using raw signal size after FDG", executionBlock.contains("sizeSol = expressSignal.positionSizeSol"))
        assertFalse("Express must not board using raw signal size after FDG", executionBlock.contains("entrySol = expressSignal.positionSizeSol"))
    }

    @Test
    fun express_is_drawdown_sized_before_cap() {
        val exp = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ShitCoinExpress.kt").readText()
        assertTrue(exp.contains("V5.9.1574"))
        assertTrue(exp.contains("DrawdownCircuitAI.getAggression"))
        assertTrue(exp.contains("EXPRESS_DRAWDOWN_SIZE"))
        assertTrue(exp.contains("positionSol = positionSol.coerceIn(0.01, MAX_POSITION_SOL)"))
    }


    @Test
    fun agentic_style_router_expands_trade_styles() {
        val router = java.io.File("src/main/kotlin/com/lifecyclebot/engine/AgenticStyleRouter.kt").readText()
        assertTrue(router.contains("MICRO_SNIPE"))
        assertTrue(router.contains("BREAKOUT_RUNNER"))
        assertTrue(router.contains("SWING_HOLD"))
        assertTrue(router.contains("PULLBACK_RECLAIM"))
        assertTrue(router.contains("WHALE_FOLLOW"))
        assertTrue(router.contains("DIAMOND_HANDS_RUNNER"))
        assertTrue(router.contains("DEGEN_MICRO_SNIPE"))
        assertTrue(router.contains("CHART_BREAKOUT"))
        assertTrue(router.contains("MAINSTREAM_CRYPTO_SWING"))
        assertTrue(router.contains("ToolkitSignalSheet.snapshot"))
        assertTrue(router.contains("TacticSwitcher.tacticForToken8050(ts,"))
    }

    @Test
    fun toolkit_signal_sheet_integrates_full_toolkit_without_new_fanout_or_executor_path() {
        val sheet = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ToolkitSignalSheet.kt").readText()
        val internet = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InternetEdgeDesk.kt").readText()
        val router = java.io.File("src/main/kotlin/com/lifecyclebot/engine/AgenticStyleRouter.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()

        assertTrue("Toolkit sheet must be read-only and hot-path safe", sheet.contains("Read-only, hot-path-safe") && sheet.contains("does NOT call FDG") && sheet.contains("does NOT call network/LLM APIs") && sheet.contains("silent coroutine") && sheet.contains("single-flight per mint"))
        assertTrue("Toolkit sheet must expose dormant degen/chart/diamond/mainstream/full-stack setups", listOf("DIAMOND_HANDS_RUNNER", "DEGEN_MICRO_SNIPE", "PUMP_GRADUATION_SNIPE", "CHART_BREAKOUT", "CHART_PULLBACK_RECLAIM", "MAINSTREAM_CRYPTO_SWING", "VOLUME_IGNITION_SCALP", "SMART_WALLET_COPY_FOLLOW", "NARRATIVE_SOCIAL_IGNITION", "LIQUIDITY_DEPTH_QUALITY", "PANIC_REVERSION_BOUNCE", "ARB_FLOW_IMBALANCE", "MEV_PROTECTED_ENTRY", "REENTRY_RECOVERY", "REGIME_DEFENSIVE_PROBE").all { sheet.contains(it) && router.contains(it) })
        assertTrue("Agentic router must consume the cached helper sheet before style election", router.contains("val sheet = ToolkitSignalSheet.forDesk8384(") && router.contains("try { ToolkitSignalSheet.snapshot(ts, classification)") && router.contains("styleForToolkit(sheet)") && router.contains("toolkit=${'$'}{sheet.setup}"))
        assertTrue("Toolkit votes must pass only through existing bounded style fanout", router.contains("base + d.toolkit.laneVotes") && router.contains("base + d.toolkit.toolVotes") && router.contains("return boundedLanes") && router.contains("return boundedTools"))
        assertFalse("Toolkit upgrade must not add a new FDG/evaluator fanout in BotService", bot.contains("ToolkitSignalSheet.build(ts") || bot.contains("ToolkitSignalSheet.build("))
        assertTrue("V5.0.6599: Executor may consume cached immutable desk plans but must not call sheet build or add a second buy/sell authority", executor.contains("ToolkitSignalSheet.snapshot(ts)") && executor.contains("EntryStrategySnapshot6450.setEntry") && !executor.contains("ToolkitSignalSheet.build(") && !executor.contains("DIAMOND_HANDS_RUNNER"))
        assertTrue("Toolkit sheet must refresh silently without bot-loop blocking", sheet.contains("GlobalScope.launch(AppDispatchers.sideEffect)") && sheet.contains("inFlight.add(mint)") && sheet.contains("fallbackSheet"))
        assertTrue("Internet LLM edge must be background-only and feed cached soft setup bias", internet.contains("GlobalScope.launch(AppDispatchers.sideEffect)") && internet.contains("GeminiCopilot.rawText") && internet.contains("setupScoreBias") && sheet.contains("InternetEdgeDesk.setupScoreBias") && sheet.contains("InternetEdgeDesk.refreshAsync"))
        assertFalse("Toolkit sheet must not perform network or LLM calls directly", listOf("http", "OkHttp", "Retrofit", "Groq", "GeminiCopilot.rawText", "Thread.sleep", "runBlocking").any { sheet.contains(it) })
    }




    @Test
    fun unified_report_budget_prioritizes_toolkit_and_prevents_tail_truncation() {
        val hub = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ReportingHub.kt").readText()
        val sheet = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ToolkitSignalSheet.kt").readText()

        assertTrue("Unified report must include a first-class toolkit section near the top", hub.contains("TOOLKIT SIGNAL SHEET") && hub.contains("buildToolkitSignalSummary"))
        assertFalse("Full snapshot must not be truncated to a chat cap", hub.contains("REPORT_TRUNCATED_UNEXPECTED"))
        assertTrue("Complete source snapshot must reach reversible compaction", hub.contains("PIPELINE HEALTH: COMPLETE SNAPSHOT"))
        assertTrue("Retained errors must not be dropped by the report envelope", hub.contains("ErrorLogger.exportToText(limit = 200, completeStacks = true)"))
        assertTrue("Toolkit setup/chart counters must feed report visibility", sheet.contains("TOOLKIT_SETUP_${'$'}{built.setup.name}") && sheet.contains("TOOLKIT_CHART_${'$'}{built.chartPattern.uppercase().take(48)}"))
        assertTrue("ANR evidence must remain visible in compact report", hub.contains("===== ANR / main-thread health") && hub.contains("===== ANR top blocking call sites") && hub.contains("ANR top:"))
        assertTrue("Internet edge desk must be visible in toolkit report section", hub.contains("InternetEdgeDesk.summaryLine") && hub.contains("INTERNET_EDGE_REFRESHED"))
        assertTrue("Learning-heavy PHC sections must not be duplicated inside core pipeline block", !hub.contains("\"===== Strategy Hypothesis Engine\"") && !hub.contains("\"===== Lane Exit Tuner\"") && !hub.contains("\"===== Autonomous Meta-Policy\"") && !hub.contains("\"===== Unified Policy Head\""))
    }









    @Test
    fun live_stale_restore_cannot_resurrect_old_fdg_approval() {
        val openGate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertTrue("LIVE stale-WATCH restore must be ticket based, not global-version based", openGate.contains("data class ExecutionIntent") && openGate.contains("EXEC_TICKET_RESTORED_IMMUTABLE"))
        assertTrue("LIVE stale-candidate version churn must not kill an immutable ticket", openGate.contains("immutableTicket == null && ticketAuthority6564 == null && immutableAuthority6513 == null && !selectedLaneMatchesRequest") && openGate.contains("immutableTicket == null"))
    }
    @Test
    fun internet_edge_text_fallback_is_not_mislabeled_as_parsed_internet_json() {
        val internet = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InternetEdgeDesk.kt").readText()
        assertTrue("Text-only LLM fallback must keep llm_text source instead of being overwritten as llm_internet", internet.contains("""val src = if (brief.source == "llm_text") "llm_text" else "llm_internet""".trimIndent()) && internet.contains("""source = "llm_text""".trimIndent()))
        assertTrue("Internet edge must still mark parsed JSON briefs as llm_internet", internet.contains("cached = brief.copy(atMs = System.currentTimeMillis(), source = src)"))
    }

    @Test
    fun fdg_fanout_diagnosis_uses_decision_outcomes_not_forensic_rows() {
        val guardian = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InvariantGuardian.kt").readText()
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val hub = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ReportingHub.kt").readText()

        assertTrue("FDG fanout fault must use allow+block decision outcomes, not raw FDG forensic rows", guardian.contains("fdgDecisions") && guardian.contains("phaseAllow[\"FDG\"]") && guardian.contains("phaseBlock[\"FDG\"]") && guardian.contains("rawFdgRows"))
        assertTrue("Pipeline report must display FDG decision outcomes and separate raw rows", phc.contains("FinalDecisionGate decision outcomes") && phc.contains("FDG_RAW_ROWS") && phc.contains("forensic FDG rows; not unique evaluations") && phc.contains("throughputFdgDecisions") && phc.contains("raw FDG forensic rows"))
        assertTrue("Executive snapshot must use decision outcomes for FDG count", hub.contains("pipe.phaseAllow[\"FDG\"]") && hub.contains("pipe.phaseBlock[\"FDG\"]"))
    }





    @Test
    fun memetrader_lanes_rotate_full_surface_without_all_lane_fanout() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue("MEME-only should rotate ownership across the full MemeTrader surface", bot.contains("MEMETRADER_CONTRIBUTION_ROTATION") && bot.contains("fullMemeTraderRing") && bot.contains("MEMETRADER_OWNER_LANE"))
        assertTrue("Rotation must include internal lanes that were previously idle (V5.0.4599: specialists no longer in ring)", listOf("MOONSHOT", "MANIPULATED", "QUALITY", "DIP_HUNTER", "TREASURY", "CASHGEN", "BLUECHIP").all { bot.contains(it) })
        assertTrue("V5.0.6600: source/style owner plus one qualified rescue replace insertion-order desk collapse", bot.contains("forced ?: eligibleStyleLanes7252.firstOrNull()") && bot.contains("boundedRescue6600") && bot.contains("specialistEvaluationAllowed6600") && bot.contains("claimedOwner6600"))
        assertTrue("V5.0.6014: successful lanes must get bounded entry feed instead of MANIPULATED/SHITCOIN/EXPRESS budget", bot.contains("SUCCESSFUL_LANE_FEED_RESTORED_6014") && bot.contains("successfulFeedLanes6014") && bot.contains("QUALITY") && bot.contains("MOONSHOT") && bot.contains("BLUECHIP") && bot.contains("CRYPTO") && !bot.contains("SPECIALIST_ENTRY_EVAL_RESTORED_6013"))
        assertFalse("3914 live full-ring fanout regression must stay dead", bot.contains("LIVE_FULL_RING_LANE_OBSERVE"))
    }






    @Test
    fun ui_and_runtime_diagnostics_do_not_copy_full_trade_journal_on_hot_paths() {
        val store = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        val doctor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeDoctor.kt").readText()
        val losing = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LosingPatternMemory.kt").readText()
        val regime = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RegimeDetector.kt").readText()
        val macro = java.io.File("src/main/kotlin/com/lifecyclebot/engine/MacroPollers.kt").readText()
        val strategy = java.io.File("src/main/kotlin/com/lifecyclebot/engine/StrategyTelemetry.kt").readText()
        val journalActivity = java.io.File("src/main/kotlin/com/lifecyclebot/ui/JournalActivity.kt").readText()
        val learningCounter = java.io.File("src/main/kotlin/com/lifecyclebot/ui/LearningCounterActivity.kt").readText()
        assertTrue("TradeHistoryStore must expose bounded snapshots for UI/reporting", store.contains("fun getRecentValidTrades") && store.contains("fun getRecentValidClosedTrades") && store.contains("fun getLatestBuyByMintSnapshot") && store.contains("fun getRecentTradeFingerprints"))
        assertTrue("Latest-buy snapshot must be main-thread cached and async refreshed", store.contains("latestBuyByMintCache") && store.contains("scheduleLatestBuyRefresh(cap)") && store.contains("LATEST_BUY_SNAPSHOT_MAIN_CACHE_RETURN"))
        val latestBuyFn = store.substring(store.indexOf("fun getLatestBuyByMintSnapshot"), store.indexOf("private fun computeLatestBuyByMintSnapshot"))
        assertTrue("getLatestBuyByMintSnapshot must check main thread before any journal lock/init scan", latestBuyFn.indexOf("val onMain") < latestBuyFn.indexOf("latestBuyByMintCache9306.read(cap)"))
        assertFalse("getLatestBuyByMintSnapshot hot wrapper must not call ensureInitialized before the main-thread cache branch", latestBuyFn.contains("ensureInitialized()"))
        assertTrue("MainActivity open-position recovery must not call getAllTrades", main.contains("getLatestBuyByMintSnapshot") && !main.contains("TradeHistoryStore.getAllTrades()"))
        assertTrue("RuntimeDoctor must not materialize the full journal for recent fingerprints", doctor.contains("getRecentTradeFingerprints(50)") && !doctor.contains("TradeHistoryStore.getAllTrades()"))
        assertTrue("Hot diagnostic/learning readers must use bounded closed-trade snapshots", losing.contains("getRecentValidClosedTrades") && regime.contains("getRecentValidClosedTrades") && strategy.contains("getRecentValidClosedTrades") && macro.contains("getRecentValidTrades"))
        assertTrue("Journal/Learning UI screens must use bounded snapshots and not copy unbounded full journals", journalActivity.contains("getAllValidTradesSnapshot(5_000)") && learningCounter.contains("getStatsCached().totalStoredTrades") && !journalActivity.contains("TradeHistoryStore.getAllTrades()") && !learningCounter.contains("TradeHistoryStore.getAllTrades()"))
    }
    @Test
    fun paper_to_live_transfer_uses_executable_net_edge_not_gross_paper_pct() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val openGate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        // V5.0.7287 — terminal paper sells pay the venue's fee + the app fee +
        // the fixed network leg; the learned slip term that re-charged the
        // tier slippage is gone (PaperVenueCost7287).
        assertTrue("Terminal paper sells must charge venue-priced friction", exec.contains("executable-live paper friction") && exec.contains(".venueFeePct(ts.mint, ts.lastLiquidityUsd, ts.lastMcap) + MEME_TRADING_FEE_PERCENT * 100.0") && !exec.contains("val simulatedFeePct = (1.6 + expectedRouteSlipPct"))
        assertTrue("Paper terminal SELL rows must carry feeSol/netPnlSol into journal and learning", exec.contains("val simulatedFeeSol") && exec.contains("feeSol = simulatedFeeSol") && exec.contains("netPnlSol = pnl"))
        assertTrue("Legacy journal consumers must receive net-normalized pnlPct before TradeHistoryStore", exec.contains("paper→live transfer authority") && exec.contains("PAPER_LIVE_TRANSFER_NET_PCT_NORMALIZED") && exec.indexOf("paper→live transfer authority") < exec.indexOf("TradeHistoryStore.recordTrade(tradeWithMint)"))
        assertTrue("Partial net pct must use sold-leg basis, not full position cost", exec.contains("val isPartialClose = tradeWithMint.side.equals(\"PARTIAL_SELL\", true)") && exec.contains("Partial SELL rows use sol as the sold-leg cost basis"))
        assertTrue("Canonical rich publish must agree with the net-normalized legacy row", exec.contains("tradeWithMint has already been normalized") && exec.contains("realizedPnlPct = pnl"))
        assertFalse("Live SmartSizer must not learn wins from gross pre-fee PnL", exec.contains("SmartSizer.recordTrade(pnlSol > 0, isPaperMode = false)") || exec.contains("SmartSizer.recordTrade(livePnl > 0, isPaperMode = false)") || exec.contains("SmartSizer.recordTrade(pnl > 0, isPaperMode = false)"))
        assertTrue("Live SmartSizer must learn from realized netPnl", exec.contains("SmartSizer.recordTrade(netPnl > 0, isPaperMode = false)"))
    }
    @Test
    fun mainactivity_debug_tiles_do_not_block_oncreate_or_read_registries_on_main() {
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        val mainLayout = java.io.File("src/main/res/layout/activity_main.xml").readText()
        assertTrue("Floating debug tiles must be collapsed into XML Mission Control tiles, not decor overlays", main.contains("setupOperatorDiagnosticTiles") && mainLayout.contains("btnQuickUniverse") && mainLayout.contains("btnQuickLearning") && mainLayout.contains("btnQuickForensics") && !main.contains("rootDecor?.addView"))
        assertTrue("Universe registry counts must run on IO, not inside the main handler frame", main.contains("lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO)") && main.contains("DynamicAltTokenRegistry.getTokenCount()") && main.contains("withContext(kotlinx.coroutines.Dispatchers.Main)"))
        assertTrue("Universe updater must not fire immediately during first startup frame", main.contains("handler.postDelayed(updater, 3_000L)"))
    }
    @Test
    fun strategy_hypothesis_does_not_mutate_bleeder_lanes_in_hostile_regimes() {
        val hyp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/StrategyHypothesisEngine.kt").readText()
        assertTrue("Hypothesis engine must suppress DUMP/CHOP variants for known bleeder lanes", hyp.contains("suppressVariantForContext") && hyp.contains("HYPOTHESIS_HOSTILE_BLEEDER_VARIANT_SUPPRESSED") && hyp.contains("r.contains(\"DUMP\") || r.contains(\"CHOP\")") && hyp.contains("MOONSHOT") && hyp.contains("SHITCOIN") && hyp.contains("LaneToxicityGuard.isNetNegativeDanger") && hyp.contains("return 1.0"))
    }
    @Test
    fun weak_chop_pivots_toolkit_away_from_degen_express_scalps_without_blocking() {
        val sheet = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ToolkitSignalSheet.kt").readText()
        assertTrue("Toolkit must inspect cached RegimeDetector state only inside async sheet build", sheet.contains("val regime = try { RegimeDetector.current()"))
        assertTrue("Weak CHOP/DUMP must penalize degen and volume/express-like scalps", sheet.contains("Setup.DEGEN_MICRO_SNIPE -> if (r == RegimeDetector.Regime.DUMP) -48.0 else -18.0") && sheet.contains("Setup.VOLUME_IGNITION_SCALP -> if (r == RegimeDetector.Regime.DUMP) -34.0 else -10.0") && sheet.contains("Setup.PUMP_GRADUATION_SNIPE -> if (r == RegimeDetector.Regime.DUMP) -36.0 else -12.0"))
        assertTrue("Weak CHOP/DUMP must prefer pullback/quality/defensive structures", sheet.contains("Setup.CHART_PULLBACK_RECLAIM -> if (r == RegimeDetector.Regime.DUMP) 18.0 else 10.0") && sheet.contains("Setup.LIQUIDITY_DEPTH_QUALITY -> if (r == RegimeDetector.Regime.DUMP) 18.0 else 8.0") && sheet.contains("Setup.REGIME_DEFENSIVE_PROBE -> if (r == RegimeDetector.Regime.DUMP) 14.0 else 6.0"))
        val router = java.io.File("src/main/kotlin/com/lifecyclebot/engine/AgenticStyleRouter.kt").readText()
        assertTrue("V5.0.6599: regime pivot remains a soft per-candidate score bias and visible in toolkit reasons", sheet.contains("regimeSetupBias(c.setup, regime)") && sheet.contains("fun causalScore(c: Candidate)") && sheet.contains("regimeBias="))
        assertTrue("Router must remap weak-CHOP/DUMP/risk_off styles through same-lane pivot logic before style application", router.contains("weakChopStylePivot") && router.contains("sameLaneWeakPivotStyle") && router.contains("isWeakRuntimeRegime") && router.contains("RegimeDetector.Regime.DUMP") && router.contains("isRiskOffSheet") && router.contains("Style.DEGEN_MICRO_SNIPE") && router.contains("Style.NARRATIVE_SOCIAL_IGNITION") && router.contains("classification.tradeType in setOf(ModeRouter.TradeType.FRESH_LAUNCH, ModeRouter.TradeType.SENTIMENT_IGNITION, ModeRouter.TradeType.GRADUATION") && router.contains("weakChopSheet && classification.tradeType == ModeRouter.TradeType.BREAKOUT_CONTINUATION"))
        assertTrue("Fallback toolkit sheet must not emit degen fresh-launch style in weak runtime regime", sheet.contains("weakRegime") && sheet.contains("Setup.REGIME_DEFENSIVE_PROBE") && sheet.contains("regime=weak_runtime"))
        assertFalse("Regime toolkit pivot must not hard-block or disable lanes", sheet.contains("disableLane") || sheet.contains("shouldTrade = false") || sheet.contains("BLOCK_"))
    }

    @Test
    fun net_negative_danger_bucket_reroutes_lane_exposure_without_trade_block() {
        val guard = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneToxicityGuard.kt").readText()
        val router = java.io.File("src/main/kotlin/com/lifecyclebot/engine/AgenticStyleRouter.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()

        assertTrue("Guard must key toxicity on matured net-negative danger buckets via live-only stats", guard.contains("LosingPatternMemory.liveStats") && guard.contains("meanPnl <= -2.0"))
        assertTrue("Guard must preserve lane ownership and expose re-education treatment", guard.contains("chooseNonToxicLane") && guard.contains("filterNonToxic") && guard.contains("return lanes.firstOrNull") && guard.contains("treatmentFor"))
        assertTrue("Agentic style election must keep compatibility calls while same-lane style logic owns toxicity", router.contains("LaneToxicityGuard.chooseNonToxicLane") && router.contains("LaneToxicityGuard.filterNonToxic") && router.contains("sameLaneWeakPivotStyle"))
        assertTrue("MemeTrader owner rotation toxicity handling must no longer imply lane amputation", bot.contains("scoreForToxicity") && bot.contains("LaneToxicityGuard.filterNonToxic(rawOwnerPool") && guard.contains("Preserve original lane ownership"))
        assertTrue("FDG train-first micro/size shaping remains the downstream fallback, not a hard strategy block", fdg.contains("TRAIN_FIRST_MICRO") && fdg.contains("LosingPatternMemory.recommendedSizeMult"))
        assertFalse("Toxicity guard must not disable lanes or hard-block trades", guard.contains("BLOCK") || guard.contains("disableLane") || guard.contains("shouldTrade = false"))
    }

    @Test
    fun character_route_uses_agentic_style_fanout() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("AgenticStyleRouter.decide"))
        assertTrue(bot.contains("AGENTIC_STYLE_ROUTE"))
        assertTrue(bot.contains("AgenticStyleRouter.lanesFor"))
        assertTrue(bot.contains("AgenticStyleRouter.toolsFor"))
    }

    @Test
    fun moonshot_uses_agentic_style_and_final_effective_size() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("AGENTIC_STYLE_APPLIED"))
        assertTrue(bot.contains("val msEffectiveSize = moonshotFdgDecision?.sizeSol"))
        assertTrue(bot.contains("val msEffectiveSize = requireNotNull(authResult.executionIntent7835).resolvedSize"))
        assertTrue(bot.contains("raw="))
        val start = bot.indexOf("val msEffectiveSize")
        val end = bot.indexOf("MOONSHOT BUY", start)
        assertTrue(start >= 0 && end > start)
        val executionBlock = bot.substring(start, end)
        assertTrue("Moonshot submits the sealed effective size", executionBlock.contains("executor.moonshotBuy(") && executionBlock.contains("sizeSol = msEffectiveSize"))
        assertTrue("The native lot gets its actual canonical fill basis, while pending basis remains unknown",
            executionBlock.contains("NativeEntryProjection9320.read(ts, moonshotAttemptId)") &&
                executionBlock.contains("entrySol = moonshotEntry9320.remainingCostSol ?: Double.NaN") &&
                executionBlock.contains("entryContext9320 = moonshotEntry9320") &&
                executionBlock.contains("NativeEntryProjection9320.refreshVerified(ts, moonshotAttemptId)"))
        assertFalse("Moonshot must not register raw size after final effective size", executionBlock.contains("entrySol = moonshotScore.suggestedSizeSol"))
    }


    @Test
    fun agentic_style_router_is_bounded_not_union_fanout() {
        val router = java.io.File("src/main/kotlin/com/lifecyclebot/engine/AgenticStyleRouter.kt").readText()
        assertTrue(router.contains("bounded style fanout"))
        assertTrue(router.contains("stablePick"))
        assertTrue(router.contains("return boundedLanes"))
        assertFalse("1575 regression: style routing must not union every style lane onto every token", router.contains("return (base + d.lanes)"))
    }

    @Test
    fun source_birth_affinity_is_seed_not_full_toolbox() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("source-only birth affinity must be a seed"))
        assertFalse("Pump source must not birth every meme lane before style classification", bot.contains("SHITCOIN\", \"MOONSHOT\", \"MANIPULATED\", \"PROJECT_SNIPER"))
        assertFalse("Raydium source must not birth every meme lane before style classification", bot.contains("MOONSHOT\", \"SHITCOIN\", \"MANIPULATED\", \"DIP_HUNTER"))
        assertTrue("V5.0.6016: good Pump/Raydium/source-degraded candidates must feed successful meme lanes", bot.contains("SUCCESSFUL_MEME_SOURCE_BREADTH_6016") && bot.contains("out += \"QUALITY\"") && bot.contains("out += \"MOONSHOT\"") && bot.contains("out += \"BLUECHIP\""))
        assertFalse("V5.0.6016: generic Pump thin-liq must not source-feed MANIPULATED eval budget", bot.contains("out += \"MANIPULATED\""))
    }

    @Test
    fun express_board_ride_does_not_duplicate_buy_journal() {
        val exp = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ShitCoinExpress.kt").readText()
        assertTrue(exp.contains("EXPRESS_BOARD_STATE_ONLY"))
        val start = exp.indexOf("fun boardRide")
        val end = exp.indexOf("fun checkExit", start)
        assertTrue(start >= 0 && end > start)
        val board = exp.substring(start, end)
        assertFalse("boardRide must not write a duplicate BUY row after executor.shitCoinBuy", board.contains("V3JournalRecorder.recordOpen"))
        assertFalse("boardRide must not write directly to TradeHistoryStore", board.contains("TradeHistoryStore.recordTrade"))
    }


    @Test
    fun live_exposure_pct_is_not_v3_eligibility_veto() {
        val elig = java.io.File("src/main/kotlin/com/lifecyclebot/v3/eligibility/EligibilityGate.kt").readText()
        assertTrue(elig.contains("exposure PCT is a sizing/risk signal, not an"))
        assertTrue(elig.contains("return openMints.size >= maxOpenPositions"))
        assertFalse("Global exposure percentage must not terminally block V3 eligibility", elig.contains("currentExposurePct >= maxExposurePct"))
        val adapter = java.io.File("src/main/kotlin/com/lifecyclebot/v3/bridge/V3Adapter.kt").readText()
        assertTrue(adapter.contains("val fraction = if (exposurePct > 1.0) exposurePct / 100.0 else exposurePct"))
        assertTrue(adapter.contains("coerceIn(0.0, 1.0)"))
    }

    @Test
    fun live_pending_rc_one_is_not_hard_finality_block() {
        val openGate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertTrue(openGate.contains("hard-block residue purge"))
        assertFalse("low nonzero RC must not be recordFdg hardNo", openGate.contains("rugScore in 2..10"))
        assertFalse("low nonzero RC must not be final-open hard block", openGate.contains("rug in 2..10"))
        assertFalse("RC_SCORE_1 must not be reintroduced as a live hardNo in recordFdg", openGate.contains("rugScore in 1..10"))
        assertFalse("RC_SCORE_1 must not be reintroduced as a live hardNo in final open", openGate.contains("rug in 1..10"))
        val moon = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        assertTrue(moon.contains("RC=1 is PENDING"))
        assertTrue(moon.contains("val pendingRc = rugcheckScore == 1"))
    }

    @Test
    fun live_mode_freeze_is_soft_allow_not_terminal_fdg_veto() {
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("LIVE_CIRCUIT_SOFT_ALLOW"))
        assertTrue(fdg.contains("liveLocalModeFreeze"))
        val softIdx = fdg.indexOf("LIVE_CIRCUIT_SOFT_ALLOW")
        val blockIdx = fdg.indexOf("return FinalDecision", softIdx)
        assertTrue("live local mode freeze should be handled before the hard return path", softIdx >= 0 && blockIdx > softIdx)
    }


    @Test
    fun fanout_suppression_never_suppresses_standard_v3_or_core() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("fanout collapse must NEVER suppress Standard V3/Core"))
        assertTrue(bot.contains("l == \"STANDARD\" || l == \"CORE\" || l == \"V3\""))
        val coreExecuteIdx = bot.indexOf("private fun executeNativeCore8527(")
        assertTrue("Native CORE execute path must remain present", coreExecuteIdx > 0)
        val coreArea = bot.substring(coreExecuteIdx, kotlin.math.min(bot.length, coreExecuteIdx + 5200))
        assertTrue("Canonical CORE must obtain the native decision and bind exactly CORE to FDG", coreArea.contains("CoreNativeDispatch8527.currentCore8527(") && coreArea.contains("specialistLane = \"CORE\""))
        assertTrue("CORE fanout must not reassign a native CORE owner", coreArea.contains("!primaryLane.equals(\"CORE\", true)") && coreArea.contains("shouldRunBuyLaneForCycle(ts, \"CORE\", primaryLane, sheet)"))
    }


    @Test
    fun approved_live_handoff_survives_candidate_version_churn() {
        val openGate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertTrue(openGate.contains("LIVE_RESTORE_STALE_CANDIDATE_SOFT_ALLOW"))
        assertTrue(openGate.contains("EXEC_GATE_ALLOW>0 but EXEC_LIVE_ATTEMPT=0"))
        assertTrue(openGate.contains("latestAllows && safetyOk && liqOk") && openGate.contains("val liqOk = effectiveLiq > 0.0"))
    }

    @Test
    fun rc_pending_live_must_not_be_v3_block_fatal() {
        val fatal = java.io.File("src/main/kotlin/com/lifecyclebot/v3/risk/FatalRiskChecker.kt").readText()
        assertTrue(fatal.contains("score=1 is RC_PENDING sentinel"))
        assertFalse("FatalRiskChecker must not emit the stale live RC pending fatal", fatal.contains("EXTREME_RUG_CRITICAL_score=1_RC_PENDING_LIVE"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue("BotService needs downstream fuse for stale deployed/cached V3 fatal strings", bot.contains("V3_LIVE_RC_PENDING_FATAL_SOFTENED"))
    }

    @Test
    fun operator_reports_route_through_reporting_hub_not_scattered_ui_threads() {
        val hub = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ReportingHub.kt").readText()
        assertTrue(hub.contains("object ReportingHub"))
        assertTrue(hub.contains("UNIFIED_HEALTH"))
        assertTrue(hub.contains("TRADE JOURNAL SUMMARY"))
        assertTrue(hub.contains("Historical journal rows remain a separate export"))
        assertTrue(hub.contains("buildMutex"))
        val pipelineUi = java.io.File("src/main/kotlin/com/lifecyclebot/ui/PipelineHealthActivity.kt").readText()
        val errorUi = java.io.File("src/main/kotlin/com/lifecyclebot/ui/ErrorLogActivity.kt").readText()
        val forensicUi = java.io.File("src/main/kotlin/com/lifecyclebot/ui/LiveTradeLogActivity.kt").readText()
        val pipelineCopy = pipelineUi.substring(pipelineUi.indexOf("private fun copyToClipboardAsync"))
        val errorExport = errorUi.substring(errorUi.indexOf("private fun exportLogs"), errorUi.indexOf("private fun confirmClear"))
        val forensicClick = forensicUi.substring(forensicUi.indexOf("setOnClickListener"), forensicUi.indexOf("header.addView"))
        assertTrue("Pipeline copy/generate must use the 6308 dedicated-thread + watchdog path, not starved ReportingHub IO", pipelineCopy.contains("UNIFIED_REPORT_COPY_TAP_6308") && pipelineCopy.contains("PipelineHealth-GenerateCopy-6308") && pipelineCopy.contains("buildEmergencyPipelineReport6308") && pipelineCopy.contains("postDelayed"))
        assertTrue("Pipeline copy must deliver clipboard writes through mainHandler, with visible success/fail telemetry", pipelineCopy.contains("mainHandler.post") && pipelineCopy.contains("setPrimaryClip") && pipelineCopy.contains("UNIFIED_REPORT_COPY_OK_6308") && pipelineCopy.contains("UNIFIED_REPORT_COPY_FAIL_6308"))
        assertTrue(errorExport.contains("ReportingHub.Kind.UNIFIED_HEALTH"))
        assertTrue(forensicClick.contains("ReportingHub.exportForensicFileAsync"))
        assertFalse("Pipeline copy must not directly build the massive dump", pipelineCopy.contains("PipelineHealthCollector.dumpText()"))
        assertFalse("Error export must not spawn its own raw Thread", errorExport.contains("Thread {"))
        assertFalse("Forensic export must not build JSON on UI click thread", forensicClick.contains("ForensicReportExporter.dumpToFile(applicationContext)"))
    }



    @Test
    fun journal_stats_preserve_accounting_basis_and_rug_safety_net_does_not_clip_green_holds() {
        val journal = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeJournal.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("TradeJournal stats must validate JournalEntry rows with entry basis fields", journal.contains("JournalEntry→Trade validation") && journal.contains("entryPriceSnapshot = e.entryPrice") && journal.contains("entryCostSol = e.entryCostSol") && journal.contains("price = if (sellLike) e.exitPrice else e.entryPrice"))
        assertFalse("TradeJournal stats must not synthesize sell Trade price from entryPrice only", journal.contains("price = e.entryPrice,"))
        assertTrue("Generic RUG_SAFETY_NET should not bypass min-hold unless raw pnl breached hard floor or rug is confirmed", exec.contains("confirmedRugByReason") && exec.contains("RUGCHECK_CONFIRMED") && exec.contains("CONFIRMED_RUG") && !exec.contains("""return r.contains("RUG")"""))
        assertTrue("Strict/rug exits still bypass when raw market loss hits hard floor through the shared severity classifier", exec.contains("private enum class LiveExitSeverity") && exec.contains("val hardSafety = rawPnlPct <= -15.0") && exec.contains("hardSafety -> LiveExitSeverity.HARD_SAFETY"))
    }

    @Test
    fun partial_sell_alerts_and_reports_include_precise_realized_pnl() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("PARTIAL_SELL_ACCOUNTING"))
        assertTrue(exec.contains("fmtPctPrecise()"))
        assertTrue(exec.contains("fmtSignedSol()"))
        assertTrue(exec.contains("Partial Profit (PAPER)"))
        assertTrue(exec.contains("PnL " + "$" + "{pnlPct.fmtPctPrecise()} (" + "$" + "{profitSol.fmtSignedSol()} SOL)"))
        assertFalse("Partial paper alert must not round percent to Int", exec.contains("Sold " + "$" + "{(pct * 100).toInt()}% @ +" + "$" + "{pnlPct.toInt()}%"))
        assertFalse("Partial paper alert must not hide small SOL PnL at 4 decimals", exec.contains("String.format(\"%.4f\", profitSol)"))
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.contains("PARTIAL_SELL"))
        assertTrue(phc.contains("%+.6f"))
    }


    @Test
    fun runtime_report_faults_from_3700_are_guarded() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val plan = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TraderRuntimePlan6526.kt").readText()
        assertTrue("Meme runtime must treat legacy BOTH mode through the immutable runtime plan", plan.contains("cfg.tradingMode == 2 && memeOn") && bot.contains("plan6526.enabledTraderSet()"))
        assertTrue("Cached FDG reuse must not be counted as a fresh FDG phase", bot.contains("FDG_CACHED_REUSE"))
        assertTrue(bot.contains("if (!fdgWasCached)"))
        val doctor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/StateDebuggerAI.kt").readText()
        assertTrue("Doctor must not report stale scanner inactive while scannerActive=true", doctor.contains("SCANNER_INACTIVE && ctx.snapshot.scannerActive"))
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val preLock = exec.substring(exec.indexOf("stage=pre_sell_lock"), exec.indexOf("// Atomic guard: only ONE sell"))
        assertTrue(preLock.contains("PositionCloseLedger.closeIdOf"))
        assertTrue(preLock.contains("stage=pre_sell_lock"))
    }


    @Test
    fun score_too_low_terminal_v3_reject_cannot_be_fdg_probe_override() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        // V5.0.7389 — SCORE_TOO_LOW is a non-binding meme-scale V3 verdict (no longer terminal); it still must never
        // be converted into an FDG probe override.
        assertTrue(bot.contains("val v3MemeScaleReject7389 = v3RejectReason7389 in setOf(\"TOO_OLD\", \"SCORE_TOO_LOW\", \"SIZE_ZERO\")"))
        assertFalse("SCORE_TOO_LOW must not become FDG green tiny probe", bot.contains("V3 REJECT→PROBE"))
        assertFalse("SCORE_TOO_LOW must not set v3SizeSol from fdgDecision", bot.contains("V3-REJECT-PROBE"))
    }


    @Test
    fun live_buy_signature_confirmation_must_wait_for_authoritative_balance_proof() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("LIVE_BUY_SIDE_EFFECTS_DEFERRED_6637"))
        assertTrue(exec.contains("BUY_PENDING_BALANCE_PROOF"))
        assertTrue(exec.contains("completeVerifiedLiveBuyWithProof"))
        assertTrue(exec.contains("SellAmountAuthority.recordTxParseBalance"))
        assertTrue(exec.contains("HostWalletTokenTracker.recordBuyConfirmedWithProof(ts, proof, verifySig)"))
        assertTrue(exec.contains("TOKEN_TRACKER_BUY_CONFIRMED_WITH_PROOF"))
        assertTrue(exec.contains("SELL_AMOUNT_AUTHORITY_SEEDED"))
        assertTrue(exec.contains("BALANCE_PROOF_START"))
        assertTrue(exec.contains("BALANCE_PROOF_OK"))
        assertTrue(java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText().contains("countStaleBuyPendingBalanceProof"))
        assertFalse("Live buy must not become sellable from signature alone", exec.contains("provisional.copy(pendingVerify = false)"))
        assertFalse("Live buy final success path must not call legacy pending-only tracker", exec.contains("HostWalletTokenTracker.recordBuyConfirmed(ts, sig)"))
        assertFalse("Late rescue must not use legacy tracker", exec.contains("HostWalletTokenTracker.recordBuyConfirmed(ts, verifySig)"))
    }


    @Test
    fun live_pre_broadcast_rug_defense_gate_is_present_and_blocks_holder_risk() {
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        assertTrue(gate.contains("object PreTradeHardGate"))
        assertTrue(gate.contains("HOLDER_DATA_PENDING"))
        assertTrue(gate.contains("TOP_HOLDER_CONCENTRATION"))
        assertTrue(gate.contains("MINT_AUTHORITY_ACTIVE"))
        assertTrue(gate.contains("FREEZE_AUTHORITY_ACTIVE"))
        assertTrue(gate.contains("RUGCHECK_PENDING_OR_UNKNOWN"))
        assertTrue(gate.contains("PRETRADE_HARD_BLOCK"))
        assertTrue(gate.contains("PRETRADE_PENDING_PROOF_PENALTY_ALLOW"))
        assertTrue("Unknown critical evidence must hydrate-defer while proven soft quality penalties may shape sizing", gate.contains("PRETRADE_PENDING_PROOF_PENALTY_ALLOW") && gate.contains("decision=PENALTY_ONLY reason=PENDING_PROOF") && gate.contains("LIVE_CRITICAL_PROOF_PENDING_8373") && gate.contains("DEFER_SAFETY_PROOF"))
        assertTrue("Pending holder evidence must defer spending without permanent blacklisting", gate.contains("HOLDER_DISTRIBUTION_PENDING") && gate.contains("criticalProofPending8373(pending)") && gate.contains("SafetyRefreshQueue.request(ts.mint)"))
        assertFalse("Critical pending proof must not emit PRETRADE_HARD_BLOCK anymore", gate.contains("return block(ts, \"CRITICAL_SAFETY_PROOF_UNKNOWN\""))
        assertFalse("RugCheck pending alone must not recreate RC=1 live choke", gate.contains("return block(ts, \"RUGCHECK_PENDING_OR_UNKNOWN\""))
        assertTrue("Holder warning text must be a pre-submit hard block", gate.contains("SINGLE HOLDER") && gate.contains("FATAL_WALLET_RISK_TEXT"))
        assertTrue("Unverified-token text must be a pre-submit hard block", gate.contains("UNVERIFIED TOKEN") && gate.contains("FATAL_WALLET_RISK_TEXT"))
        assertTrue("Top-10 holder warning text must be a pre-submit hard block", gate.contains("TOP 10") && gate.contains("FATAL_WALLET_RISK_TEXT"))
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val liveGateIdx = exec.indexOf("LiveBuyAdmissionGate.requireApprovedLiveBuy")
        val preTradeIdx = exec.indexOf("PreTradeHardGate.requireLiveBuyAllowed", liveGateIdx.coerceAtLeast(0))
        val walletIdx = exec.indexOf("if (walletSol <= 0)", liveGateIdx.coerceAtLeast(0))
        assertTrue("PreTradeHardGate must be wired after admission and before wallet/broadcast checks", liveGateIdx >= 0 && preTradeIdx > liveGateIdx && walletIdx > preTradeIdx)
        assertTrue(exec.contains("reason=PRETRADE:"))
        assertTrue("Executor must request safety hydration defer without LIVE_BUY_FAIL/BUY_FAILED spam", exec.contains("EXEC_OPEN_DEFERRED_SAFETY_PROOF") && exec.contains("SafetyRefreshQueue.request(ts.mint)") && exec.contains("LIVE_BUY_DEFERRED") && exec.contains("no_live_buy_fail=true"))
        assertFalse("PreTrade defer must not zero safety timestamps and recreate FDG missing-safety loops", exec.contains("ts.lastSafetyCheck = 0L") || exec.contains("ts.safety = ts.safety.copy(checkedAt = 0L)"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue("Explicit SafetyRefreshQueue hydration must run synchronously before FDG", bot.contains("explicitSafetyRefresh") && bot.contains("SAFETY_REFRESH_SYNC_REQUEST") && bot.contains("if (needsFirstCheck || explicitSafetyRefresh || forceFresh8310)") /* superseded by V5.0.8310: a near-buy coin forces a fresh proof too */ && bot.contains("} else if (safetyAge > SAFETY_REFRESH_TRIGGER_MS)"))
        assertTrue("FDG safety-not-ready must enqueue hydration, not just log a block", fdg.contains("FDG_SAFETY_NOT_READY_REFRESH_REQUESTED") && fdg.contains("SafetyRefreshQueue.request(ts.mint)"))
    }

    @Test
    fun strict_source_balance_prevents_pumpfun_majority_hot_watchlist() {
        val registry = java.io.File("src/main/kotlin/com/lifecyclebot/engine/GlobalTradeRegistry.kt").readText()
        val modeLeniency = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ModeLeniency.kt").readText()
        val permit = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalExecutionPermit.kt").readText()
        val strategy = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LifecycleStrategy.kt").readText()
        val eligibility = java.io.File("src/main/kotlin/com/lifecyclebot/v3/eligibility/EligibilityGate.kt").readText()
        val fatalRisk = java.io.File("src/main/kotlin/com/lifecyclebot/v3/risk/FatalRiskChecker.kt").readText()
        val fluid = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/FluidLearningAI.kt").readText()
        assertTrue(registry.contains("MAX_PUMP_HOT_FRACTION = 0.35"))
        assertTrue(registry.contains("MIN_NON_PUMP_RESERVED_HOT_SLOTS = 80"))
        assertTrue(registry.contains("MAX_PUMP_PORTAL_CONCURRENT = 175"))
        assertFalse("Pump must not be allowed as 65% majority again", registry.contains("MAX_PUMP_HOT_FRACTION = 0.65"))
        assertFalse("Sparse non-pump bench must not allow unlimited Pump admission", registry.contains("nonPumpCount < MIN_NON_PUMP_RESERVED_HOT_SLOTS / 2"))
        assertTrue(registry.contains("tags.contains(\"METEORA\")"))
        assertTrue(registry.contains("tags.contains(\"BIRDEYE\")"))
        assertTrue(registry.contains("tags.contains(\"ORCA\")"))
        assertTrue(registry.contains("tags.contains(\"JUPITER\")"))
        assertTrue(registry.contains("tags.contains(\"SOLANA\")"))

        val service = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertFalse(service.contains("total * 0.65"))
        assertTrue(service.contains("total * 0.35"))
        assertTrue(service.contains("SOURCE_BALANCE_PUMP_DOMINANCE"))
    }

    @Test
    fun token_merge_queue_ranks_dex_and_raydium_above_pumpportal() {
        val queue = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenMergeQueue.kt").readText()
        assertTrue(queue.contains("\"DEX_BOOSTED\" to 72"))
        assertTrue(queue.contains("\"DEX_TRENDING\" to 64"))
        assertTrue(queue.contains("\"RAYDIUM_NEW_POOL\" to 62"))
        assertTrue(queue.contains("\"PUMP_PORTAL_WS\" to 38"))
        assertTrue(queue.contains("\"PUMP_PORTAL\" to 40"))
        assertFalse("PumpPortal must not outrank DEX/Raydium again", queue.contains("\"PUMP_PORTAL_WS\" to 70"))
    }


    @Test
    fun closed_tracker_with_authoritative_proof_must_not_requeue_forever_on_rpc_unknown() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("SELL_ABORT_TRACKER_CLOSED_NO_CURRENT_HELD_PROOF_TERMINAL"))
        assertTrue(exec.contains("PositionCloseLedger.isClosed(ts.mint, mode = "))
        assertTrue(exec.contains("CLOSED_SOLD_BY_AATE"))
        assertTrue(exec.contains("CLOSED_EXTERNALLY_MANUAL_SWAP"))
        assertTrue(exec.contains("PendingSellQueue.remove(ts.mint)"))
        assertTrue(exec.contains("return SellResult.ALREADY_CLOSED"))
        assertTrue(exec.contains("SELL_PAUSED_TRACKER_CLOSED_NO_CURRENT_HELD_PROOF"))
    }


    @Test
    fun meme_only_mode_keeps_internal_style_toolkit_alive_but_bounded() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("INTERNAL_TOOLKIT_STARVATION_FIX"))
        assertTrue(bot.contains("BOUNDED_INTERNAL_TOOLKIT_RESCUE"))
        assertTrue(bot.contains("PAPER_WR_DILUTION_FIX"))
        assertTrue(bot.contains("MEMETRADER_CONTRIBUTION_ROTATION"))
        assertTrue(bot.contains("val fullMemeTraderRing = listOf"))
        assertTrue("Full MemeTrader ring must include previously idle internal lanes (V5.0.4599: specialists TRADERS not lanes)", listOf("MOONSHOT", "MANIPULATED", "QUALITY", "DIP_HUNTER", "TREASURY", "CASHGEN", "BLUECHIP").all { bot.contains(it) })
        assertTrue("Owner rotation must be affinity-first and toxicity-treated without lane amputation", bot.contains("affinityRanked") && bot.contains("rawOwnerPool") && bot.contains("LaneToxicityGuard.filterNonToxic(rawOwnerPool"))
        assertTrue("EXPRESS must use the same bounded lane gate and emit LANE_EVAL", bot.contains("expressLaneAllowedThisCycle") && bot.contains("lane=EXPRESS paper="))
        assertTrue(bot.contains("boundedRescue6600") && bot.contains("CONTRIBUTOR_ONLY") && bot.contains("LANE_SUPPRESSED_BY_OWNER_ROTATION"))
        assertFalse("MEME-only must not blanket-mute all non-meme specialist lanes", bot.contains("return memeFamily"))
        assertFalse("toolkit alive must not mean all meme-family siblings execute", bot.contains("if (memeFamily) return true"))
        assertFalse("live owner collapse must not be bypassed by full-ring observe", bot.contains("LIVE_FULL_RING_LANE_OBSERVE"))
    }



    @Test
    fun live_sell_rejects_txparse_and_recalculates_at_every_processor_boundary() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val planner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ProcessorAmountPlanner.kt").readText()
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        val amountPlanningSurface = exec + "\n" + planner

        assertTrue(exec.contains("SELL_QTY_SOURCE=BALANCE_UNKNOWN") || exec.contains("WALLET_TOKEN_READ_INDETERMINATE"))
        assertTrue(amountPlanningSurface.contains("PROCESSOR_AMOUNT_RECALCULATED"))
        assertTrue("Executor must delegate sell planning to ProcessorAmountPlanner", exec.contains("ProcessorAmountPlanner.planSell("))
        assertTrue("ProcessorAmountPlanner must own confirmed sell formatting", planner.contains("fun planSellFromConfirmed"))
        listOf(
            "PUMPPORTAL", "JUPITER_ULTRA_METIS", "JUPITER_ULTRA_METIS_LADDER",
            "PUMPPORTAL_EXIT", "PUMPPORTAL_EXIT_RESCUE",
            "JUPITER_SHUTDOWN_SWEEP", "PUMPPORTAL_ORPHAN_SWEEP"
        ).forEach { label -> assertTrue("missing sell processor recalc label: $label", amountPlanningSurface.contains(label)) }

        assertFalse("An inconclusive signed sell must not sell a wallet remainder again", exec.contains("JUPITER_DUST_BUSTER"))
        assertTrue(exec.contains("SellReconciler.requestUrgentTick(\"FULL_SELL_RECEIPT_PENDING\")"))
        assertTrue(exec.contains("canBroadcastLiveOrEmergency"))
        assertTrue(authority.contains("BALANCE_PROOF_REJECTED reason=GENERIC_TX_PARSE_NOT_OWNER_FILTERED"))
        assertFalse("Generic TX_PARSE must never be emergency broadcast authority", exec.contains("EMERGENCY_TX_PARSE_SELL_RESCUE"))
        assertFalse(exec.contains("SELL_QTY_SOURCE_FRESH_TX_PARSE_EMERGENCY"))
        assertFalse(authority.contains("return tryFreshTxParseFallback"))
    }


    @Test
    fun meme_only_internal_toolkit_is_bounded_to_one_owner_lane() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("MEMETRADER_CONTRIBUTION_ROTATION"))
        assertTrue(bot.contains("exactly ONE canonical primary"))
        assertTrue(bot.contains("specialistEvaluationAllowed6600") && bot.contains("boundedRescue6600"))
        assertTrue(bot.contains("LIVE_ALL_LANE_CONTRIBUTION_4469"))
        assertTrue(bot.contains("val fullMemeTraderRing = listOf"))
        assertFalse("owner rotation must not require pre-existing affinity", bot.contains("nonMemeSpecialist && affinity.contains(l)"))
        val report = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(report.contains("TradeHistoryStore journal rows; NOT on-chain proof"))
        assertTrue(report.contains("SELL_FINALIZED for landed on-chain truth"))
    }



    @Test
    fun all_live_meme_execution_entrypoints_emit_shared_route_stack() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        listOf("callSite = \"liveBuy\"", "callSite = \"liveTopUp\"", "callSite = \"liveSell\"", "callSite = \"executeProfitLockSell\"", "callSite = \"checkPartialSell\"").forEach {
            assertTrue("missing stack entrypoint marker: $it", exec.contains(it))
        }
        val stack = java.io.File("src/main/kotlin/com/lifecyclebot/engine/execution/MemeExecutionRouteStack.kt").readText()
        listOf("PumpFunDirect", "PumpPortal", "PumpSwapDirect", "RaydiumDirect", "MeteoraDirect", "OrcaDirect", "JupiterUltra", "JupiterMetis").forEach {
            assertTrue("missing execution provider: $it", stack.contains(it))
        }
        listOf("standardRpc", "HeliusSender", "Jito").forEach {
            assertTrue("missing sender provider: $it", stack.contains(it))
        }
        assertTrue(stack.contains("EXEC_STACK_EXHAUSTED"))
        assertTrue(stack.contains("EXEC_PROVIDER_TRY"))
        assertTrue(stack.contains("EXEC_SENDER_TRY"))
    }



    @Test
    fun catastrophic_bootstrap_bleed_engages_brake_and_blocks_low_score_specialist_primary() {
        val brake = java.io.File("src/main/kotlin/com/lifecyclebot/engine/MemeWREmergencyBrake.kt").readText()
        assertTrue(brake.contains("CATASTROPHIC_BOOTSTRAP_MIN"))
        assertTrue(brake.contains("CATASTROPHIC_BOOTSTRAP_WR_PCT"))
        assertTrue(brake.contains("lifetime >= CATASTROPHIC_BOOTSTRAP_MIN && lifetime < MIN_LIFETIME_TRADES"))
        assertTrue(brake.contains("wrPct < CATASTROPHIC_BOOTSTRAP_WR_PCT"))

        val guard = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CatastrophicPaperBleedGuard.kt").readText()
        assertTrue(guard.contains("stale-while-revalidate"))
        assertTrue(guard.contains("catastrophic-paper-bleed-refresh"))
        assertTrue(guard.contains("fun isActive(): Boolean"))

        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("CATASTROPHIC_PAPER_SPECIALIST_BLEED_GUARD"))
        assertTrue(bot.contains("LANE_PRIMARY_SUPPRESSED_CATASTROPHIC_PAPER_BLEED"))
        assertTrue(bot.contains("score > 10"))
        assertTrue(bot.contains("CatastrophicPaperBleedGuard.isActive()"))
        assertFalse("lane hot path must not synchronously refresh RegimeDetector", bot.contains("val r = com.lifecyclebot.engine.RegimeDetector.current()"))
    }

    @Test
    fun low_score_bad_regime_routes_to_defensive_probe_not_dip_primary() {
        val router = java.io.File("src/main/kotlin/com/lifecyclebot/engine/AgenticStyleRouter.kt").readText()
        assertTrue(router.contains("lowScoreBleedContext"))
        assertTrue(router.contains("lowScoreBleedContext -> sameLaneWeakPivotStyle(laneHint, Style.DEFENSIVE_PROBE)"))
        assertTrue(router.contains("score <= 10"))
        assertTrue(router.contains("CatastrophicPaperBleedGuard.isActive()"))
        assertTrue("Router may read memoized RegimeDetector.current() for direct DUMP authority, but must document it as memoized", router.contains("RegimeDetector.current()") && router.contains("memoized by RegimeDetector"))
    }


    @Test
    fun ci_apk_version_name_matches_operator_patch_sequence() {
        // Only the root .github/workflows directory executes on GitHub. A staged
        // commit title or CI run count must not relabel unchanged production code.
        val workflow = java.io.File("../../.github/workflows/build.yml").readText()
        assertTrue(workflow.contains("id: aate_build"))
        // V5.0.7453 — lifecycle_apk/AATE_VERSION is the single production version authority.
        assertTrue(workflow.contains("tr -d '[:space:]' < AATE_VERSION"))
        assertTrue(workflow.contains("BUILD_NUMBER=\"\${BASH_REMATCH[1]}\""))
        assertTrue(workflow.contains("version_name=\$VERSION_NAME"))
        assertTrue(workflow.contains("-PbuildNumber=\$AATE_BUILD_NUMBER -PaateVersionName=\$AATE_VERSION_NAME"))
        assertTrue(workflow.contains("AATE_v\${{ steps.aate_build.outputs.version_name }}"))
        assertFalse(workflow.contains("git log -1 --pretty=%s"))
        assertFalse(workflow.contains("GITHUB_RUN_NUMBER"))
    }

    @Test
    fun parked_supervisor_timeout_band_must_throttle_before_fifty() {
        val planner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SupervisorAdmissionPlanner.kt").readText()
        assertTrue(planner.contains("timeoutCount10m >= 30"))
        assertTrue(planner.contains("\"moderate_timeout_pressure\" -> minOf(maxCap, 12)"))
        assertFalse("Report 3717 had workerTimeout=50 and was still treated healthy", planner.contains("timeoutCount10m > 50"))

        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("SUPERVISOR_TIMEOUT_COOLDOWN_MS: Long = 90_000L"))
        assertTrue(bot.contains("timeouts >= 30"))
        assertTrue(bot.contains("val healthy = scannerAlive && ageSec in 0..90L"))
    }


    @Test
    fun keepalive_rebound_must_not_reset_session_counters_or_fake_throughput() {
        val service = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val reboundIdx = service.indexOf("LIFECYCLE_RUNTIME_JOB_ALREADY_EXISTS")
        val reboundChunk = service.substring(maxOf(0, reboundIdx - 900), minOf(service.length, reboundIdx + 500))
        assertFalse("already-running keepalive repair must not reset mode counters", reboundChunk.contains("resetModeCountersForRuntime"))
        assertTrue("already-running keepalive repair may refresh mode snapshot only", reboundChunk.contains("PipelineHealthCollector.modeSnapshot"))
        assertTrue("throughput report must not project executions from journal rows or the capped recent exec ring", collector.contains("acceptedJournalRows") && collector.contains("Daily execution projection: not estimated from a short session or journal writes"))
        assertFalse("projection must not divide the 30-row recent ring by uptime", collector.contains("val execsPerHour = recentExecCount / uptimeHr"))
    }


    @Test
    fun paper_direct_executor_missing_state_cannot_synthesize_terminal_candidate() {
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertFalse("V5.0.6485: PAPER must not synthesize missing final candidates", gate.contains("PAPER_EXEC_OPEN_SYNTHETIC_FINAL_CANDIDATE"))
        assertTrue("V5.0.6485: LIVE direct-lane restore remains safety/liquidity bounded", gate.contains("modeUpper == " + "\"LIVE\"") && gate.contains("LIVE_EXEC_OPEN_SYNTHETIC_FINAL_CANDIDATE") && gate.contains("isRealExecutionLane(requestedLaneForSynth)") && gate.contains("liveLiquidityUsd > 0.0") && gate.contains("rug != 0"))
    }


    @Test
    fun meme_hot_pool_source_fix_preserves_balance_but_samples_healthy_runtime() {
        val service = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(service.contains("SUPERVISOR_HEALTHY_MEME_MAX_INFLIGHT: Int = 48"))
        assertTrue(service.contains("supervisorTimeoutsForPlanning = if ((nowMs - supervisorTimeoutWindowStartMs) < 600_000L) supervisorTimeoutWindowCount else 0"))
        assertTrue("selector should tolerate timeout noise below the planner pressure band", service.contains("val lowTimeoutNoise = supervisorTimeoutsForPlanning < 30") && service.contains("selectorHealthy = lowTimeoutNoise"))
        assertTrue("forced opens must never consume the discovery supervisor", service.contains("val forcedOpenForSupervisor: List<String> = emptyList()"))
        assertTrue(service.contains("selectorMaxInFlight = if (selectorHealthy) SUPERVISOR_HEALTHY_MEME_MAX_INFLIGHT else SUPERVISOR_MAX_INFLIGHT"))
        assertTrue("fresh-source demotion protection must now be Solana-wide, not pump/meme-only", service.contains("val demoteProcessFloor = if (solanaFresh) 6 else 3"))
        assertTrue("fresh-source age protection must now be Solana-wide, not pump/meme-only", service.contains("val demoteAgeFloorMs = if (solanaFresh) 5L * 60_000L else 120_000L"))
        assertTrue("Solana-wide helper must include non-pump sources", service.contains("fun isFreshSolanaSource") && service.contains("RAYDIUM") && service.contains("DATA_ORCHESTRATOR") && service.contains("METEORA") && service.contains("ORCA"))
        assertTrue(service.contains("isHighConvictionUnseen"))
        assertTrue(service.contains("filterNot { (mint, _) -> isHighConvictionUnseen(mint, entriesByMint[mint]) }"))

        val registry = java.io.File("src/main/kotlin/com/lifecyclebot/engine/GlobalTradeRegistry.kt").readText()
        assertTrue(registry.contains("MAX_PUMP_HOT_FRACTION = 0.35"))
        assertTrue(registry.contains("strongPumpHotException"))
        assertTrue(registry.contains("SOURCE_BALANCE_PUMP_STRONG_HOT_ADMIT"))
        assertTrue(registry.contains("if (strongPumpHotException(addedBy, source, initialMcap, laneAffinity, toolAffinity)) return false"))
        assertFalse("Do not weaken source-balance by reverting to 65% Pump", registry.contains("MAX_PUMP_HOT_FRACTION = 0.65"))
    }


    @Test
    fun impossible_accounting_rows_are_quarantined_before_journal_display() {
        val store = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        assertTrue(store.contains("fun isValidAccountingTrade(t: Trade): Boolean"))
        assertTrue(store.contains("LearningPnlSanitizer.inspectAccountingTrade8167(t, \"TradeHistoryStore.isValidAccountingTrade\", emit = false)"))
        assertFalse("canonical accounting must not keep the obsolete +100000% poison ceiling", store.contains("t.pnlPct > 100_000.0"))
        assertTrue(store.contains("TRADE_ACCOUNTING_QUARANTINED"))
        assertTrue(store.contains("CloseOutcomeLabelSanitizer.canonicalize(it, emit = false)") && store.contains("filter { isValidAccountingTrade(it) }"))
        assertTrue(store.contains("TRADE_ACCOUNTING_LEGACY_ROW_FILTERED"))
        assertTrue(store.contains("TRADE_ACCOUNTING_BULK_QUARANTINED"))
        assertTrue(store.contains("TRADE_ACCOUNTING_DB_INIT_FILTERED"))
        assertTrue(store.contains("TRADE_ACCOUNTING_PREFS_MIGRATION_FILTERED"))
        // 8794: quarantine still applies to 24h rows, but outside the
        // journal monitor. A source-level assertion must not require the
        // now-unsafe in-lock `trades.filter` spelling.
        assertTrue(store.contains("validationSnapshot8794().filter { it.ts >= midnight && isValidAccountingTrade(it) }"))
        assertFalse("invalid accounting rows must not still be persisted after warning", store.contains("PARTIAL_SELL_INVALID_ACCOUNTING mint="))

        val journal = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeJournal.kt").readText()
        val journalActivity = java.io.File("src/main/kotlin/com/lifecyclebot/ui/JournalActivity.kt").readText()
        assertTrue(journal.contains("TradeHistoryStore.isValidAccountingTrade(t)"))
        assertFalse("avg win must not mask impossible rows with a 100000% cap", journal.contains("coerceAtMost(100000.0)"))

        val activity = java.io.File("src/main/kotlin/com/lifecyclebot/ui/JournalActivity.kt").readText()
        assertTrue(activity.contains("isValidJournalAccounting"))
        assertTrue(activity.contains("filter { com.lifecyclebot.engine.TradeHistoryStore.isValidAccountingTrade(it) }"))
        assertTrue(activity.contains("val validEntries = allEntries.filter { isValidJournalAccounting(it) }"))
    }


    @Test
    fun live_deadness_must_not_hide_behind_no_open_committed_or_paper_shadow() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("emitLiveBuyFail"))
        assertTrue(exec.contains("NO_OPEN_COMMITTED_AFTER_LIVEBUY_OBSERVED"))
        assertTrue(exec.contains("LIVE_BUY_FAIL_"))
        assertFalse("outer no-open observation must not double-count as LIVE_BUY_FAIL", exec.contains("emitLiveBuyFail(ts, liveSol, \"NO_OPEN_COMMITTED_AFTER_LIVEBUY\")"))

        val guard = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutionRouteGuard.kt").readText()
        assertTrue(guard.contains("PAPER_ROUTE_BLOCKED_IN_LIVE_USE_SHADOW_PATH"))
        assertFalse("paperBuy must not be allowed in LIVE just because shadowPaperEnabled is true", guard.contains("SHADOW_ALLOWED_IN_LIVE"))
        assertTrue(guard.contains("runShadowPaperBuy"))

        val stack = java.io.File("src/main/kotlin/com/lifecyclebot/engine/execution/MemeExecutionRouteStack.kt").readText()
        assertTrue(stack.contains("sideEffectLight: Boolean = true"))
        assertTrue(stack.contains("if (!context.sideEffectLight && !s.supported)"))
        assertTrue(stack.contains("if (!context.sideEffectLight) senderProviders.forEach") && stack.contains("adapterWired="))

        val report = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(report.contains("MODE CONTAMINATION CHECK"))
        assertTrue("Live buy fail reasons must be report-visible", report.contains("liveBuyFailReasonCounts") && report.contains("Top BUY fail reasons") && report.contains("EXEC_LIVE_BUY_FAIL_REASONS"))
        assertFalse("Report must not claim paper is firing live from cumulative stale counters", report.contains("paper trades are firing during live"))
    }


    @Test
    fun live_buy_and_jupiter_fee_contracts_do_not_recreate_sell_only_deadlock() {
        val jupiter = java.io.File("src/main/kotlin/com/lifecyclebot/network/JupiterApi.kt").readText()
        // V5.0.7250 — Jupiter /swap encodes one prioritization mode (CU price for Sender builds, "auto" otherwise);
        // the Helius tip is appended locally by HeliusSenderEnvelope7250, never sent to Jupiter alongside it.
        assertTrue(jupiter.contains("can encode one prioritization mode") && jupiter.contains("HeliusSenderEnvelope7250 appends the tip locally before signing"))
        assertTrue(jupiter.contains("put(\"prioritizationFeeLamports\", \"auto\")"))
        assertFalse("Jupiter builds must not send a Jito tip alongside the CU price", jupiter.contains("jitoTipLamports"))

        val host = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        assertTrue(host.contains("live buy handoff must not depend on Position.isOpen"))
        assertTrue(host.contains("if (pos.qtyToken <= 0.0)"))
        assertFalse("recordBuyConfirmed must not early-return on !isOpen; pendingVerify live buys must be tracked", host.contains("if (!ts.position.isOpen) return"))
        assertTrue(host.contains("pendingVerify=${'$'}{pos.pendingVerify}"))
    }


    @Test
    fun sell_only_safe_mode_uses_blocking_close_leases_not_idle_backoff_leases() {
        val closeLease = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/CloseLease.kt").readText()
        assertTrue(closeLease.contains("fun activeBlockingLeaseCount()"))
        // V5.0.3915 — operator dump 06-19 19:28: the previous semantic
        // (l.inFlight || now >= l.nextEligibleMs) made idle-backoff leases
        // count as blocking forever (until 10-min TTL), permanently arming
        // SellOnlySafeMode and producing ADMISSION_GATE:SELL_ONLY_SAFE_MODE=337
        // with LIVE BUY ok/fail = 0/482. Correct semantic: only inFlight=true
        // counts as blocking; idle residue is reaped after 60s.
        assertTrue(closeLease.contains("(now - l.acquiredMs < LEASE_TTL_MS) && l.inFlight"))
        assertFalse(
            "SellOnlySafeMode must not see idle-backoff leases as pending sell pressure",
            closeLease.contains("l.inFlight || now >= l.nextEligibleMs"),
        )
        assertTrue(closeLease.contains("fun reapResidue"))
        assertTrue(closeLease.contains("RESIDUE_REAP_MS"))
        assertTrue(closeLease.contains("SELL_LEASE_RESIDUE_REAPED"))

        val snapshot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeStateSnapshot.kt").readText()
        assertTrue(snapshot.contains("CloseLease.activeBlockingLeaseCount()"))
        assertFalse("SellOnlySafeMode must not use diagnostic activeLeaseCount as pendingSellQueue", snapshot.contains("val pendingSell = try { com.lifecyclebot.engine.sell.CloseLease.activeLeaseCount()"))
    }


    @Test
    fun live_transfer_audit_and_snapshot_do_not_report_stale_live_deadness() {
        val snapshot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeStateSnapshot.kt").readText()
        assertTrue(snapshot.contains("HostWalletTokenTracker.getActuallyHeldMints()"))
        assertTrue(snapshot.contains("TokenLifecycleTracker.liveMemeOpenCount()") && snapshot.contains("cleanup/reconcile inputs elsewhere, never live-open truth here"))
        assertTrue(snapshot.contains("val managedLiveOpen = maxOf(localLiveOpen, hostOpen, lifecyclePendingConfirmed, lifecycleOpen)"))
        assertTrue(snapshot.contains("confirmed-pending buys remain counted"))

        val audit = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveTransferAudit.kt").readText()
        assertTrue(audit.contains("execLiveBuyOk"))
        assertTrue(audit.contains("execLiveSellOk"))
        assertTrue(audit.contains("do not emit the impossible blocker after live execution"))
        assertTrue(audit.contains("fdgLiveAllow <= 0L && execLiveAttempt <= 0L && execLiveBuyOk <= 0L && execLiveSellOk <= 0L"))
    }


    @Test
    fun scanner_active_truth_comes_from_recent_raw_callbacks_not_heartbeat_only() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("scanner-active source truth"))
        assertTrue(bot.contains("BotRuntimeController.markScannerActive(startBotScannerGen, true)"))

        val pipe = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(pipe.contains("fun scannerRecentlyActive"))
        assertTrue(pipe.contains("PHASE/SCAN_CB"))
        assertTrue(pipe.contains("PHASE/INTAKE"))

        val guardian = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InvariantGuardian.kt").readText()
        assertTrue(guardian.contains("scannerRecentlyFed"))
        assertTrue(guardian.contains("no recent SCAN_CB/INTAKE pulse"))
    }

    @Test
    fun runtime_root_cause_uses_current_faults_not_stale_recent_faults() {
        val doctor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeDoctor.kt").readText()
        assertTrue(doctor.contains("current faults only"))
        assertTrue(doctor.contains("invariantFaults = faults"))
        assertTrue(doctor.contains("fun currentFaults()"))

        val report = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        // V5.0.8214 — current = fresh AND same runtime state; older faults print only as HISTORICAL_FAULTS_8214.
        assertTrue(report.contains("RuntimeDoctor.faultsForReport8214(loopNow8214)"))
        assertTrue(report.contains("if (rf8214 != null && rf8214.current) {"))
        assertTrue(report.contains("HISTORICAL_FAULTS_8214"))
        assertFalse("Root cause line must not print stale recent RuntimeDoctor history", report.contains("RuntimeDoctor.recentFaults()"))
    }


    @Test
    fun v3_live_handoff_requires_exact_canonical_fdg_intent() {
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val v3Buy = exec.substringAfter("fun v3Buy(").substringBefore("\n    fun ")
        assertTrue(gate.contains("recordFdgAndGetIntent6533") && gate.contains("allowTrunkExecutionHandoff6533"))
        // V5.0.7835 — the V3 intent is the one sealed by TradeAuthorizer, so the handoff is finality-prechecked.
        assertTrue(bot.contains("val intent = auth.executionIntent7835") && bot.contains("intent.canonicalLane != \"CORE\"") && bot.contains("intent.candidateVersion != version") && bot.contains("attemptId = intent.attemptId") && bot.contains("CORE_NATIVE_FDG_REFUSED_8527"))
        assertTrue(v3Buy.contains("V3_BUY_REJECTED_NO_EXACT_INTENT_6533"))
        assertFalse(v3Buy.contains("recentAllowedAttemptIdAnyLane"))
        assertFalse("Executor must not emit generic NO_FINAL_BUY_CANDIDATE", exec.contains("reason=FINALITY_BLOCK:NO_FINAL_BUY_CANDIDATE"))
    }

    @Test
    fun source_balance_demotion_preserves_intake_liquidity_metadata() {
        val registry = java.io.File("src/main/kotlin/com/lifecyclebot/engine/GlobalTradeRegistry.kt").readText()
        assertTrue(registry.contains("var initialLiquidityUsd"))
        assertTrue(registry.contains("var initialConfidence"))
        // superseded by V5.0.8418 — max-take kept a drained pool's historical figure; the newest positive intake replaces it.
        assertTrue(registry.contains("if (initialLiquidityUsd.isFinite() && initialLiquidityUsd > 0.0) existing.initialLiquidityUsd = initialLiquidityUsd"))

        val service = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(service.contains("initialLiquidityUsd = liquidityUsd"))
        assertTrue(service.contains("confidence = confidence"))
        assertTrue(service.contains("do not fabricate zero-liquidity probation rows"))
        assertTrue(service.contains("val demoteLiq"))
        assertTrue("Fresh NO_PAIR rows must stay hot for hydration before aged demotion", service.contains("INTAKE_NO_PAIR_HELD_HOT_FOR_HYDRATION") && service.contains("NO_PAIR_NO_FALLBACK_AGED") && service.contains("processCount >= 4") && service.contains("ageMs > 120_000L"))
        assertTrue("NO_PAIR probation rows must not timeout-promote back to hot loop without price/source proof", registry.contains("NO_PAIR_TIMEOUT_HELD") && registry.contains("PROBATION_TIMEOUT_HELD_NO_PAIR") && registry.contains("entry.source.contains(\"NO_PAIR_NO_FALLBACK\""))
        val demotionBlock = service.substringAfter("do not fabricate zero-liquidity probation rows").substringBefore("toRemove6968.add(entry.mint)")
        assertTrue(demotionBlock.contains("SOURCE_BALANCE_PUMP_DOMINANCE_") && demotionBlock.contains("liquidityUsd = demoteLiq"))
        assertFalse(
            "Source-balance demotion must not hardcode liq=0 for real-liq intake",
            demotionBlock.contains("liquidityUsd = 0.0") ||
                demotionBlock.contains("confidence = 0") ||
                demotionBlock.contains("isEstimatedLiquidity = true")
        )
    }


    @Test
    fun live_profit_sells_reject_generic_txparse_during_rpc_indexing_gap() {
        val auth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(auth.contains("fun resolveForExit"))
        assertTrue(auth.contains("isProfitProtectExitReason"))
        assertTrue(auth.contains("PARTIAL_TAKE_PROFIT"))
        assertTrue(auth.contains("CAPITAL_RECOVERY"))
        assertTrue(auth.contains("BALANCE_PROOF_REJECTED reason=GENERIC_TX_PARSE_NOT_OWNER_FILTERED"))
        assertTrue(auth.contains("WALLET_TOKEN_READ_INDETERMINATE"))
        assertFalse("Generic TX_PARSE must not bypass sell broadcast authority", auth.contains("TX_PARSE_BROADCAST_BYPASS"))
        assertTrue(exec.contains("resolveForExit(ts.mint, wallet, reason)"))
        assertTrue(exec.contains("SELL_WAITING_BALANCE_PROOF"))
        assertTrue(exec.contains("CloseLease.release(ts.mint"))
    }


    @Test
    fun paper_stale_price_timeout_does_not_fabricate_a_scratch_fill() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(bot.contains("PAPER_STALE_ZOMBIE_SCRATCH_EXIT"))
        // V5.0.7246 — the paper stale timeout no longer scratches; it holds open and refreshes only.
        assertTrue(bot.contains("HELD_STALE_TIMEOUT_REFRESH_ONLY_7246"))
        assertTrue(bot.contains("staleLivePriceThreshMs + 60_000L"))
        assertTrue(bot.contains("cfg.paperMode && livePriceAgeMs > paperStaleTimeoutMs"))
        assertTrue(bot.contains("Live keeps the existing"))
        assertTrue(exec.contains("SCRATCH"))
        assertFalse("Exit labels must not synthesize fill prices", exec.contains("fun parsePaperExitClamp("))
        // superseded by V5.0.8418 — paperSell's close arithmetic moved unchanged into PaperFillCore8418.close8418.
        assertTrue(exec.contains("PaperFillCore8418.close8418(") && java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/PaperFillCore8418.kt").readText().contains("val priceDerivedPnlPct = pct(entryPrice, effectivePrice)"))
    }




    @Test
    fun live_buy_recalculates_sol_spend_at_processor_boundaries_and_senders_do_not_size() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val planner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ProcessorAmountPlanner.kt").readText()
        val amountPlanningSurface = exec + "\n" + planner

        assertFalse("Executor must not keep duplicate buy plan wrapper", exec.contains("data class ProcessorBuyPlan"))
        assertTrue(planner.contains("data class BuyPlan"))
        assertTrue(exec.contains(": ProcessorAmountPlanner.BuyPlan?"))
        assertTrue(amountPlanningSurface.contains("BUY_PROCESSOR_AMOUNT_RECALCULATED"))
        assertTrue(exec.contains("ProcessorAmountPlanner.planBuy"))
        listOf(
            "PUMPPORTAL_BUY", "PUMPPORTAL_BUY_INTERNAL", "JUPITER_ULTRA_METIS_BUY",
            "PUMPPORTAL_TOP_UP", "JUPITER_ULTRA_METIS_TOP_UP"
        ).forEach { label -> assertTrue("missing buy processor recalc label: $label", amountPlanningSurface.contains(label)) }

        assertTrue(amountPlanningSurface.contains("PumpPortal") || amountPlanningSurface.contains("PUMPPORTAL"))
        assertTrue(amountPlanningSurface.contains("Jupiter Ultra") || amountPlanningSurface.contains("JUPITER_ULTRA"))
        // superseded by V5.0.9235 — the planner reads the wallet's planning balance: the last read up to 30 s old, cleared by every send of ours, else a fresh getSolBalance()
        assertTrue("ProcessorAmountPlanner must refresh wallet SOL before senders quote/build", planner.contains("wallet.planningSolBalance9235()") &&
            java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText().substringAfter("fun planningSolBalance9235(): Double {").substringBefore("\n    }").contains("return getSolBalance()"))
        assertFalse("PumpPortal buy builder must not receive stale caller solAmount", exec.contains("solAmount       = solAmount"))
        assertFalse("Jupiter live-buy quote must not use stale liveBuy lamports after PumpPortal fallback", exec.contains("JupiterApi.SOL_MINT, ts.mint, lamports"))
    }

    @Test
    fun live_sell_balance_authority_rejects_generic_txparse_and_false_closed() {
        val sellAuth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val doctor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InvariantGuardian.kt").readText()

        assertTrue(sellAuth.contains("data class BalanceProof") || java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/BalanceProof.kt").readText().contains("data class BalanceProof"))
        assertTrue(sellAuth.contains("BALANCE_PROOF_REJECTED reason=GENERIC_TX_PARSE_NOT_OWNER_FILTERED"))
        assertTrue(sellAuth.contains("WALLET_TOKEN_READ_INDETERMINATE"))
        assertFalse("RPC empty must not fall back to TX_PARSE confirmed balance", sellAuth.contains("return tryFreshTxParseFallback(mint) ?: Resolution.Unknown"))
        assertFalse("TX_PARSE must not be broadcast bypass", sellAuth.contains("TX_PARSE_BROADCAST_BYPASS"))

        assertTrue(tracker.contains("STALE_RECOVERY_UNPROVEN"))
        assertTrue(tracker.contains("NO_CURRENT_HELD_PROOF"))
        assertTrue(tracker.contains("recordBuyConfirmedWithProof"))
        assertTrue(tracker.contains("CLOSED_REJECTED_NO_SIGNATURE_NO_ZERO_PROOF"))
        assertFalse("No-signature txparse must not stamp CLOSED", tracker.contains("CLOSED_BY_TX_PARSE_NO_SIGNATURE"))

        assertTrue(exec.contains("OWNER_DELTA_PROOF"))
        assertFalse(exec.contains("OPEN_SELL_FAILED_NO_SIGNATURE_RETRYING"))
        assertTrue(exec.contains("PUMPPORTAL_PARTIAL") || exec.contains("JUPITER_ULTRA_METIS_PARTIAL"))
        assertFalse("PumpPortal partial skip must not be a no-signature failure", exec.contains("SEV_PUMPPORTAL_PARTIAL_BLOCKED"))
        assertFalse("Host tracker must not be sell quantity authority", exec.contains("SELL_QTY_SOURCE=HOST_TRACKER"))

        assertTrue(doctor.contains("LIVE_SELL_NO_FINALITY"))
        assertTrue(doctor.contains("falseTxParseClosed"))
    }


    @Test
    fun live_buy_committed_open_result_drives_wallet_lock() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val planner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ProcessorAmountPlanner.kt").readText()

        assertTrue(exec.contains("private fun liveBuy"))
        assertTrue(exec.contains("): Boolean {    // V5.9.386"))
        assertTrue(exec.contains("submitted live-open liability"))
        assertTrue(exec.contains("LIVE_BUY_PROOF_SIDE_EFFECTS_COMMITTED_6637"))
        assertTrue("generic meme spine must call liveBuy with named args so laneTag survives into live lane/journal stamping",
            exec.contains("val liveOpened = liveBuy(") &&
                exec.contains("sol = liveSol") &&
                exec.contains("layerTag = laneTag.takeIf { it.isNotBlank() && it != \"STANDARD\" } ?: \"\"") &&
                exec.contains("resolvedInputLaneForPivot = resolveExecutionLane(ts, identity)"))
        assertTrue(exec.contains("LIVE_OPEN_COMMITTED_LOCK_RECORDED"))
        assertTrue(exec.contains("pendingLiveCommit"))
        assertTrue(exec.contains("if (liveOpened || positionDidOpen(ts) || pendingLiveCommit)"))
        assertTrue(exec.contains("LIVE_BUY_PENDING_COMMIT_ACCEPTED"))
        assertTrue(exec.contains("return true"))
        assertTrue(exec.contains("return false"))

        assertTrue(planner.contains("object ProcessorAmountPlanner"))
        assertTrue(planner.contains("data class BuyPlan"))
        assertTrue(planner.contains("data class SellPlan"))
        assertTrue(planner.contains("fun planBuy"))
        assertTrue(planner.contains("fun planSellFromConfirmed"))
        assertTrue(exec.contains("ProcessorAmountPlanner.planBuy"))
        assertTrue(exec.contains("ProcessorAmountPlanner.planSell("))
    }


    @Test
    fun balance_unknown_does_not_requeue_or_hold_blocking_lease() {
        // V5.0.3746 — operator spec items 1, 4, 5, 7, 9, 11.
        // BALANCE_UNKNOWN must hand the mint to BalanceProofPoller via the
        // WAITING_BALANCE_PROOF state — it MUST NOT enter PendingSellQueue
        // (which emits SELL_RETRY_TEMPORARY_ONLY) and MUST NOT re-acquire a
        // close lease on the next exit tick.
        val waitState = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/BalanceProofWaitState.kt").readText()
        val poller    = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/BalanceProofPoller.kt").readText()
        val exec      = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val lease     = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/CloseLease.kt").readText()
        val service   = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val forensics = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellForensics.kt").readText()
        val doctor    = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InvariantGuardian.kt").readText()

        // The wait registry exists and exposes the required surface.
        assertTrue(waitState.contains("object BalanceProofWaitState"))
        assertTrue(waitState.contains("fun markWaiting"))
        assertTrue(waitState.contains("fun isWaiting"))
        assertTrue(waitState.contains("fun scheduleNextPoll"))
        assertTrue(waitState.contains("fun recordZeroRead"))
        assertTrue(waitState.contains("BALANCE_WAIT_MERGE"))

        // The poller is wired and uses the SellAmountAuthority + waitState pipeline.
        assertTrue(poller.contains("object BalanceProofPoller"))
        assertTrue(poller.contains("SellAmountAuthority.resolve"))
        assertTrue(poller.contains("BALANCE_PROOF_READY"))
        assertTrue(poller.contains("ZERO_BALANCE_CONFIRMED"))
        assertTrue(poller.contains("BalanceProofWaitState.clear"))

        // Forensic counter constants exist.
        assertTrue(forensics.contains("SELL_WAITING_BALANCE_PROOF"))
        assertTrue(forensics.contains("BALANCE_PROOF_POLL_SCHEDULED"))
        assertTrue(forensics.contains("BALANCE_PROOF_STILL_UNKNOWN"))
        assertTrue(forensics.contains("BALANCE_PROOF_READY"))
        assertTrue(forensics.contains("ZERO_BALANCE_CONFIRMED"))
        assertTrue(forensics.contains("EXEC_LIVE_SELL_WAITING_BALANCE_PROOF"))
        assertTrue(forensics.contains("EXEC_LIVE_SELL_FINALIZED"))
        assertTrue(forensics.contains("EXEC_LIVE_SELL_ROUTE_FAILED_NO_SIGNATURE"))

        // SellResult.WAITING_BALANCE_PROOF must exist and be handled.
        assertEquals("WAITING_BALANCE_PROOF", Executor.SellResult.WAITING_BALANCE_PROOF.name)
        assertTrue(exec.contains("SellResult.WAITING_BALANCE_PROOF ->"))
        // requestSell short-circuits on the wait state, no lease re-acquired.
        assertTrue(exec.contains("BalanceProofWaitState.isWaiting(ts.mint)"))
        assertTrue(exec.contains("return SellResult.WAITING_BALANCE_PROOF"))

        // CloseLease.acquire must short-circuit when the mint is in proof wait.
        assertTrue(lease.contains("BalanceProofWaitState.isWaiting(mint)"))
        assertTrue(lease.contains("SELL_LEASE_DEFERRED_PROOF_WAIT"))

        // BotService wires the poller with both proof-ready and zero-confirmed callbacks.
        assertTrue(service.contains("BalanceProofPoller.start"))
        assertTrue(service.contains("onProofReady"))
        assertTrue(service.contains("onZeroConfirmed"))

        // Doctor knows about both subfaults.
        assertTrue(doctor.contains("BALANCE_UNKNOWN_REQUEUE_LOOP"))
        assertTrue(doctor.contains("CLOSE_LEASE_LEAK_AFTER_NO_SIGNATURE"))
        assertTrue(doctor.contains("waitingBalanceProof"))
        assertTrue("Doctor noSig must be recent-window based, not permanently red from cumulative session history", doctor.contains("cumulativeNoSig") && doctor.contains("recentCutoffMs") && doctor.contains("recentEvents?.count"))
    }


    @Test
    fun live_position_finality_state_machine_never_closes_unknown_or_no_signature() {
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        val ledger = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PositionCloseLedger.kt").readText()
        val service = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val proofState = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/BalanceProofState.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()

        assertTrue(proofState.contains("data class PositiveBalanceProof"))
        assertTrue(proofState.contains("data class ZeroBalanceProof"))
        assertTrue(proofState.contains("data class UnknownBalanceProof"))
        assertTrue(proofState.contains("data class StalePositiveBalanceProof"))
        assertTrue(proofState.contains("UNKNOWN is intentionally not ZERO"))

        val sellAuthority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        assertTrue(sellAuthority.contains("WALLET_TOKEN_READ_INDETERMINATE"))
        assertTrue(sellAuthority.contains("BALANCE_UNKNOWN reason=MINT_ABSENT_FROM_ONE_PROVIDER"))
        assertTrue(sellAuthority.contains("TRUSTED_WALLET_ZERO"))
        assertTrue(sellAuthority.contains("BALANCE_RPC_CONFIRMED_DUST_ZERO"))
        assertFalse("trusted current wallet zero must not stay unknown", sellAuthority.contains("BALANCE_UNKNOWN reason=ONE_PROVIDER_ZERO"))
        assertTrue(sellAuthority.contains("STALE_TRACKER_RAW_NOT_CURRENT_WALLET_AUTHORITY"))
        assertTrue(sellAuthority.contains("HostWalletTokenTracker.getEntry"))
        assertFalse("one provider missing mint must not be zero", sellAuthority.contains("mint NOT in the map AND map is non-empty → genuine zero"))

        assertTrue(tracker.contains("markNoCurrentHeldProof"))
        assertTrue(tracker.contains("RPC_EMPTY_MAP_MINT_ABSENT"))
        assertTrue(tracker.contains("NO_CURRENT_HELD_PROOF"))
        assertTrue(tracker.contains("HISTORICAL_RAW_NOT_CURRENT_HELD_PROOF"))
        assertTrue(tracker.contains("STALE_RECOVERY_UNPROVEN"))
        assertFalse("no current proof must not become open recovery", tracker.contains("OPEN_BALANCE_UNKNOWN_RECOVERY_REQUIRED"))
        assertTrue(tracker.contains("hasLastPositiveRaw(p)"))
        assertTrue(tracker.contains("isOpenForAccounting"))
        assertTrue(tracker.contains("p.zeroBalanceConfirmedByTwoProviders"))
        assertFalse("ghost reaper must not emit the old unverified close marker", tracker.contains("GHOST_REAPED zero-balance open row → CLOSED"))
        assertFalse("startup reconcile must not close live rows from a bare wallet=0", tracker.contains("STARTUP_GHOST_RECONCILE wallet=0 → CLOSED"))

        assertTrue(ledger.contains("POSITION_CLOSE_LEDGER_REJECTED"))
        assertTrue(ledger.contains("RPC_EMPTY_MAP"))
        assertTrue(ledger.contains("NO_SIGNATURE_UNLOCKED"))
        assertTrue(ledger.contains("STARTUP_GHOST_RECONCILE"))
        assertTrue(ledger.contains("GHOST_REAP_ZERO_BALANCE"))

        assertTrue(service.contains("confirmZeroBalanceClose"))
        assertTrue(service.contains("REAP_CLOSED_CONFIRMED_ZERO"))
        assertTrue(service.contains("REAP_SKIPPED_BALANCE_UNKNOWN"))
        assertFalse("poller must not close no-broadcast zero directly", service.contains("ZERO_BALANCE_CLOSED_NO_BROADCAST"))

        assertFalse(exec.contains("OPEN_SELL_FAILED_NO_SIGNATURE_RETRYING"))
        assertFalse("new runtime must not emit the old no-signature finality marker", exec.contains("\"SELL_ROUTE_FAILED_NO_SIGNATURE_UNLOCKED\""))
    }


    @Test
    fun crypto_alt_sidecar_does_not_break_meme_lane_isolation() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val auth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/EnabledTraderAuthority.kt").readText()
        val crypto = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        val plan = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TraderRuntimePlan6526.kt").readText()

        assertTrue(plan.contains("cryptoUniverseOn") && plan.contains("Trader.CRYPTO_ALT"))
        assertTrue(bot.contains("plan6526.enabledTraderSet()"))
        assertTrue(bot.contains("CryptoAltTrader.start"))
        assertTrue(bot.contains("CryptoAltTrader.setEnabled(cryptoUniverseOn"))
        assertTrue("V5.0.6526: Crypto Universe/Markets derivation now flows through TraderRuntimePlan6526",
            bot.contains("com.lifecyclebot.engine.truth.TraderRuntimePlan6526.from(") &&
            // V5.0.8797: the markets/perps lanes are retired; the plan no longer derives them, startup winds them down.
            bot.contains("RetiredMarkets8797.windDown(") &&
            bot.contains("plan6526.cryptoUniverseOn"))
        // V5.0.7828 — CYCLIC joined MEME_SPECIALISTS_7828, so it is no longer excluded from the internal meme layers.
        assertTrue("V5.0.4155: internal meme authority must include all specialist lanes",
            auth.contains("internalMemeLayers") && auth.contains("set - Trader.CRYPTO_ALT - internalMemeLayers") && auth.contains("Trader.QUALITY") && auth.contains("Trader.TREASURY") && auth.contains("Trader.PROJECT_SNIPER"))
        assertTrue(auth.contains("return laneSet.size == 1 && Trader.MEME in laneSet"))
        assertTrue(crypto.contains("operatorExplicitlyEnabled"))
        assertTrue(crypto.contains("cfg.cryptoAltsEnabled && cfg.marketsTraderEnabled"))
        assertTrue("V5.0.6015: CryptoAltTrader must honor EnabledTraderAuthority CRYPTO_ALT over stale market toggles", crypto.contains("authorityAllowsCrypto6015") && crypto.contains("Trader.CRYPTO_ALT in authority") && crypto.contains("!cfg.paperMode && !authorityAllowsCrypto6015") && crypto.contains("CRYPTO_PAPER_LEARN_EVERYTHING_ADMITTED_6553"))
    }


    @Test
    fun runtime_start_resets_mode_desync_writers() {
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeModeAuthority.kt").readText()
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()

        assertTrue(authority.contains("fun publishRuntimeStart"))
        assertTrue(authority.contains("executor = m"))
        assertTrue(authority.contains("pipeline = m"))
        assertTrue(collector.contains("fun resetModeCountersForRuntime"))
        assertTrue(collector.contains("fdgPaperAllow.set(0L)"))
        assertTrue(collector.contains("execPaperBuyOk.set(0L)"))
        assertTrue(bot.contains("publishRuntimeStart(startPaper, startAuto)"))
        assertTrue(bot.contains("resetModeCountersForRuntime(if (startPaper) \"PAPER\" else \"LIVE\")"))
        assertTrue(bot.contains("modeSynced=true"))
    }


    @Test
    fun live_sell_does_not_use_buy_tied_owner_delta_as_current_wallet_authority() {
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()

        assertTrue(authority.contains("Source.TX_META_OWNER_DELTA -> BalanceSource.UNKNOWN"))
        assertFalse("tx-meta must not be wallet-scan confirmed",
            authority.contains("Source.TX_META_OWNER_DELTA -> BalanceSource.WALLET_SCAN_CONFIRMED"))
        assertTrue(exec.contains("SellAmountAuthority.resolveForExit(ts.mint, wallet, reason)"))
        assertTrue(exec.contains("SellAmountAuthority.canBroadcastLiveOrEmergency"))
        assertTrue(exec.contains("exitReason: String = processor"))
        assertFalse("generic tx parse must not be blindly accepted", authority.contains("return tryFreshTxParseFallback(mint"))
    }

    @Test
    fun buy_sell_root_cause_trace_labels_are_wired() {
        val tracer = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutionRootCauseTrace.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val planner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ProcessorAmountPlanner.kt").readText()
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()

        listOf("EXEC_TRACE_BUY", "EXEC_TRACE_SELL", "EXEC_TRACE_AUTHORITY", "EXEC_TRACE_ROUTE", "EXEC_TRACE_FINALITY").forEach { label ->
            assertTrue("missing trace label $label", tracer.contains(label) || exec.contains(label) || planner.contains(label) || authority.contains(label))
        }
        assertTrue(exec.contains("DO_EXECUTE_BUY_DECISION"))
        assertTrue(exec.contains("LIVE_BUY_ENTRY"))
        assertTrue(exec.contains("DO_SELL_ENTRY"))
        assertTrue(exec.contains("LIVE_SELL_ENTRY"))
        assertTrue(planner.contains("BUY_PLAN_START"))
        assertTrue(planner.contains("SELL_PLAN_OK"))
        assertTrue(authority.contains("OWNER_DELTA_CACHE_RECORD"))
        assertTrue(authority.contains("BROADCAST_AUTH_ALLOW"))
        assertTrue(authority.contains("BROADCAST_AUTH_BLOCK"))
    }


    @Test
    fun live_sell_rpc_empty_precheck_uses_owner_delta_before_wait() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("LIVESELL_RPC_EMPTY_OWNER_DELTA_RECOVERED"))
        assertTrue(exec.contains("SellAmountAuthority.resolveForExit(ts.mint, wallet, reason)"))
        assertTrue(exec.contains("LIVESELL_WALLET_READ_INDETERMINATE"))
        assertTrue(exec.contains("REQUEST_SELL_BALANCE_WAIT_MERGE"))
        assertTrue(exec.contains("REQUEST_SELL_BALANCE_WAIT_PROOF_READY"))
        assertTrue(exec.contains("BalanceProofWaitState.clear(ts.mint, \"PROOF_READY_REQUESTSELL\")"))
        assertTrue(exec.indexOf("LIVESELL_RPC_EMPTY_OWNER_DELTA_RECOVERED") < exec.indexOf("LIVESELL_WALLET_READ_INDETERMINATE"))
    }



    @Test
    fun runtime_doctor_does_not_call_sell_path_dead_when_live_sells_are_journaling() {
        val inv = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InvariantGuardian.kt").readText()
        assertTrue("SELL_RECONCILER_DEAD must be proof-aware, not a stale flag only", inv.contains("liveSellPathHasProof") && inv.contains("TRADEJRNL_REC_LIVE") && inv.contains("!liveSellPathHasProof"))
    }
    @Test
    fun live_balance_authority_and_reconciler_contracts_are_wired() {
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val inv = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InvariantGuardian.kt").readText()

        assertTrue("empty wallet map must stay UNKNOWN", authority.contains("if (balances.isEmpty())"))
        assertTrue(authority.contains("return Resolution.Unknown"))
        assertTrue("non-empty map mint miss is the zero path", authority.contains("MINT_ABSENT_FROM_ONE_PROVIDER"))
        assertTrue(exec.contains("SELL_QTY_SOURCE=BALANCE_UNKNOWN"))
        assertTrue(exec.contains("CloseLease.release(ts.mint, \"BALANCE_UNKNOWN_NO_SIGNATURE\")"))
        assertTrue(bot.contains("SellReconciler.start"))
        assertTrue(bot.contains("sellTrigger = { mint, symbol, balance ->"))
        assertTrue(bot.contains("LiveWalletReconciler.start { WalletManager.getWallet() }"))
        assertTrue(inv.contains("reconciler.totalChecked=0 while canonicalOpen"))
        assertTrue(inv.contains("BUY_PENDING_BALANCE_PROOF_STALE"))
        assertTrue(inv.contains("staleBuyPendingBalanceProof > 0"))
    }


    @Test
    fun balance_proof_zero_finality_sets_tracker_independent_zero_before_close() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        val poller = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/BalanceProofPoller.kt").readText()
        val reconciler = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/LiveWalletReconciler.kt").readText()

        assertTrue(poller.contains("ZERO_BALANCE_CONFIRMED"))
        assertTrue(bot.contains("recordIndependentZeroBalanceProof"))
        val zeroCallback = bot.substring(bot.indexOf("recordIndependentZeroBalanceProof")).take(900)
        assertTrue(zeroCallback.contains("recordIndependentZeroBalanceProof"))
        assertTrue(zeroCallback.contains("confirmZeroBalanceClose"))
        assertTrue(zeroCallback.indexOf("recordIndependentZeroBalanceProof") < zeroCallback.indexOf("confirmZeroBalanceClose"))
        assertTrue(tracker.contains("fun recordIndependentZeroBalanceProof"))
        assertTrue(tracker.contains("zeroBalanceConfirmedByTwoProviders = true"))
        assertTrue(tracker.contains("INDEPENDENT_ZERO_BALANCE_PROOF"))
        assertTrue(reconciler.contains("RECONCILER_ABSENT_TRACKED_CHECKED"))
    }


    @Test
    fun confirmed_buy_pending_wallet_proof_stays_visible_and_sell_managed() {
        val models = java.io.File("src/main/kotlin/com/lifecyclebot/data/Models.kt").readText()
        val host = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        val lifecycle = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenLifecycleTracker.kt").readText()
        val snap = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeStateSnapshot.kt").readText()
        val doctor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InvariantGuardian.kt").readText()

        assertTrue(models.contains("confirmed live buys must be visible/sell-managed"))
        assertTrue(models.contains("return true"))
        assertTrue(host.contains("CONFIRMED_PENDING_BALANCE"))
        assertTrue(host.contains("qtySource=ESTIMATED_PENDING_WALLET_PROOF"))
        assertTrue(host.contains("hasFreshBuyLiability"))
        assertTrue(host.contains("CAP_FRESH_BUY_LIABILITY_MS"))
        assertTrue(host.contains("isCapCountable(p)"))
        assertFalse("pending visibility must not depend on stale raw as cap truth", host.contains("isOpenForAccounting(it) && hasLastPositiveRaw(it)"))
        assertTrue(lifecycle.contains("CONFIRMED_PENDING_BALANCE"))
        assertFalse("liveMemeOpenCount must not require positive wallet qty only", lifecycle.contains("r.currentWalletTokenQty > DUST_UI_THRESHOLD &&\n                r.status != Status.RECONCILE_FAILED"))
        assertTrue(snap.contains("TokenLifecycleTracker.liveMemeOpenCount()") && snap.contains("raw TokenLifecycleTracker.openCount() includes stale"))
        assertTrue(snap.contains("val managedLiveOpen = maxOf(localLiveOpen, hostOpen, lifecyclePendingConfirmed, lifecycleOpen)"))
        assertTrue(snap.contains("canonical LIVE truth is MANAGED live truth"))
        assertTrue(doctor.contains("RECONCILER_BLIND_CRITICAL"))
        assertTrue(doctor.contains("LIVE_BUY_CONFIRMED_NOT_VISIBLE_CRITICAL"))
    }


    @Test
    fun wallet_token_rpc_uses_valid_getTokenAccountsByOwner_shape_and_never_timeout_empty() {
        val wallet = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        assertTrue(wallet.contains("getTokenAccountsWithDecimalsStrict"))
        assertTrue(wallet.contains("WALLET_TOKEN_READ_INDETERMINATE"))
        assertTrue(wallet.contains("TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"))
        assertFalse("do not resurrect the fake Token-2022 program id", wallet.contains("TokenzQdBNbequivDy2Cv5VhM9xAZWQ8HHv2Q3ZUVV1"))
        assertTrue(wallet.contains("rpcTokenAccountsByOwnerFiltered(JSONObject().put(\"programId\", programId), programId)") && wallet.contains(".put(\"method\", \"getTokenAccountsByOwner\")"))
        assertTrue(wallet.contains(".put(\"encoding\", \"jsonParsed\")"))
        assertFalse("bounded wallet token reads must never manufacture empty wallet on timeout", wallet.contains("returning empty map (RPC-EMPTY rescue path)"))
        assertFalse("bounded timeout must throw indeterminate, not emptyMap", wallet.contains("catch (_: java.util.concurrent.TimeoutException)"))
        assertTrue(wallet.contains("throw RuntimeException(\"wallet token snapshot timeout"))
    }



    @Test
    fun all_live_trading_fee_paths_pool_before_sending() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val markets = java.io.File("src/main/kotlin/com/lifecyclebot/perps/MarketsLiveExecutor.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val accumulator = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FeeAccumulator.kt").readText()
        // superseded by V5.0.8418 — owner re-added the 0.5% BUY fee; sells keep no volume fee and the (now 1%) net-profit
        // fee settles at terminal close. The buy fee pools through BuyAppFee8418 -> FeeAccumulator.accrue, never inline sends.
        val buyFee8418 = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BuyAppFee8418.kt").readText()
        assertTrue("V5.0.8418: sells pay no volume fee; buys pay the app fee through the pooled accumulator",
            exec.contains("MEME_TRADING_FEE_PERCENT = 0.0") && !exec.contains("sendFeeSplit(") && !exec.contains("FeeAccumulator.accrue") &&
                exec.contains("BuyAppFee8418.chargeLiveBuy8418(") && buyFee8418.contains("FeeAccumulator.accrue(dest, sol, tag)"))
        // V5.0.6060 — operator directive: revert daily batching, transfer fees per-cycle live.
        // FeeAccumulator still exists as a per-cycle safety net (transient send failures fall
        // into FeeRetryQueue) but the threshold is now sub-cent so tryFlush() drains every
        // scan cycle rather than holding to 1 SOL. Golden tape must assert the LIVE behaviour.
        assertTrue("fee accumulator must be configured for live per-cycle transfer (V5.0.6060 revert)",
            accumulator.contains("DEFAULT_FLUSH_THRESHOLD_SOL = 0.0001") &&
            accumulator.contains("val totalPending") &&
            accumulator.contains("totalPending < flushThresholdSol") &&
            accumulator.contains("LIVE PER-CYCLE TRANSFER"))
        assertTrue("markets/perps fee collection must use the same pooled accumulator", markets.contains("CORE FEE POOL ALIGNMENT") && markets.contains("FeeAccumulator.accrue") && markets.contains("MARKETS_FEE_ACCUMULATED"))
        val marketsFeeFn = markets.substring(markets.indexOf("private suspend fun collectTradingFee"), markets.indexOf("totalFeesCollectedSol", markets.indexOf("private suspend fun collectTradingFee")))
        assertFalse("markets/perps fee collection must not send micro-fee transfers directly", marketsFeeFn.contains("wallet.sendSol"))
        assertTrue("bot loop must drain retry queue and flush accumulated fee buckets in live mode", bot.contains("FeeRetryQueue.drainFeeQueue(liveWallet)") && bot.contains("FeeAccumulator.tryFlush(liveWallet)"))
    }

    @Test
    fun live_transaction_fee_authority_uses_dynamic_sender_floor_everywhere() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val helperIdx = exec.indexOf("effectiveJitoTipLamports")
        assertTrue("fee authority helper missing", helperIdx >= 0)
        val helperEnd = exec.indexOf("private fun recalcBuyPlanForProcessor", helperIdx).takeIf { it > helperIdx } ?: exec.length
        val withoutHelper = exec.removeRange(helperIdx, helperEnd)
        assertFalse("live builders must not pass raw config jito tip", withoutHelper.contains("jitoTipLamports = c.jitoTipLamports"))
        assertFalse("live builders must not use static 200k without dynamic tip", withoutHelper.contains("maxOf(c.jitoTipLamports, 200_000L)"))
        assertFalse("live builders must not call dynamic tip ad hoc", withoutHelper.contains("getDynamicTip(c.jitoTipLamports)"))
        assertTrue(exec.contains("maxOf(dynamic, c.jitoTipLamports, 200_000L)"))
        assertTrue(exec.contains("effectiveJitoTipLamports(c, urgent = isDrainExit)"))
        assertTrue(exec.contains("effectiveJitoTipLamports(c, urgent = true)"))
    }


    @Test
    fun mux_report_recent_exec_rows_expose_lifecycle_entry_snapshot() {
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val store = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        assertTrue("recent exec rows must carry canonical positionId", collector.contains("val positionId: String = \"\""))
        assertTrue("recent exec rows must carry lane/mode-local attribution", collector.contains("val lane: String = \"\""))
        assertTrue("recent exec rows must carry entry snapshot", collector.contains("val entryPriceSnapshot: Double = 0.0"))
        assertTrue("recent exec rows must render pid", collector.contains(" pid=") && collector.contains("positionId.takeLast"))
        assertTrue("recent exec rows must render entry cost/qty/source", collector.contains(" cost=") && collector.contains(" qty=") && collector.contains(" src="))
        assertTrue("TradeHistoryStore must pass canonical positionId into mux report", store.contains("positionId = tradeToStore.positionId"))
        assertTrue("TradeHistoryStore must pass buy snapshot into mux report", store.contains("entryPriceSnapshot = tradeToStore.entryPriceSnapshot") && store.contains("entryCostSol = tradeToStore.entryCostSol"))
        assertFalse("mux report must not infer lifecycle only from mint/time", collector.contains("positionId = \"${'$'}{trade.ts}_${'$'}{trade.mint}\""))
    }

    @Test
    fun failed_tactic_pivots_seed_paper_lab_without_live_authority() {
        val switcher = java.io.File("src/main/kotlin/com/lifecyclebot/engine/learning/TacticSwitcher.kt").readText()
        val lab = java.io.File("src/main/kotlin/com/lifecyclebot/engine/lab/LlmLabEngine.kt").readText()
        assertTrue(switcher.contains("AUTONOMOUS_LAB_PIVOT_SEED"))
        assertTrue(switcher.contains("seedFromTacticFailure"))
        assertTrue(lab.contains("AUTONOMOUS_LAB_PIVOT_SEED"))
        assertTrue(lab.contains("fun seedFromTacticFailure"))
        assertTrue(lab.contains("status = LabStrategyStatus.ACTIVE"))
        assertTrue(lab.contains("sizingSol = 0.05"))
        assertTrue(lab.contains("ACTIVE lab paper experiment only; not promoted/live-authorized"))
        val seedStart = lab.indexOf("fun seedFromTacticFailure")
        val seedEnd = lab.indexOf("/** Permanently delete all archived strategies. */", seedStart).takeIf { it > seedStart } ?: lab.length
        val seedFn = lab.substring(seedStart, seedEnd)
        assertTrue("autopivot lab seed must create an ACTIVE paper experiment", seedFn.contains("status = LabStrategyStatus.ACTIVE"))
        assertFalse("autopivot lab seed must not auto-promote", seedFn.contains("LabStrategyStatus.PROMOTED"))
        assertFalse("autopivot lab seed must not request live approval", seedFn.contains("requestSingleLiveTrade") || seedFn.contains("addApproval") || seedFn.contains("grantLiveAuthority"))
        assertFalse("autopivot lab seed must not call an LLM", seedFn.contains("GeminiCopilot") || seedFn.contains("rawText"))
        assertFalse("autopivot lab seed must not call the main executor", seedFn.contains("executor.") || seedFn.contains("shitCoinBuy") || seedFn.contains("blueChipBuy"))
    }


    @Test
    fun tactic_switcher_pivots_strategies_never_disables_lanes() {
        val switcher = java.io.File("src/main/kotlin/com/lifecyclebot/engine/learning/TacticSwitcher.kt").readText()
        assertTrue(switcher.contains("POST-PIVOT FAIL-FAST"))
        assertTrue(switcher.contains("POST_PIVOT_FAST_MIN_SAMPLES = 4"))
        assertTrue(switcher.contains("post-pivot-fast"))
        assertTrue(switcher.contains("Rotate again; never"))
        assertFalse("tactic switcher must not disable lanes", switcher.contains("DISABLE_LANE") || switcher.contains("enabled = false"))
    }


    @Test
    fun lane_exit_tuner_tightens_low_wr_no_runner_bleeders() {
        val tuner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/learning/LaneExitTuner.kt").readText()
        assertTrue(tuner.contains("low-WR/no-runner bleed fix"))
        assertTrue(tuner.contains("wr < 0.20 && avgReal < 0.0 && avgPeak < 15.0 -> sl -= STEP * 2.0"))
        assertTrue(tuner.contains("val stopLeakClamp = slHitRate >= 0.35 && avgLoss <= -20.0"))
        assertTrue(tuner.contains("val slCap = if ((wr < 0.20 && avgReal < 0.0 && avgPeak < 15.0) || stopLeakClamp) 1.0 else SL_MAX"))
        assertFalse("low-WR no-runner lanes must not widen stops", tuner.contains("slHitRate >= 0.50 && avgPeak < 8.0 -> sl += STEP"))
    }


    @Test
    fun host_tracker_closes_absent_mint_after_two_nonempty_wallet_snapshots() {
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        assertTrue(tracker.contains("absent-mint zero proof ladder"))
        assertTrue(tracker.contains("if (walletMints.isNotEmpty())"))
        assertTrue(tracker.contains("ABSENT_MINT_ZERO_CONFIRM"))
        assertTrue(tracker.contains("p.zeroBalanceConfirmedByTwoProviders = true"))
        assertTrue(tracker.contains("CLOSED_BY_NONEMPTY_WALLET_MINT_ABSENT"))
        assertTrue(tracker.contains("CloseLease.release(mint"))
        assertTrue(tracker.contains("ZERO_BALANCE_CLOSE:"))
        assertTrue(tracker.contains("SellExecutionLocks.release(mint)"))
        assertTrue(tracker.contains("NONEMPTY_WALLET_MINT_ABSENT_ZERO_PENDING"))
        assertTrue(tracker.contains("FRESH_BUY_ABSENT_RECONCILE_DEFERRED"))
        assertFalse("non-empty absent snapshot must not be treated as RPC_EMPTY_MAP forever",
            tracker.contains("REAP_SKIPPED_BALANCE_UNKNOWN mint absent from one wallet snapshot — keeping open"))
    }


    @Test
    fun sell_reconciler_never_treats_indeterminate_wallet_read_as_empty() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellReconciler.kt").readText()
        assertTrue(src.contains("INDETERMINATE IS NOT EMPTY"))
        assertTrue(src.contains("RECONCILER_WALLET_READ_INDETERMINATE_SKIP"))
        assertTrue(src.contains("wallet read indeterminate; skipping zero-close pass"))
        assertFalse("wallet read failure must not synthesize an empty token map",
            src.contains("try { w.getTokenAccountsWithDecimalsBounded() } catch (_: Throwable) { emptyMap() }"))
    }


    @Test
    fun wallet_rpc_rejects_tls_trust_failures_without_bypass() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        assertTrue(src.contains("WALLET_RPC_TLS_REJECTED"))
        assertFalse(src.contains("WALLET_RPC_TLS_FALLBACK_USED"))
        assertFalse(src.contains("unsafeWalletRpcClient"))
        assertFalse(src.contains("hostnameVerifier"))
    }

    @Test
    fun sell_reconciler_debounces_real_absent_mint_zero_and_records_independent_proof() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellReconciler.kt").readText()
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        assertTrue(src.contains("RECONCILER_ZERO_OBSERVED"))
        assertTrue(src.contains("source=nonempty_wallet_absent"))
        assertTrue(src.contains("SELL_RECONCILER_NONEMPTY_SNAPSHOT"))
        assertTrue(src.contains("MINT_ABSENT_FROM_TOKEN_ACCOUNTS"))
        assertTrue(src.contains("pos.consecutiveZeroConfirms < 2"))
        assertTrue(tracker.contains("trustedTerminalZero"))
        assertTrue(tracker.contains("SELL_RECONCILER_NONEMPTY_SNAPSHOT"))
        assertTrue(tracker.contains("LIVE_POSITION_CLOSE_AUTHORITY"))
        assertTrue(tracker.contains("SELL_SIGNATURE_OR_META"))
    }


    @Test
    fun live_position_close_authority_blocks_duplicate_resell_after_broadcast() {
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/LivePositionCloseAuthority.kt").readText()
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val jobs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellJobRegistry.kt").readText()
        val queue = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PendingSellQueue.kt").readText()
        assertTrue(authority.contains("enum class State { OPEN_CONFIRMED, CLOSING_PENDING_SIG, CLOSING_UNKNOWN, CLOSING_CONFIRMED, CLOSED }"))
        assertTrue(authority.contains("fun preSellGuard"))
        assertTrue(authority.contains("fun markBroadcast"))
        assertTrue(authority.contains("fun finalizeClosed"))
        assertTrue(authority.contains("SELL_FINALIZED_ONCE"))
        assertTrue(executor.contains("REQUEST_SELL_SUPPRESSED_CLOSE_AUTHORITY"))
        assertTrue(executor.contains("LivePositionCloseAuthority.markBroadcast"))
        assertTrue(executor.contains("SELL_RETRY_SUPPRESSED_BROADCAST_PENDING_PROOF"))
        assertTrue(jobs.contains("CLOSING_UNKNOWN"))
        assertTrue(jobs.contains("STALE_SELL_LOCK_PROOF_REQUIRED"))
        assertTrue(queue.contains("PENDING_SELL_SUPPRESSED_CLOSING"))
        assertTrue(queue.contains("PENDING_SELL_PURGED_CLOSING_OR_CLOSED"))
    }

    @Test
    fun sell_lock_release_does_not_make_broadcasted_mint_retryable() {
        val jobs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellJobRegistry.kt").readText()
        assertTrue(jobs.contains("LivePositionCloseAuthority.markClosingUnknown"))
        assertTrue(jobs.contains("BROADCASTING, SellJobStatus.CONFIRMING, SellJobStatus.VERIFYING, SellJobStatus.CLOSING_UNKNOWN"))
        assertTrue(jobs.contains("Only pre-broadcast BUILDING jobs may become retryable"))
    }


    @Test
    fun android_network_security_config_is_wired_for_wallet_rpc_trust() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        val net = java.io.File("src/main/res/xml/network_security_config.xml").readText()
        assertTrue(manifest.contains("android:networkSecurityConfig=\"@xml/network_security_config\""))
        assertTrue(net.contains("<certificates src=\"system\""))
        assertFalse("transaction-signing traffic must not trust user-installed CAs", net.contains("<certificates src=\"user\""))
        assertTrue(net.contains("helius-rpc.com"))
        assertTrue(net.contains("solana.com"))
    }

    @Test
    fun sell_reconciler_zero_close_flows_through_live_position_close_authority() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellReconciler.kt").readText()
        assertTrue(src.contains("LivePositionCloseAuthority.finalizeClosed"))
        assertTrue(src.contains("RECONCILER_SELL_SIG_ZERO"))
        assertTrue(src.contains("RECONCILER_WALLET_ZERO"))
    }


    @Test
    fun balance_unknown_sell_wait_does_not_emit_no_signature_retrying() {
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        assertTrue(executor.contains("markSellWaitingBalanceProof"))
        assertFalse("balance unknown must not reopen tracker as no-signature retry",
            executor.contains("markSellNoSignatureUnlocked(ts.mint, ts.symbol, \"BALANCE_UNKNOWN"))
        assertTrue(tracker.contains("fun markSellWaitingBalanceProof"))
        assertTrue(tracker.contains("SELL_WAITING_BALANCE_PROOF_TRACKER"))
        assertTrue(tracker.contains("no_signature_counter=false"))
        assertTrue("Non-route sell waits must not auto-queue or emit noSig", executor.contains("isNonRouteSellWait") && executor.contains("SELL_RETRY_SUPPRESSED_NON_ROUTE_WAIT") && executor.contains("ACTIVE_SELL_SIG_IN_FLIGHT") && executor.contains("FAILURE_HISTORY_RECONCILER_WAIT"))
        val retryBlock = executor.substring(executor.indexOf("if (result == SellResult.FAILED_RETRYABLE)"), executor.indexOf("if (result == SellResult.WAITING_BALANCE_PROOF)"))
        assertTrue("Generic retry branch may enqueue, but must not emit runtime noSig finality side effects", retryBlock.contains("val nonRouteWait = isNonRouteSellWait(ts)") && retryBlock.indexOf("if (nonRouteWait)") < retryBlock.indexOf("else {") && retryBlock.indexOf("else {") < retryBlock.indexOf("PendingSellQueue.add") && retryBlock.contains("SELL_RETRY_ENQUEUED_NO_FINALITY_FAULT") && !retryBlock.contains("SellForensics.inc("))
    }

    @Test
    fun balance_proof_ready_is_cached_for_next_sell_attempt() {
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        val poller = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/BalanceProofPoller.kt").readText()
        assertTrue(authority.contains("PROOF_READY_CACHE_MS"))
        assertTrue(authority.contains("fun recordProofReady"))
        assertTrue(authority.contains("consumeProofReady"))
        assertTrue(authority.contains("BALANCE_PROOF_READY_CONSUMED"))
        assertTrue(poller.contains("SellAmountAuthority.recordProofReady"))
    }

    @Test
    fun wallet_authority_skips_cert_broken_public_rpc_endpoint() {
        val wallet = java.io.File("src/main/kotlin/com/lifecyclebot/engine/WalletManager.kt").readText()
        assertTrue(wallet.contains("sanitizeWalletRpcUrl"))
        assertTrue(wallet.contains("WALLET_RPC_ENDPOINT_SKIPPED_BAD_TLS"))
        assertFalse("cert-broken public-rpc must not remain in fallback authority rotation",
            wallet.contains("\"https://solana.public-rpc.com\",                    // Public RPC"))
    }


    @Test
    fun wallet_snapshot_requires_spl_but_token2022_is_additive() {
        val wallet = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        assertTrue(wallet.contains("rpcTokenAccountsByOwnerFast"))
        assertTrue(wallet.contains("walletRpcEndpointsForTokenSnapshot"))
        assertTrue(wallet.contains("if (!splProgramOk)"))
        assertTrue(wallet.contains("WALLET_TOKEN_2022_OPTIONAL_FAILED"))
        assertTrue(wallet.contains("action=continue_with_spl"))
        assertFalse("Token-2022 failure must not poison normal SPL wallet proof",
            wallet.contains("if (successCount < 2)"))
    }


    @Test
    fun wallet_snapshot_has_das_fallback_when_tokenkeg_rpc_fails() {
        val wallet = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        assertTrue(wallet.contains("heliusDasFungibleTokensByOwner"))
        assertTrue(wallet.contains("getAssetsByOwner"))
        assertTrue(wallet.contains("showFungible"))
        assertTrue(wallet.contains("WALLET_TOKEN_READ_DAS_FALLBACK_USED"))
        assertTrue(wallet.contains("out.putAll(das)"))
        assertTrue(wallet.contains("splProgramOk = true"))
    }

    @Test
    fun legacy_wallet_token_readers_delegate_to_strict_authority() {
        val wallet = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        val getTokensBody = Regex("""fun getTokenAccounts\(\): Map<String, Double> \{([\s\S]*?)\n    \}""").find(wallet)?.groupValues?.get(1) ?: ""
        val checkedBody = Regex("""fun getTokenAccountsChecked\(\): WalletTokenSnapshot \{([\s\S]*?)\n    \}""").find(wallet)?.groupValues?.get(1) ?: ""
        assertTrue(getTokensBody.contains("getTokenAccountsWithDecimalsStrict"))
        assertTrue(checkedBody.contains("getTokenAccountsWithDecimalsStrict"))
        assertFalse("legacy getTokenAccounts must not keep its own getTokenAccountsByOwner duplicate", getTokensBody.contains("getTokenAccountsByOwner"))
        assertFalse("checked wallet snapshot must not keep its own getTokenAccountsByOwner duplicate", checkedBody.contains("getTokenAccountsByOwner"))
    }


    @Test
    fun live_entry_price_uses_proof_cost_basis_not_guide_price() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("LIVE_ENTRY_PRICE_FROM_PROOF"))
        // V5.0.6405 §18 — the (sol/qty)×solUsd formula was refactored into
        // EntryPriceIntegrityAuthority6405.deriveTrustedEntryUsd requires
        // the immutable event-time SOL/USD witness. Missing price truth
        // keeps the fill pending; it never substitutes a fixed price.
        assertTrue(exec.contains("EntryPriceIntegrityAuthority6405"))
        assertTrue(exec.contains("deriveTrustedEntryUsd"))
        assertTrue(exec.contains("entrySolUsdWitness6637"))
        assertFalse(exec.contains("SOL_USD_COLD_FALLBACK"))
        assertTrue(exec.contains("trustedEntry6405?.source ?: \"LIVE_PROOF_COST_BASIS\""))
        val handoff9508 = java.io.File("src/main/kotlin/com/lifecyclebot/engine/VerifiedEntryHandoff9508.kt").readText()
        assertTrue(handoff9508.contains("entrySupplyAssumed = 0.0"))
        assertTrue(handoff9508.contains("entry.entryMcap, entry.entryPrice, base.entryPrice"))
        assertTrue(exec.contains("val entryForSeal9508 = VerifiedEntryHandoff9508.forSeal(capturedEntry9508, committedReceipt9508)"))
        assertTrue(exec.contains("priceBasisRescaled = true"))
        assertTrue(exec.contains("entryPrice = ts.position.entryPrice.takeIf { it > 0.0 && it.isFinite() } ?: price"))
    }

    @Test
    fun wallet_rehydrate_does_not_synthesize_sol_cost_from_usd_price() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertFalse("wallet recovery must not convert USD token price into SOL cost", exec.contains("val entrySol = if (entryPrice > 0.0) qty * entryPrice else 0.0"))
        assertTrue(exec.contains("WALLET_REHYDRATE_BASIS_UNKNOWN"))
        assertTrue(exec.contains("costSol        = ts.position.costSol.takeIf { it > 0.0 } ?: 0.0"))
    }

    @Test
    fun advanced_exit_invalid_price_holds_not_forced_sell() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/AdvancedExitManager.kt").readText()
        assertTrue(src.contains("ADV_EXIT_INVALID_PRICE_HOLD"))
        assertTrue(src.contains("Invalid price input — hold until trustworthy price"))
        assertFalse("invalid guide/basis price must not force a sell", src.contains("Invalid price input — forced exit"))
        assertFalse("invalid price decision must not return shouldExit=true", src.contains("return ExitDecision(true, 100, ExitReason.INVALID_INPUT"))
    }


    @Test
    fun stale_tracker_raw_is_not_sell_authority() {
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        assertTrue(authority.contains("STALE_TRACKER_RAW_NOT_CURRENT_WALLET_AUTHORITY"))
        assertTrue(authority.contains("action=wait_current_wallet_proof"))
        assertFalse("tracked raw must not be returned as sell authority",
            authority.contains("return Resolution.Confirmed(trackedRaw, tracked.decimals, Source.TX_META_OWNER_DELTA)"))
    }

    @Test
    fun tx_meta_owner_delta_is_not_current_wallet_broadcast_authority() {
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        assertTrue(authority.contains("Source.TX_META_OWNER_DELTA -> BalanceSource.UNKNOWN"))
        // V5.0.7815 — the only tx-meta amount restore is the fresh, signed, emergency/profit-protect path that is
        // refused when a complete wallet snapshot proves absence; its balance source stays UNKNOWN (not current-wallet truth).
        val txMetaConfirmed = "return Resolution.Confirmed(cached.rawAmount, cached.decimals, Source.TX_META_OWNER_DELTA)"
        assertTrue("tx-meta amount restore must stay single and gated",
            authority.indexOf(txMetaConfirmed) == authority.lastIndexOf(txMetaConfirmed) &&
                authority.contains("cached.txSignature.isNotBlank() && completeAbsence7815 == null") &&
                authority.contains("EMERGENCY_OWNER_DELTA_AMOUNT_RESTORED_7815"))
    }

    @Test
    fun wallet_read_exception_does_not_become_rpc_empty_sell_rescue() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("SELL_WALLET_READ_INDETERMINATE_NO_RESCUE"))
        // superseded by V5.0.8363 — the indeterminate-read refusal moved into StopBroadcast8363.rescue8363 (same forensic for
        // every non-stop exit); only a stop-class sell broadcasts on the confirmed canonical quantity, never a stale tracker.
        assertTrue(java.io.File("src/main/kotlin/com/lifecyclebot/engine/Exits8363.kt").readText().contains("SELL_RPC_EMPTY_RESCUE_BLOCKED_INDETERMINATE"))
        assertTrue(exec.contains("StopBroadcast8363.rescue8363(ts, reason, recovered, walletReadIndeterminate)"))
        assertTrue(exec.contains("walletReadIndeterminate = true"))
        assertFalse("wallet timeout must not be described as proceeding via RPC-empty rescue",
            exec.contains("SELL RPC EMPTY/TIMEOUT: getTokenAccountsWithDecimals — proceeding via RPC-EMPTY rescue"))
    }


    @Test
    fun position_caps_use_current_wallet_truth_not_stale_tracker_raw() {
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        val lifecycle = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenLifecycleTracker.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()

        assertTrue(tracker.contains("CAP TRUTH SPLIT"))
        assertTrue(tracker.contains("fun isCapCountable(mint: String)"))
        assertTrue(tracker.contains("hasCurrentWalletPositiveProof"))
        assertTrue(tracker.contains("hasFreshBuyLiability"))
        assertTrue(tracker.contains("hasLiveSellInFlightForCap"))
        assertTrue("V5.0.4155: held count must exclude terminal one-token dust before cap/accounting predicates",
            tracker.contains("getActuallyHeldCount(): Int = positions.values.count { !isTerminalDust(it) && (hasCurrentWalletPositiveProof(it) || hasBotBoughtPositiveLiability(it)) }"))
        assertFalse("stale raw alone must not make a row open/cap-countable",
            tracker.contains("hasLastPositiveRaw(p) ||\n            p.status in SELL_IN_FLIGHT_STATUSES"))

        assertTrue(lifecycle.contains("HostWalletTokenTracker.isCapCountable(r.mint)"))
        assertTrue(bot.contains("isCapCountableLiveToken"))
        assertTrue(bot.contains("status.tokens.values.filter { isCapCountableLiveToken(it.mint, it) }"))
    }

    @Test
    fun processor_amount_plans_are_owned_by_helper_not_executor_wrappers() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val planner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ProcessorAmountPlanner.kt").readText()
        assertTrue(planner.contains("object ProcessorAmountPlanner"))
        assertTrue(exec.contains(": ProcessorAmountPlanner.BuyPlan?"))
        assertTrue(exec.contains(": ProcessorAmountPlanner.SellPlan?"))
        assertFalse("Executor must not keep duplicate buy plan wrapper", exec.contains("private data class ProcessorBuyPlan"))
        assertFalse("Executor must not keep duplicate sell plan wrapper", exec.contains("private data class ProcessorSellPlan"))
    }


    @Test
    fun wallet_authority_has_no_unknown_or_open_recovery_state() {
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        val snapshot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/WalletAuthoritySnapshot.kt").readText()

        assertTrue(snapshot.contains("sealed class WalletAuthoritySnapshot"))
        assertTrue(snapshot.contains("data class HELD"))
        assertTrue(snapshot.contains("data class ABSENT_CONFIRMED"))
        assertTrue(snapshot.contains("data class NO_CURRENT_HELD_PROOF"))
        assertFalse("wallet authority must not expose UNKNOWN state", snapshot.contains("data class UNKNOWN"))
        assertFalse("wallet authority must not assign UNKNOWN snapshots", tracker.contains("WalletAuthoritySnapshot.UNKNOWN"))

        val openStatusesStart = tracker.indexOf("internal val OPEN_STATUSES")
        val openStatusesEnd = tracker.indexOf("private val SELL_IN_FLIGHT_STATUSES", openStatusesStart)
        val openStatuses = tracker.substring(openStatusesStart, openStatusesEnd)
        assertFalse("legacy unknown recovery must not be open", openStatuses.contains("OPEN_BALANCE_UNKNOWN_RECOVERY_REQUIRED"))
        assertFalse("legacy unknown must not be open", openStatuses.contains("OPEN_BALANCE_UNKNOWN"))
        assertFalse("no-signature retry must not be open", openStatuses.contains("OPEN_SELL_FAILED_NO_SIGNATURE_RETRYING"))
        assertFalse("balance-proof wait must not be open", openStatuses.contains("SELL_WAITING_BALANCE_PROOF"))
        assertTrue(openStatuses.contains("OPEN_BALANCE_PROOF_PENDING"))

        assertTrue(tracker.contains("PositionStatus.STALE_RECOVERY_UNPROVEN"))
        assertTrue(tracker.contains("CLOSED_STALE_RECOVERY_UNHELD"))
        assertTrue(tracker.contains("HISTORICAL_RAW_NOT_CURRENT_HELD_PROOF"))
        assertFalse("historical raw must not protect a row from stale-unproven conversion",
            tracker.contains("REAP_SKIPPED_LAST_POSITIVE_HELD"))
        assertFalse("no-signature failures must not create open retry state",
            tracker.contains("retry_required=true"))
        assertFalse("no-signature failures must not say open retry",
            tracker.contains("open retry"))
    }

    @Test
    fun tx_meta_buy_is_proof_pending_until_current_wallet_held_snapshot() {
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        assertTrue(tracker.contains("proof.source == BalanceProofSource.TX_META_OWNER_DELTA) PositionStatus.OPEN_BALANCE_PROOF_PENDING"))
        assertTrue(tracker.contains("BUY_TX_META_AWAITING_CURRENT_WALLET_HELD"))
        assertTrue(tracker.contains("WalletAuthoritySnapshot.HELD"))
        assertTrue(tracker.contains("currentHeldSnapshot"))
        assertTrue("V5.0.4155: TX-meta liability remains managed, but terminal dust cannot inflate held count",
            tracker.contains("getActuallyHeldCount(): Int = positions.values.count { !isTerminalDust(it) && (hasCurrentWalletPositiveProof(it) || hasBotBoughtPositiveLiability(it)) }"))
        assertTrue(tracker.contains("getActuallyHeldMints(): Set<String>"))
        assertFalse("TX-meta owner delta must not promote directly to open tracking",
            tracker.contains("p.status = PositionStatus.OPEN_TRACKING\n        p.source = when (proof.source)"))
    }


    @Test
    fun dropped_wallet_token_recovery_is_enabled_but_guarded() {
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        assertTrue("V5.0.6034: wallet-held dropped tokens must be recoverable into tracker for exit management", tracker.contains("RECOVER_ORPHAN_WALLET_TOKENS: Boolean = true") && tracker.contains("V5.0.6034") && tracker.contains("Unknown-basis recovered rows remain WALLET_RECONCILED") && tracker.contains("ORPHAN_WALLET_TOKEN_ATTACHED"))
        assertTrue(tracker.contains("if (!RECOVER_ORPHAN_WALLET_TOKENS) {"))
        assertTrue(tracker.contains("ORPHAN_WALLET_TOKEN_IGNORED"))
        assertTrue(tracker.contains("fun purgeOrphanRecoveredRows"))
        assertTrue(tracker.contains("ORPHAN_WALLET_TOKEN_PURGED"))
        assertTrue(tracker.contains("purgeOrphanRecoveredRows(\"INIT\")"))
        assertTrue(tracker.contains("purgeOrphanRecoveredRows(\"WALLET_SNAPSHOT\")"))

        // The legacy ignore branch remains as an emergency flag-off guard, but the default
        // is now recovery-on so dropped wallet-held bags become monitored OPEN_TRACKING rows.
        val guardIdx = tracker.indexOf("ORPHAN_WALLET_TOKEN_IGNORED")
        val adoptIdx = tracker.indexOf("val recovered = TrackedTokenPosition(")
        assertTrue("legacy orphan ignore guard must remain before recovery builder for emergency flag-off safety", guardIdx in 1 until adoptIdx)
    }


    @Test
    fun runtime_state_header_reads_canonical_authority_and_stop_does_not_resave() {
        val pipe = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val svc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()

        // Fault #6 — header Execution state must derive from BotRuntimeController, not a hardcoded ACTIVE.
        assertTrue(pipe.contains("BotRuntimeController.snapshot()"))
        assertTrue(pipe.contains("POST_STOP_SNAPSHOT"))
        assertTrue(pipe.contains("RuntimeState.STOPPED"))
        assertTrue(pipe.contains("RuntimeState.STOPPING"))
        assertTrue(pipe.contains("RuntimeState.STARTING"))
        assertFalse("header must not unconditionally guess ACTIVE without consulting runtime authority",
            pipe.contains("val state = if (blockedMs > 0 && ageSec in 0..120) {"))

        // 8521 retains unresolved lots after Stop. Manual onDestroy must not
        // overwrite that snapshot with stale rows or erase pending ownership.
        assertTrue(svc.contains("var persistenceFinalizedByStop = false"))
        val stop = svc.substringAfter("fun stopBot(").substringBefore("private fun scheduleFreshStartAfterStop6518")
        assertTrue(stop.contains("PositionPersistence.saveAllPositions(remaining, force = true)"))
        assertFalse(stop.contains("PositionPersistence.clear()"))
        assertFalse(stop.contains("status.tokens.clear()"))
        assertTrue(stop.indexOf("PositionPersistence.saveAllPositions(remaining, force = true)") < stop.indexOf("stopSelf()"))
        assertTrue(stop.contains(".putBoolean(KEY_MANUAL_STOP_REQUESTED, operatorStop7928 && !userStartQueuedDuringStop)"))
        assertTrue(svc.contains("ONDESTROY_SAVE_SUPPRESSED"))
        // The unconditional crash-recovery save must now be guarded.
        assertTrue(svc.contains("if (!persistenceFinalizedByStop && !isManualStopRequested(applicationContext)) {"))
        // Latch released on a fresh start so normal saves resume.
        assertTrue(svc.contains("persistenceFinalizedByStop = false"))
    }


    @Test
    fun drawdown_circuit_does_not_park_bot_during_bootstrap() {
        val dd = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/DrawdownCircuitAI.kt").readText()
        // The existing numeric clamp remains; LIVE now uses its own terminal-close maturity.
        assertTrue(dd.contains("DD_CIRCUIT_BOOTSTRAP_LIFETIME"))
        assertTrue(dd.contains("DD_CIRCUIT_BOOTSTRAP_AGG_FLOOR"))
        assertTrue(dd.contains("getLifetimeStats().totalSells"))
        assertTrue(dd.contains("coerceAtLeast(DD_CIRCUIT_BOOTSTRAP_AGG_FLOOR)"))
        // Floor must keep aggression in the -4-penalty band (>=0.70), never -10/-20.
        assertTrue(dd.contains("DD_CIRCUIT_BOOTSTRAP_AGG_FLOOR = 0.70"))
    }


    @Test
    fun dust_positions_finalize_closed_and_do_not_latch_sell_only_safe_mode() {
        val auth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        val recon = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/LiveWalletReconciler.kt").readText()

        // SellAmountAuthority: a trusted confirmed wallet read at zero/dust must resolve
        // Zero (finalize-close), never Confirmed (which retries the sell forever).
        assertTrue(auth.contains("SELL_DUST_RAW"))
        assertTrue(auth.contains("BALANCE_RPC_CONFIRMED_DUST_ZERO"))
        assertTrue(auth.contains("TRUSTED_WALLET_ZERO"))
        // The ui<=0 branch must now return Zero, not Unknown.
        assertFalse("trusted wallet-zero must finalize, not return Unknown",
            auth.contains("BALANCE_UNKNOWN reason=ONE_PROVIDER_ZERO"))

        // LiveWalletReconciler: a healthy (non-empty) wallet read that shows a tracked
        // OPEN_TRACKING mint at dust must reap it — not keep it open and latch
        // SELL_ONLY_SAFE_MODE via openCountMismatch / pendingSellQueue.
        assertTrue(recon.contains("DUST_RAW_REAP"))
        assertTrue(recon.contains("DUST_ZOMBIE_POSITION_REAPED"))
        // Only an authoritative wallet-zero row is reaped; positive dust is still wallet-held.
        assertTrue(recon.contains("if (walletRawExact.signum() > 0) continue"))
        assertFalse(recon.contains("rawApprox <= DUST_RAW_REAP"))
    }


    @Test
    fun host_wallet_is_source_of_truth_ghost_positions_cannot_inflate_open_count() {
        val snap = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeStateSnapshot.kt").readText()
        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val recon = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/LiveWalletReconciler.kt").readText()

        // localLiveOpen must be gated by the host tracker's accounting-open set so a
        // stale live TokenState cannot inflate canonicalOpen and latch SELL_ONLY_SAFE_MODE.
        assertTrue(snap.contains("getOpenForAccountingMints"))
        assertTrue(snap.contains("accountingOpenMints"))
        // An EMPTY accounting set must gate ghosts out (only a null/tracker-error falls back).
        assertTrue(snap.contains("accountingOpenMints == null) true"))
        assertTrue(tracker.contains("fun getOpenForAccountingMints"))

        // Ghost live TokenStates must be purgeable so wallet == dashboard == accounting.
        assertTrue(bot.contains("fun purgeGhostLivePosition"))
        assertTrue(recon.contains("purgeGhostLivePosition"))
        assertTrue(recon.contains("GHOST_TOKENSTATE_REAPED"))
        assertFalse("reconciler must not fake sell signatures to force-close ghosts", recon.contains("hasConfirmedSellSig = true"))
        assertFalse("BotService zombie force must not fake a confirmed sell signature", bot.contains("ZOMBIE_FORCE_TERMINATE") && bot.contains("hasConfirmedSellSig = true"))
    }


    @Test
    fun live_sell_no_signature_releases_close_lease_and_does_not_queue_blocking_retry() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val cls = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellRouteErrorClassifier.kt").readText()

        assertTrue(cls.contains("Class.NO_SIGNATURE"))
        assertTrue(cls.contains("no signature — clear lock unless retry scheduled"))

        // A sell route that exhausts every provider before producing a broadcast
        // signature must be classified as NO_SIGNATURE, not generic BROADCAST_FAILED.
        assertTrue(exec.contains("all providers exhausted without broadcast signature"))
        assertTrue(exec.contains("SellRouteErrorClassifier.classify"))
        assertTrue(exec.contains("SellResult.ROUTE_FAILED_NO_SIGNATURE"))

        // This outcome is deliberately non-closing but non-blocking: tokens stay open,
        // yet the close lease / sell-in-flight / pending retry queue are cleared so
        // the next fresh exit tick can try again and buys are not held in safe mode.
        assertTrue(exec.contains("CloseLease.release(ts.mint, r.name)"))
        assertTrue(exec.contains("PendingSellQueue.remove(ts.mint)"))
        assertTrue(exec.contains("ROUTE_FAILED_NO_SIGNATURE_NO_BLOCKING_RETRY"))
        assertTrue(exec.contains("return SellResult.ROUTE_FAILED_NO_SIGNATURE"))
        assertFalse("no-signature route failure must not be auto-queued as FAILED_RETRYABLE", exec.contains("ROUTE_FAILED_NO_SIGNATURE -> {\n                        com.lifecyclebot.engine.sell.CloseLease.recordRetry"))
        // superseded by V5.0.8315: the lease is settled by NoSignatureLease8315 — a non-emergency NO_SIGNATURE still
        // releases; an EMERGENCY NO_SIGNATURE keeps its lease out of flight on the 7807 cadence (400 ms re-fire loop).
        assertTrue(exec.contains("NoSignatureLease8315.settle8315(ts.mint, canonicalReason, r.name)"))
    }


    @Test
    fun lifecycle_confirmed_pending_count_is_host_tracker_backed_not_unbounded() {
        val lifecycle = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenLifecycleTracker.kt").readText()
        val snapshot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeStateSnapshot.kt").readText()

        assertTrue(snapshot.contains("TokenLifecycleTracker.confirmedPendingCount()"))
        assertTrue(lifecycle.contains("fun confirmedPendingCount()"))
        assertTrue("confirmed pending lifecycle rows must be backed by host wallet accounting", lifecycle.contains("HostWalletTokenTracker.isCapCountable(r.mint)"))
        assertFalse("confirmedPendingCount must not count raw CONFIRMED_PENDING_BALANCE forever", lifecycle.contains("records.values.count { it.status == Status.CONFIRMED_PENDING_BALANCE"))
        assertTrue("canonical open must still include host-backed fresh buy liabilities", snapshot.contains("lifecyclePendingConfirmed"))
    }


    @Test
    fun runtime_open_pressure_uses_wallet_truth_filtered_lifecycle_not_raw_open_count() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val anti = java.io.File("src/main/kotlin/com/lifecyclebot/engine/AntiChokeManager.kt").readText()

        assertTrue("BotService rescue/open pressure must use filtered lifecycle count", bot.contains("TokenLifecycleTracker.liveMemeOpenCount()"))
        assertTrue("AntiChoke open pressure must use filtered lifecycle count", anti.contains("TokenLifecycleTracker.liveMemeOpenCount()"))
        assertFalse("AntiChoke must not use raw lifecycle openCount for pressure", anti.contains("val lifecycleOpen = try { TokenLifecycleTracker.openCount()"))
    }


    @Test
    fun paper_restore_exit_churn_is_blocked_at_source_before_trace_and_slot_inflation() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val persist = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PositionPersistence.kt").readText()
        val budget = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PaperExitSweepBudget.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val exits = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ModeSpecificExits.kt").readText()
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()

        val reqGuard = exec.indexOf("V5.0.3801 — PAPER source guard before any executor activity")
        val lifecyclePending = exec.indexOf("TokenLifecycleTracker.onSellPending")
        val trace = exec.indexOf("ExecutionRootCauseTrace.sell(\"DO_SELL_ENTRY\"")
        assertTrue("paper requestSell guard must run before lifecycle pending", reqGuard >= 0 && lifecyclePending > reqGuard)
        assertTrue("paper doSell guard must remain before EXEC_TRACE_SELL", exec.indexOf("PaperPositionCloseAuthority.preSellGuard(\"PAPER\"") in 0 until trace)

        assertTrue("paper restore must use exact canonical ownership", persist.contains("paperRestore8521(saved, canonical)"))
        assertTrue("only canonical terminal evidence may prune paper snapshots", persist.contains("PAPER_CANONICAL_TERMINAL_RESTORE_PRUNED_8521"))
        assertFalse("age alone cannot fabricate a paper close", persist.contains("PaperPositionCloseAuthority.markClosed(\"PAPER\", mint, saved.symbol"))
        assertTrue("restore must not use noisy loadPositions()", persist.contains("val persisted = loadPositionsInternal()"))
        assertFalse("paper restore doctrine must not say paper positions never go stale", persist.contains("paper positions NEVER go stale"))

        assertTrue("paper exit sweep budget helper must cap checks at 5", budget.contains("minOf(5, openPaperPositions"))
        assertTrue("main loop must skip already CLOSED paper active rows", bot.contains("PAPER_CLOSED_ACTIVE_ROW_DROPPED"))
        assertTrue("main loop must budget paper exit maintenance", bot.contains("PaperExitSweepBudget.allow"))
        assertTrue("fresh-timeout must consult paper close authority", exits.contains("PaperPositionCloseAuthority.stateOf(\"PAPER\", mint)"))

        assertTrue("paper journal row alias must be event-attributed", collector.contains("PAPER_JOURNAL_ROWS"))
        assertTrue("paper quarantine alias must be report-visible", collector.contains("PAPER_QUARANTINED_ROWS"))
    }


    @Test
    fun paper_finality_slot_truth_and_counter_parity_are_ledger_authoritative() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val store = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val paperClose = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PaperPositionCloseAuthority.kt").readText()

        val partialStart = exec.indexOf("fun checkPartialSell")
        val partialChunk = exec.substring(partialStart, minOf(exec.length, partialStart + 20000))
        val paperIdx = partialChunk.indexOf("if (pos.isPaperPosition)")
        val liveProofIdx = partialChunk.indexOf("SellAmountAuthority.resolveForExit")
        val liveWaitIdx = partialChunk.indexOf("SELL_WAITING_BALANCE_PROOF")
        val liveUnknownIdx = partialChunk.indexOf("PARTIAL_BALANCE_UNKNOWN")
        assertTrue("paper partial branch must precede live SellAmountAuthority", paperIdx >= 0 && liveProofIdx > paperIdx)
        assertTrue("paper partial must bypass wallet proof with ledger authority", partialChunk.contains("PAPER_BALANCE_PROOF_BYPASSED_LEDGER_AUTHORITY") && partialChunk.contains("pos.qtyToken * sellFraction"))
        assertTrue("paper partial must expose requested/done/rejected labels", exec.contains("PAPER_PARTIAL_CLOSE_REQUESTED") && exec.contains("PAPER_PARTIAL_CLOSE_DONE") && exec.contains("PAPER_PARTIAL_CLOSE_REJECTED_NO_LEDGER_POSITION"))
        assertTrue("balance-proof wait labels must stay in the live branch after SellAmountAuthority", liveWaitIdx > liveProofIdx && liveUnknownIdx > liveProofIdx)

        assertTrue("paper close authority must mark ledger-only finality", paperClose.contains("PAPER_CLOSE_CONFIRMED_LEDGER_ONLY"))
        assertTrue("paper slot health must rebuild from paper ledger", bot.contains("rebuildPaperForcedOpenFromLedger") && bot.contains("PAPER_SLOT_HEALTH_REBUILT_FROM_LEDGER"))
        assertTrue("paper forced rows must clear stale closed/dust states", bot.contains("PAPER_FORCED_ROW_CLEARED_NOT_OPEN") && bot.contains("PAPER_FORCED_ROW_CLEARED_CLOSED_LEDGER") && bot.contains("PAPER_FORCED_ROW_CLEARED_DUST"))
        assertTrue("paper slot health publish must use paper open count", bot.contains("forcedOpen = paperForcedStale7084") && bot.contains("openPositions = if (paperRuntime) paperOpenNow else forcedOpenCount"))

        assertTrue("paper counters must increment from accepted journal rows", collector.contains("PAPER_COUNTER_INCREMENTED_FROM_JOURNAL") && collector.contains("PAPER_COUNTER_SIDE_MAPPED"))
        assertTrue("paper quarantine must skip OK counters", store.contains("PAPER_COUNTER_SKIPPED_QUARANTINED_ROW"))
        assertTrue("paper journal/counter parity must be reported", collector.contains("TRADEJRNL_COUNTER_PARITY_OK") && collector.contains("TRADEJRNL_COUNTER_PARITY_FAIL"))
        assertTrue("mode reset must clear journal-derived paper labels with paper OK atomics", collector.contains("PAPER_JOURNAL_ROWS") && collector.contains("labelCounts.remove(it)"))

        assertFalse("paper finality fix must not touch FDG", java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText().contains("PAPER_BALANCE_PROOF_BYPASSED_LEDGER_AUTHORITY"))
    }


    @Test
    fun trade_journal_links_buy_partials_and_terminal_sell_with_entry_snapshot() {
        val models = java.io.File("src/main/kotlin/com/lifecyclebot/data/Models.kt").readText()
        val store = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val journal = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeJournal.kt").readText()
        val journalActivity = java.io.File("src/main/kotlin/com/lifecyclebot/ui/JournalActivity.kt").readText()

        assertTrue("Trade row must carry canonical lifecycle positionId", models.contains("val positionId: String"))
        assertTrue("Trade row must persist entry timestamp snapshot", models.contains("val entryTsMs: Long"))
        assertTrue("Trade row must persist entry price snapshot", models.contains("val entryPriceSnapshot: Double"))
        assertTrue("Trade row must persist entry market cap", models.contains("val entryMcapUsd: Double"))
        assertTrue("Trade row must persist token quantity basis", models.contains("val entryQtyToken: Double"))
        assertTrue("Trade row must persist cost basis snapshot", models.contains("val entryCostSol: Double"))
        assertTrue("Trade row must persist partial accounting quantities", models.contains("val soldQtyToken: Double") && models.contains("val remainingQtyToken: Double"))

        val schema = Regex("const val DB_VERSION = (\\d+)").find(store)!!.groupValues[1].toInt()
        assertTrue("SQLite schema must version immutable and partial receipt columns", schema >= 11)
        val partialMigration = store.substringAfter("if (oldVersion < 11) {").substringBefore("\n            }")
        assertTrue("partial operation migration must be additive", partialMigration.contains("ADD COLUMN operation_id TEXT NOT NULL DEFAULT ''") &&
            partialMigration.contains("ADD COLUMN partial_sequence INTEGER NOT NULL DEFAULT 0"))
        assertFalse("partial receipt upgrade cannot discard prior journal rows", partialMigration.contains("DROP ") || partialMigration.contains("DELETE "))
        assertTrue("journal writes the exact partial operation identity", store.contains("put(\"operation_id\", t.operationId)"))
        assertTrue("journal writes the exact partial sequence", store.contains("put(\"partial_sequence\", t.partialSequence)"))
        assertEquals("every SQLite reader restores the operation identity", 3,
            Regex("operationId = c\\.stringOrBlank\\(\"operation_id\"\\)").findAll(store).count())
        assertEquals("every SQLite reader restores the partial sequence", 3,
            Regex("partialSequence = c\\.longOrZero\\(\"partial_sequence\"\\)").findAll(store).count())
        assertTrue("SQLite schema must store position_id", store.contains("position_id   TEXT"))
        assertTrue("SQLite schema must store entry price snapshot", store.contains("entry_price_snapshot"))
        assertTrue("TradeHistoryStore must enrich missing sell linkage from prior BUY", store.contains("fun enrichJournalLinkage") && store.contains("TRADE_JOURNAL_LINKAGE_ENRICHED"))
        assertTrue("DB reload must sequence-relink legacy BUY/SELL rows", store.contains("fun enrichRowsBySequence") && store.contains("val enrichedLoaded = enrichRowsBySequence(loaded)"))
        assertTrue("Bulk record path must also enrich linkage", store.contains("val enriched = enrichJournalLinkage(normalized)"))

        assertTrue("Executor must stamp journal positionId from TradeOutcomeLedger", executor.contains("TradeOutcomeLedger.positionId(ts, trade)"))
        assertTrue("Executor must stamp entry price from Position snapshot", executor.contains("entryPriceSnapshot = trade.entryPriceSnapshot") && executor.contains("ts.position.entryPrice"))
        assertTrue("Executor must stamp entry mcap from Position snapshot without sell-side current-mcap fallback", executor.contains("val entryMcapForJournal: Double") && executor.contains("trade.entryMcapUsd.takeIf") && executor.contains("ts.position.entryMcap"))
        assertTrue("Executor must stamp partial sold/remaining qty", executor.contains("soldQtyForJournal") && executor.contains("remainingQtyToken"))

        assertTrue("Journal rows must expose lifecycle position id", journal.contains("val positionId: String"))
        assertTrue("Journal must build rows through canonical trade conversion", journal.contains("journalEntryFromTrade"))
        assertTrue("Journal sell entryPrice must use entryPriceSnapshot not row-local sell price", journal.contains("val entryPx = trade.entryPriceSnapshot"))
        assertTrue("CSV must expose USD entry snapshot and exit execution price separately", journal.contains("Entry Price Snapshot (USD)") && journal.contains("Exit Price (USD)"))
        assertTrue("CSV must expose partial quantity accounting", journal.contains("Sold Token Qty") && journal.contains("Remaining Token Qty"))
        assertTrue("JournalActivity UI mapper must use stored entry snapshot", journalActivity.contains("t.entryPriceSnapshot.takeIf"))
        assertTrue("JournalActivity UI mapper must expose lifecycle linkage fields", journalActivity.contains("positionId      = t.positionId") && journalActivity.contains("remainingQtyToken = t.remainingQtyToken"))
        assertFalse("Journal linkage must not be only mint/time inference", journal.contains("positionId = \"${'$'}{trade.ts}_${'$'}{trade.mint}\""))
    }


    @Test
    fun partial_rows_count_as_real_outcomes_but_use_leg_accounting_and_clean_mcap_basis() {
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val journal = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeJournal.kt").readText()
        val journalActivity = java.io.File("src/main/kotlin/com/lifecyclebot/ui/JournalActivity.kt").readText()
        val scorer = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/UnifiedScorer.kt").readText()
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()

        assertTrue("TradeJournal must treat PARTIAL_SELL as sell-like", journal.contains("side.equals(\"SELL\", ignoreCase = true) || side.equals(\"PARTIAL_SELL\", ignoreCase = true)"))
        assertTrue("partial exits must drive journal WR from net receipts", journal.contains("partial exits are real realized outcomes and must drive WR") && journal.contains("val decisiveTrades = accounted.filter { isDecisive(it.second) }") && journal.contains("JournalReceiptAccounting6663.netReturnPct(amt.costBasisSol, amt.netGainSol)"))
        assertTrue("partial exits must drive exported WR/count/avg from net receipts", journal.contains("partial exits are real realized exits") && journal.contains("val decisiveSells = accountedSells.filter { isDecisive(it.second) }") && journal.contains("JournalReceiptAccounting6663.netReturnPct(row.acct.costBasisSol, row.acct.netGainSol)"))
        assertTrue("V5.0.7205/8015: JournalActivity TRADES tile counts terminal SELLs while the visible list stays full lifecycle", journalActivity.contains("tvJournalCount.text = terminal8015.size.toString()") && journalActivity.contains("val sellEntries = entries.filter") && journalActivity.contains("stats only; visible list is full lifecycle"))
        assertFalse("partials must not be demoted to terminal-only stats", journal.contains("terminalSells") || journalActivity.contains("isTerminalSell"))

        assertTrue("capital recovery partial must store realized leg pct, not full-position gainPct", executor.contains("val paperLegPct = pct(paperCostBasis, sellSol)") && executor.contains("pnlSol, paperLegPct"))
        assertTrue("profit lock partial must share the same canonical leg-accounting path", executor.contains("executeProfitLockSellPaperOrLive") && executor.contains("CanonicalPaperPartialOperation6510.commit"))
        assertFalse("capital/profit-lock canonical row must not store raw gainPct as partial pnlPct", executor.contains("""pnlSol, gainPct,
                    feeSol = paperCRFee""") || executor.contains("""pnlSol, gainPct,
                    feeSol = paperPLFee"""))

        assertTrue("sell/partial journal mcap must not fall back to current/discovery ts.lastMcap", executor.contains("entryMcapForJournal: Double") && executor.contains("if (trade.side.equals(\"BUY\", true)) ts.lastMcap"))
        assertTrue("UI must show unknown mcap as n/a instead of a fake current mcap", journalActivity.contains("mcap=n/a"))

        assertFalse("safe rebuild must not include 3807 runtime telemetry scorer hook", scorer.contains("AIStackSnapshot"))
        assertFalse("safe rebuild must not include 3807 runtime telemetry FDG hook", fdg.contains("EffectiveSizeShapeTrace"))
        assertFalse("safe rebuild must not include 3807 runtime telemetry collector hook", collector.contains("AIStackSnapshot.formatForPipelineDump") || collector.contains("EffectiveSizeShapeTrace.formatForPipelineDump"))
    }










    @Test
    fun birdeye_provider_conservation_must_not_be_stale_hardcoded_pause() {
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BirdeyeBudgetGate.kt").readText()
        assertTrue("Birdeye monthly cap must match current 6M dashboard quota", gate.contains("MONTHLY_CAP = 6_000_000L"))
        assertTrue("Birdeye emergency conservation must not be permanently hardcoded on", gate.contains("EMERGENCY_CONSERVATION_MODE = false"))
        assertTrue("real Birdeye protection must remain via counters/throttles/lockdown", gate.contains("DAILY_SCANNER_THROTTLE_PCT") && gate.contains("MONTHLY_LOCKDOWN_PCT") && gate.contains("isLockedDown()"))
        assertFalse("stale 300% over-quota comment must not keep future builds in false emergency", gate.contains("300% monthly"))
        val pipe = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue("Birdeye report denominator must come from BirdeyeBudgetGate snapshot, not stale hardcoded 5M", gate.contains("monthlyCap = MONTHLY_CAP") && pipe.contains("bsnap.monthlyCap") && !pipe.contains("/5,000,000"))
        assertTrue("Birdeye daily cap must throttle provider calls, not globally block live entries", gate.contains("live entries are hard-paused only on monthly/provider exhaustion") && gate.contains("return EMERGENCY_CONSERVATION_MODE || monthlyPct >= MONTHLY_LOCKDOWN_PCT") && !gate.contains("return configuredDailyPct >= 1.0 || monthlyPct >= MONTHLY_LOCKDOWN_PCT"))
        assertTrue("Provider lockdown report must not mark provider locked solely because daily app-local CU cap is hit", gate.contains("providerLockedDown = EMERGENCY_CONSERVATION_MODE || monthlyPct >= MONTHLY_LOCKDOWN_PCT"))
        assertTrue("Birdeye 5xx/network provider brownout must skip Birdeye hot-path calls fail-open instead of burning latency", gate.contains("isProviderBrownoutActive") && gate.contains("failures5xx.get() + st.networkErrors.get()") && gate.contains("BIRDEYE_PROVIDER_BROWNOUT_4189") && gate.contains("if (isProviderBrownoutActive()) return false"))
    }

    @Test
    fun decision_facing_expectancy_uses_live_terminal_not_paper_or_partials() {
        val telemetry = java.io.File("src/main/kotlin/com/lifecyclebot/engine/StrategyTelemetry.kt").readText()
        val damper = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneExpectancyDamper.kt").readText()
        val breakEven = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveBreakEvenGuard.kt").readText()
        val router = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveStylePivotRouter.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("StrategyTelemetry must expose an explicit paper/live boundary", telemetry.contains("PAPER/LIVE BOUNDARY CONTRACT") && telemetry.contains("computeLiveTerminalLeaderboard") && telemetry.contains("computePaperTerminalLeaderboard"))
        assertTrue("live terminal leaderboard must filter mode=live and exclude partials", telemetry.contains("environment = \"live\", includePartials = false") && telemetry.contains("it.mode.equals(env"))
        assertTrue("LaneExpectancyDamper must use clean live terminal expectancy only", damper.contains("StrategyTelemetry.computeCleanLiveTerminalLeaderboard()") && !damper.contains("StrategyTelemetry.computeLeaderboard()"))
        assertTrue("LiveBreakEvenGuard must use live terminal leaderboard for live edge", breakEven.contains("StrategyTelemetry.computeLiveTerminalLeaderboard()"))
        assertTrue("LiveStylePivotRouter repeat-win authority must use live terminal leaderboard", router.contains("StrategyTelemetry.computeLiveTerminalLeaderboard()"))
        val maturity = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveMaturityAuthority.kt").readText()
        assertTrue("Live maturity must be based on live terminal closes and adapt from trade 1, not mixed lifetime/paper bootstrap", maturity.contains("LIVE_ADAPTIVE_MIN_CLOSES = 1") && maturity.contains("LIVE_MATURE_MIN_CLOSES = 5_000") && maturity.contains("LIVE_ADAPTIVE_FROM_TRADE_1") && maturity.contains("There is no live bootstrap behavior") && !maturity.contains("LIVE_BOOTSTRAP") && maturity.contains("""mode.equals("live", true)"""))
        assertTrue("Reports must leave bootstrap once live terminal closes cross 500", java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText().contains("live terminal closes=") && java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText().contains("LiveMaturityAuthority.snapshot()"))
        val wrPartial = java.io.File("src/main/kotlin/com/lifecyclebot/engine/WrRecoveryPartial.kt").readText()
        assertTrue("learned live exit rungs must not shape from mixed paper/live StrategyTelemetry", wrPartial.contains("StrategyTelemetry.computeLiveTerminalLeaderboard().firstOrNull") && !wrPartial.contains("StrategyTelemetry.computeLeaderboard().firstOrNull { it.strategy.equals(key, true) }") && !exec.contains("StrategyTelemetry.computeLeaderboard().firstOrNull { it.strategy.equals(key, true) }"))
    }

    @Test
    fun live_sub_lane_closes_do_not_pollute_generic_meme_learning() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        listOf("EXPRESS", "CYCLIC", "PRESALE_SNIPE", "PROJECT_SNIPER", "MANIPULATED", "DIP_HUNTER", "WHALE_FOLLOW", "COPYTRADE", "WALLET_RECOVERED", "CASHGEN").forEach {
            assertTrue("internal live lane $it must be excluded from generic meme-base learning", exec.contains("\"$it\""))
        }
        assertTrue("live Entry/Exit intelligence must be behind _lsIsMemeBase gate", exec.contains("moved generic Entry/Exit learning behind _lsIsMemeBase") && exec.indexOf("val _lsIsMemeBase") < exec.indexOf("EntryIntelligence.learnFromOutcome(tradeId.mint, pnlP, holdMinutesLive)"))
        assertTrue("EXPRESS/CYCLIC should have explicit attribution aliases, not collapse silently", exec.contains("\"EXPRESS\"                                         -> \"EXPRESS\"") && exec.contains("\"CYCLIC\"                                          -> \"CYCLIC\""))
    }

    @Test
    fun lane_exit_tuner_keeps_bleeder_exit_buckets_separate_and_clamps_stop_leakage() {
        val tuner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/learning/LaneExitTuner.kt").readText()
        // V5.0.7439 — lane identity comes from CanonicalLaneIdentity6506 (no substring folding), so EXPRESS/CYCLIC/PROJECT_SNIPER keep their own buckets.
        assertTrue("EXPRESS must not be folded into SHITCOIN exit learning", tuner.contains("com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane)") && !tuner.contains("u.contains(\"SHITCOIN\") || u.contains(\"EXPRESS\")"))
        assertTrue("deep stop-loss leakage must clamp stop widening", tuner.contains("STOP-LOSS LEAK CLAMP") && tuner.contains("stopLeakClamp") && tuner.contains("avgLoss <= -20.0") && tuner.contains("slCap"))
    }

    @Test
    fun confirmed_live_buy_creates_host_tracker_liability_at_tx_confirm_source() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("tx-confirmed live buys must immediately create host tracker liability", exec.contains("HOST_BUY_PENDING_AT_TX_CONFIRMED") && exec.contains("HostWalletTokenTracker.recordBuyPending(ts.mint, ts.symbol, sig)"))
        assertTrue("pump and jupiter lifecycle confirmation must both be paired with host pending", exec.indexOf("TokenLifecycleTracker.onBuyConfirmed(ts.mint, sig)") < exec.indexOf("HOST_BUY_PENDING_AT_TX_CONFIRMED"))
        assertTrue("confirmed invisible buy doctor fault must be prevented at source", exec.contains("canonicalOpen=1") && exec.contains("hostTrackerOpen/liveOpen=0"))
    }




    @Test
    fun deep_launch_token_prices_must_not_round_to_zero_in_ui() {
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        val cur = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CurrencyManager.kt").readText()
        assertTrue("Main meme UI price formatter must support 10-12 decimal launch prices", main.contains("fmtTokenPrice") && main.contains("0.0000000001") && main.contains("fmtTokenPrice(10)") && main.contains("fmtTokenPrice(12)"))
        assertTrue("Manual sell preview must use adaptive fmtPrice for Entry/Now", main.contains("val nowTxt = if (currentPrice != null && currentPrice > 0.0) currentPrice.fmtPrice()") && main.contains("val entryTxt = if (pos.entryPrice > 0.0) pos.entryPrice.fmtPrice()"))
        assertFalse("Manual sell preview must not use fixed six-decimal hasPrice formatter", main.contains("val nowTxt = if (hasPrice)") && main.contains("%.6f"))
        assertTrue("CurrencyManager small price formatting must support 12 decimal places", cur.contains("12 -> 1_000_000_000_000L") && cur.contains("fixed(v, 12)"))
    }

    @Test
    fun manual_sell_preview_must_not_show_phantom_zero_basis_pnl() {
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        assertTrue("Manual sell preview must use OpenPnlSanity, not raw entry/current division", main.contains("OpenPnlSanity.inspect(ts") && main.contains("MainActivity.manualSell") && main.contains("BASIS UNTRUSTED") && main.contains("pnlVerdict.reason"))
        val manualBlock = main.substringAfter("private fun onManualSellClicked()").substringBefore("private fun updateGlobalDecisionLog")
        assertFalse("Manual sell preview must not calculate fantasy PnL directly from currentPrice-entryPrice", manualBlock.contains("currentPrice!! - pos.entryPrice"))
        assertTrue("Open position card must suppress untrusted phantom PnL", main.contains("MainActivity.renderRow") && main.contains("basis wait") && main.contains("basisTrusted"))
    }


    @Test
    fun zombie_catastrophe_must_not_fake_local_close() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val block = bot.substringAfter("ZOMBIE_CATASTROPHE_PENDING_RETRY").substringBefore("DEEP_CATASTROPHE_NET")
        assertTrue("Zombie catastrophe must become pending retry, not fake local close", block.contains("CloseLease.raiseIntent") && block.contains("SellReconciler.requestUrgentTick") && block.contains("action=no_local_close_no_slot_release"))
        assertFalse("Zombie catastrophe must not zero qty or release slot as closed without proof", block.contains("copy(qtyToken = 0.0") || block.contains("confirmZeroBalanceClose") || block.contains("markLanded"))
    }



    @Test
    fun sell_finality_pending_retry_lease_survives_residue_reaper_non_blocking() {
        val lease = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/CloseLease.kt").readText()
        assertTrue("Pending finality must keep retry metadata alive", lease.contains("finalityPending") && lease.contains("SELL_FINALITY_PENDING_RETRY"))
        assertTrue("Residue reaper must not prune unresolved finality proof leases", lease.contains("!l.finalityPending && pastBackoff && idleMs >= RESIDUE_REAP_MS"))
        assertTrue("Pending finality lease remains non-blocking because activeBlockingLeaseCount only counts inFlight", lease.contains("&& l.inFlight"))
    }


    @Test
    fun wallet_rehydration_rejects_extreme_dust_basis_but_allows_sane_recovered_basis() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue("Rehydration must prefer TokenLifecycle live proof metadata over stale host tracker price", bot.contains("TokenLifecycleTracker.getEntryMetadata(mint)") && bot.contains("LIVE_PROOF_COST_BASIS_REHYDRATED"))
        assertTrue("Recovered host tracker basis must be sanity bounded before becoming comparable", bot.contains("HOST_WALLET_TRACKER_REHYDRATED_SANITY_OK") && bot.contains("ratio in 0.0001..5_000.0") && bot.contains("priceBasisRescaled = useMetaBasis || useTrackerBasis"))
        assertTrue("Extreme recovered dust basis must lock recovery instead of feeding fake open PnL", bot.contains("TOKEN_STATE_REHYDRATED_BASIS_LOCKED") && bot.contains("HOST_WALLET_TRACKER_BASIS_UNKNOWN") && bot.contains("RecoveryLockTracker.lock"))
    }

    @Test
    fun live_sell_pending_finality_has_own_pipeline_counter() {
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue("Sell pending finality must not be hidden under sell ok/fail", collector.contains("execLiveSellPendingFinality") && collector.contains("SELL_FINALITY_PENDING_RETRY") && collector.contains("EXEC_LIVE_SELL_PENDING_FINALITY"))
        assertTrue("Operator report must show ok/fail/pending triple", collector.contains("SELL ok/fail/pending"))
    }

    @Test
    fun live_sell_finality_is_atomic_no_degraded_success() {
        val tx = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/TxMetaSellFinalizer.kt").readText()
        val coord = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellFinalizationCoordinator.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("TxMetaSellFinalizer must expose sealed finality outcomes", tx.contains("sealed class SellFinalityResult") && tx.contains("data class Finalized") && tx.contains("data class PartialFinalized") && tx.contains("data class PendingRetry") && tx.contains("data class FailedWithProof"))
        assertTrue("Missing live sell proof must become SELL_FINALITY_PENDING_RETRY", tx.contains("MISSING_SIGNATURE") && tx.contains("MISSING_PRE_TOKEN_BALANCE") && tx.contains("MISSING_POST_BALANCE_PROOF") && tx.contains("MISSING_PROCEEDS_OR_ROUTE_SETTLEMENT"))
        val pendingIdx = coord.indexOf("if (fin.finality is TxMetaSellFinalizer.SellFinalityResult.PendingRetry)")
        val landedIdx = coord.indexOf("SellForensicsWriter.writeSellLanded(")
        val settledIdx = coord.indexOf("TokenLifecycleTracker.onSellSettled(")
        assertTrue("Coordinator must not lifecycle-settle or write landed rows on PendingRetry", pendingIdx >= 0 && coord.contains("action=no_close_no_journal_no_learning_keep_lease") && pendingIdx < landedIdx && pendingIdx < settledIdx)
        assertTrue("Pending finality must keep close lease retryable and trigger reconciler", coord.contains("CloseLease.recordRetry") && coord.contains("SellReconciler.requestUrgentTick"))
        val walletRead = exec.substringAfter("private fun readWalletMint7362(").substringBefore("val e = map[mint]")
        assertTrue("an empty RPC response must remain unknown", walletRead.contains("if (map.isEmpty()) return null"))
        val receipt = exec.substringAfter("val preTokenRawFinal = txSellTruth6486?.preTokenRaw7835")
            .substringBefore("val intentFinal =")
        assertTrue("missing signed token balances must remain retryable", receipt.contains("val postTokenRawFinal = txSellTruth6486?.postTokenRaw7835") &&
            receipt.contains("if (preTokenRawFinal == null || postTokenRawFinal == null)") && receipt.contains("return SellResult.FAILED_RETRYABLE"))
        val finalizer = com.lifecyclebot.engine.sell.TxMetaSellFinalizer
        val held = java.math.BigInteger.valueOf(100_000L)
        val missingBalance = finalizer.finalize(held, java.math.BigInteger.ZERO, null, 100L)
        val missingProceeds = finalizer.finalize(held, java.math.BigInteger.ZERO, java.math.BigInteger.ZERO, 0L)
        assertTrue(missingBalance.finality is com.lifecyclebot.engine.sell.TxMetaSellFinalizer.SellFinalityResult.PendingRetry)
        assertTrue(missingProceeds.finality is com.lifecyclebot.engine.sell.TxMetaSellFinalizer.SellFinalityResult.PendingRetry)
        assertTrue(exec.contains("SELL_FINALITY_PENDING_RETRY_NO_PROCEEDS") && exec.contains("No normal SELL journal row"))
        assertFalse("No degraded finality fallback may mark LIVE_SELL_OK or CLOSED", exec.contains("HELIUS_DEGRADED") || exec.contains("finalize-degraded"))
    }

    @Test
    fun live_break_even_uses_live_first_trust_rebase_not_paper_override() {
        val be = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveBreakEvenGuard.kt").readText()
        assertTrue("live trust rebase must exist", be.contains("LIVE TRUST REBASE") && be.contains("liveTerminalEdge") && be.contains("paperAdvisoryEdge"))
        assertTrue("paper memory may only be advisory/capped, but clean proof may bootstrap executable live samples", be.contains("paperAdvisoryEdge * 0.20") && be.contains("minOf(paperAdvisoryEdge, 15.0)") && be.contains("includePartials = false"))
        assertTrue("live terminal rows must be read separately from paper", be.contains("it.mode.equals(\"live\", true)") && be.contains("it.mode.equals(\"paper\", true)"))
        assertTrue("StrategyTelemetry must be capped so partial/paper-heavy leaderboards cannot dominate", be.contains("coerceAtMost(60.0)") && be.contains("minOf(leaderboardEdge, 20.0)"))
    }

    @Test
    fun meme_runtime_authority_activates_all_internal_layers_without_market_fanout() {
        val auth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/EnabledTraderAuthority.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val plan = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TraderRuntimePlan6526.kt").readText()
        assertTrue("Authority enum must expose every internal meme layer except disabled CYCLIC sidecar", listOf("SHITCOIN", "MOONSHOT", "EXPRESS", "QUALITY", "TREASURY", "CASHGEN", "BLUECHIP", "MANIPULATED", "DIP_HUNTER", "PROJECT_SNIPER").all { auth.contains(it) })
        assertTrue("Meme-only publish must include full internal specialist set except CYCLIC", listOf("Trader.QUALITY", "Trader.TREASURY", "Trader.CASHGEN", "Trader.BLUECHIP", "Trader.PROJECT_SNIPER", "Trader.DIP_HUNTER", "Trader.MANIPULATED").all { plan.contains(it) } && !plan.contains("s += EnabledTraderAuthority.Trader.CYCLIC") && bot.contains("plan6526.enabledTraderSet()"))
        // V5.0.7828 — CYCLIC is a MEME specialist (MEME_SPECIALISTS_7828), so it is an internal meme layer too.
        assertTrue("Internal specialists must be ignored by isMemeLiveOnly so markets/perps remain isolated", auth.contains("internalMemeLayers") && auth.contains("Trader.PROJECT_SNIPER") && auth.contains("set - Trader.CRYPTO_ALT - internalMemeLayers"))
        assertTrue("Runtime plan must expose active meme lanes and Cyclic must follow paper/live authority", plan.contains("fun enabledTraderSet()") && bot.contains("val cyclicEnabled6563 = plan6526.paperMode || marketsStartCfg.cyclicTradeEnabled") && !bot.contains("CyclicTradeEngine.setEnabled(false)"))
    }







    @Test
    fun live_preattempt_advisories_cannot_silently_disappear_before_live_buy() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(
            "Live advisory gates before doBuy/liveBuy must log and continue, not return silently",
            exec.contains("LIVE_ADVISORY_NOT_TERMINAL") &&
                exec.contains("SMARTCHART_ADVISORY") &&
                exec.contains("VELOCITY_ADVISORY") &&
                exec.contains("Brain advisory") &&
                exec.contains("action=continue_to_live_buy")
        )
        assertTrue(
            "SmartChart hard block must be paper-only while live continues as advisory",
            exec.contains("SMARTCHART_ADVISORY") &&
                exec.contains("if (!isPaper)") &&
                exec.contains("} else {") &&
                exec.contains("SMARTCHART_BLOCK")
        )
        assertTrue(
            "Hard preattempt returns must be counted as live buy hard rejects instead of BUY 0/0 silence",
            exec.contains("LIVE_PREATTEMPT_HARD_REJECT") &&
                exec.contains("LIVE_ENTRY_REJECTED_SIZE_TOO_THIN_FOR_NON_MICRO_TRADE") &&
                exec.contains("LIVE_BUY_REJECTED_HARD_BLOCK_SECURITY_GUARD") &&
                exec.contains("LIVE_BUY_REJECTED_HARD_BLOCK_EXPOSURE_CAP") &&
                exec.contains("LIVE_BUY_REJECTED_HARD_BLOCK_WALLET_NULL")
        )
    }

    @Test
    fun external_llm_must_be_advisory_not_hard_buy_veto() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val doBuyIdx = exec.indexOf("internal fun doBuy")
        val buyBlock = exec.substring(doBuyIdx, exec.indexOf("val laneTag = resolveExecutionLane(ts, identity)", doBuyIdx))
        assertTrue("Sentience pre-trade veto must be advisory telemetry only", buyBlock.contains("SENTIENCE_VETO_ADVISORY_4189") && buyBlock.contains("ignored_no_hard_veto") && !buyBlock.contains("LLM SENTIENCE VETO"))
        assertTrue("Emergent LLM BLOCK must not return before live buy", buyBlock.contains("EMERGENT_LLM_BLOCK_ADVISORY_4189") && buyBlock.contains("LLM BLOCK ADVISORY") && !buyBlock.contains("🧠 LLM BLOCK: ${'$'}{ts.symbol}"))
    }

    @Test
    fun live_route_guard_does_not_convert_pending_safety_into_no_executable_route() {
        val guard = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutionRouteGuard.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(
            "ExecutionRouteGuard must stay mechanical; safety/rugcheck pending belongs to downstream safety gates, not NO_EXECUTABLE_ROUTE",
            guard.contains("route authority is not safety finality") &&
                guard.contains("val safetyPending") &&
                guard.contains("LIVE_ALLOWED_SAFETY_PENDING_DOWNSTREAM_GATE") &&
                guard.contains("walletSol > 0.0") &&
                !guard.contains("&& safetyFresh") &&
                !guard.contains("SAFETY_NOT_FRESH")
        )
        assertTrue(
            "Executor must still run provider/pretrade/finality after live route selection",
            exec.contains("LIVE_ROUTE_SELECTED") &&
                exec.contains("LIVE_PROVIDER_QUORUM") &&
                exec.contains("PreTradeHardGate.requireLiveBuyAllowed") &&
                exec.contains("ExecutableOpenGate.canOpenExecutablePosition") &&
                exec.contains("LIVE_BUY_REJECTED_HARD_BLOCK_ROUTE_") &&
                !exec.contains("LIVE_BUY_REJECTED_HARD_BLOCK_NO_EXECUTABLE_ROUTE")
        )
    }

    @Test
    fun live_advisory_shape_preserves_executable_lane_without_buy_fail_choke() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(
            "ADVISORY_SHAPE must not freeze FDG-approved executable lanes; it preserves pre-pivot lane authority while style/tactic pivots internally",
            exec.contains("action=preserve_executable_lane") &&
                exec.contains("val prePivotExecutableLane") &&
                exec.contains("val canonicalRoutedLane = when") &&
                exec.contains("stylePivotAdvisory -> prePivotExecutableLane") &&
                exec.contains("STYLE_PIVOT_INNER_LANE_EXECUTABLE") &&
                !exec.contains("return observeOnlyLiveEntry(\"OBSERVE_ONLY_NOT_LIVE_EXECUTABLE\", liveEntryDecision.finalLane.ifBlank { originalLaneForPivot }, \"ADVISORY_SHAPE\")")
        )
        assertTrue(
            "Only unresolved non-executable lanes may observe-only before the actual BUY lease acquisition",
            exec.contains("LIVE_ENTRY_OBSERVED_ONLY") &&
                exec.contains("OBSERVE_ONLY_CANON_LANE_UNRESOLVED") &&
                exec.indexOf("return observeOnlyLiveEntry(\"OBSERVE_ONLY_CANON_LANE_UNRESOLVED\"") < exec.indexOf("val buyLease = ExecutionAttemptLease.acquire") &&
                exec.contains("val buyLeaseProcessor = canonicalRoutedLane") &&
                exec.contains("lane = canonicalRoutedLane") &&
                exec.contains("source = \"Executor.liveBuy.canonicalLane\"")
        )
    }

    @Test
    fun live_fdg_allow_survives_missing_final_candidate_and_version_churn() {
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertTrue(
            "FDG-approved live handoff must soft-restore when transient final candidate state is missing, instead of BUY_FAIL stale-ticket TOKEN_STATE_CHANGED spam",
            gate.contains("LIVE_RESTORE_MISSING_FINAL_CANDIDATE_SOFT_ALLOW") &&
                gate.contains("TOKEN_STATE_CHANGED_NO_FINAL_CANDIDATE") &&
                gate.contains("state_missing_after_fdg_allow") &&
                gate.contains("currentLiquidityUsd > 0.0") &&
                gate.contains("currentSafetyOk") &&
                gate.contains("restoredHardNoReasons.none { trueHardTicketKill(it) }")
        )
        assertTrue(
            "Stale candidate version restore must not be hard-disabled with latestAllows=false; live approved handoff may restore across scanner version churn",
            gate.contains("LIVE_RESTORE_STALE_CANDIDATE_SOFT_ALLOW") &&
                gate.contains("approved_handoff_version_churn") &&
                gate.contains("state.fdgCan == true") &&
                !gate.contains("val latestAllows = false") &&
                !gate.contains("val safetyOk = false")
        )
    }

    @Test
    fun live_fdg_exec_allow_submits_buy_when_no_hard_block() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("Style-pivot defer must be advisory after FDG/EXEC allow, not terminal BUY_FAILED", exec.contains("STYLE_PIVOT_ADVISORY") && exec.contains("ADVISORY_SHAPE") && exec.contains("no_live_buy_fail=true") && !exec.contains("LIVE_ENTRY_DEFERRED_BY_STYLE_PIVOT_$"))
        assertTrue("Approved no-hard-block path must progress into route/provider/order state machine", exec.contains("LIVE_ENTRY_APPROVED") && exec.contains("LIVE_ROUTE_SELECTED") && exec.contains("LIVE_PROVIDER_QUORUM") && exec.contains("LIVE_BUY_SUBMITTED"))
    }

    @Test
    fun style_pivot_is_advisory_not_terminal() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val bad = "emitLiveBuyFail(ts, sol, \"LIVE_ENTRY_DEFERRED_BY_STYLE_PIVOT_"
        assertFalse("Style-pivot advisory must not emit live buy failure", exec.contains(bad))
        assertTrue("Style pivot advisory must use neutral size multiplier, never zero-size terminal defer", exec.contains("val effectiveStyleSizeMultiplier = if (stylePivotAdvisory) 1.0 else liveEntryDecision.sizeMultiplier"))
    }

    @Test
    fun provider_degraded_quorum_fallback() {
        val quorum = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveProviderQuorum.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("Provider quorum must allow DexScreener/PumpFun/CoinGecko fallback without Birdeye/Gecko hostage mode", quorum.contains("DEXSCREENER") && quorum.contains("PUMPFUN") && quorum.contains("BIRDEYE") && quorum.contains("GECKOTERMINAL") && quorum.contains("COINGECKO_SOL_CONTEXT") && quorum.contains("marketCount >= 2"))
        assertTrue("Executor must hard-block only when quorum is actually insufficient", exec.contains("LIVE_PROVIDER_QUORUM_OK") && exec.contains("LIVE_BUY_REJECTED_HARD_BLOCK_PROVIDER_QUORUM"))
    }

    @Test
    fun no_micro_live_trade_unless_enabled() {
        val cfg = java.io.File("src/main/kotlin/com/lifecyclebot/data/BotConfig.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val growth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveGrowthDoctrine.kt").readText()
        val copilot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradingCopilot.kt").readText()
        val sizer = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SmartSizer.kt").readText()
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val unifiedScorer = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/UnifiedScorer.kt").readText()
        val botOrch = java.io.File("src/main/kotlin/com/lifecyclebot/v3/core/BotOrchestrator.kt").readText()
        val edu = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/EducationSubLayerAI.kt").readText()
        val tradeState = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeStateMachine.kt").readText()
        val tradeLife = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeLifecycle.kt").readText()
        val registry = java.io.File("src/main/kotlin/com/lifecyclebot/engine/GlobalTradeRegistry.kt").readText()
        val modeLeniency = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ModeLeniency.kt").readText()
        val permit = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalExecutionPermit.kt").readText()
        val strategy = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LifecycleStrategy.kt").readText()
        val eligibility = java.io.File("src/main/kotlin/com/lifecyclebot/v3/eligibility/EligibilityGate.kt").readText()
        val fatalRisk = java.io.File("src/main/kotlin/com/lifecyclebot/v3/risk/FatalRiskChecker.kt").readText()
        val fluid = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/FluidLearningAI.kt").readText()

        assertTrue("Config must use adaptive learned compounding, not a fixed micro/bootstrap stake", cfg.contains("val BotConfig.minLiveBuySol: Double get() = 0.005") && cfg.contains("val BotConfig.allowLiveMicroProbe: Boolean get() = true") && cfg.contains("ADAPTIVE_LEARNED_COMPOUNDING") && !cfg.contains("MICRO_COMPOUNDING"))
        assertTrue("Growth doctrine floors must be dust bounds only; fluid sizing remains wallet/lane/movement/liquidity driven", growth.contains("V5.0.4021_ADAPTIVE_LEARNED_GROWTH_CORE") && growth.contains("else -> 0.005") && growth.contains("primary fluid sizing authorities"))
        // V5.0.7835/7868 — the executor honours the sealed FDG size and never inflates or re-clamps it.
        assertTrue("Pending-proof state must not force a fixed micro stake", exec.contains("livePendingProofPenalty") && !exec.contains("LIVE_PENDING_PROOF_MICRO_CAP"))
        assertTrue("Live buy path keeps explicit below-floor telemetry while allowing configured micro probes", exec.contains("LIVE_ENTRY_REJECTED_SIZE_TOO_THIN_FOR_NON_MICRO_TRADE") && !exec.contains("LIVE_BUY_SIZE_RAISED_TO_MIN_EXECUTABLE"))
        assertTrue("TradingCopilot must not relax live confidence/size under bootstrap", copilot.contains("no live bootstrap thresholds") && copilot.contains("TradeMood.EMERGENCY_BRAKE -> 25.0") && copilot.contains("TradeMood.EMERGENCY_BRAKE -> 0.25") && !copilot.contains("bootstrapProg") && !copilot.contains("tradesObserved < 50"))
        assertTrue("SmartSizer must consume lane feedback from trade 1 without exploration bootstrap ramp", sizer.contains("minTrades = 1") && sizer.contains("sample-weighted") && sizer.contains("No live bootstrap/exploration size ramp") && !sizer.contains("FreeRangeMode.explorationSizeMultiplier()"))
        assertTrue("FDG bootstrap confidence bypass must be paper-only; live uses adaptive state from trade 1", fdg.contains("isBootstrapPhase = isPaperMode") && fdg.contains("(isPaperMode && (isBootstrapPhase || totalTradesForBypass < 500") && fdg.contains("liveAdaptiveFromTrade1"))
        assertTrue("BotService bootstrap force/score/size gates must be paper-only for live layers", bot.contains("RuntimeModeAuthority.isPaper() && forceBootstrapEntry") && bot.contains("PAPER_BOOTSTRAP_BLOCKED") && bot.contains("getBootstrapSizeMultiplier() else 1.0") && !bot.contains("SHITCOIN_BOOTSTRAP_FORCE_SUPPRESSED"))
        assertTrue("V3 scorer/orchestrator bootstrap bypass must exclude LIVE mode", unifiedScorer.contains("ctx.mode != com.lifecyclebot.v3.core.V3BotMode.LIVE && learningProgress < 0.40") && botOrch.contains("ctx.mode != V3BotMode.LIVE && learningProgress < 0.40"))
        assertTrue("Lifecycle cooldown/registry bootstrap speeds must be paper-only", tradeState.contains("RuntimeModeAuthority.isPaper()") && tradeLife.contains("RuntimeModeAuthority.isPaper()") && registry.contains("RuntimeModeAuthority.isPaper()"))
        assertTrue("Education layer diagnostics must not report all layers active in live bootstrap", edu.contains("RuntimeModeAuthority.isPaper() && learningProgress < 0.40") && edu.contains("LIVE diagnostics must reflect real layer"))
        assertTrue("Safety-ish learning bypasses must be paper-only: no live SKIP/trust/bridge/cooldown/probation/permit/free-range fatal override", bot.contains("val allowSkipForLearning = isBootstrap") && bot.contains("RuntimeModeAuthority.isPaper() && com.lifecyclebot.engine.FreeRangeMode.isWideOpen()") && bot.contains("RuntimeModeAuthority.isPaper() && FreeRangeMode.isWideOpen()") && exec.contains("val lenientMode = isPaperMode") && registry.contains("val lenientMode = isPaperMode") && permit.contains("RuntimeModeAuthority.isPaper() && FreeRangeMode.isWideOpen()") && strategy.contains("val isLenient = isBootstrap") && modeLeniency.contains("return isPaperMode") && !modeLeniency.contains("return true") && eligibility.contains("RuntimeModeAuthority.isPaper() && com.lifecyclebot.engine.FreeRangeMode.isWideOpen()") && fatalRisk.contains("RuntimeModeAuthority.isPaper() && com.lifecyclebot.engine.FreeRangeMode.isWideOpen()") && fluid.contains("RuntimeModeAuthority.isPaper() && com.lifecyclebot.engine.FreeRangeMode.isWideOpen()") && !bot.contains("pre5000LearningOpen || hasProvenEdge"))
    }

    @Test
    fun live_sell_reconciler_must_start() {
        val service = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val recon = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellReconciler.kt").readText()
        assertTrue("Live startup must expose sell reconciler health", service.contains("SELL_RECONCILER") && service.contains("SELL_RECONCILER_LIVE_STARTUP_HARD_FAIL"))
        assertTrue("Sell reconciler must expose running/tick/age state", recon.contains("isStarted") && recon.contains("totalTicks") && recon.contains("lastTickAtMs") && recon.contains("isLiveAlive"))
    }

    @Test
    fun quality_owner_requires_quality_liquidity() {
        val service = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue("QUALITY owner must require route/liquidity/mcap/safety proof while holder-blind proof soft-allows into downstream size shaping", service.contains("qualityLaneProofOk") && service.contains("qualityStructure = routeProof && safeEnough && ts.lastLiquidityUsd >= minLiq7389 && ts.lastMcap >= minMcap7389") && service.contains("QUALITY_OWNER_HOLDER_PROOF_BLIND_SOFT_ALLOW") && service.contains("QUALITY_OWNER_PROOF_REJECTED") && service.contains("QUALITY_PRIMARY_PROOF_REJECTED"))
    }


    @Test
    fun style_pivot_inner_lane_can_be_executable_with_proof() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(
            "Style-pivot advisory must preserve throughput through lane-local executable pivots",
            exec.contains("STYLE_PIVOT_INNER_LANE_EXECUTABLE") &&
                exec.contains("innerLaneExecutablePivot") &&
                exec.contains("pivotHasExecutionProof") &&
                exec.contains("stylePivotAdvisory -> prePivotExecutableLane")
        )
    }

    @Test
    fun negative_ev_lane_no_compounding_size() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("Negative-EV SHITCOIN/PRESALE must be size-shaped, not hard-blocked before quality throughput", exec.contains("SHITCOIN_NEGATIVE_EV_SIZE_SHAPED") && exec.contains("PRESALE_SNIPE_NEGATIVE_EV_SIZE_SHAPED") && exec.contains("LIVE_LANE_CAPITAL_SHAPED") && exec.contains("sizeAuthority=SEALED_INTENT_7835") && !exec.contains("LIVE_BUY_REJECTED_HARD_BLOCK_NEGATIVE_EV_LANE"))
    }

    @Test
    fun canonical_learning_carries_real_trade_size_context() {
        val canonical = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CanonicalLearning.kt").readText()
        val builder = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CanonicalFeaturesBuilder.kt").readText()
        val helper = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CanonicalPublishHelper.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val behavior = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BehaviorLearning.kt").readText()
        assertTrue("Canonical outcome must carry real entry size, bucket, and SOL-weighted return", canonical.contains("entrySizeSol") && canonical.contains("sizeBucket") && canonical.contains("solWeightedReturn") && canonical.contains("object CanonicalSizeContext"))
        assertTrue("Real-size buckets must separate dust/probe/reduced/quality/conviction samples", canonical.contains("DUST_SIZE") && canonical.contains("PROBE_SIZE") && canonical.contains("REDUCED_SIZE") && canonical.contains("QUALITY_SIZE") && canonical.contains("CONVICTION_SIZE"))
        assertTrue("CandidateFeatures must include sizeBucket so strategy signatures can learn real sizing", canonical.contains("val sizeBucket: String") && builder.contains("sizeBucket = CanonicalSizeContext.bucket(entrySizeSol)") && builder.contains("add(\"size\")") && behavior.contains("f.sizeBucket.ifBlank"))
        assertTrue("All canonical producers must publish size context", helper.contains("entrySizeSol") && helper.contains("CanonicalSizeContext.bucket") && exec.contains("canonicalEntrySizeSol") && exec.contains("CanonicalSizeContext.solWeightedReturn") && canonical.contains("legacyEntrySizeSol"))
    }

    @Test
    fun live_style_pivot_router_promotes_bleeders_to_quality_not_defensive_probes() {
        val router = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveStylePivotRouter.kt").readText()
        val breakEven = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveBreakEvenGuard.kt").readText()
        val bleeder = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BleederMemoryRouter.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()

        assertTrue("LiveStylePivotRouter component must exist and return final lane/style/size/proof decision", router.contains("object LiveStylePivotRouter") && router.contains("finalLane") && router.contains("finalStyle") && router.contains("sizeMultiplier") && router.contains("confirmationRequirement"))
        assertFalse("Live mode must not route to defensive probes", router.contains("DEFENSIVE_PROBE") || router.contains("decision = \"PROBE\"") || router.contains("BREAK_EVEN_PROBE_ALLOWED_BELOW_COST_MODEL"))
        assertTrue("EXPRESS bleeder must pivot inside EXPRESS, not promote to quality", router.contains("EXPRESS_BLEEDER_INNER_LANE_PIVOT") && router.contains("EXPRESS_BLEEDER_AWAIT_QUALITY_PROOF"))
        assertTrue("Treasury/CashGen must be an active lane-local promotion target", router.contains("TREASURY_CASHGEN_CONSERVATIVE_STRUCTURE_7403") && breakEven.contains("\"CASHGEN\" -> setOf(\"CASHGEN\", \"TREASURY\")"))
        assertTrue("CYCLIC bleeder must pivot inner tactic only with proof", router.contains("CYCLIC_PULLBACK_RECLAIM_INNER_LANE_PIVOT") && router.contains("CYCLIC_BLEEDER_INNER_LANE_PIVOT") && router.contains("CYCLIC_BLEEDER_AWAIT_QUALITY_PROOF"))
        assertTrue("WHALE/COPY cannot direct-trigger full live; it must become lane-local confirmation", router.contains("WHALE_COPY_INNER_LANE_CONFIRMATION_NO_DIRECT_TRIGGER") && router.contains("WALLET_RECOVERED_PROVEN_PROMOTION") && router.contains("WHALE_COPY_AWAIT_REPEAT_WIN_AND_PROOF"))
        assertTrue("MOONSHOT S41-60 must not native-live buy; only LDQ rescue or toxic defer", router.contains("MOONSHOT_S41_60_INNER_LANE_SMART_CONFIRMATION_V4545") && router.contains("MOONSHOT_S41_60_LIVE_TOXIC_DEFER_V4153") && router.contains("scoreBand == \"S41-60\""))
        assertTrue("SHITCOIN live bleed must re-educate/depth-shape, not rename itself into quality", router.contains("SHITCOIN_LIVE_BLEED_REEDUCATE_VOLUME_IGNITION") && !router.contains("SHITCOIN_LIVE_BLEED_QUALITY_PROMOTION") && router.contains("SHITCOIN_THIN_ROUTE_DEPTH"))
        assertTrue("Fresh 1k-5k SHITCOIN depth must become live-adaptive or clean high-confidence reduced quality routing", router.contains("SHITCOIN_THIN_ROUTE_DEPTH_LIVE_ADAPTIVE_REEDUCATE_4545") && router.contains("pivotThinDepthToQuality") && router.contains("LiveMaturityAuthority.snapshot()") && router.contains("cleanHighConfidenceBootstrap"))
        assertTrue("Low-score QUALITY and thin PRESALE/TREASURY live entries must defer at source", router.contains("QUALITY_LOW_SCORE_LIVE_DEFER") && router.contains("PRESALE_AWAIT_MIN_DEPTH_AND_PROOF") && router.contains("TREASURY_CASHGEN_AWAIT_CONSERVATIVE_STRUCTURE_7403"))
        assertTrue("LiveBreakEvenGuard must use live-first terminal edge with capped paper advisory", breakEven.contains("liveTerminalEdge") && breakEven.contains("paperAdvisoryEdge") && breakEven.contains("TradeHistoryStore.getRecentValidClosedTrades") && breakEven.contains("LIQUIDITY_DEPTH_QUALITY") && breakEven.contains("PULLBACK_RECLAIM"))
        assertTrue("LiveBreakEvenGuard must calculate all-in required edge", breakEven.contains("FieldManual7715.roundTripCostPct7766(") && breakEven.contains("givebackBufferPct") && breakEven.contains("minProfitBufferPct"))
        assertTrue("Router must emit required live break-even decision log", router.contains("LIVE_BREAK_EVEN_CHECK") && router.contains("expectedEdge") && router.contains("requiredEdge") && router.contains("pivotReason"))
        assertTrue("Below-cost routes must defer for real quality edge instead of probe, while green bootstrap/live-adaptive clean-proof quality gaps can full-quality release outside toxic MOONSHOT S41-60", router.contains("BREAK_EVEN_DEFER_QUALITY_EDGE_NOT_CONFIRMED") && router.contains("BREAK_EVEN_LIVE_ADAPTIVE_FULL_QUALITY_RELEASE") && router.contains("BREAK_EVEN_GREEN_BOOTSTRAP_FULL_QUALITY_RELEASE") && router.contains("canGreenBootstrapFullQualityRelease") && router.contains("qualityReleaseMultiplier") && router.contains("liveBootstrapGreen") && router.contains("MOONSHOT_S41_60_LIVE_TOXIC_DEFER_V4153"))
        val growth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveGrowthDoctrine.kt").readText()
        assertTrue("Live growth doctrine must be materially aggressive for 2x-5x/day target", growth.contains("AGGRESSIVE_2X_5X_LIVE_WALLET_GROWTH") && growth.contains("\"MOONSHOT\" -> 0.35") && growth.contains("walletSol < 10.0 -> 1.250"))
        assertTrue("Final live sizing must emit full growth/cap telemetry", exec.contains("GROWTH_MODE_TRACE") && exec.contains("liquidityCap") && exec.contains("walletCap") && exec.contains("minExec"))
        assertTrue("V5.0.6083: all paper/live lanes must receive tick-time runner/hard-floor protection", bot.contains("V5.0.6083") && bot.contains("TICK_HARD_FLOOR") && bot.contains("TICK_PROFIT_LOCK") && !bot.contains("""ForensicLogger.lifecycle("TICK_PROFIT_LOCK_SKIPPED_LANE"""))
        assertFalse("V5.0.6083: universal tick protection must not retain an always-true wrapper", bot.contains("tickProfitLockEligible"))
        assertTrue("V5.0.4152: tick/universal peak-lock exits must use the same FluidLearningAI high-lock floor shown in UI, not stale loose peak ratios",
            bot.contains("UI/EXEC HIGH-LOCK PARITY") && bot.contains("TICK_PROFIT_LOCK_EXEC_PRICE_REBASE") &&
            bot.contains("FluidLearningAI.getDynamicFluidStop") && bot.contains("pnlPctNow >= lockedFloor") &&
            bot.contains("UNIVERSAL_PEAK_LOCK_peak") && bot.contains("fluidLockFloor") && bot.contains("highLockImmediate"))
        val exec4153 = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("V5.0.4153: cumulative 100pct partials must stamp terminal FULL_EXIT_100PCT, not partial_100pct", exec4153.contains("FULL_EXIT_100PCT") && exec4153.contains("newSoldPct >= 99.9") && !exec4153.contains("partial_100pct"))
        assertTrue("BleederMemoryRouter must use live-only recent closed rows", bleeder.contains("mode.equals(\"live\"") && bleeder.contains("n20") && bleeder.contains("n50") && bleeder.contains("n100") && bleeder.contains("deepLosses50") && bleeder.contains("failedBasisCount") && bleeder.contains("orphanCount"))
        assertTrue("liveBuy must emit decision before lease/quote, record pivot size against the sealed intent (V5.0.7835), and bucket style-pivot advisory reasons", exec.contains("LIVE_ENTRY_DECISION") && exec.contains("LiveStylePivotRouter.route") && exec.contains("sizeAuthority=SEALED_INTENT_7835") && exec.contains("STYLE_PIVOT_ADVISORY") && exec.contains("STYLE_PIVOT_ADVISORY_REASON_"))
        assertTrue(
            "proof-finalized live journal must preserve the pivoted lane from its own committed entry",
            exec.contains("tradingMode  = routedLaneTag") &&
                exec.contains("tradingMode = entryPosition9508.tradingMode.ifBlank") &&
                exec.contains("routedLaneTag.ifBlank"),
        )
        assertTrue(exec.contains("entryPosition9508 = entry9508, isCurrentLot9508 = isCurrentLot9508"))
        assertTrue(exec.contains("val entry9508 = VerifiedEntryHandoff9508.forSeal(capturedEntry9508, committedReceipt9508)"))
    }


    @Test
    fun live_entries_require_persisted_mint_market_snapshot_before_commit() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        assertTrue("Executor must define a mint entry market snapshot containing price/mcap/liquidity/pool/source", exec.contains("data class MintEntryMarketSnapshot") && exec.contains("marketCapUsd") && exec.contains("liquidityUsd") && exec.contains("poolAddress") && exec.contains("priceSource"))
        assertTrue("mcap must be optional metadata, not a live-buy executable-basis choke", exec.contains("mcap is learning/report metadata, not executable basis") && exec.contains("marketCapUsd >= 0.0") && exec.contains("MINT_ENTRY_MARKET_SNAPSHOT_MCAP_UNKNOWN"))
        assertTrue("pool metadata must not be an executable accounting-basis choke", exec.contains("pool/route id is route metadata") && exec.contains("MINT_ROUTE:") && exec.contains("MINT_ENTRY_MARKET_SNAPSHOT_POOL_SENTINEL") && !exec.contains("poolAddress.isNotBlank() && priceSource.isNotBlank()"))
        assertTrue("Style router must not re-choke mint-route entries on missing pool metadata", java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveStylePivotRouter.kt").readText().contains("Jupiter/executor remains the hard route authority later") && !java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveStylePivotRouter.kt").readText().contains("ts.lastPricePoolAddr.isNotBlank() || ts.pairAddress.isNotBlank()"))
        assertTrue("liveBuy must emit a BUY fail reason if the executable market snapshot is truly missing", exec.contains("ENTRY_MARKET_SNAPSHOT_MISSING_DEFERRED") && exec.contains("""emitLiveBuyFail(ts, sol, "ENTRY_MARKET_SNAPSHOT_MISSING_DEFERRED"""))
        assertTrue("valid entry snapshots must be stored into TokenState and TokenMetaCache", exec.contains("MINT_ENTRY_MARKET_SNAPSHOT_STORED") && exec.contains("TokenMetaCache.get(ctx).register") && exec.contains("Field.MCAP_USD, snap.marketCapUsd, \"ENTRY_SNAPSHOT_7382\"") /* superseded by V5.0.8553: the one store */ && exec.contains("lastLiquidityUsd = snap.liquidityUsd"))
        assertTrue("liveBuy must rehydrate executable snapshot fields from TokenMetaCache before deferring", exec.contains("hydrateMintEntryMarketSnapshotFromCache") && exec.contains("MINT_ENTRY_MARKET_SNAPSHOT_CACHE_HYDRATED") && exec.contains("cached.lastPriceSource") && exec.contains("TOKEN_META_CACHE"))
        assertTrue("intake cache hydration must restore cached price source as well as price/pool/dex", bot.contains("fresh.lastPriceSource = cached.lastPriceSource") && bot.contains("cachedForIntake.lastPriceSource"))
        assertTrue("live Position and BUY journal rows must stamp snapshot mcap/liquidity/source/pool", exec.contains("entryMcap    = entryMarketSnapshot.marketCapUsd") && exec.contains("entryLiquidityUsd = entryMarketSnapshot.liquidityUsd") && exec.contains("entryMcapUsd = com.lifecyclebot.engine.truth.EntryMcapReconcile8237.reconciled8237(entryMarketSnapshot.marketCapUsd, entryMarketSnapshot.priceUsd, verifiedEntryPrice)") && exec.contains("entryPriceSource = entryMarketSnapshot.priceSource") && exec.contains("entryPoolAddress = entryMarketSnapshot.poolAddress"))
        assertTrue("UI must not repair open-position basis from current refs/journal fallbacks", main.contains("UI is not a price-basis authority") && main.contains("OPEN_POSITION_UI_BASIS_WAIT") && main.contains("action=no_ui_repair"))
        assertFalse("UI recovery must not mutate entryPrice from recoveredEntry anymore", main.contains("ts.position = p0.copy") && main.contains("entryPrice = recoveredEntry"))
        assertFalse("UI must not use ts.ref/current fallback as recovered current price", main.contains("existing?.ref, recoveredEntry"))
    }

    @Test
    fun open_position_pnl_must_use_price_basis_authority() {
        val authority = java.io.File("src/main/kotlin/com/lifecyclebot/engine/OpenPnlSanity.kt").readText()
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val persist = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PositionPersistence.kt").readText()
        val shit = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ShitCoinTraderAI.kt").readText()
        val moon = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        val quality = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/QualityTraderAI.kt").readText()
        assertTrue("OpenPnlSanity must reject unknown/synthetic extreme basis ratios", authority.contains("PRICE_BASIS_UNTRUSTED_EXTREME_RATIO") && authority.contains("SYNTHETIC_PRICE_BASIS_EXTREME_PNL") && authority.contains("OPEN_PNL_BASIS_REJECTED"))
        assertTrue("Unified Open Positions must show basis wait instead of fake mega PnL", main.contains("MainActivity.renderRow") && main.contains("basis wait") && main.contains("basisTrusted"))
        assertTrue("ShitCoin Degen card must also use basis authority", main.contains("MainActivity.shitcoinFast") && main.contains("MainActivity.shitcoinBuild"))
        assertTrue("Core lane exits must not update peak/lock/exit from raw current-entry ratios", shit.contains("OpenPnlSanity.inspect") && moon.contains("OpenPnlSanity.inspect") && quality.contains("OpenPnlSanity.inspect"))
        assertTrue("BotService rapid stop / stale / promotion paths must use basis authority", bot.contains("BotService.rapidStop") && bot.contains("BotService.rapidSubTraderFloor") && bot.contains("BotService.heldPivot") && bot.contains("qualityPromotionPnl"))
        assertTrue("Position persistence must preserve price-basis metadata", persist.contains("entryPriceSource") && persist.contains("entryPoolAddress") && persist.contains("lastPriceSource") && persist.contains("priceBasisRescaled"))
        val store = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val paperSanity = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PaperLearningSanity.kt").readText()
        val learningSanity = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LearningPnlSanitizer.kt").readText()
        val rowSanity = java.io.File("src/main/kotlin/com/lifecyclebot/engine/learning/TradeRowSanityCheck.kt").readText()
        val startup = java.io.File("src/main/kotlin/com/lifecyclebot/engine/StartupReconciler.kt").readText()
        val v3Journal = java.io.File("src/main/kotlin/com/lifecyclebot/engine/V3JournalRecorder.kt").readText()
        assertTrue("Canonical journal/accounting must reject BUY/SELL rows missing executable entry basis", store.contains("if (isBuyLike(t.side))") && store.contains("t.entryCostSol <= 0.0") && store.contains("t.entryPriceSnapshot <= 0.0") && paperSanity.contains("PAPER_BUY_ENTRY_BASIS_MISSING") && learningSanity.contains("MISSING_ENTRY_COST_BASIS") && rowSanity.contains("MISSING_COST_BASIS"))
        assertTrue("Wallet/live recovery with unknown cost basis must be visibly basis-unknown and recovery-locked", startup.contains("WALLET_RECOVERY_SYNTHETIC_BASIS_UNKNOWN") && startup.contains("WALLET_RECOVERY_NOPRICE_BASIS_UNKNOWN") && startup.contains("JOURNAL_RECOVERY_BASIS_UNKNOWN") && bot.contains("HOST_WALLET_TRACKER_BASIS_UNKNOWN") && persist.contains("RESTORED_LIVE_BASIS_UNKNOWN") && startup.contains("RecoveryLockTracker.lock"))
        assertTrue("V3 journal direct rows must stamp self-contained entry basis for audit exports", v3Journal.contains("entryPriceSnapshot = entryPrice") && v3Journal.contains("entryCostSol = sizeSol") && v3Journal.contains("remainingQtyToken") && v3Journal.contains("soldQtyToken"))
    }


    @Test
    fun learning_pnl_sanitizer_blocks_poisoned_training_fanout() {
        val sanitizer = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LearningPnlSanitizer.kt").readText()
        val tokenWin = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenWinMemory.kt").readText()
        val strategy = java.io.File("src/main/kotlin/com/lifecyclebot/engine/StrategyTelemetry.kt").readText()
        val history = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val canonical = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CanonicalLearning.kt").readText()
        val collective = java.io.File("src/main/kotlin/com/lifecyclebot/collective/CollectiveLearning.kt").readText()
        val sanity = java.io.File("src/main/kotlin/com/lifecyclebot/engine/learning/TradeRowSanityCheck.kt").readText()
        val report = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ReportingHub.kt").readText()
        assertTrue("Learning sanitizer must define finite trainable PnL bounds", sanitizer.contains("MAX_TRAINABLE_PNL_PCT = 100_000.0") && sanitizer.contains("PNL_PCT_ABOVE_TRAINABLE_MAX") && sanitizer.contains("PNL_PCT_SOL_BASIS_MISMATCH") && sanitizer.contains("emit: Boolean = true"))
        assertTrue("TokenWinMemory must reject impossible PnL before recording", tokenWin.contains("LearningPnlSanitizer.inspectPct") && tokenWin.contains("return") && tokenWin.contains("quarantinedLegacy"))
        assertTrue("TokenWinMemory exports must filter already-poisoned persisted aggregates", tokenWin.contains("sanePatternStats") && tokenWin.contains("saneTokenStats") && tokenWin.contains("saneWinner") && tokenWin.contains("exportPatternAggregates"))
        // V5.0.6875 — this used to assert the literal display string
        // "(SELL+PARTIAL_SELL with ...)" from formatForPipelineDump's header. That
        // header was inaccurate: the dump used computeLeaderboard's default
        // includePartials = true while every decision consumer passes false, so the
        // operator's expectancy block described a different leaderboard from the one
        // driving behaviour. The header is now honest ("terminal SELL closes only"),
        // so the assertion checks the real invariant instead of the prose: the money
        // view still fetches partial rows, expectancy still supports the toggle, and
        // the same sanitizer still guards every row.
        assertTrue("StrategyTelemetry money view must include partial closes and use the same sanitizer", strategy.contains("PARTIAL_SELL") && strategy.contains("LearningPnlSanitizer.inspectTrade") && strategy.contains("includePartials = true") && strategy.contains("includePartials: Boolean"))
        assertTrue("StrategyTelemetry expectancy surfaces must exclude partials so they match the decision path", strategy.contains("computeLeaderboard(includePartials = false)") && strategy.contains("terminal SELL closes only"))
        assertTrue("Canonical learning bus must suppress poisoned rows without deleting journal rows", canonical.contains("LearningPnlSanitizer.inspectTrade") && canonical.contains("only strategy-learning fanout is suppressed"))
        assertTrue("Hive trade/pattern side doors must be guarded", collective.contains("suspend fun uploadTrade") && collective.contains("uploadWhaleEffectiveness") && collective.contains("broadcastHotToken") && collective.contains("LearningPnlSanitizer.inspectPct"))
        assertTrue("TradeRowSanityCheck must cover partial sells too", sanity.contains("PARTIAL_SELL") && sanity.contains("LearningPnlSanitizer.inspectTrade"))
        assertTrue("Unified report must surface learning quarantine counts", report.contains("learningQuarantineLine") && report.contains("LEARNING_PNL_QUARANTINED"))
    }


    @Test
    fun unified_report_is_compact_and_includes_learning_tuning_journal() {
        val hub = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ReportingHub.kt").readText()
        assertFalse("Whole report must not be cut to fit a single chat message", hub.contains("MAX_UNIFIED_REPORT_CHARS") || hub.contains("REPORT_TRUNCATED_UNEXPECTED"))
        assertTrue("Unified report scope must include learning/tuning/journal", hub.contains("learning / tuning / journal") && hub.contains("LEARNING + TUNING STATE") && hub.contains("TRADE JOURNAL SUMMARY"))
        assertTrue("Unified report retains full pipeline before reversible compaction", hub.contains("PIPELINE HEALTH: COMPLETE SNAPSHOT") && hub.contains("PipelineHealthCollector.dumpText()"))
        assertTrue("Learning section must include local and collective memory", hub.contains("TokenWinMemory.getPatternSummary") && hub.contains("LosingPatternMemory.formatForPipelineDump") && hub.contains("CollectiveLearning.getInsightsSummary"))
        assertTrue("Tuning section must include active tuners", hub.contains("PatternAutoTuner.getStatus") && hub.contains("LaneExitTuner.formatForPipelineDump") && hub.contains("StrategyHypothesisEngine.formatForPipelineDump") && hub.contains("UnifiedPolicyHead.formatForPipelineDump"))
        assertTrue("Journal section must use canonical bounded store summaries", hub.contains("TradeHistoryStore.getCanonicalTotals") && hub.contains("TradeHistoryStore.getLifetimeStats") && hub.contains("TradeHistoryStore.getRecentValidClosedTrades"))
        assertTrue("Unified report must have timeout/degraded fallback instead of freezing", hub.contains("REPORT_BUILD_TIMEOUT_MS") && hub.contains("buildEmergencyText") && hub.contains("AATE REPORT DEGRADED") && hub.contains("withTimeout"))
        assertFalse("Unified report must not dump raw journal CSV/export rows", hub.contains("TradeJournal.export") || hub.contains("CSV") || hub.contains("buildJournal(tokens)"))
    }


    @Test
    fun hive_pattern_edges_are_consumed_by_collective_ai() {
        val collective = java.io.File("src/main/kotlin/com/lifecyclebot/collective/CollectiveLearning.kt").readText()
        val collectiveAi = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/CollectiveIntelligenceAI.kt").readText()
        val scorer = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/UnifiedScorer.kt").readText()
        assertTrue("CollectiveLearning must expose candidate-matched hive pattern edges", collective.contains("data class HivePatternEdge") && collective.contains("fun getPatternEdgesForCandidate"))
        assertTrue("Hive pattern edge must match TokenWinMemory aggregate dimensions", collective.contains("mcap_bucket") && collective.contains("liq_ratio") && collective.contains("buy_pressure") && collective.contains("symbol_pattern"))
        assertTrue("CollectiveAI must consume hive pattern edges", collectiveAi.contains("HIVE_PATTERN_EDGE") && collectiveAi.contains("getPatternEdgesForCandidate"))
        assertTrue("Hive pattern edge must be bounded", collectiveAi.contains("coerceIn(-14, 14)") && collectiveAi.contains("coerceIn(-5, 5)"))
        assertTrue("UnifiedScorer must pass candidate mcap/buy-pressure into CollectiveAI", scorer.contains("marketCapUsd = candidate.marketCapUsd") && scorer.contains("buyPressurePct = candidate.buyPressurePct"))
        assertFalse("Hive pattern edge must not become a hard veto", collectiveAi.contains("fatal = true") || collectiveAi.contains("score = -100") || collectiveAi.contains("return emptyList"))
    }


    @Test
    fun hive_sync_uploads_journal_rows_and_local_pattern_aggregates() {
        val collective = java.io.File("src/main/kotlin/com/lifecyclebot/collective/CollectiveLearning.kt").readText()
        val tokenWin = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenWinMemory.kt").readText()
        val history = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val ui = java.io.File("src/main/kotlin/com/lifecyclebot/ui/CollectiveBrainActivity.kt").readText()
        val forceSync = collective.substring(collective.indexOf("suspend fun forceSyncNow"))
        assertTrue("TokenWinMemory must export aggregate pattern payloads", tokenWin.contains("fun exportPatternAggregates") && tokenWin.contains("ExportedPatternAggregate"))
        assertTrue("CollectiveLearning must bulk upload local pattern aggregates", collective.contains("uploadLocalPatternAggregates") && collective.contains("LOCAL_PATTERN|") && collective.contains("patternHash"))
        assertTrue("Pattern aggregate upload must be idempotent", collective.contains("ON CONFLICT(pattern_hash) DO UPDATE SET") && collective.contains("excluded.total_trades"))
        assertTrue("manual sync must upload patterns before download", forceSync.contains("val uploadedPatterns = uploadLocalPatternAggregates()") && forceSync.indexOf("val uploadedPatterns = uploadLocalPatternAggregates()") < forceSync.indexOf("downloadAll()"))
        assertTrue("Hive Sync button must force a real reconnect when disabled instead of returning stale LOCAL ONLY", collective.contains("ensureConnected(force: Boolean = false)") && forceSync.contains("ensureConnected(force = true)") && forceSync.contains("SYNC FAILED") && forceSync.contains("Last init error"))
        assertTrue("Hive Diagnostics must force reconnect and report the captured init/probe failure", collective.contains("runDiagnostics") && collective.contains("ensureConnected(force = true)") && collective.contains("Reconnect forced: true") && collective.contains("lastInitError.ifBlank"))
        val tursoClient = java.io.File("src/main/kotlin/com/lifecyclebot/collective/TursoClient.kt").readText()
        assertTrue("Turso connection test must preserve HTTP/parse/auth errors instead of collapsing them to false", tursoClient.contains("suspend fun testConnectionResult") && tursoClient.contains("QueryResult(success = false") && tursoClient.contains("Connection test failed: ${'$'}{result.error}"))
        assertTrue("background sync must upload patterns before download", collective.contains("uploadLocalPatternAggregates()") && collective.contains("downloadAll()"))
        assertTrue("canonical journal rows must upload to hive", history.contains("uploadCollectiveJournalRow") && history.contains("CollectiveLearning.uploadJournalTradeRow"))
        assertTrue("journal upload must use deterministic key", collective.contains("sha256(\"JOURNAL|"))
        assertFalse("hive sync must not depend on UI activity to upload patterns", ui.contains("uploadLocalPatternAggregates"))
        assertFalse("journal hive upload must not be blocked by scratch BUY filter", history.contains("uploadTrade(") && history.contains("side = side"))
    }


    @Test
    fun specialist_moe_gate_weights_components_without_veto_or_zeroing() {
        val moe = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/SpecialistMoEGate.kt").readText()
        val scorer = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/UnifiedScorer.kt").readText()
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue("MoE gate must exist", moe.contains("object SpecialistMoEGate"))
        assertTrue("MoE must consume Education evidence", moe.contains("EducationSubLayerAI.getLayerAccuracy") && moe.contains("EducationSubLayerAI.getLayerMaturity"))
        assertTrue("MoE must consume MetaCog trust", moe.contains("MetaCognitionAI.getTrustMultiplier"))
        assertTrue("MoE must be bounded", moe.contains("FLOOR = 0.75") && moe.contains("CAP = 1.25"))
        assertTrue("MoE must preserve non-zero votes", moe.contains("nonZeroRounded"))
        assertTrue("UnifiedScorer must apply MoE before final ScoreCard", scorer.contains("SpecialistMoEGate.apply(gatedComponents, candidate, ctx)") &&
            scorer.contains("ScoreCard(moeComponents + listOfNotNull(bandComponent8522))"))
        assertTrue("MoE telemetry must be report-visible", collector.contains("SpecialistMoEGate.formatForPipelineDump"))
        assertFalse("MoE must not introduce hard veto", moe.contains("fatal = true") || moe.contains("return emptyList") || moe.contains("return false"))
        assertFalse("MoE must not call an LLM/API on scorer hot path", moe.contains("GeminiCopilot") || moe.contains("Groq") || moe.contains("rawText") || moe.contains("http"))
    }


    @Test
    fun runtime_doctor_classifies_strategy_bleed_and_mechanical_degradation() {
        val dbg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/StateDebuggerAI.kt").readText()
        val doctor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeDoctor.kt").readText()
        val report = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ReportingHub.kt").readText()
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue("doctor diagnosis must expose state", dbg.contains("val state: String = faultCode"))
        assertTrue("doctor diagnosis must expose subsystem owner", dbg.contains("val subsystem: String = \"runtime\""))
        assertTrue("strategy bleed must be classified separately from invariant faults", dbg.contains("STRATEGY_BLEED") && dbg.contains("wr < 20.0"))
        assertTrue("mechanical degradation must catch ANR hints", dbg.contains("MECHANICAL_FAULT") && dbg.contains("anrHints >= 3"))
        assertTrue("doctor must expose latest diagnosis", doctor.contains("fun currentDiagnosis()"))
        assertTrue("forensic report must print state/subsystem", report.contains("state=${'$'}{doctor.diagnosis.state}") && report.contains("subsystem=${'$'}{doctor.diagnosis.subsystem}"))
        assertTrue("pipeline root cause must consume doctor diagnosis", collector.contains("val diag = rf8214?.diagnosis"))  // 8214: same diagnosis, gated on current runtime state
        assertFalse("autonomy diagnosis must not self-edit code", dbg.contains("PatchWriterAI") || dbg.contains("deploy") || dbg.contains("git commit"))
        assertFalse("autonomy diagnosis must not weaken live safety", dbg.contains("disableTerminal") || dbg.contains("ignoreFinality") || dbg.contains("forceLive"))
    }


    @Test
    fun event_triggered_sentience_feeds_strategy_authority_without_hot_path_calls() {
        val sentience = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SentienceOrchestrator.kt").readText()
        val doctor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RuntimeDoctor.kt").readText()
        assertTrue(sentience.contains("EVENT_TRIGGERED_SENTIENCE_SAFE"))
        assertTrue(sentience.contains("fun noteRuntimeEvent"))
        assertTrue(sentience.contains("event_to_strategy_authority_6090"))
        assertTrue(sentience.contains("feeding this into autonomous strategy authority"))
        assertTrue(sentience.contains("no Gemini/Groq/LLM call here"))
        assertTrue(doctor.contains("publishSentienceEventReflections"))
        assertTrue(doctor.contains("SentienceOrchestrator.noteRuntimeEvent"))
        assertFalse("safe autonomy event reflection must not reintroduce 3807 scorer telemetry hook", java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/UnifiedScorer.kt").readText().contains("AIStackSnapshot"))
    }


    @Test
    fun losing_pattern_memory_soft_sizes_emerging_bootstrap_bleeders_before_maturity() {
        val losing = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LosingPatternMemory.kt").readText()
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()

        assertTrue("LosingPatternMemory must define emerging danger before mature sample=10", losing.contains("val isEmergingDanger"))
        assertTrue("emerging danger must be sample gated at 4..9 (V5.0.4597 tighter learning)", losing.contains("sample in 4..9"))
        assertTrue("emerging danger must require net-negative mean", losing.contains("meanPnl <= -3.0"))
        assertTrue("recommendedSizeMult must consume emerging danger", losing.contains("!s.isDangerous && !s.isEmergingDanger"))
        assertTrue("emerging danger must soft-size, not veto", losing.contains("s.losses >= 10 -> 0.25") && losing.contains("else           -> 0.45"))
        assertTrue("emerging danger telemetry must be visible", losing.contains("LOSING_PATTERN_EMERGING_DANGER"))
        assertTrue("FDG must already consume LosingPatternMemory recommended sizing", fdg.contains("LosingPatternMemory.recommendedSizeMult"))
        assertFalse("emerging danger must not introduce a hard reject", losing.contains("if (s.isEmergingDanger) return 0.0"))
    }


    @Test
    fun bleed_auto_pivot_cap_overrides_normal_route_floor_without_veto() {
        val lanePolicy = java.io.File("src/main/kotlin/com/lifecyclebot/engine/learning/LanePolicy.kt").readText()
        val fdgRoute = java.io.File("src/main/kotlin/com/lifecyclebot/engine/learning/FdgRouteVerdict.kt").readText()

        assertTrue("LanePolicy must expose bucket WR for source-level bleed detection", lanePolicy.contains("fun rollingWrForBucket("))
        assertTrue("LanePolicy must expose persistent-bleed execution cap", lanePolicy.contains("fun bleedExecutionCap("))
        assertTrue("bleed cap must consider hostile DUMP regime", lanePolicy.contains("RegimeDetector.Regime.DUMP"))
        assertTrue("bleed cap must be report-visible", lanePolicy.contains("LANE_BLEED_EXECUTION_CAP"))

        assertTrue("FDG route sizing must consume LanePolicy bleed cap", fdgRoute.contains("LanePolicy.bleedExecutionCap"))
        assertTrue("NORMAL route must keep throughput floor only when no bleed cap exists", fdgRoute.contains("else base.coerceAtLeast(0.85)"))
        assertTrue("NORMAL route must let learned bleed cap override the 85% floor", fdgRoute.contains("minOf(base, bleedCap).coerceIn(0.05, 0.85)"))
        assertTrue("reduced route must not re-floor capped bleeders to 30%", fdgRoute.contains("minOf(base, bleedCap).coerceIn(0.05, 0.70)"))
        assertFalse("persistent bleed response must not become a hard route veto", fdgRoute.contains("bleedCap != null) return Verdict.ROUTE_SHADOW_TRACK") || fdgRoute.contains("bleedCap != null) return Verdict.ROUTE_TRAIN_ONLY"))
    }


    @Test
    fun downstream_coroutine_split_only_moves_post_proof_reconcile_retry_work() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val queue = java.io.File("src/main/kotlin/com/lifecyclebot/engine/DownstreamWorkQueue.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val planner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ProcessorAmountPlanner.kt").readText()

        assertTrue("downstream queue must exist", queue.contains("object DownstreamWorkQueue"))
        assertTrue("downstream queue must expose verification lane", queue.contains("fun verification("))
        assertTrue("downstream queue must expose reconciliation lane", queue.contains("fun reconciliation("))
        assertTrue("downstream queue must expose retry lane", queue.contains("fun retry("))

        assertTrue("reconciler sell trigger must be downstream async", bot.contains("DownstreamWorkQueue.reconciliation(\"reconciler_sell_trigger\""))
        assertTrue("reconciler zero close finality must be downstream async", bot.contains("DownstreamWorkQueue.reconciliation(\"reconciler_zero_close\""))
        assertTrue("proof-ready retry enqueue must be downstream async", bot.contains("DownstreamWorkQueue.retry(\"balance_proof_ready_enqueue\""))
        assertTrue("zero-confirmed finality must be downstream async", bot.contains("DownstreamWorkQueue.verification(\"balance_proof_zero_confirmed\""))

        assertFalse("live sell amount authority must not be moved into downstream queue", queue.contains("ProcessorAmountPlanner.planSell"))
        assertFalse("live buy amount authority must not be moved into downstream queue", queue.contains("ProcessorAmountPlanner.planBuy"))
        assertTrue("Executor must still invoke processor-bound sell planning synchronously", exec.contains("ProcessorAmountPlanner.planSell("))
        assertTrue("ProcessorAmountPlanner must still read owner-filtered token accounts synchronously", planner.contains("wallet.getTokenAccountsWithDecimalsBounded()"))
    }


    @Test
    fun processor_amount_planner_owns_buy_sell_amount_authority_executor_only_orchestrates() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val planner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ProcessorAmountPlanner.kt").readText()

        assertTrue("planner must expose synchronous buy amount authority", planner.contains("fun planBuy("))
        assertTrue("planner must expose synchronous sell amount authority", planner.contains("fun planSell("))
        assertTrue("sell planner must refresh owner-filtered token accounts", planner.contains("wallet.getTokenAccountsWithDecimalsBounded()"))
        assertTrue("sell planner must keep owner-delta rescue for critical exits", planner.contains("SellAmountAuthority.resolveForExit"))
        // superseded by V5.0.9235 — see the planning-balance note above
        assertTrue("buy planner must refresh wallet SOL before processor quote/build", planner.contains("wallet.planningSolBalance9235()"))

        assertTrue("Executor full-sell route ladder must still call the same wrapper", exec.contains("private fun recalcSellPlanForProcessor"))
        assertTrue("Executor buy route ladder must still call the same wrapper", exec.contains("private fun recalcBuyPlanForProcessor"))
        assertTrue("Executor wrapper must delegate sell authority to ProcessorAmountPlanner", exec.contains("ProcessorAmountPlanner.planSell("))
        assertTrue("Executor wrapper must delegate buy authority to ProcessorAmountPlanner", exec.contains("ProcessorAmountPlanner.planBuy("))
        assertFalse("Executor must not keep duplicate sell-balance authority after extraction", exec.contains("private fun resolveConfirmedSellAmountOrNull"))
        assertFalse("Executor must not keep duplicate ConfirmedSellAmount model after extraction", exec.contains("private data class ConfirmedSellAmount"))

        val partialIdx = exec.indexOf("processor = \"JupiterPartial\"")
        val partialQuoteIdx = exec.indexOf("val manualJupiterPlan = recalcSellPlanForProcessor", partialIdx.coerceAtLeast(0))
        assertTrue("live partial sells must obtain a processor-bound plan before quote/build", partialIdx >= 0 && partialQuoteIdx > partialIdx)
    }


    @Test
    fun paper_simulator_close_authority_size_clamp_and_quarantine_are_source_guarded() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val paperClose = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PaperPositionCloseAuthority.kt").readText()
        val paperSanity = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PaperLearningSanity.kt").readText()
        val tradeStore = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val rowSanity = java.io.File("src/main/kotlin/com/lifecyclebot/engine/learning/TradeRowSanityCheck.kt").readText()
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val closeConvergence6509 = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PaperTerminalProjectionConvergence6509.kt").readText()

        assertTrue("paper close authority must exist", paperClose.contains("object PaperPositionCloseAuthority"))
        assertTrue("paper authority must expose CLOSE_REQUESTED", paperClose.contains("CLOSE_REQUESTED"))
        assertTrue("paper authority must low-rate duplicate close telemetry", paperClose.contains("PAPER_CLOSE_ALREADY_PENDING"))

        val guardIdx = exec.indexOf("PaperPositionCloseAuthority.preSellGuard")
        val traceIdx = exec.indexOf("ExecutionRootCauseTrace.sell(\"DO_SELL_ENTRY\"")
        assertTrue("paper close guard must run before DO_SELL_ENTRY / EXEC_TRACE_SELL", guardIdx >= 0 && traceIdx >= 0 && guardIdx < traceIdx)
        assertTrue("first paper close must mark requested before trace", exec.contains("PaperPositionCloseAuthority.markCloseRequested"))
        assertTrue("paperSell must finalize the paper authority when ledger closes", closeConvergence6509.contains("PaperPositionCloseAuthority.markClosed(\"PAPER\", mint"))

        assertTrue("paper buy must consume the sealed ticket size before position and journal mutation (V5.0.7850)", exec.contains("PAPER_ENTRY_AUTH_CONSUMED_SEALED_7850") && exec.contains("val effectiveBuySol6451 = ticket6513?.resolvedSize"))
        assertTrue("paper buy max must be bankroll-backed live-transfer size, not legacy maxPositionSol micro-cap", exec.contains("ALL PAPER ENTRIES") && exec.contains("paperSimulatedBalance * 0.10") && exec.contains("coerceIn(legacyMax, 2.0)"))
        // V5.0.6511 — executable minimum is independent from requested sizing and wallet percentage.
        assertTrue("paper buy minimum must use the independent bounded runtime floor", exec.contains("PaperPreTicketSizeFloor6511.boundedMinimum(runtimeMinimum6511)") && !exec.substring(exec.indexOf("private fun minConfiguredPaperTradeSol"), exec.indexOf("private fun clampPaperTradeSol")).contains("c.smallBuySol"))
        assertTrue("paper buy sizing helper must delegate to the sole canonical resolver", exec.contains("PAPER_SIZE_CANONICAL_RESOLVER_6510") && exec.contains("OrderSizeResolver6441.resolve("))

        // V5.0.6366 — F4 raised the paper learning-eligibility ceiling from
        // paperSimulatedBalance * 0.10 (clamped to 2.0) to paperSimulatedBalance * 0.25
        // (clamped to [2.0, 20.0]) so paper closes larger than 2.0 SOL stop being
        // silently starved from the learning aggregators. Golden tape now enforces
        // the new bounds instead of the old fixed 2.0 hard cap.
        assertTrue("paper sanity must use proportional live-transfer sizing bounds before quarantining rows",
            paperSanity.contains("paperSimulatedBalance * 0.25") &&
                paperSanity.contains("paperSimulatedBalance * 0.01") &&
                paperSanity.contains("coerceIn(2.0, 20.0)") &&
                paperSanity.contains("PAPER_SOL_ABOVE_CONFIG_MAX"))
        assertTrue("paper sanity must emit required quarantine label", paperSanity.contains("PAPER_LEARNING_ROW_QUARANTINED"))
        assertTrue("TradeHistoryStore must filter corrupted historical rows", tradeStore.contains("PaperLearningSanity.inspect(t)"))
        assertTrue("TradeRowSanityCheck must quarantine paper corrupt rows", rowSanity.contains("PAPER_ROW_CORRUPT"))

        assertTrue("paper telemetry must include partial ok", collector.contains("EXEC_PAPER_PARTIAL_OK"))
        assertTrue("journal split must expose live/paper/partial/quarantine rows", collector.contains("TRADEJRNL_SPLIT liveRows="))
        assertFalse("PAPER_BUY exec attempt labels must not directly increment OK counters", collector.contains("action.startsWith(\"PAPER_BUY\")        -> execPaperBuyOk.incrementAndGet()"))
    }


    @Test
    fun mixed_mode_report_uses_event_mode_and_splits_live_paper_recent_executions() {
        val collector = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val store = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        val models = java.io.File("src/main/kotlin/com/lifecyclebot/data/Models.kt").readText()

        assertTrue("FDG per-mode must parse mode from event payload", collector.contains("val eventMode = extractModeFromText(reason)"))
        assertTrue("report must explain event attribution", collector.contains("event-attributed"))
        assertTrue("live execution section must be separate", collector.contains("LIVE execution telemetry (event-attributed)"))
        assertTrue("paper execution section must be separate", collector.contains("PAPER execution telemetry (event-attributed)"))
        assertTrue("recent live list must be separate", collector.contains("Recent LIVE executions"))
        assertTrue("recent paper list must be separate", collector.contains("Recent PAPER executions"))
        assertTrue("recent execution rows must carry proof state", collector.contains("val proofState: String = \"\"") )
        assertTrue("live lifecycle execution labels must feed live attempt counter", collector.contains("\"MEME_LIVE_EXEC_ENTRY\" -> execLiveAttempt.incrementAndGet()"))
        assertTrue("live sell-ok counter must read canonical terminal positions (V5.0.7863)", collector.contains("fun execLiveSellOkCount(): Long = com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.terminalEnvelopes7863(\"LIVE\""))

        assertTrue("Trade model must include proofState", models.contains("val proofState: String = \"\"") )
        assertTrue("Trade DB must persist proof_state", store.contains("proof_state"))
        assertTrue("TradeHistoryStore must default paper proof", store.contains("PAPER_SIMULATED"))
        assertTrue("TradeHistoryStore must default live sig proof", store.contains("LIVE_SIG_CONFIRMED"))
        assertTrue("TradeHistoryStore must send proof state to report ring", store.contains("proofState = tradeToStore.proofState"))
    }


    @Test
    fun canonical_wr_must_exclude_learning_quarantined_pnl_rows() {
        val store = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        assertTrue("Canonical accounting must use the same poison ceiling as LearningPnlSanitizer", store.contains("LearningPnlSanitizer.inspectAccountingTrade8167(t, \"TradeHistoryStore.isValidAccountingTrade\"") && !store.contains("t.pnlPct > 100_000.0"))
        assertTrue("Threshold version must force lifetime WR/PnL backfill when canonical accounting rules change", store.contains("CURRENT_THRESHOLD_VER = 729"))
        assertTrue("Rolling WR must filter invalid accounting rows", store.contains("filter { isJournalSellLike(it.side) && isValidAccountingTrade(it) }") && store.contains("computeRollingWinRatePct"))
        assertTrue("Lane WR must use canonical scratch-aware win/loss thresholds", store.contains("val losses = modeTrades.count { isLoss(it) }") && store.contains("wins * 100.0 / decisive"))
    }


    @Test
    fun short_fix_block_3837_contracts() {
        val keyValidator = java.io.File("src/main/kotlin/com/lifecyclebot/engine/KeyValidator.kt").readText()
        assertTrue("Helius validator must probe real RPC health", keyValidator.contains("getHealth") && keyValidator.contains("getLatestBlockhash") && keyValidator.contains("getBalance") && keyValidator.contains("getTokenAccountsByOwner"))
        assertTrue("Helius statuses must be exact", listOf("HELIUS_KEY_MISSING", "HELIUS_AUTH_FAILED_401", "HELIUS_FORBIDDEN_403", "HELIUS_RATE_LIMIT_429", "HELIUS_TIMEOUT", "HELIUS_RPC_ERROR", "HELIUS_HEALTHY").all { keyValidator.contains(it) })
        assertTrue("Groq validator must test configured model path and expose rate-limit degradation", keyValidator.contains("https://api.groq.com/openai/v1/models") && keyValidator.contains("GROQ_RATE_LIMIT_429_NARRATIVE_DEGRADED"))

        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue("FDG must cache verdicts by generation/mint/candidate/lane/side", fdg.contains("fdgVerdictCache") && fdg.contains("candidateVersionOf") && fdg.contains("currentGeneration()") && fdg.contains("FDG_VERDICT_CACHE_HIT"))
        assertTrue("Helius unhealthy must be degraded-route softshape, not global live-buy hard block", fdg.contains("""mode == TradeMode.LIVE && !KeyValidator.isLive("helius")""".trimIndent()) && fdg.contains("FDG_LIVE_HELIUS_DEGRADED_SOFTSHAPE") && !fdg.contains("HELIUS_UNHEALTHY_LIVE_SAFE_MODE"))

        val slot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SlotHealthGate.kt").readText()
        assertTrue("Paper slot health must rebuild from canonical paper active positions", slot.contains("canonicalPaperOpenCount") && slot.contains("PAPER_SLOT_HEALTH_REBUILT_FROM_LEDGER") && slot.contains("val effectiveOpen = if (paperRuntime && canonicalPaperOpen >= 0) canonicalPaperOpen else openPositions.coerceAtLeast(0)"))

        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("BUY_NOT_OPENED must be separated from BUY opened", exec.contains("PAPER_BUY_ATTEMPT") && exec.contains("PAPER_BUY_OPENED") && exec.contains("PAPER_BUY_NOT_OPENED"))
        assertTrue("BUY_NOT_OPENED must release execution permit and lane primary", exec.contains("FinalExecutionPermit.releaseExecution(ts.mint)") && exec.contains("LaneExecutionCoordinator.releaseIfPrimary"))

        val learning = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CanonicalLearning.kt").readText()
        assertTrue("Close label/PnL conflicts must not train", learning.contains("LEARNING_LABEL_SIGN_CONFLICT_QUARANTINED") && learning.contains("CloseOutcomeLabelSanitizer.inspect(trade)") && learning.contains("TRAINING_ROW_EXCLUDED_REASON_"))
    }


    @Test
    fun main_ui_money_and_pricing_surfaces_use_display_authority() {
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        val mainLayout = java.io.File("src/main/res/layout/activity_main.xml").readText()
        assertTrue("Paper hero headline must render canonical spendable CASH and show equity in the accessible breakdown (V5.0.6616 §JOURNAL_BALANCE_HERO_SINGLE_AUTHORITY_REPAIR)",
            main.contains("HeroAccountSnapshot7045.read(\"MEME\")") && main.contains("PAPER · CASH") &&
                main.contains("account7045!!.cashSol") && main.contains("tvBalanceLarge.setTextIfChanged(compactHeroBalance(balSol))") &&
                main.contains("ACCOUNTING ERROR") &&
                !main.contains("PaperWalletStore.restore"))
        assertTrue("Paper hero must remain mobile-safe while exposing the canonical five-surface breakdown",
            main.contains("compactHeroBalance") && main.contains("PAPER · CASH") &&
                main.contains("OPEN_MV") && main.contains("UNREALIZED") && main.contains("REALIZED") && main.contains("EQUITY") &&
                !main.contains("📝 PAPER CASH ◎") && !main.contains("equity≈◎") && !main.contains("displayBankrollSol"))
        assertTrue("Paper PnL and win rate must be fail-closed account/portfolio values, never a mixed MEME/global percentage", main.contains("DeskPerformanceAuthority6648.Book.PORTFOLIO") && main.contains("ACCOUNT REALIZED") && main.contains("PORTFOLIO WR") && main.contains("ACCOUNT UNAVAILABLE") && !main.contains("val startCapitalSol = (balSol - pnl)"))
        assertTrue("Paper equity detail must come only from canonical capital authority, not an open-position UI projection", main.contains("CanonicalCapitalAuthority6450.snapshot()") && main.contains("contentDescription") && !main.contains("paperEquityAtCostSol") && !main.contains("paperOpenCostSol"))
        assertTrue("Hero XML must be a premium command card, not a flat debug balance row", mainLayout.contains("commandHeroCard") && mainLayout.contains("@drawable/aate_hero_premium_bg") && mainLayout.contains("AATE COMMAND") && mainLayout.contains("rowSymTelemetry"))
        assertTrue("Hero XML must protect mobile width with auto-size headline and capped mode chip", mainLayout.contains("android:autoSizeTextType=\"uniform\"") && mainLayout.contains("android:maxWidth=\"66dp\"") && mainLayout.contains("android:ellipsize=\"end\"") && mainLayout.contains("android:autoSizeMaxTextSize=\"38sp\""))
        assertTrue("Main UI restyle must use the AATE premium visual system", mainLayout.contains("@drawable/aate_screen_bg") && mainLayout.contains("@drawable/aate_metric_card_bg") && mainLayout.contains("@drawable/aate_signal_card_bg") && mainLayout.contains("@drawable/aate_nav_tile_bg") && mainLayout.contains("@drawable/aate_nav_icon_badge_bg") && mainLayout.contains("MISSION CONTROL · NAVIGATION DECK") && !mainLayout.contains("@drawable/stats_pill_bg"))
        assertTrue("Mission Control must be a consistent 3x5 deck, not uneven rows of debug buttons", mainLayout.contains("missionControlDeck") && mainLayout.contains("Row 1: primary operating surfaces") && mainLayout.contains("Row 2: configuration and strategy tools") && mainLayout.contains("Row 3: operator diagnostics") && mainLayout.split("@drawable/aate_nav_tile_bg").size - 1 == 15 && mainLayout.split("@drawable/aate_nav_icon_badge_bg").size - 1 == 15)
        assertTrue("Mission Control icons must be large semantic vector pictograms, not tiny letter abbreviations", listOf("aate_ic_wallet", "aate_ic_journal", "aate_ic_markets", "aate_ic_lab", "aate_ic_pipeline", "aate_ic_settings", "aate_ic_logs", "aate_ic_persona", "aate_ic_crypto", "aate_ic_behavior", "aate_ic_universe", "aate_ic_phase", "aate_ic_learning", "aate_ic_forensics", "aate_ic_tuning").all { mainLayout.contains("@drawable/$it") } && mainLayout.split("android:minWidth=\"42dp\"").size - 1 == 15 && listOf("WA", "JR", "MK", "LB", "PL", "ST", "LG", "PS", "CR", "BT", "UN", "PH", "FX", "LN").none { mainLayout.contains("android:text=\"$it\"") })
        assertTrue("Seven-wide trader layer chips must use compact non-wrapping labels on mobile", listOf("SNIP", "CASH", "BLUE", "RISK", "FAST", "MANIP", "MOON").all { mainLayout.contains("android:text=\"$it\"") } && listOf("TARGET", "TREASURY", "BLUECHIP", "HIGH-RISK", "SIGNAL", "LAUNCH").none { mainLayout.contains("android:text=\"$it\" android:textSize=\"18sp\"") } && mainLayout.split("android:singleLine=\"true\"").size - 1 >= 7)
        assertTrue("Mission Control must preserve hidden Alerts wiring without adding a visible extra tile", mainLayout.contains("btnQuickAlerts") && mainLayout.contains("android:visibility=\"gone\"") && mainLayout.split("@drawable/aate_nav_tile_bg").size - 1 == 15)
        assertTrue("Live Readiness and bottom runtime controls must use the premium redesigned surfaces", mainLayout.contains("@drawable/aate_readiness_card_bg") && mainLayout.contains("@drawable/aate_readiness_metric_bg") && mainLayout.contains("@drawable/aate_runtime_bar_bg") && mainLayout.contains("LIVE READINESS · MEME") && mainLayout.contains("Readiness progress"))
        assertTrue("Top chrome, trader tabs, and command button must use premium drawable surfaces", mainLayout.contains("@drawable/aate_top_bar_bg") && mainLayout.contains("@drawable/aate_tab_rail_bg") && mainLayout.contains("@drawable/aate_tab_active_bg") && mainLayout.contains("@drawable/aate_tab_inactive_bg") && mainLayout.contains("@drawable/aate_command_button_start") && main.contains("aate_command_button_stop") && main.contains("aate_command_button_halt"))
        assertTrue("Runtime readiness and tabs must not flatten premium surfaces into raw color blocks", main.contains("aate_status_strip_green") && main.contains("aate_status_strip_yellow") && main.contains("aate_status_strip_red") && main.contains("aate_status_strip_unknown") && main.contains("readinessBanner.setBackgroundDrawableIfChanged") && !main.contains("readinessBanner.setBackgroundColorIfChanged(bg)") && main.contains("R.drawable.aate_tab_active_bg") && main.contains("R.drawable.aate_tab_inactive_bg"))
        assertTrue("Floating diagnostic controls must be collapsed into styled Mission Control tiles", listOf("btnQuickUniverse", "btnQuickPhase", "btnQuickLearning", "btnQuickForensics", "tvUniverseTileStats", "tvLearningTileStats", "tvForensicsTileStats").all { mainLayout.contains(it) } && mainLayout.contains("@drawable/aate_nav_tile_bg") && main.contains("setupOperatorDiagnosticTiles") && main.contains("showTokenUniverseDialog"))
        assertTrue("MainActivity must not inject floating debug overlays over readiness cards", !main.contains("rootDecor?.addView") && !main.contains("Live Forensics FAB") && !main.contains("floating \"Live Trade Forensics\" tile") && !main.contains("setBackgroundColor(android.graphics.Color.parseColor(\"#A78BFA\")"))
        val activityLayouts = java.io.File("src/main/res/layout").listFiles()
            ?.filter { it.name.startsWith("activity_") && it.name.endsWith(".xml") && it.name != "activity_splash.xml" }
            ?: emptyList()
        // V5.0.7014/7028/7031 rebuilt screens (Security, Alerts, Forensics, Collective Brain, Insider Wallets) against
        // per-screen design renders, superseding the single shared premium-shell drawable contract for all layouts.
        val consumerEmojiChrome = listOf("🧠", "💎", "🪙", "📈", "📊", "👛", "🐛", "🎚", "🎭", "🧪", "🔥", "🛡", "⚡", "📥", "📦", "💾", "🗑", "🔔", "🔒", "🚀", "🏆", "🌡")
        assertTrue("AATE XML chrome must read like an institutional product, not emoji-labeled consumer crypto UI", activityLayouts.all { layout -> val xml = layout.readText(); consumerEmojiChrome.none { token -> xml.contains("android:text=\"$token") || xml.contains("$token ") } })
        assertTrue("Main runtime chrome must render institutional readiness/trader copy", !main.contains("🚀 Live Readiness") && !main.contains("🧠 All Traders") && !main.contains("📊 ${'$'}perAssetLine") && !main.contains("🛡 Guards") && !main.contains("🏆 Top-3") && main.contains("LIVE READINESS · MEME") && main.contains("PORTFOLIO · ${'$'}totalTrades trades"))
        assertTrue("Paper hero must not sanitize/delete the headline balance", !main.contains("PAPER_HERO_BANKROLL_DISPLAY_SANITIZED") && !main.contains("rawBankrollSol > sanePaperCeiling"))
        assertTrue("Open-position UI must wait on executor-stamped mint market snapshots, not repair basis itself", main.contains("recoverRenderablePricing") && main.contains("UI is not a price-basis authority") && main.contains("OPEN_POSITION_UI_BASIS_WAIT") && !main.contains("OPEN_POSITION_PRICE_RECOVERED_FOR_UI"))
        assertTrue("Open-position UI must not invent entry basis from current price/ref/lastPrice", !main.contains("journalEntryPrice(buy), ts.lastPrice, ts.ref") && !main.contains("journalEntryPrice(buy), currentPrice, existing?.lastPrice") && main.contains("OPEN_POSITION_UI_BASIS_WAIT"))
        assertTrue("Main UI panels must use shared current-price authority", main.contains("mainUiCurrentPrice") && main.contains("shared Main UI current-price authority"))
        assertTrue("Main UI must show pricing wait instead of fake zero entry", main.contains("pricing wait") && main.contains("basis wait") && !main.contains("if (ref > 0.0) ref else pos.entryPrice") && !main.contains("ts.lastPrice - pos.entryPrice"))
        val styleRouter = java.io.File("src/main/kotlin/com/lifecyclebot/engine/AgenticStyleRouter.kt").readText()
        val toolkitSheet = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ToolkitSignalSheet.kt").readText()
        val cyclicEngine = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CyclicTradeEngine.kt").readText()
        assertTrue("Internet risk_off must source-pivot degen/fresh-launch exposure before it reaches executor", styleRouter.contains("isRiskOffSheet") && styleRouter.contains("NARRATIVE_SOCIAL_IGNITION") && styleRouter.contains("FRESH_LAUNCH, ModeRouter.TradeType.SENTIMENT_IGNITION, ModeRouter.TradeType.GRADUATION") && toolkitSheet.contains("riskOffSetupBias") && toolkitSheet.contains("riskOffBias"))
        assertTrue("Bleeding CYCLIC must micro-probe while learning instead of continuing 5% ring bleed", cyclicEngine.contains("MELTDOWN_PROBE_FRACTION") && cyclicEngine.contains("CYCLIC_MELTDOWN_MICRO_PROBE") && cyclicEngine.contains("wrPctNow < 20.0"))
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("Paper top-up BUY legs must debit available paper cash like fresh buys/graduated adds", exec.contains("paper top-ups are BUY legs") && exec.contains("onPaperBalanceChange?.invoke(-sol)"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue("Impossible paper wallet balances must repair from journal-derived cash authority", bot.contains("PAPER_WALLET_IMPOSSIBLE_REPAIRED") && bot.contains("PAPER_WALLET_IMPOSSIBLE_DIAGNOSTIC_ONLY_6475") && bot.contains("expectedCash") && bot.contains("action=no_wallet_heal_from_journal"))
        val cyclic = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CyclicTradeEngine.kt").readText()
        assertTrue("CYCLIC paper must use a virtual ring book and not mutate shared paper cash", cyclic.contains("paperLayerTag = \"CYCLIC\"") && cyclic.contains("debitPaperWallet = isLiveMode") && exec.contains("PAPER_BUY_SHARED_WALLET_DEBIT_SKIPPED") && exec.contains("PAPER_SELL_SHARED_WALLET_CREDIT_SKIPPED"))
        assertTrue("CYCLIC virtual sizing must bypass the normal tiny paper trade cap while preserving live cap", cyclic.contains("maxPaperTradeSolOverride = if (isLiveMode) null else cyclicAuthorizedSize7835") && exec.contains("maxPaperTradeSolOverride"))
        assertTrue("CYCLIC invalid state must await reconciliation without fabricating capital", cyclic.contains("sanitizeRingState") && cyclic.contains("CYCLIC_RING_RECONCILIATION_REQUIRED_9061"))
        assertTrue("CYCLIC panel must display engine-published price/PnL authority, not raw token fallback", main.contains("cyclicStatusDisplay") && main.contains("engine.entryPriceSol") && main.contains("engine.currentPriceSol") && main.contains("engine.priceState") && main.contains("px=") && main.contains("priceTxt") && !main.contains("cyclicToken?.history?.lastOrNull()?.priceUsd"))
    }


    @Test
    fun report_and_stale_feed_authority_use_canonical_bounded_sources() {
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val persistence = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PositionPersistence.kt").readText()
        val cyclic = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CyclicTradeEngine.kt").readText()
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()

        assertTrue("Executor stale-feed eviction must never use Long.MAX_VALUE as real feed age", executor.contains("val feedAnchorMs = ts.lastPriceUpdate.takeIf") && executor.contains("feedAgeMs != null && feedAgeMs >=") && !executor.contains("feedAgeMs = if (ts.lastPriceUpdate > 0L)"))
        assertTrue("Restored persisted prices must restore a bounded price timestamp", persistence.contains("restoredPriceUpdateMs") && persistence.contains("TokenFacts.Rank.AGGREGATE, restoredPriceUpdateMs)") && /* superseded: existing.lastPriceUpdate = restoredPriceUpdateMs — V5.0.8552 the store write at the saved source time */ persistence.contains("lastPriceUpdate = restoredPriceUpdateMs"))
        assertTrue("CYCLIC must wait on unknown timestamp instead of force-closing Long.MAX stale", cyclic.contains("CYCLIC_PRICE_TS_UNKNOWN_WAIT") && cyclic.contains("ageText") && !cyclic.contains("priceAgeMs = if (ts.lastPriceUpdate > 0L)"))
        assertTrue("Pipeline PerformanceAnalytics must read bounded canonical TradeHistoryStore rows, not legacy TradeDatabase or full journal copies", phc.contains("canonicalPerformanceTrades") && (phc.contains("TradeHistoryStore.getRecentValidClosedTrades") || phc.contains("TradeHistoryStore.getRecentCleanStrategyTerminalTrades")) && !phc.contains("BotService.instance?.tradeDb"))
    }


    @Test
    fun live_buy_gate_common_sense_hard_blocks_only() {
        val tokenBlacklist = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenBlacklist.kt").readText()
        val bannedTokens = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BannedTokens.kt").readText()
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val safety = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenSafetyChecker.kt").readText()
        val liveGate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/LiveBuyAdmissionGate.kt").readText()
        val preTrade = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()

        TokenBlacklist.block(softMint + "loss", "2+ losses on SAME")
        assertFalse("2+ historical losses must be PENALTY_ONLY, never hard blacklist", TokenBlacklist.isBlocked(softMint + "loss"))
        TokenBlacklist.block(trueMint + "lp0", "LP 0% locked / unlocked liquidity")
        assertTrue("LP 0% locked remains true hard blacklist", TokenBlacklist.isBlocked(trueMint + "lp0"))

        assertTrue("Blacklist taxonomy must expose true vs penalty-only reasons", tokenBlacklist.contains("isTrueBlacklistReason") && tokenBlacklist.contains("isSoftPenaltyOnlyReason"))
        assertTrue("BannedTokens must refuse to persist repeated-loss bans", bannedTokens.contains("PENALTY_ONLY: not banning") && bannedTokens.contains("isTrueBlacklistReason"))
        assertFalse("Executor must not write repeated-losses into TokenBlacklist", executor.contains("TokenBlacklist.block(ts.mint, \"2+ losses"))
        assertFalse("Executor must not write repeated-losses into BannedTokens", executor.contains("BannedTokens.ban(ts.mint, \"2+ losses"))
        assertTrue("Repeated-loss learning must emit penalty-only proof", executor.contains("decision=PENALTY_ONLY reason=2+_losses"))

        assertTrue("Raw zero liquidity is TokenMap-pending; only TRUE_ZERO_LIQUIDITY hard-blocks after provider quorum", safety.contains("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP") && preTrade.contains("TRUE_ZERO_LIQUIDITY") && !safety.contains("ZERO LIQUIDITY — no executable route"))
        assertTrue("Low but nonzero liquidity must be quote/size penalty, not static hard block", safety.contains("LOW_LIQUIDITY_SIZE_REDUCED") && preTrade.contains("LOW_LIQUIDITY_SIZE_REDUCED"))
        assertFalse("Static liquidity min must not hard-block live buys", preTrade.contains("return block(ts, \"LIQUIDITY_BELOW_LIVE_MIN"))
        assertFalse("Missing/stale safety must not hard-block by itself", preTrade.contains("return block(ts, \"SAFETY_PROOF_STALE_OR_MISSING"))
        assertTrue("Unknown mint/holder/rug evidence is a retryable safety defer, while nonessential penalties remain tunable", preTrade.contains("LIVE_CRITICAL_PROOF_PENDING_8373") && preTrade.contains("DEFER_SAFETY_PROOF") && preTrade.contains("PRETRADE_PENDING_PROOF_PENALTY_ALLOW"))
        assertTrue("LiveBuyAdmissionGate must convert safety shadow to penalty-only unless true hard", liveGate.contains("SAFETY_SHADOW_PENALTY_ONLY") && liveGate.contains("BUY_GATE_PENALTY_ONLY_SAFETY_SHADOW"))
        assertTrue("BotService SAFETY_SHADOW must continue only for true hard reasons", bot.contains("!TokenBlacklist.isSoftPenaltyOnlyReason(reason)") && bot.contains("source=BotService.SAFETY_SHADOW"))
        assertTrue("Price-only collapse must not become a true hard blacklist", tokenBlacklist.contains("RUG DETECTED") && tokenBlacklist.contains("!r.contains(\"CONFIRMED_RUG_COLLAPSE\")") && bot.contains("RUG_PRICE_COLLAPSE_UNCONFIRMED") && bot.contains("SafetyRefreshQueue.request(mint)"))
        assertTrue("Confirmed rug blacklist requires real liquidity conflict proof", bot.contains("checkLiquidityConflict(mint, recentLiq)") && bot.contains("CONFIRMED_RUG_COLLAPSE") && !bot.contains("TokenBlacklist.block(mint, \"Rug detected: price"))
        assertTrue("Every taxonomy decision should surface forensic proof", listOf(tokenBlacklist, executor, safety, liveGate, preTrade, bot).all { it.contains("BUY_GATE_DECISION") })
    }


    @Test
    fun live_micro_probe_entry_applies_expectancy_but_bypasses_break_even_sizing() {
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val scoreExpectancy = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ScoreExpectancyTracker.kt").readText()
        val liveRestore = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveRestoreExecutionPolicy.kt").readText()

        assertFalse("Live entry must not bypass LaneExpectancyDamper sizing anymore", executor.contains("LIVE_EXPECTANCY_SIZE_BYPASSED"))
        // V5.0.7835 — learned/expectancy sizing is resolved by FDG before the ticket is sealed; the executor honours the sealed size.
        assertTrue("Live entry size must come from the sealed FDG intent", executor.contains("Learned sizing is resolved by FDG before this ticket exists.") && executor.contains("sizeAuthority=SEALED_INTENT_7835"))
        // V5.0.4118 — all lanes must have pivot paths in LiveStylePivotRouter
        val pivotRouter = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveStylePivotRouter.kt").readText()
        assertTrue("Pivot router must handle STANDARD lane (was missing, starving volume)", pivotRouter.contains(""""STANDARD" ->"""))
        assertTrue("Pivot router must handle MANIPULATED lane (was missing, starving volume)", pivotRouter.contains(""""MANIPULATED" ->"""))
        assertTrue("Pivot router must handle DIP_HUNTER lane (was missing, starving volume)", pivotRouter.contains(""""DIP_HUNTER" ->"""))
        assertTrue("STANDARD must have bleeder inner-lane pivot path", pivotRouter.contains("STANDARD_BLEEDER_INNER_LANE_PIVOT"))
        assertTrue("MANIPULATED must have volume ignition confirmation path", pivotRouter.contains("MANIPULATED_CAUSAL_IGNITION_CONFIRMED_7403"))
        assertTrue("DIP_HUNTER must have pullback reclaim promotion path", pivotRouter.contains("DIP_HUNTER_ACTUAL_RECLAIM_CONFIRMED_7403"))
        // V5.0.4119 — break-even guard buffers reduced to open mid-score volume
        val breakEven = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveBreakEvenGuard.kt").readText()
        assertTrue("Break-even giveback buffer for default lanes must be 1.5 (was 2.5)", breakEven.contains("else -> 1.5"))
        assertTrue("Break-even minProfit buffer for default lanes must be 2.0 (was 5.0)", breakEven.contains("else -> 2.0"))
        val toxicMoonNative = "MOONSHOT_" + "S55_60_" + "NATIVE_SIZE_SHAPED"
        assertTrue("MOONSHOT S41-60 live-toxic bucket must not have a native size-shaped path", !pivotRouter.contains(toxicMoonNative) && pivotRouter.contains("MOONSHOT_S41_60_LIVE_TOXIC_DEFER_V4153"))
        assertTrue("MOONSHOT S41-60 may only rescue through independent LDQ quality proof", pivotRouter.contains("MOONSHOT_S41_60_INNER_LANE_SMART_CONFIRMATION_V4545"))
        // V5.0.4121 — LayerBrain integration for SmartMoneyDivergenceAI + HoldTimeOptimizerAI
        val smartMoney = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/SmartMoneyDivergenceAI.kt").readText()
        val holdTime = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/HoldTimeOptimizerAI.kt").readText()
        assertTrue("SmartMoneyDivergenceAI must have LayerBrain registered", smartMoney.contains("""LayerBrain.register("SmartMoneyDivergenceAI""""))
        assertTrue("SmartMoneyDivergenceAI must apply learned bias", smartMoney.contains("brain.applyBias"))
        assertTrue("SmartMoneyDivergenceAI must stamp for outcome training", smartMoney.contains("brain.stamp"))
        assertTrue("HoldTimeOptimizerAI must have LayerBrain registered", holdTime.contains("""LayerBrain.register("HoldTimeOptimizerAI""""))
        assertTrue("HoldTimeOptimizerAI must apply learned bias", holdTime.contains("brain.applyBias"))
        assertTrue("HoldTimeOptimizerAI must stamp for outcome training", holdTime.contains("brain.stamp"))
        assertTrue("Live entry must bypass break-even economics and defer them to sell side", executor.contains("LIVE_ENTRY_BREAK_EVEN_BYPASSED_TO_SELL") && executor.contains("sellSideBreakEvenOk"))
        assertFalse("liveBuy entry must not call breakEvenCheck before route quote", executor.contains("val breakEven = LiveRestoreExecutionPolicy.breakEvenCheck(ts, sol, restorePenalty"))
        assertTrue("Score expectancy reject must be neutral in live", scoreExpectancy.contains("LIVE_EXPECTANCY_REJECT_BYPASSED") && scoreExpectancy.contains("RuntimeModeAuthority.isLive()") && scoreExpectancy.contains("return false"))
        assertTrue("Score expectancy reject remains neutral in live; lane allocator owns live sizing", scoreExpectancy.contains("do not dust-size live probes") && scoreExpectancy.contains("return 1.0"))
        assertTrue("Break-even logic remains available for sell-side profit discipline", liveRestore.contains("sellSideBreakEvenOk") && liveRestore.contains("breakEvenCheck(ts, ts.position.costSol"))
    }


    @Test
    fun live_realistic_sizing_and_bot_bought_wallet_liability_are_authoritative() {
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val host = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()

        assertTrue("Live sizing must be centralized after lane math", executor.contains("realisticEntrySize6867") && executor.contains("LIVE_REALISTIC_SIZE_AUTHORITY"))
        assertTrue("Realistic sizing must use wallet, liquidity, score, and lane", listOf("walletTarget", "liquidityCapSol", "laneMult", "walletPct").all { executor.contains(it) })

        assertTrue("Host tracker must keep bot-bought positive raw rows visible through RPC indeterminate windows", host.contains("hasBotBoughtPositiveLiability") && host.contains("bot-bought positive liability"))
        assertTrue("Bot-bought positive liability must count in open/cap accounting", host.contains("hasBotBoughtPositiveLiability(p, now) ||") && host.contains("capCountable=\${freshBotBuy || botPositiveLiability}"))
        assertTrue("Actually-held UI set must include bot-bought positive liabilities", host.contains("getActuallyHeldMints") && host.contains("hasCurrentWalletPositiveProof(it) || hasBotBoughtPositiveLiability(it)"))
        assertTrue("Main UI must still intersect visible positions with HostWallet held set", main.contains("getActuallyHeldMints()") && main.contains("buildUnifiedOpenPositions(state)"))
    }


    @Test
    fun live_sell_accounting_uses_proceeds_not_cost_plus_proceeds_and_repairs_sign_conflicts() {
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("Live sell accounting authority must exist", exec.contains("LIVE SELL ACCOUNTING AUTHORITY") && exec.contains("val pnlSol = safeProceeds - safeCost"))
        assertFalse("Verified sell proceeds must not add cost basis into solBack", exec.contains("pos.costSol + verifiedSol"))
        assertFalse("Wallet SOL delta must not be treated as cost+delta proceeds", exec.contains("pos.costSol + delta  // costSol + delta"))
        assertTrue("Terminal live sell must use accounting authority", exec.contains("liveSellAccountingAuthority(ts, pos.costSol, solBack, reason, \"liveSell.terminal\")"))
        assertTrue("Profit-lock/partial live sells must use accounting authority", exec.contains("liveSellAccountingAuthority(ts, pos.costSol * sellFraction, solBack, reason, \"profitLock\")"))
        assertTrue("Confirmed wallet receipts are the PnL authority; exit labels must not rewrite them", exec.contains("An exit label or an estimated slippage charge cannot rewrite the receipt."))
    }


    @Test
    fun cyclic_uses_price_authority_not_raw_last_price_or_entry_fallback() {
        val cyclic = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CyclicTradeEngine.kt").readText()
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        assertTrue("CYCLIC must have a dedicated price authority", cyclic.contains("CYCLIC PRICING AUTHORITY") && cyclic.contains("resolveCyclicPrice"))
        assertTrue("CYCLIC held PnL must be guarded by OpenPnlSanity", cyclic.contains("OpenPnlSanity.inspect") && cyclic.contains("CYCLIC_PRICE_AUTHORITY_WAIT"))
        assertFalse("CYCLIC held path must not calculate pnl from raw lastPrice", cyclic.contains("val currentPrice = rawPrice"))
        assertTrue("CYCLIC entry stamp must use authority price", cyclic.contains("entryPriceSol = entryPriceVerdict.price") && cyclic.contains("entryPrice = entryPriceVerdict.price"))
        assertFalse("CYCLIC UI must not read raw token price sources", main.contains("cyclicToken?.lastPrice") || main.contains("cyclicToken?.ref") || main.contains("cyclicToken?.history?.lastOrNull()?.priceUsd"))
        assertTrue("CYCLIC UI must read engine-published price state", main.contains("engine.currentPriceSol") && main.contains("engine.priceState"))
    }


    @Test
    fun live_execution_has_per_mint_buy_lease_and_helius_noncritical_capability_report() {
        val lease = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutionAttemptLease.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val pipe = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()

        assertTrue("ExecutionAttemptLease must enforce active lease + backoff", lease.contains("EXEC_LEASE_SET") && lease.contains("EXEC_DUPLICATE_SUPPRESSED") && lease.contains("EXEC_RETRY_BACKOFF_SET") && lease.contains("terminalOk") && lease.contains("terminalFail") && lease.contains("releaseNonTerminal"))
        assertTrue("liveBuy must acquire lease before route/build/submit", exec.contains("ExecutionAttemptLease.acquire") && exec.indexOf("ExecutionAttemptLease.acquire") < exec.indexOf("MEME_LIVE_BUY_MUTEX.tryAcquire"))
        assertTrue("liveBuy wallet mutex must be after finality/admission/keypair, not around cheap rejects", exec.indexOf("canOpenExecutablePosition") < exec.indexOf("MEME_LIVE_BUY_MUTEX.tryAcquire") && exec.indexOf("LiveBuyAdmissionGate.requireApprovedLiveBuy") < exec.indexOf("MEME_LIVE_BUY_MUTEX.tryAcquire") && exec.indexOf("security.verifyKeypairIntegrity") < exec.indexOf("MEME_LIVE_BUY_MUTEX.tryAcquire"))
        assertTrue("liveBuy must emit plan/route/tx/terminal stages", listOf("BUY_PLAN_OK", "BUY_ROUTE_REQUESTED", "BUY_TX_SUBMITTED", "buyTerminalOk", "buyTerminalFail").all { exec.contains(it) })
        assertTrue("Provider capability report must expose Helius Sender hot-path and fallback truth", pipe.contains("Provider capability (execution truth)") && pipe.contains("Helius role:") && pipe.contains("HOT_PATH=true(sender_for_proven_envelopes)") && pipe.contains("Helius Sender:") && pipe.contains("Jupiter quote/build/confirm") && pipe.contains("Execution leases:"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue("Cyclic scheduling respects enablement and retains held exits without a 5000 USD prerequisite", bot.contains("isPaperRuntime || cyclicEnabled || CyclicTradeEngine.isInPosition") && !bot.contains("val liveThreshold = 5000.0"))
        assertTrue("DUMP live policy must soft-size risky lanes, not paper-only veto them", !exec.contains("DUMP_LIVE_LANE_PAPER_ONLY") && exec.contains("REGIME_INNER_LANE_PIVOT_4568") && exec.contains("DUMP_INNER_LANE_DEFENSIVE_PIVOT"))
        assertFalse("FDG must not hard-block live solely because Helius is down", fdg.contains("HELIUS_UNHEALTHY_LIVE_SAFE_MODE") || fdg.contains("blockReason = \"HELIUS"))
    }


    @Test
    fun ws_tick_filter_rejected_live_crash_forces_emergency_sell_proof_not_safe_hold() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val models = java.io.File("src/main/kotlin/com/lifecyclebot/data/Models.kt").readText()
        assertTrue("Rejected live crash ticks must be emergency-proof routed, not normal safe holds", bot.contains("WS_TICK_FILTER_CRASH_PROOF") && bot.contains("liveOpenCrashTick") && bot.contains("jumpMult < 0.01") && bot.contains("request_sell_no_ui_settlement"))
        assertTrue("Crash-proof route must trigger executor sell and urgent reconciler without UI settlement", bot.contains("executor.requestSell") && bot.contains("SellReconciler.requestUrgentTick(\"WS_TICK_FILTER_CRASH_PROOF_ROUTE\")") && bot.contains("WS_TICK_FILTER_CRASH_PROOF_ROUTE_SUBMIT_FAILED"))
        assertFalse("Crash-proof route must not pre-stamp retry before requestSell lease acquisition", bot.contains("CloseLease.recordRetry(ts.mint, \"WS_TICK_FILTER_CRASH_PROOF_ROUTE\")"))
        assertTrue("TokenState documentation must preserve no UI-price settlement doctrine", models.contains("emergency sell") && models.contains("refusing to settle from UI price alone"))
    }

    @Test
    fun live_holder_risk_requires_distribution_proof_and_ultra_runner_banks_immediately() {
        val pre = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PreTradeHardGate.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()

        assertTrue("Live holder distribution uncertainty must hydrate-defer real SOL, without a terminal blacklist", pre.contains("HOLDER_DISTRIBUTION_PENDING") && pre.contains("LIVE_CRITICAL_PROOF_PENDING_8373") && pre.contains("SafetyRefreshQueue.request(ts.mint)"))
        assertTrue("Wallet/Phantom holder warning text must be fatal pre-submit", pre.contains("FATAL_WALLET_RISK_TEXT") && listOf("SINGLE HOLDER", "UNVERIFIED TOKEN", "TOP 10").all { pre.contains(it) })
        assertTrue("Ultra live runners must bank before normal partial cadence", exec.contains("ULTRA-RUNNER PANIC BANK") && exec.contains("ULTRA_RUNNER_BANK_TRIGGERED") && exec.contains("gainMultiple >= 50.0") && exec.contains("peakGainPct >= 5_000.0") && exec.contains("executeProfitLockSell(ts, wallet, sellFraction, \"ultra_runner_bank_"))
        assertTrue("Catastrophic stop overruns must not be hidden as normal STRICT_SL in alerts/reports", exec.contains("STOP_LOSS_OVERRUN_CATASTROPHIC") && exec.contains("CATASTROPHIC_STOP_LOSS_OVERRUN_") && exec.contains("TradeAlerts.onSell(cfg(), ts.symbol, pnl, pnlP, finalSellReason") && exec.contains("${'$'}finalSellReason  PnL"))
    }

    @Test
    fun anr_storm_sheds_heavy_dashboard_render_and_ui_pollers_stay_off_main() {
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val collective = java.io.File("src/main/kotlin/com/lifecyclebot/ui/CollectiveBrainActivity.kt").readText()

        assertTrue("PipelineHealthCollector must expose lightweight atomic ANR getters", phc.contains("fun anrHintCountNow(): Int = anrHintCount.get()") && phc.contains("fun maxFrameGapMsNow(): Long = maxFrameGapMs.get()"))
        assertTrue("MainActivity must shed row-heavy rendering during catastrophic ANR storms", main.contains("MAIN_HEAVY_RENDER_ANR_SHED") && main.contains("anrHintCountNow()") && main.contains("anrHintsForRenderShed >= 100") && (main.contains("skip=heavy_dashboard_rows") || main.contains("skip=non_open_heavy_dashboard_rows")))
        assertFalse("Dashboard render path must not create unmanaged MainScope jobs", main.contains("MainScope().launch"))
        assertFalse("ANR shed must not call PipelineHealthCollector.snapshot() from updateUi", main.contains("PipelineHealthCollector.snapshot().anrHints"))
        assertTrue("CollectiveBrain polling must start on IO and use cached trade stats", collective.contains("lifecycleScope.launch(Dispatchers.IO)") && collective.contains("TradeHistoryStore.getStatsCached()"))
        assertFalse("CollectiveBrain UI polling must not call uncached TradeHistoryStore.getStats", collective.contains("TradeHistoryStore.getStats()"))
    }

    @Test
    fun runtime_doctor_uses_recent_worker_timeout_pressure_not_cumulative_debt() {
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        val guardian = java.io.File("src/main/kotlin/com/lifecyclebot/engine/InvariantGuardian.kt").readText()

        assertTrue("PipelineHealthCollector must expose bounded recent event counts", phc.contains("fun recentEventCount(tag: String") && phc.contains("ring.count { it.tsMs >= cutoff && it.tag == tag }"))
        assertTrue("Runtime fault must key supervisor worker disease off recent pressure", guardian.contains("workerTimeoutRecent2m") && guardian.contains("recentEventCount(\"LIFECYCLE/SUPERVISOR_WORKER_TIMEOUT\", 120_000L)") && guardian.contains("workerTimeoutRecent2m > 15L"))
        assertTrue("Report must show cumulative and recent supervisor timeouts separately", phc.contains("WORKER_TIMEOUT_RECENT") && phc.contains("recent2m=${'$'}supTimeoutRecent2m") && phc.contains("cumulative=${'$'}supTimeout"))
        assertFalse("Cumulative workerTimeout >100 must not directly trigger EXIT_SWEEP_UNSTABLE", guardian.contains("workerTimeout > 100L"))
    }

    @Test
    fun live_buy_admission_does_not_global_safe_mode_on_jupiter_fallback_backoff() {
        val safe = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellOnlySafeMode.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()

        // V5.0.3919 — extract ONLY the executionProviderLabels array literal so
        // documentation/comments above the field can't fool the assertion (the
        // pre-3919b version did `safe.contains(\"jupiter\")` and tripped on the
        // doc comment that explains why scanner-only labels are excluded).
        val arrayBlock = Regex(
            "executionProviderLabels\\s*=\\s*arrayOf\\s*\\(([^)]*)\\)",
            RegexOption.DOT_MATCHES_ALL,
        ).find(safe)?.groupValues?.get(1).orEmpty()
        assertTrue("execution�my��$z{-���jםcleDegenerateExc7380 &&"))
        // V5.0.7743 — live probe tags are refused outright; V5.0.7403 replaced the
        // proven-winner RSI leniency with the current-structure exception.
        assertTrue(fdg.contains("val dustTuitionTag4526 = tags.any { t -> isLiveProbeTag7743(t) }"))
        val st = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ScoreExpectancyTracker.kt").readText()
        assertTrue(st.contains("fun laneStats7380(layer: String): Triple<Int, Double, Double>?"))
        val o = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/PredictiveEntryOracle6915.kt").readText()
        assertTrue(o.contains("ScoreExpectancyTracker.laneStats7380(laneKey.uppercase())"))
        val lt = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneTimeoutGate.kt").readText()
        assertTrue(lt.contains("wr < TIMEOUT_FLOOR_PCT && mean7380 <= 0.0 -> Status.TIMEOUT"))
        val lp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LivePauseButton.kt").readText()
        assertTrue(lp.contains("wr < PAUSE_FLOOR_PCT && mean7380 <= 0.0 -> Mode.DEFENSIVE"))
        // V5.0.7846 — mode-pure entry history: paper-seeded streak cooldowns no longer reach live.
    }


    @Test
    fun V5_0_7381_rpc_ladder_drops_retired_endpoints_and_dex_feeds_share_one_read() {
        val rpcs = com.lifecyclebot.engine.RuntimeProviderAuthority6685.PUBLIC_SOLANA_RPCS
        assertEquals(2, rpcs.size)
        assertFalse(rpcs.any { it.contains("ankr") || it.contains("rpcpool") || it.contains("extrnode") || it.contains("jito") })
        assertEquals("", com.lifecyclebot.engine.RuntimeProviderAuthority6685.sanitizeRpc("https://rpc.ankr.com/solana"))
        assertEquals("https://rpc.ankr.com/solana/abc", com.lifecyclebot.engine.RuntimeProviderAuthority6685.sanitizeRpc("https://rpc.ankr.com/solana/abc"))
        val sc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SolanaMarketScanner.kt").readText()
        assertTrue(sc.contains("isDexFeed7381(url)                 -> \"dexscreener_feeds\""))
        assertTrue(sc.contains("DEX_FEED_CACHE_HIT_7381"))
        val ws = java.io.File("src/main/kotlin/com/lifecyclebot/network/DexScreenerWebSocket.kt").readText()
        assertTrue(ws.contains("private val DISABLED_7381 = true"))
    }


    @Test
    fun V5_0_7382_entry_snapshot_uses_observed_token_map_liquidity_and_drpc_is_retired() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("private fun observedLiquidityUsd7382(ts: TokenState): Double"))
        assertTrue(java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenMapAuthority.kt").readText().contains("tm.liquidityUsd?.takeIf { it.isFinite() && it > 0.0 }?.let { return it }"))
        assertTrue(ex.contains("observedLiquidityUsd7321 = observedLiq7382,"))
        assertTrue(ex.contains("if (!RuntimeModeAuthority.isPaper() && observedLiquidityUsd7382(ts) > 0.0) {"))
        val rpcs = com.lifecyclebot.engine.RuntimeProviderAuthority6685.PUBLIC_SOLANA_RPCS
        assertFalse(rpcs.any { it.contains("drpc") })
        assertEquals("", com.lifecyclebot.engine.RuntimeProviderAuthority6685.sanitizeRpc("https://solana.drpc.org"))
    }


    @Test
    fun V5_0_7383_superseded_and_sealing_race_allows_regate_in_live_too() {
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertFalse(g.contains("if (paperMode && state != null && stateVersion7220 > 0L &&"))
        assertFalse(g.contains("if (paperMode && sameCandidateState7219 &&"))
        assertTrue(g.contains("if (state != null && stateVersion7220 > 0L &&"))
        assertTrue(g.contains("if (sameCandidateState7219 &&"))
    }


    @Test
    fun V5_0_7384_live_launch_intake_observed_liquidity_and_oracle_probe() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("volumeH1 <= 0.0 && liquidityUsd < 1_500.0"))
        assertTrue(bot.contains("!pumpPortalLaunch7384 && lowLiqScannerRisk"))
        assertTrue("probation must enter with the latest accepted MCAP, not a frozen initial value", bot.contains("marketCapUsd = currentMcap8848,"))
        assertTrue("probation must enter with the latest accepted liquidity, not a frozen initial value", bot.contains("liquidityUsd = currentLiq8848,"))
        assertTrue(bot.contains("PROBATION_PROMOTION_FRESH_FACTS_8848"))
        assertTrue(bot.contains("PUMP_PORTAL_MIGRATION_INTAKE_7384"))
        val reg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/GlobalTradeRegistry.kt").readText()
        assertTrue(reg.contains("entry.initialMcap, entry.initialLiquidity)"))
        val safety = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenSafetyChecker.kt").readText()
        assertTrue(safety.contains("if (onCurve7384) lpUnlockedRisk = false"))
        // superseded by V5.0.8937 — the provider's figure keeps its curve rule; a chain-proven higher lock may stand over it
        assertTrue(safety.contains("val providerLocked8937 = if (curveMarket7384) -1.0 else"))
        val v3 = java.io.File("src/main/kotlin/com/lifecyclebot/v3/bridge/V3Adapter.kt").readText()
        assertTrue(v3.contains("TokenMapAuthority.observedLiquidityUsd(ts).coerceAtLeast(0.0)"))
        val rug = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HardRugPreFilter.kt").readText()
        assertFalse(rug.contains("val liq = ts.lastLiquidityUsd\n"))
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertTrue(gate.contains("liveLiquidityUsd = TokenMapAuthority.observedLiquidityUsd(ts),"))
        val learned = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LearnedAdmissionAuthority6846.kt").readText()
        assertTrue(learned.contains("ORACLE_PROVEN_REFUSE_PROBE_7384"))
        assertTrue(learned.contains("if (refRet7384 == null || refRet7384 <= 0.0) {"))
        val ea = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ExecutableEntryAuthority6450.kt").readText()
        assertTrue(ea.contains("?: OracleTradeHistory7287.lane(u)?.takeIf { it.n >= 20 }?.let { it.meanNetPct > 0.0 }"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("LIVE_BUY_DEFERRED_TOKEN_MAP_PENDING_7384"))
        assertFalse(ex.contains("reasonUpper.contains(\"WATCH\") || reasonUpper.contains(\"UNKNOWN\") ||"))
    }


    @Test
    fun V5_0_7385_pool_creation_time_is_recorded_earliest_wins() {
        val m = "Tst7385Mint1111111111111111111111111111111"
        val now = System.currentTimeMillis()
        com.lifecyclebot.engine.truth.PoolCreationTime7385.record(m, now - 3_600_000L, "TEST")
        com.lifecyclebot.engine.truth.PoolCreationTime7385.record(m, now - 60_000L, "TEST")
        com.lifecyclebot.engine.truth.PoolCreationTime7385.record(m, 1234L, "TEST") // implausible, ignored
        assertEquals(now - 3_600_000L, com.lifecyclebot.engine.truth.PoolCreationTime7385.createdAtMs(m))
        assertTrue((com.lifecyclebot.engine.truth.PoolCreationTime7385.ageSecs(m) ?: 0L) >= 3_599L)
        val dex = java.io.File("src/main/kotlin/com/lifecyclebot/network/DexscreenerApi.kt").readText()
        assertTrue(dex.contains("PoolCreationTime7385.record("))
        val sniper = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ProjectSniperAI.kt").readText()
        // V5.0.7440/7767 — the sniper reads the canonical birth time, which consumes the pool creation time.
        assertTrue(sniper.contains("CanonicalTokenBirthTime7440.launchAgeMs7767(ts)"))
        val birth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalTokenBirthTime7440.kt").readText()
        assertFalse("8394: ordinary pools cannot establish verified token birth", birth.contains("PoolCreationTime7385.createdAtMs(m)"))
        assertTrue(birth.contains("AdmissionBirth8144.chainMintInitMs8179(m)"))
        assertTrue(sniper.contains("GRADUATED: not a launch"))
    }

    @Test
    fun V5_0_7385_live_sniper_is_launch_only_and_runner_exits_wait_for_the_bar() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("LIVE_SNIPER_REFUSED_NOT_A_LAUNCH_7385"))
        assertTrue(ex.contains("private val LIVE_SNIPER_MAX_MCAP_USD_7385 = LaneEntryContract6342.SNIPER_LAUNCH_MAX_MCAP_USD_7393"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("SNIPER_TP_PARTIAL_7385"))
        assertTrue(bot.contains("if (pnlPct <= catastropheThreshold && stopConfirmed7385) {"))
        assertTrue(bot.contains("PoolCreationTime7385.record(mint, System.currentTimeMillis(), \"PUMPPORTAL_CREATE\")"))
        val floor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalEntryFloor7266.kt").readText()
        assertTrue(floor.contains("EntryFloorEvidence8528.profitableNetBand"))
        assertTrue(MoonbagRunner7322.decide("MOONSHOT", "RAPID_TRAILING_STOP", 40.0, 60.0, null) == MoonbagRunner7322.Action.BANK_PARTIAL)
        // superseded by V5.0.8337 — the bank bar follows MIN_PEAK_FOR_GIVEBACK_LOCK_PCT, now +25 (owner's fix block 3b):
        // a +45% peak banks; the bar still holds under it.
        assertTrue(MoonbagRunner7322.decide("MOONSHOT", "RAPID_TRAILING_STOP", 30.0, 45.0, null) == MoonbagRunner7322.Action.BANK_PARTIAL)
        assertTrue(MoonbagRunner7322.decide("MOONSHOT", "RAPID_TRAILING_STOP", 20.0, 24.0, null) == MoonbagRunner7322.Action.PASS)
    }


    @Test
    fun V5_0_7386_sliding_lock_arms_early_on_every_lane() {
        // V5.0.7695/7791 superseded "arms from the first tick": runner lanes defer under
        // +20% (MOONSHOT +50%); see V5_0_7695. Above the bar the lock still slides.
        assertTrue(com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(30.0, 5.0, "PROJECT_SNIPER"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("SNIPER_TP_PARTIAL_7385"))
        assertTrue(bot.contains("if (lossExit7385) \"SNIPER_\${exitSignal.rank.name}\" else \"SNIPER_TRAIL_\${exitSignal.rank.name}\""))
    }


    @Test
    fun V5_0_7387_start_path_is_not_blocked_by_history_passes() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("post-boot-journal-audits-7387"))
        assertTrue(bot.contains("CanonicalRebuildMemo7387.builtForEvents != eventsN7387"))
        assertTrue(bot.contains("safetyChecker.peekFresh7387(mint) ?: run {"))
        assertTrue(bot.contains("maxEmit = if (loopCount <= 3) 24 else 96"))
        val fin = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalityPersistence6486.kt").readText()
        assertTrue(fin.contains("if (replaying7387 && prefs?.contains(PREFIX + event.positionId) == true) {"))
        assertTrue("V5.0.8391: a replayed receipt must still activate its fee record before the durable skip",
            fin.contains("if (replaying7387 && prefs?.contains(PREFIX + event.positionId) == true) {\n            com.lifecyclebot.engine.PerformanceFees8391.activate(event.positionId, event.mode.lowercase(), event.performanceFeeSol8391)\n            return"))
        val tx = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperTransaction6486.kt").readText()
        assertTrue(tx.contains("timeoutMs = HISTORY_REPAIR_JOURNAL_BOUNDARY_MS_9531"))
        val snap = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/UnifiedAccountSnapshot6635.kt").readText()
        assertTrue(snap.contains("RECONCILE_EVERY_MS_7302 = 30_000L"))
        val fr = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForensicReconciliation6635.kt").readText()
        assertTrue(fr.contains("FORENSIC_RECONCILE_SKIPPED_UNCHANGED_7387"))
    }


    @Test
    fun V5_0_7388_quality_lane_identity_dead_money_and_moonbag_slide() {
        val lec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneEntryContract6342.kt").readText()
        assertTrue(lec.contains("if (lane == \"QUALITY\" || lane == \"CORE\") {"))
        assertTrue(lec.contains("src.contains(\"PUMP_FUN_BC\") || src.contains(\"PUMP_PORTAL\") || ts.lastMcap < 69_000.0"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("requestSell(ts = ts, reason = \"DEAD_MONEY_CULL_7388\", wallet = wallet, walletSol = walletSol)"))
        assertTrue(ex.contains("if (lane7388.contains(\"PROJECT_SNIPER\")) return@run"))
        // Moonbag slides: on the current PeakDrawdownLock curve (0.112 at +1408%) the
        // +1408% peak bag holds above ~+1172% (1.5x give-back; was +704%).
        assertTrue(MoonbagRunner7322.decide("MOONSHOT", "RAPID_TRAILING_STOP", 1200.0, 1408.0, 1408.0) == MoonbagRunner7322.Action.HOLD_MOONBAG)
        assertTrue(MoonbagRunner7322.decide("MOONSHOT", "RAPID_TRAILING_STOP", 900.0, 1408.0, 1408.0) == MoonbagRunner7322.Action.PASS)
        val tx = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPaperTransaction6486.kt").readText()
        assertTrue(tx.contains("PAPER_PRELOOP_RECONCILE_PENDING_7388"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("lastBotLoopTickMs = System.currentTimeMillis()\n"))
    }


    @Test
    fun V5_0_7389_specialist_lanes_trade_as_designed() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("CORE_ENSEMBLE_ELECTED_7389"))
        assertTrue(bot.contains("CoreNativeDispatch8527.currentCore8527(") && bot.contains("LaneExecutionCoordinator.laneCanOwnExecution6910(\"CORE\")") && bot.contains("intent.canonicalLane != \"CORE\""))
        assertTrue(bot.contains("com.lifecyclebot.v3.scoring.MoonshotTraderAI.stopFor(ts.mint)"))
        assertTrue(bot.contains("laneName4588 == \"CORE\""))
        assertTrue(bot.contains("ts.position.tradingMode.uppercase() in setOf(\"BLUE_CHIP\", \"BLUECHIP\")"))
        assertTrue(bot.contains("TREASURY_V3_SCORE_REJECT_NOT_BINDING_7389"))
        assertTrue(bot.contains("EntryHistory9304.dipBounce(ts.history, ts.lastBuyPressurePct, dipVolVsAvg)") &&
            bot.contains("operatorDipAssessment8522(ts, recentHigh, dipVolVsAvg, tokenAgeHours, dipBounce7389)") &&
            bot.contains("bounceConfirmed = bounce"))
        // The dip recovery partial is now named DIP_TARGET_PARTIAL_TAKE_PROFIT_50PCT (asserted below).
        val lec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneEntryContract6342.kt").readText()
        assertTrue(lec.contains("if (ts.lastMcap <= 0.0 || ts.lastMcap !in qualityMcapBand7389()) return false"))
        assertTrue(lec.contains("ts.lastMcap < blueChipMcapFloor7389()) return false"))
        assertTrue(com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane("CORE"))
        val dip = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/DipHunterAI.kt").readText()
        assertTrue(dip.contains("NO_BOUNCE_CONFIRMATION"))
        assertTrue(dip.contains("return DipExitSignal.PARTIAL_TAKE"))
        val q = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/QualityTraderAI.kt").readText()
        val bc = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/BlueChipTraderAI.kt").readText()
        for (src in listOf(q, bc)) assertTrue(src.contains("doubleArrayOf(pos.takeProfitPct, 50.0, 100.0"))
        assertTrue(bc.contains("STOP_LOSS_BOOTSTRAP = -8.0"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ShitCoinExpress.kt").readText()
        assertTrue(ex.contains("private const val MAX_POSITION_SOL = 0.25"))
        assertTrue(ex.contains("currentMomentum < -2.0 && com.lifecyclebot.engine.truth.LaneSweep8555.profitExitAllowed(pnlPct) && ride.partialRungsTaken == 0")) // superseded by V5.0.8555 §LANE_SWEEP: LIVE keeps pnl > 0
        val moon = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        assertTrue(moon.contains("ExitDoctrine8169.earlyRunnerStopMag8169(mint)"))
        // CORE's score is blended with its voters; V3 position/cooldown holds still bind TREASURY.
        assertTrue(bot.contains("laneScoredBase7389(base, native.score.toDouble(), native.confidence.toDouble())"))
        assertTrue(bot.contains("v3RejectReason7389 in setOf(\"TOO_OLD\", \"SCORE_TOO_LOW\", \"SIZE_ZERO\")"))
        assertTrue("Receipt-backed DIP close P&L must outrank a hypothetical percent projection", dip.contains("val pnlSol = settled8527?.realizedPnlSol ?: (pos.entrySol * pos.remainingFrac * pnlPct / 100)"))
        assertTrue(dip.contains("FluidLearningAI.fluidProfitFloor(pos.recoveryHighPct, holdSeconds = dipHoldSec7389, lane = \"DIP_HUNTER\")"))
        assertTrue(bot.contains("DIP_TARGET_PARTIAL_TAKE_PROFIT_50PCT"))
        assertTrue(com.lifecyclebot.engine.sell.SellReasonClassifier.fromString("DIP_TARGET_PARTIAL_TAKE_PROFIT_50PCT") == com.lifecyclebot.engine.sell.ExitReason.PARTIAL_TAKE_PROFIT)
        // No orphaned owner: V3 defers only when QUALITY/BLUECHIP's block can buy.
        assertTrue(bot.contains("LaneEntryContract6342.isLaneIdentityEligible7252(ts, it.lane)"))
        assertTrue(bot.contains("ts.lastMcap in qualityBand7389"))
        assertTrue(bot.contains("MOONSHOT_LANE_STOP_LOSS_"))
        // The degenerate-input cap limits vetoes only, never the floor/sizing tier.
        val uph = java.io.File("src/main/kotlin/com/lifecyclebot/engine/UnifiedPolicyHead.kt").readText()
        assertFalse(uph.contains("fun currentAuthority(lane: String): AuthorityTier = capForDegenerateInputs7389"))
    }


    @Test
    fun V5_0_7391_crypto_trades_on_the_meme_desk_and_opens_again() {
        val contract = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalAssetEntryContract6551.kt").readText()
        assertTrue(contract.contains("CROSS_ASSET_ORACLE_UNEVIDENCED_REFUSE_NOT_BINDING_7391"))
        assertTrue(contract.contains("!advisoryPass7263 && !provenAdmit7287 && !provenNonBindingPass7391"))
        val desk = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoLaneDesk7391.kt").readText()
        assertTrue(desk.contains("ToolkitSignalSheet.build(ts, cls)") && desk.contains("MovementPatternSignal.from(ts)"))
        assertTrue(desk.contains("LaneEntryContract6342.isLaneIdentityEligible7252(ts, it.lane)"))
        val crypto = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        // V5.0.7803 — the trader qualifies every desk lane; elect() is a compatibility read.
        assertTrue(crypto.contains("CryptoLaneDesk7391.qualifyAll7803("))
        assertTrue(crypto.contains("QualityTraderAI.evaluate(") && crypto.contains("DipHunterAI.evaluate("))
        assertTrue(crypto.contains("DynScan Core ensemble"))
        assertTrue(crypto.contains("com.lifecyclebot.engine.PeakDrawdownLock.shouldLock(tickPeak, tickPnl, deskLane7391)"))
        assertTrue(crypto.contains("\"deskLane7391\" to CryptoLaneDesk7391.laneFromReasons(signal.reasons)"))
        assertFalse(crypto.contains("refreshed.buys24h  / 24"))
        // Pure desk helpers.
        assertTrue(com.lifecyclebot.perps.CryptoLaneDesk7391.laneFromReasons(listOf("x", "LANE7391=QUALITY desk=CORE")) == "QUALITY")
        assertTrue(com.lifecyclebot.perps.CryptoLaneDesk7391.laneFromReasons(listOf("x")) == "")
    }


    @Test
    fun V5_0_7392_held_positions_priced_from_their_locked_venue_and_exits_fire() {
        // The bonding curve is derived from the mint (pump.fun's global PDA as the check vector).
        assertTrue(com.lifecyclebot.network.PumpCurveKeys7269.findProgramAddress7392(
            listOf("global".toByteArray()), "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P",
        ) == "4wTV1YmiEkRvAtNtsSGPtUrqRYQMe5SKy2uB4Jjaxnjf")
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("com.lifecyclebot.network.LockedVenueMarks7392.resolve(solanaMints6970, dex)"))
        assertTrue(bot.contains("val chunks = solanaMints6970.filter { it !in locked7392 }.chunked(30)"))
        assertTrue(bot.contains("MarkIdentityRepairAuthority7236.recordLockedVenue7392(mint, priceUsd, resolvedSource6999, markObservedAt8870[mint] ?: 0L)"))
        assertTrue(bot.contains("TICK_PROFIT_LOCK_GAPPED_THROUGH_7392"))
        assertTrue(bot.contains("val pnlAtDispatch = pnlPctNow"))
        val fan = java.io.File("src/main/kotlin/com/lifecyclebot/network/ParallelMarkFanout7088.kt").readText()
        assertTrue(fan.contains("MARK_CURVE_CHAIN_STATE_AUTHORITATIVE_7392"))
        val dex = java.io.File("src/main/kotlin/com/lifecyclebot/network/DexscreenerApi.kt").readText()
        assertTrue(dex.contains("https://api.dexscreener.com/latest/dex/pairs/solana/"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        // V5.0.7706 — live positions use the live cull hold; paper keeps the pressure-halved 20 min.
        assertTrue(ex.contains("val minAgeMs7388 = if (live7706) LIVE_CULL_MIN_HOLD_MS_7706 else 20L * 60_000L / (if (pressure7388) 2L else 1L)"))
        assertTrue(ex.contains("PROFIT_LOCK_ON_REPAIRED_MARK_7392"))
        val close = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PaperPositionCloseAuthority.kt").readText()
        assertTrue(close.contains("\"PROFIT_LOCK\", \"PEAK_LOCK\", \"PEAK_CAPTURE\""))
    }


    @Test
    fun V5_0_7392_one_account_authority_for_every_hero() {
        // The shared snapshot renders the ledger while reconciliation is pending,
        // once the ledger is initialised; screens never re-derive availability.
        val unified = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/UnifiedAccountSnapshot6635.kt").readText()
        assertTrue(unified.contains("LEDGER_RENDER_RECONCILE_PENDING_7392"))
        assertTrue(unified.contains("val ledgerInitialized7392 = markAuthority?.startingCashSol?.let { it.isFinite() && it > 0.0 } == true"))
        val markets = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MultiAssetActivity.kt").readText()
        assertFalse(markets.contains("unified6635?.status != com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.Status.RECONCILED"))
        val crypto = java.io.File("src/main/kotlin/com/lifecyclebot/ui/CryptoAltActivity.kt").readText()
        assertTrue(crypto.contains("val paperSafe = isLive || unified?.accountAvailable == true"))
        assertFalse(crypto.contains("unified?.status == com.lifecyclebot.engine.truth.UnifiedAccountSnapshot6635.Status.RECONCILED ||"))
    }


    @Test
    fun V5_0_7394_live_buys_land_on_their_cleared_score_and_fill_basis() {
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("LIVE_CLEARED_SCORE_CARRIED_TO_EXECUTOR_7393"))
        val lec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneEntryContract6342.kt").readText()
        assertTrue(lec.contains("if (lane == \"PROJECT_SNIPER\" && !isSniperLaunch7393(ts)) return false"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("private val LIVE_SNIPER_MAX_MCAP_USD_7385 = LaneEntryContract6342.SNIPER_LAUNCH_MAX_MCAP_USD_7393"))
        // V5.0.7875/7988 — the verified fill is the live entry basis (no mark, or a fill well above the mark).
        assertTrue(ex.contains("LIVE_ENTRY_BASIS_FROM_VERIFIED_FILL_7875"))
        assertTrue(ex.contains("LIVE_ENTRY_BASIS_FILL_ABOVE_MARK_7988"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("val entryPxForTickLock = basisPx7393"))
    }


    @Test
    fun V5_0_7395_live_sizes_against_the_live_wallet_and_one_dead_token_does_not_freeze_buys() {
        val models = java.io.File("src/main/kotlin/com/lifecyclebot/data/Models.kt").readText()
        assertTrue(models.contains(".liveTradingLockSol7395(walletSol)"))
        val treasury = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TreasuryManager.kt").readText()
        assertTrue(treasury.contains("LIVE_TREASURY_LOCK_NOT_DEDUCTED_FROM_TRADING_WALLET_7395"))
        val sizer = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SmartSizer.kt").readText()
        assertTrue(sizer.contains("else TreasuryManager.liveTradingLockSol7395(effectiveWallet)"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("if (stuck7310 != null && systemic7395) {"))
        assertTrue(ex.contains("LIVE_BUY_NOT_HELD_TOKEN_SPECIFIC_EXIT_FAIL_7395"))
        val h = com.lifecyclebot.engine.sell.ExitProviderHealth
        assertFalse(h.exitFailureIsSystemic7395 { false })
    }

    @Test
    fun V5_0_7396_treasury_takes_a_small_split_and_manipulated_never_buys() {
        val treasury = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TreasuryManager.kt").readText()
        assertTrue(treasury.contains("return contributeFromMemeSell(realizedProfitSol, solPrice, isPaper)"))
        assertFalse(treasury.contains("TREASURY SCALP 100%"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        // V5.0.7609/8077 — the operator restored MANIPULATED live participation; the entry is
        // still gated by one capability switch and every downstream authority.
        assertTrue(bot.contains("if (manipSignal.shouldEnter && manipulatedBuyerEnabled7609()) run manipEntry7389@{"))
    }

    @Test
    fun V5_0_7397_exit_quotes_use_the_keyed_jupiter_host_and_observation_lookups_yield() {
        val jup = java.io.File("src/main/kotlin/com/lifecyclebot/network/JupiterApi.kt").readText()
        assertTrue(jup.contains("private const val KEYED_V6_7397 = \"https://api.jup.ag/swap/v1\""))
        assertTrue(jup.contains("if (apiKey.isNotBlank()) listOf(KEYED_V6_7397, BASE_V6) else listOf(BASE_V6)"))
        assertTrue(jup.contains("if (msg.contains(\" 429\")) continue@hosts"))
        assertTrue(jup.contains("body = postOrThrow(\"\$base/swap\", payload.toString(), buildDeadline9333); break"))
        assertTrue(jup.contains("JUPITER_OBSERVATION_YIELDED_TO_TRADES_7397"))
        val fan = java.io.File("src/main/kotlin/com/lifecyclebot/network/ParallelMarkFanout7088.kt").readText()
        assertTrue(fan.contains("JupiterApi(\"\", observationOnly7397 = true)"))
    }
    @Test
    fun V5_0_7432_live_inventory_pressure_cannot_consume_paper_union() {
        val gov = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/InventoryPressureGovernor6829.kt").readText()
        val canonical = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPositionAuthority6441.kt").readText()
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val size = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/OrderSizeResolver6441.kt").readText()
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(gov.contains("open.count { it.mode.equals(m, true) }"))
        assertTrue(gov.contains("require(m == \"LIVE\" || m == \"PAPER\")"))
        assertFalse(canonical.contains("InventoryPressureGovernor6829.setOpenPositions(n)"))
        assertTrue(fdg.contains("InventoryPressureGovernor6829.blockNewIntake(mode.name)"))
        assertTrue(fdg.contains("InventoryPressureGovernor6829.scoreFloorDelta(mode.name)"))
        assertTrue(fdg.contains("FDG_INVENTORY_PRESSURE_FALSE_PAPER_CONTAMINATION_PREVENTED_7432"))
        assertTrue(size.contains("InventoryPressureGovernor6829.intakeMultiplier(if (paperMode) \"PAPER\" else \"LIVE\")"))
        assertTrue(exec.contains("InventoryPressureGovernor6829.pressureLevel(if (ts.position.isPaperPosition) \"PAPER\" else \"LIVE\")"))
    }

    @Test
    fun V5_0_7432_prebuy_cache_is_generation_lane_and_evidence_local() {
        val playbook = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CommonSenseTradePlaybook.kt").readText()
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(playbook.contains("LaneExecutionCoordinator.candidateVersionFor(ts.mint)"))
        assertTrue(playbook.contains("cached.evidenceKey7432 == key7432"))
        assertTrue(playbook.contains("ts.lastPriceUpdate, ts.lastPriceSource"))
        assertTrue(playbook.contains("ts.lastSafetyCheck, ts.safety.checkedAt"))
        assertTrue(playbook.contains("COMMON_SENSE_PREBUY_CAUSAL_INPUT_7432"))
        assertTrue(playbook.contains("rrMethod=score_liquidity_structure_heuristic"))
        assertTrue(executor.contains("ExecutionAttemptLease.releaseNonTerminal(buyLease.key, \"BUY\", ts.mint, ts.symbol, commonSense.reason)"))
        assertTrue(executor.contains("ExecutableOpenGate.releaseDeferredLiveClaim7356(deferredAttempt7432, ts.mint, commonSense.reason)"))
        assertTrue(executor.contains("COMMON_SENSE_PREBUY_EXECUTION_CONTEXT_7432"))
    }

    @Test
    fun V5_0_7432_pump_trade_capability_requires_observed_frames_and_rpc_fallback_proof() {
        val ws = java.io.File("src/main/kotlin/com/lifecyclebot/network/PumpFunWS.kt").readText()
        val rpc = java.io.File("src/main/kotlin/com/lifecyclebot/network/ParallelMarkFanout7088.kt").readText()
        assertTrue(ws.contains("fun lifecycleStreamCapable7420(): Boolean = tokenTradeStreamActive7432()"))
        assertTrue(ws.contains("isTradeAuthRefusal7432(error7432)"))
        assertTrue(ws.contains("TOKEN_TRADE_STREAM_AVAILABLE="))
        assertTrue(ws.contains("ACCOUNT_TRADE_STREAM_AVAILABLE=false"))
        assertTrue(rpc.contains("PumpFunWS.observeRpcFallback7432()"))
        assertTrue(com.lifecyclebot.network.PumpFunWS.isTradeAuthRefusal7432(
            "subscribeTokenTrade / subscribeAccountTrade require an API key funded with >=0.02 SOL"))
        assertFalse(com.lifecyclebot.network.PumpFunWS.isTradeAuthRefusal7432("connection closed temporarily"))
        assertFalse(com.lifecyclebot.network.PumpFunWS.lifecycleStreamCapable7420())
    }

    @Test
    fun V5_0_7432_crypto_dispatch_failure_is_stage_specific_and_confirmed_spend_not_retried() {
        val u = java.io.File("src/main/kotlin/com/lifecyclebot/perps/crypto/CryptoUniverseExecutor.kt").readText()
        val a = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        assertTrue(u.contains("val stage7432: String"))
        assertTrue(u.contains("val code7432: String"))
        assertTrue(u.contains("val exceptionClass7432: String"))
        assertTrue(u.contains("Outcome.ExecFailed(resolution, reason, \"CAPITAL_PREPARE\", \"BUILD_FAILED\")"))
        assertTrue(u.contains("Outcome.VerifyPending(sig, mint, resolution,"))
        assertTrue(u.contains("CRYPTO_CANONICAL_OPEN_REJECTED_PENDING_RECONCILE_7432"))
        assertTrue(a.contains("CRYPTO_DISPATCH_FAILURE_BY_STAGE_7432_"))
        assertTrue(a.contains("CRYPTO_DISPATCH_TERMINAL_7432_UNKNOWN_EXCEPTION"))
        assertFalse(a.contains("EXEC_FAILED:" + '$' + "{outcome.reason.take(120)}"))
    }

    @Test
    fun V5_0_7434_crypto_signed_pending_never_promotes_to_open_or_zero_balance_refusal() {
        val alt = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        assertTrue(alt.contains("private sealed class LiveCryptoOpenResult7434"))
        assertTrue(alt.contains("LiveCryptoOpenResult7434.Pending(outcome.txSig, outcome.mint, outcome.proofState)"))
        val pending = alt.indexOf("if (liveResult7434 is LiveCryptoOpenResult7434.Pending)")
        val confirmed = alt.indexOf("CanonicalEntryAuthority6551.markConfirmed(canonicalCryptoIntent6565, position.id)", pending)
        assertTrue(pending > 0 && confirmed > pending)
        assertTrue(alt.substring(pending, confirmed).contains("return // Canonical dispatch remains pending, never an OPEN claim."))
        assertTrue(alt.contains("HostWalletTokenTracker.recordBuyPending("))
        assertTrue(alt.contains("CRYPTO_WALLET_BALANCE_UNAVAILABLE_7434"))
        assertFalse(alt.contains("val balance = try { wallet.getSolBalance() } catch (_: Exception) { 0.0 }"))
    }

    @Test
    fun V5_0_7434_crypto_wallet_rpc_failure_is_not_recorded_as_insufficient_sol() {
        val resolver = java.io.File("src/main/kotlin/com/lifecyclebot/perps/crypto/CryptoUniverseRouteResolver.kt").readText()
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/perps/crypto/CryptoUniverseExecutor.kt").readText()
        val codes = java.io.File("src/main/kotlin/com/lifecyclebot/perps/crypto/CryptoExecutionRoute.kt").readText()
        assertTrue(resolver.indexOf("!walletSolBalance.isFinite()") in 1 until resolver.indexOf("walletSolBalance < 0.01"))
        assertTrue(codes.contains("CRYPTO_ROUTE_WALLET_BALANCE_UNAVAILABLE_7434"))
        assertTrue(executor.contains("catch (_: Throwable) { Double.NaN }"))
        assertFalse(executor.contains("val walletSol = try { wallet.getSolBalance() } catch (_: Throwable) { 0.0 }"))
    }

    @Test
    fun V5_0_7436_signed_crypto_pending_blocks_resubmission_after_intent_expiry() {
        val alt = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        val start = alt.indexOf("private suspend fun executeLiveTradeAtSize(")
        val guard = alt.indexOf("CRYPTO_PRIOR_SIGNED_BUY_RECONCILE_BEFORE_RETRY_7436", start)
        val send = alt.indexOf("CryptoUniverseExecutor.executeLiveTrade(", start)
        assertTrue(guard in (start + 1) until send)
        assertTrue(alt.substring(start, send).contains("priorSigned7436.buySignature.isNullOrBlank()"))
        assertTrue(alt.substring(start, send).contains("PRIOR_SIGNED_BUY_PENDING_WALLET_PROOF"))
        assertTrue(alt.contains("HostWalletTokenTracker.recordBuyPending("))
    }

    @Test
    fun V5_0_7438_bootstrap_phase_witnesses_preserve_first_foreground_and_canonical_barrier() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val script = java.io.File("../../ci/runtime-test.sh").readText()
        val first = bot.indexOf("SERVICE_ONCREATE_PHASE_7438 phase=FOREGROUND_READY")
        val canonical = bot.indexOf("CANONICAL_BOOTSTRAP_PHASE_7438 phase=\$phase")
        val barrier = bot.indexOf("canonicalBootstrapJob6515?.join()")
        assertTrue(first > bot.indexOf("startForeground(NOTIF_ID, buildRunningNotif())"))
        assertTrue(canonical > first && barrier > canonical)
        assertTrue(bot.contains("markCanonical7438(\"EVENT_REPLAY_START\")"))
        assertTrue(bot.contains("markCanonical7438(\"POSITION_REBUILD_DONE\")"))
        assertTrue(bot.contains("markCanonical7438(\"INVENTORY_REPAIR_DONE\")"))
        assertTrue(script.contains("trap runtime_failure_witness_7437 EXIT") && script.contains("canonicalPhase="))
    }

    @Test
    fun V5_0_7523_nullable_ticket_guard_preserves_immutable_size_and_precheck() {
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        val block = gate.substringAfter("val immutableResolvedSize7522 =")
            .substringBefore("val effectiveResolvedSize6497 =")
        assertTrue(block.contains("immutableTicket?.resolvedSize"))
        assertTrue(block.contains("immutableTicket != null && immutableResolvedSize7522 != null"))
        assertFalse(block.contains("immutableTicket!!"))
        assertTrue(block.indexOf("preResolvedSizeSol6490 < 0.0") < block.indexOf("immutableTicket != null"))
        assertTrue(block.indexOf("immutableTicket != null") < block.indexOf(".authoritativeSize(mint"))
        assertTrue(block.contains("MINT_SEAL_IGNORED_IMMUTABLE_INTENT_7522"))
    }

    @Test
    fun V5_0_7557_bootstrap_timeline_survives_both_gates_and_the_report_prints_it() {
        val timeline = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CanonicalBootstrapTimeline7557.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val report = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(timeline.contains("object CanonicalBootstrapTimeline7557"))
        assertTrue(timeline.contains("fun beginAttempt()"))
        assertTrue(timeline.contains("fun mark(phase: String)"))
        assertTrue(timeline.contains("fun statusLine(): String"))
        // Both bootstrap gates feed the one timeline: 6515's beginAttempt+mark
        // and 6516's mark, plus both failure paths.
        assertTrue(bot.contains("CanonicalBootstrapTimeline7557.beginAttempt()"))
        assertTrue(bot.contains("try { CanonicalBootstrapTimeline7557.mark(phase) } catch (_: Throwable) {}"))
        assertTrue(bot.contains("CanonicalBootstrapTimeline7557.mark(\"CANONICAL_BOOTSTRAP_FAILED\")"))
        assertTrue(bot.contains("CanonicalBootstrapTimeline7557.mark(\"SERVICE_BOOTSTRAP_FAILED\")"))
        // Both mark() wiring call-sites appear once each: markCanonical7438's
        // lambda body (6515) and bootstrapPhase6516's lambda body (6516).
        assertEquals(2, Regex(Regex.escape("try { CanonicalBootstrapTimeline7557.mark(phase) } catch (_: Throwable) {}")).findAll(bot).count())
        assertTrue(report.contains("CanonicalBootstrapTimeline7557.statusLine()"))
        assertTrue(report.contains("Canonical bootstrap timeline (§7557)"))
    }

    @Test
    fun V5_0_7558_economic_event_log_moves_off_shared_preferences_queued_work() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/EconomicEventSchema6464.kt").readText()
        // The per-event hot path remains on the private IO writer, never SharedPreferences/QueuedWork.
        val appendBoundedBody = src.substringAfter("private fun appendBounded(e: Event, persist: Boolean = true, restoredOrdinal9324: Long? = null): Boolean {")
            .substringBefore("private fun appendEventLine6558")
        assertFalse(appendBoundedBody.contains("prefs?.edit()"))
        assertTrue(appendBoundedBody.contains("ioExecutor6558.execute { appendEventLine6558(line, file, generation) }"))
        assertTrue(appendBoundedBody.contains("ioExecutor6558.execute { compactEventLog6558(frame, file, generation) }"))
        // Compaction remains amortized; one captured prefix and tail are written together.
        assertTrue(src.contains("pendingEvictions6558.addAndGet(evictedN)"))
        assertTrue(src.contains("pendingEvictions6558.get() >= COMPACT_EVERY_6558"))
        assertTrue(src.contains("private const val COMPACT_EVERY_6558 = 512"))
        assertTrue(src.contains("Executors.newSingleThreadExecutor"))
        assertTrue(appendBoundedBody.contains("if (persist)"))
        assertTrue(appendBoundedBody.contains("captureCheckpoint9324()"))
        assertTrue(src.contains("out.fd.sync()"))
        assertTrue(src.contains("check(tmp.renameTo(file))"))
        // Only a successful complete migration can retire the legacy preference rows.
        val init6486Body = src.substringAfter("fun init6486(context: Context) {").substringBefore("fun recordBuy(")
        assertTrue(init6486Body.contains("ECONOMIC_EVENT_LOG_MIGRATED_FROM_PREFS_6558"))
        assertTrue(init6486Body.contains("ECONOMIC_EVENT_LEGACY_PREFS_KEYS_PURGED_6558"))
        val checkpoint = init6486Body.indexOf("check(compactEventLog6558(captureCheckpoint9324(), f, generation))")
        val purge = init6486Body.indexOf("legacyKeys.forEach { editor.remove(it) }")
        assertTrue(checkpoint >= 0 && purge > checkpoint)
    }

    @Test
    fun V5_0_7689_moonshot_early_death_cutoff_no_longer_overrides_the_backtested_tight_stop() {
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        // ChopFilter.earlyDeathCutoffPct("MOONSHOT") (-0.5%..-3.0%) used to fire
        // BEFORE the lane's own backtested -5% EARLY_TIGHT_STOP ever got a chance,
        // cutting fresh entries on first-minute noise — the same churn V5.9.1425
        // already removed from ShitCoinTraderAI. The function may still be named
        // in explanatory comments (unqualified); it must never be CALLED again
        // (every real call site used the fully-qualified package path).
        assertFalse(src.contains("com.lifecyclebot.engine.ChopFilter"))
        // stopFor (fast tick path): no sub-60s gate narrows `stop` below the
        // -5/hard-floor band computed just above it.
        val stopForBody = src.substringAfter("fun stopFor(mint: String): Double? {")
            .substringBefore("fun restorePosition(")
        // Unified Moonshot doctrine owns the first-phase stop in fast tick and checkExit.
        assertTrue(stopForBody.contains("if (holdMinutes <= 12) stop = maxOf(stop, -com.lifecyclebot.engine.ExitDoctrine8169.earlyRunnerStopMag8169(mint))"))
        assertFalse(stopForBody.contains("holdSeconds < 60"))
        // No separate death-cutoff return may precede the peak update.
        val hardFloorExitAt = src.indexOf("if (pnlPct <= effectiveHardFloor)")
        val peakUpdateAt = src.indexOf("// Update peak P&L")
        assertTrue(hardFloorExitAt in 1 until peakUpdateAt)
        val betweenSpan = src.substring(hardFloorExitAt, peakUpdateAt)
        assertEquals(1, Regex("return ExitSignal\\.STOP_LOSS").findAll(betweenSpan).count())
    }

    @Test
    fun V5_0_7690_copy_trade_perps_cannot_fire_while_stopped_and_backs_off_after_failure() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        // Operator: "it even fires when the bot is stopped." CopyTradeEngine's
        // onCopySignal listener is wired once in onCreate() and used to run for
        // the life of the foreground service, gated only on the copyTradingEnabled
        // SETTING — never on whether the user had actually pressed Start.
        val copyBlock = bot.substringAfter("copyTradeEngine = CopyTradeEngine(")
            .substringBefore("scope.launch {\n")
        assertTrue(copyBlock.contains("if (ts != null && c.copyTradingEnabled && isRuntimeActive())"))
        assertTrue(copyBlock.contains("COPY_TRADE_SUPPRESSED_RUNTIME_STOPPED_7690"))

        val marketsExec = java.io.File("src/main/kotlin/com/lifecyclebot/perps/MarketsLiveExecutor.kt").readText()
        // Operator: "48 opens failed in 15 minutes ... retrying every ~20s ...
        // every failure preceded by a real SOL->USDC swap that DID go through."
        // Every Flash-open failure branch must arm a per-symbol backoff, and the
        // backoff must be checked BEFORE the funding swap so a backed-off symbol
        // burns no more SOL while it waits.
        val flashFn = marketsExec.substringAfter("private suspend fun executeFlashTradePerps(")
            .substringBefore("private fun armFlashOpenFailure7690(")
        val backoffCheckAt = flashFn.indexOf("flashOpenBackoffUntilMs[symbol]")
        val fundingSwapAt = flashFn.indexOf("UniversalBridgeEngine.bridgeToUsdc(")
        assertTrue(backoffCheckAt in 1 until fundingSwapAt)
        assertEquals(7, Regex(Regex.escape("armFlashOpenFailure7690(")).findAll(flashFn).count())
        assertTrue(marketsExec.contains("flashOpenBackoffUntilMs[symbol] = System.currentTimeMillis() + FLASH_OPEN_FAILURE_BACKOFF_MS"))
        // The HTTP status code and Flash's own response/error body must reach
        // the forensics export, not just ErrorLogger.warn (device-only).
        assertTrue(marketsExec.contains("\"HTTP_\${response.code}\""))
        assertTrue(marketsExec.contains("LiveTradeLogStore.Phase.BUY_FAILED"))
    }

    @Test
    fun V5_0_7691_hive_gate_failure_is_logged_and_usdc_never_tracked_as_a_position() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        // Operator: "the hive mind isn't connecting" — a 38-minute live session's
        // export had zero HIVE_SUPERVISOR_CONNECTED_6943 / HIVE_RECONNECT_OK_6943
        // / HIVE_RECONNECT_FAILED_6943 anywhere, meaning startHiveSupervisor6943()
        // never even started. The gate that decides that must now say why, win
        // or lose, in a form that reaches the exported report.
        val collectiveBlock = bot.substringAfter("if (cfg.collectiveLearningEnabled && cfg.tursoDbUrl.isNotBlank() && cfg.tursoAuthToken.isNotBlank()) {")
            .substringBefore("// Note: Community weights download")
        assertTrue(collectiveBlock.contains("HIVE_SUPERVISOR_GATE_PASSED_7691"))
        assertTrue(collectiveBlock.contains("HIVE_SUPERVISOR_GATE_BLOCKED_7691"))
        assertTrue(collectiveBlock.contains("reason=CREDENTIALS_BLANK"))
        assertTrue(collectiveBlock.contains("reason=COLLECTIVE_LEARNING_DISABLED_IN_SETTINGS"))

        val reconciler = java.io.File("src/main/kotlin/com/lifecyclebot/engine/WalletReconciler.kt").readText()
        // Operator: a Flash perps collateral funding swap left USDC in the
        // wallet, and it was adopted as a tracked "position" (RECOVERED_EPjFWd,
        // OPEN_TRACKING, no_sell_requeue) with a balance that only ever moved
        // from ordinary collateral funding/spend, never a trade.
        assertTrue(reconciler.contains("EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"))
        assertTrue(reconciler.contains(".filterKeys { it != USDC_MINT_7691 }"))

        val tracker = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        // USDC excluded the same way SOL already is, at the same guard.
        assertTrue(tracker.contains("if (mint == SOL_MINT || mint == USDC_MINT_7691) continue"))
        // AAVE (wallet holds 0.0116) was closed CLOSED_STALE_RECOVERY_UNHELD
        // because currentHeldSnapshot requires uiAmount > TERMINAL_DUST_UI
        // (1.0) — a MEME-remnant threshold that misreads a real, low-supply,
        // high-value holding as dust. hasCurrentWalletRawBalance7691 must back
        // up every closure/classification guard that used to rely on the
        // UI-amount-gated check alone.
        assertTrue(tracker.contains("private fun hasCurrentWalletRawBalance7691"))
        val widenedSites = Regex(Regex.escape("hasCurrentWalletPositiveProof(p) || hasCurrentWalletRawBalance7691(p)"))
            .findAll(tracker).count()
        assertEquals(5, widenedSites)
        // STALE_RECOVERY_UNPROVEN logged 162 times in 20 minutes for 0.04 KIN:
        // the forensic line must now be throttled per mint.
        assertTrue(tracker.contains("staleRecoveryUnprovenLoggedAtMs7691"))
        assertTrue(tracker.contains("STALE_RECOVERY_UNPROVEN_LOG_COOLDOWN_MS_7691"))
    }

    @Test
    fun V5_0_7692_hive_handshake_cannot_be_nulled_by_a_concurrent_reconnect() {
        val cl = java.io.File("src/main/kotlin/com/lifecyclebot/collective/CollectiveLearning.kt").readText()
        // Operator's 5.0.7691 snapshot, the first with the 7691 gate diagnostic:
        // "HIVE_SUPERVISOR_GATE_PASSED_7691:1 ... 🔴 turso sr=0% s=0 net=1
        // last_err: NullPointerException". A message-less NPE is Kotlin `!!`.
        // startBot() launches the supervisor and a direct init() together; the
        // supervisor's ensureConnected(force=true) nulled `client` outside
        // initMutex while init() sat between `client = TursoClient(...)` and
        // `client!!.testConnectionResult()`.
        val initFn = cl.substringAfter("suspend fun init(ctx: Context): Boolean = initMutex.withLock {")
            .substringBefore("private fun describeThrowable7692(")
        // The handshake must run against a local reference, never the shared field.
        assertTrue(initFn.contains("val handshakeClient = TursoClient(dbUrl, authToken)"))
        assertTrue(initFn.contains("handshakeClient.testConnectionResult()"))
        assertTrue(initFn.contains("handshakeClient.initSchema()"))
        assertFalse(initFn.contains("client!!"))
        // The shared field is assigned only once both probe and schema passed,
        // immediately before isInitialized flips.
        assertTrue(initFn.contains("client = handshakeClient\n            isInitialized = true"))

        val ensureFn = cl.substringAfter("suspend fun ensureConnected(force: Boolean = false): Boolean {")
            .substringBefore("fun shutdown()")
        // ensureConnected must not reset the shared state outside the mutex.
        assertFalse(ensureFn.contains("isInitialized = false"))
        assertFalse(ensureFn.contains("client = null"))
        // An in-flight init is awaited, not stacked.
        assertTrue(ensureFn.contains("if (initMutex.isLocked) {"))
        assertTrue(ensureFn.contains("initMutex.withLock { }"))

        // Cross-coroutine visibility.
        assertTrue(cl.contains("@Volatile private var client: TursoClient? = null"))
        assertTrue(cl.contains("@Volatile private var isInitialized = false"))
        // No bare-class-name failure strings remain: every catch that feeds
        // lastInitError goes through the frame-bearing describer.
        assertFalse(cl.contains("e.message ?: e.javaClass.simpleName"))
        assertTrue(cl.contains("private fun describeThrowable7692(e: Throwable): String"))
    }

    @Test
    fun V5_0_7693_runner_lanes_are_not_throttled_by_lifetime_win_rate_and_culled_mints_stay_out() {
        // Operator (5.0.7691, live): "it should be finding 200 and 500% runs with
        // ease". Same snapshot: "Lane shadow proof: MOONSHOT[n=5 net=+17313.5%
        // wr=20%]" next to "MOONSHOT nativeReject=3767/4277
        // wr_recovery_score_floor_34_below_43". WrRecoveryPartial reads the
        // lifetime, all-lane, paper+live hit rate (3,740 closes, 910 of them
        // paper CRYPTO_ALT at 17%) and raised the runner lane's floor by 18
        // points and halved its live size. A runner lane's edge is the tail.
        val wr = java.io.File("src/main/kotlin/com/lifecyclebot/engine/WrRecoveryPartial.kt").readText()
        assertTrue(wr.contains("fun isRunnerLaneExempt7693(lane: String?): Boolean"))
        assertTrue(wr.contains("fun minScoreFloor(lane: String? = null): Int"))
        assertTrue(wr.contains("fun entrySizeMultiplier(lane: String? = null): Double"))
        val floorFn = wr.substringAfter("fun minScoreFloor(lane: String? = null): Int {").substringBefore("val s = stateNow()")
        assertTrue(floorFn.contains("if (isRunnerLaneExempt7693(lane)) {") && floorFn.contains("return 0"))
        val sizeFn = wr.substringAfter("fun entrySizeMultiplier(lane: String? = null): Double {").substringBefore("val s = stateNow()")
        assertTrue(sizeFn.contains("if (isRunnerLaneExempt7693(lane)) {") && sizeFn.contains("return 1.0"))

        // Every caller passes its lane; no caller is left on the lane-blind form.
        val moon = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        assertTrue(moon.contains("WrRecoveryPartial.minScoreFloor(\"MOONSHOT\")"))
        assertFalse(moon.contains("WrRecoveryPartial.minScoreFloor()"))
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        // The executor no longer applies the WR-recovery entry size multiplier at all,
        // so in particular never the lane-blind form.
        assertFalse(exec.contains("WrRecoveryPartial.entrySizeMultiplier()"))
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("val runnerExempt7693 = com.lifecyclebot.engine.WrRecoveryPartial.isRunnerLaneExempt7693(specialistLane)"))
        assertTrue(fdg.contains("val isHighRecovery = !runnerExempt7693 && ("))

        // A dark price feed is not a dump: the blind forced exit waits 10 min on
        // a runner lane (PRICE_STALE_LIVE_POSITION=47 on one live MOONSHOT hold).
        assertTrue(exec.contains("private const val RUNNER_DARK_FEED_FORCED_EXIT_MS_7693: Long = 10L * 60_000L"))
        assertTrue(exec.contains("if (cachedAgeMs > darkLimitMs7693 && posAgeMs > 60_000L) {"))
        assertFalse(exec.contains("if (cachedAgeMs > 90_000L && posAgeMs > 60_000L) {"))
        // And the next early runner-lane live exit names its raw trigger.
        assertTrue(exec.contains("\"RUNNER_EARLY_EXIT_7693\""))
        assertTrue(exec.contains("rawReason=\${reason.take(80)}"))

        // TREASURY bought CTPoyC 02:44, STALE_FLAT_CULL 03:06, bought again
        // 03:16, culled again 03:37. A cull now arms a 30-minute re-entry cooldown.
        val cd = java.io.File("src/main/kotlin/com/lifecyclebot/engine/MintReEntryCooldown.kt").readText()
        assertTrue(cd.contains("private const val FLAT_CULL_COOLDOWN_MS: Long = 30L * 60_000L"))
        assertTrue(cd.contains("reasonU.contains(\"STALE_FLAT_CULL\")"))
        assertTrue(cd.contains("reasonU.contains(\"DEAD_MONEY_CULL\")"))
        assertTrue(cd.contains("reasonU.contains(\"DEAD_TOKEN_NO_PRICE\")"))
        val whenBlock = cd.substringAfter("val cooldownMs = when {").substringBefore("}")
        assertTrue(whenBlock.indexOf("catastrophic ->") < whenBlock.indexOf("flatCull7693 ->"))
        assertTrue(whenBlock.indexOf("flatCull7693 ->") < whenBlock.indexOf("pnlPct <= -1.0 ->"))
    }

    @Test
    fun V5_0_7694_a_fee_that_fails_preflight_is_held_in_its_bucket_never_dropped() {
        // Operator: "live trading fees aren't sending again." Their export:
        // "a fee transfer failed simulation and was dropped (0.00011 SOL)".
        // tryFlush removed the bucket and handed it to FeeRetryQueue, whose
        // non-retryable classifier matched "insufficient" in the destination's
        // rent-exemption preflight error and dropped the fee permanently. A fee
        // wallet swept to zero cannot be re-created by a sub-0.00089 SOL transfer.
        val acc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FeeAccumulator.kt").readText()
        assertTrue(acc.contains("private const val RENT_EXEMPT_MIN_SOL_7694 = 0.00089088"))
        assertTrue(acc.contains("private const val DEST_FUNDING_FLOOR_SOL_7694 = 0.00095"))
        assertTrue(acc.contains("private fun destinationHoldReason7694("))
        // Both send branches consult the hold before sending.
        assertEquals(2, Regex(Regex.escape("destinationHoldReason7694(wallet, dest,")).findAll(acc).count())
        assertEquals(2, Regex(Regex.escape("PipelineHealthCollector.labelInc(\"FEE_FLUSH_HELD_DEST_BELOW_RENT_7694\")")).findAll(acc).count())
        // A failed send keeps its bucket: tryFlush no longer enqueues to the
        // retry queue on failure, and no longer removes the bucket on failure.
        val flushFn = acc.substringAfter("fun tryFlush(wallet: SolanaWallet): Double {").substringBefore("fun snapshot(): String")
        assertFalse(flushFn.contains("FeeRetryQueue.enqueue("))
        assertEquals(1, Regex(Regex.escape("buckets.remove(dest)")).findAll(flushFn).count()) // success path only
        assertTrue(acc.contains("fun isInitialized7694(): Boolean = prefs != null"))
        assertTrue(acc.contains("fun holdStatus7694(): String"))

        // The destination balance read exists and is null-on-failure.
        val wallet = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        assertTrue(wallet.contains("fun getSolBalanceOf7694(address: String): Double? {"))

        // The retry queue returns money to the bucket instead of destroying it.
        val rq = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FeeRetryQueue.kt").readText()
        assertTrue(rq.contains("fun returnToBucket7694(entry: FeeEntry, why: String): Boolean"))
        assertTrue(rq.contains("if (returnToBucket7694(entry, \"stale\")) continue"))
        assertTrue(rq.contains("if (returnToBucket7694(entry, \"retries_exhausted\")) continue"))
        assertTrue(rq.contains("val returned7694 = returnToBucket7694(entry, \"non_retryable\")"))
        assertTrue(rq.contains("if (!returned7694) remaining.put(entryToJson(entry))"))
        assertFalse(rq.contains("Dropping stale fee"))
        assertFalse(rq.contains("Dropping fee ("))
        assertFalse(rq.contains("dropping fee permanently"))

        // The report names the cause.
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.contains("heldDestBelowRent=\$heldRent7694 sendFailed=\$sendFailed7694 returnedFromRetryQueue=\$returned7694"))
        assertTrue(phc.contains("com.lifecyclebot.engine.FeeAccumulator.holdStatus7694()"))
    }

    @Test
    fun V5_0_7695_runner_lane_give_back_locks_arm_at_twenty_percent_and_live_flat_exits_wait() {
        // Operator (5.0.7693 live): "still cutting trades before they could make
        // money". RUNNER_EARLY_EXIT_7693 named them: MICRO sold at 206s/-5.2%
        // on TICK_PROFIT_LOCK_GAPPED_peak4_floor2_now-5; Janes at 226s/-3.9% on
        // FALLBACK_MOONSHOT_FLAT_EXIT; HppB5r 21s after buy on a profit-type
        // lock. 7386 had set the runner give-back deferral to `false`.
        val rp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RunnerExitProfile7277.kt").readText()
        assertTrue(rp.contains("const val RUNNER_LOCK_ARM_PEAK_PCT_7695 = 20.0"))
        assertFalse(rp.contains("fun deferGiveBackLock(lane: String?, peakPnlPct: Double): Boolean = false"))
        val deferFn = rp.substringAfter("fun deferGiveBackLock(lane: String?, peakPnlPct: Double): Boolean {").substringBefore("fun armThresholdPct(")
        assertTrue(deferFn.contains("if (!isRunnerLane(lane)) return false"))
        // V5.0.7791 — the arm peak is per lane: MOONSHOT at the +50 bar, other runner lanes at +20.
        assertTrue(rp.contains("fun giveBackArmPct7791(lane:String?):Double=if(lane?.uppercase()?.contains(\"MOONSHOT\")==true)MIN_PEAK_FOR_GIVEBACK_LOCK_PCT else RUNNER_LOCK_ARM_PEAK_PCT_7695"))
        assertTrue(deferFn.contains("peakPnlPct < giveBackArmPct7791(lane)"))
        assertTrue(rp.contains("if (isRunnerLane(lane)) maxOf(defaultPct, giveBackArmPct7791(lane)) else defaultPct"))
        // The moonbag bar is untouched. superseded by V5.0.8337 — the bar is +25% (owner's fix block 3b; was 50).
        assertTrue(rp.contains("const val MIN_PEAK_FOR_GIVEBACK_LOCK_PCT = 25.0"))

        // Every give-back path still reads the one function (no caller was
        // rewritten to bypass it).
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        // V5.0.7928/7935 — the fluid-stop caller moved into fluidStop7928 and passes its lane.
        assertEquals(2, Regex(Regex.escape("RunnerExitProfile7277.deferGiveBackLock(ts.position.tradingMode,")).findAll(bot).count())
        assertTrue(bot.contains("RunnerExitProfile7277.deferGiveBackLock(lane, peakPnlPct)"))
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("RunnerExitProfile7277.deferGiveBackLock(ts.position.tradingMode, peakPnlPct)"))
        val pdl = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PeakDrawdownLock.kt").readText()
        assertTrue(pdl.contains("RunnerExitProfile7277.armThresholdPct(lane, ARM_THRESHOLD_PCT)"))

        // MOONSHOT: every FLAT_EXIT producer except the 180-minute dead flush
        // now honours the live fresh/upside protection.
        val moon = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        assertTrue(moon.contains("private fun liveFlatExitSuppressed7695(pos: MoonshotPosition, holdMinutes: Long, pnlPct: Double, source: String): Boolean"))
        assertTrue(moon.contains("liveFlatExitSuppressed7695(pos, holdMinutes, pnlPct, \"HOLD_BUCKET\")"))
        assertTrue(moon.contains("liveFlatExitSuppressed7695(pos, holdMinutes, pnlPct, \"LLM_OVERRIDE\")"))
        assertTrue(moon.contains("liveFlatExitSuppressed7695(pos, holdMinutes, pnlPct, \"LAB_PROMOTED_RULE\")"))
        assertTrue(moon.contains("com.lifecyclebot.engine.RunnerExitProfile7277.deferGiveBackLock(\"MOONSHOT\", pos.peakPnlPct)"))
    }

    @Test
    fun V5_0_7696_moonshot_first_phase_stop_is_minus_ten_and_the_rapid_fluid_stop_cannot_undercut_a_runner_lane() {
        // 5.0.7693 live tape (second snapshot, 10 min): five MOONSHOT closes at
        // -4%..-9%, zero wins; MOONSHOT_LUNAR RAPID_FLUID_STOP=42. A fresh
        // pump.fun fill marks -2..-4% on its own, so a -5 first-phase stop was
        // decided before the token did anything.
        val moon = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        // V5.0.8527 — same stop doctrine feeds tick path and native exit path;
        // no legacy -5%-or-harder EARLY_TIGHT_STOP duplicate may be present.
        assertTrue(moon.contains("private const val HARD_FLOOR_STOP = -20.0"))
        assertEquals(2, Regex(Regex.escape("recommendedSlPct8169(")).findAll(moon).count())
        assertFalse(moon.contains("EARLY_TIGHT_STOP_PCT_7696"))
        assertFalse(moon.contains("minOf(-5.0, effectiveHardFloor)"))
        // V5.0.8030 — the ≤12-minute tier holds a runner floor; V5.0.8169 — it is the position's own doctrine stop (15-25%).
        assertTrue(moon.contains("if (holdMinutes <= 12) stop = maxOf(stop, -com.lifecyclebot.engine.ExitDoctrine8169.earlyRunnerStopMag8169(mint))"))
        assertTrue(moon.contains("private const val HARD_FLOOR_STOP = -20.0"))

        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("private const val RUNNER_LANE_MIN_FLUID_STOP_PCT_7696 = -10.0"))
        assertTrue(bot.contains("val dynamicStopPct7696 = if (runnerLane7696 && dynamicStopPct < 0.0 && dynamicStopPct > RUNNER_LANE_MIN_FLUID_STOP_PCT_7696) {"))
        // V5.0.7754 — a plan that owns the exit is consulted after the runner check.
        // V5.0.8169 — a deferred runner keeps its protective floor (ExitDoctrine8169.fires8169), not every positive stop dropped.
        // 9465 retains this raw loss door and confirmation before the independent typed profit branch.
        assertTrue(bot.contains("val rawLossDue9465 = pnlPct <= dynamicStopPct7696 &&"))
        assertTrue(bot.contains("ExitDoctrine8169.fires8169(ts, dynamicStopPct7696, runnerDefer7322) &&"))
        assertTrue(bot.contains("StopMarkConfirm8418.confirmed8418(ts, pnlPct, dynamicStopPct7696, cfg.paperMode)"))
        assertTrue(bot.contains("val profitDue9465 = !rawLossDue9465 &&"))
        assertTrue(bot.contains("if (rawLossDue9465 || profitDue9465)"))
        assertFalse(bot.contains("if (pnlPct <= dynamicStopPct && !(dynamicStopPct > 0.0 && runnerDefer7322)) {"))
    }

    @Test
    fun V5_0_7697_live_entries_are_fewer_larger_and_higher_conviction() {
        // Operator (5.0.7696 live): "its spreading capital way way too wide.
        // less trades overall but higher conviction and higher probability of
        // profitability would make way more sense." SmartSizerV3's live floor
        // was clamped to LIVE_FLOOR_CEILING_SOL_7127 = 0.05, so every live fill
        // was a $5 ticket, across 12 lanes, up to 24 at once.
        val doc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveConcentrationDoctrine7697.kt").readText()
        assertTrue(doc.contains("object LiveConcentrationDoctrine7697"))
        assertTrue(doc.contains("const val MAX_SHARE_7697 = 0.50"))
        // V5.0.7728 — the operator explicitly configured up to 20 concurrent
        // live positions. Capital/routability stay enforced by sizing, not by
        // silently rewriting the slot setting from today's wallet balance.
        val slotsFn = doc.substringAfter("fun slots(tradeableSol: Double): Int {").substringBefore("fun share(")
        assertTrue(doc.contains("const val LIVE_SLOT_LIMIT_7728 = 20"))
        assertTrue(slotsFn.contains("LIVE_SLOT_LIMIT_7728"))
        assertFalse(slotsFn.contains("routableMin"))
        assertTrue(doc.contains("return kotlin.math.min(MAX_SHARE_7697, kotlin.math.max(bySlots, byCost))"))
        // Conviction retains native ownership; consensus statistics are resolved upstream once.
        assertTrue(doc.contains("if (opinion == null || !opinion.authoritative || opinion.eligible) return null"))
        assertFalse(doc.contains("DANGER_OBJECTIONS_7697"))

        // Sizing: the doctrine's position is the live floor when larger, and the
        // share guard is lifted to the same share in BOTH compute() and the
        // read-only preflight (the file's own rule: change them in one commit).
        val sizer = java.io.File("src/main/kotlin/com/lifecyclebot/v3/sizing/SmartSizerV3.kt").readText()
        // 7706: the doctrine applies the routable minimum itself.
        // superseded by V5.0.8492 (2026-10-14 directive: never size up for a target) — the live floor is the ROUTABLE
        // minimum; the doctrine's concentration size no longer inflates a risk-sized order. The share guard still lifts.
        assertTrue(sizer.contains("com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.positionSol(tradeable, routableMinSol7127)"))
        assertEquals(2, Regex(Regex.escape("com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.share(tradeable)")).findAll(sizer).count())
        assertTrue(sizer.contains("val safeShareCap7142 = tradeable * shareGuardEff7697"))
        assertTrue(sizer.contains("val safeShareCap = tradeable * shareGuard7697"))
        assertTrue(sizer.contains("shareGuard = shareGuard7697,"))
        assertTrue(sizer.contains("if (isLive && cappedSize > 0.0 && cappedSize < liveFloorEff7697) {"))
        // V5.0.7831 — a sub-floor live size is refused (0.0), never promoted up to the floor.
        assertTrue(sizer.contains("SMART_SIZER_V3_SUB_ROUTABLE_REFUSED_7831"))
        assertFalse(sizer.contains("val promoted7142 = liveNoDustFloor6269.coerceAtMost("))

        // Concurrency: the live slot cap sits above the lane-fairness bypass.
        val thr = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ExitThroughputAuthority6727.kt").readText()
        val slotAt = thr.indexOf("LiveConcentrationDoctrine7697.slotVerdict(openCount)")
        val fairnessAt = thr.indexOf("LaneCapitalFairness6732.headroomFor(m, lane)")
        assertTrue(slotAt in 1 until fairnessAt)

        // Admission: the live conviction gate runs after the consensus verdict
        // and before the meta-policy, and only downgrades an allow.
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val gateAt = fdg.indexOf(".convictionVerdict(ts.mint, lane7697)")
        val allowAt = fdg.indexOf("BrainConsensusGate.Verdict.ALLOW -> { /* normal path */ }")
        val metaAt = fdg.indexOf("// V5.9.1260 — AUTONOMOUS META-POLICY (deliberative layer).")
        assertTrue(allowAt in 1 until gateAt && gateAt < metaAt)
        assertTrue(fdg.contains("blockReasonFinal = \"LIVE_CONVICTION_7697:\${conviction7697.reason.take(100)}\""))
        assertTrue(fdg.contains("val live7697 = !com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()"))

        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.contains("Concentration doctrine (§7697):"))
    }

    @Test
    fun V5_0_7706_held_tokens_are_managed_the_reconciler_is_retried_and_live_gates_read_live_closes() {
        // Operator (5.0.7705, fresh install, 176 s): "seems like 0 tokens are
        // managed". Fourteen wallet balances with no recoverable basis, the
        // sell reconciler never started (start deferred for wallet-not-ready,
        // never retried), governor recovery BLOCKED_INFRASTRUCTURE for the
        // whole uptime, hive handshake still inside its serial schema init.

        // 1. A held token with no receipt is adopted at its observed mark, in
        //    WALLET_RECOVERED, and only when it is worth one routable sell.
        val rec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveCanonicalRecovery6686.kt").readText()
        assertFalse(rec.contains("This does NOT invent an entry basis"))
        assertTrue(rec.contains("private const val ADOPTION_MIN_VALUE_USD_7706 = 5.0"))
        assertTrue(rec.contains("private fun observedMarkBasis7706(mint: String, amount: CanonicalTokenAmount, ts: com.lifecyclebot.data.TokenState?): Basis?"))
        assertTrue(rec.contains("?: observedMarkBasis7706(mint, amount, ts)"))
        val adoptFn = rec.substringAfter("private fun observedMarkBasis7706(").substringBefore("fun recoverWalletSnapshot(")
        assertTrue(adoptFn.contains("if (!HostWalletTokenTracker.RECOVER_ORPHAN_WALLET_TOKENS) return null"))
        // 7708: the floor is per holding (bot-routed rows adopt from $2).
        assertTrue(adoptFn.contains("if (!valueUsd.isFinite() || valueUsd < floorUsd7708) {"))
        assertTrue(adoptFn.contains("lane = \"WALLET_RECOVERED\","))
        assertTrue(adoptFn.contains("source = \"OBSERVED_MARK_ADOPTION_7706\","))
        // The unexplained-missing branch still exists for holdings that were not adopted.
        assertTrue(rec.contains("\"LIVE_WALLET_CANONICAL_RECOVERY_BASIS_MISSING_6686\","))
        // WALLET_RECOVERED rows stay out of strategy learning.
        val stl = java.io.File("src/main/kotlin/com/lifecyclebot/engine/StrategyTruthLedger.kt").readText()
        assertTrue(stl.contains("return hay.contains(\"WALLET_RECOVERED\") ||"))
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.contains("Wallet adoption (§7706):"))

        // 2. The sell reconciler is retried every bot-loop cycle and from the
        //    12-second hard-fail check, not only from the hot-exit stale branch.
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertEquals(3, Regex(Regex.escape("try { ensureSellReconcilerAlive() } catch (_: Throwable) {}")).findAll(bot).count())
        val postSup = bot.indexOf("markProgress(\"POST_SUPERVISOR\")")
        val loopCall = bot.indexOf("try { ensureSellReconcilerAlive() } catch (_: Throwable) {}", postSup)
        assertTrue(postSup > 0 && loopCall in (postSup + 1) until (postSup + 1500))
        val hardFail = bot.indexOf("PipelineHealthCollector.labelInc(\"SELL_RECONCILER_LIVE_STARTUP_HARD_FAIL\")")
        val hardFailRetry = bot.indexOf("try { ensureSellReconcilerAlive() } catch (_: Throwable) {}", hardFail)
        assertTrue(hardFail > 0 && hardFailRetry in (hardFail + 1) until (hardFail + 1200))
        assertTrue(bot.contains("if (now - reconcilerAliveLogMs7706 >= 60_000L) {"))

        // 3. Live culls: 30-minute minimum, no pressure halving, +3% peak exempt.
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("private const val LIVE_CULL_MIN_HOLD_MS_7706: Long = 30L * 60_000L"))
        assertTrue(exec.contains("private const val LIVE_CULL_PEAK_EXEMPT_PCT_7706: Double = 3.0"))
        // V5.0.7942 — paper inventory pressure is read through one helper; live never halves.
        assertTrue(exec.contains("val pressure7388 = !live7706 && inventoryPressureHigh7942(ts)"))
        assertTrue(exec.contains("val minAgeMs7388 = if (live7706) LIVE_CULL_MIN_HOLD_MS_7706 else 20L * 60_000L / (if (pressure7388) 2L else 1L)"))
        assertTrue(exec.contains("val minHold7353 = if (live7706) maxOf(FLAT_CULL_MIN_HOLD_MS_7353, LIVE_CULL_MIN_HOLD_MS_7706) else FLAT_CULL_MIN_HOLD_MS_7353"))
        assertEquals(2, Regex(Regex.escape("LIVE_CULL_DEFERRED_PEAK_SHOWED_LIFE_7706")).findAll(exec).count())

        // 4. Live gates read live closes: WR-recovery band, FDG deficits, SHITCOIN floor.
        val ths = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        assertTrue(ths.contains("fun liveDecisive7706(): ModeDecisive7706 {"))
        assertTrue(ths.contains("fun rollingWinRatePctLive7706(n: Int): Double {"))
        assertEquals(2, Regex(Regex.escape("isLiveRow7706(it) && isJournalSellLike(it.side) && isValidAccountingTrade(it)")).findAll(ths).count())
        assertTrue(ths.contains("private fun validationSnapshot8794(): List<Trade> = rawRowsFrame9324().rows"))
        assertTrue(ths.contains("private fun rawRowsFrame9324(): RawRowsFrame9324 = synchronized(lock) {"))
        val rawCapture9324 = ths.substringAfter("private fun rawRowsFrame9324(): RawRowsFrame9324 = synchronized(lock) {")
            .substringBefore("\n    }")
        assertTrue(rawCapture9324.contains("val revision = journalRevision7343.get()"))
        assertTrue(rawCapture9324.contains("java.util.Collections.unmodifiableList(ArrayList(trades))"))
        assertFalse(rawCapture9324.contains("isValidAccountingTrade"))
        val wr = java.io.File("src/main/kotlin/com/lifecyclebot/engine/WrRecoveryPartial.kt").readText()
        assertTrue(wr.contains("val liveScoped7706 = try { RuntimeModeAuthority.isLive() } catch (_: Throwable) { false }"))
        assertTrue(wr.contains("if (liveDecisive7706 != null) com.lifecyclebot.engine.TradeHistoryStore.rollingWinRatePctLive7706(50)"))
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("TradeHistoryStore.liveDecisive7706()"))
        assertTrue(fdg.contains("val canonicalDecisive = canonicalWins7706 + (liveDecisive7706?.losses ?: canonicalLearning?.totalLosses ?: 0)"))
        val shit = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ShitCoinTraderAI.kt").readText()
        assertTrue(shit.contains("WrRecoveryPartial.minScoreFloor(\"SHITCOIN\")"))
        assertFalse(shit.contains("WrRecoveryPartial.minScoreFloor() }"))

        // 5. The doctrine's position never undercuts the routable minimum.
        val doc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveConcentrationDoctrine7697.kt").readText()
        assertTrue(doc.contains("fun positionSol(tradeableSol: Double, routableMinSol: Double = 0.0): Double {"))
        assertTrue(doc.contains("if (floor > t) {"))
        assertTrue(doc.contains("val sol = maxOf(t * share(t), floor).coerceAtMost(MAX_POSITION_SOL_7697)"))

        // 6. The hive schema goes up in three pipeline requests, not ~120.
        val turso = java.io.File("src/main/kotlin/com/lifecyclebot/collective/TursoClient.kt").readText()
        assertFalse(turso.contains("for (createSql in CollectiveSchema.ALL_TABLES) {"))
        assertTrue(turso.contains("val tableResults = batch(tables.map { it to emptyList<Any?>() })"))
        assertTrue(turso.contains("val batched = batch(statements.map { it to emptyList<Any?>() })"))
        assertTrue(turso.contains("val indexResults = batch(indexStatements.map { it to emptyList<Any?>() })"))
        // Per-statement tolerance survives: an already-applied migration is not a failure.
        assertTrue(turso.contains("if (r != null && migrationAlreadyApplied7706(r.error.orEmpty())) {"))
    }

    @Test
    fun V5_0_7707_an_unsellable_holding_cannot_veto_live_buys() {
        // 5.0.7706 live tape: one sub-$5 wallet token (correctly not adopted)
        // made 7701's coverage gate refuse all 55 live buys of the session.
        // 5.0.7709 (operator) superseded the value-based exemption: every
        // positive bot balance stays inside the coverage invariant and 7712
        // lets it reserve a slot instead of vetoing. What survives from 7707:
        // a holding with no mark gets one requested rather than waiting
        // forever, and fill lots only count while the wallet holds the mint.
        val rec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveCanonicalRecovery6686.kt").readText()
        // V5.0.7876 — the mark request also carries the held amount.
        assertTrue(rec.contains("if (priceUsd == null) requestMarkAsync7707(mint, amount)"))
        assertTrue(rec.contains("HostWalletTokenTracker.recordPriceUpdate(mint, px, 0.0)"))

        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/LiveBuyAdmissionGate.kt").readText()
        // Lots only count while the wallet still holds the mint.
        // 9466: shared active-lot provenance also checks whether a newer buy invalidated a dust stamp.
        assertTrue(gate.contains("val walletLots9466 = com.lifecyclebot.engine.FillLotLedger6344.snapshotForWallet(walletAddress)"))
        assertTrue(gate.contains(".filter { it.remainingQty > 1e-9 }"))
        // Coverage still requires a held mint; only current, quantity/scale-bound dust may be exempt.
        val coverageLots9466 = gate.substringAfter("val lots = walletLots9466").substringBefore("for (lot in lots)")
        assertTrue(coverageLots9466.contains(".filter { it.mintAddress in positiveWalletMints && it.mintAddress !in lotDustMints9466 }"))
        assertFalse(coverageLots9466.contains(".filter { it.remainingQty > 1e-9 }"))
        // The 7701 invariant itself is intact: a sellable bot holding outside canonical scope still blocks.
        assertTrue(gate.contains("\"UNMANAGED_BOT_WALLET_HOLDING\","))
        assertTrue(gate.contains("FillLotLedger6344.snapshotForWallet(walletAddress)"))
    }

    @Test
    fun V5_0_7714_dust_the_routes_refuse_is_terminalised_not_retried_forever() {
        // 5.0.7713 live tape: $4.70 of WBTC dust, adopted into the book, read
        // -71% on its execution mark, fired the catastrophic exit 382 times,
        // 92 sell retries, 71 abandoned, and held both live slots for 37 min.
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("private val DUST_UNROUTABLE_MIN_FAILURES_7714: Int = 2"))
        assertTrue(exec.contains("private fun terminalizeDustUnroutable7714(ts: TokenState, why: String) {"))
        val term = exec.substringAfter("private fun terminalizeDustUnroutable7714(ts: TokenState, why: String) {").substringBefore("\"DUST_UNROUTABLE_TERMINALIZED_7714\",")
        assertTrue(term.contains(".forEach { com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.quarantine(it.positionId, \"DUST_UNROUTABLE_7714\") }"))
        assertTrue(term.contains("HostWalletTokenTracker.markDustUnroutable7714(mint, why)"))
        assertTrue(term.contains("LiveCanonicalRecovery6686.markDustUnroutable7714(mint)"))
        assertTrue(term.contains("BotService.status.tokens.remove(mint)"))
        // Evidence first: below one routable ticket AND the routes refused.
        assertTrue(exec.contains("if (failures7714 >= DUST_UNROUTABLE_MIN_FAILURES_7714 || (failures7714 >= 1 && reentryBlocked7714)) {"))
        assertTrue(exec.indexOf("terminalizeDustUnroutable7714(ts, \"ALREADY_MARKED\")") < exec.indexOf("\"RECOVERED_DUST_LIQUIDATION_7708\""))
        // The dust liquidation covers every adopted/recovered position, not one lane.
        assertTrue(exec.contains("private fun isRecoveredInventory7714(p: com.lifecyclebot.data.Position): Boolean ="))
        assertTrue(exec.contains("if (p7708.isPaperPosition || !isRecoveredInventory7714(p7708)) return@run"))

        val trk = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        assertTrue(trk.contains("fun markDustUnroutable7714(mint: String, reason: String) {"))
        assertTrue(trk.contains("p.status = PositionStatus.CLOSED_DUST_UNROUTABLE"))

        val rec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveCanonicalRecovery6686.kt").readText()
        assertTrue(rec.contains("private const val DUST_UNROUTABLE_RETRY_MS_7714 = 6L * 60L * 60_000L"))
        assertTrue(rec.contains("fun isDustUnroutable7714(mint: String): Boolean {"))
        assertTrue(rec.contains("if (isDustUnroutable7714(mint)) {"))
        val wr = java.io.File("src/main/kotlin/com/lifecyclebot/engine/WalletReconciler.kt").readText()
        assertTrue(wr.contains("LiveCanonicalRecovery6686.isDustUnroutable7714(mint)"))

        // The coverage gate keeps the 7709 invariant and carves out only this
        // evidence-based terminal state, for the tracker stamp and the quarantine.
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/LiveBuyAdmissionGate.kt").readText()
        assertTrue(gate.contains("botSource && positive && p.mint in positiveWalletMints && !dustUnroutable7714"))
        // 9466: share the dust evidence across tracker, quarantine and lots; renewed holdings invalidate it.
        assertTrue(gate.contains(".filter { it.mint !in dustMints9466 }"))
        assertTrue(gate.contains("!increased && !neverSoldBot && mint !in openRowMints7960"))
        assertTrue(gate.contains("\"LIVE_EXIT_COVERAGE_DUST_UNROUTABLE_IGNORED_7714\""))
    }

    @Test
    fun V5_0_7708_the_crypto_alt_lane_obeys_the_live_doctrine_and_its_dust_comes_back_as_sol() {
        // 5.0.7706 live tape: meme buys 0, wallet SOL 0.366 -> 0.130, a dozen
        // $2-$4 alt holdings in Phantom, CRYPTO_SIGNED_VERIFY_PENDING_NO_OPEN_7434=24.
        val alt = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        assertTrue(alt.contains("private fun liveCryptoEntryGate7708(balance: Double, requested: Double): Pair<Double, String?> {"))
        val gateFn = alt.substringAfter("private fun liveCryptoEntryGate7708(").substringBefore("internal fun canonicalCryptoLane7251(")
        // The four checks, in order: routable wallet, doctrine size, free slot, exit coverage.
        assertTrue(gateFn.contains("SmartSizerV3.routableCapacityPreflight7224(tradeable, solUsd).routableMinSol"))
        assertTrue(gateFn.contains("LiveConcentrationDoctrine7697.positionSol(tradeable, routableMin)"))
        assertTrue(gateFn.contains("\"CRYPTO_LIVE_REFUSED_WALLET_BELOW_ROUTABLE_7708"))
        assertTrue(gateFn.contains("LiveConcentrationDoctrine7697.slotVerdict()"))
        assertTrue(gateFn.contains("\"CRYPTO_LIVE_REFUSED_SLOTS_FULL_7708"))
        assertTrue(gateFn.contains("LiveExitCoverageGuard7701.assess(WalletManager.currentPubkey())"))
        assertTrue(gateFn.contains("\"CRYPTO_LIVE_BLOCKED_UNMANAGED_BOT_HOLD_7708"))
        // V5.0.7831 — routability never inflates risk: the gate no longer lifts a sub-floor request.
        assertFalse(gateFn.contains("if (requested < floor) {"))
        // The gate sits before submit and only on live; paper is untouched.
        // V5.0.7835 — the preflight is a pair (size, refusal); paper (authoritativePaperMode7425) skips it.
        assertTrue(alt.contains("val livePreflight7835 = if (paper7803) requestedFinalSize0 to null\n            else liveCryptoEntryGate7708(balance, requestedFinalSize0)"))
        assertTrue(alt.contains("val paper7803 = authoritativePaperMode7425()"))
        val gateAt7708 = alt.indexOf("liveCryptoEntryGate7708(balance, requestedFinalSize0)")
        assertTrue(gateAt7708 > 0 && gateAt7708 < alt.indexOf("val finalSize = requestedFinalSize"))
        // A verify-pending signed buy stamps its real cost and lane on the tracker row.
        assertTrue(alt.contains("HostWalletTokenTracker.recordSignedBuyBasis7708("))

        val trk = java.io.File("src/main/kotlin/com/lifecyclebot/engine/HostWalletTokenTracker.kt").readText()
        assertTrue(trk.contains("var entryLane7708: String? = null,"))
        assertTrue(trk.contains("p.entryLane7708?.let { put(\"entryLane7708\", it) }"))
        assertTrue(trk.contains("fun recordSignedBuyBasis7708(mint: String, symbol: String?, entryPriceUsd: Double, entrySol: Double, sig: String?, lane: String) {"))

        val rec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveCanonicalRecovery6686.kt").readText()
        assertTrue(rec.contains("private const val BOT_ROUTED_ADOPTION_MIN_USD_7708 = 2.0"))
        assertTrue(rec.contains("fun adoptionFloorUsd7708(mint: String): Double {"))
        assertTrue(rec.contains("private fun trackerSignedBuyBasis7708(mint: String): Basis?"))
        // The signed-buy receipt outranks the observed-mark adoption.
        assertTrue(rec.indexOf("?: trackerSignedBuyBasis7708(mint)") < rec.indexOf("?: observedMarkBasis7706(mint, amount, ts)"))
        assertTrue(rec.contains("source = \"HOST_TRACKER_SIGNED_BUY_7708\","))

        // Recovered inventory does not take a doctrine slot, and sub-routable
        // recovered dust is sold back to SOL on sight.
        val doc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveConcentrationDoctrine7697.kt").readText()
        assertTrue(doc.contains("val allow = (openLiveCount - recovered7708).coerceAtLeast(0) < n"))
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("requestSell(ts = ts, reason = \"RECOVERED_DUST_LIQUIDATION_7708\", wallet = wallet, walletSol = walletSol)"))
        assertTrue(exec.contains("if (!valueSol7708.isFinite() || routableMin7708 <= 0.0 || valueSol7708 >= routableMin7708) return@run"))
        assertTrue(exec.indexOf("RECOVERED_DUST_LIQUIDATION_7708") < exec.indexOf("\"STALE_FLAT_CULL_7353\""))
    }

    @Test
    fun V5_0_7715_the_field_manual_is_the_baseline_brain_in_both_modes() {
        // Operator, handing over "The Crypto Trader's Field Manual": "I want
        // this used as a baseline logic helper. so from trade one live or
        // paper there is a real trading brain to build on. this goes
        // everywhere." Everywhere is four seams every trade of every lane
        // already passes through: the final decision gate, the one sizing
        // authority, the sell request, and the LLM system prompt.
        val fm = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/FieldManual7715.kt").readText()
        assertTrue(fm.contains("object FieldManual7715 {"))
        // The manual's vocabulary: Decision / Regime / SetupFamily A-J / ExitClass / LaneMandate / PlanCard / Verdict.
        assertTrue(fm.contains("enum class Decision { ENTER, SMALL_PROBE, WAIT, PASS }"))
        assertTrue(fm.contains("enum class Regime { UPTREND, DOWNTREND, RANGE, VOL_EXPANSION, LAUNCH, IMPAIRED, UNKNOWN }"))
        assertTrue(fm.contains("enum class SetupFamily(val code: Char, val label: String) {"))
        assertTrue(fm.contains("DERIVATIVES('J', \"shorting and derivatives\"),"))
        assertTrue(fm.contains("enum class ExitClass { STRUCTURAL, INTEGRITY, TARGET, TIME, REGIME, OPERATIONAL, OTHER }"))
        assertTrue(fm.contains("data class LaneMandate("))
        assertTrue(fm.contains("data class PlanCard("))
        assertTrue(fm.contains("data class Verdict("))
        // The maths, each a sentence from the manual.
        assertTrue(fm.contains("fun allInCostPct(sizeUsd: Double, liquidityUsd: Double): Double {"))
        assertTrue(fm.contains("fun impactRoundTripPct(sizeUsd: Double, liquidityUsd: Double): Double {"))
        assertTrue(fm.contains("fun sizeFromStop(equitySol: Double, riskFraction: Double, lossFractionPct: Double): Double {"))
        assertTrue(fm.contains("fun expectancy(winRate: Double, avgNetWin: Double, avgNetLoss: Double): Double {"))
        assertTrue(fm.contains("fun profitFactor(sumNetWins: Double, sumNetLosses: Double): Double {"))
        assertTrue(fm.contains("fun rMultiple(realisedNetPnl: Double, plannedRisk: Double): Double ="))
        assertTrue(fm.contains("fun rewardToRisk(expectedGrossPct: Double, invalidationPct: Double, allInCostPct: Double): Double {"))
        assertTrue(fm.contains("fun regimeOf(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Regime {"))
        assertTrue(fm.contains("fun runUpPct(ts: TokenState): Double {"))
        assertTrue(fm.contains("fun triggerFor(setup: SetupFamily, ts: TokenState, candidate: CandidateDecision, regime: Regime): Pair<Boolean, String> {"))
        assertTrue(fm.contains("fun mandateFor(lane: String?): LaneMandate {"))
        assertTrue(fm.contains("fun cardFor("))
        assertTrue(fm.contains("fun evaluate(card: PlanCard): Verdict {"))
        assertTrue(fm.contains("fun decide("))
        assertTrue(fm.contains("fun probeSizeMultiplier(mint: String): Double {"))
        assertTrue(fm.contains("fun riskCapSol(lane: String?, paper: Boolean, equitySol: Double): Double {"))
        assertTrue(fm.contains("fun noteRiskCapApplied(lane: String?, requestedSol: Double, cappedSol: Double) {"))
        assertTrue(fm.contains("fun classifyExit(reason: String): ExitClass {"))
        assertTrue(fm.contains("fun noteExit(reason: String, paper: Boolean): ExitClass {"))
        assertTrue(fm.contains("fun doctrineForLlm(): String = DOCTRINE_7715"))
        assertTrue(fm.contains("fun withDoctrine7715(systemPrompt: String): String {"))
        assertTrue(fm.contains("fun statusLine(): String {"))
        assertTrue(fm.contains("data class FoundationPrior(val deltaPct: Double, val label: String)"))
        assertTrue(fm.contains("fun foundationPrior(card: PlanCard): FoundationPrior?"))
        val learned = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LearnedAdmissionInputs6909.kt").readText()
        assertTrue(learned.contains("foundationCandidate: com.lifecyclebot.data.CandidateDecision? = null"))
        assertTrue(learned.contains("foundationSizeSol: Double? = null"))
        assertTrue(learned.contains("FieldManual7715.foundationPrior(card)"))
        assertTrue(learned.contains("manualFoundation = manualFoundation7715"))
        assertTrue(learned.contains("FIELD_MANUAL_FOUNDATION_CACHE_HIT_7715"))
        assertTrue(learned.contains("FOUNDATION_STAMP_TTL_MS_7715 = 60_000L"))
        val oracle = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/PredictiveEntryOracle6915.kt").readText()
        assertTrue(oracle.contains("manualFoundation: FieldManual7715.FoundationPrior? = null"))
        assertTrue(oracle.contains("prior.label, prior.deltaPct.coerceIn(-4.0, 4.0)"))
        assertTrue(oracle.contains("SuperSsiFusion7632.fuse("))
        val botService = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(botService.contains("foundationCandidate = decision,"))
        assertTrue(botService.contains("foundationSizeSol = try {"))
        assertTrue(java.io.File("../../docs/EXPERT_CRYPTO_TRADER_CHEAT_SHEET.md").exists())
        // Thresholds named after the manual's sentences.
        assertTrue(fm.contains("const val QUOTE_MAX_AGE_MS_7715 = 180_000L"))
        assertTrue(fm.contains("const val MAX_IMPACT_ROUND_TRIP_PCT_7715 = 20.0"))
        assertTrue(fm.contains("const val MAX_COST_SHARE_OF_GROSS_7715 = 0.50"))
        assertTrue(fm.contains("const val MIN_R_PASS_7715 = 0.5"))
        assertTrue(fm.contains("const val MIN_R_FULL_7715 = 1.0"))
        assertTrue(fm.contains("const val LATE_RUN_UP_PCT_7715 = 60.0"))
        assertTrue(fm.contains("const val PROBE_SIZE_MULTIPLIER_7715 = 0.5"))
        assertTrue(fm.contains("const val BASE_ROUND_TRIP_COST_PCT_7715 = 1.5"))
        assertTrue(fm.contains("const val SLIPPAGE_ALLOWANCE_PCT_7715 = 1.0"))
        // Hard refusals are the same in both modes; evidence gaps are WAIT on
        // live and SMALL_PROBE on paper (paper explores, live concentrates).
        assertTrue(fm.contains("hard.isNotEmpty() -> Decision.PASS"))
        assertTrue(fm.contains("soft.isEmpty() -> Decision.ENTER"))
        assertTrue(fm.contains("card.paper -> Decision.SMALL_PROBE"))
        assertTrue(fm.contains("else -> Decision.WAIT"))
        assertTrue(fm.contains("if (!card.identityResolved) hard += "))
        assertTrue(fm.contains("if (card.rewardToRisk < MIN_R_PASS_7715) hard += "))
        // The live risk cap never undercuts the routable floor, and says so.
        assertTrue(fm.contains("FIELD_MANUAL_RISK_CAP_UNDER_ROUTABLE_FLOOR_7715"))
        // No inline usd / solUsd anywhere in the manual.
        assertFalse(fm.contains("/ solUsd"))

        // Seam 1: the gate, before any lane-specific gate, both modes.
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        // 7720: the whole block sits in a private helper; evaluate() keeps one call and no locals.
        // V5.0.7845: that one call is specialistAdvisoryBlock7845 — binding on trunk calls,
        // advisory (telemetry only) when a specialist owns the BUY.
        // V5.0.8244: on trunk calls the Field Manual is one council voice; its verdict is the refusal only when all three refuse.
        assertTrue(fdg.contains("val manual = fieldManualBlock7715(ts, candidate, specialistLane, laneName, paper, proposedSizeSol, mode)"))
        assertTrue(fdg.contains("com.lifecyclebot.engine.truth.FieldManual7715.decide(ts, candidate, lane, paper, proposedSizeSol)"))
        assertTrue(fdg.contains("if (!v.blocks) null else FinalDecision("))
        assertTrue(fdg.contains("blockReason = v.blockReason,"))
        val advisoryCall7845 = fdg.indexOf("\n        specialistAdvisoryBlock7845(\n")
        assertTrue(advisoryCall7845 > 0 && advisoryCall7845 < fdg.indexOf("val overlayLane = laneName"))
        assertTrue(advisoryCall7845 > fdg.indexOf("val laneName = canonicalPrimaryLane6658"))

        // Seam 2: the one sizing authority applies the risk cap and the probe multiplier as ceilings.
        val osr = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/OrderSizeResolver6441.kt").readText()
        assertTrue(osr.contains("FieldManual7715.riskCapSol(laneName, paperMode, authoritativeCash)"))
        // Superseded by 9320: common blank-mint shaping cannot erase this mint's first probe factor.
        assertTrue(osr.contains("if (mint.isNotBlank() && !mintShapingAlreadyApplied9320) FieldManual7715.probeSizeMultiplier(mint) else 1.0"))
        assertTrue(osr.contains("val cashClamped1 = (cashClamped0 * probeMult7715).coerceAtMost(manualCap7715)"))
        assertTrue(osr.contains("val cashClamped = cashClamped1"))
        assertTrue(osr.indexOf("val cashClamped = cashClamped1") < osr.indexOf("val laneClamped = cashClamped.coerceAtMost(laneRiskCapSol)"))

        // Seam 3: every sell request is classified by the exit discipline.
        val exec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(exec.contains("com.lifecyclebot.engine.truth.FieldManual7715.noteExit(reason, ts.position.isPaperPosition)"))
        assertTrue(exec.indexOf("FieldManual7715.noteExit(") > exec.indexOf("fun requestSell(ts: TokenState, reason: String, wallet: SolanaWallet?, walletSol: Double): SellResult {"))

        // Seam 4: every LLM call carries the doctrine first.
        val gem = java.io.File("src/main/kotlin/com/lifecyclebot/engine/GeminiCopilot.kt").readText()
        assertTrue(gem.contains("com.lifecyclebot.engine.truth.FieldManual7715.withDoctrine7715(systemPrompt)"))
        assertEquals(2, Regex("systemPrompt = doctrinePrompt7715\\(systemPrompt\\),").findAll(gem).count())

        // Report line and the verbatim manual in docs.
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.contains("Field manual (§7715):"))
        val doc = java.io.File("../../docs/FIELD_MANUAL.md").readText()
        assertTrue(doc.contains("The Crypto Trader"))
        assertTrue(doc.contains("Decision: ENTER / SMALL PROBE / WAIT / PASS"))
    }

    @Test
    fun V5_0_7717_startup_crash_guard_capacity_slots_and_the_manual_behind_active() {
        // 5.0.7715 crashed the app the instant the password was accepted; the
        // trace was never readable (ErrorLogger is asynchronous, the default
        // handler kills the process) and the emulator never reaches the path.
        // Operator on the 7697 slot ladder: "I don't want two slots ... the
        // bot to have the ability to trade as it likes but not spread cash
        // over 30 tokens."
        val guard = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/StartupCrashGuard7717.kt").readText()
        assertTrue(guard.contains("object StartupCrashGuard7717 {"))
        assertTrue(guard.contains("const val STARTUP_WINDOW_MS_7717 = 120_000L"))
        assertTrue(guard.contains("const val SUPPRESS_MS_7717 = 6L * 60L * 60_000L"))
        assertTrue(guard.contains("const val LAST_CRASH_FILE_7717 = \"last_crash_7717.txt\""))
        assertTrue(guard.contains("fun markProcessStart(ctx: Context, buildTag: String) {"))
        assertTrue(guard.contains("fun recordCrash(ctx: Context, thread: Thread, t: Throwable, buildTag: String) {"))
        // Synchronous: commit(), not apply(), and a file beside it.
        assertTrue(guard.contains("e.commit()"))
        assertFalse(guard.substringAfter("fun recordCrash(").substringBefore("private fun buildHead(").contains(".apply()"))
        assertTrue(guard.contains("fun manualSuppressed(): Boolean {"))
        assertTrue(guard.contains("fun lastCrashSummary(): String {"))
        assertTrue(guard.contains("fun uptimeMs(): Long"))
        assertTrue(guard.contains("fun statusLine(): String ="))

        // The app records first and loads first.
        val app = java.io.File("src/main/kotlin/com/lifecyclebot/AATEApp.kt").readText()
        assertTrue(app.contains("com.lifecyclebot.engine.truth.StartupCrashGuard7717.markProcessStart(this, com.lifecyclebot.BuildConfig.VERSION_NAME)"))
        val handler = app.substringAfter("Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->")
        assertTrue(handler.indexOf("StartupCrashGuard7717.recordCrash(") < handler.indexOf("ErrorLogger.crash("))

        // The report prints the last crash at the top.
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.indexOf("Last crash (§7717):") < phc.indexOf("Wallet adoption (§7706):"))
        assertTrue(phc.indexOf("Last crash (§7717):") > phc.indexOf("===== AATE Pipeline Health Snapshot ====="))

        // The manual is behind active(): a minute after start, never after a startup crash.
        val fm = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/FieldManual7715.kt").readText()
        assertTrue(fm.contains("const val ACTIVATION_DELAY_MS_7717 = 60_000L"))
        assertTrue(fm.contains("!StartupCrashGuard7717.manualSuppressed() && StartupCrashGuard7717.uptimeMs() >= ACTIVATION_DELAY_MS_7717"))
        assertTrue(fm.contains("if (mint.isBlank() || !active()) return 1.0"))
        assertTrue(fm.substringAfter("fun riskCapSol(").contains("if (!active()) return Double.POSITIVE_INFINITY"))
        assertTrue(fm.substringAfter("fun noteExit(").contains("if (!active()) return cls"))
        assertTrue(fm.substringAfter("fun withDoctrine7715(").contains("if (!active()) return systemPrompt"))
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("private fun fieldManualBlock7715("))
        assertTrue(fdg.contains("if (!com.lifecyclebot.engine.truth.FieldManual7715.active()) null else {"))

        // Slots reflect the operator's 20-position setting regardless of
        // balance; executable order sizing still applies route/capital limits.
        val doc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveConcentrationDoctrine7697.kt").readText()
        assertTrue(doc.contains("const val LIVE_SLOT_LIMIT_7728 = 20"))
        val slotsFn = doc.substringAfter("fun slots(tradeableSol: Double): Int {").substringBefore("fun share(")
        assertTrue(slotsFn.contains("LIVE_SLOT_LIMIT_7728"))
        assertFalse(slotsFn.contains("tradeableSol /"))
        assertEquals(20, com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.slots(0.01))
        assertEquals(20, com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.slots(100.0))
        val sizer = java.io.File("src/main/kotlin/com/lifecyclebot/v3/sizing/SmartSizerV3.kt").readText()
        assertTrue(sizer.contains("        const val LIVE_ROUTABLE_MIN_USD_7127 = 3.0")) // V5.0.7951 audit: $5 -> $3

        // Bot-sourced dust is adopted at the $2 floor so it is sold, not left squatting a slot.
        val rec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveCanonicalRecovery6686.kt").readText()
        assertTrue(rec.contains("private fun isBotSourcedRow7717(p: HostWalletTokenTracker.TrackedTokenPosition?): Boolean ="))
        // 7718 lowered the bot-holding floor to zero; the row test stands (7730 adds coverage attribution).
        assertTrue(rec.contains("val trackerSaysBot = isBotSignedRow7708(p) || isBotSourcedRow7717(p)"))
        assertTrue(rec.contains("return if (trackerSaysBot || coverageSaysBot7730) BOT_HOLDING_ADOPTION_FLOOR_USD_7718 else ADOPTION_MIN_VALUE_USD_7706"))
    }

    @Test
    fun V5_0_7718_nothing_the_bot_buys_is_ever_unmanaged() {
        // Operator: "also nothing the bot buys should ever be unmanaged. that
        // is a hard rule." Three enforcement points: the adoption bridge has
        // no value floor for bot holdings, buy admission kicks the bridge the
        // moment it sees one, and the report measures the rule every time.
        val rec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveCanonicalRecovery6686.kt").readText()
        assertTrue(rec.contains("private const val BOT_HOLDING_ADOPTION_FLOOR_USD_7718 = 0.0"))
        // V5.0.7730 — coverage-attributed holdings also count as the bot's.
        assertTrue(rec.contains("return if (trackerSaysBot || coverageSaysBot7730) BOT_HOLDING_ADOPTION_FLOOR_USD_7718 else ADOPTION_MIN_VALUE_USD_7706"))
        assertTrue(rec.contains("fun requestAdoptionAsync7718(mints: Collection<String>) {"))
        // 9466 records the actual per-mint return branch without changing the priced recovery inputs.
        assertTrue(rec.contains("val n = recoverWalletSnapshot(BotService.status, subset, holdingProofs8527, onOutcome9466)"))
        assertTrue("Restored bot holdings must use owner-and-freshness wallet proof", rec.contains("WalletAccountCache.evidence()?.takeIf {") && rec.contains("it.owner == ownerAtKick9466") && rec.contains("singleMintReads7962(eligible9466.filter"))
        assertTrue(rec.contains("healOwnerMatches9466(ownerAtKick9466, WalletManager.currentPubkey())"))
        assertTrue(rec.contains("private const val HEAL_KICK_MIN_INTERVAL_MS_7718 = 60_000L"))
        assertTrue(rec.contains("BOT_HOLDING_HEAL_KICKED_7718"))
        assertTrue(rec.contains("botHealKicks7718="))
        // External deposits keep the $5 floor: the rule is about what the bot bought.
        assertTrue(rec.contains("private const val ADOPTION_MIN_VALUE_USD_7706 = 5.0"))

        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/LiveBuyAdmissionGate.kt").readText()
        val assess = gate.substringAfter("fun assess(walletAddress: String): Decision {")
        assertTrue(assess.contains("com.lifecyclebot.engine.LiveCanonicalRecovery6686.requestAdoptionAsync7718(unmanaged)"))
        assertTrue(assess.indexOf("requestAdoptionAsync7718(unmanaged)") < assess.indexOf("\"UNMANAGED_BOT_WALLET_HOLDING\","))
        // The 7709 invariant itself is untouched.
        assertTrue(gate.contains("botSource && positive && p.mint in positiveWalletMints && !dustUnroutable7714"))
        assertTrue(gate.contains("walletRaw > canonicalRaw + java.math.BigInteger.ONE || positiveUiWithoutRaw"))

        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.contains("Bot-buy coverage (§7718):"))
        assertTrue(phc.contains("\"VIOLATION unmanagedBotMints=${'$'}{d7718.mints.size}"))
        assertTrue(phc.indexOf("Bot-buy coverage (§7718):") > phc.indexOf("Wallet adoption (§7706):"))

        val fm = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/FieldManual7715.kt").readText()
        assertTrue(fm.contains("Nothing the bot buys is ever unmanaged"))
    }

    @Test
    fun V5_0_7719_the_bot_learns_before_it_tightens_and_the_quote_host_stops_sleeping() {
        // Operator standard (5.0.7716): launch lanes start fluid at about score
        // 15 and $1,500 market cap; tightening after losses only once entry,
        // strategy and hold are proven poor on a real sample; otherwise pivot.
        // Plus two chokes found in the same snapshot: the quote host put to
        // sleep by the market sweep's token lists, and 461 smart-money buys
        // dropped because the copy engine did not know the insider list.

        // Streak shaping is evidence-gated and milder.
        val ea = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ExecutableEntryAuthority6450.kt").readText()
        assertTrue(ea.contains("const val STREAK_EVIDENCE_MIN_CLOSES_7719 = 10"))
        assertTrue(ea.contains("const val STREAK_SHAPE_ONE_7719 = 3"))
        assertTrue(ea.contains("const val STREAK_SHAPE_TWO_7719 = 5"))
        assertTrue(ea.contains("fun laneHasEvidence7719(lane: String): Boolean = try {"))
        assertTrue(ea.contains("STREAK_TIGHTEN_DEFERRED_NO_EVIDENCE_7719"))
        val delta = ea.substringAfter("fun scoreFloorDeltaFor6488(").substringBefore("fun sizeMultiplierFor6488(")
        assertTrue(delta.contains("!streakShapingActive7719(lane, mode) -> 0"))
        assertTrue(delta.contains("STREAK_SHAPE_TWO_7719 -> 10"))
        assertTrue(delta.contains("else -> 5"))
        assertFalse(delta.contains("-> 15"))
        val mult = ea.substringAfter("fun sizeMultiplierFor6488(").substringBefore("// Compatibility telemetry only")
        assertTrue(mult.contains("!streakShapingActive7719(lane, mode) -> 1.0"))
        assertTrue(mult.contains("STREAK_SHAPE_TWO_7719 -> 0.5"))
        assertTrue(mult.contains("else -> 0.75"))
        assertTrue(ea.contains("val streakPrior7181 = sizeMultiplierFor6488(lane, mode)"))
        assertTrue(ea.contains("laneHasEvidence7719(lane) // V5.0.7719"))

        // Pre-buy risk/reward is fluid for launch lanes: cold-start prior and $500 to the mature bars.
        val cs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CommonSenseTradePlaybook.kt").readText()
        assertTrue(cs.contains("val launchLane7719 = canon(lane).let {"))
        assertTrue(cs.contains("val coldScore7719 = try { ColdStartPriors.coldStartScoreFloor(canon(lane)).toDouble() } catch (_: Throwable) { 15.0 }"))
        assertTrue(cs.contains("fun fluid7719(bootstrap: Double, mature: Double): Double ="))
        assertTrue(cs.contains("tradeType == \"MOMENTUM_SCALP\" -> score >= fluid7719(coldScore7719, 58.0) && liq >= fluid7719(500.0, 1_500.0)"))
        assertTrue(cs.contains("else -> score >= fluid7719(coldScore7719, 42.0) && liq >= fluid7719(500.0, 1_000.0)"))
        assertTrue(cs.contains("COMMON_SENSE_PREBUY_FLUID_LAUNCH_FLOOR_7719"))
        // The absolute sellability floor stays.
        assertTrue(cs.contains("!liquidityKnown || liq < 500.0 -> false"))

        // MOONSHOT's floor: $1,500 at cold start, the 7337 $10k when mature; the fresh-launch admission reads the same number.
        val m = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        assertTrue(m.contains("const val MIN_MARKET_CAP_BOOTSTRAP_USD_7719 = 1_500.0"))
        assertTrue(m.contains("fun minMarketCapUsdFluid7719(): Double {"))
        assertTrue(m.contains("const val MIN_MARKET_CAP_USD = 10_000.0"))
        val a = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/MoonshotFreshLaunchAdmission7044.kt").readText()
        assertTrue(a.contains("if (mcap < com.lifecyclebot.v3.scoring.MoonshotTraderAI.minMarketCapUsdFluid7719()) return no(\"MCAP_BELOW_FLOOR\")"))
        val sc = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ShitCoinTraderAI.kt").readText()
        assertTrue(sc.contains("private const val SC_SCORE_BOOTSTRAP = 15"))

        // The host circuit cools down per host AND provider label, so token lists cannot sleep the quote path.
        val hc = java.io.File("src/main/kotlin/com/lifecyclebot/network/HostCircuitInterceptor.kt").readText()
        assertTrue(hc.contains("val stateKey7719 = if (provider.isNotBlank()) \"${'$'}host|${'$'}provider\" else host"))
        assertTrue(hc.contains("val state = states.getOrPut(stateKey7719) { HostState() }"))
        assertFalse(hc.contains("states.getOrPut(host) { HostState() }"))
        val ms = java.io.File("src/main/kotlin/com/lifecyclebot/engine/market/MarketSweep7297.kt").readText()
        assertTrue(ms.contains("private const val LITE_TOKENS_DEAD_MS_7719 = 30L * 60_000L"))
        assertTrue(ms.contains("if (fail == \"HTTP_401\" || fail == \"HTTP_403\" || fail == \"HTTP_404\" || fail == \"LOCAL_CIRCUIT\") {"))
        assertTrue(ms.contains("MARKET_SWEEP_LITE_TOKENS_DEAD_LATCHED_7719"))

        // A watched insider wallet is a tracked copy wallet.
        val ct = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CopyTradeEngine.kt").readText()
        assertTrue(ct.contains("val tracked = (wallets[buyerWallet] ?: insiderAsCopyWallet7719(buyerWallet)?.also {"))
        assertTrue(ct.contains("})?.let(::performanceWallet9311)"))
        assertTrue(ct.contains("private fun insiderAsCopyWallet7719(address: String): CopyWallet? = try {"))
        assertTrue(ct.contains("com.lifecyclebot.perps.InsiderWalletTracker.getActiveWallets()"))

        // Exercise the real callback: insider promotion still works, while current-mode outcomes retain their veto.
        val insider = "InsiderPromotion9313AAAAAAAAAAAAAAAAA"
        val mint = "InsiderMint9313AAAAAAAAAAAAAAAAAAAAAA"
        val emitted = mutableListOf<String>()
        val outcomes = CopyPreferences9311()
        var paper = false
        val copy = CopyTradeEngine(CopyContext9311(), { m, wallet, _, _ ->
            assertEquals(insider, wallet)
            emitted.add(m)
            SmartMoneyBridgeHealth7422.Disposition.CANDIDATE_CREATED
        }, {}, { paper }, outcomes.prefs)
        com.lifecyclebot.perps.InsiderWalletTracker.addCustomWallet(insider, "9313 insider")
        try {
            assertFalse(copy.getWallets().any { it.address == insider })
            copy.onSwapDetected(mint, insider, 0.1, true)
            assertEquals(listOf(mint), emitted)
            assertEquals("INSIDER:9313 insider", copy.getWallets().single { it.address == insider }.label)
            repeat(10) { n ->
                assertEquals(CopyOutcomeLedger9311.Result.APPLIED, copy.recordCanonicalResult9311(
                    "LIVE:insider-9313:$n", CopyEntryEvidence9311(insider, mint, 1_000L, n + 1L, 1L, "LIVE", n + 1L), -0.01))
            }
            assertTrue(copy.getWallets().single { it.address == insider }.isPaused)
            copy.onSwapDetected(mint + "LiveNext", insider, 0.1, true)
            assertEquals("promotion cannot bypass the LIVE performance pause", listOf(mint), emitted)
            paper = true
            copy.onSwapDetected(mint + "PaperNext", insider, 0.1, true)
            assertEquals("LIVE losses do not become PAPER losses", listOf(mint, mint + "PaperNext"), emitted)
        } finally {
            com.lifecyclebot.perps.InsiderWalletTracker.removeWallet(insider)
        }

        // Crash-loop safe mode: "it runs but I can't get past the login screen. I can't get logs."
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/StartupCrashGuard7717.kt").readText()
        assertTrue(g.contains("const val CRASH_LOOP_WINDOW_MS_7719 = 15L * 60_000L"))
        assertTrue(g.contains("fun inCrashLoop(): Boolean ="))
        assertTrue(g.contains("fun crashForDisplay(): String? {"))
        assertTrue(g.contains("fun fullCrashText(ctx: Context): String = try {"))
        assertTrue(g.contains("startupCrashStreak = streak"))
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertEquals(2, Regex("AUTO_START_REFUSED_CRASH_LOOP_7719\", \"source=").findAll(bs).count())
        assertTrue(bs.contains("if (!userRequested && try { com.lifecyclebot.engine.truth.StartupCrashGuard7717.inCrashLoop() }"))
        val app = java.io.File("src/main/kotlin/com/lifecyclebot/AATEApp.kt").readText()
        assertTrue(app.contains("if (!crashLoop7719) try { scheduleServiceRestart(force = true) } catch (_: Throwable) {}"))
        val sec = java.io.File("src/main/kotlin/com/lifecyclebot/ui/SecurityActivity.kt").readText()
        assertTrue(sec.contains("private fun showLastCrash7719() {"))
        assertTrue(sec.indexOf("showLastCrash7719()") < sec.indexOf("private fun showLastCrash7719()"))
        assertTrue(sec.contains("android.content.ClipData.newPlainText(\"AATE crash\", full)"))
    }

    @Test
    fun V5_0_7720_the_field_manual_leaves_no_footprint_inside_the_giant_evaluate() {
        // 5.0.7715 crashed the app the instant the PIN was accepted; 7716 (a
        // clean revert) worked; 7717/7718 crashed again. The only part of the
        // 7715 diff touching a method with a known ART verifier limit was
        // FinalDecisionGate.evaluate(): two new locals and a FinalDecision(...)
        // block. The repo had met this three times (7415, 7417, 7629). Measured
        // declarations in evaluate(): 503 after 7417, 514 in 7716, 516 in 7715.
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        val evalStart = fdg.indexOf("    fun evaluate(\n        ts: TokenState,")
        assertTrue(evalStart > 0)
        val body = fdg.substring(evalStart)
        val code = body.lines().filter { !it.trim().startsWith("//") }.joinToString("\n")
        // One call, no locals, no construction, inside evaluate(). V5.0.7845: that call is
        // specialistAdvisoryBlock7845, which wraps fieldManualBlock7715 outside evaluate().
        assertTrue(code.contains("        specialistAdvisoryBlock7845(\n            ts, candidate, specialistLane, laneName, laneScore, config.paperMode, proposedSizeSol, mode,\n            candidateVersion7623, floorLane7266, candidateAdmission8136,\n        )?.let { return it }"))
        assertFalse(code.contains("fieldManualBlock7715("))
        assertFalse(code.contains("val manualLane7715"))
        assertFalse(code.contains("val manual7715"))
        assertFalse(code.contains("manual7715.blocks"))
        assertFalse(code.contains("\"field_manual_7715\","))
        // The helper builds the whole blocked verdict and sits before evaluate().
        val helperAt = fdg.indexOf("private fun fieldManualBlock7715(")
        assertTrue(helperAt in 1 until evalStart)
        val helper = fdg.substring(helperAt, evalStart)
        assertTrue(helper.contains("): FinalDecision? = try {"))
        assertTrue(helper.contains("if (!v.blocks) null else FinalDecision("))
        assertTrue(helper.contains("\"field_manual_7715\","))
        assertTrue(helper.contains("blockReason = v.blockReason,"))
        // The budget is a required build step, not a diagnostic test.
        val scan = java.io.File("../ci/fdg_evaluate_budget_scan.py").readText()
        val declarationBudget = Regex("""(?m)^MAX_DECLARATIONS\s*=\s*(\d+)\s*$""")
            .find(scan)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        assertTrue("The required FDG budget must stay positive and at or below the 9505 extraction ceiling",
            declarationBudget in 1..391)
        assertTrue(scan.contains("MAX_FINAL_DECISION_RETURNS = 11"))
        val wf = java.io.File("../../.github/workflows/build.yml").readText()
        assertTrue(wf.contains("run: python3 ci/fdg_evaluate_budget_scan.py"))
        assertTrue(wf.indexOf("fdg_evaluate_budget_scan.py") < wf.indexOf("name: Build Release APK"))
    }

    @Test
    fun V5_0_7721_quote_4xx_is_not_an_outage_and_an_old_builds_crash_does_not_gag_a_new_one() {
        // 5.0.7720 snapshot: live preflight JUPITER_QUOTE PASS at transport=73%
        // while the Executor's provider-degraded block computed 35% (it counted
        // 58 candidate 4xx as outages) and refused all 34 live buys
        // (PROVIDER_DEGRADED_BUY_BLOCK_6264=49). Same snapshot: the Field
        // Manual sat suppressed for 313 more minutes because 5.0.7718 had
        // crashed, on a build that no longer carried the cause.
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val block = ex.substringAfter("val jupQSr = apiHealth[\"jupiter_quote\"]?.let { s ->").substringBefore("} ?: 1.0")
        assertTrue(block.contains("val transportTotal = s.successes.get() + s.failures5xx.get() + s.networkErrors.get()"))
        assertFalse(block.contains("s.failures4xx.get()"))
        assertTrue(ex.contains("if (dexSr < 0.70 && jupQSr < 0.60) {"))
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/StartupCrashGuard7717.kt").readText()
        assertTrue(g.contains("if (suppressUntilMs > processStartMs && lastCrashBuild.isNotBlank() && lastCrashBuild != buildTag) {"))
        assertTrue(g.contains("STARTUP_CRASH_GUARD_LIFTED_NEW_BUILD_7721"))
        assertTrue(g.indexOf("thisBuild = buildTag") < g.indexOf("STARTUP_CRASH_GUARD_LIFTED_NEW_BUILD_7721"))

        // Same snapshot: two adopted rows at -0.6% / -1.3% read -54% / -60% through
        // the 7393 fill-basis swap (inferred cost, not a receipt) and fired 486
        // catastrophic exits in five minutes. Adopted rows keep their stamp.
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("val basisPx7393 = if (fillDisagrees7393 && !adoptedRow7721) {"))
        assertTrue(bs.contains("LIVE_EXIT_BASIS_STAMP_KEPT_ADOPTED_ROW_7721"))
        assertTrue(bs.contains("src7721.contains(\"HOST_TRACKER_SIGNED_BUY_7708\")"))
    }

    @Test
    fun V5_0_7722_learning_chokes_a_streak_needs_evidence_every_lane_explores_and_an_inferred_basis_does_not_teach() {
        // 5.0.7720 snapshot, 478 s: every MOONSHOT request sized at exactly half
        // (req=0.05972 final=0.02986 reason=OK) on a lane with 8 lifetime closes —
        // ColdStreakDamper read a persisted 6..9 loss streak and halved without
        // the 10-close evidence bar 7719 set for streak shaping.
        val csd = java.io.File("src/main/kotlin/com/lifecyclebot/engine/runtime/ColdStreakDamper.kt").readText()
        val damp = csd.substringAfter("fun sizeMultiplier(lane: String, isPaper: Boolean): Double {").substringBefore("val mult = when {")
        assertTrue(damp.contains("ExecutableEntryAuthority6450.laneHasEvidence7719(lane)"))
        assertTrue(damp.contains("COLD_STREAK_DAMP_DEFERRED_NO_EVIDENCE_7722"))
        assertTrue(damp.indexOf("COLD_STREAK_NOT_DAMPED_POSITIVE_EV_7331") < damp.indexOf("COLD_STREAK_DAMP_DEFERRED_NO_EVIDENCE_7722"))
        assertTrue(csd.contains("COLD_STREAK_NOT_DAMPED_POSITIVE_EV_7331"))

        // Same snapshot: CANONICAL_V3_SCORE_FLOOR_7243=622 while TREASURY carried
        // laneScore=70 against floor=16.4 — the single global exploration slot was
        // held by the open MOONSHOT/EXPRESS probes. Every lane now has its own
        // slot; the runner rule (7323) and the pure global predicate are unchanged.
        val lsa = com.lifecyclebot.engine.truth.LaneScoreAdmission7308
        assertTrue(lsa.laneSlotFree7722("TREASURY", 0, 0L, 1_000_000L))
        assertFalse(lsa.laneSlotFree7722("TREASURY", 1, 0L, 1_000_000L))
        assertFalse(lsa.laneSlotFree7722("TREASURY", 0, 900_000L, 1_000_000L))
        assertTrue(lsa.laneSlotFree7722("TREASURY", 0, 700_000L, 1_000_000L))
        assertFalse(lsa.runnerSlotFree("QUALITY", 0, 0L, 1_000_000L))
        assertTrue(lsa.explorationSlotFree(0, 0L, 1_000_000L))
        val lsaSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneScoreAdmission7308.kt").readText()
        val now = lsaSrc.substringAfter("fun runnerSlotFreeNow(").substringBefore("fun explorationSlotFreeNow(")
        assertTrue(now.contains("if (runnerFree) return true"))
        assertTrue(now.contains("!com.lifecyclebot.engine.RunnerExitProfile7277.isRunnerLane(l) && laneSlotFree7722(l, open, lastAt, nowMs)"))
        assertTrue(now.contains("LANE_EXPLORATION_LANE_SLOT_7722_"))
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("LaneScoreAdmission7308.runnerSlotFreeNow(floorLane7266)"))

        // Same snapshot: an adopted CRYPTO_SPOT row (HOST_TRACKER_SIGNED, entry=183.80
        // cost=0.0984 qty=0.02906) sold at TICK_CATASTROPHIC_CONFIRMED_-54PCT and
        // booked -0.055 SOL into canonical performance. A close on an inferred
        // basis stays on the bus for the audit and is excluded from every learner.
        val bus = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalTradeFinalizedBus6450.kt").readText()
        // V5.0.7807 — the inferred-basis read is one helper shared with the learners.
        assertTrue(bus.contains("internal fun learningUncleanReason7807(positionId: String, mint: String): String? = try {"))
        assertTrue(bus.contains("val inferredBasis7722: String? = learningUncleanReason7807(event.positionId, event.mint)"))
        assertTrue(bus.contains("val src7722 = pos7776?.entryPriceSource?.uppercase() ?: \"\""))
        assertTrue(bus.contains("learningEligible = learningEligibility6519.eligible && economicInvalid6495 == null && inferredBasis7722 == null,"))
        assertTrue(bus.contains("\"INFERRED_BASIS_7722:\$inferredBasis7722\""))
        assertTrue(bus.contains("if (economicInvalid6495 == null && inferredBasis7722 != null) {"))
        assertTrue(bus.contains("FINALIZED_BUS_PUBLISHED_EXCLUDED_INFERRED_BASIS_7722"))
        val inferredAt7807 = bus.indexOf("val inferredBasis7722: String? = learningUncleanReason7807(")
        assertTrue(inferredAt7807 > 0 && inferredAt7807 < bus.indexOf("val env = CanonicalFinalizedTradeBus6464.Envelope("))
        for (k in listOf("OBSERVED_MARK_ADOPTION_7706", "HOST_TRACKER_SIGNED_BUY_7708", "BASIS_UNKNOWN", "RECOVERY_6686")) {
            assertTrue(k, bus.contains("src7722.contains(\"$k\")"))
        }
        // V5.0.7730 — the two version files agree and carry a release tag; the
        // exact build moves every ship and is not this test's subject.
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7723_the_autonomous_stack_closes_its_loops_and_paper_proof_does_not_sell_live() {
        // Code trace of the 5.0.7720 autonomous stack (promotions=0, liveBarCleared=0,
        // updates=6 of 11 outcomes, strategies=36/36 archived=0 maxGen=2).

        // (1) LabPromotedFeed.shouldExitByPromotedRule read PROMOTED alone (8 paper
        // trades) and could FLAT_EXIT a live MOONSHOT position; the 7106 live bar
        // guarded the entry nudge only. On live only a bar-clearing strategy may.
        val feed = java.io.File("src/main/kotlin/com/lifecyclebot/engine/lab/LabPromotedFeed.kt").readText()
        assertTrue(feed.contains("fun shouldExitByPromotedRule(asset: LabAssetClass, pnlPct: Double, holdMinutes: Long, live: Boolean = false): Boolean {"))
        val exitRule = feed.substringAfter("fun shouldExitByPromotedRule(").substringBefore("fun summary()")
        assertTrue(exitRule.contains("val refusal = try { liveNudgeRefusal7106(s.id, 0.0) } catch (_: Throwable) { \"UNAVAILABLE\" }"))
        assertTrue(exitRule.contains("LAB_EXIT_RULE_LIVE_BAR_REFUSED_7723"))
        assertTrue(exitRule.indexOf("if (!live) true else {") < exitRule.indexOf("if (promoted.isEmpty()) return false"))
        val moon = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/MoonshotTraderAI.kt").readText()
        assertTrue(moon.contains("live = !pos.isPaperMode,\n                ) && !liveFlatExitSuppressed7695(pos, holdMinutes, pnlPct, \"LAB_PROMOTED_RULE\")"))

        // (2) AutonomousMetaPolicy stamped by mint only; FDG stamps once per lane it
        // evaluates, so the executing lane's stamp was overwritten. Per-lane stamp,
        // credited by the closing lane.
        val amp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/AutonomousMetaPolicy.kt").readText()
        assertTrue(amp.contains("fun recordOutcome(mint: String, pnlPct: Double, lane: String? = null, mode: String? = null) {"))
        assertTrue(amp.contains("pending[laneStampKey7723(mint, lane, mode7725)] = key7723"))
        assertTrue(amp.contains("val key = laneKey7723 ?: mintKey7723 ?: run {"))
        assertTrue(amp.contains("AUTONOMOUS_META_CROSS_MODE_OUTCOME_REFUSED_7725"))
        assertTrue(amp.contains("AUTONOMOUS_META_CREDIT_LANE_STAMP_7723"))
        assertTrue(amp.contains("AUTONOMOUS_META_PENDING_PRUNED_7723"))
        val envSrc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/AateDecisionEnvelope6512.kt").readText()
        assertTrue(envSrc.contains("AutonomousMetaPolicy.recordOutcome(env.mint, env.realizedReturnPct, env.lane, env.mode)"))
        assertFalse(java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText().contains("AutonomousMetaPolicy.recordOutcome("))
        val mp = com.lifecyclebot.engine.AutonomousMetaPolicy
        assertEquals(mp.contextKey("MOONSHOT", 57, "NORMAL", "LIVE"), mp.contextKey("MOONSHOT", 57, "NORMAL", "LIVE"))
        assertFalse(mp.contextKey("MOONSHOT", 57, "NORMAL", "LIVE") == mp.contextKey("MOONSHOT", 57, "NORMAL", "PAPER"))
        val sourceScorecard = java.io.File("src/main/kotlin/com/lifecyclebot/engine/SourceFamilyOpportunityScorecard.kt").readText()
        assertTrue(sourceScorecard.contains("key.split(',', '+', '|')"))
        assertTrue(sourceScorecard.contains(".put(\"live\", exportStats7403(liveStats7403))"))
        assertTrue(sourceScorecard.contains(".put(\"paper\", exportStats7403(paperStats7403))"))
        assertTrue(sourceScorecard.contains("restore(liveStats7403, o.optJSONArray(\"live\"))"))
        assertTrue(sourceScorecard.contains("if (!trade.side.equals(\"SELL\", true)) return"))

        // (3) The Lab froze at MAX_LIVE_STRATEGIES: creation skipped at cap and the
        // only cull needed 30 trades on one strategy. A slot is freed (idle 24 h,
        // else worst loser with a paper-promotion sample) before each creation.
        val lab = java.io.File("src/main/kotlin/com/lifecyclebot/engine/lab/LlmLabEngine.kt").readText()
        assertTrue(lab.contains("if (LlmLabStore.activeStrategies().size >= MAX_LIVE_STRATEGIES) retireForSlot7723()"))
        assertTrue(lab.indexOf("retireForSlot7723()") < lab.indexOf("LAB_CREATION_SKIPPED_AT_CAP_7104"))
        assertTrue(lab.contains("private fun retireForSlot7723() {"))
        assertTrue(lab.contains("private const val IDLE_RETIRE_MS_7723 = 24L * 60L * 60_000L"))
        assertTrue(lab.contains("val active = LlmLabStore.allStrategies().filter { it.status == LabStrategyStatus.ACTIVE }"))
        assertTrue(lab.contains("LAB_SLOT_FREED_7723"))
        assertTrue(lab.contains("LAB_SLOT_NOT_FREED_NO_CANDIDATE_7723"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7730_a_stop_that_waits_for_proof_is_not_a_stop_and_every_lane_settles_in_live() {
        // 5.0.7729 snapshot (2292 s): an adopted WALLET_RECOVERED row fired 49
        // catastrophic triggers and sold once at -75% (-0.124 SOL) because every
        // live token read was indeterminate. The last COMPLETE wallet snapshot is
        // sell authority for an EMERGENCY exit (10 min, same as the TX_PARSE window).
        val auth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        assertTrue(auth.contains("WALLET_SNAPSHOT_EMERGENCY_7730"))
        assertTrue(auth.contains("private const val EMERGENCY_WALLET_SNAPSHOT_MS_7730 = 10 * 60_000L"))
        assertTrue(auth.contains("fun emergencyWalletSnapshotBalance7730(mint: String, reason: String): Resolution.Confirmed? {"))
        val helper = auth.substringAfter("fun emergencyWalletSnapshotBalance7730(").substringBefore("private data class ProofReadyEntry(")
        assertTrue(helper.contains("if (mint.isBlank() || !isEmergencyExitReason(reason)) return null"))
        assertTrue(helper.contains("WalletSnapshotCompleteness7140.isLastPartial()"))
        assertTrue(helper.contains("WalletAccountCache.snapshot(ttlMs = EMERGENCY_WALLET_SNAPSHOT_MS_7730)"))
        assertTrue(helper.contains("if (amount.raw <= SELL_DUST_RAW) return null"))
        assertTrue(helper.contains("EMERGENCY_SELL_FROM_WALLET_SNAPSHOT_7730"))
        val exitFn = auth.substringAfter("fun resolveForExit(mint: String, wallet: SolanaWallet?, reason: String): Resolution {").substringBefore("val maxAgeMs = when {")
        assertTrue(exitFn.indexOf("consumeProofReady(mint)?.let { return it }") < exitFn.indexOf("emergencyWalletSnapshotBalance7730(mint, reason)?.let { return it }"))
        assertTrue(auth.contains("Source.WALLET_SNAPSHOT_EMERGENCY_7730 -> BalanceSource.WALLET_SCAN_CONFIRMED"))
        assertTrue(com.lifecyclebot.engine.sell.SellAmountAuthority.isEmergencyExitReason("RAPID_CATASTROPHE_STOP"))
        assertTrue(com.lifecyclebot.engine.sell.SellAmountAuthority.isEmergencyExitReason("TICK_CATASTROPHIC_CONFIRMED_-74PCT"))
        assertFalse(com.lifecyclebot.engine.sell.SellAmountAuthority.isEmergencyExitReason("TICK_PROFIT_LOCK_peak4_now2"))
        assertTrue(com.lifecyclebot.engine.sell.SellAmountAuthority.emergencyWalletSnapshotBalance7730("mint", "TICK_PROFIT_LOCK_peak4_now2") == null)

        // Same snapshot: 7Vertk bought 14:14:52 (TREASURY, $1.67M mcap) and
        // STRICT_SL_-5 sold it at 14:15:08. Every lane now settles in live as in paper.
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("val liveSettleAllLanes7730 = !isPaperRT()"))
        assertTrue(ex.contains("if (!isPaperRT() && !runnerLiveSettle7366 && !liveSettleAllLanes7730) return@run false"))
        assertTrue(ex.contains("LIVE_SETTLE_IN_NON_RUNNER_LANE_7730"))
        assertTrue(ex.contains("val settleInMs = maxOf((settleInMinutes * 60_000.0).toLong(), 30_000L)"))

        // Same snapshot: Bot-buy coverage VIOLATION (EkDGB5fb, wdysfTqU), 233 x
        // LIVE_WALLET_HOLDING_BELOW_ROUTABLE_NOT_ADOPTED_7706 at minUsd=5. The
        // guard's attribution travels with the heal kick; the floor honours it.
        val rec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveCanonicalRecovery6686.kt").readText()
        assertTrue(rec.contains("fun adoptionFloorUsd7708(mint: String): Double {"))
        assertTrue(rec.contains("private const val BOT_ATTRIBUTION_TTL_MS_7730 = 6L * 60L * 60_000L"))
        assertTrue(rec.contains("mints.forEach { m -> if (m.isNotBlank()) botAttributedAt7730[m] = now }"))
        assertTrue(rec.contains("return if (trackerSaysBot || coverageSaysBot7730) BOT_HOLDING_ADOPTION_FLOOR_USD_7718 else ADOPTION_MIN_VALUE_USD_7706"))
        assertTrue(rec.contains("BOT_HOLDING_ADOPTION_FLOOR_BY_COVERAGE_ATTRIBUTION_7730"))
        val healStart = rec.indexOf("fun requestAdoptionAsync7718(")
        assertTrue("the heal entry owner remains present", healStart >= 0)
        val healEnd = rec.indexOf("\n    }", healStart)
        assertTrue("the heal entry owner has a bounded body", healEnd > healStart)
        val healKick = rec.substring(healStart, healEnd)
        val attributionAt = healKick.indexOf("botAttributedAt7730[m] = now")
        val reservationAt = healKick.indexOf("val reservation9466 = reserveHealTargets9466(mints, healKickedAt7718, now, HEAL_KICK_MIN_INTERVAL_MS_7718)")
        val dueAt = healKick.indexOf("val due = reservation9466.due")
        val dispatchAt = healKick.indexOf("kotlinx.coroutines.GlobalScope.launch(")
        assertTrue("coverage attribution remains present", attributionAt >= 0)
        assertTrue("coverage attribution precedes atomic heal reservation", reservationAt > attributionAt)
        assertTrue("heal targets come from the atomic reservation", dueAt > reservationAt)
        assertTrue("the reserved targets precede asynchronous recovery", dispatchAt > dueAt)

        // Same snapshot: FIELD_MANUAL_WAIT_7715:quote=186 on marks the canonical
        // registry had stamped. Freshness falls back to the canonical mark.
        val fm = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/FieldManual7715.kt").readText()
        // V5.0.7837 — one resolver (token state, canonical mark for the same price, revalidation).
        assertTrue(fm.contains("internal fun quoteAgeMs7837(ts: TokenState, nowMs: Long): Long {"))
        assertTrue(fm.contains("val mark = CanonicalPriceMarkRegistry6522.get(ts.mint)"))
        assertTrue(fm.contains("val quoteAge7809 = quoteAgeMs7837(ts, nowMs)"))
        assertTrue(fm.contains("if (card.quoteAgeMs < 0L) soft += \"quote freshness unknown\""))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7731_the_sample_is_the_edge_every_verdict_is_labelled_and_one_ladder_reads_it() {
        // 5.0.7729: 11-23 live closes per session feeding 19 learners with 8-60
        // sample bars; 36,000 candidate offers seen and discarded. Every FDG
        // verdict is now followed for its 15/60/240-minute net forward return,
        // per cell (source | lane | mcap band | age band), persisted.
        val L = com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
        assertEquals("PUMP_FUN_NEW", L.sourceFamily("SCANNER_DIRECT_PUMP_FUN_NEW,REGISTRY_DUPLICATE_HYDRATE"))
        assertEquals("PUMP_PORTAL_WS", L.sourceFamily("PUMP_PORTAL_WS,PUMP_PORTAL"))
        assertEquals("UNKNOWN", L.sourceFamily(""))
        assertEquals("MC_LT10K", L.mcapBand(3_400.0))
        assertEquals("MC_10K_100K", L.mcapBand(58_000.0))
        assertEquals("MC_100K_1M", L.mcapBand(205_000.0))
        assertEquals("MC_GT1M", L.mcapBand(1_141_580.0))
        assertEquals("MC_UNKNOWN", L.mcapBand(0.0))
        assertEquals("AGE_LT15M", L.ageBand(60_000L))
        assertEquals("AGE_15M_2H", L.ageBand(30L * 60_000L))
        assertEquals("AGE_UNKNOWN", L.ageBand(-1L))
        assertEquals("PUMP_PORTAL_WS|MOONSHOT|MC_LT10K|AGE_LT15M", L.cellKey("PUMP_PORTAL_WS,PUMP_PORTAL", "moonshot", 3_400.0, 60_000L))
        // Net return: +10% gross less a 2.5% cost is +7.5%.
        assertEquals(7.5, L.netPct(1.0, 1.10, 2.5), 1e-9)
        assertEquals(100, com.lifecyclebot.engine.truth.CellProofLadder7731.PROOF_MIN_N_7731)

        // The ladder (pure): nothing below a hundred labels; negative only with
        // the mean a standard error under -2% and under half winners; a cell
        // that mostly lost its mark is unproven whatever its mean says.
        val P = com.lifecyclebot.engine.truth.CellProofLadder7731
        val UNPROVEN = com.lifecyclebot.engine.truth.CellProofLadder7731.Tier.UNPROVEN
        val NEGATIVE = com.lifecyclebot.engine.truth.CellProofLadder7731.Tier.NEGATIVE
        val POSITIVE = com.lifecyclebot.engine.truth.CellProofLadder7731.Tier.POSITIVE
        fun stat(n: Int, mean: Double, wr: Double, se: Double, lost: Int) =
            com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.CellStat("c", n, mean, wr, 0.0, se, lost)
        assertEquals(UNPROVEN, P.tierFor(null))
        assertEquals(UNPROVEN, P.tierFor(stat(99, -40.0, 0.1, 1.0, 0)))
        assertEquals(NEGATIVE, P.tierFor(stat(100, -40.0, 0.1, 1.0, 0)))
        assertEquals(UNPROVEN, P.tierFor(stat(100, -2.5, 0.1, 1.0, 0)))
        assertEquals(UNPROVEN, P.tierFor(stat(100, -40.0, 0.6, 1.0, 0)))
        // V5.0.7753 — mostly-lost marks no longer make a cell unjudgeable: it is NEGATIVE
        // when it stays negative with every lost mark booked flat less cost.
        assertEquals(NEGATIVE, P.tierFor(stat(100, -40.0, 0.1, 1.0, 120)))
        assertEquals(POSITIVE, P.tierFor(stat(100, 7.3, 0.4, 1.0, 10)))
        assertEquals(UNPROVEN, P.tierFor(stat(100, 1.5, 0.4, 1.0, 0)))

        // Wiring: every distinct verdict in recordFdg is observed; the loop ticks
        // the labeler on the same price closure as the lane shadow proof; the
        // table is attached with the other proofs and persisted on stop.
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        val rec = gate.substringAfter("fun recordFdg(").substringBefore("val tokenRouteUpper = tokenMapRouteStatus.uppercase()")
        assertTrue(rec.contains("ForwardReturnLabeler7731.observe("))
        assertTrue(rec.contains("mint, lane, canExecute && hardNoReasons.isEmpty(), reason ?: preFdgVerdict,"))
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("ForwardReturnLabeler7731.tick({ m ->"))
        assertTrue(bs.contains("ForwardReturnLabeler7731.attach(applicationContext)"))
        assertTrue(bs.contains("ForwardReturnLabeler7731.persistNow7731()"))
        assertTrue(bs.indexOf("LaneShadowProof7307.tick({ m ->") < bs.indexOf("ForwardReturnLabeler7731.tick({ m ->"))

        // FDG: the ladder's refusal is built outside evaluate() (7720 budget) and
        // runs right after the Field Manual; paper is never refused.
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("private fun cellProofBlock7731("))
        assertTrue(fdg.contains("cellProofBlock7731(ts, candidate, specialistLane, laneName, config.paperMode, mode, candidateAdmission8136)?.let { return it }"))
        // V5.0.7845 — the Field Manual runs inside specialistAdvisoryBlock7845, called just before.
        val advisoryAt7845 = fdg.indexOf("\n        specialistAdvisoryBlock7845(\n")
        assertTrue(advisoryAt7845 > 0 && advisoryAt7845 <
            fdg.indexOf("cellProofBlock7731(ts, candidate, specialistLane, laneName, config.paperMode, mode, candidateAdmission8136)?.let { return it }"))
        assertTrue(fdg.indexOf("private fun cellProofBlock7731(") < fdg.indexOf("fun evaluate("))
        val ladder = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CellProofLadder7731.kt").readText()
        assertTrue(ladder.contains("if (paper) return null"))
        assertTrue(ladder.contains("CELL_PROOF_NEGATIVE_7731"))

        // COPY / NETWORK proof accepts labeled evidence (its own tally, own bar).
        val sp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/SignalSourceProof7291.kt").readText()
        assertTrue(sp.contains("fun onForwardLabel7731(mint: String, netReturnFraction: Double, nowMs: Long = System.currentTimeMillis()) {"))
        assertTrue(sp.contains("private const val MIN_LABELS_7731 = 50"))
        // V5.0.7962 — labels feed economic value / live eligibility; isProven is settled closes only.
        assertTrue(sp.contains("if (labeledProves7731(l.n, l.mean(), l.pf()) || liveEligible7962(source)) return 1.0"))
        assertTrue(com.lifecyclebot.engine.truth.SignalSourceProof7291.labeledProves7731(50, 0.02, 1.3))
        assertFalse(com.lifecyclebot.engine.truth.SignalSourceProof7291.labeledProves7731(49, 0.02, 1.3))
        assertFalse(com.lifecyclebot.engine.truth.SignalSourceProof7291.labeledProves7731(50, -0.01, 1.3))
        assertFalse(com.lifecyclebot.engine.truth.SignalSourceProof7291.labeledProves7731(50, 0.02, 1.1))
        val labeler = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(labeler.contains("SignalSourceProof7291.onForwardLabel7731(o.mint, net / 100.0, nowMs)"))

        // Report: both lines, and the fixed-cost share next to the slot setting.
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.contains("Forward labels (§7731):"))
        assertTrue(phc.contains("Cell proof ladder (§7731):"))
        val doc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveConcentrationDoctrine7697.kt").readText()
        assertTrue(doc.contains("const val FIXED_ROUND_TRIP_COST_SOL_7731 = 0.0016"))
        assertTrue(doc.contains("fixedCostShare7731="))
        assertEquals(3.8, com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.fixedCostSharePct7731(0.042, com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.FIXED_ROUND_TRIP_COST_SOL_7731), 0.05)
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    /**
     * V5.0.7733 — 5.0.7732 device: EkDGB5fb fired a profit-harvest sell 132
     * times in six minutes (538 tracker/sell events in 22 minutes) against a
     * wallet that does not hold it, and $WIF's landed buy was filed as failed
     * ("Buy threw: unknown" after BUY_BROADCAST) and re-adopted eight seconds
     * later as a WALLET_RECOVERED stranger.
     */
    @Test
    fun V5_0_7733_absent_from_a_complete_wallet_is_a_zero_read_profit_lock_respects_the_wait_a_sent_tx_is_not_a_failed_buy() {
        // Authority: an absent mint in a COMPLETE non-empty snapshot is recorded; a listed mint clears it; resolve() still says Unknown.
        val auth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellAmountAuthority.kt").readText()
        val absent = auth.substringAfter("val entry = balances[mint]").substringBefore("val uiAmount = entry.uiDoubleForDisplay()")
        assertTrue(absent.contains("if (complete7733) noteAbsentFromComplete7733(mint, System.currentTimeMillis()) else absentFromComplete7733.remove(mint)"))
        assertTrue(absent.contains("return Resolution.Unknown"))
        assertTrue(absent.trimEnd().endsWith("absentFromComplete7733.remove(mint)"))
        assertTrue(auth.contains("fun absentFromCompleteSnapshot7733(mint: String): AbsentFromComplete7733? = absentFromComplete7733[mint]"))
        assertTrue(auth.contains("fun hasFreshTxParse7733(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {"))

        // Poller: Unknown consults the record; two complete-absent reads twenty seconds apart, outside the fresh-buy grace, are the zero read.
        val poller = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/BalanceProofPoller.kt").readText()
        assertTrue(poller.contains("if (absentFromCompleteIsZeroRead7733(entry)) onZeroRead7733(entry, \"ABSENT_FROM_COMPLETE_SNAPSHOT_7733\")"))
        assertTrue(poller.contains("is SellAmountAuthority.Resolution.Zero -> onZeroRead7733(entry, resolution.source.name)"))
        assertTrue(poller.contains("private const val ABSENT_COMPLETE_MIN_READS_7733 = 2"))
        assertTrue(poller.contains("private const val ABSENT_COMPLETE_MIN_SPAN_MS_7733 = 20_000L"))
        assertTrue(poller.contains("private const val FRESH_BUY_GRACE_MS_7733 = 180_000L"))
        assertTrue(poller.contains("BALANCE_PROOF_ABSENT_DEFERRED_FRESH_BUY_7733"))
        // BotService's zero callback still names the absent read as the second independent source the tracker trusts.
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("sources = setOf(\"BALANCE_PROOF_POLLER_ZERO_STREAK\", \"SELL_AMOUNT_AUTHORITY_NONEMPTY_MINT_ABSENT\")"))

        // Profit lock: live only, before any multiple is computed; a row the close authority holds CLOSED goes to the 7362 repair.
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val cpl = ex.substringAfter("fun checkProfitLock(ts: TokenState, wallet: SolanaWallet?, walletSol: Double): Boolean {").substringBefore("val rawGainMultiple = ")
        assertTrue(cpl.contains("if (!pos.isPaperPosition && profitLockDeferred7733(ts, wallet)) return false"))
        val defer = ex.substringAfter("private fun profitLockDeferred7733(ts: TokenState, wallet: SolanaWallet?): Boolean {").substringBefore("return true\n    }")
        assertTrue(defer.contains("if (closed) try { onLiveClosedWithOpenCanonical7362(ts, wallet) } catch (_: Throwable) {}"))
        assertTrue(defer.contains("PROFIT_LOCK_DEFERRED_BALANCE_PROOF_WAIT_7733"))
        assertTrue(defer.contains("State.CLOSING_CONFIRMED"))
        assertFalse(defer.contains("CLOSING_UNKNOWN"))

        // A sent transaction is not a failed buy: the signature survives the confirmation throw ...
        val w = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        assertTrue(w.contains("class SentButUnconfirmed7733(val signature: String, cause: Throwable) :"))
        // V5.0.8085 — every confirmation wait now keeps the signature (Raydium finalized(), bridge source, RFQ unknown
        // were added); chain-proven failure / expiry pass through as typed exceptions ahead of the generic catch.
        assertTrue(Regex("awaitConfirmationKeepingSignature7733\\((sig|signature|localSig8085|signed\\.signature)\\)").findAll(w).count() >= 3)
        assertTrue(w.contains("if (awaitFinality) awaitConfirmationKeepingSignature7733(signature)"))
        assertTrue(w.contains("} catch (sent: SentButUnconfirmed7733) {"))
        val typedCatchStart = w.indexOf("} catch (e: SentButUnconfirmed7733) {\n                throw e\n            } catch (e: OnChainFailed8085) {")
        assertTrue("the Ultra typed-outcome catch chain is present", typedCatchStart >= 0)
        val typedCatchChain = w.substring(typedCatchStart).substringBefore("lastException = e")
        var priorCatch = -1
        for (type in listOf("OnChainFailed8085", "TxExpiredProven8085", "com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043")) {
            val marker = "} catch (e: $type) {"
            val at = typedCatchChain.indexOf(marker)
            assertTrue("$type must be rethrown before generic transport retry", at > priorCatch)
            assertTrue(typedCatchChain.substringAfter(marker).substringBefore("} catch").trimStart().startsWith("throw e"))
            priorCatch = at
        }
        assertTrue(typedCatchChain.indexOf("} catch (e: Exception) {") > priorCatch)
        // ... the receipt is stamped on the pending row before anything after the send can throw ...
        assertTrue(ex.contains("try { HostWalletTokenTracker.recordSignedBuyBasis7708(ts.mint, ts.symbol, price, sol, sig, routedLaneTag) } catch (_: Throwable) {}"))
        assertEquals(2, Regex("\\s*broadcastSig7733 = sig").findAll(ex).count())
        // ... and the catch keeps the buy pending instead of failing it.
        val catchBlock = ex.substringAfter("val safe = security.sanitiseForLog(e.message ?: \"unknown\")\n            // V5.0.7733").substringBefore("PipelineHealthCollector.labelInc(\"BUY_PROVIDER_FAILED_6324\")")
        assertTrue(catchBlock.contains("val sentSig7733 = broadcastSig7733 ?: (e as? SolanaWallet.SentButUnconfirmed7733)?.signature"))
        assertTrue(catchBlock.contains("buyTerminalOk(\"BUY_TERMINAL_OK:THROWN_AFTER_SEND_PENDING_WALLET_DELTA_7733\")"))
        assertTrue(catchBlock.contains("return false"))
        val after = ex.substringAfter("private fun onLiveBuyThrownAfterSend7733(").substringBefore("private val PROFIT_LOCK_DEFER_LOG_GAP_MS_7733")
        assertTrue(after.contains("HostWalletTokenTracker.recordBuyPending(ts.mint, ts.symbol, sig)"))
        assertTrue(after.contains("HostWalletTokenTracker.recordSignedBuyBasis7708(ts.mint, ts.symbol, px, sol, sig, lane)"))
        assertTrue(after.contains("LiveWalletReconciler.recordBuySignature(ts.mint, sig)"))
        assertFalse(after.contains("BUY_FAILED"))

        // Labeler: a verdict with no fresh tick price takes the canonical mark instead of being skipped (7732: skipped noPrice=743).
        val labeler = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(labeler.contains("FORWARD_LABEL_ENTRY_FROM_CANONICAL_MARK_7733"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    /**
     * V5.0.7734 — the stack reads its own measurements: forward labels teach
     * the forecast model the admission stack reads (7732: forecastResolved=0,
     * oracle refuse 13,886/13,886); a lane paused on fewer than ten live closes
     * yields to its own positive shadow record (TREASURY, +7.3% over ten, paused
     * zero-win on six); a bridge the ticket cannot pay for is never a live job
     * and never buys destination gas first (16 dispatched, 14 BUILD_FAILED).
     */
    @Test
    fun V5_0_7734_labels_teach_the_forecast_shadow_outranks_thin_pauses_unaffordable_bridge_is_not_a_live_job() {
        // Forecast model: label cells under their own tag, served after own- and other-mode cells, shrunk like a paper prior.
        val fom = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ForwardOutcomeModel.kt").readText()
        // 8521: current observed-label generation; archived S| and actual L|/P| cells remain separate.
        assertTrue(fom.contains("private const val LABEL_TAG_7734 = \"S8527\"") && fom.contains("keyMode == \"S8521\""))
        // superseded by V5.0.8418 — the label carries its decision id (LearnerAttribution8418: one booking per decision)
        assertTrue(fom.contains("fun recordLabel7734(lane: String, score: Int, quality: String, regime: String, edgePhase: String, netPct: Double,\n                        id8418: String = \"\") {"))
        val whenBlock = fom.substringAfter("val cell: Cell?; val src: String").substringBefore("else -> return Forecast(0.5, 0.0, 0.0, 0.0,")
        assertTrue(whenBlock.indexOf("coarse_paper_prior") < whenBlock.indexOf("fine_label_prior"))
        assertTrue(whenBlock.indexOf("fine_label_prior") < whenBlock.indexOf("coarse_label_prior"))
        // superseded by V5.0.8418 — the live forecast reads live evidence only (no paper / label prior); behaviour:
        // Aate8418LearnerAttributionTest.liveForecastIsNeverSeededByPaperOrLabels.
        assertTrue(fom.contains("val fromPaperPrior6991 = isPaper && src.endsWith(\"_label_prior\")"))
        // Labeler: the signature travels with the observation and the 60-minute label teaches the model.
        val labeler = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(labeler.contains("fun observe(ts: TokenState, lane: String, admitted: Boolean, reason: String?, nowMs: Long = System.currentTimeMillis(), score: Int = -1, incumbent8506: Boolean? = null, deskSetup9058: String? = null,"))
        // superseded by V5.0.8418 — the label carries its decision id
        assertTrue(labeler.contains("ForwardOutcomeModel.recordLabel7734(o.lane, o.score, o.quality, o.regime, o.phase, net, \"\${o.mint}|\${o.lane}|\${o.atMs}\")"))
        assertTrue(labeler.indexOf("book(o, 60, net, gross)") < labeler.indexOf("ForwardOutcomeModel.recordLabel7734("))
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        val rec = gate.substringAfter("fun recordFdg(").substringBefore("val tokenRouteUpper = tokenMapRouteStatus.uppercase()")
        assertTrue(rec.contains("reason ?: preFdgVerdict,\n                score = entryScore,"))

        // Pause guard: learn before tighten. A pause on fewer than ten live closes yields to a positive shadow record (n>=10).
        val pg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneAutoPauseGuard.kt").readText()
        assertTrue(pg.contains("private const val LEARN_BEFORE_TIGHTEN_MIN_CLOSES_7734 = 10"))
        assertTrue(pg.contains("private const val SHADOW_SUPPORT_MIN_N_7734 = 10"))
        // V5.0.7784 inserted the live sized-not-paused branch between the shadow check and the pause.
        val shadowAt7734 = pg.indexOf("if ((zeroWin || toxic) && shadowOutranksThinLiveRecord7734(lane, agg.sample)) continue")
        assertTrue(shadowAt7734 > 0 && shadowAt7734 < pg.indexOf("\n                if (zeroWin || toxic) {"))
        val rel = pg.substringAfter("if (stillZeroWin7209 || stillToxic7209) {").substringBefore("val state = paused.remove(lane) ?: continue")
        assertTrue(rel.contains("if (!shadowOutranksThinLiveRecord7734(lane, a?.sample ?: 0)) continue"))
        assertTrue(rel.contains("LANE_PAUSE_RELEASED_SHADOW_POSITIVE_7734"))
        val helper = pg.substringAfter("private fun shadowOutranksThinLiveRecord7734(lane: String, liveSample: Int): Boolean {").substringBefore("return true\n    }")
        assertTrue(helper.contains("if (liveSample >= LEARN_BEFORE_TIGHTEN_MIN_CLOSES_7734) return false"))
        assertTrue(helper.contains("if (s.n < SHADOW_SUPPORT_MIN_N_7734 || s.meanNetPct <= 0.0) return false"))

        // Bridge: a ticket below the viable floor is not an executable route, and gas is bought only after the cost check.
        val ba = java.io.File("src/main/kotlin/com/lifecyclebot/perps/crypto/CryptoBridgeAdapter.kt").readText()
        assertTrue(ba.contains("const val MIN_VIABLE_TICKET_SOL_7734 = 0.40"))
        assertTrue(com.lifecyclebot.perps.crypto.CryptoBridgeAdapter.ticketClearsFixedCost7734(0.40))
        assertFalse(com.lifecyclebot.perps.crypto.CryptoBridgeAdapter.ticketClearsFixedCost7734(0.042))
        assertFalse(com.lifecyclebot.perps.crypto.CryptoBridgeAdapter.ticketClearsFixedCost7734(Double.NaN))
        val buy = ba.substringAfter("suspend fun buySolToEvm(").substringBefore("val terminal = awaitTerminal(orderId)")
        assertTrue(buy.contains("TICKET_BELOW_VIABLE_7734"))
        assertEquals(1, Regex("ensureDestinationGas7316\\(wallet, chain, stored.ethereumAddress\\)").findAll(buy).count())
        assertTrue(buy.indexOf("BRIDGE_COST_TOO_HIGH") < buy.indexOf("ensureDestinationGas7316(wallet, chain, stored.ethereumAddress)"))
        assertTrue(buy.indexOf("ensureDestinationGas7316(wallet, chain, stored.ethereumAddress)") < buy.indexOf("wallet.sendSignedAndConfirm6649(signed)"))
        val res = java.io.File("src/main/kotlin/com/lifecyclebot/perps/crypto/CryptoUniverseRouteResolver.kt").readText()
        val bridgeBranches = res.substringAfter("return when {").substringBefore("cfg.cryptoUniverseAllowCexAdapters")
        assertTrue(bridgeBranches.contains("!CryptoBridgeAdapter.ticketClearsFixedCost7734(sizeSol) -> {"))
        assertTrue(bridgeBranches.contains("CRYPTO_BRIDGE_TICKET_BELOW_VIABLE_7734"))
        assertTrue(bridgeBranches.indexOf("executable = false") < bridgeBranches.indexOf("executable = true"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    /**
     * V5.0.7735 — 5.0.7734 device at 54 minutes: bot-loop cycles of 60-106 s
     * with the hot watchlist at 255 on a 220 cap (every entry protected, 675
     * overruns) and the rebalance job submitted on every intake (726 runs);
     * a RAPID_CATASTROPHE_STOP 16 s after fill on an uncorroborated fan-out
     * mark that realised -4.9%; 192 crypto candidates dead on an
     * IllegalArgumentException from an empty coerce range; and booked60=0
     * because every restart discarded the open observations.
     */
    @Test
    fun V5_0_7735_hot_bench_bounded_rapid_stop_asks_the_quote_crypto_size_floor_labels_survive_restart() {
        // Registry: over cap with every entry protected routes the incoming to probation (operator-added keeps the old path).
        val reg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/GlobalTradeRegistry.kt").readText()
        val branch = reg.substringAfter("// Every current entry is protected (all hot / open / recent).").substringBefore("// Add to watchlist")
        assertTrue(branch.contains("val userAdded7735 = addedBy == \"USER\" || source.contains(\"USER_ADDED\", ignoreCase = true)"))
        assertTrue(branch.contains("WATCHLIST_OVER_CAP_ROUTED_TO_PROBATION_7735"))
        assertTrue(branch.indexOf("return addToProbationOnly(") < branch.indexOf("WATCHLIST_LRU_EVICT_ALL_PROTECTED_6598"))
        assertTrue(branch.contains("action=admit_no_eviction_user_added"))

        // Rebalance: one submission per 20 s; the request flag still coalesces.
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("private val HOT_REBALANCE_MIN_GAP_MS_7735 = 20_000L"))
        val req = bs.substringAfter("private fun requestHotWatchlistRebalance6615(reason: String) {").substringBefore("MaintenanceWorker6448.submit(")
        assertTrue(req.contains("hotWatchlistRebalanceRequested6615.set(true)"))
        assertTrue(req.contains("if (nowSubmit7735 - lastHotRebalanceSubmitMs7735 < HOT_REBALANCE_MIN_GAP_MS_7735) {"))
        assertTrue(req.contains("HOT_WATCHLIST_REBALANCE_COALESCED_7735"))

        // Rapid stop: an uncorroborated, observation or trade-stream mark is off-basis inside the 45 s window.
        // superseded by V5.0.8418 — the off-basis confirmation no longer expires at 45 s (StopMarkConfirm8418)
        val off = bs.substringAfter("val stopConfirmed7385 = run {").substringBefore("if (ts.position.entryTime <= 0L || !offBasis8418) return@run true")
        assertTrue(off.contains("src.contains(\"UNCORROBORATED\") || src.contains(\"OBSERVATION\") || src.contains(\"TRADE_WS\") ||"))

        // Crypto: the size clamp can no longer throw; the exception message travels with the disposition.
        val cat = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        assertTrue(cat.contains("val requestedFinalSize0 = (sizeSol * hiveSizeMult).coerceIn(0.01, maxOf(0.01, balance * 0.45))"))
        assertFalse(cat.contains("val requestedFinalSize0 = (sizeSol * hiveSizeMult).coerceIn(0.01, balance * 0.45)"))
        assertTrue(cat.contains("CRYPTO_EXECUTE_SIGNAL_THREW_7735"))

        // Labeler: a decision-time price up to ten minutes old may start a label; open observations persist and restore.
        val lab = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        // V5.0.7946 — the entry-mark window tightened to 90 s and the persisted keys were renamed;
        // later versions widened the pending row format (17..34 fields).
        assertTrue(lab.contains("private const val ENTRY_MARK_MAX_AGE_MS_7735 = 90_000L"))
        assertTrue(lab.contains("val canonicalMark9302 = typedMark8386(ts.mint, { null }, nowMs)"))
        assertTrue(lab.contains("val snapshot9492 = if (stable9492) stateMark8527 else stateMark8527.copy(source = \"UNKNOWN\")"))
        assertTrue(lab.contains("val entryMark8527 = ForwardEntryMark8527.select(snapshot9492, canonicalMark9302,"))
        assertTrue(lab.contains("nowMs, MARK_MAX_AGE_MS_7731, ENTRY_MARK_MAX_AGE_MS_7735)"))
        assertTrue(lab.contains("FORWARD_LABEL_ENTRY_STALE_MARK_7735"))
        assertTrue(lab.contains(".putString(PENDING_KEY_7946, encodePending7735(now, selected))"))
        // 9313 validates the complete row transport before restoring history, and retries the same modelled checkpoint.
        val restore = lab.substringAfter("private fun retryPendingRestore9313(").substringBefore("internal fun pendingPriceKeys8402(")
        assertTrue(restore.contains("val checkpoint = modelledCheckpoint8527(p)"))
        assertTrue(restore.contains("val now = System.currentTimeMillis()"))
        val validateAt = restore.indexOf("ForwardCheckpoint8401.validatedPendingRows9313(")
        val cellsAt = restore.indexOf("restoreCheckpointCells9313(p, checkpoint)")
        val pendingAt = restore.indexOf("restorePendingRows9313(rows, now)")
        assertTrue("a corrupt suffix cannot leave a restored prefix", validateAt >= 0 && cellsAt > validateAt && pendingAt > cellsAt)
        assertTrue(restore.contains("checkpoint.pending.orEmpty(), ROW_SEP_7735)"))
        assertTrue(restore.contains("pairedRestore8401 = checkpoint.paired"))
        assertTrue(restore.contains("pendingRestoreFailed9313(failure)"))
        assertTrue(lab.contains("if (pendingRestoreBlocked9313 && !retryPendingRestore9313()) return"))
        assertTrue(lab.contains("if (f.size !in 17..36) return@visit"))   // V5.0.8410 — field 36 carries the booking-time decay
        assertTrue(lab.contains("private const val MAX_PERSISTED_PENDING_7735 = MAX_PENDING_7731"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }


    /**
     * V5.0.7736 — 5.0.7735: RECOVERED_A3J37z / RECOVERED_4C8jbK at -99% with
     * absentReads7733=44-46 retried a sell forever (liveSell's non-empty-map
     * absent branch returned FAILED_RETRYABLE), and the poller's zero streak
     * was refused because the tracker had no open row (REAP_SKIPPED=2). Also
     * OutOfMemoryError at a 256 MB heap on 5.0.7734.
     */
    @Test
    fun V5_0_7736_absent_live_sell_goes_to_the_poller_and_a_zero_streak_without_a_tracker_row_quarantines() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val br = ex.substringAfter("val absent7736 = ").substringBefore("val retryCount = zeroBalanceRetries.merge(ts.mint, 1)")
        assertTrue(br.contains("if (absent7736 != null && absent7736.count >= 2) {"))
        assertTrue(br.contains("BalanceProofWaitState.markWaiting("))
        assertTrue(br.contains("return SellResult.WAITING_BALANCE_PROOF"))
        assertTrue(br.contains("LIVESELL_ABSENT_HANDED_TO_PROOF_POLLER_7736"))
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("} else if (zeroConfirmedWithoutTrackerRow7736(mint, symbol, reason)) {"))
        val fn = bs.substringAfter("private fun zeroConfirmedWithoutTrackerRow7736(").substringBefore("// V5.9.1522 — P0 WATCHDOG.")
        assertTrue(fn.contains("if (!trackerHasNothing) return false"))
        assertTrue(fn.contains("quarantine(it.positionId, \"CONFIRMED_ZERO_NO_TRACKER_ROW_7736\")"))
        assertTrue(fn.contains("LivePositionCloseAuthority.finalizeClosed("))
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:largeHeap=\"true\""))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7737_fresh_launches_are_selected_by_setup_treasury_answers_to_its_labels_and_lost_marks_are_fetched() {
        val sel = com.lifecyclebot.engine.truth.FreshLaunchSelector7737
        assertEquals("FLOW_SELL", sel.flowBucket(2, 5, 30.0, 3, false))
        assertEquals("FLOW_STRONG", sel.flowBucket(8, 1, 80.0, 6, true))
        assertEquals("FLOW_NONE", sel.flowBucket(0, 0, 50.0, 0, false))
        assertEquals("CONC_ONE", sel.concentrationBucket(70.0, 2))
        assertTrue(sel.structuralRefusal(1, 0.0, "FLOW_STRONG", "CONC_BROAD", 1.2) == null)  // V5.0.7968: dev selling is not a refusal
        assertEquals("FIVE_MINUTE_CASCADE", sel.structuralRefusal(0, -25.0, "FLOW_OK", "CONC_BROAD", 1.2))
        assertEquals("CHASING_3X_FROM_CREATE", sel.structuralRefusal(0, 0.0, "FLOW_OK", "CONC_BROAD", 3.4))
        assertTrue(sel.structuralRefusal(0, 2.0, "FLOW_STRONG", "CONC_BROAD", 1.2) == null)
        assertEquals(0.60, sel.quickTakeFraction(55.0, 0), 1e-9)
        assertEquals(0.0, sel.quickTakeFraction(80.0, 1), 1e-9)
        assertEquals(0.50, sel.quickTakeFraction(120.0, 1), 1e-9)
        assertEquals(0.0, sel.quickTakeFraction(300.0, 2), 1e-9)
        val stops = com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell().apply { n = 24; tpFirst = 4; stopFirst = 14 }
        assertTrue(sel.cellRefuses(stops))
        assertFalse(sel.cellOverturns(stops))
        val runs = com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell().apply { n = 32; tpFirst = 12; stopFirst = 8 }
        assertTrue(sel.cellOverturns(runs))
        assertFalse(sel.cellRefuses(runs))
        // V5.0.8266 — a thin record refuses when its stop-first share is SIGNIFICANT (Wilson LB >= 0.6 at n >= 10):
        // 12/12 stopped first is; 8/8 is too few to judge; 11/16 (8261's shape short of 14/16) is not yet.
        val thin = com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell().apply { n = 8; tpFirst = 0; stopFirst = 8 }
        assertFalse(sel.cellRefuses(thin))
        assertTrue(sel.cellRefuses(com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell().apply { n = 12; tpFirst = 0; stopFirst = 12 }))
        assertTrue(sel.cellRefuses(com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell().apply { n = 16; tpFirst = 2; stopFirst = 14 }))
        assertFalse(sel.cellRefuses(com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell().apply { n = 16; tpFirst = 5; stopFirst = 11 }))
        assertTrue(sel.stopsFirstSignificant8266(16, 14)); assertFalse(sel.stopsFirstSignificant8266(16, 11)); assertFalse(sel.stopsFirstSignificant8266(9, 9))
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("        freshLaunchBlock7737(ts, candidate, specialistLane, laneName, config.paperMode, mode, candidateAdmission8136)?.let { return it }"))  // V5.0.8243: the admission rides along
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("if (freshLaunchQuickTake7737(ts, wallet, walletSol, pos, actualPrice, gainMultiple, gainPct)) return true"))
        assertTrue(ex.contains("selector.onQuickTakeAttempt(ts.mint, pos.entryTime, banked)"))
        val guard = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneAutoPauseGuard.kt").readText()
        assertTrue(guard.contains("LANE_PAUSE_RELEASED_LABEL_PROOF_7737"))
        assertTrue(guard.contains("if (labelEpoch7737 > 0L && t.ts < labelEpoch7737) continue"))
        assertTrue(guard.contains("if (prior != null && st.pausedAt > prior.atMs && s.n60 < prior.n60AtRelease + LABEL_RELEASE_MIN_N60_7737) return null"))
        val lab = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        // V5.0.8405 — the batch still prices off-watch marks in one background fetch; rungs are now ordered by measured health
        // (DexScreener over the whole batch, curve for pump mints, Jupiter last on the misses).
        // superseded: 8535 §P0-01 — the Jupiter rung asks every miss of the batch in chunks of 50
        assertTrue(lab.contains("com.lifecyclebot.engine.sell.PriceResolverFallback.jupiterBatchPrices7737(jupChunk8535)"))
        // superseded by V5.0.8418 — on-curve mints are curve-read first; DexScreener takes the rest and the curve's misses
        // (was `for (chunk in batch.chunked(OFFWATCH_DEX_CHUNK_8405)) {`).
        assertTrue(lab.contains("for (chunk in dexBatch8418.chunked(OFFWATCH_DEX_CHUNK_8405)) {"))
        assertTrue(lab.contains("if (dueAtHorizon7737(o, age)) dueUnpriced7737.add("))
        assertTrue(lab.contains("FreshLaunchSelector7737.observe(ts, admitted, px, cost.coerceIn(0.0, 60.0), nowMs)"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7738_label_basis_artefacts_are_refused_capped_and_purged_and_unhydrated_launches_are_judged() {
        val lab = com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
        assertTrue(lab.basisSuspect7738(1.0e-6, 2.5e-4))
        assertTrue(lab.basisSuspect7738(1.0e-4, 1.0e-6))
        assertFalse(lab.basisSuspect7738(1.0e-5, 3.0e-5))
        assertTrue(lab.basisSuspect7738(0.0, 1.0))
        val sel = com.lifecyclebot.engine.truth.FreshLaunchSelector7737
        assertEquals(120_000L, sel.unresolvedLaunchAgeMs7738("PUMP_PORTAL_WS", 1_000_000L, 40_000.0, 1_120_000L))
        assertTrue(sel.unresolvedLaunchAgeMs7738("DEX_TRENDING", 1_000_000L, 40_000.0, 1_120_000L) == null)
        assertTrue(sel.unresolvedLaunchAgeMs7738("PUMP_FUN_NEW", 1_000_000L, 900_000.0, 1_120_000L) == null)
        assertTrue(sel.unresolvedLaunchAgeMs7738("RAYDIUM_NEW_POOL", 0L, 40_000.0, 1_120_000L) == null)
        val fom = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ForwardOutcomeModel.kt").readText()
        assertTrue(fom.contains("val pnl = netPct.coerceIn(-95.0, LABEL_GAIN_CEILING_PCT_7738)"))
        assertTrue(fom.contains("if (purgeImplausibleLabelCells7738() > 0) save(context)"))
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(src.contains("val net = netPct(o.entryPrice, px, o.costPct).coerceAtMost(NET_CEILING_PCT_7738)"))
        assertTrue(src.contains("if (!p.getBoolean(\"purged7738\", false)) {"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7739_every_live_entry_carries_a_plan_and_the_plan_owns_the_exit() {
        val tp = com.lifecyclebot.engine.truth.TradePlan7739
        fun bar(i: Int, o: Double, h: Double, l: Double, c: Double) = com.lifecyclebot.engine.truth.TradePlan7739.Bar(i * 60_000L, o, h, l, c)
        val micro = tp.tierFor(50_000.0)
        assertEquals(30.0, micro.minImpulsePct, 1e-9)
        assertEquals(5.0, tp.tierFor(68_000_000.0).minImpulsePct, 1e-9)
        // A/F pullback-reclaim: +53% impulse, 46% retrace, turned up, room under the high.
        val pb = listOf(bar(0, 1.0, 1.02, 0.98, 1.0), bar(1, 1.0, 1.25, 1.0, 1.22), bar(2, 1.22, 1.50, 1.2, 1.45),
            bar(3, 1.45, 1.46, 1.30, 1.32), bar(4, 1.32, 1.33, 1.26, 1.28), bar(5, 1.28, 1.36, 1.28, 1.35))
        val r1 = tp.pullbackReclaim(pb, micro)
        assertEquals(com.lifecyclebot.engine.truth.TradePlan7739.Setup.PULLBACK_RECLAIM, r1.setup)
        assertEquals(8.53, r1.stopPct, 0.05)
        assertTrue(r1.r >= 2.0)
        // Blind launch: no structure yet.
        assertEquals("TOO_FEW_BARS", tp.pullbackReclaim(pb.take(3), micro).why)
        // Chasing: the same tape bought at the high.
        val chase = pb.dropLast(1) + bar(5, 1.28, 1.46, 1.28, 1.45)
        assertEquals("CHASING_THE_HIGH", tp.pullbackReclaim(chase, micro).why)
        // A sell-dominant tape refuses every setup.
        assertEquals("SELL_DOMINANT_TAPE", tp.analyze(pb, micro, false, 1, 5).why)
        // B base breakout: 10% base, two closes above it.
        val base = listOf(bar(0, 1.05, 1.10, 1.00, 1.06), bar(1, 1.06, 1.09, 1.02, 1.03), bar(2, 1.03, 1.08, 1.01, 1.07),
            bar(3, 1.07, 1.10, 1.03, 1.04), bar(4, 1.04, 1.09, 1.02, 1.08), bar(5, 1.08, 1.10, 1.04, 1.09),
            bar(6, 1.09, 1.14, 1.08, 1.13), bar(7, 1.13, 1.16, 1.11, 1.15))
        assertEquals(com.lifecyclebot.engine.truth.TradePlan7739.Setup.BASE_BREAKOUT, tp.baseBreakout(base, micro, true).setup)
        // D sweep and reclaim.
        val sweep = listOf(bar(0, 1.05, 1.10, 1.00, 1.04), bar(1, 1.04, 1.08, 1.01, 1.06), bar(2, 1.06, 1.30, 1.03, 1.15),
            bar(3, 1.15, 1.16, 1.02, 1.03), bar(4, 1.03, 1.04, 0.95, 0.97), bar(5, 0.97, 1.01, 0.96, 1.00), bar(6, 1.00, 1.04, 0.99, 1.03))
        assertEquals(com.lifecyclebot.engine.truth.TradePlan7739.Setup.SWEEP_RECLAIM, tp.sweepReclaim(sweep, micro).setup)
        // Exits.
        val plan = com.lifecyclebot.engine.truth.TradePlan7739.Plan(com.lifecyclebot.engine.truth.TradePlan7739.Setup.PULLBACK_RECLAIM, -8.5, 11.1, 49.6, 0L)
        assertTrue(tp.exitFor(plan, -9.0, 2.0, 60_000L, false, 4.0)!!.reason.startsWith("STRUCTURE_STOP_7739"))
        val half = tp.exitFor(plan, 12.0, 12.0, 120_000L, false, 4.0)!!
        assertEquals(com.lifecyclebot.engine.truth.TradePlan7739.ExitKind.HALF, half.kind)
        assertTrue(tp.exitFor(plan, 50.0, 50.0, 300_000L, false, 4.0)!!.reason.startsWith("PLAN_TARGET_7739"))
        tp.onExit(plan, half)
        assertTrue(tp.exitFor(plan, 15.0, 30.0, 600_000L, true, 4.0)!!.reason.startsWith("STRUCTURE_TRAIL_STOP_7739"))
        val fresh = com.lifecyclebot.engine.truth.TradePlan7739.Plan(com.lifecyclebot.engine.truth.TradePlan7739.Setup.PULLBACK_RECLAIM, -8.5, 11.1, 49.6, 0L)
        assertTrue(tp.exitFor(fresh, 2.0, 3.0, 21L * 60_000L, false, 4.0)!!.reason.startsWith("THESIS_TIME_STOP_7739"))
        assertTrue(tp.exitFor(null, -1.0, 0.0, 46L * 60_000L, false, 4.0)!!.reason.startsWith("UNDERWATER_TIME_STOP_7739"))
        assertTrue(tp.exitFor(null, 1.0, 2.0, 46L * 60_000L, false, 4.0) == null)
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        // V5.0.7845 — the plan block runs in specialistAdvisoryBlock7845; V5.0.8244 — on trunk calls it is one council voice (unanimity refuses).
        assertTrue(fdg.contains("val plan = tradePlanBlock7739(ts, candidate, specialistLane, admissionLane, paper, mode, candidateVersion, candidateAdmission)"))
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("val planExit7739 = planTickRead7739(ts, pnlPctNow, peakPct, rawTickPnlPctNow, execPxForTickLock != null)"))
        assertTrue(bs.contains("val runnerLockDeferred7277 = planTrailsRemainder7935(ts)"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7740_the_council_votes_owners_decide_their_trades_and_holds_through_stops_are_earned() {
        val c = com.lifecyclebot.engine.truth.Council7740
        assertEquals("PROJECT_SNIPER", c.ownerKey("PRESALE_SNIPE"))
        assertEquals("MOONSHOT", c.ownerKey("moonshot"))
        assertTrue(c.ownerKey("STANDARD") == null)
        val owner = com.lifecyclebot.engine.truth.Council7740.Member.OWNER
        val oracle = com.lifecyclebot.engine.truth.Council7740.Member.ORACLE
        val refuse = com.lifecyclebot.engine.truth.Council7740.Vote.REFUSE
        val admit = com.lifecyclebot.engine.truth.Council7740.Vote.ADMIT
        fun b(m: com.lifecyclebot.engine.truth.Council7740.Member, v: com.lifecyclebot.engine.truth.Council7740.Vote, binding: Boolean) =
            com.lifecyclebot.engine.truth.Council7740.Ballot(m, v, binding, "t")
        // An unproven refusal does not decide; a binding one does; admits never override it.
        assertTrue(c.resolve(listOf(b(owner, admit, true), b(oracle, refuse, false))) == null)
        assertEquals(owner, c.resolve(listOf(b(owner, refuse, true), b(oracle, admit, true)))!!.member)
        // No lane record: a hold-through-stop vote is not earned.
        assertFalse(c.holdThroughStopEarned("NO_SUCH_LANE_7740"))
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        // V5.0.7845 — the council block runs in specialistAdvisoryBlock7845; V5.0.8244 — one council voice on trunk calls (unanimity refuses).
        assertTrue(fdg.contains("val council = councilBlock7740(ts, candidate, specialistLane, laneName, laneScore, paper, mode)"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("if (extendHold6725 && pnlPctNow > -20.0 && com.lifecyclebot.engine.truth.Council7740.holdThroughStopEarned(agiLane)) {"))
        assertTrue(ex.contains("com.lifecyclebot.engine.truth.Council7740.holdThroughStopEarned(\"MOONSHOT\")) {"))
        val proof = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/OracleEdgeProof7263.kt").readText()
        assertTrue(proof.contains("rRet <= aRet - MIN_EDGE_MARGIN_RETURN_7263"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7742_young_launches_get_a_measured_launch_plan_and_every_live_buy_meets_the_plan_and_council() {
        val tp = com.lifecyclebot.engine.truth.TradePlan7739
        assertTrue(tp.barsPermitLaunch7742("TOO_FEW_BARS"))
        assertTrue(tp.barsPermitLaunch7742("NO_PULLBACK_YET"))
        assertFalse(tp.barsPermitLaunch7742("STILL_FALLING"))
        assertFalse(tp.barsPermitLaunch7742("CHASING_THE_HIGH"))
        assertFalse(tp.barsPermitLaunch7742("SELL_DOMINANT_TAPE"))
        val sel = com.lifecyclebot.engine.truth.FreshLaunchSelector7737
        val learning = com.lifecyclebot.engine.truth.FreshLaunchSelector7737.LaunchVerdict.LEARNING
        assertEquals(learning, sel.ladderVerdict7742(null, 4.0))
        val thin = com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell().apply { n15 = 10; tp15 = 1; stop15 = 9 }
        assertEquals(learning, sel.ladderVerdict7742(thin, 4.0))
        // Superseded by 9308: the two NEITHER outcomes must be observed zero returns, not missing returns assumed zero.
        // 20 complete results: (6*50 - 12*15 + 2*0)/20 = +6.0% gross, +2.0% after 4% cost.
        val good = com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell().apply {
            n15 = 20; tp15 = 6; stop15 = 12; neither15 = 2; sumGross15 = 120.0; started9308 = 20
        }
        assertEquals(6.0, good.ev15Pct, 1e-9)
        assertEquals(com.lifecyclebot.engine.truth.FreshLaunchSelector7737.LaunchVerdict.PROVEN, sel.ladderVerdict7742(good, 4.0))
        val bad = com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell().apply {
            n15 = 20; tp15 = 2; stop15 = 16; neither15 = 2; sumGross15 = -140.0; started9308 = 20
        }
        assertEquals(com.lifecyclebot.engine.truth.FreshLaunchSelector7737.LaunchVerdict.NEGATIVE, sel.ladderVerdict7742(bad, 4.0))
        // A pre-7742 row decodes with an empty -15% ladder.
        val old = com.lifecyclebot.engine.truth.FreshLaunchSelector7737.Cell()
        assertTrue(old.decode("25,11,14,0,0.0,0"))
        assertEquals(0, old.n15)
        // The launch plan exits like every plan.
        val plan = com.lifecyclebot.engine.truth.TradePlan7739.Plan(com.lifecyclebot.engine.truth.TradePlan7739.Setup.LAUNCH_EARLY, -15.0, 50.0, 100.0, 0L)
        assertTrue(tp.exitFor(plan, -16.0, 3.0, 60_000L, false, 4.0)!!.reason.startsWith("STRUCTURE_STOP_7739_LAUNCH_EARLY"))
        assertEquals(com.lifecyclebot.engine.truth.TradePlan7739.ExitKind.HALF, tp.exitFor(plan, 52.0, 52.0, 300_000L, false, 4.0)!!.kind)
        assertTrue(tp.exitFor(plan, 10.0, 12.0, 31L * 60_000L, false, 4.0)!!.reason.startsWith("THESIS_TIME_STOP_7739_LAUNCH_EARLY"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("com.lifecyclebot.engine.truth.TradePlan7739.chokepointRefusal7742(ts, canonicalRoutedLane, score.toInt())"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7743_launch_tape_reaches_its_consumers_and_live_probes_are_refused() {
        val ws = java.io.File("src/main/kotlin/com/lifecyclebot/network/PumpFunWS.kt").readText()
        assertTrue(ws.contains("val drop = tradeSubscriptions7278 - wanted - lifecycleMints7420.keys"))
        // The callback now also carries the curve's vSol.
        assertTrue(ws.contains("onTradeDetailCb7743?.invoke(mint, j.optString(\"traderPublicKey\", \"\"), sol7743, txType == \"buy\", soldFrac7743, vSol)"))
        val orch = java.io.File("src/main/kotlin/com/lifecyclebot/engine/DataOrchestrator.kt").readText()
        assertTrue(orch.contains("synchronized(pendingTrades) { handlePumpTrade(mint, isBuy, solAmount, wallet) }"))
        assertTrue(orch.contains("try { onDevSell(mint, soldFractionOfHolding) } catch (_: Throwable) {}"))
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("orchestrator?.onPumpPortalTrade7743(mint, wallet, sol, isBuy, soldFrac)"))
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("val dustTuitionTag4526 = tags.any { t -> isLiveProbeTag7743(t) }"))
        assertTrue(fdg.contains("if (dustTuitionTag4526 || finalSize < coreFloor4526) {"))
        val probe = fdg.substringAfter("private fun isLiveProbeTag7743(t: String): Boolean {").substringBefore("fun evaluate(")
        assertTrue(probe.contains("u == \"train_first_micro_probe\""))
        // lane_policy:* is a size-damping tag (V5.9.1358 "trades SMALL, not never"; 7781/7784
        // size down instead of vetoing), so it is no longer a refused probe tag.
        assertFalse(probe.contains("u.startsWith(\"lane_policy:\")"))
        assertFalse(probe.contains("whale_follow_live_growth_probe\" ||"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7744_mode_exits_act_dip_stops_on_its_bounce_low_migration_flags_held_tokens_and_curve_reserves_are_real() {
        val dip = com.lifecyclebot.v3.scoring.DipHunterAI
        assertEquals(0.90, dip.bounceLow7744(listOf(1.0, 0.95, 0.90, 0.93, 0.96, 0.99)), 1e-9)
        assertEquals(0.0, dip.bounceLow7744(listOf(1.0, 0.9, 0.95)), 1e-9)
        val dipSrc = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/DipHunterAI.kt").readText()
        assertTrue(dipSrc.contains("if (pos.bounceLow > 0.0 && currentPrice > 0.0 && currentPrice < pos.bounceLow * 0.98) {"))
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("actOnModeExit7744(ts, exitRec, wallet, effectiveBalance)"))
        assertTrue(bs.contains("if (!immediate && com.lifecyclebot.engine.truth.TradePlan7739.planFor(ts.mint, pos.entryTime) != null) return"))
        assertTrue(bs.contains("status.tokens[mint]?.let { RouteTruthHydrator.markGraduatedByEvent7744(it) }"))
        assertTrue(bs.contains("bounceLow = com.lifecyclebot.v3.scoring.DipHunterAI.bounceLowOf7744(ts),"))
        assertTrue(bs.contains("tm.realSolReserves = (vSol - com.lifecyclebot.network.PumpFunWS.PUMP_INITIAL_VIRTUAL_SOL_7744).coerceAtLeast(0.0)"))
        assertEquals(30.0, com.lifecyclebot.network.PumpFunWS.PUMP_INITIAL_VIRTUAL_SOL_7744, 1e-9)
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7745_smart_money_sells_exit_held_mints_evidence_precedes_copy_filters_and_stale_lane_bias_retired() {
        val raw = org.json.JSONObject(
            "{\"transaction\":{\"transaction\":{\"message\":{\"accountKeys\":[\"W1\"]}},\"meta\":{\"err\":null," +
                "\"preBalances\":[1000000000],\"postBalances\":[2000000000]," +
                "\"preTokenBalances\":[{\"owner\":\"W1\",\"mint\":\"M1\",\"uiTokenAmount\":{\"uiAmount\":100.0}}]," +
                "\"postTokenBalances\":[{\"owner\":\"W1\",\"mint\":\"M1\",\"uiTokenAmount\":{\"uiAmount\":40.0}}]}}}",
        )
        val sells = com.lifecyclebot.network.HeliusPushSwapParser7277.detectSells(raw, listOf("W1"))
        assertEquals(1, sells.size)
        assertEquals(0.6, sells[0].soldFraction, 1e-9)
        assertEquals(1.0, sells[0].solReceived, 1e-9)
        assertTrue(com.lifecyclebot.network.HeliusPushSwapParser7277.detectSells(raw, listOf("OTHER")).isEmpty())
        val bs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bs.contains("smartMoneySellExit7745(com.lifecyclebot.network.HeliusPushSwapParser7277.detectSells(raw7277, watched7277))"))
        assertTrue(bs.contains("if (!ts.position.isOpen || s.soldFraction < 0.5) continue"))
        val cte = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CopyTradeEngine.kt").readText()
        assertTrue(cte.indexOf("SmartMoneyFeed6394.onWhaleBuy(mint, buyerWallet, now)") < cte.indexOf("val isDupe = recentSignals.any"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        // The neutralised (1.0) lane bias multiplier has since been deleted outright.
        assertFalse(ex.contains("laneBiasMult"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7746_daily_loss_floor_removed_in_7748_the_bot_trades_to_learn() {
        val tp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
        val choke = tp.substringAfter("fun chokepointRefusal7742(").substringBefore("private const val CHOKEPOINT_RECENT_MS_7742")
        assertFalse(choke.contains("dailyLossLimitRefusal7746"))
        val creed = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CapitalPreservationCreed6439.kt").readText()
        assertFalse(creed.contains("fun dailyLossLimitRefusal7746"))
    }

    @Test
    fun V5_0_7747_whale_tracker_hears_the_trade_stream_and_the_lane_cooldown_was_removed_in_7748() {
        val tp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
        val choke = tp.substringAfter("fun chokepointRefusal7742(").substringBefore("private const val CHOKEPOINT_RECENT_MS_7742")
        assertFalse(choke.contains("LosingStreakReflex6439.cooldownRemainingSec"))
        val orch = java.io.File("src/main/kotlin/com/lifecyclebot/engine/DataOrchestrator.kt").readText()
        assertTrue(orch.contains("solAmount * solUsd7747 >= WHALE_TRADE_MIN_USD_7747"))
        assertTrue(orch.contains("private val WHALE_TRADE_MIN_USD_7747 = 1_000.0"))
        assertTrue(orch.contains("Field Manual §3.4"))
        // The 20-slot setting is the operator's; wallet affordability never rewrites it.
        assertEquals(20, com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.slots(0.08))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7749_the_executor_chokepoint_runs_the_plan_only_and_never_re_asks_the_owner() {
        val tp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
        val choke = tp.substringAfter("fun chokepointRefusal7742(").substringBefore("private const val CHOKEPOINT_RECENT_MS_7742")
        assertFalse(choke.contains("Council7740.liveBlockReason("))
        assertFalse(choke.contains("recentlyAdmitted7742"))
        assertTrue(choke.contains("liveBlockReason(ts, lane, false, nowMs)"))
        val council = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/Council7740.kt").readText()
        assertFalse(council.contains("fun recentlyAdmitted7742"))
        // The council still votes in FinalDecisionGate.
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("Council7740.liveBlockReason("))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7750_operator_released_the_sniper_and_the_guard_never_re_pauses_it() {
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneAutoPauseGuard.kt").readText()
        assertTrue(g.contains("private val OPERATOR_RELEASED_LANES_7750 = setOf(\"PRESALE_SNIPE\")"))
        assertTrue(g.contains("if (lane in OPERATOR_RELEASED_LANES_7750) continue"))
        assertTrue(g.contains("OPERATOR_RELEASED_LANES_7750.filter { paused.remove(it) != null }"))
        assertTrue(g.contains("Field Manual §12"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7751_executor_plan_refusals_are_broken_down_by_lane_and_read() {
        val tp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
        val choke = tp.substringAfter("fun chokepointRefusal7742(").substringBefore("private const val CHOKEPOINT_RECENT_MS_7742")
        assertTrue(choke.contains("liveBlockReason(ts, lane, false, nowMs)?.let { return chokeRefused7751(lane, it, p != null) }"))
        assertTrue(tp.contains("executorRefused7751="))
        assertTrue(tp.contains("CanonicalLaneIdentity6506.canonical(lane)"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7752_exit_regret_compares_each_live_close_with_holding_to_sixty_minutes() {
        val r = com.lifecyclebot.engine.truth.ExitRegret7752
        assertEquals("TICK_PROFIT_LOCK", r.family("TICK_PROFIT_LOCK_peak3_now1"))
        assertEquals("STALE_FLAT_CULL", r.family("STALE_FLAT_CULL_7353"))
        assertEquals("UNKNOWN", r.family(""))
        // Sold at +2%; the token then doubled from the exit price: holding would have paid +104%.
        assertTrue(kotlin.math.abs(r.holdPct(2.0, 1.0, 2.0) - 104.0) < 1e-9)
        // Stopped at -10%; the token then fell another 50%: holding would have lost 55%.
        assertTrue(kotlin.math.abs(r.holdPct(-10.0, 1.0, 0.5) + 55.0) < 1e-9)
        val bus = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalFinalizedTradeBus6464.kt").readText()
        assertTrue(bus.contains("try { ExitRegret7752.onClose(env) } catch (_: Throwable) {}"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("com.lifecyclebot.engine.truth.ExitRegret7752.tick({ m ->"))
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.contains("Exit regret (§7752)"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7753_a_cell_negative_even_with_lost_marks_booked_flat_is_refused_live() {
        val l = com.lifecyclebot.engine.truth.CellProofLadder7731
        val neg = com.lifecyclebot.engine.truth.CellProofLadder7731.Tier.NEGATIVE
        val unp = com.lifecyclebot.engine.truth.CellProofLadder7731.Tier.UNPROVEN
        fun cell(n: Int, mean: Double, wr: Double, lost: Int) =
            com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.CellStat("c", n, mean, wr, 0.03, 1.0, lost)
        // 5.0.7749 sniper launch cell: n=494 net -16.1% wr 8% lost=1112 — negative even if every lost mark closed flat.
        assertEquals(neg, l.tierFor(cell(494, -16.1, 0.08, 1112)))
        assertTrue(l.lostFlatMeanPct7753(cell(494, -16.1, 0.08, 1112)) < -2.0)
        // 5.0.7749 shitcoin launch cell: n=940 net -10.5% wr 13% lost=1734.
        assertEquals(neg, l.tierFor(cell(940, -10.5, 0.13, 1734)))
        // A mildly negative cell that lost most marks stays unjudged: lost-flat reading is above the bar.
        assertEquals(unp, l.tierFor(cell(120, -3.5, 0.3, 400)))
        // A positive cell is never refused however many marks it lost.
        assertFalse(l.tierFor(cell(219, 13.8, 0.23, 507)) == neg)
        val tp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
        val choke = tp.substringAfter("fun chokepointRefusal7742(").substringBefore("private const val CHOKEPOINT_RECENT_MS_7742")
        assertTrue(choke.contains("CellProofLadder7731.liveBlockReason(ts, lane, false, nowMs)?.let { return chokeRefused7751(lane, it, false) }"))
        val lab = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(lab.contains("com.lifecyclebot.network.ParallelMarkFanout7088.curvePrices7392(missed7753)"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7754_planned_positions_exit_on_their_plan_not_on_lane_blind_percent_exits() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("private fun planOwnsExit7754(ts: com.lifecyclebot.data.TokenState, wouldFire: Boolean, catastrophic: Boolean, exitName: String, stopSide: Boolean = false): Boolean"))
        assertTrue(bot.contains("!planOwnsExit7754(ts, true, catastrophicConfirmed4485, \"TICK_FLOOR\", stopSide = true)"))
        assertTrue(bot.contains("!planOwnsExit7754(ts, true, false, \"RAPID_FLUID\", stopSide = true)"))
        assertTrue(bot.contains("if (pnlPct >= tpPct && !planOwnsExit7754(ts, true, false, \"RAPID_TP\"))"))
        assertTrue(bot.contains("\"MOONSHOT_\${sig.name}\""))
        // A confirmed catastrophe never defers to the plan.
        val helper = bot.substringAfter("private fun planOwnsExit7754(").substringBefore("\n    }\n")
        assertTrue(helper.contains("if (!wouldFire || catastrophic) return false"))
        // The plan's own exits are unchanged: structure stop, half at first target, trail, time stops.
        val tp = com.lifecyclebot.engine.truth.TradePlan7739
        val plan = com.lifecyclebot.engine.truth.TradePlan7739.Plan(com.lifecyclebot.engine.truth.TradePlan7739.Setup.LAUNCH_EARLY, -15.0, 50.0, 100.0, 0L)
        assertTrue(tp.exitFor(plan, -9.0, 2.0, 60_000L, false, 4.0) == null)
        assertTrue(tp.exitFor(plan, -16.0, 2.0, 60_000L, false, 4.0)!!.reason.startsWith("STRUCTURE_STOP_7739"))
        assertTrue(tp.exitFor(null, -3.0, 1.0, 46L * 60_000L, false, 4.0)!!.reason.startsWith("UNDERWATER_TIME_STOP_7739"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7755_runner_lanes_keep_their_stops_and_let_the_runner_half_ride_on_their_own_trail() {
        val tp = com.lifecyclebot.engine.truth.TradePlan7739
        val plan = com.lifecyclebot.engine.truth.TradePlan7739.Plan(com.lifecyclebot.engine.truth.TradePlan7739.Setup.LAUNCH_EARLY, -15.0, 50.0, 100.0, 0L)
        // Non-runner: the fixed target still takes the whole position.
        assertTrue(tp.exitFor(plan, 120.0, 120.0, 600_000L, false, 4.0, false)!!.reason.startsWith("PLAN_TARGET_7739"))
        // Runner at +300%: no fixed full target, no three-bar trail; the lane's trailing owns it.
        plan.firstTargetTaken = true
        assertTrue(tp.exitFor(plan, 300.0, 320.0, 600_000L, true, 4.0, true) == null)
        // Runner below its structure stop still exits on the plan.
        assertTrue(tp.exitFor(plan, -16.0, 2.0, 60_000L, false, 4.0, true)!!.reason.startsWith("STRUCTURE_STOP_7739"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val helper = bot.substringAfter("private fun planOwnsExit7754(").substringBefore("\n    }\n")
        assertTrue(helper.contains("if (runner && (stopSide || plan.firstTargetTaken)) return false"))
        assertTrue(bot.contains("val exitSignal = moonshotExitSignal7755(ts, currentPrice)"))
        assertTrue(bot.contains("sig == com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.TRAILING_STOP"))
        // V5.0.7955 — the lane's runner flag now reaches exitFor through the learned exit profile.
        assertTrue(bot.contains("ExitProfile7955.runnerExits7955(plan7955, RunnerExitProfile7277.isRunnerLane(pos.tradingMode)),"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7756_process_token_cycle_reads_moonshot_exits_through_one_helper_call() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val cycle = bot.substringAfter("private fun processTokenCycle(").substringBefore("\n    private fun ")
        assertTrue(cycle.contains("val exitSignal = moonshotExitSignal7755(ts, currentPrice)"))
        assertFalse(cycle.contains("planOwnsExit7754("))
        assertFalse(cycle.contains("com.lifecyclebot.v3.scoring.MoonshotTraderAI.checkExit(ts.mint, currentPrice)"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7757_each_plan_wait_is_labelled_and_a_read_proven_positive_stops_refusing() {
        val tp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
        // V5.0.7878 — both waits also pass the runner flag.
        assertTrue(tp.contains("return waitOrOverrule7757(ts, why, \"NO_PLAN_WAIT_7739:\$why:\${lr.why}\", nowMs, runner7878)"))
        assertTrue(tp.contains("return waitOrOverrule7757(ts, read.why, \"NO_PLAN_WAIT_7739:\${read.why}\", nowMs, runner7878)"))
        val helper = tp.substringAfter("private fun waitOrOverrule7757(").substringBefore("\n    }\n")
        assertTrue(helper.contains("ForwardReturnLabeler7731.observe(ts, key, false, reason, nowMs)"))
        // V5.0.7878/7948 — a paying runner cohort or a proven-positive cohort also overrules the wait.
        assertTrue(helper.contains("if (!runnerOverrule7878 && !cohortProven7948 && CellProofLadder7731.tierFor(stat) != CellProofLadder7731.Tier.POSITIVE) return reason"))
        // The read stands until its refused tokens prove positive on a hundred labels.
        val l = com.lifecyclebot.engine.truth.CellProofLadder7731
        val pos = com.lifecyclebot.engine.truth.CellProofLadder7731.Tier.POSITIVE
        fun st(n: Int, mean: Double, se: Double) = com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.CellStat("LANE|PLANWAIT_X", n, mean, 0.5, 0.05, se, 0)
        assertEquals(pos, l.tierFor(st(120, 4.0, 1.5)))
        assertFalse(l.tierFor(st(60, 9.0, 1.0)) == pos)
        assertFalse(l.tierFor(st(150, 1.5, 1.0)) == pos)
        assertTrue(tp.contains("waitProof7757="))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7758_the_pair_poll_writes_the_five_minute_tape_and_momentum_is_one_scale() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val cycle = bot.substringAfter("private fun processTokenCycle(").substringBefore("\n    private fun ")
        assertTrue(cycle.contains("applyPollFlow7758(ts, pair, evidenceAt7271)"))  // superseded by V5.0.8553 — the pair's own fetch time
        assertFalse(cycle.contains("val candleTxns = pair.candle.buysH1 + pair.candle.sellsH1"))
        val helper = bot.substringAfter("private fun applyPollFlow7758(").substringBefore("\n    }\n")
        assertTrue(helper.contains("TokenFacts.writeSnapshot(ts, TokenFacts.Field.SELL_PRESSURE_PCT, pair.sellsM5.toDouble() / m5 * 100.0, \"DEX_PAIR_POLL_M5\""))  // superseded by V5.0.8553 — through the store
        assertTrue(helper.contains("if (pair.priceChangeM5.isFinite()) TokenFacts.writeSnapshot(ts, TokenFacts.Field.CHANGE_5M_PCT, pair.priceChangeM5, \"DEX_PAIR_POLL\", TokenFacts.Rank.PROVIDER, evidenceAt8553)"))  // superseded by V5.0.8553 — finite-guarded, stamped at the fetch time   // V5.0.8084 — same finite-guarded write, now stamped
        assertTrue(helper.contains("ts.tokenMap.volume1hUsd = pair.candle.volumeH1"))
        val api = java.io.File("src/main/kotlin/com/lifecyclebot/network/DexscreenerApi.kt").readText()
        assertTrue(api.contains("priceChangeM5    = p.optJSONObject(\"priceChange\")"))
        val orch = java.io.File("src/main/kotlin/com/lifecyclebot/engine/DataOrchestrator.kt").readText()
        assertFalse(orch.contains("ts.momentum = (50.0 + chg6852 * 2.0)"))
        assertTrue(orch.contains("ts.momentum = chg6852.coerceIn(-100.0, 1000.0)"))
        // Defaults keep a synthesised pair tape-less.
        val pi = com.lifecyclebot.network.PairInfo("p", "S", "N", "u", com.lifecyclebot.data.Candle(ts = 1L, priceUsd = 1.0, marketCap = 1.0, volumeH1 = 0.0, volume24h = 0.0))
        assertEquals(-1, pi.buysM5)
        assertFalse(pi.priceChangeM5.isFinite())
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7759_exits_see_corroborated_losses_and_the_sweep_tp_and_peak_lock_defer_to_the_plan() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("if (offRouteLossCorroborated7759(ts.mint, livePrice, pos.entryPrice, onRouteAgeMs)) return livePrice"))
        val helper = ex.substringAfter("private fun offRouteLossCorroborated7759(").substringBefore("\n    }\n")
        assertTrue(helper.contains("ForwardReturnLabeler7731.basisSuspect7738(entryPrice, livePrice)"))
        assertTrue(helper.contains("val silent = onRouteAgeMs >= 60_000L")) // V5.0.7884 — was 180 s
        assertTrue(ex.contains("SWEEP_TP_DEFERRED_TO_PLAN_7759"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("val peakDrawdown = lockBreached && com.lifecyclebot.engine.truth.TradePlan7739.planFor(ts.mint, ts.position.entryTime) == null"))
        // A 30% drop is not a basis artefact; a 50x jump is.
        assertFalse(com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.basisSuspect7738(1.0, 0.7))
        assertTrue(com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.basisSuspect7738(1.0, 0.01))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7760_the_risk_stack_sizes_down_to_the_minimum_executable_and_no_wallet_quota_lifts_it_back() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val fn = ex.substringAfter("private fun realisticEntrySize6867(").substringBefore("private fun applyKellyCap(")
        assertFalse(fn.contains("val desired = maxOf(requestedSol, walletTarget, minRealistic)"))
        assertTrue(fn.contains("val desired = maxOf(requestedSol, minRealistic).coerceAtMost(cap)"))
        assertTrue(fn.contains("WALLET_TARGET_LIFT_DECLINED_7760"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7761_one_regime_market_regime_ai_mirrors_regime_detector_and_regime_is_not_counted_twice() {
        val mr = java.io.File("src/main/kotlin/com/lifecyclebot/engine/MarketRegimeAI.kt").readText()
        assertTrue(mr.contains("fun getCurrentRegime(): Regime = authority7761()"))
        assertTrue(mr.contains("RegimeDetector.Regime.DUMP -> Regime.BEAR"))
        assertTrue(mr.contains("fun getPositionSizeMultiplier(): Double = getCurrentRegime().positionSizeMultiplier"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertFalse(ex.contains("val regimeMult = com.lifecyclebot.engine.MarketRegimeAI.getPositionSizeMultiplier()"))
        assertTrue(ex.contains("val regimeSizeMult = 1.0"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7762_cashgen_reads_its_own_record_and_socket_active_tokens_still_get_a_cycle() {
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveBreakEvenGuard.kt").readText()
        assertTrue(g.contains("\"CASHGEN\" -> setOf(\"CASHGEN\", \"TREASURY\")"))
        assertFalse(g.contains("\"CASHGEN\" -> setOf(\"TREASURY\")"))
        val o = java.io.File("src/main/kotlin/com/lifecyclebot/engine/DataOrchestrator.kt").readText()
        val fn = o.substringAfter("fun shouldPoll(mint: String): Boolean {").substringBefore("\n    }\n")
        assertTrue(fn.contains("if (now - last < 15_000L) return false"))
        assertTrue(fn.contains("lastWsCycleAllowedMs7762[mint] = now"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7763_bundle_dev_wallet_holder_inputs_and_moonshot_signals_reach_their_readers() {
        val sc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenSafetyChecker.kt").readText()
        assertTrue(sc.contains("BundleDetector.cachedFresh7763(mint)"))
        // superseded by V5.0.8418 — the safety check's first-block request now goes through BundleScanScope8418, which
        // scans at once a coin that reached scoring and otherwise defers the same BundleDetector.requestAsync7763 call to it.
        assertTrue(sc.contains("BundleScanScope8418.requestOrDefer8418(mint, symbol, cfg().heliusApiKey)"))
        assertTrue(java.io.File("src/main/kotlin/com/lifecyclebot/engine/BundleScanScope8418.kt").readText()
            .contains("BundleDetector.requestAsync7763(mint, symbol, key)"))
        assertFalse(sc.contains("val bundleRisk = \"UNKNOWN\""))
        val bd = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BundleDetector.kt").readText()
        assertTrue(bd.contains("if (inFlight7763.size >= 4 || !inFlight7763.add(mint)) return"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("devWallet = shitcoinEvidence8527.devWallet,") && java.io.File("src/main/kotlin/com/lifecyclebot/engine/SpecialistInputParity8527.kt").readText().contains("ts.tokenMap.creatorOrDevWallet.takeIf { it.isNotBlank() } ?: OperatorRegistry.getDevWallet(ts.mint)"))
        assertFalse(bot.contains("devWallet = null,  // Dev wallet tracking not yet implemented"))
        assertTrue(bot.contains("holderChange24h = holderChange7764(ts),"))
        assertTrue(bot.contains("if (ts.holderDataResolved && ts.holderGrowthRate != 0.0) ts.holderGrowthRate.toInt() else null"))
        assertTrue(bot.contains("ts.tokenMap.creatorOrDevWallet = it"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("EarlyMoonshotHunter6415.takeSignalsAtEntry7764(ts.mint) ?: setOf(\"MCAP_SUB_25K\")"))
        val h = com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415
        assertTrue(h.takeSignalsAtEntry7764("none_7764") == null)
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7764_one_outcome_class_and_one_sniper_lane_across_the_stats() {
        val c = "com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576"
        for (f in listOf("BleederMemoryRouter.kt", "StrategyTelemetry.kt", "RegimeDetector.kt", "LiveProbabilityEngine.kt")) {
            val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/$f").readText()
            assertTrue(f, src.contains("$c.classifyReadonly(it.pnlPct)"))
        }
        val th = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        assertTrue(th.contains("upper.contains(\"PRESALE\") -> \"PROJECT_SNIPER\""))
        assertEquals("PROJECT_SNIPER", com.lifecyclebot.engine.TradeHistoryStore.normalizeTradeModeName("PRESALE_SNIPE"))
        assertEquals("PROJECT_SNIPER", com.lifecyclebot.engine.TradeHistoryStore.normalizeTradeModeName("PROJECT_SNIPER"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("val toxicPresale = (capitalLane == \"PROJECT_SNIPER\" || capitalLane == \"PRESALE_SNIPE\")"))
        assertEquals(com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.Class.LOSS, com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.classifyReadonly(-1.0))
        assertEquals(com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.Class.BREAKEVEN, com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.classifyReadonly(0.3))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7765_helius_log_stream_subscribes_one_mint_each_and_emits_the_real_mint() {
        val h = java.io.File("src/main/kotlin/com/lifecyclebot/network/HeliusWebSocket.kt").readText()
        assertTrue(h.contains("val mentions = listOf(mint)"))
        assertFalse(h.contains("val mentions = mints + programIds"))
        assertTrue(h.contains("subscriptionToMint7765[sub] = mint"))
        val logs = h.substringAfter("\"logsNotification\" -> {", "").substringBefore("\"accountNotification\" -> {", "")
        val mintLookup = logs.indexOf("val mint8397 = subscriptionToMint7765[params.optInt(\"subscription\", -1)].orEmpty()")
        val parse = logs.indexOf("parseLogsNotification(value, mint8397, result.optJSONObject(\"context\")?.optLong(\"slot\") ?: 0L)")
        assertTrue("each notification is parsed with the mint belonging to its server subscription", mintLookup in 0 until parse)
        assertFalse(h.contains("onSwap(\"\", "))
        assertTrue(h.contains("b.copyOfRange(8, 40).contentEquals(mintBytes)"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7766_one_round_trip_cost_and_one_launch_age_rule() {
        val fm = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/FieldManual7715.kt").readText()
        assertTrue(fm.contains("fun roundTripCostPct7766(sizeSol: Double, sizeUsd: Double, liquidityUsd: Double): Double"))
        // 0.04 SOL into $4k liquidity at $120/SOL: 1% venue + 1.025% priority (7768) + 1% slippage + 0.48% impact.
        val c = com.lifecyclebot.engine.truth.FieldManual7715.roundTripCostPct7766(0.04, 4.8, 4_000.0)
        assertTrue(c > 3.4 && c < 3.6)
        val be = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LiveBreakEvenGuard.kt").readText()
        assertTrue(be.contains("return roundTripCostPct + givebackBufferPct + minProfitBufferPct"))
        val sp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneShadowProof7307.kt").readText()
        assertTrue(sp.contains("FieldManual7715.roundTripCostPct7766(sizeSol,"))
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(bot.contains("planCostPct7766(ts),"))
        val bt = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalTokenBirthTime7440.kt").readText()
        assertTrue(bt.contains("fun launchAgeMs7767(ts: TokenState, nowMs: Long = System.currentTimeMillis()): Long?"))
        val lp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchPhaseAuthority7401.kt").readText()
        assertTrue(lp.contains("CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs) ?: Long.MAX_VALUE"))
        val fl = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/FreshLaunchSelector7737.kt").readText()
        assertTrue(fl.contains("CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs)"))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("val stale7385 = ageSecs7385 == null || ageSecs7385 > LIVE_SNIPER_MAX_AGE_SECS_7385"))
        assertEquals(java.io.File("../../AATE_VERSION").readText().trim(), java.io.File("../AATE_VERSION").readText().trim())
        assertTrue(java.io.File("../../AATE_VERSION").readText().trim().matches(Regex("5\\.0\\.\\d{4}")))
    }

    @Test
    fun V5_0_7768_v3_reject_frees_ticket_true_priority_fee_dust_latch() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        // The V3 refusal is now terminal (no paper retry owner) and still frees the authorizer ticket.
        assertTrue(bot.contains("try { ExecutableOpenGate.terminalizeAttempt6514(auth.attemptId, ts.mint, \"CORE\") } catch (_: Throwable) {}"))
        assertTrue(bot.contains("try { TradeAuthorizer.releasePosition(ts.mint, \"CORE_NATIVE_FDG_REFUSED_8527\","))
        // 0.024 SOL into $20k: 1% venue + ~1.7% priority + 1% slippage + small impact stays under half of TREASURY's 12%.
        val c = com.lifecyclebot.engine.truth.FieldManual7715.roundTripCostPct7766(0.024, 3.6, 20_000.0)
        assertTrue(c < 6.0)
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("com.lifecyclebot.engine.sell.DustBagLatch7768.held(ts.mint)"))
        assertTrue(ex.contains("com.lifecyclebot.engine.sell.DustBagLatch7768.latch(ts.mint)"))
        com.lifecyclebot.engine.sell.DustBagLatch7768.latch("DUSTMINT7768", 1_000L)
        assertTrue(com.lifecyclebot.engine.sell.DustBagLatch7768.held("DUSTMINT7768", 2_000L))
        assertFalse(com.lifecyclebot.engine.sell.DustBagLatch7768.held("DUSTMINT7768", 1_000L + 11L * 60_000L))
    }

    @Test
    fun V5_0_7769_launch_runners_are_booked_and_judged_on_four_hours() {
        val lab = com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
        // $6.4k -> $1.92M: price and market cap both 300x, well clear of the SOL/USD factor.
        // (A 187x run at SOL $150 sits inside the +/-25% SOL-basis band, so it is now refused.)
        assertTrue(lab.runCorroborated7769(1.0e-6, 3.0e-4, 6_400.0, 1_920_000.0, 150.0))
        // a 150x price jump with a flat market cap is a basis error
        assertFalse(lab.runCorroborated7769(1.0e-6, 1.5e-4, 6_400.0, 6_500.0, 150.0))
        // the SOL/USD factor itself stays a basis error even if the cap agrees
        assertFalse(lab.runCorroborated7769(1.0e-6, 1.5e-4, 6_400.0, 960_000.0, 150.0))
        assertFalse(lab.runCorroborated7769(1.0e-6, 1.87e-4, 0.0, 1_200_000.0, 150.0))
        val ladder = com.lifecyclebot.engine.truth.CellProofLadder7731
        val neg60 = com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.CellStat("c", 300, -6.0, 0.14, 0.04, 1.0, 50)
        assertEquals(com.lifecyclebot.engine.truth.CellProofLadder7731.Tier.NEGATIVE, ladder.tierFor(neg60))
        val pays240 = neg60.copy(n240 = 40, meanNet240Pct = 12.0)
        assertEquals(com.lifecyclebot.engine.truth.CellProofLadder7731.Tier.UNPROVEN, ladder.tierFor(pays240))
        val sniper = java.io.File("src/main/kotlin/com/lifecyclebot/v3/scoring/ProjectSniperAI.kt").readText()
        assertTrue(sniper.contains("CanonicalTokenBirthTime7440.launchAgeMs7767(ts)"))
    }

    @Test
    fun V5_0_7770_birth_is_never_the_first_sighting_and_the_earliest_wins() {
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertFalse(bot.contains("creationTimeMs = ts.addedToWatchlistAt.takeIf { it > 0L },"))
        val meta = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TokenMetaCache.kt").readText()
        assertTrue(meta.contains("(e.creationTimeMs < MIN_BIRTH_MS_7770 || creationTimeMs < e.creationTimeMs)"))
        val birth = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalTokenBirthTime7440.kt").readText()
        assertTrue(birth.contains("compareBy<Resolution>({ it.birthMs }, { sourceRank7770(it.source) })"))
        val hyd = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TokenBirthHydrator7441.kt").readText()
        assertTrue(hyd.contains("if (state.pages >= MAX_PAGES_7770)"))
    }
    @Test
    fun V5_0_7772_exploration_slot_spent_on_final_allow_and_not_held_by_recovered_bags() {
        val lsa = com.lifecyclebot.engine.truth.LaneScoreAdmission7308
        assertFalse(lsa.holdsExplorationSlot7772("WALLET_RECOVERED"))
        assertTrue(lsa.holdsExplorationSlot7772("SHITCOIN"))
        val now = 50_000_000L
        lsa.record("EXPLMINT7772", "SHITCOIN", 40.0, exploration = true, nowMs = now)
        // a record alone no longer spends the lane's slot
        assertTrue(lsa.runnerSlotFree("SHITCOIN", 0, 0L, now + 1_000L))
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LaneScoreAdmission7308.kt").readText()
        assertTrue(src.contains("holdsExplorationSlot7772(it.lane) && !isProven("))
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("LaneScoreAdmission7308.confirmExecution7772(ts.mint, canonicalPrimaryLane6658, candidateVersion7623)"))
    }

    @Test
    fun V5_0_7773_helius_trades_feed_the_tape_and_specialists_trade_on_their_own_score() {
        val w = com.lifecyclebot.engine.WhaleDetector
        assertEquals(75.0, w.tapeBuyPressure7773(3, 1, 75.0)!!, 1e-9)
        assertTrue(w.tapeBuyPressure7773(1, 1, 90.0) == null)
        assertTrue(w.tapeBuyPressure7773(5, 0, Double.NaN) == null)
        val orch = java.io.File("src/main/kotlin/com/lifecyclebot/engine/DataOrchestrator.kt").readText()
        assertTrue(orch.contains("onHeliusTrade7773(mint, wallet, safeSol, isBuy)"))
        assertTrue(orch.contains("if (System.currentTimeMillis() - pp < PUMPPORTAL_PRIORITY_MS_7773) return"))
        assertTrue(orch.contains("Field.BUY_PRESSURE_PCT, bp, \"TAPE_FLOW_7401\""))  // superseded by V5.0.8553 — the write goes through the one store (TokenFacts)
        val fdg = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(fdg.contains("val laneProvenForLive7307 = config.paperMode || laneScoreClears7307 || laneProven7308(floorLane7266)"))
    }

    @Test
    fun V5_0_7774_owner_must_want_the_trade_no_probe_halving_no_unroutable_paper_crypto() {
        val lec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneExecutionCoordinator.kt").readText()
        assertTrue(lec.contains("private fun nativeRefused7774(mint: String, lane: String): Boolean"))
        assertTrue(lec.contains("lanes = willing7774.ifEmpty { qualified7620.ifEmpty { listOf(laneUpper) } }"))
        assertTrue(lec.contains("PRESEAL_OWNER_NATIVE_REFUSED_REELECTED_7774"))
        val fm = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/FieldManual7715.kt").readText()
        assertTrue(fm.contains("        val mult = 1.0"))
        val alt = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        assertTrue(alt.contains("isPaperMode.get() && signal.isDynamic && route?.mint == null && route?.executable != true"))
    }
    @Test
    fun V5_0_7775_lane_record_raises_its_own_bar_continuously_and_labels_count_as_evidence() {
        val d = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneExpectancyDamper.kt").readText()
        assertTrue(d.contains("return ((1.0 - m) * ADMISSION_DELTA_PER_UNIT_7775).coerceIn(0.0, 25.0)"))
        assertTrue(d.contains("if (!m.isFinite() || m >= 1.0) return 0.0"))
        assertTrue(d.contains("val evidence6715 = maxOf(com.lifecyclebot.engine.truth.EvidenceMaturity7277.weight(m.trades), labelEvidence7775)"))
        assertTrue(d.contains("if (!closeMeanPct.isFinite() || closeMeanPct >= 0.0) return 0.0"))
    }

    @Test
    fun V5_0_7776_live_closes_teach_bad_token_memory_and_signed_buys_teach_learners() {
        val bus = com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450
        // 1 SOL for 1,000,000 tokens (6 decimals) at $150/SOL -> $0.00015 a token.
        assertTrue(bus.basisAgrees7776(1.0, java.math.BigInteger("1000000000000"), 6, 0.00015, 150.0))
        // the 7720 shape: implied price far from the recorded entry -> still excluded
        assertFalse(bus.basisAgrees7776(1.0, java.math.BigInteger("1000000000000"), 6, 0.0015, 150.0))
        assertFalse(bus.basisAgrees7776(0.0, java.math.BigInteger("1000000000000"), 6, 0.00015, 150.0))
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("com.lifecyclebot.engine.truth.LiveEducationAudit7776.onTradingMemoryLive(win = false)"))
        assertTrue(ex.contains("com.lifecyclebot.engine.truth.LiveEducationAudit7776.onTradingMemoryLive(win = true)"))
        val phc = java.io.File("src/main/kotlin/com/lifecyclebot/engine/PipelineHealthCollector.kt").readText()
        assertTrue(phc.contains("Live education (§7776)"))
    }

    @org.junit.Test
    fun `V5_0_7781 discipline verdicts size down in liveBuy instead of vetoing doBuy`() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        // V5.0.7835 — doBuy executes the sealed ticket size; the discipline size-down
        // (pause / lane timeout / scanner bridge -> 0.35x) lives only in liveBuy.
        val doBuy = ex.substringAfter("internal fun doBuy(").substringBefore("val isPaperMode = isPaperRT()")
        assertTrue(doBuy.contains("val effSol = requireNotNull(dispatchIntent7835).resolvedSize"))
        assertFalse(doBuy.contains("\"DISCIPLINE_VETO_V4132\""))
        assertFalse(doBuy.contains("Discipline veto:"))
        assertTrue(doBuy.contains("RUG_BLACKLIST_VETO_V4133"))
        assertTrue(ex.contains("disciplineRecoverySizeMultiplier4460 = 0.35"))
        assertTrue(ex.contains("else               -> \"SCANNER_BRIDGE_VETO\""))
        assertTrue(ex.contains("path=liveBuy.enter sizeMult=0.35 action=continue_to_live_buy"))
    }

    @org.junit.Test
    fun `V5_0_7781 reset all learning clears every learning store and finishes at boot`() {
        val names = com.lifecyclebot.engine.truth.LearningResetSweep7781.LEARNING_PREFS_7781
        for (n in listOf("live_pause_button", "lane_timeout_gate", "forward_return_labeler_7731",
                "lane_shadow_proof_7307", "aate_oracle_edge_proof_7287", "token_win_memory", "trade_history_store")) {
            assertTrue(n, names.contains(n))
        }
        for (n in listOf("rug_mint_blacklist", "rugged_contracts", "banned_tokens", "position_persistence_v1",
                "bot_config", "bot_paper_wallet", "cash_generation_ai_state", "canonical_finality_6486",
                "fill_lot_ledger_6344", "trading_memory")) {
            assertFalse(n, names.contains(n))
        }
        val sweep = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LearningResetSweep7781.kt").readText()
        // 8093 (owner): the economic journal is an audit trail; a reset begins a new journal cohort instead of deleting it.
        assertTrue(sweep.contains("JournalCohort6389.beginNewCohort(generation)"))
        assertFalse(sweep.contains("z(\"JOURNAL\") { com.lifecyclebot.engine.TradeHistoryStore.clearAllTrades() }"))
        assertTrue(sweep.contains("TradingMemory.clearLearned7781()"))
        val app = java.io.File("src/main/kotlin/com/lifecyclebot/AATEApp.kt").readText()
        assertTrue(app.indexOf("LearningResetSweep7781.applyPendingAtBoot") in 1 until app.indexOf("TradeHistoryStore.init(this)"))
        val ui = java.io.File("src/main/kotlin/com/lifecyclebot/ui/BehaviorActivity.kt").readText()
        assertTrue(ui.contains("LearningResetSweep7781.requestFullReset(this)"))
        val tm = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradingMemory.kt").readText()
        val learned = tm.substringAfter("fun clearLearned7781()").substringBefore("fun clearAll()")
        assertFalse(learned.contains("creatorBlacklist.clear()"))
        assertFalse(learned.contains("rugPatterns.clear()"))
    }

    @org.junit.Test
    fun `V5_0_7782 home screen books every realized sell leg per position like the journal`() {
        fun row(side: String, pid: String, pnl: Double, ts: Long, lane: String) = com.lifecyclebot.data.Trade(
            side = side, mode = "live", sol = 0.04, price = 1.0, ts = ts, pnlSol = pnl, netPnlSol = pnl,
            mint = "M$pid", tradingMode = lane, positionId = pid, entryCostSol = 0.043,
        )
        val raw = listOf(
            row("PARTIAL_SELL", "p1", -0.0058, 2L, "STANDARD"),
            row("SELL", "p2", -0.0087, 3L, "WALLET_RECOVERED"),
            row("BUY", "p1", 0.0, 1L, "STANDARD"),
        )
        val rows = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.accountRows7782(raw)
        assertEquals(2, rows.size)
        val snap = com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.reduce(rows, "live", true)
            .getValue(com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.PORTFOLIO)
        assertEquals(2, snap.trades)
        assertEquals(2, snap.losses)
        assertEquals(-0.0145, snap.realizedPnlSol ?: 0.0, 1e-9)
        assertEquals(com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN,
            com.lifecyclebot.engine.truth.AssetClass.fromLane("WALLET_RECOVERED"))
        val main = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        assertFalse(main.contains("DeskPerformanceAuthority6648.snapshot("))
    }

    @org.junit.Test
    fun `V5_0_7783 an admitted trade plan is the executor buy zone and invalidation`() {
        val cs = java.io.File("src/main/kotlin/com/lifecyclebot/engine/CommonSenseTradePlaybook.kt").readText()
        // V5.0.7790 reads the plan once (after true hard safety) and V5.0.7807 mirrors it in
        // preTicketRiskRewardPoor7807; the admission as buy zone is still the plan7783 step.
        assertTrue(cs.indexOf("TRUE_HARD_SAFETY_OR_HOLDER_RISK") < cs.indexOf("val plan7790 = try { com.lifecyclebot.engine.truth.TradePlan7739.freshPlan7783("))
        val planAt = cs.indexOf("val plan7783 = plan7790")
        assertTrue(planAt > 0)
        assertTrue(planAt < cs.indexOf("return deny(\"NO_LOGICAL_BUY_ZONE\""))
        assertTrue(planAt < cs.indexOf("return deny(\"RISK_REWARD_POOR\""))
        assertTrue(cs.indexOf("TRUE_HARD_SAFETY_OR_HOLDER_RISK") < planAt)
        assertTrue(cs.indexOf("LIFECYCLE_DANGER_NON_MANIPULATED_7425\",") < planAt)
        assertTrue(cs.indexOf("return deny(\"SAFETY_OR_HOLDER_RISK\"") < planAt)
        val tp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TradePlan7739.kt").readText()
        assertTrue(tp.contains("fun freshPlan7783(mint: String"))
        assertTrue(com.lifecyclebot.engine.truth.TradePlan7739.freshPlan7783("NO_SUCH_MINT_7783") == null)
    }

    @org.junit.Test
    fun `V5_0_7784 live lanes are sized not paused and partial legs are not streak trades`() {
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneAutoPauseGuard.kt").readText()
        val skip = g.indexOf("LANE_AUTO_PAUSE_SIZED_NOT_PAUSED_7784")
        assertTrue(skip > 0)
        // The first PauseState( in the file is the persisted-pause restore in ensureLoaded();
        // the live skip must precede the pause the evaluator would otherwise create.
        assertTrue(g.indexOf("paused[lane] = PauseState(", skip) > skip)
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val partial = ex.substringAfter("if (_fanoutSide.equals(\"PARTIAL_SELL\", true)) {").substringBefore("PARTIAL_SELL_MOVEMENT_FANOUT_6041")
        assertTrue(partial.contains("PARTIAL_LEG_NOT_COUNTED_AS_STREAK_TRADE_7784"))
        assertFalse(partial.contains("ToxicModeCircuitBreaker.recordLoss"))
        assertFalse(partial.contains("TradingCopilot.recordTradeForAsset"))
        assertFalse(partial.contains("BehaviorAI.recordTradeForAsset"))
    }

    @org.junit.Test
    fun `V5_0_7785 terminal live SELL row carries the closed quantity and no phantom remainder`() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val start = ex.indexOf("val trade = LiveTerminalJournal9325.create(")
        assertTrue(start >= 0)
        val end = ex.indexOf("recordTrade(ts, trade)", start)
        assertTrue(end > start)
        val row = ex.substring(start, end)
        assertTrue(row.contains("position = pos"))
        assertTrue(row.contains("mint = ts.mint"))
        assertTrue(row.contains("signature = sig"))
        assertTrue(row.contains("capture = nativeCompletion8527"))
        // The existing journal owner now carries the terminal receipt; stale native
        // quantity after partials must not replace that already-applied final slice.
        val mint = "synthetic-terminal-7785"
        val pid = "LIVE:$mint:original-lot"
        val signature = "synthetic-terminal-7785-signature"
        val before = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position(
            positionId = pid, mode = "live", mint = mint, symbol = "SYNTHETIC", lane = "EXPRESS",
            runId = "fixture", openedAtMs = 1_000L, entryCostSol = 0.08,
            remainingQtyRaw = java.math.BigInteger("3750000"),
            originalQtyRaw = java.math.BigInteger("10000000"), soldCostBasisSol = 0.05,
            realizedPnlSol = 0.02, realizedProceedsSol = 0.07, feesSol = 0.0,
            tokenDecimals = 6,
            lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED,
            lastMutationMs = 2_000L, quarantineReason = "",
        )
        val after = before.copy(remainingQtyRaw = java.math.BigInteger.ZERO,
            soldCostBasisSol = 0.08, realizedPnlSol = 0.02899,
            realizedProceedsSol = 0.109, feesSol = 0.00001,
            lifecycle = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED,
            lastMutationMs = 3_000L)
        val capture = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527().apply {
            recordApplied8527(before, after, "SELL:$pid:$signature")
        }
        val pos = com.lifecyclebot.data.Position(positionId = pid, isPaperPosition = false,
            entryTime = 1_000L, qtyToken = 10.0, costSol = 0.08, tradingMode = "EXPRESS")
        fun terminal(c: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527) =
            com.lifecyclebot.engine.LiveTerminalJournal9325.create(mint, pos, 0.039, 1.04, 3_050L,
                "SYNTHETIC_TERMINAL", 0.009, 30.0, signature, 0.00001, 0.00899, c)
        val applied = terminal(capture)
        assertEquals(pid, applied.positionId)
        assertEquals(3.75, applied.soldQtyToken, 0.0)
        assertEquals(0.0, applied.remainingQtyToken, 0.0)
        assertEquals(java.math.BigInteger("10000000"), applied.entryRawQty)
        assertEquals(java.math.BigInteger("3750000"), applied.canonicalConsumedRaw)
        assertEquals(java.math.BigInteger.ZERO, applied.remainingRawQty)
        assertTrue(com.lifecyclebot.engine.LiveTerminalJournal9325.hasAppliedTerminalWitness(applied))
        val fallback = terminal(com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527())
        assertEquals(pos.qtyToken, fallback.soldQtyToken, 0.0)
        assertEquals(0.0, fallback.remainingQtyToken, 0.0)
        assertEquals(pos.positionId, fallback.positionId)
        assertEquals(java.math.BigInteger.ZERO, fallback.canonicalConsumedRaw)
        assertFalse(com.lifecyclebot.engine.LiveTerminalJournal9325.hasAppliedTerminalWitness(fallback))
        val th = java.io.File("src/main/kotlin/com/lifecyclebot/engine/TradeHistoryStore.kt").readText()
        assertFalse(th.contains("(entryQty * (row.sol / entryCost))"))
        assertFalse(th.contains("(entryQty * (t.sol / entryCost))"))
        assertTrue(ex.contains("val correctedRemaining = if (tradeWithMint.side.equals(\"SELL\", true)) 0.0"))
    }

    @org.junit.Test
    fun `V5_0_7786 forward labels are the lane prior from trade one`() {
        val d = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LaneExpectancyDamper.kt").readText()
        val prior = d.substringAfter("V5.0.7786 — trade one starts").substringBefore("return out")
        assertTrue(prior.contains("ForwardReturnLabeler7731.laneStatFor7737(lane)"))
        assertTrue(prior.contains("st.n60 < LABEL_PRIOR_MIN_N_7786"))
        assertTrue(prior.contains("liveMean >= 0.0) continue"))
        assertTrue(prior.contains("st.meanNet240Pct >= 0.0) continue"))
        assertTrue(prior.contains("minOf(out[lane] ?: 1.0, prior)"))
        assertTrue(d.contains("coerceIn(MIN_MULT, 1.0)"))
        val floor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalEntryFloor7266.kt").readText()
        assertTrue(floor.contains("LaneExpectancyDamper.admissionScoreFloorDelta(lane)"))
    }

    @org.junit.Test
    fun `V5_0_7787 decoded Helius pump trades mark held positions`() {
        val o = java.io.File("src/main/kotlin/com/lifecyclebot/engine/DataOrchestrator.kt").readText()
        val hook = o.substringAfter("V5.0.7787 — a decoded pump.fun TradeEvent").substringBefore("onLargeWalletMove")
        assertTrue(hook.contains("wallet.isNotBlank() && tokenAmt.isFinite() && tokenAmt > 0.0"))
        assertTrue(hook.contains("position?.isOpen == true"))
        assertTrue(hook.contains("ProofDataSwapTape8144.noteHelius8144("))
        val b = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(b.contains("TradeTape8100.setOnExecutedTrade { mint, trade ->"))
        assertTrue(b.contains("applyPumpTradeMark7278(mint, trade.priceSol, 0.0,"))
    }

    @org.junit.Test
    fun `V5_0_7793 a chain-confirmed failed sell releases the closing lock at once`() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val settle = ex.substringAfter("V5.0.7793 — a job the chain confirmed FAILED").substringBefore("settleLiveAttempt7317(pid, txMayLand, reason)")
        assertTrue(settle.contains("SellJobStatus.FAILED_FINAL"))
        assertTrue(settle.contains("SellJobStatus.FAILED_RETRYABLE"))
        assertTrue(settle.contains("val txMayLand = job != null && !jobDead7793"))
        val led = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/PositionStateLedger6454.kt").readText()
        val order = led.substringAfter("if (prior == Lifecycle.CLOSING &&").substringBefore(") {")
        assertTrue(order.indexOf("recoverDeadLiveClosing7793") in 0 until order.indexOf("recoverStaleLiveClosing7146"))
        assertTrue(led.contains("LIVE_TERMINAL_DEAD_JOB_CLOSING_RELEASED_7793"))
    }

    @org.junit.Test fun sealDoesNotStampMarkRejectWithoutASealedMark7805() {
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        org.junit.Assert.assertTrue(gate.contains("if (markReady7803) ToolkitSignalSheet.recordDeskStage("))
        org.junit.Assert.assertFalse(gate.contains("if (markReady7803) \"MARK_READY\" else \"MARK_REJECT\""))
        org.junit.Assert.assertTrue(gate.contains("SPECIALIST_CANONICAL_MARK_REJECT_7803"))
    }

    @org.junit.Test fun bundle7807KeepsProtectiveInventoryExitClassAndRiskPolicyWired() {
        val base = "src/main/kotlin/com/lifecyclebot/engine/"
        val auth = java.io.File(base + "truth/CanonicalPositionAuthority6441.kt").readText()
        org.junit.Assert.assertTrue(auth.contains("fun protectiveInventory7807("))
        val ex = java.io.File(base + "Executor.kt").readText()
        org.junit.Assert.assertTrue(ex.contains("protectLandedLiveBuy7807"))
        org.junit.Assert.assertTrue(ex.contains("LiveRiskPolicy7807"))
        org.junit.Assert.assertTrue(java.io.File(base + "sell/ProtectiveExitClass7807.kt").exists())
        val bs = java.io.File(base + "BotService.kt").readText()
        org.junit.Assert.assertTrue(bs.contains("startResidentHunters7807()"))
        org.junit.Assert.assertEquals(0.08, com.lifecyclebot.engine.truth.LiveRiskPolicy7807.hardPerTradeRiskCapFracForTest7807(0.15), 1e-9)
        org.junit.Assert.assertEquals(0.04, com.lifecyclebot.engine.truth.LiveRiskPolicy7807.hardPerTradeRiskCapFracForTest7807(2.0), 1e-9)
    }

    @org.junit.Test fun finalDecisionGateEvaluateStaysAtThe7806BytecodeShape7808() {
        // 5.0.7807 crashed at startup: ART rejected FinalDecisionGate (VerifyError in
        // evaluate) after one extra call was added to that oversized method. Keep it lean.
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        org.junit.Assert.assertFalse(g.contains("ProviderEvidence7807"))
        org.junit.Assert.assertTrue(g.contains("blockReason = \"HARD_BLOCK_ZERO_LIQUIDITY\""))
    }

    @org.junit.Test fun oversizedMethodVerifierBudgetIsARequiredGate7809() {
        // 5.0.7807 VerifyError: one call added inside FinalDecisionGate.evaluate crashed boot.
        val wf = java.io.File("../../.github/workflows/build.yml").readText()
        org.junit.Assert.assertTrue(wf.contains("python3 ci/oversized_method_budget_7809.py"))
        val base = java.io.File("../ci/oversized_method_budget_7809.json").readText()
        org.junit.Assert.assertTrue(base.contains("FinalDecisionGate.kt::evaluate#0"))
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        org.junit.Assert.assertTrue(g.contains("baseEntrySignal7243 !in setOf(\"BUY\", \"EXECUTE\") && effectiveEntryScore7292 < waitFloor7266"))
    }
    @Test
    fun V5_0_7836_stop_alias_freshness_reaches_shared_sell_without_safety_override_loss() {
        val veto = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/MissingMarkExitVeto6835.kt").readText()
        val executor = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(veto.contains("STOP_LOSS_ALIAS_7836.containsMatchIn(reason)"))
        assertTrue(executor.contains("freshnessChecked7836: Boolean = false, expectedPositionId8521: String? = null): SellResult {"))
        assertTrue(executor.contains("return paperSell(ts, reason, tradeId, freshnessChecked7836 = true, expectedPositionId8521 = expectedPositionId8521)"))
        assertTrue(executor.contains("if (!selectedPositionMatches8521(ts, expectedPositionId8521, true)) return SellResult.FAILED_RETRYABLE"))
        assertTrue(veto.contains("val priceBased = !independentSafety &&"))
        assertTrue(veto.contains("markAgeMs > MARK_MAX_AGE_MS"))
        assertTrue(executor.contains("val checked8521 = freshExitDecision8521(ts, reason)"))
        assertTrue(executor.contains("MARK_UNTRUSTED_6882"))
        assertTrue(executor.indexOf("val checked8521 = freshExitDecision8521(ts, reason)") <
            executor.indexOf("PaperPositionCloseAuthority.markCloseRequested", executor.indexOf("internal fun doSell(")))
    }

    @Test fun V5_0_8078_full_cortex_authority_reaches_execution_and_ohlcv_errors_are_not_absence() {
        val score = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/CortexScoreboard7885.kt").readText()
        val gate = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveEdgeGate7877.kt").readText()
        val feed = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaOhlcvFeed6916.kt").readText()
        assertTrue(score.contains("if (evidence >= 1.0 && lifetimeN.isFinite() && lifetimeN >= FULL_AUTHORITY_MIN_LIFETIME_8078) return 1.0"))
        assertTrue(gate.contains("Cortex7885.fullAuthorityOverrules8078(ts, l8079, r)"))
        // V5.0.8083 — the lane-wide live book no longer refuses on its own (bounded prior + own-setup refusal).
        assertFalse(gate.contains("LiveTruth8064.refusal8064("))
        assertTrue(feed.contains("if (lookup6982.askedProvider && lookup6982.failed8078) {"))
    }

    @Test fun V5_0_8078_position_card_and_detail_sheet_paint_one_basis_and_one_mark() {
        val ui = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText()
        val pop = java.io.File("src/main/kotlin/com/lifecyclebot/ui/MemePositionPopout.kt").readText()
        assertTrue(ui.contains("PositionDisplayTruth8078.view(ts)"))
        assertTrue(pop.contains("PositionDisplayTruth8078.view(t)"))
    }

    @Test fun V5_0_8079_proven_losing_setup_has_no_side_door_and_is_graded_per_setup() {
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveEdgeGate7877.kt").readText()
        assertTrue(g.indexOf("provenLosingNamedSetupRefusal(l8079, boundSetup)") in 1 until g.indexOf("if (chartAdmits7950(ts, lane, nowMs)) return null"))
        assertEquals("PLAYBOOK_SETUP_PROVEN_LOSING@EXPRESS_LAUNCH_CONTINUATION",
            com.lifecyclebot.engine.cortex.Cortex7885.vetoRuleOf("PLAYBOOK_SETUP_PROVEN_LOSING_7907_EXPRESS_LAUNCH_CONTINUATION"))
    }

    @Test fun V5_0_8079_exit_quote_hop_cannot_starve_ultra_fallback() {
        assertEquals(2_000L, com.lifecyclebot.network.ExitQuoteBudget7863.HOP_CAP_MS)
        assertTrue(com.lifecyclebot.network.ExitQuoteBudget7863.TOTAL_MS > 2 * com.lifecyclebot.network.ExitQuoteBudget7863.HOP_CAP_MS)
        val j = java.io.File("src/main/kotlin/com/lifecyclebot/network/JupiterApi.kt").readText()
        assertTrue(j.contains("JUPITER_V6_TIMEOUT_YIELDS_NEXT_ENDPOINT_8079"))
    }

    @Test fun V5_0_8080_setups_keep_the_frozen_lane_target_and_cold_start_is_bounded() {
        val pb = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/LanePlaybook7907.kt").readText()
        assertTrue(pb.contains("val (y, g) = netPct to grossPct"))
        assertTrue(pb.contains("SETUP_LATER_PATH_OBSERVATION_ONLY_8521"))
        val fl = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        // superseded by V5.0.8322: the five-minute label carries its flat-mark flag.
        // superseded by V5.0.8324: the five-minute label carries its chain-witness provenance.
        // 8372 also binds the label to the original token/lane episode, not whichever one is newest.
        assertTrue(fl.contains("stageForwardOutcome8404(o, net, gross, fam8080, flat8322, w8324)") /* superseded by V5.0.8395 (R3): label and its proof travel together; superseded by V5.0.8404 — staged durably (outbox) before the learners; V5.0.8418 — the non-Cortex learners no longer wait on it */)
        assertEquals(3, com.lifecyclebot.engine.truth.LiveEdgeGate7877.COLD_BUDGET_8080)
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("DEFERRED_DATA_TOKEN_MAP_8080"))
    }

    @Test
    fun V5_0_8080_peak_profit_lock_never_swallowed_by_a_hold_without_giveback() {
        val l = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LifecycleHold8065.kt").readText()
        val r = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RunnerGrab7967.kt").readText()
        assertTrue("lifecycle hold must release a profit lock once its own give-back is due", l.contains("LIFECYCLE_GIVEBACK_RELEASED_8080"))
        // V5.0.9465 supersedes the old st.peak/g pin: the same give-back branch now compares one verified return basis.
        assertTrue("unbanked lifecycle hold must own a give-back exit", l.contains("""st.taken == 0 && givebackDue8080(profitPeak9465, profitNow9465, st.taken) ->"""))
        assertTrue("green runner hold needs a standing tape to defer a give-back exit", r.contains("RUNNER_HOLD_RELEASED_GIVEBACK_NO_TAPE_8080"))
        val pd = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/PositionDisplayTruth8078.kt").readText()
        assertTrue("live peak ratchets only from the chain-verified EXIT_ECONOMIC mark", pd.contains("PEAK_UNVERIFIED_MARK_REFUSED_8080_"))
        assertTrue("UI projection never writes the canonical peak", !java.io.File("src/main/kotlin/com/lifecyclebot/ui/MainActivity.kt").readText().contains("pos.peakGainPct = gainPct"))
    }

    @Test
    fun V5_0_8082_typed_finality_reaches_exact_strategy_learning() {
        val b = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalTradeFinalizedBus6450.kt").readText()
        assertTrue("envelope proofState must be the typed economic finality", b.contains("proofState = event.economicFinality,"))
        val x = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ExactStrategyPerformance7429.kt").readText()
        assertTrue("exact strategy outcome is recorded once per position", x.contains("commitOnce8090(receipt, writes)"))
        val c = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        assertTrue("cortex entry reads are keyed per lane", c.contains("ENTRY_BIND_OWNER_LANE_UNASSESSED_8082"))
    }

    @Test
    fun V5_0_8082_cortex_authority_reachable_and_adapts_faster() {
        val s = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/CortexScoreboard7885.kt").readText()
        assertTrue("maturity half-N 100", s.contains("const val MATURITY_HALF_N_8025 = 100.0"))
        assertTrue("full authority from 300 lifetime STRONG grades", s.contains("const val FULL_AUTHORITY_MIN_LIFETIME_8078 = 300.0"))
        assertTrue("per-book ~100-grade memory", s.contains("const val BOOK_DECAY = 0.99"))
        assertTrue("realised books decay", s.contains("a[bucket.ordinal].scale(BOOK_DECAY)"))
    }

    @Test
    fun V5_0_8085_signed_tx_identity_no_competing_order_on_unknown_outcome() {
        val w = java.io.File("src/main/kotlin/com/lifecyclebot/network/SolanaWallet.kt").readText()
        assertTrue("tx id derived from signed bytes and persisted before send", w.contains("SignedTxLedger8085.record(signed.signature, signed.signedBase64, signed.blockhash8085, intent, requireDurable = true)"))
        assertTrue("unresolved mint+side refuses a second signature", w.contains("throw DuplicateOrderPrevented8085(prev.signature, intent.side)"))
        assertTrue("send reply classified against local id", w.contains("SignedTxLedger8085.classifyRpcReply(true, result, error, localSig)"))
        assertTrue("expiry proven by blockhash, not a 30 s timer", w.contains("throw TxExpiredProven8085(signature, elapsed / 1000)"))
        assertTrue("no blank-result NO_SIGNATURE throw", !w.contains("sendTransaction returned empty signature"))
        assertTrue("restart resumes finality reads", java.io.File("src/main/kotlin/com/lifecyclebot/engine/WalletManager.kt").readText().contains("candidate.restoreSignedLedger8085()"))
        val x = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue("sell unknown outcome adopted under its signature", x.contains("TX_SELL_UNKNOWN_ADOPTED_8085"))
        assertTrue("possibly-landed buy never falls through to a competing venue", x.contains("throw e   // V5.0.8085 — possibly-landed buy"))
        val r = java.io.File("src/main/kotlin/com/lifecyclebot/engine/sell/SellRouteRace8083.kt").readText()
        assertTrue("race outcome is typed", r.contains("enum class TxOutcome8085"))
    }

    @Test
    fun V5_0_8086_learning_unreadable_or_unrestored_is_never_saved_over() {
        val lp = java.io.File("src/main/kotlin/com/lifecyclebot/engine/LearningPersistence.kt").readText()
        assertTrue("oversized rows read in slices", lp.contains("SELECT substr(payload, ?, ?) FROM kv WHERE tracker = ? AND bucket = ?"))
        assertTrue("read failure holds the key", lp.contains("unreadable8086.add(name)"))
        assertTrue("held key refuses overwrite", lp.contains("LEARNING_OVERWRITE_REFUSED_UNREAD_8086"))
        assertTrue("no save before boot restore", lp.contains("if (!restoreComplete8086 || importAwaitingRestart8086) {"))
        assertTrue("init idempotent", lp.contains("if (db != null) return"))
        assertTrue("Cortex decode failure quarantined", java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText().contains("LearningPersistence.decodeFailed8086(PERSIST_KEY, e)"))
        assertTrue("backup carries learning store", java.io.File("src/main/kotlin/com/lifecyclebot/engine/PersistentLearning.kt").readText().contains("LearningPersistence.exportRows8086()"))
        assertTrue("android backup is learning-only", java.io.File("src/main/res/xml/learning_data_extraction_8086.xml").readText().contains("path=\"learning_kv.db\""))
    }

    @Test
    fun V5_0_8089_jupiter_post_outage_pivots_live_buys_to_raydium_instead_of_aborting() {
        fun f(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/" + p).readText()
        val ex = f("engine/Executor.kt"); val jup = f("network/JupiterApi.kt")
        assertTrue("5xx is transient, retried per host", jup.contains("if (isPost5xx8089(code)) {"))
        assertTrue("builder degradation gauge", jup.contains("JUPITER_BUILD_DEGRADED_VENUE_FIRST_8089"))
        assertTrue("live buy build 5xx falls to Raydium", ex.contains("LIVE_BUY_BUILD_5XX_RAYDIUM_FALLBACK_8089"))
        assertTrue("degraded builder → venue first", ex.contains("LIVE_BUY_VENUE_FIRST_JUPITER_DEGRADED_8089"))
        assertTrue("non-RFQ ultra execute 5xx → RPC", f("network/SolanaWallet.kt").contains("ULTRA_EXECUTE_5XX_RPC_FALLBACK_8089"))
        assertFalse("no new hard block", ex.contains("JUPITER_DEGRADED_BUY_BLOCKED"))
    }

    @Test
    fun V5_0_8087_execution_truth_is_typed_and_emergencies_never_queue_behind_ordinary_sells() {
        fun f(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/" + p).readText()
        val ex = f("engine/Executor.kt")
        assertTrue("typed tx result exists", f("engine/sell/TxResult8087.kt").contains("SUBMITTED_UNKNOWN"))
        assertTrue("pumpportal confirms only on chain truth", ex.contains("if (res8087.confirmed) {"))
        assertTrue("race outcome unknown labelled", ex.contains("SELL_RACE_RAYDIUM_OUTCOME_UNKNOWN_8087"))
        assertTrue("signed sell never no-signature", ex.contains("SELL_NO_SIGNATURE_AVOIDED_SIGNED_EXISTS_8087"))
        assertTrue("ordinary sell preempted before signing", ex.contains("CloseLease.preemptForEmergency8087(ts.mint, reason)"))
        assertTrue("emergency handoff wired", f("engine/BotService.kt").contains("CloseLease.emergencyHandoff8087 = { mint8087, reason8087 ->"))
        assertTrue("broadcast stamped at real submission", f("network/SignedTxLedger8085.kt").contains("ExitTelemetryStamper6732.noteBroadcast7807(mint)"))
        assertFalse("pre-send log no longer stamps broadcast", f("engine/LiveTradeLogStore.kt").contains("ExitTelemetryStamper6732.noteBroadcast7807(mint)"))
        assertTrue("expiry attributed", f("network/SignedTxLedger8085.kt").contains("TX_EXPIRED_ATTRIBUTED_8087"))
        assertTrue("only genuine no-match is NO_TRIGGER", f("engine/cortex/LanePlaybook7907.kt").contains("classify8084(ts, laneRaw, nowMs)?.consumerTag8087"))
        assertTrue("unique fdg fanout", f("engine/InvariantGuardian.kt").contains("val fdgDecisions = if (unique8087 > 0L) unique8087 else fdgGateEffective8087"))
        assertTrue("skew per lineage", f("engine/ForensicReconciler6377.kt").contains("val skew = qtySkew8087(buys, sells) { pid -> canonicalOriginalQty8087(pid) }"))
        assertTrue("close credited to entry owner", f("engine/sell/SellFinalizationCoordinator.kt").contains("EntryCohortAttribution7051.entryOwnerLane8087(positionId, traderTag)"))
        assertTrue("layer-up keeps runner identity", f("engine/BotService.kt").contains("LAYER_TRANSITION_RUNNER_IDENTITY_KEPT_8087"))
        assertTrue("cold histories trimmed", f("engine/MemoryGuard7977.kt").contains("trimColdHistories8087()"))
    }

    @Test
    fun V5_0_8088_runner_inversion_is_tail_aware_and_held_mark_gaps_are_attributed() {
        fun f(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/" + p).readText()
        val sb = f("engine/cortex/CortexScoreboard7885.kt")
        // Keep this historical test identity so the full-suite coverage gate can track it.
        // 8091: runner incidence cannot excuse statistically inverted return ordering.
        assertFalse("runner incidence must not bypass return inversion", sb.contains("if (runnerLane && strong.runnerRate() >= TAIL_RUNNER_RATE && strong.runnerRate() >= neutral.runnerRate()) return false"))
        assertTrue("inverted7948 knows runner lanes", sb.contains("invertedProven7948(a[Bucket.STRONG.ordinal], a[Bucket.NEUTRAL.ordinal], runnerLane8087)"))
        val dex = f("network/DexscreenerApi.kt")
        assertTrue("typed batch cause", dex.contains("enum class BatchCause8087 { PRICED, LIMITER_REFUSED, PROVIDER_FAILED, NO_DATA, UNPARSEABLE }"))
        assertTrue("unlisted mints named, not zeroed", dex.contains("val unlisted = mints.take(30).filter { it !in out }"))
        val bot = f("engine/BotService.kt")
        assertTrue("held tick uses typed batch", bot.contains("dex.batchPriceFetchTyped8087(chunks[0], 200L)"))
        assertTrue("empty batch cause split", bot.contains("MARK_BATCH_EMPTY_CAUSE_8087_"))
        assertFalse("ambiguous cause gone", bot.contains("\"cause=rate_limited_or_no_data\","))
        assertTrue("provider-unlisted held mints counted", bot.contains("MARK_PROVIDER_UNLISTED_HELD_8087"))
    }

    @Test
    fun V5_0_8092_confirmed_fill_attribution_and_exploration_budget() {
        fun f(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/" + p).readText()
        val hyp = f("engine/StrategyHypothesisEngine.kt")
        assertTrue("sealed winning decision survives a restart between broadcast and fill",
            hyp.contains("sealedDecisions8092") && hyp.contains("settledPositions8092"))
        assertTrue("a conflicting rebind of a bound position is refused, not reassigned",
            hyp.contains("HYPOTHESIS_POSITION_IDENTITY_CONFLICT_8092"))
        assertTrue("bind/restore/export/import are one atomic attribution boundary",
            hyp.contains("@Synchronized fun bindExecutedPosition7428(") && hyp.contains("@Synchronized fun exportState():") &&
                hyp.contains("@Synchronized fun importState(json: String)"))
        val lt = f("engine/truth/LiveTruth8064.kt")
        assertTrue("a close files under the executed position's immutable entry snapshot first",
            lt.contains("EntryStrategySnapshot6450.snapshot(positionId)") &&
                lt.contains("LIVE_CLOSE_SETUP_FROM_ENTRY_SNAPSHOT_8092") &&
                lt.contains("recordSetup8083(e.mint, lane8083, e.netReturnPct, e.settledAtMs, e.positionId)"))
        val gate = f("engine/truth/LiveEdgeGate7877.kt")
        assertTrue("cold-start budget consumes only confirmed fills",
            // superseded (8480): the cold-start admit went with the proven-only door; its confirmed-fill bookkeeping stays
            gate.contains("coldPending8092") && gate.contains("COLD_PENDING_MS_8092") &&
                gate.contains("LIVE_COLD_START_CONFIRMED_8092"))
        // superseded (8480, owner directive "no evidence is not proven bad"): the proven-only step (and its cold-start exemption) is removed
        assertFalse(gate.contains("coldStartAdmits8080("))
        val ticket = f("engine/RunnerTicket8073.kt")
        assertTrue("a runner ticket confirms only against a canonical live position",
            ticket.contains("fun confirm8092(positionId: String, mint: String,") &&
                ticket.contains("RUNNER_TICKET_CONFIRMED_8092") && ticket.contains("entryCostSol > 0.0"))
        val snap = f("engine/truth/EntryStrategySnapshot6450.kt")
        assertTrue("the immutable entry write is the confirmation boundary for exploration budget",
            snap.contains("RunnerTicket8073.confirm8092(snap.positionId, snap.mint)") &&
                snap.contains("LiveEdgeGate7877.coldStartConfirm8092(snap.mint)") &&
                snap.contains("snap.mode8090.equals(\"LIVE\", true)"))
    }
    @Test fun V5_0_8198_exact_attempt_refusal_and_partial_chain_contracts() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("pending?.attemptId == exact.attemptId"))
        assertTrue(ex.contains("unresolvedAttempt8198(attemptId)"))
        assertTrue(ex.contains("EXECUTOR_DEFERRED_SIGNATURE_8198"))
        assertTrue(ex.contains("EXECUTOR_ENTERED"))
        val sheet = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ToolkitSignalSheet.kt").readText()
        assertTrue(sheet.contains("@Synchronized internal fun terminalizeUnexecutedTicket7948"))
        assertTrue(sheet.contains("recordPreSizeRefusal7809(l, reason, eventMode8198)"))
        val rec = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ReconcileClassifier8144.kt").readText()
        assertTrue(rec.contains("!i.chainComplete && (w <= c || qtyMatches8144(c, w))"))
        assertTrue(rec.contains("State8144.PARTIAL_CHAIN_OBSERVED"))
        val runner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RunnerRungBook8153.kt").readText()
        assertTrue(runner.indexOf("if (sig in seenSignatures)") < runner.indexOf("confirmAppliedTier8198(key, ladder, tier)"))
        val liveRunner = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RunnerLive8153.kt").readText()
        assertTrue(liveRunner.contains("book.confirmAppliedTier8198("))
        assertFalse(liveRunner.contains("tier, \"\", Double.NaN, Double.NaN"))
    }

    @Test fun V5_0_8198_discovery_quote_and_reservation_ownership_remain_separate() {
        val root = java.io.File("src/main/kotlin/com/lifecyclebot/engine")
        val map = java.io.File(root, "TokenMapAuthority.kt").readText()
        assertFalse(map.contains("tm.expectedOutAmount = 1.0"))
        val readiness = map.substringAfter("fun executableForLiveBuy(").substringBefore("private fun resolveCanonicalTarget")
        assertFalse(readiness.contains("tm.expectedOutAmount > 0.0"))
        val reserve = java.io.File(root, "WalletCapacitySeal7868.kt").readText()
        assertTrue(reserve.contains("reservations.remove(mint, old)"))
        assertTrue(reserve.contains("seal.attemptId == attemptId"))
        val gate = java.io.File(root, "ExecutableOpenGate.kt").readText()
        assertTrue(gate.contains("WalletCapacitySeal7868.bindAttempt8198(authoritative)"))
        val quote = java.io.File(root, "SizingQuoteRecheck8153.kt").readText()
        assertTrue(quote.contains("PRE_BROADCAST_QUOTE_IDENTITY_MISMATCH_8198"))
        assertTrue(quote.contains("PRE_BROADCAST_QUOTE_AMOUNT_INVALID_8198"))
        assertTrue(quote.contains("PRE_BROADCAST_SEAL_GENERATION_CHANGED_8198"))
        // V5.0.8198 — the observed seal is removed under its (mint, canonical lane) key: one mint, several judges.
        assertTrue(quote.contains("sealed.remove(key8198(mint, intent8198?.canonicalLane.orEmpty()), observed8198)"))
        val executor = java.io.File(root, "Executor.kt").readText()
        val failure = executor.substringAfter("private fun terminalizeCanonicalLiveFailure7790").substringBefore("private fun noteLivePreSizeRefusal7809")
        assertFalse(failure.contains("LaneExecutionCoordinator.candidateVersionFor"))
        assertTrue(executor.contains("this.emitLiveBuyFail(ts, sol, reason, detail, attemptId8198)"))
    }

    @Test fun V5_0_8198_rapid_pivot_has_no_refused_pin_or_cross_mode_generation_alias() {
        val root = java.io.File("src/main/kotlin/com/lifecyclebot/engine")
        val identity = java.io.File(root, "truth/StrategyRank8153.kt").readText()
        assertTrue(identity.contains("!admitted8198 || setup.isNullOrBlank() -> null"))
        assertTrue(identity.contains("h.revision8198 == revision || sealed"))
        assertTrue(identity.contains("activeExecutionIntent6519(h.mode8198, mint, h.candidateVersion8198)"))
        assertTrue(identity.contains("held.remove(key, h)"))
        val admission = java.io.File(root, "truth/CandidateAdmission8136.kt").readText()
        assertTrue(admission.contains("LanePlaybook7907.selectionRevision8198(), d.admitted"))
        val playbook = java.io.File(root, "cortex/LanePlaybook7907.kt").readText()
        assertTrue(playbook.contains("matchedSetups8083(ts, lane, nowMs), mode, version, selectionRevision8198()"))
    }

    @Test fun V5_0_8198_report_copy_is_readable_budget_and_complete_file_is_always_shareable() {
        val root = java.io.File("src/main/kotlin/com/lifecyclebot")
        val formatter = java.io.File(root, "engine/ReportBudget8176.kt").readText()
        assertTrue(formatter.contains("budget8176(compact8176(raw), COPY_BUDGET_CHARS_8176)"))
        assertFalse(formatter.contains("sourceSha256="))
        assertFalse(formatter.contains("lossless8198"))
        val dialog = java.io.File(root, "ui/ReportCopyDialog8198.kt").readText()
        assertTrue(dialog.contains("fileIntent ?: textIntent"))
        assertTrue(dialog.contains("Intent.EXTRA_TEXT"))
        val hub = java.io.File(root, "engine/ReportingHub.kt").readText()
        assertTrue(hub.contains("CacheEntry(sourceAtMs, report)"))
        assertTrue(hub.contains("ErrorLogger.exportToCompactTable(limit = 80)"))
        assertTrue(hub.contains("ErrorLogger.exportToText(limit = 200, completeStacks = true)"))
        val logger = java.io.File(root, "engine/ErrorLogger.kt").readText()
        assertTrue(logger.contains("if (completeStacks) log.stackTrace else log.stackTrace.take(500)"))
        assertFalse(hub.contains("REPORT_TRUNCATED_UNEXPECTED"))
    }

    @Test fun shared_specialist_8384_keeps_entry_identity_mode_local_learning_and_one_switch_authority() {
        fun f(path: String) = java.io.File("src/main/kotlin/com/lifecyclebot/$path").readText()
        val menu = f("engine/cortex/LanePlaybook7907.kt")
        val toolkit = f("engine/ToolkitSignalSheet.kt")
        val router = f("engine/AgenticStyleRouter.kt")
        val hold = f("engine/HoldingLogicLayer.kt")
        val pivot = f("engine/HeldPositionPivotArbiter.kt")
        val exec = f("engine/Executor.kt")
        val persist = f("engine/PositionPersistence.kt")
        val tuner = f("engine/LiveStrategyTuner.kt")
        assertTrue(menu.contains("sharedLibrary8384") && menu.contains("nativeMenu8384") && menu.contains("appended.size + k"))
        assertTrue(toolkit.contains("native_role_ok") && toolkit.contains("it.authoritative && it.eligible") && toolkit.contains("preferDesk8384"))
        assertTrue(router.contains("ToolkitSignalSheet.forDesk8384") && router.contains("isEnsemble8384(lane)"))
        assertTrue(hold.contains("LiveStrategyTuner.adjustmentForPosition8384(learningLane8384, position.isPaperPosition)"))
        // V5.0.8392 — the specialist hold stop is never inside the lane's round trip, and a non-runner desk holds the window the Cortex grades
        assertTrue(hold.contains("FieldManual7715.mandateFor(lane)") && hold.contains("stopLossPct = -maxOf(-base.stopLossPct, stop8392)"))
        // superseded by V5.0.8468 — a non-runner desk runs its own sub-trader's clock (LaneHolds8418) and is graded on it
        // (CortexLabelHygiene8144.horizonMsFor8468), no longer raised to the 60-minute window (was `else maxOf(base.maxHoldTimeMs, ...)`).
        assertTrue(hold.contains("val hold8392 = base.maxHoldTimeMs"))
        assertFalse(hold.contains("maxOf(base.stopLossPct, -mandate.invalidationPct)"))
        assertTrue(pivot.contains("synchronized(pos)") && pivot.contains("switchSlotFree8384") && pivot.contains("switchAllowed8384"))
        assertTrue(pivot.contains("ForwardOutcomeModel.forecast(evidenceLane") && pivot.contains("hiveBiasFor(evidenceLane)"))
        assertFalse(pivot.lineSequence().any { it.trimStart().startsWith("ForwardOutcomeModel.stamp(") })
        assertTrue(exec.contains("HeldPositionPivotArbiter.applyMode8384(ts, holdEval.modeSwitchRecommendation.newMode"))
        assertTrue(exec.contains("HeldPositionPivotArbiter.applyMode8384(ts, modeSwitchSignal.recommendedMode"))
        assertFalse(exec.contains("ts.position.tradingMode = rec.newMode"))
        assertFalse(exec.contains("ts.position.tradingMode = modeSwitchSignal.recommendedMode"))
        assertTrue(tuner.contains("cached[paper]") && tuner.contains("compute(paperPosition8384)"))
        for (key in listOf("lastManagementSwitchAtMs8384", "positionId8384", "entryPolicySnapshot8384", "styleHoldMult8384", "styleTpMult8384"))
            assertTrue("persist $key", persist.contains("put(\"$key\"") && persist.contains("obj.opt"))
        assertTrue(persist.contains("sealed8384?.entryLane"))
    }

    @Test fun reserve_wait_8385_preserves_reason_accepted_observation_and_art_budget() {
        fun f(path: String) = java.io.File("src/main/kotlin/com/lifecyclebot/$path").readText()
        val exec = f("engine/Executor.kt")
        val retry = f("engine/TicketRetry8327.kt")
        val reserves = f("engine/truth/CurveReserves7951.kt")
        val curve = f("network/ParallelMarkFanout7088.kt")
        assertTrue(exec.contains("Preflight8385.DataDefer") && exec.contains("TicketRetry8327.noteReserveWait8385"))
        assertTrue(retry.contains("AUTHORIZATION_EXPIRED_8385") && retry.contains("RESERVE_WAIT_SUPERSEDED_8385"))
        assertTrue(retry.contains("reserveMatches8385") && retry.contains("pool8330().schedule({ sweep8327"))
        // superseded by V5.0.8418 — a42bd7d30: the stale-observation guard is CurveReserves7951.accepts8418 (an equal
        // timestamp replaces the stored row only when an ACCOUNT read meets a stored FRAME); older is still refused.
        assertTrue(reserves.contains("if (!accepts8418(atMs, r.atMs, accountObserved, r.accountObserved)) return null") && reserves.contains("onReserveObserved8385"))
        assertFalse(com.lifecyclebot.engine.truth.CurveReserves7951.accepts8418(9L, 10L, true, false))
        assertFalse(com.lifecyclebot.engine.truth.CurveReserves7951.accepts8418(10L, 10L, false, false))
        assertFalse(com.lifecyclebot.engine.truth.CurveReserves7951.accepts8418(10L, 10L, true, true))
        assertFalse(com.lifecyclebot.engine.truth.CurveReserves7951.accepts8418(10L, 10L, false, true))
        assertTrue(com.lifecyclebot.engine.truth.CurveReserves7951.accepts8418(10L, 10L, true, false))
        assertTrue(com.lifecyclebot.engine.truth.CurveReserves7951.accepts8418(11L, 10L, false, true))
        assertTrue(curve.contains("val pending8385 = targets.filter") && curve.contains("resolved8385.add(mint)"))
        assertTrue(f("engine/ToolkitSignalSheet.kt").contains("rankDeskCandidates8385"))
        assertTrue(f("engine/truth/LiveRiskPolicy7807.kt").contains("scope=decision_evaluations_not_unique_attempts"))
        assertTrue(f("engine/truth/LiveRiskPolicy7807.kt").contains("refused="))
    }

    @org.junit.Test fun fair_fee_8391_preserves_identity_finality_and_net_cost_separation() {
        fun source(path: String) = java.io.File("src/main/kotlin/com/lifecyclebot/$path.kt").readText()
        val fee=source("engine/PerformanceFees8391")
        assertTrue(fee.contains("CREATE TABLE bindings"))
        assertTrue(fee.contains("pid TEXT PRIMARY KEY"))
        assertTrue(fee.contains("db.beginTransaction()"))
        // superseded by V5.0.8418 — owner: the performance fee is 1% (was 5%, `high / 20L`); one named constant.
        assertTrue(fee.contains("high / RATE_DIVISOR_8418 - state.high / RATE_DIVISOR_8418"))
        assertTrue(fee.contains("const val RATE_BPS_8418 = 100L"))
        val durablePayout = fee.indexOf("INSERT INTO payouts(account,dest,gross,sig,raw,sent,network,state,lastValid,preparedAt)")
        assertTrue(durablePayout >= 0)
        assertTrue(durablePayout < fee.lastIndexOf("wallet.broadcastFeeTransfer8391(prepared.signature,prepared.base64)"))
        assertFalse(fee.contains("@Synchronized fun flush"))
        assertTrue(fee.contains("WHEN state='FAILED' THEN network"))
        assertTrue(fee.contains("abortUnappliedPaper"))
        assertTrue(source("engine/ProcessorAmountPlanner").contains("freshWalletSol - reserveSol - performanceLiability8391"))
        assertTrue(source("engine/truth/CanonicalFinalityPersistence6486").contains("performanceFeeSol8391"))
        assertTrue(source("engine/truth/EconomicEventSchema6464").contains("performanceFeeSol8391"))
        assertTrue(source("engine/truth/CostLedger7962").contains("s.netProceedsSol + s.performanceFeeSol8391"))
        assertTrue(source("engine/Executor").contains("MEME_TRADING_FEE_PERCENT = 0.0"))
        assertFalse(source("engine/Executor").contains("sendFeeSplit("))
        assertTrue("V5.0.8391: a payout is PAID only at finalized commitment, never on optimistic confirmation",
            source("network/SolanaWallet").contains("""row.optString("confirmationStatus") != "finalized""""))
    }

    @org.junit.Test fun advisor_8391_counts_effective_changes_and_preserves_conflicts() {
        val advisor=java.io.File("src/main/kotlin/com/lifecyclebot/engine/SelfHealingAdvisor.kt").readText()
        val tuner=java.io.File("src/main/kotlin/com/lifecyclebot/engine/LlmParameterTuner.kt").readText()
        assertTrue(advisor.contains("isCurrent8391"))
        assertTrue(advisor.contains("distinctBy { it.delta }"))
        assertTrue(advisor.contains("LlmParameterTuner.addContract8386(this, suggestion.key, suggestion.delta)"))
        assertTrue(advisor.contains("registerManual8391(suggestion, change)"))
        assertTrue(tuner.contains("applied.size >= maxAdjustments"))
        assertTrue(tuner.indexOf("if (actual8386 == oldValue)") < tuner.indexOf("if (applied.size >= maxAdjustments)"))
    }

    @org.junit.Test fun canonical8392_removes_alternate_authority_and_preserves_outcome_coverage() {
        val root=java.io.File("src/main/kotlin/com/lifecyclebot")
        for(name in listOf("Entry8114Mode8326", "Entry8114Gate8326", "Entry8114Shadow8326"))
            assertFalse(java.io.File(root,"engine/truth/$name.kt").exists())
        val gate=java.io.File(root,"engine/truth/LiveEdgeGate7877.kt").readText()
        assertTrue(gate.contains("canonicalRefusal8392(ts, l, paper, nowMs, candidateVersion, candidateAdmission)"))
        // superseded by V5.0.8577 — "val final = core ?: hold ...": the doors' answer is doors8577; the verdict (final) is that
        // answer unless lane authority makes it advisory for a lane-qualified LIVE candidate (LaneAuthority8577).
        assertTrue(gate.contains("val doors8577 = core ?: hold"))
        assertTrue(gate.contains("if (!paper && core == null && hold != null && final == hold)"))
        // V5.0.8392 §STOP_NEVER_INSIDE_THE_ROUND_TRIP — one rule at the Field Manual, every stop consumer reads it
        fun src8392(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/" + p).readText()
        val fm8392 = src8392("engine/truth/FieldManual7715.kt")
        assertTrue(fm8392.contains("const val STOP_COST_MULT_8392 = 1.5") && fm8392.contains("fun stopPct8392(lane: String?, costPct: Double): Double"))
        // superseded by V5.0.8418 — the cap is per desk: 40 % for runner mandates, 25 % (or the lane's learned stop) otherwise.
        assertTrue(fm8392.contains("maxOf(m, STOP_COST_MULT_8392 * costPct).coerceAtMost(maxOf(m, cap8418))"))
        for ((f, lit) in listOf(
            "engine/truth/EvidenceShadow8344.kt" to "FieldManual7715.stopPct8392(lane, cost)",
            "engine/truth/ExploreShadow8347.kt" to "FieldManual7715.stopPct8392(lane, cost)",
            "engine/truth/ScalpExit8351.kt" to "FieldManual7715.stopPct8392(lane, cost)",
            "engine/truth/LiveRiskPolicy7807.kt" to "FieldManual7715.laneStopPct8392(canonicalLane(i.lane))",
            "engine/truth/MinPromotion8188.kt" to "FieldManual7715.laneStopPct8392(l)",
            "engine/ExitDoctrine8169.kt" to "FieldManual7715.laneStopPct8392(lane)",
            "engine/cortex/LaneCheatSheet8323.kt" to "FieldManual7715.laneStopPct8392(lane)",
        )) assertTrue("8392 stop consumer $f", src8392(f).contains(lit))
        assertFalse("no exit stop reads the bare mandate any more", src8392("engine/truth/EvidenceShadow8344.kt").contains("mandateFor(lane).invalidationPct"))
        assertFalse(src8392("engine/truth/ScalpExit8351.kt").contains("mandateFor(lane).invalidationPct"))
        assertFalse(src8392("engine/ExitDoctrine8169.kt").contains("FieldManual7715.mandateFor(lane).invalidationPct"))
        // the shadow books run the hold the Cortex grades
        // superseded (8480): the evidence shadow runs the lane's own hold, the same horizon the Cortex grades it on (8468)
        assertTrue(src8392("engine/truth/EvidenceShadow8344.kt").contains("com.lifecyclebot.engine.cortex.CortexLabelHygiene8144.horizonMsFor8468(lane, runner), advisoryEntry8393)"))
        assertTrue(src8392("engine/truth/ExploreShadow8347.kt").contains("OTHER_TIMEOUT_MS_8347 = com.lifecyclebot.engine.cortex.CortexLabelHygiene8144.executableHorizonMs8392(false)"))
        assertTrue("8392: a niche/timing choice is a preference, not a veto, on a lane-wide proven lane",
            gate.contains("val doors8577 = core ?: hold ?: niche ?: wait") && gate.contains("EvidenceHold8336.laneWideProven8392(l, nowMs)"))   // superseded by V5.0.8577 (doors8577)
        assertTrue(gate.contains("entryContext8392.get()?.let { it.assessment = a; return }"))
        val cortex=java.io.File(root,"engine/cortex/Cortex7885.kt").readText()
        assertTrue(cortex.contains("authorityRows8392(lane, setup)"))
        assertTrue(cortex.contains("gradeBook8144.markLost(target)"))
        assertTrue(cortex.contains("refuseCoverage8392(lane)"))
        assertTrue(cortex.contains("shadowInvertedRefusal8310(ts, a)"))
        assertTrue(cortex.contains("LearningEntryTruth8153.decisionRow8269(gradeBook8144, lane, scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)"))
        assertTrue(cortex.contains("gradeBook8144.rankRowsByLane8325(scoreVersion = CortexForwardEpoch8521.SCORE_VERSION)"))
    }

    @Test fun canonical8393_evidence_policy_is_wired_and_shadow_cannot_authorize_live() {
        fun source(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/$p.kt").readText()
        val g = source("LiveEdgeGate7877")
        assertTrue(g.contains("Rehearsal8339.doorBindsNow8342"))
        // superseded by V5.0.8577 — "val final = core ?: hold ...": the doors' answer is doors8577; the verdict (final) is that
        // answer unless lane authority makes it advisory for a lane-qualified LIVE candidate (LaneAuthority8577).
        assertTrue(g.contains("val doors8577 = core ?: hold ?: niche ?: wait"))
        assertTrue(g.contains("advisoryEntry8393 = shadowOnly8393"))
        assertTrue(g.contains("if (!paper && final == null) LiveTruth8064.noteLiveAdmit8083"))
        val a = source("CandidateAdmission8136")
        assertTrue(a.contains("if (!FdgGate8365.shadowOnly8393())"))
        assertTrue(a.contains("val policyMode8393"))
        // superseded by V5.0.8604 — LIVE admission no longer binds the learned doors through Rehearsal8339; it takes the paper
        // book's decision (doors off). The rehearsal still binds the live edge gate's proof door (LiveEdgeGate7877, above).
        // superseded by V5.0.9256 — the record doors are graded per coin; was decide8136(candidate, ::verifiedRecordDoor8650)
        assertTrue(a.contains("decide8136(candidate, recordDoor9256(candidate, nowMs))"))
        assertTrue(source("ShadowPersist8355").contains("advisoryEntry8393 = pb(p.getOrNull(19)) ?: false"))
        assertTrue(source("EvidenceShadow8344").contains("it.size >= 3 && it[0] >= sinceMs && it[2] == 1.0"))
        assertTrue(source("FdgGate8365").contains("EvidenceShadow8344.advisoryProof8393"))
    }

    @Test fun integration8394_preserves_claims_scheduling_and_detached_checkpoint_rows() {
        fun src(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/$p.kt").readText()
        val bot = src("engine/BotService")
        assertTrue(bot.contains("claims8394 = IntakeClaims8394(merged.laneAffinity, merged.toolAffinity, merged.firstObservedAtMs8394, merged.lastObservedAtMs8394)"))
        assertTrue(bot.contains("inferIntakeLaneAffinity(source, sources, mcapUsd, liquidityUsd) + claims?.lanes.orEmpty()"))
        assertTrue(bot.contains("inferIntakeToolAffinity(source, sources, mcapUsd, liquidityUsd) + claims?.tools.orEmpty()"))
        // superseded by V5.0.8418 — 26cdf3e47: the unread-liquidity probation arm (intakeDustOrUnread8418) is a fourth
        // intake path, and it carries the same claims.
        assertEquals(4, Regex("intakeAffinity8394\\(").findAll(bot).count() - 1)
        // superseded by V5.0.8633 — the affinity reads the coin's venue from its mint for venue-agnostic DexScreener feeds, so every call passes the mint; was: assertTrue(bot.contains("intakeAffinity8394(source, allSources, mcapUsd, liquidityUsd, claims8394)"))
        assertTrue(bot.contains("intakeAffinity8394(source, allSources, mcapUsd, liquidityUsd, claims8394, mint)"))
        assertTrue(bot.contains("HandoffReceiverTasks8153.deferForScheduler8394(mint, until, now)"))
        val cortex = src("engine/cortex/Cortex7885")
        val encoding = cortex.substringAfter("return {\n            val dict = LinkedHashMap<String, Int>()")
            .substringBefore("private fun encodeGraded8372")
        assertTrue(encoding.contains("gradedRows.forEach"))
        assertFalse(encoding.contains("graded8006.entries"))
        assertTrue(cortex.contains("LearningPersistence.decodeFailed8086(PENDING_PERSIST_KEY, pendingFailure8394)"))
    }

    @Test fun integration8394_maturity_and_slices_follow_confirmed_contracts() {
        fun src(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/engine/$p.kt").readText()
        val scalp=src("truth/ScalpExit8351")
        assertFalse(scalp.contains("st.tier ="))
        assertTrue(scalp.contains("RunnerLive8153.request8153"))
        assertTrue(scalp.contains("RunnerLive8153.confirmedTier8153"))
        val shadow=src("truth/ExploreShadow8347")
        assertTrue(shadow.contains("entryReady8394(Entry8347.PULLBACK"))
        assertTrue(shadow.contains("entryReady8394(entry, px, signal"))
        assertTrue(shadow.contains("ShadowPersist8355.exitFillObserved8372"))
        assertTrue(shadow.contains("leg.tiers = maxOf(leg.tiers, leg.sellTier8394)"))
        assertTrue(src("truth/EvidenceShadow8344").contains("ShadowMark8360.observedTimed8372"))
        // superseded by V5.0.8395: the grade record carries R1/R3 disposition, receipt and provenance fields (rows 24..46, older rows still load).
        // superseded by V5.0.8418 — the record adds its revision count (field 46); rows 24..46 still load.
        assertTrue(src("cortex/CortexGradeBook8144").contains("f.size !in 24..48"))
        assertTrue(src("cortex/Cortex7885").contains("shadowMaturity8394"))
        assertTrue(src("truth/EvidenceHold8336").contains("it.entryTsMs >= epoch8394"))
    }

    @Test
    fun V5_0_8495_live_floor_is_the_larger_floor() {
        // OPERATOR (1 Nov 2026): "I want the larger floor. stop the bot from returning to old behaviour."
        // The live floor must be max(no-dust wallet-percent floor, LiveConcentrationDoctrine7697 position size),
        // never the bare routable minimum (PR #71 / 8492 did that and was rejected).
        val sizer = java.io.File("src/main/kotlin/com/lifecyclebot/v3/sizing/SmartSizerV3.kt").readText()
        assertFalse(sizer.contains("val liveFloorEff7697 = routableMinSol7127\n"))
        assertTrue(sizer.contains("val liveNoDustFloor6269 = (tradeable * LIVE_FLOOR_WALLET_PCT_7127)"))
        assertTrue(sizer.contains("val liveFloorEff7697 = if (isLive && concentrationFloor7697 > liveNoDustFloor6269) {"))
        assertTrue(sizer.contains("} else liveNoDustFloor6269"))
    }

    @Test
    fun V5_0_8500_every_live_buy_names_its_door_and_rug_prone_reads_top10_at_the_safety_tier() {
        val root = java.io.File("src/main/kotlin/com/lifecyclebot/engine")
        val rec = java.io.File(root, "truth/EntryReceipt8500.kt").readText()
        assertTrue(rec.contains("fun onLiveBuy8500(ts: TokenState"))
        assertTrue(rec.contains("fun onLiveClose8500(mint: String, mode: String, terminal: Boolean"))
        assertTrue(rec.contains("private const val PERSIST_KEY_8500 = \"ENTRY_RECEIPT_8500\""))
        assertTrue(rec.contains("if (!restored) return   // never overwrite the stored book with an unrestored one"))
        val ex = java.io.File(root, "Executor.kt").readText()
        assertTrue(ex.contains("com.lifecyclebot.engine.truth.EntryReceipt8500.onLiveBuy8500("))
        val buyReceipt9508 = ex.substringAfter("com.lifecyclebot.engine.truth.EntryReceipt8500.onLiveBuy8500(").substringBefore("} catch")
        assertTrue(buyReceipt9508.contains("ts, entryEvidence7863.receipt8506, pidLive6486, bindCurrentStyle9508 = isCurrentLot9508"))
        assertTrue(ex.contains("val pidLive6486 = if (canonicalOpen6486) committedReceipt9508.positionId"))
        assertTrue(rec.contains("if (bindCurrentStyle9508()) try"))
        val cap = java.io.File(root, "truth/RunnerCapture8017.kt").readText()
        assertTrue(cap.contains("EntryReceipt8500.onLiveClose8500(env.mint, env.mode, env.terminal, env.realizedReturnPct, env.mfePct, env.positionId, env.atMs, env.holdingTimeMs, env.lane, env.assetClassTag)"))  // V5.0.8522
        val router = java.io.File(root, "TokenMetricStageRouter.kt").readText()
        assertFalse("V5.0.8696: top-10 concentration no longer stages RUG_PRONE (the safety owner keeps it)", router.contains("TOP10_RUG_PRONE_PCT_8500"))
        assertTrue(router.contains("val rugProne = airRug8500 || thinRug8500"))
        assertTrue(router.contains("liqThin && runupPct >= 80.0 && !onActiveCurve"))   // V5.0.8698 — a curve is not a thin pool
        val safety = java.io.File(root, "TokenSafetyChecker.kt").readText()
        assertTrue(safety.contains("topHolderPct > 80.0 ->"))
    }

    @Test
    fun V5_0_8501_big_prefs_live_in_sqlite_and_token_lists_stream_row_by_row() {
        val root = java.io.File("src/main/kotlin/com/lifecyclebot")
        val off = java.io.File(root, "engine/OffloadedPrefs8501.kt").readText()
        assertTrue(off.contains("if (xml.exists()) try { app.deleteSharedPreferences(name) } catch (_: Throwable) {}"))
        // V5.0.9307 — completion retires its edit revision, including clear ownership, rather than a reused value.
        assertTrue(off.contains("if (overlay == null || overlay.revision <= revision)"))
        assertTrue(off.contains("if (pendingClearRevision9307 in 1L..revision) pendingClearRevision9307 = 0L"))
        assertTrue(java.io.File(root, "engine/truth/ForwardReturnLabeler7731.kt").readText().contains("OffloadedPrefs8501.of(context, PREFS_7731)"))
        assertTrue(java.io.File(root, "engine/truth/LearningResetSweep7781.kt").readText().contains("OffloadedPrefs8501.clear8501(app, name)"))
        val jup = java.io.File(root, "network/JupiterStrictTokenList.kt").readText()
        assertTrue(!jup.contains("val arr = JSONArray(body)"))
        val dyn = java.io.File(root, "perps/DynamicAltTokenRegistry.kt").readText()
        assertTrue(dyn.contains("httpStream8501(\"https://lite-api.jup.ag/tokens/v2/tag?query=verified\", row8501)"))
    }

    @Test
    fun V5_0_8502_every_refused_runner_rung_names_its_door() {
        val ex = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(ex.contains("spikeRefused8337(reason, plannerRefusal9162 ?: \"BALANCE_UNKNOWN_8502\")"))
        for (door in listOf("SHARE_BUDGET_OR_TICKET_8502", "BELOW_BREAKEVEN_8502", "SELL_IN_FLIGHT_8502", "SELL_LOCK_BUSY_8502",
                "NO_WALLET_8502", "SLICE_NOT_SIZED_8502", "LADDER_SLICE_NOT_SIZED_8502", "QUOTE_REFUSED_8502")) {
            assertTrue(door, ex.contains("spikeRefused8337(reason, \"" + door + "\")"))
        }
    }

    @Test
    fun V5_0_8503_offloaded_values_over_the_cursor_window_read_back_in_chunks() {
        val off = java.io.File("src/main/kotlin/com/lifecyclebot/engine/OffloadedPrefs8501.kt").readText()
        assertTrue(off.contains("SELECT substr(CAST(v AS BLOB), ?, ?) FROM kv WHERE ns=? AND k=?"))
        // 9308 reads bounded small values beside their metadata, leaving large rows on the chunk path.
        assertTrue(off.contains("SELECT t, length(CAST(v AS BLOB)), \$SMALL_VALUE_9308 FROM kv WHERE ns=? AND k=?"))
        assertTrue(off.contains("CASE WHEN length(CAST(v AS BLOB)) <= \$CHUNK_BYTES_9308 THEN v ELSE NULL END"))
        assertTrue(off.contains("SELECT k, t, length(CAST(v AS BLOB)), \$SMALL_VALUE_9308 FROM kv WHERE ns=?"))
        assertTrue(off.contains("check(chunk.size == count)"))
        assertTrue(!off.contains("SELECT t, v FROM kv"))
        assertTrue(!off.contains("SELECT k, t, v FROM kv"))
    }

    @Test
    fun V5_0_8504_watch_first_refuses_only_on_a_covered_record() {
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveEdgeGate7877.kt").readText()
        assertTrue(g.contains("val bandNegative = band != null && bandMeasured8504 && bandLoses8019("))
        assertTrue(g.contains("band.resolvedShare >= com.lifecyclebot.engine.DiagnosisBrief8438.MIN_COVERAGE_8474"))
        assertTrue(g.contains("st.resolvedShare >= com.lifecyclebot.engine.DiagnosisBrief8438.MIN_COVERAGE_8474"))
        assertTrue(g.contains("WATCH_FIRST_CELL_UNCOVERED_STOOD_DOWN_8504"))
    }

    @Test
    fun V5_0_8505_watch_first_stands_down_while_the_label_book_is_uncovered() {
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LiveEdgeGate7877.kt").readText()
        assertTrue(g.contains("val bookCovered8505 = bookCovered8505(nowMs)"))
        assertTrue(g.contains("val bandMeasured8504 = bookCovered8505 && band != null"))
        assertTrue(g.contains("val cellMeasured8504 = bookCovered8505 && st != null"))
        assertTrue(g.contains("ForwardReturnLabeler7731.aggregate8438(false)"))
        val l = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(l.contains("DecayCount8420.fade(lost, lostFrac8505, k)"))
        assertTrue(l.contains("DowntimeRecovery8430.downtime8430(deadline, bootMs8430))   // V5.0.8505"))
        assertTrue(l.contains("if (released8505 && downtime8505) {"))
        assertTrue(l.contains("} else if (released8505) {\n            markLost(o)"))
        val h = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/HiveEdge8000.kt").readText()
        assertTrue(h.contains("if (!fullPulledThisProcess8094) bootPageIn8505(client)   // V5.0.8505"))
        assertTrue(h.contains("pageInFlight8505.compareAndSet(false, true)"))
    }
    @Test
    fun V5_0_8506_unclassified_meme_entries_wait_and_supported_reclaims_trade() {
        val t = TokenMetricStageRouter
        val flow = com.lifecyclebot.engine.market.EntryFlow8506(100L, 12, 4, 200.0, 3.0)
        assertEquals("STAGE_UNRESOLVED", t.entryWait8506(TokenMetricStageRouter.LaneFit(true, "MOONSHOT",
            TokenMetricStageRouter.Stage.UNKNOWN, ""), flow))
        assertNull(t.entryWait8506(TokenMetricStageRouter.LaneFit(true, "DIP_HUNTER", TokenMetricStageRouter.Stage.DUMPING, ""), flow))
    }

    @Test
    fun V5_0_8507_live_watchlist_recheck_needs_its_own_record_and_rungs_are_counted() {
        val a = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        val door = a.indexOf("if (nativeLive8259 && c.live && c.watchlistRecheck8507 && !cellSupported && doorBinds8393(")
        assertTrue(door > 0)
        assertTrue(door < a.indexOf("return done(Terminal8136.ADMIT, \"NATIVE_QUALIFIED_ADMIT_8259\""))
        assertTrue(a.indexOf("return done(Terminal8136.ADMIT, \"SPECIFIC_EDGE_PROVEN_8136\"") < door)
        assertTrue(a.contains("watchlistRecheck8507 = ts.source.trim().equals(\"WATCHLIST\", ignoreCase = true),"))
        val r = java.io.File("src/main/kotlin/com/lifecyclebot/engine/RunnerLive8153.kt").readText()
        assertTrue(r.contains("RunnerFunnel8331.Stage8331.RUNG_TRIGGERED"))
        assertTrue(r.contains("if (runner8507 && ok) RunnerFunnel8331.stage8331(RunnerFunnel8331.Stage8331.RUNG_ARMED"))
    }

    @Test
    fun V5_0_8508_a_stalled_offwatch_batch_releases_the_pricing_slot_bounded() {
        val l = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()
        assertTrue(l.contains("if (offWatchStartedAt8508 <= 0L || nowMs - offWatchStartedAt8508 < OFFWATCH_STALL_MS_8508) return"))
        assertTrue(l.contains("if (offWatchRunning8508.get() >= OFFWATCH_MAX_RUNNING_8508) return"))
        assertTrue(l.contains("if (offWatchGen8508.get() == gen8508) offWatchInFlight7737.set(false)"))
        assertTrue(l.contains("markNoSolRate8508="))
    }

    @Test
    fun V5_0_8509_birth_proof_asks_other_rungs_and_grpc_refusal_is_surfaced() {
        val h = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TokenBirthHydrator7441.kt").readText()
        assertTrue(h.contains("fetchTx8418(rpc, sig) ?: txFromOtherRungs8509(rpc, sig)"))
        assertTrue(h.contains(".filter { it != walked }.take(2)"))
        val v = java.io.File("src/main/kotlin/com/lifecyclebot/network/ValidatorFeed8506.kt").readText()
        assertTrue(v.contains("VALIDATOR_FEED_AUTH_REFUSED_8509_"))
        val b = java.io.File("src/main/kotlin/com/lifecyclebot/engine/DiagnosisBrief8438.kt").readText()
        assertTrue(b.contains("gRPC validator feed: "))
    }

    @Test
    fun V5_0_8510_exact_episode_labels_expired_launch_and_receipt_identity() {
        val c = java.io.File("src/main/kotlin/com/lifecyclebot/engine/cortex/Cortex7885.kt").readText()
        assertTrue(!c.contains("superseded8443[\"\$key|\$decisionAtMs8371\"] ?: pending[key] ?: return"))
        assertTrue(!c.contains("inc(\"LABEL_LOST_EPISODE_MISMATCH_8371\")"))
        assertTrue(c.contains("LABEL_TERMINAL_EPISODE_NOT_HELD_8510"))
        assertTrue(c.contains("LABEL_BOOKED_OBSERVED_ONLY_UNHELD_8510"))
        val g = java.io.File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertTrue(g.contains("expiredLaunch8510(mint, lane, mode, attemptId)?.let { return it }"))
        assertTrue(g.contains("expiredLaunch8510(ts.mint, lane, mode, attemptId)?.let { return it }"))
        val x = java.io.File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(x.contains("com.lifecyclebot.engine.truth.EntryReceipt8500.onLiveBuy8500("))
        val fillReceipt9508 = x.substringAfter("com.lifecyclebot.engine.truth.EntryReceipt8500.onLiveBuy8500(").substringBefore("} catch")
        assertTrue(fillReceipt9508.contains("ts, entryEvidence7863.receipt8506, pidLive6486, bindCurrentStyle9508 = isCurrentLot9508"))
        assertTrue(x.contains("val pidLive6486 = if (canonicalOpen6486) committedReceipt9508.positionId"))
    }

    @Test
    fun V5_0_8511_stage_wait_yields_to_supported_setup_and_binds_like_every_door() {
        val c = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt").readText()
        val comparison = c.indexOf("val bestSetup = bestSetup8153(c)")
        val wait = c.indexOf("if (c.live && c.entryWait8506 != null)")
        assertTrue(comparison in 1 until wait)
        assertTrue(c.contains("val supported8511 = bestSetup"))
        // superseded by V5.0.8528 — a named setup that fired (nativePhaseWitness8528) settles NO_PHASE_TRIGGER only; it grants
        // no edge and skips no later check. Was: `if (supported8511 == null && doorBinds8393("ENTRY_${'$'}{wait}_8506"))`.
        // superseded: 8535 §P0-03 — a fired rebound-clock setup (strategyClock8535) also answers its own generic wait
        // superseded by V5.0.8723 — a coin in a market cell proven to pay (PayingCell8723) is answers the generic wait too (never RUG_PRONE).
        // Was: `if (supported8511 == null && !nativePhase8528 && !strategyClock8535 && doorBinds8393(...))`.
        assertTrue(c.contains("if (supported8511 == null && !(carried8723 && wait != \"RUG_PRONE\") && !nativePhase8528 && !strategyClock8535 && doorBinds8393(\"ENTRY_\${wait}_8506\"))"))
        assertTrue(wait < c.indexOf("val cellSupported = supported8136(liveCellProof8290, c.costPct)"))
        assertTrue(c.contains("if (missing != null && !fastTrack8520 && bestSetup == null && !carried8723)"))   // V5.0.8723
        Aate8521SetupAdmissionContinuityTest().apply {
            everyLaneCanEvaluateItsObservedSupportedSetupBeforeAnOptionalContextDeferral()
            missingRequiredSetupInputsLeaveNoFiredEvidenceAndStillDefer()
            supportedAlternativeStillNeedsItsOwnEconomicsAndCriticalExecutionFacts()
        }
    }

    @Test
    fun V5_0_8512_sol_rate_and_curve_reads_newer_than_the_caller_clock_are_fresh() {
        val w = java.io.File("src/main/kotlin/com/lifecyclebot/engine/WalletManager.kt").readText()
        assertTrue(w.contains("solPriceFresh8512(nowMs, lastObservedSolAt8163)"))
        assertTrue(w.contains("nowMs - observedAtMs in -SOL_PRICE_FUTURE_SKEW_MS_8512..300_000L"))
        assertTrue(w.contains("val at8512 = minOf(observedAtMs, nowObs8512)"))
        val curve = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/CurveReserves7951.kt")
        val c = (if (curve.exists()) curve else java.io.File("src/main/kotlin/com/lifecyclebot/engine/CurveReserves7951.kt")).readText()
        assertTrue(c.contains("nowMs - r.atMs !in -60_000L..maxAgeMs"))
    }

    @Test
    fun V5_0_8513_scoring_history_stays_coherent_under_concurrent_feeders() {
        // Behavioral contract, not a string-presence assertion: exercise the actual
        // tick/scorer shared histories and their readers for all reproduced siblings.
        val fixture = Aate8513ConcurrentScoringBaselineTest()
        fixture.orderFlowConcurrentTickAndScoreRemainConsistent()
        fixture.volatilityConcurrentTickAndScoreRemainConsistent()
        fixture.smartMoneyConcurrentTickAndScoreRemainConsistent()
    }

    @Test fun V5_0_8513_final_entry_requires_same_live_authority_and_observed_execution_price() {
        val fixture = Aate8513EntryEvidenceTest()
        fixture.missingOrNonPhysicalExecutionPriceIsNeverApproval()
        fixture.modeMintAndCurrentAuthorityCannotChangeAfterApproval()
        fixture.knownQuoteCannotDisappearOrBecomeNonExecutable()
        fixture.missingQuoteUnitsOrRateCannotMasqueradeAsAnExecutableMark()
    }

    @Test fun V5_0_8513_sell_generation_and_snapshot_frozen_identity_contracts() {
        Aate8513SellLifecycleTest().apply {
            queuedWorkerIsOwnedBeforeDispatchAndStartIsIdempotent()
            cancelledScopeCannotLeaveAStartedZombie()
            oldCompletionCannotEraseAReplacementGeneration()
            firstTickGetsGraceButHistoricTicksCannotHideAStall()
        }
        Aate8513SnapshotAllocationTest().overlappingPendingOwnersDetachOneFrozenEpisodeWithoutRepeatedGraphs()
    }
    @org.junit.Test fun V5_0_8959_only_accepted_market_reads_reassess_an_entry() {
        val dir = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth")
        val depth = dir.resolve("OnChainDepth8038.kt").readText().substringAfter("internal fun accept8418(").substringBefore("private fun recordStatePrice8418")
        val wake = "ChainConfirm8950.marketObserved8959(mint, observedAt)"
        org.junit.Assert.assertTrue(depth.indexOf("depthOnlyReads8418[mint] = read") in 0 until depth.indexOf(wake))
        org.junit.Assert.assertTrue(depth.indexOf("reads[mint] = read") in 0 until depth.lastIndexOf(wake))
        val curve = dir.resolve("CurveReserves7951.kt").readText().substringBefore("ChainConfirm8950.marketObserved8959(m, atMs)")
        org.junit.Assert.assertTrue(curve.lineSequence().last().contains("if (accountObserved &&"))
    }

    @Test fun V5_0_8958_runnerHandoffsPreserveIdentityAndCapacity() {
        val crypto = java.io.File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        val bot = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertFalse(crypto.contains("hasPositionSymbol(sig.marketSymbol)"))
        assertTrue(crypto.contains("if (holdsAsset8958(cryptoAssetKey(sig,"))
        assertTrue(bot.contains("FastLane8962.acquire9054(slotOrigin9302, fastLaneSemaphore7277, firstDeadline, ::valid9054)"))
        assertTrue(bot.contains("FastLane8962.release9054(slotOrigin9302, fastLaneSemaphore7277)"))
    }
}
