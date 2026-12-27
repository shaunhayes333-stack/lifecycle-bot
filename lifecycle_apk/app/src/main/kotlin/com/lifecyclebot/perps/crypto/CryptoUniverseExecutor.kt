package com.lifecyclebot.perps.crypto

import com.lifecyclebot.engine.AtomicSpotRoute9774
import com.lifecyclebot.engine.CryptoBridgeReceipt9764
import com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870
import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.HostWalletTokenTracker
import com.lifecyclebot.engine.LiveExecutionScope
import com.lifecyclebot.engine.TokenLifecycleTracker
import com.lifecyclebot.engine.UniversalBridgeEngine
import com.lifecyclebot.engine.WalletManager
import com.lifecyclebot.engine.execution.MintIntegrityGate
import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SolanaWallet
import com.lifecyclebot.perps.PerpsDirection
import com.lifecyclebot.perps.PerpsMarket
import kotlinx.coroutines.CancellationException

/**
 * V5.9.607 — strict Crypto Universe live executor.
 *
 * Crypto Universe is NOT limited to SOL-backed assets or a curated wrapped list.
 * It can live-trade any non-SOL crypto token that resolves to a real Solana SPL
 * mint and proves a Jupiter route from the app's SOL/USDC capital rail into the
 * intended target mint. Quote/build/sign/send/confirm/wallet-delta all run in
 * LiveExecutionScope so scan/UI/watchlist cancellation cannot abort active txs.
 */
object CryptoUniverseExecutor {

