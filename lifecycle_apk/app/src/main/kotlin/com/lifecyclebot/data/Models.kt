package com.lifecyclebot.data

import java.math.BigInteger

data class Candle(
    val ts: Long,
    val priceUsd: Double,
    val marketCap: Double,
    val volumeH1: Double,
    val volume24h: Double,
    val buysH1: Int = 0,
    val sellsH1: Int = 0,
    val buys24h: Int = 0,
    val sells24h: Int = 0,
    val holderCount: Int = 0,     // token holder count at this snapshot
    // OHLC fields — used for wick detection and spike top analysis
    // If not populated by data source, high/low default to priceUsd (flat candle)
    val highUsd: Double = 0.0,    // candle high price
    val lowUsd: Double = 0.0,     // candle low price
    val openUsd: Double = 0.0,    // candle open price
    // V5.0.7389 — marks tick-appended/fabricated candles (no real OHLCV volume) so pattern classifiers can ignore them.
    val synthetic: Boolean = false,
    // Actual kline duration and USD volume for THIS interval. Rolling market snapshots leave these unobserved.
    val intervalMs8521: Long = 0L,
    val periodVolumeUsd8521: Double? = null,
) {
    /** V5.0.9727 — where this one bar came from (CandleCoverage8284.Tag8284). Outside the constructor: not copied, not compared. */
    @Volatile @Transient @JvmField internal var provenance9727: Any? = null

    val buyRatio: Double get() {
        val t = buysH1 + sellsH1
        if (t == 0) {
            val t2 = buys24h + sells24h
            return if (t2 == 0) 0.5 else buys24h.toDouble() / t2
        }
        return buysH1.toDouble() / t
    }
    val vol: Double get() = periodVolumeUsd8521?.takeIf { it.isFinite() && it >= 0.0 }
        ?: if (volumeH1 > 0) volumeH1 else volume24h
    // CRITICAL FIX: ref should return PRICE, not market cap! 
    // Market cap was causing astronomical P&L calculations (+98 billion %)
    val ref: Double get() = priceUsd  // Always return actual price

    // Upper wick ratio: (high - close) / (high - low)
    // > 0.4 = long upper wick = buyers rejected at this level = spike top signal
    val upperWickRatio: Double get() {
        val h = if (highUsd > 0) highUsd else priceUsd
        val l = if (lowUsd  > 0) lowUsd  else priceUsd
        val c = priceUsd
        val range = h - l
        return if (range > 0) (h - c) / range else 0.0
    }

    // True if this candle printed a long upper wick (spike rejection)
    val hasUpperWick: Boolean get() = upperWickRatio > 0.40
}

