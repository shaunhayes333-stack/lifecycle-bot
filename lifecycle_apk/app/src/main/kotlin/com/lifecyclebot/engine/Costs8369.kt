package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8369 — WHAT A 0.029 SOL ROUND TRIP REALLY PAYS, AND THE THREE LEAKS THIS BUILD CLOSES.
 *
 * 5.0.8363 live (0.136 SOL wallet, 0.029 SOL ticket): measured round trip MOONSHOT 8.62 % (n7), SHITCOIN 7.24 % (n2)
 * against a 7.51 % model. Three of the components were leaks:
 *
 *  1. RENT. Every buy opens an associated token account (0.00203928 SOL = 7.0 % of a 0.029 ticket). The reclaimer
 *     (RentReclaimer7927) only ran on ExitRegret7752.tick, behind the learning ticks, and never ran (lastRunAgoSec=-1);
 *     the after-exit close was never queued because LivePositionCloseAuthority.finalizeClosed returned early on a close
 *     the ledger already held (afterExit8151=0 queued8151=0). The model still printed rent=0.00 %.
 *     Now: an always-on clock (BotService.reconcileWalletOffLoop8094, every live loop), a boot sweep, the after-exit
 *     close on every full exit, rentLocked8369 on the status line, and the model charges the rent that is not coming
 *     back ([rentLossRate8369]).
 *  2. ROUTE. Un-graduated pump.fun curve coins were bought through PumpPortal (0.5 %/side local-trade fee, landed 3 of
 *     17) although Jupiter may route the pump.fun curve; its quoted fee must be measured and landed 18 of 18. A curve buy now goes Jupiter
 *     first whenever Jupiter quotes the mint ([jupiterFirstForBuy8369]); PumpPortal only when it has no route. The
 *     model's route fee follows the route actually chosen ([modelRouteFeePctPerSide8369]).
 *  3. FIXED LEG. Every entry paid the URGENT Sender tip (200,000 lamports) plus the High CU price — about 0.8 % of a
 *     0.029 ticket per buy (PumpPortal: 0.0002 SOL priority + 0.0002 SOL tip = 1.4 %). An ordinary (not grabbed) entry
 *     now keeps tip + priority within [ENTRY_FIXED_CAP_SHARE_8369] of the ticket ([entryTipLamports8369]) unless the
 *     landing meter shows capped entries failing; when Sender's own minimum tip does not fit the cap the entry goes by
 *     the standard RPC / Jupiter path (tip 0). Sells (stops, emergencies, every exit) are untouched: they pay to land.
 *
 * The app's trading fee is the owner's and is not touched here. superseded by V5.0.8418 — was "0.5 %/side": the app fee
 * is 0.5 % on the BUY only (CostTrim8151.BUY_APP_FEE_PCT_8418, BuyAppFee8418), none on the sell
 * (CostTrim8151.SELL_APP_FEE_PCT_8418); winning sells pay PerformanceFees8391 on realised net profit.
 */
object Costs8369 {

    /** An ordinary entry's Sender tip + CU priority may take at most this share of the ticket. */
    const val ENTRY_FIXED_CAP_SHARE_8369 = 0.005
    /** Ticket assumed before the first confirmed buy (the route-minimum ticket of the 5.0.8363 report). */
    const val DEFAULT_TICKET_SOL_8369 = 0.029
    /** A Jupiter route probe for a curve buy may take this long; an unanswered probe proves nothing (V5.0.8418: Jupiter stays first). */
    const val JUP_PROBE_BUDGET_MS_8369 = 1_200L
    private const val JUP_QUOTE_OK_TTL_MS_8369 = 60_000L
    private const val JUP_QUOTE_NO_TTL_MS_8369 = 30_000L
    /** Landing judgement for capped entries: resolved rows needed and the land rate below which the cap is lifted. */
    private const val CAP_MIN_RESOLVED_8369 = 3
    private const val CAP_MIN_LAND_PCT_8369 = 50
    private const val CAP_WINDOW_MS_8369 = 120L * 60_000L

    private val capStartMs8369 = System.currentTimeMillis()

    // ── rent ──

    /** Pure: is a reclaim pass due on the always-on tick (live, after the first delay, once per interval)? */
    fun reclaimPassDue8369(nowMs: Long, startedAtMs: Long, lastRunMs: Long, live: Boolean, firstDelayMs: Long, intervalMs: Long): Boolean =
        live && nowMs - startedAtMs >= firstDelayMs && (lastRunMs <= 0L || nowMs - lastRunMs >= intervalMs)