    /** Raydium SOL -> target submission, Helius Sender first. A signature still needs confirmation and wallet proof. */
    private fun tryRaydiumBuy7326(wallet: SolanaWallet, mint: String, lamports: Long,
                                  currentCrypto9773: (String) -> Boolean): String? = try {
        val sig = com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.execute(
            request = com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Request(SOL_MINT, mint, lamports),
            initialQuote = null as com.lifecyclebot.network.RaydiumSellRoute7311.Built?,
            fetchQuote = { com.lifecyclebot.network.RaydiumSellRoute7311.buildBuy(wallet, mint, lamports, SLIPPAGE_BPS * 2) },
            observe = { built ->
                val route = built.buyRoute8522
                com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Observation(
                    route?.inputMint.orEmpty(), route?.outputMint.orEmpty(), built.buyInputAmountRaw8870,
                    built.outLamports, route?.observedAtMs ?: 0L)
            },
            build = { it }, builtQuote = { built, _ -> built },
            send = { built, _ ->
                if (built.transactions.size != 1 || !AtomicSpotRoute9774.raydium(
                        built.spotQuote9774, SOL_MINT, mint, lamports, built.outLamports, SLIPPAGE_BPS * 2))
                    throw CryptoLiveQuoteBoundary8870.Wait("CRYPTO_RAYDIUM_NONATOMIC_OR_UNPROVEN_9774")
                var completedSignature8870: String? = null
                try {
                    com.lifecyclebot.network.RaydiumSellRoute7311.sendBuilt(wallet, built, 200_000L, false, 0L,
                        intent8085 = com.lifecyclebot.network.SignedTxLedger8085.Intent(mint, "BUY", route = "CU_RAYDIUM"),
                        sendObserver8397 = { send ->
                            CryptoLiveQuoteBoundary8870.requireRaydiumExit9773(
                                built.buyRoute8522?.invalid, mint, SOL_MINT, lamports, built.outLamports,
                            ) { raw ->
                                com.lifecyclebot.network.RaydiumSellRoute7311.quoteExit9773(mint, raw, SLIPPAGE_BPS).also {
                                    val out = it.optJSONObject("data")?.optString("outputAmount")?.toLongOrNull() ?: 0L
                                    require(AtomicSpotRoute9774.raydium(it, mint, SOL_MINT, raw, out, SLIPPAGE_BPS))
                                }
                            }
                            UniversalBridgeEngine.requireSpotReserve9774(wallet, lamports)
                            if (!com.lifecyclebot.engine.BuyRouteSafety8522.quoteFresh8522(
                                    built.buyRoute8522?.observedAtMs ?: 0L, System.currentTimeMillis()))
                                throw com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait("RAYDIUM_QUOTE_OUTLIVED_ENVELOPE")
                            com.lifecyclebot.perps.CryptoAltTrader.liveEntryRefusal9764()?.let {
                                throw com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait(it)
                            }
                            if (WalletManager.getWallet()?.publicKeyB58 != wallet.publicKeyB58)
                                throw com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait("CRYPTO_SIGNER_CHANGED_9764")
                            if (com.lifecyclebot.network.SignedTxLedger8085.unresolvedFor(mint, "BUY") != null)
                                throw com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait("CRYPTO_PRIOR_SIGNED_BUY_9764")
                            CryptoLiveQuoteBoundary8870.requireCurrent9773(mint, currentCrypto9773)
                            send().also { signature -> if (signature.isNotBlank()) completedSignature8870 = signature }
                        })
                } catch (pending: SolanaWallet.SentButUnconfirmed7733) {
                    throw pending
                } catch (error: Throwable) {
                    // An ATA/setup transaction can precede the swap. Preserve that liability and never rebuild/replay it.
                    completedSignature8870?.let { throw SolanaWallet.SentButUnconfirmed7733(it, error) }
                    throw error
                }
            },
        )
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                if (sig.isNullOrBlank()) "CU_RAYDIUM_BUY_FAILED_7326" else "CU_RAYDIUM_BUY_SUBMITTED_PENDING_8870",
            )
        } catch (_: Throwable) {}
        sig?.takeIf { it.isNotBlank() }
    } catch (e: com.lifecyclebot.network.SolanaWallet.SentButUnconfirmed7733) {
        // V5.0.8085 — possibly landed: the caller's VerifyPending wallet proof decides; never a second venue buy.
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("TX_SUBMIT_OUTCOME_UNKNOWN_ADOPTED_CU_RAYDIUM_8085") } catch (_: Throwable) {}
        e.signature
    } catch (wait: com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait) {
        throw wait
    } catch (e: Throwable) {
        if (e is CancellationException) throw e
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CU_RAYDIUM_BUY_FAILED_7326") } catch (_: Throwable) {}
        null
    }

    private val spotRoutes9774 by lazy { JupiterApi("") }
    private const val TAG = "CryptoUniverseExecutor"
    private const val USDC_MINT = UniversalBridgeEngine.USDC_MINT
    private const val SOL_MINT = UniversalBridgeEngine.SOL_MINT
    private const val MAX_PRICE_IMPACT_PCT = 3.0
    private const val SLIPPAGE_BPS = 200

    sealed class Outcome {
        data class Executed(
            val txSig: String,
            val mint: String,
            val filledQtyRaw: java.math.BigInteger,
            val decimals: Int,
            val proofState: String,
        ) : Outcome()
        data class VerifyPending(
            val txSig: String,
            val mint: String,
            val resolution: CryptoUniverseRouteResolver.Resolution,
            val proofState: String,
        ) : Outcome()
        data class RouteDeferred(val resolution: CryptoUniverseRouteResolver.Resolution) : Outcome()
        data class ExecFailed(
            val resolution: CryptoUniverseRouteResolver.Resolution,
            val reason: String,
            val stage7432: String,
            val code7432: String,
            val exceptionClass7432: String = "",
        ) : Outcome()
    }

    private fun freezableRefusal8123(
        mint: String?, direction: PerpsDirection, resolution: CryptoUniverseRouteResolver.Resolution,
    ): CryptoUniverseRouteResolver.Resolution? {
        if (mint.isNullOrBlank() || mint.startsWith("0x") || direction != PerpsDirection.LONG || mint == USDC_MINT) return null
        val proof = try { com.lifecyclebot.engine.truth.OnChainMintAuthorityProof7248.resolve(mint, liveGate8094 = true) } catch (_: Throwable) { null }
        val why = when {
            proof == null -> "FREEZE_AUTHORITY_UNVERIFIED"
            !proof.freezeAuthorityDisabled -> "FREEZE_AUTHORITY_ACTIVE"
            proof.hostileExtension8123 != null -> "TOKEN2022_HOSTILE_${proof.hostileExtension8123}"
            else -> return null
        }
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_BUY_REFUSED_FREEZABLE_8123_${why.substringBefore(':')}") } catch (_: Throwable) {}
        return resolution.copy(
            route = CryptoExecutionRoute.PAPER_ONLY,
            diagCode = CryptoUniverseDiagCodes.ROUTE_PAPER_ONLY,
            humanMessage = "Refused live buy: $why (a freezable coin can trap the position).",
            executable = false,
        )
    }

    suspend fun executeLiveTrade(
        positionId: String,
        market: PerpsMarket,
        direction: PerpsDirection,
        sizeSol: Double,
        leverage: Double,
        priceUsd: Double,
        traderType: String = "CryptoUniverse",
        assetSymbol6493: String? = null,
        targetMint6493: String? = null,
        targetChainId6544: String? = null,
        liquidityUsd6493: Double = 0.0,
        currentCrypto9773: (String) -> Boolean,
    ): Outcome = LiveExecutionScope.runAwaited("CU_${assetSymbol6493 ?: market.symbol}_${direction.name}") { job ->
        val symbol = assetSymbol6493?.trim()?.uppercase()?.takeIf { it.isNotBlank() } ?: market.symbol.uppercase()
        val wallet = try { WalletManager.getWallet() } catch (_: Throwable) { null }
        if (wallet == null) {
            val r = CryptoUniverseRouteResolver.Resolution(
                symbol, CryptoExecutionRoute.NO_ROUTE_AVAILABLE, null,
                CryptoUniverseDiagCodes.ROUTE_NO_EXECUTOR, "No wallet connected.", executable = false,
            )
            return@runAwaited Outcome.RouteDeferred(r)
        }
        val walletSol = try { wallet.getSolBalance() } catch (_: Throwable) { Double.NaN }
        val resolution = CryptoUniverseRouteResolver.resolve(
            market, walletSol, sizeSol, assetSymbol6493 = symbol, targetMint6493 = targetMint6493, targetChainId6544 = targetChainId6544,
        )
        val mint = resolution.mint
        // V5.0.8123 — the crypto trader's Solana buys never passed the freeze gate. A live LONG into a Solana mint
        // needs the chain's read: freeze authority revoked and no hostile Token-2022 extension; unanswered refuses.
        freezableRefusal8123(mint, direction, resolution)?.let { return@runAwaited Outcome.RouteDeferred(it) }

        CryptoUniverseForensics.logPhase(
            phase = "CU_ROUTE_ELIGIBILITY_CHECK",
            symbol = symbol,
            intendedMint = mint,
            resolvedMint = mint,
            inputMint = SOL_MINT,
            outputMint = mint,
            routeType = resolution.route.name,
            slippageBps = SLIPPAGE_BPS,
            priceImpactPct = null,
            txSignature = null,
            jobId = job.id,
            message = resolution.humanMessage,
        )

        if (resolution.route == CryptoExecutionRoute.BRIDGE_REQUIRED && resolution.executable) {
            if (direction != PerpsDirection.LONG) {
                return@runAwaited Outcome.RouteDeferred(resolution.copy(
                    route = CryptoExecutionRoute.PAPER_ONLY,
                    diagCode = CryptoUniverseDiagCodes.ROUTE_PAPER_ONLY,
                    humanMessage = "Cross-chain spot opens LONG only; short routes remain unavailable.",
                    executable = false,
                ))
            }
            com.lifecyclebot.perps.CryptoAltTrader.liveEntryRefusal9764()?.let {
                return@runAwaited quoteWait8870(resolution, com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait(it))
            }
            val bridge = CryptoBridgeAdapter.buySolToEvm(
                wallet = wallet,
                targetSymbol = symbol,
                targetChain = targetChainId6544,
                targetToken = targetMint6493,
                sizeSol = sizeSol,
                positionId = positionId,
            )
            return@runAwaited when (bridge) {
                is CryptoBridgeAdapter.Execution.Fulfilled -> {
                    val mutation = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPosition(
                        idempotencyKey = "CRYPTO_BRIDGE6649:OPEN:$positionId:${bridge.sourceSignature}",
                        positionId = positionId, mint = bridge.destinationToken, symbol = symbol,
                        lane = traderType.uppercase(), runId = bridge.sourceSignature,
                        entryCostSol = sizeSol, openedQtyRaw = bridge.receivedRaw,
                        tokenDecimals = bridge.decimals, feesSol = 0.0, paperMode = false,
                        entryPriceUsd = priceUsd,
                        entryPriceSource = "DLN_DESTINATION_BALANCE_CONFIRMED",
                        assetClass = com.lifecyclebot.engine.truth.AssetClass.CRYPTO_ALT,
                    )
                    if (mutation == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.APPLIED ||
                        mutation == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.DUPLICATE
                    ) Outcome.Executed(
                        bridge.sourceSignature, bridge.destinationToken, bridge.receivedRaw,
                        bridge.decimals, "DLN_${bridge.destinationTx}_FULFILLED_BALANCE_CONFIRMED",
                    ) else Outcome.ExecFailed(resolution, "Canonical bridge open rejected: $mutation", "CANONICAL_OPEN", "FINALITY_FAILED")
                }
                is CryptoBridgeAdapter.Execution.Rejected ->
                    Outcome.ExecFailed(resolution, "${bridge.code}:${bridge.reason}", "BRIDGE", "BUILD_FAILED")
            }
        }

        if (!resolution.executable || mint.isNullOrBlank()) {
            CryptoUniverseForensics.logPhase(
                phase = "CU_ROUTE_FORCED_PAPER",
                symbol = symbol,
                intendedMint = mint,
                resolvedMint = mint,
                inputMint = SOL_MINT,
                outputMint = mint,
                routeType = resolution.route.name,
                slippageBps = SLIPPAGE_BPS,
                priceImpactPct = null,
                txSignature = null,
                jobId = job.id,
                message = resolution.diagCode + " | " + resolution.humanMessage,
            )
            CryptoUniverseForensics.logRouteOutcome(symbol, mint ?: "no-mint", resolution.diagCode, resolution.humanMessage, sizeSol)
            return@runAwaited Outcome.RouteDeferred(resolution)
        }

        when (val gate = MintIntegrityGate.validatePreBuy(symbol, mint)) {
            is MintIntegrityGate.Result.Reject -> {
                val paper = resolution.copy(
                    route = CryptoExecutionRoute.PAPER_ONLY,
                    diagCode = CryptoUniverseDiagCodes.ROUTE_DISCOVERY_FAILED,
                    humanMessage = "MintIntegrityGate rejected: ${gate.code} — ${gate.reason}",
                    executable = false,
                )
                CryptoUniverseForensics.logPhase(
                    phase = "CU_ROUTE_FORCED_PAPER",
                    symbol = symbol,
                    intendedMint = mint,
                    resolvedMint = mint,
                    inputMint = SOL_MINT,
                    outputMint = mint,
                    routeType = paper.route.name,
                    slippageBps = SLIPPAGE_BPS,
                    priceImpactPct = null,
                    txSignature = null,
                    jobId = job.id,
                    message = paper.humanMessage,
                )
                return@runAwaited Outcome.RouteDeferred(paper)
            }
            else -> Unit
        }

        // V5.0.8418 — SOL size × live SOL/USD; unknown/stale refuses (no $150 constant).
        val sizeUsd = com.lifecyclebot.engine.SolUsd8418.liveUsdNotionalOrRefuse(sizeSol, "CRYPTO_UNIVERSE_BUY")
            ?: return@runAwaited Outcome.ExecFailed(resolution, "SOL/USD unknown or stale", "SIZING", "SOL_USD_UNKNOWN_8418")
        val sizeLamports7326 = (sizeSol * 1_000_000_000.0).toLong()
        if (!AtomicSpotRoute9774.funded(walletSol, sizeLamports7326,
                com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL))
            return@runAwaited Outcome.RouteDeferred(resolution.copy(
                route = CryptoExecutionRoute.INSUFFICIENT_SOL, diagCode = CryptoUniverseDiagCodes.ROUTE_INSUFFICIENT_SOL,
                humanMessage = "SOL does not cover the full ticket and live reserve.", executable = false))

        // V5.0.7326 — route proof IS the order that will run: SOL -> target,
        // binding with the wallet as taker, in the execution scope (our own
        // backoff cannot refuse it; v6-first so it can go out via Sender).
        // The old USDC -> target probe proved a route the SOL-funded swap never
        // used, added a non-exempt Jupiter call per attempt, and was the source
        // of ROUTE_DISCOVERY_FAILED (14 on 5.0.7321).
        val routeQuote = try {
            CryptoUniverseForensics.logPhase("CU_QUOTE_REQUEST", symbol, mint, mint, UniversalBridgeEngine.SOL_MINT, mint, resolution.route.name, SLIPPAGE_BPS, null, null, job.id, "probe SOL→target sizeSol=${"%.4f".format(sizeSol)}")
            com.lifecyclebot.network.ExitHttpScope7314.run {
                spotRoutes9774.spotQuote9774(SOL_MINT, mint, sizeLamports7326, SLIPPAGE_BPS, MAX_PRICE_IMPACT_PCT) {
                    JupiterApi("").getQuoteWithTaker(UniversalBridgeEngine.SOL_MINT, mint, sizeLamports7326, SLIPPAGE_BPS, wallet.publicKeyB58)
                }
            }
        } catch (ce: CancellationException) {
            CryptoUniverseForensics.logPhase("CU_QUOTE_REJECTED", symbol, mint, mint, SOL_MINT, mint, resolution.route.name, SLIPPAGE_BPS, null, null, job.id, "cancelled: ${ce.message}")
            throw ce
        } catch (t: Throwable) {
            // V5.0.7326 — Jupiter is not the only venue: try Raydium (Sender-first).
            if (direction == PerpsDirection.LONG) {
                val raySignature8870 = try { tryRaydiumBuy7326(wallet, mint, sizeLamports7326, currentCrypto9773) }
                    catch (wait: com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait) { return@runAwaited quoteWait8870(resolution, wait) }
                raySignature8870?.let { raySig ->
                    CryptoUniverseForensics.logPhase("CU_VERIFY_PENDING", symbol, mint, mint, "SOL", mint, "RAYDIUM_7326", SLIPPAGE_BPS, null, raySig, job.id, "Jupiter had no route; Raydium submitted — awaiting confirmation and wallet proof")
                    return@runAwaited Outcome.VerifyPending(raySig, mint, resolution, "RAYDIUM_SUBMITTED_PENDING_PROOF_8870")
                }
            }
            val paper = resolution.copy(
                route = CryptoExecutionRoute.PAPER_ONLY,
                diagCode = CryptoUniverseDiagCodes.ROUTE_DISCOVERY_FAILED,
                humanMessage = "No Jupiter SOL→target route (Raydium also failed): ${t.message ?: t.javaClass.simpleName}",
                executable = false,
            )
            CryptoUniverseForensics.logPhase("CU_QUOTE_REJECTED", symbol, mint, mint, SOL_MINT, mint, paper.route.name, SLIPPAGE_BPS, null, null, job.id, paper.humanMessage)
            CryptoUniverseForensics.logRouteOutcome(symbol, mint, paper.diagCode, paper.humanMessage, sizeSol)
            return@runAwaited Outcome.RouteDeferred(paper)
        }

        val outputCheck = MintIntegrityGate.validateQuoteOutput(symbol, mint, routeQuote.outputMint)
        val routeIdentityMatches8870 = routeQuote.priceImpactPct.isFinite() &&
            AtomicSpotRoute9774.exact(routeQuote, SOL_MINT, mint, sizeLamports7326, SLIPPAGE_BPS)
        if (outputCheck is MintIntegrityGate.Result.Reject || !routeIdentityMatches8870 || routeQuote.priceImpactPct > MAX_PRICE_IMPACT_PCT) {
            val why = if (outputCheck is MintIntegrityGate.Result.Reject) outputCheck.reason
                else if (!routeIdentityMatches8870) "Quote input mint/amount differs from the sealed SOL ticket"
                else "priceImpact ${routeQuote.priceImpactPct}% > $MAX_PRICE_IMPACT_PCT%"
            // V5.0.7326 — a thin Jupiter route is not proof every venue is thin.
            if (outputCheck !is MintIntegrityGate.Result.Reject && routeIdentityMatches8870 && direction == PerpsDirection.LONG) {
                val raySignature8870 = try { tryRaydiumBuy7326(wallet, mint, sizeLamports7326, currentCrypto9773) }
                    catch (wait: com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait) { return@runAwaited quoteWait8870(resolution, wait) }
                raySignature8870?.let { raySig ->
                    CryptoUniverseForensics.logPhase("CU_VERIFY_PENDING", symbol, mint, mint, "SOL", mint, "RAYDIUM_7326", SLIPPAGE_BPS, null, raySig, job.id, "Jupiter impact too high; Raydium submitted — awaiting confirmation and wallet proof")
                    return@runAwaited Outcome.VerifyPending(raySig, mint, resolution, "RAYDIUM_SUBMITTED_PENDING_PROOF_8870")
                }
            }
            val paper = resolution.copy(
                route = CryptoExecutionRoute.PAPER_ONLY,
                diagCode = CryptoUniverseDiagCodes.ROUTE_DISCOVERY_FAILED,
                humanMessage = "Jupiter route rejected: $why",
                executable = false,
            )
            CryptoUniverseForensics.logPhase("CU_QUOTE_REJECTED", symbol, mint, mint, routeQuote.inputMint, routeQuote.outputMint, paper.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, null, job.id, paper.humanMessage)
            return@runAwaited Outcome.RouteDeferred(paper)
        }

        CryptoUniverseForensics.logPhase("CU_QUOTE_OK", symbol, mint, mint, routeQuote.inputMint, routeQuote.outputMint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, null, job.id, "out=${routeQuote.outAmount} router=${routeQuote.router}")
        CryptoUniverseForensics.logPhase("CU_ROUTE_ELIGIBLE_LIVE", symbol, mint, mint, routeQuote.inputMint, routeQuote.outputMint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, null, job.id, "route proven")

        if (direction != PerpsDirection.LONG) {
            val paper = resolution.copy(
                route = CryptoExecutionRoute.PAPER_ONLY,
                diagCode = CryptoUniverseDiagCodes.ROUTE_PAPER_ONLY,
                humanMessage = "Crypto Universe spot live executor only opens LONG target-token positions; SHORT remains paper/perps-adapter only.",
                executable = false,
            )
            CryptoUniverseForensics.logPhase("CU_ROUTE_FORCED_PAPER", symbol, mint, mint, SOL_MINT, mint, paper.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, null, job.id, paper.humanMessage)
            return@runAwaited Outcome.RouteDeferred(paper)
        }

        CryptoUniverseForensics.logPhase("CU_TX_BUILD_START", symbol, mint, mint, "CAPITAL_RAIL", mint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, null, job.id, "UniversalBridge prepareCapital sizeUsd=${"%.2f".format(sizeUsd)}")

        val bridge = try {
            // V5.0.7326 — fund from SOL, the currency sizing, floors and the
            // route proof are all in (USDC/USDT dust above $1 used to be chosen
            // first and produce partial fills booked at the full SOL cost).
            UniversalBridgeEngine.prepareCapital(
                wallet = wallet,
                targetMint = mint,
                sizeUsd = sizeUsd,
                sourceMint = UniversalBridgeEngine.SOL_MINT,
                prevalidatedQuote7444 = routeQuote,
                cryptoBuyImpactLimit8870 = MAX_PRICE_IMPACT_PCT,
                currentCrypto9773 = currentCrypto9773,
            )
        } catch (ce: CancellationException) {
            CryptoUniverseForensics.logPhase("CU_TX_BUILD_FAILED", symbol, mint, mint, "CAPITAL_RAIL", mint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, null, job.id, "cancelled: ${ce.message}")
            throw ce
        } catch (wait: com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait) {
            return@runAwaited quoteWait8870(resolution, wait)
        } catch (t: Throwable) {
            CryptoExecFailureTracker.recordMintFailure9063(mint)
            CryptoUniverseForensics.logExecutionFailure(symbol, mint, CryptoUniverseDiagCodes.TX_BUILD_FAILED, t.message ?: "tx build threw", sizeSol)
            CryptoUniverseForensics.logPhase("CU_TX_BUILD_FAILED", symbol, mint, mint, "CAPITAL_RAIL", mint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, null, job.id, "${t.javaClass.simpleName}: ${t.message}")
            CryptoUniverseForensics.logPhase("CU_CONFIRM_FAILED", symbol, mint, mint, "CAPITAL_RAIL", mint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, null, job.id, "tx chain threw before confirmed signature")
            return@runAwaited Outcome.ExecFailed(resolution, t.message ?: "tx build threw", "CAPITAL_PREPARE", "UNKNOWN_EXCEPTION", t.javaClass.simpleName)
        }

        val sig = bridge.swapTxSig?.trim().orEmpty()
        // V5.0.7313 — a confirmed swap signature whose target delta the bridge
        // could not prove yet is NOT a failed buy: the SOL is spent and the
        // token is (normally) in the wallet. Returning ExecFailed left those
        // tokens unmanaged (TNSR/CAKE/XMR) and armed a failure cooldown. It is
        // accepted as VerifyPending; wallet proof owns promotion.
        if (!bridge.success && sig.isNotBlank() && bridge.proofState == "SIGNATURE_ONLY_UNPROVED") {
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CU_SIGNATURE_UNPROVED_ACCEPTED_PENDING_7313")
                com.lifecyclebot.engine.ForensicLogger.lifecycle("CU_SIGNATURE_UNPROVED_ACCEPTED_PENDING_7313",
                    "symbol=$symbol mint=${mint.take(10)} sig=${sig.take(16)} reason=${bridge.errorMsg.take(120)}")
            } catch (_: Throwable) {}
            CryptoUniverseForensics.logPhase("CU_VERIFY_PENDING", symbol, mint, mint, bridge.sourceMint, bridge.targetMint,
                resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, sig, job.id, "signature confirmed, target delta unproved — awaiting wallet proof")
            return@runAwaited Outcome.VerifyPending(sig, mint, resolution, bridge.proofState)
        }
        if (!bridge.success || sig.isBlank()) {
            CryptoExecFailureTracker.recordMintFailure9063(mint)
            val reason = bridge.errorMsg.ifBlank { "bridge/Jupiter returned no signature" }
            CryptoUniverseForensics.logExecutionFailure(symbol, mint, CryptoUniverseDiagCodes.TX_BUILD_FAILED, reason, sizeSol)
            CryptoUniverseForensics.logPhase("CU_TX_BUILD_FAILED", symbol, mint, mint, bridge.sourceMint, bridge.targetMint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, sig.takeIf { it.isNotBlank() }, job.id, reason)
            CryptoUniverseForensics.logPhase("CU_CONFIRM_FAILED", symbol, mint, mint, bridge.sourceMint, bridge.targetMint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, sig.takeIf { it.isNotBlank() }, job.id, "no confirmed non-empty signature")
            return@runAwaited Outcome.ExecFailed(resolution, reason, "CAPITAL_PREPARE", "BUILD_FAILED")
        }

        CryptoUniverseForensics.logPhase("CU_TX_BUILD_OK", symbol, mint, mint, bridge.sourceMint, bridge.targetMint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, sig, job.id, "tx built/sent by bridge")
        CryptoUniverseForensics.logPhase("CU_TX_SIGN_START", symbol, mint, mint, bridge.sourceMint, bridge.targetMint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, sig, job.id, "sign/send handled by wallet.signSendAndConfirm")
        CryptoUniverseForensics.logPhase("CU_TX_SEND_OK_SIGNATURE", symbol, mint, mint, bridge.sourceMint, bridge.targetMint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, sig, job.id, "signature non-empty")
        CryptoUniverseForensics.logPhase("CU_CONFIRM_OK", symbol, mint, mint, bridge.sourceMint, bridge.targetMint, resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, sig, job.id, "signSendAndConfirm returned")

        if (bridge.targetAmountRaw <= 0L || bridge.targetDecimals !in 0..18 ||
            bridge.sourceMint != SOL_MINT || bridge.targetMint != mint ||
            bridge.proofState != CryptoBridgeReceipt9764.TARGET_PROOF ||
            !bridge.receiptPrincipalSol9764.isFinite() || bridge.receiptPrincipalSol9764 <= 0.0 ||
            !bridge.receiptFeeSol9764.isFinite() || bridge.receiptFeeSol9764 < 0.0) {
            val reason = "Confirmed signature awaiting target quantity proof: raw=${bridge.targetAmountRaw} decimals=${bridge.targetDecimals} proof=${bridge.proofState}"
            CryptoUniverseForensics.logPhase("CU_VERIFY_PENDING", symbol, mint, mint, bridge.sourceMint, bridge.targetMint,
                resolution.route.name, SLIPPAGE_BPS, routeQuote.priceImpactPct, sig, job.id, reason)
            try { com.lifecyclebot.engine.execution.ExecutionStatusRegistry.stamp(mint, com.lifecyclebot.engine.execution.ExecutionStatus.CONFIRMED) } catch (_: Throwable) {}
            return@runAwaited Outcome.VerifyPending(sig, mint, resolution, bridge.proofState)
        }
        val filledRaw = java.math.BigInteger.valueOf(bridge.targetAmountRaw)
        // V5.0.7673 — only a confirmed exact quote + confirmed target delta can
        // train execution cost. No market-price proxy and no invented liquidity.
        if (bridge.expectedTargetRaw7673 > 0L && bridge.targetAmountRaw > 0L && liquidityUsd6493 > 0.0) {
            try {
                com.lifecyclebot.engine.MathematicalEdgeEngine.captureRawFill7673(
                    stage = "CRYPTO_UNIVERSE_VERIFIED_FILL_7673",
                    lane = traderType.uppercase(),
                    source = resolution.route.name,
                    mint = mint,
                    symbol = symbol,
                    side = "BUY",
                    expectedOutRaw = bridge.expectedTargetRaw7673,
                    actualOutRaw = bridge.targetAmountRaw,
                    liquidityUsd = liquidityUsd6493,
                    reason = bridge.proofState,
                )
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_EXEC_COST_FILL_PUBLISHED_7673")
            } catch (_: Throwable) {}
        }
        // V5.0.7132 — a Crypto Universe open must name its own asset class and
        // its own USD basis.
        //
        // This call used to pass neither, and both defaults lie. `assetClass`
        // defaults to SOLANA_TOKEN, so every non-SOL coin this lane bought on
        // Solana was handed to the Solana meme mark/exit router instead of the
        // crypto router — the operator's own reading of it ("non sol tokens are
        // held by the crypto universe not the solana meme trader") was correct
        // at the source. `entryPriceUsd` defaults to 0.0, and every runtime OPEN
        // consumer refuses a canonical row without a positive USD entry
        // (QuantityInvariantAuthority6500.check → canonical_economic_or_entry_
        // invalid). A row opened here could therefore never appear in the open
        // panel, hero totals, or exposure, and never be marked for an exit — a
        // wallet-held bag with real capital in it, invisible to the whole app.
        // That is what `CRYPTO_ALT dispatch=n open=0` has been reporting.
        //
        // The basis comes from the same authority the live meme path uses
        // (realised cost ÷ proven quantity × SOL/USD), so the economic invariant
        // holds by construction. The caller's market price is the fallback, as
        // in the bridge branch above; a missing basis is left as a refusal for
        // the canonical authority to log rather than a zero written down.
        val entryUsd7132 = com.lifecyclebot.engine.truth.EntryPriceIntegrityAuthority6405
            .deriveTrustedEntryUsd(
                costSol = bridge.receiptPrincipalSol9764,
                qtyUi = bridge.targetAmountUi,
                knownSolUsd = try { WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 },
            )
        val mutation = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPosition(
            idempotencyKey = "CRYPTO_UNIVERSE6486:OPEN:$positionId:$sig", positionId = positionId,
            mint = mint, symbol = symbol, lane = traderType.uppercase(), runId = sig,
            entryCostSol = bridge.receiptPrincipalSol9764, openedQtyRaw = filledRaw, tokenDecimals = bridge.targetDecimals,
            feesSol = bridge.receiptFeeSol9764, paperMode = false,
            entryPriceUsd = entryUsd7132?.usdPerToken ?: priceUsd,
            entryPriceSource = entryUsd7132?.source ?: "CRYPTO_UNIVERSE_CALLER_MARK_7132",
            assetClass = com.lifecyclebot.engine.truth.AssetClass.CRYPTO_ALT,
        )
        if (mutation != com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.APPLIED &&
            mutation != com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult.DUPLICATE) {
            // Signature and token delta were already proven. A failed ledger
            // mutation must not invite a second buy, nor claim an OPEN lot.
            try { com.lifecyclebot.engine.sell.LiveWalletReconciler.recordBuySignature(mint, sig) } catch (_: Throwable) {}
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CRYPTO_CANONICAL_OPEN_REJECTED_PENDING_RECONCILE_7432")
                com.lifecyclebot.engine.ForensicLogger.lifecycle("CRYPTO_CANONICAL_OPEN_REJECTED_PENDING_RECONCILE_7432",
                    "positionId=$positionId mint=$mint txSig=$sig mutation=$mutation stage=CANONICAL_OPEN proof=${bridge.proofState}")
            } catch (_: Throwable) {}
            return@runAwaited Outcome.VerifyPending(sig, mint, resolution,
                "CANONICAL_OPEN_REJECTED_PENDING_RECONCILE_7432:$mutation")
        }
        try { TokenLifecycleTracker.onTokenLanded(mint, bridge.targetAmountUi) } catch (_: Throwable) {}
        try { HostWalletTokenTracker.recordBuyPending(mint, symbol, sig) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.sell.LiveWalletReconciler.recordBuySignature(mint, sig) } catch (_: Throwable) {}
        try { com.lifecyclebot.network.SignedTxLedger8085.markBooked8418(sig) } catch (_: Exception) {}
        CryptoExecFailureTracker.recordMintSuccess9063(mint)
        Outcome.Executed(sig, mint, filledRaw, bridge.targetDecimals, bridge.proofState)
    }

    private fun quoteWait8870(resolution: CryptoUniverseRouteResolver.Resolution,
                             wait: com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.Wait): Outcome.RouteDeferred {
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.WAIT_REASON) } catch (_: Throwable) {}
        return Outcome.RouteDeferred(resolution.copy(
            diagCode = com.lifecyclebot.engine.CryptoLiveQuoteBoundary8870.WAIT_REASON,
            humanMessage = wait.detail, executable = false))
    }
}
