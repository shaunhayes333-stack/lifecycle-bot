package com.lifecyclebot.network

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * V5.0.9369 §TWO_GB_A_DAY — owner, 10 Dec 18:22: "cut it right back thats fucking insane!!!!! max 2 gig a day. stop streaming
 * rubbish" (18:05: "over 120 gig in 2 days"). Measured (16:15 report, 5.0.9364, UTC day to 06:15): the three firehoses alone moved
 * ~7.0 GB in 6.25 h — the pump.fun program logs stream (MINT_LOGS 2,492 MB; 47 % of its frames failed transactions the stream
 * cannot filter), the watched-wallet stream (SMART_MONEY_STREAM 2,236 MB; 4 buys seen in the session) and the per-mint full
 * transaction tape (HELIUS_TAPE_8307 2,188 MB; 85 % of its transactions not swaps). None of them can fit in 2 GB a day.
 *
 * The rule, by the phone's own count for this app (TrafficStats, local day, kept across restarts):
 *  - the program firehose and the wallet firehose never stream (superseding 8475 "lean on helius" for the program stream: the
 *    tape comes from PumpPortal's per-coin trades, or the per-mint fallback);
 *  - the per-mint full-transaction tape streams only while the day is under its pace ([pace9369]);
 *  - at the day's [DAY_BUDGET_BYTES_9369] every HTTP call that is not execution (sends, blockhash, balances, fees, Jupiter /
 *    PumpPortal trade routes) is refused locally, and no new per-mint stream opens, until the next local day.
 */
// ── V5.0.9370 §SPEND_THE_DAY_ON_WHAT_TRADES — owner, 10 Dec 18:30: "raise it to 4 gig. be smarter about how he handle data. the
//    meme trader still needs to function correctly just not burn thru 500 gig of data a week". The budget is 4 GB a day, spent by
//    priority against the day's pace (150 MB + budget x the share of the local day gone), by the phone's own count:
//      1. execution (sends, blockhash, balances, fees, Jupiter / Jito / PumpPortal trade routes) — always;
//      2. the pump.fun program tape (the meme trader's view of every launch's trades) — while the day is under pace, with a
//         100 MB margin before it comes back on, so it runs in long stretches, not flickers; at the true wire cost the phone
//         counts, so if the stream is compressed on the wire it simply runs more of the day;
//      3. the per-mint full-transaction tape — only under three quarters of pace (it yields first);
//      4. Helius enrichment reads (transaction history, parsed transactions, DAS) — refused while the day is over pace;
//      5. the watched-wallet firehose — never (2,236 MB in 6.25 h for 4 buys seen).
//    Past the day's budget only execution goes out. ──
object DataBudget9369 {
    const val DAY_BUDGET_BYTES_9369 = 4_000_000_000L   // V5.0.9370 — owner raised 2 GB to 4 GB (10 Dec 18:30)
    internal const val PROGRAM_MARGIN_BYTES_9370 = 100_000_000L
    @Volatile private var programOn9370 = true
    private val programFlips9370 = java.util.concurrent.atomic.AtomicLong(0L)
    private val enrichmentRefused9370 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure: the program tape's next state — off once the day passes pace, on again only [margin] under it. */
    internal fun programNext9370(on: Boolean, used: Long, pace: Long, margin: Long = PROGRAM_MARGIN_BYTES_9370): Boolean =
        if (on) used <= pace else used < pace - margin

    /** The pump.fun program tape: rationed against the day's pace (it has first claim after execution). */
    fun programTapeAllowed9370(nowMs: Long = System.currentTimeMillis()): Boolean {
        val next = programNext9370(programOn9370, usedToday9369(nowMs), pace9369(dayFraction(nowMs)))
        if (next != programOn9370) { programOn9370 = next; programFlips9370.incrementAndGet() }
        return next
    }
    /** Pure: the day's spend allowed by [dayFraction] of the local day, with a 150 MB start. */
    fun pace9369(dayFraction: Double, budget: Long = DAY_BUDGET_BYTES_9369): Long =
        (150_000_000L + budget * dayFraction.coerceIn(0.0, 1.0)).toLong().coerceAtMost(budget)

    @Volatile private var day = -1L
    @Volatile private var lastRaw = -1L
    @Volatile private var used = 0L
    @Volatile private var lastSaveMs = 0L
    @Volatile private var loaded = false
    private val refused = java.util.concurrent.atomic.AtomicLong(0L)
    private val firehoseHeld = java.util.concurrent.atomic.AtomicLong(0L)

    private fun localDay(nowMs: Long): Long {
        val off = try { java.util.TimeZone.getDefault().getOffset(nowMs).toLong() } catch (_: Throwable) { 0L }
        return (nowMs + off) / 86_400_000L
    }
    private fun dayFraction(nowMs: Long): Double {
        val off = try { java.util.TimeZone.getDefault().getOffset(nowMs).toLong() } catch (_: Throwable) { 0L }
        return ((nowMs + off) % 86_400_000L) / 86_400_000.0
    }
    private fun raw(): Long = try {
        val uid = android.os.Process.myUid()
        val rx = android.net.TrafficStats.getUidRxBytes(uid); val tx = android.net.TrafficStats.getUidTxBytes(uid)
        if (rx < 0L || tx < 0L) -1L else rx + tx
    } catch (_: Throwable) { -1L }

    private fun prefs() = try { com.lifecyclebot.AATEApp.appContextOrNull()?.getSharedPreferences("data_budget_9369", 0) } catch (_: Throwable) { null }

