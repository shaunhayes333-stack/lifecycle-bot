package com.lifecyclebot.engine.sell

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8144 — SELL ROUTE ENDPOINT POLICY (P0-E).
 *
 * 5.0.8142: the PumpPortal trade endpoint answered 1,121 HTTP 4xx. Every one was thrown as PumpSellBadRequest,
 * logged "venue failover" and forgotten, so the NEXT attempt (and the rescue of the same attempt) sent the same mint to
 * the same endpoint again. Worse, an emergency that failed once escalates past the Jupiter quote ladder (7807 B4 /
 * 8009) straight to the "direct routes" — PumpPortal again (4xx), then Raydium (no pool for a curve token), then the
 * PumpPortal rescue (4xx): ROUTE_FAILED_NO_SIGNATURE on every attempt, forever, with Jupiter never asked.
 *
 * This object is the one memory of how each route answered each mint:
 *  - [classifyHttp8144] separates HARD endpoint failures (400/404/410/413/422 for an unsupported / migrated mint or a
 *    payload the endpoint refuses, 401/403 auth) from SOFT ones (408/425/429 rate limits, 5xx, transport).
 *  - a HARD failure blocks that (mint, route) — an auth failure blocks the route for every mint — so it is never
 *    resubmitted unchanged. The block lifts early only when confirmed venue metadata changed since the failure
 *    (e.g. the bonding curve completed: the mint migrated to PumpSwap), which is the one case the same endpoint can
 *    answer differently.
 *  - every route has a bounded attempt budget per mint and a short backoff after soft failures.
 *  - [venueFrom8144] / [routeOrder8144] turn confirmed on-chain venue metadata (curve account, complete flag, pool)
 *    into a route order; [directRouteViable8144] tells an escalated emergency whether skipping the aggregator still
 *    leaves a direct route that can answer.
 * Pure: time is always passed in; nothing here touches Android, the network or a logger.
 */
object SellRouteEndpoint8144 {

    enum class Route8144 { PUMPPORTAL, JUPITER, RAYDIUM }

    enum class Failure8144(val hard: Boolean, val global: Boolean) {
        OK(false, false),
        HARD_UNSUPPORTED_MINT(true, false),
        HARD_BAD_REQUEST(true, false),
        HARD_AUTH(true, true),
        SOFT_RATE_LIMIT(false, false),
        SOFT_SERVER(false, false),
        SOFT_TRANSPORT(false, false),
        /**
         * V5.0.8164 — the endpoint answered with a transaction, a provider accepted it, and it never landed (blockhash
         * proven expired, signature unseen). 5.0.8162 live: normie (-61%, HARD_FLOOR / CATASTROPHE) — five PumpPortal
         * sells ACCEPTED_NOT_LANDED in four minutes while every build counted as OK and reset the route budget, so
         * [directRouteViable8144] stayed true, the escalated emergency kept skipping Jupiter, and Raydium (no pool for a
         * curve token) failed behind it. Not a hard block: the route backs off on a growing clock instead.
         */
        UNLANDED(false, false),
    }

    enum class Admit8144 { ALLOWED, HARD_BLOCKED, AUTH_BLOCKED, BUDGET_EXHAUSTED, BACKOFF }

    /** Confirmed venue of a mint (on-chain curve account / pool), UNKNOWN when nothing was confirmed. */
    enum class Venue8144 { PUMP_CURVE, PUMPSWAP, RAYDIUM, AGGREGATOR_ONLY, UNKNOWN }

    private const val MAX_ATTEMPTS_PER_ROUTE_8144 = 3
    const val ATTEMPT_WINDOW_MS_8144 = 120_000L
    const val HARD_BLOCK_MS_8144 = 10L * 60_000L
    private const val AUTH_BLOCK_MS_8144 = 15L * 60_000L
    private const val SOFT_BACKOFF_BASE_MS_8144 = 2_000L
    private const val SOFT_BACKOFF_CAP_MS_8144 = 15_000L
    // V5.0.9650 — tighten unlanded sell-route retry from 10-60 s to 2-15 s (2 s, 4 s, 8 s, cap 15 s) so an active
    //    protective exit never sits idle up to a minute on a dropped send. Each retry fetches a fresh blockhash.
    private const val UNLANDED_BACKOFF_BASE_MS_8164 = 2_000L
    private const val UNLANDED_BACKOFF_CAP_MS_8164 = 15_000L

