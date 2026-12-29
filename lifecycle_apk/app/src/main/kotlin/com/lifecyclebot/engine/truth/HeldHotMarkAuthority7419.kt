package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.BotService
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.RuntimeModeAuthority
import com.lifecyclebot.network.DexscreenerApi
import com.lifecyclebot.network.LockedVenueMarks7392
import com.lifecyclebot.network.ParallelMarkFanout7088
import com.lifecyclebot.perps.DynamicAltTokenRegistry
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** V5.0.7419 — independent HOT-mark worker for canonical held positions. */
object HeldHotMarkAuthority7419 {
    private const val LOOP_MS = 750L
    private const val HOT_FRESH_MS = 3_000L
    private const val REQUEST_DEADLINE_MS = 450L
    // V5.0.7810 — the worker runs every 750ms. A 2.5s whole-book wait let
    // stale provider calls occupy all workers across several passes; fail fast
    // and retry from the healthy locked-venue/fanout ladder next pass.
    // V5.0.9675 — match 9669's 950ms LockedVenueMarks7392 provider deadline with scheduling/TLS headroom
    // (still inside HOT_FRESH_MS=3s and ProfitFloorBook9499 freshness=5s) to cut premature whole-book timeouts.
    private const val BATCH_FANOUT_DEADLINE_MS_7510 = 2_000L
    private val running = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.lifecyclebot.engine.AllocOwner9462.of("HeldHotMarkAuthority7419"))
    private var job: Job? = null
    private val dex by lazy { DexscreenerApi() }
    // V5.0.7606 — never queue held-position provider work behind timed-out calls.
    // A fixed two-thread pool allowed one slow locked-venue + fanout pass to occupy
    // both workers even after Future.cancel(true), leaving every later refresh
    // queued behind blocked network I/O. Use a bounded, zero-queue executor:
    // new work either starts immediately on an available worker or is rejected
    // and retried on the next 750ms pass. This preserves forward progress.
    private val providerPool = java.util.concurrent.ThreadPoolExecutor(
        0,
        6,
        15L,
        TimeUnit.SECONDS,
        java.util.concurrent.SynchronousQueue<Runnable>(),
        { r -> Thread(r, "held-hot-mark-7419").apply { isDaemon = true } },
        java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
    )
    private val requests = AtomicLong(0L)
    private val advanced = AtomicLong(0L)
    private val unchanged = AtomicLong(0L)
    private val timeouts = AtomicLong(0L)
    private val fallbacks = AtomicLong(0L)
    private val waitedOnEnrichment = AtomicLong(0L)
    private val waitedOnUi = AtomicLong(0L)
    private val waitedOnKeyless = AtomicLong(0L)

    data class Summary(val requests: Long, val advanced: Long, val unchanged: Long, val timeouts: Long, val fallbacks: Long, val waitedOnEnrichment: Long, val waitedOnUi: Long, val waitedOnKeyless: Long)

    fun start() {
        if (!running.compareAndSet(false, true)) return
        job = scope.launch {
            while (isActive && running.get()) {
                try { refreshPass() } catch (_: Throwable) {}
                delay(LOOP_MS)
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try { job?.cancel() } catch (_: Throwable) {}
        job = null
    }

    private fun activeOpen(): List<CanonicalPositionAuthority6441.Position> {
        val mode = try { if (RuntimeModeAuthority.isPaper()) "paper" else "live" } catch (_: Throwable) { "live" }
        // V5.0.7819 — off-chain market rows have no held-hot provider here (the
        // when() below has no branch for them); they were counted as a request
        // and an UNCHANGED every pass. Their trader marks them (Field Manual L186).
        return try {
            CanonicalPositionAuthority6441.protectiveInventory7807().filter {
                it.mode.equals(mode, true) && !CanonicalPositionAuthority6441.isTraderOwnedOffChainMarket7819(it)
            }
        } catch (_: Throwable) { emptyList() }
    }

    /**
     * V5.0.7960 — held positions this pass prices from Solana venues: Solana tokens, and
     * CRYPTO_ALT positions whose identity is a Solana SPL mint. 5.0.7958 live: CRYPTO_ALT /
     * CRYPTO_SPOT holdings on SPL mints got no EXIT_ECONOMIC mark (alt registry only), the risk
     * clock read NO_MARK on 3,998 of 7,663 ticks, and their stops fired at -37%..-43%.
     */
    private fun solanaPriced7960(p: CanonicalPositionAuthority6441.Position): Boolean =
        solanaPricedClass7960(p.assetClass, p.mint)

    /** Pure form of [solanaPriced7960]. */
    fun solanaPricedClass7960(assetClass: AssetClass, mint: String): Boolean {
        if (assetClass == AssetClass.SOLANA_TOKEN) return true
        if (assetClass != AssetClass.CRYPTO_ALT) return false
        val bare = mint.removePrefix("solana|").trim()
        return !bare.contains('|') && com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(bare)
    }

    private fun runtimeTokenAgeMs(mint: String, now: Long): Long {
        val ts = try { BotService.status.tokens[mint] } catch (_: Throwable) { null }
        val at = ts?.lastPriceUpdate ?: 0L
        return if (at in 1L..now) now - at else Long.MAX_VALUE
    }

    private fun currentCanonicalTs(mint: String): Long = try {
        CanonicalPriceMarkRegistry6522.heldRiskMark(mint)?.timestampMs ?: 0L
    } catch (_: Throwable) { 0L }

    private fun <T> bounded(block: () -> T?): Pair<T?, Boolean> {
        val f = try {
            providerPool.submit<T?> { block() }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            try { PipelineHealthCollector.labelInc("HELD_HOT_PROVIDER_POOL_SATURATED_7606") } catch (_: Throwable) {}
            return null to true
        }
        return try {
            f.get(REQUEST_DEADLINE_MS, TimeUnit.MILLISECONDS) to false
        } catch (_: TimeoutException) {
            f.cancel(true); null to true
        } catch (_: Throwable) {
            f.cancel(true); null to false
        }
    }

    private fun refreshPass() {
        val now = System.currentTimeMillis()
        // V5.0.7822 — the risk clock consumes CanonicalPriceMarkRegistry6522
        // EXIT_ECONOMIC marks. TokenState.lastPriceUpdate can be refreshed by
        // discovery/scanner observations without publishing an exit-economic
        // mark; using only runtimeTokenAge let a position look "fresh" here while
        // the risk clock logged NO_MARK thousands of times. Refresh whenever
        // EITHER surface is stale, and always when the canonical exit mark is absent.
        val held8077 = activeOpen()
        // Quotes refresh on their own quantity/freshness contract even when a
        // spot feed keeps the risk mark fresh. Scheduling is not quote success.
        for (p in held8077) if (solanaPriced7960(p)) {
            HeldExitQuote8189.take8189(p.mint, p.remainingQtyRaw, p.quantityScale, now)
        }
        execAttempt7876.keys.retainAll(held8077.map { it.mint }.toSet())
        val stale = held8077.filter { p ->
            val runtimeStale7822 = runtimeTokenAgeMs(p.mint, now) > HOT_FRESH_MS
            val canonicalTs7822 = currentCanonicalTs(p.mint)
            val canonicalStale7822 = canonicalTs7822 <= 0L || now - canonicalTs7822 !in 0L..HOT_FRESH_MS
            if (!runtimeStale7822 && canonicalStale7822) {
                try { PipelineHealthCollector.labelInc("HELD_HOT_CANONICAL_MARK_GAP_7822") } catch (_: Throwable) {}
            }
            runtimeStale7822 || canonicalStale7822
        }
        if (stale.isEmpty()) return

        // V5.0.7510 — held Solana positions are a book, not N independent
        // discovery candidates. Resolve the book once per pass.
        val solanaByBare7510 = LinkedHashMap<String, CanonicalPositionAuthority6441.Position>()
        for (p in stale) {
            if (!solanaPriced7960(p)) continue
            val bare = p.mint.removePrefix("solana|").trim()
            if (bare.isNotBlank() && !bare.contains("|")) solanaByBare7510[bare] = p
        }

        // V5.0.7546 — price the held Solana book from locked venue and the
        // corroborated general fanout CONCURRENTLY under one whole-book deadline.
        // 7510 resolved locked venue first and only then started the fanout for
        // unresolved mints, so the pass latency was roughly
        //   lockedVenueChunks + 2.5s fanout
        // and a 750ms worker routinely took several seconds. The risk clock is
        // now O(1) (§7545), so stale marks are the remaining latency source.
        //
        // Trust semantics do not change:
        //   locked venue wins when present;
        //   otherwise a corroborated fanout may publish;
        //   single-source fanout stays non-authoritative.
        // Conservative acquisition time for fresh HTTP/RPC reads; completion must
        // not make a slow response younger. Registry observations retain their own time.
        val acquiredAt8077 = System.currentTimeMillis()
        val heldBare7546 = solanaByBare7510.keys.toList()
        val lockedFuture7546 = if (heldBare7546.isNotEmpty()) {
            try { providerPool.submit<Map<String, LockedVenueMarks7392.Mark>> {
                LockedVenueMarks7392.resolve(heldBare7546, dex)
            } } catch (_: Throwable) { null }
        } else null
        val fanFuture7546 = if (heldBare7546.isNotEmpty()) {
            try { providerPool.submit<Map<String, ParallelMarkFanout7088.Mark7088>> {
                ParallelMarkFanout7088.resolve7088(heldBare7546)
            } } catch (_: Throwable) { null }
        } else null

        val passStart7546 = System.currentTimeMillis()
        fun remaining7546(): Long =
            (BATCH_FANOUT_DEADLINE_MS_7510 - (System.currentTimeMillis() - passStart7546))
                .coerceAtLeast(1L)

        var lockedTimedOut7546 = false
        var fanTimedOut7546 = false
        val locked7510 = if (lockedFuture7546 != null) {
            try {
                lockedFuture7546.get(remaining7546(), TimeUnit.MILLISECONDS) ?: emptyMap()
            } catch (_: TimeoutException) {
                lockedTimedOut7546 = true
                lockedFuture7546.cancel(true)
                emptyMap()
            } catch (_: Throwable) {
                lockedFuture7546.cancel(true)
                emptyMap()
            }
        } else emptyMap()
        val fan7510 = if (fanFuture7546 != null) {
            try {
                val waitMs = if (fanFuture7546.isDone) 0L else remaining7546()
                fanFuture7546.get(waitMs, TimeUnit.MILLISECONDS) ?: emptyMap()
            } catch (_: TimeoutException) {
                fanTimedOut7546 = true
                fanFuture7546.cancel(true)
                emptyMap()
            } catch (_: Throwable) {
                fanFuture7546.cancel(true)
                emptyMap()
            }
        } else emptyMap()

        if (lockedTimedOut7546 || fanTimedOut7546) {
            timeouts.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("HELD_HOT_BOOK_DEADLINE_TIMEOUT_7546")
                if (lockedTimedOut7546) PipelineHealthCollector.labelInc("HELD_HOT_LOCKED_VENUE_TIMEOUT_7546")
                if (fanTimedOut7546) PipelineHealthCollector.labelInc("HELD_HOT_BATCH_FANOUT_TIMEOUT_7546")
            } catch (_: Throwable) {}
        }
        try {
            PipelineHealthCollector.labelInc("HELD_HOT_BOOK_PARALLEL_PASS_7546")
        } catch (_: Throwable) {}

        try {
            PipelineHealthCollector.labelInc("HELD_HOT_BATCH_PASS_7510")
            if (locked7510.isNotEmpty()) PipelineHealthCollector.labelInc("HELD_HOT_BATCH_LOCKED_PRICED_7510")
            if (fan7510.isNotEmpty()) PipelineHealthCollector.labelInc("HELD_HOT_BATCH_FANOUT_PRICED_7510")
        } catch (_: Throwable) {}

        val quoteCandidates8077 = stale.filter { p ->
            val bare = p.mint.removePrefix("solana|").trim()
            val locked = locked7510[bare]
            val fan = fan7510[bare]
            solanaPriced7960(p) &&
                !(locked != null && locked.priceUsd.isFinite() && locked.priceUsd > 0.0) &&
                !(fan != null && fan.corroborated && fan.priceUsd.isFinite() && fan.priceUsd > 0.0) &&
                now - currentCanonicalTs(p.mint) !in 0L..EXEC_FALLBACK_STALE_MS_7876 &&
                now - (execAttempt7876[p.mint] ?: 0L) >= EXEC_DEBOUNCE_MS_7876 &&
                p.remainingQtyRaw.signum() > 0 && p.remainingQtyRaw.bitLength() <= 62
        }.sortedBy { execAttempt7876[it.mint] ?: 0L }
        val quoteAt8077 = System.currentTimeMillis()
        val estimates8253 = java.util.concurrent.ConcurrentHashMap<String, SellEstimate>()
        val quotes8077 = HeldQuoteBatch8077.resolve(quoteCandidates8077.associate { p ->
            p.positionId to {
                execAttempt7876[p.mint] = quoteAt8077
                quoteSellEstimate(p.mint, p.remainingQtyRaw, p.quantityScale)?.also { estimates8253[p.positionId] = it }?.priceUsd
            }
        }, providerPool, BATCH_FANOUT_DEADLINE_MS_7510)

        for (p in stale) {
            requests.incrementAndGet()
            try { PipelineHealthCollector.labelInc("HELD_HOT_MARK_REQUEST") } catch (_: Throwable) {}
            val beforeRuntime = try {
                BotService.status.tokens[p.mint]?.lastPriceUpdate ?: 0L   // V5.0.9727 — a concurrent map needs no monitor to read one row
            } catch (_: Throwable) { 0L }
            val beforeTs = maxOf(currentCanonicalTs(p.mint), beforeRuntime)
            var px = 0.0
            var source = ""
            var observedAt8077 = acquiredAt8077
            var timedOut = false

            when (p.assetClass) {
                AssetClass.SOLANA_TOKEN -> {
                    val bare = p.mint.removePrefix("solana|").trim()
                    val locked = locked7510[bare]
                    if (locked != null && locked.priceUsd.isFinite() && locked.priceUsd > 0.0) {
                        px = locked.priceUsd
                        source = locked.source
                        try {
                            MarkIdentityRepairAuthority7236.recordLockedVenue7392(p.mint, px, source)
                        } catch (_: Throwable) {}
                    } else {
                        val fan = fan7510[bare]
                        if (fan != null && fan.priceUsd.isFinite() && fan.priceUsd > 0.0 &&
                            !(fan.sourceCount >= 2 && !fan.corroborated)
                        ) {
                            px = fan.priceUsd
                            source = if (fan.corroborated) {
                                "HELD_HOT_FANOUT_CORROBORATED_7419"
                            } else {
                                "HELD_HOT_SINGLE_SOURCE_7419"
                            }
                        }
                    }
                }
                AssetClass.CRYPTO_ALT -> {
                    // Dynamic cross-asset marks remain exact-identity and
                    // independent of the Solana batch.
                    val dynPair = bounded { DynamicAltTokenRegistry.refreshHeldMark7251(p.mint) }
                    timedOut = timedOut || dynPair.second
                    val dyn = dynPair.first
                    if (dyn != null && dyn.freshObservation &&
                        dyn.canonicalIdentity.equals(p.mint, true) &&
                        dyn.price.isFinite() && dyn.price > 0.0
                    ) {
                        px = dyn.price
                        observedAt8077 = dyn.observedAtMs
                        source = "HELD_HOT_CRYPTO_REGISTRY_7419"
                    } else if (solanaPriced7960(p)) {
                        // V5.0.7960 — a CRYPTO_ALT position on a Solana SPL mint is priced like
                        // any held Solana token when the alt registry has no fresh observation.
                        val bare = p.mint.removePrefix("solana|").trim()
                        val locked = locked7510[bare]
                        val fan = fan7510[bare]
                        if (locked != null && locked.priceUsd.isFinite() && locked.priceUsd > 0.0) {
                            px = locked.priceUsd; source = locked.source
                        } else if (fan != null && fan.priceUsd.isFinite() && fan.priceUsd > 0.0 && fan.corroborated) {
                            px = fan.priceUsd; source = "HELD_HOT_FANOUT_CORROBORATED_7419"
                        }
                        try { PipelineHealthCollector.labelInc(if (px > 0.0) "HELD_HOT_ALT_SOLANA_PRICED_7960" else "HELD_HOT_ALT_SOLANA_UNPRICED_7960") } catch (_: Throwable) {}
                    }
                }
                else -> {}
            }

            // V5.0.7876 — a held position is never left without a mark. When no
            // locked venue or corroborated feed answered and the exit mark is
            // missing or older than [EXEC_FALLBACK_STALE_MS_7876], the mark is the
            // price a sale of THIS position would get: a Jupiter sell quote for
            // its exact remaining raw quantity, converted with its own decimals.
            // 5.0.7875: RISK_CLOCK_BLOCKED_7001_NO_MARK=1117, so stops could not
            // evaluate while the position was still held.
            // A single unverified feed is refused by the registry, so it counts as no mark here.
            if ((!(px.isFinite() && px > 0.0) || source == "HELD_HOT_SINGLE_SOURCE_7419") &&
                solanaPriced7960(p) &&
                now - currentCanonicalTs(p.mint) !in 0L..EXEC_FALLBACK_STALE_MS_7876
            ) {
                val ex = quotes8077[p.positionId]
                timedOut = timedOut || (ex?.timedOut == true)
                ex?.price?.let {
                    px = it; source = EXEC_SOURCE_7876; observedAt8077 = estimates8253[p.positionId]?.observedAtMs ?: 0L
                    fallbacks.incrementAndGet()
                }
                // V5.0.8189 — that batch quote only gets what is left of the 1.2 s book deadline and is cancelled when
                // Jupiter answers later; the held sell quote answered off the deadline (HeldExitQuote8189) serves instead.
                if (ex?.price == null) HeldExitQuote8189.take8189(p.mint, p.remainingQtyRaw, p.quantityScale, now)?.let {
                    px = it.priceUsd; source = EXEC_SOURCE_7876; observedAt8077 = it.observedAtMs
                    fallbacks.incrementAndGet()
                }
            }

            if (timedOut) {
                timeouts.incrementAndGet()
                try { PipelineHealthCollector.labelInc("HELD_HOT_MARK_TIMEOUT") } catch (_: Throwable) {}
            }

            // No provider observation means no publication. The prior canonical
            // mark keeps its original timestamp and can age into the stale path.
            if (!(px.isFinite() && px > 0.0) || observedAt8077 <= 0L ||
                observedAt8077 > System.currentTimeMillis()) {
                unchanged.incrementAndGet()
                try { PipelineHealthCollector.labelInc("HELD_HOT_MARK_UNCHANGED") } catch (_: Throwable) {}
                continue
            }

            // V5.0.7539 — preserve the proof produced by ParallelMarkFanout7088.
            // A corroborated fanout is >=2 independent feeds agreeing (or
            // authoritative curve state). 7419 previously renamed that result
            // and then discarded the proof, so the exit registry rejected it.
            // Single-source fanout stays non-authoritative.
            val verified7424 = source.startsWith("LOCKED_VENUE_") || source == EXEC_SOURCE_7876 ||
                source == "HELD_HOT_CRYPTO_REGISTRY_7419" ||
                source == "HELD_HOT_FANOUT_CORROBORATED_7419"
            val publishOk = try {
                CanonicalPriceMarkRegistry6522.publishRepairedExitEconomic7418(
                    p.mint, px, source, verifiedIdentity7424 = verified7424,
                    observedAtMs7884 = observedAt8077,
                    exitQuantityRaw = p.remainingQtyRaw.takeIf { source == EXEC_SOURCE_7876 },
                    exitPositionId = p.positionId.takeIf { source == EXEC_SOURCE_7876 }.orEmpty(),
                )
            } catch (_: Throwable) { false }
            try {
                when {
                    publishOk && source == "HELD_HOT_FANOUT_CORROBORATED_7419" ->
                        PipelineHealthCollector.labelInc("HELD_HOT_CORROBORATED_FANOUT_PUBLISHED_7539")
                    !publishOk && source == "HELD_HOT_SINGLE_SOURCE_7419" ->
                        PipelineHealthCollector.labelInc("HELD_HOT_SINGLE_SOURCE_NOT_PROMOTED_7539")
                    !publishOk && px > 0.0 ->
                        PipelineHealthCollector.labelInc("HELD_HOT_VALID_PRICE_PUBLISH_REFUSED_7539")
                }
            } catch (_: Throwable) {}

            if (publishOk) {
                try {
                    val ts = BotService.status.tokens[p.mint]
                    val publishedAt7835 = currentCanonicalTs(p.mint)
                    if (ts != null) synchronized(ts) {
                        // V5.0.8418 — a chain-fed row keeps its tick (ChainFedMarks8418); the registry mark above still published
                        if (publishedAt7835 >= ts.lastPriceUpdate && !com.lifecyclebot.engine.ChainFedMarks8418.chainFed8418(p.mint, publishedAt7835)) {
                            TokenFacts.writePrice(ts, px, source, TokenFacts.Rank.PROVIDER, publishedAt7835)  // V5.0.8552
                        }
                    }
                } catch (_: Throwable) {}
            }

            val afterRuntime = try {
                BotService.status.tokens[p.mint]?.lastPriceUpdate ?: 0L   // V5.0.9727 — a concurrent map needs no monitor to read one row
            } catch (_: Throwable) { 0L }
            val afterTs = maxOf(currentCanonicalTs(p.mint), afterRuntime)
            if (publishOk && afterTs > beforeTs) {
                advanced.incrementAndGet()
                try { PipelineHealthCollector.labelInc("HELD_HOT_MARK_ADVANCED") } catch (_: Throwable) {}
            } else {
                unchanged.incrementAndGet()
                try { PipelineHealthCollector.labelInc("HELD_HOT_MARK_UNCHANGED") } catch (_: Throwable) {}
            }
        }
    }
    private const val EXEC_FALLBACK_STALE_MS_7876 = 5_000L
    private const val EXEC_DEBOUNCE_MS_7876 = 4_000L
    internal const val EXEC_SOURCE_7876 = "HELD_HOT_EXECUTABLE_SELL_QUOTE_7876"
    private val execAttempt7876 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val quoteApi7876 by lazy { com.lifecyclebot.network.JupiterApi("", observationOnly7397 = true) }

    // 10^0..10^18 and integers up to 2^53 are exactly representable in binary64.
    // One correctly rounded division equals the decimal conversion in that range.
    // Larger raw quantities retain the decimal path to avoid rounding the numerator first.
    private val heldQuantityScales9567 = doubleArrayOf(
        1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9,
        1e10, 1e11, 1e12, 1e13, 1e14, 1e15, 1e16, 1e17, 1e18,
    )

    internal fun scaledHeldQuantity9567(rawQty: java.math.BigInteger, decimals: Int): Double =
        if (rawQty.signum() > 0 && rawQty.bitLength() <= 53 && decimals in 0..18)
            rawQty.toLong().toDouble() / heldQuantityScales9567[decimals]
        else java.math.BigDecimal(rawQty).movePointLeft(decimals).toDouble()

    /** Pure: USD per token from a sell quote of [rawQty] at [decimals] returning [outLamports]. */
    internal fun sellQuotePriceUsd7876(outLamports: Long, rawQty: java.math.BigInteger, decimals: Int, solUsd: Double): Double? {
        if (outLamports <= 0L || rawQty.signum() <= 0 || decimals !in 0..18) return null
        if (!solUsd.isFinite() || solUsd <= 20.0 || solUsd >= 5_000.0) return null
        val tokens = scaledHeldQuantity9567(rawQty, decimals)
        if (!tokens.isFinite() || tokens <= 0.0) return null
        val px = (outLamports / 1e9 * solUsd) / tokens
        return px.takeIf { it.isFinite() && it > 0.0 }
    }

    /** V5.0.7876 — blocking executable sell-quote price for [rawQty] of [mint] (callers run it off the main thread). */
    internal data class SellEstimate(val priceUsd: Double, val proceedsSol: Double,
                                     val observedAtMs: Long, val source: String, val reservePool9499: String = "")

    internal fun quoteMatchesHolding(q: com.lifecyclebot.network.SwapQuote, mint: String,
                                     rawQty: java.math.BigInteger): Boolean =
        q.inputMint == mint && q.outputMint == com.lifecyclebot.network.JupiterApi.SOL_MINT &&
            rawQty.signum() > 0 && rawQty.bitLength() <= 62 && q.inAmount == rawQty.toLong() && q.outAmount > 0L

    internal fun quoteSellPriceUsd7876(mint: String, rawQty: java.math.BigInteger, decimals: Int): Double? =
        quoteSellEstimate(mint, rawQty, decimals)?.priceUsd

    internal val priority9499 = HeldQuoteBudget9499()
    internal fun quoteSellEstimate(mint: String, rawQty: java.math.BigInteger, decimals: Int,
                                   exactLive9499: Boolean = false): SellEstimate? {
        val bare = mint.removePrefix("solana|").trim()
        if (bare.isBlank() || bare.contains('|') || rawQty.signum() <= 0 || rawQty.bitLength() > 62 || decimals !in 0..18) { miss8435(mint, "BAD_INPUT"); return null }
        val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
        val observedAt = System.currentTimeMillis()
        // V5.0.8486 — the coin's own pool / curve reserves (chain-read through Helius, batched) price the holding first.
        // 8483: Jupiter answered 148 of 1,386 held asks (429s); the reserves were read and used only after it failed. A fresh
        // reserve read is the executable price at the venue the position sells on; Jupiter is asked only when none is fresh,
        // and the read is topped up in the background so it stays fresh.
        reserveFirst8486(bare, rawQty, decimals, solUsd, observedAt, exactLive9499)?.let { return it }
        // A missing reserve never reached the old refresh-on-hit branch. Request
        // a batched refill without blocking this quote or inventing a reserve price.
        if (exactLive9499) try {
            OnChainDepth8038.requestHeld9512(bare, HELD_RESERVE_TOPUP_MS_9512)
        } catch (_: Exception) { }
        var jup8435 = "JUP_NULL"
        val q = try {
            if (exactLive9499 && quoteApi7876.observationPaused9499(observedAt)) {
                // Decide before any HTTP request. A provider rejection never
                // causes an additional priority request on this pass.
                jup8435 = "HELD_BUDGET"
                priority9499.tryOnce(observedAt) {
                    BotService.instance?.executor?.heldEstimate9499(bare, rawQty.toLong())
                }
            } else quoteApi7876.getQuote(bare, com.lifecyclebot.network.JupiterApi.SOL_MINT, rawQty.toLong(), 300)
        } catch (e: Exception) {
            jup8435 = "JUP_" + HeldQuoteBudget9499.failure(e)
            null
        }
        if (q != null && quoteMatchesHolding(q, bare, rawQty)) {
            val px = sellQuotePriceUsd7876(q.outAmount, rawQty, decimals, solUsd) ?: run { miss8435(mint, "JUP_PRICE_INVALID_SOLUSD"); return null }
            // V5.0.8475 — a quote routed through dust is not a price. 8471 Candy (SHITCOIN, 152k tokens, pool mark 2.0e-5 USD,
            // -10 %): Jupiter answered an out-amount worth 1.258e-12 USD per token; that became the executable mark, PnL read
            // -100 %, the dust test called the bag worthless, the tracker closed it DUST_UNROUTABLE, 44 emergency exits were
            // refused as a broken basis and the "stuck exit" froze every other live buy. The venue's own reserves (the curve
            // account / the pool, read on chain) price the holding; a quote under a tenth of that estimate is replaced by it,
            // and with no reserve read a quote under a twentieth of the fresh venue risk mark is refused outright.
            val reserve8475 = venueReserveSellEstimate(bare, rawQty, decimals, solUsd, heldLive9527 = exactLive9499)
            if (reserve8475 != null && dustRouteQuote8475(px, reserve8475.priceUsd, DUST_ROUTE_VS_RESERVE_8475)) {
                dustRouteReplaced8475.incrementAndGet()
                try { PipelineHealthCollector.labelInc("HELD_QUOTE_DUST_ROUTE_REPLACED_BY_RESERVE_8475") } catch (_: Throwable) {}
                return reserve8475
            }
            if (reserve8475 == null) {
                val risk8475 = try { CanonicalPriceMarkRegistry6522.heldRiskMark(bare) } catch (_: Throwable) { null }
                val riskFresh8475 = risk8475 != null && observedAt - risk8475.timestampMs in 0L..DUST_ROUTE_MARK_MAX_AGE_MS_8475 &&
                    LabelEvidence8386.independentSource8418(risk8475.source)
                if (riskFresh8475 && dustRouteQuote8475(px, risk8475!!.priceUsd.value.toDouble(), DUST_ROUTE_VS_MARK_8475)) {
                    dustRouteRefused8475.incrementAndGet()
                    miss8435(mint, "JUP_DUST_ROUTE")
                    return null
                }
            }
            return SellEstimate(px, java.math.BigDecimal.valueOf(q.outAmount).movePointLeft(9).toDouble(),
                observedAt, "JUPITER_HELD_SELL_QUOTE_8189")
        }
        if (q != null) jup8435 = "JUP_QTY_MISMATCH"
        return venueReserveSellEstimate(bare, rawQty, decimals, solUsd, heldLive9527 = exactLive9499) ?: run { miss8435(mint, "${jup8435}_NO_FRESH_RESERVE"); null }
    }

    /** Reserve-first leg of [quoteSellEstimate]: a fresh pool / curve read (no miss counted — Jupiter is still to be asked). */
    private fun reserveFirst8486(mint: String, rawQty: java.math.BigInteger, decimals: Int, solUsd: Double, nowMs: Long,
                                 heldLive9512: Boolean = false): SellEstimate? {
        val est = venueReserveSellEstimate(mint, rawQty, decimals, solUsd, nowMs, countMiss = false,
            heldLive9527 = heldLive9512) ?: return null
        reserveFirst8486.incrementAndGet()
        try { PipelineHealthCollector.labelInc("HELD_MARK_RESERVE_FIRST_8486") } catch (_: Throwable) {}
        // V5.0.9512 — the exact live holding keeps a read in flight from 1.5 s old, ahead of analytics reads, so its exit
        // marks are seconds apart, not 12 s (9510 trust / BCAT). Other callers keep the 8 s top-up.
        if (heldLive9512 && topUpDue9512(nowMs, est.observedAtMs)) {
            heldTopUps9512.incrementAndGet()
            try { OnChainDepth8038.requestHeld9512(mint, HELD_RESERVE_TOPUP_MS_9512) } catch (_: Throwable) {}
        } else if (nowMs - est.observedAtMs > RESERVE_TOPUP_MS_8486) {
            try { com.lifecyclebot.engine.BotService.status.tokens[mint]?.let { OnChainDepth8038.request8038(it, RESERVE_TOPUP_MS_8486) } } catch (_: Throwable) {}
        }
        // A reserve 5–20 s old still has diagnostic value but cannot advance a live
        // profit floor. Allow the existing bounded route lookup, retaining this
        // reserve's original clock on fallback. Never refresh a price by re-reading it.
        if (!com.lifecyclebot.engine.HeldProtectionEvidence.reserveSufficient(heldLive9512, est.observedAtMs, nowMs)) {
            staleForFloor.incrementAndGet()
            return null
        }
        return est
    }
    private val staleForFloor = AtomicLong()
    private const val RESERVE_TOPUP_MS_8486 = 8_000L
    internal const val HELD_RESERVE_TOPUP_MS_9512 = 1_500L
    private val heldTopUps9512 = java.util.concurrent.atomic.AtomicLong(0)
    /** Pure (V5.0.9512): is a held live position's reserve read at [readAtMs] old enough to ask for the next one? */
    internal fun topUpDue9512(nowMs: Long, readAtMs: Long): Boolean = nowMs - readAtMs >= HELD_RESERVE_TOPUP_MS_9512
    private val reserveFirst8486 = java.util.concurrent.atomic.AtomicLong(0)
    fun reserveFirstLine8486(): String = "reserveFirst8486=${reserveFirst8486.get()} heldTopUps9512=${heldTopUps9512.get()} staleReserveForFloor=${staleForFloor.get()}"

    /** Pure (V5.0.8475): is a sell quote at [quotePx] a dust route against the venue's own [referencePx]? (under 1/[factor]) */
    fun dustRouteQuote8475(quotePx: Double, referencePx: Double, factor: Double): Boolean =
        quotePx.isFinite() && referencePx.isFinite() && referencePx > 0.0 && factor > 1.0 && quotePx < referencePx / factor
    internal const val DUST_ROUTE_VS_RESERVE_8475 = 10.0
    internal const val DUST_ROUTE_VS_MARK_8475 = 20.0
    internal const val DUST_ROUTE_MARK_MAX_AGE_MS_8475 = 60_000L
    private val dustRouteReplaced8475 = java.util.concurrent.atomic.AtomicLong(0)
    private val dustRouteRefused8475 = java.util.concurrent.atomic.AtomicLong(0)
    fun dustRouteLine8475(): String = "dustRoute8475[replacedByReserve=${dustRouteReplaced8475.get()} refused=${dustRouteRefused8475.get()}]"

    // V5.0.8435 — 8434: heldQuote asked=78 ok=0 noRoute=78 for the one live holding, while route read READY. "noRoute" lumped a
    // Jupiter null, a thrown call, a quantity mismatch, an unknown SOL price and a missing reserve read into one number. The
    // miss is kept per mint by cause (HeldExitQuote8189 counts them).
    private val missByMint8435 = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun miss8435(mint: String, cause: String) {
        if (missByMint8435.size > 500) missByMint8435.clear()
        missByMint8435[mint] = cause
    }

    /** The cause of [mint]'s latest failed held sell estimate (null when none is pending). */
    internal fun takeMiss8435(mint: String): String? = missByMint8435.remove(mint)

    /** Fee haircut applied to reserve-derived held marks (above PumpSwap / Raydium / curve published fees: conservative). */
    internal const val RESERVE_MARK_FEE_8198 = 0.0125
    /** A reserve read older than this is not an exit mark. */
    internal const val RESERVE_MARK_MAX_AGE_MS_8198 = 20_000L
    private val reserveMarks8198 = java.util.concurrent.atomic.AtomicLong(0)
    private val reserveMisses8198 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure: SOL out of a constant-product pool ([reserveSol], [reserveTokens]) for selling [tokens] at [fee]. */
    internal fun cpSellOutSol8198(reserveSol: Double, reserveTokens: Double, tokens: Double, fee: Double): Double? {
        if (!(reserveSol > 0.0) || !(reserveTokens > 0.0) || !(tokens > 0.0) || !(fee in 0.0..0.5)) return null
        val inEff = tokens * (1.0 - fee)
        val out = reserveSol * inEff / (reserveTokens + inEff)
        return out.takeIf { it.isFinite() && it > 0.0 }
    }

    /** An active curve cannot displace a current mark from a different known pool, or vice versa. */
    internal fun sameVenue9880(listedPool: String?, venue: String): Boolean =
        listedPool.isNullOrBlank() || listedPool == venue || (venue == "pump.curve" && listedPool.equals(venue, true))

    /** V5.0.9727 — the spot USD price of [mint] on its own venue (the newer of its active curve and its pool) and that read's time. */
    internal fun venueSpot9727(mint: String, nowMs: Long, replaceListedPool: String? = null): Pair<Double, Long>? {
        val fallback = replaceListedPool == null
        val solUsd = if (fallback) com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
            else com.lifecyclebot.engine.WalletManager.freshSolPrice8163(nowMs)
        if (!solUsd.isFinite() || solUsd <= 0.0) return null
        val pool = OnChainDepth8038.freshRead8198(mint, RESERVE_MARK_MAX_AGE_MS_8198, nowMs, extendIfUnchanged = fallback)
            ?.takeIf { sameVenue9880(replaceListedPool, it.pool) }
        val curve = CurveReserves7951.activeExitObservation(mint, nowMs, RESERVE_MARK_MAX_AGE_MS_8198, extendIfUnchanged = fallback)
            ?.takeIf { fallback || (it.observedAtMs <= nowMs && sameVenue9880(replaceListedPool, "pump.curve")) }
        val read = if (curve != null && (pool == null || curve.observedAtMs >= pool.atMs))
            curve.virtualSol / curve.virtualTokens * solUsd to curve.observedAtMs
        else if (pool != null) pool.quoteSol / pool.baseTokens * solUsd to pool.atMs else return null
        return read.takeIf { it.first.isFinite() && it.first > 0.0 }
    }

    internal fun venueReserveSellPriceUsd8198(mint: String, rawQty: java.math.BigInteger, decimals: Int, solUsd: Double,
                                              nowMs: Long = System.currentTimeMillis()): Double? =
        venueReserveSellEstimate(mint, rawQty, decimals, solUsd, nowMs)?.priceUsd

    internal fun venueReserveSellEstimate(mint: String, rawQty: java.math.BigInteger, decimals: Int, solUsd: Double,
                                          nowMs: Long = System.currentTimeMillis(), countMiss: Boolean = true,
                                          heldLive9527: Boolean = false, refreshOnMiss: Boolean = true): SellEstimate? {
        if (decimals !in 0..18 || rawQty.signum() <= 0 || !solUsd.isFinite() || solUsd <= 20.0 || solUsd >= 5_000.0) return null
        val tokens = scaledHeldQuantity9567(rawQty, decimals)
        if (!tokens.isFinite() || tokens <= 0.0) return null
        val pool = try { OnChainDepth8038.freshRead8198(mint, RESERVE_MARK_MAX_AGE_MS_8198, nowMs) } catch (_: Throwable) { null }
        // V5.0.9727 — an active curve is where the coin trades: its read prices the bag unless the pool read is the newer one
        // (was: any pool read up to 20 s old hid a curve that streams every trade).
        val curve = try { CurveReserves7951.activeExitObservation(mint, nowMs, RESERVE_MARK_MAX_AGE_MS_8198) } catch (_: Throwable) { null }
            ?.takeIf { pool == null || it.observedAtMs >= pool.atMs }
        val outSol = when {
            curve != null -> cpSellOutSol8198(curve.virtualSol, curve.virtualTokens, tokens, RESERVE_MARK_FEE_8198)
                ?.takeIf { it <= curve.realSol }
            pool != null -> cpSellOutSol8198(pool.quoteSol, pool.baseTokens, tokens, RESERVE_MARK_FEE_8198)
            else -> null
        }
        if (outSol == null) {
            if (countMiss) {
                reserveMisses8198.incrementAndGet()
                try { PipelineHealthCollector.labelInc("HELD_MARK_NO_ROUTE_NO_RESERVE_8198") } catch (_: Throwable) {}
            }
            if (!refreshOnMiss) return null
            try {
                if (heldLive9527) OnChainDepth8038.requestHeld9512(mint, HELD_RESERVE_TOPUP_MS_9512)
                else com.lifecyclebot.engine.BotService.status.tokens[mint]?.let { OnChainDepth8038.request8038(it, RESERVE_MARK_MAX_AGE_MS_8198) }
            } catch (_: Throwable) {}
            return null
        }
        val venue = if (curve != null) "CURVE" else "POOL"
        val observedAt = curve?.observedAtMs ?: pool?.atMs ?: return null
        reserveMarks8198.incrementAndGet()
        try { PipelineHealthCollector.labelInc("HELD_MARK_VENUE_RESERVE_8198_$venue") } catch (_: Throwable) {}
        val px = outSol * solUsd / tokens
        return if (px.isFinite() && px > 0.0) SellEstimate(px, outSol, observedAt, "VENUE_RESERVE_$venue", if (curve == null) pool?.pool.orEmpty() else "") else null
    }

    fun summary(): Summary = Summary(requests.get(), advanced.get(), unchanged.get(), timeouts.get(), fallbacks.get(), waitedOnEnrichment.get(), waitedOnUi.get(), waitedOnKeyless.get())
    fun statusLine(): String {
        val s = summary()
        return "req=${s.requests} advanced=${s.advanced} unchanged=${s.unchanged} timeout=${s.timeouts} fallback=${s.fallbacks} waitEnrich=${s.waitedOnEnrichment} waitUi=${s.waitedOnUi} waitKeyless=${s.waitedOnKeyless}" +
            " reserveMark8198=${reserveMarks8198.get()} noRouteNoReserve8198=${reserveMisses8198.get()}"
    }
}
