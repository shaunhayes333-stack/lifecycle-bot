package com.lifecyclebot.engine.chart

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7950 — the live chart reader.
 *
 * Every price print and every trade the bot already receives (PumpPortal /
 * Helius trade tape, held-curve marks, DexScreener / registry marks through
 * MarkBars7948) is folded into one-minute candles per mint with the buy and sell
 * volume split, plus a dev-sold flag. The last 20 candles are fingerprinted
 * scale-free (ChartMotif7950) and read against the chart library
 * (ChartLibrary7950): what did charts that looked exactly like this do next?
 *
 *  - BUY: the nearest motifs ran +2 ATR before -1 ATR clearly more often than
 *    the library's base rate, their typical run beats their typical drawdown,
 *    and buyers dominate the tape now (when the tape shows a split).
 *  - EXIT (held): the nearest motifs are tops (fell -1 ATR first well above base
 *    rate, ended lower), or the dev sold.
 *
 * Closed live candles are fingerprinted back into the library once their own
 * future is known, so the library keeps learning the market it trades.
 */
object ChartReader7950 {
    private const val BUCKET_MS = 60_000L
    // V5.0.7982 — 15-second candles for the first minutes of a tape. One-minute candles need
    // 21 minutes before a read, so every fresh meme (decided in its first minutes) was unread:
    // 5.0.7976 read 21 charts from 256 tapes. Fingerprints are scale-free, so a young tape is
    // read on 15 s candles (5+ minutes) until its one-minute tape is long enough.
    private const val FINE_MS_7982 = 15_000L
    private const val FINE_KEEP_MS_7982 = 30L * 60_000L
    private const val KEEP_MS = 120L * 60_000L
    private const val MAX_MINTS = 1_000
    private const val READ_TTL_MS = 15_000L
    private const val DEV_SELL_WINDOW_MS = 10L * 60_000L

    /** Minimum neighbours, lift and payoff for a BUY. */
    private const val MIN_N = 30
    private const val BUY_LIFT = 0.10
    private const val EXIT_LIFT = -0.12
    private const val MIN_BUY_SHARE = 0.55

    private class Tape {
        // minute -> [o, h, l, c, buySol, sellSol, lastPriceTs]
        val bars = TreeMap<Long, DoubleArray>()
        val fine7982 = TreeMap<Long, DoubleArray>()
        @Volatile var fineIngestedThrough7982 = -1L
        @Volatile var lastMs = 0L
        @Volatile var devSoldAtMs = 0L
        @Volatile var ingestedThrough = -1L
    }

    private val tapes = ConcurrentHashMap<String, Tape>()

    data class Read(val motif: MotifRead7950?, val bars: Int, val buyShare: Double, val devSold: Boolean, val atMs: Long, val devSoldAtMs: Long = 0L, val colorBuy7968: Boolean = false, val fine7982: Boolean = false)

    private val reads = ConcurrentHashMap<String, Read>()
    private val buys = AtomicLong(0)
    private val exits = AtomicLong(0)
    private val readsDone = AtomicLong(0)
    private val liveMotifs = AtomicLong(0)
    private val fineReads7982 = AtomicLong(0)
    private val fineMotifs7982 = AtomicLong(0)
    private val admitted = ConcurrentHashMap<String, AtomicLong>()

    // ── feed ──

    /** Every observed price (MarkBars7948.note7948 calls this). */
    fun onPrice(mint: String, priceUsd: Double, atMs: Long) {
        if (mint.isBlank() || !(priceUsd > 0.0) || !priceUsd.isFinite() || atMs <= 0L) return
        try { StructureTracker7962.onPrice7962(mint, priceUsd, atMs) } catch (_: Throwable) {}   // V5.0.7962 — 15 s / 1 m swings
        try { com.lifecyclebot.engine.truth.TailHunter7996.onPrice7996(mint, priceUsd, atMs) } catch (_: Throwable) {}   // V5.0.7996 — ladder replays
        ColourShape8807.onPrice8807(mint, priceUsd, atMs)   // V5.0.8807 — steps the coin's open colour-shape paper ladder (a no-op without one)
        val tape = tapes.computeIfAbsent(mint) { Tape() }
        synchronized(tape) {
            foldPrice7982(tape.bars, atMs / BUCKET_MS, priceUsd, atMs)
            // V5.0.7986 — 15 s candles only while the one-minute tape is too short to read (memory:
            // 5.0.7985 peaked at 100% heap with 1,005 tapes each holding both).
            if (tape.bars.size <= ChartMotif7950.WINDOW + ChartMotif7950.HORIZON) foldPrice7982(tape.fine7982, atMs / FINE_MS_7982, priceUsd, atMs)
            else if (tape.fine7982.isNotEmpty()) tape.fine7982.clear()
            if (atMs > tape.lastMs) tape.lastMs = atMs
            val oldest = (tape.lastMs - KEEP_MS) / BUCKET_MS
            while (tape.bars.isNotEmpty() && tape.bars.firstKey() < oldest) tape.bars.pollFirstEntry()
            val fineOldest = (tape.lastMs - FINE_KEEP_MS_7982) / FINE_MS_7982
            while (tape.fine7982.isNotEmpty() && tape.fine7982.firstKey() < fineOldest) tape.fine7982.pollFirstEntry()
        }
        if (tapes.size > MAX_MINTS) trim(atMs)
    }

