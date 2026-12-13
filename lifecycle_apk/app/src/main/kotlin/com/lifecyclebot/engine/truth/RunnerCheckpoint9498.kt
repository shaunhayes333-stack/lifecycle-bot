package com.lifecyclebot.engine.truth

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Single-process admission trace journal. Take the snapshot inside the write lock. A slow
 * writer must never replace a later export with an earlier image. A failed read or a
 * malformed row keeps the source untouched and the valid rows available in memory.
 */
internal class RunnerCheckpoint9498 {
    @Volatile private var loaded = false
    @Volatile private var readOnly = false
    @Volatile private var failures = 0L
    @Volatile private var writes = 0L

    fun status() = "checkpoint9498[loaded=$loaded readOnly=$readOnly failed=$failures writes=$writes]"

    fun <T:Any> restore(file: File, parse: (String) -> T?, accept: (List<T>) -> Unit) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                val rows = ArrayList<T>()
                if (!Files.notExists(file.toPath())) file.forEachLine { line ->
                    if (line.isNotBlank()) {
                        val row = parse(line)
                        if (row == null) {
                            readOnly = true
                            failures++
                        } else rows.add(row)
                    }
                }
                accept(rows)
                loaded = true
            } catch (e: Exception) {
                readOnly = true
                failures++
                loaded = true
                throw e
            }
        }
    }

    @Synchronized fun <T> write(file: File, snapshot: () -> List<T>, encode: (T) -> String): File? {
        if (!loaded || readOnly) return null
        val tmp = File(file.parentFile, file.name + ".next")
        try {
            val rows = snapshot()
            tmp.bufferedWriter().use { out ->
                for (row in rows) {
                    val line = encode(row)
                    require(line.isNotBlank() && '\n' !in line && '\r' !in line)
                    out.write(line)
                    out.newLine()
                }
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            writes++
            return file
        } catch (e: Exception) {
            failures++
            tmp.delete()
            throw e
        }
    }
}

/** One sleeping or writing worker. Do not enqueue IO per tick, even when storage stalls. */
internal class PeakFlush9498 {
    @Volatile var active = false
        private set
    private var dirty = false

    @Synchronized fun request(): Boolean {
        dirty = true
        if (active) return false
        active = true
        return true
    }

    @Synchronized fun starting() { dirty = false }

    @Synchronized fun again(): Boolean {
        active = dirty
        return active
    }
}
