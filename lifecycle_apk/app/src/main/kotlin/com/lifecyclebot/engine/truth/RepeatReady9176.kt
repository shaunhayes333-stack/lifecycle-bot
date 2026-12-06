package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9176 §THE_FIRST_READY_IS_THE_TRADE — owner, 2 Dec 05:00: "theres a lot more good changes that could be made from that
 * data. Trading timing lots of things". The bank (every export, 20 Nov - 2 Dec, meme lanes, READY decisions 15 min or more
 * apart, 1-hour outcome after the 6.4 % round trip), by the coin's n-th READY:
 *   forecast < +16 %: first n7,453 -4.3 % +- 1.0 (sliding lock +2.5 to +7.3) · second n1,252 -10.8 +- 1.0 · third n737 -10.2
 *                     +- 1.0 · fourth and later n3,144 -9.5 +- 0.3 (sliding lock -6 to -8: no exit saves them); both halves
 *   forecast >= +16 %: first n1,046 +39.0 +- 2.8 · second n22 -7.5
 * A coin's READY 15 minutes or more after its first is a different, losing trade.
 *
 * The bot learns it itself, per lane and forecast side (under / at or over [SPLIT_9176]): every labelled READY decision
 * (EdgeModel8537.learn, and the device's own dataset at start through DatasetReplay8863 and its checkpoint) whose coin had
 * a READY at least [REPEAT_AFTER_MS_9176] earlier is filed in that lane's REPEAT record (decaying, PayingCell8723's outcome
 * clip, once per coin per lane per 15 min). The pooled result flags a repeat for review. Refusal also requires a
 * finalized loss on this exact mint, LIVE lane and primary setup, with comparable independently dated entry facts.

 */
object RepeatReady9176 {
    const val REASON_9176 = "REPEAT_READY_LOSING_9176"
    private const val SPLIT_9176 = 16.0
    private const val REPEAT_AFTER_MS_9176 = 15L * 60_000L
    private const val KEEP_MS_9176 = 24L * 3_600_000L
    private const val REFILE_MS_9176 = 15L * 60_000L
    private const val MIN_N_9176 = 30.0
    private const val PROOF_SE_9176 = 2.0
    private const val DECAY = PocketLedger8610.DECAY

