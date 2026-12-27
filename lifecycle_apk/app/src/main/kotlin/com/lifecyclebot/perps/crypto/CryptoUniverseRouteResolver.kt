package com.lifecyclebot.perps.crypto

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.perps.PerpsMarket

/**
 * V5.9.495z30 — CryptoUniverseRouteResolver.
 *
 * Decides exactly ONE route for a crypto signal before any tx is
 * built. Honest about what we can and cannot execute today:
 *
 *   1. Solana wrapped/SPL representation present + Jupiter routable
 *      → JUPITER_ROUTABLE / SOLANA_SPL_DIRECT
 *   2. Native-only chain (BTC, XMR, TON, TRX) → CEX_REQUIRED /
 *      BRIDGE_REQUIRED depending on adapter availability
 *   3. Non-native asset with no SPL representation → BRIDGE_REQUIRED
 *      → falls to CEX_REQUIRED if bridge not configured
 *      → falls to PAPER_ONLY if cryptoUniversePaperOnlyWhenNoExecutor
 *      → otherwise NO_ROUTE_AVAILABLE
 *   4. Insufficient SOL on the wallet → INSUFFICIENT_SOL
 *
 * Route-discovery outcomes are NEVER counted as buy failures. They
 * are emitted as WARNING forensics with an exact diagnostic code.
 */
object CryptoUniverseRouteResolver {
    /** A static symbol has no chain or address for a round trip. A pinned mint
     * or a configured exchange still needs a full ticket and route decision. */
    internal fun staticPaperOnly9773(symbol: String): Boolean =
        !CryptoExecutionRoute.PAPER_ONLY.isRealTradeable7005() &&
            CryptoWrappedAssetMapper.resolveWrappedMint(symbol) == null &&
            !CryptoCexAdapter.isConfigured()


    private const val TAG = "CryptoUniverseRouteResolver"

    data class Resolution(
        val symbol: String,
        val route: CryptoExecutionRoute,
        val mint: String?,           // null when no SPL representation
        val diagCode: String,
        val humanMessage: String,
        /** Whether the trader should attempt live execution. */
        val executable: Boolean,
        /** Whether to log this as a route-discovery warning vs an
         *  execution failure. Route-discovery never counts as a buy
         *  failure (operator spec G). */
        val countsAsBuyFailure: Boolean = false,
    )

