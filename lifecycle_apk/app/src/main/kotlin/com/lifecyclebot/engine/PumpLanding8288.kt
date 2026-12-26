package com.lifecyclebot.engine

import java.util.concurrent.TimeUnit

/**
 * V5.0.8288 — PUMPPORTAL BUYS THAT LAND.
 *
 * 5.0.8286 live: landing8169 BUY|PUMPPORTAL landRate 30% (expired 6, failed 3 of 14 sent) while every other route
 * landed. Two causes this build removes:
 *
 *  1. STALE BLOCKHASH. PumpPortal's trade-local builds the transaction with a blockhash from ITS RPC at build time;
 *     the bot then simulates it (costPumpBuySimRefused8151), wraps it in the Sender envelope and signs — and the
 *     expired rows (EXPIRED_PROVEN: signature unseen, blockhash invalid) died inside the 60-90 s blockhash life. The
 *     unsigned message's recent blockhash is now replaced with our own "confirmed" getLatestBlockhash right before the
 *     envelope and signature ([replaceBlockhash8288]); any read / parse failure keeps PumpPortal's bytes unchanged.
 *     Only the 32 blockhash bytes change: instructions, accounts, priority fee and slippage are PumpPortal's.
 *  2. A ROUTE THAT IS NOT LANDING KEEPS BEING ASKED FIRST. With [MIN_RESOLVED_8288] or more PumpPortal BUY rows resolved
 *     inside [WINDOW_MS_8288] and fewer than [MIN_LAND_RATE_PCT_8288]% of them CONFIRMED ([routeAway8288]), a buy skips
 *     PumpPortal and goes to the Jupiter / Raydium builders (Helius Sender first). The window slides, so once the bad
 *     rows age out PumpPortal is asked again.
 */
object PumpLanding8288 {

    const val WINDOW_MS_8288 = 120L * 60_000L   // V5.0.8337: was 20 min — a 20 min window forgot the unlanded buys before the next one
    const val MIN_RESOLVED_8288 = 3             // V5.0.8337: was 6 — three resolved PumpPortal buys are enough to judge the route
    const val MIN_LAND_RATE_PCT_8288 = 50
    /** V5.0.8337 — a blockhash read inside this window is reused (a blockhash lives 60–90 s; 2 s costs nothing). */
    const val BLOCKHASH_CACHE_MS_8337 = 2_000L

    data class Rate8288(val resolved: Int, val landed: Int) {
        val pct: Int get() = if (resolved > 0) landed * 100 / resolved else -1
    }

    /** One PumpPortal / other route row: (side, route, state, createdAtMs). */
    data class Row8288(val side: String, val route: String, val state: String, val createdAtMs: Long)

    /** Pure: PumpPortal BUY rows resolved in the window and how many landed (EXPIRED_PROVEN / FAILED_ON_CHAIN = not). */
    fun pumpBuyRate8288(rows: List<Row8288>, nowMs: Long, windowMs: Long = WINDOW_MS_8288): Rate8288 {
        val mine = rows.filter {
            it.side.equals("BUY", true) && it.route.equals("PUMPPORTAL", true) && nowMs - it.createdAtMs in 0L..windowMs
        }
        val landed = mine.count { it.state == "CONFIRMED" }
        val unlanded = mine.count { it.state == "EXPIRED_PROVEN" || it.state == "FAILED_ON_CHAIN" }
        return Rate8288(landed + unlanded, landed)
    }

    /** Pure: route this buy away from PumpPortal? */
    fun routeAway8288(r: Rate8288, minResolved: Int = MIN_RESOLVED_8288, minPct: Int = MIN_LAND_RATE_PCT_8288): Boolean =
        r.resolved >= minResolved && r.pct in 0 until minPct

    /**
     * V5.0.8412 — one route-away rule for live buys AND the shadow that models them. The 120-minute window alone forgot a
     * PumpPortal route that never lands whenever live was quiet for two hours (live starved => window empty => PumpPortal
     * asked first again), while ShadowAlign8366 priced every pump.fun shadow entry on the LIFETIME BUY|PUMPPORTAL rate and
     * booked ~half of all shadow entries UNLANDED (5.0.8412: landed=4015 unlanded=4397, PUMPPORTAL=4227): the pump.fun
     * mints the runners come from were systematically removed from Cortex learning, and live paid failed legs to relearn
     * the same thing. A window with enough resolved rows decides; with too few, the ledger's whole PumpPortal record does.
     */
    fun effectiveAway8412(window: Rate8288, lifetime: Rate8288, minResolved: Int = MIN_RESOLVED_8288, minPct: Int = MIN_LAND_RATE_PCT_8288): Boolean =
        if (window.resolved >= minResolved) routeAway8288(window, minResolved, minPct) else routeAway8288(lifetime, minResolved, minPct)

