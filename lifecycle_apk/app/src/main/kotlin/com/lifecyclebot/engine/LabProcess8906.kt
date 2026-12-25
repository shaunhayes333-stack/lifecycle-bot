package com.lifecyclebot.engine

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import java.io.File

/**
 * V5.0.8906 §THE_LAB_HAS_ITS_OWN_HEAP — owner, 21 Nov 14:21: "we cant move any thing into helps or co routines to reduce
 * the memory", then "yees" to a second process. A thread or coroutine shares the trading process's 512 MB heap; a second
 * Android process has its own. This is that process (android:process=":lab8906"), for offline work that allocates heavily
 * and is not on the trading path.
 *
 * Stage 2 (8907): BaseFamily8754's grading in LaunchReplay8744's 30-minute run — the paths go to the lab as a binary file,
 * the graded rules come back as (rule index, numbers); the replay thread waits up to [FAMILY_WAIT_MS_8906] and grades here
 * if the lab did not answer. baseFamily8754[... where8906=lab|here] says which ran.
 *
 * Stage 1, the owner's Save: LaunchHour8628.export, the launch-hour dataset (02:09 CPU sample on 5.0.8899: 14.4 s of CPU in
 * 30 s, its garbage landing while the report is captured). The lab opens the same database read-only, as the export always
 * did, and writes the file under cacheDir/lab8906; the one in-process value the export prints (the unit-mismatch counter) is
 * handed over in the intent. The trading process waits for a done marker and saves the file as before; if the lab does not
 * answer in [WAIT_MS_8906] (or cannot start), the trading process exports it itself, exactly as before 8906. AATEApp.onCreate
 * returns at once in this process: no sweep, crash mark, learning reset, memory guard, journal or bot runs here.
 */