    /** Pure: may a sweep (boot or periodic) close an empty account? Never a protected mint or a known-unclosable account. */
    fun sweepEligible8369(protectedMint: Boolean, unclosable: Boolean): Boolean = !protectedMint && !unclosable

    /**
     * Pure: the share of opened token-account rent that is not coming back. Unclosable (Token-2022 withheld fees) and
     * stuck accounts are lost; a live reclaimer that never completed a listing past its first interval reclaims nothing.
     */
    fun rentLossRate8369(unclosable: Int, closed: Long, stuck: Int, listedOnce: Boolean, overdue: Boolean): Double {
        if (!listedOnce && overdue) return 1.0
        val lost = (unclosable.coerceAtLeast(0) + stuck.coerceAtLeast(0)).toDouble()
        val total = lost + closed.coerceAtLeast(0L).toDouble()
        return if (total <= 0.0) 0.0 else (lost / total).coerceIn(0.0, 1.0)
    }

    // ── route ──

    /**
     * Pure: should a PumpPortal-eligible BUY go to Jupiter first?
     * V5.0.8413 — operator doctrine: Helius/Jupiter FIRST; PumpPortal only when it is the only route. Jupiter routes the
     * pump.fun curve fee-free (landed 18/18) while PumpPortal landed 1/7 on 5.0.8412 (3/17 on 8341). The old rule kept
     * PumpPortal first on an unanswered quote probe (null) and globally whenever Jupiter's recent buys stalled, so a
     * slow probe sent the buy down the route that does not land. Now PumpPortal goes first only when Jupiter answered
     * "no route" for this mint, or when this mint's previous attempt already went Jupiter-first ([recentlyTried]: the
     * retry is the remaining route, so a Jupiter miss can never choke the buy). [jupiterLandFailing] is reported only.
     */
    // superseded by V5.0.8418 — a retry after a Jupiter-first attempt ([recentlyTried]) went PumpPortal even when Jupiter
    // quoted the mint (5.0.8416: BUY|PUMPPORTAL landed 1/7 vs Jupiter 22/23). PumpPortal is now first ONLY when the bounded
    // Jupiter quote probe answered "no route" for this mint (jupiterQuotes == false); [recentlyTried] and
    // [jupiterLandFailing] are reported only. A Jupiter miss on a quoted mint retries Jupiter; the probe cache (30 s on a
    // no-route answer) sends the next attempt PumpPortal when Jupiter really has no route, so the buy is never choked.
    // superseded by V5.0.8418 (review 3f98a0875) — [jupiterLandFailing] binds again, symmetric with the 8413 PumpPortal
    // route-away: when Jupiter's own recent BUYs are measured failing to land (>= 3 resolved, < 50 % landed) AND PumpPortal's
    // recent buys are measured landing ([pumpLandsOk]), the buy goes PumpPortal first instead of paying a failed Jupiter leg
    // first. With PumpPortal unmeasured or failing too (5.0.8416: 1/7) Jupiter stays first. [recentlyTried] is reported only.
    @Suppress("UNUSED_PARAMETER")
    fun jupiterFirstForBuy8369(venue: String, jupiterQuotes: Boolean?, recentlyTried: Boolean, jupiterLandFailing: Boolean,
                               pumpLandsOk: Boolean = false, builderDegraded: Boolean = false): Boolean {
        if (venue == "PUMPSWAP" || venue == "RAYDIUM") return true
        if (jupiterQuotes == false) return false
        // V5.0.8476 — owner: Helius Sender first, it is faster and more reliable. A curve coin's buy is built by PumpPortal's
        // local trade API (no Jupiter) and sent through Helius Sender while Jupiter's swap builder is degraded (8089: 5xx) or
        // its recent success rate is poor (8471: jupiter sr=16 %, 4xx 14 / 5xx 18 / net 13 — buys timed out building).
        if (builderDegraded) return false
        // An aggregate landing rate is not proof that this mint has no Jupiter route.
        return true
    }

