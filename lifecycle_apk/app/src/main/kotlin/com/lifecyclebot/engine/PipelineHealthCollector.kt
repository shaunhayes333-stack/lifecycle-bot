package com.lifecyclebot.engine

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.9.915–V5.9.915 — PipelineHealthCollector
 *
 * In-app mirror of the CI runtime-test funnel summary, plus an
 * accurate main-thread watchdog ANR sampler and a deep ring buffer
 * of recent forensic events.
 *
 * V5.9.915 changelog:
 *   - Real watchdog-based ANR sampler: pings main thread Handler
 *     every 250ms; if no ACK in 700ms+ samples mainThread.stackTrace
 *     WHILE STILL BLOCKED. Previous Choreographer-based sampler
 *     captured the stack AFTER the freeze ended — always showed
 *     captureMainThreadStack itself, useless.
 *   - Deep operator diagnostics: per-source intake counters, per-
 *     lane eval counters, per-block-reason histogram, top symbols
 *     seen, top blocked reasons, bot-loop cycle timing (last + max
 *     + avg), recent executions ring, ANR stack frequency (so the
 *     same blocking call is grouped instead of spammed).
 *   - Snapshot dump expanded to surface every counter for clipboard
 *     export.
 *
 * Wiring strategy (unchanged):
 *   - ForensicLogger.phase / gate / decision / exec / lifecycle each
 *     fan into PipelineHealthCollector.* hooks.
 *   - TradeHistoryStore -> onTradeJournal()
 *   - WalletPositionLock + CryptoUniverseExecutor -> event(...)
 *   - BotService.onCreate -> installAnrWatcherOnMainThread()
 *
 * Zero overhead when forensic logging is enabled (we just bump
 * atomic counters). Read paths take a snapshot using lock-free
 * concurrent collections.
 */
object PipelineHealthCollector {
    // V5.0.8949 — compiled once (22 Nov 23:40 CPU sample: Regex compiled per call on hot paths, 742 ms of 30 s)
    private val RX8949_5 = Regex("(?:^|[\\s|])(?:mode|runtimeMode|execMode)=([A-Za-z_]+)")
    private val RX8949_6 = Regex("prevCycleMs=(\\d+)")
    private val RX8949_7 = Regex("src=([^ ]+)")
    private val RX8949_8 = Regex("reason=([^ ]+)")
    private val RX8949_1 = Regex("lane=([A-Z0-9_]+)")
    private val RX8949_2 = Regex("path=([A-Z_]+)")
    private val RX8949_3 = Regex("v3=([^ ]+)")
    private val RX8949_4 = Regex("[^A-Z0-9_]")

    private fun startupRootCause8090(performanceCauses: List<String>): String {
        val failure = BotService.startFailure6517()
        return if (!failure.isNullOrBlank()) "SERVICE_BOOTSTRAP_FAILED: $failure"
        else performanceCauses.distinct().joinToString(" | ")
    }

    // ════════════════════════════════════════════════════════════════
    // Counters — atomic, non-blocking, monotonically increasing.
    // ════════════════════════════════════════════════════════════════

    /** Phase counters keyed by phase tag (e.g. "INTAKE", "SAFETY", "V3"). */
    private val phaseCounts = ConcurrentHashMap<String, AtomicLong>()

    /** Phase ALLOW (✅ gate) counts. */
    private val phaseAllow = ConcurrentHashMap<String, AtomicLong>()

    /** Phase BLOCK (🚫 gate) counts. */
    private val phaseBlock = ConcurrentHashMap<String, AtomicLong>()

    /** Decision verdict tallies (e.g. EXECUTE_AGGRESSIVE, REJECT, WATCH). */
    private val verdictCounts = ConcurrentHashMap<String, AtomicLong>()

    /** Custom labelled counters (e.g. lane name, error class). */
    private val labelCounts = ConcurrentHashMap<String, AtomicLong>()
    // V5.9.1378 (P0 #9) — per-lane MFE aggregation: [peakSumX100, realizedSumX100, n].
    // Lets the snapshot show avg peak vs avg realized give-back per lane so the exit
    // ladder can be tuned against "runners getting cut".
    private val mfeByLane = ConcurrentHashMap<String, LongArray>()

    // V5.9.1082 — last-seen EXECUTION_STATE_BLOCKED for the snapshot
    // top-bar EXECUTION_STATE field. Operator must SEE buying is paused.
    @Volatile private var lastExecutionStateBlockedMs: Long = 0L
    @Volatile private var lastExecutionStateBlockedFields: String = ""

    /** V5.9.915 — per-source intake counters (PUMP_PORTAL_WS / RAYDIUM_NEW_POOL / etc.). */
    private val intakeBySource = ConcurrentHashMap<String, AtomicLong>()

    /** V5.9.915 — per-lane active/executable LANE_EVAL counters (SHITCOIN / MOONSHOT / QUALITY / BLUECHIP). */
    private val laneEvalCounts = ConcurrentHashMap<String, AtomicLong>()

    /**
     * 8081: scanner starvation hints require only lane counts. The full
     * diagnostic snapshot rebuilds the economic journal, positions, labels
     * and every registry; taking it from the hot scan loop causes GC churn.
     * Counts remain observational and cannot authorise or execute trades.
     */
    fun laneEvalCountsLight8081(): Map<String, Long> =
        laneEvalCounts.mapValues { it.value.get() }
    // V5.0.6375 — shadow/read-floor rows are visibility only; counting them as
    // active lane evals made the runtime report scream MULTI_LANE_ACTIVE even
    // when owner rotation correctly suppressed FDG/executor work.
    private val laneEvalShadowReadOnlyCounts = ConcurrentHashMap<String, AtomicLong>()
    private val laneEvalSuppressedCounts = ConcurrentHashMap<String, AtomicLong>()
    private val fdgPathCounts = ConcurrentHashMap<String, AtomicLong>()
    private val fdgSuppressedPathCounts = ConcurrentHashMap<String, AtomicLong>()
    // V5.0.6544 — background progress is independent of Job.isActive/UI state.
    private val backgroundProgressCounts6544 = ConcurrentHashMap<String, AtomicLong>()
    private val backgroundProgressLastMs6544 = ConcurrentHashMap<String, AtomicLong>()

    /** V5.9.915 — block-reason histogram across all gate types (top key on dump). */
    private val blockReasonCounts = ConcurrentHashMap<String, AtomicLong>()

    /** V5.0.3894 — reason histogram for LIVE_BUY_FAIL. BUY ok/fail alone hides
     *  whether current live trading is choked by quote, route, wallet/rent, safety,
     *  duplicate, mutex, simulation, or finality. Built from ForensicLogger.exec
     *  fields so direct emitters that bypass Executor.emitLiveBuyFail still count. */
    private val liveBuyFailReasonCounts = ConcurrentHashMap<String, AtomicLong>()

    /** V5.9.1046 — V3 REJECTED_FATAL reason histogram. The bare lifecycle
     *  counter shows '132 rejects' but operator can't tell what the
     *  dominant cause is. This histogram surfaces the normalised reason
     *  key extracted from each REJECTED_FATAL_V3 event so the operator
     *  can prioritise which V3 sub-gate to tune. */
    private val v3RejectReasonCounts = ConcurrentHashMap<String, AtomicLong>()

    // ════════════════════════════════════════════════════════════════
    // V5.9.915 — Per-mode FDG / EXEC counters
    //
    // Base44 ticket asked for FDG_LIVE_ALLOW / FDG_LIVE_BLOCK /
    // FDG_PAPER_ALLOW / FDG_PAPER_BLOCK and EXEC_LIVE_ATTEMPT /
    // EXEC_LIVE_BUY_OK / EXEC_LIVE_BUY_FAIL / EXEC_PAPER_BUY_OK so that
    // forensic snapshots can disambiguate "FDG allow=0 block=174" —
    // is the bot in paper mode (expected), or is live actively being
    // blocked (regression)?
    //
    // Implementation: don't touch the 7 FDG emit sites in BotService.
    // Instead, snapshot the current paperMode flag on a @Volatile field
    // (cheap, one write per cycle from BotService.processTokenCycle)
    // and have onGate/onExec read it locally to bump the right counter.
    // Zero behaviour change. Pure observability.
    // ════════════════════════════════════════════════════════════════

    @Volatile var modeSnapshot: String = "UNKNOWN"

    fun resetModeCountersForRuntime(mode: String) {
        modeSnapshot = mode
        canonicalBuySeen7863.clear()
        executionCounterStart7863 = System.currentTimeMillis()
        fdgCounterStart9320 = executionCounterStart7863
        fdgLiveAllow.set(0L)
        fdgLiveBlock.set(0L)
        fdgPaperAllow.set(0L)
        fdgPaperBlock.set(0L)
        fdgFinalAllow7685.set(0L)
        fdgFinalBlock7685.set(0L)
        fdgFinalLiveAllow7685.set(0L)
        fdgFinalLiveBlock7685.set(0L)
        fdgFinalPaperAllow7685.set(0L)
        fdgFinalPaperBlock7685.set(0L)
        execLiveAttempt.set(0L); execPaperAttempt.set(0L)
        execLiveBuyOk.set(0L)
        execLiveBuyFail.set(0L)
        execLiveSellOk.set(0L)
        execLiveSellFail.set(0L)
        execLiveSellPendingFinality.set(0L)
        execPaperBuyOk.set(0L)
        execPaperSellOk.set(0L)
        execPaperPartialOk.set(0L)
        liveBuyFailReasonCounts.clear()
        // V5.0.3810 — reset journal-derived paper labels with paper OK atomics;
        // otherwise reports can show old PAPER_JOURNAL_ROWS with freshly-zero OK counters.
        listOf("PAPER_JOURNAL_ROWS", "TRADEJRNL_REC_PAPER", "TRADEJRNL_REC_LIVE", "TRADEJRNL_REC_PARTIAL", "PAPER_LEARNING_ROW_QUARANTINED").forEach { labelCounts.remove(it) }
        try { ForensicLogger.lifecycle("MODE_COUNTERS_RESET", "mode=$mode") } catch (_: Throwable) {}
    }

    private val fdgLiveAllow   = AtomicLong(0L)
    private val fdgLiveBlock   = AtomicLong(0L)
    private val fdgPaperAllow  = AtomicLong(0L)
    private val fdgPaperBlock  = AtomicLong(0L)
    // V5.0.7685 — authoritative final FDG verdict population.
    // Legacy gate mirror can include advisory/probe paths that are not the final sealed decision.
    private val fdgFinalAllow7685 = AtomicLong(0L)
    private val fdgFinalBlock7685 = AtomicLong(0L)
    private val fdgFinalLiveAllow7685 = AtomicLong(0L)
    private val fdgFinalLiveBlock7685 = AtomicLong(0L)
    private val fdgFinalPaperAllow7685 = AtomicLong(0L)
    private val fdgFinalPaperBlock7685 = AtomicLong(0L)
    // These counters survive an ordinary report reset, but reset on a runtime mode change.
    @Volatile private var fdgCounterStart9320 = System.currentTimeMillis()

    private val execLiveAttempt  = AtomicLong(0L)
    private val execLiveBuyOk    = AtomicLong(0L)
    private val execLiveBuyFail  = AtomicLong(0L)

    // V5.9.1355 P0.5 — public getters for LIVE_MODE_TRANSFER_AUDIT.
    fun fdgLiveAllowCount(): Long = fdgLiveAllow.get()
    fun fdgLiveBlockCount(): Long = fdgLiveBlock.get()
    fun execLiveAttemptCount(): Long = execLiveAttempt.get()
    fun execLiveBuyOkCount(): Long = execLiveBuyOk.get()
    fun execLiveSellOkCount(): Long = com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.terminalEnvelopes7863("LIVE", executionCounterStart7863).size.toLong()
    fun execLiveSellFailCount(): Long = execLiveSellFail.get()
    fun execLiveSellPendingFinalityCount(): Long = execLiveSellPendingFinality.get()
    private val execLiveSellOk   = AtomicLong(0L) // Legacy reset field; success reads canonical terminal positions.
    private val canonicalBuySeen7863 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile private var executionCounterStart7863 = System.currentTimeMillis()
    fun onCanonicalBuyCommitted7863(positionId: String, paperMode: Boolean) {
        if (!paperMode && positionId.isNotBlank() && canonicalBuySeen7863.add(positionId)) {
            execLiveBuyOk.incrementAndGet()
            // V5.0.7948 — every confirmed LIVE buy must reach the journal with its fill.
            com.lifecyclebot.engine.truth.AccountingIntegrity7948.onLiveBuyCommitted7948(positionId)
        }
    }
    private val execLiveSellFail = AtomicLong(0L)
    private val execLiveSellPendingFinality = AtomicLong(0L)
    private val execPaperAttempt = AtomicLong(0L)
    private val execPaperBuyOk   = AtomicLong(0L)
    private val execPaperSellOk  = AtomicLong(0L)
    private val execPaperPartialOk = AtomicLong(0L)

    /** V5.9.998 — operator triage: cache the PerformanceAnalytics block.
     *  db.getAllTrades() + analyze() takes 100-500 ms on a hot DB; we don't
     *  need real-time analytics in the pipeline dump. 30-s stale is fine. */
    @Volatile private var perfAnalyticsCache: String? = null
    @Volatile private var perfAnalyticsCacheAt: Long = 0L
    @Volatile private var perfAnalyticsKey7863: String = ""

    // V5.0.3843 — report mux authority: PerformanceAnalytics must consume the
    // same canonical journal rows as Journal Summary / TradeHistoryStore stats.
    // The legacy TradeDatabase path defaulted many modes to RANGE and could read
    // raw legacy accounting rows, producing contradictions like canonical WR=42.7%
    // beside PerformanceAnalytics WR=9.2% / RANGE-only.
    private fun canonicalPerformanceTrades(limit: Int = 1000): List<TradeRecord> {
        fun sellLike(side: String): Boolean = side.equals("SELL", true) || side.equals("PARTIAL_SELL", true)
        fun isLossPct(p: Double): Boolean = p < -com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.BREAKEVEN_BAND_PCT
        fun isWinPct(p: Double): Boolean = p > com.lifecyclebot.engine.truth.CanonicalOutcomeClassifier6576.BREAKEVEN_BAND_PCT
        val currentMode6651 = if (com.lifecyclebot.engine.RuntimeModeAuthority.isLive()) "live" else "paper"
        return try {
            // Final WR is a StrategyTruth projection: full, trainable terminal
            // closes only. Raw/partial/data-quality rows must never be counted.
            com.lifecyclebot.engine.TradeHistoryStore.getRecentCleanStrategyTerminalTrades(limit.coerceAtLeast(1))
                .asSequence()
                .filter { sellLike(it.side) }
                .filter { it.mode.equals(currentMode6651, true) }
                // V5.0.8169 — the pipeline performance block is the MEME book only;
                // other desks' terminals must not leak into this WR.
                .filter { com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.classify(it) == com.lifecyclebot.engine.truth.DeskPerformanceAuthority6648.Book.MEME }
                .map { t ->
                    val entryTs = t.entryTsMs.takeIf { it > 0L } ?: t.ts
                    val entryPrice = t.entryPriceSnapshot.takeIf { it.isFinite() && it > 0.0 } ?: t.price
                    val solIn = t.entryCostSol.takeIf { it.isFinite() && it > 0.0 } ?: t.sol
                    val pnl = t.netPnlSol.takeIf { it.isFinite() && it != 0.0 } ?: t.pnlSol
                    TradeRecord(
                        tsEntry = entryTs,
                        tsExit = t.ts,
                        symbol = t.sig.ifBlank { t.mint.take(8) },
                        mint = t.mint,
                        mode = t.tradingMode.ifBlank { "STANDARD" },
                        entryPrice = entryPrice,
                        entryScore = t.score,
                        exitPrice = t.price,
                        exitReason = t.reason,
                        heldMins = ((t.ts - entryTs).coerceAtLeast(0L) / 60_000.0),
                        solIn = solIn,
                        solOut = solIn + pnl,
                        pnlSol = pnl,
                        pnlPct = t.pnlPct,
                        isWin = when {
                            isWinPct(t.pnlPct) -> true
                            isLossPct(t.pnlPct) -> false
                            else -> null
                        },
                        isScratch = !isWinPct(t.pnlPct) && !isLossPct(t.pnlPct),
                        source = t.entryPriceSource.ifBlank { t.proofState },
                    )
                }
                .toList()
                .asReversed()
        } catch (_: Throwable) { emptyList() }
    }

    /** V5.9.915 — per-symbol intake counter (top-10 surfaced in dump). */
    private val symbolIntakeCounts = ConcurrentHashMap<String, AtomicLong>()

    /** V5.9.915 — ANR stack frequency. Grouping by top frame so a 10s freeze
     *  on the same call site is one entry, not 40 separate ANR_HINT lines. */
    private val anrStackCounts = ConcurrentHashMap<String, AtomicLong>()

    /** V5.9.915 — bot-loop cycle timing samples (most recent N). */
    private val recentCycleMsSamples = java.util.concurrent.ConcurrentLinkedDeque<Long>()
    private val recentCycleMsSize = AtomicInteger(0)
    private const val CYCLE_SAMPLE_CAP = 50
    private val totalCycleMs = AtomicLong(0L)
    private val maxCycleMs = AtomicLong(0L)
    private val cycleCount = AtomicLong(0L)

    /** V5.0.8440 — DiagnosisBrief8438: the average bot-loop cycle this process (ms; 0 before the first cycle). */
    fun avgCycleMs8440(): Long = cycleCount.get().let { n -> if (n > 0L) totalCycleMs.get() / n else 0L }

    /** V5.0.8448 — the mean of the recent cycle samples (ms; 0 before the first cycle). HandoffReceiverTasks8153 lifetimes. */
    fun recentAvgCycleMs8448(): Long {
        var sum = 0L; var n = 0L
        for (v in recentCycleMsSamples) { sum += v; n++ }
        return if (n > 0L) sum / n else 0L
    }

    /** V5.9.915 — recent executions ring (BUY/SELL with size + mode + reason). */
    data class ExecRecord(
        val tsMs: Long,
        val side: String,
        val mode: String,
        val symbol: String,
        val sizeSol: Double,
        val pnlSol: Double,
        val reason: String,
        val proofState: String = "",
        val positionId: String = "",
        val lane: String = "",
        val entryPriceSnapshot: Double = 0.0,
        val entryMcapUsd: Double = 0.0,
        val entryQtyToken: Double = 0.0,
        val entryCostSol: Double = 0.0,
        val entryPriceSource: String = "",
        val soldQtyToken: Double = 0.0,
        val soldCostBasisSol: Double = 0.0,
        val grossProceedsSol: Double = 0.0,
        val feeSol: Double = 0.0,
        val canonicalConsumedRaw: String = "",
        val economicEventId: String = "",
        val signature: String = "",
        val originalExitReason: String = "",
        val originatingLane: String = "",
    )
    private val recentExecs = java.util.concurrent.ConcurrentLinkedDeque<ExecRecord>()
    private val recentExecsSize = AtomicInteger(0)
    private const val EXEC_RING_CAP = 30

    /** ANR-style hint counter (watchdog long-frame events). */
    private val anrHintCount = AtomicInteger(0)

    /** Long-frame max delta seen (ms). */
    private val maxFrameGapMs = AtomicLong(0L)

    /** Total long-frame ms accumulated (for "time spent stuttering"). */
    private val totalFrameStallMs = AtomicLong(0L)

    /** V5.9.915 — count of sample attempts where main thread was blocked. */
    private val anrSamplesTaken = AtomicLong(0L)

    /** V5.9.915 — Pre-freeze rolling main-thread sample ring.
     *  Every watchdog tick (250ms) we capture (ts, sinceLastAckMs, topFrame)
     *  whether or not main thread is responsive. When a freeze fires, the
     *  dump now shows the last 30 samples = ~7.5s of pre-freeze history,
     *  letting the operator see what main was doing in the seconds
     *  leading up to the hang — not just its stack at the moment the
     *  watchdog noticed. Capped at STACK_RING_CAP. */
    data class StackSample(val tsMs: Long, val sinceLastAckMs: Long, val topFrame: String)
    private val stackRing = java.util.concurrent.ConcurrentLinkedDeque<StackSample>()
    private val stackRingSize = AtomicInteger(0)
    private const val STACK_RING_CAP = 30
    // V5.0.8144 — the watchdog's tick times in a primitive ring, so the Choreographer
    // callback (main thread) never walks the stackRing deque to ask "was it ticking?".
    private val tickRing8144 = RuntimeTickRing8144(STACK_RING_CAP)
    // V5.0.8144 — one FRAME_GAP_WITH_LIVE_MAIN_THREAD_7144 line per 10s from the frame callback; its counter stays exact.
    private val frameGapLineGate8144 = RuntimeRateGate8144(10_000L)

    private fun pushStackSample(sample: StackSample) {
        tickRing8144.record(sample.tsMs)
        stackRing.addLast(sample)
        if (stackRingSize.incrementAndGet() > STACK_RING_CAP) {
            stackRing.pollFirst()
            stackRingSize.decrementAndGet()
        }
    }

    /** Started-at epoch ms (for uptime in dump). */
    private val startedAtMs = AtomicLong(0L)

    /** Read-only current-session boundary for lightweight canonical UI views. */
    fun sessionStartedAtMs7250(): Long = startedAtMs.get()

    // ════════════════════════════════════════════════════════════════
    // Event ring buffer — last N forensic events for clipboard export.
    // ════════════════════════════════════════════════════════════════

    private const val RING_CAP = 150  // V5.9.916 — reduced from 300: 16KB dumpText.setText every 2s was main-thread ANR storm

    /**
     * V5.0.7118 — how many NON-pinned labelled counters the dump renders.
     *
     * Its own budget, not a share of one. See the note at the "Labelled
     * counters" section: the previous arithmetic subtracted the pinned
     * LIFECYCLE/SNAP row count from a total of 40, so once the pinned list
     * passed 40 rows — years of builds ago — every labelInc()-only counter
     * became permanently invisible. 60 rows costs ~3KB against the several
     * hundred pinned rows already rendered, and the hidden tail is counted on a
     * summary line rather than dropped silently.
     */
    private const val NON_PINNED_LABEL_BUDGET_7118 = 60

    // V5.9.1082 — operator complaint: every snapshot displayed
    // "Tag: V5.9.1078" no matter which APK was actually installed
    // (because BUILD_TAG was hardcoded). That meant the operator was
    // told "still on 1078" while running 1081+. The build/version line
    // now reads from BuildConfig.VERSION_NAME (set by Gradle to the
    // real CI build name) so the snapshot tag matches reality.
    // No const anymore — single source of truth via getBuildTag().
    private fun getBuildTag(): String = try {
        // V5.0.8094 — version plus the exact source commit (BuildConfig.GIT_SHA).
        com.lifecyclebot.BuildConfig.VERSION_NAME + "@" + com.lifecyclebot.BuildConfig.GIT_SHA
    } catch (_: Throwable) { "unknown" }

    data class Event(
        val tsMs: Long,
        val tag: String,
        val symbol: String,
        val message: String,
    )

    private val ring = java.util.concurrent.ConcurrentLinkedDeque<Event>()
    internal fun recentDoctorEvents(): List<Event> = doctorTail(ring)

    private val ringSize = java.util.concurrent.atomic.AtomicInteger(0)

    /** Pluggable hook so other singletons can add events without depending on this class first. */
    @Suppress("unused")
    @Volatile var attached: Boolean = true

    // ════════════════════════════════════════════════════════════════
    // Forensic hooks — called from ForensicLogger.
    // ════════════════════════════════════════════════════════════════

    private fun extractModeFromText(text: String): String {
        val m = RX8949_5.find(text)
            ?.groupValues?.getOrNull(1)?.uppercase()
        return when (m) {
            "LIVE" -> "LIVE"
            "PAPER" -> "PAPER"
            else -> ""
        }
    }

    private fun modeFromExec(action: String, fields: String): String = when {
        action.startsWith("LIVE_", ignoreCase = true) -> "LIVE"
        action.startsWith("PAPER_", ignoreCase = true) -> "PAPER"
        else -> extractModeFromText(fields)
    }

    private fun normalizedProofState(mode: String, proofState: String, side: String = ""): String {
        val p = proofState.trim().uppercase()
        if (p in setOf("PAPER_SIMULATED", "LIVE_BROADCAST", "LIVE_SIG_CONFIRMED", "LIVE_BALANCE_CONFIRMED", "LIVE_FINALIZED")) return p
        return when (mode.uppercase()) {
            "PAPER" -> "PAPER_SIMULATED"
            "LIVE" -> "LIVE_BROADCAST"
            else -> ""
        }
    }

    fun recordBackgroundProgress6544(phase: String, nowMs: Long = System.currentTimeMillis()) {
        if (!attached) return
        val key = when (phase.substringBefore('/')) {
            "BOT_LOOP_TICK", "BOTLOOP_BOOT", "ENTER" -> "BG_BOT_LOOP_TICK"
            "SCAN_CB" -> "BG_SCAN_CB"
            "INTAKE" -> "BG_INTAKE"
            "FDG" -> "BG_FDG"
            "EXIT", "EXIT_SWEEP", "CYCLE_EXIT" -> "BG_EXIT"
            else -> return
        }
        bump(backgroundProgressCounts6544, key)
        backgroundProgressLastMs6544.computeIfAbsent(key) { AtomicLong(0L) }.set(nowMs)
    }

    fun onPhase(phaseTag: String, symbol: String, fields: String) {
        if (!attached) return
        if (phaseTag == "LANE_EVAL") {
            val lane = RX8949_1.find(fields)?.groupValues?.getOrNull(1) ?: ""
            if (lane.isNotBlank() && RuntimeConfigOverlay.isLaneDisabled(lane)) {
                bump(laneEvalSuppressedCounts, RuntimeConfigOverlay.normalizeLane(lane))
                bump(labelCounts, "LANE_EVAL_SUPPRESSED_OVERLAY")
                appendEvent(Event(System.currentTimeMillis(), "PHASE/LANE_EVAL_SUPPRESSED", symbol, fields.take(220)))
                return
            }
        }
        if (phaseTag == "FDG") {
            val path = RX8949_2.find(fields)?.groupValues?.getOrNull(1) ?: ""
            if (path.isNotBlank() && RuntimeConfigOverlay.isLaneDisabled(path)) {
                // V5.9.1110 — suppressed FDG is NOT active FDG. The 1108 leak audit
                // showed active=97 and suppressed=97 because this method bumped the
                // active path counter before checking the overlay. Count disabled paths
                // only in fdgSuppressedPathCounts so Active non-QUALITY FDG means a
                // real FinalDecisionGate call reached a disabled lane.
                bump(fdgSuppressedPathCounts, RuntimeConfigOverlay.normalizeLane(path))
                bump(labelCounts, "FDG_SUPPRESSED_OVERLAY")
                appendEvent(Event(System.currentTimeMillis(), "PHASE/FDG_SUPPRESSED", symbol, fields.take(220)))
                return
            }
            if (path.isNotBlank()) bump(fdgPathCounts, RuntimeConfigOverlay.normalizeLane(path))
        }
        val shadowLaneEval4482 = phaseTag == "LANE_EVAL" && (fields.contains("no_fdg=true") || fields.contains("no_extra_fdg=true") || fields.contains("shadow="))
        if (shadowLaneEval4482) {
            bump(labelCounts, "LANE_EVAL_SHADOW_READ_ONLY_4492")
        } else {
            bump(phaseCounts, phaseTag)
        }
        if (phaseTag == "SCAN_CB" && fields.contains("BOT_LOOP_TICK")) {
            bump(labelCounts, "BOT_LOOP_TICK")
            // V5.9.915 — extract prevCycleMs and record cycle timing.
            val m = RX8949_6.find(fields)
            if (m != null) {
                m.groupValues[1].toLongOrNull()?.let { recordCycleMs(it) }
            }
        }
        // V5.9.915 — per-source intake bump for INTAKE phase events.
        if (phaseTag == "INTAKE" && symbol.isNotEmpty()) {
            val srcMatch = RX8949_7.find(fields)
            srcMatch?.groupValues?.get(1)?.let { bump(intakeBySource, it.take(40)) }
            bump(symbolIntakeCounts, symbol.take(20))
        }
        // V5.9.915 — per-lane eval bump for LANE_EVAL phase events.
        // V5.0.6375 — keep shadow/read-floor visibility out of active lane-eval
        // counters. These rows have no FDG/executor work and should not trigger
        // the fanout/leak audit or inflate LANE_EVAL by lane.
        if (phaseTag == "LANE_EVAL") {
            val laneMatch = RX8949_1.find(fields)
            laneMatch?.groupValues?.get(1)?.let { lane ->
                if (shadowLaneEval4482) bump(laneEvalShadowReadOnlyCounts, lane)
                else bump(laneEvalCounts, lane)
            }
        }
        appendEvent(Event(System.currentTimeMillis(), "PHASE/$phaseTag", symbol, fields.take(220)))
    }

    fun onGate(phaseTag: String, symbol: String, allow: Boolean, reason: String) {
        if (!attached) return
        if (phaseTag == "LANE_EVAL") {
            val lane = RX8949_1.find(reason)?.groupValues?.getOrNull(1) ?: ""
            if (lane.isNotBlank() && RuntimeConfigOverlay.isLaneDisabled(lane)) {
                bump(laneEvalSuppressedCounts, RuntimeConfigOverlay.normalizeLane(lane))
                bump(labelCounts, "LANE_EVAL_SUPPRESSED_OVERLAY")
                return
            }
        }
        if (phaseTag == "FDG") {
            if (RuntimeConfigOverlay.isTradingPaused()) {
                bump(labelCounts, "FDG_SUPPRESSED_RUNTIME_PAUSED")
                return
            }
            val path = RX8949_2.find(reason)?.groupValues?.getOrNull(1) ?: ""
            if (path.isNotBlank() && RuntimeConfigOverlay.isLaneDisabled(path)) {
                // V5.9.1110 — disabled-lane FDG gate telemetry is suppressed-only,
                // not active FDG. Keeps QUALITY-only leak audit truthful.
                bump(fdgSuppressedPathCounts, RuntimeConfigOverlay.normalizeLane(path))
                bump(labelCounts, "FDG_SUPPRESSED_OVERLAY")
                return
            }
            if (path.isNotBlank()) bump(fdgPathCounts, RuntimeConfigOverlay.normalizeLane(path))
        }
        bump(phaseCounts, phaseTag)
        if (allow) bump(phaseAllow, phaseTag) else bump(phaseBlock, phaseTag)
        // V5.9.916 — extract lane=… from gate() reasons too so the per-lane
        // LANE_EVAL counter sees MOONSHOT/QUALITY/BLUECHIP permit-deny paths,
        // not just SHITCOIN's unconditional phase() emit. The "only SHITCOIN
        // visible" bug in V5.9.915 dumps was forensics-only — every lane was
        // actually evaluating, but only SHITCOIN emitted via phase() while
        // the others emitted via gate() and slipped past the parser.
        if (phaseTag == "LANE_EVAL") {
            val shadowGateLaneEval6375 = reason.contains("no_fdg=true") || reason.contains("no_extra_fdg=true") || reason.contains("shadow=")
            val laneMatch = RX8949_1.find(reason)
            laneMatch?.groupValues?.get(1)?.let { lane ->
                if (shadowGateLaneEval6375) bump(laneEvalShadowReadOnlyCounts, lane)
                else bump(laneEvalCounts, lane)
            }
        }
        if (!allow) {
            // V5.9.915 — block-reason histogram. Truncate to the first token of
            // the reason so we group "EXCEPTION cls=Foo" across distinct messages.
            // V5.0.7357 — FDG's generic "blocked: <X>" wrapper made the first token
            // the literal "blocked:", so 94 blocks on 5.0.7354 showed as "blocked::"
            // with the real reason cut off. Key on what follows the wrapper.
            val reasonKey = reason.removePrefix("blocked: ").trimStart()
                .substringBefore(' ').take(40).ifEmpty { "unspecified" }
            // V5.0.7213 §ACCEPTANCE_A — "ok" must never be a block reason.
            //
            // OPERATOR DIRECTIVE 7212 §1: "An FDG result must be exactly
            // ALLOW + explicit allow reason, or BLOCK + explicit block reason.
            // 'ok' must never be counted as a block reason. Add invariant:
            // FDG_BLOCK_REASON_OK == 0."
            //
            // The seven BotService call sites are fixed to fall back to
            // approvalReason, but a central invariant is what makes that
            // checkable and what catches the next caller written with `?: "ok"`.
            // A gate that says no without saying why is a gate nobody can
            // audit, and on the 5.0.7212 run it was 68 of 72 FDG blocks.
            if (reasonKey.equals("ok", true) || reasonKey.equals("unspecified", true)) {
                bump(labelCounts, "GATE_BLOCK_REASON_UNEXPLAINED_7213")
                bump(labelCounts, "GATE_BLOCK_REASON_UNEXPLAINED_7213|$phaseTag")
            }
            bump(blockReasonCounts, "$phaseTag/$reasonKey")
        }
        // V5.9.915 — per-mode FDG counters. Other phases don't get this
        // split because only FDG is the live-money gate; SAFETY/V3/EXIT
        // run identically in paper and live so the unified counter is
        // already correct for them.
        if (phaseTag == "FDG") {
            // V5.0.3789 operator fault #5: every FDG decision MUST land in a
            // per-mode counter. Previously, if modeSnapshot was still UNKNOWN
            // (not yet stamped by runtime start), FDG allow=25 produced
            // FDG_LIVE_ALLOW=0 / FDG_LIVE_BLOCK=0 — invalid telemetry. Fall back
            // to the canonical RuntimeModeAuthority so the split is never lost.
            // V5.0.3797 — mixed-mode telemetry fix: derive FDG attribution from
            // the event's own mode= field, not the UI/current snapshot at copy time.
            val eventMode = extractModeFromText(reason)
            val effMode = when (eventMode) {
                "LIVE", "PAPER" -> eventMode
                else -> when (modeSnapshot) {
                    "LIVE", "PAPER" -> modeSnapshot
                    else -> try {
                        if (com.lifecyclebot.engine.RuntimeModeAuthority.isLive()) "LIVE" else "PAPER"
                    } catch (_: Throwable) { "UNKNOWN" }
                }
            }
            when (effMode) {
                "LIVE"  -> if (allow) fdgLiveAllow.incrementAndGet()  else fdgLiveBlock.incrementAndGet()
                "PAPER" -> if (allow) fdgPaperAllow.incrementAndGet() else fdgPaperBlock.incrementAndGet()
                else    -> bump(labelCounts, "FDG_MODE_UNKNOWN_AT_DECISION")
            }
        }
        appendEvent(Event(
            System.currentTimeMillis(),
            if (allow) "GATE_ALLOW/$phaseTag" else "GATE_BLOCK/$phaseTag",
            symbol,
            reason.take(220),
        ))
    }

    fun onDecision(phaseTag: String, symbol: String, verdict: String, score: Int, conf: Int, reason: String) {
        if (!attached) return
        bump(phaseCounts, phaseTag)
        bump(verdictCounts, verdict)
        if (phaseTag == "FDG") {
            // ExecutableOpenGate emits BLOCK for non-executable outcomes and the
            // final sealed verdict otherwise; this is the authoritative population.
            val allowed7685 = verdict.equals("BUY", ignoreCase = true)
            if (allowed7685) fdgFinalAllow7685.incrementAndGet() else fdgFinalBlock7685.incrementAndGet()
            val eventMode7685 = extractModeFromText(reason)
            val effMode7685 = when (eventMode7685) {
                "LIVE", "PAPER" -> eventMode7685
                else -> when (modeSnapshot) {
                    "LIVE", "PAPER" -> modeSnapshot
                    else -> try { if (RuntimeModeAuthority.isLive()) "LIVE" else "PAPER" } catch (_: Throwable) { "UNKNOWN" }
                }
            }
            when (effMode7685) {
                "LIVE" -> if (allowed7685) fdgFinalLiveAllow7685.incrementAndGet() else fdgFinalLiveBlock7685.incrementAndGet()
                "PAPER" -> if (allowed7685) fdgFinalPaperAllow7685.incrementAndGet() else fdgFinalPaperBlock7685.incrementAndGet()
                else -> bump(labelCounts, "FDG_FINAL_MODE_UNKNOWN_7685")
            }
        }
        appendEvent(Event(
            System.currentTimeMillis(),
            "DEC/$phaseTag/$verdict",
            symbol,
            "score=$score conf=$conf $reason".take(220),
        ))
    }

    /**
     * V5.0.7868 — "executor not firing" only when NO buy is proven anywhere: the
     * journal mirror (EXEC_BUY), canonical live finality, or a paper fill.
     * 5.0.7867 printed it beside two confirmed live buys.
     */
    private fun noBuys7868(): Boolean =
        (labelCounts["EXEC_BUY"]?.get() ?: 0L) == 0L && execLiveBuyOk.get() == 0L && execPaperBuyOk.get() == 0L

    /** V5.0.7868 — pure: a live buy refusal that retries the same intent (not a terminal failure). */
    internal fun isNonTerminalBuyDeferral7868(reason: String): Boolean {
        val r = reason.uppercase()
        return r.contains("DEFERRED") || r.contains("_DEFER_") || r.endsWith("_DEFER") || r == "WALLET_BALANCE_ZERO_TRANSIENT"
    }

    private fun liveBuyFailReason(fields: String): String {
        val raw = fields.substringAfter("reason=", "").trim()
        val token = raw.takeWhile { !it.isWhitespace() }.ifBlank { "UNKNOWN" }
        return token.take(200).replace('/', '_').replace('\n', '_').ifBlank { "UNKNOWN" }  // V5.0.8418 — THROWN:<class>:<message 160>
    }

    fun onExec(action: String, symbol: String, fields: String) {
        if (!attached) return
        bump(phaseCounts, "EXEC")
        bump(labelCounts, "EXEC/$action")
        // V5.9.915 — per-mode EXEC outcome counters. Action strings come
        // from the existing ForensicLogger.exec call sites:
        //   "PAPER_BUY", "PAPER_SELL", "LIVE_BUY_ATTEMPT",
        //   "LIVE_BUY_OK", "LIVE_BUY_FAIL", "LIVE_SELL_OK",
        //   "LIVE_SELL_FAIL" (and similar). We pattern-match the
        //   prefix/suffix instead of an enum so new action labels added
        //   in the future are automatically classified.
        // ORDER MATTERS: longer / more specific prefixes first so a generic
        // "LIVE_BUY" doesn't shadow "LIVE_BUY_OK" / "LIVE_BUY_FAIL" once
        // those finer-grained actions are wired by callers.
        val eventMode = modeFromExec(action, fields)
        when {
            action.startsWith("LIVE_BUY_OK")      -> Unit // Proof commit owns success.
            action.startsWith("LIVE_BUY_FAIL")    -> {
                // V5.0.7868 — a deferral retries the same intent; it is not a terminal failure.
                val reason7868 = liveBuyFailReason(fields)
                if (isNonTerminalBuyDeferral7868(reason7868)) bump(labelCounts, "LIVE_BUY_DEFERRED_NOT_FAIL_7868|$reason7868")
                else {
                    execLiveBuyFail.incrementAndGet()
                    bump(liveBuyFailReasonCounts, reason7868)
                }
            }
            action.startsWith("LIVE_BUY_ATTEMPT") -> execLiveAttempt.incrementAndGet()
            action.startsWith("LIVE_BUY")         -> execLiveAttempt.incrementAndGet()  // existing emit site fires this at attempt time
            action.startsWith("LIVE_SELL_OK")     -> Unit // Canonical terminal bus owns success.
            action.startsWith("LIVE_SELL_FAIL")   -> execLiveSellFail.incrementAndGet()
            // PAPER OK counters are journal-attributed in recordExec(); PAPER_BUY/PAPER_SELL
            // exec labels are attempts and must not inflate successful journal rows.
            eventMode == "LIVE" && action.contains("BUY", ignoreCase = true) -> execLiveAttempt.incrementAndGet()
            eventMode == "PAPER" && action.contains("BUY", ignoreCase = true) -> execPaperAttempt.incrementAndGet()
        }
        appendEvent(Event(System.currentTimeMillis(), "EXEC/$action", symbol, fields.take(220)))
    }

    fun onLifecycle(event: String, fields: String) {
        if (!attached) return
        bump(labelCounts, "LIFECYCLE/$event")
        // V5.9.1082 — track the most recent EXECUTION_STATE_BLOCKED so the
        // snapshot top-bar can render an explicit EXECUTION_STATE field. The
        // operator must SEE the bot is paused buying via circuit breaker
        // rather than silently watch the loop tick with no trades.
        if (event == "EXECUTION_STATE_BLOCKED") {
            lastExecutionStateBlockedMs = System.currentTimeMillis()
            lastExecutionStateBlockedFields = fields.take(220)
        }
        // V5.0.3797 — mixed-mode proof attribution. Some live execution/finality
        // evidence is emitted as LIFECYCLE labels, not EXEC labels. Count those
        // from the event authority itself so a PAPER UI snapshot cannot hide live
        // execution in the per-mode block.
        when (event) {
            "MEME_LIVE_EXEC_ENTRY" -> execLiveAttempt.incrementAndGet()
            // Signatures and duplicate lifecycle labels do not prove another fill.
            // V5.0.7832 — wallet reconciliation proves inventory, not that this
            // runtime executed a buy. Keep it out of current-session BUY_OK.
            "LIVE_POSITION_CONFIRMED_FROM_WALLET" ->
                bump(labelCounts, "LIVE_WALLET_RECONCILED_NOT_EXEC_BUY_OK_7832")
            "SELL_FINALITY_PENDING_RETRY", "SELL_VERIFY_INCONCLUSIVE_PENDING" -> execLiveSellPendingFinality.incrementAndGet()
        }
        // V5.9.1046 — V3 reject reason histogram. Extract the normalised
        // V3 reason key from fields like 'mint=… sym=… v3=Rejected
        // reason=V3:RUG_FATAL:TOP_HOLDER' and bump a separate counter.
        // Falls back to v3Decision class name when reason is '(none)'.
        if (event == "REJECTED_FATAL_V3") {
            try {
                val raw = RX8949_8.find(fields)?.groupValues?.get(1)
                val cls = RX8949_3.find(fields)?.groupValues?.get(1) ?: "Unknown"
                val keyRaw = if (raw.isNullOrBlank() || raw == "(none)") cls else raw
                // Normalise: keep only the first 2 colon-segments so
                // 'V3:RUG_FATAL:HOLDER_X' collapses with 'V3:RUG_FATAL:HOLDER_Y'.
                val parts = keyRaw.split(":")
                val key = if (parts.size >= 2) "${parts[0]}:${parts[1]}" else keyRaw
                bump(v3RejectReasonCounts, key.take(80))
            } catch (_: Throwable) {}
        }
        appendEvent(Event(System.currentTimeMillis(), "LIFECYCLE/$event", "", fields.take(220)))
    }

    fun onSnapshot(label: String, fields: String) {
        if (!attached) return
        bump(labelCounts, "SNAP/$label")
        // V5.9.915 — also record cycle timing if this is a LOOP_TOP snapshot.
        if (label == "LOOP_TOP" || label == "BOT_LOOP_TICK") {
            val m = RX8949_6.find(fields)
            if (m != null) m.groupValues[1].toLongOrNull()?.let { recordCycleMs(it) }
        }
        appendEvent(Event(System.currentTimeMillis(), "SNAP/$label", "", fields.take(220)))
    }

    /** Generic event injection point for callers outside ForensicLogger. */
    fun event(tag: String, symbol: String, message: String) {
        if (!attached) return
        bump(labelCounts, tag)
        appendEvent(Event(System.currentTimeMillis(), tag, symbol, message.take(220)))
    }

    /** Hook for TradeHistoryStore — tracked separately because CI funnel cares about it. */
    fun onTradeJournal() {
        if (!attached) return
        bump(labelCounts, "TRADEJRNL_REC")
    }

    /**
     * V5.9.915 — public hook for executions so the dump can surface the last
     * 30 trades right alongside the funnel counts. Called from TradeHistoryStore
     * after each successful journal write.
     */
    fun recordExec(
        side: String,
        mode: String,
        symbol: String,
        sizeSol: Double,
        pnlSol: Double,
        reason: String,
        proofState: String = "",
        positionId: String = "",
        lane: String = "",
        entryPriceSnapshot: Double = 0.0,
        entryMcapUsd: Double = 0.0,
        entryQtyToken: Double = 0.0,
        entryCostSol: Double = 0.0,
        entryPriceSource: String = "",
        soldQtyToken: Double = 0.0,
        soldCostBasisSol: Double = 0.0,
        grossProceedsSol: Double = 0.0,
        feeSol: Double = 0.0,
        canonicalConsumedRaw: String = "",
        economicEventId: String = "",
        occurredAtMs8077: Long = System.currentTimeMillis(),
        signature: String = "",
        originalExitReason: String = "",
        originatingLane: String = "",
    ) {
        if (!attached) return
        val eventMode = when (mode.trim().uppercase()) {
            "LIVE" -> "LIVE"
            "PAPER" -> "PAPER"
            else -> extractModeFromText(reason).ifBlank { mode.trim().uppercase().ifBlank { "UNKNOWN" } }
        }
        val proof = normalizedProofState(eventMode, proofState, side)
        val sideUpper = side.uppercase()
        bump(labelCounts, "EXEC_$sideUpper")
        bump(labelCounts, "EXEC_${eventMode}_$sideUpper")
        bump(labelCounts, "TRADEJRNL_REC_$eventMode")
        if (eventMode == "PAPER") bump(labelCounts, "PAPER_JOURNAL_ROWS")
        if (sideUpper == "PARTIAL_SELL") bump(labelCounts, "TRADEJRNL_REC_PARTIAL")
        if (eventMode == "PAPER") {
            // V5.0.6725 §COUNTER_PARITY_SIDE_BREAKDOWN — the 6724 dump
            // showed paper parity FAIL paperOk=206 rows=345 (139-row
            // divergence). Only `recordExec` emits TRADEJRNL_REC_PAPER +
            // the ok atomics, and it does so paired inside this block,
            // so the divergence can only originate when sideUpper is
            // outside the {BUY, SELL, PARTIAL_SELL} switch below — hitting
            // the else branch that bumps only the "unknown side" counter.
            // This label captures the exact side that leaked so an
            // operator dump reveals which callers are passing unmapped
            // side values (BUY_PARTIAL, REBASE, ADMIT, etc.) allowing a
            // targeted repair in the next push instead of shooting blind.
            try { bump(labelCounts, "PAPER_JOURNAL_SIDE_${sideUpper.take(24).replace(RX8949_4, "_")}") } catch (_: Throwable) {}
            when (sideUpper) {
                "BUY" -> {
                    execPaperBuyOk.incrementAndGet()
                    bump(labelCounts, "PAPER_COUNTER_SIDE_MAPPED")
                    // V5.0.6730 §PROACTIVE_INVENTORY_VELOCITY wire — every
                    // successful paper buy pushes into the velocity counter
                    // so the throughput guard can pre-empt future floods.
                    try { com.lifecyclebot.engine.truth.InventoryVelocityCounters6730.recordBuy("paper") } catch (_: Throwable) {}
                }
                "SELL" -> {
                    execPaperSellOk.incrementAndGet()
                    bump(labelCounts, "PAPER_COUNTER_SIDE_MAPPED")
                    try { com.lifecyclebot.engine.truth.InventoryVelocityCounters6730.recordSell("paper") } catch (_: Throwable) {}
                }
                "PARTIAL_SELL" -> { execPaperPartialOk.incrementAndGet(); bump(labelCounts, "PAPER_COUNTER_SIDE_MAPPED") }
                else -> bump(labelCounts, "PAPER_COUNTER_SKIPPED_UNKNOWN_SIDE")
            }
            bump(labelCounts, "PAPER_COUNTER_INCREMENTED_FROM_JOURNAL")
        }
        if (proof.isNotBlank()) bump(labelCounts, "PROOF_$proof")
        if (positionId.isNotBlank()) bump(labelCounts, "TRADEJRNL_POSITION_LINKED")
        if (entryPriceSnapshot > 0.0) bump(labelCounts, "TRADEJRNL_ENTRY_SNAPSHOT_VISIBLE")
        recentExecs.addLast(ExecRecord(
            tsMs = occurredAtMs8077,
            signature = signature, originalExitReason = originalExitReason, originatingLane = originatingLane,
            side = side,
            mode = eventMode,
            symbol = symbol,
            sizeSol = sizeSol,
            pnlSol = pnlSol,
            reason = reason,
            proofState = proof,
            positionId = positionId,
            lane = lane,
            entryPriceSnapshot = entryPriceSnapshot,
            entryMcapUsd = entryMcapUsd,
            entryQtyToken = entryQtyToken,
            entryCostSol = entryCostSol,
            entryPriceSource = entryPriceSource,
            soldQtyToken = soldQtyToken,
            soldCostBasisSol = soldCostBasisSol,
            grossProceedsSol = grossProceedsSol,
            feeSol = feeSol,
            canonicalConsumedRaw = canonicalConsumedRaw,
            economicEventId = economicEventId,
        ))
        if (recentExecsSize.incrementAndGet() > EXEC_RING_CAP) {
            recentExecs.pollFirst()
            recentExecsSize.decrementAndGet()
        }
    }

    private fun recordCycleMs(ms: Long) {
        if (ms <= 0) return
        recentCycleMsSamples.addLast(ms)
        if (recentCycleMsSize.incrementAndGet() > CYCLE_SAMPLE_CAP) {
            recentCycleMsSamples.pollFirst()
            recentCycleMsSize.decrementAndGet()
        }
        totalCycleMs.addAndGet(ms)
        cycleCount.incrementAndGet()
        var prev = maxCycleMs.get()
        while (ms > prev && !maxCycleMs.compareAndSet(prev, ms)) { prev = maxCycleMs.get() }
    }

    // ════════════════════════════════════════════════════════════════
    // ANR detector — V5.9.915 watchdog-thread sampler.
    //   Choreographer.FrameCallback (legacy) still measures durations.
    //   New: a 250ms-cadence watchdog thread that pings the main-thread
    //   Handler. If a ping isn't ACKed in > LONG_FRAME_THRESHOLD_MS,
    //   we sample mainThread.stackTrace WHILE STILL BLOCKED — that
    //   shows the actual blocking call site rather than the post-hoc
    //   captureMainThreadStack frames we used to see.
    // ════════════════════════════════════════════════════════════════

    private const val LONG_FRAME_THRESHOLD_MS = 700L  // > 700ms gap = "the bot froze"
    private const val WATCHDOG_INTERVAL_MS    = 250L
    // V5.9.915 — operator audit: ignore Choreographer gaps > 60s as
    // they are virtually certain to be screen-off / Doze / background
    // gaps rather than legitimate UI stalls. ActivityManager force-
    // closes a foreground app long before this for genuine hangs.
    private const val MAX_REAL_STALL_MS       = 60_000L
    @Volatile private var anrInstalled = false
    private var lastFrameNs: Long = 0L
    @Volatile private var watchdogThread: HandlerThread? = null
    @Volatile private var mainHandler: Handler? = null

    /**
     * Install the main-thread frame monitor + watchdog. Idempotent;
     * safe to call from BotService.onCreate OR from the activity's
     * onCreate (whichever fires first wins). Must be called on the
     * main thread.
     */
    fun installAnrWatcherOnMainThread() {
        if (anrInstalled) return
        if (Looper.myLooper() != Looper.getMainLooper()) return
        anrInstalled = true
        if (startedAtMs.get() == 0L) startedAtMs.set(System.currentTimeMillis())

        val mainThread = Looper.getMainLooper().thread
        mainHandler = Handler(Looper.getMainLooper())

        // Choreographer still records duration of long frames (cheap).
        val choreo = try { Choreographer.getInstance() } catch (_: Throwable) { null }
        choreo?.postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val prev = lastFrameNs
                lastFrameNs = frameTimeNanos
                if (prev != 0L) {
                    val deltaMs = (frameTimeNanos - prev) / 1_000_000L
                    // V5.9.915 — operator audit (build-2733 dump showed
                    // maxFrameGapMs=229,816ms / stall=40% which was a
                    // FALSE READING. The Choreographer callback simply
                    // stops firing when the screen is off / app is in
                    // Doze / background, then resumes — yielding a delta
                    // that's the entire screen-off duration. We were
                    // accounting for that as a "main thread stall".
                    //
                    // Guard: any gap > MAX_REAL_STALL_MS (60s) is almost
                    // certainly screen-off / Doze. Skip accumulation so
                    // the stall % stays honest. Anything real (a JS-style
                    // UI freeze) caps at ~30s before ActivityManager kills
                    // the process — 60s is comfortably above the worst
                    // legitimate stall a foreground app can survive.
                    //
                    // V5.0.6311 — BOOT-WARMUP EXCLUSION (P0-C). Cold-start
                    // legitimately consumes 5-40s on the main thread doing
                    // Application.onCreate + AndroidX inflation + all the
                    // SharedPreferences reads + PositionPersistence load +
                    // corpus-seed schedulers. Those aren't ANRs; they're
                    // unavoidable one-time boot cost. Excluding them from
                    // the sticky max keeps operators focused on real
                    // steady-state stalls. The Choreographer's very first
                    // real frame arrives once the Activity is drawn, so
                    // uptime > 15s is a robust "past boot" gate.
                    val uptimeMs = System.currentTimeMillis() - startedAtMs.get()
                    val pastBootWarmup = uptimeMs > 15_000L
                    // V5.0.7049 §THE_ANR_METRIC_WAS_TIMING_THE_OPERATOR.
                    //
                    // The 60s screen-off guard above is not enough. The
                    // Choreographer stops receiving vsync whenever NO ACTIVITY
                    // IS VISIBLE, not only when the screen is off — so an
                    // operator who backgrounds the app for 46 seconds to take a
                    // screenshot comes back to a 46,467ms "frame gap" that is
                    // under the 60s ceiling and past the 15s boot gate, and it
                    // is booked as a main-thread stall.
                    //
                    // That is exactly what the 5.0.7047 snapshot shows, and the
                    // proof is in the same block:
                    //
                    //   Max frame gap: 46467 ms · Stall 19.3%
                    //   Watchdog samples taken: 0
                    //   MAIN_UI_STOP_INACTIVATED_6300: 6
                    //
                    // The watchdog thread exists to sample the main thread WHILE
                    // IT IS BLOCKED. If the main thread had genuinely been stuck
                    // for 46 seconds it would have sampled it many times over.
                    // It sampled it ZERO times, and the rolling pre-freeze trace
                    // shows nothing but ~250ms idle gaps. Nothing was blocked;
                    // the app was in the background.
                    //
                    // This sent us at MainActivity.onCreate and a 6,884-line
                    // layout, which is why the "ANR" appeared at 41s in 7044,
                    // vanished to 0ms in 7045 and returned at 46s in 7047 with
                    // no code change in between — it was tracking how long the
                    // operator spent in another app, not how long the UI froze.
                    //
                    // Gate on the visibility authority the rest of the app
                    // already uses (BotService:539 reads the same call). An
                    // invisible-window gap is recorded under its own label so it
                    // stays auditable instead of silently vanishing.
                    // V5.0.7109 §7049_ASKED_THE_RIGHT_QUESTION_AT_THE_WRONG_TIME.
                    //
                    // isAnyActivityVisible6487() is read HERE, inside the frame
                    // callback — and a frame callback only runs once a frame
                    // arrives, which only happens once the app is visible again.
                    // So the 7049 gate was evaluated at the END of the very gap
                    // it classifies and always saw `true`. The device shows the
                    // consequence exactly: MAIN_UI_STOP_INACTIVATED_6300 = 7
                    // background cycles, FRAME_GAP_WHILE_UI_NOT_VISIBLE_7049 = 0.
                    // The label 7049 introduced has never fired, while
                    // maxFrameGap reports 41,791ms and the pre-freeze trace shows
                    // nothing but ~250ms idle polls on nativePollOnce.
                    //
                    // A gap must be judged over its DURATION. If the app had
                    // nothing visible at any point inside [now - deltaMs, now],
                    // the Choreographer was starved of vsync for that reason and
                    // the main thread was not stuck.
                    val nowMs7109 = System.currentTimeMillis()
                    val gapStart7109 = nowMs7109 - deltaMs
                    val invisibleDuringGap7109 = try {
                        val stamp = com.lifecyclebot.AATEApp.lastInvisibleAtMs7109()
                        stamp > 0L && stamp >= gapStart7109 && stamp <= nowMs7109
                    } catch (_: Throwable) { false }
                    val uiVisible7049 = try {
                        com.lifecyclebot.AATEApp.isAnyActivityVisible6487() && !invisibleDuringGap7109
                    } catch (_: Throwable) { true }
                    // V5.0.7144 — ASK THE INSTRUMENT THAT WAS ACTUALLY RUNNING.
                    //
                    // The operator's 5.0.7140 device reports maxFrameGap=36316ms
                    // and "Stall 25.6% of uptime" from THREE hints, with
                    // "Watchdog samples taken: 1" and every captured frame being
                    // android.os.MessageQueue.nativePollOnce — the IDLE stack.
                    //
                    // Those two readings cannot both describe a blocked main
                    // thread. The rolling ring below samples on a 250ms tick and
                    // its last thirty entries are an unbroken ~250ms cadence
                    // right up to the report. A main thread that is genuinely
                    // stuck cannot post its own 250ms watchdog ticks; a
                    // Choreographer starved of vsync while the thread keeps
                    // running is exactly what an unbroken ring plus a huge frame
                    // delta looks like.
                    //
                    // 7109 already saw this and checked lastInvisibleAtMs7109,
                    // which only helps when an invisibility stamp happens to
                    // land inside the window. When it does not — screen still
                    // on, activity covered, or the stamp never written — a
                    // rendering absence is counted as a stall and the operator
                    // is shown a quarter of their uptime as frozen.
                    //
                    // So corroborate before accusing. If the ring kept ticking
                    // across the gap, the main thread was alive and this is a
                    // frame-delivery gap, not an ANR. Counted under its own
                    // label so the number is still visible without being
                    // conflated with a real stall. This changes ONLY the
                    // classification of a measurement; nothing about scheduling,
                    // work placement or the loop is touched.
                    val ringAliveDuringGap7144 = try {
                        val gapStart = nowMs7109 - deltaMs
                        // A live sampler produces a tick roughly every 250ms.
                        // Require several inside the window so one stale entry
                        // cannot vouch for a long gap.
                        val inWindow = tickRing8144.countInWindow(gapStart, nowMs7109)  // V5.0.8144 — no deque walk on main
                        inWindow >= 3
                    } catch (_: Throwable) { false }
                    if (deltaMs > LONG_FRAME_THRESHOLD_MS && ringAliveDuringGap7144 && uiVisible7049) {
                        bump(labelCounts, "FRAME_GAP_WITH_LIVE_MAIN_THREAD_7144")
                        if (frameGapLineGate8144.admit(nowMs7109)) try {
                            ForensicLogger.lifecycle(
                                "FRAME_GAP_WITH_LIVE_MAIN_THREAD_7144",
                                "deltaMs=$deltaMs ringSamplesInGap=${
                                    tickRing8144.countInWindow(nowMs7109 - deltaMs, nowMs7109)
                                } suppressedSinceLast=${frameGapLineGate8144.takeSuppressed()} action=frame_delivery_gap_not_counted_as_stall",
                            )
                        } catch (_: Throwable) {}
                    } else if (deltaMs > LONG_FRAME_THRESHOLD_MS && !uiVisible7049) {
                        bump(labelCounts, "FRAME_GAP_WHILE_UI_NOT_VISIBLE_7049")
                    } else if (deltaMs > LONG_FRAME_THRESHOLD_MS && deltaMs <= MAX_REAL_STALL_MS && pastBootWarmup) {
                        anrHintCount.incrementAndGet()
                        totalFrameStallMs.addAndGet(deltaMs)
                        var prevMax = maxFrameGapMs.get()
                        while (deltaMs > prevMax && !maxFrameGapMs.compareAndSet(prevMax, deltaMs)) {
                            prevMax = maxFrameGapMs.get()
                        }
                    } else if (deltaMs > LONG_FRAME_THRESHOLD_MS && !pastBootWarmup) {
                        // Boot-warmup stall — count it under a dedicated
                        // label so it's still visible in the report, just
                        // not conflated with steady-state ANRs.
                        bump(labelCounts, "BOOT_WARMUP_FRAME_STALL_6311")
                    }
                }
                Choreographer.getInstance().postFrameCallback(this)
            }
        })

        // V5.9.915 — watchdog thread that samples mainThread WHILE blocked.
        val hThread = HandlerThread("ANR_Watchdog", Thread.MIN_PRIORITY).apply { start() }
        watchdogThread = hThread
        val watchdogHandler = Handler(hThread.looper)
        val ackTs = AtomicLong(SystemClock.elapsedRealtime())
        val mainPing = Runnable { ackTs.set(SystemClock.elapsedRealtime()) }

        watchdogHandler.post(object : Runnable {
            // De-dup so a 10s freeze on the same call only emits a single ANR_HINT
            // (followed by aggregated count) instead of 40 lines.
            private var lastReportedKey: String = ""
            private var lastReportedAtMs: Long = 0L

            override fun run() {
                try {
                    val now = SystemClock.elapsedRealtime()
                    val gap = now - ackTs.get()

                    // V5.9.915 — sample main-thread top frame EVERY tick (not just
                    // on freeze) and push to the rolling ring. Cheap (~1ms),
                    // gives us 7.5s of pre-freeze history when a hang fires.
                    val tickTrace = try {
                        captureMainThreadStack(mainThread)
                    } catch (_: Throwable) { "" }
                    val tickTop = tickTrace.lineSequence()
                        .firstOrNull { it.contains("com.lifecyclebot") }?.trim()
                        ?: tickTrace.lineSequence().firstOrNull()?.trim()
                        ?: "(idle)"
                    pushStackSample(StackSample(System.currentTimeMillis(), gap, tickTop.take(160)))

                    if (gap > LONG_FRAME_THRESHOLD_MS && gap <= MAX_REAL_STALL_MS) {
                        // Main thread hasn't acked in > 700ms — reuse the tick
                        // sample we just captured rather than re-walking the
                        // stack a second time.
                        val trace = tickTrace.ifBlank { "(stack capture failed)" }
                        val topFrame = tickTop

                        // V5.9.1151 — watchdog false-positive fix.
                        // Previously, once gap crossed 700ms we stopped posting
                        // fresh pings until gap fell below threshold. If the main
                        // thread recovered but no ping was queued, ackTs stayed old
                        // and the watchdog kept emitting fake ANR_HINTs forever
                        // (nativePollOnce/Unsafe.park dominated 3117). Always post
                        // the next ping; count/log only while the current ping is
                        // genuinely late.
                        mainHandler?.post(mainPing)

                        bump(anrStackCounts, topFrame.take(120))
                        anrSamplesTaken.incrementAndGet()

                        // Throttle event emission: one ANR_HINT every 5s per
                        // unique top frame. Long freezes on the same call get
                        // grouped via the anrStackCounts counter above.
                        val emitNow = topFrame != lastReportedKey ||
                                (System.currentTimeMillis() - lastReportedAtMs) > 5_000L
                        if (emitNow) {
                            lastReportedKey = topFrame
                            lastReportedAtMs = System.currentTimeMillis()
                            val preRingSb = StringBuilder()
                            preRingSb.append("\n--- pre-freeze rolling main-thread sample (last 30) ---\n")
                            val ringSnapshot = stackRing.toList()
                            for (smp in ringSnapshot.asReversed()) {
                                preRingSb.append("  +").append(smp.sinceLastAckMs.toString().padStart(5))
                                    .append("ms  ").append(smp.topFrame).append('\n')
                            }
                            appendEvent(Event(
                                System.currentTimeMillis(),
                                "ANR_HINT",
                                "",
                                "main thread blocked for ${gap}ms — top frame: $topFrame\n$trace$preRingSb",
                            ))

                            // V5.9.1258 — auto-surface the blocking call-site to
                            // the operator (Telegram/Discord) instead of burying it
                            // in the forensic dump. Only on SEVERE stalls (>3s) so
                            // minor blips don't alert; already throttled to one fire
                            // per unique top-frame per 5s by the emitNow gate above.
                            // Fail-open: never let alerting break the watchdog.
                            if (gap > 3_000L) {
                                try {
                                    val ctx = BotService.instance?.applicationContext
                                    if (ctx != null) {
                                        val cfgNow = com.lifecyclebot.data.ConfigStore.load(ctx)
                                        TradeAlerts.onMainThreadStall(cfgNow, topFrame, gap)
                                    }
                                } catch (_: Throwable) { /* alerting must never crash the watchdog */ }
                            }
                        }
                    } else {
                        // Main has been responsive — ping for the next round.
                        mainHandler?.post(mainPing)
                    }
                } catch (_: Throwable) {
                    // Never let the watchdog crash itself.
                }
                watchdogHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
            }
        })
    }

    /**
     * Capture a compact main-thread stack-trace string. Used both by
     * the watchdog (during the freeze) and the post-hoc Choreographer
     * sample (no longer relied upon for diagnostics).
     */
    private fun captureMainThreadStack(t: Thread): String {
        val frames = t.stackTrace ?: return "(no frames)"
        if (frames.isEmpty()) return "(empty stack)"
        val sb = StringBuilder()
        var emitted = 0
        for (f in frames) {
            val cls = f.className ?: ""
            // Skip our own watchdog sampler frames so we don't pollute output.
            if (cls.startsWith("com.lifecyclebot.engine.PipelineHealthCollector")) continue
            if (cls.startsWith("java.lang.Thread") && f.methodName == "getStackTrace") continue
            if (cls.startsWith("dalvik.system.VMStack")) continue
            val isOurs = cls.startsWith("com.lifecyclebot")
            if (emitted < 6 || isOurs) {
                sb.append("    at ").append(cls).append('.').append(f.methodName)
                if (f.fileName != null) {
                    sb.append('(').append(f.fileName).append(':').append(f.lineNumber).append(')')
                }
                sb.append('\n')
                emitted++
                if (emitted >= 24) break
            }
        }
        return sb.toString().trimEnd()
    }

    // ════════════════════════════════════════════════════════════════
    // Read paths — snapshot + clipboard dump.
    // ════════════════════════════════════════════════════════════════

    private val reportRevision6522 = java.util.concurrent.atomic.AtomicLong(0L)

    data class Snapshot(
        val reportRevision: Long,
        val canonicalTradeCounts: com.lifecyclebot.engine.truth.CanonicalTradeCounts6522,
        val startedAtMs: Long,
        val nowMs: Long,
        val phaseCounts: Map<String, Long>,
        val phaseAllow: Map<String, Long>,
        val phaseBlock: Map<String, Long>,
        val verdictCounts: Map<String, Long>,
        val labelCounts: Map<String, Long>,
        val intakeBySource: Map<String, Long>,
        val laneEvalCounts: Map<String, Long>,
        val laneEvalShadowReadOnlyCounts: Map<String, Long>,
        val laneEvalSuppressedCounts: Map<String, Long>,
        val fdgPathCounts: Map<String, Long>,
        val fdgSuppressedPathCounts: Map<String, Long>,
        val blockReasonCounts: Map<String, Long>,
        val liveBuyFailReasonCounts: Map<String, Long>,
        val v3RejectReasonCounts: Map<String, Long>,
        val symbolIntakeCounts: Map<String, Long>,
        val anrStackCounts: Map<String, Long>,
        val recentExecs: List<ExecRecord>,
        val anrHints: Int,
        val anrSamplesTaken: Long,
        val maxFrameGapMs: Long,
        val totalFrameStallMs: Long,
        val recentCycleMsSamples: List<Long>,
        val totalCycleMs: Long,
        val cycleCount: Long,
        val maxCycleMs: Long,
        val recentEvents: List<Event>,
        val stackRing: List<StackSample>,
    )

    fun anrHintCountNow(): Int = anrHintCount.get()
    fun maxFrameGapMsNow(): Long = maxFrameGapMs.get()

    // V5.0.8144 — point reads for periodic readers (dashboard tile, health header, the
    // trading loop's fan-out check). snapshot() copies every map and both rings; these read one key.
    fun phaseCountNow8144(phase: String): Long = phaseCounts[phase]?.get() ?: 0L
    private fun labelCountNow8144(label: String): Long = labelCounts[label]?.get() ?: 0L

    /** V5.0.8144 — the immutable handful of numbers the Pipeline tile and health header draw. */
    fun badges8144(): RuntimePipelineBadges8144 =
        RuntimePipelineBadges8144.read8144(::phaseCountNow8144, ::labelCountNow8144, anrHintCount.get(), maxFrameGapMs.get())

    /** V5.0.8144 — phase counters for [phases] only, in the shape `Snapshot.phaseCounts` callers already read. */
    data class PhaseView8144(val phaseCounts: Map<String, Long>)

    fun phaseView8144(vararg phases: String): PhaseView8144 =
        PhaseView8144(phases.associateWith { phaseCountNow8144(it) })

    fun recentEventCount(tag: String, windowMs: Long = 120_000L): Long {
        val cutoff = System.currentTimeMillis() - windowMs.coerceAtLeast(1L)
        return try { ring.count { it.tsMs >= cutoff && it.tag == tag }.toLong() } catch (_: Throwable) { 0L }
    }

    fun scannerRecentlyActive(windowMs: Long = 15_000L): Boolean {
        val cutoff = System.currentTimeMillis() - windowMs
        return try {
            ring.any { it.tsMs >= cutoff && (it.tag == "PHASE/SCAN_CB" || it.tag == "PHASE/INTAKE" || it.tag == "LIFECYCLE/SCANNER_SOURCE_DONE") }
        } catch (_: Throwable) { false }
    }

    data class ExecutionSpineCounters6735(
        val safety: Long, val v3: Long, val labels: Map<String, Long>,
    )

    /** Pure counter sample: no journal, wallet, trade-count or reconciliation reads. */
    fun executionSpineCounters6735(keys: List<String>): ExecutionSpineCounters6735 =
        ExecutionSpineCounters6735(
            phaseCounts["SAFETY"]?.get() ?: 0L,
            phaseCounts["V3"]?.get() ?: 0L,
            keys.associateWith { labelCounts[it]?.get() ?: 0L },
        )

    fun snapshot(): Snapshot {
        val events = ring.toList()
        val revision6522 = reportRevision6522.incrementAndGet()
        val started6522 = startedAtMs.get()
        val attempts6522 = execLiveAttempt.get() + execPaperAttempt.get()
        val canonicalCounts6522 = com.lifecyclebot.engine.truth.CanonicalTradeCountAuthority6522.capture(started6522, revision6522, attempts6522)
        return Snapshot(
            reportRevision         = revision6522,
            canonicalTradeCounts   = canonicalCounts6522,
            startedAtMs            = started6522,
            nowMs                  = System.currentTimeMillis(),
            phaseCounts            = phaseCounts.mapValues { it.value.get() },
            phaseAllow             = phaseAllow.mapValues  { it.value.get() },
            phaseBlock             = phaseBlock.mapValues  { it.value.get() },
            verdictCounts          = verdictCounts.mapValues { it.value.get() },
            labelCounts            = labelCounts.mapValues { it.value.get() },
            intakeBySource         = intakeBySource.mapValues { it.value.get() },
            laneEvalCounts         = laneEvalCounts.mapValues { it.value.get() },
            laneEvalShadowReadOnlyCounts = laneEvalShadowReadOnlyCounts.mapValues { it.value.get() },
            laneEvalSuppressedCounts = laneEvalSuppressedCounts.mapValues { it.value.get() },
            fdgPathCounts          = fdgPathCounts.mapValues { it.value.get() },
            fdgSuppressedPathCounts = fdgSuppressedPathCounts.mapValues { it.value.get() },
            blockReasonCounts      = blockReasonCounts.mapValues { it.value.get() },
            liveBuyFailReasonCounts = liveBuyFailReasonCounts.mapValues { it.value.get() },
            v3RejectReasonCounts   = v3RejectReasonCounts.mapValues { it.value.get() },
            symbolIntakeCounts     = symbolIntakeCounts.mapValues { it.value.get() },
            anrStackCounts         = anrStackCounts.mapValues { it.value.get() },
            recentExecs            = recentExecs.toList(),
            anrHints               = anrHintCount.get(),
            anrSamplesTaken        = anrSamplesTaken.get(),
            maxFrameGapMs          = maxFrameGapMs.get(),
            totalFrameStallMs      = totalFrameStallMs.get(),
            recentCycleMsSamples   = recentCycleMsSamples.toList(),
            totalCycleMs           = totalCycleMs.get(),
            cycleCount             = cycleCount.get(),
            maxCycleMs             = maxCycleMs.get(),
            recentEvents           = events,
            stackRing              = stackRing.toList(),
        )
    }

    /**
     * Render the full diagnostic dump for clipboard export.
     *
     * V5.9.915 — expanded sections:
     *   - Pipeline funnel (CI parity)
     *   - Bot-loop cycle timing
     *   - Gate allow/block tally
     *   - Top block reasons (histogram)
     *   - Per-source intake (PUMP_PORTAL_WS / RAYDIUM / etc.)
     *   - Per-lane eval (SHITCOIN / MOONSHOT / QUALITY / BLUECHIP)
     *   - Decision verdicts
     *   - Top intaked symbols (Top 15)
     *   - Recent executions (last 30 BUY/SELL)
     *   - ANR / main-thread health (watchdog samples)
     *   - ANR top blocking call sites
     *   - Labelled counters
     *   - Recent forensic events
     *   - Interpretation cheat-sheet
     */
    /**
     * V5.0.7213 §WHAT_IS_HELD_VS_WHAT_IS_PROTECTED, moved out of dumpText by
     * V5.0.7809 (dumpText is pinned) and corrected: exit scope is the
     * protective exit scope (OPEN rows + funded LIVE quarantines), and the
     * quarantine count is split FUNDED vs UNFUNDED. 5.0.7808 printed
     * quarantinedOutOfScope=17 over every quarantined row of every mode
     * (paper, journal replay, proven-zero, dust), which read as 17 unprotected
     * holdings. Only a funded row outside the scope is unprotected inventory,
     * and that number is now printed on its own (must be 0). Field Manual L39, L407.
     */
    /**
     * V5.0.7830 — the resident discovery workers, moved out of dumpText (a
     * pinned method may not grow): the 7807 resident hunters and the Groq
     * compound web scout (runs, okCalls, rateLimited, candidatesReturned,
     * verified, unverified, emitted, channelsDiscovered, lastError).
     * Field Manual L412.
     */
    private fun appendResidentDiscovery7830(sb: StringBuilder, report: Snapshot) {
        BotImprovementReport8168.append(sb, report.labelCounts, report.nowMs)
        try { com.lifecyclebot.engine.cortex.CortexAudit8169.append(sb, report.labelCounts, report.intakeBySource, report.nowMs) } catch (_: Throwable) { sb.append("CORTEX / SCANNER / HUNTER AUDIT (8169): unavailable\n") }  // V5.0.8169
        sb.append("  Resident hunters (§7807):     ").append(
            try { com.lifecyclebot.engine.market.ResidentHunterWorker7807.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Groq web scout (§7830):       ").append(
            try { com.lifecyclebot.engine.market.GroqTokenScout7830.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        // V5.0.7830 — public Telegram call sweeper: channels(active/dead), sweeps,
        // newPosts, casExtracted, verified, emitted, topChannels, lastError.
        sb.append("  Telegram call sweeper (§7830): ").append(
            try { com.lifecyclebot.engine.market.TelegramCallSweeper7830.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
    }

    private fun appendExitCoverage7809(sb: StringBuilder) {
        try {
            val cpa = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
            val exitScope7213 = cpa.openPositions().size
            val protectiveScope7809 = cpa.protectiveExitScope7809().size
            val lc7213 = cpa.classifyLifecycles()
            val lifecycleOpen7213 =
                (lc7213.byLifecycle[com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN] ?: 0) +
                    (lc7213.byLifecycle[com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED] ?: 0)
            val drainedOpen7213 = (lifecycleOpen7213 - exitScope7213).coerceAtLeast(0)
            val q7809 = cpa.quarantineAudit7809()
            sb.append("  Exit coverage (§7213):        ")
                .append("exitScope=").append(protectiveScope7809)
                .append(" openRows=").append(exitScope7213)
                .append(" lifecycleOpen=").append(lifecycleOpen7213)
                .append(" drainedOpenOutOfScope=").append(drainedOpen7213)
                .append(" quarantinedOutOfScope=").append(q7809.fundedOutsideExitScope)
                .append(" ledgerTotal=").append(lc7213.total)
                .append("\n")
            sb.append("  Quarantine audit (§7809):     ")
                .append("quarantined=").append(q7809.total)
                .append(" fundedLive=").append(q7809.funded)
                .append(" fundedOutsideExitScope=").append(q7809.fundedOutsideExitScope)
                .append(" unfunded=").append(q7809.unfunded)
                .append(" unfundedByKind=").append(q7809.unfundedByKind.entries.joinToString(",") { "${it.key}:${it.value}" })
                // V5.0.7948 — unfunded rows (paper/replay/zero-qty) are bookkeeping residue.
                .append(if (q7809.unfunded > 0) " [unfunded=historical residue: excluded from learning and live inventory]" else "")
                .append("\n")
            sb.append("  Exit hot path (§7809):        ")
                .append(com.lifecyclebot.engine.sell.ExitHotPath7809.statusLine())
                .append("\n")
            // V5.0.8184 — paper refused while LIVE, by source; frozen / quietly closed paper positions.
            sb.append("  Live no-paper (§8184):        ").append(LiveNoPaper8184.statusLine8184()).append("\n")
            try { sb.append("  Evidence hold (§8336):        ").append(com.lifecyclebot.engine.truth.FdgGate8365.evidenceAndGates8418()).append("\n") } catch (_: Throwable) {}
            try { sb.append("  Evidence shadow (§8344):      ").append(com.lifecyclebot.engine.truth.EvidenceShadow8344.statusLine8344(com.lifecyclebot.engine.truth.EvidenceHold8336.startMs8336)).append("\n") } catch (_: Throwable) {}
            try { sb.append("  Explore shadow (§8347):       ").append(com.lifecyclebot.engine.truth.ExploreShadow8347.statusLine8347(com.lifecyclebot.engine.truth.EvidenceHold8336.startMs8336)).append("\n") } catch (_: Throwable) {}
            try { sb.append("  Live vs shadow (§8366):       ").append(com.lifecyclebot.engine.truth.ShadowAlign8366.statusLine8366()).append("\n") } catch (_: Throwable) {}
            sb.append("  Exit no inventory 9499 ").append(ExitAudit9497.noInventory9499.report()).append('\n')
            val unprotected7213 = drainedOpen7213 + q7809.fundedOutsideExitScope
            if (unprotected7213 > 0) {
                labelInc("PROTECTIVE_EXIT_HOLDINGS_OUTSIDE_EXIT_SCOPE_7213")
                sb.append("     ⚠️  $unprotected7213 ledger row(s) are inventory the protective exit\n")
                sb.append("         engine cannot reach: drained-open rows carry no quantity to sell\n")
                sb.append("         and a FUNDED quarantine outside the protective exit scope cannot\n")
                sb.append("         latch a stop.\n")
            }
            if (protectiveScope7809 == 0 && (lifecycleOpen7213 > 0 || q7809.fundedOutsideExitScope > 0)) {
                labelInc("PROTECTIVE_EXIT_SCOPE_EMPTY_WITH_LEDGER_ROWS_7213")
                sb.append("     ⚠️  exitScope=0 against $lifecycleOpen7213 open ledger row(s), ${q7809.fundedOutsideExitScope} funded outside scope: the exit engine\n")
                sb.append("         has NOTHING to evaluate. Read the scheduler's emptyInvTicks, not\n")
                sb.append("         its starvations, and check admission (§6636 basis invariant).\n")
            }
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.6306 — paste-safe snapshot alias for the Copy button. Same body as
     * dumpText() (delegated below) but the distinct name lets the GoldenTape
     * regression guard specifically block direct `dumpText()` calls from UI
     * click paths while allowing this bounded, thread-safe entry point.
     */
    fun pasteSafeSnapshot(): String = dumpText()

    /** V5.0.7962 — Smart Money (§7422) accounting, then Expert wallets (§7962): histories, learning, COPY tier. */
    private fun smartMoneyLines7962(): String {
        val sb = StringBuilder()
        sb.append("  Smart Money (§7422): detected=").append(
            try { SmartMoneyBridgeHealth7422.detectedCount() } catch (_: Throwable) { 0L }
        ).append(" candidatesCreated=").append(
            try { SmartMoneyBridgeHealth7422.candidatesCreated() } catch (_: Throwable) { 0L }
        ).append(" contributorsAttached=").append(
            try { SmartMoneyBridgeHealth7422.contributorsAttached() } catch (_: Throwable) { 0L }
        ).append(" rejected=").append(
            try { SmartMoneyBridgeHealth7422.rejected() } catch (_: Throwable) { 0L }
        ).append(" unexplained=").append(
            try { SmartMoneyBridgeHealth7422.unexplained() } catch (_: Throwable) { 0L }
        ).append("\n")
        sb.append("  Expert wallets (§7962): ").append(
            try { ExpertWallets7962.statusLine7962() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Helius cadence (§8361): ").append(   // V5.0.8361 — sweep hourly, alpha 25 daily, whales big moves only
            try { HeliusCadence8361.statusLine8361() + " " + HeliusCadence8361.creditsLine8361() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Chain launches (§8179): ").append(
            try { com.lifecyclebot.network.ChainLaunchFeed8179.statusLine8179() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Own free feed (§9723): ").append(
            try { com.lifecyclebot.network.OwnFeed9723.statusLine() + " " + com.lifecyclebot.network.Graduation9887.line9887() + "\n    " + com.lifecyclebot.network.FreeTape9725.statusLine() + "\n    " + com.lifecyclebot.network.HeldTape9726.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Memory guard (§7977): ").append(
            try { MemoryGuard7977.statusLine7977() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        // V5.0.8433 — the report names its own defects: exceptions by in-app frame, failure-shaped counters, then the
        // keyless council's advisory reading of that table (never on this thread, never a decision input).
        sb.append("  ").append(DefectSweep8433.SECTION_8433).append(": ").append(
            try { DefectSweep8433.section8433() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        // V5.0.8169 — compute load: lane evaluations per candidate cycle, gate skips by reason, Helius calls by caller.
        sb.append("  Compute load (§8169): ").append(
            try { LoadTelemetry8169.statusLine8169() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Specialists (§7972): ").append(
            try { com.lifecyclebot.engine.truth.SpecialistMiner7972.statusLine7972() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Meme meta (§7973): ").append(
            try { com.lifecyclebot.engine.market.MemeMeta7973.statusLine7973() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Pump callouts (§7968): ").append(
            try { PumpCallouts7968.statusLine7968() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Hive brain (§8000): ").append(
            try { com.lifecyclebot.engine.truth.HiveEdge8000.statusLine8000() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Progressive grading (§7997): ").append(
            try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.progressiveLine7997() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Cortex re-grading (§8006): ").append(
            try { com.lifecyclebot.engine.cortex.Cortex7885.progressiveLine8006() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Awake (§8010): ").append(
            try { Awake8010.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Execution (§8009): fee ").append(
            try { com.lifecyclebot.network.PriorityFee8009.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append(" | warm ").append(
            try { com.lifecyclebot.network.ExecWarm8009.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        // V5.0.8399 — the live wallet's token-read health (WALLET_BLIND_8074 refused 213 live buys with a known SOL balance and no reason on the page).
        sb.append("  Wallet read (§8074): ").append(
            try { com.lifecyclebot.engine.truth.LiveBootRecovery8074.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Runner capture (§8017): ").append(
            try { com.lifecyclebot.engine.truth.RunnerCapture8017.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        // V5.0.8343 — the grab lane (a forming runner admitted on its own evidence) and the hydration re-evaluation.
        sb.append("  Runner grab lane (§8343): ").append(
            try { com.lifecyclebot.engine.RunnerGrabLane8343.statusLine8343() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Runner play (§8018): ").append(
            try { com.lifecyclebot.engine.RunnerPlay8018.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append(" | pumpswap ticks ").append(
            try { com.lifecyclebot.network.GradTicks8018.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Truth guards (§8019): cap ").append(
            try { com.lifecyclebot.engine.truth.TrustedMcap8019.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append(" | basis ").append(
            try { BasisBreak8019.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append(" | rebuy ").append(
            try { RebuyLockout8019.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Moonbag tails (§8034): ").append(
            try { TailBag8034.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Decision reasons (§8031): ").append(
            try { DecisionReasons8031.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Net edge (§8030): ").append(
            try { com.lifecyclebot.engine.truth.NetEdge8030.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Gap cost (§8823): ").append(
            try { com.lifecyclebot.engine.truth.NetEdge8030.gapLine8823() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Signal truth (§8825): ").append(
            try { com.lifecyclebot.engine.truth.SignalTruth8825.statusLine8825() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Admission vs outcome (§8827): ").append(
            try { com.lifecyclebot.engine.truth.SignalTruth8825.choiceLine8827() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Edge refusal (§8827): ").append(
            try { com.lifecyclebot.engine.truth.CandidateAdmission8136.edgeLetThrough8827() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Handwritten signal research (§8826): ").append(
            try { com.lifecyclebot.engine.truth.SignalBible300.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Falling hour (§8418): ").append(
            try { com.lifecyclebot.engine.truth.FallingHourCohort8418.statusLine8418() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Unclassified refusals (§8051): ").append(
            try { RejectTaxonomyLedger.unknownTop8051() } catch (_: Throwable) { "-" }).append("\n")
        sb.append("  Finality store (§8047): ").append(
            try { com.lifecyclebot.engine.truth.CanonicalFinalityPersistence6486.statusLine8047() } catch (_: Throwable) { "-" }).append("\n")
        sb.append("  Liquidity truth (§8037): ").append(
            try { com.lifecyclebot.engine.truth.LiquidityTruth8037.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        // V5.0.8405 — the discovery-time capture is reported here (its counters sat below the top-400 cut in 5.0.8404).
        sb.append("  Discovery capture (§8400): ").append(
            try { com.lifecyclebot.engine.truth.DiscoveryCapture8400.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Grade horizon (§8406/8408): ").append(
            try { com.lifecyclebot.engine.cortex.LaneGradeHorizon8406.hourBookLine8408() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  On-chain pools (§8038): ").append(
            try { com.lifecyclebot.engine.truth.OnChainDepth8038.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Market RPC outcomes (§8418): ").append(com.lifecyclebot.network.RpcOutcome8418.reportLine8418()).append("\n")  // V5.0.8418
        sb.append("  Leaderboard routes (§8418): ").append(try { LeaderboardRoutes8418.statusLine8418() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Floors (§8719): ").append(try { com.lifecyclebot.engine.truth.ManagedBands8719.statusLine8719() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Paying cells (§8723): ").append(try { com.lifecyclebot.engine.truth.PayingCell8723.statusLine8723() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  LP state of paying-cell coins (§8725): ").append(try { com.lifecyclebot.engine.truth.LpStateRecord8725.statusLine8725() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Refused coin paths (§9512): ").append(try { com.lifecyclebot.engine.truth.RefusedPath9512.report9512() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Door growth (§9512): ").append(try { com.lifecyclebot.engine.truth.GrowthObjective9512.doorLine9512(
            com.lifecyclebot.engine.truth.GateOutcome8418.ledger8438(), com.lifecyclebot.engine.truth.EconomicScorecard9037.fractionAt25_9512()) } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  ").append(try { com.lifecyclebot.engine.truth.BlueChipRealizedCashA17.report() }
            catch (_: Throwable) { "BLUECHIP exact whole-lot cash UNAVAILABLE" }).append("\n")
        sb.append("  Exit census (§8747): ").append(try { com.lifecyclebot.engine.truth.ExitCensus8747.statusLine8747() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Mind (§8746): ").append(try { com.lifecyclebot.engine.truth.Mind8746.statusLine8746() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  LLM analyst (§8746): ").append(try { com.lifecyclebot.engine.truth.LlmAnalyst8746.statusLine8746() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Outcome lessons (§8745): ").append(try { com.lifecyclebot.engine.truth.OutcomeLesson8745.statusLine8745() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Launch replay (§8744): ").append(try { com.lifecyclebot.engine.truth.LaunchReplay8744.statusLine8744() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Signal replay (§8828): ").append(try { com.lifecyclebot.engine.truth.SignalReplay8828.statusLine8828() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Launch facts (§8840): ").append(try { com.lifecyclebot.engine.truth.LaunchFacts8840.statusLine8840() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Crypto signal engine (§8857): ").append(try { com.lifecyclebot.engine.truth.CryptoSignalEngine8857.statusLine8857() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Floor watch (§8856): ").append(try { com.lifecyclebot.engine.truth.FloorWatch8856.statusLine8856() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Trajectory verdict (§8855): ").append(try { com.lifecyclebot.engine.truth.TrajectoryVerdict8855.statusLine8855() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Curve continuity (§8859): ").append(try { com.lifecyclebot.engine.truth.CurveContinuity8859.statusLine8859() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Runner model (§8861): ").append(try { com.lifecyclebot.engine.truth.RunnerModel8861.statusLine8861() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Launch age (§9073): ").append(try { com.lifecyclebot.engine.truth.LaunchAge9073.statusLine9073() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Runner hunter (§9230): ").append(try { com.lifecyclebot.engine.truth.RunnerHunter9230.statusLine9230() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Hunter learning (§9499): ").append(try { com.lifecyclebot.engine.truth.RunnerHunter9230.targetLine9461() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append(AICrossTalk.creditReport()).append("\n")
        sb.append(CyclicGateEvidence.recent.report(BotRuntimeController.currentGeneration())).append("\n")
        sb.append(com.lifecyclebot.engine.truth.RunnerReview9499.live.report()).append("\n")
        sb.append(try { DecisionEpisode8535.runnerReview9499() } catch (_: Throwable) { "runnerReview9499 unavailable" }).append("\n")
        sb.append("  Strong coins' trail (§9231): ").append(try { com.lifecyclebot.engine.truth.StrongTrail9231.statusLine9231() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Jito tip (§9231): ").append(try { com.lifecyclebot.network.JitoTipFetcher.statusLine9231() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Buy simulation (§9235): ").append(try { BuySim9235.statusLine9235() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Pipeline pass stages (§9238): ").append(try { CycleClock9238.statusLine9238() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  One answer per decision (§9727): ").append(try { DecisionAnswers9727.statusLine() + " " + com.lifecyclebot.engine.truth.HedgedAsk9729.line() } catch (_: Throwable) { "unavailable" })
            .append(" ").append(try { BundleDetector.getCacheStats() } catch (_: Throwable) { "-" }).append("\n")
        sb.append("  Decision work queue (§9302): ").append(try { DecisionCycleQueue9302.runtime.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append(DecisionWait9478.lines()).append("\n")
        sb.append("  Jupiter one-call build (§9239): ").append(try { com.lifecyclebot.network.JupiterApi.statusLine9239() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Hive runner rows (§8862): ").append(try { com.lifecyclebot.engine.truth.HiveRunnerRows8862.statusLine8862() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Paper book repair (§8855): ").append(try { com.lifecyclebot.engine.truth.MemePaperTrader8544.repairLine8855() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Strategy lab (§8755): ").append(try { com.lifecyclebot.engine.lab.StrategyLab8755.statusLine8755() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Base replay (§8754): ").append(try { com.lifecyclebot.engine.truth.BaseFamily8754.statusLine8754() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Smart money (§8756): ").append(try { com.lifecyclebot.engine.truth.SmartMoney8756.statusLine8756() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Stop slip (§8756): ").append(try { com.lifecyclebot.engine.truth.StopSlip8756.statusLine8756() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Hyperliquid (§8795): ").append(try { com.lifecyclebot.hyperliquid.HlDesk.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Manual read (§8806): ").append(try { com.lifecyclebot.engine.truth.ManualRead8806.statusLine8806() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Job cost (§8813): ").append(try { JobCost8813.statusLine8813() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Engine budget (§9133): ").append(try { EngineBudget9133.statusLine9133() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  CPU sample (§8815): ").append(try { CpuSample8815.statusLine8815() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Error log writes (§8818): ").append(try { ErrorLogger.statusLine8818() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Forensic log (§8863): ").append(try { ForensicLogger.statusLine8863() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Config store (§8864): ").append(try { com.lifecyclebot.data.ConfigStore.statusLine8864() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Dataset seed (§8863): ").append(try { com.lifecyclebot.engine.truth.DatasetReplay8863.statusLine8863() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Header context (§8809): ").append(try { com.lifecyclebot.network.DexScreenerSocialSource.statusLine8809() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  DexScreener extras (§9016): ").append(try { com.lifecyclebot.network.DexExtras9016.statusLine9016() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Colour and shape (§8807): ").append(try { com.lifecyclebot.engine.chart.ColourShape8807.statusLine8807() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  xStocks spot (§8802): ").append(try { com.lifecyclebot.xstocks.XsDesk.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Desk trade book (§8802): ").append(try { com.lifecyclebot.desks.DeskJournal8802.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Pyth (§8802): ").append(try { com.lifecyclebot.network.PythAuth8802.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Retired markets (§8797): ").append(try { com.lifecyclebot.perps.RetiredMarkets8797.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Print witness (§8750): ").append(try { com.lifecyclebot.engine.truth.PrintWitness8750.statusLine8750() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Filter ledger (§9078): ").append(try { com.lifecyclebot.engine.truth.FilterLedger9078.statusLine9078() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Lane grade (§9077): ").append(try { com.lifecyclebot.engine.truth.LaneGrade9077.statusLine9077() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Vault follow (§9076): ").append(try { com.lifecyclebot.engine.truth.VaultFollow9076.statusLine9076() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Pump.fun coins by program (§9105): ").append(try { com.lifecyclebot.network.PumpMints9105.statusLine9105() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Paired quote assets (§9105): ").append(try { com.lifecyclebot.network.QuoteTruth8952.pairedLine9105() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Curve progress, token side (§9108): ").append(try { com.lifecyclebot.engine.truth.CurveProgress9108.statusLine9108() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Safety without RugCheck (§9112): ").append(try { SafetyOpinion9112.statusLine9112() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Market of every record (§9107): ").append(try { com.lifecyclebot.network.MarketKey9107.statusLine9107() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Curve fees as stated (§9106): ").append(try { com.lifecyclebot.network.CurveFees9106.statusLine9106() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Paired pool depth (§9105): ").append(try { com.lifecyclebot.engine.truth.OnChainDepth8038.line9105() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Quiet curve marks (§8750): ").append(try { com.lifecyclebot.engine.truth.QuietCurve8750.statusLine8750() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Launch sniper (§8748): ").append(try { com.lifecyclebot.engine.truth.LaunchSniper8748.statusLine8748() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Tree ranker (§8737): ").append(try { com.lifecyclebot.engine.truth.TreeRanker8737.statusLine8737() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Catch head (§9069): ").append(try { com.lifecyclebot.engine.truth.CatchHead9069.statusLine9069() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Learner columns (§8798): ").append(try { com.lifecyclebot.engine.truth.LearnerColumns8798.statusLine8798() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Explore live buys (§8733): ").append(try { com.lifecyclebot.engine.truth.ExploreLive8733.statusLine8733() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Paying-cell waits (§8732): ").append(try { com.lifecyclebot.engine.truth.LpStateRecord8725.waitLine8732() } catch (_: Throwable) { "unavailable" }).append("\n")
        sb.append("  Smart-money miner (§7277): ").append(try { SmartMoneyDiscovery7277.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")   // V5.0.8713
        // V5.0.9573 — the miner's book, coin by coin: runners with their early buyers, flagged coins with what followed, wallets
        sb.append("  Early buyers (§9573): ").append(try { com.lifecyclebot.engine.truth.EarlyBuyers9573.statusLine9573() } catch (_: Throwable) { "unavailable" }).append("\n")
        try { for (row in com.lifecyclebot.engine.truth.EarlyBuyers9573.rows9573()) sb.append("    ").append(row).append("\n") } catch (_: Throwable) {}
        sb.append("  Lane participation (§8029): ").append(
            try { LaneParticipation8029.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Stop learner (§8040): ").append(
            try { com.lifecyclebot.engine.cortex.StopLearner8040.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        // V5.0.8169 — stop distance vs measured noise per lane, label stops before / after the peak per lane, rapid
        // backstops, runner lock states and stale loss refusals that decayed on the grading epoch.
        sb.append("  Exit doctrine (§8169): ").append(
            try { ExitDoctrine8169.statusLine8169() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Exit thresholds (§8418): ").append(
            try { ExitThresholds8418.statusLine8418() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Learner attribution (§8418): ").append(
            try { com.lifecyclebot.engine.truth.LearnerAttribution8418.statusLine8418() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Dead charts (§8027): ").append(
            try { FlatChart8027.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  First sight (§8026): ").append(
            try { com.lifecyclebot.engine.cortex.FirstSight8026.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Wallet truth (§8024): chainCost ").append(
            try { com.lifecyclebot.engine.truth.OnChainCost8024.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append(" | journal ").append(
            try { BotJournalMints8024.statusLine() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Tail hunter (§7996): ").append(
            try { com.lifecyclebot.engine.truth.TailHunter7996.statusLine7996() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Watch first (§7994): ").append(
            try { com.lifecyclebot.engine.truth.LiveEdgeGate7877.watchLine7994() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Discovery (§7984): ").append(
            try { com.lifecyclebot.engine.truth.DiscoveryRate7984.line7984() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        sb.append("  Feed back-off (§7981): ").append(
            try { FeedBackoff7981.line7981() } catch (_: Throwable) { "unavailable" }
        ).append("\n")
        return sb.toString()
    }

    /** Keep the massive dumpText method below the ART verifier budget. */
    private fun appendBasisDivergence8174(sb: StringBuilder, rows: List<ExecRecord>) {
            // Same-position entry prices must not drift silently across the BUY/SELL report rows.
            // This is diagnostic (a backfill can legitimately improve the entry witness), not an economic rewrite.
            val divergentBasis8174 = rows.asSequence().filter { it.positionId.isNotBlank() && it.entryPriceSnapshot > 0.0 }
                .groupBy { it.positionId }.filter { (_, rows) ->
                    val lo = rows.minOf { it.entryPriceSnapshot }; val hi = rows.maxOf { it.entryPriceSnapshot }
                    lo > 0.0 && hi / lo > 1.03
                }
            if (divergentBasis8174.isNotEmpty()) {
                sb.append("  ENTRY_ROW_BASIS_DIVERGENCE_8174: ")
                divergentBasis8174.entries.take(5).forEach { (pid, rows) ->
                    sb.append(pid.takeLast(12)).append("(").append(rows.minOf { it.entryPriceSnapshot })
                        .append("..").append(rows.maxOf { it.entryPriceSnapshot }).append(") ")
                }
                sb.append("\n")
            }
    }

    /**
     * V5.0.8280 §LANE_SCORECARD — per ENTRY lane live WR / PF / expectancy at the top of the report, session then
     * lifetime, same canonical cohort as CANONICAL LIVE PERFORMANCE (finalised / reconciled sells, no recovery
     * write-offs). A lane that stops paying is visible within one session: a session lane with n >= 3 whose
     * expectancy is negative is flagged BLEEDING; a lane with no live closes prints no row.
     */
    /**
     * V5.0.8438 — the head of the report: the diagnosis brief (DiagnosisBrief8438: verdicts on money, edge, doors, exits,
     * learning, inputs, code faults and a ranked fix queue), then the 8280 lane scorecard. One call replaces the scorecard
     * call in the ART-pinned dumpText so that method does not grow.
     */
    private fun appendTop8438(sb: StringBuilder) {
        sb.append("  ").append(ReportBuild9979.line()).append(' ').append(ReportCopy9988.lastLine9988).append('\n')   // V5.0.9979 (R629): the previous build's sections by time; V5.0.9988 (R632): who made the last Copy
        try { sb.append('\n').append(DiagnosisBrief8438.render8438()) } catch (t: Throwable) {
            sb.append("  DIAGNOSIS BRIEF (§8438) FAILED ").append(t.javaClass.simpleName).append('\n')
        }
        appendLaneScorecard8280(sb)
        appendTuning8618(sb)
    }

    /**
     * V5.0.8618 — owner: "add a heap log to the report ... and any additional data and detail that will help us better tune the
     * bot towards its intended design". The heap log (HeapLog8618) and the tuning cuts (TuningReport8618: paper result by live
     * verdict on the same coin, paper exits, paper entry state; PocketLedger8610's strongest paying / losing pockets).
     */
    private fun appendTuning8618(sb: StringBuilder) {
        sb.append("\n===== TUNING (§8618) — paper vs live on the same coins, exits, entry states, learned pockets =====\n")
        try { sb.append(com.lifecyclebot.engine.truth.TuningReport8618.section8618()) } catch (t: Throwable) { sb.append("  TUNING FAILED ").append(t.javaClass.simpleName).append('\n') }
        try { sb.append(com.lifecyclebot.engine.truth.PocketLedger8610.topPockets8618()) } catch (t: Throwable) { sb.append("  POCKETS FAILED ").append(t.javaClass.simpleName).append('\n') }
        // V5.0.9575 — the chart library's read of each new coin from its first seconds, against named coins (ChartReader7950.pathSection9575)
        sb.append("\n===== CHART LIBRARY, COIN BY COIN (§9575) — each new coin's path so far against named coins at the same second of their lives, and what each then did; shadow =====\n")
        try { sb.append(com.lifecyclebot.engine.chart.ChartReader7950.pathSection9575()) } catch (t: Throwable) { sb.append("  CHART PATHS FAILED ").append(t.javaClass.simpleName).append('\n') }
        // V5.0.9395 — every runner of the day on its own line (RunnerCapture8017.coinSection9395)
        sb.append("\n===== RUNNERS, COIN BY COIN (§9395) — every 4x+ runner of the last 24 h: what each lane said, what stopped it, what was banked =====\n")
        try { sb.append(com.lifecyclebot.engine.truth.RunnerCapture8017.coinSection9395()) } catch (t: Throwable) { sb.append("  RUNNERS FAILED ").append(t.javaClass.simpleName).append('\n') }
        // V5.0.9521 (R146) — each of those coins' own chart: price, volume and buys / sells from its first print (RunnerChartStore9521)
        sb.append("\n===== RUNNER CHARTS, COIN BY COIN (§9521) — each runner's own price, volume and buy / sell path from its first print on this phone's tape =====\n")
        try { sb.append(com.lifecyclebot.engine.truth.RunnerChartStore9521.section9521()) } catch (t: Throwable) { sb.append("  RUNNER CHARTS FAILED ").append(t.javaClass.simpleName).append('\n') }
        sb.append("\n===== PRE-READY RUNNER WATCH — independent marks only; not orders, fills or returns =====\n")
        try { sb.append(com.lifecyclebot.engine.truth.RunnerPreReady9555.section()) }
        catch (t: Throwable) { sb.append("  PRE-READY WATCH FAILED ").append(t.javaClass.simpleName).append('\n') }
        sb.append("\n===== SURVIVOR FOLLOW (§9582) — qualified coins followed; re-looks are ordinary lane passes; shadow buys are records, not orders =====\n")
        try { sb.append(com.lifecyclebot.engine.truth.SurvivorFollow9582.section()) }
        catch (t: Throwable) { sb.append("  SURVIVOR FOLLOW FAILED ").append(t.javaClass.simpleName).append('\n') }
        sb.append("\n===== COIN LIFE (§9603) — a live buy is refused when the coin is well under its own older peak; each refused coin is graded by what it did next =====\n")
        try { sb.append(com.lifecyclebot.engine.truth.CoinLife9603.section()) }
        catch (t: Throwable) { sb.append("  COIN LIFE FAILED ").append(t.javaClass.simpleName).append('\n') }
        sb.append("\n===== CHART DIRECTION (§9607) — read from the coin's own trade history; RED waits for buyer-led recovery (9879); each coin that read weak is graded by its price since =====\n")
        try { sb.append(com.lifecyclebot.engine.truth.ChartDirection9607.section()) }
        catch (t: Throwable) { sb.append("  CHART DIRECTION FAILED ").append(t.javaClass.simpleName).append('\n') }
        sb.append("\n===== EARLY DESK (§9600) — each engine's signal per coin; coins counted by target reached before a 15% stop; print prices, not fills =====\n")
        try { sb.append(com.lifecyclebot.engine.truth.EarlyDesk9600.section()) }
        catch (t: Throwable) { sb.append("  EARLY DESK FAILED ").append(t.javaClass.simpleName).append('\n') }
        sb.append("\n===== HEAP LOG (§8618) =====\n")
        try { sb.append(HeapLog8618.section8618()) } catch (t: Throwable) { sb.append("  HEAP LOG FAILED ").append(t.javaClass.simpleName).append('\n') }
        // V5.0.8866 — what holds the heap, from the last memory map the owner took (HeapMap8866)
        sb.append("\n===== HEAP MAP (§8866) — what holds the heap: classes by bytes, and the static field each sampled object hangs from =====\n")
        try { sb.append(HeapMap8866.section8866()) } catch (t: Throwable) { sb.append("  HEAP MAP FAILED ").append(t.javaClass.simpleName).append('\n') }
    }

    private fun appendLaneScorecard8280(sb: StringBuilder) {
        try {
            val session = LiveEntrySafetyHold.LiveConfidenceStats.byLane8280(LiveEntrySafetyHold.governorWindowStart())
            val lifetime = LiveEntrySafetyHold.LiveConfidenceStats.byLane8280(0L)
            sb.append("  LANE SCORECARD (§8280, canonical live closes; S=session L=lifetime): ")
            if (session.isEmpty() && lifetime.isEmpty()) { sb.append("no live closes yet\n"); return }
            val lanes = (session.keys + lifetime.keys).sortedWith(
                compareBy<String> { session[it]?.expectancySol ?: 0.0 }.thenBy { it })
            sb.append('\n')
            for (lane in lanes) {
                val s = session[lane]
                sb.append("    ").append(lane.padEnd(15))
                    .append(" S:").append(laneCell8280(s))
                    .append("  L:").append(laneCell8280(lifetime[lane]))
                if (laneBleeding8280(s)) sb.append("  ⚠ BLEEDING")
                sb.append('\n')
            }
        } catch (_: Throwable) {}
    }

    /** Pure: a lane is bleeding this session on 3+ canonical closes with negative expectancy. */
    fun laneBleeding8280(s: LiveEntrySafetyHold.LiveConfidenceStats?): Boolean =
        s != null && s.canonicalN >= 3 && s.expectancySol < 0.0

    /** Pure: one scorecard cell — "n=3 wr=0% pf=0.00 exp=-0.0030" or "-" with no closes. */
    fun laneCell8280(s: LiveEntrySafetyHold.LiveConfidenceStats?): String =
        if (s == null || s.canonicalN == 0) "-".padEnd(32)
        else "n=${s.canonicalN} wr=${"%.0f".format(s.winRatePct)}% pf=${com.lifecyclebot.engine.truth.ReturnMagnitude8419.pfText8419(s.profitFactor)} exp=${"%+.4f".format(s.expectancySol)}".padEnd(32)   // V5.0.8419 — "inf", never 999

    private fun appendExecList8174(sb: StringBuilder, df: java.text.DateFormat, title: String, rows: List<ExecRecord>) {
                sb.append("===== ").append(title).append(" (last ").append(rows.size).append(") =====\n")
                if (rows.isEmpty()) {
                    sb.append("  (none)\n\n")
                    return
                }
                for (ex in rows.asReversed()) {
                    sb.append("  ").append(df.format(Date(ex.tsMs))).append(' ')
                        .append(ex.side.padEnd(4)).append(' ')
                        .append(ex.mode.padEnd(5)).append(' ')
                        .append(ex.symbol.padEnd(10)).append(' ')
                        .append("sol=").append(if (ex.side.equals("PARTIAL_SELL", true)) String.format("%.6f", ex.sizeSol) else String.format("%.3f", ex.sizeSol)).append(' ')
                        .append("pnl=").append(if (ex.side.equals("PARTIAL_SELL", true)) String.format("%+.6f", ex.pnlSol) else String.format("%+.3f", ex.pnlSol))
                    if (ex.proofState.isNotBlank()) sb.append(" proof=").append(ex.proofState)
                    if (ex.positionId.isNotBlank()) sb.append(" pid=").append(ex.positionId.takeLast(12))
                    if (ex.lane.isNotBlank()) sb.append(" lane=").append(ex.lane.take(16))
                    if (ex.entryPriceSnapshot > 0.0) sb.append(" entry=").append(String.format("%.8g", ex.entryPriceSnapshot))
                    if (ex.entryCostSol > 0.0) sb.append(" cost=").append(String.format("%.4f", ex.entryCostSol))
                    if (ex.entryQtyToken > 0.0) sb.append(" qty=").append(String.format("%.4g", ex.entryQtyToken))
                    if (ex.entryMcapUsd > 0.0) sb.append(" mcap=$").append(String.format("%.0f", ex.entryMcapUsd))
                    if (ex.entryPriceSource.isNotBlank()) sb.append(" src=").append(ex.entryPriceSource.take(18))
                    if (ex.side.contains("SELL", true)) {
                        if (ex.soldQtyToken > 0.0) sb.append(" soldQty=").append(String.format("%.6g", ex.soldQtyToken))
                        if (ex.soldCostBasisSol > 0.0) sb.append(" soldBasis=").append(String.format("%.6f", ex.soldCostBasisSol))
                        if (ex.grossProceedsSol > 0.0) sb.append(" grossOut=").append(String.format("%.6f", ex.grossProceedsSol))
                        if (ex.feeSol > 0.0) sb.append(" fee=").append(String.format("%.7f", ex.feeSol))
                        if (ex.canonicalConsumedRaw.isNotBlank() && ex.canonicalConsumedRaw != "0") sb.append(" consumedRaw=").append(ex.canonicalConsumedRaw.take(42))
                    }
                    if (ex.economicEventId.isNotBlank()) sb.append(" event=").append(ex.economicEventId.take(18))
                    if (ex.reason.isNotBlank()) sb.append(" reason=").append(ex.reason.take(60))
                    if (ex.originalExitReason.isNotBlank()) sb.append(" trigger=").append(ex.originalExitReason)
                    if (ex.originatingLane.isNotBlank()) sb.append(" entryLane=").append(ex.originatingLane)
                    if (ex.signature.isNotBlank()) sb.append(" sig=").append(ex.signature)
                    sb.append('\n')
                }
                sb.append('\n')
            }

    private fun appendInterpretationHeader9320(
        sb: StringBuilder,
        snapshot: Snapshot,
        hasFinalFdg: Boolean,
        observedPaperJournalRows: Long?,
    ) {
        sb.append("===== Interpretation cheat-sheet =====\n")
        sb.append(MetricTag8535.pipelineScopes9320(snapshot.startedAtMs, fdgCounterStart9320, executionCounterStart7863,
            hasFinalFdg, observedPaperJournalRows != null))
    }

    fun dumpText(): String {
        inFlightDumpEnteredMs8398 = System.currentTimeMillis()   // V5.0.8398b — before snapshot(), so a slow snapshot is visible
        val s = snapshot()
        // V5.0.6368 — Locale.ROOT for date formatting so we never touch the
        // default-locale clone lock during dump (source-of-creation ANR cure
        // for the full builder timeout observed in the operator's fresh
        // emergency report). HH:mm:ss.SSS output is identical between US
        // and ROOT.
        val df = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)
        val uptimeSec = if (s.startedAtMs > 0) ((s.nowMs - s.startedAtMs) / 1000L) else 0L

        fun line(label: String, value: Any?, hint: String = ""): String {
            val v = value?.toString() ?: "0"
            val h = if (hint.isNotEmpty()) "  ($hint)" else ""
            return "  ${label.padEnd(28)}$v$h"
        }

        val sb = StringBuilder(ReportBuild9979.capacity())   // V5.0.9979 (R629): sized once, built at background priority
        ReportBuild9979.begin(sb)
        // V5.0.8398 — the builder registers its buffer so the 20 s watchdog fallback can ship whatever was already
        // built (runtime 5.0.8397/8398: two consecutive dumps were emergency fallbacks only, with no line naming the
        // section that stalled). The last line of the partial text is the section that did not return.
        inFlightDump8398 = sb
        inFlightDumpStartedMs8398 = System.currentTimeMillis()
        sb.append("===== AATE Pipeline Health Snapshot =====\n")
        sb.append("  Report revision: ${s.reportRevision}\n")
        // V5.0.7717 — the last process crash, at the top, so the next pasted
        // snapshot carries the trace without adb.
        try {
            sb.append("  Last crash (§7717):    ").append(
                com.lifecyclebot.engine.truth.StartupCrashGuard7717.lastCrashSummary()
            ).append("\n")
        } catch (_: Throwable) {}
        // V5.0.9030 — why the process last died, whatever the build: the recorded Java crash, and Android's own exit history
        // (low-memory kill, ANR, native crash). A dead process is the wallet and every feed dropping at once.
        try {
            sb.append("  Last crash, any build (§9030): ").append(com.lifecyclebot.engine.truth.StartupCrashGuard7717.priorCrashLine9030()).append("\n")
            sb.append("  Process exits recorded by Android (§9030), newest first:\n")
                .append(com.lifecyclebot.engine.truth.ProcessExits9030.block9030(com.lifecyclebot.AATEApp.appContextOrNull())).append("\n")
            sb.append(FgsGuard9990.block9990())   // V5.0.9990 (R633): what held (or dropped) the foreground service, earlier processes included
            sb.append("  ").append(com.lifecyclebot.data.ConfigStore.credentialLine9030()).append("\n")
        } catch (_: Throwable) {}
        sb.append("  Session completed trades: ${s.canonicalTradeCounts.sessionCompletedTrades}\n")
        sb.append("  Retained canonical completed trades: ${s.canonicalTradeCounts.retainedCanonicalCompletedTrades}\n")
        sb.append("  Open positions: ${s.canonicalTradeCounts.openTrades}\n")
        sb.append("  Canonical buys/partials: ${s.canonicalTradeCounts.buys} / ${s.canonicalTradeCounts.partialExits}\n")
        // V5.9.915 — version stamp at top so we never debate which build
        // is on the device. Tag is a hardcoded const bumped per release;
        // appVer comes from BuildConfig.VERSION_NAME (set by gradle to
        // "5.0.<ciBuildNumber>"). When the operator pastes a dump we can
        // immediately confirm the fixes in this dump actually exist.
        val _appVer = try {
            com.lifecyclebot.BuildConfig.VERSION_NAME
        } catch (_: Throwable) { "unknown" }
        sb.append("  Build:                 ${_appVer}  |  Tag: ${getBuildTag()}\n")
        sb.append("  Captured at:           ${df.format(Date(s.nowMs))}\n")
        sb.append("  Uptime since start:    ${uptimeSec}s\n")
        appendTop8438(sb)
        sb.append("  Forensic logging:      ${if (ForensicLogger.enabled) "ON" else "OFF"}\n")
        // V5.9.1082 — operator-spec'd EXECUTION_STATE field. Sources its
        // value from the most recent EXECUTION_STATE_BLOCKED event tracked
        // in onLifecycle(). The operator must SEE that the bot has stopped
        // buying for a specific reason, not silently watch the loop tick
        // while no trades happen.
        try {
            // V5.0.3789 — single canonical runtime authority. The Execution state
            // line MUST be derived from BotRuntimeController (the same source the
            // forensic summary reads), never an independent "ACTIVE" guess. A report
            // header could previously print ACTIVE while the runtime was STOPPED,
            // making "no buys" look like an active trading failure. Now: if the
            // runtime authority is not RUNNING, the header reflects that and the
            // report is stamped POST_STOP_SNAPSHOT so a stopped bot is not
            // diagnosed as a live execution fault.
            val rt = try { com.lifecyclebot.engine.BotRuntimeController.snapshot() } catch (_: Throwable) { null }
            val runState = rt?.state
            val blockedMs = lastExecutionStateBlockedMs
            val ageSec = if (blockedMs > 0) ((System.currentTimeMillis() - blockedMs) / 1000L) else -1L
            val state = when {
                runState == com.lifecyclebot.engine.BotRuntimeController.RuntimeState.STOPPED ->
                    "STOPPED (runtime authority) — POST_STOP_SNAPSHOT"
                runState == com.lifecyclebot.engine.BotRuntimeController.RuntimeState.STOPPING ->
                    "STOPPING (runtime authority)"
                runState == com.lifecyclebot.engine.BotRuntimeController.RuntimeState.STARTING ->
                    "STARTING (runtime authority)"
                blockedMs > 0 && ageSec in 0..120 ->
                    "CIRCUIT_BREAKER (last block ${ageSec}s ago)"
                else -> "ACTIVE"
            }
            sb.append("  Execution state:       $state\n")
            if (runState != null && runState != com.lifecyclebot.engine.BotRuntimeController.RuntimeState.RUNNING) {
                sb.append("  Runtime authority:     state=$runState active=${rt.runtimeActive} botLoop=${rt.botLoopJobActive} scanner=${rt.scannerActive}\n")
                sb.append("  POST_STOP_SNAPSHOT: bot is not RUNNING — 'no buys / no exec' below is expected, NOT a live execution fault.\n")
            }
            if (blockedMs > 0 && ageSec in 0..120) {
                sb.append("  Execution block reason: ${lastExecutionStateBlockedFields.take(160)}\n")
            }
            // V5.0.7557 — durable start/stop-button bootstrap timeline, immune
            // to the "Recent events" ring buffer evicting phase markers before
            // a snapshot can be captured. See CanonicalBootstrapTimeline7557.
            try {
                sb.append("  Canonical bootstrap timeline (§7557): ${com.lifecyclebot.engine.CanonicalBootstrapTimeline7557.statusLine()}\n")
            } catch (_: Throwable) {}
        } catch (_: Throwable) {
            sb.append("  Execution state:       UNKNOWN (snapshot read error)\n")
        }
        // V5.0.6348 — FIRST-TRADE READINESS pillar surface. Operator can
        // now see ready=Y/N + which pillar is missing without reading src.
        try {
            sb.append("  ${com.lifecyclebot.engine.FirstTradeReadiness6348.snapshotLine()}\n")
        } catch (_: Throwable) {}
        // V5.9.997 — surface LiveLayerGateRelaxer (z38) state to operator.
        try {
            sb.append("  ${com.lifecyclebot.engine.LiveLayerGateRelaxer.summaryLine()}\n")
        } catch (_: Throwable) {}

        // V5.0.6312 — LIVE ENTRY AUTHORITY. Central hotfix summary line so
        // the operator sees whether new live buys are being gated by the
        // safety hold / confidence governor at a glance (top of the report).
        try {
            val armed = com.lifecyclebot.engine.LiveEntrySafetyHold.isArmed()
            val reasons = com.lifecyclebot.engine.LiveEntrySafetyHold.armedReasonsSnapshot()
            val (hcMs, hcReasons) = com.lifecyclebot.engine.LiveEntrySafetyHold.lastHealthCheckSnapshot()
            val hcAgeS = if (hcMs > 0L) ((System.currentTimeMillis() - hcMs) / 1000L) else -1L
            val stats = try { com.lifecyclebot.engine.LiveEntrySafetyHold.LiveConfidenceStats.load() } catch (_: Throwable) { null }
            val gov = try { com.lifecyclebot.engine.LiveEntrySafetyHold.evaluateConfidenceGovernor().name } catch (_: Throwable) { "?" }
            val statLine = if (stats != null && stats.canonicalN > 0)
                "canonN=${stats.canonicalN} wr=${"%.1f".format(stats.winRatePct)}% pf=${"%.2f".format(stats.profitFactor)} exp=${"%.4f".format(stats.expectancySol)}SOL"
            else "canonN=0"
            val armedStr = if (armed) "🔒 ARMED (${reasons.keys.take(3).joinToString(",").take(80)})" else "✅ open"
            val preHotfixSkipped6317 = labelCounts["LIVE_CONFIDENCE_GOVERNOR_PRE_HOTFIX_ROWS_EXCLUDED_6317"]?.get() ?: 0L
            sb.append("  LIVE ENTRY AUTHORITY:  hold=$armedStr governor=$gov(pooledWouldBe=${com.lifecyclebot.engine.LiveEntrySafetyHold.wouldState9806.name},R269) minScore=${com.lifecyclebot.engine.LiveEntrySafetyHold.minLiveCandidateScore.toInt()} $statLine hcAge=${hcAgeS}s hcFailed=${hcReasons.joinToString(",").take(60)}\n")
            if (preHotfixSkipped6317 > 0L) {
                sb.append("  ⚠ Pre-hotfix rows excluded from governor: ${preHotfixSkipped6317}× (WADDLE-era corrupted history quarantined by 6317)\n")
            }
        } catch (_: Throwable) {}
        // V5.9.1324 — P2-12 surgical: Root-cause-likely banner at the top.
        // Operator §12: one section says where to look first based on the
        // dominant counter pattern.
        try {
            val anrCount = s.anrHints
            val supTimeout = s.labelCounts["SUPERVISOR_WORKER_TIMEOUT"] ?: 0L
            val supTimeoutRecent2m = recentEventCount("LIFECYCLE/SUPERVISOR_WORKER_TIMEOUT", 120_000L)
            val v3 = com.lifecyclebot.engine.runtime.V3VerdictContract.snapshot()
            val exec = com.lifecyclebot.engine.runtime.ExecutionCounterContract.snapshot()
            val v3Unaccounted = v3.unaccounted
            val rootCauses = mutableListOf<String>()
            if (anrCount > 20) rootCauses.add("UI_MAIN_THREAD (ANR_HINTS=$anrCount)")
            if (supTimeoutRecent2m > 15) rootCauses.add("WORKER_TIMEOUT_RECENT (recent2m=$supTimeoutRecent2m cumulative=$supTimeout)")
            if (v3.entries > 0 && v3Unaccounted > 0) rootCauses.add("V3_ACCOUNTING_GAP (entries=${v3.entries} unaccounted=$v3Unaccounted)")
            val txCount = (exec["paper_sell_success"] ?: 0L) + (exec["live_sell_success"] ?: 0L)
            val journalSell = exec["journal_sell_records"] ?: 0L
            if (txCount > 0 && journalSell > txCount * 2) rootCauses.add("LEARNING_ACCOUNTING_GAP (journal_sell=$journalSell > 2x close_success=$txCount)")

            // V5.9.1378 (P0 #8) — HEALTH-DIAGNOSIS TRUTH. The pipeline can be
            // mechanically "healthy" (no ANR, no accounting gap) while the STRATEGY
            // is bleeding — the snapshot used to print "appears healthy" with a 12% WR
            // and negative P&L, which is a lying diagnosis. Add the real disease as a
            // root cause when the realized performance is sub-floor. Phase-aware: WR
            // floors differ for bootstrap (<5000 lifetime closes) vs mature.
            try {
                val perf = com.lifecyclebot.engine.PerformanceAnalytics.lastSnapshotOrNull()
                if (perf != null && perf.totalTrades >= 20) {
                    // V5.0.3984 — live trading maturity must be based on LIVE terminal
                    // closes, not mixed lifetime/paper progress. >=500 live closes exits
                    // bootstrap-neutral behaviour and becomes LIVE_ADAPTIVE.
                    val liveMaturity = com.lifecyclebot.engine.LiveMaturityAuthority.snapshot()
                    val lifetime = liveMaturity.lifetimeCloses
                    val mature = liveMaturity.mature
                    val wrFloor = liveMaturity.wrFloorPct
                    val phaseTag = liveMaturity.phase
                    // V5.0.7159 — a low win rate with POSITIVE expectancy is not
                    // a fault, and naming it the root cause sends the operator
                    // hunting the wrong thing.
                    //
                    // The floor was set to ensure positive EV back when EV was
                    // not measurable per lane. It is now, and on the operator's
                    // 5.0.7155 book the three lanes carrying the entire P&L —
                    // CYCLIC +0.9348 SOL at 27.3% WR, MOONSHOT +0.1452 at 21.1%,
                    // PROJECT_SNIPER +0.2551 at 9.5% — are all far under it.
                    // Runner capture pays through a fat tail, not frequency.
                    //
                    // So WR below the floor is reported as a root cause only
                    // when expectancy agrees something is wrong. When the book
                    // is below the floor and still making money, that is said
                    // plainly instead, because it means the FLOOR is the thing
                    // out of date — not the bot.
                    if (perf.winRate < wrFloor) {
                        val evPositive7159 = perf.expectancy > 0.0 && perf.profitFactor >= 1.0
                        if (evPositive7159) {
                            rootCauses.add(
                                "WR_BELOW_FLOOR_BUT_EV_POSITIVE_7159 ($phaseTag wr=${"%.1f".format(perf.winRate)}% < floor=${wrFloor.toInt()}% " +
                                    "exp=${"%.4f".format(perf.expectancy)}SOL/trade pf=${"%.2f".format(perf.profitFactor)} " +
                                    "n=${perf.totalTrades} read=fat_tail_book_floor_is_a_proxy_not_a_verdict)",
                            )
                        } else {
                            rootCauses.add("WR_BELOW_FLOOR ($phaseTag wr=${"%.1f".format(perf.winRate)}% < floor=${wrFloor.toInt()}% n=${perf.totalTrades} live=${liveMaturity.liveTerminalCloses} lifetime=$lifetime exp=${"%.4f".format(perf.expectancy)}SOL pf=${"%.2f".format(perf.profitFactor)})")
                        }
                    }
                    // Negative P&L is only a "broken strategy" verdict in the full mature
                    // phase; LIVE_ADAPTIVE should tune aggressively without panic-resetting.
                    if (mature && perf.totalPnlSol < 0.0) {
                        rootCauses.add("NEGATIVE_PNL_MATURE (pnl=${"%.4f".format(perf.totalPnlSol)} SOL pf=${"%.2f".format(perf.profitFactor)})")
                    }
                    // A profit factor < 1 with a meaningful sample means avg_win*WR is
                    // losing to avg_loss*(1-WR) — the bleed-curve the doctrine warns about.
                    if (perf.totalTrades >= 50 && perf.profitFactor in 0.0001..0.99) {
                        rootCauses.add("PROFIT_FACTOR_SUB1 (pf=${"%.2f".format(perf.profitFactor)} — avg_win*WR < avg_loss*(1-WR))")
                    }
                }
            } catch (_: Throwable) {}

            // V5.9.1539 — REGRESSION-GUARD OVERRIDE (operator spec): structural
            // invariant faults (LEDGER_DRIFT / RECONCILER_STALLED / ORPHAN_LIVE /
            // HOST_TRACKER_DESYNC / SELL_RECONCILER_DEAD) MUST surface as the root
            // cause and can never be masked by the NONE fallthrough.
            try {
                // V5.0.8214 — only a fresh report from the same runtime state is a current root cause; older ones are history.
                val loopNow8214 = try { com.lifecyclebot.engine.RuntimeStateSnapshot.current(null).botLoopActive } catch (_: Throwable) { null }
                val rf8214 = com.lifecyclebot.engine.RuntimeDoctor.faultsForReport8214(loopNow8214)
                val diag = rf8214?.diagnosis
                if (rf8214 != null && rf8214.current) {
                    for (f in rf8214.faults) { rootCauses.add(0, ("" + f.code + " (" + f.severity + ") " + f.detail).take(120)) }
                    if (diag != null && diag.faultCode !in setOf("NO_FAULT", "HEALTHY")) {
                        rootCauses.add(0, "${diag.faultCode}/${diag.subsystem}: ${diag.rootCause}".take(160))
                    }
                } else if (rf8214 != null && rf8214.faults.isNotEmpty()) {
                    rootCauses.add(("HISTORICAL_FAULTS_8214 age=${rf8214.ageMs / 1000}s loopThen=${rf8214.loopThen} loopNow=$loopNow8214: " +
                        rf8214.faults.joinToString(",") { it.code.name }).take(160))
                }
            } catch (_: Throwable) {}
            // V5.0.6495 §Root-Cause-Wire — the V5.0.6471 priority classifier
            // must beat provider-degradation whenever economic/execution
            // integrity has fired. Insert LAST at index 0 so its verdict wins
            // display precedence over RuntimeDoctor advisories.
            try {
                val c = com.lifecyclebot.engine.truth.RootCauseClassifier6471.classify()
                if (c.tier == com.lifecyclebot.engine.truth.RootCauseClassifier6471.Tier.ECONOMIC_INTEGRITY ||
                    c.tier == com.lifecyclebot.engine.truth.RootCauseClassifier6471.Tier.EXECUTION_FINALITY ||
                    c.tier == com.lifecyclebot.engine.truth.RootCauseClassifier6471.Tier.ENTRY_FINALITY ||
                    c.tier == com.lifecyclebot.engine.truth.RootCauseClassifier6471.Tier.RUNTIME_STALL) {
                    rootCauses.add(0, "${c.tier.name}/${c.label} (n=${c.supportingCount})".take(160))
                }
            } catch (_: Throwable) {}
            if (rootCauses.isEmpty()) rootCauses.add("HEALTHY — mechanics and recent performance within deterministic bands")
            sb.append("  Root cause likely:    ${startupRootCause8090(rootCauses)}\n")
        } catch (_: Throwable) {}
        sb.append("\n")

        // V5.0.7919 — the Cortex scoreboard as its own section (second on the Pipeline screen).
        sb.append("===== AATE Cortex scoreboard (§7919) =====\n")
        sb.append(try { com.lifecyclebot.engine.cortex.Cortex7885.scoreboardCard() } catch (_: Throwable) { "  unavailable" }).append("\n\n")

        // ── Funnel ──────────────────────────────────────────────────
        sb.append("===== Pipeline funnel (in-app mirror of CI funnel) =====\n")
        val phasesOfInterest = listOf(
            "BOT_LOOP_TICK" to "loop iterations",
            "SCAN_CB"       to "processTokenCycle invocations",
            "INTAKE"        to "watchlist intake events",
            "SAFETY"        to "safety checks",
            "V3"            to "V3 engine ticks",
            "LANE_EVAL"     to "lane evaluations",
            "FDG"           to "FinalDecisionGate decision outcomes",
            "EXEC"          to "executor invocations",
            "EXIT"          to "exit gate evaluations",
            "TRADEJRNL_REC" to "journal writes",
        )
        val fdgDecisionCount = (s.phaseAllow["FDG"] ?: 0L) + (s.phaseBlock["FDG"] ?: 0L)
        val rawFdgRows = s.phaseCounts["FDG"] ?: 0L
        phasesOfInterest.forEach { (k, hint) ->
            val v = if (k == "FDG" && fdgDecisionCount > 0L) fdgDecisionCount else (s.phaseCounts[k] ?: s.labelCounts[k] ?: 0L)
            sb.append(line("$k:", v, hint)).append('\n')
        }
        if (rawFdgRows > fdgDecisionCount && fdgDecisionCount > 0L) {
            sb.append(line("FDG_RAW_ROWS:", rawFdgRows, "forensic FDG rows; not unique evaluations")).append('\n')
        }
        sb.append('\n')
        // V5.0.6533 — explicit causal-authority invariants. Absence is rendered as zero.
        sb.append("===== EXECUTION AUTHORITY INVARIANTS 6533 =====\n")
        listOf(
            "V3_ALLOW_WITHOUT_FDG_OR_EXPLICIT_REJECT",
            "FDG_ALLOW_WITHOUT_EXEC_INTENT",
            "EXEC_SIGNAL_UNKNOWN_AFTER_FDG_ALLOW",
            "NON_SOLANA_TOKENMAP_HARDNO",
            "EXECUTABLE_FANOUT_PER_CANDIDATE_GT_2",
            "PRIMARY_WITHOUT_RESCUE_WHEN_PRIMARY_REJECTS",
        ).forEach { key6533 -> sb.append(line("$key6533:", s.labelCounts[key6533] ?: 0L)).append('\n') }
        sb.append('\n')

        // ── Bot loop cycle timing ───────────────────────────────────
        sb.append("===== Bot-loop cycle timing =====\n")
        val avgCycle = if (s.cycleCount > 0) s.totalCycleMs / s.cycleCount else 0L
        sb.append(line("Cycles seen:", s.cycleCount)).append('\n')
        sb.append(line("Avg cycle ms:", avgCycle)).append('\n')
        sb.append(line("Max cycle ms:", s.maxCycleMs)).append('\n')
        if (s.recentCycleMsSamples.isNotEmpty()) {
            val recent = s.recentCycleMsSamples.takeLast(10).joinToString(", ")
            sb.append("  Last 10 cycles (ms):    [$recent]\n")
        }
        if (s.maxCycleMs > 30_000) {
            sb.append("  Status: 🛑 cycles > 30s indicate watchlist or scanner overload.\n")
        }
        sb.append('\n')

        // ── V5.9.1088 staged — Runtime stall sentinels ───────────────
        // Purpose: after the 1085-1087 regression fixes, the operator's next
        // phone dump must prove whether exit sweep gates, universal SL gates,
        // supervisor leases, or UI lifecycle gates are still the active stall
        // source. Labelled counters contain these events, but the top-40 list
        // can bury the relationship between START/DONE/SKIP/TIMEOUT. This
        // compact section renders the ratios explicitly.
        fun lc(name: String): Long = s.labelCounts["LIFECYCLE/$name"] ?: 0L
        // V5.9.1318 (Item 2) — UNIFY exit sentinels with the canonical single-owner
        // ExitCoordinator (V5.9.1198). The legacy EXIT_SWEEP_ASYNC_* / UNIVERSAL_SL_SWEEP_*
        // counters were orphaned when the coordinator actor took over, which is why the
        // panel showed 0/0 while EXIT_COORDINATOR_FULL_START/DONE showed 20/20. Read the
        // coordinator counters first; fall back to legacy names only if the coordinator
        // has not emitted yet (older builds / pre-coordinator path).
        fun lcAny(vararg names: String): Long { for (n in names) { val v = lc(n); if (v > 0L) return v }; return 0L }
        val exStart = lcAny("EXIT_COORDINATOR_FULL_START", "EXIT_SWEEP_ASYNC_START")
        val exDone = lcAny("EXIT_COORDINATOR_FULL_DONE", "EXIT_SWEEP_ASYNC_DONE")
        val exLate = lc("EXIT_SWEEP_LATE_DONE")
        val exSkip = lcAny("EXIT_COORDINATOR_FULL_SKIPPED", "EXIT_COORDINATOR_FULL_RATE_LIMITED", "EXIT_SWEEP_SKIPPED")
        val exTimeout = lc("EXIT_SWEEP_TIMEOUT")
        val exReset = lcAny("EXIT_COORDINATOR_STALE_RESET", "EXIT_SWEEP_FORCE_RESET")
        val slStart = lcAny("EXIT_COORDINATOR_UNIVERSAL_START", "UNIVERSAL_SL_SWEEP_START")
        val slDone = lcAny("EXIT_COORDINATOR_UNIVERSAL_DONE", "UNIVERSAL_SL_SWEEP_DONE")
        val slLate = lc("UNIVERSAL_SL_SWEEP_LATE_DONE")
        val slSkip = lcAny("EXIT_COORDINATOR_UNIVERSAL_SKIPPED", "EXIT_COORDINATOR_UNIVERSAL_RATE_LIMITED", "UNIVERSAL_SL_SWEEP_SKIPPED")
        val slTimeout = lc("UNIVERSAL_SL_SWEEP_TIMEOUT")
        val slReset = lcAny("EXIT_COORDINATOR_STALE_RESET", "UNIVERSAL_SL_SWEEP_FORCE_RESET")
        // V5.9.1318 (Item 2) — explicit stale-reset telemetry the operator requested.
        // (Lock-age is emitted in the EXIT_COORDINATOR_STALE_RESET event fields itself;
        // labelCounts is a counter store, not a gauge store, so we surface the count here.)
        val exitStaleReset = lc("EXIT_COORDINATOR_STALE_RESET")
        val supCap = lc("SUPERVISOR_INFLIGHT_CAP")
        val supSat = lc("SUPERVISOR_POOL_SATURATED_NO_RESET")
        val supExpired = lc("SUPERVISOR_LEASE_EXPIRED")
        val supTimeout = lc("SUPERVISOR_WORKER_TIMEOUT")
        val supTimeoutRecent2m = recentEventCount("LIFECYCLE/SUPERVISOR_WORKER_TIMEOUT", 120_000L)
        val paperSoftHold = lc("PAPER_SOFT_LOSS_MIN_HOLD")
        val uiInactiveSkip = lc("MAIN_UPDATE_SKIPPED_INACTIVE")
        if (exStart + exDone + exSkip + exTimeout + exReset + slStart + slDone + slSkip + slTimeout + slReset + supCap + supSat + supExpired + supTimeout + paperSoftHold + uiInactiveSkip > 0L) {
            sb.append("===== Runtime stall sentinels =====\n")
            sb.append(line("Exit sweep start/done:", "$exStart / $exDone", "late=$exLate skip=$exSkip timeout=$exTimeout reset=$exReset")).append('\n')
            sb.append(line("Universal SL start/done:", "$slStart / $slDone", "late=$slLate skip=$slSkip timeout=$slTimeout reset=$slReset")).append('\n')
            sb.append(line("ExitCoordinator stale resets:", exitStaleReset, "EXIT_COORDINATOR_STALE_RESET (should be ~0 in steady state; see event fields for lock age)")).append('\n')
            val healthyHoldMon = lc("RECONCILER_HEALTHY_HOLD_MONITORED")
            val healthyRequeueSupp = lc("RECONCILER_REQUEUE_SUPPRESSED_HEALTHY_HOLD")
            val sellOnlySoftAllow = lc("SELL_ONLY_SAFE_MODE_SOFT_ALLOW")
            val styleHoldDeferred = lc("LIVE_STYLE_MIN_HOLD_EXIT_DEFERRED")
            if (healthyHoldMon > 0L || healthyRequeueSupp > 0L || sellOnlySoftAllow > 0L || styleHoldDeferred > 0L) {
                sb.append("  Live buy/hold guards: sellOnlySoftAllow=$sellOnlySoftAllow styleHoldDeferred=$styleHoldDeferred reconcilerHoldMonitored=$healthyHoldMon requeueSuppressed=$healthyRequeueSupp\n")
            }
            sb.append(line("Supervisor cap/sat:", "$supCap / $supSat", "expiredLeases=$supExpired workerTimeout=$supTimeout recent2m=$supTimeoutRecent2m")).append('\n')
            sb.append(line("Paper soft-loss holds:", paperSoftHold, "1086 gate delaying fake instant paper losses")).append('\n')
            sb.append(line("UI inactive skips:", uiInactiveSkip, "should be near zero while Main is visible")).append('\n')
            if (exStart > 0 && exDone == 0L && exTimeout == 0L && exReset == 0L)
                sb.append("  ⚠ EXIT sweep starts but never completes/timeouts — worker may be wedged before watchdog ownership logs.\n")
            if (exSkip > exDone + exTimeout + exReset + 3)
                sb.append("  ⚠ EXIT sweep skip pressure exceeds done/timeout/reset — alreadyRunning still choking exits.\n")
            if (slSkip > slDone + slTimeout + slReset + 3)
                sb.append("  ⚠ Universal SL skip pressure exceeds done/timeout/reset — hard-floor sweep may still be choked.\n")
            // V5.0.6305 — the old bare `supCap>0 && supExpired==0` warning
            // false-fired on healthy pools whose workers all completed inside
            // the 6s lease TTL (no prune needed because the finally block
            // already released the slot). Only warn when the pool is TRULY
            // wedged: cap-hit while workerTimeout is climbing AND no expiries.
            if (supCap > 0 && supExpired == 0L && supTimeout >= 5L && supTimeoutRecent2m >= 3L)
                sb.append("  ⚠ Supervisor cap hit + $supTimeout worker timeouts but no lease TTL expiry — force-release path may not be pruning the map. Investigate supervisorLeases.remove flow.\n")
            if (uiInactiveSkip > 0)
                sb.append("  ⚠ Main update skipped while inactive — if visible, V5.9.1085 did not fully close the UI gate regression.\n")
            sb.append('\n')
        }

        // ── V5.9.1331 — Per-lane open positions (slot-cap diagnostic) ──
        // Operator: "Add memeOpen cap so a slot stall vs an exposure stall is
        // immediately identifiable in the dump." When a lane reports stalls,
        // this section tells us whether the lane is HOLDING positions (slot
        // ceiling) or simply not finding setups (intake/score floor).
        try {
            val activeMode6490 = if (try { com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { true }) "paper" else "live"
            val canonicalInventory6490 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.activeMintProjections6490(activeMode6490)
            val canonicalPaper6492 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.activeMintProjections6490("paper")
            val canonicalLive6492 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.activeMintProjections6490("live")
            val scOpen = canonicalInventory6490.count { it.lane.equals("SHITCOIN", true) }
            val msOpen = canonicalInventory6490.count { it.lane.equals("MOONSHOT", true) }
            val memeOpen = scOpen + msOpen
            val hostProjection = try { com.lifecyclebot.engine.HostWalletTokenTracker.getOpenCount() } catch (_: Throwable) { -1 }
            val labProjection = try { com.lifecyclebot.engine.lab.LlmLabStore.allPositions().map { it.mint }.toSet().size } catch (_: Throwable) { -1 }
            sb.append("===== Canonical active inventory by lane (mode=$activeMode6490) =====\n")
            sb.append(line("Canonical ShitCoin mints:", scOpen, "canonical mode+mint authority")).append('\n')
            sb.append(line("Canonical Moonshot mints:", msOpen, "canonical mode+mint authority")).append('\n')
            sb.append(line("Canonical active mints (current mode):", canonicalInventory6490.size, "wallet/slots/occupancy/sizing source")).append('\n')
            sb.append(line("Canonical PAPER active mints:", canonicalPaper6492.size, "mode+mint projection")).append('\n')
            sb.append(line("Canonical LIVE active mints:", canonicalLive6492.size, "mode+mint projection")).append('\n')
            sb.append(line("Canonical active mints (all modes):", (canonicalPaper6492.map { it.mint }.toSet() + canonicalLive6492.map { it.mint }.toSet()).size, "diagnostic union only")).append('\n')
            sb.append(line("Host wallet projection:", hostProjection, "LIVE wallet projection only; not paper authority")).append('\n')
            // V5.0.7948 — name the mint(s) behind any canonical-vs-host count difference.
            try {
                sb.append("  Host projection gap (§7948): ").append(
                    com.lifecyclebot.engine.truth.AccountingIntegrity7948.projectionGap7948(
                        canonicalLive6492.map { it.mint }.toSet(),
                        com.lifecyclebot.engine.HostWalletTokenTracker.getOpenForAccountingMints(),
                    ) { m ->
                        // V5.0.7977 — the owner's hand-bought holdings are named as such, not as unexplained gaps.
                        val st = com.lifecyclebot.engine.HostWalletTokenTracker.getEntry(m)?.status?.name
                        if (com.lifecyclebot.engine.OwnerManualHoldings7976.isOwnerManual7976(m)) "OWNER_MANUAL_7976${st?.let { "/$it" } ?: ""}" else st
                    },
                ).append('\n')
            } catch (_: Throwable) {}
            appendReconcile8144(sb)
            sb.append(line("LAB sandbox projection:", labProjection, "isolated hypotheses; never canonical inventory")).append('\n')
            sb.append("  Held supervisor (§7246):     ")
                .append(try { com.lifecyclebot.engine.HeldPositionSupervisor7246.statusLine() } catch (_: Throwable) { "unavailable" })
                .append('\n')
            sb.append("  Read: canonical active mints are the only slot/capital inventory count; HELD must report discoveryResident=0 after handoff.\n")
            sb.append('\n')
        } catch (_: Throwable) {}

        // ── V5.9.1333 — Tactic switcher + personality tune state ──
        // Per-(lane, scoreBand) current tactic + bot personality multipliers.
        try {
            val tacticSnaps = try {
                com.lifecyclebot.engine.learning.TacticSwitcher.snapshotAll()
            } catch (_: Throwable) { emptyList() }
            if (tacticSnaps.isNotEmpty()) {
                sb.append("===== Tactic Switcher (V5.9.1333) [CANONICAL CURRENT + HISTORICAL ENTRY COHORTS] =====\n")
                tacticSnaps.take(15).forEach { snap ->
                    val ageMin = snap.ageMs / 60_000L
                    val laneAndBand = snap.key.split("|", limit = 2)
                    val lane = laneAndBand.getOrNull(0) ?: ""
                    val band = laneAndBand.getOrNull(1) ?: ""
                    // V5.9.1334 — if LAB_PROPOSED, append the live lab-shape so
                    // the operator can see which lab strategy is steering this
                    // bucket right now.
                    val labTag = if (snap.tactic == com.lifecyclebot.engine.learning.TacticSwitcher.Tactic.LAB_PROPOSED) {
                        try {
                            val shape = com.lifecyclebot.engine.learning.TacticSwitcher.labShapeFor(lane, band)
                            if (shape != null) " 🧪 ${shape.strategyName.take(18)} (floor=${shape.entryScoreMin} tp=${"%.0f".format(shape.takeProfitPct)}%)"
                            else " 🧪 (lab pending — falling back to MOMENTUM shape)"
                        } catch (_: Throwable) { "" }
                    } else ""
                    sb.append("  ${snap.key.padEnd(24)} ${snap.tactic.name.padEnd(15)} currentN=${snap.tradesSinceRotation} W/L=${snap.winsSinceRotation}/${snap.lossesSinceRotation} μ=${"%+.1f".format(snap.meanPnlPct)}% historicalEntryN=${snap.historicalTradesForCohort} historicalW=${snap.historicalWinsForCohort} historicalμ=${"%+.1f".format(snap.historicalMeanPnlPct)}% age=${ageMin}m$labTag\n")
                }
                sb.append("  (Rotates MOMENTUM → PULLBACK → REACCUMULATION → BREAKOUT → LAB_PROPOSED on Bayesian early-stop (8+ decisive closes), hard bleed, or persistent bleed. NEVER disables.)\n\n")
            }
            sb.append("  ${com.lifecyclebot.engine.PersonalityTraitMultipliers.summaryLine()}\n\n")
        } catch (_: Throwable) {}

        // ── Gate tally ──────────────────────────────────────────────
        if (s.phaseAllow.isNotEmpty() || s.phaseBlock.isNotEmpty()) {
            sb.append("===== Gate allow / block tally =====\n")
            val allKeys = (s.phaseAllow.keys + s.phaseBlock.keys).distinct().sorted()
            for (k in allKeys) {
                val legacyA = s.phaseAllow[k] ?: 0L
                val legacyB = s.phaseBlock[k] ?: 0L
                if (k == "FDG" && (fdgFinalAllow7685.get() + fdgFinalBlock7685.get()) > 0L) {
                    sb.append("  FDG:  allow=${fdgFinalAllow7685.get()}  block=${fdgFinalBlock7685.get()}  [FINAL_SEALED_7685]\n")
                    sb.append("       legacyGateMirror allow=$legacyA block=$legacyB (diagnostic only)\n")
                } else {
                    sb.append("  $k:  allow=$legacyA  block=$legacyB\n")
                }
            }
            sb.append('\n')
        }

        // ── Block reason histogram ──────────────────────────────────
        if (s.blockReasonCounts.isNotEmpty()) {
            sb.append("===== Top block reasons (gate -> reason) =====\n")
            s.blockReasonCounts.entries.sortedByDescending { it.value }.take(20)
                .forEach { sb.append(line("${it.key}:", it.value)).append('\n') }
            sb.append('\n')
        }

        // ── V3 reject reason histogram (V5.9.1046) ──────────────────
        // REJECTED_FATAL_V3 lifecycle counter shows the bare total but
        // operator can't tell *which* V3 sub-gate dominates. This
        // surfaces the normalised reason key so the operator can chase
        // the biggest contributor.
        if (s.v3RejectReasonCounts.isNotEmpty()) {
            sb.append("===== Top V3 reject reasons (REJECTED_FATAL_V3) =====\n")
            s.v3RejectReasonCounts.entries.sortedByDescending { it.value }.take(15)
                .forEach { sb.append(line("${it.key}:", it.value)).append('\n') }
            sb.append('\n')
        }

        // ── Per-source intake ──────────────────────────────────────
        if (s.intakeBySource.isNotEmpty()) {
            sb.append("===== Intake by source =====\n")
            s.intakeBySource.entries.sortedByDescending { it.value }.take(20)
                .forEach { sb.append(line("${it.key}:", it.value)).append('\n') }
            sb.append('\n')
        }

        // ── Per-lane eval ───────────────────────────────────────────
        if (s.laneEvalCounts.isNotEmpty()) {
            sb.append("===== LANE_EVAL by lane =====\n")
            s.laneEvalCounts.entries.sortedByDescending { it.value }
                .forEach { sb.append(line("${it.key}:", it.value)).append('\n') }
            sb.append('\n')
        }
        if (s.laneEvalShadowReadOnlyCounts.isNotEmpty()) {
            sb.append("===== LANE_EVAL shadow/read-only by lane =====\n")
            s.laneEvalShadowReadOnlyCounts.entries.sortedByDescending { it.value }.take(20)
                .forEach { sb.append(line("${it.key}:", it.value)).append("  (read-floor; no FDG/exec)\n") }
            sb.append('\n')
        }

        sb.append("===== QUALITY-only runtime leak audit =====\n")
        val activeMitigationText = RuntimeConfigOverlay.activeCommands()
            .joinToString(" ; ") { cmd -> "${cmd.kind}:${cmd.target}=${cmd.value}" }
            .ifBlank { "none" }
        sb.append("  Policy:                  ${RuntimeConfigOverlay.qualityOnlySummary()}\n")
        sb.append("  Active mitigations:      $activeMitigationText\n")
        val activeQualityEval = s.laneEvalCounts["QUALITY"] ?: 0L
        val activeNonQualityEval = s.laneEvalCounts.filterKeys { RuntimeConfigOverlay.normalizeLane(it) != "QUALITY" }.values.sum()
        val suppressedNonQualityEval = s.laneEvalSuppressedCounts.values.sum()
        val shadowNonQualityEval = s.laneEvalShadowReadOnlyCounts.filterKeys { RuntimeConfigOverlay.normalizeLane(it) != "QUALITY" }.values.sum()
        val activeQualityFdg = s.fdgPathCounts["QUALITY"] ?: 0L
        val activeNonQualityFdg = s.fdgPathCounts.filterKeys { RuntimeConfigOverlay.normalizeLane(it) != "QUALITY" }.values.sum()
        val suppressedNonQualityFdg = s.fdgSuppressedPathCounts.values.sum()
        // V5.9.1323 — LEAK label gating (P1-5 surgical). Operator §5:
        // non-QUALITY activity is only a LEAK when quality-only is actually on.
        // Otherwise it's intentional multi-lane operation.
        val hardQualityOnly = try { com.lifecyclebot.engine.RuntimeConfigOverlay.isHardQualityOnlyActive() } catch (_: Throwable) { false }
        val forcedPrimary = try { com.lifecyclebot.engine.RuntimeConfigOverlay.forcedPrimaryLane() } catch (_: Throwable) { null }
        val qualityOnlyEnforced = hardQualityOnly || forcedPrimary == "QUALITY"
        val evalLeakLabel = if (qualityOnlyEnforced && activeNonQualityEval > 0) "LEAK" else if (activeNonQualityEval > 0) "MULTI_LANE_ACTIVE" else "OK"
        val fdgLeakLabel = if (qualityOnlyEnforced && activeNonQualityFdg > 0) "LEAK" else if (activeNonQualityFdg > 0) "MULTI_LANE_ACTIVE" else "OK"
        sb.append("  Active QUALITY eval:      $activeQualityEval\n")
        sb.append("  Active non-QUALITY eval:  $activeNonQualityEval $evalLeakLabel\n")
        sb.append("  Suppressed non-QUALITY eval: $suppressedNonQualityEval\n")
        sb.append("  Shadow/read-only non-QUALITY eval: $shadowNonQualityEval\n")
        sb.append("  Active QUALITY FDG:       $activeQualityFdg\n")
        sb.append("  Active non-QUALITY FDG:   $activeNonQualityFdg $fdgLeakLabel\n")
        sb.append("  Suppressed non-QUALITY FDG: $suppressedNonQualityFdg\n")
        if (s.laneEvalSuppressedCounts.isNotEmpty()) {
            sb.append("  Suppressed lane eval by lane:\n")
            for (entry in s.laneEvalSuppressedCounts.entries.sortedByDescending { it.value }) {
                sb.append("    • ${entry.key}: ${entry.value}\n")
            }
        }
        if (s.fdgSuppressedPathCounts.isNotEmpty()) {
            sb.append("  Suppressed FDG by path:\n")
            for (entry in s.fdgSuppressedPathCounts.entries.sortedByDescending { it.value }) {
                sb.append("    • ${entry.key}: ${entry.value}\n")
            }
        }
        val qualityBlockLabels = s.labelCounts.filterKeys {
            it.contains("QUALITY_ONLY") || it.contains("PREAUTH_BLOCK") || it.contains("EXEC_OPEN_BLOCKED")
        }
        if (qualityBlockLabels.isNotEmpty()) {
            sb.append("  Quality/preauth/open block labels:\n")
            for (entry in qualityBlockLabels.entries.sortedByDescending { it.value }.take(30)) {
                sb.append("    • ${entry.key}: ${entry.value}\n")
            }
        }
        sb.append('\n')

        // ── Decision verdicts ───────────────────────────────────────
        if (s.verdictCounts.isNotEmpty()) {
            sb.append("===== Decision verdicts =====\n")
            s.verdictCounts.entries.sortedByDescending { it.value }
                .forEach { sb.append(line("${it.key}:", it.value)).append('\n') }
            sb.append('\n')
        }

        // ── Top intaked symbols ─────────────────────────────────────
        if (s.symbolIntakeCounts.isNotEmpty()) {
            sb.append("===== Top intaked symbols =====\n")
            s.symbolIntakeCounts.entries.sortedByDescending { it.value }.take(15)
                .forEach { sb.append(line("${it.key}:", it.value, "intake hits")).append('\n') }
            sb.append('\n')
        }

        // ── Mixed-mode execution breakdown ──────────────────────────
        val liveRecentRows = s.recentExecs.count { it.mode.equals("LIVE", true) }
        val paperRecentRows = s.recentExecs.count { it.mode.equals("PAPER", true) }
        sb.append("===== LIVE execution telemetry (event-attributed) =====\n")
        sb.append("  FDG allow/block:      ${fdgLiveAllow.get()} / ${fdgLiveBlock.get()}\n")
        sb.append("  EXEC attempt:         ${execLiveAttempt.get()}\n")
        val advisorSoft = s.labelCounts.filterKeys { it.startsWith("LIVE_BUY_ADVISOR_SOFT_") }
        if (advisorSoft.isNotEmpty()) {
            sb.append("  Advisor soft-shapes:  ")
            sb.append(advisorSoft.entries.sortedByDescending { it.value }.take(6).joinToString(" · ") { it.key.removePrefix("LIVE_BUY_ADVISOR_SOFT_") + "=" + it.value })
            sb.append("\n")
        }
        sb.append("  BUY ok/fail:          ${execLiveBuyOk.get()} / ${execLiveBuyFail.get()}\n")
        sb.append("  SELL ok/fail/pending: ${execLiveSellOkCount()} / ${execLiveSellFail.get()} / ${execLiveSellPendingFinality.get()}\n")
        val topLiveBuyFailReasons = s.liveBuyFailReasonCounts.entries.sortedByDescending { it.value }.take(8)
        if (topLiveBuyFailReasons.isNotEmpty()) {
            sb.append("  Top BUY fail reasons: ")
            sb.append(topLiveBuyFailReasons.joinToString(" · ") { "${it.key}=${it.value}" })
            sb.append("\n")
        }
        sb.append("  Recent journal rows:  ${liveRecentRows}\n")
        sb.append("  Execution leases:     ${ExecutionAttemptLease.formatForReport()}\n")
        sb.append("  Failed live buys (§8726, last 32, with the facts each failed on): ${try { ExecutionAttemptLease.buyTerminalsForReport8726() } catch (_: Throwable) { "unavailable" }}\n")
        try { sb.append("  ${SourceChokeDiagnostics4584.summary()}\n") } catch (_: Throwable) {}
        sb.append("\n")
        val observedPaperJournalRows9320 = labelCounts["PAPER_JOURNAL_ROWS"]?.get()
        val paperJournalRows = observedPaperJournalRows9320 ?: paperRecentRows.toLong()
        val paperQuarantinedRows = labelCounts["PAPER_LEARNING_ROW_QUARANTINED"]?.get() ?: 0L
        val jrnlLiveRows = labelCounts["TRADEJRNL_REC_LIVE"]?.get() ?: 0L
        val jrnlPaperRows = labelCounts["TRADEJRNL_REC_PAPER"]?.get() ?: 0L
        val jrnlPartialRows = labelCounts["TRADEJRNL_REC_PARTIAL"]?.get() ?: 0L
        sb.append("===== PAPER execution telemetry (event-attributed) =====\n")
        sb.append("  TRADEJRNL_SPLIT liveRows=$jrnlLiveRows paperRows=$jrnlPaperRows partialRows=$jrnlPartialRows quarantinedRows=$paperQuarantinedRows\n")
        sb.append("  FDG allow/block:      ${fdgPaperAllow.get()} / ${fdgPaperBlock.get()}\n")
        sb.append("  BUY ok:               ${execPaperBuyOk.get()}\n")
        sb.append("  SELL ok:              ${execPaperSellOk.get()}\n")
        sb.append("  PARTIAL ok:           ${execPaperPartialOk.get()}\n")
        sb.append("  PAPER_JOURNAL_ROWS:   $paperJournalRows\n")
        sb.append("  PAPER_QUARANTINED_ROWS: $paperQuarantinedRows\n")
        sb.append("  Recent journal rows:  ${paperRecentRows}\n")
        val paperOkRows = execPaperBuyOk.get() + execPaperSellOk.get() + execPaperPartialOk.get()
        val expectedPaperRows = jrnlPaperRows
        if (expectedPaperRows == paperOkRows) {
            bump(labelCounts, "TRADEJRNL_COUNTER_PARITY_OK")
            sb.append("  Counter parity:       OK paperOk=$paperOkRows rows=$expectedPaperRows\n")
        } else {
            bump(labelCounts, "TRADEJRNL_COUNTER_PARITY_FAIL")
            sb.append("  Counter parity:       FAIL paperOk=$paperOkRows rows=$expectedPaperRows\n")
        }
        sb.append("\n")

        // ── Recent executions ───────────────────────────────────────
        if (s.recentExecs.isNotEmpty()) {
            // V5.0.6309 — QTY DECIMAL SANITY AUDIT. Operator report 2026-07 showed
            // 4rsf6x BUY qty=797.2 but SELL qty=7.972e+05 (1000× jump) for the same
            // mint, and open-position PnL not matching realized sell. Root: BUY vs
            // SELL journal paths call rawTokenAmountToUiAmount() with different
            // `explicitDecimals` (BUY often reflects the mint decimals; SELL falls
            // back to inferUiScaleFromTrade heuristic when priceUsd shifts between
            // buy and sell). Audit surfaces this drift so operators (and CI) can
            // see the exact mint where the display divergence lives.
            try {
                val byMintQty: MutableMap<String, DoubleArray> = HashMap()
                for (ex in s.recentExecs) {
                    if (ex.entryQtyToken <= 0.0) continue
                    val slot = byMintQty.getOrPut(ex.symbol) { DoubleArray(2) { 0.0 } }
                    val idx = if (ex.side.equals("BUY", true)) 0 else 1
                    slot[idx] = maxOf(slot[idx], ex.entryQtyToken)
                }
                val skewed = byMintQty.entries.filter { (_, v) ->
                    v[0] > 0.0 && v[1] > 0.0 && (maxOf(v[0], v[1]) / minOf(v[0], v[1]) > 10.0)
                }
                if (skewed.isNotEmpty()) {
                    sb.append("  ⚠ QTY_DECIMAL_SKEW_6309: ")
                    skewed.take(4).forEach { (sym, v) ->
                        sb.append(sym).append("(buyQty=").append(String.format("%.4g", v[0])).append(" sellQty=").append(String.format("%.4g", v[1])).append(") ")
                    }
                    sb.append("\n")
                    bump(labelCounts, "QTY_DECIMAL_SKEW_DETECTED_6309")
                    // V5.0.6405 §5 — SKEW ALERT WITH SUGGESTED ACTION.
                    // Operator saw 3mzYJd bought 7906 tokens but only sold
                    // 244.1 (32× under-sell). Surface an actionable
                    // recommendation: retry the sell for the remaining raw
                    // qty tracked by DecimalIntegrityAuthority6405. Emitted
                    // as a forensic lifecycle event so it shows up in the
                    // operator alert log alongside the counter.
                    skewed.take(4).forEach { (sym, v) ->
                        try {
                            val mintForSym = try {
                                TokenLifecycleTracker.all()
                                    .firstOrNull { it.symbol == sym }?.mint
                            } catch (_: Throwable) { null }
                            val positionGen = if (!mintForSym.isNullOrBlank())
                                com.lifecyclebot.engine.truth.PositionGenerationBridge6405
                                    .get(mintForSym)
                            else 0L
                            val remainingRaw = if (!mintForSym.isNullOrBlank() && positionGen > 0L)
                                com.lifecyclebot.engine.truth.DecimalIntegrityAuthority6405
                                    .remainingRaw(mintForSym, positionGen)
                            else null
                            val ratio = maxOf(v[0], v[1]) / maxOf(minOf(v[0], v[1]), 1e-12)
                            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                                "QTY_DECIMAL_SKEW_ALERT_6405",
                                "symbol=$sym mint=${mintForSym?.take(10) ?: "-"} " +
                                    "buyQty=${String.format("%.4g", v[0])} " +
                                    "sellQty=${String.format("%.4g", v[1])} " +
                                    "skewX=${String.format("%.1f", ratio)} " +
                                    "remainingRaw=${remainingRaw ?: "unknown"} " +
                                    "action=RETRY_SELL_FOR_REMAINING_RAW",
                            )
                            bump(labelCounts, "QTY_DECIMAL_SKEW_ALERT_6405")
                        } catch (_: Throwable) {}
                    }
                }
            } catch (_: Throwable) {}
            appendBasisDivergence8174(sb, s.recentExecs)
            appendExecList8174(sb, df, "Recent LIVE executions", s.recentExecs.filter { it.mode.equals("LIVE", true) })
            appendExecList8174(sb, df, "Recent PAPER executions", s.recentExecs.filter { it.mode.equals("PAPER", true) })
        }

        // ── V5.0.6312 — LIVE QUALITY FUNNEL / CANONICAL PERFORMANCE / QTY INTEGRITY ─
        // Operator hotfix brief §22: separate estimated / broadcast / confirmed
        // / reconciled counters, expose the safety-hold health at a glance.
        try {
            val lc = s.labelCounts
            fun c6312(k: String): Long = lc[k] ?: 0L
            sb.append('\n')
            sb.append("===== LIVE QUALITY FUNNEL (V5.0.6312) =====\n")
            sb.append("  Redirected to shadow:       ${c6312("LIVE_PROBE_REDIRECTED_TO_SHADOW")}\n")
            sb.append("  Bypass-denylist blocks:     ${c6312("LIVE_PROBE_REDIRECTED_TO_SHADOW")}  (denylisted labels never authorize live)\n")
            sb.append("  Safety-hold buy blocks:     ${c6312("LIVE_ENTRY_SAFETY_HOLD_BUY_BLOCKED")}\n")
            sb.append("  DNA early-veto (pre-lease): ${c6312("DNA_VETO_EARLY_APPLIED_6312")}\n")
            sb.append("  DNA weak-sample advisory:   ${c6312("DNA_VETO_WEAK_SAMPLE_ADVISORY_6312")}\n")
            sb.append("  Mint re-entry cooldown:     ${c6312("MINT_REENTRY_BLOCKED_6312")} (active mints=${try { com.lifecyclebot.engine.MintReEntryCooldown.activeLine9197() } catch (_: Throwable) { -1 }})\n")
            sb.append("  Live entry allowed:         ${c6312("LIVE_ENTRY_AUTHORITY_ALLOWED_6312")}\n")
            sb.append("  Governor: baseline / tight / hold: ${c6312("LIVE_CONFIDENCE_GOVERNOR_BASELINE")} / ${c6312("LIVE_CONFIDENCE_GOVERNOR_TIGHTENED")} / ${c6312("LIVE_CONFIDENCE_GOVERNOR_HOLD")}\n")

            sb.append('\n')
            sb.append("===== CANONICAL LIVE PERFORMANCE (durable whole positions, governor window) =====\n")
            val stats6312 = try { com.lifecyclebot.engine.LiveEntrySafetyHold.LiveConfidenceStats.load() } catch (_: Throwable) { null }
            if (stats6312 != null) {
                sb.append("  Governor window start ms:   ${LiveEntrySafetyHold.governorWindowStart()} (latest 200 valid journal rows, partials excluded)\n")
                sb.append("  Canonical N:                ${stats6312.canonicalN}\n")
                sb.append("  Wins / Losses:              ${stats6312.wins} / ${stats6312.losses}\n")
                sb.append("  Win rate:                   ${"%.1f".format(stats6312.winRatePct)}%\n")
                sb.append("  Profit factor:              ${"%.2f".format(stats6312.profitFactor)}\n")
                sb.append("  Expectancy per trade:       ${"%.4f".format(stats6312.expectancySol)} SOL\n")
            } else {
                sb.append("  (canonical stats unavailable this snapshot)\n")
            }
            sb.append("  Excluded from canon: broadcast=${c6312("LIVE_PNL_BROADCAST_EXCLUDED")} duplicate=${c6312("LIVE_PNL_DUPLICATE_EXCLUDED")} quarantined=${c6312("QTY_DECIMAL_SKEW_LEARNING_QUARANTINE_6310")}\n")
            sb.append("  Chain-proven live rows kept (§8041): ${try { LearningPnlSanitizer.chainProvenPassed8041() } catch (_: Throwable) { 0L }} (no % ceiling / basis check on on-chain trades)\n")

            sb.append('\n')
            sb.append("===== QUANTITY / DECIMAL INTEGRITY [SESSION HISTORICAL COUNTERS] =====\n")
            sb.append("  Decimal skew audit:         ${c6312("QTY_DECIMAL_SKEW_DETECTED_6309")}\n")
            sb.append("  Skew learning quarantine:   ${c6312("QTY_DECIMAL_SKEW_LEARNING_QUARANTINE_6310") + c6312("QTY_DECIMAL_SKEW_LEARNING_QUARANTINE_6373") + c6312("DECIMAL_INTEGRITY_HARD_BLOCK_6405")}\n")
            sb.append("  Buy qty wallet backfill:    ${c6312("BUY_QTY_BACKFILL_WALLET_VERIFIED_6311")}\n")
            sb.append("  Sell wallet-clamp events:   ${c6312("SELL_RAW_QTY_CLAMPED_TO_WALLET")}\n")
            sb.append("  Sell unknown-balance adv:   ${c6312("SELL_BLOCKED_UNKNOWN_RAW_BALANCE_ADVISORY_6312")}\n")
            sb.append("  Liq-halved mark invalidated: ${c6312("LIQ_HALVED_MARK_INVALIDATED_6310")}\n")
            sb.append("  Position alias merges:      ${c6312("POSITION_ALIAS_COLLISION_MERGED_6312")}\n")
            sb.append("  Exit reason invariant fail: ${c6312("EXIT_REASON_INVARIANT_FAILED")}\n")
            sb.append("  Phantom qty healed:         ${c6312("PHANTOM_QTY_HEALED_6064")}\n")

            // V5.0.6377 — FORENSIC RECONCILER surface. Displays the last
            // pass's OK/mismatch count and any failing check summaries so
            // an operator can spot cross-domain drift (wallet ↔ journal ↔
            // TacticSwitcher ↔ reports) at a glance.
            try {
                val report = ForensicReconciler6377.lastReport()
                if (report.runAtMs > 0L) {
                    val ageSec = (System.currentTimeMillis() - report.runAtMs) / 1000L
                    sb.append('\n')
                    sb.append("===== FORENSIC RECONCILER (V5.0.6377) =====\n")
                    sb.append("  Last pass:                  ${ageSec}s ago · ok=${report.okCount}/${report.checks.size} mismatch=${report.mismatchCount}\n")
                    sb.append("  Lifetime pass/mismatch:     ${ForensicReconciler6377.lifetimePassCount()} / ${ForensicReconciler6377.lifetimeMismatchCount()}\n")
                    if (report.mismatches.isNotEmpty()) {
                        for (m in report.mismatches) {
                            sb.append("  🛑 ${m.name.padEnd(28)}${m.summary.take(80)}\n")
                        }
                    } else {
                        // V5.0.8253 — "reconciled" is the examined rows; wallet inventory coverage is a separate truth.
                        // An unmanaged bot holding or a funded quarantined row is unfinished business, not ALL RECONCILED.
                        val coverage8253 = inventoryCoverageGap8253()
                        if (coverage8253 == null) sb.append("  ✅ ALL RECONCILED — wallet ↔ journal ↔ reports tie out\n")
                        else sb.append("  ✅ examined rows reconciled (ok=${report.okCount}/${report.checks.size}) · ⚠ WALLET INVENTORY NOT FULLY COVERED: $coverage8253\n")
                    }
                }
            } catch (_: Throwable) {}
        } catch (_: Throwable) {}

        try {
            sb.append(com.lifecyclebot.engine.ToolkitSignalSheet.designatedRoleLivenessReport6599()).append("\n")
            sb.append(com.lifecyclebot.engine.ToolkitSignalSheet.specialistCapitalReport6599()).append("\n")
            sb.append(com.lifecyclebot.engine.ToolkitSignalSheet.specialistCausalFunnel6600()).append("\n")
            // V5.0.6653 — reports are read-only.  Runtime-owned maintenance in
            // BotService terminalizes stale intents; copying a health report
            // must never mutate execution state.
            sb.append("===== MEME EXECUTION FUNNEL RECEIVERS (V5.0.6625) =====\n")
            sb.append("  §P2 EXPRESS_HANDOFF     ${com.lifecyclebot.engine.truth.ExpressHandoffFunnel6625.statusLine()}\n")
            sb.append("  §P3 PENDING_BACKLOG     ${com.lifecyclebot.engine.truth.PendingIntentBacklog6625.statusLine()}\n")
            sb.append("  §P4 MOONSHOT_EXIT_TX    ${com.lifecyclebot.engine.truth.MoonshotExitTransaction6625.statusLine()}\n")
            sb.append("  §P5 CAUSAL_FUNNEL       ${com.lifecyclebot.engine.truth.SpecialistCausalFunnel6625.statusLine()}\n")
            sb.append("  §P6 UI_OFF_MAIN_AUDIT   ${com.lifecyclebot.engine.truth.UiOffMainAudit6625.statusLine()}\n")
            // V5.0.7234 §RUNTIME_HEALTH_PANEL — one compact multi-line
            //   snapshot of the 7229/7231/7230/6835 counters so the
            //   operator recovery is visible in the standard pipeline
            //   dump without pulling the full labelled-counter tail.
            sb.append("  §P7 RUNTIME_HEALTH_PANEL\n")
            sb.append(com.lifecyclebot.engine.truth.RuntimeHealthPanel7234.render())
            sb.append("\n  §P7 RUNTIME_HEALTH_ONELINE ${com.lifecyclebot.engine.truth.RuntimeHealthPanel7234.renderOneLine()}\n")
            // ── V5.0.7214 §THE_COUNTERS_THAT_ANSWER_THIS_WERE_IN_THE_HIDDEN_TAIL.
            //
            // The labelled-counter block prints the top 401 and ends with
            // "(+820 more non-pinned counters above 0, not shown)". Every
            // counter needed to diagnose the 5.0.7212 live funnel —
            // markN=0 sizedN=0 ticketN=0 on twelve lanes — was in that tail:
            // SPECIALIST_CAUSAL_UNRESOLVED_ID_REJECTED_6647,
            // SPECIALIST_STAGE_BLANK_CAUSAL_ID_REJECTED_6647,
            // ADVISORY_SIZE_STAMP_WITHHELD_6893,
            // MARK_PROMOTED_BEFORE_CAUSAL_IDENTITY_6883 and the
            // TRADE_AUTHORIZE_ENTERED_7003 family. I read their ABSENCE from
            // the printed list as evidence and had to catch myself: absence
            // from a top-N slice is not a measurement. 7156 built
            // labelsWithPrefix for exactly this and wrote "a section that knows
            // which family it needs should be able to print it rather than hope
            // it ranks." This is that section for the entry funnel.
            //
            // Zero is printed explicitly for every pinned key, because "0" and
            // "not shown" have to stop looking the same.
            // V5.0.7222 — the live preflight, computed fresh for this report. The
            // question "would this bot trade live right now, and if not which gate
            // says no and by how much" is answered here in one page instead of
            // being reconstructed from a dozen sections after money is at risk.
            try {
                sb.append(com.lifecyclebot.engine.truth.LivePreflight7222.run().render())
            } catch (_: Throwable) {}
            try {
                sb.append("===== ENTRY FUNNEL STAGE ACCOUNTING (V5.0.7214) =====\n")
                val pinnedExact7214 = listOf(
                    "SPECIALIST_STAGE_BLANK_CAUSAL_ID_REJECTED_6647",
                    "SPECIALIST_CAUSAL_UNRESOLVED_ID_REJECTED_6647",
                    "ADVISORY_SIZE_STAMP_WITHHELD_6893",
                    "MARK_PROMOTED_BEFORE_CAUSAL_IDENTITY_6883",
                    // V5.0.7221 — 7214's mark invariant dropped the directive's
                    // EXPLICIT_CANCEL term and false-alarmed on 11 of 12 lanes.
                    // Replaced by the invariant the data already satisfies.
                    "TICKET_WITHOUT_MARK_VERDICT_7221",
                    "FUNNEL_STAGE_COUNT_SUPPRESSED_7214",
                    "FUNNEL_SIZING_CHOKED_CONTRADICTED_BY_RESOLVER_7214",
                    "GATE_BLOCK_REASON_UNEXPLAINED_7213",
                    // V5.0.7218 — the concentration remedy and its refusal. On
                    // the 7216 live run the refusal fired 1050 times for a
                    // wallet thirty cents under the share guard, and neither
                    // the count nor the shortfall appeared anywhere the
                    // operator would look. Pinned, because "why will it not
                    // trade live" must be answerable from this report.
                    "LIVE_FLOOR_CONCENTRATED_TO_ROUTABLE_CAPACITY_7218",
                    "LIVE_FLOOR_WALLET_BELOW_ROUTABLE_CAPACITY_7218",
                    "LIVE_FLOOR_BLOCK_ROUTABLE_MIN_EXCEEDS_SHARE_7127",
                    "SMART_SIZER_V3_DUST_PROMOTED_6271",
                    "COST_EXCEEDS_EDGE_REFUSED_7162",
                    // V5.0.7265 — the three outcomes of the cost-vs-edge gate side
                    // by side. 7263 showed 1971 refusals against 57 executions with
                    // every lane "evidenced" by one or two closes; the operator
                    // must be able to see refusals fall as immature-evidence
                    // candidates proceed, and which lanes still refuse at maturity.
                    "COST_EDGE_CLEARED_7162",
                    "COST_EDGE_ZERO_WITH_LANE_EVIDENCE_7162",
                    "COST_EDGE_ZERO_IMMATURE_EVIDENCE_PROCEEDS_7265",
                    // V5.0.7265 — runner capture and the moonshot funnel: how often
                    // the tick lock read the scaled band above +100%, and how many
                    // admitted fresh launches the moonshot lane's own mcap zone
                    // then dropped without a word.
                    "RUNNER_LOCK_SCALED_BAND_7265",
                    "MOONSHOT_ZONE_DROPPED_AFTER_ADMISSION_7265",
                    "FDG_SUPPRESSED_FANOUT_CAP_7232",
                    // V5.0.7266 — fluid boundaries: where the per-lane canonical floor
                    // sits against 7243's fixed 30, how often an own-performance regime
                    // haircut was scaled by its evidence, and how many runner-shaped
                    // launches the moonshot lane scored that its static floor refused.
                    "CANONICAL_FLOOR_FLUID_BELOW_MATURE_7266",
                    "CANONICAL_FLOOR_FLUID_ABOVE_MATURE_7266",
                    "REGIME_OWN_TIGHTEN_FLUID_7266",
                    "MOONSHOT_RUNNER_SHAPED_FLOOR_ADMIT_7266",
                    // V5.0.7267 — the give-back band read a lane's learned multiplier,
                    // the moonshot minimum came from a learned bucket, and the
                    // drawdown guard's band widened with the book's own range or
                    // allowed a lane-earned expansion.
                    "EXIT_BAND_LANE_TUNED_7267",
                    "MOONSHOT_MIN_SCORE_LEARNED_7267",
                    "ANTI_REWARD_HACK_TOLERANCE_FLUID_7267",
                    "ANTI_REWARD_HACK_LANE_EARNED_ALLOW_7267",
                    // V5.0.7268 — stale-cap classification: how often a "broken"
                    // identity was really a cap nobody had refreshed (or a price two
                    // feeds agreed on), how many suppressions that cleared, and how
                    // often the 7059 reconciler was kept from overwriting a live
                    // quote with the entry price. Read beside
                    // METRICS_IDENTITY_BROKEN_7069 and MARK_MCAP_DIVERGENCE_CORRECTED_7059.
                    "TOKEN_METRICS_UNVERIFIABLE_CAP_STALE_7268",
                    "TOKEN_METRICS_PRICE_CORROBORATED_CAP_DISAGREES_7268",
                    "MARK_IDENTITY_CLEARED_CAP_STALE_7268",
                    "MARK_MCAP_RECONCILE_SKIPPED_CAP_STALE_7268",
                    "METRICS_IDENTITY_BROKEN_7069",
                    "MARK_MCAP_DIVERGENCE_CORRECTED_7059",
                    "TICK_PROFIT_LOCK_EXEC_PRICE_REBASE",
                    // V5.0.7269 — the stack as a multi-source: executable Jupiter
                    // quotes and the pump.fun curve read from chain now vote in the
                    // fan-out, and the cap is rebuilt from price × on-chain supply.
                    "KEYLESS_MARK_JUPITER_QUOTE_7269",
                    "KEYLESS_MARK_PUMP_CURVE_RPC_7269",
                    "PUMP_CURVE_RPC_COMPLETE_SKIPPED_7269",
                    "PUMP_CURVE_KEY_REMEMBERED_7269",
                    "MCAP_REFRESHED_FROM_STACK_7269",
                    "MCAP_REFRESH_AWAITING_SUPPLY_7269",
                    // V5.0.7270 — a fabricated entry held at 0% instead of stopped;
                    // a global-cap intake left unpriced for the fan-out; the hot-exit
                    // tick starving its own heartbeat; pegged instruments declined.
                    "ENTRY_BASIS_SEED_INVALID_7270",
                    "INTAKE_PRICE_NOT_SEEDED_GLOBAL_CAP_7270",
                    "OPEN_POS_TICK_GAP_SLOW_7270",
                    "PEGGED_ASSET_LANE_SKIPPED_7270",
                    // V5.0.7271 — a synthesized pair keeps its seed's label and
                    // date; an uncorroborated >+1000% paper fill is refused; the
                    // universal-SL sweep dispatches instead of blocking the loop.
                    "SYNTH_PAIR_SOURCE_PRESERVED_7271",
                    "SYNTH_PAIR_EVIDENCE_UNDATED_7271",
                    "PAPER_SELL_REFUSED_ABSURD_GAIN_UNCORROBORATED_7271",
                    "PAPER_SELL_ABSURD_GAIN_CORROBORATED_BOOKED_7271",
                    "UNIVERSAL_SL_EVAL_SKIPPED_INFLIGHT_7271",
                    "CANONICAL_MARK_REJECTED_CYCLE_CONTINUED_7043",
                    // V5.0.7272 — the runner door corroborates for itself; the
                    // 1 Hz mark loop is off the three-thread pool.
                    "PAPER_SELL_GAIN_CORROBORATED_ON_DEMAND_7272_CHAIN",
                    "PAPER_SELL_GAIN_CORROBORATED_ON_DEMAND_7272_REPAIR",
                    "PAPER_SELL_GAIN_CORROBORATED_ON_DEMAND_7272_FANOUT",
                    "PAPER_SELL_GAIN_ON_DEMAND_DISAGREED_7272",
                    // V5.0.7273 — contested medians are not marks; the stack cap
                    // rebuild is basis-checked; the loss door; candidate fan-out.
                    "MARK_CONTESTED_NOT_APPLIED_7273",
                    "MCAP_STACK_REBUILD_BASIS_MISMATCH_7273",
                    "EXIT_CACHE_HYDRATE_JUMP_REJECTED_7273",
                    "PAPER_SELL_REFUSED_ABSURD_LOSS_CONTRADICTED_7273",
                    "ENTRY_HYDRATION_FANOUT_PRICED_7273",
                    "ENTRY_HYDRATION_FANOUT_CORROBORATED_7273",
                    "ENTRY_HYDRATION_FANOUT_CONTESTED_7273",
                    "ENTRY_HYDRATION_FANOUT_EMPTY_7273",
                    "EXECUTION_BLOCKED_NO_CANONICAL_MARK_6613",
                    "OPEN_POS_LOOP_TICK_6983",
                    "MARK_BATCH_EMPTY_6970",
                    "EXIT_MARK_REFRESH_ADVANCED_7225",
                    "QUICK_RUNNER_EMERGENCY_FULL_EXIT",
                    // V5.0.7274 — a held solana-chain CRYPTO_ALT mark is rescued
                    // before it is carried, the cross-asset router asks the
                    // fan-out for a `solana|` identity, the dead-token door asks
                    // the stack before booking an unobserved fill, and the clean
                    // leaderboard drops what the purity gate refuses.
                    "DYN_MARK_SOLANA_RESCUE_BEFORE_CARRY_7274",
                    "CROSS_ASSET_MARK_FROM_SOLANA_FANOUT_7274",
                    "CROSS_ASSET_SOLANA_FANOUT_CONTESTED_7274",
                    "CROSS_ASSET_SOLANA_FANOUT_EMPTY_7274",
                    "PAPER_SELL_DEAD_TOKEN_REFUSED_MARK_FOUND_7274",
                    "PAPER_SELL_DEAD_TOKEN_UNOBSERVED_FILL_7274",
                    "STRATEGY_ECONOMIC_UNTRUSTED_EXCLUDED_7274",
                    "STRATEGY_FORENSIC_EXCLUDED_UNOBSERVED_PAPER_FILL_7274",
                    // V5.0.7275 — a paper CRYPTO_ALT entry's basis is observed at
                    // the fill: how many were, how many moved ≥5% from the scan
                    // row, how many were refused for lack of any observation.
                    "CRYPTO_PAPER_ENTRY_BASIS_OBSERVED_7275",
                    "CRYPTO_PAPER_ENTRY_BASIS_MOVED_FROM_SCAN_7275",
                    "CRYPTO_PAPER_ENTRY_BASIS_UNOBSERVED_7275",
                    "CRYPTO_PAPER_ENTRY_BASIS_CONTESTED_7275",
                    // V5.0.7276 — the allow latch, the loss-band cap on floor
                    // raises, asymmetric-lane edge reads, and the council's
                    // new members and per-model rotation.
                    "CANDIDATE_VERSION_LATCHED_TO_FDG_ALLOW_7276",
                    "CANONICAL_FLOOR_RAISE_CAPPED_AT_LOSS_BAND_7276",
                    "EXPECTED_EDGE_ASYMMETRIC_LANE_READ_7276",
                    "LLM_RATE_LIMIT_ROTATED_NOT_BENCHED_7276",
                    "LLM_GENERIC_CATALOGUE_7276",
                    "LLM_GENERIC_CATALOGUE_UNREAD_7276",
                    "LLM_GENERIC_MODEL_ROTATED_7276",
                    "LLM_EXTRA_ENDPOINTS_CONFIGURED_7276",
                    "LLM_GEMINI_MODEL_ROTATED_7276",
                    // V5.0.7277 — the paid RPC leads the ladder; runner exits;
                    // the fast lane; smart-money discovery and push copy signals.
                    "RPC_LADDER_HELIUS_LEADS_PUBLIC_SAVED_RPC_7277",
                    "RUNNER_GIVEBACK_LOCK_DEFERRED_UNDER_MIN_PEAK_7277",
                    "RUNNER_EARLY_CUT_FIRST_STRIKE_7277",
                    "RUNNER_TP_MULT_HELD_AT_NEUTRAL_7277",
                    "FAST_LANE_EVALUATED_7277",
                    "FAST_LANE_SATURATED_7277",
                    "SMART_MONEY_RUNNER_MINED_7277",
                    "SMART_MONEY_RUNNERS_UNMINED_NO_HELIUS_7277",
                    "SMART_MONEY_WALLET_PROMOTED_7277",
                    "SMART_MONEY_LEADERBOARD_SEEDED_7277",
                    "SMART_MONEY_PUSH_BUY_DETECTED_7277",
                    "SMART_MONEY_COPY_BUY_ENQUEUED_7277",
                    "SMART_MONEY_COPY_SIGNAL_DISABLED_IN_SETTINGS_7277",
                    // V5.0.7278 — held curves priced from the trade stream; the
                    // curve read from chain itemised; launch sizing bounded to
                    // the curve; model-level LLM refusals rotate, not bench.
                    "PUMP_TRADE_SUBSCRIBED_7278",
                    "PUMP_TRADE_EVENT_7278",
                    "PUMP_TRADE_MARK_APPLIED_7278",
                    "PUMP_CURVE_RPC_ATTEMPT_7278",
                    "PUMP_CURVE_RPC_HTTP_FAIL_7278",
                    "PUMP_CURVE_RPC_JSONRPC_ERROR_7278",
                    "PUMP_CURVE_RPC_NO_ACCOUNT_7278",
                    "PUMP_CURVE_RPC_NO_DATA_7278",
                    "PUMP_CURVE_RPC_SHORT_ACCOUNT_7278",
                    "PUMP_CURVE_RPC_ZERO_RESERVES_7278",
                    "PUMP_CURVE_RPC_EXCEPTION_7278",
                    "ENTRY_SIZE_CAPPED_TO_MCAP_DEPTH_7278",
                    "ENTRY_SIZE_CAPPED_TO_CURVE_EXIT_7278",
                    "LLM_MODEL_LEVEL_REFUSAL_ROTATED_NOT_BENCHED_7278",
                    // V5.0.7279 — launches priced at intake from the curve key;
                    // the trade-stream mark reaches the registry; the curve read
                    // batched down the ladder; a superseded allow cleared, not
                    // alarmed; the websocket frames named by type.
                    "INTAKE_PRICE_SEEDED_FROM_CURVE_KEY_7279",
                    "PUMP_CREATE_MARK_EMITTED_7279",
                    "PUMP_TRADE_MARK_REGISTRY_PUBLISHED_7279",
                    "PUMP_TRADE_MARK_REGISTRY_REFUSED_7279",
                    "PUMP_TRADE_SUBSCRIBED_MINTS_7279",
                    "PUMP_TRADE_SUBSCRIBE_FRAME_SENT_7279",
                    "PUMP_TRADE_SUBSCRIBE_FRAME_QUEUED_NO_SOCKET_7279",
                    // V5.0.8235 — the paid trade stream's refusal and re-probes are in the snapshot (8233: 5 error frames,
                    // 0 trade frames, and nothing in the report said AUTH_DENIED).
                    "PUMP_TOKEN_TRADE_STREAM_UNAVAILABLE_AUTH_7432",
                    "PUMP_TOKEN_TRADE_AUTH_REPROBE_8094",
                    "PUMP_CURVE_RPC_CIRCUIT_BLOCKED_7279",
                    "PUMP_CURVE_RPC_LADDER_FALLBACK_7279",
                    "PUMP_CURVE_RPC_NO_RUNG_ANSWERED_7279",
                    "FDG_ALLOW_SUPERSEDED_STALE_STATE_CLEARED_7279",
                    // V5.0.7280 — the ticket bounded by the sizer; chase tickets
                    // floored; cap-derived bases observed at the door.
                    "PAPER_TICKET_BOUND_TO_REQUESTED_SIZE_7280",
                    "PAPER_TICKET_CAP_FROM_REALISTIC_SIZER_7280",
                    "LAUNCH_CHASE_TICKET_FLOORED_7280",
                    "PAPER_ENTRY_BASIS_CAP_DERIVED_OBSERVED_7280",
                    "PAPER_ENTRY_BASIS_CAP_DERIVED_UNOBSERVED_7280",
                    "PAPER_ENTRY_BASIS_CAP_DERIVED_CONTESTED_7280",
                    "PAPER_ENTRY_BASIS_CAP_DERIVED_CONTRADICTED_7280",
                    // V5.0.7281 — the atomic commit's two refusals named; a recent
                    // registry observation accepted as a crypto basis; ladder rungs
                    // in backoff passed over.
                    "PAPER_ATOMIC_REFUSED_SIZE_BELOW_MIN_7281",
                    "PAPER_ATOMIC_REFUSED_QTY_ZERO_7281",
                    "CRYPTO_PAPER_ENTRY_BASIS_RECENT_7281",
                    "PUMP_CURVE_RPC_RUNG_SKIPPED_LOCKED_7281",
                    // V5.0.7283 — the 1 Hz mark loop supervised: relaunches by
                    // state, a superseded iteration's dropped marks, the serial
                    // chain's budget deferrals, and an Error that would have ended
                    // the loop silently.
                    "OPEN_POS_LOOP_STALLED_RELAUNCHED_7283",
                    "OPEN_POS_LOOP_DEAD_RELAUNCHED_7283",
                    "OPEN_POS_TICK_SUPERSEDED_MARKS_DROPPED_7283",
                    "MARK_KEYLESS_CHAIN_BUDGET_DEFERRED_7283",
                    "OPEN_POS_TICK_SKIPPED_6983_THREW_ERROR",
                    // V5.0.7284 — held curves that would have been streamed had a
                    // PumpPortal data key been present.
                    "PUMP_TRADE_SUBSCRIBE_SKIPPED_NO_KEY_7284",
                    // V5.0.7286 — reasoning models asked for a short thought so the
                    // answer fits the budget.
                    "LLM_REASONING_EFFORT_LOW_APPLIED_7286",
                    // V5.0.7287 — the oracle read the journal; its proof was restored.
                    "ORACLE_HISTORY_REFRESHED_7287",
                    "ORACLE_EDGE_PROOF_RESTORED_7287",
                    // V5.0.7288 — tick-loop sells dispatched off the loop, and
                    // repeats coalesced while one is in flight.
                    "TICK_SELL_DISPATCHED_OFF_LOOP_7288",
                    "TICK_SELL_OFF_LOOP_COALESCED_7288",
                    "CRYPTO_DYN_MARK_STALE_OR_MISSING_6654",
                    "CRYPTO_HELD_MARK_REFRESH_COALESCED_7251",
                    "SOL_MARK_RESCUE_7167",
                    // V5.0.7226 — the second live sizing authority. On 7225 the
                    // sizer's floor fired 0 times and two 0.007 SOL live buys
                    // landed anyway; the resolver had been sizing LIVE against
                    // the paper bankroll. LIFTED is the remedy working; DUST_
                    // EXECUTED is the trade the sizer would have refused, still
                    // executing, counted so the operator can decide the gate.
                    "LIVE_LAST_MILE_LIFTED_TO_ROUTABLE_MIN_7226",
                    // V5.0.7227 — "common sense. apply it." The dust branch
                    // refuses now, with the same minViableWalletSol the sizer
                    // prints. A non-zero count here with LIFTED at zero means
                    // the wallet is under the line; fund it and both flip.
                    "LIVE_LAST_MILE_SUB_ROUTABLE_DUST_REFUSED_7227",
                    // V5.0.7263 — the oracle is advisory until OracleEdgeProof7263
                    // reads PROVEN. On the 7261 clean book the oracle gates
                    // denied 2011 of 2011 and EXEC read 0. These say which
                    // verdicts were issued under which tier, whether the stack
                    // is trading at full size in the meantime, and whether the
                    // LLM council has a Groq model list it can actually call.
                    "ORACLE_VERDICT_ADVISORY_7263_ADMIT",
                    "ORACLE_VERDICT_ADVISORY_7263_PROBE",
                    "ORACLE_VERDICT_ADVISORY_7263_REFUSE",
                    "ORACLE_VERDICT_PROVEN_7263_ADMIT",
                    "ORACLE_VERDICT_PROVEN_7263_PROBE",
                    "ORACLE_EDGE_PROOF_SCORED_7263",
                    "ORACLE_EDGE_PROVEN_7263",
                    "ORACLE_EDGE_DEMOTED_7263",
                    // V5.0.7426 — deployment-quality canonical capital:
                    // probes / authority failures stay out of PAPER/LIVE, while
                    // the oracle contributes evidence without monopolising entry.
                    "CANONICAL_HIGH_EV_ORACLE_ADMIT_7426",
                    "CANONICAL_HIGH_EV_ORACLE_REFUSE_REVIEWED_7426",
                    "CANONICAL_HIGH_EV_ORACLE_REFUSE_NONBINDING_7426",
                    "CANONICAL_HIGH_EV_ORACLE_MISSING_REVIEWED_7426",
                    "CANONICAL_HIGH_EV_PROBE_SHADOW_ONLY_7426",
                    "CANONICAL_HIGH_EV_AUTHORITY_UNAVAILABLE_7426",
                    // V5.0.7427/7428/7430 — exact strategy identity, exact
                    // position-bound credit and exact-playbook EV adaptation.
                    "STRATEGY_VARIANT_EXACT_STAMPED_7427",
                    "STRATEGY_VARIANT_EXACT_OUTCOME_7427",
                    "STRATEGY_VARIANT_EXACT_OUTCOME_MISSING_7427",
                    "HYPOTHESIS_DECISION_STAMPED_7428",
                    "HYPOTHESIS_POSITION_BOUND_7428",
                    "HYPOTHESIS_POSITION_BIND_MISSING_7428",
                    "HYPOTHESIS_POSITION_OUTCOME_7428",
                    "HYPOTHESIS_POSITION_OUTCOME_MISSING_7428",
                    "STRATEGY_VARIANT_EXACT_STAMPED_7428",
                    "STRATEGY_VARIANT_EXACT_OUTCOME_7428",
                    "FDG_EXACT_STRATEGY_IDENTITY_7430",
                    "HYPOTHESIS_EXACT_CONTEXT_STAMPED_7430",
                    "HYPOTHESIS_EXACT_PARENT_BASELINE_SEEDED_7430",
                    "HYPOTHESIS_EXACT_EV_PRIOR_SEEDED_7430",
                    "EXACT_STRATEGY_EV_PRIOR_READ_7430",
                    "EXACT_STRATEGY_EV_PRIOR_POSITIVE_7430",
                    "EXACT_STRATEGY_EV_PRIOR_NEGATIVE_7430",
                    "EXACT_STRATEGY_EV_PRIOR_CONSULTED_7432",
                    "EXACT_STRATEGY_EV_PRIOR_NO_EVIDENCE_7432",
                    "EXACT_STRATEGY_EV_PRIOR_IMMATURE_7432",
                    "EXACT_STRATEGY_EV_PRIOR_NEUTRAL_7432",
                    "TRADING_MEMORY_PATTERN_CONSULTED_7432",
                    "TRADING_MEMORY_PATTERN_READ_7427",
                    "TRADING_MEMORY_PATTERN_NEUTRAL_7432",
                    "TRADING_COPILOT_PREDICTIVE_CONSULTED_7432",
                    "TRADING_COPILOT_PREDICTIVE_READ_7430",
                    "TRADING_COPILOT_PREDICTIVE_NEUTRAL_7432",
                    "HISTORICAL_SETUP_PREDICTIVE_READ_7430",
                    "ORTHOGONAL_AGE_PATTERN_READ_7430",
                    "CROSS_ASSET_SYMBOL_FEED_7431",
                    "SOURCE_TIMING_LATE_SIGNAL_READ_7429",
                    "EXACT_STRATEGY_OUTCOME_7429",
                    "EXACT_STRATEGY_ATTRIBUTION_COMPLETE_7429",
                    "EXACT_STRATEGY_ATTRIBUTION_INCOMPLETE_7429",
                    "HYPOTHESIS_POSITION_BOUND_7428",
                    "HYPOTHESIS_POSITION_BIND_MISSING_7428",
                    "HYPOTHESIS_POSITION_OUTCOME_7428",
                    "HYPOTHESIS_POSITION_OUTCOME_MISSING_7428",
                    "STRATEGY_VARIANT_EXACT_STAMPED_7428",
                    "STRATEGY_VARIANT_EXACT_OUTCOME_7428",
                    "TACTIC_ENTRY_ATTRIBUTION_INVALID_6568",
                    "BRAIN_CONSENSUS_SOFT_BLOCK_DAMPED_7263",
                    "BRAIN_CONSENSUS_UNAVAILABLE_FAIL_OPEN_7263",
                    "CROSS_ASSET_ORACLE_ADVISORY_PASS_7263",
                    "CROSS_ASSET_ORACLE_PAPER_EXPLORATION_7262",
                    // V5.0.7264 — the exit-sweep stall, itemised. These existed
                    // and were unpinned, so 7263's "5 sweeps / 5 resets" could
                    // not say whether the body hung, ran slow, or never started.
                    "EXIT_SWEEP_ITERATION_OVERRUN_7121",
                    "UNIVERSAL_SL_POSITION_SLOW_6402",
                    "UNIVERSAL_SL_SWEEP_SOFT_DEADLINE_6402",
                    "EXIT_COORDINATOR_RELAUNCH_BACKOFF_7067",
                    "EXIT_UNIVERSAL_SWEEP_ERROR_7121",
                    "CRYPTO_ALT_TICK_FLOOR_PHANTOM_DEFERRED_7264",
                    "LLM_GROQ_CATALOGUE_7262",
                    "LLM_GROQ_CATALOGUE_UNREAD_7262",
                    "LLM_GROQ_MODEL_RETIRED_7262",
                    "LIVE_SIZING_WALLET_PROXY_WAS_PAPER_CASH_7226",
                    "LIVE_SIZING_WALLET_UNREAD_KEPT_CALLER_VALUE_7226",
                    // V5.0.7219 — the sealing race was 59% of all execution-gate
                    // blocks (221 of 374) and its cooldown was 30x the window it
                    // waited for. The split below says which of four faults a
                    // missing execution intent actually was; they had shared one
                    // counter for six builds.
                    "FDG_ALLOW_SEALING_RACE_DEFERRED_6739",
                    "FDG_ALLOW_WITHOUT_EXEC_INTENT",
                    "FDG_ALLOW_WITHOUT_ANY_STATE_7219",
                    "FDG_ALLOW_STATE_VERSION_MISMATCH_7219",
                    "FDG_ALLOW_SEAL_NEVER_LANDED_7219",
                    "FDG_ALLOW_WITHOUT_INTENT_LIVE_MODE_7219",
                    "EXEC_RESTORED_TICKET_VERSION_DRIFT_6692",
                    // V5.0.7220 — 7219 proved all 34 were a version mismatch and
                    // not one was a timing race. These four say WHICH
                    // disagreement, so the umbrella stops being one number for
                    // three different faults.
                    "FDG_ALLOW_STATE_SUPERSEDED_BY_NEWER_CANDIDATE_7220",
                    "FDG_ALLOW_STATE_AHEAD_OF_CURRENT_7220",
                    "FDG_ALLOW_STATE_VERSION_ZERO_7220",
                    "FDG_ALLOW_CURRENT_VERSION_ZERO_7220",
                    "CANDIDATE_VERSION_WALLCLOCK_ELIMINATED_6620",
                )
                pinnedExact7214.forEach { k7214 ->
                    sb.append("  ").append(k7214.padEnd(52)).append(labelValue7214(k7214)).append("\n")
                }
                val pinnedFamilies7214 = listOf(
                    "DESK_STAGE_OFFERED_7214_",
                    "DESK_STAGE_DEDUPED_7214_",
                    "DESK_STAGE_DROPPED_NO_MINT_IN_KEY_7214_",
                    "DESK_STAGE_DROPPED_NO_CANDIDATE_VERSION_7214_",
                    // V5.0.7219 — how many cycles a deferred allow needed before
                    // its seal landed. Attempt 1 dominating means the race is a
                    // single cycle; anything reaching 3 is a seal that is not
                    // arriving and is now named rather than retried forever.
                    "FDG_ALLOW_SEALING_RACE_DEFERRED_7219_ATTEMPT_",
                    // V5.0.7279 — PumpPortal frames by type; curve-read circuit
                    // blocks by the rung that refused.
                    "PUMP_WS_FRAME_7279_",
                    "PUMP_CURVE_RPC_CIRCUIT_BLOCKED_7279_",
                    // V5.0.7283 — the shape of a blank curve-account data field and
                    // any encoding the rung declared other than base64.
                    "PUMP_CURVE_RPC_NO_DATA_SHAPE_7283_",
                    "PUMP_CURVE_RPC_DATA_ENCODING_7283_",
                    // V5.0.7284 — the shape of an HTTP-200 inference that produced no
                    // text, and the exception class behind a transport/parse failure.
                    // V5.0.7287 — which venue each paper leg was priced as, and a
                    // degenerate oracle verdict that was held non-binding.
                    "PAPER_FEE_VENUE_7287_",
                    "ORACLE_DEGENERATE_NON_BINDING_7287_",
                    "LLM_EMPTY_CONTENT_SHAPE_7284_",
                    "LLM_TRANSPORT_OR_PARSE_7284_",
                    // V5.0.7280 — every curve buy's multiple over its launch price.
                    "LAUNCH_ENTRY_MULTIPLE_OF_CREATE_7280_",
                    // V5.0.7221 — the directive's third term, per lane: FDG
                    // allows that were then declined downstream. Information,
                    // not an alarm; a cancelled allow is the pipeline working.
                    "FDG_ALLOW_EXPLICIT_CANCEL_7221_",
                    "FUNNEL_MARK_STAGE_HAS_NO_PRODUCER_7214_",
                    // V5.0.7226 — per lane: which lanes the executor lifted to the
                    // routable minimum, which it let through as dust, and which
                    // traders were handing the resolver paper cash on a live resolve.
                    "LIVE_LAST_MILE_LIFTED_TO_ROUTABLE_MIN_7226_",
                    "LIVE_LAST_MILE_SUB_ROUTABLE_DUST_REFUSED_7227_",
                    "LIVE_SIZING_WALLET_PROXY_WAS_PAPER_CASH_7226_",
                    // V5.0.7264 — which stale-reset reason and at what open count.
                    "EXIT_COORDINATOR_STALE_RESET_REASON_",
                    "EXIT_COORDINATOR_OPEN_POSITIONS_AT_STALE_",
                    // V5.0.7265 — per lane: cost-vs-edge refusals at maturity and
                    // immature-evidence proceeds, so a lane still refused after
                    // eight closes is named rather than folded into one total.
                    "COST_EXCEEDS_EDGE_REFUSED_7162_",
                    "COST_EDGE_ZERO_IMMATURE_EVIDENCE_PROCEEDS_7265_",
                    // V5.0.7265 — which lane the (now per-lane) fan-out cap still hits.
                    "FDG_SUPPRESSED_FANOUT_CAP_7232_",
                    // V5.0.7267 — which lanes earned an expansion through a drawdown.
                    "ANTI_REWARD_HACK_LANE_EARNED_ALLOW_7267_",
                    // V5.0.7270 — why moonshot admission declined a fresh launch, what it
                    // admitted from, and which lanes declined a pegged instrument.
                    "MOONSHOT_FRESH_DECLINED_7044_",
                    "MOONSHOT_FRESH_ADMIT_7044_",
                    "PEGGED_ASSET_LANE_SKIPPED_7270_",
                    "TRADE_AUTHORIZE_ENTERED_7003_",
                    "LIVE_BUY_ABORTED|",
                    "LANE_ENTRY_RECOVERY_ABOVE_PROBATION_UNDER_HOLD_7214",
                )
                pinnedFamilies7214.forEach { pfx7214 ->
                    val fam7214 = labelsWithPrefix7156(pfx7214)
                    if (fam7214.isEmpty()) {
                        sb.append("  ").append(pfx7214).append("* : none\n")
                    } else {
                        sb.append("  ").append(pfx7214).append("*\n")
                        fam7214.entries.sortedByDescending { it.value }.take(24).forEach { e7214 ->
                            sb.append("      ").append(e7214.key.removePrefix(pfx7214).ifBlank { "(exact)" }.padEnd(46))
                                .append(e7214.value).append("\n")
                        }
                    }
                }
                // §3 — the pre-quote invariant, stated as arithmetic rather than
                // left to the operator to reconstruct from four sections.
                // Directive: EXEC_GATE_ALLOW == QUOTE_REQUESTED + EXPLICIT_PREQUOTE_REJECT.
                // 5.0.7212 read allow=34, quoteReq=0, and one undifferentiated
                // LIVE_BUY_ABORTED bucket of 69 — so the 34 were unaccounted and
                // the 69 unexplained. Both sides are now itemised above.
                val gateAllow7214 = labelValue7214("EXEC_GATE_ALLOW")
                val abortTotal7214 = labelsWithPrefix7156("LIVE_BUY_ABORTED|").values.sum()
                sb.append("  PRE-QUOTE INVARIANT: execGateAllow=").append(gateAllow7214)
                    .append(" abortsWithNamedReason=").append(abortTotal7214)
                    .append(" abortsTotal=").append(labelValue7214("LIVE_BUY_ABORTED"))
                    .append("\n")
                if (labelValue7214("LIVE_BUY_ABORTED") > abortTotal7214) {
                    labelInc("LIVE_BUY_ABORTED_REASON_UNATTRIBUTED_7214")
                    sb.append("     ⚠️  ").append(labelValue7214("LIVE_BUY_ABORTED") - abortTotal7214)
                        .append(" abort(s) carried no reason token — a terminal that cannot say why.\n")
                }
                // §3 — the recovery machine that decides whether a live buy may
                // exist at all, which had no status line anywhere until 7214.
                sb.append("  Governor recovery (§6388): ")
                    .append(com.lifecyclebot.engine.truth.GovernorRecovery6388.statusLine()).append("\n")
                // ── V5.0.7215 — the paper book that runs alongside live, and
                // the guard that decides which route a request may take.
                //
                // Operator directive #4 and acceptance test J ("run >=20 clean
                // paper closes before judging strategy quality") were both
                // unanswerable from this report: the PAPER execution block
                // describes the normal paper route, which is deliberately hard-
                // blocked while the runtime is LIVE, and the shadow book that
                // actually runs in its place appeared nowhere. Its five route
                // counters existed and were read only by the JSON forensic
                // exporter and InvariantGuardian — never by the report the
                // operator reads.
                sb.append("  Shadow paper book (§7215):  ")
                    .append(com.lifecyclebot.engine.truth.ShadowBookTelemetry7215.statusLine7215())
                    .append("\n")
                sb.append("  Execution route guard:      ")
                    .append("paperAllowed=").append(com.lifecyclebot.engine.ExecutionRouteGuard.paperAllowedCount())
                    .append(" paperBlockedInLive=").append(com.lifecyclebot.engine.ExecutionRouteGuard.paperBlockedInLiveCount())
                    .append(" shadowAllowed=").append(com.lifecyclebot.engine.ExecutionRouteGuard.shadowAllowedCount())
                    .append(" liveAllowed=").append(com.lifecyclebot.engine.ExecutionRouteGuard.liveAllowedCount())
                    .append(" liveBlocked=").append(com.lifecyclebot.engine.ExecutionRouteGuard.liveBlockedCount())
                    .append("\n")
                sb.append("     read=paperBlockedInLive is BY DESIGN (no paper fill may touch the live ledger);\n")
                sb.append("          the shadow book is where paper evidence accrues while live. Acceptance J\n")
                sb.append("          reads 'closes' above, and 'evictedUnclosed' is learning thrown away.\n")
            } catch (_: Throwable) {}
            // V5.0.6626 §RUNTIME_LOOP_UNCHOKE — coalescer + adaptive TTL status.
            try {
                sb.append("===== RUNTIME LOOP UNCHOKE (V5.0.6626) =====\n")
                sb.append("  §1 HOT_LABEL_COALESCER  ${com.lifecyclebot.engine.truth.HotLabelCoalescer6626.statusLine6626()}\n")
                sb.append("  §2 ADAPTIVE_TICKET_TTL  ${com.lifecyclebot.engine.truth.AdaptiveTicketTtl6626.statusLine6626()}\n")
            } catch (_: Throwable) {}
            // V5.0.6627 §CAUSAL_AUTHORITY_REPAIR — reap stale EXPRESS intents
            // (P0 handoff invariant), scan specialist causal counters for
            // impossible combinations, and surface open-position basis alarm
            // counts. All three are read-only reporting side effects on the
            // pipeline dump cadence; none touch execution authority.
            try {
                com.lifecyclebot.engine.truth.ExpressHandoffFunnel6625.reap6627()
                com.lifecyclebot.engine.truth.SpecialistCausalInvariants6627.scan6627()
                sb.append("===== CAUSAL AUTHORITY REPAIR (V5.0.6627) =====\n")
                sb.append("  §2 CAUSAL_INVARIANTS    ${com.lifecyclebot.engine.truth.SpecialistCausalInvariants6627.statusLine6627()}\n")
                sb.append("  §7 OPEN_BASIS_INVARIANT ${com.lifecyclebot.engine.truth.OpenPositionBasisInvariant6627.statusLine6627()}\n")
            } catch (_: Throwable) {}
            // V5.0.6629 §HERO_SNAPSHOT_SINGLE_AUTHORITY + §SPECIALIST_ARBITER
            // — surface per-surface hero reads, journal/ledger divergence
            // counter, and specialist proposal contest outcome so the
            // operator can grep both from one place.
            try {
                sb.append("===== CAUSAL AUTHORITY REPAIR (V5.0.6629) =====\n")
                // V5.0.7045 — this line used to print PaperEconomicSnapshot6629,
                // which has no callers anywhere in the app. It therefore read
                // "reads=0" forever, and the 7040 report cited that zero as
                // proof the hero was not consuming canonical authority. It was
                // not: the hero was reading UnifiedAccountSnapshot6635, which
                // was handing back a retained stale snapshot. A status line that
                // names a dead module is the same defect as a counter that
                // reports a refusal which never happened — it sends the reader
                // at the wrong subsystem. It now reports the authority the hero
                // actually renders from.
                sb.append("  §6 HERO_ACCOUNT_7045    ${com.lifecyclebot.engine.truth.HeroAccountSnapshot7045.statusLine7045()}\n")
                sb.append("  §6 HERO_SNAPSHOT_6629   ${com.lifecyclebot.engine.truth.PaperEconomicSnapshot6629.statusLine6629()} (facade; no callers)\n")
                sb.append("  §8 SPECIALIST_ARBITER   ${com.lifecyclebot.engine.truth.SpecialistProposalArbiter6629.statusLine6629()}\n")
                sb.append("===== CRITICAL AUTHORITY RECOVERY (V5.0.6630) =====\n")
                sb.append("  §C LEGACY_REPLAY_ISOL   ${com.lifecyclebot.engine.truth.LegacyReplayIsolation6630.statusLine6630()}\n")
            } catch (_: Throwable) {}
        } catch (_: Throwable) {}

        // ── V5.0.6428 §AP — CORRECTNESS GUARDS status ───────────────
        // Operator (V5.0.6424 spec §AI/§AP): background runtime,
        // ledger invariants, paper/live isolation must be surfaced in
        // every pipeline dump. This is a partial answer — surfaces the
        // by-construction correctness guards that landed in V5.0.6427.
        try {
            sb.append("===== CORRECTNESS GUARDS (V5.0.6427+) [CANONICAL CURRENT SNAPSHOTS] =====\n")
            // V5.0.6588 §P0-12 — ONE CANONICAL POSITION COUNT.
            // Operator forensic (6580): §H showed 18, §6454 showed 61, §6459
            // showed 0, older sell boundary showed 61 — four different numbers
            // for 'positions' because each sub-ledger surfaced its own view of
            // the same underlying store. Add an unambiguous header line that
            // pulls the authoritative live-open count from
            // CanonicalPositionAuthority6441 (the single-source-of-truth
            // registry) and explicitly labels the sub-ledger status lines
            // below as internal-invariant snapshots, not competing counts.
            try {
                val liveOpen6588 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
                    .openPositions().count { it.mode.equals("live", ignoreCase = true) }
                sb.append("  ✅ AUTHORITATIVE LIVE-OPEN POSITIONS: $liveOpen6588 " +
                    "(source: CanonicalPositionAuthority6441.openPositions())\n")
                sb.append("     NOTE — the sub-ledger status lines below (§H, §6454, §6459)\n")
                sb.append("     are internal-invariant snapshots (per-guard views of the same\n")
                sb.append("     underlying store); they are NOT competing authorities.\n")
            } catch (_: Throwable) {}
            sb.append("  Position state ledger (§H):   ").append(
                com.lifecyclebot.engine.truth.PositionStateLedger6427.statusLine()
            ).append("\n")
            sb.append("  Sell qty boundary (§I):       ").append(
                com.lifecyclebot.engine.truth.SellQtyBoundaryClamp6427.statusLine()
            ).append("\n")
            sb.append("  Lane attribution (§K,§L):     ").append(
                com.lifecyclebot.engine.truth.LaneAttributionLedger6427.statusLine()
            ).append("\n")
            sb.append("  Runner ledger healthy:        ").append(
                com.lifecyclebot.engine.truth.RunnerAutoCompound6422.isLedgerHealthy()
            ).append("\n")
            // V5.0.6430 — additional guards.
            sb.append("  Scanner dedup (§F):           ").append(
                com.lifecyclebot.engine.truth.CandidateAccumulator6430.statusLine()
            ).append("\n")
            sb.append("  Paper account ledger (§N):    ").append(
                com.lifecyclebot.engine.truth.PaperCapitalAuthority6577.statusLineFromLedger6604()
            ).append("\n")
            sb.append("  Stranded basis (§8924):       ").append(
                try { com.lifecyclebot.engine.truth.PaperAccountLedger6430.strandedLine8924() } catch (_: Throwable) { "stranded8924[read failed]" }
            ).append("\n")
            val paperLedgerErr = com.lifecyclebot.engine.truth.PaperAccountLedger6430.assertInvariant()
            sb.append("  Paper capital conservation:   ").append(
                if (paperLedgerErr == null) "✅ OK" else "🛑 $paperLedgerErr"
            ).append("\n")
            // V5.0.6550c — GROWTH COMPOUND RING scoreboard. Read-only
            // projection over PaperEquityCalculator6467 that shows the
            // live compounding progress from $50 → $1M so operator can
            // watch every milestone illuminate.
            sb.append("  Growth ring (§6550c):         ").append(
                com.lifecyclebot.engine.truth.GrowthCompoundRing6550.statusLine()
            ).append("\n")
            sb.append("  Reconciler watchdog (§Q):     ").append(
                com.lifecyclebot.engine.truth.ReconcilerWatchdog6430.statusLine()
            ).append("\n")
            sb.append("  Forensic envelope (§AJ):      runId=").append(
                com.lifecyclebot.engine.truth.ForensicEventEnvelope6430.runId()
            ).append(" epoch=").append(
                com.lifecyclebot.engine.truth.ForensicEventEnvelope6430.ledgerEpoch()
            ).append("\n")
            // V5.0.6431 — independent reconciler scheduler + live pipeline trace.
            sb.append("  Independent reconciler (§K):  ").append(
                com.lifecyclebot.engine.truth.IndependentReconcilerScheduler6431.statusLine()
            ).append("\n")
            // V5.0.6433 — pipeline-choke throttles.
            sb.append("  Watchlist rebalance (§6433):  ").append(
                com.lifecyclebot.engine.truth.WatchlistRebalanceThrottle6433.statusLine()
            ).append("\n")
            sb.append("  Token map single-flight:      ").append(
                com.lifecyclebot.engine.truth.TokenMapSingleFlight6433.statusLine()
            ).append("\n")
            // V5.0.6437 — slow cycle diagnostic + pre-supervisor learning budget guard + idempotency store.
            sb.append("  Slow cycle diag (§6437):      ").append(
                com.lifecyclebot.engine.truth.SlowCycleDiagnostic6437.statusLine()
            ).append("\n")
            sb.append("  Pre-supervisor budget (§6437):").append(
                com.lifecyclebot.engine.truth.PreSupervisorBudgetGuard6437.statusLine()
            ).append("\n")
            sb.append("  Idempotency store (§6437):    ").append(
                com.lifecyclebot.engine.truth.IdempotencyKeyStore6437.statusLine()
            ).append("\n")
            // V5.0.7221 — the growth mandate against the risk floors, in one line,
            // read directly off the creed's constants. Operator: "the daily 2x to
            // 5x wallet growth targets." The creed said 5%; nothing consumed it
            // either way. This is the report line that says both facts.
            try {
                val c7221 = com.lifecyclebot.engine.truth.CapitalPreservationCreed6439
                // V5.0.7223 — unit is multiple-of-day-start as a percent: 200% = 2x,
                // 500% = 5x. The "(Nx)" is derived from the constant, not typed.
                sb.append("  Growth mandate (§7223):       ")
                    .append("dailyFloor=").append("%.0f".format(c7221.DAILY_COMPOUNDING_TARGET_PCT)).append("%(")
                    .append("%.0f".format(c7221.DAILY_TARGET_MULTIPLE_7223)).append("x)")
                    .append(" dailyStretch=").append("%.0f".format(c7221.DAILY_COMPOUNDING_STRETCH_PCT_7221)).append("%(")
                    .append("%.0f".format(c7221.DAILY_STRETCH_MULTIPLE_7223)).append("x)")
                    .append(" weekly=").append("%.0f".format(c7221.WEEKLY_COMPOUNDING_TARGET_PCT)).append("%(128x)")
                    .append(" unit=multipleOfDayStart")
                    .append(" | wasPre7221=").append("%.0f".format(c7221.LEGACY_DAILY_TARGET_PCT_PRE_7221)).append("%/")
                    .append("%.0f".format(c7221.LEGACY_WEEKLY_TARGET_PCT_PRE_7221)).append("%")
                    .append(" | wiredToSizing=false wiredToRewardShaping=false consumers=report_only")
                    .append("\n")
                sb.append("     read: no sizer, ladder or learner reads the daily growth target. Wiring 2x/day into\n")
                sb.append("           sizing is an operator decision, not a side effect of correcting the constant.\n")
            } catch (_: Throwable) {}
            // V5.0.6439 — capital preservation + reward alignment + fee observability.
            sb.append("  Capital creed (§6439):        ").append(
                com.lifecyclebot.engine.truth.CapitalPreservationCreed6439.statusLine()
            ).append("\n")
            sb.append("  Losing streak reflex (§6439): ").append(
                com.lifecyclebot.engine.truth.LosingStreakReflex6439.statusLine()
            ).append("\n")
            sb.append("  Growth reward shaper (§6439): ").append(
                com.lifecyclebot.engine.truth.GrowthAlignedRewardShaper6439.statusLine()
            ).append("\n")
            sb.append("  Anti-reward-hack (§6439):     ").append(
                com.lifecyclebot.engine.truth.AntiRewardHackingGuard6439.statusLine()
            ).append("\n")
            sb.append("  Fee accrual (§6439):          ").append(
                com.lifecyclebot.engine.truth.FeeAccrualObservability6439.statusLine()
            ).append("\n")
            sb.append("  Paper↔live parity (§6439):    ").append(
                com.lifecyclebot.engine.truth.PaperLiveParityCreed6439
                    .also { try { it.verify6988() } catch (_: Throwable) {} }
                    .statusLine()
            ).append("\n")
            sb.append("  Live education (§7776):       ").append(
                try { com.lifecyclebot.engine.truth.LiveEducationAudit7776.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Learning reset (§7781):       ").append(
                try { com.lifecyclebot.engine.truth.LearningResetSweep7781.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append(" livePause=").append(
                try { com.lifecyclebot.engine.LivePauseButton.tag() } catch (_: Throwable) { "?" }
            ).append(" disciplineSizeDown=").append(
                listOf("DISCIPLINE_PAUSE_GLOBAL", "DISCIPLINE_LANE_TIMEOUT", "DISCIPLINE_PAUSE_AND_LANE_TIMEOUT")
                    .sumOf { try { labelCountSnapshot("DISCIPLINE_SIZE_DOWN_7781_$it") } catch (_: Throwable) { 0L } }
            ).append("\n")
            // V5.0.6440 — learner reward bridge + runner ladder + runtime alive.
            sb.append("  Learner reward bridge (§6440):").append(
                com.lifecyclebot.engine.truth.LearnerRewardBridge6440.statusLine()
            ).append("\n")
            sb.append("  Runner compounding (§6440):   ").append(
                com.lifecyclebot.engine.truth.RunnerCompoundingLadder6440.statusLine()
            ).append("\n")
            sb.append("  Trading runtime (§6440):      ").append(
                com.lifecyclebot.engine.truth.TradingRuntimeHealthWatchdog6440.statusLine()
            ).append("\n")
            // V5.0.6441 §1-§12 source-first correctness authorities.
            sb.append("  Canonical positions (§6441):  ").append(
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.statusLine()
            ).append("\n")
            sb.append("  Order size resolver (§6441):  ").append(
                com.lifecyclebot.engine.truth.OrderSizeResolver6441.statusLine()
            ).append("\n")
            // V5.0.7697 — fewer, larger, higher-conviction live entries: slots,
            // share and the two refusal counts, next to the resolver they shape.
            try {
                sb.append("  Concentration doctrine (§7697):").append(
                    com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.statusLine()
                ).append("\n")
            } catch (_: Throwable) {}
            // V5.0.7807 — the one live size authority: opens, per-reason passes, equity peak.
            try {
                sb.append("  ").append(com.lifecyclebot.engine.truth.LiveRiskPolicy7807.statusLine()).append("\n")
            } catch (_: Throwable) {}
            // V5.0.7706 — wallet holdings with no receipt, adopted at mark.
            try {
                sb.append("  Wallet adoption (§7706):      ").append(
                    com.lifecyclebot.engine.LiveCanonicalRecovery6686.adoptionStatus7706()
                ).append("\n")
            } catch (_: Throwable) {}
            // V5.0.7718 — the hard rule, measured (moved out of dumpText by 7819, see botBuyCoverageSection7819).
            try { sb.append(botBuyCoverageSection7819()) } catch (_: Throwable) {}
            // V5.0.7715 — the Field Manual's plan-card verdicts, risk caps and exit classes.
            try {
                sb.append("  Field manual (§7715):         ").append(
                    com.lifecyclebot.engine.truth.FieldManual7715.statusLine()
                ).append("\n")
            } catch (_: Throwable) {}
            // V5.0.6909 — learned admission now has a caller, and conviction
            // now reaches the sizing floor. Both are surfaced so the next
            // snapshot can be read against the 6908 diagnosis directly:
            // assembled>0 proves the authority is reachable at all (it had
            // zero callers), and hits>0 proves conviction is reaching the
            // resolver rather than defaulting to unknown.
            sb.append("  Learned admission (§6909):    ").append(
                com.lifecyclebot.engine.truth.LearnedAdmissionInputs6909.statusLine()
            ).append("\n")
            sb.append("  Expert trader core (§7813):   ").append(
                try { com.lifecyclebot.engine.ExpertTraderKnowledge7813.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Entry conviction (§6909):     ").append(
                com.lifecyclebot.engine.truth.EntryConvictionRegistry6909.statusLine()
            ).append("\n")
            // V5.0.6915 — the predictive oracle. Read this FIRST when asking
            // "is the bot trading on evidence or guessing": evals>0 means the
            // stack is consulted before capital commits, cellEvidence/
            // laneEvidence show which level of the hierarchy is carrying the
            // estimate, and noEvidence counts genuine cold starts.
            sb.append("  Predictive oracle (§6915):    ").append(
                com.lifecyclebot.engine.truth.PredictiveEntryOracle6915.statusLine()
            ).append(
                // V5.0.7120 — how many verdicts this oracle was NOT allowed to
                // act on because 7102 had it flagged DEGENERATE. Without this
                // the demotion is invisible: the §6915 counters keep printing
                // the raw collapse (deliberately — see the ordering note in
                // PredictiveEntryOracle6915), so the only way to tell a demoted
                // oracle from an ignored one is to count the suppressions.
                try {
                    val d7120 = com.lifecyclebot.engine.truth.PredictiveEntryOracle6915
                        .degenerateDemotions7120()
                    if (d7120 > 0L) " failedOpenNeutral7120=$d7120" else ""
                } catch (_: Throwable) { "" }
            ).append("\n")
            // V5.0.7102 — the line above is where "evals=894 admit=0" was
            // reported on 5.0.7088 and correctly ignored, because a ratio in a
            // status line is not a fault until somebody computes it. This line
            // computes it. DEGENERATE means a learned authority has collapsed
            // onto one verdict over a large sample and is no longer
            // discriminating — a fault about the LEARNER, not about the market.
            // V5.0.7263 — does the oracle's yes-pile beat its no-pile on real
            // closes? Until this reads tier=PROVEN the verdict word gates
            // nothing; the operator can watch the bar being earned here.
            // V5.0.7270 — pegged instruments the lanes declined this session.
            sb.append("  Pegged assets declined (§7270):").append(
                try { com.lifecyclebot.engine.truth.PeggedAssetGuard7270.skippedCount().toString() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            // V5.0.7266 — the per-lane fluid entry floor against 7243's fixed 30/55.
            sb.append("  Canonical entry floor (§7266):").append(
                try { com.lifecyclebot.engine.truth.CanonicalEntryFloor7266.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Oracle edge proof (§7263):    ").append(
                try { com.lifecyclebot.engine.truth.OracleEdgeProof7263.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("     read: ADVISORY = the oracle's numbers feed the evidence branches but its verdict cannot refuse a trade;\n")
            sb.append("           PROVEN = live is ADMIT-or-nothing. It demotes itself if the edge stops holding.\n")
            sb.append("  Lane shadow proof (§7307):    ").append(
                try { com.lifecyclebot.engine.truth.LaneShadowProof7307.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Signal source proof (§7291):  ").append(
                try { com.lifecyclebot.engine.truth.SignalSourceProof7291.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Forward labels (§7731):       ").append(
                try { com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Fresh launch setups (§7737):  ").append(
                try { com.lifecyclebot.engine.truth.FreshLaunchSelector7737.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Exit regret (§7752):          ").append(
                try { com.lifecyclebot.engine.truth.ExitRegret7752.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Cortex (§7885):               ").append(
                try { com.lifecyclebot.engine.cortex.Cortex7885.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Chart reader (§7950):        ").append(
                try { com.lifecyclebot.engine.chart.ChartReader7950.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Spike capture (§7943):       ").append(
                try { SpikeCapture7943.diagLines7955() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Cross-asset Cortex (§7931):  ").append(
                try { com.lifecyclebot.engine.cortex.CrossAssetCortex7931.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Rent reclaim (§7927):        ").append(
                try { RentReclaimer7927.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Cortex Phase 0 (§7884):       ").append(
                try { com.lifecyclebot.engine.truth.CortexPhase0Status7884.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Trade shape (§7883):          ").append(
                try { com.lifecyclebot.engine.truth.TradeShapeLearner7883.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Trade plans (§7739):          ").append(
                try { com.lifecyclebot.engine.truth.TradePlan7739.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Council (§7740):              ").append(
                try { com.lifecyclebot.engine.truth.Council7740.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Cell proof ladder (§7731):    ").append(
                try { com.lifecyclebot.engine.truth.CellProofLadder7731.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Market sweep (§7297):         ").append(
                try { com.lifecyclebot.engine.market.MarketSweep7297.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            // V5.0.7807 — the resident worker that owns the sweep (Field Manual L412).
            appendResidentDiscovery7830(sb, s)
            sb.append("  Opportunity intelligence (§7777): ").append(
                try { com.lifecyclebot.engine.market.MarketSweep7297.opportunityStatusLine7777() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Lane hunters (§7297):         ").append(
                try { com.lifecyclebot.engine.market.LaneHunter7297.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Learner degeneracy (§7102):   ").append(
                com.lifecyclebot.engine.truth.LearnedPolicyDegeneracyWatch7102.statusLine7102()
            ).append("\n")
            // V5.0.7104 — the evolution engine. The LLM Lab invents strategies
            // nobody wrote, proves them in a sandbox, and auto-promotes the
            // survivors into LabPromotedFeed, which Executor.doBuy and
            // MoonshotTraderAI read. It had NO line in this report at all, so it
            // could be inventing nothing for want of an LLM provider and every
            // snapshot would look normal. maxGen is the number that answers "is
            // it evolving": gen 1 is the three seeded genesis strategies, and a
            // maxGen stuck at 1 means the population is only being selected
            // from, never extended.
            sb.append("  LLM Lab evolution (§7104):    ").append(
                com.lifecyclebot.engine.lab.LlmLabEngine.statusLine7104()
            ).append("\n")
            // V5.0.7106 — what the LLM is authorised to spend of REAL money.
            // liveBarCleared is the number that matters: promoted strategies
            // that have also cleared the higher live bar and are inside their
            // rolling 24h exposure cap. A promoted strategy that has not
            // cleared it still trades — its nudge is simply not applied.
            sb.append("  Lab live authority (§7106):   ").append(
                com.lifecyclebot.engine.lab.LabPromotedFeed.liveAuthorityStatusLine7106()
            ).append("\n")
            // V5.0.6916 — keyless OHLCV. barsDelivered is the single number
            // that says whether the chart/pattern layer is fed at all: every
            // pattern engine needs 3-5 bars and every OHLCV path in the app
            // used to run through the dead Birdeye key. rowsRejected>0 with
            // barsDelivered=0 means the endpoint shape is wrong (it could not
            // be probed from the build host); served=0 with fetches>0 means
            // the host or path is failing and will show in API health.
            sb.append("  Keyless OHLCV (§6916):        ").append(
                com.lifecyclebot.network.SolanaOhlcvFeed6916.statusLine()
            ).append("\n")
            sb.append("  Same-mint dedup (§6441):      ").append(
                com.lifecyclebot.engine.truth.SameMintDedupAuthority6441.statusLine()
            ).append("\n")
            sb.append("  Reward purity gate (§6441):   ").append(
                com.lifecyclebot.engine.truth.RewardPurityGate6441.statusLine()
            ).append("\n")
            sb.append("  Finalized ID reconcile (§7423): ").append(
                try { com.lifecyclebot.engine.truth.FinalizedLearningReconciler7423.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Mark trust (§7424): identityMismatch=").append(labelCountSnapshot("MARK_IDENTITY_MISMATCH"))
                .append(" unitMismatch=").append(labelCountSnapshot("MARK_UNIT_MISMATCH"))
                .append(" crossAssetRejected=").append(labelCountSnapshot("CROSS_ASSET_MARK_REJECTED"))
                .append(" verifiedRepairs=").append(labelCountSnapshot("MARK_REPAIR_VERIFIED"))
                .append(" unverifiedRepairs=").append(labelCountSnapshot("MARK_REPAIR_UNVERIFIED"))
                .append(" learningExcluded=").append(labelCountSnapshot("LEARNING_EXCLUDED_UNTRUSTED_MARK"))
                .append("\n")
            // V5.0.7032 — say out loud how much of the history the learners are
            // refusing and why. A quarantine nobody can see in the snapshot is
            // the same failure as the corruption it exists to contain.
            sb.append("  Contaminated cohort (§7032):  ").append(
                com.lifecyclebot.engine.truth.ContaminatedPartialQuarantine7032.statusLine()
            ).append("\n")
            // V5.0.7041 — three first readers for the intelligence circuit.
            // Read-only; see UnreadIntelligenceSurface7041.
            try {
                sb.append("\n").append(
                    com.lifecyclebot.engine.truth.UnreadIntelligenceSurface7041.report()
                ).append("\n")
            } catch (_: Throwable) {}
            sb.append("  Learner budget (§6441) [MAINTENANCE SLICES; reward queries use separate counter]: ").append(
                com.lifecyclebot.engine.truth.LearnerRuntimeBudgetGuard6441.statusLine()
            ).append("\n")
            sb.append("  Canonical reconciler (§6441): ").append(
                com.lifecyclebot.engine.truth.CanonicalReconciler6441.statusLine()
            ).append("\n")
            sb.append("  Root cause telemetry (§6441): ").append(
                com.lifecyclebot.engine.truth.RootCauseTelemetry6441.statusLine()
            ).append("\n")
            sb.append("  Startup invariant (§6441):    ").append(
                com.lifecyclebot.engine.truth.StartupInvariantGate6441.statusLine()
            ).append("\n")
            sb.append("  Acceptance audit (§6441):     ").append(
                com.lifecyclebot.engine.truth.AcceptanceInvariantAudit6441.statusLine()
            ).append("\n")
            // V5.0.6442 — Executor writer mirror + journal schema mirror.
            sb.append("  Executor mirror (§6442):      ").append(
                com.lifecyclebot.engine.truth.ExecutorCanonicalMirror6442.statusLine()
            ).append("\n")
            sb.append("  Forensic row mirror (§6442):  ").append(
                com.lifecyclebot.engine.truth.ForensicRowMirror6442.statusLine()
            ).append("\n")
            // V5.0.6444 — Sentience/Lab reward bridge + trader sizing bridge.
            sb.append("  Sentience reward bridge(§6444)").append(
                com.lifecyclebot.engine.truth.SentienceLabRewardBridge6444.statusLine()
            ).append("\n")
            sb.append("  Trader sizing bridge (§6444): ").append(
                com.lifecyclebot.engine.truth.TraderSizingBridge6444.statusLine()
            ).append("\n")
            sb.append("  Maintenance worker (§6448):   ").append(
                com.lifecyclebot.engine.truth.MaintenanceWorker6448.statusLine()
            ).append("\n")
            sb.append("  Integrity guards (§6449):     ").append(
                com.lifecyclebot.engine.truth.CanonicalIntegrityGuards6449.statusLine()
            ).append("\n")
            // V5.0.6450 — CAPITAL / EXIT / QUALITY REGRESSION REPAIR AUTHORITIES.
            // V5.0.6451 §WALLET_UI_SPLIT — dedicated 5-surface wallet block
            // right above the capital authority telemetry line so the
            // operator can never confuse CASH with EQUITY. Each surface is
            // shown on its own labeled line.
            try {
                val ws6451 = com.lifecyclebot.engine.truth.CanonicalCapitalAuthority6450.snapshot()
                // V5.0.7211 §THIS_BLOCK_NAMED_ITSELF_THE_WALLET_AND_MEANT_THE_PAPER_ACCOUNT.
                //
                // CanonicalCapitalAuthority6450 is the PAPER account authority
                // — its own header documents CASH as
                // PaperCapitalAuthority6577.cashSol and :127-137 is hardwired
                // to it with no live branch. Printed under the unqualified
                // heading "WALLET SURFACES", it told the operator this on a
                // LIVE session with four open live positions:
                //
                //   CASH 11.7530 · OPEN MARKET VALUE 0.0000 · EQUITY 11.7530
                //
                // Every figure correct for the idle paper account and every
                // one of them wrong as a statement about the live wallet,
                // which held ~0.30 SOL with 0.195 free. openMV=0.0000 beside
                // four open positions is the tell.
                //
                // The authority is not changed — it is the paper account and
                // it is right about the paper account. What was broken is a
                // report claiming to describe the wallet while describing
                // something else. It now names the account it is reading and,
                // in live mode, prints the live wallet beside it so the two
                // can never be read as one number again.
                val paperMode7211 = try {
                    com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()
                } catch (_: Throwable) { true }
                val acct7211 = if (paperMode7211) "PAPER ACCOUNT" else "PAPER ACCOUNT (mode=LIVE)"
                sb.append("\n===== WALLET SURFACES (§6451) — $acct7211 =====\n")
                if (!paperMode7211) {
                    val liveWallet7211 = try {
                        com.lifecyclebot.engine.BotService.status.walletSol
                    } catch (_: Throwable) { Double.NaN }
                    sb.append("  LIVE WALLET SOL:   ")
                        .append(if (liveWallet7211.isFinite()) "%.4f".format(liveWallet7211) else "unavailable")
                        .append(" SOL  (LIVE_WALLET_AUTHORITY_6686 — the figure live sizing uses)\n")
                    sb.append("  NOTE: the surfaces below are the PAPER account (§6450 reads\n")
                    sb.append("        PaperCapitalAuthority6577); they are NOT the live wallet.\n")
                }
                sb.append("  CASH:              ").append("%.4f".format(ws6451.cashSol)).append(" SOL\n")
                sb.append("  RESERVED:          ").append("%.4f".format(ws6451.reservedSol)).append(" SOL\n")
                sb.append("  OPEN MARKET VALUE: ").append("%.4f".format(ws6451.openMarketValueSol)).append(" SOL\n")
                sb.append("  UNREALIZED PNL:    ").append("%.4f".format(ws6451.unrealizedPnlSol)).append(" SOL\n")
                sb.append("  REALIZED PNL:      ").append("%.4f".format(ws6451.realizedPnlSol)).append(" SOL\n")
                sb.append("  FEES:              ").append("%.4f".format(ws6451.feesSol)).append(" SOL\n")
                sb.append("  TOTAL EQUITY:      ").append("%.4f".format(ws6451.totalEquitySol)).append(" SOL\n")
                sb.append("  CONSERVATION Δ:    ").append("%.6f".format(ws6451.conservationDeltaSol)).append(" SOL\n\n")
            } catch (_: Throwable) {}
            sb.append("  Capital authority (§6450):    ").append(
                com.lifecyclebot.engine.truth.CanonicalCapitalAuthority6450.statusLine()
            ).append("\n")
            sb.append("  Terminal latch (§6450):       ").append(
                com.lifecyclebot.engine.truth.TerminalCloseIdempotencyLatch6450.statusLine()
            ).append("\n")
            sb.append("  Exit scheduler (§6450):       ").append(
                com.lifecyclebot.engine.truth.ProtectiveExitScheduler6450.statusLine()
            ).append("\n")
            // V5.0.7213 §WHAT_IS_HELD_VS_WHAT_IS_PROTECTED.
            //
            // The 7212 snapshot read `hb=118369ms starvations=213` next to a
            // risk clock at `running=true ticks=280 cbFail=0`, and the operator
            // reasonably read that as a starved scheduler. It was not: the exit
            // engine's open set was EMPTY, so the clock had nobody to evaluate
            // and the heartbeat — stamped only from inside evaluate() — simply
            // aged. 7213 separates those two clocks, but separating them is
            // only half an answer. The question that actually matters with real
            // money on the table is whether anything is HELD that the exit
            // engine cannot see, and no line in this report answered it.
            //
            // Exit scope is `openPositions()` = lifecycle OPEN or
            // PARTIALLY_CLOSED with remaining quantity > 0 (6441:833). A
            // QUARANTINED row is therefore outside exit scope by construction
            // while still being inventory, and an OPEN row drained to zero
            // quantity is counted by the UI's lifecycle view but is invisible
            // here. Both gaps are printed rather than inferred, because
            // `exitScope=0` beside a screen full of positions is the shape of
            // the operator's "displaying dead frozen tokens ... trading like
            // utter shit or not at fucking all", and it must never again be
            // reported only as a scheduler heartbeat.
            appendExitCoverage7809(sb)
            // V5.0.7264 — how long the full exit sweep actually takes. Five
            // sweeps in seventeen minutes on 7263; eight prior repairs argued
            // about liveness without this number.
            sb.append("  Exit sweep timing (§7264):    ").append(
                try { com.lifecyclebot.engine.truth.ExitSweepTiming7264.statusLine() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            // V5.0.7225 — the mark-freshness chain on one line, so the next
            // snapshot can say whether the 30s top-up now reaches a provider.
            // On 7219: riskClockStale=7135 of posEvals=10125 against
            // ttlSkipped=14044. Proof of the fix is advanced rising while
            // falseSuccessAvoided and riskClockStale fall toward zero.
            try {
                val stale7225 = labelValue7214("RISK_CLOCK_BLOCKED_7001_MARK_STALE")
                val noMark7225 = labelValue7214("RISK_CLOCK_BLOCKED_7001_NO_MARK")
                val advanced7225 = labelValue7214("EXIT_MARK_REFRESH_ADVANCED_7225")
                val falseOk7225 = labelValue7214("EXIT_MARK_REFRESH_FALSE_SUCCESS_AVOIDED_7225")
                val noProv7225 = labelValue7214("EXIT_MARK_REFRESH_NO_PROVIDER_7225")
                val byProvider7225 = labelsWithPrefix7156("EXIT_FALLBACK_MARK_STAMPED_7175_")
                    .entries.sortedByDescending { it.value }
                    .joinToString(",") { it.key.removePrefix("EXIT_FALLBACK_MARK_STAMPED_7175_") + "=" + it.value }
                append8094(sb)
                sb.append("  Mark freshness (§7225):       ")
                    .append("riskClockStale=").append(stale7225)
                    .append(" riskClockNoMark=").append(noMark7225)
                    .append(" topUpPreExpiry=").append(labelValue7214("MARK_TOPUP_PRE_EXPIRY_7204"))
                    .append(" ttlSkipped=").append(labelValue7214("MARK_REFRESH_TTL_SKIPPED_6594"))
                    .append(" queued=").append(labelValue7214("CANONICAL_EXIT_MARK_REFRESH_QUEUED_6513"))
                    .append(" | advanced=").append(advanced7225)
                    .append(" falseSuccessAvoided=").append(falseOk7225)
                    .append(" noProvider=").append(noProv7225)
                    .append(" byProvider=[").append(byProvider7225.ifBlank { "none" }).append("]")
                    .append("\n")
                if (falseOk7225 > advanced7225 && falseOk7225 >= 20L) {
                    sb.append("     ⚠️  refresh attempts often return no newer observation; inspect provider results and cache age.\n")
                }
            } catch (_: Throwable) {}
            sb.append("  Post-learn offloader (§6450): ").append(
                com.lifecyclebot.engine.truth.PostLearningOffloader6450.statusLine()
            ).append("\n")
            sb.append("  Entry snapshot (§6450):       ").append(
                com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.statusLine()
            ).append("\n")
            sb.append("  Finalized bus (§6450):        ").append(
                com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.statusLine()
            ).append("\n")
            sb.append("  Class provenance (§6450):     ").append(
                com.lifecyclebot.engine.truth.ClassificationProvenanceGuard6450.statusLine()
            ).append("\n")
            sb.append("  Quality trace (§6450):        ").append(
                com.lifecyclebot.engine.truth.QualityIntakeTrace6450.statusLine()
            ).append("\n")
            sb.append("  Mint coordinator (§6450):     ").append(
                com.lifecyclebot.engine.truth.MintWorkCoordinator6450.statusLine()
            ).append("\n")
            sb.append("  Entry authority (§6450):      ").append(
                com.lifecyclebot.engine.truth.ExecutableEntryAuthority6450.statusLine()
            ).append("\n")
            sb.append("  Learning quarantine (§6450):  ").append(
                com.lifecyclebot.engine.truth.LearningQuarantine6450.statusLine()
            ).append("\n")
            sb.append("  Runner health gate (§6450):   ").append(
                com.lifecyclebot.engine.truth.RunnerLedgerHealthGate6450.statusLine()
            ).append("\n")
            sb.append("  Quote freshness (§6452):      ").append(
                com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.statusLine()
            ).append("\n")
            // V5.0.6882 — MissingMarkExitVeto6835 can hold a protective exit
            // open indefinitely. Its counters existed but statusLine() had no
            // callers, so the operator could not see exit-veto pressure at all
            // while inventory climbed to 103 open positions. Rendered here next
            // to the exit scheduler so the two read together.
            sb.append("  Missing-mark exit veto (§6835):").append(
                com.lifecyclebot.engine.truth.MissingMarkExitVeto6835.statusLine()
            ).append("\n")
            // V5.0.7046 — 7017 shipped this status() with no callers, so the
            // reconciler's own view of how many marks it rebuilt was invisible
            // while MARK_BASIS_RECONCILED_7017 climbed to 5658 in one session.
            // Read it with TS_LAST_PRICE_REPAIRED_7046: a high repair rate means
            // the upstream tick is still arriving on the wrong basis, which is a
            // provider/unit defect, not a market condition.
            sb.append("  Mark basis reconciler (§7017): ").append(
                com.lifecyclebot.engine.truth.MarkBasisReconciler7017.status()
            ).append("\n")
            // V5.0.7059 — the single mark ladder. Read it two ways.
            //
            // `corrected` / `worstDivergence` size the INFLATION: every one is a
            // same-source tick that contradicted the market cap reported beside
            // it, which before this build was served to the ledger unexamined.
            // A worstDivergence in the hundreds is a provider unit defect.
            //
            // `carried_route` / `entry_flat` size what used to be REFUSED: each
            // is a position that would previously have gone unpriced, and every
            // protection on it unevaluated, for as long as the gap lasted.
            // V5.0.7069 — the identity, ahead of every band-based guard below
            // it. `identityBroken` counts observations where the reported price
            // contradicted mcap/storedSupply; `worstBreak` is the largest such
            // contradiction. A healthy feed shows identityHeld climbing and
            // identityBroken near zero. `supplyCaptured` should track the
            // number of distinct mints seen — if it stalls while observed
            // climbs, arrivals are not carrying both a price and a cap and the
            // identity cannot be evaluated for them.
            // V5.0.7075 — supply provenance. `resolved` is chain-confirmed
            // mints; `correctedInference` counts mints that were being priced
            // against a pre-7075 GUESS until chain state replaced it. Read
            // `resolved` against §7069's `unverifiable`: while resolution lags,
            // those marks are passing through unchecked and nothing economic
            // should be trusted on them.
            // V5.0.7088 — the parallel fan-out. Read `corroborated` against
            // `singleSource` and `contested`: a corroborated mark is one at
            // least two INDEPENDENT feeds agreed on, which is the only kind of
            // evidence that could have caught the $822M cap V5.0.7069 believed.
            // `quotesBySource` says which feeds are actually answering — on the
            // 5.0.7082 device dexscreener was at sr=0% and jupiter_quote at 20%,
            // so a fan-out carried by raydium/helius/pumpfun is the expected
            // shape, not a fault.
            sb.append("  Parallel marks    (§7088): ").append(
                com.lifecyclebot.network.ParallelMarkFanout7088.status()
            ).append("\n")
            // V5.0.7280 — what the PumpPortal socket is doing, and the last frame
            // it received that this parser has no type for.
            sb.append("  PumpPortal WS     (§7280): ").append(
                try { com.lifecyclebot.network.PumpFunWS.status7280() } catch (_: Throwable) { "unavailable" }
            ).append("\n")
            sb.append("  Pump lifecycle (§7420): capability=").append(
                try { com.lifecyclebot.network.PumpFunWS.lifecycleStreamCapable7420() } catch (_: Throwable) { false }
            ).append(" subscribedMints=").append(
                try { com.lifecyclebot.network.PumpFunWS.lifecycleSubscribedMints7420() } catch (_: Throwable) { 0 }
            ).append(" events=").append(
                try { com.lifecyclebot.network.PumpFunWS.lifecycleEvents7420() } catch (_: Throwable) { 0L }
            ).append(" subscriptionFailures=").append(
                try { com.lifecyclebot.network.PumpFunWS.lifecycleSubscriptionFailures7420() } catch (_: Throwable) { 0L }
            ).append("\n")
            // V5.0.7962 — the §7422 line and the expert-wallet line, built outside dumpText (method budget).
            sb.append(smartMoneyLines7962())
            sb.append("  On-chain supply   (§7075): ").append(
                com.lifecyclebot.engine.truth.OnChainSupplyAuthority7075.status()
            ).append(" ").append(try { com.lifecyclebot.network.HeliusSupplyBatch8533.statusLine() } catch (_: Throwable) { "" }).append("\n")
            sb.append("  Token metrics     (§7069): ").append(
                com.lifecyclebot.engine.truth.TokenMetricsAuthority7069.status()
            ).append("\n")
            // V5.0.7077 — the qualification gate. Read `armed` FIRST: while it
            // is false the gate is measuring only and `wouldHoldDisarmed` is
            // the number of opens it would have deferred, which is the honest
            // preview of what arming costs. Once armed, `opensDeferred` should
            // fall as `discovered` and §7075's `resolved` converge — a deferral
            // is a chain call that has not landed yet, not a rejected token.
            // `opensRefused` is the real signal: mints whose price and cap
            // contradict their own on-chain supply.
            sb.append("  Data legitimacy   (§7077): ").append(
                com.lifecyclebot.engine.truth.DataLegitimacyAuthority7077.status()
            ).append("\n")
            sb.append("  Mark resolution   (§7059): ").append(
                com.lifecyclebot.engine.truth.CanonicalMarkResolution7059.status()
            ).append("\n")
            // V5.0.7061 — directive §2. `rejected` is the count of sells whose
            // claimed SOL could not be reconstructed from their own quantity
            // and price; `worstRatio` names the size of the largest crossing
            // seen (≈113x means a USD figure booked as SOL). `unpriced` is the
            // remainder this check cannot speak to — terminal exits that carry
            // no exit price — and is the honest measure of its blind spot.
            sb.append("  Economic units    (§7061): ").append(
                com.lifecyclebot.engine.truth.EconomicUnitInvariant7061.status()
            ).append("\n")
            // V5.0.7062 — directive §5. worstOverstate is in PERCENTAGE POINTS:
            // how far the old add-the-fractions arithmetic had drifted from the
            // true share of the original position. fullExitFailed counts exits
            // labelled 100% that left real inventory behind.
            sb.append("  Partial ladder    (§7062): ").append(
                com.lifecyclebot.engine.truth.PartialLadderSemantics7062.status()
            ).append("\n")
            // V5.0.7064 — directive §9. While this epoch is open, every paper
            // number produced at or after it was decided against a book that
            // already held a dimensional error, and no realized figure from
            // this run may be trained on or quoted as performance. It is
            // cleared by §10's replay, not by time passing.
            try {
                val epoch7064 = com.lifecyclebot.engine.truth
                    .ContaminatedPartialQuarantine7032.firstCorruptAtMs7064
                if (epoch7064 > 0L) {
                    sb.append("  ⚠ CONTAMINATION EPOCH (§9): open since ")
                        .append(epoch7064)
                        .append(" — realized P&L after this instant is not trainable and not reportable\n")
                }
            } catch (_: Throwable) {}
            // V5.0.7051 — size the promotion leak BEFORE anything is shaped
            // against the cohort. leakWins is the count of runners the entering
            // lane was never credited with; while it is non-trivial, a "losses=9
            // wins=2" bucket is not the lane's real record.
            sb.append("  Entry cohort attrib (§7051):  ").append(
                com.lifecyclebot.engine.truth.EntryCohortAttribution7051.statusLine7051()
            ).append("\n")
            // V5.0.7054 — directive §7 acceptance metrics. Read together with
            // the 7051 line above: the calibration is deliberately at the top
            // of every suggested band until leakWins says how much of the
            // PROJECT_SNIPER cohort was mis-attributed by promotion.
            sb.append("  Sniper low-score shaper(§7054):").append(
                com.lifecyclebot.engine.truth.SniperLowScoreShaper7054.statusLine7054()
            ).append("\n")
            // V5.0.7055 — read against "Keyless OHLCV barsDelivered". While the
            // fetched feed delivers zero bars, these locally-binned candles are
            // the only thing letting a candidate reach hist.size >= 8/10/15.
            sb.append("  Local candle synth (§7055):   ").append(
                com.lifecyclebot.engine.truth.LocalCandleSynthesis7055.statusLine7055()
            ).append("\n")
            // V5.0.7056 — every refusal here is a partial that never reached
            // cash. Read against PAPER_LEDGER_VS_JOURNAL_DIVERGENCE_6502: these
            // two moving together is the acceptance test for the partial repair.
            sb.append("  Partial economics gate(§7056):").append(
                com.lifecyclebot.engine.truth.PaperPartialEconomicsGate7056.statusLine7056()
            ).append("\n")
            sb.append("  Reward bootstrap (§6453):     ").append(
                com.lifecyclebot.engine.truth.CanonicalRewardBootstrap6453.statusLine()
            ).append("\n")
            appendExitAudit9497(sb)
            sb.append("  Mint occupancy (§6459):       ").append(
                com.lifecyclebot.engine.truth.CanonicalMintOccupancyRegistry6464.statusLine()
            ).append("\n")
            sb.append("  Finalized fanout (§6459):     ").append(
                com.lifecyclebot.engine.truth.FinalizedFanoutParity6459.statusLine()
            ).append("\n")
            sb.append("  Lane identity (§6459):        ").append(
                com.lifecyclebot.engine.truth.LaneIdentityNormalizer6459.statusLine()
            ).append("\n")
            sb.append("  Reconciler cadence (§6459):   ").append(
                com.lifecyclebot.engine.truth.ReconcilerCadenceAuthority6459.statusLine()
            ).append("\n")
            sb.append("  Dust invariant (§6460):       ").append(
                com.lifecyclebot.engine.truth.PaperPositionDustInvariant6460.statusLine()
            ).append("\n")
            sb.append("  Root cause (§6460):           ").append(
                com.lifecyclebot.engine.truth.RootCauseClassifier6460.statusLine()
            ).append("\n")
            sb.append(com.lifecyclebot.engine.truth.LivePipelineTrace6431.render())
            try { sb.append("  ").append(com.lifecyclebot.engine.truth.EpisodeTrace8395.statusLine8395()).append('\n') } catch (_: Throwable) {}
            try { sb.append(com.lifecyclebot.engine.truth.EpisodeTrace8395.replayReport8395()) } catch (_: Throwable) {}
        } catch (_: Throwable) {}

        // ── ANR health (watchdog) ───────────────────────────────────
        sb.append("===== ANR / main-thread health (watchdog sampler) =====\n")
        sb.append("  ANR_HINTS (>${LONG_FRAME_THRESHOLD_MS}ms):           ${s.anrHints}\n")
        sb.append("  Watchdog samples taken:                ${s.anrSamplesTaken}\n")
        sb.append("  Max frame gap:                          ${s.maxFrameGapMs} ms\n")
        sb.append("  Total stall time accumulated:           ${s.totalFrameStallMs} ms\n")
        val stallPct = if (uptimeSec > 0) (s.totalFrameStallMs / (uptimeSec * 10.0)) else 0.0
        sb.append("  Stall % of uptime:                      ${"%.1f".format(stallPct)}%\n")
        sb.append("  Watcher installed:                      $anrInstalled\n")
        if (s.anrHints == 0) {
            sb.append("  Status: ✅ no long-frame events captured.\n")
        } else if (s.anrHints < 5) {
            sb.append("  Status: ⚠ minor — likely startup hiccup.\n")
        } else {
            sb.append("  Status: 🛑 sustained main-thread blocking. Inspect top blocking call sites below.\n")
        }
        sb.append('\n')

        // ── Top blocking call sites ─────────────────────────────────
        if (s.anrStackCounts.isNotEmpty()) {
            sb.append("===== ANR top blocking call sites (most frequent first) =====\n")
            s.anrStackCounts.entries.sortedByDescending { it.value }.take(20).forEach { (frame, count) ->
                sb.append("  [$count]  $frame\n")
            }
            sb.append('\n')
        }

        // ── V5.9.915 — Pre-freeze rolling main-thread sample ────────
        // Captured every watchdog tick (250ms). Newest first. When a
        // freeze fires, this shows the ~7.5s leading up to it — far
        // more useful than the single stack sampled at detection time.
        if (s.stackRing.isNotEmpty()) {
            sb.append("===== Pre-freeze rolling main-thread sample (last ${s.stackRing.size}, newest first) =====\n")
            for (smp in s.stackRing.asReversed()) {
                sb.append("  ").append(df.format(Date(smp.tsMs)))
                    .append("  gap=").append(smp.sinceLastAckMs.toString().padStart(5)).append("ms  ")
                    .append(smp.topFrame).append('\n')
            }
            sb.append('\n')
        }

        // ── Labelled counters ───────────────────────────────────────
        // V5.9.915 — LIFECYCLE/* and SNAP/* entries are pinned BEFORE the
        // top-40 by-count slice. The previous frequency-sorted-take(40)
        // pushed singleton lifecycle counters (BATTERY_OPT_CHECK=1,
        // LOOP_HEARTBEAT_ALARM=15, CYCLE_PHASE=63 etc.) below the cut
        // whenever a few hundred SCAN_CB / GATE_BLOCK entries flooded
        // labelCounts, so the dump never proved whether the latest
        // version's lifecycle hooks were actually firing on device.
        // Now all LIFECYCLE/* and SNAP/* counters are emitted FIRST in
        // sorted order, then the remaining counters fill up to 40 slots.
        if (s.labelCounts.isNotEmpty()) {
            sb.append("===== Labelled counters (lane / error / lock / etc.) =====\n")
            val all = s.labelCounts.entries.toList()
            val lifecycle = all.filter { it.key.startsWith("LIFECYCLE/") }
                .sortedByDescending { it.value }
            val snaps = all.filter { it.key.startsWith("SNAP/") }
                .sortedByDescending { it.value }
            val pinnedKeys = (lifecycle + snaps).map { it.key }.toSet()
            // Render pinned (lifecycle then snap) regardless of count rank.
            for (e in lifecycle) sb.append(line("${e.key}:", e.value)).append('\n')
            for (e in snaps) sb.append(line("${e.key}:", e.value)).append('\n')
            // Fill remaining slots up to 40 with the highest-count NON-pinned
            // entries so high-volume tags (TRADEJRNL_REC, BOT_LOOP_TICK, gate
            // tags) still appear when they out-rank lifecycle singletons.
            //
            // V5.0.7118 §THE_40_WAS_A_TOTAL_BUDGET_AND_THE_PINNED_ROWS_ATE_IT_ALL.
            //
            // This read `(40 - lifecycle.size - snaps.size).coerceAtLeast(0)`.
            // The intent (V5.9.915) was that pinned LIFECYCLE/SNAP rows render
            // first and the rest fill up to 40 slots — but the 40 was a TOTAL
            // budget with the pinned count subtracted from it, so the moment the
            // pinned list passed 40 the non-pinned budget went to zero and stayed
            // there. The operator's 5.0.7115 snapshot carries several hundred
            // LIFECYCLE/ rows, so remainingSlots was 0 and NOT ONE non-pinned
            // counter was rendered.
            //
            // labelInc() writes the BARE key — no LIFECYCLE/ prefix — and its own
            // doc says "Routes through labelCounts so the snapshot dump picks it
            // up automatically". It did not. Every counter emitted only through
            // labelInc(), with no matching ForensicLogger.lifecycle() of the same
            // name, has been invisible in every snapshot for many builds.
            //
            // What that cost, concretely: V5.0.7003 added
            // TRADE_AUTHORIZE_ENTERED_7003_<lane> for the express purpose of
            // settling whether TREASURY/CASHGEN/MANIPULATED/DIP_HUNTER were
            // blocked upstream of TradeAuthorizer.authorize() or whether the
            // funnel's record keying was lying. Its own comment says "This
            // counter settles it". It could never be read, so the question stayed
            // open from 6997 to 7117 and was re-investigated from scratch.
            //
            // The budget is now the non-pinned list's OWN, and the tail is
            // counted rather than dropped in silence — a suppressed row that
            // announces itself can be chased; one that vanishes cannot.
            val nonPinned7118 = all.asSequence()
                .filter { it.key !in pinnedKeys }
                .sortedByDescending { it.value }
                .toList()
            nonPinned7118.take(NON_PINNED_LABEL_BUDGET_7118)
                .forEach { sb.append(line("${it.key}:", it.value)).append('\n') }
            val hidden7118 = nonPinned7118.size - NON_PINNED_LABEL_BUDGET_7118
            if (hidden7118 > 0) {
                sb.append("  (+$hidden7118 more non-pinned counters above 0, not shown)\n")
            }
            sb.append('\n')
        }

        // ── Recent events ───────────────────────────────────────────
        // V5.9.916 — cap rendered events to last 80 even if ring holds more.
        // Operator V5.9.915 ANR forensics: setting 16KB TextView text every 2s
        // saturated the main thread (PipelineHealthActivity.renderSnapshotAsync
        // gap=604ms repeatedly). The ring still captures 150 for snapshot/copy
        // — we only truncate what gets rendered live every 2s.
        val renderEvents = s.recentEvents.takeLast(80)
        sb.append("===== Recent events (last ${renderEvents.size} of ${s.recentEvents.size}) =====\n")
        for (ev in renderEvents.asReversed()) {
            sb.append("  ${df.format(Date(ev.tsMs))}  ")
                .append(ev.tag.padEnd(28))
            if (ev.symbol.isNotEmpty()) sb.append(ev.symbol.padEnd(12)) else sb.append("            ")
            sb.append(ev.message).append('\n')
        }
        sb.append('\n')

        // V5.9.915 — operator-only strategy expectancy block. Read-only;
        // surfaces which tradingMode strategies are net-positive vs which
        // are bleeding, so the operator can decide what to retire without
        // dumping the journal CSV and pivoting it by hand. Empty when the
        // journal hasn't accumulated ≥5 trades per strategy yet.
        try {
            val strategyBlock = StrategyTelemetry.formatForPipelineDump()
            if (strategyBlock.isNotEmpty()) sb.append(strategyBlock)
            try { sb.append("  " + StrategyTruthLedger.auditLine() + "\n") } catch (_: Throwable) {}
            // V5.9.1273 — show the live lane-size damper state next to expectancy.
            try { sb.append("  " + LaneExpectancyDamper.statusLine() + "\n") } catch (_: Throwable) {}
            // V5.0.7429 — exact playbook attribution, not just lane averages.
            try {
                sb.append("  Exact strategy (§7429):    ")
                    .append(com.lifecyclebot.engine.truth.ExactStrategyPerformance7429.statusLine())
                    .append('\n')
            } catch (_: Throwable) {}
        } catch (_: Throwable) {
            // telemetry is non-essential; never let it break the dump
        }
        // V5.9.915 — Regime / LosingPattern / BrainConsensus telemetry.
        try { sb.append(RegimeDetector.formatForPipelineDump()) } catch (_: Throwable) {}
        try { sb.append(MathematicalEdgeEngine.formatForPipelineDump()) } catch (_: Throwable) {}
        try {
            val lp = LosingPatternMemory.formatForPipelineDump()
            if (lp.isNotEmpty()) sb.append(lp)
        } catch (_: Throwable) {}
        try {
            val bcg = BrainConsensusGate.formatForPipelineDump()
            val metaPolicyDump = try { com.lifecyclebot.engine.AutonomousMetaPolicy.formatForPipelineDump() } catch (_: Throwable) { "" }
            val fwdDump = try { com.lifecyclebot.engine.ForwardOutcomeModel.formatForPipelineDump() } catch (_: Throwable) { "" }
            val uphDump = try { com.lifecyclebot.engine.UnifiedPolicyHead.formatForPipelineDump() } catch (_: Throwable) { "" }
            val moeDump = try { com.lifecyclebot.v3.scoring.SpecialistMoEGate.formatForPipelineDump() } catch (_: Throwable) { "" }
            val hypoDump = try { com.lifecyclebot.engine.StrategyHypothesisEngine.formatForPipelineDump() } catch (_: Throwable) { "" }
            if (bcg.isNotEmpty()) sb.append(bcg)
            if (metaPolicyDump.isNotEmpty()) sb.append(metaPolicyDump)
            if (fwdDump.isNotEmpty()) sb.append(fwdDump)
            if (uphDump.isNotEmpty()) sb.append(uphDump)
            if (moeDump.isNotEmpty()) sb.append(moeDump)
            if (hypoDump.isNotEmpty()) sb.append(hypoDump)
            val laneTunerDump = try { com.lifecyclebot.engine.learning.LaneExitTuner.formatForPipelineDump() } catch (_: Throwable) { "" }
            if (laneTunerDump.isNotEmpty()) sb.append(laneTunerDump)
        } catch (_: Throwable) {}

        // ── PerformanceAnalytics block ─────────────────────────────
        // V5.9.997 — z PerformanceAnalytics revival (was 0-caller).
        // V5.0.3843 — now pulls last 1000 canonical closed journal rows via
        // TradeHistoryStore, not legacy TradeDatabase, so WR/lane analytics match
        // the Journal Summary and canonical totals in this same report.
        // Cached: only refresh the analytics block every 30s; stale diagnostic
        // output is fine and avoids hot-loop DB/report churn.
        try {
            val cached = perfAnalyticsCache
            val now = System.currentTimeMillis()
            val key7863 = "${RuntimeModeAuthority.isPaper()}|${com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.canonicalRevision7493()}"
            if (cached != null && key7863 == perfAnalyticsKey7863 && (now - perfAnalyticsCacheAt) < 30_000L) {
                sb.append(cached)
            } else {
                val perfTrades = canonicalPerformanceTrades()
                if (perfTrades.isNotEmpty()) {
                    val stats = com.lifecyclebot.engine.PerformanceAnalytics.analyze(perfTrades)
                    val block = buildString {
                        appendLine()
                        appendLine("===== STRATEGY-ELIGIBLE PERFORMANCE (current mode, last 1000 completed positions) =====")
                        append(com.lifecyclebot.engine.PerformanceAnalytics.formatSummary(stats))
                        appendLine()
                        try {
                            val liveMaturity = com.lifecyclebot.engine.LiveMaturityAuthority.snapshot()
                            val phaseTag = liveMaturity.phase
                            val floor = liveMaturity.doctrineFloorLabel
                            appendLine("===== WR COHORTS (strategy window and historical all-mode totals are separate) =====")
                            appendLine("  Phase:        $phaseTag  (live terminal closes=${liveMaturity.liveTerminalCloses}; lifetime closes=${liveMaturity.lifetimeCloses}; doctrine floor=$floor)")
                            appendLine("  Strategy WR:   ${"%.1f".format(stats.winRate)}%  (n=${stats.totalTrades} in window)")
                            // V5.0.7205 — print BOTH denominators side by side.
                            // Every WR above is counted per banked sell EVENT,
                            // which on 5.0.7204 read 66% against a per-POSITION
                            // 37% because the partial ladder subdivides winners
                            // and never losers. Neither number is wrong; quoting
                            // one of them as "the win rate" is. A banked partial
                            // stays a win in the per-row figures — this line just
                            // makes the two views impossible to confuse again.
                            try {
                                val lt7205 = com.lifecyclebot.engine.TradeHistoryStore.getLifetimeStats()
                                appendLine(
                                    "  Historical all-mode per-position: ${"%.1f".format(lt7205.terminalWinRate7205)}% " +
                                        "(${lt7205.terminalWins7205}W/${lt7205.terminalLosses7205}L/" +
                                        "${lt7205.terminalScratches7205}S over ${lt7205.terminalCloses7205} closes) " +
                                        "avgWin=${"%+.1f".format(lt7205.terminalAvgWinPct7205)}%",
                                )
                                appendLine(
                                    "  Historical all-mode per-sell-row: ${"%.1f".format(lt7205.winRate)}% " +
                                        "(${lt7205.totalWins}W/${lt7205.totalLosses}L/" +
                                        "${lt7205.totalScratches}S over ${lt7205.totalSells} banked rows) " +
                                        "avgWin=${"%+.1f".format(lt7205.avgWinPct)}%",
                                )
                                appendLine(
                                    "  Read: rows-minus-closes = partial rungs. " +
                                        "hasProvenEdge reads PER-POSITION (§7205); realised P&L keeps every partial.",
                                )
                            } catch (_: Throwable) {}
                            val onFloor = stats.winRate >= liveMaturity.wrFloorPct
                            appendLine("  Floor status: ${if (onFloor) "✅ within band" else "🔴 BELOW $phaseTag floor"}")
                            val byPhase = stats.winRateByPhase
                            val cntByPhase = stats.tradeCountByPhase
                            if (byPhase.isNotEmpty()) {
                                appendLine("  By lane (WR | n):")
                                byPhase.entries
                                    .filter { (cntByPhase[it.key] ?: 0) >= 5 }
                                    .sortedBy { it.value }
                                    .forEach { (lane, wr) ->
                                        val n = cntByPhase[lane] ?: 0
                                        val flag = if (wr < 20.0) " 🔴bleeder" else if (wr >= 50.0) " ✅" else ""
                                        appendLine("    ${lane.padEnd(14)} ${"%.1f".format(wr)}%  n=$n$flag")
                                    }
                            }
                            appendLine()
                        } catch (_: Throwable) { /* diagnostic only */ }
                    }
                    perfAnalyticsCache = block
                    perfAnalyticsCacheAt = now
                    perfAnalyticsKey7863 = key7863
                    sb.append(block)
                }
            }
        } catch (_: Throwable) { /* fail-open — diagnostic only */ }

        // ── Cheat-sheet ─────────────────────────────────────────────
        // V5.9.915 — expanded cheat-sheet with actionable context
        // V5.9.1048 — fix counter-key divergence reported in V5.9.1047
        // operator snapshot (EXEC_BUY=0 despite many actual BUYs in
        // journal log). The reader was looking for legacy `EXEC/PAPER_BUY`
        // + `EXEC/LIVE_BUY` keys, but TradeHistoryStore.recordExec writes
        // `EXEC_BUY` / `EXEC_SELL` (underscore form, side only). execSell
        // already matched the writer; only execBuy was wrong.
        val execBuy  = labelCounts["EXEC_BUY"]?.get() ?: 0L
        val execSell = labelCounts["EXEC_SELL"]?.get() ?: 0L
        val stall    = if (uptimeSec > 0) (s.totalFrameStallMs * 100L / (uptimeSec * 1000L)) else 0L
        val avgCycleMs = if (s.cycleCount > 0L) s.totalCycleMs / s.cycleCount else 0L
        // ── live counters for cheat-sheet ──────────────────────────────
        val loopTick    = labelCounts["BOT_LOOP_TICK"]?.get() ?: 0L
        val scanCb      = s.phaseCounts["SCAN_CB"] ?: 0L
        val intake      = s.phaseCounts["INTAKE"]  ?: 0L
        val safety      = s.phaseCounts["SAFETY"]  ?: 0L
        val v3          = s.phaseCounts["V3"]       ?: 0L
        val laneEval    = s.phaseCounts["LANE_EVAL"]?: 0L
        val fdgRawRows  = s.phaseCounts["FDG"]      ?: 0L
        val fdgLegacyBlock7685 = s.phaseBlock["FDG"] ?: 0L
        val fdgLegacyAllow7685 = s.phaseAllow["FDG"] ?: 0L
        val hasFinalFdg7685 = (fdgFinalAllow7685.get() + fdgFinalBlock7685.get()) > 0L
        val fdgBlock = if (hasFinalFdg7685) fdgFinalBlock7685.get() else fdgLegacyBlock7685
        val fdgAllow = if (hasFinalFdg7685) fdgFinalAllow7685.get() else fdgLegacyAllow7685
        val fdgTotal = (fdgAllow + fdgBlock).takeIf { it > 0L } ?: fdgRawRows
        val intakeBlock = s.phaseBlock["INTAKE"]    ?: 0L
        val exitAllow   = s.phaseAllow["EXIT"]      ?: 0L
        val exitBlock   = s.phaseBlock["EXIT"]      ?: 0L
        val noPairCnt   = s.blockReasonCounts.filter { it.key.startsWith("INTAKE/NO_PAIR") }.values.sumOf { it }
        val safetyBlock = s.phaseBlock["SAFETY"]    ?: 0L
        val safetyAllow = s.phaseAllow["SAFETY"]    ?: 0L

        appendInterpretationHeader9320(sb, s, hasFinalFdg7685, observedPaperJournalRows9320)

        // ── Funnel health ───────────────────────────────────────────────
        sb.append("\n  [FUNNEL]\n")
        sb.append("  BOT_LOOP_TICK=$loopTick")
        if (loopTick == 0L)  sb.append(" ⚠ botLoop never iterated — service may not have started")
        else if (avgCycleMs > 30_000) sb.append(" ⚠ avg cycle ${avgCycleMs}ms — watchlist may be overloaded")
        else sb.append(" ✅")
        sb.append("\n")

        sb.append("  SCAN_CB=$scanCb  INTAKE=$intake  SAFETY=$safety  V3=$v3  LANE_EVAL=$laneEval  FDG=$fdgTotal  EXEC=$execBuy  EXIT=$exitAllow\n")
        if (fdgRawRows > fdgTotal) sb.append("  FDG_RAW_ROWS=$fdgRawRows  (forensic rows; decision outcomes=$fdgTotal)\n")
        if (scanCb > 0 && intake == 0L)
            sb.append("  ⚠ SCAN_CB>0 but INTAKE=0 — scanner discoveries not reaching intake gate.\n")
        if (intake > 0 && safety == 0L && intakeBlock < intake)
            sb.append("  ⚠ INTAKE>0 but SAFETY=0 — tokens may be lost between intake and safety check.\n")
        if (safety > 0 && v3 == 0L)
            sb.append("  ⚠ SAFETY>0 but V3=0 — V3 engine not receiving scored tokens; check V3EngineEnabled or liquid bucket routing.\n")
        if (v3 > 0 && laneEval == 0L)
            sb.append("  ⚠ V3>0 but LANE_EVAL=0 — V3 short-circuiting before lane routing; check V3EngineEnabled flag.\n")
        if (laneEval > 0 && noBuys7868())
            sb.append("  ⚠ LANE_EVAL>0 but no canonical buy (journal, live finality or paper fill) — executor not firing; FDG may be blocking all (see below) or cbState.isPaused.\n")

        // ── INTAKE gate ─────────────────────────────────────────────────
        sb.append("\n  [INTAKE GATE]  block=$intakeBlock\n")
        sb.append("  Note: INTAKE allow counter is always 0 — passing tokens are not separately tallied.\n")
        sb.append("        Use SAFETY>0 as the downstream confirmation that intake is passing tokens.\n")
        if (noPairCnt > 0) {
            sb.append("  NO_PAIR_NO_FALLBACK=$noPairCnt — these pump.fun tokens have no Raydium pair yet.\n")
            sb.append("        Normal during bonding-curve phase; clears once token graduates to Raydium.\n")
            sb.append("        High count is expected on fresh boot — not a problem unless SAFETY=0 too.\n")
        }

        // ── FDG gate ────────────────────────────────────────────────────
        sb.append("\n  [FDG GATE]  allow=$fdgAllow  block=$fdgBlock")
        if (hasFinalFdg7685) sb.append("  authority=FINAL_SEALED_7685")
        sb.append("\n")
        if (hasFinalFdg7685 && (fdgLegacyAllow7685 != fdgAllow || fdgLegacyBlock7685 != fdgBlock)) {
            sb.append("  legacy mirror: allow=$fdgLegacyAllow7685 block=$fdgLegacyBlock7685 (not used for choke diagnosis)\n")
            try { labelInc("FDG_GATE_MIRROR_DIVERGED_FROM_FINAL_7685") } catch (_: Throwable) {}
        }
        // V5.9.915 — EMERGENT-MEME #9: derive interpretation from
        // actual top block reason, not blanket "likely bootstrap".
        // The user's V5.9.915 dump had top reason
        // LIQUIDITY_BELOW_EXECUTION_FLOOR (824/839) but the text
        // still said "CONFIDENCE_FLOOR means live-WR data too
        // sparse" — wrong call to action.
        val topBlockReasonRaw = s.blockReasonCounts.entries
            .filter { it.key.startsWith("FDG/") }
            .maxByOrNull { it.value }?.key?.removePrefix("FDG/")
            ?: ""
        if (fdgBlock > 0 && fdgAllow == 0L) {
            when {
                topBlockReasonRaw.contains("SAFETY_NOT_READY") -> {
                    sb.append("  ⚠ FDG blocking 100% on SAFETY_NOT_READY — safety pipeline miswired or rugcheck pending.\n")
                    sb.append("    Action: verify SafetyReport.write keys == FDG read keys (canonical mint).\n")
                }
                topBlockReasonRaw.contains("LIQUIDITY_BELOW") -> {
                    sb.append("  ⚠ FDG blocking 100% on $topBlockReasonRaw — execution floor too high for current universe.\n")
                    sb.append("    Action: audit ts.lastLiquidityUsd freshness or lower SHITCOIN execution-floor lerp.\n")
                }
                topBlockReasonRaw.contains("CONFIDENCE") -> {
                    sb.append("  ⚠ FDG blocking 100% on CONFIDENCE_FLOOR — live-WR data too sparse for LIVE.\n")
                    sb.append("    Normal in first 1000 paper trades. Paper trades still execute.\n")
                }
                topBlockReasonRaw.isNotEmpty() -> {
                    sb.append("  ⚠ FDG blocking 100% — top reason: $topBlockReasonRaw.\n")
                    sb.append("    Action: inspect that gate / lerp / threshold first.\n")
                }
                else -> {
                    sb.append("  ⚠ FDG blocking 100% — no block reason recorded; check FDG instrumentation.\n")
                }
            }
        }
        else if (fdgBlock > fdgAllow * 2)
            sb.append("  ⚠ FDG blocking majority — check DANGER_ZONE, edge veto rate, or brain state.\n")
        else if (fdgAllow > 0)
            sb.append("  FDG sealed outcomes: $fdgAllow allows / $fdgBlock rejects; pre-seal refusals are reported separately.\n")

        // V5.9.915 — per-mode FDG / EXEC breakdown so operator (and
        // forensics consumers like Base44) can disambiguate at a glance
        // whether live trading is actually happening.
        sb.append("\n  [MODE]  current=${modeSnapshot}\n")
        sb.append("  [FDG PER-MODE]\n")
        val finalPerModeN7685 = fdgFinalLiveAllow7685.get() + fdgFinalLiveBlock7685.get() + fdgFinalPaperAllow7685.get() + fdgFinalPaperBlock7685.get()
        if (finalPerModeN7685 > 0L) {
            sb.append("    FDG_LIVE_ALLOW=${fdgFinalLiveAllow7685.get()}   FDG_LIVE_BLOCK=${fdgFinalLiveBlock7685.get()} [FINAL_SEALED_7685]\n")
            sb.append("    FDG_PAPER_ALLOW=${fdgFinalPaperAllow7685.get()}  FDG_PAPER_BLOCK=${fdgFinalPaperBlock7685.get()} [FINAL_SEALED_7685]\n")
            sb.append("    LEGACY_FDG_MIRROR live=${fdgLiveAllow.get()}/${fdgLiveBlock.get()} paper=${fdgPaperAllow.get()}/${fdgPaperBlock.get()}\n")
        } else {
            sb.append("    FDG_LIVE_ALLOW=${fdgLiveAllow.get()}   FDG_LIVE_BLOCK=${fdgLiveBlock.get()}\n")
            sb.append("    FDG_PAPER_ALLOW=${fdgPaperAllow.get()}  FDG_PAPER_BLOCK=${fdgPaperBlock.get()}\n")
        }
        sb.append("  [EXEC PER-MODE]\n")
        sb.append("    EXEC_LIVE_ATTEMPT=${execLiveAttempt.get()}\n")
        sb.append("    EXEC_LIVE_BUY_OK=${execLiveBuyOk.get()}   EXEC_LIVE_BUY_FAIL=${execLiveBuyFail.get()}\n")
        if (s.liveBuyFailReasonCounts.isNotEmpty()) {
            sb.append("    EXEC_LIVE_BUY_FAIL_REASONS=")
            sb.append(s.liveBuyFailReasonCounts.entries.sortedByDescending { it.value }.take(8).joinToString(" · ") { "${it.key}:${it.value}" })
            sb.append("\n")
        }
        sb.append("    EXEC_LIVE_SELL_OK=${execLiveSellOkCount()}  EXEC_LIVE_SELL_FAIL=${execLiveSellFail.get()}  EXEC_LIVE_SELL_PENDING_FINALITY=${execLiveSellPendingFinality.get()}\n")
        sb.append("    EXEC_PAPER_BUY_OK=${execPaperBuyOk.get()}  EXEC_PAPER_SELL_OK=${execPaperSellOk.get()}  EXEC_PAPER_PARTIAL_OK=${execPaperPartialOk.get()}\n")
        sb.append("    PAPER_JOURNAL_ROWS=$paperJournalRows  PAPER_QUARANTINED_ROWS=$paperQuarantinedRows\n")
        val liveFdgAllowForDiag7685 = if (finalPerModeN7685 > 0L) fdgFinalLiveAllow7685.get() else fdgLiveAllow.get()
        val liveFdgBlockForDiag7685 = if (finalPerModeN7685 > 0L) fdgFinalLiveBlock7685.get() else fdgLiveBlock.get()
        if (modeSnapshot == "LIVE" && liveFdgBlockForDiag7685 > 0 && liveFdgAllowForDiag7685 == 0L) {
            val landedLiveBuys7425 = execLiveBuyOk.get()
            val liveExecAttempts7425 = execLiveAttempt.get()
            if (landedLiveBuys7425 > 0L) {
                sb.append("  ⚠ FDG_LIVE_ALLOW=0 but EXEC_LIVE_BUY_OK=$landedLiveBuys7425 — telemetry populations do not reconcile; LIVE is NOT fully blocked.\n")
                sb.append("    Audit FDG decision attribution / recovered-confirmation joins before treating FDG=0 as an execution veto.\n")
                try { labelInc("FDG_EXEC_TELEMETRY_POPULATION_MISMATCH_7425") } catch (_: Throwable) {}
            } else if (liveExecAttempts7425 > 0L) {
                sb.append("  ⚠ FDG_LIVE_ALLOW=0 while EXEC_LIVE_ATTEMPT=$liveExecAttempts7425 — downstream execution activity exists; audit causal attribution before declaring a block.\n")
                try { labelInc("FDG_EXEC_TELEMETRY_POPULATION_MISMATCH_7425") } catch (_: Throwable) {}
            } else {
                sb.append("  ⚠ LIVE mode with FDG_LIVE_ALLOW=0 and no live execution attempts — entries are currently blocked upstream.\n")
                sb.append("    Check block-reason histogram below for the gate that is vetoing.\n")
            }
        }
        if (modeSnapshot == "PAPER" && fdgLiveAllow.get() > 0) {
            sb.append("  ⚠ Mode=PAPER but live FDG passes recorded — historical from a prior live session.\n")
        }

        // ── SAFETY gate ─────────────────────────────────────────────────
        sb.append("\n  [SAFETY GATE]  allow=$safetyAllow  block=$safetyBlock\n")
        if (safetyBlock > safetyAllow * 3)
            sb.append("  ⚠ SAFETY rejecting most tokens — check rug-score thresholds / rcScore floor.\n")
        else if (safetyAllow > 0)
            sb.append("  ✅ Safety passing $safetyAllow tokens downstream.\n")

        // ── EXIT gate ───────────────────────────────────────────────────
        sb.append("\n  [EXIT GATE]  allow=$exitAllow  block=$exitBlock\n")
        if (exitAllow > 0 && exitBlock == 0L)
            sb.append("  ✅ Exit gate healthy — all $exitAllow exit evaluations passed.\n")
        else if (exitBlock > 0)
            sb.append("  Note: $exitBlock exits were blocked (unusual — check EXIT gate logic).\n")

        // ── Execution counters ──────────────────────────────────────────
        sb.append("\n  [EXECUTION COUNTERS]\n")
        sb.append("  EXEC_BUY=$execBuy  EXEC_SELL=$execSell  (TradeHistoryStore journal rows; NOT on-chain proof)\n")
        val execFunnelCount = s.phaseCounts["EXEC"] ?: 0L
        sb.append("  Note: EXEC funnel counter (=$execFunnelCount) counts executor invocations.\n")
        sb.append("        Journal BUY/SELL rows can be written before wallet-delta/finality proof;\n")
        sb.append("        use EXEC_LIVE_BUY_OK / EXEC_LIVE_SELL_OK + BUY_VERIFIED_LANDED / SELL_FINALIZED for landed on-chain truth.\n")
        val jrnlRec = labelCounts["TRADEJRNL_REC"]?.get() ?: 0L
        sb.append("  TRADEJRNL_REC=$jrnlRec — journal records written this session.\n")
        if (execBuy > 0 && jrnlRec == 0L)
            sb.append("  ⚠ EXEC_BUY>0 but TRADEJRNL_REC=0 — executor firing but journal not writing.\n")

        // ── Lane coverage ───────────────────────────────────────────────
        sb.append("\n  [LANE COVERAGE]\n")
        if (s.laneEvalCounts.isEmpty())
            sb.append("  No active lane evaluations yet.\n")
        else {
            val totalLaneEvals = s.laneEvalCounts.values.sumOf { it }
            s.laneEvalCounts.entries.sortedByDescending { it.value }.forEach { (lane, cnt) ->
                val pct = if (totalLaneEvals > 0) cnt * 100 / totalLaneEvals else 0L
                sb.append("  $lane: $cnt evals ($pct%)\n")
            }
            if (s.laneEvalCounts.size == 1) {
                sb.append("  Note: Only one lane active — other lanes require higher confidence/score thresholds.\n")
                sb.append("        This is normal during bootstrap. More lanes activate as AI scores improve.\n")
            }
        }

        // ── Cycle timing ────────────────────────────────────────────────
        sb.append("\n  [BOT-LOOP TIMING]\n")
        val recentCycleTail6488 = recentCycleMsSamples.toList().takeLast(5)
        val recentSevere6488 = recentCycleTail6488.count { it > 30_000L }
        val recentEscalating6488 = recentCycleTail6488.size >= 3 &&
            recentCycleTail6488.zipWithNext().all { (a, b) -> b > a && b >= (a * 1.20).toLong() }
        sb.append("  Avg=${avgCycleMs}ms  Max=${s.maxCycleMs}ms  Recent5=${recentCycleTail6488.joinToString("→") { "${it}ms" }}\n")
        when {
            recentEscalating6488 || recentSevere6488 >= 3 ->
                sb.append("  🚨 RUNTIME_CHOKE: repeated/escalating stalls — inspect POST_LEARNING_MAINTENANCE + scanner/supervisor backlog; not an isolated UI spike.\n")
            s.maxCycleMs > 30_000 && avgCycleMs <= 30_000 && recentSevere6488 <= 1 ->
                sb.append("  ⚠ Single recent spike >30s — isolated stall candidate; verify phase telemetry before assigning UI/GC cause.\n")
            avgCycleMs > 30_000 ->
                sb.append("  🚨 RUNTIME_CHOKE: average cycle >30s — inspect phase timing, worker timeout and source backlog.\n")
            s.maxCycleMs <= 30_000 -> sb.append("  ✅ All cycles within 30s.\n")
            else -> sb.append("  ⚠ Repeated historical stalls detected; recent sequence is not yet healthy enough to call isolated.\n")
        }

        // ── ANR / stall ─────────────────────────────────────────────────
        sb.append("\n  [ANR / MAIN THREAD]\n")
        val anrHints = s.anrHints
        sb.append("  ANR_HINTS=$anrHints  Stall=${stall}%% of uptime\n")
        // V5.9.915 — EMERGENT-MEME #9: interpretation derived from
        // actual data. The previous logic skipped the severe path
        // when ANR_HINTS=0 even if stall=94% / maxFrameGap=77s,
        // and printed "✅ No ANR events" — a complete misread.
        // Source order matters: gate severity on stall + max frame
        // gap first, then ANR count, then top stack site.
        val maxFrameGap = s.maxFrameGapMs
        val topAnrSite = s.anrStackCounts.entries.maxByOrNull { it.value }?.key ?: ""
        when {
            maxFrameGap > 5_000 || stall > 80 -> {
                sb.append("  🛑 SEVERE: maxFrameGap=${maxFrameGap}ms  stall=${stall}%% — bot is barely getting cycles.\n")
                if (topAnrSite.contains("SolanaWallet.rpc") || topAnrSite.contains("getSolBalance")) {
                    sb.append("    Root cause: wallet RPC blocking main thread. Wrap caller in withContext(Dispatchers.IO).\n")
                } else if (topAnrSite.contains("MainActivity") || topAnrSite.contains("renderOpenPositions") || topAnrSite.contains("buildTokenCard")) {
                    sb.append("    Root cause: UI render saturation. Move heavy work off Dispatchers.Main; cap renderOpenPositions list size.\n")
                } else if (topAnrSite.contains("TradeJournal") || topAnrSite.contains("TradeHistoryStore")) {
                    sb.append("    Root cause: SQLite query on main thread. Move journal stats reads to Dispatchers.IO.\n")
                } else if (topAnrSite.isNotEmpty()) {
                    sb.append("    Top blocking call site: $topAnrSite — investigate why it runs on main.\n")
                }
            }
            anrHints > 0 || stall > 50 -> {
                sb.append("  ⚠ Main thread under pressure — inspect 'ANR top blocking call sites' above.\n")
                if (topAnrSite.isNotEmpty()) sb.append("    Top: $topAnrSite\n")
            }
            else -> {
                sb.append("  ✅ Main thread healthy. Stall=${stall}%%.\n")
            }
        }

        // V5.9.915 — EMERGENT-MEME #9: live-paper contamination
        // interpretation. Surface the mode mismatch in plain text.
        if (modeSnapshot == "LIVE" && execPaperBuyOk.get() > 0) {
            sb.append("  ⚠ MODE CONTAMINATION CHECK: LIVE active and cumulative EXEC_PAPER_BUY_OK=${execPaperBuyOk.get()}.\n")
            sb.append("    If PAPER_BUY_IN_LIVE_MODE_BLOCKED is absent and paper rows predate the LIVE generation, this is stale cumulative telemetry; V5.0.3725 blocks new normal paperBuy() rows in LIVE.\n")
        }

        // ── V3 / skip rate ──────────────────────────────────────────────
        val v3Skipped = s.phaseBlock["V3"] ?: 0L
        if (v3Skipped > 0)
            sb.append("\n  V3_SKIPPED=$v3Skipped — V3 engine skipping tokens (expected during bootstrap/learning phase).\n")

        // ═══════════════════════════════════════════════════════════════════
        // V5.9.951 — THROUGHPUT CHOKE AUDIT
        //
        // The PERFORMANCE_DOCTRINE requires 500-1000 trades/day. When volume
        // is below target this section tells you EXACTLY where the funnel is
        // collapsing — which gate is silently eating the most candidates.
        // Numbers are lifetime-since-restart; pair with TradeDatabase counts
        // to see persisted volume.
        // ═══════════════════════════════════════════════════════════════════
        sb.append("\n===== Throughput choke audit (V5.9.951) =====\n")
        val totalIntake = s.intakeBySource.values.sum()
        val uniqueIntakeCandidates6564 = s.symbolIntakeCounts.size.toLong()
        val preV3Returns6564 = s.labelCounts.filterKeys { it.startsWith("PRE_V3_RETURN_") }
        val totalPreV3Returns6564 = preV3Returns6564.values.sum()
        val totalLaneEval = s.laneEvalCounts.values.sum()
        val throughputFdgRawRows = s.phaseCounts["FDG"] ?: 0L
        val throughputFdgDecisions = ((s.phaseAllow["FDG"] ?: 0L) + (s.phaseBlock["FDG"] ?: 0L)).takeIf { it > 0L } ?: throughputFdgRawRows
        val totalVerdicts = s.verdictCounts.values.sum()
        val v3Allow = s.phaseAllow["V3"] ?: 0L
        val execGateAllow = s.phaseAllow["EXEC_GATE"] ?: 0L
        val execGateBlock = s.phaseBlock["EXEC_GATE"] ?: 0L
        val recentExecCount = s.recentExecs.size.toLong()
        val acceptedJournalRows = (s.phaseCounts["TRADEJRNL_REC"] ?: s.labelCounts["TRADEJRNL_REC"] ?: 0L)
        sb.append("  intake callbacks:     $totalIntake (sum of scanner-source events; repeats allowed)\n")
        sb.append("  unique intake symbols:$uniqueIntakeCandidates6564 (symbols only; not unique candidate identities)\n")
        sb.append("  pre-V3 returns:       $totalPreV3Returns6564${if (preV3Returns6564.isEmpty()) "" else " [" + preV3Returns6564.entries.sortedByDescending { it.value }.take(8).joinToString { "${it.key.removePrefix("PRE_V3_RETURN_") }=${it.value}" } + "]"}\n")
        sb.append("  lane evaluations:     $totalLaneEval active (${s.laneEvalSuppressedCounts.values.sum()} suppressed by QUALITY-only policy, ${s.laneEvalShadowReadOnlyCounts.values.sum()} shadow/read-only)\n")
        sb.append("  V3 evaluations:       ${v3Allow + v3Skipped}\n")
        sb.append("  FDG active/suppressed:$throughputFdgDecisions / ${s.fdgSuppressedPathCounts.values.sum()}\n")
        if (throughputFdgRawRows > throughputFdgDecisions) sb.append("    └─ raw FDG forensic rows: $throughputFdgRawRows\n")
        sb.append("    ├─ V3 allow:        $v3Allow\n")
        sb.append("    └─ V3 skip:         $v3Skipped\n")
        sb.append("  verdicts produced:    $totalVerdicts\n")
        sb.append("  EXEC_GATE allow:      $execGateAllow\n")
        sb.append("  EXEC_GATE block:      $execGateBlock\n")
        sb.append("  recent execs in ring: $recentExecCount\n")
        // Conversion ratios — operator can see where the funnel is hemorrhaging.
        if (totalIntake > 0L) {
            val callbackToEval6564 = totalLaneEval.toDouble() / totalIntake * 100.0
            sb.append("  raw callback → eval:  ${"%.1f".format(callbackToEval6564)}%  (diagnostic only; callbacks repeat)\n")
        }
        if (totalLaneEval > 0L) {
            // V5.9.1343 — HONEST PER-TOKEN RATIO. LANE_EVAL is counted PER LANE (each
            // token fans out to ~4 meme lanes), V3 is counted PER TOKEN. The old ratio
            // divided per-token V3 by per-lane evals (~4x fan-out), reporting a falsely
            // alarming ~8% when the real per-token rate is ~30-40%. Normalise by observed
            // fan-out so it means "of tokens lane-evaluated, what % reached a V3 decision".
            val distinctLanes = s.laneEvalCounts.size.coerceAtLeast(1)
            val fanoutPerIntake6491 = if (totalIntake > 0L) totalLaneEval.toDouble() / totalIntake.toDouble() else 0.0
            val v3Total2 = (v3Allow + v3Skipped).toDouble()
            val evalToV3PerIntake = if (totalIntake > 0L) (v3Total2 / totalIntake.toDouble() * 100.0) else 0.0
            val rawEvalToV3 = (v3Total2 / totalLaneEval * 100.0)
            sb.append("  raw callbacks → V3:   ${"%.1f".format(evalToV3PerIntake)}%  (not candidate-normalized)\n")
            sb.append("    └─ raw per-lane:    ${"%.1f".format(rawEvalToV3)}%  ($totalLaneEval evals / $totalIntake intake, executable fan-out/intake≈${"%.2f".format(fanoutPerIntake6491)}, activeLanes=$distinctLanes)\n")
        }
        val v3Total = v3Allow + v3Skipped
        if (v3Total > 0L) {
            val v3AllowPct = (v3Allow.toDouble() / v3Total * 100.0)
            sb.append("  V3 recorded allow/skip ratio:        ${"%.1f".format(v3AllowPct)}%  (does not include all fatal returns; see V3 rejects above)\n")
        }
        // Top 5 block reasons — usually one or two dominate.
        val topBlocks = s.blockReasonCounts.entries.sortedByDescending { it.value }.take(5)
        if (topBlocks.isNotEmpty()) {
            sb.append("  top block reasons:\n")
            for ((reason, n) in topBlocks) {
                sb.append("    • $reason: $n\n")
            }
        }
        val sessionCloses7863 = com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
            .terminalEnvelopes7863(if (RuntimeModeAuthority.isLive()) "LIVE" else "PAPER", s.startedAtMs).size
        sb.append("  Unique session completed positions: $sessionCloses7863 (canonical terminal proof)\n")
        sb.append("  Journal writes: $acceptedJournalRows (includes replay/repair; not executions)\n")
        sb.append("  Daily execution projection: not estimated from a short session or journal writes\n")

        // ── V5.9.915 — Self-healing tier surface (H1+H2+H3) ──────────────
        // Show operator: which API hosts are healthy, which keys are flagged
        // DEAD, and how many times AutoEndpointMigrator has fired. This is
        // the ONE place to look when "why is intake stalled?" comes up.

        // V5.9.948 — TokenMetaCache snapshot. Surfaces how much the
        // disk-backed metadata cache is saving the bot. High hit rate =
        // restarts cheap; low hit rate = either fresh device or cache
        // pruning too aggressively. Read-only telemetry; never gates.
        try {
            // V5.9.948 — TokenMetaCache may not be initialized yet on a
            // pre-startup snapshot. snapshotIfPresent() returns null in that
            // case and we silently skip the section.
            val cacheSnap = com.lifecyclebot.engine.TokenMetaCache.snapshotIfPresent()
            if (cacheSnap != null) {
            sb.append("\n===== Token meta cache (V5.9.948) =====\n")
            sb.append("  live rows:       ${cacheSnap.liveRows}\n")
            sb.append("  dirty rows:      ${cacheSnap.dirtyRows}\n")
            sb.append("  read hits:       ${cacheSnap.totalReadHits}\n")
            sb.append("  read misses:     ${cacheSnap.totalReadMisses}\n")
            sb.append("  total writes:    ${cacheSnap.totalWrites}\n")
            sb.append("  hit rate:        ${"%.1f".format(cacheSnap.hitRatePct)}%\n")
            // V5.0.6908 — archive completeness, not just archive size. A high
            // row count with low decimalsKnown means the rows are there but
            // the §6701 unit guard is running on guessed decimals for most of
            // them. interactedRows is the eviction-exempt set.
            val denom6908 = cacheSnap.liveRows.coerceAtLeast(1)
            sb.append("  decimals known:  ${cacheSnap.decimalsKnown}/${cacheSnap.liveRows} (${"%.1f".format(cacheSnap.decimalsKnown * 100.0 / denom6908)}%)\n")
            sb.append("  pair addr known: ${cacheSnap.pairAddressKnown}/${cacheSnap.liveRows} (${"%.1f".format(cacheSnap.pairAddressKnown * 100.0 / denom6908)}%)\n")
            sb.append("  interacted:      ${cacheSnap.interactedRows} (eviction-exempt, V5.0.6908)\n")
            }
        } catch (_: Throwable) { /* best-effort telemetry */ }

        // V5.9.1470 - Slot-health / close-ledger surfacing (IDLE/STUCK fix).
        try {
            sb.append("\n===== Slot health / close ledger (V5.9.1470) =====\n")
            sb.append("  close ledger:    ${com.lifecyclebot.engine.PositionCloseLedger.size()} mints stamped CLOSED\n")
            sb.append("  slot health:     ${com.lifecyclebot.engine.SlotHealthGate.snapshotLine()}\n")
            sb.append("  Read: ghost>0 or forced>20 => buys defer (EXEC_DEFERRED_SLOT_HEALTH) until cleanup; never a permanent block.\n")
        } catch (_: Throwable) { /* best-effort telemetry */ }

        // V5.0.7881 — Helius credit economy: what each feed costs and what it is allowed.
        try {
            sb.append("\n===== Helius credit economy (V5.0.7881) =====\n")
            sb.append(com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.statusLine()).append('\n')
        } catch (_: Throwable) { /* best-effort telemetry */ }

        // V5.9.952 — Birdeye budget surfacing. Use BirdeyeBudgetGate.snapshot()
        // as the denominator authority so reports cannot drift from plan quota.
        // makes the burn rate visible so it never happens silently again.
        try {
            val bsnap = com.lifecyclebot.engine.BirdeyeBudgetGate.snapshot()
            sb.append("\n===== Birdeye budget (V5.9.952) =====\n")
            sb.append("  daily calls:     ${bsnap.callsToday}\n")
            sb.append("  daily CU:        ${bsnap.cuToday}/${bsnap.dailyCap} (${"%.1f".format(bsnap.pctUsed)}%)\n")
            sb.append("  monthly CU:      ${bsnap.cuThisMonth}/${"%,d".format(bsnap.monthlyCap)} (${"%.1f".format(bsnap.monthlyPctUsed)}%)\n")
            sb.append("  entry lockdown:  ${if (bsnap.lockedDown) "🛑 ACTIVE — entries blocked by CU exhaustion" else "✅ off"}\n")
            sb.append("  provider mode:   ${if (bsnap.providerConservation) "🟡 EMERGENCY CONSERVATION — non-emergency Birdeye paused" else if (bsnap.providerLockedDown) "🛑 PROVIDER LOCKDOWN" else "✅ normal"}\n")
            if (bsnap.monthlyPctUsed >= 60.0 && !bsnap.lockedDown && !bsnap.providerConservation) {
                sb.append("  ⚠ scanner-lane throttle active (every 5min instead of every 8s)\n")
            }
        } catch (_: Throwable) { /* best-effort telemetry */ }

        // V5.0.4087 — Trading fee accumulator status (operator: "make sure that
        // the trading fees are accumulating to be sent please"). Always emit so
        // the operator can verify fees are batching toward the 1.0 SOL flush
        // threshold rather than being lost in failed micro-tx attempts.
        try {
            val accruedSol = com.lifecyclebot.engine.FeeAccumulator.totalPendingSol()
            val threshold = com.lifecyclebot.engine.FeeAccumulator.getFlushThresholdSol()
            val buckets = com.lifecyclebot.engine.FeeAccumulator.snapshot()
            val retryPending = com.lifecyclebot.engine.FeeRetryQueue.pendingCount()
            val pct = if (threshold > 0.0) (accruedSol / threshold * 100.0) else 0.0
            val readyToFlush = accruedSol >= threshold
            sb.append("\n===== Trading fee accumulator (V5.0.3920) =====\n")
            sb.append("  accrued (on-device): ${"%.5f".format(accruedSol)} / ${"%.2f".format(threshold)} SOL (${"%.1f".format(pct)}%)\n")
            sb.append("  buckets:             $buckets\n")
            sb.append("  retry queue pending: $retryPending\n")
            sb.append("  flush status:        ${if (readyToFlush) "🟢 READY — next bot-loop cycle will flush in live mode" else "🟡 accruing — flush when total ≥ ${"%.5f".format(threshold)} SOL"}\n")
            // V5.0.7212 §THE_ONLY_PROOF_OF_PAYMENT_COUNTER_WAS_UNREADABLE.
            //
            // Operator: "its not sending live trading fees again either. I
            // already fixed it i thought." That question could not be answered
            // from this report. FEE_FLUSH_SENT_7124 is the ONLY counter in the
            // fee path that records money actually leaving the wallet — every
            // other one records a reason it did not — and it sat in the
            // "+1225 more non-pinned counters" tail where it is invisible.
            //
            // A flush accounting line that omits whether anything was sent is
            // the same defect class as every other one this run: the verdict
            // exists and never reaches the reader. All five outcomes are
            // printed together so "are my fees arriving" is one line, not a
            // search, and so a zero next to a non-zero accrual is legible as
            // a fault rather than absence of data.
            //
            // The threshold above also now prints at 5dp. At 0.0001 SOL a
            // 2dp format rendered it "0.00", which is how a real threshold
            // came to look like no threshold at all.
            try {
                val sent7212 = labelCountSnapshot("FEE_FLUSH_SENT_7124")
                val split7212 = labelCountSnapshot("FEE_SPLIT_FLUSH_6405")
                val lowBal7212 = labelCountSnapshot("FEE_FLUSH_DEFERRED_LOW_BALANCE_7124")
                val self7212 = labelCountSnapshot("FEE_BUCKET_STRANDED_SELF_7124")
                // V5.0.7213 — 7212's "held" line is gone because 7212's hold is
                // gone. It was my own regression: 21 flushes blocked, sent=0.
                // Dust is now counted and PROCEEDS, so this reads as a note
                // about payout size, not a reason nothing arrived.
                val dust7213 = labelCountSnapshot("FEE_BUCKET_DUST_PROCEEDED_7213")
                sb.append("  PAID (on-chain):     sent=$sent7212 splitSent=$split7212\n")
                // V5.0.7694 — the two causes that actually lose fees are now named:
                // a destination below rent-exempt minimum (held, not dropped) and
                // a failed send (bucket kept, last error printed).
                val heldRent7694 = labelCountSnapshot("FEE_FLUSH_HELD_DEST_BELOW_RENT_7694")
                val sendFailed7694 = labelCountSnapshot("FEE_FLUSH_SEND_FAILED_7124")
                val returned7694 = labelCountSnapshot("FEE_RETRY_RETURNED_TO_BUCKET_7694")
                sb.append("  NOT paid, by cause:  deferredLowBalance=$lowBal7212 ")
                    .append("strandedSelfWallet=$self7212 ")
                    .append("heldDestBelowRent=$heldRent7694 sendFailed=$sendFailed7694 returnedFromRetryQueue=$returned7694\n")
                try {
                    val hold7694 = com.lifecyclebot.engine.FeeAccumulator.holdStatus7694()
                    if (hold7694.isNotBlank()) sb.append("  §7694 ").append(hold7694).append('\n')
                    if (heldRent7694 > 0L) {
                        sb.append("  🟡 heldDestBelowRent>0 — a fee wallet is empty on-chain (swept to 0?). A sub-0.00089 SOL\n")
                        sb.append("     transfer cannot re-create it; the bucket keeps accruing and sends once it can.\n")
                    }
                } catch (_: Throwable) {}
                sb.append("  small-bucket flush attempts (payment counts above): $dust7213\n")
                sb.append("  low-balance split minimum: ${"%.5f".format(0.0002)} SOL")
                    .append("  (normal funded buckets may transfer below this; not a network minimum)\n")
                if (sent7212 + split7212 == 0L) {
                    sb.append("  ⚠ NOTHING has been paid out this session — read the cause counts above.\n")
                }
                if (self7212 > 0L) {
                    sb.append("  🔴 strandedSelfWallet>0 — a fee destination equals the trading wallet.\n")
                    sb.append("     Those fees can never send. Fix the fee wallet config.\n")
                }
            } catch (_: Throwable) {}
        } catch (_: Throwable) { /* best-effort telemetry */ }

        try {
            val apiSnap = ApiHealthMonitor.snapshot()
            if (apiSnap.isNotEmpty()) {
                sb.append("\n===== API health (V5.9.915 ApiHealthMonitor) =====\n")
                val sorted = apiSnap.entries.sortedBy { it.key }
                for ((host, st) in sorted) {
                    val total = st.successes.get() + st.failures4xx.get() + st.failures5xx.get() + st.networkErrors.get()
                    if (total == 0) continue
                    val rawSr = (st.successRate() * 100).toInt()
                    val candidateScoped4xx = host.equals("jupiter_quote", true)
                    val sr = (ApiHealthMonitor.transportSuccessRate(host, candidateScoped4xx) * 100).toInt()
                    val avg = st.avgLatencyMs().toInt()
                    val icon = when {
                        sr >= 90 -> "✅"
                        sr >= 60 -> "🟡"
                        else     -> "🔴"
                    }
                    sb.append(String.format(
                        "  %s %-14s %s=%3d%%  avg=%4dms  s=%-5d  4xx=%-3d  5xx=%-3d  net=%-3d%s\n",
                        icon, host, if (candidateScoped4xx) "transport" else "sr", sr, avg,
                        st.successes.get(), st.failures4xx.get(), st.failures5xx.get(), st.networkErrors.get(),
                        if (candidateScoped4xx) " routeAcceptance=${rawSr}%" else ""
                    ))
                    val lastErr = st.lastErrorMessage.get()
                    if (lastErr != null && st.failures4xx.get() + st.failures5xx.get() + st.networkErrors.get() > 0) {
                        sb.append("       last_err: ").append(lastErr.take(120)).append('\n')
                    }
                }
            }
        } catch (_: Throwable) { /* observability never fails dumpText */ }

        try {
            sb.append("\n===== Provider capability (execution truth) =====\n")
            fun lc(k: String): Long = labelCounts[k]?.get() ?: 0L
            sb.append("  Helius role: HOT_PATH=true(sender_for_proven_envelopes) critical=false(fallback=Jito/RPC)\n")
            sb.append("  Helius Sender: envelopeProved=${lc("HELIUS_SENDER_ENVELOPE_PROVED_7250")} envelopeRefused=${lc("HELIUS_SENDER_ENVELOPE_REFUSED_7250")} attempts=${lc("HELIUS_SENDER_ATTEMPT_7248")} accepted=${lc("HELIUS_SENDER_ACCEPT_7248")} failed=${lc("HELIUS_SENDER_FAIL_7248")}\n")
            sb.append("  Helius degraded: ${if (!KeyValidator.isLive("helius")) "HELIUS_DEGRADED_FALLBACK_AVAILABLE" else "ok"}\n")
            // V5.0.7807 — subscription memory/cardinality (OOM in subscribeToken, 7792/7806).
            sb.append("  Helius WS subs (7807): ").append(com.lifecyclebot.network.HeliusSubscriptionTelemetry7807.line7807()).append('\n')
            sb.append("  Jupiter quote/build/confirm: quoteFail=${lc("JUPITER_QUOTE_FAIL")} buildOk=${lc("JUPITER_SWAP_BUILD_OK")} confirmOk=${lc("JUPITER_CONFIRM_OK")} quoteRejected=${lc("JUPITER_QUOTE_REJECTED")}\n")
            sb.append("  Buy terminal: planOk=${lc("BUY_PLAN_OK")} execSelected=${lc("EXEC_SELECTED")} ticket=${lc("EXEC_TICKET_CREATED")} quoteReq=${lc("QUOTE_REQUESTED")} quoteOk=${lc("QUOTE_OK")} swapBuilt=${lc("SWAP_BUILT")} txSigned=${lc("TX_SIGNED")} txSubmitted=${lc("TX_SUBMITTED")} txConfirmed=${lc("TX_CONFIRMED")} pendingProof=${lc("BUY_PENDING_BALANCE_PROOF")} proofCommitted=${lc("LIVE_BUY_PROOF_SIDE_EFFECTS_COMMITTED_6637")} journaled=${lc("BUY_JOURNALED")} ok=${lc("BUY_TERMINAL_OK")} fail=${lc("BUY_TERMINAL_FAIL")} duplicateSuppressed=${lc("EXEC_DUPLICATE_SUPPRESSED")} backoff=${lc("EXEC_RETRY_BACKOFF_SET")}\n")
            if (lc("LIVE_BUY_PROOF_SIDE_EFFECTS_COMMITTED_6637") > lc("BUY_JOURNALED")) {
                sb.append("  REGRESSION_GUARDS_FAIL: VERIFIED_BUY_WITHOUT_JOURNAL proofCommitted=${lc("LIVE_BUY_PROOF_SIDE_EFFECTS_COMMITTED_6637")} journaled=${lc("BUY_JOURNALED")}\n")
            }
            // V5.0.7948 — confirmed LIVE buys (canonical commits, incl. wallet promotions) vs journaled BUY rows.
            sb.append("  Journal coverage (§7948): ")
                .append(com.lifecyclebot.engine.truth.AccountingIntegrity7948.coverageLine7948(execLiveBuyOk.get(), lc("BUY_JOURNALED")))
                .append("\n")
            sb.append("  Buy fail buckets: finality=${lc("BUY_FAILED_FINALITY")} route=${lc("BUY_FAILED_ROUTE")} staleTicket=${lc("BUY_FAILED_STALE_TICKET")} safety=${lc("BUY_FAILED_SAFETY")}\n")
            val advisorSoftKinds = labelCounts.keys.count { it.startsWith("LIVE_BUY_ADVISOR_SOFT_") }
            sb.append("  Pre-attempt suppressions: providerProofBlind=${lc("LIVE_BUY_PREATTEMPT_PROVIDER_PROOF_BLIND")} brainPattern=${lc("LIVE_BUY_PREATTEMPT_BRAIN_PATTERN_SUPPRESSED")} staleAuthPruned=${lc("STALE_AUTH_LOCK_PRUNED")} liveEntered=${lc("LIVE_BUY_ENTERED")} advisorSoft=$advisorSoftKinds\n")
            val memeDesks6599 = listOf("QUALITY", "BLUECHIP", "SHITCOIN", "CYCLIC", "EXPRESS", "CORE", "MOONSHOT", "PROJECT_SNIPER", "DIP_HUNTER", "MANIPULATED", "TREASURY", "CASHGEN")
            val canonicalPrimary6599 = memeDesks6599.sumOf { lc("MEME_DESK_CANONICAL_PRIMARY_6599_$it") }
            val contributorOnly6599 = memeDesks6599.sumOf { lc("MEME_DESK_QUALIFIED_CONTRIBUTOR_ONLY_6599_$it") }
            sb.appendLine("  Live lane policy: CYCLIC=liveSoftSized MEME_RING=qualifiedDeskAggregation MANIPULATED=dumpSoftSized TREASURY=dumpSoftSized canonicalPrimary=$canonicalPrimary6599 contributorOnly=$contributorOnly6599 legacyOwnerCollapse=${lc("LIVE_RING_OWNER_COLLAPSE")} allLaneContribution=${lc("LIVE_ALL_LANE_CONTRIBUTION_4469")} dumpSizeEvents=${lc("DUMP_REGIME_LIVE_SIZE_SHAPED")} noPairHeldHot=${lc("INTAKE_NO_PAIR_HELD_HOT_FOR_HYDRATION")}")
        } catch (_: Throwable) { /* capability report never fails dumpText */ }

        try {
            val inference6734 = com.lifecyclebot.engine.truth.ProviderInferenceHealth6727.snapshot()
            if (inference6734.isNotEmpty()) {
                sb.append("\n===== Actual parsed LLM inference outcomes (last 100 / 5 minutes) =====\n")
                for (h in inference6734) sb.appendLine(
                    "  ${h.provider} success=${h.successes} failure=${h.failures} capacity=${if (h.successes + h.failures == 0L) "UNKNOWN" else if (h.isHealthy) "AVAILABLE" else "DEGRADED"} lastAgeMs=${System.currentTimeMillis() - h.lastUpdateMs}",
                )
            }
            // V5.0.7150 — name who is benched and why. A provider at sr=0%
            // with 384 4xx tells the operator nothing about whether the app
            // will keep hammering it; this line does, and it distinguishes a
            // spent key from a rate limit without them having to read bodies.
            try {
                sb.appendLine("  " + com.lifecyclebot.network.KeylessLlmClient.penaltyStatusLine7150())
                sb.appendLine("  " + com.lifecyclebot.network.KeylessLlmClient.healthAndPoolLines8418())   // V5.0.8418 — benches, pool capacity, cache
            } catch (_: Throwable) {}
            val keySnap = KeyValidator.snapshot()
            if (keySnap.isNotEmpty()) {
                sb.append("\n===== Credential/connectivity verdicts (KeyValidator; not inference capacity) =====\n")
                for ((svc, t) in keySnap.entries.sortedBy { it.key }) {
                    val (isLive, http, err) = t
                    val icon = if (isLive) "✅" else "🔴"
                    sb.append(String.format("  %s %-10s live=%-5s  http=%-4d  %s\n",
                        icon, svc, isLive.toString(), http, (err ?: "").take(80)))
                }
            }
        } catch (_: Throwable) {}

        try {
            if (mfeByLane.isNotEmpty()) {
                sb.append("\n===== MFE give-back (V5.9.1378 — peak vs realized per lane) =====\n")
                mfeByLane.entries.sortedBy { it.key }.forEach { (lane, arr) ->
                    val n = arr[2]
                    if (n > 0) {
                        val avgPeak = arr[0] / 100.0 / n
                        val avgReal = arr[1] / 100.0 / n
                        val giveBack = avgPeak - avgReal
                        val flag = if (avgPeak >= 20.0 && giveBack >= 25.0) "  🔴 cutting runners" else ""
                        sb.append(String.format("  %-14s n=%-4d avgPeak=%+.1f%%  avgRealized=%+.1f%%  giveBack=%.1fpp%s\n",
                            lane, n, avgPeak, avgReal, giveBack, flag))
                    }
                }
                sb.append("  Read: large giveBack on a +peak lane ⇒ trail too tight / exit too early (cut runners);\n")
                sb.append("        avgRealized << avgPeak with low WR ⇒ winners fading to losses (hold too long).\n\n")
            }
        } catch (_: Throwable) {}

        try {
            val migSnap = AutoEndpointMigrator.snapshot()
            if (migSnap.isNotEmpty()) {
                sb.append("\n===== Endpoint migrations (V5.9.915 AutoEndpointMigrator) =====\n")
                for ((dead, pair) in migSnap.entries.sortedBy { it.key }) {
                    val (live, count) = pair
                    sb.append(String.format("  ↪ %-32s → %-32s  (rewrites=%d)\n", dead, live, count))
                }
            }
        } catch (_: Throwable) {}

        // V5.0.6463 §P1 — advisor decision timeline (last 20) + regression
        // monitor status. Attached at the end of the dump so the operator
        // can see WHY each auto-tune fired and which brains voted.
        try {
            val tl = com.lifecyclebot.engine.truth.AdvisorDecisionHistory6463.formatForPipelineDump()
            if (tl.isNotBlank()) {
                sb.append("\n===== Advisor Timeline (V5.0.6463) =====\n")
                sb.append(tl)
                sb.append("  regressionMonitor: ")
                sb.append(com.lifecyclebot.engine.truth.AdvisorRegressionMonitor6463.statusLine())
                sb.append("\n")
                sb.append("  autoAdvisor:       ")
                sb.append(com.lifecyclebot.engine.truth.AutoPipelineAdvisor6462.statusLine())
                sb.append("\n")
                sb.append("  perpsSandbox:      ")
                sb.append(com.lifecyclebot.engine.truth.PerpsSandbox6463.statusLine())
                sb.append("\n")
            }
        } catch (_: Throwable) {}

        // V5.0.6464 §P0/§P1 — canonical correctness dumps. The parity
        // audit + replay run on the MaintenanceWorker cadence; this
        // block just prints the most recent snapshot alongside all
        // 6464 module status lines.
        try {
            sb.append("\n===== Canonical Correctness (V5.0.6464) =====\n")
            sb.append(com.lifecyclebot.engine.truth.PositionRegistryParityAudit6464.formatForPipelineDump())
            sb.append("  mintOccupancy:      ")
              .append(com.lifecyclebot.engine.truth.CanonicalMintOccupancyRegistry6464.statusLine()).append("\n")
            sb.append("  lotQuantity:        ")
              .append(com.lifecyclebot.engine.truth.CanonicalLotQuantity6464.statusLine()).append("\n")
            sb.append("  terminalIdempotency:")
              .append(com.lifecyclebot.engine.truth.TerminalSellIdempotency6464.statusLine()).append("\n")
            sb.append("  economicSchema:     ")
              .append(com.lifecyclebot.engine.truth.EconomicEventSchema6464.statusLine()).append("\n")
            sb.append("  paperReplay:        ")
              .append(com.lifecyclebot.engine.truth.CanonicalPaperReplay6464.statusLine()).append("\n")
            sb.append("  finalizedBus:       ")
              .append(com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.statusLine()).append("\n")
            sb.append("  consumerBridge:     ")
              .append(com.lifecyclebot.engine.truth.FinalizedBusConsumerBridge6465.statusLine()).append("\n")
            sb.append("  identityModel:      ")
              .append(com.lifecyclebot.engine.truth.CanonicalIdentityModel6464.statusLine()).append("\n")
            sb.append("  stopLatency:        ")
              .append(com.lifecyclebot.engine.truth.StopLatencyClasses6464.statusLine()).append("\n")
              .append("  signed tx identity (8085): ").append(try { com.lifecyclebot.network.SignedTxLedger8085.statusLine() } catch (_: Throwable) { "unavailable" }).append("\n")
              .append("  sell spine (8144): ").append(try { com.lifecyclebot.engine.sell.SellRouteSpine8144.statusLine8144() + " | endpoints " + com.lifecyclebot.engine.sell.SellRouteEndpoint8144.statusLine8144() } catch (_: Throwable) { "unavailable" }).append("\n")
              .append("  paper parity (8223): ").append(try { com.lifecyclebot.engine.truth.PaperExitLatency8223.statusLine8223() + " " + com.lifecyclebot.engine.truth.PaperUniverseParity8223.statusLine8223() } catch (_: Throwable) { "unavailable" }).append("\n")
            sb.append("  rootCauseTtl:       ")
              .append(com.lifecyclebot.engine.truth.RootCauseTtl6464.statusLine()).append("\n")
            sb.append("  authorityVersion:   ")
              .append(com.lifecyclebot.engine.truth.AuthoritySnapshotVersion6464.statusLine()).append("\n")
            sb.append("  terminalMutation:   ")
              .append(com.lifecyclebot.engine.truth.TerminalMutationAuthority6466.statusLine()).append("\n")
            sb.append("  integrityHold:      ")
              .append(com.lifecyclebot.engine.truth.AdvisorIntegrityHold6466.statusLine()).append("\n")
        } catch (_: Throwable) {}

        // V5.0.6544 — independent multichain discovery evidence. This is a
        // projection of DynamicAltTokenRegistry, never a second source of truth.
        try {
            sb.append("\n===== Crypto Universe Discovery (V5.0.6544) =====\n")
            sb.append(com.lifecyclebot.perps.DynamicAltTokenRegistry.discoveryReport6544()).append("\n")
            sb.append("\n===== Cross-Asset Canonical Funnel (V5.0.6567) [CANONICAL CURRENT SESSION] =====\n")
            sb.append(com.lifecyclebot.engine.truth.CanonicalEntryAuthority6540.assetClassFunnelReport6567()).append("\n")
        } catch (_: Throwable) {}

        try {
            sb.append("\n===== Background Runtime Progress (V5.0.6544) =====\n")
            val now6544 = System.currentTimeMillis()
            val bgAges6579 = mutableMapOf<String, Long>()
            listOf("BG_BOT_LOOP_TICK", "BG_SCAN_CB", "BG_INTAKE", "BG_FDG", "BG_EXIT").forEach { key ->
                val count = backgroundProgressCounts6544[key]?.get() ?: 0L
                val last = backgroundProgressLastMs6544[key]?.get() ?: 0L
                val age = if (last > 0L) (now6544 - last).coerceAtLeast(0L) else Long.MAX_VALUE
                bgAges6579[key] = age
                sb.append("  ").append(key).append("=").append(count).append(" lastAgeMs=").append(age).append("\n")
            }
            // V5.0.6579 §P0-a — SPLIT RUNTIME INVARIANT.
            // Operator forensic: BG_INTAKE age 849 ms while BG_SCAN_CB /
            // BG_FDG were ~8.2h stale — an intake-only zombie. Emit the
            // dedicated invariant counter when INTAKE is fresh (<60s) but
            // canonical stages have not advanced in > 10 minutes.
            val intakeAge = bgAges6579["BG_INTAKE"] ?: Long.MAX_VALUE
            val scanAge = bgAges6579["BG_SCAN_CB"] ?: Long.MAX_VALUE
            val fdgAge = bgAges6579["BG_FDG"] ?: Long.MAX_VALUE
            // V5.0.7511 — PumpPortal/probation/hot-warmup intake can
            // legitimately bypass the STARTUP scanner callback while V3/FDG
            // continue to advance. Call the runtime split only when intake is
            // fresh and BOTH downstream witnesses are stale.
            if (intakeAge < 60_000L && scanAge > 600_000L && fdgAge > 600_000L) {
                labelInc("BG_SPLIT_RUNTIME_INTAKE_ZOMBIE_6579")
                sb.append("  ⚠ BG_SPLIT_RUNTIME_INTAKE_ZOMBIE_6579=intakeAge<60s scanAge=${scanAge}ms fdgAge=${fdgAge}ms\n")
                sb.append("     ROOT-CAUSE: intake producer alive while both scan callback and FDG generation are stale.\n")
            }
            sb.append(com.lifecyclebot.engine.BotService.backgroundLivenessSnapshot6544()).append("\n")
        } catch (_: Throwable) {}

        inFlightDump8398 = null
        return ReportBuild9979.end(sb)
    }

    @Volatile private var inFlightDump8398: StringBuilder? = null
    @Volatile private var inFlightDumpStartedMs8398 = 0L
    @Volatile private var inFlightDumpEnteredMs8398 = 0L
    @Volatile var copyThreadStartedMs8398 = 0L
    @Volatile var copyRequestedMs8398 = 0L

    /**
     * V5.0.8398 — the full report built so far by a builder that has not returned, for the watchdog fallback. Null when
     * no build is in flight. The buffer is read while another thread appends, so the tail may be a torn line; that tail
     * is exactly the section still executing.
     */
    fun inFlightDumpPartial8398(nowMs: Long = System.currentTimeMillis()): String? {
        val b = inFlightDump8398 ?: return null
        return try {
            val t = b.toString()
            val tail = t.trimEnd().substringAfterLast('\n').take(160)
            val progress = try { com.lifecyclebot.engine.truth.ExploreShadow8347.progress8398() } catch (_: Throwable) { "exploreShadowStatus[unavailable]" }
            "builderRunningMs=${nowMs - inFlightDumpStartedMs8398} partialChars=${t.length} stalledAfter=\"$tail\"\n" +
                "timeline8398: copyRequestedAgoMs=${if (copyRequestedMs8398 > 0) nowMs - copyRequestedMs8398 else -1} " +
                "copyThreadStartedAgoMs=${if (copyThreadStartedMs8398 > 0) nowMs - copyThreadStartedMs8398 else -1} " +
                "dumpEnteredAgoMs=${if (inFlightDumpEnteredMs8398 > 0) nowMs - inFlightDumpEnteredMs8398 else -1} " +
                "snapshotMs=${inFlightDumpStartedMs8398 - inFlightDumpEnteredMs8398} $progress\n$t"
        } catch (_: Throwable) { null }
    }

    /**
     * V5.0.7718 — the hard rule, measured: bot holdings outside canonical exit
     * scope right now. V5.0.7807 — plus the protective surface coverage is
     * measured against.
     *
     * V5.0.7819 §PAPER_MODE_DOES_NOT_EMPTY_THE_LIVE_WALLET. 5.0.7813 ran PAPER
     * while the LIVE wallet held two bot-bought tokens (BaDjVCpA, gotMd6mp)
     * that nothing managed. The live protective exit stack is scoped to the
     * runtime mode (BotService exit snapshot, HeldPositionSupervisor7246), so in
     * PAPER no live sell runs by design — paper must never sign a live
     * transaction. The heal (LiveCanonicalRecovery6686.trackerHoldings7819) now
     * gives each such holding a protective LIVE owner, which the live exit scope
     * picks up the moment live mode starts; until then the operator is told,
     * by name, in one loud line (Field Manual L407: protective exit paths must
     * be operating — and when they cannot, say so).
     */
    /**
     * V5.0.8253 — the wallet inventory gap the reconciler's examined-rows verdict must not paper over: unmanaged bot
     * holdings (§7718 guard) and funded QUARANTINED canonical rows. Pure read of the two authorities; null when none.
     */
    internal fun inventoryCoverageGap8253(): String? {
        val pk = try { com.lifecyclebot.engine.WalletManager.currentPubkey() } catch (_: Throwable) { "" }
        val unmanaged = try {
            (com.lifecyclebot.engine.sell.LiveExitCoverageGuard7701.assess(pk) as? com.lifecyclebot.engine.sell.LiveExitCoverageGuard7701.Decision.Blocked)
                ?.takeIf { it.reasonCode == "UNMANAGED_BOT_WALLET_HOLDING" }?.mints ?: emptyList()
        } catch (_: Throwable) { emptyList() }
        val quarantined = try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveInventory7807("live")
                .filter { it.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.QUARANTINED }.map { it.mint }
        } catch (_: Throwable) { emptyList() }
        return inventoryCoverageGapLine8253(unmanaged, quarantined)
    }

    /** Pure: the coverage line for [unmanaged] bot mints and funded [quarantined] rows, or null when both are empty. */
    internal fun inventoryCoverageGapLine8253(unmanaged: List<String>, quarantined: List<String>): String? {
        if (unmanaged.isEmpty() && quarantined.isEmpty()) return null
        val parts = mutableListOf<String>()
        if (unmanaged.isNotEmpty()) parts += "unmanagedBotMints=${unmanaged.size}[${unmanaged.take(4).joinToString(",") { it.take(8) }}]"
        if (quarantined.isNotEmpty()) parts += "fundedQuarantined=${quarantined.size}[${quarantined.take(4).joinToString(",") { it.take(8) }}]"
        return parts.joinToString(" ")
    }

    private fun botBuyCoverageSection7819(): String {
        val pk7718 = try { com.lifecyclebot.engine.WalletManager.currentPubkey() } catch (_: Throwable) { "" }
        val evidence9466 = ArrayList<String>()
        val d7718 = com.lifecyclebot.engine.sell.LiveExitCoverageGuard7701.assessWithEvidence9466(pk7718, evidence9466)
        val unmanaged7819: List<String> = (d7718 as? com.lifecyclebot.engine.sell.LiveExitCoverageGuard7701.Decision.Blocked)
            ?.takeIf { it.reasonCode == "UNMANAGED_BOT_WALLET_HOLDING" }?.mints ?: emptyList()
        val line7718 = when (d7718) {
            is com.lifecyclebot.engine.sell.LiveExitCoverageGuard7701.Decision.Blocked ->
                if (d7718.reasonCode == "UNMANAGED_BOT_WALLET_HOLDING")
                    "VIOLATION unmanagedBotMints=${d7718.mints.size} mints=${d7718.mints.joinToString(",") { it.take(8) }.take(120)} (heal kicked; see Wallet adoption line)"
                else "UNKNOWN ${d7718.reasonCode}"
            else -> "OK no actionable bot inventory coverage gap; see per-mint evidence"
        }
        val prot7807 = try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveInventory7807("live")
        } catch (_: Throwable) { emptyList() }
        val sb = StringBuilder()
        sb.append("  Bot-buy coverage (§7718):     ").append(line7718)
            .append(" protectiveInventory7807=${prot7807.size} fundedQuarantined7807=${prot7807.count { it.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.QUARANTINED }}")
            .append("\n")
        for (line9466 in evidence9466) sb.append("  Bot inventory evidence (§9466): ").append(line9466).append("\n")
        val healEvidence9466 = com.lifecyclebot.engine.LiveCanonicalRecovery6686.healEvidenceLines9466()
        if (healEvidence9466.isNotBlank()) sb.append(healEvidence9466).append("\n")
        val paper7819 = try { RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false }
        if (paper7819) sb.append(paperModeLiveHoldingsAlarm7819(unmanaged7819, prot7807.map { it.mint }.distinct()))
        return sb.toString()
    }

    /** V5.0.7819 — the operator line for live wallet risk the PAPER runtime will not trade. "" when none. */
    internal fun paperModeLiveHoldingsAlarm7819(unmanagedMints: List<String>, protectedLiveMints: List<String>): String {
        val sb = StringBuilder()
        if (unmanagedMints.isNotEmpty()) {
            sb.append("  ⚠ LIVE WALLET HAS ${unmanagedMints.size} UNMANAGED BOT HOLDINGS — runtime is PAPER, live exits do not run; " +
                "switch to live or sell manually: ${unmanagedMints.take(6).joinToString(",")}\n")
        }
        val idle7819 = protectedLiveMints.filter { it !in unmanagedMints }
        if (idle7819.isNotEmpty()) {
            sb.append("  ⚠ LIVE WALLET HAS ${idle7819.size} BOT HOLDINGS UNDER PROTECTIVE LIVE OWNERSHIP_7819 — runtime is PAPER, live exits idle until live starts; " +
                "switch to live or sell manually: ${idle7819.take(6).joinToString(",")}\n")
        }
        if (sb.isNotEmpty()) labelInc("PAPER_MODE_LIVE_WALLET_HOLDINGS_ALARM_7819")
        return sb.toString()
    }

    /** Reset all counters — operator-triggered "fresh capture" for export. */
    fun reset() {
        phaseCounts.clear()
        canonicalBuySeen7863.clear()
        executionCounterStart7863 = System.currentTimeMillis()
        phaseAllow.clear()
        phaseBlock.clear()
        verdictCounts.clear()
        labelCounts.clear()
        // V5.0.6739 §COUNTER_PARITY_RESET_PAIR — 5.0.6738 runtime dump
        // showed `Counter parity: FAIL paperOk=356 rows=113`. Root cause
        // is in this method: `labelCounts.clear()` above wipes
        // `TRADEJRNL_REC_PAPER` (the row-count denominator), but the
        // paired paper-OK atomics (execPaperBuyOk / execPaperSellOk /
        // execPaperPartialOk) survive the reset because the previous
        // implementation only cleared them from `resetModeCountersForRuntime`.
        // After an operator-triggered "fresh capture", the atomics keep
        // their lifetime totals while the row-count restarts from zero,
        // so parity fails forever until a mode-flip happens. Both sides
        // of the parity check MUST reset together.
        execPaperBuyOk.set(0L)
        execPaperSellOk.set(0L)
        execPaperPartialOk.set(0L)
        // Live-side counters are paired with `TRADEJRNL_REC_LIVE` in the
        // same way — reset them here too so live parity checks (added by
        // 6647 acceptance windows) survive a "fresh capture".
        execLiveBuyOk.set(0L); execLiveSellOk.set(0L)
        execLiveBuyFail.set(0L); execLiveSellFail.set(0L)
        execLiveAttempt.set(0L); execPaperAttempt.set(0L)
        execLiveSellPendingFinality.set(0L)
        intakeBySource.clear()
        laneEvalCounts.clear()
        laneEvalShadowReadOnlyCounts.clear()
        laneEvalSuppressedCounts.clear()
        fdgPathCounts.clear()
        fdgSuppressedPathCounts.clear()
        backgroundProgressCounts6544.clear()
        backgroundProgressLastMs6544.clear()
        blockReasonCounts.clear()
        v3RejectReasonCounts.clear()
        symbolIntakeCounts.clear()
        anrStackCounts.clear()
        anrHintCount.set(0)
        anrSamplesTaken.set(0)
        maxFrameGapMs.set(0L)
        totalFrameStallMs.set(0L)
        startedAtMs.set(System.currentTimeMillis())
        ring.clear()
        ringSize.set(0)
        recentExecs.clear()
        recentExecsSize.set(0)
        recentCycleMsSamples.clear()
        recentCycleMsSize.set(0)
        totalCycleMs.set(0L)
        cycleCount.set(0L)
        maxCycleMs.set(0L)
    }

    // ════════════════════════════════════════════════════════════════
    // Internals
    // ════════════════════════════════════════════════════════════════

    private fun bump(map: ConcurrentHashMap<String, AtomicLong>, key: String) {
        var c = map[key]
        if (c == null) {
            c = map.computeIfAbsent(key) { AtomicLong(0L) }
        }
        c.incrementAndGet()
    }

    /** V5.9.1321 — public label-bump helper for FdgRouteVerdict + future modules.
     *  Routes through `labelCounts` so the snapshot dump picks it up automatically. */
    fun labelInc(key: String) {
        AllocOwner9462.noteThread9462()   // V5.0.9462 — every thread that counts a label is charged its own bytes (meter windows only)
        if (!attached) return
        // V5.0.8144 — some labels carry a mint or free text: past the cap a NEW key counts into one overflow label.
        bump(labelCounts, if (labelCounts.size >= LABEL_KEY_CAP_8144 && !labelCounts.containsKey(key)) "LABEL_KEY_OVERFLOW_8144" else key)
    }

    /** V5.0.8144 — distinct label keys kept (each ~150 B); census reads [labelKeyCount8144]. */
    const val LABEL_KEY_CAP_8144 = 20_000
    fun labelKeyCount8144(): Int = labelCounts.size

    private fun appendExitAudit9497(sb: StringBuilder) {
        sb.append("  Risk clock (§6454):           ").append(
            com.lifecyclebot.engine.truth.CanonicalRiskClock6454.statusLine()
        ).append("\n")
        sb.append("  Wall-clock reconciler (§6454):").append(
            com.lifecyclebot.engine.truth.WallClockReconciler6454.statusLine()
        ).append("\n")
        sb.append("  Position state ledger (§6454):").append(
            com.lifecyclebot.engine.truth.PositionStateLedger6454.statusLine()
        ).append("\n")
        sb.appendLine("  Live trail marks (§9497) mint|position|entryMs|generation|basisEpoch (0 clock = absent, breach does not prove dispatch or fill)" +
            RunnerDoctrine8584.trailReport9497())
        sb.appendLine("  Recent exit decisions (§9498) per lot and rule, process only, 0 = unknown, label status never authorizes a sale")
        sb.appendLine(DecisionReasons8031.report9498())
        // The short status line truncates after a few events. Keep the complete bounded history here.
        sb.appendLine("  Verified floor observations " + HeldProtectionEvidence.marks.report())
        sb.appendLine("  Floor changes and offers " + LiveProfitLock9499.report())
        sb.appendLine("  Runner quarter refusals " + RunnerBankRefusals.report())
        sb.appendLine("  Protective requests (§9497) " + ExitAudit9497.requests.report())
        sb.appendLine("  LIVE reservations (§9497) " + ExitAudit9497.reservations.report())
        sb.append("  Sell qty boundary (§6459):    ").append(
            com.lifecyclebot.engine.truth.SellQuantityBoundary6459.statusLine()
        ).append("\n")
    }

    /** V5.0.8144 — the chain reconcile line, outside dumpText (ART method budget). */
    private fun appendReconcile8144(sb: StringBuilder) {
        sb.append("  Chain reconcile (§8144): ").append(try { ReconcileRunner8144.statusLine8144() } catch (_: Throwable) { "unavailable" }).append('\n')
    }

    /** V5.0.8087 — add [n] to a label at once (per-mint counts from one batch). */
    fun labelAdd(key: String, n: Long) {
        if (!attached || n <= 0L) return
        labelCounts.computeIfAbsent(key) { AtomicLong(0L) }.addAndGet(n)
    }

    /**
     * V5.0.7156 — read a family of labels by prefix.
     *
     * The snapshot prints the top N labels and hides the rest; on the
     * operator's 5.0.7155 run that tail held ~1300 counters. Repeatedly the
     * one counter that answers a question has BEEN there and been invisible —
     * the per-consumer bridge refusals before 7154, the 6636 cause split
     * before 7152, and now the crypto trader's per-route refusal. A section
     * that knows which family it needs should be able to print it rather
     * than hope it ranks.
     */
    /**
     * V5.0.7214 — read ONE label by exact key, returning 0 when absent.
     *
     * [labelsWithPrefix7156] answers "which keys in this family exist", which
     * is the wrong question for a pinned counter: a family read returns an
     * empty map both when the counter is zero and when it was never created,
     * and the report then prints nothing, which is indistinguishable from the
     * top-N truncation that hid 820 counters on the 5.0.7212 snapshot. A pinned
     * line must print a number every time.
     *
     * Private: the pinned-counter block in this file is the only consumer, and
     * `labelsWithPrefix7156` stays the cross-module read so a caller elsewhere
     * cannot start treating one label as an authority.
     */
    private fun labelValue7214(key: String): Long =
        try { labelCounts[key]?.get() ?: 0L } catch (_: Throwable) { 0L }

    fun labelsWithPrefix7156(prefix: String): Map<String, Long> {
        if (prefix.isBlank()) return emptyMap()
        return try {
            labelCounts.entries
                .filter { it.key.startsWith(prefix) }
                .associate { it.key to it.value.get() }
        } catch (_: Throwable) { emptyMap() }
    }

    /**
     * V5.0.6626 §RUNTIME_LOOP_UNCHOKE §2 — public read of the rolling
     * average cycle-time in ms, used by AdaptiveTicketTtl6626 to size
     * PAPER execution-ticket TTL against actual loop tempo. Uses the
     * lifetime average when available (already tracked by the cycle
     * counters). Returns 0L if no cycle has been recorded yet.
     */
    fun rollingAvgCycleMs6626(): Long {
        val n = cycleCount.get()
        if (n <= 0L) return 0L
        val t = totalCycleMs.get()
        return t / n
    }

    /** V5.0.6312 — public read of a specific label counter for the live-entry safety-hold sampler. */
    fun labelCountSnapshot(key: String): Long {
        return try { labelCounts[key]?.get() ?: 0L } catch (_: Throwable) { 0L }
    }

    /**
     * V5.0.6607 §REPAIR_C_AUDIT_PREFIX_MATCH (operator directive Feb 2026).
     *   AcceptanceInvariantAudit6441 needs to enumerate every label matching
     *   a prefix (e.g. `CANONICAL_SIZING_BRIDGE_6532|CLASS=STOCK|LANE=`)
     *   because specialists emit lane suffixes (STOCK_SPOT / STOCK_LEV /
     *   PERPS_SOLUSDT) that the audit's hard-coded lane list never matched.
     *   Returns key→count for every label whose key starts with [prefix].
     */
    fun labelSnapshotByPrefix6607(prefix: String): Map<String, Long> {
        return try {
            labelCounts.entries.asSequence()
                .filter { it.key.startsWith(prefix) }
                .associate { it.key to (it.value.get()) }
        } catch (_: Throwable) { emptyMap() }
    }

    // V5.9.1378 (P0 #9) — record an MFE observation for [lane]: the peak gain reached
    // and the realized close pnl (both %). Accumulated as fixed-point x100 sums.
    fun recordMfe(lane: String, peakPct: Double, realizedPct: Double) {
        if (!attached) return
        try {
            val arr = mfeByLane.getOrPut(lane) { LongArray(3) }
            synchronized(arr) {
                arr[0] += (peakPct * 100.0).toLong()
                arr[1] += (realizedPct * 100.0).toLong()
                arr[2] += 1L
            }
        } catch (_: Throwable) {}
    }

    private fun appendEvent(ev: Event) {
        ring.addLast(ev)
        if (ringSize.incrementAndGet() > RING_CAP) {
            ring.pollFirst()
            ringSize.decrementAndGet()
        }
    }

    @Suppress("unused")
    private fun nowElapsed(): Long = SystemClock.elapsedRealtime()

    /** V5.0.8094 — candidate-mark freshness and live sizing lines (outside dumpText: a pinned method may only shrink). */
    private fun append8094(sb: StringBuilder) {
        try { sb.append("  Candidate marks (§8094):      ").append(com.lifecyclebot.engine.truth.CandidateMarkFresh8094.statusLine()).append("\n") } catch (_: Throwable) {}
        try { sb.append("  Live sizing (§8094):          ").append(com.lifecyclebot.engine.truth.LiveSizeTarget8094.statusLine()).append("\n") } catch (_: Throwable) {}
    }
}

// The doctor only reads the newest 200 events. Keep the ring's weakly consistent
// iteration, then restore chronological order without copying a health report.
internal fun <T> doctorTail(events: java.util.concurrent.ConcurrentLinkedDeque<T>): List<T> {
    val tail = ArrayList<T>(200)
    val it = events.descendingIterator()
    while (tail.size < 200 && it.hasNext()) tail.add(it.next())
    tail.reverse()
    return tail
}
