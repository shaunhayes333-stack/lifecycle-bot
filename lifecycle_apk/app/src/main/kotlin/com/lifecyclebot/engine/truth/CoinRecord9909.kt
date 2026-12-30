package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9909 (R603) §ONE_RECORD_PER_COIN — owner, 30 Dec: "all that data is in the bot. we were meant to have built a smart rust
 * data processor"; "its making up the tokrn lifecycles again"; "literally can get launch time stamp from the block chain".
 *
 * The coin's record: one row of plain numbers per coin, written by the coin's own executed trades (TradeTape8100's witnessed
 * route, the same prints LaunchHour8628 files) and its chain birth, folded and read in Rust (native aate_core, life.rs). It
 * holds the coin's corroborated peak with the chain time it printed, its first and newest trade, and its birth. Nothing else
 * writes it: no USD mark from another source, no candle (synthetic or not) and no time the phone heard something.
 *
 * Why: 9902's COIN LIFE rows refused 9pzDNj at 0.88 of a peak "0 min old" x14 and named peaks 2,820 and 2,288 min old
 * (EPdynH, 2is7Hz). CoinLife9603 marked its peak from USD marks stamped with the phone's clock when it read them, from every
 * stored candle (synthetic rows included), and from a tape seed converted to USD whose second slot could be invented (a burst
 * read as top + 5 s). A mark from one feed beside a mark from another became a "peak" seconds old; a stored candle row became a
 * peak days old. The record has none of those inputs.
 *
 * Memory: fixed arrays, [CAP_9909] coins x 210 bytes (1.7 MB with 9912, 9918 and 9926), no object per trade or per read.
 */
object CoinRecord9909 {
    private const val ND_9909 = 4
    private const val NL_9909 = 8
    const val CAP_9909 = 8_192
    /** Two of the coin's own trades in different slots of this length make a peak (life.rs SLOT_MS; CoinLife9603's rule). */
    const val SLOT_MS_9909 = 5_000L
    /** A coin whose newest trade is older than this gives its slot up first when the record is full. */
    private const val IDLE_MS_9909 = 48L * 3_600_000L
    private const val STRIPES = 64

    private val d = DoubleArray(CAP_9909 * ND_9909)
    private val l = LongArray(CAP_9909 * NL_9909)
    private val owner = arrayOfNulls<String>(CAP_9909)
    /** V5.0.9912 (R604) — the coin's newest buy (its own price, chain time); 0 when its newest trade is not a buy. */
    private val buyPx = DoubleArray(CAP_9909)
    private val buyAt = LongArray(CAP_9909)
    /** V5.0.9918 (R607) — the curve's reserves as the chain last stated them (a decoded trade event or an account read): real
     *  SOL, virtual SOL, virtual tokens, and the chain's time of that statement. */
    private val resReal = DoubleArray(CAP_9909)
    private val resVSol = DoubleArray(CAP_9909)
    private val resVTok = DoubleArray(CAP_9909)
    private val resAt = LongArray(CAP_9909)
    // V5.0.9926 — the Cortex's newest read of the coin from its own trades (CoinCortex9926): verdict code, read time, score
    private val cxVerdict = ByteArray(CAP_9909)
    private val cxAt = LongArray(CAP_9909)
    private val cxScore = DoubleArray(CAP_9909)
    // V5.0.9926 — the newest graded read: its verdict, the coin's own high and low (%) in the 15 min after it, and the read's time
    private val gVerdict = ByteArray(CAP_9909)
    private val gMax = DoubleArray(CAP_9909)
    private val gMin = DoubleArray(CAP_9909)
    private val gAt = LongArray(CAP_9909)
    private val gOld = ByteArray(CAP_9909)   // what the old Cortex's read said at that moment: 0 nothing, 1 would refuse, 2 no read
    // V5.0.9932 (R612) — whether the coin's trades from its chain birth to the first one this phone heard are on record (ChainGap9932)
    private val gapState = ByteArray(CAP_9909)
    private val gapAt = LongArray(CAP_9909)
    // V5.0.9943 (R616) — the coin's own-trade 5 minute change and 300 s buy share (CoinCortex9926's read), its newest trade, the read
    private val flMove = DoubleArray(CAP_9909)
    private val flBuy = DoubleArray(CAP_9909)
    private val flTrade = LongArray(CAP_9909)
    private val flAt = LongArray(CAP_9909)
    private val slots = ConcurrentHashMap<String, Int>()
    private val stripes = Array(STRIPES) { Any() }
    private val alloc = Any()
    private var next = 0
    private val out = ThreadLocal.withInitial { DoubleArray(8) }