    /** Pure (V5.0.8476): is Jupiter's swap builder too unreliable to build a curve coin's buy right now? */
    fun jupiterBuilderDegraded8476(swapBuildDegraded: Boolean, successRate: Double, samples: Int): Boolean =
        swapBuildDegraded || (samples >= JUPITER_HEALTH_MIN_SAMPLES_8476 && successRate.isFinite() && successRate < JUPITER_HEALTH_MIN_RATE_8476)
    const val JUPITER_HEALTH_MIN_SAMPLES_8476 = 5
    const val JUPITER_HEALTH_MIN_RATE_8476 = 0.5

    /**
     * V5.0.8418 — pure: does a sell go PumpPortal FIRST? Only for a pump-routed position ([pumpPriority]) when Jupiter has no
     * route for the mint: its endpoint is not admitting it ([jupiterAdmitted] false) or the bounded quote probe answered
     * "no route" ([jupiterQuotes] == false). Otherwise Jupiter first; PumpPortal stays the rescue after a Jupiter miss.
     */
    fun sellPumpFirst8418(pumpPriority: Boolean, jupiterAdmitted: Boolean, jupiterQuotes: Boolean?): Boolean =
        pumpPriority && (!jupiterAdmitted || jupiterQuotes == false)

    private val sellJupiterFirst8418 = AtomicLong(0)
    private val sellPumpFirstN8418 = AtomicLong(0)
    private val sellPumpSent8418 = AtomicLong(0)
    private val sellPumpRescue8418 = AtomicLong(0)

    /** V5.0.8418 — the first route an exit / partial / profit-lock took. */
    fun noteSellFirstRoute8418(pumpFirst: Boolean) {
        if (pumpFirst) sellPumpFirstN8418.incrementAndGet() else sellJupiterFirst8418.incrementAndGet()
    }

    /** Pure (V5.0.8418): is a PumpPortal sell [labelTag] the rescue after another route missed? */
    fun pumpSellIsRescue8418(labelTag: String): Boolean = labelTag.uppercase().contains("RESCUE")

    /** V5.0.8418 — the route counters: buys (every eligible choice) and sells (first route, PumpPortal sends, of which rescues). */
    fun routeLine8418(): String =
        "buyRoute8418{jupiter=${jupiterChosen8369.get()},pumpportal=${pumpChosen8369.get()}} " +
            "sellRoute8418{jupiterFirst=${sellJupiterFirst8418.get()},pumpFirst=${sellPumpFirstN8418.get()},pumpSent=${sellPumpSent8418.get()},pumpRescue=${sellPumpRescue8418.get()}}"

    /** V5.0.8418 — a PumpPortal sell passed its admission and is being built (first route or rescue). */
    fun notePumpSell8418(labelTag: String) {
        sellPumpSent8418.incrementAndGet()
        if (pumpSellIsRescue8418(labelTag)) sellPumpRescue8418.incrementAndGet()
    }

    /** Pure: is a cached Jupiter quote answer still usable? */
    fun quoteCacheFresh8369(ok: Boolean, atMs: Long, nowMs: Long): Boolean =
        nowMs - atMs in 0L..(if (ok) JUP_QUOTE_OK_TTL_MS_8369 else JUP_QUOTE_NO_TTL_MS_8369)

    private val quoteSeen8369 = ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private val routeOf8369 = ConcurrentHashMap<String, String>()
    private val jupiterChosen8369 = AtomicLong(0)
    private val pumpChosen8369 = AtomicLong(0)