data class Position(
    val qtyToken: Double = 0.0,
    val entryPrice: Double = 0.0,      // average entry price across all adds
    val entryTime: Long = 0L,
    val costSol: Double = 0.0,         // total SOL invested including top-ups
    var highestPrice: Double = 0.0,
    var lowestPrice: Double = 0.0,     // Track lowest price since entry for Exit AI
    var peakGainPct: Double = 0.0,     // Track highest % gain for trailing stop
    val entryPhase: String = "",
    val entryScore: Double = 0.0,
    val entryLiquidityUsd: Double = 0.0,  // liquidity at entry for collapse detection
    val entryMcap: Double = 0.0,          // V4.20: market cap at entry for graduation detection
    // ═══════════════════════════════════════════════════════════════════
    // V5.9.744 — POOL/SOURCE PRICING CONTEXT (operator-mandated surgical fix)
    // ═══════════════════════════════════════════════════════════════════
    // At buy-time, snapshot exactly WHERE the price came from so the sell
    // path can resolve the SAME pool. This eliminates the phantom-PnL bug
    // where entry was stamped against Pump.Fun BC synthetic price
    // (mcap/1B) and exit was measured against a real DexScreener pool
    // quote — same mint, completely incompatible per-token price bases.
    // No blocks/limits/rejects in the resolver — we just rescale entry-
    // Price ONCE at the moment of source switch using the candle that
    // first arrived on the new source as the rebase pivot.
    val entryPriceSource: String = "",    // DEXSCREENER_WS / PUMP_FUN_BC / BIRDEYE / etc.
    val entryPoolAddress: String = "",    // Raydium/Bonk/PumpFun/Meteora pool id at entry
    val entryDex: String = "",            // RAYDIUM / BONK / PUMP_FUN / METEORA / ORCA / UNKNOWN
    val entrySupplyAssumed: Double = 0.0, // supply used for synthetic price (1B for PumpFun BC); 0 if real on-chain quote
    var priceBasisRescaled: Boolean = false,  // true after one-time rebase fires
    var priceBasisRescaleFactor: Double = 1.0, // multiplicative factor applied to entryPrice/highestPrice
    // ═══════════════════════════════════════════════════════════════════
    // V5.0.6052 — ROUTE-LOCK DOCTRINE
    // Operator mandate: "the tokens are meant to come in a leave via the
    // same route!!! the whole route unknown is bullshit!!!"
    // At buy finality, entryPriceSource is stamped. From that point on,
    // ONLY ticks whose ts.lastPriceSource matches entryPriceSource are
    // treated as authoritative for exit-critical decisions (SL/TP/PnL).
    // Off-route ticks are advisory-only. lastRoutePrice caches the most
    // recent on-route tick so cross-source contamination (ANSEM: entered
    // via DEXSCREENER_PAIR_POLL, ticked via a crashed alt-source at
    // -82%) cannot fire a phantom stop-loss.
    // ═══════════════════════════════════════════════════════════════════
    var lastRoutePrice: Double = 0.0,        // last on-route price tick
    var lastRoutePriceTs: Long = 0L,         // wallclock of last on-route tick
    var routeLockRejects: Long = 0L,         // # of off-route reads filtered
    // V5.0.6895 — count of cross-basis marks refused on a PAPER position.
    // Route-lock above is live-only and the V5.9.744 rebase is gated on a
    // blank positionId (V5.0.6636), which every canonical position fails —
    // so paper had no basis protection and booked a +15,532% partial on a
    // bonding-curve-vs-AMM mismatch. See Executor.getActualPrice §6895.
    var crossBasisRefusals6895: Long = 0L,
    // V5.0.6907 — wallclock of the MOST RECENT cross-basis mark refusal.
    // The counter above proves a refusal happened at some point in the
    // position's life; it cannot say whether the mark is incomparable RIGHT
    // NOW. Every display and learning surface needs the latter, because a
    // position whose basis later becomes comparable again must recover rather
    // than stay condemned forever. Stamped only by Executor.getActualPrice
    // §6895 — the one site that makes the decision — and read by
    // OpenPnlSanity so no surface re-derives the answer with its own band.
    var markRefusedAtMs6907: Long = 0L,
    // V5.0.7017 — wallclock of the FIRST refusal in the current unpriceable
    // run, cleared the instant the basis becomes comparable again.
    //
    // 6907 above stamps the MOST RECENT refusal, which is what "is this mark
    // incomparable right now" needs. It cannot answer "how long has this
    // position been unpriceable", because it is overwritten on every tick —
    // and that is the question the exit path has to ask. The operator's
    // 5.0.7012 snapshot shows why: positions carrying refusals=641 and
    // refusals=101, continuously unpriceable for the whole session, were
    // served entryPrice as their mark and so evaluated at exactly 0.00% P&L
    // forever. 195,694 exit evaluations, zero stops, zero take-profits, zero
    // trails. Unpriceable is not flat, and only a first-refusal timestamp can
    // tell the two apart.
    var markRefusedSinceMs7017: Long = 0L,
    // V5.0.7017 — entry market cap recovered from an on-basis tick.
    //
    // Reconciling a cross-source mark onto this position's entry basis needs
    // the entry's market cap, and Position already carries two `val` fields for
    // it (entryMcap, entryMcapUsd) that some open paths populate and others
    // leave at 0.0. A position that opened without one could never be
    // reconciled, which is the one remaining way to be permanently unpriceable.
    //
    // This closes it. Whenever a tick arrives on the SAME source as the entry,
    // its price and market cap are by definition on the entry's basis, so
    // supply falls out as (mcap / price) and the entry's market cap is exactly
    // entryPrice x supply. Written once, from the one site that already knows
    // the tick is on-basis, and never overwritten.
    var entryMcapBackfilled7017: Double = 0.0,
    // V5.0.6904 — two-strike confirmation for the catastrophic backstop. Armed
    // when price alone says catastrophe but no supporting metric agrees; the
    // next management pass then treats the breach as confirmed. Cleared the
    // instant the position stops breaching, so a recovered dip never carries a
    // stale strike. Same device V5.9.1564 uses for TICK_HARD_FLOOR.
    var catastropheStrike6904: Boolean = false,
    // V5.9.1564 — two-strike state for tick-time HARD_FLOOR (prevents single-tick
    // basis-switch phantom reads from cutting real winners). Set true when a tick
    // sees pnl <= TICK_HARD_FLOOR_PCT for the FIRST time; the next tick (if also
    // below the floor) triggers the actual exit. Reset to false the instant a
    // tick reads above the floor — so legitimate drops still fire within ~2s.
    var lastTickFloorBreach: Boolean = false,
    // ═══════════════════════════════════════════════════════════════════
    // V5.6.8 FIX: Track if position was opened in PAPER or LIVE mode
    // This is CRITICAL - if user switches modes, we must sell in the mode
    // the position was OPENED in (can't paper-sell a live position!)
    // ═══════════════════════════════════════════════════════════════════
    val isPaperPosition: Boolean = true,  // True = paper trade, False = real on-chain trade
    // ═══════════════════════════════════════════════════════════════════
    // TRADING MODE TRACKING - Which mode was this position opened in?
    // Now MUTABLE for dynamic mode switching by HoldingLogicLayer
    // ═══════════════════════════════════════════════════════════════════
    var tradingMode: String = "STANDARD",  // ExtendedMode name (e.g., "MOONSHOT", "PUMP_SNIPER")
    var tradingModeEmoji: String = "📈",   // Emoji for display
    // V5.0.4193 — compact applied policy snapshot captured at entry.
    // This is the contract that proves which lane/style/source/sizing tools actually
    // reached capital, instead of merely being available in reports.
    var entryPolicySnapshot: String = "",
    val positionId: String = "",          // V5.0.6512 canonical position/decision lineage
    var lastManagementSwitchAtMs8384: Long = 0L,
    var modeHistory: String = "",           // Track mode switches: "PUMP_SNIPER>MOMENTUM_SWING"
    // ═══════════════════════════════════════════════════════════════════
    // TREASURY MODE - Quick scalp exits
    // ═══════════════════════════════════════════════════════════════════
    var treasuryTakeProfit: Double = 0.0,  // Target profit % for treasury scalps
    var treasuryStopLoss: Double = 0.0,    // Stop loss % for treasury scalps
    var treasuryEntryPrice: Double = 0.0,  // V5.9.200: Raw entry price before slippage, for accurate TP calc
    var isTreasuryPosition: Boolean = false, // True if this is a treasury mode position
    // ═══════════════════════════════════════════════════════════════════
    // BLUE CHIP MODE - Quality plays on >$1M mcap tokens
    // ═══════════════════════════════════════════════════════════════════
    var blueChipTakeProfit: Double = 0.0,  // Target profit % for blue chip trades
    var blueChipStopLoss: Double = 0.0,    // Stop loss % for blue chip trades
    var isBlueChipPosition: Boolean = false, // True if this is a blue chip position
    // ═══════════════════════════════════════════════════════════════════
    // SHITCOIN MODE - Degen plays on micro-cap memecoins <$500K mcap
    // ═══════════════════════════════════════════════════════════════════
    var shitCoinTakeProfit: Double = 0.0,  // Target profit % for shitcoin trades
    var shitCoinStopLoss: Double = 0.0,    // Stop loss % for shitcoin trades
    var isShitCoinPosition: Boolean = false, // True if this is a shitcoin position
    // V5.0.4124 — STYLE-AWARE TP. AgenticStyleRouter computes a tuned tpMult
    // (e.g. DIAMOND_HANDS_RUNNER = 2.80x) at entry time. Without persisting
    // the final TP to the position, the exit path falls back to the generic
    // fluid TP (15-20%), cutting runners that should run to 50-100%+.
    var entryTakeProfitPct: Double = 0.0,
    // V5.0.7149 — THE PREDICTED TARGET THE BOT ALREADY MAKES AND THEN FORGETS.
    //
    // LiveStylePivotRouter computes both of these per candidate, before the
    // buy, at Executor:18099 — and they were emitted into a log line and
    // discarded. They were still in scope at position construction.
    //
    // entryRequiredEdgePct is the trade's own round-trip cost floor:
    // buy slippage + liquidity-aware expected sell slippage + size-aware
    // priority fee + 1% platform + spread + MEV buffer + lane giveback +
    // lane min-profit buffer (LiveBreakEvenGuard:90-129). It is the real
    // answer to "below what gain is exiting this specific position pointless",
    // which the exit path had been answering with a lane-wide constant.
    //
    // entryExpectedEdgePct is the predicted upside for the same candidate
    // (LiveBreakEvenGuard:29-72, 0..180), kept alongside so the exit path and
    // the learners can compare what was forecast against what was realised.
    //
    // 0.0 means "not forecast" — paper positions and restored rows — and every
    // consumer must treat that as unknown and fall back, never as a target
    // of zero.
    var entryRequiredEdgePct: Double = 0.0,
    var entryExpectedEdgePct: Double = 0.0,
    // Top-up tracking
    val topUpCount: Int = 0,
    val topUpCostSol: Double = 0.0,
    val lastTopUpTime: Long = 0L,
    val lastTopUpPrice: Double = 0.0,
    val partialSoldPct: Double = 0.0,
    val isLongHold: Boolean = false,   // promoted to conviction long-hold mode
    // Graduated building
    val buildPhase: Int = 0,           // 0=none, 1=initial, 2=confirm, 3=full
    val targetBuildSol: Double = 0.0,
    // ═══════════════════════════════════════════════════════════════════
    // PROFIT LOCK SYSTEM - Secure capital, then let house money ride
    // ═══════════════════════════════════════════════════════════════════
    val capitalRecovered: Boolean = false,      // At 2x: sold enough to recover initial investment
    val capitalRecoveredSol: Double = 0.0,      // How much SOL we recovered
    val profitLocked: Boolean = false,          // At 5x: locked 50% of remaining profits
    val profitLockedSol: Double = 0.0,          // How much profit we locked
    val isHouseMoney: Boolean = false,          // True after capital recovered - remainder is "free"
    val lockedProfitFloor: Double = 0.0,        // Minimum value we've secured (won't trail below this)
    // ═══════════════════════════════════════════════════════════════════
    // V5.9.15: PHANTOM GUARD — true while we're still verifying tokens arrived on-chain
    // UI + persistence + exit loops skip positions in this state.
    // ═══════════════════════════════════════════════════════════════════
    val pendingVerify: Boolean = false,
    // V5.9.118: Regression guard — set to true the first time the
    // profit-floor-regression WARN has been logged for this position so
    // we don't spam the log. Intentionally var/transient — not persisted.
    var profitFloorRegressionLogged: Boolean = false,
    // V5.9.996 Position.copyWallet was superseded by V5.0.9311 immutable EntryStrategySnapshot6450
    // evidence. Its unused transient duplicate is removed; canonical whole-position finality owns attribution.
    // V5.0.7247 — display ownership stamped by the canonical UI projection.
    // Blank means a legacy/native MemeTrader row. Cross-asset rows carry their
    // explicit canonical class so the Solana dashboard cannot render them.
    val canonicalAssetClassTag: String = "",
    // V5.0.9508 — exact canonical protective projection has proved positive remaining
    // quantity. A fractional funded remainder is managed even after a partial sell;
    // wallet, route and finality checks still decide whether it can execute a sale.
    // Default absent keeps unrelated legacy dust under its existing heuristic.
    val canonicalProtectiveLot9508: CanonicalProtectiveLot9508? = null,
    // V5.0.9465 — optional immutable comparison proof; only ratchetPeak8080 writes it. Existing checkpoints persist
    // it without any additional mark-loop I/O. Position.copy keeps the record; exact-lot validation rejects a re-entry.
    @Volatile var profitWitness9465: PositionProfitWitness9465? = null,
    @Volatile var slidingLock9565: PositionSlidingLock9565? = null,
) {
    // V5.9.290: isOpen — tokens exist AND not in the short verify window.
    // V5.9.315: REMOVED 120s auto-promote. Previously, if pendingVerify stayed
    // true past 120s (RPC failure or tx-indexing lag during verify coroutine),
    // isOpen would silently return true with the EXPECTED qtyToken from buy
    // submission — even though no tokens may have landed on-chain. This was
    // the GHOST POSITION root cause: bot tried to manage/sell tokens that
    // didn't exist, jamming the live meme trader. Now pendingVerify is the
    // single source of truth: only false when the verify coroutine OR the
    // BotService watchdog has confirmed real on-chain state.
    val isOpen get(): Boolean {
        // V5.0.4155 — terminal SPL dust: a literal one-token remnant is not a tradable
        // position. Treat qty<=1 as closed/dust so status/open-slot/exit loops do not
        // keep managing wallet crumbs forever.
        //
        // V5.0.7195 §DUST_IS_WHAT_IS_LEFT_AFTER_SELLING, NOT A SMALL NUMBER.
        //
        // 4155's rule is correct for the asset it was written for. A pump.fun
        // memecoin is held in units of 1e8-1e9, so one token really is a crumb.
        // It is catastrophic for anything priced per unit, and this app now
        // trades those: on the 5.0.7193 device run, every CRYPTO_SPOT position
        // opened through CROSS_ASSET_CANONICAL_OPEN_6659 with
        //
        //     lane=CRYPTO_SPOT entry=137.90625 cost=1.1653 qty=1.000
        //     lane=CRYPTO_SPOT entry=0.43080000 cost=1.3628 qty=1.000
        //     lane=CYCLIC      entry=1520.5348 cost=0.1108 qty=0.008061
        //
        // `qty=1.000` fails `<= 1.0`, so a position holding 1.0-1.4 SOL was
        // structurally invisible. Note the CRYPTO_SPOT numbers do not reconcile
        // as quantity x price either — 1.000 x 0.4308 is $0.43 against 1.3628
        // SOL of cost — because qtyToken there is a SENTINEL, not a token count.
        // No economic test on it can be trusted, so this does not use one.
        //
        // WHAT IT COST: MARK_QUOTE_7060_UNAVAILABLE_POSITION_NOT_OPEN fired
        // 8,605 times. The mark path asks isOpen, the dust rule says closed, no
        // mark is produced, and the risk clock then counts a missing mark
        // (RISK_CLOCK_BLOCKED_7001_MARK_STALE=67,815) and can never latch a
        // stop. Which is why every CRYPTO_SPOT sell in that run was
        // ADAPTIVE_HOLD_MAX_6663 — a timeout at pnl=0.00%. Those positions
        // could not take a price-based exit at all, so their capital never came
        // back, and cash sat at 0.0087 SOL against 17.66 SOL of open value.
        //
        // THE DISCRIMINATOR IS PROVABLE, NOT A THRESHOLD. qtyToken only
        // decreases when quantity is SOLD — a rug moves price, not quantity, so
        // a collapsed memecoin still holds its billion tokens. Therefore
        // `qtyToken <= 1.0` with nothing sold CANNOT be a post-sale remnant. It
        // is either a per-unit position or a sentinel. Dust is what is left
        // after selling, so require that something was actually sold.
        //
        // Strictly additive: for qtyToken > 1.0 the first term is false and
        // behaviour is identical, and for qtyToken <= 1.0 this can only return
        // open where 4155 returned closed. No position that was visible becomes
        // invisible. It also narrows FORENSIC_POSITION_SET_DIVERGENCE_6912,
        // because CanonicalPositionAuthority6441 already counts these 36 as
        // active — it was only this runtime projection that disagreed.
        //
        // V5.0.7197 §I_REASONED_ABOUT_DUST_AND_FORGOT_EMPTY.
        //
        // 7195 shipped exactly one line — `if (qtyToken <= 1.0 &&
        // partialSoldPct > 1.0) return false` — and it took the whole Solana
        // pipeline down. A default Position() is qtyToken=0.0 with
        // partialSoldPct=0.0: the first term is true, the SECOND IS FALSE, so
        // it fell through to `return true`. Every watchlist row that had never
        // held anything began reporting itself OPEN.
        //
        // Every lane gate in BotService reads
        //     !ts.position.isOpen && shouldRunBuyLaneForCycle(...)
        // so `!isOpen` was false for every candidate and not one lane ran.
        // Measured on 5.0.7196: V3=0 (was 14,874), LANE_EVAL=21 all CRYPTO_ALT
        // (was 10,586), BG_FDG=0 with lastAgeMs=Long.MAX_VALUE meaning FDG
        // never fired once, and all twelve specialists at ownerSelected=0
        // buyIntent=0 fdgN=0. RUNTIME_OPEN_REJECTED_INVARIANT_6636 also
        // flipped from |STRUCTURAL_NOT_OPEN=19,971 to |QUARANTINED=27,116,
        // because thousands of empty rows were suddenly admitted as open and
        // then failed the quantity invariant.
        //
        // The emptiness test has to come FIRST and independently. No quantity
        // is not open, whatever else is true — that is what 4155's `<= 1.0`
        // was silently also doing, and splitting the rule split that away.
        // hasTokens below already guarded this with `qtyToken > 0.0`; isOpen
        // did not, and I did not check the empty case because I was reasoning
        // about the dust case.
        if (!qtyToken.isFinite() || qtyToken <= 0.0) return false
        if (canonicalProtectiveLot9508?.matches(positionId, isPaperPosition) == true) return true
        if (qtyToken <= 1.0 && partialSoldPct > 1.0) return false
        // V5.0.3760 — confirmed live buys must be visible/sell-managed while
        // wallet token indexing catches up. pendingVerify means qty authority is
        // ESTIMATED_PENDING_WALLET_PROOF, not invisible. Ghost protection now
        // lives in HostWalletTokenTracker / BalanceProofPoller finality, not by
        // hiding a confirmed buy from open/sell loops.
        return true
    }
    // True when tokens exist on-chain regardless of verify state — used for
    // fee accounting and capital exposure calculations.
    // V5.0.7195 — same correction, same reason. A 1.3628 SOL CRYPTO_SPOT
    // position has tokens and has exposure; reporting otherwise understated
    // capital at risk on exactly the positions holding the most of it.
    val hasTokens get() = qtyToken.isFinite() && qtyToken > 0.0 &&
        (canonicalProtectiveLot9508?.matches(positionId, isPaperPosition) == true || qtyToken > 1.0 || partialSoldPct <= 1.0)
    val initialCostSol get() = costSol - topUpCostSol  // original entry size
    val avgEntryCost get() = if (qtyToken > 0) costSol else 0.0
    val isFullyBuilt get() = buildPhase >= 3 || targetBuildSol <= 0 || costSol >= targetBuildSol * 0.95
    // After capital is recovered, we're playing with house money
    val effectiveRisk get() = if (isHouseMoney) 0.0 else costSol
}

