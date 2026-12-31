package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8100 §THE_TAPE_FROM_THE_TRADES_THEMSELVES.
 *
 * Owner: "gecko terminal dex paprika never work. can we replace them or use an existing provider to cover that data?"
 * 5.0.8095: GeckoTerminal sr=0-55% (rate-limited / 5xx), DexPaprika 403 terminal, keyless OHLCV served 0 bars; the setup
 * classifier read DATA_INCOMPLETE on most fresh pump coins (SHITCOIN missing tape=1355 opp=1097 shape=1012 chg=933
 * bp=898) because buy pressure, price change and chart shape come from DexScreener rows / provider candles that a
 * fresh bonding-curve coin does not have yet.
 *
 * The PumpPortal trade stream (live since the key was funded: 1,071 trades in 4 minutes) carries every buy and sell on
 * the curve with the curve's reserves after it. This keeps, per mint, the EXECUTED trades of that one source — never a
 * mix of providers (the withdrawn 8094 tick-shape fallback mixed sources and misclassified) — and derives:
 *  - buy pressure: SOL-volume buy share over the last 5 minutes (>= [MIN_TRADES_BP] trades);
 *  - price change: 5 m from the trade at/before now-5m; 1 h from the trade at/before now-60m, or from the launch price
 *    when the coin is younger than an hour (it did not exist before its launch);
 *  - shape: run-up / vs-peak / drawdown over the last 24 one-minute closes (>= 3 minutes with trades).
 * LanePlaybook7907 reads it ONLY for an input its usual source left unobserved; it never overrides a provider reading.
 */
object TradeTape8100 {
    @Volatile private var onExecutedTrade: ((String, Trade) -> Unit)? = null
    internal fun setOnExecutedTrade(listener: ((String, Trade) -> Unit)?) { onExecutedTrade = listener }

    internal fun freshExecutedMark(t: Trade, nowMs: Long): Boolean =
        !t.priceOnly && t.sol > 0.0 && t.tokenQty > 0.0 && nowMs - t.atMs in 0L..5_000L

    private const val KEEP_MS = 65L * 60_000L
    private const val MAX_TRADES = 800
    private const val MAX_MINTS = 400
    internal const val MIN_TRADES_BP = 6
    // V5.0.8317 — 120 s → 300 s, matching [BP_WINDOW_MS]: a read two minutes after the last print returned null (STALE)
    // while its own buy-pressure window still held five minutes of prints (8314: swaps missing tape8100:STALE 2,491).
    private const val FRESH_MS = 300_000L
    internal const val BP_WINDOW_MS = 5L * 60_000L

    // V5.0.8169 — [priceOnly]: a pool-state price (bonding-curve account / PumpSwap vault pair) with no side or size.
    // It states price (change, shape) but never buy pressure and never an executed print for the local bars.
    // V5.0.8285 — per-trade provenance: [atMs] is the EVENT time (the chain / provider timestamp when the feed states one,
    // else the receive time), [recvMs] when this process received it, [source] the feed, [pool] the venue it executed on
    // (a pool address, or [VENUE_CURVE_8285] / [VENUE_AMM_8285]; "" = the feed did not say), [signature] the transaction,
    // [tokenQty] the token side. [inferred]: a trade stated by two bonding-curve snapshots (CurveTicks7968.tradeBetween8252),
    // kept price-only — a snapshot difference is not an executed print and never counts as a buy, a sell or volume.
    internal class Trade(
        val atMs: Long, val priceSol: Double, val sol: Double, val isBuy: Boolean, val priceOnly: Boolean = false,
        val source: String = "", val pool: String = "", val signature: String = "", val recvMs: Long = atMs,
        val tokenQty: Double = 0.0, val inferred: Boolean = false, val sourceTimeKnown8386: Boolean = false,
        val liveSigned9885: Boolean = false,
    )

    // V5.0.8841: a signed swap is one event across Helius, PumpPortal and fallback feeds.
    // The legacy signature guard in note8285 happens AFTER launch side effects, so
    // duplicate prints could re-run chart, paper-exit, buyer and launch-fact logic.
    // Hold a bounded identity claim per stripe; never claim a rejected first decode.
    // V5.0.9652 — compact shared dedup key: interned 4-byte mintId + shared signature reference + side.
    // Replaces two separate 30,000-entry "$mint|$sig|$isBuy" String maps (~14.5 MB estimated at cap).
    internal class SigKey9652(
        val mintId: Int, val sig: String, val isBuy: Boolean, val overflowMint9660: String? = null,
    ) {
        private val cachedHash: Int = (((mintId * 31 + (overflowMint9660?.hashCode() ?: 0)) * 31 + sig.hashCode()) * 31 + if (isBuy) 1231 else 1237)
        override fun hashCode(): Int = cachedHash
        override fun equals(other: Any?): Boolean =
            other === this || (other is SigKey9652 && other.cachedHash == cachedHash &&
                other.mintId == mintId && other.isBuy == isBuy && other.sig == sig &&
                other.overflowMint9660 == overflowMint9660)
    }

    // V5.0.9652 — primitive struct-of-arrays circular tape buffer (49 B/slot payload, 0 per-tick GC objects).
    // Starts at capacity 16 and doubles up to maxCap=800; O(1) in-order append & head evict, exact sorted insert when out-of-order.
    internal class TapeBuf9652(initialCap: Int = 16, private val maxCap: Int = MAX_TRADES) {
        private var atMs = LongArray(initialCap)
        private var recvMs = LongArray(initialCap)
        private var priceSol = DoubleArray(initialCap)
        private var sol = DoubleArray(initialCap)
        private var tokenQty = DoubleArray(initialCap)
        private var sourceId = IntArray(initialCap)
        private var poolId = IntArray(initialCap)
        private var flags = ByteArray(initialCap) // 1=isBuy, 2=priceOnly, 4=inferred, 8=sourceTimeKnown8386, 16=liveSigned9885
        private var head = 0
        var size = 0; private set
        /** V5.0.9727 — moves on every print added or dropped, so a shared read ([SharedPrints9727]) knows it is still the tape. */
        var version9727 = 0L; private set

        private fun cap(): Int = atMs.size
        private fun slot(i: Int): Int {
            val s = head + i
            return if (s >= cap()) s - cap() else s
        }
        fun isEmpty(): Boolean = size == 0
        fun atMsAt(i: Int): Long = atMs[slot(i)]
        fun recvMsAt(i: Int): Long = recvMs[slot(i)]
        fun priceSolAt(i: Int): Double = priceSol[slot(i)]
        fun solAt(i: Int): Double = sol[slot(i)]
        fun tokenQtyAt(i: Int): Double = tokenQty[slot(i)]
        fun sourceIdAt(i: Int): Int = sourceId[slot(i)]
        fun poolIdAt(i: Int): Int = poolId[slot(i)]
        fun isBuyAt(i: Int): Boolean = (flags[slot(i)].toInt() and 1) != 0
        fun isPriceOnlyAt(i: Int): Boolean = (flags[slot(i)].toInt() and 2) != 0
        fun isInferredAt(i: Int): Boolean = (flags[slot(i)].toInt() and 4) != 0
        fun isSourceTimeKnownAt(i: Int): Boolean = (flags[slot(i)].toInt() and 8) != 0
        fun firstAtMs(): Long = if (size == 0) 0L else atMs[head]
        fun lastAtMs(): Long = if (size == 0) 0L else atMs[slot(size - 1)]
        fun lastPriceSol(): Double = if (size == 0) Double.NaN else priceSol[slot(size - 1)]
        fun poolStrAt(i: Int): String = MintInterner9650.resolve(poolId[slot(i)])
        fun sourceStrAt(i: Int): String = MintInterner9650.resolve(sourceId[slot(i)])

        /** Same reverse scan as venueLocked9211, with optional receipt-time cutoff for causal decisions.
         * An untagged tape can require every row. Wrap the physical cursor once, not once per field. */
        internal fun venueIdLocked(execOnly: Boolean, asOf: Long, observedByCutoff: Boolean): Int {
            var fallback = 0
            var p = head + size
            if (p >= atMs.size) p -= atMs.size
            for (i in 0 until size) {
                if (p == 0) p = atMs.size
                p--
                if (atMs[p] > asOf || (observedByCutoff && recvMs[p] > asOf)) continue
                val pool = poolId[p]
                if (pool == 0) continue
                if ((flags[p].toInt() and 2) == 0) return pool
                if (!execOnly && fallback == 0) fallback = pool
            }
            return fallback
        }

        /** Same execution window as printsOf9211, in insertion order for time ties. Caller holds the tape lock.
         * Walk the ring once. Flow additionally excludes inferred and unsized rows. Bars only need times and prices. */
        internal inline fun forEachExecution(nowMs: Long, windowMs: Long, includeInferred: Boolean,
            visit: (atMs: Long, priceSol: Double, sol: Double, buyCount: Int) -> Unit) {
            val excluded = if (includeInferred) 2 else 2 or 4 // price-only, plus inferred for entry flow
            val venue = venueIdLocked9652(this, true, nowMs)
            val times = atMs; val pools = poolId; val bits = flags; val prices = priceSol; val amounts = sol
            val stop = head + size
            val split = minOf(stop, times.size)
            for (part in 0..1) {
                val start = if (part == 0) head else 0
                val end = if (part == 0) split else stop - split
                for (p in start until end) {
                    val at = times[p]
                    if (nowMs - at !in 0L..windowMs) continue
                    val f = bits[p].toInt()
                    if ((f and excluded) != 0) continue
                    val pool = pools[p]
                    if (venue != 0 && pool != 0 && pool != venue) continue
                    visit(at, prices[p], amounts[p], f and 1)
                }
            }
        }

        fun materialize(i: Int): Trade {
            val s = slot(i)
            val f = flags[s].toInt()
            return Trade(
                atMs = atMs[s], priceSol = priceSol[s], sol = sol[s], isBuy = (f and 1) != 0,
                priceOnly = (f and 2) != 0, source = MintInterner9650.resolve(sourceId[s]),
                pool = MintInterner9650.resolve(poolId[s]), signature = "", recvMs = recvMs[s],
                tokenQty = tokenQty[s], inferred = (f and 4) != 0, sourceTimeKnown8386 = (f and 8) != 0,
                liveSigned9885 = (f and 16) != 0,
            )
        }

        private fun grow() {
            val oldCap = cap()
            val newCap = minOf(maxCap, oldCap * 2)
            if (newCap == oldCap) return
            val nAt = LongArray(newCap); val nRecv = LongArray(newCap)
            val nPx = DoubleArray(newCap); val nSol = DoubleArray(newCap); val nQty = DoubleArray(newCap)
            val nSrc = IntArray(newCap); val nPool = IntArray(newCap); val nFlg = ByteArray(newCap)
            val firstPart = minOf(size, oldCap - head)
            System.arraycopy(atMs, head, nAt, 0, firstPart)
            System.arraycopy(recvMs, head, nRecv, 0, firstPart)
            System.arraycopy(priceSol, head, nPx, 0, firstPart)
            System.arraycopy(sol, head, nSol, 0, firstPart)
            System.arraycopy(tokenQty, head, nQty, 0, firstPart)
            System.arraycopy(sourceId, head, nSrc, 0, firstPart)
            System.arraycopy(poolId, head, nPool, 0, firstPart)
            System.arraycopy(flags, head, nFlg, 0, firstPart)
            val rem = size - firstPart
            if (rem > 0) {
                System.arraycopy(atMs, 0, nAt, firstPart, rem)
                System.arraycopy(recvMs, 0, nRecv, firstPart, rem)
                System.arraycopy(priceSol, 0, nPx, firstPart, rem)
                System.arraycopy(sol, 0, nSol, firstPart, rem)
                System.arraycopy(tokenQty, 0, nQty, firstPart, rem)
                System.arraycopy(sourceId, 0, nSrc, firstPart, rem)
                System.arraycopy(poolId, 0, nPool, firstPart, rem)
                System.arraycopy(flags, 0, nFlg, firstPart, rem)
            }
            atMs = nAt; recvMs = nRecv; priceSol = nPx; sol = nSol; tokenQty = nQty
            sourceId = nSrc; poolId = nPool; flags = nFlg; head = 0
        }

