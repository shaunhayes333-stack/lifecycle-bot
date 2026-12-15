package com.lifecyclebot.engine

import com.lifecyclebot.util.AppDispatchers
import android.content.Context
import com.lifecyclebot.engine.NotificationHistory
import com.lifecyclebot.engine.quant.QuantMetrics
import com.lifecyclebot.engine.quant.PortfolioAnalytics
import com.lifecyclebot.v3.scoring.FluidLearningAI
import com.lifecyclebot.v3.scoring.HoldTimeOptimizerAI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

import com.lifecyclebot.data.*
import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SolanaWallet
import com.lifecyclebot.util.pct
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import com.lifecyclebot.data.allowLiveMicroProbe
import com.lifecyclebot.data.capitalMode
import com.lifecyclebot.data.maxLiveBuySol
import com.lifecyclebot.data.maxPoolImpactPct
import com.lifecyclebot.data.maxWalletRiskPerTradePct
import com.lifecyclebot.data.minLiveBuySol


data class MintEntryMarketSnapshot(
    val priceUsd: Double,
    val marketCapUsd: Double,
    val liquidityUsd: Double,
    val poolAddress: String,
    val priceSource: String,
    val dex: String,
    val capturedAtMs: Long = System.currentTimeMillis(),
) {
    val valid: Boolean get() = priceUsd.isFinite() && priceUsd > 0.0 &&
        // V5.0.3976 — mcap is learning/report metadata, not executable basis.
        // Under Birdeye conservation / fresh-pool APIs, price+liquidity can be
        // fully executable while market cap or a concrete pool address is absent.
        // Requiring mcap>0 created a silent live-buy choke in 3976; requiring a
        // pool address resurfaced the same choke in 3982 as
        // ENTRY_MARKET_SNAPSHOT_MISSING_DEFERRED. Accounting basis needs a real
        // price + liquidity + source; pool/route id is route metadata and may be
        // filled by a mint-route sentinel until Jupiter/executor proves the swap.
        marketCapUsd.isFinite() && marketCapUsd >= 0.0 &&
        liquidityUsd.isFinite() && liquidityUsd > 0.0 &&
        priceSource.isNotBlank()

    companion object {
        /** The provider timestamp, identity and price travel together. Reading a
         * quote never refreshes it. The paper/live provenance gate still decides
         * whether this tuple may create an economic position. */
        internal fun fromCanonicalMark6735(
            mint: String,
            mark: com.lifecyclebot.engine.truth.CanonicalPriceMark6522,
            marketCapUsd: Double,
            dex: String,
            nowMs: Long = System.currentTimeMillis(),
            observedLiquidityUsd7321: Double = 0.0,
        ): MintEntryMarketSnapshot? {
            if (mark.mint != mint || mark.baseMint != mint || mark.timestampMs <= 0L ||
                nowMs - mark.timestampMs !in -5_000L..120_000L ||
                mark.purpose !in setOf(com.lifecyclebot.engine.truth.CanonicalMarkPurpose6570.EXECUTABLE_ENTRY_QUOTE,
                    com.lifecyclebot.engine.truth.CanonicalMarkPurpose6570.OBSERVATION_SCORING))
                return null
            val price = mark.priceUsd.value.toDouble()
            if (com.lifecyclebot.engine.truth.MarketDataProvenance6471.isKnownStandaloneSentinelPrice6658(price))
                return null
            return MintEntryMarketSnapshot(
                priceUsd = price,
                marketCapUsd = marketCapUsd.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                // V5.0.7321 — many fresh marks (Jupiter quote, pump curve)
                // carry no liquidity field; the snapshot then read invalid and
                // the buy deferred (ENTRY_MARKET_SNAPSHOT_MISSING_DEFERRED = 40)
                // despite a fresh executable price. Fall back to the last
                // OBSERVED pool liquidity for this mint — never an inferred one.
                liquidityUsd = mark.liquidityUsd?.toDouble()?.takeIf { it.isFinite() && it > 0.0 }
                    ?: observedLiquidityUsd7321.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                poolAddress = mark.pairId, priceSource = mark.source, dex = dex,
                capturedAtMs = mark.timestampMs,
            ).takeIf { it.valid }
        }
    }
}

// V5.0.6052 — ROUTE-LOCK DOCTRINE: max staleness for a cached on-route
// tick before we prefer entryPrice over the cache. 60s is generous enough
// to bridge Helius/Birdeye backoff windows without letting a truly-dead
// route lull us into ignoring real moves.
private const val ROUTE_LOCK_MAX_STALENESS_MS: Long = 60_000L

// V5.0.6895 — cross-source comparability band for PAPER marks.
//
// A quote arriving on a DIFFERENT source from the one the entry was stamped
// on is only comparable to that entry if the two sit on the same basis. A
// pump.fun bonding-curve entry (mcap/1B) against a post-graduation AMM quote
// differs by orders of magnitude, and operator 5.0.6892 shows what that books:
// a +15,532% partial on EaxKqb, QUALITY averaging +3170% on a 5/21 record.
//
// 10x is deliberately generous. A genuine runner on a STABLE source is never
// touched by this at any multiple — the 10x-1000x doctrine (V5.9.1358) is not
// negotiable, and this gate requires a source change before it looks at
// magnitude at all. What it catches is the discontinuous one-tick jump that
// only a basis switch produces. Anything inside the band still flows through
// untouched, so a cross-source move that is merely large stays tradeable.
private const val CROSS_BASIS_MAX_RATIO_6895: Double = 10.0
/**
 * V5.0.7271 — the paper fill's price-derived PnL clamp (+1000%), and the gain
 * above which an uncorroborated single-feed mark is refused as a paper fill.
 * One value for both so the clamp can never book what the door would refuse.
 */
private const val PAPER_GAIN_CLAMP_PCT_7271: Double = 1000.0
// V5.0.7353 — flat-position cull (see runManageOnly).
private const val FLAT_CULL_MIN_HOLD_MS_7353: Long = 20L * 60_000L
/** V5.0.7693 — how long a runner-lane position may sit with a dark price feed before a blind forced exit. */
private const val RUNNER_DARK_FEED_FORCED_EXIT_MS_7693: Long = 10L * 60_000L
/** V5.0.7693 — a runner-lane live close inside this window is logged with its trigger (see doSell). */
private const val RUNNER_EARLY_EXIT_WINDOW_MS_7693: Long = 5L * 60_000L
private const val FLAT_CULL_MAX_PEAK_PCT_7353: Double = 10.0
private const val FLAT_CULL_BAND_PCT_7353: Double = 3.0
private const val FLAT_CULL_MARK_MAX_AGE_MS_7353: Long = 120_000L  // V5.0.7392 — was 60 s; matches the 7388 cull
/**
 * V5.0.7706 — live positions get the "let it develop" window the 7695 flat-exit
 * protection gave the lane exits. 5.0.7699 closed three live MOONSHOT positions
 * as DEAD_MONEY_CULL_7388 at about -1% after 13-20 minutes (the inventory-
 * pressure halving had cut the window to 10 min), the same cut-before-it-moved
 * pattern the operator keeps reporting, under a different label. Live: no
 * pressure halving (a two-slot live book is not under paper's inventory
 * pressure), a 30-minute minimum hold, and a position that has shown +3% life
 * is not dead money.
 */
private const val LIVE_CULL_MIN_HOLD_MS_7706: Long = 30L * 60_000L
private const val LIVE_CULL_PEAK_EXEMPT_PCT_7706: Double = 3.0

// V5.0.6904 — evidence thresholds for the catastrophic backstop.
//
// CATASTROPHE_LIQ_FLOOR_USD_6904: a pool this thin cannot absorb an exit, so a
// 25% drawdown against it is a genuine liquidity event rather than a dip. Set
// to the same $5K the V5.0.4551 earlyRug block already treats as thin, so the
// two gates agree on what "thin" means instead of using different numbers.
//
// CATASTROPHE_UNAMBIGUOUS_PCT_6904: past this depth, price IS the evidence. A
// memecoin does not print -60% and recover with its pool intact, so requiring
// further confirmation there would only add latency to a real rug. This is the
// escape hatch that keeps the backstop's original protective purpose whole.
private const val CATASTROPHE_LIQ_FLOOR_USD_6904: Double = 5_000.0
private const val CATASTROPHE_UNAMBIGUOUS_PCT_6904: Double = -60.0
/** V5.0.8266 — a fresh held sell quote (net, for the actual quantity) above this refutes a -25 % catastrophe read. */
private const val CATASTROPHE_QUOTE_REFUTES_ABOVE_PCT_8266: Double = -15.0

// V5.0.6054 — REAL PRICE SOURCES for route-lock enforcement.
// Anything NOT real is treated as symbolic/recovery basis (e.g.
// LIVE_PROOF_COST_BASIS, RESTORED_LIVE_BASIS_UNKNOWN, SYNTH_COST_DIV_QTY,
// WALLET_REHYDRATE_BASIS_UNKNOWN, UNKNOWN). Symbolic sources can never
// match a live tick source, so route-lock would freeze the position
// forever. Bypass it and self-heal on the first real on-route tick.
//
// V5.0.7166 §THE ALLOW-LIST WAS WRITTEN BEFORE THE FEEDS IT HAD TO NAME.
//
// 6054 enumerated the sixteen source labels that existed in 2026-06. Since
// then the mark path was rebuilt three times and every one of its labels is
// absent from that list:
//
//   BotService:10783  "DEXSCREENER_BATCH"
//   BotService:10971  "FANOUT_CORROBORATED_7088_x$n" / "FANOUT_UNCORROBORATED_7088"
//   BotService:10998  "KEYLESS_BATCH_6996"
//   BotService:11093  "KEYLESS_$provider"
//   BotService:14492  "TOKEN_META_ARCHIVE_6908"
//                     "DEFILLAMA_CROSSCHAIN_7004", "TOKEN_MAP_CACHE_6513"
//
// 6999 is where it broke. Before it, every REST mark was stamped
// "DEXSCREENER_WS" whatever answered — that was a reporting bug, and fixing
// it to name the real provider silently un-listed the entire REST mark path.
// A corroborated six-feed price is now classified the same as
// "BASIS_UNKNOWN". One of those labels cannot even be matched by a literal
// set: the corroboration count is IN the string, so x2 and x3 are different
// "sources" on consecutive ticks.
//
// What that switches off is not small. Three separate builds of protection
// live behind `isRealPriceSource(entry) && isRealPriceSource(tick)`:
// 6895's cross-basis refusal, 7017's entry-mcap backfill and 7059's
// same-source mcap cross-check — the guard written because paper booked
// +15,532% on one rung and taught every learner that QUALITY prints money.
// None of them has run on a fanout-marked position.
//
// So stop maintaining a list of everything that exists and classify what a
// label MEANS instead. There are only three kinds, and the closed set is the
// symbolic one because we write those stamps ourselves:
//
//   SYMBOLIC — an accounting stamp. No market observed this number.
//   PUMP_BC  — pre-graduation bonding-curve pricing (mcap/1B). A different
//              BASIS, which is the switch 6895 exists to catch.
//   MARKET   — an observed AMM/aggregator price.
//
// Comparing FAMILY rather than label is the other half, and it must ship
// with it: promoting these labels to "real" while still demanding an exact
// string match would make route-lock reject every tick whose provider
// rotated, freeze the position on its entry price, and hide real losses.
// DexScreener's WS and its batch poll are the same basis; a fanout mark and
// a keyless mark are the same basis; the bonding curve is not.
private const val PRICE_BASIS_SYMBOLIC_7166 = "SYMBOLIC"
private const val PRICE_BASIS_PUMP_BC_7166 = "PUMP_BC"
private const val PRICE_BASIS_MARKET_7166 = "MARKET"

private fun priceBasisFamily7166(source: String): String {
    val s = source.trim().uppercase()
    if (s.isBlank()) return PRICE_BASIS_SYMBOLIC_7166
    return when {
        s == "UNKNOWN" ||
            s.contains("BASIS_UNKNOWN") || s.contains("COST_BASIS") ||
            s.contains("SYNTH_COST") || s.contains("REHYDRATE") ||
            s.contains("RESTORED") || s.contains("REPLAY") ||
            s.contains("QUARANTIN") || s.contains("UNRECOVERABLE") ||
            s.contains("CAPPED_EXIT") || s.contains("PENDING_CALLER") -> PRICE_BASIS_SYMBOLIC_7166
        s.contains("PUMP") -> PRICE_BASIS_PUMP_BC_7166
        else -> PRICE_BASIS_MARKET_7166
    }
}

private fun isRealPriceSource(source: String): Boolean =
    priceBasisFamily7166(source) != PRICE_BASIS_SYMBOLIC_7166

/** Same observable basis? Route-lock and the paper basis guard both ask this. */
private fun sameBasis7166(entrySource: String, tickSource: String): Boolean =
    priceBasisFamily7166(entrySource) == priceBasisFamily7166(tickSource)

private enum class SellRoutePriority6099 { PUMP_FIRST, JUPITER_FIRST, UNKNOWN_BUY_ROUTE }

private fun sellRoutePriorityFromBuyRoute6099(ts: TokenState): SellRoutePriority6099 {
    val p = ts.position
    val tm = ts.tokenMap
    val hay = listOf(
        p.entryPriceSource,
        p.entryPoolAddress,
        p.entryPolicySnapshot,
        ts.lastPriceSource,
        ts.lastPricePoolAddr,
        ts.pairAddress,
        ts.source,
        tm.sourceScanner,
        tm.venue,
        tm.dexId,
        tm.routeStatus,
        tm.poolAddress,
        tm.pairAddress,
        tm.pumpFunBondingCurveAddress,
    ).joinToString(" ").uppercase()
    return when {
        hay.contains("PUMP") && !tm.migratedOrGraduated -> SellRoutePriority6099.PUMP_FIRST
        hay.contains("JUPITER") || hay.contains("ULTRA") || hay.contains("METIS") || tm.jupiterQuoteOk || tm.expectedOutAmount > 0.0 -> SellRoutePriority6099.JUPITER_FIRST
        hay.contains("RAYDIUM") || hay.contains("ORCA") || hay.contains("METEORA") || hay.contains("DEX") || hay.contains("POOL") || p.entryPoolAddress.isNotBlank() || ts.lastPricePoolAddr.isNotBlank() || ts.pairAddress.isNotBlank() -> SellRoutePriority6099.JUPITER_FIRST
        else -> SellRoutePriority6099.UNKNOWN_BUY_ROUTE
    }
}

private fun shouldTryPumpDirectFirst6099(ts: TokenState, label: String): Boolean {
    // V5.0.9206 — a pump coin's sell is built here first (PumpLocalProof9117.ROUTE_9206: no quote, no remote build, no route
    //    fee); Executor.tryPumpPortalSell sends it before PumpPortal's own build and hands a miss back to the rule below.
    //    The full exit ("EXIT") is sent local-first ahead of its quote ladder by Executor.localSellFirst9206 instead.
    if (label != "EXIT" && com.lifecyclebot.network.PumpLocalProof9117.sellEligible9206(ts.mint)) {
        try { PipelineHealthCollector.labelInc("SELL_LOCAL_FIRST_9206_$label") } catch (_: Throwable) {}
        return true
    }
    val priority = sellRoutePriorityFromBuyRoute6099(ts)
    val pumpInvalid = try { com.lifecyclebot.engine.sell.MemeVenueRouter.isPumpRouteInvalid(ts.mint) } catch (_: Throwable) { false }
    // V5.0.8390 — PumpPortal charges 0.5 % of every sell it routes; Jupiter routes the pump curve / PumpSwap fee-free and
    // already takes curve buys (8369: 18/18 landed vs PumpPortal 3/17) and every stop (8189). An exit sells through Jupiter
    // first whenever Jupiter is admissible for the mint; PumpPortal stays the rescue route after it (and first when Jupiter is not).
    val jupiterOk8390 = try {
        com.lifecyclebot.engine.sell.SellRouteEndpoint8144.peek8144(ts.mint, com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Route8144.JUPITER,
            System.currentTimeMillis()) == com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Admit8144.ALLOWED
    } catch (_: Throwable) { false }
    val pumpFirst = priority == SellRoutePriority6099.PUMP_FIRST && !pumpInvalid
    if (pumpFirst && jupiterOk8390) try { PipelineHealthCollector.labelInc("SELL_JUPITER_FIRST_QUOTED_FEE_8391_$label") } catch (_: Throwable) {}
    try {
        ForensicLogger.lifecycle(
            "SELL_ROUTE_PRIORITY_BUY_ROUTE_6099",
            "mint=${ts.mint.take(10)} symbol=${ts.symbol} label=$label priority=$priority pumpFirst=$pumpFirst pumpInvalid=$pumpInvalid entrySource=${ts.position.entryPriceSource} entryPool=${ts.position.entryPoolAddress.take(16)} source=${ts.source} lastPriceSource=${ts.lastPriceSource} pool=${ts.lastPricePoolAddr.take(16)} routeStatus=${ts.tokenMap.routeStatus}"
        )
    } catch (_: Throwable) {}
    try { PipelineHealthCollector.labelInc("SELL_ROUTE_PRIORITY_${priority.name}_6099") } catch (_: Throwable) {}
    // V5.0.8418 — PumpPortal first only when Jupiter has no route (endpoint not admitting it, or the bounded quote probe said no route).
    // V5.0.8489 — while Jupiter is slow (JupiterLatency: recent median quote > 1.5 s, mostly failing, or a 429 in 30 s) a
    // pump-venue coin sells through its own venue route first; Jupiter stays the rescue after it.
    val jupiterSlow8489 = pumpFirst && (try { com.lifecyclebot.network.JupiterLatency.slow() } catch (_: Throwable) { false })
    if (jupiterSlow8489) try { PipelineHealthCollector.labelInc("SELL_VENUE_FIRST_JUPITER_SLOW_8489_$label") } catch (_: Throwable) {}
    val pumpFirst8418 = Costs8369.sellPumpFirst8418(pumpFirst, jupiterOk8390 && !jupiterSlow8489, Costs8369.cachedJupiterQuotes8369(ts.mint))
    if (label != "EXIT") Costs8369.noteSellFirstRoute8418(pumpFirst8418)  // EXIT is counted once by exitPumpFirst8189
    return pumpFirst8418
}

/**
 * Executor v3 — SecurityGuard integrated
 *
 * Every live trade now passes through SecurityGuard checks:
 *   1. Pre-flight (buy): circuit breaker, wallet reserve, rate limit,
 *      position cap, price/volume anomaly
 *   2. Quote validation: price impact ≤ 3%, output ≥ 90% expected
 *   3. Sign delay enforced (500ms between sign and broadcast)
 *   4. Post-trade: circuit breaker counters updated
 *   5. Key integrity verified before every tx
 *   6. All log messages sanitised — no keys in logs
 */
class Executor(
    private val cfg: () -> com.lifecyclebot.data.BotConfig,
    private val onLog: (String, String) -> Unit,
    private val onNotify: (String, String, com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType) -> Unit,
    private val onToast: (String) -> Unit = {},  // Toast callback for immediate visual feedback
    val security: SecurityGuard,
    private val sounds: SoundManager? = null,
) {
    companion object {
        internal fun liveReserveRefusal9489(result: com.lifecyclebot.engine.truth.PositionStateLedger6454.ReserveResult): SellResult {
            require(result != com.lifecyclebot.engine.truth.PositionStateLedger6454.ReserveResult.RESERVED)
            return if (result == com.lifecyclebot.engine.truth.PositionStateLedger6454.ReserveResult.REJECTED_ALREADY_CLOSED)
                SellResult.ALREADY_CLOSED else SellResult.WAITING_POSITION_PROOF
        }

        /** V5.0.9427 — a cull that was asked is asked again after this while its position stays open and still qualifies. */
        internal const val CULL_REASK_MS_9427 = 15_000L

        /** Pure (V5.0.9427): may a cull for a position last asked at [askedMs] be asked now? */
        internal fun cullReaskDue9427(askedMs: Long?, nowMs: Long): Boolean = askedMs == null || nowMs - askedMs !in 0L until CULL_REASK_MS_9427

        // V5.0.9188 §A_PULLED_POOL_IS_A_TOTAL_LOSS_IN_PAPER_TOO — owner, 2 Dec 14:54-15:01: paper is his only test bed and must
        //    trade like live ("full or nothing"). Live today: Warren (no sale, wallet emptied), 巴菲特 -97.07 %, Bonk and The Bat flat
        //    with liquidity unreadable. Paper evicted a dead feed at its last mark — the price from before the pull.
        internal const val POOL_GONE_9188 = "data_quality_pool_gone_9188_"
        /** Pure: a paper dead-feed eviction is a pulled pool when no executable quote answered the refresh. */
        internal fun poolGone9188(executableFresh: Boolean): Boolean = !executableFresh
        /** Pure: the exit price of a pulled pool — one millionth of the entry (proceeds ~0, PnL -100 % after the clamp). */
        internal fun poolGonePrice9188(entryPrice: Double): Double = if (entryPrice.isFinite() && entryPrice > 0.0) entryPrice * 1e-6 else 0.0


        /** V5.0.8259 — capital recovery fires by 3x at the latest; the learned +1000 % default rung no longer raises it. */
        const val CAPITAL_RECOVERY_MAX_MULTIPLE_8259 = 3.0


        /**
         * V5.0.7003 — how long the price feed must ACTUALLY be dark before the
         * stale-quote backstop force-exits a position.
         *
         * 90 seconds. The mark loop runs at 1Hz and QuoteFreshnessGuard already
         * treats 60s as stale, so a genuine outage clears this in a minute and a
         * half. A rug's outage is permanent, so the backstop still fires on every
         * case it exists for — it just stops firing on a token whose pool is new
         * enough that no aggregator has indexed it yet, which is most of what
         * this bot buys.
         */
        private const val STALE_QUOTE_OUTAGE_MIN_MS_7003 = 90_000L

        // V5.9.1499 — ANALYTICS TIMESTAMP INTEGRITY (root-cause fix).
        // Persisted TradeRecords drove a 29,684,473-minute "held" value and a
        // 0.0% drawdown in the analytics block. Root cause: when a position was
        // rehydrated/restored (or its entry record was lost) pos.entryTime was 0
        // (epoch), so (now - entryTime)/60000 = now/60000 ≈ 29M minutes and the
        // tsEntry=0 poisoned the equity-curve ordering. These helpers are the
        // SINGLE source of a sane entry timestamp + bounded hold for every
        // journal insert, so corruption can never enter the analytics store.
        // A trade cannot sanely be held longer than this; anything above is a
        // lost/zero entry timestamp, not a real hold.
        private const val MAX_SANE_HOLD_MS = 7L * 24L * 60L * 60L * 1000L  // 7 days

        /** Returns a trustworthy entry-ts. If rawEntry is missing/epoch/absurd
         *  relative to exit, fall back to exitTs (hold≈0) rather than poison the
         *  record. Never returns 0. */
        fun sanitizeEntryTs(rawEntry: Long, exitTs: Long): Long {
            val exit = if (exitTs > 0L) exitTs else System.currentTimeMillis()
            // valid = positive, not in the future, within the sane hold window.
            if (rawEntry in 1 until exit && (exit - rawEntry) <= MAX_SANE_HOLD_MS) return rawEntry
            return exit
        }

        /** Bounded hold in minutes from a (possibly bad) raw entry-ts. */
        fun sanitizeHeldMins(rawEntry: Long, exitTs: Long): Double {
            val exit = if (exitTs > 0L) exitTs else System.currentTimeMillis()
            val entry = sanitizeEntryTs(rawEntry, exit)
            return ((exit - entry).coerceAtLeast(0L)) / 60_000.0
        }

        // V5.9.1442 — physically-impossible single-tick gain multiple. Any exit-tick
        // multiple above this is a stale/glitched price quote (e.g. failed pump.fun→
        // Raydium rebase), NOT a real move. Real graduations rebase far below this.
        private const val PHANTOM_MULTIPLE_CEILING = 1000.0
        // V5.9.719: Paper sell lock — prevents double-exit race condition where
        // CASHGEN_STOP_LOSS and STALE_LIVE_PRICE_RUG_ESCAPE fire simultaneously
        // for the same paper position. Both see isOpen=true before either closes it.
        private val paperSellLocks = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicBoolean>()
        // V5.0.6447 — source-level same-mint open cooldown for paper buy aliases.
        // ExecutableOpenGate still protects finality, but repeated lane/source
        // aliases were hitting PAPER_SAME_MINT_ALREADY_OPEN_6371 ~100 times per
        // snapshot. This short mint-wide cooldown suppresses repeat work before
        // price/finality/size paths while preserving re-entry after close.
        private val paperSameMintOpenCooldownUntil6447 = ConcurrentHashMap<String, Long>()
        private const val PAPER_SAME_MINT_OPEN_COOLDOWN_MS_6447: Long = 45_000L

        private fun paperSameMintOpenCooldownActive6447(mint: String): Boolean {
            val now = System.currentTimeMillis()
            val until = paperSameMintOpenCooldownUntil6447[mint] ?: return false
            return if (now < until) true else {
                paperSameMintOpenCooldownUntil6447.remove(mint, until)
                false
            }
        }

        private fun armPaperSameMintOpenCooldown6447(mint: String) {
            paperSameMintOpenCooldownUntil6447[mint] = System.currentTimeMillis() + PAPER_SAME_MINT_OPEN_COOLDOWN_MS_6447
        }
        // V5.0.6071 — paperSellLock TTL. If a sell path crashes/exceptions
        // between acquire and release (e.g. dead price oracle throws inside
        // paperSell), the AtomicBoolean stays `true` forever and every future
        // sell for that mint returns ALREADY_CLOSED. Record acquire timestamp
        // so orphaned locks older than the TTL can be reclaimed on retry.
        private val paperSellLockAcquiredMs = ConcurrentHashMap<String, Long>()
        private const val PAPER_SELL_LOCK_STALE_MS = 60_000L  // 1 min TTL
        // V5.9.1022 — POST-SELL COOLDOWN. Operator V5.9.1021 snapshot showed
        // same mint (4vRgJ7) recorded TWO SELL trades within 118 ms:
        //   21:47:37.057  SELL  RAPID_CATASTROPHE_STOP  sol=0.275 pnl=-0.056
        //   21:47:37.175  SELL  CASHGEN_STOP_LOSS       sol=0.661 pnl=-0.030
        // The lock prevents concurrent execution but releases on completion;
        // a second sell arriving 118 ms after release re-acquires cleanly
        // because acquirePaperSellLock removes the entry on release (line 522).
        // The position may also be partially-updated mid-fanout (V5.9.1011 async
        // journal/learning), so pos.isOpen can read stale-true for a small
        // window after release.
        //
        // This cooldown map records the last completed-sell timestamp per mint.
        // Any new paperSell within 2 s of the prior completion returns
        // ALREADY_CLOSED without recording — eliminating the duplicate trade
        // and the credit burn from its downstream learning fanout.
        private val lastPaperSellCompletedMs = ConcurrentHashMap<String, Long>()
        private const val PAPER_SELL_COOLDOWN_MS = 2_000L
        fun acquirePaperSellLock(mint: String): Boolean {
            // Cooldown gate fires BEFORE the AtomicBoolean dance so the same
            // mint can't reuse a freshly-vacated lock slot inside 2 s.
            val lastDoneMs = lastPaperSellCompletedMs[mint]
            if (lastDoneMs != null && (System.currentTimeMillis() - lastDoneMs) < PAPER_SELL_COOLDOWN_MS) {
                return false
            }
            // V5.0.6071 — reclaim orphaned locks. If a lock has been held for
            // longer than PAPER_SELL_LOCK_STALE_MS without a corresponding
            // release, the prior sell path crashed. Force-release so retry
            // can succeed.
            val acquiredMs = paperSellLockAcquiredMs[mint]
            if (acquiredMs != null && (System.currentTimeMillis() - acquiredMs) > PAPER_SELL_LOCK_STALE_MS) {
                try {
                    com.lifecyclebot.engine.ForensicLogger.lifecycle(
                        "PAPER_SELL_LOCK_STALE_RECLAIMED_6071",
                        "mint=${mint.take(10)} ageMs=${System.currentTimeMillis() - acquiredMs} action=force_release"
                    )
                } catch (_: Throwable) {}
                paperSellLocks.remove(mint)
                paperSellLockAcquiredMs.remove(mint)
            }
            val acquired = paperSellLocks.getOrPut(mint) { java.util.concurrent.atomic.AtomicBoolean(false) }
                .compareAndSet(false, true)
            if (acquired) paperSellLockAcquiredMs[mint] = System.currentTimeMillis()
            return acquired
        }
        fun releasePaperSellLock(mint: String) {
            // Record completion timestamp BEFORE removing the lock so the
            // cooldown gate sees it on the very next acquire attempt.
            lastPaperSellCompletedMs[mint] = System.currentTimeMillis()
            paperSellLocks.remove(mint)
            paperSellLockAcquiredMs.remove(mint)
        }
        /** V5.9.720: force-clear ALL paper sell locks — called on bot stop so shutdown
         *  close can never be blocked by a stale lock from a crashed sell path.
         *  V5.9.1022: also clear the post-sell cooldown so bot-restart can sell
         *  the same mints immediately. */
        fun clearAllPaperSellLocks() {
            paperSellLocks.clear()
            paperSellLockAcquiredMs.clear()
            lastPaperSellCompletedMs.clear()
        }
        // V5.7.3: Dual wallet fee system
        private const val TRADING_FEE_WALLET_1 = "A8QPQrPwoc7kxhemPxoUQev67bwA5kVUAuiyU8Vxkkpd"
        private const val TRADING_FEE_WALLET_2 = "82CAPB9HxXKZK97C12pqkWcjvnkbpMLCg2Ex2hPrhygA"

        /**
         * V5.9.1504 — SELF-LOOP FEE FIX. At the time, the operator's trading
         * wallet was A8QPQr…kkpd, identical to TRADING_FEE_WALLET_1, so every
         * fee_w1 send was a transfer-to-self → "Account loaded twice" failure
         * on EVERY sell, the fee share permanently stuck in the retry queue.
         *
         * V5.0.7124 — THAT IS NO LONGER TRUE, AND THE SENTENCE ABOVE USED TO
         * ASSERT IT IN THE PRESENT TENSE. The operator's trading wallet is
         * cVD9iLb…v6ks, which appears nowhere in this codebase; both
         * TRADING_FEE_WALLET_1 and _2 are confirmed fee destinations they own
         * and expect a 50/50 split across. So `self` matches NEITHER, the
         * resolver below is a no-op in the current configuration, and every
         * share goes to its intended wallet. The stale claim cost real
         * diagnostic time — it is the reason the redirect was first suspected
         * of collapsing both shares onto wallet 2, which it does not do. A
         * comment that names a wallet is a comment that expires when the
         * wallet rotates; the resolver is kept precisely so the code does not
         * depend on which one is true today.
         *
         * This sender resolves the real destination per share: if a fee wallet
         * equals the sending wallet's own address, that share is REDIRECTED to
         * the other fee wallet (so the fee is still collected, not lost). If
         * BOTH equal self, the share is skipped cleanly (no failed tx, no
         * endless queue). Returns true if at least one transfer was attempted.
         *
         * V5.0.3919 — FEE-MIN THRESHOLD LOWERED to 0.000005 SOL.
         *
         * V5.0.3920 — FEE ACCUMULATOR. Instead of attempting a network tx
         * per micro fee (Solana base fee + priority fee + rent checks make
         * sub-$0.10 fees uneconomic and most fail), accrue each share to a
         * persisted per-destination bucket. The next FeeRetryQueue drain
         * (once per scan cycle) calls FeeAccumulator.tryFlush(wallet)
         * which flushes/distributes all destination buckets once total onboard
         * accrued fees cross 1.0 SOL. Result: large batched transfers, no
         * micro-fee tx spam, no fees silently lost.
         */
        private const val FEE_SEND_MIN_SOL = 0.000005
        // V5.7.3: Fee percentages
        // V8391: no volume fee; terminal net-profit performance fee only (PerformanceFees8391).
        // V5.0.8392b — a @Volatile field, not a const: as a const 0.0 R8 folded `x * MEME_TRADING_FEE_PERCENT` out of
        // paperSell (1,678 lines, >256 dex registers) and re-allocated its registers into a shape ART's verifier rejected
        // ("copy1 v2<-v447 type=Undefined", runtime smoke 5.0.8392/8392a: Executor failed to verify, service never
        // started). A volatile read cannot be constant-folded, so the paper cost model keeps its bytecode shape.
        @Volatile private var MEME_TRADING_FEE_PERCENT = 0.0
        // V5.0.8418 — owner: "re add the 0.5% fee on the buy side." MEME_TRADING_FEE_PERCENT above is now the SELL-side app
        // fee (0.0 = CostTrim8151.SELL_APP_FEE_PCT_8418; paper sells/partials mirror live: none). The BUY side charges
        // CostTrim8151.BUY_APP_FEE_PCT_8418 (live: BuyAppFee8418; paper: paperBuy's fee6485). @Volatile for the same
        // 8392b reason: never a foldable constant inside an oversized method.
        @Volatile private var MEME_BUY_FEE_PERCENT_8418 = CostTrim8151.BUY_APP_FEE_PCT_8418 / 100.0
        private const val PERPS_TRADING_FEE_PERCENT = 0.01  // 1% for leverage/perps trades
        
        // Fee split (50/50 between wallets)
        private const val FEE_SPLIT_RATIO = 0.5

        // V5.9.778 — EMERGENT MEME-ONLY: MEME_LIVE_BUY_MUTEX.
        // Operator forensics showed 15 live buy attempts (each ~0.097
        // SOL) competing against a 0.107 SOL wallet balance, causing
        // Jupiter "Insufficient funds" failures + balance exhaustion.
        // Single live-buy in flight at a time per wallet; tryAcquire
        // with a short timeout so we don't queue up stale signals.
        private val MEME_LIVE_BUY_MUTEX = java.util.concurrent.Semaphore(1, true)
        private const val MEME_LIVE_BUY_MUTEX_WAIT_MS = 150L
        // V5.0.4561 — one journaled terminal SELL row per mint-close finality id.
        // PositionCloseLedger itself is the close authority; this set tracks
        // whether that closeId has already been journaled/trained by recordTrade().
        private val terminalSellJournaledCloseIds4561 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        // V5.0.4576 — live BUY journal idempotency by signature. A confirmed
        // buy can be observed by the verifier/reconciler before the liveBuy
        // thread reaches its normal recordTrade(BUY) section. The recovery path
        // must backfill a missing BUY row, but never duplicate one for the same tx.
        private val liveBuyJournaledSigs4576 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        // V5.0.6637 — proof-gated BUY side effects. Journal, learning,
        // notifications, sounds, and platform-fee accrual are committed once
        // per finalized transaction signature and never at quote/broadcast time.
        private val liveBuyProofSideEffects6637 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        // V5.0.4585 — real-money notification idempotency. Win/capital alerts
        // must be emitted only after wallet-finalized SOL accounting, never from
        // mark-price trigger paths, and never more than once for the same sell tx.
        private val realizedMoneyNotifiedSellKeys4585 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    }
    
    // Lazy init to get Jupiter API key from config
    private val jupiter: JupiterApi by lazy { JupiterApi(cfg().jupiterApiKey) }
    internal fun heldEstimate9499(mint: String, raw: Long) = jupiter.heldEstimate9499(mint, raw)

    var brain: BotBrain? = null
    var tradeDb: TradeDatabase? = null
    var onPaperBalanceChange: ((Double) -> Unit)? = null  // Callback to update paper wallet balance
    private val slippageGuard: SlippageGuard by lazy { SlippageGuard(jupiter) }
    private var lastNewTokenSoundMs = 0L

    // V5.9.780 — short helpers so the 36 mode-decision call sites don't
    // each carry the full FQN string. The bulk replacement of
    // cfg().paperMode → isPaperRT()
    // pushed one big method past the JVM 64 KB bytecode limit
    // (Kotlin "Couldn't transform method node" failure on V5.9.779/780).
    // These two collapse every call back to a single virtual dispatch.
    //
    // V5.9.786 — CRITICAL FIX:
    //   V5.9.780a shipped these as `private fun isPaperRT(): Boolean = isPaperRT()`
    //   — INFINITE RECURSION. Kotlin accepted it (a function may call itself), so
    //   CI was green, but every runtime call StackOverflowError'd. Effects:
    //     1. EXEC_PAPER_BUY_OK=0 — paperBuy()/openPosition mode checks crashed,
    //        silently dropping every FDG-approved trade (36 allow → 0 exec).
    //     2. BOTLOOP_RESCUE_THREW=58/60 — bot loop mode checks crashed every tick.
    //   The intent (per V5.9.780a commit message) was to call RuntimeModeAuthority.
    private fun isPaperRT(): Boolean = RuntimeModeAuthority.isPaper()
    private fun isLiveRT(): Boolean = RuntimeModeAuthority.isLive()

    
    // ═══════════════════════════════════════════════════════════════════════════
    // SHADOW PAPER POSITIONS
    // Track shadow positions separately from live/paper positions.
    // These are monitored for learning but don't affect real balance.
    // ═══════════════════════════════════════════════════════════════════════════
    data class ShadowPosition(
        val mint: String,
        val symbol: String,
        val entryPrice: Double,
        val entrySol: Double,
        val entryTime: Long,
        val quality: String,
        val entryScore: Double,
        val source: String,
        val lane9123: String = "",   // V5.0.9123 — the live entry lane, so the shadow exits as that lane does live
    )
    // V5.0.9123 — each shadow position's peak % (the doctrine line trails it)
    private val shadowPeak9123 = java.util.concurrent.ConcurrentHashMap<String, Double>()
    // V5.0.8450 — concurrent: opens, the shadow check and the report read it from different threads.
    private val shadowPositions = java.util.concurrent.ConcurrentHashMap<String, ShadowPosition>()
    private val MAX_SHADOW_POSITIONS = 60  // V5.0.7320: 20 -> 60 (8 small fields each)
    // V5.0.7320 — last observed mark per shadow mint, so an evicted position is
    // booked at a real price instead of being dropped unclosed.
    private val shadowLastMark7320 = java.util.concurrent.ConcurrentHashMap<String, Double>()

    // V5.0.7215 — the shadow paper book's counters live in
    // ShadowBookTelemetry7215, not here. PipelineHealthCollector has no handle
    // on the service's Executor instance, and acceptance test J (">=20 clean
    // paper closes") has to be readable from the report. See that file for why
    // this book was invisible and what its three silent evidence-destroying
    // exits were.
    
    // ═══════════════════════════════════════════════════════════════════════════
    // V3.3: RECOVERY SCAN TRACKING
    // Tokens that hit hard/fluid stop go back to watchlist for potential recovery
    // ═══════════════════════════════════════════════════════════════════════════
    data class RecoveryCandidate(
        val mint: String,
        val symbol: String,
        val stopPrice: Double,        // Price at which we stopped out
        val lossPct: Double,          // How much we lost
        val stopTime: Long,           // When we stopped out
        val stopReason: String,       // "hard_floor" or "fluid_stop"
        val targetRecoveryPrice: Double,  // Price we need to hit for breakeven re-entry
    )
    private val recoveryCandidates = mutableMapOf<String, RecoveryCandidate>()
    private val RECOVERY_SCAN_WINDOW_MS = 30 * 60 * 1000L  // 30 minute window for recovery
    
    /**
     * Mark a stopped-out token for potential recovery scan.
     * Instead of cooldown, we keep watching it for a recovery opportunity.
     */
    private fun markForRecoveryScan(ts: TokenState, lossPct: Double, stopReason: String) {
        normalizePositionScaleIfNeeded(ts)
        val currentPrice = getActualPrice(ts)
        if (currentPrice <= 0) return
        
        // Calculate target price for recovery (breakeven + small profit to cover gas)
        val entryPrice = ts.position.entryPrice
        val targetPrice = entryPrice * 1.02  // V5.9.1451 — +2% breakeven after 1% round-trip bot fee (0.5%/side) + gas
        
        val candidate = RecoveryCandidate(
            mint = ts.mint,
            symbol = ts.symbol,
            stopPrice = currentPrice,
            lossPct = lossPct,
            stopTime = System.currentTimeMillis(),
            stopReason = stopReason,
            targetRecoveryPrice = targetPrice
        )
        
        recoveryCandidates[ts.mint] = candidate
        
        ErrorLogger.info("Executor", "🔄 RECOVERY CANDIDATE: ${ts.symbol} | " +
            "stopped at ${lossPct.toInt()}% | watching for bounce to \$${String.format("%.8f", targetPrice)}")
    }
    
    /**
     * Check if a token is a recovery candidate that has bounced.
     * Returns true if we should re-enter for recovery trade.
     */
    fun checkRecoveryOpportunity(ts: TokenState): Boolean {
        normalizePositionScaleIfNeeded(ts)
        val candidate = recoveryCandidates[ts.mint] ?: return false
        
        // Check if recovery window expired
        val elapsed = System.currentTimeMillis() - candidate.stopTime
        if (elapsed > RECOVERY_SCAN_WINDOW_MS) {
            recoveryCandidates.remove(ts.mint)
            return false
        }
        
        val currentPrice = getActualPrice(ts)
        if (currentPrice <= 0) return false
        
        // Check if price has bounced above target recovery price
        val bounceFromStop = ((currentPrice - candidate.stopPrice) / candidate.stopPrice) * 100
        
        if (bounceFromStop >= 10.0) {  // 10%+ bounce from stop price
            ErrorLogger.info("Executor", "🚀 RECOVERY BOUNCE: ${ts.symbol} | " +
                "+${bounceFromStop.toInt()}% from stop | ELIGIBLE for recovery entry")
            
            // Check if price approaching target
            if (currentPrice >= candidate.targetRecoveryPrice * 0.95) {  // Within 5% of target
                ErrorLogger.info("Executor", "💰 RECOVERY TARGET HIT: ${ts.symbol} | " +
                    "price approaching recovery target | RE-ENTRY opportunity")
                recoveryCandidates.remove(ts.mint)
                return true
            }
        }
        
        return false
    }
    
    /**
     * Get all active recovery candidates for display/logging.
     */
    fun getRecoveryCandidates(): List<RecoveryCandidate> {
        // Clean up expired candidates
        val now = System.currentTimeMillis()
        recoveryCandidates.entries.removeIf { now - it.value.stopTime > RECOVERY_SCAN_WINDOW_MS }
        return recoveryCandidates.values.toList()
    }

    /**
     * CRITICAL FIX: Dynamic token price normalization.
     *
     * Some feeds leak base-unit scaled prices (lamports / token base units) or
     * mis-route large numeric references into the price path. We normalize using:
     *   1. explicit token decimals when available
     *   2. trade-context inference from quote.outAmount vs SOL in
     *   3. fallback heuristics (6 / 9 decimals)
     *
     * This helper is the single source of truth for all price-based logic.
     */
    fun getActualPricePublic(ts: TokenState): Double = getActualPrice(ts)

    /**
     * V5.0.7287 — the fee on a paper partial sale: the venue's fee
     * (PaperVenueCost7287) plus the app's MEME_TRADING_FEE_PERCENT on the SOL
     * the partial sells, plus the fixed network leg. The sale's impact is
     * not added here: partial proceeds are priced at the mark by the caller.
     */
    private fun paperPartialFeeSol7287(ts: TokenState, sellSol: Double): Double {
        if (!sellSol.isFinite() || sellSol <= 0.0) return 0.0
        val venuePct = try {
            com.lifecyclebot.engine.truth.PaperVenueCost7287.venueFeePct(ts.mint, ts.lastLiquidityUsd, ts.lastMcap)
        } catch (_: Throwable) { 0.25 }
        return sellSol * (venuePct / 100.0 + MEME_TRADING_FEE_PERCENT) +
            com.lifecyclebot.engine.truth.PaperVenueCost7287.FIXED_SOL_PER_SIDE
    }

    /**
     * V5.0.7029 §THE_SELL_LEG_NEVER_GOT_THE_6310_UNITS_FIX.
     *
     * Token quantity times a USD mark, expressed in SOL. Null when the SOL/USD
     * rate is not trustworthy enough to convert, and a caller that gets null
     * must REFUSE rather than book the USD figure.
     *
     * THE UNIT CONVENTION, which this file already states twice. Line 1416:
     *
     *     estimatedQty = (solAmount_SOL * solPrice_USDperSOL) / priceUsd_USDperToken
     *                  = qty_tokens
     *
     * so `qtyToken` is tokens, `getActualPrice` is USD PER TOKEN, and
     * `costSol` is SOL. Therefore `qtyToken * actualPrice` is USD. It is not
     * SOL, and it never was.
     *
     * V5.0.6310 found exactly this on the BUY leg — it is the "WADDLE 1000x
     * skew", and its comment says the missing factor left quantities "~200x
     * too small". The SELL leg was never given the same treatment, so eight
     * sites across the paper partial and profit-lock paths computed
     *
     *     val sellSol = sellQty * actualPrice          // USD, named SOL
     *
     * and handed it to the canonical ledger as SOL proceeds, subtracted
     * `costSol` from it, and paid it into the paper wallet.
     *
     * WHAT THAT LOOKS LIKE IN THE OPERATOR'S DATA (paper CSV vs 00:47:50):
     *
     *   twelve canonical partials reported     +46.9204 SOL
     *   the same twelve, from their own
     *   entry and exit prices                  + 0.3320 SOL
     *
     *   position   reported gain    price-implied gain    ratio
     *   4bs8G6aR      60,166%              451%           133.4
     *   H1B8yG7d      58,955%              439%           134.3
     *   8AcC8JuK      49,669%              356%           139.5
     *   EsR3JyV6      44,451%              307%           144.8
     *
     * Those ratios are not noise and they are not four different bugs. They
     * are the SOL/USD rate, drifting the way the SOL/USD rate drifts, which
     * is the signature of exactly this conversion being absent.
     *
     * It also silently broke sizing in the other direction: capital recovery
     * divided a SOL target by a USD position value, so it sold ~1/133 of what
     * it needed to recover the entry.
     *
     * NOT A CAP AND NOT A THROTTLE (V5.9.1358). This changes no threshold and
     * no fraction. It converts a currency. A genuine 1000x runner banks 1000x
     * here, in SOL, which is what the ledger has always claimed to be counting.
     */
    /**
     * V5.0.7057 §1 — canonical SOL-denominated gain multiple for a position
     * priced in USD per token.
     *
     * OPERATOR PROOF (WOTF):
     *   soldQty       = 382.963755 tokens
     *   exitPriceUsd  = 0.072585 USD/token
     *   qty x price   = 27.797563 USD
     *   committed as    27.797563 SOL      <- inflated by solUsd (~113.24x)
     *   correct         27.797563 / 113.24 = 0.245475 SOL
     *
     * `qtyToken * markPriceUsd` is a USD notional. `costSol` is SOL. Their
     * ratio is USD/SOL, not a multiple, and it overstates the gain by exactly
     * the SOL price — which is how 108 partial rows cleared |1000%| and put
     * ~+599 SOL of unsupported profit into the ledger.
     *
     * Converts the notional to SOL BEFORE dividing, using the same rate and
     * the same 50 USD sanity floor proceedsSol7029 uses.
     *
     * Returns 1.0 (flat, no gain claimed) when the rate is unavailable. A
     * missing SOL price must never be allowed to manufacture a multiple — 1.0
     * claims nothing, whereas the old expression claimed a 113x win.
     */
    private fun gainMultipleFromNotional7057(
        qtyToken: Double,
        markPriceUsd: Double,
        costSol: Double,
    ): Double {
        if (!costSol.isFinite() || costSol <= 0.0) return 1.0
        val notionalSol = proceedsSol7029(qtyToken, markPriceUsd)
        if (notionalSol == null || !notionalSol.isFinite() || notionalSol <= 0.0) {
            try {
                PipelineHealthCollector.labelInc("GAIN_MULTIPLE_UNCONVERTIBLE_FLAT_7057")
            } catch (_: Throwable) {}
            return 1.0
        }
        val m = notionalSol / costSol
        return if (m.isFinite() && m > 0.0) m else 1.0
    }

    private fun proceedsSol7029(qtyToken: Double, markPriceUsd: Double): Double? {
        if (!qtyToken.isFinite() || qtyToken <= 0.0) return null
        if (!markPriceUsd.isFinite() || markPriceUsd <= 0.0) return null
        // Same 50 USD floor 6310 uses: below it the feed is cold or dead, and
        // a bad rate would corrupt the conversion as surely as its absence.
        val solUsd = try { WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        if (!solUsd.isFinite() || solUsd < 50.0) {
            try {
                PipelineHealthCollector.labelInc("PROCEEDS_SOL_UNCONVERTIBLE_7029")
                ForensicLogger.lifecycle(
                    "PROCEEDS_SOL_UNCONVERTIBLE_7029",
                    "qty=$qtyToken markUsd=$markPriceUsd solUsd=$solUsd " +
                        "action=refuse_rather_than_book_usd_as_sol",
                )
            } catch (_: Throwable) {}
            return null
        }
        // V5.0.7061 §1 — ONE CONVERSION FUNCTION IN THE APP.
        //
        // This used to spell the division out inline. So did the exit path, the
        // mark provider, the partial gate and the 7057 multiple repair — five
        // separate copies of tokens x (USD/token) / (USD/SOL), and three of
        // them have shipped it wrong at least once (7029 omitted the divisor,
        // 7057 inverted the denominator, 6496 returned USD labelled SOL). A
        // conversion written five times is a conversion that will be written
        // wrong a sixth. Route it through the named function so a crossing has
        // one place to be caught and one place to be fixed.
        val sol = com.lifecyclebot.engine.truth.EconomicUnitInvariant7061
            .usdToSol(com.lifecyclebot.engine.truth.EconomicUnitInvariant7061
                .proceedsUsd(qtyToken, markPriceUsd), solUsd)
        return if (sol.isFinite() && sol >= 0.0) sol else null
    }
    
    /**
     * V5.0.7759 §A_LOSS_IS_NOT_A_PHANTOM_BECAUSE_THE_FEED_CHANGED.
     *
     * With no fresh on-route tick, route-lock returned the ENTRY price for any
     * off-route loss, so on a feed switch during a drop every stop read 0% while
     * the canonical registry and the labelers read -30%. The guard exists for
     * basis phantoms (decimal/pool mix-ups, orders of magnitude). An off-route
     * loss passes when it is not a basis artefact (within 20x of entry) and
     * either a fresh canonical mark agrees with it within 30%, or the on-route
     * feed has been silent past three minutes. Field Manual §8: a stop that
     * cannot see the price is not a stop.
     */
    private fun offRouteLossCorroborated7759(mint: String, livePrice: Double, entryPrice: Double, onRouteAgeMs: Long): Boolean {
        if (!livePrice.isFinite() || livePrice <= 0.0 || entryPrice <= 0.0 || livePrice >= entryPrice) return false
        if (com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.basisSuspect7738(entryPrice, livePrice)) return false
        val reg = try {
            val m = com.lifecyclebot.engine.truth.CanonicalPriceMarkRegistry6522.get(mint)
            if (m == null || System.currentTimeMillis() - m.timestampMs > 60_000L) null
            else m.priceUsd.value.toDouble().takeIf { it.isFinite() && it > 0.0 }
        } catch (_: Throwable) { null }
        val agrees = reg != null && kotlin.math.abs(reg / livePrice - 1.0) <= 0.30
        // V5.0.7884 — Cortex Phase 0 (Marks C2): was 180 s, during which a real
        // crash read as 0% (entry price) on a live position. One minute of a dark
        // on-route feed is long enough to rule out a single bad off-route print.
        val silent = onRouteAgeMs >= 60_000L
        if (!agrees && !silent) return false
        try { PipelineHealthCollector.labelInc(if (agrees) "ROUTE_LOCK_LOSS_CORROBORATED_7759" else "ROUTE_LOCK_LOSS_ONROUTE_SILENT_7759") } catch (_: Throwable) {}
        return true
    }

    private fun getActualPrice(ts: TokenState): Double {
        // V5.0.6453 §P0-#7 — REAL PRICE CONTRACT. Stamp the freshness
        // guard with whichever provenance we can attribute. Consumers
        // (riskCheck, learners) can then interrogate isFresh() before
        // using the returned mark for PnL/classification/execution.
        val livePriceForStamp = ts.lastPrice.takeIf { it.isFinite() && it > 0.0 }
        if (livePriceForStamp != null) {
            try {
                val src = ts.lastPriceSource.uppercase()
                // V5.0.7001 — "came from a fallback PROVIDER" is not the same
                // as "was DERIVED rather than observed".
                //
                // isFresh() refuses DERIVED outright, so this bucket decides
                // whether a mark may justify an exit. It must therefore mean
                // "this number was synthesised" — carried forward, estimated,
                // interpolated — and nothing else. A real HTTP quote from
                // Birdeye's price endpoint or from the keyless chain is an
                // observation of the market; it is second in PREFERENCE order,
                // which is a completely different property.
                //
                // Until V5.0.6999 this distinction was invisible because the
                // open-position loop stamped every mark "DEXSCREENER_WS"
                // regardless of who answered, so everything landed in WS_LIVE.
                // 6999 started recording the provider that actually replied —
                // correct in itself, and it would have routed every
                // BIRDEYE_PRICE_FALLBACK and KEYLESS_* mark straight into
                // DERIVED and had the exit engine refuse marks it had been
                // accepting the day before. Fixing the label exposed the latent
                // bug in the classifier rather than causing it, but shipping
                // one without the other would have been a self-inflicted
                // outage.
                val provenance = when {
                    src.contains("SYNTH") || src.contains("DERIVED") ||
                        src.contains("CARRY") || src.contains("ESTIMATE") || src.contains("PROJECTED") ->
                        com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.Provenance.DERIVED
                    src.contains("CACHE") -> com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.Provenance.CACHED
                    src.contains("WS") || src.contains("STREAM") -> com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.Provenance.WS_LIVE
                    src.isNotBlank() -> com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.Provenance.REST_LIVE
                    else -> com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.Provenance.UNKNOWN
                }
                val ageMs = try {
                    val stampAt = ts.lastPriceUpdate
                    if (stampAt > 0L) (System.currentTimeMillis() - stampAt).coerceAtLeast(0L) else 0L
                } catch (_: Throwable) { 0L }
                com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.note(
                    mint = ts.mint,
                    priceUsd = livePriceForStamp,
                    source = provenance,
                    quoteAgeMs = ageMs,
                )
                // ── V5.0.7215 §THE_CANDLE_BUILDER'S_ONLY_PRODUCER_COULD_NOT_FIRE.
                //
                // Operator directive #5: "repair market-data fallback — no hot
                // path wait on Birdeye/CoinGecko/LLM; build candles locally."
                //
                // The builder exists and is correct. LocalCandleSynthesis7055's
                // header names the chain it unblocks: ModeRouter gates
                // BREAKOUT_CONTINUATION on hist.size>=10, REVERSAL_RECLAIM on
                // >=8 and TREND_PULLBACK on >=15, and TREASURY, CASHGEN and
                // DIP_HUNTER are reachable ONLY through the latter two. Those
                // lanes sat at ownerSelected=0 against hundreds of qualified
                // candidates, choked by an empty array rather than by any gate.
                //
                // It had exactly ONE producer — BotService:14836 — and that
                // producer cannot fire. It derives its price as
                // trustedMarketCapUsd / chainSupply and requires either a
                // pump.fun mint or chainSupply >= 1.0, and the 5.0.7212
                // snapshot says supply is resolved for 32 of 910 observed
                // mints (TOKEN_METRICS_UNVERIFIABLE_NO_ONCHAIN_SUPPLY_7075 =
                // 597). So the candle feed was gated behind a supply lookup
                // that fails 96% of the time — a remedy behind a precondition
                // it cannot reach, the same shape as 7148, 7154, 7204 and the
                // 7086 raw-count gate fixed in 7214. Result:
                //   Local candle synth (§7055): ticksBinned=0 candles=0
                //   Keyless OHLCV (§6916): fetches=989 served=0 barsDelivered=0
                //                          rateLimited6944=969
                // 989 fetches, 969 rate-limited, not one bar, and the free
                // keyless fallback built for exactly that never ran.
                //
                // This is where the raw material actually is. 7055's own header
                // says so — "it polls a price for every watched mint every
                // cycle (§6452 reported 17,053 quote notes in one session)" —
                // and those 17,053 notes are this stamp, three lines up. The
                // observation is already in hand and was being discarded.
                //
                // OBSERVED PRICES ONLY. A DERIVED or CACHED mark is refused,
                // because a synthesised candle built from a carried-forward
                // number would put motion into ts.history that the market never
                // made, and ModeRouter would then classify on it. `note` itself
                // adds the other guards: candidates only (it returns on an open
                // position, which already gets per-tick candles), it stands down
                // the moment a real OHLCV fetch delivers a bar with volume, and
                // it discards single-tick buckets so hist.size cannot cross an
                // archetype threshold on one observation counted twice.
                //
                // Free and keyless: arithmetic on data already fetched. No new
                // provider, no key, no request, no threshold or lane change.
                val observed7215 =
                    provenance == com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.Provenance.REST_LIVE ||
                        provenance == com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.Provenance.WS_LIVE
                if (observed7215) {
                    com.lifecyclebot.engine.truth.LocalCandleSynthesis7055.note(
                        ts = ts,
                        priceUsd = livePriceForStamp,
                        mcapUsd = ts.lastMcap,
                    )
                } else {
                    PipelineHealthCollector.labelInc("LOCAL_CANDLE_TICK_REFUSED_NOT_OBSERVED_7215_${provenance.name}")
                }
            } catch (_: Throwable) {}
        }
        // V5.9.744 — POOL/SOURCE-AWARE PRICE RESOLVER.
        // ═══════════════════════════════════════════════════════════════
        // The pre-744 implementation returned `ts.lastPrice` as-is, with
        // a >100x rejection for what looked like feed glitches. But the
        // "glitch" was often NOT a glitch — it was a REAL price on a
        // DIFFERENT BASIS. A Pump.Fun BC token priced via mcap/1B at
        // entry, then graduated to Raydium and DexScreener WS quoted the
        // REAL pool price (different per-token basis), would look like
        // a 38x jump and either get rejected (V5.9.734 reject path) or
        // logged as phantom +3960% PnL on the journal (pre-734 substitute
        // path). Same mint, same wallet state — two prices on two
        // incompatible synthesizer bases.
        //
        // The operator-mandated fix: at buy-time we stamped the entry
        // pricing source / pool / DEX into Position. Here we:
        //   1. Read the current ts.lastPrice + ts.lastPriceSource.
        //   2. If we have an open position and the source has CHANGED
        //      from what was stamped at entry, REBASE entryPrice once
        //      using the candle history pivot — this makes the entry
        //      and current quote comparable on the new source's basis.
        //   3. After that single rebase, return ts.lastPrice unmodified.
        //   4. No rejections. No clamping. No simulation. Real data only.
        //
        // The rebase only ever fires ONCE per position (gated by
        // pos.priceBasisRescaled). After it fires, all future ticks on
        // the new source feed normally into PnL.

        // V5.0.7069 §THE_IDENTITY_RUNS_BEFORE_ANYTHING_ELSE.
        //
        // Operator: "all token metrics should be stored on arrival with the
        // metrics updating in real time. there should be no imagined gains and
        // bullshit profit."
        //
        // Every price guard below this line — the 6052 route lock, the 6895
        // band, the 7017 reconciler, the 7059 ladder — argues about how far
        // wrong a mark may be before it is refused. That argument only exists
        // because price and market cap arrive as two unrelated numbers with
        // nothing linking them. TokenMetaCache now stores the link, so it is
        // settled here, arithmetically, before any of them run:
        //
        //     marketCap = price x supply     therefore     price = mcap / supply
        //
        // Supply is captured from the first observation that carries both and
        // is immutable thereafter. A cap that has not moved means a price that
        // has not moved — not "within tolerance of not moved". The CARDSc rows
        // (2.47x price against a dead flat $674,010 cap) become arithmetically
        // impossible rather than merely improbable.
        //
        // The repair is written back to ts.lastPrice, not just returned, so no
        // later reader re-derives the wrong number from a field left stale —
        // V5.0.7046's lesson, applied at the top of the chain instead of the
        // bottom.
        val metrics7069 = try {
            com.lifecyclebot.engine.truth.TokenMetricsAuthority7069.observe(
                mint = ts.mint,
                symbol = ts.symbol ?: "",
                rawPriceUsd = ts.lastPrice,
                rawMcapUsd = ts.lastMcap,
                source = ts.lastPriceSource.ifBlank { "UNKNOWN" },
                priceFact = com.lifecyclebot.engine.truth.TokenFacts.snapshotFact(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.PRICE_USD),
                capFact = com.lifecyclebot.engine.truth.TokenFacts.snapshotFact(ts, com.lifecyclebot.engine.truth.TokenFacts.Field.MCAP_USD),
            )
        } catch (_: Throwable) { null }
        // V5.0.7087 §THE WRITE-BACK IS GONE, AND IT WAS THE POISON.
        //
        // This block used to copy TokenMetricsAuthority7069's substituted price
        // into ts.lastPrice and stamp "+MCAP_IDENTITY_7069" onto the source. That
        // is the tag on every absurd row in the operator's 5.0.7082 report, and
        // the write-back is what made a ONE-TICK bad market cap permanent:
        // ts.lastMcap corrected itself seconds later (§4481 reads entryMcap ==
        // currentMcap == 675220, mcapGain=0.0) but the invented 0.8224 price had
        // already been persisted, so every later reader saw a 1211x no feed had
        // ever reported.
        //
        // 7069 no longer substitutes anything — it classifies and returns the
        // provider's price untouched — so there is nothing to write back and the
        // block is deleted rather than left inert. TS_LAST_PRICE_REPAIRED_7069
        // is retired with it; its absence from the next report is the acceptance
        // test for this build.

        val livePrice = ts.lastPrice.takeIf { it > 0 && it.isFinite() }
        val pos = ts.position

        // V5.0.7270 §A_FABRICATED_ENTRY_CANNOT_BOOK_A_LOSS_OR_A_GAIN.
        //
        // Operator 5.0.7267: INJ entered at $8,520.15 and WLFI at $2.26 — the
        // 7089 chain-supply seed applied to a global market cap (see the
        // §7270 note at the seed). The first corroborated live quote then reads
        // −97.5% against that entry ("WLFI raw=-97.5 exec=0.0
        // src=FANOUT_CORROBORATED_7088_x2"). Until 7268 the 6895 cross-basis
        // refusal held such positions at 0%; 7268 lets a corroborated quote
        // through, which is right for a real mark and wrong for a fabricated
        // entry — it would fire a catastrophic stop on a loss nobody took.
        //
        // A seeded, non-pump-mint entry whose corroborated live mark sits more
        // than 5x away in either direction has an invalid basis, not a move.
        // Neutral 0% is returned (6895's own doctrine) and the position is
        // counted so it can be closed or rebased by an authority that owns
        // accounting, which this function does not. The seed itself is fixed
        // at intake in the same build, so this guard covers positions opened
        // before it.
        if (livePrice != null && pos.isOpen && pos.isPaperPosition && pos.entryPrice > 0.0 &&
            // V5.0.7280 — the seed's own label, or the old shared label on a
            // mint with no curve evidence (key or suffix).
            com.lifecyclebot.engine.truth.EntryBasisSeed7280.isCapDerived(pos.entryPriceSource, ts.mint) &&
            ts.lastPriceSource.contains("FANOUT_CORROBORATED", ignoreCase = true)
        ) {
            val ratio7270 = livePrice / pos.entryPrice
            if (!ratio7270.isFinite() || ratio7270 > 5.0 || ratio7270 < 0.2) {
                try {
                    PipelineHealthCollector.labelInc("ENTRY_BASIS_SEED_INVALID_7270")
                    if (ForensicEmitRateLimiter6356.shouldEmit("ENTRY_BASIS_SEED_INVALID_7270", ts.mint.take(10))) {
                        ForensicLogger.lifecycle(
                            "ENTRY_BASIS_SEED_INVALID_7270",
                            "mint=${ts.mint.take(10)} sym=${ts.symbol} entry=${pos.entryPrice} live=$livePrice " +
                                "ratio=${"%.4g".format(ratio7270)} src=${ts.lastPriceSource} " +
                                "action=hold_at_entry_basis_seeded_from_global_cap_over_chain_supply",
                        )
                    }
                } catch (_: Throwable) {}
                return pos.entryPrice
            }
        }

        // ═══════════════════════════════════════════════════════════════
        // V5.0.6052 — ROUTE-LOCK DOCTRINE (operator mandate)
        // V5.0.6054 — SYNTHETIC-SOURCE BYPASS + SELF-HEAL
        // ═══════════════════════════════════════════════════════════════
        // For LIVE positions: reads must respect entryPriceSource. When
        // the tick arriving in ts.lastPriceSource does NOT match the
        // route the position was bought on, the price is advisory only.
        // Prefer the most recent on-route tick (cached on the position).
        // If no fresh on-route tick, return entryPrice so exit gates see
        // a neutral 0% PnL rather than a phantom drop from an alt source.
        //
        // 6054: if entryPriceSource is a SYMBOLIC/RECOVERY label (e.g.
        // LIVE_PROOF_COST_BASIS, RESTORED_LIVE_BASIS_UNKNOWN,
        // WALLET_REHYDRATE_BASIS_UNKNOWN, SYNTH_COST_DIV_QTY, UNKNOWN),
        // it can never match any real tick source — the position had no
        // authoritative entry route to lock to. Skip route-lock entirely
        // and let the position ride live ticks. The FIRST real on-route
        // tick self-heals entryPriceSource to that real source, so from
        // then on route-lock protects normally.
        //
        // Paper positions and positions with blank entry source are
        // unaffected — they fall through to the existing rebase logic.
        if (livePrice != null && pos.isOpen && !pos.isPaperPosition &&
            pos.entryPriceSource.isNotBlank() &&
            ts.lastPriceSource.isNotBlank() &&
            isRealPriceSource(pos.entryPriceSource)) {
            // V5.0.7166 — same BASIS, not same label. A provider rotation
            // inside one basis is not an off-route tick.
            if (sameBasis7166(pos.entryPriceSource, ts.lastPriceSource)) {
                // On-route tick — cache as the live source of truth for
                // future off-route reads.
                pos.lastRoutePrice = livePrice
                pos.lastRoutePriceTs = System.currentTimeMillis()
            } else {
                pos.routeLockRejects += 1
                val onRouteAgeMs = System.currentTimeMillis() - pos.lastRoutePriceTs
                if (pos.lastRoutePrice > 0.0 && onRouteAgeMs < ROUTE_LOCK_MAX_STALENESS_MS) {
                    if (pos.routeLockRejects % 20L == 1L) {
                        ErrorLogger.warn("Executor",
                            "🔒 ROUTE_LOCK_REJECT ${ts.symbol}: tick source ${ts.lastPriceSource} " +
                            "!= entry ${pos.entryPriceSource} — using cached on-route price " +
                            "${pos.lastRoutePrice} (age=${onRouteAgeMs}ms rejects=${pos.routeLockRejects})")
                    }
                    return pos.lastRoutePrice
                } else if (pos.entryPrice > 0.0) {
                    // V5.0.6261 — ASYMMETRIC ROUTE-LOCK RELIEF. Prior behavior
                    // returned entryPrice unconditionally when the on-route
                    // cache was stale, silently masking real price movement.
                    // Op-report V5.0.6260 caught VORF stuck at +62% profit
                    // that the WS tick was reporting but the poll-source
                    // route lock hid — RAPID_INSTANT_PROFIT_CAPTURE_4301 fired
                    // 10+ times and PARTIAL_BLOCKED_BELOW_BREAKEVEN killed
                    // every attempt because pnl computed as 0. The safety
                    // intent of route-lock is preventing PHANTOM LOSSES
                    // (spoofed downwards ticks from a bad feed) — a phantom
                    // PROFIT is far less dangerous because the sell tx itself
                    // proves it. So when the off-route tick shows a PROFIT
                    // (livePrice > entryPrice) we pass it through; losses
                    // still get entryPrice-locked. This unlocks the profit
                    // capture path without opening the phantom-loss surface.
                    if (livePrice > pos.entryPrice) {
                        if (pos.routeLockRejects % 20L == 1L) {
                            ErrorLogger.warn("Executor",
                                "🔓 ROUTE_LOCK_PROFIT_PASSTHROUGH_6261 ${ts.symbol}: off-route tick " +
                                "${ts.lastPriceSource} shows +${"%.1f".format((livePrice - pos.entryPrice) / pos.entryPrice * 100.0)}% " +
                                "vs entry ${pos.entryPriceSource}=${pos.entryPrice}; letting profit tick through " +
                                "(rejects=${pos.routeLockRejects})")
                        }
                        try { PipelineHealthCollector.labelInc("ROUTE_LOCK_PROFIT_PASSTHROUGH_6261") } catch (_: Throwable) {}
                        return livePrice
                    }
                    if (offRouteLossCorroborated7759(ts.mint, livePrice, pos.entryPrice, onRouteAgeMs)) return livePrice
                    if (pos.routeLockRejects % 20L == 1L) {
                        ErrorLogger.warn("Executor",
                            "🔒 ROUTE_LOCK_STALE ${ts.symbol}: tick source ${ts.lastPriceSource} " +
                            "!= entry ${pos.entryPriceSource}, no fresh on-route price " +
                            "(age=${onRouteAgeMs}ms) — returning entryPrice ${pos.entryPrice}")
                    }
                    return pos.entryPrice
                }
                // No fresh cache AND no entryPrice → nothing safe to return.
                // Fall through; upstream fallbacks will handle it.
            }
        } else if (livePrice != null && pos.isOpen && !pos.isPaperPosition &&
                   ts.lastPriceSource.isNotBlank() &&
                   !isRealPriceSource(pos.entryPriceSource) &&
                   isRealPriceSource(ts.lastPriceSource)) {
            // V5.0.6054 — SELF-HEAL. Position was stamped with a symbolic
            // basis (LIVE_PROOF_COST_BASIS / RESTORED / WALLET_REHYDRATE / etc)
            // that no live tick will ever match. First real on-route tick
            // upgrades the position to that source so route-lock can start
            // working normally.
            val old = pos.entryPriceSource
            ts.position = pos.copy(
                entryPriceSource = ts.lastPriceSource,
                lastRoutePrice = livePrice,
                lastRoutePriceTs = System.currentTimeMillis(),
            )
            ErrorLogger.warn("Executor",
                "🩹 ROUTE_LOCK_SELF_HEAL ${ts.symbol}: entryPriceSource $old → ${ts.lastPriceSource} " +
                "(first real tick, price=$livePrice)")
        }

        // ═══════════════════════════════════════════════════════════════
        // V5.0.6895 §PAPER_HAD_NO_BASIS_PROTECTION_AT_ALL
        // ═══════════════════════════════════════════════════════════════
        // Two gates below combine to leave paper positions completely
        // unguarded against a basis switch:
        //   * route-lock (above) is gated on `!pos.isPaperPosition`
        //   * the V5.9.744 rebase (below) is gated on
        //     `pos.positionId.isBlank()` (V5.0.6636, "immutable canonical
        //     fills never rebase") — and EVERY canonical position has a
        //     positionId, so that rebase cannot fire on anything real.
        // The mechanism built to fix pump.fun-BC -> AMM basis switches has
        // therefore been inert, and paper had no fallback.
        //
        // Operator 5.0.6892 is what that costs:
        //   PARTIAL_SELL EaxKqb sol=1.954085 pnl=+1.941522 cost=0.0125
        //     -> +15,532% booked, then the remainder closed at pnl=-0.037
        //   QUALITY  W/L=5/21  mu=+3170.2%
        //   BLUECHIP W/L=7/14  mu=+6537.9%
        // You cannot average +6537% on a 33% win rate unless individual rows
        // are astronomically wrong. Those rows are entry priced on the
        // bonding-curve basis (mcap/1B) against a mark priced on the AMM
        // basis. The gain is arithmetic, not economic — and it is banked as
        // real paper cash by partial_25pct, then taught to the tactic
        // switcher, the lane damper, the forward-outcome model and the policy
        // head as evidence that QUALITY prints money. That is why the bot
        // keeps loading QUALITY while its true EV is -28.75%/trade.
        //
        // 6636 is right that a canonical entry price must never be mutated.
        // So this does not rebase anything: when the mark is not comparable
        // to the entry, it REFUSES the mark, exactly as route-lock already
        // does for live. Fresh on-route price if we have one, else entryPrice
        // (neutral 0%), which is the same doctrine live has had since 6052.
        //
        // The discriminator is a SOURCE CHANGE, not magnitude. A genuine
        // 10x-1000x runner on a stable source is untouched — that doctrine is
        // never negotiable (V5.9.1358). Only a cross-source jump outside the
        // band is treated as a basis artefact, because a basis switch appears
        // in one discontinuous tick while a real runner climbs through
        // intermediate prices on the same feed.
        //
        // NOTE on direction: V5.0.6261 lets an off-route PROFIT through for
        // LIVE, reasoning that the sell tx itself proves it. Paper has no sell
        // tx — a phantom profit there is booked straight into cash and into
        // every learner. In paper a phantom gain is therefore MORE dangerous
        // than a phantom loss, so both directions are refused.
        if (livePrice != null && pos.isOpen && pos.isPaperPosition &&
            pos.entryPrice > 0.0 &&
            pos.entryPriceSource.isNotBlank() && ts.lastPriceSource.isNotBlank() &&
            isRealPriceSource(pos.entryPriceSource) && isRealPriceSource(ts.lastPriceSource)) {
            // V5.0.7166 — same BASIS, not same label. 6895's discriminator is
            // a basis switch (bonding curve -> AMM), which is what this asks
            // now; two AMM feeds disagreeing is 7059's job, immediately below.
            if (sameBasis7166(pos.entryPriceSource, ts.lastPriceSource)) {
                // On-basis tick — cache it so a later cross-source read has
                // something truthful to fall back to.
                pos.lastRoutePrice = livePrice
                pos.lastRoutePriceTs = System.currentTimeMillis()
                // V5.0.6907 — the basis is comparable again, so clear the
                // refusal stamp immediately instead of waiting for it to age
                // out. A position that recovers a matching feed must be
                // priceable on this very tick; the doctrine is "don't disable,
                // re-educate", and the lifetime counter above still preserves
                // the history for the learning exclusion.
                pos.markRefusedAtMs6907 = 0L
                // V5.0.7017 — the unpriceable RUN ends here too, so every
                // surface that reads these stamps sees the position recover on
                // this very tick rather than on some later sweep.
                pos.markRefusedSinceMs7017 = 0L
                // V5.0.7017 §BACKFILL_THE_ENTRY_BASIS_WHILE_WE_ARE_ON_IT.
                //
                // This branch is the one place in the app that KNOWS the tick
                // and the entry share a basis. That makes supply recoverable —
                // supply = mcap / price — and therefore makes the entry's own
                // market cap recoverable as entryPrice x supply, even for a
                // position that opened without one recorded.
                //
                // Why bother: reconciling a later cross-source mark needs the
                // entry market cap, and a position that never had one is the
                // last remaining way to be permanently unpriceable. Captured
                // once and never overwritten, because the first on-basis
                // observation is the closest one to the entry.
                if (pos.entryMcapBackfilled7017 <= 0.0 &&
                    pos.entryPrice > 0.0 && livePrice > 0.0 && ts.lastMcap > 0.0
                ) {
                    val supply7017 = ts.lastMcap / livePrice
                    val derived7017 = pos.entryPrice * supply7017
                    if (derived7017.isFinite() && derived7017 > 0.0) {
                        pos.entryMcapBackfilled7017 = derived7017
                        try {
                            PipelineHealthCollector.labelInc("ENTRY_MCAP_BACKFILLED_7017")
                        } catch (_: Throwable) {}
                    }
                }
                // V5.0.7059 §THE_SAME_SOURCE_TICK_IS_THE_ONE_NOBODY_CHECKS.
                //
                // Everything 6895 and 7017 built — the band, the reconciler,
                // the refusal, the repair — lives in the `else` arm below, i.e.
                // it runs ONLY when the tick's source differs from the entry's.
                // A tick from the SAME source has, until this build, been
                // cached and served with no cross-check of any kind. Matching
                // provenance was being read as proof of correctness, and it is
                // not: a provider that starts dividing by the wrong supply, or
                // quoting a new pool under its old name, reports a wrong price
                // under exactly the right label.
                //
                // That is the operator's F9CBDp ladder. Four partial rungs,
                // market cap flat at $3,146 across all of them, ~79 SOL of
                // proceeds booked against ~0.089 SOL of basis. Every rung had
                // the market cap that disproves it sitting on the same
                // TokenState, and nothing on this path ever looked at it.
                //
                // So look at it. Market cap is basis-independent — supply
                // cancels — so entryPrice x (curMcap / entryMcap) places this
                // tick on the position's own basis exactly. When the two
                // corroborate, the raw tick is served untouched, which is every
                // genuine runner: a real move carries price and market cap
                // together and CanonicalMarkResolution7059 stays silent through
                // all 1000x of it. Only when they disagree by more than 3x does
                // the invariant quantity win — and then it is a repair, because
                // the two cannot both be describing the same token.
                //
                // Note the backfill immediately above makes this self-
                // consistent on a position's FIRST same-source tick: the entry
                // market cap is derived from this very price, so mcapImplied
                // reduces to livePrice and the comparison is an identity. The
                // check can only bite once the relationship between the two
                // reported numbers has actually broken.
                val curMcap7059 = ts.lastMcap
                // V5.0.7268 — a cap that has not been written since the price
                // moved cannot disprove the price. On 7267, with every cap
                // source down, this arm replaced live +31..+147% quotes with
                // entryPrice x (flatCap / entryCap) = entryPrice, 918 times,
                // and the exit engine read 0% on four runners. When the cap is
                // stale the raw tick is served and the reconciler is not asked.
                val capStale7268 = try {
                    com.lifecyclebot.engine.truth.TokenMetricsAuthority7069.capStale7268(ts.mint)
                } catch (_: Throwable) { false }
                if (capStale7268) {
                    try { PipelineHealthCollector.labelInc("MARK_MCAP_RECONCILE_SKIPPED_CAP_STALE_7268") } catch (_: Throwable) {}
                }
                val mark7059 = if (capStale7268) null else try {
                    com.lifecyclebot.engine.truth.CanonicalMarkResolution7059
                        .resolve(pos, livePrice, curMcap7059)
                } catch (_: Throwable) { null }
                if (mark7059 != null && mark7059.usable &&
                    mark7059.provenance == com.lifecyclebot.engine.truth
                        .CanonicalMarkResolution7059.Provenance.MCAP_RECONCILED
                ) {
                    try {
                        com.lifecyclebot.engine.truth.CanonicalMarkResolution7059
                            .noteCorrection(ts.mint, ts.symbol, mark7059, "getActualPrice/same_source")
                    } catch (_: Throwable) {}
                    // Repair the cached fields as well as the return value.
                    // V5.0.7046 learned this the hard way: 7017 fixed only what
                    // it returned and left ts.lastPrice holding the number it
                    // had just disproved, so every surface reading the field
                    // directly drew the wrong figure with full confidence.
                    pos.lastRoutePrice = mark7059.price
                    pos.lastRoutePriceTs = System.currentTimeMillis()
                    try {
                        // V5.0.8552 — a basis repair corrects the held observation (TokenFacts.correctPrice keeps its time)
                        // Provider stays as the prefix so
                        // MarkAuthorityIntegrityGate6496's prefix whitelist
                        // still matches (the 7046 regression, fixed in 7048);
                        // the transform is appended, and substringBefore keeps
                        // it idempotent across repeated repairs.
                        val base7059 = ts.lastPriceSource
                            .substringBefore("+MCAP_RECONCILED_7059")
                            .takeIf { it.isNotBlank() } ?: "RECONCILED"
                        com.lifecyclebot.engine.truth.TokenFacts.correctPrice(ts, mark7059.price, "$base7059+MCAP_RECONCILED_7059")
                        PipelineHealthCollector.labelInc("TS_LAST_PRICE_REPAIRED_7059")
                    } catch (_: Throwable) {}
                    return mark7059.price
                }
            } else {
                val ratio6895 = livePrice / pos.entryPrice
                val outOfBand6895 = !ratio6895.isFinite() ||
                    ratio6895 > CROSS_BASIS_MAX_RATIO_6895 ||
                    ratio6895 < (1.0 / CROSS_BASIS_MAX_RATIO_6895)
                if (outOfBand6895) {
                    // V5.0.7017 §NO_POSITION_SHOULD_EVER_GO_UNPRICEABLE.
                    //
                    // Operator: "no position should ever go unpriceable. ever."
                    //
                    // Before refusing, TAKE THE MEASUREMENT. Price-per-token is
                    // basis-dependent, which is why the tick above is
                    // incomparable — but market cap is not. Supply cancels, so
                    // a tick from any source that reports a market cap can be
                    // placed exactly on this position's own entry basis:
                    //
                    //     entryPrice x (currentMcap / entryMcap)
                    //
                    // No supply, no decimals, no knowledge of which venue
                    // either side quotes. Exact, not approximate, and immune to
                    // the whole class of defect that produced this refusal —
                    // V5.0.7016's pump.fun bug corrupted the derived price by
                    // 10^decimals while `usd_market_cap` stayed correct, so
                    // this path would have kept every affected position
                    // priceable straight through it.
                    //
                    // Only when BOTH market caps are unavailable is the mark
                    // genuinely unknown, and only then do we fall through to
                    // the refusal below.
                    val curMcap7017 = ts.lastMcap
                    val reconciled7017 = try {
                        com.lifecyclebot.engine.truth.MarkBasisReconciler7017
                            .reconcileForPosition(pos, curMcap7017)
                    } catch (_: Throwable) { 0.0 }
                    if (reconciled7017 > 0.0 && reconciled7017.isFinite()) {
                        try {
                            com.lifecyclebot.engine.truth.MarkBasisReconciler7017.note(
                                mint = ts.mint, symbol = ts.symbol,
                                entryPrice = pos.entryPrice,
                                entryMcap = com.lifecyclebot.engine.truth.MarkBasisReconciler7017.entryMcapOf(pos),
                                currentMcap = curMcap7017,
                                rawTick = livePrice, reconciledPx = reconciled7017,
                                refusals = pos.crossBasisRefusals6895 + 1,
                            )
                        } catch (_: Throwable) {}
                        // The position is PRICEABLE, so nothing about it is
                        // refused: no refusal stamp, no refusal counter, and
                        // the reconciled mark is cached as the on-route price
                        // so a later gap has something truthful to hold.
                        // Clearing the 6907 stamps is what lets every surface
                        // that reads them — OpenPnlSanity, the exit feed —
                        // treat this position as priced again on this tick.
                        pos.lastRoutePrice = reconciled7017
                        pos.lastRoutePriceTs = System.currentTimeMillis()
                        pos.markRefusedAtMs6907 = 0L
                        pos.markRefusedSinceMs7017 = 0L
                        // V5.0.7046 §ONE_PRICE_PER_TOKEN — repair the field too.
                        //
                        // 7017 fixed this function's RETURN VALUE and pos
                        // .lastRoutePrice and stopped there, leaving ts.lastPrice
                        // holding the tick we just proved incomparable. Every
                        // surface that reads the field directly — the Open
                        // Positions rows above all — then drew that number with
                        // full confidence. The operator's 5.0.7044 screen:
                        //
                        //   WOTF +99785.5%   entry 0.0101505  rawTick 10.138878
                        //   header  18.706◎ at risk  ·  +5547.0532◎ unrealized
                        //
                        // against a canonical unrealized of 0.6795 SOL. The tick
                        // is curMcap/1e6 while the entry was priced mcap/1e9 —
                        // exactly 1000x — and CanonicalCapitalAuthority6450 was
                        // right the whole time because 6604 quarantines the mark
                        // at cost basis (2921 times in a 385s session).
                        //
                        // So before 7017 these positions read "unpriceable"; after
                        // it they read confidently and enormously wrong. That is
                        // worse, and it is the reason this write exists. Inside
                        // this branch the raw tick is ALREADY PROVEN out of band
                        // by 6895, so replacing it with the on-basis reconstruction
                        // is strictly a repair — never a guess, and never applied
                        // to a tick that passed.
                        //
                        // Source-stamped like every other writer (V5.9.744), so
                        // the provenance says which path produced the number
                        // rather than inheriting the rejected tick's label. A
                        // later poll may overwrite this with another bad tick;
                        // this runs again and repairs it again, and the counter
                        // says how often, which is the measurement that tells us
                        // whether the upstream unit bug is still live.
                        try {
                            // V5.0.8552 — a basis repair corrects the held observation (TokenFacts.correctPrice keeps its time)
                            // V5.0.7048 — KEEP THE PROVIDER IN THE PROVENANCE.
                            //
                            // 7046 stamped a flat "MARK_BASIS_RECONCILED_7046".
                            // MarkAuthorityIntegrityGate6496 canonicalises the
                            // source by PREFIX (line 176) and whitelists seven
                            // provider names, so a flat tag canonicalised to
                            // itself, matched nothing, and every repaired mark
                            // came back SOURCE_NOT_WHITELISTED —
                            // MARK_AUTHORITY_GATE_BLOCKED_6496 fired 94 times in
                            // a 241s session with provenance=AUTHORITATIVE and a
                            // real pool. I fixed the number and broke its
                            // paperwork.
                            //
                            // The provider is still the honest answer to "where
                            // did this come from": the market cap driving the
                            // reconstruction is that provider's own reading. So
                            // keep its name as the prefix and append the
                            // transform, which satisfies the prefix whitelist
                            // AND leaves the rebase visible. The substringBefore
                            // keeps it idempotent across repeated repairs.
                            val base7048 = ts.lastPriceSource
                                .substringBefore("+RECONCILED_7046")
                                .takeIf { it.isNotBlank() } ?: "RECONCILED"
                            com.lifecyclebot.engine.truth.TokenFacts.correctPrice(ts, reconciled7017, "$base7048+RECONCILED_7046")
                            PipelineHealthCollector.labelInc("TS_LAST_PRICE_REPAIRED_7046")
                        } catch (_: Throwable) {}
                        return reconciled7017
                    }

                    val onRouteAge6895 = System.currentTimeMillis() - pos.lastRoutePriceTs
                    val fallback6895 = if (pos.lastRoutePrice > 0.0 && onRouteAge6895 < ROUTE_LOCK_MAX_STALENESS_MS) {
                        pos.lastRoutePrice
                    } else pos.entryPrice
                    pos.crossBasisRefusals6895 += 1
                    // V5.0.6907 — publish the refusal as a fact every other
                    // surface can read. Until now this decision lived only
                    // inside this function: the engine served entryPrice and
                    // correctly saw 0%, while OpenPnlSanity re-asked the same
                    // question with its own 51x band, approved the raw tick,
                    // and painted +4290% on the position card. One decision,
                    // one writer, one timestamp.
                    pos.markRefusedAtMs6907 = System.currentTimeMillis()
                    // V5.0.7017 — open the run on the FIRST refusal only, so
                    // the stamp measures how long this position has been
                    // unpriceable rather than how recently it was refused.
                    if (pos.markRefusedSinceMs7017 <= 0L) {
                        pos.markRefusedSinceMs7017 = pos.markRefusedAtMs6907
                    }
                    if (pos.crossBasisRefusals6895 % 20L == 1L) {
                        try {
                            PipelineHealthCollector.labelInc("PAPER_CROSS_BASIS_MARK_REFUSED_6895")
                            ForensicLogger.lifecycle(
                                "PAPER_CROSS_BASIS_MARK_REFUSED_6895",
                                "mint=${ts.mint.take(10)} sym=${ts.symbol} " +
                                    "entrySrc=${pos.entryPriceSource} tickSrc=${ts.lastPriceSource} " +
                                    "entry=${pos.entryPrice} tick=$livePrice ratio=${"%.4g".format(ratio6895)} " +
                                    "band=$CROSS_BASIS_MAX_RATIO_6895 served=$fallback6895 " +
                                    "refusals=${pos.crossBasisRefusals6895} " +
                                    "action=refuse_incomparable_mark_do_not_book_or_learn",
                            )
                        } catch (_: Throwable) {}
                    }
                    return fallback6895
                }
            }
        }

        // Detect source-basis switch on an open position.
        // Three conditions must ALL hold:
        //   (a) we have a live price,
        //   (b) the position is open with a real entryPrice,
        //   (c) the source at entry differs from current source, AND
        //   (d) we haven't already rebased once.
        // V5.9.747 — LIVE POSITIONS NEVER REBASE.
        // Operator report: 'live buys have gone weird. very messy.'
        // Root cause: V5.9.744 rebase fires on ANY position when the price
        // source changes from entry source. But LIVE positions have a real
        // on-chain entry price from the Jupiter swap (SOL paid / tokens
        // received) — that's ground truth. Rebasing that based on off-chain
        // mcap pivots produces a fictional entry price, which then breaks
        // displayed PnL, SL/TP triggers, partial-sell levels, and exit gates
        // for the entire life of the live position. The rebase was designed
        // for PAPER positions where the entry was a synthesized quote (and
        // therefore vulnerable to basis switches at graduation). Gate the
        // rebase block on isPaperPosition so live entries stay sacred.
        if (livePrice != null && pos.isOpen && pos.entryPrice > 0 &&
            pos.isPaperPosition &&  // V5.9.747 — live positions never rebase
            pos.positionId.isBlank() && // V5.0.6636 — immutable canonical fills never rebase in a shadow store
            !pos.priceBasisRescaled &&
            pos.entryPriceSource.isNotBlank() &&
            ts.lastPriceSource.isNotBlank() &&
            pos.entryPriceSource != ts.lastPriceSource) {

            // The ratio between the entry's basis price and the new source's
            // price ON THE SAME MOMENT (we approximate with the first cross-
            // source tick we see) is the multiplicative rescale factor.
            // Concretely: if entry was on PUMP_FUN_BC at $0.000003 (mcap/1B)
            // and DexScreener WS just reported $0.00012 for the same token at
            // graduation moment, the BC-basis equivalent of the new price
            // is what we want entryPrice scaled INTO so PnL = livePrice/scaled-
            // entryPrice reflects real percent change post-graduation.
            //
            // Without a synchronized cross-source quote (which we don't have),
            // the most honest default is to NOT rescale on the very first
            // post-switch tick and instead use ts.history's most recent
            // candle on the NEW source as the rescale pivot. Pump.Fun
            // graduation always produces a fresh Raydium pool price; that
            // first new-source candle is the pivot.
            val newSourceCandle = ts.history.lastOrNull { c ->
                c.priceUsd > 0 && c.priceUsd.isFinite()
            }
            if (newSourceCandle != null && newSourceCandle.priceUsd > 0) {
                // Rescale factor: how much did the basis itself change?
                // Best proxy available: the ratio of MCAP at entry to MCAP now,
                // which is invariant across supply-assumption changes (mcap is
                // dollar-denominated, not per-token).
                val entryMcap = pos.entryMcap.takeIf { it > 0 }
                val currentMcap = ts.lastMcap.takeIf { it > 0 } ?: newSourceCandle.marketCap.takeIf { it > 0 }
                if (entryMcap != null && currentMcap != null && currentMcap > 0) {
                    // Equivalent entry price on the NEW basis is whatever
                    // entryPrice would have been if we had measured it via
                    // the new source's per-token price at the same mcap level.
                    // = livePrice * (entryMcap / currentMcap)
                    val rebasedEntry = livePrice * (entryMcap / currentMcap)
                    if (rebasedEntry > 0 && rebasedEntry.isFinite()) {
                        val factor = rebasedEntry / pos.entryPrice
                        if (factor.isFinite() && factor > 0 && factor < 1e9) {
                            // V5.0.6500 — SOURCE FIX: invariant preservation.
                            // Pre-6500 rebase multiplied entryPrice by
                            // `factor` but LEFT qtyToken unchanged. That
                            // silently inflates the qty × entryPrice
                            // notional by exactly `factor` — the source
                            // of compassSOL 6710 × $112 = $752K phantom
                            // equity on a $5 paper buy. Correct behaviour:
                            // scale qtyToken inversely so
                            //   qty' × entryPrice' = (qty/factor) × (entryPrice×factor)
                            //                      = qty × entryPrice
                            //                      = original notional  ✓
                            // Additionally cap the factor at 100× — any
                            // rebase larger than that comes from a
                            // corrupted quote (pump.fun BC mcap/1B basis
                            // at buy vs Raydium USD basis after grad).
                            // Those positions are quarantined instead
                            // of rebased.
                            val CAP_FACTOR = 100.0
                            val factorOutOfBand = factor > CAP_FACTOR || factor < (1.0 / CAP_FACTOR)
                            if (factorOutOfBand) {
                                try {
                                    ForensicLogger.lifecycle(
                                        "PRICE_BASIS_REBASE_REJECTED_INVARIANT_6500",
                                        "mint=${ts.mint.take(10)} sym=${ts.symbol} factor=${"%.4g".format(factor)} cap=$CAP_FACTOR action=quarantine",
                                    )
                                    PipelineHealthCollector.labelInc("PRICE_BASIS_REBASE_REJECTED_INVARIANT_6500")
                                } catch (_: Throwable) {}
                                try {
                                    com.lifecyclebot.engine.truth.QuantityInvariantAuthority6500
                                        .markInvariantBroken(ts.mint, "REBASE_FACTOR_OUT_OF_BAND_$factor")
                                } catch (_: Throwable) {}
                                // Mark as rescaled so we don't loop; but
                                // do NOT actually rebase.
                                ts.position = pos.copy(priceBasisRescaled = true)
                            } else {
                                val newQty = pos.qtyToken / factor
                                ErrorLogger.warn("Executor",
                                    "🔄 PRICE_BASIS_REBASE ${ts.symbol}: source ${pos.entryPriceSource}→${ts.lastPriceSource} " +
                                    "| entry ${pos.entryPrice}→${rebasedEntry} (×${"%.4g".format(factor)}) " +
                                    "| qty ${pos.qtyToken}→${newQty} (÷factor, invariant preserved) " +
                                    "| mcap ${entryMcap}→${currentMcap} | live ${livePrice}")
                                ts.position = pos.copy(
                                    entryPrice = rebasedEntry,
                                    qtyToken = newQty,
                                    highestPrice = pos.highestPrice * factor,
                                    lowestPrice = if (pos.lowestPrice > 0) pos.lowestPrice * factor else 0.0,
                                    lastTopUpPrice = if (pos.lastTopUpPrice > 0) pos.lastTopUpPrice * factor else 0.0,
                                    priceBasisRescaled = true,
                                    priceBasisRescaleFactor = factor,
                                )
                            }
                        }
                    }
                } else {
                    // No mcap data → mark rescaled anyway so we don't loop
                    // every tick logging the same warning. The position will
                    // measure PnL on the new source's raw scale; any drift
                    // is bounded by the position's own size-cap from sizer.
                    ErrorLogger.warn("Executor",
                        "🔄 PRICE_BASIS_REBASE ${ts.symbol}: source ${pos.entryPriceSource}→${ts.lastPriceSource} " +
                        "| no mcap pivot available, accepting new-source price as-is (PnL may show one-time step)")
                    ts.position = pos.copy(priceBasisRescaled = true)
                }
            }
        }

        // After (possibly) rebasing, return the live price directly.
        if (livePrice != null) return livePrice

        // Fallback 1: latest candle price.
        val candlePrice = ts.history.lastOrNull()?.priceUsd?.takeIf { it > 0 && it.isFinite() }
        if (candlePrice != null) return candlePrice

        // Fallback 2: entry price (so callers see SOMETHING non-zero rather
        // than treating the eval as failed). Exit gates handle stale price
        // via their own time-since-update checks.
        val entryPrice = ts.position.entryPrice.takeIf { it > 0 && it.isFinite() }
        if (entryPrice != null) return entryPrice

        return 0.0
    }

    /**
     * One-shot self-heal for legacy positions whose stored entry/high/low prices
     * were written before the scaling fix. Without this, current normalized price
     * vs legacy raw entry price creates fake million-percent PnL swings.
     */
    private fun normalizePositionScaleIfNeeded(ts: TokenState) {
        val pos = ts.position
        if (!pos.isOpen) return
        // V5.0.6636 — this heuristic predates canonical raw lots. Mutating a
        // committed position's entry price without changing canonical truth
        // manufactures the projection mismatch shown in the operator's six
        // INVARIANT_BROKEN_6500 screenshots. Canonical positions are immutable;
        // only unlinked legacy projections may use this migration helper.
        if (pos.positionId.isNotBlank()) return

        val currentPrice = getActualPrice(ts)
        val entryPrice = pos.entryPrice
        if (currentPrice <= 0.0 || entryPrice <= 0.0 || !currentPrice.isFinite() || !entryPrice.isFinite()) return

        val ratio = entryPrice / currentPrice
        val absRatio = kotlin.math.abs(ratio)
        if (absRatio < 100.0) return

        val scale = detectPowerOfTenScale(absRatio)
        if (scale <= 1.0) return

        val divideStored = ratio > 1.0
        fun fix(v: Double): Double {
            if (v <= 0.0 || !v.isFinite()) return v
            return if (divideStored) v / scale else v * scale
        }

        ts.position = pos.copy(
            entryPrice = fix(pos.entryPrice),
            highestPrice = fix(pos.highestPrice),
            lowestPrice = fix(pos.lowestPrice),
            lastTopUpPrice = fix(pos.lastTopUpPrice),
        )

        if (normalizedPositionScale.putIfAbsent(ts.mint, true) == null) {
            val action = if (divideStored) "÷" else "×"
            ErrorLogger.warn(
                "Executor",
                "🛠 PRICE SCALE HEAL: ${ts.symbol} legacy position normalized ($action${scale.toLong()})"
            )
        }
    }

    /**
     * Background monitor helper. Uses normalized prices for recovery / rug checks
     * even when the rest of the strategy loop has not touched the token yet.
     */
    fun updatePositions(activeTokens: List<TokenState>) {
        val now = System.currentTimeMillis()

        activeTokens.forEach { ts ->
            normalizePositionScaleIfNeeded(ts)

            val currentPrice = getActualPrice(ts)
            val entryPrice = ts.position.entryPrice
            if (currentPrice <= 0.0 || entryPrice <= 0.0) return@forEach

            val pnlVerdict6038 = OpenPnlSanity.inspectPosition(ts.position, currentPrice, "Executor.active_hard_floor_6038/${ts.symbol}/${ts.mint.take(8)}", emit = true, mint = ts.mint)
            if (!pnlVerdict6038.ok) return@forEach
            val pnlPct = pnlVerdict6038.pnlPct
            if (pnlPct <= -33.0 && !RuggedContracts.isBlacklisted(ts.mint)) {
                ErrorLogger.warn("Executor", "🚨 RUG/STOP LOSS: ${ts.symbol} at ${pnlPct.toInt()}%")
                markForRecoveryScan(ts, pnlPct, "hard_floor")
                RuggedContracts.add(ts.mint, ts.symbol, pnlPct)
            }
        }

        recoveryCandidates.entries.removeIf { now - it.value.stopTime > RECOVERY_SCAN_WINDOW_MS }
    }

    private val normalizedPositionScale = ConcurrentHashMap<String, Boolean>()
    // V5.7.8: Track zero-balance sell retries — force close after 5 attempts
    private val zeroBalanceRetries = ConcurrentHashMap<String, Int>()

    // V5.0.4091 — SELL-SIDE SLIPPAGE ABORT (operator P0: rounds out the SL
    // safety story alongside V5.0.4090 entry liquidity floor). When Jupiter
    // returns a sell quote with priceImpactPct > SELL_SLIPPAGE_ABORT_PCT
    // (e.g. >25% impact on a thin/dying pool), defer the sell for one tick
    // and re-quote rather than broadcasting into a death-spiral. Per-mint
    // counter caps the retry at SELL_SLIPPAGE_ABORT_MAX so we never stick a
    // position permanently — if the pool stays thin after 2 retries, force-
    // proceed and accept whatever fill the pool can give (better to realize
    // the loss than carry a permanently-stuck position). Emergency exits
    // (RUG/HONEYPOT/SHUTDOWN/EMERGENCY/MAX_HOLD/STALE) bypass the abort
    // entirely — those MUST broadcast at any cost.
    private val SELL_SLIPPAGE_ABORT_PCT = 25.0
    private val SELL_SLIPPAGE_ABORT_MAX = 2
    private val sellSlippageAborts = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    private fun isEmergencySellReason(reason: String): Boolean {
        val r = reason.uppercase()
        val emergencyKeys = listOf("RUG", "HONEYPOT", "EMERGENCY", "SHUTDOWN", "PHANTOM", "STALE", "MAX_HOLD", "MUST_SELL", "CATASTROPHIC")
        // V5.0.7807 — B4: capital-preservation + structural emergencies (RAPID_CATASTROPHE_STOP,
        // liquidity_collapse, dev_dump, authority threat) accept poor price impact up to the
        // 50% cap instead of deferring on >25% impact (Field Manual L248).
        return emergencyKeys.any { r.contains(it) } ||
            com.lifecyclebot.engine.sell.ProtectiveExitClass7807.acceptsPoorImpact(reason)
    }

    private fun buildPriceVariants(rawPrice: Double, decimals: Int): List<Double> {
        if (!rawPrice.isFinite() || rawPrice <= 0.0) return emptyList()

        val variants = linkedSetOf<Double>()
        variants += rawPrice

        listOf(decimals, 6, 9).distinct().forEach { d ->
            if (d > 0) {
                val scaled = rawPrice / 10.0.pow(d.toDouble())
                if (scaled.isFinite() && scaled > 0.0) variants += scaled
            }
        }
        return variants.toList()
    }

    private fun scorePriceCandidate(candidate: Double, references: List<Double>, mcapUsd: Double): Double {
        if (!candidate.isFinite() || candidate <= 0.0) return Double.MAX_VALUE

        var score = 0.0

        if (candidate > 1_000_000.0) score += 500.0
        if (candidate < 1e-18) score += 500.0

        if (references.isNotEmpty()) {
            val minDistance = references
                .filter { it.isFinite() && it > 0.0 }
                .minOfOrNull { kotlin.math.abs(log10(candidate / it)) }
                ?: 0.0
            score += minDistance
        } else if (candidate > 10_000.0) {
            score += 5.0
        }

        if (mcapUsd in 1.0..30_000_000.0) {
            when {
                candidate < 1.0 -> score -= 0.25
                candidate > 1_000.0 -> score += 2.0
            }
        }

        if (mcapUsd > 0.0 && candidate >= mcapUsd * 0.25) {
            score += 50.0
        }

        return score
    }

    private fun detectPowerOfTenScale(value: Double): Double {
        if (!value.isFinite() || value <= 0.0) return 1.0

        val exponents = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12)
        var bestScale = 1.0
        var bestDistance = Double.MAX_VALUE

        for (exp in exponents) {
            val scale = 10.0.pow(exp.toDouble())
            val distance = kotlin.math.abs(log10(value / scale))
            if (distance < bestDistance) {
                bestDistance = distance
                bestScale = scale
            }
        }

        return if (bestDistance <= 0.25) bestScale else 1.0
    }

    private fun getTokenDecimals(ts: TokenState): Int {
        // V5.0.6311 — wallet-verified decimals FIRST. Set by
        // promoteVerifiedLiveBuy once the RPC returns the token account's
        // authoritative decimals. This is the only source that is ever
        // trustworthy on a fresh mint; every other path is heuristic.
        // V5.0.6670 §DECIMAL_SEED_AUTHORITY_ON_WALLET_HIT — every path that
        // reads verified decimals must also seed MintDecimalsAuthority6392
        // so BUY and SELL and MARK all converge on one integer scale.
        walletDecimalsByMint6311[ts.mint]?.takeIf { it >= 0 }?.let {
            try { com.lifecyclebot.engine.truth.MintDecimalsAuthority6392.resolveAndCache(ts.mint, it.coerceAtMost(18)) } catch (_: Throwable) {}
            return it
        }

        // V5.0.6330 — WADDLE root repair. Prefer the CanonicalTokenMap
        // decimals field (populated from token metadata / RPC on
        // hydration) over any reflection heuristic. This is what the
        // Solana chain says the mint's decimals are, not an inference
        // from a heuristic float division. Fixes the case where the
        // wallet cache hasn't populated yet on the very first sell/mark
        // and the executor otherwise silently fell into inferUiScaleFromTrade.
        ts.tokenMap.decimals?.takeIf { it >= 0 }?.let {
            // Warm the wallet cache too so downstream callers hit it
            // immediately rather than repeating this lookup.
            walletDecimalsByMint6311.putIfAbsent(ts.mint, it)
            try { com.lifecyclebot.engine.truth.MintDecimalsAuthority6392.resolveAndCache(ts.mint, it.coerceAtMost(18)) } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("TOKEN_DECIMALS_FROM_TOKEN_MAP_6330") } catch (_: Throwable) {}
            return it
        }

        val reflected = reflectInt(ts, "decimals", "tokenDecimals", "baseDecimals", "mintDecimals")
            ?: reflectInt(ts.meta, "decimals", "tokenDecimals", "baseDecimals")
            ?: reflectInt(ts.position, "decimals", "tokenDecimals")

        // V5.0.6670 §DECIMAL_SKEW_ROOT_AUTHORITY — operator dump Feb 2026:
        //   QTY_DECIMAL_SKEW_6309: 7GCihg buyQty=97.49 sellQty=9.826e+10
        //   kZbqhb buyQty=2073 sellQty=53.36   (skew learning quarantine=74)
        //
        //   BUY vs SELL journal legs called getTokenDecimals() → -1 at
        //   different times: BUY hit while ts.tokenMap.decimals was
        //   populated (say 6) so the qty was 97.49 tokens; by the time the
        //   SELL leg ran the reflection field had rotated out (fresh
        //   TokenState after a re-hydration) and getTokenDecimals returned
        //   -1, so rawTokenAmountToUiAmount fell into
        //   inferUiScaleFromTrade with a different priceUsd → picked a
        //   different scale → sell qty landed at 9.826e+10. Same mint,
        //   two decimal interpretations → phantom +0.368 SOL profits and
        //   +74 rows in the skew-learning quarantine.
        //
        //   MintDecimalsAuthority6392 already caches chain-resolved
        //   decimals across the process lifetime — that's the source
        //   DecimalIntegrityAuthority6405 reads first in its strict
        //   resolver, so BUY-side wallet verification writes there and
        //   SELL-side sees the same value. Consult it before falling
        //   to the inferUiScaleFromTrade heuristic. Warms the wallet
        //   cache and the ts.tokenMap.decimals too so subsequent BUY /
        //   SELL / MARK all converge on the same integer scale.
        val authority6670 = if (reflected == null) {
            try { com.lifecyclebot.engine.truth.MintDecimalsAuthority6392.get(ts.mint)?.takeIf { it in 0..24 } }
            catch (_: Throwable) { null }
        } else null
        if (authority6670 != null) {
            walletDecimalsByMint6311.putIfAbsent(ts.mint, authority6670)
            try { ts.tokenMap.decimals = authority6670 } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("TOKEN_DECIMALS_FROM_AUTHORITY_6670") } catch (_: Throwable) {}
            return authority6670
        }

        val resolved = reflected?.coerceAtLeast(0) ?: -1
        if (resolved < 0) {
            // No authoritative source found. Flag it so the WIN/LOSS
            // labeller downstream can classify this row as
            // PENDING_RECONCILIATION rather than training the brain on
            // a heuristic-derived qty. The heuristic still runs so the
            // buy can proceed on estimate, but learning is suppressed.
            try { PipelineHealthCollector.labelInc("TOKEN_DECIMALS_UNKNOWN_HEURISTIC_6330") } catch (_: Throwable) {}
        }
        return resolved
    }

    // V5.0.6311 — authoritative mint-decimals cache, populated by
    // promoteVerifiedLiveBuy from the wallet's token account. Persists for
    // the bot's lifetime so top-ups / partial sells / subsequent BUY
    // reconciles never fall to the inferUiScaleFromTrade heuristic even
    // when ts.meta / ts.position lose the reflection field.
    private val walletDecimalsByMint6311 = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun rawTokenAmountToUiAmount(
        ts: TokenState,
        rawAmount: Long,
        solAmount: Double = 0.0,
        priceUsd: Double = 0.0,
        explicitDecimals: Int? = null,
    ): Double {
        if (rawAmount <= 0L) return 0.0

        val scale = when {
            explicitDecimals != null && explicitDecimals >= 0 -> 10.0.pow(explicitDecimals.toDouble())
            getTokenDecimals(ts) >= 0 -> 10.0.pow(getTokenDecimals(ts).toDouble())
            solAmount > 0.0 && priceUsd > 0.0 -> inferUiScaleFromTrade(rawAmount, solAmount, priceUsd)
            else -> tokenScale(rawAmount)
        }

        return rawAmount.toDouble() / scale.coerceAtLeast(1.0)
    }

    private fun inferUiScaleFromTrade(rawAmount: Long, solAmount: Double, priceUsd: Double): Double {
        if (rawAmount <= 0L || solAmount <= 0.0 || priceUsd <= 0.0) return 1_000_000_000.0

        // V5.0.6310 — UNITS FIX (root cause of the "WADDLE" 1000× skew).
        // Historical impl computed `estimatedQty = solAmount / priceUsd`, but
        // `solAmount` is in SOL while `priceUsd` is USD per token. That left
        // an implicit ~$150 SOL/USD factor missing, so `estimatedQty` was
        // ~200× too small and the log10-nearest candidate scale landed
        // 100×–1000× off the real mint decimals. BUY leg then journaled
        // qty at the wrong scale; wallet-verify later promoted the correct
        // qty into ts.position, so the SELL leg journaled the correct qty
        // and the pipeline health audit saw a 10³× BUY↔SELL divergence,
        // which the AI learning brain read as fake "10× runner" wins.
        //
        // Fix: multiply through by the last-known SOL price so the units
        // resolve correctly:
        //   estimatedQty = (solAmount_SOL * solPrice_USDperSOL) / priceUsd_USDperToken
        //                = solNotionalUsd_USD / priceUsd_USDperToken
        //                = qty_tokens          ✔
        //
        // Safety fallback: if SOL price is unknown (< 50 USD, dead feed),
        // the old (buggy) formula is preserved to avoid a regression that
        // could crash-loop on cold boot before WalletManager warms up.
        // A canary log fires whenever the fallback is exercised so the
        // operator can grep CI/logcat and see it never happens in flight.
        val solPriceUsd = try { WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        val estimatedQty = if (solPriceUsd >= 50.0) {
            (solAmount * solPriceUsd) / priceUsd
        } else {
            try {
                ErrorLogger.warn(
                    "Executor",
                    "⚠ INFER_UI_SCALE_SOLPRICE_FALLBACK_6310 solPx=$solPriceUsd raw=$rawAmount solAmt=$solAmount pxUsd=$priceUsd — using pre-6310 buggy formula until SOL price warms"
                )
                PipelineHealthCollector.labelInc("INFER_UI_SCALE_SOLPRICE_FALLBACK_6310")
            } catch (_: Throwable) {}
            solAmount / priceUsd
        }
        if (!estimatedQty.isFinite() || estimatedQty <= 0.0) return 1_000_000_000.0

        val observedScale = rawAmount.toDouble() / estimatedQty
        val candidates = listOf(1.0, 10.0, 100.0, 1_000.0, 10_000.0, 100_000.0, 1_000_000.0, 10_000_000.0, 100_000_000.0, 1_000_000_000.0, 1_000_000_000_000.0)

        return candidates.minByOrNull { kotlin.math.abs(log10(observedScale / it)) } ?: 1_000_000_000.0
    }

    private fun resolveSellUnits(ts: TokenState, qty: Double, wallet: SolanaWallet? = null): Long {
        return resolveSellUnitsForMint(
            mint = ts.mint,
            qty = qty,
            wallet = wallet,
            fallbackDecimals = getTokenDecimals(ts).takeIf { it >= 0 }
        )
    }

    /**
     * V5.9.491 — ON-CHAIN REHYDRATE (last-resort).
     *
     * Operator: 'wrong the tokens are in my wallets' — the rapid-stop
     * monitor saw isOpen=true at filter time, but by the time
     * requestSell ran, ts.position was empty AND none of the sub-trader
     * stores (V5.9.475) had the mint. Result: ABORT — pos.isOpen=false
     * (qty=0.0) … with the actual tokens still sitting in the wallet.
     *
     * The original V5.9.475 rehydration only scanned 5 known sub-trader
     * stores. Anything bought via a different path (Markets lane, manual
     * deposit, an old build, an external wallet drop) is invisible to it.
     *
     * This helper is the FINAL safety net: if all sub-trader stores miss,
     * we read the live wallet's `getTokenAccountsWithDecimals()` for the
     * mint. If a non-zero balance exists, we stamp ts.position with that
     * qty so the sell pipeline can dump it. Entry price defaults to the
     * current observed price (so PnL math books at break-even — not
     * accurate, but the goal is GET THE BAG OUT, not journal precision).
     *
     * Returns true if a wallet-rehydrate occurred.
     */
    private fun rehydratePositionFromWallet(ts: TokenState, wallet: SolanaWallet?): Boolean {
        if (ts.position.qtyToken > 0.0) return false
        if (wallet == null) return false
        val mint = ts.mint
        val accounts = try {
            wallet.getTokenAccountsWithDecimalsBounded()
        } catch (e: Exception) {
            ErrorLogger.warn("Executor", "rehydrateFromWallet: getTokenAccounts failed: ${e.message}")
            return false
        }
        val entry = accounts[mint] ?: return false
        val qty = entry.uiDoubleForDisplay()
        if (entry.raw.signum() <= 0) return false
        // Best-effort entry price: current price if we have it, else 0
        // (which leaves entryPrice unchanged — caller can still compute
        // qty in lamports for the SELL since qtyToken is what matters).
        val entryPrice = ts.lastPrice.takeIf { it > 0.0 }
            ?: ts.history.lastOrNull()?.priceUsd
            ?: ts.position.entryPrice.takeIf { it > 0.0 }
            ?: 0.0
        synchronized(ts) {
            ts.position = ts.position.copy(
                qtyToken       = qty,
                // V5.0.3777 — do NOT synthesize SOL basis from USD/token price.
                // Wallet-only recovery has token proof but no spend proof; invented
                // costSol poisons PnL, thesis, and stop logic. Preserve existing
                // cost if known, otherwise leave 0 and mark entry source as basis-unknown.
                costSol        = ts.position.costSol.takeIf { it > 0.0 } ?: 0.0,
                entryPrice     = entryPrice.takeIf { it > 0.0 } ?: ts.position.entryPrice,
                entryTime      = if (ts.position.entryTime > 0L) ts.position.entryTime else System.currentTimeMillis(),
                isPaperPosition= false,  // wallet has on-chain tokens → live by definition
                pendingVerify  = false,
                entryPriceSource = ts.position.entryPriceSource.ifBlank { "WALLET_REHYDRATE_BASIS_UNKNOWN" },
            )
        }
        ErrorLogger.warn("Executor",
            "🩹 ON-CHAIN REHYDRATE [Wallet] ${ts.symbol} (${mint.take(8)}…): qty=$qty " +
            "(entryPrice=${entryPrice.takeIf { it > 0 } ?: "unknown"}) — " +
            "no sub-trader had this position; reading from wallet directly")
        return true
    }

    /**
     * V5.9.475 — POSITION-STORE REHYDRATION (P1 sell-kill fix).
     *
     * Operator-reported bug: 'nothing sell wise in the meme trader fires in
     * the host wallet. the transaction has never made it to that point.'
     *
     * Root cause: CashGenerationAI / ShitCoinTraderAI / QualityTraderAI /
     * BlueChipTraderAI / MoonshotTraderAI all keep positions in their OWN
     * private maps and do NOT write back to ts.position when they take
     * ownership. So when an auto-exit fires (Treasury TP, profit-lock,
     * normal exit, manual sell), the sell path checks
     * ts.position.isOpen → qtyToken=0 → returns ALREADY_CLOSED. The actual
     * Jupiter swap never gets called. Tokens stay in the host wallet
     * forever and the bot reports the position 'closed' with no PnL.
     *
     * This helper scans every sub-trader store. If any has the mint AND
     * ts.position is empty, we copy the cost basis + entry price + paper
     * flag back onto ts.position and synthesise qtyToken = entrySol /
     * entryPrice. After this, the isOpen guard passes and the sell flows
     * end-to-end through the existing live-sell pipeline (V5.9.467 RPC
     * rescue → V5.9.468 binding-order quote → V5.9.470/472 slippage
     * escalation → V5.9.474 forensics) just like a non-rehydrated sell.
     *
     * Returns true if a rehydration occurred. Safe to call repeatedly —
     * skips work if ts.position already has positive qty.
     */
    private fun rehydratePositionFromSubTraders(ts: TokenState): Boolean {
        // Already valid — nothing to do.
        if (ts.position.qtyToken > 0.0) return false

        val mint = ts.mint
        // Local helper: stamp the rehydrated values onto ts.position.
        fun applyRehydrate(entrySol: Double, entryPrice: Double, entryTime: Long, isPaper: Boolean, sourceTag: String): Boolean {
            val mode = if (isPaper) "paper" else "live"
            val canonical = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions()
                .filter { it.mint == mint && it.mode.equals(mode, true) && it.remainingQtyRaw.signum() > 0 }
                .maxByOrNull { it.lastMutationMs } ?: return false
            val qty = com.lifecyclebot.engine.truth.CanonicalTokenAmount(canonical.remainingQtyRaw, canonical.quantityScale).uiDoubleForDisplay()
            if (qty <= 0.0 || !qty.isFinite()) return false
            synchronized(ts) {
                if (ts.position.qtyToken > 0.0) return false
                ts.position = ts.position.copy(
                    positionId = canonical.positionId,
                    qtyToken = qty,
                    costSol = (canonical.entryCostSol - canonical.soldCostBasisSol).coerceAtLeast(0.0),
                    entryPrice = canonical.entryPriceUsd,
                    entryTime = canonical.openedAtMs,
                    isPaperPosition = isPaper,
                    pendingVerify = false,
                )
            }
            ErrorLogger.info("Executor",
                "🩹 REHYDRATE_CANONICAL_6522 [${sourceTag}] ${ts.symbol}: positionId=${canonical.positionId} raw=${canonical.remainingQtyRaw} decimals=${canonical.quantityScale} qty=$qty " +
                "(isPaper=$isPaper) — sub-trader had position but ts.position was empty")
            return true
        }

        // Treasury (CashGenerationAI) — most common case for the operator's bug.
        try {
            val tp = com.lifecyclebot.v3.scoring.CashGenerationAI.getActivePosition(mint)
            if (tp != null && applyRehydrate(tp.entrySol, tp.entryPrice, tp.entryTime, tp.isPaper, "Treasury")) {
                return true
            }
        } catch (_: Exception) {}

        // ShitCoin
        try {
            val sp = com.lifecyclebot.v3.scoring.ShitCoinTraderAI.getActivePositions().find { it.mint == mint }
            if (sp != null && applyRehydrate(sp.entrySol, sp.entryPrice, sp.entryTime, sp.isPaper, "ShitCoin")) {
                return true
            }
        } catch (_: Exception) {}

        // Quality (no isPaper field — infer from isPaperRT())
        try {
            val qp = com.lifecyclebot.v3.scoring.QualityTraderAI.getActivePositions().find { it.mint == mint }
            if (qp != null && applyRehydrate(qp.entrySol, qp.entryPrice, qp.entryTime, isPaperRT(), "Quality")) {
                return true
            }
        } catch (_: Exception) {}

        // BlueChip
        try {
            val bp = com.lifecyclebot.v3.scoring.BlueChipTraderAI.getActivePositions().find { it.mint == mint }
            if (bp != null && applyRehydrate(bp.entrySol, bp.entryPrice, bp.entryTime, bp.isPaper, "BlueChip")) {
                return true
            }
        } catch (_: Exception) {}

        // Moonshot (uses isPaperMode field name — same semantics)
        try {
            val mp = com.lifecyclebot.v3.scoring.MoonshotTraderAI.getActivePositions().find { it.mint == mint }
            if (mp != null && applyRehydrate(mp.entrySol, mp.entryPrice, mp.entryTime, mp.isPaperMode, "Moonshot")) {
                return true
            }
        } catch (_: Exception) {}

        return false
    }

    private fun resolveSellUnitsForMint(
        mint: String,
        qty: Double,
        wallet: SolanaWallet? = null,
        fallbackDecimals: Int? = null,
    ): Long {
        if (!qty.isFinite() || qty <= 0.0) return 1L

        // V5.9.495l — WALLET-CAP SAFETY NET. Operator (06 May 2026): when
        // a position records inflated qty (e.g. PUMP-FIRST estimate from a
        // stale getActualPrice baked 1000× too many tokens into Position),
        // sells try to dump tokens that aren't there. Jupiter quotes still
        // come back proportionally large → fake +62000% gains in journal.
        // Cap the sell qty at whatever the wallet ACTUALLY holds so we
        // never sell phantom inventory.
        val walletAccounts = try { wallet?.getTokenAccountsWithDecimalsBounded() } catch (_: Exception) { null }
        val walletEntry = walletAccounts?.get(mint)
        val walletQty = walletEntry?.first ?: 0.0
        val cappedQty = if (walletQty > 0.0 && walletQty < qty) {
            ErrorLogger.info("Executor",
                "🛡 WALLET-CAP: ${mint.take(8)}… requested qty=$qty but wallet has $walletQty — capping sell to wallet")
            // V5.0.6312 — canonical telemetry for the operator hotfix spec.
            // Emits SELL_RAW_QTY_CLAMPED_TO_WALLET so the safety-hold health
            // sampler can detect clamp bursts and arm the hold.
            try {
                ForensicLogger.lifecycle(
                    "SELL_RAW_QTY_CLAMPED_TO_WALLET",
                    "mint=${mint.take(10)} requestedQty=$qty walletQty=$walletQty clampRatio=${if (qty > 0.0) walletQty / qty else 0.0}",
                )
                PipelineHealthCollector.labelInc("SELL_RAW_QTY_CLAMPED_TO_WALLET")
            } catch (_: Throwable) {}
            walletQty
        } else qty
        // V5.0.6312 — wallet balance authority not available: emit
        // SELL_BLOCKED_UNKNOWN_RAW_BALANCE telemetry (advisory only — we
        // still proceed with requested qty to avoid stranding a losing
        // position; the safety-hold health check will observe the burst).
        if (walletAccounts == null || walletEntry == null) {
            try {
                PipelineHealthCollector.labelInc("SELL_BLOCKED_UNKNOWN_RAW_BALANCE_ADVISORY_6312")
            } catch (_: Throwable) {}
        }

        // V5.0.6405 §5 — DECIMAL INTEGRITY HARD BLOCK (no bandaid).
        // Was: `walletEntry?.second ?: fallbackDecimals ?: 9` — this
        // fabricated `9` decimals whenever the wallet had not yet indexed
        // the mint AND no caller-supplied fallback existed. Operator
        // directive: "false or unknown data is inexcusable — fix the
        // issue instead of bandaiding". We now walk a strict ladder:
        //   wallet → MintDecimalsAuthority6392 cache → local cache
        //   → getAccountInfo(mint, jsonParsed) → caller fallback → REFUSE.
        // A refusal returns 0L so the caller's downstream `<=0` guard
        // aborts the sell cleanly with a forensic marker — no phantom
        // scale factor, no Double fallback, no over-sell.
        val decimals: Int = try {
            com.lifecyclebot.engine.truth.DecimalIntegrityAuthority6405
                .resolveDecimalsStrict(
                    mint = mint,
                    wallet = wallet,
                    walletCachedDecimals = walletEntry?.second,
                    fallbackDecimals = fallbackDecimals,
                )
        } catch (e: com.lifecyclebot.engine.truth.DecimalIntegrityAuthority6405.UnresolvableDecimalsException) {
            ErrorLogger.warn(
                "Executor",
                "🚫 SELL_ABORTED_DECIMAL_INTEGRITY_6405 mint=${mint.take(10)} reason=${e.reason} — refusing to guess decimals",
            )
            try {
                ForensicLogger.lifecycle(
                    "SELL_ABORTED_DECIMAL_INTEGRITY_6405",
                    "mint=${mint.take(10)} reason=${e.reason}",
                )
                PipelineHealthCollector.labelInc("SELL_ABORTED_DECIMAL_INTEGRITY_6405")
            } catch (_: Throwable) {}
            return 0L
        }
        // V5.0.6402 §7/§8 SELL-PATH INTEGER MATH — BigDecimal.movePointRight
        // via SellIntentQuantityAuthority6401. Any conversion failure at
        // this stage is ALSO a hard refusal (was: silent Double.pow
        // fallback). Decimals are now proven, so the only remaining
        // failure modes are non-finite qty or arithmetic overflow — both
        // of which are integrity events, not "keep trying" cases.
        val rawFromAuthority: java.math.BigInteger = try {
            val decimalsAuthority = com.lifecyclebot.engine.truth.MintDecimals.Known(
                count = decimals,
                source = if (walletEntry != null) "WALLET_TOKEN_ACCOUNTS"
                    else "MINT_DECIMALS_AUTHORITY_6405",
                proofSignature = "resolveSellUnitsForMint",
            )
            val rawUi = com.lifecyclebot.engine.truth.SellIntentQuantityAuthority6401
                .convertUiToRaw(cappedQty, decimalsAuthority)
            if (walletEntry != null) {
                // Wallet raw balance is authoritative → validate.
                val walletRaw = com.lifecyclebot.engine.truth.SellIntentQuantityAuthority6401
                    .convertUiToRaw(walletEntry.first, decimalsAuthority)
                if (walletRaw.signum() > 0) {
                    when (val v = com.lifecyclebot.engine.truth.SellIntentQuantityAuthority6401
                        .validateSellIntent(mint, rawUi, walletRaw, decimalsAuthority)) {
                        is com.lifecyclebot.engine.truth.SellIntentQuantityAuthority6401.Verdict.Accept -> v.rawQty
                        is com.lifecyclebot.engine.truth.SellIntentQuantityAuthority6401.Verdict.Reject -> {
                            try {
                                PipelineHealthCollector.labelInc("SELL_INTENT_AUTHORITY_CLAMPED_6402")
                                ForensicLogger.lifecycle(
                                    "SELL_INTENT_AUTHORITY_CLAMPED_6402",
                                    "mint=${mint.take(10)} reason=${v.reason} rawReq=${v.rawRequested} rawAvail=${v.rawAvailable} overshootPct=${"%.2f".format(v.overshootPct)}",
                                )
                            } catch (_: Throwable) {}
                            walletRaw
                        }
                    }
                } else rawUi
            } else rawUi
        } catch (t: Throwable) {
            // V5.0.6405 §5 — NO LEGACY DOUBLE FALLBACK. Decimals are proven,
            // so any conversion failure here is an integrity event.
            ErrorLogger.warn(
                "Executor",
                "🚫 SELL_ABORTED_QTY_CONVERSION_6405 mint=${mint.take(10)} err=${t.message?.take(120)} — refusing Double fallback",
            )
            try {
                ForensicLogger.lifecycle(
                    "SELL_ABORTED_QTY_CONVERSION_6405",
                    "mint=${mint.take(10)} decimals=$decimals cappedQty=$cappedQty err=${t.message?.take(120)}",
                )
                PipelineHealthCollector.labelInc("SELL_ABORTED_QTY_CONVERSION_6405")
            } catch (_: Throwable) {}
            return 0L
        }

        // V5.0.6405 §5 — Lifetime raw-qty invariant: sum(raw sold) <= raw
        // entry. Executor records entry raw on buy confirmation; this
        // clamps mid-flight over-sells before they leave the app.
        val positionGeneration = try {
            // Callers pass ts through resolveSellUnits(); this path lacks
            // ts context so we use the position's entryTime via the
            // shared runtime bridge. Keying by (mint, entryTime) matches
            // the executor's existing per-lifetime scheme.
            com.lifecyclebot.engine.truth.PositionGenerationBridge6405.get(mint)
        } catch (_: Throwable) { 0L }
        val invariantClamped = com.lifecyclebot.engine.truth.DecimalIntegrityAuthority6405
            .clampSoldRawToEntry(mint, positionGeneration, rawFromAuthority)

        // Long range guard — Jupiter/PumpPortal builders take Long. Anything
        // that exceeds Long.MAX_VALUE was a decimal-skew catastrophe; clamp
        // to Long.MAX_VALUE (upstream will still fail sanity but at least
        // won't overflow into a negative).
        val maxLong = java.math.BigInteger.valueOf(Long.MAX_VALUE)
        return if (invariantClamped > maxLong) Long.MAX_VALUE
        // V5.0.6405 §5 — no .coerceAtLeast(1L). Returning 0L is a
        // legitimate refusal signal for callers; the previous minimum
        // guaranteed a broadcast even when the invariant said "nothing
        // more to sell".
        else invariantClamped.toLong().coerceAtLeast(0L)
    }

    /** V5.0.3801 — amount proof/clamp/formatting lives in ProcessorAmountPlanner; Executor remains route orchestration. */

    /** V5.0.8083 §PARALLEL_SELL_ROUTE_RACING — start the unsigned Raydium prebuild for an urgent live sell. */
    private fun startSellRace8083(ts: TokenState, wallet: SolanaWallet, reason: String, confirmedSellUiQty: Double,
                                  sellTradeKey: String): com.lifecyclebot.engine.sell.SellRouteRace8083.Race? = try {
        val drain = drainExit8083(reason)
        val fast = drain || com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965(reason) ||
            reason.uppercase().startsWith("RUNNER_STRUCTURE_BREAK_7967") || reason.uppercase().startsWith("RUNNER_HARD_STOP_7967")
        // V5.0.9206 — the local route goes first: a pump coin's exit is built and sent here, ahead of the quote ladder and of
        //    any race (this helper is the last step before the ladder; liveSellInScope7314 stays within its ART budget).
        if (localSellFirst9206(ts, wallet, reason, confirmedSellUiQty, sellTradeKey, drain, fast)) null
        else if (!com.lifecyclebot.engine.sell.SellRouteRace8083.urgent(reason, drain, fast)) null else {
            val raw = recalcSellPlanForProcessor(ts = ts, wallet = wallet, processor = "RAYDIUM_SELL_7311",
                requestedUiQty = confirmedSellUiQty, sellTradeKey = sellTradeKey, traderTag = "MEME")?.rawAmount ?: 0L
            val slip = com.lifecyclebot.engine.sell.SellSafetyPolicy.assertWithinCap(reason, emergencyDirectSlipBps7807(ts, reason) ?: if (drain) 2_500 else 500)
            com.lifecyclebot.engine.sell.SellRouteRace8083.start({
                com.lifecyclebot.network.RaydiumSellRoute7311.buildSell(wallet, ts.mint, raw, slip)
            }, raw, slip, ts.mint)
        }
    } catch (_: Throwable) { null }

    // ── V5.0.9206 §THE_LOCAL_ROUTE_IS_ITS_OWN_ROUTE_AND_IT_GOES_FIRST (see PumpLocalProof9117) ──

    /** A full exit's local sell that is out: mint -> signature, taken by liveSellInScope7314's route step ([localSigOrSkipNote9206]). */
    private val localSellSig9206 = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * The full exit's first route. True = the local sell is out and its signature waits in [localSellSig9206]: the quote ladder
     * is skipped ([skipQuoteLadder8009]), no race starts, and the route step adopts the signature; TradeVerifier then reads the
     * transaction for what was actually received, as for every route. False = nothing was sent: the exit runs as before.
     */
    private fun localSellFirst9206(ts: TokenState, wallet: SolanaWallet, reason: String, confirmedSellUiQty: Double, sellTradeKey: String,
                                   drain: Boolean, fast: Boolean): Boolean {
        if (localSellSig9206.containsKey(ts.mint)) return true   // an earlier pass sent it and ended before its route step: that signature is the sell
        if (!com.lifecyclebot.network.PumpLocalProof9117.sellEligible9206(ts.mint)) {
            com.lifecyclebot.network.PumpLocalProof9117.noteIneligible9290(ts.mint)
            return false
        }
        val started9343 = System.nanoTime()
        val sent = localSellAttempt9343(ts, wallet, reason, confirmedSellUiQty, sellTradeKey, drain, fast)
        if (!sent) noteLocalMiss9343(ts, sellTradeKey, (System.nanoTime() - started9343) / 1_000_000L)
        return sent
    }

    private fun localSellAttempt9343(ts: TokenState, wallet: SolanaWallet, reason: String, confirmedSellUiQty: Double, sellTradeKey: String,
                                     drain: Boolean, fast: Boolean): Boolean {
        return try {
            val raw = recalcSellPlanForProcessor(ts = ts, wallet = wallet, processor = "PUMP_LOCAL_EXIT_9206", requestedUiQty = confirmedSellUiQty,
                exitReason = reason, sellTradeKey = sellTradeKey, traderTag = "MEME")?.rawAmount ?: run {
                com.lifecyclebot.network.PumpLocalProof9117.inc9117("sellPlanRefused")
                return false
            }
            // the same first-attempt slippage the direct route used: an emergency's own rung, else the reason's policy floor (1-5 %)
            val slipPct = emergencyDirectSlipBps7807(ts, reason)?.div(100)?.coerceIn(1, 50)
                ?: (com.lifecyclebot.engine.sell.SellSafetyPolicy.initialSlippageBps(reason) / 100).coerceIn(1, 5)
            val sig = tryLocalPumpSell9206(ts, wallet, raw, reason, slipPct, drain || fast || sellUnlanded8164(ts.mint), sellTradeKey, "MEME",
                if (drain) "EXIT-DRAIN" else "EXIT", preflighted = false) ?: return false
            localSellSig9206[ts.mint] = sig
            true
        } catch (_: Throwable) { false }
    }

    /** V5.0.9343 — a local route that sent nothing names the time it took in the sell's own path (and counts a slow one). */
    private fun noteLocalMiss9343(ts: TokenState, sellTradeKey: String, ms: Long) {
        try {
            if (ms >= 1_000L) PipelineHealthCollector.labelInc("LOCAL_SELL_MISS_SLOW_9343")
            LiveTradeLogStore.log(sellTradeKey, ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.INFO,
                "LOCAL_ROUTE_NOT_USED_9343 after ${ms}ms; the quoted routes sell", traderTag = "MEME")
        } catch (_: Throwable) {}
    }
    private val LOCAL_PREFLIGHT_MS_9343 = 1_500L

    /** liveSellInScope7314's route step when PumpPortal's build is not first: the local sell's signature, else the skip is noted (was inline). */
    private fun localSigOrSkipNote9206(ts: TokenState): String? {
        localSellSig9206.remove(ts.mint)?.let { return it }
        try { ForensicLogger.lifecycle("PUMP_DIRECT_SKIPPED_BUY_ROUTE_6099",
            "mint=${ts.mint.take(10)} symbol=${ts.symbol} label=EXIT priority=${sellRoutePriorityFromBuyRoute6099(ts)} action=jupiter_first") } catch (_: Throwable) {}
        return null
    }

    /** liveSellInScope7314 with no Jupiter quote in hand: recorded as a provider miss only when Jupiter was asked (was inline). */
    private fun noteNoJupiterQuote9206(ts: TokenState, sellTradeKey: String) {
        if (localSellSig9206.containsKey(ts.mint)) return   // the local sell is out: the ladder was not asked
        LiveTradeLogStore.log(
            sellTradeKey, ts.mint, ts.symbol, "SELL",
            LiveTradeLogStore.Phase.SELL_QUOTE_FAIL,
            "SELL_PROVIDER_FAIL provider=JUPITER status=quote_unavailable action=rotate_not_exhaust → PUMP/HELIUS direct first",
            traderTag = "MEME",
        )
        try {
            ForensicLogger.lifecycle("SELL_PROVIDER_FAIL",
                "provider=JUPITER status=quote_unavailable action=rotate_not_exhaust mint=${ts.mint.take(10)} symbol=${ts.symbol}")
        } catch (_: Throwable) {}
    }

    /** A locally built sell: [amm] = a multi_hop_swap route (pool-program error codes), [minSol] its floor in lamports. */
    private class LocalSell9206(val built: com.lifecyclebot.network.PumpFunDirectApi.BuiltTx?, val amm: Boolean, val minSol: Long, val noRoute: Boolean,
                                val paired9400: Boolean = false)   // V5.0.9400 — the paired sell (its landing proves PairedBuy9124's sell)

    /**
     * V5.0.9400 — the paired sell built locally: one read of the curve and the mint, the curve's guaranteed quote out, Jupiter's
     * quote -> SOL instructions for exactly that, one transaction (PairedBuy9124.pairedSellTx9400). Null when the curve is
     * complete, Cashback, unreadable, the quote's program is unknown, or the transaction would not fit; held (built null)
     * when the curve's own depth takes more than [maxImpactPct].
     */
    private fun localPairedSell9400(ts: TokenState, wallet: SolanaWallet, raw: Long, slipPct: Int, priorityFeeSol: Double, maxImpactPct: Double?): LocalSell9206? {
        val tx = com.lifecyclebot.network.PumpLocalTx9117
        val paired = com.lifecyclebot.network.PairedBuy9124
        fun accounts(keys: List<String>): org.json.JSONArray? = wallet.tradeRead9258("getMultipleAccounts", org.json.JSONArray()
            .put(org.json.JSONArray().apply { keys.forEach { put(it) } }).put(org.json.JSONObject().put("encoding", "base64").put("commitment", "processed")))
            .optJSONObject("result")?.optJSONArray("value")
        val curveKey = com.lifecyclebot.network.PumpRoute9118.curveOf9118(ts.mint)
        val vals = accounts(listOf(curveKey, ts.mint)) ?: return null
        val curve = vals.optJSONObject(0)?.takeIf { it.optString("owner") == tx.PUMP_PROGRAM_9117 }?.optJSONArray("data")?.optString(0)
            ?.takeIf { it.isNotBlank() }?.let { tx.decodeCurve9117(java.util.Base64.getDecoder().decode(it)) } ?: return null
        if (curve.complete || curve.cashback || curve.quoteMint == tx.WSOL_9117) return null
        val baseProgram = vals.optJSONObject(1)?.optString("owner").orEmpty().takeIf { it == tx.TOKEN_PROGRAM_9117 || it == tx.TOKEN_2022_9117 } ?: return null
        if (maxImpactPct != null && paired.sellImpactPct9400(curve, raw) > maxImpactPct) {
            try { PipelineHealthCollector.labelInc("LOCAL_PAIRED_SELL_IMPACT_HELD_9400") } catch (_: Throwable) {}
            return LocalSell9206(null, false, 0L, false)
        }
        val quoteProgram = accounts(listOf(curve.quoteMint))?.optJSONObject(0)?.optString("owner").orEmpty()
            .takeIf { it == tx.TOKEN_PROGRAM_9117 || it == tx.TOKEN_2022_9117 } ?: return null
        val minQuote = paired.sellMinQuote9400(curve, raw, slipPct).takeIf { it > 0L } ?: return null
        val (q, ixs) = jupiter.quoteAndInstructions9124(curve.quoteMint, com.lifecyclebot.network.JupiterApi.SOL_MINT, minQuote,
            (slipPct * 100).coerceIn(50, 2_000), wallet.publicKeyB58)
        val minSol = q.raw.optString("otherAmountThreshold").toLongOrNull()?.takeIf { it > 0L } ?: return null
        val tableKeys = ixs.optJSONArray("addressLookupTableAddresses")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        val tableVals = if (tableKeys.isEmpty()) null else accounts(tableKeys)
        val tables = tableKeys.mapIndexedNotNull { i, t ->
            tableVals?.optJSONObject(i)?.optJSONArray("data")?.optString(0)?.takeIf { it.isNotBlank() }
                ?.let { t to paired.lookupAddresses9124(java.util.Base64.getDecoder().decode(it)) }
        }.toMap()
        val unsigned = paired.pairedSellTx9400(wallet.publicKeyB58, ts.mint, baseProgram, curve.quoteMint, quoteProgram, raw, minQuote, ixs,
            localMicro9118(ts.mint, priorityFeeSol, 0.0, paired.CU_LIMIT_9124), tables)
        if (java.util.Base64.getDecoder().decode(unsigned).size > 1_190) {
            try { PipelineHealthCollector.labelInc("LOCAL_PAIRED_SELL_TX_TOO_LARGE_9400") } catch (_: Throwable) {}
            return null
        }
        com.lifecyclebot.network.PumpLocalProof9117.inc9117("built")
        try { PipelineHealthCollector.labelInc("LOCAL_PAIRED_SELL_BUILT_9400") } catch (_: Throwable) {}
        return LocalSell9206(com.lifecyclebot.network.PumpFunDirectApi.BuiltTx(unsigned, slipPct), false, minSol, false, paired9400 = true)
    }

    /**
     * A pump coin's sell built here and sent first under its own route name: one account read (two for a pool), our own
     * blockhash, the Helius Sender envelope. No Jupiter quote, no swap build, no PumpPortal call, no route fee. Until three
     * local sells in a row have simulated clean it is simulated before it is signed. A non-emergency sell whose own depth
     * would take more than SELL_SLIPPAGE_ABORT_PCT is left to the quoted route's impact rule. Null = nothing was sent and
     * the coin is held off the local route (60 s; 10 min when it has no curve and no canonical pool): the caller's routes sell.
     */
    private fun tryLocalPumpSell9206(ts: TokenState, wallet: SolanaWallet, tokenUnits: Long, reason: String, slipPct: Int, urgent: Boolean,
                                     sellTradeKey: String, traderTag: String, labelTag: String, preflighted: Boolean): String? {
        val proof = com.lifecyclebot.network.PumpLocalProof9117
        if (tokenUnits <= 0L || !proof.sellEligible9206(ts.mint)) return null
        proof.inc9117("sellTried")
        var sent = false
        var amm = true
        return try {
            // 8168: a profit exit is not sold under its slice cost on any route
            // V5.0.9343 — the local route goes FIRST, so its profit-exit requote may not spend the sell's five seconds: the Jupiter
            //    quote behind it ran unbudgeted (9 Dec: pwease, 5.3 s from the balance check to the ladder's first quote with no local
            //    build). Bounded here; past the bound the local route steps aside and the ladder (its own acceptQuote) sells.
            val preBudget9343 = if (preflighted) null else com.lifecyclebot.network.ExitQuoteBudget7863.begin(budgetMs = LOCAL_PREFLIGHT_MS_9343)
            val preOk9343 = try { preflighted || ProfitExitTruth8163.preflight(ts, reason, tokenUnits, jupiter, releaseLocks = false) } finally { preBudget9343?.close() }
            if (!preOk9343) { proof.noteSellMiss9206(ts.mint, noRoute = false); return null }
            val emergency = com.lifecyclebot.engine.sell.ProtectiveExitClass7807.isEmergency(reason) || isEmergencySellReason(reason)
            PumpLanding8288.prefetchBlockhash8337(wallet)
            val b = localSellBuild9206(ts, wallet, tokenUnits, slipPct, if (urgent) 0.0005 else 0.0001, if (emergency) null else SELL_SLIPPAGE_ABORT_PCT)
            val built = b?.built
            if (b == null || built == null) { proof.noteSellMiss9206(ts.mint, noRoute = b?.noRoute == true); return null }
            amm = b.amm
            proof.inc9117("sellBuilt")
            LiveTradeLogStore.log(sellTradeKey, ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_TX_BUILT,
                "Tx built | router=${proof.ROUTE_9206} [$labelTag] | slip=${slipPct}% | size=$tokenUnits | minSol=${b.minSol}lam", traderTag = traderTag)
            val tx = PumpLanding8288.freshen8288(wallet, built.txBase64, "SELL")
            if (tx == built.txBase64) { proof.inc9117("fallback"); proof.noteSellMiss9206(ts.mint, noRoute = false); return null }   // no blockhash of ours: not sent
            if (proof.mustSimulateSell9206()) {
                val simErr = CostMeter8151.simulateBounded9421(CostMeter8151.SELL_SIM_BUDGET_MS_9421) { jupiter.simulateSwap(tx, wallet.rpcUrl) }   // V5.0.9421 — bounded
                if (simErr != null && !CostTrim8151.simDefiniteReject8151(simErr)) {   // the simulator did not answer: unproven, so not sent
                    proof.inc9117("sellSimUnavailable"); proof.noteSellMiss9206(ts.mint, noRoute = false); return null
                }
                proof.noteSellSim9206(simErr, amm)
                if (simErr != null) {
                    LiveTradeLogStore.log(sellTradeKey, ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_ROUTE_SKIPPED,
                        "${proof.ROUTE_9206} [$labelTag] simulation refused — the quoted routes sell: ${security.sanitiseForLog(simErr).take(120)}", traderTag = traderTag)
                    proof.noteSellMiss9206(ts.mint, noRoute = false)
                    return null
                }
            }
            val c = cfg()
            val env = try {
                com.lifecyclebot.network.HeliusSenderEnvelope7250.build(tx, wallet.publicKeyB58,
                    costSenderTip8151(c, urgent = urgent, ordinary = ordinarySliceLabel8151(labelTag) && !urgent))
            } catch (_: Throwable) { null }
            try { PipelineHealthCollector.labelInc(if (env != null) "LOCAL_SELL_HELIUS_SENDER_9206" else "LOCAL_SELL_HELIUS_ENVELOPE_REFUSED_9206") } catch (_: Throwable) {}
            com.lifecyclebot.network.SignedTxLedger8085.intend(com.lifecyclebot.network.SignedTxLedger8085.Intent(ts.mint, "SELL", tokenUnits, route = proof.ROUTE_9206))
            LiveTradeLogStore.log(sellTradeKey, ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_BROADCAST,
                "Broadcasting ${proof.ROUTE_9206} [$labelTag] @ ${slipPct}% | route=${if (env != null) "SENDER" else if (c.jitoEnabled) "JITO" else "RPC"}", traderTag = traderTag)
            proof.inc9117("sellSent")
            sent = true
            val res = try {
                com.lifecyclebot.engine.sell.TxResult8087.afterSend(wallet.signSendAndConfirm(
                    env?.txBase64 ?: tx,
                    c.jitoEnabled && env == null,
                    maxOf(effectiveJitoTipLamports(c, urgent = urgent), 200_000L),
                    senderCompatible = env != null,
                ), ts.mint, "SELL", proof.ROUTE_9206, tokenUnits)
            } catch (e: SolanaWallet.SentButUnconfirmed7733) {
                adoptSellUnknown8085(ts.mint, e.signature, proof.ROUTE_9206, sellTradeKey, "SENT_UNCONFIRMED")
            } catch (e: SolanaWallet.DuplicateOrderPrevented8085) {
                adoptSellUnknown8085(ts.mint, e.existingSignature, proof.ROUTE_9206, sellTradeKey, "DUPLICATE_PREVENTED")
            }
            val sig = res.signature
            if (sig.isBlank()) { proof.noteSellMiss9206(ts.mint, noRoute = false); return null }
            if (res.confirmed) {
                proof.noteSellChain9206(null, amm)
                if (b.paired9400) com.lifecyclebot.network.PairedBuy9124.noteSellLanded9400(ts.mint)   // V5.0.9400
                LiveTradeLogStore.log(sellTradeKey, ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_CONFIRMED,
                    "✅ Tx confirmed via ${proof.ROUTE_9206} [$labelTag] @ ${slipPct}% slip", sig = sig, traderTag = traderTag)
            } else proof.inc9117("sellUnconfirmed")   // adopted under its signature: the chain and the wallet decide, no competing sell
            onLog("${if (res.confirmed) "✅" else "⏳"} LOCAL SELL [$labelTag] ${res.state}: sig=${sig.take(20)}…", ts.mint)
            sig
        } catch (e: Exception) {
            val safe = security.sanitiseForLog(e.message ?: e.javaClass.simpleName)
            if (sent) proof.noteSellChain9206(safe.ifBlank { e.javaClass.simpleName }, amm)
            proof.noteSellMiss9206(ts.mint, noRoute = false)
            LiveTradeLogStore.log(sellTradeKey, ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_FAILED,
                "${proof.ROUTE_9206} [$labelTag] failed: ${safe.take(200)} — the quoted routes sell", traderTag = traderTag)
            null
        }
    }

    /** V5.0.7311 Raydium sell broadcast (moved out of liveSellInScope7314 in 8083 for the ART method budget): Helius Sender envelope first, else Jito/RPC. */
    private fun sendRaydiumBuilt8083(wallet: SolanaWallet, c: com.lifecyclebot.data.BotConfig,
                                     built: com.lifecyclebot.network.RaydiumSellRoute7311.Built, fastLand: Boolean,
                                     mint: String = "", race: com.lifecyclebot.engine.sell.SellRouteRace8083.Race? = null): com.lifecyclebot.engine.sell.TxResult8087? {
        val senderTip7311 = effectiveSenderTipLamports(c, urgent = fastLand)
        var raySig7311: String? = null
        for (rayTx in built.transactions) {
            val env7311 = try {
                com.lifecyclebot.network.HeliusSenderEnvelope7250.build(rayTx, wallet.publicKeyB58, senderTip7311)
            } catch (_: Throwable) { null }
            // V5.0.8085 — each signed Raydium tx is bound to (mint, SELL) before it is sent. A sent-but-unconfirmed
            // outcome is adopted under its own signature and no further tx of the build is signed (that quantity is
            // unverified); chain-proven failure / expiry / definite rejection propagate so the ladder may continue.
            com.lifecyclebot.network.SignedTxLedger8085.intend(com.lifecyclebot.network.SignedTxLedger8085.Intent(mint, "SELL", race?.rawAmount ?: 0L, route = "RAYDIUM"))
            raySig7311 = try {
                wallet.signAndSend(
                    env7311?.txBase64 ?: rayTx,
                    useJito = c.jitoEnabled && env7311 == null,
                    jitoTipLamports = effectiveJitoTipLamports(c, urgent = fastLand),
                    senderCompatible = env7311 != null,
                    awaitFinality = true,
                )
            } catch (e: SolanaWallet.SentButUnconfirmed7733) {
                race?.outcome8085 = com.lifecyclebot.engine.sell.SellRouteRace8083.TxOutcome8085.OUTCOME_UNKNOWN
                return adoptSellUnknown8085(mint, e.signature, "RAYDIUM", "", "SENT_UNCONFIRMED")
            } catch (e: SolanaWallet.DuplicateOrderPrevented8085) {
                race?.outcome8085 = com.lifecyclebot.engine.sell.SellRouteRace8083.TxOutcome8085.OUTCOME_UNKNOWN
                return adoptSellUnknown8085(mint, e.existingSignature, "RAYDIUM", "", "DUPLICATE_PREVENTED")
            } catch (e: Throwable) {
                race?.outcome8085 = com.lifecyclebot.engine.sell.SellRouteRace8083.classify8085(e)
                throw e
            }
        }
        val res8087 = raySig7311?.let { com.lifecyclebot.engine.sell.TxResult8087.afterSend(it, mint, "SELL", "RAYDIUM", race?.rawAmount ?: 0L) }
        // V5.0.8087 — LANDED only on a chain-confirmed result; anything else stays unknown for reconciliation.
        race?.outcome8085 = if (res8087?.confirmed == true) com.lifecyclebot.engine.sell.SellRouteRace8083.TxOutcome8085.LANDED
            else com.lifecyclebot.engine.sell.SellRouteRace8083.TxOutcome8085.OUTCOME_UNKNOWN
        return res8087
    }

    /** V5.0.8085 — every Jupiter live SELL send: bound to (mint, SELL); a sent-but-unconfirmed outcome is ADOPTED. */
    private fun sellSend8085(wallet: SolanaWallet, mint: String, tx: com.lifecyclebot.network.SwapTxResult, useJito: Boolean,
                             jitoTip: Long, ultraReqId: String?, c: com.lifecyclebot.data.BotConfig, tradeKey: String = "",
                             owner9043: com.lifecyclebot.network.SignedTxLedger8085.Intent? = null): com.lifecyclebot.engine.sell.TxResult8087 {
        val route8087 = if (ultraReqId != null) "JUPITER_ULTRA" else "JUPITER"
        com.lifecyclebot.network.SignedTxLedger8085.intend(com.lifecyclebot.network.SignedTxLedger8085.Intent(mint, "SELL",
            rawQty = owner9043?.rawQty ?: 0L, positionId = owner9043?.positionId.orEmpty(), intentId = owner9043?.intentId.orEmpty(), route = route8087))
        return try {
            com.lifecyclebot.engine.sell.TxResult8087.afterSend(wallet.signSendAndConfirm(tx.txBase64, useJito, jitoTip, ultraReqId, c.jupiterApiKey, tx.isRfqRoute, tx.senderCompatible), mint, "SELL", route8087)
        } catch (e: SolanaWallet.SentButUnconfirmed7733) {
            adoptSellUnknown8085(mint, e.signature, "JUPITER", tradeKey, "SENT_UNCONFIRMED")
        } catch (e: SolanaWallet.DuplicateOrderPrevented8085) {
            adoptSellUnknown8085(mint, e.existingSignature, "JUPITER", tradeKey, "DUPLICATE_PREVENTED")
        }
    }

    /**
     * V5.0.8418 — a sell's proceeds when the full-sell verifier did not prove them inside its window: ONE more read of
     * this signature's own receipt (owner lamport delta net of a closed account's rent). The old fallback diffed the
     * whole wallet's SOL balance against the pre-sell read, so a concurrent transfer, another position's buy/sell or a
     * rent reclaim landed in this position's P&L. No receipt = PENDING (null): no journal, no learning, retry.
     */
    private fun sellReceiptProceeds8418(wallet: SolanaWallet, sig: String, ts: TokenState, sellTradeKey: String): Double? {
        val receipt = if (sig.isBlank() || sig.startsWith("PHANTOM_")) null
            else try { TradeVerifier.verifySell(wallet, sig, ts.mint, timeoutMs = 20_000L) } catch (_: Throwable) { null }
        val proceeds = Settlement8418.sellProceedsSol8418(receipt)
        if (proceeds != null) {
            onLog("📊 SELL PnL (receipt): received=${proceeds.fmt(6)} SOL (tx-parse authoritative)", ts.mint)
            return proceeds
        }
        Settlement8418.count8418("SELL_PNL_PENDING_NO_RECEIPT_8418")
        onLog("⏳ SELL_FINALITY_PENDING_RETRY: no receipt proceeds for ${sig.take(16)} — no normal journal close", ts.mint)
        LiveTradeLogStore.log(
            sellTradeKey, ts.mint, ts.symbol, "SELL",
            LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
            "⏳ SELL finality pending retry: this tx's receipt does not prove proceeds yet. No normal SELL journal row.",
            sig = sig, traderTag = "MEME",
        )
        try { com.lifecyclebot.engine.sell.CloseLease.recordRetry(ts.mint, "SELL_FINALITY_PENDING_RETRY_NO_PROCEEDS") } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.sell.SellReconciler.requestUrgentTick("SELL_FINALITY_PENDING_RETRY_NO_PROCEEDS") } catch (_: Throwable) {}
        return null
    }

    /** V5.0.8085 — every Jupiter live BUY send: bound to (mint, BUY); unknown outcomes propagate to liveBuy's 7733 path. */
    private fun buySend8085(wallet: SolanaWallet, ts: TokenState, tx: com.lifecyclebot.network.SwapTxResult, useJito: Boolean,
                            jitoTip: Long, ultraReqId: String?, c: com.lifecyclebot.data.BotConfig,
                            submission8397: BuySubmissionReceipt8397? = null, owner8418: com.lifecyclebot.network.SignedTxLedger8085.Intent? = null): String {
        BuyRouteSafety8522.requireAllowed(ts, BuyRouteSafety8522.jupiter(tx.executionQuote8521), "JUPITER_FINAL_SIGN")
        BuyRouteSafety8522.requireSellable8736(ts, tx.executionQuote8521,
            { raw -> com.lifecyclebot.engine.truth.SellProof9115.take9115(ts.mint, raw) ?: jupiter.getQuote(ts.mint, JupiterApi.SOL_MINT, raw, 1_500) }, "JUPITER_FINAL_SIGN")   // V5.0.9115 — the prefetched proof
        // A resumed order may have crossed Stop/restart while the route was being built. This is still unsigned:
        // use the existing revalidation cancellation, never a provider failure or a replacement send.
        TicketRetry8327.resumedRuntimeRefusal9304()?.let { throw com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043(it) }
        com.lifecyclebot.network.SignedTxLedger8085.intend(com.lifecyclebot.network.SignedTxLedger8085.Intent(ts.mint, "BUY", positionId = owner8418?.positionId.orEmpty(), intentId = submission8397?.attemptId ?: owner8418?.intentId.orEmpty(), route = if (ultraReqId != null) "JUPITER_ULTRA" else "JUPITER"))
        return BuySubmissionReceipt8397.observe8397(submission8397) {
            wallet.signSendAndConfirm(tx.txBase64, useJito, jitoTip, ultraReqId, c.jupiterApiKey, tx.isRfqRoute, tx.senderCompatible)
        }
    }

    /**
     * V5.0.8085 — a sell whose submission outcome is unknown (or whose mint already has an unresolved signed sell) is
     * returned under that signature: the caller's TradeVerifier / wallet-settlement path decides finality from chain,
     * and no competing sell is signed against the same unverified quantity. Never booked as SELL_FAILED.
     */
    // V5.0.8088 — kept out of the oversized sell methods (ART method-size budget): one log row per sent sell
    // whose phase and wording follow the typed outcome, never "confirmed" for an unknown signature.
    private fun logSentSell8087(sent: com.lifecyclebot.engine.sell.TxResult8087, sellTradeKey: String, ts: TokenState,
                                slipBps: Int, attempt: Int, okText: String, pendingText: String, tail: String = "") {
        LiveTradeLogStore.log(
            sellTradeKey, ts.mint, ts.symbol, "SELL",
            if (sent.confirmed) LiveTradeLogStore.Phase.SELL_CONFIRMED else LiveTradeLogStore.Phase.TX_SUBMIT_OUTCOME_UNKNOWN,
            "${if (sent.confirmed) okText else "$pendingText ${sent.state}"} @ ${slipBps}bps (attempt $attempt)$tail",
            sig = sent.signature, traderTag = "MEME",
        )
    }

    /** V5.0.8088 — a signed SELL whose id exists in the ledger is never "no signature": adopt it for confirmation. */
    private fun adoptUnresolvedSignedSell8087(mint: String, sellTradeKey: String): String? {
        val pending = try { com.lifecyclebot.network.SignedTxLedger8085.unresolvedFor(mint, "SELL") } catch (_: Throwable) { null } ?: return null
        try { PipelineHealthCollector.labelInc("SELL_NO_SIGNATURE_AVOIDED_SIGNED_EXISTS_8087") } catch (_: Throwable) {}
        return adoptSellUnknown8085(mint, pending.signature, pending.route.ifBlank { "LEDGER" }, sellTradeKey, "SIGNED_NOT_RETURNED").signature
    }

    private fun logRaydiumPending8087(sent: com.lifecyclebot.engine.sell.TxResult8087?, mint: String) {
        if (sent != null && !sent.confirmed) onLog("⏳ RAYDIUM sell ${sent.state}: ${sent.signature.take(16)}… (chain + wallet decide)", mint)
    }

    private fun adoptSellUnknown8085(mint: String, sig: String, route: String, tradeKey: String, why: String): com.lifecyclebot.engine.sell.TxResult8087 {
        try {
            PipelineHealthCollector.labelInc("TX_SELL_UNKNOWN_ADOPTED_8085")
            PipelineHealthCollector.labelInc("TX_SELL_UNKNOWN_ADOPTED_${route}_8085")
            ForensicLogger.lifecycle("TX_SELL_UNKNOWN_ADOPTED_8085", "mint=${mint.take(10)} sig=${sig.take(16)} route=$route why=$why action=verify_on_chain_no_competing_sell")
        } catch (_: Throwable) {}
        if (tradeKey.isNotBlank()) try {
            LiveTradeLogStore.log(tradeKey, mint, "", "SELL", LiveTradeLogStore.Phase.TX_SUBMIT_OUTCOME_UNKNOWN,
                "⏳ $route sell outcome unknown ($why) — signature kept, chain verification decides; no competing sell", sig = sig, traderTag = "MEME")
        } catch (_: Throwable) {}
        return com.lifecyclebot.engine.sell.TxResult8087.unknown(sig, mint, "SELL", route)
    }

    /** V5.0.8085 — a buy refused because the mint already has an unresolved signed buy is deferred, not failed. */
    private fun deferDuplicateBuy8085(ts: TokenState, sol: Double, e: Throwable): Boolean {
        val dup = e as? SolanaWallet.DuplicateOrderPrevented8085 ?: return false
        liveBuyDeferred(ts, sol, "TX_DUPLICATE_ORDER_PREVENTED_8085", "pending=${dup.existingSignature.take(16)}")
        return true
    }

    /** V5.0.8085 — a top-up sent but unconfirmed goes to the reconcile queue under its signature (not "FAILED"). */
    private fun topUpUnresolved8085(ts: TokenState, wallet: SolanaWallet, e: Throwable): Boolean {
        val sig = (e as? SolanaWallet.SentButUnconfirmed7733)?.signature
            ?: (e as? SolanaWallet.DuplicateOrderPrevented8085)?.existingSignature ?: return false
        try {
            PendingReconcileQueue.registerBuy(sig = sig, mint = ts.mint, symbol = ts.symbol, tradeKey = LiveTradeLogStore.keyFor(ts.mint, System.currentTimeMillis()),
                traderTag = "MEME_TOPUP", wallet = wallet)
            PipelineHealthCollector.labelInc("TX_TOPUP_UNKNOWN_RECONCILE_8085")
        } catch (_: Throwable) {}
        onLog("⏳ Live top-up outcome unknown — sig=${sig.take(16)} kept, wallet reconcile decides (no second order)", ts.mint)
        return true
    }

    /**
     * V5.0.7311 serial Raydium (third builder) step. 8083: reuses a fresh race prebuild on the same raw quantity
     * instead of re-quoting; never called once the race already sent Raydium this pass (no second Raydium sell).
     */
    private fun raydiumSerialSell8083(ts: TokenState, wallet: SolanaWallet, c: com.lifecyclebot.data.BotConfig,
                                      race: com.lifecyclebot.engine.sell.SellRouteRace8083.Race?,
                                      rayPlan7311: ProcessorAmountPlanner.SellPlan, raySlip7311: Int, fastLand: Boolean,
                                      sellTradeKey: String, reason: String): com.lifecyclebot.engine.sell.TxResult8087? {
        // V5.0.8189 — a Raydium build that failed for this mint, a pump-curve mint, or a stop past its budget: not rebuilt.
        if (com.lifecyclebot.engine.sell.StopRoute8189.skipRaydium8189(ts.mint, reason)) return null
        return try { raydiumSerialSendOnce8189(ts, wallet, c, race, rayPlan7311, raySlip7311, fastLand, sellTradeKey, reason) } catch (e: Throwable) {
            com.lifecyclebot.engine.sell.StopRoute8189.noteVenueFailure8189(ts.mint, com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Route8144.RAYDIUM)
            throw e
        }
    }

    private fun raydiumSerialSendOnce8189(ts: TokenState, wallet: SolanaWallet, c: com.lifecyclebot.data.BotConfig,
                                          race: com.lifecyclebot.engine.sell.SellRouteRace8083.Race?,
                                          rayPlan7311: ProcessorAmountPlanner.SellPlan, raySlip7311: Int, fastLand: Boolean,
                                          sellTradeKey: String, reason: String): com.lifecyclebot.engine.sell.TxResult8087? {
        val reuse8083 = race?.takeIf { it.fresh() && it.rawAmount == rayPlan7311.rawAmount }?.readyOrNull(0L)
        if (reuse8083 != null) try { PipelineHealthCollector.labelInc("SELL_RACE_PREBUILD_REUSED_8083") } catch (_: Throwable) {}
        val built7311 = reuse8083 ?: try {
            com.lifecyclebot.network.RaydiumSellRoute7311.buildSell(wallet, ts.mint, rayPlan7311.rawAmount, raySlip7311)
        } catch (e: Throwable) {
            try { PipelineHealthCollector.labelInc("TX_ROUTE_BUILD_FAILED_8085") } catch (_: Throwable) {}
            throw e
        }
        LiveTradeLogStore.log(
            sellTradeKey, ts.mint, ts.symbol, "SELL",
            LiveTradeLogStore.Phase.SELL_TX_BUILT,
            "RAYDIUM sell built @ ${raySlip7311}bps | txs=${built7311.transactions.size} | out≈${built7311.outLamports} lamports | sender=HELIUS_FIRST",
            slippageBps = raySlip7311, traderTag = "MEME",
        )
        if (!ProfitExitTruth8163.acceptProceeds8168(ts, reason, rayPlan7311.rawAmount, built7311.outLamports, raySlip7311)) return null
        return sendRaydiumBuilt8083(wallet, c, built7311, fastLand, ts.mint)
    }

    private fun drainExit8083(reason: String): Boolean =
        com.lifecyclebot.engine.sell.SellSafetyPolicy.maxSlippageBps(reason) > 1200 &&
            (com.lifecyclebot.engine.sell.SellSafetyPolicy.isHardRug(reason) ||
                com.lifecyclebot.engine.sell.SellSafetyPolicy.isManualEmergency(reason) ||
                com.lifecyclebot.engine.sell.ProtectiveExitClass7807.acceptsPoorImpact(reason))

    /**
     * V5.0.8083 — the first route missed: send the racing Raydium build before the Jupiter ladder when it is ready
     * (drain exits wait briefly; others never block) and pays at least the Jupiter quote. One signed tx; null = not used
     * or not landed (the serial ladder continues exactly as before).
     */
    private fun trySellRace8083(ts: TokenState, wallet: SolanaWallet, c: com.lifecyclebot.data.BotConfig,
                                race: com.lifecyclebot.engine.sell.SellRouteRace8083.Race?, reason: String, jupiterOut: Long?,
                                fastLand: Boolean, sellTradeKey: String): com.lifecyclebot.engine.sell.TxResult8087? {
        if (race == null || race.sent) return null
        if (com.lifecyclebot.engine.sell.StopRoute8189.skipRaydium8189(ts.mint, reason)) return null  // V5.0.8189
        val drain = drainExit8083(reason)
        val built = race.readyOrNull(if (drain) com.lifecyclebot.engine.sell.SellRouteRace8083.DRAIN_WAIT_MS else 0L)
        if (built == null || !race.fresh() || !com.lifecyclebot.engine.sell.SellRouteRace8083.preferRaydium(built, drain, jupiterOut)) {
            com.lifecyclebot.engine.sell.SellRouteRace8083.selected(if (built == null) "JUPITER_RACE_NOT_READY" else "JUPITER", ts.mint, System.currentTimeMillis() - race.startedAtMs)
            return null
        }
        if (!ProfitExitTruth8163.acceptProceeds8168(ts, reason, race.rawAmount, built.outLamports, com.lifecyclebot.engine.sell.SellSafetyPolicy.maxSlippageBps(reason))) return null
        race.sent = true
        com.lifecyclebot.engine.sell.SellRouteRace8083.selected("RAYDIUM", ts.mint, System.currentTimeMillis() - race.startedAtMs)
        var landed: com.lifecyclebot.engine.sell.TxResult8087? = null
        try { landed = sendRaydiumBuilt8083(wallet, c, built, fastLand, ts.mint, race) } catch (e: Throwable) {
            com.lifecyclebot.engine.sell.StopRoute8189.noteVenueFailure8189(ts.mint, com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Route8144.RAYDIUM)  // V5.0.8189
            try { ForensicLogger.lifecycle("SELL_RACE_RAYDIUM_SEND_FAILED_8083", "mint=${ts.mint.take(10)} err=${security.sanitiseForLog(e.message ?: "send_failed").take(140)}") } catch (_: Throwable) {}
        }
        // V5.0.8087 — "landed" means chain-confirmed; a kept signature with an unknown outcome is its own count.
        try { PipelineHealthCollector.labelInc(when {
            landed?.confirmed == true -> "SELL_RACE_RAYDIUM_LANDED_8083"
            landed != null -> "SELL_RACE_RAYDIUM_OUTCOME_UNKNOWN_8087"
            else -> "SELL_RACE_RAYDIUM_NOT_LANDED_8083"
        }) } catch (_: Throwable) {}
        LiveTradeLogStore.log(sellTradeKey, ts.mint, ts.symbol, "SELL",
            if (landed?.confirmed == true) LiveTradeLogStore.Phase.TX_CHAIN_CONFIRMED else if (landed != null) LiveTradeLogStore.Phase.TX_SUBMIT_OUTCOME_UNKNOWN else LiveTradeLogStore.Phase.SELL_TX_BUILT,
            "RACE→RAYDIUM @ ${race.slipBps}bps | out≈${built.outLamports} lamports vs jupiter=${jupiterOut ?: 0} | state=${landed?.state ?: "NOT_SUBMITTED"}",
            slippageBps = race.slipBps, traderTag = "MEME")
        return landed
    }

    /**
     * V5.0.8308 — liveSellInScope7314's "first route missed" step (replaces the bare trySellRace8083 call, ART budget):
     * the racing Raydium build when it is ready; otherwise, when this emergency's PumpPortal sell was just PROVEN expired
     * and no aggregator quote is in hand (the Jupiter ladder will not run this attempt), one Jupiter sell now — fresh
     * quote, fresh blockhash, urgent priority / tip, Helius Sender or Ultra — instead of waiting for the next attempt.
     * SignedTxLedger8085 still refuses to sign while any sell of the mint is unresolved (no double sell).
     */
    private fun raceOrResend8308(ts: TokenState, wallet: SolanaWallet, c: com.lifecyclebot.data.BotConfig,
                                 race: com.lifecyclebot.engine.sell.SellRouteRace8083.Race?, reason: String, jupiterOut: Long?,
                                 fastLand: Boolean, sellTradeKey: String, confirmedSellUiQty: Double): String? {
        // V5.0.9528 — a ready unsigned prebuild cannot override this stop's existing Jupiter-first policy.
        // The quote is already in hand: run its broadcast ladder now. Raydium remains the serial fallback
        // after that ladder; an adopted signature still bypasses this helper at the caller.
        if (jupiterOut != null && jupiterFirstFor8189(ts, reason)) return null
        trySellRace8083(ts, wallet, c, race, reason, jupiterOut, fastLand, sellTradeKey)?.signature?.let { return it }
        if (!com.lifecyclebot.engine.sell.EmergencySellRoute8308.shouldResendViaJupiter8308(ts.mint, reason, jupiterOut != null)) return null
        return try {
            val plan = recalcSellPlanForProcessor(ts = ts, wallet = wallet, processor = "JUPITER_ULTRA_METIS", requestedUiQty = confirmedSellUiQty,
                exitReason = reason, sellTradeKey = sellTradeKey, traderTag = "MEME") ?: return null
            val slip = com.lifecyclebot.engine.sell.SellSafetyPolicy.ladder(reason, emergencyAttempt7807(ts)).firstOrNull()
                ?: com.lifecyclebot.engine.sell.SellSafetyPolicy.initialSlippageBps(reason)
            val q = getQuoteWithSlippageGuard(ts.mint, JupiterApi.SOL_MINT, plan.rawAmount, slip, isBuy = false, sellTaker = wallet.publicKeyB58)
            val cap = com.lifecyclebot.engine.sell.SellSafetyPolicy.maxSlippageBps(reason).coerceAtLeast(slip)
            if (!ProfitExitTruth8163.acceptQuote(ts, reason, q, cap)) return null
            val tx = buildTxWithRetry(q, wallet.publicKeyB58, dynamicSlippageMaxBps = cap, senderTipLamports = effectiveSenderTipLamports(c, urgent = true))
            val sent = sellSend8085(wallet, ts.mint, tx, c.jitoEnabled && !q.isUltra, effectiveJitoTipLamports(c, urgent = true),
                if (q.isUltra) tx.requestId else null, c, sellTradeKey)
            logSentSell8087(sent, sellTradeKey, ts, slip, 1, "✅ Expired-resend sell confirmed via Jupiter (8308)", "⏳ Expired-resend sell via Jupiter (8308)")
            sent.signature.ifBlank { null }
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            try {
                PipelineHealthCollector.labelInc("EMERGENCY_SELL_EXPIRED_RESEND_FAILED_8308")
                ForensicLogger.lifecycle("EMERGENCY_SELL_EXPIRED_RESEND_FAILED_8308", "mint=${ts.mint.take(10)} err=${security.sanitiseForLog(e.message ?: e.javaClass.simpleName).take(140)}")
            } catch (_: Throwable) {}
            null
        }
    }

    private fun recalcSellPlanForProcessor(
        ts: TokenState,
        wallet: SolanaWallet,
        processor: String,
        requestedUiQty: Double,
        exitReason: String = processor,
        fraction: Double? = null,
        sellTradeKey: String? = null,
        traderTag: String = "MEME",
    ): ProcessorAmountPlanner.SellPlan? {
        hotSellPlan8153(ts, wallet, processor, exitReason, fraction, sellTradeKey, traderTag)?.let { return it }  // V5.0.8153
        return ProcessorAmountPlanner.planSell(
            ts = ts,
            wallet = wallet,
            processor = processor,
            requestedUiQty = requestedUiQty,
            exitReason = exitReason,
            fraction = fraction,
            sellTradeKey = sellTradeKey,
            traderTag = traderTag,
        )
    }

    /**
     * V5.0.8153 — an EMERGENCY full exit's processor plan from the proven holding (or one bounded parallel read) instead
     * of ProcessorAmountPlanner's serial whole-wallet read + re-read (up to ~20 s on a hanging provider, once per
     * processor: race, Jupiter, PumpPortal, Raydium). Same sizing rule as the planner — min(canonical remaining, wallet),
     * scale must match — and the planner still builds the plan (planSellFromConfirmed). Any order signed or resolved for
     * the mint after the read spends the proof, so a retry is re-sized from a fresh wallet read. Null: the planner reads.
     */
    private fun hotSellPlan8153(ts: TokenState, wallet: SolanaWallet, processor: String, exitReason: String, fraction: Double?,
                                sellTradeKey: String?, traderTag: String): ProcessorAmountPlanner.SellPlan? {
        if (ts.position.isPaperPosition) return null
        return try {
            val emergency = com.lifecyclebot.engine.sell.StopLatencyWiring8153.emergencyNow8153(ts.mint, exitReason)
            if (!com.lifecyclebot.engine.sell.StopLatencyCore8153.fastPlanEligible8153(emergency, fraction, processor)) return null
            val held = com.lifecyclebot.engine.sell.StopLatencyWiring8153.emergencyHolding8153(wallet, ts.mint) ?: return null
            val canonical = ProcessorAmountPlanner.canonicalSellPosition8527(ts, exitReason) ?: return null
            val raw = com.lifecyclebot.engine.sell.StopLatencyCore8153.fullExitRaw8153(
                held.raw, held.decimals, canonical.remainingQtyRaw, canonical.quantityScale,
            ) ?: return null
            val plan = ProcessorAmountPlanner.planSellFromConfirmed(
                ts = ts, processor = processor,
                requestedRaw = raw,
                requestedUi = com.lifecyclebot.engine.truth.CanonicalTokenAmount(raw, held.decimals).uiDoubleForDisplay(),
                walletRaw = held.raw,
                walletUi = com.lifecyclebot.engine.truth.CanonicalTokenAmount(held.raw, held.decimals).uiDoubleForDisplay(),
                decimals = held.decimals, sellTradeKey = sellTradeKey, traderTag = traderTag,
            )
            PipelineHealthCollector.labelInc("STOP_LATENCY_HOT_SELL_PLAN_8153")
            plan
        } catch (_: Throwable) { null }
    }

    /** V5.0.3764 — single fee authority for live tx builders. */
    private fun effectiveJitoTipLamports(c: com.lifecyclebot.data.BotConfig, urgent: Boolean = false): Long {
        if (!c.jitoEnabled) return 0L
        val dynamic = try { com.lifecyclebot.network.JitoTipFetcher.getDynamicTip(c.jitoTipLamports) } catch (_: Throwable) { c.jitoTipLamports }
        val floored = maxOf(dynamic, c.jitoTipLamports, 200_000L)
        return if (urgent) (floored * 2L).coerceAtMost(1_000_000L) else floored
    }

    /** Sender's required in-transaction tip is independent of the optional
     * legacy Jito bundle toggle. The configured tip policy remains bounded;
     * Sender transport is selected only after the binary envelope proves both
     * this tip and a Compute Budget unit-price instruction. */
    private fun effectiveSenderTipLamports(c: com.lifecyclebot.data.BotConfig, urgent: Boolean = false): Long {
        val dynamic = if (c.jitoEnabled) {
            try { com.lifecyclebot.network.JitoTipFetcher.getDynamicTip(c.jitoTipLamports) } catch (_: Throwable) { c.jitoTipLamports }
        } else c.jitoTipLamports
        val floored = maxOf(dynamic, c.jitoTipLamports, 200_000L)
        return if (urgent) (floored * 2L).coerceAtMost(1_000_000L) else floored
    }

    /**
     * V5.0.8151 — the Sender tip by urgency. An urgent / emergency send pays [effectiveSenderTipLamports] exactly as
     * before; an ORDINARY one (discretionary entry, top-up, non-urgent slice) pays the SWQOS-only minimum with headroom
     * (HeliusSender posts to `/fast?swqos_only=true`; CostTrim8151).
     */
    private fun costSenderTip8151(c: com.lifecyclebot.data.BotConfig, urgent: Boolean, ordinary: Boolean, entry: Boolean = false,
                                  ticketSol8369: Double = 0.0, pump8369: Boolean = false, mint8369: String = ""): Long {
        val legacy = effectiveSenderTipLamports(c, urgent)
        val tip8151 = CostTrim8151.senderTipLamports8151(if (ordinary) CostTrim8151.Urgency8151.ORDINARY else CostTrim8151.Urgency8151.URGENT, legacy)
        // V5.0.8369 — an ordinary (not grabbed) BUY keeps tip + priority within 0.5 % of its ticket (Costs8369); 0 = the
        // standard RPC / Jupiter path when Sender's minimum does not fit. Sells never take this branch (entry = false).
        val grabbed8369 = mint8369.isNotBlank() && (try { RunnerGrab7967.isGrabbed7980(mint8369) } catch (_: Throwable) { false })
        val tip = if (entry && !urgent && !grabbed8369) Costs8369.entryTip8369(tip8151, ticketSol8369, pump8369) else tip8151
        try { CostMeter8151.noteTip8151(tip, legacy, entry) } catch (_: Throwable) {}
        return tip
    }

    /**
     * V5.0.8378 — a SELL's Sender tip by what the sell is. Every sell used to pay the legacy 200k-lamport floor
     * ([effectiveSenderTipLamports]), ~0.85 % of a 0.024 SOL ticket per exit, so the round trip (and every entry's 1.5x bar)
     * carried it. An ordinary exit (take-profit, trail, time, rotation, dust, orphan) now pays the SWQOS ordinary tip
     * (CostTrim8151, the same tip ordinary partial slices pay since 8151). Protective exits keep the full floor: an urgent
     * send ([urgent]: drain / profit capture / runner break), a stop / hard stop / rug / manual exit, a structural
     * emergency, and any mint whose previous sell was accepted and never landed (pay to land on the retry).
     */
    private fun sellSenderTip8378(c: com.lifecyclebot.data.BotConfig, reason: String?, mint: String, urgent: Boolean): Long {
        val legacy = effectiveSenderTipLamports(c, urgent)
        val protective = CostTrim8151.sellProtective8378(reason, urgent, mint.isNotBlank() && sellUnlanded8164(mint))
        val tip = if (protective) legacy else CostTrim8151.senderTipLamports8151(CostTrim8151.Urgency8151.ORDINARY, legacy)
        try { CostMeter8151.noteSellTip8378(tip, protective) } catch (_: Throwable) {}
        return tip
    }

    /** V5.0.8378 — liveSellInScope7314's short forms (ART method budget: that method may only shrink). */
    private fun sellTip8378(c: com.lifecyclebot.data.BotConfig, reason: String, ts: TokenState, urgent: Boolean): Long =
        sellSenderTip8378(c, reason, ts.mint, urgent)

    /** V5.0.8151 — an entry is ORDINARY unless the runner grab marked it to land next slot (RunnerGrab7967). */
    private fun entryOrdinary8151(mint: String): Boolean = false   // V5.0.8337 — entries pay to land, as at 8114 (PumpPortal landed 3/18 vs Jupiter 25/25 after the 8151 trim); the 8169/8173 urgent exemptions are moot while every entry is URGENT

    /** V5.0.8151 — a PumpPortal sell label that is a non-urgent profit slice (not its rescue). */
    private fun ordinarySliceLabel8151(labelTag: String): Boolean = labelTag.startsWith("PARTIAL-") && !labelTag.contains("RESCUE")

    /** V5.0.8151 — an ordinary PumpPortal buy's slippage from the pool impact model (PaperVenueCost7287); urgent keeps 10%. */
    private fun costPumpBuySlip8151(ts: TokenState, sol: Double): Int {
        if (!entryOrdinary8151(ts.mint)) return DecisionWindow9145.MAX_BUY_SLIP_PCT_9145   // V5.0.9145 — was 10
        val impact = try {
            com.lifecyclebot.engine.truth.PaperVenueCost7287.impactPct(ts.mint, sol, ts.lastLiquidityUsd, WalletManager.lastKnownSolPrice)
        } catch (_: Throwable) { Double.NaN }
        return minOf(CostTrim8151.ordinaryPumpBuySlipPct8151(impact, 10), DecisionWindow9145.MAX_BUY_SLIP_PCT_9145)   // V5.0.9145
    }

    /**
     * V5.0.8151 — preflight an ORDINARY PumpPortal buy before it is signed: Sender and the fan-out send with
     * skipPreflight, so a doomed buy used to pay its fees on chain. A definite simulation failure returns true (the
     * caller falls through to the Jupiter ladder, which simulates its own build); an unavailable or slow simulator
     * (budget 900 ms) proves nothing and the buy proceeds exactly as before.
     */
    private fun costPumpBuySimRefused8151(ts: TokenState, txBase64: String, wallet: SolanaWallet, tradeKey: String): Boolean {
        if (!entryOrdinary8151(ts.mint)) return false
        if (!BuySim9235.pumpPortalBuySim9235()) { BuySim9235.notePumpPortalSkipped9235(); return false }   // V5.0.9235 — no preflight in front of the entry
        val err = CostMeter8151.runBounded8151(900L) { jupiter.simulateSwap(txBase64, wallet.rpcUrl) }
        if (!CostTrim8151.simDefiniteReject8151(err)) return false
        try {
            CostMeter8151.noteSimRefused8151()
            PipelineHealthCollector.labelInc("COST_PUMP_BUY_SIM_REFUSED_8151")
            LiveTradeLogStore.log(tradeKey, ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.BUY_SIM_FAIL,
                "PUMP-FIRST preflight failed (not signed, no fee paid) → Jupiter ladder: ${err?.take(100)}", traderTag = "MEME")
        } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.8151 — the cheapest executable route for an ORDINARY buy: a pump mint whose curve is confirmed COMPLETE on
     * chain (SellRouteVenueProbe8144 / ParallelMarkFanout7088 complete flag) trades in a PumpSwap / Raydium pool the
     * aggregator routes without PumpPortal's 0.5% fee. Once per mint per 10 min (a second attempt keeps PumpPortal
     * first). Never blocks on the network: an unconfirmed venue keeps the legacy order and warms the probe.
     */
    /** V5.0.8693 — is [mint] on an active (not graduated) pump.fun bonding curve: the only place PumpPortal may trade. */
    private fun onActivePumpCurve8693(mint: String): Boolean = try {
        com.lifecyclebot.engine.sell.SellRouteEndpoint8144.pumpPortalVenue8693(
            com.lifecyclebot.network.PumpCurveKeys7269.keyFor(mint) != null || com.lifecyclebot.network.PumpFunDirectApi.isPumpFunMint(mint),
            com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint))
    } catch (_: Throwable) { false }

    private fun costAggregatorFirst8151(ts: TokenState, wallet: SolanaWallet): Boolean {
        val cached = try { com.lifecyclebot.engine.sell.SellRouteVenueProbe8144.cached8144(ts.mint).name } catch (_: Throwable) { "UNKNOWN" }
        val graduated = try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(ts.mint) } catch (_: Throwable) { false }
        val venue = if (cached == "UNKNOWN" && graduated) "PUMPSWAP" else cached
        if (cached == "UNKNOWN") try { com.lifecyclebot.engine.sell.SellRouteVenueProbe8144.prewarm8144(wallet, ts.mint) } catch (_: Throwable) {}
        // superseded by V5.0.8369 — the ORDINARY-only, graduated-only rule (aggregatorFirstForCost8151) kept every curve buy on
        // PumpPortal (0.5 %/side, landed 3/17) while Jupiter routes the pump.fun curve fee-free and landed 18/18: a curve buy
        // goes Jupiter first whenever Jupiter quotes the mint; PumpPortal only when it has no route (Costs8369).
        val graduatedPool8369 = venue == "PUMPSWAP" || venue == "RAYDIUM"
        // V5.0.9127 — decided BEFORE the Jupiter route probe below (up to 1.2 s, cached 60 s), which it never reads: 9117
        //    placed it after, so every local curve buy first waited on a Jupiter quote it then ignored.
        // V5.0.9117 — a live pump.fun curve is bought venue-first while the local curve build is on: it is built here from
        //    the curve account (no Jupiter quote/build/simulate, no PumpPortal fee) and sent through Helius Sender.
        if (com.lifecyclebot.network.PumpLocalProof9117.enabled9117() && ((!graduatedPool8369 &&
            ((try { LiquidityOwnership8522.pumpCurveLive9007(ts.mint) } catch (_: Throwable) { false }) || localCurveCandidate9231(ts))) ||   // V5.0.9231 — the build reads its own curve
            (venue == "PUMPSWAP" && localPumpPool9118(ts.mint)))) {   // V5.0.9118 — + its pump pool
            // superseded by V5.0.9206 — the local build was noted (and so priced, 0.5 % a side) as PumpPortal's route; was noteBuyRoute8369(ts.mint, "PUMPPORTAL")
            try { PipelineHealthCollector.labelInc("BUY_LOCAL_PUMP_FIRST_9117"); Costs8369.noteBuyRoute8369(ts.mint, com.lifecyclebot.network.PumpLocalProof9117.ROUTE_9206) } catch (_: Throwable) {}
            return false
        }
        val quotes8369 = if (graduatedPool8369) null else costJupiterQuotes8369(ts)
        // V5.0.8476 — a degraded Jupiter builder sends a curve coin's buy PumpPortal-first (built locally, sent via Helius Sender).
        val degraded8476 = try {
            val st = ApiHealthMonitor.snapshot()["jupiter"]
            Costs8369.jupiterBuilderDegraded8476(com.lifecyclebot.network.JupiterApi.swapBuildDegraded8089(),
                st?.successRate() ?: 1.0,
                if (st == null) 0 else st.successes.get() + st.failures4xx.get() + st.failures5xx.get() + st.networkErrors.get())
        } catch (_: Throwable) { false }
        if (degraded8476) try { PipelineHealthCollector.labelInc("BUY_PUMP_FIRST_JUPITER_DEGRADED_8476") } catch (_: Throwable) {}
        // V5.0.8489 — a slow Jupiter (8488: buy quote avg 2.0 s, max 8.7 s) sends a PumpPortal-routable buy venue-first too.
        if (try { com.lifecyclebot.network.JupiterLatency.slow() } catch (_: Throwable) { false }) {
            try { PipelineHealthCollector.labelInc("BUY_VENUE_FIRST_JUPITER_SLOW_8489") } catch (_: Throwable) {}
            try { Costs8369.noteBuyRoute8369(ts.mint, "PUMPPORTAL") } catch (_: Throwable) {}
            return false
        }
        val jupiterFirst8369 = Costs8369.jupiterFirstForBuy8369(venue, quotes8369, CostMeter8151.aggregatorTriedRecently8151(ts.mint), Costs8369.jupiterBuysFailing8369(), Costs8369.pumpBuysLanding8418(), degraded8476)
        try { Costs8369.noteBuyRoute8369(ts.mint, if (jupiterFirst8369) "JUPITER" else "PUMPPORTAL") } catch (_: Throwable) {}
        if (!jupiterFirst8369) return false
        try {
            CostMeter8151.noteAggregatorFirst8151(ts.mint)
            PipelineHealthCollector.labelInc("COST_BUY_AGGREGATOR_FIRST_8151")
            ForensicLogger.lifecycle("COST_BUY_AGGREGATOR_FIRST_8151", "mint=${ts.mint.take(10)} symbol=${ts.symbol} venue=$venue jupiterQuotes8369=$quotes8369 saves=${CostTrim8151.PUMPPORTAL_FEE_PCT_PER_SIDE_8151}%/side")
        } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.8369 — does Jupiter quote a buy of [ts] (SOL -> mint at the ticket)? Cached per mint (60 s yes / 30 s no); a
     * probe that does not answer within Costs8369.JUP_PROBE_BUDGET_MS_8369 proves nothing (null: V5.0.8413 keeps Jupiter first; only a definite no-route sends PumpPortal first).
     */
    private fun costJupiterQuotes8369(ts: TokenState): Boolean? {
        Costs8369.cachedJupiterQuotes8369(ts.mint)?.let { return it }
        val probeLamports8369 = (CostMeter8151.ticketSol8151(Costs8369.DEFAULT_TICKET_SOL_8369) * 1e9).toLong().coerceAtLeast(1_000_000L)
        val answer = CostMeter8151.runBounded8151(Costs8369.JUP_PROBE_BUDGET_MS_8369) {
            try {
                val q = jupiter.getQuote(JupiterApi.SOL_MINT, ts.mint, probeLamports8369, 500)
                if (q.outAmount > 0L) "OK" else "NO"
            } catch (_: Exception) { "NO" }
        } ?: return null
        val ok = answer == "OK"
        Costs8369.noteJupiterQuote8369(ts.mint, ok)
        try { PipelineHealthCollector.labelInc(if (ok) "COST_BUY_JUPITER_QUOTES_CURVE_8369" else "COST_BUY_JUPITER_NO_ROUTE_8369") } catch (_: Throwable) {}
        return ok
    }

    /**
     * V5.0.8151 — a partial slice whose fixed exit fees (measured network fee + sell tip) exceed
     * CostTrim8151.partialFixedFeeMaxShare8151 of its proceeds is not sold. Tier 1-3 exits never wait.
     */
    private fun costPartialFixedRefused8151(ts: TokenState, proceedsSol: Double, reason: String, fraction: Double): Boolean {
        val rank = try { RunnerExitContract8136.tierOf8136(reason).rank } catch (_: Throwable) { 1 }
        val fixed = CostMeter8151.sellLegFixedSol8151()
        if (!CostTrim8151.partialFixedFeeRefused8151(fixed, proceedsSol, CostTrim8151.partialFixedFeeMaxShare8151, rank)) return false
        try {
            CostMeter8151.notePartialFixedHeld8151()
            PipelineHealthCollector.labelInc("COST_PARTIAL_FIXED_FEE_HELD_8151")
            ForensicLogger.lifecycle("COST_PARTIAL_FIXED_FEE_HELD_8151", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=${reason.take(48)} " +
                "fraction=${"%.3f".format(fraction)} proceeds=${"%.6f".format(proceedsSol)} fixedFee=${"%.6f".format(fixed)} action=keep_inventory")
        } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.8489 — the strict stop is never tighter than the lane's own stop on a runner lane (V5.0.7335) nor on a healthy /
     * neutral coin: the predicted-slippage pull-in turned a -8..-10 % lane stop into STRICT_SL_-4 (8488: QUALITY 2gTbp2)
     * while measured fills slip ~0.5 %. A deteriorating coin (weakening / dying / rug-like) keeps the tighter stop.
     */
    private fun laneHeldStop8489(runnerLane: Boolean, tier: com.lifecyclebot.engine.truth.CanonicalTokenMetricsSnapshot6725.HealthTier?,
                                 laneStop: Double, metricStop: Double): Double {
        val healthy = tier == null || tier == com.lifecyclebot.engine.truth.CanonicalTokenMetricsSnapshot6725.HealthTier.HEALTHY_RUNNER ||
            tier == com.lifecyclebot.engine.truth.CanonicalTokenMetricsSnapshot6725.HealthTier.HEALTHY_STABLE ||
            tier == com.lifecyclebot.engine.truth.CanonicalTokenMetricsSnapshot6725.HealthTier.NEUTRAL
        if (!((runnerLane || healthy) && laneStop < metricStop)) return metricStop
        try { PipelineHealthCollector.labelInc(if (runnerLane) "RUNNER_STOP_HELD_AT_LANE_STOP_7335" else "STOP_HELD_AT_LANE_STOP_8489") } catch (_: Throwable) {}
        return laneStop
    }

    /** V5.0.8489 — a live position on [ts]'s mint is already open (runtime or canonical) with tokens. */
    private fun liveMintAlreadyHeld8489(ts: TokenState): Boolean {
        val p = ts.position
        if (p.isOpen && !p.isPaperPosition && p.qtyToken > 0.0) return true
        return try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.firstOpenForMint(ts.mint, "live")
                ?.let { it.remainingQtyRaw.signum() > 0 } == true
        } catch (_: Throwable) { false }
    }

    private fun recalcBuyPlanForProcessor(
        ts: TokenState,
        wallet: SolanaWallet,
        processor: String,
        requestedSol: Double,
        priorityFeeSol: Double = 0.0,
        jitoTipLamports: Long = 0L,
        tradeKey: String? = null,
        traderTag: String = "MEME",
    ): ProcessorAmountPlanner.BuyPlan? {
        return ProcessorAmountPlanner.planBuy(
            ts = ts,
            wallet = wallet,
            processor = processor,
            requestedSol = requestedSol,
            priorityFeeSol = priorityFeeSol,
            jitoTipLamports = jitoTipLamports,
            tradeKey = tradeKey,
            traderTag = traderTag,
        )
    }

    private fun blockIfSellInFlight(ts: TokenState, reason: String, tradeKey: String? = null): Boolean {
        val rU = reason.uppercase()
        val isUnconditionalSafety = rU.contains("HARD_FLOOR") || rU.contains("CATASTROPHE") ||
            rU.contains("RUG") || rU.contains("DRAIN") || rU.contains("SHUTDOWN") || rU.contains("MANUAL") ||
            rU.contains("HONEYPOT") || rU.contains("DEV_DUMP") || rU.contains("DEV_SELL") ||
            rU.contains("STRICT_SL") || rU.contains("HARD_STOP") || rU.contains("STOP_LOSS") ||
            rU.contains("EXIT-RESCUE") || rU.contains("EXIT_RESCUE") ||
            rU.contains("EXIT-DRAIN-RESCUE") || rU.contains("RAPID_CATASTROPHE") ||
            rU.contains("LIQUIDITY_REMOVED") || rU.contains("WALLET_DRAIN") ||
            // V5.0.7807 — B3: the whole shared emergency class punches through (Field Manual L311).
            com.lifecyclebot.engine.sell.ProtectiveExitClass7807.isEmergency(reason)

        // V5.0.4151 — strict/catastrophe exits override recovered-hold grace.
        // Previously RecoveredHoldGuard ran before the safety punch-through and
        // could return true for STRICT_SL/CATASTROPHE, creating -98% MOONSHOT
        // stop rows. Safety exits must always continue to sell route selection.
        try {
            // V5.0.7931 — the live pnl lets a green recovered position cash a winner.
            val pnl7931 = try { com.lifecyclebot.engine.OpenPnlSanity.inspect(ts, "RecoveredHoldGuard7931/${ts.mint.take(8)}", emit = false).takeIf { it.ok }?.pnlPct } catch (_: Throwable) { null } ?: Double.NaN
            if (RecoveredHoldGuard.shouldSuppress(ts.mint, reason, pnl7931) && !isUnconditionalSafety) {
                LiveTradeLogStore.log(
                    tradeKey ?: LiveTradeLogStore.keyFor(ts.mint, ts.position.entryTime),
                    ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
                    "HOLD_PROTECTED_EXIT_SUPPRESSED reason=$reason graceRemainMs=${RecoveredHoldGuard.graceRemainingMs(ts.mint)}",
                    traderTag = "MEME",
                )
                ForensicLogger.lifecycle(
                    "HOLD_PROTECTED_EXIT_SUPPRESSED",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason " +
                    "remainMs=${RecoveredHoldGuard.graceRemainingMs(ts.mint)} cause=RECOVERED_HOLD_GRACE"
                )
                PipelineHealthCollector.labelInc("HOLD_PROTECTED_EXIT_SUPPRESSED")
                return true   // BLOCK the sell — held by recovered grace
            }
        } catch (_: Throwable) { }
        if (isUnconditionalSafety) {
            try {
                PipelineHealthCollector.labelInc(if (rU.contains("CATASTROPHE")) "CATASTROPHE_OVERRIDE_PROFIT_LOCK" else "STRICT_SL_OVERRIDE_HOLD")
            } catch (_: Throwable) {}
        }

        val stateReason = HostWalletTokenTracker.sellBlockReason(ts.mint)
        // V5.9.1522 — unconditional safety reasons PUNCH THROUGH a stale in-flight
        // block. A -15% hard floor / catastrophe / rug exit must never wait behind
        // a leaked SELL_BLOCKED_ALREADY_IN_PROGRESS (operator: positions bled to
        // -50%/-97% while a prior sell attempt's lock was stuck). These reasons
        // additionally clear the stale marker so the fresh stop proceeds now.
        // V5.0.4103 / V5.0.4151 — full-exit + stop-loss class punches through too.
        // isUnconditionalSafety is computed before recovered-hold suppression so
        // hold/profit-lock grace cannot suppress STRICT_SL/RAPID_CATASTROPHE.
        if (stateReason != null && isUnconditionalSafety) {
            // V5.0.4103 — also raise the lease intent priority so any active
            // worker switching context (route refresh / retry pick) reads the
            // new emergency reason instead of an older trail/partial.
            try {
                val severity = com.lifecyclebot.engine.sell.SellIntentSeverity.forReason(reason)
                com.lifecyclebot.engine.sell.CloseLease.raiseIntent(ts.mint, reason, severity)
            } catch (_: Throwable) {}
            try { ForensicLogger.lifecycle("SELL_INFLIGHT_PRIORITY_RAISED_7835", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason state=$stateReason") } catch (_: Throwable) {}
            return true // The existing worker retains its lock and consumes the raised reason.
        }
        if (stateReason != null && !com.lifecyclebot.engine.sell.SellSafetyPolicy.isManualEmergency(reason)) {
            // V5.9.967 — z43-D SellSpamGuard: suppress duplicate blocked-log
            // floods. Higher-priority reasons (rug/manual/hard_stop) punch
            // through immediately; lower-priority (trail/partial) cool down 30s.
            if (com.lifecyclebot.engine.sell.SellSpamGuard.shouldLogBlocked(ts.mint, reason)) {
                LiveTradeLogStore.log(
                    tradeKey ?: LiveTradeLogStore.keyFor(ts.mint, ts.position.entryTime),
                    ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
                    "SELL_BLOCKED_ALREADY_IN_PROGRESS state=$stateReason reason=$reason", traderTag = "MEME",
                )
            }
            return true
        }
        // V5.9.775 — EMERGENT MEME stale-lock auto-recovery.
        // Previously isLocked returned true for any entry, including
        // leaked locks that never released. Now SellExecutionLocks
        // has a 60 s TTL and isLocked() lazy-evicts stale entries —
        // so reaching this branch genuinely means a sell is in flight
        // within the TTL window. Still emit the canonical
        // SELL_BLOCKED_ALREADY_IN_PROGRESS line with the lock age so
        // operator can spot churn.
        if (com.lifecyclebot.engine.sell.SellExecutionLocks.isLocked(ts.mint)) {
            val ageMs = com.lifecyclebot.engine.sell.SellExecutionLocks.ageMs(ts.mint) ?: 0L
            // V5.9.967 — z43-D SellSpamGuard wrap.
            if (com.lifecyclebot.engine.sell.SellSpamGuard.shouldLogBlocked(ts.mint, reason)) {
                LiveTradeLogStore.log(
                    tradeKey ?: LiveTradeLogStore.keyFor(ts.mint, ts.position.entryTime),
                    ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
                    "SELL_BLOCKED_ALREADY_IN_PROGRESS lock=true ageMs=$ageMs reason=$reason", traderTag = "MEME",
                )
            }
            return true
        }
        return false
    }

    private fun reflectInt(target: Any?, vararg names: String): Int? {
        for (name in names) {
            val value = reflectValue(target, name) ?: continue
            when (value) {
                is Number -> return value.toInt()
                is String -> value.toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun reflectDouble(target: Any?, vararg names: String): Double? {
        for (name in names) {
            val value = reflectValue(target, name) ?: continue
            when (value) {
                is Number -> return value.toDouble()
                is String -> value.toDoubleOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun reflectValue(target: Any?, name: String): Any? {
        if (target == null) return null
        val cls = target.javaClass

        try {
            val field = cls.getDeclaredField(name)
            field.isAccessible = true
            return field.get(target)
        } catch (_: Exception) {
        }

        val suffix = if (name.isEmpty()) name else name.substring(0, 1).uppercase() + name.substring(1)
        val methodNames = arrayOf("get$suffix", "is$suffix", name)

        for (methodName in methodNames) {
            try {
                val method = cls.methods.firstOrNull { it.name == methodName && it.parameterCount == 0 } ?: continue
                return method.invoke(target)
            } catch (_: Exception) {
            }
        }

        return null
    }

    // ── position sizing ───────────────────────────────────────────────

    /**
     * V5.0.7884 — Cortex Phase 0 (Sizing S4). A row's own mode decides; the
     * position flag is consulted only when the row has none. Position() defaults
     * to isPaperPosition=true, so a LIVE row recorded after ts.position was reset
     * was labelled PAPER_SIMULATED and fed to the learners as paper.
     */
    private fun isPaperRow7884(mode: String, ts: TokenState): Boolean =
        if (mode.isNotBlank()) mode.equals("paper", true) else ts.position.isPaperPosition

    /**
     * Smart position sizing — delegates to SmartSizer.
     * Size scales with wallet balance, conviction, win rate, and drawdown.
     * Returns 0.0 if sizing conditions block the trade (drawdown circuit breaker etc.)
     */
    fun buySizeSol(
        entryScore: Double,
        walletSol: Double,
        currentOpenPositions: Int = 0,
        currentTotalExposure: Double = 0.0,
        walletTotalTrades: Int = 0,
        liquidityUsd: Double = 0.0,
        mcapUsd: Double = 0.0,
        // NEW: AI-driven parameters
        aiConfidence: Double = 50.0,
        phase: String = "unknown",
        source: String = "unknown",
        brain: BotBrain? = null,
        setupQuality: String = "C",    // A+ / B / C from strategy
        ts: TokenState? = null,        // V5.9.69: optional — enables PatternClassifier boost
        laneMode: String = "",         // V5.9.718 — trading lane for phase-aware size scaling
    ): Double {
        val isPaperMode = isPaperRT()

        // V5.9.69: PatternClassifier boost — additive on aiConfidence plus a
        // sizing multiplier. Paper-only gate enforced inside the classifier
        // (returns 0 / 1.0 in live until it has 50 live samples @ 55% wr).
        var adjustedConfidence = aiConfidence
        var patternSizeMult = 1.0
        if (ts != null) {
            try {
                val feats = PatternClassifier.extract(ts)
                val boost = PatternClassifier.getConfidenceBoost(feats, isPaperMode)
                if (boost != 0) {
                    adjustedConfidence = (aiConfidence + boost).coerceIn(0.0, 100.0)
                }
                patternSizeMult = PatternClassifier.getSizeMultiplier(feats, isPaperMode)
            } catch (_: Exception) {}
        }

        // ── V5.9.817 — BehaviorAI MEME path wire-up (AGI campaign push 6) ──
        // CryptoAltTrader already consumes BehaviorAI.getSizingMultiplier (see
        // CryptoAltTrader.hiveEntryModifier, V5.9.x). Meme path had three dark
        // consumers per audit_v5.9.811_dormant_agi.md TIER 1.1:
        //   getSizingMultiplier  — dark on meme until now
        //   getEntryThresholdMod — dark everywhere until now
        //   getMinQualityGrade   — dark everywhere until now
        //
        // V5.9.816 closed BehaviorAI's internal autoDeescalation loop. This
        // commit finally lets that loop steer the meme execution path. When
        // BehaviorAI auto-deescalates aggression 5→2 after a loss streak:
        //   - confidence is shaved by 5 points (harder bar)
        //   - size is multiplied by 0.7 (smaller bets)
        //   - if grade < min, size further multiplied by 0.7
        //
        // Doctrine compliance (memory #86): no new veto. Every output stays
        // in the soft-shape range [0.5, 1.5]× and bounded confidence delta.
        // The candidate still trades — just smaller and pickier when the bot
        // is on tilt. Aggression band 1 (the auto-floor) still yields a
        // non-zero size; only manual setAggressionLevel(0) clamps to 0.5×.
        var behaviorSizeMult = 1.0
        var behaviorGradeMult = 1.0
        try {
            val rawSize = com.lifecyclebot.v3.scoring.BehaviorAI.getSizingMultiplier()
            behaviorSizeMult = rawSize.coerceIn(0.5, 1.5)

            // Confidence shave: BehaviorAI returns positive = harder threshold
            // (i.e. SHAVE confidence). Negative = looser (BOOST confidence).
            val confShave = com.lifecyclebot.v3.scoring.BehaviorAI.getEntryThresholdMod()
            if (confShave != 0.0) {
                adjustedConfidence = (adjustedConfidence - confShave).coerceIn(0.0, 100.0)
            }

            // Quality-grade soft penalty: if candidate's setupQuality is below
            // BehaviorAI's current min-required grade, ×0.7 size (NOT reject).
            val minGrade = com.lifecyclebot.v3.scoring.BehaviorAI.getMinQualityGrade()
            val gradeOrder = mapOf("A" to 5, "B" to 4, "C" to 3, "D" to 2, "F" to 1)
            val candidateRank = gradeOrder[setupQuality.uppercase()] ?: 3
            val minRank = gradeOrder[minGrade.uppercase()] ?: 3
            if (candidateRank < minRank) {
                behaviorGradeMult = 0.7
            }
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // ── V5.9.818 — MarketRegimeAI policy wire-up (AGI campaign push 7) ──
        // Audit ref: audit_v5.9.811_dormant_agi.md TIER 1.2. Five MarketRegimeAI
        // policy methods were architecturally orphaned: getPositionSizeMultiplier,
        // getMinEntryScore, isFavorableForEntry, shouldReduceExposure,
        // getHoldTimeMultiplier. The Regime enum DATA was being consulted via
        // direct field reads in LifecycleStrategy (exit timing only) — never
        // through the policy methods on the entry path. So STRONG_BEAR would
        // populate, but the meme path would still size 1.0× through it.
        //
        // This commit consumes all 4 entry-side methods into a single bounded
        // regimeSizeMult composed alongside behaviorSizeMult. holdTimeMultiplier
        // is exit-side and deferred to a future commit that touches the
        // timeout path.
        //
        // Bounds: regimeSizeMult ∈ [0.5×, 1.5×] per Regime enum (STRONG_BEAR
        // floor → STRONG_BULL ceiling). Composed multipliers cannot push the
        // size below 0.5 * 0.5 * 0.5 = 0.125× (auto-deesc + regime bear + grade
        // penalty all stacked), which still trades — just very small. No veto.
        val regimeSizeMult = 1.0
        val regimeMinScoreBoost = 0.0
        // V5.0.7761 — removed. The regime already shapes this buy through
        // RegimeDetector.sizeMultiplier (doBuy) and scoreFloorDelta (CanonicalEntryFloor7266);
        // this second copy (x0.5-1.5 and a -10..+20 confidence shave from MarketRegimeAI)
        // counted the same market twice. regimeSizeMult / regimeMinScoreBoost stay neutral.

        // ── V5.9.819 — SymbolicContext booleans wire-up (AGI campaign push 8) ──
        // Audit ref: audit_v5.9.811_dormant_agi.md TIER 1.3 — "biggest meme
        // volume unlock per audit". SymbolicContext maintains 24+ symbolic
        // signals via refresh() (called from BotBrain regime update). Until
        // now ONLY getSignal(name, default) was consumed (by SymbolicExitReasoner
        // on the exit side). Every boolean shortcut on the entry side was dark.
        //
        // Five soft-shape consumers wired here:
        //   isHighRisk()           → size × 0.80   (overall risk > 60%)
        //   isExecutionDegraded()  → size × 0.70   (slippage / RPC degraded)
        //   isMarketHealthy()      → size × 1.10   (healthy → size up modestly)
        //   isConfident()          → confShave -3  (looser bar when sure of edge)
        //   !isFresh()             → size × 0.85   (stale symbolic state → caution)
        //
        // Skipping isFundingUnfavourable — perps-only signal, not meme-relevant.
        //
        // WR/profit thesis: every multiplier here was designed by the audit to
        // SHRINK when conditions are bad (cuts losses) and modestly EXPAND when
        // conditions are good (more $ on winners). Net effect on WR: more
        // selective sizing → fewer dollar-weighted losses → higher dollar WR.
        // Net effect on profit: size scales with quality of conditions.
        var symbolicSizeMult = 1.0
        var symbolicConfShave = 0.0
        try {
            val sym = com.lifecyclebot.engine.SymbolicContext

            // Fresh-data guard: if symbolic state is stale (>30s old), the
            // booleans below are reading stale signals. Apply a small all-
            // round size cut so the bot doesn't size up on dead data.
            if (!sym.isFresh()) {
                symbolicSizeMult *= 0.85
            }

            // Risk / execution degraded — these are the strongest signals
            // for "shrink this bet". Compose multiplicatively so when BOTH
            // fire, size drops to 0.80 * 0.70 = 0.56× (still trades).
            if (sym.isHighRisk()) {
                symbolicSizeMult *= 0.80
            }
            if (sym.isExecutionDegraded()) {
                symbolicSizeMult *= 0.70
            }

            // Positive signal — modest upsize when market is healthy.
            // Capped: cant push above 1.15× even when ALL good signals fire.
            if (sym.isMarketHealthy()) {
                symbolicSizeMult *= 1.10
            }

            // Confidence shave: -3 (LOOSER bar) when bot is internally
            // confident in its edge. Small magnitude on purpose — symbolic
            // confidence is a soft hint, not the dominant signal.
            if (sym.isConfident()) {
                symbolicConfShave = -3.0
                adjustedConfidence = (adjustedConfidence - symbolicConfShave).coerceIn(0.0, 100.0)
            }

            // Final clamp on size — even with all positive signals firing,
            // bound at [0.5, 1.15]. Worst case isHighRisk + isExecDegraded +
            // !isFresh stacks to 0.85 * 0.80 * 0.70 = 0.476 → clamp to 0.5.
            symbolicSizeMult = symbolicSizeMult.coerceIn(0.5, 1.15)
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // ── V5.9.821 — TimeOptimizationAI wire-up on MEME buy size ──
        // Audit ref: TIER 3 — tracker AIs dormant on meme decision path.
        // TimeOptimizationAI has been measuring per-hour / per-day / per-session
        // outcomes via recordOutcome() (wired from Executor.kt lines 9092 + 11278)
        // for months. Stats populate. Then on the BUY side:
        //   LifecycleStrategy → consumes for ENTRY SCORE adjustment
        //   FinalDecisionGate → deprecated (V3 migration)
        //   buy size envelope → NEVER CONSUMED (this commit)
        //
        // WR/profit thesis: golden hours (top-quartile WR windows historically)
        // get +15% size, danger zones (bottom-quartile WR windows) get -25%.
        // Direct dollar-WR lever: bigger bets when conditions historically
        // produce winners; smaller bets when they historically produce losers.
        //
        // Bounds: timeSizeMult ∈ [0.7, 1.2]. Combined with everything else in
        // the envelope, the bot now adapts size to:
        //   personality state (BehaviorAI)
        //   market regime (MarketRegimeAI)
        //   symbolic mood (SymbolicContext)
        //   time-of-day edge (TimeOptimizationAI) ← NEW
        var timeSizeMult = 1.0
        try {
            val tao = com.lifecyclebot.engine.TimeOptimizationAI
            // isGoldenHour requires sample size (per its internal threshold);
            // returns false until enough trades observed at this hour. Same
            // for isDangerZone — both gate themselves on maturity.
            if (tao.isGoldenHour()) {
                timeSizeMult *= 1.15
            }
            if (tao.isDangerZone()) {
                timeSizeMult *= 0.75
            }
            // Final clamp — even if both somehow fire (shouldnt — hourly slot
            // is either golden, danger, or neutral), bound at [0.7, 1.2].
            timeSizeMult = timeSizeMult.coerceIn(0.7, 1.2)
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // ── V5.9.823 — MomentumPredictorAI wire-up on MEME buy size ──
        // Audit ref: TIER 3 tracker AIs. recordPricePoint called from
        // BotService:9886 continuously; recordOutcome called from Executor at
        // close. Data populates. hasStrongMomentum + shouldAvoid + getMomentumScore
        // — ALL READ-SIDE METHODS DARK on entry path until this commit.
        //
        // Per-mint signal: needs ts (TokenState) in scope. ts is already an
        // optional param on buySizeSol (used by PatternClassifier wire), so
        // the guard pattern matches.
        //
        // WR/profit thesis: MomentumPredictor has been classifying tokens as
        // STRONG_PUMP / PUMP_BUILDING / NEUTRAL / WEAK / DISTRIBUTION for months.
        // Sizing up on momentum-positive predictions + down on distribution-
        // detected = direct dollar concentration on statistically winning
        // patterns. Same volume, more $ on the right ones.
        //
        // Bounds: momentumSizeMult ∈ [0.7, 1.2]. No new veto.
        var momentumSizeMult = 1.0
        if (ts != null) {
            try {
                val mom = com.lifecyclebot.engine.MomentumPredictorAI
                when {
                    mom.hasStrongMomentum(ts.mint) -> {
                        momentumSizeMult = 1.20
                    }
                    mom.shouldAvoid(ts.mint) -> {
                        momentumSizeMult = 0.70
                    }
                    // else: neutral (NEUTRAL or no data yet) → 1.0
                }
                momentumSizeMult = momentumSizeMult.coerceIn(0.7, 1.2)
            } catch (_: Throwable) { /* fail-open per FDG doctrine */ }
        }

        // ── V5.9.824 — NarrativeDetectorAI hot/cold consumed on MEME size ──
        // Audit ref: TIER 3 tracker AIs. Producer side has been fully wired
        // for months:
        //   Executor:9189, 11375          → recordOutcome (paper + live close)
        //   EducationSubLayerAI:819       → recordOutcome (cross-learning)
        //   BotService:7981               → refreshHeat (periodic)
        //
        // Consumer side until V5.9.824:
        //   AICrossTalk → getEntryScoreAdjustment (score boost only)
        //   isHotNarrative / isColdNarrative — DARK on size path
        //
        // Both methods self-gate on outcomes.size >= 3 internally, so during
        // bootstrap (< 3 samples for a narrative) they return false →
        // sizeMult stays at 1.0 → fully bootstrap-safe.
        //
        // WR/profit thesis: when a narrative (e.g. AI, DOG, CAT, GAMING) is
        // running HOT (3+ historical trades averaging > 20% PnL), tokens
        // matching that narrative get +10% size — concentration on the
        // currently-paying narrative. When narrative is COLD (avg < -10% over
        // 3+ samples), -15% — less $ on losing narratives.
        //
        // Bounded [0.85, 1.10], no new veto.
        var narrativeSizeMult = 1.0
        if (ts != null) {
            try {
                val nd = com.lifecyclebot.engine.NarrativeDetectorAI
                when {
                    nd.isHotNarrative(ts.symbol, ts.name) -> {
                        narrativeSizeMult = 1.10
                    }
                    nd.isColdNarrative(ts.symbol, ts.name) -> {
                        narrativeSizeMult = 0.85
                    }
                    // else: neutral narrative or insufficient data → 1.0
                }
                narrativeSizeMult = narrativeSizeMult.coerceIn(0.85, 1.10)
            } catch (_: Throwable) { /* fail-open per FDG doctrine */ }
        }

        // ── V5.9.827 — sell-pressure soft-shape on MEME size ──
        // For months DataOrchestrator's DexScreener WS lambda dropped sells5m
        // on every tick — only buys5m flowed through to pressScore. The bot
        // was structurally blind to distribution. V5.9.827 surfaces it as
        // ts.lastSellPressurePct (sells5m / txns5m * 100) and consumes here.
        //
        // WR/profit thesis: high sell-pressure entries are distribution
        // events disguised as continuations. Soft-shave size [-15% at 65%
        // sell-pressure, -25% at 75%+]. Below 50% sell-pressure (i.e. buy-
        // dominated) → mild +5% boost. Bounded, no new veto, fail-open.
        var sellPressureSizeMult = 1.0
        if (ts != null) {
            try {
                val sp = ts.lastSellPressurePct
                sellPressureSizeMult = when {
                    sp >= 75.0 -> 0.75  // heavy distribution
                    sp >= 65.0 -> 0.85  // moderate distribution
                    sp <= 35.0 -> 1.05  // strong buy dominance
                    else       -> 1.00  // neutral / no signal
                }
                sellPressureSizeMult = sellPressureSizeMult.coerceIn(0.75, 1.05)
            } catch (_: Throwable) { /* fail-open per FDG doctrine */ }
        }

        // ── V5.9.827 — 1h trend soft-shape on MEME size ──
        // priceChange1h was also dropped by the WS lambda for months. Now
        // available as ts.lastPriceChange1h. Strong 1h dump (-20%+) → -15%
        // size. Strong 1h pump (+20%+) → +10% size. Bounded, no veto.
        var trend1hSizeMult = 1.0
        if (ts != null) {
            try {
                val ch = ts.lastPriceChange1h
                trend1hSizeMult = when {
                    ch <= -20.0 -> 0.85
                    ch <= -10.0 -> 0.92
                    ch >=  20.0 -> 1.10
                    ch >=  10.0 -> 1.05
                    else        -> 1.00
                }
                trend1hSizeMult = trend1hSizeMult.coerceIn(0.85, 1.10)
            } catch (_: Throwable) { /* fail-open per FDG doctrine */ }
        }

        // ── V5.9.834 (B8) — EmergentGuardrails rate-limit soft-shaper ──
        // EmergentGuardrails.recordTradeExecution() has been firing on every
        // trade close since the safety system was added, populating
        // tradeTimestamps. But getRateLimitSizeMultiplier() has been DARK —
        // no consumer. Wire it as a size multiplier so the bot naturally
        // slows down trade aggression when the per-minute trade rate
        // approaches the configured threshold.
        // Returns from EmergentGuardrails are already bounded:
        //   ratio >= 1.0  → 0.5
        //   ratio >= 0.8  → 0.75
        //   else          → 1.0
        // Pure soft-shape. No new veto. FDG hard floors untouched.
        var rateLimitSizeMult = 1.0
        try {
            rateLimitSizeMult = com.lifecyclebot.engine.EmergentGuardrails
                .getRateLimitSizeMultiplier().coerceIn(0.5, 1.0)
        } catch (_: Throwable) { /* fail-open per FDG doctrine */ }

        // Update session peak (mode-aware to prevent paper stats affecting live)
        SmartSizer.updateSessionPeak(walletSol, isPaperMode)

        val perf = SmartSizer.getPerformanceContext(walletSol, walletTotalTrades, isPaperMode)
        val solPx = try { WalletManager.freshSolPrice8163() } catch (_: Exception) { 0.0 }  // V5.0.8418 — 0 => SmartSizer refuses

        val result = SmartSizer.calculate(
            walletSol            = walletSol,
            entryScore           = entryScore,
            perf                 = perf,
            cfg                  = cfg(),
            openPositionCount    = currentOpenPositions,
            currentTotalExposure = currentTotalExposure,
            liquidityUsd         = liquidityUsd,
            solPriceUsd          = solPx,
            mcapUsd              = mcapUsd,
            aiConfidence         = adjustedConfidence,
            phase                = phase,
            source               = source,
            brain                = brain,
            setupQuality         = setupQuality,
            laneMode             = laneMode,
            entryTactic8077       = ts?.let {
                com.lifecyclebot.engine.learning.TacticSwitcher.tacticForToken8050(it, laneMode, entryScore.toInt()).name
            },
        )

        if (result.solAmount <= 0.0) {
            onLog("📊 AI Sizer blocked: ${result.explanation}", "sizing")
        } else {
            // V5.9.446 — meme WR emergency brake halves sizing when engaged
            // (meme WR < 30% after 500+ trades). Releases automatically at 35%.
            val brakeMult = try {
                com.lifecyclebot.engine.MemeWREmergencyBrake.sizingMultiplier()
            } catch (_: Throwable) { 1.0 }
            // V5.9.817 — compose BehaviorAI multipliers into the same
            // multiplicative envelope as patternSizeMult and brakeMult.
            // Both already clamped: behaviorSizeMult ∈ [0.5, 1.5],
            // behaviorGradeMult ∈ {0.7, 1.0}.
            // V5.9.824 — also compose narrativeSizeMult into the envelope.
            //
            // V5.9.867 — COMPOSED-PRODUCT FLOOR.
            // Audit showed worst-case product across 10 multipliers can reach
            // 0.0141 (1.4% of base). In a bad regime that pushes a 0.05 SOL
            // base buy to ~0.0007 SOL, well below the 0.001 dust floor at
            // line 5108/5456 — which silently rejects the trade.
            //
            // Doctrine #20: bot must keep training at 500+ trades/day.
            // Doctrine #86: every soft-shaper must HELP, not effectively veto.
            // Soft-shape spirit: composed product floored at 0.25 so the
            // bot still trades at ~25% of base size in the absolute worst
            // case (enough to clear dust + produce learning signal) but
            // still feels the full directional pressure of the stack.
            // Upper end stays unclamped — best-case ~4.7x is fine because
            // SmartSizer already caps absolute SOL exposure upstream.
            val rawMultProduct = patternSizeMult * brakeMult *
                                 behaviorSizeMult * behaviorGradeMult * regimeSizeMult *
                                 symbolicSizeMult * timeSizeMult * momentumSizeMult *
                                 narrativeSizeMult * sellPressureSizeMult * trend1hSizeMult *
                                 rateLimitSizeMult
            val composedMult = rawMultProduct.coerceAtLeast(0.25)
            if (rawMultProduct < 0.25) {
                onLog("🪂 Composed mult floor: raw=${"%.4f".format(rawMultProduct)}x → 0.25x " +
                      "(stack was about to size-zero — keeping bot trading per doctrine)", "sizing")
            }
            // V5.9.939 — TIER-AWARE POSITION SIZE CAP (operator doctrine).
            // ScalingMode.Tier.maxPositionSol() applies tier-specific
            // ownership caps:
            //   MICRO         4% of pool liquidity
            //   STANDARD      4%
            //   GROWTH        3%
            //   SCALED        2%
            //   INSTITUTIONAL 1%
            // Pre-V5.9.939 this method existed but was UNUSED — Executor
            // used a global cap regardless of token tier. A position that
            // owns 4% of a $5K micro pool ($200) is healthy; that same
            // 4% of a $50M chip pool ($2M) is catastrophic. Tier-aware
            // cap honors the architectural intent.
            var finalSol = result.solAmount * composedMult   // V5.9.867 floor applied
            try {
                if (mcapUsd > 0.0 && liquidityUsd > 0.0) {
                    val tier = com.lifecyclebot.engine.ScalingMode.tierForToken(
                        liquidityUsd = liquidityUsd,
                        mcapUsd = mcapUsd,
                    )
                    val solUsdPrice = try {
                        com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
                            .takeIf { it in 50.0..500.0 } ?: 85.0
                    } catch (_: Throwable) { 85.0 }
                    val tierCap = tier.maxPositionSol(liquidityUsd, solUsdPrice)
                    if (tierCap.isFinite() && tierCap > 0.0 && finalSol > tierCap) {
                        onLog(
                            "🎯 TierCap: ${tier.label} (${tier.icon}) " +
                            "${finalSol.fmt(4)} → ${tierCap.fmt(4)} SOL " +
                            "(${(tier.ownershipCapPct * 100).fmt(1)}% of \$${liquidityUsd.toInt()} pool)",
                            "sizing"
                        )
                        finalSol = tierCap
                    }
                }
            } catch (_: Throwable) { /* fail-open — tier cap is advisory */ }
            if (patternSizeMult != 1.0) {
                onLog("🧠 Pattern mult: ${"%.2f".format(patternSizeMult)}x " +
                      "(${result.solAmount.fmt(4)} → ${finalSol.fmt(4)} SOL)", "sizing")
            }
            if (brakeMult != 1.0) {
                onLog("🚨 WR-brake mult: ${"%.2f".format(brakeMult)}x (meme WR low — halving risk)", "sizing")
            }
            if (behaviorSizeMult != 1.0 || behaviorGradeMult != 1.0) {
                val aggrLvl = try {
                    com.lifecyclebot.v3.scoring.BehaviorAI.getAggressionLevel()
                } catch (_: Throwable) { 5 }
                onLog("🎚️ BehaviorAI: aggr=$aggrLvl size×${"%.2f".format(behaviorSizeMult)} " +
                      "grade×${"%.2f".format(behaviorGradeMult)} confShave→${adjustedConfidence.toInt()}", "sizing")
            }
            if (regimeSizeMult != 1.0 || regimeMinScoreBoost != 0.0) {
                val regimeLabel = try {
                    com.lifecyclebot.engine.MarketRegimeAI.getCurrentRegime().label
                } catch (_: Throwable) { "?" }
                onLog("🌐 MarketRegime: $regimeLabel size×${"%.2f".format(regimeSizeMult)} " +
                      "scoreShave=${regimeMinScoreBoost.toInt()}", "sizing")
            }
            if (symbolicSizeMult != 1.0 || symbolicConfShave != 0.0) {
                val sym = com.lifecyclebot.engine.SymbolicContext
                val flags = buildString {
                    if (sym.isHighRisk())          append("RISK ")
                    if (sym.isExecutionDegraded()) append("EXEC- ")
                    if (sym.isMarketHealthy())     append("HEALTH+ ")
                    if (sym.isConfident())         append("CONF+ ")
                    if (!sym.isFresh())            append("STALE ")
                }.trim().ifBlank { "neutral" }
                onLog("🧬 Symbolic: [$flags] size×${"%.2f".format(symbolicSizeMult)} " +
                      "confShave=${symbolicConfShave.toInt()}", "sizing")
            }
            if (timeSizeMult != 1.0) {
                val tao = com.lifecyclebot.engine.TimeOptimizationAI
                val tag = when {
                    tao.isGoldenHour() -> "GOLDEN"
                    tao.isDangerZone() -> "DANGER"
                    else               -> "neutral"
                }
                onLog("🕐 TimeOpt: [$tag] hour=${tao.getCurrentHourUtc()}utc " +
                      "size×${"%.2f".format(timeSizeMult)}", "sizing")
            }
            if (momentumSizeMult != 1.0 && ts != null) {
                val mom = com.lifecyclebot.engine.MomentumPredictorAI
                val tag = when {
                    mom.hasStrongMomentum(ts.mint) -> "STRONG_PUMP"
                    mom.shouldAvoid(ts.mint)       -> "DISTRIBUTION"
                    else                            -> "neutral"
                }
                onLog("📈 Momentum: [$tag] size×${"%.2f".format(momentumSizeMult)}", "sizing")
            }
            if (narrativeSizeMult != 1.0 && ts != null) {
                val nd = com.lifecyclebot.engine.NarrativeDetectorAI
                val tag = when {
                    nd.isHotNarrative(ts.symbol, ts.name)  -> "HOT"
                    nd.isColdNarrative(ts.symbol, ts.name) -> "COLD"
                    else                                    -> "neutral"
                }
                val narrative = try {
                    nd.detectNarrative(ts.symbol, ts.name).name
                } catch (_: Throwable) { "?" }
                onLog("📖 Narrative: [$tag $narrative] size×${"%.2f".format(narrativeSizeMult)}", "sizing")
            }
            if (sellPressureSizeMult != 1.0 && ts != null) {
                val sp = ts.lastSellPressurePct
                val tag = when {
                    sp >= 75.0 -> "DISTRIB++"
                    sp >= 65.0 -> "DISTRIB"
                    sp <= 35.0 -> "BUYS+"
                    else       -> "neutral"
                }
                onLog("📉 SellPress: [$tag ${sp.toInt()}%] size×${"%.2f".format(sellPressureSizeMult)}", "sizing")
            }
            if (rateLimitSizeMult != 1.0) {
                onLog("🚧 RateLimit: size×${"%.2f".format(rateLimitSizeMult)} (trade rate near/at threshold)", "sizing")
            }
            if (trend1hSizeMult != 1.0 && ts != null) {
                val ch = ts.lastPriceChange1h
                val arrow = if (ch >= 0) "↑" else "↓"
                onLog("⏱️ 1hTrend: $arrow${"%.1f".format(ch)}% size×${"%.2f".format(trend1hSizeMult)}", "sizing")
            }
            onLog("📊 AI Sizer: conf=${adjustedConfidence.toInt()} → ${result.explanation}", "sizing")
            // V5.9.972 — Kelly soft-cap from global lifetime stats.
            // Only ever shrinks. Skipped when <200 settled trades.
            val finalSolCapped = applyLedgerDriftCap(applyKellyCap(finalSol, walletSol, adjustedConfidence))
            return finalSolCapped
        }

        // V5.9.972 — same Kelly cap on the non-logging path.
        val resultSolCapped = applyLedgerDriftCap(applyKellyCap(result.solAmount, walletSol, adjustedConfidence))
        return resultSolCapped
    }

    /**
     * V5.9.972 — z PositionSizing.kellyCapFromGlobalStats revival.
     * Reads lifetime win/loss stats from TradeDatabase and applies a
     * Kelly-from-history clamp. NEVER enlarges. Allows 1.5× headroom
     * above raw Kelly so high-conviction AI sizing isn't crippled.
     */
    /** V5.9.1518 — PATCH ITEM 5: hard ceiling on LIVE buy size while the ledger
     *  is drifting / reconciler is stalled. 0.05 SOL per operator spec. */
    private val LEDGER_DRIFT_MAX_LIVE_SOL: Double = 0.05

    /**
     * V5.0.8769 §A_RESUMED_SLICE_IS_THE_RUNG_IT_WAS — code audit (exits F12): a landed partial booked by the finality resume
     * (LANDED_SELL_REMAINDER, reconciler zero-close) reached the journal but not the ladder: no bookSlice8153 /
     * onConfirmedTake8076 / noteSliceFill8136 and a stale partialSoldPct, so the rung stayed unconfirmed, its tranche
     * expired as retryable and the same rung or lifecycle take sold again. The resume now posts the same slice hooks as
     * [commitVerifiedLiveSlice7835], under the trigger the signature was sent for (TradeVerifier.triggerForSig8769).
     */
    private fun resumedSlicePosted8769(ts: TokenState, mint: String, sig: String, positionId: String,
                                       soldRaw: java.math.BigInteger, proceedsSol: Double, sliceCostSol: Double) {
        // Canonical finality has booked this signature. A delayed callback may only update the original live lot.
        val lot = ts.position
        if (positionId.isBlank() || lot.positionId != positionId || lot.isPaperPosition) return
        try {
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(positionId)?.let { u ->
                if (u.originalQtyRaw.signum() > 0) synchronized(ts) {
                    if (!com.lifecyclebot.engine.sell.SellLot.matches(lot, ts.position)) return
                    ts.position = ts.position.copy(partialSoldPct = 100.0 * (1.0 - u.remainingQtyRaw.toDouble() / u.originalQtyRaw.toDouble()))
                }
            }
        } catch (_: Throwable) {}
        val trigger = TradeVerifier.triggerForSig8769(sig) ?: RunnerLive8153.rungReasonForSignature9043(sig)
        if (trigger.isNullOrBlank()) { try { PipelineHealthCollector.labelInc("RESUMED_SLICE_TRIGGER_UNKNOWN_8769") } catch (_: Throwable) {}; return }
        try { LifecycleHold8065.onConfirmedTake8076(mint, lot.entryTime, trigger, sig, soldRaw) } catch (_: Throwable) {}
        try { RunnerExitLive8136.noteSliceFill8136(trigger, proceedsSol, sliceCostSol) } catch (_: Throwable) {}
        try { RunnerLive8153.bookSlice8153(ts, trigger, sig, soldRaw, proceedsSol, sliceCostSol) } catch (_: Throwable) {}
        try { SpikeCapture7943.onConfirmedPartial8081(ts, trigger, soldRaw, alreadyCommitted8397 = true) } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("RESUMED_SLICE_RUNG_BOOKED_8769") } catch (_: Throwable) {}
    }

    private fun commitVerifiedLiveSlice7835(ts: TokenState, proof: TradeVerifier.SellResult, reason: String, expectedLot: Position,
                                               receiptCapture8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527? = null): com.lifecyclebot.engine.sell.SellFinalizationCoordinator.Result? {
        if (proof.outcome != TradeVerifier.Outcome.LANDED || proof.mint != ts.mint ||
            proof.preTokenRaw7835 == null || proof.postTokenRaw7835 == null ||
            proof.preTokenRaw7835.signum() <= 0 || proof.rawTokenConsumed.signum() <= 0 ||
            proof.rawTokenConsumed > proof.preTokenRaw7835) return null
        val position = if (expectedLot.positionId.isNotBlank())
            com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(expectedLot.positionId)
        else if (com.lifecyclebot.engine.sell.SellLot.matches(expectedLot, ts.position)) liveCanonicalOpen7362(ts.mint) else null
        if (position == null || position.mint != ts.mint || !position.mode.equals("LIVE", true)) return null
        val lifecycleEntryTime8076 = expectedLot.entryTime
        // Chain-confirmed token consumption decides partial versus terminal,
        // not a free-form exit reason or a rounding-prone Double fraction.
        val fullConsumed8081 = proof.rawTokenConsumed >= proof.preTokenRaw7835
        val partialBps8081 = proof.rawTokenConsumed
            .multiply(java.math.BigInteger.valueOf(10_000L))
            .divide(proof.preTokenRaw7835).toInt().coerceIn(1, 10_000)
        val intent = com.lifecyclebot.engine.sell.SellIntent.build(
            mint = ts.mint, symbol = ts.symbol,
            reason = com.lifecyclebot.engine.sell.SellReasonClassifier
                .fromChainConsumption8081(reason, fullConsumed8081),
            trigger = reason,
            requestedFractionBps = partialBps8081,
            confirmedWalletRaw = proof.preTokenRaw7835, decimals = proof.decimals,
            slippageBps = 0, emergencyDrain = fullConsumed8081,
            entrySolSpent = (position.entryCostSol - position.soldCostBasisSol).coerceAtLeast(0.0),
            entryTokenRaw = position.remainingQtyRaw,
        )
        val result = com.lifecyclebot.engine.sell.SellFinalizationCoordinator.finalize(
            intent = intent, preTokenBalanceRaw = proof.preTokenRaw7835,
            postTokenBalanceRaw = proof.postTokenRaw7835, walletPollRaw = proof.postTokenRaw7835,
            solReceivedLamports = proof.solReceivedLamports,
            sellSolReceived = proof.solReceivedLamports / 1_000_000_000.0, feesSol = 0.0,
            decimals = proof.decimals, slippageUsedBps = 0, sellSig = proof.sig,
            receiptCapture8527 = receiptCapture8527,
        )
        if (result.pendingRetry) return null
        val updated = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(position.positionId) ?: return null
        synchronized(ts) {
            if (!com.lifecyclebot.engine.sell.SellLot.matches(expectedLot, ts.position)) return result
            ts.position = ts.position.copy(
                qtyToken = updated.remainingQtyRaw.toBigDecimal().movePointLeft(updated.quantityScale).toDouble(),
                costSol = (updated.entryCostSol - updated.soldCostBasisSol).coerceAtLeast(0.0),
                partialSoldPct = if (updated.originalQtyRaw.signum() > 0)
                    100.0 * (1.0 - updated.remainingQtyRaw.toDouble() / updated.originalQtyRaw.toDouble()) else 0.0,
            )
        }
        if (com.lifecyclebot.engine.sell.SellLot.matches(expectedLot, ts.position)) {
            LifecycleHold8065.onConfirmedTake8076(ts.mint, lifecycleEntryTime8076, reason, proof.sig, result.actualConsumedRaw)
        }
        try { RunnerExitLive8136.noteSliceFill8136(reason, result.solReceived, result.realizedPnl.proportionalCostBasisSol) } catch (_: Throwable) {}  // V5.0.8136 — capture loss
        try { RunnerLive8153.bookSlice8153(ts, reason, proof.sig, result.actualConsumedRaw, result.solReceived, result.realizedPnl.proportionalCostBasisSol) } catch (_: Throwable) {}  // V5.0.8153 — rung confirmed, proceeds booked once
        return result
    }

    // ── V5.0.7884 — Cortex Phase 0 (Accounting F1/F3) ──
    // The live profit-lock / capital-recovery partial did its own maths and never
    // reduced the canonical position, so the whole-position outcome left this
    // leg's proceeds out (runners that banked profit could book as losses) and
    // the only duplicate guard was recordTrade's signature claim. It now commits
    // through the same canonical slice authority as every other live partial
    // (signature-idempotent), falling back to the legacy maths only when no
    // canonical proof is available, so a sold slice is never left unbooked.
    private val profitLockProofs7884 = java.util.concurrent.ConcurrentHashMap<String, TradeVerifier.SellResult>()

    private fun keepProofLamports7884(mint: String, proof: TradeVerifier.SellResult): Long {
        profitLockProofs7884[mint] = proof
        return proof.solReceivedLamports
    }

    private data class ProfitLockSlice7884(
        val pnlSol: Double, val pnlPct: Double, val netPnlSol: Double, val feeSol: Double,
        val newQty: Double, val newCost: Double,
    )

    private fun profitLockSlice7884(
        ts: TokenState, pos: Position, sellQty: Double, sellFraction: Double, solBack: Double, reason: String,
    ): ProfitLockSlice7884 {
        val proof = profitLockProofs7884.remove(ts.mint)
        if (proof != null) {
            val settled = try { commitVerifiedLiveSlice7835(ts, proof, reason, pos) } catch (_: Throwable) { null }
            if (settled != null) {
                try { PipelineHealthCollector.labelInc("PROFIT_LOCK_CANONICAL_SLICE_7884") } catch (_: Throwable) {}
                val r = settled.realizedPnl
                return ProfitLockSlice7884(r.realizedPnlSol, r.realizedPnlPct, r.realizedPnlSol, 0.0,
                    ts.position.qtyToken, ts.position.costSol)
            }
            try { PipelineHealthCollector.labelInc("PROFIT_LOCK_CANONICAL_SLICE_UNAVAILABLE_7884") } catch (_: Throwable) {}
        }
        // V5.0.8141 — the canonical ledger never sees this legacy-booked slice: its CONFIRMED proceeds feed the next recovery tranche.
        RecoveryFallbackLedger8141.stageFillQty8144(proof?.sig.orEmpty(), proof?.rawTokenConsumed)  // V5.0.8144 — durable row carries the qty
        if (sellFraction < 0.999) RecoveryFallbackLedger8141.noteLegacyFallback8141(pos.positionId, proof?.sig.orEmpty(), solBack, proof?.outcome == TradeVerifier.Outcome.LANDED)
        val a = liveSellAccountingAuthority(ts, pos.costSol * sellFraction, solBack, reason, "profitLock")
        return ProfitLockSlice7884(a.pnlSol, a.pnlPct, a.netPnlSol, a.feeSol,
            pos.qtyToken - sellQty, pos.costSol * (1.0 - sellFraction))
    }

    private data class LiveSellAccounting(
        val pnlSol: Double,
        val pnlPct: Double,
        val netPnlSol: Double,
        val feeSol: Double,
    )

    /**
     * V5.0.3849 — LIVE SELL ACCOUNTING AUTHORITY.
     *
     * Sell PnL must be computed as proceeds - allocated cost basis. It must not
     * add cost basis into proceeds, and stop-loss / hard-floor reasons must not
     * publish positive wins unless price-basis authority proves the position was
     * actually positive. This prevents STRICT_SL rows like +99% and partial rows
     * at impossible +20,000% from poisoning journal/learning/treasury.
     */
    private fun liveSellAccountingAuthority(
        ts: TokenState,
        allocatedCostSol: Double,
        proceedsSol: Double,
        reason: String,
        context: String,
    ): LiveSellAccounting {
        val safeCost = allocatedCostSol.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val safeProceeds = proceedsSol.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        // V5.0.4112 — PHANTOM_PNL_FIX (P0). When the cost basis is unknown
        // (e.g. WALLET_RECOVERED orphan: WalletReconciler sets costSol=0
        // because we don't know what the operator originally paid), the rest
        // of this function would compute pnlSol = proceeds - 0 = proceeds
        // and downstream `pct(0, proceeds)` returned 0% but the journal
        // normalizer (≈line 2540 below) then falls back to `sol` (proceeds)
        // as the basis, producing `netPct = proceeds / proceeds ≈ 100%` for
        // EVERY recovered sell — explaining the cluster of +99.6/8/9% wins
        // and the phantom STANDARD:compounding_runner WR=100% n=25 line in
        // the leaderboard, which inflated live size×=1.41 against REAL
        // negative-EV STANDARD trades and bled the wallet.
        //
        // Recovered positions have NO accountable PnL. Record them as
        // pnlSol=0 / pnlPct=0 (scratch) so the wallet still credits the
        // SOL we got, but the learning + sizing stack is not poisoned.
        val isUnknownCost = safeCost <= 0.0
        val tm = (ts.position.tradingMode ?: "").uppercase()
        val isRecovered = tm == "WALLET_RECOVERED" || ts.position.entryPhase == "WALLET_RECOVERED" ||
            reason.uppercase().contains("WALLET_RECOVERED") || reason.uppercase().contains("DEAD_TOKEN_NO_PRICE")
        if (isUnknownCost && isRecovered) {
            try {
                ForensicLogger.lifecycle(
                    "RECOVERED_SCRATCH_FORCED",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason context=$context " +
                        "proceeds=${safeProceeds.fmt(6)} → pnl=0/scratch (phantom-pnl fix V5.0.4112)",
                )
            } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("RECOVERED_SCRATCH_FORCED") } catch (_: Throwable) {}
            return LiveSellAccounting(pnlSol = 0.0, pnlPct = 0.0, netPnlSol = 0.0, feeSol = 0.0)
        }
        // Confirmed wallet receipts already include swap/network fee deductions.
        // An exit label or an estimated slippage charge cannot rewrite the receipt.
        val pnlSol = safeProceeds - safeCost
        return LiveSellAccounting(pnlSol, pct(safeCost, safeProceeds), pnlSol, 0.0)
    }

    /**
     * V5.0.3848 — REALISTIC LIVE ENTRY SIZE AUTHORITY.
     *
     * The lane/V3 stack sometimes hands final live execution a tiny 0.005–0.009 SOL
     * "probe" even when the wallet has >1 SOL and liquidity can absorb more. That
     * cannot drive profits. This final entry-size normalizer raises dust outputs to
     * a wallet/liquidity/score-aware live size while still respecting rent reserve,
     * wallet exposure, and liquidity impact. It never bypasses safety/route gates.
     */
    /**
     * V5.0.6867 §ONE_GROWTH_POLICY_SURFACE_MEANT_ONE — this authority used to open
     * with `if (!RuntimeModeAuthority.isLive()) return requestedSol`, so everything
     * below it was LIVE-only:
     *   the LiveGrowthDoctrine wallet-% floor and cap, the liquidity-impact cap, the
     *   PaperEvBucketGate runner boost, the EarlyMoonshotHunter lift, the
     *   LiveGrowthCompounder lane-win bump and wallet-tier lift, the small-wallet
     *   turbo, and the absolute anti-dust floor.
     *
     * PAPER received none of it. Paper sized off SmartSizer's ladder times the
     * multiplier stack and stopped there. The V5.0.6418 paper-parity attempt in
     * paperBuy says so in its own note: it emits the lift and never applies it,
     * "advisory_full_wire_lands_when_paperbuy_sol_var_refactored", because `sol` is
     * a val parameter in a ~1000-line function.
     *
     * That is backwards from the design intent. LiveGrowthDoctrine calls itself
     * "the source authority for the operator's north-star" and states its scope as
     * "all meme/live trader families, lane archetypes, and trading tools share ONE
     * growth policy surface". Paper's entire purpose is to predict what live will
     * do, and it cannot do that while sizing by a different formula: every
     * expectancy it learns is measured at the wrong position size, the relative fee
     * drag on a 0.02 SOL paper ticket is nothing like a 0.25 SOL live one, and the
     * runner / moonshot / wallet-tier compounding paths that actually decide live
     * outcomes were never exercised in paper at all.
     *
     * So the authority now runs in BOTH modes. The live numbers are untouched — they
     * are the operator's declared 2x–5x growth policy and were already what live
     * used. Paper simply sizes by the same policy, against the paper balance, using
     * the paper-scoped compounder state that already exists for exactly this
     * (consumeNextPaperBuyBump / capturePaperBaseline / paperWalletGrowthLift, added
     * as "PAPER PARITY" in V5.0.6417 and then never reached).
     */
    private fun realisticEntrySize6867(
        ts: TokenState,
        requestedSol: Double,
        walletSol: Double,
        score: Double,
        lane: String,
        source: String,
    ): Double {
        val isPaper6867 = try { RuntimeModeAuthority.isPaper() } catch (_: Throwable) { false }
        if (!requestedSol.isFinite() || requestedSol <= 0.0 || walletSol <= 0.0) return requestedSol
        val rentReserve = 0.012
        val spendable = (walletSol - rentReserve).coerceAtLeast(0.0)
        if (spendable <= 0.0) return requestedSol
        val solPx = SolUsd8418.liveOrRefuse("EXECUTOR_REALISTIC_ENTRY") ?: return 0.0  // V5.0.8418 — no $104 constant
        val liqUsd = ts.lastLiquidityUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val laneKey = lane.ifBlank { ts.source }.uppercase()
        // V5.0.3947 — all live traders/lanes/tools consume one source-level
        // growth doctrine here, at the final size authority used by both
        // doBuy.final and liveBuy.final. This is not a downstream lane patch:
        // every live execution path that reaches this chokepoint gets the same
        // wallet-growth policy while route/safety/wallet gates remain upstream.
        val movementSignal = try { MovementPatternSignal.from(ts) } catch (_: Throwable) { null }
        val growthPolicy = LiveGrowthDoctrine.sizePolicy(laneKey, score, walletSol, spendable, movementSignal)
        try { if (movementSignal != null) PipelineHealthCollector.labelInc("MOVEMENT_PATTERN_${movementSignal.pattern.take(48)}") } catch (_: Throwable) {}
        // V5.0.4131 — PATTERN GOLDEN GOOSE IMPACT TOLERANCE.
        // For known-edge tokens (GOLD/WINNER patterns) accept more price impact
        // since expected return on these signatures historically dwarfs slippage
        // (theme_space 47% avg win, name_medium 237%). For unknown tokens keep
        // the conservative 2% impact cap. TOXIC/CATASTROPHIC use the standard
        // floor — they shouldn't be sized up.
        val gooseImpactVerdict4131 = try {
            com.lifecyclebot.engine.PatternGoldenGoose.edge(ts.name, ts.symbol).verdict
        } catch (_: Throwable) { com.lifecyclebot.engine.TokenWinMemory.Verdict.NEUTRAL }
        val impactMult4131 = when (gooseImpactVerdict4131) {
            com.lifecyclebot.engine.TokenWinMemory.Verdict.GOLD    -> 4.0  // 8% impact OK
            com.lifecyclebot.engine.TokenWinMemory.Verdict.WINNER  -> 2.5  // 5% impact OK
            else                                                    -> 1.0  // standard 2%
        }
        val walletPct = growthPolicy.walletPct
        val laneMult = growthPolicy.laneMult
        val walletTarget = spendable * walletPct * laneMult
        // Intended live buy should be small relative to pool depth. Use current SOL
        // price and live liquidity to prevent unrealistic impact, but don't mistake
        // low-but-exitable liquidity for a dust-only probe.
        // V5.0.7278 §SIZE TO WHAT YOU CAN EXIT.
        //
        // 5.0.7277 tape: CORE 0.827 SOL and 0.850 SOL into $3.9k-cap launches,
        // QUALITY 0.532 into $3.9k, PROJECT_SNIPER 0.38–0.49 into $3.5k–$4k.
        // Those sizes came from the `else` branch below: liquidity was
        // unknown at sizing time (the fast lane sizes seconds after the create
        // event, before any pair exists), so the cap fell back to a WALLET
        // share as if depth were not a question. A fresh bonding curve holds
        // a few tenths of a SOL of real depth; a 0.8 SOL entry could not be
        // exited until other buyers arrived, and live it would move the curve
        // several percent on the way in.
        //
        // Unknown liquidity on a launch is sized to the cap (the intake's own
        // 0.85 × mcap depth estimate), and a bonding-curve position is further
        // bounded to 1% of the cap in SOL — the order the curve can absorb on
        // the way out. Known liquidity keeps the existing impact arithmetic.
        val mcapUsd7278 = ts.lastMcap.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val onCurve7278 = try {
            com.lifecyclebot.network.PumpCurveKeys7269.keyFor(ts.mint) != null ||
                com.lifecyclebot.network.PumpFunDirectApi.isPumpFunMint(ts.mint)
        } catch (_: Throwable) { false }
        val depthCapSol7278 = if (liqUsd > 0.0) {
            ((liqUsd * growthPolicy.liquidityImpactPct * impactMult4131) / solPx).coerceIn(0.005, spendable)
        } else if (mcapUsd7278 > 0.0) {
            try { PipelineHealthCollector.labelInc("ENTRY_SIZE_CAPPED_TO_MCAP_DEPTH_7278") } catch (_: Throwable) {}
            ((mcapUsd7278 * 0.85 * growthPolicy.liquidityImpactPct * impactMult4131) / solPx).coerceIn(0.005, spendable)
        } else {
            spendable * (growthPolicy.maxWalletPct * 0.65)
        }
        val curveExitCapSol7278 = if (onCurve7278 && mcapUsd7278 > 0.0) {
            (mcapUsd7278 / solPx * 0.01).coerceAtLeast(0.005)
        } else Double.MAX_VALUE
        if (curveExitCapSol7278 < depthCapSol7278) {
            try { PipelineHealthCollector.labelInc("ENTRY_SIZE_CAPPED_TO_CURVE_EXIT_7278") } catch (_: Throwable) {}
        }
        val liquidityCapSol = minOf(depthCapSol7278, curveExitCapSol7278)
        val walletCapSol = (spendable * growthPolicy.maxWalletPct).coerceAtMost(growthPolicy.absoluteCapSol)
        // V5.0.7191 — name the binding ceiling. Until this build there was no
        // counter anywhere saying "the absolute cap decided this trade's size",
        // so the terminal `else -> 3.000` rung could override every lane's
        // designed share indefinitely without producing a single line of
        // evidence. The snapshot showed the sizing inputs and never showed
        // which one actually won. A ceiling that silently outranks the design
        // is the same defect class as a gate whose output is structurally
        // constant: invisible by construction.
        //
        // laneShare vs absolute tells the operator WHICH ceiling bound, so the
        // next cap question is answered by the log instead of by reading
        // Executor top to bottom.
        val laneShareSol7191 = spendable * growthPolicy.maxWalletPct
        if (laneShareSol7191 > growthPolicy.absoluteCapSol) {
            try {
                PipelineHealthCollector.labelInc("ENTRY_SIZE_ABSOLUTE_CAP_BOUND_7191")
                ForensicLogger.lifecycle(
                    "ENTRY_SIZE_ABSOLUTE_CAP_BOUND_7191",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=$laneKey " +
                        "wallet=${walletSol.fmt(4)} laneShare=${laneShareSol7191.fmt(4)} " +
                        "absoluteCap=${growthPolicy.absoluteCapSol.fmt(4)} bound=ABSOLUTE",
                )
            } catch (_: Throwable) {}
        } else {
            try { PipelineHealthCollector.labelInc("ENTRY_SIZE_LANE_SHARE_BOUND_7191") } catch (_: Throwable) {}
        }
        // V5.0.6408 — GROWTH-CENTRIC RUNNER COMPOUNDING.
        // Operator directive: '$50 to $1M mindset — maintain growth-centric
        // trading, defend the wallet but target overall growth'. When
        // PaperEvBucketGate6405 flags a proven-winner bucket, relax the
        // wallet cap: 1.5× base for a 'winner' (1.5x multiplier) or 2.0×
        // base for an 'elite' (2.0x multiplier) — with the liquidityCapSol
        // and spendable still being hard ceilings. This lets a healthy
        // wallet actually deploy real capital into what works, while
        // untested / losing buckets remain on the conservative growthPolicy
        // maxWalletPct.
        val runnerBoost6408 = try {
            com.lifecyclebot.engine.truth.PaperEvBucketGate6405.sizeMultiplier(
                mint = ts.mint, symbol = ts.symbol, lane = laneKey,
                // V5.0.6867 — was hardcoded false because this authority only ever
                // ran in live. Pass the real mode now that it runs in both.
                scoreInt = score.toInt(), isPaper = isPaper6867,
            )
        } catch (_: Throwable) { 1.0 }
        // V5.0.6415 — EARLY MOONSHOT HUNTER (sub-$25k mcap runner).
        // Operator directive: "several tokens have 26x or better this week
        // we need to find them before 25k buy a good sized chunk and hold
        // for huge profits. it needs to be smart, learn and integrate
        // across the stack, wire it thru."
        val moonshot6415 = try {
            val vol1h = ts.tokenMap.volume1hUsd ?: 0.0
            val sourceCount6415=setOf(ts.source,ts.lastPriceSource,ts.lastPriceDex).map{it.trim()}.filter{it.isNotBlank()&&!it.equals("UNKNOWN",true)}.size.coerceAtLeast(1)
            val totalPressure = (ts.lastBuyPressurePct + ts.lastSellPressurePct).coerceAtLeast(1.0)
            val buysApprox = ((ts.lastBuyPressurePct / totalPressure) * 10.0).toInt().coerceAtLeast(0)
            val sellsApprox = ((ts.lastSellPressurePct / totalPressure) * 10.0).toInt().coerceAtLeast(0)
            val rugSafe = try {
                val s = ts.safety
                s.freezeAuthorityDisabled == true &&
                    s.mintAuthorityDisabled == true &&
                    s.tier != com.lifecyclebot.engine.SafetyTier.HARD_BLOCK
            } catch (_: Throwable) { false }
            com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.scoreCandidate(
                mint = ts.mint, symbol = ts.symbol,
                mcapUsd = ts.lastMcap,
                liquidityUsd = ts.lastLiquidityUsd,
                vol1hUsd = vol1h,
                sourceCount = sourceCount6415,
                buysLastWindow = buysApprox,
                sellsLastWindow = sellsApprox,
                rugSafetyConfirmed = rugSafe,
            )
        } catch (_: Throwable) { null }
        val moonshotMult6415 = moonshot6415?.sizeMult ?: 1.0
        if (moonshot6415 != null && moonshotMult6415 > 1.0) {
            try {
                com.lifecyclebot.engine.truth.EarlyMoonshotHunter6415.registerHoldProfile(ts.mint, ts.symbol, moonshot6415)
            } catch (_: Throwable) {}
        }
        // Compose the runner boost with the moonshot lift. Both are size-side
        // relaxations; multiplying them lets a bucket-winner *AND* moonshot
        // candidate stack (still bounded by wallet + liquidity below).
        val effectiveBoost6415 = runnerBoost6408 * moonshotMult6415
        // V5.0.6416 — LIVE GROWTH COMPOUNDER (lane-win-primed bump + wallet-tier lift).
        // Operator directive: "wallet balance isnt increasing again on live or paper
        // trading. it needs to be more growth centric especially live trading."
        // Compose two additive lifts on top of the runner/moonshot boost:
        //   §A next-buy bump from a recent lane win (1.0..2.0×, 5min TTL, one-shot)
        //   §B wallet growth tier lift (1.0/1.10/1.20/1.35 based on currentSol/baseline)
        // Both bounded by liquidityCapSol + spendable in the cap calculation below.
        // V5.0.6867 — mode-scoped compounder state. LiveGrowthCompounder6416 keeps
        // paper and live in separate maps on purpose ("so paper wins don't bump live
        // buys and vice-versa"), and the paper half has existed since V5.0.6417 with
        // no caller that applies it. Route to the matching half.
        val laneWinBump6416 = try {
            if (isPaper6867) {
                com.lifecyclebot.engine.truth.LiveGrowthCompounder6416.consumeNextPaperBuyBump(
                    lane = laneKey, mint = ts.mint, symbol = ts.symbol,
                )
            } else {
                com.lifecyclebot.engine.truth.LiveGrowthCompounder6416.consumeNextBuyBump(
                    lane = laneKey, mint = ts.mint, symbol = ts.symbol,
                )
            }
        } catch (_: Throwable) { 1.0 }
        val walletTierLift6416 = try {
            if (isPaper6867) {
                com.lifecyclebot.engine.truth.LiveGrowthCompounder6416.capturePaperBaseline(walletSol)
                com.lifecyclebot.engine.truth.LiveGrowthCompounder6416.paperWalletGrowthLift(walletSol)
            } else {
                com.lifecyclebot.engine.truth.LiveGrowthCompounder6416.captureBaseline(walletSol)
                com.lifecyclebot.engine.truth.LiveGrowthCompounder6416.walletGrowthLift(walletSol)
            }
        } catch (_: Throwable) { 1.0 }
        // V5.0.6956 §THE_COMPOUNDER_WHOSE_ONLY_READER_WAS_A_UNIT_TEST.
        //
        // Operator, repeatedly: "wallet balance isnt increasing again on live or
        // paper trading. it needs to be more growth centric."
        //
        // RunnerAutoCompound6422 is the module built for exactly that. Its FEED
        // is fully wired — onPaperClose and onLiveClose are called on every
        // terminal close, so it has been tracking win streaks (RUNNER, TURBO,
        // SUPER, MEGA) and extended wallet-growth tiers 4/5/6 the entire time.
        //
        // Its OUTPUT went nowhere. paperStreakMultiplier and liveStreakMultiplier
        // have exactly one external caller each, and that caller is
        // InvariantSelfCheck6430 — a SELF-TEST. paperTotalLift, liveTotalLift,
        // paperExtendedTierLift and liveExtendedTierLift have zero callers of any
        // kind. So the compounder computed a lift on every close and the only
        // thing in the entire binary that ever read one was an assertion about
        // itself. The bot has never once compounded a winning streak into size.
        //
        // The extended tiers are the sharper half: LiveGrowthCompounder6416's
        // walletGrowthLift caps out at 3x wallet growth, and 6422's tiers 4/5/6
        // exist precisely to carry past that cap. A bot that actually tripled its
        // bankroll would have stopped scaling at exactly the moment scaling
        // started to matter.
        //
        // Mode-scoped, matching the isPaper6867 split directly above: paper
        // streaks must not lift live buys and vice versa. The ratio is
        // currentWallet/baseline from the matching half of 6416, which is the
        // same baseline walletTierLift6416 is already computed against — one
        // definition of wallet growth, not a second one invented here.
        //
        // This multiplies INTO growthLift6416, so it passes through the
        // canExpandRisk gate added in 6950: a winning streak compounds, and a
        // streak that runs while the wallet is under its 24h high does not. That
        // ordering is deliberate — compounding into a drawdown is the reward
        // hacking 6439 exists to refuse.
        val runnerCompoundLift6956 = try {
            val baseline6956 = if (isPaper6867) {
                com.lifecyclebot.engine.truth.LiveGrowthCompounder6416.paperBaselineSolOrNull()
            } else {
                com.lifecyclebot.engine.truth.LiveGrowthCompounder6416.liveBaselineSolOrNull()
            }
            val ratio6956 = if (baseline6956 != null && baseline6956 > 0.0 && walletSol > 0.0)
                walletSol / baseline6956 else 1.0
            val lift6956 = if (isPaper6867) {
                com.lifecyclebot.engine.truth.RunnerAutoCompound6422.paperTotalLift(ratio6956)
            } else {
                com.lifecyclebot.engine.truth.RunnerAutoCompound6422.liveTotalLift(ratio6956)
            }
            if (lift6956.isFinite() && lift6956 >= 1.0) {
                if (lift6956 > 1.0) {
                    try {
                        ForensicLogger.lifecycle(
                            "RUNNER_AUTO_COMPOUND_APPLIED_6956",
                            "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=$laneKey " +
                                "mode=${if (isPaper6867) "PAPER" else "LIVE"} wallet=${walletSol.fmt(4)} " +
                                "baseline=${baseline6956?.let { it.fmt(4) } ?: "-"} ratio=${"%.2f".format(ratio6956)} " +
                                "lift=${"%.2f".format(lift6956)} status=${com.lifecyclebot.engine.truth.RunnerAutoCompound6422.statusLine()}",
                        )
                        PipelineHealthCollector.labelInc("RUNNER_AUTO_COMPOUND_APPLIED_6956")
                    } catch (_: Throwable) {}
                }
                lift6956
            } else 1.0
        } catch (_: Throwable) { 1.0 }
        val growthLift6416 = laneWinBump6416 * walletTierLift6416 * runnerCompoundLift6956
        // V5.0.6950 §THE_GUARD_THAT_WATCHED_AND_WAS_NEVER_ASKED.
        //
        // AntiRewardHackingGuard6439 exists for one operator directive: "Bad
        // behaviour should NEVER be seen or recognised as good behaviour."
        // Learners rationalise expanding risk after a loss — "I lost because my
        // size was too small, next time bigger" — and that wipes accounts.
        //
        // Its observation half IS wired: BotService feeds observeWalletBalance
        // every loop, so the rolling 24h wallet high has been tracked accurately
        // this whole time. Its DECISION half, canExpandRisk, had zero callers.
        // The file's own header states the contract it expected — "every learner
        // asks: canExpandRisk(currentWalletSol) -> Boolean and only proceeds with
        // an expand-risk tune if the answer is true" — and no learner ever did.
        // So the bot tracked its own drawdown precisely and then sized up
        // through it regardless, which is the exact behaviour the guard was
        // written to prevent.
        //
        // This is the right single gate: totalBoost6416 is where EVERY expansion
        // path converges — runner boost, moonshot multiplier, lane-win bump and
        // wallet-tier lift all multiply into it, and walletSol is in scope.
        //
        // IT CLAMPS TO 1.0, IT NEVER GOES BELOW. This declines to ADD risk while
        // the wallet is under its 24h high; it does not cut the base size. That
        // matters — the doctrine is "never throttle, never cap-to-dust, never
        // disable a lane", and a boost of 1.0 is the unboosted baseline, not a
        // throttle. Every lane keeps trading at full normal size.
        //
        // smallWalletTurbo6409 below is deliberately NOT gated: it is an explicit
        // operator directive for bankrolls under 0.2 SOL, where the 24h high is
        // noise, and it is already bounded by liquidity and spendable.
        val canExpandRisk6950 = try {
            // V5.0.7267 — the lane is passed so an expansion it has earned with
            // its own same-mode closes is not vetoed by another lane's drawdown.
            com.lifecyclebot.engine.truth.AntiRewardHackingGuard6439.canExpandRisk(walletSol, laneKey)
        } catch (_: Throwable) { true }
        val totalBoost6416 = if (!canExpandRisk6950) {
            val wanted6950 = effectiveBoost6415 * growthLift6416
            if (wanted6950 > 1.0) {
                try {
                    ForensicLogger.lifecycle(
                        "RISK_EXPANSION_VETOED_DRAWDOWN_6950",
                        "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=$laneKey " +
                            "wallet=${walletSol.fmt(4)} wantedBoost=$wanted6950 " +
                            "runnerBoost=$runnerBoost6408 moonshotMult=$moonshotMult6415 " +
                            "growthLift=$growthLift6416 applied=1.0 reason=below_24h_wallet_high " +
                            "note=baseline_size_unchanged_no_lane_throttled",
                    )
                    PipelineHealthCollector.labelInc("RISK_EXPANSION_VETOED_DRAWDOWN_6950")
                } catch (_: Throwable) {}
            }
            1.0
        } else effectiveBoost6415 * growthLift6416
        val walletCapSol6408 = if (totalBoost6416 > 1.0) {
            val relaxed = walletCapSol * totalBoost6416
            try {
                ForensicLogger.lifecycle(
                    "GROWTH_RUNNER_CAP_RELAX_6408",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=$laneKey boost=$effectiveBoost6415 runnerBoost=$runnerBoost6408 moonshotMult=$moonshotMult6415 " +
                        "walletCap=${walletCapSol.fmt(4)} relaxed=${relaxed.fmt(4)} spendable=${spendable.fmt(4)}",
                )
                PipelineHealthCollector.labelInc("GROWTH_RUNNER_CAP_RELAX_6408")
            } catch (_: Throwable) {}
            relaxed.coerceAtMost(spendable)
        } else walletCapSol
        // V5.0.6409 §3 — SMALL-WALLET TURBO.
        // Operator directive: "When wallet < 0.2 SOL AND runnerBoost active,
        // allow the entire liquidity-safe amount (skip the doctrine cap
        // entirely) so early growth compounds faster from a tiny bankroll."
        // Bounded by liquidityCapSol and spendable, so this never overspends
        // beyond what the pool can absorb or the wallet actually holds.
        val smallWalletTurbo6409 = spendable < 0.20 && runnerBoost6408 > 1.0
        val cap = if (smallWalletTurbo6409) {
            val turboCap = minOf(liquidityCapSol, spendable)
            try {
                ForensicLogger.lifecycle(
                    "SMALL_WALLET_TURBO_6409",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} lane=$laneKey wallet=${walletSol.fmt(4)} " +
                        "spendable=${spendable.fmt(4)} runnerBoost=$runnerBoost6408 " +
                        "walletCapBypassed=${walletCapSol6408.fmt(4)} turboCap=${turboCap.fmt(4)}",
                )
                PipelineHealthCollector.labelInc("SMALL_WALLET_TURBO_6409")
            } catch (_: Throwable) {}
            turboCap
        } else {
            minOf(liquidityCapSol, walletCapSol6408, spendable)
        }
        // V5.0.7280 — the binding cap is remembered for the ticket that follows.
        try { if (cap.isFinite() && cap > 0.0) lastRealisticCapSol7280[ts.mint] = cap to System.currentTimeMillis() } catch (_: Throwable) {}
        try { if (lastRealisticCapSol7280.size > 4096) lastRealisticCapSol7280.clear() } catch (_: Throwable) {}
        val minRealistic = growthPolicy.minExecutableSol.coerceAtMost(cap)
        // V5.0.7760 §THE_DAMPERS_WERE_SIZING_INTO_A_FLOOR_THAT_UNDID_THEM.
        // desired was maxOf(requested, walletTarget, minExec): walletTarget (spendable ×
        // 4-24% × lane mult) lifted every damped size straight back up, and this runs
        // twice (doBuy and liveBuy.final), so the ~35 risk multipliers above (lane
        // expectancy, regime, heat, fragility, cost) could only ever raise size. The
        // risk stack now has the final say down to the minimum executable size;
        // walletTarget remains the growth reference in the trace. Field Manual §6:
        // size from risk — the stop distance and the edge — not from a wallet quota.
        val desired = maxOf(requestedSol, minRealistic).coerceAtMost(cap)
        if (walletTarget > desired + 0.0005) try { PipelineHealthCollector.labelInc("WALLET_TARGET_LIFT_DECLINED_7760") } catch (_: Throwable) {}
        val out = desired.coerceAtLeast(minOf(requestedSol, cap)).coerceAtMost(spendable)
        // V5.0.4131 — ABSOLUTE FLOOR. The user's mandate: "literally everything is
        // basically .01 sol buys" — unsustainable. When the wallet is healthy AND
        // the token has at least minimum exitable liquidity ($500), guarantee a
        // floor of MIN_ENTRY_SOL (0.040 SOL ≈ $4). TOXIC/CATASTROPHIC verdicts
        // bypass this floor (they shouldn't be sized up).
        val absFloor4131 = com.lifecyclebot.engine.LiveSizingProfile.MIN_ENTRY_SOL
        val walletHealthy = spendable > absFloor4131 * 3.0   // 3× headroom for fees + slippage
        val liquidityAdequate = liqUsd >= 500.0               // exitable
        val skipFloorForToxic = gooseImpactVerdict4131 == com.lifecyclebot.engine.TokenWinMemory.Verdict.TOXIC ||
                                 gooseImpactVerdict4131 == com.lifecyclebot.engine.TokenWinMemory.Verdict.CATASTROPHIC
        val outWithFloor = if (walletHealthy && liquidityAdequate && !skipFloorForToxic) {
            maxOf(out, absFloor4131).coerceAtMost(spendable)
        } else out
        if (outWithFloor > out + 0.0005) {
            try { ForensicLogger.lifecycle("LIVE_ABS_FLOOR_LIFT_V4131", "symbol=${ts.symbol} lane=$laneKey out=${out.fmt(4)} → ${outWithFloor.fmt(4)} (goose=${gooseImpactVerdict4131.name} liq=${liqUsd.toInt()} wallet=${walletSol.fmt(3)})") } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("LIVE_ABS_FLOOR_LIFT_V4131") } catch (_: Throwable) {}
        }
        try {
            ForensicLogger.lifecycle(
                "GROWTH_MODE_TRACE",
                "mint=${ts.mint.take(10)} symbol=${ts.symbol} source=$source lane=$laneKey requested=${requestedSol.fmt(4)} walletTarget=${walletTarget.fmt(4)} out=${outWithFloor.fmt(4)} wallet=${walletSol.fmt(4)} spendable=${spendable.fmt(4)} liqUsd=${liqUsd.toInt()} liquidityCap=${liquidityCapSol.fmt(4)} walletCap=${walletCapSol.fmt(4)} cap=${cap.fmt(4)} minExec=${minRealistic.fmt(4)} score=${score.fmt(1)} growth=${growthPolicy.reason} goose=${gooseImpactVerdict4131.name}",
            )
        } catch (_: Throwable) {}
        if (kotlin.math.abs(outWithFloor - requestedSol) >= 0.0005) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_REALISTIC_SIZE_AUTHORITY",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} source=$source lane=$laneKey requested=${requestedSol.fmt(4)} target=${walletTarget.fmt(4)} out=${outWithFloor.fmt(4)} wallet=${walletSol.fmt(4)} spendable=${spendable.fmt(4)} liqUsd=${liqUsd.toInt()} cap=${cap.fmt(4)} score=${score.fmt(1)} growth=${growthPolicy.reason}",
                )
            } catch (_: Throwable) {}
        }
        return outWithFloor
    }

    private fun applyKellyCap(size: Double, walletSol: Double, confidence: Double): Double {
        return try {
            val kellyCap = com.lifecyclebot.engine.PositionSizing.kellyCapFromGlobalStats(
                walletSol = walletSol,
                config = cfg(),
                modeMultiplier = 1.0,
                confidence = confidence,
            ) ?: return size  // null = stats too thin → no-op
            val cap = kellyCap * 1.5
            if (size > cap) {
                onLog("📐 KellyCap: ${"%.4f".format(size)} → ${"%.4f".format(cap)} SOL (lifetime Kelly+50% headroom)", "sizing")
                cap
            } else size
        } catch (_: Throwable) { size }
    }

    /**
     * V5.0.7162 §COST WAS EATING 72% OF THE LOSS AND NOTHING WAS LOOKING AT IT.
     *
     * Operator's paper ledger, 5.0.7155:
     *
     *     realized = -0.8659 SOL      fees = 0.6224 SOL
     *
     * Gross of costs the book is about -0.24 SOL. Net of costs it is -0.87.
     * Fees are SEVENTY-TWO PERCENT of the realised loss. That is not a
     * strategy result, it is a cost structure, and no edge survives it.
     *
     * The mechanism is the sizing stack. Roughly twenty-five multipliers
     * compound downward — ColdStreakDamper x0.25, laneCap 12%, regime DUMP
     * x0.35, laneBias x0.50 — and every one of them SHRINKS. The order then
     * lands on the 0.05 SOL floor. Round-trip cost (buy slip + liquidity-
     * implied sell slip + priority fee + 1% platform + spread + MEV) is
     * near-fixed per trade, so shrinking the notional raises cost as a
     * PERCENTAGE of the position. A configuration that maximises trade count
     * and minimises trade size is a cost-maximising configuration.
     *
     * The bot already computes both halves of the comparison and has never
     * made it: LiveBreakEvenGuard.requiredEdgePct is this trade's full
     * round-trip cost, and expectedEdgePct is its forecast upside. 7149 put
     * both on the Position, but only AFTER the buy — as a record, not a
     * decision.
     *
     * So make the decision. When the forecast edge cannot clear the cost of
     * the round trip, REFUSE rather than shrink. A trade whose expected move
     * is smaller than its fee is a donation, and taking it at dust size
     * donates slightly less while still paying the fixed leg.
     *
     * DELIBERATELY NARROW, because throughput is the other half of the
     * operator's goal and this must not become a new choke:
     *   - Both figures must be present and positive. An absent forecast is
     *     NOT evidence of no edge — that is the defect this whole run of
     *     builds removed — so unknown proceeds untouched.
     *   - A margin is required, not equality, so marginal trades still go.
     *   - Refusal is reported per lane, so its cost in throughput is
     *     measurable and reversible rather than invisible.
     */
    // V5.0.7163 — plain `val`, not `const val`. Executor is a CLASS, and
    // Kotlin allows const only at top level, in a named object, or in a
    // companion. The const vals added earlier this run compiled because
    // their owners (KeylessLlmClient, LearnedPolicyDegeneracyWatch7102) are
    // objects; this one is not, and 7162 went red on exactly that line.
    private val COST_EDGE_MARGIN_7162 = 1.15

    // V5.0.7280 — the realistic sizer's binding cap per mint (liquidity /
    // curve / wallet / spendable), stamped with its time, so the paper ticket
    // that follows can be bounded by the same cap instead of by a sealed
    // notional and a confidence press that never saw it.
    private val lastRealisticCapSol7280 = java.util.concurrent.ConcurrentHashMap<String, Pair<Double, Long>>()

    /**
     * V5.0.7280 — a cap-derived entry basis (see EntryBasisSeed7280) is
     * observed against the mark stack before it can be debited. Returns the
     * snapshot unchanged when the basis is not cap-derived, a re-priced
     * snapshot when the stack agrees within 25%, and null when the stack is
     * empty, contested, or contradicts the seed — in which case there is no
     * honest basis to buy on and the entry is refused, exactly as 7275 does
     * for CRYPTO_ALT.
     */
    private fun observeCapDerivedBasis7280(ts: TokenState, snap: MintEntryMarketSnapshot): MintEntryMarketSnapshot? {
        if (!com.lifecyclebot.engine.truth.EntryBasisSeed7280.isCapDerived(snap.priceSource, ts.mint)) return snap
        val fan = try {
            com.lifecyclebot.network.ParallelMarkFanout7088.resolve7088(listOf(ts.mint))[ts.mint]
        } catch (_: Throwable) { null }
        val now = System.currentTimeMillis()
        if (fan == null || !fan.priceUsd.isFinite() || fan.priceUsd <= 0.0) {
            try {
                PipelineHealthCollector.labelInc("PAPER_ENTRY_BASIS_CAP_DERIVED_UNOBSERVED_7280")
                ForensicLogger.lifecycle(
                    "PAPER_ENTRY_BASIS_CAP_DERIVED_UNOBSERVED_7280",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} seed=${snap.priceUsd} src=${snap.priceSource} action=refuse_no_observed_basis",
                )
            } catch (_: Throwable) {}
            return null
        }
        if (fan.sourceCount >= 2 && !fan.corroborated) {
            try { PipelineHealthCollector.labelInc("PAPER_ENTRY_BASIS_CAP_DERIVED_CONTESTED_7280") } catch (_: Throwable) {}
            return null
        }
        val ratio = fan.priceUsd / snap.priceUsd
        if (!ratio.isFinite() || ratio < 0.8 || ratio > 1.25) {
            try {
                PipelineHealthCollector.labelInc("PAPER_ENTRY_BASIS_CAP_DERIVED_CONTRADICTED_7280")
                ForensicLogger.lifecycle(
                    "PAPER_ENTRY_BASIS_CAP_DERIVED_CONTRADICTED_7280",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} seed=${snap.priceUsd} observed=${fan.priceUsd} " +
                        "ratio=${"%.4g".format(ratio)} sources=${fan.sources} action=refuse_seed_is_not_the_market",
                )
            } catch (_: Throwable) {}
            return null
        }
        val label = if (fan.corroborated) "FANOUT_CORROBORATED_7088_x${fan.agreeingCount}" else "FANOUT_UNCORROBORATED_7088"
        synchronized(ts) {
            com.lifecyclebot.engine.truth.TokenFacts.writePrice(ts, fan.priceUsd, label, com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER, now)  // V5.0.8552
        }
        try { PipelineHealthCollector.labelInc("PAPER_ENTRY_BASIS_CAP_DERIVED_OBSERVED_7280") } catch (_: Throwable) {}
        return snap.copy(priceUsd = fan.priceUsd, priceSource = label, capturedAtMs = now)
    }

    /**
     * V5.0.8094 — timing at the FILL, not only at the decision. The admission was graded on the price at the decision; a
     * coin that ran [MOVED_MAX_PCT_8094]+ since then, or that is now chasing a spike (LiveEdgeGate7877.chasing8065 on the
     * current snapshot), is no longer the trade that was graded (8094: SHITCOIN fills ~40 s late, stopped -17..-40%).
     */
    private fun movedSinceDecisionRefused8094(ts: TokenState, lane: String): Boolean = try {
        val d = com.lifecyclebot.engine.truth.ForwardReturnLabeler7731.decisionPx8094(ts.mint)
        val snap = try { TokenMetricStageRouter.snapshot(ts) } catch (_: Throwable) { null }
        val moved = d != null && System.currentTimeMillis() - d.second in 0L..3L * 60_000L &&
            movedSinceDecision8094(d.first, ts.lastPrice, MOVED_MAX_PCT_8094)
        // V5.0.9182 — without the 5-minute arm, as the live gate reads it since 9177: a 5-minute spike alone is not a chase
        val chasing = snap != null && com.lifecyclebot.engine.truth.LiveEdgeGate7877.chasing8065(
            snap.runupFromLocalLowPct, snap.currentVsPeak, Double.NaN)
        if (moved || chasing) {
            val why = if (moved) "MOVED_SINCE_DECISION_8094" else "CHASING_AT_FILL_8094"
            PipelineHealthCollector.labelInc("${why}_${lane.uppercase().take(20)}")
            ForensicLogger.lifecycle(why, "mint=${ts.mint.take(10)} symbol=${ts.symbol} lane=$lane decisionPx=${d?.first ?: -1.0} nowPx=${ts.lastPrice}")
            true
        } else false
    } catch (_: Throwable) { false }

    private fun costExceedsEdge7162(
        ts: TokenState,
        sizeSol: Double,
        score: Double,
        lane: String,
    ): Boolean {
        if (sizeSol <= 0.0) return false
        if (RuntimeModeAuthority.isLive() && movedSinceDecisionRefused8094(ts, lane) &&
            !(try { com.lifecyclebot.engine.truth.LiveEdgeGate7877.cellOrKindProven8094(ts, lane) } catch (_: Throwable) { false })) return true
        return try {
            val laneKey = lane.ifBlank { "STANDARD" }
            val required = com.lifecyclebot.engine.LiveBreakEvenGuard.requiredEdgePct(
                ts, laneKey, laneKey, cfg().slippageBps, sizeSol, score,
            )
            val expected = com.lifecyclebot.engine.LiveBreakEvenGuard.expectedEdgePct(laneKey, score)
            // Absence is not a fact: no cost model or no forecast means no
            // opinion, and no opinion means do not block.
            if (!required.isFinite() || required <= 0.0) return false
            if (!expected.isFinite()) return false
            // V5.0.7162b §ZERO FROM THIS FUNCTION IS SOMETIMES A MEASUREMENT.
            //
            // expectedEdgePct gates EVERY evidence term on winRatePct >= 45
            // and totalSolPnl > 0 (LiveBreakEvenGuard:36, :47, :56). For the
            // operator's bleeders — EXPRESS 0% WR / -0.128 SOL, BLUECHIP 0% /
            // -0.0999, QUALITY 5.9% / -0.29, CORE 0% / -0.046 — every term
            // therefore returns 0.0 and only the score prior survives.
            //
            // So a 0.0 here means EITHER "no evidence" OR "evidence, and it
            // says no edge", and the return value alone cannot tell them
            // apart. Treating both as "proceed" — which is what I wrote first
            // — would let exactly the four lanes bleeding the book keep
            // paying full round-trip cost, which is the thing this gate
            // exists to stop.
            //
            // LaneExpectancyDamper can tell them apart. A non-neutral
            // multiplier means it has enough closes to hold an opinion; on
            // that snapshot it read EXPRESS x0.39, QUALITY x0.52, CORE x0.73,
            // BLUECHIP x0.73 against CYCLIC x1.00 and PROJECT_SNIPER x1.00.
            // Mature evidence plus zero forecast edge against a real cost is
            // a refusal. No evidence is still no opinion, and still proceeds.
            //
            // This is item 2 of the operator's plan — stop the bleeders —
            // arriving as a consequence of item 1 rather than as a second
            // hand-picked EV threshold. The lanes keep discovering,
            // qualifying, rotating tactics and learning; they just stop
            // paying fees to relearn what they have already shown. And the
            // damper returns to neutral if expectancy recovers, so this
            // releases itself without an operator unpause.
            if (expected <= 0.0) {
                val damperOpinion7162 = try {
                    com.lifecyclebot.engine.LaneExpectancyDamper.sizeMultiplier(laneKey)
                } catch (_: Throwable) { 1.0 }
                val laneHasEvidence7162 =
                    damperOpinion7162.isFinite() && kotlin.math.abs(damperOpinion7162 - 1.0) > 1e-9
                if (!laneHasEvidence7162) return false
                // V5.0.7265 §ONE_CLOSE_IS_NOT_A_MEASUREMENT.
                //
                // The test above assumed "non-neutral multiplier" meant "enough
                // closes to hold an opinion" (the comment says so: "it has
                // enough closes"). V5.0.6715 made the damper non-neutral from
                // trade ONE. Operator 5.0.7263: CYCLIC×0.87 on n=1,
                // PROJECT_SNIPER×0.98 on n=1, CORE×0.67 on n=2 — and
                // COST_EXCEEDS_EDGE_REFUSED_7162 = 1971 against EXEC = 57.
                // Every lane was "evidenced" by its first loss; a cold scorer
                // (9–32) gives a zero score prior; so zero-edge-plus-evidence
                // refused nearly everything for the rest of the session, and a
                // lane that cannot enter cannot earn the closes that lift its
                // multiplier. Same cold-start deadlock as 7259/7262.
                //
                // Apply the bar this branch always claimed: the lane's same-mode
                // clean close count must reach the damper's own MIN_TRADES
                // before a zero forecast is read as "evidence says no edge".
                // Under that count the forecast is absent, not negative, and
                // absence proceeds — the rule three lines up. Nothing about
                // the cost model, the margin or the mature-lane refusal moves.
                val closes7265 = try {
                    com.lifecyclebot.engine.LaneExpectancyDamper.sameModeCloses7265(laneKey)
                } catch (_: Throwable) { 0 }
                if (closes7265 < com.lifecyclebot.engine.LaneExpectancyDamper.MATURE_EVIDENCE_CLOSES_7265) {
                    try {
                        PipelineHealthCollector.labelInc("COST_EDGE_ZERO_IMMATURE_EVIDENCE_PROCEEDS_7265")
                        PipelineHealthCollector.labelInc(
                            "COST_EDGE_ZERO_IMMATURE_EVIDENCE_PROCEEDS_7265_${laneKey.uppercase().take(20)}",
                        )
                    } catch (_: Throwable) {}
                    return false
                }
                try {
                    PipelineHealthCollector.labelInc("COST_EDGE_ZERO_WITH_LANE_EVIDENCE_7162")
                } catch (_: Throwable) {}
            }
            // V5.0.7302 §A_LANE_THAT_NETS_POSITIVE_HAS_ALREADY_PAID_ITS_COSTS.
            //
            // 5.0.7301: PROJECT_SNIPER — the best lane on the book at +127%
            // mean per close and +1.36 SOL net — was refused 173 times here.
            // expectedEdgePct only reads lane evidence at >=8 leaderboard
            // trades / >=15 journal rows, so with 7 closes it saw nothing but
            // a small score prior, which loses to the round-trip cost of a
            // thin pool every time. The lane's realised mean NET return
            // (OracleTradeHistory7287: net of every fee and slippage it paid)
            // is the direct measurement this gate estimates. In paper, a lane
            // at or past the damper's own maturity count whose realised net
            // mean is positive proceeds. Live keeps the live-terminal rule.
            if (com.lifecyclebot.engine.RuntimeModeAuthority.isPaper()) {
                val netStat7302 = try {
                    com.lifecyclebot.engine.truth.OracleTradeHistory7287.lane(laneKey)
                        ?: if (laneKey.equals("PROJECT_SNIPER", true)) com.lifecyclebot.engine.truth.OracleTradeHistory7287.lane("PRESALE_SNIPE") else null
                } catch (_: Throwable) { null }
                if (netStat7302 != null &&
                    netStat7302.n >= com.lifecyclebot.engine.LaneExpectancyDamper.MATURE_EVIDENCE_CLOSES_7265 &&
                    netStat7302.meanNetPct > 0.0 && expected < required * COST_EDGE_MARGIN_7162
                ) {
                    try {
                        PipelineHealthCollector.labelInc("COST_EDGE_LANE_NET_POSITIVE_PROCEEDS_7302")
                        PipelineHealthCollector.labelInc("COST_EDGE_LANE_NET_POSITIVE_PROCEEDS_7302_${laneKey.uppercase().take(20)}")
                    } catch (_: Throwable) {}
                    return false
                }
            }
            val blocked = expected < required * COST_EDGE_MARGIN_7162
            if (blocked) {
                try {
                    PipelineHealthCollector.labelInc("COST_EXCEEDS_EDGE_REFUSED_7162")
                    PipelineHealthCollector.labelInc(
                        "COST_EXCEEDS_EDGE_REFUSED_7162_${laneKey.uppercase().take(20)}",
                    )
                    ForensicLogger.lifecycle(
                        "COST_EXCEEDS_EDGE_REFUSED_7162",
                        "mint=${ts.mint.take(10)} symbol=${ts.symbol} lane=$laneKey " +
                            "sizeSol=${"%.4f".format(sizeSol)} score=${"%.1f".format(score)} " +
                            "expectedEdgePct=${"%.2f".format(expected)} requiredEdgePct=${"%.2f".format(required)} " +
                            "margin=$COST_EDGE_MARGIN_7162 liqUsd=${ts.lastLiquidityUsd.toInt()} " +
                            "action=refuse_not_shrink_a_trade_smaller_than_its_fee_is_a_donation",
                    )
                } catch (_: Throwable) {}
            } else {
                try { PipelineHealthCollector.labelInc("COST_EDGE_CLEARED_7162") } catch (_: Throwable) {}
            }
            blocked
        } catch (_: Throwable) { false }
    }

    /**
     * V5.9.1518 / V5.0.4202 — cap LIVE buy size only for REAL unresolved ledger drift.
     * Runtime 4199/4201 pictures showed InvariantGuardian/LLM reporting
     * reconciler.totalChecked=0 while LiveWalletReconciler logs had checked=2.
     * Root pattern: the sizing cap read PositionWalletReconciler only, while
     * RuntimeStateSnapshot uses the effective reconciler truth across position,
     * sell, and live-wallet reconcilers. That stale surface silently dust-capped
     * live buys even when wallet truth was being checked.
     *
     * Keep catastrophic protection, but do not throttle growth for a single
     * canonical>wallet drift when an active sell/lease is already resolving it
     * and any reconciler has checked wallet/position truth.
     */
    private fun applyLedgerDriftCap(size: Double): Double {
        return try {
            if (isPaperRT()) return size
            val snap = com.lifecyclebot.engine.execution.PositionWalletReconciler.snapshot()
            val positionChecked = snap.totalChecked
            val sellChecked = try { com.lifecyclebot.engine.sell.SellReconciler.totalChecked.toInt() } catch (_: Throwable) { 0 }
            val liveWalletChecked = try { com.lifecyclebot.engine.sell.LiveWalletReconciler.totalChecked() } catch (_: Throwable) { 0 }
            val effectiveChecked = maxOf(positionChecked, sellChecked, liveWalletChecked)
            val canonical = try { com.lifecyclebot.engine.HostWalletTokenTracker.getOpenCount() } catch (_: Throwable) { 0 }
            val walletHeld = try { com.lifecyclebot.engine.HostWalletTokenTracker.getActuallyHeldCount() } catch (_: Throwable) { 0 }
            val proofGrace6019 = try { com.lifecyclebot.engine.HostWalletTokenTracker.getOpenAwaitingWalletProofCount(90_000L) } catch (_: Throwable) { 0 }
            val driftCount = (canonical - walletHeld - proofGrace6019).coerceAtLeast(0)
            val activeSellResolution = try {
                com.lifecyclebot.engine.sell.CloseLease.activeBlockingLeaseCount() +
                    com.lifecyclebot.engine.sell.SellJobRegistry.activeCount()
            } catch (_: Throwable) { 0 }
            val benignSingleDriftResolving = driftCount <= 1 && effectiveChecked > 0 && activeSellResolution > 0
            val reconcilerStalled = effectiveChecked == 0 && canonical > 0
            val unresolvedDrift = driftCount > 0 && !benignSingleDriftResolving
            if ((unresolvedDrift || reconcilerStalled) && size > LEDGER_DRIFT_MAX_LIVE_SOL) {
                onLog("🛡 LedgerDriftCap: ${"%.4f".format(size)} → ${"%.4f".format(LEDGER_DRIFT_MAX_LIVE_SOL)} SOL (canonical=$canonical walletHeld=$walletHeld drift=$driftCount checked=$effectiveChecked pos=$positionChecked sell=$sellChecked live=$liveWalletChecked activeSell=$activeSellResolution)", "sizing")
                try { com.lifecyclebot.engine.ForensicLogger.lifecycle("LIVE_SIZE_CAPPED_LEDGER_DRIFT", "size=${"%.4f".format(size)} cap=$LEDGER_DRIFT_MAX_LIVE_SOL canonical=$canonical walletHeld=$walletHeld drift=$driftCount checked=$effectiveChecked posChecked=$positionChecked sellChecked=$sellChecked liveWalletChecked=$liveWalletChecked activeSell=$activeSellResolution") } catch (_: Throwable) {}
                LEDGER_DRIFT_MAX_LIVE_SOL
            } else {
                if (benignSingleDriftResolving) {
                    try { com.lifecyclebot.engine.ForensicLogger.lifecycle("LIVE_LEDGER_DRIFT_CAP_BYPASS_RESOLVING_4202", "canonical=$canonical walletHeld=$walletHeld drift=$driftCount checked=$effectiveChecked activeSell=$activeSellResolution action=size_normal") } catch (_: Throwable) {}
                }
                size
            }
        } catch (_: Throwable) { size }
    }

    /**
     * Calculate buy size for FDG evaluation.
     * Simplified wrapper around buySizeSol for the Final Decision Gate.
     */
    fun calculateBuySize(
        ts: TokenState,
        walletSol: Double,
        totalExposureSol: Double,
        openPositionCount: Int,
        quality: String,
    ): Double {
        return buySizeSol(
            entryScore = ts.entryScore,
            walletSol = walletSol,
            currentOpenPositions = openPositionCount,
            currentTotalExposure = totalExposureSol,
            walletTotalTrades = 0,  // Not critical for size calc
            liquidityUsd = ts.lastLiquidityUsd,
            mcapUsd = ts.lastMcap,
            aiConfidence = 50.0,  // Default confidence for FDG size calc
            phase = ts.phase,
            source = ts.source,
            brain = brain,
            setupQuality = quality,
            ts = ts,  // V5.9.69: enable PatternClassifier
        )
    }
    
    /**
     * V5.0.4162 — canonical execution-lane resolver.
     *
     * Root fix: source labels (PUMP_FUN_NEW / DATA_ORCHESTRATOR /
     * MEME_REGISTRY_RESTORE) were being used as lane keys inside the universal
     * doBuy() size/discipline choke. That poisoned LanePolicy, LaneTimeoutGate,
     * LiveStrategyTuner, UnifiedPolicyHead, ScannerLaneBridge, and journal/close
     * attribution by training/scaling SOURCE buckets instead of real MemeTrader
     * lanes. This resolver returns only canonical lane names; discovery source
     * stays a separate dimension.
     */
    private fun normalizeExecutionLane(raw: String?): String {
        val u0 = raw?.trim()?.uppercase().orEmpty()
        if (u0.isBlank()) return ""
        val u = u0.replace('-', '_').replace(' ', '_')
        return when {
            u == "BLUE_CHIP" || u == "BLUE_CHIPS" || u == "BLUECHIPS" -> "BLUECHIP"
            u == "SHITCOIN_EXPRESS" || u == "SHITCOINEXPRESS" -> "EXPRESS"
            u.startsWith("MOONSHOT_") -> "MOONSHOT"
            u in setOf(
                "STANDARD", "CORE", "V3", "MEME", "SHITCOIN", "MOONSHOT", "EXPRESS",
                "QUALITY", "BLUECHIP", "TREASURY", "CASHGEN", "CYCLIC", "MANIPULATED",
                "DIP_HUNTER", "PROJECT_SNIPER", "PRESALE_SNIPE", "WHALE_FOLLOW",
                "COPYTRADE", "NETWORK_SIGNAL", "WALLET_RECOVERED"
            ) -> u
            else -> ""
        }
    }

    private fun resolveExecutionLane(ts: TokenState, identity: TradeIdentity? = null, fallback: String = "STANDARD"): String {
        val explicit = normalizeExecutionLane(identity?.executionLane)
        if (explicit.isNotBlank()) return explicit
        val cyclePrimary = try { normalizeExecutionLane(com.lifecyclebot.engine.TokenMetricStageRouter.preferredPrimaryLane(ts, "")) } catch (_: Throwable) { "" }
        if (cyclePrimary.isNotBlank()) return cyclePrimary
        val committedLegacy = if (ts.position.isOpen) normalizeExecutionLane(ts.position.tradingMode) else ""
        if (committedLegacy.isNotBlank()) return committedLegacy
        try {
            PipelineHealthCollector.labelInc("EXEC_LANE_IDENTITY_INVARIANT_FAILED")
            ForensicLogger.lifecycle("EXEC_LANE_IDENTITY_INVARIANT_FAILED", "mint=${ts.mint.take(10)} symbol=${ts.symbol} candidateVersion=${identity?.fdgCandidateVersion ?: 0L} explicit=${identity?.executionLane} cycle=$cyclePrimary position=${ts.position.tradingMode} identitySource=${identity?.source} tokenSource=${ts.source} fallback=$fallback")
        } catch (_: Throwable) {}
        return fallback
    }

    /**
     * Record a trade to both TokenState and persistent TradeHistoryStore
     */
    /**
     * V5.0.7807 — ONE ECONOMIC IDENTITY (Field Manual L415: reconcile journal,
     * fills, balances). A journal row without a caller-supplied positionId was
     * stamped with TradeOutcomeLedger's "gen:MODE:mint:openedAt:LANE" id, while
     * canonical OPEN, lot ledger, economic events and the finalized-trade bus all
     * key on the canonical "MODE:mint:run:seq" id — so BUY → OPEN → lot → SELL
     * → journal → bus → learner could not be joined by positionId. Prefer the
     * canonical id whenever a canonical row for this mode+mint exists; fall back
     * to the ledger id only when canonical has no record (never a fabricated
     * canonical-looking id).
     */
    private fun canonicalJournalPositionId7807(ts: TokenState, trade: Trade): String {
        val mint7807 = trade.mint.ifBlank { ts.mint }
        val paper7807 = if (trade.mode.isNotBlank()) trade.mode.equals("paper", true) else ts.position.isPaperPosition
        val canonical7807 = try {
            val id = com.lifecyclebot.engine.truth.ExecutorCanonicalMirror6442.positionIdOf(mint7807, paper7807)
            val p = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(id)
            val terminal7807 = p != null && (p.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED ||
                p.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.QUARANTINED)
            val entryMs7807 = ts.position.entryTime
            // A BUY never inherits a closed id; an exit never inherits a canonical row
            // whose last mutation predates this position's entry (previous position).
            when {
                p?.mint != mint7807 -> null
                trade.side.equals("BUY", true) && terminal7807 -> null
                terminal7807 && entryMs7807 > 0L && (p?.lastMutationMs ?: 0L) < entryMs7807 - 60_000L -> null
                else -> id
            }
        } catch (_: Throwable) { null }
        if (canonical7807 != null) return canonical7807
        try { PipelineHealthCollector.labelInc("JOURNAL_POSITION_ID_LEDGER_FALLBACK_7807") } catch (_: Throwable) {}
        return try { com.lifecyclebot.engine.TradeOutcomeLedger.positionId(ts, trade) } catch (_: Throwable) { "" }
    }

    private fun recordTrade(ts: TokenState, inputTrade8391: Trade, netIncludesFee9491: Boolean = false) {
        val performanceFee8391 = if (inputTrade8391.side.equals("SELL", true) && inputTrade8391.mode.equals("live", true))
            PerformanceFees8391.feeForSignature(inputTrade8391.sig, "live", inputTrade8391.mint.ifBlank { ts.mint }) else 0.0
        val trade = if (performanceFee8391 > 0.0) inputTrade8391.copy(
            feeSol = inputTrade8391.feeSol + performanceFee8391,
            pnlSol = if (netIncludesFee9491) inputTrade8391.netPnlSol + performanceFee8391 else inputTrade8391.pnlSol,
            netPnlSol = com.lifecyclebot.engine.truth.LiveSliceJournal9491.journalNet(
                inputTrade8391.netPnlSol, performanceFee8391, netIncludesFee9491)) else inputTrade8391
        // V5.0.6324 — ACCOUNTING IDEMPOTENCY GATE (operator hotfix §13).
        // A single confirmed transaction can arrive via websocket +
        // polling + wallet reconciliation + retry sweep. Each callback
        // used to write another journal row + governor mutation. Reject
        // duplicates keyed on {signature|mint|side}. Blank signatures
        // (early pre-broadcast estimates) always pass; those are
        // superseded by the canonical position authority ladder once a
        // real signature lands.
        try {
            val idempotencySig = trade.sig
            if (idempotencySig.isNotBlank() && !idempotencySig.startsWith("PHANTOM_")) {
                val mintForKey = if (trade.mint.isBlank()) ts.mint else trade.mint
                val actionForKey = trade.side.uppercase()
                val ok = com.lifecyclebot.engine.AccountingIdempotencyRegistry.claim(
                    idempotencySig, mintForKey, actionForKey,
                    reasonForLog = "recordTrade/${trade.reason.take(40)}",
                )
                if (!ok) return
            }
            // V5.0.6508 §P0-2 — PAPER CLOSE IDEMPOTENCY (STABLE closeId).
            // Paper trades usually have a blank `sig` so the classic
            // AccountingIdempotencyRegistry skip fires and the caller
            // could produce duplicate journal rows (operator-observed
            // 3× rndriz / 6× BLUE_CHIP mode_maxhold_zombie_de duplicates).
            // Synthesize a stable closeId for paper terminal SELLs.
            //
            // V5.0.6508a — operator screenshot revealed journal rows
            // land with positionId="" (`id=unlinked`), so the original
            // `trade.positionId.isNotBlank()` guard NEVER triggered
            // the dedup. Broadened: use positionId when present,
            // otherwise fall back to (mint + reason + 5-second tsBucket)
            // as the idempotency key. tsBucket=5s tolerates repeated
            // exit paths firing in the same tick without collapsing
            // legitimate re-entries.
            if (idempotencySig.isBlank() &&
                trade.mode.equals("paper", ignoreCase = true) &&
                trade.side.equals("SELL", ignoreCase = true) &&
                !trade.reason.startsWith("partial", ignoreCase = true) &&
                !trade.reason.contains("profit_lock", ignoreCase = true) &&
                !trade.reason.contains("capital_recovery", ignoreCase = true) &&
                !trade.reason.contains("wr_recovery_partial", ignoreCase = true)) {
                val mintForKey6508 = if (trade.mint.isBlank()) ts.mint else trade.mint
                if (mintForKey6508.isNotBlank()) {
                    val closeId6508 = if (trade.positionId.isNotBlank()) {
                        "PAPER:${trade.positionId}:${trade.reason.take(40)}"
                    } else {
                        // 5-second bucket so same-tick exit-path storms
                        // collapse; legitimate re-entries land in the
                        // next bucket window.
                        val tsBucket6508 = trade.ts / 5_000L
                        "PAPER:${mintForKey6508}:${trade.reason.take(40)}:${tsBucket6508}"
                    }
                    val ok6508 = com.lifecyclebot.engine.AccountingIdempotencyRegistry.claim(
                        closeId6508, mintForKey6508, "SELL",
                        reasonForLog = "paperClose6508/${trade.reason.take(40)}",
                    )
                    if (!ok6508) {
                        try {
                            ForensicLogger.lifecycle(
                                "PAPER_CLOSE_JOURNAL_DUPLICATE_SUPPRESSED_6508",
                                "mint=${mintForKey6508.take(10)} symbol=${ts.symbol} " +
                                    "positionId=${trade.positionId.take(24).ifBlank { "unlinked" }} " +
                                    "closeId=$closeId6508 " +
                                    "reason=${trade.reason.take(40)} " +
                                    "action=drop_duplicate_journal_row",
                            )
                            PipelineHealthCollector.labelInc("PAPER_CLOSE_JOURNAL_DUPLICATE_SUPPRESSED_6508")
                        } catch (_: Throwable) {}
                        return
                    }
                }
            }
        } catch (_: Throwable) {}
        // V5.9.791 — operator audit Item 1 + 2: PositionExitArbiter chokepoint.
        // Without this, a cascade of exit reasons (CASHGEN_STOP_LOSS firing
        // simultaneously with STRICT_SL and RAPID_CATASTROPHE_STOP on the
        // same Position) would each push a fresh Trade row + canonical
        // outcome + ToxicModeCircuitBreaker loss + MetaCognition outcome
        // + RunTracker30D row, polluting every learner and the journal.
        // Arbitrate ONLY for terminal SELLs (skip BUY + partial SELLs).
        //
        // V5.9.800 — operator audit FIX: profit-lock / capital-recovery /
        // WR-recovery partials use reason strings that DON'T start with
        // 'partial' (e.g. 'profit_lock_1.5x', 'capital_recovery_2x',
        // 'wr_recovery_partial_9'). Pre-V5.9.800 the arbiter treated those
        // as terminal, locking the positionKey on the FIRST profit lock
        // and then SUPPRESSING the actual terminal close — breaking the
        // entire fluid stop-loss / fluid profit-lock flow. Now we detect
        // ALL non-terminal sell signatures by reason prefix AND by an
        // independent quantity check: if the sell didn't move the
        // position size to zero (within rounding), it's a partial.
        try {
            val isSell = trade.side.equals("SELL", ignoreCase = true)
            val reasonLower = trade.reason.lowercase()
            val isPartialByReason =
                reasonLower.startsWith("partial") ||
                reasonLower.contains("partial_") ||
                reasonLower.contains("partialsell") ||
                reasonLower.startsWith("profit_lock") ||
                reasonLower.startsWith("capital_recovery") ||
                reasonLower.startsWith("wr_recovery") ||
                reasonLower.contains("_partial_") ||
                reasonLower.contains("profit_take_partial") ||
                reasonLower.contains("scale_out")
            // Quantity-based partial detection — independent of reason
            // string. If the position still has > 1% of qty left after
            // this sell, it's a partial. Defensive against future exit-
            // reason strings we haven't whitelisted yet.
            val isPartialByQty = try {
                val price = if (trade.price > 0.0) trade.price else 1.0
                val sellQty = trade.sol / price
                val totalQty = ts.position.qtyToken
                totalQty > 0.0 && sellQty < totalQty * 0.99
            } catch (_: Throwable) { false }
            val isPartial = isPartialByReason || isPartialByQty
            if (isSell && !isPartial) {
                // V5.0.4561 — mint-finality journal choke. Runtime 4540 showed
                // the same mint closing twice under different lane labels, e.g.
                // MANIPULATED loss followed by SHITCOIN scratch. TradeOutcomeLedger
                // keys include lane/entry identity, so lane drift can bypass the
                // close outcome suppressor. Live sell finality stamps
                // PositionCloseLedger before recordTrade(), so existence alone must
                // NOT suppress the first real row. Instead, allow exactly one
                // terminal journal row per fresh closeId, then suppress later rows
                // for that same mint-close finality regardless of lane/sig drift.
                val existingCloseId4561 = try { com.lifecyclebot.engine.PositionCloseLedger.closeIdOf(ts.mint, mode = if (ts.position.isPaperPosition) "PAPER" else "LIVE") } catch (_: Throwable) { null }
                if (!existingCloseId4561.isNullOrBlank() && !terminalSellJournaledCloseIds4561.add(existingCloseId4561)) {
                    try {
                        ForensicLogger.lifecycle(
                            "TERMINAL_SELL_DUPLICATE_SUPPRESSED_BY_CLOSE_LEDGER_4561",
                            "mint=${ts.mint.take(10)} symbol=${ts.symbol} closeId=$existingCloseId4561 reason=${trade.reason.take(80)} lane=${trade.tradingMode.ifBlank { ts.position.tradingMode }} sig=${trade.sig.take(16)}"
                        )
                        PipelineHealthCollector.labelInc("TERMINAL_SELL_DUPLICATE_SUPPRESSED_BY_CLOSE_LEDGER_4561")
                    } catch (_: Throwable) {}
                    return
                }
                val env = if (ts.position.isPaperPosition) "PAPER" else "LIVE"
                val verdict = com.lifecyclebot.engine.PositionExitArbiter.arbitrate(
                    canonicalMint = ts.mint,
                    entryTimeMs = ts.position.entryTime,
                    reason = trade.reason.ifBlank { "UNKNOWN_TERMINAL" },
                    env = env,
                    sig = trade.sig.ifBlank { null },
                )
                if (verdict.decision == com.lifecyclebot.engine.PositionExitArbiter.Decision.SUPPRESS) {
                    return
                }
                // V5.9.791 — pre-mark this tradeId as rich-published so the
                // legacy bridge (TradeHistoryStore.recordTrade →
                // publishFromLegacyTrade) early-returns and the arbiter slot
                // (just locked above) isn't falsely "suppressed-once" by the
                // bridge before the actual rich publish at line ~1600 fires.
                try {
                    val tradeId = "${ts.mint}_${trade.ts}"
                    com.lifecyclebot.engine.CanonicalOutcomeBus.markRichPublished(tradeId)
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
        // V5.9.1038 — operator V5.9.1037 triage: some exit paths
        // (sweepUniversalExits, rapid-monitor closes) construct Trade objects
        // without populating tradingMode, leaving downstream learners with
        // source=UNKNOWN. Inherit pos.tradingMode whenever Trade's is blank.
        // V5.9.1331 — UNKNOWN DATA-CAPTURE FIX (operator: "we need all data captured
        // correctly. what is the unknown"). UNKNOWN is NOT a lane — it is the bucket the
        // telemetry assigns when a trade's tradingMode is blank at journal time. The honest
        // backtest then reads that phantom bucket (n=87, sharpe -4.7) as "this lane loses,
        // STOP TRADING" — but those trades DID have a real lane; the mode field was simply
        // never stamped. Root cause: the main V3 buy route (doBuy → paperBuy at the spine
        // call site) does NOT pass layerTag, and position.tradingMode is set AFTER the buy
        // journals for lane-routed opens — so the BUY records blank and every downstream
        // SELL inherits blank too. Resolve the lane here through the best available signal,
        // in priority order, and fall back to "STANDARD" (the convention used everywhere
        // else in this file) instead of letting it reach the UNKNOWN bin. This makes the
        // expectancy/backtest bins reflect the lane that actually decided the trade.
        // Lane signals only, in priority order. trade.tradingMode and
        // ts.position.tradingMode are the REAL lane (BLUECHIP/SHITCOIN/TREASURY/...).
        // We deliberately do NOT fall back to the discovery source (PUMP_FUN_NEW,
        // DEX_TRENDING) — that is not a lane and would just create new phantom bins.
        // "STANDARD" is the established convention for a genuinely unclassified lane
        // (see ts.position.tradingMode.ifBlank{"STANDARD"} at the exit-side bin sites).
        fun isMeaningfulLaneName(raw: String?): Boolean {
            val u = raw?.trim()?.uppercase().orEmpty()
            return u.isNotBlank() && u !in setOf("UNKNOWN", "NULL", "NONE", "UNSET", "N/A", "NA")
        }
        val resolvedTradingMode = when {
            isMeaningfulLaneName(trade.tradingMode)       -> trade.tradingMode
            isMeaningfulLaneName(ts.position.tradingMode) -> ts.position.tradingMode
            else -> {
                // V5.0.4300 — live report showed every clean close landing in
                // STANDARD while all meme lanes were evaluating/trading. No lane
                // attribution means no per-trader learning. Use the lane resolver
                // as the final fallback so SHITCOIN/MOONSHOT/EXPRESS/etc. learn
                // from their own terminal outcomes instead of poisoning STANDARD.
                resolveExecutionLane(ts, fallback = "STANDARD")
            }
        }
        val ledgerPositionId = canonicalJournalPositionId7807(ts, trade)
        val entryTsForJournal = ts.position.entryTime.takeIf { it > 0L } ?: if (trade.side.equals("BUY", true)) trade.ts else trade.entryTsMs
        // V5.0.7355 — an exit row that carries its own sold-slice cost keeps it.
        // The live partial path shrinks ts.position BEFORE journaling, so the
        // position cost here is the REMAINING cost: the 60% moonbag bank was
        // judged against the 40% left (implied +232% vs +155%, quarantined as
        // PNL_PCT_SOL_BASIS_MISMATCH) and the final slice against 0 (no basis,
        // quarantined). Both halves of a real on-chain sale never reached the journal.
        val exitCarriesSliceCost7355 = (trade.side.equals("SELL", true) || trade.side.equals("PARTIAL_SELL", true)) &&
            trade.entryCostSol > 0.0 && trade.entryCostSol.isFinite()
        val entryCostForJournal = if (exitCarriesSliceCost7355) trade.entryCostSol
            else ts.position.costSol.takeIf { it > 0.0 } ?: if (trade.side.equals("BUY", true)) trade.sol else trade.entryCostSol
        // V5.0.6449 §3 — For SELL/PARTIAL rows, the caller (paperSell /
        // executeProfitLockSell) now supplies canonical-locked qty in
        // trade.entryQtyToken / trade.soldQtyToken. Prefer that over the
        // potentially-drifted ts.position.qtyToken to preserve the qty
        // source lock end-to-end into the journal.
        val entryQtyForJournal = if (!trade.side.equals("BUY", true) && trade.entryQtyToken > 0.0) {
            trade.entryQtyToken
        } else {
            ts.position.qtyToken.takeIf { it > 0.0 } ?: trade.entryQtyToken
        }
        val exitReason6509 = trade.reason.lowercase()
        val isExit6509 = trade.side.equals("SELL", true) || trade.side.equals("PARTIAL_SELL", true)
        val isPartial6509 = trade.side.equals("PARTIAL_SELL", true) || exitReason6509.contains("partial") ||
            exitReason6509.startsWith("profit_lock") || exitReason6509.startsWith("capital_recovery") || exitReason6509.contains("scale_out")
        // V5.0.6509 — source-locked token quantity. Economic return is never a token fraction.
        // Legacy inference is intentionally zero unless a future importer explicitly marks/provides it.
        val soldQtyForJournal = if (isExit6509) {
            com.lifecyclebot.engine.truth.PaperTokenQuantityAuthority6509.resolveJournalSoldQty(
                suppliedSoldQtyToken = trade.soldQtyToken,
                suppliedEntryQtyToken = trade.entryQtyToken,
                terminal = !isPartial6509,
                explicitLegacyInferenceQty = 0.0,
            )
        } else trade.soldQtyToken
        val entryMcapForJournal: Double = trade.entryMcapUsd.takeIf { it > 0.0 }
            ?: ts.position.entryMcap.takeIf { it > 0.0 }
            // V5.0.3809 — do NOT stamp current/discovery mcap onto SELL/PARTIAL rows.
            // If a restored/legacy position lacks entryMcap, leave it unknown (0) and let
            // the row display "mcap=n/a" instead of mislabeling exit/discovery mcap as entry mcap.
            ?: (if (trade.side.equals("BUY", true)) ts.lastMcap.takeIf { it > 0.0 } else null)
            ?: 0.0
        val proofStateForJournal4502 = trade.proofState.ifBlank {
            val sideU = trade.side.uppercase()
            val isPaper = isPaperRow7884(trade.mode, ts)
            when {
                isPaper -> "PAPER_SIMULATED"
                (sideU == "SELL" || sideU == "PARTIAL_SELL") && trade.sig.isNotBlank() -> "LIVE_FINALIZED"
                trade.sig.isNotBlank() -> "LIVE_SIG_CONFIRMED"
                else -> "LIVE_BROADCAST"
            }
        }
        var tradeWithMint = trade.copy(
            mint = if (trade.mint.isBlank()) ts.mint else trade.mint,
            tradingMode = com.lifecyclebot.engine.LaneAlias.normalize(resolvedTradingMode).ifBlank { resolvedTradingMode },
            positionId = trade.positionId.ifBlank { ledgerPositionId },
            entryTsMs = trade.entryTsMs.takeIf { it > 0L } ?: entryTsForJournal,
            entryPriceSnapshot = trade.entryPriceSnapshot.takeIf { it > 0.0 } ?: ts.position.entryPrice.takeIf { it > 0.0 } ?: if (trade.side.equals("BUY", true)) trade.price else 0.0,
            entryMcapUsd = entryMcapForJournal,
            entryQtyToken = entryQtyForJournal,
            entryCostSol = entryCostForJournal,
            soldQtyToken = soldQtyForJournal,
            remainingQtyToken = JournalQuantity9279.remainder(trade.side, trade.canonicalConsumedRaw, trade.remainingRawQty, trade.tokenDecimals, trade.remainingQtyToken, null, soldQtyForJournal) ?: if (isExit6509) 0.0 else entryQtyForJournal,
            entryPriceSource = trade.entryPriceSource.ifBlank { ts.position.entryPriceSource },
            entryPoolAddress = trade.entryPoolAddress.ifBlank { ts.position.entryPoolAddress },
            proofState = proofStateForJournal4502,
        )

        // V5.0.6320 — CANONICAL BUY FILL OVERRIDE (§8). If the wallet has
        // verified the entry fill for this mint (via promoteVerifiedLiveBuy),
        // the mint-keyed registry holds the immutable on-chain truth.
        // Override the SELL row's entry snapshot with those values so the
        // journal, learning brain, MFE tracker, and CSV export all read
        // the same authoritative fill — closing the multi-source-of-truth
        // divergence the operator saw on Pilly (journal e=$0.00009761 vs
        // position card $0.00000587 vs sell toast −31%).
        if (tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true)) {
            try {
                val fill6320 = LiveTerminalJournal9325.legacyMintFill(tradeWithMint)
                if (fill6320 != null) {
                    // V5.0.6323 — UNITS FIX. Journal Trade.entryPriceSnapshot
                    // is USD/token (mirrors ts.position.entryPrice which is
                    // written from proofEntryUsd in completeVerifiedLiveBuyWithProof).
                    // Preferring entryPriceSol here produced a ~1/solPrice
                    // (≈1/150) units divergence between journal rows and the
                    // Pilly-style position card. Missing historical USD evidence must
                    // not be replaced by SOL/token or converted at today's rate.
                    // Keep the row's existing USD snapshot when it is unavailable.
                    val canonicalEntryPx = fill6320.entryUsdForJournal9062() ?: 0.0
                    val stalePx = tradeWithMint.entryPriceSnapshot
                    val staleQty = tradeWithMint.entryQtyToken
                    val entryPxMismatch = canonicalEntryPx > 0.0 && stalePx > 0.0 &&
                        maxOf(canonicalEntryPx, stalePx) / minOf(canonicalEntryPx, stalePx) > 1.10
                    val entryQtyMismatch = fill6320.walletVerifiedQty > 0.0 && staleQty > 0.0 &&
                        maxOf(fill6320.walletVerifiedQty, staleQty) / minOf(fill6320.walletVerifiedQty, staleQty) > 1.10
                    if (entryPxMismatch || entryQtyMismatch) {
                        // V5.0.7785 — a terminal SELL leaves nothing; only a partial has a remainder.
                        val correctedRemaining = if (tradeWithMint.side.equals("SELL", true)) 0.0
                            else tradeWithMint.remainingQtyToken
                        tradeWithMint = tradeWithMint.copy(
                            entryPriceSnapshot = if (canonicalEntryPx > 0.0) canonicalEntryPx else tradeWithMint.entryPriceSnapshot,
                            entryQtyToken = fill6320.walletVerifiedQty,
                            // V5.0.7355 — a slice-costed exit keeps its slice basis; the
                            // whole-fill cost would re-break its pnl/cost reconciliation.
                            entryCostSol = if (!exitCarriesSliceCost7355 && fill6320.solSpentNet > 0.0) fill6320.solSpentNet else tradeWithMint.entryCostSol,
                            entryDecimals = if (fill6320.decimals >= 0) fill6320.decimals else tradeWithMint.entryDecimals,
                            entryTsMs = fill6320.entryTsMs.takeIf { it > 0L } ?: tradeWithMint.entryTsMs,
                            remainingQtyToken = JournalQuantity9279.remainder(tradeWithMint.side, tradeWithMint.canonicalConsumedRaw, tradeWithMint.remainingRawQty, tradeWithMint.tokenDecimals, tradeWithMint.remainingQtyToken, null, tradeWithMint.soldQtyToken) ?: correctedRemaining,
                            entryPriceSource = "CANONICAL_BUY_FILL_6320",
                        )
                        try {
                            ForensicLogger.lifecycle(
                                "SELL_JOURNAL_CANONICAL_OVERRIDE_6320",
                                "mint=${tradeWithMint.mint.take(10)} sym=${ts.symbol} stalePx=$stalePx→${canonicalEntryPx} staleQty=$staleQty→${fill6320.walletVerifiedQty} pxMismatch=$entryPxMismatch qtyMismatch=$entryQtyMismatch",
                            )
                            PipelineHealthCollector.labelInc("SELL_JOURNAL_CANONICAL_OVERRIDE_6320")
                        } catch (_: Throwable) {}
                    }
                }
            } catch (_: Throwable) {}
        }

        // V5.0.6314 — CANONICAL PnL SEPARATION (§12). Classify every SELL
        // row into one of four buckets and increment the matching counter
        // so operators can distinguish canonical live outcomes from
        // provisional / duplicated / broadcast telemetry rows. Only
        // LIVE_FINALIZED / LIVE_RECONCILED count toward canonical live
        // performance (already enforced by LiveConfidenceStats.load).
        if (tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true)) {
            try {
                when (proofStateForJournal4502.uppercase()) {
                    "LIVE_FINALIZED" -> PipelineHealthCollector.labelInc("LIVE_PNL_CONFIRMED_ROWS")
                    "LIVE_RECONCILED" -> PipelineHealthCollector.labelInc("LIVE_PNL_RECONCILED_ROWS")
                    "LIVE_SIG_CONFIRMED" -> PipelineHealthCollector.labelInc("LIVE_PNL_ESTIMATED_ROWS")
                    "LIVE_BROADCAST" -> PipelineHealthCollector.labelInc("LIVE_PNL_BROADCAST_EXCLUDED")
                    else -> PipelineHealthCollector.labelInc("LIVE_PNL_ESTIMATED_ROWS")
                }
            } catch (_: Throwable) {}
        }


        // V5.0.6312 — EXIT_REASON_INVARIANT (§13). If the SELL row's reason
        // claims TAKE_PROFIT / RUNNER / QUICK_RUNNER / +N% BANK but the
        // realised PnL is ≤ 0, rewrite the reason to
        // FALLBACK_AFTER_FAILED_PROFIT_EXIT and stamp the original label
        // on a counter so the audit trail is preserved. This closes the
        // "QUICK_RUNNER_10X_FULL_EXIT at a large loss" contradiction the
        // operator flagged in the LIVE_20260722_2114 export.
        if (tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true)) {
            // V5.0.6330 — LEARNING ELIGIBILITY CLASSIFIER (WADDLE cascade
            // defence). Every finalised SELL row is classified through
            // LearningEligibility so QUARANTINED_DECIMAL / PENDING_RECONCILIATION
            // rows are visible in telemetry and skipped by the governor
            // sample. This is the direct fix for the operator report
            // 'change WIN/LOSS label assignment across all strategies to
            // use actual execution results, not stale mark prices' — a
            // stale-mark-derived qty produces a decimal-skewed row that
            // this classifier now flags before it can retrain the brain.
            try {
                val windowStart = try { LiveEntrySafetyHold.governorWindowStart() } catch (_: Throwable) { 0L }
                val eligibility = LearningEligibility.classify(tradeWithMint, windowStart)
                PipelineHealthCollector.labelInc("LEARNING_ELIGIBILITY_${eligibility.eligibility.name}_6330")
                if (eligibility.eligibility != LearningEligibility.Eligibility.ELIGIBLE) {
                    ForensicLogger.lifecycle(
                        "LEARNING_ELIGIBILITY_QUARANTINED_6330",
                        "mint=${tradeWithMint.mint.take(10)} mode=${tradeWithMint.tradingMode} eligibility=${eligibility.eligibility} reason=${eligibility.reason} pnl=${"%.4f".format(tradeWithMint.pnlSol)} realized=${"%.4f".format(tradeWithMint.netPnlSol)}",
                    )
                }
            } catch (_: Throwable) {}
            val rawReason6312 = tradeWithMint.reason.uppercase()
            // V5.0.8253 — a runner lane's own stop / break / giveback claims no profit (ExitReasonInvariant8253).
            val claimsProfit6312 = ExitReasonInvariant8253.claimsProfit8253(rawReason6312)
            val realisedPnl6312 = if (tradeWithMint.netPnlSol != 0.0) tradeWithMint.netPnlSol else tradeWithMint.pnlSol
            if (claimsProfit6312 && realisedPnl6312 <= 0.0) {
                val originalReason6312 = tradeWithMint.reason
                tradeWithMint = tradeWithMint.copy(
                    reason = "FALLBACK_AFTER_FAILED_PROFIT_EXIT_6312:${originalReason6312.take(60)}"
                )
                try {
                    ForensicLogger.lifecycle(
                        "EXIT_REASON_INVARIANT_FAILED",
                        "originalReason=$originalReason6312 rewritten=FALLBACK_AFTER_FAILED_PROFIT_EXIT_6312 pnlSol=${realisedPnl6312.fmt(6)} mint=${tradeWithMint.mint.take(10)} sym=${ts.symbol}",
                    )
                    PipelineHealthCollector.labelInc("EXIT_REASON_INVARIANT_FAILED")
                    PipelineHealthCollector.labelInc("EXIT_REASON_INVARIANT_ORIGINAL_${originalReason6312.uppercase().replace(Regex("[^A-Z0-9_]"), "_").take(60)}")
                } catch (_: Throwable) {}
            }

            // V5.0.6312 — MINT RE-ENTRY COOLDOWN (§21). On every FINALIZED
            // SELL row (proofStateForJournal4502 == LIVE_FINALIZED), arm a
            // per-mint cooldown sized by the exit severity. Downstream
            // liveBuy() consults MintReEntryCooldown.shouldBlockReEntry()
            // before approving a fresh live buy on this mint. Paper/shadow
            // paths are unaffected.
            if (proofStateForJournal4502.equals("LIVE_FINALIZED", true) && tradeWithMint.mode.equals("live", true)) {
                try {
                    MintReEntryCooldown.onFinalisedClose(
                        mint = tradeWithMint.mint,
                        exitReason = tradeWithMint.reason,
                        pnlPct = tradeWithMint.pnlPct,
                    )
                } catch (_: Throwable) {}
            }
            // V5.0.9197 — a paper full close arms the paper book's cooldown by the same rule (paper trades like live).
            if (proofStateForJournal4502.equals("PAPER_SIMULATED", true) && tradeWithMint.side.equals("SELL", true)) {
                try {
                    MintReEntryCooldown.onFinalisedClose(
                        mint = tradeWithMint.mint,
                        exitReason = tradeWithMint.reason,
                        pnlPct = tradeWithMint.pnlPct,
                        paper = true,
                    )
                } catch (_: Throwable) {}
            }
        }


        // V5.0.3868 — paper→live transfer authority: every legacy/journal/learning
        // consumer must see executable NET edge, not gross displayed paper percent.
        // Canonical rich publish already used netPnlSol for realizedPnlSol, but
        // TradeHistoryStore/LosingPatternMemory/RunTracker30D/SmartSizer consumed
        // tradeWithMint.pnlPct before the rich event. Normalize close rows here at
        // the shared choke point so paper readiness cannot promote scratch edges
        // that live fees/slippage turn red.
        if (tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true)) {
            val isPartialClose = tradeWithMint.side.equals("PARTIAL_SELL", true)
            // V5.0.4112 — PHANTOM_PNL_FIX. The previous fallback to
            // `tradeWithMint.sol` (proceeds) as cost basis caused the
            // +99% recovered-sell win cluster: when both entryCostSol AND
            // position.costSol were 0 (WALLET_RECOVERED orphan), we used the
            // sell PROCEEDS as the "cost", producing pnlPct = (net/proceeds) =
            // ≈100% for every recovered close. We now refuse to use proceeds
            // as basis. Recovered closes with no real cost must surface as
            // pnlPct=0 / pnlSol=0 — they are accounting-unsafe SCRATCHES, not
            // wins. Real partials with no entryCostSol still allow the sol
            // fallback because partial SELL rows store the sold-leg cost in
            // `sol`, which is genuine cost basis, not proceeds.
            val tmU = (ts.position.tradingMode ?: "").uppercase()
            val isRecoveredRow = tmU == "WALLET_RECOVERED" ||
                ts.position.entryPhase == "WALLET_RECOVERED" ||
                tradeWithMint.reason.uppercase().contains("WALLET_RECOVERED") ||
                tradeWithMint.reason.uppercase().contains("DEAD_TOKEN_NO_PRICE")
            val basis = if (isPartialClose) {
                // Partial SELL rows use sol as the sold-leg cost basis; using full
                // position cost would dilute/lie about partial edge.
                tradeWithMint.sol.takeIf { it.isFinite() && it > 0.0 }
                    ?: tradeWithMint.entryCostSol.takeIf { it.isFinite() && it > 0.0 }
                    ?: 0.0
            } else if (isRecoveredRow) {
                // Recovered terminal closes: do not invent a basis. 0 → SCRATCH.
                tradeWithMint.entryCostSol.takeIf { it.isFinite() && it > 0.0 }
                    ?: ts.position.costSol.takeIf { it.isFinite() && it > 0.0 }
                    ?: 0.0
            } else {
                tradeWithMint.entryCostSol.takeIf { it.isFinite() && it > 0.0 }
                    ?: ts.position.costSol.takeIf { it.isFinite() && it > 0.0 }
                    ?: tradeWithMint.sol.takeIf { it.isFinite() && it > 0.0 }
                    ?: 0.0
            }
            val realizedNet = when {
                isRecoveredRow && (basis <= 0.0) -> 0.0     // explicit scratch
                tradeWithMint.netPnlSol.isFinite() && tradeWithMint.netPnlSol != 0.0 -> tradeWithMint.netPnlSol
                tradeWithMint.feeSol.isFinite() && tradeWithMint.feeSol > 0.0 -> tradeWithMint.pnlSol - tradeWithMint.feeSol
                else -> tradeWithMint.pnlSol
            }
            if (isRecoveredRow && basis <= 0.0) {
                // Force the recovered row to scratch end-to-end.
                if (tradeWithMint.pnlPct != 0.0 || tradeWithMint.pnlSol != 0.0) {
                    try { PipelineHealthCollector.labelInc("RECOVERED_PHANTOM_PNL_NORMALIZED") } catch (_: Throwable) {}
                    tradeWithMint = tradeWithMint.copy(pnlPct = 0.0, pnlSol = 0.0, netPnlSol = 0.0)
                }
            } else if (basis > 0.0 && realizedNet.isFinite()) {
                val netPct = (realizedNet / basis) * 100.0
                if (netPct.isFinite() && kotlin.math.abs(netPct - tradeWithMint.pnlPct) > 0.01) {
                    try { PipelineHealthCollector.labelInc("PAPER_LIVE_TRANSFER_NET_PCT_NORMALIZED") } catch (_: Throwable) {}
                    tradeWithMint = tradeWithMint.copy(pnlPct = netPct, pnlSol = realizedNet, netPnlSol = realizedNet)
                }
            }
        }

        // V5.0.4112 — RECOVERED-SCRATCH LEARNING EXCLUSION.
        // Even after we force pnl=0 on recovered rows, downstream tuners
        // (LiveStrategyTuner, LaneExitTuner, PatternAutoTuner, MetaCognition,
        // SessionEdgeAI, KillSwitch, etc.) would still ingest the row and
        // count it toward sample-size + EV-bin denominators, biasing future
        // sizing and exit profiles. The operator audit identified the
        // STANDARD:compounding_runner WR=100% n=25 line as direct evidence
        // that these recovered closes were corrupting the live tuners.
        //
        // For recovered closes we journal the row (audit), but we DO NOT
        // fan it out into learning paths. The row will not appear in
        // strategy expectancy tables, in size×/tp×/sl× tuners, or in the
        // probability-engine EV bins. It is invisible to learning.
        val isRecoveredScratch = (
            (ts.position.tradingMode ?: "").uppercase() == "WALLET_RECOVERED" ||
            ts.position.entryPhase == "WALLET_RECOVERED" ||
            tradeWithMint.reason.uppercase().contains("WALLET_RECOVERED") ||
            tradeWithMint.reason.uppercase().contains("DEAD_TOKEN_NO_PRICE")
        ) && (ts.position.costSol <= 0.0 && tradeWithMint.entryCostSol <= 0.0)
        if (isRecoveredScratch && (tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true))) {
            try { PipelineHealthCollector.labelInc("LEARNING_EXCLUDED_RECOVERED_SCRATCH") } catch (_: Throwable) {}
            try { ForensicLogger.lifecycle(
                "LEARNING_EXCLUDED_RECOVERED_SCRATCH",
                "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=${tradeWithMint.reason} " +
                    "tradingMode=${ts.position.tradingMode} action=skip_learning_fanout",
            ) } catch (_: Throwable) {}
        }

        // V5.9.1100 — canonical execution/outcome idempotency.
        // BUY records register a canonical PositionId. Terminal SELL records
        // must acquire exactly one TradeOutcomeId before any closed-trade
        // journal/learning fanout. Partial sells remain journal-visible but do
        // not count as closed outcomes; orphan/duplicate closes are suppressed
        // from strategy learning/accounting.
        val ledgerAllowsClosedLearning: Boolean = try {
            when {
                tradeWithMint.side.equals("BUY", ignoreCase = true) -> {
                    val ok = TradeOutcomeLedger.recordOpen(ts, tradeWithMint)
                    if (!ok) {
                        ForensicLogger.lifecycle("DUPLICATE_OPEN_SUPPRESSED", "mint=${ts.mint.take(10)} symbol=${ts.symbol} mode=${tradeWithMint.mode} lane=${tradeWithMint.tradingMode}")
                        return
                    }
                    false
                }
                tradeWithMint.side.equals("SELL", ignoreCase = true) || tradeWithMint.side.equals("PARTIAL_SELL", ignoreCase = true) -> {
                    val r = tradeWithMint.reason.lowercase()
                    val partialByReason = r.startsWith("partial") || r.contains("partial_") || r.contains("partialsell") ||
                        r.startsWith("profit_lock") || r.startsWith("capital_recovery") || r.startsWith("wr_recovery") ||
                        r.contains("_partial_") || r.contains("profit_take_partial") || r.contains("scale_out")
                    val partialByQty = try {
                        val price = if (tradeWithMint.price > 0.0) tradeWithMint.price else 1.0
                        val sellQty = tradeWithMint.sol / price
                        val totalQty = ts.position.qtyToken
                        totalQty > 0.0 && sellQty < totalQty * 0.99
                    } catch (_: Throwable) { false }
                    val close = TradeOutcomeLedger.recordClose(ts, tradeWithMint, partial = partialByReason || partialByQty)
                    if (!close.accepted && !close.partial) {
                        ForensicLogger.lifecycle("TRADE_OUTCOME_SUPPRESSED", "mint=${ts.mint.take(10)} symbol=${ts.symbol} outcomeId=${close.outcomeId} reason=${close.reason} orphan=${close.orphan}")
                        return
                    }
                    close.accepted
                }
                else -> false
            }
        } catch (_: Throwable) { tradeWithMint.side.equals("SELL", ignoreCase = true) }

        // V5.0.6310 — QTY_DECIMAL_SKEW LEARNING QUARANTINE.
        // If the SELL row's entryQtyToken (post-wallet-verify, correct
        // decimals) diverges by >10× from the last recorded BUY row for
        // the same mint (pre-wallet-verify, possibly heuristic-inferred),
        // we know the paired BUY leg was journaled at the wrong scale.
        // The row's %PnL is still directionally correct (it's price-ratio-
        // driven, not qty-driven), but sizing / PnLSol accounting for
        // per-lane learning becomes untrustworthy. Quarantine from the
        // learning fanout so the Bayesian brain doesn't ingest fake
        // "10× winners" while the wallet actually took a loss.
        val qtyDecimalSkew6310: Boolean = try {
            if (!tradeWithMint.side.equals("SELL", true) && !tradeWithMint.side.equals("PARTIAL_SELL", true)) false
            else {
                val sellQty = tradeWithMint.entryQtyToken
                val buyQty = TradeHistoryStore.getLatestBuyByMintSnapshot()[tradeWithMint.mint]?.entryQtyToken ?: 0.0
                if (sellQty > 0.0 && buyQty > 0.0) {
                    val ratio = maxOf(sellQty, buyQty) / minOf(sellQty, buyQty)
                    if (ratio > 10.0) {
                        // V5.0.6725 §SKEW_QUARANTINE_RATIO_BREAKDOWN — 6724
                        // dump showed 34 lots quarantined on this counter
                        // without visibility into WHY (which decade of skew).
                        // The three canonical bad shapes are 10x/100x
                        // (single decimal drift), 1000x/10000x (missing
                        // shift by 3-4 decimals — the CryptoAltTrader
                        // stringly-typed decimals path), and 100000x+
                        // (raw lamport vs UI amount confusion). This
                        // ratio-bucketed counter tells the operator which
                        // decade dominates so the next push can target
                        // the actual conversion site.
                        val ratioBucket6725 = when {
                            ratio < 20.0 -> "10X"
                            ratio < 200.0 -> "100X"
                            ratio < 2_000.0 -> "1000X"
                            ratio < 20_000.0 -> "10000X"
                            ratio < 200_000.0 -> "100000X"
                            else -> "GT_100000X"
                        }
                        try {
                            ForensicLogger.lifecycle(
                                "QTY_DECIMAL_SKEW_LEARNING_QUARANTINE_6310",
                                "mint=${tradeWithMint.mint.take(10)} sym=${ts.symbol} side=${tradeWithMint.side} buyQty=${buyQty.fmt(6)} sellQty=${sellQty.fmt(6)} ratio=${ratio.fmt(1)}× bucket=$ratioBucket6725 reason=${tradeWithMint.reason} — decimals mismatch, excluded from learning fanout",
                            )
                            PipelineHealthCollector.labelInc("QTY_DECIMAL_SKEW_LEARNING_QUARANTINE_6310")
                            PipelineHealthCollector.labelInc("QTY_DECIMAL_SKEW_QUARANTINE_BUCKET_6725_$ratioBucket6725")
                        } catch (_: Throwable) {}
                        true
                    } else false
                } else false
            }
        } catch (_: Throwable) { false }

        val accountingTrainable: Boolean = try {
            if (!tradeWithMint.side.equals("SELL", true) && !tradeWithMint.side.equals("PARTIAL_SELL", true)) true
            // V5.0.4112 — recovered scratches are NEVER trainable. They have
            // no real cost basis and represent inventory cleanup, not edge.
            else if (isRecoveredScratch) false
            // V5.0.6882 §DEFERRAL_IS_NOT_A_DISPOSITION — a closure that only
            // happened because MissingMarkExitVeto6835's deferral bound
            // expired was priced off a mark the veto itself judged
            // untrustworthy. The position had to be released (it was holding a
            // POSITION_HARD_CAP slot and its basis in openCost indefinitely),
            // but the -N% it reports is a feed artefact, not edge. This is the
            // exact row 6835 exists to keep out of strategy expectancy,
            // losing-pattern memory, the forward-outcome model and the policy
            // head — so it is journalled for audit and trained on by nothing.
            // V5.0.6895 §A_BASIS_SPLIT_POSITION_IS_NOT_EVIDENCE — if this
            // position ever served a refused cross-basis mark, its entry and
            // its marks were never on the same basis, so its terminal PnL
            // describes arithmetic rather than economics. Journal it for audit;
            // train nothing on it.
            //
            // This is the row that taught the stack QUALITY prints +3170% on a
            // 5/21 record. Excluding it is what lets LaneExpectancyDamper, the
            // tactic switcher, ForwardOutcomeModel and the policy head finally
            // see QUALITY's real -28.75%/trade and rotate away from it — the
            // win-rate fix is in the exclusion, not in any new signal.
            else if (ts.position.crossBasisRefusals6895 > 0L) {
                try {
                    PipelineHealthCollector.labelInc("LEARNING_EXCLUDED_CROSS_BASIS_6895")
                    ForensicLogger.lifecycle(
                        "LEARNING_EXCLUDED_CROSS_BASIS_6895",
                        "mint=${ts.mint.take(10)} symbol=${ts.symbol} " +
                            "refusals=${ts.position.crossBasisRefusals6895} " +
                            "entrySrc=${ts.position.entryPriceSource} pnlPct=${tradeWithMint.pnlPct} " +
                            "action=journal_only_no_learning_fanout",
                    )
                } catch (_: Throwable) {}
                false
            }
            else if (tradeWithMint.reason.contains("MARK_UNTRUSTED_6882")) {
                try {
                    PipelineHealthCollector.labelInc("LEARNING_EXCLUDED_MARK_UNTRUSTED_6882")
                    ForensicLogger.lifecycle(
                        "LEARNING_EXCLUDED_MARK_UNTRUSTED_6882",
                        "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=${tradeWithMint.reason} " +
                            "action=journal_only_no_learning_fanout",
                    )
                } catch (_: Throwable) {}
                false
            }
            // V5.0.6310 — decimal-skew quarantine (belt-and-suspenders on top
            // of the inferUiScaleFromTrade units fix and explicitDecimals plumb).
            else if (qtyDecimalSkew6310) false
            // V5.0.6314 — broadcast-only rows are TELEMETRY, not finality.
            // Never train the Bayesian brain / tactic switcher / lane
            // expectancy from a row that hasn't been on-chain proven.
            else if (tradeWithMint.proofState.equals("LIVE_BROADCAST", true) ||
                     tradeWithMint.proofState.equals("LIVE_SIG_CONFIRMED", true)) {
                try { PipelineHealthCollector.labelInc("LEARNING_ACCOUNTING_QUARANTINE_BROADCAST_6314") } catch (_: Throwable) {}
                false
            }
            else {
                val proceeds = tradeWithMint.sol + (tradeWithMint.netPnlSol.takeIf { it != 0.0 } ?: tradeWithMint.pnlSol)
                tradeWithMint.price > 0.0 && tradeWithMint.sol > 0.0 && proceeds >= -0.0000001
            }
        } catch (_: Throwable) { false }

        if (!accountingTrainable && (tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true))) {
            try {
                ForensicLogger.lifecycle(
                    "INVALID_ACCOUNTING_NOT_TRAINED",
                    "mint=${tradeWithMint.mint.take(10)} side=${tradeWithMint.side} price=${tradeWithMint.price} sol=${tradeWithMint.sol} pnl=${tradeWithMint.pnlSol} reason=${tradeWithMint.reason}",
                )
            } catch (_: Throwable) {}
        }

        val terminalOutcomeQuality4286 = if (tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true)) {
            try { TerminalOutcomeQualityGate.classify(tradeWithMint, ledgerAllowsClosedLearning, accountingTrainable) } catch (_: Throwable) { null }
        } else null
        try { terminalOutcomeQuality4286?.let { TerminalOutcomeQualityGate.report(tradeWithMint, ts.position.tradingMode ?: tradeWithMint.tradingMode, ts.source, it) } } catch (_: Throwable) {}

        // V5.9.1161 — premark all valid sell-like outcomes, including
        // PARTIAL_SELL, before the legacy TradeHistoryStore bridge runs.
        // Otherwise a valid partial would publish once through the legacy
        // bridge and again through the feature-rich Executor publisher.
        try {
            if ((tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true)) && ledgerAllowsClosedLearning) {
                com.lifecyclebot.engine.CanonicalOutcomeBus.markRichPublished("${tradeWithMint.mint}_${tradeWithMint.ts}")
            }
        } catch (_: Throwable) {}

        ts.trades.add(tradeWithMint)
        if (tradeWithMint.side.equals("SELL", true))   // V5.0.9446 — the big-holder watch's shadow grade, paper and live
            try { com.lifecyclebot.engine.truth.BigHolderWatch9445.noteClose9446(tradeWithMint.mint, tradeWithMint.pnlPct) } catch (_: Throwable) {}
        if (tradeWithMint.mode.equals("live", true) && (tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true))) {
            // superseded by V5.0.9465 — noteSell(mint, positionId, ts, sig, entryPriceSnapshot, price) mixed price and SOL-basis returns.
            try { com.lifecyclebot.engine.truth.StopFill9441.noteSell(tradeWithMint) } catch (_: Throwable) {}   // V5.0.9465 — exact sold-slice economics
            try { com.lifecyclebot.engine.truth.BigHolderWatch9445.noteSale(tradeWithMint.mint, tradeWithMint.entryTsMs, tradeWithMint.pnlPct,
                tradeWithMint.side.equals("SELL", true)) } catch (_: Throwable) {}   // V5.0.9445 — coins the opened holder rule passed, graded apart
        }
        // V5.0.6337 — DECIMAL SKEW RETRO-BACKFILL AT SELL WRITE.
        //
        // 6311's wallet-verified backfill only fires on promoteVerifiedLiveBuy,
        // which requires the wallet to sync 15-45s after the BUY confirms. For
        // fast RAPID_CATASTROPHE_STOP sells (see vTKXhk: BUY 02:08:34 → SELL
        // 02:08:56, 22s later) the wallet verify hadn't landed yet, so the BUY
        // row kept its pre-verify heuristic qty and the SELL row shipped with
        // the true wallet qty — giving the operator's QTY_DECIMAL_SKEW_6309
        // audit rows like BUY=8686 vs SELL=43.11 (200× ratio).
        //
        // Retro-fix at SELL time: when we now have both the buy row and the
        // sell qty in front of us, if they disagree by >10× and we hold a
        // wallet-verified decimals, run the same backfill retroactively so the
        // trainer / dashboard / LearningEligibility never see the skewed row.
        try {
            val isSellSide =
                tradeWithMint.side.equals("SELL", true) ||
                tradeWithMint.side.equals("PARTIAL_SELL", true)
            val sellQty = if (isSellSide) {
                if (tradeWithMint.soldQtyToken > 0.0) tradeWithMint.soldQtyToken
                else tradeWithMint.entryQtyToken
            } else 0.0
            if (isSellSide && sellQty > 0.0) {
                val mint = tradeWithMint.mint.ifBlank { ts.mint }
                val walletDecimals = walletDecimalsByMint6311[mint]?.takeIf { it >= 0 }
                    ?: ts.tokenMap.decimals?.takeIf { it >= 0 }
                    ?: -1
                if (walletDecimals >= 0) {
                    // Ask the store what the last BUY qty was for this mint.
                    val lastBuyQty = try {
                        TradeHistoryStore.getLastBuyQtyForMint(mint)
                    } catch (_: Throwable) { -1.0 }
                    if (lastBuyQty > 0.0) {
                        val ratio = maxOf(lastBuyQty, sellQty) / minOf(lastBuyQty, sellQty)
                        if (ratio > 10.0) {
                            val backfilled = TradeHistoryStore.backfillLastBuyEntryQty6311(
                                mint = mint,
                                walletVerifiedQty = sellQty,
                                walletDecimals = walletDecimals,
                            )
                            try {
                                PipelineHealthCollector.labelInc("BUY_QTY_BACKFILL_ON_SELL_WRITE_6337")
                                ForensicLogger.lifecycle(
                                    "BUY_QTY_BACKFILL_ON_SELL_WRITE_6337",
                                    "mint=${mint.take(10)} sym=${ts.symbol} buyQtyStale=${lastBuyQty.fmt(4)} sellQtyTruth=${sellQty.fmt(4)} ratio=${ratio.fmt(1)}× decimals=$walletDecimals backfilledRows=$backfilled reason=fast_sell_before_promote_verify",
                                )
                            } catch (_: Throwable) {}
                        }
                    }
                }
            }
        } catch (_: Throwable) {}
        // V5.0.6673b §PAPER_QTY_HEAL_REVERTED (Fire A rollback).
        //
        // The V5.0.6673 heal path was surgically wrong: (a) it assumed
        // `tradeWithMint.price * qty ≈ sol` as a cost-consistency check
        // for paper rows, but the paper journal uses distinct internal
        // decimal representations for price vs sol so the check
        // frequently passes on numerically-inconsistent rows;
        // (b) `backfillLastBuyEntryQty6311` finds the MOST RECENT BUY
        // for a mint — when a stale/replayed SELL fires against a mint
        // that already has a fresh reopen, the heal rewrites the fresh
        // OPEN position's entryQtyToken + remainingQtyToken to the
        // skewed sell qty, producing "qty INVALID (invariant broken)"
        // rows on the operator's dashboard (USMS/STEP screenshot).
        // Pre-6671 stale-qty positions self-drain as they close;
        // wallet-verified LIVE trades continue to backfill through the
        // proven V5.0.6337 path above. No qty writes on the paper leg.
        TradeHistoryStore.recordTrade(tradeWithMint)
        val rowLearningAdmitted4349 = try {
            val rowSane4349 = com.lifecyclebot.engine.learning.TradeRowSanityCheck.inspect(tradeWithMint) == com.lifecyclebot.engine.learning.TradeRowSanityCheck.QuarantineReason.OK
            val sideU6448 = tradeWithMint.side.uppercase()
            val rewardPure6448 = when (sideU6448) {
                "BUY" -> true
                "PARTIAL_SELL" -> {
                    try { PipelineHealthCollector.labelInc("REWARD_PURITY_PARTIAL_LEARNING_BLOCKED_6448") } catch (_: Throwable) {}
                    false
                }
                "SELL" -> {
                    val pid6448 = try { com.lifecyclebot.engine.truth.ExecutorCanonicalMirror6442.positionIdOf(tradeWithMint.mint.ifBlank { ts.mint }) } catch (_: Throwable) { "" }
                    val accepted6448 = pid6448.isNotBlank() && try { com.lifecyclebot.engine.truth.RewardPurityGate6441.outcomeOf(pid6448) != null } catch (_: Throwable) { false }
                    if (!accepted6448) {
                        try {
                            PipelineHealthCollector.labelInc("REWARD_PURITY_LEARNING_BLOCKED_6448")
                            ForensicLogger.lifecycle("REWARD_PURITY_LEARNING_BLOCKED_6448", "mint=${tradeWithMint.mint.take(10)} side=${tradeWithMint.side} pid=$pid6448 reason=${tradeWithMint.reason.take(80)}")
                        } catch (_: Throwable) {}
                    }
                    accepted6448
                }
                else -> true
            }
            rowSane4349 && rewardPure6448
        } catch (_: Throwable) { true }
        try {
            if (tradeWithMint.side.equals("SELL", true) || tradeWithMint.side.equals("PARTIAL_SELL", true)) {
                val resultMint6078 = tradeWithMint.mint.ifBlank { ts.mint }
                val resultLane6078 = tradeWithMint.tradingMode.ifBlank { resolveExecutionLane(ts, fallback = "STANDARD") }
                val resultStyle6078 = listOf(tradeWithMint.tradingModeEmoji, tradeWithMint.reason)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .ifBlank { "result_style_unknown" }
                val resultPnlPct6078 = tradeWithMint.pnlPct
                val resultPnlSol6078 = tradeWithMint.netPnlSol.takeIf { it != 0.0 } ?: tradeWithMint.pnlSol
                val resultTrainable6078 = accountingTrainable && rowLearningAdmitted4349
                val resultAccepted6078 = ledgerAllowsClosedLearning
                val resultIsPaper6078 = isPaperRow7884(tradeWithMint.mode, ts)
                // V5.0.6078 — ALL-RESULT OBSERVABILITY FANOUT. Policy heads still
                // train only on accepted/sane rows below, but LLM/SSI/meta-cog context
                // must see every sell-like result with accepted/trainable flags so
                // nothing disappears from the intelligence stack.
                GlobalScope.launch(AppDispatchers.sideEffect) {
                    try {
                        com.lifecyclebot.engine.lab.LlmLabEngine.recordExternalOutcome6078(
                            lane = resultLane6078,
                            style = resultStyle6078,
                            pnlPct = resultPnlPct6078,
                            pnlSol = resultPnlSol6078,
                            trainable = resultTrainable6078,
                            accepted = resultAccepted6078,
                            paper = resultIsPaper6078,
                        )
                    } catch (_: Throwable) {}
                    try {
                        if (!resultAccepted6078 || !resultTrainable6078) {
                            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                                "ALL_RESULT_CONTEXT_OBSERVED_6078",
                                "mint=${resultMint6078.take(10)} lane=$resultLane6078 style=${resultStyle6078.take(80)} side=${tradeWithMint.side} pnl=${"%.2f".format(resultPnlPct6078)}% accepted=$resultAccepted6078 trainable=$resultTrainable6078 paper=$resultIsPaper6078",
                            )
                        }
                        com.lifecyclebot.engine.PipelineHealthCollector.labelInc("ALL_RESULT_CONTEXT_OBSERVED_6078")
                    } catch (_: Throwable) {}
                }
                val edgePeak4529 = try { ts.position.peakGainPct } catch (_: Throwable) { tradeWithMint.pnlPct }
                val edgeDraw4529 = try {
                    if (ts.position.entryPrice > 0.0 && ts.position.lowestPrice > 0.0) ((ts.position.lowestPrice - ts.position.entryPrice) / ts.position.entryPrice) * 100.0 else 0.0
                } catch (_: Throwable) { 0.0 }
                MathematicalEdgeEngine.captureTerminal(
                    stage = "recordTrade",
                    lane = tradeWithMint.tradingMode.ifBlank { resolveExecutionLane(ts, fallback = "STANDARD") },
                    source = ts.source.ifBlank { ts.lastPriceSource.ifBlank { "UNKNOWN" } },
                    mint = tradeWithMint.mint.ifBlank { ts.mint },
                    symbol = ts.symbol,
                    side = tradeWithMint.side,
                    reason = tradeWithMint.reason,
                    pnlPct = tradeWithMint.pnlPct,
                    pnlSol = tradeWithMint.pnlSol,
                    sizeSol = tradeWithMint.sol,
                    holdMs = if (tradeWithMint.entryTsMs > 0L) (tradeWithMint.ts - tradeWithMint.entryTsMs).coerceAtLeast(0L) else 0L,
                    peakGainPct = edgePeak4529,
                    maxDrawdownPct = edgeDraw4529,
                    trainable = accountingTrainable && rowLearningAdmitted4349,
                    accepted = ledgerAllowsClosedLearning,
                    score = (tradeWithMint.score.takeIf { it > 0.0 } ?: ts.position.entryScore),
                    regime = try { com.lifecyclebot.engine.RegimeDetector.currentRegime().name } catch (_: Throwable) { "NORMAL" },
                )
            }
        } catch (_: Throwable) {}
        // Canonical terminal delivery owns policy outcomes after all slices are committed.

        try {
            if (tradeWithMint.side.equals("SELL", true) && ledgerAllowsClosedLearning && accountingTrainable && rowLearningAdmitted4349) {
                LivePaperDriftSentinel.onTerminalClose(tradeWithMint)
                ExitCostMicrobrain.recordTerminalExit(
                    trade = tradeWithMint,
                    liquidityUsd = ts.position.entryLiquidityUsd.takeIf { it > 0.0 } ?: ts.lastLiquidityUsd,
                    lane = tradeWithMint.tradingMode.ifBlank { resolveExecutionLane(ts, fallback = "STANDARD") },
                    source = ts.source.ifBlank { ts.lastPriceSource.ifBlank { "UNKNOWN" } },
                )
            }
        } catch (_: Throwable) {}

        // V5.9.994 — ML TRAINING LOOP (Doctrine #4 — mature WR requires the
        // V5.0.7884 — Cortex Phase 0 (Learning F6): SellOptimizationAI was fed the
        // in-hold peak/low as "what holding would have returned", which marked every
        // profitable exit not-optimal and nearly every losing exit optimal. It is now
        // fed by ExitRegret7752.tick with the real price after the exit.

        // Counterfactual exit research consumes terminal path data here. Entry learning consumes canonical finality.
        try {
            if (tradeWithMint.side.equals("SELL", true) && ledgerAllowsClosedLearning && accountingTrainable && rowLearningAdmitted4349) {
                val graphTrade = tradeWithMint
                val graphLane = graphTrade.tradingMode.ifBlank { "STANDARD" }
                val graphEntry = ts.position.entryPrice
                val graphPeak = ts.position.highestPrice
                val graphLow = ts.position.lowestPrice
                val graphPeakPct = try { if (graphEntry > 0.0 && graphPeak > 0.0) ((graphPeak - graphEntry) / graphEntry) * 100.0 else graphTrade.pnlPct } catch (_: Throwable) { graphTrade.pnlPct }
                val graphLossPct = try { if (graphEntry > 0.0 && graphLow > 0.0) ((graphLow - graphEntry) / graphEntry) * 100.0 else minOf(0.0, graphTrade.pnlPct) } catch (_: Throwable) { minOf(0.0, graphTrade.pnlPct) }
                val graphHoldSeconds = if (graphTrade.entryTsMs > 0L) ((graphTrade.ts - graphTrade.entryTsMs) / 1000L).coerceAtLeast(0L) else 0L
                val runnerReplayHint = try { CounterfactualReplayEngine.policyHints(graphLane) } catch (_: Throwable) { "" }
                val graphMint = graphTrade.mint.ifBlank { ts.mint }
                val graphSymbol = ts.symbol
                GlobalScope.launch(AppDispatchers.sideEffect) {
                    try {
                        com.lifecyclebot.engine.CounterfactualReplayEngine.recordTerminalTrade(
                            lane = graphLane,
                            exitReason = graphTrade.reason,
                            realizedPnlPct = graphTrade.pnlPct,
                            peakGainPct = graphPeakPct,
                            maxLossPct = graphLossPct,
                            holdSeconds = graphHoldSeconds,
                        )
                        com.lifecyclebot.engine.RunnerRetentionOptimizer.recordTerminalExit(
                            trade = graphTrade,
                            lane = graphLane,
                            peakGainPct = graphPeakPct,
                            holdSeconds = graphHoldSeconds,
                            replayHint = runnerReplayHint,
                        )
                        com.lifecyclebot.engine.RunnerExitShadowLedger.recordTerminalExit(
                            lane = graphLane,
                            exitReason = graphTrade.reason,
                            realizedPnlPct = graphTrade.pnlPct,
                            peakGainPct = graphPeakPct,
                            holdSeconds = graphHoldSeconds,
                        )
                        val researchReason = graphTrade.reason.uppercase()
                        if (graphTrade.pnlPct < -8.0 || researchReason.contains("RUG") || researchReason.contains("LP") || researchReason.contains("HOLDER")) {
                            com.lifecyclebot.engine.ResearchScout.enqueueBackgroundRequest(
                                mint = graphMint,
                                symbol = graphSymbol,
                                reason = "terminal_exit_research_4242:${graphTrade.reason.take(80)}",
                                sourceTag = "BACKGROUND_RESEARCH_SCOUT_TERMINAL_EXIT_4242",
                            )
                            try { PipelineHealthCollector.labelInc("RESEARCH_SCOUT_TERMINAL_EXIT_QUEUED_4242") } catch (_: Throwable) {}
                        }
                        try {
                            val swept4258 = com.lifecyclebot.engine.ResearchScout.maybeRunPeriodicBackgroundSweep(
                                sourceTag = "BACKGROUND_RESEARCH_SCOUT_PERIODIC_4258",
                            )
                            if (swept4258 > 0) PipelineHealthCollector.labelInc("RESEARCH_SCOUT_PERIODIC_SWEEP_4258")
                        } catch (_: Throwable) {}
                        try {
                            if (com.lifecyclebot.engine.ReflectiveOptimizerGEPA.runBackgroundReflection(
                                    lane = graphLane,
                                    sourceTag = "BACKGROUND_GEPA_TERMINAL_OUTCOME_4244",
                                )
                            ) {
                                PipelineHealthCollector.labelInc("GEPA_TERMINAL_REFLECTION_QUEUED_4244")
                            }
                        } catch (_: Throwable) {}
                        try { PipelineHealthCollector.labelInc("SEMANTIC_COUNTERFACTUAL_OUTCOME_4241") } catch (_: Throwable) {}
                    } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}

        // V5.9.994 — ML TRAINING LOOP (Doctrine #4 — mature WR requires the
        // learners actually learn). Audit (V5.9.962→994 sweep) found
        // OnDeviceMLEngine.predict() was called by FinalDecisionGate on every
        // entry, but OnDeviceMLEngine.recordTrade() / TradeHistoryStore.
        // recordTradeForML had ZERO callers — the on-device ML loop was
        // predicting on stale shipped weights and never training on outcomes.
        // Wire the SELL closeout to feed the ML engine with the exit context.
        // Entry-time fields come from Position snapshots (entryLiquidityUsd);
        // exit-time fields come from current TokenState. Field mapping mirrors
        // FinalDecisionGate.predict() so train+predict feature sets align.
        // Fail-open: any exception is swallowed — never block the sell finalize.
        //
        // V5.9.998 — operator triage: bot loop was dying after ~3 trade rounds
        // because this block (and the KillSwitch block below) ran SYNCHRONOUSLY
        // on the same thread as the bot loop's tick. Each sell finalize blocked
        // 100-500ms for the ML feature build + SQLite write; with 30+ sells/min
        // the cycle time exploded past the heartbeat timeout. Moved to a
        // background IO coroutine — ML still trains on every outcome, but no
        // longer wedges the sell path. Snapshot inputs into immutable locals
        // BEFORE launch so the coroutine has stable values (no race on ts).
        try {
            if ((tradeWithMint.side == "SELL" || tradeWithMint.side == "PARTIAL_SELL") && ledgerAllowsClosedLearning && accountingTrainable && rowLearningAdmitted4349) {
                val tradeSnap     = tradeWithMint
                val recentSnap    = ts.history.takeLast(30).toList()
                val entryWindow   = ts.history.takeLast(60).take(30).toList()
                val isRug = tradeSnap.reason.uppercase().let { r ->
                    r.contains("RUG") || r.contains("ML_RUG") || tradeSnap.pnlPct <= -50.0
                }
                val entryLiq = if (ts.position.entryLiquidityUsd > 0.0)
                    ts.position.entryLiquidityUsd else ts.lastLiquidityUsd
                val exitLiq = ts.lastLiquidityUsd
                val holders = ts.history.lastOrNull()?.holderCount ?: 0
                val rugScore = ts.safety.rugcheckScore.takeIf { it >= 0 } ?: 50
                val mintRev  = ts.safety.mintAuthorityDisabled ?: false
                val freezeRev= ts.safety.freezeAuthorityDisabled ?: false
                val topHold  = ts.safety.topHolderPct.takeIf { it >= 0 } ?: (ts.topHolderPct ?: 0.0)
                val rsiSnap  = ts.meta.rsi
                val emaSnap  = ts.meta.emafanAlignment
                val paperLiveWeight4351 = try {
                    val scoreBand4351 = "S" + ((tradeSnap.score.toInt().coerceIn(0, 100) / 10) * 10).toString().padStart(2, '0')
                    val lane4351 = tradeSnap.tradingMode.ifBlank { ts.position.tradingMode ?: "STANDARD" }
                    val isPaper4351 = isPaperRT()
                    if (!isPaper4351) {
                        com.lifecyclebot.engine.learning.PaperLiveConfidenceWeights.noteLiveSample(lane4351, scoreBand4351)
                    }
                    com.lifecyclebot.engine.learning.PaperLiveConfidenceWeights.weight(lane4351, scoreBand4351, isPaper4351)
                } catch (_: Throwable) { if (isPaperRT()) 0.40 else 1.0 }
                try { PipelineHealthCollector.labelInc("PAPER_LIVE_CONFIDENCE_WEIGHT_4351|${if (isPaperRT()) "paper" else "live"}|${(paperLiveWeight4351 * 100).toInt()}") } catch (_: Throwable) {}
                GlobalScope.launch(AppDispatchers.sideEffect) {
                    try {
                        TradeHistoryStore.recordTradeForML(
                            trade              = tradeSnap,
                            candlesAtEntry     = entryWindow,
                            candlesAtExit      = recentSnap,
                            liquidityAtEntry   = entryLiq,
                            liquidityAtExit    = exitLiq,
                            holdersAtEntry     = holders,
                            holdersAtExit      = holders,
                            rugcheckScore      = rugScore,
                            mintRevoked        = mintRev,
                            freezeRevoked      = freezeRev,
                            topHolderPct       = topHold,
                            rsi                = rsiSnap,
                            emaAlignment       = emaSnap,
                            wasRug             = isRug,
                        )
                    } catch (_: Throwable) { /* fail-open background */ }
                }
            }
        } catch (_: Throwable) {}

        // KillSwitch receives one canonical whole-position close after economic commit.

        // Superseded by V5.0.9311: Copy outcomes use the canonical terminal consumer and immutable entry
        // evidence. Reading ts.position here credited a later wallet and counted partial legs as whole trades.

        // V5.9.69 PatternClassifier hooks — continuous-feature online learner.
        // BUY: stash features. SELL: run one SGD step on the outcome.
        try {
            if (trade.side == "BUY") {
                val patternKey6643 = tradeWithMint.positionId.ifBlank { ts.mint }
                val patternFeatures6643 = PatternClassifier.extract(ts)
                val patternEntry6643 = {
                    PatternClassifier.noteEntry(patternKey6643, patternFeatures6643)
                    try { PipelineHealthCollector.labelInc("PATTERN_ENTRY_DURABLE_DELIVERED_6643") } catch (_: Throwable) {}
                }
                if (tradeWithMint.mode.equals("paper", true)) {
                    val eventId = tradeWithMint.economicEventId
                    if (!com.lifecyclebot.engine.truth.CanonicalEconomicEvent6635.afterCommitted(eventId, patternEntry6643)) {
                        try { PipelineHealthCollector.labelInc("PATTERN_ENTRY_MISSING_ECONOMIC_EVENT_6643") } catch (_: Throwable) {}
                    }
                } else patternEntry6643()
                // V5.9.380 — capture each of the 26 meme layers' votes at
                // entry. On SELL closeout (below, ~line 803) we replay each
                // vote into PerpsLearningBridge so layers diverge in accuracy
                // based on their OWN opinion, not the bot's aggregate WR.
                try {
                    com.lifecyclebot.learning.LayerVoteSampler.captureAllMemeVotes(ts)
                } catch (_: Exception) {}
            } else if (trade.side == "SELL" && ledgerAllowsClosedLearning && accountingTrainable && rowLearningAdmitted4349) {
                // V5.0.3948 — train chart/movement pattern classifier on terminal
                // outcomes only. Partial sells are useful accounting, but they are
                // not the final movement result; consuming the pending entry on the
                // first partial made live learning miss the runner/round-trip label
                // and made the bot feel like it never learned the real move.
                val patternKey6643 = tradeWithMint.positionId.ifBlank { ts.mint }
                val patternExit6643 = {
                    PatternClassifier.noteExit(
                        positionKey = patternKey6643,
                        pnlPct = trade.pnlPct,
                        isLive = trade.mode.equals("live", ignoreCase = true)
                    )
                    try { PipelineHealthCollector.labelInc("PATTERN_OUTCOME_DURABLE_DELIVERED_6643") } catch (_: Throwable) {}
                }
                if (tradeWithMint.mode.equals("paper", true)) {
                    val eventId = tradeWithMint.economicEventId
                    if (!com.lifecyclebot.engine.truth.CanonicalEconomicEvent6635.afterCommitted(eventId, patternExit6643)) {
                        try { PipelineHealthCollector.labelInc("PATTERN_OUTCOME_MISSING_ECONOMIC_EVENT_6643") } catch (_: Throwable) {}
                    }
                } else patternExit6643()
            }
        } catch (_: Exception) {}

        // V5.9.58: reset BotBrain's drought watchdog on every BUY so the
        // watchdog only eases thresholds if the scanner has truly gone
        // V5.9.1062 — onBuyFired() restored to synchronous path.
        // Async execution (1060) caused stalled trading after ~150 trades.
        if (trade.side == "BUY") {
            try { brain?.onBuyFired() } catch (_: Exception) {}
        }

        // ═══════════════════════════════════════════════════════════════════
        // ═══════════════════════════════════════════════════════════════════
        // V5.9.1060 — ASYNC LEARNING FANOUT
        // ToxicMode, MetaCognition, BehaviorAI, Copilot, PersonalityMemory,
        // CorrelationHedge, SessionEdge, LayerVoteStore, RunTracker30D —
        // all are pure learning signals, no return value used by the sell path.
        // Moved to GlobalScope.launch(IO) to eliminate per-trade latency on the
        // bot loop thread. Snapshots captured BEFORE launch so coroutine has
        // stable values and there is no race on ts / trade / position fields.
        // ═══════════════════════════════════════════════════════════════════
        if (((trade.side.equals("SELL", true) || trade.side.equals("PARTIAL_SELL", true)) && ledgerAllowsClosedLearning && accountingTrainable && rowLearningAdmitted4349) || trade.side.equals("BUY", true)) {
            val _fanoutSide       = trade.side
            val _fanoutPnlPct     = trade.pnlPct ?: 0.0
            val _fanoutMint       = ts.mint
            val _fanoutSymbol     = ts.symbol
            val _fanoutReason     = trade.reason.ifBlank { "unknown" }
            val _fanoutSol        = trade.sol
            val _fanoutIsPaper    = isPaperRT()
            val _fanoutEntryTime  = ts.position.entryTime
            val _fanoutTradingMode = (ts.position.tradingMode ?: "").uppercase()
            val _fanoutSource     = ts.source
            val _fanoutPositionId = tradeWithMint.positionId.ifBlank { ledgerPositionId } // V5.0.7807 — same id the journal row carries
            val _fanoutEventTsMs  = trade.ts.takeIf { it > 0L } ?: System.currentTimeMillis()
            val _fanoutBuildTag   = try { com.lifecyclebot.BuildConfig.VERSION_NAME } catch (_: Throwable) { "unknown" }
            val _fanoutEntryPrice = ts.position.entryPrice
            val _fanoutExitPrice  = trade.price
            val _fanoutEntryScore = ts.entryScore
            val _fanoutIsRun      = try { RunTracker30D.isRunActive() } catch (_: Throwable) { false }
            val _fanoutRunScore   = ts.trades.lastOrNull { it.side == "BUY" }?.score?.coerceIn(0.0, 100.0)?.toInt() ?: 50
            val _fanoutConfidence = ts.entryScore.toInt().coerceIn(0, 100)
            GlobalScope.launch(AppDispatchers.sideEffect) {
                try {
                    try {
                        LearningFanoutMuxSentinel.report(
                            mode = if (_fanoutIsPaper) "paper" else "live",
                            lane = _fanoutTradingMode,
                            source = _fanoutSource,
                            positionId = _fanoutPositionId,
                            mint = _fanoutMint,
                            symbol = _fanoutSymbol,
                            eventTsMs = _fanoutEventTsMs,
                            build = _fanoutBuildTag,
                        )
                        LiveWalletGrowthGovernorReport.record(trade, _fanoutIsPaper)
                        val _fanoutIsSellMovement6041 = _fanoutSide.equals("SELL", true) || _fanoutSide.equals("PARTIAL_SELL", true)
                        if (_fanoutIsSellMovement6041) { LiveWalletGrowthGovernorReport.maybeEmit(); OperatorKpiCloseoutReport.emit() }
                        if (_fanoutSide.equals("BUY", true)) SourceFamilyOpportunityScorecard.recordOpened(_fanoutSource)
                        if (_fanoutIsSellMovement6041) { SourceFamilyOpportunityScorecard.recordClosed(_fanoutSource, trade); SourceFamilyOpportunityScorecard.maybeReport() }
                    } catch (_: Throwable) {}
                    // ── ToxicModeCircuitBreaker ───────────────────────────────
                    if (_fanoutSide == "SELL" && _fanoutPnlPct < 0) {
                        try {
                            val mode = _fanoutTradingMode.takeIf { isMeaningfulLaneName(it) } ?: "STANDARD"
                            ToxicModeCircuitBreaker.recordLoss(
                                mode = mode,
                                pnlPct = _fanoutPnlPct,
                                mint = _fanoutMint,
                                symbol = _fanoutSymbol,
                                // event-local mode, not the runtime snapshot
                                isPaper = !trade.mode.equals("live", ignoreCase = true),
                            )
                        } catch (_: Exception) {}
                    }
                    if (_fanoutSide.equals("PARTIAL_SELL", true)) {
                        // V5.0.7784 — a partial leg is not a trade. ToxicMode (2 losses
                        // <= -20% in 1h freezes the mode), TradingCopilot's streak brake
                        // and BehaviorAI's 2-loss de-escalation each counted a stopped
                        // position twice when it sold in two legs, so one stop-out on a
                        // fresh install read as a two-loss streak. The terminal SELL row
                        // records the position once.
                        try { PipelineHealthCollector.labelInc("PARTIAL_LEG_NOT_COUNTED_AS_STREAK_TRADE_7784") } catch (_: Throwable) {}
                        if (_fanoutIsRun) {
                            try {
                                val holdTimeSec = if (_fanoutEntryTime > 0) (System.currentTimeMillis() - _fanoutEntryTime) / 1000 else 0L
                                val mode = _fanoutTradingMode.takeIf { isMeaningfulLaneName(it) } ?: "STANDARD"
                                RunTracker30D.recordTrade(symbol = _fanoutSymbol, mint = _fanoutMint, entryPrice = _fanoutEntryPrice, exitPrice = _fanoutExitPrice, sizeSol = _fanoutSol, pnlPct = _fanoutPnlPct, holdTimeSec = holdTimeSec, mode = mode, score = _fanoutRunScore, confidence = _fanoutConfidence, decision = _fanoutReason.ifBlank { "PARTIAL_SELL" })
                                EmergentGuardrails.recordTradeExecution()
                            } catch (e: Exception) { ErrorLogger.debug("Executor", "RunTracker30D partial record error: ${e.message}") }
                        }
                        try { PipelineHealthCollector.labelInc("PARTIAL_SELL_MOVEMENT_FANOUT_6041") } catch (_: Throwable) {}
                    }
                    if (_fanoutSide == "SELL") {
                        try { CapitalEfficiencyBrain.recordTerminalTrade(trade, _fanoutTradingMode, _fanoutSource) } catch (_: Throwable) {}
                        val holdTimeMs = if (_fanoutEntryTime > 0) System.currentTimeMillis() - _fanoutEntryTime else 0L
                        try {
                            val arbEval4348 = com.lifecyclebot.v3.arb.ArbScannerAI.cachedOpportunity(_fanoutMint, ttlMs = 6L * 60L * 60L * 1000L)
                            if (arbEval4348 != null) {
                                com.lifecyclebot.v3.arb.ArbLearning.recordOutcome(
                                    com.lifecyclebot.v3.arb.ArbOutcome(
                                        mint = _fanoutMint,
                                        symbol = _fanoutSymbol,
                                        arbType = arbEval4348.arbType,
                                        band = arbEval4348.band,
                                        entryScore = arbEval4348.score.coerceIn(0, 100),
                                        entryConfidence = _fanoutConfidence,
                                        holdSeconds = (holdTimeMs / 1000L).toInt().coerceAtLeast(0),
                                        pnlPct = _fanoutPnlPct,
                                        isWin = _fanoutPnlPct >= 0.5,
                                        exitReason = _fanoutReason,
                                        timestampMs = _fanoutEventTsMs,
                                    )
                                )
                                PipelineHealthCollector.labelInc("ARB_LEARNING_TERMINAL_OUTCOME_4348|${arbEval4348.arbType}")
                            }
                        } catch (_: Throwable) {}
                        val _fluidTm = _fanoutTradingMode
                        val isMemeBaseClose = _fluidTm.isBlank() || _fluidTm !in setOf(
                            "SHITCOIN", "SHITCOIN_EXPRESS", "SHITCOINEXPRESS", "EXPRESS", "CYCLIC",
                            "QUALITY", "BLUECHIP", "BLUE_CHIP", "MOONSHOT", "TREASURY", "CASHGEN",
                            "PRESALE_SNIPE", "PROJECT_SNIPER", "MANIPULATED", "DIP_HUNTER",
                            "WHALE_FOLLOW", "COPYTRADE", "WALLET_RECOVERED"
                        )
                        val _behAsset = when (_fluidTm) {
                            "SHITCOIN", "SHITCOIN_EXPRESS", "SHITCOINEXPRESS" -> "SHITCOIN"
                            "EXPRESS"                                         -> "EXPRESS"
                            "CYCLIC"                                          -> "CYCLIC"
                            "QUALITY"                                         -> "QUALITY"
                            "BLUECHIP", "BLUE_CHIP"                           -> "BLUECHIP"
                            "MOONSHOT"                                        -> "MOONSHOT"
                            "TREASURY", "CASHGEN"                             -> "TREASURY"
                            "PRESALE_SNIPE", "PROJECT_SNIPER"                 -> "PRESALE_SNIPE"
                            "MANIPULATED"                                     -> "MANIPULATED"
                            "DIP_HUNTER"                                      -> "DIP_HUNTER"
                            else                                              -> "MEME"
                        }
                        // ── MetaCognitionAI ───────────────────────────────────
                        if (isMemeBaseClose) {
                            try {
                                com.lifecyclebot.v3.scoring.MetaCognitionAI.recordTradeOutcome(
                                    mint = _fanoutMint, symbol = _fanoutSymbol,
                                    pnlPct = _fanoutPnlPct, holdTimeMs = holdTimeMs,
                                    exitReason = _fanoutReason,
                                    positionId8535 = _fanoutPositionId, mode8535 = if (_fanoutIsPaper) "paper" else "live",   // V5.0.8535 §C03
                                )
                            } catch (_: Exception) {}
                        }
                        // ── BehaviorAI ────────────────────────────────────────
                        try {
                            com.lifecyclebot.v3.scoring.BehaviorAI.recordTradeForAsset(
                                pnlPct = _fanoutPnlPct, reason = _fanoutReason,
                                mint = _fanoutMint, isPaperMode = _fanoutIsPaper,
                                assetClass = _behAsset,
                            )
                        } catch (_: Exception) {}
                        // ── TradingCopilot ────────────────────────────────────
                        if (_behAsset == "MEME" && _fanoutReason != "DEAD_TOKEN_NO_PRICE_EXIT") {
                            try {
                                com.lifecyclebot.engine.TradingCopilot.recordTradeForAsset(
                                    pnlPct = _fanoutPnlPct, isPaper = _fanoutIsPaper,
                                    assetClass = "MEME",
                                )
                            } catch (_: Exception) {}
                        }
                        // ── PersonalityMemoryStore ────────────────────────────
                        if (isMemeBaseClose) {
                            try {
                                val activePersona = try {
                                    com.lifecyclebot.AATEApp.appContextOrNull()?.let {
                                        Personalities.getActive(it).id
                                    } ?: "aate"
                                } catch (_: Exception) { "aate" }
                                PersonalityMemoryStore.recordTradeOutcome(
                                    _fanoutPnlPct, 0.0,
                                    if (_fanoutEntryTime > 0) ((System.currentTimeMillis() - _fanoutEntryTime) / 60_000L).toInt() else 0
                                )
                                PersonalityMemoryStore.recorg_v�7o+^����ם
                            mode = pos.tradingMode.ifBlank { "PAPER" },
                            reason = if (pnlP >= 50) "MEGA_WINNER_${pnlP.toInt()}%" else "BIG_WIN_${pnlP.toInt()}%"
                        )
                        ErrorLogger.info("Executor", "📡 BROADCAST TO NETWORK: ${ts.symbol} +${pnlP.toInt()}% → All bots notified!")
                        TradeAlerts.onBigWin(cfg(), ts.symbol, pnl, pnlP, isPaper = true)
                    } catch (e: Exception) {
                        ErrorLogger.debug("Executor", "Broadcast error: ${e.message}")
                    }
                }
            }
        } else {
            onLog("📊 ${ts.symbol}: Scratch trade (${pnlP.toInt()}%) - skipped for learning", ts.mint)
        }
        
        if (shouldLearnAsWin || shouldLearnAsLoss) {
            brain?.learnThreshold(
                shouldLearnAsWin, ts.safety.rugcheckScore, ts.meta.pressScore, ts.safety.topHolderPct, ts.lastLiquidityUsd, pnlP,
                closeId8418 = cid8418(ts, pos),  // V5.0.8418 — a paper close: never moves thresholds a live runtime reads
            )
        }

        val dbIsWin = when {
            isScratchTrade -> null
            pnlP > 5.0 -> true
            else -> false
        }
        
        val _exitTs1 = tradeSnap.ts  // V5.0.9465: actual close clock, frozen before delayed learning.
        tradeDb?.insertTrade(TradeRecord(
            tsEntry=sanitizeEntryTs(paperEntry9465.entryTime, _exitTs1), tsExit=_exitTs1,
            symbol=ts.symbol, mint=ts.mint,
            mode=if(paperEntry9465.entryPhase.contains("pump")) "LAUNCH" else "RANGE",
            entryPrice=paperEntry9465.entryPrice, entryScore=paperEntry9465.entryScore,
            entryPhase=paperEntry9465.entryPhase, emaFan=ts.meta.emafanAlignment,
            volScore=ts.meta.volScore, pressScore=ts.meta.pressScore, momScore=ts.meta.momScore,
            holderCount=ts.history.lastOrNull()?.holderCount?:0,
            holderGrowth=ts.holderGrowthRate, liquidityUsd=ts.lastLiquidityUsd, mcapUsd=ts.lastMcap,
            exitPrice=price, exitPhase=ts.phase, exitReason=reason,
            heldMins=sanitizeHeldMins(paperEntry9465.entryTime, _exitTs1),
            topUpCount=paperEntry9465.topUpCount, partialSold=paperEntry9465.partialSoldPct,
            solIn=terminalRemainingCost6492, solOut=value, pnlSol=pnl, pnlPct=pnlP,
            isWin=dbIsWin,
            isScratch=isScratchTrade,
        ))
        
        try {
            // ALE is written once by the canonical outcome subscriber using the frozen entry witness.
            
            if (shouldLearnAsWin || shouldLearnAsLoss) {
                // Frozen entry witnesses only: watchlist residence and exit liquidity are not token-entry features.
                val scannerEntry8527 = pos.entryPolicySnapshot
                val tokenAgeHours = policyField6568(scannerEntry8527, "entryAgeHours8527").toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN
                ScannerLearning.recordTrade(
                    source = policyField6568(scannerEntry8527, "scanner"),
                    liqUsd = policyField6568(scannerEntry8527, "liq").toDoubleOrNull()
                        ?.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN,
                    ageHours = tokenAgeHours,
                    isWin = shouldLearnAsWin
                )
                // V5.0.4097 — ScannerSourceBrain (parallel AGI head)
                try {
                    // V5.0.6856 — pass the raw provenance. `.ifEmpty { "UNKNOWN" }`
                    // turned a missing source into a literal source NAMED "UNKNOWN",
                    // founding a scanner cohort out of rows whose origin was lost.
                    // ScannerSourceBrain now counts and drops a blank instead.
                    ScannerSourceBrain.recordOutcome(
                        source = ts.source,
                        pnlPct = pnlP
                    )
                } catch (_: Throwable) { }
                // (Paper closes intentionally do NOT feed LiveSizingProfile.
                //  Daily ramp is fed from LIVE closes only — see LIVE close path.)
                // Superseded by V5.0.9465: ModeLearning.recordTrade read the cleared projection and final slice.
                // ModeLearning9465 now receives the exact WHOLE-position terminal via the existing durable bus.
                // No direct slice writer and no loss-triggered ModeLearning.selfHealingCheckForMode here.
            } else {
                ErrorLogger.debug("ScannerLearning", "Skipped scratch trade for ${ts.symbol} (pnl=${pnlP.toInt()}%)")
            }
        } catch (e: Exception) {
            ErrorLogger.debug("AdaptiveLearning", "Feature capture error: ${e.message}")
        }
        
        try {
            val holdMins = ((tradeSnap.ts - paperEntry9465.entryTime) / 60_000.0).toInt()
            val hourOfDay = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val dayOfWeek = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK)
            
            val volatilityLevel = when {
                paperEntry9465.highestPrice > 0 && paperEntry9465.entryPrice > 0 -> {
                    val swing = ((paperEntry9465.highestPrice - paperEntry9465.lowestPrice) / paperEntry9465.entryPrice * 100)
                    when {
                        swing > 50 -> "HIGH"
                        swing > 20 -> "MEDIUM"
                        else -> "LOW"
                    }
                }
                else -> "MEDIUM"
            }
            
            val volumeSignal = when {
                ts.meta.volScore > 80 -> "SURGE"
                ts.meta.volScore > 60 -> "INCREASING"
                ts.meta.volScore > 40 -> "NORMAL"
                ts.meta.volScore > 20 -> "DECREASING"
                else -> "LOW"
            }
            
            val marketSentiment = when {
                ts.meta.emafanAlignment.contains("BULL") -> "BULL"
                ts.meta.emafanAlignment.contains("BEAR") -> "BEAR"
                else -> "NEUTRAL"
            }
            
            BehaviorLearning.recordTrade(
                entryScore = paperEntry9465.entryScore.toInt(),
                entryPhase = paperEntry9465.entryPhase,
                setupQuality = when {
                    paperEntry9465.entryScore >= 90 -> "A+"
                    paperEntry9465.entryScore >= 80 -> "A"
                    paperEntry9465.entryScore >= 70 -> "B"
                    else -> "C"
                },
                tradingMode = paperEntry9465.tradingMode.ifEmpty { "SMART_SNIPER" },
                marketSentiment = marketSentiment,
                volatilityLevel = volatilityLevel,
                volumeSignal = volumeSignal,
                liquidityUsd = ts.lastLiquidityUsd,
                mcapUsd = ts.lastMcap,
                holderTopPct = ts.safety.topHolderPct,
                rugcheckScore = ts.safety.rugcheckScore,
                hourOfDay = hourOfDay,
                dayOfWeek = dayOfWeek,
                holdTimeMinutes = holdMins,
                pnlPct = pnlP,
            )
            
            if (com.lifecyclebot.collective.CollectiveLearning.isEnabled()) {
                ErrorLogger.info("Executor", "🌐 [COLLECTIVE] SELL: isEnabled=true, launching upload for ${ts.symbol}")
                GlobalScope.launch(AppDispatchers.sideEffect) {
                    try {
                        ErrorLogger.info("Executor", "🌐 [COLLECTIVE] SELL coroutine STARTED for ${ts.symbol}")
                        val liquidityBucket = when {
                            ts.lastLiquidityUsd < 5_000 -> "MICRO"
                            ts.lastLiquidityUsd < 25_000 -> "SMALL"
                            ts.lastLiquidityUsd < 100_000 -> "MID"
                            else -> "LARGE"
                        }
                        
                        ErrorLogger.info("Executor", "🌐 [COLLECTIVE] Calling uploadPatternOutcome for ${ts.symbol}...")
                        com.lifecyclebot.collective.CollectiveLearning.uploadPatternOutcome(
                            patternType = "${paperEntry9465.entryPhase}_${paperEntry9465.tradingMode.ifEmpty { "STANDARD" }}",
                            discoverySource = ts.source.ifEmpty { "UNKNOWN" },
                            liquidityBucket = liquidityBucket,
                            emaTrend = marketSentiment,
                            isWin = shouldLearnAsWin,
                            pnlPct = pnlP,
                            holdMins = holdMins.toDouble()
                        )
                        ErrorLogger.info("Executor", "🌐 [COLLECTIVE] uploadPatternOutcome DONE for ${ts.symbol}")
                        
                        ErrorLogger.info("Executor", "🌐 [COLLECTIVE] Calling uploadTrade SELL for ${ts.symbol}...")
                        com.lifecyclebot.collective.CollectiveLearning.uploadTrade(
                            side = "SELL",
                            symbol = ts.symbol,
                            mint = ts.mint,
                            mode = paperEntry9465.tradingMode.ifEmpty { "STANDARD" },
                            source = ts.source.ifEmpty { "UNKNOWN" },
                            liquidityUsd = ts.lastLiquidityUsd,
                            marketSentiment = marketSentiment,
                            entryScore = paperEntry9465.entryScore.toInt(),
                            confidence = 50,
                            pnlPct = pnlP,
                            holdMins = holdMins.toDouble(),
                            isWin = shouldLearnAsWin,
                            paperMode = isPaperRT()
                        )
                        ErrorLogger.info("Executor", "🌐 [COLLECTIVE] uploadTrade SELL DONE for ${ts.symbol}")
                        
                        CollectiveAnalytics.recordPatternUpload()
                        
                        ErrorLogger.debug("CollectiveLearning", 
                            "📤 Uploaded: ${ts.symbol} | ${if(shouldLearnAsWin) "WIN" else "LOSS"} | ${pnlP.toInt()}%")
                    } catch (e: Exception) {
                        ErrorLogger.error("CollectiveLearning", "Upload error for ${ts.symbol}: ${e.message}", e)
                    }
                }
            } else {
                ErrorLogger.warn("Executor", "🌐 [COLLECTIVE] SELL: isEnabled=false, skipping upload for ${ts.symbol}")
            }
        } catch (e: Exception) {
            ErrorLogger.debug("BehaviorLearning", "recordTrade error: ${e.message}")
        }
        
        val classification = when {
            isScratchTrade -> "SCRATCH"
            shouldLearnAsWin -> "WIN"
            shouldLearnAsLoss -> "LOSS"
            else -> "UNKNOWN"
        }
        
        tradeId.closed(price, pnlP, pnl, reason)
        tradeId.classified(classification, if (isScratchTrade) null else shouldLearnAsWin)
        // Superseded by V5.0.9465: cleared cost 0 never released the remaining deployed exposure.
        WalletPositionLock.recordClose("Meme", terminalRemainingCost6492)
        
        // V5.9.9: Sentient personality reacts
        try {
            if (shouldLearnAsWin) SentientPersonality.onTradeWin(tradeId.symbol, pnlP, paperEntry9465.tradingMode, (tradeSnap.ts - paperEntry9465.entryTime) / 1000)
            else if (shouldLearnAsLoss) SentientPersonality.onTradeLoss(tradeId.symbol, pnlP, paperEntry9465.tradingMode, reason)
        } catch (_: Exception) {}
        
        TradeLifecycle.closed(tradeId.mint, price, pnlP, reason)
        TradeLifecycle.classified(tradeId.mint, classification, if (isScratchTrade) null else shouldLearnAsWin)
        TradeLifecycle.clearProposalTracking(tradeId.mint)
        }
        fun paperSellLearningTailB8395() {

        // V4 lesson is emitted once by the canonical finalized-trade subscriber (8491).
        
        if (reason.lowercase().contains("distribution")) {
            FinalDecisionGate.recordDistributionExit(tradeId.mint)
            onLog("🚫 Distribution cooldown: ${ts.symbol} blocked for 20-60s", tradeId.mint)
        }
        
        val reasonLower = reason.lowercase()
        when {
            reasonLower.contains("collapse") || reasonLower.contains("liq_drain") -> {
                ReentryGuard.onLiquidityCollapse(tradeId.mint)
                onLog("🔒 REENTRY BLOCKED: ${ts.symbol} - liquidity collapse (5min)", tradeId.mint)
            }
            reasonLower.contains("distribution") || reasonLower.contains("whale_dump") || reasonLower.contains("dev_dump") -> {
                ReentryGuard.onDistributionDetected(tradeId.mint)
                onLog("🔒 REENTRY BLOCKED: ${ts.symbol} - distribution pattern (3min)", tradeId.mint)
            }
            reasonLower.contains("stop_loss") -> {
                ReentryGuard.onStopLossHit(tradeId.mint, pnlP)
                onLog("🔒 REENTRY BLOCKED: ${ts.symbol} - stop loss hit (2min)", tradeId.mint)
            }
            // V5.9.1329 — RE-ENTRY LEAK FIX (live snapshot 5.0.3297). The v8 exit family
            // labels severe losses as "v8_catastrophic_loss" / "v8_severe_loss", which
            // matched NONE of the cases above — so a catastrophic loss armed NO lockout and
            // the bot instantly re-bought the same dead mint (996jC6/AVmhjr/HTHXV5 each
            // re-entered within 7-17s and died again). These ARE stop-loss-class exits; arm
            // the same lockout so we stop paying repeated tuition on a corpse.
            reasonLower.contains("catastrophic") || reasonLower.contains("severe") -> {
                ReentryGuard.onStopLossHit(tradeId.mint, pnlP)
                onLog("🔒 REENTRY BLOCKED: ${ts.symbol} - catastrophic/severe loss (2min)", tradeId.mint)
            }
        }
        
        // V5.9.307: Only meaningful losses trigger ReentryGuard. Scratch trades
        // (-1%..0%) are noise and shouldn't lock out future re-entries.
        if (pnlP <= -1.0) {
            ReentryGuard.onTradeLoss(tradeId.mint, pnlP)
        }
        
        EdgeLearning.learnFromOutcome(
            mint = tradeId.mint,
            exitPrice = price,
            pnlPercent = pnlP,
            wasExecuted = true,
        )
        
        // V5.9.390 — everything below is meme-brain-specific (Whale /
        // Regime / Momentum / Narrative / TimeOpt / CrossTalk / HoldTime /
        // LiquidityDepth / EntryIntelligence / ExitIntelligence all
        // calibrated on meme-base outcomes). Sub-trader closes must NOT
        // pollute them. Computed once up-front, gated below.
        // Superseded by V5.0.9465: cleared STANDARD passed every specialist through the meme-base-only gate.
        val _psTm = paperEntry9465.tradingMode.uppercase()
        val _psIsMemeBase = _psTm.isBlank() || _psTm !in setOf(
            "SHITCOIN", "SHITCOIN_EXPRESS", "SHITCOINEXPRESS", "EXPRESS", "CYCLIC",
            "QUALITY", "BLUECHIP", "BLUE_CHIP",
            "MOONSHOT", "TREASURY", "CASHGEN", "PRESALE_SNIPE", "PROJECT_SNIPER",
            "MANIPULATED", "DIP_HUNTER", "WHALE_FOLLOW", "COPYTRADE", "WALLET_RECOVERED"
        )
        if (_psIsMemeBase) {
        EntryIntelligence.learnFromOutcome(tradeId.mint, pnlP, holdMinutes.toInt())
        
        ExitIntelligence.learnFromExit(tradeId.mint, reason, pnlP, holdMinutes.toInt())
        ExitIntelligence.resetPosition(tradeId.mint)
        
        try {
            val wasSignalCorrect = when {
                pnlP > 5.0 -> true
                pnlP < -5.0 -> false
                else -> null
            }
            if (wasSignalCorrect != null) {
                WhaleTrackerAI.recordSignalOutcome(tradeId.mint, wasSignalCorrect, pnlP)
            }
        } catch (_: Exception) {}
        
        // V5.9.1056 — MarketRegimeAI.recordTradeOutcome also called by
        // EducationSubLayerAI.recordTradeOutcomeAcrossAllLayers below.
        // Removed direct call to prevent 2× recording per paper close.
        
        // V5.9.1056 — MomentumPredictorAI, NarrativeDetectorAI, TimeOptimizationAI:
        // all called by EducationSubLayerAI.recordTradeOutcomeAcrossAllLayers below.
        // Removed direct calls — were double-counting every paper close.
        
        try {
            TimeModeScheduler.recordTradeOutcome(
                mode = paperEntry9465.tradingMode.ifEmpty { "SMART_SNIPER" },
                pnlPct = pnlP
            )
        } catch (_: Exception) {}
        
        try {
        } catch (_: Exception) {}
        
        try {
            // V5.9.1056 — LiquidityDepthAI.recordOutcome also in ESL below — removed.
            // clearEntryLiquidity is housekeeping-only, still needed here.
            LiquidityDepthAI.clearEntryLiquidity(ts.mint)
        } catch (_: Exception) {}
        
        // The canonical terminal bus owns cross-talk credit after all legs settle.
        } // end _psIsMemeBase gate (V5.9.390)
        
        // V5.9.1056 — HoldTimeOptimizerAI.recordOutcome also in ESL below.
        // Removed direct call — was double-counting every paper close.
        
        // V5.9.1056 — TokenWinMemory.recordTradeOutcome also in ESL below.
        // Removed direct call — was double-counting every paper close.
        
        try {
            val marketSentiment = ts.meta.emafanAlignment.let { ema ->
                when {
                    ema.contains("BULL") -> "BULL"
                    ema.contains("BEAR") -> "BEAR"
                    else -> "NEUTRAL"
                }
            }
            
            com.lifecyclebot.v3.V3EngineManager.recordOutcome(
                mint = tradeId.mint,
                symbol = ts.symbol,
                pnlPct = pnlP,
                holdTimeMinutes = holdMinutes.toInt(),
                exitReason = reason,
                entryPhase = paperEntry9465.entryPhase.ifEmpty { "UNKNOWN" },
                tradingMode = paperEntry9465.tradingMode.ifEmpty { "STANDARD" },
                discoverySource = ts.source.ifEmpty { "UNKNOWN" },
                liquidityUsd = ts.lastLiquidityUsd,
                emaTrend = marketSentiment
            )
            com.lifecyclebot.v3.V3EngineManager.onPositionClosed(tradeId.mint)
            // V5.9.137 — mirror the close to SellOptimizationAI so its
            // activePositions map can't rot with stale peak / chunksSold
            // between exits. Previously close was only called inside one
            // branch in BotService (HIGH/CRITICAL urgency), so any exit
            // via stop-loss, trailing, signal flip, manual, TP/SL, etc.
            // left the map dirty and broke re-entries on the same mint.
            try {
                com.lifecyclebot.v3.scoring.SellOptimizationAI.closePosition(tradeId.mint, pnlP)
            } catch (_: Exception) {}
        } catch (_: Exception) {}
        
        try {
            QuantMetrics.recordTrade(
                symbol = ts.symbol,
                mint = ts.mint,
                pnlSol = pnl,
                pnlPct = pnlP,
                holdTimeMinutes = holdTimeMins,
                entryPhase = paperEntry9465.entryPhase,
                quality = tradeClassification,
            )
            
            PortfolioAnalytics.removePosition(ts.mint)
            
        } catch (e: Exception) {
            ErrorLogger.debug("QuantMetrics", "Recording error: ${e.message}")
        }
        
        try {
            val holdTimeMs = tradeSnap.ts - paperEntry9465.entryTime
            val isWin = pnlP >= 1.0  // V5.9.185: unified 1% floor
            val modeStr = paperEntry9465.tradingMode
            
            val extMode = try {
                UnifiedModeOrchestrator.ExtendedMode.valueOf(modeStr)
            } catch (e: Exception) {
                UnifiedModeOrchestrator.ExtendedMode.STANDARD
            }
            
            UnifiedModeOrchestrator.recordTrade(
                mode = extMode,
                isWin = isWin,
                pnlPct = pnlP,
                holdTimeMs = holdTimeMs,
            )
            
            val outcomeStr = if (isWin) "WIN" else if (pnlP < -2.0) "LOSS" else "SCRATCH"
            SuperBrainEnhancements.updateInsightOutcome(ts.mint, outcomeStr, pnlP)
        } catch (e: Exception) {
            ErrorLogger.debug("ModeOrchestrator", "Recording error: ${e.message}")
        }
        
        try {
            val treasuryExitSignal = when {
                reason.lowercase().contains("profit") || reason.lowercase().contains("target") -> 
                    com.lifecyclebot.v3.scoring.CashGenerationAI.ExitSignal.TAKE_PROFIT
                reason.lowercase().contains("stop") || reason.lowercase().contains("loss") -> 
                    com.lifecyclebot.v3.scoring.CashGenerationAI.ExitSignal.STOP_LOSS
                reason.lowercase().contains("trail") -> 
                    com.lifecyclebot.v3.scoring.CashGenerationAI.ExitSignal.TRAILING_STOP
                reason.lowercase().contains("time") || reason.lowercase().contains("hold") -> 
                    com.lifecyclebot.v3.scoring.CashGenerationAI.ExitSignal.TIME_EXIT
                else -> com.lifecyclebot.v3.scoring.CashGenerationAI.ExitSignal.HOLD
            }
            com.lifecyclebot.v3.scoring.CashGenerationAI.closePosition(tradeId.mint, price, treasuryExitSignal, isPaper = true)
        } catch (_: Exception) {}
        
        try {
            val blueChipExitSignal = when {
                reason.lowercase().contains("profit") || reason.lowercase().contains("target") -> 
                    com.lifecyclebot.v3.scoring.BlueChipTraderAI.ExitSignal.TAKE_PROFIT
                reason.lowercase().contains("stop") || reason.lowercase().contains("loss") -> 
                    com.lifecyclebot.v3.scoring.BlueChipTraderAI.ExitSignal.STOP_LOSS
                reason.lowercase().contains("trail") -> 
                    com.lifecyclebot.v3.scoring.BlueChipTraderAI.ExitSignal.TRAILING_STOP
                reason.lowercase().contains("time") || reason.lowercase().contains("hold") -> 
                    com.lifecyclebot.v3.scoring.BlueChipTraderAI.ExitSignal.TIME_EXIT
                else -> com.lifecyclebot.v3.scoring.BlueChipTraderAI.ExitSignal.HOLD
            }
            com.lifecyclebot.v3.scoring.BlueChipTraderAI.closePosition(tradeId.mint, price, blueChipExitSignal, isPaper = true)
        } catch (_: Exception) {}

        // V5.9.963 — UNIVERSAL SUB-TRADER CLOSE (paperSell reason-keyword path).
        // Same fix as the win/loss block above. Without this, an exit via
        // STRICT_SL_-10, RAPID_HARD_FLOOR_STOP, TIME_EXIT etc. leaves
        // Moonshot/Quality/Manipulated/DipHunter/ProjectSniper/ShitCoinExpress
        // private positions live -> sub-trader sweep zombies.
        val r6 = reason.lowercase()
        val isProfit6 = r6.contains("profit") || r6.contains("target") || r6.contains("take_profit")
        try {
            val mEx = if (isProfit6) com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.TAKE_PROFIT
                      else com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.STOP_LOSS
            com.lifecyclebot.v3.scoring.MoonshotTraderAI.closePosition(tradeId.mint, price, mEx, isPaper = true)
        } catch (_: Exception) {}
        try {
            val qEx = if (isProfit6) com.lifecyclebot.v3.scoring.QualityTraderAI.ExitSignal.TAKE_PROFIT
                      else com.lifecyclebot.v3.scoring.QualityTraderAI.ExitSignal.STOP_LOSS
            com.lifecyclebot.v3.scoring.QualityTraderAI.closePosition(tradeId.mint, price, qEx, isPaper = true)
        } catch (_: Exception) {}
        try {
            val manEx = if (isProfit6) com.lifecyclebot.v3.scoring.ManipulatedTraderAI.ManipExitSignal.TAKE_PROFIT
                        else com.lifecyclebot.v3.scoring.ManipulatedTraderAI.ManipExitSignal.STOP_LOSS
            com.lifecyclebot.v3.scoring.ManipulatedTraderAI.closePosition(tradeId.mint, price, manEx, isPaper = true)
        } catch (_: Exception) {}
        if (pos.tradingMode == "EXPRESS" || pos.tradingMode == "PROJECT_SNIPER" || pos.tradingMode == "DIP_HUNTER") {
            val closed = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(terminalPid6455)
            val receipt = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.fromApplied8527(
                true, canonicalTerminalPosition6492, closed, "paper-close:$terminalPid6455")
            if (receipt?.terminal == true) com.lifecyclebot.engine.truth.NativeTerminalClose8527.closeReceiptOwner(receipt, price)
        }

        // Position already cleared before heavy learning fanout (V5.9.1133).
        ts.lastExitTs       = System.currentTimeMillis()
        ts.lastExitPrice    = price
        ts.lastExitPnlPct   = pnlP
        ts.lastExitWasWin   = pnlP >= 1.0  // V5.9.185
        // V5.9.256: Mark closed in persistent wallet memory
        try { WalletTokenMemory.recordExit(ts.mint, ts.symbol, price, pnlP, reason) } catch (_: Exception) {}
        // V5.0.7948 — paperSell: tag the reason PAPER so a paper exit can never mark the
        // LIVE wallet row for the same mint unheld (it dropped a canonical LIVE position
        // out of the host wallet projection: 5 canonical vs 4 host).
        try { HostWalletTokenTracker.recordSellConfirmed(ts.mint, ts.symbol, price, pnlP, com.lifecyclebot.engine.truth.AccountingIntegrity7948.paperTrackerReason7948(reason)) } catch (_: Exception) {}
        
        try {
            PositionPersistence.savePosition(ts)
        } catch (e: Exception) {
            ErrorLogger.debug("Executor", "Position persistence removal error: ${e.message}")
        }

        if (!isScratchTrade) {
            ShadowLearningEngine.onLiveTradeExit(
                mint = tradeId.mint,
                exitPrice = price,
                exitReason = reason,
                livePnlSol = pnl,
                isWin = pnlP >= 1.0  // V5.9.185: unified 1% floor,
            )
        }
        
        try {
            val setupQualityStr = when (tradeClassification) {
                "RUNNER" -> "EXCELLENT"
                "BIG_WIN" -> "EXCELLENT"
                "WIN" -> "GOOD"
                "SCRATCH" -> "NEUTRAL"
                "LOSS" -> "POOR"
                "BAD" -> "BAD"
                else -> "NEUTRAL"
            }
            
            val currentHolderCount = ts.history.lastOrNull()?.holderCount ?: 0
            val currentVolume = ts.history.lastOrNull()?.vol ?: 0.0
            // V5.9.127: guard against unset entryTime (raw epoch leak → 56-year hold)
            // V5.0.6664 — 1133 intentionally clears ts.position before this
            // offloaded learning work.  Read the immutable pre-close snapshot;
            // otherwise every specialist terminal is silently learned as
            // STANDARD/MEME with zero entry economics.
            val entryTimeSafeEdu = if (pos.entryTime > 1_000_000_000_000L)
                pos.entryTime else System.currentTimeMillis()
            val holdTimeDouble = (System.currentTimeMillis() - entryTimeSafeEdu) / 60000.0
            val approxTokenAgeMinutes = holdTimeDouble + 5.0
            val peakPnl = if (pos.entryPrice > 0 && pos.highestPrice > 0) {
                ((pos.highestPrice - pos.entryPrice) / pos.entryPrice) * 100.0
            } else pnlP
            
            val durableEventId6643 = tradeSnap.economicEventId
            val outcomeData = com.lifecyclebot.v3.scoring.EducationSubLayerAI.TradeOutcomeData(
                mint = tradeId.mint,
                symbol = ts.symbol,
                tokenName = ts.name,
                pnlPct = pnlP,
                holdTimeMinutes = holdTimeDouble,
                entryTimeMs = entryTimeSafeEdu,
                exitReason = reason,
                entryPhase = pos.entryPhase.ifEmpty { "UNKNOWN" },
                tradingMode = pos.tradingMode.ifEmpty { "STANDARD" },
                discoverySource = ts.source.ifEmpty { "UNKNOWN" },
                setupQuality = setupQualityStr,
                entryMcapUsd = pos.entryMcap.takeIf { it > 0 } ?: (pos.entryLiquidityUsd * 2),
                exitMcapUsd = ts.lastMcap,
                tokenAgeMinutes = approxTokenAgeMinutes,
                buyRatioPct = ts.history.lastOrNull()?.buyRatio?.times(100) ?: 50.0,
                volumeUsd = currentVolume,
                liquidityUsd = ts.lastLiquidityUsd,
                holderCount = currentHolderCount,
                topHolderPct = ts.topHolderPct ?: ts.safety.topHolderPct.takeIf { it >= 0.0 } ?: if (pos.isPaperPosition) 0.0 else 50.0,
                holderGrowthRate = ts.holderGrowthRate,
                devWalletPct = 0.0,
                bondingCurveProgress = 0.0,
                rugcheckScore = ts.safety.rugcheckScore.toDouble().coerceAtLeast(0.0),
                emaFanState = ts.meta.emafanAlignment.ifEmpty { "UNKNOWN" },
                entryScore = pos.entryScore,
                priceFromAth = 0.0,
                maxGainPct = peakPnl,
                maxDrawdownPct = pos.lowestPrice.let { low ->
                    if (low > 0 && pos.entryPrice > 0) {
                        ((low - pos.entryPrice) / pos.entryPrice) * 100.0
                    } else 0.0
                },
                timeToPeakMins = holdTimeDouble * 0.5,
                // V5.9.320: derive traderSource from actual trading mode, not hardcoded
                traderSource = com.lifecyclebot.v3.scoring.EducationSubLayerAI.memeOutcomeOwner(pos.tradingMode),
                lossReason = if (pnlP < -2.0) reason else "",
                entryCostSol = pos.costSol,
                pnlSol = pnl,
                executionMode = if (pos.isPaperPosition) "paper" else "live",
                positionId8491 = pos.positionId,
                proofState = "canonical_finalized",
                economicEventId = durableEventId6643,
            )

            val queued6643 = com.lifecyclebot.engine.truth.CanonicalEconomicEvent6635.afterCommitted(durableEventId6643) {
                com.lifecyclebot.v3.scoring.EducationSubLayerAI.recordTradeOutcomeAcrossAllLayers(outcomeData)
                // AutonomousMetaPolicy is credited once from the canonical
                // FinalizedTradeBus with its immutable lane and mode. This
                // legacy fanout has neither and could consume the wrong stamp.
                try { PipelineHealthCollector.labelInc("POLICY_HEAD_DIRECT_FANOUT_SUPPRESSED_4542") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.SignalQualityTracker.recordOutcome(ts.mint, pnlP) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.LayerBrain.recordOutcomeAll(ts.mint, pnlP) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.StrategyHypothesisEngine.recordOutcome(ts.mint, pnlP) } catch (_: Throwable) {}
                try { PipelineHealthCollector.labelInc("INTELLIGENCE_DURABLE_SETTLEMENT_DELIVERED_6643") } catch (_: Throwable) {}
                ErrorLogger.info("Executor", "🎓 HARVARD BRAIN: durable outcome ${ts.symbol} | event=${durableEventId6643.take(24)} | PnL=${pnlP.toInt()}%")
            }
            if (!queued6643) {
                try { PipelineHealthCollector.labelInc("INTELLIGENCE_DURABLE_SETTLEMENT_MISSING_6643") } catch (_: Throwable) {}
                ErrorLogger.warn("Executor", "Harvard outcome rejected: missing canonical event $durableEventId6643")
            }
        } catch (e: Exception) {
            ErrorLogger.warn("Executor", "🎓 Harvard Brain recording failed: ${e.message}")
        }
        
        // V5.9.248: stamp cooldown so universal gate blocks immediate re-entry
        com.lifecyclebot.engine.BotService.recentlyClosedMs[ts.mint] = System.currentTimeMillis()
        }
        paperSellLearningTail8395()
        paperSellLearningTailB8395()
        try { ForensicLogger.lifecycle("PAPER_SELL_DONE", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason") } catch (_: Throwable) {}
        try { ToolkitSignalSheet.recordDeskStage(canonicalTerminalPosition6492.lane, "SELL_CONFIRMED", terminalPid6455) } catch (_: Throwable) {}

        return SellResult.PAPER_CONFIRMED
        } finally {
            // V5.9.720: release under ALL exit paths (normal + exception + shutdown)
            val paperState = try { PaperPositionCloseAuthority.stateOf("PAPER", ts.mint) } catch (_: Throwable) { null }
            if (paperState == PaperPositionCloseAuthority.State.CLOSE_REQUESTED || paperState == PaperPositionCloseAuthority.State.CLOSING) {
                try { PaperPositionCloseAuthority.markFailed("PAPER", ts.mint, ts.symbol, "PAPER_SELL_EXITED_WITHOUT_CLOSE:$reason") } catch (_: Throwable) {}
            }
            releasePaperSellLock(ts.mint)
            // V5.0.6455 §SELL_DOOR_MIGRATION — if the reserved CAS never
            // transitioned to CLOSED (function threw / returned early after
            // reserve), abandon the reservation so the position can retry.
            try {
                if (com.lifecyclebot.engine.truth.PositionStateLedger6454.lifecycle(terminalPid6455) ==
                    com.lifecyclebot.engine.truth.PositionStateLedger6454.Lifecycle.CLOSING) {
                    com.lifecyclebot.engine.truth.PositionStateLedger6454
                        .abandonTerminalSell(terminalPid6455, "paperSell_exited_without_confirm:$reason")
                }
            } catch (_: Throwable) {}
            try { ForensicLogger.lifecycle("PAPER_SELL_LOCK_RELEASED", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason") } catch (_: Throwable) {}
        }
    }

    // V5.0.7314 — every HTTP call made by a live exit runs in the exit scope,
    // so our own backoff/cool-down can never refuse it (TTP, 5.0.7311).
    private fun liveSell(ts: TokenState, reason: String,
                         wallet: SolanaWallet, walletSol: Double,
                         identity: TradeIdentity? = null,
                         receiptCapture8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527? = null): SellResult {
        liveSellReservedPid7317.set(null)
        try { com.lifecyclebot.engine.truth.ExecTrace9087.sellStart9087(ts.mint, ts.symbol, reason, ts.lastPrice, ts.lastPriceUpdate, System.currentTimeMillis()) } catch (_: Throwable) {}   // V5.0.9087
        val result = try {
            com.lifecyclebot.network.ExitHttpScope7314.run { liveSellInScope7314(ts, reason, wallet, walletSol, identity, receiptCapture8527) }
        } finally {
            // V5.0.7317 — settle the reservation this attempt took (only this
            // attempt's; a rejected reserve never sets the pid).
            val pid = liveSellReservedPid7317.get()
            liveSellReservedPid7317.set(null)
            if (!pid.isNullOrBlank()) {
                try {
                    val job = com.lifecyclebot.engine.sell.SellJobRegistry.get(ts.mint)
                    // V5.0.7793 — a job the chain confirmed FAILED (meta.err, e.g. slippage
                    // in a dump) or a pre-broadcast attempt released as FAILED_RETRYABLE
                    // cannot land, whatever signature it still carries. Holding CLOSING
                    // for it refused every stop for 30-90 s (5.0.7790: 224 duplicate-
                    // closing rejections, trailing stops 210 s, one exit at -80%).
                    val jobDead7793 = job != null && (
                        job.status == com.lifecyclebot.engine.sell.SellJobStatus.FAILED_FINAL ||
                            job.status == com.lifecyclebot.engine.sell.SellJobStatus.FAILED_RETRYABLE)
                    val txMayLand = job != null && !jobDead7793 && job.status != com.lifecyclebot.engine.sell.SellJobStatus.LANDED && (
                        !job.signature.isNullOrBlank() ||
                            job.status == com.lifecyclebot.engine.sell.SellJobStatus.BROADCASTING ||
                            job.status == com.lifecyclebot.engine.sell.SellJobStatus.CONFIRMING ||
                            job.status == com.lifecyclebot.engine.sell.SellJobStatus.VERIFYING ||
                            job.status == com.lifecyclebot.engine.sell.SellJobStatus.CLOSING_UNKNOWN)
                    val outcome = com.lifecyclebot.engine.truth.PositionStateLedger6454.settleLiveAttempt7317(pid, txMayLand, reason)
                    ForensicLogger.lifecycle("LIVE_SELL_RESERVATION_SETTLED_7317",
                        "mint=${ts.mint.take(10)} pid=${pid.take(12)} outcome=$outcome txMayLand=$txMayLand job=${job?.status} reason=${reason.take(60)}")
                } catch (_: Throwable) {}
            }
        }
        if (result == SellResult.CONFIRMED) liveSellConfirmedStage7871(ts.mint)
        return result
    }

    /**
     * V5.0.7871 — the specialist funnel's SELL stage for a confirmed LIVE exit.
     * Only paperSell stamped SELL_CONFIRMED; once 7870 resolved FINALIZED onto
     * the position's causal record, every live close read finalize>sell and
     * CausalAuthorityRepair6627 raised FINALIZE_EXCEEDS_SELL
     * (CAUSAL_COUNTER_CORRUPTION_6627=2 on 5.0.7868). Stamped only on a chain-
     * confirmed sell, keyed by the closed canonical positionId.
     */
    private fun liveSellConfirmedStage7871(mint: String) {
        try {
            val pid = com.lifecyclebot.engine.truth.ExecutorCanonicalMirror6442.positionIdOf(mint, false)
            val lane = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(pid)?.lane.orEmpty()
            if (lane.isNotBlank()) ToolkitSignalSheet.recordDeskStage(lane, "SELL_CONFIRMED", pid)
        } catch (_: Throwable) {}
    }

    private val liveSellReservedPid7317 = ThreadLocal<String?>()

    /**
     * V5.0.7868 — protective sell balance read: the sold mint first (bounded
     * ~2.5 s, cache-first), the whole-wallet scan only when that is unanswered.
     */
    /**
     * V5.0.8122 — the issuer froze this wallet's token account: no route can sell it. 8120 DA (ALrNcQ, not a pump mint)
     * sat in 20 ON-CHAIN_ZERO retries, 250 duplicate sells and catastrophe re-triggers every 2 s on a slot, while every
     * wallet read logged WALLET_FROZEN_TOKEN_IGNORED_7253. The mint is blacklisted and the proof poller owns its close.
     */
    private fun frozenByIssuer8122(ts: TokenState): Boolean {
        val frozen = try { com.lifecyclebot.engine.truth.WalletTokenAccountStateAuthority7253.isFrozen(ts.mint) } catch (_: Throwable) { false }
        if (!frozen) return false
        try { TokenBlacklist.block(ts.mint, "FROZEN_BY_ISSUER_8122") } catch (_: Throwable) {}
        try {
            PipelineHealthCollector.labelInc("SELL_FROZEN_BY_ISSUER_8122")
            ForensicLogger.lifecycle("SELL_FROZEN_BY_ISSUER_8122", "mint=${ts.mint.take(10)} symbol=${ts.symbol} action=blacklist_and_poller_close")
        } catch (_: Throwable) {}
        return true
    }

    /** V5.0.8122 — a frozen coin's sell goes to the balance-proof poller at once (same hand-off as an absent mint). */
    private fun frozenHandOff8122(ts: TokenState, reason: String): SellResult {
        try { com.lifecyclebot.engine.sell.SellExecutionLocks.release(ts.mint) } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.sell.CloseLease.release(ts.mint, "FROZEN_BY_ISSUER_8122") } catch (_: Throwable) {}
        // V5.0.8141 — settled FROZEN_HELD_UNSELLABLE (terminal, slot released, tracked for a thaw): no merge every exit tick.
        if (try { FrozenHeldUnsellableLive8141.settle8141(ts, reason) } catch (_: Throwable) { false }) return SellResult.WAITING_BALANCE_PROOF
        try {
            com.lifecyclebot.engine.sell.BalanceProofWaitState.markWaiting(
                ts.mint, ts.symbol, reason,
                runtimeGeneration = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L },
            )
        } catch (_: Throwable) {}
        return SellResult.WAITING_BALANCE_PROOF
    }

    private fun sellWalletBalances7868(wallet: SolanaWallet, ts: TokenState, reason: String = ""): Map<String, com.lifecyclebot.engine.truth.CanonicalTokenAmount> {
        // V5.0.8153 — an emergency answers from the proven holding, else one bounded parallel read (StopLatencyWiring8153):
        // no serial 2.5 s + 5 s + 6 s ladder and no multi-provider corroboration for a holding the wallet already shows.
        val hot8153 = try { com.lifecyclebot.engine.sell.StopLatencyWiring8153.hotPathBalances8153(wallet, ts.mint) } catch (_: Throwable) { null }
        if (hot8153 != null) return hot8153
        // V5.0.8739 — 8735 EMRG receipts: TOKEN_BALANCE 6.1-16.6 s per protective sell (bound 3 s), the dominant stage:
        // the single-mint read (2.5 s) then the whole-wallet scan (5 s + 6 s known-mints fallback). A protective exit now
        // waits for one bounded single-mint read only; when it does not answer, the read is indeterminate and the stop
        // broadcasts on the canonical buy-receipt quantity (StopBroadcast8363.rescue8363, clamped to the last wallet read
        // after the last landed sell) — the swap fails cleanly if the tokens are not there. Non-protective sells unchanged.
        val protective8739 = try { com.lifecyclebot.engine.sell.SellAmountAuthority.isEmergencyExitReason(reason) } catch (_: Throwable) { false }
        val one = try {
            wallet.getSingleMintBalanceRead8527(ts.mint, if (protective8739) PROTECTIVE_BALANCE_MS_8739 else 2_500L)
                ?.also { com.lifecyclebot.engine.sell.StopLatencyWiring8153.rememberExitRead9290(wallet, it) }?.amount
        } catch (_: Throwable) { null }
        if (one != null) {
            try { PipelineHealthCollector.labelInc("SELL_SINGLE_MINT_BALANCE_7868") } catch (_: Throwable) {}
            return mapOf(ts.mint to one)
        }
        if (protective8739) {
            try { PipelineHealthCollector.labelInc("SELL_PROTECTIVE_SKIPS_WALLET_SCAN_8739") } catch (_: Throwable) {}
            throw RuntimeException("protective sell: single-mint balance unanswered in ${PROTECTIVE_BALANCE_MS_8739} ms; canonical quantity decides")
        }
        return wallet.getTokenAccountsWithDecimalsBounded(5_000L)
    }

    private val PROTECTIVE_BALANCE_MS_8739 = 1_500L

    /**
     * V5.0.9265 §A_SELL_NAMES_WHY_IT_WAITED — owner's 5 Dec 06:11 EyLykxEJ (MOONSHOT, -69.8 %): the sell was called 18 ms
     * after its stop and reached SELL_START 114.9 s later, with no step on the leg to say why (the run's log was lost to the
     * 07:50 crash). Every early return of [liveSellInScope7314] before SELL_START now marks the open SELL leg
     * (ExecTrace9087.mark9115), so the journal's Exec Path names the wait. Measurement only: no return changes.
     */
    private fun sellWait9265(mint: String, why: String) {
        try { com.lifecyclebot.engine.truth.ExecTrace9087.mark9115(mint, "SELL", why) } catch (_: Throwable) {}
    }

    private fun liveSellInScope7314(ts: TokenState, reason: String,
                         wallet: SolanaWallet, walletSol: Double,
                         identity: TradeIdentity? = null,
                         receiptCapture8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527? = null): SellResult {
        // V5.0.9465 — a slow route may outlive stop/start; failure must retain its originating runtime.
        val routeGeneration9465 = BotRuntimeController.currentGeneration()
        val nativeCompletion8527 = receiptCapture8527 ?: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527()
        ExecutionRootCauseTrace.sell("LIVE_SELL_ENTRY", ts, "reason=$reason walletSol=$walletSol posQty=${ts.position.qtyToken} entry=${ts.position.entryPrice} high=${ts.position.highestPrice}")
        // V5.0.6920 — stamp the exit brain on the live terminal path too. The
        // old stamp site rode inside the min-hold and dust-defer checks, so
        // any live exit that skipped those (emergency liquidate, reconciler
        // requeue, wallet-zero cleanup) also trained nothing. Re-stamping is
        // safe: stamp() overwrites pending[mint].
        stampUnifiedExitForClose6920(ts, reason)
        // V5.0.6455 §SELL_DOOR_MIGRATION — CAS reserve BEFORE any live
        // side effect. Blank/unknown positionId waits for proof without assuming
        // settlement. Prevents DsXR94-style repeat live SELLs from
        // ever reaching cash mutation / journal / reward.
        // V5.0.7129 — USE THE BUY-COMMITTED ANCHOR, NOT A FABRICATED ID.
        //
        // positionIdOf() ends in `?: "${mode}:$cm:$runIdHash"`. When it cannot
        // find the canonical open position by mint it INVENTS an id — and
        // reserveTerminalSell has never seen that id, so it returns
        // REJECTED_UNKNOWN and this sell fails closed. On the operator's 5.0.7128
        // device that was every terminal sell: reserved=0 rej=86, with
        // TERMINAL_SELL_UNKNOWN_POSITION_6454 = 86.
        //
        // The proof is in their own log. GyrdGn9yrZ was bought at 05:59:27 as
        // pid=pump:33950:2 and the exit one minute later, on a +50.7% peak giving
        // back to -7.9%, was refused against positionId=LIVE:GyrdGn9. Two ids for
        // one position: the buy registered the real one, the sell reserved an
        // invented one.
        //
        // The PAPER path already resolves this correctly and records why —
        // V5.0.6635 §6, operator directive: "resolve the open position using
        // canonical positionId first ... ts.position.positionId is the
        // BUY-committed anchor that PersistedPositionRegistry attaches at OPEN —
        // never fall back to mint-scan when it is present + resolvable." The LIVE
        // path skipped straight to the mirror and so never honoured it.
        //
        // A recovered row without a runtime anchor may use only one current
        // LIVE meme position. The mirror can return a paper, stale or fabricated id.
        var canonicalMatches9497 = 0
        val anchorPidLive7129 = ts.position.positionId.trim()
        val terminalPidLive6455 = if (anchorPidLive7129.isNotBlank()) {
            try { PipelineHealthCollector.labelInc("LIVE_SELL_PID_FROM_BUY_ANCHOR_7129") } catch (_: Throwable) {}
            anchorPidLive7129
        } else {
            try {
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.openPositions().singleOrNull {
                    val matches9497 = it.mint == ts.mint && it.mode.equals("LIVE", true) && it.remainingQtyRaw.signum() > 0 &&
                        !com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.isCryptoAltTraderOwned8082(it)
                    if (matches9497) canonicalMatches9497++
                    matches9497
                }?.positionId.orEmpty()
            } catch (_: Throwable) { canonicalMatches9497 = -1; "" }
        }
        val reserveResultLive6455 = com.lifecyclebot.engine.truth.PositionStateLedger6454
            .reserveTerminalSell(terminalPidLive6455, reason)
        try {
            ExitAudit9497.reservation(ts.mint, routeGeneration9465, anchorPidLive7129, canonicalMatches9497,
                terminalPidLive6455, reason, reserveResultLive6455.name)
        } catch (_: Exception) {}
        if (reserveResultLive6455 != com.lifecyclebot.engine.truth.PositionStateLedger6454.ReserveResult.RESERVED) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_SELL_TERMINAL_RESERVE_REJECTED_6455",
                    "mint=${ts.mint.take(10)} pid=${terminalPidLive6455.take(12)} result=$reserveResultLive6455 reason=$reason",
                )
                PipelineHealthCollector.labelInc("LIVE_SELL_TERMINAL_RESERVE_REJECTED_6455")
            } catch (_: Throwable) {}
            // An absent row or competing reservation proves no sale. The caller releases
            // only its own execution lock in finally. Leave any other verifier intact.
            sellWait9265(ts.mint, "WAIT_RESERVE_$reserveResultLive6455")
            return liveReserveRefusal9489(reserveResultLive6455)
        }
        liveSellReservedPid7317.set(terminalPidLive6455)
        // V5.0.6486 — canonical LIVE sell mutation occurs only inside
        // SellFinalizationCoordinator after tx-meta proves consumed raw qty and SOL proceeds.
        val tradeId = identity ?: TradeIdentityManager.getOrCreate(ts.mint, ts.symbol, ts.source)
        var closeAuthoritySig: String? = null
        
        val c   = cfg()
        val pos = ts.position
        beginMemeExecutionStack(
            side = com.lifecyclebot.engine.execution.MemeExecutionRouteStack.Side.SELL,
            ts = ts,
            amountIn = pos.qtyToken,
            amountInRaw = "qtyToken=${pos.qtyToken}",
            slippageBps = com.lifecyclebot.engine.sell.SellSafetyPolicy.initialSlippageBps(reason),
            reason = reason,
            urgency = when {
                reason.contains("PANIC", ignoreCase = true) || reason.contains("CATASTROPHE", ignoreCase = true) || reason.contains("RUG", ignoreCase = true) || reason.contains("DRAIN", ignoreCase = true) -> com.lifecyclebot.engine.execution.MemeExecutionRouteStack.Urgency.PANIC
                reason.contains("STOP", ignoreCase = true) || reason.contains("HARD_FLOOR", ignoreCase = true) -> com.lifecyclebot.engine.execution.MemeExecutionRouteStack.Urgency.STOP_LOSS
                reason.contains("MANUAL", ignoreCase = true) -> com.lifecyclebot.engine.execution.MemeExecutionRouteStack.Urgency.MANUAL
                else -> com.lifecyclebot.engine.execution.MemeExecutionRouteStack.Urgency.NORMAL
            },
            walletSol = walletSol,
            tokenBalanceAuthority = "SELL_AMOUNT_AUTHORITY_PENDING",
            callSite = "liveSell",
        )
        // V5.9.262 — group all SELL events with the BUY events for the same trade
        // by reusing the entryTime as the keystone.
        val sellTradeKey = LiveTradeLogStore.keyFor(ts.mint, pos.entryTime)

        // V5.0.3682 — P0 STOP SELL SPAM ON CLOSED/ZERO TRACKER ROWS.
        // Before doing ANY of the heavy DEDUPE / RECOVERY_LOCK / SAFETY / quote
        // work that legitimately costs API calls and writes LIVE SELL START to
        // the log, check the canonical host-wallet tracker. If the row is
        // already CLOSED, either:
        //   (a) wallet confirms zero → just close TokenState and abort.
        //   (b) wallet has no current held proof → defer + schedule priority reconcile, do
        //       NOT emit LIVE SELL START again. The log spam was hammering the
        //       UI and the journal with no behavioural change.
        try {
            val hostRow = HostWalletTokenTracker.getEntry(ts.mint)
            val hostClosed = hostRow != null && (
                hostRow.status == HostWalletTokenTracker.PositionStatus.CLOSED ||
                hostRow.status == HostWalletTokenTracker.PositionStatus.CLOSED_SOLD_BY_AATE ||
                hostRow.status == HostWalletTokenTracker.PositionStatus.CLOSED_EXTERNALLY_MANUAL_SWAP ||
                hostRow.status == HostWalletTokenTracker.PositionStatus.SOLD_CONFIRMED
            )
            if (hostClosed && (hostRow?.uiAmount ?: 0.0) <= 0.0) {
                // Confirm with SellAmountAuthority before acting (no-current-held-proof still defers).
                val resolution = try {
                    com.lifecyclebot.engine.sell.SellAmountAuthority.resolve(ts.mint, wallet)
                } catch (_: Throwable) { com.lifecyclebot.engine.sell.SellAmountAuthority.Resolution.Unknown }
                val isZero = resolution is com.lifecyclebot.engine.sell.SellAmountAuthority.Resolution.Zero
                val isUnknown = resolution is com.lifecyclebot.engine.sell.SellAmountAuthority.Resolution.Unknown
                if (isZero) {
                    // Wallet confirms empty → close TokenState + abort sell.
                    // Position.isOpen is a computed property — zero qtyToken
                    // is enough to mark it closed.
                    try { ts.position = pos.copy(qtyToken = 0.0) } catch (_: Throwable) {}
                    try {
                        ForensicLogger.lifecycle(
                            "SELL_ABORT_ALREADY_CLOSED_RECONCILED",
                            "mint=${ts.mint.take(12)} sym=${ts.symbol} reason=$reason " +
                                "tracker=${hostRow?.status} ui=${hostRow?.uiAmount} wallet=ZERO"
                        )
                    } catch (_: Throwable) {}
                    sellWait9265(ts.mint, "ABORT_WALLET_ZERO")   // V5.0.9265 — the sell leg names why it waited
                    return SellResult.ALREADY_CLOSED
                }
                if (isUnknown) {
                    // V5.0.3709 — CLOSED_TRACKER_UNKNOWN_RPC_RETRY_LOOP.
                    // If the canonical tracker/ledger already carries an authoritative
                    // close proof, an RPC-empty/unknown read must NOT requeue forever.
                    // The report showed tracker=CLOSED ui=0 walletHeld=0 with attempt=17:
                    // returning FAILED_RETRYABLE here re-added the same mint to
                    // PendingSellQueue every loop and kept EXIT_COORDINATOR_STALE_RESET
                    // climbing. This is not a fake close: it only terminally clears the
                    // local TokenState when host/ledger already says closed.
                    val ledgerClosed = try { com.lifecyclebot.engine.PositionCloseLedger.isClosed(ts.mint, mode = if (ts.position.isPaperPosition) "PAPER" else "LIVE") } catch (_: Throwable) { false }
                    val hostAuthoritativeClosed = hostRow != null && (
                        hostRow.status == HostWalletTokenTracker.PositionStatus.CLOSED_SOLD_BY_AATE ||
                        hostRow.status == HostWalletTokenTracker.PositionStatus.CLOSED_EXTERNALLY_MANUAL_SWAP ||
                        hostRow.status == HostWalletTokenTracker.PositionStatus.SOLD_CONFIRMED ||
                        (hostRow.status == HostWalletTokenTracker.PositionStatus.CLOSED && !hostRow.sellSignature.isNullOrBlank())
                    )
                    if (ledgerClosed || hostAuthoritativeClosed) {
                        try { ts.position = pos.copy(qtyToken = 0.0, pendingVerify = false) } catch (_: Throwable) {}
                        try { PendingSellQueue.remove(ts.mint) } catch (_: Throwable) {}
                        try {
                            ForensicLogger.lifecycle(
                                "SELL_ABORT_TRACKER_CLOSED_NO_CURRENT_HELD_PROOF_TERMINAL",
                                "mint=${ts.mint.take(12)} sym=${ts.symbol} reason=$reason tracker=${hostRow?.status} " +
                                    "ui=${hostRow?.uiAmount} ledgerClosed=$ledgerClosed sig=${hostRow?.sellSignature?.take(8) ?: "none"}"
                            )
                        } catch (_: Throwable) {}
                        sellWait9265(ts.mint, "ABORT_TRACKER_CLOSED")   // V5.0.9265 — the sell leg names why it waited
                        return SellResult.ALREADY_CLOSED
                    }
                    // Schedule priority reconcile next tick. Do NOT spam LIVE SELL START.
                    try { com.lifecyclebot.engine.sell.LiveWalletReconciler.reconcileNow(wallet, "SELL_PAUSED_TRACKER_CLOSED_${ts.mint.take(8)}") } catch (_: Throwable) {}
                    try {
                        ForensicLogger.lifecycle(
                            "SELL_PAUSED_TRACKER_CLOSED_NO_CURRENT_HELD_PROOF",
                            "mint=${ts.mint.take(12)} sym=${ts.symbol} reason=$reason " +
                                "tracker=${hostRow?.status} ui=${hostRow?.uiAmount} — reconcile requested"
                        )
                    } catch (_: Throwable) {}
                    sellWait9265(ts.mint, "WAIT_TRACKER_CLOSED_RECONCILE")   // V5.0.9265 — the sell leg names why it waited
                    return SellResult.WAITING_BALANCE_PROOF
                }
            }
        } catch (_: Throwable) { /* never block sell on guard failure */ }
        
        // V5.9.495y — DUPLICATE-EXIT GUARD (spec item 9). V5.0.8144 — only while the signature may still land.
        pendingSellSigToReuse8144(ts, wallet)?.let { existingSig ->
            onLog("⏳ SELL DEDUPE: ${ts.symbol} — existing sell sig=${existingSig.take(16)}… still verifying. Skipping new $reason exit.", ts.mint)
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
                "⏳ DEDUPE: existing sell sig=${existingSig.take(16)}… still in flight. Skipping duplicate $reason exit.",
                sig = existingSig, traderTag = "MEME",
            )
            try { com.lifecyclebot.engine.sell.BalanceProofWaitState.markWaiting(ts.mint, ts.symbol ?: "?", "ACTIVE_SELL_SIG_IN_FLIGHT:$reason", runtimeGeneration = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L }) } catch (_: Throwable) {}
            sellWait9265(ts.mint, "WAIT_EXISTING_SELL_SIG")   // V5.0.9265 — the sell leg names why it waited
            return SellResult.WAITING_BALANCE_PROOF
        }

        // V5.9.977 — z43-F SellFailureHistory.shouldBlockNextRetry consumer
        // (was DORMANT despite record() being wired in V5.9.968).
        // Operator spec: "If TX_PARSE_OK_BUT_ROUTE_FAILED proves tokens were
        // consumed by a previous route, do not keep retrying the same sell."
        // Manual emergencies (MANUAL/RUG/DRAIN/CATASTROPHE) punch through —
        // they may need to fire even after a parse-OK failure for safety.
        try {
            if (!com.lifecyclebot.engine.sell.SellSafetyPolicy.isManualEmergency(reason) &&
                !com.lifecyclebot.engine.sell.SellSafetyPolicy.isHardRug(reason) &&
                com.lifecyclebot.engine.sell.SellFailureHistory.shouldBlockNextRetry(ts.mint)) {
                val last = com.lifecyclebot.engine.sell.SellFailureHistory.latest(ts.mint)
                onLog("🛑 SELL BLOCKED_BY_FAILURE_HISTORY: ${ts.symbol} | last=${last?.kind} sig=${last?.sigOrNull?.take(16)} | refusing retry until reconciler confirms balance moved.", ts.mint)
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
                    "🛑 BLOCKED_BY_FAILURE_HISTORY: last=${last?.kind} — do not retry until reconciler.",
                    sig = last?.sigOrNull, traderTag = "MEME",
                )
                try { com.lifecyclebot.engine.sell.BalanceProofWaitState.markWaiting(ts.mint, ts.symbol ?: "?", "FAILURE_HISTORY_RECONCILER_WAIT:$reason", runtimeGeneration = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L }) } catch (_: Throwable) {}
                sellWait9265(ts.mint, "WAIT_FAILURE_HISTORY")   // V5.0.9265 — the sell leg names why it waited
                return SellResult.WAITING_BALANCE_PROOF
            }
        } catch (_: Throwable) {}

        onLog("🔄 SELL START: ${ts.symbol} | reason=$reason | pos.isOpen=${pos.isOpen} | pos.qtyToken=${pos.qtyToken} | pos.costSol=${pos.costSol}", tradeId.mint)
        LiveTradeLogStore.log(
            sellTradeKey, ts.mint, ts.symbol, "SELL",
            LiveTradeLogStore.Phase.SELL_START,
            "🔴 LIVE SELL START | reason=$reason | qty=${pos.qtyToken.fmt(4)} | wallet=${walletSol.fmt(4)} SOL",
            tokenAmount = pos.qtyToken, traderTag = "MEME",
        )

        // V5.9.495z39 — operator spec item 5:
        // "Treasury recovery / re-registration must NOT trigger an
        //  immediate sell until on-chain basis is confirmed."
        // RecoveryLockTracker holds the mint when a position was
        // re-registered (e.g. by treasury sweep) so the executor cannot
        // sell into stale UI prices before chain basis is loaded.
        // V5.9.495z41 — opportunistically attempt unlock first (rate-limited
        // 30s/mint, runs on IO). If this attempt fires AND chain basis is
        // now provable + a profitable quote is available, the lock is
        // cleared synchronously and we fall through to the normal sell
        // path. Otherwise the early-return below still kicks in.
        try {
            com.lifecyclebot.engine.sell.RecoveryLockUnlocker.maybeAttemptUnlock(
                mint = ts.mint,
                symbol = ts.symbol,
                wallet = wallet,
                jupiterApiKey = c.jupiterApiKey,
            )
        } catch (_: Throwable) { /* never break the sell tick */ }
        if (com.lifecyclebot.engine.sell.RecoveryLockTracker.isLockedAwaitingChainBasis(ts.mint)) {
            // V5.9.1530 — RECOVERY LOCK MUST NEVER BLOCK A RISK EXIT. Its only job is
            // to stop a recovered position (costSol=0, synthetic entryPrice) from being
            // PROFIT-TAKEN on a stale UI price before chain basis loads. But an
            // underwater wallet-adopted ghost would NEVER unlock (tryUnlock requires
            // profit), so the -15% hard floor / rug / drain / manual exit got an
            // unconditional FAILED_RETRYABLE and the bag bled forever. That violates the
            // unconditional hard-floor rule. Risk exits punch through; only discretionary
            // profit-take/trail sells defer. A lock older than the stale TTL also punches
            // through so nothing is trapped on a dead basis indefinitely.
            val rLock = reason.uppercase()
            // V5.0.7425 — a profit-lock/trailing/giveback exit is protective,
            // not a discretionary take-profit. If the wallet quantity + live mark
            // are already usable, RecoveryLock basis hydration must not hold an
            // observed winner through its giveback window for up to ten minutes.
            // Plain TAKE_PROFIT remains discretionary and still waits.
            val isRiskExit = rLock.contains("HARD_FLOOR") || rLock.contains("STOP_LOSS") ||
                rLock.contains("STOP") || rLock.contains("STRICT_SL") || rLock.contains("CATASTROPHE") ||
                rLock.contains("RUG") || rLock.contains("DRAIN") || rLock.contains("SHUTDOWN") ||
                rLock.contains("MANUAL") || rLock.contains("EMERGENCY") || rLock.contains("LIQUIDATE") ||
                rLock.contains("PROFIT_LOCK") || rLock.contains("TRAIL") || rLock.contains("GIVEBACK") ||
                com.lifecyclebot.engine.sell.SellDoor8435.protectiveExit8435(reason)  // V5.0.8435 — the canonical emergency class too
            val lockAgeMs = com.lifecyclebot.engine.sell.RecoveryLockTracker.lockAgeMs(ts.mint)
            val staleLock = lockAgeMs > 600_000L  // 10 min — basis clearly not loading
            if (isRiskExit || staleLock) {
                try { com.lifecyclebot.engine.sell.RecoveryLockTracker.forceUnlock(ts.mint) } catch (_: Throwable) {}
                try {
                    ForensicLogger.lifecycle("RECOVERY_LOCK_PUNCH_THROUGH",
                        "mint=${ts.mint.take(12)} reason=$reason risk=$isRiskExit staleMs=$lockAgeMs")
                    if (rLock.contains("PROFIT_LOCK") || rLock.contains("TRAIL") || rLock.contains("GIVEBACK")) {
                        PipelineHealthCollector.labelInc("RECOVERY_LOCK_PROTECTIVE_EXIT_PUNCH_THROUGH_7425")
                    }
                } catch (_: Throwable) {}
                // fall through to the normal sell path — risk exit proceeds NOW.
            } else {
                onLog("🔒 SELL DEFERRED: ${ts.symbol} — RECOVERY_POSITION_LOCKED (profit-take only).", tradeId.mint)
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
                    "🔒 RECOVERY_LOCK: deferring discretionary $reason exit until chain basis loaded.",
                    traderTag = "MEME",
                )
                return SellResult.FAILED_RETRYABLE
            }
        }

        // V5.9.495z39 — operator spec item 1: amount-violation lock.
        // SellAmountAuditor flagged this mint after a previous sell consumed
        // materially more than requested. Refuse new sells until the
        // reconciler clears the lock — the next forensic export will tell
        // operator what happened.
        if (com.lifecyclebot.engine.sell.SellAmountAuditor.isLocked(ts.mint)) {
            val v = com.lifecyclebot.engine.sell.SellAmountAuditor.getViolation(ts.mint)
            onLog("🔒 SELL BLOCKED: ${ts.symbol} — SELL_AMOUNT_VIOLATION lock " +
                  "(over=${v?.overconsumedRaw} ${"%.1f".format(v?.overconsumedPct ?: 0.0)}%).", tradeId.mint)
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_FAILED,
                "🔒 SELL_AMOUNT_VIOLATION_LOCK active — manual reconciler unlock required.",
                traderTag = "MEME",
            )
            return SellResult.FAILED_RETRYABLE
        }

        // V5.9.290 FIX: If pendingVerify is still true but tokens exist (qtyToken > 0)
        // AND it's been > 120s since entry, force-clear pendingVerify here before the
        // isOpen guard. This mirrors the BotService fix: the verify coroutine runs for
        // ≤30s — if we're still pending at 120s it's definitively stuck, and we must
        // not abort an urgent sell (rug, stop-loss) just because verification stalled.
        // This is the LAST LINE OF DEFENCE — BotService should have already cleared it.
        if (pos.pendingVerify && pos.qtyToken > 0.0) {
            val pendingAgeMs = System.currentTimeMillis() - pos.entryTime
            if (pendingAgeMs >= 120_000L) {
                ErrorLogger.warn("Executor",
                    "⚠️ [LIVESELL_VERIFY_STUCK] ${ts.symbol} | ${pendingAgeMs / 1000}s — force-clearing pendingVerify in liveSell. " +
                    "Proceeding with sell to protect position.")
                synchronized(ts) {
                    ts.position = ts.position.copy(pendingVerify = false)
                }
            }
        }
        // Re-read pos after potential pendingVerify clear above
        val posAfterVerifyCheck = ts.position
        if (!posAfterVerifyCheck.isOpen) {
            // Also handles qtyToken == 0 (genuinely nothing to sell)
            onLog("🛑 SELL ABORTED: Position not open (qtyToken=${posAfterVerifyCheck.qtyToken}, pendingVerify=${posAfterVerifyCheck.pendingVerify})", tradeId.mint)
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_FAILED,
                "ABORTED — pos.isOpen=false (qty=${posAfterVerifyCheck.qtyToken} pendingVerify=${posAfterVerifyCheck.pendingVerify})",
                traderTag = "MEME",
            )
            com.lifecyclebot.engine.truth.MissingMarkExitVeto6835.release8094(ts.mint)
            return SellResult.ALREADY_CLOSED
        }

        val integrityOk = security.verifyKeypairIntegrity(wallet.publicKeyB58,
                c.walletAddress.ifBlank { wallet.publicKeyB58 })
        
        if (!integrityOk) {
            ErrorLogger.warn("Executor", "⚠️ Keypair integrity mismatch for SELL - attempting reload...")
            
            try {
                val reloadedWallet = WalletManager.attemptReconnect()
                if (reloadedWallet != null) {
                    val retryIntegrity = security.verifyKeypairIntegrity(
                        reloadedWallet.publicKeyB58,
                        c.walletAddress.ifBlank { reloadedWallet.publicKeyB58 }
                    )
                    if (retryIntegrity) {
                        ErrorLogger.info("Executor", "✅ Keypair reloaded successfully, proceeding with sell")
                        return liveSell(ts, reason, reloadedWallet, reloadedWallet.getSolBalance(), tradeId, receiptCapture8527)
                    }
                }
            } catch (e: Exception) {
                ErrorLogger.warn("Executor", "⚠️ Keypair reload attempt failed: ${e.message}")
            }
            
            onLog("⚠️ SELL PROCEEDING DESPITE INTEGRITY WARNING: ${ts.symbol}", tradeId.mint)
            ErrorLogger.warn("Executor", "⚠️ SELL PROCEEDING: Integrity failed but attempting anyway for ${ts.symbol}")
        }

        // V5.0.7362 — this is a preview (tokenUnits is re-derived from the wallet
        // read below). With no wallet and unknown token decimals it hard-blocked
        // on every live sell (14 SELL_ABORTED_DECIMAL_INTEGRITY_6405 on 5.0.7360).
        // The live canonical position's own quantity scale is the proven fallback.
        var tokenUnits = resolveSellUnitsForMint(
            mint = ts.mint,
            qty = pos.qtyToken,
            wallet = null,
            fallbackDecimals = getTokenDecimals(ts).takeIf { it >= 0 }
                ?: liveCanonicalOpen7362(ts.mint)?.quantityScale?.takeIf { it in 0..18 },
        )
        onLog("📊 SELL DEBUG: Initial tokenUnits from tracker = $tokenUnits", tradeId.mint)

        // V5.9.601: every live sell requires current exact owner+mint balance
        // verification. Older tracker-only fast-path scaffolding is removed;
        // bounded RPC/owner-delta recovery below is the single authority.
        var confirmedSellUiQty = 0.0
        try {
            onLog("📊 SELL DEBUG: Fetching on-chain token balances...", tradeId.mint)
            // V5.9.751 — `var` so the RPC-RECOVERY refresh below can rebind
            // if the first read returned an empty map.
            //
            // V5.9.999b — operator triage: bot-loop-death root cause.
            // The synchronous RPC + retries inside the parent
            // getTokenAccountsWithDecimals() can hang for 60-180 s on a
            // Helius/Triton stall, wedging this coroutine AND holding the
            // sell lock so subsequent sells queue indefinitely. After a few
            // such hangs Dispatchers.IO is exhausted and the bot loop
            // appears dead. The bounded wrapper (SolanaWallet.kt) offloads
            // the call to a dedicated daemon pool with a hard 5 s ceiling;
            // V5.0.3778 — timeout/transport failure is INDETERMINATE, not an empty
            // wallet snapshot. Never convert it to sell authority for recovered rows.
            var walletReadIndeterminate = false
            var onChainBalances: Map<String, com.lifecyclebot.engine.truth.CanonicalTokenAmount> = try {
                com.lifecyclebot.engine.sell.SellAmountAuthority.emergencyWalletSnapshotBalance7730(ts.mint, reason)
                    ?.let { mapOf(ts.mint to com.lifecyclebot.engine.truth.CanonicalTokenAmount(it.rawAmount, it.decimals)) }
                    ?: sellWalletBalances7868(wallet, ts, reason)
            } catch (e: Throwable) {
                walletReadIndeterminate = true
                try { ForensicLogger.lifecycle("SELL_WALLET_READ_INDETERMINATE_NO_RESCUE", "mint=${ts.mint.take(10)} symbol=${ts.symbol} err=${e.message?.take(120)} action=wait_current_wallet_proof") } catch (_: Throwable) {}
                emptyMap()
            }
            if (onChainBalances.isEmpty()) {
                onLog("⏱ SELL wallet read empty/indeterminate: ${ts.symbol} — current wallet proof required before broadcast", tradeId.mint)
            }
            var tokenData = onChainBalances[ts.mint]
            var mapEmpty = onChainBalances.isEmpty()

            // V5.9.467 — RPC-EMPTY RESCUE (operator-reported sell-kill bug).
            //
            // Symptom from user forensics: BUY_VERIFIED_LANDED qty=587.4548
            // at 23:37:19 → LIVE SELL START 23:39:19 → SELL_FAILED "RPC
            // returned EMPTY balance map (retry 1/20) — will retry next
            // tick" for 20+ retries. Tokens were definitively on-chain
            // (verified via TX-PARSE at buy) but every sell attempt was
            // silently blocked because the RPC's getTokenAccountsByOwner
            // call returned no accounts at all (not a zero for this mint,
            // the entire map was empty — classic Helius/Triton overload
            // response).
            //
            // Old behaviour: mapEmpty=true → BLOCK SELL → retry next tick
            // (forever, across app restarts). This silently strands the
            // position across any RPC blip longer than the 60s tracker
            // trust window.
            //
            // New behaviour: mapEmpty=true AND tokenUnits>0 (from verified
            // buy) → proceed with tracker qty. The RPC being broken does
            // NOT mean the tokens are gone. The Jupiter quote + swap call
            // will fail cleanly if the tokens are genuinely missing, so
            // we don't risk false sells. The orphan-alert path (line
            // below) still fires when the map is NON-EMPTY but this mint
            // is absent — that's the real "externally sold/rugged" case.
            if (mapEmpty) {
                // V5.9.751 — Base44 ticket item #5. Previously we returned
                // FAILED_RETRYABLE immediately and spammed SELL_BLOCKED to
                // forensics on every tick — operator could not tell if the
                // retry was actually queued. Now: do ONE explicit refresh,
                // then emit SELL_RETRY_SCHEDULED at-most-once per stuck
                // window. Still no broadcast against unknown state (the
                // V5.9.467 invariant); just better signal/noise.
                val retryCountKey = ts.mint + "_balance_unknown"
                val retryCount = zeroBalanceRetries.merge(retryCountKey, 1) { old, _ -> old + 1 } ?: 1
                var recovered = false
                try {
                    val retryBalances = if (com.lifecyclebot.engine.sell.SellAmountAuthority.isEmergencyExitReason(reason))
                        emptyMap() else wallet.getTokenAccountsWithDecimalsBounded(2_000L)
                    if (retryBalances.isNotEmpty()) {
                        // Rebind so the rest of this block sees the recovered map.
                        onChainBalances = retryBalances
                        tokenData = retryBalances[ts.mint]
                        mapEmpty = false
                        recovered = true
                        onLog("♻ RPC-RECOVERY: ${ts.symbol} — refresh returned ${retryBalances.size} accounts (was empty)", tradeId.mint)
                        LiveTradeLogStore.log(
                            sellTradeKey, ts.mint, ts.symbol, "SELL",
                            LiveTradeLogStore.Phase.SELL_BALANCE_CHECK,
                            "RPC-RECOVERY — refresh returned ${retryBalances.size} accounts; proceeding with sell evaluation",
                            traderTag = "MEME",
                        )
                        zeroBalanceRetries.remove(retryCountKey)
                    }
                } catch (e: Throwable) {
                    ErrorLogger.warn("Executor", "RPC refresh failed for ${ts.symbol}: ${e.message?.take(80)}")
                }
                if (!recovered) {
                    // V5.0.3756 — source fix for the 3755 trace gap.
                    // The main liveSell() RPC-empty precheck ran before the newer
                    // SellAmountAuthority.resolveForExit() owner-delta fallback, so
                    // emergency sells returned WAITING_BALANCE_PROOF forever even
                    // when the buy path had recorded owner-filtered tx-meta proof.
                    // Ask the authority here before declaring BALANCE_UNKNOWN.
                    val authorityResolution = try {
                        com.lifecyclebot.engine.sell.SellAmountAuthority.resolveForExit(ts.mint, wallet, reason)
                    } catch (_: Throwable) { null }
                    val authorityConfirmed = authorityResolution as? com.lifecyclebot.engine.sell.SellAmountAuthority.Resolution.Confirmed
                    if (authorityConfirmed != null && authorityConfirmed.rawAmount.signum() > 0) {
                        val decimals = authorityConfirmed.decimals.coerceAtLeast(0)
                        val ui = try { java.math.BigDecimal(authorityConfirmed.rawAmount).movePointLeft(decimals).toDouble() } catch (_: Throwable) { 0.0 }
                        if (ui > 0.0 && ui.isFinite()) {
                            tokenData = com.lifecyclebot.engine.truth.CanonicalTokenAmount(authorityConfirmed.rawAmount, decimals)
                            mapEmpty = false
                            recovered = true
                            zeroBalanceRetries.remove(retryCountKey)
                            ExecutionRootCauseTrace.authority("SELL", "LIVESELL_RPC_EMPTY_OWNER_DELTA_RECOVERED", ts, "reason=$reason raw=${authorityConfirmed.rawAmount} ui=$ui decimals=$decimals source=${authorityConfirmed.source}")
                            try { ForensicLogger.lifecycle("LIVESELL_RPC_EMPTY_OWNER_DELTA_RECOVERED", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason raw=${authorityConfirmed.rawAmount} ui=$ui decimals=$decimals source=${authorityConfirmed.source}") } catch (_: Throwable) {}
                        }
                    }
                }
                val stop8363 = StopBroadcast8363.rescue8363(ts, reason, recovered, walletReadIndeterminate)  // V5.0.8363 — a stop broadcasts on the canonical qty
                if (stop8363 != null) { tokenData = stop8363; mapEmpty = false; recovered = true }
                if (!recovered) {
                    // V5.0.3762 — strict live balance authority. Wallet-token read
                    // indeterminate + no owner-filtered/buy-tied proof means BALANCE_UNKNOWN.
                    // Do not use generic TX_PARSE, quote math, or stale tokenUnits.
                    val tracked = try { HostWalletTokenTracker.getEntry(ts.mint) } catch (_: Throwable) { null }
                    if (tracked != null && tracked.source == HostWalletTokenTracker.PositionSource.TX_PARSE) {
                        try { ForensicLogger.lifecycle("BALANCE_PROOF_REJECTED", "reason=GENERIC_TX_PARSE_NOT_OWNER_FILTERED mint=${ts.mint.take(10)} site=liveSell_rpc_empty trackerStatus=${tracked.status.name}") } catch (_: Throwable) {}
                    }
                    val trackedStatusTrace = tracked?.status?.name ?: "none"
                    val trackedRawTrace = tracked?.rawAmount ?: "none"
                    ExecutionRootCauseTrace.authority("SELL", "LIVESELL_WALLET_READ_INDETERMINATE", ts, "reason=$reason retry=$retryCount trackedStatus=$trackedStatusTrace trackedRaw=$trackedRawTrace action=wait_balance_proof")
                    LiveTradeLogStore.log(
                        sellTradeKey, ts.mint, ts.symbol, "SELL",
                        LiveTradeLogStore.Phase.SELL_BALANCE_CHECK,
                        "SELL_QTY_SOURCE=BALANCE_UNKNOWN reason=WALLET_TOKEN_READ_INDETERMINATE — no owner-filtered balance proof; no broadcast",
                        traderTag = "MEME",
                    )
                    try { ForensicLogger.lifecycle("SELL_WAITING_BALANCE_PROOF", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=WALLET_TOKEN_READ_INDETERMINATE close_lease_released=true") } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.sell.SellExecutionLocks.release(ts.mint) } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.sell.CloseLease.release(ts.mint, "BALANCE_UNKNOWN_NO_SIGNATURE") } catch (_: Throwable) {}
                    try { HostWalletTokenTracker.markSellWaitingBalanceProof(ts.mint, ts.symbol, "BALANCE_UNKNOWN_WALLET_TOKEN_READ_INDETERMINATE") } catch (_: Throwable) {}
                    // V5.0.3746 — operator spec items 1, 2, 5: hand off to
                    // BalanceProofPoller via BalanceProofWaitState. This MUST NOT
                    // emit SELL_RETRY_TEMPORARY_ONLY, MUST NOT acquire/blocking
                    // lease, MUST NOT enqueue ACTIVE_SELL_READY. The wrapper at
                    // requestSell() recognises WAITING_BALANCE_PROOF and skips
                    // PendingSellQueue.add + SELL_NO_CURRENT_HELD_PROOF_NOT_RETRIED.
                    try {
                        com.lifecyclebot.engine.sell.BalanceProofWaitState.markWaiting(
                            ts.mint, ts.symbol, reason,
                            runtimeGeneration = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L },
                        )
                    } catch (_: Throwable) {}
                    return SellResult.WAITING_BALANCE_PROOF
                }
                // Recovered — fall through to the normal tokenData checks
                // below (which run against the refreshed map).
            }
            if (tokenData == null || tokenData.first <= 0.0) tokenData = corroboratedHolding8144(ts, wallet) ?: tokenData
            if (tokenData == null || tokenData.first <= 0.0) {
                // V5.9.72 CRITICAL FIX: previous logic force-closed the position
                // after 5 "zero balance" reads, calling tradeId.closed(...) and
                // returning CONFIRMED even though NO swap was broadcast. If the
                // RPC returned an empty/errored map (rate-limit, slow sync),
                // the tokens were still in the user's wallet but the bot
                // marked them "sold at -100%", ate the PnL accounting, and
                // walked away. User saw: tokens remain on-chain, no SOL back.
                //
                // V5.9.467: the map-empty branch is now handled above by
                // RPC-RESCUE. Only reach this path when the RPC returned
                // a NON-EMPTY map and this specific mint was absent/zero
                // — i.e. tokens genuinely gone (rug, honeypot, external
                // sell). Surface as orphan alert, leave position OPEN,
                // never claim a sell PnL.
                // V5.0.7736 — a mint absent from two or more COMPLETE wallet
                // snapshots is handed to the balance-proof poller, whose 7733
                // zero-read closes it. This branch used to return
                // FAILED_RETRYABLE forever: 5.0.7735 RECOVERED_A3J37z and
                // RECOVERED_4C8jbK sat at -99% with absentReads7733=44-46,
                // heldAttempts 34 and 60, 400 duplicate-suppressed sells and 254
                // catastrophe triggers, holding two of six live slots.
                val absent7736 = try { com.lifecyclebot.engine.sell.SellAmountAuthority.absentFromCompleteSnapshot7733(ts.mint) } catch (_: Throwable) { null }
                if (frozenByIssuer8122(ts)) return frozenHandOff8122(ts, reason)
                if (absent7736 != null && absent7736.count >= 2) {
                    try { com.lifecyclebot.engine.sell.SellExecutionLocks.release(ts.mint) } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.sell.CloseLease.release(ts.mint, "ABSENT_FROM_COMPLETE_SNAPSHOT_7736") } catch (_: Throwable) {}
                    try {
                        com.lifecyclebot.engine.sell.BalanceProofWaitState.markWaiting(
                            ts.mint, ts.symbol, reason,
                            runtimeGeneration = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L },
                        )
                    } catch (_: Throwable) {}
                    try {
                        PipelineHealthCollector.labelInc("LIVESELL_ABSENT_HANDED_TO_PROOF_POLLER_7736")
                        ForensicLogger.lifecycle(
                            "LIVESELL_ABSENT_HANDED_TO_PROOF_POLLER_7736",
                            "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reason absentReads=${absent7736.count} action=poller_owns_zero_finality",
                        )
                    } catch (_: Throwable) {}
                    return SellResult.WAITING_BALANCE_PROOF
                }
                val retryCount = zeroBalanceRetries.merge(ts.mint, 1) { old, _ -> old + 1 } ?: 1

                if (retryCount >= 20) {
                    onLog("🚨 ORPHAN ALERT: ${ts.symbol} — on-chain balance has been 0 for $retryCount " +
                          "consecutive reads (map non-empty, mint absent). Tokens likely rugged / externally sold. " +
                          "Position kept OPEN for manual release.", tradeId.mint)
                    onNotify("🚨 Orphan Position",
                        "${ts.symbol}: on-chain balance 0 for $retryCount polls. No swap was sent. " +
                        "Clear manually from the positions panel.",
                        com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
                    LiveTradeLogStore.log(
                        sellTradeKey, ts.mint, ts.symbol, "SELL",
                        LiveTradeLogStore.Phase.SELL_FAILED,
                        "ORPHAN — on-chain balance 0 for $retryCount polls. Tokens likely rugged. Position kept OPEN for manual release.",
                        traderTag = "MEME",
                    )
                    return SellResult.FAILED_RETRYABLE
                }

                onLog("SELL BLOCKED: on-chain balance=0 for ${ts.symbol} (retry $retryCount/20) — mint absent from non-empty map",
                      tradeId.mint)
                ErrorLogger.warn("Executor", "LIVE SELL BLOCKED: ${ts.symbol} ONCHAIN_ZERO (retry $retryCount/20)")
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_FAILED,
                    "On-chain balance = 0 (retry $retryCount/20) — will retry next tick",
                    traderTag = "MEME",
                )
                return SellResult.FAILED_RETRYABLE
            } else {
            val actualBalanceUi = tokenData.first
            confirmedSellUiQty = actualBalanceUi
            val actualDecimals = tokenData.second
            onLog("📊 SELL DEBUG: On-chain balance = $actualBalanceUi | decimals=$actualDecimals | mint=${ts.mint.take(8)}...", tradeId.mint)
            
            // V5.7.8: If balance is dust AND position is deep in loss, force close
            // Jupiter can't swap tiny amounts — don't keep retrying forever
            val entryValueSol = pos.costSol
            val currentValueEstimate = actualBalanceUi * (getActualPrice(ts))
            val isDeepLoss = entryValueSol > 0 && currentValueEstimate < entryValueSol * 0.01 // Worth < 1% of entry
            val isDust = actualBalanceUi < 1.0 || currentValueEstimate < 0.001 // Less than 1 token or < 0.001 SOL
            // V5.0.8475 — the value estimate above reads the current mark; a dust-route quote adopted as the mark (Candy, 8471)
            // made a 152k-token, -10 % holding read as worthless and latched it unroutable. The venue's own reserves (curve /
            // pool, chain-read) decide: a bag they price at >= 0.001 SOL is not dust, and its sell goes on to route by venue.
            val reserveProceeds8475 = try {
                val raw8475 = java.math.BigDecimal.valueOf(actualBalanceUi).movePointRight(actualDecimals).toBigInteger()
                com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.venueReserveSellEstimate(ts.mint, raw8475, actualDecimals,
                    com.lifecyclebot.engine.WalletManager.lastKnownSolPrice)?.proceedsSol
            } catch (_: Throwable) { null }
            val dustRefuted8475 = isDust && isDeepLoss && reserveProceeds8475 != null && reserveProceeds8475 >= 0.001
            if (dustRefuted8475) {
                try {
                    PipelineHealthCollector.labelInc("DUST_REFUTED_BY_VENUE_RESERVE_8475")
                    ForensicLogger.lifecycle("DUST_REFUTED_BY_VENUE_RESERVE_8475",
                        "mint=${ts.mint.take(10)} symbol=${ts.symbol} balance=${"%.4f".format(actualBalanceUi)} markValueSol=${"%.6f".format(currentValueEstimate)} reserveSol=${"%.6f".format(reserveProceeds8475)} action=sell_by_venue")
                } catch (_: Throwable) {}
            }

            if (isDust && isDeepLoss && !dustRefuted8475) {
                // V5.9.72 CRITICAL FIX: previously this branch called
                // tradeId.closed(-100%) and returned CONFIRMED — claiming a
                // sell that never happened. The tokens remained in the
                // wallet. Instead we now alert the user and pause retries
                // on this mint; the position stays OPEN until the user
                // manually releases it or Jupiter becomes quotable again.
                onLog("🚨 STUCK POSITION: ${ts.symbol} — balance=$actualBalanceUi (~${String.format("%.6f", currentValueEstimate)} SOL) " +
                      "too small for Jupiter. NOT sold — tokens remain on-chain.", tradeId.mint)
                onNotify("🚨 Stuck Position",
                    "${ts.symbol}: dust-sized balance, Jupiter can't route. Tokens remain in wallet. " +
                    "Clear manually from the positions panel.",
                    com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
                ErrorLogger.warn("Executor", "STUCK POSITION: ${ts.symbol} — dust (${actualBalanceUi} tokens) — " +
                    "left open, no swap broadcast.")
                // V5.9.458 — forensics: surface dust-position aborts so the
                // user sees why a sell never broadcast.
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_FAILED,
                    "DUST+DEEP_LOSS — balance=${"%.4f".format(actualBalanceUi)} (~${"%.6f".format(currentValueEstimate)} SOL), Jupiter can't route. Tokens remain on-chain.",
                    tokenAmount = actualBalanceUi, traderTag = "MEME",
                )
                try { PendingSellQueue.remove(ts.mint) } catch (_: Throwable) {}
                com.lifecyclebot.engine.sell.DustBagLatch7768.latch(ts.mint)
                try { com.lifecyclebot.engine.sell.CloseLease.release(ts.mint, "DUST_NO_BROADCAST_NO_SIGNATURE") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.HostWalletTokenTracker.clearSellInFlight(ts.mint, "DUST_NO_BROADCAST_NO_SIGNATURE") } catch (_: Throwable) {}
                return SellResult.ROUTE_FAILED_NO_SIGNATURE
            }
            
            val multiplier = 10.0.pow(actualDecimals.toDouble())
            val actualRawUnits = (actualBalanceUi * multiplier).toLong()
            
            onLog("📊 SELL DEBUG: tracked=$tokenUnits | on-chain=$actualRawUnits (${actualDecimals}dec)", tradeId.mint)
            
            val diffPct = if (tokenUnits > 0) abs((actualRawUnits - tokenUnits).toDouble()) / tokenUnits * 100 else 0.0
            if (diffPct > 1.0) {
                onLog("⚠️ Balance adjustment: using on-chain balance ($actualRawUnits) instead of tracked ($tokenUnits)", tradeId.mint)
            }
            
            tokenUnits = actualRawUnits.coerceAtLeast(1L)
            onLog("📊 SELL DEBUG: Final tokenUnits to sell = $tokenUnits", tradeId.mint)
            // V5.9.775 — EMERGENT MEME SELL_QTY_SOURCE forensic.
            // Operator spec V5.9.775: every sell must log the
            // authoritative source of `tokenUnits` so the operator can
            // tell at a glance whether the bot used the on-chain RPC
            // reading. Tracker/TX_PARSE fallback is forbidden for live amount authority;
            // this is the normal RPC-resolved path.
            try {
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_BALANCE_CHECK,
                    "SELL_QTY_SOURCE=RPC raw=$actualRawUnits ui=${"%.6f".format(actualBalanceUi)} decimals=$actualDecimals",
                    tokenAmount = actualBalanceUi, traderTag = "MEME",
                )
            } catch (_: Throwable) {}
            // V5.9.774 — EMERGENT MEME: dust-broadcast guard.
            // Triage agent found: the `coerceAtLeast(1L)` could force a
            // broadcast of 1 raw unit when actualBalanceUi is so small
            // it floor-divides to 0 raw units. Combined with the
            // isDust && !isDeepLoss path falling through above, this
            // produced a meaningless 1-raw-unit broadcast that Jupiter
            // could not route and that wasted a slot in the sell-job
            // registry. We now FAIL_RETRYABLE explicitly when the
            // *real* raw amount is zero AND the position is still
            // alive — same UX as the DUST+DEEP_LOSS path but for the
            // "dust but profitable" edge case.
            if (actualRawUnits <= 0L) {
                onLog("🚨 DUST_BALANCE_NO_BROADCAST: ${ts.symbol} — actualBalanceUi=${actualBalanceUi}, decimals=${actualDecimals}, raw=$actualRawUnits ≤ 0. No broadcast.", tradeId.mint)
                try {
                    LiveTradeLogStore.log(
                        sellTradeKey, ts.mint, ts.symbol, "SELL",
                        LiveTradeLogStore.Phase.SELL_FAILED,
                        "DUST_BALANCE_NO_BROADCAST — balance=${"%.6f".format(actualBalanceUi)} decimals=$actualDecimals raw=$actualRawUnits — position left open, no swap broadcast.",
                        tokenAmount = actualBalanceUi, traderTag = "MEME",
                    )
                } catch (_: Throwable) {}
                try { PendingSellQueue.remove(ts.mint) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.sell.CloseLease.release(ts.mint, "DUST_RAW_ZERO_NO_SIGNATURE") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.HostWalletTokenTracker.clearSellInFlight(ts.mint, "DUST_RAW_ZERO_NO_SIGNATURE") } catch (_: Throwable) {}
                return SellResult.ROUTE_FAILED_NO_SIGNATURE
            }
            // V5.9.764 — EMERGENT CRITICAL item E: qty-shrink safety assertion.
            // Operator forensics_20260515_151634.json showed HIM emergency
            // retries using qty=1331 against a wallet balance of 122210 (1.1%),
            // and CABAL retries at qty=88 against 7330 (1.2%). For any
            // FULL_EXIT-class reason (RUG / HARD_STOP / STOP_LOSS / etc.) we
            // refuse to broadcast a qty that's less than 90% of the
            // authoritative on-chain balance, and rebuild with the full
            // wallet balance instead. This blocks the exact 1-2% corruption
            // pattern without breaking partial-take-profit sells.
            val guardedUnits = com.lifecyclebot.engine.sell.SellQtyGuard.guard(
                mint = ts.mint,
                symbol = ts.symbol,
                reason = reason,
                qtyToSell = tokenUnits,
                authoritativeWalletQty = actualRawUnits,
            )
            if (guardedUnits != tokenUnits) {
                onLog(
                    "🛡 SELL QTY GUARD: ${ts.symbol} $reason qty rebuilt $tokenUnits → $guardedUnits (full wallet balance)",
                    tradeId.mint,
                )
                tokenUnits = guardedUnits
            }
            // V5.9.764 — register / refresh the SellJob (item A state-machine)
            // so the reconciler + lock TTL pipeline have authoritative state
            // for this attempt. For FULL_EXIT reasons we anchor on the
            // on-chain balance; partial sells (PARTIAL_TAKE_PROFIT / PROFIT_LOCK)
            // pass through unchanged.
            try {
                val sjMode = if (com.lifecyclebot.engine.sell.SellQtyGuard.isFullExitReason(reason))
                    com.lifecyclebot.engine.sell.SellJobMode.FULL_EXIT
                else
                    com.lifecyclebot.engine.sell.SellJobMode.PARTIAL_EXIT
                com.lifecyclebot.engine.sell.SellJobRegistry.getOrCreate(
                    mint = ts.mint,
                    symbol = ts.symbol,
                    reason = reason,
                    requestedQty = tokenUnits,
                    walletQtyAtStart = actualRawUnits,
                    mode = sjMode,
                )
            } catch (_: Throwable) {}
            } // end else (tokenData non-null refinement branch) — V5.9.467
            
        } catch (e: Exception) {
            onLog("🛑 SELL BLOCKED: ${ts.symbol} BALANCE_UNKNOWN after balance-check failure: ${e.message?.take(60)}", tradeId.mint)
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL", LiveTradeLogStore.Phase.SELL_BALANCE_CHECK,
                "BALANCE_UNKNOWN after balance-check failure — broadcast blocked; cached tokenUnits not authoritative",
                traderTag = "MEME",
            )
            return SellResult.FAILED_RETRYABLE
        }

        var pnl  = 0.0
        var pnlP = 0.0

        try {
            // V5.9.470 — slippage escalation across BROADCAST retries (not just quote retries).
            // Operator forensics on TROLLA (pump.fun graduated meme) showed:
            //   SELL_QUOTE_OK @ 200bps (quote accepted by Metis aggregator)
            //   SELL_TX_BUILT → SELL_BROADCAST → SELL_FAILED 0x1788 (slippage)
            //   ... attempt 2: same 200bps quote, same 0x1788 broadcast failure
            // Pump.fun bonding-curve memes are volatile; the price moves between
            // quote acceptance and on-chain execution, so the original 200bps
            // tolerance gets exceeded at the swap program. Old loop only
            // escalated slippage on QUOTE failure, never on BROADCAST failure,
            // so subsequent ticks kept retrying at 200bps forever.
            // Now: per-mint broadcastRetries counter increases the BASE slippage
            // for retries (200 → 300 → 500 → 800 → 1000bps cap) so the 3rd+
            // attempt has a real chance against pump.fun-class price drift.
            val sellSlippage = com.lifecyclebot.engine.sell.SellSafetyPolicy.initialSlippageBps(reason)
            val priorBroadcastRetries = zeroBalanceRetries[ts.mint + "_broadcast"] ?: 0
            onLog("📊 SELL DEBUG: Requesting quote | slippage=${sellSlippage}bps | tokenUnits=$tokenUnits | broadcastRetries=$priorBroadcastRetries", tradeId.mint)
            // V5.0.8083 §PARALLEL_SELL_ROUTE_RACING — urgent exits start the independent Raydium build NOW (helper keeps
            // this ART-verified function's register file unchanged but for one local).
            val race8083 = startSellRace8083(ts, wallet, reason, confirmedSellUiQty, sellTradeKey)
            
            var quote: com.lifecyclebot.network.SwapQuote? = null
            var lastError: Exception? = null
            
            // V5.7.8: Aggressive sell — try normal slippage, then 2x, then 5x, then max
            // V5.9.103: previously hard-capped at 500 bps. V5.9.470: lifted to
            // 1000bps but ONLY for tokens that have already failed broadcast
            // multiple times — first attempts still use the safe 200bps and
            // escalate within this loop only if the quote itself can't fill.
            // This preserves the V5.9.103 'don't sell rugs at half price' intent
            // while letting genuinely volatile pump.fun memes complete after 2-3
            // 0x1788 retries.
            // V5.0.7807 — B4: emergency ladder escalates per attempt (500 -> 25% -> 35% -> 50% cap).
            val slippageLevels = emergencySlipLadder7807(ts, reason)

            // V5.0.4102 — Wave B: GLOBAL Jupiter sell-side circuit breaker.
            // If two 503s landed in the last 30s, skip the Jupiter quote ladder
            // entirely (90s cooldown) and let execution fall through to the
            // PumpPortal/Helius direct route below. Probe-once on cooldown
            // expiry; a successful Jupiter call clears the breaker.
            val jupiterCircuitOpen = com.lifecyclebot.engine.sell.ExitProviderHealth.isJupiterExitDegraded()
            if (jupiterCircuitOpen) {
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_QUOTE_FAIL,
                    "JUPITER_CIRCUIT_OPEN — skipping Jupiter ladder, going direct (PumpPortal/Helius). cooldownRemainMs=${com.lifecyclebot.engine.sell.ExitProviderHealth.jupiterCooldownRemainingMs()}",
                    traderTag = "MEME",
                )
                try {
                    ForensicLogger.lifecycle("JUPITER_LADDER_SKIPPED_CIRCUIT_OPEN",
                        "mint=${ts.mint.take(10)} cooldownRemainMs=${com.lifecyclebot.engine.sell.ExitProviderHealth.jupiterCooldownRemainingMs()}")
                } catch (_: Throwable) {}
            }

            val quoteLadderDeadline7863 = System.nanoTime() + 6_000_000_000L
            val confirmedJupiterPlan7863 by lazy {
                recalcSellPlanForProcessor(ts, wallet, "JUPITER_ULTRA_METIS", confirmedSellUiQty,
                    exitReason = reason, sellTradeKey = sellTradeKey, traderTag = "MEME")
            }
            var jupiterProviderClassFailure7228 = false
            // V5.0.7807 — B4: a funded emergency that already failed once skips the
            // aggregator quote ladder and goes straight to the direct routes.
            // The same six-second clock must reach every HTTP fallback, not only the next loop iteration.
            // The scope ends before any route build, simulation, signature, broadcast or finality work.
            val quoteBudget8527 = com.lifecyclebot.network.ExitQuoteBudget7863.begin(budgetMs = 6_000L)
            try {
            jupiterLadder7228@ for (slipLevel in if (jupiterCircuitOpen || skipQuoteLadder8009(ts, reason)) emptyList() else slippageLevels) {
                for (attempt in 1..2) {
                    if (System.nanoTime() >= quoteLadderDeadline7863) break@jupiterLadder7228
                    try {
                        onLog("SELL: Quote attempt slippage=${slipLevel}bps try=$attempt...", tradeId.mint)
                        // V5.9.456 — forensics: emit SELL_QUOTE_TRY before Jupiter
                        // call so the Live Trade Forensics no longer goes dark
                        // for 30-90s between SELL_START and SELL_TX_BUILT.
                        LiveTradeLogStore.log(
                            sellTradeKey, ts.mint, ts.symbol, "SELL",
                            LiveTradeLogStore.Phase.SELL_QUOTE_TRY,
                            "Quote attempt @ ${slipLevel}bps try=$attempt",
                            slippageBps = slipLevel,
                            traderTag = "MEME",
                        )
                        val jupiterPlan = confirmedJupiterPlan7863 ?: return SellResult.FAILED_RETRYABLE
                        tokenUnits = jupiterPlan.rawAmount
                        quote = getQuoteWithSlippageGuard(ts.mint, JupiterApi.SOL_MINT,
                                                           tokenUnits, slipLevel,
                                                           isBuy = false,
                                                           sellTaker = wallet.publicKeyB58)
                        onLog("SELL: Quote OK | out=${quote.outAmount} | impact=${quote.priceImpactPct}% | router=${quote.router} rfq=${quote.isRfqRoute} | reqId=${quote.requestId.take(12)}", tradeId.mint)
                        LiveTradeLogStore.log(
                            sellTradeKey, ts.mint, ts.symbol, "SELL",
                            LiveTradeLogStore.Phase.SELL_QUOTE_OK,
                            "Quote OK @ ${slipLevel}bps | out=${quote.outAmount} | impact=${"%.2f".format(quote.priceImpactPct)}% | router=${quote.router}${if (quote.isRfqRoute) " (RFQ)" else ""}${if (quote.ultraRejectedReason.isNotBlank()) " ⚠ Ultra REJECTED → Metis fallback" else ""}",
                            slippageBps = slipLevel,
                            traderTag = "MEME",
                        )
                        break
                    } catch (e: Exception) {
                        lastError = e
                        onLog("SELL: Quote failed slippage=${slipLevel}bps: ${e.message?.take(50)}", ts.mint)
                        LiveTradeLogStore.log(
                            sellTradeKey, ts.mint, ts.symbol, "SELL",
                            LiveTradeLogStore.Phase.SELL_QUOTE_FAIL,
                            "Quote ${slipLevel}bps FAILED: ${e.message?.take(80) ?: "?"}",
                            slippageBps = slipLevel,
                            traderTag = "MEME",
                        )
                        // V5.0.4102 — Wave B: feed 503 / unavailable into the
                        // global circuit breaker. recordJupiterSell503 only
                        // opens the breaker after 2x in 30s.
                        try {
                            if (com.lifecyclebot.engine.sell.ExitProviderHealth.isProviderClassFailure(e.message)) {
                                jupiterProviderClassFailure7228 = true
                                com.lifecyclebot.engine.sell.ExitProviderHealth.recordJupiterProviderFailure(e.message ?: "provider_failure")
                                ForensicLogger.lifecycle("SELL_PROVIDER_ROTATE_IMMEDIATE_7228",
                                    "provider=JUPITER mint=${ts.mint.take(10)} reason=${e.message?.take(100)} action=break_ladder_rotate")
                            }
                        } catch (_: Throwable) {}
                        if (jupiterProviderClassFailure7228) break
                        if (attempt < 2) Thread.sleep(300)
                    }
                }
                if (jupiterProviderClassFailure7228) break@jupiterLadder7228
                if (quote != null) {
                    // V5.0.4102 — successful Jupiter sell quote clears the breaker.
                    try { com.lifecyclebot.engine.sell.ExitProviderHealth.recordJupiterSellOk() }
                    catch (_: Throwable) {}
                    break
                }
            }
            } finally { quoteBudget8527.close() }
            
            // V5.9.72 CRITICAL FIX: If ALL quote attempts failed, KEEP the
            // position open. Previously this force-closed with -100% PnL and
            // claimed a sell that never happened; the tokens stayed in the
            // user's wallet. A failed Jupiter quote is almost always
            // recoverable (rate-limit, indexer lag, momentary thin pool).
            // V5.9.1528 — PROVIDER PRIORITY: PUMP → HELIUS → JUPITER (sell source fix).
            // ROOT CAUSE: a Jupiter quote 503 used to hard-return QUOTE EXHAUSTED
            // HERE — before the PumpPortal/Helius direct route (tryPumpPortalSell,
            // ~50 lines below) was ever attempted, even though pump.fun / PumpSwap /
            // Raydium-auto routing needs NO Jupiter quote at all. Per operator spec,
            // Jupiter is the LAST-resort aggregator; a failed Jupiter quote must
            // ROTATE to the direct route, not exhaust the sell. We now treat a null
            // quote as NON-FATAL: execution falls through to PUMP-FIRST (which builds
            // + broadcasts via PumpPortal/Helius Sender with no Jupiter dependency).
            // The Jupiter broadcast ladder below is already skipped when a direct sig
            // lands; we ALSO skip it when there is no quote to build from. Only if
            // BOTH the direct route AND Jupiter are unavailable do we keep the
            // position OPEN_TRACKING with its single pending sell intent (lease).
            val jupiterQuoteUnavailable = (quote == null)
            if (jupiterQuoteUnavailable) {
                // V5.0.9206 — the 4161 direct-route freeze that stood here was dead (its ExecutionHealthGuard rule has answered
                //    "do not defer" for every sell since 7979) and is removed with that rule; the provider-miss note is a helper
                //    that stays silent when the local sell is already out (Jupiter was not asked).
                noteNoJupiterQuote9206(ts, sellTradeKey)
            } else {
                val qGuard = security.validateQuote(quote!!, isBuy = false, inputSol = pos.costSol)
                if (qGuard is GuardResult.Block) {
                    onLog("⚠ Sell quote warning: ${qGuard.reason} — proceeding anyway", ts.mint)
                }
                // V5.0.4091 — SELL-SIDE SLIPPAGE ABORT: defer the sell if the
                // quote shows catastrophic price impact (>25%), giving the pool
                // a chance to thicken on the next exit tick. Caps at 2 retries
                // per mint so a genuinely-rugging position still gets liquidated
                // rather than carried forever. Emergency exits bypass.
                if (quote!!.priceImpactPct > SELL_SLIPPAGE_ABORT_PCT && !isEmergencySellReason(reason)) {
                    val counter = sellSlippageAborts.computeIfAbsent(ts.mint) { java.util.concurrent.atomic.AtomicInteger(0) }
                    val n = counter.incrementAndGet()
                    if (n <= SELL_SLIPPAGE_ABORT_MAX) {
                        onLog("🛑 SELL DEFERRED: priceImpact=${"%.1f".format(quote!!.priceImpactPct)}% > ${SELL_SLIPPAGE_ABORT_PCT.toInt()}% (retry ${n}/${SELL_SLIPPAGE_ABORT_MAX}). Re-queueing for next exit tick — pool may thicken.", ts.mint)
                        try {
                            LiveTradeLogStore.log(
                                sellTradeKey, ts.mint, ts.symbol, "SELL",
                                LiveTradeLogStore.Phase.SELL_QUOTE_FAIL,
                                "SELL_SLIPPAGE_ABORT impact=${"%.1f".format(quote!!.priceImpactPct)}% threshold=${SELL_SLIPPAGE_ABORT_PCT.toInt()}% retry=${n}/${SELL_SLIPPAGE_ABORT_MAX} reason='$reason' → defer to next tick",
                                traderTag = "MEME",
                            )
                            ForensicLogger.lifecycle("SELL_SLIPPAGE_ABORT_DEFER",
                                "mint=${ts.mint.take(10)} symbol=${ts.symbol} impact=${"%.1f".format(quote!!.priceImpactPct)} threshold=${SELL_SLIPPAGE_ABORT_PCT} retry=$n max=$SELL_SLIPPAGE_ABORT_MAX reason=${reason.take(40)}")
                        } catch (_: Throwable) {}
                        return SellResult.FAILED_RETRYABLE
                    } else {
                        onLog("⚠ SELL FORCE-PROCEED: priceImpact=${"%.1f".format(quote!!.priceImpactPct)}% above ${SELL_SLIPPAGE_ABORT_PCT.toInt()}% after ${SELL_SLIPPAGE_ABORT_MAX} retries — accepting fill to avoid stuck position.", ts.mint)
                        try {
                            ForensicLogger.lifecycle("SELL_SLIPPAGE_ABORT_FORCE",
                                "mint=${ts.mint.take(10)} symbol=${ts.symbol} impact=${"%.1f".format(quote!!.priceImpactPct)} retries=$n reason=${reason.take(40)}")
                        } catch (_: Throwable) {}
                        sellSlippageAborts.remove(ts.mint)
                    }
                } else if (quote!!.priceImpactPct <= SELL_SLIPPAGE_ABORT_PCT) {
                    sellSlippageAborts.remove(ts.mint)
                }
            }

            // V5.9.478 — IN-LINE BROADCAST RETRY for 0x1788 / SLIPPAGE_EXCEEDED.
            // V5.9.479 — DRAIN-EXIT EMERGENCY MODE + raised default cap.
            //
            // Operator directive (V5.9.478): "80 seconds is dumb and way to
            // long the price will always have moved plus we will miss quick
            // pump spikes it needs to be as fast as the buys are aka instant".
            //
            // Operator forensics (V5.9.479, Goonman/3gV9Yghi…): a token in
            // 'drain_exit_liquidity_collapse' kept failing 0x1788 even at
            // 1000bps. The token's price was collapsing >10% per second so
            // even 10% slippage tolerance was insufficient. For drain / rug
            // / collapse exits we accept catastrophic slippage to escape
            // a position that may be worth $0 in 30 seconds.
            //
            // Default ladder cap also bumped from 1000 → 2000bps because
            // pump.fun memes routinely move 8-15% per tx in normal (non-rug)
            // conditions and the V5.9.478 1000bps cap was tripping on
            // healthy positions too.
            //
            // When broadcast fails with SLIPPAGE_EXCEEDED, re-quote at the
            // next slippage tier IN-LINE within the same liveSell call.
            // ~3-5 seconds between tiers (Jupiter quote latency only). All
            // tiers complete within ~15-25s vs 4 minutes through the queue.
            // All other failure modes (SIM, RFQ, RATE_LIMITED, TX_EXPIRED,
            // INSUFFICIENT_FUNDS, JUPITER_BUILD_FAILED) re-throw to the outer
            // catch unchanged — only SLIPPAGE escalates inline.
            // zeroBalanceRetries[mint+"_broadcast"] is still bumped per
            // failure for forensics + cross-call state.
            val isDrainExit = com.lifecyclebot.engine.sell.SellSafetyPolicy.maxSlippageBps(reason) > 1200 &&
                              (com.lifecyclebot.engine.sell.SellSafetyPolicy.isHardRug(reason) ||
                               com.lifecyclebot.engine.sell.SellSafetyPolicy.isManualEmergency(reason) ||
                               // V5.0.7807 — B4: capital-preservation / structural emergencies get drain-exit urgency.
                               com.lifecyclebot.engine.sell.ProtectiveExitClass7807.acceptsPoorImpact(reason))
            // V5.0.7980 — a profit capture (spike tier, peak / drawdown-from-peak, chart top, runner
            // structure break) must LAND at the print it chased: drain-exit priority fee and doubled tip.
            // Slippage still follows the reason's own cap (isDrainExit is unchanged for slippage).
            val fastLand7980 = isDrainExit || com.lifecyclebot.engine.sell.CloseLease.urgentProfitCapture7965(reason) ||
                reason.uppercase().startsWith("RUNNER_STRUCTURE_BREAK_7967") || reason.uppercase().startsWith("RUNNER_HARD_STOP_7967") ||
                sellUnlanded8164(ts.mint)  // V5.0.8164 — a previous sell of this mint was accepted and never landed: pay to land
            val broadcastSlipLadder = com.lifecyclebot.engine.sell.SellSafetyPolicy.ladder(reason, emergencyAttempt7807(ts))
            if (isDrainExit) {
                onLog("🚨 DRAIN-EXIT mode for ${ts.symbol} ($reason): ladder=${broadcastSlipLadder.joinToString(",")}bps", tradeId.mint)
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_START,
                    "🚨 DRAIN-EXIT mode | ladder=${broadcastSlipLadder.joinToString(",")}bps",
                    traderTag = "MEME",
                )
            }
            var sig: String? = null
            var lastBroadcastException: Exception? = null
            var broadcastAttempts = 0
            // V5.9.495 — UNIVERSAL PUMP-FIRST routing (inlined — no `run { }`
            // lambda so Kotlin smart-cast on `sig` still works downstream).
            // V5.9.492 added PUMP-FIRST for pump.fun mints only. Operator
            // directive (Feb 2026): "we now know what works ie pumpfun for
            // the entire sol network basically the Jupiter Ultra then the
            // other callbacks". PumpPortal Lightning's pool="auto" routes
            // through pump.fun bonding curve, PumpSwap AMM, AND Raydium —
            // covering most SPL tokens with venue support, not just `pump`
            // suffix mints. We try PumpPortal FIRST for every sell. If it
            // 400s (un-routable: deep-graduated Orca-only, insufficient
            // liquidity, etc.) we fall through to the Jupiter Ultra → Metis
            // ladder, then to a final PUMP-RESCUE retry at higher slip.
            // V5.9.779 — EMERGENT MEME ROUTER FIX: resolve and log the
            // venue decision BEFORE the sell attempt so the operator can
            // see why a particular route was chosen for this mint.
            val venueResolution = com.lifecyclebot.engine.sell.MemeVenueRouter.resolve(ts.mint, ts.symbol)
            try {
                ForensicLogger.lifecycle(
                    "ROUTE_ATTEMPT",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} route=PUMPPORTAL_LOCAL attempt=1 " +
                        "slippage=5 venue=${venueResolution.venue.name} " +
                        "preferPumpNative=${com.lifecyclebot.engine.sell.MemeVenueRouter.preferPumpNative(venueResolution.venue)}",
                )
            } catch (_: Throwable) {}
            // V5.9.1542 — quote-derived initial slip (see profit-lock path). Tight
            // first (reason-aware floor), ladder widens to 5% only on a failed land.
            // V5.0.7807 — B4: an emergency uses its per-attempt rung (<= 50%) on the direct route.
            val lsPumpSlip = emergencyDirectSlipBps7807(ts, reason)?.div(100)?.coerceIn(1, 50) ?: (sellSlippage / 100).coerceIn(1, 5)
            val lsPumpJito = c.jitoEnabled
            val lsPumpTip = effectiveJitoTipLamports(c, urgent = fastLand7980)
            // V5.9.1528 — provider-select forensic (operator spec). PumpPortal
            // Lightning pool="auto" routes pump.fun bonding curve → PumpSwap →
            // Raydium and broadcasts through the Helius Sender; it is the PRIMARY
            // direct route. Jupiter (the ladder below) is fallback only.
            try {
                val pumpMint = com.lifecyclebot.network.PumpFunDirectApi.isPumpFunMint(ts.mint)
                ForensicLogger.lifecycle("SELL_PROVIDER_SELECT",
                    "provider=${if (pumpMint) "PUMP_DIRECT" else "HELIUS_DIRECT"} " +
                    "reason=${if (pumpMint) "pump_mint" else "primary"} " +
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} jupiterQuote=${if (jupiterQuoteUnavailable) "unavailable" else "available_fallback"}")
            } catch (_: Throwable) {}
            val exitPumpFirst6099 = exitPumpFirst8189(ts, reason)
            sig = if (!exitPumpFirst6099) localSigOrSkipNote9206(ts)   // V5.0.9206 — the local sell sent before the ladder, else the skip is noted
            else tryPumpPortalSell(
                exitReason8168 = reason,
                ts = ts,
                wallet = wallet,
                tokenUnits = recalcSellPlanForProcessor(
                    ts = ts,
                    wallet = wallet,
                    processor = if (isDrainExit) "PUMPPORTAL_EXIT_DRAIN" else "PUMPPORTAL_EXIT",
                    requestedUiQty = confirmedSellUiQty,
                    sellTradeKey = sellTradeKey,
                    traderTag = "MEME",
                )?.rawAmount ?: return SellResult.FAILED_RETRYABLE,
                slipPct = lsPumpSlip,
                priorityFeeSol = if (fastLand7980) 0.0005 else 0.0001,
                useJito = lsPumpJito,
                jitoTipLamports = lsPumpTip,
                sellTradeKey = sellTradeKey,
                traderTag = "MEME",
                labelTag = (if (isDrainExit) "EXIT-DRAIN" else "EXIT") + (if (emergencyDirectSlipBps7807(ts, reason) != null) "-EMERGENCY_7807" else ""),
            )
            // V5.0.8083 §PARALLEL_SELL_ROUTE_RACING — the first route missed: take the racing Raydium build before walking
            // the Jupiter ladder when it is ready (drain exits wait briefly; others never block). One signed tx per attempt.
            if (sig == null) sig = raceOrResend8308(ts, wallet, c, race8083, reason, quote?.outAmount, fastLand7980, sellTradeKey, confirmedSellUiQty)
            // V5.9.492 — skip Jupiter ladder entirely if PUMP-FIRST landed.
            // V5.9.495d — Ultra-first fallback signal. liveSell uses
            // getQuoteWithTaker which prefers Jupiter Ultra v2 then v6
            // Metis on RFQ rejection. Log the intent so operator sees the
            // escalation chain end-to-end on the forensics tile.
            if (sig == null) {
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.INFO,
                    "↩ FALLBACK → Jupiter Ultra (v2) primary, v6 Metis secondary | ladder=${broadcastSlipLadder.joinToString("/")}bps",
                    traderTag = "MEME",
                )
            }
            for (currentSlip in if (sig != null || jupiterQuoteUnavailable) emptyList<Int>() else broadcastSlipLadder) {
                // V5.0.8087 — a catastrophic / stop exit waiting on this lease takes over between tiers; nothing
                // signed is outstanding (checked), so stepping aside cannot double a sell.
                if (com.lifecyclebot.engine.sell.CloseLease.preemptForEmergency8087(ts.mint, reason)) {
                    lastBroadcastException = RuntimeException("PREEMPTED_BY_EMERGENCY_8087: ${ts.symbol}: stood down before signing")
                    break
                }
                broadcastAttempts++
                try {
                    // Re-quote at the new slippage tier on attempts 2+. The
                    // first attempt re-uses the quote obtained by the quote
                    // loop above (no extra Jupiter roundtrip).
                    if (broadcastAttempts > 1 || SellLanding8368.staleQuote8368(quote)) {
                        onLog("⚡ SLIPPAGE ESCALATION: re-quoting ${ts.symbol} @ ${currentSlip}bps (attempt $broadcastAttempts)…", tradeId.mint)
                        LiveTradeLogStore.log(
                            sellTradeKey, ts.mint, ts.symbol, "SELL",
                            LiveTradeLogStore.Phase.SELL_QUOTE_TRY,
                            "⚡ ESCALATION re-quote @ ${currentSlip}bps (attempt $broadcastAttempts)",
                            slippageBps = currentSlip, traderTag = "MEME",
                        )
                        try {
                            // V5.9.1533 — spec item 2: assert the final broadcast bps is
                            // within the 500bps non-emergency hard cap (counts + clamps any bypass).
                            val safeSlip = com.lifecyclebot.engine.sell.SellSafetyPolicy.assertWithinCap(reason, currentSlip)
                            val ladderJupiterPlan = recalcSellPlanForProcessor(
                                ts = ts,
                                wallet = wallet,
                                processor = "JUPITER_ULTRA_METIS_LADDER",
                                requestedUiQty = confirmedSellUiQty,
                                sellTradeKey = sellTradeKey,
                                traderTag = "MEME",
                            ) ?: return SellResult.FAILED_RETRYABLE
                            tokenUnits = ladderJupiterPlan.rawAmount
                            quote = getQuoteWithSlippageGuard(
                                ts.mint, JupiterApi.SOL_MINT, tokenUnits, safeSlip,
                                isBuy = false, sellTaker = wallet.publicKeyB58)
                            LiveTradeLogStore.log(
                                sellTradeKey, ts.mint, ts.symbol, "SELL",
                                LiveTradeLogStore.Phase.SELL_QUOTE_OK,
                                "Re-quote OK @ ${currentSlip}bps | out=${quote.outAmount} | router=${quote.router}${if (quote.isRfqRoute) " (RFQ)" else ""}${if (quote.ultraRejectedReason.isNotBlank()) " ⚠ Ultra REJECTED" else ""}",
                                slippageBps = currentSlip, traderTag = "MEME",
                            )
                        } catch (qex: Exception) {
                            lastBroadcastException = qex
                            onLog("⚠️ Re-quote failed @ ${currentSlip}bps: ${qex.message?.take(50)}", tradeId.mint)
                            LiveTradeLogStore.log(
                                sellTradeKey, ts.mint, ts.symbol, "SELL",
                                LiveTradeLogStore.Phase.SELL_QUOTE_FAIL,
                                "Re-quote ${currentSlip}bps FAILED: ${qex.message?.take(80) ?: "?"}",
                                slippageBps = currentSlip, traderTag = "MEME",
                            )
                            continue
                        }
                    }

                    onLog("📊 SELL DEBUG: Building transaction (slip=${currentSlip}bps attempt=$broadcastAttempts)...", tradeId.mint)
                    // V5.9.482 — widen dynamicSlippageMaxBps so Jupiter's simulation has
                    // real room to pick a sensible slippageBps. Static currentSlip
                    // (e.g. 200bps) was too tight for Jupiter to encode anything
                    // useful — every tier failed at simulation. Now: 2000bps cap
                    // on normal sells, 9999bps on drain-exit, ramping up across
                    // in-line retries. Jupiter's simulation picks the actual
                    // value within bounds based on real pool state.
                    val dynSlipCap = com.lifecyclebot.engine.sell.SellSafetyPolicy.maxSlippageBps(reason).coerceAtLeast(currentSlip)
                    if (!ProfitExitTruth8163.acceptQuote(ts, reason, quote!!, dynSlipCap)) return SellResult.FAILED_RETRYABLE
                    val txResult = buildTxWithRetry(
                        quote!!, wallet.publicKeyB58, dynamicSlippageMaxBps = dynSlipCap,
                        senderTipLamports = sellTip8378(c, reason, ts, fastLand7980),
                    )
                    onLog("📊 SELL DEBUG: Transaction built | requestId=${txResult.requestId?.take(16) ?: "none"}", tradeId.mint)
                    LiveTradeLogStore.log(
                        sellTradeKey, ts.mint, ts.symbol, "SELL",
                        LiveTradeLogStore.Phase.SELL_TX_BUILT,
                        "Tx built | router=${txResult.router} | rfq=${txResult.isRfqRoute} | slip=${currentSlip}bps (attempt $broadcastAttempts)" + (if (txResult.dynSlipPickedBps >= 0) " | dyn-slip picked=${txResult.dynSlipPickedBps}bps incurred=${txResult.dynSlipIncurredBps}bps" else ""),
                        traderTag = "MEME",
                    )
                    // V5.9.767 — drive SellJobRegistry state machine end-to-end.
                    try { com.lifecyclebot.engine.sell.SellJobRegistry.transitionTo(ts.mint, com.lifecyclebot.engine.sell.SellJobStatus.BUILDING) } catch (_: Throwable) {}
                    signDelayFor7948(reason)

                    val useJito = c.jitoEnabled && !quote!!.isUltra
                    // V5.9.483 — dynamic Jito tip from bundles.jito.wtf 75th percentile.
                    val jitoTip = effectiveJitoTipLamports(c, urgent = fastLand7980)

                    if (quote!!.isUltra) {
                        onLog("🚀 Broadcasting sell via Jupiter Ultra (Beam MEV protection) @ ${currentSlip}bps…", ts.mint)
                    } else if (useJito) {
                        onLog("⚡ Broadcasting sell tx via Jito MEV protection @ ${currentSlip}bps…", ts.mint)
                    } else {
                        onLog("Broadcasting sell tx @ ${currentSlip}bps…", ts.mint)
                    }
                    LiveTradeLogStore.log(
                        sellTradeKey, ts.mint, ts.symbol, "SELL",
                        LiveTradeLogStore.Phase.SELL_BROADCAST,
                        "Broadcasting @ ${currentSlip}bps | route=${if (quote!!.isUltra) "ULTRA" else if (useJito) "JITO" else "RPC"} (attempt $broadcastAttempts)",
                        traderTag = "MEME",
                    )
                    // V5.9.767 — drive SellJobRegistry state machine end-to-end.
                    try { com.lifecyclebot.engine.sell.SellJobRegistry.transitionTo(ts.mint, com.lifecyclebot.engine.sell.SellJobStatus.BROADCASTING) } catch (_: Throwable) {}

                    onLog("📊 SELL DEBUG: Signing and broadcasting (router=${txResult.router}, rfq=${txResult.isRfqRoute})...", tradeId.mint)
                    val ultraReqId = if (quote!!.isUltra) txResult.requestId else null
                    val sent8087 = sellSend8085(wallet, ts.mint, txResult, useJito, jitoTip, ultraReqId, c, sellTradeKey,
                        RunnerLive8153.sellIntent9043(ts, reason, tokenUnits, "JUPITER"))
                    sig = sent8087.signature
                    closeAuthoritySig = sig
                    try {
                        com.lifecyclebot.engine.sell.LivePositionCloseAuthority.markBroadcast(
                            mint = ts.mint,
                            symbol = ts.symbol ?: "?",
                            signature = sig ?: "",
                            rawAmount = java.math.BigInteger.ZERO,
                            processor = if (quote!!.isUltra) "JUPITER_ULTRA" else txResult.router,
                            route = if (quote!!.isUltra) "ULTRA" else if (useJito) "JITO" else "RPC",
                            reason = reason,
                            generation = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L },
                        )
                    } catch (_: Throwable) {}
                    onLog("📊 SELL DEBUG: tx ${sent8087.state} sig=${sig.take(20)}...", tradeId.mint)
                    logSentSell8087(sent8087, sellTradeKey, ts, currentSlip, broadcastAttempts, "✅ Sell tx confirmed on-chain", "⏳ Sell tx")
                    // V5.9.767 — drive SellJobRegistry state machine end-to-end.
                    try { com.lifecyclebot.engine.sell.SellJobRegistry.transitionTo(ts.mint, com.lifecyclebot.engine.sell.SellJobStatus.CONFIRMING) } catch (_: Throwable) {}
                    break  // success — exit slippage ladder
                } catch (broadcastEx: Exception) {
                    lastBroadcastException = broadcastEx
                    val safe = security.sanitiseForLog(broadcastEx.message ?: "unknown")
                    val isSlippage = safe.contains("0x1788", ignoreCase = true) ||
                                     safe.contains("0x1789", ignoreCase = true) ||
                                     safe.contains("TooLittleSolReceived", ignoreCase = true) ||
                                     safe.contains("Slippage", ignoreCase = true) ||
                                     safe.contains("SlippageToleranceExceeded", ignoreCase = true)
                    if (!isSlippage) {
                        // Non-slippage failure (SIM, RFQ, RATE_LIMITED, TX_EXPIRED,
                        // INSUFFICIENT_FUNDS, JUPITER_BUILD_FAILED, …). Re-quoting
                        // at higher slippage won't help — re-throw to the outer
                        // catch for classification and retry-queue handoff.
                        throw broadcastEx
                    }
                    // Slippage error — bump the lifetime counter (forensics +
                    // cross-call escalation), log, and try the next tier.
                    val brc = zeroBalanceRetries.merge(ts.mint + "_broadcast", 1) { old, _ -> old + 1 } ?: 1
                    onLog("⚡ SLIPPAGE @ ${currentSlip}bps — escalating IMMEDIATELY (lifetime broadcast retries=$brc)…", tradeId.mint)
                    LiveTradeLogStore.log(
                        sellTradeKey, ts.mint, ts.symbol, "SELL",
                        LiveTradeLogStore.Phase.SELL_FAILED,
                        "SLIPPAGE @ ${currentSlip}bps (in-line attempt $broadcastAttempts) — escalating",
                        slippageBps = currentSlip, traderTag = "MEME",
                    )
                    // V5.0.4102 — Wave B: 0x1788 invalidates the Pump route
                    // cache for this mint and after a second strike suppresses
                    // Pump direct for 60s (per operator spec). Per-mint only —
                    // a different mint can still try Pump direct.
                    if (safe.contains("0x1788", ignoreCase = true)) {
                        try { com.lifecyclebot.engine.sell.ExitProviderHealth.recordPump1788(ts.mint) }
                        catch (_: Throwable) {}
                    }
                    // Loop continues to next slippage tier
                }
            }

            // V5.9.488 — PUMP.FUN DIRECT FALLBACK.
            //
            // If all Jupiter slippage tiers failed AND this is a pump.fun
            // mint (suffix 'pump'), try one final direct sell via PumpPortal
            // Lightning local-trading API. This bypasses Jupiter entirely
            // and routes through pump.fun's own bonding curve / PumpSwap
            // AMM — the venue that originally minted and listed the token.
            //
            // Why this works when Jupiter doesn't: pump.fun's program
            // accepts the SELL side natively (Jupiter RFQ providers refuse
            // it, and Metis dynamicSlippage simulator consistently lowballs
            // the picked slip on illiquid memes). The pump.fun program
            // computes minSolOut = expected * (1 - slippagePercent/100)
            // and that's the only on-chain bound — no oracle, no
            // simulation gap.
            //
            // We use a HIGH slippage percent (drain-exit: 75%, normal: 30%)
            // because the operator has just exhausted 5 Jupiter attempts
            // and is far past caring about "fair" execution — they need
            // the bag out of the wallet at any price.
            // V5.9.488 — PUMP.FUN / PUMPSWAP DIRECT FALLBACK (all mints).
            //
            // V5.9.493: dropped the .endsWith("pump") gate. Operator insight:
            // 'most of solana can be accessed and traded via pumpfun and
            // pumpswap these days so may be able to use that to our
            // advantage'. PumpPortal Lightning's pool='auto' routes through
            // pump.fun bonding curve, PumpSwap AMM, AND Raydium pools — so
            // it can dump graduated tokens (CORE), Raydium-only memes
            // (ISLAND, AALIEN, JOURNEY), even SHARPIE. Jupiter exhausting
            // means the bag is sticky AT JUPITER's routes; PumpPortal's
            // separate router pool may still find a way out.
            //
            // If all Jupiter slippage tiers failed and PUMP-FIRST didn't
            // already try (V5.9.492), invoke the direct-route fallback as
            // a last attempt. Drain-exit gets 75% slippage, normal 30%.
            // V5.9.495 — PUMP RESCUE retry. If both PUMP-FIRST and the
            // entire Jupiter ladder failed, take one more shot at PumpPortal
            // with bumped slippage (50% normal / 90% drain). PumpPortal's
            // pool="auto" router covers bonding curve + PumpSwap + Raydium,
            // so a tighter market might land here when Jupiter and the
            // initial PUMP-FIRST attempt couldn't.
            // V5.0.7311 — THIRD SELL BUILDER: Raydium's trade API, independent of
            // PumpPortal and Jupiter. Its v0 transactions carry a CU price, so they
            // are wrapped in the Helius Sender envelope and broadcast Helius Sender
            // first, then Jito / RPC. Tried after the Jupiter ladder, before the
            // PumpPortal rescue.
            if (sig == null) {
                try {
                    val rayPlan7311 = recalcSellPlanForProcessor(
                        ts = ts,
                        wallet = wallet,
                        processor = "RAYDIUM_SELL_7311",
                        requestedUiQty = confirmedSellUiQty,
                        sellTradeKey = sellTradeKey,
                        traderTag = "MEME",
                    )
                    if (rayPlan7311 != null && rayPlan7311.rawAmount > 0L && race8083?.sent != true) {
                        val raySlip7311 = com.lifecyclebot.engine.sell.SellSafetyPolicy.assertWithinCap(reason, emergencyDirectSlipBps7807(ts, reason) ?: if (isDrainExit) 2_500 else 500)
                        val sent8087 = raydiumSerialSell8083(ts, wallet, c, race8083, rayPlan7311, raySlip7311, fastLand7980, sellTradeKey, reason)
                        val landed7311 = sent8087?.signature
                        sig = landed7311
                        logRaydiumPending8087(sent8087, ts.mint)  // V5.0.8087 — landed only when chain-confirmed
                        if (landed7311 != null && sent8087?.confirmed == true) {
                            try {
                                PipelineHealthCollector.labelInc("RAYDIUM_SELL_LANDED_7311")
                                ForensicLogger.lifecycle("RAYDIUM_SELL_LANDED_7311", "mint=${ts.mint.take(10)} sig=${landed7311.take(16)} slipBps=$raySlip7311")
                            } catch (_: Throwable) {}
                            onLog("✅ RAYDIUM SELL landed (third builder, Helius-first sender): ${landed7311.take(16)}…", ts.mint)
                        }
                    }
                } catch (rayEx: Throwable) {
                    val safeRay = security.sanitiseForLog(rayEx.message ?: "raydium_failed")
                    try {
                        PipelineHealthCollector.labelInc("RAYDIUM_SELL_FAILED_7311")
                        ForensicLogger.lifecycle("RAYDIUM_SELL_FAILED_7311", "mint=${ts.mint.take(10)} err=${safeRay.take(160)}")
                    } catch (_: Throwable) {}
                    LiveTradeLogStore.log(
                        sellTradeKey, ts.mint, ts.symbol, "SELL",
                        LiveTradeLogStore.Phase.SELL_FAILED,
                        "RAYDIUM sell failed: ${safeRay.take(200)} — trying PumpPortal rescue",
                        traderTag = "MEME",
                    )
                }
            }

            if (sig == null) {
                val rescueSlip = emergencyDirectSlipBps7807(ts, reason)?.div(100)?.coerceIn(1, 50) ?: 5  // V5.9.1524 — 5% live sell cap; V5.0.7807 B4 emergency rung (<= 50%)
                val rescueJito = c.jitoEnabled
                val rescueTip = effectiveJitoTipLamports(c, urgent = fastLand7980)
                // V5.0.4102 — Wave B: skip Pump rescue if the mint is currently
                // in 60s Pump-direct suppression after 2x 0x1788 strikes. The
                // rescue will be re-attempted on a later tick once cooldown
                // elapses; the sell lease persists, so the position stays
                // intent-preserved.
                val pumpSuppressed = try {
                    com.lifecyclebot.engine.sell.ExitProviderHealth.isPumpDirectSuppressed(ts.mint)
                } catch (_: Throwable) { false }
                if (pumpSuppressed) {
                    LiveTradeLogStore.log(
                        sellTradeKey, ts.mint, ts.symbol, "SELL",
                        LiveTradeLogStore.Phase.SELL_ROUTE_SKIPPED,
                        "PUMP_RESCUE_SKIPPED — ${try { com.lifecyclebot.engine.sell.ExitProviderHealth.pumpSuppressionReason(ts.mint) } catch (_: Throwable) { "suppressed" }}.",
                        traderTag = "MEME",
                    )
                    try { ForensicLogger.lifecycle("PUMP_RESCUE_SKIPPED_SUPPRESSED", "mint=${ts.mint.take(10)} cause=${com.lifecyclebot.engine.sell.ExitProviderHealth.pumpSuppressionReason(ts.mint)}") } catch (_: Throwable) {}
                } else {
                sig = tryPumpPortalSell(
                    exitReason8168 = reason,
                    ts = ts,
                    wallet = wallet,
                    tokenUnits = recalcSellPlanForProcessor(
                        ts = ts,
                        wallet = wallet,
                        processor = if (isDrainExit) "PUMPPORTAL_EXIT_DRAIN_RESCUE" else "PUMPPORTAL_EXIT_RESCUE",
                        requestedUiQty = confirmedSellUiQty,
                        sellTradeKey = sellTradeKey,
                        traderTag = "MEME",
                    )?.rawAmount ?: return SellResult.FAILED_RETRYABLE,
                    slipPct = rescueSlip,
                    priorityFeeSol = if (fastLand7980) 0.0008 else 0.0003,
                    useJito = rescueJito,
                    jitoTipLamports = rescueTip,
                    sellTradeKey = sellTradeKey,
                    traderTag = "MEME",
                    labelTag = (if (isDrainExit) "EXIT-DRAIN-RESCUE" else "EXIT-RESCUE") + (if (emergencyDirectSlipBps7807(ts, reason) != null) "-EMERGENCY_7807" else ""),
                )
                // V5.0.4102 — successful Pump rescue clears the suppression for this mint.
                if (sig != null) {
                    try { com.lifecyclebot.engine.sell.ExitProviderHealth.recordPumpSellOk(ts.mint) }
                    catch (_: Throwable) {}
                }
                }  // end else (Pump rescue allowed branch)
            }

            // V5.0.8087 — a signed sell is never "no signature": an unresolved signed SELL for this mint is adopted.
            if (sig == null) sig = adoptUnresolvedSignedSell8087(ts.mint, sellTradeKey)
            if (sig == null) {
                // All in-line slippage tiers exhausted — re-throw to outer
                // catch so we get a classified route failure. V5.0.4029 keeps
                // this as non-closing/non-blocking ROUTE_FAILED_NO_SIGNATURE,
                // not a sell-finality fault and not a PendingSellQueue latch.
                throw lastBroadcastException ?: RuntimeException(
                    "NO_SIGNATURE: ${ts.symbol}: all providers exhausted without broadcast signature at ${broadcastSlipLadder.last()}bps")
            }

            // V5.9.478 — capture the final non-null quote (the one whose
            // broadcast actually landed) so downstream PnL maths and
            // logging don't trip Kotlin's nullable-receiver checks.
            // V5.9.1528 — finalQuote is NULL when the sell landed via the PUMP/
            // HELIUS direct route with no Jupiter quote (jupiterQuoteUnavailable).
            // It is used only for PnL-display fallback + cost-predictor learning,
            // both of which already prefer the real on-chain wallet delta. Guard
            // the two derefs rather than NPE on a perfectly good direct-route sell.
            val finalQuote: com.lifecyclebot.network.SwapQuote? = quote
            
            // V8391: no per-side volume fee. Canonical terminal net-profit settlement owns the fee. V5.0.8418: still none on sells (buy-side only).
            
            // Verify the signed sale before attributing any wallet movement to this position.
            var fullSellVerifiedSol: Long = -1L
            var verifierLanded = false
            var verifiedSellTruth6486: TradeVerifier.SellResult? = null
            run {
                if (sig.isBlank() || sig.startsWith("PHANTOM_")) return@run
                // V5.9.767 — drive SellJobRegistry state machine end-to-end.
                try { com.lifecyclebot.engine.sell.SellJobRegistry.transitionTo(ts.mint, com.lifecyclebot.engine.sell.SellJobStatus.VERIFYING) } catch (_: Throwable) {}
                val vsr = try {
                    TradeVerifier.verifySell(wallet, sig, ts.mint, timeoutMs = 60_000L)
                } catch (vfx: Throwable) {
                    LiveTradeLogStore.log(
                        sellTradeKey, ts.mint, ts.symbol, "SELL",
                        LiveTradeLogStore.Phase.WARNING,
                        "⚠ TradeVerifier(full-sell) threw: ${vfx.message?.take(60)}",
                        sig = sig, traderTag = "MEME",
                    )
                    null
                }
                when (vsr?.outcome) {
                    TradeVerifier.Outcome.LANDED -> {
                        fullSellVerifiedSol = vsr.solReceivedLamports
                        verifierLanded = true
                        verifiedSellTruth6486 = vsr
                        LiveTradeLogStore.log(
                            sellTradeKey, ts.mint, ts.symbol, "SELL",
                            LiveTradeLogStore.Phase.SELL_TX_PARSE_OK,
                            "✅ FULL SELL LANDED: rawConsumed=${vsr.rawTokenConsumed} ui=${vsr.uiTokenConsumed.fmt(4)} solReceived=${vsr.solReceivedLamports} lam${if (vsr.tokenAccountClosedFullExit) " (ATA closed)" else ""}",
                            sig = sig, tokenAmount = vsr.uiTokenConsumed, traderTag = "MEME",
                        )
                        if (vsr.tokenAccountClosedFullExit) {
                            try {
                                HostWalletTokenTracker.recordAuthoritativeTxParseClose(
                                    ts.mint, ts.symbol, sig,
                                    "SELL_TX_PARSE_OK_FULL_EXIT_TOKEN_CONSUMED_ATA_CLOSED_SOL_RETURNED"
                                )
                            } catch (_: Throwable) {}
                        }
                        // V5.9.767 — terminal LANDED state. Idempotent; reconciler
                        // also calls markLanded when on-chain balance reaches zero.
                        try { com.lifecyclebot.engine.sell.SellJobRegistry.markLanded(ts.mint, sig) } catch (_: Throwable) {}
                        // V5.0.6405 §5/§7/§4/§1+§2 — full-exit canonical wire.
                        try {
                            val positionGen = ts.position.entryTime.takeIf { it > 0L } ?: 0L
                            val soldRaw = vsr.rawTokenConsumed
                            val recovered = java.math.BigInteger.valueOf(vsr.solReceivedLamports)
                            val walletAddr = try { wallet.publicKeyB58 } catch (_: Throwable) { "" }
                            if (soldRaw.signum() > 0 && positionGen > 0L) {
                                com.lifecyclebot.engine.truth.DecimalIntegrityAuthority6405
                                    .recordSoldRaw(ts.mint, positionGen, soldRaw)
                            }
                            com.lifecyclebot.engine.truth.CanonicalEventStream6405.append(
                                wallet = walletAddr,
                                mint = ts.mint,
                                positionGeneration = positionGen,
                                type = com.lifecyclebot.engine.truth
                                    .CanonicalEventStream6405.Type.SELL_VERIFIED,
                                rawQty = soldRaw,
                                lamports = recovered,
                                source = "FULL_SELL_TX_PARSE_OK",
                                note = "sig=${sig.take(16)} fullExit=${vsr.tokenAccountClosedFullExit}",
                            )
                            com.lifecyclebot.engine.truth.PortfolioStore6405.appendEvent(
                                wallet = walletAddr,
                                mint = ts.mint,
                                positionGeneration = positionGen,
                                kind = "SELL_VERIFIED",
                                rawQty = soldRaw,
                                lamports = recovered,
                                source = "FULL_SELL_TX_PARSE_OK",
                                note = "sig=${sig}",
                            )
                            if (vsr.tokenAccountClosedFullExit) {
                                com.lifecyclebot.engine.truth.TerminalFinalityAuthority6405
                                    .markTerminal(
                                        ts.mint, positionGen,
                                        com.lifecyclebot.engine.truth
                                            .TerminalFinalityAuthority6405.Terminal.CLOSED_FULL_EXIT,
                                        "FULL_SELL_ATA_CLOSED",
                                    )
                                com.lifecyclebot.engine.truth.PositionGenerationBridge6405
                                    .clear(ts.mint)
                                com.lifecyclebot.engine.truth.CheckpointRecoveryAuthority6405
                                    .retire(walletAddr, ts.mint, positionGen)
                            }
                        } catch (_: Throwable) {}
                    }
                    TradeVerifier.Outcome.FAILED_CONFIRMED -> {
                        LiveTradeLogStore.log(
                            sellTradeKey, ts.mint, ts.symbol, "SELL",
                            LiveTradeLogStore.Phase.SELL_FAILED_CONFIRMED,
                            "🚨 FULL SELL FAILED_CONFIRMED: meta.err=${vsr.txErr}",
                            sig = sig, traderTag = "MEME",
                        )
                        // V5.9.767 — terminal FAILED_FINAL state.
                        try { com.lifecyclebot.engine.sell.SellJobRegistry.transitionTo(ts.mint, com.lifecyclebot.engine.sell.SellJobStatus.FAILED_FINAL) } catch (_: Throwable) {}
                        // V5.9.968 — z43-F SellFailureHistory record (was file-dead).
                        // Operator spec: caller MUST consult before retry; if last
                        // entry is TX_PARSE_OK_BUT_ROUTE_FAILED do not retry blindly.
                        try {
                            com.lifecyclebot.engine.sell.SellFailureHistory.record(
                                mint = ts.mint,
                                symbol = ts.symbol,
                                kind = com.lifecyclebot.engine.sell.SellFailureHistory.Kind.ROUTE_FAILED_AFTER_BROADCAST,
                                reason = "FAILED_CONFIRMED: meta.err=${vsr.txErr}",
                                sig = sig,
                            )
                        } catch (_: Throwable) {}
                        TradeVerifier.endSell(ts.mint)
                        throw RuntimeException("Sell failed on-chain: ${vsr.txErr}")
                    }
                    TradeVerifier.Outcome.INCONCLUSIVE_PENDING,
                    TradeVerifier.Outcome.VERIFICATION_ERROR -> {
                        LiveTradeLogStore.log(
                            sellTradeKey, ts.mint, ts.symbol, "SELL",
                            LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
                            "FULL SELL RECEIPT PENDING — reconcile this signature before any further sale",
                            sig = sig, traderTag = "MEME",
                        )
                    }
                    null -> {}
                }
            }
            
            // An unresolved signature owns this sale. Wallet tokens can belong to a
            // manual purchase of the same mint. A second sell requires a proven
            // remainder on this position after the original receipt is settled.
            if (!verifierLanded) {
                com.lifecyclebot.engine.sell.CloseLease.recordRetry(ts.mint, "FULL_SELL_RECEIPT_PENDING")
                com.lifecyclebot.engine.sell.SellReconciler.requestUrgentTick("FULL_SELL_RECEIPT_PENDING")
                return SellResult.FAILED_RETRYABLE
            }

            val price   = getActualPrice(ts)
            // V5.9.196: Use actual on-chain SOL balance delta for PnL, not the quoted estimate.
            // Jupiter quote.outAmount is estimated output before MEV/slippage. We read the
            // live SOL balance (after awaitConfirmation confirmed the tx) and diff against the
            // pre-sell walletSol to get the actual SOL received into the connected wallet.
            // V5.9.495x — operator triage 06 May 2026 (Trade Journal screenshot):
            // pippin capital_recovery_90.0x recorded +100277.7% / +A$ 4,485.12 — a
            // false journal entry. Root cause: when the post-sell SOL delta
            // came back ≤ 0.001 (chain didn't settle, or RPC lag, or fees ate
            // it), the fallback used `finalQuote.outAmount` — Jupiter's
            // PRE-trade estimate — which on illiquid pumped tokens is
            // wildly inflated. Same path produced -100% HKF3ZGpx losses
            // (sell broadcast but no SOL came back → 0 delta → quote
            // inflated → eventual subtraction → -100%).
            // Fix: retry SOL balance read 5×3s with backoff. If we still
            // see no delta, write a SCRATCH entry (solBack = costSol, 0%
            // PnL) instead of credulously trusting the inflated quote.
            val solBack: Double = if (fullSellVerifiedSol > 0L) {
                // V5.9.495z — when TradeVerifier proved the on-chain SOL
                // delta on this same sig, use that as the authoritative
                // value. Bypasses the SOL-balance-poll race that produced
                // the +100277% pippin / -100% HKF3ZGpx phantom journal
                // entries. Operator: "I still want the sell verified and
                // that the tokens clear the wallet and return the sol".
                val verifiedSol = fullSellVerifiedSol / 1_000_000_000.0
                onLog("📊 SELL PnL (verifier): received=${verifiedSol.fmt(6)} SOL (tx-parse authoritative)", tradeId.mint)
                verifiedSol
            } else sellReceiptProceeds8418(wallet, sig, ts, sellTradeKey) ?: return SellResult.FAILED_RETRYABLE  // V5.0.8418 — this sell's own receipt, never a wallet-balance delta
            val terminalAcct = liveSellAccountingAuthority(ts, pos.costSol, solBack, reason, "liveSell.terminal")
            pnl = terminalAcct.pnlSol
            pnlP = terminalAcct.pnlPct
            val netPnl = terminalAcct.netPnlSol
            val feeSol = terminalAcct.feeSol
            val finalSellReason = run {
                val rU = reason.uppercase()
                val stopLike = rU.contains("STOP") || rU.contains("STRICT_SL") || rU.contains("HARD_FLOOR")
                val configuredStop = Regex("-?\\d+").find(rU)?.value?.toDoubleOrNull()?.let { kotlin.math.abs(it) } ?: 10.0
                val catastrophicAllowance = -(configuredStop + 20.0).coerceAtLeast(30.0)
                if (stopLike && pnlP <= catastrophicAllowance) {
                    try { ForensicLogger.lifecycle("STOP_LOSS_OVERRUN_CATASTROPHIC", "mint=${ts.mint.take(10)} symbol=${ts.symbol} originalReason=$reason pnl=${pnlP.fmt(2)} configuredStop=${configuredStop.fmt(1)} action=journal_catastrophic_not_normal_sl") } catch (_: Throwable) {}
                    "CATASTROPHIC_STOP_LOSS_OVERRUN_${pnlP.toInt()}pct_FROM_${reason}"
                } else reason
            }

            // V5.0.6344 — CANONICAL PnL CONDUIT (shadow enforcement).
            // Route the finalized sell through [RealizedPnlConduit6344]
            // which looks up the immutable buy lot from [FillLotLedger6344]
            // and delegates to [CanonicalPnLAuthority6343]. In this push
            // the conduit is authoritative for its own return value but
            // does NOT block the sell path if the classic inline pnl
            // disagrees. Divergences are logged via
            // CANONICAL_PNL_DIVERGENCE_6344 for forensic replay.
            try {
                // V5.0.6386 — SUBSTRATE-FIRST READ (directive Section 6: "Remove
                // CanonicalBuyFillRegistry from realised PnL"). Prefer the new
                // immutable FillLotLedger6386 for cost-basis attribution; fall
                // back to the legacy registry only if no substrate lot exists
                // yet (e.g. old open positions that pre-date the migration).
                val substrateAgg = try {
                    com.lifecyclebot.engine.truth.FillLotLedger6386.aggregatedFillForMint(ts.mint)
                } catch (_: Throwable) { null }
                val buyFill6344 = com.lifecyclebot.engine.CanonicalBuyFillRegistry.get(ts.mint)
                val entryPriceSolResolved: Double
                val decimalsResolved: Int
                val buyTxSigResolved: String
                if (substrateAgg != null && substrateAgg.lotCount > 0) {
                    entryPriceSolResolved = substrateAgg.vwEntrySolPerToken
                    decimalsResolved = buyFill6344?.decimals ?: 9  // decimals travel with the legacy record for now
                    buyTxSigResolved = buyFill6344?.buySignature ?: ""
                    try { PipelineHealthCollector.labelInc("REALIZED_PNL_COST_BASIS_SOURCE_6386_SUBSTRATE") } catch (_: Throwable) {}
                } else {
                    entryPriceSolResolved = buyFill6344?.entryPriceSol ?: 0.0
                    decimalsResolved = buyFill6344?.decimals ?: 9
                    buyTxSigResolved = buyFill6344?.buySignature ?: ""
                    try { PipelineHealthCollector.labelInc("REALIZED_PNL_COST_BASIS_SOURCE_6386_LEGACY_FALLBACK") } catch (_: Throwable) {}
                }
                val conduitResult6344 = com.lifecyclebot.engine.RealizedPnlConduit6344.finalize(
                    walletAddress = wallet.publicKeyB58,
                    mintAddress = ts.mint,
                    buyTxSig = buyTxSigResolved,
                    sellTxSig = sig,
                    soldQty = TokenQuantity.of(pos.qtyToken),
                    proceedsSol = SolAmount.of(solBack),
                    feeSol = SolAmount.of(feeSol),
                    proofSource = "LIVE_FINALIZED",
                    fallbackEntryCostSol = SolAmount.of(pos.costSol),
                    fallbackEntryQty = TokenQuantity.of(pos.qtyToken),
                    fallbackEntryPriceSol = PriceSolPerToken.of(entryPriceSolResolved),
                    fallbackTokenDecimals = decimalsResolved,
                )
                if (!conduitResult6344.canonical) {
                    ForensicLogger.lifecycle(
                        "CANONICAL_PNL_QUARANTINED_6344",
                        "mint=${ts.mint.take(10)} sym=${ts.symbol} " +
                            "reasons=${conduitResult6344.quarantineReasons.joinToString("|")} " +
                            "classicPnl=${"%.6f".format(pnl)} action=shadow_no_block",
                    )
                }
            } catch (e: Throwable) {
                try {
                    PipelineHealthCollector.labelInc("CANONICAL_PNL_CONDUIT_EXCEPTION_6344")
                    ErrorLogger.warn("Executor", "RealizedPnlConduit6344 threw (non-fatal): ${e.message}")
                } catch (_: Throwable) {}
            }

            // V5.9.357 — feed real Jupiter quote-vs-realized slip into
            // ExecutionCostPredictorAI so its per-liquidity-band history
            // finally accumulates samples. quote.outAmount = optimistic
            // estimate; solBack = actual SOL received post-fees/MEV.
            try {
                val quotedSol = (finalQuote?.outAmount ?: 0L) / 1_000_000_000.0
                if (quotedSol > 0.0 && solBack > 0.0) {
                    val liqUsd = ts.lastLiquidityUsd
                    com.lifecyclebot.v3.scoring.ExecutionCostPredictorAI.learn(
                        liqUsd = liqUsd,
                        quotedPxUsd = quotedSol,
                        realizedPxUsd = solBack,
                    )
                    // V5.0.4161 — slippage violation alarm: when realized
                    // SOL is >20% worse than quoted, log EXECUTION_SLIPPAGE_VIOLATION
                    // so the catastrophic-fill failure mode is visible in
                    // telemetry. Observability only — no control-flow change.
                    com.lifecyclebot.engine.ExecutionHealthGuard.recordSlippageOutcome(
                        mint = ts.mint,
                        symbol = ts.symbol,
                        quotedSol = quotedSol,
                        realizedSol = solBack,
                        reason = reason,
                    )
                }
            } catch (_: Exception) {}


            // V5.9.72: clear retry counters on a genuine successful swap so
            // the mint starts fresh next time.
            zeroBalanceRetries.remove(ts.mint)
            zeroBalanceRetries.remove(ts.mint + "_broadcast")
            
            onLog("📊 SELL DEBUG: solBack=${solBack.fmt(6)} | costSol=${pos.costSol.fmt(6)} | pnl=${pnl.fmt(6)} | pnlPct=${pnlP.fmtPct()}", tradeId.mint)

            // V5.9.495z43 operator spec item E — record sell signature +
            // schedule a reconciler pass after every confirmed sell so the
            // host_tracker.last_sell_signature stops being "" forever.
            try {
                com.lifecyclebot.engine.sell.LiveWalletReconciler.recordSellSignature(ts.mint, sig)
                com.lifecyclebot.engine.sell.LiveWalletReconciler.reconcileNow(wallet, "sell_confirmed_${ts.mint.take(6)}")
            } catch (_: Throwable) { /* fail-soft */ }


            // V5.9.495z39 — operator spec items 4 / 8 / 9 wiring.
            // Now that solBack/feeSol/netPnl are known, emit the canonical
            // SELL_LANDED forensics row with chain-confirmed proportional
            // cost-basis PnL. Belt-and-braces with the existing journal —
            // this row uses the new field names the operator asked for.
            try {
                val txSellTruth6486 = verifiedSellTruth6486
                val entryMetaFinal = com.lifecyclebot.engine.TokenLifecycleTracker.getEntryMetadata(ts.mint)
                val decFinal = txSellTruth6486?.decimals
                    ?: entryMetaFinal?.entryDecimals
                    ?: getTokenDecimals(ts)
                // V5.0.7362 — exact raw qty. The lossy Double walletVerifiedQty
                // fallback produced TOKEN_DELTA_EXCEEDS_PREVIOUS_QTY on a landed
                // sell. Prefer the live canonical position's BigInteger remainder
                // (same scale as this sell), paired with its remaining cost so the
                // proportional basis stays on one unit of account.
                val canon7362 = liveCanonicalOpen7362(ts.mint)?.takeIf {
                    val cost7362 = it.entryCostSol - it.soldCostBasisSol
                    it.remainingQtyRaw.signum() > 0 && it.quantityScale == decFinal && cost7362.isFinite() && cost7362 > 0.0
                }
                if (canon7362 != null) try { PipelineHealthCollector.labelInc("LIVE_SELL_ENTRY_RAW_FROM_CANONICAL_7362") } catch (_: Throwable) {}
                val entrySolSpentFinal = canon7362?.let { it.entryCostSol - it.soldCostBasisSol }
                    ?: entryMetaFinal?.entrySolSpent
                    ?.takeIf { it > 0.0 }
                    ?: com.lifecyclebot.engine.CanonicalBuyFillRegistry.get(ts.mint)?.solSpentNet
                    ?: pos.costSol
                val entryTokenRawFinal = canon7362?.remainingQtyRaw
                    ?: entryMetaFinal?.entryTokenRawConfirmed
                    ?.takeIf { it.signum() > 0 }
                    ?: com.lifecyclebot.engine.CanonicalBuyFillRegistry.get(ts.mint)?.let { fill ->
                        java.math.BigDecimal(fill.walletVerifiedQty).movePointRight(fill.decimals).toBigInteger()
                    }
                    ?: java.math.BigDecimal(pos.qtyToken).movePointRight(decFinal).toBigInteger()
                        .max(java.math.BigInteger.ONE)
                val preTokenRawFinal = txSellTruth6486?.preTokenRaw7835
                val postTokenRawFinal = txSellTruth6486?.postTokenRaw7835
                if (preTokenRawFinal == null || postTokenRawFinal == null) {
                    PipelineHealthCollector.labelInc("SELL_FINALITY_MISSING_TX_QUANTITIES_7835")
                    return SellResult.FAILED_RETRYABLE
                }
                val intentFinal = com.lifecyclebot.engine.sell.SellIntent.build(
                    mint = ts.mint,
                    symbol = ts.symbol,
                    reason = com.lifecyclebot.engine.sell.SellReasonClassifier.fullExitFromString(finalSellReason),
                    trigger = finalSellReason,
                    requestedFractionBps = 10_000,
                    confirmedWalletRaw = preTokenRawFinal.min(entryTokenRawFinal),
                    decimals = decFinal,
                    slippageBps = 0,
                    emergencyDrain = true,
                    entrySolSpent = entrySolSpentFinal.coerceAtLeast(0.0),
                    entryTokenRaw = entryTokenRawFinal,
                )
                val finality = com.lifecyclebot.engine.sell.SellFinalizationCoordinator.finalize(
                    intent = intentFinal,
                    preTokenBalanceRaw = preTokenRawFinal,
                    postTokenBalanceRaw = postTokenRawFinal,
                    walletPollRaw = postTokenRawFinal,
                    solReceivedLamports = txSellTruth6486?.solReceivedLamports
                        ?: (solBack * 1_000_000_000.0).toLong().coerceAtLeast(0L),
                    sellSolReceived = txSellTruth6486?.solReceivedLamports
                        ?.toDouble()?.div(1_000_000_000.0) ?: solBack,
                    feesSol = feeSol,
                    decimals = decFinal,
                    slippageUsedBps = 0,
                    sellSig = sig,
                    traderTag = "MEME",
                    receiptCapture8527 = nativeCompletion8527,
                )
                if (finality.pendingRetry) return SellResult.FAILED_RETRYABLE
            } catch (e: Throwable) {
                com.lifecyclebot.engine.ErrorLogger.warn("Executor",
                    "SellFinalizationCoordinator [final] threw (non-fatal): ${e.message}")
            }

            // ═══ V5.9.1530 — ATOMIC SELL_FINALIZE (close authority at the source) ═══
            // Runs HERE, inside the confirmed-sell block where sig/solBack/feeSol/pnl are
            // all live, so a confirmed LIVE sell NEVER leaves the close ledger unstamped.
            // Fresh Helius balance → dust/realized math → FULL ledger stamp → tracker
            // CLOSED → drop sell job → unlock any recovery lock → EXEC_LIVE_SELL_OK →
            // SELL_FINALIZED. Wrapped so a finalize hiccup can never throw the sell path.
            run {
                val fSig = closeAuthoritySig ?: ""
                if (fSig.isNotBlank()) {
                    try {
                        ForensicLogger.lifecycle("SELL_FINALIZE_START", "mint=${ts.mint.take(12)} sig=${fSig.take(16)}")
                        val (postUi, postDec) = try {
                            val bal = wallet.getTokenAccountsWithDecimalsBounded()[ts.mint]
                            (bal?.first ?: 0.0) to (bal?.second ?: 9)
                        } catch (_: Throwable) { 0.0 to 9 }
                        val postRaw = try { java.math.BigDecimal(postUi).movePointRight(postDec).toLong() } catch (_: Throwable) { 0L }
                        ForensicLogger.lifecycle("SELL_FINALIZE_BALANCE", "mint=${ts.mint.take(12)} pre=$tokenUnits post=$postRaw dust=$postUi")
                        val pnlPctInt = try { pnlP.toInt() } catch (_: Throwable) { 0 }
                        // Canonical position/economic/finality mutation already committed
                        // by SellFinalizationCoordinator from tx-meta truth.
                        val cid = com.lifecyclebot.engine.PositionCloseLedger.markClosedFull(
                            mint = ts.mint, reason = finalSellReason, pnlPct = pnlPctInt, sellSig = fSig,
                            soldQtyRaw = tokenUnits, remainingQtyRaw = postRaw, dustAmount = postUi,
                            realizedSol = solBack, realizedPnl = pnl, source = "HELIUS",
                            mode = "LIVE",
            )
                        try { HostWalletTokenTracker.recordSellConfirmed(ts.mint, ts.symbol, price, pnlP, finalSellReason) } catch (_: Throwable) {}
                        try { com.lifecyclebot.engine.sell.SellJobRegistry.markLanded(ts.mint, fSig) } catch (_: Throwable) {}
                        try { com.lifecyclebot.engine.sell.RecoveryLockTracker.forceUnlock(ts.mint) } catch (_: Throwable) {}
                        try { ForensicLogger.exec("LIVE_SELL_OK", ts.symbol, "sig=${fSig.take(16)} pnlSol=${"%.4f".format(pnl)} reason=$finalSellReason") } catch (_: Throwable) {}
                        ForensicLogger.lifecycle("SELL_FINALIZED", "mint=${ts.mint.take(12)} sig=${fSig.take(16)} closed=true dust=$postUi source=HELIUS closeId=$cid")
                    } catch (finEx: Throwable) {
                        try {
                            ForensicLogger.lifecycle("SELL_FINALITY_PENDING_RETRY", "mint=${ts.mint.take(12)} sig=${fSig.take(16)} reason=FINALIZE_EXCEPTION_${finEx.javaClass.simpleName} action=no_degraded_close_no_live_sell_ok")
                            com.lifecyclebot.engine.sell.CloseLease.recordRetry(ts.mint, "SELL_FINALITY_PENDING_RETRY_FINALIZE_EXCEPTION")
                            com.lifecyclebot.engine.sell.SellReconciler.requestUrgentTick("SELL_FINALITY_PENDING_RETRY_FINALIZE_EXCEPTION")
                        } catch (_: Throwable) {}
                        return SellResult.FAILED_RETRYABLE
                    }
                }
            }

            val trade = LiveTerminalJournal9325.create(
                mint = ts.mint,
                position = pos,
                proceedsSol = solBack,
                exitPrice = price,
                atMs = System.currentTimeMillis(),
                reason = finalSellReason,
                pnlSol = pnl,
                pnlPct = pnlP,
                signature = sig,
                feesSol = feeSol,
                netPnlSol = netPnl,
                capture = nativeCompletion8527,
            )
            recordTrade(ts, trade)
            security.recordTrade(trade)
            
            // Do not clear a PAPER projection when closing a LIVE position.
            // V5.9.385 — live-path close: release the scanner eviction guard.
            try {
                com.lifecyclebot.engine.GlobalTradeRegistry.closePosition(tradeId.mint)
            } catch (_: Exception) { /* non-critical */ }
            try { com.lifecyclebot.v4.meta.PortfolioHeatAI.removePosition(tradeId.mint) } catch (_: Throwable) {}

            SmartSizer.recordTrade(netPnl > 0, isPaperMode = false)
            LiveSafetyCircuitBreaker.recordTradeResult(netPnl)  // V5.9.105 session drawdown halt

            // V5.9.399 / V5.9.428 — treasury split (live-mode mirror of paperSell).
            // Live can't retroactively deduct from the on-chain wallet (SOL
            // already returned by Jupiter at full value); this is bookkeeping
            // only until an on-chain transfer to a dedicated treasury wallet
            // is wired up. Meme wins → 30%. Treasury scalps → 100%. Losing
            // sells contribute nothing.
            if (pnl > 0) {
                try {
                    if (ts.position.isTreasuryPosition || ts.position.tradingMode == "TREASURY") {
                        TreasuryManager.contributeFullyFromTreasuryScalp(pnl, WalletManager.lastKnownSolPrice)
                    } else {
                        TreasuryManager.contributeFromMemeSell(pnl, WalletManager.lastKnownSolPrice)
                    }
                } catch (e: Exception) {
                    ErrorLogger.debug("Executor", "Treasury split error (live): ${e.message}")
                }
            }
            
            if (pnl > 0) {
                try {
                    val drawdownPct = SmartSizer.getCurrentDrawdownPct(isPaper = false)
                    val allocation = AutoCompoundEngine.processWin(pnl, drawdownPct)
                    
                    if (allocation.toTreasury > 0) {
                        com.lifecyclebot.v3.scoring.CashGenerationAI.addToTreasury(allocation.toTreasury, isPaper = false)
                    }
                    
                    val solPrice = WalletManager.lastKnownSolPrice
                    TreasuryManager.lockRealizedProfit(allocation.toTreasury, solPrice)
                    
                    ErrorLogger.info("Executor", "🔄 AUTO-COMPOUND [LIVE]: ${pnl.fmt(4)} SOL profit → " +
                        "Treasury: ${allocation.toTreasury.fmt(3)} | " +
                        "Compound: ${allocation.toCompound.fmt(3)} | " +
                        "Wallet: ${allocation.toWallet.fmt(3)} | " +
                        "Size mult: ${allocation.newSizeMultiplier.fmt(2)}x")
                } catch (e: Exception) {
                    ErrorLogger.debug("Executor", "AutoCompound error (live): ${e.message}")
                    val solPrice = WalletManager.lastKnownSolPrice
                    // V5.9.225: Use conservative 20% treasury fraction on AutoCompound failure (was full pnl — over-counted)
                    TreasuryManager.lockRealizedProfit(pnl * 0.20, solPrice)
                }
            }

            onLog("✅ LIVE SELL COMPLETE @ ${price.fmt()} | $finalSellReason | pnl ${pnl.fmt(4)} SOL " +
                  "(${pnlP.fmtPct()}) | sig=${sig.take(16)}…", ts.mint)
            onNotify("✅ Live Sell",
                "${ts.symbol}  $finalSellReason  PnL ${pnlP.fmtPct()}",
                com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
            
            TradeAlerts.onSell(cfg(), ts.symbol, pnl, pnlP, finalSellReason, isPaper = false)
            
            if (pnlP >= 20.0) {
                TradeAlerts.onBigWin(cfg(), ts.symbol, pnl, pnlP, isPaper = false)
            }
            
            val emoji = if (pnlP >= 0) "✅" else "📉"
            onToast("$emoji LIVE SELL: ${ts.symbol}\nPnL: ${pnlP.fmtPct()} (${pnl.fmt(4)} SOL)")

        } catch (e: Exception) {
            val safe = security.sanitiseForLog(e.message ?: "unknown")
            onLog("SELL EXCEPTION: ${e.javaClass.simpleName} | ${safe}", tradeId.mint)
            onLog("   Stack: ${e.stackTrace.take(3).joinToString(" → ") { "${it.fileName}:${it.lineNumber}" }}", tradeId.mint)
            
            // V5.9.72 CRITICAL FIX: broadcast failures do NOT mean the tokens
            // are gone or the sell happened. Previously this silently closed
            // the position after 5 exceptions and returned CONFIRMED, even
            // though NO successful signature ever existed. Tokens stayed in
            // wallet, bot forgot them. Now: always return FAILED_RETRYABLE so
            // the position stays open and the next tick gets another chance.
            val broadcastRetries = zeroBalanceRetries.merge(ts.mint + "_broadcast", 1) { old, _ -> old + 1 } ?: 1

            // V5.9.468 — CRITICAL FORENSICS FIX (operator-reported sell silent-kill).
            //
            // Operator screenshot showed SELL_QUOTE_OK firing repeatedly with
            // no SELL_TX_BUILT / SELL_BROADCAST / SELL_FAILED phase ever
            // logged after it — only a toast 'SELL FAILED: Normie (attempt 3)'.
            // Root cause: this catch handles every post-quote failure (Jupiter
            // build-tx / sign / Ultra execute / RFQ-only-path / awaitConfirm)
            // but only emitted onLog + onToast, never a LiveTradeLogStore phase.
            // The forensics tile therefore froze at SELL_QUOTE_OK and the user
            // had no way to see WHY the sell died. Real silent-kill bug.
            //
            // Now: every post-quote failure surfaces a SELL_FAILED phase with
            // the exception class + sanitised message so the forensics card
            // ALWAYS terminates in a visible failure reason. The bot still
            // returns FAILED_RETRYABLE (position stays open, no fake CONFIRMED)
            // — only the visibility was missing.
            //
            // We also extract whether the failure was likely a Jupiter API
            // build/execute failure vs an RPC simulation failure vs a rent /
            // insufficient-funds failure, so the user can immediately see
            // the class of problem.
            // V5.0.3795 — use the canonical route classifier here too. The old
            // hand-written `failureClass` missed NO_SIGNATURE/all-provider-exhausted
            // and collapsed it to BROADCAST_FAILED, which returned FAILED_RETRYABLE.
            // doSell() then queued PendingSellQueue while requestSell() kept the
            // CloseLease, producing LIVE_SELL_NO_FINALITY: noSig>0 + blocking lease.
            val routeCls = com.lifecyclebot.engine.sell.SellRouteErrorClassifier.classify(safe)
            val routePolicy = com.lifecyclebot.engine.sell.SellRouteErrorClassifier.retryPolicy(routeCls, broadcastRetries, retryScheduled = false)
            if (routePolicy.requireVenueReResolution) {
                try { com.lifecyclebot.engine.sell.MemeVenueRouter.markPumpRouteInvalid(ts.mint) } catch (_: Throwable) {}
            }
            val failureClass = routeCls.name
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_FAILED,
                "$failureClass — ${e.javaClass.simpleName}: ${safe.take(120)} (attempt $broadcastRetries)",
                traderTag = "MEME",
            )
            ErrorLogger.warn("Executor", "SELL POST-QUOTE FAILURE: ${ts.symbol} class=$failureClass " +
                "exc=${e.javaClass.simpleName} msg=${safe.take(80)} retry=$broadcastRetries")

            if (!closeAuthoritySig.isNullOrBlank()) {
                try {
                    com.lifecyclebot.engine.sell.LivePositionCloseAuthority.markClosingUnknown(
                        ts.mint,
                        ts.symbol ?: "?",
                        "POST_BROADCAST_VERIFY_FAILED:$failureClass",
                        closeAuthoritySig,
                    )
                } catch (_: Throwable) {}
                try { PendingSellQueue.remove(ts.mint) } catch (_: Throwable) {}
                try { ForensicLogger.lifecycle("SELL_RETRY_SUPPRESSED_BROADCAST_PENDING_PROOF", "mint=${ts.mint.take(10)} symbol=${ts.symbol} failureClass=$failureClass sig=${closeAuthoritySig?.take(12)}") } catch (_: Throwable) {}
                return SellResult.WAITING_BALANCE_PROOF
            }

            if (broadcastRetries >= 5 && broadcastRetries % 5 == 0) {
                // Louder notification every 5 consecutive failures — but we
                // still don't close. User decides when to give up.
                onLog("🚨 SELL BROADCAST STUCK: ${ts.symbol} — $broadcastRetries consecutive " +
                      "broadcast failures. Tokens still in wallet. Position remains OPEN.", tradeId.mint)
                onNotify("🚨 Sell Stuck",
                    "${ts.symbol}: $broadcastRetries broadcast attempts failed ($failureClass). " +
                    "Tokens remain. Retry continues; clear manually if you want to stop.",
                    com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
                ErrorLogger.warn("Executor", "SELL BROADCAST STUCK: ${ts.symbol} after $broadcastRetries retries — " +
                    "position kept OPEN, no fake CONFIRMED.")
            }

            onNotify("Sell Failed",
                "${ts.symbol}: $failureClass — ${safe.take(80)} (retry $broadcastRetries)",
                com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
            onToast("SELL FAILED: ${ts.symbol} ($failureClass · attempt $broadcastRetries)")

            if (routeCls == com.lifecyclebot.engine.sell.SellRouteErrorClassifier.Class.NO_SIGNATURE) {
                val pnlNowForUnsellable = try {
                    val pxNowUnsellable = getActualPrice(ts)
                    if (pos.entryPrice > 0.0 && pxNowUnsellable > 0.0) ((pxNowUnsellable - pos.entryPrice) / pos.entryPrice) * 100.0 else 0.0
                } catch (_: Throwable) { 0.0 }
                val hardLossExit = reason.uppercase().let { rr -> rr.contains("STRICT_SL") || rr.contains("CATASTROPHE") || rr.contains("HARD_FLOOR") || rr.contains("STOP_LOSS") }
                if (hardLossExit && pnlNowForUnsellable <= -30.0) {
                    try { PipelineHealthCollector.labelInc("RUG_UNSELLABLE_ROUTE_GONE") } catch (_: Throwable) {}
                    try { PipelineHealthCollector.labelInc("STOP_FAILED_UNSELLABLE") } catch (_: Throwable) {}
                    try { RugMintBlacklist.recordClose(ts.mint, pnlNowForUnsellable, System.currentTimeMillis() - pos.entryTime) } catch (_: Throwable) {}
                    try { ForensicLogger.lifecycle("RUG_UNSELLABLE_ROUTE_GONE", "mint=${ts.mint.take(10)} symbol=${ts.symbol} pnl=${"%.1f".format(pnlNowForUnsellable)} reason=$reason failure=${safe.take(96)}") } catch (_: Throwable) {}
                }
                try { PendingSellQueue.remove(ts.mint) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.sell.CloseLease.release(ts.mint, "ROUTE_FAILED_${routeCls.name}_NO_BLOCKING_RETRY") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.HostWalletTokenTracker.clearSellInFlight(ts.mint, "ROUTE_FAILED_${routeCls.name}_NO_BLOCKING_RETRY") } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.sell.SellFailureHistory.record(
                    mint = ts.mint,
                    symbol = ts.symbol,
                    kind = com.lifecyclebot.engine.sell.SellFailureHistory.Kind.ROUTE_FAILED_NO_SIGNATURE,
                    reason = "${routeCls.name}: ${safe.take(120)}",
                    sig = null,
                ) } catch (_: Throwable) {}
                try { com.lifecyclebot.engine.sell.SellForensics.inc(
                    com.lifecyclebot.engine.sell.SellForensics.EXEC_LIVE_SELL_ROUTE_FAILED_NO_SIGNATURE,
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} class=${routeCls.name} action=release_no_queue") } catch (_: Throwable) {}
                // V5.0.7310 — a held position whose exit produced no signature.
                try { com.lifecyclebot.engine.sell.ExitProviderHealth.noteExitFailure(ts.mint) } catch (_: Throwable) {}
                // V5.0.9465 — releasing a no-signature route must not lose an ordinary exit's next wake.
                // No lease or PendingSellQueue entry is retained; the timer is bound to this exact lot/runtime.
                // A signature in either finality owner means verification owns it, never another submission here.
                try {
                    val signatureMayLand9465 = !closeAuthoritySig.isNullOrBlank() ||
                        com.lifecyclebot.network.SignedTxLedger8085.unresolvedFor(ts.mint, "SELL") != null ||
                        TradeVerifier.activeSellSig(ts.mint) != null
                    com.lifecyclebot.engine.sell.NoSignatureLease8315.retryUnsubmitted9465(
                        ts.mint, pos, reason, routeGeneration9465, signatureMayLand9465)
                } catch (_: Throwable) {}
                return SellResult.ROUTE_FAILED_NO_SIGNATURE
            }
            try { com.lifecyclebot.engine.sell.ExitProviderHealth.noteExitFailure(ts.mint) } catch (_: Throwable) {}
            return SellResult.FAILED_RETRYABLE
        }

        val exitPrice = getActualPrice(ts)
        
        val holdTimeMins = (System.currentTimeMillis() - pos.entryTime) / 60_000.0
        
        val maxGainPctLive = if (pos.entryPrice > 0 && pos.highestPrice > 0) {
            ((pos.highestPrice - pos.entryPrice) / pos.entryPrice) * 100.0
        } else 0.0
        
        val tokenAgeMinsLive = if (ts.addedToWatchlistAt > 0) {
            (pos.entryTime - ts.addedToWatchlistAt) / 60_000.0
        } else 0.0
        
        // V5.9.363 — SYMMETRIC SCRATCH ZONE (live mirror of paper-mode change).
        val tradeClassification = when {
            pnlP >= 1.5 -> "WIN"
            pnlP <= -1.5 -> "LOSS"
            else -> "SCRATCH"
        }
        
        val isScratchTradeLive = tradeClassification == "SCRATCH"
        val shouldLearnAsLoss = tradeClassification == "LOSS"
        val shouldLearnAsWin = tradeClassification == "WIN"
        
        ErrorLogger.info("Executor", "📊 LIVE ${tradeId.symbol} CLASSIFIED: $tradeClassification | " +
            "pnl=${pnlP.toInt()}% | hold=${holdTimeMins.toInt()}min | " +
            "learn=${if(isScratchTradeLive) "NO (scratch)" else "YES"}")
        
        if (shouldLearnAsLoss) {
            val fanName = ts.meta.emafanAlignment
            val ph      = pos.entryPhase
            val src     = ts.source.ifBlank { "UNKNOWN" }

            tradeDb?.recordBadObservation(
                featureKey    = "phase=${ph}+ema=${fanName}",
                behaviourType = "ENTRY_SIGNAL",
                description   = "Loss on $ph + $fanName — pnl=${pnlP.toInt()}%",
                lossPct       = pnlP,
            )
            if (src != "UNKNOWN") tradeDb?.recordBadObservation(
                featureKey    = "source=${src}",
                behaviourType = "SOURCE",
                description   = "Loss from source $src",
                lossPct       = pnlP,
            )
            tradeDb?.recordBadObservation(
                featureKey    = "exit_reason=${reason}",
                behaviourType = "EXIT_PATTERN",
                description   = "Exit via $reason resulted in loss",
                lossPct       = pnlP,
            )

            brain?.let { b ->
                val shouldBlacklist = b.learnFromTrade(
                    false, ph, fanName, src, pnlP, ts.mint, closeId8418 = cid8418(ts, pos),  // V5.0.8418
                    rugcheckScore = ts.safety.rugcheckScore,
                    buyPressure = ts.meta.pressScore,
                    topHolderPct = ts.safety.topHolderPct,
                    liquidityUsd = ts.lastLiquidityUsd,
                    isLiveTrade = true,
                    approvalClass = tradeId.fdgApprovalClass.ifEmpty { "LIVE" },
                    holdTimeMinutes = holdTimeMins,
                    maxGainPct = maxGainPctLive,
                    exitReason = reason,
                    tokenAgeMinutes = tokenAgeMinsLive,
                )
                if (shouldBlacklist) {
                    // V5.0.3844 — live repeated-loss learning must pivot/penalize,
                    // not become a permanent mint blacklist. True hard blocks remain
                    // in safety/pretrade gates: rug, LP unlocked, mint/freeze auth,
                    // honeypot/no sell route, fatal holder concentration, zero liq.
                    try {
                        ForensicLogger.lifecycle(
                            "BUY_GATE_DECISION",
                            "mint=${ts.mint.take(10)} symbol=${ts.symbol} decision=PENALTY_ONLY reason=2+_losses source=Executor.liveLearning liveEligible=true",
                        )
                    } catch (_: Throwable) {}
                    try { PipelineHealthCollector.labelInc("BUY_GATE_PENALTY_ONLY_REPEATED_LOSS") } catch (_: Throwable) {}
                    onLog("🧠 LIVE PENALTY_ONLY: ${ts.symbol} repeated losses — size/score/cooldown pressure only, no blacklist", ts.mint)
                }
                try { com.lifecyclebot.engine.truth.LiveEducationAudit7776.onBrainLive() } catch (_: Throwable) {}
            }
            // V5.0.7776 — the bad-token / pattern memory learned only from paperSell;
            // live losses never reached it (LifecycleStrategy, the scanner and
            // SmartSizer read it). Same call paper makes.
            try {
                TradingMemory.learnFromBadTrade(
                    ts.mint, ts.symbol, pnlP, ph, fanName, src, live8418 = true, closeId8418 = cid8418(ts, pos),  // V5.0.8418
                    liquidity = ts.lastLiquidityUsd,
                    mcap = ts.lastMcap,
                    ageHours = (System.currentTimeMillis() - (ts.history.firstOrNull()?.ts ?: System.currentTimeMillis())) / 3_600_000.0,
                    isPumpFun = ts.source.contains("pump", ignoreCase = true),
                    volumeToLiqRatio = if (ts.lastLiquidityUsd > 0) ts.history.lastOrNull()?.vol?.div(ts.lastLiquidityUsd) ?: 0.0 else 0.0,
                )
                com.lifecyclebot.engine.truth.LiveEducationAudit7776.onTradingMemoryLive(win = false)
            } catch (_: Throwable) {}
        } else if (shouldLearnAsWin) {
            val fanName = ts.meta.emafanAlignment
            val ph      = pos.entryPhase
            val src     = ts.source.ifBlank { "UNKNOWN" }
            tradeDb?.recordGoodObservation("phase=${ph}+ema=${fanName}")
            tradeDb?.recordGoodObservation("source=${src}")
            
            brain?.let { b ->
                b.learnFromTrade(
                    true, ph, fanName, src, pnlP, ts.mint, closeId8418 = cid8418(ts, pos),  // V5.0.8418
                    rugcheckScore = ts.safety.rugcheckScore,
                    buyPressure = ts.meta.pressScore,
                    topHolderPct = ts.safety.topHolderPct,
                    liquidityUsd = ts.lastLiquidityUsd,
                    isLiveTrade = true,
                    approvalClass = tradeId.fdgApprovalClass.ifEmpty { "LIVE" },
                    holdTimeMinutes = holdTimeMins,
                    maxGainPct = maxGainPctLive,
                    exitReason = reason,
                    tokenAgeMinutes = tokenAgeMinsLive,
                )
                try { com.lifecyclebot.engine.truth.LiveEducationAudit7776.onBrainLive() } catch (_: Throwable) {}
            }
            // V5.0.7776 — wins reinforce the same memory live, as they do in paper.
            try {
                TradingMemory.learnFromWinningTrade(
                    ts.mint, ts.symbol, pnlP, ph, fanName, src, holdTimeMins, live8418 = true, closeId8418 = cid8418(ts, pos),  // V5.0.8418
                )
                com.lifecyclebot.engine.truth.LiveEducationAudit7776.onTradingMemoryLive(win = true)
            } catch (_: Throwable) {}
        } else {
            ErrorLogger.debug("Executor", "LIVE ${ts.symbol}: Scratch trade (${pnlP.toInt()}%) - skipped for learning")
        }

        val dbIsWinLive = when {
            isScratchTradeLive -> null
            pnlP > 5.0 -> true
            else -> false
        }
        
        val _exitTs2 = System.currentTimeMillis()  // V5.9.1499 — single exit-ts; entry/held sanitized
        tradeDb?.insertTrade(TradeRecord(
            tsEntry=sanitizeEntryTs(pos.entryTime, _exitTs2), tsExit=_exitTs2,
            symbol=ts.symbol, mint=ts.mint,
            mode=if(pos.entryPhase.contains("pump")) "LAUNCH" else "RANGE",
            entryPrice=pos.entryPrice, entryScore=pos.entryScore,
            entryPhase=pos.entryPhase, emaFan=ts.meta.emafanAlignment,
            volScore=ts.meta.volScore, pressScore=ts.meta.pressScore, momScore=ts.meta.momScore,
            holderCount=ts.history.lastOrNull()?.holderCount?:0,
            holderGrowth=ts.holderGrowthRate, liquidityUsd=ts.lastLiquidityUsd, mcapUsd=ts.lastMcap,
            exitPrice=exitPrice, exitPhase=ts.phase, exitReason=reason,
            heldMins=sanitizeHeldMins(pos.entryTime, _exitTs2),
            topUpCount=pos.topUpCount, partialSold=pos.partialSoldPct,
            solIn=pos.costSol, solOut=pnl + pos.costSol, pnlSol=pnl, pnlPct=pnlP, 
            isWin=dbIsWinLive,
            isScratch=isScratchTradeLive,
        ))

        try {
            // ALE is written once by the canonical outcome subscriber using the frozen entry witness.
            
            if (shouldLearnAsWin || shouldLearnAsLoss) {
                // Frozen entry witnesses only: watchlist residence and exit liquidity are not token-entry features.
                val scannerEntry8527 = pos.entryPolicySnapshot
                val tokenAgeHours2 = policyField6568(scannerEntry8527, "entryAgeHours8527").toDoubleOrNull()
                    ?.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN
                ScannerLearning.recordTrade(
                    source = policyField6568(scannerEntry8527, "scanner"),
                    liqUsd = policyField6568(scannerEntry8527, "liq").toDoubleOrNull()
                        ?.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN,
                    ageHours = tokenAgeHours2,
                    isWin = shouldLearnAsWin
                )
                // V5.0.4097 — ScannerSourceBrain (parallel AGI head)
                try {
                    // V5.0.6856 — pass the raw provenance. `.ifEmpty { "UNKNOWN" }`
                    // turned a missing source into a literal source NAMED "UNKNOWN",
                    // founding a scanner cohort out of rows whose origin was lost.
                    // ScannerSourceBrain now counts and drops a blank instead.
                    ScannerSourceBrain.recordOutcome(
                        source = ts.source,
                        pnlPct = pnlP
                    )
                } catch (_: Throwable) { }
                // V5.0.4100 — Wave 3: feed realized LIVE close into LiveSizingProfile
                // daily ramp. pnl is already in SOL (livePnlSol). Realized-only —
                // RESTORED basis closures are flagged so they never feed
                // compounding authority (doctrine).
                try {
                    val restoredUnknownBasis =
                        ts.source.contains("RESTORED", ignoreCase = true) ||
                        ts.position.costSol <= 0.0
                    LiveSizingProfile.recordRealizedClose(
                        walletNowSol = 0.0,  // anchor refreshes via SmartSizer tick
                        pnlSol = pnl,
                        restoredUnknownBasis = restoredUnknownBasis,
                    )
                } catch (_: Throwable) { }
            }
        } catch (e: Exception) {
            ErrorLogger.debug("AdaptiveLearning", "Feature capture error: ${e.message}")
        }

        if (!isScratchTradeLive) {
            ShadowLearningEngine.onLiveTradeExit(
                mint = tradeId.mint,
                exitPrice = exitPrice,
                exitReason = reason,
                livePnlSol = pnl,
                isWin = pnlP >= 1.0  // V5.9.185: unified 1% floor,
            )
        }
        
        val classificationLive = when {
            isScratchTradeLive -> "SCRATCH"
            shouldLearnAsWin -> "WIN"
            shouldLearnAsLoss -> "LOSS"
            else -> "UNKNOWN"
        }
        
        tradeId.closed(exitPrice, pnlP, pnl, reason)
        tradeId.classified(classificationLive, if (isScratchTradeLive) null else shouldLearnAsWin)
        
        TradeLifecycle.closed(tradeId.mint, exitPrice, pnlP, reason)
        TradeLifecycle.classified(tradeId.mint, classificationLive, if (isScratchTradeLive) null else shouldLearnAsWin)
        TradeLifecycle.clearProposalTracking(tradeId.mint)

        // V4 lesson is emitted once by the canonical finalized-trade subscriber (8491).
        
        if (reason.lowercase().contains("distribution")) {
            FinalDecisionGate.recordDistributionExit(tradeId.mint)
            onLog("🚫 Distribution cooldown: ${ts.symbol} blocked for 20-60s", tradeId.mint)
        }
        
        val reasonLowerLive = reason.lowercase()
        when {
            reasonLowerLive.contains("collapse") || reasonLowerLive.contains("liq_drain") -> {
                ReentryGuard.onLiquidityCollapse(tradeId.mint)
                onLog("🔒 REENTRY BLOCKED: ${ts.symbol} - liquidity collapse (5min)", tradeId.mint)
            }
            reasonLowerLive.contains("distribution") || reasonLowerLive.contains("whale_dump") || reasonLowerLive.contains("dev_dump") -> {
                ReentryGuard.onDistributionDetected(tradeId.mint)
                onLog("🔒 REENTRY BLOCKED: ${ts.symbol} - distribution pattern (3min)", tradeId.mint)
            }
            reasonLowerLive.contains("stop_loss") -> {
                ReentryGuard.onStopLossHit(tradeId.mint, pnlP)
                onLog("🔒 REENTRY BLOCKED: ${ts.symbol} - stop loss hit (2min)", tradeId.mint)
            }
        }
        
        // V5.9.307: Only meaningful losses trigger ReentryGuard (live close path)
        if (pnlP <= -1.0) {
            ReentryGuard.onTradeLoss(tradeId.mint, pnlP)
        }
        
        // V5.9.83: guard against unset entryTime
        val liveEntryTimeSafe = if (ts.position.entryTime > 1_000_000_000_000L) ts.position.entryTime else System.currentTimeMillis()
        val holdMinutesLive = ((System.currentTimeMillis() - liveEntryTimeSafe) / 60000).toInt()
        // V5.0.3973 — moved generic Entry/Exit learning behind _lsIsMemeBase.
        // Source bug: live sub-lane closes (EXPRESS/CYCLIC/PRESALE/etc) were
        // polluting generic EntryIntelligence/ExitIntelligence before the gate
        // below even though the rest of this block was guarded.

        // V5.9.390 — meme-only learning gate for the LIVE sell path. Sub-trader
        // live closes must not pollute BehaviorLearning / Whale / Regime /
        // Momentum / Narrative / TimeOpt / LiquidityDepth / CrossTalk /
        // TokenWinMemory. Computed once; each downstream try-block checks it.
        val _lsTm = (ts.position.tradingMode ?: "").uppercase()
        val _lsIsMemeBase = _lsTm.isBlank() || _lsTm !in setOf(
            "SHITCOIN", "SHITCOIN_EXPRESS", "SHITCOINEXPRESS", "EXPRESS", "CYCLIC",
            "QUALITY", "BLUECHIP", "BLUE_CHIP",
            "MOONSHOT", "TREASURY", "CASHGEN", "PRESALE_SNIPE", "PROJECT_SNIPER",
            "MANIPULATED", "DIP_HUNTER", "WHALE_FOLLOW", "COPYTRADE", "WALLET_RECOVERED"
        )

        if (_lsIsMemeBase) {
            EntryIntelligence.learnFromOutcome(tradeId.mint, pnlP, holdMinutesLive)
            ExitIntelligence.learnFromExit(tradeId.mint, reason, pnlP, holdMinutesLive)
            ExitIntelligence.resetPosition(tradeId.mint)
        }

        // V5.9.320 FIX: EdgeLearning was NEVER called in live path (paper-only).
        // Now mirrors the paper doSell path so EdgeLearning's threshold
        // auto-tuner (buy%/volume/phase gates) learns from real money outcomes.
        if (_lsIsMemeBase) EdgeLearning.learnFromOutcome(
            mint = tradeId.mint,
            exitPrice = exitPrice,
            pnlPercent = pnlP,
            wasExecuted = true,
        )

        // V5.9.320 FIX: BehaviorLearning (engine) was NEVER called in live path.
        // Now fed the full rich context so pattern DB learns from live outcomes.
        try {
            val liveVolatilityLevel = when {
                ts.meta.volScore > 80 -> "EXTREME"
                ts.meta.volScore > 60 -> "HIGH"
                ts.meta.volScore > 40 -> "MEDIUM"
                else -> "LOW"
            }
            val liveVolumeSignal = when {
                ts.meta.volScore > 80 -> "SURGE"
                ts.meta.volScore > 60 -> "INCREASING"
                ts.meta.volScore > 40 -> "NORMAL"
                ts.meta.volScore > 20 -> "DECREASING"
                else -> "LOW"
            }
            val liveSentiment = when {
                ts.meta.emafanAlignment.contains("BULL") -> "BULL"
                ts.meta.emafanAlignment.contains("BEAR") -> "BEAR"
                else -> "NEUTRAL"
            }
            val liveHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val liveDay  = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK)
        if (_lsIsMemeBase) {
            BehaviorLearning.recordTrade(
                entryScore     = pos.entryScore.toInt(),
                entryPhase     = pos.entryPhase.ifEmpty { "UNKNOWN" },
                setupQuality   = when {
                    pos.entryScore >= 90 -> "A+"
                    pos.entryScore >= 80 -> "A"
                    pos.entryScore >= 70 -> "B"
                    else                 -> "C"
                },
                tradingMode    = pos.tradingMode.ifEmpty { "LIVE" },
                marketSentiment = liveSentiment,
                volatilityLevel = liveVolatilityLevel,
                volumeSignal   = liveVolumeSignal,
                liquidityUsd   = ts.lastLiquidityUsd,
                mcapUsd        = ts.lastMcap,
                holderTopPct   = ts.safety.topHolderPct.toDouble(),
                rugcheckScore  = ts.safety.rugcheckScore,
                hourOfDay      = liveHour,
                dayOfWeek      = liveDay,
                holdTimeMinutes = holdMinutesLive,
                pnlPct         = pnlP,
            )
            }  // V5.9.390 — end _lsIsMemeBase gate
        } catch (_: Exception) {}
        
        // V5.9.390 — gate the remainder of meme-specific learning on asset class.
        if (_lsIsMemeBase) {
        try {
            val wasSignalCorrect = when {
                pnlP > 5.0 -> true
                pnlP < -5.0 -> false
                else -> null
            }
            if (wasSignalCorrect != null) {
                WhaleTrackerAI.recordSignalOutcome(tradeId.mint, wasSignalCorrect, pnlP)
            }
        } catch (_: Exception) {}
        
        // V5.9.1056 — MarketRegimeAI, MomentumPredictorAI, NarrativeDetectorAI,
        // TimeOptimizationAI all called inside ESL.recordTradeOutcomeAcrossAllLayers below.
        // Removed direct calls — were double-counting every live close.
        try { LiquidityDepthAI.clearEntryLiquidity(ts.mint) } catch (_: Exception) {}
        
        // The canonical terminal bus owns cross-talk credit after all legs settle.
        
        // V5.9.1056 — TokenWinMemory.recordTradeOutcome also in ESL below — removed.
        }  // V5.9.390 — end _lsIsMemeBase block
        
        try {
            val holdTimeMs = System.currentTimeMillis() - ts.position.entryTime
            val isWin = pnlP >= 1.0  // V5.9.185: unified 1% floor
            val modeStr = ts.position.tradingMode
            
            val extMode = try {
                UnifiedModeOrchestrator.ExtendedMode.valueOf(modeStr)
            } catch (e: Exception) {
                UnifiedModeOrchestrator.ExtendedMode.STANDARD
            }
            
            repeat(1) {  // V5.9.195: was repeat(3) — inflated mode stats
                UnifiedModeOrchestrator.recordTrade(
                    mode = extMode,
                    isWin = isWin,
                    pnlPct = pnlP,
                    holdTimeMs = holdTimeMs,
                )
            }
            
            val outcomeStr = if (isWin) "WIN" else if (pnlP < -2.0) "LOSS" else "SCRATCH"
            SuperBrainEnhancements.updateInsightOutcome(ts.mint, outcomeStr, pnlP)
        } catch (e: Exception) {
            ErrorLogger.debug("ModeOrchestrator", "LIVE Recording error: ${e.message}")
        }
        
        ts.position         = Position()
        ts.lastExitTs       = System.currentTimeMillis()
        ts.lastExitPrice    = exitPrice
        ts.lastExitPnlPct   = pnlP
        ts.lastExitWasWin   = pnl > 0
        // V5.9.256: Mark closed in persistent wallet memory
        try { WalletTokenMemory.recordExit(ts.mint, ts.symbol, exitPrice, pnlP, "PAPER_EXIT") } catch (_: Exception) {}
        try { HostWalletTokenTracker.recordSellConfirmed(ts.mint, ts.symbol, exitPrice, pnlP, "PAPER_EXIT") } catch (_: Exception) {}
        
        try {
            PositionPersistence.savePosition(ts)
            ErrorLogger.info("Executor", "💾 LIVE position removed from persistence: ${ts.symbol}")
        } catch (e: Exception) {
            ErrorLogger.error("Executor", "💾 Position persistence removal error: ${e.message}", e)
        }
        
        try {
            val isWin = pnlP >= 1.0  // V5.9.226: 1% floor — pnl>0 includes fee-wash near-zeros
            
            val treasurySignal = if (isWin) {
                com.lifecyclebot.v3.scoring.CashGenerationAI.ExitSignal.TAKE_PROFIT
            } else {
                com.lifecyclebot.v3.scoring.CashGenerationAI.ExitSignal.STOP_LOSS
            }
            com.lifecyclebot.v3.scoring.CashGenerationAI.closePosition(tradeId.mint, exitPrice, treasurySignal, isPaper = false)
            
            val shitcoinSignal = if (isWin) {
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ExitSignal.TAKE_PROFIT
            } else {
                com.lifecyclebot.v3.scoring.ShitCoinTraderAI.ExitSignal.STOP_LOSS
            }
            com.lifecyclebot.v3.scoring.ShitCoinTraderAI.closePosition(tradeId.mint, exitPrice, shitcoinSignal, isPaper = false)
            
            val bluechipSignal = if (isWin) {
                com.lifecyclebot.v3.scoring.BlueChipTraderAI.ExitSignal.TAKE_PROFIT
            } else {
                com.lifecyclebot.v3.scoring.BlueChipTraderAI.ExitSignal.STOP_LOSS
            }
            com.lifecyclebot.v3.scoring.BlueChipTraderAI.closePosition(tradeId.mint, exitPrice, bluechipSignal, isPaper = false)

            // V5.9.963 — UNIVERSAL SUB-TRADER CLOSE (liveSell path).
            // Same fix as paperSell: close the 6 missing sub-trader maps so
            // rapidStopLossMonitor's sub-trader sweep can't find zombies.
            try {
                val mEx = if (isWin) com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.TAKE_PROFIT
                          else com.lifecyclebot.v3.scoring.MoonshotTraderAI.ExitSignal.STOP_LOSS
                com.lifecyclebot.v3.scoring.MoonshotTraderAI.closePosition(tradeId.mint, exitPrice, mEx, isPaper = false)
            } catch (_: Exception) {}
            try {
                val qEx = if (isWin) com.lifecyclebot.v3.scoring.QualityTraderAI.ExitSignal.TAKE_PROFIT
                          else com.lifecyclebot.v3.scoring.QualityTraderAI.ExitSignal.STOP_LOSS
                com.lifecyclebot.v3.scoring.QualityTraderAI.closePosition(tradeId.mint, exitPrice, qEx, isPaper = false)
            } catch (_: Exception) {}
            try {
                val manEx = if (isWin) com.lifecyclebot.v3.scoring.ManipulatedTraderAI.ManipExitSignal.TAKE_PROFIT
                            else com.lifecyclebot.v3.scoring.ManipulatedTraderAI.ManipExitSignal.STOP_LOSS
                com.lifecyclebot.v3.scoring.ManipulatedTraderAI.closePosition(tradeId.mint, exitPrice, manEx, isPaper = false)
            } catch (_: Exception) {}
            try {
                val dipEx = if (isWin) com.lifecyclebot.v3.scoring.DipHunterAI.DipExitSignal.RECOVERY_TARGET
                            else com.lifecyclebot.v3.scoring.DipHunterAI.DipExitSignal.STOP_LOSS
                com.lifecyclebot.v3.scoring.DipHunterAI.closeDip(tradeId.mint, exitPrice, dipEx, canonicalSlice8527 = nativeCompletion8527.receipt)
            } catch (_: Exception) {}
            try {
                val snEx = com.lifecyclebot.v3.scoring.ProjectSniperAI.ExitSignal(
                    shouldExit = true,
                    exitPct = 100,
                    reason = if (isWin) "TAKE_PROFIT" else "STOP_LOSS",
                    rank = com.lifecyclebot.v3.scoring.ProjectSniperAI.SniperRank.PENDING,
                )
                nativeCompletion8527.receipt?.takeIf { it.terminal }?.let { receipt ->
                    com.lifecyclebot.v3.scoring.ProjectSniperAI.completeMission(tradeId.mint, exitPrice, snEx, canonicalSlice8527 = receipt)
                }
            } catch (_: Exception) {}
            try {
                val expEx = if (isWin) com.lifecyclebot.v3.scoring.ShitCoinExpress.ExitSignal.TAKE_PROFIT_30
                            else com.lifecyclebot.v3.scoring.ShitCoinExpress.ExitSignal.STOP_LOSS
                nativeCompletion8527.receipt?.takeIf { it.terminal }?.let { receipt ->
                    com.lifecyclebot.v3.scoring.ShitCoinExpress.exitRide(tradeId.mint, exitPrice, expEx, canonicalSlice8527 = receipt)
                }
            } catch (_: Exception) {}

            TradeAuthorizer.releasePosition(
                mint = tradeId.mint,
                reason = "SELL_$reason",
                isPaperMode = false,
            )
            
            ErrorLogger.debug("Executor", "🔓 LIVE SELL: Released all locks for ${ts.symbol}")
        } catch (e: Exception) {
            ErrorLogger.debug("Executor", "Error releasing locks in liveSell: ${e.message}")
        }
        // The existing native close owners have finished their counters/releases. A late callback cannot erase them first.
        nativeCompletion8527.publishSettled8527()
        
        try {
            val tradeClassification = when {
                pnlP >= 50.0 -> "RUNNER"
                pnlP >= 15.0 -> "BIG_WIN"
                pnlP >= 2.0 -> "WIN"
                pnlP >= -2.0 -> "SCRATCH"
                pnlP >= -10.0 -> "LOSS"
                else -> "BAD"
            }
            
            val setupQualityStr = when (tradeClassification) {
                "RUNNER" -> "EXCELLENT"
                "BIG_WIN" -> "EXCELLENT"
                "WIN" -> "GOOD"
                "SCRATCH" -> "NEUTRAL"
                "LOSS" -> "POOR"
                "BAD" -> "BAD"
                else -> "NEUTRAL"
            }
            
            // V5.9.83: guard against unset entryTime (raw epoch leak bug)
            val entryTimeSafe3 = if (pos.entryTime > 1_000_000_000_000L) pos.entryTime else System.currentTimeMillis()
            val holdMinutes = (System.currentTimeMillis() - entryTimeSafe3) / 60000.0
            val peakPnlPct = if (pos.entryPrice > 0 && pos.highestPrice > 0) {
                ((pos.highestPrice - pos.entryPrice) / pos.entryPrice) * 100
            } else pnlP
            
            val currentHolderCount = ts.history.lastOrNull()?.holderCount ?: 0
            val currentVolume = ts.history.lastOrNull()?.vol ?: 0.0
            val approxTokenAgeMinutes = holdMinutes + 5.0
            
            val outcomeData = com.lifecyclebot.v3.scoring.EducationSubLayerAI.TradeOutcomeData(
                mint = tradeId.mint,
                symbol = ts.symbol,
                tokenName = ts.name,
                pnlPct = pnlP,
                holdTimeMinutes = holdMinutes,
                entryTimeMs = entryTimeSafe3,
                exitReason = reason,
                entryPhase = pos.entryPhase.ifEmpty { "UNKNOWN" },
                tradingMode = pos.tradingMode.ifEmpty { "LIVE" },
                discoverySource = ts.source.ifEmpty { "UNKNOWN" },
                setupQuality = setupQualityStr,
                entryMcapUsd = pos.entryMcap.takeIf { it > 0 } ?: (pos.entryLiquidityUsd * 2),
                exitMcapUsd = ts.lastMcap,
                tokenAgeMinutes = approxTokenAgeMinutes,
                buyRatioPct = ts.history.lastOrNull()?.buyRatio?.times(100) ?: 50.0,
                volumeUsd = currentVolume,
                liquidityUsd = ts.lastLiquidityUsd,
                holderCount = currentHolderCount,
                topHolderPct = ts.topHolderPct ?: ts.safety.topHolderPct.takeIf { it >= 0.0 } ?: if (pos.isPaperPosition) 0.0 else 50.0,
                holderGrowthRate = ts.holderGrowthRate,
                devWalletPct = 0.0,
                bondingCurveProgress = 0.0,
                rugcheckScore = ts.safety.rugcheckScore.toDouble().coerceAtLeast(0.0),
                emaFanState = ts.meta.emafanAlignment.ifEmpty { "UNKNOWN" },
                entryScore = ts.entryScore,
                priceFromAth = 0.0,
                maxGainPct = peakPnlPct,
                maxDrawdownPct = pos.lowestPrice.let { low ->
                    if (low > 0 && pos.entryPrice > 0) {
                        ((low - pos.entryPrice) / pos.entryPrice) * 100
                    } else 0.0
                },
                timeToPeakMins = holdMinutes * 0.5,
                // V5.9.320: derive traderSource from actual trading mode — was hardcoded "Meme"
                traderSource = com.lifecyclebot.v3.scoring.EducationSubLayerAI.memeOutcomeOwner(pos.tradingMode),
                lossReason = if (pnlP < -2.0) reason else "",
                entryCostSol = pos.costSol,
                pnlSol = pnl,
                executionMode = if (pos.isPaperPosition) "paper" else "live",
                positionId8491 = pos.positionId,
                proofState = "canonical_finalized",
            )
            
            com.lifecyclebot.v3.scoring.EducationSubLayerAI.recordTradeOutcomeAcrossAllLayers(outcomeData)
            // Canonical FinalizedTradeBus is the sole meta-policy outcome
            // writer; this legacy sell path has no sealed mode/lane identity.
            // V5.0.4542 — do NOT train ForwardOutcomeModel/UnifiedPolicyHead/
            // UnifiedExitPolicyHead from this legacy sell-local callback. V5.0.4514
            // centralized those heads at Executor.recordTrade after TradeRowSanityCheck
            // and StrategyTruthLedger gates. Training here duplicates/dirty-trains the
            // policy heads and is one reason massive module wiring did not translate
            // into profitable authority. Keep non-policy legacy learners below.
            try { PipelineHealthCollector.labelInc("POLICY_HEAD_DIRECT_FANOUT_SUPPRESSED_4542") } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.SignalQualityTracker.recordOutcome(ts.mint, pnlP) } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.LayerBrain.recordOutcomeAll(ts.mint, pnlP) } catch (_: Throwable) {}  // V5.0.4111
            try { com.lifecyclebot.engine.StrategyHypothesisEngine.recordOutcome(ts.mint, pnlP) } catch (_: Throwable) {}
            // V5.0.4132 — DISCIPLINE-PASS FEEDBACK LOOP
            // Train the rolling-WR pause button, lane-timeout gate, scanner-lane
            // bridge brain, and seed the rug blacklist. All four self-tune from
            // closed-trade outcomes; no separate training pass needed.
            try {
                val laneTag4132 = (pos.tradingMode.ifBlank { "MEME" }).uppercase()
                val srcTag4132  = (ts.source.ifBlank { "UNKNOWN" }).uppercase()
                val holdMs4132  = try { (System.currentTimeMillis() - pos.entryTime).coerceAtLeast(0L) } catch (_: Throwable) { 0L }
                com.lifecyclebot.engine.LivePauseButton.recordOutcome(laneTag4132, pnlP)
                com.lifecyclebot.engine.LaneTimeoutGate.recordOutcome(laneTag4132, pnlP)
                com.lifecyclebot.engine.ScannerLaneBridge.recordOutcome(srcTag4132, laneTag4132, pnlP)
                com.lifecyclebot.engine.RugMintBlacklist.recordClose(ts.mint, pnlP, holdMs4132)
            } catch (_: Throwable) {}
            ErrorLogger.info("Executor", "🎓 HARVARD BRAIN (LIVE): Recorded outcome for ${ts.symbol} | PnL=${pnlP.toInt()}%")
        } catch (e: Exception) {
            ErrorLogger.warn("Executor", "🎓 Harvard Brain recording failed: ${e.message}")
        }
        
        try {
            val fSig = closeAuthoritySig ?: ""
            com.lifecyclebot.engine.sell.LivePositionCloseAuthority.finalizeClosed(
                mint = ts.mint,
                symbol = ts.symbol ?: "?",
                signature = fSig.ifBlank { null },
                reason = reason,
                soldQtyRaw = 0L,
                remainingQtyRaw = 0L,
                pnlPct = pnlP.toInt(),
                source = "executor_live_sell_success",
            )
        } catch (_: Throwable) {}

        // V5.9.284: Clear any pending sell queue entry on confirmed exit — prevents
        // duplicate SELL_START on the next BotService loop when the sell succeeded
        // but a stale entry was still sitting in PendingSellQueue (enqueued by an
        // earlier FAILED_RETRYABLE attempt that preceded the successful sell).
        try { PendingSellQueue.remove(ts.mint) } catch (_: Exception) {}

        // V5.9.291 FIX: CRITICAL — liveSell never cleared ts.position.
        // Without this, ts.position.isOpen stayed true after a confirmed swap,
        // so BotService re-entered the exit block on the NEXT tick and called
        // requestSell again on a position that was already sold on-chain.
        // paperSell always had this clear; liveSell was missing it entirely.
        synchronized(ts) {
            ts.position      = Position()
            ts.lastExitTs    = System.currentTimeMillis()
            ts.lastExitPrice = exitPrice
            ts.lastExitPnlPct = pnlP
            ts.lastExitWasWin = pnl > 0
        }
        // V5.9.256: Mark closed in persistent wallet memory
        try { WalletTokenMemory.recordExit(ts.mint, ts.symbol, exitPrice, pnlP, reason) } catch (_: Exception) {}
        try { PositionPersistence.savePosition(ts) } catch (_: Exception) {}

        onLog("✅ LIVE_EXIT_CONFIRMED: ${ts.symbol} | reason=$reason | PnL=${pnlP.toInt()}%", tradeId.mint)
        ErrorLogger.info("Executor", "✅ LIVE_EXIT_CONFIRMED: ${ts.symbol} | reason=$reason | PnL=${pnlP.toInt()}%")

        // V5.9.248: stamp cooldown so universal gate blocks immediate re-entry
        // NOTE: also stamped above in synchronized block via lastExitTs, this is belt-and-suspenders.
        com.lifecyclebot.engine.BotService.recentlyClosedMs[ts.mint] = System.currentTimeMillis()
        return SellResult.CONFIRMED
    }

    // ── Close all positions (for bot shutdown) ────────────────────────

    /**
     * V5.0.7298 §SHUTDOWN_CLOSES_AT_REAL_PRICES.
     *
     * Operator: "keep shut down closes but close at real prices". A shutdown
     * close books getActualPrice(ts), i.e. whatever ts.lastPrice held when STOP
     * arrived — a mark that can be minutes old, or a broken identity's absurd
     * tick. One batched eight-feed pass (ParallelMarkFanout7088, 4 s budget
     * for the whole book, not per mint) now prices every open position first,
     * and each answer is applied exactly as the dead-token door (7274) applies
     * one: a corroborated or single-feed price becomes the mark; a contested
     * median (two or more feeds that disagree) is not an answer and the old
     * mark stands. A mint nobody answers for keeps its mark, as before.
     */
    private fun refreshMarksForShutdown7298(open: List<com.lifecyclebot.data.TokenState>) {
        val byBare = open.mapNotNull { ts ->
            val bare = ts.mint.removePrefix("solana|").trim()
            if (bare.isBlank() || bare.contains('|')) null else bare to ts
        }
        if (byBare.isEmpty()) return
        val marks = try {
            com.lifecyclebot.network.ParallelMarkFanout7088.resolve7088(byBare.map { it.first })
        } catch (_: Throwable) { emptyMap() }
        var applied = 0
        for ((bare, ts) in byBare) {
            val m = marks[bare] ?: continue
            if (m.sourceCount >= 2 && !m.corroborated) continue
            if (!m.priceUsd.isFinite() || m.priceUsd <= 0.0 || m.observedAtMs8521 <= 0L ||
                System.currentTimeMillis() - m.observedAtMs8521 !in 0L..30_000L) continue
            val label = if (m.corroborated) "FANOUT_CORROBORATED_7088_x${m.agreeingCount}" else "FANOUT_UNCORROBORATED_7088"
            synchronized(ts) {
                com.lifecyclebot.engine.truth.TokenFacts.writePrice(ts, m.priceUsd, label, com.lifecyclebot.engine.truth.TokenFacts.Rank.PROVIDER, m.observedAtMs8521)  // V5.0.8552
            }
            try {
                com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.note(
                    mint = ts.mint,
                    priceUsd = m.priceUsd,
                    source = com.lifecyclebot.engine.truth.QuoteFreshnessGuard6452.Provenance.REST_LIVE,
                    quoteAgeMs = (System.currentTimeMillis() - m.observedAtMs8521).coerceAtLeast(0L),
                )
            } catch (_: Throwable) {}
            applied++
        }
        try {
            PipelineHealthCollector.labelInc("SHUTDOWN_MARKS_REFRESHED_7298")
            ForensicLogger.lifecycle(
                "SHUTDOWN_MARKS_REFRESHED_7298",
                "open=${open.size} asked=${byBare.size} answered=${marks.size} applied=$applied",
            )
        } catch (_: Throwable) {}
        onLog("🛑 Shutdown marks refreshed: $applied/${byBare.size} priced now", "shutdown")
    }

    private fun observedPaperStopMark8521(ts: TokenState, nowMs: Long): Boolean {
        if (!ts.lastPrice.isFinite() || ts.lastPrice <= 0.0 || ts.lastPriceUpdate <= 0L ||
            nowMs < ts.lastPriceUpdate || nowMs - ts.lastPriceUpdate > 30_000L) return false
        return com.lifecyclebot.engine.truth.MarkAuthorityIntegrityGate6496.isAuthoritative(
            mint = ts.mint, priceUsd = ts.lastPrice, mcapUsd = ts.lastMcap,
            liquidityUsd = ts.lastLiquidityUsd, source = ts.lastPriceSource,
            poolAddress = ts.position.entryPoolAddress, isKnownOpenMint6596 = true)
    }

    /** A stop owns exact PAPER lots; a failed or missing-price close remains open. */
    fun closePaperPositions8521(
        tokens: Map<String, TokenState>, targetIds: Set<String>,
    ): PaperStopLifecycle8521.CloseResult {
        val open = tokens.values.filter { it.position.isOpen && it.position.isPaperPosition &&
            it.position.positionId in targetIds }.distinctBy { it.position.positionId }
        val requested = open.mapTo(linkedSetOf()) { it.position.positionId }
        val attempted = linkedSetOf<String>()
        refreshMarksForShutdown7298(open)
        for (ts in open) {
            val id = ts.position.positionId
            if (PaperStopLifecycle8521.confirmedClosed(id)) continue
            if (!selectedPositionMatches8521(ts, id, true) ||
                !observedPaperStopMark8521(ts, System.currentTimeMillis())) continue
            attempted.add(id)
            try {
                paperSell(ts, "bot_shutdown", expectedPositionId8521 = id)
            } catch (e: Exception) {
                onLog("PAPER Stop retained ${ts.symbol}: ${e.message}", ts.mint)
            }
        }
        return PaperStopLifecycle8521.CloseResult(requested, attempted,
            requested.filterTo(linkedSetOf()) { PaperStopLifecycle8521.confirmedClosed(it) })
    }

    fun closeAllPositions(
        tokens: Map<String, com.lifecyclebot.data.TokenState>,
        wallet: SolanaWallet?,
        walletSol: Double,
        paperMode: Boolean,
    ): Int {
        if (paperMode) {
            val ids = tokens.values.filter { it.position.isOpen && it.position.isPaperPosition }
                .mapTo(linkedSetOf()) { it.position.positionId }
            return closePaperPositions8521(tokens, ids).closedIds.size
        }
        val open = tokens.values.filter { it.position.isOpen && !it.position.isPaperPosition }
            .distinctBy { it.position.positionId.ifBlank { it.mint } }
        refreshMarksForShutdown7298(open)
        var closed = 0
        for (ts in open) {
            val id = ts.position.positionId
            try {
                if (wallet != null) liveSell(ts, "bot_shutdown", wallet, walletSol)
            } catch (e: Exception) {
                onLog("LIVE Stop retained ${ts.symbol}: ${e.message}", ts.mint)
            }
            val canonical = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.getPosition(id)
            if (canonical != null && canonical.mode.equals("live", true) &&
                canonical.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.CLOSED &&
                canonical.remainingQtyRaw.signum() == 0) closed++
        }
        onLog("🛑 Stop: $closed/${open.size} canonical LIVE closes confirmed; unresolved positions retained", "shutdown")
        return closed
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // V5.9.261 — LIVE WALLET SWEEP (the 1-month chronic bug fix)
    //
    // Layer traders (ShitCoin/Moonshot/BlueChip/Manip/Express/Quality) only
    // do in-memory PnL accounting in their `closePosition()` paths. They
    // NEVER broadcast a Jupiter sell. Result: when the user hit STOP BOT,
    // every meme/altcoin the bot bought stayed on-chain in the wallet
    // forever and had to be cleared manually via Phantom.
    //
    // This sweep enumerates EVERY non-stablecoin SPL holding in the
    // wallet, gets a fresh Jupiter quote, and broadcasts a real
    // swap-to-SOL with the same slippage-escalation logic liveSell uses.
    // Stablecoins (USDC/USDT) and SOL are preserved.
    //
    // Called by BotService.stopBot() in live mode. Idempotent — running
    // it twice has no effect once the wallet is empty of trade tokens.
    // ═══════════════════════════════════════════════════════════════════════════
    fun liveSweepWalletTokens(
        wallet: SolanaWallet,
        walletSol: Double,
        additionalPreservedMints: Set<String> = emptySet(),
    ): Int {
        // Stablecoins / SOL we never auto-sell on shutdown
        val PRESERVED_MINTS = setOf(
            JupiterApi.SOL_MINT,                                              // wSOL
            "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",                  // USDC
            "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB",                  // USDT
            "So11111111111111111111111111111111111111112",                    // wSOL alt
        ) + additionalPreservedMints  // V5.9.318: preserve active V3 positions during periodic reconcile
        var soldCount = 0
        val c = cfg()

        val onChain = try {
            // V5.9.318: Retry RPC up to 3 times with backoff. The 1-month
            // chronic 'STOP BOT not clearing live tokens' bug had this as a
            // root cause: a single failing RPC call would silently abort the
            // entire sweep, leaving every leaked token stranded on-chain.
            var lastErr: Exception? = null
            var result: Map<String, com.lifecyclebot.engine.truth.CanonicalTokenAmount>? = null
            for (attempt in 1..3) {
                try {
                    result = wallet.getTokenAccountsWithDecimalsBounded()
                    break
                } catch (e: Exception) {
                    lastErr = e
                    onLog("⚠️ SHUTDOWN SWEEP: RPC attempt $attempt/3 failed — ${e.message?.take(60)}", "shutdown")
                    if (attempt < 3) try { Thread.sleep((attempt * 1500L).coerceAtLeast(500L)) } catch (_: Exception) {}
                }
            }
            result ?: run {
                onLog("⚠️ SHUTDOWN SWEEP: all 3 RPC attempts failed — ${lastErr?.message?.take(80)}", "shutdown")
                return 0
            }
        } catch (e: Exception) {
            onLog("⚠️ SHUTDOWN SWEEP: failed to enumerate wallet — ${e.message?.take(80)}", "shutdown")
            return 0
        }

        if (onChain.isEmpty()) {
            onLog("✅ SHUTDOWN SWEEP: wallet empty — nothing to liquidate", "shutdown")
            return 0
        }

        // V5.0.3789 — operator fault #3: shutdown sweep must ONLY sell current
        // wallet-held live positions with trusted walletRaw > a real sellable
        // floor. A bare data.first > 0.0 admitted dust like ui=0.000001 / raw=1,
        // which then built a bogus SELL_PLAN_OK against a non-position. Enforce:
        //   - mint not preserved (SOL / stables / active V3 positions),
        //   - current wallet UI strictly above the sweep dust floor,
        //   - raw units above the sweep raw floor,
        //   - mint not stamped CLOSED / UNKNOWN_UNTRUSTED_RPC in the close authority.
        val SWEEP_MIN_UI = 1e-4          // below this is dust, never routable
        val SWEEP_MIN_RAW = 1000L        // raw floor independent of decimals
        val sellable = onChain.filter { (mint, data) ->
            if (mint in PRESERVED_MINTS) return@filter false
            val ui = data.first
            val decimals = data.second
            if (!(ui > SWEEP_MIN_UI)) {
                try { ForensicLogger.lifecycle("SHUTDOWN_SWEEP_SKIP_DUST", "mint=${mint.take(10)} ui=$ui reason=BELOW_SWEEP_UI_FLOOR") } catch (_: Throwable) {}
                return@filter false
            }
            val rawApprox = try { (ui * 10.0.pow(decimals.toDouble())).toLong() } catch (_: Throwable) { 0L }
            if (rawApprox < SWEEP_MIN_RAW) {
                try { ForensicLogger.lifecycle("SHUTDOWN_SWEEP_SKIP_DUST", "mint=${mint.take(10)} raw=$rawApprox reason=BELOW_SWEEP_RAW_FLOOR") } catch (_: Throwable) {}
                return@filter false
            }
            val closedOrUntrusted = try {
                com.lifecyclebot.engine.sell.LivePositionCloseAuthority.isClosedOrUntrusted(mint)
            } catch (_: Throwable) { false }
            if (closedOrUntrusted) {
                try { ForensicLogger.lifecycle("SHUTDOWN_SWEEP_SKIP_CLOSED", "mint=${mint.take(10)} reason=CLOSED_OR_UNTRUSTED_RPC") } catch (_: Throwable) {}
                return@filter false
            }
            true
        }

        if (sellable.isEmpty()) {
            onLog("✅ SHUTDOWN SWEEP: 0 non-stablecoin holdings — wallet is clean", "shutdown")
            LiveTradeLogStore.log(
                "sweep:${System.currentTimeMillis()}", "wallet", "sweep", "SWEEP",
                LiveTradeLogStore.Phase.SWEEP_DONE,
                "Wallet already clean (0 sellable holdings)",
                traderTag = "SWEEP",
            )
            return 0
        }

        val sweepKey = "sweep:${System.currentTimeMillis()}"
        onLog("🛑 SHUTDOWN SWEEP: liquidating ${sellable.size} on-chain holding(s) to SOL…", "shutdown")
        LiveTradeLogStore.log(
            sweepKey, "wallet", "sweep", "SWEEP",
            LiveTradeLogStore.Phase.SWEEP_START,
            "Sweep started — ${sellable.size} non-stablecoin holdings",
            traderTag = "SWEEP",
        )
        onNotify(
            "🛑 Sweeping wallet",
            "Selling ${sellable.size} token(s) back to SOL before shutdown",
            com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO,
        )

        for ((mint, data) in sellable) {
            val balanceUi  = data.first
            val decimals   = data.second
            val symbol     = try {
                TradeIdentityManager.getOrCreate(mint, mint.take(6), "shutdown_sweep").symbol
            } catch (_: Exception) { mint.take(6) }
            val tokenSweepKey = "$sweepKey:$mint"
            LiveTradeLogStore.log(
                tokenSweepKey, mint, symbol, "SWEEP",
                LiveTradeLogStore.Phase.SWEEP_TOKEN_TRY,
                "Trying $symbol | qty=${balanceUi.fmt(4)} | dec=$decimals",
                tokenAmount = balanceUi, traderTag = "SWEEP",
            )

            try {
                val multiplier = 10.0.pow(decimals.toDouble())
                val rawUnits = (balanceUi * multiplier).toLong().coerceAtLeast(1L)

                // Skip dust that Jupiter cannot route (< ~0.001 SOL of value).
                // We don't have a live price for arbitrary mints here, so
                // use a conservative raw-units floor.
                if (rawUnits < 1L) {
                    onLog("⏭️ SWEEP SKIP $symbol: dust qty", mint); continue
                }

                // V5.9.478 — match the liveSell escalation ladder so the
                // shutdown sweep doesn't fail-stuck on volatile pump.fun memes
                // at 500bps when liveSell escalates up to 1000bps elsewhere.
                // Operator: 'when you stop the bot all tokens remain in the
                // host wallet'. Root cause: this sweep capped at 500bps and
                // bypassed getQuoteWithSlippageGuard (so RFQ routes weren't
                // taker-bound, broadcast hit 0x1788 and silently failed at
                // line 7641). Now: 200/400/600/1000bps, taker-bound binding
                // sell quote (RFQ-aware), and broadcast failures within the
                // ladder loop fall through to the next tier instead of
                // bubbling up to the outer 'token left in wallet' catch.
                val slippageLevels = listOf(200, 400, 600, 1000)
                var quote: com.lifecyclebot.network.SwapQuote? = null
                var sweepSig: String? = null
                var sweepLastEx: Exception? = null
                sweep@ for (slip in slippageLevels) {
                    try {
                        val sweepTs = TokenState(mint = mint, symbol = symbol)
                        val sweepPlan = recalcSellPlanForProcessor(
                            ts = sweepTs,
                            wallet = wallet,
                            processor = "JUPITER_SHUTDOWN_SWEEP",
                            requestedUiQty = balanceUi,
                            sellTradeKey = tokenSweepKey,
                            traderTag = "SWEEP",
                        ) ?: throw RuntimeException("Sweep balance proof unavailable")
                        quote = getQuoteWithSlippageGuard(
                            mint, JupiterApi.SOL_MINT, sweepPlan.rawAmount, slip,
                            isBuy = false, sellTaker = wallet.publicKeyB58)
                    } catch (e: Exception) {
                        sweepLastEx = e
                        onLog("⚠️ SWEEP $symbol: quote ${slip}bps failed — ${e.message?.take(50)}", mint)
                        Thread.sleep(250)
                        continue@sweep
                    }
                    // Got a quote at this tier — try to broadcast.
                    try {
                        val txResultSweep = buildTxWithRetry(
                            quote, wallet.publicKeyB58, dynamicSlippageMaxBps = (slip * 5).coerceIn(slip, 9999),
                            senderTipLamports = effectiveSenderTipLamports(c, urgent = true),
                        )
                        security.enforceSignDelay()
                        val useJito = c.jitoEnabled && !quote.isUltra
                        val ultraReqId = if (quote.isUltra) txResultSweep.requestId else null
                        sweepSig = sellSend8085(wallet, mint, txResultSweep,
                            useJito, effectiveJitoTipLamports(c, urgent = true),
                            ultraReqId, c,
                        ).signature
                        break@sweep
                    } catch (bex: Exception) {
                        sweepLastEx = bex
                        val safeSweep = security.sanitiseForLog(bex.message ?: "unknown")
                        val isSweepSlip = safeSweep.contains("0x1788", ignoreCase = true) ||
                                          safeSweep.contains("0x1789", ignoreCase = true) ||
                                          safeSweep.contains("TooLittleSolReceived", ignoreCase = true) ||
                                          safeSweep.contains("Slippage", ignoreCase = true)
                        if (isSweepSlip) {
                            onLog("⚡ SWEEP $symbol: SLIPPAGE @ ${slip}bps — escalating to next tier", mint)
                            continue@sweep
                        }
                        // Non-slippage broadcast failure — bubble out of the loop.
                        throw bex
                    }
                }
                if (quote == null || sweepSig == null) {
                    onLog("🚨 SWEEP $symbol: ladder exhausted (${sweepLastEx?.message?.take(60) ?: "no quote"}). Token left in wallet.", mint)
                    continue
                }
                onLog("✅ SWEEP SOLD $symbol: ${balanceUi.fmt(4)} → SOL | sig=${sweepSig.take(16)}…", mint)
                LiveTradeLogStore.log(
                    tokenSweepKey, mint, symbol, "SWEEP",
                    LiveTradeLogStore.Phase.SWEEP_TOKEN_DONE,
                    "✅ Sold ${balanceUi.fmt(4)} → SOL",
                    sig = sweepSig, tokenAmount = balanceUi, traderTag = "SWEEP",
                )
                soldCount++
            } catch (e: Exception) {
                onLog("🚨 SWEEP $symbol FAILED: ${e.message?.take(80)} — token remains in wallet", mint)
                LiveTradeLogStore.log(
                    tokenSweepKey, mint, symbol, "SWEEP",
                    LiveTradeLogStore.Phase.SWEEP_TOKEN_FAILED,
                    "🚨 Sweep failed: ${e.message?.take(120)} — token remains in wallet",
                    traderTag = "SWEEP",
                )
                ErrorLogger.error("Executor", "Shutdown sweep failed for $mint: ${e.message}", e)
            }
        }

        onLog("✅ SHUTDOWN SWEEP COMPLETE: sold $soldCount/${sellable.size} holdings to SOL", "shutdown")
        LiveTradeLogStore.log(
            sweepKey, "wallet", "sweep", "SWEEP",
            LiveTradeLogStore.Phase.SWEEP_DONE,
            "Sweep complete — $soldCount/${sellable.size} sold to SOL",
            traderTag = "SWEEP",
        )
        onNotify(
            "✅ Wallet swept",
            "Sold $soldCount of ${sellable.size} holdings back to SOL",
            com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO,
        )
        return soldCount
    }

    // ── Jupiter helpers ───────────────────────────────────────────────

    private fun getQuoteWithSlippageGuard(
        inMint: String, outMint: String, amount: Long, slippageBps: Int,
        inputSol: Double = 0.0,
        isBuy: Boolean = true,
        sellTaker: String? = null,  // V5.9.468 — pubkey for taker-bound binding sell order
        buyTaker: String? = null,   // V5.0.7241 — pubkey for taker-bound binding BUY order
    ): com.lifecyclebot.network.SwapQuote {
        if (!isBuy) {
            // V5.9.468 — RCA fix: previously called getQuote() (non-binding /order
            // without taker) which always succeeded for RFQ providers even when
            // they would reject the binding order, leaving the sell to fail
            // silently in buildSwapTx. Now we request the binding order at
            // quote time when we have the taker pubkey, so RFQ rejections
            // surface as SELL_QUOTE_FAIL rather than ghosting the trade.
            // 8079: this shared helper is called by the stand-alone partial
            // route too, which is not wrapped by liveSell's ExitHttpScope.
            // Preserve the 5s quote budget inside the sell-priority scope so
            // the app's own provider backoff cannot reject profit-taking.
            return com.lifecyclebot.network.ExitHttpScope7314.run {
                com.lifecyclebot.network.ExitQuoteBudget7863.run {
                    if (!sellTaker.isNullOrBlank()) jupiter.getQuoteWithTaker(inMint, outMint, amount, slippageBps, sellTaker)
                    else jupiter.getQuote(inMint, outMint, amount, slippageBps)
                }
            }.also { SellLanding8368.noteQuoted8368(it) }  // V5.0.8368 — the quote's age decides a re-quote before its first build
        }
        // V5.0.7241 — SOURCE FIX for the exact sibling of the V5.9.468 sell
        // bug on the BUY side. Runtime 7240 showed quoteOk=3/swapBuilt=0:
        // the non-binding phase-1 Ultra quote always "succeeds", then
        // buildUltraTx's fresh taker-bound phase-2 /order call gets RFQ-
        // declined with nothing upstream ever seeing it. Passing buyTaker
        // makes SlippageGuard request the binding order AT QUOTE TIME so
        // an RFQ decline surfaces here as a quote failure (retryable/
        // escalatable) instead of a silent dead end at the builder.
        // V5.0.7321 — a LIVE BUY quote (taker-bound) runs in the execution
        // scope, like exits: a shared lockout armed by some other caller's
        // 401/429 must not refuse the buy before it reaches Jupiter.
        val validated = if (!buyTaker.isNullOrBlank()) {
            com.lifecyclebot.network.ExitHttpScope7314.run {
                slippageGuard.validateQuote(inMint, outMint, amount, slippageBps, inputSol, buyTaker)
            }
        } else slippageGuard.validateQuote(inMint, outMint, amount, slippageBps, inputSol, buyTaker)
        if (!validated.isValid) {
            throw Exception(validated.rejectReason)
        }
        return validated.quote
    }

    /** A separate method keeps the quote/build/simulation control flow out of liveBuy's DEX code. */
    private data class JupiterBuyPreparation8090(
        val quote: com.lifecyclebot.network.SwapQuote? = null,
        val transaction: com.lifecyclebot.network.SwapTxResult? = null,
        val directFill: Pair<String, Double>? = null,
        val useJito: Boolean = false,
        val jitoTip: Long = 0L,
        val pumpFill9031: Boolean = false,   // V5.0.9031 — [directFill] came from the pump.fun curve route after Jupiter had no quote
        val dbcFill9119: Boolean = false,    // V5.0.9119 — [directFill] came from the local Meteora DBC route
    )

    /** V5.0.9031 — this thread's live buy reached the Jupiter leg without the pump.fun curve route having been tried. */
    private val pumpNotTried9031 = ThreadLocal<Boolean>()

    /**
     * V5.0.9031 §NO_QUOTE_ON_A_CURVE_IS_THE_CURVE'S_TURN — 26 Nov 20:53: J6WymB (pump.fun, 19 s old, $5.1k) passed the gate
     * 2 s after its launch fire and its buy ended BUY_TERMINAL_ROUTE_FAIL:NO_QUOTE:JUPITER_QUOTE_EXHAUSTED; fireClock9025
     * shows 2 of 9 fires ending GATE_ALLOWED_NOT_LANDED. The owner's route rule (8693) sends a pump.fun curve coin to
     * PumpPortal only when Jupiter has no route; the order is chosen by a bounded quote probe before the buy, and a probe
     * that has not answered (or answered for an aggregator that then cannot quote) leaves Jupiter first. Jupiter does not
     * route a coin seconds old, so the ladder exhausted and the ticket ended, with the curve route never tried. A launch has
     * no second attempt.
     * When the Jupiter ladder ends with no quote for a coin on an active pump.fun curve, the curve route is tried in the same
     * attempt: nothing was built, signed or sent by the Jupiter leg, so there is one spend. The same checks as the
     * PumpPortal-first path stand before it: the processor's amount plan, the curve mark against the decision price (a
     * consumed edge is not bought, EntryEconomics8329) and no route to a mint PumpPortal has just failed (pumpFallback8173).
     * Null when the curve route is not allowed or did not fill; the caller then ends the ticket NO_QUOTE as before.
     */
    private fun pumpAfterNoQuote9031(
        ts: TokenState, wallet: SolanaWallet, effectiveSol: Double, c: com.lifecyclebot.data.BotConfig, tradeKey: String,
        intent8198: ExecutableOpenGate.ExecutionIntent, submission8397: BuySubmissionReceipt8397,
    ): Pair<String, Double>? {
        // V5.0.9364 — and a graduated pump.fun coin on its PumpSwap pool, built locally from the pool's reserves (the same
        //    eligibility the route choice above already gives it, pumpPortalAutoEligible4559 / 9118): 5.0.9362 live, Jupiter's
        //    "no quote" ended two approved live tickets (LIVE_BUY_NOT_OPENED_7948:BUY_TERMINAL_ROUTE_FAIL:NO_QUOTE:JUPITER)
        if (!onActivePumpCurve8693(ts.mint) && !localPumpPool9118(ts.mint)) return null
        if (try { com.lifecyclebot.engine.truth.LaunchCohort8173.pumpFallback8173(ts.mint) } catch (_: Throwable) { true }) return null
        val plan = recalcBuyPlanForProcessor(ts = ts, wallet = wallet, processor = "PUMPPORTAL_BUY", requestedSol = effectiveSol,
            priorityFeeSol = 0.0001, jitoTipLamports = effectiveJitoTipLamports(c, urgent = false), tradeKey = tradeKey, traderTag = "MEME") ?: return null
        if (com.lifecyclebot.engine.truth.EntryEconomics8329.markRefusal8329(ts, intent8198, plan.solAmount) != null) {
            try { PipelineHealthCollector.labelInc("BUY_PUMP_AFTER_NO_QUOTE_9031_EDGE_CONSUMED") } catch (_: Throwable) {}
            return null
        }
        try {
            PipelineHealthCollector.labelInc("BUY_PUMP_AFTER_NO_QUOTE_9031_TRIED")
            ForensicLogger.lifecycle("BUY_PUMP_AFTER_NO_QUOTE_9031", "mint=${ts.mint.take(10)} symbol=${ts.symbol} sol=${plan.solAmount}")
        } catch (_: Throwable) {}
        val fill = tryPumpPortalBuy(ts = ts, wallet = wallet, solAmount = plan.solAmount, slipPct = costPumpBuySlip8151(ts, plan.solAmount),
            priorityFeeSol = 0.0001, useJito = c.jitoEnabled, jitoTipLamports = effectiveJitoTipLamports(c, urgent = false),
            tradeKey = tradeKey, traderTag = "MEME", submission8397 = submission8397)
        try { PipelineHealthCollector.labelInc(if (fill != null) "BUY_PUMP_AFTER_NO_QUOTE_9031_FILLED" else "BUY_PUMP_AFTER_NO_QUOTE_9031_NOT_FILLED") } catch (_: Throwable) {}
        return fill
    }

    /**
     * V5.0.9201 — the real-price-lock sanity quote (a Jupiter quote at 300 bps for a PUMP-router quote that surfaced no price
     * impact), started when the route's quote lands so it runs beside the swap build. Null when the lock does not apply.
     * 37 live buys 1-2 Dec: BUY_QUOTE_OK -> BUY_TX_BUILT p50 0.5 s, max 7.9 s (Warren), this quote sitting in that segment.
     */
    private fun sanityQuote9201(q: com.lifecyclebot.network.SwapQuote?, effectiveSol: Double, mint: String): java.util.concurrent.Future<com.lifecyclebot.network.SwapQuote?>? {
        if (q == null) return null
        val routerStr = try { q.router.uppercase() } catch (_: Throwable) { "" }
        if (q.priceImpactPct != 0.0 || !routerStr.contains("PUMP")) return null
        val lamports = try { (effectiveSol * 1_000_000_000L).toLong() } catch (_: Throwable) { 0L }
        if (lamports <= 0L) return null
        return try {
            sanityPool9201.submit(java.util.concurrent.Callable<com.lifecyclebot.network.SwapQuote?> {
                try { jupiter.getQuote(inputMint = JupiterApi.SOL_MINT, outputMint = mint, amountRaw = lamports, slippageBps = 300) } catch (_: Throwable) { null }
            })
        } catch (_: Throwable) { null }
    }
    private val sanityPool9201: java.util.concurrent.ExecutorService by lazy {
        java.util.concurrent.Executors.newCachedThreadPool { r -> Thread(r, "buy-sanity-9201").apply { isDaemon = true } }
    }

    private fun prepareJupiterBuy8090(
        ts: TokenState, wallet: SolanaWallet, sol: Double, effectiveSol: Double,
        tradeKey: String, c: com.lifecyclebot.data.BotConfig,
        buyTerminalFail: (String) -> Unit,
        intent8198: ExecutableOpenGate.ExecutionIntent,
        submission8397: BuySubmissionReceipt8397,
    ): JupiterBuyPreparation8090? {
        val buyBaseSlippage = DecisionWindow9145.buySlippageBps9145(c.slippageBps)   // V5.0.9145 — within the 2 % decision band
        val slippageLadder = DecisionWindow9145.buyLadder9145(buyBaseSlippage)
        var quote: com.lifecyclebot.network.SwapQuote? = null
        var lastQuoteError: Exception? = null
        var txResult: com.lifecyclebot.network.SwapTxResult? = null
        var useJito = false
        var jitoTip = 0L
        // V5.0.7325 — Raydium is the third buy builder (see tryRaydiumBuy7325).
        var raydiumBuy7325: Pair<String, Double>? = null
        // V5.0.9119 — a coin on a proven Meteora DBC curve is built and sent locally first (no Jupiter quote / build / simulate)
        tryMeteoraDbcBuy9119(ts, wallet, sol, tradeKey, c, submission8397, intent8198)?.let {
            return JupiterBuyPreparation8090(directFill = it, dbcFill9119 = true)
        }

        // V5.0.7327 — the Jupiter quote lives inside this block so it smart-casts; the outer `quote` is published at the end.
        var jq7325: com.lifecyclebot.network.SwapQuote? = null
        // V5.0.8089 — Jupiter's swap builder has been answering 5xx: try the Raydium builder first for this
        // buy (venue pivot, advisory). Jupiter is still attempted below when Raydium has no pool.
        if (JupiterApi.swapBuildDegraded8089()) {
            try { PipelineHealthCollector.labelInc("LIVE_BUY_VENUE_FIRST_JUPITER_DEGRADED_8089") } catch (_: Throwable) {}
            raydiumBuy7325 = tryRaydiumBuy7325(ts, wallet, sol, tradeKey, submission8397, intent8198)
            if (raydiumBuy7325 != null) return JupiterBuyPreparation8090(directFill = raydiumBuy7325)
        }
        // V5.9.495d — explicit Ultra-first signal for forensics.
        // getQuoteWithSlippageGuard internally tries Jupiter Ultra v2
        // first then falls back to v6 Metis on RFQ rejection — log
        // that intent so the operator can see we're escalating from
        // PUMP-FIRST → JUPITER ULTRA, not silently jumping straight
        // to Metis. Operator: "should always revert to ultra".
        LiveTradeLogStore.log(
            tradeKey, ts.mint, ts.symbol, "BUY",
            LiveTradeLogStore.Phase.INFO,
            "↩ FALLBACK → Jupiter Ultra (v2) primary, v6 Metis secondary | ladder=${slippageLadder.joinToString("/")}bps",
            solAmount = sol, traderTag = "MEME",
        )
        // V5.0.3959 — Jupiter quote must never be silent/disabled. Always try it;
        // transient provider errors fail only this quote attempt/candidate.
        // V5.0.8488 — the SOL balance plan is read once per buy (it was re-read from RPC on every slippage rung), and a
        // rate-limited / unreachable Jupiter ends the ladder: more slippage cannot answer a 429.
        var buyPlan8488: ProcessorAmountPlanner.BuyPlan? = null
        for (slip in slippageLadder) {
            buyPhase("QUOTE_REQUESTED")
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_QUOTE_TRY,
                "Quote attempt @ ${slip}bps",
                slippageBps = slip, solAmount = sol, traderTag = "MEME",
            )
            try {
                val jupiterBuyPlan = buyPlan8488 ?: (recalcBuyPlanForProcessor(
                    ts = ts,
                    wallet = wallet,
                    processor = "JUPITER_ULTRA_METIS_BUY",
                    requestedSol = effectiveSol,
                    priorityFeeSol = 0.0,
                    jitoTipLamports = effectiveJitoTipLamports(c, urgent = false),
                    tradeKey = tradeKey,
                    traderTag = "MEME",
                ) ?: throw Exception("BUY_BALANCE_PLAN_UNAVAILABLE")).also { buyPlan8488 = it }
                jq7325 = getQuoteWithSlippageGuard(
                    JupiterApi.SOL_MINT, ts.mint, jupiterBuyPlan.lamports,
                    slip.coerceAtMost(500), jupiterBuyPlan.solAmount,
                    buyTaker = wallet.publicKeyB58,  // V5.0.7241 — bind at quote time
                )
                if (jq7325 != null) {
                    if (slip != buyBaseSlippage) onLog("BUY: quote OK at ${slip}bps slippage", ts.mint)
                    buyPhase("QUOTE_OK")
                    // V5.0.9115 — the final sign's sell-back proof starts now and runs beside the build and simulation
                    try { com.lifecyclebot.engine.truth.SellProof9115.start9115(ts.mint, jq7325?.outAmount ?: 0L, { raw -> jupiter.getQuote(ts.mint, JupiterApi.SOL_MINT, raw, 1_500) }) } catch (_: Throwable) {}
                    LiveTradeLogStore.log(
                        tradeKey, ts.mint, ts.symbol, "BUY",
                        LiveTradeLogStore.Phase.BUY_QUOTE_OK,
                        "Quote OK @ ${slip}bps | impact=${jq7325.priceImpactPct.fmt(2)}% | router=${jq7325.router.ifBlank { "?" }}",
                        slippageBps = slip, traderTag = "MEME",
                    )
                    break
                }
            } catch (e: Exception) {
                lastQuoteError = e
                val msg = e.message ?: "unknown"
                onLog("BUY: quote ${slip}bps failed — ${msg.take(50)}", ts.mint)
                LiveTradeLogStore.log(
                    tradeKey, ts.mint, ts.symbol, "BUY",
                    LiveTradeLogStore.Phase.BUY_QUOTE_FAIL,
                    "Quote ${slip}bps FAILED: ${msg.take(80)}",
                    slippageBps = slip, traderTag = "MEME",
                )
                if (com.lifecyclebot.engine.truth.BuyStageTiming.quoteUnreachable(msg)) {
                    try { PipelineHealthCollector.labelInc("BUY_QUOTE_LADDER_ENDED_UNREACHABLE_8488") } catch (_: Throwable) {}
                    break
                }
                Thread.sleep(250)
            }
        }
        if (jq7325 == null) {
            raydiumBuy7325 = tryRaydiumBuy7325(ts, wallet, sol, tradeKey, submission8397, intent8198)
            if (raydiumBuy7325 != null) return JupiterBuyPreparation8090(directFill = raydiumBuy7325)
            // V5.0.9031 — Jupiter has no quote: a coin on an active pump.fun curve takes the curve route in this same attempt.
            if (pumpNotTried9031.get() == true) {
                pumpNotTried9031.remove()
                pumpAfterNoQuote9031(ts, wallet, effectiveSol, c, tradeKey, intent8198, submission8397)?.let { return JupiterBuyPreparation8090(directFill = it, pumpFill9031 = true) }
            }
            onLog("🚫 BUY ABORTED: all slippage levels failed (${slippageLadder.joinToString()}bps): ${lastQuoteError?.message?.take(80)}", ts.mint)
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_FAILED,
                "ABORTED — all ${slippageLadder.size} slippage attempts failed",
                traderTag = "MEME",
            )
            PipelineTracer.executorFailed(ts.symbol, ts.mint, "LIVE", "QUOTE_EXHAUSTED")
            // V5.0.3679 — counter increment so EXEC_LIVE_BUY_FAIL reflects reality.
            try { com.lifecyclebot.engine.ForensicLogger.exec(
                "LIVE_BUY_FAIL", ts.symbol,
                "mint=${ts.mint.take(10)} sol=$sol reason=QUOTE_EXHAUSTED",
            ) } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("JUPITER_QUOTE_FAIL") } catch (_: Throwable) {}
            val terminal = "NO_QUOTE:JUPITER_QUOTE_EXHAUSTED"
            buyTerminalFail("BUY_TERMINAL_ROUTE_FAIL:$terminal")
            return null
        }

        val qGuard = security.validateQuote(BuyImpact9228.forGuard9228(ts, jq7325, intent8198), isBuy = true, inputSol = sol)   // V5.0.9228
        if (qGuard is GuardResult.Block) {
            onLog("🚫 Quote rejected: ${qGuard.reason}", ts.mint)
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_FAILED,
                "Quote rejected by SecurityGuard: ${qGuard.reason}",
                traderTag = "MEME",
            )
            // V5.0.3679 — counter increment.
            try { com.lifecyclebot.engine.ForensicLogger.exec(
                "LIVE_BUY_FAIL", ts.symbol,
                "mint=${ts.mint.take(10)} sol=$sol reason=QUOTE_REJECTED:${qGuard.reason.take(60)}",
            ) } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("JUPITER_QUOTE_REJECTED") } catch (_: Throwable) {}
            buyTerminalFail("BUY_TERMINAL_ROUTE_FAIL:QUOTE_REJECTED_${qGuard.reason.take(40)}")
            return null
        }
        // V5.0.4187 — REAL PRICE LOCK on BUY (Fix B1). Operator V5.0.4186
        // dump: bought BCLiquFq, lost -96.1% on the way out. The quote
        // appeared fine at buy time because PumpPortal/PumpFunDirect
        // does NOT surface priceImpactPct (Executor.kt:11358 explicitly
        // sets it to 0.0 for those routers) — so SecurityGuard's
        // MAX_PRICE_IMPACT_PCT=3% guard is bypassed entirely for the
        // bonding-curve universe where most rugs happen. Mitigation:
        // when the primary quote's router is PumpPortal/PumpFunDirect
        // AND priceImpactPct == 0.0 (unsurfaced), request a Jupiter
        // sanity quote on the same notional. If Jupiter (which DOES
        // surface impact) reports impact > 8% on the same buy, abort —
        // the pool liquidity is thinner than the bonding curve claims.
        // V5.0.9201 — the real-price-lock sanity quote is asked beside the swap build, not before it (it was a second
        //   sequential Jupiter quote between BUY_QUOTE_OK and BUY_TX_BUILT); its verdict still stands before the simulation.
        val sanity9201 = sanityQuote9201(jq7325, effectiveSol, ts.mint)
        var executionQuote7688 = requireNotNull(jq7325) { "JUPITER_QUOTE_MISSING_BEFORE_BUILD_7688" }
        var txResultLocal = buildBuyTxOrRaydium8089(ts, wallet, sol, tradeKey, executionQuote7688, c, submission8397, intent8198) { raydiumBuy7325 = it }
            ?: return JupiterBuyPreparation8090(directFill = raydiumBuy7325)  // V5.0.8089 — Jupiter /swap 5xx: the Raydium builder filled this buy instead
        run {
            val routerStr = try { jq7325?.router?.uppercase() ?: "" } catch (_: Throwable) { "" }
            if (sanity9201 != null) {
                run {
                    val jupSanityQuote = try { sanity9201.get() } catch (_: Throwable) { null }
                    if (jupSanityQuote != null) {
                        val jupImpact = jupSanityQuote.priceImpactPct
                        val pumpOut = (jq7325?.outAmount ?: 0L).toDouble()
                        val jupOut = jupSanityQuote.outAmount.toDouble()
                        val divergencePct = if (pumpOut > 0.0 && jupOut > 0.0) {
                            kotlin.math.abs(pumpOut - jupOut) / pumpOut * 100.0
                        } else 0.0
                        val impactTooHigh = jupImpact > 8.0
                        val divergedTooFar = divergencePct > 25.0
                        if (impactTooHigh || divergedTooFar) {
                            try {
                                ForensicLogger.lifecycle(
                                    "REAL_PRICE_LOCK_BUY_REJECT",
                                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} router=$routerStr jupImpact=${jupImpact.fmt(2)}% divergence=${divergencePct.fmt(1)}% reason=${if (impactTooHigh) "IMPACT_>8PCT" else "OUT_DIVERGE_>25PCT"} — refusing rug-prone buy",
                                )
                                PipelineHealthCollector.labelInc("REAL_PRICE_LOCK_BUY_REJECT")
                            } catch (_: Throwable) {}
                            onLog("🛡 REAL_PRICE_LOCK BUY: ${ts.symbol} jupImpact=${jupImpact.fmt(1)}% div=${divergencePct.fmt(1)}% — rug-prone, aborting", ts.mint)
                            LiveTradeLogStore.log(
                                tradeKey, ts.mint, ts.symbol, "BUY",
                                LiveTradeLogStore.Phase.BUY_FAILED,
                                "RealPriceLock rejected: jupImpact=${jupImpact.fmt(2)}% divergence=${divergencePct.fmt(1)}%",
                                traderTag = "MEME",
                            )
                            buyTerminalFail("BUY_TERMINAL_REAL_PRICE_LOCK:${if (impactTooHigh) "IMPACT" else "DIVERGE"}")
                            return null
                        } else {
                            try {
                                ForensicLogger.lifecycle(
                                    "REAL_PRICE_LOCK_BUY_CONFIRMED",
                                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} router=$routerStr jupImpact=${jupImpact.fmt(2)}% divergence=${divergencePct.fmt(1)}% — gain real, proceeding",
                                )
                                PipelineHealthCollector.labelInc("REAL_PRICE_LOCK_BUY_CONFIRMED")
                            } catch (_: Throwable) {}
                        }
                    } else {
                        // Jupiter quote unavailable — can't sanity check.
                        // Failure-soft: allow the buy (consistent with sell-side
                        // RealPriceLock policy). Counter logs for visibility.
                        try { PipelineHealthCollector.labelInc("REAL_PRICE_LOCK_BUY_JUP_UNAVAILABLE") } catch (_: Throwable) {}
                    }
                }
            }
        }

        executionQuote7688 = txResultLocal.executionQuote8521 ?: executionQuote7688
        txResult = txResultLocal
        buyPhase("SWAP_BUILT")
        LiveTradeLogStore.log(
            tradeKey, ts.mint, ts.symbol, "BUY",
            LiveTradeLogStore.Phase.BUY_TX_BUILT,
            "Tx built | router=${txResultLocal.router} | rfq=${txResultLocal.isRfqRoute}",
            traderTag = "MEME",
        )

        // superseded by V5.0.9235 — was: var simErr = jupiter.simulateSwap(txResultLocal.txBase64, wallet.rpcUrl) — owner, 4 Dec 01:44:
        //    "remove it unless outright needed": the buy's minimum-out binds on chain; the simulation walked the RPC ladder serially
        val sim9235 = BuySim9235.jupiterBuySim9235().also { BuySim9235.noteJupiter9235(it) }
        var simErr: String? = if (sim9235) jupiter.simulateSwap(txResultLocal.txBase64, wallet.rpcUrl) else null
        var refresh7688 = 0
        while (JupiterApi.retryableSlippageSimulation7688(simErr) && refresh7688 < 2) {
            refresh7688++
            // No transaction has been signed/submitted. Refresh the whole quote/build pair one rung UP the ladder (Jupiter
            // 6001 = SlippageToleranceExceeded): it re-quoted at the same tolerance, so the ladder never escalated inside one
            // buy intent and both refreshes failed the same way.
            val cur7688 = executionQuote7688.raw.optInt("slippageBps", buyBaseSlippage)
            val slip7688 = (slippageLadder.firstOrNull { it > cur7688 } ?: slippageLadder.last()).coerceIn(1, 500)
            PipelineHealthCollector.labelInc("LIVE_BUY_SLIPPAGE_REQUOTE_7688")
            LiveTradeLogStore.log(tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_QUOTE_TRY,
                "Simulation slippage exceeded; fresh quote ${refresh7688}/2 @ ${slip7688}bps",
                slippageBps = slip7688, traderTag = "MEME")
            val fresh7688 = getQuoteWithSlippageGuard(
                JupiterApi.SOL_MINT, ts.mint, executionQuote7688.inAmount,
                slip7688, effectiveSol, buyTaker = wallet.publicKeyB58,
            ) ?: throw Exception("SLIPPAGE_REFRESH_NO_QUOTE_7688")
            val guard7688 = security.validateQuote(BuyImpact9228.forGuard9228(ts, fresh7688, intent8198), isBuy = true, inputSol = effectiveSol)   // V5.0.9228
            if (guard7688 is GuardResult.Block) throw Exception("SLIPPAGE_REFRESH_QUOTE_REJECTED_7688:${guard7688.reason}")
            executionQuote7688 = fresh7688
            txResultLocal = buildTxWithRetry(fresh7688, wallet.publicKeyB58,
                senderTipLamports = costSenderTip8151(c, urgent = false, ordinary = entryOrdinary8151(ts.mint), entry = true, ticketSol8369 = effectiveSol, mint8369 = ts.mint), ordinary8151 = entryOrdinary8151(ts.mint))
            executionQuote7688 = txResultLocal.executionQuote8521 ?: executionQuote7688
            txResult = txResultLocal
            simErr = jupiter.simulateSwap(txResultLocal.txBase64, wallet.rpcUrl)
        }
        if (simErr != null) {
            if (simErr.startsWith("RPC error:") || simErr.startsWith("Simulate failed: null")) {
                // V5.9.753 — Emergent ticket item #2. PREVIOUSLY this branch
                // proceeded with the broadcast on RPC simulation failure (the
                // "Sim RPC unavailable — proceeding" path). Operator forensics
                // showed real funds being committed on the back of a missing
                // preflight. Live mode must NEVER skip simulation — abort.
                onLog("🛑 LIVE BUY ABORTED [${ts.symbol}]: simulation RPC unavailable ($simErr)", ts.mint)
                ErrorLogger.warn("Executor",
                    "[EXECUTION/LIVE_BUY_BLOCKED_SIM_UNAVAILABLE] ${ts.symbol}: $simErr — refusing to broadcast without preflight")
                LiveTradeLogStore.log(
                    tradeKey, ts.mint, ts.symbol, "BUY",
                    LiveTradeLogStore.Phase.BUY_SIM_FAIL,
                    "LIVE_BUY_BLOCKED_SIM_UNAVAILABLE — ${simErr.take(80)}",
                    traderTag = "MEME",
                )
                onNotify("🛑 Live buy aborted",
                    "${ts.symbol} — simulation RPC unavailable",
                    com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
                PipelineTracer.executorFailed(ts.symbol, ts.mint, "LIVE", "LIVE_BUY_BLOCKED_SIM_UNAVAILABLE")
                try { PipelineHealthCollector.labelInc("RPC_SIMULATION_UNAVAILABLE") } catch (_: Throwable) {}
                throw Exception("LIVE_BUY_BLOCKED_SIM_UNAVAILABLE: $simErr")
            } else {
                // Actual swap simulation failure (bad accounts, insufficient funds, etc.)
                onLog("Swap simulation failed: $simErr", ts.mint)
                LiveTradeLogStore.log(
                    tradeKey, ts.mint, ts.symbol, "BUY",
                    LiveTradeLogStore.Phase.BUY_SIM_FAIL,
                    "Sim FAILED: ${simErr.take(120)}",
                    traderTag = "MEME",
                )
                throw Exception(simErr)
            }
        } else {
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_SIM_OK,
                if (sim9235) "Sim OK" else "Sim skipped (V5.0.9235: minimum-out binds on chain; Jupiter buys are landing)",
                traderTag = "MEME",
            )
        }

        security.enforceSignDelay()
        val finalQuoteGuard8521 = security.validateQuote(BuyImpact9228.forGuard9228(ts, executionQuote7688, intent8198), isBuy = true, inputSol = effectiveSol)   // V5.0.9228
        if (finalQuoteGuard8521 is GuardResult.Block) { buyTerminalFail("BUY_TERMINAL_FINAL_QUOTE_REJECTED_8521:${finalQuoteGuard8521.reason}"); return null }
        SizingQuoteRecheck8153.preBroadcastQuoteRefusal8167(ts, sol, executionQuote7688, intent8198 = intent8198)?.let { buyTerminalFail("BUY_TERMINAL_PRE_BROADCAST_ECONOMICS:$it"); return null }  // V5.0.8167 — final quote economics
        com.lifecyclebot.engine.truth.EntryEconomics8329.jupiterQuoteRefusal8329(ts, intent8198, effectiveSol, executionQuote7688)?.let { buyTerminalFail(it); return null }
        EntryContinuity8418.jupiterRefusal8418(ts, intent8198, jq7325, executionQuote7688, buyBaseSlippage)?.let { buyTerminalFail("BUY_TERMINAL_$it"); return null }  // V5.0.8418 — the exact approved decision
        // V5.0.8850 — 8848 could buy the prior chart stage even after fresh prints showed a sell-off while quoting.
        // In-memory only, and only when a NEW post-FDG mark exists; never delays an unchanged fast entry.
        com.lifecyclebot.engine.truth.TradePlan7739.preBroadcastStageRefusal8850(
            ts, maxOf(intent8198.createdAt, intent8198.executableMarkTimestampMs6613))
            ?.let { buyTerminalFail("BUY_TERMINAL_$it"); return null }

        useJito = c.jitoEnabled && !executionQuote7688.isUltra
        jitoTip = effectiveJitoTipLamports(c, urgent = false)

        // V5.0.8521 — an indicative quote can pass while its allowed minimum fill is net-negative.
        // The built transaction's tolerance and actual Sender/Jito fee must still clear the decision target.
        val buyTip8521 = if (txResultLocal.senderCompatible) txResultLocal.senderTipLamports else if (useJito) jitoTip else 0L
        val buyFixed8521 = (RoundTrip8418.plannedLegFeeLamportsNow8418() + buyTip8521.coerceAtLeast(0L)) / 1_000_000_000.0
        com.lifecyclebot.engine.truth.EntryEconomics8329.jupiterFloorRefusal8521(
            ts, intent8198, effectiveSol, executionQuote7688, txResultLocal.dynSlipPickedBps, buyFixed8521,
            builtSimulatedOutRaw8521 = txResultLocal.dynSlipOtherAmountRaw8521,
        )?.let { buyTerminalFail("BUY_TERMINAL_$it"); return null }

        if (executionQuote7688.isUltra) {
            onLog("🚀 Broadcasting via Jupiter Ultra (Beam MEV protection)…", ts.mint)
        } else if (useJito) {
            onLog("⚡ Broadcasting buy tx via Jito MEV protection…", ts.mint)
        } else {
            onLog("Broadcasting buy tx…", ts.mint)
        }
        LiveTradeLogStore.log(
            tradeKey, ts.mint, ts.symbol, "BUY",
            LiveTradeLogStore.Phase.BUY_BROADCAST,
            "Broadcasting | route=${if (executionQuote7688.isUltra) "ULTRA" else if (useJito) "JITO" else "RPC"}",
            traderTag = "MEME",
        )
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("BUY_BROADCAST", "mint=${ts.mint.take(10)} symbol=${ts.symbol} route=${if (executionQuote7688.isUltra) "ULTRA" else if (useJito) "JITO" else "RPC"} sol=$sol") } catch (_: Throwable) {}
        quote = executionQuote7688
        return JupiterBuyPreparation8090(quote, txResult, raydiumBuy7325, useJito, jitoTip)

    }

    /**
     * V5.0.8089 — build the live buy through Jupiter; when the builder answers 5xx (503 Service Unavailable),
     * the quote is sound but the provider is down, so the buy pivots to the Raydium builder instead of aborting.
     * Returns the Jupiter tx, or null after Raydium filled the buy (reported through [onRaydiumFill]); any other
     * build failure, or a Raydium miss, rethrows the Jupiter error so the buy fails with its true cause.
     */
    private fun buildBuyTxOrRaydium8089(
        ts: TokenState, wallet: SolanaWallet, sol: Double, tradeKey: String,
        quote: com.lifecyclebot.network.SwapQuote, c: com.lifecyclebot.data.BotConfig,
        submission8397: BuySubmissionReceipt8397,
        intent8198: ExecutableOpenGate.ExecutionIntent,
        onRaydiumFill: (Pair<String, Double>) -> Unit,
    ): com.lifecyclebot.network.SwapTxResult? {
        return try {
            buildTxWithRetry(quote, wallet.publicKeyB58, senderTipLamports = costSenderTip8151(c, urgent = false, ordinary = entryOrdinary8151(ts.mint), entry = true, ticketSol8369 = sol, mint8369 = ts.mint),
                ordinary8151 = entryOrdinary8151(ts.mint))  // V5.0.8151 — an ordinary entry is not an emergency
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (!JupiterApi.isTransientPostFailure8089(e.message)) throw e
            try { PipelineHealthCollector.labelInc("LIVE_BUY_BUILD_5XX_RAYDIUM_FALLBACK_8089") } catch (_: Throwable) {}
            LiveTradeLogStore.log(tradeKey, ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.INFO,
                "Jupiter builder unavailable (${e.message?.take(60)}) → RAYDIUM builder", solAmount = sol, traderTag = "MEME")
            val fill = tryRaydiumBuy7325(ts, wallet, sol, tradeKey, submission8397, intent8198)
            if (fill == null) {
                try { PipelineHealthCollector.labelInc("LIVE_BUY_BUILD_5XX_NO_VENUE_8089") } catch (_: Throwable) {}
                throw e
            }
            onRaydiumFill(fill)
            null
        }
    }

    private fun buildTxWithRetry(
        quote: com.lifecyclebot.network.SwapQuote, pubkey: String,
        dynamicSlippageMaxBps: Int? = null,
        senderTipLamports: Long = 0L,
        senderComputeUnitPriceMicroLamports: Long = 25_000L,
        ordinary8151: Boolean = false,   // V5.0.8151 — discretionary trade: medium CU price (CostTrim8151)
    ): com.lifecyclebot.network.SwapTxResult {
        return try {
            jupiter.buildSwapTx(quote, pubkey, dynamicSlippageMaxBps, senderTipLamports, senderComputeUnitPriceMicroLamports, ordinary8151)
        } catch (e: Exception) {
            ErrorLogger.warn("Executor", "⚠️ buildSwapTx attempt 1 failed: ${e.javaClass.simpleName} | ${e.message?.take(120)}")
            // V5.0.8089 — a Jupiter 5xx was already retried per host inside postOrThrow; a second full build
            // only burns the buy window, so the transient error goes straight to the venue pivot.
            if (JupiterApi.isTransientPostFailure8089(e.message)) throw e
            // V5.0.9333 — owner, 8 Dec: every buy, partial and sell inside 5 s of its decision, no added timers. The second
            // build went out after a fixed one-second sleep on the send thread; it goes at once (it is a fresh request).
            try { PipelineHealthCollector.labelInc("BUILD_RETRY_IMMEDIATE_9333") } catch (_: Throwable) {}
            try {
                jupiter.buildSwapTx(quote, pubkey, dynamicSlippageMaxBps, senderTipLamports, senderComputeUnitPriceMicroLamports, ordinary8151)
            } catch (e2: Exception) {
                ErrorLogger.error("Executor", "❌ buildSwapTx attempt 2 ALSO failed: ${e2.javaClass.simpleName} | ${e2.message?.take(120)}")
                throw e2
            }
        }
    }

    private fun tokenScale(rawAmount: Long): Double {
        return when {
            rawAmount >= 1_000_000_000_000L -> 1_000_000_000_000.0
            rawAmount >= 1_000_000_000L -> 1_000_000_000.0
            else -> 1_000_000.0
        }
    }

    // ── Treasury withdrawal ───────────────────────────────────────────

    fun executeTreasuryWithdrawal(
        requestedSol: Double,
        destinationAddress: String,
        wallet: com.lifecyclebot.network.SolanaWallet?,
        walletSol: Double,
    ): String {
        val solPx  = WalletManager.lastKnownSolPrice
        val result = TreasuryManager.requestWithdrawalAmount(requestedSol, solPx)

        if (!result.approved) {
            onLog("🏦 Withdrawal blocked: ${result.message}", "treasury")
            return "BLOCKED: ${result.message}"
        }

        val approved = result.approvedSol
        onLog("🏦 Treasury withdrawal: ${approved.fmt(4)}◎ → ${destinationAddress.take(16)}…", "treasury")

        // V5.9.751b — refuse paper fallback on treasury withdrawal when live.
        if (isPaperRT()) {
            TreasuryManager.executeWithdrawal(approved, solPx, destinationAddress)
            onLog("PAPER TREASURY WITHDRAWAL: ${approved.fmt(4)}◎", "treasury")
            return "OK_PAPER"
        }
        if (wallet == null) {
            ErrorLogger.error("Executor",
                "🚫 LIVE_TREASURY_WITHDRAWAL_REFUSED: wallet is NULL. Refusing paper-fallback withdrawal.")
            onLog("🚫 Treasury withdrawal blocked: wallet disconnected. Reconnect to continue.", "treasury")
            return "BLOCKED: wallet_disconnected"
        }

        if (!security.verifyKeypairIntegrity(wallet.publicKeyB58,
                cfg().walletAddress.ifBlank { wallet.publicKeyB58 })) {
            onLog("🛑 Keypair check failed — withdrawal aborted", "treasury")
            return "BLOCKED: keypair"
        }

        return try {
            val sig = wallet.sendSol(destinationAddress, approved)
            TreasuryManager.executeWithdrawal(approved, solPx, destinationAddress)
            onLog("✅ LIVE TREASURY WITHDRAWAL: ${approved.fmt(4)}◎ | sig=${sig.take(16)}…", "treasury")
            onNotify("🏦 Treasury Withdrawal",
                "Sent ${approved.fmt(4)}◎ → ${destinationAddress.take(12)}…",
                com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
            "OK:$sig"
        } catch (e: Exception) {
            val safe = security.sanitiseForLog(e.message ?: "unknown")
            onLog("Treasury withdrawal FAILED: $safe", "treasury")
            "FAILED: $safe"
        }
    }

    fun sellOrphanedToken(mint: String, qty: Double, wallet: SolanaWallet): Boolean {
        // V5.9.779 — read mode from RuntimeModeAuthority (single source of truth).
        if (isPaperRT()) {
            onLog("🧹 Orphan sell skipped (paper mode): $mint", mint)
            return false
        }
        val c = cfg()
        
        return try {
            onLog("🧹 Attempting orphan sell: $mint ($qty tokens)", mint)
            if (qty <= 0.000001) {
                try {
                    ForensicLogger.lifecycle("ORPHAN_DUST_IGNORED", "mint=${mint.take(10)} qty=$qty reason=below_min_sellable_threshold")
                    PipelineHealthCollector.labelInc("ORPHAN_DUST_IGNORED")
                } catch (_: Throwable) {}
                return true
            }
            
            val sellUnits = resolveSellUnitsForMint(mint, qty, wallet = wallet)
            val sellSlippage = SellLanding8368.partialSellSlipBps8368(c.slippageBps, "ORPHAN_SELL", 3)   // V5.9.103: hard cap 5%; V5.0.8368 — policy floor

            // V5.0.6099 — ORPHAN ROUTE DATA RECOVERY. Prefer the live token
            // storage record so sell routing can use the same source/pool used at
            // buy/open. Only synthesize a blank shim if the mint is truly absent.
            val orphanTs = try { BotService.status.tokens[mint] } catch (_: Throwable) { null }
                ?: TokenState(mint = mint, symbol = "ORPHAN-${mint.take(4)}")
            val orphanKey = LiveTradeLogStore.keyFor(mint, System.currentTimeMillis())
            val orphanPumpFirst6099 = shouldTryPumpDirectFirst6099(orphanTs, "ORPHAN-SWEEP")
            val pumpSig = if (!orphanPumpFirst6099) {
                try { ForensicLogger.lifecycle("PUMP_DIRECT_SKIPPED_BUY_ROUTE_6099",
                    "mint=${mint.take(10)} label=ORPHAN-SWEEP priority=${sellRoutePriorityFromBuyRoute6099(orphanTs)} action=jupiter_first") } catch (_: Throwable) {}
                null
            } else tryPumpPortalSell(
                exitReason8168 = "ORPHAN_SWEEP",
                ts = orphanTs,
                wallet = wallet,
                tokenUnits = recalcSellPlanForProcessor(
                    ts = orphanTs,
                    wallet = wallet,
                    processor = "PUMPPORTAL_ORPHAN_SWEEP",
                    requestedUiQty = qty,
                    sellTradeKey = orphanKey,
                    traderTag = "ORPHAN",
                )?.rawAmount ?: return false,
                slipPct = 5,  // V5.9.1524 — 5% live sell cap
                priorityFeeSol = 0.0001,
                useJito = c.jitoEnabled,
                jitoTipLamports = effectiveJitoTipLamports(c, urgent = true),
                sellTradeKey = orphanKey,
                traderTag = "ORPHAN",
                labelTag = "ORPHAN-SWEEP",
            )

            if (pumpSig != null) {
                onLog("✅ Orphan sold via PumpPortal: $mint | sig=${pumpSig.take(16)}…", mint)
                onNotify("🧹 Orphan Cleanup",
                    "Sold leftover tokens via PumpPortal",
                    com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
                true
            } else {

            // Fallback: Jupiter Ultra → Metis ladder; fresh amount plan for this processor.
            val orphanJupiterPlan = recalcSellPlanForProcessor(
                ts = orphanTs,
                wallet = wallet,
                processor = "JUPITER_ULTRA_METIS_ORPHAN_SWEEP",
                requestedUiQty = qty,
                sellTradeKey = orphanKey,
                traderTag = "ORPHAN",
            ) ?: return false
            val quote = getQuoteWithSlippageGuard(
                mint, JupiterApi.SOL_MINT, orphanJupiterPlan.rawAmount, sellSlippage, isBuy = false)
            val txResult = buildTxWithRetry(
                        quote, wallet.publicKeyB58,
                        senderTipLamports = sellSenderTip8378(c, "ORPHAN_SELL", mint, urgent = false),
                    )
            
            val useJito = c.jitoEnabled && !quote.isUltra
            val jitoTip = effectiveJitoTipLamports(c, urgent = false)
            val ultraReqId = if (quote.isUltra) txResult.requestId else null
            
            val sig = try {
                sellSend8085(wallet, mint, txResult, useJito, jitoTip, ultraReqId, c).signature
            } catch (jupEx: Exception) {
                // Final PumpPortal retry at higher slip if Jupiter died too.
                val rescueKey = LiveTradeLogStore.keyFor(mint, System.currentTimeMillis())
                tryPumpPortalSell(
                    exitReason8168 = "ORPHAN_SWEEP",
                    ts = orphanTs,
                    wallet = wallet,
                    tokenUnits = recalcSellPlanForProcessor(
                        ts = orphanTs,
                        wallet = wallet,
                        processor = "PUMPPORTAL_ORPHAN_RESCUE",
                        requestedUiQty = qty,
                        sellTradeKey = rescueKey,
                        traderTag = "ORPHAN",
                    )?.rawAmount ?: throw jupEx,
                    slipPct = 5,  // V5.9.1524 — 5% live sell cap
                    priorityFeeSol = 0.0002,
                    useJito = c.jitoEnabled,
                    jitoTipLamports = effectiveJitoTipLamports(c, urgent = true),
                    sellTradeKey = rescueKey,
                    traderTag = "ORPHAN",
                    labelTag = "ORPHAN-RESCUE",
                ) ?: throw jupEx
            }
            val solBack = if (sig.startsWith("PHANTOM_")) 0.0 else quote.outAmount / 1_000_000_000.0
            
            onLog("✅ Orphan sold: $mint → ${solBack.fmt(4)} SOL | sig=${sig.take(16)}…", mint)
            onNotify("🧹 Orphan Cleanup",
                "Sold leftover tokens → ${solBack.fmt(4)} SOL",
                com.lifecyclebot.engine.NotificationHistory.NotifEntry.NotifType.INFO)
            true
            }
        } catch (e: Exception) {
            onLog("❌ Orphan sell failed for $mint: ${e.message}", mint)
            false
        }
    }
    
    // ═══════════════════════════════════════════════════════════════════════════════
    // V5.7.3: NETWORK SIGNAL AUTO-BUY
    // ═══════════════════════════════════════════════════════════════════════════════
    
    /**
     * Queue a network signal auto-buy
     * Called by NetworkSignalAutoBuyer when a signal triggers
     * 
     * TODO: Full implementation pending - currently returns false (disabled)
     */
    fun queueNetworkSignalBuy(
        mint: String,
        symbol: String,
        sizePct: Double,
        reason: String,
        isPaper: Boolean,
    ): Boolean {
        val c = cfg()

        // Safety: force paper mode if user hasn't opted into live but signal requested live
        // V5.9.779 — read mode from RuntimeModeAuthority for single source.
        if (!isPaper && isPaperRT()) {
            onLog("📡 Network signal buy rejected: paper mode only", mint)
            return false
        }

        // V5.9.451 — REAL IMPLEMENTATION (was a stub returning false since V5.7.3).
        // Looks up the current TokenState from BotService's watchlist so we
        // piggyback on every existing paperBuy/live-buy safety rail
        // (cap, duplicate-open guard, journal, sizing, anti-wash, etc.).
        val ts: TokenState? = try {
            val s = com.lifecyclebot.engine.BotService.status
            synchronized(s.tokens) { s.tokens[mint] }
        } catch (_: Exception) { null }

        if (ts == null) {
            onLog("📡 Network signal buy rejected: $symbol not in watchlist yet", mint)
            return false
        }
        if (ts.position.isOpen) {
            onLog("📡 Network signal buy skipped: $symbol already open", mint)
            return false
        }
        if (ts.lastPrice <= 0.0) {
            onLog("📡 Network signal buy skipped: $symbol has no price", mint)
            return false
        }

        // Resolve wallet balance for sizing (paper uses unified wallet)
        val walletSol = try {
            com.lifecyclebot.engine.BotService.status.getEffectiveBalance(isPaper)
        } catch (_: Exception) { 0.0 }
        val sizeSol = (walletSol * (sizePct / 100.0)).coerceAtLeast(0.001)
        if (sizeSol > walletSol) {
            onLog("📡 Network signal buy skipped: insufficient balance ${walletSol.fmt(3)} < ${sizeSol.fmt(3)}", mint)
            return false
        }

        return try {
            if (isPaper) {
                paperBuy(
                    ts = ts, sol = sizeSol, score = 60.0,
                    layerTag = "NETWORK_SIGNAL",
                    layerTagEmoji = "📡",
                )
            } else {
                // Live fallthrough via standard doBuy path (handles wallet + safety gates).
                doBuy(
                    ts = ts, sol = sizeSol, score = 60.0,
                    wallet = null, walletSol = walletSol,
                )
            }
            onLog("📡 NETWORK SIGNAL AUTO-BUY EXECUTED: $symbol size=${sizeSol.fmt(3)}◎ | $reason", mint)
            onNotify(
                "📡 Network Signal",
                "$symbol auto-buy ${sizeSol.fmt(3)}◎",
                NotificationHistory.NotifEntry.NotifType.INFO,
            )
            true
        } catch (e: Exception) {
            ErrorLogger.error("Executor", "Network signal buy failed for $symbol: ${e.message}", e)
            false
        }
    }

    private fun Double.fmt(d: Int = 6) = "%.${d}f".format(this)

    /**
     * V5.0.8266 — 8261: GOMO (MOONSHOT, 48 s old, PUMP_FUN_BC_SYNTHETIC mark) read -25 % with "evidence" true of every
     * fresh launch (thin liquidity, poor depth) and REALISED -6.9 %. The one read that says what a sell gets is the held
     * SELL QUOTE for the actual quantity (HeldExitQuote8189). Fresh and nowhere near -25 %: the catastrophe is a phantom
     * and the normal ladder keeps the position (stops, floor, trail still armed). A genuine rug quotes catastrophic too.
     */
    private fun heldQuoteRefutesCatastrophe8266(ts: TokenState, pos: Position, worstPnl: Double, execPnl: Double): Boolean {
        val quotePnl = try {
            com.lifecyclebot.engine.truth.HeldExitQuote8189.fresh8189(ts.mint)?.proceedsSol
                ?.takeIf { it.isFinite() && it > 0.0 && pos.costSol.isFinite() && pos.costSol > 0.0 }
                ?.let { (it / pos.costSol - 1.0) * 100.0 }
        } catch (_: Throwable) { null } ?: return false
        if (quotePnl <= CATASTROPHE_QUOTE_REFUTES_ABOVE_PCT_8266) return false
        try {
            PipelineHealthCollector.labelInc("CATASTROPHIC_BACKSTOP_REFUTED_BY_HELD_QUOTE_8266")
            ForensicLogger.lifecycle("CATASTROPHIC_BACKSTOP_REFUTED_BY_HELD_QUOTE_8266",
                "mint=${ts.mint.take(10)} sym=${ts.symbol} worstPnl=${worstPnl.fmt(2)} execPnl=${execPnl.fmt(2)} " +
                    "heldQuotePnl=${quotePnl.fmt(2)} action=phantom_catastrophe_normal_ladder_still_armed")
        } catch (_: Throwable) {}
        pos.catastropheStrike6904 = false
        return true
    }

    // ═══════════════════════════════════════════════════════════════════
    // V5.9.495 — UNIVERSAL PUMP-FIRST HELPERS
    //
    // Operator directive (Feb 2026): "we now know what works ie pumpfun
    // for the entire sol network basically the Jupiter Ultra then the
    // other callbacks. all buying and selling tools modes traders and
    // sub traders must be checked including the partial take profits and
    // the add to positions and the manual buy and sell buttons."
    //
    // PumpPortal Lightning's pool="auto" routes BUY/SELL through pump.fun
    // bonding curve, PumpSwap AMM, AND Raydium pools — covering most
    // liquid SPL tokens on Solana, not just `pump`-suffix mints.
    //
    // Routing order (every call site uses this ladder):
    //   1) tryPumpPortalSell / tryPumpPortalBuy   ← PumpPortal direct (fast, ~3s)
    //   2) Jupiter Ultra → Metis v6 ladder        ← existing JupiterApi path
    //   3) Final PumpPortal fallback              ← only on sells, after Jupiter ladder
    //
    // Helpers return the signature string on success, or null on any
    // failure (HTTP 400/500, network blip, sign error). Callers MUST
    // fall through to Jupiter on null.
    // ═══════════════════════════════════════════════════════════════════

    /**
     * V5.9.495 — try PumpPortal-FIRST sell. Returns sig on success, null
     * on any failure (caller falls through to Jupiter). Logs to
     * LiveTradeLogStore + onLog with the supplied trader/journal tags.
     */
    private fun tryPumpPortalSell(
        ts: TokenState,
        wallet: SolanaWallet,
        tokenUnits: Long?,
        slipPct: Int,
        priorityFeeSol: Double,
        useJito: Boolean,
        jitoTipLamports: Long,
        sellTradeKey: String,
        traderTag: String,
        labelTag: String,
        exitReason8168: String,
    ): String? {
        // 8168: direct-route retries must not bypass profit intent economics.
        if (!ProfitExitTruth8163.preflight(ts, exitReason8168, tokenUnits ?: 0L, jupiter, releaseLocks = false)) return null
        // V5.0.9206 — a first-route slice / sweep of a pump coin is built and sent locally first; a miss holds the coin off the
        //    local route, so the rule below then answers as it did before (PumpPortal's build only where it was this sell's
        //    first route; otherwise the quoted route takes it). The full exit ("EXIT…") was already offered to the local
        //    route before its quote ladder (localSellFirst9206); a rescue leg comes after the quoted routes.
        if (!labelTag.contains("RESCUE") && !labelTag.startsWith("EXIT") && com.lifecyclebot.network.PumpLocalProof9117.sellEligible9206(ts.mint)) {
            tryLocalPumpSell9206(ts, wallet, tokenUnits ?: 0L, exitReason8168, slipPct, labelTag.contains("DRAIN"), sellTradeKey, traderTag, labelTag, preflighted = true)?.let { return it }
            com.lifecyclebot.network.PumpLocalProof9117.noteSellMiss9206(ts.mint, noRoute = false)
            if (!shouldTryPumpDirectFirst6099(ts, if (labelTag.startsWith("PARTIAL")) "PARTIAL" else labelTag)) return null
        }
        // V5.0.8144 — the confirmed venue (curve account / complete flag / pool) and the endpoint's memory of this mint.
        var venue8144 = com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Venue8144.UNKNOWN
        var localSellSent9127 = false   // V5.0.9127 — a local sell was sent: its chain outcome reaches PumpLocalProof9117
        return try {
            venue8144 = com.lifecyclebot.engine.sell.SellRouteVenueProbe8144.resolveForExit8153(wallet, ts.mint)  // V5.0.8153 — prewarmed / last-confirmed venue, no 1.5 s read per attempt
            com.lifecyclebot.engine.sell.SellRouteSpine8144.mark8144(ts.mint, com.lifecyclebot.engine.sell.SellRouteSpine8144.Stage8144.VENUE_RESOLVE)
            if (!pumpPortalAdmitted8144(ts, venue8144, labelTag, sellTradeKey, traderTag)) return null
            if (com.lifecyclebot.engine.sell.EmergencySellRoute8308.skipPumpPortalSell8308(ts.mint, exitReason8168, labelTag)) return null  // V5.0.8308 — an emergency never goes first to a route that is not landing
            Costs8369.notePumpSell8418(labelTag)  // V5.0.8418 — every PumpPortal sell that passed admission, rescue or first
            val pumpVenue = if (com.lifecyclebot.network.PumpFunDirectApi.isPumpFunMint(ts.mint))
                "pump.fun" else "universal-auto"
            // V5.0.8144 — one wallet read serves the fraction check, the 95% check and the pre-sell snapshot (was three).
            // V5.0.8153 — an emergency reuses the proven holding (no whole-wallet scan, up to 11 s, per PumpPortal attempt).
            val walletRead8144: Map<String, com.lifecyclebot.engine.truth.CanonicalTokenAmount>? = try {
                com.lifecyclebot.engine.sell.StopLatencyWiring8153.hotPathBalances8153(wallet, ts.mint) ?: wallet.getTokenAccountsWithDecimalsBounded()
            } catch (_: Throwable) { null }

            // V5.0.4101 — Wave A of P0 sell-failure patch.
            // BEFORE: keyword-blob test that lumped EXIT-RESCUE / ORPHAN-SWEEP
            //         / RECOVERY / TREASURY in with PARTIAL/PROFIT and
            //         skipped PumpPortal for all of them.
            // NOW   : strict ExitIntentClassifier — only genuine
            //         PARTIAL_PROFIT / TRAILING_PROFIT / DUST_SWEEP labels
            //         skip PumpPortal. Full exits, rescues, orphan sweeps,
            //         stop-losses, rug exits ALL reach PumpPortal/native
            //         routes again (the operator's primary complaint).
            // The 95%-of-wallet PumpPortal fraction check below remains
            // the actual safety against the original over-consumption bug,
            // independent of label.
            val requestedFraction: Double = try {
                if (tokenUnits != null && tokenUnits > 0L) {
                    val verifiedRaw: java.math.BigInteger = walletRead8144?.get(ts.mint)?.raw ?: java.math.BigInteger.ZERO
                    if (verifiedRaw.signum() > 0) {
                        java.math.BigDecimal(tokenUnits)
                            .divide(java.math.BigDecimal(verifiedRaw), 6, java.math.RoundingMode.HALF_UP)
                            .toDouble()
                    } else 1.0
                } else 1.0
            } catch (_: Throwable) { 1.0 }

            if (com.lifecyclebot.engine.sell.ExitIntentClassifier
                    .shouldSkipPumpPortalForPartialProfit(labelTag, requestedFraction)) {
                // Genuine PARTIAL_PROFIT / TRAILING_PROFIT / DUST — historical
                // operator spec V5.9.495z43: route Jupiter exact-in only until
                // PumpPortal exact-amount semantics are proven. Full exits
                // (RESCUE / RECOVERY / SWEEP / STOP / RUG) bypass this skip.
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_ROUTE_SKIPPED,
                    "PumpPortal skipped for partial/profit label=$labelTag (fraction=${"%.3f".format(requestedFraction)}) — Jupiter/Metis exact-in.",
                    traderTag = traderTag,
                )
                try { PipelineHealthCollector.labelInc("PUMPPORTAL_PARTIAL_ROUTE_SKIPPED_NOT_ATTEMPTED") } catch (_: Throwable) {}
                return null
            }
            // V5.9.495z43 operator spec item B — even for "full exit" labels,
            // physically verify the requested fraction is >= 95% of the
            // chain-confirmed wallet balance before allowing PumpPortal.
            // V5.9.779 — EMERGENT MEME ROUTER FIX: when RPC returns empty
            // OR is missing the mint, fall back to HostWalletTokenTracker
            // TX_PARSE authority instead of skipping the 95% check (which
            // previously caused PumpPortal to fall through to Jupiter
            // exact-in even when HostTracker had authoritative qty).
            if (tokenUnits != null && tokenUnits > 0L) {
                val verifiedRaw: java.math.BigInteger = walletRead8144?.get(ts.mint)?.raw ?: java.math.BigInteger.ZERO
                // V5.0.3740 — no HostTracker/TX_PARSE fallback for PumpPortal amount authority.
                val effectiveVerified: java.math.BigInteger = verifiedRaw
                if (verifiedRaw.signum() <= 0) {
                    val tracked = try { HostWalletTokenTracker.getEntry(ts.mint) } catch (_: Throwable) { null }
                    if (tracked?.source == HostWalletTokenTracker.PositionSource.TX_PARSE) {
                        try { ForensicLogger.lifecycle("BALANCE_PROOF_REJECTED", "reason=GENERIC_TX_PARSE_NOT_OWNER_FILTERED mint=${ts.mint.take(10)} site=pumpportal_fraction_check") } catch (_: Throwable) {}
                    }
                }
                if (effectiveVerified.signum() > 0) {
                    val requested = java.math.BigInteger.valueOf(tokenUnits)
                    val pctTimes100 = requested.multiply(java.math.BigInteger.valueOf(100))
                        .divide(effectiveVerified)
                    if (pctTimes100 < java.math.BigInteger.valueOf(95)) {
                        LiveTradeLogStore.log(
                            sellTradeKey, ts.mint, ts.symbol, "SELL",
                            LiveTradeLogStore.Phase.SELL_ROUTE_SKIPPED,
                            "PumpPortal skipped: requested=$tokenUnits verified=$effectiveVerified " +
                            "(${pctTimes100}%) < 95% — continue Jupiter exact-in only.",
                            traderTag = traderTag,
                        )
                        try { PipelineHealthCollector.labelInc("PUMPPORTAL_FRACTION_ROUTE_SKIPPED_NOT_ATTEMPTED") } catch (_: Throwable) {}
                        return null
                    }
                }
            }

            // V5.9.495d — DEEP FORENSICS for sells. Snapshot wallet SOL +
            // token balance pre-broadcast so the operator can see the
            // before/after at the trade screen. Async post-broadcast watcher
            // logs SELL_VERIFY_TOKEN_GONE / SELL_VERIFY_SOL_RETURNED when
            // the chain catches up — turns silent sells into a visible audit
            // trail end-to-end.
            // V5.9.495t — RPC EMPTY-MAP DETECT (operator triage 06 May 2026:
            // "every buy lands as a phantom" + "sells appear to process but
            // tokens are still in wallet"). Helius/Triton overload returns
            // an empty getTokenAccountsByOwner map; before this fix the
            // PRE-SELL dust check below interpreted that as preTokenQty=0
            // and bailed PHANTOM — even though the wallet held thousands of
            // tokens. We now read the WHOLE map separately, detect
            // emptiness, and bail/proceed accordingly.
            val preBalances: Map<String, com.lifecyclebot.engine.truth.CanonicalTokenAmount>? = walletRead8144
            val preBalancesEmpty = preBalances?.isEmpty() == true
            // V5.0.8094 — the SOL figure only labels this forensic line: the cached wallet balance, not an RPC round trip
            // (up to 3 tries with sleeps) in front of every sell broadcast (8093 SELL_BALANCE_CHECK stages up to 6 s).
            val preWalletSol: Double = try { WalletManager.cachedSolBalance() } catch (_: Throwable) { -1.0 }
            val preTokenQty: Double = preBalances?.get(ts.mint)?.first ?: -1.0
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_BALANCE_CHECK,
                "📋 PRE-SELL: walletSol=${"%.4f".format(preWalletSol)} | tokenBal=${if (preTokenQty < 0) "RPC?" else "%.4f".format(preTokenQty)}${if (preBalancesEmpty) " ⚠ RPC-EMPTY-MAP" else ""} | venue=$pumpVenue",
                traderTag = traderTag,
            )

            // A zero balance may close a stale projection. A small positive
            // raw balance must continue through normal route/economic checks;
            // its displayed UI magnitude is not proof that inventory is absent.
            // Only exact observed zero proves absence. Positive dust is still a holding.
            if (walletRead8144?.get(ts.mint)?.raw?.signum() == 0) {
                onLog("Wallet confirms zero tokens: ${ts.symbol} — skipping sell ladder", ts.mint)
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_FAILED,
                    "Wallet confirms exact raw zero — local close, no broadcast",
                    traderTag = traderTag,
                )
                // Return a synthetic sentinel sig so the caller treats it
                // as 'sold' and the position records close locally. The
                // string starts with 'PHANTOM_' so downstream auditors can
                // distinguish from real on-chain sells in TradeHistoryStore
                // and zero out the solBack computation (no real recovery).
                return "PHANTOM_${System.currentTimeMillis().toString(16)}"
            }
            if (preBalancesEmpty) {
                // V5.0.3740 — PumpPortal is an execution processor, not balance
                // authority. Empty owner-token RPC means BALANCE_UNKNOWN; do not
                // use HostTracker / TX_PARSE / caller cache to proceed.
                val tracked = try { HostWalletTokenTracker.getEntry(ts.mint) } catch (_: Throwable) { null }
                if (tracked?.source == HostWalletTokenTracker.PositionSource.TX_PARSE) {
                    try { ForensicLogger.lifecycle("BALANCE_PROOF_REJECTED", "reason=GENERIC_TX_PARSE_NOT_OWNER_FILTERED mint=${ts.mint.take(10)} site=pumpportal_prebalance") } catch (_: Throwable) {}
                }
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_BALANCE_CHECK,
                    "RPC-EMPTY-MAP → BALANCE_UNKNOWN — PumpPortal broadcast blocked; no owner-filtered balance proof",
                    traderTag = traderTag,
                )
                // V5.0.3746 — operator spec items 1, 2, 5: BALANCE_UNKNOWN at the
                // PumpPortal pre-balance check must hand the mint to
                // BalanceProofPoller via BalanceProofWaitState. The outer
                // requestSell wrapper releases the close lease for
                // WAITING_BALANCE_PROOF; here we just mark the wait so the next
                // exit tick / SellReconciler does NOT re-acquire a blocking lease.
                try {
                    com.lifecyclebot.engine.sell.BalanceProofWaitState.markWaiting(
                        ts.mint, ts.symbol, "PUMPPORTAL_BALANCE_UNKNOWN",
                        runtimeGeneration = try { BotRuntimeController.currentGeneration() } catch (_: Throwable) { 0L },
                    )
                } catch (_: Throwable) {}
                return null
            }

            onLog("🚀 PUMP-FIRST [$labelTag/$pumpVenue]: ${ts.symbol} → PumpPortal @ ${slipPct}% slip", ts.mint)
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_QUOTE_TRY,
                "🚀 PUMP-FIRST [$labelTag] @ ${slipPct}% slip | priorityFee=${priorityFeeSol}◎ | tip=${jitoTipLamports}lam",
                traderTag = traderTag,
            )
            // Use the same confirmed amount/scale as the route's balance proof.
            // Missing proof falls through to the next route; never assume six decimals.
            val sellDecimals = walletRead8144?.get(ts.mint)?.decimals ?: return null
            val emergencyOverride = com.lifecyclebot.engine.sell.SellSafetyPolicy
                .isManualEmergency(labelTag) || labelTag.contains("PANIC_DRAIN", ignoreCase = true) ||
                // V5.0.7807 — B4: liveSell tagged a protective emergency; its rung is already <= 50%.
                labelTag.contains("EMERGENCY_7807")
            pumpPortalAttempt8144(ts.mint, venue8144)  // V5.0.8144 — the request is sent now: it counts against the route budget
            // V5.0.9118 — the sell is built locally (sell_v3 / multi_hop_swap); PumpPortal's build is the fallback
            val localSell9118 = try { localPumpSell9118(ts, wallet, tokenUnits, slipPct, priorityFeeSol) } catch (_: Throwable) { null }
            val built = localSell9118 ?: com.lifecyclebot.network.PumpFunDirectApi.buildSellTx(
                publicKeyB58    = wallet.publicKeyB58,
                mint            = ts.mint,
                tokenAmount     = tokenUnits,
                slippagePercent = slipPct,
                priorityFeeSol  = priorityFeeSol,
                decimals        = sellDecimals,
                allowEmergencyOverride = emergencyOverride,
                ordinary8151    = ordinarySliceLabel8151(labelTag),  // V5.0.8151 — a non-urgent slice pays medium priority
            )
            // V5.0.8144 — the endpoint answered with a transaction: its budget counts endpoint failures only.
            pumpPortalOutcome8144(ts.mint, com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Failure8144.OK, venue8144)
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_TX_BUILT,
                "Tx built | router=PUMP_DIRECT [$labelTag] | slip=${slipPct}% | size=${tokenUnits ?: "ALL"}",
                traderTag = traderTag,
            )
            // V5.9.767 — drive SellJobRegistry state machine end-to-end (pump path).
            try { com.lifecyclebot.engine.sell.SellJobRegistry.transitionTo(ts.mint, com.lifecyclebot.engine.sell.SellJobStatus.BUILDING) } catch (_: Throwable) {}
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_BROADCAST,
                "Broadcasting PUMP-FIRST [$labelTag] @ ${slipPct}% | route=${if (useJito) "JITO" else "RPC"}",
                traderTag = traderTag,
            )
            try { com.lifecyclebot.engine.sell.SellJobRegistry.transitionTo(ts.mint, com.lifecyclebot.engine.sell.SellJobStatus.BROADCASTING) } catch (_: Throwable) {}
            // V5.9.603 — PumpPortal sell must wait for on-chain confirmation.
            // A raw sendTransaction signature only means RPC/Jito accepted the
            // packet; it can still expire/fail before landing. Wallet polling
            // below remains the authority for token-gone/SOL-returned proof.
            // V5.0.7311 — PumpPortal sell was hard-wired senderCompatible=false,
            // so Helius Sender never carried it. The PumpPortal v0 tx carries its
            // priority fee (CU price); wrap it in the Helius Sender envelope and
            // broadcast Helius first. An envelope miss keeps the original tx on
            // the Jito / RPC path exactly as before.
            val sellTx8308 = PumpLanding8288.freshen8288(wallet, built.txBase64, "SELL")  // V5.0.8308 — our fresh blockhash, not PumpPortal's build-time one
            // V5.0.9118 — a local sell without our blockhash is not sent; until proven it is simulated first (PumpLocalProof9117)
            if (localSell9118 != null) {
                if (sellTx8308 == built.txBase64) { com.lifecyclebot.network.PumpLocalProof9117.inc9117("fallback"); return null }
                if (com.lifecyclebot.network.PumpLocalProof9117.mustSimulate9117()) {
                    val simErr9118 = CostMeter8151.simulateBounded9421(CostMeter8151.SELL_SIM_BUDGET_MS_9421) { jupiter.simulateSwap(sellTx8308, wallet.rpcUrl) }   // V5.0.9421 — bounded
                    com.lifecyclebot.network.PumpLocalProof9117.noteSim9117(simErr9118)
                    if (simErr9118 != null) { com.lifecyclebot.network.PumpLocalProof9117.inc9117("fallback"); return null }
                }
                com.lifecyclebot.network.PumpLocalProof9117.inc9117("sent")
                localSellSent9127 = true
            }
            val pumpEnv7311 = try {
                com.lifecyclebot.network.HeliusSenderEnvelope7250.build(
                    sellTx8308, wallet.publicKeyB58, costSenderTip8151(cfg(), urgent = labelTag.contains("DRAIN") || sellUnlanded8164(ts.mint), ordinary = ordinarySliceLabel8151(labelTag) && !sellUnlanded8164(ts.mint)),
                )
            } catch (_: Throwable) { null }
            try {
                PipelineHealthCollector.labelInc(if (pumpEnv7311 != null) "PUMP_SELL_HELIUS_SENDER_7311" else "PUMP_SELL_HELIUS_ENVELOPE_REFUSED_7311")
            } catch (_: Throwable) {}
            // V5.0.8085 — the PumpPortal sell is bound to (mint, SELL); a sent-but-unconfirmed outcome is adopted under its
            // own signature (the wallet verifier below decides), never returned as null for a competing route.
            com.lifecyclebot.network.SignedTxLedger8085.intend(com.lifecyclebot.network.SignedTxLedger8085.Intent(ts.mint, "SELL", tokenUnits ?: 0L, route = "PUMPPORTAL"))
            val res8087 = try {
                com.lifecyclebot.engine.sell.TxResult8087.afterSend(wallet.signSendAndConfirm(
                    pumpEnv7311?.txBase64 ?: sellTx8308,
                    useJito && pumpEnv7311 == null,
                    maxOf(jitoTipLamports, 200_000L),
                    senderCompatible = pumpEnv7311 != null,
                ), ts.mint, "SELL", "PUMPPORTAL", tokenUnits ?: 0L)
            } catch (e: SolanaWallet.SentButUnconfirmed7733) {
                adoptSellUnknown8085(ts.mint, e.signature, "PUMPPORTAL", sellTradeKey, "SENT_UNCONFIRMED")
            } catch (e: SolanaWallet.DuplicateOrderPrevented8085) {
                adoptSellUnknown8085(ts.mint, e.existingSignature, "PUMPPORTAL", sellTradeKey, "DUPLICATE_PREVENTED")
            }
            val sig = res8087.signature
            if (localSellSent9127 && res8087.confirmed) com.lifecyclebot.network.PumpLocalProof9117.noteChain9127(null)
            if (sig.isBlank()) {
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_FAILED,
                    "PUMP-FIRST [$labelTag]: blank confirmed signature — falling back to Jupiter",
                    traderTag = traderTag,
                )
                return null
            }
            // V5.0.8087 — "confirmed" only when the chain confirmed it; an adopted unknown keeps its signature for reconciliation.
            if (res8087.confirmed) {
                onLog("✅ PUMP-FIRST [$labelTag] SELL CONFIRMED: sig=${sig.take(20)}… (verifying wallet settlement)", ts.mint)
                LiveTradeLogStore.log(
                    sellTradeKey, ts.mint, ts.symbol, "SELL",
                    LiveTradeLogStore.Phase.SELL_CONFIRMED,
                    "✅ Tx confirmed via PumpPortal [$labelTag] @ ${slipPct}% slip — wallet settlement verify scheduled",
                    sig = sig, traderTag = traderTag,
                )
            } else onLog("⏳ PUMP-FIRST [$labelTag] sell ${res8087.state}: sig=${sig.take(20)}… (chain + wallet reconciliation decide)", ts.mint)
            // V5.9.767 — drive SellJobRegistry state machine end-to-end (pump path).
            // Final LANDED transition is asserted by the reconciler when on-chain
            // balance reaches zero (the bg verify launches below; we cannot
            // synchronously markLanded from this path).
            try { com.lifecyclebot.engine.sell.SellJobRegistry.transitionTo(ts.mint, com.lifecyclebot.engine.sell.SellJobStatus.CONFIRMING) } catch (_: Throwable) {}

            // V5.9.495d — BACKGROUND SELL VERIFY. Polls wallet for token
            // disappearance + SOL return, logs both to the forensics tile.
            // This makes "did the sell actually land?" a visible answer
            // instead of a silent inference. Failure to verify within
            // ~45s emits a SELL_STUCK warning that the operator will see.
            try {
                kotlinx.coroutines.GlobalScope.launch(AppDispatchers.sideEffect) {
                    var seenTokenGone = false
                    var seenSolReturned = false
                    val solBumpThreshold = 0.001  // ignore noise from rent/fees fluctuations
                    val deadlineMs = System.currentTimeMillis() + 45_000L
                    var poll = 0
                    while (System.currentTimeMillis() < deadlineMs && (!seenTokenGone || !seenSolReturned)) {
                        kotlinx.coroutines.delay(3_000)
                        poll++
                        val curSol = try { wallet.getSolBalance() } catch (_: Throwable) { -1.0 }
                        val curTok = try {
                            wallet.getTokenAccountsWithDecimalsBounded()[ts.mint]?.first ?: 0.0
                        } catch (_: Throwable) { -1.0 }
                        if (!seenTokenGone && preTokenQty > 0.0 && curTok in 0.0..(preTokenQty * 0.05)) {
                            seenTokenGone = true
                            LiveTradeLogStore.log(
                                sellTradeKey, ts.mint, ts.symbol, "SELL",
                                LiveTradeLogStore.Phase.SELL_VERIFY_TOKEN_GONE,
                                "✅ Token cleared from wallet: ${"%.4f".format(preTokenQty)} → ${"%.4f".format(curTok)} (poll #$poll)",
                                sig = sig, traderTag = traderTag,
                            )
                            onLog("✅ PUMP [$labelTag] token cleared on-chain (poll #$poll)", ts.mint)
                        }
                        if (!seenSolReturned && preWalletSol >= 0.0 && curSol >= 0.0 && (curSol - preWalletSol) > solBumpThreshold) {
                            seenSolReturned = true
                            val gain = curSol - preWalletSol
                            LiveTradeLogStore.log(
                                sellTradeKey, ts.mint, ts.symbol, "SELL",
                                LiveTradeLogStore.Phase.SELL_VERIFY_SOL_RETURNED,
                                "✅ SOL returned: ${"%.4f".format(preWalletSol)} → ${"%.4f".format(curSol)} (Δ +${"%.4f".format(gain)}◎, poll #$poll)",
                                sig = sig, solAmount = gain, traderTag = traderTag,
                            )
                            onLog("✅ PUMP [$labelTag] SOL returned +${"%.4f".format(gain)}◎ (poll #$poll)", ts.mint)
                        }
                    }
                    if (!seenTokenGone && !seenSolReturned) {
                        // V5.9.495z4 — operator spec: SELL_STUCK must NOT be
                        // emitted if the trade has already been authoritatively
                        // resolved by tx-parse (TradeVerifier path) on the same
                        // sig / tradeKey. The monotonic guard inside
                        // LiveTradeLogStore will also suppress this if it slips
                        // through, but short-circuiting here saves a wasted
                        // poll loop and keeps forensics quiet on real successes.
                        if (LiveTradeLogStore.isTerminallyResolved(sellTradeKey, sig)) {
                            ErrorLogger.debug(
                                "Executor",
                                "PUMP-FIRST [$labelTag] 45s watchdog: trade already terminally resolved (sig=${sig.take(16)}) — skipping SELL_STUCK"
                            )
                        } else {
                            LiveTradeLogStore.log(
                                sellTradeKey, ts.mint, ts.symbol, "SELL",
                                LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
                                "⏳ 45s post-broadcast: no on-chain confirmation yet — registering for 2/5/10 min reconcile sig=${sig.take(16)}",
                                sig = sig, traderTag = traderTag,
                            )
                            try {
                                PendingReconcileQueue.registerSell(
                                    sig = sig,
                                    mint = ts.mint,
                                    symbol = ts.symbol,
                                    tradeKey = sellTradeKey,
                                    traderTag = traderTag,
                                    wallet = wallet,
                                )
                            } catch (_: Throwable) {}
                        }
                    }
                }
            } catch (_: Exception) {}
            sig
        } catch (badReq: com.lifecyclebot.network.PumpSellBadRequest) {
            val safe = security.sanitiseForLog(badReq.message ?: "bad_request")
            // V5.0.8144 — a hard 4xx is remembered: this mint is not resubmitted to PumpPortal until the venue changes.
            pumpPortalOutcome8144(ts.mint, com.lifecyclebot.engine.sell.SellRouteEndpoint8144.classifyHttp8144(badReq.httpCode, badReq.message), venue8144)
            if (badReq.httpCode >= 500 || badReq.httpCode == 599) {
                try { com.lifecyclebot.engine.sell.ExitProviderHealth.recordPumpProviderFailure("HTTP_${badReq.httpCode}:$safe") } catch (_: Throwable) {}
            }
            com.lifecyclebot.engine.sell.SellForensics.inc(
                com.lifecyclebot.engine.sell.SellForensics.SELL_ROUTE_REBUILT_AFTER_400,
                "mint=${ts.mint.take(10)} http=${badReq.httpCode} label=$labelTag → Jupiter failover")
            com.lifecyclebot.engine.sell.SellForensics.inc(
                com.lifecyclebot.engine.sell.SellForensics.SELL_FAILOVER_IMMEDIATE,
                "mint=${ts.mint.take(10)} from=PUMP_DIRECT reason=HTTP_${badReq.httpCode}")
            onLog("🔁 PUMP-FIRST [$labelTag] HTTP ${badReq.httpCode} (bad payload) — rebuild via Jupiter (no requeue)", ts.mint)
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_ROUTE_FAILED_NO_SIGNATURE,
                "PUMP-FIRST [$labelTag] HTTP ${badReq.httpCode} bad payload — venue failover: ${safe.take(180)}",
                traderTag = traderTag,
            )
            null
        } catch (invalid: com.lifecyclebot.network.PumpSellPayloadInvalid) {
            val safe = security.sanitiseForLog(invalid.message ?: "invalid_payload")
            com.lifecyclebot.engine.sell.SellForensics.inc(
                com.lifecyclebot.engine.sell.SellForensics.SELL_FAILOVER_IMMEDIATE,
                "mint=${ts.mint.take(10)} from=PUMP_DIRECT reason=PAYLOAD_INVALID")
            onLog("🔁 PUMP-FIRST [$labelTag] payload invalid — rebuild via Jupiter (no requeue): ${safe.take(140)}", ts.mint)
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_ROUTE_FAILED_NO_SIGNATURE,
                "PUMP-FIRST [$labelTag] payload invalid — venue failover: ${safe.take(180)}",
                traderTag = traderTag,
            )
            null
        } catch (pumpEx: Exception) {
            val safe = security.sanitiseForLog(pumpEx.message ?: "unknown")
            if (localSellSent9127) com.lifecyclebot.network.PumpLocalProof9117.noteChain9127(safe.ifBlank { pumpEx.javaClass.simpleName })   // V5.0.9127
            if (com.lifecyclebot.engine.sell.ExitProviderHealth.isProviderClassFailure(pumpEx.message)) {
                try { com.lifecyclebot.engine.sell.ExitProviderHealth.recordPumpProviderFailure(safe) } catch (_: Throwable) {}
            }
            // V5.0.8144 — only the endpoint's own answers (HTTP status / JSON error / empty body) count against it.
            if (pumpEx.message.orEmpty().contains("PumpPortal")) {
                com.lifecyclebot.engine.sell.SellRouteEndpoint8144.classifyMessage8144(pumpEx.message)?.let { pumpPortalOutcome8144(ts.mint, it, venue8144) }
            }
            onLog("⚠️ PUMP-FIRST [$labelTag] failed (${safe.take(180)}) — falling through to Jupiter Ultra", ts.mint)
            LiveTradeLogStore.log(
                sellTradeKey, ts.mint, ts.symbol, "SELL",
                LiveTradeLogStore.Phase.SELL_FAILED,
                "PUMP-FIRST [$labelTag] failed: ${safe.take(240)} — falling back to Jupiter Ultra",
                traderTag = traderTag,
            )
            null
        }
    }

    /**
     * V5.9.495 — try PumpPortal-FIRST buy. Returns Pair(sig, qtyTokenUi)
     * on success, null on any TRUE failure (caller falls through to
     * Jupiter Ultra). Logs to LiveTradeLogStore and onLog.
     *
     * V5.9.602 — DO NOT TRUST SUBMISSION ALONE. If `signAndSend` returns a non-blank
     * sig, the tx was only accepted by Jito/RPC for inclusion. Earlier versions
     * polled the wallet for a token-balance delta 1.8s after broadcast and
     * returned null on 0 delta — but `getTokenAccountsByOwner` lags 10–30s
     * behind on commodity RPCs, so a real successful buy would falsely
     * "fail" and the caller would fall through to Jupiter, double-spending
     * the SOL. Operator forensics (06 May 2026 screenshot HALhUaqt…rSpump):
     * PumpPortal landed sig 3ZWryZtdW5m… but bot fell back to Jupiter,
     * which then errored "Insufficient funds" because the SOL had already
     * left the wallet. Now we estimate qty from the spent SOL ÷ live price
     * and treat the buy as chain-confirmed only after signSendAndConfirm.
     * The common pendingVerify safeguards downstream are still the authority
     * for whether tokens actually landed in the wallet.
     */
    /**
     * V5.0.7325 — Raydium as the third BUY builder (after PumpPortal and the
     * Jupiter ladder). Returns (signature, qty) like tryPumpPortalBuy so the
     * landed buy takes the identical confirmed-buy path; qty is the wallet
     * delta when already visible, else the price-math estimate, and an
     * unproven delta is handed to PendingReconcileQueue exactly as Pump does.
     */
    private class RouteEconomicsRefused(val refusal: String) : Exception(refusal)

    /**
     * V5.0.9119 — a buy on the coin's proven Meteora DBC curve (CurveCustody8881), built locally (MeteoraDbc9119) and quoted
     * by simulation: the swap is simulated with minimum 1 and its exact amount out, less the configured slippage, is the
     * real transaction's minimum. The same last-second economics, stage, LP-route and ledger steps as the Raydium builder,
     * then our blockhash, the Helius Sender tip and the confirmed send. Null when the route does not apply (no proven DBC
     * curve, migrated, off after 3 failures) or the simulation failed — the quoted route then takes the ticket.
     */
    private fun tryMeteoraDbcBuy9119(ts: TokenState, wallet: SolanaWallet, solAmount: Double, tradeKey: String, c: com.lifecyclebot.data.BotConfig,
                                     submission8397: BuySubmissionReceipt8397, intent8198: ExecutableOpenGate.ExecutionIntent): Pair<String, Double>? {
        val proof = com.lifecyclebot.network.LocalProof9119.DBC_9119
        if (!proof.enabled()) return null
        val custody = try { com.lifecyclebot.engine.truth.CurveCustody8881.custody8881(ts.mint) } catch (_: Throwable) { null }
            ?.takeIf { it.venue == com.lifecyclebot.engine.truth.CurveCustody8881.VENUE_DBC_8881 } ?: return null
        val dbc = com.lifecyclebot.network.MeteoraDbc9119
        var submittedSig: String? = null
        var sent9127 = false   // V5.0.9127 — the local build was sent: its chain outcome reaches the switch
        return try {
            val lamports = (solAmount * 1_000_000_000.0).toLong()
            if (lamports <= 0L) return null
            fun read(keys: List<String>): List<ByteArray?> {
                val v = wallet.rpcCall("getMultipleAccounts", org.json.JSONArray().put(org.json.JSONArray().apply { keys.forEach { put(it) } })
                    .put(org.json.JSONObject().put("encoding", "base64").put("commitment", "processed"))).optJSONObject("result")?.optJSONArray("value")
                return keys.indices.map { i -> v?.optJSONObject(i)?.optJSONArray("data")?.optString(0)?.takeIf { it.isNotBlank() }?.let { java.util.Base64.getDecoder().decode(it) } }
            }
            val pool = read(listOf(custody.pool)).firstOrNull()?.let { dbc.decodePool9119(it) }?.takeIf { it.baseMint == ts.mint && !it.migrated }
                ?: run { proof.inc("refused"); return null }
            val baseProgram = if (pool.token2022Base) com.lifecyclebot.network.PumpLocalTx9117.TOKEN_2022_9117 else com.lifecyclebot.network.PumpLocalTx9117.TOKEN_PROGRAM_9117
            val userBase = com.lifecyclebot.network.PumpLocalTx9117.ata9117(wallet.publicKeyB58, ts.mint, baseProgram)
            val (configData, baseData) = read(listOf(pool.config, userBase)).let { it[0] to it[1] }
            val quoteMint = dbc.configQuote9119(configData)?.takeIf { it == com.lifecyclebot.network.PumpLocalTx9117.WSOL_9117 }
                ?: run { proof.inc("refused"); try { PipelineHealthCollector.labelInc("LOCAL_DBC_NOT_SOL_QUOTE_9119") } catch (_: Throwable) {}; return null }
            val before = com.lifecyclebot.network.PumpRoute9118.tokenAmount9118(baseData).coerceAtLeast(0L)
            val micro = localMicro9118(ts.mint, 0.0001, solAmount, dbc.CU_LIMIT_9119)
            val quoteStarted = System.currentTimeMillis()
            val (out, simErr) = dbc.quoteBySimulation9119(wallet, dbc.swapTx9119(wallet.publicKeyB58, custody.pool, pool, quoteMint, false, lamports, 1L, micro), userBase, before)
            proof.note(simErr)
            if (simErr != null || out <= 0L) {
                try { ForensicLogger.lifecycle("LOCAL_DBC_SIM_REFUSED_9119", "mint=${ts.mint.take(10)} err=${simErr ?: "no amount"}") } catch (_: Throwable) {}
                return null
            }
            val slipBps = DecisionWindow9145.buySlippageBps9145(c.slippageBps)
            val minOut = ExecutableEntryFloor8521.minimumOut8521(out, null, slipBps, null) ?: return null
            val price = com.lifecyclebot.engine.truth.EntryEconomics8329.quotePxUsd8329(solAmount, out, ts.tokenMap.decimals, WalletManager.freshSolPrice8163())
            val current = ExecutableOpenGate.ticketForAttempt(submission8397.attemptId)
            (EntryContinuity8418.refusal8418(intent8198, current, ts.mint, lamports, price, null, null)
                ?: com.lifecyclebot.engine.truth.EntryEconomics8329.preBroadcastRefusal8329(ts, intent8198, solAmount, price, 0.0, "METEORA_DBC"))
                ?.let { throw RouteEconomicsRefused(it) }
            if (!ExecutableEntryFloor8521.fresh8521(quoteStarted, System.currentTimeMillis())) throw RouteEconomicsRefused("ENTRY_EXECUTABLE_QUOTE_STALE_8521")
            val floorPrice = com.lifecyclebot.engine.truth.EntryEconomics8329.quotePxUsd8329(solAmount, minOut, ts.tokenMap.decimals, WalletManager.freshSolPrice8163())
            val tip = costSenderTip8151(c, urgent = RunnerGrab7967.isGrabbed7980(ts.mint), ordinary = false, entry = true, ticketSol8369 = solAmount, mint8369 = ts.mint)
            val fixed = (RoundTrip8418.plannedLegFeeLamports8418(micro, 0L, dbc.CU_LIMIT_9119.toLong()) + tip).toDouble() / 1_000_000_000.0
            com.lifecyclebot.engine.truth.EntryEconomics8329.executableNetRefusal8521(ts, intent8198, solAmount, floorPrice, fixed, "METEORA_DBC_MIN_OUT")?.let { throw RouteEconomicsRefused(it) }
            com.lifecyclebot.engine.truth.TradePlan7739.preBroadcastStageRefusal8850(ts, maxOf(intent8198.createdAt, intent8198.executableMarkTimestampMs6613))
                ?.let { throw RouteEconomicsRefused(it) }
            val unsigned = dbc.swapTx9119(wallet.publicKeyB58, custody.pool, pool, quoteMint, false, lamports, minOut, micro)
            val fresh = PumpLanding8288.freshen8288(wallet, unsigned)
            if (fresh == unsigned) return null
            val env = try { com.lifecyclebot.network.HeliusSenderEnvelope7250.build(fresh, wallet.publicKeyB58, tip) } catch (_: Throwable) { null }
            proof.inc("built")
            LiveTradeLogStore.log(tradeKey, ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.BUY_BROADCAST,
                "METEORA DBC local buy ${"%.4f".format(solAmount)}◎ | simulated out=$out min=$minOut | sender=${if (env != null) "HELIUS" else "RPC"}", traderTag = "MEME")
            BuyRouteSafety8522.requireAllowed(ts, BuyRouteSafety8522.Route(com.lifecyclebot.network.JupiterApi.SOL_MINT, ts.mint, quoteStarted,
                listOf(custody.pool), "METEORA_DBC_LOCAL_9119"), "METEORA_DBC_FINAL_SIGN")
            // V5.0.9128 — NO BUY WITHOUT A SELL (8736), as on every Jupiter buy: the simulated amount must quote back to SOL
            //    now for at least half the spend. 9119 sent the DBC buy without it (9fHHaQEX 20:29, PEPER 23:23: never sold).
            BuyRouteSafety8522.requireSellable8736(ts, com.lifecyclebot.network.SwapQuote(org.json.JSONObject(), outAmount = out, priceImpactPct = 0.0, inAmount = lamports),
                { raw -> jupiter.getQuote(ts.mint, JupiterApi.SOL_MINT, raw, 1_500) }, "METEORA_DBC_FINAL_SIGN")
            com.lifecyclebot.network.SignedTxLedger8085.intend(com.lifecyclebot.network.SignedTxLedger8085.Intent(ts.mint, "BUY", intentId = submission8397.attemptId, route = "METEORA_DBC"))
            sent9127 = true
            val sig = BuySubmissionReceipt8397.observe8397(submission8397) {
                wallet.signSendAndConfirm(env?.txBase64 ?: fresh, false, 0L, senderCompatible = env != null)
            }
            submittedSig = sig.takeIf { it.isNotBlank() }
            if (sig.isBlank()) return null
            proof.inc("sent"); proof.noteChain9127(null)
            try { com.lifecyclebot.engine.WalletAccountCache.bustNow() } catch (_: Throwable) {}
            // provisional UI quantity from the simulated raw amount; unknown decimals leave it to the wallet reconcile (0.0, as Raydium)
            val qty = ts.tokenMap.decimals?.let { dec -> out.toDouble() / Math.pow(10.0, dec.coerceIn(0, 18).toDouble()) } ?: 0.0
            try { PendingReconcileQueue.registerBuy(sig = sig, mint = ts.mint, symbol = ts.symbol, tradeKey = tradeKey, traderTag = "MEME", wallet = wallet) } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("LOCAL_DBC_BUY_CONFIRMED_9119") } catch (_: Throwable) {}
            Pair(sig, qty)
        } catch (e: BuyRouteSafety8522.Refused) {
            submittedSig?.let { throw SolanaWallet.SentButUnconfirmed7733(it, e) }
            throw e
        } catch (e: com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043) {
            submittedSig?.let { throw SolanaWallet.SentButUnconfirmed7733(it, e) }
            throw e
        } catch (e: RouteEconomicsRefused) {
            throw e
        } catch (e: SolanaWallet.SentButUnconfirmed7733) {
            throw e
        } catch (e: SolanaWallet.DuplicateOrderPrevented8085) {
            throw e
        } catch (e: Throwable) {
            submittedSig?.let { throw SolanaWallet.SentButUnconfirmed7733(it, e) }
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (sent9127) proof.noteChain9127(e.message?.take(110) ?: e.javaClass.simpleName)   // V5.0.9127
            try { PipelineHealthCollector.labelInc("LOCAL_DBC_BUY_FAILED_9119") } catch (_: Throwable) {}
            null
        }
    }

    private fun tryRaydiumBuy7325(ts: TokenState, wallet: SolanaWallet, solAmount: Double, tradeKey: String,
                                 submission8397: BuySubmissionReceipt8397, intent8198: ExecutableOpenGate.ExecutionIntent): Pair<String, Double>? {
        var submittedSig8397: String? = null
        return try {
            val c = cfg()
            val lamports = (solAmount * 1_000_000_000.0).toLong()
            if (lamports <= 0L) return null
            // V5.0.9235 — the pre-buy token read runs beside the build (it was up to 5 s in front of it); awaited after the send
            val preRead9235 = PreBuyRead9163.start { try { wallet.getTokenAccountsWithDecimalsBounded()[ts.mint]?.first ?: 0.0 } catch (_: Exception) { Double.NaN } }
            val preTokenQty: Double by lazy { PreBuyRead9163.await(preRead9235) }   // NaN = the read failed
            val quoteStarted8521 = System.currentTimeMillis()
            val slipBps = DecisionWindow9145.buySlippageBps9145(c.slippageBps)
            val built = com.lifecyclebot.network.RaydiumSellRoute7311.buildBuy(wallet, ts.mint, lamports, slipBps)
            val price = com.lifecyclebot.engine.truth.EntryEconomics8329.quotePxUsd8329(
                solAmount, built.outLamports, ts.tokenMap.decimals, WalletManager.freshSolPrice8163())
            val current = ExecutableOpenGate.ticketForAttempt(submission8397.attemptId)
            val refusal = EntryContinuity8418.refusal8418(intent8198, current, ts.mint, lamports, price, null, null)
                ?: com.lifecyclebot.engine.truth.EntryEconomics8329.preBroadcastRefusal8329(
                    ts, intent8198, solAmount, price, 0.0, "RAYDIUM")
            if (refusal != null) throw RouteEconomicsRefused(refusal)
            if (!ExecutableEntryFloor8521.fresh8521(quoteStarted8521, System.currentTimeMillis()))
                throw RouteEconomicsRefused("ENTRY_EXECUTABLE_QUOTE_STALE_8521")
            val minimum8521 = ExecutableEntryFloor8521.minimumOut8521(built.outLamports, null, slipBps, null)
                ?: throw RouteEconomicsRefused("ENTRY_EXECUTABLE_MIN_OUT_UNOBSERVED_8521")
            val floorPrice8521 = com.lifecyclebot.engine.truth.EntryEconomics8329.quotePxUsd8329(
                solAmount, minimum8521, ts.tokenMap.decimals, WalletManager.freshSolPrice8163())
            val tip8521 = maxOf(effectiveSenderTipLamports(c, urgent = false), if (c.jitoEnabled) effectiveJitoTipLamports(c, urgent = false) else 0L)
            val fixed8521 = built.transactions.size * (RoundTrip8418.plannedLegFeeLamports8418(built.cuPrice, 0L,
                CostTrim8151.EST_SWAP_CU_8151) + tip8521).toDouble() / 1_000_000_000.0
            com.lifecyclebot.engine.truth.EntryEconomics8329.executableNetRefusal8521(
                ts, intent8198, solAmount, floorPrice8521, fixed8521, "RAYDIUM_MIN_OUT")?.let { throw RouteEconomicsRefused(it) }
            // V5.0.8850 — the fallback builder has the same last-second stage authority as Pump-first and Jupiter.
            com.lifecyclebot.engine.truth.TradePlan7739.preBroadcastStageRefusal8850(
                ts, maxOf(intent8198.createdAt, intent8198.executableMarkTimestampMs6613))?.let { throw RouteEconomicsRefused(it) }
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_BROADCAST,
                "RAYDIUM buy (third builder) ${"%.4f".format(solAmount)}◎ | txs=${built.transactions.size} | sender=HELIUS_FIRST",
                traderTag = "MEME",
            )
            val sig = BuySubmissionReceipt8397.observeRoute9527(submission8397) {
                com.lifecyclebot.network.RaydiumSellRoute7311.sendBuilt(
                    wallet, built, effectiveSenderTipLamports(c, urgent = false), c.jitoEnabled, effectiveJitoTipLamports(c, urgent = false),
                    intent8085 = com.lifecyclebot.network.SignedTxLedger8085.Intent(ts.mint, "BUY", intentId = submission8397.attemptId, route = "RAYDIUM"),
                    sendObserver8397 = { send ->
                        val route8522 = built.buyRoute8522 ?: throw BuyRouteSafety8522.Refused(
                            "BUY_ROUTE_POOL_PROOF_PENDING_8522", "Raydium build has no bound quote", LiquidityOwnership8522.Status.PENDING)
                        BuyRouteSafety8522.requireAllowed(ts, route8522, "RAYDIUM_FINAL_SIGN")
                        BuySubmissionReceipt8397.observe8397(submission8397, send).also { sent ->
                            if (sent.isNotBlank()) submittedSig8397 = sent
                        }
                    },
                )
            } ?: return null
            submittedSig8397 = sig.takeIf { it.isNotBlank() }
            try { com.lifecyclebot.engine.WalletAccountCache.bustNow() } catch (_: Throwable) {}  // V5.0.8009
            // A confirmed signature keeps the pending liability even when the wallet index lags.
            // A failed pre-read cannot establish the prior quantity on a top-up.
            val pre9235 = preTokenQty
            val qty = if (!pre9235.isFinite()) 0.0 else try {
                val after = wallet.getTokenAccountsWithDecimalsBounded()[ts.mint]?.first ?: 0.0
                (after - pre9235).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            } catch (_: Exception) { 0.0 }
            if (qty == 0.0) {
                try { PendingReconcileQueue.registerBuy(sig = sig, mint = ts.mint, symbol = ts.symbol, tradeKey = tradeKey, traderTag = "MEME", wallet = wallet) } catch (_: Throwable) {}
            }
            val status = if (qty > 0.0) "RAYDIUM_BUY_WALLET_DELTA" else "RAYDIUM_BUY_PENDING_DELTA"
            try {
                PipelineHealthCollector.labelInc(status)
                ForensicLogger.lifecycle(status, "mint=${ts.mint.take(10)} sig=${sig.take(16)} sol=$solAmount provisionalQty=$qty")
            } catch (_: Throwable) {}
            Pair(sig, qty)
        } catch (e: BuyRouteSafety8522.Refused) {
            submittedSig8397?.let { throw SolanaWallet.SentButUnconfirmed7733(it, e) }
            throw e
        } catch (e: com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043) {
            submittedSig8397?.let { throw SolanaWallet.SentButUnconfirmed7733(it, e) }
            throw e
        } catch (e: RouteEconomicsRefused) {
            throw e
        } catch (e: SolanaWallet.SentButUnconfirmed7733) {
            throw e   // V5.0.8085 — possibly-landed buy: the 7733 pending-wallet-delta path owns it
        } catch (e: SolanaWallet.DuplicateOrderPrevented8085) {
            throw e
        } catch (e: Throwable) {
            // A post-send observer failure cannot turn a signed buy into an unsent route miss.
            submittedSig8397?.let { throw SolanaWallet.SentButUnconfirmed7733(it, e) }
            if (e is kotlinx.coroutines.CancellationException) throw e
            try {
                PipelineHealthCollector.labelInc("RAYDIUM_BUY_FAILED_7325")
                ForensicLogger.lifecycle("RAYDIUM_BUY_FAILED_7325", "mint=${ts.mint.take(10)} err=${security.sanitiseForLog(e.message ?: e.javaClass.simpleName).take(160)}")
            } catch (_: Throwable) {}
            null
        }
    }

    /** V5.0.9118 — a locally built pump trade: the unsigned transaction and the curve / pool its last hop trades on. */
    private class LocalPump9118(val built: com.lifecyclebot.network.PumpFunDirectApi.BuiltTx, val routeKey: String, val pool: Boolean,
                                val minOutRaw: Long = 0L)   // V5.0.9210 — the build's guaranteed minimum out: its own executable floor

    /**
     * V5.0.9231 §THE_LOCAL_BUILD_READS_ITS_OWN_CURVE — 00:55 report (5.0.9230): localPump9117{built=0 refused=0 buyNoRead=0
     * on=true}: the local curve builder was never asked; 66 of the session's buys went through Jupiter (BUY p50 15.5 s, call ->
     * send 12.4 s). Both doors in front of it (costAggregatorFirst8151, tryPumpPortalBuy) asked for a curve reading under 30 s
     * old (pumpCurveLive9007), which most coins lack when their ticket arrives; yet the builder reads the curve account itself
     * (getMultipleAccounts, processed) and refuses a complete, empty, cashback, paired or near-complete curve. A pump.fun
     * coin not known graduated and not paired is now taken to the local build; its own read is filed as the account reading
     * (CurveReserves7951.noteAccount7951), which the final-sign curve check then reads. PumpPortal's remote build still needs
     * the earlier reading: without it a refused local build goes to the quoted route.
     */
    private fun localCurveCandidate9231(ts: TokenState): Boolean = try {
        com.lifecyclebot.network.PumpLocalProof9117.enabled9117() && com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) &&
            !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(ts.mint) && !ts.tokenMap.migratedOrGraduated &&
            pairedRouteOpen9400(ts.mint)   // V5.0.9400 — a paired curve is built too (its sell exists: route or PairedBuy9124)
    } catch (_: Throwable) { false }

    /**
     * V5.0.9400 — a paired curve reaches the local build: paired with a pump coin (PumpRoute9118 buys and sells it through
     * that coin), or paired with any other token while PairedBuy9124 may buy it (its sell is the 9400 mirror; until one
     * has landed, one such coin at a time). A SOL curve is unchanged.
     */
    private fun pairedRouteOpen9400(mint: String): Boolean {
        val q = com.lifecyclebot.network.QuoteTruth8952
        if (!q.nonSol8952(mint)) return true
        val quote = try { q.quoteMintOf9105(mint) } catch (_: Throwable) { null }
        if (quote != null && com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(quote)) return true
        return com.lifecyclebot.network.PairedBuy9124.buyOpen9400()
    }

    /** V5.0.9118 — a pump coin on its PumpSwap pool, traded through the local multi-hop route while the local build is on. */
    private fun localPumpPool9118(mint: String): Boolean = try {
        com.lifecyclebot.network.PumpLocalProof9117.enabled9117() && com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) &&
            com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint)
    } catch (_: Throwable) { false }

    /** V5.0.9117 / 9118 — the priority fee the PumpPortal build would set, as a compute-unit price over [cu] units. */
    private fun localMicro9118(mint: String, priorityFeeSol: Double, tradeSol: Double, cu: Int): Long {
        val ordinary = entryOrdinary8151(mint) || Costs8369.entryCapActive8369(true, RunnerGrab7967.isGrabbed7980(mint))
        val feeSol = if (ordinary) com.lifecyclebot.network.PriorityFee8009.ordinaryPumpPortalSol8151(priorityFeeSol.coerceAtLeast(0.0002), tradeSol)
            else com.lifecyclebot.network.PriorityFee8009.pumpPortalSol(priorityFeeSol.coerceAtLeast(0.0002))
        return (feeSol * 1e15 / cu).toLong().coerceAtLeast(1L)
    }

    /**
     * V5.0.9117 — the SOL-paired pump.fun curve buy built locally as `buy_exact_quote_in_v3` (PumpLocalTx9117) from one RPC
     * read of the bonding-curve and mint accounts. V5.0.9118 — what v3 does not take here (Cashback coins, coins paired with
     * another pump coin, a buy that completes the curve, a coin on its PumpSwap pool) is built as one `multi_hop_swap`
     * route (PumpRoute9118). Null when the local build is off or neither applies (a Mayhem curve near its end, a quote that
     * is not a pump coin): PumpPortal's build or the quoted route takes it.
     */
    private fun localPumpBuild9117(ts: TokenState, wallet: SolanaWallet, buySol: Double, slipPct: Int, priorityFeeSol: Double): LocalPump9118? =
        // V5.0.9206 — a build that threw was swallowed by its caller uncounted (localPump9117 showed nothing): it is counted
        try { localPumpBuildInner9206(ts, wallet, buySol, slipPct, priorityFeeSol) }
        catch (t: Throwable) {
            com.lifecyclebot.network.PumpLocalProof9117.inc9117("buyThrew")
            try { PipelineHealthCollector.labelInc("LOCAL_PUMP_BUY_THREW_9206_${t.javaClass.simpleName.take(24)}") } catch (_: Throwable) {}
            null
        }

    private fun localPumpBuildInner9206(ts: TokenState, wallet: SolanaWallet, buySol: Double, slipPct: Int, priorityFeeSol: Double): LocalPump9118? {
        val proof = com.lifecyclebot.network.PumpLocalProof9117
        if (!proof.enabled9117()) return null
        val tx = com.lifecyclebot.network.PumpLocalTx9117
        val route = com.lifecyclebot.network.PumpRoute9118
        val lamports = kotlin.math.round(buySol * 1_000_000_000.0).toLong()
        val curveKey = route.curveOf9118(ts.mint)
        val read = wallet.tradeRead9258("getMultipleAccounts", org.json.JSONArray().put(org.json.JSONArray().put(curveKey).put(ts.mint))   // V5.0.9258 — hedged
            .put(org.json.JSONObject().put("encoding", "base64").put("commitment", "processed")))
        val vals = read.optJSONObject("result")?.optJSONArray("value") ?: run { proof.inc9117("buyNoRead"); return null }   // V5.0.9206 — counted (was a silent end)
        val curveData = vals.optJSONObject(0)?.takeIf { it.optString("owner") == tx.PUMP_PROGRAM_9117 }?.optJSONArray("data")?.optString(0)?.takeIf { it.isNotBlank() }?.let { java.util.Base64.getDecoder().decode(it) }
        val baseProgram = vals.optJSONObject(1)?.optString("owner").orEmpty()
        if (baseProgram != tx.TOKEN_PROGRAM_9117 && baseProgram != tx.TOKEN_2022_9117) { proof.inc9117("refused"); return null }
        val curve = curveData?.let { tx.decodeCurve9117(it) }
        if (curve != null) com.lifecyclebot.network.PumpMints9105.confirm9105(ts.mint, "CURVE_ACCOUNT_READ")
        // V5.0.9231 — the build's own curve read is the coin's account reading (SOL curves only; a paired curve is in its quote's units)
        if (curve != null && curve.quoteMint == tx.WSOL_9117 && !curve.complete && !curve.mayhem) try {   // a Mayhem curve is not LP proof
            com.lifecyclebot.engine.truth.CurveReserves7951.noteAccount7951(ts.mint, curve.virtualQuote / 1e9, curve.virtualTokens / 1e6, curve.realQuote / 1e9)
        } catch (_: Throwable) {}
        val why = tx.refusal9117(curve, lamports)
        if (why == null) {
            val minOut = tx.minTokensOut9117(curve!!, lamports, slipPct)
            if (minOut > 0L) {
                proof.inc9117("built")
                try { PipelineHealthCollector.labelInc("LOCAL_PUMP_BUY_BUILT_9117") } catch (_: Throwable) {}
                return LocalPump9118(com.lifecyclebot.network.PumpFunDirectApi.BuiltTx(tx.buyTx9117(wallet.publicKeyB58, ts.mint, baseProgram, lamports, minOut,
                    localMicro9118(ts.mint, priorityFeeSol, buySol, tx.CU_LIMIT_9117)), slipPct), curveKey, false, minOut)
            }
        }
        // V5.0.9118 — the multi-hop route (one to three curves / pump pools from SOL)
        val resolved9118 = route.resolve9118(wallet, ts.mint)
        // V5.0.9124 — a curve paired with a NON-pump token (USDC, an xStock): Jupiter's SOL -> quote swap and the v3 buy in one transaction
        if (resolved9118 == null && why == "LOCAL_PUMP_PAIRED_COIN_9117" && curve != null)
            try { localPairedBuild9124(ts, wallet, curve, baseProgram, lamports, slipPct, priorityFeeSol, buySol, curveKey) } catch (_: Throwable) { null }?.let { return it }
        val (coinProgram, hops) = resolved9118 ?: run {
            proof.inc9117("refused"); try { PipelineHealthCollector.labelInc(why ?: "LOCAL_ROUTE_UNRESOLVED_9118") } catch (_: Throwable) {}; return null }
        route.refusal9118(hops)?.let { r -> proof.inc9117("refused"); try { PipelineHealthCollector.labelInc(r) } catch (_: Throwable) {}; return null }
        val minOut = route.minOut9118(hops, lamports, sell = false, slipPct = slipPct)
        if (minOut <= 0L) { proof.inc9117("refused"); return null }
        val cu = 80_000 + 60_000 * hops.size
        val last = hops.last()
        proof.inc9117("built")
        try { PipelineHealthCollector.labelInc("LOCAL_PUMP_ROUTE_BUY_BUILT_9118_${hops.size}HOP") } catch (_: Throwable) {}
        return LocalPump9118(com.lifecyclebot.network.PumpFunDirectApi.BuiltTx(route.multiHopTx9118(wallet.publicKeyB58, hops, false, ts.mint, coinProgram,
            lamports, minOut, localMicro9118(ts.mint, priorityFeeSol, buySol, cu)), slipPct),
            (last as? com.lifecyclebot.network.PumpRoute9118.Hop9118.Pool)?.pool ?: curveKey, last is com.lifecyclebot.network.PumpRoute9118.Hop9118.Pool, minOut)
    }

    /**
     * V5.0.9124 — PairedBuy9124: a coin on a curve paired with a non-pump token, bought with SOL in ONE transaction — Jupiter's
     * SOL -> quote swap (v6 quote + /swap-instructions, its lookup tables read from our RPC) and `buy_exact_quote_in_v3`
     * spending exactly the swap's guaranteed minimum. Null (the quoted route takes the ticket) when the quote mint's program
     * is unreadable, the buy would cross the curve's end, or the transaction would not fit.
     */
    private fun localPairedBuild9124(ts: TokenState, wallet: SolanaWallet, curve: com.lifecyclebot.network.PumpLocalTx9117.Curve9117,
                                     baseProgram: String, lamports: Long, slipPct: Int, priorityFeeSol: Double, buySol: Double, curveKey: String): LocalPump9118? {
        val tx = com.lifecyclebot.network.PumpLocalTx9117
        val paired = com.lifecyclebot.network.PairedBuy9124
        fun accounts(keys: List<String>): org.json.JSONArray? = wallet.tradeRead9258("getMultipleAccounts", org.json.JSONArray()   // V5.0.9258 — hedged
            .put(org.json.JSONArray().apply { keys.forEach { put(it) } }).put(org.json.JSONObject().put("encoding", "base64").put("commitment", "processed")))
            .optJSONObject("result")?.optJSONArray("value")
        val quoteProgram = accounts(listOf(curve.quoteMint))?.optJSONObject(0)?.optString("owner").orEmpty()
            .takeIf { it == tx.TOKEN_PROGRAM_9117 || it == tx.TOKEN_2022_9117 } ?: return null
        val (q, ixs) = jupiter.quoteAndInstructions9124(com.lifecyclebot.network.JupiterApi.SOL_MINT, curve.quoteMint, lamports,
            (slipPct * 100).coerceIn(50, 2_000), wallet.publicKeyB58)
        val spendable = q.raw.optString("otherAmountThreshold").toLongOrNull()?.takeIf { it > 0L } ?: return null
        if (spendable * 2 > tx.maxCurveQuote9117(curve)) return null   // a curve-completing paired buy keeps the quoted route
        val minTokens = tx.minTokensOut9117(curve, spendable, slipPct).takeIf { it > 0L } ?: return null
        val tableKeys = ixs.optJSONArray("addressLookupTableAddresses")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        val tableVals = if (tableKeys.isEmpty()) null else accounts(tableKeys)
        val tables = tableKeys.mapIndexedNotNull { i, t ->
            tableVals?.optJSONObject(i)?.optJSONArray("data")?.optString(0)?.takeIf { it.isNotBlank() }
                ?.let { t to paired.lookupAddresses9124(java.util.Base64.getDecoder().decode(it)) }
        }.toMap()
        val unsigned = paired.pairedTx9124(wallet.publicKeyB58, ts.mint, baseProgram, curve.quoteMint, quoteProgram, ixs, spendable, minTokens,
            localMicro9118(ts.mint, priorityFeeSol, buySol, paired.CU_LIMIT_9124), tables)
        if (java.util.Base64.getDecoder().decode(unsigned).size > 1_190) {   // room for the Sender tip key
            try { PipelineHealthCollector.labelInc("LOCAL_PAIRED_TX_TOO_LARGE_9124") } catch (_: Throwable) {}
            return null
        }
        com.lifecyclebot.network.PumpLocalProof9117.inc9117("built")
        try { PipelineHealthCollector.labelInc("LOCAL_PAIRED_BUY_BUILT_9124") } catch (_: Throwable) {}
        paired.noteBought9400(ts.mint)   // V5.0.9400 — held until its sell proves the paired sell
        // V5.0.9400 — the build's own minimum out: the final check prices it (EntryEconomics8329.localFinalRefusal9210), not the SOL curve
        return LocalPump9118(com.lifecyclebot.network.PumpFunDirectApi.BuiltTx(unsigned, slipPct), curveKey, false, minTokens)
    }

    /**
     * V5.0.9118 — a pump coin's sell of [raw] base units built locally: `sell_v3` on a Mayhem SOL curve, else one
     * `multi_hop_swap` route back to SOL (curve, pool, or through the pump coin it is paired with). Null = PumpPortal builds it.
     */
    private fun localPumpSell9118(ts: TokenState, wallet: SolanaWallet, raw: Long?, slipPct: Int, priorityFeeSol: Double): com.lifecyclebot.network.PumpFunDirectApi.BuiltTx? {
        // V5.0.9206 — a coin held off the local route (its local sell just missed, or it has none) is not built locally again here
        if (!com.lifecyclebot.network.PumpLocalProof9117.sellEligible9206(ts.mint)) return null
        return localSellBuild9206(ts, wallet, raw, slipPct, priorityFeeSol, null)?.built
    }

    /**
     * V5.0.9206 — the 9118 local sell build, saying what it built: [LocalSell9206.amm] (which program's error codes are a
     * slippage miss), its floor, and [LocalSell9206.noRoute] when the chain shows no live curve and no canonical pool.
     * With [maxImpactPct] a sell whose own depth takes more than that share is not built (built == null).
     */
    private fun localSellBuild9206(ts: TokenState, wallet: SolanaWallet, raw: Long?, slipPct: Int, priorityFeeSol: Double, maxImpactPct: Double?): LocalSell9206? {
        val proof = com.lifecyclebot.network.PumpLocalProof9117
        if (!proof.enabled9117() || raw == null || raw <= 0L) return null
        val route = com.lifecyclebot.network.PumpRoute9118
        // V5.0.9452 — the sell build's chain reads, timed (11-12 Dec: SELL_TX_BUILT +4.2 / +10.4 / +14.6 s on PUMP_LOCAL sells)
        val t0_9452 = System.currentTimeMillis()
        val resolved9452 = route.resolve9118(wallet, ts.mint)
        try { com.lifecyclebot.engine.truth.BuildClock9418.note9418("SELL_LOCAL_RESOLVE_9452", System.currentTimeMillis() - t0_9452) } catch (_: Throwable) {}
        val (coinProgram, buyHops) = resolved9452 ?: run {
            // V5.0.9400 — a curve paired with a non-pump token: the paired sell (curve sell + Jupiter back to SOL, one transaction)
            if (com.lifecyclebot.network.QuoteTruth8952.nonSol8952(ts.mint))
                (try { localPairedSell9400(ts, wallet, raw, slipPct, priorityFeeSol, maxImpactPct) } catch (_: Throwable) { null })?.let { return it }
            proof.inc9117("refused"); return LocalSell9206(null, true, 0L, route.lastResolveNoRoute9206()) }
        val first = buyHops.last()
        val hops = buyHops.reversed()
        if (maxImpactPct != null && route.sellImpactPct9206(hops, raw) > maxImpactPct) {
            proof.inc9117("sellImpactHeld"); try { PipelineHealthCollector.labelInc("LOCAL_SELL_IMPACT_HELD_9206") } catch (_: Throwable) {}
            return LocalSell9206(null, true, 0L, false)
        }
        if (buyHops.size == 1 && first is com.lifecyclebot.network.PumpRoute9118.Hop9118.Curve && first.curve.mayhem && first.quote == com.lifecyclebot.network.PumpLocalTx9117.WSOL_9117) {
            val minSol = route.minOut9118(buyHops, raw, sell = true, slipPct = slipPct)
            if (minSol <= 0L) return LocalSell9206(null, false, 0L, false)
            proof.inc9117("built")
            return LocalSell9206(com.lifecyclebot.network.PumpFunDirectApi.BuiltTx(route.sellV3Tx9118(wallet.publicKeyB58, ts.mint, coinProgram, raw, minSol,
                localMicro9118(ts.mint, priorityFeeSol, 0.0, 140_000)), slipPct), false, minSol, false)
        }
        route.refusal9118(buyHops)?.let { r -> proof.inc9117("refused"); try { PipelineHealthCollector.labelInc(r) } catch (_: Throwable) {}; return LocalSell9206(null, true, 0L, false) }
        val minSol = route.minOut9118(hops, raw, sell = true, slipPct = slipPct)
        if (minSol <= 0L) { proof.inc9117("refused"); return LocalSell9206(null, true, 0L, false) }
        proof.inc9117("built")
        try { PipelineHealthCollector.labelInc("LOCAL_PUMP_ROUTE_SELL_BUILT_9118_${hops.size}HOP") } catch (_: Throwable) {}
        return LocalSell9206(com.lifecyclebot.network.PumpFunDirectApi.BuiltTx(route.multiHopTx9118(wallet.publicKeyB58, hops, true, ts.mint, coinProgram, raw, minSol,
            localMicro9118(ts.mint, priorityFeeSol, 0.0, 80_000 + 60_000 * hops.size)), slipPct), true, minSol, false)
    }

    private fun tryPumpPortalBuy(
        ts: TokenState,
        wallet: SolanaWallet,
        solAmount: Double,
        slipPct: Int,
        priorityFeeSol: Double,
        useJito: Boolean,
        jitoTipLamports: Long,
        tradeKey: String,
        traderTag: String,
        submission8397: BuySubmissionReceipt8397? = null,
        owner8418: com.lifecyclebot.network.SignedTxLedger8085.Intent? = null,
    ): Pair<String, Double>? {
        var submittedSig8397: String? = null
        var localSent9127 = false   // V5.0.9127 — a local build was sent: its chain outcome reaches PumpLocalProof9117
        if (pumpMarkStale9127.remove(ts.mint)) return null   // V5.0.9127 — a stale pump mark: the quoted route takes the ticket
        return try {
            // The local API returns a transaction without an AMM quote/pool identity. Use its
            // explicit curve selector only with actual fresh curve-account evidence. Ordinary
            // AMMs continue through Jupiter/Raydium, whose selected pools can be verified.
            val curve8522 = if (!ts.tokenMap.migratedOrGraduated && LiquidityOwnership8522.pumpCurveLive9007(ts.mint))
                try { com.lifecyclebot.network.PumpCurveKeys7269.canonicalCurveKey7392(ts.mint).orEmpty() }
                catch (_: Throwable) { "" } else ""
            // V5.0.9118 — a pump coin on its PumpSwap pool enters here too while the local build is on (its route is built locally)
            val localPool9118 = curve8522.isBlank() && localPumpPool9118(ts.mint)
            // V5.0.9231 — no reading yet, but a pump.fun curve coin: the local build reads the curve itself (PumpPortal does not)
            val ownRead9231 = curve8522.isBlank() && !localPool9118 && localCurveCandidate9231(ts)
            if (curve8522.isBlank() && !localPool9118 && !ownRead9231) {
                try { PipelineHealthCollector.labelInc("PUMP_BUY_NEEDS_QUOTED_POOL_8522") } catch (_: Throwable) {}
                return null
            }
            val pumpVenue = "pump.fun-verified-curve"

            // V5.9.495d — DEEP FORENSICS for buys. Snapshot wallet SOL +
            // existing token balance pre-broadcast so the operator can see
            // the before/after at the trade screen. Async post-broadcast
            // watcher logs BUY_VERIFIED_LANDED when the chain catches up.
            // V5.0.8094 — the cached wallet balance when present (no RPC round trip in front of the buy); RPC otherwise.
            val preWalletSol: Double = WalletManager.cachedSolBalance().takeIf { it > 0.0 }
                ?: try { wallet.getSolBalance() } catch (_: Throwable) { -1.0 }
            // V5.0.9163 — the pre-buy token read runs beside the buy (it was up to 5 s in front of it); awaited after the send
            val preTokenRead9163 = PreBuyRead9163.start { wallet.getTokenAccountsWithDecimalsBounded()[ts.mint]?.first ?: 0.0 }
            val preTokenQty: Double by lazy { PreBuyRead9163.await(preTokenRead9163) }
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_QUOTE_TRY,
                "📋 PRE-BUY: walletSol=${"%.4f".format(preWalletSol)} | preTokenBal=${PreBuyRead9163.peek(preTokenRead9163)} | venue=$pumpVenue",
                solAmount = solAmount, traderTag = traderTag,
            )

            // V5.9.751 — Base44 ticket item #7: WALLET_BALANCE_UNKNOWN abort.
            // -1.0 is the sentinel for "getSolBalance threw" — RPC unreachable
            // or returned invalid API key. Building/broadcasting against an
            // unknown wallet state is unsafe: we could oversize the buy and
            // have it fail downstream, leaving phantom PUMP_DIRECT artifacts.
            // Cleanly fall through (return null) so the outer caller falls
            // back to Jupiter (which has its own balance gates).
            if (preWalletSol < 0.0) {
                LiveTradeLogStore.log(
                    tradeKey, ts.mint, ts.symbol, "BUY",
                    LiveTradeLogStore.Phase.BUY_FAILED,
                    "WALLET_BALANCE_UNKNOWN — RPC returned no SOL balance (-1.0 sentinel). Refusing to build PUMP_DIRECT tx against unknown state.",
                    traderTag = traderTag,
                )
                ErrorLogger.warn("Executor",
                    "[EXECUTION/WALLET_BALANCE_UNKNOWN] ${ts.symbol}: getSolBalance returned -1 sentinel, aborting PUMP-FIRST")
                return null
            }
            val processorPlan = recalcBuyPlanForProcessor(
                ts = ts,
                wallet = wallet,
                processor = "PUMPPORTAL_BUY_INTERNAL",
                requestedSol = solAmount,
                priorityFeeSol = priorityFeeSol,
                jitoTipLamports = jitoTipLamports,
                tradeKey = tradeKey,
                traderTag = traderTag,
            ) ?: return null
            val buySol = processorPlan.solAmount
            // Preserve the approval that existed before the asynchronous builder; a newer ticket
            // must not retroactively authorize the transaction built for the old generation.
            val pumpApproved8521 = submission8397?.let { ExecutableOpenGate.ticketForAttempt(it.attemptId) }
            // V5.0.8418 — an entry spends exactly its sealed ticket on this route too (no quote: size / strategy / chase).
            if (submission8397 != null) EntryContinuity8418.pumpRefusal8418(ts, submission8397.attemptId, buySol)?.let {
                LiveTradeLogStore.log(tradeKey, ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.BUY_FAILED,
                    "PUMP-FIRST refused: $it — the Jupiter route re-checks the same ticket", solAmount = buySol, traderTag = traderTag)
                return null
            }
            // V5.0.9201 — the final curve-sized net check, before the build, at the lowest fixed cost the send can carry
            if (pumpApproved8521 != null) com.lifecyclebot.engine.truth.EntryEconomics8329.pumpPreBuildRefusal9201(
                ts, pumpApproved8521, buySol, slipPct, priorityFeeSol.coerceAtLeast(0.0) + 5_000L / 1_000_000_000.0)?.let {
                LiveTradeLogStore.log(tradeKey, ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.BUY_FAILED,
                    "PUMP-FIRST pre-build economics: $it — not built; the Jupiter route takes the same ticket", solAmount = buySol, traderTag = traderTag)
                return null
            }

            onLog("🚀 PUMP-FIRST BUY [$pumpVenue]: ${ts.symbol} → PumpPortal ${"%.4f".format(buySol)}◎ @ ${slipPct}% slip", ts.mint)
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_QUOTE_TRY,
                "🚀 PUMP-FIRST BUY [$pumpVenue] ${"%.4f".format(buySol)}◎ @ ${slipPct}% | priorityFee=${priorityFeeSol}◎ | tip=${jitoTipLamports}lam",
                solAmount = buySol, traderTag = traderTag,
            )
            PumpLanding8288.prefetchBlockhash8337(wallet)  // V5.0.8337 — our fresh blockhash is read in parallel with the PumpPortal build (2 s cache; freshen8288 below uses it)
            val pumpBuildStarted8522 = System.currentTimeMillis()
            // V5.0.9117 — the curve buy is built here from the curve account (PumpLocalTx9117: no PumpPortal call, no
            //    PumpPortal fee); PumpPortal's build is the fallback when the local build refuses or is off.
            val localRoute9118 = try { localPumpBuild9117(ts, wallet, buySol, slipPct, priorityFeeSol) } catch (_: Throwable) { null }
            com.lifecyclebot.engine.truth.BuildClock9418.note9418(if (localRoute9118?.built != null) "LOCAL_BUILD" else "LOCAL_NOT_BUILT", System.currentTimeMillis() - pumpBuildStarted8522)   // V5.0.9418
            val local9117 = localRoute9118?.built
            if (localPool9118 && localRoute9118?.pool != true) return null   // a pool coin is only bought here on its local pool route
            // V5.0.9231 — entered on the build's own read: only that build is sent here; the curve it read is the sign's proof
            if (ownRead9231 && (local9117 == null || localRoute9118?.pool == true)) {
                try { PipelineHealthCollector.labelInc("LOCAL_PUMP_OWN_READ_NOT_BUILT_9231") } catch (_: Throwable) {}
                return null
            }
            val curveSign9231 = if (ownRead9231) (try { com.lifecyclebot.network.PumpCurveKeys7269.canonicalCurveKey7392(ts.mint).orEmpty() } catch (_: Throwable) { "" })
                .ifBlank { localRoute9118?.routeKey.orEmpty() } else curve8522
            if (ownRead9231) try { PipelineHealthCollector.labelInc("LOCAL_PUMP_OWN_READ_BUILT_9231") } catch (_: Throwable) {}
            // V5.0.9206 — PumpPortal's landing record (8288 / 8412: its lifetime rows) and its endpoint health judge PumpPortal's
            //    OWN build. They stood in front of the local build too: 1 Dec 02:30, 21 of 29 pump-route buys were routed away
            //    on PumpPortal's record before the local build was asked (localPump9117 built=1 that session).
            if (local9117 == null) {
                if (PumpLanding8288.skipPumpPortalBuy8288(ts.mint)) return null  // V5.0.8288 — PumpPortal's recent buys are not landing: Jupiter / Raydium (Sender first)
                if (ExecutionEndpointHealth.isDisabled("PUMP_DIRECT_BUILD", ts.mint) || com.lifecyclebot.engine.sell.MemeVenueRouter.isPumpRouteInvalid(ts.mint)) {
                    try { ForensicLogger.lifecycle("PUMP_DIRECT_SKIPPED_RERESOLVE", "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=endpoint_or_mint_route_disabled") } catch (_: Throwable) {}
                    return null
                }
                com.lifecyclebot.network.PumpLocalProof9117.inc9117("buyRemoteBuild")   // no local build for this coin: PumpPortal's build follows
            }
            val built = local9117 ?: com.lifecyclebot.network.PumpFunDirectApi.buildBuyTx(
                publicKeyB58    = wallet.publicKeyB58,
                mint            = ts.mint,
                solAmount       = buySol,
                slippagePercent = slipPct,
                priorityFeeSol  = priorityFeeSol,
                ordinary8151    = entryOrdinary8151(ts.mint) || Costs8369.entryCapActive8369(true, RunnerGrab7967.isGrabbed7980(ts.mint)),  // V5.0.8151 — medium priority for a discretionary entry; V5.0.8369 — capped to the ticket unless capped buys stop landing
                pool8522        = "pump",
            )
            if (local9117 == null) com.lifecyclebot.engine.truth.BuildClock9418.note9418("REMOTE_BUILD_AFTER_LOCAL", System.currentTimeMillis() - pumpBuildStarted8522)   // V5.0.9418
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_TX_BUILT,
                "Tx built | router=PUMP_DIRECT | slip=${slipPct}% | bytes=${built.txBase64.length}",
                traderTag = traderTag,
            )
            if (entryOrdinary8151(ts.mint) && costPumpBuySimRefused8151(ts, built.txBase64, wallet, tradeKey)) return null  // V5.0.8151 — never pay for a doomed buy; V5.0.8337 — no 900 ms preflight in front of an entry that pays to land
            val pumpTx8288 = PumpLanding8288.freshen8288(wallet, built.txBase64)  // V5.0.8288 — our fresh blockhash, not PumpPortal's build-time one
            // V5.0.9117 — a local build carries no blockhash of its own: unwritten, it is not sent (the quoted route takes the ticket);
            //    until proven, it is simulated on chain first and a failure falls back the same way.
            if (local9117 != null) {
                if (pumpTx8288 == built.txBase64) {
                    com.lifecyclebot.network.PumpLocalProof9117.inc9117("fallback")
                    try { PipelineHealthCollector.labelInc("LOCAL_PUMP_NO_BLOCKHASH_FALLBACK_9117") } catch (_: Throwable) {}
                    return null
                }
                if (com.lifecyclebot.network.PumpLocalProof9117.mustSimulate9117()) {
                    val simErr9117 = try { jupiter.simulateSwap(pumpTx8288, wallet.rpcUrl) } catch (e: Throwable) { "RPC error: simulate threw ${e.javaClass.simpleName}" }
                    // V5.0.9206 — a simulator that did not answer (an RPC error on every rung) proves nothing about the build: the
                    //    buy is not sent unproven, and the miss no longer counts toward switching the local build off
                    if (simErr9117 == null || CostTrim8151.simDefiniteReject8151(simErr9117)) com.lifecyclebot.network.PumpLocalProof9117.noteSim9117(simErr9117)
                    else com.lifecyclebot.network.PumpLocalProof9117.inc9117("buySimUnavailable")
                    if (simErr9117 != null) {
                        com.lifecyclebot.network.PumpLocalProof9117.inc9117("fallback")
                        LiveTradeLogStore.log(tradeKey, ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.BUY_FAILED,
                            "LOCAL PUMP build simulation failed — quoted route takes the ticket: ${simErr9117.take(120)}", traderTag = traderTag)
                        return null
                    }
                }
                localSent9127 = true   // cleared to send; "sent" is counted at the broadcast itself (V5.0.9210: it was counted here, before the final doors)
            }
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("BUY_BROADCAST", "mint=${ts.mint.take(10)} symbol=${ts.symbol} route=PUMP_FIRST sol=$buySol slip=$slipPct") } catch (_: Throwable) {}
            // V5.9.602 — Pump-first must NOT treat a submitted signature as
            // a completed buy. sendTransaction/Jito acceptance can still expire
            // or fail before landing, which created ghost "held" positions with
            // no wallet tokens. Use the confirmed path just like Jupiter.
            // V5.0.7311 — PumpPortal buy was hard-wired senderCompatible=false,
            // so Helius Sender never carried it. The PumpPortal v0 tx carries its
            // priority fee (CU price); wrap it in the Helius Sender envelope and
            // broadcast Helius first. An envelope miss keeps the original tx on
            // the Jito / RPC path exactly as before.
            val pumpEnv7311 = try {
                com.lifecyclebot.network.HeliusSenderEnvelope7250.build(
                    // V5.0.7980 — a grabbed runner / proven-cell / specialist entry lands next slot (doubled tip).
                    // V5.0.8151 — an ordinary entry pays the SWQOS-only minimum tip with headroom (costSenderTip8151).
                    pumpTx8288, wallet.publicKeyB58, costSenderTip8151(cfg(), urgent = RunnerGrab7967.isGrabbed7980(ts.mint), ordinary = entryOrdinary8151(ts.mint), entry = true, ticketSol8369 = buySol, pump8369 = true),
                )
            } catch (_: Throwable) { null }
            try {
                PipelineHealthCollector.labelInc(if (pumpEnv7311 != null) "PUMP_BUY_HELIUS_SENDER_7311" else "PUMP_BUY_HELIUS_ENVELOPE_REFUSED_7311")
            } catch (_: Throwable) {}
            // V5.0.8521 — the earlier mark/continuity check preceded network work. Re-read the
            // current curve and ticket here, AFTER build/freshen/envelope and BEFORE any signature.
            // An unpriced Pump route falls through to the quoted Jupiter route; no ticket is spent.
            if (submission8397 != null) {
                val finalIntent8521 = ExecutableOpenGate.ticketForAttempt(submission8397.attemptId)
                val finalTip8521 = pumpEnv7311?.tipLamports ?: if (useJito) maxOf(jitoTipLamports, 200_000L) else 0L
                val finalFixed8521 = priorityFeeSol.coerceAtLeast(0.0) + (5_000L + finalTip8521) / 1_000_000_000.0
                val finalRefusal8521 = EntryContinuity8418.refusal8418(pumpApproved8521, finalIntent8521, ts.mint,
                    kotlin.math.round(buySol * 1_000_000_000.0).toLong(), ts.lastPrice, null, null)
                    ?: if (finalIntent8521 == null) "ENTRY_EXECUTABLE_APPROVAL_GONE_8521"
                    // V5.0.9210 — a buy built here is priced on the reserves it read (its minimum out), on whatever venue its route ends:
                    //    the curve-sized check below reads the bonding curve's stored reserves, which a graduated coin does not have
                    else if (localSent9127 && (localRoute9118?.minOutRaw ?: 0L) > 0L)
                        com.lifecyclebot.engine.truth.EntryEconomics8329.localFinalRefusal9210(
                            ts, finalIntent8521, buySol, localRoute9118?.minOutRaw ?: 0L, built.pickedSlippagePct, finalFixed8521)
                    else
                        com.lifecyclebot.engine.truth.EntryEconomics8329.pumpFinalRefusal8521(
                            ts, finalIntent8521, buySol, built.pickedSlippagePct, finalFixed8521)
                if (finalRefusal8521 != null) {
                    PipelineHealthCollector.labelInc(finalRefusal8521)
                    if (localSent9127) com.lifecyclebot.network.PumpLocalProof9117.noteBuyStop9210(finalRefusal8521)
                    LiveTradeLogStore.log(tradeKey, ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.BUY_FAILED,
                        "PUMP-FIRST final economics: $finalRefusal8521 — retry same ticket on quoted route", traderTag = traderTag)
                    return null
                }
                // Recheck only an actual NEW signed/market mark before the Pump-first signing door, like Jupiter.
                finalIntent8521?.let { sealed8850 ->
                    com.lifecyclebot.engine.truth.TradePlan7739.preBroadcastStageRefusal8850(
                        ts, maxOf(sealed8850.createdAt, sealed8850.executableMarkTimestampMs6613))?.let {
                        PipelineHealthCollector.labelInc(it)
                        if (localSent9127) com.lifecyclebot.network.PumpLocalProof9117.noteBuyStop9210(it)
                        LiveTradeLogStore.log(tradeKey, ts.mint, ts.symbol, "BUY", LiveTradeLogStore.Phase.BUY_FAILED,
                            "PUMP-FIRST updated-stage wait: $it", traderTag = traderTag)
                        return null
                    }
                }
            }
            // V5.0.8169 — name the route actually used: the Sender envelope (when built) plus the parallel RPC fan-out
            // (paid + public). The old label said JITO whenever Jito was enabled, even when Sender carried the buy.
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_BROADCAST,
                "Broadcasting PUMP-FIRST BUY @ ${slipPct}% | route=${if (pumpEnv7311 != null) "SENDER" else if (useJito) "JITO" else "RPC"}+RPC_FANOUT",
                traderTag = traderTag,
            )
            // V5.0.8085 — bound to (mint, BUY): an unresolved earlier buy blocks a second order; a sent-but-unconfirmed
            // outcome propagates to liveBuy's 7733 pending-wallet-delta path instead of falling through to Jupiter.
            BuyRouteSafety8522.requireAllowed(ts,
                if (localRoute9118?.pool == true) BuyRouteSafety8522.Route(com.lifecyclebot.network.JupiterApi.SOL_MINT, ts.mint, pumpBuildStarted8522,
                    listOf(localRoute9118.routeKey), "PUMPSWAP_LOCAL_9118")   // V5.0.9118 — the pool the route buys on proves its own LP
                else BuyRouteSafety8522.pumpCurve(ts.mint, curveSign9231, pumpBuildStarted8522), "PUMP_CURVE_FINAL_SIGN")
            // V5.0.9206 — a locally built buy is recorded under its own route: its landings and misses are its own record, not PumpPortal's
            com.lifecyclebot.network.SignedTxLedger8085.intend(if (localSent9127) com.lifecyclebot.network.SignedTxLedger8085.Intent(ts.mint, "BUY", positionId = owner8418?.positionId.orEmpty(),
                    intentId = submission8397?.attemptId ?: owner8418?.intentId.orEmpty(), route = com.lifecyclebot.network.PumpLocalProof9117.ROUTE_9206)
                else com.lifecyclebot.network.SignedTxLedger8085.Intent(ts.mint, "BUY", positionId = owner8418?.positionId.orEmpty(), intentId = submission8397?.attemptId ?: owner8418?.intentId.orEmpty(), route = "PUMPPORTAL"))
            if (localSent9127) com.lifecyclebot.network.PumpLocalProof9117.inc9117("sent")   // V5.0.9210 — counted where it is broadcast
            val sig = BuySubmissionReceipt8397.observe8397(submission8397) {
                wallet.signSendAndConfirm(
                    pumpEnv7311?.txBase64 ?: pumpTx8288,
                    useJito && pumpEnv7311 == null,
                    maxOf(jitoTipLamports, 200_000L),
                    senderCompatible = pumpEnv7311 != null,
                )
            }
            submittedSig8397 = sig.takeIf { it.isNotBlank() }
            if (localSent9127 && sig.isNotBlank()) com.lifecyclebot.network.PumpLocalProof9117.noteChain9127(null)
            // Sanity: signSendAndConfirm throws on RPC/on-chain failure, but defensively
            // verify the returned sig is non-blank before trusting it.
            if (sig.isBlank()) {
                onLog("⚠️ PUMP-FIRST BUY: blank confirmed sig — falling through to Jupiter", ts.mint)
                LiveTradeLogStore.log(
                    tradeKey, ts.mint, ts.symbol, "BUY",
                    LiveTradeLogStore.Phase.BUY_FAILED,
                    "PUMP-FIRST: blank signature — falling back to Jupiter",
                    traderTag = traderTag,
                )
                return null
            }
            onLog("✅ PUMP-FIRST BUY CONFIRMED: sig=${sig.take(20)}… (verifying token arrival)", ts.mint)
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_CONFIRMED,
                "✅ Tx confirmed on-chain — awaiting token-arrival verification",
                sig = sig, traderTag = traderTag,
            )
            try { com.lifecyclebot.engine.ForensicLogger.lifecycle("BUY_CONFIRMED", "mint=${ts.mint.take(10)} symbol=${ts.symbol} signature=${sig.take(16)} route=PUMP_FIRST") } catch (_: Throwable) {}

            // V5.9.495l — PRIMARY qty source = WALLET, FALLBACK = price math.
            // Operator (06 May 2026): "phantom bought but they are in the
            // wallet then sold fine but same issue weird price calculation
            // displayed in journal". Estimating qty from `solAmount × solPx
            // ÷ getActualPrice` was hitting stale/zero/wrong prices, baking
            // a wildly wrong qty into the position record. Realised gains
            // then showed +62000% on sells because qty was inflated 1000×.
            //
            // New order:
            //   1. Read wallet token balance immediately (best-effort,
            //      RPC may not have indexed yet — that's fine).
            //   2. If wallet shows the new tokens → use that delta as qty.
            //   3. Else fall back to price math, kick off the watchdog
            //      (which reconciles asynchronously below).
            //
            // V5.9.495r — operator: "meme trader is extremely quiet in
            // live mode only 1 trade open". The 1.5s Thread.sleep on
            // every buy was serializing the bot's coroutine — at 10
            // buys/min that's 25% of the loop wasted in sleep. Removed;
            // the watchdog (below) handles the RPC-lag case anyway.
            // V5.0.8009 — the post-buy read must not be served the 5 s pre-buy snapshot (firstReadQty ~0).
            try { com.lifecyclebot.engine.WalletAccountCache.bustNow() } catch (_: Throwable) {}
            val firstReadQty: Double = try {
                val cur = wallet.getTokenAccountsWithDecimalsBounded()[ts.mint]?.first ?: 0.0
                (cur - preTokenQty).coerceAtLeast(0.0)
            } catch (_: Throwable) { 0.0 }

            val price = getActualPrice(ts).takeIf { it > 0.0 } ?: ts.position.entryPrice.takeIf { it > 0.0 }
            val solPriceUsd = WalletManager.lastKnownSolPrice
            val priceMathQty = if (price != null && price > 0.0 && solPriceUsd > 0.0) {
                (buySol * solPriceUsd) / price
            } else {
                // Unknown quantity remains pending until wallet/tx proof.
                // A one-token placeholder corrupts cost basis and PnL.
                0.0
            }

            // Trust the wallet read if it returned a non-trivial delta
            // (≥1% of price-math estimate) — that's our ground truth.
            val estimatedQty = if (firstReadQty > priceMathQty * 0.01 && firstReadQty > 0.0) {
                LiveTradeLogStore.log(
                    tradeKey, ts.mint, ts.symbol, "BUY",
                    LiveTradeLogStore.Phase.BUY_VERIFY_POLL,
                    "🔍 Wallet ground truth: qty=${"%.4f".format(firstReadQty)} (price-math estimate would have been ${"%.4f".format(priceMathQty)})",
                    tokenAmount = firstReadQty, sig = sig, traderTag = traderTag,
                )
                firstReadQty
            } else {
                LiveTradeLogStore.log(
                    tradeKey, ts.mint, ts.symbol, "BUY",
                    LiveTradeLogStore.Phase.BUY_VERIFY_POLL,
                    "🔍 Estimated qty=${"%.4f".format(priceMathQty)} @ price=${price?.let { "%.8f".format(it) } ?: "N/A"} | wallet read returned ${"%.4f".format(firstReadQty)} — using price math, watchdog will reconcile",
                    tokenAmount = priceMathQty, sig = sig, traderTag = traderTag,
                )
                priceMathQty
            }

            // V5.9.495d — BACKGROUND BUY VERIFY watchdog. Polls wallet
            // token balance every 3s up to 45s, logs LANDED when the new
            // bag shows up, reconciles ts.position.qtyToken to the actual
            // on-chain qty if it differs from estimate by >5%. Logs
            // BUY_PHANTOM if the chain never indexes the buy (catastrophic
            // RPC fail or tx revert post-broadcast).
            try {
                kotlinx.coroutines.GlobalScope.launch(AppDispatchers.sideEffect) {
                    val deadlineMs = System.currentTimeMillis() + 45_000L
                    var poll = 0
                    var landed = false
                    while (System.currentTimeMillis() < deadlineMs && !landed) {
                        kotlinx.coroutines.delay(3_000)
                        poll++
                        val curTok = try {
                            wallet.getTokenAccountsWithDecimalsBounded()[ts.mint]?.first ?: 0.0
                        } catch (_: Throwable) { 0.0 }
                        val curSol = try { wallet.getSolBalance() } catch (_: Throwable) { -1.0 }
                        val tokenDelta = curTok - preTokenQty
                        if (tokenDelta > 0.0 && curTok > 0.0) {
                            landed = true
                            val solSpent = if (preWalletSol > 0.0 && curSol >= 0.0) preWalletSol - curSol else solAmount
                            LiveTradeLogStore.log(
                                tradeKey, ts.mint, ts.symbol, "BUY",
                                LiveTradeLogStore.Phase.BUY_VERIFIED_LANDED,
                                "✅ TOKENS LANDED: +${"%.4f".format(tokenDelta)} (poll #$poll) | SOL spent=${"%.4f".format(solSpent)}◎ | wallet now ${"%.4f".format(curSol)}◎",
                                tokenAmount = tokenDelta, sig = sig, solAmount = solSpent, traderTag = traderTag,
                            )
                            onLog("✅ PUMP-FIRST tokens landed on-chain: +${"%.4f".format(tokenDelta)} ${ts.symbol} (poll #$poll)", ts.mint)
                            // Reconcile ts.position.qtyToken if estimate diverged >5%.
                            val divergence = Math.abs(tokenDelta - estimatedQty) / estimatedQty.coerceAtLeast(1e-9)
                            if (divergence > 0.05) {
                                LiveTradeLogStore.log(
                                    tradeKey, ts.mint, ts.symbol, "BUY",
                                    LiveTradeLogStore.Phase.BUY_VERIFIED_LANDED,
                                    "🔄 Qty reconciled: estimate=${"%.4f".format(estimatedQty)} → actual=${"%.4f".format(tokenDelta)} (${"%.1f".format(divergence*100)}% off)",
                                    tokenAmount = tokenDelta, sig = sig, traderTag = traderTag,
                                )
                                // V5.0.8418 — a wallet-wide token read never sets the position: on a top-up this
                                // replaced the whole bag with the added leg. The tx receipt books the quantity.
                                Settlement8418.count8418("PUMP_BUY_WALLET_QTY_NOT_BOOKED_8418")
                            }
                        }
                    }
                    if (!landed) {
                        // V5.9.495z4 — operator spec: BUY_PHANTOM must NOT be
                        // emitted if tx-parse already proved a token delta on
                        // the same sig / tradeKey. The store-level monotonic
                        // guard suppresses any leak; short-circuit here too.
                        if (LiveTradeLogStore.isTerminallyResolved(tradeKey, sig)) {
                            ErrorLogger.debug(
                                "Executor",
                                "PUMP-FIRST BUY watchdog: trade already terminally resolved (sig=${sig.take(16)}) — skipping BUY_PHANTOM"
                            )
                        } else {
                            LiveTradeLogStore.log(
                                tradeKey, ts.mint, ts.symbol, "BUY",
                                LiveTradeLogStore.Phase.SELL_VERIFY_INCONCLUSIVE_PENDING,
                                "⏳ 45s post-broadcast: no token delta yet — registering for 2/5/10 min reconcile sig=${sig.take(16)}",
                                sig = sig, traderTag = traderTag,
                            )
                            try {
                                PendingReconcileQueue.registerBuy(
                                    sig = sig,
                                    mint = ts.mint,
                                    symbol = ts.symbol,
                                    tradeKey = tradeKey,
                                    traderTag = traderTag,
                                    wallet = wallet,
                                )
                            } catch (_: Throwable) {}
                        }
                    }
                }
            } catch (_: Exception) {}
            Pair(sig, estimatedQty)
        } catch (e: SolanaWallet.SentButUnconfirmed7733) {
            throw e   // V5.0.8085 — possibly-landed buy: never a silent fallthrough to a competing Jupiter buy
        } catch (e: SolanaWallet.DuplicateOrderPrevented8085) {
            throw e
        } catch (e: BuyRouteSafety8522.Refused) {
            submittedSig8397?.let { throw SolanaWallet.SentButUnconfirmed7733(it, e) }
            throw e
        } catch (e: com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043) {
            submittedSig8397?.let { throw SolanaWallet.SentButUnconfirmed7733(it, e) }
            throw e
        } catch (pumpEx: Exception) {
            submittedSig8397?.let { throw SolanaWallet.SentButUnconfirmed7733(it, pumpEx) }
            if (pumpEx is kotlinx.coroutines.CancellationException) throw pumpEx
            val safe = security.sanitiseForLog(pumpEx.message ?: "unknown")
            if (localSent9127) com.lifecyclebot.network.PumpLocalProof9117.noteChain9127(safe.ifBlank { pumpEx.javaClass.simpleName })   // V5.0.9127
            // V5.9.778 — EMERGENT MEME-ONLY: classify TLS / cert errors.
            // Operator forensics 5.0.2709 showed
            //   PUMP-FIRST BUY failed: java.security.cert.CertPathValidatorException:
            //   Trust anchor for certification path not found
            // The bot silently fell back to Jupiter using the SAME pre-buy
            // wallet snapshot, racing other concurrent buys. We now mark
            // the error as ROUTE_UNAVAILABLE_TLS in forensics so the operator
            // can spot it, and emit a distinct log line. The Jupiter fallback
            // is still attempted (better than refusing the buy) but the
            // MEME_LIVE_BUY_MUTEX (V5.9.778) ensures only one fallback runs.
            val isTls = pumpEx is javax.net.ssl.SSLHandshakeException ||
                pumpEx is javax.net.ssl.SSLPeerUnverifiedException ||
                pumpEx is java.security.cert.CertPathValidatorException ||
                (pumpEx.cause is java.security.cert.CertPathValidatorException) ||
                safe.contains("CertPath", ignoreCase = true) ||
                safe.contains("Trust anchor", ignoreCase = true) ||
                safe.contains("SSLHandshake", ignoreCase = true)
            if (isTls) {
                onLog("🔒 PUMP-FIRST BUY: TLS trust anchor failure — ROUTE_UNAVAILABLE_TLS. Falling through to Jupiter.", ts.mint)
                LiveTradeLogStore.log(
                    tradeKey, ts.mint, ts.symbol, "BUY",
                    LiveTradeLogStore.Phase.BUY_FAILED,
                    "ROUTE_UNAVAILABLE_TLS — PumpPortal cert chain rejected by Android truststore: ${safe.take(80)} — falling back to Jupiter",
                    traderTag = traderTag,
                )
                try {
                    ForensicLogger.lifecycle(
                        "ROUTE_UNAVAILABLE_TLS",
                        "mint=${ts.mint.take(10)} symbol=${ts.symbol} err=${safe.take(80)}",
                    )
                } catch (_: Throwable) {}
            } else {
                val isPump1788 = safe.contains("0x1788", ignoreCase = true) || safe.contains("custom program error", ignoreCase = true)
                if (isPump1788) {
                    try { ExecutionEndpointHealth.disable("PUMP_DIRECT_SIM", "0x1788 simulation rejected route", 60_000L, ts.mint) } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.sell.MemeVenueRouter.markPumpRouteInvalid(ts.mint) } catch (_: Throwable) {}
                    try { PipelineHealthCollector.labelInc("PUMP_DIRECT_SIM_0X1788") } catch (_: Throwable) {}
                    try { ForensicLogger.lifecycle("PUMP_DIRECT_0X1788_ROUTE_DISABLED", "mint=${ts.mint.take(10)} symbol=${ts.symbol} action=refresh_accounts_blockhash_verify_migration_then_rotate_route err=${safe.take(120)}") } catch (_: Throwable) {}
                    onLog("⚠️ PUMP-FIRST BUY 0x1788 simulation rejected — disabling Pump Direct for mint and rotating route", ts.mint)
                    LiveTradeLogStore.log(
                        tradeKey, ts.mint, ts.symbol, "BUY",
                        LiveTradeLogStore.Phase.BUY_SIM_FAIL,
                        "PUMP_DIRECT_SIM_FAIL_0X1788 — route disabled for mint; refresh accounts/blockhash/migration then rotate provider",
                        traderTag = traderTag,
                    )
                } else {
                    onLog("⚠️ PUMP-FIRST BUY failed (${safe.take(80)}) — falling through to Jupiter Ultra", ts.mint)
                    LiveTradeLogStore.log(
                        tradeKey, ts.mint, ts.symbol, "BUY",
                        LiveTradeLogStore.Phase.BUY_FAILED,
                        "PUMP-FIRST BUY failed: ${safe.take(80)} — falling back to Jupiter",
                        traderTag = traderTag,
                    )
                }
            }
            null
        }
    }
}
private fun Double.fmtSol(): String = when {
    !this.isFinite() -> "0.000000"
    kotlin.math.abs(this) >= 1.0 -> "%.4f".format(this)
    kotlin.math.abs(this) >= 0.01 -> "%.5f".format(this)
    else -> "%.6f".format(this)
}

private fun Double.fmtSignedSol(): String = when {
    !this.isFinite() -> "+0.000000"
    kotlin.math.abs(this) >= 1.0 -> "%+.4f".format(this)
    kotlin.math.abs(this) >= 0.01 -> "%+.5f".format(this)
    else -> "%+.6f".format(this)
}

private fun Double.fmtPctPrecise(): String = when {
    !this.isFinite() -> "+0.00%"
    kotlin.math.abs(this) >= 100.0 -> "%+.1f%%".format(this)
    kotlin.math.abs(this) >= 10.0 -> "%+.2f%%".format(this)
    else -> "%+.3f%%".format(this)
}

private fun Double.fmtPct() = "%+.1f%%".format(this)
