package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8038 — the pool, read from the chain.
 *
 * Owner: "ensure we use blockchain validation where possible". Supply (OnChainSupplyAuthority7075), mint / freeze
 * authority (OnChainMintAuthorityProof7248), holders (OnChainHolderConcentration7379), pump.fun curve reserves
 * (CurveReserves7951), pool age (PoolCreationTime7385) and fill cost (OnChainCost8024) were already chain truth.
 * An AMM pool's depth and price were not: they came from aggregator APIs — the $204M USDP cap on a thin pool, and
 * VOCAT's $0 liquidity (8037), were both API numbers.
 *
 * A constant-product pool's state IS its two vault token accounts. The pool account names them (decoded by its
 * owner program: PumpSwap, Raydium AMM v4, Raydium CPMM), and one getMultipleAccounts (jsonParsed) returns both
 * balances with their mints. A read is accepted only when one vault holds THIS coin and the other wrapped SOL — a
 * wrong pool or an unknown layout yields no reading, never a wrong one. From it:
 *   depth  = 2 x the SOL vault (both sides, the convention the impact model uses) x SOL/USD;
 *   price  = SOL vault / coin vault x SOL/USD.
 *
 * Used: LiquidityTruth8037 prefers a fresh chain depth over any API figure; LiveEdgeGate asks for a read on live
 * candidates (async); the live buy door ([buyRefusal8038], before any lease or quote) verifies the pool on chain and
 * refuses when the API depth is [CONTRADICTION_MULT_8038]x+ the chain's (LIQUIDITY_CONTRADICTED_ONCHAIN_8038) or
 * the chain price is [PRICE_DROP_TOLERANCE_8038] below the price the bot is buying on (PRICE_COLLAPSED_ONCHAIN_8038
 * — a drained or rugged pool behind a stale quote). A pool the chain cannot confirm is not refused (curve coins,
 * other venues, RPC down): the coin's other gates decide it, and the diag counts it as unverified.
 */
object OnChainDepth8038 {
    const val PUMP_AMM = "pAMMBay6oceH9fJKBRHGP5D4bD4sWpmSwMn52FMfXEA"
    const val RAYDIUM_V4 = "675kPX9MHTjS2zt1qfr1NYHuzeLXfQM9H24wFSUt1Mp8"
    const val RAYDIUM_CPMM = "CPMMoo8L3F4NbTegBCKVNunggL7H1ZpdTHKxQB5qKP1C"
    const val WSOL = "So11111111111111111111111111111111111111112"
    // V5.0.8418 — concentrated / dynamic venues: their vaults are the pool's real reserves (depth), but the vault ratio
    // is NOT the price (liquidity sits in bins / ranges), so their reads give depth only — never a price or a
    // constant-product sell-out.
    const val RAYDIUM_CLMM_8418 = "CAMMCzo5YL8w4VFF8KVHrK22GGUsp5VTaW7grrKgrWqK"
    const val METEORA_DLMM_8418 = "LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo"
    // superseded by V5.0.8418 — the program's own declare_id! (MeteoraAg/damm-v2 programs/cp-amm/src/lib.rs) is
    // cpamdp…n1sGG, the id ChainLaunchFeed8179 already uses; the earlier id matched no pool, so every DAMM v2 pool fell to OTHER.
    const val METEORA_DAMM_V2_8418 = "cpamdpZCGKUy5JxQXB4dcpGPiikHawvSWAd6mEn1sGG"   // MeteoraAg/damm-v2 programs/cp-amm/src/lib.rs declare_id
    /** V5.0.8418 — Orca Whirlpool (concentrated): vaults are reserves (depth only), never the price. */
    const val ORCA_WHIRLPOOL_8418 = "whirLbMiicVdio4qvUfM5KAg6Ct8VwpYzGff3uctyCc"
    /** DAMM v1 holds its reserves as shares of Meteora dynamic vaults (not two token accounts): depth stays UNKNOWN. */
    const val METEORA_DAMM_V1_8418 = "Eo7WjKq67rjJQSZxS6z3YkapzY3eMj6Xy8X5EQVn5UaB"
    /**
     * V5.0.9130 — Meteora Dynamic Bonding Curve (MeteoraAg/dynamic-bonding-curve lib.rs declare_id). Its base vault holds the
     * unsold supply and its quote vault the raised SOL, so the vault ratio is not the price (depth only); the price is the
     * pool's sqrt_price (ConcentratedPrice8418). Before 9130 every DBC pool fell to OTHER: no vault layout, no chain price.
     */
    const val METEORA_DBC_9130 = "dbcij3LWUppWqq96dh6gJWwBifmcGfLSB5D4DuSMaqN"
    private val CONCENTRATED_8418 = setOf(RAYDIUM_CLMM_8418, METEORA_DLMM_8418, METEORA_DAMM_V2_8418, ORCA_WHIRLPOOL_8418, METEORA_DBC_9130)
    private const val CONTRADICTION_MULT_8038 = 4.0
    private const val PRICE_DROP_TOLERANCE_8038 = 0.40
    private const val FRESH_MS = 90_000L
    // A 90-second-old pool price is useful historical depth, not evidence that a current pump collapsed.
    // The BUY door only compares two observations made within the same short market interval and venue.
    internal const val PRICE_SYNC_MAX_MS_8847 = 5_000L
    private const val UNSUPPORTED_RETRY_MS = 30L * 60_000L
    private const val BLOCKING_TIMEOUT_S = 3L
    private val BASE58 = Regex("^[1-9A-HJ-NP-Za-km-z]{32,44}$")

    data class Read(val pool: String, val quoteSol: Double, val baseTokens: Double, val atMs: Long,
                    /** V5.0.9628 — the SOL actually in the quote vault; depth is this, never the pool's virtual quote. */
                    val vaultSol: Double = quoteSol) {
        val depthSol9628: Double get() = if (vaultSol.isFinite() && vaultSol > 0.0) minOf(vaultSol, quoteSol) else quoteSol
    }

    private val vaultsOf = ConcurrentHashMap<String, Pair<String, String>>()     // pool -> vaults
    private val poolOwner8418 = ConcurrentHashMap<String, String>()              // pool -> owner program
    private val depthOnlyReads8418 = ConcurrentHashMap<String, Read>()           // mint -> concentrated-venue read (depth only)
    private val unsupportedByVenue8418 = ConcurrentHashMap<String, AtomicLong>()
    private val unsupported = ConcurrentHashMap<String, Long>()                  // pool -> at
    private val reads = ConcurrentHashMap<String, Read>()                        // mint -> read
    private val readOrder9527 = PoolReadOrder9527()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val apiBeforeChain = ConcurrentHashMap<String, Double>()            // mint -> API depth the chain replaced
    private val verified = AtomicLong(0)
    private val unverified = AtomicLong(0)
    private val liqContradicted = AtomicLong(0)
    private val priceCollapsed = AtomicLong(0)
    private val fetched = AtomicLong(0)
    private val failed = AtomicLong(0)

    // ── pure ──

    /** Byte offsets of the two vault pubkeys in a pool account owned by [owner], or null for an unknown layout. */
    fun vaultOffsets8038(owner: String): Pair<Int, Int>? = when (owner) {
        PUMP_AMM -> 139 to 171          // disc 8, bump u8, index u16, creator, base_mint, quote_mint, lp_mint, base vault, quote vault
        RAYDIUM_V4 -> 336 to 368        // 32 u64 + swap u128/u64 block (336), base vault, quote vault
        RAYDIUM_CPMM -> 72 to 104       // disc 8, amm_config, pool_creator, token_0_vault, token_1_vault
        // raydium-io/raydium-clmm programs/amm/src/states/pool.rs PoolState (repr(C, packed)): disc 8, bump [u8;1], amm_config,
        // owner, token_mint_0, token_mint_1, token_vault_0 @137, token_vault_1 @169.
        RAYDIUM_CLMM_8418 -> 137 to 169
        // MeteoraAg/dlmm-sdk idls/dlmm.json LbPair, field sizes summed after the 8-byte discriminator (static params 32,
        // variable params 32, 16 bytes of u8/u16/i32): token_x_mint @88, token_y_mint @120, reserve_x @152, reserve_y @184.
        METEORA_DLMM_8418 -> 152 to 184
        // MeteoraAg/damm-v2 programs/cp-amm/src/state/pool.rs Pool: disc 8, pool_fees (fee.rs const_assert_eq
        // PoolFeesStruct::INIT_SPACE = 160), token_a_mint @168, token_b_mint @200, token_a_vault @232, token_b_vault @264.
        METEORA_DAMM_V2_8418 -> 232 to 264
        // V5.0.8418 — disc 8, config 32, bump u8, tick_spacing u16, fee seed [u8;2], fee_rate u16, protocol_fee_rate u16,
        // liquidity u128, sqrt_price u128, tick i32, fees owed 2x u64, mint_a (101), vault_a (133), fee_growth_a u128, mint_b (181), vault_b (213)
        ORCA_WHIRLPOOL_8418 -> 133 to 213
        // V5.0.9130 — DBC VirtualPool: disc 8, volatility_tracker 64, config, creator, base_mint @136, base_vault @168, quote_vault @200
        METEORA_DBC_9130 -> 168 to 200
        else -> null
    }

    /** V5.0.8418 — pure: a venue whose vault ratio is not its price (depth only). */
    fun concentrated8418(owner: String): Boolean = owner in CONCENTRATED_8418

    /** V5.0.8418 — pure: the venue name of a pool-owner program for the diag, or "OTHER". */
    fun venueName8418(owner: String): String = when (owner) {
        PUMP_AMM -> "PumpSwap"
        RAYDIUM_V4 -> "RaydiumV4"
        RAYDIUM_CPMM -> "RaydiumCPMM"
        RAYDIUM_CLMM_8418 -> "RaydiumCLMM"
        METEORA_DLMM_8418 -> "MeteoraDLMM"
        METEORA_DAMM_V2_8418 -> "MeteoraDAMMv2"
        METEORA_DAMM_V1_8418 -> "MeteoraDAMMv1"
        ORCA_WHIRLPOOL_8418 -> "OrcaWhirlpool"
        METEORA_DBC_9130 -> "MeteoraDBC"
        "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P" -> "PumpCurve"
        else -> "OTHER"
    }

    /** Pure: the vault keys of a pool account, or null. */
    fun vaultKeys8038(owner: String, data: ByteArray): Pair<String, String>? {
        val (a, b) = vaultOffsets8038(owner) ?: return null
        if (data.size < maxOf(a, b) + 32) return null
        return try {
            AddressText9729.at(data, a) to
                AddressText9729.at(data, b)
        } catch (_: Throwable) { null }
    }

    /** Pure: (SOL in the pool, coin tokens in the pool) from two vaults' (mint, ui amount), or null if not coin/WSOL. */
    fun sides8038(mint: String, a: Pair<String, Double>?, b: Pair<String, Double>?): Pair<Double, Double>? {
        if (a == null || b == null) return null
        val sol = listOf(a, b).firstOrNull { it.first == WSOL } ?: return null
        val coin = listOf(a, b).firstOrNull { it.first == mint } ?: return null
        if (!sol.second.isFinite() || !coin.second.isFinite() || !(sol.second > 0.0) || !(coin.second > 0.0)) return null
        return sol.second to coin.second
    }

    /**
     * V5.0.9105 — pure: a two-vault pool of [mint] against any other mint but wSOL: (the other mint, its whole units in the
     * pool, the coin's whole units in the pool), or null. wSOL pools are [sides8038]'s.
     */
    fun crossSides9105(mint: String, a: Pair<String, Double>?, b: Pair<String, Double>?): Triple<String, Double, Double>? {
        if (a == null || b == null || a.first == b.first) return null
        val coin = (if (a.first == mint) a else if (b.first == mint) b else null) ?: return null
        val other = if (coin === a) b else a
        if (other.first.isBlank() || other.first == WSOL) return null
        if (!other.second.isFinite() || !coin.second.isFinite() || !(other.second > 0.0) || !(coin.second > 0.0)) return null
        return Triple(other.first, other.second, coin.second)
    }

    /** V5.0.9105 — SOL per whole unit of a pool's quote-side mint (PumpSwapTape8307.quoteRate9100); settable in tests. */
    @Volatile internal var rateFor9105: (String, String, Long) -> Double = { q, pool, at ->
        try { com.lifecyclebot.network.PumpSwapTape8307.quoteRate9100(q, pool, at) } catch (_: Throwable) { Double.NaN }
    }
    private val crossReads9105 = AtomicLong(0)
    private val crossUnpriced9105 = AtomicLong(0)
    fun line9105(): String = "pairedDepth9105[reads=${crossReads9105.get()} quoteUnpriced=${crossUnpriced9105.get()} rule=a pool against " +
        "another asset (USDC, a tokenized stock, another coin) is read in that asset's raw vault units and valued at its chain price in SOL]"

