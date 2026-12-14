    private fun canonicalExitTokenSnapshot6512(): List<com.lifecyclebot.data.TokenState> {
        // V5.0.7254 — exit management is account scoped.  The canonical store
        // deliberately retains both PAPER and LIVE positions, but feeding the
        // union into the current runtime made LIVE manage a stale PAPER CAT
        // position (partial-close spam, false exitScope=1 and cross-asset mark
        // repair) while canonical LIVE inventory was actually empty.
        val activeExitMode7254 = if (RuntimeModeAuthority.isPaper()) "paper" else "live"
        // V5.0.7809 — exit scope = protective inventory (funded LIVE quarantines
        // included, one row per mint), not openPositions(): the held supervisor
        // counted a funded quarantine that this snapshot never marked or managed
        // (Field Manual L39, L407).
        val canonical = try {
            solanaExitScope7819(
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveExitScope7809(activeExitMode7254)
            )
        } catch (_: Throwable) { emptyList() }
        if (canonical.isEmpty()) return emptyList()
        val tokenByMint = try { synchronized(status.tokens) { status.tokens.values.associateBy { it.mint } } } catch (_: Throwable) { emptyMap() }
        val latestBuyByMint6513 = try { TradeHistoryStore.getLatestBuyByMintSnapshot() } catch (_: Throwable) { emptyMap() }
        var missingState = 0; var missingMark = 0; var projected = 0; var cacheHydrated = 0
        val out = canonical.map { cp ->
            val qty = try { cp.remainingQtyRaw.toBigDecimal().movePointLeft(cp.quantityScale).toDouble() } catch (_: Throwable) { 0.0 }
            val basis = (cp.entryCostSol - cp.soldCostBasisSol).coerceAtLeast(0.0)
            val existing = tokenByMint[cp.mint]
            val ts = existing ?: com.lifecyclebot.data.TokenState(mint = cp.mint, symbol = cp.symbol).also {
                try { synchronized(status.tokens) { status.tokens.putIfAbsent(cp.mint, it) } } catch (_: Throwable) { missingState++ }
            }
            val journalBuy6513 = latestBuyByMint6513[cp.mint]
            val canonicalEntryPrice6513 = cp.entryPriceUsd.takeIf { it > 0.0 }
                ?: journalBuy6513?.entryPriceSnapshot?.takeIf { it > 0.0 }
                ?: journalBuy6513?.price?.takeIf { it > 0.0 }
                ?: 0.0
            val cached = try { TokenMapAuthority.cachedForExit6513(cp.mint) } catch (_: Throwable) { null }
            // V5.0.7273 — a route-derived cache price is a fallback for a mark that
            // is missing or old; it is not allowed to place a position more than
            // 100x from its own entry in one write, which the WS tick filter and the
            // pair poll both already refuse. The previous mark stands and the hot
            // loop's fan-out decides.
            val cacheJumpRejected7273 = cached != null && canonicalEntryPrice6513 > 0.0 && run {
                val cpx = cached.priceUsd ?: 0.0
                if (cpx <= 0.0) return@run true
                val r = cpx / canonicalEntryPrice6513
                !r.isFinite() || r > 100.0 || r < 0.01
            }
            if (cacheJumpRejected7273) {
                try { PipelineHealthCollector.labelInc("EXIT_CACHE_HYDRATE_JUMP_REJECTED_7273") } catch (_: Throwable) {}
            }
            if ((ts.lastPrice <= 0.0 || System.currentTimeMillis() - ts.lastPriceUpdate > 90_000L) && cached != null && !cacheJumpRejected7273) {
                // V5.0.8552 D5 — the cached route price is offered at the cache's own time: it no longer replaces a newer mark
                TokenFacts.writePrice(ts, cached.priceUsd ?: 0.0, cached.sourceScanner.ifBlank { "TOKEN_MAP_CACHE_6513" }, if (cached.updatedAtMs > 0L) TokenFacts.Rank.AGGREGATE else TokenFacts.Rank.RESTORE,
                    cached.updatedAtMs, pool = cached.poolAddress.ifBlank { cached.pairAddress }, dex = cached.dexId)
                ts.tokenMap = cached
                // V5.0.8551 — the cached route's depth is offered to the store at the cache's own time (it no longer
                // overwrites a newer reading), and the swapped-in map is re-mirrored from the store's fact.
                cached.liquidityUsd?.let { cl -> if (cached.updatedAtMs > 0L) com.lifecyclebot.engine.truth.TokenFacts.writeLiquidity(ts, cl, "TOKEN_MAP_CACHE_6513", com.lifecyclebot.engine.truth.TokenFacts.Rank.AGGREGATE, cached.updatedAtMs)
                    else com.lifecyclebot.engine.truth.TokenFacts.writeLiquidity(ts, cl, "TOKEN_MAP_CACHE_6513", com.lifecyclebot.engine.truth.TokenFacts.Rank.RESTORE, 0L) }
                com.lifecyclebot.engine.truth.TokenFacts.mirror(ts)
                cacheHydrated++
            }
            val old = ts.position
            if (!old.isOpen || old.positionId != cp.positionId || kotlin.math.abs(old.qtyToken - qty) > 1e-12 || !old.tradingMode.equals(cp.lane, true) || old.entryPrice <= 0.0) {
                ts.position = old.copy(
                    qtyToken = qty,
                    entryPrice = old.entryPrice.takeIf { it > 0.0 } ?: canonicalEntryPrice6513,
                    entryTime = cp.openedAtMs, costSol = basis,
                    isPaperPosition = cp.mode.equals("paper", true), tradingMode = cp.lane,
                    positionId = cp.positionId,
                    entryPriceSource = old.entryPriceSource.ifBlank { cp.entryPriceSource },
                    entryPoolAddress = old.entryPoolAddress.ifBlank { cp.entryPoolAddress },
                    entryDex = old.entryDex.ifBlank { cp.entryDex },
                    highestPrice = maxOf(old.highestPrice, old.entryPrice.takeIf { it > 0.0 } ?: canonicalEntryPrice6513),
                )
                projected++
            }
            // V5.0.6651 — a positive price is not necessarily an executable
            // mark. The old gate refreshed only zero prices, allowing a
            // positive 3-4 minute-old value to flow into stale-feed eviction.
            val markAgeMs6651 = ts.lastPriceUpdate.takeIf { it > 0L }
                ?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) }
                ?: Long.MAX_VALUE
            val stateMarkStale6651 = markAgeMs6651 > 60_000L
            val provenanceFresh6651 = try {
                com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.isFresh(cp.mint, 60_000L)
            } catch (_: Throwable) { false }
            val refreshNeeded6651 = ts.position.entryPrice <= 0.0 || ts.lastPrice <= 0.0 ||
                stateMarkStale6651 || !provenanceFresh6651
            // V5.0.7204 §THE_MARK_IS_ONLY_REFETCHED_ONCE_IT_IS_ALREADY_USELESS.
            //
            // Operator 5.0.7203: RISK_CLOCK_BLOCKED_7001_MARK_STALE=40,502,
            // MISSING_MARK_CAUSE_7001_MARK_STALE=18,685, QUOTE_STALE_6452=20,375
            // against fresh=17,580 — more than half of every freshness read
            // refused — and stopLatency NORMAL_STOP max=61,013ms.
            //
            // 61,013ms is not a coincidence. THREE independent thresholds in
            // this pipeline are all exactly 60,000ms:
            //
            //   BotService:5133   markUsable6882 = th6882.markAgeMs <= 60_000L
            //                     — the risk clock's USABILITY bar.
            //   here (6651)       stateMarkStale6651 = markAgeMs6651 > 60_000L
            //                     — the REFRESH trigger.
            //   here (6651)       isFresh(cp.mint, 60_000L)
            //                     — the provenance READ bar.
            //
            // The refresh request and the usability verdict therefore flip at
            // the same instant. A mark is never topped up while it is still
            // good; it is re-fetched only once it has ALREADY stopped being
            // admissible. So every position cycles fresh -> usable for 60s ->
            // unusable and only then eligible, and stays unusable for however
            // long the TTL gate plus an HTTP round trip takes. During that
            // window BotService:5140 routes the risk clock into the
            // heartbeat-only branch with markPx=0.0, where no threshold can
            // latch — so a position that crosses its stop mid-gap does not
            // latch the stop until the feed catches up. That gap IS the stop
            // latency, and its ceiling is the 60s bar. Same shape as 7148 and
            // 7201: a remedy gated behind a threshold it can only reach after
            // the harm it exists to prevent has already happened.
            //
            // The correct trigger is already written down one screen up.
            // MarkRefreshDedupTtl6594.TTL_SUCCESS_MS = 30s is 6594's own
            // statement of how long a successful mark stays authoritative;
            // refresh when it stops being authoritative, not 30s after. Read
            // from that constant rather than restating 30_000L, because the
            // rate limiter and the trigger drifting apart is precisely this
            // defect — if they share one number they cannot disagree.
            //
            // This CANNOT cause a refresh storm, and that is the whole reason
            // it is safe: the TTL below is the storm guard and it is untouched,
            // so actual network refreshes stay bounded at <=1 per mint per 30s
            // exactly as they are today. Only the PHASE moves — the attempt
            // now lands while the mark has 30s of admissibility left instead
            // of after it has none. MARK_REFRESH_TTL_SKIPPED_6594 will rise;
            // that counter measures requests refused by the gate, not traffic.
            //
            // No exit threshold, stop, cap or lane behaviour is touched. The
            // usability bar (5133) and the read bar (isFresh) keep their 60s
            // deliberately — this build makes the mark arrive in time to meet
            // them, it does not lower what they demand.
            val markTopUpDue7204 = markAgeMs6651 > MarkRefreshDedupTtl6594.TTL_SUCCESS_MS
            if (refreshNeeded6651 || markTopUpDue7204) {
                // V5.0.7204 — missingMark and the four 7001 cause counters stay
                // keyed on refreshNeeded6651 ALONE. A pre-expiry top-up is not
                // a missing mark, and folding it in here would inflate exactly
                // the diagnostic 7001 built to be trustworthy, then have the
                // next snapshot read as a feed collapse that this build caused.
                if (refreshNeeded6651) {
                    missingMark++
                    // V5.0.7001 — missingMark is an OR of four very different
                    // faults and the log reported only the sum. "89 of 100" has
                    // been quoted in three consecutive diagnoses, including mine,
                    // without anyone being able to say WHICH of the four it is —
                    // and they need opposite fixes: no entry price is a ledger
                    // problem, no mark is a feed problem, a stale mark is a cadence
                    // problem, and failed provenance is a classifier problem.
                    // Split the counter so the next snapshot names it.
                    try {
                        when {
                            ts.position.entryPrice <= 0.0 ->
                                PipelineHealthCollector.labelInc("MISSING_MARK_CAUSE_7001_NO_ENTRY_PRICE")
                            ts.lastPrice <= 0.0 ->
                                PipelineHealthCollector.labelInc("MISSING_MARK_CAUSE_7001_NO_MARK")
                            stateMarkStale6651 ->
                                PipelineHealthCollector.labelInc("MISSING_MARK_CAUSE_7001_MARK_STALE")
                            else ->
                                PipelineHealthCollector.labelInc("MISSING_MARK_CAUSE_7001_PROVENANCE_REFUSED")
                        }
                    } catch (_: Throwable) {}
                } else {
                    // The mark is still admissible and is being topped up
                    // BEFORE it expires. This counter rising while
                    // MISSING_MARK_CAUSE_7001_MARK_STALE and
                    // RISK_CLOCK_BLOCKED_7001_MARK_STALE fall is the whole
                    // proof of this build.
                    try { PipelineHealthCollector.labelInc("MARK_TOPUP_PRE_EXPIRY_7204") } catch (_: Throwable) {}
                }
                // V5.0.6594 §MARK_REFRESH_DEDUP_TTL — enforce a per-mint TTL
                // so the exit-feed 5s cadence cannot re-queue the same
                // refresh 9× per position per tick as it did on 6591.
                val nowMs6594 = System.currentTimeMillis()
                val lastAttempt6594 = exitMarkRefreshLastAttemptMs6594[cp.mint] ?: 0L
                val lastSuccess6594 = exitMarkRefreshLastSuccessMs6594[cp.mint] ?: 0L
                val ttlActive6594 = when {
                    nowMs6594 - lastSuccess6594 < MarkRefreshDedupTtl6594.TTL_SUCCESS_MS -> true
                    nowMs6594 - lastAttempt6594 < MarkRefreshDedupTtl6594.TTL_FAILURE_MS -> true
                    else -> false
                }
                if (ttlActive6594) {
                    try { PipelineHealthCollector.labelInc("MARK_REFRESH_TTL_SKIPPED_6594") } catch (_: Throwable) {}
                } else if (exitMarkRefreshPending6513.add(cp.mint)) {
                    exitMarkRefreshLastAttemptMs6594[cp.mint] = nowMs6594
                    // V5.0.6592 §MARK_REFRESH_CLASS_ROUTING — the operator's
                    // 24,807-mark-refresh storm was driven by STOCK_* /
                    // FOREX_* / ALT_* positions carrying assetClass=SOLANA_TOKEN
                    // through the canonical row (upstream leak, patched in
                    // CanonicalPositionAuthority6441.openPosition). Belt-and-
                    // braces: if the stored class STILL says SOLANA_TOKEN
                    // but the positionId prefix implies a non-Solana class,
                    // route by the inferred class and fire the invariant.
                    val inferredMarkClass6592 = com.lifecyclebot.engine.truth.AssetClass.fromPositionIdPrefix(cp.positionId)
                    val effectiveMarkClass6592 = when {
                        inferredMarkClass6592 == com.lifecyclebot.engine.truth.AssetClass.UNKNOWN -> cp.assetClass
                        cp.assetClass == com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN &&
                            inferredMarkClass6592 != com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN -> {
                            try {
                                PipelineHealthCollector.labelInc("ASSET_CLASS_MARK_REFRESH_ROUTING_CORRECTED_6592")
                                ForensicLogger.lifecycle(
                                    "ASSET_CLASS_MARK_REFRESH_ROUTING_CORRECTED_6592",
                                    "positionId=${cp.positionId} storedClass=${cp.assetClass.tag} inferredClass=${inferredMarkClass6592.tag} action=route_by_inferred_class",
                                )
                            } catch (_: Throwable) {}
                            inferredMarkClass6592
                        }
                        else -> cp.assetClass
                    }
                    try {
                        PipelineHealthCollector.labelInc("CANONICAL_EXIT_MARK_REFRESH_QUEUED_6513")
                        ForensicLogger.lifecycle("CANONICAL_EXIT_MARK_REFRESH_QUEUED_6513", "positionId=${cp.positionId} mint=${cp.mint.take(10)} assetClass=${effectiveMarkClass6592.tag} entryPrice=${ts.position.entryPrice} mark=${ts.lastPrice} markAgeMs=$markAgeMs6651 provenanceFresh=$provenanceFresh6651 action=async_refresh_no_silent_eval")
                    } catch (_: Throwable) {}
                    // V5.0.7272 — a blocking provider cascade per stale position
                    // does not belong on the three-thread exit-policy pool; it
                    // starved the 1 Hz mark loop (see startSingletonRuntimeMonitors).
                    scope.launch(Dispatchers.IO + CoroutineName("exit-mark-refresh-7272")) {
                        // V5.0.6530 §CROSS_ASSET_MARK_ROUTING — route non-Solana
                        // canonical marks through PerpsMarketDataFetcher (Pyth →
                        // PriceAggregator → Yahoo fallback). SOLANA_TOKEN stays
                        // on the Birdeye / DexScreener / pump.fun cascade.
                        try {
                            val refreshed6594 = when (effectiveMarkClass6592) {
                                com.lifecyclebot.engine.truth.AssetClass.SOLANA_TOKEN -> {
                                    // V5.0.7225 — success is "a provider advanced
                                    // the mark", which is what the function
                                    // returns. The old `ts.lastPrice > 0.0` called
                                    // a positive STALE mark a success, stamped
                                    // lastSuccess, and re-armed the 30s TTL against
                                    // a refresh that had not happened. See the
                                    // note above tryFallbackPriceData for the
                                    // 7219 arithmetic. The secondary-provider
                                    // gate is the top-up threshold, not 120s, so
                                    // the 7204 trigger actually reaches a door.
                                    val advanced7225 = refreshExitMarkFromVenue7948(cp.mint, ts) || tryFallbackPriceData(
                                        cp.mint, ts,
                                        secondaryStaleAfterMs7225 = MarkRefreshDedupTtl6594.TTL_SUCCESS_MS,
                                    )
                                    try {
                                        if (advanced7225) {
                                            PipelineHealthCollector.labelInc("EXIT_MARK_REFRESH_ADVANCED_7225")
                                        } else if (ts.lastPrice > 0.0) {
                                            // Exactly the case the old line
                                            // miscounted as success. This should
                                            // fall toward zero as the doors open.
                                            PipelineHealthCollector.labelInc("EXIT_MARK_REFRESH_FALSE_SUCCESS_AVOIDED_7225")
                                        } else {
                                            PipelineHealthCollector.labelInc("EXIT_MARK_REFRESH_NO_PROVIDER_7225")
                                        }
                                    } catch (_: Throwable) {}
                                    advanced7225
                                }
                                com.lifecyclebot.engine.truth.AssetClass.UNKNOWN -> {
                                    // V5.0.6592 — refuse to guess a provider for
                                    // an unclassified position; surface the gap
                                    // and skip the network call.
                                    try {
                                        PipelineHealthCollector.labelInc("MARK_REFRESH_SKIPPED_UNKNOWN_CLASS_6592")
                                    } catch (_: Throwable) {}
                                    false
                                }
                                else -> com.lifecyclebot.engine.truth.CrossAssetMarkRouter6530.refreshMark(
                                    effectiveMarkClass6592, cp.symbol, ts,
                                )
                            }
                            if (refreshed6594) {
                                exitMarkRefreshLastSuccessMs6594[cp.mint] = System.currentTimeMillis()
                            }
                        } finally { exitMarkRefreshPending6513.remove(cp.mint) }
                    }
                }
            }
            ts
        }
        try {
            com.lifecyclebot.engine.ForensicLogger.lifecycle("CANONICAL_EXIT_FEED_6512", "canonicalOpen=${canonical.size} exitVisible=${out.size} projected=$projected cacheHydrated=$cacheHydrated missingTokenState=$missingState missingMark=$missingMark")
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_EXIT_POSITION_SEEN_6512|N=${canonical.size}")
            if (missingState > 0) com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_EXIT_TOKEN_STATE_MISSING_6512|N=$missingState")
            if (missingMark > 0) com.lifecyclebot.engine.PipelineHealthCollector.labelInc("CANONICAL_EXIT_MARK_MISSING_6512|N=$missingMark")
        } catch (_: Throwable) {}
        return out
    }

