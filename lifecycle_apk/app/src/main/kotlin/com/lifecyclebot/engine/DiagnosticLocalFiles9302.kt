package com.lifecyclebot.engine

import java.io.File
import java.nio.file.Files

/** Maintenance is called only on the one diagnostic worker, with no capture stream open. */
internal object DiagnosticLocalFiles9302 {
    private val pendingName = Regex("aate_auto_diagnostics_[0-9]+\\.jsonl\\.gz\\.tmp")

    /**
     * A killed process never reaches the capture's finally block. Remove only its incomplete diagnostic
     * files before making a new one; completed captures and unrelated app files are left untouched.
     * Stream directory entries instead of allocating a list of every orphan. If an abnormal backlog
     * exceeds one maintenance batch, stop the new capture and continue cleanup on the next worker run.
     */
    fun removeIncomplete(directory: File, maxFiles: Int = 512): Int {
        require(maxFiles > 0)
        if (!directory.isDirectory) return 0
        var removed = 0
        Files.newDirectoryStream(directory.toPath(), "aate_auto_diagnostics_*.jsonl.gz.tmp").use { paths ->
            for (path in paths) {
                val file = path.toFile()
                if (!pendingName.matches(file.name) || !file.isFile) continue
                check(removed < maxFiles) { "Diagnostic cleanup backlog; retry maintenance before another capture" }
                check(file.delete() || !file.exists()) { "Cannot remove incomplete diagnostic capture" }
                removed++
            }
        }
        return removed
    }
}
