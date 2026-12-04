package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9250 §THE_WHOLE_NETWORKS_REAL_PATHS
 *
 * Owner, 4 Dec 18:06: "its meant to be the entire solana network". The winners table of 9249 covers pump.fun launches because
 * the launch tape is the only record with every print of a coin; for every other coin the bot decides on (graduated PumpSwap
 * pools, Raydium, LaunchLab, Meteora, Orca, established coins at any market cap) the only record was the labeler's sampled
 * marks — the reads that miss the lows and the peaks (section 353: 4.7 points under the real path, 2,453 "losses" that ran
 * +100 %).
 *
 * This keeps the real path of those coins: the first decision on a coin outside its launch hour is noted (mint, lane,
 * admitted, price, market cap, liquidity, venue), and 24 hours later the pool's own 5-minute candles (GeckoTerminal's
 * keyless pool OHLCV, the source SolanaOhlcvFeed6916 already reads; open / high / low / close / volume of every interval) are
 * read once and filed. The launch-hour export carries the rows (`VENUE_PATH_9250`), so one upload holds true paths across
 * venues and market caps, and the same study — who reached +25 %, +100 %, +1,000 % from which state, and which exit keeps
 * it — runs over the whole network. Measurement only: nothing here admits or refuses a trade. One read a minute at most,
 * behind the feed's own slot and cooldown, so it never takes a call a live decision needs.
 */
object VenueTruth9250 {
    private const val HOUR = 3_600_000L
    private const val PATH_MS_9250 = 24 * HOUR
    private const val GIVE_UP_MS_9250 = 40 * HOUR
    private const val ONCE_PER_MS_9250 = 24 * HOUR
    private const val PENDING_CAP_9250 = 6_000
    private const val FETCH_EVERY_MS_9250 = 60_000L
    private const val KEEP_MS_9250 = 5 * 24 * HOUR
    private const val MIN_BARS_9250 = 12
    private const val PENDING_FILE_9250 = "venue_truth_pending_9250.jsonl"
    internal const val PATHS_FILE_9250 = "venue_truth_paths_9250.jsonl"
    internal const val KIND_9250 = "VENUE_PATH_9250"

    internal class Pending9250(val mint: String, val lane: String, val admitted: Boolean, val atMs: Long, val priceUsd: Double,
                               val mcapUsd: Double, val liqUsd: Double, val venue: Double, val pool: String)

    private val pending = ConcurrentLinkedQueue<Pending9250>()
    private val pendingN = AtomicInteger(0)
    private val seen = ConcurrentHashMap<String, Long>()
    private val noted = AtomicLong(0L)
    private val filed = AtomicLong(0L)
    private val noCandles = AtomicLong(0L)
    private val expired = AtomicLong(0L)
    @Volatile private var loaded = false
    @Volatile private var worker: Thread? = null

    private fun dir(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir } catch (_: Throwable) { null }

    /** LaunchHour8628.observeDecision: a lane decided on [ts]. The first decision on a coin outside its launch hour is noted. */
    fun observe9250(ts: TokenState, lane: String, admit: Boolean, at: Long) {
        val mint = ts.mint
        if (mint.length !in 32..44) return
        val last = seen[mint]
        if (last != null && at - last < ONCE_PER_MS_9250) return
        val born = try { CanonicalTokenBirthTime7440.peekBirthMs8418(mint, at) } catch (_: Throwable) { null }
        if (born != null && at - born in 0L..HOUR) return   // its launch hour is on the launch tape, print by print
        load9250()
        val known = seen[mint]   // the pending file may have held it
        if (known != null && at - known < ONCE_PER_MS_9250) return
        seen[mint] = at
        if (seen.size > 60_000) seen.entries.removeIf { at - it.value > ONCE_PER_MS_9250 }
        if (pendingN.get() >= PENDING_CAP_9250) return
        val venue = try { LearnerColumns8798.venueOf(mint, ts.tokenMap.venue, ts.tokenMap.dexId, ts.lastPriceDex, ts.tokenMap.migratedOrGraduated, "") } catch (_: Throwable) { Double.NaN }
        val p = Pending9250(mint, lane.take(24), admit, at, ts.lastPrice, ts.lastMcap, ts.lastLiquidityUsd, venue, ts.tokenMap.pairAddress.ifBlank { ts.tokenMap.poolAddress })
        pending.add(p); pendingN.incrementAndGet(); noted.incrementAndGet()
        try { dir()?.let { File(it, PENDING_FILE_9250).appendText(pendingJson9250(p).toString() + "\n") } } catch (_: Throwable) {}
        if (worker == null) start9250()
    }

    internal fun pendingJson9250(p: Pending9250): JSONObject = JSONObject().put("mint", p.mint).put("lane", p.lane).put("admitted", p.admitted)
        .put("atMs", p.atMs).put("priceUsd", fin(p.priceUsd)).put("mcapUsd", fin(p.mcapUsd)).put("liqUsd", fin(p.liqUsd))
        .put("venue", fin(p.venue)).put("pool", p.pool)

    private fun fin(v: Double): Any = if (v.isFinite()) v else JSONObject.NULL

    internal fun pendingOf9250(o: JSONObject): Pending9250? {
        val mint = o.optString("mint"); val at = o.optLong("atMs", 0L)
        if (mint.length !in 32..44 || at <= 0L) return null
        return Pending9250(mint, o.optString("lane"), o.optBoolean("admitted"), at, o.optDouble("priceUsd", Double.NaN),
            o.optDouble("mcapUsd", Double.NaN), o.optDouble("liqUsd", Double.NaN), o.optDouble("venue", Double.NaN), o.optString("pool"))
    }

