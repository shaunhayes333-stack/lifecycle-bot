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
    // superseded by V5.0.9465 — VERSION_9384 = 1 wrote Float bars and only four scored fields; v1 remains readable.
    internal const val VERSION_9384 = 2
    internal const val SAVE_EVERY_MS_9384 = 120_000L
    internal const val MAX_GAP_MS_9384 = 5L * 60_000L
    internal const val FILE_9384 = "runner_hunter_tape_9384.bin"
    internal const val BAR_FIELDS_9384 = 9

    enum class Source9465 { UNKNOWN, SHIPPED, SELF, PAIRED }

    /** Immutable producing generation and its own fallback proof. Full receipt/mint equality, never a hash-only key. */
    data class Model9465(val source: Source9465, val generation: String, val featureRecipe: String,
                         val n: Int, val mean: Double, val se: Double, val peak2xRate: Double)

    /** Unknown legacy clocks/source stay null. [score] retains the old shipped comparison; actualScore is the producer's. */
    data class Scored9465(val barIdx: Int, val thrIdx: Int, val score: Double, val pick: Boolean,
                         val lagMs9461: Long? = null, val x9462: DoubleArray? = null,
                         val producer9465: Model9465? = null, val decisionMs9465: Long? = null,
                         val observedMs9465: Long? = null, val actualScore9465: Double? = null,
                         val cut9465: Double? = null, val receipt9465: String? = null,
                         val timely9465: Boolean? = null, @Volatile var dispatched9465: Boolean? = null) {
        val self9462: Boolean? get() = producer9465?.let { it.source == Source9465.SELF }
        fun snapshot9465() = copy(x9462 = x9462?.copyOf())
    }

    data class Pick9465(val atMs: Long, val priceUsd: Double, val score: Double, val thrIdx: Int,
                        val capSol: Double, val dispatchIdentity: Long, val receipt: String)

    /** The original four-field score view stays readable by old callers. New fields own continuation/attribution. */
    class Saved(
        val mint: String, val bornMs: Long, val paired: Boolean, val crossed: Int, val picked: Boolean, val copyBits: Int,
        val graded15m: Boolean, val lastSeen: Long, val openBucket: Long, val bars: List<DoubleArray>, val scored: List<DoubleArray>,
        val scored9465: List<Scored9465> = emptyList(), val cutIdx9465: Int? = null,
        val cuts9465: List<DoubleArray?> = emptyList(), val dev9465: DoubleArray? = null,
        val open9465: DoubleArray? = null, val pick9465: Pick9465? = null,
    )

    /** Pure v2 writer: every Double bit used by scoring/grading survives; no future fact reconstruction. */
    fun write(out: DataOutputStream, savedAtMs: Long, chainNowMs: Long, coins: List<Saved>) {
        require(coins.size <= 10_000)
        out.writeInt(MAGIC_9384); out.writeInt(VERSION_9384); out.writeLong(savedAtMs); out.writeLong(chainNowMs); out.writeInt(coins.size)
        for (c in coins) {
            out.writeUTF(c.mint); out.writeLong(c.bornMs); out.writeBoolean(c.paired); out.writeInt(c.crossed); out.writeBoolean(c.picked)
            out.writeInt(c.copyBits); out.writeBoolean(c.graded15m); out.writeLong(c.lastSeen); out.writeLong(c.openBucket)
            require(c.bars.size <= 100_000); out.writeInt(c.bars.size)
            // superseded by V5.0.9465 — out.writeFloat(b[k].toFloat()) lost the uninterrupted path's prices and counters.
            for (b in c.bars) { require(b.size == BAR_FIELDS_9384); for (v in b) out.writeLong(v.toRawBits()) }
            require(c.scored.size <= 1_000 && (c.scored9465.isEmpty() || c.scored9465.size == c.scored.size))
            out.writeInt(c.scored.size)
            for ((index, old) in c.scored.withIndex()) {
                val s = c.scored9465.getOrNull(index) ?: Scored9465(old[0].toInt(), old[1].toInt(), old[2], old[3] != 0.0)
                out.writeInt(s.barIdx); out.writeInt(s.thrIdx); out.writeDouble(s.score); out.writeBoolean(s.pick)
                writeScore9465(out, s)
            }
            out.writeInt(c.cutIdx9465 ?: -1); out.writeInt(c.cuts9465.size)
            for (cut in c.cuts9465) writeArray9465(out, cut)
            writeArray9465(out, c.dev9465); writeArray9465(out, c.open9465)
            val pick = c.pick9465; out.writeBoolean(pick != null)
            if (pick != null) {
                out.writeLong(pick.atMs); out.writeDouble(pick.priceUsd); out.writeDouble(pick.score); out.writeInt(pick.thrIdx)
                out.writeDouble(pick.capSol); out.writeLong(pick.dispatchIdentity); out.writeUTF(pick.receipt)
            }
        }
        out.flush()
    }

    class Read(val savedAtMs: Long, val chainNowMs: Long, val coins: List<Saved>, val version9465: Int = VERSION_9384)

    /** Complete decode before publication. Old bytes are not rewritten or assigned invented source/latency. */
    fun read(inp: DataInputStream): Read? = try {
        require(inp.readInt() == MAGIC_9384)
        val version = inp.readInt(); require(version == 1 || version == VERSION_9384)
        val savedAt = inp.readLong(); val chainNow = inp.readLong(); val n = inp.readInt(); require(n in 0..10_000)
        val coins = ArrayList<Saved>(n); val identities = HashSet<String>(); var totalBars = 0; var totalScores = 0
        repeat(n) {
            val mint = inp.readUTF(); require(identities.add(mint))
            val born = inp.readLong(); val paired = inp.readBoolean(); val crossed = inp.readInt()
            val picked = inp.readBoolean(); val copyBits = inp.readInt(); val g15 = inp.readBoolean(); val lastSeen = inp.readLong()
            val openBucket = inp.readLong(); val nb = inp.readInt(); require(nb in 0..100_000)
            totalBars += nb; require(totalBars <= 1_000_000)
            val bars = ArrayList<DoubleArray>(nb)
            repeat(nb) { bars.add(DoubleArray(BAR_FIELDS_9384) { if (version == 1) inp.readFloat().toDouble() else Double.fromBits(inp.readLong()) }
                .also { require(it.none { v -> v.isInfinite() }) }) }
            val ns = inp.readInt(); require(ns in 0..1_000); totalScores += ns; require(totalScores <= 100_000)
            val scored = ArrayList<DoubleArray>(ns); val rich = ArrayList<Scored9465>(ns)
            repeat(ns) {
                val bar = inp.readInt(); val threshold = inp.readInt(); val score = inp.readDouble(); val pick = inp.readBoolean()
                scored.add(doubleArrayOf(bar.toDouble(), threshold.toDouble(), score, if (pick) 1.0 else 0.0))
                rich.add(if (version == 1) Scored9465(bar, threshold, score, pick) else readScore9465(inp, bar, threshold, score, pick))
            }
            var cutIdx: Int? = null; val cuts = ArrayList<DoubleArray?>(); var dev: DoubleArray? = null; var open: DoubleArray? = null
            var pick: Pick9465? = null
            if (version >= 2) {
                cutIdx = inp.readInt().let { require(it in -1..64); it.takeIf { v -> v >= 0 } }
                val nc = inp.readInt(); require(nc in 0..64)
                repeat(nc) { cuts.add(readArray9465(inp, 8)?.also { require(it.size == 8) }) }
                dev = readArray9465(inp, 3)?.also { require(it.size == 3) }
                open = readArray9465(inp, BAR_FIELDS_9384)?.also { require(it.size == BAR_FIELDS_9384) }
                if (inp.readBoolean()) pick = Pick9465(inp.readLong(), inp.readDouble(), inp.readDouble(), inp.readInt(), inp.readDouble(), inp.readLong(), inp.readUTF())
            }
            coins.add(Saved(mint, born, paired, crossed, picked, copyBits, g15, lastSeen, openBucket, bars, scored, rich, cutIdx, cuts, dev, open, pick))
        }
        require(inp.read() == -1) // a complete versioned file, not a valid prefix followed by an unparsed payload
        Read(savedAt, chainNow, coins, version)
    } catch (_: Throwable) { null }

    internal fun writeArray9465(out: DataOutputStream, values: DoubleArray?) {
        out.writeInt(values?.size ?: -1)
        if (values != null) { require(values.size <= 512); for (v in values) out.writeLong(v.toRawBits()) }
    }
    internal fun readArray9465(inp: DataInputStream, max: Int = 512): DoubleArray? {
        val n = inp.readInt(); require(n in -1..max)
        return if (n == -1) null else DoubleArray(n) { Double.fromBits(inp.readLong()) }.also { require(it.none { v -> v.isInfinite() }) }
    }
    private fun writeLong9465(out: DataOutputStream, v: Long?) { out.writeBoolean(v != null); if (v != null) out.writeLong(v) }
    private fun readLong9465(inp: DataInputStream): Long? = if (inp.readBoolean()) inp.readLong() else null
    private fun writeDouble9465(out: DataOutputStream, v: Double?) { out.writeBoolean(v != null); if (v != null) out.writeLong(v.toRawBits()) }
    private fun readDouble9465(inp: DataInputStream): Double? = if (inp.readBoolean()) Double.fromBits(inp.readLong()) else null
    private fun writeBool9465(out: DataOutputStream, v: Boolean?) { out.writeByte(if (v == null) -1 else if (v) 1 else 0) }
    private fun readBool9465(inp: DataInputStream): Boolean? = when (inp.readByte().toInt()) { -1 -> null; 0 -> false; 1 -> true; else -> error("invalid nullable boolean") }
    private fun writeScore9465(out: DataOutputStream, s: Scored9465) {
        writeLong9465(out, s.lagMs9461); writeArray9465(out, s.x9462)
        val model = s.producer9465; out.writeBoolean(model != null)
        if (model != null) {
            out.writeInt(model.source.ordinal); out.writeUTF(model.generation); out.writeUTF(model.featureRecipe)
            out.writeInt(model.n); out.writeDouble(model.mean); out.writeDouble(model.se); out.writeDouble(model.peak2xRate)
        }
        writeLong9465(out, s.decisionMs9465); writeLong9465(out, s.observedMs9465)
        writeDouble9465(out, s.actualScore9465); writeDouble9465(out, s.cut9465)
        out.writeBoolean(s.receipt9465 != null); s.receipt9465?.let { out.writeUTF(it) }
        writeBool9465(out, s.timely9465); writeBool9465(out, s.dispatched9465)
    }
    private fun readScore9465(inp: DataInputStream, bar: Int, threshold: Int, score: Double, pick: Boolean): Scored9465 {
        val lag = readLong9465(inp); val features = readArray9465(inp)
        val model = if (!inp.readBoolean()) null else {
            val ordinal = inp.readInt(); require(ordinal in Source9465.values().indices)
            Model9465(Source9465.values()[ordinal], inp.readUTF(), inp.readUTF(), inp.readInt(), inp.readDouble(), inp.readDouble(), inp.readDouble())
        }
        val decision = readLong9465(inp); val observed = readLong9465(inp); val actual = readDouble9465(inp); val cut = readDouble9465(inp)
        val receipt = if (inp.readBoolean()) inp.readUTF() else null
        return Scored9465(bar, threshold, score, pick, lag, features, model, decision, observed, actual, cut, receipt, readBool9465(inp), readBool9465(inp))
    }

    fun restorable(savedAtMs: Long, nowMs: Long): Boolean = nowMs - savedAtMs in 0L..MAX_GAP_MS_9384
}