data class Trade(
    val side: String,          // BUY | SELL
    val mode: String,          // paper | live
    val sol: Double,
    val price: Double,
    val ts: Long,
    val reason: String = "",
    val pnlSol: Double = 0.0,
    var pnlPct: Double = 0.0,  // V5.0.6373d — var so recordTrade can overwrite phantom pnl% against wallet-truth
    val score: Double = 0.0,
    val sig: String = "",
    val feeSol: Double = 0.0,         // estimated network + protocol fees
    val netPnlSol: Double = 0.0,      // pnlSol minus fees
    val quoteDivergencePct: Double = 0.0, // how much price moved between quote checks
    val isCopyTrade: Boolean = false,
    val copyWallet: String = "",
    val tradingMode: String = "STANDARD",    // ExtendedMode name
    val tradingModeEmoji: String = "📈",     // Emoji for display
    val mint: String = "",                    // Token mint address
    // V5.0.3797 — execution proof state for mixed live/paper reports:
    // PAPER_SIMULATED, LIVE_BROADCAST, LIVE_SIG_CONFIRMED,
    // LIVE_BALANCE_CONFIRMED, LIVE_FINALIZED.
    val proofState: String = "",
    // V5.0.3806 — canonical journal lifecycle linkage. Optional for legacy
    // rows, mandatory for new rows stamped through Executor.recordTrade().
    // positionId links BUY + PARTIAL_SELL + terminal SELL into one lifecycle.
    val positionId: String = "",
    val entryTsMs: Long = 0L,
    val entryPriceSnapshot: Double = 0.0,
    val entryMcapUsd: Double = 0.0,
    val entryQtyToken: Double = 0.0,
    val entryCostSol: Double = 0.0,
    val entryDecimals: Int = 0,
    val soldQtyToken: Double = 0.0,
    val remainingQtyToken: Double = 0.0,
    // V5.0.6520 — canonical accounting/finality quantity. UI Doubles above are presentation only.
    val entryRawQty: BigInteger = BigInteger.ZERO,
    val canonicalConsumedRaw: BigInteger = BigInteger.ZERO,
    val remainingRawQty: BigInteger = BigInteger.ZERO,
    val tokenDecimals: Int = -1,
    val entryPriceSource: String = "",
    val entryPoolAddress: String = "",
    // V5.0.6510 canonical paper-partial receipt fields.
    val operationId: String = "",
    val partialSequence: Long = 0L,
    val preQtyToken: Double = 0.0,
    val postQtyToken: Double = 0.0,
    val preCostSol: Double = 0.0,
    val soldCostBasisSol: Double = 0.0,
    val postCostSol: Double = 0.0,
    val grossProceedsSol: Double = 0.0,
    // V5.0.6641 — immutable economic identity shared by position, ledger,
    // fill-lot and journal writers.  Never derive transaction identity from
    // floating-point proceeds/basis/fee values.
    val economicEventId: String = "",
    // V5.0.8237 — the instruction that actually triggered the sell (runner lock, profit ladder, stop …), kept apart from
    // the retrospective outcome label the sanitizer writes into [reason]. Blank = reason was never rewritten.
    val originalExitReason: String = "",
)

