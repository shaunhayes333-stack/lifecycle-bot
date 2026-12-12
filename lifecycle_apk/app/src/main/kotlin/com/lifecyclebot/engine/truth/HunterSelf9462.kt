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
 * exit (RunnerHunter9230.grade9230: stop 15 %, trail 15 % from +25 %, 3 % cost, entered at the next bar's close). Each graded
 * moment is now kept as a training row (the features the model saw, that net, the coin's birth), newest [MAX_ROWS_9462], saved
 * across restarts. Once [MIN_ROWS_9462] rows are held and every [RETRAIN_NEW_ROWS_9462] new rows after, trees are fit on the
 * oldest 70 % (TreeRanker8737.train8737, nets clipped to -30..+150 so one coin cannot own the fit) and judged on the newest
 * 30 %, which the fit never saw: its picks there (score at or over the fit rows' 80th percentile) against every row and
 * against the shipped trees' picks on the same rows. The self-trained trees serve the live picks only while that walk-forward
 * says they select: n >= [MIN_VAL_PICKS_9462], mean - SE > 0, better than every row, and no worse than the shipped picks.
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

    class Row9462(val x: FloatArray, val y: Float, val bornMs: Long)
    class Stat9462(val n: Int, val mean: Double, val se: Double, val won25: Int, val won200: Int)
    class Self9462(val model: TreeRanker8737.Model, val cut: Double, val picks: Stat9462, val all: Stat9462, val shipped: Stat9462,
                   val rows: Int, val atMs: Long, val serving: Boolean)

    private val rows = ArrayList<Row9462>()
    private val newSince = AtomicLong(0L)
    private val training = AtomicBoolean(false)
    private val trainRuns = AtomicLong(0L)
    @Volatile private var self: Self9462? = null
    @Volatile private var lastSaveMs = 0L
    @Volatile private var loaded = false
    @Volatile private var lastWhy = "-"

    /** The self-trained model while its walk-forward says it selects; null: the shipped trees serve. */
    fun serving9462(): Self9462? = self?.takeIf { it.serving }

    /** RunnerHunter9230.grade9230: one scored moment's features and the net the target exit made of it. */
    fun addRow9462(x: DoubleArray?, net: Double, bornMs: Long) {
        if (x == null || !net.isFinite()) return
        synchronized(rows) {
            if (rows.isNotEmpty() && rows[0].x.size != x.size) rows.clear()   // the feature list changed with a build
            rows.add(Row9462(FloatArray(x.size) { x[it].toFloat() }, net.toFloat(), bornMs))
            if (rows.size > MAX_ROWS_9462) rows.subList(0, rows.size - MAX_ROWS_9462).clear()
        }
        newSince.incrementAndGet()
        maybeTrain9462()
        saveSoon9462()
    }

    /** Pure: count, mean, standard error and the owner's winner bands of [nets]. */
    internal fun stat9462(nets: List<Double>): Stat9462 {
        val n = nets.size
        if (n == 0) return Stat9462(0, Double.NaN, Double.NaN, 0, 0)
        val mean = nets.sum() / n
        val se = if (n > 1) kotlin.math.sqrt(nets.sumOf { (it - mean) * (it - mean) } / (n - 1) / n) else Double.NaN
        return Stat9462(n, mean, se, nets.count { it >= 25.0 && it < 200.0 }, nets.count { it >= 200.0 })
    }

    /** Pure: does the walk-forward say the self-trained picks select? */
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

    private fun maybeTrain9462() {
        val n = synchronized(rows) { rows.size }
        if (n < MIN_ROWS_9462) { lastWhy = "rows $n < $MIN_ROWS_9462"; return }
        if (self != null && newSince.get() < RETRAIN_NEW_ROWS_9462) return
        // trading first: the fit waits while the heap is short (owner 12 Dec); it is a few seconds of one background thread
        val free = try { val rt = Runtime.getRuntime(); (rt.maxMemory() - (rt.totalMemory() - rt.freeMemory())) / 1_048_576L } catch (_: Throwable) { 0L }
        if (free < 80L) { lastWhy = "waiting for heap (free ${free}MB)"; return }
        if (!training.compareAndSet(false, true)) return
        newSince.set(0L)
        Thread({
            try {
                val data = synchronized(rows) { ArrayList(rows) }
                val shipped = try { RunnerHunter9230.model9230() } catch (_: Throwable) { null }
                val fit = fit9462(data, System.currentTimeMillis()) { x -> shipped != null && shipped.predict(x) >= shipped.cut }
                if (fit != null) { self = fit; lastWhy = if (fit.serving) "serving" else "walk-forward does not select: shipped serves" }
                trainRuns.incrementAndGet()
            } catch (t: Throwable) { lastWhy = "fit failed: ${t.javaClass.simpleName}" } finally { training.set(false) }
        }, "hunter-self-9462").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun file(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_9462) } } catch (_: Throwable) { null }

    private fun saveSoon9462() {
        val now = System.currentTimeMillis()
        if (now - lastSaveMs < 10L * 60_000L) return
        lastSaveMs = now
        val f = file() ?: return
        try {
            val data = synchronized(rows) { ArrayList(rows) }
            if (data.isEmpty()) return
            val tmp = File(f.path + ".tmp")
            DataOutputStream(tmp.outputStream().buffered(1 shl 16)).use { o ->
                o.writeInt(MAGIC_9462); o.writeInt(data[0].x.size); o.writeInt(data.size)
                for (r in data) { o.writeLong(r.bornMs); o.writeFloat(r.y); for (v in r.x) o.writeFloat(v) }
            }
            tmp.renameTo(f)
        } catch (_: Throwable) {}
    }

    /** RunnerHunter9230.load9230 (startup): the rows survive restarts; a fit follows when there are enough. */
    fun load9462() {
        if (loaded) return
        loaded = true
        val f = file()?.takeIf { it.exists() } ?: return
        try {
            DataInputStream(f.inputStream().buffered(1 shl 16)).use { i ->
                if (i.readInt() != MAGIC_9462) return
                val nf = i.readInt(); val n = i.readInt()
                if (nf !in 1..512 || n !in 0..MAX_ROWS_9462) return
                val got = ArrayList<Row9462>(n)
                repeat(n) { val born = i.readLong(); val y = i.readFloat(); got.add(Row9462(FloatArray(nf) { i.readFloat() }, y, born)) }
                synchronized(rows) { rows.addAll(0, got) }
            }
            newSince.set(RETRAIN_NEW_ROWS_9462.toLong())
            maybeTrain9462()
        } catch (_: Throwable) {}
    }

    internal fun resetForTest9462() { synchronized(rows) { rows.clear() }; self = null; newSince.set(0L); loaded = false; lastWhy = "-" }

    fun line9462(): String {
        fun st(s: Stat9462) = if (s.n == 0) "n0" else "n${s.n}/${"%+.1f".format(java.util.Locale.US, s.mean)}±${"%.1f".format(java.util.Locale.US, s.se)}% won25-200=${s.won25} won200+=${s.won200}"
        val s = self
        return "hunterSelf9462{rows=${synchronized(rows) { rows.size }}/${MAX_ROWS_9462} fits=${trainRuns.get()} " +
            (if (s == null) "model=none($lastWhy)" else "serving=${if (s.serving) "SELF" else "SHIPPED"} fitRows=${s.rows} cut=${"%.1f".format(java.util.Locale.US, s.cut)} " +
                "walkForward{selfPicks ${st(s.picks)} | shippedPicks ${st(s.shipped)} | everyRow ${st(s.all)}}") +
            " rule=every scored moment graded on its own bars under the target exit is a training row; trees are fit on the oldest 70 % and " +
            "serve the live picks only while their picks on the newest 30 % pay (mean - SE > 0), beat every row and are no worse than the shipped picks}"
    }
}