class LabProcess8906 : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val kind = intent?.getStringExtra(EXTRA_KIND_8906).orEmpty()
        // V5.0.8978 — the research follow-up runs here; the service stays started while it does (no stopSelf)
        if (kind == KIND_FOLLOW_8978) {
            try { com.lifecyclebot.engine.truth.ResearchFollow8884.startInLab8978() } catch (_: Throwable) {}
            return START_NOT_STICKY
        }
        val token = intent?.getStringExtra(EXTRA_TOKEN_8906).orEmpty()
        val unit = intent?.getLongExtra(EXTRA_UNIT_8906, 0L) ?: 0L
        val inPath = intent?.getStringExtra(EXTRA_IN_8906).orEmpty()
        Thread({
            try { run8906(applicationContext, kind, token, unit, inPath, intent) } finally {
                // V5.0.8978 — a finished job does not stop the service while the research follow-up runs in this process
                try { if (!com.lifecyclebot.engine.truth.ResearchFollow8884.labFollowing8978()) stopSelf(startId) } catch (_: Throwable) {}
            }
        }, "lab8906").start()
        return START_NOT_STICKY
    }

    companion object {
        internal const val PROCESS_SUFFIX_8906 = ":lab8906"
        internal const val KIND_LAUNCH_HOUR_8906 = "LAUNCH_HOUR"
        internal const val KIND_BASE_FAMILY_8906 = "BASE_FAMILY"
        internal const val KIND_FOLLOW_8978 = "FOLLOW_8978"
        internal const val KIND_HEAP_MAP_8982 = "HEAP_MAP_8982"
        internal const val KIND_AUTHORITY_9699 = "AUTHORITY_9699"
        internal const val KIND_CATCH_9701 = "CATCH_HEAD_9701"
        internal const val KIND_TREES_9702 = "TREES_9702"
        private const val EXTRA_STOPS_9702 = "stops9702"
        // V5.0.9702 — a decision can be waiting for the first fit after a start: no longer than its own batch turn waited
        internal const val TREES_WAIT_MS_9702 = 3L * 60_000L
        private const val EXTRA_IN2_9701 = "in2_9701"
        private const val EXTRA_MINTS_9701 = "mints9701"
        private const val EXTRA_EPOCH_9701 = "epoch9701"
        // V5.0.9699 — the pass took 83 s in the trading process on 23 Dec (26.5 s of CPU)
        internal const val AUTHORITY_WAIT_MS_9699 = 9L * 60_000L
        // V5.0.9183 — 18 min (was 8): the lab's read may take its object passes plus HeapMapCore8866.HOLDER_CAP_MS_9183 of
        //    holder levels on a slow phone (9181: ~70 s a pass); past this wait an owner's map is read in the trading process.
        internal const val HEAP_WAIT_MS_8982 = 18L * 60_000L
        private const val EXTRA_IN_8906 = "in8906"
        internal const val FAMILY_WAIT_MS_8906 = 90_000L
        private const val EXTRA_KIND_8906 = "kind8906"
        private const val EXTRA_TOKEN_8906 = "token8906"
        private const val EXTRA_UNIT_8906 = "unit8906"
        internal const val WAIT_MS_8906 = 120_000L
        internal const val NONE_8906 = "NONE"
        internal const val FAIL_8906 = "FAIL"

        /**
         * V5.0.8978 — the trading process, each minute: ask Android to start (or keep) the research follow-up in the lab. False
         * when the ask was refused; ResearchFollow8884 follows in the trading process if the lab never reports.
         */
        internal fun pingFollow8978(ctx: Context): Boolean = try {
            ctx.startService(Intent(ctx, LabProcess8906::class.java).putExtra(EXTRA_KIND_8906, KIND_FOLLOW_8978)) != null
        } catch (_: Throwable) { false }

        /** Is this process the lab? (Application.getProcessName from API 28; /proc/self/cmdline before.) */
        fun isLabProcess8906(ctx: Context): Boolean = try {
            val name = if (android.os.Build.VERSION.SDK_INT >= 28) android.app.Application.getProcessName()
                else File("/proc/self/cmdline").readText().trim { it <= ' ' || it == '\u0000' }
            isLabName8906(name.orEmpty(), ctx.packageName)
        } catch (_: Throwable) { false }

        /** Pure: is [processName] the lab process of [packageName]? */
        internal fun isLabName8906(processName: String, packageName: String): Boolean = processName == packageName + PROCESS_SUFFIX_8906

        internal fun dir8906(ctx: Context): File = File(ctx.cacheDir, "lab8906").apply { mkdirs() }

        /** Pure: what a done marker's text means — the exported file, no rows (null, handled), or not handled (failed). */
        internal fun readMarker8906(text: String): Pair<Boolean, File?> = when (val t = text.trim()) {
            NONE_8906 -> true to null
            FAIL_8906, "" -> false to null
            else -> File(t).takeIf { it.exists() }?.let { true to it } ?: (false to null)
        }

        /** Leftovers of a lab job the trading process stopped waiting for (older than ten minutes) are deleted. */
        private fun sweep8906(ctx: Context, nowMs: Long) {
            try { dir8906(ctx).listFiles()?.forEach { if (nowMs - it.lastModified() > 10L * 60_000L) it.delete() } } catch (_: Throwable) {}
        }

        /** In the lab: run one job and leave its done marker (the file's path, [NONE_8906] or [FAIL_8906]). */
        private fun run8906(ctx: Context, kind: String, token: String, unit: Long, inPath: String, intent: Intent?) {
            if (token.isBlank()) return
            val marker = File(dir8906(ctx), "$token.done")
            val result = try {
                when (kind) {
                    KIND_LAUNCH_HOUR_8906 -> com.lifecyclebot.engine.truth.LaunchHour8628.export(dir8906(ctx), System.currentTimeMillis(), unit)?.absolutePath ?: NONE_8906
                    KIND_BASE_FAMILY_8906 -> familyJob8906(ctx, inPath, token)
                    KIND_HEAP_MAP_8982 -> heapMapJob8982(ctx, inPath, token)
                    KIND_AUTHORITY_9699 -> authorityJob9699(ctx, inPath, token, unit)
                    KIND_CATCH_9701 -> if (intent == null) FAIL_8906 else catchJob9701(ctx, intent, token)
                    KIND_TREES_9702 -> if (intent == null) FAIL_8906 else treesJob9702(ctx, intent, token)
                    else -> FAIL_8906
                }
            } catch (_: Throwable) { FAIL_8906 }
            try { File(marker.path + ".tmp").apply { writeText(result) }.renameTo(marker) } catch (_: Throwable) {}
        }

        // ── V5.0.8982: the memory map is read here (HeapMap8866 §THE_MAP_TAKES_ITSELF) ──

        /** Pure: the line a lab map job leaves beside its text: complete|objects|bytes|classes|samples|stopped. */
        internal fun statsLine8982(r: HeapMapCore8866.Result): String =
            listOf(if (r.complete) "1" else "0", r.objects.toString(), r.bytes.toString(), r.classes.toString(), r.samples.toString(),
                r.stopped.replace('\n', ' ').replace('|', '/').take(120)).joinToString("|")

        /** Pure: [statsLine8982] read back around the map's [mapText]; null when the line is not one. */
        internal fun readStats8982(line: String, mapText: String): HeapMapCore8866.Result? {
            val p = line.trim().split('|', limit = 6)
            if (p.size < 6) return null
            return HeapMapCore8866.Result(p[0] == "1", mapText, p[1].toLongOrNull() ?: return null, p[2].toLongOrNull() ?: return null,
                p[3].toIntOrNull() ?: return null, p[4].toIntOrNull() ?: return null, p[5])
        }

        /** In the lab: read the dump at [inPath] into the map (class names, field names, sizes only); the dump is deleted. */
        private fun heapMapJob8982(ctx: Context, inPath: String, token: String): String {
            val raw = File(inPath)
            try {
                if (!raw.exists()) return FAIL_8906
                val header = File(dir8906(ctx), "$token.header").takeIf { it.exists() }?.readText() ?: return FAIL_8906
                val r = HeapMapCore8866.analyse8866(raw, header)
                val out = File(dir8906(ctx), "$token.map")
                out.writeText(r.text)
                File(dir8906(ctx), "$token.stats").writeText(statsLine8982(r))
                return out.absolutePath
            } finally { try { raw.delete() } catch (_: Throwable) {} }
        }

        /**
         * In the trading process (the map's own thread): the dump at [raw] read in the lab. Null when the lab did not answer in
         * [HEAP_WAIT_MS_8982]; the caller then deletes the dump (an automatic map) or reads it here (the owner's, as before).
         */
        internal fun heapMap8982(app: Context, raw: File, header: String): HeapMapCore8866.Result? {
            sweep8906(app, System.currentTimeMillis())
            val token = "hm_${System.currentTimeMillis()}_${(Math.random() * 1e9).toLong()}"
            val headerFile = File(dir8906(app), "$token.header")
            val marker = File(dir8906(app), "$token.done")
            try {
                headerFile.writeText(header)
                val started = app.startService(Intent(app, LabProcess8906::class.java).putExtra(EXTRA_KIND_8906, KIND_HEAP_MAP_8982)
                    .putExtra(EXTRA_TOKEN_8906, token).putExtra(EXTRA_IN_8906, raw.absolutePath)) != null
                if (!started) return null
                val until = System.currentTimeMillis() + HEAP_WAIT_MS_8982
                while (System.currentTimeMillis() < until && !marker.exists()) { try { Thread.sleep(500L) } catch (_: InterruptedException) { break } }
                if (!marker.exists()) return null
                val (handled, file) = readMarker8906(marker.readText())
                if (!handled || file == null) return null
                val stats = File(dir8906(app), "$token.stats")
                return try { readStats8982(stats.readText(), file.readText()) } finally { file.delete(); stats.delete() }
            } catch (_: Throwable) { return null }
            finally {
                try { headerFile.delete() } catch (_: Throwable) {}
                try { marker.delete() } catch (_: Throwable) {}
            }
        }

        // ── V5.0.9699: the hourly authority table (own thread 2,444 MB a pass in the trading heap, report of 23 Dec 14:02) ──

        /** In the lab: one authority pass over the research file at [inPath], decided at [nowMs]. */
        private fun authorityJob9699(ctx: Context, inPath: String, token: String, nowMs: Long): String {
            val rows = File(inPath).takeIf { it.exists() } ?: return FAIL_8906
            if (nowMs <= 0L) return FAIL_8906
            val part = File(dir8906(ctx), "$token.authority.tmp")
            val out = File(dir8906(ctx), "$token.authority")
            com.lifecyclebot.engine.truth.AuthorityTable8887.passToFile9699(rows, nowMs, part)
            return if (part.renameTo(out)) out.absolutePath else FAIL_8906
        }

        /**
         * In the trading process (AuthorityTable8887's own thread): the pass made in the lab, as its file (the caller reads and
         * deletes it). Null when the lab did not answer in [AUTHORITY_WAIT_MS_9699]; the caller then makes the pass itself.
         */
        internal fun authorityTable9699(nowMs: Long): File? {
            val rows = com.lifecyclebot.engine.truth.ResearchRows8877.file8877() ?: return null
            return ask9701(KIND_AUTHORITY_9699, "at", AUTHORITY_WAIT_MS_9699) { _, _ ->
                putExtra(EXTRA_IN_8906, rows.absolutePath).putExtra(EXTRA_UNIT_8906, nowMs)
            }
        }

        /** In the trading process (a job's own thread): start [kind] in the lab and wait for its file; null when it did not answer. */
        private fun ask9701(kind: String, prefix: String, waitMs: Long, fill: Intent.(File, String) -> Unit): File? {
            val app = com.lifecyclebot.AATEApp.appContextOrNull() ?: return null
            sweep8906(app, System.currentTimeMillis())
            val token = "${prefix}_${System.currentTimeMillis()}_${(Math.random() * 1e9).toLong()}"
            val marker = File(dir8906(app), "$token.done")
            try {
                val ask = Intent(app, LabProcess8906::class.java).putExtra(EXTRA_KIND_8906, kind).putExtra(EXTRA_TOKEN_8906, token)
                ask.fill(dir8906(app), token)
                if (app.startService(ask) == null) return null
                val until = System.currentTimeMillis() + waitMs
                while (System.currentTimeMillis() < until && !marker.exists()) { try { Thread.sleep(500L) } catch (_: InterruptedException) { break } }
                if (!marker.exists()) return null
                val (handled, file) = readMarker8906(marker.readText())
                return if (handled) file else null
            } catch (_: Throwable) { return null }
            finally { try { marker.delete() } catch (_: Throwable) {} }
        }

        // ── V5.0.9701: the catch head's hourly fit (own thread 978 MB a run in the trading heap, report of 23 Dec 14:02) ──

        /** In the lab: one run over the two files, with the trading process's learning line and pump.fun registry. */
        private fun catchJob9701(ctx: Context, intent: Intent, token: String): String {
            fun path(k: String) = File(intent.getStringExtra(k).orEmpty())
            val research = path(EXTRA_IN_8906); val dataset = path(EXTRA_IN2_9701); val mints = path(EXTRA_MINTS_9701)
            val nowMs = intent.getLongExtra(EXTRA_UNIT_8906, 0L); val epoch = intent.getLongExtra(EXTRA_EPOCH_9701, -1L)
            if (!research.isFile || !dataset.isFile || !mints.isFile || nowMs <= 0L || epoch < 0L) return FAIL_8906
            try { com.lifecyclebot.network.PumpMints9105.adoptInLab9701(mints) } finally { mints.delete() }
            val part = File(dir8906(ctx), "$token.catch.tmp"); val out = File(dir8906(ctx), "$token.catch")
            com.lifecyclebot.engine.truth.CatchHead9069.runToFile9701(research, dataset, epoch, nowMs, part)
            return if (part.renameTo(out)) out.absolutePath else FAIL_8906
        }

        /** In the trading process: the catch head's run made in the lab, as its file (the caller reads and deletes it), or null. */
        internal fun catchHead9701(research: File, dataset: File, epoch: Long, nowMs: Long): File? {
            var mints: File? = null
            try {
                return ask9701(KIND_CATCH_9701, "ch", AUTHORITY_WAIT_MS_9699) { dir, token ->
                    val list = File(dir, "$token.mints").also { mints = it }
                    com.lifecyclebot.network.PumpMints9105.exportFor9701(list)
                    putExtra(EXTRA_IN_8906, research.absolutePath).putExtra(EXTRA_IN2_9701, dataset.absolutePath)
                        .putExtra(EXTRA_MINTS_9701, list.absolutePath).putExtra(EXTRA_EPOCH_9701, epoch).putExtra(EXTRA_UNIT_8906, nowMs)
                }
            } finally { try { mints?.delete() } catch (_: Throwable) {} }
        }

        // ── V5.0.9702: the tree ranker's parse and fit (treeParse 599 MB + treeTrain 69 MB a run, report of 23 Dec 14:02) ──

        /** In the lab: one parse and fit, with the trading process's learning line, lane stops and pump.fun registry. */
        private fun treesJob9702(ctx: Context, intent: Intent, token: String): String {
            val dataset = File(intent.getStringExtra(EXTRA_IN_8906).orEmpty()); val mints = File(intent.getStringExtra(EXTRA_MINTS_9701).orEmpty())
            val epoch = intent.getLongExtra(EXTRA_EPOCH_9701, -1L); val stops = intent.getDoubleArrayExtra(EXTRA_STOPS_9702)
            val lanes = com.lifecyclebot.engine.truth.EdgeModel8537.LANES
            if (!dataset.isFile || !mints.isFile || epoch < 0L || stops == null || stops.size != lanes.size) return FAIL_8906
            try { com.lifecyclebot.network.PumpMints9105.adoptInLab9701(mints) } finally { mints.delete() }
            com.lifecyclebot.engine.truth.LearningEpoch8164.adoptInLab9702(epoch)
            com.lifecyclebot.engine.truth.FieldManual7715.labStops9702 = lanes.indices.associate { lanes[it] to stops[it] }
            val part = File(dir8906(ctx), "$token.trees.tmp"); val out = File(dir8906(ctx), "$token.trees")
            com.lifecyclebot.engine.truth.TreeRanker8737.trainToFile9702(dataset, part)
            return if (part.renameTo(out)) out.absolutePath else FAIL_8906
        }

        /** In the trading process: the tree ranker's run made in the lab, as its file (the caller reads and deletes it), or null. */
        internal fun trees9702(dataset: File, epoch: Long, stops: DoubleArray): File? {
            var mints: File? = null
            try {
                return ask9701(KIND_TREES_9702, "tr", TREES_WAIT_MS_9702) { dir, token ->
                    val list = File(dir, "$token.mints").also { mints = it }
                    com.lifecyclebot.network.PumpMints9105.exportFor9701(list)
                    putExtra(EXTRA_IN_8906, dataset.absolutePath).putExtra(EXTRA_MINTS_9701, list.absolutePath)
                        .putExtra(EXTRA_EPOCH_9701, epoch).putExtra(EXTRA_STOPS_9702, stops)
                }
            } finally { try { mints?.delete() } catch (_: Throwable) {} }
        }

        // ── stage 2: BaseFamily8754's grading (04:38 CPU sample on 5.0.8900: BaseFamily8754.simulate 6.4 s of 30 s) ──

        /** Write [set] and the run's inputs (binary, streamed). */
        internal fun writePaths8906(f: File, set: List<com.lifecyclebot.engine.truth.LaunchReplay8744.Path8748>, solUsd: Double, costPct: Double, needMs: Long) {
            java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(f))).use { o ->
                o.writeDouble(solUsd); o.writeDouble(costPct); o.writeLong(needMs); o.writeInt(set.size)
                for (x in set) writePath9729(o, x)
            }
        }

        /** One path, every field exactly as held. */
        internal fun writePath9729(o: java.io.DataOutputStream, x: com.lifecyclebot.engine.truth.LaunchReplay8744.Path8748) {
            val n = x.t.size; o.writeInt(n); o.writeInt(x.spikes); o.writeLong(x.bornMs)
            for (i in 0 until n) { o.writeLong(x.t[i]); o.writeDouble(x.p[i]); o.writeBoolean(x.buy[i]); o.writeBoolean(x.live[i]) }
            val sol = x.sol; o.writeBoolean(sol != null); if (sol != null) for (v in sol) o.writeDouble(v)
            val w = x.wallet; o.writeBoolean(w != null); if (w != null) for (v in w) o.writeInt(v)
        }

        /** Reads what [writePath9729] wrote. */
        internal fun readPath9729(i: java.io.DataInputStream): com.lifecyclebot.engine.truth.LaunchReplay8744.Path8748 {
            val n = i.readInt(); val spikes = i.readInt(); val born = i.readLong()
            val t = LongArray(n); val p = DoubleArray(n); val b = BooleanArray(n); val l = BooleanArray(n)
            for (k in 0 until n) { t[k] = i.readLong(); p[k] = i.readDouble(); b[k] = i.readBoolean(); l[k] = i.readBoolean() }
            val sv = if (i.readBoolean()) DoubleArray(n) { i.readDouble() } else null
            val wv = if (i.readBoolean()) IntArray(n) { i.readInt() } else null
            return com.lifecyclebot.engine.truth.LaunchReplay8744.Path8748(t, p, b, l, spikes, sv, wv, born)
        }

        /** Read what [writePaths8906] wrote: (solUsd, cost, need) and the paths. */
        internal fun readPaths8906(f: File): Pair<Triple<Double, Double, Long>, List<com.lifecyclebot.engine.truth.LaunchReplay8744.Path8748>> =
            java.io.DataInputStream(java.io.BufferedInputStream(java.io.FileInputStream(f))).use { i ->
                val sol = i.readDouble(); val cost = i.readDouble(); val need = i.readLong(); val count = i.readInt()
                val out = ArrayList<com.lifecyclebot.engine.truth.LaunchReplay8744.Path8748>(count)
                repeat(count) { out += readPath9729(i) }
                Triple(sol, cost, need) to out
            }

        /** Write graded rules as (index into BaseFamily8754.rules8906(need), the nine numbers). */
        internal fun writeGraded8906(f: File, res: List<com.lifecyclebot.engine.truth.BaseFamily8754.Graded>, needMs: Long) {
            val rules = com.lifecyclebot.engine.truth.BaseFamily8754.rules8906(needMs)
            java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(f))).use { o ->
                o.writeInt(res.size)
                for (g in res) {
                    o.writeInt(rules.indexOf(g.rule)); o.writeInt(g.n)
                    for (v in doubleArrayOf(g.mean, g.median, g.exTop3, g.exTop3Se, g.win, g.twoX, g.tenX, g.fiftyX)) o.writeDouble(v)
                }
            }
        }

        /** Read [writeGraded8906]'s file; null when a rule index does not resolve (the two processes disagree on the grid). */
        internal fun readGraded8906(f: File, needMs: Long): List<com.lifecyclebot.engine.truth.BaseFamily8754.Graded>? {
            val rules = com.lifecyclebot.engine.truth.BaseFamily8754.rules8906(needMs)
            return java.io.DataInputStream(java.io.BufferedInputStream(java.io.FileInputStream(f))).use { i ->
                val out = ArrayList<com.lifecyclebot.engine.truth.BaseFamily8754.Graded>()
                repeat(i.readInt()) {
                    val idx = i.readInt(); val n = i.readInt(); val v = DoubleArray(8) { i.readDouble() }
                    val rule = rules.getOrNull(idx) ?: return@use null
                    out += com.lifecyclebot.engine.truth.BaseFamily8754.Graded(rule, n, v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7])
                }
                out
            }
        }

        /** In the lab: grade the family on the paths at [inPath]; the result file's path, or [FAIL_8906]. */
        private fun familyJob8906(ctx: Context, inPath: String, token: String): String {
            val inFile = File(inPath).takeIf { it.exists() } ?: return FAIL_8906
            val (args, set) = readPaths8906(inFile)
            val res = com.lifecyclebot.engine.truth.BaseFamily8754.grade8906(set, args.first, args.second, args.third)
            val out = File(dir8906(ctx), "$token.graded")
            writeGraded8906(out, res, args.third)
            return out.absolutePath
        }

        /**
         * In the trading process (LaunchReplay8744's own thread): BaseFamily8754's grading, run in the lab. Null when the lab did
         * not answer in [FAMILY_WAIT_MS_8906] — the caller then grades here, exactly as before 8906.
         */
        internal fun baseFamily8906(set: List<com.lifecyclebot.engine.truth.LaunchReplay8744.Path8748>, solUsd: Double, costPct: Double,
                           needMs: Long): List<com.lifecyclebot.engine.truth.BaseFamily8754.Graded>? {
            val app = com.lifecyclebot.AATEApp.appContextOrNull() ?: return null
            sweep8906(app, System.currentTimeMillis())
            val token = "bf_${System.currentTimeMillis()}_${(Math.random() * 1e9).toLong()}"
            val inFile = File(dir8906(app), "$token.paths")
            val marker = File(dir8906(app), "$token.done")
            try {
                writePaths8906(inFile, set, solUsd, costPct, needMs)
                val started = app.startService(Intent(app, LabProcess8906::class.java).putExtra(EXTRA_KIND_8906, KIND_BASE_FAMILY_8906)
                    .putExtra(EXTRA_TOKEN_8906, token).putExtra(EXTRA_IN_8906, inFile.absolutePath)) != null
                if (!started) return null
                val until = System.currentTimeMillis() + FAMILY_WAIT_MS_8906
                while (System.currentTimeMillis() < until && !marker.exists()) { try { Thread.sleep(250L) } catch (_: InterruptedException) { break } }
                if (!marker.exists()) return null
                val (handled, file) = readMarker8906(marker.readText())
                if (!handled || file == null) return null
                return try { readGraded8906(file, needMs) } finally { file.delete() }
            } catch (_: Throwable) { return null }
            finally {
                try { inFile.delete() } catch (_: Throwable) {}
                try { marker.delete() } catch (_: Throwable) {}
            }
        }

        /**
         * In the trading process (off the main thread): the launch-hour export, made in the lab; this process's own export
         * when the lab did not answer. Null when there are no launch observations, as before.
         */
        fun launchHourExport8906(app: Context): File? {
            sweep8906(app, System.currentTimeMillis())
            val token = "lh_${System.currentTimeMillis()}_${(Math.random() * 1e9).toLong()}"
            val marker = File(dir8906(app), "$token.done")
            val started = try {
                app.startService(Intent(app, LabProcess8906::class.java).putExtra(EXTRA_KIND_8906, KIND_LAUNCH_HOUR_8906)
                    .putExtra(EXTRA_TOKEN_8906, token)
                    .putExtra(EXTRA_UNIT_8906, com.lifecyclebot.engine.truth.LaunchHour8628.unitMismatchRejected8906())) != null
            } catch (_: Throwable) { false }
            if (started) {
                val until = System.currentTimeMillis() + WAIT_MS_8906
                while (System.currentTimeMillis() < until && !marker.exists()) { try { Thread.sleep(250L) } catch (_: InterruptedException) { break } }
                if (marker.exists()) {
                    val (handled, file) = try { readMarker8906(marker.readText()) } catch (_: Throwable) { false to null }
                    try { marker.delete() } catch (_: Throwable) {}
                    if (handled) {
                        try { PipelineHealthCollector.labelInc("LAB_8906_EXPORT_OK") } catch (_: Throwable) {}
                        return file
                    }
                }
            }
            try { PipelineHealthCollector.labelInc("LAB_8906_EXPORT_FALLBACK") } catch (_: Throwable) {}
            return com.lifecyclebot.engine.truth.LaunchHour8628.export(app.cacheDir, System.currentTimeMillis())
        }
    }
}
