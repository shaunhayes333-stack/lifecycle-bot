package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * V5.0.8737 §ONE_LEARNED_FILTER — owner, 14 Nov: "the filters have to be redesigned".
 *
 * The 8736 edge export (62,184 labelled decisions, 12,276 coin windows over 3 days): the coins the stack ADMITTED averaged
 * -7.9 % net, the coins it REFUSED -7.3 %; no single gate, lane, buy-pressure band or momentum band separated winners. The
 * ridge edge model is a sum of one-feature bins and picked nothing out of sample (oosPicks ~ +0 %).
 *
 * Walk-forward on that export, gradient-boosted trees over the same decision-time facts rank coins: AUC 0.74 for a win,
 * 0.81 for +30 %; the best 5 % by prediction on the newest 30 % averaged +12.2 % (win 31 %) against -6.9 % for all, and in
 * rolling folds the best 5 % were +2.6 / -5.0 / +6.4 / +8.0 % against -7.7 / -6.1 / -5.2 / -8.7 %. A tree reads "a deep pool
 * on a minutes-old non-pump coin with few top holders" where a sum of bins cannot.
 *
 * This is that ranker, trained on the device from the bot's own labelled dataset (no hand thresholds): histogram gradient
 * boosting, squared loss on the edge model's own managed target clipped to [CLIP_LO, CLIP_HI], one coin window weighing one
 * (rows of the same coin in several lanes share its weight), retrained every [RETRAIN_MS]. EdgeModel8537 uses its
 * prediction in place of the ridge's under its own record key, so the tree starts with NO authority and earns it only on
 * its own out-of-sample record (picks paid after one SE and beat the lane; refusals proven losing) — the existing rules.
 * Hard safety, sellability (8736) and the LP rule are untouched.
 */
object TreeRanker8737 {
    const val KEY_8737 = "TREE8767"   // V5.0.8767 — a model trained on clean rows earns its own record (was "TREE8737", kept on disk)
    private const val TREES = 150
    private const val LR = 0.05
    private const val DEPTH = 4
    internal const val MIN_LEAF_W = 40.0
    private const val L2 = 1.0
    private const val BINS = 32
    private const val CLIP_LO = -60.0
    private const val CLIP_HI = 200.0
    private const val MIN_ROWS = 2_000
    private const val RETRAIN_MS = 2L * 60L * 60_000L
    private const val WINDOW_MS = 15L * 60_000L
    private const val MAX_LINES_8737 = 25_000

    /** The core columns, in vector order (the dataset's own keys; isPump and lane added). */
    private val CORE = listOf("liq", "mcap", "age", "runup", "dd", "bp", "chg5m", "chg1h", "top", "txVel", "turnover", "curve",
        "pxPeak", "cost", "volAccel", "isPump", "lane")
    /**
     * V5.0.8798 — feature names, in vector order: the core, then the dataset's other observed columns (holder velocity, new
     * buyers) and every LearnerColumns8798 column. A row written before 8798 reads NaN for the new ones (the trees route
     * an unobserved value down its own learned side).
     */
    val FEATURES: List<String> = CORE + listOf("holderVel", "newBuyers15s8666") + LearnerColumns8798.NAMES
    /** V5.0.8798 — each tree grows on a random half of the rows and a random half of the columns (stochastic boosting): the
     *  77-column fit costs what the 17-column one did, and no single noisy column dominates. */
    private const val ROW_FRAC_8798 = 0.5
    private const val COL_FRAC_8798 = 0.5

    class Tree(val feat: IntArray, val split: IntArray, val nanLeft: BooleanArray, val left: IntArray, val right: IntArray,
               val value: DoubleArray) {
        fun eval(bins: IntArray): Double {
            var n = 0
            while (feat[n] >= 0) {
                val b = bins[feat[n]]
                n = if (b == BINS) (if (nanLeft[n]) left[n] else right[n]) else if (b <= split[n]) left[n] else right[n]
            }
            return value[n]
        }
    }

    class Model(val base: Double, val edges: List<DoubleArray>, val trees: List<Tree>, val rows: Int, val atMs: Long) {
        fun binsOf(x: DoubleArray): IntArray = IntArray(x.size) { f -> bin(x[f], edges[f]) }
        fun predict(x: DoubleArray): Double { val b = binsOf(x); var s = base; for (t in trees) s += t.eval(b); return s }
    }

