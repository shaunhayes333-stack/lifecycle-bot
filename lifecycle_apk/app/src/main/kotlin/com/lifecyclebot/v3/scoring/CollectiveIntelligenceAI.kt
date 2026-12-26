package com.lifecyclebot.v3.scoring

import com.lifecyclebot.collective.CollectiveLearning
import com.lifecyclebot.engine.ErrorLogger
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * COLLECTIVE INTELLIGENCE AI - Layer 22
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * The "Hive Mind" layer that interprets, maintains, and synthesizes collective
 * knowledge from all AATE instances connected via Turso.
 * 
 * RESPONSIBILITIES:
 * ─────────────────────────────────────────────────────────────────────────────
 * 
 * 1. DATA INTERPRETATION
 *    - Pattern quality scoring (reliability of collective patterns)
 *    - Cross-instance signal synthesis (consensus detection)
 *    - Mode performance aggregation (best modes across collective)
 * 
 * 2. DATA MAINTENANCE
 *    - Prune stale patterns (> 7 days old)
 *    - Deduplicate similar patterns from same instance
 *    - Anomaly detection (flag corrupted/outlier data)
 * 
 * 3. INTELLIGENCE FEATURES
 *    - Predict token success based on collective history
 *    - Dynamic threshold adjustment based on collective win rates
 *    - Consensus scoring (require N instances to agree)
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object CollectiveIntelligenceAI {
    
    private const val TAG = "CollectiveAI"
    
    // ═══════════════════════════════════════════════════════════════════════════
    // CONFIGURATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Data retention
    private const val MAX_PATTERN_AGE_DAYS = 7
    private const val MAX_PATTERN_AGE_MS = MAX_PATTERN_AGE_DAYS * 24 * 60 * 60 * 1000L
    
    // Consensus thresholds
    private const val MIN_INSTANCES_FOR_CONSENSUS = 2  // At least 2 instances must agree
    private const val CONSENSUS_AGREEMENT_PCT = 60.0   // 60% must agree for strong signal
    
    // Quality scoring
    private const val MIN_TRADES_FOR_QUALITY = 5       // Minimum trades to score a pattern
    private const val HIGH_QUALITY_WIN_RATE = 65.0     // Above this = high quality
    private const val LOW_QUALITY_WIN_RATE = 40.0      // Below this = low quality
    
    // Anomaly detection
    private const val ANOMALY_PNL_THRESHOLD = 500.0    // +/-500% P&L is suspicious
    private const val ANOMALY_TRADE_COUNT_MAX = 1000   // >1000 trades in pattern is suspicious
    
    // Dynamic threshold adjustment
    private const val THRESHOLD_ADJUST_STEP = 2        // Adjust by 2% at a time
    private const val MIN_CONFIDENCE_THRESHOLD = 50    // Never go below 50%
    private const val MAX_CONFIDENCE_THRESHOLD = 90    // Never go above 90%
    
    // ═══════════════════════════════════════════════════════════════════════════
    // STATE
    // ═══════════════════════════════════════════════════════════════════════════
    
    // Cached collective insights (refreshed periodically)
    private val patternQualityCache = ConcurrentHashMap<String, PatternQuality>()
    private val modePerformanceCache = ConcurrentHashMap<String, ModePerformance>()
    @Volatile private var consensusCache: Map<String, ConsensusSignal> = emptyMap()
    
    // V4.0: Network signals cache - Hot tokens from other bots
    private val peerEpoch = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var networkSignalsCache = ConcurrentHashMap<String, CollectiveLearning.NetworkSignal>()

    // V5.9.1551 — durable mint-level hive memory. networkSignals are fast/2h;
    // this cache is the longer-lived per-mint outcome edge from collective_trades.
    private val mintMemoryCache = ConcurrentHashMap<String, CollectiveLearning.CollectiveMintMemory>()

    // V5.9.1554 — derived hive alpha layers. These are aggregated from shared
    // settled outcomes and token metadata. Soft-shaping only, never authority.
    private val sourceReliabilityCache = ConcurrentHashMap<String, CollectiveLearning.SourceReliability>()
    private val creatorReputationCache = ConcurrentHashMap<String, CollectiveLearning.CreatorReputation>()
    private val rugClusterCache = ConcurrentHashMap<String, CollectiveLearning.RugCluster>()
    private val liquidityDrainCache = ConcurrentHashMap<String, CollectiveLearning.LiquidityDrainSignature>()
    private val endpointHealthCache = ConcurrentHashMap<String, CollectiveLearning.EndpointHealthRecord>()
    
    // Dynamic thresholds (adjusted based on collective performance)
    @Volatile private var dynamicConfidenceThreshold = 70
    @Volatile private var dynamicScoreThreshold = 35
    
    // Maintenance stats
    private val patternsAnalyzed = AtomicInteger(0)
    private val patternsPruned = AtomicInteger(0)
    private val anomaliesDetected = AtomicInteger(0)

    /** V5.9.1353 — TRUE RESET: drop all learned caches + counters. */
    fun reset() {
        patternQualityCache.clear(); modePerformanceCache.clear()
        consensusCache = emptyMap()
        synchronized(peerEpoch) {
            peerEpoch.incrementAndGet()
            networkSignalsCache = ConcurrentHashMap()
            MoonshotTraderAI.cleanCollectiveWinners()
            lastObserved.set(null)
        }
        mintMemoryCache.clear()
        sourceReliabilityCache.clear(); creatorReputationCache.clear()
        rugClusterCache.clear(); liquidityDrainCache.clear(); endpointHealthCache.clear()
        patternsAnalyzed.set(0); patternsPruned.set(0); anomaliesDetected.set(0)
    }
    private val lastMaintenanceMs = AtomicLong(0)
    private val lastRefreshMs = AtomicLong(0)
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA CLASSES
    // ═══════════════════════════════════════════════════════════════════════════
    
    data class PatternQuality(
        val patternKey: String,
        val qualityScore: Int,           // 0-100
        val reliability: Reliability,
        val tradeCount: Int,
        val winRate: Double,
        val avgPnlPct: Double,
        val instanceCount: Int,          // How many instances reported this pattern
        val lastUpdated: Long,
        val isAnomaly: Boolean = false,
    )
    
    enum class Reliability {
        UNTESTED,      // < 5 trades
        LOW,           // 5-20 trades, < 40% win rate
        MEDIUM,        // 20-50 trades, 40-65% win rate
        HIGH,          // 50+ trades, > 65% win rate
        PROVEN,        // 100+ trades, > 70% win rate, multiple instances
    }
    
    data class ModePerformance(
        val modeName: String,
        val collectiveWinRate: Double,
        val collectiveAvgPnl: Double,
        val totalTrades: Int,
        val activeInstances: Int,
        val rank: Int,                   // 1 = best performing mode
        val recommendation: ModeRecommendation,
    )
    
    enum class ModeRecommendation {
        STRONGLY_RECOMMENDED,  // Top 20% performer
        RECOMMENDED,           // Above average
        NEUTRAL,               // Average
        CAUTION,               // Below average
        AVOID,                 // Bottom 20% performer
    }
    
    data class TokenPrediction(
        val mint: String,
        val symbol: String,
        val successProbability: Double,  // 0-100%
        val collectiveSignal: Signal,
        val instancesReporting: Int,
        val historicalWinRate: Double,
        val avgHistoricalPnl: Double,
        val confidence: Int,
    )
    
    enum class Signal {
        STRONG_BUY,    // > 70% consensus bullish
        BUY,           // > 55% consensus bullish
        NEUTRAL,       // Mixed signals
        SELL,          // > 55% consensus bearish
        STRONG_SELL,   // > 70% consensus bearish
        NO_DATA,       // Not enough collective data
    }
    
    data class ConsensusSignal(
        val mint: String,
        val bullishInstances: Int,
        val bearishInstances: Int,
        val neutralInstances: Int,
        val totalInstances: Int,
        val consensusStrength: Double,   // 0-100%
        val signal: Signal,
        val timestamp: Long,
        val expiresAt: Long,
    )
    
    data class CollectiveInsight(
        val score: Int,                  // Contribution to V3 score (-20 to +20)
        val confidence: Int,             // Confidence adjustment (-10 to +10)
        val signal: Signal,
        val reasoning: String,
        val patternQuality: Reliability,
        val consensusStrength: Double,
    )
    
    // ═══════════════════════════════════════════════════════════════════════════
    // Research readout. No ScoreComponent or vote is emitted.
    // ═══════════════════════════════════════════════════════════════════════════
    
    private val lastObserved = java.util.concurrent.atomic.AtomicReference<HiveEvidence.Observation?>()
    fun observeCandidate(mint: String, marketCapUsd: Double, buyPressurePct: Double) {
        val now = System.currentTimeMillis()
        val peer = currentPeer(mint, now)
        lastObserved.set(HiveEvidence.Observation(mint, now,
            marketCapUsd.takeIf { it.isFinite() && it > 0.0 },
            buyPressurePct.takeIf { it in 0.0..100.0 },
            peer?.id, peer?.timestamp))
    }

    fun lastObservation() = lastObserved.get()

    private fun currentPeer(mint: String, now: Long = System.currentTimeMillis()) =
        networkSignalsCache[mint]?.takeIf { it.mint == mint && HiveEvidence.current(it.timestamp, it.expiresAt, now) }

    internal fun isCurrentReport(signal: CollectiveLearning.NetworkSignal) =
        CollectiveLearning.isEnabled() && com.lifecyclebot.engine.BotService.status.running &&
            currentPeer(signal.mint) === signal

    internal fun matchesReport(mint: String, reportId: Long, at: Long): Boolean {
        val signal = currentPeer(mint) ?: return false
        return reportId > 0 && signal.id == reportId && signal.timestamp == at
    }

    private fun currentConsensus(mint: String, now: Long = System.currentTimeMillis()) =
        consensusCache[mint]?.takeIf { HiveEvidence.current(it.timestamp, it.expiresAt, now) }

    /** Offline comparison with the previous algorithm only. */
    internal fun historicalComparison(
        mint: String,
        symbol: String,
        source: String,
        liquidityUsd: Double,
        v3Score: Int,
        v3Confidence: Int,
        marketCapUsd: Double = 0.0,
        buyPressurePct: Double = 0.0,
    ): CollectiveInsight {
        
        if (!CollectiveLearning.isEnabled()) {
            return CollectiveInsight(
                score = 0,
                confidence = 0,
                signal = Signal.NO_DATA,
                reasoning = "Collective learning disabled",
                patternQuality = Reliability.UNTESTED,
                consensusStrength = 0.0
            )
        }
        
        try {
            // V5.9.617: Prime per-token prediction from collective pattern data.
            // Was dead code before — predictTokenSuccess was defined but never
            // invoked, so the strongest hivemind signal (±15/-18 score, ±8/-10
            // conf) never reached scoring. Now we compute it on demand.
            val prediction = try {
                predictTokenSuccess(mint, symbol, source, liquidityUsd)
            } catch (_: Exception) { null }
            
            // 2. Check consensus signals
            val consensus = currentConsensus(mint)
            
            // 3. Get pattern quality for this source
            val patternKey = "${source}_${getLiquidityBucket(liquidityUsd)}"
            val patternQuality = patternQualityCache[patternKey]
            
            // 4. V4.0: Check network signals cache for hot tokens from other bots
            val networkSignal = currentPeer(mint)

            // 5. V5.9.1551: Durable mint-level hive memory from collective_trades.
            val mintMemory = mintMemoryCache[mint]

            // 6. V5.9.1554: Derived source reliability + creator reputation.
            val tokenMeta = try { CollectiveLearning.getCachedTokenMint(mint) } catch (_: Exception) { null }
            val sourceReliability = findSourceReliability(source)
            val creatorReputation = tokenMeta?.creatorAddress?.takeIf { it.isNotBlank() }?.let { creatorReputationCache[it] }
            val creatorRugCluster = tokenMeta?.creatorAddress?.takeIf { it.isNotBlank() }?.let { rugClusterCache["CREATOR:$it"] }
            val sourceRugCluster = findRugClusterForSource(source)
            val dexRugCluster = tokenMeta?.pairDex?.takeIf { it.isNotBlank() }?.let { rugClusterCache["DEX:$it"] }
            val drainSignature = findDrainSignature(source, tokenMeta?.pairDex ?: "", tokenMeta?.creatorAddress ?: "")
            
            // Calculate score adjustment based on collective data
            var scoreAdj = 0
            var confAdj = 0
            var reasoning = mutableListOf<String>()
            
            // ═══════════════════════════════════════════════════════════════════
            // V4.0: NETWORK SIGNAL BOOST - The Hive Mind Working Together
            // When other bots broadcast a winner, THIS bot gets a score boost!
            // ═══════════════════════════════════════════════════════════════════
            if (networkSignal != null) {
                when (networkSignal.signalType) {
                    "MEGA_WINNER" -> {
                        // Another bot made 50%+ on this token - BIG BOOST
                        scoreAdj += 25
                        confAdj += 12
                        reasoning.add("🔥NETWORK_MEGA(+${networkSignal.pnlPct.toInt()}%)")
                    }
                    "HOT_TOKEN" -> {
                        // Another bot made 20%+ - solid boost
                        scoreAdj += 15
                        confAdj += 8
                        reasoning.add("🌐NETWORK_HOT(+${networkSignal.pnlPct.toInt()}%)")
                    }
                    "AVOID" -> {
                        // Another bot lost big - PENALIZE
                        scoreAdj -= 20
                        confAdj -= 10
                        reasoning.add("⚠️NETWORK_AVOID(${networkSignal.pnlPct.toInt()}%)")
                    }
                }
                
                // Acknowledgements are neither direction nor independent outcomes.

            }
            
            // ═══════════════════════════════════════════════════════════════════
            // V5.9.1551: DURABLE MINT MEMORY EDGE
            // Every bot's completed outcomes on this exact mint now become a
            // reusable shared edge. This is soft shaping, not a hard veto.
            // Multi-instance evidence carries more weight than one noisy report.
            // ═══════════════════════════════════════════════════════════════════
            if (mintMemory != null) {
                val crossInstance = mintMemory.instanceCount >= MIN_INSTANCES_FOR_CONSENSUS
                val wr = mintMemory.winRate
                val ageMins = (System.currentTimeMillis() - mintMemory.lastSeen).coerceAtLeast(0L) / 60_000L
                when {
                    crossInstance && mintMemory.losses >= 2 && mintMemory.avgPnlPct <= -8.0 -> {
                        scoreAdj -= 20
                        confAdj -= 8
                        reasoning.add("HIVE_MINT_TOXIC(${mintMemory.losses}L/${mintMemory.instanceCount}bots avg=${mintMemory.avgPnlPct.toInt()}%)")
                    }
                    mintMemory.worstPnlPct <= -25.0 && mintMemory.losses >= 1 -> {
                        scoreAdj -= if (crossInstance) 16 else 10
                        confAdj -= if (crossInstance) 7 else 4
                        reasoning.add("HIVE_MINT_BIG_LOSS(${mintMemory.worstPnlPct.toInt()}%)")
                    }
                    crossInstance && mintMemory.wins >= 2 && wr >= 55.0 && mintMemory.avgPnlPct >= 8.0 -> {
                        scoreAdj += 18
                        confAdj += 8
                        reasoning.add("HIVE_MINT_PROVEN(${wr.toInt()}%WR/${mintMemory.instanceCount}bots avg=+${mintMemory.avgPnlPct.toInt()}%)")
                    }
                    mintMemory.bestPnlPct >= 25.0 && mintMemory.avgPnlPct > 0.0 && ageMins <= 360 -> {
                        scoreAdj += if (crossInstance) 14 else 8
                        confAdj += if (crossInstance) 6 else 3
                        reasoning.add("HIVE_MINT_RECENT_WIN(+${mintMemory.bestPnlPct.toInt()}% ${ageMins}m)")
                    }
                    mintMemory.totalOutcomes >= 1 && mintMemory.avgPnlPct > 3.0 -> {
                        scoreAdj += if (crossInstance) 8 else 4
                        confAdj += if (crossInstance) 4 else 2
                        reasoning.add("HIVE_MINT_GREEN(avg=+${mintMemory.avgPnlPct.toInt()}%)")
                    }
                    mintMemory.totalOutcomes >= 1 && mintMemory.avgPnlPct < -3.0 -> {
                        scoreAdj -= if (crossInstance) 10 else 5
                        confAdj -= if (crossInstance) 5 else 2
                        reasoning.add("HIVE_MINT_RED(avg=${mintMemory.avgPnlPct.toInt()}%)")
                    }
                }
            }

            // ═══════════════════════════════════════════════════════════════════
            // V5.9.1554: SOURCE RELIABILITY EDGE
            // Learns which scanner feeds are actually producing settled winners,
            // not just noisy volume. This reduces slow bad-intake pressure without
            // relaxing gates or choking all discovery.
            // ═══════════════════════════════════════════════════════════════════
            if (sourceReliability != null) {
                val wr = sourceReliability.winRate
                val mature = sourceReliability.totalOutcomes >= 10 || sourceReliability.instanceCount >= 2
                when {
                    mature && wr >= 60.0 && sourceReliability.avgPnlPct >= 4.0 -> {
                        scoreAdj += 10
                        confAdj += 4
                        reasoning.add("HIVE_SOURCE_HOT(${sourceReliability.source}:${wr.toInt()}%WR avg=+${sourceReliability.avgPnlPct.toInt()}%)")
                    }
                    wr >= 55.0 && sourceReliability.avgPnlPct > 0.0 -> {
                        scoreAdj += 5
                        confAdj += 2
                        reasoning.add("HIVE_SOURCE_GREEN(${sourceReliability.source})")
                    }
                    mature && wr <= 30.0 && sourceReliability.avgPnlPct <= -4.0 -> {
                        scoreAdj -= 12
                        confAdj -= 5
                        reasoning.add("HIVE_SOURCE_COLD(${sourceReliability.source}:${wr.toInt()}%WR)")
                    }
                    sourceReliability.worstPnlPct <= -25.0 && sourceReliability.losses >= 2 -> {
                        scoreAdj -= 8
                        confAdj -= 3
                        reasoning.add("HIVE_SOURCE_RUGGY(${sourceReliability.source})")
                    }
                }
            }

            // ═══════════════════════════════════════════════════════════════════
            // V5.0.3826: HIVE PATTERN FAMILY EDGE
            // Uses the newly-uploaded TokenWinMemory aggregates from collective_patterns.
            // Soft-shaping only: bounded to keep hive patterns from overriding local gates.
            // ═══════════════════════════════════════════════════════════════════
            val hivePatternEdges = try {
                CollectiveLearning.getPatternEdgesForCandidate(
                    symbol = symbol,
                    source = source,
                    liquidityUsd = liquidityUsd,
                    marketCapUsd = marketCapUsd,
                    buyPressurePct = buyPressurePct,
                    limit = 4,
                )
            } catch (_: Exception) { emptyList() }
            if (hivePatternEdges.isNotEmpty()) {
                val edgeScore = hivePatternEdges.sumOf { it.scoreAdj }.coerceIn(-14, 14)
                val edgeConf = hivePatternEdges.sumOf { it.confAdj }.coerceIn(-5, 5)
                scoreAdj += edgeScore
                confAdj += edgeConf
                val tag = hivePatternEdges.take(2).joinToString(",") {
                    "${it.patternType}:${it.patternValue} ${it.winRate.toInt()}%/${it.totalTrades} avg=${it.avgPnlPct.toInt()}%"
                }
                reasoning.add("HIVE_PATTERN_EDGE($tag)")
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HIVE_PATTERN_EDGE_APPLIED") } catch (_: Throwable) {}
            }

            // ═══════════════════════════════════════════════════════════════════
            // V5.9.1554: CREATOR WALLET REPUTATION EDGE
            // Repeated deployer behavior is one of the highest-alpha shared DB
            // signals. Still soft-shaping: FDG/original hard safety is authority.
            // ═══════════════════════════════════════════════════════════════════
            if (creatorReputation != null) {
                val wr = creatorReputation.winRate
                val multiToken = creatorReputation.tokenCount >= 2
                when {
                    creatorReputation.rugLikeLosses >= 2 || (multiToken && creatorReputation.avgPnlPct <= -10.0) -> {
                        scoreAdj -= 18
                        confAdj -= 8
                        reasoning.add("HIVE_CREATOR_TOXIC(${creatorReputation.tokenCount}t rugs=${creatorReputation.rugLikeLosses})")
                    }
                    creatorReputation.worstPnlPct <= -30.0 && creatorReputation.losses >= 1 -> {
                        scoreAdj -= 10
                        confAdj -= 4
                        reasoning.add("HIVE_CREATOR_BIGLOSS(${creatorReputation.worstPnlPct.toInt()}%)")
                    }
                    multiToken && wr >= 60.0 && creatorReputation.avgPnlPct >= 5.0 -> {
                        scoreAdj += 10
                        confAdj += 4
                        reasoning.add("HIVE_CREATOR_GREEN(${wr.toInt()}%WR/${creatorReputation.tokenCount}t)")
                    }
                }
            }

            // ═══════════════════════════════════════════════════════════════════
            // V5.9.1555: GLOBAL RUG CLUSTERS + LIQUIDITY-DRAIN SIGNATURES
            // Clustered by creator/source/dex and by short-hold heavy-loss paths.
            // This is shared scar tissue: repeated fleet losses damp future
            // candidates before they burn scan/execution cycles again.
            // ═══════════════════════════════════════════════════════════════════
            val strongestRug = listOfNotNull(creatorRugCluster, sourceRugCluster, dexRugCluster)
                .maxWithOrNull(compareBy<CollectiveLearning.RugCluster> { it.rugLikeLosses }.thenByDescending { it.worstPnlPct * -1.0 })
            if (strongestRug != null) {
                when {
                    strongestRug.rugLikeLosses >= 3 || strongestRug.avgPnlPct <= -15.0 -> {
                        scoreAdj -= 16
                        confAdj -= 7
                        reasoning.add("HIVE_RUG_CLUSTER(${strongestRug.clusterType}:${strongestRug.rugLikeLosses}r worst=${strongestRug.worstPnlPct.toInt()}%)")
                    }
                    strongestRug.rugLikeLosses >= 2 -> {
                        scoreAdj -= 9
                        confAdj -= 4
                        reasoning.add("HIVE_RUG_WARN(${strongestRug.clusterType}:${strongestRug.rugLikeLosses}r)")
                    }
                }
            }
            if (drainSignature != null) {
                when {
                    drainSignature.events >= 3 || drainSignature.worstPnlPct <= -30.0 -> {
                        scoreAdj -= 14
                        confAdj -= 6
                        reasoning.add("HIVE_DRAIN_SIG(${drainSignature.events}x hold=${drainSignature.avgHoldMins.toInt()}m worst=${drainSignature.worstPnlPct.toInt()}%)")
                    }
                    drainSignature.events >= 2 -> {
                        scoreAdj -= 8
                        confAdj -= 3
                        reasoning.add("HIVE_DRAIN_WARN(${drainSignature.events}x)")
                    }
                }
            }

            // Token-specific prediction
            if (prediction != null && prediction.instancesReporting >= MIN_INSTANCES_FOR_CONSENSUS) {
                when (prediction.collectiveSignal) {
                    Signal.STRONG_BUY -> {
                        scoreAdj += 15
                        confAdj += 8
                        reasoning.add("HIVE_STRONG_BUY(${prediction.successProbability.toInt()}%)")
                    }
                    Signal.BUY -> {
                        scoreAdj += 8
                        confAdj += 4
                        reasoning.add("HIVE_BUY(${prediction.successProbability.toInt()}%)")
                    }
                    Signal.SELL -> {
                        scoreAdj -= 10
                        confAdj -= 5
                        reasoning.add("HIVE_SELL")
                    }
                    Signal.STRONG_SELL -> {
                        scoreAdj -= 18
                        confAdj -= 10
                        reasoning.add("HIVE_STRONG_SELL")
                    }
                    else -> {}
                }
            }
            
            // Consensus signal
            if (consensus != null && consensus.totalInstances >= MIN_INSTANCES_FOR_CONSENSUS) {
                if (consensus.consensusStrength >= 70) {
                    when (consensus.signal) {
                        Signal.STRONG_BUY -> {
                            scoreAdj += 5
                            reasoning.add("CONSENSUS_70%+")
                        }
                        Signal.STRONG_SELL -> {
                            scoreAdj -= 8
                            reasoning.add("CONSENSUS_BEARISH_70%+")
                        }
                        else -> {}
                    }
                }
            }
            
            // Pattern quality adjustment
            if (patternQuality != null) {
                when (patternQuality.reliability) {
                    Reliability.PROVEN -> {
                        if (patternQuality.winRate >= HIGH_QUALITY_WIN_RATE) {
                            scoreAdj += 5
                            confAdj += 3
                            reasoning.add("PROVEN_PATTERN(${patternQuality.winRate.toInt()}%WR)")
                        }
                    }
                    Reliability.HIGH -> {
                        if (patternQuality.winRate >= 60) {
                            scoreAdj += 3
                            confAdj += 2
                        }
                    }
                    Reliability.LOW -> {
                        scoreAdj -= 3
                        confAdj -= 2
                        reasoning.add("LOW_QUALITY_PATTERN")
                    }
                    else -> {}
                }
                
                // Anomaly penalty
                if (patternQuality.isAnomaly) {
                    scoreAdj -= 10
                    confAdj -= 5
                    reasoning.add("ANOMALY_DETECTED")
                }
            }
            
            // Apply dynamic threshold check
            if (v3Confidence < dynamicConfidenceThreshold) {
                confAdj -= 2
                reasoning.add("BELOW_COLLECTIVE_THRESHOLD")
            }

            // ── V5.9.837 — V3 vs Hivemind cross-check (v3Score consumer) ──
            // v3Score was a function parameter for the entire lifetime of
            // CollectiveIntelligenceAI and was silently dropped. Wire it as
            // a sanity check between THIS bot's V3 verdict and the network's
            // collective verdict. When V3 strongly disagrees with a
            // network-driven score adjustment, we damp the adjustment so the
            // hivemind can't fully override local intelligence.
            //
            // Pattern: only fires when network signal is contributing the
            // bulk of scoreAdj (>= +15 or <= -10). Otherwise neutral.
            if (networkSignal != null && v3Confidence >= 40) {
                val v3SaysBuy = v3Score >= 50
                val v3SaysFade = v3Score < 30
                when {
                    // Hivemind says BUY but local V3 says fade → trust local
                    scoreAdj >= 15 && v3SaysFade -> {
                        scoreAdj -= 8
                        confAdj  -= 3
                        reasoning.add("V3_DISAGREE_NET_BUY(v3=$v3Score)")
                    }
                    // Hivemind says AVOID but local V3 strongly buys → soften penalty
                    scoreAdj <= -10 && v3SaysBuy -> {
                        scoreAdj += 5
                        confAdj  += 2
                        reasoning.add("V3_DISAGREE_NET_AVOID(v3=$v3Score)")
                    }
                    // Both agree strongly → confidence boost (no score change)
                    scoreAdj >= 15 && v3SaysBuy -> {
                        confAdj += 3
                        reasoning.add("V3_CONFIRMS_NET(v3=$v3Score)")
                    }
                    else -> { /* no cross-check fire */ }
                }
            }

            // V4.0: Clamp adjustments (higher max due to network signals)
            scoreAdj = scoreAdj.coerceIn(-30, 30)
            confAdj = confAdj.coerceIn(-15, 15)
            
            val finalSignal = when {
                networkSignal?.signalType == "MEGA_WINNER" -> Signal.STRONG_BUY
                networkSignal?.signalType == "HOT_TOKEN" -> Signal.BUY
                networkSignal?.signalType == "AVOID" -> Signal.STRONG_SELL
                mintMemory != null && mintMemory.avgPnlPct >= 8.0 && mintMemory.winRate >= 55.0 -> Signal.BUY
                mintMemory != null && mintMemory.avgPnlPct <= -8.0 -> Signal.SELL
                else -> prediction?.collectiveSignal ?: consensus?.signal ?: Signal.NO_DATA
            }
            
            return CollectiveInsight(
                score = scoreAdj,
                confidence = confAdj,
                signal = finalSignal,
                reasoning = if (reasoning.isEmpty()) "NO_COLLECTIVE_DATA" else reasoning.joinToString("|"),
                patternQuality = patternQuality?.reliability ?: Reliability.UNTESTED,
                consensusStrength = consensus?.consensusStrength ?: 0.0
            )
            
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Scoring error: ${e.message}")
            return CollectiveInsight(
                score = 0,
                confidence = 0,
                signal = Signal.NO_DATA,
                reasoning = "ERROR",
                patternQuality = Reliability.UNTESTED,
                consensusStrength = 0.0
            )
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA INTERPRETATION
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Analyze and score pattern quality from collective data.
     */
    suspend fun analyzePatternQuality() {
        if (!CollectiveLearning.isEnabled()) return
        
        try {
            val patterns = CollectiveLearning.downloadAllPatterns()
            
            for (pattern in patterns) {
                val key = pattern.patternKey
                val tradeCount = pattern.totalTrades
                val winRate = if (tradeCount > 0) {
                    pattern.wins.toDouble() / tradeCount * 100
                } else 0.0
                val avgPnl = pattern.avgPnlPct
                
                // Determine reliability
                val reliability = when {
                    tradeCount < MIN_TRADES_FOR_QUALITY -> Reliability.UNTESTED
                    tradeCount >= 100 && winRate >= 70 && pattern.instanceCount >= 2 -> Reliability.PROVEN
                    tradeCount >= 50 && winRate >= HIGH_QUALITY_WIN_RATE -> Reliability.HIGH
                    tradeCount >= 20 && winRate >= LOW_QUALITY_WIN_RATE -> Reliability.MEDIUM
                    else -> Reliability.LOW
                }
                
                // Calculate quality score (0-100)
                val qualityScore = calculateQualityScore(tradeCount, winRate, avgPnl, pattern.instanceCount)
                
                // Check for anomalies
                val isAnomaly = detectAnomaly(tradeCount, avgPnl, winRate)
                
                patternQualityCache[key] = PatternQuality(
                    patternKey = key,
                    qualityScore = qualityScore,
                    reliability = reliability,
                    tradeCount = tradeCount,
                    winRate = winRate,
                    avgPnlPct = avgPnl,
                    instanceCount = pattern.instanceCount,
                    lastUpdated = System.currentTimeMillis(),
                    isAnomaly = isAnomaly
                )
                
                patternsAnalyzed.incrementAndGet()
                
                if (isAnomaly) {
                    anomaliesDetected.incrementAndGet()
                    ErrorLogger.info(TAG, "🚨 ANOMALY: $key | trades=$tradeCount pnl=$avgPnl% WR=$winRate%")
                }
            }
            
            ErrorLogger.info(TAG, "📊 Analyzed ${patterns.size} patterns | " +
                "${anomaliesDetected.get()} anomalies detected")
            
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Pattern analysis error: ${e.message}")
        }
    }
    
    /**
     * Aggregate mode performance across all instances.
     */
    suspend fun aggregateModePerformance() {
        if (!CollectiveLearning.isEnabled()) return
        
        try {
            val modeStats = CollectiveLearning.downloadModeStatsForAI()
            val modeList = mutableListOf<ModePerformance>()
            
            for ((modeName, stats) in modeStats) {
                // V5.9.220+: Use only decisive trades (wins+losses) for WR, not totalTrades
                val decisiveStats = stats.totalTrades.coerceAtLeast(stats.wins)
                val winRate = if (decisiveStats > 0) {
                    stats.wins.toDouble() / decisiveStats * 100
                } else 0.0
                
                modeList.add(ModePerformance(
                    modeName = modeName,
                    collectiveWinRate = winRate,
                    collectiveAvgPnl = stats.avgPnlPct,
                    totalTrades = stats.totalTrades,
                    activeInstances = stats.instanceCount,
                    rank = 0,  // Will be set after sorting
                    recommendation = ModeRecommendation.NEUTRAL
                ))
            }
            
            // Sort by win rate and assign ranks
            val sorted = modeList.sortedByDescending { it.collectiveWinRate }
            val total = sorted.size.coerceAtLeast(1)
            
            sorted.forEachIndexed { index, mode ->
                val percentile = (index.toDouble() / total) * 100
                val recommendation = when {
                    percentile <= 20 -> ModeRecommendation.STRONGLY_RECOMMENDED
                    percentile <= 40 -> ModeRecommendation.RECOMMENDED
                    percentile <= 60 -> ModeRecommendation.NEUTRAL
                    percentile <= 80 -> ModeRecommendation.CAUTION
                    else -> ModeRecommendation.AVOID
                }
                
                modePerformanceCache[mode.modeName] = mode.copy(
                    rank = index + 1,
                    recommendation = recommendation
                )
            }
            
            // Log top performers
            sorted.take(3).forEach { mode ->
                ErrorLogger.info(TAG, "🏆 TOP MODE: ${mode.modeName} | " +
                    "WR=${mode.collectiveWinRate.toInt()}% | " +
                    "trades=${mode.totalTrades}")
            }
            
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Mode aggregation error: ${e.message}")
        }
    }
    
    /**
     * Synthesize cross-instance signals for consensus detection.
     */
    suspend fun synthesizeConsensus() {
        if (!CollectiveLearning.isEnabled()) return
        
        try {
            val signals = CollectiveLearning.downloadRecentSignals()
            val now = System.currentTimeMillis()
            val next = HashMap<String, ConsensusSignal>()
            val tokenSignals = HiveEvidence.distinct(signals.map {
                HiveEvidence.Report(it.mint, it.instanceId, it.timestamp, it.expiresAt, it.signal)
            }, now, CollectiveLearning.getInstanceId())
            for ((mint, signalList) in tokenSignals) {
                val bullish = signalList.count { it.direction > 0 }
                val bearish = signalList.count { it.direction < 0 }
                val neutral = signalList.size - bullish - bearish
                val total = signalList.size
                
                val consensusStrength = if (total > 0) {
                    (max(bullish, bearish).toDouble() / total) * 100
                } else 0.0
                
                val signal = when {
                    total < MIN_INSTANCES_FOR_CONSENSUS -> Signal.NO_DATA
                    bullish > bearish && consensusStrength >= 70 -> Signal.STRONG_BUY
                    bullish > bearish && consensusStrength >= CONSENSUS_AGREEMENT_PCT -> Signal.BUY
                    bearish > bullish && consensusStrength >= 70 -> Signal.STRONG_SELL
                    bearish > bullish && consensusStrength >= CONSENSUS_AGREEMENT_PCT -> Signal.SELL
                    else -> Signal.NEUTRAL
                }
                
                next[mint] = ConsensusSignal(
                    mint = mint,
                    bullishInstances = bullish,
                    bearishInstances = bearish,
                    neutralInstances = neutral,
                    totalInstances = total,
                    consensusStrength = consensusStrength,
                    signal = signal,
                    timestamp = signalList.maxOf { it.at },
                    expiresAt = signalList.minOf { it.until }
                )
            }
            
            consensusCache = next
            ErrorLogger.info(TAG, "🤝 Consensus synthesized for ${tokenSignals.size} tokens")
            
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Consensus synthesis error: ${e.message}")
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // DATA MAINTENANCE
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Run full maintenance cycle (prune, dedupe, anomaly scan).
     */
    suspend fun runMaintenance() {
        if (!CollectiveLearning.isEnabled()) return
        
        val startTime = System.currentTimeMillis()
        ErrorLogger.info(TAG, "🧹 Starting collective maintenance...")
        
        try {
            // 1. Prune stale patterns
            val pruned = pruneStalePatterns()
            
            // 2. Deduplicate patterns
            val deduped = deduplicatePatterns()
            
            // 3. Run anomaly scan
            val anomalies = scanForAnomalies()
            
            // 4. Update dynamic thresholds
            updateDynamicThresholds()
            
            lastMaintenanceMs.set(System.currentTimeMillis())
            
            val elapsed = System.currentTimeMillis() - startTime
            ErrorLogger.info(TAG, "🧹 Maintenance complete in ${elapsed}ms | " +
                "pruned=$pruned deduped=$deduped anomalies=$anomalies")
            
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Maintenance error: ${e.message}")
        }
    }
    
    /**
     * Prune patterns older than MAX_PATTERN_AGE_DAYS.
     */
    private suspend fun pruneStalePatterns(): Int {
        val cutoffTime = System.currentTimeMillis() - MAX_PATTERN_AGE_MS
        var pruned = 0
        
        try {
            pruned = CollectiveLearning.pruneOldPatterns(cutoffTime)
            patternsPruned.addAndGet(pruned)
            
            // Also clear stale cache entries
            val staleKeys = patternQualityCache.filter { 
                it.value.lastUpdated < cutoffTime 
            }.keys
            staleKeys.forEach { patternQualityCache.remove(it) }
            
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "Prune error: ${e.message}")
        }
        
        return pruned
    }
    
    /**
     * Deduplicate similar patterns from same instance.
     */
    private suspend fun deduplicatePatterns(): Int {
        // This would require more complex logic to identify duplicates
        // For now, CollectiveLearning handles this via UPSERT
        return 0
    }
    
    /**
     * Scan for anomalous data.
     */
    private suspend fun scanForAnomalies(): Int {
        var anomalyCount = 0
        
        for ((key, quality) in patternQualityCache) {
            if (detectAnomaly(quality.tradeCount, quality.avgPnlPct, quality.winRate)) {
                anomalyCount++
                
                // Mark as anomaly in cache
                patternQualityCache[key] = quality.copy(isAnomaly = true)
                
                // Could also flag in database for review
                ErrorLogger.info(TAG, "🚨 Anomaly flagged: $key")
            }
        }
        
        return anomalyCount
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // INTELLIGENCE FEATURES
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Predict token success based on collective history.
     */
    fun predictTokenSuccess(
        mint: String,
        symbol: String,
        source: String,
        liquidityUsd: Double,
    ): TokenPrediction {
        
        
        // Calculate prediction based on available data
        val patternKey = "${source}_${getLiquidityBucket(liquidityUsd)}"
        val patternQuality = patternQualityCache[patternKey]
        val consensus = currentConsensus(mint)
        
        val historicalWinRate = patternQuality?.winRate ?: 50.0
        val avgPnl = patternQuality?.avgPnlPct ?: 0.0
        val instanceCount = max(patternQuality?.instanceCount ?: 0, consensus?.totalInstances ?: 0)
        
        // Calculate success probability
        val successProb = when {
            instanceCount < MIN_INSTANCES_FOR_CONSENSUS -> 50.0  // No data, neutral
            historicalWinRate >= 70 && avgPnl > 10 -> 75.0 + (historicalWinRate - 70) * 0.5
            historicalWinRate >= 60 -> 60.0 + (historicalWinRate - 60) * 0.5
            historicalWinRate >= 50 -> 50.0 + (historicalWinRate - 50) * 0.5
            else -> 30.0 + historicalWinRate * 0.3
        }.coerceIn(10.0, 95.0)
        
        val signal = when {
            successProb >= 75 -> Signal.STRONG_BUY
            successProb >= 60 -> Signal.BUY
            successProb >= 45 -> Signal.NEUTRAL
            successProb >= 30 -> Signal.SELL
            else -> Signal.STRONG_SELL
        }
        
        val prediction = TokenPrediction(
            mint = mint,
            symbol = symbol,
            successProbability = successProb,
            collectiveSignal = signal,
            instancesReporting = instanceCount,
            historicalWinRate = historicalWinRate,
            avgHistoricalPnl = avgPnl,
            confidence = (successProb * 0.8 + instanceCount * 2).toInt().coerceIn(0, 100)
        )
        
        return prediction
    }
    
    /**
     * Update dynamic thresholds based on collective performance.
     */
    private fun updateDynamicThresholds() {
        // Calculate collective win rate
        val totalWins = patternQualityCache.values.sumOf { 
            (it.tradeCount * it.winRate / 100).toInt() 
        }
        val totalTrades = patternQualityCache.values.sumOf { it.tradeCount }
        
        if (totalTrades < 100) return  // Not enough data
        
        val collectiveWinRate = totalWins.toDouble() / totalTrades * 100
        
        // Adjust thresholds based on performance
        when {
            collectiveWinRate >= 65 -> {
                // Performing well, can be slightly more aggressive
                dynamicConfidenceThreshold = (dynamicConfidenceThreshold - THRESHOLD_ADJUST_STEP)
                    .coerceIn(MIN_CONFIDENCE_THRESHOLD, MAX_CONFIDENCE_THRESHOLD)
            }
            collectiveWinRate <= 45 -> {
                // Performing poorly, be more conservative
                dynamicConfidenceThreshold = (dynamicConfidenceThreshold + THRESHOLD_ADJUST_STEP)
                    .coerceIn(MIN_CONFIDENCE_THRESHOLD, MAX_CONFIDENCE_THRESHOLD)
            }
        }
        
        ErrorLogger.info(TAG, "📊 Collective WR=${collectiveWinRate.toInt()}% | " +
            "Dynamic threshold=${dynamicConfidenceThreshold}%")
    }
    
    /**
     * Get consensus requirement for a token.
     * Returns true if token has sufficient consensus to trade.
     */
    fun hasConsensus(mint: String): Boolean {
        val consensus = currentConsensus(mint) ?: return false
        return consensus.totalInstances >= MIN_INSTANCES_FOR_CONSENSUS &&
               consensus.consensusStrength >= CONSENSUS_AGREEMENT_PCT
    }
    
    /**
     * Get mode recommendation from collective data.
     */
    fun getModeRecommendation(modeName: String): ModeRecommendation {
        return modePerformanceCache[modeName]?.recommendation ?: ModeRecommendation.NEUTRAL
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // REFRESH & STATS
    // ═══════════════════════════════════════════════════════════════════════════
    
    /**
     * Full refresh of all collective intelligence caches.
     * Should be called periodically (e.g., every 15 minutes).
     * 
     * V4.0: Now also refreshes NETWORK SIGNALS - hot tokens from other bots!
     */
    suspend fun refresh() {
        if (!CollectiveLearning.isEnabled()) return
        
        val startTime = System.currentTimeMillis()
        ErrorLogger.info(TAG, "🧠 Refreshing collective intelligence...")
        
        // Run all analysis in parallel
        coroutineScope {
            launch { analyzePatternQuality() }
            launch { aggregateModePerformance() }
            launch { synthesizeConsensus() }
            launch { refreshNetworkSignals() }  // V4.0: New!
            launch { refreshMintMemory() }      // V5.9.1551: durable per-mint edge
            launch { refreshSourceReliability() } // V5.9.1554: source WR/PnL edge
            launch { refreshCreatorReputation() } // V5.9.1554: deployer reputation edge
            launch { refreshRugClusters() }       // V5.9.1555: global rug clusters
            launch { refreshLiquidityDrains() }   // V5.9.1555: liquidity-drain signatures
            launch { refreshEndpointHealth() }    // V5.9.1555: endpoint telemetry cache
        }
        
        lastRefreshMs.set(System.currentTimeMillis())
        
        val elapsed = System.currentTimeMillis() - startTime
        ErrorLogger.info(TAG, "🧠 Refresh complete in ${elapsed}ms | " +
            "patterns=${patternQualityCache.size} | " +
            "modes=${modePerformanceCache.size} | " +
            "consensus=${consensusCache.size} | " +
            "network=${networkSignalsCache.size} | " +
            "mintMemory=${mintMemoryCache.size} | " +
            "sources=${sourceReliabilityCache.size} | " +
            "creators=${creatorReputationCache.size} | " +
            "rugClusters=${rugClusterCache.size} | " +
            "drains=${liquidityDrainCache.size} | " +
            "endpoints=${endpointHealthCache.size}")
    }
    
    private fun findRugClusterForSource(source: String): CollectiveLearning.RugCluster? {
        if (source.isBlank()) return null
        rugClusterCache["SOURCE:$source"]?.let { return it }
        return source.split(',', '|', '+', '/', ' ')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .mapNotNull { rugClusterCache["SOURCE:$it"] }
            .maxWithOrNull(compareBy<CollectiveLearning.RugCluster> { it.rugLikeLosses }.thenBy { it.tokenCount })
    }

    private fun findDrainSignature(source: String, pairDex: String, creatorAddress: String): CollectiveLearning.LiquidityDrainSignature? {
        val srcs = source.split(',', '|', '+', '/', ' ').map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { listOf("?") }
        val dex = pairDex.ifBlank { "?" }
        val creator = creatorAddress.ifBlank { "?" }
        val keys = mutableListOf<String>()
        srcs.forEach { keys.add("$it|$dex|$creator") }
        srcs.forEach { keys.add("$it|$dex|?") }
        srcs.forEach { keys.add("$it|?|?") }
        return keys.mapNotNull { liquidityDrainCache[it] }
            .maxWithOrNull(compareBy<CollectiveLearning.LiquidityDrainSignature> { it.events }.thenByDescending { -it.worstPnlPct })
    }

    private suspend fun refreshRugClusters() {
        if (!com.lifecyclebot.engine.BotService.status.running) return
        try {
            val rows = CollectiveLearning.downloadRugClustersForAI(500)
            rugClusterCache.clear()
            for (r in rows) if (r.clusterKey.isNotBlank()) rugClusterCache["${r.clusterType}:${r.clusterKey}"] = r
            ErrorLogger.info(TAG, "🧠 Loaded ${rows.size} rug-cluster records from hive")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "refreshRugClusters error: ${e.message}")
        }
    }

    private suspend fun refreshLiquidityDrains() {
        if (!com.lifecyclebot.engine.BotService.status.running) return
        try {
            val rows = CollectiveLearning.downloadLiquidityDrainSignaturesForAI(500)
            liquidityDrainCache.clear()
            for (r in rows) if (r.signatureKey.isNotBlank()) liquidityDrainCache[r.signatureKey] = r
            ErrorLogger.info(TAG, "🧠 Loaded ${rows.size} liquidity-drain signatures from hive")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "refreshLiquidityDrains error: ${e.message}")
        }
    }

    private suspend fun refreshEndpointHealth() {
        if (!com.lifecyclebot.engine.BotService.status.running) return
        try {
            val rows = CollectiveLearning.downloadEndpointHealthForAI(500)
            endpointHealthCache.clear()
            for (r in rows) if (r.host.isNotBlank()) endpointHealthCache["${r.regionCode}:${r.deviceModel}:${r.host}"] = r
            ErrorLogger.info(TAG, "🧠 Loaded ${rows.size} endpoint-health records from hive")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "refreshEndpointHealth error: ${e.message}")
        }
    }

    private fun findSourceReliability(source: String): CollectiveLearning.SourceReliability? {
        if (source.isBlank()) return null
        sourceReliabilityCache[source]?.let { return it }
        val parts = source.split(',', '|', '+', '/', ' ')
            .map { it.trim() }
            .filter { it.isNotBlank() }
        return parts.mapNotNull { sourceReliabilityCache[it] }
            .maxWithOrNull(compareBy<CollectiveLearning.SourceReliability> { it.instanceCount }.thenBy { it.totalOutcomes })
    }

    private suspend fun refreshSourceReliability() {
        if (!com.lifecyclebot.engine.BotService.status.running) return
        try {
            val rows = CollectiveLearning.downloadSourceReliabilityForAI(500)
            sourceReliabilityCache.clear()
            for (r in rows) if (r.source.isNotBlank()) sourceReliabilityCache[r.source] = r
            ErrorLogger.info(TAG, "🧠 Loaded ${rows.size} source-reliability records from hive")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "refreshSourceReliability error: ${e.message}")
        }
    }

    private suspend fun refreshCreatorReputation() {
        if (!com.lifecyclebot.engine.BotService.status.running) return
        try {
            val rows = CollectiveLearning.downloadCreatorReputationForAI(1000)
            creatorReputationCache.clear()
            for (r in rows) if (r.creatorAddress.isNotBlank()) creatorReputationCache[r.creatorAddress] = r
            ErrorLogger.info(TAG, "🧠 Loaded ${rows.size} creator-reputation records from hive")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "refreshCreatorReputation error: ${e.message}")
        }
    }

    /** V5.9.1551: Refresh durable mint-level hive memory from completed outcomes. */
    private suspend fun refreshMintMemory() {
        if (!com.lifecyclebot.engine.BotService.status.running) return
        try {
            val memories = CollectiveLearning.downloadMintMemoryForAI(1000)
            mintMemoryCache.clear()
            for (m in memories) {
                if (m.mint.isNotBlank()) mintMemoryCache[m.mint] = m
            }
            ErrorLogger.info(TAG, "🧠 Loaded ${memories.size} mint-memory records from hive")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "refreshMintMemory error: ${e.message}")
        }
    }

    /**
     * V4.0: Refresh network signals from other bots.
     * These are hot tokens that other bots have broadcast.
     *
     * V5.9.40: Gated behind BotService.status.running. Network signals
     * are trading-side telemetry and must not fire, log, or update the
     * shared cache while the user has the bot stopped.
     */
    private suspend fun refreshNetworkSignals() {
        if (!com.lifecyclebot.engine.BotService.status.running) {
            ErrorLogger.debug(TAG, "Skipping network signal refresh — bot not running")
            return
        }
        try {
            val generation = synchronized(peerEpoch) { peerEpoch.incrementAndGet() }
            val signals = CollectiveLearning.getNetworkSignals(50)
            
            // Publish a complete read. No old generation may win a race with reset.
            val networkSignalsCache = ConcurrentHashMap<String, CollectiveLearning.NetworkSignal>()
            
            val observedNow = System.currentTimeMillis()
            for (signal in signals) {
                if (signal.mint.isBlank() || !signal.pnlPct.isFinite() || !HiveEvidence.current(signal.timestamp, signal.expiresAt, observedNow) ||
                    signal.broadcasterId.isBlank() || signal.broadcasterId == CollectiveLearning.getInstanceId()) continue
                // V5.0.7631 — retain the strongest current peer outcome for a
                // mint. getNetworkSignals is sorted by pnl DESC, but plain map
                // assignment let a later weaker row overwrite an earlier 10x.
                networkSignalsCache.merge(signal.mint, signal) { old, incoming ->
                    if (incoming.signalType == "AVOID" && old.signalType != "AVOID") incoming
                    else if (old.signalType == "AVOID" && incoming.signalType != "AVOID") old
                    else if (incoming.pnlPct > old.pnlPct) incoming else old
                }

            }
            synchronized(peerEpoch) {
                if (generation != peerEpoch.get() || !CollectiveLearning.isEnabled() ||
                    !com.lifecyclebot.engine.BotService.status.running) return
                this.networkSignalsCache = networkSignalsCache
                // Publish the research mirror under the same generation lock as
                // reset. Network and database work remains outside this section.
                for (signal in networkSignalsCache.values) {
                    if (signal.signalType == "MEGA_WINNER" && signal.pnlPct >= 900.0) {
                        val changed = MoonshotTraderAI.recordCollectiveWinner(
                            mint = signal.mint, symbol = signal.symbol, peakGainPct = signal.pnlPct,
                            networkTraders = 1, avgEntryMcap = 0.0,
                            confidence = (signal.confidence.coerceIn(0, 100) / 100.0),
                            reportId = signal.id, reportedAt = signal.timestamp, expiresAt = signal.expiresAt,
                        )
                        if (changed) try {
                            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MOONSHOT_COLLECTIVE_10X_FEED_7631")
                        } catch (_: Throwable) {}
                    }
                }
                MoonshotTraderAI.cleanCollectiveWinners()
            }

            // Also cleanup expired signals in the database
            CollectiveLearning.cleanupExpiredSignals()
            
            ErrorLogger.info(TAG, "📡 Loaded ${networkSignalsCache.size} distinct active mints from hive")
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "refreshNetworkSignals error: ${e.message}")
        }
    }
    
    /**
     * V4.0: Get list of mints that have active network signals.
     * BotService can use this to add hot tokens to watchlist!
     */
    fun getNetworkHotMints(): List<String> {
        return networkSignalsCache.filter { 
            HiveEvidence.current(it.value.timestamp, it.value.expiresAt, System.currentTimeMillis()) && it.value.signalType in listOf("MEGA_WINNER", "HOT_TOKEN")
        }.keys.toList()
    }
    
    /** The legacy voter has a stable index. Zero is converted to abstention by its reader. */
    fun networkBoostForMint(mint: String): Int = 0

    fun hasPositiveNetworkSignal(mint: String): Boolean {
        val signal = currentPeer(mint) ?: return false
        return signal.signalType in listOf("MEGA_WINNER", "HOT_TOKEN")
    }
    
    /**
     * V4.0: Check if a mint should be avoided (negative network signal).
     */
    fun shouldAvoid(mint: String): Boolean {
        val signal = currentPeer(mint) ?: return false
        return signal.signalType == "AVOID"
    }
    
    /**
     * V5.6.29d: Get all active network signals for UI display.
     */
    fun getActiveNetworkSignals(): List<CollectiveLearning.NetworkSignal> {
        val now = System.currentTimeMillis()
        return networkSignalsCache.values.filter { HiveEvidence.current(it.timestamp, it.expiresAt, now) }
    }

    fun getMintMemory(mint: String): CollectiveLearning.CollectiveMintMemory? = mintMemoryCache[mint]
    fun getSourceReliability(source: String): CollectiveLearning.SourceReliability? = findSourceReliability(source)
    fun getCreatorReputation(creatorAddress: String): CollectiveLearning.CreatorReputation? = creatorReputationCache[creatorAddress]
    fun getEndpointHealthRecords(): List<CollectiveLearning.EndpointHealthRecord> = endpointHealthCache.values.toList()
    
    /**
     * V5.6.29d: Get last refresh time for UI.
     */
    fun getLastRefreshTime(): Long {
        return lastRefreshMs.get()
    }
    
    /**
     * Get stats for UI display.
     */
    fun getStats(): CollectiveAIStats {
        return CollectiveAIStats(
            patternsAnalyzed = patternsAnalyzed.get(),
            patternsPruned = patternsPruned.get(),
            anomaliesDetected = anomaliesDetected.get(),
            cachedPatterns = patternQualityCache.size,
            cachedModes = modePerformanceCache.size,
            cachedConsensus = consensusCache.size,
            dynamicConfThreshold = dynamicConfidenceThreshold,
            lastRefreshMs = lastRefreshMs.get(),
            lastMaintenanceMs = lastMaintenanceMs.get(),
            isEnabled = CollectiveLearning.isEnabled()
        )
    }
    
    data class CollectiveAIStats(
        val patternsAnalyzed: Int,
        val patternsPruned: Int,
        val anomaliesDetected: Int,
        val cachedPatterns: Int,
        val cachedModes: Int,
        val cachedConsensus: Int,
        val dynamicConfThreshold: Int,
        val lastRefreshMs: Long,
        val lastMaintenanceMs: Long,
        val isEnabled: Boolean,
    ) {
        fun summary(): String = buildString {
            append("🧠 CollectiveAI: ")
            append("patterns=$cachedPatterns ")
            append("modes=$cachedModes ")
            append("consensus=$cachedConsensus ")
            append("threshold=$dynamicConfThreshold% ")
            append("anomalies=$anomaliesDetected")
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // HELPER FUNCTIONS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun calculateQualityScore(
        tradeCount: Int,
        winRate: Double,
        avgPnl: Double,
        instanceCount: Int
    ): Int {
        // Weight factors
        val tradeWeight = min(tradeCount / 100.0, 1.0) * 25      // Max 25 points for 100+ trades
        val winRateWeight = (winRate / 100.0) * 40                // Max 40 points for 100% WR
        val pnlWeight = (avgPnl.coerceIn(-50.0, 50.0) + 50) / 100 * 20  // Max 20 points
        val instanceWeight = min(instanceCount / 5.0, 1.0) * 15   // Max 15 points for 5+ instances
        
        return (tradeWeight + winRateWeight + pnlWeight + instanceWeight).toInt().coerceIn(0, 100)
    }
    
    private fun detectAnomaly(tradeCount: Int, avgPnl: Double, winRate: Double): Boolean {
        return abs(avgPnl) > ANOMALY_PNL_THRESHOLD ||
               tradeCount > ANOMALY_TRADE_COUNT_MAX ||
               (tradeCount > 20 && (winRate > 95 || winRate < 5))  // Suspicious win rates
    }
    
    private fun getLiquidityBucket(liquidityUsd: Double): String {
        return when {
            liquidityUsd < 5000 -> "MICRO"
            liquidityUsd < 20000 -> "LOW"
            liquidityUsd < 50000 -> "MID"
            liquidityUsd < 200000 -> "HIGH"
            else -> "WHALE"
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.9.984 — PERSISTENCE (was AMNESIA — Doctrine #25)
    // Persists the cross-restart counters + dynamic thresholds. In-memory
    // caches stay ephemeral (rehydrated from CollectiveLearning on demand).
    // ═══════════════════════════════════════════════════════════════════════════

    fun exportState(): String {
        return try {
            val o = org.json.JSONObject()
            o.put("patternsAnalyzed",   patternsAnalyzed.get())
            o.put("patternsPruned",     patternsPruned.get())
            o.put("anomaliesDetected",  anomaliesDetected.get())
            o.put("dynConfThreshold",   dynamicConfidenceThreshold)
            o.put("dynScoreThreshold",  dynamicScoreThreshold)
            o.put("lastMaintenanceMs",  lastMaintenanceMs.get())
            o.put("lastRefreshMs",      lastRefreshMs.get())
            o.toString()
        } catch (_: Throwable) { "{}" }
    }

    fun importState(json: String) {
        try {
            val o = org.json.JSONObject(json)
            patternsAnalyzed.set(o.optInt("patternsAnalyzed", 0))
            patternsPruned.set(o.optInt("patternsPruned", 0))
            anomaliesDetected.set(o.optInt("anomaliesDetected", 0))
            dynamicConfidenceThreshold = o.optInt("dynConfThreshold", 70)
            dynamicScoreThreshold      = o.optInt("dynScoreThreshold", 35)
            lastMaintenanceMs.set(o.optLong("lastMaintenanceMs", 0L))
            lastRefreshMs.set(o.optLong("lastRefreshMs", 0L))
        } catch (_: Throwable) { /* corrupt blob — start fresh */ }
    }
}