    fun depthUsd8038(quoteSol: Double, solUsd: Double): Double =
        if (quoteSol > 0.0 && solUsd > 0.0) 2.0 * quoteSol * solUsd else Double.NaN

    fun priceUsd8038(quoteSol: Double, baseTokens: Double, solUsd: Double): Double =
        if (quoteSol > 0.0 && baseTokens > 0.0 && solUsd > 0.0) quoteSol / baseTokens * solUsd else Double.NaN

    /**
     * V5.0.9726 §A_DRAINED_POOL_IS_GRADED_AT_WHAT_IT_PAYS — owner, 18 Dec: "the grading tools are wrong". Two vaults emptied
     * together keep their ratio, so a coin nobody could sell was graded at its old price. A grade reads what a small sale
     * would be paid: the pool's own curve, and never more SOL than its vault holds ([Read.vaultSol]; a virtual quote pays
     * nobody). A pool holding a hundred sales or more is spot, unchanged. Grading only: no order, stop or sizing path reads it.
     */
    internal const val GRADE_SALE_SOL_9726 = 0.02
    internal fun drained9726(quoteSol: Double, vaultSol: Double = quoteSol): Boolean = quoteSol.isFinite() && vaultSol.isFinite() &&
        quoteSol >= 0.0 && vaultSol >= 0.0 && (quoteSol < 100.0 * GRADE_SALE_SOL_9726 || vaultSol < GRADE_SALE_SOL_9726)
    fun sellableUsd9726(quoteSol: Double, baseTokens: Double, solUsd: Double, vaultSol: Double = quoteSol): Double {
        val px = priceUsd8038(quoteSol, baseTokens, solUsd)
        if (!px.isFinite() || !drained9726(quoteSol, vaultSol)) return px
        return px * minOf(quoteSol / (quoteSol + GRADE_SALE_SOL_9726), vaultSol / GRADE_SALE_SOL_9726)
    }

    /** The API claims [CONTRADICTION_MULT_8038]x+ the depth the chain holds. */
    fun liquidityContradicted8038(apiUsd: Double, chainUsd: Double): Boolean =
        apiUsd.isFinite() && chainUsd.isFinite() && apiUsd > 0.0 && chainUsd > 0.0 && apiUsd >= CONTRADICTION_MULT_8038 * chainUsd

    /** The chain price is [PRICE_DROP_TOLERANCE_8038]+ below the price the bot is about to buy on. */
    fun priceCollapsed8038(buyPriceUsd: Double, chainPriceUsd: Double): Boolean =
        buyPriceUsd.isFinite() && chainPriceUsd.isFinite() && buyPriceUsd > 0.0 && chainPriceUsd > 0.0 &&
            chainPriceUsd < buyPriceUsd * (1.0 - PRICE_DROP_TOLERANCE_8038)

    enum class PriceProof8847 { ALIGNED, STALE_OR_UNKNOWN, DIFFERENT_POOL }

    /** Pure: two positive prices cannot prove a collapse unless the observations share a fresh time and pool. */
    fun priceProof8847(markAtMs: Long, chainAtMs: Long, nowMs: Long, markPool: String?, chainPool: String?): PriceProof8847 {
        val pool = markPool.orEmpty().trim()
        if (pool.isNotBlank() && chainPool.orEmpty().trim().isNotBlank() && pool != chainPool?.trim())
            return PriceProof8847.DIFFERENT_POOL
        if (markAtMs <= 0L || chainAtMs <= 0L || nowMs - markAtMs !in 0L..PRICE_SYNC_MAX_MS_8847 ||
            nowMs - chainAtMs !in 0L..PRICE_SYNC_MAX_MS_8847 ||
            kotlin.math.abs(markAtMs - chainAtMs) > PRICE_SYNC_MAX_MS_8847) return PriceProof8847.STALE_OR_UNKNOWN
        return PriceProof8847.ALIGNED
    }

    // ── reads ──

    private fun priceConversion9067(): Double = com.lifecyclebot.engine.WalletManager.freshSolPrice8163(System.currentTimeMillis())

