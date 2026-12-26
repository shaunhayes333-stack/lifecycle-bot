package com.lifecyclebot.ui

import java.io.File
import java.io.OutputStream

/** The exporter can stream additional records after the dialog text. Save the same snapshot as Share. */
internal object ReportSave8381 {
    fun write(source: File?, text: String, output: OutputStream) {
        if (source != null && source.isFile && source.length() > 0L) {
            source.inputStream().use { input ->
                val size = input.channel.size()
                check(size > 0L && input.copyTo(output, 16 * 1024) == size && size == input.channel.size()) {
                    "Report changed during save"
                }
            }
            return
        }
        // Cache eviction is possible while the dialog is open. Do not silently reconstruct
        // an old snapshot from the latest trade history or imply that the appendix was saved.
        val writer = output.bufferedWriter(Charsets.UTF_8)
        writer.write(text)
        if ("growthAccounting9528 retainedClosedLots=" in text && "CASH_AUDIT_" !in text) {
            writer.write("\nCASH_AUDIT_UNAVAILABLE reason=REPORT_FILE_MISSING\n")
        }
        writer.flush()
    }

    fun saveFile(dir: File, name: String, source: File?, text: String): File {
        val target = File(dir, name)
        val tmp = File.createTempFile("report-", ".tmp", dir)
        try {
            tmp.outputStream().use { write(source, text, it) }
            check(tmp.renameTo(target)) { "Report publication failed" }
            return target
        } finally {
            tmp.delete()
        }
    }
}