    private val trades = AtomicLong()
    private val ignored = AtomicLong()
    private val nativeAbsent = AtomicLong()
    private val seeds = AtomicLong()
    private val evicted = AtomicLong()
    private val births = AtomicLong()

    /** One read of a coin's life. Times in minutes or seconds as named; NaN where unread. */
    class Life9909(
        val state: Int, val share: Double, val peakAgeMin: Double, val birthAgeMin: Double, val sinceTradeSec: Double,
        val peakPx: Double, val lastPx: Double, val sinceFirstMin: Double, val trades: Int, val seeded: Boolean,
    ) {
        /** A corroborated peak: two 5 s slots of the coin's own trades. */
        val hasPeak: Boolean get() = state == 1
    }

    private fun stripe(slot: Int) = stripes[slot and (STRIPES - 1)]

    private fun slotFor(mint: String): Int {
        slots[mint]?.let { return it }
        synchronized(alloc) {
            slots[mint]?.let { return it }
            val s = if (next < CAP_9909) next++ else victim()
            synchronized(stripe(s)) {
                owner[s]?.let { slots.remove(it); evicted.incrementAndGet() }
                java.util.Arrays.fill(d, s * ND_9909, (s + 1) * ND_9909, 0.0)
                java.util.Arrays.fill(l, s * NL_9909, (s + 1) * NL_9909, 0L)
                buyPx[s] = 0.0; buyAt[s] = 0L
                resReal[s] = 0.0; resVSol[s] = 0.0; resVTok[s] = 0.0; resAt[s] = 0L
                cxVerdict[s] = 0; cxAt[s] = 0L; cxScore[s] = 0.0
                gVerdict[s] = 0; gMax[s] = 0.0; gMin[s] = 0.0; gAt[s] = 0L; gOld[s] = 0
                gapState[s] = 0; gapAt[s] = 0L
                flMove[s] = Double.NaN; flBuy[s] = Double.NaN; flTrade[s] = 0L; flAt[s] = 0L
                owner[s] = mint
                slots[mint] = s
            }
            return s
        }
    }

    /** The slot whose newest trade is oldest (an untraded slot first). Runs only when the record is full. */
    private fun victim(): Int {
        var best = 0
        var bestAt = Long.MAX_VALUE
        for (s in 0 until CAP_9909) {
            val at = maxOf(l[s * NL_9909 + 2], l[s * NL_9909 + 7])
            if (at < bestAt) { bestAt = at; best = s }
        }
        return best
    }

    /** One executed trade of [mint]: price in the coin's own quote per token, the chain's time. */
    fun trade9909(mint: String, px: Double, atMs: Long, isBuy: Boolean = false) {
        if (mint.isBlank() || !px.isFinite() || px <= 0.0 || atMs <= 0L) { ignored.incrementAndGet(); return }
        if (!NativeCore9765.loaded()) { nativeAbsent.incrementAndGet(); return }
        val s = slotFor(mint)
        val r = synchronized(stripe(s)) {
            if (owner[s] != mint) return@synchronized 0
            val newest = l[s * NL_9909 + 2]
            val k = NativeCore9765.lifeMark(d, l, s, px, atMs)
            // the newest trade decides: a buy at or after it is the newest buy; a later sell clears it
            if (k == 1 && atMs >= newest) { if (isBuy) { buyPx[s] = px; buyAt[s] = atMs } else if (atMs > buyAt[s]) { buyPx[s] = 0.0; buyAt[s] = 0L } }
            k
        }
        if (r == 1) trades.incrementAndGet() else ignored.incrementAndGet()
        CoinLife9603.afterTrade9909(mint, px, atMs)
        if (r == 1) CoinCortex9926.onTrade9926(mint)   // V5.0.9926 — the Cortex reads a coin as it trades (off this thread)
    }

    /** True once the coin's stored trades were folded in (or found empty) since its slot was given to it. */
    fun seeded9909(mint: String): Boolean {
        val s = slots[mint] ?: return false
        return synchronized(stripe(s)) { owner[s] == mint && l[s * NL_9909 + 7] > 0L }
    }

