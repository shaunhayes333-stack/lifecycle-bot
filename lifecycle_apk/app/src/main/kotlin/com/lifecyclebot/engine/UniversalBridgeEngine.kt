package com.lifecyclebot.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SolanaWallet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// ═══════════════════════════════════════════════════════════════════════════════
// 🌉 UNIVERSAL BRIDGE ENGINE — V1.0.0
// ═══════════════════════════════════════════════════════════════════════════════
//
// Allows the bot to operate from ANY token in the wallet — not just SOL.
// Crypto funds a single target-bound order in SOL. Markets may select a fully
// funded stablecoin balance. Jupiter can use SOL → USDC → target internally.
// A separate USDC funding operation is reserved for explicit collateral requests.
//
// Jupiter handles all routing — single-hop or multi-hop as needed.
// No bridge contracts, no external bridges, pure DEX aggregation.
//
// SUPPORTED INPUT TOKENS (auto-detected from wallet):
//   • SOL (native)
//   • USDC, USDT (stable preferred)
//   • WBTC, WETH (major wrapped)
//   • BNB, MATIC, AVAX (wrapped on Solana via Wormhole)
//   • Any SPL token with Jupiter liquidity
// ═══════════════════════════════════════════════════════════════════════════════

object UniversalBridgeEngine {

    private const val TAG = "🌉BridgeEngine"

    /** API 26-safe exact signed-Long conversion with overflow rejection. */
    private fun java.math.BigInteger.toLongExactCompat6487(): Long {
        val value = toLong()
        if (java.math.BigInteger.valueOf(value) != this) throw ArithmeticException("raw quantity exceeds signed Long")
        return value
    }

    // ─── Well-known mint addresses ────────────────────────────────────────────
    const val SOL_MINT    = "So11111111111111111111111111111111111111112"
    const val USDC_MINT   = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    const val USDT_MINT   = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"
    const val WBTC_MINT   = "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh"  // Wormhole WBTC
    const val WETH_MINT   = "7vfCXTUXx5WJV5JADk17DUJ4ksgau7utNKj4b963voxs"  // Wormhole WETH
    const val WBNB_MINT   = "9gP2kCy3wA1ctvYWQk75guqXuzoJGLxfP1r6eDcAQW5"  // Wormhole BNB
    const val WAVAX_MINT  = "KgV1GvrHQmRBY8sHQQeUKwTm2r2h8t4C8qt12Cg1ZUE"  // Wormhole AVAX
    const val WMATIC_MINT = "Gz7VkD4MacbEB6yC5XD3HcumEiYx2EtDYYrfikGsvopG" // Wormhole MATIC

    // Priority order for source token selection (best → worst)
    private val SOURCE_PRIORITY = listOf(
        USDC_MINT, USDT_MINT, SOL_MINT,
        WBTC_MINT, WETH_MINT, WBNB_MINT, WAVAX_MINT, WMATIC_MINT
    )

    // Known token decimals (fallback if wallet doesn't report)
    private val TOKEN_DECIMALS = mapOf(
        SOL_MINT   to 9,
        USDC_MINT  to 6,
        USDT_MINT  to 6,
        WBTC_MINT  to 8,
        WETH_MINT  to 8,
        WBNB_MINT  to 8,
        WAVAX_MINT to 8,
        WMATIC_MINT to 8,
    )

    // Approximate USD prices for capacity estimation (updated on each balance scan)
    private val approxPricesUsd = ConcurrentHashMap<String, Double>().apply {
        put(USDC_MINT,  1.0)
        put(USDT_MINT,  1.0)
    }

    // Stats
    private val bridgesExecuted = AtomicInteger(0)
    private val bridgesFailed   = AtomicInteger(0)

    // ─── Jupiter instance ─────────────────────────────────────────────────────
    private val jupiter = JupiterApi("")

    // ═══════════════════════════════════════════════════════════════════════════
    // RESULT TYPES
    // ═══════════════════════════════════════════════════════════════════════════

    data class BridgeResult(
        val success: Boolean,
        val sourceMint: String,       // what we pulled capital from
        val targetMint: String,       // what we ended up with
        val targetAmountRaw: Long,    // raw units of target token
        val targetAmountUi: Double,   // human-readable amount
        val swapTxSig: String?,       // Jupiter tx sig (null if no swap needed)
        val errorMsg: String = "",
        val targetDecimals: Int = 0,
        val proofState: String = "UNKNOWN",
        // V5.0.7673 — exact output amount from the quote actually used to build
        // the submitted Jupiter transaction. Zero means no measured swap.
        val expectedTargetRaw7673: Long = 0L,
        val receiptPrincipalSol9764: Double = 0.0,
        val receiptFeeSol9764: Double = 0.0,
    )

    data class WalletCapacity(
        val totalUsdValue: Double,
        val bestSourceMint: String,
        val bestSourceUsdValue: Double,
        val allBalances: Map<String, Double>,  // mint → UI amount
        val allUsdValues: Map<String, Double>, // mint → USD value
    )

    // ═══════════════════════════════════════════════════════════════════════════
    // PUBLIC API
    // ═══════════════════════════════════════════════════════════════════════════

    /**
     * Scan wallet and return total capacity + best source token.
     * Call before deciding trade size so you know what's available.
     */
    suspend fun scanWalletCapacity(wallet: SolanaWallet): WalletCapacity = withContext(Dispatchers.IO) {
        val balances  = mutableMapOf<String, Double>()
        val usdValues = mutableMapOf<String, Double>()

        try {
            // Native SOL
            val sol = wallet.getSolBalance()
            if (sol > 0.001) {
                balances[SOL_MINT] = sol
                // V5.0.8418 — SOL is valued only at the live observed rate; unknown stays unvalued
                // (never a $150 constant, and never cached here where it could go stale).
                val solPriceUsd = SolUsd8418.liveOrNull()
                if (solPriceUsd != null) usdValues[SOL_MINT] = sol * solPriceUsd else SolUsd8418.refuse("BRIDGE_CAPACITY")
            }
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "SOL balance error: ${e.message}")
        }

