package com.lifecyclebot.engine

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState

/**
 * WhaleDetector
 *
 * Detects large individual wallet buys relative to token supply/market cap.
 * A wallet buying >1% of supply in a single tx = strong accumulation signal.
 *
 * Also computes:
 *   • On-chain velocity: unique wallets buying per minute (from Helius stream)
 *   • Buy concentration: are a few wallets driving all volume? (good = distributed)
 *   • Smart money signal: repeated buys from same wallet (conviction)
 *
 * Data sources:
 *   • Helius WebSocket trade events (wallet address per swap)
 *   • Candle buy/sell counts (from Dexscreener)
 *
 * All in-memory — no API calls here, data fed from the existing streams.
 */
object WhaleDetector {

    // A "whale" buy is > this % of recent volume in a single tx
    private const val WHALE_VOL_THRESHOLD_PCT = 15.0

    // Minimum SOL for a trade to be considered "significant"
    private const val MIN_SIGNIFICANT_SOL = 0.5

    data class WhaleSignal(
        val hasWhaleActivity: Boolean,
        val whaleBuys: Int,              // number of large buys detected recently
        val whaleScore: Double,          // 0-100, how bullish is the whale activity
        val velocityScore: Double,       // 0-100, unique buyer rate
        val concentration: Double,       // 0-100, 100=one wallet, 0=fully distributed
        val smartMoneyPresent: Boolean,  // repeated buys from same wallet(s)
        val summary: String,
    )

    // Per-token whale tracking
    private val recentLargeBuys = mutableMapOf<String, MutableList<LargeBuy>>()
    private val walletBuyCount  = mutableMapOf<String, MutableMap<String, Int>>()

    // V5.0.7401 — launch ignition tape. The old recordTrade returned before
    // recording sells and buys <0.5 SOL, so the "pre-parabola" system could
    // not see the actual first-minute order flow. Keep a tiny 90-second tape
    // of every normalized PumpPortal/Helius trade.
    data class LaunchTrade(
        val ts: Long,
        val wallet: String,
        val sol: Double,
        val isBuy: Boolean,
    )
    data class LaunchFlow(
        val buyTx60s: Int,
        val sellTx60s: Int,
        val buySol60s: Double,
        val sellSol60s: Double,
        val distinctBuyers60s: Int,
        val devBuyTx60s: Int,
        val devSellTx60s: Int,
        val buyTx15s: Int,
        val buyTxPrev15s: Int,
        val accelerationRising: Boolean,
        val buySharePct: Double,
        // V5.0.7450 — first-minute wallet-flow structure. These are
        // coordination metrics, not same-slot/Jito bundle claims.
        val largestBuyerSharePct60s: Double = 0.0,
        val top3BuyerSharePct60s: Double = 0.0,
        val repeatBuyerWallets60s: Int = 0,
        // A zero count is observed only when this view contains an actual print.
        // Legacy/caller-constructed views without provenance remain unknown.
        private val observedAtMs9047: Long = 0L,
    ) {
        /** At least one actual print in this window, not a claim of continuous feed coverage. */
        fun countsObserved9047(nowMs: Long): Boolean = observedAtMs9047 > 0L &&
            nowMs - observedAtMs9047 in 0L..60_000L && buyTx60s + sellTx60s > 0
    }
    private val launchTrades7401 = java.util.concurrent.ConcurrentHashMap<String, java.util.ArrayDeque<LaunchTrade>>()

    /** V5.0.9698 — one mint's launch prints and the sequence of its newest accepted one (guarded by the queue's monitor). */
    private class LaunchTape9698 : java.util.ArrayDeque<LaunchTrade>() { var revision = 0L }
    private val launchSequence9698 = java.util.concurrent.atomic.AtomicLong()
    private fun bumpLaunch9698(q: java.util.ArrayDeque<LaunchTrade>) {
        (q as? LaunchTape9698)?.revision = launchSequence9698.incrementAndGet()
    }

