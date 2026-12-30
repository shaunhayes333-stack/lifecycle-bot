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
 * the read), and that grade stays in the coin's record (CoinRecord9909.grade9926) beside its read; the runner row shows it in one
 * field ([field9926]). The refusal the old Cortex would have made at the same moment is kept with each read until it is graded.
 * It gets a say only once those grades show it reads named coins better, and that change will be its own locked rule.
 *
 * When it reads: as the coin trades (CoinRecord9909.trade9909 calls [onTrade9926]). In the coin's first [YOUNG_MS_9926] from its
 * chain birth every trade asks, at most once a second; after that the gap follows the coin's own tape speed, 3 s at 30+ trades a
 * minute, 8 s at 10+, else [MIN_GAP_MS_9926]. The gate also asks ([ask9926]). Off the trading thread: an ask is two map look-ups;
 * one worker reads, a coin queued at most once.
 * Memory: one reused set of buffers (about 0.8 MB), at most [MAX_PENDING_9926] reads waiting to be graded and [MAX_STATE_9926]
 * coins' read times.
 */
object CoinCortex9926 {
    const val OUT_9926 = 19   // V5.0.9943 — 18: the move over 300 s (was 18 values)
    private const val MIN_GAP_MS_9926 = 15_000L
    private const val GRADE_AFTER_MS_9926 = 15 * 60_000L
    private const val LOOKBACK_MS_9926 = 6 * 3_600_000L
    private const val MAX_PENDING_9926 = 2_000
    private const val MAX_STATE_9926 = 4_096
    private const val YOUNG_MS_9926 = 5 * 60_000L
    private const val TABLE_CAP_9926 = 32_768   // a power of two over the most distinct wallets one read can hold (20,000 rows)
    private const val EARLY_WALLETS_9926 = 20
    private const val SLOT_MS_9926 = 5_000L

    val VERDICTS_9926 = arrayOf("THIN", "BUILDING", "NEUTRAL", "DISTRIBUTING", "FADED")

    private class Pending9926(val mint: String, val atMs: Long, val verdict: Int, val px: Double, val oldCortex: String?)

    /** A coin's last read time and its own tape speed then (trades a minute over 2 min). */
    private class State9926(@Volatile var readAt: Long, @Volatile var perMin: Double, @Volatile var pendAt: Long = 0L)

    private val state = ConcurrentHashMap<String, State9926>()
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val oldVerdict = ConcurrentHashMap<String, String>()
    private val pending = java.util.ArrayDeque<Pending9926>()
    private val counts = LongArray(VERDICTS_9926.size)
    private val asked = AtomicLong(); private val skipped = AtomicLong(); private val dropped = AtomicLong()
    private val reads = AtomicLong(); private val failed = AtomicLong(); private val nativeReads = AtomicLong(); private val gradedN = AtomicLong()

