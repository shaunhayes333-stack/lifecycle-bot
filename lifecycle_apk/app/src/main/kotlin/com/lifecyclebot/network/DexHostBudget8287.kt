package com.lifecyclebot.network

import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8287 §ONE_HOST_ONE_BUDGET — every DexScreener caller together stays well under the documented ~300 req/min.
 *
 * 5.0.8286 (uptime 425 s): featureSources8285 dexBatch a=1069 r=76 t=4754, lanes8285 dexscreener level=2 cooldowns=6,
 * ApiHealth dexscreener 4xx=106. The batch lane was not starved by DexScreener: it was starved by this app. getBestPair
 * (pairFetches=798), CandidateMarkFresh8094's own 30-mint reads (dexReads=573), the scanner feeds and the sweep
 * enrichment all shared the host with no common budget, so the host answered 429; one 429 locked the whole host in
 * ApiBackoff (>= 30 s) and the batch's lane ladder; while locked, every batch got the local synthetic 503 back, which
 * the lane read as a provider 5xx and escalated its own cooldown; and every refused batch was re-queued and counted
 * "throttled" once per mint per retry.
 *
 * One token bucket for the host ([PER_MIN_8287] a minute, [BURST_8287] burst): exit traffic (held marks) is never
 * refused (it may run the bucket into a bounded debt); held / near-decision callers may wait up to
 * [PRIORITY_WAIT_MS_8287] for a token; bulk callers (scanner, sweep, discovery best-pair) take a token only while
 * [BULK_RESERVE_8287] remain, so they can never spend the decision coins' share. A provider 429 pauses every non-exit
 * caller for its Retry-After. A refused call never reaches the wire: it is answered with the app's synthetic 599
 * (HostCircuitInterceptor.SYNTHETIC_HEADER_6969), which no health table records as a provider answer.
 */
object DexHostBudget8287 {
    const val HOST_8287 = "api.dexscreener.com"
    const val PRIO_HEADER_8287 = "X-AATE-Dex-Prio-8287"
    const val PER_MIN_8287 = 180
    /**
     * V5.0.8359 — the documented pairs limit is 300 / min. After [CLEAN_AFTER_MS_8359] of session with no provider 429
     * the bucket refills at [PER_MIN_CLEAN_8359] (still under 300 with the burst); the first 429 drops it back to
     * [PER_MIN_8287] for the rest of the session.
     */
    const val PER_MIN_CLEAN_8359 = 270
    const val CLEAN_AFTER_MS_8359 = 10L * 60_000L
    const val BURST_8287 = 12.0
    /** V5.0.8317 — 4.0 → 2.0: with launches marked near-decision at intake (IntakeFirstSight8317) bulk needs less headroom held back. */
    const val BULK_RESERVE_8287 = 2.0
    const val PRIORITY_WAIT_MS_8287 = 1_500L
    private const val DEFAULT_PAUSE_MS_8287 = 15_000L
    private const val MAX_PAUSE_MS_8287 = 120_000L

    enum class Prio8287 { EXIT, HELD, NEAR, BULK }