    /** The noted decisions survive a restart: the pending file is read back once, less the coins already filed or too old. */
    private fun load9250() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            val d = dir() ?: return
            val now = System.currentTimeMillis()
            val done = HashSet<String>()
            try {
                File(d, PATHS_FILE_9250).takeIf { it.exists() }?.forEachLine { l ->
                    val m = l.substringAfter("\"mint\":\"", "").substringBefore('"'); if (m.isNotBlank()) done.add(m)
                }
            } catch (_: Throwable) {}
            val keep = ArrayList<Pending9250>()
            try {
                File(d, PENDING_FILE_9250).takeIf { it.exists() }?.forEachLine { l ->
                    val p = try { pendingOf9250(JSONObject(l)) } catch (_: Throwable) { null } ?: return@forEachLine
                    seen[p.mint] = maxOf(seen[p.mint] ?: 0L, p.atMs)
                    if (p.mint !in done && now - p.atMs < GIVE_UP_MS_9250 && keep.size < PENDING_CAP_9250) keep.add(p)
                }
                File(d, PENDING_FILE_9250).writeText(keep.joinToString("") { pendingJson9250(it).toString() + "\n" })
            } catch (_: Throwable) {}
            keep.forEach { pending.add(it); pendingN.incrementAndGet() }
            if (keep.isNotEmpty() && worker == null) start9250()
        }
    }

    @Synchronized private fun start9250() {
        if (worker != null || dir() == null) return
        worker = Thread({
            while (true) {
                try { Thread.sleep(FETCH_EVERY_MS_9250) } catch (_: InterruptedException) {}
                try { step9250(System.currentTimeMillis()) } catch (_: Throwable) {}
            }
        }, "venue-truth-9250").apply { isDaemon = true; start() }
    }

    /** One coin whose 24 hours have passed: its pool's 5-minute candles are read once and filed. */
    private fun step9250(nowMs: Long) {
        val wait = try { com.lifecyclebot.network.SolanaOhlcvFeed6916.providerSlotWait7809(nowMs) } catch (_: Throwable) { return }
        if (wait.cooldown || wait.waitMs > 0L) return
        val p = pending.peek() ?: return
        if (nowMs - p.atMs < PATH_MS_9250) return   // the queue is in decision order: the oldest is not due, so none is
        pending.poll(); pendingN.decrementAndGet()
        if (nowMs - p.atMs > GIVE_UP_MS_9250) { expired.incrementAndGet(); return }
        val candles = try { com.lifecyclebot.network.SolanaOhlcvFeed6916.fetchCandles6916(p.mint, "5m", 600, p.pool) } catch (_: Throwable) { emptyList() }
        val row = pathRow9250(p, candles.map { doubleArrayOf(it.ts.toDouble(), it.openUsd, it.highUsd, it.lowUsd, it.priceUsd, it.periodVolumeUsd8521 ?: Double.NaN) })
        if (row == null) { noCandles.incrementAndGet(); return }
        try {
            val f = File(dir() ?: return, PATHS_FILE_9250)
            if (f.exists() && f.length() > 48L * 1024 * 1024) trim9250(f, nowMs)
            f.appendText(row.toString() + "\n"); filed.incrementAndGet()
        } catch (_: Throwable) {}
    }

    /**
     * Pure: the filed row — the decision and the coin's candles from 30 minutes before it to 24 hours after:
     * bars [seconds from the decision, open, high, low, close, volume USD]. Null under [MIN_BARS_9250] bars after it.
     */
    internal fun pathRow9250(p: Pending9250, candles: List<DoubleArray>): JSONObject? {
        val bars = JSONArray()
        var after = 0
        for (c in candles.sortedBy { it[0] }) {
            val t = c[0].toLong()
            if (t < p.atMs - 30 * 60_000L || t > p.atMs + PATH_MS_9250) continue
            if (!(c[4].isFinite() && c[4] > 0.0)) continue
            val o = if (c[1].isFinite() && c[1] > 0.0) c[1] else c[4]
            val h = if (c[2].isFinite() && c[2] > 0.0) c[2] else maxOf(o, c[4])
            val l = if (c[3].isFinite() && c[3] > 0.0) c[3] else minOf(o, c[4])
            bars.put(JSONArray().put((t - p.atMs) / 1000L).put(o).put(h).put(l).put(c[4]).put(if (c[5].isFinite()) Math.round(c[5]).toDouble() else JSONObject.NULL))
            if (t >= p.atMs) after++
        }
        if (after < MIN_BARS_9250) return null
        return pendingJson9250(p).put("kind", KIND_9250).put("decisionMs", p.atMs).put("barSec", 300).put("bars", bars)
    }

    private fun trim9250(f: File, nowMs: Long) {
        val keep = f.readLines().filter { l -> (l.substringAfter("\"decisionMs\":", "0").takeWhile { it.isDigit() }.toLongOrNull() ?: 0L) >= nowMs - KEEP_MS_9250 }
        f.writeText(keep.joinToString("") { it + "\n" })
    }

    /** LaunchHour8628.export: every filed path of the last five days, appended to the launch-hour export. */
    fun appendTo9250(w: java.io.Writer): Int {
        val f = File(dir() ?: return 0, PATHS_FILE_9250)
        if (!f.exists()) return 0
        var n = 0
        f.forEachLine { l -> if (l.startsWith("{") && l.contains(KIND_9250)) { w.write(l); w.write("\n"); n++ } }
        return n
    }

    fun statusLine9250(): String = "venueTruth9250[noted=${noted.get()} waiting=${pendingN.get()} filed=${filed.get()} noCandles=${noCandles.get()} " +
        "expired=${expired.get()} rule=the first decision on a coin outside its launch hour is noted and, 24 h later, the pool's 5-minute " +
        "candles (open / high / low / close) are filed for the export — the real path of every venue and market cap; measurement only]"
}