    private fun solUsd(): Double = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }

    private fun fresh(mint: String, nowMs: Long): Read? = reads[mint]?.takeIf { nowMs - it.atMs in 0L..FRESH_MS }

    /** LiquidityTruth8037: the API depth a chain read is about to replace, kept for the buy door's comparison. */
    fun noteApi8038(mint: String, apiUsd: Double) {
        if (mint.isBlank() || !(apiUsd > 0.0)) return
        apiBeforeChain[mint] = apiUsd
        if (apiBeforeChain.size > 3_000) apiBeforeChain.keys.take(300).forEach { apiBeforeChain.remove(it) }
    }

    /** V5.0.8198 — the chain-confirmed vault read of [mint]'s pool when at most [maxAgeMs] old, else null. Never requests. */
    fun freshRead8198(mint: String, maxAgeMs: Long, nowMs: Long = System.currentTimeMillis()): Read? =
        reads[mint]?.let { r ->   // V5.0.9729 — a streamed pool that has not moved since the read is known as of the stream's last message
            val through = try { com.lifecyclebot.network.GradTicks8018.unchangedSince9729(mint, r.pool, r.atMs) } catch (_: Throwable) { 0L }
            if (through in (r.atMs + 1L)..nowMs) r.copy(atMs = through) else r
        }?.takeIf { usableRead(it, maxAgeMs, nowMs) }

    internal fun usableRead(read: Read, maxAgeMs: Long, nowMs: Long): Boolean =
        read.pool.isNotBlank() && nowMs - read.atMs in 0L..maxAgeMs &&
            read.quoteSol.isFinite() && read.quoteSol > 0.0 &&
            read.baseTokens.isFinite() && read.baseTokens > 0.0

    /** V5.0.8418 — a concentrated-venue (depth-only) read of [mint] at most [maxAgeMs] old exists. */
    fun depthOnlyFresh8418(mint: String, maxAgeMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        depthOnlyReads8418[mint]?.let { nowMs - it.atMs in 0L..maxAgeMs } == true

    /** LiquidityTruth8037: the fresh on-chain depth (USD, both sides) of [mint]'s pool, or NaN. Never requests. */
    /** V5.0.8551 — [chainDepthUsd8038] with the vault read's own observation time (for the TokenFacts store), or null. */
    fun chainDepthRead8551(mint: String, nowMs: Long = System.currentTimeMillis()): Pair<Double, Long>? {
        val read = fresh(mint, nowMs) ?: depthOnlyReads8418[mint]?.takeIf { nowMs - it.atMs in 0L..FRESH_MS } ?: return null
        val usd = depthUsd8038(read.depthSol9628, solUsd())
        return if (usd.isFinite() && usd > 0.0) usd to read.atMs else null
    }

    fun chainDepthUsd8038(mint: String, nowMs: Long = System.currentTimeMillis()): Double =
        (fresh(mint, nowMs) ?: depthOnlyReads8418[mint]?.takeIf { nowMs - it.atMs in 0L..FRESH_MS })
            ?.let { depthUsd8038(it.depthSol9628, solUsd()) } ?: Double.NaN

    /** V5.0.9105 — the pool pump.fun's migration created for [mint], whatever it is quoted in (chain-proven; never derived). */
    /**
     * V5.0.9130 — the pool the chain launch feed saw created for [mint] (ValidatorMarket8506: the creation transaction named
     * pool and mint, wSOL quote). A Meteora / Raydium launch heard on chain had no pool hint until an indexer listed it, so
     * its label marks fell to DexScreener alone. Counted when it is the only hint the reader would otherwise lack.
     */
    private fun chainLaunchPool9130(mint: String): String? {
        val p = try { com.lifecyclebot.network.ValidatorMarket8506.poolFor9130(mint) } catch (_: Throwable) { null } ?: return null
        chainLaunchHints9130.incrementAndGet()
        return p
    }
    private val chainLaunchHints9130 = AtomicLong(0)

    private fun provenPairPool9105(mint: String): String? =
        try { com.lifecyclebot.network.PumpSwapTape8307.canonicalPair9105(mint)?.first } catch (_: Throwable) { null }

    private fun pools(ts: TokenState): List<String> =
        (listOfNotNull(provenPairPool9105(ts.mint), chainLaunchPool9130(ts.mint)) + listOf(ts.lastPricePoolAddr, ts.pairAddress, ts.tokenMap.poolAddress, ts.tokenMap.pairAddress) + listOfNotNull(derivedSolPool8489(ts.mint)))
            .map { it.trim() }.filter { BASE58.matches(it) && it != ts.mint }.distinct()
            .filter { p -> unsupported[p]?.let { System.currentTimeMillis() - it > UNSUPPORTED_RETRY_MS } ?: true }

    // V5.0.8489 — every meme coin trades against SOL, so a pump.fun coin's pool is a function of its mint: the canonical
    // PumpSwap TOKEN/WSOL pool PDA (GradTicks8018.canonicalPool8144). 8488 live: SHITCOIN deferred 1,025 times on
    // LANE_LIQ_UNHYDRATED (LiquidityTruth stillUnknown=1,145) because no pair address had been fetched for the coin, so
    // the depth read was never asked. A curve that is still active is read through its own curve account instead.
    private val derivedPool8489 = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun derivedSolPool8489(mint: String): String? {
        if (mint.isBlank()) return null
        val pumpOrigin = com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) ||
            (try { com.lifecyclebot.network.PumpCurveKeys7269.keyFor(mint) } catch (_: Throwable) { null }) != null
        if (!pumpOrigin) return null
        if (!com.lifecyclebot.network.QuoteTruth8952.quoteIdentityReady9320(mint)) return null
        // V5.0.9105 — a coin quoted in another asset has no coin / wSOL pool: its pool is the proven pair's (provenPairPool9105)
        if (try { com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint) } catch (_: Throwable) { false }) return null
        val graduated = try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }
        val curveActive = !graduated && (try { CurveReserves7951.known7951(mint) } catch (_: Throwable) { false })
        if (curveActive) return null
        derivedPool8489[mint]?.let { return it }
        val p = try { com.lifecyclebot.network.GradTicks8018.canonicalPool8144(mint) } catch (_: Throwable) { null } ?: return null
        if (derivedPool8489.size > 4_000) derivedPool8489.clear()
        derivedPool8489[mint] = p
        derivedPools8489.incrementAndGet()
        return p
    }
    private val derivedPools8489 = AtomicLong(0)
    fun derivedPoolLine8489(): String = "derivedSolPool8489=${derivedPools8489.get()} chainLaunchPool9130=${chainLaunchHints9130.get()}"

    /** Ask for a read of [ts]'s pool in the background (LiveEdgeGate, exits). Returns immediately. */
    fun request8038(ts: TokenState, maxAgeMs: Long = FRESH_MS) {
        val mint = ts.mint
        if (mint.isBlank() || freshRead8198(mint, maxAgeMs, System.currentTimeMillis()) != null || depthOnlyFresh8418(mint, maxAgeMs) || !inFlight.add(mint)) return
        val ps = pools(ts)
        if (ps.isEmpty()) { inFlight.remove(mint); return }
        // V5.0.8418 — background reads are batched (PoolBatch8418: pool + vault accounts, up to 100 keys a
        // getMultipleAccounts, one entry per mint); the per-mint executor is the fallback when the batch refuses.
        if (PoolBatch8418.enqueue8418(mint, ps.take(2))) return
        try {
            pool.execute { try { fetch(mint, ps) } finally { inFlight.remove(mint) } }
        } catch (_: Throwable) { inFlight.remove(mint) }
    }

    /**
     * V5.0.9512 — a held live position's pool read, ahead of analytics reads (PoolBatch8418.enqueueHeld9512). Asked by
     * HeldHotMarkAuthority7419's reserve-first held mark once its read is [maxAgeMs] old. Returns immediately.
     */
    fun requestHeld9512(mint: String, maxAgeMs: Long) {
        val m = mint.trim()
        if (m.isBlank()) return
        // A fresh pool observation is not proof that an active curve is still streaming.
        heldCurveRead9730(m, maxAgeMs)
        if (freshRead8198(m, maxAgeMs, System.currentTimeMillis()) != null) return
        if (!inFlight.add(m)) {
            // An analytics request already owns this mint. It may still be queued: promote that same request
            // atomically. An ACTIVE read keeps its existing I/O and completion; never issue a duplicate here.
            PoolBatch8418.promoteHeld9527(m)
            return
        }
        val ts = try { com.lifecyclebot.engine.BotService.status.tokens[m] } catch (_: Throwable) { null }
        val ps = if (ts != null) pools(ts) else poolsForMint8540(m)
        if (ps.isEmpty()) { inFlight.remove(m); return }
        if (PoolBatch8418.enqueueHeld9512(m, ps.take(2)) || PoolBatch8418.enqueue8418(m, ps.take(2))) return
        try {
            pool.execute { try { fetch(m, ps) } finally { inFlight.remove(m) } }
        } catch (_: Throwable) { inFlight.remove(m) }
    }

    // ── V5.0.9730 (R003) §A_HELD_CURVE_COIN_IS_READ_TOO — a coin still on its bonding curve has no pool, so [requestHeld9512]
    //    returned without asking for anything. GCAT (AuJHnr, 25 Dec) ran from +139 % to -44 % in 257 s with no price: its curve
    //    was read only by streams and by the shared book pass, whose 2 s deadline passed 783 times on that report. A held coin on
    //    an active curve now has its own read of that one account, one at a time and no more often than [maxAgeMs]. ──
    private val heldCurveInFlight9730 = ConcurrentHashMap.newKeySet<String>()
    private val heldCurveAsked9730 = ConcurrentHashMap<String, Long>()
    private val heldCurveReads9730 = AtomicLong(0); private val heldCurveAnswered9730 = AtomicLong(0)

    /** Pure: is a held coin's curve account to be read now? [observedAtMs] = its last known state, 0 = none in the exit's age limit. */
    internal fun heldCurveDue9730(onCurve: Boolean, observedAtMs: Long, lastAskMs: Long, maxAgeMs: Long, nowMs: Long): Boolean =
        onCurve && nowMs - observedAtMs >= maxAgeMs && nowMs - lastAskMs >= maxAgeMs

    /** Reads [mint]'s curve account when due. A curve that answers "complete" marks the coin graduated, and the next ask finds its pool. */
    private fun heldCurveRead9730(mint: String, maxAgeMs: Long) {
        // a held pump.fun coin not known graduated: its curve may be unread since a restart, and this read settles that too
        val onCurve = try {
            !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) &&
                com.lifecyclebot.network.PumpCurveKeys7269.canonicalCurveKey7392(mint) != null
        } catch (_: Exception) { false }
        if (!onCurve) return
        val now = System.currentTimeMillis()
        val seen = CurveReserves7951.activeExitObservation(mint, now, HeldHotMarkAuthority7419.RESERVE_MARK_MAX_AGE_MS_8198)?.observedAtMs ?: 0L
        if (!heldCurveDue9730(true, seen, heldCurveAsked9730[mint] ?: 0L, maxAgeMs, now) || !heldCurveInFlight9730.add(mint)) return
        if (heldCurveAsked9730.size > 500) heldCurveAsked9730.clear()
        heldCurveAsked9730[mint] = now
        try {
            pool.execute {
                try {
                    heldCurveReads9730.incrementAndGet()
                    if (com.lifecyclebot.network.ParallelMarkFanout7088.curvePrices7392(listOf(mint), latencyCritical8527 = true).isNotEmpty())
                        heldCurveAnswered9730.incrementAndGet()
                } catch (_: Exception) { /* the next ask reads again */ } finally { heldCurveInFlight9730.remove(mint) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { heldCurveInFlight9730.remove(mint) }
    }
    fun heldCurveLine9730(): String = "heldCurveRead9730{asked=${heldCurveReads9730.get()} answered=${heldCurveAnswered9730.get()} " +
        "rule=a held coin on its curve is read from its own curve account when its streams are quiet}"

    /**
     * V5.0.8540 — owner: "everything is available on the block chain". A coin no longer on the watchlist (a forward label
     * waiting for its horizon price, a shadow leg) has no TokenState, so [request8038] could never read its pool and the
     * label fell to DexScreener / Jupiter alone (8539: 256 of 491 due marks unpriced, off-watch missed 2,867). The pool is
     * found from the mint itself — the pair DexScreener chose for it (DexPools8285), the token register's sealed pool, or a
     * pump.fun coin's canonical PumpSwap pool — and read through the same batched vault read. Returns immediately.
     */
    fun requestMint8540(mint: String, maxAgeMs: Long = FRESH_MS) {
        val m = mint.trim()
        if (!BASE58.matches(m) || freshRead8198(m, maxAgeMs, System.currentTimeMillis()) != null || depthOnlyFresh8418(m, maxAgeMs) || !inFlight.add(m)) return
        val now8541 = System.currentTimeMillis()
        // V5.0.8541 — a mint with no known pool is not looked up again for a minute (the shadow tick asks every loop).
        if (noPoolAt8541[m]?.let { now8541 - it < NO_POOL_RETRY_MS_8541 } == true) { inFlight.remove(m); return }
        val ps = poolsForMint8540(m)
        if (ps.isEmpty()) {
            inFlight.remove(m); noPoolAt8541[m] = now8541
            if (noPoolAt8541.size > 4_000) noPoolAt8541.entries.removeIf { now8541 - it.value >= NO_POOL_RETRY_MS_8541 }
            try { PipelineHealthCollector.labelInc("CHAIN_PRICE_NO_KNOWN_POOL_8540") } catch (_: Throwable) {}; return
        }
        mintRequests8540.incrementAndGet()
        if (PoolBatch8418.enqueue8418(m, ps.take(2))) return
        try {
            pool.execute { try { fetch(m, ps) } finally { inFlight.remove(m) } }
        } catch (_: Throwable) { inFlight.remove(m) }
    }

    private val askPending8543 = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val askQueued8543 = ConcurrentHashMap.newKeySet<String>()
    private val askRunning8543 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val askMaxAge8572 = ConcurrentHashMap<String, Long>()

    /**
     * V5.0.8543 — [mints] are asked for a vault read off the caller's thread (one drainer, de-duplicated, bounded at 2,000
     * queued). The label batch hands its unpriced mints here and returns at once.
     */
    fun requestMints8543(mints: List<String>, maxAgeMs: Long = FRESH_MS) {
        // V5.0.8572 — the caller's freshness travels with the ask: the label batch prices only reads <= 20 s old, but every ask
        // was dropped while a read under the default 90 s existed, so a 20-90 s-old read was asked for and never refreshed
        // (8562: chain8540 priced 169 / asked 6,082).
        for (m in mints) {
            if (maxAgeMs < FRESH_MS) askMaxAge8572.merge(m, maxAgeMs) { a, b -> minOf(a, b) }
            if (askQueued8543.size < 2_000 && askQueued8543.add(m)) askPending8543.add(m)
        }
        if (askMaxAge8572.size > 4_000) askMaxAge8572.keys.retainAll(askQueued8543)
        if (!askRunning8543.compareAndSet(false, true)) return
        try {
            Thread({
                try {
                    while (true) {
                        val m = askPending8543.poll() ?: break
                        askQueued8543.remove(m)
                        try { requestMint8540(m, askMaxAge8572.remove(m) ?: FRESH_MS) } catch (_: Throwable) {}
                    }
                } finally { askRunning8543.set(false) }
            }, "onchain-ask-8543").apply { isDaemon = true }.start()
        } catch (_: Throwable) { askRunning8543.set(false) }
    }

    private val noPoolAt8541 = ConcurrentHashMap<String, Long>()
    // V5.0.8641 — a fresh launch whose AMM pool is not indexed yet moves in seconds; a 60 s no-pool wait read its liquidity
    // once while the runner ran (hydrationReeval LIQUIDITY_STILL_UNREAD=11,312, 170 of 193 4x+ runners missed). 20 s gives it
    // three reads in its first minute. Kept bounded on purpose: the no-pool set is large (pre-graduation curve coins have no
    // AMM pool), so this is NOT dropped to per-loop — the floor stays well above the cycle to cap the credit cost.
    private const val NO_POOL_RETRY_MS_8541 = 20_000L
    private val mintRequests8540 = AtomicLong(0)
    fun mintRequests8540(): Long = mintRequests8540.get()

    /**
     * V5.0.8541 — [mint]'s constant-product pools whose vault history prices it: (pool, its two vaults). Concentrated venues
     * (vault ratio is not the price) are left out. Blocking (decodes an unknown pool account); call off the main thread.
     */
    internal fun historyPools8541(mint: String): List<Pair<String, Pair<String, String>>> =
        poolsForMint8540(mint.trim()).take(2).mapNotNull { p ->
            val v = vaultsFor(p) ?: return@mapNotNull null
            val o = poolOwner8418[p] ?: return@mapNotNull null
            if (concentrated8418(o)) null else p to v
        }

    private fun poolsForMint8540(mint: String): List<String> {
        val entry = try { com.lifecyclebot.AATEApp.appContextOrNull()?.let { com.lifecyclebot.engine.TokenMetaCache.get(it).lookup(mint) } } catch (_: Throwable) { null }
        val hints = listOfNotNull(
            provenPairPool9105(mint),   // V5.0.9105
            chainLaunchPool9130(mint),   // V5.0.9130
            try { com.lifecyclebot.network.DexPools8285.chosen8285(mint) } catch (_: Throwable) { null },
            entry?.pairAddress, entry?.lastPricePoolAddr, derivedSolPool8489(mint),
        )
        return hints.map { it.trim() }.filter { BASE58.matches(it) && it != mint }.distinct()
            .filter { p -> unsupported[p]?.let { System.currentTimeMillis() - it > UNSUPPORTED_RETRY_MS } ?: true }
    }

    /**
     * V5.0.8540 — [mint]'s price from its own pool's vaults (SOL vault / coin vault x SOL/USD) read at most [maxAgeMs] ago,
     * else NaN. A concentrated venue's vault ratio is not its price; since 8989 it answers with its decoded state price. Never requests.
     */
    fun chainPriceUsd8540(mint: String, maxAgeMs: Long, nowMs: Long = System.currentTimeMillis()): Double {
        // V5.0.8989 — a concentrated venue answers with its pool's decoded state price (never its vault ratio)
        val r = freshRead8198(mint, maxAgeMs, nowMs) ?: return statePriceUsd8989(mint, maxAgeMs, nowMs)
        val px = priceUsd8038(r.quoteSol, r.baseTokens, solUsd())
        return if (px.isFinite() && px > 0.0) px else Double.NaN
    }

    /** V5.0.8989 — [mint]'s concentrated pool state price (ConcentratedPrice8418) x SOL/USD, read at most [maxAgeMs] ago, else NaN. */
    internal fun statePriceUsd8989(mint: String, maxAgeMs: Long, nowMs: Long = System.currentTimeMillis()): Double {
        val cp = ConcentratedPrice8418.fresh8418(mint, maxAgeMs, nowMs) ?: return Double.NaN
        val px = cp.solPerCoin * solUsd()
        return if (px.isFinite() && px > 0.0) px else Double.NaN
    }

    /** V5.0.8418 — PoolBatch8418 has finished with [mint] (answered or not): a later request may ask again. */
    internal fun batchDone8418(mint: String) { inFlight.remove(mint) }

    /** V5.0.8418 — the vault keys and owner program of [poolAddr] when already decoded, else null. */
    internal fun knownPool8418(poolAddr: String): Pair<Pair<String, String>, String>? {
        val v = vaultsOf[poolAddr] ?: return null
        val o = poolOwner8418[poolAddr] ?: return null
        return v to o
    }

    /** V5.0.8418 — a pool marked unsupported inside its retry window (not asked again yet). */
    internal fun unsupportedNow8418(poolAddr: String, nowMs: Long): Boolean =
        unsupported[poolAddr]?.let { nowMs - it <= UNSUPPORTED_RETRY_MS } ?: false

    /** V5.0.8418 — a batch answered no account for [poolAddr]. */
    internal fun noPoolAccount8418(poolAddr: String) { unsupported[poolAddr] = System.currentTimeMillis() }

    /** V5.0.8418 — a batched vault read for [mint] got no RPC answer (the cause is counted by RpcOutcome8418). */
    internal fun batchFailed8418(mint: String) { failed.incrementAndGet() }

    /**
     * V5.0.8418 — the account keys one read of [poolAddr] needs: its two vaults, plus the pool account itself on a venue
     * whose spot price lives in pool state (ConcentratedPrice8418).
     */
    internal fun readKeys8418(vaults: Pair<String, String>, poolAddr: String, owner: String): List<String> =
        // V5.0.8986 — a PumpSwap pool's own account rides every vault read: its virtual quote reserves are part of its price
        if (priceInState8418(owner) || owner == PUMP_AMM) listOf(vaults.first, vaults.second, poolAddr) else listOf(vaults.first, vaults.second)

    /**
     * V5.0.8986 §THE_POOL_ACCOUNT_NAMES_ITS_OWN_VIRTUAL_QUOTE — owner, 24 Nov 22:02: "its also meant to reprice on chain
     * immediately when ever needed". The 21:27 capture (5.0.8984, 103 min): PRICE_STALE was the first wait of every meme lane
     * (MOONSHOT 611, SHITCOIN 456, EXPRESS 387, CORE 234) and of the pockets' coins (LANE_POCKET 89 of 146 waits); the
     * chain was asked each time, and a PumpSwap vault read wrote a price 1,429 times and was withheld 3,406 times
     * (PUMP_AMM_PRICE_AWAITS_VIRTUAL_QUOTE_8963): 8952 took a pool's virtual quote reserves from its swap events only,
     * so a pool with no event heard yet (173 pools known) could not be priced, and the stop's venue check priced it on the
     * vault ratio alone. pump-fun/pump-public-docs (idl/pump_amm.json, 21 Nov 2026) publishes the Pool account: disc 8
     * [241,154,109,4,17,177,109,188], pool_bump u8, index u16, creator, base_mint, quote_mint, lp_mint, base vault @139,
     * quote vault @171, lp_supply u64 @203, coin_creator @211, is_mayhem_mode @243, is_cashback_coin @244,
     * virtual_quote_reserves i128 @245 (signed, little-endian; docs/NEGATIVE_VIRTUAL_QUOTE_RESERVES.md: "pools written
     * before the field existed are shorter than the current layout; read a missing virtual_quote_reserves as 0").
     * Pure: that field from a Pool account's bytes; null when [data] is not a Pool account.
     */
    internal fun pumpVirtualQuote8986(data: ByteArray): java.math.BigInteger? {
        if (data.size < 8 || !PUMP_POOL_DISC_8986.indices.all { data[it] == PUMP_POOL_DISC_8986[it] }) return null
        if (data.size < VIRTUAL_QUOTE_OFFSET_8986 + 16) return java.math.BigInteger.ZERO
        val be = ByteArray(16) { data[VIRTUAL_QUOTE_OFFSET_8986 + 15 - it] }   // little-endian two's complement -> big-endian
        return java.math.BigInteger(be)
    }
    private val PUMP_POOL_DISC_8986 = byteArrayOf(241.toByte(), 154.toByte(), 109, 4, 17, 177.toByte(), 109, 188.toByte())
    private const val VIRTUAL_QUOTE_OFFSET_8986 = 245
    private val poolAccountVirtual8986 = AtomicLong(0)
    private val statePricePublished8986 = AtomicLong(0)
    fun line8986(): String = "chainReprice8986[pumpSwapPoolAccountVirtualQuote=${poolAccountVirtual8986.get()} statePricePublished=${statePricePublished8986.get()} " +
        "rule=a PumpSwap vault read carries its pool account (virtual_quote_reserves @245, pump_amm IDL) so every read prices on effective reserves; " +
        "a CLMM / Whirlpool / DLMM pool's decoded state price is written as the coin's price (CHAIN rank, the read's time)]"

    /**
     * V5.0.8418 — venues whose spot price is decoded from the pool account (CLMM sqrt, Whirlpool sqrt, DLMM bin).
     * V5.0.9130 — and Meteora DAMM v2 (sqrt_price @456) and Meteora DBC (sqrt_price @280): 1 Dec 01:45, lost hour marks
     * {noSource 7, late 58}, 47 of them venue OTHER — coins whose pool the chain rung read as depth only or not at all.
     */
    internal fun priceInState8418(owner: String): Boolean =
        owner == RAYDIUM_CLMM_8418 || owner == ORCA_WHIRLPOOL_8418 || owner == METEORA_DLMM_8418 ||
            owner == METEORA_DAMM_V2_8418 || owner == METEORA_DBC_9130

    private val pool: java.util.concurrent.ThreadPoolExecutor by lazy {
        java.util.concurrent.ThreadPoolExecutor(
            2, 2, 30L, TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(32),
            { r -> Thread(r, "onchain-depth-8038").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
        ).also { com.lifecyclebot.util.IdleThreads9728.release(it) }
    }

    private val http: OkHttpClient by lazy {
        com.lifecyclebot.network.SharedHttpClient.builder()
            .connectTimeout(2, TimeUnit.SECONDS).readTimeout(BLOCKING_TIMEOUT_S, TimeUnit.SECONDS)
            .callTimeout(BLOCKING_TIMEOUT_S, TimeUnit.SECONDS).build()
    }

    // V5.0.8359 — pool vault depth is a market read: keyless public nodes first, Helius only behind them (KeylessRpc8359).
    private fun rpc(method: String, params: JSONArray): JSONObject? =
        com.lifecyclebot.network.KeylessRpc8359.post8359(http, method, params, "8038", maxRungs = 3)

    private fun vaultsFor(poolAddr: String): Pair<String, String>? {
        vaultsOf[poolAddr]?.let { return it }
        val res = rpc("getAccountInfo", JSONArray().put(poolAddr).put(JSONObject().put("encoding", "base64").put("commitment", "confirmed"))) ?: return null
        val v = res.optJSONObject("value") ?: run { unsupported[poolAddr] = System.currentTimeMillis(); return null }
        return adoptPool8418(poolAddr, v.optString("owner"), accountData8418(v))
    }

    /** V5.0.8418 — the raw bytes of an account answer encoded base64 (also jsonParsed's fallback for unparsed programs). */
    internal fun accountData8418(acct: JSONObject?): ByteArray? {
        val arr = acct?.optJSONArray("data") ?: return null
        if (arr.optString(1) != "base64") return null
        return try { java.util.Base64.getDecoder().decode(arr.optString(0).orEmpty()) } catch (_: Throwable) { null }
    }

    /** V5.0.8418 — decode a fetched pool account's vault keys (or mark it unsupported, counted by venue). */
    internal fun adoptPool8418(poolAddr: String, owner: String, data: ByteArray?): Pair<String, String>? {
        val keys = data?.let { vaultKeys8038(owner, it) } ?: run {
            unsupported[poolAddr] = System.currentTimeMillis()
            // V5.0.8418 — an unreadable venue's depth is UNKNOWN (never estimated); the diag names the venue.
            unsupportedByVenue8418.computeIfAbsent(venueName8418(owner)) { AtomicLong(0) }.incrementAndGet()
            try { PipelineHealthCollector.labelInc("ONCHAIN_DEPTH_UNKNOWN_VENUE_8418_${venueName8418(owner)}") } catch (_: Throwable) {}
            return null
        }
        vaultsOf[poolAddr] = keys
        poolOwner8418[poolAddr] = owner
        if (vaultsOf.size > 3_000) vaultsOf.keys.take(300).forEach { vaultsOf.remove(it); poolOwner8418.remove(it) }
        return keys
    }

    private fun parsedSide(acct: JSONObject?): Pair<String, Double>? {
        val info = acct?.optJSONObject("data")?.optJSONObject("parsed")?.optJSONObject("info") ?: return null
        val amt = info.optJSONObject("tokenAmount")?.optString("uiAmountString")?.toDoubleOrNull() ?: return null
        return info.optString("mint") to amt
    }

    /** V5.0.9105 — (mint, raw amount / 10^decimals): exact vault units (a Token-2022 scaled-UI multiplier never enters). */
    private fun parsedRaw9105(acct: JSONObject?): Pair<String, Double>? {
        val info = acct?.optJSONObject("data")?.optJSONObject("parsed")?.optJSONObject("info") ?: return null
        val ta = info.optJSONObject("tokenAmount") ?: return null
        val dec = ta.takeIf { it.has("decimals") }?.optInt("decimals", -1)?.takeIf { it in 0..18 } ?: return null
        val raw = ta.optString("amount").toBigDecimalOrNull() ?: return parsedSide(acct)
        return info.optString("mint") to raw.movePointLeft(dec).toDouble()
    }

    private fun parsedDecimals8418(acct: JSONObject?): Int? =
        acct?.optJSONObject("data")?.optJSONObject("parsed")?.optJSONObject("info")?.optJSONObject("tokenAmount")
            ?.takeIf { it.has("decimals") }?.optInt("decimals", -1)?.takeIf { it in 0..18 }

    private fun fetch(mint: String, poolAddrs: List<String>): Read? {
        for (p in poolAddrs.take(2)) {
            val vaults = vaultsFor(p) ?: continue
            // V5.0.8418 — the venue decides how the vaults may be read; vaults without a known owner are re-read.
            val owner8418 = poolOwner8418[p] ?: run { vaultsOf.remove(p); null } ?: continue
            val observedAt = System.currentTimeMillis()
            val keys8418 = JSONArray().apply { readKeys8418(vaults, p, owner8418).forEach { put(it) } }
            val res = rpc("getMultipleAccounts", JSONArray().put(keys8418).put(JSONObject().put("encoding", "jsonParsed").put("commitment", "confirmed")))
            val arr = res?.optJSONArray("value")
            if (arr == null) { failed.incrementAndGet(); continue }
            val outcome8418 = accept8418(mint, p, owner8418, arr.optJSONObject(0), arr.optJSONObject(1), arr.optJSONObject(2), observedAt)
            if (outcome8418 == Accept8418.NOT_COIN_SOL) continue
            return if (outcome8418 == Accept8418.CONSTANT_PRODUCT) reads[mint] else null
        }
        return null
    }

    /** V5.0.8418 — what one answered vault read became. */
    internal enum class Accept8418 { CONSTANT_PRODUCT, CONCENTRATED, NOT_COIN_SOL,
        /** V5.0.9105 — the coin's pool against another asset whose SOL rate is not known yet (asked; read again). */
        QUOTE_UNPRICED_9105,
        /** A virtual reserve from a later observation cannot price these older vault balances. Ask again. */
        OBSERVATION_UNSYNCED_9527 }

    /**
     * V5.0.8418 — accept one answered read of [p] (owner [owner8418]): the two vault accounts and, on a price-in-state
     * venue, the pool account. Shared by the blocking buy-door read and PoolBatch8418.
     */
    internal fun accept8418(mint: String, p: String, owner8418: String, acctA: JSONObject?, acctB: JSONObject?, poolAcct: JSONObject?, observedAt: Long): Accept8418 {
        // Held/background workers and a blocking buy-door read can answer out of order. Guard all publication,
        // including virtual reserves and state prices, before allowing an older response to alter either cache.
        return readOrder9527.accept(mint, observedAt,
            newestAt = { maxOf(reads[mint]?.atMs ?: Long.MIN_VALUE, depthOnlyReads8418[mint]?.atMs ?: Long.MIN_VALUE) },
            superseded = {
                if ((reads[mint]?.atMs ?: Long.MIN_VALUE) >= (depthOnlyReads8418[mint]?.atMs ?: Long.MIN_VALUE))
                    Accept8418.CONSTANT_PRODUCT else Accept8418.CONCENTRATED
            },
            publish = { acceptCurrent9527(mint, p, owner8418, acctA, acctB, poolAcct, observedAt) })
    }

    /**
     * V5.0.9729 — a held coin's pool as its own socket states it (GradTicks8018: both vaults of one swap, already in SOL and on
     * the pool's effective quote). Kept under the same order guard as every answered read, so an older one never replaces it.
     * The held sell value, the peak and the stop read [reads]; they waited for the next request to be answered.
     */
    internal fun noteHeldVaults9729(mint: String, pool: String, quoteSol: Double, baseTokens: Double, vaultSol: Double, atMs: Long): Boolean {
        val read = Read(pool, quoteSol, baseTokens, atMs, vaultSol = vaultSol)
        if (mint.isBlank() || !usableRead(read, 0L, atMs)) return false
        return readOrder9527.accept(mint, atMs, newestAt = { reads[mint]?.atMs ?: Long.MIN_VALUE }, superseded = { false },
            publish = { reads[mint] = read; true })
    }

    private fun acceptCurrent9527(mint: String, p: String, owner8418: String, acctA: JSONObject?, acctB: JSONObject?, poolAcct: JSONObject?, observedAt: Long): Accept8418 {
        // V5.0.9105 — a pool against another priced asset (a paired pump.fun coin's own pool; a tokenized stock's USDC pool):
        //    read in that asset's raw vault units and valued in SOL at its chain rate. A rate not known yet is not a wrong
        //    pool: the read is not kept and the pool is asked again.
        val cross9105 = crossSides9105(mint, parsedRaw9105(acctA), parsedRaw9105(acctB))
        val rate9105 = if (cross9105 == null) Double.NaN else rateFor9105(cross9105.first, p, observedAt)
        if (cross9105 != null && !(rate9105.isFinite() && rate9105 > 0.0)) { crossUnpriced9105.incrementAndGet(); return Accept8418.QUOTE_UNPRICED_9105 }
        val quoteAcct9105 = if (parsedSide(acctA)?.first == mint) acctB else acctA
        val sides = sides8038(mint, parsedSide(acctA), parsedSide(acctB)) ?: cross9105?.let { it.second * rate9105 to it.third }
        if (sides == null) {
            unsupported[p] = System.currentTimeMillis()
            unsupportedByVenue8418.computeIfAbsent(venueName8418(owner8418) + "_NOT_COIN_SOL") { AtomicLong(0) }.incrementAndGet()
            return Accept8418.NOT_COIN_SOL
        }
        // V5.0.8986 — the pool account read with these vaults names its virtual quote reserves now (not only a heard swap).
        // V5.0.9527 — keep that same-response value even when the shared cache already contains a newer swap event.
        val sameResponseVirtual9527 = if (owner8418 == PUMP_AMM) try {
            accountData8418(poolAcct)?.let { pumpVirtualQuote8986(it) }?.toDouble()?.also {
                com.lifecyclebot.network.PoolVirtualQuote8952.note8952(p, it, observedAt)
                poolAccountVirtual8986.incrementAndGet()
            }
        } catch (_: Throwable) { null } else null
        val virtualRead9527 = if (owner8418 == PUMP_AMM)
            com.lifecyclebot.network.PoolVirtualQuote8952.quoteForRead9527(p, sameResponseVirtual9527, observedAt)
                ?: return Accept8418.OBSERVATION_UNSYNCED_9527
            else null
        // V5.0.8952 — a PumpSwap pool prices on its effective quote (vault + virtual_quote_reserves, pump.fun 21 Jul 2026)
        val quoteSol8952 = if (owner8418 == PUMP_AMM && cross9105 != null) {
            // V5.0.9105 — the pool's virtual quote reserves are raw units of its own quote mint
            val dec = parsedDecimals8418(quoteAcct9105)
            val units = if (dec == null || virtualRead9527 == null) null
                else com.lifecyclebot.network.PoolVirtualQuote8952.effectiveRead9527(cross9105.second, virtualRead9527, dec)
            if (units == null) {
                unsupportedByVenue8418.computeIfAbsent("PUMP_AMM_EFFECTIVE_QUOTE_NONPOSITIVE_8952") { AtomicLong(0) }.incrementAndGet()
                return Accept8418.NOT_COIN_SOL
            }
            units * rate9105
        } else if (owner8418 == PUMP_AMM) virtualRead9527?.let {
            com.lifecyclebot.network.PoolVirtualQuote8952.effectiveRead9527(sides.first, it, 9)
        } ?: run {
            unsupportedByVenue8418.computeIfAbsent("PUMP_AMM_EFFECTIVE_QUOTE_NONPOSITIVE_8952") { AtomicLong(0) }.incrementAndGet()
            return Accept8418.NOT_COIN_SOL
        } else sides.first
        val read = Read(p, quoteSol8952, sides.second, observedAt, vaultSol = sides.first)
        if (cross9105 != null) crossReads9105.incrementAndGet()
        if (concentrated8418(owner8418)) {
            // V5.0.8418 — the spot price from pool state (layout-proved; tagged with its source), never the vault ratio.
            if (priceInState8418(owner8418)) recordStatePrice8418(mint, p, owner8418, acctA, acctB, poolAcct, observedAt)
            ConcentratedPrice8418.fresh8418(mint, 15_000L, observedAt)
                ?.takeIf { it.pool == p && it.atMs == observedAt }?.let {
                    RugChainEvidence8957.record(mint, p, it.solPerCoin, sides.first, observedAt)
                    // V5.0.8986 — the pool's own decoded state price (sqrt price / active bin, layout-proved) is the coin's price
                    try {
                        if (ChainPrice8963.publish8963(mint, it.solPerCoin * priceConversion9067(), ChainPrice8963.STATE_SOURCE_8986 + venueName8418(owner8418), observedAt, pool = p))
                            statePricePublished8986.incrementAndGet()
                    } catch (_: Throwable) {}
                }
            // V5.0.8418 — depth only: kept apart from [reads] so no price check or constant-product sell-out reads it.
            depthOnlyReads8418[mint] = read
            if (depthOnlyReads8418.size > 3_000) depthOnlyReads8418.entries.sortedBy { it.value.atMs }.take(300).forEach { depthOnlyReads8418.remove(it.key, it.value) }
            CandidateAdmission8136.evidenceArrived8252(mint, setOf("liq", "liquidity"), read.atMs)
            try { com.lifecyclebot.engine.HydrationReeval8343.onDepthRead8343(mint, depthUsd8038(read.depthSol9628, solUsd()), read.atMs) } catch (_: Throwable) {}
            fetched.incrementAndGet()
            try { PipelineHealthCollector.labelInc("ONCHAIN_DEPTH_CONCENTRATED_READ_8418_${venueName8418(owner8418)}") } catch (_: Throwable) {}
            ChainConfirm8950.marketObserved8959(mint, observedAt)
            return Accept8418.CONCENTRATED
        }
        reads[mint] = read
        // V5.0.8963 — a constant-product vault read is the pool's price: written when newer than the coin's (ChainPrice8963)
        if (owner8418 == PUMP_AMM && virtualRead9527?.known != true) {
            unsupportedByVenue8418.computeIfAbsent("PUMP_AMM_PRICE_AWAITS_VIRTUAL_QUOTE_8963") { AtomicLong(0) }.incrementAndGet()
        } else if (owner8418 == PUMP_AMM || com.lifecyclebot.network.GradTicks8018.vaultRatioPrices8419(owner8418)) try {
            ChainPrice8963.publish8963(mint, priceUsd8038(read.quoteSol, read.baseTokens, priceConversion9067()),
                ChainPrice8963.VAULT_SOURCE_8963 + venueName8418(owner8418), observedAt, pool = p)
        } catch (_: Throwable) {}
        // Price uses the pool's effective reserves; liquidity removal uses the actual SOL vault, not virtual reserves.
        RugChainEvidence8957.record(mint, p, read.quoteSol / read.baseTokens, sides.first, observedAt)
        CandidateAdmission8136.evidenceArrived8252(mint, setOf("liq", "liquidity"), read.atMs)
        try { com.lifecyclebot.engine.HydrationReeval8343.onDepthRead8343(mint, depthUsd8038(read.depthSol9628, solUsd()), read.atMs) } catch (_: Throwable) {}  // V5.0.8343 — the vault answer ends a liquidity deferral
        if (reads.size > 3_000) reads.entries.sortedBy { it.value.atMs }.take(300).forEach { reads.remove(it.key, it.value) }
        fetched.incrementAndGet()
        ChainConfirm8950.marketObserved8959(mint, observedAt)
        return Accept8418.CONSTANT_PRODUCT
    }

    /** V5.0.8418 — decode and record the concentrated pool's spot price (ConcentratedPrice8418) from this same read. */
    private fun recordStatePrice8418(mint: String, pool: String, owner: String, acctA: JSONObject?, acctB: JSONObject?, poolAcct: JSONObject?, atMs: Long) {
        try {
            val data = accountData8418(poolAcct) ?: return
            val sideA = parsedSide(acctA) ?: return
            val decA = parsedDecimals8418(acctA) ?: return
            val decB = parsedDecimals8418(acctB) ?: return
            val coinIsA = sideA.first == mint
            // V5.0.9105 — the pool's other mint is its reference: wSOL as before, else the asset's own SOL rate converts
            val ref9105 = (if (coinIsA) parsedSide(acctB)?.first else sideA.first)?.takeIf { it.isNotBlank() } ?: return
            val unit9105 = if (ref9105 == WSOL) 1.0 else rateFor9105(ref9105, pool, atMs)
            if (!(unit9105.isFinite() && unit9105 > 0.0)) return
            // V5.0.9130 — [ref9105] is the mint of the pool's own other vault, read in this same call: a DBC quote is proven
            val px = ConcentratedPrice8418.decode8418(owner, data, mint, if (coinIsA) decA else decB, if (coinIsA) decB else decA, ref9105, quoteProven9130 = true)?.let { it * unit9105 } ?: run {
                PipelineHealthCollector.labelInc("ONCHAIN_STATE_PRICE_LAYOUT_UNPROVEN_8418_${venueName8418(owner)}")
                return
            }
            ConcentratedPrice8418.record8418(mint, px, owner, atMs, pool)
            PipelineHealthCollector.labelInc("ONCHAIN_STATE_PRICE_8418_${venueName8418(owner)}")
        } catch (_: Throwable) {}
    }

    /**
     * Executor live buy door: verify [ts]'s pool on chain (cached if fresh, else read now, ~3 s at most) and return
     * the refusal label when the chain contradicts the numbers the bot is buying on, else null.
     */
    // Explicitly enumerated pre-submission data waits. No strategy or hard-risk refusal is recoverable here.
    const val STALE_RESERVES_8385 = "CURVE_RESERVES_STALE_DEFER_8174"
    const val UNVERIFIED_RESERVES_8385 = "CURVE_RESERVES_UNVERIFIED_DEFER_8253"
    const val PRICE_CHAIN_REPRICE_PENDING_8847 = "PRICE_CHAIN_REPRICE_PENDING_8847"
    fun reserveCause8385(reason: String): String? = if (!reason.contains("CURVE_RESERVES_")) null else listOf(STALE_RESERVES_8385, UNVERIFIED_RESERVES_8385)
        .firstOrNull { cause -> reason.split(':').any { it == cause || it == "DEFERRED_$cause" } }
    sealed class Preflight8385 {
        object Ready : Preflight8385()
        data class DataDefer(val reason: String, val mint: String, val observedAfterMs: Long, val accountRequired: Boolean) : Preflight8385()
        data class HardRefusal(val reason: String) : Preflight8385()
    }
    fun classifyPreflight8385(mint: String, reason: String?, nowMs: Long): Preflight8385 = when {
        reason == null -> Preflight8385.Ready
        reserveCause8385(reason) != null -> Preflight8385.DataDefer(reason, mint, nowMs, reason == UNVERIFIED_RESERVES_8385)
        reason == PRICE_CHAIN_REPRICE_PENDING_8847 -> Preflight8385.DataDefer(reason, mint, nowMs, false)
        else -> Preflight8385.HardRefusal(reason)
    }

    /** Wait for independent fresh prices rather than hard-failing a buy on an old/mismatched pool observation. */
    private fun priceReverify8847(ts: TokenState, proof: PriceProof8847, nowMs: Long): String {
        try {
            request8038(ts, PRICE_SYNC_MAX_MS_8847)
            CandidateMarkFresh8094.ensureFresh8094(ts, nowMs)
            PipelineHealthCollector.labelInc("LIVE_BUY_PRICE_REVERIFY_8847_${proof.name}")
            com.lifecyclebot.engine.ForensicLogger.lifecycle("PRICE_CHAIN_REPRICE_PENDING_8847",
                "mint=${ts.mint.take(10)} sym=${ts.symbol} reason=${proof.name} markAt=${ts.lastPriceUpdate} ageMs=${nowMs - ts.lastPriceUpdate} pool=${ts.lastPricePoolAddr.take(8)} action=refresh_then_retry_same_ticket")
        } catch (_: Throwable) {}
        return PRICE_CHAIN_REPRICE_PENDING_8847
    }

    fun buyRefusal8038(ts: TokenState, nowMs: Long = System.currentTimeMillis()): String? {
        // V5.0.8046 — owner: "these are all ... shit buys": DOGO, Gawkbot, BUNKER bought at pump.fun's creation cap with
        // $1-2 real in the curve. An active curve whose buyers have put in under [MIN_CURVE_REAL_SOL_8046] is refused;
        // an unknown curve on a pump mint is read from the chain first.
        val pumpLike = curveReadable8252(ts.mint)
        if (pumpLike && (try { CurveReserves7951.realSolIfActive8046(ts.mint) } catch (_: Throwable) { null }) == null) {
            try { needCurve8039(ts.mint, nowMs, approved8385 = true) } catch (_: Throwable) {}
        }
        var curveReal8046 = try { CurveReserves7951.realSolIfActive8046(ts.mint) } catch (_: Throwable) { null }
        if (pumpLike && curveReal8046 == null && !com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(ts.mint))
            return UNVERIFIED_RESERVES_8385
        // Revalidate an old create/trade reserve before live buy. Formula-implied liquidity
        // is provisional discovery evidence, never confirmed chain depth.
        val observedAt8174 = if (curveReal8046 != null) try { CurveReserves7951.readingAtMs8173(ts.mint) } catch (_: Throwable) { null } else null
        if (observedAt8174 != null && !LaunchCohort8173.reserveFresh8174(observedAt8174, nowMs)) {
            try { needCurve8039(ts.mint, nowMs, approved8385 = true) } catch (_: Throwable) {}
            // V5.0.8476 — the approved buy reads the curve account NOW (one bounded getMultipleAccounts on the RPC ladder,
            // written to CurveReserves7951 by the fan-out) instead of deferring to a refresh queue that drains at most once
            // every 10 s: 8471 MOONSHOT lost 2 tickets as CURVE_RESERVES_STALE_DEFER_8174_RETRY_EXPIRED while the coin traded.
            try {
                com.lifecyclebot.network.ParallelMarkFanout7088.curvePrices7392(listOf(ts.mint), latencyCritical8527 = true)
                PipelineHealthCollector.labelInc("CURVE_RESERVES_INLINE_READ_8476")
            } catch (_: Throwable) {}
            val refreshedAt8174 = try { CurveReserves7951.readingAtMs8173(ts.mint) } catch (_: Throwable) { null }
            if (!LaunchCohort8173.reserveFresh8174(refreshedAt8174, System.currentTimeMillis())) {
                try { needCurve8039(ts.mint, nowMs) } catch (_: Throwable) {}
                try { PipelineHealthCollector.labelInc("CURVE_RESERVES_STALE_DEFER_8174") } catch (_: Throwable) {}
                return "CURVE_RESERVES_STALE_DEFER_8174"
            }
            curveReal8046 = try { CurveReserves7951.realSolIfActive8046(ts.mint) } catch (_: Throwable) { null }
        }
        // A fresh create frame can still describe the opening curve while another venue is now active.
        // Re-read the account before binding a negative reserve verdict; unknown is not "nobody bought".
        val fire9010 = amountAnswered9260(ts.mint, nowMs, curveReal8046)   // V5.0.9010 fire; V5.0.9260 — or an open curve trading now
        if (fire9010 && curveNobodyBought8046(curveReal8046)) noteFireAnswered9010("BUY_DOOR")
        if (!fire9010 && curveNobodyBought8046(curveReal8046) && CurveReserves7951.accountRealSol8253(ts.mint, nowMs) == null) {
            try { needCurve8039(ts.mint, nowMs, approved8385 = true) } catch (_: Throwable) {}
            val graduated = try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(ts.mint) } catch (_: Throwable) { false }
            curveReal8046 = CurveReserves7951.accountRealSol8253(ts.mint, System.currentTimeMillis())
            if (!graduated && curveReal8046 == null) {
                try { needCurve8039(ts.mint, nowMs) } catch (_: Throwable) {}
                return "CURVE_RESERVES_UNVERIFIED_DEFER_8253"
            }
        }
        if (!fire9010 && curveNobodyBought8046(curveReal8046)) {
            emptyCurveRefused8046.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("LIVE_BUY_REFUSED_CURVE_NOBODY_BOUGHT_8046")
                com.lifecyclebot.engine.ForensicLogger.lifecycle("LIVE_BUY_REFUSED_CURVE_NOBODY_BOUGHT_8046",
                    "mint=${ts.mint.take(10)} sym=${ts.symbol} realSol=${"%.3f".format(curveReal8046 ?: 0.0)} min=$MIN_CURVE_REAL_SOL_8046 cap=${ts.lastMcap.toInt()}")
            } catch (_: Throwable) {}
            return "CURVE_NOBODY_BOUGHT_8046"
        }
        // V5.0.8047 — 5.0.8046 bought PUMPTg at a $3,218 cap (29 SOL at $109.67): a launchpad coin whose mint is not
        // pump-suffixed (LetsBonk, Meteora, un-suffixed pump.fun) skipped the curve check above. Any coin still at a
        // launch curve's opening cap has no buyers behind it, whichever launchpad minted it.
        val capSol8047 = try { EconomicUnitInvariant7061.usdToSol(TrustedMcap8019.mcap8019(ts), solUsd()) } catch (_: Throwable) { Double.NaN }
        if (atLaunchCap8047(capSol8047) && !launchCapStoodDown8094(ts.mint, nowMs) && !fire9010) {
            // V5.0.8252 — the one three-state launch-buyer verdict (same read as earlyLaunchRefusal8048).
            when (launchBuyers8252(curveReal8046)) {
                LaunchBuyers8252.BUYERS_PROVEN -> {
                    try { PipelineHealthCollector.labelInc("AT_LAUNCH_CAP_STOOD_DOWN_CURVE_BUYERS_8252") } catch (_: Throwable) {}
                }
                LaunchBuyers8252.BUYER_EVIDENCE_UNKNOWN -> {
                    // Failed requests do not establish absent buyers. Keep the attempt
                    // non-executable, request the applicable venue, and retain UNKNOWN
                    // so a later observation can be evaluated on its own evidence.
                    try { needDepth8047(ts, nowMs) } catch (_: Throwable) {}
                    try { PipelineHealthCollector.labelInc("LAUNCH_BUYERS_UNKNOWN_DEFER_8252") } catch (_: Throwable) {}
                    return "LAUNCH_BUYERS_UNKNOWN_DEFER_8252"
                }
                LaunchBuyers8252.NO_BUYERS_PROVEN -> {
                    launchCapRefused8047.incrementAndGet()
                    lastRefusal8047 = "LAUNCH_CAP ${ts.symbol} cap=${"%.1f".format(capSol8047)}SOL"
                    try {
                        PipelineHealthCollector.labelInc("LIVE_BUY_REFUSED_AT_LAUNCH_CAP_8047")
                        com.lifecyclebot.engine.ForensicLogger.lifecycle("LIVE_BUY_REFUSED_AT_LAUNCH_CAP_8047",
                            "mint=${ts.mint.take(10)} sym=${ts.symbol} capSol=${"%.1f".format(capSol8047)} min=$LAUNCH_CAP_SOL_8047")
                    } catch (_: Throwable) {}
                    return "AT_LAUNCH_CAP_8047"
                }
            }
        }
        // V5.0.8045 — 5.0.8043: 13 of 16 sized MOONSHOT buys died TOKEN_MAP_INCOMPLETE (liquidity pending) at this door.
        // An unknown depth is read from the chain now (the coin's pump.fun curve, one call), before the token-map check.
        if (!(ts.lastLiquidityUsd > 0.0)) try {
            com.lifecyclebot.network.ParallelMarkFanout7088.curvePrices7392(listOf(ts.mint), latencyCritical8527 = true)
            LiquidityTruth8037.hydrate8037(ts)
            if (ts.lastLiquidityUsd > 0.0) PipelineHealthCollector.labelInc("BUY_DOOR_CURVE_DEPTH_READ_8045")
        } catch (_: Throwable) {}
        val read = fresh(ts.mint, nowMs) ?: pools(ts).takeIf { it.isNotEmpty() }?.let { fetch(ts.mint, it) }
        // The pool RPC above can take seconds. Compare against the clock *after* it returns, not the
        // entry-door timestamp captured before this and the other synchronous hydration work.
        val compareNow8847 = System.currentTimeMillis()
        if (read == null) {
            // V5.0.8418 — a concentrated pool has no constant-product read, but its decoded spot price (pool state,
            // tagged with its source) checks the buy price the same way. Depth-only reads never refuse here.
            val cp8418 = ConcentratedPrice8418.fresh8418(ts.mint, FRESH_MS, nowMs)
            val cpUsd8418 = cp8418?.let { it.solPerCoin * solUsd() } ?: Double.NaN
            if (cp8418 != null && priceCollapsed8038(ts.lastPrice, cpUsd8418)) {
                val proof8847 = priceProof8847(ts.lastPriceUpdate, cp8418.atMs, compareNow8847,
                    ts.lastPricePoolAddr, cp8418.pool)
                if (proof8847 != PriceProof8847.ALIGNED) return priceReverify8847(ts, proof8847, compareNow8847)
                priceCollapsed.incrementAndGet()
                lastRefusal8047 = "PRICE ${ts.symbol} src=${cp8418.source} chainPx=${"%.3g".format(cpUsd8418)} buyPx=${"%.3g".format(ts.lastPrice)}"
                try {
                    PipelineHealthCollector.labelInc("LIVE_BUY_REFUSED_PRICE_COLLAPSED_ONCHAIN_8038")
                    com.lifecyclebot.engine.ForensicLogger.lifecycle("PRICE_COLLAPSED_ONCHAIN_8038",
                        "mint=${ts.mint.take(10)} sym=${ts.symbol} source=${cp8418.source} chainPx=$cpUsd8418 buyPx=${ts.lastPrice}")
                } catch (_: Throwable) {}
                return "PRICE_COLLAPSED_ONCHAIN_8038"
            }
            unverified.incrementAndGet()
            try { PipelineHealthCollector.labelInc("ONCHAIN_POOL_UNVERIFIED_8038") } catch (_: Throwable) {}
            return null
        }
        val sol = solUsd()
        val chainUsd = depthUsd8038(read.depthSol9628, sol)
        val chainPx = priceUsd8038(read.quoteSol, read.baseTokens, sol)
        // What the APIs claimed: the field, unless a chain read already replaced it (then the value it replaced).
        val apiUsd = maxOf(ts.lastLiquidityUsd.takeIf { it.isFinite() && it != chainUsd } ?: 0.0, apiBeforeChain[ts.mint] ?: 0.0,
            ts.tokenMap.liquidityUsd?.takeIf { it.isFinite() } ?: 0.0)
        val proof8847 = priceProof8847(ts.lastPriceUpdate, read.atMs, compareNow8847, ts.lastPricePoolAddr, read.pool)
        if (proof8847 != PriceProof8847.ALIGNED &&
            (priceCollapsed8038(ts.lastPrice, chainPx) || liquidityContradicted8038(apiUsd, chainUsd)))
            return priceReverify8847(ts, proof8847, compareNow8847)
        val why = when {
            proof8847 != PriceProof8847.ALIGNED -> null // never infer a collapse from two different moments or pools
            liquidityContradicted8038(apiUsd, chainUsd) -> { liqContradicted.incrementAndGet(); "LIQUIDITY_CONTRADICTED_ONCHAIN_8038" }
            priceCollapsed8038(ts.lastPrice, chainPx) -> { priceCollapsed.incrementAndGet(); "PRICE_COLLAPSED_ONCHAIN_8038" }
            else -> null
        }
        // V5.0.8047 — the last refusal's numbers, so the diag shows whether the chain or the quote was wrong.
        if (why != null) lastRefusal8047 = "${if (why.startsWith("PRICE")) "PRICE" else "LIQ"} ${ts.symbol} pool=${read.pool.take(6)} " +
            "chainPx=${"%.3g".format(chainPx)} buyPx=${"%.3g".format(ts.lastPrice)} chainLiq=${"%.0f".format(chainUsd)} apiLiq=${"%.0f".format(apiUsd)}"
        if (why == null && proof8847 == PriceProof8847.ALIGNED) {
            verified.incrementAndGet()
            if (chainUsd.isFinite() && chainUsd > 0.0) com.lifecyclebot.engine.HydrationReeval8343.writeTick8345(ts, chainUsd, "CHAIN_VERIFIED_8038", TokenFacts.Rank.CHAIN, read.atMs)  // V5.0.8345
        } else if (why == null) {
            unverified.incrementAndGet()
            request8038(ts, PRICE_SYNC_MAX_MS_8847)
        }
        try {
            PipelineHealthCollector.labelInc(why?.let { "LIVE_BUY_REFUSED_$it" } ?: if (proof8847 == PriceProof8847.ALIGNED) "ONCHAIN_POOL_VERIFIED_8038" else "ONCHAIN_PRICE_UNALIGNED_8847")
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                why ?: "ONCHAIN_POOL_VERIFIED_8038",
                "mint=${ts.mint.take(10)} sym=${ts.symbol} pool=${read.pool.take(8)} poolSol=${"%.2f".format(read.quoteSol)} chainLiq=${"%.0f".format(chainUsd)} apiLiq=${"%.0f".format(apiUsd)} chainPx=$chainPx buyPx=${ts.lastPrice}",
            )
        } catch (_: Throwable) {}
        return why
    }

    // ── V5.0.8039 — curve coins whose depth nobody has read ──
    //
    // 5.0.8038 log: liquidity stillUnknown=1,254 · SHITCOIN NATIVE_LIQ_TOO_LOW=1,162 · EXPRESS 1,154 · V3 ZERO_LIQUIDITY=165.
    // A pump.fun curve's depth is its own account (real SOL reserves); PumpPortal's trade stream (which used to carry
    // them) is refused for an unfunded key, and the batched chain read of curve accounts (ParallelMarkFanout7088
    // .curvePrices7392 -> CurveReserves7951) only ran for held coins and labels. A candidate whose liquidity is unknown
    // is now queued, and one getMultipleAccounts call reads up to 80 queued curves every [CURVE_FLUSH_MS] (a few
    // thousand calls a day). The next decision reads the reserves through TokenMapAuthority.observedLiquidityUsd.
    private const val CURVE_FLUSH_MS = 10_000L
    private const val CURVE_RETRY_MS = 60_000L
    private const val CURVE_BATCH = 40   // V5.0.8062
    private val curveRequested = AtomicLong(0)
    private val curveRead = AtomicLong(0)
    private val curveScheduler8385 = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "AATE-reserve-drain-8385").apply { isDaemon = true }
    }
    private val refresh8385 by lazy {
        CurveRefreshQueue8385(System::currentTimeMillis,
            { delay, run -> try { curveScheduler8385.schedule(run, delay, java.util.concurrent.TimeUnit.MILLISECONDS); true } catch (_: Throwable) { false } },
            { run -> try { pool.execute(run); true } catch (_: Throwable) { false } },
            { batch ->
                curveRequested.addAndGet(batch.size.toLong())
                com.lifecyclebot.network.ParallelMarkFanout7088.curvePrices7392(batch)
                val usable = batch.filter { mint ->
                    val obs = CurveReserves7951.acceptedObservation8385(mint)
                    LaunchCohort8173.reserveFresh8174(obs?.atMs, System.currentTimeMillis()) ||
                        com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint)
                }.toSet()
                curveRead.addAndGet(usable.size.toLong())
                try { PipelineHealthCollector.labelInc("ONCHAIN_CURVE_DEPTH_READ_8039") } catch (_: Throwable) {}
                usable.associateWith { CurveReserves7951.acceptedObservation8385(it)?.atMs ?: System.currentTimeMillis() }
            }, { mint, reason -> com.lifecyclebot.engine.TicketRetry8327.onReserveTimeout8385(mint, reason) })
    }

    /** Pure: may [mint] be asked for again ([lastAskedMs] = last read, 0 = never)? */
    fun curveDue8039(lastAskedMs: Long, nowMs: Long): Boolean = lastAskedMs <= 0L || nowMs - lastAskedMs >= CURVE_RETRY_MS

    // V5.0.8047 — 5.0.8046: curves asked=884 read=52 while liquidity stillUnknown=971. Graduated coins and coins on
    // other venues have no curve to read (the batch skips them), so their depth stayed unknown. A coin with a pool
    // address now gets that pool's vaults read (throttled per mint like the curve queue).
    private val poolAsked8047 = ConcurrentHashMap<String, Long>()
    private val poolDepthAsked8047 = AtomicLong(0)

    /** LiquidityTruth8037: [ts]'s depth is unknown — read its curve and, when it names a pool, the pool's vaults. */
    fun needDepth8047(ts: TokenState, nowMs: Long = System.currentTimeMillis(), decisionPing8959: Boolean = false) {
        val mint = ts.mint
        if (mint.isBlank()) return
        val graduated = try { com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(mint) } catch (_: Throwable) { false }
        // V5.0.8062 — only coins that can have a pump.fun curve are queued: every other mint was a wasted key (NO_ACCOUNT).
        val curveCoin = com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) ||
            (try { com.lifecyclebot.network.PumpCurveKeys7269.keyFor(mint) } catch (_: Throwable) { null }) != null ||
            (try { CurveReserves7951.known7951(mint) } catch (_: Throwable) { false })
        if (!graduated && curveCoin) needCurve8039(mint, nowMs)
        if (!decisionPing8959 && !curveDue8039(poolAsked8047[mint] ?: 0L, nowMs)) return
        if (pools(ts).isEmpty()) {
            // V5.0.8489 — a non-pump coin with no known pool: one batched pair read (30 mints a call) names its SOL pool.
            if (!curveCoin) try { com.lifecyclebot.engine.DexBatchLane8287.enqueue8287(mint) } catch (_: Throwable) {}
            if (decisionPing8959 && !curveCoin) try { PipelineHealthCollector.labelInc("CHAIN_REPRICE_NO_KNOWN_POOL_8986") } catch (_: Throwable) {}   // V5.0.8986 — counted: a decision's price with no pool to read
            return
        }
        poolAsked8047[mint] = nowMs
        if (poolAsked8047.size > 6_000) poolAsked8047.entries.removeIf { nowMs - it.value > 10 * CURVE_RETRY_MS }
        poolDepthAsked8047.incrementAndGet()
        request8038(ts, if (decisionPing8959) PRICE_SYNC_MAX_MS_8847 else FRESH_MS)
    }

    /** LiquidityTruth8037: [mint]'s depth is unknown — read its curve from the chain in the next batch. Returns immediately. */
    fun needCurve8039(mint: String, nowMs: Long = System.currentTimeMillis(), approved8385: Boolean = false) {
        if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) return
        refresh8385.request(mint, approved8385, nowMs)
    }

    /** V5.0.8046 — SOL other buyers must have put into a curve before live money joins (a dev buy alone is not a market). */
    internal const val MIN_CURVE_REAL_SOL_8046 = 3.0
    private val emptyCurveRefused8046 = AtomicLong(0)

    /** Pure: an active curve's real SOL is known and below the floor. Unknown is not judged here. */
    fun curveNobodyBought8046(realSol: Double?): Boolean = realSol != null && realSol.isFinite() && realSol < MIN_CURVE_REAL_SOL_8046

    /**
     * V5.0.9010 §THE_AMOUNT_IN_A_CURVE_IS_A_SELECTION_RULE_AND_A_PROVEN_LAUNCH_FIRE_ANSWERS_IT — owner, 25 Nov 19:18, on the
     * audit of every export in the chat: "go fix these not patch". The launch-hour paths (4,344 pump.fun launches, 22-25
     * Nov; decision 20 s after birth, fill one bar later, 3 % cost and 3 % slip, stop 35 %, 45 % trail past +100 %):
     *
     *   curve under [MIN_CURVE_REAL_SOL_8046] SOL   n 754  +19.4 +- 6.2 %  without the best three +11.5 %, without the best
     *                                               1 % +5.3 %, halves +24.6 / +12.7 %, every day positive (+30, +8, +7,
     *                                               +35 %), 26 % lose 30 %+, 2.3 % make 5x; held the whole hour +16.3 %
     *   curve at or over it (what this door asks)   n 590  +7.6 +- 7.3 %   without the best three -1.0 %, without the best
     *                                               1 % -5.2 %, halves -2.2 / +16.2 %, median -27 %, 47 % lose 30 %+
     *
     * A curve nobody has bought into cannot fall under its opening price (there is nobody above the buyer to sell), so the
     * usual result there is the cost of the round trip (median -6 %) and the tail is the coin being found; a curve already
     * holding 3+ SOL has sellers above every new buyer. This door's own history says the same twice: 8094 (AT_LAUNCH_CAP n92
     * +67.5 %, 9 % runners; VEILDOGE +23,804 %) and 8252 (the session's only two 20x runners refused at the launch cap)
     * each stood the cap proxy down and kept the amount binding. The phone's record of what 8046 refuses with no other
     * evidence (n86, -34 % an hour later, 5 % winners) is why the rule stays: a coin met at any age with an empty curve and
     * nobody printing is dead. What separates the two is whether the launch is trading NOW, and that is what a launch fire is
     * (LaunchSniper8748: a signal the phone's own replay proved on its stored launch paths, turned on by this coin's own
     * prints, live only for its graded window). So where a live armed fire carries the coin, the amount (8046) and the cap
     * proxy (8047) are answered by it; everywhere else both bind exactly as before. The amount is not a custody or an
     * exit-capacity fact either (a bonding curve always holds the SOL of every token it has sold, the buyer's own included),
     * so the same answer serves the three places that borrowed the amount for those: [curveAmountOk9010].
     */
    fun launchFireAnswers9010(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        mint.isNotBlank() && (try { LaunchSniper8748.armedWindow8824(mint, nowMs) } catch (_: Throwable) { false })

    // ── V5.0.9260 §AN_OPEN_CURVE_THAT_IS_TRADING_NOW_IS_A_MARKET ─────────────────────────────────────────────────────────
    // Owner, 4 Dec 19:35 ("both": the lane floors and the memory crash). 5.0.9244's missed runners: 26 of 151 refused
    // NATIVE_LANE_LIQ_BELOW_FLOOR, e.g. GROKTIMUS C7j3 (+1,741 %) judged 20 s after birth with $9 in the curve, 8G9M (+302 %)
    // 3.3 s after birth with $2.49 — the 0.5 SOL curve amount (8319) the lane floor and the LP-custody proof borrow, and the
    // 3 SOL "nobody bought" door (8046), both answered only by an armed launch fire (9010). 9010's own measurement: what
    // separates the launches is whether the coin is trading NOW. Measured on the launch tape (57,077 launches 22 Nov - 4 Dec,
    // decision moments 10 s .. 5 min, every coin included — those that never traded again too; fill one bar later, stop
    // 15 %, trail 15 % from +25 %, a 10 s reaction delay, 3 % cost; one decision per coin):
    //   real SOL < 0.5 and 3+ prints in the last minute     n18,627  +3.71 +- 0.80 %  12 of 13 days positive
    //   real SOL 0.5 .. 3 and 3+ prints                      n 8,068  -1.11 +- 0.64 %   3 of 13
    //   real SOL >= 3 (what passes today)                    n28,646  +1.35 +- 0.65 %   9 of 13
    //   real SOL < 0.5 and no print in the last minute       n24,550  -2.55 +- 0.11 %   0 of 13
    // So an active curve still at its opening (under [OPEN_CURVE_MAX_REAL_SOL_9260]) with [TRADING_NOW_PRINTS_9260]+ prints
    // in the last [TRADING_NOW_WINDOW_MS_9260] on its own tape answers the amount and the opening-cap proxy, as a launch fire
    // does; a quiet empty curve and the 0.5 .. 3 SOL band are refused exactly as before.
    internal const val OPEN_CURVE_MAX_REAL_SOL_9260 = 0.5
    internal const val TRADING_NOW_PRINTS_9260 = 3
    internal const val TRADING_NOW_WINDOW_MS_9260 = 60_000L

    /** Pure (V5.0.9260): an active curve at its opening ([realSol] under 0.5) with [prints] (last minute) of 3 or more. */
    fun openCurveTrading9260(realSol: Double?, prints: Int): Boolean =
        realSol != null && realSol.isFinite() && realSol >= 0.0 && realSol < OPEN_CURVE_MAX_REAL_SOL_9260 && prints >= TRADING_NOW_PRINTS_9260

    private val openCurveAnswered9260 = AtomicLong(0)

    /**
     * V5.0.9260 — the curve amount (and the opening-cap proxy) is answered for [mint]: a live armed launch fire (9010), or the
     * coin's own read — an open curve trading now ([openCurveTrading9260]). [realSol]: the caller's reading, else the curve's.
     */
    fun amountAnswered9260(mint: String, nowMs: Long = System.currentTimeMillis(), realSol: Double? = null): Boolean {
        if (launchFireAnswers9010(mint, nowMs)) return true
        val real = realSol ?: (try { CurveReserves7951.realSolIfActive8046(mint, nowMs) } catch (_: Throwable) { null })
        if (real == null || !(real < OPEN_CURVE_MAX_REAL_SOL_9260)) return false
        val prints = try { com.lifecyclebot.network.HeliusCurveTape8354.recentPrints9260(mint, nowMs, TRADING_NOW_WINDOW_MS_9260) } catch (_: Throwable) { 0 }
        val ok = openCurveTrading9260(real, prints)
        if (ok) { openCurveAnswered9260.incrementAndGet(); try { PipelineHealthCollector.labelInc("CURVE_AMOUNT_ANSWERED_OPEN_CURVE_TRADING_9260") } catch (_: Throwable) {} }
        return ok
    }

    fun openCurveLine9260(): String = "openCurveTrading9260{answered=${openCurveAnswered9260.get()} rule=an active pump.fun curve under " +
        "0.5 real SOL with 3+ prints in the last minute answers the curve amount and the opening-cap proxy (a quiet empty curve and " +
        "the 0.5-3 SOL band do not)}"

    /** Pure (V5.0.9010): a curve reading [realSol] meets the amount bar [minSol], or a live launch fire answers the amount. Unknown never passes. */
    fun curveAmountOk9010(realSol: Double?, minSol: Double, fireAnswers: Boolean): Boolean =
        realSol != null && realSol.isFinite() && realSol >= 0.0 && (realSol >= minSol || fireAnswers)

    private val fireAnswered9010 = AtomicLong(0)
    /** V5.0.9010 status: how often a live launch fire answered the curve amount / the launch-cap proxy at the buy door or the early gate. */
    fun fireAnsweredLine9010(): String = "curveAmountAnsweredByFire9010=${fireAnswered9010.get()}"
    private fun noteFireAnswered9010(site: String) {
        fireAnswered9010.incrementAndGet()
        try { PipelineHealthCollector.labelInc("CURVE_AMOUNT_ANSWERED_BY_LAUNCH_FIRE_9010_$site") } catch (_: Throwable) {}
    }

    /**
     * V5.0.8047 — a launch curve opens near 28 SOL of cap (pump.fun: 30 virtual SOL over 1.073B virtual tokens, 1B
     * supply) and reaches ~34 SOL once buyers have put in 3 SOL. A coin capped under this has no market behind it.
     */
    private const val LAUNCH_CAP_SOL_8047 = 34.0
    private val launchCapRefused8047 = AtomicLong(0)
    @Volatile private var lastRefusal8047 = "-"

    private val earlyRefused8048 = AtomicLong(0)

    /**
     * V5.0.8048 — LiveEdgeGate7877 (before the FDG, sizing and a ticket): the same two dead-launch refusals as the buy
     * door, on what is already known (no RPC). 5.0.8046: 28 buys reached the door only to die CURVE_NOBODY_BOUGHT /
     * launch cap after being sealed and sized, crowding the lane's tickets (SHITCOIN 35 tickets -> 2 executions).
     */
    fun earlyLaunchRefusal8048(ts: TokenState, nowMs: Long = System.currentTimeMillis()): String? {
        val real = try { CurveReserves7951.accountRealSol8253(ts.mint, nowMs) } catch (_: Throwable) { null }
        // V5.0.9010 — a live armed launch fire answers the amount and the cap proxy here as at the buy door
        if (amountAnswered9260(ts.mint, nowMs, real)) { if (curveNobodyBought8046(real)) noteFireAnswered9010("EARLY_GATE"); return null }   // V5.0.9260
        val why = when {
            curveNobodyBought8046(real) -> "CURVE_NOBODY_BOUGHT_8046"
            atLaunchCap8047(try { EconomicUnitInvariant7061.usdToSol(TrustedMcap8019.mcap8019(ts), solUsd()) } catch (_: Throwable) { Double.NaN }) -> {
                // V5.0.8094 — the launch-cap rule stands down where its own ladder replays prove it refuses runners
                // (4abd6b13a: AT_LAUNCH_CAP n92 +67.5% run9; VEILDOGE +23,804%, PentAGI +1,605%, WAIT +1,263% missed). Real
                // buyers must be in the curve (CURVE_NOBODY_BOUGHT above stays binding) and every later gate still runs.
                if (launchCapStoodDown8094(ts.mint, nowMs)) return null
                // V5.0.8252 — one three-state verdict with the buy door: proven buyers stand the proxy down; an unread
                // readable curve is UNKNOWN (the chain is asked, the door decides on the reading), never a refusal here.
                when (launchBuyers8252(real)) {
                    LaunchBuyers8252.BUYERS_PROVEN -> return null
                    LaunchBuyers8252.BUYER_EVIDENCE_UNKNOWN -> {
                        try { needDepth8047(ts, nowMs) } catch (_: Throwable) {}
                        try { PipelineHealthCollector.labelInc("LAUNCH_BUYERS_UNKNOWN_EARLY_READ_REQUESTED_8252") } catch (_: Throwable) {}
                        return null
                    }
                    LaunchBuyers8252.NO_BUYERS_PROVEN -> "AT_LAUNCH_CAP_8047"
                }
            }
            else -> return null
        }
        earlyRefused8048.incrementAndGet()
        try { PipelineHealthCollector.labelInc("LIVE_EDGE_EARLY_${why}") } catch (_: Throwable) {}
        return why
    }

    /**
     * V5.0.8252 §LAUNCH_BUYERS — the one launch-buyer verdict, read identically at the early gate and the buy door.
     * BUYERS_PROVEN: a current curve reading states [MIN_CURVE_REAL_SOL_8046]+ real SOL from buyers. NO_BUYERS_PROVEN: a
     * valid nonnegative reading states less (CURVE_NOBODY_BOUGHT_8046 territory).
     * Missing, invalid or unsupported observations stay UNKNOWN regardless of retry count.
     * Market cap and provider capability are not observations of actual buyers.
     */
    enum class LaunchBuyers8252 { BUYERS_PROVEN, NO_BUYERS_PROVEN, BUYER_EVIDENCE_UNKNOWN }

    fun launchBuyers8252(curveRealSol: Double?): LaunchBuyers8252 = when {
        curveBuyersProven8252(curveRealSol) -> LaunchBuyers8252.BUYERS_PROVEN
        curveRealSol != null && curveRealSol.isFinite() && curveRealSol >= 0.0 -> LaunchBuyers8252.NO_BUYERS_PROVEN
        else -> LaunchBuyers8252.BUYER_EVIDENCE_UNKNOWN
    }

    /** A curve the bot can read on chain: a pump-suffixed mint or a known pump curve key. */
    fun curveReadable8252(mint: String): Boolean = com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) ||
        (try { com.lifecyclebot.network.PumpCurveKeys7269.keyFor(mint) } catch (_: Throwable) { null }) != null

    private val launchCapStoodDownAt8094 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val STAND_DOWN_TTL_MS_8094 = 10L * 60_000L

    /** V5.0.8094 — LiveEdgeGate7877, before the early refusal: record a stand-down when the rule is tail-proven here. */
    fun standDownIfTailProven8094(ts: TokenState, lane: String, nowMs: Long = System.currentTimeMillis()) {
        if (lane.isBlank() || !atLaunchCap8047(try { EconomicUnitInvariant7061.usdToSol(TrustedMcap8019.mcap8019(ts), solUsd()) } catch (_: Throwable) { Double.NaN })) return
        if (!(try { TailHunter7996.refusalTailProven8094(ts, lane, "AT_LAUNCH_CAP_8047", nowMs) } catch (_: Throwable) { false })) return
        launchCapStoodDownAt8094[ts.mint] = nowMs
        if (launchCapStoodDownAt8094.size > 2_000) launchCapStoodDownAt8094.entries.removeIf { nowMs - it.value > STAND_DOWN_TTL_MS_8094 }
        try { PipelineHealthCollector.labelInc("AT_LAUNCH_CAP_STOOD_DOWN_TAIL_PROVEN_8094") } catch (_: Throwable) {}
    }

    /** V5.0.8094 — the edge gate stood the launch-cap rule down for this mint (tail-proven) within the last 10 minutes. */
    fun launchCapStoodDown8094(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        launchCapStoodDownAt8094[mint]?.let { nowMs - it in 0L..STAND_DOWN_TTL_MS_8094 } == true

    /** Pure: the coin's cap in SOL is known and still at a launch curve's opening level. */
    fun atLaunchCap8047(capSol: Double): Boolean = capSol.isFinite() && capSol > 0.0 && capSol < LAUNCH_CAP_SOL_8047

    /**
     * V5.0.8252 — 5.0.8251: the session's only two 20x runners (MF +2,201%, hllwn +2,343%) were refused AT_LAUNCH_CAP_8047
     * (runners>=+400%: caught=0 missed=2). The launch-cap rule is a PROXY for "no buyers behind it", written for coins
     * whose curve the bot cannot read; its cap is the API's trusted mcap, which lags a curve being bought right now.
     * When the chain reading of the same curve is fresh and states [MIN_CURVE_REAL_SOL_8046]+ real SOL from buyers, the
     * question the proxy asks is already answered by the account itself: the proxy stands down. CURVE_NOBODY_BOUGHT_8046
     * (the direct measurement) stays binding, as does every later gate (depth, route, quote, economics, sizing).
     */
    fun curveBuyersProven8252(realSol: Double?): Boolean = realSol != null && realSol.isFinite() && realSol >= MIN_CURVE_REAL_SOL_8046

    fun statusLine(): String =
        "emptyCurveRefused=${emptyCurveRefused8046.get()} launchCapRefused=${launchCapRefused8047.get()} earlyRefused8048=${earlyRefused8048.get()} last=[$lastRefusal8047] " +
            "poolDepthAsked=${poolDepthAsked8047.get()} curves[asked=${curveRequested.get()} read=${curveRead.get()} queued=${refresh8385.size}] verified=${verified.get()} unverified=${unverified.get()} refused[liquidity=${liqContradicted.get()} price=${priceCollapsed.get()}] " +
            "reads=${fetched.get()} failed=${failed.get()} pools=${vaultsOf.size} unsupportedPools=${unsupported.size} " +
            "${com.lifecyclebot.network.PoolVirtualQuote8952.statusLine8952()} statePrices8418=${ConcentratedPrice8418.size8418()} batch8418[${PoolBatch8418.statusLine8418()}] unsupportedByVenue8418={${unsupportedByVenue8418.entries.sortedByDescending { it.value.get() }.take(8).joinToString(",") { "${it.key}=${it.value.get()}" }}} depthOnly8418=${depthOnlyReads8418.size} " +
            "venues=PumpSwap,RaydiumV4,RaydiumCPMM,RaydiumCLMM(depth),MeteoraDLMM(depth),MeteoraDAMMv2(depth),OrcaWhirlpool(depth) unknownDepth=MeteoraDAMMv1,other rule=refuse when API depth >=${CONTRADICTION_MULT_8038.toInt()}x chain or chain price ${(PRICE_DROP_TOLERANCE_8038 * 100).toInt()}%+ under the buy price"
}

