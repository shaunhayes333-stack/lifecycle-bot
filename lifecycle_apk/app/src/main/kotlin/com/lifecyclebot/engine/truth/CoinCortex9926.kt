package com.lifecyclebot.engine.truth

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9926 (R610) §THE_CORTEX_READS_THE_COIN — owner, 31 Dec 2026: "the Cortex is garbage"; 23 Dec: "stop fucking grading and
 * building any code on aggregate fucking data!!!!!! this is a hard fucking rule". The old Cortex fused ~120 voters into one edge
 * judged by each lane's pooled STRONG record. This read uses one coin's own executed trades (CoinTrades9914, the coin's 48 h in
 * LaunchHour8628's trade table) and nothing else, in Rust (native/aate_core/src/coin_read.rs; [readKotlin9926] is the reference
 * for a JVM without the library): where the coin stands against its own corroborated high and how old that high is, its move over
 * 30 s, 2 min and 10 min, the buy share of its SOL over 1 and 5 min, its distinct and brand-new buyers, whether its first 20
 * buyers are selling into it, and whether its tape is speeding up. The verdict is one of THIN, BUILDING, NEUTRAL, DISTRIBUTING,
 * FADED and lands in the coin's record (CoinRecord9909.cortex9926).
 *
 * It decides nothing yet. Each read is graded on the same coin's own trades 15 minutes later (its highest and lowest trade since
 * the read), beside the refusal the old Cortex would have made at the same moment, and the report lists that coin by coin. It gets
 * a say only once those rows show it reads named coins better, and that change will be its own locked rule.
 *
 * Off the trading thread: the gate's call only enqueues (one map look-up), one worker reads, a coin at most every [MIN_GAP_MS_9926].
 * Memory: one reused set of buffers (about 0.8 MB), at most [MAX_PENDING_9926] reads waiting to be graded and [MAX_COINS_9926]
 * coins' last [ROWS_PER_COIN_9926] graded reads.
 */
object CoinCortex9926 {
    const val OUT_9926 = 18
    private const val MIN_GAP_MS_9926 = 15_000L
    private const val GRADE_AFTER_MS_9926 = 15 * 60_000L
    private const val LOOKBACK_MS_9926 = 6 * 3_600_000L
    private const val MAX_PENDING_9926 = 2_000
    private const val MAX_COINS_9926 = 400
    private const val ROWS_PER_COIN_9926 = 6
    private const val TABLE_CAP_9926 = 32_768   // a power of two over the most distinct wallets one read can hold (20,000 rows)
    private const val EARLY_WALLETS_9926 = 20
    private const val SLOT_MS_9926 = 5_000L

    val VERDICTS_9926 = arrayOf("THIN", "BUILDING", "NEUTRAL", "DISTRIBUTING", "FADED")

    class Graded9926(val mint: String, val symbol: String, val atMs: Long, val verdict: Int, val px: Double, val share: Double,
                     val chg120: Double, val buyShare60: Double, val newBuyers120: Int, val oldCortex: String?,
                     val maxAfterPct: Double, val minAfterPct: Double, val lastAfterPct: Double)

    private class Pending9926(val mint: String, val symbol: String, val atMs: Long, val verdict: Int, val px: Double,
                              val share: Double, val chg120: Double, val buyShare60: Double, val newBuyers120: Int, val oldCortex: String?)

    private val lastAsked = ConcurrentHashMap<String, Long>()
    private val oldVerdict = ConcurrentHashMap<String, String>()
    private val pending = java.util.ArrayDeque<Pending9926>()
    private val graded = LinkedHashMap<String, java.util.ArrayDeque<Graded9926>>(64, 0.75f, true)
    private val counts = LongArray(VERDICTS_9926.size)
    private val asked = AtomicLong(); private val skipped = AtomicLong(); private val dropped = AtomicLong()
    private val reads = AtomicLong(); private val failed = AtomicLong(); private val nativeReads = AtomicLong(); private val gradedN = AtomicLong()