        try {
            // SPL tokens
            val tokens = wallet.getTokenAccountsWithDecimalsBounded()
            tokens.forEach { (mint, tokenAmount) ->
                val amount = tokenAmount.uiDoubleForDisplay()
                // An SPL wSOL account cannot replace the fee payer's native balance.
                if (mint != SOL_MINT && tokenAmount.raw.signum() > 0) {
                    balances[mint] = amount
                    // Get USD value from known prices or Jupiter quote
                    val usdVal = estimateUsdValue(mint, amount)
                    usdValues[mint] = usdVal
                }
            }
        } catch (e: Exception) {
            ErrorLogger.warn(TAG, "SPL token scan error: ${e.message}")
        }

        // Find best source by priority list, then by USD value
        val bestMint = SOURCE_PRIORITY.firstOrNull { balances.containsKey(it) && (usdValues[it] ?: 0.0) > 1.0 }
            ?: balances.maxByOrNull { usdValues[it.key] ?: 0.0 }?.key
            ?: SOL_MINT

        val totalUsd   = usdValues.values.sum()
        val bestUsd    = usdValues[bestMint] ?: 0.0

        ErrorLogger.info(TAG, "💼 Wallet capacity: \$${"%.2f".format(totalUsd)} total | best=${mintLabel(bestMint)} \$${"%.2f".format(bestUsd)}")