    fun cachedJupiterQuotes8369(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean? {
        val e = quoteSeen8369[mint] ?: return null
        return if (quoteCacheFresh8369(e.first, e.second, nowMs)) e.first else null
    }

    fun noteJupiterQuote8369(mint: String, ok: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        quoteSeen8369[mint] = ok to nowMs
        if (quoteSeen8369.size > 500) quoteSeen8369.entries.removeIf { nowMs - it.value.second > JUP_QUOTE_OK_TTL_MS_8369 }
    }

    /** The route chosen for a PumpPortal-eligible buy of [mint] ("JUPITER" / "PUMPPORTAL"). */
    fun noteBuyRoute8369(mint: String, route: String) {
        if (mint.isBlank()) return
        if (route == "JUPITER") jupiterChosen8369.incrementAndGet() else pumpChosen8369.incrementAndGet()
        routeOf8369[mint] = route
        if (routeOf8369.size > 500) routeOf8369.clear()
    }

    /** Pure: the share of eligible buys that went Jupiter, or null with fewer than 3 choices. */
    fun jupiterShare8369(jupiter: Long, pump: Long): Double? {
        val n = jupiter + pump
        return if (n < 3L) null else jupiter.toDouble() / n.toDouble()
    }

    /**
     * Pure: the BUY route the model prices for a mint. A non-pump mint and a graduated pool go Jupiter; a curve mint
     * takes the route chosen for it, else Jupiter (V5.0.8413: Jupiter first; PumpPortal only where it was the only route).
     */
    fun plannedBuyRoute8369(pumpMint: Boolean, venue: String, chosen: String?, jupiterShare: Double?, jupiterQuotes: Boolean? = null): String = when {
        !pumpMint -> "JUPITER"
        // V5.0.9206 — a pump coin routed to the local build is priced on it: no route fee (it was priced as PumpPortal's, 0.5 % a side)
        chosen == com.lifecyclebot.network.PumpLocalProof9117.ROUTE_9206 -> com.lifecyclebot.network.PumpLocalProof9117.ROUTE_9206
        venue == "PUMPSWAP" || venue == "RAYDIUM" -> "JUPITER"
        // V5.0.8418 — a curve mint whose cached Jupiter quote says "no route" is bought through PumpPortal, so it is priced so.
        jupiterQuotes == false -> "PUMPPORTAL"
        chosen != null && (chosen == "JUPITER" || chosen == "PUMPPORTAL") -> chosen
        // V5.0.8413 — Jupiter first is the doctrine; PumpPortal is priced only for a mint that was actually routed there.
        else -> "JUPITER"
    }

    /** Pure: the SELL route a mint's exit takes first (SellRouteEndpoint8144.routeOrder8144; a non-pump mint: Jupiter). */
    fun plannedSellRoute8369(pumpMint: Boolean, venue: String, jupiterOk: Boolean = true): String = when {
        !pumpMint -> "JUPITER"
        venue == "RAYDIUM" -> "RAYDIUM"
        venue == "AGGREGATOR_ONLY" -> "JUPITER"
        jupiterOk -> "JUPITER"   // V5.0.8390 — a curve / PumpSwap exit sells through Jupiter first (Executor.shouldTryPumpDirectFirst6099)
        else -> "PUMPPORTAL"
    }

    internal data class QuoteFee8391(val pct: Double, val atMs: Long)
    private val jupiterFees8391 = ConcurrentHashMap<String, QuoteFee8391>()
    private const val SOL8391 = "So11111111111111111111111111111111111111112"

    internal fun quotedFeePct8391(json: org.json.JSONObject, v2: Boolean): Double? {
        val bps = if (v2) json.optDouble("feeBps", Double.NaN)
            else if (json.has("platformFee") && json.isNull("platformFee")) 0.0
            else json.optJSONObject("platformFee")?.optDouble("feeBps", Double.NaN) ?: Double.NaN
        return bps.takeIf { it.isFinite() && it in 0.0..10000.0 }?.div(100.0)
    }

    /** Quotes already include these fees in outAmount. Cache for independent mid-price modelling only; never subtract again. */
    fun noteJupiterQuote8391(input: String, output: String, json: org.json.JSONObject, v2: Boolean, now: Long = System.currentTimeMillis()) {
        try { RealisedSlip8418.noteQuote8418(input, output, json, now) } catch (_: Throwable) {}   // V5.0.8418 — fill vs quote
        val key0 = when { input == SOL8391 && output != SOL8391 -> "$output|BUY"
            output == SOL8391 && input != SOL8391 -> "$input|SELL"; else -> return }
        // V5.0.8418 — Metis (/swap v1) and Ultra (/swap v2) are different routes with different fees: kept apart.
        val key = if (v2) key0 else "$key0|V6"
        val pct = quotedFeePct8391(json, v2) ?: return
        jupiterFees8391[key] = QuoteFee8391(pct, now)
        if (jupiterFees8391.size > 1024) jupiterFees8391.entries.sortedBy { it.value.atMs }
            .take(jupiterFees8391.size - 1024).forEach { jupiterFees8391.remove(it.key, it.value) }
    }

    internal fun routeFee8391(route: String, mint: String, side: String, now: Long = System.currentTimeMillis()): Double {
        if (route != "JUPITER" && route != "JUPITER_ULTRA") return CostTrim8151.routeFeePctPerSide8151(route)
        // No quote is not proof of a zero fee. Swap V2 charges 50bps for new tokens.
        // superseded by V5.0.8418 — the 0.5 % Ultra figure was charged whenever this mint had no fresh quote, also for the
        // Metis /swap legs that carry 5.0.8416's landings (BUY|JUPITER 22 vs BUY|JUPITER_ULTRA 1, SELL 23 vs 1) and pay no
        // platform fee (this app never sets platformFeeBps). The fee is the executed route's own, weighted by the landed share
        // (RoundTrip8418.jupiterRouteFee8418); unknown share and no quote keep 0.5.
        fun fresh(k: String): Double? = jupiterFees8391[k]?.takeIf { now - it.atMs in 0L..60_000L }?.pct
        val v2Fresh9304 = fresh("$mint|$side")
        return RoundTrip8418.jupiterRouteFee8418(v2Fresh9304, fresh("$mint|$side|V6"), ultraShare8418(side, now),
            if (v2Fresh9304 == null) typicalUltraFee8418(side, now) else null)
    }

    @Volatile private var shareAt8418 = 0L
    @Volatile private var shareBuy8418: Double? = null
    @Volatile private var shareSell8418: Double? = null

    /** V5.0.8418 — the share of landed Jupiter legs of [side] that went Ultra (SignedTxLedger8085, last 24 h; cached 30 s). */
    private fun ultraShare8418(side: String, now: Long): Double? {
        if (now - shareAt8418 !in 0L..30_000L) {
            try {
                val rows = com.lifecyclebot.network.SignedTxLedger8085.rows8288(now - 24L * 3_600_000L).filter { it.state == "CONFIRMED" && it.createdAtMs <= now }
                fun share(s: String): Double? {
                    val mine = rows.filter { it.side.equals(s, true) }
                    return RoundTrip8418.ultraShare8418(mine.count { it.route == "JUPITER_ULTRA" }, mine.count { it.route == "JUPITER" })
                }
                shareBuy8418 = share("BUY"); shareSell8418 = share("SELL")
            } catch (_: Throwable) { shareBuy8418 = null; shareSell8418 = null }
            shareAt8418 = now
        }
        return if (side.equals("BUY", true)) shareBuy8418 else shareSell8418
    }

    /** V5.0.8418 — the median fee of the Ultra quotes of [side] seen in the last 30 min (5+ mints), else null. */
    private fun typicalUltraFee8418(side: String, now: Long): Double? =
        typicalUltraFeeWindow9304(jupiterFees8391, side, now)

    /** Same complete side/time population and median; no fee cache or shortened window. */
    internal fun typicalUltraFeeWindow9304(quotes: ConcurrentHashMap<String, QuoteFee8391>, side: String, now: Long): Double? {
        if (quotes.isEmpty()) return null
        val suffix = "|${side.uppercase()}"
        var values = DoubleArray(quotes.size.coerceIn(8, 1024))
        var count = 0
        // ConcurrentHashMap's key/value traversal avoids allocating an entry per
        // quote. Writers may add rows during traversal, so grow rather than truncate.
        quotes.forEach { key, quote ->
            if (key.endsWith(suffix) && now - quote.atMs in 0L..1_800_000L && quote.pct.isFinite()) {
                if (count == values.size) values = values.copyOf(values.size * 2)
                values[count++] = quote.pct
            }
        }
        if (count < 5) return null
        java.util.Arrays.sort(values, 0, count)
        return if (count % 2 == 1) values[count / 2] else (values[count / 2 - 1] + values[count / 2]) / 2.0
    }

    /** Pure: the route fee per side of a round trip bought on [buyRoute] and sold on [sellRoute]. */
    fun routeFeePerSide8369(buyRoute: String, sellRoute: String): Double =
        (CostTrim8151.routeFeePctPerSide8151(buyRoute) + CostTrim8151.routeFeePctPerSide8151(sellRoute)) / 2.0

    private fun venueOf8369(mint: String): String {
        val cached = try { com.lifecyclebot.engine.sell.SellRouteVenueProbe8144.cached8144(mint).name } catch (_: Throwable) { "UNKNOWN" }
        val graduated = try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }
        return if (cached == "UNKNOWN" && graduated) "PUMPSWAP" else cached
    }

