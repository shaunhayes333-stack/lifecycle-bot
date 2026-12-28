package com.lifecyclebot.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import com.lifecyclebot.engine.execution.PipelineReportFileExporter6401
import java.io.File

/**
 * Share prompt for the COMPLETE report. The clipboard already holds the readable copy; this only offers the full
 * uncapped file. If the file is missing or its share intent fails, the full text is sent as plain EXTRA_TEXT so an
 * export can never end with nothing to share.
 */
object ReportCopyDialog8198 {
    /** 8213 — text that fits one binder transaction; a longer report says the full file is the complete copy. */
    internal fun binderSafeText8213(text: String, max: Int = 60_000): String =
        if (text.length <= max) text else text.take(max) + "\n\n… truncated to $max of ${text.length} chars for Android's share limit; use the attached/exported file for the full report."

    /**
     * V5.0.8381 — owner: "I need it to send or copy the full report when asked; if I click Share I can't send it to the
     * clipboard or the notepad." The clipboard held a budgeted summary and the share sheet's Copy / Notes took the 60k
     * EXTRA_TEXT, so the complete report could reach neither. Now the dialog offers all three complete routes:
     *  - Copy full: the WHOLE report onto the clipboard, in plain parts of [COPY_PART_CHARS_8381] when it is larger (each
     *    part is complete lines, numbered "part i/n"; paste one, tap Next). Parts keep every clip one binder transaction.
     *  - Save: the whole report as a .txt in Downloads/AATE (MediaStore; any notepad / file manager opens it).
     *  - Share: the file (plus the binder-safe text for text-only receivers), as before.
     */
    fun show(activity: Activity, fullText: String, fullFile: File?, copyChars: Int, fullChars: Int, subject: String = "AATE report") {
        if (activity.isFinishing || activity.isDestroyed) return
        val trimmed = copyChars < fullChars
        val parts = copyParts8381(fullText)
        AlertDialog.Builder(activity)
            .setTitle(if (trimmed) "Full report available" else "Report copied")
            .setMessage(
                if (trimmed) "Clipboard has the readable summary ($copyChars of $fullChars chars).\n\n" +
                    "Copy full: the complete report to the clipboard" + (if (parts.size > 1) " in ${parts.size} parts" else "") + ".\n" +
                    "Save: a .txt in Downloads/AATE for any notepad.\nShare: send the complete file."
                else "Copied $copyChars chars (complete). Save it to Downloads/AATE or share it?"
            )
            .setPositiveButton("Share") { _, _ -> share(activity, fullText, fullFile, subject) }
            .setNeutralButton(if (trimmed) "Copy full" else "Done") { _, _ -> if (trimmed) copyPart8381(activity, parts, 0, fullText, fullFile, subject) }
            .setNegativeButton("Save") { _, _ -> saveToDownloads8381(activity, fullText, fullFile, subject); offerHeapMap8866(activity) }
            .show()
    }

    /** Pure (V5.0.8866): what the memory-map offer says, with the heap as it stands. */
    internal fun heapMapOffer8866(usedMb: Long, maxMb: Long): String =
        "The report is being saved to Downloads/AATE.\n\n" +
            "A memory map shows what is filling the heap (now $usedMb of $maxMb MB). Taking it stops the bot for up to a minute " +
            "while the heap is written, then reads it in the background for a minute or two. Do it when no trade is in flight, " +
            "and leave the screen alone until it says done.\n\n" +
            "Only class names and sizes are kept. The raw dump never leaves the app and is deleted. The map is saved to " +
            "Downloads/AATE and printed in the next report.\n\n" +
            // V5.0.8892
            "CPU sample: ${com.lifecyclebot.engine.CpuSample8892.SECONDS_8892} s of the app's own method samples (method names and " +
            "times only), saved to Downloads/AATE. The bot keeps trading while it runs, a little slower."

