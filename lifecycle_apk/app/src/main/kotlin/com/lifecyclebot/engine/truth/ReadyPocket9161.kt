package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9161 §THE_MEASURED_POCKET_ADMITS_ON_ITS_OWN_RECORD — owner, 1 Dec 21:12: "its still not hitting the good trade entry
 * pockets, it's fallen off as far as profitability goes". PocketFunnel9125 measured where the pocket's coins stop and changed
 * nothing; this lets the pocket answer for itself, on the device's own labels.
 *
 * The pocket (PocketFunnel9125.inPocket9125): liquidity >= $8.7k, V3 >= 35, the edge model's forecast >= +2.1 %. The owner's
 * data to 1 Dec 22:20, meme lanes, the decisions their native specialist made READY (the labels' "admitted"):
 *  - 15-minute labels (the edge dataset these records learn from, one per coin per lane per 15 min): n511 +34.0 % +- 2.2,
 *    median +20.7 %; MOONSHOT n159 +34.6 +- 3.9, EXPRESS n147 +34.7 +- 4.1, SHITCOIN n146 +38.0 +- 4.2, CORE n59 +20.1 +- 5.2;
 *    29 Nov n55 +10.5, 30 Nov n149 +40.5, 1 Dec n307 +35.0; filled rows only n304 +32.1 +- 2.8.
 *  - hour research rows, the FIRST such decision per coin: n253 +20.5 % +- 3.7, median +16.8 %, +25 % reached by 50 %;
 *    first half +13.3 +- 5.4, second half +27.6 +- 4.9; every day positive; MOONSHOT n83 +17.4, SHITCOIN n71 +18.5, EXPRESS
 *    n70 +25.7, CORE n26 +21.6.
 *  - the same pocket NOT made ready by any lane: n205 -0.9 % (hour); a forecast below 0 among ready coins: n2,493 -10.9 /
 *    -5.6 % (EDGE_MODEL_NEGATIVE_8537 refuses those correctly).
 * Live: pocket9125 seen 21 -> admitted 2 -> executed 0 in 6 h (20:57), seen 2 -> admitted 0 (22:24). About 84 coins a day.
 *
 * AgreementPocket8874's machinery on this pocket: one record per LANE, decaying, net as labelled (PayingCell8723.outcome8723),
 * PROVEN at 30+ labels with the mean above zero by two standard errors, seeded from the device's own dataset
 * (DatasetReplay8863, its checkpoint) and then filed from every live label (EdgeModel8537.learn) whose decision was READY.
 * A coin in the pocket whose lane's record is proven carries it as market-cell evidence (CandidateAdmission8136) with a
 * paying cell's precedence: hard safety, structure, sellability, fresh price, executable economics, the coin's own loss
 * patterns and every live-money door after admission still outrank it. Its admissions are their own door in
 * LiveDiscipline8985 (fine key ...|READY_POCKET_9161), so the lane's other losing doors do not hold it and its own live
 * closes do. A lane whose pocket stops paying stops admitting by itself.
 */
object ReadyPocket9161 {
    const val KIND_9161 = "READY_POCKET_9161"
    private const val PROOF_SE = 2.0
    private const val DECAY = PocketLedger8610.DECAY
    private const val REFILE_MS = 15L * 60_000L

    private class Cell { var n = 0.0; var sum = 0.0; var sq = 0.0; var ran = 0.0 }
    private val cells = ConcurrentHashMap<String, Cell>()
    private val lastFiled = ConcurrentHashMap<String, Long>()
    @Volatile private var ready = false
    @Volatile private var loading = false
    private val learned = AtomicLong(0L)
    private val served = ConcurrentHashMap<String, AtomicLong>()
    private val admission = ConcurrentHashMap<String, AtomicLong>()
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "readyPocket9161").apply { isDaemon = true } }

    /** Pure: is a Solana coin [mint] with [liq] / [v3] / [predPct] in the pocket? */
    internal fun inPocket9161(mint: String, liq: Double, v3: Double, predPct: Double): Boolean =
        com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(mint) && PocketFunnel9125.inPocket9125(liq, v3, predPct)

    /** Pure: the record [lane]'s pocket coins are filed under; null off the meme lanes. */
    internal fun key9161(lane: String): String? =
        lane.trim().uppercase().takeIf { it.isNotBlank() && AgreementPocket8874.memeLane8895(it) }?.let { "${it}_READY9161" }

    private fun add(mint: String, key: String, atMs: Long, net: Double) {
        val last = lastFiled["$mint|$key"]
        if (last != null && atMs >= last && atMs - last < REFILE_MS) return
        if (lastFiled.size > 20_000) lastFiled.entries.removeIf { atMs - it.value > REFILE_MS }
        lastFiled["$mint|$key"] = atMs
        val y = PayingCell8723.outcome8723(net)
        val c = cells.getOrPut(key) { Cell() }
        synchronized(c) {
            c.n = c.n * DECAY + 1.0; c.sum = c.sum * DECAY + y; c.sq = c.sq * DECAY + y * y
            c.ran = c.ran * DECAY + (if (net >= 100.0) 1.0 else 0.0)
        }
        learned.incrementAndGet()
    }

    /** EdgeModel8537.learn: file one labelled decision when it was READY and its coin was in the pocket at the decision. */
    fun learn9161(mint: String, lane: String, liq: Double, v3: Double, predPct: Double, admitted: Boolean, net: Double, atMs: Long) {
        if (!admitted || !net.isFinite() || !inPocket9161(mint, liq, v3, predPct)) return
        val key = key9161(lane) ?: return
        ensureLoaded()
        io.execute { try { DatasetReplay8863.afterSeed9043 { ready = true; add(mint, key, atMs, net) } } catch (_: Throwable) {} }
    }

    private fun recordOf(key: String): DoubleArray? {
        if (!ready) { ensureLoaded(); return null }
        val c = cells[key] ?: return null
        return synchronized(c) { doubleArrayOf(c.n, c.sum, c.sq, c.ran) }
    }

    /** Pure: the admission record of a lane's pocket [r] = (n, sum, sum of squares, runners), when it is proven to pay. */
    internal fun evidenceOf9161(key: String, r: DoubleArray?): CandidateAdmission8136.Evidence8136? {
        if (r == null || r.size < 4 || !PayingCell8723.paying8723(r[0], r[1], r[2])) return null
        val m = r[1] / r[0]
        val se = kotlin.math.sqrt(((r[2] / r[0]) - m * m).coerceAtLeast(0.0) / r[0])
        return CandidateAdmission8136.Evidence8136(KIND_9161, key, r[0].toInt(), m, PROOF_SE * se, runnerRate = r[3] / r[0])
    }

    /**
     * CandidateAdmission8136.candidateFor8136: [ts] in [lane] as admission evidence when the coin is in the pocket now
     * ([predPct] = the edge model's forecast for this decision) and the lane's pocket record is proven, else null.
     */
    fun evidence9161(ts: TokenState, lane: String, predPct: Double?, nowMs: Long = System.currentTimeMillis()): CandidateAdmission8136.Evidence8136? = try {
        val pred = predPct ?: Double.NaN
        if (!pred.isFinite() || pred < PocketFunnel9125.PRED_MIN_9125) null else {
            val raw = EdgeModel8537.rawFor8610(ts, lane, nowMs)
            val key = key9161(raw.lane)
            if (key == null || !inPocket9161(ts.mint, raw.liq, raw.v3, pred)) null
            else evidenceOf9161(key, recordOf(key))?.also { e -> served.computeIfAbsent(e.id) { AtomicLong(0L) }.incrementAndGet() }
        }
    } catch (_: Throwable) { null }

    /** CandidateAdmission8136 (LIVE): what the admission decided of a coin that carried the pocket — counted, never acted on. */
    fun noteAdmission9161(terminal: String, reason: String) {
        val k = "$terminal:${reason.take(48)}"
        if (admission.size < 64 || admission.containsKey(k)) admission.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet()
    }

    private fun ensureLoaded() {
        if (ready || loading) return
        synchronized(this) { if (ready || loading) return; loading = true }
        io.execute {
            // seeded by the one shared read of the dataset (DatasetReplay8863); a live label queued behind it is filed after.
            try {
                ready = DatasetReplay8863.await8863()
                if (!ready) PipelineHealthCollector.labelInc("READY_POCKET_9161_LOAD_FAILED")
            } catch (_: Throwable) { try { PipelineHealthCollector.labelInc("READY_POCKET_9161_LOAD_FAILED") } catch (_: Throwable) {} }
            finally { loading = false }
        }
    }

    /** DatasetReplay8863: one accepted row of the device's own labelled decisions, oldest first as they were written. */
    internal fun seedRow8863(o: JSONObject) {
        fun d(k: String) = if (o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        if (!o.optBoolean("admitted", false)) return
        val net = d("net"); if (!net.isFinite()) return
        val mint = ResearchAsset9085.identity(o)
        if (!inPocket9161(mint, d("liq"), d("v3"), d("pred"))) return
        val key = key9161(o.optString("lane")) ?: return
        add(mint, key, o.optLong("t", 0L), net)
    }

    /** Brief: every lane's pocket record (* = proven), how often each served as evidence, and what the admission did with it. */
    fun statusLine9161(): String {
        val recs = cells.entries.map { (k, c) -> synchronized(c) { Triple(k, doubleArrayOf(c.n, c.sum, c.sq, c.ran), PayingCell8723.paying8723(c.n, c.sum, c.sq)) } }
            .sortedByDescending { it.second[0] }
            .joinToString(",") { (k, r, p) -> "${k.removeSuffix("_READY9161")}=n${r[0].toInt()}/${"%+.1f".format(java.util.Locale.US, r[1] / r[0])}%/run${(100.0 * r[3] / r[0]).toInt()}%${if (p) "*" else ""}" }
            .ifBlank { "-" }
        val used = served.entries.sortedBy { it.key }.joinToString(",") { "${it.key.removeSuffix("_READY9161")}=${it.value.get()}" }.ifBlank { "-" }
        val adm = admission.entries.sortedByDescending { it.value.get() }.take(8).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        return "readyPocket9161{${if (ready) "ready" else "loading"} filed=${learned.get()} lanes{$recs} served{$used} liveAdmission{$adm} " +
            "rule=a READY meme coin with liq>=\$8.7k, V3>=35, forecast>=+2.1% carries its lane's pocket record as admission evidence once that " +
            "record is proven (n>=30, mean>2SE, decaying); hard safety, structure, price, economics and the live-money doors still outrank it}"
    }

    internal fun writeSeed9043(out: java.io.DataOutputStream) {
        out.writeLong(learned.get())
        out.writeInt(cells.size)
        for ((key, cell) in cells) synchronized(cell) {
            out.writeUTF(key); out.writeDouble(cell.n); out.writeDouble(cell.sum); out.writeDouble(cell.sq); out.writeDouble(cell.ran)
        }
        out.writeInt(lastFiled.size)
        for ((key, at) in lastFiled) { out.writeUTF(key); out.writeLong(at) }
    }

    internal fun readSeed9043(input: java.io.DataInputStream) {
        clearSeed9043()
        learned.set(input.readLong().also { require(it >= 0L) })
        repeat(DatasetSeedCheckpoint9043.count(input)) {
            val key = input.readUTF()
            val cell = Cell()
            cell.n = DatasetSeedCheckpoint9043.finite(input).also { require(it >= 0.0) }
            cell.sum = DatasetSeedCheckpoint9043.finite(input)
            cell.sq = DatasetSeedCheckpoint9043.finite(input).also { require(it >= 0.0) }
            cell.ran = DatasetSeedCheckpoint9043.finite(input).also { require(it >= 0.0) }
            require(cells.putIfAbsent(key, cell) == null) { "duplicate checkpoint cell" }
        }
        repeat(DatasetSeedCheckpoint9043.count(input)) {
            val key = input.readUTF(); val at = input.readLong()
            require(lastFiled.putIfAbsent(key, at) == null) { "duplicate checkpoint observation" }
        }
    }

    internal fun clearSeed9043() { cells.clear(); learned.set(0L); lastFiled.clear() }

    internal fun resetForTests9161() { clearSeed9043(); served.clear(); admission.clear(); ready = true; loading = false }
    internal fun addForTest9161(mint: String, lane: String, atMs: Long, net: Double) { key9161(lane)?.let { add(mint, it, atMs, net) } }
    internal fun recordForTest9161(lane: String): DoubleArray? = key9161(lane)?.let { recordOf(it) }
}
