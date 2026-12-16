package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8952 §A_PUMPSWAP_POOL_PRICES_ON_ITS_EFFECTIVE_QUOTE
 *
 * Pump Developer Updates (#43-#45): since 21 Jul 2026 a PumpSwap pool carries `virtual_quote_reserves` (i128, may be
 * negative since the next release), and every quote, price and index must use
 *   effective_quote_reserves = quote_vault_balance + virtual_quote_reserves.
 * The swap events were decoded that way since 8870, but OnChainDepth8038 priced a PumpSwap pool from its two vault
 * balances alone (SOL vault / coin vault): a graduated coin's chain price, cap and depth missed the virtual part. The
 * pool account's own field offset is not published where this build could read it, so the value is taken from the pool's
 * own decoded swap events (lamports, as of the swap), and the vault read adds the latest one ([effectiveSol8952]).
 * A pool with no event seen yet is counted ([unknown8952]); its read is the vault ratio as before.
 */
object PoolVirtualQuote8952 {
    private const val CAP_8952 = 4_000
    private val byPool = ConcurrentHashMap<String, Pair<Double, Long>>()   // pool -> (virtual quote lamports, at)
    private val notes = AtomicLong(0L)
    private val nonZero = AtomicLong(0L)
    private val negative = AtomicLong(0L)
    private val applied = AtomicLong(0L)
    private val unknown = AtomicLong(0L)
    private val refused = AtomicLong(0L)
    private val futureRefused9527 = AtomicLong(0L)

    fun note8952(pool: String, virtualLamports: Double, nowMs: Long = System.currentTimeMillis()) {
        if (pool.length !in 32..44 || !virtualLamports.isFinite()) return
        notes.incrementAndGet()
        if (virtualLamports != 0.0) nonZero.incrementAndGet()
        if (virtualLamports < 0.0) negative.incrementAndGet()
        if (byPool.size > CAP_8952) byPool.entries.sortedBy { it.value.second }.take(CAP_8952 / 10).forEach { byPool.remove(it.key, it.value) }
        // V5.0.9527 — swap events and concurrent reads of either mint in a paired pool share this exact pool key.
        // A delayed read cannot replace a newer observed virtual reserve. Equal timestamps keep existing behavior.
        byPool.compute(pool) { _, previous ->
            if (previous != null && previous.second > nowMs) previous else virtualLamports to nowMs
        }
    }

    /** Pure: the effective SOL of a pool with [vaultSol] in its quote vault and [virtualLamports] virtual, or null if not positive. */
    fun effective8952(vaultSol: Double, virtualLamports: Double): Double? {
        val e = vaultSol + virtualLamports / 1e9
        return if (e.isFinite() && e > 0.0) e else null
    }

    /** One immutable virtual-reserve observation for an answered vault read, in the pool's raw quote units. */
    internal data class ReadQuote9527(val rawUnits: Double, val known: Boolean)

    internal fun quoteForRead9527(pool: String, sameResponse: Double?, observedAt: Long): ReadQuote9527? {
        if (sameResponse != null && sameResponse.isFinite()) return ReadQuote9527(sameResponse, true)
        val cached = byPool[pool]
        if (cached == null) { unknown.incrementAndGet(); return ReadQuote9527(0.0, false) }
        if (cached.second > observedAt) { futureRefused9527.incrementAndGet(); return null }
        return ReadQuote9527(cached.first, true)
    }

    /** Same formula and units as [effectiveSol8952]/[effectiveUnits9105], using this read's resolved observation. */
    internal fun effectiveRead9527(vaultUnits: Double, quote: ReadQuote9527, decimals: Int): Double? {
        val effective = vaultUnits + quote.rawUnits / Math.pow(10.0, decimals.toDouble())
        if (!(effective.isFinite() && effective > 0.0)) { refused.incrementAndGet(); return null }
        if (quote.rawUnits != 0.0) applied.incrementAndGet()
        return effective
    }

    /** OnChainDepth8038 (PumpSwap pool): the effective quote SOL of [pool] for a [vaultSol] vault read, or null when unpriceable. */
    fun effectiveSol8952(pool: String, vaultSol: Double): Double? {
        val v = byPool[pool]?.first
        if (v == null) { unknown.incrementAndGet(); return vaultSol }
        val e = effective8952(vaultSol, v)
        if (e == null) refused.incrementAndGet() else if (v != 0.0) applied.incrementAndGet()
        return e
    }

    /**
     * V5.0.9105 — a pool quoted in another asset: its effective quote in whole units of that asset, for a [vaultUnits] vault
     * read and the quote mint's [decimals] (the pool's virtual quote reserves are raw units of its own quote mint). Null when
     * not positive.
     */
    fun effectiveUnits9105(pool: String, vaultUnits: Double, decimals: Int): Double? {
        val v = byPool[pool]?.first
        if (v == null) { unknown.incrementAndGet(); return vaultUnits }
        val e = vaultUnits + v / Math.pow(10.0, decimals.toDouble())
        if (!(e.isFinite() && e > 0.0)) { refused.incrementAndGet(); return null }
        if (v != 0.0) applied.incrementAndGet()
        return e
    }

    /** V5.0.8963 — has a swap event of [pool] named its virtual quote reserves (its vault price is then exact)? */
    fun known8952(pool: String): Boolean = byPool.containsKey(pool)

    fun statusLine8952(): String =
        "poolVirtualQuote8952[pools=${byPool.size} eventNotes=${notes.get()} nonZero=${nonZero.get()} negative=${negative.get()} " +
            "vaultReadsAdjusted=${applied.get()} vaultReadsNoEventYet=${unknown.get()} refusedNonPositive=${refused.get()} futureVirtualRefused9527=${futureRefused9527.get()} " +
            "rule=a PumpSwap vault read prices on vault + the pool's virtual quote reserves (from its own swap events)]"

    internal fun resetForTest8952() { byPool.clear(); notes.set(0); nonZero.set(0); negative.set(0); applied.set(0); unknown.set(0); refused.set(0); futureRefused9527.set(0) }
}
