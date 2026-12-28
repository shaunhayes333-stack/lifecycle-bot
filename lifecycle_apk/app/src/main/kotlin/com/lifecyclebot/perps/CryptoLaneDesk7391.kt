package com.lifecyclebot.perps

import com.lifecyclebot.data.Candle
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.LaneEntryContract6342
import com.lifecyclebot.engine.ModeRouter
import com.lifecyclebot.engine.MovementPatternSignal
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.ToolkitSignalSheet
import com.lifecyclebot.engine.truth.TapeCandles9291
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.7391 — crypto trades through the meme desk.
 *
 * Operator: "crypto needs the same lanes, trading tools, signals, specialists as
 * the meme trader." Crypto already called five meme specialists, but with an
 * untrusted market cap zeroed, no candles and no lane election, so almost every
 * token fell through as CRYPTO_BRAIN_NO_ACTIONABLE_SIGNAL_7244.
 *
 * This desk presents a crypto token to the meme machinery as a TokenState:
 *  - a per-identity price series recorded only for independently dated price
 *    observations (one candle per >= 20 s),
 *    marked synthetic because it carries no per-candle volume, so the pattern
 *    tools read price structure and keep volume patterns neutral (as 5.0.7389
 *    does for memes);
 *  - ModeRouter.classify, ToolkitSignalSheet.build (desk hypotheses per lane) and
 *    MovementPatternSignal.from, exactly as the meme cycle reads them;
 *  - the meme election rule: lane identity eligibility, the strongest desk owns
 *    the token, and CORE (the ensemble lane) owns it when two or more lanes rate
 *    it >= 45 and none clearly leads (a lane at >= 75 keeps it).
 *
 * The elected lane rides on the signal as a "LANE7391=<lane>" reason, which the
 * position keeps, so exits and learning read the same lane.
 */
object CryptoLaneDesk7391 {

    /** Lanes a crypto asset can be elected to. Launch-only and retired buyers are excluded. */
    private val CRYPTO_DESK_LANES = setOf(
        "CORE", "EXPRESS", "DIP_HUNTER", "TREASURY", "CASHGEN", "QUALITY", "BLUECHIP", "SHITCOIN", "MOONSHOT",
    )
    const val LANE_REASON_PREFIX = "LANE7391="

    /**
     * The cashflow desks are two distinct owners. Older crypto qualification silently
     * rewrote CASHGEN to TREASURY before de-duplication, so a winning CASHGEN setup
     * could never be elected under its own identity or labelled to its own learner.
     * Keep one hypothesis per exact desk; the canonical execution arbiter still
     * chooses only one owner for an asset.
     */
    internal fun rankedHypotheses8851(hypotheses: Collection<ToolkitSignalSheet.DeskHypothesis>,
                                     eligible: (String) -> Boolean): List<ToolkitSignalSheet.DeskHypothesis> =
        hypotheses.filter { it.lane.uppercase() in CRYPTO_DESK_LANES }
            .filter { eligible(it.lane) }
            .filter { !it.lane.equals("CORE", true) }
            .sortedByDescending { it.conviction }
            .distinctBy { it.lane.uppercase() }

    /** Separate cashflow owners share a brain family and cannot fabricate two independent CORE votes. */
    internal fun independentVoters8851(ranked: List<ToolkitSignalSheet.DeskHypothesis>) =
        ranked.filter { it.conviction >= 45.0 }.distinctBy {
            if (it.lane.uppercase() in setOf("CASHGEN", "TREASURY")) "CASHFLOW" else it.lane.uppercase()
        }

    /**
     * The signal's specialist owns its lane; the top-scoring desk owns only its
     * own setup. Never stamp e.g. a SHITCOIN signal with a winning CASHGEN
     * hypothesis's setup, which then becomes a false learning/phase label.
     * Missing same-lane evidence remains unnamed, not fabricated.
     */
    internal fun evidencedSignalReason8851(
        signalLane: String, topDesk: Election, qualifiedDesks: List<Election>,
    ): String {
        val lane = signalLane.uppercase()
        val matching = qualifiedDesks.firstOrNull { it.lane.equals(lane, ignoreCase = true) }
        val setup = matching?.setup?.takeIf { it.isNotBlank() }?.let { " setup=$it" }.orEmpty()
        val movement = matching?.movementPattern ?: topDesk.movementPattern
        return "${LANE_REASON_PREFIX}$lane desk=${topDesk.lane.ifBlank { "NONE" }}$setup move=$movement"
    }