    /** The coin's stored trades (any order) folded in once. [n] of [prices] / [times]. */
    fun seed9909(mint: String, prices: DoubleArray, times: LongArray, n: Int, nowMs: Long): Int {
        if (mint.isBlank() || n < 0 || n > prices.size || n > times.size) return -1
        if (!NativeCore9765.loaded()) { nativeAbsent.incrementAndGet(); return -1 }
        val s = slotFor(mint)
        return synchronized(stripe(s)) {
            if (owner[s] != mint) return@synchronized -1
            val k = if (n > 0) NativeCore9765.lifeFold(prices, times, n, d, l, s) else 0
            l[s * NL_9909 + 7] = nowMs.coerceAtLeast(1L)
            seeds.incrementAndGet()
            k
        }
    }

    /** The coin's birth, from the chain only (its create transaction or first pool), with its source's ordinal. */
    fun birth9909(mint: String, birthMs: Long, source: Int) {
        if (mint.isBlank() || birthMs <= 0L) return
        val s = slotFor(mint)
        synchronized(stripe(s)) {
            if (owner[s] != mint) return
            val i = s * NL_9909 + 4
            if (l[i] <= 0L || birthMs < l[i]) { l[i] = birthMs; l[i + 1] = source.toLong(); births.incrementAndGet() }
        }
    }

    /** The coin's life at [nowMs], or null when it has no record (never seen trading or born on chain). */
    fun life9909(mint: String, nowMs: Long): Life9909? {
        val s = slots[mint] ?: return null
        if (!NativeCore9765.loaded()) return null
        val o = out.get()
        val (r, seeded) = synchronized(stripe(s)) {
            if (owner[s] != mint) return null
            NativeCore9765.lifeRead(d, l, s, nowMs, o) to (l[s * NL_9909 + 7] > 0L)
        }
        if (r < -1) return null
        return Life9909(r, o[0], o[1], o[2], o[3], o[4], o[5], o[6], if (o[7].isFinite()) o[7].toInt() else 0, seeded)
    }

    /** When the coin's corroborated peak printed (chain ms, the later of its two slots), or 0 without one. */
    fun peakAt9909(mint: String): Long {
        val s = slots[mint] ?: return 0L
        return synchronized(stripe(s)) {
            if (owner[s] != mint || d[s * ND_9909 + 1] <= 0.0) 0L else maxOf(l[s * NL_9909], l[s * NL_9909 + 1])
        }
    }

    /**
     * V5.0.9912 (R604) — the real SOL an ACTIVE, SOL-quoted pump.fun curve holds at least, from the coin's own newest trade when
     * that trade is a buy filed after [readingAtMs] (the curve reading the caller holds): a buy's average price is at or under the
     * curve's price after it, so the curve's invariant read at that price (fees taken off at the highest tier) is a floor, not a
     * guess. NaN when the newest trade is not a buy, is not newer than the reading, or the price is beyond an active curve.
     * [atOut] gets the buy's chain time.
     */
    fun curveBuyFloorSol9912(mint: String, readingAtMs: Long, atOut: LongArray? = null): Double {
        val s = slots[mint] ?: return Double.NaN
        val (px, at) = synchronized(stripe(s)) {
            if (owner[s] != mint || buyAt[s] <= 0L || buyAt[s] < l[s * NL_9909 + 2]) return Double.NaN
            buyPx[s] to buyAt[s]
        }
        if (at <= readingAtMs) return Double.NaN
        val real = curveFloorOf9912(px)
        if (real.isNaN()) return Double.NaN
        atOut?.let { if (it.isNotEmpty()) it[0] = at }
        return real
    }

    /** pump.fun's highest fee tier: a buy's SOL may include it, so the floor takes it off the price first. */
    private const val MAX_FEE_9912 = 0.0125
    /** A curve completes near 85 real SOL; a price beyond it is not an active curve's. */
    private const val MAX_ACTIVE_REAL_SOL_9912 = 85.02

    /** Pure (V5.0.9912): the curve floor in SOL for a buy's own average price (SOL per token), or NaN. */
    fun curveFloorOf9912(buyPriceSol: Double): Double {
        if (!buyPriceSol.isFinite() || buyPriceSol <= 0.0) return Double.NaN
        val real = CurveReserves7951.realSolFromPrice8418(buyPriceSol / (1.0 + MAX_FEE_9912))
        return if (real > 0.0 && real <= MAX_ACTIVE_REAL_SOL_9912) real else Double.NaN
    }

    private val reservesNoted9918 = AtomicLong()

