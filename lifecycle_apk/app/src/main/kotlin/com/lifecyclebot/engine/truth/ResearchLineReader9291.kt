package com.lifecyclebot.engine.truth

import java.io.File
import java.io.InputStream

/** Filter canonical dated records before UTF-8 decoding. Unknown prefixes pass to the existing reader. */
internal object ResearchLineReader9291 {
    private val prefix = "{\"t\":".toByteArray(Charsets.US_ASCII)

    private fun old(row: ByteArray, n: Int, since: Long): Boolean {
        if (since <= 0 || n <= prefix.size || row[5].toInt() !in 49..57) return false
        for (i in prefix.indices) if (row[i] != prefix[i]) return false
        var t = 0L
        var i = prefix.size
        while (i < n && i - prefix.size < 18 && row[i].toInt() in 48..57) {
            t = t * 10 + (row[i++].toInt() - 48)
        }
        return i < n && row[i].toInt() == 44 && t < since
    }

    fun rows(input: InputStream, since: Long, cooperate: () -> Unit = {}): Sequence<String> = sequence {
        val chunk = ByteArray(64 * 1024)
        var row = ByteArray(2048)
        var n = 0
        var skip = false
        var afterCr = false
        while (true) {
            val count = input.read(chunk)
            if (count < 0) break
            cooperate()
            for (i in 0 until count) {
                val b = chunk[i]
                if (b.toInt() == 10 || b.toInt() == 13) {
                    if (!(b.toInt() == 10 && afterCr) && !skip && !old(row, n, since)) yield(String(row,0,n,Charsets.UTF_8))
                    n = 0
                    skip = false
                    afterCr = b.toInt() == 13
                } else {
                    afterCr = false
                    if (!skip) {
                        if (n == row.size) row = row.copyOf(row.size * 2)
                        row[n++] = b
                        if (n == 32 && old(row, n, since)) skip = true
                    }
                }
            }
        }
        if (n > 0 && !skip && !old(row, n, since)) yield(String(row,0,n,Charsets.UTF_8))
    }

    fun forEach(file: File, since: Long, consume: (String) -> Unit) {
        file.inputStream().use { rows(it, since, com.lifecyclebot.engine.JobCost8813::cooperate9043).forEach(consume) }
    }
}
