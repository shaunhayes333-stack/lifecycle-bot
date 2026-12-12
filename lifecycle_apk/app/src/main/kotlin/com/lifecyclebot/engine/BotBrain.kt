package com.lifecyclebot.engine

import com.lifecyclebot.network.SharedHttpClient

import android.content.Context
import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.data.ConfigStore
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlin.math.*
import java.util.concurrent.ConcurrentHashMap   // V5.9.826: thread-safe counters

/**
 * BotBrain — the self-learning engine
 * ═══════════════════════════════════════════════════════════════════════
 *
 * Three layers of learning, each with a different time horizon:
 *
 * LAYER 1 — Statistical pattern recognition (runs every 20 trades)
 * ──────────────────────────────────────────────────────────────────
 * Analyses the local database. No external calls. Instant.
 * Tracks win rates per signal combination and directly adjusts
 * strategy thresholds in BotConfig based on what's working.
 *
 * Examples of what it learns:
 *   - "BULL_FAN + pumping phase → 78% win rate over 32 trades → lower entry threshold by 5"
 *   - "reclaim_attempt + FLAT EMA → 28% win rate → raise entry threshold by 8"
 *   - "DEX_TRENDING source → 61% win rate, average +94% → boost discovery score"
 *   - "held > 45 mins on RANGE_TRADE → exits too late → tighten trailing stop"
 *
 * LAYER 2 — Groq LLM pattern analysis (runs every 50 trades or weekly)
 * ──────────────────────────────────────────────────────────────────────
 * Sends a structured summary of recent trades to Groq (llama-3.1-70b-versatile).
 * Asks it to identify patterns, explain what's working vs failing, and
 * suggest specific parameter changes. Returns structured JSON.
 * Falls back gracefully if no key or rate limited.
 *
 * LAYER 3 — Regime detection (runs every poll cycle)
 * ──────────────────────────────────────────────────
 * Real-time market regime classifier. Detects if the broader Solana
 * market is bullish, bearish, sideways, or high-volatility. Adjusts
 * entry thresholds globally — be more selective in bear regimes,
 * more aggressive in bull regimes.
 *
 * PARAMETER ADJUSTMENTS:
 * ─────────────────────────────────────────────────────────────────────
 * The brain only adjusts parameters within safe bounds. It can never:
 *   - Lower entry threshold below 35 (stops junk entries)
 *   - Raise entry threshold above 70 (stops missing real moves)
 *   - Reduce stop loss below 5% (minimum protection)
 *   - Change more than 3 parameters at once (prevents thrashing)
 *   - Make changes on fewer than 10 trades per signal (not enough data)
 *
 * All changes are logged to param_history in the database.
 * The UI shows exactly what the brain changed and why.
 */
