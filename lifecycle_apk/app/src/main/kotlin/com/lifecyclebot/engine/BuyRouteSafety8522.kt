package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SwapQuote
import org.json.JSONArray
import org.json.JSONObject

/** The transaction's actual route is checked after building, immediately before signing. */
object BuyRouteSafety8522 {
    private const val MAX_QUOTE_AGE_MS = 30_000L

    /** The existing final-send age policy; transport retries must not replace an observation's clock. */
    internal fun quoteFresh8522(observedAtMs: Long, nowMs: Long): Boolean =
        observedAtMs > 0L && nowMs - observedAtMs in 0L..MAX_QUOTE_AGE_MS

    data class Route(
        val inputMint: String,
        val outputMint: String,
        val observedAtMs: Long,
        val pools: List<String>,
        val source: String,
        val rfq: Boolean = false,
        val invalid: String = "",
        val venues: Map<String, String> = emptyMap(),   // V5.0.9767 — pool to the venue label the quote gives it
    )

    class Refused(val reason: String, val detail: String, val status: LiquidityOwnership8522.Status) :
        IllegalStateException("$reason: $detail") {
        init { require(status != LiquidityOwnership8522.Status.PROVEN) }
    }

    /** Submitted liability belongs to reconciliation; only an unsigned missing proof may be retried. */
    internal fun unsignedPending8522(error: Throwable, submittedSignature: String?): Boolean =
        submittedSignature.isNullOrBlank() && error is Refused && error.status == LiquidityOwnership8522.Status.PENDING

    internal data class PendingRetry8522(val priorCount: Int, val exhausted: Boolean, val reason: String, val next: List<Long>)

    // PoolLock8895 can start a new read every 30 seconds. Door, signer and concurrent
    // lanes may all see the same missing proof while that read is outstanding.
    internal const val PROOF_ROUND_MS = 30_000L
    private val roundsByMint = LinkedHashMap<String, List<Long>>(16, 0.75f, true)

    @Synchronized
    internal fun recordPending(mint: String, nowMs: Long): PendingRetry8522 {
        val previous = roundsByMint[mint].orEmpty()
        // Concurrent callers can acquire this monitor out of timestamp order.
        val roundTime = maxOf(nowMs, previous.lastOrNull() ?: nowMs)
        val result = pendingRetry8522(previous, roundTime)
        roundsByMint[mint] = result.next
        if (roundsByMint.size > 2_000) roundsByMint.remove(roundsByMint.keys.first())
        return result
    }

    internal fun pendingRetry8522(previous: List<Long>, nowMs: Long): PendingRetry8522 {
        val recent = previous.filter { nowMs - it in 0L until 5 * 60_000L }
        val sameRound = recent.lastOrNull()?.let { nowMs - it < PROOF_ROUND_MS } == true
        val exhausted = recent.size >= 3 && !sameRound
        return PendingRetry8522(recent.size, exhausted,
            if (exhausted) "DEFERRED_DATA_SAFETY_PROOF_8270" else "SAFETY_PROOF_PENDING_DEFERRED_8270",
            if (exhausted || sameRound) recent else recent + nowMs)
    }

    /** V5.0.9839 (R296): Jupiter's placeholder ammKey on a Dynamic Swap step (changelog 2026-12: "not a real account"). */
    internal const val DYNAMIC_SWAP_MARKER_9836 = "DynamicSwap11111111111111111111111111111112"
    internal const val DYNAMIC_SWAP_UNREAD_9836 = "BUY_ROUTE_DYNAMIC_SWAP_UNREAD_9836"

