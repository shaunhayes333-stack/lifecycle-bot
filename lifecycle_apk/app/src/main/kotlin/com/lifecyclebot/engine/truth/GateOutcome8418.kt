package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import com.lifecyclebot.engine.LearningPersistence
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * V5.0.8418 §EVERY_GATE_HAS_A_FORWARD_RECORD — owner: "the full buy path logic needs investigation".
 *
 * 5.0.8416 (3.7 h LIVE): FDG allow 0 / block 9,286, and no gate's refusals could be graded. ForwardReturnLabeler7731 keeps
 * ONE pending observation per (mint, lane); the lane's native verdict (DecisionReasons8031, NATIVE_READY / NATIVE_<rule>)
 * arrives first every cycle, so the FDG refusal of the same coin a moment later is skipped as a re-observation and its reason
 * is lost. The Cortex veto book (Cortex7885.vetoBook, the record FdgGate8365's n>=100 audit reads) therefore only ever held
 * NATIVE_* reasons (8416: NATIVE_TREASURY_ROLE_FLOOR n176, NATIVE_CORE_YIELD_CLEAR n161, ...): no FDG door could be judged
 * on what it refused.
 *
 * This book files the FIRST buy-path gate that refused a meme-lane candidate (or FDG_ADMIT when it was admitted) on the
 * pending observation of that candidate — only while that observation is at most [ATTACH_MAX_AGE_MS_8418] old, so the label
 * still measures the moment the gate ruled — and grades it with the same 60-minute executable net label the lane books
 * get (first grade only; later revisions of the label do not move this book). Nothing is estimated: a gate with no graded
 * refusals has no record. Read by:
 *   - the report (statusLine8418): per gate n / net / win rate / runner rate, the FDG_ADMIT cohort beside them;
 *   - FdgGate8365.demoteNow8365: an EVIDENCE door (Rehearsal8339.evidenceDoor8342 — never safety, economics, data or chase)
 *     whose own lane record holds 100+ graded refusals that proved winners on the robust read becomes advisory, the rule
 *     8365 already applied to the Cortex veto book ([retiresAt100_8418]).
 */
object GateOutcome8418 {
    const val ATTACH_MAX_AGE_MS_8418 = 120_000L
    const val ADMIT_GATE_8418 = "FDG_ADMIT"
    private const val PERSIST_KEY_8418 = "gate_outcome_book_8418"
    private const val PERSIST_EVERY_8418 = 25L
    private const val MAX_KEYS_8418 = 600

    class Stat8418 {
        var n = 0.0; var sum = 0.0; var sumSq = 0.0; var wins = 0.0; var runners = 0.0
        fun add(net: Double, runner: Boolean) { n += 1.0; sum += net; sumSq += net * net; if (net > 0.0) wins += 1.0; if (runner) runners += 1.0 }
        fun mean(): Double = if (n > 0.0) sum / n else Double.NaN
        fun variance(): Double = if (n > 1.0) ((sumSq / n) - mean() * mean()).coerceAtLeast(0.0) * n / (n - 1.0) else Double.NaN
        fun se(): Double = if (n > 1.0) kotlin.math.sqrt(variance() / n) else Double.POSITIVE_INFINITY
    }

    private val book = ConcurrentHashMap<String, Stat8418>()
    private val booked = AtomicLong(0)
    private val attached = AtomicLong(0)
    @Volatile private var loaded = false
    // V5.0.9465 — every checkpoint and target commit takes this monitor. A detached async save must not
    // overwrite a newer target aggregate after its once-only receipt has already committed.
    private val bookLock9465 = Any()

    // ── pure ──

    /** Pure: the gate a decision is filed under — [ADMIT_GATE_8418] for an execution admit, the refusal's gate key, else null. */
    fun gateOf8418(admitted: Boolean, reason: String?): String? {
        val prediction = com.lifecyclebot.engine.NativeDecisionEnrollment8372.predictionObservation8404(reason)
        if (admitted) return if (prediction) null else ADMIT_GATE_8418
        if (prediction) return null
        val r = reason?.trim().orEmpty()
        if (r.isEmpty()) return null
        return FdgGate8365.gateKey8392(r)
    }

    /**
     * Pure: the gate to file on an observation of [lane] opened at [obsAtMs] and currently filed under [current] ("" = none),
     * when the decision ([admitted], [reason]) arrives at [nowMs]; null = leave it. The first refusal wins; an admit replaces
     * a refusal (the coin was bought). Meme lanes only; an observation older than [ATTACH_MAX_AGE_MS_8418] is left alone.
     */
    fun attachGate8418(current: String, obsAtMs: Long, admitted: Boolean, reason: String?, lane: String, nowMs: Long): String? {
        if (!EvidenceHold8336.heldLane8342(lane)) return null
        if (nowMs - obsAtMs !in 0L..ATTACH_MAX_AGE_MS_8418) return null
        val g = gateOf8418(admitted, reason) ?: return null
        if (g == ADMIT_GATE_8418) return if (current == ADMIT_GATE_8418) null else g
        return if (current.isBlank()) g else null
    }

    /** Pure: refused candidates proven to win — 100+ graded, mean - SE above +2 % net and the robust (winsorised) proof. */
    fun refusesWinners8418(st: Stat8418?): Boolean {
        if (st == null) return false
        val proven = st.n >= 40.0 && st.mean() - st.se() > 2.0 &&
            RobustLabelRead8185.robustWinnersProven8185(st.n, st.sum, st.sumSq, st.wins, st.variance())
        return FdgGate8365.vetoDemotes8365(st.n, proven)
    }

    /**
     * V5.0.8715 §A_DOOR_THAT_PROTECTS_BINDS — the mirror of [refusesWinners8418]. 8712 live: lane authority overrode 461
     * refusals in half an hour — WATCH_FIRST cell negative 242, band negative 73, chasing spike 46, source proven losing
     * 21, picked setup record negative 21 — every one a measured "this loses", demoted to advice by a hand list
     * (LaneAuthority8577.BINDING_8577), and the coins it admitted through them went on to lose. A learned door now earns
     * the right to bind exactly as it earns retirement: on the graded forward record of the coins it said no to (refused
     * or overridden — [book8418] files both): 40+ graded and mean + SE below zero.
     */
    fun protects8715(st: Stat8418?): Boolean =
        st != null && st.n >= 40.0 && st.mean().isFinite() && st.se().isFinite() && st.mean() + st.se() < 0.0

    /** Does [reason]'s own record (this lane's, else every lane's) prove the coins it refuses lose? */
    fun doorProtects8715(reason: String, lane: String = ""): Boolean {
        if (PerCoinTruth9256.groupVerdict9727(reason)) return false
        val gate = FdgGate8365.gateKey8392(reason)
        // V5.0.9462 — the door answers on its target-exit record (targetStat9462), never the 60-minute endpoint
        val own = if (lane.isNotBlank()) targetStat9462(gate, lane) else null
        val protects = if (own != null && own.n >= 40.0) protects8715(own) else protects8715(targetStat9462(gate))
        if (protects) try { PipelineHealthCollector.labelInc("DOOR_BINDS_BY_RECORD_8715_$gate") } catch (_: Throwable) {}
        return protects
    }

    private fun key(gate: String, lane: String) = "$gate@${CanonicalLaneIdentity6506.desk8392(lane)}"

    // ── book ──

    /** ForwardReturnLabeler7731.book (60-minute grade): file [net] (% executable) under [gate] for [lane] and all lanes. */
    fun book8418(gate: String, lane: String, net: Double, runner: Boolean, mint: String = "", nowMs: Long = System.currentTimeMillis(),
                 allLanes8766: Boolean = true) = synchronized(bookLock9465) {
        if (gate.isBlank() || !net.isFinite()) return@synchronized
        load()
        // V5.0.8717 — the all-lanes record counts a coin once. One coin is judged by up to 17 lanes in the same minute
        // (52 % of the 8712 dataset's decisions are filed in four or more), and each lane's label was added to the gate's
        // all-lanes record: its n and its standard error read several times more evidence than there was coins.
        val allLanes = allLanes8766 && (mint.isBlank() || firstForCoin8717(gate, mint, nowMs))   // V5.0.8766 — one horizon per all-lanes record
        for (k in listOfNotNull(gate.takeIf { allLanes }, key(gate, lane))) {
            if (!book.containsKey(k) && book.keys.count { !it.startsWith(TARGET_PREFIX_9462) } >= MAX_KEYS_8418) continue
            val st = book.getOrPut(k) { Stat8418() }
            synchronized(st) { st.add(net, runner) }
        }
        try { PipelineHealthCollector.labelInc("GATE_OUTCOME_BOOKED_8418") } catch (_: Throwable) {}
        if (booked.incrementAndGet() % PERSIST_EVERY_8418 == 0L) save()
    }

    // ── V5.0.9462 §A_DOOR_IS_JUDGED_ON_THE_EXIT_THE_BOT_SELLS_WITH — owner, 13 Dec 00:33 (R104, R108) / 01:14 "do all 4 now".
    // This book graded every gate on the price 60 minutes after it ruled: a coin that ran +150 % and was back at -20 % at the
    // hour read as a coin the gate was right to refuse, though the target exit (stop 15 %, trail 15 % off the high from +25 %,
    // 30 min, 3 % cost: EdgeTruth9248) banks it. Each 60-minute booking of a pump.fun coin now also replays the coin's own
    // prints from the moment the gate ruled under that exit (LaunchHour8628.prints9248 -> EdgeTruth9248.managedNet9248) and
    // files it in a second record per gate (and per gate and lane). A learned door binds on that record alone
    // ([doorProtects8715]: 40+ graded, mean + SE < 0); the endpoint record stays in the report and decides nothing here. ──
    private const val TARGET_PREFIX_9462 = "TGT9462|"
    private val targetBooked9462 = AtomicLong(0L)
    private val targetNoTape9462 = AtomicLong(0L)

    /** Compatibility entry point: enqueue the original ruling; the existing label worker owns maturity and I/O. */
    fun bookTarget9462(gate: String, lane: String, mint: String, atMs: Long, nowMs: Long = System.currentTimeMillis(), allLanes: Boolean = true) {
        // superseded by V5.0.9465 — a 5/15-minute read of the 30-minute recipe discarded OPEN forever:
        // val net = LaunchHour8628.prints9248(mint, atMs, EdgeTruth9248.pathEnd9308(atMs))?.let { EdgeTruth9248.managedNet9248(it, atMs) }
        // if (net == null || !net.isFinite()) { targetNoTape9462.incrementAndGet(); return }
        // fileTarget9462(gate, lane, net, mint, nowMs, allLanes)
        registerTarget9465(gate, lane, mint, atMs, nowMs, allLanes)
    }

    internal fun fileTarget9462(gate: String, lane: String, net: Double, mint: String, nowMs: Long, allLanes: Boolean = true): Unit = synchronized(bookLock9465) {
        load()
        val all = allLanes && (mint.isBlank() || firstForCoin8717(TARGET_PREFIX_9462 + gate, mint, nowMs))
        for (k in listOfNotNull((TARGET_PREFIX_9462 + gate).takeIf { all }, TARGET_PREFIX_9462 + key(gate, lane))) {
            if (!book.containsKey(k) && book.size >= MAX_KEYS_8418 * 2) continue
            val st = book.getOrPut(k) { Stat8418() }
            synchronized(st) { st.add(net, net >= 100.0) }
        }
        targetBooked9462.incrementAndGet()
    }

    /** A copy of [gate]'s target-exit record (in [lane] when given), or null. */
    private fun targetStat9462(gate: String, lane: String? = null): Stat8418? {
        load()
        val st = book[TARGET_PREFIX_9462 + (if (lane == null) gate else key(gate, lane))] ?: return null
        return synchronized(st) { Stat8418().also { c -> c.n = st.n; c.sum = st.sum; c.sumSq = st.sumSq; c.wins = st.wins; c.runners = st.runners } }
    }

    fun targetLine9462(): String = "doorTarget9462{booked=${targetBooked9462.get()} noTape=${targetNoTape9462.get()} " +
        book.entries.filter { it.key.startsWith(TARGET_PREFIX_9462) && !it.key.contains('@') }.sortedByDescending { it.value.n }.take(14).joinToString(" ") { (k, v) ->
            synchronized(v) { "${k.removePrefix(TARGET_PREFIX_9462)}=n${v.n.toInt()}/${"%+.1f".format(java.util.Locale.US, v.mean())}%${if (protects8715(v)) "/BINDS" else ""}" } } +
        " ${targetPendingLine9465()} rule=each gate's refused coins replayed from the ruling under the target exit (stop 15, trail 15 from +25, 30 min); a learned door binds only on this record}"

    // ── V5.0.9465: the existing target book owns a bounded, checkpointed maturity outbox. ──
    internal const val TARGET_PENDING_KEY_9465 = "gate_target_pending_9465"
    internal const val TARGET_RECIPE_9465 = "EDGE9248_V9308_ENTRY5S_WINDOW60S_STOP15_TRAIL15_ARM25_HOLD30M_COST3"
    internal const val MAX_TARGET_PENDING_9465 = 6_000 // ForwardCheckpoint8401's existing observation-row budget.
    internal const val TARGET_RETENTION_MS_9465 = 70L * 60_000L // existing pending-mint retention, not an exit horizon.
    private const val TARGET_RETRY_MS_9465 = 60_000L
    private const val TARGET_DRAIN_9465 = 32 // existing forward-outbox slice; never runs on the execution thread.
    private const val TARGET_RECEIPT_PREFIX_9465 = "gate_target_receipt_9465|"
    private const val TARGET_COIN_PREFIX_9465 = "gate_target_coin_9465|"

    /** No hash or truncated mint is economic identity. Provenance is the immutable decision precursor, not current mode. */
    internal data class TargetId9465(val gate: String, val lane: String, val mint: String, val atMs: Long,
        val recipe: String = TARGET_RECIPE_9465, val provenance: String = "{}") {
        fun tuple9465(): JSONArray = JSONArray().put(gate).put(lane).put(mint).put(atMs).put(recipe).put(provenance)
        fun receipt9465(): String = TARGET_RECEIPT_PREFIX_9465 + storageIdentity9465(tuple9465())
    }
    internal data class PendingTarget9465(val id: TargetId9465, val registeredAtMs: Long, val allLanes: Boolean,
        val nextReadAtMs: Long = 0L)
    internal data class TargetCheckpoint9465(val rows: List<PendingTarget9465>, val capacityUnknown: Long,
        val invalidUnknown: Long, val expiredUnknown: Long)
    internal enum class Registration9465 { REGISTERED, ALREADY_PENDING, CAPACITY_UNKNOWN, INVALID_UNKNOWN }
    private val pendingTargetLock9465 = Any()
    private val pendingTargets9465 = LinkedHashMap<TargetId9465, PendingTarget9465>()
    private val targetDraining9465 = AtomicBoolean(false)
    private var targetCapacityUnknown9465 = 0L
    private var targetInvalidUnknown9465 = 0L
    private var targetExpiredUnknown9465 = 0L
    private val targetRetries9465 = AtomicLong(0L)

    /** SQLite keys use escaped UTF-16 surrogates, so malformed text cannot collide during UTF-8 transport. */
    private fun storageIdentity9465(tuple: JSONArray): String = buildString {
        for (c in tuple.toString()) if (c in '\uD800'..'\uDFFF') append("\\u").append(c.code.toString(16).padStart(4, '0')) else append(c)
    }

    /** Tiny in-memory enrollment only. Called before bookedNet7997 under the producer's checkpoint monitor. */
    internal fun registerTarget9465(gate: String, lane: String, mint: String, atMs: Long, registeredAtMs: Long,
        allLanes: Boolean = true, provenance: String = "{}", recipe: String = TARGET_RECIPE_9465): Registration9465 =
        synchronized(pendingTargetLock9465) {
            val id = TargetId9465(gate, lane, mint, atMs, recipe, provenance)
            if (!validTarget9465(id) || registeredAtMs < atMs) {
                targetInvalidUnknown9465++; return@synchronized Registration9465.INVALID_UNKNOWN
            }
            if (pendingTargets9465.containsKey(id)) return@synchronized Registration9465.ALREADY_PENDING
            // Capacity is disclosed and independent of the future return. Never evict a loser to retain a winner.
            if (pendingTargets9465.size >= MAX_TARGET_PENDING_9465) {
                targetCapacityUnknown9465++; return@synchronized Registration9465.CAPACITY_UNKNOWN
            }
            pendingTargets9465[id] = PendingTarget9465(id, registeredAtMs, allLanes)
            Registration9465.REGISTERED
        }

    private fun validTarget9465(id: TargetId9465): Boolean = id.gate.isNotBlank() && id.gate.length <= 512 &&
        id.lane.isNotBlank() && id.lane.length <= 128 && id.mint.isNotBlank() && id.mint.length <= 256 &&
        id.atMs > 0L && id.atMs <= Long.MAX_VALUE - TARGET_RETENTION_MS_9465 && id.recipe.isNotBlank() &&
        id.recipe.length <= 256 && id.provenance.length <= 2_048 && try { JSONObject(id.provenance); true } catch (_: Exception) { false }

    /** Carries metadata only: no bars, features or duplicated Obs objects. Same atomic producer checkpoint as bookedNet. */
    internal fun encodePendingTargets9465(): String = synchronized(pendingTargetLock9465) {
        // The measured 6,000-row JSON form allocated 16.5 MB per checkpoint. Stream the same exact fields instead;
        // writeUTF/readUTF preserve every UTF-16 code unit, including isolated surrogates. No hashed identity.
        val bytes = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(bytes)).use { out ->
            out.writeInt(2); out.writeInt(pendingTargets9465.size)
            out.writeLong(targetCapacityUnknown9465); out.writeLong(targetInvalidUnknown9465); out.writeLong(targetExpiredUnknown9465)
            for (p in pendingTargets9465.values) {
                val id = p.id
                out.writeUTF(id.gate); out.writeUTF(id.lane); out.writeUTF(id.mint); out.writeLong(id.atMs)
                out.writeUTF(id.recipe); out.writeUTF(id.provenance)
                out.writeLong(p.registeredAtMs); out.writeBoolean(p.allLanes); out.writeLong(p.nextReadAtMs)
            }
        }
        "GT9465:2:" + Base64.getEncoder().encodeToString(bytes.toByteArray())
    }

    /** Validate the whole transport before any observation or queue restore side effect. Missing legacy key means no queue. */
    internal fun validatedPendingTargets9465(raw: String?): TargetCheckpoint9465 {
        if (raw.isNullOrBlank()) return TargetCheckpoint9465(emptyList(), 0L, 0L, 0L)
        try {
            if (raw.startsWith("GT9465:")) {
                require(raw.startsWith("GT9465:2:") && raw.length <= 32_000_000)
                val bytes = Base64.getDecoder().decode(raw.substring(9))
                DataInputStream(GZIPInputStream(ByteArrayInputStream(bytes))).use { input ->
                    require(input.readInt() == 2)
                    val n = input.readInt(); require(n in 0..MAX_TARGET_PENDING_9465)
                    val cap = input.readLong(); val invalid = input.readLong(); val expired = input.readLong()
                    require(cap >= 0L && invalid >= 0L && expired >= 0L)
                    val ids = HashSet<TargetId9465>(); val restored = ArrayList<PendingTarget9465>(n)
                    repeat(n) {
                        val id = TargetId9465(input.readUTF(), input.readUTF(), input.readUTF(), input.readLong(), input.readUTF(), input.readUTF())
                        val p = PendingTarget9465(id, input.readLong(), input.readBoolean(), input.readLong())
                        require(validTarget9465(id) && p.registeredAtMs >= id.atMs && p.nextReadAtMs >= 0L && ids.add(id))
                        restored.add(p)
                    }
                    require(input.read() == -1) // validates the complete gzip/CRC and rejects trailing payload.
                    return TargetCheckpoint9465(restored, cap, invalid, expired)
                }
            }
            // Initial 9465 JSON snapshots remain readable; publishing the compact form cannot strand their receipts.
            val o = JSONObject(raw); require(o.getInt("v") == 1)
            val rows = o.getJSONArray("rows"); require(rows.length() <= MAX_TARGET_PENDING_9465)
            val ids = HashSet<TargetId9465>(); val restored = ArrayList<PendingTarget9465>(rows.length())
            for (i in 0 until rows.length()) {
                val a = rows.getJSONArray(i); require(a.length() == 9)
                val id = TargetId9465(a.getString(0), a.getString(1), a.getString(2), a.getLong(3), a.getString(4), a.getString(5))
                val p = PendingTarget9465(id, a.getLong(6), a.getBoolean(7), a.getLong(8))
                require(validTarget9465(id) && p.registeredAtMs >= id.atMs && p.nextReadAtMs >= 0L && ids.add(id))
                restored.add(p)
            }
            val cap = o.getLong("capacityUnknown"); val invalid = o.getLong("invalidUnknown"); val expired = o.getLong("expiredUnknown")
            require(cap >= 0L && invalid >= 0L && expired >= 0L)
            return TargetCheckpoint9465(restored, cap, invalid, expired)
        } catch (e: Exception) { throw IllegalArgumentException("FORWARD_TARGET_CHECKPOINT_INVALID_9465", e) }
    }

    internal fun restorePendingTargets9465(checkpoint: TargetCheckpoint9465) = synchronized(pendingTargetLock9465) {
        // attach blocks new observations until this succeeds; never merge guessed clocks with a prior receipt.
        pendingTargets9465.clear(); checkpoint.rows.forEach { pendingTargets9465[it.id] = it }
        targetCapacityUnknown9465 = checkpoint.capacityUnknown; targetInvalidUnknown9465 = checkpoint.invalidUnknown
        targetExpiredUnknown9465 = checkpoint.expiredUnknown
    }

    internal fun targetPendingLine9465(): String = synchronized(pendingTargetLock9465) {
        "maturity9465[pending=${pendingTargets9465.size}/$MAX_TARGET_PENDING_9465 capacityUnknown=$targetCapacityUnknown9465 " +
            "invalidUnknown=$targetInvalidUnknown9465 expiredUnknown=$targetExpiredUnknown9465 retries=${targetRetries9465.get()}]"
    }

    /** The boundary is replaceable in host tests; production uses the existing atomic learning store. */
    internal interface TargetStore9465 {
        fun ready(): Boolean
        /** Null is an observed absent row; unavailable reads throw and are retried. */
        fun read(key: String): String?
        fun commit(receipt: String, blobs: Map<String, String>): LearningPersistence.Commit8090
        fun save(blobs: Map<String, String>): Boolean
    }
    private object DurableTargetStore9465 : TargetStore9465 {
        override fun ready() = LearningPersistence.ready()
        override fun read(key: String): String? {
            check(ready())
            val raw = LearningPersistence.load(key)
            check(!LearningPersistence.readFailed8086(key))
            return raw
        }
        override fun commit(receipt: String, blobs: Map<String, String>) = LearningPersistence.commitOnce8090(receipt, blobs)
        override fun save(blobs: Map<String, String>) = LearningPersistence.saveTogetherVerified8386(blobs)
    }

    private data class UncertainTarget9465(val receipt: String, val changes: Map<String, Stat8418>, val store: TargetStore9465,
        val identity9528: TargetId9465)
    private var uncertainTarget9465: UncertainTarget9465? = null
    /** A DB acknowledgment can fail after commit. Resolve that receipt before any later book writer can overwrite it. */
    private fun resolveUncertain9465(): Boolean {
        val u = uncertainTarget9465 ?: return true
        return try {
            if (!u.store.ready()) return false
            if (u.store.read(u.receipt) != null) {
                u.changes.forEach { (k, st) -> book[k] = st }
                if (u.changes.isNotEmpty()) targetBooked9462.incrementAndGet()
                // Reporting reads the committed outcome, never a newer replay after an uncertain acknowledgement.
                try {
                    val outcome = u.store.read(u.receipt + "|outcome")
                    if (outcome == null) GrowthReplayEvidence9528.unavailableReceipt9528()
                    else publishGrowth9528(u.identity9528, outcome)
                } catch (_: Exception) { GrowthReplayEvidence9528.unavailableReceipt9528() }
            }
            uncertainTarget9465 = null
            true
        } catch (_: Exception) { false }
    }

    /** Same matured population for early stops, late runners and late losses. No early outcome can acquire authority. */
    internal fun drainTargets9465(nowMs: Long,
        prints: (String, Long, Long) -> List<Pair<Long, Double>>? = LaunchHour8628::prints9248,
        store: TargetStore9465 = DurableTargetStore9465, receiptClock9465: () -> Long = { nowMs }): Int {
        if (!targetDraining9465.compareAndSet(false, true)) return 0
        var acknowledged = 0
        try {
            if (!store.ready()) return 0
            val slice = synchronized(pendingTargetLock9465) {
                pendingTargets9465.values.asSequence().filter { nowMs >= it.registeredAtMs && nowMs >= EdgeTruth9248.pathEnd9308(it.id.atMs) &&
                    nowMs >= it.nextReadAtMs }.take(TARGET_DRAIN_9465).toList()
            }
            for (p in slice) {
                val id = p.id
                var readFailed = false
                val cutoff = minOf(nowMs, EdgeTruth9248.pathEnd9308(id.atMs))
                val path = if (id.recipe == TARGET_RECIPE_9465) try {
                    // A provider may have backfilled beyond this call's cutoff; later evidence cannot leak into this grade.
                    prints(id.mint, id.atMs, cutoff)?.filter { it.first in id.atMs..cutoff }
                } catch (_: Exception) { readFailed = true; null } else null
                val replay = if (!path.isNullOrEmpty()) EdgeTruth9248.replay9308(path, id.atMs) else null
                val net = replay?.completedNet?.takeIf { it.isFinite() }
                val expired = nowMs - id.atMs >= TARGET_RETENTION_MS_9465
                if (net == null && !expired) { retryTarget9465(p, nowMs); continue }
                val status = when {
                    id.recipe != TARGET_RECIPE_9465 -> "UNKNOWN_RECIPE"
                    readFailed -> "READ_UNAVAILABLE"
                    path.isNullOrEmpty() -> "NO_TAPE"
                    replay == null -> "NO_IDENTIFIABLE_ENTRY_OR_PATH"
                    else -> replay.status
                }
                val result = JSONObject().put("recipe", id.recipe).put("decisionAtMs", id.atMs)
                    .put("registeredAtMs", p.registeredAtMs).put("availableAtMs", maxOf(nowMs, receiptClock9465())).put("cutoffMs", cutoff)
                    .put("status", status).put("known", net != null).put("provenance", JSONObject(id.provenance))
                if (net != null) result.put("net", net)
                if (replay != null) result.put("entryMs", replay.entryMs).put("quoteMs", replay.quoteMs)
                    .put("witnessMs", replay.witnessMs).put("maxGapMs", replay.maxGapMs)
                val committed = commitTarget9465(p, net, result.toString(), store)
                if (committed == LearningPersistence.Commit8090.RETRY) { retryTarget9465(p, nowMs); continue }
                synchronized(pendingTargetLock9465) {
                    if (pendingTargets9465.remove(id) != null) {
                        acknowledged++
                        if (net == null) { targetExpiredUnknown9465++; targetNoTape9462.incrementAndGet() }
                    }
                }
            }
        } finally { targetDraining9465.set(false) }
        return acknowledged
    }

    private fun retryTarget9465(p: PendingTarget9465, nowMs: Long) = synchronized(pendingTargetLock9465) {
        if (pendingTargets9465.containsKey(p.id)) pendingTargets9465[p.id] = p.copy(nextReadAtMs = nowMs + TARGET_RETRY_MS_9465)
        targetRetries9465.incrementAndGet()
    }

    private fun copyStat9465(st: Stat8418?): Stat8418 = Stat8418().also { out -> if (st != null) synchronized(st) {
        out.n = st.n; out.sum = st.sum; out.sumSq = st.sumSq; out.wins = st.wins; out.runners = st.runners
    } }

    private fun commitTarget9465(p: PendingTarget9465, net: Double?, result: String, store: TargetStore9465): LearningPersistence.Commit8090 =
        synchronized(bookLock9465) {
            if (!resolveUncertain9465() || !load9465(store)) return@synchronized LearningPersistence.Commit8090.RETRY
            try {
                val id = p.id; val receipt = id.receipt9465()
                // Exact persisted coin/window identity survives restart; different lanes do not manufacture extra coins.
                val coinKey = TARGET_COIN_PREFIX_9465 + storageIdentity9465(JSONArray().put(id.gate).put(id.mint).put(id.recipe))
                val prior = if (net != null && p.allLanes) store.read(coinKey)?.let { raw ->
                    val a = JSONArray(raw); require(a.length() <= 16)
                    (0 until a.length()).map { a.getLong(it).also { t -> require(t > 0L) } }
                }.orEmpty() else emptyList()
                // The original ruling owns the coin window. A longer lane/advisory booking cannot create a second
                // coin merely because its label registered later; registeredAtMs remains availability provenance.
                val all = net != null && p.allLanes && prior.none { kotlin.math.abs(id.atMs - it) < COIN_WINDOW_MS_8717 }
                val changes = LinkedHashMap<String, Stat8418>()
                if (net != null) for (k in listOfNotNull((TARGET_PREFIX_9462 + id.gate).takeIf { all }, TARGET_PREFIX_9462 + key(id.gate, id.lane))) {
                    if (!book.containsKey(k) && book.size + changes.keys.count { !book.containsKey(it) } >= MAX_KEYS_8418 * 2) continue
                    val st = copyStat9465(book[k]); st.add(net, net >= 100.0)
                    if (!st.sum.isFinite() || !st.sumSq.isFinite()) return@synchronized LearningPersistence.Commit8090.RETRY
                    changes[k] = st
                }
                val blobs = linkedMapOf(receipt + "|outcome" to result)
                if (changes.isNotEmpty()) blobs[PERSIST_KEY_8418] = encodeBook9465(changes)
                if (all) {
                    val keep = prior.filter { it >= id.atMs - TARGET_RETENTION_MS_9465 - COIN_WINDOW_MS_8717 }.toMutableList()
                    keep.add(id.atMs); require(keep.size <= 16)
                    blobs[coinKey] = JSONArray(keep).toString()
                }
                uncertainTarget9465 = UncertainTarget9465(receipt, changes, store, id)
                val ack = store.commit(receipt, blobs)
                if (ack == LearningPersistence.Commit8090.COMMITTED) {
                    changes.forEach { (k, st) -> book[k] = st }
                    if (net != null) targetBooked9462.incrementAndGet()
                    publishGrowth9528(id, result)
                }
                if (ack != LearningPersistence.Commit8090.RETRY) uncertainTarget9465 = null
                ack
            } catch (_: Exception) { LearningPersistence.Commit8090.RETRY }
        }

    /** A bounded diagnostic observer cannot change the existing aggregate commit or its authority. */
    private fun publishGrowth9528(id: TargetId9465, result: String) {
        try { GrowthReplayEvidence9528.committed9528(id.gate, id.lane, id.mint, id.atMs, id.recipe, id.provenance, result) }
        catch (_: Exception) { /* The durable receipt remains the source of truth. */ }
    }

    private const val COIN_WINDOW_MS_8717 = 15L * 60_000L
    private val coinSeen8717 = ConcurrentHashMap<String, Long>()

    /** Is this the first label of ([gate], [mint]) inside the window? (Marks it seen.) */
    internal fun firstForCoin8717(gate: String, mint: String, nowMs: Long): Boolean {
        if (coinSeen8717.size > 8_000) coinSeen8717.entries.removeIf { nowMs - it.value > COIN_WINDOW_MS_8717 }
        val k = "$gate|$mint"
        val last = coinSeen8717[k]
        if (last != null && nowMs - last in 0L until COIN_WINDOW_MS_8717) return false
        coinSeen8717[k] = nowMs
        return true
    }

    fun noteAttached8418() { attached.incrementAndGet() }

    /** Pure-ish (V5.0.8856): [k]'s followed record as a [Stat8418] once it holds [TrajectoryVerdict8855.GATE_MIN_N_8856], else null. */
    internal fun followed8856(k: String): Stat8418? {
        val a = try { TrajectoryVerdict8855.gateStat8856(k) } catch (_: Throwable) { null } ?: return null
        if (a[0] < TrajectoryVerdict8855.GATE_MIN_N_8856) return null
        return Stat8418().also { c -> c.n = a[0]; c.sum = a[1]; c.sumSq = a[2]; c.wins = a[3]; c.runners = a[4] }
    }

    private val coinFollowed8856 = ConcurrentHashMap<String, Long>()

    /**
     * V5.0.8856 — ForwardReturnLabeler7731.gradeTrajectory8851: the decision of [mint] in [lane] that [gate] ruled on (and
     * [advisory], a door lane authority overrode) now holds [new]; it held [old] at its last filing (NaN = first filing).
     * Files the lane's record always and the all-lanes record for one decision per coin and gate (the 8717 rule), decided
     * at the first filing and carried in [flags] (bit 0 decided, bit 1 gate, bit 2 advisory) so every revision reaches the
     * same records. Returns the flags to keep on the observation.
     */
    fun follow8856(gate: String, advisory: String, lane: String, mint: String, old: Double, new: Double, flags: Int, nowMs: Long): Int {
        if (!new.isFinite()) return flags
        val adv = advisory.takeIf { it.isNotEmpty() && it != gate }.orEmpty()
        var f = flags
        if ((f and 1) == 0) {
            f = 1
            if (gate.isNotEmpty() && firstFollowed8856(gate, mint, nowMs)) f = f or 2
            if (adv.isNotEmpty() && firstFollowed8856(adv, mint, nowMs)) f = f or 4
        }
        val was = if ((flags and 1) == 0) Double.NaN else old
        if (gate.isNotEmpty()) {
            if ((f and 2) != 0) TrajectoryVerdict8855.reviseGate8856(gate, was, new)
            TrajectoryVerdict8855.reviseGate8856(key(gate, lane), was, new)
        }
        if (adv.isNotEmpty()) {
            if ((f and 4) != 0) TrajectoryVerdict8855.reviseGate8856(adv, was, new)
            TrajectoryVerdict8855.reviseGate8856(key(adv, lane), was, new)
        }
        return f
    }

    private fun firstFollowed8856(gate: String, mint: String, nowMs: Long): Boolean {
        if (mint.isBlank()) return true
        if (coinFollowed8856.size > 8_000) coinFollowed8856.entries.removeIf { nowMs - it.value > COIN_WINDOW_MS_8717 }
        val k = "$gate|$mint"
        val last = coinFollowed8856[k]
        if (last != null && nowMs - last in 0L until COIN_WINDOW_MS_8717) return false
        coinFollowed8856[k] = nowMs
        return true
    }

    /** A copy of the record of [gate] (in [lane] when given), or null. */
    fun stat8418(gate: String, lane: String? = null): Stat8418? {
        load()
        // V5.0.8856 — a gate that holds enough followed decisions is read on the followed clock (TrajectoryVerdict8855)
        followed8856(if (lane == null) gate else key(gate, lane))?.let { return it }
        val st = book[if (lane == null) gate else key(gate, lane)] ?: return null
        return synchronized(st) { Stat8418().also { c -> c.n = st.n; c.sum = st.sum; c.sumSq = st.sumSq; c.wins = st.wins; c.runners = st.runners } }
    }

    /**
     * V5.0.8696 §ONE_RULE_FOR_EVERY_SELECTION_GATE — owner: "the structural risk gate has to either be fixed, fed the correct
     * data we already hold, redesigned or retired. same for other chokes and blockers. we can't keep refusing good trades".
     * A gate that judges whether a coin will PAY (structure, entry state, a loss lock, a consensus forecast) binds only
     * until its own graded refusals prove it refuses winners: this lane's record, or the gate's record across all lanes
     * ([refusesWinners8418]: 100+ graded, mean - SE > +2 % net, the robust read). Integrity gates (safety, sellability,
     * price, cost, wallet) never come here. Replaces the per-gate copies 8690 added (RebuyLockout8019, FinalDecisionGate,
     * LaneAuthority8577's expert doors) and the "nothing overrides" structural refusal.
     */
    fun selectionGateRetired8696(reason: String, lane: String = ""): Boolean {
        val gate = FdgGate8365.gateKey8392(reason)
        val retired = (lane.isNotBlank() && refusesWinners8418(stat8418(gate, lane))) || refusesWinners8418(stat8418(gate))
        if (retired) try { PipelineHealthCollector.labelInc("SELECTION_GATE_RETIRED_BY_RECORD_8696_$gate") } catch (_: Throwable) {}
        return retired
    }

    /**
     * V5.0.8755 — owner (asked whether the structural-risk check may lose its veto when its record shows it costs runners): "build
     * it all now". 8753 report: the structural-risk door refused 35 coins that went on +3.1 % with 11 % runners (NEUTRAL) and 19 of
     * the 101 missed 4x runners in 24 h. It is a selection judgement (valuation air, thin-liquidity run-up), not the safety door.
     * It now binds only while its own graded refusals PROTECT (refused mean + SE < 0, this lane's record at 40+, else all lanes);
     * a thin record (< 40) still binds. Rugcheck, authorities, LP and sellability are the safety door, which this never touches.
     */
    fun structureBindsByRecord8755(reason: String, lane: String): Boolean {
        val gate = FdgGate8365.gateKey8392(reason)
        val st = stat8418(gate, lane)?.takeIf { it.n >= 40.0 } ?: stat8418(gate) ?: return true
        if (st.n < 40.0) return true
        val binds = structureBinds9023(st.n, st.mean(), st.se(), st.runners)
        if (!binds) try { PipelineHealthCollector.labelInc("STRUCTURAL_RISK_RELEASED_BY_RECORD_8755") } catch (_: Throwable) {}
        return binds
    }

    /**
     * V5.0.9023 §A_DOOR_THAT_REFUSES_RUNNERS_IS_NOT_PROTECTING — owner, 26 Nov 01:35: "why aren't we buying the big winners".
     * 5.0.9020 runner trace (200 runners): 53 wrongly refused, the structural-risk judgement (stage RUG_PRONE — valuation air,
     * a thin-liquidity run-up; not the safety door) the largest cause at 15. Its record bound it on the mean alone
     * (mean + SE < 0), and a mean is negative for any cohort of small coins while the runners sit in its tail. Pure: it
     * binds on a mature record only when the mean proves a loss AND fewer than [STRUCTURE_RUNNER_SHARE_9023] of what it
     * refused went on to run (+100 %). RugCheck, authorities, LP and sellability are the safety door, untouched.
     */
    const val STRUCTURE_RUNNER_SHARE_9023 = 0.05
    fun structureBinds9023(n: Double, mean: Double, se: Double, runners: Double): Boolean =
        n > 0.0 && mean.isFinite() && se.isFinite() && mean + se < 0.0 && (runners / n) < STRUCTURE_RUNNER_SHARE_9023

    /** FdgGate8365: does [reason]'s own lane record of graded refusals prove it refuses winners (100+, robust)? */
    fun retiresAt100_8418(reason: String, lane: String): Boolean {
        val retired = refusesWinners8418(stat8418(FdgGate8365.gateKey8392(reason), lane))
        if (retired) try { PipelineHealthCollector.labelInc("GATE_OUTCOME_RETIRES_8418_${FdgGate8365.gateKey8392(reason)}") } catch (_: Throwable) {}
        return retired
    }

    /** V5.0.8438 — DiagnosisBrief8438: every gate's all-lane record (copies), largest first. */
    fun ledger8438(): List<Pair<String, Stat8418>> {
        load()
        return book.entries.filter { !it.key.contains('@') && !it.key.startsWith(TARGET_PREFIX_9462) }.map { (k, st) ->
            k to synchronized(st) { Stat8418().also { c -> c.n = st.n; c.sum = st.sum; c.sumSq = st.sumSq; c.wins = st.wins; c.runners = st.runners } }
        }.sortedByDescending { it.second.n }
    }

    fun statusLine8418(): String {
        load()
        fun fmt(k: String, st: Stat8418): String = synchronized(st) {
            val flag = when {
                refusesWinners8418(st) -> " REFUSES_WINNERS"
                st.n >= 40.0 && st.mean() + st.se() < -2.0 -> " refuses_losers"
                else -> ""
            }
            "$k n${st.n.toInt()}/${"%+.1f".format(st.mean())}%/wr${(st.wins * 100.0 / st.n.coerceAtLeast(1.0)).toInt()}%/run${(st.runners * 100.0 / st.n.coerceAtLeast(1.0)).toInt()}%$flag"
        }
        val admit = book[ADMIT_GATE_8418]?.let { fmt(ADMIT_GATE_8418, it) } ?: "$ADMIT_GATE_8418 n0"
        val gates = book.entries.filter { !it.key.contains('@') && it.key != ADMIT_GATE_8418 && !it.key.startsWith(TARGET_PREFIX_9462) }
            .sortedByDescending { it.value.n }.take(14).joinToString(" · ") { fmt(it.key, it.value) }.ifBlank { "none graded yet" }
        return "gateOutcome8418[attached=${attached.get()} booked=${booked.get()} $admit | $gates] " + targetLine9462()
    }

    // ── persistence (LearningPersistence; never reset) ──

    private fun load() { load9465(DurableTargetStore9465) }

    private fun load9465(store: TargetStore9465): Boolean {
        if (loaded) return true
        return synchronized(bookLock9465) {
            if (loaded) return@synchronized true
            try {
                if (!store.ready()) return@synchronized false
                val raw = store.read(PERSIST_KEY_8418)
                val rows = ArrayList<Pair<String, Stat8418>>()
                raw?.lineSequence()?.filter { it.isNotBlank() }?.forEach { line ->
                    val f = line.split('\t'); require(f.size == 6)
                    val v = f.drop(1).map { it.toDouble() }; require(v.all { it.isFinite() } && v[0] >= 0.0 && v[2] >= 0.0)
                    rows.add(f[0] to Stat8418().also { it.n = v[0]; it.sum = v[1]; it.sumSq = v[2]; it.wins = v[3]; it.runners = v[4] })
                }
                for ((k, old) in rows) {
                    val st = book.getOrPut(k) { Stat8418() }
                    synchronized(st) { st.n += old.n; st.sum += old.sum; st.sumSq += old.sumSq; st.wins += old.wins; st.runners += old.runners }
                }
                // superseded by V5.0.9465 — loaded = true before a failed read allowed an empty/partial overwrite.
                loaded = true
                true
            } catch (_: Exception) { false }
        }
    }

    private fun encodeBook9465(changes: Map<String, Stat8418> = emptyMap()): String {
        val keys = LinkedHashSet(book.keys); keys.addAll(changes.keys)
        return keys.joinToString("\n") { k ->
            val st = changes[k] ?: book.getValue(k)
            synchronized(st) { "$k\t${st.n}\t${st.sum}\t${st.sumSq}\t${st.wins}\t${st.runners}" }
        }
    }

    fun save() { checkpointBook9465(DurableTargetStore9465) }

    internal fun checkpointBook9465(store: TargetStore9465): Boolean = synchronized(bookLock9465) {
        if (!loaded || !resolveUncertain9465()) return@synchronized false
        // superseded by V5.0.9465 — LearningPersistence.save(PERSIST_KEY_8418, body) could enqueue a stale snapshot.
        try { store.save(mapOf(PERSIST_KEY_8418 to encodeBook9465())) } catch (_: Exception) { false }
    }

    internal fun resetForTests8418() {
        synchronized(bookLock9465) {
            coinSeen8717.clear(); coinFollowed8856.clear(); book.clear(); booked.set(0); attached.set(0); loaded = true
            uncertainTarget9465 = null; targetBooked9462.set(0L); targetNoTape9462.set(0L)
        }
        synchronized(pendingTargetLock9465) {
            pendingTargets9465.clear(); targetCapacityUnknown9465 = 0L; targetInvalidUnknown9465 = 0L; targetExpiredUnknown9465 = 0L
            targetRetries9465.set(0L)
        }
    }
    internal fun restartTargetForTests9465() { resetForTests8418(); loaded = false }
    internal fun targetStatForTests9465(gate: String, lane: String? = null): Stat8418? = targetStat9462(gate, lane)
}