    /**
     * The bucket. [take8287] answers -1 (refused), 0 (go now) or the ms to sleep before going (the token is already
     * reserved). Thread-safe; [nowMs] is passed in so the arithmetic is testable.
     */
    class Bucket8287(
        private val perMin: Int = PER_MIN_8287,
        private val burst: Double = BURST_8287,
        private val reserve: Double = BULK_RESERVE_8287,
        private val cleanPerMin: Int = PER_MIN_CLEAN_8359,
        private val cleanAfterMs: Long = CLEAN_AFTER_MS_8359,
    ) {
        private var tokens = burst
        private var atMs = -1L
        private var pausedUntilMs = 0L
        private val baseRatePerMs: Double = perMin.coerceAtLeast(1) / 60_000.0
        private var ratePerMs: Double = baseRatePerMs
        private var firstMs8359 = -1L
        private var everLimited8359 = false

        /** V5.0.8359 — the refill rate now (per minute). */
        @Synchronized fun perMin8359(nowMs: Long): Int { refill(nowMs); return Math.round(ratePerMs * 60_000.0).toInt() }

        @Synchronized
        fun take8287(nowMs: Long, prio: Prio8287, maxWaitMs: Long = PRIORITY_WAIT_MS_8287): Long {
            refill(nowMs)
            if (prio == Prio8287.EXIT) {
                tokens = (tokens - 1.0).coerceAtLeast(-burst)
                return 0L
            }
            if (nowMs < pausedUntilMs) return -1L
            if (prio == Prio8287.BULK) {
                if (tokens >= 1.0 + reserve) { tokens -= 1.0; return 0L }
                return -1L
            }
            if (tokens >= 1.0) { tokens -= 1.0; return 0L }
            val wait = Math.ceil((1.0 - tokens) / ratePerMs).toLong().coerceAtLeast(1L)
            if (wait > maxWaitMs) return -1L
            tokens -= 1.0
            return wait
        }

        /** The provider answered 429: every non-exit caller rests for [retryAfterMs] (bounded) and the bucket empties. */
        @Synchronized
        fun noteLimited8287(nowMs: Long, retryAfterMs: Long) {
            refill(nowMs)
            pausedUntilMs = maxOf(pausedUntilMs, nowMs + retryAfterMs.coerceIn(1_000L, MAX_PAUSE_MS_8287))
            everLimited8359 = true          // V5.0.8359 — back to the base rate for the session
            ratePerMs = baseRatePerMs
            if (tokens > 0.0) tokens = 0.0
        }

        @Synchronized fun tokens8287(nowMs: Long): Double { refill(nowMs); return tokens }

        @Synchronized fun pausedLeftMs8287(nowMs: Long): Long = (pausedUntilMs - nowMs).coerceAtLeast(0L)

        private fun refill(nowMs: Long) {
            if (firstMs8359 < 0L) firstMs8359 = nowMs
            // V5.0.8359 — clean session long enough: the documented limit's headroom is used (never after a 429).
            ratePerMs = if (!everLimited8359 && cleanPerMin > 0 && nowMs - firstMs8359 >= cleanAfterMs)
                maxOf(baseRatePerMs, cleanPerMin / 60_000.0) else baseRatePerMs
            if (atMs < 0L) { atMs = nowMs; return }
            if (nowMs > atMs) {
                tokens = minOf(burst, tokens + (nowMs - atMs) * ratePerMs)
                atMs = nowMs
            }
        }
    }

    private val bucket = Bucket8287()
    private val taken = ConcurrentHashMap<Prio8287, AtomicLong>()
    private val refused = ConcurrentHashMap<Prio8287, AtomicLong>()
    private val waits = AtomicLong(0L)
    private val limited = AtomicLong(0L)

    /** Pure: the class of a DexScreener request from its priority header and exit scope (no header = bulk). */
    fun prioOf8287(header: String?, exit: Boolean): Prio8287 = when {
        exit -> Prio8287.EXIT
        header.equals("HELD", ignoreCase = true) -> Prio8287.HELD
        header.equals("NEAR", ignoreCase = true) -> Prio8287.NEAR
        else -> Prio8287.BULK
    }

    /** Pure: the header value for a coin's lane priority (held / near decision / hand-off read as near; bulk = none). */
    fun headerFor8287(held: Boolean, near: Boolean): String = when {
        held -> "HELD"
        near -> "NEAR"
        else -> "BULK"
    }

    /** Pure: a Retry-After header (seconds) in ms, else the default pause. */
    fun retryAfterMs8287(header: String?): Long {
        val s = header?.trim()?.toLongOrNull() ?: return DEFAULT_PAUSE_MS_8287
        return (s * 1_000L).coerceIn(1_000L, MAX_PAUSE_MS_8287)
    }

    fun take8287(nowMs: Long, prio: Prio8287): Long {
        val w = bucket.take8287(nowMs, prio)
        (if (w < 0L) refused else taken).computeIfAbsent(prio) { AtomicLong(0L) }.incrementAndGet()
        if (w > 0L) waits.incrementAndGet()
        return w
    }

    fun noteLimited8287(nowMs: Long, retryAfterMs: Long) {
        limited.incrementAndGet()
        bucket.noteLimited8287(nowMs, retryAfterMs)
    }