    private fun foldPrice7982(t: TreeMap<Long, DoubleArray>, k: Long, priceUsd: Double, atMs: Long) {
        val b = t[k]
        if (b == null) {
            val prevClose = t.lowerEntry(k)?.value?.get(3) ?: priceUsd
            t[k] = doubleArrayOf(prevClose, maxOf(prevClose, priceUsd), minOf(prevClose, priceUsd), priceUsd, 0.0, 0.0, atMs.toDouble())
        } else {
            if (priceUsd > b[1]) b[1] = priceUsd
            if (priceUsd < b[2]) b[2] = priceUsd
            if (atMs.toDouble() >= b[6]) { b[3] = priceUsd; b[6] = atMs.toDouble() }
        }
    }

    /** Every trade on the tape (DataOrchestrator.onTapeTrade7773). */
    fun onTrade(mint: String, solAmount: Double, isBuy: Boolean, isDev: Boolean, atMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        try { StructureTracker7962.onTrade7962(mint, solAmount, isBuy, atMs) } catch (_: Throwable) {}   // V5.0.7962
        val tape = tapes[mint] ?: return
        synchronized(tape) {
            if (isDev && !isBuy) tape.devSoldAtMs = atMs
            if (!(solAmount > 0.0) || !solAmount.isFinite()) return
            (tape.fine7982[atMs / FINE_MS_7982] ?: tape.fine7982.lastEntry()?.value)?.let { if (isBuy) it[4] += solAmount else it[5] += solAmount }
            val b = tape.bars[atMs / BUCKET_MS] ?: tape.bars.lastEntry()?.value ?: return
            if (isBuy) b[4] += solAmount else b[5] += solAmount
        }
    }

    private fun trim(nowMs: Long) {
        tapes.entries.filter { nowMs - it.value.lastMs > KEEP_MS }.forEach { if (tapes.remove(it.key, it.value)) retire8810(it.key, it.value) }
        if (tapes.size > MAX_MINTS) {
            // V5.0.8144 — down to 90% of the cap: trimming to the cap itself re-sorted every tape on each new mint.
            val target8144 = com.lifecyclebot.engine.MemoryBounds8144.trimTarget8144(MAX_MINTS)
            tapes.entries.sortedBy { it.value.lastMs }.take(tapes.size - target8144).forEach { if (tapes.remove(it.key, it.value)) retire8810(it.key, it.value) }
        }
    }

    /** V5.0.8810 — a retired tape's whole one-minute chart teaches the colour / candle / chart-shape table (ColourShape8807). */
    private fun retire8810(mint: String, tape: Tape) {
        try { ColourShape8807.learnTape8810(mint, synchronized(tape) { toBars(tape.bars) }) } catch (_: Throwable) {}
    }

    /** One-minute candles for [mint], oldest first; gaps carry the last close forward. */
    private fun bars(mint: String): List<Bar7950> {
        val tape = tapes[mint] ?: return emptyList()
        return synchronized(tape) { toBars(tape.bars) }
    }

    /** Pure: tape minutes -> contiguous candles (a quiet minute is a flat, zero-volume candle). */
    fun toBars(tape: TreeMap<Long, DoubleArray>, bucketMs: Long = BUCKET_MS): List<Bar7950> {
        if (tape.isEmpty()) return emptyList()
        val out = ArrayList<Bar7950>(tape.size + 8)
        var prevMin = -1L
        var prevClose = Double.NaN
        for ((m, b) in tape) {
            if (prevMin >= 0 && prevClose.isFinite()) {
                var g = prevMin + 1
                while (g < m && out.size < 600) { out += Bar7950(g * bucketMs, prevClose, prevClose, prevClose, prevClose, 0.0, 0.0); g++ }
            }
            // V5.0.7955 — a backfilled minute may carry volume without a buy/sell split (slot 7).
            val split = b[4] + b[5]
            val unsplit = if (b.size > 7) b[7] else 0.0
            out += Bar7950(m * bucketMs, b[0], b[1], b[2], b[3], split + unsplit, if (split > 0.0 && unsplit <= 0.0) b[4] else Double.NaN)
            prevMin = m
            prevClose = b[3]
        }
        return out
    }