    /**
     * V5.0.8866 — after Save, the owner may also take a memory map (HeapMap8866). Never taken without this tap: the dump
     * stops every thread of the app while it is written.
     */
    private fun offerHeapMap8866(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed || com.lifecyclebot.engine.HeapMap8866.isRunning8866()) return
        val rt = Runtime.getRuntime()
        val app = activity.applicationContext
        try {
            AlertDialog.Builder(activity)
                .setTitle("Memory map (optional)")
                .setMessage(heapMapOffer8866((rt.totalMemory() - rt.freeMemory()) shr 20, rt.maxMemory() shr 20))
                .setPositiveButton("Take memory map") { _, _ ->
                    Toast.makeText(app, "Taking the memory map. The app will stop responding for a moment.", Toast.LENGTH_LONG).show()
                    com.lifecyclebot.engine.HeapMap8866.start8866(app, "owner", save = { file, name -> saveDataset(app, file, name) }) { line ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            try { Toast.makeText(app, "Memory map: $line", Toast.LENGTH_LONG).show() } catch (_: Throwable) {}
                        }
                    }
                }
                .setNegativeButton("Not now", null)
                // V5.0.8892 — or ART's sampling profile: what the CPU (and so the allocation) is spent on, by method
                .setNeutralButton("CPU sample (${com.lifecyclebot.engine.CpuSample8892.SECONDS_8892}s)") { _, _ ->
                    Toast.makeText(app, "Sampling the app's CPU for ${com.lifecyclebot.engine.CpuSample8892.SECONDS_8892} s. Trading continues.", Toast.LENGTH_LONG).show()
                    com.lifecyclebot.engine.CpuSample8892.start8892(app, save = { file, name -> saveDataset(app, file, name) }) { line ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            try { Toast.makeText(app, "CPU sample: $line", Toast.LENGTH_LONG).show() } catch (_: Throwable) {}
                        }
                    }
                }
                .show()
        } catch (_: Throwable) {}
    }

    /** One clipboard part (chars). Each is far under the binder limit (UTF-16: ~200 KB) and pastes into chat / notes apps. */
    internal const val COPY_PART_CHARS_8381 = 95_000

    /** Pure (V5.0.8381): [text] in parts of at most [max] chars, split at line ends, each headed "part i/n". One part = the text. */
    internal fun copyParts8381(text: String, max: Int = COPY_PART_CHARS_8381): List<String> {
        if (text.length <= max) return listOf(text)
        val body = max - 64
        val chunks = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            var end = minOf(text.length, i + body)
            if (end < text.length) { val nl = text.lastIndexOf('\n', end - 1); if (nl > i) end = nl + 1 }
            chunks.add(text.substring(i, end)); i = end
        }
        return chunks.mapIndexed { k, c -> "[AATE report part ${k + 1}/${chunks.size}]\n" + c }
    }

    private fun copyPart8381(activity: Activity, parts: List<String>, index: Int, fullText: String, fullFile: File?, subject: String) {
        if (activity.isFinishing || activity.isDestroyed || index !in parts.indices) return
        val ok = try {
            (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("AATE report ${index + 1}/${parts.size}", parts[index])); true
        } catch (_: Throwable) { false }
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (ok) "REPORT_FULL_COPY_PART_OK_8381" else "REPORT_FULL_COPY_PART_FAIL_8381") } catch (_: Throwable) {}
        if (!ok) { Toast.makeText(activity, "Clipboard refused part ${index + 1}; use Save or Share", Toast.LENGTH_LONG).show(); return }
        if (parts.size == 1) { Toast.makeText(activity, "Complete report copied (${parts[0].length} chars)", Toast.LENGTH_LONG).show(); return }
        val last = index == parts.size - 1
        AlertDialog.Builder(activity)
            .setTitle("Part ${index + 1} of ${parts.size} copied")
            .setMessage(if (last) "All ${parts.size} parts copied. Paste this last one." else "Paste part ${index + 1} now, then tap Next for part ${index + 2}.")
            .setPositiveButton(if (last) "Done" else "Next") { _, _ -> if (!last) copyPart8381(activity, parts, index + 1, fullText, fullFile, subject) }
            .setNeutralButton("Save") { _, _ -> saveToDownloads8381(activity, fullText, fullFile, subject) }
            .setCancelable(false)
            .show()
    }

    /** V5.0.8381 — the complete report as a .txt in Downloads/AATE (background IO; a toast says where, or why not). */
    private fun saveToDownloads8381(activity: Activity, fullText: String, fullFile: File?, subject: String) {
        val app = activity.applicationContext
        val name = (fullFile?.name ?: "aate_report_${System.currentTimeMillis()}.txt").let { if (it.endsWith(".txt")) it else "$it.txt" }
        // V5.0.9622 (R186) — one save at a time, at background priority. 18 Dec 18:29 report (5.0.9621, up 48 min): the save
        // thread held 1,052 s of CPU, 51.6 s of every minute for the 16 min before it (CoinGrades9286.export 20.9 % of every
        // running stack; SQLite calls 39.9 % of all running stacks), while the bot traded at the same priority; nothing stopped a second
        // Save starting another full export beside it.
        if (!saving9622.compareAndSet(false, true)) {
            Toast.makeText(app, "A save is still running; its files land in Downloads/AATE when it finishes", Toast.LENGTH_LONG).show()
            savesRefused9622.incrementAndGet()
            return
        }
        Thread({
          try {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) } catch (_: Throwable) {}
            val where = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AATE")
                    }
                    val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("no Downloads entry")
                    try {
                        app.contentResolver.openOutputStream(uri)?.use { ReportSave8381.write(fullFile, fullText, it) }
                            ?: error("no stream")
                        val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                        check(app.contentResolver.update(uri, ready, null, null) == 1)
                    } catch (failure: Throwable) {
                        try { app.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
                        throw failure
                    }
                    "Downloads/AATE/$name"
                } else {
                    val dir = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "AATE").apply { mkdirs() }
                    ReportSave8381.saveFile(dir, name, fullFile, fullText).absolutePath
                }
            } catch (t: Throwable) { "FAILED: ${t.javaClass.simpleName}" }
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(if (where.startsWith("FAILED")) "REPORT_SAVE_DOWNLOADS_FAIL_8381" else "REPORT_SAVE_DOWNLOADS_OK_8381") } catch (_: Throwable) {}
            // V5.0.8537 — the edge model's labelled dataset rides along, for the offline replay (ci/edge_replay_8537.py).
            val dataset8537 = if (where.startsWith("FAILED")) null else saveEdgeDataset8537(app)
            // V5.0.8877 — every decision's 60-minute read (plan W8), beside the edge dataset
            val research8877 = if (where.startsWith("FAILED")) null else com.lifecyclebot.engine.truth.ResearchRows8877.file8877()?.takeIf { it.exists() }?.let {
                saveDataset(app, it, "aate_edge_research_8877_${System.currentTimeMillis()}.jsonl")
            }
            // V5.0.9596 — the same research rows with only the fields an hours replay reads, compressed: small enough to upload
            val hours9597 = if (where.startsWith("FAILED")) null else try {
                com.lifecyclebot.engine.truth.ResearchRows8877.file8877()?.takeIf { it.exists() }?.let { src ->
                    com.lifecyclebot.engine.truth.HoursSlim9597.export9597(src, app.cacheDir)?.let { f ->
                        withRunnerRecords9719(app, f)
                        try { saveGzip8985(app, f, "aate_hours_9597_${System.currentTimeMillis()}.jsonl") } finally { f.delete() }
                    }
                }
            } catch (_: Throwable) { null }
            // V5.0.9266 — each decision's full real hour (TruePathLabel9264.export9266), joined to the edge dataset by mint and t
            // V5.0.9817 (R275) — only the grade rows written or changed since the last Save that landed; the file name carries
            // the store's numbers it covers, so the saved files chain into the whole table. A failed Save moves no mark.
            val coins9286 = if (where.startsWith("FAILED")) null else try {
                com.lifecyclebot.engine.truth.CoinGrades9286.export(app).let { x ->
                    try {
                        saveGzip8985(app, x.file, "aate_coin_grades_${x.fromSeq + 1}-${x.toSeq}_${System.currentTimeMillis()}.jsonl")
                            ?.also { com.lifecyclebot.engine.truth.CoinGrades9286.exported9817(x) }
                    } finally { x.file.delete() }
                } ?: "coin grades export failed"
            } catch (_: Exception) { "coin grades export failed" }
            val truePath9266 = if (where.startsWith("FAILED")) null else try {
                com.lifecyclebot.engine.truth.TruePathLabel9264.export9266(app.cacheDir)?.let { file ->
                    try { saveDataset(app, file, "aate_true_path_9266_${System.currentTimeMillis()}.jsonl") } finally { file.delete() }
                }
            } catch (_: Throwable) { null }
            // V5.0.9805 (R266) — every live buy's own prints, for the protected winners replay
            val buyTapes9805 = if (where.startsWith("FAILED")) null else try {
                com.lifecyclebot.engine.truth.BuyTape9805.export9805(app.cacheDir)?.let { f ->
                    try { saveGzip8985(app, f, "aate_buy_tapes_9805_${System.currentTimeMillis()}.jsonl") } finally { f.delete() }
                }
            } catch (_: Throwable) { null }
            // V5.0.8887 — the hourly authority table (plan W2), beside the rows it grades
            val table8887 = if (where.startsWith("FAILED")) null else com.lifecyclebot.engine.truth.AuthorityTable8887.file8887()?.takeIf { it.exists() }?.let {
                saveDataset(app, it, "aate_authority_8887_${System.currentTimeMillis()}.json")
            }
            val hour = if (where.startsWith("FAILED")) "" else try {
                // V5.0.8906 — exported in the lab process (its own heap); this process's export only if the lab did not answer
                com.lifecyclebot.engine.LabProcess8906.launchHourExport8906(app)?.let { file ->
                    try { saveDataset(app, file, "aate_launch_hour_${System.currentTimeMillis()}.jsonl") ?: "hour export failed" }
                    finally { file.delete() }
                } ?: "no launch observations yet"
            } catch (_: Exception) { "hour export failed" }
            // V5.0.8852: a SMALL, selected READY-only six-hour learning cohort;
            // keep it separate from the market-wide first-hour birth export.
            val runnerStudy = if (where.startsWith("FAILED")) "" else try {
                com.lifecyclebot.engine.truth.RunnerStudy8852.export(app.cacheDir, System.currentTimeMillis())?.let { file ->
                    try { saveDataset(app, file, "aate_runner_study_8852_${System.currentTimeMillis()}.jsonl") ?: "runner-study export failed" }
                    finally { file.delete() }
                } ?: "no runner-study observations yet"
            } catch (_: Exception) { "runner-study export failed" }
            // V5.0.9521 (R146) — every kept runner chart (price, volume, buys / sells per coin), one small file that can be uploaded
            val charts9521 = if (where.startsWith("FAILED")) "" else try {
                com.lifecyclebot.engine.truth.RunnerChartStore9521.export9521(app.cacheDir, System.currentTimeMillis())?.let { file ->
                    try { saveDataset(app, file, "aate_runner_charts_${System.currentTimeMillis()}.jsonl") ?: "runner charts export failed" }
                    finally { file.delete() }
                } ?: "no runner charts yet"
            } catch (_: Exception) { "runner charts export failed" }
            activity.runOnUiThread {
                Toast.makeText(app, if (where.startsWith("FAILED")) "Save failed ($where); use Share" else "Saved report to $where" + (dataset8537?.let { " + $it" } ?: "") + (research8877?.let { " + $it" } ?: "") + (hours9597?.let { " + $it" } ?: "") + (coins9286?.let { " + $it" } ?: "") + (truePath9266?.let { " + $it" } ?: "") + (buyTapes9805?.let { " + $it" } ?: "") + (table8887?.let { " + $it" } ?: "") + " · $hour · $runnerStudy · $charts9521", Toast.LENGTH_LONG).show()
            }
          } finally { saving9622.set(false) }
        }, "AATE-ReportSave-8381").start()
    }

    /** V5.0.9719 — each 4x coin's decision trace and the kept price paths ride in the hours file. One that fails is left out; the hours rows stay. */
    private fun withRunnerRecords9719(app: android.content.Context, hours: File) {
        val slim = com.lifecyclebot.engine.truth.HoursSlim9597
        try { slim.append9719(hours, slim.RUNNER_TRACE_9719, com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144.export8144()) }
        catch (_: Exception) { try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HOURS_RUNNER_TRACE_FAILED_9719") } catch (_: Throwable) {} }
        try {
            com.lifecyclebot.engine.truth.RunnerChartStore9521.export9521(app.cacheDir, System.currentTimeMillis())?.let { c ->
                try { slim.append9719(hours, slim.RUNNER_CHART_9719, c) } finally { c.delete() }
            }
        } catch (_: Exception) { try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("HOURS_RUNNER_CHART_FAILED_9719") } catch (_: Throwable) {} }
    }

    /** V5.0.9622 (R186): true while a complete-report save runs; a second Save waits for it. */
    private val saving9622 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val savesRefused9622 = java.util.concurrent.atomic.AtomicLong()

    /** V5.0.9622 (R186): the report line, so the next report shows the save never ran twice at once. */
    fun saveLine9622(): String = "reportSave9622[running=${saving9622.get()} secondSavesRefused=${savesRefused9622.get()} priority=BACKGROUND]"

    /** V5.0.8537 — copy EdgeModel8537's dataset to Downloads/AATE; the saved name, or null when there is none / it failed. */
    private fun saveEdgeDataset8537(app: android.content.Context): String? {
        val src = com.lifecyclebot.engine.truth.EdgeModel8537.datasetFile() ?: return null
        val name = "aate_edge_dataset_8537_${System.currentTimeMillis()}.jsonl"
        return saveDataset(app, src, name)
    }

    internal fun saveDataset(app: android.content.Context, src: File, name: String): String? {
      return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AATE")
            }
            val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            app.contentResolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } } ?: return null
        } else {
            val dir = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "AATE").apply { mkdirs() }
            src.copyTo(File(dir, name), overwrite = true)
        }
        // V5.0.8985 — a dataset too big to upload is saved beside itself compressed, too
        if (src.length() > GZIP_OVER_BYTES_8985) saveGzip8985(app, src, name)?.let { "$name + $it" } ?: name else name
      } catch (_: Throwable) { try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("EDGE_DATASET_SAVE_FAIL_8537") } catch (_: Throwable) {}; null }
    }

    /**
     * V5.0.8985 §A_DATASET_THAT_CAN_BE_SENT — owner, 24 Nov 21:44: "the launch hour doc is over 200mb. some of the other reports
     * are 75mb etc but hard to upload". The 27.8 MB research rows uploaded; the 75 MB and 200 MB files did not. Line JSON
     * compresses roughly ten to one, so every dataset over [GZIP_OVER_BYTES_8985] is also written as "<name>.gz" (gzip, the
     * same lines) next to the plain file in Downloads/AATE. The plain file is unchanged; the .gz is the one to upload.
     */
    internal const val GZIP_OVER_BYTES_8985 = 24L * 1024L * 1024L

    /** Pure (V5.0.8985): [src] gzip-compressed into [out]; the bytes read. */
    internal fun gzipTo8985(src: File, out: java.io.OutputStream): Long =
        object : java.util.zip.GZIPOutputStream(out, 64 * 1024) {
            init { def.setLevel(java.util.zip.Deflater.BEST_SPEED) }
        }.use { gz -> src.inputStream().use { it.copyTo(gz, 64 * 1024) } }

    private fun saveGzip8985(app: android.content.Context, src: File, name: String): String? {
        val gzName = "$name.gz"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, gzName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/gzip")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AATE")
                }
                val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                app.contentResolver.openOutputStream(uri)?.let { gzipTo8985(src, it) } ?: return null
            } else {
                val dir = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "AATE").apply { mkdirs() }
                gzipTo8985(src, File(dir, gzName).outputStream())
            }
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DATASET_GZIP_SAVED_8985") } catch (_: Throwable) {}
            gzName
        } catch (_: Throwable) { try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DATASET_GZIP_FAIL_8985") } catch (_: Throwable) {}; null }
    }

    fun share(activity: Activity, fullText: String, fullFile: File?, subject: String) {
        val fileIntent = if (fullFile != null) try { PipelineReportFileExporter6401.shareIntent(activity, fullFile, subject = subject) } catch (_: Throwable) { null } else null
        val textIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, binderSafeText8213(fullText))
        }
        try {
            val chooser = Intent.createChooser(fileIntent ?: textIntent, "Share AATE report")
            if (fileIntent != null) chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(chooser)
        } catch (_: Throwable) {
            try { activity.startActivity(Intent.createChooser(textIntent, "Share AATE report")) }
            catch (_: Throwable) { Toast.makeText(activity, "Share unavailable on this device", Toast.LENGTH_LONG).show() }
        }
    }
}
