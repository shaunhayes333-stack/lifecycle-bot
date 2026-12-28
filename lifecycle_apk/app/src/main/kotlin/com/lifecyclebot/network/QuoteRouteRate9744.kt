package com.lifecyclebot.network

import com.lifecyclebot.engine.truth.EconomicUnitInvariant7061
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9744 §A_QUOTE_ASSET_WITH_NO_POOL_OF_ITS_OWN_IN_HAND_IS_PRICED_BY_ITS_ROUTE — owner, 26 Dec 23:46: "it doesn't buy
 * paired tokens like a sol token tied to a stock or another token - these trade very well on pumpfun".
 *
 * A pump.fun coin paired with a stock, a major or another coin trades in that asset, so every one of its prints, its
 * curve reserves and its first price need that asset's rate in SOL ([PumpSwapTape8307.quoteRate9100]). The rate had four
 * sources, all of them the asset's own pool or curve read on chain: a SOL pool, a concentrated pool, a pump.fun curve, its
 * own last print. A tokenised stock or a major is usually pooled against USDC on a venue the pool reader has no address
 * for, and the indexer's pair list is asked at most every 30 s per asset. 26 Dec report (5.0.9736):
 * quoteRateBy9515{NONE=5343, CONCENTRATED=4637, POOL=673, STABLE=568, CURVE=175}, stableMarketAsks9105=0; 4,204 of 7,816
 * paired curve reads unpriced; 27 of the 30 paired coins named in that report never reached a decision, because a coin
 * with no priced print has no tape, no price and no pass.
 *
 * The fifth source, used only when the four above have nothing: the asset's routed USD price (Jupiter Price v3, the
 * endpoint the bot already marks positions with, 50 mints a call) over SOL's fresh USD price. It is read off the caller's
 * thread, in one batch for every asset waiting, and is good for the same 60 s as every other source. No rate is assumed:
 * an asset the router does not price stays unpriced and its trades stay buffered, as before.
 */
object QuoteRouteRate9744 {
    internal const val FRESH_MS_9744 = 60_000L
    internal const val REREAD_AFTER_MS_9744 = 25_000L
    private const val MIN_BATCH_GAP_MS_9744 = 2_000L
    // A missing route is transient, not proof the asset cannot be traded. Pace a retry
    // only for this exact quote asset; other requested assets never wait behind it.
    internal const val UNPRICED_RETRY_MS_9865 = 5_000L
    private const val CAP_9744 = 1_024

    private class Rate(val usd: Double, val atMs: Long)
    private val rates = ConcurrentHashMap<String, Rate>()
    // One owner per exact quote mint across QUEUED and IN_FLIGHT. The monitor
    // also owns worker handoff, so a caller cannot enqueue behind a retiring worker.
    private val requestLock9865 = java.lang.Object()
    private val wanted = LinkedHashMap<String, Long>()  // mint -> earliest retry time
    private val inFlight9865 = HashSet<String>()
    private val repeat9865 = HashSet<String>()          // real demand arrived during this read
    private val unpricedAt9865 = LinkedHashMap<String, Long>()
    private var running = false
    private var generation9865 = 0L
    private var lastBatchAt = 0L
    private val coalesced9865 = AtomicLong(0L)
    private val retried9865 = AtomicLong(0L)
    private val asks = AtomicLong(0L)
    private val batches = AtomicLong(0L)
    private val priced = AtomicLong(0L)
    private val unpriced = AtomicLong(0L)
    private val used = AtomicLong(0L)

    /** Pure: SOL per whole unit of an asset worth [quoteUsd] with SOL at [solUsd]; NaN when either is not a price. */
    fun rateOf9744(quoteUsd: Double, solUsd: Double): Double =
        if (!quoteUsd.isFinite() || quoteUsd <= 0.0) Double.NaN
        else EconomicUnitInvariant7061.usdToSol(quoteUsd, solUsd).takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN

    /** Pure: is a price read at [atMs] usable at [nowMs]? */
    internal fun fresh9744(atMs: Long, nowMs: Long, maxAgeMs: Long = FRESH_MS_9744): Boolean = atMs > 0L && nowMs - atMs in 0L..maxAgeMs

    /** [quote]'s routed rate in SOL per whole unit when one was read within [maxAgeMs]; NaN otherwise. Never blocks. */
    fun rateSol9744(quote: String, nowMs: Long, maxAgeMs: Long = FRESH_MS_9744): Double {
        val r = rates[quote] ?: return Double.NaN
        if (!fresh9744(r.atMs, nowMs, maxAgeMs)) return Double.NaN
        val sol = try { com.lifecyclebot.engine.WalletManager.freshSolPrice8163(nowMs) } catch (_: Throwable) { Double.NaN }
        val rate = rateOf9744(r.usd, sol)
        if (rate.isFinite()) used.incrementAndGet()
        return rate
    }

    /** Ask for [quote]'s routed price. Returns at once; one worker reads every asset waiting in batches. */
    fun request9744(quote: String, nowMs: Long) {
        if (quote.isBlank() || !JupiterPriceIds8418.solanaMint8418(quote)) return
        if (rates[quote]?.let { fresh9744(it.atMs, nowMs, REREAD_AFTER_MS_9744) } == true) return
        synchronized(requestLock9865) {
            // A concurrent response may have resolved it after the fast-path read above.
            if (rates[quote]?.let { fresh9744(it.atMs, nowMs, REREAD_AFTER_MS_9744) } == true) return
            if (quote in inFlight9865) {
                repeat9865.add(quote)
                coalesced9865.incrementAndGet()
                return
            }
            if (quote in wanted) {
                coalesced9865.incrementAndGet()
                ensureWorker9865()
                return
            }
            if (wanted.size + inFlight9865.size >= CAP_9744) return
            // Preserve an ask made during backoff; do not need a later market tick to wake it.
            val now = System.currentTimeMillis()
            val lastMissing = unpricedAt9865[quote]
            wanted[quote] = if (lastMissing != null && now - lastMissing in 0L until UNPRICED_RETRY_MS_9865)
                lastMissing + UNPRICED_RETRY_MS_9865 else now
            asks.incrementAndGet()
            requestLock9865.notifyAll()
            ensureWorker9865()
        }
    }

    /** Called with requestLock9865 held. No network I/O runs under that monitor. */
    private fun ensureWorker9865() {
        if (running || wanted.isEmpty()) return
        running = true
        val generation = generation9865
        try {
            Thread({ runWorker9865(generation) }, "quote-route-rate-9744").apply { isDaemon = true }.start()
        } catch (_: Throwable) { running = false }
    }

    private class Batch9865(val mints: List<String>, val reader: ((List<String>) -> Map<String, Double>)?)

    private fun nextBatch9865(generation: Long): Batch9865? = synchronized(requestLock9865) {
        while (generation == generation9865) {
            if (wanted.isEmpty()) return@synchronized null
            val now = System.currentTimeMillis()
            if (lastBatchAt > now) lastBatchAt = 0L
            // A wall-clock rewind cannot strand requests whose intended retry was only seconds away.
            for (e in wanted.entries) if (e.value - now > UNPRICED_RETRY_MS_9865) e.setValue(now + UNPRICED_RETRY_MS_9865)
            val earliest = wanted.values.minOrNull() ?: return@synchronized null
            val gap = if (lastBatchAt > 0L) (MIN_BATCH_GAP_MS_9744 - (now - lastBatchAt)).coerceIn(0L, MIN_BATCH_GAP_MS_9744) else 0L
            val wait = maxOf(gap, (earliest - now).coerceIn(0L, UNPRICED_RETRY_MS_9865))
            if (wait > 0L) {
                requestLock9865.wait(wait)
                continue
            }
            val batch = wanted.entries.asSequence().filter { it.value <= now }.take(50).map { it.key }.toList()
            if (batch.isEmpty()) continue
            for (q in batch) { wanted.remove(q); inFlight9865.add(q) }
            lastBatchAt = now
            batches.incrementAndGet()
            return@synchronized Batch9865(batch, readerForTest9744)
        }
        null
    }