    // ── read ──

    /** The chart read for [mint] now (cached [READ_TTL_MS]); null when there are too few candles. */
    fun read(mint: String, nowMs: Long = System.currentTimeMillis()): Read? {
        reads[mint]?.let { if (nowMs - it.atMs < READ_TTL_MS) return it }
        val tape = tapes[mint] ?: return noteShort7955(mint, nowMs)
        val minute = bars(mint)
        val fineBars = synchronized(tape) { toBars(tape.fine7982, FINE_MS_7982) }
        // V5.0.7982 — the young tape reads on its 15 s candles; the short note still asks for a backfill.
        val fine = useFine7982(minute.size, fineBars.size)
        val bars = if (fine) fineBars else minute
        if (bars.size < ChartMotif7950.WINDOW + 1) return noteShort7955(mint, nowMs)
        if (fine) noteShort7955(mint, nowMs) else short7955.remove(mint)
        val end = bars.size - 1
        val f = ChartMotif7950.encode(bars, end) ?: return null
        val motif = ChartLibrary7950.query(f)
        val colorBuy = try { CandleColors7968.read7968(bars)?.buy == true } catch (_: Throwable) { false }  // V5.0.7968
        if (!fine) ColourShape8807.onBars8807(mint, bars, nowMs)   // V5.0.8807 — colour runs against the shape, named candles and chart shapes, one-minute candles only
        val r = Read(motif, bars.size, ChartMotif7950.buyShare(bars, end), nowMs - tape.devSoldAtMs < DEV_SELL_WINDOW_MS, nowMs, tape.devSoldAtMs, colorBuy, fine)
        if (reads.size > 3_000) reads.clear()
        reads[mint] = r
        readsDone.incrementAndGet()
        if (fine) fineReads7982.incrementAndGet()
        learnLive(mint, tape, minute)
        learnFine7982(tape, fineBars)
        return r
    }

    // ── V5.0.7955 live backfill: a token is readable the moment it is seen ──

    /** Mints a read found with too few candles -> last asked (ChartSources7955 backfills them). */
    private val short7955 = ConcurrentHashMap<String, Long>()

    private fun noteShort7955(mint: String, nowMs: Long): Read? {
        if (mint.isNotBlank()) {
            short7955[mint] = nowMs
            if (short7955.size > 2_000) short7955.entries.filter { nowMs - it.value > KEEP_MS }.forEach { short7955.remove(it.key, it.value) }
        }
        return null
    }

    /** Recently read mints whose tape is still too short to read (newest first). */
    fun shortTapes7955(nowMs: Long = System.currentTimeMillis()): List<String> =
        short7955.entries.filter { nowMs - it.value < 30L * 60_000L }.sortedByDescending { it.value }.take(50).map { it.key }

    /** Contiguous one-minute candles the tape holds for [mint] now. */
    fun liveBars7955(mint: String): Int = bars(mint).size

    /**
     * Seed one-minute candles ([Bar7950.v] in SOL) into [mint]'s tape. Minutes the
     * live tape already holds are kept; only the last [KEEP_MS] is taken. A bar
     * without a buy split keeps its volume unsplit (never a fabricated 50/50).
     * Returns the minutes added.
     */
    fun seedBars7955(mint: String, bars: List<Bar7950>, nowMs: Long = System.currentTimeMillis()): Int {
        if (mint.isBlank() || bars.isEmpty()) return 0
        val tape = tapes.computeIfAbsent(mint) { Tape() }
        var n = 0
        synchronized(tape) {
            // V5.0.7955 review — a seed on another price scale (SOL vs USD) would corrupt the
            // read and the library: refuse it when its last close is > 3x off the tape's.
            val tapeClose = tape.bars.lastEntry()?.value?.get(3) ?: Double.NaN
            val seedClose = bars.lastOrNull()?.c ?: Double.NaN
            if (tapeClose.isFinite() && tapeClose > 0.0 && seedClose.isFinite() && seedClose > 0.0 &&
                (seedClose / tapeClose > 3.0 || tapeClose / seedClose > 3.0)) return 0
            val oldest = (nowMs - KEEP_MS) / BUCKET_MS
            val newest = nowMs / BUCKET_MS
            for (b in bars) {
                val m = b.t / BUCKET_MS
                if (m < oldest || m > newest || tape.bars.containsKey(m)) continue
                if (!(b.c > 0.0) || !b.c.isFinite() || !(b.h >= b.l)) continue
                val v = if (b.v.isFinite() && b.v > 0.0) b.v else 0.0
                val split = v > 0.0 && b.buyV.isFinite()
                val buy = if (split) b.buyV.coerceIn(0.0, v) else 0.0
                tape.bars[m] = doubleArrayOf(b.o, b.h, b.l, b.c, buy, if (split) v - buy else 0.0, (m * BUCKET_MS).toDouble(), if (split) 0.0 else v)
                n++
            }
            tape.bars.lastEntry()?.let { val ms = it.key * BUCKET_MS; if (ms > tape.lastMs) tape.lastMs = ms }
        }
        if (n > 0) reads.remove(mint)
        if (tapes.size > MAX_MINTS) trim(nowMs)
        return n
    }

