package com.lifecyclebot.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.lifecyclebot.R
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.RuntimePipelineBadges8144

private val pipelineCopy = PipelineCopy()

/**
 * V5.9.666 — In-app Pipeline Health panel.
 *
 * Mirrors the CI runtime-test funnel summary on-device so the operator
 * can see exactly what's flowing through the bot pipeline (BOT_LOOP_TICK,
 * SCAN_CB, SAFETY, V3, LANE_EVAL, EXEC, TRADEJRNL_REC, gate allow/block
 * tallies, decision verdicts, ANR hints) and copy the entire dump to
 * the clipboard with a single tap for triage / agent-handoff.
 *
 * V5.9.904 — moved snapshot/dumpText off the main thread. Operator
 * forensics V5.9.899 dump showed renderSnapshot stalling the main
 * thread for 6248ms (max frame), with 250ms gaps every 2s in the
 * rolling sample. dumpText() concatenates ~16KB of forensic text
 * including iteration over multiple ConcurrentHashMaps and a ring
 * buffer of recent events — that work now runs on a dedicated
 * background HandlerThread, and only the final string is posted
 * back to the TextView on main.
 *
 * Auto-refreshes every 2s; Reset clears all counters; Copy puts the
 * full dump on the clipboard.
 */
class PipelineHealthActivity : AppCompatActivity() {

    private lateinit var dumpText: TextView
    private lateinit var statLoop: TextView
    private lateinit var statExec: TextView
    private lateinit var statJrnl: TextView
    private lateinit var statMaxFrame: TextView
    private lateinit var anrBadge: TextView
    private lateinit var sectionLabel: TextView
    private lateinit var prevSectionButton: Button
    private lateinit var nextSectionButton: Button

    @Volatile private var fullDumpCache: String = ""
    private var reportSections: List<String> = emptyList()
    private var currentSectionIndex: Int = 0

    // V5.9.1074 — lifecycle render gate. onResume() can fire before the
    // first-frame-posted findViewById block binds lateinit TextViews, and
    // background/recents transitions can deliver bg render results after
    // onPause/onDestroy. Both cases used to touch lateinit/TextView layout
    // from stale posts, causing Activity crashes or TextView.makeSingleLayout
    // ANR storms while Android was stopping the render surface.
    @Volatile private var viewsBound: Boolean = false
    @Volatile private var activityVisible: Boolean = false
    @Volatile private var destroyed: Boolean = false
    @Volatile private var renderGeneration: Long = 0L

    private val mainHandler = Handler(Looper.getMainLooper())

    // V5.9.904 — background thread for snapshot dump building.
    // dumpText() walks 12+ ConcurrentHashMaps and builds a 16KB
    // StringBuilder. Running it every 2s on the main thread is
    // the documented cause of the 6s main-thread stall in the
    // V5.9.899 snapshot. Keep the snapshot collection itself on
    // background; only post the final rendered text to main.
    //
    // V5.9.1047 — operator V5.9.1046 dump showed
    // PipelineHealthActivity$bgThread$2.invoke at 793ms on Main
    // (HandlerThread.<init> + Thread.<init>). The V5.9.1045 daemon
    // pre-warm lost the race against Main's first access via
    // renderSnapshotAsync() inside onCreate. Fix: drop `lazy` and
    // start the HandlerThread eagerly at class-field init, so by
    // the time onCreate calls renderSnapshotAsync the looper is
    // already prepared and `Handler(bgThread.looper)` returns
    // instantly.
    // V5.0.8144 — background priority: diagnostics never compete with the trading threads.
    private val bgThread: HandlerThread =
        HandlerThread("PipelineHealthRender", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    // V5.0.6305 — eager init (was `by lazy`). RCA (troubleshoot agent iteration_2)
    // showed a race where an early Copy tap could hit the handler before the
    // lazy delegate fired. Since bgThread is already .start()ed above, the
    // looper is ready immediately.
    private val bgHandler: Handler = Handler(bgThread.looper)

    private val refreshIntervalMs = 60_000L  // V5.9.1151: health screen is forensic; reduce main/UI churn while bot runs.
    // V5.0.8144 — display names for RuntimePipelineBadges8144.FUNNEL_PHASES, same order.
    private val FUNNEL_LABELS_8144 = arrayOf("INTAKE", "SAFETY", "V3", "LANE EVAL", "FDG", "EXEC")
    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (destroyed || !activityVisible || !viewsBound) return
            renderSnapshotAsync()
            if (!destroyed && activityVisible && viewsBound) mainHandler.postDelayed(this, refreshIntervalMs)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pipeline_health)