    /**
     * V5.0.9918 (R607) — the curve's reserves as the chain stated them at [chainAtMs]: a decoded pump.fun trade event (its own
     * virtual and real reserves after the trade, at its chain second) or an account read (at the read). The newest statement
     * wins; at an equal time the later arrival wins (the stream's own order). A stream frame stamped with the phone's clock is
     * never written here.
     */
    fun reserves9918(mint: String, realSol: Double, vSol: Double, vTok: Double, chainAtMs: Long) {
        if (mint.isBlank() || !realSol.isFinite() || realSol < 0.0 || chainAtMs <= 0L) return
        val s = slotFor(mint)
        synchronized(stripe(s)) {
            if (owner[s] != mint || chainAtMs < resAt[s]) return
            resReal[s] = realSol; resVSol[s] = vSol; resVTok[s] = vTok; resAt[s] = chainAtMs
        }
        reservesNoted9918.incrementAndGet()
    }

    /** V5.0.9918 — the curve's real SOL as the chain last stated it, NaN without one; [atOut] gets that statement's time. */
    fun reservesReal9918(mint: String, atOut: LongArray? = null): Double {
        val s = slots[mint] ?: return Double.NaN
        return synchronized(stripe(s)) {
            if (owner[s] != mint || resAt[s] <= 0L) return Double.NaN
            atOut?.let { if (it.isNotEmpty()) it[0] = resAt[s] }
            resReal[s]
        }
    }

    /** V5.0.9926 — the Cortex's read of [mint] from its own trades: written by CoinCortex9926 only, the newest read wins. */
    fun cortex9926(mint: String, verdict: Int, score: Double, atMs: Long) {
        if (mint.isBlank() || atMs <= 0L || verdict !in 0..127) return
        val s = slotFor(mint)
        synchronized(stripe(s)) {
            if (owner[s] != mint || atMs < cxAt[s]) return
            cxVerdict[s] = verdict.toByte(); cxScore[s] = if (score.isFinite()) score else 0.0; cxAt[s] = atMs
        }
    }

    /** V5.0.9926 — the Cortex's newest read of [mint]: (verdict, score, read time), or null when it has none. */
    fun cortexRead9926(mint: String): Triple<Int, Double, Long>? {
        val s = slots[mint] ?: return null
        return synchronized(stripe(s)) { if (owner[s] != mint || cxAt[s] <= 0L) null else Triple(cxVerdict[s].toInt(), cxScore[s], cxAt[s]) }
    }

    /** V5.0.9926 — the grade of the Cortex read made at [readAtMs]: the coin's own high and low (%) in the 15 min after it. */
    fun grade9926(mint: String, verdict: Int, maxPct: Double, minPct: Double, readAtMs: Long, old: Int = 0) {
        val s = slots[mint] ?: return
        synchronized(stripe(s)) {
            if (owner[s] != mint || readAtMs < gAt[s] || verdict !in 0..127) return
            gVerdict[s] = verdict.toByte(); gMax[s] = maxPct; gMin[s] = minPct; gAt[s] = readAtMs; gOld[s] = old.coerceIn(0, 2).toByte()
        }
    }

    /** V5.0.9926 — the newest graded read of [mint]: verdict, the coin's high and low (%) in the 15 min after it, the old Cortex then. */
    class Grade9926(val verdict: Int, val maxPct: Double, val minPct: Double, val old: Int)

    fun gradeRead9926(mint: String): Grade9926? {
        val s = slots[mint] ?: return null
        return synchronized(stripe(s)) { if (owner[s] != mint || gAt[s] <= 0L) null else Grade9926(gVerdict[s].toInt(), gMax[s], gMin[s], gOld[s].toInt()) }
    }

    /** V5.0.9926 — the coin's chain birth, else its first traded time (0 when it has neither): one array read, no native call. */
    fun startAt9926(mint: String): Long {
        val s = slots[mint] ?: return 0L
        return synchronized(stripe(s)) { if (owner[s] != mint) 0L else l[s * NL_9909 + 4].takeIf { it > 0L } ?: l[s * NL_9909 + 3] }
    }