class BotBrain(
    private val ctx: Context,
    private val db: TradeDatabase,
    private val cfg: () -> BotConfig,
    private val onLog: (String) -> Unit,
    private val onParamChanged: (String, Double, Double, String) -> Unit,
) {
    private val scope  = CoroutineScope(Dispatchers.IO + SupervisorJob() + com.lifecyclebot.engine.AllocOwner9462.of("BotBrain"))
    private val http   = SharedHttpClient.builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // ── Learned parameter overrides ───────────────────────────────────
    // These start at 0 (no adjustment) and drift based on what the bot learns.
    // Applied on top of config values — config is the baseline, brain is the delta.
    @Volatile var entryThresholdDelta: Double  = 0.0   // + means stricter
    @Volatile var exitThresholdDelta: Double   = 0.0   // + means easier to exit
    @Volatile var regimeBullMult: Double       = 1.0   // size multiplier in bull regime
    @Volatile var regimeBearMult: Double       = 1.0   // size multiplier in bear regime
    @Volatile var phaseBoosts: Map<String, Double> = emptyMap()  // phase → entry score delta
    @Volatile var sourceBoosts: Map<String, Double> = emptyMap() // source → discovery score delta
    @Volatile var currentRegime: String        = "UNKNOWN"
    @Volatile var lastAnalysis: String         = "No analysis yet — needs 20+ trades"
    @Volatile var totalTradesAnalysed: Int     = 0
    @Volatile var lastLlmInsight: String       = ""

    // V5.9.58: Drought watchdog — track when the last BUY fired so the
    // brain can actively loosen its own entry gate if it has locked the
    // scanner out of the market. User reported "buys dry up" after long
    // runs; this self-heals without waiting for a new trade outcome.
    @Volatile var lastBuyMs: Long = 0L
    @Volatile private var lastDroughtNudgeMs: Long = 0L
    private val DROUGHT_CHECK_MS = 60_000L          // check once a minute
    private val DROUGHT_TRIGGER_MS = 10 * 60_000L   // no-buy for 10 min = choke
    private val DROUGHT_NUDGE_STEP = 1.5            // ease threshold by this much per nudge

    /** Called from the Executor when a BUY is actually placed. */
    fun onBuyFired() { lastBuyMs = System.currentTimeMillis() }

    /**
     * Called from the scanner hot path (cheap, gated). If no BUY has fired
     * for DROUGHT_TRIGGER_MS and our entryThresholdDelta is stricter than
     * neutral, ease it gently toward 0 until something starts firing.
     */
    fun maybeEaseDrought() {
        val now = System.currentTimeMillis()
        if (now - lastDroughtNudgeMs < DROUGHT_CHECK_MS) return
        lastDroughtNudgeMs = now
        if (lastBuyMs == 0L) return   // no baseline yet — wait for first buy
        val sinceBuy = now - lastBuyMs
        if (sinceBuy < DROUGHT_TRIGGER_MS) return
        if (entryThresholdDelta <= 0.0) return  // already loose or negative — leave alone
        val before = entryThresholdDelta
        entryThresholdDelta = (entryThresholdDelta - DROUGHT_NUDGE_STEP).coerceAtLeast(0.0)
        onLog("🧠 Drought watchdog: no buy for ${sinceBuy / 60_000}min — easing entry delta ${"%+.1f".format(before)} → ${"%+.1f".format(entryThresholdDelta)}")
    }

    // ── ADAPTIVE HARD BLOCK THRESHOLDS ───────────────────────────────────
    // These thresholds are learned from trade outcomes.
    // Start with defaults and adjust based on what actually causes losses.
    
    /** Rugcheck score threshold - tokens below this are blocked */
    @Volatile var learnedRugcheckThreshold: Int = 15  // Default: block ≤15
    
    /** Minimum buy pressure % - below this is extreme sell pressure */
    @Volatile var learnedMinBuyPressure: Double = 15.0  // Default: block <15%
    
    /** Max top holder % - above this is rug risk */
    @Volatile var learnedMaxTopHolder: Double = 70.0  // Default: block >70%
    
    /** Min liquidity USD - below this can't trade effectively */
    @Volatile var learnedMinLiquidity: Double = 100.0  // Default: block <$100
    
    /** Whether thresholds are "locked in" (high confidence from sufficient data) */
    @Volatile var thresholdsLocked: Boolean = false
    
    // ═══════════════════════════════════════════════════════════════════════
    // DECAYING THRESHOLD BUCKETS
    // 
    // Instead of simple counters, we store weighted values that decay over time.
    // Bad patterns (losses) decay FASTER than good patterns (wins).
    // This allows the bot to "forget" early mistakes while retaining proven wins.
    // ═══════════════════════════════════════════════════════════════════════
    
    data class DecayingBucket(
        var weightedWins: Double = 0.0,
        var weightedLosses: Double = 0.0,
        var lastUpdateTime: Long = System.currentTimeMillis(),
        var sampleCount: Int = 0,
    ) {
        val totalWeight: Double get() = weightedWins + weightedLosses
        val lossRate: Double get() = if (totalWeight > 0) weightedLosses / totalWeight else 0.0
        val winRate: Double get() = if (totalWeight > 0) weightedWins / totalWeight else 0.0
    }
    
    // Decaying buckets for threshold learning
    private val rugcheckBuckets = mutableMapOf<Int, DecayingBucket>()    // score bucket → decaying stats
    private val pressureBuckets = mutableMapOf<Int, DecayingBucket>()    // pressure bucket → decaying stats
    private val topHolderBuckets = mutableMapOf<Int, DecayingBucket>()   // holder% bucket → decaying stats
    // V5.9.831 (A5) — liquidity tier + pnl magnitude buckets. learnThreshold
    // accepted both as params and dropped them on the floor for months.
    private val liquidityBuckets = mutableMapOf<Int, DecayingBucket>()   // liq tier → decaying stats
    private val pnlMagBuckets = mutableMapOf<Int, DecayingBucket>()      // pnl magnitude bucket → decaying stats
    
    // Legacy counters (kept for backwards compatibility)
    private val rugcheckLosses = ConcurrentHashMap<Int, Int>()  // score bucket → loss count
    private val rugcheckWins = ConcurrentHashMap<Int, Int>()    // score bucket → win count
    private val pressureLosses = ConcurrentHashMap<Int, Int>()  // pressure bucket → loss count
    private val pressureWins = ConcurrentHashMap<Int, Int>()    // pressure bucket → win count
    private val topHolderLosses = ConcurrentHashMap<Int, Int>() // holder% bucket → loss count
    private val topHolderWins = ConcurrentHashMap<Int, Int>()   // holder% bucket → win count

    // ══════════════════════════════════════════════════════════════════
    // ROLLING MEMORY SYSTEM
    // Split into global (long-term) and recent (current market) memory
    // Recent trades have higher weight for adaptive behavior
    // ══════════════════════════════════════════════════════════════════
    
    companion object {
        const val RECENT_MEMORY_SIZE = 200      // Last 200 trades = high weight
        const val GLOBAL_MEMORY_SIZE = 2000     // Long-term pattern storage
        const val RECENT_WEIGHT = 0.7           // 70% weight to recent memory
        const val GLOBAL_WEIGHT = 0.3           // 30% weight to global memory
        const val DECAY_HALF_LIFE = 50          // Trades until weight halves
        
        // ═══════════════════════════════════════════════════════════════════
        // TRADE QUALITY WEIGHTING - Prevents garbage data from polluting learning
        // 
        // LIVE trades:           3.0x weight (real money validation)
        // PAPER_BENCHMARK:       1.0x weight (would pass live rules = quality data)
        // PAPER_EXPLORATION:     0.3x weight (bypassed rules = weak signal)
        //
        // This ensures at maturity, the brain is trained primarily on
        // trades that would have passed strict live rules.
        // ═══════════════════════════════════════════════════════════════════
        const val LIVE_TRADE_WEIGHT = 3.0
        const val BENCHMARK_TRADE_WEIGHT = 1.0
        const val EXPLORATION_TRADE_WEIGHT = 0.3  // Exploration = 30% weight (mostly noise)
        
        // ═══════════════════════════════════════════════════════════════════
        // DECAY & MINIMUM SAMPLE SIZE CONSTANTS
        // ═══════════════════════════════════════════════════════════════════
        
        /** Minimum trades in a bucket before it influences thresholds */
        const val MIN_SAMPLE_SIZE = 8
        
        /** Minimum total trades before ANY threshold adjustment */
        const val MIN_TRADES_FOR_LEARNING = 30
        
        /** Decay rate for threshold buckets (per hour) - bad patterns decay faster */
        const val LOSS_DECAY_RATE_PER_HOUR = 0.02    // Losses decay 2% per hour
        const val WIN_DECAY_RATE_PER_HOUR = 0.005    // Wins decay 0.5% per hour (slower)
        
        /** Hours after which old data is heavily discounted */
        const val STALE_DATA_HOURS = 72.0           // 3 days = stale
        
        /** Confidence required before locking in a learned threshold */
        const val THRESHOLD_LOCK_CONFIDENCE = 0.75   // 75% confidence needed
    }
    
    /**
     * Trade record for memory storage with timestamp for decay calculation
     * 
     * ENHANCED (Mar 2026): Added execution quality metrics:
     * - holdTimeMinutes: How long we held (fast pumps vs slow builds)
     * - maxGainPct: Peak P&L during hold (to detect "left on table")
     * - exitReason: Why we exited (profit target, stop loss, distribution, etc.)
     * - tokenAgeMinutes: How old the token was at entry
     */
    data class MemoryTrade(
        val timestamp: Long,
        val isWin: Boolean,
        val pnlPct: Double,
        val phase: String,
        val emaFan: String,
        val source: String,
        val rugcheckScore: Int,
        val buyPressure: Double,
        val topHolderPct: Double,
        val liquidityUsd: Double,
        // NEW: Execution quality metrics
        val holdTimeMinutes: Double = 0.0,    // How long we held
        val maxGainPct: Double = 0.0,         // Peak P&L (highest point)
        val leftOnTablePct: Double = 0.0,     // maxGain - pnlPct (exit quality)
        val exitReason: String = "",          // Why we exited
        val tokenAgeMinutes: Double = 0.0,    // Token age at entry
    )
    
    // Recent memory - last N trades, high weight, adapts quickly
    private val recentMemory = ArrayDeque<MemoryTrade>(RECENT_MEMORY_SIZE + 10)
    
    // Global memory - long-term patterns, lower weight, stable knowledge
    private val globalMemory = ArrayDeque<MemoryTrade>(GLOBAL_MEMORY_SIZE + 10)
    
    // Aggregated stats from both memories (computed periodically)
    data class MemoryStats(
        val recentWinRate: Double = 0.0,
        val globalWinRate: Double = 0.0,
        val blendedWinRate: Double = 0.0,
        val recentAvgPnl: Double = 0.0,
        val globalAvgPnl: Double = 0.0,
        val recentTradeCount: Int = 0,
        val globalTradeCount: Int = 0,
        val topPhases: List<Pair<String, Double>> = emptyList(),      // phase → win rate
        val topSources: List<Pair<String, Double>> = emptyList(),     // source → win rate
        val dangerZones: List<String> = emptyList(),                   // patterns to avoid
    )
    
    @Volatile var memoryStats: MemoryStats = MemoryStats(
        recentWinRate = 0.0, globalWinRate = 0.0, blendedWinRate = 0.0,
        recentAvgPnl = 0.0, globalAvgPnl = 0.0,
        recentTradeCount = 0, globalTradeCount = 0,
        topPhases = emptyList(), topSources = emptyList(), dangerZones = emptyList()
    )

    private var lastStatAnalysisTrades = 0
    @Volatile private var analysisRunning = false
    private var lastLlmAnalysisTrades  = 0

    // ── Bad behaviour registry ────────────────────────────────────────
    // In-memory cache of confirmed/suppressed patterns.
    // Updated after every statistical analysis. Applied before every entry.
    // Key = featureKey (e.g. "phase=dying+ema=BEAR_FAN")
    // Value = suppression strength (0-100 pts subtracted from entry score)
    @Volatile var suppressedPatterns: Map<String, Double> = emptyMap()
    @Volatile var badBehaviourLog: List<BadBehaviourEntry> = emptyList()
    @Volatile var totalSuppressedPatterns: Int = 0

    // ── Start / Stop ──────────────────────────────────────────────────

    fun start() {
        // Restore learned state from database before the first trade
        // so the brain doesn't reset to zero on every restart
        restoreFromDatabase()
        loadThresholdsFromPrefs()  // Load adaptive thresholds
        loadMemoryFromPrefs()      // Load rolling memory system
        scope.launch { brainLoop() }
        onLog("🧠 BotBrain online — self-learning active " +
              "(entry delta ${String.format("%+.1f", entryThresholdDelta)}, " +
              "regime mult ${String.format("%.2f", regimeBullMult)}×, " +
              "rugcheck≤$learnedRugcheckThreshold, " +
              "memory[${recentMemory.size}/${globalMemory.size}])")
    }

    /**
     * Restore learned state from the trade database.
     * Called once on start — rebuilds thresholds, boosts, and regime mult
     * from all trades seen so far so learning survives restarts.
     * 
     * NOTE: Scratch trades (isWin == null) are excluded from learning calculations.
     */
    private fun restoreFromDatabase() {
        try {
            val allTrades = db.getRecentTrades(500)
            // Filter out scratch trades - only learn from meaningful outcomes
            val trades = allTrades.filter { it.isWin != null }
            
            // Don't apply strict thresholds if we don't have enough data
            if (trades.size < 20) {
                onLog("🧠 Bootstrap mode: only ${trades.size} trades, keeping loose thresholds")
                entryThresholdDelta = -5.0  // Start loose
                return
            }
            
            totalTradesAnalysed = trades.size

            val wr = if (trades.isEmpty()) 0.5 else trades.count { it.isWin == true }.toDouble() / trades.size  // V5.9.185: guard

            // Restore entry threshold delta from overall win rate
            // WIDE learning scope - don't allow strictness until LOTS of data
            // V5.9.58: User reported scanner "chokes" after long runs
            // — buys dry up because entryThresholdDelta compounds toward
            // +15 and combines with phase/source/mood penalties to push
            // the effective threshold to ~69/72, starving every candidate.
            // Halving the strictness ceiling keeps the bot adaptive but
            // prevents it from locking itself out of the market.
            val maxStrictness = when {
                trades.size < 100 -> 0.0    // NO tightening with <100 trades
                trades.size < 300 -> 2.0    // Was 3.0
                trades.size < 500 -> 3.5    // Was 5.0
                trades.size < 750 -> 5.0    // Was 8.0
                trades.size < 1000 -> 6.5   // Was 10.0
                else -> 8.0                 // Was 15.0 — hard ceiling
            }
            
            entryThresholdDelta = when {
                wr >= 0.80 -> -6.0
                wr >= 0.72 -> -3.0
                wr >= 0.65 ->  0.0
                wr >= 0.50 ->  3.0
                else       ->  8.0
            }.coerceAtMost(maxStrictness)

            // Restore regime multiplier - but don't punish sizing until we have lots of data
            val baseRegimeMult = when {
                wr >= 0.80 -> 1.40
                wr >= 0.72 -> 1.20
                wr >= 0.65 -> 1.00
                else       -> 0.80
            }
            // WIDE scope - don't reduce sizing until we have enough data
            regimeBullMult = when {
                trades.size < 200 -> baseRegimeMult.coerceAtLeast(1.0)   // No reduction with <200 trades
                trades.size < 500 -> baseRegimeMult.coerceAtLeast(0.95) // Min 0.95x with <500 trades
                trades.size < 750 -> baseRegimeMult.coerceAtLeast(0.90) // Min 0.9x with <750 trades
                else -> baseRegimeMult  // Full range after 750 trades
            }

            // Restore phase boosts from phase win rates
            val newPhaseBoosts = mutableMapOf<String, Double>()
            trades.groupBy { it.entryPhase }.forEach { (phase, pt) ->
                if (pt.size >= 8) {
                    val pWr = pt.count { it.isWin == true }.toDouble() / pt.size
                    newPhaseBoosts[phase] = when {
                        pWr >= 0.75 -> 5.0
                        pWr <= 0.40 -> -8.0
                        else        ->  0.0
                    }
                }
            }
            phaseBoosts = newPhaseBoosts

            // Restore source boosts.
            //
            // V5.0.6856 §RESTORE_PATH_SIGNED_SOURCE_BOOSTS_BACKWARDS — this block
            // used the phase convention instead of the source convention, and the
            // two are OPPOSITE in this class:
            //   phaseBoosts is an entry-THRESHOLD delta, so negative = good. Line
            //     1443 reads `phaseBoost >= 5.0 -> mult *= 1.2  // Winning phase`.
            //   sourceBoosts is a discovery-SCORE delta, so positive = good. Line
            //     1449 reads `sourceBoost >= 10.0 -> mult *= 1.15 // Good source`,
            //     the live update at 1265 assigns +10 for wr>=0.70 and -10 below
            //     0.50, and the memory-stats update at 2162 assigns +10/-15 the
            //     same way.
            // Written as it was, a source with >=70% win rate was restored to -3.0
            // and a source with <=45% win rate to +5.0 — exactly inverted. The
            // block was evidently copy-adapted from the phase block directly above
            // without flipping the sign to match what a source boost means.
            //
            // The damage lands on discovery, every boot: SolanaMarketScanner's
            // getAISourceBoost buckets at +/-5/10/15, so the restored -3.0 rounded
            // a PROVEN source down to no boost at all, while the restored +5.0 gave
            // a sub-45%-WR bleeder a real +5 discovery-score boost — until enough
            // live closes overwrote the map. shouldSkipTrade's `sourceBoost <= -20`
            // risk factor could never fire from a restore either.
            //
            // Signs and magnitudes now match the other two writers and the readers'
            // thresholds, so a restored boost can actually reach the buckets that
            // read it.
            val newSourceBoosts = mutableMapOf<String, Double>()
            trades.groupBy { it.source }.forEach { (src, st) ->
                if (st.size >= 8) {
                    val sWr = st.count { it.isWin == true }.toDouble() / st.size
                    val boost = when {
                        sWr >= 0.70 -> 10.0
                        sWr >= 0.60 -> 5.0
                        sWr <= 0.30 -> -15.0
                        sWr <= 0.45 -> -10.0
                        else -> 0.0
                    }
                    if (boost != 0.0) newSourceBoosts[src] = boost
                }
            }
            sourceBoosts = newSourceBoosts

            // Restore suppressed patterns from bad_behaviour table
            evaluateBadBehaviours()

            onLog("🧠 Brain restored from ${trades.size} trades: " +
                  "WR ${(wr*100).toInt()}% entry_delta=${String.format("%+.1f", entryThresholdDelta)} " +
                  "regime=${String.format("%.2f", regimeBullMult)}×")
        } catch (e: Exception) {
            onLog("🧠 Brain restore failed (fresh start): ${e.message}")
        }
    }

    fun stop() { 
        // Save rolling memory before stopping
        saveMemoryToPrefs()
        saveThresholdsToPrefs()
        scope.cancel() 
        onLog("🧠 BotBrain stopped — memory saved (${recentMemory.size} recent, ${globalMemory.size} global)")
    }

    // ── Main brain loop ───────────────────────────────────────────────

    private suspend fun brainLoop() {
        while (scope.isActive) {
            try {
                val totalTrades = db.getTotalTrades()
                totalTradesAnalysed = totalTrades

                // Layer 1: Statistical analysis every 20 new trades (non-blocking)
                if (totalTrades - lastStatAnalysisTrades >= 20 && totalTrades >= 10) {
                    lastStatAnalysisTrades = totalTrades
                    if (!analysisRunning) scope.launch {
                        analysisRunning = true
                        try {
                            runStatisticalAnalysis()
                            evaluateBadBehaviours()
                        } finally {
                            analysisRunning = false
                        }
                    }
                }

                // Layer 2: LLM deep analysis every 50 trades
                if (totalTrades - lastLlmAnalysisTrades >= 50 && totalTrades >= 20
                    && cfg().groqApiKey.isNotBlank()) {
                    scope.launch { runLlmAnalysis() }
                    lastLlmAnalysisTrades = totalTrades
                }

                delay(60_000L)  // check every minute
            } catch (e: Exception) {
                onLog("BotBrain error: ${e.message?.take(60)}")
                delay(120_000L)
            }
        }
    }

    // ══════════════════════════════════════════════════════════════════
    // LAYER 1 — Statistical pattern recognition
    // ══════════════════════════════════════════════════════════════════

    private fun runStatisticalAnalysis() {
        val trades = db.getRecentTrades(300)
        if (trades.size < 10) return

        val report = StringBuilder()
        report.appendLine("📊 Brain analysis — ${trades.size} trades")

        val changes = mutableListOf<String>()
        var entryDelta    = 0.0
        var exitDelta     = 0.0
        val newPhaseBoosts = mutableMapOf<String, Double>()
        val newSourceBoosts = mutableMapOf<String, Double>()

        // ── Phase analysis ────────────────────────────────────────────
        val phaseGroups = trades.groupBy { it.entryPhase }
        phaseGroups.forEach { (phase, phaseTrades) ->
            if (phaseTrades.size < 8) return@forEach
            val wr = phaseTrades.count { it.isWin == true }.toDouble() / phaseTrades.size * 100
            val avgPnl = phaseTrades.map { it.pnlPct }.average()
            val expected = 60.0  // baseline expected win rate

            when {
                wr >= 75 && avgPnl > 80 -> {
                    // Excellent — lower threshold to catch more
                    newPhaseBoosts[phase] = 5.0
                    report.appendLine("  ✅ $phase: ${wr.toInt()}% WR avg +${avgPnl.toInt()}% → boost entry")
                    changes.add("$phase score +5")
                }
                wr <= 40 && phaseTrades.size >= 10 -> {
                    // Struggling — raise threshold to be more selective
                    newPhaseBoosts[phase] = -8.0
                    report.appendLine("  ❌ $phase: ${wr.toInt()}% WR → tighten entry")
                    changes.add("$phase score -8")
                }
                else -> {
                    newPhaseBoosts[phase] = 0.0
                }
            }
        }

        // ── Record bad observations for confirmed losing patterns ────────
        // Every time we identify a losing phase/signal combo, we record it
        // to the bad_behaviour table so it accumulates evidence over time.
        phaseGroups.forEach { (phase, phaseTrades) ->
            if (phaseTrades.size < 4) return@forEach
            val wr = phaseTrades.count { it.isWin == true }.toDouble() / phaseTrades.size * 100
            if (wr <= 45.0) {
                phaseTrades.filter { it.isWin == false }.forEach { t ->
                    val key = "phase=${phase}+ema=${t.emaFan}"
                    db.recordBadObservation(
                        featureKey    = key,
                        behaviourType = "ENTRY_SIGNAL",
                        description   = "Entering $phase with ${t.emaFan} EMA — consistently losing",
                        lossPct       = t.pnlPct,
                    )
                }
            }
            // Also record wins to allow recovery
            if (wr >= 60.0) phaseTrades.filter { it.isWin == true }.forEach { t ->
                db.recordGoodObservation("phase=${phase}+ema=${t.emaFan}")
            }
        }

        // ── EMA fan analysis ──────────────────────────────────────────
        val fanGroups = trades.groupBy { it.emaFan }
        fanGroups.forEach { (fan, fanTrades) ->
            if (fanTrades.size < 8) return@forEach
            val wr = fanTrades.count { it.isWin == true }.toDouble() / fanTrades.size * 100
            when {
                fan == "BULL_FAN" && wr >= 70 -> {
                    entryDelta -= 3.0
                    report.appendLine("  📈 BULL_FAN ${wr.toInt()}% WR → reward with lower threshold")
                }
                fan == "FLAT" && wr <= 45 -> {
                    entryDelta += 5.0
                    report.appendLine("  ⚠️ FLAT EMA ${wr.toInt()}% WR → raise threshold")
                }
            }
        }

        // CHANGE 8: Press position sizing on hot streaks
        // When the edge is working, deploy more capital (within SmartSizer caps)
        val overallWr = if (trades.isEmpty()) 50.0 else trades.count { it.isWin == true }.toDouble() / trades.size * 100  // V5.9.185
        val last10Win = trades.takeLast(10).count { it.isWin == true }
        when {
            overallWr >= 80 && trades.size >= 20 -> {
                regimeBullMult = (regimeBullMult * 1.20).coerceAtMost(1.50)
                report.appendLine("  🔥 WR ${overallWr.toInt()}% → pressing size (${(regimeBullMult*100).toInt()}%)")
                changes.add("regime_mult ${(regimeBullMult*100).toInt()}% (hot streak)")
            }
            overallWr >= 72 && last10Win >= 8 -> {
                regimeBullMult = (regimeBullMult * 1.10).coerceAtMost(1.35)
                report.appendLine("  📈 ${last10Win}/10 recent + ${overallWr.toInt()}% WR → size up")
            }
            overallWr <= 45 -> {
                regimeBullMult = (regimeBullMult * 0.85).coerceAtLeast(0.60)
                report.appendLine("  ⚠️ WR ${overallWr.toInt()}% → pulling back size")
                changes.add("regime_mult ${(regimeBullMult*100).toInt()}% (struggling)")
            }
        }

        // ── Source analysis ───────────────────────────────────────────
        val sourceGroups = trades.groupBy { it.source }
        sourceGroups.forEach { (source, srcTrades) ->
            if (srcTrades.size < 5) return@forEach
            val wr = srcTrades.count { it.isWin == true }.toDouble() / srcTrades.size * 100
            val avgPnl = srcTrades.map { it.pnlPct }.average()
            when {
                wr >= 70 -> { newSourceBoosts[source] = +10.0
                    report.appendLine("  🌐 $source: ${wr.toInt()}% WR → boost discovery score") }
                wr <= 40 -> { newSourceBoosts[source] = -15.0
                    report.appendLine("  🔴 $source: ${wr.toInt()}% WR → lower priority") }
                else     -> { newSourceBoosts[source] = 0.0 }
            }
        }

        // Record bad sources
        sourceGroups.forEach { (source, srcTrades) ->
            if (srcTrades.size < 5) return@forEach
            val wr = srcTrades.count { it.isWin == true }.toDouble() / srcTrades.size * 100
            if (wr <= 40.0) {
                srcTrades.filter { it.isWin == false }.forEach { t ->
                    db.recordBadObservation(
                        featureKey    = "source=${source}",
                        behaviourType = "SOURCE",
                        description   = "Source $source has ${wr.toInt()}% win rate — poor signal quality",
                        lossPct       = t.pnlPct,
                    )
                }
            }
        }

        // ── Hold time analysis ────────────────────────────────────────
        val avgHoldWins  = trades.filter { it.isWin == true && it.heldMins > 0 }.map { it.heldMins }.let { if (it.isEmpty()) 0.0 else it.average() }
        val avgHoldLoss  = trades.filter { it.isWin == false && it.heldMins > 0 }.map { it.heldMins }.let { if (it.isEmpty()) 0.0 else it.average() }
        if (avgHoldLoss > avgHoldWins * 1.5 && avgHoldLoss > 10) {
            exitDelta += 3.0
            report.appendLine("  ⏱ Losses held ${avgHoldLoss.toInt()}m vs wins ${avgHoldWins.toInt()}m → tighten exit")
            changes.add("exit threshold +3 (holding losers too long)")
        }

        // Record bad exit timing as a behaviour pattern
        if (avgHoldLoss > avgHoldWins * 1.5 && avgHoldLoss > 10) {
            db.recordBadObservation(
                featureKey    = "exit_timing=hold_too_long",
                behaviourType = "EXIT_TIMING",
                description   = "Holding losers ${avgHoldLoss.toInt()}m vs winners ${avgHoldWins.toInt()}m — exits too slow on bad trades",
                lossPct       = -avgHoldLoss * 0.5,  // approximate cost
            )
        }

        // ── MTF analysis ──────────────────────────────────────────────
        val mtfGroups = trades.groupBy { it.mtf5m }
        mtfGroups.forEach { (mtf, mtfTrades) ->
            if (mtfTrades.size < 8) return@forEach
            val wr = mtfTrades.count { it.isWin == true }.toDouble() / mtfTrades.size * 100
            if (mtf == "BEAR" && wr <= 40) {
                entryDelta += 6.0
                report.appendLine("  📉 MTF BEAR ${wr.toInt()}% WR → raise threshold in bear 5m")
            } else if (mtf == "BULL" && wr >= 68) {
                entryDelta -= 4.0
                report.appendLine("  📈 MTF BULL ${wr.toInt()}% WR → lower threshold in bull 5m")
            }
        }

        // ── Overall win rate ─────────────────────────────────────────
        // Use overallWr computed earlier in CHANGE 8
        val avgWinPnl = trades.filter { it.isWin == true }.map { it.pnlPct }.let { if (it.isEmpty()) 0.0 else it.average() }
        val avgLossPnl = trades.filter { it.isWin == false }.map { it.pnlPct }.let { if (it.isEmpty()) 0.0 else it.average() }
        report.appendLine("  Overall: ${overallWr.toInt()}% WR  avgWin:+${avgWinPnl.toInt()}%  avgLoss:${avgLossPnl.toInt()}%")

        // ── Apply changes with safety bounds ─────────────────────────
        // V5.9.58: ceiling +15 → +8 (choke prevention)
        entryThresholdDelta  = (entryThresholdDelta + entryDelta).coerceIn(-12.0, +8.0)
        exitThresholdDelta   = (exitThresholdDelta  + exitDelta).coerceIn(-8.0, +10.0)
        phaseBoosts          = newPhaseBoosts
        sourceBoosts         = newSourceBoosts

        if (changes.isNotEmpty()) {
            report.appendLine("  Changes: ${changes.joinToString(", ")}")
            changes.forEach { change ->
                db.recordParamChange(change, 0.0, 0.0, "statistical_analysis", trades.size, overallWr)
            }
        }

        lastAnalysis = report.toString()
        onLog("🧠 ${report.lines().first()}")
        if (changes.isNotEmpty()) onLog("🧠 Adjusted: ${changes.joinToString(" | ")}")
    }

    // ══════════════════════════════════════════════════════════════════
    // BAD BEHAVIOUR EVALUATION — runs after every statistical analysis
    // ══════════════════════════════════════════════════════════════════

    /**
     * Evaluates accumulated evidence and promotes patterns to CONFIRMED_BAD
     * or SUPPRESSED status. Updates the in-memory suppression map used by
     * LifecycleStrategy to penalise entry scores in real time.
     *
     * Rules for escalation:
     *   MONITORING   → evidence accumulating, soft penalty applied
     *   CONFIRMED_BAD → 8+ trades, WR ≤ 38% — strong penalty (-45 pts)
     *   SUPPRESSED   → 8+ trades, WR ≤ 25% — near-block (-80 pts on entry score)
     *
     * The LLM layer CANNOT override CONFIRMED_BAD or SUPPRESSED patterns.
     * Only human override (clearBadPattern) can lift a suppression.
     * This ensures the bot never un-learns a hard-earned lesson.
     */
    // V5.9.667 — track last-seen bad-behaviour status per key so we
    // only fire the operator-facing onParamChanged callback (and any
    // notifications it triggers) when a pattern TRANSITIONS into a new
    // confirmed-bad / suppressed state. Without this, every brain tick
    // re-emitted every existing bad pattern → the operator's screen
    // got flooded with "🧠 Bot adapted bad_behaviour:..." notifications
    // every second.
    private val lastBadStatus = mutableMapOf<String, String>()

    private fun evaluateBadBehaviours() {
        val promoted = db.evaluateBadPatterns()
        val allBad   = db.getBadPatterns()

        // Update in-memory cache
        suppressedPatterns    = allBad.associate { it.featureKey to it.suppressionStrength }
        badBehaviourLog       = allBad
        totalSuppressedPatterns = allBad.count { it.status != "MONITORING" }

        // Log + escalate ONLY truly newly-promoted patterns. Brain ticks
        // re-evaluate the registry every cycle; without this transition
        // gate, the same SUPPRESSED key would re-fire on every tick.
        promoted.forEach { bad ->
            val prev = lastBadStatus[bad.featureKey]
            if (prev == bad.status) return@forEach   // already in this state — don't re-spam
            lastBadStatus[bad.featureKey] = bad.status

            val icon = if (bad.status == "SUPPRESSED") "🚫" else "⚠️"
            onLog("$icon BAD PATTERN ${bad.status}: ${bad.featureKey}")
            onLog("   ${bad.notes}")
            // Note: BotService listens to onParamChanged and may push
            // a system notification. For bad_behaviour: keys it now
            // suppresses notifications and logs in-app only (V5.9.667
            // BotService change). The transition gate above keeps the
            // log line itself rare too — at most one entry per key
            // per status transition.
            onParamChanged(
                "bad_behaviour:${bad.featureKey}",
                0.0,
                bad.suppressionStrength,
                "${bad.status} — ${bad.notes}"
            )
        }

        if (allBad.isNotEmpty()) {
            onLog("🧠 Bad behaviour registry: ${allBad.size} patterns " +
                  "(${allBad.count{it.status=="SUPPRESSED"}} suppressed, " +
                  "${allBad.count{it.status=="CONFIRMED_BAD"}} confirmed bad)")
        }
    }

    /**
     * Get suppression penalty for a specific entry context.
     * Called by LifecycleStrategy before finalising entry score.
     * Returns points to SUBTRACT from entry score (0 = no penalty).
     *
     * Checks multiple feature key combinations:
     *   - phase + ema_fan combo
     *   - source alone
     *   - exit timing patterns
     * Takes the maximum penalty across all matching keys.
     *
     * V5.9.667 — operator regression fix.
     *   Apply a TRADE-MATURITY RAMP to the raw stored strength so
     *   the bot doesn't lock in 80.0 / 45.0 penalties during the
     *   bootstrap window when it has barely seen 500 trades and
     *   has had no opportunity to learn yet. Mirrors the existing
     *   V5.9.662d ramp on tilt/discipline strictness.
     *
     *   At    0 trades: penalty × 0.0  (none)
     *   At 1000 trades: penalty × 0.20
     *   At 2500 trades: penalty × 0.50
     *   At 5000 trades: penalty × 1.00 (full strength)
     */
    fun getSuppressionPenalty(phase: String, emaFan: String, source: String = ""): Double {
        val keys = buildList {
            add("phase=${phase}+ema=${emaFan}")
            add("phase=${phase}")
            add("ema=${emaFan}")
            if (source.isNotBlank()) add("source=${source}")
        }
        val rawPenalty = keys.maxOfOrNull { suppressedPatterns[it] ?: 0.0 } ?: 0.0
        if (rawPenalty <= 0.0) return 0.0
        val total = try { db.getTotalTrades() } catch (_: Throwable) { 0 }
        val maturity = (total.toDouble() / 5000.0).coerceIn(0.0, 1.0)
        return rawPenalty * maturity
    }

    /** Whether a specific pattern is hard-suppressed (near-blocked).
     *
     *  V5.9.667 — apply same maturity ramp; sub-2500-trade bots
     *  cannot hard-suppress anything.
     */
    fun isHardSuppressed(phase: String, emaFan: String): Boolean {
        val key = "phase=${phase}+ema=${emaFan}"
        val raw = suppressedPatterns[key] ?: 0.0
        if (raw < 70.0) return false
        val total = try { db.getTotalTrades() } catch (_: Throwable) { 0 }
        return total >= 2500
    }

    /** Full bad behaviour report for UI display */
    fun getBadBehaviourReport(): String = buildString {
        if (badBehaviourLog.isEmpty()) {
            appendLine("No bad patterns identified yet — needs more trades")
            return@buildString
        }
        appendLine("🚫 Bad Behaviour Log (${badBehaviourLog.size} patterns)")
        appendLine()
        badBehaviourLog.sortedByDescending { it.suppressionStrength }.forEach { bad ->
            val icon = when (bad.status) {
                "SUPPRESSED"    -> "🚫"
                "CONFIRMED_BAD" -> "⚠️"
                else            -> "👁"
            }
            appendLine("$icon [${bad.status}] ${bad.featureKey}")
            appendLine("   Penalty: -${bad.suppressionStrength.toInt()} pts | ${bad.notes}")
        }
    }

    // ══════════════════════════════════════════════════════════════════
    // LAYER 2 — Groq LLM deep analysis
    // ══════════════════════════════════════════════════════════════════

    private suspend fun runLlmAnalysis() {
        val trades = db.getRecentTrades(100)
        if (trades.size < 20) return

        val topSignals  = db.getTopSignals(minTrades = 5, limit = 10)
        val worstSignals = db.getTopSignals(minTrades = 5, limit = 10)
            .sortedBy { it.winRate }.take(5)

        // Build a structured summary for the LLM
        val tradeSummary = trades.take(50).map { t ->
            mapOf(
                "phase"   to t.entryPhase,
                "ema_fan" to t.emaFan,
                "mtf_5m"  to t.mtf5m,
                "mode"    to t.mode,
                "source"  to t.source,
                "score"   to t.entryScore.toInt(),
                "held_m"  to t.heldMins.toInt(),
                "pnl_pct" to t.pnlPct.toInt(),
                "win"     to t.isWin,
                "liq_k"   to (t.liquidityUsd / 1000).toInt(),
                "age_h"   to t.tokenAgeHours.toInt(),
            )
        }

        val prompt = """
You are analysing trade data for a Solana DEX trading bot. Your job is to identify patterns
and suggest specific parameter adjustments to improve performance.

RECENT TRADE SUMMARY (${trades.size} trades):
Overall win rate: ${(trades.count{it.isWin == true}.toDouble()/trades.size*100).toInt()}%
Avg win: +${trades.filter{it.isWin == true}.map{it.pnlPct}.let{if(it.isEmpty())0.0 else it.average()}.toInt()}%
Avg loss: ${trades.filter{it.isWin == false}.map{it.pnlPct}.let{if(it.isEmpty())0.0 else it.average()}.toInt()}%

TOP PERFORMING SIGNALS:
${topSignals.joinToString("\n") { "  ${it.featureKey}: ${it.winRate.toInt()}% WR avg +${it.avgPnlPct.toInt()}% (${it.trades} trades)" }}

WORST PERFORMING SIGNALS:
${worstSignals.joinToString("\n") { "  ${it.featureKey}: ${it.winRate.toInt()}% WR avg ${it.avgPnlPct.toInt()}% (${it.trades} trades)" }}

LAST 50 TRADES (phase|ema_fan|mtf|mode|score|held_mins|pnl_pct|win):
${tradeSummary.joinToString("\n") { t -> "  ${t["phase"]}|${t["ema_fan"]}|${t["mtf_5m"]}|${t["mode"]}|${t["score"]}|${t["held_m"]}m|${t["pnl_pct"]}%|${if(t["win"]==true)"W" else "L"}" }}

CURRENT STRATEGY PARAMETERS:
- Entry threshold: ${cfg().let{42 + entryThresholdDelta.toInt()}}
- Exit threshold: 58
- Entry threshold delta from learning: ${entryThresholdDelta.toInt()}

Analyse this data and respond with ONLY valid JSON in this exact format:
{
  "summary": "2-3 sentence plain English summary of what's working and what isn't",
  "top_pattern": "the single most profitable pattern you see",
  "problem_pattern": "the single most problematic pattern you see", 
  "entry_delta": <number between -8 and +8, negative = lower threshold = more trades>,
  "exit_delta": <number between -5 and +5, negative = hold longer>,
  "phase_adjustments": {"phase_name": <delta number>, ...},
  "insight": "one actionable sentence the bot should act on immediately"
}
        """.trimIndent()

        try {
            val requestBody = JSONObject().apply {
                put("model", GroqRouteConfig6498.PRIMARY_MODEL)  // V5.0.6498 configured route matches KeyValidator
                put("max_tokens", 600)
                put("temperature", 0.2)
                put("messages", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("content", prompt)
                }))
            }.toString().toRequestBody("application/json".toMediaType())

            val response = http.newCall(
                Request.Builder()
                    .url("https://api.groq.com/openai/v1/chat/completions")
                    .header("Authorization", "Bearer ${cfg().groqApiKey}")
                    .header("Content-Type", "application/json")
                    .post(requestBody)
                    .build()
            ).execute()

            if (!response.isSuccessful) return
            val body    = response.body?.string() ?: return
            val content = JSONObject(body)
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content", "") ?: return

            // Parse the JSON response
            val clean = content.trim().removePrefix("```json").removeSuffix("```").trim()
            val result = JSONObject(clean)

            val summary  = result.optString("summary","")
            val topPat   = result.optString("top_pattern","")
            val probPat  = result.optString("problem_pattern","")
            val eDelta   = result.optDouble("entry_delta", 0.0).coerceIn(-8.0, 8.0)
            val xDelta   = result.optDouble("exit_delta", 0.0).coerceIn(-5.0, 5.0)
            val insight  = result.optString("insight","")

            // Apply LLM suggestions — but NEVER override confirmed bad behaviour
            // The LLM can suggest lowering thresholds but cannot un-suppress
            // patterns that have earned their CONFIRMED_BAD or SUPPRESSED status.
            // This is the critical rule: learn good, lock in bad.
            val blendedEntry = entryThresholdDelta * 0.4 + eDelta * 0.6
            val blendedExit  = exitThresholdDelta  * 0.4 + xDelta * 0.6
            // Only apply LLM delta if it doesn't conflict with our bad pattern suppression
            val suppressedCount = suppressedPatterns.values.count { it >= 45.0 }
            val llmEntryGuard = if (suppressedCount > 3) {
                // Many bad patterns confirmed — don't let LLM lower threshold globally
                blendedEntry.coerceAtLeast(entryThresholdDelta - 1.0)
            } else blendedEntry
            entryThresholdDelta = llmEntryGuard.coerceIn(-12.0, 8.0)
            exitThresholdDelta  = blendedExit.coerceIn(-8.0, 10.0)

            // Phase adjustments from LLM
            val phaseAdj = result.optJSONObject("phase_adjustments")
            if (phaseAdj != null) {
                val newBoosts = phaseBoosts.toMutableMap()
                phaseAdj.keys().forEach { phase ->
                    val delta = phaseAdj.optDouble(phase, 0.0).coerceIn(-10.0, 10.0)
                    newBoosts[phase] = (newBoosts[phase] ?: 0.0) * 0.4 + delta * 0.6
                }
                phaseBoosts = newBoosts
            }

            lastLlmInsight = insight
            lastAnalysis = "🤖 LLM: $summary\n📈 Best pattern: $topPat\n⚠️ Problem: $probPat\n💡 $insight"

            db.recordParamChange("llm_entry_delta", entryThresholdDelta - eDelta,
                entryThresholdDelta, "llm_analysis: $insight", trades.size,
                trades.count{it.isWin == true}.toDouble()/trades.size*100)

            onLog("🧠 LLM insight: $insight")
            onLog("🧠 Entry delta → ${entryThresholdDelta.toInt()}  Exit delta → ${exitThresholdDelta.toInt()}")

        } catch (e: Exception) {
            onLog("🧠 LLM analysis failed: ${e.message?.take(60)} — using statistical only")
        }
    }

    // ══════════════════════════════════════════════════════════════════
    // LAYER 3 — Market regime detection
    // ══════════════════════════════════════════════════════════════════

    /**
     * Called every poll cycle with recent market data.
     * Classifies the current market regime and adjusts sizing multipliers.
     */
    fun updateRegime(
        recentWinRate: Double,        // win rate of last 10 trades
        avgVolRatio: Double,          // average vol/liquidity across watchlist
        consecutiveLosses: Int,
        solPriceChange1h: Double,     // SOL price change last hour
    ) {
        // ── V5.9.829 (A7) — SOL macro drift bias ──
        // solPriceChange1h was passed in but never read. Meme/SOL correlation
        // is significant: when SOL is dumping -5%+ in the last hour, meme
        // tokens systematically underperform. Bias the regime classification
        // away from BULL when SOL is bleeding, and toward BULL when SOL is
        // ripping. Pure classifier shift — no new band, no veto.
        val solDriftBias = when {
            solPriceChange1h <= -5.0 -> -2  // SOL dumping → downshift one band
            solPriceChange1h <= -2.0 -> -1
            solPriceChange1h >=  5.0 -> +1  // SOL ripping → upshift one band
            else                      -> 0
        }

        val rawRegime = when {
            consecutiveLosses >= 3             -> "DANGER"       // circuit breaker territory
            recentWinRate >= 75 && avgVolRatio > 1.5 -> "BULL_HOT"   // everything pumping
            recentWinRate >= 65                -> "BULL"
            recentWinRate <= 35 && avgVolRatio < 0.5 -> "BEAR_COLD"  // nothing working
            recentWinRate <= 45                -> "BEAR"
            avgVolRatio > 2.0                  -> "HIGH_VOL"     // volatile, be selective
            else                               -> "NEUTRAL"
        }

        // Apply SOL drift bias as band shift. Rank ordered hot→cold.
        // DANGER is sticky (only entered via consecutiveLosses), HIGH_VOL is
        // orthogonal so we leave it alone.
        val newRegime = if (rawRegime == "DANGER" || rawRegime == "HIGH_VOL") {
            rawRegime
        } else {
            val ladder = listOf("BEAR_COLD", "BEAR", "NEUTRAL", "BULL", "BULL_HOT")
            val idx = ladder.indexOf(rawRegime).takeIf { it >= 0 } ?: 2
            ladder[(idx + solDriftBias).coerceIn(0, ladder.size - 1)]
        }

        if (newRegime != currentRegime) {
            val driftTag = if (solDriftBias != 0) " [SOL drift ${if (solDriftBias>0) "+" else ""}$solDriftBias band, 1h=${"%.1f".format(solPriceChange1h)}%]" else ""
            onLog("🌡️ Market regime: $currentRegime → $newRegime$driftTag")
            currentRegime = newRegime
        }

        // Adjust size multipliers based on regime
        regimeBullMult = when (newRegime) {
            "BULL_HOT"  -> 1.30   // press hard when everything's working
            "BULL"      -> 1.15
            "NEUTRAL"   -> 1.00
            "HIGH_VOL"  -> 0.80   // reduce size when unpredictable
            "BEAR"      -> 0.70
            "BEAR_COLD" -> 0.50
            "DANGER"    -> 0.30   // near-minimum — protect capital
            else        -> 1.00
        }
        regimeBearMult = regimeBullMult  // same for now — future: bull/bear separate
    }

    // ── Public interface for strategy ─────────────────────────────────

    /** Entry score boost/penalty for a specific phase, learned from history */
    fun getPhaseBoost(phase: String): Double = phaseBoosts[phase] ?: 0.0

    /** Discovery score boost/penalty for a token source */
    fun getSourceBoost(source: String): Double = sourceBoosts[source] ?: 0.0

    /** Effective entry threshold incorporating all learning */
    fun effectiveEntryThreshold(baseThreshold: Double = 42.0): Double {
        // Bootstrap override: Fresh installs should trade more loosely
        // WIDE learning phase - don't tighten until we have LOTS of data
        val tradeCount = totalTradesAnalysed
        val bootstrapLoosening = when {
            tradeCount < 50 -> -18.0    // Ultra loose for first 50 trades (threshold ~24)
            tradeCount < 150 -> -15.0   // Very loose for first 150 trades (threshold ~27)
            tradeCount < 300 -> -12.0   // Loose for first 300 trades (threshold ~30)
            tradeCount < 500 -> -8.0    // Moderately loose up to 500 trades (threshold ~34)
            tradeCount < 750 -> -5.0    // Slightly loose up to 750 trades (threshold ~37)
            tradeCount < 1000 -> -3.0   // Near-normal up to 1000 trades (threshold ~39)
            else -> 0.0                 // Full learned thresholds after 1000 trades
        }

        // V5.9.12: Symbolic entry bar — mood raises/lowers entry bar
        val symDelta = try {
            val adj = com.lifecyclebot.engine.SymbolicContext.getEntryAdjustment()
            (adj - 1.0) * baseThreshold  // e.g. adj=1.3 → +12.6 pts, adj=0.8 → -8.4 pts
        } catch (_: Exception) { 0.0 }

        // Apply bootstrap loosening on top of learned delta
        val effectiveDelta = entryThresholdDelta + bootstrapLoosening + symDelta
        // V5.9.58: Cap effective threshold at 60 (was 72) so the bot can't
        // lock itself out of the market even with worst-case mood + learned
        // delta + phase boosts stacking.
        return (baseThreshold + effectiveDelta).coerceIn(20.0, 60.0)
    }

    /** Effective exit threshold incorporating all learning */
    fun effectiveExitThreshold(baseThreshold: Double = 58.0): Double {
        // Also loosen exit threshold during bootstrap
        val tradeCount = totalTradesAnalysed
        val bootstrapLoosening = when {
            tradeCount < 150 -> -8.0    // Easier exits early on
            tradeCount < 500 -> -5.0
            tradeCount < 1000 -> -3.0
            else -> 0.0
        }
        // V5.9.12: Defensive mood = easier exits (lower bar), aggressive = let runners run
        val symExitDelta = try {
            val sc = com.lifecyclebot.engine.SymbolicContext
            when {
                sc.emotionalState == "PANIC"    -> -8.0
                sc.emotionalState == "FEARFUL"  -> -4.0
                sc.emotionalState == "EUPHORIC" -> +3.0
                sc.shouldBeDefensive()          -> -3.0
                sc.shouldBeAggressive()         -> +2.0
                else                             -> 0.0
            }
        } catch (_: Exception) { 0.0 }
        val effectiveDelta = exitThresholdDelta + bootstrapLoosening + symExitDelta
        return (baseThreshold + effectiveDelta).coerceIn(35.0, 75.0)
    }

    /** Size multiplier for current market regime */
    fun regimeSizeMultiplier(): Double = regimeBullMult
    
    // ═══════════════════════════════════════════════════════════════════════════
    // FDG INTEGRATION - Record blocked trades for learning (without execution)
    // ═══════════════════════════════════════════════════════════════════════════
    
    private val blockedTradesByReason = ConcurrentHashMap<String, Int>()
    private val blockedTradesByPhase = ConcurrentHashMap<String, Int>()
    private val blockedTradesBySource = ConcurrentHashMap<String, Int>()
    
    /**
     * Record a trade that was blocked by the Final Decision Gate.
     * This allows learning from blocked opportunities without executing them.
     * 
     * Use cases:
     * - Track which block reasons fire most often (may need threshold adjustment)
     * - Track which phases/sources get blocked (pattern detection)
     * - Inform future threshold learning
     */
    fun recordBlockedTrade(
        mint: String,
        phase: String,
        source: String,
        blockReason: String,
        quality: String,
        confidence: Double,
    ) {
        try {
            // Count blocks by reason
            blockedTradesByReason.merge(blockReason, 1, Int::plus)  // V5.9.826: atomic
            
            // Count blocks by phase
            blockedTradesByPhase.merge(phase, 1, Int::plus)  // V5.9.826: atomic
            
            // Count blocks by source
            blockedTradesBySource.merge(source, 1, Int::plus)  // V5.9.826: atomic
            
            // Log for visibility
            val totalBlocks = blockedTradesByReason.values.sum()
            onLog("🚫 FDG Block recorded: $blockReason | phase=$phase | src=$source | " +
                  "total_blocks=$totalBlocks")
            
            // If a hard block fires too often on high-quality setups, it might be too strict
            if (quality in listOf("A+", "A") && confidence >= 60) {
                val reasonCount = blockedTradesByReason[blockReason] ?: 0
                if (reasonCount >= 10 && blockReason.startsWith("HARD_BLOCK_")) {
                    onLog("⚠️ High-quality setup blocked $reasonCount times by $blockReason - " +
                          "consider threshold adjustment")
                }
            }
        } catch (e: Exception) {
            ErrorLogger.error("BotBrain", "recordBlockedTrade error: ${e.message}")
        }
    }
    
    /**
     * Get total trade count for determining bootstrap phase.
     */
    fun getTotalTradeCount(): Int = totalTradesAnalysed
    
    /**
     * Get blocked trade statistics for debugging/UI.
     */
    fun getBlockedTradeStats(): Map<String, Any> = mapOf(
        "byReason" to blockedTradesByReason.toMap(),
        "byPhase" to blockedTradesByPhase.toMap(),
        "bySource" to blockedTradesBySource.toMap(),
        "totalBlocks" to blockedTradesByReason.values.sum(),
    )
    
    /**
     * Real-time learning from a completed trade.
     * Updates internal state immediately for faster adaptation.
     * 
     * ROLLING MEMORY INTEGRATION:
     * This function now records trades to the rolling memory system, which prioritizes
     * recent trades (last 200) over global historical data (up to 2000).
     * 
     * FAST-CHANGING METRICS (prioritize recent memory only):
     * - Momentum strength (tracked via phase performance)
     * - Source quality (tracked weekly)
     * - Market regime
     * - Optimal entry aggressiveness
     * - Launch type profitability
     * 
     * These metrics are calculated primarily from recent memory to adapt quickly
     * to changing market conditions.
     * 
     * Returns true if the token should be blacklisted (2+ losses on same token).
     */
    fun learnFromTrade(
        isWin: Boolean, 
        phase: String, 
        emaFan: String, 
        source: String, 
        pnlPct: Double, 
        mint: String = "",
        // Optional: additional metrics for rolling memory
        rugcheckScore: Int = 50,
        buyPressure: Double = 50.0,
        topHolderPct: Double = 10.0,
        liquidityUsd: Double = 10000.0,
        // LIVE TRADE WEIGHTING: Live trades count more than paper trades
        isLiveTrade: Boolean = false,
        // APPROVAL CLASS WEIGHTING: Exploration trades get reduced weight
        // "LIVE" = 3x, "PAPER_BENCHMARK" = 1x, "PAPER_EXPLORATION" = 0.3x
        approvalClass: String = "PAPER_BENCHMARK",
        // NEW: Execution quality metrics (with defaults for backwards compatibility)
        holdTimeMinutes: Double = 0.0,
        maxGainPct: Double = 0.0,
        exitReason: String = "",
        tokenAgeMinutes: Double = 0.0,
        // V5.0.8418 — the close's stable id (position id, else mint|lane|entry; blank: a fingerprint of the close).
        closeId8418: String = "",
    ): Boolean {
        // V5.0.8418 — one brain serves the runtime: a paper / shadow close never moves the brain a live runtime trades on;
        // once per close.
        if (!com.lifecyclebot.engine.truth.LearnerAttribution8418.admitRuntimeBook8418("BotBrain.trade",
                closeId8418.ifBlank { "$mint|$exitReason|$pnlPct|$holdTimeMinutes" }, if (isLiveTrade) "LIVE" else "PAPER")) return false
        // Calculate weight based on trade quality
        // LIVE: 3x, BENCHMARK: 1x, EXPLORATION: 0.3x
        val tradeWeight = when {
            isLiveTrade -> LIVE_TRADE_WEIGHT
            approvalClass == "PAPER_EXPLORATION" -> EXPLORATION_TRADE_WEIGHT
            else -> BENCHMARK_TRADE_WEIGHT  // PAPER_BENCHMARK or default
        }
        
        try {
            // ═══════════════════════════════════════════════════════════════════
            // ROLLING MEMORY: Record trade for adaptive learning
            // This is the NEW primary learning mechanism
            // Trade quality determines record count (exploration = 0 or 1 times)
            // ═══════════════════════════════════════════════════════════════════
            val recordCount = when {
                isLiveTrade -> LIVE_TRADE_WEIGHT.toInt()  // 3 records
                approvalClass == "PAPER_EXPLORATION" -> if (kotlin.random.Random.nextFloat() < EXPLORATION_TRADE_WEIGHT) 1 else 0  // ~30% chance
                else -> 1  // PAPER_BENCHMARK = 1 record
            }
            repeat(recordCount) {
                recordToMemory(
                    isWin = isWin,
                    pnlPct = pnlPct,
                    phase = phase,
                    emaFan = emaFan,
                    source = source,
                    rugcheckScore = rugcheckScore,
                    buyPressure = buyPressure,
                    topHolderPct = topHolderPct,
                    liquidityUsd = liquidityUsd,
                    // NEW: Execution quality metrics
                    holdTimeMinutes = holdTimeMinutes,
                    maxGainPct = maxGainPct,
                    exitReason = exitReason,
                    tokenAgeMinutes = tokenAgeMinutes,
                )
            }
            
            // Log trade quality for debugging
            val qualityIcon = when {
                isLiveTrade -> "🔴 LIVE"
                approvalClass == "PAPER_EXPLORATION" -> "🟡 EXPLORE"
                else -> "🟢 BENCH"
            }
            if (isLiveTrade || approvalClass == "PAPER_EXPLORATION") {
                onLog("$qualityIcon learning (${String.format("%.1f", tradeWeight)}x): ${if(isWin) "WIN" else "LOSS"} ${pnlPct.toInt()}%")
            }
            
            // ═══════════════════════════════════════════════════════════════════
            // FAST-CHANGING METRICS: Use RECENT MEMORY primarily
            // These should NOT be dominated by global/historical data
            // ═══════════════════════════════════════════════════════════════════
            
            // Track phase performance in session counters (reset on restart)
            // These give immediate feedback, rolling memory provides context
            // V5.9.826: atomic counters — no read-then-write needed
            if (isWin) {
                phaseWinCounts.merge(phase, 1, Int::plus)
            } else {
                phaseLossCounts.merge(phase, 1, Int::plus)
            }
            
            // Phase boost: Use RECENT MEMORY win rate (not global)
            // This ensures fast adaptation to current market conditions
            val recentPhaseWinRate = getRecentPhaseWinRate(phase)
            if (recentPhaseWinRate != null) {
                val newBoost = when {
                    recentPhaseWinRate >= 0.70 -> 5.0  // Lower entry bar = more aggressive
                    recentPhaseWinRate >= 0.55 -> 0.0   // Neutral
                    recentPhaseWinRate >= 0.40 -> -5.0   // Raise entry bar = more selective
                    else -> -10.0                        // Negative score evidence
                }
                phaseBoosts = phaseBoosts.toMutableMap().apply { put(phase, newBoost) }
            }
            
            // Track source performance
            // V5.9.826: atomic counters — no read-then-write needed
            if (isWin) {
                sourceWinCounts.merge(source, 1, Int::plus)
            } else {
                sourceLossCounts.merge(source, 1, Int::plus)
            }
            
            // Source boost: Use RECENT MEMORY win rate
            // Source quality changes quickly week-to-week
            val recentSourceWinRate = getRecentSourceWinRate(source)
            if (recentSourceWinRate != null) {
                val newSourceBoost = when {
                    recentSourceWinRate >= 0.70 -> 10.0   // Good source = boost score
                    recentSourceWinRate >= 0.50 -> 0.0    // Neutral
                    else -> -10.0                          // Bad source = penalize
                }
                sourceBoosts = sourceBoosts.toMutableMap().apply { put(source, newSourceBoost) }
            }
            
            // ═══════════════════════════════════════════════════════════════════
            // ENTRY THRESHOLD: Blend recent + global (30/70 recent bias)
            // This is a balance between quick adaptation and stable baseline
            // ═══════════════════════════════════════════════════════════════════
            val blendedWinRate = memoryStats.blendedWinRate
            if (memoryStats.recentTradeCount >= 10) {
                // Use blended rate but weight recent changes more heavily
                val recentRecentWinRate = memoryStats.recentWinRate
                entryThresholdDelta = when {
                    recentRecentWinRate >= 0.75 -> -4.0   // Hot streak - be aggressive
                    recentRecentWinRate >= 0.65 -> -2.0
                    recentRecentWinRate >= 0.55 -> 0.0
                    recentRecentWinRate >= 0.45 -> 2.0    // Was 3.0
                    recentRecentWinRate >= 0.35 -> 4.0    // Was 6.0
                    else -> 6.0                            // Was 10.0 — cold-streak cap
                }.coerceIn(-12.0, 8.0)                     // Was (-12, 15)
            }
            
            // ═══════════════════════════════════════════════════════════════════
            // PATTERN SUPPRESSION: Track EMA fan performance
            // ═══════════════════════════════════════════════════════════════════
            val key = "${phase}+${emaFan}"
            if (!isWin) {
                // V5.9.826: atomic increment — merge returns the new value
                val currentLosses = patternLossCounts.merge(key, 1, Int::plus) ?: 1
                
                // Auto-suppress patterns with 3+ consecutive losses
                if (currentLosses >= 3) {
                    onLog("🧠 Pattern '$key' suppressed after $currentLosses losses")
                }
                
                // Track losses per token for auto-blacklisting
                if (mint.isNotBlank()) {
                    // V5.9.826: atomic increment — merge returns the new value
                    val tokenLosses = tokenLossCounts.merge(mint, 1, Int::plus) ?: 1
                    
                    if (tokenLosses >= TOKEN_LOSS_BLACKLIST_THRESHOLD) {
                        onLog("🚫 Token ${mint.take(8)}... has $tokenLosses losses — BLACKLISTING")
                        return true  // Signal to caller that token should be blacklisted
                    }
                }
            } else {
                // Win resets the loss count for this pattern
                patternLossCounts[key] = 0
                // Win on a token also resets its loss count — second chance
                if (mint.isNotBlank()) {
                    tokenLossCounts[mint] = 0
                }
            }
            
            totalTradesLearned++
            
            // Log with memory context
            val memSize = recentMemory.size
            val globalSize = globalMemory.size
            onLog("🧠 Learned: ${if(isWin) "WIN" else "LOSS"} ${pnlPct.toInt()}% | $phase | $source | mem[$memSize/$globalSize]")
            
            // Save memory periodically (every 5 trades)
            if (totalTradesLearned % 5 == 0) {
                saveMemoryToPrefs()
            }
            
            return false  // No blacklisting needed
        } catch (e: Exception) {
            ErrorLogger.error("BotBrain", "learnFromTrade error: ${e.message}")
            return false
        }
    }
    
    /**
     * Get win rate for a phase from RECENT MEMORY only.
     * This ensures fast-changing metrics adapt quickly.
     * Returns null if not enough data (< 3 trades).
     */
    private fun getRecentPhaseWinRate(phase: String): Double? {
        val recentTrades = synchronized(recentMemory) { recentMemory.filter { it.phase == phase } }
        if (recentTrades.size < 3) return null
        val wins = recentTrades.count { it.isWin == true }
        return wins.toDouble() / recentTrades.size
    }
    
    /**
     * Get win rate for a source from RECENT MEMORY only.
     * Source quality changes weekly, so we only look at recent trades.
     * Returns null if not enough data (< 3 trades).
     */
    private fun getRecentSourceWinRate(source: String): Double? {
        val recentTrades = synchronized(recentMemory) { recentMemory.filter { it.source == source } }
        if (recentTrades.size < 3) return null
        val wins = recentTrades.count { it.isWin == true }
        return wins.toDouble() / recentTrades.size
    }
    
    /**
     * Get blended win rate for entry aggressiveness decisions.
     * Uses 70% recent / 30% global weighting.
     */
    fun getBlendedWinRate(): Double = memoryStats.blendedWinRate
    
    /**
     * Get recent win rate as percentage (0-100).
     * Used by FDG for auto-adjusting thresholds.
     */
    fun getRecentWinRate(): Double {
        // V5.9.208: recentMemory.isWin is stored from caller — all callers now use >= 1% standard
        val trades = synchronized(recentMemory) { recentMemory.toList() }
        if (trades.isEmpty()) return 50.0
        val wins = trades.count { it.isWin }
        return (wins.toDouble() / trades.size) * 100.0
    }
    
    /**
     * Get trade count for FDG learning phase calculation.
     */
    fun getTradeCount(): Int = synchronized(recentMemory) { recentMemory.size }
    
    /**
     * Clear recent memory - used by SelfHealingDiagnostics when data is poisoned.
     */
    fun clearRecentMemory() {
        synchronized(recentMemory) {
            recentMemory.clear()
        }
        phaseWinCounts.clear()
        phaseLossCounts.clear()
        sourceWinCounts.clear()
        sourceLossCounts.clear()
        patternLossCounts.clear()
        tokenLossCounts.clear()
        totalTradesLearned = 0
        memoryStats = MemoryStats()
        ErrorLogger.warn("BotBrain", "🧹 Recent memory cleared - will relearn from scratch")
    }
    
    /**
     * Check if current market regime (from recent trades) is favorable.
     * Returns true if recent win rate >= 50%.
     */
    fun isRecentRegimeFavorable(): Boolean = memoryStats.recentWinRate >= 0.50
    
    // Real-time tracking maps
    private val phaseWinCounts = ConcurrentHashMap<String, Int>()
    private val phaseLossCounts = ConcurrentHashMap<String, Int>()
    private val sourceWinCounts = ConcurrentHashMap<String, Int>()
    private val sourceLossCounts = ConcurrentHashMap<String, Int>()
    private val patternLossCounts = ConcurrentHashMap<String, Int>()
    private var totalTradesLearned = 0
    
    // Track losses per token mint for auto-blacklisting
    // Key = mint address, Value = number of losing trades on this token
    private val tokenLossCounts = ConcurrentHashMap<String, Int>()
    private val TOKEN_LOSS_BLACKLIST_THRESHOLD = 2  // Blacklist after 2 losses on same token
    
    /**
     * Get a risk-adjusted size multiplier for a specific trade context.
     * Takes into account:
     * - Suppressed patterns (reduce size for known bad patterns)
     * - Source performance (reduce size for poor-performing sources)
     * - Phase win rate (reduce size in losing phases)
     * - Overall learned caution level
     * Returns a multiplier between 0.3 and 1.5
     */
    fun getRiskAdjustedSizeMultiplier(phase: String, emaFan: String, source: String): Double {
        var mult = regimeBullMult
        
        // Reduce size for suppressed patterns (risk reduction)
        val suppressionPenalty = getSuppressionPenalty(phase, emaFan, source)
        when {
            suppressionPenalty >= 70 -> mult *= 0.3  // Near-blocked pattern = minimal size
            suppressionPenalty >= 45 -> mult *= 0.5  // Confirmed bad = half size
            suppressionPenalty >= 20 -> mult *= 0.7  // Monitoring = reduced size
        }
        
        // Adjust for phase performance
        val phaseBoost = phaseBoosts[phase] ?: 0.0
        when {
            phaseBoost >= 5.0 -> mult *= 1.2  // Winning phase = bigger size
            phaseBoost <= -8.0 -> mult *= 0.6   // Losing phase = smaller size
        }
        
        // Adjust for source performance
        val sourceBoost = sourceBoosts[source] ?: 0.0
        when {
            sourceBoost >= 10.0 -> mult *= 1.15  // Good source = slightly bigger
            sourceBoost <= -10.0 -> mult *= 0.7   // Bad source = smaller
        }
        
        // Apply learned caution (entry threshold delta)
        // High positive delta = brain is cautious = smaller sizes
        // Negative delta = brain is confident = normal sizes
        if (entryThresholdDelta > 5) mult *= 0.85
        if (entryThresholdDelta > 10) mult *= 0.7

        // V5.9.12: Symbolic size bias via SymbolicContext
        val symSize = try {
            com.lifecyclebot.engine.SymbolicContext.getSizeAdjustment()
        } catch (_: Exception) { 1.0 }
        mult *= symSize

        return mult.coerceIn(0.2, 1.5)
    }
    
    /**
     * Should we skip this trade entirely based on learned risk?
     * Returns true if the combination of factors is too risky.
     */
    fun shouldSkipTrade(phase: String, emaFan: String, source: String, entryScore: Double): Boolean {
        // Hard suppression = skip (but only if score is very low)
        if (isHardSuppressed(phase, emaFan) && entryScore < 30) return true
        
        // Very cautious brain + very low score = skip
        if (entryThresholdDelta > 20 && entryScore < 25) return true  // loosened further
        
        // Multiple risk factors = skip (only if ALL 4 factors present AND very low score)
        val suppressionPenalty = getSuppressionPenalty(phase, emaFan, source)
        val phaseBoost = phaseBoosts[phase] ?: 0.0
        val sourceBoost = sourceBoosts[source] ?: 0.0
        
        val riskFactors = listOf(
            suppressionPenalty > 50,  // raised threshold
            phaseBoost <= -15,         // raised threshold
            sourceBoost <= -20,       // raised threshold
            currentRegime == "DANGER",  // only block on DANGER, not BEAR
        ).count { it }
        
        // ALL 4 risk factors = too risky (very rare)
        if (riskFactors == 4 && entryScore < 40) return true
        
        return false
    }

    /** Summary for UI display */
    fun getStatusSummary(): String = buildString {
        appendLine("🧠 BotBrain — $totalTradesAnalysed trades analysed")
        appendLine("Regime: $currentRegime  SizeMult: ${(regimeBullMult*100).toInt()}%")
        appendLine("Entry Δ: ${entryThresholdDelta.toInt()}  Exit Δ: ${exitThresholdDelta.toInt()}")
        appendLine("Bad patterns: $totalSuppressedPatterns suppressed")
        appendLine("📊 Thresholds: rugcheck≤$learnedRugcheckThreshold buy%≥${learnedMinBuyPressure.toInt()} topHolder≤${learnedMaxTopHolder.toInt()}%")
        if (lastLlmInsight.isNotBlank()) appendLine("💡 $lastLlmInsight")
        appendLine(lastAnalysis)
    }

    /** Full bad behaviour report for UI (delegated to detail method) */
    fun getFullBadBehaviourReport(): String = getBadBehaviourReport()
    
    // ══════════════════════════════════════════════════════════════════
    // ADAPTIVE THRESHOLD LEARNING
    // Learn optimal hard block thresholds from actual trade outcomes
    // ══════════════════════════════════════════════════════════════════
    
    /**
     * Record a trade outcome to learn optimal thresholds.
     * Called after every trade closes.
     */
    fun learnThreshold(
        isWin: Boolean,
        rugcheckScore: Int,
        buyPressure: Double,
        topHolderPct: Double,
        liquidityUsd: Double,
        pnlPct: Double,
        // V5.0.8418 — every caller is a paper / shadow close; a live runtime's thresholds never learn from it.
        closeId8418: String = "",
        live8418: Boolean = false,
    ) {
        if (!com.lifecyclebot.engine.truth.LearnerAttribution8418.admitRuntimeBook8418("BotBrain.threshold",
                closeId8418, if (live8418) "LIVE" else "PAPER")) return
        // Bucket the values for statistical analysis
        val rugBucket = (rugcheckScore / 10) * 10  // 0, 10, 20, 30...
        val pressBucket = (buyPressure / 10).toInt() * 10  // 0, 10, 20, 30...
        val holderBucket = (topHolderPct / 10).toInt() * 10  // 0, 10, 20...
        
        val now = System.currentTimeMillis()
        
        // ═══════════════════════════════════════════════════════════════════
        // DECAYING BUCKET UPDATES
        // 
        // Wins add weight slowly (good patterns persist)
        // Losses add weight quickly BUT decay faster (forgive early mistakes)
        // ═══════════════════════════════════════════════════════════════════
        
        // Apply decay to existing buckets before adding new data
        applyDecayToAllBuckets(now)
        
        // Add new data to decaying buckets
        val weightToAdd = if (isWin) 1.0 else 1.2  // Losses weighted slightly more initially
        
        rugcheckBuckets.getOrPut(rugBucket) { DecayingBucket() }.apply {
            if (isWin) weightedWins += weightToAdd else weightedLosses += weightToAdd
            lastUpdateTime = now
            sampleCount++
        }
        
        pressureBuckets.getOrPut(pressBucket) { DecayingBucket() }.apply {
            if (isWin) weightedWins += weightToAdd else weightedLosses += weightToAdd
            lastUpdateTime = now
            sampleCount++
        }
        
        topHolderBuckets.getOrPut(holderBucket) { DecayingBucket() }.apply {
            if (isWin) weightedWins += weightToAdd else weightedLosses += weightToAdd
            lastUpdateTime = now
            sampleCount++
        }

        // V5.9.831 (A5) — liquidity tier + pnl magnitude buckets
        // Bucket layout mirrors the others (rounded-down decade-style):
        //   liqTier: 0=micro(<1k), 1=<5k, 2=<10k, 3=<25k, 4=<50k, 5=<100k, 6=>=100k
        //   pnlMag: rounded to 5%-bin sign-preserving (so +1% scratch and +50% home
        //           run finally teach different things to the threshold learner).
        val liqTier = when {
            liquidityUsd < 1_000.0   -> 0
            liquidityUsd < 5_000.0   -> 1
            liquidityUsd < 10_000.0  -> 2
            liquidityUsd < 25_000.0  -> 3
            liquidityUsd < 50_000.0  -> 4
            liquidityUsd < 100_000.0 -> 5
            else                     -> 6
        }
        val pnlMagBucket = (pnlPct / 5.0).toInt() * 5  // -50, -45, ..., 0, 5, 10, ..., 100

        liquidityBuckets.getOrPut(liqTier) { DecayingBucket() }.apply {
            if (isWin) weightedWins += weightToAdd else weightedLosses += weightToAdd
            lastUpdateTime = now
            sampleCount++
        }
        pnlMagBuckets.getOrPut(pnlMagBucket) { DecayingBucket() }.apply {
            if (isWin) weightedWins += weightToAdd else weightedLosses += weightToAdd
            lastUpdateTime = now
            sampleCount++
        }

        // Legacy counters (for backwards compat)
        if (isWin) {
            rugcheckWins.merge(rugBucket, 1, Int::plus)  // V5.9.826: atomic
            pressureWins.merge(pressBucket, 1, Int::plus)  // V5.9.826: atomic
            topHolderWins.merge(holderBucket, 1, Int::plus)  // V5.9.826: atomic
        } else {
            rugcheckLosses.merge(rugBucket, 1, Int::plus)  // V5.9.826: atomic
            pressureLosses.merge(pressBucket, 1, Int::plus)  // V5.9.826: atomic
            topHolderLosses.merge(holderBucket, 1, Int::plus)  // V5.9.826: atomic
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // MINIMUM SAMPLE SIZE CHECK
        // 
        // Only recalculate thresholds if we have enough total data AND
        // at least some buckets have minimum sample sizes.
        // ═══════════════════════════════════════════════════════════════════
        
        val totalSamples = rugcheckBuckets.values.sumOf { it.sampleCount }
        if (totalSamples >= MIN_TRADES_FOR_LEARNING && totalSamples % 10 == 0) {
            recalculateThresholdsWithDecay()
        }
    }
    
    /**
     * Apply time-based decay to all threshold buckets.
     * Losses decay faster than wins (forgiveness mechanism).
     */
    private fun applyDecayToAllBuckets(now: Long) {
        fun decayBucket(bucket: DecayingBucket) {
            val hoursSinceUpdate = (now - bucket.lastUpdateTime) / 3_600_000.0
            if (hoursSinceUpdate > 0.5) {  // Only decay if >30 mins since last update
                // Losses decay faster - forgive bad patterns over time
                val lossDecayFactor = Math.pow(1.0 - LOSS_DECAY_RATE_PER_HOUR, hoursSinceUpdate)
                val winDecayFactor = Math.pow(1.0 - WIN_DECAY_RATE_PER_HOUR, hoursSinceUpdate)
                
                bucket.weightedLosses *= lossDecayFactor
                bucket.weightedWins *= winDecayFactor
                
                // Clear very stale data (>3 days old with minimal weight)
                if (hoursSinceUpdate > STALE_DATA_HOURS && bucket.totalWeight < 0.5) {
                    bucket.weightedLosses = 0.0
                    bucket.weightedWins = 0.0
                    bucket.sampleCount = 0
                }
            }
        }
        
        rugcheckBuckets.values.forEach { decayBucket(it) }
        pressureBuckets.values.forEach { decayBucket(it) }
        topHolderBuckets.values.forEach { decayBucket(it) }
        // V5.9.831 (A5) — also decay the new liq + pnl buckets
        liquidityBuckets.values.forEach { decayBucket(it) }
        pnlMagBuckets.values.forEach { decayBucket(it) }
    }
    
    /**
     * Recalculate optimal thresholds based on DECAYING win/loss ratios.
     * 
     * Key differences from old method:
     * 1. Uses decaying weights (recent data matters more)
     * 2. Requires MIN_SAMPLE_SIZE before a bucket influences thresholds
     * 3. Requires THRESHOLD_LOCK_CONFIDENCE before "locking in" thresholds
     * 4. Old losses decay faster than wins (forgiveness mechanism)
     */
    private fun recalculateThresholdsWithDecay() {
        val totalSamples = rugcheckBuckets.values.sumOf { it.sampleCount }
        
        // ═══════════════════════════════════════════════════════════════════
        // RUGCHECK THRESHOLD (with minimum sample size)
        // ═══════════════════════════════════════════════════════════════════
        var newRugThreshold = 15  // Default
        var rugConfidence = 0.0
        
        for (bucket in listOf(0, 10, 20, 30)) {
            val data = rugcheckBuckets[bucket] ?: continue
            
            // MINIMUM SAMPLE SIZE CHECK
            if (data.sampleCount < MIN_SAMPLE_SIZE) continue
            
            // Only trust buckets with meaningful total weight
            if (data.totalWeight < 1.0) continue
            
            val lossRate = data.lossRate
            // If loss rate > 65% at this bucket (with enough samples), set threshold above it
            if (lossRate > 0.65) {
                newRugThreshold = bucket + 10
                rugConfidence = maxOf(rugConfidence, data.totalWeight / (data.sampleCount * 0.5))
            }
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // BUY PRESSURE THRESHOLD (with minimum sample size)
        // ═══════════════════════════════════════════════════════════════════
        var newPressThreshold = 15.0
        var pressConfidence = 0.0
        
        for (bucket in listOf(0, 10, 20, 30)) {
            val data = pressureBuckets[bucket] ?: continue
            
            if (data.sampleCount < MIN_SAMPLE_SIZE) continue
            if (data.totalWeight < 1.0) continue
            
            val lossRate = data.lossRate
            if (lossRate > 0.65) {
                newPressThreshold = (bucket + 10).toDouble()
                pressConfidence = maxOf(pressConfidence, data.totalWeight / (data.sampleCount * 0.5))
            }
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // TOP HOLDER THRESHOLD (with minimum sample size)
        // ═══════════════════════════════════════════════════════════════════
        var newHolderThreshold = 70.0
        var holderConfidence = 0.0
        
        for (bucket in listOf(40, 50, 60, 70, 80)) {
            val data = topHolderBuckets[bucket] ?: continue
            
            if (data.sampleCount < MIN_SAMPLE_SIZE) continue
            if (data.totalWeight < 1.0) continue
            
            val lossRate = data.lossRate
            // If loss rate > 55% at this holder% level, set threshold to this level
            if (lossRate > 0.55) {
                newHolderThreshold = bucket.toDouble()
                holderConfidence = maxOf(holderConfidence, data.totalWeight / (data.sampleCount * 0.5))
                break  // Use first bucket that's bad
            }
        }
        
        // ═══════════════════════════════════════════════════════════════════
        // CONFIDENCE CHECK BEFORE LOCKING IN
        // 
        // Only permanently adjust thresholds if we have high confidence.
        // This prevents early noise from permanently scarring the bot.
        // ═══════════════════════════════════════════════════════════════════
        
        val avgConfidence = (rugConfidence + pressConfidence + holderConfidence) / 3.0
        val canLockIn = avgConfidence >= THRESHOLD_LOCK_CONFIDENCE && totalSamples >= MIN_TRADES_FOR_LEARNING * 2
        
        // Apply thresholds with constraints
        learnedRugcheckThreshold = newRugThreshold.coerceIn(5, 40)
        learnedMinBuyPressure = newPressThreshold.coerceIn(10.0, 35.0)
        learnedMaxTopHolder = newHolderThreshold.coerceIn(40.0, 80.0)
        
        // Mark as locked if confidence is high
        if (canLockIn && !thresholdsLocked) {
            thresholdsLocked = true
            ErrorLogger.info("BotBrain", "🔒 THRESHOLDS LOCKED IN (conf=${(avgConfidence*100).toInt()}%, samples=$totalSamples)")
        }
        
        val lockStatus = if (thresholdsLocked) "🔒" else "⏳"
        ErrorLogger.info("BotBrain", "$lockStatus THRESHOLDS: " +
            "rugcheck≤$learnedRugcheckThreshold buy%≥${learnedMinBuyPressure.toInt()} topHolder≤${learnedMaxTopHolder.toInt()}% " +
            "| samples=$totalSamples conf=${(avgConfidence*100).toInt()}%")
        
        // Save to prefs for persistence
        saveThresholdsToPrefs()
    }
    
    /**
     * Legacy threshold calculation (kept for reference, not actively used)
     */
    @Deprecated("Use recalculateThresholdsWithDecay instead")
    private fun recalculateThresholds() {
        recalculateThresholdsWithDecay()
    }
    
    private fun saveThresholdsToPrefs() {
        try {
            val prefs = ctx.getSharedPreferences("bot_brain_thresholds", Context.MODE_PRIVATE)
            prefs.edit()
                .putInt("rugcheck_threshold", learnedRugcheckThreshold)
                .putFloat("min_buy_pressure", learnedMinBuyPressure.toFloat())
                .putFloat("max_top_holder", learnedMaxTopHolder.toFloat())
                .putFloat("min_liquidity", learnedMinLiquidity.toFloat())
                .putBoolean("thresholds_locked", thresholdsLocked)
                .apply()
                
            // Also save decaying bucket data for persistence
            saveDecayingBucketsToPrefs()
        } catch (e: Exception) {
            ErrorLogger.error("BotBrain", "Failed to save thresholds: ${e.message}")
        }
    }
    
    private fun saveDecayingBucketsToPrefs() {
        try {
            val prefs = ctx.getSharedPreferences("bot_brain_decay", Context.MODE_PRIVATE)
            val editor = prefs.edit()
            
            // Save rugcheck buckets as JSON-like strings
            rugcheckBuckets.forEach { (bucket, data) ->
                editor.putFloat("rug_${bucket}_wins", data.weightedWins.toFloat())
                editor.putFloat("rug_${bucket}_losses", data.weightedLosses.toFloat())
                editor.putInt("rug_${bucket}_samples", data.sampleCount)
                editor.putLong("rug_${bucket}_time", data.lastUpdateTime)
            }
            
            pressureBuckets.forEach { (bucket, data) ->
                editor.putFloat("press_${bucket}_wins", data.weightedWins.toFloat())
                editor.putFloat("press_${bucket}_losses", data.weightedLosses.toFloat())
                editor.putInt("press_${bucket}_samples", data.sampleCount)
                editor.putLong("press_${bucket}_time", data.lastUpdateTime)
            }
            
            topHolderBuckets.forEach { (bucket, data) ->
                editor.putFloat("holder_${bucket}_wins", data.weightedWins.toFloat())
                editor.putFloat("holder_${bucket}_losses", data.weightedLosses.toFloat())
                editor.putInt("holder_${bucket}_samples", data.sampleCount)
                editor.putLong("holder_${bucket}_time", data.lastUpdateTime)
            }
            
            editor.apply()
        } catch (e: Exception) {
            ErrorLogger.debug("BotBrain", "Failed to save decay buckets: ${e.message}")
        }
    }
    
    private fun loadDecayingBucketsFromPrefs() {
        try {
            val prefs = ctx.getSharedPreferences("bot_brain_decay", Context.MODE_PRIVATE)
            
            // Load rugcheck buckets
            for (bucket in listOf(0, 10, 20, 30, 40, 50)) {
                val wins = prefs.getFloat("rug_${bucket}_wins", 0f).toDouble()
                val losses = prefs.getFloat("rug_${bucket}_losses", 0f).toDouble()
                val samples = prefs.getInt("rug_${bucket}_samples", 0)
                val time = prefs.getLong("rug_${bucket}_time", System.currentTimeMillis())
                
                if (samples > 0) {
                    rugcheckBuckets[bucket] = DecayingBucket(wins, losses, time, samples)
                }
            }
            
            // Load pressure buckets
            for (bucket in listOf(0, 10, 20, 30, 40, 50, 60, 70)) {
                val wins = prefs.getFloat("press_${bucket}_wins", 0f).toDouble()
                val losses = prefs.getFloat("press_${bucket}_losses", 0f).toDouble()
                val samples = prefs.getInt("press_${bucket}_samples", 0)
                val time = prefs.getLong("press_${bucket}_time", System.currentTimeMillis())
                
                if (samples > 0) {
                    pressureBuckets[bucket] = DecayingBucket(wins, losses, time, samples)
                }
            }
            
            // Load holder buckets
            for (bucket in listOf(0, 10, 20, 30, 40, 50, 60, 70, 80, 90)) {
                val wins = prefs.getFloat("holder_${bucket}_wins", 0f).toDouble()
                val losses = prefs.getFloat("holder_${bucket}_losses", 0f).toDouble()
                val samples = prefs.getInt("holder_${bucket}_samples", 0)
                val time = prefs.getLong("holder_${bucket}_time", System.currentTimeMillis())
                
                if (samples > 0) {
                    topHolderBuckets[bucket] = DecayingBucket(wins, losses, time, samples)
                }
            }
            
            val totalSamples = rugcheckBuckets.values.sumOf { it.sampleCount }
            ErrorLogger.info("BotBrain", "📊 DECAY BUCKETS LOADED: $totalSamples total samples across all buckets")
        } catch (e: Exception) {
            ErrorLogger.debug("BotBrain", "Failed to load decay buckets: ${e.message}")
        }
    }
    
    private fun loadThresholdsFromPrefs() {
        try {
            val prefs = ctx.getSharedPreferences("bot_brain_thresholds", Context.MODE_PRIVATE)
            learnedRugcheckThreshold = prefs.getInt("rugcheck_threshold", 15)
            learnedMinBuyPressure = prefs.getFloat("min_buy_pressure", 15f).toDouble()
            learnedMaxTopHolder = prefs.getFloat("max_top_holder", 70f).toDouble()
            learnedMinLiquidity = prefs.getFloat("min_liquidity", 100f).toDouble()
            thresholdsLocked = prefs.getBoolean("thresholds_locked", false)
            
            // Also load decaying buckets
            loadDecayingBucketsFromPrefs()
            
            val lockStatus = if (thresholdsLocked) "🔒" else "⏳"
            ErrorLogger.info("BotBrain", "$lockStatus THRESHOLDS LOADED: " +
                "rugcheck≤$learnedRugcheckThreshold buy%≥${learnedMinBuyPressure.toInt()} topHolder≤${learnedMaxTopHolder.toInt()}%")
        } catch (e: Exception) {
            ErrorLogger.error("BotBrain", "Failed to load thresholds: ${e.message}")
        }
    }
    
    /**
     * Get the current learned thresholds for use in hard blocks.
     * Returns a data class with all threshold values.
     */
    fun getLearnedThresholds() = LearnedThresholds(
        rugcheckMin = learnedRugcheckThreshold,
        buyPressureMin = learnedMinBuyPressure,
        topHolderMax = learnedMaxTopHolder,
        liquidityMin = learnedMinLiquidity,
    )
    
    data class LearnedThresholds(
        val rugcheckMin: Int,
        val buyPressureMin: Double,
        val topHolderMax: Double,
        val liquidityMin: Double,
    )
    
    /**
     * Get current learning status including sample sizes and confidence.
     */
    fun getLearningStatus(): LearningStatus {
        val totalSamples = rugcheckBuckets.values.sumOf { it.sampleCount }
        val avgSamplesPerBucket = if (rugcheckBuckets.isNotEmpty()) 
            totalSamples.toDouble() / rugcheckBuckets.size else 0.0
        
        return LearningStatus(
            totalSamples = totalSamples,
            thresholdsLocked = thresholdsLocked,
            minSampleSize = MIN_SAMPLE_SIZE,
            minTradesForLearning = MIN_TRADES_FOR_LEARNING,
            avgSamplesPerBucket = avgSamplesPerBucket,
            bucketsWithEnoughData = rugcheckBuckets.count { it.value.sampleCount >= MIN_SAMPLE_SIZE },
        )
    }
    
    data class LearningStatus(
        val totalSamples: Int,
        val thresholdsLocked: Boolean,
        val minSampleSize: Int,
        val minTradesForLearning: Int,
        val avgSamplesPerBucket: Double,
        val bucketsWithEnoughData: Int,
    )
    
    /**
     * Reset all learned thresholds to defaults.
     * Use this if the bot has been poisoned by bad early data.
     */
    fun resetThresholds() {
        learnedRugcheckThreshold = 15
        learnedMinBuyPressure = 15.0
        learnedMaxTopHolder = 70.0
        learnedMinLiquidity = 100.0
        thresholdsLocked = false
        
        rugcheckBuckets.clear()
        pressureBuckets.clear()
        topHolderBuckets.clear()
        
        rugcheckLosses.clear()
        rugcheckWins.clear()
        pressureLosses.clear()
        pressureWins.clear()
        topHolderLosses.clear()
        topHolderWins.clear()
        
        // Clear persisted data
        ctx.getSharedPreferences("bot_brain_thresholds", Context.MODE_PRIVATE).edit().clear().apply()
        ctx.getSharedPreferences("bot_brain_decay", Context.MODE_PRIVATE).edit().clear().apply()
        
        ErrorLogger.info("BotBrain", "🔄 THRESHOLDS RESET TO DEFAULTS - Learning will restart")
    }
    
    // ══════════════════════════════════════════════════════════════════
    // ROLLING MEMORY FUNCTIONS
    // ══════════════════════════════════════════════════════════════════
    
    /**
     * Record a trade to both recent and global memory.
     * Recent memory maintains last N trades with high weight.
     * Global memory stores long-term patterns with decay.
     */
    fun recordToMemory(
        isWin: Boolean,
        pnlPct: Double,
        phase: String,
        emaFan: String,
        source: String,
        rugcheckScore: Int,
        buyPressure: Double,
        topHolderPct: Double,
        liquidityUsd: Double,
        // NEW: Execution quality metrics (with defaults for backwards compatibility)
        holdTimeMinutes: Double = 0.0,
        maxGainPct: Double = 0.0,
        exitReason: String = "",
        tokenAgeMinutes: Double = 0.0,
    ) {
        // Calculate "left on table" - how much we missed by exiting early
        val leftOnTable = if (maxGainPct > pnlPct) maxGainPct - pnlPct else 0.0
        
        val trade = MemoryTrade(
            timestamp = System.currentTimeMillis(),
            isWin = isWin,
            pnlPct = pnlPct,
            phase = phase,
            emaFan = emaFan,
            source = source,
            rugcheckScore = rugcheckScore,
            buyPressure = buyPressure,
            topHolderPct = topHolderPct,
            liquidityUsd = liquidityUsd,
            // NEW fields
            holdTimeMinutes = holdTimeMinutes,
            maxGainPct = maxGainPct,
            leftOnTablePct = leftOnTable,
            exitReason = exitReason,
            tokenAgeMinutes = tokenAgeMinutes,
        )
        
        // Add to recent memory (FIFO, keeps last N)
        synchronized(recentMemory) {
            recentMemory.addLast(trade)
            while (recentMemory.size > RECENT_MEMORY_SIZE) {
                // Move oldest to global memory before removing
                recentMemory.removeFirst()?.let { old ->
                    synchronized(globalMemory) {
                        globalMemory.addLast(old)
                        while (globalMemory.size > GLOBAL_MEMORY_SIZE) {
                            globalMemory.removeFirst()
                        }
                    }
                }
            }
        }
        
        // Recompute stats periodically (every 10 trades)
        if ((recentMemory.size + globalMemory.size) % 10 == 0) {
            recomputeMemoryStats()
        }
        
        ErrorLogger.debug("BotBrain", "📝 Memory: recent=${recentMemory.size} global=${globalMemory.size}")
    }
    
    /**
     * Calculate weight for a trade based on age.
     * Newer trades have weight closer to 1.0, older trades decay toward 0.
     */
    private fun calculateDecayWeight(trade: MemoryTrade, referenceTime: Long): Double {
        val ageMs = referenceTime - trade.timestamp
        val ageHours = ageMs / 3_600_000.0
        // Exponential decay: weight = 0.5^(age/halfLife)
        // Half-life of ~24 hours means a trade from yesterday has 50% weight
        val halfLifeHours = 24.0
        return Math.pow(0.5, ageHours / halfLifeHours).coerceIn(0.1, 1.0)
    }
    
    /**
     * Recompute aggregated stats from recent and global memory.
     * Uses weighted averages with decay for older trades.
     */
    private fun recomputeMemoryStats() {
        val now = System.currentTimeMillis()
        
        // Recent memory stats (high weight, no decay)
        val recentTrades = synchronized(recentMemory) { recentMemory.toList() }
        val recentWins = recentTrades.count { it.isWin == true }
        val recentWinRate = if (recentTrades.isNotEmpty()) 
            recentWins.toDouble() / recentTrades.size else 0.0
        val recentAvgPnl = if (recentTrades.isNotEmpty())
            recentTrades.map { it.pnlPct }.average() else 0.0
        
        // Global memory stats (with decay weighting)
        val globalTrades = synchronized(globalMemory) { globalMemory.toList() }
        var globalWeightedWins = 0.0
        var globalTotalWeight = 0.0
        var globalWeightedPnl = 0.0
        
        for (trade in globalTrades) {
            val weight = calculateDecayWeight(trade, now)
            globalTotalWeight += weight
            if (trade.isWin == true) globalWeightedWins += weight
            globalWeightedPnl += trade.pnlPct * weight
        }
        
        val globalWinRate = if (globalTotalWeight > 0)
            globalWeightedWins / globalTotalWeight else 0.0
        val globalAvgPnl = if (globalTotalWeight > 0)
            globalWeightedPnl / globalTotalWeight else 0.0
        
        // Blended win rate: 70% recent, 30% global
        val blendedWinRate = (RECENT_WEIGHT * recentWinRate) + (GLOBAL_WEIGHT * globalWinRate)
        
        // Find top performing phases (from recent memory for adaptiveness)
        val phaseStats = recentTrades.groupBy { it.phase }
            .mapValues { (_, trades) -> 
                val wins = trades.count { it.isWin == true }
                if (trades.size >= 3) wins.toDouble() / trades.size else 0.0
            }
            .toList()
            .sortedByDescending { it.second }
            .take(5)
        
        // Find top performing sources
        val sourceStats = recentTrades.groupBy { it.source }
            .mapValues { (_, trades) ->
                val wins = trades.count { it.isWin == true }
                if (trades.size >= 3) wins.toDouble() / trades.size else 0.0
            }
            .toList()
            .sortedByDescending { it.second }
            .take(5)
        
        // Find danger zones (patterns with >70% loss rate in recent memory)
        val dangerZones = mutableListOf<String>()
        
        // Check phases with high loss rate
        for ((phase, trades) in recentTrades.groupBy { it.phase }) {
            if (trades.size >= 5) {
                val lossRate = trades.count { it.isWin == false }.toDouble() / trades.size
                if (lossRate > 0.70) {
                    dangerZones.add("phase:$phase (${(lossRate*100).toInt()}% loss)")
                }
            }
        }
        
        // Check sources with high loss rate
        for ((source, trades) in recentTrades.groupBy { it.source }) {
            if (trades.size >= 5) {
                val lossRate = trades.count { it.isWin == false }.toDouble() / trades.size
                if (lossRate > 0.70) {
                    dangerZones.add("source:$source (${(lossRate*100).toInt()}% loss)")
                }
            }
        }
        
        memoryStats = MemoryStats(
            recentWinRate = recentWinRate,
            globalWinRate = globalWinRate,
            blendedWinRate = blendedWinRate,
            recentAvgPnl = recentAvgPnl,
            globalAvgPnl = globalAvgPnl,
            recentTradeCount = recentTrades.size,
            globalTradeCount = globalTrades.size,
            topPhases = phaseStats,
            topSources = sourceStats,
            dangerZones = dangerZones,
        )
        
        ErrorLogger.info("BotBrain", "📊 MEMORY STATS: " +
            "recent=${recentTrades.size} (${(recentWinRate*100).toInt()}% win) | " +
            "global=${globalTrades.size} (${(globalWinRate*100).toInt()}% win) | " +
            "blended=${(blendedWinRate*100).toInt()}% | " +
            "dangers=${dangerZones.size}")
        
        // Update phase/source boosts based on memory
        updateBoostsFromMemory()
    }
    
    /**
     * Update phase and source boosts based on memory stats.
     * High-performing patterns get positive boosts, low-performing get negative.
     */
    private fun updateBoostsFromMemory() {
        // Phase boosts: +10 for >60% win rate, -10 for <40% win rate
        val newPhaseBoosts = mutableMapOf<String, Double>()
        for ((phase, winRate) in memoryStats.topPhases) {
            val boost = when {
                winRate >= 0.60 -> 10.0
                winRate >= 0.50 -> 5.0
                winRate < 0.30 -> -15.0
                winRate < 0.40 -> -10.0
                else -> 0.0
            }
            if (boost != 0.0) newPhaseBoosts[phase] = boost
        }
        phaseBoosts = newPhaseBoosts
        
        // Source boosts: similar logic
        val newSourceBoosts = mutableMapOf<String, Double>()
        for ((source, winRate) in memoryStats.topSources) {
            val boost = when {
                winRate >= 0.60 -> 10.0
                winRate >= 0.50 -> 5.0
                winRate < 0.30 -> -15.0
                winRate < 0.40 -> -10.0
                else -> 0.0
            }
            if (boost != 0.0) newSourceBoosts[source] = boost
        }
        sourceBoosts = newSourceBoosts
        
        if (newPhaseBoosts.isNotEmpty() || newSourceBoosts.isNotEmpty()) {
            ErrorLogger.info("BotBrain", "🎯 BOOSTS UPDATED: " +
                "phases=$newPhaseBoosts | sources=$newSourceBoosts")
        }
    }
    
    /**
     * Check if a pattern is in a danger zone based on recent memory.
     */
    fun isInDangerZone(phase: String, source: String): Boolean {
        return memoryStats.dangerZones.any { 
            it.contains("phase:$phase") || it.contains("source:$source")
        }
    }
    
    /**
     * Get memory summary for UI display.
     */
    fun getMemorySummary(): String = buildString {
        appendLine("📊 Rolling Memory:")
        appendLine("  Recent: ${memoryStats.recentTradeCount} trades (${(memoryStats.recentWinRate*100).toInt()}% win, avg ${memoryStats.recentAvgPnl.toInt()}%)")
        appendLine("  Global: ${memoryStats.globalTradeCount} trades (${(memoryStats.globalWinRate*100).toInt()}% win)")
        appendLine("  Blended: ${(memoryStats.blendedWinRate*100).toInt()}% win rate")
        if (memoryStats.dangerZones.isNotEmpty()) {
            appendLine("  ⚠️ Danger zones: ${memoryStats.dangerZones.joinToString(", ")}")
        }
        if (memoryStats.topPhases.isNotEmpty()) {
            val top = memoryStats.topPhases.firstOrNull()
            if (top != null) appendLine("  🏆 Best phase: ${top.first} (${(top.second*100).toInt()}%)")
        }
    }
    
    /**
     * Save memory to persistent storage.
     */
    fun saveMemoryToPrefs() {
        try {
            val prefs = ctx.getSharedPreferences("bot_brain_memory", Context.MODE_PRIVATE)
            val recentJson = synchronized(recentMemory) {
                org.json.JSONArray().apply {
                    recentMemory.forEach { trade ->
                        put(org.json.JSONObject().apply {
                            put("ts", trade.timestamp)
                            put("win", trade.isWin)
                            put("pnl", trade.pnlPct)
                            put("phase", trade.phase)
                            put("ema", trade.emaFan)
                            put("src", trade.source)
                            put("rug", trade.rugcheckScore)
                            put("press", trade.buyPressure)
                            put("holder", trade.topHolderPct)
                            put("liq", trade.liquidityUsd)
                        })
                    }
                }.toString()
            }
            prefs.edit().putString("recent_memory", recentJson).apply()
            ErrorLogger.info("BotBrain", "💾 Memory saved: ${recentMemory.size} recent trades")
        } catch (e: Exception) {
            ErrorLogger.error("BotBrain", "Failed to save memory: ${e.message}")
        }
    }
    
    /**
     * Load memory from persistent storage.
     */
    fun loadMemoryFromPrefs() {
        try {
            val prefs = ctx.getSharedPreferences("bot_brain_memory", Context.MODE_PRIVATE)
            val recentJson = prefs.getString("recent_memory", null) ?: return
            
            val jsonArray = org.json.JSONArray(recentJson)
            synchronized(recentMemory) {
                recentMemory.clear()
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    recentMemory.addLast(MemoryTrade(
                        timestamp = obj.getLong("ts"),
                        isWin = obj.getBoolean("win"),
                        pnlPct = obj.getDouble("pnl"),
                        phase = obj.optString("phase", ""),
                        emaFan = obj.optString("ema", ""),
                        source = obj.optString("src", ""),
                        rugcheckScore = obj.optInt("rug", 50),
                        buyPressure = obj.optDouble("press", 50.0),
                        topHolderPct = obj.optDouble("holder", 0.0),
                        liquidityUsd = obj.optDouble("liq", 0.0),
                    ))
                }
            }
            
            // Recompute stats after loading
            recomputeMemoryStats()
            
            ErrorLogger.info("BotBrain", "📂 Memory loaded: ${recentMemory.size} recent trades")
        } catch (e: Exception) {
            ErrorLogger.error("BotBrain", "Failed to load memory: ${e.message}")
        }
    }
}