    private val UNSUPPORTED_MARKERS_8144 = listOf(
        "migrat", "complete", "graduat", "not found", "no pool", "pool not", "unsupported", "invalid mint",
        "bonding curve", "not tradable", "not tradeable", "no route", "could not find",
    )

    /** Pure: an HTTP status (and body) from a sell endpoint. */
    fun classifyHttp8144(code: Int, body: String?): Failure8144 {
        val b = body.orEmpty().lowercase()
        return when {
            code in 200..299 -> Failure8144.OK
            code == 401 || code == 403 -> Failure8144.HARD_AUTH
            code == 404 || code == 410 -> Failure8144.HARD_UNSUPPORTED_MINT
            code == 408 || code == 425 || code == 429 -> Failure8144.SOFT_RATE_LIMIT
            code in 400..499 -> if (UNSUPPORTED_MARKERS_8144.any { b.contains(it) }) Failure8144.HARD_UNSUPPORTED_MINT else Failure8144.HARD_BAD_REQUEST
            code >= 500 -> Failure8144.SOFT_SERVER
            else -> Failure8144.SOFT_TRANSPORT
        }
    }

    private val HTTP_CODE_8144 = Regex("HTTP (\\d{3})")

    /** Pure: the HTTP status inside a route exception message ("PumpPortal HTTP 400: ..."), or null. */
    fun httpCodeFrom8144(message: String?): Int? =
        HTTP_CODE_8144.find(message.orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()

    /** Pure: a route exception message. A local lockout never reached the endpoint and says nothing about it. */
    fun classifyMessage8144(message: String?): Failure8144? {
        val m = message.orEmpty()
        if (m.contains("LOCAL_LOCKOUT")) return null
        // An HTTP 200 carrying a JSON error is the endpoint refusing the request, not a success.
        if (m.contains("JSON error", ignoreCase = true)) return classifyHttp8144(400, m)
        val code = httpCodeFrom8144(m) ?: return Failure8144.SOFT_TRANSPORT
        return classifyHttp8144(code, m.substringAfter("HTTP $code", ""))
    }

    private class RouteState8144 {
        var attempts = 0
        var windowStartMs = 0L
        var hardUntilMs = 0L
        var hardCause: Failure8144? = null
        var hardVenue = ""
        var softUntilMs = 0L
        var softStreak = 0
        var unlanded = 0           // V5.0.8164 — accepted-but-never-landed sends since the last landing
        var unlandedUntilMs = 0L
    }

    private val perMint8144 = ConcurrentHashMap<String, RouteState8144>()
    private val globalBlockUntil8144 = ConcurrentHashMap<Route8144, Long>()

    private fun key(mint: String, route: Route8144) = "$mint|${route.name}"

    /** Non-consuming: would [route] be admitted for [mint] now. [venueKey] is the confirmed venue (see [admit8144]). */
    @Synchronized
    fun peek8144(mint: String, route: Route8144, nowMs: Long, venueKey: String = ""): Admit8144 {
        if ((globalBlockUntil8144[route] ?: 0L) > nowMs) return Admit8144.AUTH_BLOCKED
        val s = perMint8144[key(mint, route)] ?: return Admit8144.ALLOWED
        if (s.hardUntilMs > nowMs) {
            val venueChanged = venueKey.isNotBlank() && s.hardVenue.isNotBlank() && venueKey != s.hardVenue
            if (!venueChanged) return Admit8144.HARD_BLOCKED
        }
        if (s.softUntilMs > nowMs) return Admit8144.BACKOFF
        if (s.unlandedUntilMs > nowMs) return Admit8144.BACKOFF   // V5.0.8164 — its last send never landed
        val windowLive = nowMs - s.windowStartMs <= ATTEMPT_WINDOW_MS_8144
        if (windowLive && s.attempts >= MAX_ATTEMPTS_PER_ROUTE_8144) return Admit8144.BUDGET_EXHAUSTED
        return Admit8144.ALLOWED
    }

    /**
     * Consuming: admit one attempt of [route] for [mint]. A hard block recorded under a different confirmed venue
     * ([venueKey], e.g. "PUMP_CURVE" then "PUMPSWAP") is lifted: the venue changed, so the endpoint may answer.
     */
    @Synchronized
    fun admit8144(mint: String, route: Route8144, nowMs: Long, venueKey: String = ""): Admit8144 {
        val verdict = peek8144(mint, route, nowMs, venueKey)
        if (verdict != Admit8144.ALLOWED) return verdict
        val s = perMint8144.getOrPut(key(mint, route)) { RouteState8144() }
        if (s.hardUntilMs > nowMs) { s.hardUntilMs = 0L; s.hardCause = null; s.hardVenue = "" }   // venue changed
        if (nowMs - s.windowStartMs > ATTEMPT_WINDOW_MS_8144) { s.windowStartMs = nowMs; s.attempts = 0 }
        s.attempts += 1
        trim8144(nowMs)
        return Admit8144.ALLOWED
    }

    /** Record how [route] answered [mint]. */
    @Synchronized
    fun record8144(mint: String, route: Route8144, failure: Failure8144, nowMs: Long, venueKey: String = "") {
        val s = perMint8144.getOrPut(key(mint, route)) { RouteState8144() }
        when {
            // V5.0.8164 — an answer (a built transaction) is not a landing: it clears the endpoint's soft/hard state but
            // never the attempt budget or the unlanded backoff. Only [landed8164] (chain-confirmed) resets those.
            failure == Failure8144.OK -> {
                s.softStreak = 0; s.softUntilMs = 0L; s.hardUntilMs = 0L; s.hardCause = null; s.hardVenue = ""
            }
            failure == Failure8144.UNLANDED -> {
                s.unlanded += 1
                s.unlandedUntilMs = nowMs + unlandedBackoffMs8164(s.unlanded)
            }
            failure.hard -> {
                s.hardUntilMs = nowMs + HARD_BLOCK_MS_8144
                s.hardCause = failure
                s.hardVenue = venueKey
                if (failure.global) globalBlockUntil8144[route] = nowMs + AUTH_BLOCK_MS_8144
            }
            else -> {
                s.softStreak += 1
                s.softUntilMs = nowMs + softBackoffMs8144(s.softStreak)
            }
        }
    }

    /** V5.0.8164 — a chain-confirmed landing on [route] for [mint]: the route is proven, every budget resets. */
    @Synchronized
    fun landed8164(mint: String, route: Route8144) {
        val s = perMint8144[key(mint, route)] ?: return
        s.softStreak = 0; s.softUntilMs = 0L; s.hardUntilMs = 0L; s.hardCause = null; s.hardVenue = ""; s.attempts = 0
        s.unlanded = 0; s.unlandedUntilMs = 0L
    }

    /** V5.0.8164 — accepted-but-never-landed sends of [route] for [mint] since its last landing. */
    @Synchronized
    fun unlanded8164(mint: String, route: Route8144): Int = perMint8144[key(mint, route)]?.unlanded ?: 0

    /** Pure: 10 s, 20 s, 40 s, then a 60 s cap after consecutive unlanded sends (V5.0.9627). */
    fun unlandedBackoffMs8164(streak: Int): Long =
        (UNLANDED_BACKOFF_BASE_MS_8164 shl (streak - 1).coerceIn(0, 4)).coerceAtMost(UNLANDED_BACKOFF_CAP_MS_8164)

    /** Pure: 2 s, 4 s, 8 s, then 15 s cap after consecutive soft failures. */
    fun softBackoffMs8144(streak: Int): Long =
        (SOFT_BACKOFF_BASE_MS_8144 shl (streak - 1).coerceIn(0, 4)).coerceAtMost(SOFT_BACKOFF_CAP_MS_8144)

    /** The hard cause blocking (mint, route), or null. */
    @Synchronized
    fun hardCause8144(mint: String, route: Route8144, nowMs: Long): Failure8144? {
        if ((globalBlockUntil8144[route] ?: 0L) > nowMs) return Failure8144.HARD_AUTH
        val s = perMint8144[key(mint, route)] ?: return null
        return if (s.hardUntilMs > nowMs) s.hardCause else null
    }

    /** Pure: the venue confirmed by on-chain metadata. A complete curve has migrated (PumpSwap, or a Raydium pool). */
    fun venueFrom8144(curveAccountExists: Boolean?, curveComplete: Boolean?, raydiumPool: Boolean?, pumpSwapPool: Boolean?): Venue8144 = when {
        curveAccountExists == true && curveComplete == false -> Venue8144.PUMP_CURVE
        curveAccountExists == true && curveComplete == true ->
            if (raydiumPool == true && pumpSwapPool != true) Venue8144.RAYDIUM else Venue8144.PUMPSWAP
        pumpSwapPool == true -> Venue8144.PUMPSWAP
        raydiumPool == true -> Venue8144.RAYDIUM
        curveAccountExists == false -> Venue8144.AGGREGATOR_ONLY
        else -> Venue8144.UNKNOWN
    }

    /** Pure (V5.0.8693): PumpPortal (0.5 % per trade) may trade a pump.fun coin only while it is still on its bonding curve. */
    fun pumpPortalVenue8693(pumpCoin: Boolean, graduated: Boolean): Boolean = pumpCoin && !graduated

    /**
     * Pure: route order for a confirmed venue. V5.0.8693 — owner: PumpPortal only for a pump.fun coin on its curve; every
     * other venue (a graduated PumpSwap pool, an unconfirmed venue) sells through Jupiter + Helius Sender first, which
     * charges no trade fee, and keeps PumpPortal only as the last rescue. (Was: PUMPSWAP and UNKNOWN PumpPortal-first.)
     */
    fun routeOrder8144(venue: Venue8144, localPump9118: Boolean = false): List<Route8144> = when (venue) {
        Venue8144.PUMP_CURVE -> listOf(Route8144.PUMPPORTAL, Route8144.JUPITER, Route8144.RAYDIUM)
        // V5.0.9118 — a pump pool sell is built locally (PumpRoute9118 multi_hop_swap, no PumpPortal call or fee) while that build is on
        Venue8144.PUMPSWAP -> if (localPump9118) listOf(Route8144.PUMPPORTAL, Route8144.JUPITER, Route8144.RAYDIUM)
            else listOf(Route8144.JUPITER, Route8144.RAYDIUM, Route8144.PUMPPORTAL)
        Venue8144.UNKNOWN -> listOf(Route8144.JUPITER, Route8144.RAYDIUM, Route8144.PUMPPORTAL)
        Venue8144.RAYDIUM -> listOf(Route8144.RAYDIUM, Route8144.JUPITER, Route8144.PUMPPORTAL)
        Venue8144.AGGREGATOR_ONLY -> listOf(Route8144.JUPITER, Route8144.RAYDIUM, Route8144.PUMPPORTAL)
    }

    // ── V5.0.8529 §ROUTES_THAT_LAND_GO_FIRST ──
    // 8527 live: RAYDIUM sent 3 landed 0, PUMPPORTAL sent 3 landed 1 (all EXPIRED_BLOCKHASH) while JUPITER landed 39/43; a
    // Raydium-venue stop (22r9JG) went Raydium first: broadcast 25.8 s, finality 48 s, -16 % against a -11 % line. The venue
    // order stands until a route's own signed sells measure it failing: [DEMOTE_MIN_DONE_8529]+ resolved sells in the last
    // [DEMOTE_WINDOW_MS_8529] landing under [DEMOTE_MAX_RATE_8529] puts it behind the routes that land. Nothing is removed.
    internal const val DEMOTE_MIN_DONE_8529 = 3
    internal const val DEMOTE_MAX_RATE_8529 = 0.5
    // V5.0.9730 §A_ROUTE_IS_JUDGED_ON_ITS_LAST_SELLS — was the last 30 min, and the bot sells a few times an hour, so three resolved
    // sells of one route were almost never in it: 22-25 Dec reports kept PUMPPORTAL first at 2/5, 2/5, 2/8, 0/8 and 1/8 landed (every
    // miss EXPIRED_BLOCKHASH, about 24 s of a stop each: 71yxWDMn fell from -18 % to -29 %) while JUPITER landed 91-100 % and "routesDemoted8529=-" on
    // every one. A route now answers for its newest [DEMOTE_NEWEST_9730] resolved sells of the last day; it is only placed
    // behind the routes that land, and is measured afresh once those sells are a day old.
    internal const val DEMOTE_WINDOW_MS_8529 = 24L * 3_600_000L
    internal const val DEMOTE_NEWEST_9730 = 8
    private const val DEMOTE_CACHE_MS_8529 = 5_000L

    /** Pure (V5.0.9730): the chain itself refused this build. A simulator that did not answer (its own error) refuses nothing. */
    // A node behind the one that gave us the blockhash does not know it yet: not a refusal. A build over the wire limit can never land.
    fun buildRefused9730(simErr: String?): Boolean = simErr != null && !simErr.contains("blockhash", true) &&
        (com.lifecyclebot.engine.CostTrim8151.simDefiniteReject8151(simErr) || (simErr.startsWith("RPC error:") && simErr.contains("too large", true)))

    /** Pure (V5.0.9730): [newestFirst] = each resolved sell's (route, landed); a route answers for its newest [DEMOTE_NEWEST_9730]. */
    fun tally9730(newestFirst: List<Pair<Route8144, Boolean>>): Map<Route8144, Pair<Int, Int>> =
        newestFirst.groupBy({ it.first }, { it.second }).mapValues { (_, v) -> v.take(DEMOTE_NEWEST_9730).let { n -> n.count { it } to n.size } }

    /** Pure: the routes whose resolved sells (route -> landed, resolved) land under the demotion rate. */
    fun demoted8529(landedResolved: Map<Route8144, Pair<Int, Int>>): Set<Route8144> =
        landedResolved.filter { (_, v) -> v.second >= DEMOTE_MIN_DONE_8529 && v.first.toDouble() / v.second < DEMOTE_MAX_RATE_8529 }.keys

    /** Pure: [order] with [demoted] routes moved behind the rest (stable); unchanged when every route is demoted. */
    fun reorder8529(order: List<Route8144>, demoted: Set<Route8144>): List<Route8144> =
        if (demoted.isEmpty() || order.all { it in demoted }) order else order.filter { it !in demoted } + order.filter { it in demoted }

    /** Pure: a ledger route name to its endpoint route (JUPITER_ULTRA is Jupiter), else null. */
    fun routeOf8529(name: String): Route8144? {
        val n = name.uppercase()
        return when {
            n.startsWith("JUPITER") -> Route8144.JUPITER
            n.startsWith("PUMPPORTAL") || n.startsWith("PUMP_PORTAL") -> Route8144.PUMPPORTAL
            n.startsWith("RAYDIUM") -> Route8144.RAYDIUM
            else -> null
        }
    }

    @Volatile private var demotedAt8529 = 0L
    @Volatile private var demotedCache8529: Set<Route8144> = emptySet()

    /** The routes currently demoted by their own landing record (its newest signed SELLs of the last day); cached 5 s. */
    fun liveDemoted8529(nowMs: Long = System.currentTimeMillis()): Set<Route8144> {
        if (nowMs - demotedAt8529 in 0L until DEMOTE_CACHE_MS_8529) return demotedCache8529
        val resolved = ArrayList<Pair<Route8144, Boolean>>()
        try {
            for (e in com.lifecyclebot.network.SignedTxLedger8085.allRows8144().sortedByDescending { it.createdAtMs }) {
                if (!e.side.equals("SELL", true) || nowMs - e.createdAtMs !in 0L..DEMOTE_WINDOW_MS_8529 || e.unresolved) continue
                val r = routeOf8529(e.route) ?: continue
                val c = com.lifecyclebot.engine.SellLanding8368.classify8368(e.state.name, e.detail, e.submittedAtMs8087 > 0L)
                if (c == com.lifecyclebot.engine.SellLanding8368.Reason8368.NOT_SENT || c == com.lifecyclebot.engine.SellLanding8368.Reason8368.PENDING) continue
                resolved.add(r to (c == com.lifecyclebot.engine.SellLanding8368.Reason8368.LANDED))
            }
        } catch (_: Throwable) {}
        val out = demoted8529(tally9730(resolved))
        demotedCache8529 = out; demotedAt8529 = nowMs
        return out
    }

    /** [routeOrder8144] for [venue] with today's measured non-landing routes behind the ones that land. */
    // V5.0.9127 — the local pump sell goes first on a PumpSwap venue only for a PUMP coin: anyone can open a PumpSwap pool for
    //    any token, and for a non-pump coin the local route cannot be built, so 9118 sent those sells to PumpPortal's own
    //    build (its 0.5 % fee, one more HTTP round trip) ahead of Jupiter, where they sold before.
    private fun liveOrder8529(venue: Venue8144, nowMs: Long = System.currentTimeMillis(), mint: String = ""): List<Route8144> =
        reorder8529(routeOrder8144(venue, localPump9118 = try { com.lifecyclebot.network.PumpLocalProof9117.enabled9117() &&
            com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) } catch (_: Throwable) { false }), liveDemoted8529(nowMs))