    /** The live/shadow route-away verdict now (window first, the ledger's lifetime PumpPortal record when the window is thin). */
    fun awayNow8412(nowMs: Long = System.currentTimeMillis()): Rate8288? = try {
        val window = pumpBuyRate8288(com.lifecyclebot.network.SignedTxLedger8085.rows8288(nowMs - WINDOW_MS_8288), nowMs)
        val lifetime = pumpBuyRate8288(com.lifecyclebot.network.SignedTxLedger8085.rows8288(0L), nowMs, Long.MAX_VALUE)
        if (!effectiveAway8412(window, lifetime)) null
        else (if (window.resolved >= MIN_RESOLVED_8288) window else lifetime).also {
            if (window.resolved < MIN_RESOLVED_8288) PipelineHealthCollector.labelInc("PUMP_BUY_ROUTED_AWAY_LIFETIME_RECORD_8412")
        }
    } catch (_: Throwable) { null }

    /** Executor.tryPumpPortalBuy: true = skip PumpPortal for this buy (the caller falls through to Jupiter / Raydium). */
    fun skipPumpPortalBuy8288(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val r = awayNow8412(nowMs) ?: return false
        try {
            PipelineHealthCollector.labelInc("PUMP_BUY_ROUTED_AWAY_LOW_LAND_RATE_8288")
            ForensicLogger.lifecycle("PUMP_BUY_ROUTED_AWAY_LOW_LAND_RATE_8288",
                "mint=${mint.take(10)} resolved=${r.resolved} landed=${r.landed} rate=${r.pct}% min=$MIN_LAND_RATE_PCT_8288% windowMin=${WINDOW_MS_8288 / 60_000L} action=jupiter_raydium_sender_first")
        } catch (_: Throwable) {}
        return true
    }

    // ── blockhash ──

    /**
     * Pure: [tx] (a serialized legacy or v0 transaction, signatures first) with its recent blockhash replaced by
     * [blockhash] (32 bytes). Null when the bytes are not a transaction this can read.
     */
    fun replaceBlockhash8288(tx: ByteArray, blockhash: ByteArray): ByteArray? {
        if (blockhash.size != 32) return null
        return try {
            var p = 0
            fun shortVec(): Int {
                var v = 0; var shift = 0
                while (true) {
                    require(p < tx.size)
                    val b = tx[p].toInt() and 0xff; p++
                    v = v or ((b and 0x7f) shl shift)
                    if ((b and 0x80) == 0) return v
                    shift += 7
                    require(shift <= 14)
                }
            }
            val nSig = shortVec()
            require(nSig in 1..8)
            p += nSig * 64
            require(p < tx.size)
            if ((tx[p].toInt() and 0x80) != 0) p += 1      // v0 prefix
            p += 3                                          // header
            val nKeys = shortVec()
            require(nKeys in 1..256)
            p += nKeys * 32
            require(p + 32 <= tx.size)
            val out = tx.copyOf()
            System.arraycopy(blockhash, 0, out, p, 32)
            out
        } catch (_: Throwable) { null }
    }

