package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8307 §PUMPSWAP_TAPE_FROM_THE_HELIUS_WE_ALREADY_PAY_FOR.
 *
 * Live 5.0.8306: PumpPortal refuses PumpSwap (post-migration) data below its own balance requirement, so a migrated coin
 * (Kimchi, LEONIDA, KIMOTHY, Cook) had no executed-trade tape: buy pressure / change / shape stayed unobserved and the
 * runner deferred on DATA_INCOMPLETE. Helius already delivers those swaps:
 *  - HeliusWebSocket's per-mint stream decodes PumpSwap's BuyEvent / SellEvent (8191) for the mints it watches, but the
 *    print reached the tape with no pool and no block time ([noteDecoded8307] keeps both, keyed by signature, for
 *    ProofDataSwapTape8144 to read when it tapes the same swap);
 *  - ChainLaunchFeed8179's PumpSwap program stream delivered every swap until its governor parked it and counted each as
 *    `swapsFiltered`. A swap on a pool whose base mint is KNOWN (a pool this class saw decoded for a watched mint, or a
 *    DexScreener row with dexId pumpswap) now reaches TradeTape8100 with source, pool, signature, side, SOL and token size
 *    ([onProgramLogs8307]). A pool whose mint is unknown is never guessed: the swap stays filtered.
 *  - the near-decision Helius focus puts migrated coins PumpPortal cannot stream first ([migratedFirst8307]).
 * Only observed trades: the event's own SOL and token sizes, its own pool and its own block time. Nothing is inferred.
 */
object PumpSwapTape8307 {
    private const val SIG_CAP_8307 = 2_048
    private const val POOL_CAP_8307 = 4_000
    // An asynchronous pool account lookup must not discard its first actual swaps.
    private const val UNKNOWN_POOL_BUFFER_MAX_8751 = 256
    private const val UNKNOWN_POOL_PRINT_MAX_8751 = 24
    private const val UNKNOWN_POOL_TTL_MS_8751 = 2L * 60_000L
    private const val ZERO_KEY_8307 = "11111111111111111111111111111111"

    /** The pool and event time a decoded PumpSwap swap stated, for the print the same signature produces. */
    class AmmPrint8307(val mint: String, val pool: String, val eventMs: Long)

