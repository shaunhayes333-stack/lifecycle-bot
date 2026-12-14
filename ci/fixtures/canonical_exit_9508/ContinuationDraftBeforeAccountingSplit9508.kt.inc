                    // V5.0.6325 — CANONICAL POSITION AUTHORITY WIRE-IN. Upsert
                    // the WALLET_TX_DELTA into CanonicalPositionRegistry so
                    // downstream sell qty, learning eligibility, and health
                    // report all read one authoritative record. Also emits
                    // BUY_EXECUTED_6324 for the buy-telemetry split.
                    try {
                        com.lifecyclebot.engine.CanonicalPositionRegistry.upsertQuantity(
                            mint = verifyMint,
                            rawAmount = proof.amountRaw,
                            decimals = proof.decimals,
                            newAuthority = com.lifecyclebot.engine.CanonicalPositionRegistry.QuantityAuthority.WALLET_TX_DELTA,
                            signature = verifySig,
                            source = proof.source.name,
                        )
                        PipelineHealthCollector.labelInc("BUY_EXECUTED_6324")
                    } catch (_: Throwable) {}
                    val beforeOpen = try { HostWalletTokenTracker.getOpenCount() } catch (_: Throwable) { -1 }
                    try { HostWalletTokenTracker.recordBuyConfirmedWithProof(ts, proof, verifySig) } catch (e: Throwable) {
                        ErrorLogger.error("Executor", "🚨 HOST_TRACKER_RECORD_WITH_PROOF_FAILED: $verifySymbol — ${e.javaClass.simpleName}: ${e.message?.take(120)}", e)
                        try { HostWalletTokenTracker.recordBuyPending(verifyMint, verifySymbol, verifySig) } catch (_: Throwable) {}
                        lastLiveBuyStop8252[verifyMint] = "HOST_TRACKER_RECORD_WITH_PROOF_FAILED"   // V5.0.8496 — the ticket names this stop (was UNNAMED_8330)
                        return false
                    }
                    val afterOpen = try { HostWalletTokenTracker.getOpenCount() } catch (_: Throwable) { -1 }
                    val opened = try { HostWalletTokenTracker.hasOpenPosition(verifyMint) } catch (_: Throwable) { false }
                    if (!opened) {
                        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("BUY_PENDING_BALANCE_PROOF", "mint=${verifyMint.take(10)} symbol=$verifySymbol stage=$stage reason=TRACKER_NOT_OPEN_AFTER_PROOF source=${proof.source}") } catch (_: Throwable) {}
                        lastLiveBuyStop8252[verifyMint] = "BUY_PENDING_BALANCE_PROOF"   // V5.0.8496 — the ticket names this stop (was UNNAMED_8330)
                        return false
                    }
                    try { com.lifecyclebot.engine.ForensicLogger.lifecycle("TOKEN_TRACKER_BUY_CONFIRMED_WITH_PROOF", "mint=${verifyMint.take(10)} symbol=$verifySymbol source=${proof.source} rawAmount=${proof.amountRaw} decimals=${proof.decimals} open=$beforeOpen->$afterOpen") } catch (_: Throwable) {}
                    LiveTradeLogStore.log(
                        verifyTradeKey, verifyMint, verifySymbol, "BUY",
                        LiveTradeLogStore.Phase.BUY_VERIFIED_LANDED,
                        "LIVE_BUY_LANDED — proof=${proof.source} raw=${proof.amountRaw} decimals=${proof.decimals} host_tracker open=$beforeOpen→$afterOpen | mint_tracked=$opened",
                        tokenAmount = ts.position.qtyToken, sig = verifySig, traderTag = "MEME",
                    )
                    try {
                        if (canonicalOpen6486) ExitStyle9175.bindLive9499(pidLive6486, verifyMint, sealedIntent7835.canonicalLane,
                            sealedIntent7835.candidateVersion, sealedIntent7835.admissionProof)
                    } catch (_: Exception) { PipelineHealthCollector.labelInc("EXIT_STYLE_BIND_FAILED_9499") }
                    if (canonicalOpen6486) try {
                        AICrossTalk.bindLanded(pidLive6486, verifyMint, sealedIntent7835)
                    } catch (_: Exception) { PipelineHealthCollector.labelInc("CROSS_TALK_BIND_FAILED") }
                    try { com.lifecyclebot.engine.truth.EntryReceipt8500.onLiveBuy8500(ts, entryEvidence7863.receipt8506, pidLive6486) } catch (_: Throwable) {}  // V5.0.8500 — the door and chart position of this live buy
                    try { com.lifecyclebot.engine.ForensicLogger.lifecycle("LIVE_BUY_LANDED", "mint=${verifyMint.take(10)} symbol=$verifySymbol source=${proof.source} rawAmount=${proof.amountRaw} decimals=${proof.decimals} sig=${verifySig.take(16)}") } catch (_: Throwable) {}
                    // V5.0.6405 §5/§7/§1+§2 — canonical buy-verified wire.
                    // Stamps the raw-qty entry ledger, the position-generation
                    // bridge, the canonical event stream, and the durable
                    // portfolio store in one atomic hop. All calls are
                    // best-effort — the authorities own their own no-op paths
                    // when unattached.
                    try {
                        val positionGen = ts.position.entryTime.takeIf { it > 0L }
                            ?: System.currentTimeMillis()
                        com.lifecyclebot.engine.truth.PositionGenerationBridge6405.set(
                            verifyMint, positionGen,
                        )
                        com.lifecyclebot.engine.truth.DecimalIntegrityAuthority6405.recordEntryRaw(
                            mint = verifyMint,
                            positionGeneration = positionGen,
                            entryRaw = proof.amountRaw,
                        )
                        val walletAddr = try { verifyWallet.publicKeyB58 } catch (_: Throwable) { "" }
                        val entryLamports = java.math.BigInteger.valueOf(
                            (ts.position.costSol.coerceAtLeast(0.0) * 1_000_000_000.0).toLong(),
                        )
                        com.lifecyclebot.engine.truth.CanonicalEventStream6405.append(
                            wallet = walletAddr,
                            mint = verifyMint,
                            positionGeneration = positionGen,
                            type = com.lifecyclebot.engine.truth
                                .CanonicalEventStream6405.Type.BUY_VERIFIED,
                            rawQty = proof.amountRaw,
                            lamports = entryLamports,
                            source = "LIVE_BUY_LANDED",
                            note = "sig=${verifySig.take(16)} decimals=${proof.decimals}",
                        )
                        com.lifecyclebot.engine.truth.PortfolioStore6405.appendEvent(
                            wallet = walletAddr,
                            mint = verifyMint,
                            positionGeneration = positionGen,
                            kind = "BUY_VERIFIED",
                            rawQty = proof.amountRaw,
                            lamports = entryLamports,
                            source = "LIVE_BUY_LANDED",
                            note = "sig=${verifySig}",
                        )
                        com.lifecyclebot.engine.truth.PortfolioStore6405.upsertPosition(
                            com.lifecyclebot.engine.truth.PortfolioStore6405.PositionRow(
                                wallet = walletAddr,
                                mint = verifyMint,
                                positionGeneration = positionGen,
                                entryRaw = proof.amountRaw,
                                soldRaw = java.math.BigInteger.ZERO,
                                entryLamports = entryLamports,
                                isPaper = ts.position.isPaperPosition,
                                terminal = null,
                                terminalAtMs = null,
                            ),
                        )
                        com.lifecyclebot.engine.truth.CheckpointRecoveryAuthority6405.upsert(
                            com.lifecyclebot.engine.truth.CheckpointRecoveryAuthority6405.OpenPosition(
                                wallet = walletAddr,
                                mint = verifyMint,
                                positionGeneration = positionGen,
                                entryRaw = proof.amountRaw,
                                soldRaw = java.math.BigInteger.ZERO,
                                entryLamports = entryLamports,
                                isPaper = ts.position.isPaperPosition,
                            ),
                        )
                    } catch (_: Throwable) {}
                    buyAttemptTrace4576("WALLET_PROOF_OK", "stage=$stage proof=${proof.source} qty=$qtyUi cost=$actualCostSol6486 fee=$actualFeeSol6486 sig=${verifySig.take(16)}")
                    return true