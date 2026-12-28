package com.lifecyclebot.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * V5.0.8009 — priority fees follow the network.
 *
 * Every Jupiter swap was built at a fixed 25,000 micro-lamports per compute unit and every
 * PumpPortal trade at a fixed 0.0002 SOL, so in a hot minute (a launch everyone is buying,
 * a rug everyone is selling) the bot's transactions sat behind the crowd's. This reads
 * Helius `getPriorityFeeEstimate` (level High, for the pump.fun and Jupiter programs) in the
 * background every [TTL_MS] and never on the send path: callers get the last reading, the
 * fixed floors when there is none. Readings are clamped so a bad estimate cannot spend more
 * than a few thousandths of a SOL per transaction.
 */
object PriorityFee8009 {
    private const val TTL_MS = 10_000L
    const val FLOOR_MICRO_LAMPORTS = 25_000L
    const val CAP_MICRO_LAMPORTS = 2_000_000L
    /** Compute units a PumpPortal trade is costed at when its SOL priority fee is derived. */
    private const val PUMP_CU = 200_000L
    const val PUMP_CAP_SOL = 0.002
    private val PROGRAMS = listOf(
        "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P",   // pump.fun bonding curve
        "pAMMBay6oceH9fJKBRHGP5D4bD4sWpmSwMn52FMfXEA",   // PumpSwap AMM
        "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4",   // Jupiter v6
    )

    @Volatile private var microLamports: Long = 0L
    // V5.0.8151 — the market's MEDIUM level from the same reading (includeAllPriorityFeeLevels): ordinary trades pay it.
    @Volatile private var mediumMicro8151: Long = 0L
    @Volatile private var readAtMs: Long = 0L
    private val refreshing = AtomicBoolean(false)
    private val http by lazy { SharedHttpClient.builder().callTimeout(4, TimeUnit.SECONDS).build() }

    /** Pure: an estimate clamped to [FLOOR, CAP]; non-finite or non-positive reads give the floor. */
    fun clampMicro8009(raw: Double): Long =
        if (!raw.isFinite() || raw <= 0.0) FLOOR_MICRO_LAMPORTS else raw.toLong().coerceIn(FLOOR_MICRO_LAMPORTS, CAP_MICRO_LAMPORTS)

    /** Pure: the PumpPortal SOL priority fee that pays [micro] per CU over [PUMP_CU] units, capped. */
    fun pumpSolFor8009(micro: Long): Double = (micro.toDouble() * PUMP_CU / 1e15).coerceIn(0.0, PUMP_CAP_SOL)

    /** The current CU price for a Jupiter swap (never below the caller's own). */
    fun jupiterMicroLamports(callerMicro: Long): Long {
        refreshIfStale()
        return maxOf(callerMicro, microLamports.takeIf { it > 0L } ?: 0L)
    }

    /** The current PumpPortal priority fee in SOL (never below the caller's own). */
    fun pumpPortalSol(callerSol: Double): Double {
        refreshIfStale()
        val m = microLamports
        return if (m <= 0L) callerSol else maxOf(callerSol, pumpSolFor8009(m))
    }

    /**
     * V5.0.8151 — an ORDINARY (discretionary entry / non-urgent slice) Jupiter swap's CU price: the medium reading,
     * capped against [tradeLamports] and never above the high reading (CostTrim8151.ordinaryMicroLamports8151).
     */
    fun ordinaryJupiterMicroLamports8151(tradeLamports: Long): Long {
        refreshIfStale()
        val capped = com.lifecyclebot.engine.CostTrim8151.ordinaryMicroLamports8151(mediumMicro8151, microLamports, tradeLamports, FLOOR_MICRO_LAMPORTS)
        // V5.0.8169 — the size cap may never price an ordinary swap below the market's medium level (it then drops).
        return com.lifecyclebot.engine.CostLanding8169.atLeastMediumMicro8169(capped, mediumMicro8151, microLamports)
    }

