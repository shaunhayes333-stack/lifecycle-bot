package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.TokenLifecycleTracker
import java.math.BigInteger

/**
 * V5.9.495z39 — operator spec items 1 / 4 / 6 / 7 / 8 wiring.
 *
 * Single entry point that the executor's SELL_CONFIRMED branch calls
 * once the tx has landed. Coordinates:
 *
 *   1. SellAmountAuditor.audit         — flag + lock if actual >> requested
 *   2. TxMetaSellFinalizer.finalize    — derive final state from chain meta
 *   3. RealizedPnLCalculator.calculate — proportional cost basis PnL
 *   4. WalletRefreshAfterSell.forceRefresh — pull a fresh on-chain SOL balance
 *   5. SellForensicsWriter.writeSellLanded — emit canonical SELL_LANDED row
 *   6. TokenLifecycleTracker.onSellSettled — update authoritative ledger
 *
 * All inputs are chain-confirmed values. Caller MUST NOT pass cached UI
 * prices or RPC empty-map fallbacks here.
 */
object SellFinalizationCoordinator {
    /**
     * V5.0.8760 §THE_LAST_SLICE_IS_BOOKED — code audit (accounting 3): the full-exit journal receipt used the ORIGINAL buy
     * amount and cost as the pre-sell state (Executor's liveSell builds its intent from the entry metadata), so a final sell
     * after any partial was recorded with remainingQty > 0 and partial = false, which the journal projection rejects. Live
     * P&L, the governor and the paper mirror's loss stop counted a laddered position's profit-lock partials but never its
     * final, usually losing, slice. The pre-sell state is now the canonical position's own (the snapshot taken before this
     * sell is applied); a terminal sell closes everything that remained, so it takes the whole remaining cost.
     */
    fun preRemaining8760(partial: Boolean, soldRaw: java.math.BigInteger, canonicalRemainingRaw: java.math.BigInteger,
                         fallbackRaw: java.math.BigInteger): java.math.BigInteger = when {
        !partial && soldRaw.signum() > 0 -> soldRaw
        canonicalRemainingRaw.signum() > 0 -> canonicalRemainingRaw.max(soldRaw)
        else -> fallbackRaw
    }

    /** Pure (V5.0.8760): the cost still open before this sell, else [fallbackSol]. */
    fun preRemainingCost8760(canonicalRemainingCostSol: Double, fallbackSol: Double): Double =
        if (canonicalRemainingCostSol.isFinite() && canonicalRemainingCostSol > 0.0) canonicalRemainingCostSol else fallbackSol


    data class Result(
        val finalState: TxMetaSellFinalizer.FinalState,
        val actualConsumedRaw: BigInteger,
        val remainingRaw: BigInteger,
        val solReceived: Double,
        val realizedPnl: RealizedPnLCalculator.Result,
        val sellAmountViolation: Boolean,
        val freshWalletSol: Double,
        val finality: TxMetaSellFinalizer.SellFinalityResult,
        val pendingRetry: Boolean,
        val canonicalSlice8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527? = null,
    )