    /** V5.0.8849: read the setup actually elected by the meme desk, not an
     * inferred quality grade from the score. Static CryptoBrain signals have
     * no desk evidence and rightly leave their entry phase unknown. */
    fun observedSetup8849(reasons: List<String>): String? {
        val handoff = reasons.firstOrNull { it.startsWith(LANE_REASON_PREFIX) } ?: return null
        val setup = handoff.substringAfter(" setup=", "").substringBefore(' ').trim().uppercase()
        return setup.takeIf { it.isNotEmpty() && it.length <= 48 && it.all { ch -> ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' } }
    }

    data class Election(
        val lane: String,
        val conviction: Double,
        val setup: String,
        val movementPattern: String,
        val voters: Int,
    )

    private const val MAX_CANDLES = 120
    private const val MIN_CANDLE_SPACING_MS = 20_000L
    private const val MAX_TRACKED = 6_000
    private val series = ConcurrentHashMap<String, ArrayDeque<Candle>>()
    private val lastObservedAt8832 = ConcurrentHashMap<String, Long>()

    private const val SOL_MINT_9865 = "So11111111111111111111111111111111111111112"
    private const val MIN_9865 = 60_000L
    private data class Pool9865(val pool: String, val quote: String)
    private val pools9865 = ConcurrentHashMap<String, Pool9865>()
    private data class Local9865(val pool: Pool9865, val asOf: Long, val bars: List<TapeCandles9291.Bar>)
    private val local9865 = object : LinkedHashMap<String, Local9865>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Local9865>?): Boolean = size > 128
    }
    private var requestMinute9865 = -1L
    private var requests9865 = 0
    private val requested9865 = HashSet<String>()

    /** Exact Solana pool, not a ticker, not another chain, not another quote currency. */
    internal fun localPoolEligible9865(identity: String, pool: String, quote: String): Boolean =
        identity.startsWith("solana|") && DynamicAltTokenRegistry.solanaMintOf8866(identity) != null &&
            DynamicAltTokenRegistry.solanaMintOf8866(pool) == pool && quote == SOL_MINT_9865

    /** Closed, contiguous executed minutes from this exact pool and known by the candidate price clock.
     * Quiet witness bars are valid for other readers but do not count as independent crypto observations. */
    internal fun localBars9865(rows: List<TapeCandles9291.Bar>, pool: String, asOf: Long): List<TapeCandles9291.Bar> {
        if (asOf <= MIN_9865 || pool.isBlank()) return emptyList()
        val end = asOf / MIN_9865 * MIN_9865
        val ordered = rows.filter { it.venue == pool && it.at in (end - 12L * MIN_9865)..(end - MIN_9865) &&
            it.volumeSol.isFinite() && it.volumeSol > 0.0 && it.volumeUsd.isFinite() && it.volumeUsd > 0.0 &&
            it.open.isFinite() && it.open > 0.0 && it.close.isFinite() && it.close > 0.0 &&
            it.low.isFinite() && it.low > 0.0 && it.high.isFinite() &&
            it.low <= minOf(it.open, it.close) && it.high >= maxOf(it.open, it.close) }
            .sortedBy { it.at }
        val last = ordered.lastOrNull() ?: return emptyList()
        if (end - last.at > 2L * MIN_9865) return emptyList()
        val first = (1 until ordered.size).lastOrNull { ordered[it].at - ordered[it - 1].at != MIN_9865 } ?: 0
        return ordered.drop(first).takeIf { it.size >= 4 } ?: emptyList()
    }

    /** Uses the existing local SQLite worker, bounded independently of the scanner. No provider request. */
    internal fun requestLocal9865(identity: String, pool: String, quote: String, now: Long, asOf: Long) {
        if (asOf <= 0L || asOf > now || !localPoolEligible9865(identity, pool, quote)) return
        val expected = Pool9865(pool, quote)
        synchronized(local9865) {
            val minute = now / MIN_9865
            if (requestMinute9865 != minute) { requestMinute9865 = minute; requests9865 = 0; requested9865.clear() }
            if (requests9865 >= 8 || !requested9865.add(identity)) return
            requests9865++
        }
        val mint = DynamicAltTokenRegistry.solanaMintOf8866(identity) ?: return
        TapeCandles9291.request(mint, crypto9865 = true, asOf9865 = asOf) { rows ->
            if (pools9865[identity] != expected) return@request
            synchronized(local9865) { local9865[identity] = Local9865(expected, asOf, rows) }
        }
    }