    /** NetEdge8030.componentsPct8151: the route fee per side for [mint], from the routes it is actually bought / sold on. */
    fun modelRouteFeePctPerSide8369(mint: String): Double {
        val pump = try { com.lifecyclebot.network.PumpFunDirectApi.isPumpFunMint(mint) } catch (_: Throwable) { false }
        val venue = if (pump) venueOf8369(mint) else "UNKNOWN"
        val quotes8418 = cachedJupiterQuotes8369(mint)
        val buy = plannedBuyRoute8369(pump, venue, routeOf8369[mint], jupiterShare8369(jupiterChosen8369.get(), pumpChosen8369.get()), quotes8418)
        val jupiterOk = try {
            com.lifecyclebot.engine.sell.SellRouteEndpoint8144.peek8144(mint, com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Route8144.JUPITER,
                System.currentTimeMillis()) == com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Admit8144.ALLOWED
        } catch (_: Throwable) { false }
        val sell = plannedSellRoute8369(pump, venue, jupiterOk)
        // V5.0.8418 (review 6c100e26d) — a curve exit planned on Jupiter is priced on the route exits actually take: the
        // PumpPortal share of recent first-route exits (pumpFirst + rescues), the dearer of the two while unmeasured.
        // V5.0.9206 — once local sells are proven (three clean simulations in a row) a pump coin's exit is priced on the route it
        //    takes first: the local build, no route fee. Unproven, the quoted routes' fee stands.
        val localSell9206 = pump && (try { com.lifecyclebot.network.PumpLocalProof9117.sellEligible9206(mint) &&
            !com.lifecyclebot.network.PumpLocalProof9117.mustSimulateSell9206() } catch (_: Throwable) { false })
        val sellFee = if (localSell9206) 0.0 else if (pump && sell == "JUPITER")
            sellLegFee8418(routeFee8391("JUPITER", mint, "SELL"), CostTrim8151.routeFeePctPerSide8151("PUMPPORTAL"),
                pumpSellShare8418(), jupiterAdmitted = jupiterOk, jupiterQuotes = quotes8418)
            else routeFee8391(sell, mint, "SELL")
        return (routeFee8391(buy, mint, "BUY") + sellFee) / 2.0
    }

