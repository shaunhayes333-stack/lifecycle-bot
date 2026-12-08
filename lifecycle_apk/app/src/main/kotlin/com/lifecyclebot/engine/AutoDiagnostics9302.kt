package com.lifecyclebot.engine

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.lifecyclebot.BuildConfig
import com.lifecyclebot.collective.CollectiveLearning
import com.lifecyclebot.data.BotConfig
import com.lifecyclebot.data.ConfigStore
import com.lifecyclebot.engine.truth.PerCoinTruth9256
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Automatic bounded local evidence. Remote delivery is separate, OFF until the owner authorizes the exact DB origin.
 * No raw bank/database/config export, no full report/learner rebuild, and no execution authority.
 */
object AutoDiagnostics9302 {
    private const val PREFS = "automatic_diagnostics_9302"
    private const val APPROVED_ORIGIN = "approved_private_database_origin"
    private const val LAST_SENT = "last_uploaded_snapshot"
    private const val INSTANCE = "diagnostic_instance_id"
    private const val INTERVAL_SECONDS = 300L
    private const val KEEP_MS = 24L * 60L * 60L * 1000L
    private const val MAX_FILES = 288
    private const val MAX_DISK_BYTES = 32L * 1024L * 1024L
    private const val CAPTURE_BUDGET_NS = 2_000_000_000L
    private const val TABLE = "operator_diagnostic_snapshots_9302"
    private val started = AtomicBoolean()
    private val manualQueued = AtomicBoolean()
    private val worker by lazy {
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "AATE-AutoDiagnostics-9302").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
        }
    }
    private val processId = UUID.randomUUID().toString()
    @Volatile private var status = "Local capture scheduled; remote delivery OFF"

    fun start(app: Context) {
        if (!started.compareAndSet(false, true)) return
        val context = app.applicationContext
        worker.execute {
            try { pruneLocal(context, System.currentTimeMillis()) }
            catch (_: Exception) { status = "Diagnostic cleanup pending; next scheduled maintenance retained" }
        }
        worker.scheduleWithFixedDelay({
            // A stopped bot needs only retention maintenance. Manual capture remains available.
            try {
                if (BotRuntimeController.snapshot().runtimeActive) captureSafely(context)
                else pruneLocal(context, System.currentTimeMillis())
            }
            catch (_: Exception) { status = "Diagnostic scheduler failed; next scheduled capture retained" }
        }, 60L, INTERVAL_SECONDS, TimeUnit.SECONDS)
    }

    fun statusLine(): String = status
    private fun directory(app: Context): File = File(app.filesDir, "automatic_diagnostics_9302").apply { mkdirs() }
    private fun snapshots(app: Context): List<File> = directory(app).listFiles()
        ?.filter { it.isFile && it.name.matches(Regex("aate_auto_diagnostics_[0-9]+\\.jsonl\\.gz")) }
        ?.sortedBy { it.name } ?: emptyList()

    private fun instanceId(app: Context): String {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(INSTANCE, null)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().also {
            check(prefs.edit().putString(INSTANCE, it).commit())
        }
    }

    /** Call on a background worker; configuration may open encrypted preferences. */
    fun configuredOrigin(app: Context): String? = DiagnosticsPayload9302.endpoint(ConfigStore.load(app).tursoDbUrl)

    fun remoteApproved(app: Context): Boolean {
        val origin = configuredOrigin(app) ?: return false
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(APPROVED_ORIGIN, "") == origin
    }

    /** The UI supplies the origin displayed in the owner's explicit confirmation. Never auto-enabled by hive sharing. */
    fun authorizeRemote(app: Context, displayedOrigin: String?, done: (String) -> Unit) {
        worker.execute {
            try {
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (displayedOrigin == null) {
                    check(prefs.edit().remove(APPROVED_ORIGIN).commit())
                    status = "Local capture active; remote delivery OFF"
                } else {
                    check(displayedOrigin == configuredOrigin(app)) { "Database destination changed; open settings again" }
                    check(prefs.edit().putString(APPROVED_ORIGIN, displayedOrigin).remove(LAST_SENT).commit())
                    status = "Private database authorized; waiting for upload receipt"
                    captureSafely(app.applicationContext)
                }
                done(status)
            } catch (_: Exception) { done("Could not save the diagnostic delivery setting") }
        }
    }

    fun captureNow(app: Context, done: (String) -> Unit) {
        if (!manualQueued.compareAndSet(false, true)) { done("A diagnostic capture is already queued"); return }
        worker.execute {
            try { captureSafely(app.applicationContext); done(status) }
            finally { manualQueued.set(false) }
        }
    }

    private fun configSecrets(cfg: BotConfig): List<String> = cfg.javaClass.declaredFields.mapNotNull { field ->
        if (field.type != String::class.java || field.name == "activeToken" ||
            !Regex("(?i).*(key|secret|token|password|mnemonic|seed|b58).*").matches(field.name)) null
        else { field.isAccessible = true; (field.get(cfg) as? String)?.takeIf { it.length >= 16 } }
    }.distinct()

    /** Only the already-loaded trial's bounded scalar snapshot; no pooled labels can become trial authority. */
    internal fun formingProofPayload9302(snapshot: PerCoinTruth9256.FormingDiagnostics9302): JSONObject {
        val lanes = JSONArray()
        for (lane in snapshot.lanes) lanes.put(JSONObject().put("lane", lane.lane).put("n", lane.n)
            .put("meanNetPct", lane.meanNetPct ?: JSONObject.NULL).put("lowerBoundNetPct", lane.lowerBoundNetPct ?: JSONObject.NULL)
            .put("pending", lane.pending).put("missing", lane.missing).put("unresolvedMatured", lane.unresolvedMatured)
            .put("legacyAwaitingReplay", lane.legacyAwaitingReplay)
            .put("latestObservedAtMs", lane.latestObservedAtMs ?: JSONObject.NULL)
            .put("nextMaturityAtMs", lane.nextMaturityAtMs ?: JSONObject.NULL).put("evidenceRevision", lane.evidenceRevision)
            .put("statisticallyProven", lane.statisticallyProven).put("durable", lane.durable).put("proven", lane.proven))
        return JSONObject().put("sampledAtMs", snapshot.sampledAtMs).put("state", snapshot.state)
            .put("loadFailure", snapshot.loadFailure ?: JSONObject.NULL).put("pathBasis", snapshot.pathBasis)
            .put("entries", snapshot.entries ?: JSONObject.NULL).put("capacity", snapshot.capacity)
            .put("capacityRefusalsThisProcess", snapshot.capacityRefusals)
            .put("source", "LANE_SCOPED_UNIQUE_PAPER_FORMING_PASSES").put("legacyPooledAuthority", false)
            .put("bookRevision", if (snapshot.loaded) snapshot.bookRevision else JSONObject.NULL)
            .put("writtenRevision", if (snapshot.loaded) snapshot.writtenRevision else JSONObject.NULL)
            .put("writePending", if (snapshot.loaded) snapshot.writePending else JSONObject.NULL)
            .put("writeQueuedOrRunning", snapshot.writeQueuedOrRunning).put("lanes", lanes)
            .put("minimumN", 100).put("standardErrors", 2).put("modeledCostPct", 3)
            .put("scope", "PAPER_PATH_TRIAL_NOT_REALIZED_PROFIT").put("currentExecutableCostStillBinds", true)
    }

    /** Only bounded in-memory counters/rings. Never calls the full report or the heard-clock sweep that dispatches work. */
    private fun health9302(): JSONObject {
        val rt = Runtime.getRuntime()
        val out = JSONObject().put("kind", "runtime_health").put("elapsedRealtimeMs", android.os.SystemClock.elapsedRealtime())
            .put("processCpuMs", android.os.Process.getElapsedCpuTime())
            .put("usedHeapBytes", rt.totalMemory() - rt.freeMemory()).put("maxHeapBytes", rt.maxMemory())
            .put("nativeHeapBytes", android.os.Debug.getNativeHeapAllocatedSize())
            .put("counterScope", "CUMULATIVE_PROCESS_EVENTS_NOT_UNIQUE_TRADES")
            .put("gcCounterScope", "CUMULATIVE_PROCESS_APPROXIMATE_ART_COUNTERS")
        for (key in listOf("gc-count", "gc-time", "bytes-allocated", "bytes-freed", "blocking-gc-count", "blocking-gc-time")) {
            val value = try { android.os.Debug.getRuntimeStat("art.gc.$key")?.toLongOrNull() } catch (_: Exception) { null }
            out.put("art.gc.$key", value?.takeIf { it >= 0L } ?: JSONObject.NULL)
        }
        val phases = JSONObject()
        for (phase in RuntimePipelineBadges8144.FUNNEL_PHASES) phases.put(phase, PipelineHealthCollector.phaseCountNow8144(phase))
        return out.put("phaseEvents", phases)
            .put("executorEvents", JSONObject(com.lifecyclebot.engine.runtime.ExecutionCounterContract.snapshot()))
            .put("heardTokens", com.lifecyclebot.engine.truth.HeardClock9075.heardTotal9075())
            .put("firstDecidedTokens", com.lifecyclebot.engine.truth.HeardClock9075.decidedTotal9075())
            .put("anrHints", PipelineHealthCollector.anrHintCountNow()).put("maxFrameGapMs", PipelineHealthCollector.maxFrameGapMsNow())
            .put("cycleTiming", CycleClock9238.statusLine9238().take(8192))
            .put("firstDecisionTiming", com.lifecyclebot.engine.truth.DecisionLatency8882.statusLine8882().take(8192))
            .put("decisionToFillTiming", com.lifecyclebot.engine.truth.HeardClock9075.fillLine9080().take(4096))
            .put("allocationMeter", AllocMeter9261.statusLine9261().take(8192))
            .put("decisionCycleQueue", DecisionCycleQueue9302.runtime.statusLine().take(1024))
            .put("formingRunProof9302", formingProofPayload9302(PerCoinTruth9256.formingDiagnostics9302()))
    }

    private fun captureSafely(app: Context) {
        try {
            // This worker owns every capture/save/maintenance operation. No active .tmp can be
            // deleted here; a remaining partial file belongs to a previously interrupted process.
            pruneLocal(app, System.currentTimeMillis())
            val cfg = ConfigStore.load(app)
            val secrets = configSecrets(cfg)
            val now = System.currentTimeMillis()
            val sessionStart = PipelineHealthCollector.sessionStartedAtMs7250()
            val rt = BotRuntimeController.snapshot()
            val dir = directory(app)
            val target = File(dir, "aate_auto_diagnostics_$now.jsonl.gz")
            val pending = File(dir, target.name + ".tmp")
            val budget = DiagnosticsPayload9302.CaptureBudget9317(CAPTURE_BUDGET_NS)
            val journalSource = DiagnosticsPayload9302.SampleSource9317("journal", DiagnosticsPayload9302.MAX_TRADES) {
                // Keep the existing newest-first raw receipt order, including partials/re-entries.
                val trades = TradeHistoryStore.diagnosticRows9302(DiagnosticsPayload9302.MAX_TRADES)
                DiagnosticsPayload9302.Sample9317(trades.size, { DiagnosticsPayload9302.trade(trades[it], sessionStart, secrets) })
            }
            val healthSource = DiagnosticsPayload9302.SampleSource9317("health", 0) {
                DiagnosticsPayload9302.Sample9317(0, metadata = health9302())
            }
            var waiting: com.lifecyclebot.engine.truth.HeardClock9075.WaitingSnapshot9309? = null
            val waitingSource = DiagnosticsPayload9302.SampleSource9317("waiting",
                com.lifecyclebot.engine.truth.HeardClock9075.MAX_WAITING_ROWS_9309) {
                val sampled = com.lifecyclebot.engine.truth.HeardClock9075.waitingDiagnostics9309(
                    com.lifecyclebot.engine.truth.HeardClock9075.MAX_WAITING_ROWS_9309, budget.deadlineNs)
                waiting = sampled
                DiagnosticsPayload9302.Sample9317(sampled.rows.size, {
                    DiagnosticsPayload9302.waitingRow9309(sampled.rows[it], sampled.sampleStartedAtMs, sessionStart, secrets)
                }, DiagnosticsPayload9302.waitingSnapshot9309(sampled))
            }
            val episodeSource = DiagnosticsPayload9302.SampleSource9317("episodes", DiagnosticsPayload9302.MAX_EPISODES) {
                val episodes = DecisionEpisode8535.diagnostics9302(DiagnosticsPayload9302.MAX_EPISODES)
                DiagnosticsPayload9302.Sample9317(episodes.size, { DiagnosticsPayload9302.episode(episodes[it], sessionStart, secrets) })
            }
            val runnerPickSource = DiagnosticsPayload9302.SampleSource9317("runnerPicks", DiagnosticsPayload9302.MAX_RUNNER_PICKS_9326) {
                val picks = DecisionEpisode8535.runnerPickDiagnostics9326(DiagnosticsPayload9302.MAX_RUNNER_PICKS_9326)
                DiagnosticsPayload9302.Sample9317(picks.size, { DiagnosticsPayload9302.runnerPick9326(picks[it], sessionStart, secrets) })
            }
            var emittedResearch = 0
            try {
                GZIPOutputStream(pending.outputStream().buffered(16 * 1024)).use { compressed ->
                    val out = DiagnosticsPayload9302.Lines(compressed)
                    out.append(JSONObject().put("kind", "capture").put("schema", 9302).put("capturedAtMs", now)
                        .put("build", BuildConfig.VERSION_NAME).put("processId", processId)
                        .put("deviceInstanceId", instanceId(app))
                        .put("captureSessionStartedAtMs", sessionStart).put("runtimeGeneration", rt.runtimeGeneration)
                        .put("runtimeState", rt.state.name).put("runtimeMode", if (rt.paperMode) "PAPER" else "LIVE")
                        .put("scope", "BOUNDED_SAMPLE_NOT_COMPLETE_SESSION_OR_LIFETIME")
                        .put("episodeLimit", DiagnosticsPayload9302.MAX_EPISODES).put("journalRowLimit", DiagnosticsPayload9302.MAX_TRADES)
                        .put("runnerPickLimit", DiagnosticsPayload9302.MAX_RUNNER_PICKS_9326)
                        .put("waitingRowLimit", com.lifecyclebot.engine.truth.HeardClock9075.MAX_WAITING_ROWS_9309)
                        .put("researchTailBytesPerSource", DiagnosticsPayload9302.TAIL_BYTES)
                        .put("profitRequiresReconciledPosition", true).put("remoteDelivery", "SEPARATE_RECEIPT_REQUIRED"))
                    out.samples9317(journalSource, listOf(healthSource, waitingSource, episodeSource, runnerPickSource), budget)
                    for (name in listOf("edge_dataset_8537.jsonl", "edge_research_8877.jsonl")) {
                        if (!budget.hasTime()) break
                        val source = File(app.filesDir, name)
                        if (!source.isFile) { out.append(JSONObject().put("kind", "source_window").put("source", name).put("state", "MISSING")); continue }
                        val tail = DiagnosticsPayload9302.tail(source)
                        out.append(JSONObject().put("kind", "source_window").put("source", name)
                            .put("sourceBytes", tail.sourceBytes).put("startOffset", tail.startOffset).put("endOffset", tail.endOffset)
                            .put("rowsSelected", tail.lines.size).put("completeHistory", false))
                        for (line in tail.lines) {
                            if (!budget.hasTime()) break
                            DiagnosticsPayload9302.research(line, name, secrets)?.let { if (out.append(it)) emittedResearch++ }
                        }
                    }
                    out.finish(JSONObject().put("timeBudgetReached", !budget.hasTime())
                        .put("captureElapsedMs", budget.elapsedNs() / 1_000_000L).put("captureBudgetOverrunMs", budget.overrunMs())
                        .put("waitingRowsAvailableInSample", waitingSource.available()).put("waitingRowsWritten", waitingSource.written)
                        .put("waitingSnapshotStopReason", waiting?.stopReason ?: waitingSource.state)
                        .put("episodesAvailableInSample", episodeSource.available()).put("episodesWritten", episodeSource.written)
                        .put("journalRowsAvailableInSample", journalSource.available()).put("journalRowsWritten", journalSource.written)
                        .put("sampleStates", JSONObject().put(journalSource.name, journalSource.receipt())
                            .put(healthSource.name, healthSource.receipt()).put(waitingSource.name, waitingSource.receipt())
                            .put(episodeSource.name, episodeSource.receipt()).put(runnerPickSource.name, runnerPickSource.receipt()))
                        .put("laterObservationRowsWritten", emittedResearch)
                        .put("missingEarlierReceiptsPossible", true).put("fullBankExportStillRequiredForCompleteHistory", true))
                }
                check(pending.renameTo(target)) { "Atomic diagnostic save failed" }
            } finally { pending.delete() }
            pruneLocal(app, now)
            status = "Local capture saved at $now; remote delivery OFF"
            uploadIfAuthorized(app, cfg, now)
        } catch (e: Exception) {
            // Exception messages can contain an endpoint or credential. Keep only the type.
            status = "Diagnostic capture/delivery failed: ${e.javaClass.simpleName}; previous local files retained"
        }
    }

    private fun pruneLocal(app: Context, now: Long) {
        DiagnosticLocalFiles9302.removeIncomplete(directory(app))
        val files = snapshots(app).toMutableList()
        var bytes = files.sumOf { it.length() }
        while (files.isNotEmpty() && (files.size > MAX_FILES || bytes > MAX_DISK_BYTES || now - files.first().lastModified() > KEEP_MS)) {
            val old = files.removeAt(0)
            val size = old.length()
            // A failed prune must stop this worker before another capture can exceed retention.
            check(old.delete() || !old.exists()) { "Cannot enforce diagnostic retention" }
            bytes -= size
        }
    }

    private fun uploadIfAuthorized(app: Context, cfg: BotConfig, now: Long) {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val origin = DiagnosticsPayload9302.endpoint(cfg.tursoDbUrl) ?: return
        if (prefs.getString(APPROVED_ORIGIN, "") != origin) return
        if (!cfg.collectiveLearningEnabled || !CollectiveLearning.isEnabled()) {
            status = "Local capture saved; private upload pending (existing database connection unavailable)"; return
        }
        val client = CollectiveLearning.getClient() ?: return
        if (client.diagnosticOrigin9302() != origin) {
            status = "Local capture saved; upload paused because the connected database differs from the approved destination"; return
        }
        val instance = instanceId(app)
        val last = prefs.getString(LAST_SENT, "").orEmpty()
        // One existing-budget HTTP batch, at most three bounded files. Retry keeps the same primary keys.
        val pending = snapshots(app).filter { it.name > last }.take(3)
        if (pending.isEmpty()) return
        val statements = mutableListOf<Pair<String, List<Any?>>>(
            """CREATE TABLE IF NOT EXISTS $TABLE (
                instance_id TEXT NOT NULL, snapshot_id TEXT NOT NULL, captured_ms INTEGER NOT NULL,
                build TEXT NOT NULL, encoding TEXT NOT NULL, payload TEXT NOT NULL,
                PRIMARY KEY(instance_id,snapshot_id))""" to emptyList()
        )
        for (file in pending) {
            check(file.length() <= DiagnosticsPayload9302.MAX_PLAIN_BYTES + 4096L)
            val captured = file.name.removePrefix("aate_auto_diagnostics_").removeSuffix(".jsonl.gz").toLong()
            val capturedBuild = java.util.zip.GZIPInputStream(file.inputStream()).bufferedReader().use {
                JSONObject(it.readLine()).getString("build")
            }
            val payload = java.util.Base64.getEncoder().encodeToString(file.readBytes())
            statements += "INSERT OR IGNORE INTO $TABLE(instance_id,snapshot_id,captured_ms,build,encoding,payload) VALUES(?,?,?,?,?,?)" to
                listOf(instance, file.name, captured, capturedBuild, "gzip+base64+jsonl", payload)
        }
        // This table contains only this feature's disposable snapshots; never delete a journal/learning table.
        statements += "DELETE FROM $TABLE WHERE instance_id=? AND captured_ms<?" to listOf(instance, now - 7L * KEEP_MS)
        val results = runBlocking { withTimeout(12_000L) { client.batch(statements) } }
        // Existing TursoClient may include the final ok/close acknowledgement as an extra successful result.
        if (results.size in statements.size..(statements.size + 1) && results.all { it.success }) {
            prefs.edit().putString(LAST_SENT, pending.last().name).apply()
            status = "Local capture saved; private database received ${pending.size} snapshot(s). Chat reader connection is separate."
        } else status = "Local capture saved; private upload failed, retained for retry"
    }

    fun saveLatest(app: Context, done: (String) -> Unit) {
        worker.execute {
            val result = try {
                val latest = snapshots(app).lastOrNull() ?: error("No capture yet")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = app.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, latest.name)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/gzip")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AATE")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("No destination")
                    try {
                        resolver.openOutputStream(uri)?.use { out -> latest.inputStream().use { it.copyTo(out, 16 * 1024) } }
                            ?: error("No output stream")
                        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                    } catch (e: Exception) { resolver.delete(uri, null, null); throw e }
                    "Saved ${latest.name} to Downloads/AATE"
                } else {
                    val dir = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "AATE").apply { mkdirs() }
                    latest.copyTo(File(dir, latest.name), overwrite = true)
                    "Saved ${latest.name} to the app's Downloads/AATE folder"
                }
            } catch (e: Exception) { "Could not save latest capture: ${e.javaClass.simpleName}" }
            done(result)
        }
    }
}
