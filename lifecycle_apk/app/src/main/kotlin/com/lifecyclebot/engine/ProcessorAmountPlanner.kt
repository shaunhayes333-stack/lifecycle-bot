package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.AssetClass
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Cpa
import com.lifecyclebot.network.SolanaWallet
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.math.pow

object ProcessorAmountPlanner {

    private data class ConfirmedSellAmount(
        val requestedRaw: BigInteger,
        val requestedUi: Double,
        val walletRaw: BigInteger,
        val walletUi: Double,
        val decimals: Int,
    )

    data class BuyPlan(
        val processor: String,
        val solAmount: Double,
        val lamports: Long,
        val walletSol: Double,
        val reserveSol: Double,
    )

    data class SellPlan(
        val processor: String,
        /** External Solana transaction builders accept u64/Long; conversion is exact here only. */
        val rawAmount: Long,
        val uiAmount: Double,
        val walletRaw: Long,
        val walletUi: Double,
        val decimals: Int,
    )

    fun planBuy(
        ts: TokenState,
        wallet: SolanaWallet,
        processor: String,
        requestedSol: Double,
        priorityFeeSol: Double = 0.0,
        jitoTipLamports: Long = 0L,
        tradeKey: String? = null,
        traderTag: String = "MEME",
    ): BuyPlan? {
        ExecutionRootCauseTrace.authority("BUY", "BUY_PLAN_START", ts, "processor=$processor requestedSol=$requestedSol priorityFee=$priorityFeeSol jitoTip=$jitoTipLamports")
        if (!requestedSol.isFinite() || requestedSol <= 0.0) {
            ExecutionRootCauseTrace.authority("BUY", "BUY_PLAN_BLOCK_INVALID_REQUEST", ts, "processor=$processor requestedSol=$requestedSol")
            return null
        }
        val freshWalletSol = try { wallet.planningSolBalance9235() } catch (e: Throwable) {   // V5.0.9235 — a read up to 30 s old (cleared by every send)
            try { ForensicLogger.lifecycle("BUY_PROCESSOR_AMOUNT_BLOCKED", "processor=$processor mint=${ts.mint.take(10)} reason=WALLET_SOL_UNKNOWN err=${e.message?.take(60)}") } catch (_: Throwable) {}
            return null
        }
        if (!freshWalletSol.isFinite() || freshWalletSol <= 0.0) return null
        val senderTipSol = (jitoTipLamports.coerceAtLeast(0L).toDouble() / 1_000_000_000.0)
        val baseFeeReserveSol = 0.0030
        val reserveSol = (priorityFeeSol.coerceAtLeast(0.0) + senderTipSol + baseFeeReserveSol).coerceAtLeast(0.0030)
        val performanceLiability8391 = PerformanceFees8391.pendingSol(wallet.publicKeyB58)
        val spendableSol = (freshWalletSol - reserveSol - performanceLiability8391).coerceAtLeast(0.0)
        val clampedSol = requestedSol.coerceAtMost(spendableSol)
        if (clampedSol <= 0.0 || clampedSol < 0.000001) {
            try {
                LiveTradeLogStore.log(
                    tradeKey ?: LiveTradeLogStore.keyFor(ts.mint, System.currentTimeMillis()),
                    ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.BUY_FAILED,
                    "BUY_PROCESSOR_AMOUNT_BLOCKED processor=$processor requested=${requestedSol.fmt6()} wallet=${freshWalletSol.fmt6()} reserve=${reserveSol.fmt6()}",
                    solAmount = requestedSol,
                    traderTag = traderTag,
                )
            } catch (_: Throwable) {}
            ExecutionRootCauseTrace.authority("BUY", "BUY_PLAN_BLOCK_INSUFFICIENT_SOL", ts, "processor=$processor requested=$requestedSol wallet=$freshWalletSol reserve=$reserveSol spendable=$spendableSol")
            try { ForensicLogger.lifecycle("BUY_PROCESSOR_AMOUNT_BLOCKED", "processor=$processor mint=${ts.mint.take(10)} requested=$requestedSol wallet=$freshWalletSol reserve=$reserveSol") } catch (_: Throwable) {}
            return null
        }
        val lamports = (clampedSol * 1_000_000_000.0).toLong().coerceAtLeast(1L)
        try {
            LiveTradeLogStore.log(
                tradeKey ?: LiveTradeLogStore.keyFor(ts.mint, System.currentTimeMillis()),
                ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.BUY_QUOTE_TRY,
                "BUY_PROCESSOR_AMOUNT_RECALCULATED processor=$processor sol=${clampedSol.fmt6()} lamports=$lamports wallet=${freshWalletSol.fmt6()} reserve=${reserveSol.fmt6()} requested=${requestedSol.fmt6()}",
                solAmount = clampedSol,
                traderTag = traderTag,
            )
        } catch (_: Throwable) {}
        ExecutionRootCauseTrace.authority("BUY", "BUY_PLAN_OK", ts, "processor=$processor sol=$clampedSol lamports=$lamports wallet=$freshWalletSol reserve=$reserveSol requested=$requestedSol")
        try { ForensicLogger.lifecycle("BUY_PROCESSOR_AMOUNT_RECALCULATED", "processor=$processor mint=${ts.mint.take(10)} sol=$clampedSol lamports=$lamports wallet=$freshWalletSol reserve=$reserveSol requested=$requestedSol") } catch (_: Throwable) {}
        return BuyPlan(processor, clampedSol, lamports, freshWalletSol, reserveSol)
    }

