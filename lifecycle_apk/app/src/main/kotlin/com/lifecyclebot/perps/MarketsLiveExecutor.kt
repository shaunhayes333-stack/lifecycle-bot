package com.lifecyclebot.perps

import com.lifecyclebot.network.SharedHttpClient

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.WalletManager
import com.lifecyclebot.engine.UniversalBridgeEngine
import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SolanaWallet
import com.lifecyclebot.network.SwapQuote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * V5.7.6b: MARKETS LIVE EXECUTOR
 * 
 * Unified live execution engine for all Markets traders:
 * - TokenizedStockTrader
 * - CommoditiesTrader  
 * - MetalsTrader
 * - ForexTrader
 * 
 * Uses Jupiter API for swaps and wallet signing for on-chain execution.
 * 
 * EXECUTION FLOW:
 * 1. Get wallet from WalletManager
 * 2. Convert signal to swap parameters (SOL -> synthetic token or vice versa)
 * 3. Get quote from Jupiter
 * 4. Build transaction
 * 5. Sign and send via wallet
 * 6. Collect trading fee (split 50/50)
 * 7. Return confirmation
 * 
 * NOTE: For tokenized stocks/commodities/metals/forex on Solana, we use
 * Jupiter swaps to synthetic tokens backed by Pyth oracles, similar to
 * how perps work but without leverage on the base layer.
 */
object MarketsLiveExecutor {
    
    private const val TAG = "MarketsLiveExecutor"
    
    // V5.7.7: Trading fee configuration (consistent with Executor.kt and PerpsTraderAI.kt)
    private const val FEE_WALLET_1 = "A8QPQrPwoc7kxhemPxoUQev67bwA5kVUAuiyU8Vxkkpd"
    private const val FEE_WALLET_2 = "82CAPB9HxXKZK97C12pqkWcjvnkbpMLCg2Ex2hPrhygA"
    private const val SPOT_TRADING_FEE_PERCENT = 0.005    // 0.5% for spot trades (1x)
    private const val LEVERAGE_TRADING_FEE_PERCENT = 0.01 // 1.0% for leverage trades (3x+)
    private const val MIN_FEE_SOL = 0.0001                // Minimum fee to send
    
    // Jupiter API instance
    private var jupiterApi: JupiterApi? = null
    
    // Stats
    private val totalExecutions = AtomicInteger(0)
    private val successfulExecutions = AtomicInteger(0)
    private val failedExecutions = AtomicInteger(0)
    private val lastExecutionTime = AtomicLong(0)
    private var totalFeesCollectedSol = 0.0
    
    // Constants
    private const val SOL_MINT = "So11111111111111111111111111111111111111112"
    private const val USDC_MINT = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    // V5.9.104: hard slippage ceiling for ALL perps-family live swaps
    private const val MAX_SLIPPAGE_BPS = 500   // 5% — matches Executor.kt memecoin cap

    // V5.0.7690 — operator: "48 opens failed in 15 minutes, retrying every ~20s,
    // every failure preceded by a real SOL->USDC funding swap that DID land."
    // Root cause: BotService's COPY_PERPS side-trade (and every other caller of
    // executeFlashTradePerps) calls this on every signal with no memory of a
    // prior failure, so a market Flash keeps rejecting gets re-funded and
    // re-attempted every cycle, burning real SOL into USDC on every try. This
    // same pattern was already called out once (V5.0.7320: "47 in ten minutes
    // on a 0.38 SOL wallet") without ever gaining a backoff. Keyed by symbol so
    // one bad market cannot starve the others, and checked BEFORE the funding
    // swap so a backed-off symbol burns nothing while it waits.
    private const val FLASH_OPEN_FAILURE_BACKOFF_MS = 15 * 60 * 1000L
    private val flashOpenBackoffUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * V5.0.7132 — a Markets open must name its own asset class.
     *
     * `CanonicalPositionAuthority6441.openPosition` defaults `assetClass` to
     * SOLANA_TOKEN. Every open in this file omitted it, so a tokenised stock,
     * an FX pair, a metal and a commodity all entered the book claiming to be
     * a Solana memecoin, and the cross-asset mark router dispatched them to the
     * Birdeye / DexScreener / pump.fun path — the exact contamination
     * AssetClass was introduced (6592) to make impossible.
     */
    private fun assetClass7132(market: PerpsMarket): com.lifecyclebot.engine.truth.AssetClass = when {
        market.isStock -> com.lifecyclebot.engine.truth.AssetClass.STOCK
        market.isMetal -> com.lifecyclebot.engine.truth.AssetClass.METAL
        market.isCommodity -> com.lifecyclebot.engine.truth.AssetClass.COMMODITY
        market.isForex -> com.lifecyclebot.engine.truth.AssetClass.FOREX
        market.isCrypto -> com.lifecyclebot.engine.truth.AssetClass.CRYPTO_ALT
        else -> com.lifecyclebot.engine.truth.AssetClass.UNKNOWN
    }

    /**
     * V5.0.7132 — the USD basis for a Markets open.
     *
     * `entryPriceUsd` also defaulted (to 0.0), and every runtime OPEN consumer
     * refuses a canonical row without a positive USD entry
     * (QuantityInvariantAuthority6500.check → canonical_economic_or_entry_
     * invalid). A row opened without one is held in the wallet with real
     * capital and is invisible to the panel, the hero totals, the exposure
     * figure and the exit router — permanently.
     *
     * Derived through the same authority the live meme path uses, so the
     * economic notional invariant holds by construction. The caller's market
     * mark is the fallback when SOL/USD is not yet witnessed.
     */
    private fun entryUsd7132(costSol: Double, qtyUi: Double, callerMarkUsd: Double): Pair<Double, String> {
        val derived = try {
            com.lifecyclebot.engine.truth.EntryPriceIntegrityAuthority6405.deriveTrustedEntryUsd(
                costSol = costSol,
                qtyUi = qtyUi,
                knownSolUsd = try { WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 },
            )
        } catch (_: Throwable) { null }
        return if (derived != null) derived.usdPerToken to derived.source
        else callerMarkUsd to "MARKETS_CALLER_MARK_7132"
    }

    private fun configuredSlippageBps(): Int {
        val ctx = com.lifecyclebot.AATEApp.appContextOrNull() ?: return 100
        return try {
            val cfg = com.lifecyclebot.data.ConfigStore.load(ctx)
            cfg.slippageBps.coerceIn(10, MAX_SLIPPAGE_BPS)
        } catch (_: Exception) { 100 }
    }