    /** Pure: the day's bytes after a read of [raw] (the uid counter since boot; it restarts at 0 after a reboot). */
    internal fun advance9369(usedBefore: Long, lastRaw: Long, raw: Long): Long = when {
        raw < 0L -> usedBefore
        lastRaw < 0L -> usedBefore
        raw >= lastRaw -> usedBefore + (raw - lastRaw)
        else -> usedBefore + raw   // the phone restarted: its counter began again at 0
    }

    /** The app's bytes today (received + sent), as the phone counts them. */
    @Synchronized private fun usedToday9369(nowMs: Long = System.currentTimeMillis()): Long {
        val d = localDay(nowMs)
        val r = raw()
        if (!loaded) {
            loaded = true
            prefs()?.let { p -> if (p.getLong("day", -1L) == d) { used = p.getLong("used", 0L); lastRaw = p.getLong("raw", -1L) } }
            if (lastRaw < 0L) lastRaw = r   // a first day starts at this read; a saved day continues (a reboot is read by advance9369)
            day = d
        }
        if (d != day) { day = d; used = 0L; lastRaw = r }
        used = advance9369(used, lastRaw, r)
        if (r >= 0L) lastRaw = r
        if (nowMs - lastSaveMs > 60_000L) {
            lastSaveMs = nowMs
            try { prefs()?.edit()?.putLong("day", d)?.putLong("used", used)?.putLong("raw", lastRaw)?.apply() } catch (_: Throwable) {}
        }
        return used
    }

    /** The watched-wallet firehose: never (owner, 10 Dec 18:22). V5.0.9370: the program tape is rationed ([programTapeAllowed9370]). */
    fun firehoseAllowed9369(): Boolean { firehoseHeld.incrementAndGet(); return false }

    /** The per-mint full-transaction tape: only under three quarters of the day's pace (V5.0.9370: it yields before the program tape). */
    fun perMintTapeAllowed9369(nowMs: Long = System.currentTimeMillis()): Boolean = usedToday9369(nowMs) < pace9369(dayFraction(nowMs)) * 3 / 4

    /** V5.0.9370 — the day is over its pace: Helius enrichment reads wait. */
    private fun overPace9370(nowMs: Long): Boolean = usedToday9369(nowMs) > pace9369(dayFraction(nowMs))

    /** Pure: is a request Helius enrichment (history, parsed transactions, DAS) — the first HTTP to wait when over pace? */
    internal fun enrichment9370(host: String, path: String, methods: List<String>): Boolean {
        val h = host.lowercase()
        if (!h.contains("helius")) return false
        return try { com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.tierFor(h, path, methods) == com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.Tier.ENRICHMENT } catch (_: Throwable) { false }
    }

    /** The day's budget is spent: only execution goes out. */
    fun spent9369(nowMs: Long = System.currentTimeMillis()): Boolean = usedToday9369(nowMs) >= DAY_BUDGET_BYTES_9369

    /** Pure: is a request to [host][path] with JSON-RPC [methods] execution (always allowed)? */
    internal fun execution9369(host: String, path: String, methods: List<String>): Boolean {
        val h = host.lowercase()
        if (h.contains("jup.ag") || h.contains("jupiter") || h.contains("jito") || h.contains("sender.helius-rpc.com")) return true
        if (h.contains("pumpportal.fun") && path.startsWith("/api/trade")) return true
        return methods.isNotEmpty() && try {
            com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.tierFor(h, path, methods) == com.lifecyclebot.engine.truth.HeliusCreditEconomy7881.Tier.EXECUTION
        } catch (_: Throwable) { false }
    }

    /** Application interceptor: once the day's budget is spent, a non-execution call is answered locally (599), never sent. */
    object Gate : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            val now = System.currentTimeMillis()
            val spent = spent9369(now)
            if (!spent && !(req.url.host.contains("helius", true) && overPace9370(now))) return chain.proceed(req)
            val body = try {
                val b = req.body
                if (b == null || b.contentLength() !in 1L..65_536L) "" else okio.Buffer().also { b.writeTo(it) }.readUtf8()
            } catch (_: Throwable) { "" }
            val methods = if (body.isEmpty()) emptyList() else HeliusCreditMeterInterceptor7881.methodsIn(body)
            if (execution9369(req.url.host, req.url.encodedPath, methods)) return chain.proceed(req)
            if (!spent && !enrichment9370(req.url.host, req.url.encodedPath, methods)) return chain.proceed(req)   // over pace: only enrichment waits
            if (spent) refused.incrementAndGet() else enrichmentRefused9370.incrementAndGet()
            return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(599).message("DATA_BUDGET_9369")
                .body("{\"error\":\"DATA_BUDGET_9369\"}".toResponseBody("application/json".toMediaType())).build()
        }
    }

    fun statusLine9369(nowMs: Long = System.currentTimeMillis()): String {
        val u = usedToday9369(nowMs); val p = pace9369(dayFraction(nowMs))
        return "dataBudget9369[today=${u / 1_000_000}MB pace=${p / 1_000_000}MB budget=${DAY_BUDGET_BYTES_9369 / 1_000_000}MB " +
            "programTape=${if (programOn9370) "ON" else "OFF"} flips=${programFlips9370.get()} perMintTape=${if (u < p * 3 / 4) "ON" else "OFF"} " +
            "spent=${u >= DAY_BUDGET_BYTES_9369} refusedHttp=${refused.get()} enrichmentWaited=${enrichmentRefused9370.get()} walletStreamHeld=${firehoseHeld.get()} " +
            "rule=owner 10 Dec: max 4 GB a day by the phone's count, spent by priority: execution always; the pump.fun program tape under pace " +
            "(back on 100 MB under it); the per-mint tape under 3/4 pace; Helius enrichment waits over pace; no wallet firehose; past the budget execution only]"
    }
}