    private val bySig = java.util.Collections.synchronizedMap(object : java.util.LinkedHashMap<String, AmmPrint8307>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AmmPrint8307>?): Boolean = size > SIG_CAP_8307
    })
    private data class PairMints(val base: String, val quote: String)
    private val poolMint = ConcurrentHashMap<String, PairMints>()
    private data class UnknownPrint8751(val ev: PumpSwapEvent8191, val sig: String, val receivedMs: Long)
    private val unknownPoolLock8751 = Any()
    private val unknownPoolPrints8751 = java.util.LinkedHashMap<String, ArrayDeque<UnknownPrint8751>>(64, 0.75f, true)
    private val unknownBuffered8751 = AtomicLong()
    private val unknownReplayed8751 = AtomicLong()
    private val unknownEvicted8751 = AtomicLong()
    private val poolHints8801 = AtomicLong()
    private val poolHintConflicts8801 = AtomicLong()

    private val decoded = AtomicLong(0)
    private val joined = AtomicLong(0)
    private val programSwaps = AtomicLong(0)
    private val programTaped = AtomicLong(0)
    private val programUnknownPool = AtomicLong(0)
    private val focusPromoted = AtomicLong(0)

    /** Pure: a real pool address (not blank, not the all-zero key a short buffer decodes to). */
    internal fun realPool8307(pool: String): Boolean = pool.isNotBlank() && pool != ZERO_KEY_8307 && HeliusSolanaScope7819.isSolanaMint7819(pool)

    /** Pure: an event's block time in ms, or 0 when unstated / implausible (in the future beyond a minute). */
    internal fun eventMs8307(tsSec: Long, nowMs: Long): Long {
        // A seconds field is not an arbitrary millisecond guess. Guard overflow and implausible clocks.
        if (tsSec <= 0L || tsSec > Long.MAX_VALUE / 1000L || nowMs <= 0L) return 0L
        val ms = tsSec * 1000L
        return if (ms > nowMs && ms - nowMs > 60_000L) 0L else ms
    }

    /** HeliusWebSocket (per-mint stream): a PumpSwap swap decoded for [mint] — keep its pool and time for its print. */
    fun noteDecoded8307(signature: String, mint: String, pool: String, tsSec: Long, nowMs: Long = System.currentTimeMillis()) {
        if (signature.isBlank() || mint.isBlank()) return
        val p = if (realPool8307(pool)) pool else ""
        bySig[signature] = AmmPrint8307(mint, p, eventMs8307(tsSec, nowMs))
        if (p.isNotBlank()) notePoolMint8307(p, mint)
        decoded.incrementAndGet()
    }

    /** ProofDataSwapTape8144: the pool / time of the PumpSwap swap [signature] of [mint], once (null = not a decoded PumpSwap swap). */
    fun takePool8307(signature: String, mint: String): AmmPrint8307? {
        if (signature.isBlank()) return null
        val a = bySig.remove(signature) ?: return null
        if (a.mint != mint) return null
        joined.incrementAndGet()
        return a
    }

    /**
     * A pool whose base mint is observed. V5.0.8801 §ONLY_CHAIN_MAPS_A_POOL — only chain proof maps a pool: the pool
     * account read (PumpSwapPools8750: owned by PumpSwap, base a pump.fun coin, quoted in wSOL) or the pool-creation
     * instruction itself quoted in wSOL ([verifiedSolQuote8751]). Anything else — a DexScreener row, a per-mint decode, a
     * validator-transaction match — is a HINT: it asks chain for the pool and maps nothing. Until 8801 a hint mapped the pool
     * at once and the parsed stream guessed "the one included coin the transaction touched", so a multi-hop route (coin A
     * -> SOL -> coin B) put pool A's swaps on coin B's tape for good: a foreign price stream that agreed with itself (the
     * consensus could not see it) and ran a coin ~21x high or ~7x low for an hour ("plumber", 9a13…pump).
     */
    fun notePoolMint8307(pool: String, mint: String, nowMs: Long = System.currentTimeMillis(), verifiedSolQuote8751: Boolean = false) {
        if (!realPool8307(pool) || mint.isBlank() || pool == mint) return
        if (!verifiedSolQuote8751) {
            val known = mintForPool8307(pool)
            if (known == null) { poolHints8801.incrementAndGet(); PumpSwapPools8750.resolve8750(pool) }
            else if (known != mint) poolHintConflicts8801.incrementAndGet()   // chain already said otherwise: the hint is wrong
            return
        }
        noteVerifiedPair9100(pool, mint, ChainLaunchFeed8179.WSOL_8179, nowMs)
    }

    internal fun noteVerifiedPair9100(pool: String, mint: String, quote: String, nowMs: Long = System.currentTimeMillis()) {
        if (!realPool8307(pool) || mint.isBlank() || !realPool8307(quote) || pool == mint || pool == quote || mint == quote) return
        if (poolMint.size > POOL_CAP_8307) { poolMint.clear(); provenMints8801.clear() }
        val pair = PairMints(mint, quote)
        if ((poolMint.putIfAbsent(pool, pair) ?: pair) != pair) return
        if (provenMints8801.add(mint)) HeldTape9726.poolProven9729(mint)   // V5.0.9729 — a held coin's own trades are asked for at once
        if (quote == ChainLaunchFeed8179.WSOL_8179) replayUnknownPool8751(pool, mint, nowMs)
        else synchronized(unknownPoolLock8751) { unknownPoolPrints8751.remove(pool) }
    }

    private val provenMints8801 = ConcurrentHashMap.newKeySet<String>()

    // V5.0.9105 — the pool pump.fun's own migration created for a coin (index 0, the program's pool authority), whatever
    // its quote: the depth reader's pool for a paired coin (a paired coin's pool is not the coin / wSOL address).
    private val canonical9105 = ConcurrentHashMap<String, Pair<String, String>>()   // base -> (pool, quote)
    internal fun noteCanonical9105(base: String, pool: String, quote: String) {
        if (!realPool8307(pool) || base.isBlank() || quote.isBlank()) return
        if (canonical9105.size > POOL_CAP_8307) canonical9105.clear()
        if (canonical9105.putIfAbsent(base, pool to quote) == null) HeldTape9726.poolProven9729(base)
    }
    /** The (pool, quote mint) of [mint]'s pump.fun-migrated PumpSwap pool, once chain proved it. */
    fun canonicalPair9105(mint: String): Pair<String, String>? = canonical9105[mint.trim()]

    /** V5.0.8801 — chain proved [mint] a wSOL PumpSwap pool: its curve, migrated or not yet marked so, is no price reference. */
    fun hasProvenPool8801(mint: String): Boolean = mint in provenMints8801

    /** The coin chain proved [pool] trades (null: not proven yet). */
    fun mintForPool8307(pool: String): String? = poolMint[pool]?.base

    internal fun quoteForPool9100(pool: String): String? = poolMint[pool]?.quote

    /** Decode uses a fixed 1e9/1e6 scale. Restore the account units before valuing a cross-quoted swap. */
    internal fun pricedSwap9100(ev: PumpSwapEvent8191, nowMs: Long): PumpSwapEvent8191? {
        val pair = poolMint[ev.pool] ?: return null
        if (pair.quote == ChainLaunchFeed8179.WSOL_8179) return ev
        val ms = eventMs8307(ev.tsSec, nowMs)
        if (ms <= 0 || nowMs - ms !in 0L..15_000L) return null
        val baseDecimals = QuoteTruth8952.mintDecimals9101(pair.base) ?: return null
        val stable = pair.quote == ChainLaunchFeed8179.USDC_8179 || pair.quote == ChainLaunchFeed8179.USDT_8179
        val quoteDecimals = if (stable) 6 else QuoteTruth8952.mintDecimals9101(pair.quote)
            ?: run { QuoteTruth8952.noteQuoteMint9105(pair.quote, pair.base, Double.NaN, false, nowMs); return null }
        val rate = quoteRate9100(pair.quote, ev.pool, nowMs)
        QuoteTruth8952.noteQuoteMint9105(pair.quote, pair.base, rate, true, nowMs)   // V5.0.9105
        return ev.inSol9100(baseDecimals, quoteDecimals, rate)
    }

    internal fun quoteRate9100(quote: String, pool: String, nowMs: Long): Double {
        noteAsked9726(quote, nowMs)
        if (quote == ChainLaunchFeed8179.USDC_8179 || quote == ChainLaunchFeed8179.USDT_8179) {
            val usd = com.lifecyclebot.engine.WalletManager.freshSolPrice8163(nowMs)
            return rated9515(RATE_STABLE_9515, if (usd.isFinite() && usd > 0) 1.0 / usd else Double.NaN)
        }
        val mark = com.lifecyclebot.engine.truth.OnChainDepth8038.freshRead8198(quote, 60_000L, nowMs)
        if (mark != null && mark.pool != pool) return rated9515(RATE_POOL_9515, mark.quoteSol / mark.baseTokens)
        val state = com.lifecyclebot.engine.truth.ConcentratedPrice8418.fresh8418(quote, 60_000L, nowMs)
        if (state != null && state.pool.isNotBlank() && state.pool != pool) return rated9515(RATE_CONCENTRATED_9515, state.solPerCoin)
        if (mark == null && QuoteTruth8952.kind8952(quote) == QuoteTruth8952.PUMP) {
            val curvePrice = QuoteTruth8952.quoteSolLive8952(quote, nowMs)
            if (curvePrice.isFinite() && curvePrice > 0.0) return rated9515(RATE_CURVE_9515, curvePrice)
        }
        requestQuoteMarket9101(quote, pool, nowMs)
        // V5.0.9515 — a pump.fun quote coin's own last accepted print, no older than the 60 s every source above allows
        if (QuoteTruth8952.kind8952(quote) == QuoteTruth8952.PUMP) {
            val own = witnessedRate9515(com.lifecyclebot.engine.truth.PrintWitness8750.lastWitnessed9515(quote), nowMs)
            if (own.isFinite() && own > 0.0) return rated9515(RATE_OWN_PRINT_9515, own)
        }
        // V5.0.9744 — no pool, curve or print of its own in hand: the asset's routed price over SOL's (QuoteRouteRate9744)
        val routed = QuoteRouteRate9744.rateSol9744(quote, nowMs)
        if (routed.isFinite() && routed > 0.0) return rated9515(RATE_ROUTE_9744, routed)
        QuoteRouteRate9744.request9744(quote, nowMs)
        return rated9515(RATE_NONE_9515, Double.NaN)
    }

    // ── V5.0.9726 §A_QUOTE_IN_USE_IS_RE_READ_BEFORE_ITS_RATE_LAPSES — owner, 24 Dec: "the tokens paired with stocks and majors
    //    and other tokens we totally ignore". A rate is good for 60 s and was asked for only after a trade had already missed
    //    it, so the first trades after every quiet minute were unpriced (24 Dec phone: 1,615 of 5,615 asks found none; rates
    //    89 to 1,139 s old). Z6QhFE took 4.79 SOL in its first nine seconds and ran x8.85; it was never priced in time. An
    //    asset asked for in the last ten minutes is now re-read once its rate is 25 s old, through the same batched pool
    //    reads. No rate is assumed: a failed read still leaves the trade unpriced and kept for replay. ──
    internal const val WARM_AFTER_MS_9726 = 25_000L
    private const val WARM_ACTIVE_MS_9726 = 10L * 60_000L
    private const val WARM_EVERY_MS_9726 = 5_000L
    private const val WARM_MAX_9726 = 40
    private val asked9726 = ConcurrentHashMap<String, Long>()
    private val warmReads9726 = AtomicLong(0L)
    @Volatile private var warmedAt9726 = 0L

    private fun noteAsked9726(quote: String, nowMs: Long) {
        if (quote.isBlank() || quote == ChainLaunchFeed8179.WSOL_8179) return
        if (asked9726.size > 512) asked9726.entries.removeIf { nowMs - it.value > WARM_ACTIVE_MS_9726 }
        if (asked9726.size <= 1_024 || asked9726.containsKey(quote)) asked9726[quote] = nowMs
    }

    /** Pure: which of the [asked] quotes to re-read now, the latest used first. */
    internal fun warmDue9726(asked: Map<String, Long>, nowMs: Long, fresh: (String) -> Boolean): List<String> =
        asked.entries.filter { nowMs - it.value in 0L..WARM_ACTIVE_MS_9726 && !fresh(it.key) }.sortedByDescending { it.value }.take(WARM_MAX_9726).map { it.key }

    private fun rateFresh9726(quote: String, nowMs: Long): Boolean =
        quote == ChainLaunchFeed8179.USDC_8179 || quote == ChainLaunchFeed8179.USDT_8179 ||
            com.lifecyclebot.engine.truth.OnChainDepth8038.freshRead8198(quote, WARM_AFTER_MS_9726, nowMs) != null ||
            com.lifecyclebot.engine.truth.ConcentratedPrice8418.fresh8418(quote, WARM_AFTER_MS_9726, nowMs) != null ||
            (QuoteTruth8952.kind8952(quote) == QuoteTruth8952.PUMP &&
                com.lifecyclebot.engine.truth.CurveReserves7951.priceSolFor7951(quote, nowMs, WARM_AFTER_MS_9726) > 0.0)

    /** HeliusCurveTape8354, at most every [WARM_EVERY_MS_9726]: asks for the pool or curve of each quote asset in use. */
    internal fun warmQuotes9726(nowMs: Long) {
        if (nowMs - warmedAt9726 in 0L until WARM_EVERY_MS_9726) return
        warmedAt9726 = nowMs
        try { CurveTicks7968.retryPaired9768(nowMs) } catch (_: Throwable) {}   // V5.0.9768 — reads that waited for a rate
        try { OwnFeed9723.retryPaired9890(nowMs) } catch (_: Throwable) {}   // V5.0.9890 (R700) — paired launches waiting for a rate
        for (q in warmDue9726(asked9726, nowMs) { rateFresh9726(it, nowMs) }) warmNow9890(q, nowMs, ask = false)
        // V5.0.9890 (R700) — every quote asset pump.fun lists (QuoteControl) stays warm, used lately or not, so a launch on a
        //    quiet stock or major is born priced: its routed rate (batched, 50 a call) and its decimals, read once
        try { QuoteTruth8952.readQuoteControlIfDue9890(nowMs) } catch (_: Throwable) {}
        for (q in listedDue9890(QuoteTruth8952.listedQuotes9890(), asked9726.keys) { listedFresh9890(it, nowMs) }) {
            listedWarmed9890.incrementAndGet()
            try { QuoteTruth8952.mintDecimals9101(q) } catch (_: Throwable) {}
            QuoteRouteRate9744.request9744(q, nowMs)
        }
    }

    private val listedWarmed9890 = AtomicLong(0L)

    /** Pure (R700): the listed quote assets the in-use loop above does not already read and whose rate is not fresh. */
    internal fun listedDue9890(listed: List<String>, inUse: Set<String>, fresh: (String) -> Boolean): List<String> =
        listed.filter { it.isNotBlank() && it != ChainLaunchFeed8179.USDC_8179 && it != ChainLaunchFeed8179.USDT_8179 &&
            it != ChainLaunchFeed8179.WSOL_8179 && it !in inUse && !fresh(it) }

    private fun listedFresh9890(quote: String, nowMs: Long): Boolean =
        rateFresh9726(quote, nowMs) || QuoteRouteRate9744.rateSol9744(quote, nowMs, WARM_AFTER_MS_9726).isFinite()

    /**
     * V5.0.9890 (R700) — one quote asset's rate read now: its pool or curve and its routed price. OwnFeed9723 asks it the moment a
     * paired launch is born on a cold asset ([ask]: and the asset is then in use), and the in-use loop above re-reads with it.
     */
    internal fun warmNow9890(quote: String, nowMs: Long, ask: Boolean = true) {
        if (quote.isBlank() || quote == ChainLaunchFeed8179.WSOL_8179) return
        if (ask) noteAsked9726(quote, nowMs)
        warmReads9726.incrementAndGet()
        if (QuoteTruth8952.kind8952(quote) == QuoteTruth8952.PUMP && !PumpCurveKeys7269.isGraduated7392(quote))
            try { com.lifecyclebot.engine.truth.OnChainDepth8038.needCurve8039(quote, nowMs) } catch (_: Throwable) {}
        requestQuoteMarket9101(quote, "", nowMs)
        QuoteRouteRate9744.request9744(quote, nowMs)   // V5.0.9744 — and its routed price, should its own market give nothing
    }

    // ── V5.0.9515 §A_PAIRED_QUOTE_IS_PRICED_BY_ITS_OWN_PRINTS — the 14 Dec 22:01 capture: three pump.fun quote coins
    //    (AuwyEg..pump 0 of 533, 3Ta8T9..pump 0 of 493, 4EdFHC..pump 0 of 143) were never priced, so every trade on the
    //    curves quoted in them was dropped. Their own witnessed prints (PrintWitness8750) price them, and an unpriced
    //    trade is kept per quote, bounded as the unknown-pool buffer (8751), and replayed as history once a rate exists. ──
    internal const val RATE_STABLE_9515 = "STABLE"
    internal const val RATE_POOL_9515 = "POOL"
    internal const val RATE_CONCENTRATED_9515 = "CONCENTRATED"
    internal const val RATE_CURVE_9515 = "CURVE"
    internal const val RATE_OWN_PRINT_9515 = "OWN_PRINT"
    internal const val RATE_ROUTE_9744 = "ROUTE"
    internal const val RATE_NONE_9515 = "NONE"
    private const val OWN_PRINT_FRESH_MS_9515 = 60_000L
    private val rateBy9515 = ConcurrentHashMap<String, AtomicLong>()

    private fun rated9515(source: String, rate: Double): Double {
        val ok = rate.isFinite() && rate > 0.0
        rateBy9515.computeIfAbsent(if (ok) source else RATE_NONE_9515) { AtomicLong(0L) }.incrementAndGet()
        return if (ok) rate else Double.NaN
    }

    /** Pure: SOL per whole quote coin from its last accepted print ([own]: price, chain ms), or NaN when none is fresh. */
    internal fun witnessedRate9515(own: Pair<Double, Long>?, nowMs: Long): Double =
        own?.takeIf { nowMs - it.second in 0L..OWN_PRINT_FRESH_MS_9515 && it.first.isFinite() && it.first > 0.0 }?.first ?: Double.NaN

    /** One TradeEvent kept while its quote has no rate: the raw event, its signature and when it was received. */
    internal class Paired9515(val bytes: ByteArray, val sig: String, val receivedMs: Long)
    private val pairedLock9515 = Any()
    private val pairedPrints9515 = java.util.LinkedHashMap<String, ArrayDeque<Paired9515>>(64, 0.75f, true)
    private val pairedBuffered9515 = AtomicLong()
    private val pairedReplayed9515 = AtomicLong()
    private val pairedExpired9515 = AtomicLong()
    @Volatile private var pairedSweptAt9515 = 0L
    private const val PAIRED_SWEEP_MS_9515 = 5_000L   // the quote-market ask's own throttle (requestQuoteMarket9101)

    /** HeliusCurveTape8354: keep an unpriced paired TradeEvent of quote [quote] (bounds of [bufferUnknownPool8751]). */
    internal fun bufferPaired9515(quote: String, bytes: ByteArray, sig: String, nowMs: Long) {
        if (quote.isBlank() || sig.isBlank()) return
        synchronized(pairedLock9515) {
            val q = pairedPrints9515.getOrPut(quote) { ArrayDeque() }
            while (q.isNotEmpty() && nowMs - q.first().receivedMs > UNKNOWN_POOL_TTL_MS_8751) { q.removeFirst(); pairedExpired9515.incrementAndGet() }
            if (q.any { it.sig == sig && it.bytes.contentEquals(bytes) }) return
            q.addLast(Paired9515(bytes, sig, nowMs))
            pairedBuffered9515.incrementAndGet()
            while (q.size > UNKNOWN_POOL_PRINT_MAX_8751) { q.removeFirst(); pairedExpired9515.incrementAndGet() }
            while (pairedPrints9515.size > UNKNOWN_POOL_BUFFER_MAX_8751) {
                val eldest = pairedPrints9515.keys.iterator().next()
                pairedExpired9515.addAndGet(pairedPrints9515.remove(eldest)?.size?.toLong() ?: 0L)
            }
        }
    }

    /**
     * HeliusCurveTape8354, at most every [PAIRED_SWEEP_MS_9515]: each kept quote that now has a rate, with its events still
     * inside the buffer's TTL (taken out of the buffer). Expired events are counted and dropped.
     */
    internal fun duePaired9515(nowMs: Long): List<Pair<Double, List<Paired9515>>> {
        if (nowMs - pairedSweptAt9515 in 0L until PAIRED_SWEEP_MS_9515) return emptyList()
        pairedSweptAt9515 = nowMs
        val quotes = synchronized(pairedLock9515) { pairedPrints9515.keys.toList() }
        if (quotes.isEmpty()) return emptyList()
        val out = ArrayList<Pair<Double, List<Paired9515>>>(2)
        for (quote in quotes) {
            val rate = try { quoteRate9100(quote, "", nowMs) } catch (_: Throwable) { Double.NaN }
            synchronized(pairedLock9515) {
                val q = pairedPrints9515[quote] ?: return@synchronized
                val live = q.filter { nowMs - it.receivedMs in 0L..UNKNOWN_POOL_TTL_MS_8751 }
                pairedExpired9515.addAndGet((q.size - live.size).toLong())
                val priced = rate.isFinite() && rate > 0.0
                if (priced || live.isEmpty()) pairedPrints9515.remove(quote)
                else if (live.size != q.size) { q.clear(); q.addAll(live) }
                if (priced && live.isNotEmpty()) out.add(rate to live)
            }
        }
        return out
    }

    internal fun notePairedReplayed9515(live10018: Boolean = false) {
        pairedReplayed9515.incrementAndGet()
        if (live10018) pairedReplayedLive10018.incrementAndGet()
    }

    // ── V5.0.10018 (R420) §A_PAIRED_TRADE_PRICED_LATE_IS_STILL_A_LIVE_TRADE — owner, 1 Jan: "still doesn't trade the paired
    //    tokens on pump either". A paired trade whose quote had no rate the second it arrived was kept and, once the rate was
    //    read, replayed as history only (9515), so its buyer never counted. 6gFGsR (quote D7UmaK, 172 of its quote's trades
    //    unpriced) ran x12.2 while every look refused it as "nobody bought". None of 187 paired coins in the reports was ever
    //    bought. A live print is priced with a quote rate up to 60 s old (quoteRate9100); a kept trade replayed within the
    //    same 60 s of its own chain second is as current as that, so it now goes through the one live path, lateness counted
    //    from its chain second. Older than that, or with no chain second, it stays history. ──
    internal const val REPLAY_LIVE_MS_10018 = 60_000L
    private val pairedReplayedLive10018 = AtomicLong()

    /** Pure (R420): a kept paired trade of chain time [eventMs], priced now, is taped live. */
    internal fun replayLive10018(eventMs: Long, nowMs: Long): Boolean = eventMs > 0L && nowMs - eventMs in 0L..REPLAY_LIVE_MS_10018

    /** Report: which source priced each paired quote read, and the kept / replayed / expired unpriced paired trades. */
    internal fun pairedLine9515(): String = "quoteRateBy9515{" +
        rateBy9515.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        "} pairedKept9515{quotes=${synchronized(pairedLock9515) { pairedPrints9515.size }},buffered=${pairedBuffered9515.get()},replayedLive10018=${pairedReplayedLive10018.get()}," +
        "replayed=${pairedReplayed9515.get()},expired=${pairedExpired9515.get()}} warmQuotes9726{inUse=${asked9726.size},reads=${warmReads9726.get()},listedWarmed9890=${listedWarmed9890.get()}}" +
        " " + QuoteRouteRate9744.statusLine9744()


    private val quoteRequests = java.util.LinkedHashMap<String, Long>()

    private val parentIndexAttempts = java.util.LinkedHashMap<String, Long>()
    private val parentIndexWorker = java.util.concurrent.ThreadPoolExecutor(
        1, 1, 30L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(32),
        java.util.concurrent.ThreadFactory { r -> Thread(r, "pump-parent-pools").apply { isDaemon = true } }
    ).apply { allowCoreThreadTimeOut(true) }
    private val parentIndex by lazy { DexscreenerApi() }

    internal fun independentSolPools9104(
        quote: String, excludedPool: String, rows: List<DexPools8285.PoolRow8285>,
    ): List<String> = rows.filter {
        it.mint == quote && it.quote == ChainLaunchFeed8179.WSOL_8179 &&
            it.pairAddress != excludedPool && it.liquidityUsd.isFinite() && it.liquidityUsd > 0
    }.sortedByDescending { it.liquidityUsd }.take(2).map { it.pairAddress }

    /**
     * V5.0.9105 — pure: [quote]'s own USDC / USDT pools, deepest first. A tokenized stock or a metal trades against dollars,
     * not SOL: its chain price is its stable pool's price over SOL/USD (OnChainDepth8038.accept8418 converts the read).
     */
    internal fun independentStablePools9105(
        quote: String, excludedPool: String, rows: List<DexPools8285.PoolRow8285>,
    ): List<String> = rows.filter {
        it.mint == quote && (it.quote == ChainLaunchFeed8179.USDC_8179 || it.quote == ChainLaunchFeed8179.USDT_8179) &&
            it.pairAddress != excludedPool && it.liquidityUsd.isFinite() && it.liquidityUsd > 0
    }.sortedByDescending { it.liquidityUsd }.take(2).map { it.pairAddress }

    /** V5.0.9105 — quote assets whose whole pair list (the indexer's every-pair answer) held no SOL pool: quote -> when learned. */
    private val stableOnly9105 = ConcurrentHashMap<String, Long>()
    private const val STABLE_ONLY_RECHECK_MS_9105 = 10L * 60_000L
    private val stableMarketAsks9105 = AtomicLong(0L)

    /** Resolve the quote asset's own SOL market. The indexer supplies addresses, the pool read supplies price. */
    private fun requestQuoteMarket9101(quote: String, excludedPool: String, now: Long) {
        synchronized(quoteRequests) {
            if (quoteRequests[quote]?.let { now - it in 0L until 5_000L } == true) return
            quoteRequests[quote] = now
            while (quoteRequests.size > 512) quoteRequests.remove(quoteRequests.keys.first())
        }
        val known9105 = DexPools8285.poolsOf8285(quote)
        val pools = independentSolPools9104(quote, excludedPool, known9105)
        if (pools.isNotEmpty()) {
            com.lifecyclebot.engine.truth.PoolBatch8418.enqueue8418(quote, pools)
            return
        }
        // V5.0.9105 — every pair of this asset was listed and none is SOL-quoted: its dollar pool is its market
        if (stableOnly9105[quote]?.let { now - it in 0L until STABLE_ONLY_RECHECK_MS_9105 } == true) {
            val stable = independentStablePools9105(quote, excludedPool, known9105)
            if (stable.isNotEmpty()) {
                stableMarketAsks9105.incrementAndGet()
                com.lifecyclebot.engine.truth.PoolBatch8418.enqueue8418(quote, stable)
                return
            }
        }
        // The batch endpoint can return only a parent's dominant USDC pair. Look up every pair on a cache miss.
        synchronized(parentIndexAttempts) {
            if (parentIndexAttempts[quote]?.let { now - it in 0L until 30_000L } == true) return
            parentIndexAttempts[quote] = now
            while (parentIndexAttempts.size > 512) parentIndexAttempts.remove(parentIndexAttempts.keys.first())
        }
        try {
            parentIndexWorker.execute {
                val candidates = parentIndex.solanaPoolHints9104(quote)
                val addresses = independentSolPools9104(quote, excludedPool, candidates)
                // V5.0.9105 — the whole pair list has no SOL pool: the asset's dollar pool prices it
                val stable9105 = if (addresses.isEmpty() && candidates.isNotEmpty()) independentStablePools9105(quote, excludedPool, candidates) else emptyList()
                if (addresses.isNotEmpty()) { stableOnly9105.remove(quote); com.lifecyclebot.engine.truth.PoolBatch8418.enqueue8418(quote, addresses) }
                else if (stable9105.isNotEmpty()) {
                    if (stableOnly9105.size > 512) stableOnly9105.clear()
                    stableOnly9105[quote] = System.currentTimeMillis()
                    stableMarketAsks9105.incrementAndGet()
                    com.lifecyclebot.engine.truth.PoolBatch8418.enqueue8418(quote, stable9105)
                }
                else com.lifecyclebot.engine.truth.OnChainDepth8038.requestMints8543(listOf(quote), 60_000L)
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            synchronized(parentIndexAttempts) { parentIndexAttempts.remove(quote, now) }
        }
    }

    /** Pure: the PumpSwap swaps in one transaction's logs, each with the pool it executed on. */
    internal fun swapsInLogs8307(logs: List<String>, alreadyOwned: Boolean = false): List<PumpSwapEvent8191> {
        if (BoostEvents9857.boostTx9857(logs)) return emptyList()   // V5.0.9861 (R402): a boost buy is never a buyer's print
        val out = ArrayList<PumpSwapEvent8191>(2)
        val owned by lazy { SolanaSwapEvidence8506.ownedLogs(logs)[ChainLaunchFeed8179.PUMPSWAP_AMM_8179].orEmpty().toHashSet() }
        for (line in logs) {
            if (!line.startsWith("Program data: ")) continue
            val b = try { java.util.Base64.getDecoder().decode(line.substring(14).trim()) } catch (_: Throwable) { continue }
            val ev = PumpSwapEvents8191.decode8191(b) ?: continue
            if (!realPool8307(ev.pool)) continue
            val quote = quoteForPool9100(ev.pool)
            if (quote != null && quote != ChainLaunchFeed8179.WSOL_8179 && !alreadyOwned && line !in owned) continue
            out.add(ev)
        }
        return out
    }

    /** Preserve executed events while the pool's base/quote identity is being fetched, with bounded memory and age. */
    private fun bufferUnknownPool8751(ev: PumpSwapEvent8191, sig: String, nowMs: Long) {
        if (!(ev.sol.isFinite() && ev.sol > 0.0 && ev.tokens.isFinite() && ev.tokens > 0.0)) return
        synchronized(unknownPoolLock8751) {
            val q = unknownPoolPrints8751.getOrPut(ev.pool) { ArrayDeque() }
            while (q.isNotEmpty() && nowMs - q.first().receivedMs > UNKNOWN_POOL_TTL_MS_8751) q.removeFirst()
            if (sig.isNotBlank() && q.any { it.sig == sig && it.ev.isBuy == ev.isBuy }) return
            q.addLast(UnknownPrint8751(ev, sig, nowMs))
            unknownBuffered8751.incrementAndGet()
            while (q.size > UNKNOWN_POOL_PRINT_MAX_8751) { q.removeFirst(); unknownEvicted8751.incrementAndGet() }
            while (unknownPoolPrints8751.size > UNKNOWN_POOL_BUFFER_MAX_8751) {
                val eldest = unknownPoolPrints8751.keys.iterator().next()
                unknownEvicted8751.addAndGet(unknownPoolPrints8751.remove(eldest)?.size?.toLong() ?: 0L)
            }
        }
    }

    /** Only a verified WSOL-quoted PumpSwap pool may claim these historical signed swaps. */
    private fun replayUnknownPool8751(pool: String, mint: String, nowMs: Long) {
        val saved = synchronized(unknownPoolLock8751) { unknownPoolPrints8751.remove(pool)?.toList() ?: emptyList() }
        for (p in saved) {
            if (nowMs - p.receivedMs !in 0L..UNKNOWN_POOL_TTL_MS_8751) continue
            try {
                val ev = p.ev
                if (com.lifecyclebot.engine.truth.TradeTape8100.note8285(
                        mint, ev.sol / ev.tokens, ev.sol, ev.tokens, ev.isBuy,
                        com.lifecyclebot.engine.truth.TradeTape8100.SRC_HELIUS_8169,
                        pool = pool, signature = p.sig, eventMs = eventMs8307(ev.tsSec, p.receivedMs),
                        recvMs = p.receivedMs, wallet = ev.user, historyOnly8751 = true,
                        moved9754 = ev.moved9754,
                    )) unknownReplayed8751.incrementAndGet()
            } catch (_: Throwable) { /* a bad historical print cannot block new swaps */ }
        }
    }

    /**
     * ChainLaunchFeed8179 (PumpSwap program stream, a notification that was not a pool creation): tape each swap on a pool
     * whose mint is known. Returns the prints taped. Never throws.
     */
    fun onProgramLogs8307(signature: String, logs: List<String>, nowMs: Long = System.currentTimeMillis()): Int = try {
        var n = 0
        for (ev in swapsInLogs8307(logs)) {
            programSwaps.incrementAndGet()
            val mint = mintForPool8307(ev.pool)
            if (mint == null) {
                bufferUnknownPool8751(ev, signature, nowMs)
                programUnknownPool.incrementAndGet(); PumpSwapPools8750.resolve8750(ev.pool); continue
            }   // V5.0.8750 read the pool's coin from chain
            val priced = pricedSwap9100(ev, nowMs) ?: continue
            if (!(priced.sol > 0.0 && priced.tokens > 0.0)) continue
            if (com.lifecyclebot.engine.truth.TradeTape8100.note8285(
                    mint, priced.sol / priced.tokens, priced.sol, priced.tokens, ev.isBuy, com.lifecyclebot.engine.truth.TradeTape8100.SRC_HELIUS_8169,
                    pool = ev.pool, signature = signature, eventMs = eventMs8307(ev.tsSec, nowMs), recvMs = nowMs,
                    wallet = ev.user,
                    moved9754 = priced.moved9754,
                )) { n++; programTaped.incrementAndGet() }
        }
        n
    } catch (_: Throwable) { 0 }

    /** Pure: [mints] with those PumpPortal cannot stream (migrated, PumpSwap refused) first; order otherwise kept. */
    fun migratedFirst8307(mints: List<String>, needsHelius: (String) -> Boolean): List<String> {
        val first = mints.filter { try { needsHelius(it) } catch (_: Throwable) { false } }
        if (first.isEmpty()) return mints
        focusPromoted.addAndGet(first.size.toLong())
        return first + mints.filter { it !in first }
    }

    /** The Helius focus order: a migrated coin PumpPortal refuses PumpSwap data for, and (8734) any non-pump.fun coin PumpPortal cannot stream at all, gets a Helius slot first. */
    fun migratedFirst8307(mints: List<String>): List<String> =
        migratedFirst8307(mints) { (PumpFunWS.pumpSwapMint8307(it) && !PumpFunWS.tradeStreamCoversMint8136(it)) || !com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(it.trim()) }

    // ── V5.0.8307 §ONE_PARSED_STREAM_FOR_THE_COINS_THAT_MATTER (owner: "use all the data Helius is sending, don't go stupid") ──
    //
    // HeliusEnhancedWS already holds the plan's Enhanced socket (transactionSubscribe, jsonParsed, full transactions) for
    // whale wallets. A second, bounded subscription on that same socket includes the MINTS of held and near-decision coins
    // ([tapeSet8307]): every swap of those coins — bonding curve or PumpSwap, any router — arrives parsed, and its pump.fun
    // TradeEvent / PumpSwap Buy/SellEvent lines are decoded here onto TradeTape8100 (source helius, pool, signature, side,
    // SOL, token size, event time). The width follows a byte governor ([tapeWidth8307]): over ~3 MB/min it halves, under
    // ~0.4 MB/min it grows back to [TAPE_MAX_8307]; past the day's Helius pace only held coins stay. Nothing is inferred.
    // V5.0.8317 — 8314: any minute over 1 MB halved the width down to 2, so the tape covered two coins (swaps missing
    // tape8100:STALE 2,491). Floor 6, halve only past 3 MB/min; overBudget8066 still keeps held coins only.
    const val TAPE_MAX_8307 = 12
    private const val TAPE_MIN_8307 = 6
    private const val TAPE_HIGH_BYTES_PER_MIN_8307 = 3_145_728L
    private const val TAPE_LOW_BYTES_PER_MIN_8307 = 400_000L

    private val tapeBytesMinute = AtomicLong(0)
    @Volatile private var tapeMinute = 0L
    @Volatile private var tapeWidth = TAPE_MAX_8307
    private val enhancedTx = AtomicLong(0)
    private val enhancedPrints = AtomicLong(0)
    private val enhancedCurvePrints = AtomicLong(0)
    private val enhancedAmmPrints = AtomicLong(0)
    private val enhancedNoSwap = AtomicLong(0)
    private val balancePrints8734 = AtomicLong(0)
    private val enhancedUnattributed = AtomicLong(0)
    private val enhancedFailedTx = AtomicLong(0)
    private val eventsThisMinute = AtomicLong(0)
    @Volatile private var eventsLastMinute = 0L

    /** Pure: the next tape width after a minute that delivered [bytes] at [width] (min [TAPE_MIN_8307], max [TAPE_MAX_8307]). */
    internal fun nextTapeWidth8307(width: Int, bytes: Long, high: Long = TAPE_HIGH_BYTES_PER_MIN_8307,
                                   max: Int = TAPE_MAX_8307): Int {
        val low = high * TAPE_LOW_BYTES_PER_MIN_8307 / TAPE_HIGH_BYTES_PER_MIN_8307
        return when {
            bytes > high -> (width / 2).coerceAtLeast(TAPE_MIN_8307)
            bytes < low -> (width + 2).coerceAtMost(max)
            else -> width.coerceIn(TAPE_MIN_8307, max)
        }
    }

    /**
     * V5.0.8734 — the owner's plan (85M credits a month) pays for a wider parsed stream: its byte mark is the plan's
     * [TAPE_SHARE_8734] of the day's credits in websocket bytes (never under the old 3 MB), and a plan above that mark
     * may include up to [TAPE_PLAN_MAX_8734] coins. Pure.
     */
    internal fun tapeHighBytes8734(dailyCredits: Double): Long =
        maxOf(TAPE_HIGH_BYTES_PER_MIN_8307, HeliusCurveTape8354.highBytesPerMin8731(dailyCredits, TAPE_SHARE_8734))

    internal fun tapeMax8734(high: Long): Int = if (high > TAPE_HIGH_BYTES_PER_MIN_8307) TAPE_PLAN_MAX_8734 else TAPE_MAX_8307

    private const val TAPE_SHARE_8734 = 0.20
    private const val TAPE_PLAN_MAX_8734 = 30

    /** HeliusEnhancedWS: bytes of one tape-subscription frame (the byte governor's clock). */
    fun noteTapeBytes8307(bytes: Int, nowMs: Long = System.currentTimeMillis()) {
        val minute = nowMs / 60_000L
        if (minute != tapeMinute) synchronized(this) {
            if (minute != tapeMinute) {
                val high8734 = tapeHighBytes8734(try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.DAILY_BUDGET_CREDITS } catch (_: Throwable) { 0.0 })
                tapeWidth = nextTapeWidth8307(tapeWidth, tapeBytesMinute.getAndSet(0L), high8734, tapeMax8734(high8734))
                eventsLastMinute = eventsThisMinute.getAndSet(0L)
                tapeMinute = minute
            }
        }
        tapeBytesMinute.addAndGet(bytes.toLong())
    }

    fun tapeWidth8307(): Int = tapeWidth

    /**
     * Pure: the mints the parsed stream includes — held first (always, never cut), then near-decision coins (migrated
     * first: PumpPortal cannot stream them), up to [width]; past the day's pace ([overBudget]) held only.
     */
    fun tapeSet8307(held: Collection<String>, near: List<String>, width: Int, overBudget: Boolean): List<String> {
        val out = LinkedHashSet<String>()
        held.filter { HeliusSolanaScope7819.isSolanaMint7819(it) }.forEach { out.add(it) }
        if (!overBudget) for (m in near) {
            if (out.size >= maxOf(width, held.size)) break
            if (HeliusSolanaScope7819.isSolanaMint7819(m)) out.add(m)
        }
        return out.toList()
    }

    // V5.0.9728 — 7,912 of the 10,003 transactions this stream brought in 16 minutes (166 MB, report of 25 Dec) held no trade of the
    //    coin they were asked for. Each coin's own yield is counted; one whose stream brings none is rested, then asked again.
    private class Yield9728 { var frames = 0; var prints = 0 }
    private val yield9728 = java.util.concurrent.ConcurrentHashMap<String, Yield9728>()
    private val restUntil9728 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val rested9728 = java.util.concurrent.atomic.AtomicLong(0L)
    internal const val REST_MS_9728 = 30L * 60_000L

    /** One transaction naming [mint] arrived; [printed] = it held a trade of it. */
    internal fun noteYield9728(mint: String, printed: Boolean, nowMs: Long) {
        if (yield9728.size > 256) yield9728.clear()
        val y = yield9728.computeIfAbsent(mint) { Yield9728() }
        val spent = synchronized(y) { y.frames++; if (printed) y.prints++; heliusStreamLowYield8191(y.frames, y.prints, 0L) }
        if (!spent) return
        yield9728.remove(mint)
        restUntil9728.entries.removeIf { nowMs >= it.value }
        if (restUntil9728.put(mint, nowMs + REST_MS_9728) == null) rested9728.incrementAndGet()
    }

    /** Is the parsed stream worth opening for [mint]? Not while its own last one brought nothing. Held coins are never asked this. */
    fun worthStreaming9728(mint: String, nowMs: Long): Boolean = nowMs >= (restUntil9728[mint] ?: 0L)

    /** Pure: the one included mint a transaction touched (null when none or several: never guessed). */
    internal fun attributeMint8307(present: Collection<String>, included: Set<String>): String? {
        val hit = present.filter { it in included }.distinct()
        return if (hit.size == 1) hit[0] else null
    }

    private fun keysOf8307(msg: org.json.JSONObject?): List<String> {
        val arr = msg?.optJSONArray("accountKeys") ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) when (val k = arr.opt(i)) {
            is org.json.JSONObject -> k.optString("pubkey", "").takeIf { it.isNotBlank() }?.let { out.add(it) }
            is String -> if (k.isNotBlank()) out.add(k)
        }
        return out
    }

    /**
     * HeliusEnhancedWS (tape subscription): one parsed transaction that touched an included mint. Decodes its pump.fun
     * TradeEvent and PumpSwap Buy/SellEvent log lines onto the tape. Returns the prints taped. Never throws.
     */
    fun onEnhancedTx8307(result: org.json.JSONObject, included: Set<String>, nowMs: Long = System.currentTimeMillis()): Int = try {
        enhancedTx.incrementAndGet()
        val sig = result.optString("signature", "")
        val wrapper = result.optJSONObject("transaction")
        val meta = wrapper?.optJSONObject("meta") ?: result.optJSONObject("meta")
        val msg = wrapper?.optJSONObject("transaction")?.optJSONObject("message") ?: wrapper?.optJSONObject("message")
        val err = meta?.opt("err")
        if (meta == null || sig.isBlank() || (err != null && err != org.json.JSONObject.NULL)) { enhancedFailedTx.incrementAndGet(); 0 }
        else {
            val logsArr = meta.optJSONArray("logMessages")
            val logs = ArrayList<String>(logsArr?.length() ?: 0)
            if (logsArr != null) for (i in 0 until logsArr.length()) logs.add(logsArr.optString(i, ""))
            var n = 0
            // pump.fun bonding curve: the event names its mint.
            for (line in logs) {
                val ev = com.lifecyclebot.network.ChainLaunchFeed8179.decodeTradeEventLine8179(line) ?: continue
                if (ev.mint !in included || !(ev.sol > 0.0 && ev.tokens > 0.0)) continue
                if (com.lifecyclebot.engine.truth.TradeTape8100.note8285(
                        ev.mint, ev.sol / ev.tokens, ev.sol, ev.tokens, ev.isBuy, com.lifecyclebot.engine.truth.TradeTape8100.SRC_HELIUS_8169,
                        pool = com.lifecyclebot.engine.truth.TradeTape8100.VENUE_CURVE_8285, signature = sig,
                        eventMs = eventMs8307(ev.timestampSec, nowMs), recvMs = nowMs,
                        wallet = ev.user,
                    )) { n++; enhancedCurvePrints.incrementAndGet() }
            }
            // PumpSwap: the event names its pool, never its coin. V5.0.8801 — the coin is the one chain proved for that pool;
            // an unproven pool's swaps wait (bounded) while chain is asked, and replay once it answers. Never guessed.
            val amm = swapsInLogs8307(logs)
            if (amm.isNotEmpty()) {
                for (ev in amm) {
                    val mint = mintForPool8307(ev.pool)
                    if (mint == null) {
                        bufferUnknownPool8751(ev, sig, nowMs)
                        enhancedUnattributed.incrementAndGet(); PumpSwapPools8750.resolve8750(ev.pool); continue
                    }
                    if (mint !in included) continue
                    val priced = pricedSwap9100(ev, nowMs) ?: continue
                    if (com.lifecyclebot.engine.truth.TradeTape8100.note8285(
                            mint, priced.sol / priced.tokens, priced.sol, priced.tokens, ev.isBuy, com.lifecyclebot.engine.truth.TradeTape8100.SRC_HELIUS_8169,
                            pool = ev.pool, signature = sig, eventMs = eventMs8307(ev.tsSec, nowMs), recvMs = nowMs,
                            wallet = ev.user,
                            moved9754 = priced.moved9754,
                        )) { n++; enhancedAmmPrints.incrementAndGet() }
                }
            }
            // V5.0.8734 — any other venue: the pool's own vault moves (PoolBalanceSwap8734), one pool or no print.
            if (n == 0 && amm.isEmpty()) {
                val mint8734 = attributeMint8307(PoolBalanceSwap8734.mintsOf8734(meta), included)
                val signer8734 = keysOf8307(msg).firstOrNull().orEmpty()
                val sw: PoolBalanceSwap8734.Swap8734? = mint8734?.let { PoolBalanceSwap8734.swapOf8734(meta, it, signer8734) }
                if (mint8734 != null && sw != null && com.lifecyclebot.engine.truth.TradeTape8100.note8285(
                        mint8734, sw.priceSol, sw.sol, sw.tokens, sw.isBuy, com.lifecyclebot.engine.truth.TradeTape8100.SRC_HELIUS_8169,
                        pool = "", signature = sig, recvMs = nowMs, wallet = signer8734,
                    )) { n++; balancePrints8734.incrementAndGet() }
            }
            if (n == 0 && amm.isEmpty()) enhancedNoSwap.incrementAndGet()
            for (m in PoolBalanceSwap8734.mintsOf8734(meta)) if (m in included) noteYield9728(m, n > 0 || amm.isNotEmpty(), nowMs)   // V5.0.9728
            enhancedPrints.addAndGet(n.toLong())
            eventsThisMinute.addAndGet(n.toLong())
            n
        }
    } catch (_: Throwable) { 0 }

    /**
     * helius8307[...]: what the paid plan delivers and what reaches the features — Enhanced WS capability and subscriptions,
     * parsed-stream prints per minute, per-mint PumpSwap decodes, the program stream's taped / unknown-pool swaps, DAS
     * authority reads, and today's credits with the projected day.
     */
    private fun heliusLine8307(nowMs: Long = System.currentTimeMillis()): String {
        val today = try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.creditsToday7888(nowMs) } catch (_: Throwable) { 0.0 }
        val f = (nowMs % 86_400_000L) / 86_400_000.0
        val projected = if (f > 0.01) today / f else today
        return "helius8307[capabilities{${try { HeliusEnhancedWS.capabilityLine8307() } catch (_: Throwable) { "-" }}} " +
            "tape{width=$tapeWidth tx=${enhancedTx.get()} prints=${enhancedPrints.get()} curve=${enhancedCurvePrints.get()} " +
            "amm=${enhancedAmmPrints.get()} anyDex8734=${balancePrints8734.get()} printsLastMin=$eventsLastMinute noSwap=${enhancedNoSwap.get()} rested9728=${rested9728.get()} " +
            "unattributed=${enhancedUnattributed.get()} failedTx=${enhancedFailedTx.get()}} " +
            "das{${try { HeliusDasAuthority8307.line8307() } catch (_: Throwable) { "-" }} tapeMintsWithFacts=${dasFacts8307()}} tapeBudget8399=${tapeBudget8399()} " +
            "credits{today=${"%.0f".format(today)} projectedDay=${"%.0f".format(projected)}}]"
    }

    @Volatile private var lastTapeSet8307: List<String> = emptyList()

    /** DataOrchestrator: the set the parsed stream was last asked for (for the report). */
    internal fun validatorWatch8506(): List<String> = lastTapeSet8307.toList()

    fun noteTapeSet8307(set: List<String>, budget8399: String = "OK") { lastTapeSet8307 = set; tapeBudget8399 = budget8399 }
    @Volatile private var tapeBudget8399: String = "OK"
    /** V5.0.8399 — the budget state the last tape set was built under (report). */
    fun tapeBudget8399(): String = tapeBudget8399

    private fun dasFacts8307(): String {
        val s = lastTapeSet8307
        return "${s.count { HeliusDasAuthority8307.peek8307(it) != null }}/${s.size}"
    }

    fun statusLine8307(): String =
        "pumpSwapTape8307[decodedPerMint=${decoded.get()} pooledPrints=${joined.get()} programSwaps=${programSwaps.get()} " +
            "programTaped=${programTaped.get()} unknownPool=${programUnknownPool.get()} knownPools=${poolMint.size} hints8801=${poolHints8801.get()} hintConflicts8801=${poolHintConflicts8801.get()} ${PumpSwapPools8750.statusLine8750()} " +
            "unknownBuffer{pools=${synchronized(unknownPoolLock8751) { unknownPoolPrints8751.size }},saved=${unknownBuffered8751.get()},replayed=${unknownReplayed8751.get()},evicted=${unknownEvicted8751.get()}} " +
            "focusPromoted=${focusPromoted.get()} canonicalPairs9105=${canonical9105.size} stableQuoteMarkets9105=${stableOnly9105.size} stableMarketAsks9105=${stableMarketAsks9105.get()} ${pairedLine9515()}] " + heliusLine8307()

    internal fun clearForTest8307() {
        bySig.clear(); poolMint.clear(); provenMints8801.clear(); poolHints8801.set(0); poolHintConflicts8801.set(0); decoded.set(0); joined.set(0); programSwaps.set(0); programTaped.set(0)
        programUnknownPool.set(0); focusPromoted.set(0)
        canonical9105.clear(); stableOnly9105.clear(); stableMarketAsks9105.set(0)
        unknownBuffered8751.set(0); unknownReplayed8751.set(0); unknownEvicted8751.set(0)
        synchronized(unknownPoolLock8751) { unknownPoolPrints8751.clear() }
        rateBy9515.clear(); pairedBuffered9515.set(0); pairedReplayed9515.set(0); pairedExpired9515.set(0); pairedSweptAt9515 = 0L
        synchronized(pairedLock9515) { pairedPrints9515.clear() }
    }
}
