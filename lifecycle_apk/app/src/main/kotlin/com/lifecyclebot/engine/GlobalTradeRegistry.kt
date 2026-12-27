package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * GLOBAL TRADE REGISTRY - V4.0 THREAD-SAFE WATCHLIST & STATE MANAGEMENT
 * ═══════════════════════════════════════════════════════════════════════════════
 *
 * PROBLEM SOLVED:
 * The watchlist was randomly resetting from 31 tokens to 1 due to:
 * 1. Multiple threads reading/writing to cfg.watchlist
 * 2. ConfigStore.save() being called with stale watchlist data
 * 3. No synchronization between BotService, scanners, and AI layers
 * 4. Race conditions when tokens are added/removed simultaneously
 *
 * SOLUTION:
 * Single source of truth for ALL token tracking state:
 * - Watchlist (tokens being monitored)
 * - Active positions (across ALL layers)
 * - Duplicate suppression (prevent re-adding same token)
 * - Exposure tracking (total SOL committed)
 *
 * USAGE:
 * - ALL watchlist mutations go through GlobalTradeRegistry
 * - ConfigStore.watchlist is READ-ONLY after init
 * - Scanners call addToWatchlist() instead of modifying cfg directly
 * - BotService calls getWatchlist() to get current list
 *
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object GlobalTradeRegistry {

    private const val TAG = "GlobalTradeReg"

    // ═══════════════════════════════════════════════════════════════════════════
    // THREAD-SAFE WATCHLIST
    // ═══════════════════════════════════════════════════════════════════════════

    // Master watchlist - ConcurrentHashMap for thread safety
    // Key: mint address, Value: WatchlistEntry with metadata
    private val watchlist = ConcurrentHashMap<String, WatchlistEntry>()

    // Recently processed tokens - prevents duplicate processing in same cycle
    // Key: mint, Value: last processed timestamp
    private val recentlyProcessed = ConcurrentHashMap<String, Long>()

    // Tokens that have been rejected - prevents re-adding rejected tokens
    // Key: mint, Value: RejectionEntry
    private val rejectedTokens = ConcurrentHashMap<String, RejectionEntry>()

    // Active positions across ALL layers
    // Key: mint, Value: PositionEntry
    private val activePositions = ConcurrentHashMap<String, PositionEntry>()

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.0 PROBATION TIER
    // ═══════════════════════════════════════════════════════════════════════════
    // Single-source or low-confidence tokens must prove themselves before
    // being promoted to the main watchlist. This prevents registry flooding.
    // Key: mint, Value: ProbationEntry
    private val probation = ConcurrentHashMap<String, ProbationEntry>()

    // Counters
    private val totalTokensAdded = AtomicLong(0)
    private val totalTokensRemoved = AtomicLong(0)
    private val duplicatesBlocked = AtomicLong(0)
    private val probationPromotions = AtomicLong(0)
    private val probationRejections = AtomicLong(0)

    // Timing constants
    // V5.9.162 — aggressive bootstrap volume boost. User: "it was smashing
    // out hundreds of trades an hour". 20s duplicate/rejection cooldowns on
    // the same mint were capping re-discovery throughput on a hot watchlist;
    // 5s per-token processing cooldown was serialising evaluation of the
    // same mint across rapid scan ticks. All dropped hard for memetrader
    // volume. Bootstrap-only: tightens back above 40% learning via
    // effective*() helpers below.
    // V5.9.1518 — PATCH ITEM 4: duplicate-lane cooldown reduced 25% (20s→15s)
    // to let a hot watchlist re-discover the same mint sooner without bypassing
    // any safety gate. Bootstrap (3s) unchanged.
    private const val DUPLICATE_COOLDOWN_MS = 15_000L   // mature: 15s (was 20s, -25%)
    private const val DUPLICATE_COOLDOWN_MS_BOOTSTRAP = 3_000L
    private const val REJECTION_COOLDOWN_MS = 20_000L   // mature: 20s
    private const val REJECTION_COOLDOWN_MS_BOOTSTRAP = 3_000L
    private const val PROCESS_COOLDOWN_MS = 5_000L      // mature: 5s
    private const val PROCESS_COOLDOWN_MS_BOOTSTRAP = 1_000L

    private fun isBootstrapPhase(): Boolean = try {
        com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() &&
            com.lifecyclebot.v3.scoring.FluidLearningAI.getLearningProgress() < 0.40
    } catch (_: Exception) { false }

    private fun effectiveDuplicateCooldownMs(): Long =
        if (isBootstrapPhase()) DUPLICATE_COOLDOWN_MS_BOOTSTRAP else DUPLICATE_COOLDOWN_MS

    private fun effectiveRejectionCooldownMs(): Long =
        if (isBootstrapPhase()) REJECTION_COOLDOWN_MS_BOOTSTRAP else REJECTION_COOLDOWN_MS

    private fun effectiveProcessCooldownMs(): Long =
        if (isBootstrapPhase()) PROCESS_COOLDOWN_MS_BOOTSTRAP else PROCESS_COOLDOWN_MS

    // V5.0 Probation constants
    // V5.0.4170 — PROBATION TIGHTENING (mobile data conservation).
    // Operator dump showed PROBATION=3753 intakes per session. Dust mints
    // that never graduate sit in probation for up to 5 minutes burning
    // refresh/enrichment cycles for the whole window. Tightening MAX
    // 5min → 2min and MIN 60s → 30s evicts statistically-dead candidates
    // sooner without affecting tokens that actually mature (the bot's
    // typical promotion happens in 15–90 s based on PROBATION_RESULT
    // forensic data). Net: ~60% less probation-window refresh waste.
    // V5.0.4175 — further tightening on top of cycle-bloat unchoke. Field
    // log showed 1138 PROBATION graduations per session = probation pool
    // churn is high. Cut MAX 120s → 90s: tokens that don't graduate in
    // 90s almost never do (forensic median graduation = 45s, p95 = 80s).
    private const val PROBATION_MIN_TIME_MS = 30_000L       // 30s minimum probation (was 60s)
    private const val PROBATION_MAX_TIME_MS = 90_000L       // V5.0.4175: 120s → 90s
    private const val STALE_POSITION_MS = 30 * 60_000L     // V5.9.1506 — ghost-prune cutoff (far beyond any meme hold)
    private const val PROBATION_CONF_THRESHOLD = 50         // Confidence below this = probation
    private const val PROBATION_CONF_THRESHOLD_PAPER = 22   // V5.9.266: moderate (was 18 at V5.9.263)
    private const val PROBATION_MULTI_SOURCE_EXEMPT = true  // Multi-source tokens skip probation

    // V5.2: Paper mode flag for more aggressive token acceptance
    @Volatile
    var isPaperMode: Boolean = false

    // Maximum watchlist size to prevent memory issues
    // V5.2: Increased for paper mode learning - need more exposure
    // V5.9.369: 300→500 to give 100+ idle bench depth (user feedback)
    // V5.0.6278: 500→220. Op-report V5.0.6275 showed cycle avg=38s max=220s
    // with watchlist at 230+ tokens. The 500 ceiling was allowing scanner
    // fanout to saturate the bot loop, driving avg cycle above the 30s
    // watchdog threshold and starving intake→FDG→EXEC throughput. 220 keeps
    // ample bench for source-balance policies while restoring sub-15s cycles.
    const val MAX_WATCHLIST_SIZE = 400  // V5.0.9764 (R239, was 220): flat coins give up their seats, FlatSeat9764. V5.0.6480: canonical cap shared by admission/selector/config/audit
    private const val MAX_PROBATION_SIZE = 1_500   // V5.0.9764 (R239, was 500)

    // V5.0.3708 — STRICT SOURCE-BALANCED HOT WATCHLIST CAP.
    // Operator: "it isn't just a pumpfun bot — where are all the other exchanges,
    // apps and Solana tokens?" 1561 relaxed Pump to 65% and only reserved 20
    // non-pump slots, which let PumpPortal/PumpFun crowd out DexScreener,
    // Raydium, Meteora/Gecko, Birdeye, CoinGecko, wallet/social/app feeds.
    // Pump remains observable/promotable via probation, but it cannot be the
    // majority of the hot supervisor/UI bench.
    private const val MAX_PUMP_PORTAL_CONCURRENT = 175
    private const val MAX_PUMP_HOT_FRACTION = 0.35
    private const val MIN_NON_PUMP_RESERVED_HOT_SLOTS = 80

    private val pumpPortalRejections = AtomicLong(0)
    private val pumpPortalProbationDiversions = AtomicLong(0)

    /** Identifies whether an addedBy / source tag points at a PumpPortal-style intake. */
    private fun isPumpPortalSource(addedBy: String, source: String): Boolean {
        val tags = (addedBy + "|" + source).uppercase()
        return tags.contains("PUMP_PORTAL") ||
            tags.contains("PUMPPORTAL") ||
            tags.contains("PUMP_FUN") ||
            tags.contains("PUMPFUN") ||
            tags.contains("PUMP_GRADUATE") ||
            tags.contains("PUMPGRADUATE")
    }

    /** Count of current pump-source entries (cheap, scans the small watchlist map). */
    fun pumpPortalConcurrentCount(): Int =
        watchlist.values.count { isPumpPortalSource(it.addedBy, it.source) }

    fun sourceMixSnapshot(): Map<String, Int> = mapOf(
        "pump" to pumpPortalConcurrentCount(),
        "nonPump" to watchlist.values.count { !isPumpPortalSource(it.addedBy, it.source) },
        "total" to watchlist.size,
        "probation" to probation.size,
    )

    private fun pumpHotCapFor(totalHot: Int): Int {
        val total = totalHot.coerceAtLeast(1)
        val dynamic = kotlin.math.ceil(total * MAX_PUMP_HOT_FRACTION).toInt().coerceAtLeast(1)
        val reserveBound = if (total > MIN_NON_PUMP_RESERVED_HOT_SLOTS) {
            (total - MIN_NON_PUMP_RESERVED_HOT_SLOTS).coerceAtLeast(1)
        } else {
            dynamic
        }
        return minOf(MAX_PUMP_PORTAL_CONCURRENT, maxOf(1, minOf(dynamic, reserveBound)))
    }

    private fun hasNonPumpConfirmation(addedBy: String, source: String): Boolean {
        val tags = (addedBy + "|" + source).uppercase()
        return tags.contains("DEX_") || tags.contains("DEXSCREENER") ||
            tags.contains("RAYDIUM") || tags.contains("COINGECKO") ||
            tags.contains("GECKO") || tags.contains("METEORA") ||
            tags.contains("BIRDEYE") || tags.contains("ORCA") ||
            tags.contains("JUPITER") || tags.contains("HELIUS") ||
            tags.contains("SOLANA") || tags.contains("WALLET") ||
            tags.contains("APP") || tags.contains("CMC") || tags.contains("WHALE") ||
            tags.contains("V3_PREMIUM") || tags.contains("BOOSTED") ||
            tags.contains("TRENDING")
    }

    private fun strongPumpHotException(
        addedBy: String,
        source: String,
        initialMcap: Double,
        laneAffinity: Set<String>,
        toolAffinity: Set<String>,
    ): Boolean {
        if (!isPumpPortalSource(addedBy, source)) return false
        val tags = (addedBy + "|" + source + "|" + laneAffinity.joinToString("|") + "|" + toolAffinity.joinToString("|")).uppercase()
        val specialistAffinity = tags.contains("SHITCOIN") || tags.contains("MOONSHOT") || tags.contains("EXPRESS") || tags.contains("SNIPER") || tags.contains("MEME")
        val strongMcap = initialMcap >= 50_000.0
        val strongTooling = toolAffinity.size >= 2 || laneAffinity.size >= 2
        // V5.0.3723 — source-balance butterfly: keep the strict 35% Pump cap for
        // weak single-source Pump spam, but do not throw high-conviction fresh meme
        // candidates into slow probation purely because the quota is full. This is
        // still source-balanced: weak Pump remains capped, non-Pump reservation stays,
        // and multi-source/non-pump confirmation continues to hot-admit above.
        return specialistAffinity && (strongMcap || strongTooling)
    }

    private fun shouldDivertPumpToProbation(
        addedBy: String,
        source: String,
        initialMcap: Double = 0.0,
        laneAffinity: Set<String> = emptySet(),
        toolAffinity: Set<String> = emptySet(),
    ): Boolean {
        if (!isPumpPortalSource(addedBy, source)) return false
        if (hasNonPumpConfirmation(addedBy, source)) return false // multi-source confirmation earns hot admission
        if (strongPumpHotException(addedBy, source, initialMcap, laneAffinity, toolAffinity)) return false
        val total = watchlist.size
        if (total < 12) return false // cold start: let a few through so UI is alive
        // V5.0.3708 — strict means strict for weak single-source Pump rows. Do not
        // admit Pump merely because non-pump is sparse; strong Pump exceptions are
        // handled above and are narrow, auditable, and telemetry-visible.
        val currentPump = pumpPortalConcurrentCount()
        return currentPump >= pumpHotCapFor(total + 1)
    }

    fun pumpPortalRejectionCount(): Long = pumpPortalRejections.get()
    fun pumpPortalProbationDiversionCount(): Long = pumpPortalProbationDiversions.get()

    fun pumpPortalCapMax(): Int = MAX_PUMP_PORTAL_CONCURRENT

    data class WatchlistEntry(
        val mint: String,
        val symbol: String,
        // superseded by V5.0.8631 — the FIRST admission time, never refreshed (audit_8629 D1); was: var addedAt, refreshed on
        // every duplicate intake (V5.9.1328), which kept list re-served coins in the fresh tier and out of the eviction pool.
        val addedAt: Long,
        val addedBy: String,  // "SCANNER", "USER", "DEX_BOOSTED", "PUMP_FUN", etc.
        val source: String,   // More specific: "pump.fun", "raydium", "moonshot"
        val initialMcap: Double,
        var initialLiquidityUsd: Double = 0.0,
        var initialConfidence: Int = 0,
        val laneAffinity: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>(),
        val toolAffinity: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>(),
        var lastProcessedAt: Long = 0,
        var processCount: Int = 0,
        /** V5.0.8631 — the latest sighting (first admission or any re-intake); [addedAt] stays the first admission. */
        var lastSightedAt: Long = addedAt,
    )

    /**
     * V5.0.8631 (D1) — a re-sighting of a watched coin records [WatchlistEntry.lastSightedAt] only. Its admission time
     * stays the first one, so a coin trending lists re-serve every few minutes ages out of the selector's 120 s fresh tier
     * and into the oldest-admission eviction order (WatchlistEviction8398) like any other coin.
     */
    /**
     * V5.0.8772 §AN_EVICTED_COIN_IS_NOT_NEW — code audit (discovery F1): LRU / ranker / stale eviction removed a coin and the
     * next list still carrying it re-emitted it 30 s later as a NEW entry (addedAt = now, processCount = 0): back in the
     * selector's fresh tier and protected from eviction for 5 minutes as "undecided", evicting a one-off launch in its place
     * (log: WATCHLIST_LRU_EVICT_6287=30 in 333 s at the 200 cap). The 8631 fix (one admission time) held only while a coin
     * stayed watched. A removed coin's first admission and evaluation count are remembered for [EVICTED_TTL_MS_8772].
     */
    const val EVICTED_TTL_MS_8772 = 45L * 60_000L
    private const val EVICTED_CAP_8772 = 4_000
    private val removed8772 = java.util.concurrent.ConcurrentHashMap<String, Triple<Long, Int, Long>>()

    private fun rememberRemoved8772(entry: WatchlistEntry, now: Long = System.currentTimeMillis()) {
        if (removed8772.size >= EVICTED_CAP_8772) removed8772.entries.removeIf { now - it.value.third > EVICTED_TTL_MS_8772 }
        if (removed8772.size >= EVICTED_CAP_8772) return
        val prior = removed8772[entry.mint]
        removed8772[entry.mint] = Triple(minOf(entry.addedAt, prior?.first ?: Long.MAX_VALUE), maxOf(entry.processCount, prior?.second ?: 0), now)
    }

    /** The (first admission time, evaluation count) of [mint] if it was removed within the TTL, else null. */
    internal fun recallRemoved8772(mint: String, now: Long): Pair<Long, Int>? {
        val r = removed8772[mint] ?: return null
        if (now - r.third > EVICTED_TTL_MS_8772) { removed8772.remove(mint, r); return null }
        try { PipelineHealthCollector.labelInc("WATCHLIST_READMIT_KEEPS_FIRST_ADMISSION_8772") } catch (_: Throwable) {}
        return r.first to r.second
    }

    internal fun noteResighting8631(entry: WatchlistEntry, now: Long) {
        if (now > entry.lastSightedAt) entry.lastSightedAt = now
    }

    /**
     * V5.0.8631 (D5) — a fresh PumpPortal create that went hot through FreshLaunchIntake8303 (witnessed, inside the
     * sniper window, under its per-minute budget) is not diverted by the 35 % pump share. Called only when the share
     * would divert, so the counter is the number of creates it let through.
     */
    /** V5.0.9234 — a runner-hunter pick inside its window (RunnerHunter9230.liveFire9230). */
    private fun runnerPick9234(addedBy: String, source: String, mint: String): Boolean =
        (addedBy == com.lifecyclebot.engine.truth.RunnerHunter9230.ORIGIN_9234 || source == com.lifecyclebot.engine.truth.RunnerHunter9230.ORIGIN_9234) &&
            (try { com.lifecyclebot.engine.truth.RunnerHunter9230.liveFire9230(mint) } catch (_: Throwable) { false })

    private fun freshCreatePumpShareExempt8631(mint: String, now: Long): Boolean {
        val exempt = try { FreshLaunchIntake8303.hotCreate8631(mint, now) } catch (_: Throwable) { false }
        if (exempt) try { PipelineHealthCollector.labelInc("PUMP_SHARE_EXEMPT_FRESH_CREATE_8631") } catch (_: Throwable) {}
        return exempt
    }

    data class RejectionEntry(
        val mint: String,
        val symbol: String,
        val rejectedAt: Long,
        val reason: String,
        val rejectedBy: String,  // "V3", "FDG", "FILTERS", etc.
    )

    data class PositionEntry(
        val mint: String,
        val symbol: String,
        val layer: String,  // "V3", "TREASURY", "BLUE_CHIP", "SHITCOIN"
        val openedAt: Long,
        val sizeSol: Double,
        var currentPnlPct: Double = 0.0,
    )

    /**
     * V5.0 PROBATION ENTRY
     * Tokens in probation need additional confirmation before being promoted.
     */
    data class ProbationEntry(
        val mint: String,
        val symbol: String,
        val addedAt: Long,
        val addedBy: String,
        val source: String,
        val initialMcap: Double,
        val initialLiquidity: Double,
        val initialConfidence: Int,
        val isEstimatedLiquidity: Boolean,  // True if liquidity was estimated, not confirmed
        val isSingleSource: Boolean,        // True if only 1 scanner found it
        var additionalScanners: MutableSet<String> = mutableSetOf(),  // Other scanners that found it later
        val laneAffinity: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>(),
        val toolAffinity: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>(),
        var rcScore: Int = -1,              // Rugcheck score (-1 = not checked)
        var priceAtAdd: Double = 0.0,       // Track price to check if it holds
        var currentPrice: Double = 0.0,
        // 8847: a probation observation is a time-stamped market fact, not a one-time intake guess.
        // A later, older provider reply must never reverse an already accepted newer mark.
        var priceObservedAtMs8847: Long = 0L,
        var promotionReason: String? = null,
    )

    // ═══════════════════════════════════════════════════════════════════════════
    // INITIALIZATION
    // ═══════════════════════════════════════════════════════════════════════════

    // V4.0 CRITICAL: Flag to prevent re-initialization during runtime
    @Volatile
    private var initialized = false

    /**
     * Initialize from ConfigStore watchlist.
     * Called once at bot startup. BLOCKED if already initialized.
     */
    fun init(initialWatchlist: List<String>, defaultSource: String = "CONFIG") {
        // V4.0 CRITICAL: Guard against re-initialization
        if (initialized && watchlist.isNotEmpty()) {
            ErrorLogger.warn(TAG, "⚠️ init() called again with ${initialWatchlist.size} tokens - BLOCKED (already has ${watchlist.size} tokens)")
            return
        }

        watchlist.clear()
        val now = System.currentTimeMillis()

        for (mint in initialWatchlist) {
            if (mint.isNotBlank() && mint.length > 30) {
                // V5.0.7247 — startup ordering used to restore canonical OPEN
                // positions, reconcile them out of discovery, and then reinsert
                // them here from ConfigStore. Enforce ownership at initialization.
                if (try { HeldPositionSupervisor7246.isHeld(mint) } catch (_: Throwable) { false }) {
                    try { PipelineHealthCollector.labelInc("HELD_CONFIG_RESTORE_BLOCKED_7247") } catch (_: Throwable) {}
                    continue
                }
                watchlist[mint] = WatchlistEntry(
                    mint = mint,
                    symbol = mint.take(8),  // Will be updated when token data is fetched
                    addedAt = now,
                    addedBy = defaultSource,
                    source = defaultSource,
                    initialMcap = 0.0,
                )
            }
        }

        initialized = true
        ErrorLogger.info(TAG, "✅ Initialized with ${watchlist.size} tokens from $defaultSource (ONE-TIME)")
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // WATCHLIST OPERATIONS
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Add a token to the watchlist.
     * Returns true if added, false if duplicate/rejected/full.
     */
    @Synchronized
    fun addToWatchlist(
        mint: String,
        symbol: String,
        addedBy: String,
        source: String = addedBy,
        initialMcap: Double = 0.0,
        initialLiquidityUsd: Double = 0.0,
        confidence: Int = 0,
        laneAffinity: Set<String> = emptySet(),
        toolAffinity: Set<String> = emptySet(),
    ): AddResult {
        // Validate mint
        if (mint.isBlank() || mint.length < 30) {
            return AddResult(false, "INVALID_MINT")
        }

        // V5.0.7246 — registry-level ownership barrier. Scanner callbacks normally
        // pass BotService's held bypass first, but this protects every direct
        // registry caller too. An already-owned mint belongs to HELD, not discovery.
        if (try { HeldPositionSupervisor7246.isHeld(mint) } catch (_: Throwable) { false }) {
            try {
                PipelineHealthCollector.labelInc("HELD_REGISTRY_READMISSION_BLOCKED_7246")
            } catch (_: Throwable) {}
            return AddResult(false, "HELD_POSITION_SUPERVISOR_7246", probation = false)
        }

        val now = System.currentTimeMillis()

        if (ScannerHardRejectStore.isRejected(mint)) {
            PipelineTracer.registryRejected(symbol, mint, "SCANNER_HARD_REJECT:${ScannerHardRejectStore.reason(mint).take(80)}")
            return AddResult(false, "SCANNER_HARD_REJECT", probation = false)
        }

        // V5.0.4598 — REVERTED V5.0.4597 shouldSkipIntake intake blackout
        // per operator directive: "we aren't meant to choke or reduce things
        // as a bandwidth". The AGI stack already SIZE-shapes toxic sources
        // via ScannerSourceBrain.intakeMultiplier (which multiplies the
        // trade size DOWN to a learning probe) — that's the fluid
        // treatment. Choking INTAKE would blind the brain to regime flips.
        // Keeping the shouldSkipIntake helper function for future opt-in
        // but not gating intake with it any more.

        // Check if already in watchlist
        val existing = watchlist[mint]
        if (existing != null) {
            existing.laneAffinity.addAll(laneAffinity.map { it.uppercase() })
            existing.toolAffinity.addAll(toolAffinity.map { it.uppercase() })
            // V5.0.3732 — preserve freshest known intake liquidity/confidence on duplicate hits.
            // Source-balance rebalancing can run before BotService hydrates status.tokens;
            // without registry-level liquidity, demotion fabricated liq=$0 for real $5k+ mints.
            // V5.0.8418 — superseded max-take: the newest positive intake figure replaces the older one, up or down.
            if (initialLiquidityUsd.isFinite() && initialLiquidityUsd > 0.0) existing.initialLiquidityUsd = initialLiquidityUsd
            if (confidence > existing.initialConfidence) existing.initialConfidence = confidence
            // superseded by V5.0.8631 — a re-sighting records lastSightedAt only; addedAt stays the first admission
            // (audit_8629 D1: re-served trending coins monopolised the fresh tier and were never the eviction victim).
            // was: existing.addedAt = now — V5.9.1328 — ROOT FIX B: Refresh addedAt on duplicate intake.
            // Without this, brand-new pump-portal tokens (which keep re-arriving
            // from the WS feed every few seconds) carry an addedAt timestamp
            // from their FIRST sighting, instantly aging out of the
            // FRESH_WINDOW_MS=120s classification used by WATCHLIST_RR. Result:
            // every cycle reports fresh=0 even when 30+ truly-fresh memes
            // arrived in the last minute, so the round-robin starves the
            // execution path of fresh candidates. Refreshing addedAt restores
            // the "fresh" classification semantics the round-robin assumes.
            noteResighting8631(existing, now)
            duplicatesBlocked.incrementAndGet()
            return AddResult(false, "DUPLICATE: already watching since ${(now - existing.addedAt)/1000}s ago")
        }

        // V5.9.626 — PROTECTED INTAKE: rejection/process memory must not
        // block admission into the scanner/watchlist universe. Rejection memory
        // is still useful for EXECUTION gates, but the intake bench must remain
        // observable so candidates can hydrate, learn, rehabilitate, and be
        // fairly re-qualified. Old behavior returned here and could make Meme
        // Trader show 0 tokens even while raw discovery streams were alive.
        val rejection = rejectedTokens[mint]
        if (rejection != null) {
            val elapsed = now - rejection.rejectedAt
            if (elapsed >= effectiveRejectionCooldownMs()) {
                rejectedTokens.remove(mint)
            } else {
                ErrorLogger.debug(TAG, "🛡️ Protected intake admits $symbol despite rejection memory: ${rejection.reason} (${elapsed/1000}s ago)")
            }
        }

        val lastProcessed = recentlyProcessed[mint]
        if (lastProcessed != null) {
            val elapsed = now - lastProcessed
            if (elapsed < effectiveDuplicateCooldownMs()) {
                ErrorLogger.debug(TAG, "🛡️ Protected intake admits $symbol despite recent processed marker: ${elapsed/1000}s ago")
            }
        }

        // V5.9.1560 — source-balanced hot watchlist. Excess pump-origin rows
        // go to probation instead of occupying the visible/supervisor hot bench.
        // They are NOT deleted: later multi-source confirmation / RC / price action
        // can still promote them.
        // V5.0.6273 — PROBATION→WATCHLIST LOOP FIX. Root-caused by troubleshoot
        // agent: probation auto-promotion (V5.9.642, GlobalTradeRegistry.processProbation
        // → promoteFromProbation) sets addedBy="${entry.addedBy}+PROBATION",
        // which still contains "PUMP_FUN" so shouldDivertPumpToProbation
        // matches again, sending the just-promoted token straight back to
        // probation. Net effect: WL stays 0 forever, probation snapshot catches
        // 0 during the tight loop. Operator screenshot showed ENQ 526 → MQ 0 →
        // WL 0 with pump-source scanners producing all volume. Fix: bypass
        // source-balance diversion for tokens already vetted through
        // probation-promotion or explicitly tagged as promoted.
        val alreadyProbationVetted6273 = addedBy.contains("PROBATION", ignoreCase = true) ||
            addedBy.contains("PROMOTED", ignoreCase = true) ||
            source.contains("PROBATION", ignoreCase = true)
        if (!alreadyProbationVetted6273 && !runnerPick9234(addedBy, source, mint) && shouldDivertPumpToProbation(addedBy, source, initialMcap, laneAffinity, toolAffinity) &&
            !freshCreatePumpShareExempt8631(mint, now)) {  // V5.0.8631 — a witnessed fresh create is not share-capped; V5.0.9234 — nor a live runner pick
            pumpPortalProbationDiversions.incrementAndGet()
            val current = pumpPortalConcurrentCount()
            val cap = pumpHotCapFor(watchlist.size + 1)
            try {
                addToProbation(
                    mint = mint,
                    symbol = symbol,
                    addedBy = addedBy,
                    source = "SOURCE_BALANCE_DIVERT:$source",
                    initialMcap = initialMcap,
                    liquidityUsd = initialLiquidityUsd.takeIf { it > 0.0 } ?: (initialMcap / 10.0),
                    confidence = confidence,
                    isEstimatedLiquidity = false,
                    isSingleSource = true,
                    price = 0.0,
                    laneAffinity = laneAffinity,
                    toolAffinity = toolAffinity,
                )
            } catch (_: Throwable) {}
            return AddResult(false, "SOURCE_BALANCE_PUMP_PROBATION: pump=$current cap=$cap total=${watchlist.size}", probation = true)
        }
        if (alreadyProbationVetted6273) {
            try {
                ForensicLogger.lifecycle(
                    "SOURCE_BALANCE_PROBATION_LOOP_BYPASS_6273",
                    "symbol=$symbol mint=${mint.take(10)} addedBy=$addedBy source=$source note=probation_promoted_token_skips_pump_divert_check"
                )
                PipelineHealthCollector.labelInc("SOURCE_BALANCE_PROBATION_LOOP_BYPASS_6273")
            } catch (_: Throwable) {}
        }

        // V5.2: No max size check - let watchlist grow as needed
        // Learning requires seeing many tokens
        // Stale tokens are pruned automatically by age/loss tracking

        if (strongPumpHotException(addedBy, source, initialMcap, laneAffinity, toolAffinity)) {
            try { ForensicLogger.lifecycle("SOURCE_BALANCE_PUMP_STRONG_HOT_ADMIT", "symbol=$symbol mint=${mint.take(10)} mcap=${initialMcap.toInt()} lane=${laneAffinity.joinToString("+")} tools=${toolAffinity.joinToString("+")} source=$source") } catch (_: Throwable) {}
        }

        // V5.0.6287 — ENFORCED WATCHLIST CAP. The V5.0.6278 constant
        // MAX_WATCHLIST_SIZE=220 was declared but never applied. Op-report
        // V5.0.6286 showed watchlist=331 tokens driving cycle avg=25s and
        // max=185s (the "no max size check" comment above was left over
        // from V5.2). When at cap, evict the oldest low-conviction entry
        // (lowest processCount tied → oldest addedAt) so scanner-fanout
        // stays bounded and the bot loop returns to sub-15s cycles.
        //
        // V5.0.6598 §LRU_PROTECT_ACTIVE — operator directive Feb 2026:
        //   > "Do not evict: active evaluation candidates, hot candidates,
        //   >  token-map in-flight candidates, candidates accumulating
        //   >  required lane history, candidates with pending canonical
        //   >  intent, open positions ... Retention horizon must be at
        //   >  least long enough to satisfy the history requirement used
        //   >  by EXPRESS/MOONSHOT/SHITCOIN/DIP_HUNTER decisions."
        // Snapshot 6595: 144 LRU evictions in ~5.5min, victims 7-9s old.
        // Thin-data lanes then downstream complain hist=2. Fix: exclude
        // canonical-open mints, recently-admitted entries (< 60s so
        // hist accumulates), and recently-processed entries (< 30s
        // means the pipeline is actively working the candidate) from
        // the eviction pool.
        if (watchlist.size >= MAX_WATCHLIST_SIZE) flatSeat9764(mint, System.currentTimeMillis())   // V5.0.9764 — a flat coin goes first
        if (watchlist.size >= MAX_WATCHLIST_SIZE) {
            val openMints6598: Set<String> = try {
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions()
                    .mapNotNull { it.mint.trim().takeIf { m -> m.isNotBlank() } }.toSet()
            } catch (_: Throwable) { emptySet() }
            // V5.0.8398 — undecided coins (fewer than three completed cycles, under five minutes old) are not
            // evictable: 5.0.8397 evicted every coin at 60-131 s with processCount 0-1, before its shape / buy-pressure /
            // change inputs could be observed, and kept the long-cycled veterans. Oldest admission goes first.
            val pool8398 = WatchlistEviction8398.pool8398(
                watchlist.values.map {
                    WatchlistEviction8398.Row(it.mint, it.source, it.addedAt, it.lastProcessedAt, it.processCount, it.mint in openMints6598)
                }, now, mint,
                // V5.0.8399 — a coin whose admission / handoff is waiting on a data fetch it asked for is not evictable
                // while that ask is live (bounded): the fetch must be allowed to land on a coin that is still here.
                awaitingData = { m ->
                    (try { com.lifecyclebot.engine.truth.CandidateAdmission8136.awaitingData8399(m, now) } catch (_: Throwable) { false }) ||
                        (try { HandoffReceiverTasks8153.awaitingData8399(m, now) } catch (_: Throwable) { false }) ||
                        (try { MovingTokenRecheck8847.isRecentlyMoving8847(m, now) } catch (_: Throwable) { false }) ||
                        // V5.0.8856 — a coin that crossed the floor keeps its seat while it holds above it and prints
                        (try { com.lifecyclebot.engine.truth.FloorWatch8856.holding8856(m, now) } catch (_: Throwable) { false })
                },
            )
            // V5.0.8029 — pump.fun may hold at most half the hot watchlist: over that share, the victim is a pump.fun coin
            // (5.0.8027: ~95% of intake was pump.fun and 476 evictions in 23 min pushed the market hunters' coins out).
            val pumpOver8029 = watchlist.values.count { LaneParticipation8029.pumpFamily8029(it.source) } >=
                LaneParticipation8029.PUMP_MAX_SHARE * watchlist.size
            val victimRow8398 = WatchlistEviction8398.victim8738(pool8398, now, pumpOver8029, { LaneParticipation8029.pumpFamily8029(it) }) { m ->
                // V5.0.8738 — the learned ranker's rating of the resident (null while untrained or unreadable)
                try {
                    val ts = BotService.status.tokens[m] ?: return@victim8738 null
                    com.lifecyclebot.engine.truth.TreeRanker8737.predict8737(com.lifecyclebot.engine.truth.EdgeModel8537.rawFor8610(ts, "", now), m)
                } catch (_: Throwable) { null }
            }
            if (victimRow8398 != null && pumpOver8029 && LaneParticipation8029.pumpFamily8029(victimRow8398.source)) LaneParticipation8029.notePumpEviction8029()
            val victim = victimRow8398?.let { watchlist[it.mint] }
            if (pool8398.protectedUndecided > 0) try { PipelineHealthCollector.labelInc("WATCHLIST_EVICT_UNDECIDED_PROTECTED_8398") } catch (_: Throwable) {}
            if (pool8398.protectedAwaitingData > 0) try { PipelineHealthCollector.labelInc("WATCHLIST_EVICT_AWAITING_DATA_PROTECTED_8399") } catch (_: Throwable) {}
            if (victim != null) {
                // 8847: a cap victim is cold, not a terminal reject. Preserve mint, scanner affinity
                // and original observation in the existing probation tier so a future confirmed price
                // rise / new scanner brings it back. Removing it outright erased the re-evaluation route.
                val observed = try { BotService.status.tokens[victim.mint] } catch (_: Throwable) { null }
                val liq = observed?.lastLiquidityUsd?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                val px = observed?.takeIf { it.lastPrice.isFinite() && it.lastPrice > 0.0 &&
                    it.lastPriceUpdate > 0L && now - it.lastPriceUpdate in 0L..15_000L }?.lastPrice ?: 0.0
                val demoted = demoteWatchlistToProbation(victim.mint, "CAP_ROTATION_8847", liq, 0, px, liq == 0.0)
                if (!demoted) {
                    // Race with an opened position: leave protected state untouched and bench the newcomer.
                    return addToProbationOnly(mint, symbol, addedBy, source, initialMcap,
                        initialLiquidityUsd, confidence, false, 0.0, laneAffinity, toolAffinity)
                }
                try { PipelineHealthCollector.labelInc("WATCHLIST_CAP_TO_PROBATION_8847") } catch (_: Throwable) {}
                try {
                    ForensicLogger.lifecycle(
                        "WATCHLIST_LRU_EVICT_6287",
                        "victim=${victim.symbol} mint=${victim.mint.take(10)} pc=${victim.processCount} ageMs=${now - victim.addedAt} cap=$MAX_WATCHLIST_SIZE size=${watchlist.size} incoming=$symbol protectedUndecided8398=${pool8398.protectedUndecided} action=probation_retained_8847"
                    )
                    PipelineHealthCollector.labelInc("WATCHLIST_LRU_EVICT_6287")
                } catch (_: Throwable) {}
            } else {
                // Every current entry is protected (all hot / open / recent).
                //
                // V5.0.7735 §THE_HOT_BENCH_IS_NOT_ELASTIC. "Admit anyway" was the
                // 6598 answer and it became chronic the moment the PumpPortal
                // trade stream came up: 5.0.7734 read WATCHLIST_HARDCAP_OVERRUN
                // 675 times, 255 entries on a 220 cap, every entry protected
                // because every entry is processed every cycle, and the cycle
                // went to 60-106 s. A longer cycle protects more entries, which
                // lengthens the cycle. The incoming token still gets coverage:
                // it goes to probation, the lighter tier this registry already
                // promotes from on confirmation. Operator-added mints keep the
                // old behaviour.
                // V5.0.9234 — a live runner pick (at most eight inside their 30 s windows) is seated over the cap like an operator's mint
                val userAdded7735 = addedBy == "USER" || source.contains("USER_ADDED", ignoreCase = true) || runnerPick9234(addedBy, source, mint)
                if (!userAdded7735) {
                    try {
                        PipelineHealthCollector.labelInc("WATCHLIST_OVER_CAP_ROUTED_TO_PROBATION_7735")
                        ForensicLogger.lifecycle(
                            "WATCHLIST_OVER_CAP_ROUTED_TO_PROBATION_7735",
                            "size=${watchlist.size} cap=$MAX_WATCHLIST_SIZE incoming=$symbol action=probation_not_hot_bench"
                        )
                    } catch (_: Throwable) {}
                    return addToProbationOnly(
                        mint = mint, symbol = symbol, addedBy = addedBy, source = source,
                        initialMcap = initialMcap, liquidityUsd = initialLiquidityUsd, confidence = confidence,
                        laneAffinity = laneAffinity, toolAffinity = toolAffinity,
                    )
                }
                try {
                    PipelineHealthCollector.labelInc("WATCHLIST_LRU_EVICT_ALL_PROTECTED_6598")
                    ForensicLogger.lifecycle(
                        "WATCHLIST_LRU_EVICT_ALL_PROTECTED_6598",
                        "size=${watchlist.size} cap=$MAX_WATCHLIST_SIZE incoming=$symbol action=admit_no_eviction_user_added"
                    )
                } catch (_: Throwable) {}
            }
        }

        // Add to watchlist
        // V5.0.8772 — a coin removed in the last [EVICTED_TTL_MS_8772] returns with its first admission time and its evaluation
        // count, not as a brand-new coin (see [rememberRemoved8772]).
        val returning8772 = recallRemoved8772(mint, now)
        watchlist[mint] = WatchlistEntry(
            mint = mint,
            symbol = symbol,
            addedAt = returning8772?.first ?: now,
            addedBy = addedBy,
            source = source,
            initialMcap = initialMcap,
            initialLiquidityUsd = initialLiquidityUsd,
            initialConfidence = confidence,
        ).also { entry ->
            entry.laneAffinity.addAll(laneAffinity.map { it.uppercase() })
            entry.toolAffinity.addAll(toolAffinity.map { it.uppercase() })
            if (returning8772 != null) { entry.processCount = returning8772.second; entry.lastSightedAt = now }
        }
        // V5.0.8789 — owner: the crypto trader trades whatever it wants, including what the meme side looks at.
        try { com.lifecyclebot.perps.DynamicAltTokenRegistry.ingestMemeWatch8789(mint, symbol, initialLiquidityUsd) } catch (_: Throwable) {}

        // V5.0.6480 — admission is synchronized, so physical size can never
        // pass the canonical cap between size-check, eviction, and insertion.
        try { com.lifecyclebot.engine.truth.WatchlistHardCapInvariant6473.assertSize(watchlist.size, MAX_WATCHLIST_SIZE, "global_registry") } catch (_: Throwable) {}
        totalTokensAdded.incrementAndGet()
        ErrorLogger.debug(TAG, "➕ Added $symbol | by=$addedBy | source=$source | mcap=\$${initialMcap.toLong()}")

        return AddResult(true, "ADDED")
    }

    data class AddResult(
        val added: Boolean,
        val reason: String,
        val probation: Boolean = false,  // V5.0: True if token went to probation instead
    )

    /**
     * V5.0: Add a token with probation awareness.
     * Low-confidence or single-source tokens go to probation first.
     * Multi-source tokens or USER_ADDED bypass probation.
     */
    fun addWithProbation(
        mint: String,
        symbol: String,
        addedBy: String,
        source: String = addedBy,
        initialMcap: Double = 0.0,
        liquidityUsd: Double = 0.0,
        confidence: Int = 50,
        isMultiSource: Boolean = false,
        isEstimatedLiquidity: Boolean = false,
        price: Double = 0.0,
        laneAffinity: Set<String> = emptySet(),
        toolAffinity: Set<String> = emptySet(),
    ): AddResult {
        // Validate mint
        if (mint.isBlank() || mint.length < 30) {
            PipelineTracer.registryRejected(symbol, mint, "INVALID_MINT")
            return AddResult(false, "INVALID_MINT")
        }

        // V5.0.7247 — addWithProbation checked duplicate state before it
        // reached addToWatchlist's held barrier, preserving restored leaks.
        if (try { HeldPositionSupervisor7246.isHeld(mint) } catch (_: Throwable) { false }) {
            handoffOpenMintToHeld7246(mint, symbol)
            try { PipelineHealthCollector.labelInc("HELD_PROBATION_READMISSION_BLOCKED_7247") } catch (_: Throwable) {}
            return AddResult(false, "HELD_POSITION_SUPERVISOR_7247", probation = false)
        }

        val now = System.currentTimeMillis()

        if (ScannerHardRejectStore.isRejected(mint)) {
            PipelineTracer.registryRejected(symbol, mint, "SCANNER_HARD_REJECT:${ScannerHardRejectStore.reason(mint).take(80)}")
            return AddResult(false, "SCANNER_HARD_REJECT", probation = false)
        }

        // Check if already in watchlist
        if (watchlist.containsKey(mint)) {
            duplicatesBlocked.incrementAndGet()
            PipelineTracer.registryDuplicate(symbol, mint, "WATCHLIST")
            return AddResult(false, "DUPLICATE: already in watchlist")
        }

        // Check if already in probation - update with additional scanner
        val existingProbation = probation[mint]
        if (existingProbation != null) {
            // V5.0.7475 — only DISTINCT source evidence may count as a
            // multi-scanner confirmation. Repeated callbacks from the source
            // that created probation are refreshes, not independent proof.
            // V5.0.7819 — demote/divert wrappers ("DEMOTED_X", "PROBATION_DEMOTE:..|X",
            // "SOURCE_BALANCE_DIVERT:X", "X+PROBATION") are unwrapped, so the scanner
            // that created the row is not mistaken for a second scanner (Field Manual L384).
            val priorSources7475 = probationSourceKeys7819(existingProbation.source, existingProbation.addedBy)
            val incomingSource7475 = normalizeProbationSource7819(addedBy)
            // V5.0.8633 — distinct by ENDPOINT: an alias of the creating feed (PUMP_PORTAL vs PUMP_PORTAL_WS, another
            // lane's MARKET_HUNT_ row of the same sweep) is the same evidence, not a second scanner.
            val distinctSource7475 = incomingSource7475.isNotBlank() && !SourceTruth8633.sameEndpointAsAny8633(incomingSource7475, priorSources7475) &&
                existingProbation.additionalScanners.add(incomingSource7475)
            for (lane in laneAffinity) existingProbation.laneAffinity.add(lane.uppercase())
            for (tool in toolAffinity) existingProbation.toolAffinity.add(tool.uppercase())
            if (liquidityUsd > existingProbation.initialLiquidity) {
                existingProbation.currentPrice = if (price > 0.0) price else existingProbation.currentPrice
            }
            PipelineTracer.registryDuplicate(symbol, mint, "PROBATION")
            if (distinctSource7475) {
                try { PipelineHealthCollector.labelInc("PROBATION_DISTINCT_SOURCE_CONFIRM_7475") } catch (_: Throwable) {}
                return promoteFromProbation(mint, "MULTI_SCANNER_CONFIRM:$incomingSource7475")
            }
            try { PipelineHealthCollector.labelInc("PROBATION_SAME_SOURCE_REFRESH_COALESCED_7475") } catch (_: Throwable) {}
            return AddResult(false, "ALREADY_IN_PROBATION_SAME_SOURCE", probation = true)
        }

        // V5.9.626 — rejection memory cannot block protected intake.
        val rejection = rejectedTokens[mint]
        if (rejection != null) {
            val elapsed = now - rejection.rejectedAt
            if (elapsed >= effectiveRejectionCooldownMs()) {
                rejectedTokens.remove(mint)
            } else {
                ErrorLogger.debug(TAG, "🛡️ Protected probation/intake admits $symbol despite rejection memory: ${rejection.reason}")
            }
        }

        // ═══════════════════════════════════════════════════════════════════
        // PROBATION ROUTING DECISION
        // V5.2: Paper mode is MUCH more lenient for maximum learning exposure
        // V5.0.4021: Probation leniency is paper-only. Live proven edge may
        // shape size/routing, but it must not bypass probation/safety intake.
        // ═══════════════════════════════════════════════════════════════════
        val lenientMode = isPaperMode
        val confThreshold = if (lenientMode) PROBATION_CONF_THRESHOLD_PAPER else PROBATION_CONF_THRESHOLD

        val needsProbation = when {
            // USER_ADDED always bypasses probation
            addedBy == "USER_ADDED" || addedBy == "USER" || addedBy == "CONFIG" -> false
            // Paper mode - bypass probation for fast learning
            lenientMode && confidence >= confThreshold -> false
            // Multi-source tokens with sufficient confidence bypass
            isMultiSource && confidence >= confThreshold -> false
            // Low confidence = probation
            confidence < confThreshold -> true
            // Estimated liquidity = probation (strict-live only)
            isEstimatedLiquidity && !lenientMode -> true
            // Single source with borderline confidence = probation (strict-live only)
            !isMultiSource && confidence < 60 && !lenientMode -> true
            // Otherwise, allow
            else -> false
        }

        if (needsProbation) {
            // V5.9.642 — HYBRID 2440+PROTECTED INTAKE: probation is no
            // longer a holding pen. It is observational metadata only. The
            // scanner/watchlist bench must receive every valid Solana
            // candidate for upstream qualification; FDG/V3/sub-traders own
            // execution quality. Keep the probation record for UI/forensics,
            // but also admit the mint to the watchlist immediately.
            try {
                addToProbation(
                    mint = mint,
                    symbol = symbol,
                    addedBy = addedBy,
                    source = source,
                    initialMcap = initialMcap,
                    liquidityUsd = liquidityUsd,
                    confidence = confidence,
                    isEstimatedLiquidity = isEstimatedLiquidity,
                    isSingleSource = !isMultiSource,
                    price = price,
                    laneAffinity = laneAffinity,
                    toolAffinity = toolAffinity,
                )
            } catch (e: Throwable) {
                ErrorLogger.debug(TAG, "probation-observe failed for $symbol: ${e.message}")
            }
            val admitted = addToWatchlist(
                mint = mint,
                symbol = symbol,
                addedBy = addedBy,
                source = source,
                initialMcap = initialMcap,
                initialLiquidityUsd = liquidityUsd,
                confidence = confidence,
                laneAffinity = laneAffinity,
                toolAffinity = toolAffinity,
            )
            return if (admitted.added) {
                admitted.copy(reason = "ADDED_PROBATION_OBSERVED")
            } else {
                admitted
            }
        }

        // Direct add to watchlist
        return addToWatchlist(
            mint = mint,
            symbol = symbol,
            addedBy = addedBy,
            source = source,
            initialMcap = initialMcap,
            initialLiquidityUsd = liquidityUsd,
            confidence = confidence,
            laneAffinity = laneAffinity,
            toolAffinity = toolAffinity,
        )
    }

    /**
     * V5.0: Add token to probation tier.
     */
    private fun addToProbation(
        mint: String,
        symbol: String,
        addedBy: String,
        source: String,
        initialMcap: Double,
        liquidityUsd: Double,
        confidence: Int,
        isEstimatedLiquidity: Boolean,
        isSingleSource: Boolean,
        price: Double,
        laneAffinity: Set<String> = emptySet(),
        toolAffinity: Set<String> = emptySet(),
    ): AddResult {
        // Check probation size
        if (probation.size >= MAX_PROBATION_SIZE) {
            // Prune oldest probation entry
            val oldest = pruneVictim9595(System.currentTimeMillis())   // V5.0.9595 — not a coin the follow list still follows
            if (oldest != null) {
                probation.remove(oldest.mint)
                probationRejections.incrementAndGet()
                ErrorLogger.debug(TAG, "🗑️ Probation pruned: ${oldest.symbol} (full)")
            }
        }

        val now = System.currentTimeMillis()
        probation[mint] = ProbationEntry(
            mint = mint,
            symbol = symbol,
            addedAt = now,
            addedBy = addedBy,
            source = source,
            initialMcap = initialMcap,
            initialLiquidity = liquidityUsd,
            initialConfidence = confidence,
            isEstimatedLiquidity = isEstimatedLiquidity,
            isSingleSource = isSingleSource,
            priceAtAdd = price,
            currentPrice = price,
        ).also { entry ->
            entry.laneAffinity.addAll(laneAffinity.map { it.uppercase() })
            entry.toolAffinity.addAll(toolAffinity.map { it.uppercase() })
        }
        // V5.0.9764 — its own trades wake it from here on: a probation coin is checked when its metrics move, not when a timer ends
        try { com.lifecyclebot.engine.truth.ChartTurn9727.watchProbation9764(mint, now) } catch (_: Throwable) {}

        val reason = when {
            isSingleSource -> "SINGLE_SOURCE"
            isEstimatedLiquidity -> "ESTIMATED_LIQ"
            confidence < PROBATION_CONF_THRESHOLD -> "LOW_CONF($confidence)"
            else -> "REVIEW_NEEDED"
        }

        ErrorLogger.info(TAG, "⏳ PROBATION: $symbol | $reason | conf=$confidence | liq=$${liquidityUsd.toInt()}")
        return AddResult(false, "PROBATION: $reason", probation = true)
    }

    /** V5.0.9595 — is [mint] a coin SurvivorFollow9582 is still following (qualified by a lane, printed inside 30 min)? */
    private fun followKeeps9595(mint: String, nowMs: Long): Boolean =
        try { com.lifecyclebot.engine.truth.SurvivorFollow9582.inScope9595(mint, nowMs) } catch (_: Throwable) { false }

    /**
     * V5.0.9595 §A_FOLLOWED_COIN_STAYS_IN_SCOPE. Full probation dropped its oldest row whatever it was, so a coin a lane had
     * qualified and the follow list was still watching for a re-look could leave every watch. The row dropped is now the
     * oldest one the follow list is not following; only when every row is followed does the oldest go (the store stays bounded).
     */
    private fun pruneVictim9595(nowMs: Long): ProbationEntry? {
        var any: ProbationEntry? = null
        var free: ProbationEntry? = null
        for (e in probation.values) {
            if (any == null || e.addedAt < any.addedAt) any = e
            if ((free == null || e.addedAt < free.addedAt) && !followKeeps9595(e.mint, nowMs)) free = e
        }
        try {
            if (free == null && any != null) PipelineHealthCollector.labelInc("PROBATION_FULL_OF_FOLLOWED_9595")
            else if (free !== any) PipelineHealthCollector.labelInc("PROBATION_FOLLOWED_ROW_KEPT_9595")
        } catch (_: Throwable) {}
        return free ?: any
    }

    /**
     * V5.9.1226 — demote existing hot-watchlist dead weight into probation.
     *
     * This is NOT scanner pruning. The token remains observable and can be
     * promoted by future scanner/source confirmation or price action, but it no
     * longer burns the main supervisor processTokenCycle budget every loop.
     */
    fun demoteWatchlistToProbation(
        mint: String,
        reason: String,
        liquidityUsd: Double = 0.0,
        confidence: Int = 0,
        price: Double = 0.0,
        isEstimatedLiquidity: Boolean = false,
    ): Boolean {
        if (mint.isBlank()) return false
        // V5.0.7876 — held anywhere (incl. canonical inventory), not only activePositions:
        // callers remove the TokenState when this returns true.
        if (isMintHeldAnywhere(mint)) {
            ErrorLogger.debug(TAG, "🛡️ probation demote BLOCKED for $mint — position held (reason=$reason)")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PROBATION_DEMOTE_REFUSED_HELD_7876") } catch (_: Throwable) {}
            return false
        }
        val entry = watchlist.remove(mint) ?: return false
        val transferred8847 = try {
            addToProbation(
                mint = entry.mint,
                symbol = entry.symbol,
                addedBy = "DEMOTED_${entry.addedBy}",
                source = "PROBATION_DEMOTE:$reason|${entry.source}",
                initialMcap = entry.initialMcap,
                liquidityUsd = liquidityUsd,
                confidence = confidence,
                isEstimatedLiquidity = isEstimatedLiquidity,
                isSingleSource = true,
                price = price,
                laneAffinity = entry.laneAffinity,
                toolAffinity = entry.toolAffinity,
            )
            true
        } catch (t: Throwable) {
            ErrorLogger.debug(TAG, "probation demote add failed for ${entry.symbol}: ${t.message}")
            false
        }
        if (!transferred8847) {
            // 8847: never lose the only copy of a candidate if the destination tier fails.
            watchlist.putIfAbsent(mint, entry)
            return false
        }
        rememberRemoved8772(entry)
        totalTokensRemoved.incrementAndGet()
        ErrorLogger.info(TAG, "⏳ WATCHLIST→PROBATION: ${entry.symbol} | reason=$reason | processed=${entry.processCount} liq=$${liquidityUsd.toInt()}")
        return true
    }

    /**
     * V5.9.1228 — probation-only admission for cold/no-volume firehose intake.
     * Keeps the token observable/promotable without putting it in the hot
     * watchlist/supervisor lane immediately.
     */
    fun addToProbationOnly(
        mint: String,
        symbol: String,
        addedBy: String,
        source: String = addedBy,
        initialMcap: Double = 0.0,
        liquidityUsd: Double = 0.0,
        confidence: Int = 0,
        isEstimatedLiquidity: Boolean = false,
        price: Double = 0.0,
        laneAffinity: Set<String> = emptySet(),
        toolAffinity: Set<String> = emptySet(),
    ): AddResult {
        if (mint.isBlank() || mint.length < 30) return AddResult(false, "INVALID_MINT")
        if (ScannerHardRejectStore.isRejected(mint)) return AddResult(false, "SCANNER_HARD_REJECT", probation = false)
        if (watchlist.containsKey(mint)) return AddResult(false, "DUPLICATE: already in watchlist")
        probation[mint]?.let { existing ->
            // V5.0.7819 — same 7475 rule: only a DISTINCT scanner is confirmation;
            // a re-sighting by the creating scanner made processProbation fire
            // MULTI_CONFIRM 30s later and re-run full intake (Field Manual L384).
            val incoming7819 = normalizeProbationSource7819(addedBy)
            // V5.0.8633 — by endpoint: an alias of the row's own feed is no second scanner.
            if (incoming7819.isNotBlank() && !SourceTruth8633.sameEndpointAsAny8633(incoming7819, probationSourceKeys7819(existing.source, existing.addedBy))) {
                existing.additionalScanners.add(incoming7819)
            }
            existing.laneAffinity.addAll(laneAffinity.map { it.uppercase() })
            existing.toolAffinity.addAll(toolAffinity.map { it.uppercase() })
            return AddResult(false, "ALREADY_IN_PROBATION", probation = true)
        }
        return addToProbation(
            mint = mint,
            symbol = symbol,
            addedBy = addedBy,
            source = source,
            initialMcap = initialMcap,
            liquidityUsd = liquidityUsd,
            confidence = confidence,
            isEstimatedLiquidity = isEstimatedLiquidity,
            isSingleSource = true,
            price = price,
            laneAffinity = laneAffinity,
            toolAffinity = toolAffinity,
        )
    }

    /** V5.0.9764 (R239) — the list is full and [incoming] wants in: the longest-seated coin that is flat on its own trades leaves. */
    private fun flatSeat9764(incoming: String, nowMs: Long) {
        try {
            val flat = watchlist.values.sortedBy { it.addedAt }.firstOrNull { it.mint != incoming && flatOnList9764(it.mint, it.addedAt, nowMs) != null } ?: return
            dropFlat9764(flat.mint, "FULL", nowMs)
        } catch (_: Throwable) {}
    }

    private fun flatOnList9764(mint: String, addedAt: Long, nowMs: Long): String? =
        com.lifecyclebot.engine.truth.FlatSeat9764.of(mint, addedAt, nowMs)
            ?.takeIf { !isMintHeldAnywhere(mint) && !com.lifecyclebot.engine.truth.FloorWatch8856.holding8856(mint, nowMs) }

    /** A seated coin that is flat now goes to probation, where its next move wakes it. False: it moves, is held, or is unread. */
    internal fun dropFlat9764(mint: String, by: String, nowMs: Long): Boolean {
        val entry = watchlist[mint] ?: return false
        val why = flatOnList9764(mint, entry.addedAt, nowMs) ?: return false
        if (!demoteWatchlistToProbation(mint, "${why}_$by")) return false
        com.lifecyclebot.engine.truth.FlatSeat9764.gaveSeat()
        return true
    }

    /** A parked coin that is flat stays parked and listened to; a dead one no one follows leaves. True: the timer does not promote it. */
    private fun flatParked9764(mint: String, entry: ProbationEntry, nowMs: Long): Boolean {
        val why = try { com.lifecyclebot.engine.truth.FlatSeat9764.of(mint, entry.addedAt, nowMs) } catch (_: Throwable) { null } ?: return false
        if (why == "DEAD_9764" && !followKeeps9595(mint, nowMs)) {
            if (probation.remove(mint, entry)) com.lifecyclebot.engine.truth.FlatSeat9764.droppedDead()
            return true
        }
        if (entry.promotionReason != why) { entry.promotionReason = why; com.lifecyclebot.engine.truth.FlatSeat9764.stayedParked() }
        com.lifecyclebot.engine.truth.ChartTurn9727.watchProbation9764(mint, nowMs)
        return true
    }

    private fun floorWatched8856(entry: ProbationEntry, mint: String, nowMs: Long): Boolean {
        if (!(try { com.lifecyclebot.engine.truth.FloorWatch8856.underFloor8856(mint, nowMs) } catch (_: Throwable) { false })) return false
        if (entry.promotionReason != FLOOR_WATCH_HELD_8856) {
            entry.promotionReason = FLOOR_WATCH_HELD_8856
            try { PipelineHealthCollector.labelInc("PROBATION_TIMEOUT_HELD_UNDER_FLOOR_8856") } catch (_: Throwable) {}
        }
        return true
    }
    private const val FLOOR_WATCH_HELD_8856 = "FLOOR_WATCH_UNDER_FLOOR_8856"
    private const val FLOOR_CROSS_8856 = "FLOOR_CROSS_8856"

    /**
     * V5.0.8856 — FloorWatch8856: [mint] just printed at the floor. It is seated on the watchlist now: already there
     * (WATCHED), promoted out of probation (PROMOTED) or added (ADDED). When the bench is at its cap a resident gives up
     * its seat first (WatchlistEviction8398.seatVictim8856) and goes to probation exactly as a cap rotation victim does;
     * NO_SEAT when none can. A held mint and a scanner hard reject are never seated. Seating only: nothing here buys.
     */
    @Synchronized
    fun seatFloorCross8856(mint: String, capUsd: Double, nowMs: Long = System.currentTimeMillis()): String {
        if (mint.isBlank() || mint.length < 30) return "INVALID"
        if (watchlist.containsKey(mint)) return "WATCHED"
        if (try { HeldPositionSupervisor7246.isHeld(mint) } catch (_: Throwable) { false }) return "HELD"
        if (ScannerHardRejectStore.isRejected(mint)) return "HARD_REJECT"
        if (watchlist.size >= MAX_WATCHLIST_SIZE) {
            val open: Set<String> = try {
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().mapNotNull { it.mint.trim().takeIf { m -> m.isNotBlank() } }.toSet()
            } catch (_: Throwable) { emptySet() }
            val victim = WatchlistEviction8398.seatVictim8856(
                watchlist.values.map { WatchlistEviction8398.Row(it.mint, it.source, it.addedAt, it.lastProcessedAt, it.processCount, it.mint in open) },
                nowMs, mint,
                underFloor = { m -> try { com.lifecyclebot.engine.truth.FloorWatch8856.underFloor8856(m, nowMs) } catch (_: Throwable) { false } },
                holding = { m -> try { com.lifecyclebot.engine.truth.FloorWatch8856.holding8856(m, nowMs) } catch (_: Throwable) { false } },
                awaitingData = { m ->
                    (try { com.lifecyclebot.engine.truth.CandidateAdmission8136.awaitingData8399(m, nowMs) } catch (_: Throwable) { false }) ||
                        (try { HandoffReceiverTasks8153.awaitingData8399(m, nowMs) } catch (_: Throwable) { false })
                },
            ) ?: return "NO_SEAT"
            val observed = try { BotService.status.tokens[victim.mint] } catch (_: Throwable) { null }
            val liq = observed?.lastLiquidityUsd?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val px = observed?.takeIf { it.lastPrice.isFinite() && it.lastPrice > 0.0 && it.lastPriceUpdate > 0L && nowMs - it.lastPriceUpdate in 0L..15_000L }?.lastPrice ?: 0.0
            if (!demoteWatchlistToProbation(victim.mint, "FLOOR_CROSS_SEAT_8856", liq, 0, px, liq == 0.0)) return "NO_SEAT"
            try { PipelineHealthCollector.labelInc("WATCHLIST_SEAT_GIVEN_TO_FLOOR_CROSS_8856") } catch (_: Throwable) {}
        }
        if (probation.containsKey(mint)) return if (promoteFromProbation(mint, FLOOR_CROSS_8856).added) "PROMOTED" else "REFUSED"
        val r = addToWatchlist(mint, mint.take(6), FLOOR_CROSS_8856, initialMcap = capUsd)
        return when {
            r.added -> "ADDED"
            // the source balance or a full, protected bench parked it: a crosser is promoted out at once
            r.probation && probation.containsKey(mint) -> if (promoteFromProbation(mint, FLOOR_CROSS_8856).added) "PROMOTED" else "REFUSED"
            else -> "REFUSED"
        }
    }

    /**
     * V5.0: Promote a token from probation to watchlist.
     */
    fun promoteFromProbation(mint: String, reason: String): AddResult {
        // V5.0.9751 — an early launch leaves probation on its own money trigger only, never on a timer, a scanner or a tick (R233)
        if (com.lifecyclebot.engine.truth.EarlyProbation9751.holds(mint, System.currentTimeMillis())) {
            com.lifecyclebot.engine.truth.EarlyProbation9751.spare()
            return AddResult(false, "EARLY_PROBATION_9751", probation = true)
        }
        val entry = probation.remove(mint) ?: return AddResult(false, "NOT_IN_PROBATION")
        // V5.0.7868 — the same ownership barrier addToWatchlist enforces: a held
        // mint belongs to the held supervisor, never back in discovery (5.0.7866/7
        // HELD discoveryResident=1 came through this unguarded promotion).
        if (try { HeldPositionSupervisor7246.isHeld(mint) } catch (_: Throwable) { false }) {
            try { PipelineHealthCollector.labelInc("HELD_PROBATION_PROMOTION_BLOCKED_7868") } catch (_: Throwable) {}
            return AddResult(false, "HELD_POSITION_SUPERVISOR_7246", probation = false)
        }

        // Add to watchlist
        val now = System.currentTimeMillis()
        watchlist[mint] = WatchlistEntry(
            mint = mint,
            symbol = entry.symbol,
            addedAt = now,
            addedBy = "${entry.addedBy}+PROBATION",
            source = entry.source,
            initialMcap = entry.initialMcap,
        ).also { wl ->
            wl.laneAffinity.addAll(entry.laneAffinity)
            wl.toolAffinity.addAll(entry.toolAffinity)
        }

        totalTokensAdded.incrementAndGet()
        probationPromotions.incrementAndGet()

        ErrorLogger.info(TAG, "✅ PROMOTED: ${entry.symbol} | reason=$reason | was in probation ${(now - entry.addedAt)/1000}s")
        return AddResult(true, "PROMOTED: $reason")
    }

    /**
     * V5.0: Reject a token from probation.
     */
    fun rejectFromProbation(mint: String, reason: String) {
        val entry = probation.remove(mint) ?: return

        registerRejection(mint, entry.symbol, "PROBATION_FAILED: $reason", "PROBATION")
        probationRejections.incrementAndGet()

        ErrorLogger.info(TAG, "❌ PROBATION REJECTED: ${entry.symbol} | $reason")
    }

    /**
     * V5.0: Update probation entry with new scanner confirmation.
     */
    fun updateProbationScanner(mint: String, scanner: String): Boolean {
        val entry = probation[mint] ?: return false
        // V5.0.8292 — same identity rule as 7475/7819: the row's own scanner (or a pathway tag) is no confirmation.
        val incoming8292 = normalizeProbationSource7819(scanner)
        // V5.0.8633 — by endpoint: an alias of the row's own feed is no confirmation either.
        if (incoming8292.isBlank() || SourceTruth8633.sameEndpointAsAny8633(incoming8292, probationSourceKeys7819(entry.source, entry.addedBy))) return false
        entry.additionalScanners.add(incoming8292)

        // Auto-promote if multi-scanner confirmed
        if (entry.additionalScanners.size >= 1 && entry.isSingleSource) {
            promoteFromProbation(mint, "SCANNER_CONFIRM: ${entry.additionalScanners.joinToString(",")}")
            return true
        }
        return false
    }

    /**
     * V5.0: Update probation entry with RC score.
     */
    fun updateProbationRC(mint: String, rcScore: Int): Boolean {
        val entry = probation[mint] ?: return false
        entry.rcScore = rcScore

        // V5.2: Good RC score can promote (RC >= 2 is great)
        if (rcScore >= 2) {
            promoteFromProbation(mint, "GOOD_RC:$rcScore")
            return true
        }
        // V5.2: Bad RC score = instant reject (RC <= 1 is dangerous)
        if (rcScore <= 1) {
            rejectFromProbation(mint, "BAD_RC:$rcScore")
            return true
        }
        return false
    }

    /**
     * V5.0: Update probation entry with price.
     */
    fun updateProbationPrice(mint: String, price: Double, observedAtMs: Long = System.currentTimeMillis(),
                             nowMs: Long = System.currentTimeMillis()): Boolean {
        val entry = probation[mint] ?: return false
        if (!acceptProbationPrice8847(entry, price, observedAtMs, nowMs)) return false
        try { PipelineHealthCollector.labelInc("PROBATION_PRICE_REFRESH_8847") } catch (_: Throwable) {}
        return true
    }

    /** The mint's price watch is updated independently of BUY authority. Testable without a registry or network. */
    internal fun acceptProbationPrice8847(entry: ProbationEntry, price: Double,
                                          observedAtMs: Long, nowMs: Long): Boolean {
        // Caller must have an ACCEPTED TokenFacts provider/chain observation, not a replay/cached mark.
        if (!price.isFinite() || price <= 0.0 || observedAtMs <= 0L ||
            nowMs - observedAtMs !in 0L..15_000L) return false
        synchronized(entry) {
            if (observedAtMs < entry.priceObservedAtMs8847) return false
            // A token discovered before price hydration needs its first real observation as a baseline.
            if (!entry.priceAtAdd.isFinite() || entry.priceAtAdd <= 0.0) entry.priceAtAdd = price
            else if (price <= entry.priceAtAdd * 0.80) {
                // 8848: a confirmed pullback resets the probation observation anchor; it does
                // not permanently condemn the mint. A later recovery is a NEW setup.
                entry.priceAtAdd = price
                entry.promotionReason = "PULLBACK_REBASE_8848"
            }
            entry.currentPrice = price
            entry.priceObservedAtMs8847 = observedAtMs
        }
        return true
    }

    /**
     * V5.0: Process probation tier - check for promotions/rejections.
     * Call this periodically from bot loop.
     */
    fun processProbation(): List<ProbationResult> {
        val results = mutableListOf<ProbationResult>()
        val now = System.currentTimeMillis()

        for ((mint, entry) in probation) {
            val elapsed = now - entry.addedAt
            if (com.lifecyclebot.engine.truth.EarlyProbation9751.holds(mint, now)) continue   // V5.0.9751

            // V5.9.1328 — ROOT FIX E: TIMEOUT must not auto-reject.
            // Under Train-First doctrine, cold mints with no oracle price
            // action (vol1h=$0 for new pump-portal pools) hit
            // PROBATION_MAX_TIME_MS=5min without firing any promotion
            // signal (price-up needs >5%, multi-scanner needs a 2nd hit,
            // RC needs a rugcheck >= 2 callback). Auto-rejecting them
            // here removed their addedAt timestamp from the lifecycle
            // and they re-arrive seconds later from PumpPortal as
            // "duplicates", recursing forever in the "PROBATION REJECTED
            // ... TIMEOUT" log spam. Operator: V3/FDG is final authority;
            // tokens that timed out should be promoted to the watchlist
            // so V3/FDG can re-evaluate with full pipeline data instead
            // of being silently culled by an opaque 5-min cutoff.
            // V5.0.8856 — a launch the floor watch is following under the floor is not promoted by the clock: the timer
            // seated it on the hot bench with nothing in its curve, where every lane refused it for size and it took the
            // seat of a coin that had crossed. FloorWatch8856 seats it on the print that takes it to the floor.
            if (elapsed >= PROBATION_MAX_TIME_MS && floorWatched8856(entry, mint, now)) continue
            if (elapsed >= PROBATION_MAX_TIME_MS && !demotedAwaitingEvidence7819(entry, elapsed)) {
                // V5.9.1328 — cold NO_PAIR mints are HELD (not auto-rejected) so
                // they don't re-arrive as duplicates. See V5.9.1328 comment above.
                //
                // V5.0.6364 — SOURCE-OF-CREATION FIX (operator directive: "fixes
                // need to be at the source of creation not a bandaid patch").
                // The old `noPairCold` guard was scoped to `source contains
                // NO_PAIR_NO_FALLBACK`, so PumpPortal WS zero-liq tokens (source
                // = "SOURCE_BALANCE_DIVERT:PUMP_PORTAL_WS") fell through to
                // TIMEOUT_AUTO_PROMOTE. Each promotion re-runs the full intake
                // pipeline just to be rejected by INTAKE_PROBATION_LIQ_ZERO_REJECT_4507
                // downstream — burning 5-6 ForensicLogger events per dead token
                // per cycle. The V5.0.6363 emergency snapshot showed 1278 PROBATION
                // intakes on tokens that could never trade, driving cycle times
                // to 180s and starving the sell path.
                //
                // Correct root-cause behaviour: ANY probation entry with no
                // executable signal (no price data, no liquidity, no scanner
                // confirmation, no rugcheck signal) is HELD until it develops
                // one. It occupies a probation slot but does not force-promote
                // through the intake pipeline. LRU pruning in addToProbation
                // still evicts the oldest when MAX_PROBATION_SIZE is reached,
                // so the store stays bounded.
                val noExecutableSignal6364 =
                    entry.priceAtAdd <= 0.0 &&
                    entry.currentPrice <= 0.0 &&
                    entry.initialLiquidity <= 0.0 &&
                    entry.additionalScanners.isEmpty() &&
                    entry.rcScore < 2
                if (noExecutableSignal6364) {
                    if (entry.promotionReason != "NO_EXECUTABLE_SIGNAL_TIMEOUT_HELD_6364") {
                        entry.promotionReason = "NO_EXECUTABLE_SIGNAL_TIMEOUT_HELD_6364"
                        try {
                            ForensicLogger.lifecycle(
                                "PROBATION_TIMEOUT_HELD_NO_EXECUTABLE_SIGNAL_6364",
                                "mint=${mint.take(10)} symbol=${entry.symbol} src=${entry.source} ageMs=$elapsed liq=0 price=0 scanners=1 rc=${entry.rcScore}",
                            )
                            PipelineHealthCollector.labelInc("PROBATION_TIMEOUT_HELD_NO_EXECUTABLE_SIGNAL_6364")
                        } catch (_: Throwable) {}
                    }
                    continue
                }
                // Legacy narrow guard kept for source parity with V5.9.1328.
                val noPairCold = entry.source.contains("NO_PAIR_NO_FALLBACK", ignoreCase = true) &&
                    entry.priceAtAdd <= 0.0 && entry.currentPrice <= 0.0 && entry.additionalScanners.isEmpty() && entry.rcScore < 2
                if (noPairCold) {
                    if (entry.promotionReason != "NO_PAIR_TIMEOUT_HELD") {
                        entry.promotionReason = "NO_PAIR_TIMEOUT_HELD"
                        try { ForensicLogger.lifecycle("PROBATION_TIMEOUT_HELD_NO_PAIR", "mint=${mint.take(10)} symbol=${entry.symbol} src=${entry.source} ageMs=$elapsed no_price_no_pair=true") } catch (_: Throwable) {}
                    }
                    continue
                }
                // V5.0.9728 — a curve coin nobody has bought yet stays parked and observable; its first trade releases it.
                if (ScannerSourceQuality8292.timeoutPromoteWithheld8292(entry)) continue
                if (flatParked9764(mint, entry, now)) continue   // V5.0.9764 (R239)
                promoteFromProbation(mint, "TIMEOUT_AUTO_PROMOTE")
                results.add(ProbationResult(mint, entry.symbol, "PROMOTED", "TIMEOUT_AUTO_PROMOTE", entry.initialMcap, entry.initialLiquidity).withSource8292(entry))
                continue
            }

            // 8847: a genuinely MOVING early launch should reach the normal scanner/lane evaluators
            // as soon as fresh provider/chain evidence confirms +5%; the 30s floor is for unproven
            // singleton scanner intake, not a now-moving coin. This is WATCH promotion, never BUY.
            if (!probationReadyForReview8847(entry, now)) continue

            // Check price action - promote if price held or increased
            if (entry.priceAtAdd > 0 && entry.currentPrice > 0) {
                val priceChange = (entry.currentPrice - entry.priceAtAdd) / entry.priceAtAdd * 100
                if (priceChange >= 5.0) {
                    // Price up 5%+ = promote
                    promoteFromProbation(mint, "PRICE_UP:${priceChange.toInt()}%")
                    results.add(ProbationResult(mint, entry.symbol, "PROMOTED", "PRICE_UP", entry.initialMcap, entry.initialLiquidity).withSource8292(entry))
                    continue
                }
                if (priceChange <= -20.0) {
                    // 8848: an unconfirmed or falling price remains on probation. The accepted
                    // market-fact writer rebases genuine pullbacks; neither case is a hard ban.
                    if (entry.promotionReason != "PULLBACK_AWAIT_FRESH_MARK_8848") {
                        entry.promotionReason = "PULLBACK_AWAIT_FRESH_MARK_8848"
                        try { PipelineHealthCollector.labelInc("PROBATION_PULLBACK_RETAINED_8848") } catch (_: Throwable) {}
                    }
                    continue
                }
            }

            // Check if multi-scanner confirmed
            if (entry.additionalScanners.isNotEmpty()) {
                promoteFromProbation(mint, "MULTI_CONFIRM")
                results.add(ProbationResult(mint, entry.symbol, "PROMOTED", "MULTI_CONFIRM", entry.initialMcap, entry.initialLiquidity).withSource8292(entry))
                continue
            }

            // V5.2: Check if RC confirmed (RC >= 2 is great for promotion)
            if (entry.rcScore >= 2) {
                promoteFromProbation(mint, "RC_OK:${entry.rcScore}")
                results.add(ProbationResult(mint, entry.symbol, "PROMOTED", "RC_OK", entry.initialMcap, entry.initialLiquidity).withSource8292(entry))
                continue
            }
        }

        return results
    }

    /** Price proof may accelerate a review but never bypass the downstream V3/V4/FDG trade decision. */
    internal fun probationReadyForReview8847(entry: ProbationEntry, nowMs: Long): Boolean {
        if (nowMs - entry.addedAt >= PROBATION_MIN_TIME_MS) return true
        return entry.priceAtAdd.isFinite() && entry.priceAtAdd > 0.0 &&
            entry.currentPrice.isFinite() && entry.currentPrice >= entry.priceAtAdd * 1.05 &&
            entry.priceObservedAtMs8847 > 0L && nowMs - entry.priceObservedAtMs8847 in 0L..15_000L
    }

    data class ProbationResult(
        val mint: String,
        val symbol: String,
        val action: String,  // "PROMOTED" or "REJECTED"
        val reason: String,
        // V5.0.7384 — carried on the result: promoteFromProbation removes the
        // entry before the caller can read it, so the caller's lookup always
        // returned null and every promotion reached intake with liquidity 0.
        val initialMcap: Double = 0.0,
        val initialLiquidity: Double = 0.0,
        // V5.0.8292 — the scanners that found the row, so a promotion keeps its discovery provenance.
        val source: String = "",
        val addedBy: String = "",
    ) {
        fun withSource8292(e: ProbationEntry): ProbationResult = copy(source = e.source, addedBy = e.addedBy)
    }

    // ─────────────────────────────────────────────────────────────────────
    // V5.0.7819 §DEMOTED_ROW_PING_PONG (Field Manual L337, L384).
    //
    // 5.0.7813 paper: PROBATION=2329 re-intakes of the same ~$3k pump mints
    // (top symbols intaked 40-116 times in 20 min), each one a full
    // admitProtectedMemeIntake hydration on the bot-loop thread (INTAKE was
    // the worst slow-cycle phase). The loop: rebalanceHotWatchlistSources
    // demotes a pump-only row -> the row is wrapped as addedBy="DEMOTED_X",
    // source="PROBATION_DEMOTE:...|X" -> the next sighting from scanner X was
    // compared against those wrapped strings, read as a NEW scanner and
    // promoted instantly (or via MULTI_CONFIRM 30s later); with no sighting the
    // 90s TIMEOUT_AUTO_PROMOTE returned it anyway. Then the rebalance demoted
    // it again. Nothing about the mint changed between laps.
    //
    // Fixes: (1) source identity is unwrapped before the distinct-scanner test;
    // (2) a row demoted from the hot bench needs real evidence (distinct
    // scanner, price action, RC) to return before DEMOTED_REPROMOTE_FLOOR_MS_7819
    // elapses; after the floor the timeout promotion still applies, so demoted
    // rows still rotate back for re-evaluation — at ~1/6 of the old rate.
    // ─────────────────────────────────────────────────────────────────────
    internal const val DEMOTED_REPROMOTE_FLOOR_MS_7819 = 600_000L

    /** V5.0.7819 — the scanner identity inside demote/divert/promotion wrappers. */
    internal fun normalizeProbationSource7819(raw: String): String {
        var s = raw.trim().uppercase()
        if (s.contains(':')) s = s.substringAfterLast(':').trim()
        while (s.startsWith("DEMOTED_")) s = s.removePrefix("DEMOTED_")
        while (s.endsWith("+PROBATION")) s = s.removeSuffix("+PROBATION")
        // V5.0.8292 — "SCANNER_DIRECT_X" is scanner X; a bare pathway tag is no scanner at all, so the
        // creating scanner's own direct/duplicate-hydrate echo can never count as a second scanner.
        return ScannerSourceTags8292.canonicalTag8292(s)
    }

    /** V5.0.7819 — every scanner identity a probation row already carries. */
    internal fun probationSourceKeys7819(vararg raws: String): Set<String> {
        val out = HashSet<String>()
        for (raw in raws) {
            for (part in raw.split(',', '|', '+')) {
                val n = normalizeProbationSource7819(part)
                if (n.isNotBlank()) out.add(n)
            }
        }
        return out
    }

    /** V5.0.7819 — a hot-bench demotion waits for evidence, not for a clock, until the floor. */
    internal fun demotedAwaitingEvidence7819(entry: ProbationEntry, elapsedMs: Long): Boolean =
        entry.addedBy.trim().uppercase().startsWith("DEMOTED_") && elapsedMs < DEMOTED_REPROMOTE_FLOOR_MS_7819

    /**
     * V5.0: Get probation entries.
     */
    fun getProbationEntries(): List<ProbationEntry> = probation.values.toList()

    /**
     * V5.0: Get probation entry for a specific token.
     */
    fun getProbationEntry(mint: String): ProbationEntry? = probation[mint]

    /**
     * V5.0: Check if token is in probation.
     */
    fun isInProbation(mint: String): Boolean = probation.containsKey(mint)

    /**
     * V5.0: Get probation size.
     */
    fun probationSize(): Int = probation.size

    /**
     * V5.0: Get probation stats.
     */
    fun getProbationStats(): String {
        return "PROBATION: ${probation.size}/$MAX_PROBATION_SIZE | promoted=${probationPromotions.get()} | rejected=${probationRejections.get()}"
    }

    /**
     * V5.0.4112 — CANONICAL HELD-TOKEN CHECK.
     * Operator mandate: "the watchlist isnt meant to drop held tokens ever.
     * maybe consider a separate held tokens lane that only flushes from the
     * watchlist if its sold not pruned via the time ticker".
     *
     * Single source of truth answering "do we currently hold this mint?".
     * Three orthogonal signals — any of them = HELD:
     *   1. activePositions registered with this registry (canonical fast path).
     *   2. BotService.status.tokens[mint].position.isOpen (in-memory live state).
     *   3. HostWalletTokenTracker.hasOpenPosition(mint) (wallet truth — catches
     *      orphaned recoveries before they round-trip back to the journal).
     *
     * Every watchlist eviction path must consult this. Failing to do so was the
     * upstream cause of the WALLET_RECOVERED phantom-PnL cluster: a held mint
     * got pruned by SAFETY/RUG flag → price polling died → WalletReconciler
     * later "recovered" it as orphan with costSol=0 → phantom +99% wins.
     */
    fun isMintHeldAnywhere(mint: String): Boolean {
        if (mint.isBlank()) return false
        if (activePositions.containsKey(mint)) return true
        try {
            val st = com.lifecyclebot.engine.BotService.status
            synchronized(st.tokens) {
                val ts = st.tokens[mint]
                if (ts != null && ts.position.isOpen) return true
            }
        } catch (_: Throwable) {}
        try {
            if (com.lifecyclebot.engine.HostWalletTokenTracker.hasOpenPosition(mint)) return true
        } catch (_: Throwable) {}
        // V5.0.7876 — canonical protective inventory is the authority on what the
        // bot holds. A held canonical row whose TokenState had been reset still
        // passed this check, so watchlist demotion/pruning removed its TokenState
        // and the risk clock read RISK_CLOCK_BLOCKED_7001_NO_TOKEN_STATE.
        try {
            if (com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveInventory7807()
                    .any { it.mint == mint || it.mint.removePrefix("solana|") == mint }) return true
        } catch (_: Throwable) {}
        return false
    }

    /**
     * Remove a token from the watchlist.
     * V5.9.369 — never evict a mint that has an active position. Eviction
     * while a position is open orphans the token from price polling and
     * exit management, leaving a "ghost position" the bot can't close.
     * If the caller is force-closing (e.g. after the position closes and
     * the trader explicitly drops the watchlist entry), it should call
     * removeFromWatchlistForced(mint, reason).
     */
    fun removeFromWatchlist(mint: String, reason: String = "MANUAL"): Boolean {
        // V5.0.4112 — escalated guard: also block if held anywhere (in-memory
        // status.tokens / wallet tracker), not just activePositions. Held
        // positions getting silently evicted was orphaning price polling and
        // causing the WALLET_RECOVERED phantom-PnL cluster.
        if (isMintHeldAnywhere(mint)) {
            ErrorLogger.debug(TAG, "🛡️ removeFromWatchlist BLOCKED for $mint — token still held (reason was: $reason)")
            return false
        }
        val removed = watchlist.remove(mint)
        if (removed != null) {
            rememberRemoved8772(removed)
            totalTokensRemoved.incrementAndGet()
            ErrorLogger.debug(TAG, "➖ Removed ${removed.symbol} | reason=$reason")
            return true
        }
        return false
    }

    /**
     * V5.9.369 — explicit forced-removal escape hatch. ONLY for trader
     * close paths that have already closed the position. Bypasses the
     * active-position guard. Do not use from rejection / cleanup paths.
     *
     * V5.0.4112 — even "forced" callers must NOT silently nuke a token we
     * still hold. The trader-close path closes the position FIRST, so this
     * guard is benign there. From cleanup paths (AntiChoke, sweepers, etc.)
     * it now correctly refuses to orphan a held mint.
     */
    fun removeFromWatchlistForced(mint: String, reason: String = "FORCED"): Boolean {
        if (isMintHeldAnywhere(mint)) {
            ErrorLogger.warn(TAG, "🛡️ removeFromWatchlistForced REFUSED for $mint — token still held (reason was: $reason)")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FORCED_REMOVE_REFUSED_TOKEN_HELD") } catch (_: Throwable) {}
            return false
        }
        val removed = watchlist.remove(mint)
        if (removed != null) {
            totalTokensRemoved.incrementAndGet()
            ErrorLogger.debug(TAG, "➖ FORCED removed ${removed.symbol} | reason=$reason")
            return true
        }
        return false
    }

    /**
     * V5.0.7246 — canonical OPEN handoff from DISCOVERY -> HELD.
     *
     * This is intentionally the ONE exception to the historical "never remove
     * held from watchlist" rule. Held pricing/exit supervision no longer depends
     * on discovery residency: CanonicalPositionAuthority + HeldPositionSupervisor
     * + canonical exit/mark workers own the asset after execution.
     *
     * No rejection/denylist is written, so after canonical close the mint may be
     * discovered again normally (subject to ordinary re-entry cooldown).
     */
    fun handoffOpenMintToHeld7246(mint: String, symbol: String = ""): Boolean {
        if (mint.isBlank()) return false
        val removed = watchlist.remove(mint)
        probation.remove(mint)
        recentlyProcessed.remove(mint)
        if (removed != null) {
            totalTokensRemoved.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("HELD_DISCOVERY_SLOT_RELEASED_7246")
                ForensicLogger.lifecycle(
                    "HELD_DISCOVERY_SLOT_RELEASED_7246",
                    "mint=${mint.take(10)} symbol=${symbol.ifBlank { removed.symbol }} action=canonical_open_handoff_no_rejection",
                )
            } catch (_: Throwable) {}
            return true
        }
        try { PipelineHealthCollector.labelInc("HELD_DISCOVERY_HANDOFF_ALREADY_ABSENT_7246") } catch (_: Throwable) {}
        return false
    }

    /**
     * Register that a token was rejected (so it won't be re-added).
     */
    fun registerRejection(mint: String, symbol: String, reason: String, rejectedBy: String) {
        // V5.0.4112 — escalated guard: don't reject a mint we currently hold
        // through ANY lane (canonical isMintHeldAnywhere check).
        if (isMintHeldAnywhere(mint)) {
            ErrorLogger.debug(TAG, "🛡️ registerRejection BLOCKED for $symbol — token still held (would-be reason: $reason)")
            return
        }
        rejectedTokens[mint] = RejectionEntry(
            mint = mint,
            symbol = symbol,
            rejectedAt = System.currentTimeMillis(),
            reason = reason,
            rejectedBy = rejectedBy,
        )
        val r = reason.uppercase()
        val by = rejectedBy.uppercase()
        if (by.contains("SAFETY") || r.contains("CONFIRMED RUG") || r.contains("HONEYPOT") || r.contains("SCAM") || r.contains("BASE_OR_QUOTE") || r.contains("BLOCKED_SYMBOL")) {
            ScannerHardRejectStore.mark(mint, symbol, reason, rejectedBy)
            probation.remove(mint)
            // V5.0.4112 — DO NOT silently evict from watchlist if the mint
            // is currently held. The bot must keep polling price & exits;
            // dropping the watchlist entry orphans it and lets the
            // WalletReconciler later "recover" the position with costSol=0,
            // producing phantom +99% wins. Tag the entry instead — the
            // exit/SL logic will still see the safety verdict via
            // rejectedTokens, but the price-poll lane keeps the entry alive.
            if (!isMintHeldAnywhere(mint)) {
                watchlist.remove(mint)?.let { rememberRemoved8772(it) }
            } else {
                ErrorLogger.warn(TAG,
                    "🛡️ Safety/rug rejection recorded for HELD mint $symbol — watchlist entry PRESERVED for exit polling | reason=$reason")
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SAFETY_REJECTION_DEFERRED_TOKEN_HELD") } catch (_: Throwable) {}
            }
        }

        // V5.9.624 — PROTECTED MEME INTAKE.
        // Rejection memory may block EXECUTION, but it must not amputate the
        // scanner/watchlist intake pool. Earlier behavior removed the token
        // here, so any caller of registerRejection() became an indirect
        // watchlist choke. Keep the candidate observable for rehydration,
        // telemetry, shadow learning, and fair scheduling.
        ErrorLogger.debug(TAG, "🛡️ Rejection recorded for $symbol but intake retained | reason=$reason by=$rejectedBy")
    }

    /**
     * Mark a token as processed in this cycle.
     */
    fun markProcessed(mint: String) {
        recentlyProcessed[mint] = System.currentTimeMillis()
        watchlist[mint]?.let {
            it.lastProcessedAt = System.currentTimeMillis()
            it.processCount++
        }
    }

    /**
     * V5.0: Get watchlist entry for a token (for UI display).
     * Returns null if token is not in watchlist.
     */
    fun getEntry(mint: String): WatchlistEntry? = watchlist[mint]

    /**
     * Check if we can process a token (not processed too recently).
     */
    fun canProcess(mint: String): Boolean {
        val lastProcessed = recentlyProcessed[mint] ?: return true
        return System.currentTimeMillis() - lastProcessed >= effectiveProcessCooldownMs()
    }

    /**
     * Get current watchlist as a list of mint addresses.
     * This is the ONLY way to read the watchlist.
     */
    fun getLaneAffinity(mint: String): Set<String> = watchlist[mint]?.laneAffinity?.toSet() ?: emptySet()

    fun getToolAffinity(mint: String): Set<String> = watchlist[mint]?.toolAffinity?.toSet() ?: emptySet()

    /**
     * V5.0.7475 — additive affinity merge with change detection.
     * Preserve every new lane/tool signal, but make a no-change repeat O(new
     * items) without allocating uppercase lists or forcing downstream refresh.
     */
    fun mergeAffinity(mint: String, lanes: Set<String> = emptySet(), tools: Set<String> = emptySet()): Boolean {
        val e = watchlist[mint] ?: return false
        var changed = false
        for (lane in lanes) {
            val k = lane.uppercase()
            if (k.isNotBlank() && e.laneAffinity.add(k)) changed = true
        }
        for (tool in tools) {
            val k = tool.uppercase()
            if (k.isNotBlank() && e.toolAffinity.add(k)) changed = true
        }
        return changed
    }

    fun getWatchlist(): List<String> {
        return watchlist.keys.toList()
    }

    /**
     * Get watchlist entries with metadata.
     */
    fun getWatchlistEntries(): List<WatchlistEntry> {
        return watchlist.values.toList()
    }

    /**
     * Get watchlist size.
     */
    fun size(): Int = watchlist.size

    /**
     * Check if a token is in the watchlist.
     */
    fun isWatching(mint: String): Boolean = watchlist.containsKey(mint)

    /**
     * Update symbol for a token (when we fetch actual data).
     */
    fun updateSymbol(mint: String, symbol: String) {
        watchlist[mint]?.let { entry ->
            watchlist[mint] = entry.copy(symbol = symbol)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // POSITION TRACKING
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Register an open position.
     */
    fun registerPosition(mint: String, symbol: String, layer: String, sizeSol: Double) {
        activePositions[mint] = PositionEntry(
            mint = mint,
            symbol = symbol,
            layer = layer,
            openedAt = System.currentTimeMillis(),
            sizeSol = sizeSol,
        )
        ErrorLogger.debug(TAG, "📊 Position opened: $symbol | layer=$layer | size=$sizeSol SOL")
    }

    /**
     * Close a position.
     */
    fun closePosition(mint: String): PositionEntry? {
        val pos = activePositions.remove(mint)
        if (pos != null) {
            ErrorLogger.debug(TAG, "📊 Position closed: ${pos.symbol} | layer=${pos.layer}")
        }
        return pos
    }

    /**
     * Check if a position is open for a token.
     */
    fun hasOpenPosition(mint: String): Boolean = activePositions.containsKey(mint)

    /**
     * Get all open positions.
     */
    fun getOpenPositions(): List<PositionEntry> {
        try { pruneClosedPositions() } catch (_: Throwable) {}
        return activePositions.values.toList()
    }

    /**
     * Get total exposure in SOL.
     */
    fun getTotalExposure(): Double = activePositions.values.sumOf { it.sizeSol }

    /**
     * V5.9.1506 — SELF-HEALING GHOST PRUNE (root fix for "open count out by 30
     * and increasing"). PAPER-mode open count reads from activePositions.size,
     * but only ONE exit path (paperSell) + AntiChoke ever call closePosition().
     * Any position that exited via a different path (catastrophe stop, forced
     * close, lane reassignment, scanner eviction, EXIT_MANAGED) leaked its
     * registry row forever → the count climbed +1 per trade and never fell.
     *
     * This prune drops any active row that is ALREADY stamped CLOSED in the
     * authoritative PositionCloseLedger, plus any row impossibly stale for a
     * meme scalp (open > STALE_POSITION_MS with no close) — those are leaked
     * ghosts by definition. Called from getPositionCount/getOpenPositions so
     * the count is ALWAYS wallet/ledger-truth, no external scheduler needed.
     */
    fun pruneClosedPositions(): Int {
        if (activePositions.isEmpty()) return 0
        val now = System.currentTimeMillis()
        var pruned = 0
        for ((mint, p) in activePositions.entries.toList()) {
            val ledgerClosed = try { PositionCloseLedger.isClosed(mint) } catch (_: Throwable) { false }
            val stale = p.openedAt > 0L && (now - p.openedAt) > STALE_POSITION_MS
            if (ledgerClosed || stale) {
                if (activePositions.remove(mint, p)) {
                    pruned++
                    val why = if (ledgerClosed) "LEDGER_CLOSED" else "STALE_${(now - p.openedAt)/60000}min"
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "REGISTRY_GHOST_PRUNED",
                            "mint=${mint.take(10)} symbol=${p.symbol} layer=${p.layer} reason=$why"
                        )
                    } catch (_: Throwable) {}
                    // free re-entry the same way a real close does, so a pruned
                    // ghost can't immediately re-open and re-leak.
                    try {
                        val fam = p.symbol.uppercase().trim().filter { it.isLetterOrDigit() }.take(8)
                        com.lifecyclebot.engine.ReEntryLockout.onClose(mint, fam, "GHOST_REAP_ZERO_BALANCE", 0.0)
                    } catch (_: Throwable) {}
                }
            }
        }
        if (pruned > 0) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("REGISTRY_GHOST_PRUNED") } catch (_: Throwable) {}
        }
        return pruned
    }

    /**
     * Get position count. Self-heals leaked ghosts first so the PAPER-mode
     * "Open" tile equals ledger-truth instead of drifting upward.
     */
    fun getPositionCount(): Int {
        try { pruneClosedPositions() } catch (_: Throwable) {}
        return activePositions.size
    }

    // ═══════════════════════════════════════════════════════════════════════════
    /** V5.9.612 AntiChoke: clear a stale registry-only position when wallet / sub-trader truth proves unheld. */
    fun clearPositionIfUnheld(mint: String, reason: String = "ANTI_CHOKE_UNHELD"): Boolean {
        val pos = activePositions.remove(mint) ?: return false
        ErrorLogger.warn(TAG, "👻 Cleared registry ghost position: ${pos.symbol} | layer=${pos.layer} | reason=$reason")
        return true
    }

    /**
     * V5.9.623 protected intake pool.
     * Scanner/watchlist is a 500-token discovery bench, not an AntiChoke garbage
     * collection target. Keep this no-op so legacy callers cannot silently drain
     * the pool again. Explicit user/manual removals still use removeFromWatchlist().
     */
    fun pruneDormant(maxAgeMs: Long, maxRemove: Int, reason: String = "ANTI_CHOKE_DORMANT"): Int {
        ErrorLogger.debug(TAG, "🛡️ pruneDormant ignored — protected scanner/watchlist intake pool | reason=$reason")
        return 0
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // MAINTENANCE
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Prune oldest non-position entry from watchlist.
     * Returns true if an entry was removed.
     */
    private fun pruneOldestEntry(): Boolean {
        // V5.0.9595 — a full watchlist drops its oldest coin the follow list is not following; all followed → the oldest
        val now9595 = System.currentTimeMillis()
        var oldest: WatchlistEntry? = null
        var free9595: WatchlistEntry? = null
        for (e in watchlist.values) {
            if (activePositions.containsKey(e.mint)) continue
            if (oldest == null || e.addedAt < oldest.addedAt) oldest = e
            if ((free9595 == null || e.addedAt < free9595.addedAt) && !followKeeps9595(e.mint, now9595)) free9595 = e
        }
        if (free9595 != null && free9595 !== oldest) {
            try { PipelineHealthCollector.labelInc("WATCHLIST_FOLLOWED_ROW_KEPT_9595") } catch (_: Throwable) {}
            oldest = free9595
        }

        if (oldest != null) {
            watchlist.remove(oldest.mint)?.let { rememberRemoved8772(it) }
            totalTokensRemoved.incrementAndGet()
            ErrorLogger.debug(TAG, "🧹 Pruned ${oldest.symbol} (oldest, no position)")
            return true
        }
        return false
    }

    /**
     * Clean up expired rejections and cooldowns.
     * Call this periodically (e.g., every loop).
     */
    fun cleanup() {
        val now = System.currentTimeMillis()

        // V5.9.162: cleanup uses effective (bootstrap-aware) cooldowns so
        // rejection/processed entries flush fast during bootstrap and keep
        // their 20s persistence after maturity.
        val rejCd = effectiveRejectionCooldownMs()
        val dupCd = effectiveDuplicateCooldownMs()

        // Clean old rejections
        rejectedTokens.entries.removeIf { now - it.value.rejectedAt > rejCd }

        // Clean old processed entries
        recentlyProcessed.entries.removeIf { now - it.value > dupCd }
    }

    /**
     * Sync watchlist back to ConfigStore.
     * Call this periodically to persist state.
     */
    fun syncToConfig(context: android.content.Context) {
        try {
            val cfg = com.lifecyclebot.data.ConfigStore.load(context)
            val currentList = getWatchlist()

            // Only save if different
            if (cfg.watchlist.toSet() != currentList.toSet()) {
                com.lifecyclebot.data.ConfigStore.saveWatchlistOnly(context, currentList)
                ErrorLogger.debug(TAG, "💾 Synced ${currentList.size} tokens to ConfigStore")
            }
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Failed to sync to ConfigStore: ${e.message}", e)
        }
    }

    /**
     * Get stats for logging/debugging.
     */
    fun getStats(): String {
        return "GlobalTradeReg: watching=${watchlist.size} positions=${activePositions.size} " +
            "added=${totalTokensAdded.get()} removed=${totalTokensRemoved.get()} " +
            "dupes_blocked=${duplicatesBlocked.get()}"
    }

    /**
     * Reset all state (for testing or full restart).
     * V4.0: Also resets initialized flag to allow reinit on next session.
     * V5.0: Also clears probation tier.
     */
    fun reset() {
        watchlist.clear()
        recentlyProcessed.clear()
        rejectedTokens.clear()
        activePositions.clear()
        probation.clear()
        totalTokensAdded.set(0)
        totalTokensRemoved.set(0)
        duplicatesBlocked.set(0)
        probationPromotions.set(0)
        probationRejections.set(0)
        initialized = false  // Allow reinit
        ErrorLogger.info(TAG, "🔄 Registry reset - can reinit on next session")
    }
}