    /**
     * Pure (V5.0.8418): the sell leg's route fee for a curve exit planned on Jupiter. Jupiter not admitting the mint, or a
     * "no route" quote, sends the exit to PumpPortal ([pumpFee]); an unmeasured route mix ([pumpShare] null) prices the
     * dearer of the two (an unknown is never the cheap route); otherwise the measured blend.
     */
    fun sellLegFee8418(jupiterFee: Double, pumpFee: Double, pumpShare: Double?, jupiterAdmitted: Boolean, jupiterQuotes: Boolean?): Double {
        if (!jupiterAdmitted || jupiterQuotes == false) return pumpFee
        if (pumpShare == null || !pumpShare.isFinite()) return maxOf(jupiterFee, pumpFee)
        val s = pumpShare.coerceIn(0.0, 1.0)
        return s * pumpFee + (1.0 - s) * jupiterFee
    }

    /** The share of recent first-route exits that ended on PumpPortal (first route or rescue), null under 5 exits. */
    private fun pumpSellShare8418(): Double? {
        val n = sellJupiterFirst8418.get() + sellPumpFirstN8418.get()
        if (n < 5L) return null
        return (sellPumpSent8418.get().toDouble() / n.toDouble()).coerceIn(0.0, 1.0)
    }

    /** Executor.costAggregatorFirst8151: are PumpPortal buys measured LANDING (>= 3 resolved, >= 50 %) in the window? */
    fun pumpBuysLanding8418(): Boolean = try {
        val now = System.currentTimeMillis()
        val rows = com.lifecyclebot.network.SignedTxLedger8085.rows8288(now - CAP_WINDOW_MS_8369)
        val mine = rows.filter { it.side.equals("BUY", true) && it.route.equals("PUMPPORTAL", true) && now - it.createdAtMs in 0L..CAP_WINDOW_MS_8369 }
        val landed = mine.count { it.state == "CONFIRMED" }
        val resolved = landed + mine.count { it.state == "EXPIRED_PROVEN" || it.state == "FAILED_ON_CHAIN" }
        resolved >= CAP_MIN_RESOLVED_8369 && landed * 100 >= CAP_MIN_LAND_PCT_8369 * resolved
    } catch (_: Throwable) { false }

    // ── fixed leg of an entry ──