data class StrategyMeta(
    val move3Pct: Double = 0.0,
    val move8Pct: Double = 0.0,
    val rangePct: Double = 0.0,
    val posInRange: Double = 50.0,
    val lowerHighs: Boolean = false,
    val breakdown: Boolean = false,
    val ema8: Double = 0.0,
    val volScore: Double = 50.0,
    val pressScore: Double = 50.0,
    val momScore: Double = 50.0,
    val exhaustion: Boolean = false,
    val curveStage: String = "",
    val curveProgress: Double = 0.0,
    val whaleSummary: String = "",
    val velocityScore: Double = 0.0,
    val emafanAlignment: String = "FLAT",  // BULL_FAN | BULL_FLAT | FLAT | BEAR_FLAT | BEAR_FAN
    val spikeDetected: Boolean = false,    // spike top forming this tick
    val protectMode: Boolean = false,      // gain > 500% — tightest trail
    val topUpReady: Boolean = false,       // strategy says conditions met to add
    val chartPattern: String = "",         // Detected chart pattern (BULL_FLAG, etc)
    val chartPatternConf: Double = 0.0,    // Pattern confidence 0-100
    val holderConcentration: Double = 0.0, // Top holder % 
    val setupQuality: String = "C",        // A+ / B / C - for position sizing
    val avgAtr: Double = 5.0,              // Average True Range for volatility
    val rsi: Double = 50.0,                // RSI value for Entry/Exit AI
)