    /**
     * V5.0.9943 (R616) — the coin's own-trade flow as CoinCortex9926 read it at [readAtMs]: its move over the last 300 s (since its
     * first trade while it has traded under 300 s and 3+ times; NaN unread), the buy share of its SOL over 300 s (0..1, NaN
     * unread) and its newest trade's chain time. Written by CoinCortex9926 only; the newest read wins.
     */
    fun flow9943(mint: String, move5m: Double, buyShare300: Double, newestTradeMs: Long, readAtMs: Long) {
        if (mint.isBlank() || readAtMs <= 0L) return
        val s = slotFor(mint)
        synchronized(stripe(s)) {
            if (owner[s] != mint || readAtMs < flAt[s]) return
            flMove[s] = if (move5m.isFinite()) move5m else Double.NaN
            flBuy[s] = if (buyShare300.isFinite() && buyShare300 in 0.0..1.0) buyShare300 else Double.NaN
            flTrade[s] = newestTradeMs; flAt[s] = readAtMs
        }
    }

    /** V5.0.9943 (R616) — (move over 300 s as a fraction, buy share 0..1, newest trade ms, read ms), or null when never read. */
    class Flow9943(val move5m: Double, val buyShare300: Double, val newestTradeMs: Long, val readAtMs: Long)

    fun flowRead9943(mint: String): Flow9943? {
        val s = slots[mint] ?: return null
        return synchronized(stripe(s)) { if (owner[s] != mint || flAt[s] <= 0L) null else Flow9943(flMove[s], flBuy[s], flTrade[s], flAt[s]) }
    }

    /** V5.0.9932 — the coin's chain birth and its first trade on record (0 where unread), one array read. */
    fun birthAndFirst9932(mint: String): LongArray? {
        val s = slots[mint] ?: return null
        return synchronized(stripe(s)) { if (owner[s] != mint) null else longArrayOf(l[s * NL_9909 + 4], l[s * NL_9909 + 3]) }
    }

    /** V5.0.9932 (R612) — ChainGap9932's state for [mint] (GAP_* in ChainGap9932) and when it was set. Written there only. */
    fun gap9932(mint: String, state: Int, atMs: Long) {
        if (mint.isBlank() || state !in 0..9) return
        val s = slotFor(mint)
        synchronized(stripe(s)) { if (owner[s] == mint) { gapState[s] = state.toByte(); gapAt[s] = atMs } }
    }

    /** V5.0.9932 (R612) — whether the coin's trades from birth are on record: a GAP_* state of ChainGap9932, 0 when never asked. */
    fun gapState9932(mint: String, atOut: LongArray? = null): Int {
        val s = slots[mint] ?: return 0
        return synchronized(stripe(s)) {
            if (owner[s] != mint) 0 else { atOut?.let { if (it.isNotEmpty()) it[0] = gapAt[s] }; gapState[s].toInt() }
        }
    }

    fun statusLine9909(): String =
        "coinRecord9909{coins=${slots.size}/$CAP_9909 trades=${trades.get()} ignored=${ignored.get()} seeds=${seeds.get()} " +
            "births=${births.get()} reserves9918=${reservesNoted9918.get()} evicted=${evicted.get()} nativeAbsent=${nativeAbsent.get()}}"

    internal fun resetForTest9909() {
        synchronized(alloc) {
            slots.clear(); java.util.Arrays.fill(owner, null); next = 0
            java.util.Arrays.fill(d, 0.0); java.util.Arrays.fill(l, 0L)
            java.util.Arrays.fill(buyPx, 0.0); java.util.Arrays.fill(buyAt, 0L)
            java.util.Arrays.fill(resReal, 0.0); java.util.Arrays.fill(resVSol, 0.0); java.util.Arrays.fill(resVTok, 0.0); java.util.Arrays.fill(resAt, 0L)
            java.util.Arrays.fill(cxVerdict, 0); java.util.Arrays.fill(cxAt, 0L); java.util.Arrays.fill(cxScore, 0.0)
            java.util.Arrays.fill(gVerdict, 0); java.util.Arrays.fill(gMax, 0.0); java.util.Arrays.fill(gMin, 0.0); java.util.Arrays.fill(gAt, 0L); java.util.Arrays.fill(gOld, 0)
            java.util.Arrays.fill(gapState, 0); java.util.Arrays.fill(gapAt, 0L)
            java.util.Arrays.fill(flMove, Double.NaN); java.util.Arrays.fill(flBuy, Double.NaN); java.util.Arrays.fill(flTrade, 0L); java.util.Arrays.fill(flAt, 0L)
        }
        trades.set(0); ignored.set(0); nativeAbsent.set(0); seeds.set(0); evicted.set(0); births.set(0)
    }
}