    /**
     * V5.0.9839 (R296): the real pools of one route hop, pool -> venue label. A plain hop is its own pool. A Dynamic Swap
     * hop is its candidateSwaps (each an object with ammKey or swapInfo.ammKey, or a bare pool address); null when a
     * Dynamic Swap hop lists no readable candidate, so no buy is proven on the placeholder.
     */
    internal fun hopPools9836(hop: JSONObject, pool: String): Map<String, String>? {
        if (pool != DYNAMIC_SWAP_MARKER_9836) return mapOf(pool to hop.optString("label", ""))
        val candidates = hop.optJSONArray("candidateSwaps") ?: return null
        val out = LinkedHashMap<String, String>()
        for (i in 0 until candidates.length()) {
            val row = candidates.opt(i)
            val info = (row as? JSONObject)?.let { it.optJSONObject("swapInfo") ?: it }
            val key = when {
                info != null -> info.optString("ammKey", info.optString("poolId", ""))
                row is String -> row
                else -> ""
            }
            if (key.isBlank() || key == DYNAMIC_SWAP_MARKER_9836) return null
            out[key] = info?.optString("label", "").orEmpty()
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun targetPools(plan: JSONArray?, mint: String, nested: Boolean): Pair<List<String>, String> {
        if (plan == null || plan.length() == 0) return emptyList<String>() to "BUY_ROUTE_POOL_PROOF_PENDING_8522"
        val pools = linkedSetOf<String>()
        for (i in 0 until plan.length()) {
            val row = plan.optJSONObject(i) ?: return emptyList<String>() to "BUY_ROUTE_PLAN_INCOMPLETE_8522"
            val hop = if (nested) row.optJSONObject("swapInfo") else row
            if (hop == null) return emptyList<String>() to "BUY_ROUTE_PLAN_INCOMPLETE_8522"
            val input = hop.optString("inputMint", "")
            val output = hop.optString("outputMint", "")
            if (input.isBlank() || output.isBlank()) return emptyList<String>() to "BUY_ROUTE_PLAN_INCOMPLETE_8522"
            // A SOL/stablecoin intermediate pool cannot stand in for this token's ownership.
            if (input == mint || output == mint) {
                val pool = hop.optString(if (nested) "ammKey" else "poolId", "")
                if (pool.isBlank()) return emptyList<String>() to "BUY_ROUTE_POOL_PROOF_PENDING_8522"
                // V5.0.9839 (R296): a Jupiter Dynamic Swap step names no pool; it splits on chain across its
                // candidateSwaps, so every candidate is a pool this buy may fill from and each one needs its proof.
                val real = hopPools9836(hop, pool) ?: return emptyList<String>() to DYNAMIC_SWAP_UNREAD_9836
                pools.addAll(real.keys)
            }
        }
        return pools.toList() to if (pools.isEmpty()) "BUY_ROUTE_POOL_PROOF_PENDING_8522" else ""
    }

    fun jupiter(quote: SwapQuote?): Route {
        if (quote == null) return Route("", "", 0L, emptyList(), "JUPITER", invalid = "BUY_EXECUTION_QUOTE_MISSING_8522")
        val rawInput = quote.raw.optString("inputMint", "")
        val rawOutput = quote.raw.optString("outputMint", "")
        val identityMismatch = (rawInput.isNotBlank() && rawInput != quote.inputMint) ||
            (rawOutput.isNotBlank() && rawOutput != quote.outputMint)
        // A pure RFQ buys maker inventory, not an AMM LP. The token's fresh primary-market
        // ownership still has to pass assess() below; the maker key is not an LP address.
        // The legacy isRfqRoute flag also covered Iris/Dflow/OKX transport handling.
        // Those routers can use AMMs, so that flag is not proof of maker-only liquidity.
        val pureRfq = quote.router.equals("jupiterz", ignoreCase = true)
        val (pools, missing) = if (pureRfq) emptyList<String>() to "" else
            targetPools(quote.raw.optJSONArray("routePlan"), quote.outputMint, nested = true)
        return Route(quote.inputMint, quote.outputMint, quote.receivedAtMs8521, pools,
            "JUPITER_${quote.router}", pureRfq,
            if (identityMismatch) "BUY_ROUTE_MINT_MISMATCH_8522" else missing, RouteVenues9767.labels(quote))
    }

    fun raydium(quote: JSONObject, requestedMint: String, observedAtMs: Long): Route {
        val data = quote.optJSONObject("data")
        val (pools, missing) = targetPools(data?.optJSONArray("routePlan"), requestedMint, nested = false)
        return Route(data?.optString("inputMint", "").orEmpty(), data?.optString("outputMint", "").orEmpty(),
            observedAtMs, pools, "RAYDIUM", invalid = missing)
    }

    fun pumpCurve(mint: String, curve: String, buildStartedAtMs: Long): Route =
        Route(JupiterApi.SOL_MINT, mint, buildStartedAtMs, listOf(curve), "PUMP_CURVE",
            invalid = if (curve.isBlank()) "BUY_ROUTE_POOL_PROOF_PENDING_8522" else "")

    /** Pure policy used by every final-send wrapper and by route regressions. */
    internal fun assess(
        mint: String, report: SafetyReport, route: Route, activeCurve: Boolean,
        curveAddress: String, whitelisted: Boolean, nowMs: Long,
        exploreLp8735: Boolean = false,
    ): LiquidityOwnership8522.Result {
        fun pending(reason: String, detail: String) = LiquidityOwnership8522.Result(LiquidityOwnership8522.Status.PENDING, reason, detail)
        if (route.inputMint != JupiterApi.SOL_MINT || route.outputMint != mint)
            return pending("BUY_ROUTE_MINT_MISMATCH_8522", "input=${route.inputMint} output=${route.outputMint} expected=$mint")
        if (report.tier == SafetyTier.HARD_BLOCK || report.confirmedWalletRiskCluster8269 || report.rugcheckScore == 0)
            return LiquidityOwnership8522.Result(LiquidityOwnership8522.Status.BLOCKED, "SAFETY_HARD_BLOCK", report.summary)
        if (report.evaluatedForPaper8522 != false || report.checkedAt <= 0L || nowMs - report.checkedAt !in 0L..120_000L)
            return pending("BUY_FINAL_SAFETY_REPORT_PENDING_8522", "fresh LIVE policy required")
        if (report.mintAuthorityDisabled == false || report.freezeAuthorityDisabled == false)
            return LiquidityOwnership8522.Result(LiquidityOwnership8522.Status.BLOCKED, "BUY_FINAL_AUTHORITY_ACTIVE_8522",
                "mintRevoked=${report.mintAuthorityDisabled} freezeRevoked=${report.freezeAuthorityDisabled}")
        if (report.mintAuthorityDisabled != true || report.freezeAuthorityDisabled != true)
            return pending("BUY_FINAL_AUTHORITY_PROOF_PENDING_8522", "mint and freeze authorities must both be proven revoked")
        if (route.invalid.isNotBlank()) return pending(route.invalid, "route=${route.source}")
        if (!quoteFresh8522(route.observedAtMs, nowMs))
            return pending("BUY_ROUTE_PROOF_STALE_8522", "route=${route.source} ageMs=${nowMs - route.observedAtMs}")
        if (route.pools.isEmpty() && !route.rfq)
            return pending("BUY_ROUTE_POOL_PROOF_PENDING_8522", "route=${route.source}")
        val pools = if (route.rfq) listOf("") else route.pools
        var accepted: LiquidityOwnership8522.Result? = null
        for (pool in pools) {
            val proof = com.lifecyclebot.engine.truth.ReadyPocket9161.answerLp9178(com.lifecyclebot.engine.truth.LpStateRecord8725.answer9163(LiquidityOwnership8522.assess(report, pool, activeCurve, whitelisted,
                curveAddress, nowMs, expectedMint = mint,
                chainLock8895 = try { com.lifecyclebot.engine.truth.PoolLock8895.proof8895(mint, pool, nowMs) } catch (_: Throwable) { null }),   // V5.0.8895
                mint, nowMs), mint, nowMs, raw = false)   // V5.0.9163 — the same LP record answer the door gave (9178: and the pocket's)
            if (proof.status != LiquidityOwnership8522.Status.PROVEN) {
                // V5.0.8735 — 8734 live: the one explore buy (ExploreLive8733) passed the buy door and was refused here,
                // because this route check asked the same unread LP ownership to be PROVEN again. When the door's own
                // verdict was the explore one, an UNREAD (PENDING) pool is accepted here too; a BLOCKED pool (reported
                // unlocked, under the lock) still refuses, and an observed depth under the exit floor still blocks.
                if (!(exploreLp8735 && proof.status == LiquidityOwnership8522.Status.PENDING)) return proof
                val seen = LiquidityOwnership8522.observedPoolDepth8522(report, pool, nowMs, expectedMint = mint)
                if (seen != null && seen < 500.0) return LiquidityOwnership8522.Result(LiquidityOwnership8522.Status.BLOCKED,
                    "BUY_ROUTE_LIQUIDITY_BELOW_EXIT_FLOOR_8522", "pool=$pool liquidityUsd=$seen requiredUsd=500.0")
                accepted = LiquidityOwnership8522.Result(LiquidityOwnership8522.Status.PROVEN,
                    com.lifecyclebot.engine.truth.ExploreLive8733.LP_EXPLORE_8733, proof.detail)
                continue
            }
            if (proof.reason != "ACTIVE_CURVE_LP_NOT_APPLICABLE_8522") {
                val depth = LiquidityOwnership8522.observedPoolDepth8522(report, pool, nowMs, expectedMint = mint)
                    ?: return pending("BUY_ROUTE_LIQUIDITY_PROOF_PENDING_8522", "pool=$pool has no fresh observed depth")
                if (depth < 500.0) return LiquidityOwnership8522.Result(LiquidityOwnership8522.Status.BLOCKED,
                    "BUY_ROUTE_LIQUIDITY_BELOW_EXIT_FLOOR_8522", "pool=$pool liquidityUsd=$depth requiredUsd=500.0")
            }
            accepted = proof
        }
        return accepted ?: pending("BUY_ROUTE_POOL_PROOF_PENDING_8522", "route=${route.source}")
    }

    private fun checkedReport(ts: TokenState, route: Route, callSite: String): Pair<SafetyReport, Boolean> {
        repeat(2) {
            val before = ts.safety
            val gate = PreTradeHardGate.requireLiveBuyAllowed(ts, callSite,
                selectedPoolAddressOverride8522 = if (route.rfq) "" else route.pools.firstOrNull())
            if (!gate.allowed) throw Refused(gate.reason, gate.detail,
                if (gate.reason == "DEFER_SAFETY_PROOF") LiquidityOwnership8522.Status.PENDING else LiquidityOwnership8522.Status.BLOCKED)
            val after = ts.safety
            // The gate may legitimately add its just-read mint/freeze account proof. Any
            // other concurrent replacement (including PAPER policy) needs another full gate.
            if (before.copy(mintAuthorityDisabled = after.mintAuthorityDisabled,
                    freezeAuthorityDisabled = after.freezeAuthorityDisabled) == after)
                return after to gate.detail.contains(com.lifecyclebot.engine.truth.ExploreLive8733.LP_EXPLORE_8733)
        }
        throw Refused("BUY_FINAL_SAFETY_CHANGED_8522", "safety changed during both final evaluations; retry with current evidence",
            LiquidityOwnership8522.Status.PENDING)
    }

    /**
     * V5.0.8736 §NO_BUY_WITHOUT_A_SELL — owner, 8735: "your now letting it buy tokens that cant be sold at all".
     * Before any Jupiter buy is signed, the exact quantity it buys must be quotable back to SOL now, and that sell must
     * return at least [MIN_ROUND_TRIP_8736] of the SOL spent. No sell route, a failed quote, or a round trip that loses
     * more than half (transfer tax, hook, honeypot, no depth) refuses the buy. Never waived by any lane, cell or explore.
     */
    fun requireSellable8736(ts: TokenState, buyQuote: SwapQuote?, sellQuote: (Long) -> SwapQuote, callSite: String) {
        val why = sellableRefusal8736(buyQuote, try { buyQuote?.takeIf { it.outAmount > 0L }?.let { sellQuote(it.outAmount) } }
            catch (e: Exception) { null })
        if (why == null) { try { PipelineHealthCollector.labelInc("BUY_SELL_PROVEN_8736") } catch (_: Throwable) {}; return }
        try {
            PipelineHealthCollector.labelInc(why.first)
            ForensicLogger.lifecycle("BUY_UNSELLABLE_REFUSED_8736", "mint=${ts.mint} site=$callSite reason=${why.first} ${why.second}")
        } catch (_: Throwable) {}
        throw Refused(why.first, why.second, LiquidityOwnership8522.Status.BLOCKED)
    }

    /** Pure: why a buy of [buy] whose tokens quote back as [sell] is refused, or null when the round trip is proven. */
    fun sellableRefusal8736(buy: SwapQuote?, sell: SwapQuote?): Pair<String, String>? {
        val spent = buy?.inAmount ?: 0L
        return when {
            buy == null || spent <= 0L || buy.outAmount <= 0L -> "BUY_SELL_UNPROVEN_NO_BUY_QUOTE_8736" to "buy quote missing"
            sell == null -> "BUY_SELL_UNPROVEN_NO_SELL_ROUTE_8736" to "no sell quote for ${buy.outAmount} raw"
            sell.outAmount <= 0L -> "BUY_SELL_UNPROVEN_ZERO_OUT_8736" to "sell quote returns 0"
            sell.outAmount.toDouble() / spent.toDouble() < MIN_ROUND_TRIP_8736 ->
                "BUY_ROUND_TRIP_LOSES_TOO_MUCH_8736" to "spent=$spent sellBack=${sell.outAmount}"
            else -> null
        }
    }

    private const val MIN_ROUND_TRIP_8736 = 0.5

    fun requireAllowed(ts: TokenState, route: Route, callSite: String) {
        try { requireRoute9767(ts, route, callSite) }
        catch (e: Refused) { throw RouteVenues9767.retry(ts.mint, ts.safety, route, e, System.currentTimeMillis()) ?: e }
    }

    /*
     * V5.0.9905 §NO_METEORA_BUYS (R934) — owner, 3 Dec 2026: no Meteora-based buying or pockets, "we just get rugged".
     * Nothing in the buy path held it: 5.0.9902 bought PLAY (5UPrufCV, 31 Dec 05:14 Brisbane) through Jupiter on its own
     * Meteora DAMM v2 pool, priced off that pool (CHAIN_STATE_READ_8986_MeteoraDAMMv2), -1.6 %, and its sale failed twice on
     * quotes before it landed 12 s late. Every live buy route passes here before signing (Jupiter, Raydium, pump.fun, the local
     * DBC build), so this is the one place: a route through a Meteora venue, the local Meteora DBC build, or a coin whose own
     * price is read from a Meteora pool is refused. Pure on what the route and the coin say; a sale is never touched.
     */
    private const val METEORA_BARRED_9905 = "BUY_ROUTE_METEORA_BARRED_9905"
    // A pump.fun coin is judged by its route alone: someone else's Meteora pool of a pump.fun coin does not make the coin a
    // Meteora coin, and a buy of it that routes around that pool is a pump.fun buy (pump.fun is never sidelined).
    internal fun meteora9905(routeSource: String, venueLabels: Collection<String>, coinPriceSource: String?, coinPriceDex: String?,
                             pumpMint: Boolean): String? = when {
        routeSource.contains("METEORA", ignoreCase = true) -> "route=$routeSource"
        venueLabels.any { it.contains("meteora", ignoreCase = true) } -> "venue=${venueLabels.first { it.contains("meteora", ignoreCase = true) }}"
        pumpMint -> null
        coinPriceSource?.contains("meteora", ignoreCase = true) == true -> "price=$coinPriceSource"
        coinPriceDex?.contains("meteora", ignoreCase = true) == true -> "dex=$coinPriceDex"
        else -> null
    }

    private fun requireRoute9767(ts: TokenState, route: Route, callSite: String) {
        val pump9905 = try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) } catch (_: Throwable) { false }
        meteora9905(route.source, route.venues.values, ts.lastPriceSource, ts.lastPriceDex, pump9905)?.let { why ->
            try { PipelineHealthCollector.labelInc(METEORA_BARRED_9905) } catch (_: Throwable) {}
            throw Refused(METEORA_BARRED_9905, "mint=${ts.mint} site=$callSite $why", LiquidityOwnership8522.Status.BLOCKED)
        }
        // V5.0.9948 (R941) — owner, 31 Dec: no buy while one wallet's sale could drop the coin 75 % or more; read again at signing,
        // so a door that never passed the admission (an armed launch fire, R20) is held by it too
        (try { com.lifecyclebot.engine.truth.OneWalletDrop9948.waitFor9948(ts, System.currentTimeMillis()) } catch (_: Throwable) { null })?.let { why ->
            try { PipelineHealthCollector.labelInc(why) } catch (_: Throwable) {}
            throw Refused(why, "mint=${ts.mint} site=$callSite", LiquidityOwnership8522.Status.BLOCKED)
        }
        // Deliberately read current safety after all asynchronous quote/build/freshen work.
        // Top-ups and route fallbacks have the same live prerequisite as the first buy.
        val (report, explore8735) = checkedReport(ts, route, callSite)
        val now = System.currentTimeMillis()
        // V5.0.8881 — a pump.fun curve by its account read, else a Meteora DBC / Raydium LaunchLab curve by its own (CurveCustody8881)
        val (active, curve) = LiquidityOwnership8522.activeCurve8881(ts.mint, ts.tokenMap.migratedOrGraduated, now)
        val verdict = assess(ts.mint, report, route, active, curve, TokenSafetyChecker.isWhitelisted(ts.mint), now,
            exploreLp8735 = explore8735)
        if (verdict.status != LiquidityOwnership8522.Status.PROVEN) {
            // V5.0.8881 — a route pool the LP rule could not prove may be a Meteora DBC / Raydium LaunchLab curve: read its custody
            if (!route.rfq) route.pools.forEach { pool -> try { com.lifecyclebot.engine.truth.CurveCustody8881.request8881(ts.mint, pool, now) } catch (_: Throwable) {} }
            // V5.0.8895 — and an unread lock on a Meteora DAMM v2 / DLMM route pool is read from the pool's own accounts
            if (!route.rfq && verdict.status == LiquidityOwnership8522.Status.PENDING)
                route.pools.forEach { pool -> try { com.lifecyclebot.engine.truth.PoolLock8895.request8895(ts.mint, pool, now) } catch (_: Throwable) {} }
            if (verdict.status == LiquidityOwnership8522.Status.PENDING) {
                try { SafetyRefreshQueue.request(ts.mint) } catch (_: Throwable) {}
                try { SafetyProofPriority8310.noteDeferred8310(ts.mint, verdict.reason) } catch (_: Throwable) {}
            }
            try {
                PipelineHealthCollector.labelInc(verdict.reason)
                ForensicLogger.lifecycle("BUY_FINAL_SAFETY_REFUSED_8522",
                    "mint=${ts.mint} site=$callSite route=${route.source} reason=${verdict.reason} detail=${verdict.detail}")
            } catch (_: Throwable) {}
            throw Refused(verdict.reason, verdict.detail, verdict.status)
        }
        if (ts.safety !== report || RuntimeModeAuthority.isPaper())
            throw Refused("BUY_FINAL_SAFETY_CHANGED_8522", "report or runtime mode changed before signing",
                LiquidityOwnership8522.Status.PENDING)
        try {
            ForensicLogger.lifecycle("BUY_FINAL_SAFETY_PROVEN_8522",
                "mint=${ts.mint} site=$callSite route=${route.source} pools=${route.pools.joinToString(",")} " +
                    "reportAt=${report.checkedAt} reportAgeMs=${now - report.checkedAt} livePolicy=${report.evaluatedForPaper8522 == false} " +
                    "lp=${report.lpLockPct} topHolder=${report.topHolderPct} proof=${verdict.reason}")
        } catch (_: Throwable) {}
    }
}