data class StrategyResult(
    val phase: String,
    val signal: String,
    val entryScore: Double,
    val exitScore: Double,
    val meta: StrategyMeta,
)


/**
 * V5.0.4012 — canonical discovery TokenMap.
 *
 * This is the authoritative identity + route hydration record produced at token
 * discovery and consumed by intake, safety, V3/FDG, and executor. Missing pair /
 * route / provider data is represented as PENDING, never as fake zero-liquidity.
 */
data class CanonicalTokenMap(
    var canonicalTargetMint: String = "",
    var symbol: String = "",
    var name: String = "",
    var sourceScanner: String = "",
    var pairAddress: String = "",
    var poolAddress: String = "",
    var baseMint: String = "",
    var quoteMint: String = "",
    var targetSide: String = "UNKNOWN", // BASE | QUOTE | UNKNOWN
    var baseIsSystemQuote: Boolean = false,
    var quoteIsSystemQuote: Boolean = false,
    var dexId: String = "UNKNOWN",
    var venue: String = "UNKNOWN",
    var pumpFunBondingCurveAddress: String = "",
    var pumpFunBondingCurveStatus: String = "UNKNOWN",
    var pumpFunExecutable: Boolean = false,
    var migratedOrGraduated: Boolean = false,
    var jupiterQuoteOk: Boolean = false,
    var dexRouteOk: Boolean = false,
    var routeStatus: String = "LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP",
    var expectedOutAmount: Double = 0.0,
    var liquidityUsd: Double? = null,
    var liquiditySol: Double? = null,
    var virtualSolReserves: Double? = null,
    var realSolReserves: Double? = null,
    var priceUsd: Double? = null,
    // Price observation time; route/cache refreshes must never advance it.
    var priceObservedAtMs7858: Long = 0L,
    var marketCap: Double? = null,
    var fdv: Double? = null,
    var volume5mUsd: Double? = null,
    var volume1hUsd: Double? = null,
    var volume24hUsd: Double? = null,
    var poolAgeMs: Long? = null,
    var creatorOrDevWallet: String = "",
    var mintAuthority: String? = null,
    var freezeAuthority: String? = null,
    var token2022: Boolean = false,
    var decimals: Int? = null,
    var topHolderConcentrationPct: Double? = null,
    var providerTimestamps: MutableMap<String, Long> = mutableMapOf(),
    var hydrationConfidence: Double = 0.0,
    var hydrationComplete: Boolean = false,
    var hydrationFailureReasons: MutableList<String> = mutableListOf(),
    var providerAttempts: Int = 0,
    var buyAttemptId: String = "",
    var updatedAtMs: Long = 0L,
)