    private val worker = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(256)) { r ->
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

    /** Pure: the gap between two reads of a coin: 1 s while it is young, then by its own tape speed. */
    internal fun gap9926(startAt: Long, perMin: Double, nowMs: Long): Long = when {
        startAt <= 0L || nowMs - startAt < YOUNG_MS_9926 -> 1_000L
        perMin >= 30.0 -> 3_000L
        perMin >= 10.0 -> 8_000L
        else -> MIN_GAP_MS_9926
    }

    /** A trade of [mint] was folded into its record: read it again when its gap has passed. Cheap and never blocking. */
    fun onTrade9926(mint: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        val st = state[mint]
        if (st != null && nowMs - st.readAt in 0 until gap9926(CoinRecord9909.startAt9926(mint), st.perMin, nowMs)) { skipped.incrementAndGet(); return }
        enqueue(mint, nowMs)
    }

    /**
     * The gate asks for [mint]'s read; [oldCortex] is the refusal the old Cortex would have made at this moment (null for none),
     * kept with the read until it is graded.
     */
    fun ask9926(mint: String, oldCortex: String?, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        asked.incrementAndGet()
        oldVerdict[mint] = oldCortex ?: "-"
        onTrade9926(mint, nowMs)
    }

    private fun enqueue(mint: String, nowMs: Long) {
        if (!queued.add(mint)) { skipped.incrementAndGet(); return }
        if (state.size > MAX_STATE_9926) state.entries.removeIf { nowMs - it.value.readAt > GRADE_AFTER_MS_9926 }
        if (oldVerdict.size > MAX_STATE_9926) oldVerdict.keys.retainAll(state.keys)
        try { worker.execute { try { runOne(mint, System.currentTimeMillis()) } finally { queued.remove(mint) } } }
        catch (_: Throwable) { queued.remove(mint); dropped.incrementAndGet() }
    }

    private fun runOne(mint: String, nowMs: Long) {
        try {
            gradeDue(nowMs)
            val v = readNow(mint, nowMs) ?: return
            val st = state.getOrPut(mint) { State9926(0L, 0.0) }
            st.readAt = nowMs; st.perMin = out[15].takeIf { it.isFinite() } ?: 0.0
            val score = score9926(v, out)
            CoinRecord9909.cortex9926(mint, v, score, nowMs)
            // V5.0.9943 (R616) — the lanes read the coin's 5 minute change and buy share from this same read of its own trades
            CoinRecord9909.flow9943(mint, out[18], out[11], if (out[2].isFinite()) nowMs - (out[2] * 1_000.0).toLong() else 0L, nowMs)
            synchronized(counts) { counts[v]++ }
            if (v == 0) return
            // one read a minute per coin is graded: the grade is the coin's next 15 min, not every second of it
            if (nowMs - st.pendAt in 0 until 60_000L) return
            st.pendAt = nowMs
            synchronized(pending) {
                if (pending.size >= MAX_PENDING_9926) pending.pollFirst()
                pending.addLast(Pending9926(mint, nowMs, v, out[3], oldVerdict[mint]))
            }
        } catch (_: Throwable) { failed.incrementAndGet() }
    }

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
            var hi = Double.NaN; var lo = Double.NaN
            for (i in 0 until n) {
                val px = rows.p[i]
                if (rows.t[i] > p.atMs + GRADE_AFTER_MS_9926 || !(px > 0.0)) continue
                if (!(px <= hi)) hi = px
                if (!(px >= lo)) lo = px
            }
            val old = when (p.oldCortex) { null, "-" -> 0; "NO_READ" -> 2; else -> 1 }
            CoinRecord9909.grade9926(p.mint, p.verdict, pct(hi, p.px), pct(lo, p.px), p.atMs, old)
            gradedN.incrementAndGet()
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
        var firstPx = Double.NaN
        var bPx = 0.0; var bAt = 0L; var bSlot = Long.MIN_VALUE
        var rPx = 0.0; var rAt = 0L; var rSlot = Long.MIN_VALUE
        val before = doubleArrayOf(Double.NaN, Double.NaN, Double.NaN, Double.NaN)
        val ago = longArrayOf(30_000L, 120_000L, 600_000L, 300_000L)
        var buy60 = 0.0; var all60 = 0.0; var buy300 = 0.0; var all300 = 0.0; var sell300 = 0.0; var early300 = 0.0
        var buyers300 = 0L; var new120 = 0L; var last120 = 0L; var prev120 = 0L
        for (i in 0 until n) {
            val t = at[i]; val p = px[i]; val s = sol[i]; val b = buy[i].toInt() == 1; val w = wid[i]
            if (t > now || t <= 0L || !(p.isFinite() && p > 0.0)) continue
            count++
            if (t < firstAt) { firstAt = t; firstPx = p }
            if (t > newestAt || (t == newestAt && p > newestPx)) { newestAt = t; newestPx = p }
            val sl = (t.toDouble() / SLOT_MS_9926.toDouble()).toLong()
            if (sl == bSlot) { if (p >= bPx) { bPx = p; bAt = t } }
            else if (p > bPx) { if (bPx > 0.0) { rPx = bPx; rAt = bAt; rSlot = bSlot }; bPx = p; bAt = t; bSlot = sl }
            else if (sl == rSlot) { if (p >= rPx) { rPx = p; rAt = t } }
            else if (p > rPx) { rPx = p; rAt = t; rSlot = sl }
            for (k in 0 until 4) if (t <= now - ago[k]) before[k] = p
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
        if (before[3] > 0.0) out[18] = newestPx / before[3] - 1.0
        else if (count >= 3 && firstPx > 0.0) out[18] = newestPx / firstPx - 1.0
        return verdict9926(out)
    }

    /**
     * The one field on the coin's runner row: its newest read, and its newest graded read with the coin's own high and low (%)
     * in the 15 min after it and what the old Cortex's read said then; empty when the coin has no read.
     */
    fun field9926(mint: String): String {
        val now = CoinRecord9909.cortexRead9926(mint) ?: return ""
        val g = CoinRecord9909.gradeRead9926(mint)
        return " cortex=${VERDICTS_9926[now.first.coerceIn(0, VERDICTS_9926.size - 1)]}" +
            (g?.let { ",graded:${VERDICTS_9926[it.verdict.coerceIn(0, VERDICTS_9926.size - 1)]}${p0(it.maxPct)}/${p0(it.minPct)}" +
                ",oldCortex:${when (it.old) { 1 -> "refuse"; 2 -> "noRead"; else -> "pass" }}" } ?: "")
    }

    fun statusLine9926(): String {
        val byVerdict = synchronized(counts) { VERDICTS_9926.indices.joinToString(",") { "${VERDICTS_9926[it]}=${counts[it]}" } }
        return "coinCortex9926{asked=${asked.get()} skipped=${skipped.get()} queueFull=${dropped.get()} reads=${reads.get()} native=${nativeReads.get()} " +
            "failed=${failed.get()} graded=${gradedN.get()} waiting=${synchronized(pending) { pending.size }} $byVerdict}"
    }

    private fun p0(x: Double) = if (x.isFinite()) "%+.0f%%".format(java.util.Locale.US, x) else "-"


    internal fun resetForTest9926() {
        state.clear(); queued.clear(); oldVerdict.clear()
        synchronized(pending) { pending.clear() }
        synchronized(counts) { java.util.Arrays.fill(counts, 0L) }
        asked.set(0); skipped.set(0); dropped.set(0); reads.set(0); failed.set(0); nativeReads.set(0); gradedN.set(0)
    }

    /** Test hook: what the old Cortex said for [mint], as the gate's ask records it, without queueing a read. */
    internal fun oldForTest9926(mint: String, oldCortex: String?) { oldVerdict[mint] = oldCortex ?: "-" }

    /** Test hook: run one read on the caller's thread and grade what is due (no worker). */
    internal fun runForTest9926(mint: String, nowMs: Long) = runOne(mint, nowMs)
}