    private val worker = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(64)) { r ->
        Thread(r, "coin-cortex-9926").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }.apply { allowCoreThreadTimeOut(true) }

    // one set of buffers, used by the worker thread only
    private val rows = CoinTrades9914.Rows9914(CoinTrades9914.MAX_ROWS_9914)
    private val buyB = ByteArray(CoinTrades9914.MAX_ROWS_9914)
    private val wid = IntArray(CoinTrades9914.MAX_ROWS_9914)
    private val table = IntArray(2 * TABLE_CAP_9926)
    private val firstBuy = ByteArray(TABLE_CAP_9926)
    private val out = DoubleArray(OUT_9926)
    private val walletIds = HashMap<String, Int>()

    /**
     * The gate asks for [mint]'s read; [oldCortex] is the refusal the old Cortex would have made at this moment (null for none).
     * Cheap and never blocking: a coin read in the last [MIN_GAP_MS_9926] or a full queue is skipped.
     */
    fun ask9926(mint: String, symbol: String, oldCortex: String?, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        asked.incrementAndGet()
        oldVerdict[mint] = oldCortex ?: "-"
        val prev = lastAsked[mint]
        if (prev != null && nowMs - prev in 0 until MIN_GAP_MS_9926) { skipped.incrementAndGet(); return }
        lastAsked[mint] = nowMs
        if (lastAsked.size > 4 * MAX_COINS_9926) lastAsked.entries.removeIf { nowMs - it.value > GRADE_AFTER_MS_9926 }
        if (oldVerdict.size > 4 * MAX_COINS_9926) oldVerdict.keys.retainAll(lastAsked.keys)
        try { worker.execute { runOne(mint, symbol, nowMs) } } catch (_: Throwable) { dropped.incrementAndGet() }
    }

    private fun runOne(mint: String, symbol: String, nowMs: Long) {
        try {
            gradeDue(nowMs)
            val v = readNow(mint, nowMs) ?: return
            val score = score9926(v, out)
            CoinRecord9909.cortex9926(mint, v, score, nowMs)
            synchronized(counts) { counts[v]++ }
            if (v == 0) return
            synchronized(pending) {
                if (pending.size >= MAX_PENDING_9926) pending.pollFirst()
                pending.addLast(Pending9926(mint, symbol, nowMs, v, out[3], out[6], out[8], out[10], out[13].toIntOrZero(), oldVerdict[mint]))
            }
        } catch (_: Throwable) { failed.incrementAndGet() }
    }

    private fun Double.toIntOrZero(): Int = if (isFinite()) toInt() else 0

    /** The coin's read at [nowMs] into [out]: its verdict, or null when its trades cannot be read. Worker thread only. */
    private fun readNow(mint: String, nowMs: Long): Int? {
        val n = CoinTrades9914.read9914(mint, nowMs - LOOKBACK_MS_9926, rows)
        if (n < 0) { failed.incrementAndGet(); return null }
        reads.incrementAndGet()
        walletIds.clear()
        for (i in 0 until n) {
            buyB[i] = if (rows.buy[i]) 1 else 0
            wid[i] = rows.wallet[i]?.takeIf { it.isNotBlank() }?.let { w -> walletIds.getOrPut(w) { walletIds.size + 1 } } ?: 0
        }
        java.util.Arrays.fill(table, Int.MIN_VALUE)
        val v = if (NativeCore9765.loaded()) {
            nativeReads.incrementAndGet()
            NativeCore9765.coinRead(rows.t, rows.p, rows.sol, buyB, wid, n, nowMs, table, firstBuy, out)
        } else readKotlin9926(rows.t, rows.p, rows.sol, buyB, wid, n, nowMs, out)
        return if (v in 0 until VERDICTS_9926.size) v else { failed.incrementAndGet(); null }
    }

    /** Each read older than [GRADE_AFTER_MS_9926] is graded on the same coin's own trades since it. Worker thread only. */
    private fun gradeDue(nowMs: Long) {
        while (true) {
            val p = synchronized(pending) { pending.peekFirst()?.takeIf { nowMs - it.atMs >= GRADE_AFTER_MS_9926 }?.also { pending.pollFirst() } } ?: return
            val n = CoinTrades9914.read9914(p.mint, p.atMs + 1, rows)
            if (n < 0 || !(p.px > 0.0)) continue
            var hi = Double.NaN; var lo = Double.NaN; var last = Double.NaN; var lastAt = Long.MIN_VALUE
            for (i in 0 until n) {
                val t = rows.t[i]; val px = rows.p[i]
                if (t > p.atMs + GRADE_AFTER_MS_9926 || !(px > 0.0)) continue
                if (!(px <= hi)) hi = px
                if (!(px >= lo)) lo = px
                if (t >= lastAt) { lastAt = t; last = px }
            }
            val g = Graded9926(p.mint, p.symbol, p.atMs, p.verdict, p.px, p.share, p.chg120, p.buyShare60, p.newBuyers120, p.oldCortex,
                pct(hi, p.px), pct(lo, p.px), pct(last, p.px))
            gradedN.incrementAndGet()
            synchronized(graded) {
                val q = graded.getOrPut(p.mint) { java.util.ArrayDeque() }
                if (q.size >= ROWS_PER_COIN_9926) q.pollFirst()
                q.addLast(g)
                if (graded.size > MAX_COINS_9926) graded.keys.iterator().let { it.next(); it.remove() }
            }
        }
    }

    private fun pct(x: Double, base: Double): Double = if (x.isFinite() && base > 0.0) (x / base - 1.0) * 100.0 else Double.NaN

    /**
     * Pure: a score in [-1, 1] from the coin's own read (positive is a coin its own buyers are carrying): the 2 min move (capped at
     * +/-50 %), the minute's buy share above or below half, brand-new buyers (up to 10), and the first buyers' share of the selling;
     * FADED and DISTRIBUTING sit at or under -0.5, THIN at 0.
     */
    fun score9926(verdict: Int, o: DoubleArray): Double {
        if (verdict == 0) return 0.0
        fun g(k: Int, d: Double) = o.getOrNull(k)?.takeIf { it.isFinite() } ?: d
        val move = (g(8, 0.0) / 0.5).coerceIn(-1.0, 1.0)
        val side = ((g(10, 0.5) - 0.5) * 2.0).coerceIn(-1.0, 1.0)
        val fresh = (g(13, 0.0) / 10.0).coerceIn(0.0, 1.0)
        val dump = g(14, 0.0).coerceIn(0.0, 1.0)
        val s = (0.35 * move + 0.35 * side + 0.2 * fresh - 0.3 * dump).coerceIn(-1.0, 1.0)
        return when (verdict) { 3, 4 -> minOf(s, -0.5); else -> s }
    }

    /** Pure: the verdict from a read (the same rule as coin_read.rs `verdict`). */
    fun verdict9926(o: DoubleArray): Int {
        fun g(k: Int) = o.getOrNull(k) ?: Double.NaN
        if (!(g(0) >= 8.0) || !(g(1) >= 20.0)) return 0
        if (g(6) <= 0.60 && g(5) >= 600.0) return 4
        if (g(11) < 0.40 && (g(14) >= 0.50 || g(8) < 0.0)) return 3
        if (g(8) > 0.0 && g(10) >= 0.55 && g(13) >= 3.0 && !(g(6) < 0.80)) return 1
        return 2
    }

    /**
     * The reference read, operation for operation the same as coin_read.rs `read` (the library answers on the phone; a JVM without
     * it reads here). [buy] 1 for a buy; [wid] the caller's wallet ids, 0 for none; rows oldest first.
     */
    fun readKotlin9926(at: LongArray, px: DoubleArray, sol: DoubleArray, buy: ByteArray, wid: IntArray, n: Int, now: Long, out: DoubleArray): Int {
        if (n < 0 || at.size < n || px.size < n || sol.size < n || buy.size < n || wid.size < n || out.size < OUT_9926) return -1
        java.util.Arrays.fill(out, 0, OUT_9926, Double.NaN)
        val firstSeen = HashMap<Int, Int>()       // wallet -> dense index, in order of first appearance
        val flags = ArrayList<Int>()              // bit 0 opened with a buy, bit 1 counted as a 300 s buyer
        var count = 0L; var firstAt = Long.MAX_VALUE; var newestAt = Long.MIN_VALUE; var newestPx = Double.NaN
        var bPx = 0.0; var bAt = 0L; var bSlot = Long.MIN_VALUE
        var rPx = 0.0; var rAt = 0L; var rSlot = Long.MIN_VALUE
        val before = doubleArrayOf(Double.NaN, Double.NaN, Double.NaN)
        val ago = longArrayOf(30_000L, 120_000L, 600_000L)
        var buy60 = 0.0; var all60 = 0.0; var buy300 = 0.0; var all300 = 0.0; var sell300 = 0.0; var early300 = 0.0
        var buyers300 = 0L; var new120 = 0L; var last120 = 0L; var prev120 = 0L
        for (i in 0 until n) {
            val t = at[i]; val p = px[i]; val s = sol[i]; val b = buy[i].toInt() == 1; val w = wid[i]
            if (t > now || t <= 0L || !(p.isFinite() && p > 0.0)) continue
            count++
            if (t < firstAt) firstAt = t
            if (t > newestAt || (t == newestAt && p > newestPx)) { newestAt = t; newestPx = p }
            val sl = (t.toDouble() / SLOT_MS_9926.toDouble()).toLong()
            if (sl == bSlot) { if (p >= bPx) { bPx = p; bAt = t } }
            else if (p > bPx) { if (bPx > 0.0) { rPx = bPx; rAt = bAt; rSlot = bSlot }; bPx = p; bAt = t; bSlot = sl }
            else if (sl == rSlot) { if (p >= rPx) { rPx = p; rAt = t } }
            else if (p > rPx) { rPx = p; rAt = t; rSlot = sl }
            for (k in 0 until 3) if (t <= now - ago[k]) before[k] = p
            val age = now - t
            val sv = if (s.isFinite() && s > 0.0) s else 0.0
            var d = -1; var fresh = false
            if (w != 0) {
                val known = firstSeen[w]
                if (known == null) { d = flags.size; firstSeen[w] = d; flags.add(if (b) 1 else 0); fresh = true } else d = known
            }
            if (age <= 60_000L) { all60 += sv; if (b) buy60 += sv }
            if (age <= 300_000L) {
                all300 += sv
                if (b) {
                    buy300 += sv
                    if (d >= 0 && (flags[d] and 2) == 0) { flags[d] = flags[d] or 2; buyers300++ }
                } else {
                    sell300 += sv
                    if (d in 0 until EARLY_WALLETS_9926 && (flags[d] and 1) == 1) early300 += sv
                }
            }
            if (age <= 120_000L) { last120++; if (b && fresh) new120++ } else if (age <= 240_000L) prev120++
        }
        if (count == 0L) return 0
        out[0] = count.toDouble()
        out[1] = (now - firstAt).toDouble() / 1_000.0
        out[2] = (now - newestAt).toDouble() / 1_000.0
        out[3] = newestPx
        if (rPx > 0.0) {
            val hp: Double; val ha: Long
            if (rPx >= bPx * 0.98) { hp = bPx; ha = maxOf(bAt, rAt) } else { hp = rPx; ha = rAt }
            out[4] = hp; out[5] = (now - ha).toDouble() / 1_000.0; out[6] = newestPx / hp
        }
        for (k in 0 until 3) if (before[k] > 0.0) out[7 + k] = newestPx / before[k] - 1.0
        if (all60 > 0.0) out[10] = buy60 / all60
        if (all300 > 0.0) out[11] = buy300 / all300
        out[12] = buyers300.toDouble()
        out[13] = new120.toDouble()
        if (sell300 > 0.0) out[14] = early300 / sell300
        out[15] = last120.toDouble() / 2.0
        out[16] = last120.toDouble() / maxOf(prev120, 1L).toDouble()
        out[17] = all300
        return verdict9926(out)
    }

    /** The report: each coin's graded reads, the coin's own trades 15 min after each read, beside the old Cortex's refusal. */
    fun section9926(): String = buildString {
        val byVerdict = synchronized(counts) { VERDICTS_9926.indices.joinToString(" ") { "${VERDICTS_9926[it]}=${counts[it]}" } }
        appendLine("===== CORTEX ON THE COIN'S OWN TRADES (9926, advisory: decides nothing) =====")
        appendLine("  asked=${asked.get()} skippedRecent=${skipped.get()} queueFull=${dropped.get()} reads=${reads.get()} native=${nativeReads.get()} " +
            "failed=${failed.get()} graded=${gradedN.get()} waiting=${synchronized(pending) { pending.size }} reads: $byVerdict")
        appendLine("  row: coin | read time | verdict | price vs own high | 2 min move | minute buy share | new buyers 2 min | old Cortex would | next 15 min of the coin's own trades: high / low / last")
        val rowsNow = synchronized(graded) { graded.values.flatMap { it.toList() } }.sortedByDescending { it.atMs }.take(120)
        if (rowsNow.isEmpty()) { appendLine("  no read graded yet (a read is graded 15 min after it)"); return@buildString }
        val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        for (g in rowsNow) {
            appendLine("  ${g.symbol.take(12)} ${g.mint} | ${fmt.format(java.util.Date(g.atMs))} | ${VERDICTS_9926[g.verdict]} | " +
                "${f2(g.share)} | ${p1(g.chg120 * 100.0)} | ${f2(g.buyShare60)} | ${g.newBuyers120} | ${g.oldCortex ?: "-"} | " +
                "${p1(g.maxAfterPct)} / ${p1(g.minAfterPct)} / ${p1(g.lastAfterPct)}")
        }
    }

    private fun f2(x: Double) = if (x.isFinite()) "%.2f".format(java.util.Locale.US, x) else "-"
    private fun p1(x: Double) = if (x.isFinite()) "%+.1f%%".format(java.util.Locale.US, x) else "-"

    internal fun resetForTest9926() {
        lastAsked.clear(); oldVerdict.clear()
        synchronized(pending) { pending.clear() }
        synchronized(graded) { graded.clear() }
        synchronized(counts) { java.util.Arrays.fill(counts, 0L) }
        asked.set(0); skipped.set(0); dropped.set(0); reads.set(0); failed.set(0); nativeReads.set(0); gradedN.set(0)
    }

    /** Test hook: run one ask on the caller's thread and grade what is due (no worker). */
    internal fun runForTest9926(mint: String, symbol: String, nowMs: Long) = runOne(mint, symbol, nowMs)
    internal fun gradedForTest9926(mint: String): List<Graded9926> = synchronized(graded) { graded[mint]?.toList().orEmpty() }
}
