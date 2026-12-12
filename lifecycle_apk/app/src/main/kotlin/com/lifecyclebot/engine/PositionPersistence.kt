package com.lifecyclebot.engine

import android.content.Context
import android.content.SharedPreferences
import com.lifecyclebot.data.Position
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * POSITION PERSISTENCE - V5.6.9
 * ═══════════════════════════════════════════════════════════════════════════════
 * 
 * PROBLEM:
 * Positions were only stored in memory. If the app crashes or restarts (Android
 * killing the process, user force stop, etc.), active positions are lost.
 * This is CRITICAL for live trading — the bot could have SOL locked in tokens
 * that it forgets about, effectively losing those funds.
 * 
 * SOLUTION:
 * Persist open positions to SharedPreferences (fast, survives app restart).
 * On app start, reload positions and resume managing them.
 * 
 * PERSISTENCE STRATEGY:
 * - Save positions on every entry/exit
 * - Save periodically during tick loop (every 30 seconds)
 * - Load on bot start before scanning
 * - Also save TokenState minimal data (symbol, price, liquidity) for context
 * 
 * DATA SAVED PER POSITION:
 * - mint (token address)
 * - symbol 
 * - Position data class fields (qty, entry price, cost, highest price, etc.)
 * - Trading mode, entry phase
 * - Last known price and liquidity
 * 
 * ═══════════════════════════════════════════════════════════════════════════════
 */
object PositionPersistence {
    
    private const val TAG = "PositionPersist"
    private const val PREFS_NAME = "position_persistence_v1"
    private const val KEY_POSITIONS = "open_positions"
    private const val KEY_LAST_SAVE = "last_save_time"
    private const val KEY_VERSION = "persistence_version"
    private const val CURRENT_VERSION = 1
    
    // Minimum interval between periodic saves (don't spam disk)
    private const val MIN_SAVE_INTERVAL_MS = 10_000L  // 10 seconds
    
    private var ctx: Context? = null
    private var prefs: SharedPreferences? = null
    private var lastSaveTime = 0L
    
    /**
     * Initialize with application context.
     * Call this early in app startup (before bot starts).
     */
    fun init(context: Context) {
        ctx = context.applicationContext
        prefs = ctx?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        ErrorLogger.info(TAG, "Position persistence initialized")
    }
    
    /**
     * Data class for persisted position information.
     * Contains all fields needed to reconstruct position state.
     */
    data class PersistedPosition(
        // Token identification
        val mint: String,
        val symbol: String,
        val name: String,
        
        // Position core fields
        val qtyToken: Double,
        val entryPrice: Double,
        val entryTime: Long,
        val costSol: Double,
        val highestPrice: Double,
        val lowestPrice: Double,
        val peakGainPct: Double,
        val entryPhase: String,
        val entryScore: Double,
        val entryLiquidityUsd: Double,
        val entryMcap: Double,
        val isPaperPosition: Boolean,
        
        // Trading mode
        val tradingMode: String,
        val tradingModeEmoji: String,
        val modeHistory: String,
        val lastManagementSwitchAtMs8384: Long = 0L,
        val positionId8384: String = "",
        val entryPolicySnapshot8384: String = "",
        val styleHoldMult8384: Double = 1.0,
        val styleTpMult8384: Double = 1.0,
        
        // Special modes
        val isTreasuryPosition: Boolean,
        val isBlueChipPosition: Boolean,
        val isShitCoinPosition: Boolean,
        // V5.0.4124
        val entryTakeProfitPct: Double = 0.0,
        // V5.0.7149 — the entry forecast the exit floor now reads.
        val entryRequiredEdgePct: Double = 0.0,
        val entryExpectedEdgePct: Double = 0.0,
        val isLongHold: Boolean,
        
        // Profit lock state
        val capitalRecovered: Boolean,
        val capitalRecoveredSol: Double,
        val profitLocked: Boolean,
        val profitLockedSol: Double,
        val isHouseMoney: Boolean,
        val lockedProfitFloor: Double,
        
        // Top-up tracking
        val topUpCount: Int,
        val topUpCostSol: Double,
        val lastTopUpTime: Long,
        val lastTopUpPrice: Double,
        val partialSoldPct: Double,
        
        // Build phase
        val buildPhase: Int,
        val targetBuildSol: Double,
        
        // Last known market data (for context on reload)
        val lastKnownPrice: Double,
        val lastKnownLiquidity: Double,
        val lastKnownMcap: Double,
        val savedAt: Long,
        // V5.9.684-FIX: preserve buy-in-flight state across process death.
        // Without this, a position killed mid-confirmation restored as
        // isOpen=true (qtyToken>0) but pendingVerify=false, causing traders
        // to run close logic on a phantom that hasn't landed on-chain yet.
        val pendingVerify: Boolean = false,
        // V5.0.3833 — preserve price-basis authority across restarts.
        val entryPriceSource: String = "",
        val entryPoolAddress: String = "",
        val entryDex: String = "",
        val entrySupplyAssumed: Double = 0.0,
        val priceBasisRescaled: Boolean = false,
        val priceBasisRescaleFactor: Double = 1.0,
        val lastPriceSource: String = "",
        val lastPricePoolAddr: String = "",
        val lastPriceDex: String = "",
        val lastPriceObservedAtMs8521: Long = 0L,
        val treasuryTakeProfit: Double = 0.0,
        val treasuryStopLoss: Double = 0.0,
        val treasuryEntryPrice: Double = 0.0,
        // V5.0.9465 — optional typed proof; legacy records remain unknown until fresh accepted marks rebuild.
        val profitWitness9465: com.lifecyclebot.data.PositionProfitWitness9465? = null,
    )
    
    /**
     * Save a single position immediately.
     * Call this after every entry/exit.
     */
    @Synchronized
    fun savePosition(ts: TokenState) {
        val positions = loadPositionsInternal().toMutableMap()
        
        if (ts.position.isOpen) {
            val replacement = createPersistedPosition(ts)
            if (!canReplace8521(positions[ts.mint], replacement)) return
            positions[ts.mint] = replacement
            ErrorLogger.debug(TAG, "💾 Saved position: ${ts.symbol} | qty=${ts.position.qtyToken}")
        } else {
            // Position closed, remove from persistence
            if (positions[ts.mint]?.let { canRemove8521(it, ts.position) } == true && positions.remove(ts.mint) != null) {
                ErrorLogger.debug(TAG, "🗑️ Removed closed position: ${ts.symbol}")
            }
        }
        
        savePositionsInternal(positions)
    }
    
    /**
     * Save all open positions from BotStatus.
     * Call this periodically and on app pause.
     */
    @Synchronized
    fun saveAllPositions(tokens: Map<String, TokenState>, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveTime < MIN_SAVE_INTERVAL_MS) {
            return  // Don't spam disk
        }
        
        // V5.0.3906 — NON-AUTHORITATIVE BATCH SAVE FIX.
        // status.tokens is not a complete position ledger during restart/rescue/
        // onDestroy and can also miss positions held in lane-private stores. The
        // old implementation replaced the entire persisted book with only the
        // currently visible open rows; a partial snapshot of 3 opens could overwrite
        // a 70-position paper book down to 3. Batch save is now MERGE/REMOVE-KNOWN:
        // update rows for tokens present and open, remove rows for tokens present and
        // explicitly closed, but preserve persisted rows for mints absent from this
        // snapshot. Only an explicit full reset uses clear(); ordinary closes
        // call removePosition()/savePosition(closed) with canonical finality.
        val current = loadPositionsInternal().toMutableMap()
        var updated = 0
        var removed = 0
        tokens.values.forEach { ts ->
            if (ts.position.isOpen) {
                val replacement = createPersistedPosition(ts)
                if (canReplace8521(current[ts.mint], replacement)) {
                    current[ts.mint] = replacement
                    updated++
                }
            } else if (current[ts.mint]?.let { canRemove8521(it, ts.position) } == true && current.remove(ts.mint) != null) {
                removed++
            }
        }