    /** V5.0.8151 — an ORDINARY PumpPortal priority fee (SOL) for a trade of [tradeSol] (0 = unknown). */
    fun ordinaryPumpPortalSol8151(callerSol: Double, tradeSol: Double): Double {
        val legacy = pumpPortalSol(callerSol)
        val m = mediumMicro8151
        // V5.0.8169 — the medium CU price at the CU limit PumpPortal actually sets (LandingMeter8169, never below 200k),
        // and the 8151 size cap may never take the fee below it (5.0.8168 NEYMAR: ordinary buy expired unseen).
        val mediumSol = if (m > 0L) com.lifecyclebot.engine.CostLanding8169.pumpSolFor8169(m, com.lifecyclebot.engine.LandingMeter8169.pumpCuLimit8169(), PUMP_CAP_SOL) else 0.0
        val capped = com.lifecyclebot.engine.CostTrim8151.ordinaryPumpSol8151(mediumSol, legacy, tradeSol)
        return com.lifecyclebot.engine.CostLanding8169.atLeastMediumSol8169(capped, mediumSol, legacy)
    }

    // ── V5.0.9839 §A_SELL_PAYS_FOR_ITS_OWN_COINS_CROWD (R297; first id R296_SELL_FEE_FROM_THE_COINS_OWN_ACCOUNTS_9839, kept) — owner, 29 Dec 02:44: "fix everything you find along the way";
    // goal list item 9 (sell speed). Solana prices block space per writable account: a sell competes with the traders of its own
    // curve or pool, not with the whole pump.fun program. The one reading above asks for the pump.fun, PumpSwap and Jupiter
    // program ids, so in the minute a coin is being dumped its curve can be far hotter than the program average and an urgent
    // sale is priced under it. An urgent sell now pays the higher of that reading and the coin's own accounts' high level
    // (its bonding-curve PDA, its pool, its mint), kept warm in the background for live positions only and never read on the
    // send path. It never lowers a fee; ordinary slices keep the medium price. ──
    private const val COIN_TTL_MS_9837 = 15_000L
    private class Coin9837(val micro: Long, val atMs: Long)
    private val coin9837 = java.util.concurrent.ConcurrentHashMap<String, Coin9837>()
    private val coinRefreshing9837 = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val coinRaised9837 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure (V5.0.9839): an urgent sale's CU price: never under the network's, raised to the coin's own accounts' level. */
    fun sellMicro9837(networkMicro: Long, coinMicro: Long): Long =
        maxOf(networkMicro, if (coinMicro > 0L) clampMicro8009(coinMicro.toDouble()) else 0L)

    private fun coinMicro9837(mint: String): Long =
        coin9837[mint]?.takeIf { System.currentTimeMillis() - it.atMs in 0L..(2 * COIN_TTL_MS_9837) }?.micro ?: 0L

    /** An urgent Jupiter sale of [mint]: the CU price. */
    fun sellJupiterMicro9837(mint: String, callerMicro: Long): Long {
        val net = jupiterMicroLamports(callerMicro)
        val out = sellMicro9837(net, coinMicro9837(mint))
        if (out > net) coinRaised9837.incrementAndGet()
        return out
    }

    /** An urgent PumpPortal / local pump sale of [mint]: the priority fee in SOL. */
    fun sellPumpSol9837(mint: String, callerSol: Double): Double {
        val net = pumpPortalSol(callerSol)
        val c = coinMicro9837(mint)
        val out = if (c > 0L) maxOf(net, pumpSolFor8009(clampMicro8009(c.toDouble()))) else net
        if (out > net) coinRaised9837.incrementAndGet()
        return out
    }

