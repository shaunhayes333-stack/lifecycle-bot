package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9938 §R508_ONE_WALLET_THAT_CAN_DRAIN_THE_POOL_IS_THE_HOLDS_LIMIT — mimbo (pAbky8RW…pump, chain tape 30 Dec): after a
 * broad climb to about 10.6x, one sale of about 90 SOL into its 103.6 SOL PumpSwap pool (slots 487910425-487910438, 19 min
 * after launch) took the price down 97 % in about 3 s. Two early wallets held most of the supply bought on its curve: HXos9G
 * (388 M tokens for 59 SOL at +31 s) and 8oi3cD (373 M for 15.98 SOL at its first trade), and neither had sold. No trail
 * survives such a sale: the price is gone in one transaction.
 *
 * So, for every live meme position the per-coin exit holds (CoinExit9452), each wallet's net token bag in the coin is kept
 * from the coin's own signed trades: its stored trades before the buy (CoinTrades9914, read off the trading thread once) and
 * every witnessed trade after (the print fan-out, TradeTape8100). What a bag could take is its constant-product sale into the
 * coin's present venue: its curve's real SOL or its pool's SOL. The largest such share is the coin's drain share ([share9938]).
 *  - The early lock (R504) banks at least that share of the position, so the part held through the coin's rise is what no one
 *    wallet can take from it ([CoinExit9452]).
 *  - A sale from a wallet whose bag could take half the venue's SOL or more (a 75 % price fall in one transaction) sells the
 *    share of the position its sale signals at once (V5.0.9939, [exitShare9939], [pending9939]); so does a liquidity pull.
 * Pure where it can be; per coin only. A wallet's bag is its own buys less its own sells; a transfer out is not seen.
 */
object DrainGuard9938 {
    /** A bag that could take this share of the venue's SOL is a drain: its sale alone is a 75 % fall. */
    internal const val DRAIN_SHARE_9938 = 0.5
    private const val MAX_WALLETS_9938 = 4_000
    private const val MAX_COINS_9938 = 64
    private const val IDLE_MS_9938 = 10L * 60_000L
    /** The trade store is written in batches: the seed waits this long after the watch begins. */
    private const val SEED_DELAY_MS_9938 = 5_000L
    private const val VENUE_MAX_AGE_MS_9938 = 60_000L