    /**
     * V5.0.8832: a registry scan is not a market print. The prior method
     * stamped System.currentTimeMillis() onto the same cached Dex price every
     * scan, manufacturing four-candle bases, pullbacks and breakouts. Accept
     * only a fresh source observation newer than the last dated price. Never
     * promote an unclocked metadata refresh into price history.
     */
    fun recordTick(
        identity: String, priceUsd: Double, marketCapUsd: Double, volume24h: Double,
        buys24h: Int, sells24h: Int, observedAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        pairAddress9865: String = "", quoteAddress9865: String = "",
    ) {
        if (identity.isBlank() || !priceUsd.isFinite() || priceUsd <= 0.0 ||
            observedAtMs <= 0L || nowMs - observedAtMs !in 0L..120_000L) return
        if (series.size > MAX_TRACKED) {
            series.clear()
            lastObservedAt8832.clear()
            pools9865.clear()
            synchronized(local9865) { local9865.clear() }
        }
        val q = series.getOrPut(identity) { ArrayDeque(MAX_CANDLES) }
        synchronized(q) {
            val last = q.lastOrNull()
            if (observedAtMs <= (lastObservedAt8832[identity] ?: last?.ts ?: 0L)) return
            val pool = Pool9865(pairAddress9865, quoteAddress9865)
            val previous = pools9865.put(identity, pool)
            if (previous != null && previous != pool) {
                q.clear()
                synchronized(local9865) { local9865.remove(identity) }
            }
            val lastInPool = q.lastOrNull()
            lastObservedAt8832[identity] = observedAtMs
            if (lastInPool != null && observedAtMs - lastInPool.ts < MIN_CANDLE_SPACING_MS) {
                // A fixed bucket start prevents fast prints moving the 20 s
                // window forever. The last observation clock is separate.
                q.removeLast()
                q.addLast(lastInPool.copy(
                    priceUsd = priceUsd,
                    highUsd = maxOf(lastInPool.highUsd, priceUsd),
                    lowUsd = if (lastInPool.lowUsd > 0.0) minOf(lastInPool.lowUsd, priceUsd) else priceUsd,
                ))
                return
            }
            q.addLast(Candle(
                ts = observedAtMs, priceUsd = priceUsd, marketCap = marketCapUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                volumeH1 = 0.0, volume24h = volume24h.takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                buys24h = buys24h, sells24h = sells24h,
                highUsd = priceUsd, lowUsd = priceUsd, openUsd = priceUsd,
                synthetic = true,
            ))
            while (q.size > MAX_CANDLES) q.removeFirst()
        }
    }

    /** Recent price series for [identity] (oldest first). */
    fun prices(identity: String): List<Double> =
        observedCandles8834(identity).map { it.priceUsd }

    /**
     * V5.0.8834 — the canonical cross-asset gate must judge the SAME dated
     * price history that qualified the crypto desk. A scanner refresh is not
     * a candle; recordTick already enforces source timestamps and spacing.
     * Return a snapshot, never a mutable reference to the resident deque.
     */
    internal fun observedCandles8834(identity: String, asOf: Long = lastObservedAt8832[identity] ?: 0L): List<Candle> {
        val poll = series[identity]?.let { q -> synchronized(q) { q.filter { it.ts in 1L..asOf } } } ?: emptyList()
        // Preserve the existing fast 20-second desk after it has its required observations.
        if (poll.size >= 4) return poll
        val pool = pools9865[identity] ?: return poll
        val cached = synchronized(local9865) { local9865[identity] } ?: return poll
        if (cached.pool != pool || cached.asOf > asOf) return poll
        val bars = localBars9865(cached.bars, pool.pool, asOf)
        if (bars.isEmpty()) return poll
        // A same-pool current observed mark may follow the closed minutes; it is
        // still synthetic price-only, never merged into chain OHLCV or trade counts.
        val tail = poll.filter { it.ts >= bars.last().at + MIN_9865 }
        if (tail.isEmpty()) return poll
        return bars.map { it.candle() } + tail
    }

