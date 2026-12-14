                fun promoteVerifiedLiveBuy(
                    qtyUi: Double,
                    stage: String,
                    decimals: Int = -1,
                    actualCostSol6486: Double,
                    actualRawQty6637: java.math.BigInteger,
                    canonicalPositionId6636: String,
                    capturedEntry9508: VerifiedEntryHandoff9508.Captured?,
                    committedReceipt9508: VerifiedEntryHandoff9508.Receipt,
                ) {
                    val promoted = VerifiedEntryHandoff9508.publish(ts, capturedEntry9508, committedReceipt9508)
                        ?: return // exact committed lot closed/replaced; never resurrect a newer runtime entry
                    // V5.0.6311 → 6320 — WALLET-VERIFIED FILL LATCH.
                    if (decimals >= 0) {
                        try { walletDecimalsByMint6311[verifyMint] = decimals } catch (_: Throwable) {}
                    }

                    // V5.0.6320 — CANONICAL BUY FILL LATCH (§8). Store the
                    // on-chain-proven entry snapshot in the mint-keyed
                    // registry. Downstream SELL journal / position card /
                    // MFE tracker override their stale ts.position readings
                    // with the canonical record so the multi-source-of-
                    // truth divergence (Pilly journal e=$0.00009761 vs
                    // position card $0.00000587 vs sell toast −31%) stops.
                    try {
                        val entryPxSol = if (qtyUi > 0.0 && actualCostSol6486 > 0.0) actualCostSol6486 / qtyUi else 0.0
                        val entryPxUsd = promoted.entryPrice
                            .takeIf { it.isFinite() && it > 0.0 }
                            ?: 0.0
                        com.lifecyclebot.engine.CanonicalBuyFillRegistry.record(
                            com.lifecyclebot.engine.CanonicalBuyFillRegistry.CanonicalBuyFill(
                                mint = verifyMint,
                                walletVerifiedQty = qtyUi,
                                decimals = decimals,
                                entryPriceSol = entryPxSol,
                                entryPriceUsd = entryPxUsd,
                                solSpentNet = actualCostSol6486,
                                entryTsMs = promoted.entryTime,
                                buySignature = try { verifySig } catch (_: Throwable) { "" },
                                fillIndex = 0,
                                lane = com.lifecyclebot.engine.LaneAlias.normalize(layerTag).ifBlank { layerTag },
                            )
                        )
                    } catch (_: Throwable) {}

                    // V5.0.6344 — APPEND to immutable FillLotLedger6344.
                    // Primary key = walletAddress + mintAddress + confirmedBuyTxSig.
                    // First write wins; reconciliation and top-ups create new
                    // rows via new signatures. This is the authoritative cost-
                    // basis feed for [CanonicalPnLAuthority6343] via
                    // [RealizedPnlConduit6344].
                    try {
                        val entryPxSol6344 = if (qtyUi > 0.0 && actualCostSol6486 > 0.0) actualCostSol6486 / qtyUi else 0.0
                        val entryPxUsd6344 = promoted.entryPrice
                            .takeIf { it.isFinite() && it > 0.0 }
                            ?: 0.0
                        com.lifecyclebot.engine.FillLotLedger6344.appendBuy(
                            walletAddress = verifyWallet.publicKeyB58,
                            mintAddress = verifyMint,
                            buyTxSig = verifySig,
                            entryCostSol = SolAmount.of(actualCostSol6486),
                            entryQty = TokenQuantity.of(qtyUi),
                            entryPriceSolPerToken = PriceSolPerToken.of(entryPxSol6344),
                            entryPriceUsdPerToken = PriceUsdPerToken.of(entryPxUsd6344),
                            decimals = decimals,
                            laneCanonical = com.lifecyclebot.engine.LaneAlias.normalize(layerTag).ifBlank { layerTag },
                            entryTsMs = promoted.entryTime,
                        )
                    } catch (_: Throwable) {}

                    // V5.0.6311 — journaled-BUY qty backfill. The BUY row was
                    // recorded 15-45s ago with ts.position.qtyToken set from
                    // rawTokenAmountToUiAmount (heuristic if decimals unknown).
                    // Wallet-verify has now proven the true qty. If the two
                    // differ by >10% we retro-fix the last BUY row in
                    // TradeHistoryStore so downstream MFE/PnL/learning read
                    // the truth, not the pre-verify heuristic. This closes
                    // the WADDLE loop at the journal source (P0-A of 6311).
                    try {
                        val stalePos = ts.position.qtyToken
                        val stale = if (stalePos > 0.0) stalePos else -1.0
                        if (qtyUi > 0.0 && stale > 0.0) {
                            val ratio = maxOf(qtyUi, stale) / minOf(qtyUi, stale)
                            if (ratio > 1.10) {
                                val backfilled = TradeHistoryStore.backfillLastBuyEntryQty6311(verifyMint, qtyUi, decimals)
                                try {
                                    ForensicLogger.lifecycle(
                                        "BUY_QTY_BACKFILL_WALLET_VERIFIED_6311",
                                        "mint=${verifyMint.take(10)} sym=$verifySymbol stage=$stage staleQty=${stale.fmt(6)} walletQty=${qtyUi.fmt(6)} ratio=${ratio.fmt(2)}× backfilledRows=$backfilled decimals=$decimals",
                                    )
                                    PipelineHealthCollector.labelInc("BUY_QTY_BACKFILL_WALLET_VERIFIED_6311")
                                } catch (_: Throwable) {}
                            }
                        }
                    } catch (_: Throwable) {}

                    // Native lanes own the pending attempt, then acquire this exact finalized lot's USD basis.
                    try { com.lifecyclebot.engine.truth.NativeEntryProjection9320.refreshVerified(ts, requireNotNull(sealedIntent7835).attemptId) }
                    catch (_: Throwable) {}
                    // V5.0.3686 — SOURCE FIX: every verified live-buy promotion must
                    // atomically restore the TokenState into BotService.status.tokens.
                    // 3501 worked because the TokenState generally survived the verify
                    // window. Later watchlist/source reapers can evict it while the
                    // side-effect verifier is sleeping. If promotion happens after that,
                    // the wallet holds the token but UI/exits iterate status.tokens and
                    // never see it. This helper is used by ALL promotion branches:
                    // direct tx-parse, last-chance ATA rescue, and TradeVerifier rescue.
                    try {
                        synchronized(com.lifecyclebot.engine.BotService.status.tokens) {
                            com.lifecyclebot.engine.BotService.status.tokens[verifyMint] = ts
                        }
                    } catch (_: Throwable) {}
                    try { PositionPersistence.savePosition(ts) } catch (e: Exception) {
                        ErrorLogger.error("Executor", "💾 persist after $stage failed: ${e.message}", e)
                    }
                    try { WalletTokenMemory.recordBuy(ts) } catch (_: Exception) {}
                    commitVerifiedLiveBuySideEffects6637(
                        qtyUi = qtyUi,
                        actualCostSol = actualCostSol6486,
                        decimals = decimals,
                        actualRawQty = actualRawQty6637,
                        canonicalPositionId = canonicalPositionId6636,
                    )
                    try {
                        ForensicLogger.lifecycle(
                            "LIVE_POSITION_PROMOTED_VISIBLE",
                            "stage=$stage symbol=${verifySymbol} mint=${verifyMint.take(10)} qty=${qtyUi.fmt(4)} inStatusTokens=${try { com.lifecyclebot.engine.BotService.status.tokens.containsKey(verifyMint) } catch (_: Throwable) { false }}"
                        )
                    } catch (_: Throwable) {}
                }