    /** V5.0.7953 — fingerprint every live tape's closed candles into the library. Returns motifs added. */
    fun learnAll7953(): Int {
        val before = liveMotifs.get()
        for ((mint, tape) in tapes.entries.toList()) {
            val bars = synchronized(tape) { toBars(tape.bars) }
            if (bars.size > ChartMotif7950.WINDOW + ChartMotif7950.HORIZON) learnLive(mint, tape, bars)
            val fine = synchronized(tape) { toBars(tape.fine7982, FINE_MS_7982) }
            if (fine.size > ChartMotif7950.WINDOW + ChartMotif7950.HORIZON) learnFine7982(tape, fine)
        }
        return (liveMotifs.get() - before).toInt()
    }

    /** Pure: read on the 15 s tape when the one-minute tape is too short and the fine one is long enough. */
    fun useFine7982(minuteBars: Int, fineBars: Int): Boolean =
        minuteBars < ChartMotif7950.WINDOW + 1 && fineBars >= ChartMotif7950.WINDOW + 1

    /** V5.0.7982 — a fresh meme's own 15 s candles, once their future is known, teach the library meme rhythm. */
    private fun learnFine7982(tape: Tape, bars: List<Bar7950>) {
        val lastEnd = ChartLibrary7950.lastLabelledEnd(bars.size)
        if (lastEnd < ChartMotif7950.WINDOW) return
        val lastEndMs = bars[lastEnd].t
        if (lastEndMs <= tape.fineIngestedThrough7982) return
        val fromEnd = bars.indexOfFirst { it.t > tape.fineIngestedThrough7982 }.coerceAtLeast(ChartMotif7950.WINDOW)
        val n = ChartLibrary7950.ingestSeries(bars, ChartLibrary7950.SRC_LIVE, maxWindows = 4, fromEnd = fromEnd)
        tape.fineIngestedThrough7982 = lastEndMs
        if (n > 0) { liveMotifs.addAndGet(n.toLong()); fineMotifs7982.addAndGet(n.toLong()) }
    }

    /** Fingerprint this mint's closed candles whose future is now known back into the library. */
    private fun learnLive(mint: String, tape: Tape, bars: List<Bar7950>) {
        val lastEnd = ChartLibrary7950.lastLabelledEnd(bars.size)
        if (lastEnd < ChartMotif7950.WINDOW) return
        val lastEndMs = bars[lastEnd].t
        if (lastEndMs <= tape.ingestedThrough) return
        val fromEnd = bars.indexOfFirst { it.t > tape.ingestedThrough }.coerceAtLeast(ChartMotif7950.WINDOW)
        val n = ChartLibrary7950.ingestSeries(bars, ChartLibrary7950.SRC_LIVE, maxWindows = 4, fromEnd = fromEnd)
        tape.ingestedThrough = lastEndMs
        if (n > 0) liveMotifs.addAndGet(n.toLong())
    }