    private val pool8288 by lazy {
        java.util.concurrent.ThreadPoolExecutor(
            4, 4, 30L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.LinkedBlockingQueue<Runnable>(16),
            { r -> Thread(r, "AATE-PumpBlockhash-8288").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
    }

    /**
     * Executor.tryPumpPortalBuy: [txBase64] with our fresh "confirmed" blockhash, or [txBase64] unchanged on any miss.
     * V5.0.8308 — Executor.tryPumpPortalSell uses it too ([side] = "SELL"): a PumpPortal sell carried PumpPortal's
     * build-time blockhash and 2bNrYy's catastrophic sell expired unseen.
     */
    fun freshen8288(wallet: com.lifecyclebot.network.SolanaWallet, txBase64: String, side: String = "BUY"): String {
        return try {
            val hash = freshHash8337(wallet)  // V5.0.8337 — the 2 s cache / the read started by prefetchBlockhash8337, else a read now
            if (hash.isBlank()) { label("PUMP_${side}_BLOCKHASH_KEPT_NO_READ_8288"); return txBase64 }
            val hashBytes = io.github.novacrypto.base58.Base58.base58Decode(hash)
            val tx = java.util.Base64.getDecoder().decode(txBase64)
            val out = replaceBlockhash8288(tx, hashBytes) ?: run { label("PUMP_${side}_BLOCKHASH_KEPT_UNPARSED_8288"); return txBase64 }
            label("PUMP_${side}_BLOCKHASH_REFRESHED_8288")
            java.util.Base64.getEncoder().encodeToString(out)
        } catch (_: Throwable) { txBase64 }
    }

    private fun label(l: String) { try { PipelineHealthCollector.labelInc(l) } catch (_: Throwable) {} }

    // ── V5.0.8337 — blockhash cache (2 s) and the read that runs in parallel with the PumpPortal build ──

    // Publish a single immutable observation. Two volatile fields can combine
    // the previous value with the next timestamp during a concurrent refresh.
    private data class Observation(val hash: String, val atMs: Long)
    @Volatile private var observed = Observation("", 0L)
    @Volatile private var inflight8337: java.util.concurrent.Future<String>? = null

    /** Pure: the blockhash noted within [cacheMs] of [nowMs], or "" when there is none / it is older. */
    fun cachedBlockhash8337(nowMs: Long, cacheMs: Long = BLOCKHASH_CACHE_MS_8337): String {
        val sample = observed
        return if (sample.hash.isNotBlank() && nowMs - sample.atMs in 0L..cacheMs) sample.hash else ""
    }

    /** A blockhash just read from the chain; a blank read notes nothing. */
    fun noteBlockhash8337(hash: String, nowMs: Long) {
        if (hash.isBlank()) return
        observed = Observation(hash, nowMs)
    }

    /** Tests only. */
    fun resetBlockhashCacheForTest8337() {
        observed = Observation("", 0L)
        inflight8337 = null
    }

    private fun readBlockhash8288(wallet: com.lifecyclebot.network.SolanaWallet): String {
        val h = wallet.recentBlockhash9742()   // V5.0.9742 — several nodes beside each other; was the first node alone, 10 s and more
        noteBlockhash8337(h, System.currentTimeMillis())
        return h
    }

    private fun submitRead8337(wallet: com.lifecyclebot.network.SolanaWallet): java.util.concurrent.Future<String> =
        pool8288.submit(java.util.concurrent.Callable { readBlockhash8288(wallet) })

    /**
     * Executor.tryPumpPortalBuy: start the "confirmed" blockhash read NOW, before the PumpPortal build, so the two
     * round trips overlap; [freshen8288] then takes the cached value or waits on this read. A hash cached within
     * [BLOCKHASH_CACHE_MS_8337] needs no read. Never throws.
     */
    fun prefetchBlockhash8337(wallet: com.lifecyclebot.network.SolanaWallet) {
        try {
            if (cachedBlockhash8337(System.currentTimeMillis()).isNotBlank()) return
            val f = inflight8337
            if (f != null && !f.isDone && !f.isCancelled) return
            inflight8337 = submitRead8337(wallet)
            label("PUMP_BUY_BLOCKHASH_PREFETCHED_8337")
        } catch (_: Throwable) {}
    }

    /** The fresh blockhash for [freshen8288]: the 2 s cache, else the in-flight prefetch, else a read now; "" on a miss. */
    private fun freshHash8337(wallet: com.lifecyclebot.network.SolanaWallet): String {
        val cached = cachedBlockhash8337(System.currentTimeMillis())
        if (cached.isNotBlank()) { label("PUMP_BLOCKHASH_CACHED_8337"); return cached }
        val f = inflight8337?.takeIf { !it.isCancelled && !it.isDone } ?: try {   // V5.0.9742 — a finished read is in the cache or too old
            submitRead8337(wallet)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            return ""
        }
        // V5.0.9742 §A_BUILT_SALE_IS_NOT_LOST_FOR_A_BLOCKHASH (R231) — 26 Dec: 10 local sells built, 1 sent; the other nine waited
        // 0.8 s here for one node, were dropped and sold through Jupiter 11-31 s later. A slow read is no longer cancelled: its
        // answer is kept, and a hash read in the last [RESERVE_MS_9742] is used when the new one is not there at once.
        val reserve = waitForHash9742(System::currentTimeMillis) { limit ->
            try { f.get(limit, TimeUnit.MILLISECONDS) } catch (_: Exception) { "" }
        }
        if (f.isDone && inflight8337 === f) inflight8337 = null
        return reserve
    }

    internal fun waitForHash9742(clock: () -> Long, waitForRead: (Long) -> String): String {
        val before = clock()
        val limit = if (cachedBlockhash8337(before, RESERVE_MS_9742).isBlank()) WAIT_MS_9742 else WAIT_WITH_RESERVE_MS_9742
        val read = waitForRead(limit)
        val after = clock()
        if (after < before) return ""
        // The reader publishes before completing. Re-evaluate the current pair
        // even if the future completed after the caller's wait expired.
        val sample = observed
        val reserve = reserve9742(sample.hash, sample.atMs, after)
        if (read.isNotBlank() && read == reserve) return read
        label(if (reserve.isBlank()) "PUMP_BLOCKHASH_NONE_9742" else "PUMP_BLOCKHASH_RESERVE_USED_9742")
        return reserve
    }

    /** A blockhash is good for about 60 s; one this old still leaves the transaction some 40 s to land. */
    private const val RESERVE_MS_9742 = 20_000L
    private const val WAIT_WITH_RESERVE_MS_9742 = 300L
    private const val WAIT_MS_9742 = 1_500L
    private const val WARM_EVERY_MS_9742 = 10_000L

    /** Pure: [hash], read at [atMs], while it is young enough to sign with; else "". */
    internal fun reserve9742(hash: String, atMs: Long, nowMs: Long): String = if (nowMs - atMs in 0L..RESERVE_MS_9742) hash else ""

    /** A held live coin keeps a blockhash at hand, so its sale never waits for one: one small read every 10 s for all of them. */
    fun keepWarm9742(wallet: com.lifecyclebot.network.SolanaWallet) {
        if (System.currentTimeMillis() - observed.atMs >= WARM_EVERY_MS_9742) prefetchBlockhash8337(wallet)
    }
}