    /**
     * 8079: the requested PARTIAL amount is a hard upper bound, not just
     * presentation metadata. The previous processor defaulted to the entire
     * available wallet holding when fraction == null, even when the caller
     * explicitly requested 60%. This is pure, raw-unit, fail-closed sizing.
     */
    internal fun partialRequestedRaw8079(
        availableRaw: BigInteger, requestedUiQty: Double, decimals: Int, fraction: Double?,
    ): BigInteger? {
        if (availableRaw.signum() <= 0 || !requestedUiQty.isFinite() || requestedUiQty <= 0.0 ||
            decimals !in 0..18 || (fraction != null && (!fraction.isFinite() || fraction !in 0.0..1.0))) return null
        val uiRaw = BigDecimal.valueOf(requestedUiQty).movePointRight(decimals)
            .setScale(0, java.math.RoundingMode.DOWN).toBigInteger()
        val fractionRaw = if (fraction != null)
            availableRaw.toBigDecimal().multiply(BigDecimal.valueOf(fraction))
                .setScale(0, java.math.RoundingMode.DOWN).toBigInteger()
        else availableRaw
        return uiRaw.min(fractionRaw).min(availableRaw).takeIf { it.signum() > 0 }
    }

    /**
     * V5.0.3801 — processor-bound sell authority extracted from Executor.
     *
     * This is still synchronous by design: a live sell route must refresh owner-filtered
     * wallet/token proof at the processor boundary before quote/build. The Executor
     * remains the orchestrator; this helper owns amount truth and formatting only.
     */
    fun planSell(
        ts: TokenState,
        wallet: SolanaWallet,
        processor: String,
        requestedUiQty: Double,
        exitReason: String = processor,
        fraction: Double? = null,
        sellTradeKey: String? = null,
        traderTag: String = "MEME",
        onRefusal: ((String) -> Unit)? = null,
    ): SellPlan? {
        var refusal = "BALANCE_UNKNOWN_8502"
        val confirmed = resolveConfirmedSellAmountOrNull(
            ts = ts,
            wallet = wallet,
            requestedUiQty = requestedUiQty,
            fraction = fraction,
            sellTradeKey = sellTradeKey,
            traderTag = traderTag,
            reason = exitReason,
            processor = processor,
            denied = { detail -> refusal = detail; null },
        ) ?: run {
            onRefusal?.invoke(refusal)
            ExecutionRootCauseTrace.authority("SELL", "PROCESSOR_AMOUNT_RECALC_BLOCKED", ts, "processor=$processor exitReason=$exitReason requestedUi=$requestedUiQty reason=$refusal")
            try { ForensicLogger.lifecycle("PROCESSOR_AMOUNT_RECALC_BLOCKED", "processor=$processor mint=${ts.mint.take(10)} reason=$refusal") } catch (_: Throwable) {}
            return null
        }
        return planSellFromConfirmed(
            ts = ts,
            processor = processor,
            requestedRaw = confirmed.requestedRaw,
            requestedUi = confirmed.requestedUi,
            walletRaw = confirmed.walletRaw,
            walletUi = confirmed.walletUi,
            decimals = confirmed.decimals,
            sellTradeKey = sellTradeKey,
            traderTag = traderTag,
        )
    }