    /**
     * @param intent              the SellIntent that initiated this sell
     * @param preTokenBalanceRaw  tx-meta preTokenBalances[owner+mint]; null if missing
     * @param postTokenBalanceRaw tx-meta postTokenBalances[owner+mint]; null if missing
     * @param walletPollRaw       latest wallet poll for the same mint after retries; null if RPC blip
     * @param solReceivedLamports lamports delta produced by the sell tx
     * @param sellSolReceived     the SOL amount received (UI value)
     * @param feesSol             total fees paid for this sell (network + bot fee)
     * @param decimals            SPL decimals for the mint
     * @param slippageUsedBps     the slippage bps that was actually used to land the tx
     * @param sellSig             the on-chain sell signature
     * @param traderTag           "MEME" / "ALT" / "MARKETS"
     */
    fun finalize(
        intent: SellIntent,
        preTokenBalanceRaw: BigInteger?,
        postTokenBalanceRaw: BigInteger?,
        walletPollRaw: BigInteger?,
        solReceivedLamports: Long,
        sellSolReceived: Double,
        feesSol: Double,
        decimals: Int,
        slippageUsedBps: Int,
        sellSig: String,
        traderTag: String = "MEME",
        receiptCapture8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527? = null,
        expectedLot9645: com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Position? = null,
    ): Result {
        // (2) chain-meta-driven final state + consumed amount
        val fin = TxMetaSellFinalizer.finalize(
            mint = intent.mint,
            signature = sellSig,
            previousRawQty = intent.entryTokenRaw.takeIf { it.signum() > 0 } ?: intent.confirmedWalletRaw,
            preTokenBalanceRaw = preTokenBalanceRaw,
            postTokenBalanceRaw = postTokenBalanceRaw,
            walletPollRaw = walletPollRaw,
            solReceivedLamports = solReceivedLamports,
            txSlot = 0L,
            routedQuoteSettlementProof = sellSolReceived > 0.0,
        )
        val actualConsumedRaw = fin.actualConsumedRaw
        val remainingRaw = fin.remainingRaw

        if (fin.finality is TxMetaSellFinalizer.SellFinalityResult.PendingRetry) {
            try {
                ForensicLogger.lifecycle(
                    "SELL_FINALITY_PENDING_RETRY",
                    "mint=${intent.mint.take(10)} symbol=${intent.symbol} reason=${fin.finality.reason} sig=${fin.finality.signature?.take(12) ?: ""} prev=${fin.finality.previousRawQty} action=no_close_no_journal_no_learning_keep_lease",
                )
                PipelineHealthCollector.labelInc("SELL_FINALITY_PENDING_RETRY")
                PipelineHealthCollector.labelInc("SELL_FINALITY_PENDING_RETRY_${fin.finality.reason}")
                CloseLease.recordRetry(intent.mint, "SELL_FINALITY_PENDING_RETRY_${fin.finality.reason}")
                SellReconciler.requestUrgentTick("SELL_FINALITY_PENDING_RETRY_${fin.finality.reason}")
            } catch (_: Throwable) {}
            return Result(
                finalState = fin.finalState,
                actualConsumedRaw = actualConsumedRaw,
                remainingRaw = remainingRaw,
                solReceived = sellSolReceived,
                realizedPnl = RealizedPnLCalculator.calculate(intent.entrySolSpent, intent.entryTokenRaw, BigInteger.ZERO, 0.0, 0.0),
                sellAmountViolation = false,
                freshWalletSol = 0.0,
                finality = fin.finality,
                pendingRetry = true,
            )
        }
        if (fin.finality is TxMetaSellFinalizer.SellFinalityResult.FailedWithProof) {
            try {
                ForensicLogger.lifecycle("SELL_FINALITY_FAILED_WITH_PROOF", "mint=${intent.mint.take(10)} symbol=${intent.symbol} reason=${fin.finality.reason} sig=${fin.finality.signature?.take(12) ?: ""} action=no_close")
                PipelineHealthCollector.labelInc("SELL_FINALITY_FAILED_WITH_PROOF")
                CloseLease.recordRetry(intent.mint, "SELL_FINALITY_FAILED_WITH_PROOF_${fin.finality.reason}")
            } catch (_: Throwable) {}
            return Result(
                finalState = fin.finalState,
                actualConsumedRaw = actualConsumedRaw,
                remainingRaw = remainingRaw,
                solReceived = sellSolReceived,
                realizedPnl = RealizedPnLCalculator.calculate(intent.entrySolSpent, intent.entryTokenRaw, BigInteger.ZERO, 0.0, 0.0),
                sellAmountViolation = true,
                freshWalletSol = 0.0,
                finality = fin.finality,
                pendingRetry = true,
            )
        }

        // A signature can finish after a re-entry. Never bind its receipt to whichever
        // same-mint mirror happens to be open on the returning worker.
        fun stillOwned9645(): Boolean = expectedLot9645 == null || ExitLotProof9645.current(
            expectedLot9645, intent.mint, intent.entryTokenRaw, decimals,
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(expectedLot9645.positionId))
        if (!stillOwned9645()) {
            try { PipelineHealthCollector.labelInc("SELL_FINALITY_LOT_CHANGED_9645") } catch (_: Throwable) {}
            return Result(fin.finalState, actualConsumedRaw, remainingRaw, sellSolReceived,
                RealizedPnLCalculator.calculate(intent.entrySolSpent, intent.entryTokenRaw, BigInteger.ZERO, 0.0, 0.0),
                false, 0.0, fin.finality, pendingRetry = true)
        }

        // (1) audit actual consumed vs requested. Locks the mint on violation.
        val pass = SellAmountAuditor.audit(intent, actualConsumedRaw)
        val violation = !pass

        // (3) proportional cost-basis realized PnL
        val pnl = RealizedPnLCalculator.calculate(
            entrySolSpent = intent.entrySolSpent,
            entryTokenRaw = intent.entryTokenRaw,
            actualConsumedRaw = actualConsumedRaw,
            sellSolReceived = sellSolReceived,
            feesSol = feesSol,
        )

        // (4) force on-chain wallet refresh — never trust stale balance
        val fresh = WalletRefreshAfterSell.forceRefresh(reason = "sell-${intent.reason}")

        // Refresh can outlive a lot. Keep the receipt pending instead of updating
        // the replacement position's mint-indexed journal or lifecycle counters.
        if (!stillOwned9645()) {
            try { PipelineHealthCollector.labelInc("SELL_FINALITY_LOT_CHANGED_9645") } catch (_: Throwable) {}
            return Result(fin.finalState, actualConsumedRaw, remainingRaw, sellSolReceived,
                RealizedPnLCalculator.calculate(intent.entrySolSpent, intent.entryTokenRaw, BigInteger.ZERO, 0.0, 0.0),
                violation, fresh, fin.finality, pendingRetry = true)
        }

        // (5) canonical SELL_LANDED forensics row.
        // Skip emission when caller has no SOL-received value yet (degenerate);
        // the executor's existing Trade/journal pipeline remains the source of
        // truth for those cases. The auditor + lifecycle update above still run.
        val haveSolReceived = sellSolReceived > 0.0 || solReceivedLamports > 0L
        if (haveSolReceived) {
            SellForensicsWriter.writeSellLanded(
                intent = intent,
                finalState = fin.finalState,
                actualConsumedRaw = actualConsumedRaw,
                remainingRaw = remainingRaw,
                solReceived = sellSolReceived,
                pnl = pnl,
                slippageUsedBps = slippageUsedBps,
                sellAmountViolation = violation,
                decimals = decimals,
                traderTag = traderTag,
            )
        }

        // (6) update authoritative ledger
        try {
            val walletAfterUi = if (decimals > 0)
                remainingRaw.toBigDecimal().movePointLeft(decimals).toDouble()
            else
                null
            TokenLifecycleTracker.onSellSettled(
                mint = intent.mint,
                sig = sellSig,
                solReceived = sellSolReceived,
                walletTokenAfter = walletAfterUi,
            )
        } catch (e: Throwable) {
            ErrorLogger.warn("SellFinalizationCoordinator", "lifecycle update failed: ${e.message}")
        }

        val result6486 = Result(
            finalState = fin.finalState,
            actualConsumedRaw = actualConsumedRaw,
            remainingRaw = remainingRaw,
            solReceived = sellSolReceived,
            realizedPnl = pnl,
            sellAmountViolation = violation,
            freshWalletSol = fresh,
            finality = fin.finality,
            pendingRetry = false,
        )
        var canonicalMutationFailed6486 = false
        val capture8527 = receiptCapture8527 ?: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527()
        run {
            val res = result6486
            // V5.0.6463 §P1 — PARTIAL-SELL UNIT CORRECTNESS.
            try {
                com.lifecyclebot.engine.truth.PartialSellCorrectness6463.validate(
                    res, feesSol, siteTag = "SellFinalizationCoordinator.finalize(${traderTag})",
                )
            } catch (_: Throwable) {}

            // V5.0.6464 §P0 — CANONICAL EVENT FANOUT (idempotent, keyed by sellSig).
            // On the FIRST observation only:
            //   §P0-#3 confirm the sold qty on CanonicalLotQuantity6464
            //   §P0-#4 stamp the terminal idempotency record
            //   §P0-#5 emit the typed economic event
            //   §P0-#7 publish to the canonical finalized-trade bus
            // Duplicate observations bail before any of the above.
            try {
                if (!stillOwned9645()) {
                    canonicalMutationFailed6486 = true
                    return@run
                }
                val positionId = expectedLot9645?.positionId
                    ?: com.lifecyclebot.engine.truth.ExecutorCanonicalMirror6442.positionIdOf(intent.mint, paperMode = false)
                // V5.0.7362 — a skipped canonical mutation is NOT success while the
                // live canonical position is still open: report pendingRetry so the
                // caller never journals/closes around an OPEN canonical row. A
                // position already CLOSED (or quarantined) is a genuine duplicate.
                fun skipCanonical7362(why: String) {
                    val p7362 = try { com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId) } catch (_: Throwable) { null }
                    val stillOpen7362 = p7362 != null &&
                        (p7362.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN ||
                            p7362.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED)
                    if (stillOpen7362) {
                        canonicalMutationFailed6486 = true
                        try { PipelineHealthCollector.labelInc("LIVE_SELL_CANONICAL_SKIPPED_STILL_OPEN_7362_$why") } catch (_: Throwable) {}
                    }
                }
                // V5.0.7807 — a confirmed sell on a mint owned only by a funded
                // protective quarantine row reduces/closes that row (no PnL, no
                // learning) so it leaves protective inventory exactly when the
                // wallet quantity does (Field Manual L39).
                // V5.0.8308 — first, one bounded chain proof of the bot's own buy: a proven protective row is promoted (same
                // positionId) and this sell then books real economics below instead of closing it with none.
                try { com.lifecyclebot.engine.truth.ProtectiveBasisProof8308.beforeProtectiveSell8308(intent.mint) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.settleCostToReceipt9728(positionId) } catch (_: Throwable) {}   // V5.0.9728
                if (com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.applyProtectiveSellFill7807(intent.mint, actualConsumedRaw, fin.finalState == TxMetaSellFinalizer.FinalState.CLEARED, "SellFinalizationCoordinator", confirmedRemainingRaw = remainingRaw)) return@run
                // No canonical row at all is not an OPEN canonical row: unchanged.
                val canonicalPosition6522 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId) ?: return@run
                val partial = fin.finalState != TxMetaSellFinalizer.FinalState.CLEARED
                val qtyValidation6522 = com.lifecyclebot.engine.truth.CanonicalSellQuantityGuard6522.validate(
                    mode = "live", positionId = positionId, generation = canonicalPosition6522.openedAtMs, mint = intent.mint,
                    sellRaw = actualConsumedRaw, sellDecimals = canonicalPosition6522.quantityScale,
                    callerRemainingRaw = canonicalPosition6522.remainingQtyRaw, terminal = !partial,
                )
                if (!qtyValidation6522.allowed) { skipCanonical7362("QTY_GUARD"); return@run }
                val invariantCloseKey6522 = if (!partial) "live|$positionId|${canonicalPosition6522.openedAtMs}|FULL_CLOSE" else "live|$positionId|${canonicalPosition6522.openedAtMs}|PARTIAL_CLOSE|$sellSig"
                val idKey = com.lifecyclebot.engine.truth.TerminalSellIdempotency6464.makeKey(
                    sellExecutionId = invariantCloseKey6522, fillId = invariantCloseKey6522, signature = invariantCloseKey6522,
                )
                val consume = com.lifecyclebot.engine.truth.TerminalSellIdempotency6464.beginTerminal(
                    key = idKey, positionId = positionId,
                    sitePath = "SellFinalizationCoordinator.finalize(${traderTag})",
                )
                if (consume == com.lifecyclebot.engine.truth.TerminalSellIdempotency6464.Consume.PROCEED) {
                    // V5.0.6466 §P0 — TERMINAL MUTATION AUTHORITY.
                    // Second-layer CAS keyed on runId+mode+positionId+
                    // generation+terminalSequence so replay/reconciler
                    // reattempts cannot double-fire the fanout even if
                    // the sellSig gets reused across a run restart.
                    val positionId6466 = positionId
                    val exitTrigger = intent.trigger.ifBlank { intent.reason.name }
                    val termClaim6466 = com.lifecyclebot.engine.truth.TerminalMutationAuthority6466.claim(
                        com.lifecyclebot.engine.truth.TerminalMutationAuthority6466.TerminalEvent(
                            positionId = positionId6466, mint = intent.mint, symbol = intent.symbol,
                            mode = "live", generation = canonicalPosition6522.openedAtMs,
                            terminalSequence = if (!partial) com.lifecyclebot.engine.truth.TerminalMutationAuthority6466.FULL_CLOSE_SEQUENCE_6522 else idKey.hashCode().toLong(),
                            runId = "run", exitReason = exitTrigger,
                        )
                    )
                    if (termClaim6466 != com.lifecyclebot.engine.truth.TerminalMutationAuthority6466.ClaimResult.GRANTED) {
                        // Duplicate: bail before any side effect.
                        skipCanonical7362("TERMINAL_CLAIM_DUP")
                        return@run
                    }
                    val performanceFee8391 = if (!partial && sellSig.isNotBlank() && actualConsumedRaw.signum() > 0)
                        com.lifecyclebot.engine.PerformanceFees8391.settle(positionId, intent.mint, "live", sellSig,
                            canonicalPosition6522.realizedProceedsSol + sellSolReceived - canonicalPosition6522.entryCostSol - canonicalPosition6522.feesSol - feesSol)
                        else 0.0
                    val settlementFees8391 = feesSol + performanceFee8391
                    // Freeze the row after reconciliation. The earlier intent may include fees or predate a slice.
                    val bookedBasis = com.lifecyclebot.engine.ReceiptBooking8418.soldBasisSol8418(
                        canonicalPosition6522.entryCostSol, canonicalPosition6522.soldCostBasisSol,
                        canonicalPosition6522.remainingQtyRaw, actualConsumedRaw,
                    )
                    capture8527.expectedBefore8418 = canonicalPosition6522
                    val positionApplied6486 = com.lifecyclebot.engine.truth.ExecutorCanonicalMirror6442.mirrorSell(
                        mint = intent.mint,
                        generation = canonicalPosition6522.openedAtMs,
                        soldQtyRaw = actualConsumedRaw,
                        proceedsSol = sellSolReceived,
                        soldCostBasisSol = bookedBasis,
                        feesSol = settlementFees8391,
                        paperMode = false,
                        terminal = !partial,
                        lane = com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.resolveExitLane(positionId, traderTag),
                        reason = intent.reason.name,
                        positionId7835 = positionId, sellExecutionId7835 = sellSig,
                        receiptCapture8527 = capture8527,
                    )
                    if (!positionApplied6486) {
                        com.lifecyclebot.engine.truth.TerminalSellIdempotency6464.releaseFailed7835(idKey, positionId)
                        com.lifecyclebot.engine.truth.TerminalMutationAuthority6466.releaseFailed7835(
                            "live", positionId, canonicalPosition6522.openedAtMs,
                            if (!partial) com.lifecyclebot.engine.truth.TerminalMutationAuthority6466.FULL_CLOSE_SEQUENCE_6522 else idKey.hashCode().toLong())
                        canonicalMutationFailed6486 = true
                        com.lifecyclebot.engine.truth.LearningQuarantineGate6470.quarantinePositionId(positionId, "LIVE_SELL_CANONICAL_POSITION_REJECTED_6486")
                        try { PipelineHealthCollector.labelInc("LIVE_SELL_CANONICAL_POSITION_REJECTED_6486") } catch (_: Throwable) {}
                        return@run
                    }
                    com.lifecyclebot.engine.truth.CanonicalLotQuantity6464.onSellFilled(
                        positionId = positionId, mint = intent.mint, filledQty = actualConsumedRaw,
                    )
                    com.lifecyclebot.engine.truth.EconomicEventSchema6464.recordSell(
                        mode = "live",
                        positionId = positionId, mint = intent.mint, symbol = intent.symbol,
                        idempotencyKey = idKey, partial = partial,
                        soldQty = actualConsumedRaw,
                        // V5.0.8760 — the position as it stood before this sell (canonical), not the original buy.
                        preRemainingQty = preRemaining8760(partial, actualConsumedRaw, canonicalPosition6522.remainingQtyRaw,
                            intent.entryTokenRaw.takeIf { it.signum() > 0 } ?: intent.confirmedWalletRaw),
                        preRemainingCostBasisSol = preRemainingCost8760(canonicalPosition6522.entryCostSol - canonicalPosition6522.soldCostBasisSol, intent.entrySolSpent),
                        grossProceedsSol = sellSolReceived, exitFeesSol = settlementFees8391,
                        solUsdAtExit = liveSolUsd8094(),
                        performanceFeeSol8391 = performanceFee8391,
                        confirmedSignature8422 = sellSig, exitReason8422 = exitTrigger,   // the journal names the exit's own trigger
                    )
                    if (!partial) {
                        val whole7835 = com.lifecyclebot.engine.truth.WholePositionEconomics7835.from(
                            requireNotNull(com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId)))
                        val realizedPct = whole7835.returnPct
                        val settledAt6485 = System.currentTimeMillis()
                        val holdLabels = com.lifecyclebot.engine.truth.ConfirmedHold.live(
                            positionId, intent.mint, canonicalPosition6522.openedAtMs, sellSig, settledAt6485)
                        val entrySnap6485 = com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.snapshot(positionId)
                        val outcome6485 = when {
                            whole7835.returnPct > 0.5 -> com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Outcome.WIN
                            whole7835.returnPct < -0.5 -> com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Outcome.LOSS
                            else -> com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Outcome.BREAKEVEN
                        }
                        com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.publish(
                            com.lifecyclebot.engine.truth.CanonicalTradeFinalizedBus6450.Event(
                                positionId = positionId, mint = intent.mint, outcome = outcome6485,
                                netRealizedPnlSol = whole7835.netSol,
                                grossRealizedPnlSol = whole7835.grossSol,
                                returnFraction = realizedPct / 100.0, netReturnPct = realizedPct, feesSol = whole7835.feesSol,
                                entryLane = entrySnap6485?.entryLane
                                    ?: com.lifecyclebot.engine.truth.EntryCohortAttribution7051.entryOwnerLane8087(positionId, traderTag),
                                entryStrategyPid = entrySnap6485?.entryStrategyPid ?: "",
                                entryTactic = entrySnap6485?.entryTactic ?: "",
                                exitReason = exitTrigger,
                                holdingTimeMs = if (entrySnap6485 != null) settledAt6485 - entrySnap6485.entryTimestampMs else 0L,
                                dataQuality = "confirmed_signature", priceIntegrity = "confirmed_signature",
                                mode = "live", settledAtMs = settledAt6485,
                                mfePct = holdLabels.high, maePct = holdLabels.low,
                                economicEventId = idKey,
                                performanceFeeSol8391 = performanceFee8391,
                                // V5.0.8082 — finality stated from the evidence in hand: a signed sell that consumed tokens.
                                economicFinality = if (sellSig.isNotBlank() && actualConsumedRaw.signum() > 0) "LIVE_FINALIZED" else "LIVE_UNVERIFIED",
                            )
                        )
                    }
                    // V5.0.6464 §P1 — root-cause TTL: a healthy terminal
                    // sell clears any stale MECHANICAL_FAULT header.
                    try {
                        val cur = com.lifecyclebot.engine.truth.RootCauseTtl6464.current()
                        if (cur != null && cur.reason.startsWith("MECHANICAL_FAULT"))
                            com.lifecyclebot.engine.truth.RootCauseTtl6464.clear()
                    } catch (_: Throwable) {}
                }
                // V5.0.6464 §P1 — occupancy: mark PENDING_EXIT then CLOSED as this path landed.
                com.lifecyclebot.engine.truth.CanonicalMintOccupancyRegistry6464.markPendingExit(
                    mode = "live", mint = intent.mint, symbol = intent.symbol,
                    source = "SellFinalizationCoordinator",
                )
                if (fin.finalState == TxMetaSellFinalizer.FinalState.CLEARED) {
                    com.lifecyclebot.engine.truth.CanonicalMintOccupancyRegistry6464.markClosed("live", intent.mint)
                    // V5.0.8270 — a rotation victim's capital is confirmed here, by its finalized sell.
                    try { com.lifecyclebot.engine.truth.OpportunityRotation8098.capitalConfirmed8270(intent.mint) } catch (_: Throwable) {}
                }
                com.lifecyclebot.engine.truth.AuthoritySnapshotVersion6464.bump("sell_finalized_${intent.symbol}")
            } catch (t: Throwable) {
                canonicalMutationFailed6486 = true
                try { ForensicLogger.lifecycle("LIVE_SELL_CANONICAL_FANOUT_FAILED_6486", "mint=${intent.mint.take(10)} sig=${sellSig.take(12)} err=${t.message?.take(100)}") } catch (_: Throwable) {}
            }
        }
        // V5.0.8144 — sell spine: chain-proven wallet delta read; canonical close mutated (terminal) or not.
        try { SellRouteSpine8144.onFinalized8144(intent.mint, !canonicalMutationFailed6486, remainingRaw.signum() == 0) } catch (_: Throwable) {}
        val assessedFee8391 = com.lifecyclebot.engine.PerformanceFees8391.feeForSignature(sellSig, "live", intent.mint)
        val netResult8391 = if (assessedFee8391 > 0.0) result6486.copy(realizedPnl = RealizedPnLCalculator.calculate(
            intent.entrySolSpent, intent.entryTokenRaw, actualConsumedRaw, sellSolReceived, feesSol + assessedFee8391)) else result6486
        if (canonicalMutationFailed6486) return netResult8391.copy(pendingRetry = true)
        // Return evidence only. Executor completes native terminal bookkeeping before publishing any callback.
        val applied = capture8527.receipt
        if (applied != null) {
            // Net accounting for this confirmed slice uses exactly the booked cost, proceeds and fees.
            val bookedPnl = RealizedPnLCalculator.calculate(
                applied.soldCostSol, applied.consumedRaw, applied.consumedRaw,
                applied.grossProceedsSol, applied.feesSol,
            )
            return netResult8391.copy(realizedPnl = bookedPnl, canonicalSlice8527 = applied)
        }
        return netResult8391.copy(canonicalSlice8527 = capture8527.receipt)
    }
}

/** V5.0.8094 — the SOL/USD price a live sale is valued at; CostLedger7962 refused every live close without it. */
internal fun liveSolUsd8094(): Double =
    try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