data class TokenState(
    val mint: String,
    val symbol: String = "",
    val name: String = "",
    val pairAddress: String = "",
    val pairUrl: String = "",
    var logoUrl: String = "",  // Token logo URL (from DexScreener)
    // strategy
    var phase: String = "idle",
    var signal: String = "WAIT",
    var entryScore: Double = 0.0,
    var exitScore: Double = 0.0,
    var meta: StrategyMeta = StrategyMeta(),
    // price
    var source: String = "",              // how this token was discovered (PUMP_FUN_NEW etc)
    var addedToWatchlistAt: Long = System.currentTimeMillis(),  // when token was added to watchlist
    var candleTimeframeMinutes: Int = 1,  // timeframe of history[] candles (1=1M, 60=1H, 240=4H, 1440=1D)
    var lastPrice: Double = 0.0,
    var lastPriceUpdate: Long = 0L,    // V5.9.362 — wallclock of most recent lastPrice mutation; used to detect stale-feed positions stuck at 0% PnL
    // V5.9.744 — pricing source tracking. Every ts.lastPrice = X write
    // stamps a tag here (DEXSCREENER_WS / DEXSCREENER_POLL / PUMP_FUN_BC /
    // PUMP_PORTAL_WS / BIRDEYE / PAIR_FALLBACK / etc). getActualPrice uses
    // this to detect mid-position pricing source switches (the BC→Raydium
    // graduation jump) and rescale entryPrice instead of returning a price
    // measured against a different supply assumption. This was the root
    // cause of phantom +3960% / -73% prints — Pump.Fun BC priced tokens
    // at mcap/1B then DexScreener overwrote with a real pool price on a
    // different basis, and the position's stored entryPrice was already
    // baked against the old basis.
    var lastPriceSource: String = "",  // pricing source of most recent ts.lastPrice write
    var lastPricePoolAddr: String = "",  // pool address backing the current quote (Raydium/Bonk/PumpFun pool id)
    var lastPriceDex: String = "",       // DEX label (RAYDIUM/BONK/PUMP_FUN/METEORA/ORCA/UNKNOWN)
    // V5.9.953 — WS_TICK_FILTER recovery counter. When the filter rejects a
    // tick because the prev→new jump exceeds 100x or drops below 0.01x, we
    // bump this. After N consecutive rejects at the same anchor, the anchor
    // itself is the glitch (basis-switch, stale BC quote, etc.) and we must
    // accept the new tick as truth. For LIVE downward crash rejects, BotService
    // does not treat the reject as safe/normal; it routes an emergency sell
    // proof attempt while still refusing to settle from UI price alone.
    var wsTickRejectStreak: Int = 0,
    var lastMcap: Double = 0.0,
    var lastLiquidityUsd: Double = 0.0,    // USD liquidity from Dexscreener — key for exit risk
    var lastFdv: Double = 0.0,             // fully diluted valuation
    var holderGrowthRate: Double = 0.0,    // % change in holders over last N candles (positive = growing)
    var peakHolderCount: Int = 0,          // highest holder count ever seen for this token
    // V5.9.1453 — separate "holder data pending" from "confirmed zero holders".
    // Set to true the FIRST time a holder-count API call returns successfully
    // (even if the count is 0). Until then, peakHolderCount=0 should NOT be
    // treated as a rug signal — it's just data that hasn't loaded yet.
    var holderDataResolved: Boolean = false,
    // history — 1m candles (primary strategy timeframe)
    val history: ArrayDeque<Candle> = ArrayDeque(300),
    // Independent observed chart histories. Higher timeframes never replace the primary one-minute tape.
    val history5m: ArrayDeque<Candle> = ArrayDeque(100),   // 5m candles
    val history15m: ArrayDeque<Candle> = ArrayDeque(60),   // 15m candles
    val history1h: ArrayDeque<Candle> = ArrayDeque(96),
    val history4h: ArrayDeque<Candle> = ArrayDeque(72),
    var position: Position = Position(),
    val trades: MutableList<Trade> = mutableListOf(),
    var lastError: String = "",
    var lastExitTs: Long = 0L,
    var lastExitPrice: Double = 0.0,   // price at last exit — used for smart re-entry
    var lastExitPnlPct: Double = 0.0,  // P&L % at last exit — drives post-win re-entry boost
    var lastExitWasWin: Boolean = false,
    var recentEntryTimes: MutableList<Long> = mutableListOf(), // cross-token correlation
    var sentiment: com.lifecyclebot.data.SentimentResult = com.lifecyclebot.data.SentimentResult(),
    var lastSentimentRefresh: Long = 0L,
    var safety: com.lifecyclebot.engine.SafetyReport = com.lifecyclebot.engine.SafetyReport(),
    var lastSafetyCheck: Long = 0L,
    // V3 scoring cache for Treasury Mode
    var lastV3Score: Int? = null,
    var lastV3Confidence: Int? = null,
    var lastBuyPressurePct: Double = 50.0,  // Buy pressure percentage
    // V5.9.827 — sells5m / priceChange1h were silently dropped by DataOrchestrator's
    // WS lambda for months despite being emitted on every DexScreener tick. Surfaced
    // here so distribution detection and hourly trend bias finally have real data.
    var lastSellPressurePct: Double = 50.0,  // sells5m / txns5m * 100 — distribution sense
    var lastPriceChange5m: Double = 0.0,     // V5.0.7425 acute lifecycle direction — catches pump->fade before local history resets
    var lastPriceChange1h: Double = 0.0,     // 1h price drift % — hourly trend bias
    var topHolderPct: Double? = null,        // Top holder concentration
    var momentum: Double? = null,            // Price momentum
    var volatility: Double? = null,          // Price volatility
    // V5.9.1137 — watchlist lane/tool awareness.
    // These are AFFINITY HINTS, not vetoes. Scanner/intake marks which
    // traders/tools a token appears naturally suited for; lane election uses
    // them as a priority boost so every lane still gets learning chances.
    val laneAffinity: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>(),
    val toolAffinity: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet<String>(),
    // V5.9.618 — bridge advisory flag. Set per-pass by BotService when the
    // MemeUnifiedScorerBridge agrees an entry is good. Read by ShitCoin/Moonshot
    // evaluators as a small additive confidence bonus. Pure advisory — never blocks.
    var bridgeAdvisoryAgrees: Boolean = false,
    var tokenMap: CanonicalTokenMap = CanonicalTokenMap(),
    // V5.0.4125 — AGI style multipliers from AgenticStyleRouter.decide().
    // Set once per scan pass at BotService:16114, read by paperBuy/liveBuy
    // Position creation to set entryTakeProfitPct, and by Executor exit paths
    // to scale max-hold time. This is the bridge that connects the AGI stack's
    // style decisions (DIAMOND_HANDS_RUNNER, EXHAUSTION_QUICK_FLIP, etc.) to
    // actual exit behavior. Without this, all lanes get the same 15-20% fluid
    // TP and 120min max-hold, making the bot a flat scalper regardless of what
    // the super-AGI scoring stack decided.
    var styleTpMult: Double = 1.0,
    var styleHoldMult: Double = 1.0,
    var lastPolicySnapshot: String = "",
    // V5.0.6405 §17 — brain-consensus objections stamped by FinalDecisionGate
    // so LiveRugRiskGate6405 can see the same red flags without re-running
    // consensus evaluation. Populated post-BrainConsensusGate.evaluate.
    var lastConsensusObjections: List<String> = emptyList(),
) {
    @Volatile var decisionCharts9097: com.lifecyclebot.engine.truth.DecisionCharts9097? = null
    /** V5.0.8418 — what this mint's ACCOUNT said (supply in base units, decimals, slot, observed at); null = not yet read. */
    @Volatile var mintSupply8418: com.lifecyclebot.engine.truth.MintSupply8418.Supply8418? = null
    /**
     * V5.0.8551 — the observed facts of this mint (value, source, rank, observation time), one per migrated field. THE
     * store every brain reads (docs/DATA_MAP.md); written only through com.lifecyclebot.engine.truth.TokenFacts, which
     * mirrors each fact into its legacy field (lastLiquidityUsd, tokenMap.liquidityUsd).
     */
    val facts8551: java.util.concurrent.ConcurrentHashMap<com.lifecyclebot.engine.truth.TokenFacts.Field, com.lifecyclebot.engine.truth.TokenFacts.Fact> =
        java.util.concurrent.ConcurrentHashMap()
    /** V5.0.8084 — wall clock of the last MEASURED buy/sell pressure write (0 = never measured; 50/50 is then the default). */
    @Volatile var buyPressureObservedAtMs8084: Long = 0L
    /** V5.0.8084 — wall clock of the last measured 5m/1h price-change write (0 = the 0.0 defaults are unobserved). */
    @Volatile var priceChangeObservedAtMs8084: Long = 0L
    @Volatile var hourChangeObservedAtMs8506: Long = 0L

    init {
        if (tokenMap.canonicalTargetMint.isBlank()) {
            tokenMap.canonicalTargetMint = mint
            tokenMap.symbol = symbol
            tokenMap.name = name
            tokenMap.sourceScanner = source
            tokenMap.pairAddress = pairAddress
            tokenMap.poolAddress = lastPricePoolAddr.ifBlank { pairAddress }
            tokenMap.dexId = lastPriceDex.ifBlank { source }
            tokenMap.venue = tokenMap.dexId
            tokenMap.liquidityUsd = lastLiquidityUsd.takeIf { it > 0.0 }
            tokenMap.priceUsd = lastPrice.takeIf { it > 0.0 }
            tokenMap.priceObservedAtMs7858 = lastPriceUpdate
            tokenMap.marketCap = lastMcap.takeIf { it > 0.0 }
            tokenMap.fdv = lastFdv.takeIf { it > 0.0 }
            tokenMap.updatedAtMs = System.currentTimeMillis()
        }
    }

    // CRITICAL FIX: ref should return PRICE, not market cap!
    // Market cap was causing astronomical P&L calculations (+98 billion %)
    val ref get() = lastPrice  // Always return actual price
}

