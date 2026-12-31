package com.lifecyclebot.engine.truth

import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.HeliusCurveTape8354
import com.lifecyclebot.network.KeylessRpc8359
import com.lifecyclebot.network.PumpRoute9118
import com.lifecyclebot.network.PumpTx9728
import com.lifecyclebot.network.QuoteTruth8952
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9932 (R612) §A_CHART_FROM_BIRTH — owner, 30 Dec: "we should literally be able to build a full chart from birth on any token
 * that hits aate by all rights"; "anyone can read from the block chain tho. the data is free"; "make sure the database doesn't
 * become a huge issue".
 *
 * A pump.fun coin the phone first heard after its birth has a hole in its record: everything it did between its chain create and
 * the first trade the phone heard. On 9902 CZ64Zh was first heard 21.6 h after birth, 6mP1gz 21.6 h, EoVeHc 4.8 h, 8Z9DXC 2.6 h,
 * prGVMC 2.5 h, 4EFfD8 2.4 h, MOLLOP 2.3 h: their peak, stage and moves were read from the part the phone happened to hear.
 *
 * When a lane first looks at such a coin (HeliusCurveTape8354.hydrate9257), its curve's own history in that hole is read once
 * from the free public nodes only (KeylessRpc8359.KEYLESS_8359; no Helius credit): the curve's signatures from birth to the first
 * heard trade, then each transaction's own program-emitted TradeEvent (time, side, SOL, tokens, wallet, the curve's reserves).
 * Each trade goes the one route a stored history print goes (TradeTape8100.note8285, history only): LaunchHour8628 files it,
 * CoinRecord9909 folds it into the coin's life, CoinTrades9914 serves it. Nothing is estimated: a trade that is not read is not
 * on record, and the coin's record says whether its gap is complete ([GAP_FILLED_9932]) or not ([GAP_PARTIAL_9932]).
 *
 * Bounds: one coin at a time on one thread, off the trading path; at most [MAX_PAGES_9932] pages of signatures and [MAX_TX_9932]
 * transactions a coin (past that, V5.0.9934: half of them spread evenly over the gap, then every transaction around the highest
 * prices those showed, so the peak and its time come from the coin's own trades; the gap is PARTIAL); one call every [PACE_MS_9932] ms, under the node's own governor; a queue of [QUEUE_9932] coins; only the last 47 h
 * (LaunchHour8628 keeps 48 h). Disk: the trades go into LaunchHour8628's one table under its own 48 h retention, no new store.
 */
object ChainGap9932 {
    private const val GAP_NONE_9932 = 0
    const val GAP_QUEUED_9932 = 1   // V5.0.9933: read by CoinLife9603.gapPending9933
    /** Every trade from the chain birth to the first heard one is on record (or the phone heard the coin from its birth). */
    const val GAP_FILLED_9932 = 2
    /** Part of the gap was read: the caps were reached, or the history did not reach the birth. */
    const val GAP_PARTIAL_9932 = 3
    const val GAP_FAILED_9932 = 4

    /** A coin first heard within this of its birth has no gap. */
    private const val MIN_GAP_MS_9932 = 30_000L
    private const val KEEP_MS_9932 = 47L * 3_600_000L
    internal const val PAGE_9932 = 1000
    internal const val MAX_PAGES_9932 = 16   // V5.0.9934 — was 8: the whole signature list first (1,000 a call)
    internal const val MAX_TX_9932 = 800
    private const val PACE_MS_9932 = 450L
    private const val WORK_MS_9932 = 8L * 60_000L
    private const val QUEUE_9932 = 64
    private const val RETRY_MS_9932 = 30L * 60_000L

    private val queued = AtomicLong(); private val filled = AtomicLong(); private val partial = AtomicLong()
    private val failed = AtomicLong(); private val noBirth = AtomicLong(); private val queueFull = AtomicLong()
    private val txRead = AtomicLong(); private val taped = AtomicLong(); private val calls = AtomicLong()
    private val noGap = AtomicLong()

    private val worker by lazy {
        ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>(QUEUE_9932)) { r ->
            Thread(r, "chain-gap-9932").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
        }.apply { allowCoreThreadTimeOut(true); rejectedExecutionHandler = ThreadPoolExecutor.AbortPolicy() }
    }

    /**
     * A lane's first look at pump.fun coin [mint]: queue its gap once. Returns the state it is left in.
     * A failed read is asked again only after [RETRY_MS_9932].
     */
    fun request9932(mint: String, nowMs: Long = System.currentTimeMillis()): Int {
        val at = LongArray(1)
        val state = CoinRecord9909.gapState9932(mint, at)
        if (state == GAP_QUEUED_9932 || state == GAP_FILLED_9932 || state == GAP_PARTIAL_9932) return state
        if (state == GAP_FAILED_9932 && nowMs - at[0] < RETRY_MS_9932) return state
        val bf = CoinRecord9909.birthAndFirst9932(mint)
        val birth = bf?.get(0) ?: 0L
        if (birth <= 0L) { noBirth.incrementAndGet(); return GAP_NONE_9932 }
        val heard = bf?.get(1)?.takeIf { it > 0L } ?: nowMs
        val from = gapFrom9932(birth, heard, nowMs)
        if (from == 0L) {
            noGap.incrementAndGet(); CoinRecord9909.gap9932(mint, GAP_FILLED_9932, nowMs); return GAP_FILLED_9932
        }
        CoinRecord9909.gap9932(mint, GAP_QUEUED_9932, nowMs)
        jobs9935[mint] = longArrayOf(from, heard, birth)
        return try {
            worker.execute { fill9932(mint, from, heard, birth, paid = false) }
            queued.incrementAndGet(); GAP_QUEUED_9932
        } catch (_: RejectedExecutionException) {
            jobs9935.remove(mint)
            queueFull.incrementAndGet(); CoinRecord9909.gap9932(mint, GAP_NONE_9932, 0L); GAP_NONE_9932
        }
    }

    // ── V5.0.9935 (R613) §A_COIN_AT_THE_BUY_DOES_NOT_WAIT_IN_LINE (V5.0.9936: read in pages, readPaged9936) — a coin whose first live look is waiting on its gap
    //    (CoinLife9603.gapPending9933, R408) would otherwise wait behind every coin queued before it, one at a time at the free
    //    nodes' pace. Such a coin is read at once on its own thread through the trade path's own reads (Helius first), at most
    //    [URGENT_PER_HOUR_9935] coins an hour; every other coin stays on the free nodes. ──
    private const val URGENT_PER_HOUR_9935 = 6
    private const val URGENT_PACE_MS_9935 = 120L
    private val jobs9935 = java.util.concurrent.ConcurrentHashMap<String, LongArray>()
    private val started9935 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val urgentTimes9935 = java.util.ArrayDeque<Long>()
    private val urgent9935 = AtomicLong(); private val urgentRefused9935 = AtomicLong(); private val pagedRefused9936 = AtomicLong()
    private val urgentWorker9935 by lazy {
        ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>(4)) { r ->
            Thread(r, "chain-gap-urgent-9935").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true); rejectedExecutionHandler = ThreadPoolExecutor.AbortPolicy() }
    }

    /** Pure: may one more coin be read on the paid route at [nowMs], given the times of those read in the last hour? */
    internal fun urgentAllowed9935(times: java.util.ArrayDeque<Long>, nowMs: Long, perHour: Int): Boolean {
        while (times.isNotEmpty() && nowMs - times.peekFirst() >= 3_600_000L) times.pollFirst()
        if (times.size >= perHour) return false
        times.addLast(nowMs); return true
    }

    /** The buy gate is waiting on [mint]'s gap: read it now, ahead of the queue, if it has not started and the hour allows. */
    fun urgent9935(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (CoinRecord9909.gapState9932(mint) != GAP_QUEUED_9932 || mint in started9935) return false
        val job = jobs9935[mint] ?: return false
        if (!synchronized(urgentTimes9935) { urgentAllowed9935(urgentTimes9935, nowMs, URGENT_PER_HOUR_9935) }) {
            urgentRefused9935.incrementAndGet(); return false
        }
        if (!started9935.add(mint)) return false
        return try {
            urgentWorker9935.execute { fill9932(mint, job[0], job[1], job[2], paid = true) }
            urgent9935.incrementAndGet(); true
        } catch (_: RejectedExecutionException) { started9935.remove(mint); false }
    }

    /** Pure: where the gap's read starts (chain ms), or 0 when there is no gap to read. */
    internal fun gapFrom9932(birthMs: Long, heardMs: Long, nowMs: Long): Long {
        if (birthMs <= 0L || heardMs - birthMs < MIN_GAP_MS_9932) return 0L
        val from = maxOf(birthMs, nowMs - KEEP_MS_9932)
        return if (heardMs - from < MIN_GAP_MS_9932) 0L else from
    }

    private fun fill9932(mint: String, fromMs: Long, heardMs: Long, birthMs: Long, paid: Boolean) {
        // V5.0.9935 — whichever route starts a coin reads it; the other skips it
        if (!paid && !started9935.add(mint)) return
        try {
            val deadline = System.nanoTime() + WORK_MS_9932 * 1_000_000L
            var last = 0L
            fun route(viaTrade: Boolean): (String, JSONArray) -> Any? = { method, params ->
                val wait = (if (viaTrade) URGENT_PACE_MS_9935 else PACE_MS_9932) - (System.currentTimeMillis() - last)
                if (wait > 0L) try { Thread.sleep(wait) } catch (_: InterruptedException) {}
                last = System.currentTimeMillis()
                if (System.nanoTime() >= deadline) null else { calls.incrementAndGet(); if (viaTrade) trade9935(method, params) else keyless9932(method, params) }
            }
            val sink: (ChainLaunchFeed8179.TradeEvent8179, String) -> Unit = { ev, sig ->
                if (HeliusCurveTape8354.gapPrint9932(ev, sig, System.currentTimeMillis())) taped.incrementAndGet()
            }
            val state = try {
                // V5.0.9936 (R613 amended) — the paid route reads the gap's transactions in pages, not one call each; when its
                // first page is not served (no Helius, or the method refused) the coin is read on the free nodes at once instead
                var st = if (paid) readPaged9936(mint, fromMs, heardMs, birthMs, route(true), sink) else read9932(mint, fromMs, heardMs, birthMs, route(false), sink)
                if (paid && st == GAP_FAILED_9932) { pagedRefused9936.incrementAndGet(); st = read9932(mint, fromMs, heardMs, birthMs, route(false), sink) }
                st
            } catch (_: Throwable) { GAP_FAILED_9932 }
            when (state) { GAP_FILLED_9932 -> filled; GAP_PARTIAL_9932 -> partial; else -> failed }.incrementAndGet()
            CoinRecord9909.gap9932(mint, state, System.currentTimeMillis())
            if (state != GAP_FAILED_9932) try { ChartTurn9727.onTrade(mint, System.currentTimeMillis()) } catch (_: Exception) {}
        } finally { jobs9935.remove(mint); started9935.remove(mint) }
    }

    /** V5.0.9935 — one read through the trade path's own RPC order (Helius first), for a coin the buy gate waits on. */
    private fun trade9935(method: String, params: JSONArray): Any? {
        val root = com.lifecyclebot.engine.WalletManager.getWallet()?.boundedTradeRead9292(method, params, 2_500L) ?: return null
        return if (root.isNull("result")) null else root.opt("result")
    }

    /**
     * The gap of [mint] from [fromMs] to [heardMs] through [get] (one chain read: the method's `result`, null when no node
     * answered): every trade the curve's history holds there goes to [sink] (all of them up to [MAX_TX_9932] transactions, else the
     * sample and the stretches around its highest prices). Returns the GAP_* state.
     */
    internal fun read9932(mint: String, fromMs: Long, heardMs: Long, birthMs: Long, get: (String, JSONArray) -> Any?,
                          sink: (ChainLaunchFeed8179.TradeEvent8179, String) -> Unit): Int {
        val fromSec = fromMs / 1000L
        val heardSec = heardMs / 1000L - 1L   // the first heard second is on record already; the gap ends before it
        val walk = signatures9932(PumpRoute9118.curveOf9118(mint), fromSec, heardSec, get) ?: return GAP_FAILED_9932
        val sigs = walk.sigs
        var complete = walk.reached && fromMs <= birthMs
        var read = 0
        // V5.0.9934 — one transaction: its trades go to the sink; the highest curve price it states, NaN when it holds none
        fun one(i: Int): Double {
            val sig = sigs[i].first
            val tx = get("getTransaction", JSONArray().put(sig).put(JSONObject().put("encoding", "json").put("commitment", "confirmed")
                .put("maxSupportedTransactionVersion", ChainLaunchFeed8179.MARKET_TX_VERSION_9101))) as? JSONObject
            if (tx == null) { complete = false; return Double.NaN }
            txRead.incrementAndGet(); read++
            var high = Double.NaN
            for (ev in trades9932(mint, tx, sig)) {
                sink(ev, sig)
                val px = ev.virtualSol / ev.virtualTokens
                if (px.isFinite() && px > 0.0 && !(px <= high)) high = px
            }
            return high
        }
        if (sigs.size <= MAX_TX_9932) {
            for (i in sigs.indices) one(i)
        } else {
            // V5.0.9934 (R612 amended) — a gap past the cap: transactions spread evenly over the whole gap first, then every
            // transaction between the samples around the highest prices they showed, so the coin's peak and its time are read
            // from its own trades there and not missed in an unread middle. The gap stays PARTIAL.
            complete = false
            val sample = sample9932(sigs.size, MAX_TX_9932 / 2)
            val high = HashMap<Int, Double>(sample.size * 2)
            for (i in sample) { val h = one(i); if (h.isFinite()) high[i] = h }
            for (i in dense9932(sample, high, sigs.size, MAX_TX_9932 - sample.size)) one(i)
        }
        return if (complete) GAP_FILLED_9932 else if (read == 0 && !walk.reached) GAP_FAILED_9932 else GAP_PARTIAL_9932
    }

    // ── V5.0.9936 (R613 amended) §THE_PAID_GAP_IN_PAGES — Helius getTransactionsForAddress returns a curve's transactions oldest
    //    first, whole (meta.logMessages as getTransaction gives them), filtered to the gap's chain seconds and to successful ones,
    //    [PAGE_PAID_9936] a call at 10 credits per 100 transactions (Helius docs, getTransactionsForAddress, full mode). 9935 asked
    //    the same route for up to 16 signature pages and 800 single transactions (about 816 calls); a gap of 800 is now 8 calls
    //    and about 80 credits, and its whole length up to [MAX_PAID_TX_9936] is read, nothing sampled. ──
    internal const val PAGE_PAID_9936 = 100
    internal const val MAX_PAID_TX_9936 = 6_000

    /** Pure (V5.0.9936): the getTransactionsForAddress parameters for one page of the gap of [curve]. */
    internal fun pagedParams9936(curve: String, fromSec: Long, toSec: Long, token: String?): JSONArray {
        val opts = JSONObject().put("transactionDetails", "full").put("sortOrder", "asc").put("limit", PAGE_PAID_9936)
            .put("commitment", "confirmed").put("encoding", "json")
            .put("maxSupportedTransactionVersion", ChainLaunchFeed8179.MARKET_TX_VERSION_9101)
            .put("filters", JSONObject().put("status", "succeeded")
                .put("blockTime", JSONObject().put("gte", fromSec).put("lte", toSec)))
        if (token != null) opts.put("paginationToken", token)
        return JSONArray().put(curve).put(opts)
    }

    /**
     * V5.0.9936: the gap of [mint] read in pages of whole transactions (getTransactionsForAddress through [get]); every trade goes
     * to [sink]. FILLED when the last page was reached and the gap starts at the birth, PARTIAL past [MAX_PAID_TX_9936] or when a
     * later page went unanswered, FAILED when the first did.
     */
    internal fun readPaged9936(mint: String, fromMs: Long, heardMs: Long, birthMs: Long, get: (String, JSONArray) -> Any?,
                               sink: (ChainLaunchFeed8179.TradeEvent8179, String) -> Unit): Int {
        val curve = PumpRoute9118.curveOf9118(mint)
        val fromSec = fromMs / 1000L
        val toSec = heardMs / 1000L - 1L
        var token: String? = null
        var read = 0
        var pages = 0
        while (read < MAX_PAID_TX_9936) {
            val res = get("getTransactionsForAddress", pagedParams9936(curve, fromSec, toSec, token)) as? JSONObject
                ?: return if (pages == 0) GAP_FAILED_9932 else GAP_PARTIAL_9932
            pages++
            val rows = res.optJSONArray("data") ?: return if (pages == 1) GAP_FAILED_9932 else GAP_PARTIAL_9932
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val sig = row.optJSONObject("transaction")?.optJSONArray("signatures")?.optString(0).orEmpty()
                val t = row.optLong("blockTime", 0L)
                if (sig.isBlank() || t !in fromSec..toSec) continue
                txRead.incrementAndGet(); read++
                for (ev in trades9932(mint, row, sig)) sink(ev, sig)
            }
            token = if (res.isNull("paginationToken")) null else res.optString("paginationToken").takeIf { it.isNotBlank() }
            if (token == null || rows.length() == 0) return if (fromMs <= birthMs) GAP_FILLED_9932 else GAP_PARTIAL_9932
        }
        return GAP_PARTIAL_9932
    }

    /** Pure (V5.0.9934): [k] indexes of [n] spread evenly, the first and the last included, ascending. */
    internal fun sample9932(n: Int, k: Int): IntArray {
        if (n <= 0 || k <= 0) return IntArray(0)
        if (k >= n) return IntArray(n) { it }
        if (k == 1) return intArrayOf(0)
        return IntArray(k) { j -> ((j.toLong() * (n - 1)) / (k - 1)).toInt() }.distinct().toIntArray()
    }

    /**
     * Pure (V5.0.9934): up to [budget] indexes not in [sample] (ascending), taken from the stretches between each sampled index
     * and its neighbours, the sample with the highest price [high] first, so the transactions around the coin's top are read.
     */
    internal fun dense9932(sample: IntArray, high: Map<Int, Double>, n: Int, budget: Int): List<Int> {
        if (budget <= 0 || sample.isEmpty()) return emptyList()
        val sampled = sample.toHashSet()
        val picked = java.util.TreeSet<Int>()
        val pos = HashMap<Int, Int>(sample.size * 2).also { m -> sample.forEachIndexed { j, i -> m[i] = j } }
        for ((i, _) in high.entries.sortedByDescending { it.value }) {
            val j = pos[i] ?: continue
            val lo = if (j > 0) sample[j - 1] + 1 else 0
            val hi = if (j < sample.size - 1) sample[j + 1] - 1 else n - 1
            // nearest first, both sides of the sample
            var d = 1
            while (picked.size < budget && (i - d >= lo || i + d <= hi)) {
                if (i - d >= lo && i - d !in sampled) picked.add(i - d)
                if (picked.size < budget && i + d <= hi && i + d !in sampled) picked.add(i + d)
                d++
            }
            if (picked.size >= budget) break
        }
        return picked.toList()
    }

    internal class Walk9932(val sigs: List<Pair<String, Long>>, val reached: Boolean)

    /**
     * The curve's successful transactions from [fromSec] to [heardSec] inclusive (chain seconds, oldest first), walked back page by page
     * from the newest; [Walk9932.reached] when the walk got past [fromSec] or the curve's first transaction. Null when the first
     * page went unanswered or a row has no time or signature.
     */
    internal fun signatures9932(curve: String, fromSec: Long, heardSec: Long, get: (String, JSONArray) -> Any?): Walk9932? {
        val out = ArrayList<Pair<String, Long>>()
        var before: String? = null
        var pages = 0
        var reached = false
        while (pages < MAX_PAGES_9932) {
            val opts = JSONObject().put("limit", PAGE_9932).put("commitment", "confirmed")
            if (before != null) opts.put("before", before)
            val page = get("getSignaturesForAddress", JSONArray().put(curve).put(opts)) as? JSONArray
                ?: return if (pages == 0) null else Walk9932(out.sortedBy { it.second }, false)
            pages++
            var oldest = Long.MAX_VALUE
            for (i in 0 until page.length()) {
                val row = page.optJSONObject(i) ?: return null
                val t = row.optLong("blockTime", 0L)
                val sig = row.optString("signature")
                if (t <= 0L || sig.isBlank()) return null
                oldest = minOf(oldest, t)
                if (t in fromSec..heardSec && (!row.has("err") || row.isNull("err"))) out.add(sig to t)
            }
            if (page.length() < PAGE_9932 || oldest < fromSec) { reached = true; break }
            before = page.optJSONObject(page.length() - 1)?.optString("signature")?.takeIf { it.isNotBlank() } ?: break
        }
        return Walk9932(out.sortedBy { it.second }, reached)
    }

    private const val PROGRAM_DATA_9949 = "Program data: "

    /** Pure: [mint]'s trades in one confirmed transaction, as the pump.fun program itself logged them (SOL-quoted curves). */
    internal fun trades9932(mint: String, tx: JSONObject, sig: String): List<ChainLaunchFeed8179.TradeEvent8179> {
        val meta = tx.optJSONObject("meta") ?: return emptyList()
        if (meta.has("err") && !meta.isNull("err")) return emptyList()
        val raw = meta.optJSONArray("logMessages") ?: return emptyList()
        val logs = List(raw.length()) { raw.optString(it) }
        if (logs.any { it.contains("truncated", true) }) return emptyList()
        val out = ArrayList<ChainLaunchFeed8179.TradeEvent8179>(2)
        // V5.0.9949 — the program's own TradeEvents, read from the log stack here: PumpTx9728 leaves `emitted` unasked (null) for
        // every coin whose address ends in "pump", so the 9932 filter (emitted == true) dropped every trade of every such coin
        val emitted = com.lifecyclebot.network.HeliusCurveTape8354.pumpEmitted9105(logs)
        for ((i, line) in logs.withIndex()) {
            if (!line.startsWith(PumpTx9728.TRADE_LINE) || i !in emitted) continue
            val bytes = try { java.util.Base64.getDecoder().decode(line.substring(PROGRAM_DATA_9949.length).trim()) } catch (_: Throwable) { null } ?: continue
            val ev = try { ChainLaunchFeed8179.decodeTradeEvent8952(bytes) { Double.NaN } } catch (_: Throwable) { null } ?: continue
            if (ev.mint == mint && ev.quote8952 == QuoteTruth8952.SOL) out.add(ev)
        }
        return out
    }

    /** One read from the free public nodes only: the method's `result` (object or array), null when none answered. */
    internal fun keyless9932(method: String, params: JSONArray): Any? {   // V5.0.9991 — also ChainBackfill9991's one read
        val body = JSONObject().put("jsonrpc", "2.0").put("id", "9932").put("method", method).put("params", params).toString()
        val http = com.lifecyclebot.network.SharedHttpClient.base
        for (url in KeylessRpc8359.marketLadder8359(KeylessRpc8359.KEYLESS_8359, method)) {
            if (!KeylessRpc8359.isKeyless8359(url) || !KeylessRpc8359.beforeCall8359(url)) continue
            try {
                val req = Request.Builder().url(url).header("Content-Type", "application/json")
                    .post(body.toRequestBody("application/json".toMediaType())).build()
                val got = http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) { KeylessRpc8359.afterCall8359(url, r.code); return@use null }
                    val j = try { JSONObject(r.body?.string().orEmpty()) } catch (_: Throwable) { null }
                    if (j == null) { KeylessRpc8359.afterCall8359(url, 0); return@use null }
                    j.optJSONObject("error")?.let { e ->
                        KeylessRpc8359.noteRpcError8441(url, method, e.optInt("code", -1), e.optString("message"))
                        KeylessRpc8359.afterCall8359(url, r.code, e.optInt("code", -1)); return@use null
                    }
                    KeylessRpc8359.afterCall8359(url, r.code)
                    if (j.isNull("result")) null else j.opt("result")
                }
                if (got != null) return got
            } catch (_: Throwable) { KeylessRpc8359.afterCall8359(url, 0) }
        }
        return null
    }

    fun statusLine9932(): String = "chainGap9932{queued=${queued.get()} filled=${filled.get()} partial=${partial.get()} failed=${failed.get()} " +
        "noGap=${noGap.get()} noBirth=${noBirth.get()} queueFull=${queueFull.get()} calls=${calls.get()} tx=${txRead.get()} trades=${taped.get()} " +
        "urgent9935=${urgent9935.get()} urgentRefused9935=${urgentRefused9935.get()} pagedRefused9936=${pagedRefused9936.get()}}"
}