        private fun linearizeIfNeeded() {
            if (head == 0) return
            val c = cap()
            val tmpAt = LongArray(size); val tmpRecv = LongArray(size)
            val tmpPx = DoubleArray(size); val tmpSol = DoubleArray(size); val tmpQty = DoubleArray(size)
            val tmpSrc = IntArray(size); val tmpPool = IntArray(size); val tmpFlg = ByteArray(size)
            val firstPart = minOf(size, c - head)
            System.arraycopy(atMs, head, tmpAt, 0, firstPart)
            System.arraycopy(recvMs, head, tmpRecv, 0, firstPart)
            System.arraycopy(priceSol, head, tmpPx, 0, firstPart)
            System.arraycopy(sol, head, tmpSol, 0, firstPart)
            System.arraycopy(tokenQty, head, tmpQty, 0, firstPart)
            System.arraycopy(sourceId, head, tmpSrc, 0, firstPart)
            System.arraycopy(poolId, head, tmpPool, 0, firstPart)
            System.arraycopy(flags, head, tmpFlg, 0, firstPart)
            val rem = size - firstPart
            if (rem > 0) {
                System.arraycopy(atMs, 0, tmpAt, firstPart, rem)
                System.arraycopy(recvMs, 0, tmpRecv, firstPart, rem)
                System.arraycopy(priceSol, 0, tmpPx, firstPart, rem)
                System.arraycopy(sol, 0, tmpSol, firstPart, rem)
                System.arraycopy(tokenQty, 0, tmpQty, firstPart, rem)
                System.arraycopy(sourceId, 0, tmpSrc, firstPart, rem)
                System.arraycopy(poolId, 0, tmpPool, firstPart, rem)
                System.arraycopy(flags, 0, tmpFlg, firstPart, rem)
            }
            System.arraycopy(tmpAt, 0, atMs, 0, size)
            System.arraycopy(tmpRecv, 0, recvMs, 0, size)
            System.arraycopy(tmpPx, 0, priceSol, 0, size)
            System.arraycopy(tmpSol, 0, sol, 0, size)
            System.arraycopy(tmpQty, 0, tokenQty, 0, size)
            System.arraycopy(tmpSrc, 0, sourceId, 0, size)
            System.arraycopy(tmpPool, 0, poolId, 0, size)
            System.arraycopy(tmpFlg, 0, flags, 0, size)
            head = 0
        }

        private fun writeAt(s: Int, tAt: Long, tPx: Double, tSol: Double, tBuy: Boolean, tPriceOnly: Boolean,
                            tSrcId: Int, tPoolId: Int, tRecv: Long, tQty: Double, tInferred: Boolean, tSrcTimeKnown: Boolean,
                            liveSigned9885: Boolean = false) {
            atMs[s] = tAt; recvMs[s] = tRecv; priceSol[s] = tPx; sol[s] = tSol; tokenQty[s] = tQty
            sourceId[s] = tSrcId; poolId[s] = tPoolId
            var f = 0
            if (tBuy) f = f or 1
            if (tPriceOnly) f = f or 2
            if (tInferred) f = f or 4
            if (tSrcTimeKnown) f = f or 8
            if (liveSigned9885) f = f or 16
            flags[s] = f.toByte()
        }

        // Keep the hunter's actual bar origin once available. A print predating
        // it contradicts that clock. Never re-bucket an already folded prefix.
        private var runBirthMs = 0L
        fun rememberRunBirth(birthMs: Long) {
            if (birthMs > 0L && runBirthMs == 0L && runPrefix == null) runBirthMs = birthMs
        }
        fun runOriginMs(): Long = if (size > 0 && firstAtMs() >= runBirthMs) runBirthMs else 0L

        // Lazily allocated on first eviction. The tape lock protects updates and reads.
        internal var runPrefix: ChartDirection9607.RunPrefix? = null
            private set
        fun removeFirst() {
            if (size == 0) return
            val prefix = runPrefix ?: ChartDirection9607.RunPrefix(runOriginMs()).also { runPrefix = it }
            prefix.evict(this)
            version9727++
            head = if (head + 1 == cap()) 0 else head + 1
            size--
        }

        fun insertOrdered(tAt: Long, tPx: Double, tSol: Double, tBuy: Boolean, tPriceOnly: Boolean,
                          tSrcId: Int, tPoolId: Int, tRecv: Long, tQty: Double, tInferred: Boolean, tSrcTimeKnown: Boolean,
                            liveSigned9885: Boolean = false) {
            version9727++
            if (size == cap()) {
                if (cap() < maxCap) grow() else removeFirst()
            }
            if (size == 0 || atMs[slot(size - 1)] <= tAt) {
                writeAt(slot(size), tAt, tPx, tSol, tBuy, tPriceOnly, tSrcId, tPoolId, tRecv, tQty, tInferred, tSrcTimeKnown, liveSigned9885)
                size++
                return
            }
            // Rare out-of-order fallback print: linearize and shift right in-place.
            linearizeIfNeeded()
            var idx = size
            while (idx > 0 && atMs[idx - 1] > tAt) idx--
            val move = size - idx
            if (move > 0) {
                System.arraycopy(atMs, idx, atMs, idx + 1, move)
                System.arraycopy(recvMs, idx, recvMs, idx + 1, move)
                System.arraycopy(priceSol, idx, priceSol, idx + 1, move)
                System.arraycopy(sol, idx, sol, idx + 1, move)
                System.arraycopy(tokenQty, idx, tokenQty, idx + 1, move)
                System.arraycopy(sourceId, idx, sourceId, idx + 1, move)
                System.arraycopy(poolId, idx, poolId, idx + 1, move)
                System.arraycopy(flags, idx, flags, idx + 1, move)
            }
            writeAt(idx, tAt, tPx, tSol, tBuy, tPriceOnly, tSrcId, tPoolId, tRecv, tQty, tInferred, tSrcTimeKnown, liveSigned9885)
            size++
        }
    }