    // V5.0.8535 §N-01 — one held coin's EXIT-class reads (8529: 508 calls in 6 minutes for one mint) drove the bucket to -burst
    // and starved the bulk lane. An EXIT read of the SAME path inside the gap is coalesced: the previous answer is seconds old
    // and the exit spine's own-pool / curve marks (8489) do not need it; the bucket is not charged for a call never made.
    const val EXIT_PATH_MIN_GAP_MS_8535 = 2_000L
    private val exitPathAt8535 = ConcurrentHashMap<String, Long>()
    private val exitCoalesced8535 = AtomicLong(0L)

    /** False when an EXIT read of [path] landed inside [EXIT_PATH_MIN_GAP_MS_8535] (counted); the map is bounded. */
    fun exitPathAllowed8535(path: String, nowMs: Long): Boolean {
        val last = exitPathAt8535[path]
        if (last != null && nowMs - last in 0L until EXIT_PATH_MIN_GAP_MS_8535) { exitCoalesced8535.incrementAndGet(); return false }
        if (exitPathAt8535.size > 2_048) exitPathAt8535.clear()
        exitPathAt8535[path] = nowMs
        return true
    }

    fun exitCoalesced8535(): Long = exitCoalesced8535.get()

    // ── V5.0.9828 §EACH_LIST_ENDPOINT_HAS_ITS_OWN_LIMIT — owner, 28 Dec: "ensure tbe already built trading tools are actually put to
    //    use". 29 Dec 01:16 report: dexHost8287 refused bulk=1,783 of 1,873 and near=157, with provider429=0 (DexScreener never
    //    limited the app; this bucket did); 00:41: bulk refused 154,641, near 554, held 73. Every DexExtras9016 call (trending
    //    narratives, ads, profile updates) and every Dex Paid lookup is a bulk call on that one 180-a-minute bucket the pair lookups
    //    drain, so dexExtras9016 read calls=8 failed=8, its two sockets were refused at the handshake, and the learner columns
    //    dexPaid, metaHeat, dexAd and profileUpdAgeMin read 0 % of 14,443 decisions. DexScreener's reference states its limits per
    //    endpoint: the pair, token and search reads 300 a minute, and each list endpoint (token profiles, boosts, community
    //    takeovers, ads, metas, orders) 60 a minute of its own. Each list endpoint now draws on its own bucket of [LIST_PER_MIN_9828]
    //    and the pair reads keep [bucket] to themselves. A socket handshake is one long-lived connection and is never charged. ──
    const val LIST_PER_MIN_9828 = 50
    const val LIST_BURST_9828 = 10.0
    private val LIST_ROOTS_9828 = setOf("token-profiles", "token-boosts", "community-takeovers", "ads", "metas", "orders")
    private val listBuckets9828 = ConcurrentHashMap<String, Bucket8287>()

    /** Pure: the list endpoint [path] belongs to (its first segment), or null for the pair, token and search reads. */
    fun listEndpoint9828(path: String): String? =
        path.trimStart('/').substringBefore('/').lowercase().takeIf { it in LIST_ROOTS_9828 }

    /** [take8287] on [list]'s own bucket ([LIST_PER_MIN_9828] a minute, [LIST_BURST_9828] burst); refusals and takes are counted with the host's. */
    fun takeList9828(list: String, nowMs: Long, prio: Prio8287): Long {
        val b = listBuckets9828.computeIfAbsent(list) { Bucket8287(LIST_PER_MIN_9828, LIST_BURST_9828, 0.0, 0, Long.MAX_VALUE) }
        // no decision read shares a list endpoint's bucket: a bulk caller may wait its turn like a near one (bounded, never refused for headroom)
        val w = b.take8287(nowMs, if (prio == Prio8287.BULK) Prio8287.NEAR else prio)
        (if (w < 0L) refused else taken).computeIfAbsent(prio) { AtomicLong(0L) }.incrementAndGet()
        if (w > 0L) waits.incrementAndGet()
        return w
    }