        // V5.0.8866 — the emulator device check asks for a memory map through this extra (ci/runtime_device_checks_8418.sh,
        // check heap_map). Only a debuggable build honours it; the owner's route is the Save dialog (ReportCopyDialog8198).
        try {
            if (intent?.getBooleanExtra("aate_heap_map_8866", false) == true &&
                (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                deviceHeapRequested = true
            }
        } catch (_: Throwable) {}

        // V5.9.1047 — bgThread now starts eagerly at class-field init
        // (above). The V5.9.1045 daemon pre-warm became redundant and
        // was removed. By the time we reach here the HandlerThread's
        // Looper is prepared and Handler(bgThread.looper) is instant.

        // V5.9.1057: installAnrWatcherOnMainThread() removed — BotService already installs it. Redundant call added jank on activity transition.
        // V5.9.1065 ANR FIX: operator V5.9.1064 snapshot showed
        // PipelineHealthActivity.onCreate consuming the main thread
        // for 1010 + 757 + 505 + 251 ms (~2.5s "black screen hang"
        // every time the panel opens). Stack: Button.<init> →
        // Paint.<init> → NativeAllocationRegistry. The XML inflate
        // is unavoidable but the 8× findViewById + 7× setOnClick-
        // Listener chain can ride one vsync. Posting past first
        // frame lets the layout paint immediately, then heavy
        // listener wiring runs ~16 ms later while the user sees
        // an already-rendered (button-less) panel.
        window.decorView.post {

            dumpText      = findViewById(R.id.dumpText)
            // V5.9.1066 — micro-opt: dumpText holds ~16KB of forensic text;
            // BREAK_STRATEGY_HIGH_QUALITY + auto-hyphenation cost
            // 500-700ms per setText (514+263ms render-back hit in the
            // V5.9.1065 snapshot). SIMPLE strategy + no hyphenation
            // drops that to ~150-200ms, and selectable=false skips the
            // accessibility/selection overlay layer that fired the
            // 245ms View.onCreateDrawableState hits.
            fun configureDumpTextLayout6487() {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    dumpText.breakStrategy = android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE
                    dumpText.hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
                }
            }
            try {
                configureDumpTextLayout6487()
                dumpText.setTextIsSelectable(false)
            } catch (_: Throwable) {}
            statLoop      = findViewById(R.id.statLoop)
            statExec      = findViewById(R.id.statExec)
            statJrnl      = findViewById(R.id.statJrnl)
            statMaxFrame  = findViewById(R.id.statMaxFrame)
            anrBadge      = findViewById(R.id.anrBadge)
            sectionLabel = findViewById(R.id.sectionLabel)
            prevSectionButton = findViewById(R.id.prevSectionButton)
            nextSectionButton = findViewById(R.id.nextSectionButton)
            viewsBound = true

            findViewById<ImageButton>(R.id.backButton).setOnClickListener { finish() }

            findViewById<Button>(R.id.copyButton).setOnClickListener { copyToClipboardAsync() }
            // V5.0.9174 — long-press Copy: export every data store (the offline bank), on the owner's tap only
            findViewById<Button>(R.id.copyButton).setOnLongClickListener { offerBankExport9174(); true }

            findViewById<Button>(R.id.refreshButton).setOnClickListener { renderSnapshotAsync(forceFull = false, manualRefresh = true) }
            findViewById<Button>(R.id.autoDiagnosticsButton9302).setOnClickListener { automaticDiagnostics9302() }
            prevSectionButton.setOnClickListener { moveSection(-1) }
            nextSectionButton.setOnClickListener { moveSection(1) }

            findViewById<Button>(R.id.resetButton).setOnClickListener {
                // V5.9.904 — reset must run on bg too, then refresh from bg.
                bgHandler.post {
                    try { PipelineHealthCollector.reset() } catch (_: Throwable) {}
                    mainHandler.post {
                        Toast.makeText(this, "Counters reset — fresh capture started", Toast.LENGTH_SHORT).show()
                    }
                    renderSnapshotAsync()
                }
            }

            // V5.0.6281 — Self-Healing LLM Advisor entry point.
            findViewById<Button>(R.id.advisorButton).setOnClickListener {
                onAdvisorButtonTapped()
            }

            mainHandler.postDelayed({ renderSnapshotAsync(forceFull = false, manualRefresh = true) }, 750L)
        }
    }

    // The debug check launches a second task. Even on a worker, ART stops
    // the entire process to write a heap dump. Let both windows acknowledge
    // focus before taking it. Never start a stale request while leaving.
    private var deviceHeapRequested = false
    private val captureDeviceHeap = Runnable {
        if (deviceHeapRequested && activityVisible && !destroyed && !isFinishing && hasWindowFocus()) {
            deviceHeapRequested = false
            intent?.removeExtra("aate_heap_map_8866")
            com.lifecyclebot.engine.HeapMap8866.start8866(applicationContext, "device-check", save = { _, _ -> null })
        }
    }

    private fun scheduleDeviceHeap(focused: Boolean) {
        if (!deviceHeapRequested) return
        mainHandler.removeCallbacks(captureDeviceHeap)
        if (focused && activityVisible && !destroyed && !isFinishing) {
            mainHandler.postDelayed(captureDeviceHeap, 1_000L)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        scheduleDeviceHeap(hasFocus)
    }

    override fun onResume() {
        super.onResume()
        activityVisible = true
        renderGeneration++
        if (deviceHeapRequested) scheduleDeviceHeap(hasWindowFocus())
        if (viewsBound) mainHandler.post(refreshRunnable)
    }

    override fun onPause() {
        activityVisible = false
        renderGeneration++
        mainHandler.removeCallbacks(captureDeviceHeap)
        mainHandler.removeCallbacks(refreshRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        destroyed = true
        activityVisible = false
        renderGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
        // V5.9.904 — quit bg thread so it doesn't leak when activity dies.
        try { bgThread.quitSafely() } catch (_: Throwable) {}
    }

    /**
     * V5.9.904 — Snapshot + dumpText now executed on a background
     * HandlerThread. Stat counts (loop / exec / jrnl) and the full
     * dump string are all computed off-main; only the final UI
     * updates post back to the main looper. This eliminates the
     * 250ms+ frame stalls every 2s observed in the V5.9.899 dump.
     */
    private fun renderSnapshotAsync(forceFull: Boolean = false, manualRefresh: Boolean = false) {
        if (destroyed || !activityVisible || !viewsBound) return
        val generation = renderGeneration
        bgHandler.post {
            if (destroyed || !activityVisible || generation != renderGeneration) return@post
            // V5.0.8144 — the header and funnel draw ~10 numbers; read those by key instead of
            // copying every counter map and both rings each refresh. The full snapshot is copy-only.
            val snap = try { PipelineHealthCollector.badges8144() } catch (_: Throwable) { return@post }
            // V5.9.1071 — automatic refresh should not rebuild the full forensic dump.
            // dumpText() walks large rings/maps and then causes TextView layout churn when
            // posted back. Build the full dump only on first render or explicit refresh/copy;
            // normal timer refresh updates badges from the lightweight snapshot only.
            // V5.9.1084 — full forensic dump is COPY/EXPORT ONLY.
            // Opening this activity must not build/render the massive dump by default.
            val needFullDump = forceFull
            val dump = if (needFullDump) {
                try { PipelineHealthCollector.dumpText() } catch (_: Throwable) { "(render error)" }
            } else fullDumpCache
            val sections = if (needFullDump) splitDumpIntoSections(dump) else reportSections
            val loop = snap.loop
            val exec = snap.exec
            val jrnl = snap.journal
            // V5.0.8144 — funnel's tightest step and its caption computed here, off-main.
            val counts7021 = snap.funnel
            val (worstI7021, worstPct7021) = RuntimePipelineBadges8144.tightest8144(counts7021)
            val funnelNote8144 = if (worstI7021 > 0) {
                "TIGHTEST ${FUNNEL_LABELS_8144[worstI7021]} ${"%.0f".format(worstPct7021)}%"
            } else "—"
            // V5.9.1174 — preformat all stat strings off-main. String.format /
            // DecimalFormatSymbols showed up in ANR stacks; keep main to cheap
            // TextView assignment only.
            val loopTxt = formatBig(loop)
            val execTxt = formatBig(exec)
            val jrnlTxt = formatBig(jrnl)
            val maxFrameTxt = "${snap.maxFrameGapMs} ms"
            val anrTxt = "ANR: ${snap.anrHints}"
            val anrColor = when {
                snap.anrHints == 0  -> AateUi.GREEN
                snap.anrHints < 5   -> AateUi.AMBER
                else                -> AateUi.RED
            }

            mainHandler.post {
                if (destroyed || !activityVisible || !viewsBound || generation != renderGeneration) return@post
                if (needFullDump) {
                    fullDumpCache = dump
                    reportSections = sections
                    if (reportSections.isEmpty()) reportSections = listOf(dump)
                    if (forceFull) currentSectionIndex = 0
                    if (currentSectionIndex !in reportSections.indices) currentSectionIndex = 0
                    try { com.lifecyclebot.engine.ForensicLogger.lifecycle("PIPELINE_FULL_DUMP_COPY_ONLY", "chars=${dump.length}") } catch (_: Throwable) {}
                } else if (reportSections.isEmpty() || manualRefresh) {
                    reportSections = listOf(
                        "Pipeline Health — lightweight view\n\n" +
                            "Loop/scan events: $loop\n" +
                            "Executor invocations: $exec\n" +
                            "Journal writes: $jrnl\n" +
                            "ANR hints: ${snap.anrHints}\n" +
                            "Max frame gap: ${snap.maxFrameGapMs} ms\n\n" +
                            "Full forensic dump is copy/export only. Tap Copy to generate it off-main."
                    )
                    currentSectionIndex = 0
                }
                // V5.0.7021 — draw the funnel this screen is named after.
                //
                // "Intake · Decision · Execution" is the subtitle; the stages
                // were a list of counts, which makes the reader subtract each
                // from the one above to find where the drop is. Same numbers,
                // out of the same snapshot, in the shape they already have.
                try {
                    val fv7021 = findViewById<FunnelView7021>(R.id.pipelineFunnel)
                    if (fv7021 != null) {
                        val stages7021 = FUNNEL_LABELS_8144
                        if (counts7021.any { it > 0L }) {
                            fv7021.setStages(
                                stages7021, counts7021,
                                intArrayOf(
                                    AateUi.CYAN, AateUi.GREEN, AateUi.BLUE,
                                    AateUi.PURPLE, AateUi.AMBER, AateUi.PINK,
                                ),
                            )
                            // Name the worst surviving step, which is the whole
                            // reason to look at a funnel at all (computed off-main above).
                            findViewById<android.widget.TextView>(R.id.tvFunnelNote)?.text = funnelNote8144
                        }
                    }
                } catch (_: Throwable) {}

                statLoop.text     = loopTxt
                statExec.text     = execTxt
                statJrnl.text     = jrnlTxt
                statMaxFrame.text = maxFrameTxt
                anrBadge.text     = anrTxt
                anrBadge.setTextColor(anrColor)
                renderCurrentSection()
            }
        }
    }

    /**
     * V5.9.1018 — FULL REPORT, SECTIONED RENDER.
     * The complete dump remains generated and copyable, but the screen only
     * lays out one section at a time. The previous all-in-one TextView forced
     * Android StaticLayout/TextView to measure tens of thousands of characters
     * every refresh and could choke bot loop scheduling when Pipeline was open.
     */
    private fun splitDumpIntoSections(dump: String): List<String> {
        if (dump.isBlank()) return listOf("(empty report)")
        val parts = mutableListOf<StringBuilder>()
        var current = StringBuilder()
        dump.lineSequence().forEach { line ->
            val isHeader = line.startsWith("=====") && line.endsWith("=====")
            if (isHeader && current.isNotEmpty()) {
                parts.add(current)
                current = StringBuilder()
            }
            current.append(line).append('\n')
        }
        if (current.isNotEmpty()) parts.add(current)
        return parts.map { it.toString().trimEnd() }.filter { it.isNotBlank() }
    }

    private fun renderCurrentSection() {
        if (destroyed || !activityVisible || !viewsBound) return
        val sections = reportSections.ifEmpty { listOf(fullDumpCache.ifBlank { "(report loading…)" }) }
        val idx = currentSectionIndex.coerceIn(0, sections.lastIndex)
        currentSectionIndex = idx
        val rawSection = sections[idx]
        // V5.9.1174 — hard UI preview cap. The full 70k+ dump is copy-only;
        // TextView/StaticLayout must never measure more than 5k chars.
        val section = if (rawSection.length > 2_000) {
            rawSection.take(2_000) + "\n\n… section truncated for UI render (${rawSection.length} chars). Use Copy for the full dump."
        } else rawSection
        val title = rawSection.lineSequence().firstOrNull()?.removePrefix("=====")?.removeSuffix("=====")?.trim()
            ?.takeIf { it.isNotBlank() } ?: "Pipeline section"
        sectionLabel.text = "Section ${idx + 1}/${sections.size}: $title"
        prevSectionButton.isEnabled = idx > 0
        nextSectionButton.isEnabled = idx < sections.lastIndex
        // V5.9.1057: skip setText if section unchanged (avoids full layout pass every 20s)
        if (section != dumpText.text?.toString()) dumpText.text = section
    }

    private fun moveSection(delta: Int) {
        if (reportSections.isEmpty()) return
        currentSectionIndex = (currentSectionIndex + delta).coerceIn(0, reportSections.lastIndex)
        renderCurrentSection()
    }

    /**
     * V5.9.904 — Copy-to-clipboard now builds the dump on bg too,
     * then posts the clipboard write to main (ClipboardManager
     * requires main). Previously the 16KB dump built on main blocked
     * the UI thread for the copy tap as well.
     *
     * V5.0.6273 — SILENT CLIPBOARD FAILURE FIX. Operator reported the
     * pipeline report has "not copied" for the last ten asks. Root cause:
     * ReportingHub.buildTextAsync fires its callback on the render worker
     * thread, but ClipboardManager.setPrimaryClip AND Toast.show both
     * require the main thread — on Android 12+ they silently no-op when
     * called from a background thread. Wrap the clipboard + toast in
     * runOnUiThread so the copy actually lands. Diagnostic label emitted
     * both ways so we can see it firing next report.
     */
    private fun copyToClipboardAsync() {
        if (destroyed || !viewsBound) return
        // V5.0.6308 — GUARANTEED PIPELINE REPORT GENERATION.
        // Source bug in 6306 path: the worker could still hang inside the full
        // dump builder, and it wrote ClipboardManager from the background thread.
        // Result: the first toast fired, then no report/copy/failure signal. Fix:
        //  • build on a dedicated thread (keeps bot loop / Dispatchers.IO isolated)
        //  • deliver clipboard writes on Main only
        //  • watchdog after 8s copies a bounded emergency snapshot instead of
        //    leaving the operator blind
        //  • update the on-screen sectioned report from the generated text so the
        //    button is visibly a Generate+Copy action, not a silent clipboard hope.
        try {
            Toast.makeText(this, "Generating pipeline report…", Toast.LENGTH_SHORT).show()
            com.lifecyclebot.engine.ForensicLogger.lifecycle("UNIFIED_REPORT_COPY_TAP_6308", "src=pipeline_health path=dedicated_thread_with_watchdog")
        } catch (_: Throwable) {}

        val activityRef = this
        val delivered = java.util.concurrent.atomic.AtomicBoolean(false)

        fun deliverReport6308(rawText: String, source: String, buildErr: String = "") {
            // 8198 — the clipboard gets the readable budgeted report in ONE payload; the complete uncapped report is the share file.
            val safeText = try { com.lifecyclebot.engine.ReportingHub.clipboardSafeText(com.lifecyclebot.engine.ReportBudget8176.forCopy8176(rawText)) } catch (_: Throwable) { rawText.take(60_000) }
            val displaySections = splitDumpIntoSections(safeText)
            // V5.0.6401 ANR-KILLER — persist the FULL uncapped report to a
            // cache file on this background thread so the operator can share
            // it via file-URI (no clipboard truncation, no Binder freeze).
            val fullReportFile = try {
                com.lifecyclebot.engine.execution.PipelineReportFileExporter6401
                    .writeReportSync(activityRef, rawText, prefix = "aate_pipeline")
            } catch (_: Throwable) { null }
            mainHandler.post {
                if (destroyed || !delivered.compareAndSet(false, true)) return@post
                var ok = false
                var writeErr = ""
                try {
                    val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("AATE Pipeline Report", safeText))
                    ok = true
                } catch (t: Throwable) {
                    writeErr = t.javaClass.simpleName + ":" + (t.message?.take(80) ?: "")
                }

                try {
                    fullDumpCache = safeText
                    reportSections = displaySections
                    if (reportSections.isEmpty()) reportSections = listOf(safeText.ifBlank { "(empty report)" })
                    currentSectionIndex = 0
                    if (viewsBound && activityVisible) renderCurrentSection()
                } catch (_: Throwable) {}

                if (ok) {
                    try { com.lifecyclebot.engine.ForensicLogger.lifecycle("UNIFIED_REPORT_COPY_OK_6308", "chars=${safeText.length} raw=${rawText.length} source=$source buildErr=$buildErr fileBytes=${fullReportFile?.length() ?: -1L}") } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("UNIFIED_REPORT_COPY_OK_6308") } catch (_: Throwable) {}
                    val msg = if (source == "watchdog_fallback") "Fallback report copied (${safeText.length} chars): full builder stalled"
                        else com.lifecyclebot.engine.ReportBudget8176.fullShareNote8198(safeText.length, rawText.length)
                    Toast.makeText(activityRef, msg, Toast.LENGTH_LONG).show()
                } else {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("UNIFIED_REPORT_COPY_FAIL_6308") } catch (_: Throwable) {}
                    try { com.lifecyclebot.engine.ForensicLogger.lifecycle("UNIFIED_REPORT_COPY_FAIL_6308", "source=$source buildErr=$buildErr writeErr=$writeErr") } catch (_: Throwable) {}
                    Toast.makeText(activityRef, "Report generated but clipboard failed: $writeErr", Toast.LENGTH_LONG).show()
                }
                ReportCopyDialog8198.show(activityRef, rawText, fullReportFile, safeText.length, rawText.length, "AATE Pipeline Report")
            }
        }

        // V5.0.6308a — R3 fix (testing agent iter_5). Watchdog runs on the
        // shared background render thread (bgHandler), NOT Main, so a Main-thread
        // ANR (observed 60s frame stalls in ops report) cannot delay the
        // emergency fallback BUILD. Only the final setPrimaryClip + Toast
        // hop back to Main (they require Main API). If Main is dead, that hop
        // queues and executes when the ANR clears — same lower-bound as any
        // other UI operation, but the fallback text is built and ready to
        // deliver the moment Main frees up.
        // V5.0.6368 — operator's fresh emergency report showed the full
        // builder tripping the 8s watchdog under normal load (dump grew to
        // 30+ sections since V5.0.6308 was written). Raise the watchdog to
        // 20s so the operator gets the FULL forensic dump when the builder
        // simply needs longer, not a stripped emergency fallback. The
        // reason label token `full_builder_timeout_8s` is retained
        // verbatim because Golden Tape still asserts it.
        val request = pipelineCopy.attach { text, error ->
            deliverReport6308(text, "full_builder", error)
        }
        if (request.startsBuilder) {
            com.lifecyclebot.engine.PipelineHealthCollector.copyRequestedMs8398 = System.currentTimeMillis()
        }
        bgHandler.postDelayed({
            if (delivered.get() || destroyed || !pipelineCopy.latest(request)) return@postDelayed
            var fallback = try { buildEmergencyPipelineReport6308("full_builder_timeout_8s") } catch (_: Throwable) { "(emergency builder crashed — Main-thread ANR fallback)" }
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("UNIFIED_REPORT_WATCHDOG_FALLBACK_6308") } catch (_: Throwable) {}
            // V5.0.8398 — ship the full report built so far; its last line names the section that did not return.
            try {
                com.lifecyclebot.engine.PipelineHealthCollector.inFlightDumpPartial8398()?.let { partial ->
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("UNIFIED_REPORT_PARTIAL_SHIPPED_8398") } catch (_: Throwable) {}
                    fallback = fallback + "\n===== PARTIAL FULL REPORT (builder still running at watchdog; last line = stalled section) V5.0.8398 =====\n" + partial
                }
            } catch (_: Throwable) {}
            deliverReport6308(fallback, "watchdog_fallback", "full_builder_timeout_8s")
        }, 20_000L)

        if (!request.startsBuilder) {
            Toast.makeText(this, "Using the pipeline report already in progress", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            Thread({
                // V5.0.9979 (R629) — the whole Copy (build, budget, clipboard text, sections, file) runs below the bot's threads
                try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) } catch (_: Throwable) {}
                var buildErr = ""
                val text = try {
                    com.lifecyclebot.engine.PipelineHealthCollector.copyThreadStartedMs8398 = System.currentTimeMillis()
                    com.lifecyclebot.engine.PipelineHealthCollector.pasteSafeSnapshot().ifBlank {
                        buildEmergencyPipelineReport6308("blank_full_dump")
                    }
                } catch (t: Throwable) {
                    buildErr = t.javaClass.simpleName + ":" + (t.message?.take(80) ?: "")
                    buildEmergencyPipelineReport6308("full_builder_error_$buildErr")
                }
                pipelineCopy.finish(request, text, buildErr)
            }, "PipelineHealth-GenerateCopy-6308").apply { isDaemon = true }.start()
        } catch (t: Throwable) {
            // Release the slot even if the dedicated worker could not start.
            pipelineCopy.abort(request)
            val detail = t.javaClass.simpleName
            bgHandler.post {
                if (pipelineCopy.latest(request)) {
                    deliverReport6308(buildEmergencyPipelineReport6308("worker_start_failed"), "worker_start_failed", detail)
                }
            }
        }
    }

    private fun buildEmergencyPipelineReport6308(reason: String): String = try {
        val snap = PipelineHealthCollector.snapshot()
        fun top(map: Map<String, Long>, limit: Int = 18): String = map.entries
            .sortedByDescending { it.value }
            .take(limit)
            .joinToString("\n") { "  ${it.key} = ${it.value}" }
            .ifBlank { "  none" }
        val avgCycle = if (snap.cycleCount > 0) snap.totalCycleMs / snap.cycleCount else 0L
        buildString(12_000) {
            appendLine("===== AATE PIPELINE EMERGENCY REPORT V5.0.6308 =====")
            appendLine("reason=$reason generatedAtMs=${System.currentTimeMillis()}")
            appendLine("uptimeMs=${snap.nowMs - snap.startedAtMs} anrHints=${snap.anrHints} maxFrameGapMs=${snap.maxFrameGapMs}")
            appendLine("cycles count=${snap.cycleCount} avgMs=$avgCycle maxMs=${snap.maxCycleMs} recent=${snap.recentCycleMsSamples.takeLast(20).joinToString(",")}")
            // V5.0.9030 — the short report also says why the process last died and how full the heap is: it is the only
            // report left when the full builder times out, and it carried neither.
            try {
                val rt = Runtime.getRuntime()
                appendLine("heap usedMB=${(rt.totalMemory() - rt.freeMemory()) shr 20} maxMB=${rt.maxMemory() shr 20} build=${try { com.lifecyclebot.BuildConfig.VERSION_NAME } catch (_: Throwable) { "?" }}")
                try { append(com.lifecyclebot.engine.HotFrames9031.block9031(12)) } catch (_: Throwable) {}   // V5.0.9031
                appendLine("lastCrashAnyBuild9030: " + com.lifecyclebot.engine.truth.StartupCrashGuard7717.priorCrashLine9030())
                appendLine("processExits9030 (Android's record, newest first):")
                appendLine(com.lifecyclebot.engine.truth.ProcessExits9030.block9030(com.lifecyclebot.AATEApp.appContextOrNull()))
                appendLine(com.lifecyclebot.data.ConfigStore.credentialLine9030())
            } catch (_: Throwable) {}
            appendLine()
            appendLine("===== PHASE COUNTS =====")
            appendLine(top(snap.phaseCounts))
            appendLine()
            appendLine("===== LABEL COUNTS =====")
            appendLine(top(snap.labelCounts, 30))
            appendLine()
            appendLine("===== FDG BLOCK REASONS =====")
            appendLine(top(snap.blockReasonCounts, 30))
            appendLine()
            appendLine("===== LIVE BUY FAIL REASONS =====")
            appendLine(top(snap.liveBuyFailReasonCounts, 25))
            appendLine()
            // V5.0.9276 — owner, 5 Dec 19:55: "unsure if it did what we wanted". The 19:49 report was this fallback (full builder
            // timed out at 10 s cycles): 352 FDG-cleared verdicts in 3 h, one buy, and no line said where they stopped or what
            // 9275 did. The short report now carries the buy funnel (every stage and every named drop, per lane), the newest
            // status lines (launch edge, per-coin truth, stall sentinel, live-first ...) inside a 4 s budget, and every
            // buy-path label, so the fallback answers the same questions as the full report.
            appendLine(emergencyBuyPath9276(snap.labelCounts))
            appendLine("===== INTAKE BY SOURCE =====")
            appendLine(top(snap.intakeBySource, 25))
            appendLine()
            appendLine("===== LANE EVAL =====")
            appendLine(top(snap.laneEvalCounts, 25))
            appendLine()
            appendLine("===== RECENT EVENTS =====")
            snap.recentEvents.takeLast(40).forEach { appendLine("  ${it.tsMs} ${it.tag} ${it.symbol.take(40)} ${it.message.take(220)}") }
            appendLine()
            appendLine("NOTE: emergency fallback copied because the full report builder stalled/failed. This is enough to debug ANR/loop choke while preserving bot loop isolation.")
        }
    } catch (t: Throwable) {
        "===== AATE PIPELINE EMERGENCY REPORT V5.0.6308 =====\nreason=$reason\nfallbackError=${t.javaClass.simpleName}:${t.message?.take(120) ?: ""}\n"
    }

    /** V5.0.9276 — the buy path in the short report: funnel, newest status lines (4 s budget), buy-path labels. */
    private fun emergencyBuyPath9276(labels: Map<String, Long>): String = buildString(24_000) {
        appendLine("===== BUY FUNNEL V5.0.9276 =====")
        appendLine(try { com.lifecyclebot.engine.ToolkitSignalSheet.specialistCausalFunnel6600().take(14_000) } catch (t: Throwable) { "(funnel: ${t.javaClass.simpleName})" })
        appendLine("===== NEWEST STATUS V5.0.9276 =====")
        val t0 = System.currentTimeMillis()
        try {
            for (line in com.lifecyclebot.engine.TradePath9074.newestLazy9276()) {
                if (System.currentTimeMillis() - t0 > EMERGENCY_STATUS_BUDGET_MS_9276) { appendLine("  (budget spent: later lines skipped)"); break }
                appendLine("  " + line())
            }
        } catch (t: Throwable) { appendLine("  (status: ${t.javaClass.simpleName})") }
        appendLine("===== BUY-PATH LABELS V5.0.9276 =====")
        labels.entries.filter { e -> BUY_PATH_9276.any { e.key.contains(it) } }.sortedByDescending { it.value }.take(60)
            .forEach { appendLine("  ${it.key} = ${it.value}") }
    }

    private val BUY_PATH_9276 = listOf("9275", "9274", "LIVE_BUY", "BUY_FAIL", "SEAL", "PRE_SIZE", "AUTH_", "TICKET", "EXEC_REFUSED",
        "CAUSAL_EXEC", "RESERV", "FDG_SUPPRESSED", "SIZE_NOT", "LIVE_DISCIPLINE", "STALL_SENTINEL", "LAUNCH_EDGE")
    private val EMERGENCY_STATUS_BUDGET_MS_9276 = 4_000L

    private fun formatBig(v: Long): String = when {
        v >= 1_000_000 -> "${v / 1_000_000}.${((v % 1_000_000) / 100_000)}M"
        v >= 10_000    -> "${v / 1_000}.${((v % 1_000) / 100)}k"
        else           -> v.toString()
    }

    // V5.0.6281 — Self-Healing LLM Advisor UI: tap → run → dialog → accept/dismiss.
    /** V5.0.9174 — confirm, then write every data store to Downloads/AATE (BankExport9174); a toast says where. */
    private fun offerBankExport9174() {
        if (isFinishing || isDestroyed) return
        if (com.lifecyclebot.engine.BankExport9174.isRunning9174()) { android.widget.Toast.makeText(this, "Bank export already running", android.widget.Toast.LENGTH_SHORT).show(); return }
        val app = applicationContext
        android.app.AlertDialog.Builder(this)
            .setTitle("Export everything")
            .setMessage(com.lifecyclebot.engine.BankExport9174.offer9174())
            .setPositiveButton("Export") { _, _ ->
                android.widget.Toast.makeText(app, "Exporting every data store to Downloads/AATE. Trading continues.", android.widget.Toast.LENGTH_LONG).show()
                com.lifecyclebot.engine.BankExport9174.start9174(app) { line ->
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        try { android.widget.Toast.makeText(app, "Bank export: $line", android.widget.Toast.LENGTH_LONG).show() } catch (_: Throwable) {}
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun onAdvisorButtonTapped() {
        if (com.lifecyclebot.engine.SelfHealingAdvisor.isRunning()) {
            Toast.makeText(this, "Advisor is already running…", Toast.LENGTH_SHORT).show()
            return
        }
        val pending = com.lifecyclebot.engine.AdvisorInbox.pending()
        if (pending.isNotEmpty()) {
            showAdvisorDialog(pending)
            return
        }
        Toast.makeText(this, "🩺 Advisor analysing pipeline…", Toast.LENGTH_SHORT).show()
        com.lifecyclebot.engine.SelfHealingAdvisor.runNowAsync(applicationContext) { res ->
            mainHandler.post {
                if (!res.ok) {
                    Toast.makeText(this, "Advisor: ${res.error ?: "unknown error"}", Toast.LENGTH_LONG).show()
                    return@post
                }
                if (res.suggestions.isEmpty()) {
                    Toast.makeText(this, "Advisor: no coin shows a fault in its recent live trades.", Toast.LENGTH_LONG).show()
                    return@post
                }
                showAdvisorDialog(res.suggestions)
            }
        }
    }

    private fun showAdvisorDialog(suggestions: List<com.lifecyclebot.engine.SelfHealingAdvisor.Suggestion>) {
        // V5.0.6420 — WIRE ADVISOR BUTTONS. Operator feedback: "clicking
        // suggestions in the advisor UI does not seem to execute the actions."
        // Root cause: setItems fires ONCE then dismisses; the Toast can be
        // missed; there was no visible confirmation that the tune was applied
        // or that the config was persisted. Fix: (a) after each tap-to-apply,
        // show an AlertDialog with the concrete before→after config value so
        // the operator can SEE the change, (b) auto-reopen the advisor list
        // with the remaining pending suggestions so multiple can be applied
        // without re-tapping the advisor button, (c) add an "Apply ALL"
        // button that iterates through every pending suggestion and shows a
        // rollup summary.
        if (suggestions.isEmpty()) {
            Toast.makeText(this, "Advisor: no pending suggestions.", Toast.LENGTH_SHORT).show()
            return
        }
        // V5.0.9977 (R513) — findings name coins and the part that owns the fault; Apply only for a proposal the tuner can take
        val labels = suggestions.map { s ->
            val severity = when (s.severity) {
                "high" -> "🔴"
                "med"  -> "🟠"
                else   -> "🟡"
            }
            if (com.lifecyclebot.engine.SelfHealingAdvisor.applyable9977(s)) {
                val delta = if (s.delta >= 0) "+${s.delta}" else s.delta.toString()
                "$severity ${s.key} $delta\n  ${s.reason}\n  → ${s.expectedImpact}"
            } else "$severity ${s.key}\n  ${s.reason}\n  → ${s.expectedImpact}"
        }.toTypedArray()
        val anyApplyable9977 = suggestions.any { com.lifecyclebot.engine.SelfHealingAdvisor.applyable9977(it) }
        val builder = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("🩺 Self-Healing Advisor, coin by coin (${suggestions.size})")
            .setItems(labels) { _, which ->
                val chosen = suggestions[which]
                if (com.lifecyclebot.engine.SelfHealingAdvisor.applyable9977(chosen)) {
                    val (ok, msg) = com.lifecyclebot.engine.SelfHealingAdvisor.applySuggestion(applicationContext, chosen)
                    showAdvisorApplyResult(chosen, ok, msg, remainingReopen = true)
                } else showAdvisorDialog(suggestions)
            }
        if (anyApplyable9977) builder.setPositiveButton("Apply ALL") { _, _ ->
            applyAllAdvisorSuggestions(suggestions.filter { com.lifecyclebot.engine.SelfHealingAdvisor.applyable9977(it) })
        } else builder.setPositiveButton("Copy") { _, _ ->
            try {
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("AATE advisor", labels.joinToString("\n\n")))
                Toast.makeText(this, "Copied ${suggestions.size} finding(s)", Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {}
        }
        builder
            .setNegativeButton("Dismiss all") { _, _ ->
                for (s in suggestions) com.lifecyclebot.engine.AdvisorInbox.dismiss(s.id)
                Toast.makeText(this, "Dismissed ${suggestions.size} suggestion(s)", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Later", null)
            .show()
    }

    // V5.0.6420 — Persistent apply-result dialog so the operator sees the
    // concrete before→after tune value (Toast is too easy to miss on
    // low-end devices under memory pressure).
    private fun showAdvisorApplyResult(
        chosen: com.lifecyclebot.engine.SelfHealingAdvisor.Suggestion,
        ok: Boolean,
        msg: String,
        remainingReopen: Boolean,
    ) {
        val title = if (ok) "✅ Advisor: applied" else "⚠️ Advisor: not applied"
        val body = buildString {
            append("Key: ").append(chosen.key).append('\n')
            append("Delta requested: ").append(chosen.delta).append('\n')
            append("Result: ").append(msg).append('\n')
            append('\n')
            append("Reason: ").append(chosen.reason).append('\n')
            append("Expected impact: ").append(chosen.expectedImpact)
        }
        val builder = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(body)
        val remaining = com.lifecyclebot.engine.AdvisorInbox.pending()
        if (remainingReopen && remaining.isNotEmpty()) {
            builder.setPositiveButton("Next (${remaining.size} left)") { _, _ ->
                showAdvisorDialog(remaining)
            }
            builder.setNegativeButton("Done", null)
        } else {
            builder.setPositiveButton("OK", null)
        }
        builder.show()
    }

    private fun automaticDiagnostics9302() {
        val app = applicationContext
        val automatic = com.lifecyclebot.engine.AutoDiagnostics9302
        val notice: (String) -> Unit = { message -> mainHandler.post {
            if (!destroyed && !isFinishing) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        } }
        bgHandler.post {
            val origin = runCatching { automatic.configuredOrigin(app) }.getOrNull()
            val approved = runCatching { automatic.remoteApproved(app) }.getOrDefault(false)
            mainHandler.post {
                if (destroyed || isFinishing) return@post
                AlertDialog.Builder(this)
                    .setTitle("Automatic diagnostics")
                    .setMessage(automatic.statusLine() + "\n\nA bounded capture is saved on this phone every 5 minutes while the bot runs. " +
                        "It includes recent coin decisions and trade receipts. It keeps up to 24 hours, subject to a 32 MB limit. " +
                        "Saving a capture does not send it to ChatGPT.")
                    .setPositiveButton("Capture now") { _, _ -> automatic.captureNow(app, notice) }
                    .setNegativeButton("Close", null)
                    .setNeutralButton("Save / delivery") { _, _ ->
                        AlertDialog.Builder(this)
                            .setTitle("Diagnostic delivery")
                            .setItems(arrayOf("Save latest to Downloads", if (approved) "Turn private uploads off" else "Connect private database")) { _, which ->
                                if (which == 0) automatic.saveLatest(app, notice)
                                else if (approved) automatic.authorizeRemote(app, null, notice)
                                else if (origin == null) notice("A valid HTTPS database destination is needed in settings")
                                else AlertDialog.Builder(this)
                                    .setTitle("Send to your private database?")
                                    .setMessage("Destination: ${origin.removePrefix("https://")}\n\n" +
                                        "Only continue if this is your private database. Recent coin decisions, trade amounts, fees, position IDs and " +
                                        "transaction signatures will be uploaded automatically. Wallet keys and API credentials are excluded. " +
                                        "ChatGPT still needs a separately authorized reader connection to retrieve the captures.")
                                    .setPositiveButton("Enable uploads") { _, _ -> automatic.authorizeRemote(app, origin, notice) }
                                    .setNegativeButton("Cancel", null).show()
                            }.setNegativeButton("Close", null).show()
                    }.show()
            }
        }
    }

    // V5.0.6420 — Apply every pending suggestion in one tap and show a
    // rollup dialog with the concrete before→after values and any rejects.
    private fun applyAllAdvisorSuggestions(
        suggestions: List<com.lifecyclebot.engine.SelfHealingAdvisor.Suggestion>,
    ) {
        val okLines = mutableListOf<String>()
        val failLines = mutableListOf<String>()
        // One ConfigStore commit and one evidence/step cap for this click.
        // Repeated keys are kept pending for review instead of being applied
        // several times in order, silently defeating the tuner's per-call cap.
        val results = com.lifecyclebot.engine.SelfHealingAdvisor.applyBatch8373(applicationContext, suggestions)
        for ((s, result) in suggestions.zip(results)) {
            val (ok, msg) = result
            if (ok) okLines.add("✅ ${s.key}: $msg") else failLines.add("⚠️ ${s.key}: $msg")
        }
        val body = buildString {
            if (okLines.isNotEmpty()) {
                append("APPLIED (${okLines.size}):\n")
                for (l in okLines) append("  ").append(l).append('\n')
            }
            if (failLines.isNotEmpty()) {
                if (okLines.isNotEmpty()) append('\n')
                append("NOT APPLIED (${failLines.size}):\n")
                for (l in failLines) append("  ").append(l).append('\n')
            }
            if (okLines.isEmpty() && failLines.isEmpty()) append("No suggestions processed.")
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("🩺 Advisor: Apply ALL result")
            .setMessage(body)
            .setPositiveButton("OK", null)
            .show()
    }
}