    private fun runWorker9865(generation: Long) {
        try {
            while (true) {
                val work = nextBatch9865(generation) ?: break
                val batch = work.mints
                val got = try { read9744(batch, work.reader) } catch (_: Throwable) { emptyMap() }
                val now = System.currentTimeMillis()
                synchronized(requestLock9865) {
                    if (generation != generation9865) return
                    accept9744(batch, got, now)
                    for (q in batch) {
                        val repeated = repeat9865.remove(q)
                        inFlight9865.remove(q)
                        val price = got[q]
                        if (price != null && price.isFinite() && price > 0.0) {
                            unpricedAt9865.remove(q)
                        } else {
                            // Bound transient bookkeeping independently of the pending queue.
                            unpricedAt9865.remove(q)
                            unpricedAt9865[q] = now
                            while (unpricedAt9865.size > CAP_9744) unpricedAt9865.remove(unpricedAt9865.keys.first())
                            if (repeated && wanted.size + inFlight9865.size < CAP_9744) {
                                wanted[q] = now + UNPRICED_RETRY_MS_9865
                                retried9865.incrementAndGet()
                            }
                        }
                    }
                }
            }
        } finally {
            synchronized(requestLock9865) {
                if (generation == generation9865) {
                    // If interrupted, preserve every exact outstanding request instead of dropping it.
                    val now = System.currentTimeMillis()
                    for (q in inFlight9865) wanted[q] = now + UNPRICED_RETRY_MS_9865
                    inFlight9865.clear()
                    repeat9865.clear()
                    running = false
                    ensureWorker9865()   // also catches ask arriving as the previous worker observed empty
                }
            }
        }
    }

    @Volatile internal var readerForTest9744: ((List<String>) -> Map<String, Double>)? = null
    private fun read9744(mints: List<String>, reader: ((List<String>) -> Map<String, Double>)?): Map<String, Double> =
        reader?.invoke(mints) ?: com.lifecyclebot.engine.sell.PriceResolverFallback.jupiterBatchPrices7737(mints)

    /** The batch's answer: a priced asset is kept with its clock, an unpriced one is only counted (no rate is invented). */
    internal fun accept9744(asked: List<String>, got: Map<String, Double>, nowMs: Long) {
        if (rates.size > CAP_9744) rates.entries.removeIf { !fresh9744(it.value.atMs, nowMs) }
        for (q in asked) {
            val usd = got[q]
            if (usd != null && usd.isFinite() && usd > 0.0) { rates[q] = Rate(usd, nowMs); priced.incrementAndGet() }
            else unpriced.incrementAndGet()
        }
    }

    fun statusLine9744(): String = "quoteRouteRate9744{asks=${asks.get()} batches=${batches.get()} priced=${priced.get()} unpriced=${unpriced.get()} " +
        "used=${used.get()} held=${rates.size} coalesced9865=${coalesced9865.get()} retried9865=${retried9865.get()} rule=a quote asset with no pool or curve rate in hand takes its routed USD price over SOL's, 60 s at most}"

    internal fun resetForTest9744() = synchronized(requestLock9865) {
        generation9865++
        running = false
        rates.clear(); wanted.clear(); inFlight9865.clear(); repeat9865.clear(); unpricedAt9865.clear()
        asks.set(0L); batches.set(0L); priced.set(0L); unpriced.set(0L); used.set(0L)
        coalesced9865.set(0L); retried9865.set(0L)
        lastBatchAt = 0L; readerForTest9744 = null
        requestLock9865.notifyAll()
    }
}