    fun planSellFromConfirmed(
        ts: TokenState,
        processor: String,
        requestedRaw: BigInteger,
        requestedUi: Double,
        walletRaw: BigInteger,
        walletUi: Double,
        decimals: Int,
        sellTradeKey: String? = null,
        traderTag: String = "MEME",
    ): SellPlan {
        try {
            LiveTradeLogStore.log(
                sellTradeKey ?: LiveTradeLogStore.keyFor(ts.mint, ts.position.entryTime),
                ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_BALANCE_CHECK,
                "PROCESSOR_AMOUNT_RECALCULATED processor=$processor raw=$requestedRaw ui=$requestedUi walletRaw=$walletRaw decimals=$decimals",
                tokenAmount = requestedUi,
                traderTag = traderTag,
            )
        } catch (_: Throwable) {}
        ExecutionRootCauseTrace.authority("SELL", "SELL_PLAN_OK", ts, "processor=$processor raw=$requestedRaw ui=$requestedUi walletRaw=$walletRaw walletUi=$walletUi decimals=$decimals")
        try { ForensicLogger.lifecycle("PROCESSOR_AMOUNT_RECALCULATED", "processor=$processor mint=${ts.mint.take(10)} raw=$requestedRaw ui=$requestedUi decimals=$decimals") } catch (_: Throwable) {}
        val requestedRawLong = try { requestedRaw.longValueExact() } catch (_: ArithmeticException) {
            throw IllegalArgumentException("SELL_RAW_EXCEEDS_LONG:$requestedRaw")
        }
        val walletRawLong = try { walletRaw.longValueExact() } catch (_: ArithmeticException) {
            throw IllegalArgumentException("WALLET_RAW_EXCEEDS_LONG:$walletRaw")
        }
        return SellPlan(processor, requestedRawLong, requestedUi, walletRawLong, walletUi, decimals)
    }

    /**
     * V5.0.8527 — quantity authority is distinct from trusted valuation. A funded live quarantine
     * still owns wallet risk and may size a protective sell, but never becomes OPEN or learns PnL here.
     * An explicit position id must match exactly; an unbound caller must have one unambiguous owner.
     * Wallet owner/mint proof, signed-order freshness and min(wallet, canonical) remain downstream.
     */
    internal fun canonicalSellPosition8527(ts: TokenState, reason: String): Cpa.Position? {
        if (ts.mint.isBlank() || ts.position.isPaperPosition) return null
        val inventory = Cpa.protectiveInventory7807("live").filter {
            it.mint == ts.mint && it.assetClass == AssetClass.SOLANA_TOKEN &&
                !Cpa.isCryptoAltTraderOwned8082(it) && it.remainingQtyRaw.signum() > 0
        }
        // An older quarantined row may not sell a newer ordinary owner of the same mint.
        val open = inventory.filter { it.lifecycle != Cpa.Lifecycle.QUARANTINED }
        val candidates = if (open.isNotEmpty()) open else inventory
        val canonical = candidates.singleOrNull() ?: return null
        val positionId = ts.position.positionId.trim()
        if (positionId.isNotEmpty() && canonical.positionId != positionId) return null
        if (canonical.lifecycle == Cpa.Lifecycle.QUARANTINED &&
            !ExitTruthArbiter8144.protective8144(reason) && !ProfitLock8363.profitLock8363(reason)) return null
        return canonical
    }

