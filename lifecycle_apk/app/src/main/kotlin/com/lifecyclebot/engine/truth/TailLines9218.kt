package com.lifecyclebot.engine.truth

import java.io.File

/**
 * V5.0.9218 §THE_SKIPPED_LINES_STAY_BYTES — a reader that wants the newest N lines of the labelled dataset counted the
 * file's lines on its bytes (EdgeModel8537.countLines8863) and then read every line as a String only to drop the first
 * `total - N` of them: on the owner's phone, 3 Dec 12:50 (5.0.9216), 76,249 lines for the tree fit's newest 25,000 — two
 * thirds of a ~170 MB file built as Strings and thrown away, inside the job the meter read at 7,911 MB allocated in
 * 32.6 s (DATA_MAP §324). The skipped lines are now passed over as bytes: [offsetAfterLines9218] finds where line
 * `skip` starts, and [tail9218] opens the file there.
 */
object TailLines9218 {
    /**
     * Pure: the byte offset just after the first [lines] line feeds of [file] (0 for none asked; the file's length when
     * it holds fewer, so nothing is left to read).
     */
    internal fun offsetAfterLines9218(file: File, lines: Int): Long {
        if (lines <= 0 || !file.isFile) return 0L
        var left = lines
        var pos = 0L
        val lf = 10.toByte()
        val buf = ByteArray(1 shl 16)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) return pos
                for (i in 0 until n) if (buf[i] == lf && --left == 0) return pos + i + 1
                pos += n
            }
        }
        return pos
    }

    /** [block] over the lines of [file] after its first [skip] lines; the skipped lines are never built. */
    internal fun <T> tail9218(file: File, skip: Int, block: (Sequence<String>) -> T): T {
        val from = offsetAfterLines9218(file, skip)
        return java.io.FileInputStream(file).use { input ->
            if (from > 0L) input.channel.position(from)
            input.bufferedReader().useLines(block)
        }
    }
}