data class BotStatus(
    var running: Boolean = false,
    var walletSol: Double = 0.0,
    var paperWalletSol: Double = 0.0,   // Paper trading balance (initialized to $1000 at bot start)
    var paperWalletInitialized: Boolean = false,  // Track if we've synced with real wallet
    var paperWalletLastRefreshMs: Long = 0L,      // Timestamp of last 12-hour top-up
    val logs: ArrayDeque<String> = ArrayDeque(600),
    // V5.9.715 — Changed from mutableMapOf() (LinkedHashMap) to ConcurrentHashMap.
    // BotViewModel.pollLoop() iterates tokens.values (via openPositions getter)
    // on the UI thread while BotService mutates the map on its coroutine thread.
    // LinkedHashMap iterators throw ConcurrentModificationException on concurrent
    // structural modifications — this was the CRASH at BotStatus.getOpenPositions.
    // ConcurrentHashMap iterators are weakly consistent: they never throw CME and
    // always reflect at least the state at iterator creation time. All existing
    // synchronized(status.tokens) call-sites in BotService remain valid (they now
    // act as optional extra guards; ConcurrentHashMap's own internal locking is
    // sufficient for single-operation atomicity).
    val tokens: MutableMap<String, TokenState> = java.util.concurrent.ConcurrentHashMap(),
) {
    /** All tokens currently holding a position.
     *
     *  V5.9.739 — extended to include `pendingVerify` positions older than
     *  120s whose tokens still need on-chain confirmation. Operator (Bernard
     *  Griffin, messenger 2026-05-14 18:43) screenshot showed BULLISH /
     *  MEMEART / MTFR / NVDAx sitting in the Phantom wallet but completely
     *  invisible in the bot UI. Cause: the per-token verifier failed to
     *  confirm within its 30s window (Jupiter Ultra indexing lag), so the
     *  positions stayed `pendingVerify=true`. `position.isOpen` filters
     *  those out → operator sees nothing.
     *
     *  This list is consumed by UI rendering and PnL display. Exit /
     *  management logic continues to use `position.isOpen` directly
     *  (BotService.kt:8217 etc.), so we never trade tokens that haven't
     *  been confirmed on-chain. The visibility relaxation is purely
     *  cosmetic — but it's the difference between "the bot lost my
     *  positions" and "the bot is showing me the position and waiting
     *  for on-chain confirmation". */
    val openPositions: List<TokenState>
        get() {
            // V5.0.6496 §5 — UI SNAPSHOT AUTHORITY. Fast-path via the
            // background-refreshed immutable snapshot to keep this call
            // off Dispatchers.Main (49 ANR hints / 51s stall on 6495).
            // Fall through to the inline filter when the authority is
            // not started or the cache is stale.
            com.lifecyclebot.engine.truth.UiSnapshotAuthority6496.current()?.let { return it }
            // V5.0.7344 — isRuntimeOpenEligible6636 can only pass for a mint the
            // canonical authority holds open, so ask the ~80 canonical mints, not
            // every watchlist row (RUNTIME_OPEN_SKIPPED_NOT_A_POSITION_7155 =
            // 508,402 in 30 minutes, each a "no" that was already known).
            val canonicalOpenMints7344 = try {
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().mapTo(HashSet()) { it.mint }
            } catch (_: Throwable) { null }
            return tokens.values.filter { ts ->
                if (canonicalOpenMints7344 != null && ts.mint !in canonicalOpenMints7344) return@filter false
                val pos = ts.position
                // V5.9.1530 — UI/COUNT AUTHORITY: a CLOSED-ledger mint is never open.
                if (com.lifecyclebot.engine.PositionCloseLedger.isClosed(ts.mint)) return@filter false
                if (com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500
                        .isRuntimeOpenEligible6636(ts.mint, pos)) return@filter true
                // V5.0.3760 — no 120s invisibility window. Confirmed/pending-proof
                // live positions are already returned by pos.isOpen above.
                false
            }
        }

    /** Total SOL currently at risk across all positions */
    val totalExposureSol: Double
        get() = openPositions.sumOf { it.position.costSol }

    /** Number of open positions */
    val openPositionCount: Int
        get() = openPositions.size
    
    /** Get effective wallet balance for trading - uses paper balance in paper mode */
    fun getEffectiveBalance(isPaperMode: Boolean): Double {
        // V5.9.495g — LIVE: deduct the (capped) treasury lock from on-chain
        // balance so the locked SOL is never reinvested until wallet growth
        // pushes the lock cap up (treasury cap floats with walletSol).
        // PAPER: untouched — paper accounting handles its own treasury math.
        return if (isPaperMode) {
            paperWalletSol
        } else {
            // V5.0.7395 — live treasury SOL lives in the treasury wallet, not here.
            val locked = com.lifecyclebot.engine.TreasuryManager
                .liveTradingLockSol7395(walletSol)
            (walletSol - locked).coerceAtLeast(0.0)
        }
    }
}