    private fun resolveConfirmedSellAmountOrNull(
        ts: TokenState,
        wallet: SolanaWallet,
        requestedUiQty: Double,
        fraction: Double? = null,
        sellTradeKey: String? = null,
        traderTag: String = "MEME",
        reason: String = "UNKNOWN",
        processor: String = "DIRECT",
        denied: (String) -> Nothing?,
    ): ConfirmedSellAmount? {
        if (!requestedUiQty.isFinite() || requestedUiQty <= 0.0) return denied("INVALID_REQUESTED_QUANTITY_9162")
        // V5.0.8237 — one balance proof per exit attempt, reused across route retries while fresh (invalidated on any
        // registered / ended sell for the mint). Same read, same downstream checks; not repeated per retry.
        // V5.0.8488 — the warm proven holding (StopLatencyWiring8153: a wallet read of this mint younger than its TTL, spent by
        // any order signed for it since) answers first for EVERY exit, partial or full: 8484 live, a normal / partial exit's
        // serial whole-wallet read + re-read held the balance stage 66 s on average. Same downstream sizing and checks.
        val warm8488 = try {
            if (com.lifecyclebot.engine.truth.WalletTokenAccountStateAuthority7253.isFrozen(ts.mint)) null
            else com.lifecyclebot.engine.sell.StopLatencyWiring8153.provenHolding8153(ts.mint, owner = wallet.publicKeyB58)
                ?.let { mapOf(ts.mint to com.lifecyclebot.engine.truth.CanonicalTokenAmount(it.raw, it.decimals)) }
        } catch (_: Throwable) { null }
        if (warm8488 != null) try { PipelineHealthCollector.labelInc("SELL_BALANCE_WARM_PROOF_8488") } catch (_: Throwable) {}
        val first8020 = warm8488 ?: SellBalanceProof8237.accounts8237(ts.mint, wallet.publicKeyB58, System.currentTimeMillis()) {
            try { wallet.getTokenAccountsWithDecimalsBounded() } catch (e: Exception) {
                ErrorLogger.warn("ProcessorAmountPlanner", "BALANCE_UNKNOWN ${ts.symbol}: token-account read failed: ${e.message}")
                null
            }
        }
        // V5.0.8020 — one immediate re-read before a sell is blocked on BALANCE_UNKNOWN: 8018 blocked 7 sells
        // (Altai's partial at +42.6% among them) on a single failed or empty RPC read.
        val accounts = if (first8020 == null || first8020.isEmpty() || first8020[ts.mint] == null) {
            try { PipelineHealthCollector.labelInc("SELL_BALANCE_REREAD_8020") } catch (_: Throwable) {}
            val one = try {
                com.lifecyclebot.engine.sell.StopLatencyWiring8153.partialHolding9136(wallet, ts.mint)
            } catch (_: Exception) { null }
            one?.let { mapOf(ts.mint to it) } ?: (try { wallet.getTokenAccountsWithDecimalsBounded(3_000L) } catch (_: Exception) { null })
                ?.takeIf { it.isNotEmpty() && it[ts.mint] != null } ?: first8020
        } else first8020

        // HostWalletTokenTracker / generic TX_PARSE are not sell amount authority.
        // RPC-empty/missing means BALANCE_UNKNOWN unless SellAmountAuthority has a
        // buy-tied owner-delta proof that is explicitly eligible for the exit reason.
        if (accounts == null || accounts.isEmpty() || accounts[ts.mint] == null) {
            val tracked = try { HostWalletTokenTracker.getEntry(ts.mint) } catch (_: Throwable) { null }
            if (tracked != null && tracked.source == HostWalletTokenTracker.PositionSource.TX_PARSE) {
                try { ForensicLogger.lifecycle("BALANCE_PROOF_REJECTED", "reason=GENERIC_TX_PARSE_NOT_OWNER_FILTERED mint=${ts.mint.take(10)} site=processor_amount_planner trackerStatus=${tracked.status.name}") } catch (_: Throwable) {}
            }
        }

        if (accounts == null || accounts.isEmpty()) {
            return recoverFromSellAmountAuthorityOrNull(ts, wallet, requestedUiQty, reason, processor, fraction, denied)
                ?: run {
                    LiveTradeLogStore.log(
                        sellTradeKey ?: LiveTradeLogStore.keyFor(ts.mint, ts.position.entryTime),
                        ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_BALANCE_CHECK,
                        "RPC-EMPTY-MAP → BALANCE_UNKNOWN — sell broadcast blocked; caller tokenUnits/cache not authoritative AND HostWalletTokenTracker has no eligible entry",
                        traderTag = traderTag,
                    )
                    null
                }
        }

        val entry = accounts[ts.mint]
        if (entry == null) {
            return recoverFromSellAmountAuthorityOrNull(ts, wallet, requestedUiQty, reason, processor, fraction, denied)
                ?: run {
                    LiveTradeLogStore.log(
                        sellTradeKey ?: LiveTradeLogStore.keyFor(ts.mint, ts.position.entryTime),
                        ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_BALANCE_CHECK,
                        "BALANCE_UNKNOWN — exact owner+mint token account missing; sell broadcast blocked (no tracker fallback eligible)",
                        traderTag = traderTag,
                    )
                    null
                }
        }

        val walletRaw = entry.raw
        val decimals = entry.decimals
        val walletUi = entry.uiDoubleForDisplay()
        if (walletRaw.signum() <= 0) return denied("WALLET_BALANCE_ZERO_9162")
        val canonical = canonicalSellPosition8527(ts, reason) ?: return denied("CANONICAL_POSITION_UNAVAILABLE_9162")
        if (canonical.remainingQtyRaw.signum() <= 0) return denied("CANONICAL_QUANTITY_ZERO_9162")
        if (canonical.quantityScale != decimals) {
            try { PipelineHealthCollector.labelInc("SELL_BLOCKED_CANONICAL_DECIMAL_SKEW_6522") } catch (_: Throwable) {}
            return denied("CANONICAL_DECIMAL_MISMATCH_9162")
        }
        val availableRaw = canonical.remainingQtyRaw.min(walletRaw)
        val partial8079 = fraction != null || processor.contains("PARTIAL", ignoreCase = true)
        val requestedRaw = if (partial8079)
            partialRequestedRaw8079(availableRaw, requestedUiQty, decimals, fraction) ?: return denied("PARTIAL_QUANTITY_UNSELLABLE_9162")
        else availableRaw
        // Never convert a partial into an unrequested full-wallet drain after
        // an external balance change. Revalidate the trade contract instead.
        if (processor.contains("PARTIAL", ignoreCase = true) && requestedRaw >= availableRaw) {
            try { ForensicLogger.lifecycle("PARTIAL_FULL_WALLET_BLOCKED_8079", "mint=${ts.mint.take(10)} processor=$processor raw=$requestedRaw") } catch (_: Throwable) {}
            return denied("PARTIAL_WOULD_DRAIN_HOLDING_9162")
        }
        val requestedUi = com.lifecyclebot.engine.truth.CanonicalTokenAmount(requestedRaw, decimals).uiDoubleForDisplay()
        return ConfirmedSellAmount(requestedRaw, requestedUi, walletRaw, walletUi, decimals)
    }

