package com.lifecyclebot.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.lifecyclebot.R
import com.lifecyclebot.engine.ErrorLogger

/**
 * ErrorLogActivity — View in-app error logs
 * ═══════════════════════════════════════════════════════════════════════
 *
 * Shows all captured errors, warnings, and crashes from the app.
 * Allows filtering by severity level and exporting logs.
 */
class ErrorLogActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: LogAdapter
    // Only the newest pending selection matters. A single reader bounds database work.
    private val loads = Channel<Long>(Channel.CONFLATED)
    private val selection = DisplayRequests()

    private lateinit var statsText: TextView
    private lateinit var emptyText: TextView
    
    private var screenStarted = false
    private var currentFilter: ErrorLogger.Level = ErrorLogger.Level.DEBUG

    private companion object {
        const val LOG_DETAIL_PREVIEW_CHARS = 4_000
        const val LOG_ROW_MESSAGE_PREVIEW_CHARS = 140
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_error_log)
        
        setupViews()
        wireSeverityPills7031()
        lifecycleScope.launch {
            for (request in loads) {
                if (!selection.current(request)) continue
                val level = currentFilter
                val (logs, stats) = withContext(Dispatchers.IO) {
                    val rows = try {
                        ErrorLogger.init(applicationContext)
                        ErrorLogger.getRecentLogs(200, level).map { UiLog.from(it) }
                    } catch (t: Exception) {
                        android.util.Log.e("ErrorLogActivity", "loadLogs failed", t)
                        emptyList()
                    }
                    rows to try { ErrorLogger.getStats() } catch (_: Exception) { emptyMap<String, Any>() }
                }
                if (selection.current(request) && !isFinishing && !isDestroyed) showLogs(logs, stats)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        screenStarted = true
        loadLogs()
    }

    override fun onStop() {
        screenStarted = false
        selection.invalidate()
        super.onStop()
    }

    private fun setupViews() {
        // Back button
        findViewById<ImageButton>(R.id.backButton).setOnClickListener {
            finish()
        }
        
        // Title
        findViewById<TextView>(R.id.titleText).text = "Error Logs"
        
        // Stats
        statsText = findViewById(R.id.statsText)
        
        // Empty state
        emptyText = findViewById(R.id.emptyText)
        
        // RecyclerView
        recyclerView = findViewById(R.id.logsRecyclerView)
        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = LogAdapter(emptyList()) { log ->
            showLogDetail(log)
        }
        recyclerView.adapter = adapter
        
        // Export button
        findViewById<Button>(R.id.exportButton).setOnClickListener {
            exportLogs()
        }
        
        // Clear button
        findViewById<Button>(R.id.clearButton).setOnClickListener {
            confirmClear()
        }
        
        // FIX: refreshButton is a TextView in the XML layout, not an ImageButton.
        // Using View (base class) avoids a ClassCastException crash on launch.
        findViewById<View>(R.id.refreshButton).setOnClickListener {
            loadLogs()
            Toast.makeText(this, "Logs refreshed", Toast.LENGTH_SHORT).show()
        }

        // V5.9.666 — Pipeline Health launcher.
        findViewById<Button>(R.id.openPipelineHealthButton)?.setOnClickListener {
            startActivity(Intent(this, PipelineHealthActivity::class.java))
        }
    }

    private fun wireSeverityPills7031() {
        val pills = listOf(
            findViewById<TextView>(R.id.sevAll) to ErrorLogger.Level.DEBUG,
            findViewById<TextView>(R.id.sevInfo) to ErrorLogger.Level.INFO,
            findViewById<TextView>(R.id.sevWarn) to ErrorLogger.Level.WARN,
            findViewById<TextView>(R.id.sevErr) to ErrorLogger.Level.ERROR,
            findViewById<TextView>(R.id.sevCrash) to ErrorLogger.Level.CRASH,
        )
        val restColours = listOf(0xFF9DB8E4.toInt(), 0xFF9DB8E4.toInt(), 0xFFFDE68A.toInt(), 0xFFFCA5A5.toInt(), 0xFFFCA5A5.toInt())
        fun paint(selected: Int) {
            pills.forEachIndexed { i, (pill, _) ->
                if (pill == null) return@forEachIndexed
                if (i == selected) {
                    pill.setBackgroundResource(R.drawable.aate_tab_pill_on)
                    pill.setTextColor(0xFF67E8F9.toInt())
                } else {
                    pill.setBackgroundResource(R.drawable.aate_tab_pill_off)
                    pill.setTextColor(restColours[i])
                }
            }
        }
        pills.forEachIndexed { i, (pill, level) ->
            pill?.setOnClickListener {
                paint(i)
                currentFilter = level
                loadLogs()
            }
        }
        paint(0)
    }

    private fun loadLogs() {
        if (!screenStarted) return
        statsText.text = "Loading…"
        loads.trySend(selection.next())
    }

    private fun showLogs(logs: List<UiLog>, stats: Map<String, Any>) {
        adapter.updateLogs(logs)
        // V5.0.7031 — the render splits this one long line in two:
        // the header carries the run identity (runId · epoch in the
        // artboard; session id here, which is the same idea and is
        // what this app actually has), and the counts move into
        // their own chip row where they can be read at a glance
        // instead of parsed out of a pipe-delimited sentence.
        statsText.text = "session ${stats["sessionId"] ?: "—"}"
        findViewById<TextView>(R.id.chipTotal)?.text = "TOTAL ${stats["total"] ?: 0}"
        findViewById<TextView>(R.id.chipErrors)?.text = "ERR ${stats["errors"] ?: 0}"
        findViewById<TextView>(R.id.chipCrashes)?.text = "CRASH ${stats["crashes"] ?: 0}"
        findViewById<TextView>(R.id.chipShown)?.text = "SHOWN ${logs.size}"
        emptyText.visibility = if (logs.isEmpty()) View.VISIBLE else View.GONE
        recyclerView.visibility = if (logs.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showLogDetail(log: UiLog) {
        val fullMessage = log.fullText
        val preview = if (fullMessage.length > LOG_DETAIL_PREVIEW_CHARS) {
            try {
                com.lifecyclebot.engine.ForensicLogger.lifecycle(
                    "ERROR_LOG_PREVIEW_TRUNCATED",
                    "charsShown=$LOG_DETAIL_PREVIEW_CHARS totalChars=${fullMessage.length} component=${log.component} level=${log.level}",
                )
            } catch (_: Throwable) {}
            fullMessage.take(LOG_DETAIL_PREVIEW_CHARS) + "\n\n… truncated for UI preview (${fullMessage.length} chars). Use Copy for the full log."
        } else fullMessage
        
        AlertDialog.Builder(this)
            .setTitle("${log.levelIcon} ${log.component}")
            .setMessage(preview)
            .setPositiveButton("Copy full") { _, _ ->
                Thread {
                    Handler(Looper.getMainLooper()).post {
                        if (isFinishing || isDestroyed) return@post
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Log", fullMessage))
                        Toast.makeText(this, "Full log copied", Toast.LENGTH_SHORT).show()
                    }
                }.start()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun exportLogs() {
        Toast.makeText(this, "Preparing complete report…", Toast.LENGTH_SHORT).show()
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("UNIFIED_REPORT_EXPORT_CLICK_6078", "source=error_log") } catch (_: Throwable) {}
        com.lifecyclebot.engine.ReportingHub.buildTextAsync(
            com.lifecyclebot.engine.ReportingHub.Kind.UNIFIED_HEALTH, forceFresh = true,
        ) { report, error ->
            if (isFinishing || isDestroyed) return@buildTextAsync
            Thread({
                val fullText = report?.text ?: buildString {
                    appendLine("AATE report export DEGRADED: ${error?.message ?: "unknown"}")
                    append(try { com.lifecyclebot.engine.PipelineHealthCollector.dumpText() } catch (_: Throwable) { "No fallback report available." })
                }
                val exportText = try { com.lifecyclebot.engine.ReportingHub.clipboardSafeText(com.lifecyclebot.engine.ReportBudget8176.forCopy8176(fullText)) } catch (_: Throwable) { fullText.take(60_000) }
                val fullReportFile = try {
                    com.lifecyclebot.engine.execution.PipelineReportFileExporter6401
                        .writeReportSync(this, fullText, prefix = "aate_unified")
                } catch (_: Throwable) { null }
                Handler(Looper.getMainLooper()).post {
                    if (isFinishing || isDestroyed) return@post
                    // V5.0.8381 — the clip is written on Main: from this worker thread Android 12+ dropped it silently
                    // (the 6273 PipelineHealthActivity bug; this export screen still wrote it here, so "copy" did nothing).
                    val ok = try {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("AATE Unified Report", exportText))
                        true
                    } catch (_: Throwable) { false }
                    Toast.makeText(this, if (ok) com.lifecyclebot.engine.ReportBudget8176.fullShareNote8198(exportText.length, fullText.length) else "Clipboard failed; use Share", Toast.LENGTH_LONG).show()
                    try { com.lifecyclebot.engine.ForensicLogger.lifecycle("UNIFIED_REPORT_EXPORT_COPIED_6304", "chars=${exportText.length} full=${fullText.length} ok=$ok hub=${report != null} source=error_log fileBytes=${fullReportFile?.length() ?: -1L}") } catch (_: Throwable) {}
                    ReportCopyDialog8198.show(this, fullText, fullReportFile, exportText.length, fullText.length, "AATE Unified Operational Report")
                }
            }, "ErrorLog-ClipWriter-6304").start()
        }
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("Clear All Logs?")
            .setMessage("This will delete all stored error logs. This cannot be undone.")
            .setPositiveButton("Clear") { _, _ ->
                ErrorLogger.clearAll()
                loadLogs()
                Toast.makeText(this, "Logs cleared", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ── Adapter ───────────────────────────────────────────────────────

    private data class UiLog(
        val id: Long,
        val timeFormatted: String,
        val level: ErrorLogger.Level,
        val levelIcon: String,
        val component: String,
        val messagePreview: String,
        val fullText: String,
    ) {
        companion object {
            fun from(log: ErrorLogger.LogEntry): UiLog {
                val full = buildString {
                    appendLine("Time: ${log.timeFormatted}")
                    appendLine("Level: ${log.level}")
                    appendLine("Component: ${log.component}")
                    appendLine("Session: ${log.sessionId}")
                    appendLine()
                    appendLine("Message:")
                    appendLine(log.message)
                    if (!log.stackTrace.isNullOrBlank()) {
                        appendLine()
                        appendLine("Stack Trace:")
                        appendLine(log.stackTrace)
                    }
                }
                val preview = log.message.take(LOG_ROW_MESSAGE_PREVIEW_CHARS) + if (log.message.length > LOG_ROW_MESSAGE_PREVIEW_CHARS) "…" else ""
                return UiLog(log.id, log.timeFormatted, log.level, log.levelIcon, log.component, preview, full)
            }
        }
    }

    private class LogAdapter(
        private var logs: List<UiLog>,
        private val onClick: (UiLog) -> Unit
    ) : RecyclerView.Adapter<LogAdapter.ViewHolder>() {

        class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val timeText: TextView = view.findViewById(R.id.timeText)
            val levelText: TextView = view.findViewById(R.id.levelText)
            val componentText: TextView = view.findViewById(R.id.componentText)
            val messageText: TextView = view.findViewById(R.id.messageText)
            val container: View = view.findViewById(R.id.logContainer)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_error_log, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val log = logs[position]
            
            // V5.0.7031 — the render's stream row. Severity is a coloured DOT
            // and coloured TEXT, not a coloured row background: with 200 rows
            // of near-black tinted blocks the screen read as banding, and the
            // four tints (#1a2a1a / #2a2a1a / #2a1a1a / #3a0a0a) were close
            // enough to each other that the level was easier to read from the
            // icon glyph than from the colour that was supposed to encode it.
            //
            // The component name is folded into the message rather than given
            // its own column, because a fixed column for "BotService" spends a
            // third of a 390dp row on a string that is the same on most lines.
            holder.timeText.text = log.timeFormatted
            val hue7031 = when (log.level) {
                ErrorLogger.Level.DEBUG -> 0xFF5D6E91.toInt()
                ErrorLogger.Level.INFO -> AateUi.CYAN
                ErrorLogger.Level.WARN -> AateUi.AMBER
                ErrorLogger.Level.ERROR -> AateUi.RED
                ErrorLogger.Level.CRASH -> AateUi.PINK
            }
            val ink7031 = when (log.level) {
                ErrorLogger.Level.DEBUG -> 0xFF8394B4.toInt()
                ErrorLogger.Level.INFO -> 0xFFA9BBDA.toInt()
                ErrorLogger.Level.WARN -> 0xFFFDE68A.toInt()
                ErrorLogger.Level.ERROR -> 0xFFFCA5A5.toInt()
                ErrorLogger.Level.CRASH -> 0xFFF9A8D4.toInt()
            }
            holder.levelText.text = ""
            holder.levelText.background?.mutate()?.setTint(hue7031)
            holder.componentText.text = log.component
            holder.messageText.text =
                if (log.component.isNotBlank()) "${log.component} · ${log.messagePreview}"
                else log.messagePreview
            holder.messageText.setTextColor(ink7031)
            holder.container.setBackgroundColor(Color.TRANSPARENT)

            holder.itemView.setOnClickListener { onClick(log) }
        }

        override fun getItemCount() = logs.size

        fun updateLogs(newLogs: List<UiLog>) {
            val oldLogs = logs
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = oldLogs.size
                override fun getNewListSize() = newLogs.size
                override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                    oldLogs[oldItemPosition].id == newLogs[newItemPosition].id
                override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                    oldLogs[oldItemPosition] == newLogs[newItemPosition]
            })
            logs = newLogs
            diff.dispatchUpdatesTo(this)
        }
    }
}