        WalletCapacity(
            totalUsdValue      = totalUsd,
            bestSourceMint     = bestMint,
            bestSourceUsdValue = bestUsd,
            allBalances        = balances.toMap(),
            allUsdValues       = usdValues.toMap(),
        )
    }

    /**
     * Convert any held token → USDC (intermediate step before buying target).
     * If source IS USDC already, no swap needed.
     *
     * @param wallet  Connected wallet
     * @param sourceMint  Token to convert FROM (use scanWalletCapacity to pick best)
     * @param sizeUsd  How many USD worth to convert
     * @return BridgeResult
     */
    suspend fun bridgeToUsdc(
        wallet: SolanaWallet,
        sourceMint: String,
        sizeUsd: Double,
    ): BridgeResult = withContext(Dispatchers.IO) {

        if (sourceMint == USDC_MINT) {
            // Already USDC — just confirm balance is enough
            val row = try { wallet.getTokenAccountsWithDecimalsBounded()[USDC_MINT] } catch (_: Exception) { null }
            val rawAmount = CryptoBridgeReceipt9764.fullUsdcRaw(sizeUsd, row?.raw, row?.decimals)
            if (rawAmount != null) {
                return@withContext BridgeResult(
                    success        = true,
                    sourceMint     = USDC_MINT,
                    targetMint     = USDC_MINT,
                    targetAmountRaw= rawAmount,
                    targetAmountUi = rawAmount / 1_000_000.0,
                    swapTxSig      = null,
                    targetDecimals = 6,
                    proofState     = "BALANCE_CONFIRMED_NO_SWAP",
                )
            } else {
                return@withContext BridgeResult(false, USDC_MINT, USDC_MINT, 0, 0.0, null, "Insufficient USDC balance")
            }
        }

        // Calculate how much of source token = sizeUsd
        val sourcePrice = priceUsd8418(sourceMint)
        if (sourcePrice <= 0) {
            return@withContext BridgeResult(false, sourceMint, USDC_MINT, 0, 0.0, null, "Cannot price $sourceMint")
        }

        val sourceAmount = sizeUsd / sourcePrice
        val sourceDecimals = TOKEN_DECIMALS[sourceMint] ?: 9
        val sourceAmountRaw: Long

        if (sourceMint == SOL_MINT) {
            sourceAmountRaw = (sourceAmount * 1_000_000_000L).toLong()
        } else {
            val balance = try { wallet.getTokenAccountsWithDecimalsBounded()[sourceMint] } catch (_: Exception) { null }
            if (balance == null || balance.first < sourceAmount * 0.95) {
                return@withContext BridgeResult(false, sourceMint, USDC_MINT, 0, 0.0, null,
                    "Insufficient ${mintLabel(sourceMint)}: have ${balance?.first ?: 0.0}, need $sourceAmount")
            }
            sourceAmountRaw = (sourceAmount * Math.pow(10.0, sourceDecimals.toDouble())).toLong()
        }

        ErrorLogger.info(TAG, "🌉 Bridging ${mintLabel(sourceMint)} → USDC | \$${"%.2f".format(sizeUsd)} | ${sourceAmount.fmt(6)} ${mintLabel(sourceMint)}")

        val swap = executeJupiterSwapMeasured7673(
            wallet        = wallet,
            inputMint     = sourceMint,
            outputMint    = USDC_MINT,
            amountRaw     = sourceAmountRaw,
            slippageBps   = 150,
        )

        if (swap == null) {
            bridgesFailed.incrementAndGet()
            return@withContext BridgeResult(false, sourceMint, USDC_MINT, 0, 0.0, null, "Jupiter swap failed")
        }

        val txSig = swap.signature
        val fill6486 = verifyTargetDelta6486(wallet, USDC_MINT, txSig, sourceMint, sourceAmountRaw, swap.senderTipLamports)
            ?: run {
                bridgesFailed.incrementAndGet()
                return@withContext BridgeResult(false, sourceMint, USDC_MINT, 0, 0.0, txSig,
                    "USDC output delta unproved after bridge", proofState = "SIGNATURE_ONLY_UNPROVED")
            }
        bridgesExecuted.incrementAndGet()
        ErrorLogger.info(TAG, "✅ Bridge complete: ${fill6486.ui} USDC | tx=${txSig.take(16)} proof=${fill6486.proof}")
        BridgeResult(true, sourceMint, USDC_MINT, fill6486.raw, fill6486.ui, txSig,
            targetDecimals = fill6486.decimals, proofState = fill6486.proof)
    }

    private data class VerifiedDelta6486(val raw: Long, val ui: Double, val decimals: Int, val proof: String)

    private fun verifyTargetDelta6486(
        wallet: SolanaWallet, targetMint: String, signature: String, sourceMint: String, sourceRaw: Long,
        senderTipLamports: Long = 0L,
    ): VerifiedDelta6486? = confirmedFill9764(wallet, signature, targetMint, sourceMint, sourceRaw, senderTipLamports)?.let {
        VerifiedDelta6486(it.raw, it.ui, it.decimals, CryptoBridgeReceipt9764.TARGET_PROOF)
    }

    // Bounded, parallel RPC read, no fixed sleeps. A missing receipt is pending.
    // Never infer a fill or ownership of intermediate funds from unrelated wallet inventory.
    private fun confirmedFill9764(wallet: SolanaWallet, signature: String, target: String, source: String, raw: Long,
                                  senderTipLamports: Long) =
        try {
            CryptoBridgeReceipt9764.buy(wallet.confirmedTransaction9742(signature), wallet.publicKeyB58, signature,
                target, source, raw, SOL_MINT, senderTipLamports)?.also { WalletAccountCache.bustNow() }
        } catch (_: Exception) { null }

    /** A single atomic swap. Explicit SOL tickets skip automatic wallet source selection. */
    suspend fun prepareCapital(
        wallet: SolanaWallet,
        targetMint: String,
        sizeUsd: Double,
        sourceMint: String? = null,
        prevalidatedQuote7444: com.lifecyclebot.network.SwapQuote? = null,
        cryptoBuyImpactLimit8870: Double? = null,
        spotTicketSol9764: Double? = null,
        allowSpot9764: (() -> Boolean)? = null,
        currentCrypto9773: ((String) -> Boolean)? = null,
    ): BridgeResult = withContext(Dispatchers.IO) {

        if (!sizeUsd.isFinite() || sizeUsd <= 0.0) return@withContext BridgeResult(
            false, sourceMint.orEmpty(), targetMint, 0, 0.0, null, "Invalid order size")
        if (cryptoBuyImpactLimit8870 != null && (sourceMint != SOL_MINT || targetMint == SOL_MINT ||
                spotTicketSol9764 != null || prevalidatedQuote7444 == null))
            return@withContext BridgeResult(false, sourceMint.orEmpty(), targetMint, 0, 0.0, null, "Missing exact SOL order")
        val src = sourceMint ?: run {
            val capacity = scanWalletCapacity(wallet)
            // The ticket must fit entirely in one source. A small stable balance
            // never trims an order, and SOL must still cover rent and fees.
            val availableSol = capacity.allBalances[SOL_MINT] ?: 0.0
            if (spotTicketSol9764 != null && (!spotTicketSol9764.isFinite() || spotTicketSol9764 <= 0.0 ||
                    !availableSol.isFinite() || availableSol < 0.012)) return@withContext BridgeResult(
                false, "", targetMint, 0, 0.0, null, "Missing spot ticket or SOL reserve")
            val sources = if (spotTicketSol9764 == null) SOURCE_PRIORITY else listOf(USDC_MINT, USDT_MINT, SOL_MINT)
            sources.firstOrNull {
                it != targetMint && if (it == SOL_MINT && spotTicketSol9764 != null)
                    AtomicSpotRoute9774.funded(availableSol, (spotTicketSol9764 * 1e9).toLong(), 0.012) else (capacity.allUsdValues[it] ?: 0.0) >= sizeUsd
            }
                ?: return@withContext BridgeResult(false, "", targetMint, 0, 0.0, null, "No single source covers full order")
        }

        ErrorLogger.info(TAG, "🌉 prepareCapital: \$${"%.2f".format(sizeUsd)} | src=${mintLabel(src)} → target=${mintLabel(targetMint)}")

        // Step 2: if source == target, just confirm balance
        if (src == targetMint) {
            val tokenAmount = if (targetMint == SOL_MINT) null else try { wallet.getTokenAccountsWithDecimalsBounded()[targetMint] } catch (_: Throwable) { null }
            val availableUi = if (targetMint == SOL_MINT) try { wallet.getSolBalance() } catch (_: Throwable) { 0.0 } else tokenAmount?.uiDoubleForDisplay() ?: 0.0
            val decimals = if (targetMint == SOL_MINT) 9 else tokenAmount?.decimals ?: (TOKEN_DECIMALS[targetMint] ?: 9)
            val price = priceUsd8418(targetMint)
            val requestedUi = if (price > 0.0) sizeUsd / price else 0.0
            if (requestedUi <= 0.0 || availableUi + 1e-12 < requestedUi) {
                return@withContext BridgeResult(false, src, targetMint, 0, 0.0, null,
                    "Insufficient already-held ${mintLabel(targetMint)} for requested allocation")
            }
            val raw = try {
                java.math.BigDecimal.valueOf(requestedUi).movePointRight(decimals).toBigInteger().toLongExactCompat6487()
            } catch (_: ArithmeticException) {
                return@withContext BridgeResult(false, src, targetMint, 0, 0.0, null,
                    "Requested raw quantity exceeds supported execution range", targetDecimals = decimals,
                    proofState = "RAW_QUANTITY_OVERFLOW_REJECTED_6487")
            }
            return@withContext BridgeResult(true, src, targetMint, raw, requestedUi, null,
                targetDecimals = decimals, proofState = "BALANCE_CONFIRMED_NO_SWAP")
        }

        // Step 3: if target == USDC, single hop source → USDC
        if (targetMint == USDC_MINT && cryptoBuyImpactLimit8870 == null && spotTicketSol9764 == null) {
            return@withContext bridgeToUsdc(wallet, src, sizeUsd)
        }

        // ════════════════════════════════════════════════════════════════════
        // Step 5 — V5.9.495z19 SINGLE-HOP REWRITE.
        //
        // OPERATOR-MANDATED FIX: do NOT do a manual SOL → USDC then USDC →
        // target. That's two separate non-atomic Jupiter swaps that left the
        // wallet stranded with USDC if leg-2 failed (the "STRIKE only bought
        // USDC" bug). It also poisoned EntryAI with phantom successes.
        //
        // The correct path on Solana is ONE Jupiter call with
        //   inputMint  = source mint (e.g. SOL)
        //   outputMint = target mint (e.g. STRIKE)
        // Jupiter Meta-Aggregator routes through USDC internally as needed,
        // and the route is atomic — either the target lands or the whole
        // transaction reverts. No intermediate-asset stranding possible.
        //
        // If the user genuinely wants a non-atomic two-leg flow (e.g. to
        // accumulate USDC reserve first), they should call bridgeToUsdc()
        // directly. prepareCapital() now ONLY does atomic single-call routes.
        // ════════════════════════════════════════════════════════════════════

        val sourcePrice = priceUsd8418(src)
        if (sourcePrice <= 0) {
            return@withContext BridgeResult(false, src, targetMint, 0, 0.0, null, "Cannot price ${mintLabel(src)}")
        }
        val sourceAmount = sizeUsd / sourcePrice
        val sourceDecimals = TOKEN_DECIMALS[src] ?: 9
        // V5.0.7444 — if the caller already proved a binding quote for this
        // exact route, preserve its exact inAmount. Recomputing from USD/SOL
        // and then requesting a second quote created a route-proof/build race.
        val proven7444 = prevalidatedQuote7444?.takeIf {
            it.inputMint == src && it.outputMint == targetMint && it.inAmount > 0L
        }
        if (cryptoBuyImpactLimit8870 != null && proven7444 == null)
            return@withContext BridgeResult(false, src, targetMint, 0, 0.0, null, "Missing exact SOL order")
        val sourceAmountRaw: Long = proven7444?.inAmount ?: if (src == USDC_MINT || src == USDT_MINT) {
            val row = try { wallet.getTokenAccountsWithDecimalsBounded()[src] } catch (_: Exception) { null }
            CryptoBridgeReceipt9764.fullUsdcRaw(sizeUsd, row?.raw, row?.decimals)
                ?: return@withContext BridgeResult(false, src, targetMint, 0, 0.0, null, "Full stablecoin balance unproved")
        } else if (src == SOL_MINT) {
            ((spotTicketSol9764 ?: sourceAmount) * 1_000_000_000L).toLong()
        } else {
            (sourceAmount * Math.pow(10.0, sourceDecimals.toDouble())).toLong()
        }
        if (sourceAmountRaw <= 0) {
            return@withContext BridgeResult(false, src, targetMint, 0, 0.0, null,
                "Computed source amount is 0 (${mintLabel(src)} bal too low for \$${"%.2f".format(sizeUsd)})")
        }

        com.lifecyclebot.engine.execution.Forensics.log(
            com.lifecyclebot.engine.execution.Forensics.Event.JUPITER_V2_ORDER_REQUEST,
            mint = targetMint,
            msg = "single-hop ${mintLabel(src)} → ${mintLabel(targetMint)} amt=$sourceAmountRaw",
        )

        val swap7673 = executeJupiterSwapMeasured7673(
            wallet      = wallet,
            inputMint   = src,
            outputMint  = targetMint,        // ← SINGLE atomic call to the real target
            amountRaw   = sourceAmountRaw,
            slippageBps = if (src == USDC_MINT) 150 else 200,
            prevalidatedQuote7444 = proven7444,
            cryptoBuyImpactLimit8870 = cryptoBuyImpactLimit8870,
            spotTicketSol9764 = spotTicketSol9764,
            allowSpot9764 = allowSpot9764,
            currentCrypto9773 = currentCrypto9773,
        ) ?: run {
            bridgesFailed.incrementAndGet()
            com.lifecyclebot.engine.execution.ExecutionStatusRegistry.stamp(
                targetMint,
                com.lifecyclebot.engine.execution.ExecutionStatus.FAILED_TX_CONFIRMED,
            )
            com.lifecyclebot.engine.execution.Forensics.log(
                com.lifecyclebot.engine.execution.Forensics.Event.BUY_FAILED_NO_TARGET_TOKEN,
                mint = targetMint,
                msg = "single-hop swap failed (no signature)",
            )
            return@withContext BridgeResult(false, src, targetMint, 0, 0.0, null,
                "Atomic ${mintLabel(src)}→${mintLabel(targetMint)} swap failed — no fallback to two-leg per V5.9.495z19 rule")
        }
        val txSig = swap7673.signature

        val fill9764 = confirmedFill9764(wallet, txSig, targetMint, src, sourceAmountRaw, swap7673.senderTipLamports)
            ?: run {
                com.lifecyclebot.engine.execution.ExecutionStatusRegistry.stamp(
                    targetMint, com.lifecyclebot.engine.execution.ExecutionStatus.BROADCAST)
                return@withContext BridgeResult(
                    false, src, targetMint, 0L, 0.0, txSig, "Signed swap awaiting its target receipt",
                    proofState = "SIGNATURE_ONLY_UNPROVED",
                    expectedTargetRaw7673 = swap7673.expectedOutRaw,
                )
            }
        com.lifecyclebot.network.SignedTxLedger8085.transition(txSig, com.lifecyclebot.network.SignedTxLedger8085.State.CONFIRMED)
        val deltaRaw = fill9764.raw
        val deltaUi = fill9764.ui
        bridgesExecuted.incrementAndGet()
        com.lifecyclebot.engine.execution.ExecutionStatusRegistry.stamp(
            targetMint,
            com.lifecyclebot.engine.execution.ExecutionStatus.FINAL_TOKEN_VERIFIED,
        )
        com.lifecyclebot.engine.execution.Forensics.log(
            com.lifecyclebot.engine.execution.Forensics.Event.FINAL_TOKEN_VERIFIED,
            mint = targetMint,
            msg = "raw=$deltaRaw ui=$deltaUi tx=${txSig.take(12)}",
        )
        ErrorLogger.info(TAG, "✅ Single-hop atomic complete: ${mintLabel(src)} → ${mintLabel(targetMint)} | " +
            "ui=${"%.6f".format(deltaUi)} | tx=${txSig.take(16)}")

        BridgeResult(
            success        = true,
            sourceMint     = src,
            targetMint     = targetMint,
            targetAmountRaw= deltaRaw,
            targetAmountUi = deltaUi,
            swapTxSig      = txSig,
            targetDecimals = fill9764.decimals,
            proofState     = CryptoBridgeReceipt9764.TARGET_PROOF,
            receiptPrincipalSol9764 = fill9764.principalSol,
            receiptFeeSol9764 = fill9764.feeSol,
            expectedTargetRaw7673 = swap7673.expectedOutRaw,
        )
    }

    /**
     * Close a trade position — swap target token back to preferred holding.
     * After close: target → USDC or SOL (based on original source).
     */
    suspend fun releaseCapital(
        wallet: SolanaWallet,
        targetMint: String,
        returnToMint: String = USDC_MINT,
    ): BridgeResult = withContext(Dispatchers.IO) {
        if (targetMint == returnToMint) {
            val tokenAmount = if (returnToMint == SOL_MINT) null else try { wallet.getTokenAccountsWithDecimalsBounded()[returnToMint] } catch (_: Throwable) { null }
            val ui = if (returnToMint == SOL_MINT) wallet.getSolBalance() else tokenAmount?.uiDoubleForDisplay() ?: 0.0
            val decimals = if (returnToMint == SOL_MINT) 9 else tokenAmount?.decimals ?: 0
            return@withContext BridgeResult(true, targetMint, returnToMint, 0, ui, null,
                targetDecimals = decimals, proofState = "BALANCE_CONFIRMED_NO_SWAP")
        }
        val accountsBefore = try { wallet.getTokenAccountsWithDecimalsBounded() } catch (_: Throwable) { emptyMap() }
        val input = accountsBefore[targetMint]
        val inputDecimals = if (targetMint == SOL_MINT) 9 else input?.second ?: 0
        val inputUi = if (targetMint == SOL_MINT) (wallet.getSolBalance() - 0.01).coerceAtLeast(0.0) else input?.first ?: 0.0
        val balRaw = try {
            java.math.BigDecimal.valueOf(inputUi).movePointRight(inputDecimals).toBigInteger().toLongExactCompat6487()
        } catch (_: ArithmeticException) {
            return@withContext BridgeResult(false, targetMint, returnToMint, 0, 0.0, null,
                "Release raw quantity exceeds supported execution range", targetDecimals = inputDecimals,
                proofState = "RAW_QUANTITY_OVERFLOW_REJECTED_6487")
        }
        if (balRaw <= 0L) return@withContext BridgeResult(false, targetMint, returnToMint, 0, 0.0, null, "Nothing to release")
        val txSig = executeJupiterSwap(wallet, targetMint, returnToMint, balRaw, 200)
            ?: return@withContext BridgeResult(false, targetMint, returnToMint, 0, 0.0, null, "Release swap failed")
        val fill = if (returnToMint == SOL_MINT) {
            // V5.0.8418 — the release's own receipt (owner lamport delta of txSig), not a whole-wallet SOL diff that
            // also counted every concurrent transfer and other position's trade. No receipt = unproved.
            com.lifecyclebot.engine.execution.TxParseHelper.parseAllWithBackoff(wallet, txSig, 20_000L)
                ?.takeIf { it.metaErr == null && it.solDeltaLamports > 0L }
                ?.let { VerifiedDelta6486(it.solDeltaLamports, it.solDeltaLamports.toDouble() / 1_000_000_000.0, 9, "TX_RECEIPT_OWNER_SOL_DELTA_8418") }
        } else verifyTargetDelta6486(wallet, returnToMint, txSig, targetMint, balRaw)
        if (fill == null || fill.raw <= 0L) {
            bridgesFailed.incrementAndGet()
            return@withContext BridgeResult(false, targetMint, returnToMint, 0, 0.0, txSig,
                "Release signature exists but output delta is unproved", proofState = "SIGNATURE_ONLY_UNPROVED")
        }
        bridgesExecuted.incrementAndGet()
        ErrorLogger.info(TAG, "✅ Capital released: ${mintLabel(targetMint)} → ${mintLabel(returnToMint)} ui=${fill.ui} tx=${txSig.take(16)}")
        BridgeResult(true, targetMint, returnToMint, fill.raw, fill.ui, txSig,
            targetDecimals = fill.decimals, proofState = fill.proof)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // INTERNAL HELPERS
    // ═══════════════════════════════════════════════════════════════════════════

    internal data class JupiterSwapMeasurement7673(
        val signature: String,
        val expectedOutRaw: Long,
        val senderTipLamports: Long = 0L,
    )

    /** Last asynchronous read before the final signer, authority and age checks. A timeout
     * is an unsigned hold. The bounded read bypasses the 1.5 s planning balance cache. */
    internal fun requireSpotReserve9774(wallet: SolanaWallet, principalLamports: Long, markets: Boolean = false) {
        val response = try {
            val params = org.json.JSONArray().put(wallet.publicKeyB58)
                .put(org.json.JSONObject().put("commitment", "confirmed"))
            wallet.boundedTradeRead9292("getBalance", params, 1_500L)
        } catch (ce: java.util.concurrent.CancellationException) { throw ce }
          catch (_: Exception) { null }
        val live = com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL
        val reserve = if (markets) maxOf(0.012, live) else live
        if (!AtomicSpotRoute9774.coversSpend(response, principalLamports, reserve))
            throw CryptoLiveQuoteBoundary8870.Wait("SPOT_NATIVE_RESERVE_UNPROVEN_9774")
    }

    /**
     * V5.0.7673 — execute and retain the exact quote that built the submitted tx.
     * If a supplied quote is stale and 422 forces a requote, expectedOutRaw is
     * from that replacement quote, never the stale caller quote.
     */
    internal suspend fun executeJupiterSwapMeasured7673(
        wallet: SolanaWallet,
        inputMint: String,
        outputMint: String,
        amountRaw: Long,
        slippageBps: Int,
        prevalidatedQuote7444: com.lifecyclebot.network.SwapQuote? = null,
        cryptoBuyImpactLimit8870: Double? = null,
        spotTicketSol9764: Double? = null,
        allowSpot9764: (() -> Boolean)? = null,
        currentCrypto9773: ((String) -> Boolean)? = null,
    ): JupiterSwapMeasurement7673? = withContext(Dispatchers.IO) {
        // V5.0.7326 — the crypto / markets swap now runs the meme pipeline:
        // execution scope (our own backoff can't refuse it), a BINDING quote
        // with the wallet as taker (an RFQ decline surfaces here, and v6 is
        // tried — 7241), and a Helius Sender envelope on the built tx
        // (senderCompatible), instead of a non-binding Ultra quote re-ordered
        // at build time and sent with no Sender, no Jito.
        com.lifecyclebot.network.ExitHttpScope7314.run {
            if (cryptoBuyImpactLimit8870 != null) return@run executeCryptoBuySwap8870(
                wallet, inputMint, outputMint, amountRaw, slippageBps, prevalidatedQuote7444, cryptoBuyImpactLimit8870,
                currentCrypto9773)
            val spotBuy9764 = spotTicketSol9764 != null
            val ticketLamports = ((spotTicketSol9764 ?: 0.0) * 1_000_000_000.0).toLong()
            if (spotBuy9764 && (ticketLamports <= 0L || (inputMint == SOL_MINT && ticketLamports != amountRaw)))
                return@withContext null
            var supplied7444 = prevalidatedQuote7444?.takeIf {
                it.inputMint == inputMint && it.outputMint == outputMint &&
                    it.inAmount == amountRaw && it.outAmount > 0L
            }
            for (attempt7444 in 0..1) {
                var signing9764 = false
                try {
                    fun primary() = jupiter.getQuoteWithTaker(
                        inputMint  = inputMint,
                        outputMint = outputMint,
                        amountRaw  = amountRaw,
                        slippageBps= slippageBps,
                        taker      = wallet.publicKeyB58,
                    )
                    val quote = supplied7444 ?: if (spotBuy9764)
                        jupiter.spotQuote9774(inputMint, outputMint, amountRaw, slippageBps, 5.0, ::primary)
                    else primary()
                    if (!CryptoBridgeReceipt9764.exactQuote(quote.raw, inputMint, outputMint, amountRaw, quote.outAmount)) return@withContext null
                    if (spotBuy9764 && !AtomicSpotRoute9774.exact(quote, inputMint, outputMint, amountRaw, slippageBps))
                        return@withContext null
                    if (quote.outAmount <= 0) {
                        ErrorLogger.warn(TAG, "Quote returned 0 output for ${mintLabel(inputMint)} → ${mintLabel(outputMint)}")
                        return@withContext null
                    }
                    if (quote.priceImpactPct > 5.0) {
                        ErrorLogger.warn(TAG, "Price impact too high: ${quote.priceImpactPct}% > 5%")
                        return@withContext null
                    }
                    if (supplied7444 != null) {
                        try { PipelineHealthCollector.labelInc("CRYPTO_PROVEN_QUOTE_REUSED_7444") } catch (_: Throwable) {}
                    }

                    if (spotBuy9764) com.lifecyclebot.engine.truth.SellProof9115.start9115(
                        "markets:$outputMint:${quote.outAmount}", quote.outAmount, { raw -> cryptoExitQuote9764(outputMint, raw) })
                    val txResult = jupiter.buildSwapTx(quote, wallet.publicKeyB58, senderTipLamports = SENDER_TIP_LAMPORTS_7326)
                    if (txResult.txBase64.isEmpty()) {
                        ErrorLogger.warn(TAG, "Empty swap tx for bridge")
                        return@withContext null
                    }
                    try {
                        PipelineHealthCollector.labelInc(
                            if (txResult.senderCompatible) "BRIDGE_SWAP_SENDER_ENVELOPE_7326" else "BRIDGE_SWAP_NO_SENDER_ENVELOPE_7326",
                        )
                    } catch (_: Throwable) {}

                    val execution = txResult.executionQuote8521 ?: return@withContext null
                    if (!CryptoBridgeReceipt9764.exactQuote(execution.raw, inputMint, outputMint, amountRaw, execution.outAmount) ||
                        !execution.priceImpactPct.isFinite() || execution.priceImpactPct > 5.0) return@withContext null
                    if (spotBuy9764) {
                        if (!AtomicSpotRoute9774.exact(execution, inputMint, outputMint, amountRaw, slippageBps))
                            return@withContext null
                        val reverse = com.lifecyclebot.engine.truth.SellProof9115.takeOrQuote9738(
                            "markets:$outputMint:${execution.outAmount}", execution.outAmount,
                            { raw -> cryptoExitQuote9764(outputMint, raw) })
                        // Spot closes to native SOL, including a Markets ticket funded by six-decimal stables.
                        if (BuyRouteSafety8522.sellableRawRefusal9773(ticketLamports, execution.outAmount, reverse.outAmount) != null)
                            return@withContext null
                        requireSpotReserve9774(wallet, if (inputMint == SOL_MINT) amountRaw else 0L, markets = true)
                        if (allowSpot9764?.invoke() == false) return@withContext null
                        if (WalletManager.getWallet()?.publicKeyB58 != wallet.publicKeyB58 ||
                            !BuyRouteSafety8522.quoteFresh8522(execution.receivedAtMs8521, System.currentTimeMillis()) ||
                            outputMint in com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.pendingEntryLivePositions8418() ||
                            com.lifecyclebot.network.SignedTxLedger8085.unresolvedFor(outputMint, "BUY") != null)
                            return@withContext null
                        com.lifecyclebot.network.SignedTxLedger8085.intend(
                            com.lifecyclebot.network.SignedTxLedger8085.Intent(outputMint, "BUY", route = "MARKETS_SPOT_BUY"))
                    }
                    signing9764 = true
                    val sig7673 = try {
                        wallet.signSendAndConfirm(
                            txBase64 = txResult.txBase64,
                            useJito = false,
                            jitoTipLamports = 0,
                            ultraRequestId = if (execution.isUltra) txResult.requestId else null,
                            jupiterApiKey = "",
                            isRfqRoute = txResult.isRfqRoute,
                            senderCompatible = txResult.senderCompatible,
                        )
                    } catch (e: com.lifecyclebot.network.SolanaWallet.SentButUnconfirmed7733) {
                        // V5.0.8085 — sent, confirmation unknown: keep the signature (no fresh-quote second order).
                        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TX_SUBMIT_OUTCOME_UNKNOWN_ADOPTED_BRIDGE_SWAP_8085") } catch (_: Throwable) {}
                        e.signature
                    }
                    return@withContext sig7673?.takeIf { it.isNotBlank() }?.let {
                        JupiterSwapMeasurement7673(it, execution.outAmount, txResult.senderTipLamports)
                    }
                } catch (e: Exception) {
                    if (!signing9764 && attempt7444 == 0 && e.message?.contains("422") == true) {
                        // Binding tx went stale. Drop the supplied quote and retry
                        // once from a fresh quote, matching MarketsLiveExecutor.
                        supplied7444 = null
                        try { PipelineHealthCollector.labelInc("CRYPTO_PROVEN_QUOTE_STALE_REQUOTE_7444") } catch (_: Throwable) {}
                        continue
                    }
                    ErrorLogger.error(TAG, "Jupiter bridge swap error: ${e.message}", e)
                    return@withContext null
                }
            }
            null
        }
    }

    private fun cryptoExitQuote9764(mint: String, raw: Long): com.lifecyclebot.network.SwapQuote {
        val budget = com.lifecyclebot.network.ExitQuoteBudget7863.begin(budgetMs = 2_000L)
        try {
            return com.lifecyclebot.network.ExitHttpScope7314.run {
                jupiter.spotQuote9774(mint, SOL_MINT, raw, 1_500, 3.0) {
                    jupiter.getQuote(mint, SOL_MINT, raw, 1_500)
                }
            }.also {
                require(AtomicSpotRoute9774.exact(it, mint, SOL_MINT, raw, 2_500))
                require(it.priceImpactPct in 0.0..3.0) { "Spot exit impact exceeds the close route limit" }
            }
        } finally { budget.close() }
    }

    /** Crypto's exact unsigned quote may be refreshed once; confirmed/uncertain sends never return to this build loop. */
    private fun executeCryptoBuySwap8870(
        wallet: SolanaWallet, inputMint: String, outputMint: String, amountRaw: Long, slippageBps: Int,
        initialQuote: com.lifecyclebot.network.SwapQuote?, impactLimit: Double,
        currentCrypto9773: ((String) -> Boolean)?,
    ): JupiterSwapMeasurement7673? = CryptoLiveQuoteBoundary8870.execute(
        request = CryptoLiveQuoteBoundary8870.Request(inputMint, outputMint, amountRaw, impactLimit),
        initialQuote = initialQuote,
        fetchQuote = {
            jupiter.spotQuote9774(inputMint, outputMint, amountRaw, slippageBps, impactLimit) {
                jupiter.getQuoteWithTaker(inputMint, outputMint, amountRaw, slippageBps, wallet.publicKeyB58)
            }
        },
        observe = { q -> CryptoLiveQuoteBoundary8870.Observation(q.inputMint, q.outputMint, q.inAmount,
            q.outAmount, q.receivedAtMs8521, q.priceImpactPct) },
        build = { q ->
            require(AtomicSpotRoute9774.exact(q, inputMint, outputMint, amountRaw, slippageBps)) {
                "CRYPTO_QUOTE_PROVIDER_MISMATCH_9764"
            }
            com.lifecyclebot.engine.truth.SellProof9115.start9115("crypto:$outputMint:${q.outAmount}", q.outAmount,
                { raw -> cryptoExitQuote9764(outputMint, raw) })
            jupiter.buildSwapTx(q, wallet.publicKeyB58, senderTipLamports = SENDER_TIP_LAMPORTS_7326).also {
                require(it.txBase64.isNotEmpty()) { "CRYPTO_BUY_BUILD_EMPTY_8870" }
            }
        },
        builtQuote = { built, _ -> built.executionQuote8521
            ?: throw CryptoLiveQuoteBoundary8870.Wait("BUILT_QUOTE_UNPROVEN") },
        send = { built, quote ->
            require(AtomicSpotRoute9774.exact(quote, inputMint, outputMint, amountRaw, slippageBps)) {
                "CRYPTO_BUILT_PROVIDER_MISMATCH_9764"
            }
            val reverse = try {
                com.lifecyclebot.engine.truth.SellProof9115.takeOrQuote9738("crypto:$outputMint:${quote.outAmount}",
                    quote.outAmount, { raw -> cryptoExitQuote9764(outputMint, raw) })
            } catch (ce: java.util.concurrent.CancellationException) { throw ce } catch (_: Exception) { null }
            BuyRouteSafety8522.sellableRefusal8736(quote, reverse)?.let { throw CryptoLiveQuoteBoundary8870.Wait(it.first) }
            requireSpotReserve9774(wallet, amountRaw)
            if (!BuyRouteSafety8522.quoteFresh8522(quote.receivedAtMs8521, System.currentTimeMillis()))
                throw CryptoLiveQuoteBoundary8870.Wait("CRYPTO_BUY_EXPIRED_AFTER_SELL_PROOF_9764")
            com.lifecyclebot.perps.CryptoAltTrader.liveEntryRefusal9764()?.let { throw CryptoLiveQuoteBoundary8870.Wait(it) }
            if (WalletManager.getWallet()?.publicKeyB58 != wallet.publicKeyB58)
                throw CryptoLiveQuoteBoundary8870.Wait("CRYPTO_SIGNER_CHANGED_9764")
            if (com.lifecyclebot.network.SignedTxLedger8085.unresolvedFor(outputMint, "BUY") != null)
                throw CryptoLiveQuoteBoundary8870.Wait("CRYPTO_PRIOR_SIGNED_BUY_9764")
            try { PipelineHealthCollector.labelInc(
                if (built.senderCompatible) "BRIDGE_SWAP_SENDER_ENVELOPE_7326" else "BRIDGE_SWAP_NO_SENDER_ENVELOPE_7326")
            } catch (_: Throwable) {}
            CryptoLiveQuoteBoundary8870.requireCurrent9773(outputMint, currentCrypto9773)
            val signature = try {
                com.lifecyclebot.network.SignedTxLedger8085.intend(
                    com.lifecyclebot.network.SignedTxLedger8085.Intent(outputMint, "BUY", route = "CU_JUPITER"))
                wallet.signSendAndConfirm(
                    txBase64 = built.txBase64, useJito = false, jitoTipLamports = 0,
                    ultraRequestId = if (quote.isUltra) built.requestId else null,
                    jupiterApiKey = "", isRfqRoute = built.isRfqRoute, senderCompatible = built.senderCompatible,
                )
            } catch (pending: SolanaWallet.SentButUnconfirmed7733) {
                try { PipelineHealthCollector.labelInc("TX_SUBMIT_OUTCOME_UNKNOWN_ADOPTED_BRIDGE_SWAP_8085") } catch (_: Throwable) {}
                pending.signature
            }
            signature?.takeIf { it.isNotBlank() }?.let {
                JupiterSwapMeasurement7673(it, quote.outAmount).copy(senderTipLamports = built.senderTipLamports)
            }
        },
        onRefresh = { try { PipelineHealthCollector.labelInc("CRYPTO_UNSIGNED_QUOTE_REFRESH_8870") } catch (_: Throwable) {} },
    )

    /**
     * Compatibility wrapper for recovery and legacy callers that only need the
     * signature. Normal verified opens use the measured variant above.
     */
    internal suspend fun executeJupiterSwap(
        wallet: SolanaWallet,
        inputMint: String,
        outputMint: String,
        amountRaw: Long,
        slippageBps: Int,
        prevalidatedQuote7444: com.lifecyclebot.network.SwapQuote? = null,
    ): String? = executeJupiterSwapMeasured7673(
        wallet, inputMint, outputMint, amountRaw, slippageBps, prevalidatedQuote7444
    )?.signature

    /** V5.0.7326 — Sender tip for bridge swaps (same 200k floor the meme path uses). */
    private const val SENDER_TIP_LAMPORTS_7326 = 200_000L

    /** V5.0.8418 — SOL always at the live rate (0.0 = unknown → "Cannot price" refusal), others as before. */
    private fun priceUsd8418(mint: String): Double =
        if (mint == SOL_MINT) SolUsd8418.liveOrNull() ?: run { SolUsd8418.refuse("BRIDGE_SOURCE_PRICE"); 0.0 }
        else approxPricesUsd[mint] ?: estimateTokenPriceUsd(mint)

    private fun estimateUsdValue(mint: String, amount: Double): Double {
        if (mint == SOL_MINT) return amount * (SolUsd8418.liveOrNull() ?: 0.0)
        val known = approxPricesUsd[mint]
        if (known != null) return amount * known
        return when (mint) {
            SOL_MINT    -> 0.0  // V5.0.8418 — handled above at the live rate only
            USDC_MINT,
            USDT_MINT   -> amount
            // V5.0.8418 — wrapped majors at their live observed price only (were fixed
            // $85k / $3k / $600 / $35 / $0.8 guesses). Unknown = 0 value: not a funding source.
            else        -> amount * (wrappedLivePriceUsd8418(mint) ?: 0.0)
        }
    }

    private fun estimateTokenPriceUsd(mint: String): Double {
        return approxPricesUsd[mint] ?: when (mint) {
            SOL_MINT    -> SolUsd8418.liveOrNull() ?: 0.0  // V5.0.8418 — never a constant
            USDC_MINT,
            USDT_MINT   -> 1.0
            // V5.0.8418 — 0.0 = unknown → prepareCapital/bridgeToUsdc refuse "Cannot price".
            else        -> wrappedLivePriceUsd8418(mint) ?: 0.0
        }
    }

    /** V5.0.8418 — the wrapped-major mint → its perps market symbol, or null for any other mint. */
    internal fun wrappedMarket8418(mint: String): com.lifecyclebot.perps.PerpsMarket? = when (mint) {
        WBTC_MINT   -> com.lifecyclebot.perps.PerpsMarket.BTC
        WETH_MINT   -> com.lifecyclebot.perps.PerpsMarket.ETH
        WBNB_MINT   -> com.lifecyclebot.perps.PerpsMarket.BNB
        WAVAX_MINT  -> com.lifecyclebot.perps.PerpsMarket.AVAX
        WMATIC_MINT -> com.lifecyclebot.perps.PerpsMarket.MATIC
        else        -> null
    }

    /** V5.0.8418 — a price is usable only when positive and observed within [WRAPPED_PRICE_MAX_AGE_MS_8418]. */
    internal fun freshPriceOrNull8418(price: Double, observedAtMs: Long, nowMs: Long): Double? =
        if (price.isFinite() && price > 0.0 && nowMs - observedAtMs in 0L..WRAPPED_PRICE_MAX_AGE_MS_8418) price else null

    private const val WRAPPED_PRICE_MAX_AGE_MS_8418 = 5L * 60L * 1000L

    /**
     * V5.0.8418 — the live USD price of a wrapped major from the existing market-data cache
     * (PerpsMarketDataFetcher: Pyth / PriceAggregator). Null when unknown or stale; never guessed.
     */
    internal fun wrappedLivePriceUsd8418(mint: String, nowMs: Long = System.currentTimeMillis()): Double? {
        val market = wrappedMarket8418(mint) ?: return null
        val data = try { com.lifecyclebot.perps.PerpsMarketDataFetcher.getCachedPrice(market) } catch (_: Throwable) { null }
            ?: return null
        val p = freshPriceOrNull8418(data.price, data.lastUpdate, nowMs)
        if (p == null) try { PipelineHealthCollector.labelInc("BRIDGE_WRAPPED_PRICE_UNKNOWN_8418_${market.symbol}") } catch (_: Throwable) {}
        return p
    }

    fun mintLabel(mint: String): String = when (mint) {
        SOL_MINT    -> "SOL"
        USDC_MINT   -> "USDC"
        USDT_MINT   -> "USDT"
        WBTC_MINT   -> "WBTC"
        WETH_MINT   -> "WETH"
        WBNB_MINT   -> "WBNB"
        WAVAX_MINT  -> "WAVAX"
        WMATIC_MINT -> "WMATIC"
        else        -> mint.take(8) + "…"
    }

    fun getBridgeStats() = mapOf(
        "executed" to bridgesExecuted.get(),
        "failed"   to bridgesFailed.get(),
        "successRate" to if (bridgesExecuted.get() + bridgesFailed.get() > 0)
            "${(bridgesExecuted.get() * 100.0 / (bridgesExecuted.get() + bridgesFailed.get())).toInt()}%"
            else "N/A"
    )

    private fun Double.fmt(d: Int) = "%.${d}f".format(this)
}