    /**
     * Resolve a crypto signal to one route.
     *
     * @param market           the perps market enum entry (BTC / XMR / WBTC / …)
     * @param walletSolBalance current trading-wallet SOL balance
     * @param sizeSol          intended trade size in SOL
     */
    fun resolve(
        market: PerpsMarket,
        walletSolBalance: Double,
        sizeSol: Double,
        assetSymbol6493: String? = null,
        targetMint6493: String? = null,
        targetChainId6544: String? = null,
    ): Resolution {
        val cfg = CryptoUniverseConfigStore.get()
        val sym = assetSymbol6493?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: market.symbol.uppercase()

        // V5.0.8752 — a symbol is not a mint. The former SOL shortcut ran
        // before checking a dynamic chain+token identity, declared a null-mint
        // order executable, and could silently hide a legitimate Solana spot
        // token using the symbol SOL. A genuine native-SOL cash balance is
        // not a target-token buy: there is no SOL→SOL position to open.
        if (sym == "SOL" && targetMint6493.isNullOrBlank()) {
            return Resolution(sym, CryptoExecutionRoute.PAPER_ONLY, null,
                CryptoUniverseDiagCodes.ROUTE_NO_EXECUTOR,
                "Native SOL is existing wallet cash, not a target-token swap; explicit chain+mint required.",
                executable = false)
        }

        // Unknown RPC wallet state is not a proven empty wallet. Fail closed
        // with its own retryable infrastructure reason, not INSUFFICIENT_SOL.
        if (!walletSolBalance.isFinite() || walletSolBalance < 0.0) {
            return Resolution(sym, CryptoExecutionRoute.NO_ROUTE_AVAILABLE, null,
                CryptoUniverseDiagCodes.ROUTE_WALLET_BALANCE_UNAVAILABLE_7434,
                "Wallet SOL balance unavailable; refresh authoritative wallet proof before live routing.",
                executable = false)
        }
        // Insufficient SOL — surface immediately (operator spec).
        // 0.01 SOL floor matches CryptoAltTrader.executeLiveTrade().
        if (walletSolBalance < 0.01 || sizeSol < 0.01) {
            return Resolution(sym, CryptoExecutionRoute.INSUFFICIENT_SOL, null,
                CryptoUniverseDiagCodes.ROUTE_INSUFFICIENT_SOL,
                "wallet=${"%.4f".format(walletSolBalance)} SOL, size=${"%.4f".format(sizeSol)} SOL — below 0.01 floor.",
                executable = false)
        }

        // 1. Resolve ANY real Solana SPL mint. This is deliberately NOT a
        // curated "wrapped asset only" gate. Crypto Universe is funded via the
        // app's SOL/USDC bridge rail and can trade any crypto token that has a
        // real Solana mint and a Jupiter route.
        val explicitIdentity6493 = !targetMint6493.isNullOrBlank()
        val explicitChain6544 = targetChainId6544?.trim()?.lowercase().orEmpty()
        val nonSolanaExplicit6544 = explicitChain6544.isNotBlank() && explicitChain6544 != "solana"
        // A non-Solana dynamic candidate must never fall through to a same-symbol
        // Solana wrapped mint. Discovery/paper remain valid; live route proof stays
        // honest and is resolved by the configured bridge/CEX adapters only.
        val resolvedMint = if (nonSolanaExplicit6544) {
            null
        } else if (explicitIdentity6493) {
            targetMint6493
                ?.takeIf { !it.startsWith("cg:") && !it.startsWith("static:") }
                ?.takeIf { com.lifecyclebot.engine.execution.MintIntegrityGate.isLikelyMint(it) }
        } else {
            CryptoWrappedAssetMapper.resolveWrappedMint(sym)
        }
        if (resolvedMint != null) {
            if (CryptoExecFailureTracker.mintCooledDown9063(resolvedMint)) {
                val secs = CryptoExecFailureTracker.mintCooldownRemaining9063(resolvedMint) / 1000
                return Resolution(sym, CryptoExecutionRoute.PAPER_ONLY, resolvedMint,
                    CryptoUniverseDiagCodes.ROUTE_NO_EXECUTOR,
                    "Jupiter has returned no signature repeatedly for $sym; cooling down ${secs}s. Paper-only until liquidity returns.",
                    executable = false)
            }
            return Resolution(sym, CryptoExecutionRoute.JUPITER_ROUTABLE, resolvedMint,
                CryptoUniverseDiagCodes.ROUTE_JUPITER,
                "Resolved real Solana mint ${resolvedMint.take(8)}…; live eligibility will be proven by USDC/Jupiter quote.",
                executable = cfg.cryptoUniverseLiveEnabled)
        }

        // 2. No real SPL mint means the bridge rail has no target. This is a
        // route-discovery outcome, not a tx failure. Do not call live executor.
        return when {
            // V5.0.7734 — a bridge the ticket cannot pay for is not an executable
            // route. 5.0.7732: 16 dispatched, 14 BUILD_FAILED, 74 "live" job cards.
            cfg.cryptoUniverseAllowBridgeAdapters &&
                CryptoBridgeAdapter.supportsRoundTrip(targetChainId6544, targetMint6493) &&
                !CryptoBridgeAdapter.ticketClearsFixedCost7734(sizeSol) -> {
                try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_BRIDGE_TICKET_BELOW_VIABLE_7734") } catch (_: Throwable) {}
                Resolution(sym, CryptoExecutionRoute.BRIDGE_REQUIRED, null,
                    CryptoUniverseDiagCodes.ROUTE_BRIDGE_REQUIRED,
                    "Bridge route exists but ${"%.3f".format(sizeSol)} SOL cannot clear the round-trip cost cap; minimum ${CryptoBridgeAdapter.MIN_VIABLE_TICKET_SOL_7734} SOL.",
                    executable = false)
            }
            cfg.cryptoUniverseAllowBridgeAdapters &&
                CryptoBridgeAdapter.supportsRoundTrip(targetChainId6544, targetMint6493) ->
                Resolution(sym, CryptoExecutionRoute.BRIDGE_REQUIRED, null,
                    CryptoUniverseDiagCodes.ROUTE_BRIDGE_REQUIRED,
                    "No Solana mint resolved; external bridge adapter required/configured.",
                    executable = true)
            cfg.cryptoUniverseAllowCexAdapters && CryptoCexAdapter.isConfigured() ->
                Resolution(sym, CryptoExecutionRoute.CEX_REQUIRED, null,
                    CryptoUniverseDiagCodes.ROUTE_CEX_REQUIRED,
                    "No Solana mint resolved; CEX adapter route configured.",
                    executable = true)
            else ->
                Resolution(sym, CryptoExecutionRoute.PAPER_ONLY, null,
                    CryptoUniverseDiagCodes.ROUTE_NO_WRAPPED_ASSET,
                    if (explicitIdentity6493) "Canonical asset identity ${targetMint6493?.take(24)} is not an executable SPL mint — no symbol fallback allowed."
                    else "No verified Solana SPL mint/Jupiter target resolved — paper-only until registry discovers one.",
                    executable = false)
        }.also {
            ErrorLogger.debug(TAG, "Resolved ${sym} → ${it.route} (${it.diagCode})")
        }
    }
}