    @Volatile private var model: Model? = null
    private val training = AtomicBoolean(false)
    @Volatile private var lastTryMs = 0L
    @Volatile private var lastStatus = "not-trained"
    private val exec = com.lifecyclebot.util.AppDispatchers.lowPriorityResearch

    /** Pure: the feature vector of a decision (NaN = unobserved), in [FEATURES] order. */
    fun vectorOf(raw: EdgeModel8537.Raw, mint: String): DoubleArray {
        val core = doubleArrayOf(
            raw.liq, raw.mcap, raw.ageMin, raw.runup, raw.dd, raw.bp, raw.chg5m, raw.chg1h, raw.top, raw.txVel, raw.turnover,
            raw.curve, raw.pxPeak, raw.costPct, raw.volAccel, if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint.trim())) 1.0 else 0.0, laneIndex(raw.lane),
            raw.holderVel, raw.newBuyers15s8666)
        val ext = if (raw.ext.size == LearnerColumns8798.SIZE) raw.ext else DoubleArray(LearnerColumns8798.SIZE) { Double.NaN }
        return core + ext
    }

    /** The ranker's prediction for [raw] of [mint] in the edge model's unit, or null while untrained. */
    fun predict8737(raw: EdgeModel8537.Raw, mint: String): Double? =
        model?.predict(vectorOf(raw, mint))?.takeIf { it.isFinite() }

    fun trainedRows8737(): Long = (model?.rows ?: 0).toLong()

    /** EdgeModel8537: retrain from [dataset] in the background when due. */
    fun maybeRetrain8737(dataset: File?, nowMs: Long) {
        restore8865()
        if (dataset == null || !dataset.exists()) return
        val m = model
        if (m != null && nowMs - m.atMs < RETRAIN_MS) return
        if (nowMs - lastTryMs < 10 * 60_000L || !training.compareAndSet(false, true)) return
        lastTryMs = nowMs
        exec.execute {
            try {
                // V5.0.9702 — parse and fit are made on the lab process's heap; here, as before, when the lab did not answer
                val lab9702 = trainInLab9702(dataset)
                if (lab9702 != null) {
                    val fitted = lab9702.model ?: run { lastStatus = "waiting rows=${lab9702.rows}/$MIN_ROWS where9702=lab"; return@execute }
                    model = fitted
                    lastStatus = "trained rows=${lab9702.rows} trees=$TREES ms=${lab9702.ms} where9702=lab"
                } else {
                    val rows = com.lifecyclebot.engine.JobCost8813.measureYielding8866("treeParse") { parse9702(dataset) }
                    if (rows.size < MIN_ROWS) { lastStatus = "waiting rows=${rows.size}/$MIN_ROWS where9702=here"; return@execute }
                    val t0 = System.currentTimeMillis()
                    model = com.lifecyclebot.engine.JobCost8813.measureYielding8866("treeTrain") { fit9702(rows) }
                    lastStatus = "trained rows=${rows.size} trees=$TREES ms=${System.currentTimeMillis() - t0} where9702=here"
                }
                save8865()
                try { PipelineHealthCollector.labelInc("TREE_RANKER_TRAINED_8737") } catch (_: Throwable) {}
            } catch (t: Throwable) {
                lastStatus = "train-failed:${t.javaClass.simpleName}"
            } finally { training.set(false) }
        }
    }

    private fun parse9702(dataset: File): List<Triple<DoubleArray, Double, Double>> {
        // V5.0.8740 — 8739 phone: training on 45,557 rows took 349 s of CPU on a loaded phone. The newest
        // [MAX_LINES_8737] lines only (the market the bot trades now).
        // V5.0.8798 — counted first, then parsed straight into rows: the tail used to hold 25,000 JSON strings
        // (~45 MB of heap, more with the wider rows) while it was parsed.
        // V5.0.8863 — the count is taken on the file's bytes (EdgeModel8537.countLines8863), and a row its own text
        // refuses is not parsed (rowsOf8737): on the phone this job spent 5.6 s of CPU counting 57,955 lines and
        // parsing the newest 25,000 of them to keep 409 rows.
        val total = EdgeModel8537.countLines8863(dataset)
        val skip = (total - MAX_LINES_8737).coerceAtLeast(0)
        // V5.0.9218 — the lines before the newest MAX_LINES_8737 are skipped as bytes (TailLines9218), not built and dropped
        return TailLines9218.tail9218(dataset, skip) { seq -> rowsOf8737(seq) }
    }

    private fun fit9702(rows: List<Triple<DoubleArray, Double, Double>>): Model =
        train8737(rows.map { it.first }, rows.map { it.second }, rows.map { it.third }, System.currentTimeMillis(),
            rowFrac = ROW_FRAC_8798, colFrac = COL_FRAC_8798)

    /** A lab run's answer: the usable rows, the fit (null under [MIN_ROWS]) and the fit's milliseconds. */
    internal class Trained9702(val rows: Int, val model: Model?, val ms: Long)

    /** In the lab: one parse and fit of [dataset], written to [out] ([readTrained9702] reads it back bit for bit). */
    internal fun trainToFile9702(dataset: File, out: File) {
        val rows = parse9702(dataset)
        val t0 = System.currentTimeMillis()
        val m = if (rows.size < MIN_ROWS) null else fit9702(rows)
        writeTrained9702(Trained9702(rows.size, m, System.currentTimeMillis() - t0), out)
    }

    internal fun writeTrained9702(r: Trained9702, out: File) {
        java.io.DataOutputStream(out.outputStream().buffered()).use { w ->
            w.writeInt(r.rows); w.writeLong(r.ms); w.writeBoolean(r.model != null)
            r.model?.let { w.writeInt(it.edges.size); write8865(w, it, EdgeModel8537.MODEL_EPOCH_8642, 0L) }
        }
    }

    internal fun readTrained9702(f: File): Trained9702 = java.io.DataInputStream(f.inputStream().buffered()).use { i ->
        val rows = i.readInt(); val ms = i.readLong()
        Trained9702(rows, if (!i.readBoolean()) null else
            requireNotNull(read8865(i, i.readInt(), EdgeModel8537.MODEL_EPOCH_8642, 0L)) { "tree model unreadable" }, ms)
    }

    private fun trainInLab9702(dataset: File): Trained9702? = try {
        val stops = DoubleArray(EdgeModel8537.LANES.size) { FieldManual7715.laneStopPct8392(EdgeModel8537.LANES[it]) }
        com.lifecyclebot.engine.LabProcess8906.trees9702(dataset, LearningEpoch8164.epochMs8164(), stops)?.let { out ->
            try { readTrained9702(out) } finally { out.delete() } }
    } catch (_: Throwable) { null }

    // ── V5.0.8865 §THE_TRAINED_TREES_SURVIVE_A_RESTART ──────────────────────────────────────────────────────────────────
    // Owner's dataset, 19 Nov (5.0.8862): after the 08:42 restart the forecast was -6 +/- 1 in every lane (none at zero or
    // better) for 25 minutes, and the session's four live buys were made in them (08:46-08:54); from 09:10 it spread (10-25
    // points, 11-44 % at zero or better). That spread arrived with this model's first fit of the session (job meter
    // treeTrain:runs1). The fitted model lived only in this object: every restart began with none, then waited for a parse
    // of the dataset and a fit — and that day, 5 h after a learning reset, for the 2,000 usable rows the fit needs (1,285 at
    // 08:45; 2,152 at 09:05). The owner restarts with every build he installs.
    // The fitted model is now written when it is trained and read back at the first use after a start. It is the same
    // model the bot was deciding with before the restart; it is retrained on the same clock as before (its own training
    // time is kept, so a model older than RETRAIN_MS is replaced by the first fit after the start). A file from another
    // learning line (a reset), another model epoch or another feature list is refused: after a reset the trees are earned
    // again from the first row, as before.

    private const val FILE_8865 = "tree_model_8865.bin"
    private const val MAGIC_8865 = 0x54523635
    private const val MAX_TREES_8865 = 2_000
    private val MAX_NODES_8865 = 1 shl (DEPTH + 1)   // a tree of depth DEPTH holds fewer nodes than this
    private val restored8865 = AtomicBoolean(false)

    /** Pure: [m] in the stored form, stamped with the learning line, model epoch and feature count it was fitted under. */
    internal fun write8865(out: java.io.DataOutputStream, m: Model, modelEpoch: Int, learningEpochMs: Long) {
        out.writeInt(MAGIC_8865); out.writeInt(modelEpoch); out.writeLong(learningEpochMs)
        out.writeInt(m.edges.size); out.writeDouble(m.base); out.writeInt(m.rows); out.writeLong(m.atMs)
        for (e in m.edges) { out.writeInt(e.size); for (v in e) out.writeDouble(v) }
        out.writeInt(m.trees.size)
        for (t in m.trees) {
            out.writeInt(t.feat.size)
            for (i in t.feat.indices) {
                out.writeInt(t.feat[i]); out.writeInt(t.split[i]); out.writeBoolean(t.nanLeft[i])
                out.writeInt(t.left[i]); out.writeInt(t.right[i]); out.writeDouble(t.value[i])
            }
        }
        out.flush()
    }

    /**
     * Pure: the stored model, or null when it is not one this build may decide with — a different [modelEpoch], learning
     * line or [features] count, or a tree that is not well formed (every split's children lie after it, so [Tree.eval]
     * ends; every number finite). Throws only what the stream throws on a short file.
     */
    internal fun read8865(inp: java.io.DataInputStream, features: Int, modelEpoch: Int, learningEpochMs: Long): Model? {
        if (inp.readInt() != MAGIC_8865 || inp.readInt() != modelEpoch || inp.readLong() != learningEpochMs) return null
        if (inp.readInt() != features) return null
        val base = inp.readDouble(); val rows = inp.readInt(); val atMs = inp.readLong()
        if (!base.isFinite() || rows <= 0) return null
        val edges = ArrayList<DoubleArray>(features)
        repeat(features) {
            val len = inp.readInt()
            if (len < 0 || len >= BINS) return null
            val e = DoubleArray(len) { inp.readDouble() }
            if (e.any { v -> !v.isFinite() }) return null
            edges.add(e)
        }
        val nTrees = inp.readInt()
        if (nTrees <= 0 || nTrees > MAX_TREES_8865) return null
        val trees = ArrayList<Tree>(nTrees)
        repeat(nTrees) {
            val nodes = inp.readInt()
            if (nodes <= 0 || nodes > MAX_NODES_8865) return null
            val feat = IntArray(nodes); val split = IntArray(nodes); val nanLeft = BooleanArray(nodes)
            val left = IntArray(nodes); val right = IntArray(nodes); val value = DoubleArray(nodes)
            for (i in 0 until nodes) {
                feat[i] = inp.readInt(); split[i] = inp.readInt(); nanLeft[i] = inp.readBoolean()
                left[i] = inp.readInt(); right[i] = inp.readInt(); value[i] = inp.readDouble()
                if (!value[i].isFinite()) return null
                if (feat[i] >= 0) {
                    if (feat[i] >= features || split[i] !in 0 until BINS || left[i] <= i || left[i] >= nodes || right[i] <= i || right[i] >= nodes) return null
                } else if (feat[i] != -1) return null
            }
            trees.add(Tree(feat, split, nanLeft, left, right, value))
        }
        return Model(base, edges, trees, rows, atMs)
    }

    private fun file8865(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_8865) } } catch (_: Throwable) { null }

    /** The tree thread, after a fit: the model is written beside the dataset (a temporary file, then renamed over the old one). */
    private fun save8865() {
        val m = model ?: return
        try {
            val f = file8865() ?: return
            val tmp = File(f.path + ".tmp")
            java.io.DataOutputStream(tmp.outputStream().buffered()).use { write8865(it, m, EdgeModel8537.MODEL_EPOCH_8642, LearningEpoch8164.epochMs8164()) }
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (_: Throwable) { try { PipelineHealthCollector.labelInc("TREE_RANKER_SAVE_FAILED_8865") } catch (_: Throwable) {} }
    }

    /** Once a process, at the first use: the model of the last fit, when this build may decide with it. */
    private fun restore8865() {
        if (restored8865.get() || !restored8865.compareAndSet(false, true)) return
        try {
            val f = file8865() ?: run { restored8865.set(false); return }   // no application context yet: asked again
            if (!f.exists()) return
            val m = java.io.DataInputStream(f.inputStream().buffered()).use {
                read8865(it, FEATURES.size, EdgeModel8537.MODEL_EPOCH_8642, LearningEpoch8164.epochMs8164())
            }
            if (m == null) { try { PipelineHealthCollector.labelInc("TREE_RANKER_SAVED_MODEL_REFUSED_8865") } catch (_: Throwable) {}; return }
            if (model == null) {
                model = m
                lastStatus = "restored rows=${m.rows} trees=${m.trees.size} fittedMinAgo=${((System.currentTimeMillis() - m.atMs) / 60_000L).coerceAtLeast(0L)}"
                try { PipelineHealthCollector.labelInc("TREE_RANKER_RESTORED_8865") } catch (_: Throwable) {}
            }
        } catch (_: Throwable) { try { PipelineHealthCollector.labelInc("TREE_RANKER_RESTORE_FAILED_8865") } catch (_: Throwable) {} }
    }

    /** Pure: (features, target, weight) of the exported dataset's labelled lines; one coin window weighs one in total. */
    fun rowsOf8737(lines: Sequence<String>): List<Triple<DoubleArray, Double, Double>> {
        class R(val x: DoubleArray, val y: Double, val key: String)
        val out = ArrayList<R>()
        for (line in lines) {
            com.lifecyclebot.engine.JobCost8813.cooperate9043()
            if (EdgeModel8537.refusedUnparsed8863(line)) continue   // V5.0.8863 — replayAccept8642 below would refuse it: no object built
            val o = try { ResearchRow9729.of(line) } catch (_: Throwable) { continue }
            val net = o.optDouble("net", Double.NaN)
            val lane = o.optString("lane", "")
            if (!net.isFinite() || net < -100.0 || lane.startsWith("LPSTATE") || lane.startsWith("SETUP") ||
                lane.startsWith("PLANWAIT") || lane.startsWith("ORIGIN")) continue
            fun d(k: String) = EdgeModel8537.column8801(o, k)   // V5.0.8801 — old rows' price shape reads unknown
            if (!EdgeModel8537.plausible8617(d("mcap"), net, o.optBoolean("witness", false))) continue
            // V5.0.8767 — code audit (learning 1, data P0-2): the tree trained on rows the edge model itself refuses — entries
            // never buyable (fill=false: most fast meme coins), pre-8660 non-pump rows carrying pump.fun curve marks, 5 / 15 /
            // legacy 60-minute targets mixed, and pseudo-lanes (PLANADMIT_ / CHASEMISS_). As Mind8746's dominant voter it held
            // the live refusal authority. One acceptance rule for every learner of the dataset: replayAccept8642, real lanes only.
            if (lane.uppercase() !in EdgeModel8537.LANES || !EdgeModel8537.replayAccept8642(o)) continue
            val mint = o.optString("mint", "")
            val y = EdgeModel8537.trainingTarget9043(o)
                .coerceIn(CLIP_LO, CLIP_HI)
            if (!y.isFinite()) continue
            val x = rowVector9069(o, mint, lane)
            out.add(R(x, y, "$mint|${o.optLong("t", 0L) / WINDOW_MS}"))
        }
        val per = out.groupingBy { it.key }.eachCount()
        return out.map { Triple(it.x, it.y, 1.0 / (per[it.key] ?: 1)) }
    }

    /**
     * Pure (V5.0.9069): the feature vector of one exported dataset row, in [FEATURES] order: the one recipe every learner of
     * the dataset uses (this ranker's rows, CatchHead9069's rows), so a column cannot mean one thing to one of them only.
     */
    internal fun rowVector9069(o: org.json.JSONObject, mint: String, lane: String): DoubleArray {
        fun d(k: String) = EdgeModel8537.column8801(o, k)   // V5.0.8801 — old rows' price shape reads unknown
        return doubleArrayOf(d("liq"), d("mcap"), d("age"), d("runup"), d("dd"), d("bp"), d("chg5m"), d("chg1h"), d("top"),
            d("txVel"), d("turnover"), d("curve"), d("pxPeak"), d("cost"), d("volAccel"),
            if (com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint.trim())) 1.0 else 0.0, laneIndex(lane), d("holderVel"), d("newBuyers15s8666")) +
            LearnerColumns8798.fromRow(o)
    }

    /**
     * Pure: a boosted ensemble fitted to [xs] -> [ys] with sample weights [ws]. V5.0.8798: each tree may grow on a seeded
     * random [rowFrac] of the rows and [colFrac] of the columns (1.0 = all, the deterministic fit).
     */
    fun train8737(xs: List<DoubleArray>, ys: List<Double>, ws: List<Double>, atMs: Long, trees: Int = TREES,
                  rowFrac: Double = 1.0, colFrac: Double = 1.0): Model {
        val n = xs.size
        val nf = xs.first().size
        val edges = List(nf) { f -> edgesOf9218(xs, f) }
        val bins = Array(n) { i -> IntArray(nf) { f -> bin(xs[i][f], edges[f]) } }
        val w = ws.toDoubleArray()
        val y = ys.toDoubleArray()
        val wSum = w.sum()
        val base = (0 until n).sumOf { y[it] * w[it] } / wSum
        val f = DoubleArray(n) { base }
        val out = ArrayList<Tree>(trees)
        val idx = IntArray(n) { it }
        val allFeats = IntArray(nf) { it }
        // V5.0.9218 §THE_FIT_DOES_NOT_BOX — a fit of 15,462 rows x 108 columns x 150 trees built, per tree, a boxed list of the
        // sampled rows and two boxed lists of every node's rows, and per column a boxed list of every value (DATA_MAP §324).
        // The residuals, the row sample, the column sample and each node's two row sets are primitive arrays now; the draws
        // are taken in the same order (rows, then columns), so a fit is the same fit.
        val g = DoubleArray(n)
        val fast9765 = if (kotlinOnly9765) null else NativeTrees9765.open(bins, w, BINS, DEPTH, MIN_LEAF_W, L2, LR)   // V5.0.9765 — null: the Kotlin grows every tree
        repeat(trees) { k ->
            com.lifecyclebot.engine.JobCost8813.cooperate9043()
            for (i in 0 until n) g[i] = y[i] - f[i]
            val rnd = java.util.Random(8798L + k)
            val rows = if (rowFrac >= 1.0) idx else sample9218(idx, rnd, rowFrac).takeIf { it.size >= 2 } ?: idx
            val feats = if (colFrac >= 1.0) allFeats else sample9218(allFeats, rnd, colFrac).takeIf { it.isNotEmpty() } ?: allFeats
            val t = fast9765?.grow(g, rows, feats) { grow(bins, g, w, rows, feats) } ?: grow(bins, g, w, rows, feats)
            out.add(t)
            for (i in 0 until n) f[i] += t.eval(bins[i])
        }
        return Model(base, edges, out, n, atMs)
    }

    /** Pure (V5.0.9218): the entries of [src] kept by one draw each, in their order (the draws [List.filter] took), unboxed. */
    internal fun sample9218(src: IntArray, rnd: java.util.Random, frac: Double): IntArray {
        val out = IntArray(src.size); var k = 0
        for (v in src) if (rnd.nextDouble() < frac) out[k++] = v
        return if (k == src.size) out else out.copyOf(k)
    }

    @Volatile private var kotlinOnly9765 = false
    internal fun <T> withoutNativeForTest9765(block: () -> T): T { kotlinOnly9765 = true; try { return block() } finally { kotlinOnly9765 = false } }
    internal fun growForTest9765(bins: Array<IntArray>, g: DoubleArray, w: DoubleArray, rows: IntArray, feats: IntArray): Tree = grow(bins, g, w, rows, feats)

    private fun grow(bins: Array<IntArray>, g: DoubleArray, w: DoubleArray, all: IntArray, feats: IntArray): Tree {
        // V5.0.9218 — a tree of depth DEPTH holds fewer than MAX_NODES_8865 nodes: its columns are written in place
        val feat = IntArray(MAX_NODES_8865) { -1 }; val split = IntArray(MAX_NODES_8865); val nanL = BooleanArray(MAX_NODES_8865)
        val left = IntArray(MAX_NODES_8865) { -1 }; val right = IntArray(MAX_NODES_8865) { -1 }; val value = DoubleArray(MAX_NODES_8865)
        val hg = DoubleArray(BINS + 1); val hw = DoubleArray(BINS + 1)   // one node's histograms; a node is done with them before its children start
        var nodes = 0
        fun build(rows: IntArray, depth: Int): Int {
            val node = nodes++
            var sg = 0.0; var sw = 0.0
            for (i in rows) { sg += g[i] * w[i]; sw += w[i] }
            value[node] = LR * sg / (sw + L2)
            if (depth >= DEPTH || sw < 2 * MIN_LEAF_W) return node
            val parent = sg * sg / (sw + L2)
            var bestGain = 0.0; var bf = -1; var bs = 0; var bNanLeft = false
            for (fi in feats) {
                com.lifecyclebot.engine.JobCost8813.cooperate9043()
                java.util.Arrays.fill(hg, 0.0); java.util.Arrays.fill(hw, 0.0)
                for (i in rows) { val b = bins[i][fi]; hg[b] += g[i] * w[i]; hw[b] += w[i] }
                var lg = 0.0; var lw = 0.0
                for (b in 0 until BINS - 1) {
                    lg += hg[b]; lw += hw[b]
                    for (side in 0..1) {   // unobserved values to the right, then to the left (the order the search always took)
                        val nanLeft = side == 1
                        val lgg = lg + if (nanLeft) hg[BINS] else 0.0
                        val lww = lw + if (nanLeft) hw[BINS] else 0.0
                        val rgg = sg - lgg; val rww = sw - lww
                        if (lww < MIN_LEAF_W || rww < MIN_LEAF_W) continue
                        val gain = lgg * lgg / (lww + L2) + rgg * rgg / (rww + L2) - parent
                        if (gain > bestGain) { bestGain = gain; bf = fi; bs = b; bNanLeft = nanLeft }
                    }
                }
            }
            if (bf < 0) return node
            var nl = 0
            for (i in rows) { val b = bins[i][bf]; if (if (b == BINS) bNanLeft else b <= bs) nl++ }
            val goLeft = IntArray(nl); val goRight = IntArray(rows.size - nl)
            var li = 0; var ri = 0
            for (i in rows) { val b = bins[i][bf]; if (if (b == BINS) bNanLeft else b <= bs) goLeft[li++] = i else goRight[ri++] = i }
            feat[node] = bf; split[node] = bs; nanL[node] = bNanLeft
            val l = build(goLeft, depth + 1); val r = build(goRight, depth + 1)
            left[node] = l; right[node] = r
            return node
        }
        build(all, 0)
        return Tree(feat.copyOf(nodes), split.copyOf(nodes), nanL.copyOf(nodes), left.copyOf(nodes), right.copyOf(nodes), value.copyOf(nodes))
    }

    /** Pure: quantile cut points of column [f]'s finite values (at most BINS - 1); V5.0.9218: sorted as one primitive array. */
    private fun edgesOf9218(xs: List<DoubleArray>, f: Int): DoubleArray {
        val s = DoubleArray(xs.size); var k = 0
        for (x in xs) { val v = x[f]; if (v.isFinite()) s[k++] = v }
        if (k == 0) return DoubleArray(0)
        java.util.Arrays.sort(s, 0, k)
        return (1 until BINS).map { q -> s[((k - 1) * q) / BINS] }.distinct().toDoubleArray()
    }

    /** Pure: the bin of [x] (BINS = unobserved). */
    private fun bin(x: Double, edges: DoubleArray): Int {
        if (!x.isFinite()) return BINS
        var lo = 0; var hi = edges.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (x <= edges[mid]) hi = mid else lo = mid + 1 }
        return lo.coerceAtMost(BINS - 1)
    }

    private fun laneIndex(lane: String): Double =
        EdgeModel8537.LANES.indexOf(lane.trim().uppercase()).takeIf { it >= 0 }?.toDouble() ?: Double.NaN

    fun statusLine8737(): String = "tree8737[$lastStatus rows=${trainedRows8737()} features=${FEATURES.size} key=$KEY_8737 " +
        "rule=boosted trees on the bot's own labelled dataset; earns authority only on its own out-of-sample record; " +
        "the fitted model is kept across a restart within one learning line (8865)]"
}