    // ═══════════════════════════════════════════════════════════════════
    // V5.9.105: POST-SWAP TOKEN VERIFICATION
    // Same class of fix as Executor.kt phantom guard (V5.9.102). On Alt /
    // Forex / Metals / Commodities / Stocks live paths, a Jupiter swap can
    // return a valid signature but deliver 0 tokens (rug / pool drain /
    // MEV sandwich). Previously we recorded a phantom position and kept
    // burning tx fees trying to "manage" it. Now: poll the on-chain
    // balance of the target mint. If it didn't increase, we return null
    // so the caller never records the phantom.
    //
    // Poll strategy: 3 polls × 4s = up to 12s. On RPC error, keep polling
    // (inconclusive != phantom — never wipe on error alone).
    // ═══════════════════════════════════════════════════════════════════
    private fun readTokenUi(wallet: SolanaWallet, mint: String): Double? {
        return try {
            wallet.getTokenAccountsWithDecimalsBounded()[mint]?.first ?: 0.0
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "  RPC read failed for ${mint.take(6)}…: ${e.message}")
            null  // null = inconclusive (RPC error), not zero
        }
    }

    /**
     * Verify a BUY actually delivered tokens on-chain. Returns true if
     * the target mint balance increased by at least minDelta above the
     * pre-swap snapshot.
     *
     * Returns false ONLY when ALL polls returned a definitive 0-delta
     * reading (no RPC errors). On any inconclusive result we return true
     * and log a warning — the position will be adopted later by
     * StartupReconciler rather than wiped silently.
     */
    private suspend fun verifyBuyDelivered(
        wallet: SolanaWallet,
        targetMint: String,
        balanceBefore: Double,
        symbol: String,
        minDelta: Double = 0.0,
    ): Boolean {
        val maxPolls = 3
        val pollIntervalMs = 4_000L
        var anyRpcError = false
        for (attempt in 1..maxPolls) {
            kotlinx.coroutines.delay(pollIntervalMs)
            val now = readTokenUi(wallet, targetMint)
            if (now == null) {
                anyRpcError = true
                continue
            }
            val delta = now - balanceBefore
            if (delta > minDelta) {
                ErrorLogger.info(
                    TAG,
                    "  ✅ POST-BUY OK: $symbol | +${"%.6f".format(delta)} tokens confirmed on-chain (poll $attempt/$maxPolls)"
                )
                return true
            }
        }
        return if (anyRpcError) {
            ErrorLogger.warn(
                TAG,
                "  ⚠️ POST-BUY INCONCLUSIVE: $symbol — RPC errors masked verification. Treating as delivered so reconciler can adopt."
            )
            true  // inconclusive → let StartupReconciler / periodic loop adopt
        } else {
            ErrorLogger.warn(
                TAG,
                "  🚨 PHANTOM BUY: $symbol — 0 tokens delivered after ${maxPolls * pollIntervalMs / 1000}s. Discarding."
            )
            false
        }
    }

    /**
     * Verify a SELL actually reduced the holding. Returns true if the
     * input mint balance decreased by at least minDelta.
     *
     * Same inconclusive-on-error policy as verifyBuyDelivered — we do
     * NOT want to double-sell because an RPC blip hid the burn.
     */
    private suspend fun verifySellExecuted(
        wallet: SolanaWallet,
        inputMint: String,
        balanceBefore: Double,
        symbol: String,
        minDelta: Double = 0.0,
    ): Boolean {
        val maxPolls = 3
        val pollIntervalMs = 4_000L
        var anyRpcError = false
        for (attempt in 1..maxPolls) {
            kotlinx.coroutines.delay(pollIntervalMs)
            val now = readTokenUi(wallet, inputMint)
            if (now == null) {
                anyRpcError = true
                continue
            }
            val delta = balanceBefore - now
            if (delta > minDelta) {
                ErrorLogger.info(
                    TAG,
                    "  ✅ POST-SELL OK: $symbol | -${"%.6f".format(delta)} tokens burned on-chain (poll $attempt/$maxPolls)"
                )
                return true
            }
        }
        return if (anyRpcError) {
            ErrorLogger.warn(
                TAG,
                "  ⚠️ POST-SELL INCONCLUSIVE: $symbol — RPC errors masked verification. Trusting tx sig."
            )
            true
        } else {
            ErrorLogger.warn(
                TAG,
                "  🚨 PHANTOM SELL: $symbol — balance unchanged after ${maxPolls * pollIntervalMs / 1000}s. Tx landed but no burn detected."
            )
            false
        }
    }
    
    /**
     * Initialize with Jupiter API key (optional)
     */
    fun init(apiKey: String = "") {
        jupiterApi = JupiterApi(apiKey)
        ErrorLogger.info(TAG, "MarketsLiveExecutor INITIALIZED")
    }
    
    /**
     * Execute a LIVE market trade
     * 
     * @param market The market to trade
     * @param direction LONG or SHORT
     * @param sizeSol Position size in SOL
     * @param leverage Leverage multiplier (1x for spot, 3x+ for leverage)
     * @param priceUsd Current price in USD
     * @param traderType Which trader is executing (for logging)
     * @return Pair<Boolean, String?> - (success, txSignature)
     */
    enum class FillState6486 { CONFIRMED, PENDING_PROOF, FAILED }
    data class MarketsFill6486(
        val state: FillState6486,
        val positionId: String,
        val signature: String?,
        val route: String,
        val targetMint: String,
        val filledQtyRaw: java.math.BigInteger,
        val decimals: Int,
        val principalSol: Double,
        val feeSol: Double,
        val proofState: String,
        val flashPositionKey: String? = null,
        val reason: String = "",
    ) { val confirmed: Boolean get() = state == FillState6486.CONFIRMED }

    suspend fun executeLiveTradeProof6486(
        positionId: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
        leverage: Double,
        priceUsd: Double,
        traderType: String = "Markets",
        // V5.0.7914 — Cortex Phase 0 (Cross-asset F1): the sealed ticket this order
        // executes. When given, an order larger than the ticket's resolved size, or a
        // ticket that is not an FDG BUY, is refused here at the executor.
        sealedIntent7914: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent? = null,
    ): MarketsFill6486 = withContext(Dispatchers.IO) {
        sealedIntent7914?.let { t ->
            val why = ticketRefusal7914(t, sizeSol) ?: spotScaleRefusal8418(t, market, sizeSol, leverage)
            if (why != null) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(why) } catch (_: Throwable) {}
                return@withContext MarketsFill6486(FillState6486.FAILED, positionId, null, "NONE", "",
                    java.math.BigInteger.ZERO, 0, sizeSol, 0.0, why, reason = why)
            }
        }
        val wallet = WalletManager.getWallet()
            ?: return@withContext MarketsFill6486(FillState6486.FAILED, positionId, null, "NONE", "",
                java.math.BigInteger.ZERO, 0, sizeSol, 0.0, "NO_WALLET", reason = "No wallet")
        val walletAddress = wallet.publicKeyB58 ?: ""
        val targetMint = if (market.isCrypto) {
            com.lifecyclebot.perps.crypto.CryptoWrappedAssetMapper.resolveWrappedMint(market.symbol)
        } else TokenizedAssetRegistry.mintFor(market.symbol)
        val preTarget = if (targetMint != null) try {
            wallet.getTokenAccountsWithDecimalsBounded()[targetMint]
        } catch (_: Throwable) { null } else null
        val core = executeLiveTradeCore6486(market, direction, sizeSol, leverage, priceUsd, traderType)
        val sig = core.second
        if (!core.first || sig.isNullOrBlank()) {
            return@withContext MarketsFill6486(FillState6486.FAILED, positionId, sig, "NONE", targetMint ?: "",
                java.math.BigInteger.ZERO, preTarget?.second ?: 0, sizeSol, sizeSol * if (leverage <= 1.0) SPOT_TRADING_FEE_PERCENT else LEVERAGE_TRADING_FEE_PERCENT,
                "EXECUTION_FAILED", reason = "Route did not return a signature")
        }

        // A Flash request may transparently degrade to spot. Target delta wins route attribution.
        var qty = java.math.BigInteger.ZERO
        var decimals = preTarget?.second ?: 0
        var proof = ""
        if (targetMint != null) {
            try {
                val parsed = com.lifecyclebot.engine.execution.TxParseHelper.parseAll(wallet, sig)
                val d = parsed?.tokenDeltas?.get(targetMint)
                if (d != null && d.rawDelta.signum() > 0) {
                    qty = d.rawDelta
                    decimals = d.decimals
                    proof = "TX_META_TARGET_DELTA"
                }
            } catch (_: Throwable) {}
            if (qty.signum() <= 0) {
                val post = try { wallet.getTokenAccountsWithDecimalsBounded()[targetMint] } catch (_: Throwable) { null }
                val deltaUi = (post?.first ?: 0.0) - (preTarget?.first ?: 0.0)
                if (post != null && deltaUi > 0.0) {
                    decimals = post.second
                    qty = java.math.BigDecimal.valueOf(deltaUi).movePointRight(decimals).toBigInteger()
                    proof = "WALLET_TARGET_DELTA"
                }
            }
        }
        val principal = if (!market.isCrypto && leverage > 1.0) sizeSol * leverage else sizeSol
        val fee = sizeSol * if (leverage <= 1.0) SPOT_TRADING_FEE_PERCENT else LEVERAGE_TRADING_FEE_PERCENT
        if (qty.signum() > 0 && targetMint != null) {
            val qtyUi7132 = try {
                qty.toBigDecimal().movePointLeft(decimals.coerceIn(0, 18)).toDouble()
            } catch (_: Throwable) { 0.0 }
            val (spotEntryUsd7132, spotEntrySource7132) = entryUsd7132(principal, qtyUi7132, priceUsd)
            val mutation = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPosition(
                idempotencyKey = "MARKETS6486:OPEN:$positionId:$sig", positionId = positionId,
                mint = targetMint, symbol = market.symbol, lane = traderType.uppercase(), runId = sig,
                entryCostSol = principal, openedQtyRaw = qty, tokenDecimals = decimals,
                feesSol = fee, paperMode = false,
                entryPriceUsd = spotEntryUsd7132,
                entryPriceSource = spotEntrySource7132,
                assetClass = assetClass7132(market),
            )
            val accepted = mutation == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.APPLIED ||
                mutation == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.DUPLICATE
            return@withContext MarketsFill6486(if (accepted) FillState6486.CONFIRMED else FillState6486.FAILED,
                positionId, sig, "SPOT", targetMint, qty, decimals, principal, fee,
                proof.ifBlank { "TARGET_DELTA_UNPROVED" }, reason = if (accepted) "" else "Canonical live open rejected: $mutation").also { fill ->
                    if (accepted && sealedIntent7914 != null) try {
                        com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.bindConfirmedMarketLearning8372(
                            sealedIntent7914, fill, market.symbol)
                    } catch (_: Throwable) {}
                }
        }

        if (market.isCrypto && leverage > 1.0 && walletAddress.isNotBlank()) {
            repeat(4) { attempt ->
                if (attempt > 0) kotlinx.coroutines.delay(1_500L * attempt)
                val key = findFlashPositionKey(walletAddress, market.symbol, direction)
                if (!key.isNullOrBlank()) {
                    val syntheticQty = java.math.BigInteger.valueOf(1_000_000_000L)
                    val syntheticMint = "flash:${market.symbol}:${direction.name}"
                    // The Flash unit is one synthetic token at 9 decimals, so
                    // its USD basis is the principal, not the underlying's mark
                    // — passing priceUsd here would put the implied SOL price
                    // far outside the physical band and break the invariant.
                    val (flashEntryUsd7132, flashEntrySource7132) = entryUsd7132(principal, 1.0, principal)
                    val mutation = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPosition(
                        "MARKETS6486:OPEN:$positionId:$sig", positionId, syntheticMint, market.symbol,
                        traderType.uppercase(), sig, principal, syntheticQty, 9, fee, false,
                        entryPriceUsd = flashEntryUsd7132,
                        entryPriceSource = flashEntrySource7132,
                        assetClass = com.lifecyclebot.engine.truth.AssetClass.PERPS,
                    )
                    val accepted = mutation == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.APPLIED ||
                        mutation == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.DUPLICATE
                    return@withContext MarketsFill6486(if (accepted) FillState6486.CONFIRMED else FillState6486.FAILED,
                        positionId, sig, "FLASH_PERPS", syntheticMint, syntheticQty, 9, principal, fee,
                        "FLASH_POSITION_ACCOUNT_CONFIRMED", flashPositionKey = key,
                        reason = if (accepted) "" else "Canonical Flash open rejected: $mutation").also { fill ->
                            if (accepted && sealedIntent7914 != null) try {
                                com.lifecyclebot.engine.truth.CanonicalEntryAuthority6551.bindConfirmedMarketLearning8372(
                                    sealedIntent7914, fill, market.symbol)
                            } catch (_: Throwable) {}
                        }
                }
            }
        }
        try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPosition(
                "MARKETS6486:PENDING:$positionId:$sig", positionId,
                targetMint ?: "pending:${market.symbol}", market.symbol, traderType.uppercase(), sig,
                principal, java.math.BigInteger.ZERO, decimals, fee, false,
                // A PENDING_ENTRY row carries no fill yet, so its basis is the
                // caller's mark. The class is still known and must be recorded,
                // or the promotion inherits SOLANA_TOKEN.
                entryPriceUsd = priceUsd,
                entryPriceSource = "MARKETS_PENDING_CALLER_MARK_7132",
                assetClass = assetClass7132(market),
            )
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKETS_LIVE_PENDING_PROOF_6486")
        } catch (_: Throwable) {}
        MarketsFill6486(FillState6486.PENDING_PROOF, positionId, sig, "UNKNOWN", targetMint ?: "",
            java.math.BigInteger.ZERO, decimals, principal, fee, "SIGNATURE_ONLY_PENDING",
            reason = "Signature exists but neither target delta nor Flash position is proved")
    }

    /**
     * V5.0.7914/7918 — Phase 0 seal: the order a sealed execution ticket may
     * carry. Null = allowed; otherwise the named refusal. Used by every
     * cross-asset live dispatcher (markets, stocks, crypto alts).
     */
    /**
     * V5.0.8418 — leveraged tokenized trades go through the sealed ticket too: the ticket's
     * sealed notional (margin × sealed spot multiple) must equal what this executor submits
     * (sizeSol × the SPOT multiple it applies) and what it records as canonical principal.
     */
    fun spotScaleRefusal8418(
        t: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent, market: PerpsMarket, sizeSol: Double, leverage: Double,
    ): String? {
        val factor = com.lifecyclebot.engine.truth.SpotScale8418.factor(market.isCrypto, leverage)
        val submitted = sizeSol * factor
        val recorded = if (!market.isCrypto && leverage > 1.0) sizeSol * leverage else sizeSol
        return if (com.lifecyclebot.engine.truth.SizeTriple8418.check("MARKETS_SPOT_SCALE", t.sealedSpotNotionalSol8418, submitted, recorded)) null
        else "SIZE_TRIPLE_MISMATCH_8418_MARKETS_SPOT_SCALE"
    }

    fun ticketRefusal7914(t: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent, sizeSol: Double): String? = when {
        !t.fdgAllowed || t.hardNoReasons.isNotEmpty() -> "EXECUTION_TICKET_NOT_ALLOWED_7914"
        !t.resolvedSize.isFinite() || t.resolvedSize <= 0.0 -> "EXECUTION_TICKET_INVALID_SIZE_7914"
        !sizeSol.isFinite() || sizeSol > t.resolvedSize * (1.0 + 1e-6) + 1e-9 -> "EXECUTION_SIZE_ABOVE_TICKET_7914"
        else -> null
    }

    @Deprecated("Use executeLiveTradeProof6486; Boolean results discard fill truth")
    suspend fun executeLiveTrade(
        market: PerpsMarket, direction: PerpsDirection, sizeSol: Double, leverage: Double,
        priceUsd: Double, traderType: String = "Markets",
    ): Pair<Boolean, String?> {
        val syntheticId = "LEGACY_MARKETS:${traderType}:${market.symbol}:${System.currentTimeMillis()}"
        val fill = executeLiveTradeProof6486(syntheticId, market, direction, sizeSol, leverage, priceUsd, traderType)
        return Pair(fill.confirmed, fill.signature)
    }

    private suspend fun executeLiveTradeCore6486(
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
        leverage: Double,
        priceUsd: Double,
        traderType: String = "Markets",
    ): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        
        totalExecutions.incrementAndGet()
        
        // V5.7.7: Determine fee rate based on leverage
        val feePercent = if (leverage <= 1.0) SPOT_TRADING_FEE_PERCENT else LEVERAGE_TRADING_FEE_PERCENT
        val feeAmountSol = sizeSol * feePercent
        
        ErrorLogger.info(TAG, "LIVE TRADE: $traderType | ${direction.emoji} ${market.symbol}")
        ErrorLogger.info(TAG, "  Size: ${sizeSol.fmt(4)} SOL | Leverage: ${leverage.fmt(1)}x | Price: \$${priceUsd.fmt(2)}")
        ErrorLogger.info(TAG, "  Fee: ${feeAmountSol.fmt(6)} SOL (${(feePercent * 100).fmt(1)}%)")

        // V5.9.495p — wire crypto-trader BUY into LiveTradeLogStore so the
        // operator's "🔬 Live Forensics" view shows end-to-end crypto-alt
        // BUY activity (entry attempt, broadcast, success/failure).
        // V5.9.495z22 (item C): NEVER use the symbol as a mint placeholder.
        // The screenshot bug "mint: FLOKI...FLOKI" was the symbol leaking
        // through this fallback. If no on-chain mint is registered we keep
        // the forensics mint blank — the timeline still groups by tradeKey
        // so the row stays useful, but no caller will mistake the symbol
        // for an addressable mint downstream.
        val resolvedMint: String? = try {
            com.lifecyclebot.perps.crypto.CryptoWrappedAssetMapper.resolveWrappedMint(market.symbol)
                ?.takeIf { com.lifecyclebot.engine.execution.MintIntegrityGate.isLikelyMint(it) }
        } catch (_: Throwable) { null }
        val forensicsMint = resolvedMint ?: ""
        val forensicsKey = com.lifecyclebot.engine.LiveTradeLogStore.keyFor(forensicsMint, System.currentTimeMillis())
        com.lifecyclebot.engine.LiveTradeLogStore.log(
            tradeKey = forensicsKey,
            mint = forensicsMint,
            symbol = market.symbol,
            side = "BUY",
            phase = com.lifecyclebot.engine.LiveTradeLogStore.Phase.BUY_QUOTE_TRY,
            message = "🪙 ${traderType} ${direction.emoji} ${"%.4f".format(sizeSol)}◎ × ${"%.1fx".format(leverage)} @ $${"%.4f".format(priceUsd)}",
            solAmount = sizeSol,
            priceUsd = priceUsd,
            traderTag = "PERPS_${traderType.uppercase()}",
        )
        
        // Step 1: Get wallet
        val wallet: SolanaWallet?
        val walletAddress: String?
        
        try {
            wallet = WalletManager.getWallet()
            walletAddress = wallet?.publicKeyB58
            
            if (wallet == null || walletAddress.isNullOrEmpty()) {
                ErrorLogger.warn(TAG, "No wallet connected - cannot execute LIVE trade")
                failedExecutions.incrementAndGet()
                return@withContext Pair(false, null)
            }
            
            // V5.9.310: Balance check — UniversalBridgeEngine can use USDC/other tokens as capital,
            // so we only need enough SOL to cover tx fees + rent + fee collection (not full sizeSol).
            // Full capital check happens inside UniversalBridgeEngine.prepareCapital().
            val balance = wallet.getSolBalance()
            val minSolRequired = feeAmountSol + 0.015  // tx fees + ATA rent + fee send buffer
            if (balance < minSolRequired) {
                // Check if wallet has enough total value via UniversalBridgeEngine scan
                // If SOL is critically low even for fees, we can't proceed
                val totalUsdValue = try {
                    com.lifecyclebot.engine.UniversalBridgeEngine.scanWalletCapacity(wallet).totalUsdValue
                } catch (_: Exception) { 0.0 }
                val solPriceUsd = com.lifecyclebot.engine.SolUsd8418.liveOrRefuse("MARKETS_CAPITAL_CHECK")
                if (solPriceUsd == null) {
                    failedExecutions.incrementAndGet()
                    return@withContext Pair(false, null)
                }
                val totalSolEquiv = totalUsdValue / solPriceUsd
                if (totalSolEquiv < sizeSol * 0.5) {
                    ErrorLogger.warn(TAG, "Insufficient capital: ${balance.fmt(4)} SOL (total wallet ~${totalSolEquiv.fmt(3)} SOL equiv) for ${sizeSol.fmt(4)} SOL trade")
                    failedExecutions.incrementAndGet()
                    return@withContext Pair(false, null)
                }
                if (balance < 0.005) {
                    ErrorLogger.warn(TAG, "SOL critically low (${balance.fmt(4)}) — cannot cover tx fees")
                    failedExecutions.incrementAndGet()
                    return@withContext Pair(false, null)
                }
                ErrorLogger.info(TAG, "  Low SOL (${balance.fmt(4)}) but wallet has ~\$${totalUsdValue.fmt(2)} — proceeding via UniversalBridge")
            }
            
            ErrorLogger.info(TAG, "  Wallet: ${walletAddress.take(8)}... | Balance: ${balance.fmt(4)} SOL")
            
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Wallet access error: ${e.message}", e)
            failedExecutions.incrementAndGet()
            return@withContext Pair(false, null)
        }
        
        // Step 2: Determine execution strategy based on market type
        // V5.9.16: Real tokenized asset routing. For non-crypto markets we look
        // up the real on-chain mint via TokenizedAssetRegistry.
        // V5.9.45: Crypto now also routes via Jupiter SPOT swap (leverage<=1)
        // instead of the dead Jupiter Perps v2 endpoint. For leveraged crypto
        // trades with no mint available we fall back to SPOT at 1x leverage
        // and log a warning — the user explicitly wants live execution over
        // silent failure.
        val txSignature = when {
            market.isCrypto -> {
                // Resolve Solana mint for the crypto symbol
                val mint = com.lifecyclebot.perps.crypto.CryptoWrappedAssetMapper.resolveWrappedMint(market.symbol)

                when {
                    leverage > 1.0 -> {
                        // V5.9.230: Jupiter Perps v2 is dead. Route to Flash.trade perps API
                        // which is active on Solana mainnet (SOL, BTC, ETH, etc.).
                        // For symbols not supported on Flash, degrade to SPOT (transparent).
                        executeFlashTradePerps(wallet, walletAddress, market, direction, sizeSol, leverage, forensicsKey, forensicsMint)
                    }
                    mint != null -> executeCryptoSpotSwap(wallet, walletAddress, market, direction, sizeSol, mint)
                    else -> {
                        // V5.9.310: No static mint — try UniversalBridgeEngine two-hop route.
                        // Routes SOL→USDC→target via Jupiter. Covers entire Solana DeFi universe:
                        // any token with Jupiter liquidity is reachable even without a cached mint.
                        ErrorLogger.info(TAG, "🌉 No static mint for ${market.symbol} — trying UniversalBridge two-hop")
                        executeCryptoViaBridge(wallet, walletAddress, market, direction, sizeSol)
                    }
                }
            }

            market.isStock || market.isCommodity || market.isMetal || market.isForex -> {
                // V5.9.477 — SPOT-SCALE LEVERAGE for non-crypto markets.
                //
                // Operator chose option (a): real economic exposure via
                // scaled-spot, no phantom P&L multipliers. Solana has no
                // on-chain perps DEX for stocks / forex / metals /
                // commodities — Drift / Jupiter Perps / Mango / Adrena /
                // Zeta are crypto-only, and Backed Finance xStocks / PAXG
                // / EURC / SLVx are SPOT-only SPL tokens.
                //
                // Approach: when a trader asks for Nx leverage with sizeSol
                // margin, open a SPOT position of size (sizeSol × N). The
                // wallet temporarily commits Nx capital. On close, wallet
                // receives Nx × (1 + priceDiff) back. Net wallet change =
                // sizeSol × N × priceDiff = exactly what the trader's P&L
                // formula `priceDiff × leverage × 100 / 100 × sizeSol`
                // predicts on `sizeSol` margin. Honest, no synthetic
                // multipliers, no phantom funding fees. Zero liquidation
                // risk beyond the principal we put in.
                //
                // If the wallet doesn't have enough liquid SOL for the
                // scaled size, we REJECT the trade — better to skip than
                // silently downgrade (would create a tracker / wallet
                // mismatch where the trader thinks it has 3x exposure but
                // only got 1x).
                val mint = TokenizedAssetRegistry.mintFor(market.symbol)
                if (mint == null) {
                    // No verified on-chain route for this symbol. Do NOT execute a
                    // fake/proxy trade — that would silently move funds without
                    // real market exposure.
                    ErrorLogger.warn(TAG,
                        "⛔ LIVE skipped for ${market.symbol}: no on-chain route. " +
                        "Register a real Solana mint via TokenizedAssetRegistry.register() to enable live trading.")
                    null
                } else if (leverage > 1.0) {
                    // V5.0.8802 (GPT's audit of 8800, verified): "spot-scale leverage" bought leverage x the tokens with
                    // leverage x the capital — no margin, just a bigger spot position. A tokenized share is spot: 1x only.
                    // Stock leverage is a HIP-3 perp on the Hyperliquid desk.
                    ErrorLogger.warn(TAG, "⛔ ${market.symbol}: tokenized spot has no leverage (${"%.1fx".format(leverage)} refused)")
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TOKENIZED_SPOT_HAS_NO_LEVERAGE_8802") } catch (_: Throwable) {}
                    null
                } else {
                    // SPOT 1x — no scaling needed
                    executeTokenizedAssetTrade(wallet, walletAddress, market, direction, sizeSol, mint)
                }
            }

            else -> {
                ErrorLogger.warn(TAG, "Unknown market type for ${market.symbol}")
                null
            }
        }

        if (txSignature != null) {
            collectTradingFee(wallet, feeAmountSol, market.symbol, "OPEN")
            successfulExecutions.incrementAndGet()
            lastExecutionTime.set(System.currentTimeMillis())
            ErrorLogger.info(TAG, "LIVE TRADE SUCCESS: ${txSignature.take(24)}")
            // V5.9.495p — forensics: BUY confirmed
            com.lifecyclebot.engine.LiveTradeLogStore.log(
                tradeKey = forensicsKey,
                mint = forensicsMint,
                symbol = market.symbol,
                side = "BUY",
                phase = com.lifecyclebot.engine.LiveTradeLogStore.Phase.BUY_VERIFIED_LANDED,
                message = "✅ tx=${txSignature.take(20)}…",
                sig = txSignature,
                solAmount = sizeSol,
                traderTag = "PERPS_${traderType.uppercase()}",
            )
            return@withContext Pair(true, txSignature)
        } else {
            failedExecutions.incrementAndGet()
            // V5.9.495z30 — Replace the generic "no tx (mint missing, bridge
            // fail, or insufficient SOL)" message with a structured diagnostic
            // so route-discovery vs real-execution failures are not conflated.
            // For crypto markets, CryptoUniverseExecutor classifies the route
            // BEFORE we get here — by the time we log BUY_FAILED, we know an
            // actual tx was attempted. So this message can now be honest.
            val diagCode = if (market.isCrypto) {
                com.lifecyclebot.perps.crypto.CryptoUniverseDiagCodes.TX_BUILD_FAILED
            } else {
                "MARKET_TX_BUILD_FAILED"
            }
            ErrorLogger.warn(TAG, "[$diagCode] LIVE TRADE FAILED for ${market.symbol}")
            com.lifecyclebot.engine.LiveTradeLogStore.log(
                tradeKey = forensicsKey,
                mint = forensicsMint,
                symbol = market.symbol,
                side = "BUY",
                phase = com.lifecyclebot.engine.LiveTradeLogStore.Phase.BUY_FAILED,
                message = if (market.isCrypto && leverage > 1.0)
                    "❌ [$diagCode] ${traderType} ${market.symbol} — Flash perps open returned no signature; collateral funding is a separate transaction, see funding events."
                else "❌ [$diagCode] ${traderType} ${market.symbol} — Jupiter/Bridge tx returned no signature.",
                solAmount = sizeSol,
                traderTag = "PERPS_${traderType.uppercase()}",
            )
            return@withContext Pair(false, null)
        }
    }
    
    /**
     * V5.7.7: Collect trading fee (split 50/50 between two wallets)
     */
    suspend fun collectTradingFeePublic(wallet: com.lifecyclebot.network.SolanaWallet, feeAmountSol: Double, symbol: String, tradeAction: String) {
        try { collectTradingFee(wallet, feeAmountSol, symbol, tradeAction) } catch (_: Exception) {}
    }

    private suspend fun collectTradingFee(
        wallet: SolanaWallet,
        feeAmountSol: Double,
        symbol: String,
        tradeAction: String
    ) {
        if (feeAmountSol < MIN_FEE_SOL) {
            ErrorLogger.debug(TAG, "Fee too small to collect: ${feeAmountSol.fmt(6)} SOL")
            return
        }
        
        try {
            val feeWallet1 = feeAmountSol * 0.5
            val feeWallet2 = feeAmountSol * 0.5

            // V5.0.3946 — CORE FEE POOL ALIGNMENT.
            // Markets/perps used to send each fee share immediately, or enqueue
            // failed/tiny sends directly into FeeRetryQueue. That bypassed the
            // V5.0.3920 pooled-fee architecture used by meme trades and recreated
            // the exact micro-transfer problem the accumulator was built to solve.
            // Accrue both shares into the shared per-destination FeeAccumulator;
            // BotService flushes buckets once per live scan cycle when they cross
            // the threshold. This makes all live trading tools/traders use the
            // same pooled-send path instead of per-trade fee TX spam.
            // V5.0.7124 — SELF-REDIRECT, which this path never had.
            // Executor.sendFeeSplit has resolved a self-addressed fee wallet to
            // the other one since V5.9.1504. This path passed FEE_WALLET_1 raw,
            // so if the operator's trading wallet ever equals a fee wallet, the
            // markets/perps share was accrued into a bucket that
            // FeeAccumulator.tryFlush can never send — stranded for the life of
            // the install, growing, invisible. Same resolver, same meaning: if a
            // destination is self, use the other one; if both are self, skip
            // cleanly rather than bank an unpayable share.
            val selfPk7124 = try { wallet.publicKeyB58 } catch (_: Throwable) { "" }
            fun dest7124(primary: String, fallback: String): String? = when {
                !primary.equals(selfPk7124, false) -> primary
                !fallback.equals(selfPk7124, false) -> fallback
                else -> null
            }
            var accruedAny = false
            if (feeWallet1 >= MIN_FEE_SOL) {
                val d1 = dest7124(FEE_WALLET_1, FEE_WALLET_2)
                if (d1 == null) {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKETS_FEE_SKIPPED_BOTH_WALLETS_SELF_7124")
                } else {
                    try {
                        com.lifecyclebot.engine.FeeAccumulator.accrue(d1, feeWallet1, "markets_${tradeAction}_w1")
                        accruedAny = true
                    } catch (e: Exception) {
                        ErrorLogger.warn(TAG, "  Fee wallet 1 pool failed: ${e.message}")
                        try { com.lifecyclebot.engine.FeeRetryQueue.enqueue(d1, feeWallet1, "markets_${tradeAction}_w1_pool_fail") } catch (_: Exception) {}
                    }
                }
            }
            if (feeWallet2 >= MIN_FEE_SOL) {
                val d2 = dest7124(FEE_WALLET_2, FEE_WALLET_1)
                if (d2 == null) {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKETS_FEE_SKIPPED_BOTH_WALLETS_SELF_7124")
                } else {
                    try {
                        com.lifecyclebot.engine.FeeAccumulator.accrue(d2, feeWallet2, "markets_${tradeAction}_w2")
                        accruedAny = true
                    } catch (e: Exception) {
                        ErrorLogger.warn(TAG, "  Fee wallet 2 pool failed: ${e.message}")
                        try { com.lifecyclebot.engine.FeeRetryQueue.enqueue(d2, feeWallet2, "markets_${tradeAction}_w2_pool_fail") } catch (_: Exception) {}
                    }
                }
            }
            if (accruedAny) {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKETS_FEE_ACCUMULATED") } catch (_: Throwable) {}
                totalFeesCollectedSol += feeAmountSol
                ErrorLogger.info(TAG, "💸 MARKETS FEE POOLED ($tradeAction $symbol): ${feeAmountSol.fmt(6)} SOL accrued for batched flush")
            }
            
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "Fee collection error: ${e.message}")
        }
    }
    
    /**
     * Execute a tokenized stock trade via Jupiter swaps
     * 
     * For tokenized stocks, we swap SOL to a synthetic token that tracks
     * the stock price via Pyth oracles. This is how platforms like
     * Drift Protocol and Parcl handle tokenized assets.
     */


    /**
     * Execute a commodity trade
     */


    /**
     * Execute a metal trade
     */


    /**
     * Execute a forex trade
     */

    
    /**
     * Execute a crypto perp trade
     */
    private suspend fun executeCryptoTrade(
        wallet: SolanaWallet,
        walletAddress: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
        priceUsd: Double,
    ): String? {
        ErrorLogger.info(TAG, "  Executing CRYPTO trade: ${market.symbol}")
        
        // For crypto, use JupiterPerps for actual perps execution
        return try {
            val order = JupiterPerps.openPosition(
                market = market,
                direction = direction,
                sizeSol = sizeSol,
                leverage = 1.0,
                isPaper = false,
            )
            order.txSignature
        } catch (e: Exception) {
            ErrorLogger.error(TAG, "Crypto trade error: ${e.message}", e)
            null
        }
    }

    /**
     * V5.9.45: Real on-chain SPOT swap for crypto markets.
     * - LONG: swap SOL → target mint
     * - SHORT: swap target mint → USDC (requires existing token balance;
     *   logs a warning and returns null if not held).
     *
     * This replaces the dead Jupiter Perps v2 quote endpoint. Routed
     * through the working `/swap/v1` path used by xStocks swaps.
     */
    private suspend fun executeCryptoSpotSwap(
        wallet: SolanaWallet,
        walletAddress: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
        targetMint: String,
    ): String? {
        // V5.0.8802 — a SOL -> USDC swap is not a short of this token (it bets against SOL): refused, as for tokenized
        // shares. Crypto shorts are perps (Flash, Hyperliquid); CryptoAltTrader already keeps spot shorts as observations.
        if (direction == PerpsDirection.SHORT) {
            ErrorLogger.warn(TAG, "⛔ SHORT ${market.symbol}: spot cannot short (refused)")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SPOT_CANNOT_SHORT_8802") } catch (_: Throwable) {}
            return null
        }
        // V5.9.495z22 (item A): Mint Integrity Gate — refuse to swap into a
        // mint that doesn't pass the base58/symbol-tripwire check. Stops
        // the FLOKI...FLOKI class of bug at the door.
        when (val gate = com.lifecyclebot.engine.execution.MintIntegrityGate.validatePreBuy(market.symbol, targetMint)) {
            is com.lifecyclebot.engine.execution.MintIntegrityGate.Result.Reject -> {
                ErrorLogger.warn(TAG,
                    "⛔ ${market.symbol} SPOT rejected by MintIntegrityGate: ${gate.code} — ${gate.reason}")
                return null
            }
            else -> { /* Ok */ }
        }
        // V5.9.310: Use UniversalBridgeEngine to pick best source token from wallet.
        // Previously always used SOL_MINT as input — if wallet had USDC/USDT but low SOL,
        // the swap would fail or get trimmed to near-zero.
        // Now: scan wallet, pick best source (USDC→SOL→other), bridge to USDC if needed,
        // then USDC→target. This makes the entire Solana DeFi universe accessible from
        // any held token.
        val sizeUsd = com.lifecyclebot.engine.SolUsd8418.liveUsdNotionalOrRefuse(sizeSol, "MARKETS_CRYPTO_SPOT") ?: return null

        ErrorLogger.info(TAG, "  💱 SPOT swap: ${market.symbol} LONG | \$${sizeUsd.fmt(2)} via UniversalBridge → ${targetMint.take(8)}...")

        val balanceBefore = readTokenUi(wallet, targetMint) ?: 0.0

        val bridge = com.lifecyclebot.engine.UniversalBridgeEngine.prepareCapital(
            wallet     = wallet,
            targetMint = targetMint,
            sizeUsd    = sizeUsd,
        )

        if (!bridge.success) {
            // UniversalBridge failed — fall back to direct SOL→target with rent reserve
            ErrorLogger.warn(TAG, "  Bridge failed (${bridge.errorMsg}) — SOL direct fallback")
            val walletSol = try { wallet.getSolBalance() } catch (_: Exception) { 0.0 }
            val RENT_RESERVE_SOL = 0.012
            val effectiveSizeSol = minOf(sizeSol, walletSol - RENT_RESERVE_SOL)
            if (effectiveSizeSol < 0.005) {
                ErrorLogger.warn(TAG, "⛔ ${market.symbol} SPOT skipped: insufficient SOL for fallback (${walletSol.fmt(4)} SOL)")
                return null
            }
            if (!com.lifecyclebot.engine.truth.SizeTriple8418.check("MARKETS_SPOT_FALLBACK_TRIM", sizeSol, effectiveSizeSol, sizeSol)) return null
            val amountLamports = (effectiveSizeSol * 1_000_000_000L).toLong()
            val sig = executeJupiterSwap(
                wallet         = wallet,
                walletAddress  = walletAddress,
                inputMint      = SOL_MINT,
                outputMint     = targetMint,
                amountLamports = amountLamports,
                slippageBps    = configuredSlippageBps(),
            ) ?: return null
            return if (verifyBuyDelivered(wallet, targetMint, balanceBefore, market.symbol)) sig else null
        }

        val sig = bridge.swapTxSig ?: return null
        return if (verifyBuyDelivered(wallet, targetMint, balanceBefore, market.symbol)) sig else null
    }

    /**
     * V5.9.310: Bridge-only crypto swap — for tokens with no static Solana mint.
     * Routes SOL (or best wallet token) → USDC → target via UniversalBridgeEngine two-hop.
     * Jupiter discovers the target mint from its strict token list at runtime.
     * If still no mint found after runtime lookup, parks capital as USDC collateral.
     */
    private suspend fun executeCryptoViaBridge(
        wallet: SolanaWallet,
        walletAddress: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
    ): String? {
        if (direction == PerpsDirection.SHORT) {
            ErrorLogger.warn(TAG, "⚠️ ${market.symbol} SHORT via bridge not supported on SPOT — skipping")
            return null
        }
        val sizeUsd = com.lifecyclebot.engine.SolUsd8418.liveUsdNotionalOrRefuse(sizeSol, "MARKETS_CRYPTO_BRIDGE") ?: return null

        // Runtime mint lookup — Jupiter strict list is fetched at startup into DynamicAltTokenRegistry
        val runtimeMint = com.lifecyclebot.perps.crypto.CryptoWrappedAssetMapper.resolveWrappedMint(market.symbol)

        if (runtimeMint == null) {
            // V5.9.495p — operator: "it thought it bought 3 tokens. it just
            // swapped sol for usdc 3 times". Previously, when no on-chain
            // mint could be resolved for ${market.symbol}, we silently
            // bridged the SOL into USDC and returned that swap signature
            // as a "successful trade", so the trader's position store
            // recorded a fake target-token entry while the wallet held
            // only USDC. REJECT instead: log loudly, return null so the
            // caller records a failed entry and never opens a phantom
            // position.
            ErrorLogger.warn(
                TAG,
                "⛔ ${market.symbol}: no on-chain mint resolved — REJECTING live trade " +
                "(refusing to silently park ${"$" + sizeUsd.fmt(2)} as USDC). " +
                "Register a mint in DynamicAltTokenRegistry / TokenizedAssetRegistry to enable.",
            )
            return null
        }

        ErrorLogger.info(TAG, "🌉 ${market.symbol}: runtime mint=${runtimeMint.take(8)}... | \$${sizeUsd.fmt(2)} two-hop bridge")
        val balanceBefore = readTokenUi(wallet, runtimeMint) ?: 0.0
        val bridge = com.lifecyclebot.engine.UniversalBridgeEngine.prepareCapital(
            wallet     = wallet,
            targetMint = runtimeMint,
            sizeUsd    = sizeUsd,
        )
        if (!bridge.success) {
            ErrorLogger.warn(TAG, "🌉 ${market.symbol} bridge failed: ${bridge.errorMsg}")
            return null
        }
        val sig = bridge.swapTxSig ?: return null
        return if (verifyBuyDelivered(wallet, runtimeMint, balanceBefore, market.symbol)) sig else null
    }

    /**
     * V5.9.16: REAL tokenized-asset trade via Jupiter.
     *  - LONG:  SOL → target mint (buy the tokenized asset, real on-chain exposure)
     *  - SHORT: skipped on spot (xStocks can't be shorted on spot DEXes);
     *           returns null so the upstream trader falls back to paper.
     */
    private suspend fun executeTokenizedAssetTrade(
        wallet: SolanaWallet,
        walletAddress: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
        targetMint: String,
    ): String? {
        // V5.0.8802 (GPT's audit of 8800, verified): the "SHORT" here swapped SOL into USDC — a bet against SOL, not against
        // the share, so the trader's stock P&L and the wallet's real exposure diverged. A spot token cannot be shorted:
        // refused. Stock shorts are HIP-3 perps on the Hyperliquid desk.
        if (direction == PerpsDirection.SHORT) {
            ErrorLogger.warn(TAG, "⛔ SHORT ${market.symbol}: a tokenized share cannot be shorted on spot (refused)")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TOKENIZED_SPOT_CANNOT_SHORT_8802") } catch (_: Throwable) {}
            return null
        }
        // V5.9.495z22 (item A): Mint Integrity Gate — same defense as SPOT crypto path.
        when (val gate = com.lifecyclebot.engine.execution.MintIntegrityGate.validatePreBuy(market.symbol, targetMint)) {
            is com.lifecyclebot.engine.execution.MintIntegrityGate.Result.Reject -> {
                ErrorLogger.warn(TAG,
                    "⛔ ${market.symbol} tokenized rejected by MintIntegrityGate: ${gate.code} — ${gate.reason}")
                return null
            }
            else -> { /* Ok */ }
        }
        val label = TokenizedAssetRegistry.routeLabel(market.symbol)
        // V5.9.309: WALLET BALANCE PRE-CHECK with RENT_RESERVE (same fix as crypto SPOT path)
        val walletSol = try { wallet.getSolBalance() } catch (_: Exception) { 0.0 }
        val RENT_RESERVE_SOL = 0.012
        val effectiveSizeSol = minOf(sizeSol, walletSol - RENT_RESERVE_SOL)
        if (effectiveSizeSol < 0.005) {
            ErrorLogger.warn(TAG,
                "⛔ ${market.symbol} ${label} skipped: wallet=${walletSol.fmt(4)} SOL, reserve=${RENT_RESERVE_SOL} SOL — not enough for swap+fees")
            return null
        }
        // V5.0.8418 — a post-seal rent trim made the submitted size differ from the sealed and
        // recorded size (canonical entryCostSol = sizeSol). Refuse instead of silently trimming.
        if (!com.lifecyclebot.engine.truth.SizeTriple8418.check("MARKETS_TOKENIZED_RENT_TRIM", sizeSol, effectiveSizeSol, sizeSol)) return null
        ErrorLogger.info(TAG, "  🧾 REAL tokenized trade: ${market.symbol} LONG via $label | ${effectiveSizeSol.fmt(4)} SOL")
        // V5.0.6545 — canonical bridge rail for every tokenized asset entry.
        // Do not hard-wire SOL as the funding asset: UniversalBridgeEngine may
        // select SOL/USDC/USDT/another verified wallet source and routes atomically.
        // The target delta remains mandatory; a signature alone never opens a position.
        val sizeUsd = com.lifecyclebot.engine.SolUsd8418.liveUsdNotionalOrRefuse(effectiveSizeSol, "MARKETS_TOKENIZED") ?: return null
        val balanceBefore = readTokenUi(wallet, targetMint) ?: 0.0
        val bridge = try {
            UniversalBridgeEngine.prepareCapital(
                wallet = wallet,
                targetMint = targetMint,
                sizeUsd = sizeUsd,
            )
        } catch (t: Throwable) {
            ErrorLogger.warn(TAG, "🌉 ${market.symbol} canonical bridge threw: ${t.message}")
            return null
        }
        if (!bridge.success) {
            ErrorLogger.warn(TAG, "🌉 ${market.symbol} canonical bridge rejected: ${bridge.errorMsg}")
            return null
        }
        val sig = bridge.swapTxSig?.trim().orEmpty()
        if (sig.isBlank()) {
            ErrorLogger.warn(TAG, "🌉 ${market.symbol} canonical bridge returned no swap signature; refusing open")
            return null
        }
        return if (verifyBuyDelivered(wallet, targetMint, balanceBefore, market.symbol)) sig else null
    }
    
    /**
     * Execute a Jupiter swap
     * 
     * Core swap execution using Jupiter API:
     * 1. Get quote
     * 2. Build transaction
     * 3. Sign with wallet
     * 4. Send and confirm
     */
    /**
     * V5.0.7326 — Jupiter first (binding quote, execution scope, Helius Sender
     * envelope), then — for SELLS (token -> SOL), notably the crypto close,
     * which had no second venue at all — Raydium's builder (Sender-first)
     * when Jupiter produced no signature.
     */
    private suspend fun executeJupiterSwap(
        wallet: SolanaWallet,
        walletAddress: String,
        inputMint: String,
        outputMint: String,
        amountLamports: Long,
        slippageBps: Int,
    ): String? {
        executeJupiterSwapCore7326(wallet, walletAddress, inputMint, outputMint, amountLamports, slippageBps)?.let { return it }
        // Sells only: a Jupiter BUY that was sent but not confirmed may still
        // land, and a second venue would double the position. A duplicate SELL
        // of an already-sold bag simply fails on chain.
        if (outputMint != JupiterApi.SOL_MINT) return null
        return try {
            val built = com.lifecyclebot.network.RaydiumSellRoute7311.buildSell(wallet, inputMint, amountLamports, slippageBps.coerceAtLeast(300))
            val sig = com.lifecyclebot.network.ExitHttpScope7314.run {
                com.lifecyclebot.network.RaydiumSellRoute7311.sendBuilt(wallet, built, 200_000L, false, 0L)
            }
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                    if (sig.isNullOrBlank()) "MARKETS_RAYDIUM_FALLBACK_FAILED_7326" else "MARKETS_RAYDIUM_FALLBACK_LANDED_7326",
                )
            } catch (_: Throwable) {}
            sig?.takeIf { it.isNotBlank() }
        } catch (e: com.lifecyclebot.network.SolanaWallet.SentButUnconfirmed7733) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TX_SUBMIT_OUTCOME_UNKNOWN_ADOPTED_MARKETS_RAYDIUM_8085") } catch (_: Throwable) {}
            e.signature
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKETS_RAYDIUM_FALLBACK_FAILED_7326") } catch (_: Throwable) {}
            ErrorLogger.warn(TAG, "  Raydium fallback failed: ${e.message}")
            null
        }
    }

    private fun executeJupiterSwapCore7326(
        wallet: SolanaWallet,
        walletAddress: String,
        inputMint: String,
        outputMint: String,
        amountLamports: Long,
        slippageBps: Int,
    ): String? {
        val api = jupiterApi ?: JupiterApi("")
        // Retry once on 422 (stale blockhash) by fetching a completely fresh quote+tx
        for (attempt in 0..1) {
            try {
                // Step 1: Get quote
                ErrorLogger.debug(TAG, "  Getting Jupiter quote (attempt ${attempt + 1})...")
                val quote = try {
                    // V5.0.7326 — binding (taker) quote, in the execution scope.
                    com.lifecyclebot.network.ExitHttpScope7314.run {
                        api.getQuoteWithTaker(
                            inputMint = inputMint,
                            outputMint = outputMint,
                            amountRaw = amountLamports,
                            slippageBps = slippageBps,
                            taker = walletAddress,
                        )
                    }
                } catch (e: Exception) {
                    ErrorLogger.warn(TAG, "  Quote failed: ${e.message}")
                    return null
                }

                if (quote.outAmount <= 0) {
                    ErrorLogger.warn(TAG, "  Quote returned 0 output")
                    return null
                }

                ErrorLogger.debug(TAG, "  Quote OK: outAmount=${quote.outAmount} impact=${quote.priceImpactPct}%")

                if (quote.priceImpactPct > 3.0) {
                    ErrorLogger.warn(TAG, "  Price impact too high: ${quote.priceImpactPct}% > 3%")
                    return null
                }

                // Step 2: Build transaction
                ErrorLogger.debug(TAG, "  Building transaction...")
                val txResult = try {
                    com.lifecyclebot.network.ExitHttpScope7314.run {
                        api.buildSwapTx(quote, walletAddress, senderTipLamports = 200_000L)
                    }
                } catch (e: Exception) {
                    ErrorLogger.warn(TAG, "  Build tx failed: ${e.message}")
                    return null
                }

                if (txResult.txBase64.isEmpty()) {
                    ErrorLogger.warn(TAG, "  Empty transaction returned")
                    return null
                }

                // Step 3: Sign and send
                ErrorLogger.debug(TAG, "  Signing and sending transaction...")
                val signature = try {
                    com.lifecyclebot.network.ExitHttpScope7314.run {
                        wallet.signSendAndConfirm(
                            txBase64 = txResult.txBase64,
                            useJito = false,
                            jitoTipLamports = 0,
                            ultraRequestId = if (quote.isUltra) txResult.requestId else null,
                            jupiterApiKey = "",
                            isRfqRoute = txResult.isRfqRoute,
                            senderCompatible = txResult.senderCompatible,  // V5.0.7326 — Helius Sender
                        )
                    }
                } catch (e: com.lifecyclebot.network.SolanaWallet.SentButUnconfirmed7733) {
                    // V5.0.8085 — sent, confirmation unknown: return its signature for wallet proof; never re-quote a second order.
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TX_SUBMIT_OUTCOME_UNKNOWN_ADOPTED_MARKETS_JUPITER_8085") } catch (_: Throwable) {}
                    e.signature
                } catch (e: Exception) {
                    // 422 means the transaction was stale — retry with a fresh quote
                    if (attempt == 0 && e.message?.contains("422") == true) {
                        ErrorLogger.warn(TAG, "  422 invalid signature — retrying with fresh quote")
                        continue
                    }
                    ErrorLogger.error(TAG, "  Sign/send failed: ${e.message}", e)
                    return null
                }

                ErrorLogger.info(TAG, "  Transaction confirmed: ${signature.take(24)}...")
                return signature

            } catch (e: Exception) {
                ErrorLogger.error(TAG, "Jupiter swap error: ${e.message}", e)
                return null
            }
        }
        return null
    }
    
    /**
     * Close a LIVE position
     * 
     * @param market The market
     * @param direction Original direction (to reverse)
     * @param sizeSol Position size to close
     * @param leverage Original leverage (for fee calculation)
     * @param traderType Which trader is closing
     * @return Pair<Boolean, String?> - (success, txSignature)
     */

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.9.320: FLASH.TRADE PERPS — FULLY WIRED TO REAL API
    //
    // API base: https://flashapi.trade  (NOT api.flash.trade — that was wrong)
    // No API key required. Rate limit: 10 req/s.
    //
    // OPEN:  POST /transaction-builder/open-position
    //   → inputTokenSymbol: "USDC", outputTokenSymbol: "SOL"/"BTC"/etc.
    //   → inputAmountUi: USD amount as string
    //   → leverage: float, tradeType: "LONG"/"SHORT"
    //   → owner: wallet pubkey
    //   → Response: { transactionBase64, err }
    //
    // CLOSE: POST /transaction-builder/close-position
    //   → positionKey: Flash position account pubkey (from GET /positions/owner/{wallet})
    //   → inputUsdUi: full position size USD
    //   → withdrawTokenSymbol: "USDC"
    //   → owner: wallet pubkey
    //
    // FIND KEY: GET /positions/owner/{wallet}?includePnlInLeverageDisplay=true
    //   → returns array with .key and .marketSymbol/.sideUi for matching
    //
    // Flash supports: SOL, BTC, ETH, BNB, XRP, ADA, DOGE, AVAX, LINK, DOT,
    //                 MATIC, LTC, ATOM, UNI, ARB, OP, APT, SUI, INJ, JUP,
    //                 NEAR, TIA, WLD, ENA, BONK, WIF, PEPE, TRUMP, SHIB
    //
    // For unsupported symbols: degrade transparently to Jupiter SPOT swap.
    // ═══════════════════════════════════════════════════════════════════════════

    private val FLASH_API_BASE = "https://flashapi.trade"

    // Shared OkHttp client for all Flash API calls (reused, not recreated per call)
    private val flashHttp by lazy {
        com.lifecyclebot.network.SharedHttpClient.builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    // Flash supported symbols — confirmed on-chain markets
    // Public so CryptoAltTrader can check before storing Flash position keys.
    val FLASH_SUPPORTED_PUBLIC = setOf(
        "SOL", "BTC", "ETH", "BNB", "XRP", "ADA", "DOGE", "AVAX",
        "LINK", "DOT", "MATIC", "LTC", "ATOM", "UNI", "ARB", "OP",
        "APT", "SUI", "INJ", "JUP", "NEAR", "TIA", "WLD", "ENA",
        "BONK", "WIF", "PEPE", "TRUMP", "SHIB"
    )
    private val FLASH_SUPPORTED = FLASH_SUPPORTED_PUBLIC

    /** Fetch all open positions for a wallet from Flash API. Returns list of position objects. */
    private fun fetchFlashPositions(walletAddress: String): org.json.JSONArray? {
        return try {
            val request = okhttp3.Request.Builder()
                .url("$FLASH_API_BASE/positions/owner/$walletAddress?includePnlInLeverageDisplay=true")
                .get()
                .build()
            val response = flashHttp.newCall(request).execute()
            val body = response.body?.string() ?: return null
            if (!response.isSuccessful) {
                ErrorLogger.warn(TAG, "Flash fetchPositions ${response.code}: $body")
                return null
            }
            org.json.JSONArray(body)
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "Flash fetchPositions exception: ${e.message}")
            null
        }
    }

    /**
     * Find the Flash position key for an open position by matching symbol + side.
     * Returns the positionKey (account pubkey) needed for the close endpoint.
     */
    fun findFlashPositionKey(walletAddress: String, symbol: String, direction: PerpsDirection): String? {
        val positions = fetchFlashPositions(walletAddress) ?: return null
        val sideTarget = if (direction == PerpsDirection.LONG) "Long" else "Short"
        for (i in 0 until positions.length()) {
            val pos = positions.optJSONObject(i) ?: continue
            val mktSymbol = pos.optString("marketSymbol", "")
            val side = pos.optString("sideUi", "")
            if (mktSymbol.equals(symbol, ignoreCase = true) && side.equals(sideTarget, ignoreCase = true)) {
                val key = pos.optString("key", "")
                if (key.isNotBlank()) return key
            }
        }
        return null
    }

    /**
     * Open a leveraged perps position on Flash.trade.
     * Uses USDC as collateral input (most liquid route).
     * Returns tx signature on success, null on failure.
     * On unsupported symbol: degrades transparently to Jupiter SPOT.
     *
     * IMPORTANT: caller must store the returned flashPositionKey from the
     * position lookup after open to enable proper close later.
     */
    private suspend fun executeFlashTradePerps(
        wallet: com.lifecyclebot.network.SolanaWallet,
        walletAddress: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
        leverage: Double,
        forensicsKey: String,
        forensicsMint: String,
    ): String? = withContext(Dispatchers.IO) {

        val symbol = market.symbol

        if (symbol !in FLASH_SUPPORTED) {
            ErrorLogger.warn(TAG, "⛔ Flash: $symbol not in perps universe — requested leveraged tactic rejected; no silent SPOT downgrade")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FLASH_UNSUPPORTED_NO_SPOT_DOWNGRADE_6486") } catch (_: Throwable) {}
            return@withContext null
        }

        // V5.0.7690 — checked BEFORE the SOL->USDC funding swap below so a
        // market Flash keeps rejecting cannot keep burning SOL into USDC on
        // every retry while it waits out the backoff.
        val backoffUntil = flashOpenBackoffUntilMs[symbol] ?: 0L
        val nowBackoffCheck = System.currentTimeMillis()
        if (nowBackoffCheck < backoffUntil) {
            val remainingSec = (backoffUntil - nowBackoffCheck) / 1000
            ErrorLogger.info(TAG, "⏳ Flash $symbol in post-failure backoff (${remainingSec}s remaining) — skipping open, no funding swap")
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FLASH_OPEN_BACKOFF_SKIPPED_7690") } catch (_: Throwable) {}
            return@withContext null
        }

        val tradeType = if (direction == PerpsDirection.LONG) "LONG" else "SHORT"
        val inputAmountUsd = com.lifecyclebot.engine.SolUsd8418.liveUsdNotionalOrRefuse(sizeSol, "MARKETS_FLASH_COLLATERAL") ?: return@withContext null  // collateral in USD
        val slippagePct = (configuredSlippageBps() / 100.0).coerceIn(0.1, 5.0)

        ErrorLogger.info(TAG, "⚡ Flash.trade PERPS: $symbol $tradeType ${leverage}x | \$${inputAmountUsd.fmt(2)} collateral")
        val usdcBefore = try { wallet.getTokenAccountsWithDecimalsBounded()[USDC_MINT]?.first ?: 0.0 } catch (_: Throwable) { 0.0 }
        if (usdcBefore + 1e-6 < inputAmountUsd) {
            val capacity = UniversalBridgeEngine.scanWalletCapacity(wallet)
            val bridge = UniversalBridgeEngine.bridgeToUsdc(wallet, capacity.bestSourceMint, inputAmountUsd - usdcBefore)
            com.lifecyclebot.engine.LiveTradeLogStore.log(
                tradeKey = forensicsKey,
                mint = forensicsMint,
                symbol = market.symbol,
                side = "INFO",
                phase = com.lifecyclebot.engine.LiveTradeLogStore.Phase.INFO,
                message = "FLASH_COLLATERAL_FUNDING_7688 target=USDC source=${capacity.bestSourceMint} " +
                    "requestedUsd=${inputAmountUsd - usdcBefore} success=${bridge.success} proof=${bridge.proofState} " +
                    "sig=${bridge.swapTxSig ?: "NONE"} error=${bridge.errorMsg ?: "NONE"}; funding does not prove perps opened",
                sig = bridge.swapTxSig,
                traderTag = "PERPS_COLLATERAL",
            )
            if (!bridge.success || !bridge.proofState.contains("CONFIRMED", ignoreCase = true)) {
                ErrorLogger.warn(TAG, "⛔ Flash collateral pre-bridge failed: ${bridge.errorMsg} proof=${bridge.proofState}")
                return@withContext null
            }
        }
        val fundedUsdc = try { wallet.getTokenAccountsWithDecimalsBounded()[USDC_MINT]?.first ?: 0.0 } catch (_: Throwable) { 0.0 }
        if (fundedUsdc + 1e-6 < inputAmountUsd) {
            armFlashOpenFailure7690(symbol, forensicsKey, forensicsMint, "COLLATERAL_INSUFFICIENT_AFTER_BRIDGE", "have=$fundedUsdc need=$inputAmountUsd")
            return@withContext null
        }

        return@withContext try {
            val reqBody = org.json.JSONObject().apply {
                put("inputTokenSymbol",   "USDC")       // pay with USDC
                put("outputTokenSymbol",  symbol)        // open perp on this market
                put("inputAmountUi",      inputAmountUsd.fmt(2))
                put("leverage",           leverage)
                put("tradeType",          tradeType)
                put("owner",              walletAddress)
                put("slippagePercentage", slippagePct.toString())
            }.toString()

            val mediaJson = "application/json; charset=utf-8".toMediaType()
            val request = okhttp3.Request.Builder()
                .url("$FLASH_API_BASE/transaction-builder/open-position")
                .post(reqBody.toRequestBody(mediaJson))
                .header("Content-Type", "application/json")
                .build()

            val response = flashHttp.newCall(request).execute()
            val responseBody = response.body?.string() ?: ""

            if (!response.isSuccessful) {
                armFlashOpenFailure7690(symbol, forensicsKey, forensicsMint, "HTTP_${response.code}", responseBody.take(500))
                return@withContext null
            }

            val json = org.json.JSONObject(responseBody)
            val err = json.optString("err", "null")
            if (err != "null" && err.isNotBlank()) {
                armFlashOpenFailure7690(symbol, forensicsKey, forensicsMint, "API_ERR", err.take(500))
                return@withContext null
            }

            val txBase64 = json.optString("transactionBase64", "")
            if (txBase64.isBlank()) {
                armFlashOpenFailure7690(symbol, forensicsKey, forensicsMint, "NO_TRANSACTION_IN_RESPONSE", responseBody.take(500))
                return@withContext null
            }

            // Sign and send the Flash transaction
            val sig = try {
                wallet.signAndSend(txBase64)
            } catch (ex: Exception) {
                armFlashOpenFailure7690(symbol, forensicsKey, forensicsMint, "SIGN_SEND_EXCEPTION", ex.message.orEmpty().take(500))
                return@withContext null
            }

            if (sig.isNullOrBlank()) {
                armFlashOpenFailure7690(symbol, forensicsKey, forensicsMint, "EMPTY_SIGNATURE", "")
                return@withContext null
            }

            ErrorLogger.info(TAG, "✅ Flash.trade $tradeType $symbol ${leverage}x OPEN: ${sig.take(24)}...")
            sig

        } catch (e: Exception) {
            armFlashOpenFailure7690(symbol, forensicsKey, forensicsMint, "EXCEPTION_${e.javaClass.simpleName}", e.message.orEmpty().take(500))
            null
        }
    }

    /**
     * V5.0.7690 — one place that both arms the post-failure backoff and writes
     * the failure to the forensics export. Before this, every Flash open
     * failure branch logged only via ErrorLogger.warn (device logcat only,
     * never reaches the exported Pipeline Health / LiveTradeLog report), so an
     * operator reading an export could see 48 failed opens with no way to see
     * WHY — not even the HTTP status code or Flash's own error body.
     */
    private fun armFlashOpenFailure7690(symbol: String, forensicsKey: String, forensicsMint: String, reason: String, detail: String) {
        flashOpenBackoffUntilMs[symbol] = System.currentTimeMillis() + FLASH_OPEN_FAILURE_BACKOFF_MS
        ErrorLogger.warn(TAG, "⚠️ Flash open failed for $symbol: $reason $detail — backing off ${FLASH_OPEN_FAILURE_BACKOFF_MS / 60_000}m; funded USDC remains in wallet")
        try {
            com.lifecyclebot.engine.LiveTradeLogStore.log(
                tradeKey = forensicsKey,
                mint = forensicsMint,
                symbol = symbol,
                side = "BUY",
                phase = com.lifecyclebot.engine.LiveTradeLogStore.Phase.BUY_FAILED,
                message = "⚠️ FLASH_OPEN_FAILED_7690 reason=$reason detail=$detail backoffMin=${FLASH_OPEN_FAILURE_BACKOFF_MS / 60_000}",
                traderTag = "PERPS_FLASH_OPEN",
            )
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("FLASH_OPEN_FAILED_7690")
        } catch (_: Throwable) {}
    }

    /** Degrade a Flash perps open to a Jupiter SPOT swap (1x, LONG only). */


    /**
     * Close a Flash.trade leveraged position.
     * Looks up the open position key from Flash API by matching symbol+side,
     * then calls /transaction-builder/close-position to get a ready-to-sign tx.
     *
     * @param positionKeyHint  Optional pre-stored position key. If null, we query Flash API.
     */
    suspend fun closeFlashPosition(
        wallet: com.lifecyclebot.network.SolanaWallet,
        walletAddress: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeUsd: Double,
        positionKeyHint: String? = null,
    ): Pair<Boolean, String?> = withContext(Dispatchers.IO) {

        // 1. Resolve position key
        val positionKey = positionKeyHint
            ?: findFlashPositionKey(walletAddress, market.symbol, direction)

        if (positionKey.isNullOrBlank()) {
            ErrorLogger.warn(TAG, "⛔ Flash close: no position key found for ${market.symbol} ${direction.name}")
            return@withContext Pair(false, null)
        }

        ErrorLogger.info(TAG, "⚡ Flash.trade CLOSE: ${market.symbol} ${direction.name} | key=${positionKey.take(12)}... | \$${sizeUsd.fmt(2)}")

        val slippagePct = (configuredSlippageBps() / 100.0).coerceIn(0.1, 5.0)

        return@withContext try {
            val reqBody = org.json.JSONObject().apply {
                put("positionKey",           positionKey)
                put("inputUsdUi",            sizeUsd.fmt(2))  // full position USD for full close
                put("withdrawTokenSymbol",   "USDC")          // receive USDC back
                put("owner",                 walletAddress)
                put("slippagePercentage",    slippagePct.toString())
            }.toString()

            val mediaJson = "application/json; charset=utf-8".toMediaType()
            val request = okhttp3.Request.Builder()
                .url("$FLASH_API_BASE/transaction-builder/close-position")
                .post(reqBody.toRequestBody(mediaJson))
                .header("Content-Type", "application/json")
                .build()

            val response = flashHttp.newCall(request).execute()
            val responseBody = response.body?.string() ?: ""

            if (!response.isSuccessful) {
                ErrorLogger.warn(TAG, "⚠️ Flash close ${response.code}: $responseBody")
                return@withContext Pair(false, null)
            }

            val json = org.json.JSONObject(responseBody)
            val err = json.optString("err", "null")
            if (err != "null" && err.isNotBlank()) {
                ErrorLogger.warn(TAG, "⚠️ Flash close API err: $err")
                return@withContext Pair(false, null)
            }

            val txBase64 = json.optString("transactionBase64", "")
            if (txBase64.isBlank()) {
                ErrorLogger.warn(TAG, "⚠️ Flash close: no transaction in response")
                return@withContext Pair(false, null)
            }

            val sig = try {
                wallet.signAndSend(txBase64)
            } catch (ex: Exception) {
                ErrorLogger.warn(TAG, "⚠️ Flash close sign/send failed: ${ex.message}")
                return@withContext Pair(false, null)
            }

            if (sig.isNullOrBlank()) {
                return@withContext Pair(false, null)
            }

            ErrorLogger.info(TAG, "✅ Flash.trade CLOSE ${market.symbol}: ${sig.take(24)}...")
            Pair(true, sig)

        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "Flash close exception for ${market.symbol}: ${e.message}")
            Pair(false, null)
        }
    }

    data class MarketsClose6486(
        val confirmed: Boolean,
        val positionId: String,
        val signature: String?,
        val proceedsSol: Double,
        val soldQtyRaw: java.math.BigInteger,
        val proofState: String,
        val reason: String = "",
        // Exact values committed by this close's canonical reducer, distinct from prior partials.
        val soldCostBasisSol: Double = Double.NaN,
        val feesSol: Double = Double.NaN,
        val exactMetalReturnPctA11: Double? = null,
        val exactForexReturnPctA11: Double? = null,
        val exactStockReturnPctA11: Double? = null,
    )

    suspend fun closeLivePositionProof6486(
        positionId: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
        leverage: Double = 1.0,
        traderType: String = "Markets",
        flashPositionKey: String? = null,
        cryptoTargetMintOverride: String? = null,
        cryptoSymbolOverride: String? = null,
        exitReason: String = "MARKETS_CLOSE",
        entryTactic: String = "MARKETS",
    ): MarketsClose6486 = withContext(Dispatchers.IO) {
        // V5.0.7931 — the live row was opened under its traded mint (xStock / wrapped /
        // flash:), never the ticker: checking the ticker failed every Markets live close
        // with MINT_MISMATCH. The positionId owns the row; its own mint is the identity.
        val rowMint7931 = try { com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId)?.mint } catch (_: Throwable) { null }
            ?.takeIf { m ->
                // Only a mint this market could have been opened under; anything else keeps the mismatch check.
                m.startsWith("flash:") || m in setOfNotNull(
                    market.symbol,
                    try { TokenizedAssetRegistry.mintFor(market.symbol) } catch (_: Throwable) { null },
                    try { com.lifecyclebot.perps.crypto.CryptoWrappedAssetMapper.resolveWrappedMint(cryptoSymbolOverride ?: market.symbol) } catch (_: Throwable) { null },
                )
            }
        val eligibility6570 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.exitEligibility6570(
            positionId = positionId, mint = cryptoTargetMintOverride ?: rowMint7931?.takeIf { it.isNotBlank() } ?: market.symbol, expectedMode = "live",
        )
        val pos = eligibility6570.position
            ?: return@withContext MarketsClose6486(false, positionId, null, 0.0, java.math.BigInteger.ZERO, eligibility6570.reason)
        if (!eligibility6570.eligible) return@withContext MarketsClose6486(false, positionId, null, 0.0, java.math.BigInteger.ZERO, eligibility6570.reason)
        val wallet = WalletManager.getWallet()
            ?: return@withContext MarketsClose6486(false, positionId, null, 0.0, java.math.BigInteger.ZERO, "NO_WALLET")
        if (com.lifecyclebot.perps.crypto.CryptoBridgeAdapter.ownsPosition6649(positionId)) {
            val bridgeExit = com.lifecyclebot.perps.crypto.CryptoBridgeAdapter.sellEvmToSol(wallet, positionId)
            when (bridgeExit) {
                is com.lifecyclebot.perps.crypto.CryptoBridgeAdapter.Exit.Pending ->
                    return@withContext MarketsClose6486(false, positionId, null, 0.0, java.math.BigInteger.ZERO,
                        "${bridgeExit.code}:${bridgeExit.reason}")
                is com.lifecyclebot.perps.crypto.CryptoBridgeAdapter.Exit.Rejected ->
                    return@withContext MarketsClose6486(false, positionId, null, 0.0, java.math.BigInteger.ZERO,
                        "${bridgeExit.code}:${bridgeExit.reason}")
                is com.lifecyclebot.perps.crypto.CryptoBridgeAdapter.Exit.Settled -> {
                    val basis = pos.entryCostSol - pos.soldCostBasisSol
                    if (!basis.isFinite() || basis <= 0.0) return@withContext MarketsClose6486(false, positionId,
                        bridgeExit.evmTransactionHash, bridgeExit.receivedSol, bridgeExit.soldRaw, "MISSING_OR_NEGATIVE_COST_BASIS")
                    val mutation = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.partialSell(
                        "CRYPTO_BRIDGE6649:CLOSE:$positionId:${bridgeExit.evmTransactionHash}",
                        positionId, bridgeExit.soldRaw, bridgeExit.receivedSol, basis, 0.0, false,
                    )
                    if (mutation != com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.APPLIED &&
                        mutation != com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.DUPLICATE
                    ) return@withContext MarketsClose6486(false, positionId, bridgeExit.evmTransactionHash,
                        bridgeExit.receivedSol, bridgeExit.soldRaw, "CANONICAL_REDUCER_$mutation")
                    val closed = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId)
                        ?: return@withContext MarketsClose6486(false, positionId, bridgeExit.evmTransactionHash,
                            bridgeExit.receivedSol, bridgeExit.soldRaw, "CANONICAL_ROW_MISSING")
                    if (closed.lifecycle != com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED)
                        return@withContext MarketsClose6486(false, positionId, bridgeExit.evmTransactionHash,
                            bridgeExit.receivedSol, bridgeExit.soldRaw, "NOT_TERMINAL_${closed.lifecycle}")
                    if (traderType.equals("CryptoAlt", true)) com.lifecyclebot.engine.truth.EconomicEventSchema6464.recordSell(
                        mode = "live", positionId = positionId, mint = closed.mint, symbol = closed.symbol,
                        idempotencyKey = "CRYPTO_BRIDGE6649:CLOSE:$positionId:${bridgeExit.evmTransactionHash}",
                        partial = false, soldQty = bridgeExit.soldRaw, preRemainingQty = pos.remainingQtyRaw,
                        preRemainingCostBasisSol = basis, grossProceedsSol = bridgeExit.receivedSol, exitFeesSol = 0.0,
                        confirmedSignature8422 = bridgeExit.evmTransactionHash, exitReason8422 = exitReason,
                    )
                    val economics = com.lifecyclebot.engine.truth.WholePositionEconomics7835.from(closed)
                    val pnl = economics.netSol
                    val pct = economics.returnPct
                    com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.publish(
                        com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Event(
                            positionId, closed.mint,
                            when { pnl > 0.0 -> com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Outcome.WIN
                                pnl < 0.0 -> com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Outcome.LOSS
                                else -> com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Outcome.BREAKEVEN },
                            pnl, economics.grossSol,
                            if (closed.entryCostSol > 0.0) pnl / closed.entryCostSol else 0.0, pct,
                            closed.feesSol, closed.lane, closed.runId, entryTactic, exitReason,
                            (System.currentTimeMillis() - closed.openedAtMs).coerceAtLeast(0L),
                            "DLN_REVERSE_FINALIZED_SOURCE_SOL_DELTA", "ROUTE_VERIFIED_SELLABLE", "live", System.currentTimeMillis(),
                        )
                    )
                    return@withContext MarketsClose6486(true, positionId, bridgeExit.evmTransactionHash,
                        bridgeExit.receivedSol, bridgeExit.soldRaw, "DLN_ROUND_TRIP_FINALIZED",
                        soldCostBasisSol = basis, feesSol = 0.0)
                }
            }
        }
        val isFlashLot9549 = pos.mint.startsWith("flash:")
        val flashOwner9549 = wallet.publicKeyB58.orEmpty()
        val flashCloseKey9549 = if (isFlashLot9549) {
            if (flashOwner9549.isBlank()) return@withContext MarketsClose6486(false, positionId, null, 0.0,
                java.math.BigInteger.ZERO, "FLASH_ACCOUNT_PROOF_UNAVAILABLE")
            val closeSymbol9549 = cryptoSymbolOverride?.takeIf { it.isNotBlank() } ?: market.symbol
            flashPositionKey?.takeIf { it.isNotBlank() } ?: findFlashPositionKey(flashOwner9549, closeSymbol9549, direction)
                ?: return@withContext MarketsClose6486(false, positionId, null, 0.0,
                    java.math.BigInteger.ZERO, "FLASH_CLOSE_KEY_UNVERIFIED")
        } else flashPositionKey
        val core = closeLivePositionCore6486(positionId, market, direction, sizeSol, leverage, traderType,
            flashCloseKey9549, cryptoTargetMintOverride, cryptoSymbolOverride)
        val sig = core.second
        if (!core.first || sig.isNullOrBlank()) return@withContext MarketsClose6486(false, positionId, sig, 0.0,
            java.math.BigInteger.ZERO, "EXECUTION_FAILED")
        kotlinx.coroutines.delay(1_500L)
        var flashProof9549 = if (isFlashLot9549) FlashAccountProof9549.UNKNOWN else FlashAccountProof9549.ABSENT
        if (isFlashLot9549) {
            for (attempt in 0 until 4) {
                if (attempt > 0) kotlinx.coroutines.delay(1_500L * attempt)
                flashProof9549 = flashAccountProof9549(fetchFlashPositions(flashOwner9549), flashCloseKey9549)
                if (flashProof9549 == FlashAccountProof9549.ABSENT) break
            }
        }
        // V5.0.8418 — proceeds from THIS close transaction's receipt (owner lamport + USDC deltas), never a whole-wallet
        // before/after diff (any concurrent transfer or other position's trade leaked into it) nor a $150 SOL stand-in.
        // A USDC leg converts only at the live, observed SOL/USD (SolUsd8418); unknown refuses by name, never a constant.
        val solPrice8418 = com.lifecyclebot.engine.SolUsd8418.liveOrNull()
        val closeParse8418 = com.lifecyclebot.engine.execution.TxParseHelper.parseAllWithBackoff(wallet, sig, 20_000L)
        val usdcLeg8418 = (closeParse8418?.tokenDeltas?.get(USDC_MINT)?.rawDelta?.signum() ?: 0) != 0
        if (usdcLeg8418 && solPrice8418 == null) {
            com.lifecyclebot.engine.SolUsd8418.refuse("MARKETS_CLOSE_PROCEEDS")
            return@withContext MarketsClose6486(false, positionId, sig, 0.0, java.math.BigInteger.ZERO, "SOL_USD_UNKNOWN_8418")
        }
        val proceedsSol = com.lifecyclebot.engine.Settlement8418.closeProceedsSol8418(
            closeParse8418, USDC_MINT, solPrice8418 ?: Double.NaN) ?: 0.0
        if (flashProof9549 != FlashAccountProof9549.ABSENT || proceedsSol <= 0.0) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("MARKETS_CLOSE_PENDING_PROOF_6486") } catch (_: Throwable) {}
            return@withContext MarketsClose6486(false, positionId, sig, proceedsSol, java.math.BigInteger.ZERO,
                when (flashProof9549) {
                    FlashAccountProof9549.UNKNOWN -> "FLASH_ACCOUNT_PROOF_UNAVAILABLE"
                    FlashAccountProof9549.PRESENT -> "FLASH_ACCOUNT_STILL_OPEN"
                    FlashAccountProof9549.ABSENT -> "NO_POSITIVE_RETURN_DELTA"
                })
        }
        val soldQty = pos.remainingQtyRaw
        val basis = (pos.entryCostSol - pos.soldCostBasisSol).coerceAtLeast(0.0)
        val mutation = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.partialSell(
            "MARKETS6486:CLOSE:$positionId:$sig", positionId, soldQty, proceedsSol, basis, 0.0, false)
        if (mutation != com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.APPLIED &&
            mutation != com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.DUPLICATE) {
            return@withContext MarketsClose6486(false, positionId, sig, proceedsSol, soldQty, "CANONICAL_REDUCER_$mutation")
        }
        val closed = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId)
            ?: return@withContext MarketsClose6486(false, positionId, sig, proceedsSol, soldQty, "CANONICAL_ROW_MISSING")
        if (closed.lifecycle != com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED) {
            return@withContext MarketsClose6486(false, positionId, sig, proceedsSol, soldQty, "NOT_TERMINAL_${closed.lifecycle}")
        }
        if (traderType.equals("CryptoAlt", true)) com.lifecyclebot.engine.truth.EconomicEventSchema6464.recordSell(
            mode = "live", positionId = positionId, mint = closed.mint, symbol = closed.symbol,
            idempotencyKey = "MARKETS6486:CLOSE:$positionId:$sig", partial = false,
            soldQty = soldQty, preRemainingQty = pos.remainingQtyRaw, preRemainingCostBasisSol = basis,
            grossProceedsSol = proceedsSol, exitFeesSol = 0.0, solUsdAtExit = solPrice8418 ?: 0.0,
            confirmedSignature8422 = sig, exitReason8422 = exitReason,
        )
        val economics = com.lifecyclebot.engine.truth.WholePositionEconomics7835.from(closed)
        val pnl = economics.netSol
        val pct = economics.returnPct
        com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.publish(
            com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Event(
                positionId, closed.mint,
                when { pnl > 0.0 -> com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Outcome.WIN
                    pnl < 0.0 -> com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Outcome.LOSS
                    else -> com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Outcome.BREAKEVEN },
                pnl, economics.grossSol,
                if (closed.entryCostSol > 0.0) pnl / closed.entryCostSol else 0.0, pct,
                closed.feesSol, closed.lane, closed.runId, entryTactic, exitReason,
                (System.currentTimeMillis() - closed.openedAtMs).coerceAtLeast(0L),
                "CONFIRMED_WALLET_RETURN_DELTA", "ROUTE_VERIFIED_SELLABLE", "live", System.currentTimeMillis()))
        MarketsClose6486(true, positionId, sig, proceedsSol, soldQty, "INPUT_BURN_AND_RETURN_DELTA_CONFIRMED",
            soldCostBasisSol = basis, feesSol = 0.0,
            exactMetalReturnPctA11 = if (traderType == "Metals") MetalLiveOutcomeA11.confirmedPercent(
                positionId, market.symbol,
                mutation == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.APPLIED,
                sig, pos, closed, closeParse8418?.tokenDeltas?.get(pos.mint)?.rawDelta, proceedsSol,
            ) else null,
            exactForexReturnPctA11 = if (traderType == "Forex") ForexLiveOutcomeA11.confirmedPercent(
                positionId, market.symbol,
                mutation == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.APPLIED,
                sig, pos, closed, closeParse8418?.tokenDeltas?.get(pos.mint)?.rawDelta, proceedsSol,
            ) else null,
            exactStockReturnPctA11 = if (traderType == "TokenizedStocks") StockLiveOutcomeA11.confirmedPercent(
                positionId, market.symbol,
                mutation == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.APPLIED,
                sig, pos, closed, closeParse8418?.tokenDeltas?.get(pos.mint)?.rawDelta, proceedsSol,
            ) else null)
    }

    @Deprecated("Use closeLivePositionProof6486 with canonical positionId")
    suspend fun closeLivePosition(
        market: PerpsMarket, direction: PerpsDirection, sizeSol: Double, leverage: Double = 1.0,
        traderType: String = "Markets", flashPositionKey: String? = null,
        cryptoTargetMintOverride: String? = null, cryptoSymbolOverride: String? = null,
    ): Pair<Boolean, String?> = Pair(false, null)

    private suspend fun closeLivePositionCore6486(
        positionId: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
        leverage: Double = 1.0,
        traderType: String = "Markets",
        flashPositionKey: String? = null,  // V5.9.320: Flash perps key for leveraged crypto closes
        cryptoTargetMintOverride: String? = null,
        cryptoSymbolOverride: String? = null,
    ): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        val canonicalPos6486 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId)
            ?: return@withContext Pair(false, null)
        val closeSymbol = cryptoSymbolOverride?.takeIf { it.isNotBlank() } ?: market.symbol
        val cryptoDiagClose = traderType.equals("CryptoAlt", ignoreCase = true) || !cryptoTargetMintOverride.isNullOrBlank()
        
        ErrorLogger.info(TAG, "CLOSE LIVE POSITION: $traderType | $closeSymbol")
        if (cryptoDiagClose) {
            try {
                com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase(
                    phase = "CU_CLOSE_START",
                    symbol = closeSymbol,
                    mint = cryptoTargetMintOverride,
                    inputMint = null,
                    outputMint = SOL_MINT,
                    amountUnits = null,
                    txSignature = null,
                    ok = null,
                    message = "close requested trader=$traderType market=${market.symbol}",
                )
            } catch (_: Throwable) {}
        }
        
        val wallet = try {
            WalletManager.getWallet()
        } catch (_: Exception) { null }
        
        if (wallet == null) {
            ErrorLogger.warn(TAG, "No wallet for close")
            return@withContext Pair(false, null)
        }
        
        val walletAddress = wallet.publicKeyB58
        if (walletAddress.isNullOrEmpty()) {
            return@withContext Pair(false, null)
        }

        // V5.9.320: REAL close path —
        //   Flash leveraged crypto (leverage>1, posKey provided) → closeFlashPosition API
        //   Tokenized asset (xStocks / PAXG / EURC) → Jupiter swap <mint> → SOL
        //   Crypto SPOT (V5.9.310 opens)            → Jupiter swap <crypto_mint> → SOL
        //   Legacy USDC-parked positions            → Jupiter swap USDC → SOL

        // ── Flash leveraged close (fastest path) ──────────────────────────────
        if (leverage > 1.0 && market != PerpsMarket.DYN && market.isCrypto && closeSymbol in FLASH_SUPPORTED_PUBLIC) {
            val sizeUsd  = (com.lifecyclebot.engine.SolUsd8418.liveUsdNotionalOrRefuse(sizeSol, "MARKETS_FLASH_CLOSE") ?: return@withContext Pair(false, null)) * leverage  // full notional
            val (flashOk, flashSig) = closeFlashPosition(
                wallet           = wallet,
                walletAddress    = walletAddress!!,
                market           = market,
                direction        = direction,
                sizeUsd          = sizeUsd,
                positionKeyHint  = flashPositionKey,
            )
            if (flashOk) {
                // Collect close fee
                val feePercent = LEVERAGE_TRADING_FEE_PERCENT
                val feeAmountSol = sizeSol * feePercent
                collectTradingFee(wallet, feeAmountSol, market.symbol, "CLOSE")
                ErrorLogger.info(TAG, "✅ Flash leveraged close success: ${closeSymbol}")
                return@withContext Pair(true, flashSig)
            }
            if (canonicalPos6486.mint.startsWith("flash:")) return@withContext Pair(false, flashSig)
            ErrorLogger.warn(TAG, "⚠️ Flash close failed for ${closeSymbol} — falling through to Jupiter SPOT close")
            // Fall through to Jupiter close if Flash fails
        }

        if (canonicalPos6486.mint.startsWith("flash:")) return@withContext Pair(false, null)

        // V5.9.600 BUG-3 FIX: SHORT positions were opened via SOL→USDC bridge (not
        // into the target token). On close we therefore swap USDC→SOL, not targetMint→SOL.
        // Force useTokenized=false for non-Flash SHORTs so we hit the USDC close path.
        val isShortBridge = direction == PerpsDirection.SHORT &&
            !(leverage > 1.0 && market != PerpsMarket.DYN && market.isCrypto && closeSymbol in FLASH_SUPPORTED_PUBLIC)

        val tokenizedMint = if (isShortBridge) null else TokenizedAssetRegistry.mintFor(market.symbol)
        val cryptoMint = if (!isShortBridge && (market.isCrypto || !cryptoTargetMintOverride.isNullOrBlank())) {
            cryptoTargetMintOverride
                ?.takeIf { it.isNotBlank() && !it.startsWith("cg:") && !it.startsWith("static:") }
                ?: com.lifecyclebot.perps.crypto.CryptoWrappedAssetMapper.resolveWrappedMint(closeSymbol)
        } else null
        val targetMint = tokenizedMint ?: cryptoMint
        val useTokenized = !isShortBridge && targetMint != null &&
            (market.isStock || market.isCommodity || market.isMetal || market.isForex || market.isCrypto || !cryptoTargetMintOverride.isNullOrBlank())

        val (inputMint, amountUnits) = try {
            val balances = wallet.getTokenAccountsWithDecimalsBounded()
            // V5.9.475 — RPC RESCUE for Markets close path (mirrors V5.9.467
            // in Executor.liveSell). Operator: 'stocks land in host wallet
            // but never complete a sell.' When DexScreener/Triton/Helius
            // return an empty balance map (transient RPC failure), the old
            // code conflated this with 'mint absent from non-empty map'
            // (genuine 'tokens not held') and silently aborted with a
            // misleading 'No <symbol> balance to close — skipping.' log.
            // The token IS in the wallet — the RPC is just broken right
            // now. Returning (false,null) here makes the caller retry,
            // which is correct behaviour, but the log was deceptive.
            // Emit a clearer warn so the operator can distinguish RPC
            // hiccups from genuine empty wallets.
            if (balances.isEmpty()) {
                ErrorLogger.warn(TAG, "🛟 Markets close RPC blip for ${closeSymbol}: balance map EMPTY — RPC degraded, will retry next tick (NOT a real 'no balance')")
                if (cryptoDiagClose) try { com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase("CU_CLOSE_BALANCE_RPC_EMPTY", closeSymbol, targetMint, null, SOL_MINT, null, null, false, "balance map empty; retry") } catch (_: Throwable) {}
                return@withContext Pair(false, null)
            }
            if (useTokenized) {
                val tokenData = balances[targetMint!!]
                if (tokenData == null || tokenData.first <= 0) {
                    ErrorLogger.warn(TAG, "No ${closeSymbol} (${targetMint.take(6)}…) balance to close — non-empty map, mint genuinely absent. Skipping (token not held).")
                    if (cryptoDiagClose) try { com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase("CU_CLOSE_TARGET_ABSENT", closeSymbol, targetMint, targetMint, SOL_MINT, null, null, false, "target token absent from wallet") } catch (_: Throwable) {}
                    return@withContext Pair(false, null)
                }
                val walletRaw = tokenData.raw   // V5.0.8802 — the wallet's own raw amount, never a double round trip
                val canonicalRaw = canonicalPos6486.remainingQtyRaw
                if (canonicalRaw <= java.math.BigInteger.ZERO || walletRaw < canonicalRaw) {
                    ErrorLogger.warn(TAG, "Canonical close quantity unavailable: positionId=$positionId canonical=$canonicalRaw wallet=$walletRaw")
                    return@withContext Pair(false, null)
                }
                val units = canonicalRaw.toLong()
                if (java.math.BigInteger.valueOf(units) != canonicalRaw) {
                    ErrorLogger.warn(TAG, "Canonical close quantity exceeds supported execution range: positionId=$positionId raw=$canonicalRaw")
                    return@withContext Pair(false, null)
                }
                Pair(targetMint, units)
            } else {
                // V5.9.310: USDC-parked or no-mint position close.
                // Use UniversalBridgeEngine.releaseCapital to swap back to SOL.
                // Cap USDC sell at the position's proportional value — not the whole wallet USDC.
                val usdcData = balances[USDC_MINT]
                if (usdcData == null || usdcData.first <= 0) {
                    ErrorLogger.warn(TAG, "No USDC balance to close position ${closeSymbol} — skipping.")
                    if (cryptoDiagClose) try { com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase("CU_CLOSE_USDC_ABSENT", closeSymbol, USDC_MINT, USDC_MINT, SOL_MINT, null, null, false, "USDC fallback absent") } catch (_: Throwable) {}
                    return@withContext Pair(false, null)
                }
                val positionUsdcValue = com.lifecyclebot.engine.SolUsd8418.liveUsdNotionalOrRefuse(sizeSol, "MARKETS_USDC_CLOSE") ?: return@withContext Pair(false, null)
                // Cap at actual USDC balance but never over-sell (protects other concurrent USDC positions)
                val usdcToSell = minOf(positionUsdcValue, usdcData.first * 0.95)  // 5% safety margin
                ErrorLogger.info(TAG, "  🌉 ${closeSymbol}: USDC-parked close | \$${usdcToSell.fmt(2)} USDC → SOL")
                Pair(USDC_MINT, (usdcToSell * 1_000_000).toLong())
            }
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "Failed to read balances on close: ${e.message}")
            return@withContext Pair(false, null)
        }

        if (amountUnits <= 0) {
            ErrorLogger.warn(TAG, "Nothing to close for ${closeSymbol}")
            if (cryptoDiagClose) try { com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase("CU_CLOSE_ZERO_AMOUNT", closeSymbol, targetMint, inputMint, SOL_MINT, amountUnits, null, false, "resolved amount <= 0") } catch (_: Throwable) {}
            return@withContext Pair(false, null)
        }

        val label = if (useTokenized) TokenizedAssetRegistry.routeLabel(market.symbol) else "USDC-legacy"
        ErrorLogger.info(TAG, "  🧾 CLOSE ${closeSymbol} via $label | units=$amountUnits")
        if (cryptoDiagClose) try { com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase("CU_CLOSE_INPUT_RESOLVED", closeSymbol, targetMint, inputMint, SOL_MINT, amountUnits, null, null, "label=$label") } catch (_: Throwable) {}

        // V5.9.105: snapshot input-mint balance BEFORE swap so we can
        // verify the burn actually happened on-chain. Prevents the sell
        // side of the same phantom class that Executor.kt V5.9.102 fixed.
        val sellBalanceBefore = readTokenUi(wallet, inputMint) ?: 0.0

        // V5.0.6986 §THE_RETURN_LEG_PROVED_THE_BURN_AND_NEVER_THE_PROCEEDS.
        //
        // The bridge round trip is "source -> USDC -> target" out and
        // "target -> SOL/USDC" back. UniversalBridgeEngine.releaseCapital is
        // the documented return leg and proves BOTH sides of the swap: it
        // snapshots the output balance, retries the delta read five times with
        // backoff, and returns proofState=SIGNATURE_ONLY_UNPROVED when the
        // proceeds cannot be shown to have landed.
        //
        // It has zero callers. This close path reimplements it inline — the
        // comment forty lines up literally says "Use
        // UniversalBridgeEngine.releaseCapital to swap back to SOL" — and the
        // reimplementation kept only half the proof. verifySellExecuted below
        // confirms the input BURNED; nothing confirms the SOL ARRIVED. A swap
        // that burns the target and lands nothing (failed route leg, output
        // stranded as intermediate USDC) is recorded as CLOSE SUCCESS.
        //
        // Deliberately NOT calling releaseCapital instead: it sells the whole
        // wallet balance of the mint, while this path correctly sells only
        // canonicalPos6486.remainingQtyRaw. Swapping to it would over-sell any
        // concurrent position on the same mint. The missing half is the proof,
        // not the sizing, so the proof is what gets added.
        //
        // Control flow is unchanged: the burn is verified, so the close is
        // real and the position must still be marked closed. An unproved
        // OUTPUT is reported, never silently swallowed, and never used to
        // reopen a position whose tokens are already gone.
        // Native SOL is not an SPL token account, so read it directly rather
        // than through readTokenUi (which only sees token accounts).
        val outBalanceBefore6986 = try { wallet.getSolBalance() } catch (_: Throwable) { Double.NaN }

        val signature = executeJupiterSwap(
            wallet        = wallet,
            walletAddress = walletAddress,
            inputMint     = inputMint,
            outputMint    = SOL_MINT,
            amountLamports = amountUnits,
            slippageBps   = configuredSlippageBps(),
        )

        // V5.9.105: verify sell actually burned the input mint on-chain
        if (signature != null && sellBalanceBefore > 0.0) {
            val sellOk = verifySellExecuted(wallet, inputMint, sellBalanceBefore, market.symbol)
            if (!sellOk) {
                ErrorLogger.warn(TAG, "CLOSE FAILED VERIFY: ${closeSymbol} — tx sig landed but no burn. Not recording close.")
                if (cryptoDiagClose) try { com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase("CU_CLOSE_VERIFY_FAILED", closeSymbol, targetMint, inputMint, SOL_MINT, amountUnits, signature, false, "tx landed but input burn not verified") } catch (_: Throwable) {}
                return@withContext Pair(false, null)
            }
        }
        
        // V5.0.6986 — prove the PROCEEDS landed, the half releaseCapital had
        // and this path lost. Same shape as releaseCapital's SOL branch:
        // retry the delta read with backoff, because the balance lags the
        // signature. Reports only; the burn is already verified above so the
        // close itself stands either way.
        if (signature != null && outBalanceBefore6986.isFinite()) {
            var outDelta6986 = 0.0
            for (attempt in 0 until 5) {
                kotlinx.coroutines.delay(longArrayOf(1_200L, 2_000L, 3_000L, 4_000L, 5_000L)[attempt])
                val now = try { wallet.getSolBalance() } catch (_: Throwable) { Double.NaN }
                if (now.isFinite()) {
                    outDelta6986 = now - outBalanceBefore6986
                    if (outDelta6986 > 0.0) break
                }
            }
            if (outDelta6986 > 0.0) {
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CLOSE_OUTPUT_PROVED_6986")
                } catch (_: Throwable) {}
            } else {
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CLOSE_OUTPUT_UNPROVED_6986")
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "CLOSE_OUTPUT_UNPROVED_6986",
                        "symbol=$closeSymbol inputMint=${inputMint.take(10)} units=$amountUnits " +
                            "sig=${signature.take(20)} solBefore=${"%.6f".format(outBalanceBefore6986)} " +
                            "deltaAfterRetries=${"%.6f".format(outDelta6986)} " +
                            "read=input_burn_verified_but_proceeds_never_observed_check_for_stranded_intermediate",
                    )
                } catch (_: Throwable) {}
                if (cryptoDiagClose) try {
                    com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase(
                        "CU_CLOSE_OUTPUT_UNPROVED_6986", closeSymbol, targetMint, inputMint, SOL_MINT,
                        amountUnits, signature, true, "burn verified; SOL delta never observed",
                    )
                } catch (_: Throwable) {}
            }
        }

        return@withContext if (signature != null) {
            // V5.7.7: Collect fee on close as well
            val feePercent = if (leverage <= 1.0) SPOT_TRADING_FEE_PERCENT else LEVERAGE_TRADING_FEE_PERCENT
            val feeAmountSol = sizeSol * feePercent
            collectTradingFee(wallet, feeAmountSol, market.symbol, "CLOSE")
            
            ErrorLogger.info(TAG, "CLOSE SUCCESS: ${signature.take(24)}...")
            if (cryptoDiagClose) try { com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase("CU_CLOSE_OK", closeSymbol, targetMint, inputMint, SOL_MINT, amountUnits, signature, true, "target sold back to SOL") } catch (_: Throwable) {}
            // V5.9.495p — SELL forensics
            try {
                val sellMint = inputMint
                val sellKey = com.lifecyclebot.engine.LiveTradeLogStore.keyFor(sellMint, System.currentTimeMillis())
                com.lifecyclebot.engine.LiveTradeLogStore.log(
                    tradeKey = sellKey, mint = sellMint, symbol = market.symbol, side = "SELL",
                    phase = com.lifecyclebot.engine.LiveTradeLogStore.Phase.SELL_VERIFY_SOL_RETURNED,
                    message = "✅ ${traderType} close ${closeSymbol} | tx=${signature.take(20)}…",
                    sig = signature, solAmount = sizeSol, traderTag = "PERPS_${traderType.uppercase()}",
                )
            } catch (_: Throwable) {}
            Pair(true, signature)
        } else {
            if (cryptoDiagClose) try { com.lifecyclebot.perps.crypto.CryptoUniverseForensics.logClosePhase("CU_CLOSE_NO_SIGNATURE", closeSymbol, targetMint, inputMint, SOL_MINT, amountUnits, null, false, "Jupiter swap returned no signature") } catch (_: Throwable) {}
            // V5.9.495p — SELL failure forensics
            try {
                val sellKey = com.lifecyclebot.engine.LiveTradeLogStore.keyFor(inputMint, System.currentTimeMillis())
                com.lifecyclebot.engine.LiveTradeLogStore.log(
                    tradeKey = sellKey, mint = inputMint, symbol = market.symbol, side = "SELL",
                    phase = com.lifecyclebot.engine.LiveTradeLogStore.Phase.SELL_FAILED,
                    message = "❌ ${traderType} close ${closeSymbol} — Jupiter swap returned no sig",
                    solAmount = sizeSol, traderTag = "PERPS_${traderType.uppercase()}",
                )
            } catch (_: Throwable) {}
            Pair(false, null)
        }
    }
    
    // Stats getters
    fun getTotalExecutions(): Int = totalExecutions.get()
    fun getSuccessfulExecutions(): Int = successfulExecutions.get()
    fun getFailedExecutions(): Int = failedExecutions.get()
    fun getLastExecutionTime(): Long = lastExecutionTime.get()
    fun getTotalFeesCollected(): Double = totalFeesCollectedSol
    
    fun getSuccessRate(): Double {
        val total = totalExecutions.get()
        return if (total > 0) (successfulExecutions.get().toDouble() / total * 100) else 0.0
    }
    
    fun getStats(): Map<String, Any> = mapOf(
        "totalExecutions" to totalExecutions.get(),
        "successfulExecutions" to successfulExecutions.get(),
        "failedExecutions" to failedExecutions.get(),
        "successRate" to getSuccessRate(),
        "totalFeesCollectedSol" to totalFeesCollectedSol,
        "spotFeePercent" to SPOT_TRADING_FEE_PERCENT * 100,
        "leverageFeePercent" to LEVERAGE_TRADING_FEE_PERCENT * 100,
    )
    
    // Helper
    // V5.9.321: Removed private Double.fmt — uses public PerpsModels.fmt
}