        if (tokens.isEmpty() && current.isNotEmpty()) {
            try { PipelineHealthCollector.labelInc("POSITION_PERSIST_EMPTY_SNAPSHOT_PRESERVED") } catch (_: Throwable) {}
            try { ForensicLogger.lifecycle("POSITION_PERSIST_EMPTY_SNAPSHOT_PRESERVED", "persisted=${current.size} force=$force") } catch (_: Throwable) {}
            lastSaveTime = now
            return
        }

        if (current.isEmpty()) {
            prefs?.edit()?.remove(KEY_POSITIONS)?.apply()
            lastSaveTime = now
            ErrorLogger.info(TAG, "💾 Batch save cleared persistence after authoritative closed snapshot updated=$updated removed=$removed")
            return
        }

        savePositionsInternal(current)
        lastSaveTime = now
        
        ErrorLogger.info(TAG, "💾 Batch saved/merged updated=$updated removed=$removed persisted=${current.size}")
    }
    
    /**
     * Quiet membership check for hot-path guards. Unlike loadPositions(), this
     * does not emit per-position logs and is safe for exit-loop diagnostics.
     */
    fun hasPersistedPosition(mint: String): Boolean {
        if (mint.isBlank()) return false
        return try { loadPositionsInternal().containsKey(mint) } catch (_: Throwable) { false }
    }

    /**
     * Load all persisted positions.
     * Returns map of mint -> PersistedPosition.
     */
    fun loadPositions(): Map<String, PersistedPosition> {
        val positions = loadPositionsInternal()
        if (positions.isNotEmpty()) {
            ErrorLogger.info(TAG, "📂 Loaded ${positions.size} persisted positions")
            positions.forEach { (mint, pos) ->
                val ageHours = (System.currentTimeMillis() - pos.savedAt) / 3600_000.0
                ErrorLogger.info(TAG, "  • ${pos.symbol}: qty=${pos.qtyToken} cost=${pos.costSol} SOL | " +
                    "saved ${String.format("%.1f", ageHours)}h ago | paper=${pos.isPaperPosition}")
            }
        }
        return positions
    }
    
    /**
     * Restore positions to TokenState objects.
     * Call this during bot startup to restore positions.
     * Returns list of TokenStates with positions restored.
     */
    fun restorePositions(existingTokens: MutableMap<String, TokenState>): Int {
        val persisted = loadPositionsInternal()
        if (persisted.isEmpty()) return 0
        
        var restoredCount = 0
        val droppedPaper = mutableListOf<String>()
        val nowMs = System.currentTimeMillis()
        
        for ((mint, stored) in persisted) {
            var saved = stored
            val ageMs = (nowMs - saved.savedAt).coerceAtLeast(0L)
            val ageHours = ageMs / 3600_000.0
            if (saved.isPaperPosition) {
                val canonical = canonicalFor8521(saved)
                if (canonical != null && canonical.mode.equals("paper", true) && canonical.mint == mint &&
                    canonical.lifecycle == CanonicalPositionAuthority6441.Lifecycle.CLOSED && canonical.remainingQtyRaw.signum() == 0) {
                    droppedPaper.add(mint)
                    try { PipelineHealthCollector.labelInc("PAPER_CANONICAL_TERMINAL_RESTORE_PRUNED_8521") } catch (_: Throwable) {}
                    continue
                }
                val recovered = paperRestore8521(saved, canonical)
                if (recovered == null) {
                    // A local snapshot is not an economic OPEN or CLOSE. Keep unresolved evidence
                    // on disk for reconciliation; never invent a sale merely because it is old.
                    try { PipelineHealthCollector.labelInc("PAPER_RESTORE_CANONICAL_UNRESOLVED_8521") } catch (_: Throwable) {}
                    continue
                }
                saved = recovered
            }
            if (!saved.isPaperPosition && ageHours > 24.0 * 7) {
                // V5.0.4550 — live held positions are sticky-managed until terminal
                // sell/zero-balance finality. Age alone is not authority to drop a
                // LIVE wallet-backed position from open positions or watchlist.
                ErrorLogger.warn(TAG, "🔒 Preserving stale-aged LIVE position for ${saved.symbol}: ${String.format("%.1f", ageHours)}h old — restore anyway; sell/zero finality owns removal")
                try { PipelineHealthCollector.labelInc("LIVE_POSITION_RESTORE_AGE_TTL_BYPASS_4550") } catch (_: Throwable) {}
                try { ForensicLogger.lifecycle("LIVE_POSITION_RESTORE_AGE_TTL_BYPASS_4550", "mint=${mint.take(10)} symbol=${saved.symbol} ageH=${String.format("%.1f", ageHours)} action=restore_live_held") } catch (_: Throwable) {}
            }
            // Check if we already have this token
            val existing = existingTokens[mint]
            if (existing != null && existing.position.isOpen) {
                // Already have an open position — don't overwrite
                ErrorLogger.debug(TAG, "Position ${saved.symbol} already exists — skipping restore")
                continue
            }
            
            // Create or update TokenState with restored position
            val position = Position(
                qtyToken = saved.qtyToken,
                entryPrice = saved.entryPrice,
                entryTime = saved.entryTime,
                costSol = saved.costSol,
                highestPrice = saved.highestPrice,
                lowestPrice = saved.lowestPrice,
                peakGainPct = saved.peakGainPct,
                profitWitness9465 = saved.profitWitness9465,
                entryPhase = saved.entryPhase,
                entryScore = saved.entryScore,
                entryLiquidityUsd = saved.entryLiquidityUsd,
                entryMcap = saved.entryMcap,
                isPaperPosition = saved.isPaperPosition,
                tradingMode = saved.tradingMode,
                tradingModeEmoji = saved.tradingModeEmoji,
                modeHistory = saved.modeHistory,
                lastManagementSwitchAtMs8384 = saved.lastManagementSwitchAtMs8384,
                positionId = saved.positionId8384,
                entryPolicySnapshot = saved.entryPolicySnapshot8384,
                isTreasuryPosition = saved.isTreasuryPosition,
                treasuryTakeProfit = saved.treasuryTakeProfit,
                treasuryStopLoss = saved.treasuryStopLoss,
                treasuryEntryPrice = saved.treasuryEntryPrice,
                isBlueChipPosition = saved.isBlueChipPosition,
                isShitCoinPosition = saved.isShitCoinPosition,
                entryTakeProfitPct = saved.entryTakeProfitPct,
                entryRequiredEdgePct = saved.entryRequiredEdgePct,
                entryExpectedEdgePct = saved.entryExpectedEdgePct,
                isLongHold = saved.isLongHold,
                capitalRecovered = saved.capitalRecovered,
                capitalRecoveredSol = saved.capitalRecoveredSol,
                profitLocked = saved.profitLocked,
                profitLockedSol = saved.profitLockedSol,
                isHouseMoney = saved.isHouseMoney,
                lockedProfitFloor = saved.lockedProfitFloor,
                topUpCount = saved.topUpCount,
                topUpCostSol = saved.topUpCostSol,
                lastTopUpTime = saved.lastTopUpTime,
                lastTopUpPrice = saved.lastTopUpPrice,
                partialSoldPct = saved.partialSoldPct,
                buildPhase = saved.buildPhase,
                targetBuildSol = saved.targetBuildSol,
                // V5.9.684-FIX: restore pendingVerify so in-flight buys come back
                // as pendingVerify=true — the watchdog will do an on-chain RPC check
                // before treating them as open, preventing ghost exit logic.
                pendingVerify = saved.pendingVerify,
                entryPriceSource = saved.entryPriceSource.ifBlank { if (!saved.isPaperPosition && (saved.entryPrice <= 0.0 || saved.costSol <= 0.0)) "RESTORED_LIVE_BASIS_UNKNOWN" else "" },
                entryPoolAddress = saved.entryPoolAddress,
                entryDex = saved.entryDex,
                entrySupplyAssumed = saved.entrySupplyAssumed,
                priceBasisRescaled = saved.priceBasisRescaled,
                priceBasisRescaleFactor = saved.priceBasisRescaleFactor,
            )
            
            // Saving a stale quote does not refresh its observation clock. Legacy rows
            // without a source timestamp require a new quote before executable use.
            val restoredPriceUpdateMs = if (saved.lastKnownPrice.isFinite() && saved.lastKnownPrice > 0.0)
                saved.lastPriceObservedAtMs8521.takeIf { it in 1L..nowMs } ?: 0L else 0L

            if (existing != null) {
                // Update existing TokenState with restored position
                existing.position = position
                // V5.0.8552 — a saved price with its own source time is an observation at that time; without one it is a restore
                if (restoredPriceUpdateMs > 0L) com.lifecyclebot.engine.truth.TokenFacts.writePrice(existing, saved.lastKnownPrice, saved.lastPriceSource, com.lifecyclebot.engine.truth.TokenFacts.Rank.AGGREGATE, restoredPriceUpdateMs)
                else com.lifecyclebot.engine.truth.TokenFacts.restorePrice(existing, saved.lastKnownPrice, saved.lastPriceSource)
                com.lifecyclebot.engine.truth.TokenFacts.restoreLiquidity(existing, saved.lastKnownLiquidity, "POSITION_RESTORE")  // V5.0.8551 — never over a live reading
                com.lifecyclebot.engine.truth.TokenFacts.restoreMcap(existing, saved.lastKnownMcap)   // V5.0.8553
                existing.lastPricePoolAddr = saved.lastPricePoolAddr
                existing.lastPriceDex = saved.lastPriceDex
                ErrorLogger.info(TAG, "🔄 Restored position to existing ${saved.symbol}")
            } else {
                // Create new TokenState
                val ts = TokenState(
                    mint = mint,
                    symbol = saved.symbol,
                    name = saved.name,
                    position = position,
                    lastPrice = saved.lastKnownPrice,
                    lastPriceUpdate = restoredPriceUpdateMs,
                    lastLiquidityUsd = saved.lastKnownLiquidity,
                    lastMcap = saved.lastKnownMcap,
                    source = "RESTORED",
                    lastPriceSource = saved.lastPriceSource,
                    lastPricePoolAddr = saved.lastPricePoolAddr,
                    lastPriceDex = saved.lastPriceDex,
                )
                existingTokens[mint] = ts
                ErrorLogger.info(TAG, "✨ Created TokenState for restored position ${saved.symbol}")
            }
            
            if (!saved.isPaperPosition && (position.entryPrice <= 0.0 || position.costSol <= 0.0)) {
                try { com.lifecyclebot.engine.sell.RecoveryLockTracker.lock(mint = mint, symbol = saved.symbol, reason = "RESTORED_LIVE_BASIS_UNKNOWN") } catch (_: Throwable) {}
                try { PipelineHealthCollector.labelInc("RESTORED_LIVE_BASIS_UNKNOWN") } catch (_: Throwable) {}
            }

            // Register restored positions with every open-position observer.
            // V5.0.4213 — GlobalTradeRegistry was restored here, but sibling
            // registries used by entry blocking / portfolio heat were cold after
            // restart. That made restored opens invisible to EmergentGuardrails
            // multi-layer protection and PortfolioHeatAI downstream exit/persona
            // reads until a new buy occurred.
            // V5.0.8384: hydrate once during restore, not on the held tick; observers register the entry owner,
            // never a mutable exit technique. Legacy missing seals retain the existing non-authorizing fallback.
            val sealed8384 = saved.positionId8384.takeIf { it.isNotBlank() }?.let {
                com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.snapshot(it)
            }?.takeIf { it.mint == mint && it.mode8090.equals(if (saved.isPaperPosition) "paper" else "live", true) }
            val nativeEntry9320 = com.lifecyclebot.engine.truth.NativeEntryContext9320.confirmed(
                CanonicalPositionAuthority6441.getPosition(saved.positionId8384), sealed8384,
                saved.positionId8384, mint, saved.isPaperPosition, saved.entryTime)
                ?: if (saved.pendingVerify) com.lifecyclebot.engine.truth.NativeEntryContext9320.pending(
                    mint, saved.isPaperPosition, "", saved.entryTime, saved.positionId8384,
                    CanonicalPositionAuthority6441.getPosition(saved.positionId8384)?.lane
                        ?: sealed8384?.entryLane ?: saved.tradingMode) else null
            val nativePrice9320 = com.lifecyclebot.engine.truth.NativeEntryContext9320.restoredBasis(
                nativeEntry9320?.entryPriceUsd, saved.entryPrice, saved.pendingVerify) ?: Double.NaN
            val nativeCost9320 = com.lifecyclebot.engine.truth.NativeEntryContext9320.restoredBasis(
                nativeEntry9320?.remainingCostSol, saved.costSol, saved.pendingVerify) ?: Double.NaN
            val nativeTime9320 = nativeEntry9320?.entryTimeMs ?: saved.entryTime
            val nativeFeatures9320 = com.lifecyclebot.engine.truth.AdaptiveEntryWitness8527.canonicalFeatures8527(
                sealed8384?.takeIf { it.positionId == saved.positionId8384 }, mint,
                if (saved.isPaperPosition) TradeEnvironment.PAPER else TradeEnvironment.LIVE,
                sealed8384?.entryTimestampMs ?: saved.entryTime)
            val nativeMcap9320 = nativeFeatures9320["ale8527.mcap"]
                ?: saved.entryMcap.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN
            val nativeLiquidity9320 = nativeFeatures9320["ale8527.liquidity"]
                ?: saved.entryLiquidityUsd.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN
            existingTokens[mint]?.let {
                it.styleHoldMult = saved.styleHoldMult8384
                it.styleTpMult = saved.styleTpMult8384
            }
            val restoredLayer = sealed8384?.entryLane?.takeIf { it.isNotBlank() }
                ?: saved.tradingMode.ifBlank { if (saved.isPaperPosition) "PAPER" else "LIVE" }
            GlobalTradeRegistry.registerPosition(
                mint = mint,
                symbol = saved.symbol,
                layer = restoredLayer,
                sizeSol = saved.costSol
            )
            // EmergentGuardrails is the legacy PAPER projection. A restored LIVE lot
            // must not open PAPER occupancy or mask a genuine PAPER position.
            if (saved.isPaperPosition) try {
                EmergentGuardrails.registerPosition(mint, saved.symbol, restoredLayer, saved.costSol)
            } catch (_: Throwable) {}
            try {
                com.lifecyclebot.v4.meta.PortfolioHeatAI.addPosition(
                    id = mint,
                    symbol = saved.symbol.ifBlank { mint.take(6) },
                    market = "MEME",
                    sector = restoredLayer,
                    direction = "LONG",
                    sizeSol = saved.costSol,
                    leverage = 1.0,
                    narrative = "RESTORED:${saved.entryPhase}",
                )
                PipelineHealthCollector.labelInc("PORTFOLIO_HEAT_RESTORED_POSITION_REGISTERED_4213")
            } catch (_: Throwable) {}
            try {
                if (restoredLayer.equals("MANIPULATED", ignoreCase = true) &&
                    !com.lifecyclebot.v3.scoring.ManipulatedTraderAI.hasPosition(mint, saved.isPaperPosition)) {
                    com.lifecyclebot.v3.scoring.ManipulatedTraderAI.addPosition(
                        com.lifecyclebot.v3.scoring.ManipulatedTraderAI.ManipulatedPosition(
                            mint = mint,
                            symbol = saved.symbol,
                            entryPrice = saved.entryPrice,
                            entrySol = saved.costSol,
                            entryTime = saved.entryTime,
                            takeProfitPct = 14.0,
                            stopLossPct = -11.0,
                            manipScore = saved.entryScore.toInt(),
                            bundlePct = 0.0,
                            buyPressure = 0.0,
                            isPaper = saved.isPaperPosition,
                            highWaterMark = saved.highestPrice,
                            // V5.0.9465 supersedes saved.peakGainPct (verified economic return) in a raw-price owner.
                            peakPnlPct = nativePeak9465(saved.entryPrice, saved.highestPrice),
                        )
                    )
                    PipelineHealthCollector.labelInc("MANIPULATED_RESTORED_ACTIVE_POSITION_4214")
                }
                if (restoredLayer.equals("QUALITY", ignoreCase = true) && (!saved.pendingVerify || nativeEntry9320 != null) &&
                    !com.lifecyclebot.v3.scoring.QualityTraderAI.hasPosition(mint)) {
                    val qTp = com.lifecyclebot.v3.scoring.QualityTraderAI.getFluidTakeProfit()
                    val qSl = com.lifecyclebot.v3.scoring.QualityTraderAI.getFluidStopLoss()
                    com.lifecyclebot.v3.scoring.QualityTraderAI.restorePosition(
                        com.lifecyclebot.v3.scoring.QualityTraderAI.QualityPosition(
                            mint = mint,
                            symbol = saved.symbol,
                            entryContext9320 = nativeEntry9320,
                            entryPrice = nativePrice9320,
                            entryTime = nativeTime9320,
                            entrySol = nativeCost9320,
                            entryMcap = nativeMcap9320,
                            takeProfitPct = qTp,
                            stopLossPct = qSl,
                            highWaterMark = saved.highestPrice.takeIf { it > 0.0 } ?: saved.entryPrice,
                            peakPnlPct = nativePeak9465(nativePrice9320, saved.highestPrice),
                            lastSeenPrice = saved.lastKnownPrice.takeIf { it > 0.0 } ?: saved.entryPrice,
                            lastPriceUpdateMs = saved.savedAt,
                            entryScore = nativeEntry9320?.decisionScore?.toInt() ?: saved.entryScore.toInt(),
                        ),
                        saved.isPaperPosition,
                    )
                    PipelineHealthCollector.labelInc("QUALITY_RESTORED_ACTIVE_POSITION_4215")
                }
                if (restoredLayer.equals("BLUE_CHIP", ignoreCase = true) && (!saved.pendingVerify || nativeEntry9320 != null) &&
                    !com.lifecyclebot.v3.scoring.BlueChipTraderAI.hasPosition(mint)) {
                    val bTp = com.lifecyclebot.v3.scoring.BlueChipTraderAI.getFluidTakeProfit()
                    val bSl = com.lifecyclebot.v3.scoring.BlueChipTraderAI.getFluidStopLoss()
                    com.lifecyclebot.v3.scoring.BlueChipTraderAI.restorePosition(
                        com.lifecyclebot.v3.scoring.BlueChipTraderAI.BlueChipPosition(
                            mint = mint,
                            symbol = saved.symbol,
                            entryContext9320 = nativeEntry9320,
                            entryPrice = nativePrice9320,
                            entrySol = nativeCost9320,
                            entryTime = nativeTime9320,
                            marketCapUsd = nativeMcap9320,
                            liquidityUsd = nativeLiquidity9320,
                            isPaper = saved.isPaperPosition,
                            takeProfitPct = bTp,
                            stopLossPct = bSl,
                            highWaterMark = saved.highestPrice.takeIf { it > 0.0 } ?: saved.entryPrice,
                            peakPnlPct = nativePeak9465(nativePrice9320, saved.highestPrice),
                            lastSeenPrice = saved.lastKnownPrice.takeIf { it > 0.0 } ?: saved.entryPrice,
                            entryScore = nativeEntry9320?.decisionScore?.toInt() ?: saved.entryScore.toInt(),
                        ),
                        saved.isPaperPosition,
                    )
                    PipelineHealthCollector.labelInc("BLUE_CHIP_RESTORED_ACTIVE_POSITION_4215")
                }
                if (restoredLayer.equals("DIP_HUNTER", ignoreCase = true) &&
                    !com.lifecyclebot.v3.scoring.DipHunterAI.hasDip(mint)) {
                    val restoredHigh = saved.highestPrice.takeIf { it > saved.entryPrice } ?: saved.entryPrice
                    val restoredDipDepth = if (restoredHigh > 0.0 && restoredHigh > saved.entryPrice) {
                        ((restoredHigh - saved.entryPrice) / restoredHigh * 100.0).coerceAtLeast(0.0)
                    } else 0.0
                    com.lifecyclebot.v3.scoring.DipHunterAI.restoreDip(
                        com.lifecyclebot.v3.scoring.DipHunterAI.DipPosition(
                            mint = mint,
                            symbol = saved.symbol,
                            entryPrice = saved.entryPrice,
                            entrySol = saved.costSol,
                            entryTime = saved.entryTime,
                            highPrice = restoredHigh,
                            dipDepthPct = restoredDipDepth,
                            entryMcap = saved.entryMcap.takeIf { it > 0.0 } ?: saved.lastKnownMcap,
                            entryLiquidity = saved.entryLiquidityUsd.takeIf { it > 0.0 } ?: saved.lastKnownLiquidity,
                            isPaper = saved.isPaperPosition,
                            recoveryHighPct = nativePeak9465(saved.entryPrice, restoredHigh),
                        )
                    )
                    PipelineHealthCollector.labelInc("DIP_HUNTER_RESTORED_ACTIVE_DIP_4221")
                }
                if (restoredLayer.equals("EXPRESS", ignoreCase = true) &&
                    !com.lifecyclebot.v3.scoring.ShitCoinExpress.hasRide(mint)) {
                    val expressEntry = saved.entryPrice.takeIf { it > 0.0 } ?: saved.lastKnownPrice
                    val expressHigh = saved.highestPrice.takeIf { it > expressEntry } ?: expressEntry
                    com.lifecyclebot.v3.scoring.ShitCoinExpress.restoreRide(
                        com.lifecyclebot.v3.scoring.ShitCoinExpress.ExpressRide(
                            mint = mint,
                            symbol = saved.symbol,
                            entryPrice = expressEntry,
                            entrySol = saved.costSol,
                            entryTime = saved.entryTime,
                            entryMomentum = 0.0,
                            entryBuyPressure = 0.0,
                            isPaper = saved.isPaperPosition,
                            highWaterMark = expressHigh,
                            peakPnlPct = nativePeak9465(expressEntry, expressHigh),
                        )
                    )
                    PipelineHealthCollector.labelInc("EXPRESS_RESTORED_ACTIVE_RIDE_4223")
                }
                if (restoredLayer.equals("PROJECT_SNIPER", ignoreCase = true) && (!saved.pendingVerify || nativeEntry9320 != null) &&
                    !com.lifecyclebot.v3.scoring.ProjectSniperAI.hasMission(mint)) {
                    val sniperEntry = nativePrice9320
                    val sniperHigh = saved.highestPrice.takeIf { it > sniperEntry } ?: sniperEntry
                    val ageSecs = nativeFeatures9320["ale8527.tokenAge"]?.takeIf { it >= 0.0 }
                        ?.times(60.0)?.takeIf { it.isFinite() && it <= Int.MAX_VALUE }?.toInt() ?: -1
                    com.lifecyclebot.v3.scoring.ProjectSniperAI.restoreMission(
                        com.lifecyclebot.v3.scoring.ProjectSniperAI.SniperMission(
                            mint = mint,
                            symbol = saved.symbol,
                            entryContext9320 = nativeEntry9320,
                            entryPrice = sniperEntry,
                            entrySol = nativeCost9320,
                            entryTime = nativeTime9320,
                            tokenAgeSecs = ageSecs,
                            entryLiquidity = nativeLiquidity9320,
                            entryMcap = nativeMcap9320,
                            entryBuyPressure = nativeFeatures9320["ale8527.buyRatio"] ?: Double.NaN,
                            highestPrice = sniperHigh,
                            rank = com.lifecyclebot.v3.scoring.ProjectSniperAI.SniperRank.PENDING,
                        )
                    )
                    PipelineHealthCollector.labelInc("PROJECT_SNIPER_RESTORED_ACTIVE_MISSION_4226")
                }
                if (restoredLayer.equals("MOONSHOT", ignoreCase = true) && (!saved.pendingVerify || nativeEntry9320 != null) &&
                    !com.lifecyclebot.v3.scoring.MoonshotTraderAI.hasPosition(mint)) {
                    val moonEntry = nativePrice9320
                    val moonHigh = saved.highestPrice.takeIf { it > moonEntry } ?: moonEntry
                    val moonMcap = nativeMcap9320
                    val moonLiq = nativeLiquidity9320
                    val moonMode = when {
                        moonMcap >= 2_000_000.0 -> com.lifecyclebot.v3.scoring.MoonshotTraderAI.SpaceMode.JUPITER
                        moonMcap >= 500_000.0 -> com.lifecyclebot.v3.scoring.MoonshotTraderAI.SpaceMode.MARS
                        moonMcap >= 100_000.0 -> com.lifecyclebot.v3.scoring.MoonshotTraderAI.SpaceMode.LUNAR
                        else -> com.lifecyclebot.v3.scoring.MoonshotTraderAI.SpaceMode.ORBITAL
                    }
                    com.lifecyclebot.v3.scoring.MoonshotTraderAI.restorePosition(
                        com.lifecyclebot.v3.scoring.MoonshotTraderAI.MoonshotPosition(
                            mint = mint,
                            symbol = saved.symbol,
                            entryContext9320 = nativeEntry9320,
                            entryBuyPressurePct = nativeFeatures9320["ale8527.buyRatio"],
                            entryAgeMinutes = nativeFeatures9320["ale8527.tokenAge"],
                            entryHolderCount = nativeFeatures9320["ale8527.holderCount"]?.takeIf { it >= 0.0 && it <= Int.MAX_VALUE && it % 1.0 == 0.0 }?.toInt(),
                            entryTopHolderPct = nativeFeatures9320["ale8527.holderConc"],
                            entryRugcheckScore = nativeFeatures9320["ale8527.rugcheck"],
                            entryVolumeUsd = nativeFeatures9320["ale8527.volume24hUsd"],
                            entryHolderGrowthRate = nativeFeatures9320["ale8527.holderGrowth"],
                            entryPrice = moonEntry,
                            entrySol = nativeCost9320,
                            entryTime = nativeTime9320,
                            takeProfitPct = moonMode.baseTP,
                            stopLossPct = moonMode.baseSL,
                            marketCapUsd = moonMcap,
                            liquidityUsd = moonLiq,
                            entryScore = nativeEntry9320?.decisionScore ?: saved.entryScore,
                            spaceMode = moonMode,
                            isPaperMode = saved.isPaperPosition,
                            highWaterMark = moonHigh,
                            trailingStop = moonEntry * 0.85,
                            peakPnlPct = nativePeak9465(moonEntry, moonHigh),
                            lastSeenPrice = saved.lastKnownPrice.takeIf { it > 0.0 } ?: moonEntry,
                        )
                    )
                    PipelineHealthCollector.labelInc("MOONSHOT_RESTORED_ACTIVE_POSITION_4227")
                }
                if (restoredLayer.equals("SHITCOIN", ignoreCase = true) && (!saved.pendingVerify || nativeEntry9320 != null) &&
                    !com.lifecyclebot.v3.scoring.ShitCoinTraderAI.hasPosition(mint)) {
                    val shitEntry = nativePrice9320
                    val shitHigh = saved.highestPrice.takeIf { it > shitEntry } ?: shitEntry
                    com.lifecyclebot.v3.scoring.ShitCoinTraderAI.restorePosition(
                        com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ShitCoinPosition(
                            mint = mint,
                            symbol = saved.symbol,
                            entryContext9320 = nativeEntry9320,
                            entryBuyPressurePct = nativeFeatures9320["ale8527.buyRatio"],
                            entryAgeMinutes = nativeFeatures9320["ale8527.tokenAge"],
                            entryHolderCount = nativeFeatures9320["ale8527.holderCount"]?.takeIf { it >= 0.0 && it <= Int.MAX_VALUE && it % 1.0 == 0.0 }?.toInt(),
                            entryTopHolderPct = nativeFeatures9320["ale8527.holderConc"],
                            entryRugcheckScore = nativeFeatures9320["ale8527.rugcheck"],
                            entryVolumeUsd = nativeFeatures9320["ale8527.volume24hUsd"],
                            entryHolderGrowthRate = nativeFeatures9320["ale8527.holderGrowth"],
                            entryPrice = shitEntry,
                            entrySol = nativeCost9320,
                            entryTime = nativeTime9320,
                            marketCapUsd = nativeMcap9320,
                            liquidityUsd = nativeLiquidity9320,
                            isPaper = saved.isPaperPosition,
                            takeProfitPct = 25.0,
                            stopLossPct = -15.0,
                            launchPlatform = com.lifecyclebot.v3.scoring.ShitCoinTraderAI.LaunchPlatform.UNKNOWN,
                            highWaterMark = shitHigh,
                            peakPnlPct = nativePeak9465(shitEntry, shitHigh),
                            entryScore = nativeEntry9320?.decisionScore?.toInt() ?: saved.entryScore.toInt(),
                            lastSeenPrice = saved.lastKnownPrice.takeIf { it > 0.0 } ?: shitEntry,
                        ),
                        saved.isPaperPosition,
                    )
                    PipelineHealthCollector.labelInc("SHITCOIN_RESTORED_ACTIVE_POSITION_4228")
                }
                if ((restoredLayer.equals("TREASURY", ignoreCase = true) || restoredLayer.equals("CASHGEN", ignoreCase = true)) &&
                    com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePosition(mint, saved.isPaperPosition) == null) {
                    val recovered = com.lifecyclebot.v3.scoring.CashGenerationAI.recoveredPosition(
                        mint, saved.symbol, position, restoredLayer.uppercase(), saved.lastKnownPrice, 8.0, -6.0)
                    com.lifecyclebot.v3.scoring.CashGenerationAI.restorePosition(recovered, saved.isPaperPosition)
                    PipelineHealthCollector.labelInc("TREASURY_RESTORED_ACTIVE_POSITION_4228")
                }
            } catch (_: Throwable) {}
            
            restoredCount++
        }
        
        if (droppedPaper.isNotEmpty()) {
            try {
                synchronized(this) {
                    val cleaned = loadPositionsInternal().toMutableMap()
                    droppedPaper.forEach { mint ->
                        if (cleaned[mint]?.let { canRemove8521(it, null) } == true) cleaned.remove(mint)
                    }
                    savePositionsInternal(cleaned)
                }
            } catch (_: Throwable) {}
            ErrorLogger.info(TAG, "Pruned ${droppedPaper.size} canonically terminal PAPER snapshots")
        }
        if (restoredCount > 0) {
            ErrorLogger.info(TAG, "✅ Successfully restored $restoredCount positions")
        }
        
        return restoredCount
    }
    
    /**
     * Clear all persisted positions.
     * Call this when doing a full reset.
     */
    @Synchronized
    fun clear() {
        prefs?.edit()?.clear()?.apply()
        ErrorLogger.info(TAG, "🧹 Cleared all persisted positions")
    }

    /**
     * V5.9.621 — Remove a single persisted position by mint.
     * Used by the paper ghost auto-purge in BotService.startBot() so a
     * cleared ghost doesn't reappear on the next restart.
     */
    @Synchronized
    fun removePosition(mint: String, expectedPositionId8521: String? = null, expectedPaper8521: Boolean? = null) {
        try {
            val current = loadPositionsInternal().toMutableMap()
            val saved = current[mint] ?: return
            if (expectedPositionId8521 != null && saved.positionId8384 != expectedPositionId8521) return
            if (expectedPaper8521 != null && saved.isPaperPosition != expectedPaper8521) return
            if (canRemove8521(saved, null) && current.remove(mint) != null) {
                savePositionsInternal(current)
                ErrorLogger.debug(TAG, "Removed persisted position for mint=${mint.take(8)}")
            }
        } catch (e: Exception) {
            ErrorLogger.debug(TAG, "removePosition error: ${e.message}")
        }
    }
    
    /**
     * Get count of persisted positions (without full load).
     */
    fun getPersistedCount(): Int {
        val json = prefs?.getString(KEY_POSITIONS, null) ?: return 0
        return try {
            JSONArray(json).length()
        } catch (e: Exception) {
            0
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════
    // INTERNAL HELPERS
    // ═══════════════════════════════════════════════════════════════════════════
    
    private fun canonicalFor8521(saved: PersistedPosition): CanonicalPositionAuthority6441.Position? =
        if (saved.positionId8384.isNotBlank()) CanonicalPositionAuthority6441.getPosition(saved.positionId8384)
        else CanonicalPositionAuthority6441.openPositions().singleOrNull {
            it.mint == saved.mint && it.mode.equals(if (saved.isPaperPosition) "paper" else "live", true) &&
                it.openedAtMs == saved.entryTime
        }

    /** Restore the economic lot, not an expired projection's quantity or an invented close. */
    internal fun paperRestore8521(
        saved: PersistedPosition, canonical: CanonicalPositionAuthority6441.Position?,
    ): PersistedPosition? {
        val p = canonical ?: return null
        if (!saved.isPaperPosition || !p.mode.equals("paper", true) || p.mint != saved.mint ||
            (saved.positionId8384.isNotBlank() && p.positionId != saved.positionId8384) ||
            p.assetClass != com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN ||
            CanonicalPositionAuthority6441.isCryptoAltTraderOwned8082(p) ||
            (p.lifecycle != CanonicalPositionAuthority6441.Lifecycle.OPEN &&
                p.lifecycle != CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED) || p.quantityScale !in 0..18) return null
        val qty = p.remainingQtyRaw.toBigDecimal().movePointLeft(p.quantityScale).toDouble()
        val cost = p.entryCostSol - p.soldCostBasisSol
        if (!qty.isFinite() || qty <= 0.0 || !cost.isFinite() || cost <= 0.0 ||
            !p.entryPriceUsd.isFinite() || p.entryPriceUsd <= 0.0 || p.openedAtMs <= 0L) return null
        return saved.copy(qtyToken = qty, costSol = cost, entryPrice = p.entryPriceUsd,
            entryTime = p.openedAtMs, positionId8384 = p.positionId, tradingMode = p.lane,
            entryPriceSource = p.entryPriceSource, entryPoolAddress = p.entryPoolAddress, entryDex = p.entryDex,
            pendingVerify = false)
    }

    private fun canReplace8521(old: PersistedPosition?, replacement: PersistedPosition): Boolean {
        val newLot = canonicalFor8521(replacement)
        if (newLot?.lifecycle == CanonicalPositionAuthority6441.Lifecycle.CLOSED) return false
        if (old == null || (old.isPaperPosition == replacement.isPaperPosition &&
                (old.positionId8384 == replacement.positionId8384 || old.positionId8384.isBlank()))) return true
        val oldLot = canonicalFor8521(old)
        // A mint-indexed legacy file must not erase an opposite-mode/older still-open lot.
        // Canonical inventory remains the source for both lots; preserve its existing metadata.
        return oldLot == null || oldLot.lifecycle == CanonicalPositionAuthority6441.Lifecycle.CLOSED
    }

    private fun canRemove8521(saved: PersistedPosition, snapshot: Position?): Boolean {
        val canonical = canonicalFor8521(saved)
        if (canonical != null) {
            if (canonical.mint != saved.mint || !canonical.mode.equals(if (saved.isPaperPosition) "paper" else "live", true)) return false
            return canonical.lifecycle == CanonicalPositionAuthority6441.Lifecycle.CLOSED && canonical.remainingQtyRaw.signum() == 0
        }
        // PAPER bookkeeping is finalized only by the canonical reducer. A blank discovery
        // Position() or a failed close cannot erase an unresolved economic snapshot.
        if (saved.isPaperPosition) return false
        return snapshot == null || (!snapshot.isOpen && !snapshot.isPaperPosition &&
            snapshot.positionId.isNotBlank() && snapshot.positionId == saved.positionId8384)
    }

    /** V5.0.9465 — raw-native restore uses the actual price pair, never the shared economic peak percentage.
     * Missing raw basis cannot arm a native profit lock; the native owner can rebuild on its next valid mark. */
    internal fun nativePeak9465(entryPrice: Double, highestPrice: Double): Double {
        if (!entryPrice.isFinite() || entryPrice <= 0.0 || !highestPrice.isFinite() || highestPrice <= 0.0) return 0.0
        return ((maxOf(entryPrice, highestPrice) / entryPrice - 1.0) * 100.0).takeIf { it.isFinite() } ?: 0.0
    }

    private fun createPersistedPosition(ts: TokenState): PersistedPosition {
        val pos = ts.position
        return PersistedPosition(
            mint = ts.mint,
            symbol = ts.symbol,
            name = ts.name,
            qtyToken = pos.qtyToken,
            entryPrice = pos.entryPrice,
            entryTime = pos.entryTime,
            costSol = pos.costSol,
            highestPrice = pos.highestPrice,
            lowestPrice = pos.lowestPrice,
            peakGainPct = pos.peakGainPct,
            profitWitness9465 = pos.profitWitness9465,
            entryPhase = pos.entryPhase,
            entryScore = pos.entryScore,
            entryLiquidityUsd = pos.entryLiquidityUsd,
            entryMcap = pos.entryMcap,
            isPaperPosition = pos.isPaperPosition,
            tradingMode = pos.tradingMode,
            tradingModeEmoji = pos.tradingModeEmoji,
            modeHistory = pos.modeHistory,
            lastManagementSwitchAtMs8384 = pos.lastManagementSwitchAtMs8384,
            positionId8384 = pos.positionId,
            entryPolicySnapshot8384 = pos.entryPolicySnapshot,
            styleHoldMult8384 = ts.styleHoldMult,
            styleTpMult8384 = ts.styleTpMult,
            isTreasuryPosition = pos.isTreasuryPosition,
            treasuryTakeProfit = pos.treasuryTakeProfit,
            treasuryStopLoss = pos.treasuryStopLoss,
            treasuryEntryPrice = pos.treasuryEntryPrice,
            isBlueChipPosition = pos.isBlueChipPosition,
            isShitCoinPosition = pos.isShitCoinPosition,
            entryTakeProfitPct = pos.entryTakeProfitPct,
            entryRequiredEdgePct = pos.entryRequiredEdgePct,
            entryExpectedEdgePct = pos.entryExpectedEdgePct,
            isLongHold = pos.isLongHold,
            capitalRecovered = pos.capitalRecovered,
            capitalRecoveredSol = pos.capitalRecoveredSol,
            profitLocked = pos.profitLocked,
            profitLockedSol = pos.profitLockedSol,
            isHouseMoney = pos.isHouseMoney,
            lockedProfitFloor = pos.lockedProfitFloor,
            topUpCount = pos.topUpCount,
            topUpCostSol = pos.topUpCostSol,
            lastTopUpTime = pos.lastTopUpTime,
            lastTopUpPrice = pos.lastTopUpPrice,
            partialSoldPct = pos.partialSoldPct,
            buildPhase = pos.buildPhase,
            targetBuildSol = pos.targetBuildSol,
            lastKnownPrice = ts.lastPrice,
            lastKnownLiquidity = ts.lastLiquidityUsd,
            lastKnownMcap = ts.lastMcap,
            savedAt = System.currentTimeMillis(),
            pendingVerify = ts.position.pendingVerify, // V5.9.684-FIX
            entryPriceSource = pos.entryPriceSource,
            entryPoolAddress = pos.entryPoolAddress,
            entryDex = pos.entryDex,
            entrySupplyAssumed = pos.entrySupplyAssumed,
            priceBasisRescaled = pos.priceBasisRescaled,
            priceBasisRescaleFactor = pos.priceBasisRescaleFactor,
            lastPriceSource = ts.lastPriceSource,
            lastPricePoolAddr = ts.lastPricePoolAddr,
            lastPriceDex = ts.lastPriceDex,
            lastPriceObservedAtMs8521 = ts.lastPriceUpdate,
        )
    }
    
    // V5.0.3922 — PRICE PRECISION FIX. Operator identified the phantom
    // $0.00000000 entryPrice bug: any sub-1e-5 SOL/token price (typical
    // for fresh pumpfun memecoins, e.g. 4.14e-6 SOL/token) was getting
    // truncated to 0.0 on the JSONObject round-trip via SharedPreferences.
    // Even if Android's org.json preserves the Double, ANY upstream/
    // downstream %.5f/%.6f formatter that touched a price field could
    // silently squash the value. Fix: store every price/SOL/USD field
    // as its FULL Double string representation (toString preserves all
    // significant digits including denormals and scientific notation)
    // and parse back via toDoubleOrNull(). Zero precision loss possible.
    private fun JSONObject.putPrice(key: String, v: Double): JSONObject =
        put(key, v.toString())
    private fun JSONObject.getPrice(key: String, default: Double = 0.0): Double =
        optString(key, "").toDoubleOrNull()
            ?: optDouble(key, default).let { if (it.isFinite()) it else default }

    private fun savePositionsInternal(positions: Map<String, PersistedPosition>) {
        val jsonArray = JSONArray()
        
        for ((_, pos) in positions) {
            val json = JSONObject().apply {
                put("mint", pos.mint)
                put("symbol", pos.symbol)
                put("name", pos.name)
                putPrice("qtyToken", pos.qtyToken)
                putPrice("entryPrice", pos.entryPrice)
                put("entryTime", pos.entryTime)
                putPrice("costSol", pos.costSol)
                putPrice("highestPrice", pos.highestPrice)
                putPrice("lowestPrice", pos.lowestPrice)
                putPrice("peakGainPct", pos.peakGainPct)
                pos.profitWitness9465?.toJson9465()?.let { put("profitWitness9465", it) }
                put("entryPhase", pos.entryPhase)
                putPrice("entryScore", pos.entryScore)
                putPrice("entryLiquidityUsd", pos.entryLiquidityUsd)
                putPrice("entryMcap", pos.entryMcap)
                put("isPaperPosition", pos.isPaperPosition)
                put("tradingMode", pos.tradingMode)
                put("tradingModeEmoji", pos.tradingModeEmoji)
                put("modeHistory", pos.modeHistory)
                put("lastManagementSwitchAtMs8384", pos.lastManagementSwitchAtMs8384)
                put("positionId8384", pos.positionId8384)
                put("entryPolicySnapshot8384", pos.entryPolicySnapshot8384)
                put("styleHoldMult8384", pos.styleHoldMult8384)
                put("styleTpMult8384", pos.styleTpMult8384)
                put("isTreasuryPosition", pos.isTreasuryPosition)
                put("treasuryTakeProfit", pos.treasuryTakeProfit)
                put("treasuryStopLoss", pos.treasuryStopLoss)
                put("treasuryEntryPrice", pos.treasuryEntryPrice)
                put("isBlueChipPosition", pos.isBlueChipPosition)
                put("isShitCoinPosition", pos.isShitCoinPosition)
                put("entryTakeProfitPct", pos.entryTakeProfitPct)
                put("entryRequiredEdgePct", pos.entryRequiredEdgePct)
                put("entryExpectedEdgePct", pos.entryExpectedEdgePct)
                put("isLongHold", pos.isLongHold)
                put("capitalRecovered", pos.capitalRecovered)
                putPrice("capitalRecoveredSol", pos.capitalRecoveredSol)
                put("profitLocked", pos.profitLocked)
                putPrice("profitLockedSol", pos.profitLockedSol)
                put("isHouseMoney", pos.isHouseMoney)
                putPrice("lockedProfitFloor", pos.lockedProfitFloor)
                put("topUpCount", pos.topUpCount)
                putPrice("topUpCostSol", pos.topUpCostSol)
                put("lastTopUpTime", pos.lastTopUpTime)
                putPrice("lastTopUpPrice", pos.lastTopUpPrice)
                putPrice("partialSoldPct", pos.partialSoldPct)
                put("buildPhase", pos.buildPhase)
                putPrice("targetBuildSol", pos.targetBuildSol)
                putPrice("lastKnownPrice", pos.lastKnownPrice)
                putPrice("lastKnownLiquidity", pos.lastKnownLiquidity)
                putPrice("lastKnownMcap", pos.lastKnownMcap)
                put("savedAt", pos.savedAt)
                put("pendingVerify", pos.pendingVerify) // V5.9.684-FIX
                put("entryPriceSource", pos.entryPriceSource)
                put("entryPoolAddress", pos.entryPoolAddress)
                put("entryDex", pos.entryDex)
                putPrice("entrySupplyAssumed", pos.entrySupplyAssumed)
                put("priceBasisRescaled", pos.priceBasisRescaled)
                putPrice("priceBasisRescaleFactor", pos.priceBasisRescaleFactor)
                put("lastPriceSource", pos.lastPriceSource)
                put("lastPricePoolAddr", pos.lastPricePoolAddr)
                put("lastPriceDex", pos.lastPriceDex)
                put("lastPriceObservedAtMs8521", pos.lastPriceObservedAtMs8521)
            }
            jsonArray.put(json)
        }
        
        prefs?.edit()
            ?.putString(KEY_POSITIONS, jsonArray.toString())
            ?.putLong(KEY_LAST_SAVE, System.currentTimeMillis())
            ?.putInt(KEY_VERSION, CURRENT_VERSION)
            ?.apply()
    }
    
    private fun loadPositionsInternal(): Map<String, PersistedPosition> {
        val json = prefs?.getString(KEY_POSITIONS, null) ?: return emptyMap()
        
        return try {
            val jsonArray = JSONArray(json)
            val result = mutableMapOf<String, PersistedPosition>()
            
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val qty = obj.getPrice("qtyToken")
                val cost = obj.getPrice("costSol")
                val rawEntry = obj.getPrice("entryPrice")
                // USD/token cannot be reconstructed as SOL/token. Missing legacy basis
                // stays unknown until the canonical immutable entry supplies it.
                val (entryPrice, entryPriceSource) = if (rawEntry > 0.0) {
                    rawEntry to obj.optString("entryPriceSource", "")
                } else {
                    0.0 to "RESTORED_ENTRY_BASIS_UNKNOWN_8521"
                }
                val pos = PersistedPosition(
                    mint = obj.getString("mint"),
                    symbol = obj.optString("symbol", "???"),
                    name = obj.optString("name", ""),
                    qtyToken = qty,
                    entryPrice = entryPrice,
                    entryTime = obj.getLong("entryTime"),
                    costSol = cost,
                    highestPrice = obj.getPrice("highestPrice"),
                    lowestPrice = obj.getPrice("lowestPrice"),
                    peakGainPct = obj.getPrice("peakGainPct"),
                    profitWitness9465 = com.lifecyclebot.data.PositionProfitWitness9465.fromJson9465(obj.optJSONObject("profitWitness9465")),
                    entryPhase = obj.optString("entryPhase", ""),
                    entryScore = obj.getPrice("entryScore"),
                    entryLiquidityUsd = obj.getPrice("entryLiquidityUsd"),
                    entryMcap = obj.getPrice("entryMcap"),
                    isPaperPosition = obj.optBoolean("isPaperPosition", false),  // V5.9.252 FIX: default LIVE not paper — old saved positions without this field are on-chain positions
                    tradingMode = obj.optString("tradingMode", "STANDARD"),
                    tradingModeEmoji = obj.optString("tradingModeEmoji", "📈"),
                    modeHistory = obj.optString("modeHistory", ""),
                    lastManagementSwitchAtMs8384 = obj.optLong("lastManagementSwitchAtMs8384", 0L),
                    positionId8384 = obj.optString("positionId8384", ""),
                    entryPolicySnapshot8384 = obj.optString("entryPolicySnapshot8384", ""),
                    styleHoldMult8384 = obj.optDouble("styleHoldMult8384", 1.0).let { if (it.isFinite() && it > 0.0) it else 1.0 },
                    styleTpMult8384 = obj.optDouble("styleTpMult8384", 1.0).let { if (it.isFinite() && it > 0.0) it else 1.0 },
                    isTreasuryPosition = obj.optBoolean("isTreasuryPosition", false),
                    treasuryTakeProfit = obj.optDouble("treasuryTakeProfit", 0.0),
                    treasuryStopLoss = obj.optDouble("treasuryStopLoss", 0.0),
                    treasuryEntryPrice = obj.optDouble("treasuryEntryPrice", 0.0),
                    isBlueChipPosition = obj.optBoolean("isBlueChipPosition", false),
                    isShitCoinPosition = obj.optBoolean("isShitCoinPosition", false),
                    entryTakeProfitPct = obj.optDouble("entryTakeProfitPct", 0.0),
                    entryRequiredEdgePct = obj.optDouble("entryRequiredEdgePct", 0.0),
                    entryExpectedEdgePct = obj.optDouble("entryExpectedEdgePct", 0.0),
                    isLongHold = obj.optBoolean("isLongHold", false),
                    capitalRecovered = obj.optBoolean("capitalRecovered", false),
                    capitalRecoveredSol = obj.getPrice("capitalRecoveredSol"),
                    profitLocked = obj.optBoolean("profitLocked", false),
                    profitLockedSol = obj.getPrice("profitLockedSol"),
                    isHouseMoney = obj.optBoolean("isHouseMoney", false),
                    lockedProfitFloor = obj.getPrice("lockedProfitFloor"),
                    topUpCount = obj.optInt("topUpCount", 0),
                    topUpCostSol = obj.getPrice("topUpCostSol"),
                    lastTopUpTime = obj.optLong("lastTopUpTime", 0L),
                    lastTopUpPrice = obj.getPrice("lastTopUpPrice"),
                    partialSoldPct = obj.getPrice("partialSoldPct"),
                    buildPhase = obj.optInt("buildPhase", 0),
                    targetBuildSol = obj.getPrice("targetBuildSol"),
                    lastKnownPrice = obj.getPrice("lastKnownPrice"),
                    lastKnownLiquidity = obj.getPrice("lastKnownLiquidity"),
                    lastKnownMcap = obj.getPrice("lastKnownMcap"),
                    savedAt = obj.optLong("savedAt", 0L),
                    pendingVerify = obj.optBoolean("pendingVerify", false), // V5.9.684-FIX
                    entryPriceSource = entryPriceSource,
                    entryPoolAddress = obj.optString("entryPoolAddress", ""),
                    entryDex = obj.optString("entryDex", ""),
                    entrySupplyAssumed = obj.getPrice("entrySupplyAssumed"),
                    priceBasisRescaled = obj.optBoolean("priceBasisRescaled", false),
                    priceBasisRescaleFactor = obj.getPrice("priceBasisRescaleFactor", 1.0),
                    lastPriceSource = obj.optString("lastPriceSource", ""),
                    lastPricePoolAddr = obj.optString("lastPricePoolAddr", ""),
                    lastPriceDex = obj.optString("lastPriceDex", ""),
                    lastPriceObservedAtMs8521 = obj.optLong("lastPriceObservedAtMs8521", 0L),
                )
                result[pos.mint] = pos
            }
            
            result
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Failed to parse persisted positions: ${e.message}", e)
            emptyMap()
        }
    }
}