    /**
     * Pure: does a read say BUY? V5.0.7951 review: the lift must clear the bar by one
     * standard error of the neighbours' win rate, and the neighbours must be close
     * (mean distance within [ChartLibrary7950.typicalDist] x 1.25) — a window that
     * resembles nothing gets no verdict.
     */
    fun buySignal(r: Read?, typicalDist: Double = ChartLibrary7950.typicalDist()): Boolean {
        if (r == null) return false
        // V5.0.7989 — a 15-second read is learning only, never an admit. 5.0.7985: once fresh tapes were
        // read on 15 s candles the reader said BUY 772 times and admitted ~770 launch-price coins
        // ($3.1k mcap) past every learned refusal; win rate and EV fell with it.
        if (r.fine7982) return false
        // V5.0.7968 — a proven candle-colour sequence (any price, any mcap) is a buy when buyers hold the tape.
        if (r.colorBuy7968 && (!r.buyShare.isFinite() || r.buyShare >= MIN_BUY_SHARE)) return true
        val m = r.motif ?: return false
        // V5.0.7968 — a dev sale is not a veto: devs routinely sell to side wallets (owner call).
        val se = kotlin.math.sqrt((m.pUp * (1.0 - m.pUp)).coerceAtLeast(0.0) / m.n.coerceAtLeast(1))
        if (m.n < MIN_N || m.lift - se < BUY_LIFT) return false
        if (typicalDist.isFinite() && typicalDist > 0.0 && m.meanDist > typicalDist * 1.25) return false
        if (!(m.meanUpPct > 1.5 * -m.meanDnPct) || !(m.meanEndPct > 0.0)) return false
        return !r.buyShare.isFinite() || r.buyShare >= MIN_BUY_SHARE
    }

    /** Pure: does a read say get out of a held position? Returns the reason or null. */
    fun exitSignal(r: Read?): String? {
        if (r == null) return null
        // V5.0.7968 — dev sales no longer force an exit; the motif decides.
        val m = r.motif ?: return null
        if (m.n < MIN_N) return null
        val se = kotlin.math.sqrt((m.pUp * (1.0 - m.pUp)).coerceAtLeast(0.0) / m.n.coerceAtLeast(1))
        return if (m.lift + se <= EXIT_LIFT && m.meanEndPct < 0.0 && -m.meanDnPct > m.meanUpPct) "TOP_MOTIF" else null
    }

    /** V5.0.7977 — MemoryGuard7977: the read cache is rebuilt on demand. */
    fun trim7977() {
        reads.clear()
        // V5.0.7986 — under heap pressure, tapes quiet for 15 minutes go (the archive keeps the token).
        val now = System.currentTimeMillis()
        tapes.entries.removeIf { now - it.value.lastMs > 15L * 60_000L }
        // V5.0.8144 — the structure tapes (fed from onPrice for the same mints) were never reached by any trim.
        try { StructureTracker7962.trimQuiet8144(15L * 60_000L, now) } catch (_: Throwable) {}
        short7955.entries.removeIf { now - it.value > 30L * 60_000L }
    }
    fun size7977(): Int = reads.size + tapes.size

    /** V5.0.8144 — census: tapes held. */
    fun tapeCount8144(): Int = tapes.size

    /** V5.0.8144 — census: cached reads + short-tape notes (rebuilt on demand). */
    fun readCacheCount8144(): Int = reads.size + short7955.size

    /** Pure: one tape bucket on ART (TreeMap entry + boxed key + 7-8 double array). */
    const val BUCKET_BYTES_8144 = 136L

    /** V5.0.8144 — census: estimated bytes the tapes hold (walks the tape map; guard thread only). */
    fun tapeBytes8144(): Long {
        var buckets = 0L
        for (t in tapes.values) buckets += t.bars.size + t.fine7982.size
        return buckets * BUCKET_BYTES_8144 + tapes.size * 160L
    }

    /**
     * V5.0.8136 — retention under HARD/CRITICAL heap pressure: the 15-minute quiet rule never freed a fresh tape, so
     * the tapes of candidates seen in the last quarter hour stayed at up to [MAX_MINTS] under pressure. Beyond
     * [maxTapes], the least recently priced unprotected tapes go (the archive keeps the token; a tape refills from
     * the feed). [isProtected] keeps open positions and active admissions. Returns tapes freed.
     */
    fun trimUnderPressure8136(maxTapes: Int, isProtected: (String) -> Boolean): Int {
        // V5.0.8144 — the structure tapes get the same cap and the same protection (they hold more mints: up to 1,500).
        try { StructureTracker7962.trimUnderPressure8144(maxTapes, isProtected) } catch (_: Throwable) {}
        val excess = tapes.size - maxTapes.coerceAtLeast(0)
        if (excess <= 0) return 0
        var freed = 0
        tapes.entries.sortedBy { it.value.lastMs }.asSequence()
            .filter { e -> !(try { isProtected(e.key) } catch (_: Throwable) { true }) }
            .take(excess)
            .forEach { e -> if (tapes.remove(e.key, e.value)) { reads.remove(e.key); freed++; retire8810(e.key, e.value) } }
        val now = System.currentTimeMillis()
        short7955.entries.removeIf { now - it.value > 30L * 60_000L }
        return freed
    }

    /** V5.0.7955 — the last read for [mint] if one exists (no library search, no backfill request). */
    fun cachedRead7955(mint: String): Read? = reads[mint]