/** Queue implementation owned by OnChainDepth8038. Wire pacing is unchanged; failed admission never consumes a wire slot. */
internal class CurveRefreshQueue8385(
    private val clock: () -> Long,
    private val schedule: (Long, Runnable) -> Boolean,
    private val execute: (Runnable) -> Boolean,
    private val fetch: (List<String>) -> Map<String, Long>,
    private val expired: (String, String) -> Unit = { _, _ -> },
) {
    private data class Work(val mint: String, val firstMs: Long, var priority: Boolean, var attempts: Int = 0)
    private val pending = LinkedHashMap<String, Work>()
    private val successfullyObservedAt = LinkedHashMap<String, Long>()
    private var attemptedAt = 0L
    private var scheduled = false
    private var active = false
    val size: Int get() = synchronized(this) { pending.size }
    fun request(mint: String, approved: Boolean, nowMs: Long = clock()) = synchronized(this) {
        if (mint.isBlank()) return@synchronized
        val prior = pending[mint]
        if (prior != null) { prior.priority = prior.priority || approved; return@synchronized }
        if (!approved && successfullyObservedAt[mint]?.let { nowMs - it in 0L until 60_000L } == true) return@synchronized
        if (pending.size >= 2_000) return@synchronized
        pending[mint] = Work(mint, nowMs, approved)
        arm(0L)
    }
    private fun arm(delay: Long) {
        if (scheduled || active || pending.isEmpty()) return
        scheduled = true
        if (!schedule(delay.coerceAtLeast(0L), Runnable { drain() })) scheduled = false
    }
    private fun drain() {
        val batch = synchronized(this) {
            scheduled = false
            val now = clock()
            val ended = pending.values.filter { now - it.firstMs >= 90_000L || it.attempts >= 4 }
            ended.forEach { w ->
                pending.remove(w.mint)
                expired(w.mint, if (w.attempts >= 4) "CURVE_REFRESH_RETRY_BUDGET_8385" else "CURVE_REFRESH_TIMEOUT_8385")
            }
            if (pending.isEmpty() || active) return
            if (attemptedAt > 0L && now - attemptedAt < 10_000L) { arm(10_000L - (now - attemptedAt)); return }
            active = true
            pending.values.sortedWith(compareByDescending<Work> { it.priority }.thenBy { it.firstMs }).take(40)
        }
        val accepted = try { execute(Runnable {
            synchronized(this) { attemptedAt = clock(); batch.forEach { it.attempts++ } }
            val usable = try { fetch(batch.map { it.mint }) } catch (_: Throwable) { emptyMap() }
            synchronized(this) {
                val now = clock()
                usable.forEach { (mint, observedAt) ->
                    if (batch.any { it.mint == mint } && LaunchCohort8173.reserveFresh8174(observedAt, now)) {
                        pending.remove(mint); successfullyObservedAt[mint] = observedAt
                    }
                }
                while (successfullyObservedAt.size > 6_000) successfullyObservedAt.remove(successfullyObservedAt.keys.first())
                active = false
                arm(10_000L)
            }
        }) } catch (_: Throwable) { false }
        if (!accepted) synchronized(this) { active = false; arm(1_000L) }
    }
}