    private fun recoverFromSellAmountAuthorityOrNull(
        ts: TokenState,
        wallet: SolanaWallet,
        requestedUiQty: Double,
        reason: String,
        processor: String,
        fraction: Double?,
        denied: (String) -> Nothing?,
    ): ConfirmedSellAmount? {
        val recovered = try {
            com.lifecyclebot.engine.sell.SellAmountAuthority.resolveForExitNoRetry9676(ts.mint, wallet, reason)
        } catch (_: Throwable) { null }
        val c = recovered as? com.lifecyclebot.engine.sell.SellAmountAuthority.Resolution.Confirmed ?: run {
            val cause = recovered?.javaClass?.simpleName ?: "NULL"
            denied("BALANCE_UNKNOWN_8502:$cause")
            return null
        }
        val walletRaw = if (c.rawAmount.signum() < 0) BigInteger.ZERO else c.rawAmount
        val decimals = c.decimals.coerceAtLeast(0)
        val canonical = canonicalSellPosition8527(ts, reason) ?: return denied("CANONICAL_POSITION_UNAVAILABLE_9162")
        if (canonical.quantityScale != decimals) return denied("CANONICAL_DECIMAL_MISMATCH_9162")
        if (canonical.remainingQtyRaw.signum() <= 0) return denied("CANONICAL_QUANTITY_ZERO_9162")
        val availableRaw = canonical.remainingQtyRaw.min(walletRaw)
        val partial8079 = fraction != null || processor.contains("PARTIAL", ignoreCase = true)
        val requestedRaw = if (partial8079)
            partialRequestedRaw8079(availableRaw, requestedUiQty, decimals, fraction) ?: return denied("PARTIAL_QUANTITY_UNSELLABLE_9162")
        else availableRaw
        if (requestedRaw.signum() <= 0 || (partial8079 && requestedRaw >= availableRaw)) {
            try { ForensicLogger.lifecycle("PARTIAL_FALLBACK_FULL_WALLET_BLOCKED_8079", "mint=${ts.mint.take(10)} processor=$processor") } catch (_: Throwable) {}
            return denied("PARTIAL_WOULD_DRAIN_HOLDING_9162")
        }
        val requestedUi = com.lifecyclebot.engine.truth.CanonicalTokenAmount(requestedRaw, decimals).uiDoubleForDisplay()
        val walletUi = com.lifecyclebot.engine.truth.CanonicalTokenAmount(walletRaw, decimals).uiDoubleForDisplay()
        ExecutionRootCauseTrace.authority("SELL", "PROCESSOR_AMOUNT_OWNER_DELTA_RECOVERED", ts, "processor=$processor reason=$reason requestedRaw=$requestedRaw walletRaw=$walletRaw decimals=$decimals")
        try { ForensicLogger.lifecycle("PROCESSOR_AMOUNT_OWNER_DELTA_RECOVERED", "processor=$processor mint=${ts.mint.take(10)} reason=$reason requestedRaw=$requestedRaw walletRaw=$walletRaw decimals=$decimals") } catch (_: Throwable) {}
        return ConfirmedSellAmount(requestedRaw, requestedUi, walletRaw, walletUi, decimals)
    }

    private fun Double.fmt6(): String = String.format(java.util.Locale.US, "%.6f", this)
}
