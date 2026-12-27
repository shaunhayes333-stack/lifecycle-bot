package com.lifecyclebot.engine.cortex

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.Reader
import java.io.StringReader
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** SharedPreferences retains strings in RAM: keep the companion sparse-prediction checkpoint compressed. */
internal object ForwardCheckpoint8401 {
    private const val PREFIX = "gzip8401:"
    // A prior 26 MB pending graph and older frozen forward rows reached the label clock on a
    // 512 MB phone. Unbounded readText() doubled its backing array during inflation and OOM'd.
    // The current single-episode checkpoint is much smaller; oversized legacy blobs must be
    // reported unavailable, never inflated while the live price/exit loop is running.
    private const val MAX_PACKED_CHARS = 1_500_000
    private const val MAX_UNPACKED_CHARS = 6_000_000
    // Pending observations are rows, not a Cortex object graph. 6,000 ordinary rows already exceed
    // the graph reader's 6M ceiling. These are explicit transport budgets, not an admission rule:
    // an oversized book fails before commit and its previous durable checkpoint stays available.
    internal const val MAX_PENDING_ROWS_9313 = 6_000
    internal const val MAX_PENDING_ROW_CHARS_9313 = 64 * 1024
    internal const val MAX_PENDING_CHARS_9313 = 32 * 1024 * 1024
    internal const val MAX_PENDING_PACKED_CHARS_9313 = 8 * 1024 * 1024
    fun pack(raw: String): String {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).bufferedWriter(Charsets.UTF_8).use { it.write(raw) }
        return PREFIX + Base64.getEncoder().encodeToString(output.toByteArray())
    }
    /** Compress bounded pending rows directly; keeping all admitted rows must not require a second multi-MiB joined string. */
    fun packRows8521(rows: Sequence<String>, separator: Char): String {
        return packPendingRows9313(separator) { emit -> rows.forEach(emit) }
    }

    /** Keep one row and bounded encoded output; never collect an inflated book or a second compressed byte array. */
    private fun packPendingRows9313(separator: Char, produce: ((String) -> Unit) -> Unit): String {
        val output = PendingAsciiOutput9313()
        output.write(PREFIX.toByteArray(Charsets.US_ASCII))
        val encoded = Base64.getEncoder().wrap(output)
        GZIPOutputStream(encoded).bufferedWriter(Charsets.UTF_8).use { writer ->
            var first = true
            var count = 0
            var characters = 0L
            produce { row ->
                require(separator !in row) { "FORWARD_PENDING_ROW_FORMAT_9313" }
                require(++count <= MAX_PENDING_ROWS_9313) { "FORWARD_PENDING_TOO_MANY_ROWS_9313" }
                require(row.length <= MAX_PENDING_ROW_CHARS_9313) { "FORWARD_PENDING_ROW_TOO_LARGE_9313" }
                characters += row.length.toLong() + if (first) 0L else 1L
                require(characters <= MAX_PENDING_CHARS_9313) { "FORWARD_PENDING_BOOK_TOO_LARGE_9313" }
                if (!first) writer.write(separator.code)
                writer.write(row)
                first = false
            }
        }
        return output.toString(Charsets.US_ASCII.name())
    }

    /** The cleanup owner needs three early fields, never copies or splits the trailing evidence. */
    fun pendingIdentity9325(row: String, separator: Char): String? {
        var start = 0
        var mintEnd = -1
        var laneStart = -1
        var laneEnd = -1
        for (field in 0 until 12) {
            val end = row.indexOf(separator, start)
            if (end < 0) return null
            if (field == 0) mintEnd = end
            if (field == 4) { laneStart = start; laneEnd = end }
            start = end + 1
        }
        val atEnd = row.indexOf(separator, start).let { if (it < 0) row.length else it }
        return buildString(mintEnd + laneEnd - laneStart + atEnd - start + 2) {
            append(row, 0, mintEnd).append('|')
            append(row, laneStart, laneEnd).append('|')
            append(row, start, atEnd)
        }
    }

    /**
     * Validate EOF/CRC and every transport bound with no owner callbacks, then visit the exact immutable
     * input again one row at a time. A bad late chunk cannot partially restore pending, lateFirst or Mind.
     * Legacy plain rows and gzip8401 rows keep their existing field/epoch schema.
     */
    fun validatedPendingRows9313(raw: String, separator: Char): ((String) -> Unit) -> Int {
        // Each visit reads the same immutable String. Validate its encoded form once, before
        // the full CRC and row validation pass. Each reader still verifies the gzip trailer.
        val packed = raw.startsWith(PREFIX)
        require(raw.length <= if (packed) MAX_PENDING_PACKED_CHARS_9313 else MAX_PENDING_CHARS_9313) {
            if (packed) "FORWARD_PENDING_PACKED_TOO_LARGE_9313" else "FORWARD_PENDING_BOOK_TOO_LARGE_9313"
        }
        if (packed) validatePendingBase649313(raw)
        scanPendingRows9313(raw, packed, separator, null)
        return { consume -> scanPendingRows9313(raw, packed, separator, consume) }
    }

    /** Same validated read for terminal cleanup. Null means the original bytes need no rewrite. */
    fun filterPendingRows9313(raw: String, separator: Char, keep: (String) -> Boolean): String? {
        val visit = validatedPendingRows9313(raw, separator)
        val retained = BooleanArray(MAX_PENDING_ROWS_9313)
        var index = 0
        var removed = false
        visit { row ->
            val keepRow = keep(row)
            retained[index++] = keepRow
            if (!keepRow) removed = true
        }
        if (!removed) return null
        index = 0
        var keptRows = 0
        var keptCharacters = 0L
        val packed = packPendingRows9313(separator) { emit ->
            visit { row ->
                if (retained[index++]) {
                    keptCharacters += row.length.toLong() + if (keptRows++ == 0) 0L else 1L
                    emit(row)
                }
            }
        }
        return if (keptCharacters == 0L) "" else packed
    }

    private fun scanPendingRows9313(raw: String, packed: Boolean, separator: Char, consume: ((String) -> Unit)?): Int {
        if (raw.isEmpty()) return 0
        val reader: Reader = if (packed) {
            val ascii = PendingAsciiInput9313(raw, PREFIX.length)
            PendingGzipInput9313(PendingCountedInput9313(Base64.getDecoder().wrap(ascii)), ascii)
                .bufferedReader(Charsets.UTF_8)
        } else StringReader(raw)
        return reader.use {
            val chunk = CharArray(8192)
            val row = if (consume != null) StringBuilder() else null
            var count = 0
            var characters = 0L
            var rowChars = 0
            fun finishRow() {
                require(++count <= MAX_PENDING_ROWS_9313) { "FORWARD_PENDING_TOO_MANY_ROWS_9313" }
                if (consume != null) consume(row.toString())
                row?.setLength(0)
                rowChars = 0
            }
            while (true) {
                val n = it.read(chunk)
                if (n < 0) break
                characters += n
                require(characters <= MAX_PENDING_CHARS_9313) { "FORWARD_PENDING_BOOK_TOO_LARGE_9313" }
                var start = 0
                while (start < n) {
                    var end = start
                    while (end < n && chunk[end] != separator) end++
                    val length = end - start
                    rowChars += length
                    require(rowChars <= MAX_PENDING_ROW_CHARS_9313) { "FORWARD_PENDING_ROW_TOO_LARGE_9313" }
                    row?.append(chunk, start, length)
                    if (end < n) finishRow()
                    start = end + 1
                }
            }
            if (characters > 0L) finishRow()
            count
        }
    }

    /** Decoder.wrap stops at padding; validate the complete text so trailing encoded data cannot be hidden. */
    private fun validatePendingBase649313(raw: String) {
        val length = raw.length - PREFIX.length
        var padding = 0
        for (i in PREFIX.length until raw.length) {
            val c = raw[i]
            if (c == '=') padding++
            else require(padding == 0 && (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '+' || c == '/')) {
                "FORWARD_PENDING_BASE64_INVALID_9313"
            }
        }
        require(padding <= 2 && if (padding > 0) length % 4 == 0 else length % 4 != 1) {
            "FORWARD_PENDING_BASE64_INVALID_9313"
        }
    }

    private class PendingCountedInput9313(private val input: InputStream) : InputStream() {
        var bytesRead = 0L
            private set
        override fun read(): Int = input.read().also { if (it >= 0) bytesRead++ }
        override fun read(target: ByteArray, offset: Int, length: Int): Int =
            input.read(target, offset, length).also { if (it > 0) bytesRead += it }
        override fun available(): Int = input.available()
        override fun close() = input.close()
    }

    /**
     * pack/packRows have always written one gzip member. GZIPInputStream alone silently accepts
     * trailing junk; account for its header, deflate bytes and trailer, including read-ahead bytes.
     */
    private class PendingGzipInput9313(private val counted: PendingCountedInput9313,
                                      private val ascii: PendingAsciiInput9313) : GZIPInputStream(counted) {
        private val headerBytes = counted.bytesRead
        private var checked = false
        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            val n = super.read(target, offset, length)
            if (n < 0 && !checked) {
                require(counted.bytesRead == headerBytes + inf.bytesRead + 8L && counted.read() == -1 && ascii.available() == 0) {
                    "FORWARD_PENDING_GZIP_TRAILING_DATA_9313"
                }
                checked = true
            }
            return n
        }
    }

    /** Base64 consumes the existing String; substring + decode(byte[]) would duplicate a large checkpoint. */
    private class PendingAsciiInput9313(private val value: String, private var at: Int) : InputStream() {
        override fun read(): Int {
            if (at == value.length) return -1
            return value[at++].code.also { require(it <= 127) { "FORWARD_PENDING_BASE64_NON_ASCII_9313" } }
        }
        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            require(offset >= 0 && length >= 0 && offset <= target.size - length)
            if (length == 0) return 0
            if (at == value.length) return -1
            val n = minOf(length, value.length - at)
            for (i in 0 until n) target[offset + i] = read().toByte()
            return n
        }
        override fun available(): Int = value.length - at
    }

    /** The encoded-byte cap is enforced before ByteArrayOutputStream can grow, including close-time padding. */
    private class PendingAsciiOutput9313 : ByteArrayOutputStream(8192) {
        override fun write(value: Int) {
            require(count < MAX_PENDING_PACKED_CHARS_9313) { "FORWARD_PENDING_PACKED_TOO_LARGE_9313" }
            super.write(value)
        }
        override fun write(value: ByteArray, offset: Int, length: Int) {
            require(length <= MAX_PENDING_PACKED_CHARS_9313 - count) { "FORWARD_PENDING_PACKED_TOO_LARGE_9313" }
            super.write(value, offset, length)
        }
    }
    fun unpack(raw: String): String {
        if (!raw.startsWith(PREFIX)) {
            require(raw.length <= MAX_UNPACKED_CHARS) { "FORWARD_CHECKPOINT_UNPACK_TOO_LARGE_8659" }
            return raw
        }
        require(raw.length <= MAX_PACKED_CHARS) { "FORWARD_CHECKPOINT_PACKED_TOO_LARGE_8659" }
        return GZIPInputStream(ByteArrayInputStream(Base64.getDecoder().decode(raw.substring(PREFIX.length))))
            .bufferedReader(Charsets.UTF_8).use { reader ->
                val out = StringBuilder()
                val chunk = CharArray(8192)
                while (true) {
                    val n = reader.read(chunk)
                    if (n < 0) break
                    require(n <= MAX_UNPACKED_CHARS - out.length) { "FORWARD_CHECKPOINT_UNPACK_TOO_LARGE_8659" }
                    out.append(chunk, 0, n)
                }
                out.toString()
            }
    }
}