    /** The first route of [venue]'s order that is admissible now and not in [exclude], or null. */
    fun nextRoute8144(mint: String, venue: Venue8144, nowMs: Long, exclude: Set<Route8144> = emptySet()): Route8144? =
        liveOrder8529(venue, nowMs, mint).firstOrNull { it !in exclude && peek8144(mint, it, nowMs, venue.name) == Admit8144.ALLOWED }

    /**
     * May the FIRST attempt go to PumpPortal: it is admissible and the confirmed venue does not put the aggregator
     * ahead of it (a mint with no pump curve sells through Jupiter first; PumpPortal stays available as the rescue).
     */
    fun pumpPortalFirst8144(mint: String, venue: Venue8144, nowMs: Long): Boolean =
        liveOrder8529(venue, nowMs, mint).first() == Route8144.PUMPPORTAL &&
            peek8144(mint, Route8144.PUMPPORTAL, nowMs, venue.name) == Admit8144.ALLOWED

    /**
     * Pure decision for an escalated / direct-first emergency: skipping the aggregator quote ladder is only safe while
     * a direct route can still answer — PumpPortal admissible on a venue it serves, or a confirmed Raydium pool.
     */
    fun directRouteViable8144(mint: String, venue: Venue8144, nowMs: Long): Boolean {
        if (venue == Venue8144.AGGREGATOR_ONLY) return false
        // V5.0.8529 — a direct route that is not landing today is not a reason to skip the aggregator ladder.
        val direct = if (venue == Venue8144.RAYDIUM) Route8144.RAYDIUM else Route8144.PUMPPORTAL
        if (direct in liveDemoted8529(nowMs)) return false
        return peek8144(mint, direct, nowMs, venue.name) == Admit8144.ALLOWED
    }

    private fun trim8144(nowMs: Long) {
        if (perMint8144.size <= 4_000) return
        perMint8144.entries.removeIf { nowMs - maxOf(it.value.windowStartMs, it.value.hardUntilMs, it.value.softUntilMs, it.value.unlandedUntilMs) > HARD_BLOCK_MS_8144 }
    }

    fun statusLine8144(nowMs: Long = System.currentTimeMillis()): String {
        val hard = perMint8144.values.count { it.hardUntilMs > nowMs }
        val soft = perMint8144.values.count { it.softUntilMs > nowMs }
        val unlanded = perMint8144.values.count { it.unlandedUntilMs > nowMs }
        val global = globalBlockUntil8144.entries.filter { it.value > nowMs }.joinToString(",") { it.key.name }.ifBlank { "-" }
        return "routes=${perMint8144.size} hardBlocked=$hard softBackoff=$soft unlandedBackoff=$unlanded authBlocked=$global"
    }

    internal fun resetForTest8144() { perMint8144.clear(); globalBlockUntil8144.clear() }
}