    /** The crypto token as the meme desk reads a token. */
    fun tokenState(
        identity: String, symbol: String, name: String, priceUsd: Double, marketCapUsd: Double,
        liquidityUsd: Double, buyPressurePct: Double, source: String, ageHours: Double,
        brainScore: Int, brainConfidence: Int,
        priceObservedAtMs8372: Long = 0L,
        buyPressureObservedAtMs8832: Long = 0L,
        change5mObservedAtMs8832: Long = 0L,
        volume5mUsd8832: Double? = null,
        change5mPct8832: Double? = null,
    ): TokenState {
        val ts = TokenState(mint = identity, symbol = symbol, name = name)
        ts.lastPrice = priceUsd
        ts.lastPriceSource = com.lifecyclebot.engine.NativeDecisionEnrollment8372.CRYPTO_DESK_PRICE_SOURCE
        ts.lastPriceUpdate = com.lifecyclebot.engine.NativeDecisionEnrollment8372.observedPriceAt(
            priceUsd, priceUsd, priceObservedAtMs8372, System.currentTimeMillis())
        ts.lastMcap = marketCapUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        ts.lastLiquidityUsd = liquidityUsd.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        ts.lastBuyPressurePct = buyPressurePct.takeIf { it.isFinite() } ?: 50.0
        ts.buyPressureObservedAtMs8084 = buyPressureObservedAtMs8832.takeIf {
            System.currentTimeMillis() - it in 0L..120_000L
        } ?: 0L
        ts.tokenMap.volume5mUsd = volume5mUsd8832?.takeIf { it.isFinite() && it >= 0.0 }
        ts.lastPriceChange5m = change5mPct8832?.takeIf { it.isFinite() } ?: 0.0
        ts.priceChangeObservedAtMs8084 = if (change5mPct8832 != null)
            change5mObservedAtMs8832.takeIf { System.currentTimeMillis() - it in 0L..120_000L } ?: 0L
        else 0L
        ts.source = source
        // CryptoBrain is this asset's scorer, as V3 is the meme scorer.
        ts.entryScore = brainScore.toDouble().coerceIn(0.0, 100.0)
        ts.lastV3Score = brainScore.coerceIn(0, 100)
        ts.lastV3Confidence = brainConfidence.coerceIn(0, 100)
        if (ageHours.isFinite() && ageHours in 0.0..9_000.0) {
            ts.addedToWatchlistAt = System.currentTimeMillis() - (ageHours * 3_600_000.0).toLong()
        }
        ts.history.addAll(observedCandles8834(identity, ts.lastPriceUpdate))
        return ts
    }

    /**
     * V5.0.7803 — return EVERY currently-qualified crypto desk overlay.
     *
     * Crypto may reuse meme specialist intelligence, but qualification no longer
     * collapses immediately to one owner. Each overlay remains resident as
     * DESK_<lane> in CryptoStrategyCandidateBooks7803 until execution readiness.
     */
    internal fun qualifyAll7803(ts: TokenState): List<Election> {
        return try {
            val cls = ModeRouter.classify(ts)
            val sheet = ToolkitSignalSheet.build(ts, cls)
            val move = try { MovementPatternSignal.from(ts).pattern } catch (_: Throwable) { "" }
            // Keep the live asset/lane eligibility veto at the desk boundary;
            // the pure ranker also accepts a predicate for isolated tests.
            val eligibleDesks = sheet.deskHypotheses.values.filter {
                LaneEntryContract6342.isLaneIdentityEligible7252(ts, it.lane)
            }
            val ranked = rankedHypotheses8851(eligibleDesks) { true }

            val voters = independentVoters8851(ranked)
            val out = ranked.map { h ->
                Election(h.lane.uppercase(), h.conviction, h.setup.name, move, voters.size)
            }.toMutableList()

            val strongest = voters.firstOrNull()
            val second = voters.getOrNull(1)
            val coreFit = strongest != null && second != null && voters.size >= 2 &&
                strongest.conviction < 75.0 &&
                (strongest.conviction - second.conviction <= 10.0 || strongest.conviction < 65.0) &&
                LaneEntryContract6342.isLaneIdentityEligible7252(ts, "CORE")
            if (coreFit) {
                out += Election("CORE", voters.map { it.conviction }.average(), strongest!!.setup.name, move, voters.size)
            }
            out.sortedByDescending { it.conviction }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Compatibility read for surfaces still expecting one desk label. This is
     * not execution authority after 7803; executable arbitration is deferred.
     */
    internal fun elect(ts: TokenState): Election {
        val all = qualifyAll7803(ts)
        val election = all.maxByOrNull { it.conviction } ?: Election("", 0.0, "", "", 0)
        try { PipelineHealthCollector.labelInc("CRYPTO_DESK_ELECTED_7391_${election.lane.ifBlank { "NONE" }}") } catch (_: Throwable) {}
        return election
    }

    /** Desk lane stamped on a signal/position, or "" when none. */
    fun laneFromReasons(reasons: List<String>): String =
        reasons.firstOrNull { it.startsWith(LANE_REASON_PREFIX) }
            ?.removePrefix(LANE_REASON_PREFIX)?.substringBefore(' ')?.trim().orEmpty()

    /**
     * Meme-style bounce confirmation on the recorded series: the lowest of the last
     * eight prices is not one of the last two, price is >= 2% off it, buyers lead.
     */
    fun bounceConfirmed(identity: String, buyPressurePct: Double): Boolean {
        val px = prices(identity).takeLast(8)
        if (px.size < 4) return false
        val lowIdx = px.indices.minByOrNull { px[it] } ?: return false
        return lowIdx <= px.size - 3 && px.last() >= px[lowIdx] * 1.02 && buyPressurePct >= 50.0
    }
}