    private class Coin9938(val startMs: Long, val entryMs: Long) {
        val bags = HashMap<String, Double>()
        @Volatile var seeded = false
        @Volatile var lastWatchMs = startMs
        // V5.0.9939 — the exit a gun's sale or a liquidity pull signals, until CoinExit9452 has sent it
        @Volatile var pending: Pair<String, Double>? = null
        val firstBag = HashMap<String, Double>()   // a gun's bag before its first sale
        val soldCum = HashMap<String, Double>()    // what it has sold since
        var venueId = ""; var venueK = Double.NaN; var venueAt = 0L
    }
    private val coins = ConcurrentHashMap<String, Coin9938>()
    private val seeder = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "aate-drain-9938").apply { isDaemon = true } }
    private val alarms = AtomicLong(); private val seeds = AtomicLong(); private val prints = AtomicLong()

    // ── pure ──

    /** Pure: the SOL a sale of [bag] tokens takes from a constant-product venue of [vSol] SOL and [vTok] tokens. */
    private fun saleOut9938(bag: Double, vSol: Double, vTok: Double): Double =
        if (!(bag > 0.0) || !(vSol > 0.0) || !(vTok > 0.0)) 0.0 else vSol * bag / (vTok + bag)

    /** Pure: the share of [drainableSol] (a curve's real SOL, a pool's SOL) that [bag] could take; capped at 1. */
    fun share9938(bag: Double, vSol: Double, vTok: Double, drainableSol: Double): Double =
        if (!(drainableSol > 0.0)) 0.0 else (saleOut9938(bag, vSol, vTok) / drainableSol).coerceIn(0.0, 1.0)

    /** Pure: the largest share any one wallet's bag in [bags] could take. */
    fun largest9938(bags: Collection<Double>, vSol: Double, vTok: Double, drainableSol: Double): Double {
        var best = 0.0
        for (b in bags) { val s = share9938(b, vSol, vTok, drainableSol); if (s > best) best = s }
        return best
    }

    /** Pure: a bag after one trade of [tokens] (buy adds, sell takes away, never under zero). */
    fun after9938(bag: Double, tokens: Double, isBuy: Boolean): Double =
        if (!tokens.isFinite() || tokens <= 0.0) bag else if (isBuy) bag + tokens else (bag - tokens).coerceAtLeast(0.0)

    // ── the coin's venue ──

    private class Venue9938(val vSol: Double, val vTok: Double, val drainable: Double)

    private fun venue9938(mint: String, nowMs: Long): Venue9938? {
        val curve = try { CurveReserves7951.activeExitObservation(mint, nowMs, VENUE_MAX_AGE_MS_9938) } catch (_: Throwable) { null }
        if (curve != null) return Venue9938(curve.virtualSol, curve.virtualTokens, curve.realSol)
        val pool = try { OnChainDepth8038.freshRead8198(mint, VENUE_MAX_AGE_MS_9938, nowMs) } catch (_: Throwable) { null } ?: return null
        return Venue9938(pool.quoteSol, pool.baseTokens, pool.quoteSol)
    }

    // ── live ──

    /** CoinExit9452, each mark of a held live meme position: keep [mint]'s wallets (the first call reads its stored trades). */
    fun watch9938(mint: String, entryMs: Long, nowMs: Long) {
        if (mint.isBlank()) return
        val c = coins[mint]
        if (c != null && c.entryMs == entryMs) { c.lastWatchMs = nowMs; return }
        if (c != null) coins.remove(mint, c)   // a new position of the coin starts its own watch
        if (coins.size >= MAX_COINS_9938) coins.entries.removeIf { nowMs - it.value.lastWatchMs > IDLE_MS_9938 }
        if (coins.size >= MAX_COINS_9938) return
        val fresh = Coin9938(nowMs, entryMs)
        if (coins.putIfAbsent(mint, fresh) != null) return
        try { seeder.schedule(Runnable { seed9938(mint, fresh) }, SEED_DELAY_MS_9938, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: Throwable) {}
    }

    private fun seed9938(mint: String, c: Coin9938) {
        val rows = CoinTrades9914.Rows9914(CoinTrades9914.MAX_ROWS_9914)
        val n = CoinTrades9914.read9914(mint, 0L, rows)
        synchronized(c) {
            for (i in 0 until maxOf(n, 0)) {
                if (rows.t[i] >= c.startMs) continue   // the live fan-out counts these
                val w = rows.wallet[i] ?: continue
                val p = rows.p[i]; val sol = rows.sol[i]
                if (!(p > 0.0) || !sol.isFinite() || sol <= 0.0) continue
                if (c.bags.size >= MAX_WALLETS_9938 && !c.bags.containsKey(w)) continue
                c.bags[w] = after9938(c.bags[w] ?: 0.0, sol / p, rows.buy[i])
            }
            c.seeded = true
        }
        seeds.incrementAndGet()
    }

    /** TradeTape8100's fan-out, every witnessed signed trade: a held coin's wallet bag, and the drain alarm on a gun's first sale. */
    fun onPrint9938(mint: String, eventMs: Long, isBuy: Boolean, tokenQty: Double, wallet: String) {
        val c = coins[mint] ?: return
        if (wallet.isBlank() || eventMs < c.startMs || !tokenQty.isFinite() || tokenQty <= 0.0) return
        prints.incrementAndGet()
        synchronized(c) {
            val before = c.bags[wallet] ?: 0.0
            if (!isBuy && before > 0.0) {
                val v = venue9938(mint, System.currentTimeMillis())
                val first = c.firstBag[wallet]
                val s = if (v == null) 0.0 else share9938(first ?: before, v.vSol, v.vTok, v.drainable)
                // V5.0.9939 — the exit follows what the sale signals: the share of its bag sold (all its sales since the first),
                // and the share of the venue's SOL this sale took
                if (s >= DRAIN_SHARE_9938 || first != null) {
                    val bag0 = first ?: before
                    if (first == null && c.firstBag.size < MAX_WALLETS_9938) c.firstBag[wallet] = before
                    val cum = (c.soldCum[wallet] ?: 0.0) + tokenQty
                    c.soldCum[wallet] = cum
                    val taken = if (v == null || !(v.drainable > 0.0)) 0.0 else saleOut9938(tokenQty, v.vSol, v.vTok) / v.drainable
                    val f = exitShare9939(tokenQty / bag0, cum / bag0, taken)
                    signal9939(c, "${wallet.take(6)}_SOLD${(cum / bag0 * 100).toInt()}PCT_OF_BAG", f)
                    alarms.incrementAndGet()
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DRAIN_WALLET_SOLD_9938") } catch (_: Throwable) {}
                }
            }
            if (c.bags.size < MAX_WALLETS_9938 || c.bags.containsKey(wallet)) c.bags[wallet] = after9938(before, tokenQty, isBuy)
        }
    }

    // ── V5.0.9939 §THE_EXIT_FOLLOWS_WHAT_THE_SALE_SIGNALS (R509, amends R508) — a whale's first trim of a few percent sells a part,
    //    a large or repeated dump, or a sale that takes a quarter of the venue's SOL, sells everything; and a liquidity pull is
    //    the same signal. mimbo: its pool's product of SOL and tokens fell by half in the drain transaction (103.6 SOL x 145.9 M
    //    to 13.5 SOL x 574.6 M), which no sale or buy can do (fees only raise it): liquidity left the pool. ──
    internal const val FULL_BAG_SOLD_9939 = 0.5
    internal const val FULL_POOL_TAKEN_9939 = 0.25
    internal const val LP_MIN_9939 = 0.02
    private const val SLICE_MIN_9939 = 0.1

    /** Pure: the share of the position to sell when a gun sells [soldOfBag] of its bag ([cumSoldOfBag] in all) and its sale took
     *  [poolTaken] of the venue's SOL: everything past half its bag or a quarter of the pool, else twice what it sold. */
    fun exitShare9939(soldOfBag: Double, cumSoldOfBag: Double, poolTaken: Double): Double =
        if (cumSoldOfBag >= FULL_BAG_SOLD_9939 || poolTaken >= FULL_POOL_TAKEN_9939) 1.0
        else (2.0 * soldOfBag).coerceIn(SLICE_MIN_9939, 1.0)

    /** Pure: the share of a constant-product venue's liquidity removed between two reads ([k0], [k1] = SOL x tokens); 0 if none. */
    fun lpRemoved9939(k0: Double, k1: Double): Double =
        if (!(k0 > 0.0) || !(k1 > 0.0) || k1 >= k0) 0.0 else 1.0 - kotlin.math.sqrt(k1 / k0)

    /** Pure: the share of the position to sell when [removed] of the venue's liquidity left it (0 under [LP_MIN_9939]). */
    fun lpExitShare9939(removed: Double): Double =
        if (!(removed >= LP_MIN_9939)) 0.0 else if (removed >= FULL_POOL_TAKEN_9939) 1.0 else (2.0 * removed).coerceIn(SLICE_MIN_9939, 1.0)

    private fun signal9939(c: Coin9938, why: String, frac: Double) {
        val prior = c.pending
        c.pending = if (prior == null || frac >= prior.second) why to frac else prior
    }

    /** CoinExit9452, each mark: a liquidity pull on the coin's venue since the last read (its product of SOL and tokens fell). */
    fun check9939(mint: String, entryMs: Long, nowMs: Long) {
        val c = coins[mint]?.takeIf { it.entryMs == entryMs } ?: return
        val curve = try { CurveReserves7951.activeExitObservation(mint, nowMs, VENUE_MAX_AGE_MS_9938) } catch (_: Throwable) { null }
        val pool = if (curve != null) null else try { OnChainDepth8038.freshRead8198(mint, VENUE_MAX_AGE_MS_9938, nowMs) } catch (_: Throwable) { null }
        val id = if (curve != null) "curve" else pool?.pool ?: return
        val k = if (curve != null) curve.virtualSol * curve.virtualTokens else pool!!.quoteSol * pool.baseTokens
        val at = curve?.observedAtMs ?: pool!!.atMs
        synchronized(c) {
            if (id == c.venueId && at > c.venueAt) {
                val f = lpExitShare9939(lpRemoved9939(c.venueK, k))
                if (f > 0.0) {
                    signal9939(c, "LP_PULL_${(lpRemoved9939(c.venueK, k) * 100).toInt()}PCT", f)
                    lpPulls.incrementAndGet()
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DRAIN_LP_PULL_9939") } catch (_: Throwable) {}
                }
            }
            if (id != c.venueId || at > c.venueAt) { c.venueId = id; c.venueK = k; c.venueAt = at }
        }
    }
    private val lpPulls = AtomicLong()

    /** The exit a drain signalled for this position (reason tail, share of the holding), until [sent9939]. */
    fun pending9939(mint: String, entryMs: Long): Pair<String, Double>? = coins[mint]?.takeIf { it.entryMs == entryMs }?.pending

    /** CoinExit9452 sent [p]: it is done (a newer, larger signal stands). */
    fun sent9939(mint: String, entryMs: Long, p: Pair<String, Double>) {
        val c = coins[mint]?.takeIf { it.entryMs == entryMs } ?: return
        synchronized(c) { if (c.pending === p) c.pending = null }
    }

    /** [mint]'s drain share now (0 until its stored trades are read or with no venue read). */
    fun share9938(mint: String, nowMs: Long): Double {
        val c = coins[mint] ?: return 0.0
        if (!c.seeded) return 0.0
        val v = venue9938(mint, nowMs) ?: return 0.0
        return synchronized(c) { largest9938(c.bags.values, v.vSol, v.vTok, v.drainable) }
    }

    fun line9938(): String = "drainGuard9938{coins=${coins.size} seeded=${seeds.get()} prints=${prints.get()} alarms=${alarms.get()} lpPulls9939=${lpPulls.get()} drainShare=${DRAIN_SHARE_9938}}"
}