    /** Gate check (not counted): does the chart say BUY for [mint] now? */
    fun saysBuy(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        try { buySignal(read(mint, nowMs)) } catch (_: Throwable) { false } ||
            // V5.0.7967 — a forming runner in a proven cell is a buy on the same admit path.
            try { com.lifecyclebot.engine.RunnerGrab7967.grab7967(mint, nowMs) } catch (_: Throwable) { false } ||
            // V5.0.7996 — a tail-proven lottery ticket rides the same admit path.
            com.lifecyclebot.engine.truth.TailHunter7996.ticketActive7996(mint, nowMs) ||
            com.lifecyclebot.engine.RunnerPlay8018.ticketActive8018(mint, nowMs)  // V5.0.8018 — a confirmed-run re-entry

    /**
     * Live entry: the chart says BUY for [mint]. Counted per lane; the caller lets
     * the candidate past the soft (learned / plan / budget) refusals. Hard safety
     * is the caller's and runs regardless.
     */
    fun admitsLive(mint: String, lane: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val ok = try { buySignal(read(mint, nowMs)) } catch (_: Throwable) { false } ||
            try { com.lifecyclebot.engine.RunnerGrab7967.grab7967(mint, nowMs) } catch (_: Throwable) { false } ||  // V5.0.7967
            com.lifecyclebot.engine.truth.TailHunter7996.ticketActive7996(mint, nowMs) ||  // V5.0.7996
            com.lifecyclebot.engine.RunnerPlay8018.ticketActive8018(mint, nowMs)  // V5.0.8018
        if (ok) {
            buys.incrementAndGet()
            admitted.computeIfAbsent(lane.uppercase()) { AtomicLong(0) }.incrementAndGet()
            try { PipelineHealthCollector.labelInc("CHART_READER_BUY_7950_${lane.uppercase()}") } catch (_: Throwable) {}
        }
        return ok
    }

    /**
     * Held position: the chart's exit reason, or null to keep holding. A dev sale
     * counts only when it happened after [entryMs] (V5.0.7951 review: a sale minutes
     * before the buy forced a full exit at 90 s).
     */
    fun exitFor(mint: String, nowMs: Long = System.currentTimeMillis(), entryMs: Long = 0L): String? {
        val r = try { read(mint, nowMs) } catch (_: Throwable) { null }
        val r2 = if (r != null && r.devSold && r.devSoldAtMs <= entryMs) r.copy(devSold = false) else r
        val why = try { exitSignal(r2) } catch (_: Throwable) { null } ?: return null
        exits.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("CHART_READER_EXIT_7950_$why")
            ForensicLogger.lifecycle("CHART_READER_EXIT_7950", "mint=${mint.take(10)} why=$why read=${reads[mint]?.motif}")
        } catch (_: Throwable) {}
        return why
    }

    // ── V5.0.9574 — the path read: a coin from its first seconds, against named coins (PathShape9574) ──
    //
    // The read above needs 21 candles, so a coin decided in its first seconds had no chart read at all (noteShort7955). The
    // launch replay already walks every stored launch's first hour off the hot path; each finished hour goes onto the path
    // shelf with the coin's own outcome, and each newly finished launch is then read FORWARD: at 5, 10, 20, 40 and 80
    // seconds of its life, by the coins whose hour was already complete at that second, never by itself. One row per coin.
    // Nothing here admits, refuses, sizes or exits: buySignal / admitsLive / exitFor do not look at it.

    private const val PATH_MAX_ANCHORS_9574 = 24_000
    private const val PATH_ANCHOR_MAX_SEC_9574 = 1_800
    private const val PATH_DONE_MS_9574 = 65L * 60_000L
    private const val PATH_ROWS_9574 = 300
    private const val PATH_READS_PER_PASS_9574 = 60
    private const val PATH_PLAIN_COINS_9574 = 1_500
    internal val PATH_READ_SECS_9574 = intArrayOf(5, 10, 20, 40, 80)

    /** One coin's forward read and what the coin's own path then did. */
    class PathRow9574(val mint: String, val bornMs: Long, val atSec: Int, val read: String, val clears: Boolean,
                      val ownBestPct: Float, val ownWorstPct: Float, val ownNetPct: Float, val thin: Boolean, val ownNets: FloatArray = FloatArray(0))

    private class Pass9574(val every: Int) {
        val shelf = PathShape9574.Shelf(PATH_MAX_ANCHORS_9574)
        val fresh = ArrayList<PathShape9574.Path>()
        var launches = 0; var plain = 0; var ran = 0; var kept = 0; var full = 0
    }
    @Volatile private var pass9574: Pass9574? = null
    @Volatile private var pathEvery9574 = 4
    @Volatile private var pathStatus9574 = "no pass yet"
    private val pathRows9574 = LinkedHashMap<String, PathRow9574>()

