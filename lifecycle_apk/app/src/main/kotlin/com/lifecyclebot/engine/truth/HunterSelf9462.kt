package com.lifecyclebot.engine.truth

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9462 §THE_HUNTER_TRAINS_ITSELF_ON_THE_TAPE_IT_TRADES — owner, 12 Dec 23:31: "rebuild the fucking runner hunter and
 * scanners"; 13 Dec 00:33: "everything is meant to be built from a first trade mindset and then self improve from there";
 * 01:14: "do all 4 now". The shipped trees were fit on launches of 22 Nov - 4 Dec and never change. On the phone their picks
 * no longer select: the 00:46 report (5.0.9460) reads forward picks n840 +3.3 +- 3.2 % against every first cross n9,952
 * +3.6 +- 1.0 %, so a pick's own record (+3.3 % net) does not clear its round trip and the grab lane refuses it
 * (PICK:ECONOMICS_1_5X_COST 11). A retrain off the phone needs an export the owner has to send each time.
 *
 * The hunter already grades every scored moment of every coin it tracks on that coin's own 10-second bars under the target
 * exit (RunnerHunter9230.grade9230: stop 15 %, trail 15 % from +25 %, 3 % cost, entered at the first retained close after receipt). Each graded
 * moment is now kept as a training row (the features the model saw, that net, the coin's birth), newest [MAX_ROWS_9462], saved
 * across restarts. Once [MIN_ROWS_9462] rows are held and every [RETRAIN_NEW_ROWS_9462] new rows after, trees are fit on the
 * oldest 70 % (TreeRanker8737.train8737, nets clipped to -30..+150 so one coin cannot own the fit) and judged on the newest
 * whole later mint-days. Each timely choice is compared with both controls for that same full mint.
 * No gain on another mint can excuse a worse choice. Counts refer to simulated target exits.
 * Otherwise the shipped trees keep serving. Re-judged at every retrain, so it follows the tape. First trade: the shipped model.
 */
object HunterSelf9462 {
    internal const val MAX_ROWS_9462 = 8_000
    internal const val MIN_ROWS_9462 = 800
    internal const val RETRAIN_NEW_ROWS_9462 = 250
    internal const val MIN_VAL_PICKS_9462 = 40
    private const val TREES_9462 = 80
    private const val FILE_9462 = "hunter_self_rows_9462.bin"
    private const val MAGIC_9462 = 0x48533932

    internal const val FEATURE_RECIPE_9465 = "HUNTER9230_45_V1_DOUBLE_LIVE_FLOAT_TRAIN"
    internal const val TARGET_RECIPE_9465 = "HUNTER9230_FIRST_CLOSE_AFTER_RECEIPT_STOP15_ARM25_GIVE15_COST3_WITNESSED_V3"
    private const val MAGIC_9465 = 0x48533935

    /** decisionMs is the closed bar's chain clock; observedMs is when this process scored it; labelAvailableMs is
     * when the owner could grade the retained path. Observation is therefore at/after the bar, never an earlier quote. */
    data class Observation9465(val mint: String, val decisionMs: Long, val observedMs: Long, val labelAvailableMs: Long,
        val threshold: Int, val receipt: String, val featureRecipe: String, val targetRecipe: String,
        val producerGeneration: String, val marketFamily: String, val timely: Boolean,
        val exactX: DoubleArray, val peak: Double, val lineNet9470: Double = Double.NaN)

    // superseded by V5.0.9465 — Row9462(x,y,birth) remains the legacy codec/diagnostic constructor, not causal serving evidence.
    class Row9462(val x: FloatArray, val y: Float, val bornMs: Long, val observation9465: Observation9465? = null)
    private val NO_FLOATS_9729 = FloatArray(0)
    private val NO_DOUBLES_9729 = DoubleArray(0)
    data class Validation9465(val trainRows: Int, val trainMints: Int, val testRows: Int, val testMints: Int,
        val selected: Int, val unknownSelected: Int, val unknownBaseline: Int, val unknownShipped: Int,
        val firstTestDecisionMs: Long, val lastTrainLabelMs: Long, val trainDays: List<Long>, val testDays: List<Long>)
    class Stat9462(val n: Int, val mean: Double, val se: Double, val won25: Int, val won200: Int, val wins: Int = 0,
                   val netSum: Double = 0.0, val ordinaryWinMean: Double = Double.NaN)
    class Self9462(val model: TreeRanker8737.Model, val cut: Double, val picks: Stat9462, val all: Stat9462, val shipped: Stat9462,
                   val rows: Int, val atMs: Long, val serving: Boolean,
                   val generation9465: String = "SELF9465/" + java.util.UUID.randomUUID().toString(),
                   val validation9465: Validation9465? = null, val peak2xRate9465: Double = Double.NaN) {
        val producer9465 = HunterTape9384.Model9465(HunterTape9384.Source9465.SELF, generation9465, FEATURE_RECIPE_9465,
            picks.n, picks.mean, picks.se, peak2xRate9465)
    }

    // V5.0.9729 — each row's exact features live outside the heap; the single-precision copy is made from them when the row is
    // read (it is that cast, checked bit for bit before a row is packed). 9.7 MB of arrays in the 24 Dec heap map.
    private val rows = com.lifecyclebot.engine.truth.NativeRowList9729<Row9462>(
        numbers = { r -> r.observation9465?.exactX?.takeIf { e -> e.size == r.x.size && e.indices.all { e[it].toFloat().toRawBits() == r.x[it].toRawBits() } } },
        strip = { r -> Row9462(NO_FLOATS_9729, r.y, r.bornMs, r.observation9465!!.copy(exactX = NO_DOUBLES_9729)) },
        fill = { r, x -> Row9462(FloatArray(x.size) { x[it].toFloat() }, r.y, r.bornMs, r.observation9465!!.copy(exactX = x)) },
    )
    init { com.lifecyclebot.engine.truth.NativeMemory9729.holder("hunterRows") { synchronized(rows) { rows.bytes() } } }
    private data class ObservationKey9465(val mint: String, val receipt: String)
    private val rowKeys9465 = HashSet<ObservationKey9465>()
    private val saving9465 = AtomicBoolean(false)
    private val newSince = AtomicLong(0L)
    private val training = AtomicBoolean(false)
    private val trainRuns = AtomicLong(0L)
    @Volatile private var self: Self9462? = null
    @Volatile private var lastSaveMs = 0L
    @Volatile private var loaded = false
    @Volatile private var lastWhy = "-"

    /** The self-trained model while its walk-forward says it selects; null: the shipped trees serve. */
    fun serving9462(): Self9462? = self?.takeIf { it.serving }

    /** Legacy fixture intake. Live observations use addObservation9465 and always read real heap. */
    internal fun addRow9462(x: DoubleArray?, net: Double, bornMs: Long, availableMiB9481: Long? = null) {
        if (x == null || !net.isFinite()) return
        synchronized(rows) {
            if (rows.isNotEmpty() && rows[0].x.size != x.size) rows.clear()   // the feature list changed with a build
            rows.add(Row9462(FloatArray(x.size) { x[it].toFloat() }, net.toFloat(), bornMs))
            if (rows.size > MAX_ROWS_9462) rows.subList(0, rows.size - MAX_ROWS_9462).clear()
        }
        newSince.incrementAndGet()
        maybeTrain9462(availableMiB9481)
        saveSoon9462()
    }

    /** V5.0.9726 — the market family of a row whose coin pump.fun's program stated is not a Mayhem coin. */
    internal const val ORDINARY_9726 = "PUMP_SOL_ORDINARY_9726"
    @Volatile private var ordinaryRows9726 = 0
    internal fun family9726(mint: String): String =
        if (com.lifecyclebot.network.MayhemMark9726.stated(mint) == false) ORDINARY_9726 else "PUMP_SOL"
    internal fun ordinary9726(r: Row9462): Boolean = r.observation9465?.marketFamily == ORDINARY_9726

    /** The actual scored receipt is the row's identity; repeat checkpoint replay cannot add it twice. Unknown targets stay NaN. */
    internal fun addObservation9465(mint: String, bornMs: Long, score: HunterTape9384.Scored9465,
                                    net: Double, peak: Double, labelAvailableMs: Long, lineNet9470: Double = Double.NaN) {
        val x = score.x9462 ?: return
        val producer = score.producer9465 ?: return
        val decision = score.decisionMs9465 ?: return
        val observed = score.observedMs9465 ?: return
        val receipt = score.receipt9465 ?: return
        val timely = score.timely9465 ?: return
        if (producer.source != HunterTape9384.Source9465.SHIPPED && producer.source != HunterTape9384.Source9465.SELF) return
        val key = ObservationKey9465(mint, receipt)
        synchronized(rows) {
            if (!rowKeys9465.add(key)) return
            val observation = Observation9465(mint, decision, observed, labelAvailableMs, score.thrIdx, receipt,
                producer.featureRecipe, TARGET_RECIPE_9465, producer.generation, family9726(mint), timely, x.copyOf(), peak, lineNet9470)
            rows.add(Row9462(FloatArray(x.size) { x[it].toFloat() }, net.toFloat(), bornMs, observation))
            while (rows.size > MAX_ROWS_9462) rows.removeAt(0).observation9465?.let { rowKeys9465.remove(ObservationKey9465(it.mint, it.receipt)) }
        }
        newSince.incrementAndGet(); maybeTrain9462(); saveSoon9462()
    }

    /** Pure: count, mean, standard error and the owner's winner bands of [nets]. */
    internal fun stat9462(nets: List<Double>): Stat9462 {
        val n = nets.size
        if (n == 0) return Stat9462(0, Double.NaN, Double.NaN, 0, 0)
        val mean = nets.sum() / n
        val se = if (n > 1) kotlin.math.sqrt(nets.sumOf { (it - mean) * (it - mean) } / (n - 1) / n) else Double.NaN
        // Include the small positive exits. Averaging only target-band wins hides the failure mode.
        val ordinary = nets.filter { it > 0.0 && it <= 200.0 }
        return Stat9462(n, mean, se, nets.count { it >= 25.0 && it <= 200.0 }, nets.count { it > 200.0 }, nets.count { it > 0.0 }, nets.sum(), ordinary.average())
    }

    /** Inputs are first timely choices in one held-out PUMP_SOL experiment. Absence is no trade,
     * distinct from an unknown outcome. Keep the incumbent's coverage and each of its paying
     * trades. A new pick has to pay for itself. Check the first crossing on its own clock too.
     * An unchanged book cannot earn replacement merely by avoiding some losing first crosses. */
    internal fun improvesByMint9470(picked: List<Row9462>, baseline: List<Row9462>, shipped: List<Row9462>): Boolean {
        fun index(rows: List<Row9462>): Map<String, Row9462>? {
            val map = HashMap<String, Row9462>()
            for (row in rows) {
                val o = row.observation9465 ?: return null
                if (!o.timely || !o.lineNet9470.isFinite() || o.mint.isBlank() || o.receipt.isBlank() || !row.y.isFinite() ||
                    map.put(o.mint, row) != null) return null
            }
            return map
        }
        val next = index(picked) ?: return false
        val first = index(baseline) ?: return false
        val current = index(shipped) ?: return false
        if (next.size < current.size || !first.keys.containsAll(current.keys)) return false
        for ((mint, old) in current) {
            if ((next[mint]?.y ?: 0f) < old.y) return false
        }
        var betterFirst = first.any { (mint, r) -> mint !in next && r.y < 0f }
        var newTarget = false
        for ((mint, candidate) in next) {
            val cross = first[mint] ?: return false
            val old = current[mint]
            if (candidate.bornMs != cross.bornMs || (old != null && old.bornMs != candidate.bornMs)) return false
            val line = candidate.observation9465!!.lineNet9470
            if (line < cross.observation9465!!.lineNet9470 ||
                (old != null && line < old.observation9465!!.lineNet9470)) return false
            if (candidate.y < cross.y || (old == null && candidate.y <= 0f)) return false
            if (candidate.y > cross.y) betterFirst = true
            if (line > 0.0 && ((candidate.y >= 25f && (old?.y ?: 0f) < 25f) ||
                (candidate.y > 200f && (old?.y ?: 0f) <= 200f))) newTarget = true
        }
        return betterFirst && newTarget
    }

    /** Historical row-only test control for fit9462. Never used by the phone's causal fit. */
    internal fun serves9462(picks: Stat9462, all: Stat9462, shipped: Stat9462): Boolean =
        picks.n >= MIN_VAL_PICKS_9462 && picks.se.isFinite() && picks.mean - picks.se > 0.0 && picks.mean > all.mean &&
            (shipped.n < 20 || !shipped.mean.isFinite() || picks.mean >= shipped.mean)

    /** Pure: fit on the oldest 70 % of [data] (by birth), judge on the newest 30 %; [shippedPick] is the shipped trees' call on a row. */
    internal fun fit9462(data: List<Row9462>, nowMs: Long, shippedPick: (DoubleArray) -> Boolean): Self9462? {
        if (data.size < 100) return null
        val sorted = data.sortedBy { it.bornMs }
        val split = (sorted.size * 0.7).toInt()
        val train = sorted.subList(0, split); val test = sorted.subList(split, sorted.size)
        fun xd(r: Row9462) = DoubleArray(r.x.size) { r.x[it].toDouble() }
        val xs = train.map { xd(it) }
        val model = TreeRanker8737.train8737(xs, train.map { it.y.toDouble().coerceIn(-30.0, 150.0) }, List(train.size) { 1.0 }, nowMs, trees = TREES_9462)
        val trainScores = xs.map { model.predict(it) }.sorted()
        val cut = trainScores[((trainScores.size - 1) * 0.8).toInt()]
        val picked = ArrayList<Double>(); val all = ArrayList<Double>(test.size); val ship = ArrayList<Double>()
        for (r in test) {
            val x = xd(r); val y = r.y.toDouble()
            all.add(y)
            if (model.predict(x) >= cut) picked.add(y)
            if (try { shippedPick(x) } catch (_: Throwable) { false }) ship.add(y)
        }
        val p = stat9462(picked); val a = stat9462(all); val s = stat9462(ship)
        return Self9462(model, cut, p, a, s, data.size, nowMs, serves9462(p, a, s))
    }

    internal fun day9465(ms: Long): Long = Math.floorDiv(ms + 10L * 3_600_000L, 86_400_000L) // Brisbane, fixed UTC+10

    /** Actual first qualifying timely pick, including an unknown outcome; a later known winner cannot replace it.
     * Receipt time owns arrival order. Within one millisecond, the live owner closes a mint's bars in increasing chain
     * order (late prints for closed bars are ignored), then visits thresholds in ascending order. Preserve that tie. */
    internal fun firstPicks9465(data: List<Row9462>, accepts: (Row9462) -> Boolean): List<Row9462> {
        val seen = HashSet<String>(); val out = ArrayList<Row9462>()
        for (row in data.sortedWith(compareBy<Row9462> { it.observation9465?.observedMs ?: Long.MAX_VALUE }
            .thenBy { it.observation9465?.decisionMs ?: Long.MAX_VALUE }
            .thenBy { it.observation9465?.threshold ?: Int.MAX_VALUE })) {
            val o = row.observation9465 ?: continue
            if (o.timely && accepts(row) && seen.add(o.mint)) out.add(row)
        }
        return out
    }

    /** Current runtime validation: whole full-mint birth-day groups, available-label embargo, unique executable selections. */
    internal fun fitCausal9465(data: List<Row9462>, nowMs: Long, shippedPick: (DoubleArray) -> Boolean): Self9462? {
        val compatible = data.filter { r -> r.observation9465?.let { o ->
            o.mint.isNotBlank() && o.receipt.isNotBlank() && o.producerGeneration.isNotBlank() &&
                o.featureRecipe == FEATURE_RECIPE_9465 && o.targetRecipe == TARGET_RECIPE_9465 && (o.marketFamily == "PUMP_SOL" || o.marketFamily == ORDINARY_9726) &&
                r.x.size == 45 && o.exactX.size == r.x.size && r.bornMs > 0L && o.decisionMs >= r.bornMs &&
                o.observedMs >= o.decisionMs && o.labelAvailableMs >= o.observedMs && o.observedMs <= nowMs &&
                r.x.none { it.isInfinite() } && o.exactX.none { it.isInfinite() } // NaN is the existing model's explicit missing branch
        } == true }.map { r ->
            // Keep the observed receipt in selection order even while its label is embargoed.
            if (r.observation9465!!.labelAvailableMs > nowMs) Row9462(r.x, Float.NaN, r.bornMs, r.observation9465) else r
        }.distinctBy { ObservationKey9465(it.observation9465!!.mint, it.observation9465.receipt) }
        if (compatible.size < 100) return null
        // One mint cannot cross a fold even if inconsistent historical birth values exist; its earliest birth owns the group.
        val mintDays = compatible.groupBy { it.observation9465!!.mint }.mapValues { (_, rs) -> rs.minOf { day9465(it.bornMs) } }
        val days = mintDays.values.distinct().sorted(); if (days.size < 2) return null
        val testDay = days[(days.size * 0.7).toInt().coerceIn(1, days.lastIndex)]
        val test = compatible.filter { mintDays.getValue(it.observation9465!!.mint) >= testDay }
        val boundary = test.minOf { it.observation9465!!.decisionMs }
        val train = compatible.filter { r -> val o = r.observation9465!!
            mintDays.getValue(o.mint) < testDay && o.timely && o.labelAvailableMs < boundary && r.y.isFinite() && o.lineNet9470.isFinite()
        }.sortedBy { it.bornMs }
        if (train.size < 70 || test.isEmpty()) return null // original pure fitter's minimum training population, no live trade gate
        val xs = train.map { it.observation9465!!.exactX }
        val model = TreeRanker8737.train8737(xs, train.map { it.y.toDouble().coerceIn(-30.0, 150.0) }, List(train.size) { 1.0 }, nowMs, trees = TREES_9462)
        val trainScores = xs.map { model.predict(it) }.sorted()
        val cut = trainScores[((trainScores.size - 1) * 0.8).toInt()]
        val picked = firstPicks9465(test) { model.predict(it.observation9465!!.exactX) >= cut }
        val baseline = firstPicks9465(test) { true }
        var comparisonValid = true
        val shipped = firstPicks9465(test) {
            try { shippedPick(it.observation9465!!.exactX) } catch (_: Exception) { comparisonValid = false; false }
        }
        fun known(rs: List<Row9462>) = rs.filter { it.y.isFinite() }.map { it.y.toDouble() }
        val p = stat9462(known(picked)); val a = stat9462(known(baseline)); val sh = stat9462(known(shipped))
        val unknown = picked.count { !it.y.isFinite() }; val unknownAll = baseline.count { !it.y.isFinite() }; val unknownShip = shipped.count { !it.y.isFinite() }
        val validation = Validation9465(train.size, train.map { it.observation9465!!.mint }.toSet().size, test.size,
            test.map { it.observation9465!!.mint }.toSet().size, picked.size, unknown, unknownAll, unknownShip,
            boundary, train.maxOf { it.observation9465!!.labelAvailableMs }, train.map { mintDays.getValue(it.observation9465!!.mint) }.distinct().sorted(),
            test.map { mintDays.getValue(it.observation9465!!.mint) }.distinct().sorted())
        val peaks = picked.map { it.observation9465!!.peak }
        val peakRate = if (peaks.isNotEmpty() && peaks.all { it.isFinite() }) peaks.count { it >= 1.0 }.toDouble() / peaks.size else Double.NaN
        // Unknown outcomes cannot constitute a paying comparison. This leaves the designed shipped flow active; it refuses no candidate.
        val complete = unknown == 0 && unknownAll == 0 && unknownShip == 0
        return Self9462(model, cut, p, a, sh, compatible.size, nowMs, complete && comparisonValid &&
            picked.size >= MIN_VAL_PICKS_9462 && improvesByMint9470(picked, baseline, shipped) &&
            p.netSum > 0.0 && p.netSum.isFinite() &&
            p.ordinaryWinMean in 25.0..200.0 && p.won200 > 0, validation9465 = validation, peak2xRate9465 = peakRate)
    }

    private fun maybeTrain9462(legacyFixtureMiB9481: Long? = null) {
        val n = synchronized(rows) { rows.size }
        if (n < MIN_ROWS_9462) { lastWhy = "rows $n < $MIN_ROWS_9462"; return }
        // superseded by V5.0.9465 — self != null alone retried every new legacy row when causal fitting returned null.
        if ((self != null || trainRuns.get() > 0L) && newSince.get() < RETRAIN_NEW_ROWS_9462) return
        // trading first: the fit waits while the heap is short (owner 12 Dec); it is a few seconds of one background thread
        val free = legacyFixtureMiB9481 ?: try { val rt = Runtime.getRuntime(); (rt.maxMemory() - (rt.totalMemory() - rt.freeMemory())) / 1_048_576L } catch (_: Throwable) { 0L }
        if (free < 80L) { lastWhy = "waiting for heap (free ${free}MB)"; return }
        if (!training.compareAndSet(false, true)) return
        newSince.set(0L)
        Thread({
            try {
                // V5.0.9726 — only coins the program itself stated are not Mayhem. Rows filed before the mark was read cannot say so.
                val held9726 = synchronized(rows) { ArrayList(rows) }
                val data = held9726.filter { ordinary9726(it) }
                ordinaryRows9726 = data.size
                val shipped = try { RunnerHunter9230.model9230() } catch (_: Throwable) { null }
                // superseded by V5.0.9465 — fit9462 row70 remains a historical diagnostic/test, not runtime serving authority.
                val fit = fitCausal9465(data, System.currentTimeMillis()) { x -> requireNotNull(shipped).predict(x) >= shipped.cut }
                if (fit != null) { synchronized(RunnerHunter9230) { self = fit }; lastWhy = if (fit.serving) "serving" else "causal walk-forward does not select: shipped serves" }
                else {
                    synchronized(RunnerHunter9230) { self = null }
                    lastWhy = "waiting for identified completed day comparison; shipped serves"
                }
                trainRuns.incrementAndGet()
            } catch (t: Throwable) { synchronized(RunnerHunter9230) { self = null }; lastWhy = "fit failed: ${t.javaClass.simpleName}" } finally { training.set(false) }
        }, "hunter-self-9462").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun file(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_9462) } } catch (_: Throwable) { null }

    /** Versioned row format: old x/y/birth rows remain readable and explicitly lack causal provenance. */
    internal fun writeRows9465(out: DataOutputStream, data: List<Row9462>) {
        require(data.size <= MAX_ROWS_9462); out.writeInt(MAGIC_9465); out.writeInt(2); out.writeInt(data.size)
        for (r in data) {
            require(r.x.size in 1..512); out.writeInt(r.x.size); out.writeLong(r.bornMs); out.writeFloat(r.y)
            for (v in r.x) out.writeFloat(v)
            val o = r.observation9465; out.writeBoolean(o != null)
            if (o != null) {
                out.writeUTF(o.mint); out.writeLong(o.decisionMs); out.writeLong(o.observedMs); out.writeLong(o.labelAvailableMs)
                out.writeInt(o.threshold); out.writeUTF(o.receipt); out.writeUTF(o.featureRecipe); out.writeUTF(o.targetRecipe)
                out.writeUTF(o.producerGeneration); out.writeUTF(o.marketFamily); out.writeBoolean(o.timely)
                HunterTape9384.writeArray9465(out, o.exactX); out.writeDouble(o.peak); out.writeDouble(o.lineNet9470)
            }
        }
        out.flush()
    }

    internal fun readRows9465(inp: DataInputStream): List<Row9462>? = try {
        val magic = inp.readInt(); val legacy = magic == MAGIC_9462
        require(legacy || magic == MAGIC_9465)
        val version = if (legacy) 0 else inp.readInt().also { require(it in 1..2) }
        val oldNf = if (legacy) inp.readInt().also { require(it in 1..512) } else 0
        val n = inp.readInt(); require(n in 0..MAX_ROWS_9462); val got = ArrayList<Row9462>(n)
        val keys = HashSet<ObservationKey9465>()
        // V5.0.9720 — the recipe, producer and market names are a handful of texts repeated on every row: one String each.
        val names9720 = HashMap<String, String>()
        fun name9720(): String = inp.readUTF().let { s -> names9720.getOrPut(s) { s } }
        repeat(n) {
            val nf = if (legacy) oldNf else inp.readInt().also { require(it in 1..512) }
            val birth = inp.readLong(); val y = inp.readFloat(); val x = FloatArray(nf) { inp.readFloat() }
            val o = if (legacy || !inp.readBoolean()) null else {
                val mint = inp.readUTF(); val decision = inp.readLong(); val observed = inp.readLong(); val available = inp.readLong()
                val threshold = inp.readInt(); val receipt = inp.readUTF(); val feature = name9720(); val target = name9720()
                val producer = name9720(); val market = name9720(); val timely = inp.readBoolean()
                val exact = HunterTape9384.readArray9465(inp) ?: error("missing exact feature vector")
                require(exact.size == nf && keys.add(ObservationKey9465(mint, receipt)))
                Observation9465(mint, decision, observed, available, threshold, receipt, feature, target, producer, market, timely, exact, inp.readDouble(), if (version >= 2) inp.readDouble() else Double.NaN)
            }
            got.add(Row9462(x, y, birth, o))
        }
        require(inp.read() == -1); got
    } catch (_: Throwable) { null }

    private fun saveSoon9462() {
        val now = System.currentTimeMillis()
        if (now - lastSaveMs < 10L * 60_000L || !saving9465.compareAndSet(false, true)) return
        val f = file() ?: run { saving9465.set(false); return }
        // superseded by V5.0.9465 — synchronous row-file IO on grade/print path; share the existing hunter tape IO owner.
        try { RunnerHunter9230.enqueueTapeIo9465 {
            try {
                val data = synchronized(rows) { ArrayList(rows) }
                if (data.isNotEmpty()) {
                    if (f.exists()) {
                        val isLegacy = try { DataInputStream(f.inputStream()).use { it.readInt() == MAGIC_9462 } } catch (_: Throwable) { false }
                        if (isLegacy && !File(f.path + ".legacy9462").exists()) f.copyTo(File(f.path + ".legacy9462"))
                    }
                    val tmp = File(f.path + ".tmp")
                    java.io.FileOutputStream(tmp).use { raw ->
                        val out = DataOutputStream(raw.buffered(1 shl 16)); writeRows9465(out, data); out.flush(); raw.fd.sync()
                    }
                    if (tmp.renameTo(f)) lastSaveMs = now
                }
            } catch (_: Throwable) {} finally { saving9465.set(false) }
        } } catch (_: Throwable) { saving9465.set(false) }
    }

    /** Startup merges the complete validated file; a missing/corrupt file cannot fabricate provenance. */
    fun load9462() {
        if (loaded) return
        val f = file()?.takeIf { it.exists() } ?: run { loaded = true; return }
        try {
            val got = DataInputStream(f.inputStream().buffered(1 shl 16)).use { readRows9465(it) } ?: return
            synchronized(rows) {
                val current = ArrayList(rows); rows.clear(); rowKeys9465.clear()
                for (row in got + current) {
                    val o = row.observation9465
                    if (o == null || rowKeys9465.add(ObservationKey9465(o.mint, o.receipt))) rows.add(row)
                }
                while (rows.size > MAX_ROWS_9462) rows.removeAt(0).observation9465?.let { rowKeys9465.remove(ObservationKey9465(it.mint, it.receipt)) }
            }
            loaded = true; newSince.set(RETRAIN_NEW_ROWS_9462.toLong()); maybeTrain9462()
        } catch (_: Throwable) {} // retain original bytes; a later startup attempt can retry
    }

    internal fun rowsForTest9465(): List<Row9462> = synchronized(rows) { rows.toList() }
    internal fun installForTest9465(value: Self9462?) { synchronized(RunnerHunter9230) { self = value } }
    internal fun trainingStateForTest9465(): Triple<Long, Long, Boolean> = Triple(trainRuns.get(), newSince.get(), training.get())

    internal fun resetForTest9462() { synchronized(rows) { rows.clear(); rowKeys9465.clear() }; synchronized(RunnerHunter9230) { self = null }
        newSince.set(0L); trainRuns.set(0L); loaded = false; lastWhy = "-" }

    fun line9462(): String {
        fun st(s: Stat9462) = "n${s.n} won25-200=${s.won25} over200=${s.won200} wins=${s.wins} ordinaryWinMean=${s.ordinaryWinMean}"
        val s = self
        return "hunterSelf9462{rows=${synchronized(rows) { rows.size }}/${MAX_ROWS_9462} ordinaryRowsAtLastFit9726=$ordinaryRows9726 fits=${trainRuns.get()} " +
            (if (s == null) "model=none($lastWhy)" else "serving=${if (s.serving) "SELF" else "SHIPPED"} fitRows=${s.rows} cut=${"%.1f".format(java.util.Locale.US, s.cut)} " +
                "walkForward{selfPicks ${st(s.picks)} | shippedPicks ${st(s.shipped)} | firstCross ${st(s.all)}}") +
            (s?.validation9465?.let { " causal9465{trainMints=${it.trainMints} testMints=${it.testMints} selected=${it.selected} unknown=${it.unknownSelected}/${it.unknownBaseline}/${it.unknownShipped} lastTrainLabel=${it.lastTrainLabelMs} firstTestDecision=${it.firstTestDecisionMs}}" } ?: "") +
            " rule=identified moments keep their exact source and clocks; whole-mint day holdout with available training labels; first timely pick per mint; " +
            "receipt V3 simulation requires a new target win without worse same-mint results or lost shipped coverage; requires mean ordinary win 25..200 and at least one >200 sale; default SHIPPED remains}"
    }
}
