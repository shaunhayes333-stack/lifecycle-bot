package com.lifecyclebot.engine.truth

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * V5.0.9384 §THE_HUNTER'S_COINS_OUTLIVE_A_RESTART — owner, 10 Dec 22:10: "fix all 3 now. properly. not some weak ass patch".
 *
 * The runner hunter (RunnerHunter9230) holds each tracked coin's 10-second bars only in memory and grades a coin 61 minutes
 * after its birth, so every restart (each build install, a crash, the stall sentinel) threw away every coin under an hour old
 * and the hour shadow book (HunterShadow9375) read graded=0 for hours (21:59 report). 9383 added an in-session 15-minute book;
 * this keeps the hour book itself: every [SAVE_EVERY_MS_9384] the tracked coins' closed bars and scored crossings are written to
 * one binary file, and at start the coins saved within [MAX_GAP_MS_9384] are put back, so they are graded at their hour like
 * any other. A coin's bars are sequential prints-bars (a quiet stretch has no bar), so the restart gap reads as a quiet stretch:
 * the first bar after it carries the price the market moved to, and any stop or trail it crossed fills there — what a live
 * position would have got. A save older than the gap is dropped whole (counted), not replayed.
 *
 * This object is the pure file format; RunnerHunter9230 owns the coins.
 */
object HunterTape9384 {
    internal const val MAGIC_9384 = 0x48543834   // "HT84"
    internal const val VERSION_9384 = 1
    internal const val SAVE_EVERY_MS_9384 = 120_000L
    internal const val MAX_GAP_MS_9384 = 5L * 60_000L
    internal const val FILE_9384 = "runner_hunter_tape_9384.bin"
    internal const val BAR_FIELDS_9384 = 9

    /** One tracked coin as saved: its closed bars (9 fields each) and its scored crossings (barIdx, thrIdx, score, pick 0/1). */
    class Saved(
        val mint: String, val bornMs: Long, val paired: Boolean, val crossed: Int, val picked: Boolean, val copyBits: Int,
        val graded15m: Boolean, val lastSeen: Long, val openBucket: Long, val bars: List<DoubleArray>, val scored: List<DoubleArray>,
    )

    /** Pure: write [coins] saved at [savedAtMs] on the chain clock [chainNowMs]. */
    fun write(out: DataOutputStream, savedAtMs: Long, chainNowMs: Long, coins: List<Saved>) {
        out.writeInt(MAGIC_9384); out.writeInt(VERSION_9384); out.writeLong(savedAtMs); out.writeLong(chainNowMs); out.writeInt(coins.size)
        for (c in coins) {
            out.writeUTF(c.mint); out.writeLong(c.bornMs); out.writeBoolean(c.paired); out.writeInt(c.crossed); out.writeBoolean(c.picked)
            out.writeInt(c.copyBits); out.writeBoolean(c.graded15m); out.writeLong(c.lastSeen); out.writeLong(c.openBucket)
            out.writeInt(c.bars.size)
            for (b in c.bars) for (k in 0 until BAR_FIELDS_9384) out.writeFloat(if (k < b.size) b[k].toFloat() else 0f)
            out.writeInt(c.scored.size)
            for (s in c.scored) { out.writeInt(s[0].toInt()); out.writeInt(s[1].toInt()); out.writeDouble(s[2]); out.writeBoolean(s[3] != 0.0) }
        }
        out.flush()
    }

    /** A read file: when it was saved, its chain clock, its coins. */
    class Read(val savedAtMs: Long, val chainNowMs: Long, val coins: List<Saved>)

    /** Pure: read a file written by [write]; null when it is not one (wrong magic / version) or is cut short. */
    fun read(inp: DataInputStream): Read? = try {
        if (inp.readInt() != MAGIC_9384 || inp.readInt() != VERSION_9384) null else {
            val savedAt = inp.readLong(); val chainNow = inp.readLong(); val n = inp.readInt()
            if (n !in 0..10_000) null else {
                val coins = ArrayList<Saved>(n)
                repeat(n) {
                    val mint = inp.readUTF(); val born = inp.readLong(); val paired = inp.readBoolean(); val crossed = inp.readInt()
                    val picked = inp.readBoolean(); val copyBits = inp.readInt(); val g15 = inp.readBoolean(); val lastSeen = inp.readLong()
                    val openBucket = inp.readLong()
                    val nb = inp.readInt(); require(nb in 0..100_000)
                    val bars = ArrayList<DoubleArray>(nb)
                    repeat(nb) { bars.add(DoubleArray(BAR_FIELDS_9384) { inp.readFloat().toDouble() }) }
                    val ns = inp.readInt(); require(ns in 0..1_000)
                    val scored = ArrayList<DoubleArray>(ns)
                    repeat(ns) { scored.add(doubleArrayOf(inp.readInt().toDouble(), inp.readInt().toDouble(), inp.readDouble(), if (inp.readBoolean()) 1.0 else 0.0)) }
                    coins.add(Saved(mint, born, paired, crossed, picked, copyBits, g15, lastSeen, openBucket, bars, scored))
                }
                Read(savedAt, chainNow, coins)
            }
        }
    } catch (_: Throwable) { null }

    /** Pure: may a file saved at [savedAtMs] be put back at [nowMs]? */
    fun restorable(savedAtMs: Long, nowMs: Long): Boolean = nowMs - savedAtMs in 0L..MAX_GAP_MS_9384
}