    /** Pure: which plain (never ran) coins a pass keeps: one in [every], chosen by the mint itself so the choice is not the outcome. */
    internal fun keepsPlain9574(mint: String, every: Int): Boolean = every <= 1 || (mint.hashCode() and 0x7fffffff) % every == 0

    /**
     * LaunchReplay8744's pass: one stored launch (times in ms from birth, price SOL per token, buy flags, SOL sizes). A launch
     * whose first hour is complete goes onto the pass's shelf: every coin whose own path rose to the bot's runner bar
     * (RunnerCapture8017.RUNNER_PEAK_PCT_8017) and one in [pathEvery9574] of the rest, the latter standing for that many coins.
     */
    fun learnLaunch9574(mint: String, bornMs: Long, t: LongArray, p: DoubleArray, buy: BooleanArray, sol: DoubleArray?,
                        costPct: Double, delayMs: Long, stakeSol: Double, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || nowMs - bornMs < PATH_DONE_MS_9574) return   // its hour is not over: what it did next is not known yet
        val pass = pass9574 ?: Pass9574(pathEvery9574).also { pass9574 = it }
        pass.launches++
        val path = PathShape9574.fold9574(mint, mint.take(6), bornMs, true, t, p, buy, sol, 3_600) ?: return
        if (path.n < 3) return
        val ran = PathShape9574.runMultiple9574(path) >= 1.0 + com.lifecyclebot.engine.truth.RunnerCapture8017.RUNNER_PEAK_PCT_8017 / 100.0
        if (ran) pass.ran++ else pass.plain++
        val unread = synchronized(pathRows9574) { !pathRows9574.containsKey(mint) }
        if (unread) {
            pass.fresh.add(path)
            if (pass.fresh.size > PATH_READS_PER_PASS_9574 * 2) { pass.fresh.sortByDescending { it.t0Ms }; while (pass.fresh.size > PATH_READS_PER_PASS_9574) pass.fresh.removeAt(pass.fresh.size - 1) }
        }
        if (!ran && !keepsPlain9574(mint, pass.every)) return
        if (pass.shelf.full()) { pass.full++; return }
        val delaySec = ((delayMs + 999L) / 1000L).toInt().coerceIn(1, 120)
        if (pass.shelf.add(path, bornMs + PATH_DONE_MS_9574, if (ran) 1f else pass.every.toFloat(), PATH_ANCHOR_MAX_SEC_9574, delaySec, costPct, stakeSol) > 0) pass.kept++
    }

    /**
     * LaunchReplay8744, after its last launch: the pass's shelf becomes the library's, then each newly finished launch gets its
     * forward row: the first of [PATH_READ_SECS_9574] at which the read clears the owner's bar, else the first second it can be
     * read at all, with what the coin's own path made from that second.
     */
    fun finishPass9574(costPct: Double, delayMs: Long, stakeSol: Double) {
        val pass = pass9574 ?: return
        pass9574 = null
        pass.shelf.fit()
        ChartLibrary7950.setPathShelf9574(pass.shelf)
        pathEvery9574 = ((pass.plain + PATH_PLAIN_COINS_9574 - 1) / PATH_PLAIN_COINS_9574).coerceIn(1, 64)
        val delaySec = ((delayMs + 999L) / 1000L).toInt().coerceIn(1, 120)
        pass.fresh.sortByDescending { it.t0Ms }
        var read = 0
        for (path in pass.fresh.take(PATH_READS_PER_PASS_9574)) {
            try { com.lifecyclebot.engine.JobCost8813.cooperate9043() } catch (_: Throwable) {}
            val row = pathRow9574(pass.shelf, path, delaySec, costPct, stakeSol) ?: continue
            synchronized(pathRows9574) {
                pathRows9574[path.mint] = row
                val it = pathRows9574.entries.iterator()
                while (pathRows9574.size > PATH_ROWS_9574 && it.hasNext()) { it.next(); it.remove() }
            }
            read++
        }
        pathStatus9574 = "launchesWithFinishedHour=${pass.launches} ran4x=${pass.ran} plain=${pass.plain} keptOnShelf=${pass.kept} oneInEveryPlain=${pass.every} shelfFull=${pass.full} " +
            "forwardRowsThisPass=$read delay=${delaySec}s cost=${"%.1f".format(costPct)}% stake=$stakeSol"
    }

    /** Pure: one coin's forward row on [shelf] (the coin itself and every coin not finished by the read second are not searched). */
    internal fun pathRow9574(shelf: PathShape9574.Shelf, path: PathShape9574.Path, delaySec: Int, costPct: Double, stakeSol: Double): PathRow9574? {
        var pickAt = -1; var pick: PathShape9574.Read? = null
        for (at in PATH_READ_SECS_9574) {
            val f = PathShape9574.encode9574(path, at) ?: continue
            val r = shelf.read(f, at, 0, path.mint, path.t0Ms + at * 1000L) ?: continue
            if (pick == null) { pick = r; pickAt = at }
            if (PathShape9574.clearsBar9574(r)) { pick = r; pickAt = at; break }
        }
        val r = pick ?: return null
        val own = PathShape9574.outcome9574(path, pickAt, delaySec, costPct, stakeSol) ?: return null
        return PathRow9574(path.mint, path.t0Ms, pickAt, PathShape9574.row9574(r), PathShape9574.clearsBar9574(r), own.bestPct, own.worstPct, own.netPct[shelf.trail], own.thin, own.netPct)
    }

    /**
     * The report's rows, coin by coin: first every coin whose read cleared the bar with what that coin then made (the read's
     * own forward record, trade by trade), then every coin that ran 4x that the read did not clear, then the newest others.
     */
    fun pathSection9574(nowMs: Long = System.currentTimeMillis(), others: Int = 25): String {
        val rows = synchronized(pathRows9574) { pathRows9574.values.toList() }.sortedByDescending { it.bornMs }
        val sb = StringBuilder()
        sb.append("  ").append(ChartLibrary7950.pathShelf9574()?.let { "shelf coins=${it.coins} anchors=${it.anchors} bytes=${it.bytes()}" } ?: "shelf not built").append(" | ").append(pathStatus9574)
            .append(" | rule=shadow: each coin read at 5/10/20/40/80 s of its life by coins already finished at that second, never by itself; nothing here admits, sizes or exits\n")
        fun line(r: PathRow9574) = "    ${r.mint.take(6)} ${r.mint} born=${(nowMs - r.bornMs) / 60_000L}minAgo ${r.read} | own after: best=${"%+.0f".format(r.ownBestPct)}% worstFirst=${"%+.0f".format(r.ownWorstPct)}% " +
            "net=${"%+.0f".format(r.ownNetPct)}% byGiveBack[${r.ownNets.indices.joinToString(" ") { j -> "%.0f%%:%+.0f%%".format(PathShape9574.TRAILS_9574[j] * 100, r.ownNets[j]) }}]${if (r.thin) " THIN(flow under 10x stake)" else ""}\n"
        val cleared = rows.filter { it.clears }
        val ranMissed = rows.filter { !it.clears && it.ownBestPct >= com.lifecyclebot.engine.truth.RunnerCapture8017.RUNNER_PEAK_PCT_8017 }
        sb.append("  READ CLEARED THE BAR (${cleared.size}), each with what the coin then made:\n"); cleared.forEach { sb.append(line(it)) }
        sb.append("  RAN 4x AFTER THE READ SECOND, READ DID NOT CLEAR (${ranMissed.size}):\n"); ranMissed.forEach { sb.append(line(it)) }
        val rest = rows.filter { !it.clears && it.ownBestPct < com.lifecyclebot.engine.truth.RunnerCapture8017.RUNNER_PEAK_PCT_8017 }
        sb.append("  OTHER COINS, NEWEST FIRST (${minOf(others, rest.size)} of ${rest.size}):\n"); rest.take(others).forEach { sb.append(line(it)) }
        return sb.toString()
    }

    internal fun resetPathForTest9574() { pass9574 = null; pathEvery9574 = 4; pathStatus9574 = "no pass yet"; synchronized(pathRows9574) { pathRows9574.clear() }; ChartLibrary7950.setPathShelf9574(null) }

    fun statusLine(): String =
        "tapes=${tapes.size} reads=${readsDone.get()} fineReads7982=${fineReads7982.get()} fineMotifs7982=${fineMotifs7982.get()} buys=${buys.get()} exits=${exits.get()} liveMotifs=${liveMotifs.get()} " +
            "admitted=${admitted.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }} lib[${ChartLibrary7950.statusLine()}] " +
            "build[${ChartLibraryBuilder7950.statusLine()}]" +
            "\n    colours(§7968) " + (try { CandleColors7968.statusLine7968() } catch (_: Throwable) { "unavailable" }) +
            // V5.0.7955 — one line per chart market-data source (the pinned diag dump may not grow).
            (try { ChartSources7955.diagLines7955().joinToString("") { "\n    $it" } } catch (_: Throwable) { "" })

}