/**
 * PRIORITY 2: Unified Candidate Decision
 * 
 * Single source of truth for a trade candidate's evaluation.
 * Aggregates all scoring signals from Strategy, Edge Optimizer, and Quality Gates
 * into one coherent structure that the Executor uses for final decisions.
 * 
 * This eliminates the fragmented decision logic where different modules
 * could have conflicting views on the same trade.
 */
data class CandidateDecision(
    // Core scores from LifecycleStrategy
    val entryScore: Double,
    val exitScore: Double,
    val phase: String,
    val signal: String,              // RAW signal from strategy (BUY/SELL/WAIT)
    
    // Quality assessment
    val setupQuality: String,        // A+ / B / C from strategy
    val edgeQuality: String,         // A / B / C / SKIP from EdgeOptimizer
    val finalQuality: String,        // Combined quality rating
    
    // Edge Optimizer analysis
    val edgePhase: String,           // REACCUMULATION / EXPANSION / DISTRIBUTION / DEAD / UNKNOWN
    val edgeConfidence: Double,      // 0-100 from EdgeOptimizer
    val isOptimalEntry: Boolean,     // Spike → Pullback → Reclaim pattern
    val edgeVeto: Boolean,           // Edge says SKIP → veto BUY
    
    // Final verdict
    val shouldTrade: Boolean,        // After all gates and vetoes
    val finalSignal: String,         // Effective signal (may be WAIT if vetoed)
    val blockReason: String,         // Why blocked (empty if not blocked)
    
    // Sizing hints
    val qualityPenalty: Double,      // 0.0-1.0, multiply size by this
    val aiConfidence: Double,        // For SmartSizer
    
    // Strategy metadata passthrough
    val meta: StrategyMeta,
) {
    /**
     * Quick check if this is a high-quality setup worth trading.
     * Used for logging and notifications.
     */
    val isHighQuality: Boolean
        get() = finalQuality in listOf("A+", "A", "B") && !edgeVeto
    
    /**
     * Number of red flags (low quality, unknown phase, low confidence).
     * Used for size penalty calculation.
     */
    val redFlagCount: Int
        get() {
            var count = 0
            if (setupQuality == "C") count++
            if (phase.contains("unknown", ignoreCase = true)) count++
            if (aiConfidence < 30.0) count++
            return count
        }
    
    companion object {
        /**
         * Factory method to create a BLOCKED decision.
         * Used when gates prevent any trading.
         */
        fun blocked(reason: String, meta: StrategyMeta = StrategyMeta()) = CandidateDecision(
            entryScore = 0.0,
            exitScore = 0.0,
            phase = "blocked",
            signal = "WAIT",
            setupQuality = "C",
            edgeQuality = "SKIP",
            finalQuality = "SKIP",
            edgePhase = "UNKNOWN",
            edgeConfidence = 0.0,
            isOptimalEntry = false,
            edgeVeto = true,
            shouldTrade = false,
            finalSignal = "WAIT",
            blockReason = reason,
            qualityPenalty = 0.0,
            aiConfidence = 0.0,
            meta = meta,
        )
    }
}
