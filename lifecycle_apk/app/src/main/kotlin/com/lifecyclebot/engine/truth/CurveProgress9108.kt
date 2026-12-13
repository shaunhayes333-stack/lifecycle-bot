package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9108 §A_CURVE_IS_MEASURED_ON_ITS_TOKEN_SIDE — owner, 30 Nov 05:50: "absolutely everything in the meme trader now
 * needs recalibrating"; 07:17 "keep going".
 *
 * Every curve-stage reader measured progress in SOL: 30 SOL to start, 85 SOL to complete (BondingCurveTracker,
 * MemeMeta7973, CurveReserves7951). That holds only for a SOL curve. A Custom Pair curve is quoted in another asset and
 * starts at a quote reserve pump.fun sets from that asset's price (pump-public-docs CREATE_WITH_PUMP_COIN_QUOTE: "the new
 * coin's starting virtual_quote_reserves are not a fixed number"). The TOKEN side is the same on every curve: a curve
 * completes when its real token reserves reach zero (pump-public-docs PUMP_PROGRAM_README: `complete` is set when
 * real_token_reserves == 0), from 793,100,000 whole tokens at creation (Global.initial_real_token_reserves).
 *
 * Two exact readings, for every quote asset:
 *   progress            = 1 - real_token_reserves / 793.1M
 *   multiple to complete = (virtual_tokens / (virtual_tokens - real_tokens))^2
 *     (constant product: price = k / vTok^2, and vTok falls by exactly the real tokens still on the curve)
 * Each coin's last reading (an account read or a program event) is kept here for an hour.
 *
 * 9108 also corrected BondingCurveTracker, which marked a coin GRADUATED once its market cap passed 85 SOL in USD
 * (about $11k), so every curve coin from ~$11k to its real completion (~411 SOL cap, about $55k) carried the graduated
 * exit bonus (+28 urgency, +20 exit score in LifecycleStrategy) and read 100 %.
 */
object CurveProgress9108 {
    /** pump.fun Global.initial_real_token_reserves, whole tokens (6 decimals). */
    private const val INITIAL_REAL_TOKENS_9108 = 793_100_000.0
    private const val TTL_MS_9108 = 60L * 60_000L
    private const val CAP_9108 = 6_000

    data class Reading9108(val virtualTokens: Double, val realTokens: Double, val atMs: Long, val receivedMs: Long = atMs)

    private val rows = ConcurrentHashMap<String, Reading9108>()
    private val notes = AtomicLong(0L)

    /** Pure: the share of the curve sold, 0..1, from its real token reserves (whole tokens); NaN when not a reading. */
    fun fraction9108(realTokens: Double): Double =
        if (!realTokens.isFinite() || realTokens < 0.0) Double.NaN
        else (1.0 - realTokens / INITIAL_REAL_TOKENS_9108).coerceIn(0.0, 1.0)

    /** Pure: how many times the price multiplies before the curve completes; NaN when not a reading. */
    fun multipleToComplete9108(virtualTokens: Double, realTokens: Double): Double {
        if (!virtualTokens.isFinite() || !realTokens.isFinite() || realTokens < 0.0 || virtualTokens <= realTokens) return Double.NaN
        val r = virtualTokens / (virtualTokens - realTokens)
        return r * r
    }

    /** Pure: (virtual tokens, real tokens) in whole tokens from a pump.fun BondingCurve account (vTok u64 @8, realTok u64 @24). */
    fun fromAccount9108(b: ByteArray): Pair<Double, Double>? {
        if (b.size < 49) return null
        fun u64(off: Int): Double {
            var v = 0L
            for (i in 7 downTo 0) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
            return if (v < 0) v.toULong().toDouble() else v.toDouble()
        }
        val vTok = u64(8) / 1e6; val realTok = u64(24) / 1e6
        return if (vTok > 0.0 && realTok >= 0.0 && vTok > realTok) vTok to realTok else null
    }

    /** A curve reading of [mint]: a program event's or an account's virtual and real token reserves (whole tokens). */
    fun note9108(mint: String, virtualTokens: Double, realTokens: Double, atMs: Long = System.currentTimeMillis(), receivedMs: Long = atMs) {
        val m = mint.trim()
        if (m.isBlank() || !virtualTokens.isFinite() || !realTokens.isFinite() || realTokens < 0.0 || virtualTokens <= realTokens) return
        // Neither a missing event time nor a future block can replace a usable observation.
        if (atMs <= 0L || receivedMs < atMs || receivedMs - atMs > TTL_MS_9108) return
        val prior = rows[m]
        if (prior != null && prior.atMs > atMs) return
        if (rows.size >= CAP_9108 && prior == null) rows.entries.removeIf { receivedMs - it.value.atMs > TTL_MS_9108 }
        if (rows.size >= CAP_9108 && prior == null) return
        val next = Reading9108(virtualTokens, realTokens, atMs, receivedMs)
        val stored = rows.compute(m) { _, old ->
            when {
                old == null -> next
                old.atMs > atMs -> old
                old.atMs == atMs && old.receivedMs >= receivedMs -> old
                else -> next
            }
        }
        if (stored === next) notes.incrementAndGet()
    }

    /** [mint]'s last curve reading under an hour old, or null. */
    fun reading9108(mint: String, nowMs: Long = System.currentTimeMillis()): Reading9108? =
        rows[mint.trim()]?.takeIf { it.receivedMs <= nowMs && nowMs - it.atMs in 0L..TTL_MS_9108 }

    /** [mint]'s curve progress 0..1 from its token side, or NaN when no fresh reading is held. */
    fun progress9108(mint: String, nowMs: Long = System.currentTimeMillis()): Double =
        reading9108(mint, nowMs)?.let { fraction9108(it.realTokens) } ?: Double.NaN

    fun statusLine9108(): String = "curveProgress9108[coins=${rows.size} readings=${notes.get()} rule=curve progress is 1 - real tokens / 793.1M " +
        "and the multiple to completion (vTok / (vTok - realTok))^2, the same for every quote asset; graduation is the chain's, never a cap]"

    internal fun resetForTest9108() { rows.clear(); notes.set(0L) }
}