    /** A provider 429 on a list endpoint rests that endpoint only. */
    fun noteListLimited9828(list: String, nowMs: Long, retryAfterMs: Long) {
        limited.incrementAndGet()
        listBuckets9828[list]?.noteLimited8287(nowMs, retryAfterMs)
    }

    /** dexHost8287[perMin=180 tokens=.. taken{..} refused{..} waits=.. provider429=.. pausedLeftMs=..] */
    fun statusLine8287(nowMs: Long = System.currentTimeMillis()): String {
        fun m(x: ConcurrentHashMap<Prio8287, AtomicLong>) =
            Prio8287.values().joinToString(",") { "${it.name.lowercase()}=${x[it]?.get() ?: 0L}" }
        return "dexHost8287[perMin=$PER_MIN_8287 effPerMin8359=${bucket.perMin8359(nowMs)} tokens=${"%.1f".format(bucket.tokens8287(nowMs))} taken{${m(taken)}} " +
            "refused{${m(refused)}} waits=${waits.get()} provider429=${limited.get()} pausedLeftMs=${bucket.pausedLeftMs8287(nowMs)} exitCoalesced8535=${exitCoalesced8535.get()}]"
    }
}

/**
 * V5.0.8287 — the shared client's DexScreener budget ([DexHostBudget8287]). Registered BEFORE HostCircuitInterceptor so a
 * local refusal never reaches it (it would otherwise read the synthetic 599 as a provider failure and lock the host).
 * The priority header is internal and is removed before the wire; the exit header is left for HostCircuitInterceptor.
 */
object DexRateInterceptor8287 : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (!req.url.host.equals(DexHostBudget8287.HOST_8287, ignoreCase = true)) return chain.proceed(req)
        val exit = req.header(ExitHttpScope7314.HEADER) != null || ExitHttpScope7314.active()
        val prio = DexHostBudget8287.prioOf8287(req.header(DexHostBudget8287.PRIO_HEADER_8287), exit)
        val wire = if (req.header(DexHostBudget8287.PRIO_HEADER_8287) != null)
            req.newBuilder().removeHeader(DexHostBudget8287.PRIO_HEADER_8287).build() else req
        // V5.0.8535 §N-01 — a repeated EXIT read of the same path inside the gap is coalesced before the bucket is charged.
        if (prio == DexHostBudget8287.Prio8287.EXIT && !DexHostBudget8287.exitPathAllowed8535(req.url.encodedPath, System.currentTimeMillis())) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DEX_EXIT_PATH_COALESCED_8535") } catch (_: Throwable) {}
            return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(599)
                .message("DEX_EXIT_PATH_COALESCED_8535")
                .header(HostCircuitInterceptor.SYNTHETIC_HEADER_6969, "1")
                .body("".toResponseBody(null))
                .build()
        }
        // V5.0.9828 — a socket handshake is never charged; a list endpoint draws on its own budget
        if (HostCircuitInterceptor.wsUpgrade8191(req)) return chain.proceed(wire)
        val list9828 = DexHostBudget8287.listEndpoint9828(req.url.encodedPath)
        val wait = if (list9828 != null) DexHostBudget8287.takeList9828(list9828, System.currentTimeMillis(), prio)
            else DexHostBudget8287.take8287(System.currentTimeMillis(), prio)
        if (wait < 0L) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DEX_HOST_BUDGET_REFUSED_8287_${prio.name}") } catch (_: Throwable) {}
            return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(599)
                .message("DEX_HOST_BUDGET_8287 prio=${prio.name}")
                .header(HostCircuitInterceptor.SYNTHETIC_HEADER_6969, "1")
                .body("".toResponseBody(null))
                .build()
        }
        if (wait > 0L) {
            try { Thread.sleep(wait) } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw java.io.InterruptedIOException("dexscreener budget wait interrupted")
            }
        }
        val resp = chain.proceed(wire)
        if (resp.code == 429) {
            val rest = DexHostBudget8287.retryAfterMs8287(resp.header("Retry-After"))
            if (list9828 != null) DexHostBudget8287.noteListLimited9828(list9828, System.currentTimeMillis(), rest)
            else DexHostBudget8287.noteLimited8287(System.currentTimeMillis(), rest)
        }
        return resp
    }
}