    /** SpikeCapture7943, live open positions: keep [mint]'s own reading warm (background thread, every [COIN_TTL_MS_9837]). */
    fun primeCoin9837(mint: String, pool: String) {
        if (mint.isBlank()) return
        val have = coin9837[mint]
        if (have != null && System.currentTimeMillis() - have.atMs < COIN_TTL_MS_9837) return
        if (!coinRefreshing9837.add(mint)) return
        val keys = listOfNotNull(
            try { PumpCurveKeys7269.canonicalCurveKey7392(mint) } catch (_: Throwable) { null },
            pool.takeIf { it.length in 32..44 }, mint).distinct()
        try {
            Thread({
                try { readFor9837(keys)?.let { if (coin9837.size > 256) coin9837.clear(); coin9837[mint] = Coin9837(clampMicro8009(it), System.currentTimeMillis()) } }
                catch (_: Throwable) {}
                finally { coinRefreshing9837.remove(mint) }
            }, "PriorityFee9837").apply { isDaemon = true }.start()
        } catch (_: Throwable) { coinRefreshing9837.remove(mint) }
    }

    private fun readFor9837(keys: List<String>): Double? {
        val url = try { com.lifecyclebot.engine.RuntimeProviderAuthority6685.configuredHeliusRpc() } catch (_: Throwable) { "" }
        if (url.isBlank() || keys.isEmpty()) return null
        val body = JSONObject().put("jsonrpc", "2.0").put("id", "pf9837").put("method", "getPriorityFeeEstimate")
            .put("params", JSONArray().put(JSONObject()
                .put("accountKeys", JSONArray(keys))
                .put("options", JSONObject().put("priorityLevel", "High"))))
        val req = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val v = JSONObject(r.body?.string().orEmpty()).optJSONObject("result")?.optDouble("priorityFeeEstimate", Double.NaN) ?: return null
            return v.takeIf { it.isFinite() && it > 0.0 }
        }
    }

    /** V5.0.8169 — the market's current medium CU price (0 = no reading), for the landing report. */
    fun mediumMicro8169(): Long = mediumMicro8151

    fun statusLine(): String = if (readAtMs <= 0L) "no reading (fixed floors)" else
        "${microLamports}µL/CU (pump ${"%.5f".format(pumpSolFor8009(microLamports))} SOL) medium8151=${mediumMicro8151}µL/CU age=${(System.currentTimeMillis() - readAtMs) / 1000}s" +
            " coinSell9837{coins=${coin9837.size} raised=${coinRaised9837.get()}}"

    private fun refreshIfStale() {
        if (System.currentTimeMillis() - readAtMs < TTL_MS || !refreshing.compareAndSet(false, true)) return
        Thread({
            try { read()?.let { microLamports = clampMicro8009(it); readAtMs = System.currentTimeMillis() } }
            catch (_: Throwable) {}
            finally { refreshing.set(false) }
        }, "PriorityFee8009").apply { isDaemon = true }.start()
    }

    private fun read(): Double? {
        val url = try { com.lifecyclebot.engine.RuntimeProviderAuthority6685.configuredHeliusRpc() } catch (_: Throwable) { "" }
        if (url.isBlank()) return null
        val body = JSONObject().put("jsonrpc", "2.0").put("id", "pf8009").put("method", "getPriorityFeeEstimate")
            .put("params", JSONArray().put(JSONObject()
                .put("accountKeys", JSONArray(PROGRAMS))
                .put("options", JSONObject().put("priorityLevel", "High").put("includeAllPriorityFeeLevels", true))))
        val req = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val j = JSONObject(r.body?.string().orEmpty())
            val result = j.optJSONObject("result") ?: return null
            // V5.0.8151 — every level from the same call: medium for ordinary trades, high exactly as before.
            val levels = result.optJSONObject("priorityFeeLevels")
            val medium = levels?.optDouble("medium", Double.NaN) ?: Double.NaN
            if (medium.isFinite() && medium > 0.0) mediumMicro8151 = clampMicro8009(medium)
            val high = levels?.optDouble("high", Double.NaN) ?: Double.NaN
            return (if (high.isFinite() && high > 0.0) high else result.optDouble("priorityFeeEstimate", Double.NaN)).takeIf { it.isFinite() }
        }
    }
}
