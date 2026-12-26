package com.lifecyclebot.engine.truth

import java.io.File
import java.io.RandomAccessFile

/** Append-only execution diagnostics. Never overwrite the original while building a rotated tail.
 * The file is private to the main process. JSON strings escape embedded newlines. */
internal object TraceFile9087 {
    private const val ROTATE_BYTES = 2_000_000L
    private const val BLOCK = 16 * 1024
    private const val LF = 10

    @Synchronized
    fun append(file: File, row: String, keep: Int) {
        require(keep > 0 && '\n' !in row && '\r' !in row)
        if (file.length() == 0L) {
            file.appendText(row + "\n")
            return
        }
        RandomAccessFile(file, "r").use { input ->
            val length = input.length()
            input.seek(length - 1)
            val terminated = input.read() == LF
            // A torn last row must never swallow the next confirmation.
            val next = (if (terminated) "" else "\n") + row + "\n"
            if (length > ROTATE_BYTES) {
                val buffer = ByteArray(BLOCK)
                val start = tailStart(input, length, buffer, keep)
                if (start > 0) {
                    val tmp = File.createTempFile("trace9087-", ".tmp", file.absoluteFile.parentFile)
                    try {
                        input.seek(start)
                        tmp.outputStream().use { output ->
                            input.copyToBuffer(output, buffer)
                            output.write(next.toByteArray(Charsets.UTF_8))
                        }
                        check(tmp.renameTo(file)) { "Execution trace rotation failed" }
                    } finally {
                        tmp.delete()
                    }
                    return
                }
            }
            file.appendText(next)
        }
    }

    private fun RandomAccessFile.copyToBuffer(output: java.io.OutputStream, buffer: ByteArray) {
        while (true) {
            val n = read(buffer)
            if (n < 0) return
            output.write(buffer, 0, n)
        }
    }

    private fun tailStart(input: RandomAccessFile, length: Long, buffer: ByteArray, keep: Int): Long {
        var end = length
        var left = keep
        while (end > 0L) {
            val n = minOf(end, buffer.size.toLong()).toInt()
            end -= n
            input.seek(end)
            input.readFully(buffer, 0, n)
            for (i in n - 1 downTo 0) {
                if (buffer[i].toInt() == LF && end + i < length - 1 && --left == 0) return end + i + 1
            }
        }
        return 0L
    }
}