    private const val LAUNCH_SIG_CAP_8841 = 30_000
    private val launchSigLocks8841 = Array(128) { Any() }
    private class Published8841(val priceSol: Double, val verdict: PrintWitness8750.Verdict)
    private val launchPublished8841: MutableMap<SigKey9652, Published8841> =
        java.util.Collections.synchronizedMap(
            object : java.util.LinkedHashMap<SigKey9652, Published8841>(1024, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SigKey9652, Published8841>?): Boolean =
                    size > LAUNCH_SIG_CAP_8841
            },
        )
    private val launchPublishedCount8841 = AtomicLong()
    private val launchDupCount8841 = AtomicLong()
    private val launchConflictCount8841 = AtomicLong()
    private val lastSigKey9652 = ThreadLocal<SigKey9652?>()
    internal fun launchCounts8841(): Pair<Long, Long> = launchPublishedCount8841.get() to launchDupCount8841.get()
    private fun launchKey8841(mint: String, sig: String, isBuy: Boolean): SigKey9652? {
        val trimmed = sig.trim()
        if (trimmed.isEmpty()) return null
        val mintId = MintInterner9650.intern(mint)
        return SigKey9652(mintId, trimmed, isBuy, if (mintId == 0) mint else null)
    }
    private fun launchStripe8841(key: SigKey9652): Any =
        launchSigLocks8841[(key.hashCode() and Int.MAX_VALUE) % launchSigLocks8841.size]
    private fun sameSignedPrice8841(priceSol: Double, prior: Published8841): Boolean =
        (priceSol / prior.priceSol).let { it.isFinite() && it in 0.95..1.05 }
    private fun countDuplicate8841(priceSol: Double, prior: Published8841) {
        launchDupCount8841.incrementAndGet()
        if (!sameSignedPrice8841(priceSol, prior)) launchConflictCount8841.incrementAndGet()
    }

    /** Helius must not mutate reserves for a transaction another provider already published. */
    internal fun duplicateSignedLaunch8841(mint: String, sig: String, isBuy: Boolean, priceSol: Double): Boolean {
        val key = launchKey8841(mint, sig, isBuy) ?: return false
        synchronized(launchStripe8841(key)) {
            val prior = launchPublished8841[key] ?: return false
            countDuplicate8841(priceSol, prior)
            return true
        }
    }
    private val tapes = ConcurrentHashMap<String, TapeBuf9652>()
    private val notes = AtomicLong(0)
    private val reads = AtomicLong(0)
    private val filled = AtomicLong(0)
    // V5.0.8169 — prints received per feed (pumpportal / helius / pumpswap / curve), for the tape8169 report line.
    private val bySource8169 = ConcurrentHashMap<String, AtomicLong>()
    const val SRC_HELIUS_8169 = "helius"
    const val SRC_PUMPSWAP_8169 = "pumpswap"
    const val SRC_CURVE_8169 = "curve"

    /** PumpFunWS: one executed curve trade (price = curve reserves after the trade, SOL per token). */
    fun note8100(mint: String, priceSol: Double, sol: Double, isBuy: Boolean, atMs: Long = System.currentTimeMillis(), source: String = "pumpportal") {
        if (mint.isBlank() || !priceSol.isFinite() || priceSol <= 0.0) return
        // V5.0.8285 — a curve-snapshot trade (DataOrchestrator.onCurveTrade8252) is price-only: never a buy, a sell or volume.
        val curve8285 = source == SRC_CURVE_8169
        val internedSrc = MemoryBounds8289.intern8289(source)
        val internedPool = MemoryBounds8289.intern8289(poolKey8285(internedSrc, ""))
        add8169(mint, atMs, priceSol, if (sol.isFinite() && sol > 0.0) sol else 0.0, isBuy, curve8285,
            internedSrc, internedPool, atMs, 0.0, curve8285, false)
    }

    /**
     * V5.0.8285 — one executed trade with its provenance (PumpFunWS, ProofDataSwapTape8144, the GeckoTerminal pool-trades
     * fallback). [eventMs] is the feed's own timestamp (0 = the feed states none: the receive time stands in and no
     * latency is recorded). The same transaction delivered by two feeds is ONE trade: a signature already taped for
     * [mint] and side is refused here, whichever feed delivered it first; a trade without a signature cannot be matched
     * and is taped as delivered. Returns true when the print was taped.
     */
    /**
     * V5.0.8750 — the ONE route by which a print becomes launch evidence: the witness verdict, then (witnessed only, live-timed
     * only) the launch history and the sniper. TradeTape8100.note8285 and HeliusCurveTape8354 (every program print, before its
     * care filter) both use it; the verdict is returned so a print taken through it once is not judged twice.
     */
    fun launchEvidence8750(mint: String, priceSol: Double, sol: Double, tokenQty: Double, isBuy: Boolean, src: String, sig: String,
                           eventMs: Long, recvMs: Long, basis: PrintWitness8750.Basis, wallet: String = "", venue: String = "",
                           backfill9515: Boolean = false, moved9754: PrintWitness8750.Moved9754? = null): PrintWitness8750.Verdict {
        // V5.0.9515 — a print stamped ahead of this clock by no more than FUTURE_STAMP_TOL_MS_9515 is taken at its receipt
        if (recvMs > 0L && eventMs > recvMs) {
            val at9515 = admitStamp9515(eventMs, recvMs)
            if (at9515 < 0L) return PrintWitness8750.Verdict.OUT_OF_BAND
            return launchEvidence8750(mint, priceSol, sol, tokenQty, isBuy, src, sig, at9515, recvMs, basis, wallet, venue, backfill9515, moved9754)
        }
        // A future event is not a recent trade and must never seed the witness or launch path.
        if (recvMs <= 0L || eventMs < 0L || eventMs > recvMs) return PrintWitness8750.Verdict.OUT_OF_BAND
        var lap9209 = System.nanoTime()   // V5.0.9209 — each step of this route is timed (FanoutClock9209); measured only
        val key8841 = launchKey8841(mint, sig, isBuy)
        lastSigKey9652.set(key8841)
        var fresh8841 = key8841 == null
        var v = PrintWitness8750.Verdict.UNWITNESSED
        if (key8841 == null) {
            v = PrintWitness8750.check8750(mint, priceSol, sol, tokenQty, if (eventMs > 0L) eventMs else recvMs, recvMs, basis, src, sig, wallet, moved9754)
        } else {
            synchronized(launchStripe8841(key8841)) {
                val prior = launchPublished8841[key8841]
                if (prior != null) {
                    v = if (sameSignedPrice8841(priceSol, prior)) prior.verdict else PrintWitness8750.Verdict.OUT_OF_BAND
                    countDuplicate8841(priceSol, prior)
                } else {
                    v = PrintWitness8750.check8750(mint, priceSol, sol, tokenQty, if (eventMs > 0L) eventMs else recvMs, recvMs, basis, src, sig, wallet, moved9754)
                    if ((v == PrintWitness8750.Verdict.RESERVES || v == PrintWitness8750.Verdict.WITNESSED) && eventMs in 1L..recvMs) {
                        launchPublished8841[key8841] = Published8841(priceSol, v)
                        fresh8841 = true
                    }
                }
            }
        }
        lap9209 = FanoutClock9209.lap(FanoutClock9209.WITNESS, lap9209)
        if ((v == PrintWitness8750.Verdict.RESERVES || v == PrintWitness8750.Verdict.WITNESSED) && eventMs in 1L..recvMs) {
          if (fresh8841) {
            launchPublishedCount8841.incrementAndGet()
            // A signed witnessed print supplies the early buyer window BEFORE any launch fire.
            // The later tape path uses the same signature and therefore cannot double its volume.
            val available9058 = maxOf(recvMs, System.currentTimeMillis())
            if (sig.isNotBlank() && tokenQty.isFinite() && tokenQty > 0.0 &&
                sol.isFinite() && sol > 0.0 && available9058-eventMs in 0L..5_000L)
                com.lifecyclebot.engine.market.BuyerFlow8666.noteBeforeWake9058(mint, wallet, sol, isBuy,
                    eventMs, sig, recvMs, available9058, liveIdentity = !backfill9515)
            // V5.0.9515 — a REST backfill print is history: filed as such, never read as a live (late) print
            if (backfill9515) LaunchHour8628.trade(mint, eventMs, sig, isBuy, sol, tokenQty, priceSol, recvMs, src, wallet, venue, historyOnly = true)
            else LaunchHour8628.trade(mint, eventMs, sig, isBuy, sol, tokenQty, priceSol, recvMs, src, wallet, venue)
            CoinRecord9909.trade9909(mint, priceSol, eventMs, isBuy)   // V5.0.9909 (R603) — the coin's own record: the same trade, the chain's time
            if (!backfill9515) DrainGuard9938.onPrint9938(mint, eventMs, isBuy, tokenQty, wallet)   // V5.0.9938 (R508) — a held coin's wallet bags
            lap9209 = FanoutClock9209.lap(FanoutClock9209.LAUNCH_HOUR, lap9209)
            // V5.0.8861 — the runner model reads the print exactly as the tape stores it (the stored price, a signed print only)
            if (sig.isNotBlank()) LaunchHour8628.observedPrice8642(sol, tokenQty, priceSol)?.let { stored ->
                RunnerModel8861.onPrint8861(mint, eventMs, recvMs, stored, sol, isBuy, wallet)
                lap9209 = FanoutClock9209.lap(FanoutClock9209.RUNNER_MODEL, lap9209)
                LaunchAge9073.onPrint9073(mint, eventMs, recvMs, stored, sol, isBuy, wallet)   // V5.0.9073 — the same print, scored at fixed ages
                RunnerHunter9230.onPrint9230(mint, eventMs, recvMs, stored, sol, isBuy)   // V5.0.9230 — the runner hunter's bars and caps
            }
            lap9209 = FanoutClock9209.lap(FanoutClock9209.LAUNCH_AGE, lap9209)
            ManualRead8806.onPrint8806(mint, eventMs, priceSol, isBuy, recvMs)   // V5.0.8806 — the owner's read, every witnessed print
            lap9209 = FanoutClock9209.lap(FanoutClock9209.MANUAL_READ, lap9209)
            com.lifecyclebot.engine.chart.OwnBars8816.onPrint8816(mint, eventMs, priceSol, sol, recvMs)   // V5.0.8816 — every coin's own chart
            lap9209 = FanoutClock9209.lap(FanoutClock9209.OWN_BARS, lap9209)
            LaunchFacts8840.onPrint8840(mint, eventMs, priceSol, sol, isBuy, wallet, sig, recvMs)   // V5.0.8840 — the launch's chain facts
            lap9209 = FanoutClock9209.lap(FanoutClock9209.LAUNCH_FACTS, lap9209)
            if (backfill9515) backfillKeptOutOfLive9515(eventMs, recvMs)   // V5.0.9515 — the sniper, the milestone wake and the paper tick are live-only
            else LaunchSniper8748.onPrint8748(mint, eventMs, priceSol, isBuy, recvMs, sig, sol, wallet)   // V5.0.8748 / 8828 — live prints only (it checks the lag)
            lap9209 = FanoutClock9209.lap(FanoutClock9209.SNIPER, lap9209)
            BaseBreakout8995.onPrint8995(mint, eventMs, recvMs, priceSol, isBuy, sol)   // V5.0.8995 — the base breakout past the first hour, every venue
            lap9209 = FanoutClock9209.lap(FanoutClock9209.BASE_BREAKOUT, lap9209)
            if (!backfill9515) {   // V5.0.9515 — a REST backfill print is history: it never marks a live follow, a parked price or the milestone wake
                LaunchPrints8942.onPrint8942(mint, eventMs)   // V5.0.8942 — feature publication precedes the milestone wake
                try { ProbationPrice9514.onPrint9514(mint, eventMs, priceSol) } catch (_: Throwable) {}   // V5.0.9514 — a parked coin's own price
                // V5.0.9599 — a followed coin's own curve print marks it now (was: the labeler's 5 s sweep, when a mark existed)
                try { if (EarlyDesk9600.tracks9600(mint)) EarlyDesk9600.onPrint9600(mint, eventMs, priceSol, recvMs, venue) } catch (_: Throwable) {}   // V5.0.9600
                try { if (SurvivorFollow9582.follows9599(mint, venue)) SurvivorFollow9582.onPrint9599(mint, eventMs, priceSol, recvMs, venue,
                    com.lifecyclebot.engine.WalletManager.labelSolPrice8580(recvMs)) } catch (_: Throwable) {}
            }
            // V5.0.8756 — a witnessed print is also the fast exit's tick (the paper book stops on the print, not the next sweep)
            // and, with its wallet, the graded smart-money signal's input.
            if (!backfill9515) try { MemePaperTrader8544.onPrint8756(mint, priceSol, eventMs) } catch (_: Throwable) {}
            if (!backfill9515 && wallet.isNotBlank()) try { SmartMoney8756.onPrint8756(mint, wallet, eventMs, isBuy, sol, recvMs) } catch (_: Throwable) {}
            FanoutClock9209.lap(FanoutClock9209.PAPER_AND_SMART, lap9209)
          }
        }
        return v
    }

    /** V5.0.8756 — StopMarkConfirm8418's tape leg: [mint]'s newest two executed (sized, sided) prints as (price SOL, received ms, venue), newest first. */
    fun lastExecuted8756(mint: String): List<Triple<Double, Long, String>> {
        val q = tapes[mint] ?: return emptyList()
        return synchronized(q) {
            val out = ArrayList<Triple<Double, Long, String>>(2)
            var i = q.size - 1
            while (i >= 0 && out.size < 2) {
                if (!q.isPriceOnlyAt(i) && q.solAt(i) > 0.0 && q.tokenQtyAt(i) > 0.0) {
                    out.add(Triple(q.priceSolAt(i), q.recvMsAt(i), q.poolStrAt(i)))
                }
                i--
            }
            out
        }
    }

    fun note8285(
        mint: String, priceSol: Double, sol: Double, tokenQty: Double, isBuy: Boolean, source: String,
        pool: String = "", signature: String = "", eventMs: Long = 0L, recvMs: Long = System.currentTimeMillis(),
        wallet: String = "",
        priceBasis8750: PrintWitness8750.Basis = PrintWitness8750.Basis.TRADE_RATIO,
        witness8750: PrintWitness8750.Verdict? = null,
        historyOnly8751: Boolean = false,
        backfill9515: Boolean = false,
        moved9754: PrintWitness8750.Moved9754? = null,
    ): Boolean {
        if (mint.isBlank() || !priceSol.isFinite() || priceSol <= 0.0) return false
        if (recvMs > 0L && eventMs > recvMs)   // V5.0.9515 — the same future-stamp tolerance as the witnessed route
            return admitStamp9515(eventMs, recvMs).let { at -> at >= 0L && note8285(mint, priceSol, sol, tokenQty, isBuy, source, pool, signature,
                at, recvMs, wallet, priceBasis8750, witness8750, historyOnly8751, backfill9515, moved9754) }
        if (recvMs <= 0L || eventMs < 0L || eventMs > recvMs || (historyOnly8751 && eventMs == 0L)) return false
        val src = MemoryBounds8289.intern8289(source.ifBlank { "other" })
        val sig = signature.trim()
        // V5.0.8750 — every print is judged against an independent price witness (launchEvidence8750, the one route): a
        // disagreeing one never enters the tape; only a witnessed one reaches the launch history and the sniper. [witness8750]
        // is the verdict a caller already took through that route for this very print (HeliusCurveTape8354, before its care filter).
        // Historic decoded prints fill data only. A late replay cannot awaken the launch sniper.
        val resolvedPool = MemoryBounds8289.intern8289(poolKey8285(src, pool))
        var reusedKey9652: SigKey9652? = null
        val verdict8750 = witness8750 ?: if (historyOnly8751)
            PrintWitness8750.check8750(mint, priceSol, sol, tokenQty, if (eventMs > 0L) eventMs else recvMs, recvMs, priceBasis8750, src, sig, wallet, moved9754)
        else {
            try {
                launchEvidence8750(mint, priceSol, sol, tokenQty, isBuy, src, sig, eventMs, recvMs, priceBasis8750, wallet, resolvedPool, backfill9515, moved9754)
            } finally {
                reusedKey9652 = lastSigKey9652.get()
                lastSigKey9652.remove()
            }
        }
        if (historyOnly8751 && verdict8750 in setOf(PrintWitness8750.Verdict.RESERVES, PrintWitness8750.Verdict.WITNESSED)) {
            LaunchHour8628.trade(mint, eventMs, sig, isBuy, sol, tokenQty, priceSol, recvMs, src, wallet,
                resolvedPool, historyOnly = true)
            CoinRecord9909.trade9909(mint, priceSol, eventMs, isBuy)   // V5.0.9909 (R603)
        }
        if (verdict8750 == PrintWitness8750.Verdict.OUT_OF_BAND) return false
        // Only a print that passed its independent price witness can populate
        // the buyer/volume features. Earlier this ran BEFORE the witness and
        // taught the predictor from out-of-band trades rejected by the tape.
        // Signed walletless swaps contribute size/side, never fabricated buyers.
        if (sig.isNotBlank()) {
            val sigKey = if (reusedKey9652 != null && reusedKey9652.sig == sig && reusedKey9652.isBuy == isBuy &&
                (reusedKey9652.mintId > 0 || reusedKey9652.overflowMint9660 == mint)) {
                reusedKey9652
            } else {
                val mid = MintInterner9650.intern(mint)
                SigKey9652(mid, sig, isBuy, if (mid == 0) mint else null)
            }
            val prior = synchronized(seenSig8285) {
                seenSig8285.putIfAbsent(sigKey, src)
            }
            if (prior != null) {
                // V5.0.8843 — 8841 moved BuyerFlow behind signature dedup and correctly stopped duplicate
                // *volume*, but also lost the 8790 wallet-recovery contract: a walletless signed print
                // followed by the same signed event with a decoded wallet stayed anonymous forever.
                // BuyerFlow8666 owns signed-identity enrichment: calling it on a richer, independently
                // price-checked duplicate only amends the ORIGINAL row's wallet, never counts another
                // trade or another SOL. OUT_OF_BAND duplicates returned before reaching this guard.
                if (wallet.isNotBlank() && tokenQty.isFinite() && tokenQty > 0.0 && sol.isFinite() && sol > 0.0) {
                    val received = maxOf(recvMs, System.currentTimeMillis())
                    val live9896 = eventMs > 0L && !historyOnly8751 && !backfill9515
                    // V5.0.9896 (R950) — repair the row the book has, or add the trade the book missed (5.0.8843's contract)
                    val repaired = com.lifecyclebot.engine.market.BuyerFlow8666.identifySignedBuyer(
                        mint, wallet, sig, isBuy, if (eventMs > 0L) eventMs else recvMs, recvMs, received, live = live9896) ||
                        com.lifecyclebot.engine.market.BuyerFlow8666.noteMissedSigned9896(
                            mint, wallet, sig, sol, isBuy, eventMs, recvMs, received, live = live9896)
                    // Neither the signature table nor the buyer window is locked while scheduling a review.
                    if (repaired) try { ChartTurn9727.onBuyerIdentified(mint, received) } catch (_: Exception) {}
                }
                (if (prior == src) sameFeedDup8285 else crossFeedDup8285).incrementAndGet()
                return false
            }
            lastSigned8285["$src|$mint"] = recvMs
            // V5.0.8289 — hard cap: the 10 min TTL alone never held while every key was fresh.
            if (lastSigned8285.size > 8_000) MemoryBounds8289.capByAge8289(lastSigned8285, 8_000, 10L * 60_000L, recvMs) { it }
        } else unsigned8285.incrementAndGet()
        // A duplicate must not also enter the buyer accumulator: the signature
        // check above is authoritative for the complete event, not just the tape.
        if (tokenQty.isFinite() && tokenQty > 0.0) com.lifecyclebot.engine.market.BuyerFlow8666.note(mint, wallet, sol, isBuy,
            if (eventMs > 0L) eventMs else recvMs, sig, recvMs,
            availableAtMs9058 = maxOf(recvMs,System.currentTimeMillis()), sourceTimeKnown9058 = eventMs > 0L, liveIdentity = !historyOnly8751 && !backfill9515)
        val eventKnown = eventMs > 0L && eventMs <= recvMs
        val at = if (eventKnown) eventMs else recvMs
        if (eventKnown) noteLatency8285(src, (recvMs - eventMs).coerceAtLeast(0L))
        else noEventTs8285.computeIfAbsent(src) { AtomicLong(0) }.incrementAndGet()
        // V5.0.9652 — write straight into primitive TapeBuf9652 (zero Trade object retained, no signature field at all).
        val cleanSol = if (sol.isFinite() && sol > 0.0) sol else 0.0
        val cleanQty = if (tokenQty.isFinite() && tokenQty > 0.0) tokenQty else 0.0
        val live9515 = !historyOnly8751 && !backfill9515   // V5.0.9515 — a REST backfill print is history here too
        // One provenance bit survives the compact ring. No transaction strings are retained.
        add8169(mint, at, priceSol, cleanSol, isBuy, false, src, resolvedPool, recvMs, cleanQty, false, eventKnown,
            liveSigned9885 = live9515 && sig.isNotBlank())
        val q = tapes[mint]
        val newest = q != null && synchronized(q) { q.size > 0 && q.lastAtMs() == at }
        val needExecutedTrade = live9515 && newest && cleanSol > 0.0 && cleanQty > 0.0 && recvMs - at in 0L..5_000L && onExecutedTrade != null
        val needLabTrade = live9515 && eventKnown && sig.isNotBlank() &&
            (verdict8750 == PrintWitness8750.Verdict.RESERVES || verdict8750 == PrintWitness8750.Verdict.WITNESSED) &&
            cleanQty > 0.0 && cleanSol > 0.0
        if (needExecutedTrade || needLabTrade) {
            val t = Trade(at, priceSol, cleanSol, isBuy, source = src, pool = resolvedPool, signature = "", recvMs = recvMs,
                tokenQty = cleanQty, sourceTimeKnown8386 = eventKnown)
            if (needExecutedTrade && freshExecutedMark(t, recvMs)) try { onExecutedTrade?.invoke(mint, t) } catch (_: Throwable) {}
            if (needLabTrade) try { NativeZoneLab9058.witnessedTrade9058(mint, t) } catch (_: Exception) {}
        }
        if (live9515 && eventKnown && cleanSol > 0 && cleanQty > 0)
            com.lifecyclebot.network.HeliusCurveTape8354.onValidEvent8386(mint, eventMs, recvMs)
        return true
    }

    // ── V5.0.9515 §A_PRINT_AHEAD_OF_THE_PHONE_CLOCK_IS_STILL_A_PRINT — the 14 Dec 22:01 capture: eventMs > recvMs refused
    //    >= 1,068 fresh prints as OUT_OF_BAND (chain second stamped ahead of the phone clock). The live consumers already
    //    take a print up to 5 s ahead (LaunchSniper8748 / RunnerModel8861 / LaunchAge9073 / SmartMoney8756: -5_000L); the
    //    tape now takes it at its receipt within that, and refuses beyond it as FUTURE_STAMP_9515, the skew counted. ──
    internal const val FUTURE_STAMP_TOL_MS_9515 = 5_000L
    private val SKEW_EDGES_MS_9515 = longArrayOf(1_000L, 2_000L, 5_000L)
    private val skewHist9515 = java.util.concurrent.atomic.AtomicLongArray(SKEW_EDGES_MS_9515.size + 1)
    private val futureAccepted9515 = AtomicLong(0L)
    private val futureRefused9515 = AtomicLong(0L)
    private val backfillKeptOut9515 = AtomicLong(0L)

    /** Pure: the time a print stamped [eventMs] and received [recvMs] is taken at; -1 = refused (FUTURE_STAMP_9515). */
    internal fun stampAt9515(eventMs: Long, recvMs: Long): Long = when {
        eventMs <= recvMs -> eventMs
        eventMs - recvMs <= FUTURE_STAMP_TOL_MS_9515 -> recvMs
        else -> -1L
    }

    /** [stampAt9515], with the skew of every print stamped ahead counted. */
    internal fun admitStamp9515(eventMs: Long, recvMs: Long): Long {
        val at = stampAt9515(eventMs, recvMs)
        if (eventMs > recvMs) {
            val skew = eventMs - recvMs
            skewHist9515.incrementAndGet(SKEW_EDGES_MS_9515.indexOfFirst { skew < it }.let { if (it < 0) SKEW_EDGES_MS_9515.size else it })
            (if (at < 0L) futureRefused9515 else futureAccepted9515).incrementAndGet()
            if (at < 0L) try { PipelineHealthCollector.labelInc("FUTURE_STAMP_9515") } catch (_: Throwable) {}
        }
        return at
    }

    /** launchEvidence8750: a REST backfill print kept out of the live consumers; its lag goes to the sniper's backfill histogram. */
    private fun backfillKeptOutOfLive9515(eventMs: Long, recvMs: Long) {
        backfillKeptOut9515.incrementAndGet()
        LaunchSniper8748.noteBackfillLag9515(eventMs, recvMs)
    }

    /** Report: prints stamped ahead (taken / refused, by skew) and backfill prints kept out of the live consumers. */
    internal fun line9515(): String = "futureStamp9515{taken=${futureAccepted9515.get()} refused=${futureRefused9515.get()} skew{" +
        SKEW_EDGES_MS_9515.indices.joinToString(" ") { "<${SKEW_EDGES_MS_9515[it] / 1000}s=${skewHist9515.get(it)}" } +
        " >=${SKEW_EDGES_MS_9515.last() / 1000}s=${skewHist9515.get(SKEW_EDGES_MS_9515.size)}} tol=${FUTURE_STAMP_TOL_MS_9515 / 1000}s} " +
        "backfillKeptOutOfLive9515=${backfillKeptOut9515.get()}"

    /** V5.0.8285 — did [source] deliver a SIGNED print of [mint] inside [windowMs]? (signature dedup is then authoritative) */
    fun signedFrom8285(mint: String, source: String, nowMs: Long, windowMs: Long): Boolean =
        lastSigned8285["$source|$mint"]?.let { nowMs - it in 0L..windowMs } == true

    const val VENUE_CURVE_8285 = "pump.curve"
    const val VENUE_AMM_8285 = "pump.amm"
    const val SRC_PUMPPORTAL_8285 = "pumpportal"
    const val SRC_GECKO_8285 = "gecko"

    /** Pure: the venue key of a print — its pool address when known, else the venue its feed implies ("" = unknown). */
    internal fun poolKey8285(source: String, pool: String): String = when {
        pool.isNotBlank() -> pool.trim()
        source == SRC_CURVE_8169 -> VENUE_CURVE_8285
        source == SRC_PUMPSWAP_8169 -> VENUE_AMM_8285
        else -> ""
    }

    /**
     * Pure: the one venue a mint's tape is read from — the pool of the newest executed print that names one, else of the
     * newest print that names one ("" = no print names a venue). Two pools of one token never blend into one series.
     */
    internal fun venueOf8285(trades: List<Trade>): String =
        trades.lastOrNull { !it.priceOnly && it.pool.isNotBlank() }?.pool
            ?: trades.lastOrNull { it.pool.isNotBlank() }?.pool ?: ""

    /** Pure: the prints compatible with [venue]: the venue's own, plus prints whose feed named no venue. */
    internal fun sameVenue8285(trades: List<Trade>, venue: String): List<Trade> =
        if (venue.isBlank()) trades else trades.filter { it.pool.isBlank() || it.pool == venue }

    /** Pure: transaction-count buy share (0..100) of executed prints' sides, or null below [MIN_TRADES_BP] trades. */
    fun buyPressureTx8285(sides: List<Boolean>): Double? {
        if (sides.size < MIN_TRADES_BP) return null
        return sides.count { it } * 100.0 / sides.size
    }

    private fun noteLatency8285(source: String, ms: Long) {
        val d = latency8285.computeIfAbsent(source) { java.util.ArrayDeque() }
        synchronized(d) { d.addLast(ms); while (d.size > 200) d.pollFirst() }
    }

    private fun latencyLine8285(): String = latency8285.entries.sortedBy { it.key }.joinToString(",") { e ->
        val xs = synchronized(e.value) { e.value.toList() }.sorted()
        if (xs.isEmpty()) "${e.key}=-" else "${e.key}:n=${xs.size},p50=${xs[xs.size / 2]}ms,max=${xs.last()}ms"
    }.ifBlank { "-" }

    /**
     * V5.0.8169 — a pool-state price for [mint] (SOL per token) from the pool the trades execute on: the bonding-curve
     * account (CurveTicks7968) or the PumpSwap vault pair (GradTicks8018). Price only: it feeds the tape's change and
     * shape, never its buy pressure (no side, no size) and never [prints8128].
     */
    fun notePrice8169(mint: String, priceSol: Double, source: String, atMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || !priceSol.isFinite() || priceSol <= 0.0) return
        // V5.0.9311 / V5.0.9652 — retain interned source and venue without duplicate strings.
        val internedSrc = MemoryBounds8289.intern8289(source)
        val internedPool = MemoryBounds8289.intern8289(poolKey8285(internedSrc, ""))
        add8169(mint, atMs, priceSol, 0.0, false, true, internedSrc, internedPool, atMs, 0.0, false, false)
    }

    private fun add8169(
        mint: String, atMs: Long, priceSol: Double, sol: Double, isBuy: Boolean, priceOnly: Boolean,
        source: String, pool: String, recvMs: Long, tokenQty: Double, inferred: Boolean, sourceTimeKnown: Boolean,
        liveSigned9885: Boolean = false,
    ) {
        val srcId = MintInterner9650.intern(source)
        val poolId = MintInterner9650.intern(pool)
        val q = tapes[mint] ?: (if (priceOnly) null else hydrate9960(mint, skipAt = atMs, skipBuy = isBuy)) ?: tapes.computeIfAbsent(mint) { TapeBuf9652() }
        synchronized(q) {
            if (!priceOnly && q.runPrefix == null && q.runOriginMs() == 0L)
                q.rememberRunBirth(RunnerHunter9230.barBirthMs(mint))
            q.insertOrdered(atMs, priceSol, sol, isBuy, priceOnly, srcId, poolId, recvMs, tokenQty, inferred, sourceTimeKnown, liveSigned9885)
            val newest = maxOf(atMs, q.lastAtMs())
            while (q.size > MAX_TRADES || (q.size > 0 && newest - q.firstAtMs() > KEEP_MS)) q.removeFirst()
        }
        bumpVersion8681(mint)
        if (priceOnly) {
            // V5.0.8285 FEATURE_ARRIVED_PRICE(mint)
            try { FeatureRevision8283.bumpThrottled8286(mint, FeatureKind8283.PRICE) } catch (_: Throwable) {}  // V5.0.8286
            (if (inferred) inferred8285 else priceOnly8285).incrementAndGet()
        } else {
            // V5.0.8285 FEATURE_ARRIVED_TAPE(mint)
            try { FeatureRevision8283.bumpThrottled8286(mint, FeatureKind8283.TAPE) } catch (_: Throwable) {}  // V5.0.8286
            executed8285.incrementAndGet()
            // V5.0.9893 (R910) — a lane that waited on this coin's own tape is asked again on its next executed print
            if (!inferred) try { InputLanded9411.landed9411(mint, InputLanded9411.TAPE_9411, recvMs) } catch (_: Throwable) {}
        }
        notes.incrementAndGet()
        bySource8169.computeIfAbsent(source.ifBlank { "other" }) { AtomicLong(0) }.incrementAndGet()
        if (tapes.size > MAX_MINTS) {
            val drop = tapes.entries.sortedBy { e -> synchronized(e.value) { e.value.lastAtMs() } }.take(MAX_MINTS / 10)
            for (e in drop) { tapes.remove(e.key); forget8681(e.key) }
        }
    }

    data class Shape(val runupPct: Double, val vsPeak: Double, val ddPct: Double)
    // V5.0.8285 — [bp] stays the SOL-volume buy share; [bpTx8285] the transaction-count buy share, stated separately (a
    // few large buys and many small sells read differently on each); [buys8285]/[sells8285] the executed prints counted;
    // [venue8285] the one venue the readings came from ("" = no print named one).
    data class Read(
        val bp: Double?, val chg: Pair<Double, Double>?, val shape: Shape?,
        val bpTx8285: Double? = null, val buys8285: Int = 0, val sells8285: Int = 0, val venue8285: String = "",
        // A price-only tick can move the close but cannot refresh executed buyer evidence.
        val flowAtMs: Long = 0L, val markAtMs: Long = 0L,
        internal val validThroughMs: Long = Long.MAX_VALUE,
        // Keep the raw volume and side-count diagnostics. Lanes need six sized trades.
        val executedBp: Double? = null,
        val sixthExecutionAt: Long = 0L,
    )

    /** Pure: SOL-volume buy share (0..100) of [trades], or null below [MIN_TRADES_BP] trades / no volume. */
    fun buyPressure8100(buys: List<Pair<Boolean, Double>>): Double? {
        if (buys.size < MIN_TRADES_BP) return null
        val tot = buys.sumOf { it.second }
        if (!(tot > 0.0)) return null
        return buys.filter { it.first }.sumOf { it.second } / tot * 100.0
    }

    /** Pure: run-up from the local low, current vs peak, drawdown from peak over [closes] (>= 3), as the stage router does. */
    fun shape8100(closes: List<Double>): Shape? {
        if (closes.size < 3 || closes.any { !it.isFinite() || it <= 0.0 }) return null
        val local = closes.takeLast(24)
        val cur = local.last(); val peak = local.maxOrNull() ?: return null; val low = local.minOrNull() ?: return null
        return Shape(((cur - low) / low * 100.0).coerceAtLeast(0.0), (cur / peak).coerceIn(0.0, 2.0), ((peak - cur) / peak * 100.0).coerceAtLeast(0.0))
    }

    internal const val YOUNG_BAR_MS_8220 = 15_000L
    internal const val YOUNG_MIN_SPAN_MS_8220 = 30_000L
    private val youngShapes8220 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure-ish (V5.0.9652): 15-second-bar shape directly over [q] within the last 3 minutes using fixed DoubleArray buckets (zero list/map allocation). */
    private fun youngShape8220(q: TapeBuf9652, venueId: Int, nowMs: Long): Shape? {
        val baseBar = (nowMs - 3L * 60_000L) / YOUNG_BAR_MS_8220
        val barCount = 13 // covers 0..180 s in 15 s steps
        val closes = DoubleArray(barCount)
        val seen = BooleanArray(barCount)
        for (pass in 0..1) {
            val wantPriceOnly = pass == 1
            var count = 0
            var firstAt = 0L
            var lastAt = 0L
            var barsSeen = 0
            for (bi in 0 until barCount) seen[bi] = false
            for (i in 0 until q.size) {
                if (q.recvMsAt(i) > nowMs) continue
                val po = q.isPriceOnlyAt(i)
                if (po != wantPriceOnly) continue
                if (venueId != 0) {
                    val pid = q.poolIdAt(i)
                    if (pid != 0 && pid != venueId) continue
                }
                val t = q.atMsAt(i)
                val px = q.priceSolAt(i)
                if (nowMs - t !in 0L..3L * 60_000L || !px.isFinite() || px <= 0.0) continue
                count++
                if (firstAt == 0L || t < firstAt) firstAt = t
                if (t > lastAt) lastAt = t
                val bi = (t / YOUNG_BAR_MS_8220 - baseBar).toInt()
                if (bi in 0 until barCount) {
                    if (!seen[bi]) { seen[bi] = true; barsSeen++ }
                    closes[bi] = px
                }
            }
            if (count >= 3) {
                if (lastAt - firstAt < YOUNG_MIN_SPAN_MS_8220 || barsSeen < 3) return null
                var cur = 0.0; var peak = 0.0; var low = Double.POSITIVE_INFINITY
                for (bi in 0 until barCount) {
                    if (!seen[bi]) continue
                    val p = closes[bi]
                    cur = p
                    if (p > peak) peak = p
                    if (p < low) low = p
                }
                if (peak <= 0.0 || !low.isFinite() || low <= 0.0) return null
                return Shape(((cur - low) / low * 100.0).coerceAtLeast(0.0), (cur / peak).coerceIn(0.0, 2.0), ((peak - cur) / peak * 100.0).coerceAtLeast(0.0)).also {
                    youngShapes8220.incrementAndGet()
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (wantPriceOnly) "TAPE_YOUNG_SHAPE_CURVE_8236" else "TAPE_YOUNG_SHAPE_15S_8220") } catch (_: Throwable) {}
                }
            }
        }
        return null
    }

    /** Pure: the 15-second-bar shape of one source's prints spanning >= 30 s, or null. */
    internal fun youngShapeOf8236(src: List<Trade>, curve: Boolean): Shape? {
        if (src.size < 3 || src.last().atMs - src.first().atMs < YOUNG_MIN_SPAN_MS_8220) return null
        val bars = src.groupBy { it.atMs / YOUNG_BAR_MS_8220 }.toSortedMap().values.map { it.last().priceSol }
        if (bars.size < 3) return null
        return shape8100(bars)?.also {
            youngShapes8220.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (curve) "TAPE_YOUNG_SHAPE_CURVE_8236" else "TAPE_YOUNG_SHAPE_15S_8220") } catch (_: Throwable) {}
        }
    }

    /** LanePlaybook7907: the tape's readings for [mint] now, each null when the tape cannot state it. */
    fun read8100(mint: String, nowMs: Long = System.currentTimeMillis()): Read? {
        val q = tapes[mint] ?: return null
        // V5.0.8681 — every lane reads the same coin in the same cycle (8680: reads=257,124 in 98 min, ~86 feature evals/s).
        val version = tapeVersion8681[mint]?.get() ?: 0L
        readCache8681[mint]?.let { c ->
            if (c.version == version && nowMs - c.atMs in 0L..READ_TTL_MS_8681 &&
                (c.read == null || nowMs <= c.read.validThroughMs)) {
                readCacheHits8681.incrementAndGet()
                c.read?.let { r -> reads.incrementAndGet(); if (r.bp != null || r.chg != null || r.shape != null) filled.incrementAndGet() }
                return c.read
            }
        }
        val computed = compute8100(mint, q, nowMs)
        if (readCache8681.size > MAX_MINTS * 2) readCache8681.clear()
        // A historical prefix may change as soon as the next already-stored print becomes visible.
        if (computed != null && synchronized(q) { q.size == 0 || q.atMsAt(q.size - 1) <= nowMs })
            readCache8681[mint] = CachedRead8681(version, nowMs, computed)
        return computed
    }

    // ── V5.0.8681 — tape versions and the short-lived read cache ──
    private class CachedRead8681(val version: Long, val atMs: Long, val read: Read?)
    internal const val READ_TTL_MS_8681 = 1_000L
    private val readCache8681 = ConcurrentHashMap<String, CachedRead8681>()
    private val tapeVersion8681 = ConcurrentHashMap<String, AtomicLong>()
    private val tapeSequence9302 = AtomicLong()
    private val readCacheHits8681 = AtomicLong(0)
    private fun bumpVersion8681(mint: String) {
        tapeVersion8681.computeIfAbsent(mint) { AtomicLong(0) }
            .accumulateAndGet(tapeSequence9302.incrementAndGet()) { held, next -> maxOf(held, next) }
    }
    /** Changes on every accepted/trimmed tape mutation, including within a throttled shared feature wake. */
    internal fun revision9302(mint: String): Long = tapeVersion8681[mint]?.get() ?: 0L
    private fun forget8681(mint: String) { tapeVersion8681.remove(mint); readCache8681.remove(mint) }

    // V5.0.9652 — zero-copy single-venue aggregation over primitive TapeBuf9652 (no toList/filter/groupBy/toSortedMap).
    private fun compute8100(mint: String, q: TapeBuf9652, nowMs: Long): Read? {
        val venueId: Int
        val lastAt: Long
        val lastPx: Double
        var flowAt = 0L
        var validThrough = Long.MAX_VALUE
        var sized = 0
        var sixthAt = 0L
        val flowBuys9333: Int
        val flowSells9333: Int
        val flowSol9333: Double
        val buySol9333: Double
        val px5m: Double
        val px1h: Double
        val shape: Shape?
        val splitDetected: Boolean
        synchronized(q) {
            if (q.size == 0) return null
            venueId = venueIdLocked9652(q, false, nowMs, observedByCutoff = true)
            var lastIdx = -1
            var matched = 0
            var visible = 0
            var buys = 0; var sells = 0
            var flowSol = 0.0; var buySol = 0.0
            val cut5m = nowMs - 5L * 60_000L
            val cut1h = nowMs - 60L * 60_000L
            var b5m = Double.NaN; var b1h = Double.NaN
            val baseMin = (nowMs - 24L * 60_000L) / 60_000L
            val closes = DoubleArray(25)
            val seenMin = BooleanArray(25)
            var minsSeen = 0
            for (i in 0 until q.size) {
                if (q.atMsAt(i) > nowMs) continue
                if (q.recvMsAt(i) > nowMs) {
                    validThrough = minOf(validThrough, q.recvMsAt(i) - 1L)
                    continue
                }
                visible++
                if (venueId != 0) {
                    val pid = q.poolIdAt(i)
                    if (pid != 0 && pid != venueId) continue
                }
                matched++
                lastIdx = i
                val t = q.atMsAt(i)
                val px = q.priceSolAt(i)
                val age = nowMs - t
                // Even without another print the rolling base can change during a cached second.
                if (t > cut5m) validThrough = minOf(validThrough, t + 300_000L - 1L)
                if (t > cut1h) validThrough = minOf(validThrough, t + 3_600_000L - 1L)
                if (!q.isPriceOnlyAt(i) && age in 0L..BP_WINDOW_MS) {
                    val s = q.solAt(i)
                    if (s > 0.0 && s.isFinite()) { flowAt = t; sized++ }
                    validThrough = minOf(validThrough, t + BP_WINDOW_MS)
                    flowSol += s
                    if (q.isBuyAt(i)) { buys++; buySol += s } else sells++
                }
                if (t <= cut5m) b5m = px
                if (t <= cut1h) b1h = px
                if (age in 0L..24L * 60_000L && px.isFinite() && px > 0.0) {
                    val bi = (t / 60_000L - baseMin).toInt()
                    if (bi in 0..24) {
                        if (!seenMin[bi]) { seenMin[bi] = true; minsSeen++ }
                        closes[bi] = px
                    }
                }
            }
            // Find the newest complete sample without allocating or mixing two venues.
            if (sized >= MIN_TRADES_BP) {
                var needed = MIN_TRADES_BP
                for (i in lastIdx downTo 0) {
                    if (q.isPriceOnlyAt(i) || q.recvMsAt(i) > nowMs) continue
                    if (venueId != 0 && q.poolIdAt(i) != 0 && q.poolIdAt(i) != venueId) continue
                    if (q.solAt(i) > 0.0 && q.solAt(i).isFinite() && --needed == 0) {
                        sixthAt = q.atMsAt(i)
                        break
                    }
                }
            }
            splitDetected = matched < visible
            if (lastIdx < 0) return null
            lastAt = q.atMsAt(lastIdx)
            if (nowMs - lastAt > FRESH_MS) return null
            lastPx = q.priceSolAt(lastIdx)
            flowBuys9333 = buys; flowSells9333 = sells
            flowSol9333 = flowSol; buySol9333 = buySol
            px5m = b5m; px1h = b1h
            shape = if (minsSeen >= 3) {
                // Keep exact last-24-minute-bar semantics.
                val startIdx = if (minsSeen > 24) {
                    var skip = minsSeen - 24
                    var idx = 0
                    while (idx <= 24 && skip > 0) { if (seenMin[idx]) skip--; idx++ }
                    idx
                } else 0
                var cur = 0.0; var peak = 0.0; var low = Double.POSITIVE_INFINITY; var valid = true
                for (bi in startIdx..24) {
                    if (!seenMin[bi]) continue
                    val p = closes[bi]
                    if (!p.isFinite() || p <= 0.0) { valid = false; break }
                    cur = p
                    if (p > peak) peak = p
                    if (p < low) low = p
                }
                if (valid && peak > 0.0 && low.isFinite() && low > 0.0) {
                    Shape(((cur - low) / low * 100.0).coerceAtLeast(0.0), (cur / peak).coerceIn(0.0, 2.0), ((peak - cur) / peak * 100.0).coerceAtLeast(0.0))
                } else null
            } else null ?: youngShape8220(q, venueId, nowMs)
        }
        if (splitDetected) venueSplitReads8285.incrementAndGet()
        reads.incrementAndGet()
        val venue8285 = MintInterner9650.resolve(venueId)
        val flowCount9333 = flowBuys9333 + flowSells9333
        val bp = if (flowCount9333 >= MIN_TRADES_BP && flowSol9333 > 0.0) buySol9333 / flowSol9333 * 100.0 else null
        val bpTx8285 = if (flowCount9333 >= MIN_TRADES_BP) flowBuys9333 * 100.0 / flowCount9333 else null
        val chg = run {
            val launchAt = try { com.lifecyclebot.network.PumpCurveKeys7269.createdAtMs7280(mint) } catch (_: Throwable) { null }
            // V5.0.9947 (R617) — a young coin's change is measured from its launch base (LaunchFacts8840.launchBaseSol9946, R940): the
            //    close of its creation second, never below the create frame. The frame alone read a bundled launch (DRIPNODE: three
            //    wallets 37.3 SOL in the create slot, x5.28) as about +400 % in its first minutes. Read only while a window is young.
            val launchPx = if (px5m.isFinite() && px1h.isFinite()) null
                else try { LaunchFacts8840.launchBaseSol9946(mint, nowMs) } catch (_: Throwable) { null }
            val base5m = LaunchCohort8173.windowBase8173(px5m.takeIf { it.isFinite() }, launchPx, launchAt, nowMs, 5L * 60_000L) ?: return@run null
            val base1h = LaunchCohort8173.windowBase8173(px1h.takeIf { it.isFinite() }, launchPx, launchAt, nowMs, 60L * 60_000L) ?: return@run null
            if (launchAt != null) {
                if (!px5m.isFinite()) validThrough = minOf(validThrough, launchAt + 300_000L)
                if (!px1h.isFinite()) validThrough = minOf(validThrough, launchAt + 3_600_000L)
            }
            (lastPx / base5m - 1.0) * 100.0 to (lastPx / base1h - 1.0) * 100.0
        }
        if (bp != null || chg != null || shape != null) filled.incrementAndGet()
        return Read(bp, chg, shape, bpTx8285, flowBuys9333, flowSells9333, venue8285,
            flowAt, lastAt, minOf(validThrough, lastAt + FRESH_MS),
            bp?.takeIf { sized >= MIN_TRADES_BP && flowSol9333.isFinite() && it.isFinite() && it in 0.0..100.0 }, sixthAt)
    }

    /** LanePlaybook7907: an input the usual source left unobserved was filled from the trade tape. */
    fun noteFilled8100(feature: String) {
        try { PipelineHealthCollector.labelInc("TRADE_TAPE_FILLED_8100_$feature") } catch (_: Throwable) {}
    }

    internal fun entryFlow8506(mint: String, nowMs: Long, afterMs: Long): com.lifecyclebot.engine.market.EntryFlow8506? {
        val q = tapes[mint] ?: return null
        return synchronized(q) { entryFlowOf8506(q, nowMs, afterMs) }
    }

    internal fun entryFlowOf8506(q: TapeBuf9652, nowMs: Long, afterMs: Long): com.lifecyclebot.engine.market.EntryFlow8506? {
        var firstAt = Long.MAX_VALUE; var firstPx = 0.0
        var lastAt = Long.MIN_VALUE; var lastPx = 0.0
        var buys = 0; var count = 0; var volume = 0.0
        q.forEachExecution(nowMs, BP_WINDOW_MS, includeInferred = false) { t, px, s, buyCount ->
            if (!s.isFinite() || s <= 0.0) return@forEachExecution
            // insertOrdered preserves time order and insertion order for ties.
            if (count == 0) { firstAt = t; firstPx = px }
            lastAt = t; lastPx = px
            count++
            buys += buyCount
            volume += s
        }
        val sells = count - buys
        if (buys + sells < 3 || firstAt == Long.MAX_VALUE || lastAt == Long.MIN_VALUE || lastAt <= maxOf(firstAt, afterMs)) return null
        return com.lifecyclebot.engine.market.EntryFlow8506(lastAt, buys, sells, volume,
            (lastPx / firstPx - 1.0) * 100.0).takeIf { it.usable(nowMs) }
    }

    /** V5.0.8128 — one executed curve print (SOL per token, SOL size), read by the chart backfill's keyless local rung. */
    data class Print8128(val atMs: Long, val priceSol: Double, val sol: Double, val isBuy: Boolean,
                         val source: String = "", val pool: String = "",   // V5.0.8285 — provenance
                         val priceOnly: Boolean = false)   // V5.0.8287 — a price observation, never a trade (no side, no size)

    /** V5.0.8128 — [mint]'s executed prints inside [windowMs] before [nowMs], oldest first (a copy; the tape is not changed). */
    fun prints8128(mint: String, nowMs: Long, windowMs: Long): List<Print8128> {
        val q = tapes[mint] ?: return emptyList()
        // V5.0.8285 — the bars are built from ONE venue's executed prints (a second pool never blends into its OHLCV).
        return synchronized(q) { printsOf9211(q, nowMs, windowMs) }   // V5.0.9211 — one pass, only the window's prints are built
    }

    /**
     * V3's completed 30s bars use exactly prints8128's own selected venue and end-clock.
     * Copy primitive rows under the existing tape lock; Rust runs only after releasing it.
     * No Print8128 allocation, no source/venue strings. Includes inferred rows exactly as
     * prints8128 does. A full scratch buffer is a fallback, never a truncated window.
     */
    internal fun copyCoinWindow9864(mint: String, end: Long, windowMs: Long, out: LongArray, minRows: Int): Int {
        val q = tapes[mint] ?: return 0
        return synchronized(q) { copyCoinWindowOf9864(q, end, windowMs, out, minRows) }
    }

    /** Caller holds the tape lock. Pure snapshot, also exercised against printsOf9211 in wrapped rings. */
    internal fun copyCoinWindowOf9864(q: TapeBuf9652, end: Long, windowMs: Long, out: LongArray, minRows: Int): Int {
        // Small rings stay on Kotlin to avoid JNI overhead. This is a performance switch,
        // NOT a minimum-print or admission gate; -1 always means rerun the original reader.
        if (q.size < minRows) return -1
        val start = end - windowMs
        var n = 0
        q.forEachExecution(end, windowMs, includeInferred = true) { at, price, sol, buy ->
            if (n >= out.size / 4) return -1
            val i = n++ * 4
            out[i] = at - start
            out[i + 1] = price.toRawBits()
            out[i + 2] = sol.toRawBits()
            out[i + 3] = buy.toLong()
        }
        return if (n < minRows) -1 else n
    }

    /*
     * V5.0.9211 §A_TAPE_READ_BUILDS_ONLY_WHAT_IT_RETURNS — owner, 3 Dec: "getting pretty annoyed with you knowing about
     * stuff and not fixing it". The 3 Dec 03:08 report (5.0.9207, 626 s up): GC count=880 blocking=125 blockingMs=94587
     * allocatedMB=85140 — 136 MB allocated a second, the collector the largest CPU user (HeapTaskDaemon 336 s). Every one of
     * the six sessions whose blocking collections covered 75 %+ of the session had a median print lag of 8 s or more
     * (docs/DATA_MAP.md section 317). The 00:46 heap map names `TradeTape8100$Print8128 < Object[] < ArrayList <
     * ArrayList$Itr` among what is built and dropped: [prints8128], [observedPrints8287] and [executedCount8287] each copied
     * the coin's WHOLE tape (up to MAX_TRADES) and then made up to three more lists of it before the window was applied,
     * from 17 call sites, several a decision. They now read the tape once under its lock and build only the prints they
     * return. Same venue rule ([venueOf8285] / [sameVenue8285]), same window, same order, same values.
     */
    /** Pure (V5.0.9652): [venueLocked9211] returning interned venue ID directly over [TapeBuf9652]. */
    internal fun venueIdLocked9652(q: TapeBuf9652, execOnly: Boolean, asOf: Long = Long.MAX_VALUE,
        observedByCutoff: Boolean = false): Int = q.venueIdLocked(execOnly, asOf, observedByCutoff)

    /** Pure: [venueOf8285] read on the tape itself, newest first; [execOnly] = over its executed prints alone. */
    internal fun venueLocked9211(q: ArrayDeque<Trade>, execOnly: Boolean, asOf: Long = Long.MAX_VALUE): String {
        var anyPool = ""
        var i = q.size - 1
        while (i >= 0) {
            if (q[i].atMs > asOf) { i--; continue }
            val t = q[i]
            if (t.pool.isNotBlank()) {
                if (!t.priceOnly) return t.pool
                if (!execOnly && anyPool.isEmpty()) anyPool = t.pool
            }
            i--
        }
        return anyPool
    }

    /**
     * V5.0.9727 §ONE_READ_OF_THE_TAPE_SERVES_THE_WHOLE_CHECK — P0-02 of the 24 Dec repair order. The 5.0.9724 report: 5.1 GB
     * allocated a minute and 52 % of the clock in blocking collections. Profiled on the real sheet build (24 coins of 300
     * prints each), 42 % of a coin check's garbage was this copy: every lane's stage read built the same hour of the same
     * tape again. A read is now shared while it is provably the same answer: the same tape, no print added or dropped since,
     * and no print inside it leaving, or outside it entering, the window at the asked clock ([fromMs]..[untilMs]). The
     * table is fixed ([SHARED_SLOTS_9727]); a different tape in the slot replaces it. The list is never changed once built.
     */
    private class SharedPrints9727(tape: TapeBuf9652, val version: Long, val windowMs: Long, val fromMs: Long,
                                   val untilMs: Long, prints: List<Print8128>) {
        // Weak: sharing serves the reads of one check, and must never keep a dropped tape or an old copy on the heap.
        private val tapeRef = java.lang.ref.WeakReference(tape)
        private val printsRef = java.lang.ref.WeakReference(prints)
        fun answers(q: TapeBuf9652, nowMs: Long, window: Long): List<Print8128>? =
            if (version == q.version9727 && windowMs == window && nowMs in fromMs..untilMs && tapeRef.get() === q) printsRef.get() else null
    }
    private const val SHARED_SLOTS_9727 = 64
    private val sharedPrints9727 = java.util.concurrent.atomic.AtomicReferenceArray<SharedPrints9727?>(SHARED_SLOTS_9727)
    private fun sharedSlot9727(q: TapeBuf9652, windowMs: Long): Int =
        ((System.identityHashCode(q) * 31 + windowMs.hashCode()) and Int.MAX_VALUE) % SHARED_SLOTS_9727

    /**
     * V5.0.9728 — a print already built for this tape is handed out again. Each window asked of a coin (15 s to an hour), and each
     * new print, built the rest of its hour anew: the largest single share of a coin check's garbage. A print never changes, so an
     * equal one from the tape's last long read stands for it. Weak, as the shared reads are: nothing is kept for this.
     */
    private class BuiltPrints9728(tape: TapeBuf9652, val windowMs: Long, prints: List<Print8128>) {
        private val tapeRef = java.lang.ref.WeakReference(tape)
        private val printsRef = java.lang.ref.WeakReference(prints)
        fun of(q: TapeBuf9652): List<Print8128>? = if (tapeRef.get() === q) printsRef.get() else null
    }
    private val builtPrints9728 = java.util.concurrent.atomic.AtomicReferenceArray<BuiltPrints9728?>(SHARED_SLOTS_9727)
    private fun builtSlot9728(q: TapeBuf9652): Int = (System.identityHashCode(q) and Int.MAX_VALUE) % SHARED_SLOTS_9727
    private class PrintMaker9728(private val held: List<Print8128>?) {
        private var j = 0
        /** The last answer's size and a little: the list was grown from ten, copying itself at every step. */
        fun expected(tape: Int): Int = minOf(tape, (held?.size ?: 16) + 32)
        fun make(at: Long, px: Double, sol: Double, buy: Boolean, source: String, pool: String, po: Boolean): Print8128 {
            if (held != null) {   // both in time order
                while (j < held.size && held[j].atMs < at) j++
                var k = j
                while (k < held.size) {
                    val p = held[k]
                    if (p.atMs != at) break
                    if (p.priceSol.toRawBits() == px.toRawBits() && p.sol.toRawBits() == sol.toRawBits() && p.isBuy == buy &&
                        p.priceOnly == po && p.source == source && p.pool == pool) return p
                    k++
                }
            }
            return Print8128(at, px, sol, buy, source, pool, po)
        }
    }
    private fun keepBuilt9728(q: TapeBuf9652, windowMs: Long, out: List<Print8128>) {
        val slot = builtSlot9728(q)
        val last = builtPrints9728.get(slot)
        if (last == null || windowMs >= last.windowMs || last.of(q) == null) builtPrints9728.set(slot, BuiltPrints9728(q, windowMs, out))
    }

    /** Pure: [prints8128]'s answer for [TapeBuf9652]. The caller holds the tape's lock. */
    internal fun printsOf9211(q: TapeBuf9652, nowMs: Long, windowMs: Long): List<Print8128> {
        val slot = sharedSlot9727(q, windowMs)
        sharedPrints9727.get(slot)?.answers(q, nowMs, windowMs)?.let { return it }
        val venueId = venueIdLocked9652(q, true, nowMs)
        val maker = PrintMaker9728(builtPrints9728.get(builtSlot9728(q))?.of(q))
        val out = ArrayList<Print8128>(maker.expected(q.size))
        var from = if (q.size == 0) Long.MIN_VALUE else q.atMsAt(q.size - 1)  // never reuse across a venue change on rewind
        var until = Long.MAX_VALUE
        for (i in 0 until q.size) {
            if (q.isPriceOnlyAt(i)) continue
            if (venueId != 0) {
                val pid = q.poolIdAt(i)
                if (pid != 0 && pid != venueId) continue
            }
            val at = q.atMsAt(i)
            val age = nowMs - at
            if (age < 0L) { until = minOf(until, at - 1L); continue }                 // enters the window at its own clock
            if (age > windowMs) { from = maxOf(from, at + windowMs + 1L); continue }  // inside it for an earlier clock
            from = maxOf(from, at)
            until = minOf(until, at + windowMs)
            out.add(maker.make(at, q.priceSolAt(i), q.solAt(i), q.isBuyAt(i), q.sourceStrAt(i), q.poolStrAt(i), false))
        }
        keepBuilt9728(q, windowMs, out)
        // A later pool can replace the selected venue before any matching print expires.
        if (q.size == 0 || q.atMsAt(q.size - 1) <= nowMs)
            sharedPrints9727.set(slot, SharedPrints9727(q, q.version9727, windowMs, from, until, out))
        return out
    }

    /** Pure (V5.0.9727): the tape holds executed prints of its venue in [need] different minutes of the window. Builds nothing. */
    internal fun tradesAcrossMinutesOf9727(q: TapeBuf9652, nowMs: Long, windowMs: Long, need: Int): Boolean {
        val venueId = venueIdLocked9652(q, true, nowMs)
        var minutes = 0
        var last = Long.MIN_VALUE
        var i = q.size - 1
        while (i >= 0) {   // the tape is kept in time order, so a new minute is a different one from the last seen
            val at = q.atMsAt(i)
            val pid = q.poolIdAt(i)
            if (!q.isPriceOnlyAt(i) && nowMs - at in 0L..windowMs && (venueId == 0 || pid == 0 || pid == venueId)) {
                val minute = at / 60_000L
                if (minute != last) { last = minute; if (++minutes >= need) return true }
            }
            i--
        }
        return false
    }
    /** V5.0.9727 — a coin's tape as it stands: ([stamp]: changes with every print kept or dropped, [lastAtMs]). Null without a tape. */
    class TapeState9727(val stamp: Long, val lastAtMs: Long)
    fun state9727(mint: String): TapeState9727? {
        val q = tapes[mint] ?: return null
        return synchronized(q) { TapeState9727((System.identityHashCode(q).toLong() shl 32) or (q.version9727 and 0xffffffffL), q.lastAtMs()) }
    }
    fun tradesAcrossMinutes9727(mint: String, nowMs: Long, windowMs: Long, need: Int): Boolean {
        val q = tapes[mint] ?: return false
        return synchronized(q) { tradesAcrossMinutesOf9727(q, nowMs, windowMs, need) }
    }

    /** Pure: [prints8128]'s answer for the tape [q]. */
    internal fun printsOf9211(q: ArrayDeque<Trade>, nowMs: Long, windowMs: Long): List<Print8128> {
        val venue = venueLocked9211(q, true, nowMs)
        val out = ArrayList<Print8128>()
        for (i in 0 until q.size) {
            val t = q[i]
            if (t.priceOnly || nowMs - t.atMs !in 0L..windowMs) continue
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            out.add(Print8128(t.atMs, t.priceSol, t.sol, t.isBuy, t.source, t.pool))
        }
        return out
    }

    /** Pure: [observedPrints8287]'s answer for [TapeBuf9652]. */
    internal fun observedOf9211(q: TapeBuf9652, nowMs: Long, windowMs: Long): List<Print8128> {
        // V5.0.9727 — shared as [printsOf9211] is: each lane's native history read copied the same hour of the same tape again.
        val kind = -1L - windowMs   // this answer also carries the price-only marks, so it never stands in for the executed one
        val slot = sharedSlot9727(q, kind)
        sharedPrints9727.get(slot)?.answers(q, nowMs, kind)?.let { return it }
        val venueId = venueIdLocked9652(q, false, nowMs)
        val maker = PrintMaker9728(builtPrints9728.get(builtSlot9728(q))?.of(q))
        val out = ArrayList<Print8128>(maker.expected(q.size))
        var from = if (q.size == 0) Long.MIN_VALUE else q.atMsAt(q.size - 1)  // never reuse across a venue change on rewind
        var until = Long.MAX_VALUE
        for (i in 0 until q.size) {
            if (venueId != 0) {
                val pid = q.poolIdAt(i)
                if (pid != 0 && pid != venueId) continue
            }
            val px = q.priceSolAt(i)
            if (!px.isFinite() || px <= 0.0) continue
            val at = q.atMsAt(i)
            val age = nowMs - at
            if (age < 0L) { until = minOf(until, at - 1L); continue }
            if (age > windowMs) { from = maxOf(from, at + windowMs + 1L); continue }
            from = maxOf(from, at)
            until = minOf(until, at + windowMs)
            val po = q.isPriceOnlyAt(i)
            out.add(maker.make(at, px, if (po) 0.0 else q.solAt(i), q.isBuyAt(i) && !po, q.sourceStrAt(i), q.poolStrAt(i), po))
        }
        keepBuilt9728(q, windowMs, out)
        // A later pool can replace the selected venue before any matching print expires.
        if (q.size == 0 || q.atMsAt(q.size - 1) <= nowMs)
            sharedPrints9727.set(slot, SharedPrints9727(q, q.version9727, kind, from, until, out))
        return out
    }

    /** Pure: [observedPrints8287]'s answer for the tape [q]. */
    internal fun observedOf9211(q: ArrayDeque<Trade>, nowMs: Long, windowMs: Long): List<Print8128> {
        val venue = venueLocked9211(q, false, nowMs)
        val out = ArrayList<Print8128>()
        for (i in 0 until q.size) {
            val t = q[i]
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            if (nowMs - t.atMs !in 0L..windowMs || !t.priceSol.isFinite() || t.priceSol <= 0.0) continue
            out.add(Print8128(t.atMs, t.priceSol, if (t.priceOnly) 0.0 else t.sol, t.isBuy && !t.priceOnly, t.source, t.pool, t.priceOnly))
        }
        return out
    }

    /** Pure: [executedCount8287]'s answer for [TapeBuf9652]. */
    internal fun executedCountOf9211(q: TapeBuf9652, nowMs: Long, windowMs: Long): Int {
        val venueId = venueIdLocked9652(q, true, nowMs)
        var n = 0
        for (i in 0 until q.size) {
            if (q.isPriceOnlyAt(i) || nowMs - q.atMsAt(i) !in 0L..windowMs) continue
            if (venueId != 0) {
                val pid = q.poolIdAt(i)
                if (pid != 0 && pid != venueId) continue
            }
            n++
        }
        return n
    }

    /** Pure: [executedCount8287]'s answer for the tape [q]. */
    internal fun executedCountOf9211(q: ArrayDeque<Trade>, nowMs: Long, windowMs: Long): Int {
        val venue = venueLocked9211(q, true, nowMs)
        var n = 0
        for (i in 0 until q.size) {
            val t = q[i]
            if (t.priceOnly || nowMs - t.atMs !in 0L..windowMs) continue
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            n++
        }
        return n
    }

    /** Pure (V5.0.9352 / 9652): the SOL executed inside [windowMs] on [TapeBuf9652]. */
    internal fun executedSolOf9352(q: TapeBuf9652, nowMs: Long, windowMs: Long): Double {
        val venueId = venueIdLocked9652(q, true, nowMs)
        var sol = 0.0
        for (i in 0 until q.size) {
            if (q.isPriceOnlyAt(i) || nowMs - q.atMsAt(i) !in 0L..windowMs) continue
            if (venueId != 0) {
                val pid = q.poolIdAt(i)
                if (pid != 0 && pid != venueId) continue
            }
            val s = q.solAt(i)
            if (s.isFinite() && s > 0.0) sol += s
        }
        return sol
    }

    /** Pure (V5.0.9352): the SOL the executed prints of the tape [q] traded inside [windowMs] before [nowMs] (one venue, no price-only print). */
    internal fun executedSolOf9352(q: ArrayDeque<Trade>, nowMs: Long, windowMs: Long): Double {
        val venue = venueLocked9211(q, true, nowMs)
        var sol = 0.0
        for (i in 0 until q.size) {
            val t = q[i]
            if (t.priceOnly || nowMs - t.atMs !in 0L..windowMs) continue
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            if (t.sol.isFinite() && t.sol > 0.0) sol += t.sol
        }
        return sol
    }

    /** V5.0.9352 — the SOL [mint]'s witnessed executed prints traded inside [windowMs]; 0.0 when the tape has none (CurveTruth9352). */
    fun executedSol9352(mint: String, nowMs: Long, windowMs: Long): Double {
        val q = tapes[mint] ?: return 0.0
        return synchronized(q) { executedSolOf9352(q, nowMs, windowMs) }
    }

    /**
     * V5.0.8287 — [mint]'s observed PRICES inside [windowMs] before [nowMs], oldest first, from ONE venue: executed prints
     * and price-only prints (curve snapshots, pool-state prices) alike, each flagged. They state price and shape only: a
     * price-only print carries no size and no side (sol = 0), so no reader can count it as volume or buy pressure.
     * Null when the tape has never seen the mint.
     */
    fun observedPrints8287(mint: String, nowMs: Long, windowMs: Long): List<Print8128>? {
        val q = tapes[mint] ?: return null
        return synchronized(q) { observedOf9211(q, nowMs, windowMs) }   // V5.0.9211
    }

    /** V5.0.8287 — executed prints of [mint] inside [windowMs] (one venue), or null when the tape has never seen the mint. */
    fun executedCount8287(mint: String, nowMs: Long, windowMs: Long): Int? {
        val q = tapes[mint] ?: return null
        return synchronized(q) { executedCountOf9211(q, nowMs, windowMs) }   // V5.0.9211
    }

    /*
     * V5.0.9609 §THE_CHART_IS_READ_FROM_THE_COINS_OWN_TRADE_HISTORY — owner, 18 Dec 02:35: "it pulls the full token history
     * when it draws the data per mint. theres no excuse".
     */
    /** One venue's chart references. A price is NaN and its clock 0 when the tape holds no print for it. */
    class ChartMarks9609(val n: Int, val firstAtMs: Long, val newestAtMs: Long, val newestPx: Double,
                         val shortAtMs: Long, val shortPx: Double, val longAtMs: Long, val longPx: Double)

    /** Pure (V5.0.9652): [chartMarksOf9609] directly over [TapeBuf9652]. */
    internal fun chartMarksOf9609(q: TapeBuf9652, nowMs: Long, shortMs: Long, shortMaxAgeMs: Long, longMs: Long,
                                  longMaxAgeMs: Long, minSpanMs: Long): ChartMarks9609? {
        val venueId = venueIdLocked9652(q, false, nowMs, observedByCutoff = true)
        var n = 0
        var firstAt = 0L; var newestAt = 0L; var newestPx = Double.NaN
        var sOldAt = 0L; var sOldPx = Double.NaN; var sInAt = 0L; var sInPx = Double.NaN
        var lOldAt = 0L; var lOldPx = Double.NaN; var lInAt = 0L; var lInPx = Double.NaN
        for (i in 0 until q.size) {
            if (venueId != 0) {
                val pid = q.poolIdAt(i)
                if (pid != 0 && pid != venueId) continue
            }
            val at = q.atMsAt(i)
            val px = q.priceSolAt(i)
            val age = nowMs - at
            if (at <= 0L || age < 0L || q.recvMsAt(i) > nowMs || age > longMaxAgeMs || !px.isFinite() || px <= 0.0) continue
            n++
            if (firstAt == 0L || at < firstAt) firstAt = at
            if (at >= newestAt) { newestAt = at; newestPx = px }
            if (age >= shortMs) { if (age <= shortMaxAgeMs && at >= sOldAt) { sOldAt = at; sOldPx = px } }
            else if (age >= minSpanMs && (sInAt == 0L || at < sInAt)) { sInAt = at; sInPx = px }
            if (age >= longMs) { if (at >= lOldAt) { lOldAt = at; lOldPx = px } }
            else if (age >= minSpanMs && (lInAt == 0L || at < lInAt)) { lInAt = at; lInPx = px }
        }
        if (n == 0) return null
        val sAt = if (sOldAt > 0L) sOldAt else sInAt
        val lAt = if (lOldAt > 0L) lOldAt else lInAt
        return ChartMarks9609(n, firstAt, newestAt, newestPx, sAt, if (sOldAt > 0L) sOldPx else sInPx, lAt, if (lOldAt > 0L) lOldPx else lInPx)
    }

    /**
     * Pure: the chart references of the tape [q] at [nowMs] (one venue; executed prints and price observations). The
     * reference of a window is the newest print at or before its start and not older than its max age; a coin with no
     * such print uses its oldest print inside the window that is at least [minSpanMs] old. [n] counts the prints no older
     * than [longMaxAgeMs]. Null when the tape holds no usable print.
     */
    internal fun chartMarksOf9609(q: ArrayDeque<Trade>, nowMs: Long, shortMs: Long, shortMaxAgeMs: Long, longMs: Long,
                                  longMaxAgeMs: Long, minSpanMs: Long): ChartMarks9609? {
        val venue = venueLocked9211(q, false, nowMs)
        var n = 0
        var firstAt = 0L; var newestAt = 0L; var newestPx = Double.NaN
        var sOldAt = 0L; var sOldPx = Double.NaN; var sInAt = 0L; var sInPx = Double.NaN
        var lOldAt = 0L; var lOldPx = Double.NaN; var lInAt = 0L; var lInPx = Double.NaN
        for (i in 0 until q.size) {
            val t = q[i]
            if (venue.isNotBlank() && t.pool.isNotBlank() && t.pool != venue) continue
            val age = nowMs - t.atMs
            if (t.atMs <= 0L || age < 0L || age > longMaxAgeMs || !t.priceSol.isFinite() || t.priceSol <= 0.0) continue
            n++
            if (firstAt == 0L || t.atMs < firstAt) firstAt = t.atMs
            if (t.atMs >= newestAt) { newestAt = t.atMs; newestPx = t.priceSol }
            if (age >= shortMs) { if (age <= shortMaxAgeMs && t.atMs >= sOldAt) { sOldAt = t.atMs; sOldPx = t.priceSol } }
            else if (age >= minSpanMs && (sInAt == 0L || t.atMs < sInAt)) { sInAt = t.atMs; sInPx = t.priceSol }
            if (age >= longMs) { if (t.atMs >= lOldAt) { lOldAt = t.atMs; lOldPx = t.priceSol } }
            else if (age >= minSpanMs && (lInAt == 0L || t.atMs < lInAt)) { lInAt = t.atMs; lInPx = t.priceSol }
        }
        if (n == 0) return null
        val sAt = if (sOldAt > 0L) sOldAt else sInAt
        val lAt = if (lOldAt > 0L) lOldAt else lInAt
        return ChartMarks9609(n, firstAt, newestAt, newestPx, sAt, if (sOldAt > 0L) sOldPx else sInPx, lAt, if (lOldAt > 0L) lOldPx else lInPx)
    }

    /** V5.0.9737 — [read] on [mint]'s own tape under its lock, nothing copied; null when the tape has never seen the mint. */
    internal fun <T> onTape9737(mint: String, read: (TapeBuf9652) -> T): T? {
        val q = tapes[mint] ?: hydrate9960(mint) ?: return null
        return synchronized(q) { read(q) }
    }

    /**
     * V5.0.9960 (R620) — lanes worker, 31 Dec, on 5.0.9955: HcweHz (+2242 %) read NO_TAPE 258 times while LaunchHour8628's table
     * held 765 of its prints; 6wf1t9 was bought by CORE with wave NO_TAPE. This tape keeps 400 coins and 65 min, so a coin it
     * dropped, or never kept, read as having no trades. When [mint] has no tape here, its tape is rebuilt from the trades this
     * run holds of it outside the heap (TradeRing9958, never the table: this runs on deciding threads), its newest
     * [MAX_TRADES] within [KEEP_MS] of [nowMs], as executed chain-timed prints; null when the ring holds none. The print being
     * added ([skipAt], [skipBuy]) is already in the ring (LaunchHour8628.trade runs first) and is left to its own add.
     */
    private fun hydrate9960(mint: String, nowMs: Long = System.currentTimeMillis(), skipAt: Long = -1L, skipBuy: Boolean = false): TapeBuf9652? {
        // a coin rebuilt and dropped again is rebuilt at most once in 30 s: a tape is 800 prints, not something to make per read
        val last = hydrateAt9960[mint]
        if (last != null && nowMs - last in 0L until 30_000L) return null
        val b = synchronized(hydrateScratch9960) {
            val s = hydrateScratch9960
            val n = TradeRing9958.held9960(mint, nowMs - KEEP_MS, s)
            if (n <= 0) return null
            val from = maxOf(0, n - MAX_TRADES)
            val src = MintInterner9650.intern(SRC_RING_9960)
            val pools = IntArray(128) { -1 }
            var skip = skipAt > 0L
            TapeBuf9652().also { q ->
                for (i in from until n) {
                    if (skip && s.t[i] == skipAt && (s.buy[i].toInt() == 1) == skipBuy) { skip = false; continue }
                    val v = s.ven[i].toInt()
                    if (pools[v] < 0) pools[v] = MintInterner9650.intern(MemoryBounds8289.intern8289(TradeRing9958.venueName9960(mint, v)))
                    val qty = if (s.sol[i] > 0.0 && s.p[i] > 0.0) s.sol[i] / s.p[i] else 0.0
                    q.insertOrdered(s.t[i], s.p[i], s.sol[i], s.buy[i].toInt() == 1, false, src, pools[v], s.t[i], qty, false, true)
                }
            }.takeIf { it.size > 0 } ?: return null
        }
        val q = tapes.putIfAbsent(mint, b) ?: b
        if (q === b) {
            hydrated9960.incrementAndGet(); bumpVersion8681(mint)
            if (hydrateAt9960.size > 4_096) hydrateAt9960.clear()
            hydrateAt9960[mint] = nowMs
        }
        return q
    }
    private const val SRC_RING_9960 = "TRADE_RING_9960"
    private val hydrateScratch9960 by lazy { TradeRing9958.Scratch9958() }
    private val hydrated9960 = AtomicLong()
    private val hydrateAt9960 = ConcurrentHashMap<String, Long>()

    /** V5.0.9609 — [mint]'s chart references from its own trade history, or null when the tape has never seen the mint. */
    fun chartMarks9609(mint: String, nowMs: Long, shortMs: Long, shortMaxAgeMs: Long, longMs: Long, longMaxAgeMs: Long,
                       minSpanMs: Long): ChartMarks9609? {
        val q = tapes[mint] ?: hydrate9960(mint) ?: return null
        return synchronized(q) { chartMarksOf9609(q, nowMs, shortMs, shortMaxAgeMs, longMs, longMaxAgeMs, minSpanMs) }
    }

    /**
     * V5.0.8293 — RunTape8293's scan list: mints whose newest EXECUTED print is within [windowMs] of [nowMs] (bounded by
     * the tape's own [MAX_MINTS]). A copy; the tape is not changed.
     */
    fun activeMints8293(nowMs: Long, windowMs: Long): List<String> {
        val out = ArrayList<String>()
        for ((mint, q) in tapes) {
            val fresh = synchronized(q) {
                var hit = false
                var i = q.size - 1
                while (i >= 0) {
                    if (!q.isPriceOnlyAt(i)) { hit = nowMs - q.atMsAt(i) in 0L..windowMs; break }
                    i--
                }
                hit
            }
            if (fresh) out.add(mint)
        }
        return out
    }

    fun latestValidEvent8386(mint: String): Long {
        val q = tapes[mint] ?: return 0L
        return synchronized(q) {
            var i = q.size - 1
            while (i >= 0) {
                if (!q.isPriceOnlyAt(i) && q.isSourceTimeKnownAt(i) && q.solAt(i) > 0.0 && q.tokenQtyAt(i) > 0.0) {
                    return@synchronized q.atMsAt(i)
                }
                i--
            }
            0L
        }
    }

    fun statusLine8100(): String = "mints=${tapes.size} rebuiltFromRing9960=${hydrated9960.get()} trades=${notes.get()} reads=${reads.get()} filledReads=${filled.get()} youngShape15s8220=${youngShapes8220.get()} readCacheHits8681=${readCacheHits8681.get()}"

    /** V5.0.8169 — why the tape could state nothing for [mint] now: NO_PRINTS (never received) or STALE (newest > [FRESH_MS]: 5 min since 8317). */
    fun absentWhy8169(mint: String, nowMs: Long = System.currentTimeMillis()): String {
        val q = tapes[mint] ?: return "NO_PRINTS"
        val last = synchronized(q) { if (q.size > 0) q.lastAtMs() else 0L }
        if (last <= 0L) return "NO_PRINTS"
        return if (nowMs - last > FRESH_MS) "STALE" else "TOO_FEW"
    }

    /** V5.0.8169 — mints whose newest print is fresh enough for [read8100] to state anything. */
    private fun freshMints8169(nowMs: Long): Int =
        tapes.values.count { q -> synchronized(q) { q.size > 0 && nowMs - q.lastAtMs() in 0L..FRESH_MS } }

    /** V5.0.8169 — tape8169[...]: which received prints reached the tape the setup features read. */
    fun statusLine8169(nowMs: Long = System.currentTimeMillis()): String =
        "tape8169[mintsWithTape=${tapes.size} fresh=${freshMints8169(nowMs)} prints=${notes.get()} printsBySource{" +
            bySource8169.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            "} reads=${reads.get()} filledReads=${filled.get()}] " + statusLine8285()

    // ── V5.0.8285 provenance bookkeeping ──
    private const val SEEN_SIG_CAP_8285 = 30_000
    private val seenSig8285: MutableMap<SigKey9652, String> = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<SigKey9652, String>(1024, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SigKey9652, String>?): Boolean = size > SEEN_SIG_CAP_8285
        })
    private val lastSigned8285 = ConcurrentHashMap<String, Long>()
    private val latency8285 = ConcurrentHashMap<String, java.util.ArrayDeque<Long>>()
    private val noEventTs8285 = ConcurrentHashMap<String, AtomicLong>()
    private val crossFeedDup8285 = AtomicLong(0)
    private val sameFeedDup8285 = AtomicLong(0)
    private val unsigned8285 = AtomicLong(0)
    private val executed8285 = AtomicLong(0)
    private val priceOnly8285 = AtomicLong(0)
    private val inferred8285 = AtomicLong(0)
    private val venueSplitReads8285 = AtomicLong(0)

    /** V5.0.8285 — tape8285[...]: executed vs price-only prints, signature dedup across feeds, venue splits, feed latency. */
    fun statusLine8285(): String =
        "tape8285[executed=${executed8285.get()} priceOnly=${priceOnly8285.get()} curveInferredPriceOnly=${inferred8285.get()} " +
            "dupCrossFeed=${crossFeedDup8285.get()} dupSameFeed=${sameFeedDup8285.get()} unsigned=${unsigned8285.get()} " +
            "launchUnique8841=${launchPublishedCount8841.get()} launchDup8841=${launchDupCount8841.get()} launchConflict8841=${launchConflictCount8841.get()} " +
            "venueSplitReads=${venueSplitReads8285.get()} latency{${latencyLine8285()}} noEventTs{" +
            noEventTs8285.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "} " + line9515() + "]"

    // ── V5.0.8289 / V5.0.9652 — memory census and pressure trim (MemoryGuard7977 registry) ──
    /** Primitive payload bytes per [TapeBuf9652] slot (2 longs + 3 doubles + 2 ints + 1 byte = 49 B, 0 GC object headers). */
    const val TRADE_BYTES_8289 = 49L
    /** One [seenSig8285] entry: [SigKey9652] + shared signature String + LinkedHashMap node. */
    private const val SEEN_SIG_BYTES_8289 = 160L

    fun tapeMints8289(): Int = tapes.size
    fun tradeCount8289(): Int {
        var n = 0
        for (q in tapes.values) n += synchronized(q) { q.size }
        return n
    }
    fun seenSigCount8289(): Int = seenSig8285.size
    internal fun lastSignedCount8289(): Int = lastSigned8285.size

    /** Census estimate: primitive tape slots, shared SigKey9652 dedup windows, per-feed signed stamps and tape headers. */
    fun estBytes8289(): Long = tradeCount8289() * TRADE_BYTES_8289 + seenSigCount8289() * SEEN_SIG_BYTES_8289 +
        launchPublished8841.size * 48L + lastSigned8285.size * 140L + tapes.size * 192L

    /**
     * Pressure trim. Always: a tape whose newest print is older than [KEEP_MS] (nothing reads it). HARD: unprotected
     * tapes quiet for 10 min go, every other unprotected tape keeps its newest 400 prints, the signature window keeps
     * its newest 10,000. CRITICAL: at most 150 unprotected tapes (most recent first) of 200 prints, 5,000 signatures.
     * [protect] (an open position, an active admission, a wallet-tracked mint) keeps its tape whole. Returns prints freed.
     */
    fun trim8289(hard: Boolean, critical: Boolean, nowMs: Long, protect: (String) -> Boolean): Int {
        var freed = 0
        val keepPrints = if (critical) 200 else 400
        val quietMs = 10L * 60_000L
        val rows = tapes.entries.map { e -> Triple(e.key, e.value, synchronized(e.value) { e.value.lastAtMs() }) }
        var unprotectedKept = 0
        for ((mint, q, newest) in rows.sortedByDescending { it.third }) {
            val stale = nowMs - newest > KEEP_MS
            val isProtected = !stale && (try { protect(mint) } catch (_: Throwable) { true })
            val drop = stale || (!isProtected && hard && (nowMs - newest > quietMs || (critical && unprotectedKept >= 150)))
            if (drop) { if (tapes.remove(mint, q)) { freed += synchronized(q) { q.size }; forget8681(mint) }; continue }
            if (isProtected || !hard) continue
            unprotectedKept++
            val trimmed8681 = synchronized(q) { var n = 0; while (q.size > keepPrints) { q.removeFirst(); freed++; n++ }; n }
            if (trimmed8681 > 0) bumpVersion8681(mint)
        }
        if (hard) {
            MemoryBounds8289.trimEldest8289(seenSig8285, if (critical) 5_000 else 10_000)
            MemoryBounds8289.trimEldest8289(launchPublished8841, if (critical) 5_000 else 10_000)
        }
        MemoryBounds8289.capByAge8289(lastSigned8285, if (hard) 2_000 else 8_000, 10L * 60_000L, nowMs) { it }
        return freed
    }

    /** V5.0.8360 — the newest observed price on [mint]'s tape (SOL per token, its event time): an executed print or a
     *  pool-state price, never synthesised; null when the tape holds none. ShadowMark8360 ages it. */
    fun lastPrint8360(mint: String): Pair<Double, Long>? {
        return lastObservation9311(mint)?.let { it.priceSol to it.atMs }
    }

    /** Same immutable observation as the legacy pair, retaining source and venue for present-price consumers. */
    internal fun lastObservation9311(mint: String): Trade? {
        val q = tapes[mint] ?: return null
        val t = synchronized(q) { if (q.size > 0) q.materialize(q.size - 1) else null } ?: return null
        return t.takeIf { it.priceSol.isFinite() && it.priceSol > 0.0 && it.atMs > 0L }
    }

    /** V5.0.9727 — when somebody last traded [mint], whatever a second source says of the price; null without a trade. */
    internal fun lastExecutedAt9727(mint: String): Long? {
        val q = tapes[mint] ?: return null
        return synchronized(q) { (q.size - 1 downTo 0).firstOrNull { !q.isPriceOnlyAt(it) }?.let { q.atMsAt(it) } }
    }

    /** A source-timed executed witness, not a receipt-stamped unknown or a synthetic reserve price. */
    internal fun lastWitnessedTrade9058(mint:String): Trade? {
        val q=tapes[mint] ?: return null
        val t=synchronized(q){
            var idx = -1
            var i = q.size - 1
            while (i >= 0) {
                if (q.isSourceTimeKnownAt(i) && !q.isPriceOnlyAt(i) && q.tokenQtyAt(i) > 0.0 && q.solAt(i) > 0.0) { idx = i; break }
                i--
            }
            if (idx >= 0) q.materialize(idx) else null
        } ?: return null
        return t.takeIf{PrintWitness8750.witnessedPrint8750(mint,it.atMs,it.priceSol)}
    }

    internal fun resetForTest8100() {
        onExecutedTrade = null
        tapes.clear(); notes.set(0); reads.set(0); filled.set(0); bySource8169.clear()
        seenSig8285.clear(); lastSigned8285.clear(); latency8285.clear(); noEventTs8285.clear()
        launchPublished8841.clear(); launchPublishedCount8841.set(0); launchDupCount8841.set(0); launchConflictCount8841.set(0)
        crossFeedDup8285.set(0); sameFeedDup8285.set(0); unsigned8285.set(0); executed8285.set(0)
        priceOnly8285.set(0); inferred8285.set(0); venueSplitReads8285.set(0)
        readCache8681.clear(); tapeVersion8681.clear(); readCacheHits8681.set(0)
        lastSigKey9652.remove()
        for (i in 0 until skewHist9515.length()) skewHist9515.set(i, 0L)
        futureAccepted9515.set(0L); futureRefused9515.set(0L); backfillKeptOut9515.set(0L)
        TradeRing9958.clearForTest9958(); hydrateAt9960.clear(); hydrated9960.set(0L)   // V5.0.9960: a reset tape is not rebuilt from a past test's trades
    }
}