    /** V5.0.9698 — changes on every print [launchFlow7401] can read, so a feature frame built before it is never served after it. */
    internal fun launchRevision9698(mint: String): Long {
        val q = launchTrades7401[mint] ?: return 0L
        return synchronized(q) { (q as? LaunchTape9698)?.revision ?: q.size.toLong() }
    }

    data class LargeBuy(
        val ts: Long,
        val walletAddress: String,
        val solAmount: Double,
        val pctOfVolume: Double,
    )

    /**
     * V5.0.8190 — a launch-tape trade for a mint the meme map does not hold YET (PumpPortal streams a fresh launch from
     * its create frame; the token is admitted to the map seconds to minutes later). DataOrchestrator.handlePumpTrade
     * returned before recording it, so the launch window's first-minute buyers were lost and the sniper read BIRTH /
     * NO_EARLY_INTEREST on an empty tape. Only the 90 s launch-flow queue is fed (no whale books); bounded by
     * [PRE_ADMISSION_MINTS_8190] mints, stale queues pruned first.
     */
    fun recordLaunchOnly8190(mint: String, wallet: String, solAmount: Double, isBuy: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || !solAmount.isFinite() || solAmount <= 0.0) return
        if (!launchTrades7401.containsKey(mint) && launchTrades7401.size >= PRE_ADMISSION_MINTS_8190) {
            try {
                launchTrades7401.entries.removeIf { e -> synchronized(e.value) { (e.value.peekLast()?.ts ?: 0L) < nowMs - 90_000L } }
            } catch (_: Throwable) {}
            if (launchTrades7401.size >= PRE_ADMISSION_MINTS_8190) return
        }
        val q = launchTrades7401.getOrPut(mint) { LaunchTape9698() }
        synchronized(q) {
            q.addLast(LaunchTrade(nowMs, wallet, solAmount, isBuy)); bumpLaunch9698(q)
            while (q.isNotEmpty() && nowMs - q.first().ts > 90_000L) q.removeFirst()
            while (q.size > 512) q.removeFirst()
        }
    }

    const val PRE_ADMISSION_MINTS_8190 = 4_096

    /**
     * Record a trade event from Helius/Pump.fun WebSocket.
     * Called by DataOrchestrator on every swap event.
     */
    fun recordTrade(mint: String, wallet: String, solAmount: Double, isBuy: Boolean) {
        val now = System.currentTimeMillis()
        if (mint.isNotBlank() && solAmount.isFinite() && solAmount > 0.0) {
            // V5.0.8289 — clearToken is never called: without this every mint ever traded kept its last 90 s queue.
            if (!launchTrades7401.containsKey(mint) && launchTrades7401.size >= LAUNCH_TAPE_CAP_8289) boundLaunchTapes8289(now, LAUNCH_TAPE_CAP_8289)
            val q = launchTrades7401.getOrPut(mint) { LaunchTape9698() }
            synchronized(q) {
                q.addLast(LaunchTrade(now, wallet, solAmount, isBuy)); bumpLaunch9698(q)
                while (q.isNotEmpty() && now - q.first().ts > 90_000L) q.removeFirst()
                while (q.size > 512) q.removeFirst()
            }
        }
        if (!isBuy || solAmount < MIN_SIGNIFICANT_SOL) return

        // Track wallet buy frequency
        if (!walletBuyCount.containsKey(mint) && walletBuyCount.size >= WHALE_BOOK_MINTS_8289) pruneWhaleBooks8289(now)  // V5.0.8289
        val walletMap = walletBuyCount.getOrPut(mint) { mutableMapOf() }
        walletMap[wallet] = (walletMap[wallet] ?: 0) + 1

        // Record as large buy if significant
        val buys = recentLargeBuys.getOrPut(mint) { mutableListOf() }
        buys.add(LargeBuy(now, wallet, solAmount, 0.0))  // pct calculated in evaluate

        // Trim to last 30 min
        buys.removeIf { now - it.ts > 30 * 60_000L }

        // Trim wallet map to wallets seen in last 30 min
        val cutoff = now - 30 * 60_000L
        walletMap.entries.removeIf { _ -> false }  // keep for session
    }

    /**
     * Evaluate whale activity for a token.
     */
    fun evaluate(mint: String, ts: TokenState): WhaleSignal {
        val now      = System.currentTimeMillis()
        val hist     = ts.history.toList()
        val buys     = recentLargeBuys[mint] ?: emptyList()
        val wallets  = walletBuyCount[mint]  ?: emptyMap()

        if (hist.isEmpty()) {
            return WhaleSignal(false, 0, 0.0, 0.0, 50.0, false, "No data")
        }

        // ── Velocity: unique buyers per minute ───────────────────
        // IMPORTANT: buysH1 is HOURLY buy count, not per-candle!
        // We need to normalize this properly to get buys/min.
        //
        // BUG FIX: Previously divided total buysH1 by candle timespan, which
        // caused massive overestimation (100 buys/hr ÷ 5 min = 20 buys/min, WRONG!)
        // 
        // CORRECT: buysH1 is already per-hour, so:
        //   buysPerMin = latest buysH1 / 60
        val recentCandles   = hist.takeLast(5)
        val latestBuysH1    = recentCandles.lastOrNull()?.buysH1 ?: 0
        val buysPerMin      = latestBuysH1 / 60.0  // Convert hourly to per-minute

        // Velocity score: 5+ unique buys/min = very active
        val velocityScore = (buysPerMin / 5.0 * 100.0).coerceIn(0.0, 100.0)

        // ── Whale activity ────────────────────────────────────────
        val recentLarge = buys.filter { now - it.ts < 10 * 60_000L }  // last 10 min
        val recentVol   = hist.takeLast(8).sumOf { it.vol }.coerceAtLeast(1.0)

        // Recalculate pct of volume for each buy
        val largePct = recentLarge.filter { it.solAmount / recentVol * 100 > WHALE_VOL_THRESHOLD_PCT }

        val whaleScore = when {
            largePct.size >= 3 -> 90.0
            largePct.size == 2 -> 70.0
            largePct.size == 1 -> 50.0
            recentLarge.isNotEmpty() -> 30.0
            else -> 0.0
        }

        // ── Smart money: same wallet buying multiple times ────────
        val repeatedBuyers = wallets.values.count { it >= 2 }
        val smartMoney     = repeatedBuyers >= 1 && recentLarge.isNotEmpty()

        // ── Concentration ─────────────────────────────────────────
        val uniqueBuyers   = wallets.size
        val concentration  = if (uniqueBuyers == 0) 50.0
                            else (1.0 / uniqueBuyers * 100.0).coerceIn(0.0, 100.0)

        val hasWhale = largePct.isNotEmpty() || smartMoney

        val summary = buildString {
            if (hasWhale) append("🐋 ${largePct.size} large buys  ")
            if (smartMoney) append("🧠 Smart money  ")
            append("${buysPerMin.toInt()} buys/min")
        }

        return WhaleSignal(
            hasWhaleActivity = hasWhale,
            whaleBuys        = largePct.size,
            whaleScore       = whaleScore,
            velocityScore    = velocityScore,
            concentration    = concentration,
            smartMoneyPresent = smartMoney,
            summary          = summary,
        )
    }

    /** V5.0.7773 — pure: the tape's buy share once it has 3+ trades in 60 s, else null (no reading). */
    fun tapeBuyPressure7773(buyTx60s: Int, sellTx60s: Int, buySharePct: Double): Double? =
        if (buyTx60s + sellTx60s >= 3 && buySharePct.isFinite()) buySharePct.coerceIn(0.0, 100.0) else null

    fun launchFlow7401(mint: String, devWallet: String? = null, nowMs: Long = System.currentTimeMillis()): LaunchFlow {
        val q = launchTrades7401[mint]
        val rows = if (q == null) emptyList() else synchronized(q) {
            while (q.isNotEmpty() && nowMs - q.first().ts > 90_000L) q.removeFirst()
            q.toList()
        }
        val dev = (devWallet ?: try { OperatorRegistry.getDevWallet(mint) } catch (_: Throwable) { null })
            ?.takeIf { it.isNotBlank() }
        return launchFlowRows9510(rows, dev, nowMs)
    }

    private class WalletFlow9510 {
        var sol = 0.0
        var buys = 0
    }

    /**
     * V5.0.9510 — native setup/forecast readers ask this flow repeatedly. Keep the
     * same detached tape and decision clock without rebuilding time windows, buy
     * and sell lists, per-wallet lists, distinct sets and a sorted wallet list.
     * Every sum keeps its original encounter order. No result is cached across
     * calls: a new print, repaired creator or expired window is read immediately.
     */
    internal fun launchFlowRows9510(rows: List<LaunchTrade>, dev: String?, nowMs: Long): LaunchFlow {
        var buyTx60 = 0
        var sellTx60 = 0
        var buySol = 0.0
        var sellSol = 0.0
        var buyTx15 = 0
        var buyTxPrev15 = 0
        var devBuys = 0
        var devSells = 0
        var observedAt = 0L
        var crowdBuySol7867 = 0.0
        var walletBuySol7450: HashMap<String, WalletFlow9510>? = null
        // V5.0.7867 — buyer concentration is measured over buyers OTHER than the
        // creator. On a pump.fun launch the creator's own seed buy is most of the
        // first minute's volume, so counting it labelled ordinary launches
        // "ONE_WALLET_PUMP" (5.0.7866: every measured fresh-launch cell was
        // CONC_ONE, including the best one, PRE_IGNITION|FLOW_OK n=17 tp=53%
        // ev15=+17.5%, and 37 live refusals). The creator's risk is a dev SELL,
        // read separately (devSellTx60s). Field Manual L201: verify the
        // market structure — here, who besides the creator is buying.
        for (row in rows) {
            val age = nowMs - row.ts
            if (row.ts <= 0L || age !in 0L..60_000L) continue
            if (row.ts > observedAt) observedAt = row.ts
            if (row.isBuy) {
                buyTx60++
                buySol += row.sol
                if (age <= 15_000L) buyTx15++
                else if (age <= 30_000L) buyTxPrev15++
                if (dev != null && row.wallet == dev) devBuys++
                if (row.wallet.isNotBlank() && row.wallet != dev) {
                    crowdBuySol7867 += row.sol
                    val wallets = walletBuySol7450 ?: HashMap<String, WalletFlow9510>().also { walletBuySol7450 = it }
                    val wallet = wallets.getOrPut(row.wallet) { WalletFlow9510() }
                    wallet.sol += row.sol
                    wallet.buys++
                }
            } else {
                sellTx60++
                sellSol += row.sol
                if (dev != null && row.wallet == dev) devSells++
            }
        }
        var first = 0.0
        var second = 0.0
        var third = 0.0
        var ranked = 0
        var repeatBuyerWallets7450 = 0
        walletBuySol7450?.values?.forEach { wallet ->
            val value = wallet.sol
            // Double's total ordering is the same as sortedDescending, including
            // signed zero and overflow; the final top-three sum has the same order.
            if (ranked == 0 || value.compareTo(first) > 0) {
                third = second; second = first; first = value
            } else if (ranked == 1 || value.compareTo(second) > 0) {
                third = second; second = value
            } else if (ranked == 2 || value.compareTo(third) > 0) third = value
            ranked++
            if (wallet.buys >= 2) repeatBuyerWallets7450++
        }
        var top3 = 0.0
        if (ranked > 0) top3 += first
        if (ranked > 1) top3 += second
        if (ranked > 2) top3 += third
        val largestBuyerShare7450 = if (crowdBuySol7867 > 0.0)
            (first / crowdBuySol7867 * 100.0).coerceIn(0.0, 100.0)
        else 0.0
        val top3BuyerShare7450 = if (crowdBuySol7867 > 0.0)
            (top3 / crowdBuySol7867 * 100.0).coerceIn(0.0, 100.0)
        else 0.0
        val totalSol = buySol + sellSol
        return LaunchFlow(
            buyTx60s = buyTx60,
            sellTx60s = sellTx60,
            buySol60s = buySol,
            sellSol60s = sellSol,
            distinctBuyers60s = walletBuySol7450?.size ?: 0,
            devBuyTx60s = devBuys,
            devSellTx60s = devSells,
            buyTx15s = buyTx15,
            buyTxPrev15s = buyTxPrev15,
            accelerationRising = buyTx15 >= 3 && buyTx15 > buyTxPrev15,
            buySharePct = if (totalSol > 0.0) buySol / totalSol * 100.0 else 50.0,
            largestBuyerSharePct60s = largestBuyerShare7450,
            top3BuyerSharePct60s = top3BuyerShare7450,
            repeatBuyerWallets60s = repeatBuyerWallets7450,
            observedAtMs9047 = observedAt,
        )
    }

    // ── V5.0.8289 — bounds, memory census and pressure trim (MemoryGuard7977 registry) ──
    const val LAUNCH_TAPE_CAP_8289 = 8_192
    const val WHALE_BOOK_MINTS_8289 = 2_000
    /** One retained [LaunchTrade] (row + its parsed wallet string + deque slot). */
    const val LAUNCH_TRADE_BYTES_8289 = 136L

    /**
     * Launch queues past the 90 s window are unreadable (launchFlow7401 drops those rows first): they go; if the map is
     * still over [cap], the queues whose newest trade is oldest go down to 90% of it. Returns queues removed.
     */
    fun boundLaunchTapes8289(nowMs: Long, cap: Int): Int {
        val before = launchTrades7401.size
        try { launchTrades7401.entries.removeIf { e -> synchronized(e.value) { (e.value.peekLast()?.ts ?: 0L) < nowMs - 90_000L } } } catch (_: Throwable) {}
        if (launchTrades7401.size >= cap) {
            val rows = launchTrades7401.entries.map { e -> e.key to synchronized(e.value) { e.value.peekLast()?.ts ?: 0L } }
            for ((m, _) in rows.sortedBy { it.second }.take((launchTrades7401.size - cap * 9 / 10).coerceAtLeast(0))) launchTrades7401.remove(m)
        }
        return (before - launchTrades7401.size).coerceAtLeast(0)
    }

    /** Writer path only (the whale books are plain maps): mints with no significant buy in 30 min leave both books. */
    private fun pruneWhaleBooks8289(nowMs: Long) {
        try {
            val cutoff = nowMs - 30L * 60_000L
            val idle = recentLargeBuys.entries.filter { e -> e.value.none { it.ts >= cutoff } }.map { it.key }.toHashSet()
            val drop = walletBuyCount.keys.filter { it in idle || !recentLargeBuys.containsKey(it) }
            for (m in drop) { walletBuyCount.remove(m); recentLargeBuys.remove(m) }
            for (m in idle) recentLargeBuys.remove(m)
            // A burst of fresh mints: the ones whose newest significant buy is oldest go, down to 90% of the cap.
            if (walletBuyCount.size >= WHALE_BOOK_MINTS_8289) {
                val newest = walletBuyCount.keys.map { m -> m to (recentLargeBuys[m]?.maxOfOrNull { it.ts } ?: 0L) }
                for ((m, _) in newest.sortedBy { it.second }.take(walletBuyCount.size - WHALE_BOOK_MINTS_8289 * 9 / 10)) {
                    walletBuyCount.remove(m); recentLargeBuys.remove(m)
                }
            }
        } catch (_: Throwable) {}
    }

    internal fun whaleBookMints8289(): Int = walletBuyCount.size

    fun launchTapeMints8289(): Int = launchTrades7401.size
    fun estBytes8289(): Long {
        var rows = 0L
        for (q in launchTrades7401.values) rows += synchronized(q) { q.size }
        return rows * LAUNCH_TRADE_BYTES_8289 + launchTrades7401.size * 96L
    }

    fun clearToken(mint: String) {
        recentLargeBuys.remove(mint)
        walletBuyCount.remove(mint)
        launchTrades7401.remove(mint)
    }
}
