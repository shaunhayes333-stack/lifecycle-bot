package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9889 §A_GRADUATION_NAMES_ITS_POOL_AND_ITS_OPENING_RESERVES (R404) — owner 28 Dec 2026: "it has issues with graduation and
 * new pools still"; "look at the pumpfun pumpswap pumpirtal and raydium dex etc documents on them". pump.fun's
 * CompletePumpAmmMigrationEvent (idl/pump.json at e244b35, research/graduation_pools_paired.md) states the coin's new PumpSwap
 * pool and what migrate_v2 put in it: disc(8) user(32)@8 mint(32)@40 mint_amount u64@72 sol_amount u64@80
 * pool_migration_fee u64@88 bonding_curve(32)@96 timestamp i64@128 pool(32)@136 quote_mint(32)@168 — 200 bytes. AATE read only
 * the mint, then waited 20 s for DexScreener to index the pair and dropped the coin when it had none (his 29 Dec 04:46 report:
 * PUMP_PORTAL_MIGRATION=6 against 9 graduations heard on the program and 33 graduation notes, PumpSwap's pool stream parked).
 * The pool, its quote and its opening reserves now come from the program's own event, the second the pool exists.
 */
object Graduation9887 {
    class Grad9887(val mint: String, val pool: String, val quoteMint: String, val baseRaw: Long, val quoteRaw: Long,
                   val migrationFeeRaw: Long, val atSec: Long, val heardMs: Long) {
        val solQuoted: Boolean get() = quoteMint == ChainLaunchFeed8179.WSOL_8179
        /** SOL per whole token at the pool's opening reserves (pump.fun coins carry 6 decimals); NaN for a paired coin. */
        val priceSol: Double get() = if (solQuoted && baseRaw > 0L && quoteRaw > 0L) (quoteRaw / 1e9) / (baseRaw / 1e6) else Double.NaN
        /** The pool's SOL side at opening, the same side AATE's pool-vault liquidity reads (LiquidityTruth8037). */
        val quoteSol: Double get() = if (solQuoted && quoteRaw > 0L) quoteRaw / 1e9 else Double.NaN
    }

    private val DISC = byteArrayOf(0xbd.toByte(), 0xe9.toByte(), 0x5d, 0xb9.toByte(), 0x5c, 0x94.toByte(), 0xea.toByte(), 0x94.toByte())
    private const val PREFIX = "Program data: "
    private const val BODY = 200
    private const val KEEP_MS = 30L * 60_000L

    private fun u64(b: ByteArray, o: Int): Long { var v = 0L; for (i in 7 downTo 0) v = (v shl 8) or (b[o + i].toLong() and 0xff); return v }
    private fun key(b: ByteArray, o: Int): String? = try { com.lifecyclebot.engine.truth.AddressText9729.at(b, o) } catch (_: Throwable) { null }

    /** Pure: the graduation one "Program data:" log line states, or null for any other line or a short body. */
    fun decode9887(line: String, heardMs: Long = 0L): Grad9887? {
        if (!line.startsWith(PREFIX)) return null
        val b = try { java.util.Base64.getDecoder().decode(line.substring(PREFIX.length).trim()) } catch (_: Throwable) { return null }
        if (b.size < BODY) return null
        for (i in 0 until 8) if (b[i] != DISC[i]) return null
        val mint = key(b, 40) ?: return null
        val pool = key(b, 136) ?: return null
        val quote = key(b, 168) ?: return null
        if (mint == pool || pool == quote) return null
        return Grad9887(mint, pool, quote, u64(b, 72), u64(b, 80), u64(b, 88), u64(b, 128), heardMs)
    }

    private val byMint = ConcurrentHashMap<String, Grad9887>()
    private val heard = AtomicLong(0L)
    private val priced = AtomicLong(0L)
    private val paired = AtomicLong(0L)
    private val admitted = AtomicLong(0L)

    /** The program named [g]'s pool: PumpSwap's tape and the pool readers take it as the coin's own from now on. */
    fun note9887(g: Grad9887) {
        val now = g.heardMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        if (byMint.size > 2_048) byMint.entries.removeIf { now - it.value.heardMs > KEEP_MS }
        if (byMint.putIfAbsent(g.mint, g) != null) return
        heard.incrementAndGet()
        if (g.priceSol.isFinite()) priced.incrementAndGet() else paired.incrementAndGet()
        try { PumpSwapTape8307.noteCanonical9105(g.mint, g.pool, g.quoteMint) } catch (_: Throwable) {}
        try { PumpSwapTape8307.noteVerifiedPair9100(g.pool, g.mint, g.quoteMint, now) } catch (_: Throwable) {}
    }

    /** The graduation the program stated for [mint] in the last 30 minutes, or null. */
    fun opening9887(mint: String, nowMs: Long = System.currentTimeMillis()): Grad9887? =
        byMint[mint.trim()]?.takeIf { nowMs - it.heardMs <= KEEP_MS }

    fun noteAdmitted9887() { admitted.incrementAndGet() }

    fun line9887(): String = "graduation9887[heard=${heard.get()} pricedAtOpening=${priced.get()} paired=${paired.get()} " +
        "admittedAtOnce=${admitted.get()} rule=the program's migration event names the pool and its opening reserves; no indexer wait]"
}
