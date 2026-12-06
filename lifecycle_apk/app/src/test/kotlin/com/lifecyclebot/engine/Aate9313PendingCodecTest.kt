package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.ForwardCheckpoint8401
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Random
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test

class Aate9313PendingCodecTest {
    private val codec = ForwardCheckpoint8401
    private val sep = '\u001e'

    /** Deliberately creates old/oversized/corrupt transport fixtures without the new writer's guards. */
    private fun legacyPack(rows: Sequence<String>): String {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).bufferedWriter(Charsets.UTF_8).use { w ->
            var first = true
            rows.forEach { row -> if (!first) w.write(sep.code); w.write(row); first = false }
        }
        return "gzip8401:" + Base64.getEncoder().encodeToString(bytes.toByteArray())
    }

    private fun refusedWithoutCallbacks(raw: String, code: String) {
        var calls = 0
        val error = assertThrows(IllegalArgumentException::class.java) {
            codec.validatedPendingRows9313(raw, sep).invoke { calls++ }
        }
        assertEquals(code, error.message)
        assertEquals("transport must be validated before any owner is touched", 0, calls)
    }

    @Test fun sixThousandRowsLargerThanTheGraphBudgetRoundTripWithoutBroadeningGraphInflation() {
        val row = "a".repeat(1_799)
        val packed = codec.packRows8521((0 until 6_000).asSequence().map { "$it:$row" }, sep)
        assertThrows(IllegalArgumentException::class.java) { codec.unpack(packed) }
        var count = 0
        assertEquals(6_000, codec.validatedPendingRows9313(packed, sep).invoke { assertEquals("$count:$row", it); count++ })
        assertEquals(6_000, count)
    }

    @Test fun oldPlainAndGzipFieldsRetainTheirBytesAndUnicode() {
        val rows = listOf("mint\u001flane\u001f-0.0", "😀漢字\u001fNaN\u001fInfinity", "\"json\"\\text\n")
        val raw = rows.joinToString(sep.toString())
        val packed = codec.packRows8521(rows.asSequence(), sep)
        assertEquals("the row schema and gzip8401 wire format do not change", legacyPack(rows.asSequence()), packed)
        for (value in listOf(raw, packed)) {
            val read = ArrayList<String>()
            assertEquals(rows.size, codec.validatedPendingRows9313(value, sep).invoke { read.add(it) })
            assertEquals(rows, read)
        }
    }

    @Test fun corruptFinalCrcCannotRestoreEarlierRowsOrStartTerminalCleanup() {
        val packed = codec.packRows8521((0 until 100).asSequence().map { "row$it" }, sep)
        val bytes = Base64.getDecoder().decode(packed.removePrefix("gzip8401:"))
        bytes[bytes.size - 8] = (bytes[bytes.size - 8].toInt() xor 1).toByte()
        val corrupt = "gzip8401:" + Base64.getEncoder().encodeToString(bytes)
        var calls = 0
        assertThrows(Exception::class.java) { codec.validatedPendingRows9313(corrupt, sep).invoke { calls++ } }
        assertEquals(0, calls)
        assertThrows(Exception::class.java) { codec.filterPendingRows9313(corrupt, sep) { calls++; true } }
        assertEquals(0, calls)
    }

    @Test fun paddingAndDecodedTrailingJunkAreRejectedBeforeAnyOwnerCallback() {
        val packed = codec.packRows8521(sequenceOf("row"), sep)
        for (raw in listOf(packed + "junk", packed + "=", packed.dropLast(1) + "漢")) {
            var calls = 0
            assertThrows(Exception::class.java) { codec.validatedPendingRows9313(raw, sep).invoke { calls++ } }
            assertEquals(0, calls)
        }
        // Cover gzip-trailer/read-buffer boundaries as well as garbage already read into its inflater buffer.
        for (size in listOf(0, 1, 100, 496, 499, 500, 501, 502, 503, 504, 505, 1_000)) {
            val raw = CharArray(size) { (33 + Random(9313L + it).nextInt(90)).toChar() }.concatToString()
            val good = legacyPack(sequenceOf(raw))
            val bytes = Base64.getDecoder().decode(good.removePrefix("gzip8401:"))
            for (extra in listOf(byteArrayOf(65), byteArrayOf(65, 66), ByteArray(600) { 65 })) {
                refusedWithoutCallbacks("gzip8401:" + Base64.getEncoder().encodeToString(bytes + extra),
                    "FORWARD_PENDING_GZIP_TRAILING_DATA_9313")
            }
            // Missing Base64 padding was accepted by the old decoder and remains readable.
            val unpadded = good.trimEnd('=')
            val values = ArrayList<String>()
            codec.validatedPendingRows9313(unpadded, sep).invoke { values.add(it) }
            assertEquals(if (raw.isEmpty()) emptyList<String>() else listOf(raw), values)
        }
    }

    @Test fun rowAndRowCountBoundsAreSymmetricOnBothSidesOfTheBoundary() {
        val limit = ForwardCheckpoint8401.MAX_PENDING_ROW_CHARS_9313
        val exact = "z".repeat(limit)
        val packed = codec.packRows8521(sequenceOf(exact), sep)
        assertEquals(1, codec.validatedPendingRows9313(packed, sep).invoke { assertEquals(exact, it) })
        assertEquals("FORWARD_PENDING_ROW_TOO_LARGE_9313", assertThrows(IllegalArgumentException::class.java) {
            codec.packRows8521(sequenceOf(exact + "z"), sep)
        }.message)
        refusedWithoutCallbacks(legacyPack(sequenceOf(exact + "z")), "FORWARD_PENDING_ROW_TOO_LARGE_9313")
        assertEquals("FORWARD_PENDING_TOO_MANY_ROWS_9313", assertThrows(IllegalArgumentException::class.java) {
            codec.packRows8521((0..6_000).asSequence().map { "x" }, sep)
        }.message)
        refusedWithoutCallbacks(legacyPack((0..6_000).asSequence().map { "x" }), "FORWARD_PENDING_TOO_MANY_ROWS_9313")
    }

    @Test fun aggregateBoundaryCountsSeparatorsAndDoesNotDependOnCompressionRatio() {
        val limit = ForwardCheckpoint8401.MAX_PENDING_ROW_CHARS_9313
        val normal = "x".repeat(limit - 1)
        fun exact() = (0 until 512).asSequence().map { if (it == 511) normal + "x" else normal }
        val packed = codec.packRows8521(exact(), sep)
        var chars = 0L; var rows = 0
        codec.validatedPendingRows9313(packed, sep).invoke { chars += it.length + if (rows++ == 0) 0 else 1 }
        assertEquals(ForwardCheckpoint8401.MAX_PENDING_CHARS_9313.toLong(), chars)
        fun oversized() = (0 until 512).asSequence().map { if (it >= 510) normal + "x" else normal }
        assertEquals("FORWARD_PENDING_BOOK_TOO_LARGE_9313", assertThrows(IllegalArgumentException::class.java) {
            codec.packRows8521(oversized(), sep)
        }.message)
        refusedWithoutCallbacks(legacyPack(oversized()), "FORWARD_PENDING_BOOK_TOO_LARGE_9313")
    }

    @Test fun packedBudgetStopsTheProducerBeforeGrowingAnUnboundedEncodedBuffer() {
        val random = Random(9313L)
        val rows = List(180) { CharArray(60_000) { (33 + random.nextInt(94)).toChar() }.concatToString() }
        var produced = 0
        val error = assertThrows(IllegalArgumentException::class.java) {
            codec.packRows8521(rows.asSequence().onEach { produced++ }, sep)
        }
        assertEquals("FORWARD_PENDING_PACKED_TOO_LARGE_9313", error.message)
        assertTrue("the cap is enforced while output is being produced", produced < rows.size)
        val old = legacyPack(rows.asSequence())
        assertTrue(old.length > ForwardCheckpoint8401.MAX_PENDING_PACKED_CHARS_9313)
        refusedWithoutCallbacks(old, "FORWARD_PENDING_PACKED_TOO_LARGE_9313")
    }

    @Test fun cleanupOnlyChangesMatchingRowsAndPreservesTheEmptyCheckpointContract() {
        val original = codec.packRows8521(sequenceOf("a", "drop", "b"), sep)
        assertNull(codec.filterPendingRows9313(original, sep) { true })
        val kept = codec.filterPendingRows9313(original, sep) { it != "drop" }!!
        val rows = ArrayList<String>()
        codec.validatedPendingRows9313(kept, sep).invoke { rows.add(it) }
        assertEquals(listOf("a", "b"), rows)
        assertEquals("", codec.filterPendingRows9313(original, sep) { false })
        // Legacy blank rows were ignored by restore; a cleanup may keep them without losing other rows.
        val legacy = legacyPack(sequenceOf("drop", "", "b", ""))
        val blankRows = ArrayList<String>()
        codec.validatedPendingRows9313(codec.filterPendingRows9313(legacy, sep) { it != "drop" }!!, sep).invoke { blankRows.add(it) }
        assertEquals(listOf("", "b", ""), blankRows)
    }

    @Test fun emptyBooksAndMalformedTransportNeverProduceAResearchObservation() {
        assertEquals(0, codec.validatedPendingRows9313("", sep).invoke { fail() })
        assertEquals(0, codec.validatedPendingRows9313(codec.packRows8521(emptySequence(), sep), sep).invoke { fail() })
        for (raw in listOf("gzip8401:bad", "gzip8401:%%%", "gzip8401:漢字")) {
            var calls = 0
            assertThrows(Exception::class.java) { codec.validatedPendingRows9313(raw, sep).invoke { calls++ } }
            assertEquals(0, calls)
        }
        assertEquals("FORWARD_PENDING_ROW_FORMAT_9313", assertThrows(IllegalArgumentException::class.java) {
            codec.packRows8521(sequenceOf("a${sep}b"), sep)
        }.message)
    }
}