    /**
     * Pure: an ordinary entry's Sender tip (lamports). Tip + [priorityLamports] stay within
     * [ENTRY_FIXED_CAP_SHARE_8369] of [ticketLamports], never above [legacyTip]; the tip never goes under Sender's
     * minimum (when the priority alone fills the cap, the minimum is paid); when the minimum itself does not fit the cap,
     * 0 — no Sender envelope, the standard RPC / Jupiter path. [capFailing] (capped entries not landing) keeps [legacyTip].
     */
    fun entryTipLamports8369(legacyTip: Long, ticketLamports: Long, priorityLamports: Long, senderMinTip: Long, capFailing: Boolean): Long {
        if (capFailing || ticketLamports <= 0L || legacyTip <= 0L) return legacyTip
        val cap = (ticketLamports.toDouble() * ENTRY_FIXED_CAP_SHARE_8369).toLong()
        if (senderMinTip > cap) return 0L
        val budget = cap - priorityLamports.coerceAtLeast(0L)
        return minOf(legacyTip, maxOf(senderMinTip, budget))
    }

    /**
     * Pure: are capped entries on this route group ([pumpRoute] = PumpPortal, else every other buy route) failing to
     * land? Only rows created since the cap went live count, so a route's failures at the old urgent tip do not lift it.
     */
    fun capLandFailing8369(rows: List<PumpLanding8288.Row8288>, pumpRoute: Boolean, sinceMs: Long, nowMs: Long): Boolean {
        val mine = rows.filter {
            // V5.0.9206 — a locally built pump buy carries the same capped priority fee: it is the pump group's row, not Jupiter's
            it.side.equals("BUY", true) && (it.route.equals("PUMPPORTAL", true) || it.route.equals(com.lifecyclebot.network.PumpLocalProof9117.ROUTE_9206, true)) == pumpRoute &&
                it.createdAtMs >= sinceMs && nowMs - it.createdAtMs in 0L..CAP_WINDOW_MS_8369
        }
        val landed = mine.count { it.state == "CONFIRMED" }
        val resolved = landed + mine.count { it.state == "EXPIRED_PROVEN" || it.state == "FAILED_ON_CHAIN" }
        return resolved >= CAP_MIN_RESOLVED_8369 && landed * 100 < CAP_MIN_LAND_PCT_8369 * resolved
    }

    private fun capFailingNow8369(pumpRoute: Boolean): Boolean = try {
        val now = System.currentTimeMillis()
        capLandFailing8369(com.lifecyclebot.network.SignedTxLedger8085.rows8288(maxOf(capStartMs8369, now - CAP_WINDOW_MS_8369)), pumpRoute, capStartMs8369, now)
    } catch (_: Throwable) { false }

    /** Executor.costAggregatorFirst8151: are Jupiter / non-PumpPortal buys failing to land (window, any tip level)? */
    fun jupiterBuysFailing8369(): Boolean = try {
        val now = System.currentTimeMillis()
        capLandFailing8369(com.lifecyclebot.network.SignedTxLedger8085.rows8288(now - CAP_WINDOW_MS_8369), false, now - CAP_WINDOW_MS_8369, now)
    } catch (_: Throwable) { false }

    /** Executor.tryPumpPortalBuy: does this (not grabbed) PumpPortal entry take the capped (ordinary) priority fee? */
    fun entryCapActive8369(pump8369: Boolean, grabbed: Boolean): Boolean = !grabbed && !capFailingNow8369(pump8369)

    @Volatile private var lastFixedLegPct8369 = Double.NaN
    @Volatile private var lastTipLamports8369 = -1L
    private val senderFallbacks8369 = AtomicLong(0)
    private val cappedEntries8369 = AtomicLong(0)

