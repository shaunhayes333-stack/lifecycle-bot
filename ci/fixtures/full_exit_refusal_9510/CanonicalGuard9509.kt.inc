        // V5.0.6501 §4 — CANONICAL EXISTENCE GATE. Operator's 6500 dump
        // showed 140 PAPER_CLOSE_FAILED + 140 SELL_BLOCKED_NO_CANONICAL_POSITION_6373
        // + 141 TERMINAL_SELL_ABANDONED_6454 rows from stale exit requests
        // for positions that no longer exist in canonical authority.
        // Refuse the sell UPSTREAM before executor invocation.
        // Skip the gate for INVARIANT_QUARANTINE_6500 sweeps and other
        // authority-driven paths where the canonical entry may already
        // have been cleared as part of the same transaction.
        val skip6501 = reason.contains("INVARIANT_QUARANTINE_6500") ||
            reason.contains("ORPHAN_RECONCIL") ||
            reason.contains("BOOTUP_RESURRECT") ||
            reason.contains("MANUAL_TP_TRIGGERED_") ||
            reason.contains("STARTUP_SWEEP")
        if (!skip6501) {
            val exitEligibility6570 = try {
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.exitEligibility6570(
                    mint = ts.mint,
                    expectedMode = if (ts.position.isPaperPosition) "paper" else "live",
                )
            } catch (_: Throwable) { null }
            if (exitEligibility6570 != null && !exitEligibility6570.eligible) {
                // V5.0.7128 — A MISSING RECORD IS NOT A CLOSED POSITION.
                //
                // Operator: "a round trip means from discovery to sell thru the
                // aate system on a token dude... it shouldn't be blocking sells."
                //
                // This branch refused the exit and returned ALREADY_CLOSED, which
                // tells every caller the position is gone. For a mint the WALLET
                // STILL HOLDS that is not merely wrong, it is unsellable: the
                // protective path declines, reports the position closed, and the
                // tokens sit on chain with no exit the bot will take.
                //
                // That is precisely the set of tokens this session has been
                // chasing. LiveCanonicalRecovery6686 skips a wallet mint whose
                // basis it cannot prove — 126 to 159 skips per snapshot — so those
                // mints have no canonical position, and every one of them was
                // landing here and being refused. Real money, bought by the bot,
                // held by the bot, with the stop-loss path answering "already
                // closed".
                //
                // The eligibility check is still right for its real job: refusing
                // a duplicate or phantom exit on something the wallet does NOT
                // hold. So the refusal is now conditioned on that, and on-chain
                // holding is the deciding evidence rather than the ledger's
                // ability to explain itself.
                //
                // DIRECTION OF THE ASYMMETRY. Wrongly allowing an exit on a token
                // we hold sells something we own — recoverable, and the executor's
                // own quantity and route guards still apply downstream. Wrongly
                // refusing strands the position permanently. On real money the
                // safe failure is to let the protective exit proceed.
                //
                // This does not widen anything else: the bypass list immediately
                // above already lets ORPHAN_RECONCIL / BOOTUP_RESURRECT /
                // STARTUP_SWEEP exits through this same gate, so the downstream
                // path is already required to cope with an exit that has no
                // canonical position. This build stops that tolerance from
                // depending on which reason string the caller happened to use.
                val walletStillHolds7128 = try {
                    val held7128 = HostWalletTokenTracker.getEntry(ts.mint)
                    // V5.0.7807 — a funded LIVE quarantine is held inventory: quarantine
                    // never refuses its protective exit (Field Manual L407).
                    (held7128 != null && held7128.uiAmount > 0.0) ||
                        (!ts.position.isPaperPosition && com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.hasFundedProtectiveQuarantine7807(ts.mint))
                } catch (_: Throwable) { false }
                // V5.0.7807 — an emergency on a funded LIVE QUARANTINED row is a held
                // position, not a phantom: never answer it ALREADY_CLOSED.
                if (walletStillHolds7128 || (bypass7807 && fundedQuarantine7807(ts.mint))) {
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "EXIT_ALLOWED_WALLET_HOLDS_NO_CANONICAL_7128",
                            "mint=${ts.mint.take(10)} symbol=${ts.symbol ?: "?"} reason=$reason eligibility=${exitEligibility6570?.reason} uiAmount=${HostWalletTokenTracker.getEntry(ts.mint)?.uiAmount} action=allow_protective_exit_wallet_holds_tokens",
                        )
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXIT_ALLOWED_WALLET_HOLDS_NO_CANONICAL_7128")
                    } catch (_: Throwable) {}
                } else {
                    try {
                        com.lifecyclebot.engine.ForensicLogger.lifecycle(
                            "EXIT_REJECTED_NO_CANONICAL_POSITION_6501",
                            "mint=${ts.mint.take(10)} symbol=${ts.symbol ?: "?"} reason=$reason eligibility=${exitEligibility6570?.reason} walletHolds=false action=refuse_before_executor",
                        )
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EXIT_REJECTED_NO_CANONICAL_POSITION_6501")
                        ExitAudit9497.noInventory9499.add("at=${System.currentTimeMillis()} mint=${ts.mint} " +
                            "id=${ts.position.positionId} paper=${ts.position.isPaperPosition} reason=${reason.take(80)} " +
                            "eligibility=${exitEligibility6570?.reason} walletHolds=false")
                    } catch (_: Throwable) {}
                    // V5.0.7948 — nothing to sell: this request's trigger is not a pending exit.
                    com.lifecyclebot.engine.truth.ExitTelemetryStamper6732.clearTrigger7807(ts.mint)
                    return SellResult.ALREADY_CLOSED
                }
            }
        }