    private class Cell { var n = 0.0; var sum = 0.0; var sq = 0.0 }
    private val cells = ConcurrentHashMap<String, Cell>()
    private val firstLabel = ConcurrentHashMap<String, Long>()      // mint -> first READY decision time among labels
    private val firstLive = ConcurrentHashMap<String, Long>()       // mint, lane and primary setup -> first native READY seen live
    private val lastFiled = ConcurrentHashMap<String, Long>()
    @Volatile private var ready = false
    @Volatile private var loading = false
    private val learned = AtomicLong(0L)
    private val pooledWarnings = AtomicLong(0L)
    private val repeatsSeen = AtomicLong(0L)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "repeatReady9176").apply { isDaemon = true } }

    /** Pure: the forecast side a record is kept on. */
    internal fun side9176(predPct: Double): String = if (predPct.isFinite() && predPct >= SPLIT_9176) "HI" else "LO"

    private fun key(lane: String, predPct: Double): String? =
        lane.trim().uppercase().takeIf { it.isNotBlank() && AgreementPocket8874.memeLane8895(it) }?.let { "$it|${side9176(predPct)}" }

    /** Files one READY label: the first of its coin only marks the coin; a later one (15 min+) is a repeat outcome. */
    private fun file(mint: String, lane: String, predPct: Double, net: Double, atMs: Long) {
        if (mint.isBlank()) return
        val first = firstLabel.putIfAbsent(mint, atMs) ?: atMs
        if (firstLabel.size > 60_000) firstLabel.entries.removeIf { atMs - it.value > KEEP_MS_9176 }
        if (atMs - first < REPEAT_AFTER_MS_9176 || atMs - first > KEEP_MS_9176) return
        val k = key(lane, predPct) ?: return
        val last = lastFiled["$mint|$k"]
        if (last != null && atMs >= last && atMs - last < REFILE_MS_9176) return
        if (lastFiled.size > 20_000) lastFiled.entries.removeIf { atMs - it.value > REFILE_MS_9176 }
        lastFiled["$mint|$k"] = atMs
        val y = PayingCell8723.outcome8723(net)
        val c = cells.getOrPut(k) { Cell() }
        synchronized(c) { c.n = c.n * DECAY + 1.0; c.sum = c.sum * DECAY + y; c.sq = c.sq * DECAY + y * y }
        learned.incrementAndGet()
    }

    /** EdgeModel8537.learn: one labelled decision. */
    fun learn9176(mint: String, lane: String, predPct: Double, admitted: Boolean, net: Double, atMs: Long) {
        if (!admitted || !net.isFinite()) return
        ensureLoaded()
        io.execute { try { DatasetReplay8863.afterSeed9043 { ready = true; file(mint, lane, predPct, net, atMs) } } catch (_: Throwable) {} }
    }

    /** DatasetReplay8863: one accepted row of the device's own labelled decisions, oldest first. */
    internal fun seedRow8863(o: JSONObject) {
        if (!o.optBoolean("admitted", false)) return
        val net = if (o.isNull("net")) Double.NaN else o.optDouble("net", Double.NaN)
        if (!net.isFinite()) return
        val pred = if (o.isNull("pred")) Double.NaN else o.optDouble("pred", Double.NaN)
        file(ResearchAsset9085.identity(o), o.optString("lane"), pred, net, o.optLong("t", 0L))
    }

    /** Pure: is a repeat record (n, sum, sum of squares) proven to lose? */
    internal fun losing9176(r: DoubleArray?): Boolean {
        if (r == null || r.size < 3 || !(r[0] >= MIN_N_9176)) return false
        val m = r[1] / r[0]
        val se = kotlin.math.sqrt(((r[2] / r[0]) - m * m).coerceAtLeast(0.0) / r[0])
        return m.isFinite() && se.isFinite() && m + PROOF_SE_9176 * se < 0.0
    }

    private fun recordOf(k: String): DoubleArray? {
        if (!ready) { ensureLoaded(); return null }
        val c = cells[k] ?: return null
        return synchronized(c) { doubleArrayOf(c.n, c.sum, c.sq) }
    }

    /**
     * CandidateAdmission8136.candidateFor8136 (LIVE, the native specialist READY): marks the coin's first READY, and on a
     * repeat (15 min+ after it) in a lane whose repeat record is proven losing, the refusal detail; null otherwise.
     */
    fun liveCheck9176(mint: String, lane: String, predPct: Double?, nowMs: Long, setup: String? = null): String? = try {
        val identity = "$mint|${lane.trim().uppercase()}|${com.lifecyclebot.engine.cortex.CortexOutcomeRoute8144.setupOf8144(setup)}"
        val first = firstLive.compute(identity) { _, old ->
            old?.takeIf { nowMs - it in 0L..KEEP_MS_9176 } ?: nowMs
        } ?: nowMs
        if (firstLive.size > 20_000) firstLive.entries.removeIf { nowMs - it.value > KEEP_MS_9176 }
        if (nowMs - first < REPEAT_AFTER_MS_9176) null else {
            repeatsSeen.incrementAndGet()
            val pred = predPct ?: Double.NaN
            val k = key(lane, pred)
            val r = k?.let { recordOf(it) }
            if (k == null || !losing9176(r)) null else {
                pooledWarnings.incrementAndGet()
                "repeatAfterMin=${(nowMs - first) / 60_000L} record=$k n${r!![0].toInt()}/${"%+.1f".format(java.util.Locale.US, r[1] / r[0])}%"
            }
        }
    } catch (_: Throwable) { null }

    internal fun comparableLoss(ts: com.lifecyclebot.data.TokenState, lane: String, setup: String?, now: Long): Boolean {
        if (setup.isNullOrBlank() || setup == "UNKNOWN") return false
        val close = CoinGrades9286.prior(CoinGrades9286.Key(ts.mint, "LIVE", lane, setup), now) ?: return false
        if (close.kind != "FINALIZED" || close.id.isBlank() || (close.net ?: 0.0) >= 0.0) return false
        fun current(field: TokenFacts.Field) = TokenFacts.fact(ts, field)?.takeIf {
            it.observedAtMs > 0 && now - it.observedAtMs in 0L..5_000L
        }?.value ?: Double.NaN
        return runCatching {
            com.lifecyclebot.engine.cortex.CortexCombiner9122.comparable(JSONObject(close.payload),
                current(TokenFacts.Field.PRICE_USD), current(TokenFacts.Field.LIQUIDITY_USD), current(TokenFacts.Field.MCAP_USD))
        }.getOrDefault(false)
    }

    private fun ensureLoaded() {
        if (ready || loading) return
        synchronized(this) { if (ready || loading) return; loading = true }
        io.execute {
            try {
                ready = DatasetReplay8863.await8863()
                if (!ready) PipelineHealthCollector.labelInc("REPEAT_READY_9176_LOAD_FAILED")
            } catch (_: Throwable) { try { PipelineHealthCollector.labelInc("REPEAT_READY_9176_LOAD_FAILED") } catch (_: Throwable) {} }
            finally { loading = false }
        }
    }

    fun statusLine9176(): String {
        val recs = cells.entries.map { (k, c) -> synchronized(c) { Triple(k, doubleArrayOf(c.n, c.sum, c.sq), losing9176(doubleArrayOf(c.n, c.sum, c.sq))) } }
            .sortedByDescending { it.second[0] }
            .joinToString(",") { (k, r, l) -> "$k=n${r[0].toInt()}/${"%+.1f".format(java.util.Locale.US, r[1] / r[0])}%${if (l) "!" else ""}" }
            .ifBlank { "-" }
        return "repeatReady9176{${if (ready) "ready" else "loading"} filed=${learned.get()} repeats{$recs} liveRepeats=${repeatsSeen.get()} " +
            "pooledWarnings=${pooledWarnings.get()} rule=a coin's READY 15 min+ after its first is a repeat; a LIVE repeat in a lane whose repeat " +
            "record is losing needs a prior finalized loss on this mint and setup and comparable fresh price, depth and cap for refusal}"
    }

    internal fun writeSeed9043(out: java.io.DataOutputStream) {
        out.writeLong(learned.get())
        out.writeInt(cells.size)
        for ((k, c) in cells) synchronized(c) { out.writeUTF(k); out.writeDouble(c.n); out.writeDouble(c.sum); out.writeDouble(c.sq) }
        out.writeInt(firstLabel.size)
        for ((k, at) in firstLabel) { out.writeUTF(k); out.writeLong(at) }
        out.writeInt(lastFiled.size)
        for ((k, at) in lastFiled) { out.writeUTF(k); out.writeLong(at) }
    }

    internal fun readSeed9043(input: java.io.DataInputStream) {
        clearSeed9043()
        learned.set(input.readLong().also { require(it >= 0L) })
        repeat(DatasetSeedCheckpoint9043.count(input)) {
            val k = input.readUTF()
            val c = Cell()
            c.n = DatasetSeedCheckpoint9043.finite(input).also { require(it >= 0.0) }
            c.sum = DatasetSeedCheckpoint9043.finite(input)
            c.sq = DatasetSeedCheckpoint9043.finite(input).also { require(it >= 0.0) }
            require(cells.putIfAbsent(k, c) == null) { "duplicate checkpoint cell" }
        }
        repeat(DatasetSeedCheckpoint9043.count(input)) {
            val k = input.readUTF(); val at = input.readLong()
            require(firstLabel.putIfAbsent(k, at) == null) { "duplicate checkpoint first READY" }
        }
        repeat(DatasetSeedCheckpoint9043.count(input)) {
            val k = input.readUTF(); val at = input.readLong()
            require(lastFiled.putIfAbsent(k, at) == null) { "duplicate checkpoint observation" }
        }
    }

    internal fun clearSeed9043() { cells.clear(); firstLabel.clear(); lastFiled.clear(); learned.set(0L) }

    internal fun resetForTests9176() { clearSeed9043(); firstLive.clear(); pooledWarnings.set(0L); repeatsSeen.set(0L); ready = true; loading = false }
    internal fun fileForTest9176(mint: String, lane: String, predPct: Double, net: Double, atMs: Long) = file(mint, lane, predPct, net, atMs)
    internal fun recordForTest9176(lane: String, predPct: Double): DoubleArray? = key(lane, predPct)?.let { recordOf(it) }
}