    /** Executor.costSenderTip8151 (entry, not grabbed): the capped Sender tip for a buy of [ticketSol] (0 = last ticket). */
    fun entryTip8369(tip8151: Long, ticketSol: Double, pump8369: Boolean): Long {
        return try {
            val ticket = if (ticketSol.isFinite() && ticketSol > 0.0) ticketSol else CostMeter8151.ticketSol8151(DEFAULT_TICKET_SOL_8369)
            val ticketLamports = (ticket * 1e9).toLong()
            val failing = capFailingNow8369(pump8369)
            val priorityLamports = if (pump8369) {
                val sol = if (failing) com.lifecyclebot.network.PriorityFee8009.pumpPortalSol(0.0002)
                    else com.lifecyclebot.network.PriorityFee8009.ordinaryPumpPortalSol8151(0.0002, ticket)
                (sol * 1e9).toLong()
            } else {
                com.lifecyclebot.network.PriorityFee8009.jupiterMicroLamports(25_000L) * CostTrim8151.EST_SWAP_CU_8151 / 1_000_000L
            }
            val minTip = try { com.lifecyclebot.network.HeliusSender.minTipLamports8169() } catch (_: Throwable) { CostTrim8151.SWQOS_MIN_TIP_LAMPORTS_8151 }
            val tip = entryTipLamports8369(tip8151, ticketLamports, priorityLamports, minTip, failing)
            if (tip == 0L && tip8151 > 0L) senderFallbacks8369.incrementAndGet()
            if (tip < tip8151) cappedEntries8369.incrementAndGet()
            lastTipLamports8369 = tip
            lastFixedLegPct8369 = fixedLegPct8369(tip, priorityLamports, ticketLamports)
            tip
        } catch (_: Throwable) { tip8151 }
    }

    /** Pure: one leg's fixed cost (tip + priority + the base signature fee) as a percent of the ticket. */
    fun fixedLegPct8369(tipLamports: Long, priorityLamports: Long, ticketLamports: Long): Double =
        if (ticketLamports <= 0L) Double.NaN
        else (tipLamports.coerceAtLeast(0L) + priorityLamports.coerceAtLeast(0L) + CostTrim8151.BASE_FEE_LAMPORTS_8151).toDouble() / ticketLamports * 100.0

    // ── model vs measured ──

    private val modelByLane8369 = ConcurrentHashMap<String, Double>()

    /** NetEdge8030.costPct8030: the model round trip it just priced for [lane] (before the measured lift). */
    fun noteModel8369(lane: String, modelPct: Double) {
        if (lane.isBlank() || !modelPct.isFinite()) return
        modelByLane8369[lane.uppercase().take(16)] = modelPct
    }

    fun statusLine8369(): String {
        fun p(v: Double) = if (v.isFinite()) "%.2f".format(v) else "-"
        val reclaimed = try { RentReclaimer7927.reclaimedSol8369() } catch (_: Throwable) { Double.NaN }
        val locked = try { RentReclaimer7927.lockedSol8369() } catch (_: Throwable) { Double.NaN }
        // V5.0.8535 §P1-11 — model vs measured reconciled per lane with units and the trip count (CostReconciliation8535); a gap
        // is a gap only on MIN_TRIPS_8535+ measured trips.
        val mvm = com.lifecyclebot.engine.truth.CostReconciliation8535.line8535(modelByLane8369.entries.map { e ->
            com.lifecyclebot.engine.truth.CostReconciliation8535.Row(e.key, e.value,
                try { com.lifecyclebot.engine.truth.CostLedger7962.measuredMedianPct8329(e.key, 1) } catch (_: Throwable) { null },
                try { com.lifecyclebot.engine.truth.CostLedger7962.measuredTrips8535(e.key) } catch (_: Throwable) { 0 })
        })
        return "costs8369[rentReclaimed=${if (reclaimed.isFinite()) "%.5f".format(reclaimed) else "-"} " +
            "rentLocked=${if (locked.isFinite()) "%.5f".format(locked) else "-"} " +
            "route{jupiter=${jupiterChosen8369.get()},pumpportal=${pumpChosen8369.get()}} " +
            routeLine8418() + " " +
            "fixedLegPctOfTicket=${p(lastFixedLegPct8369)} entryTip=${lastTipLamports8369} capped=${cappedEntries8369.get()} " +
            "senderFallback=${senderFallbacks8369.get()} capFailing{jup=${capFailingNow8369(false)},pump=${capFailingNow8369(true)}} " +
            // V5.0.8463 — the second figure is the mark gap (market drift + friction on the lane's past trips), not a cost the
            // coin is charged: every coin is priced on its own itemised trip (route, venue, ticket, depth, realised slippage).
            "modelVsMarkGap8463{${mvm.ifBlank { "-" }}}] " + (try { RoundTrip8418.statusLine8418() } catch (_: Throwable) { "roundTrip8418=-" }) + " " +
            (try { com.lifecyclebot.engine.truth.NetEdge8030.venueFeeLine8972() } catch (_: Throwable) { "venueFee8972=-" })
    }
}
