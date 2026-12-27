package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.ForwardCheckpoint8401
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Aate9771PendingRowReadTest {
    private val codec = ForwardCheckpoint8401
    private val sep = '\u001e'

    @Test fun chunkEdgesAndEmptyRowsSurviveRepeatedReadsAndCleanup() {
        for (size in listOf(8191, 8192, 8193, 16383, 16384, 65536)) {
            val rows = listOf("a".repeat(size), "", "", "remove", "Ω🙂".repeat(4096), "")
            val plain = rows.joinToString(sep.toString())
            val packed = codec.packRows8521(rows.asSequence(), sep)
            for (raw in listOf(plain, packed, packed.trimEnd('='))) {
                val visit = codec.validatedPendingRows9313(raw, sep)
                repeat(2) {
                    val result = mutableListOf<String>()
                    assertEquals(rows.size, visit { result.add(it) })
                    assertEquals(rows, result)
                }
                val expected = codec.packRows8521(rows.asSequence().filter { it != "remove" }, sep)
                assertEquals(expected, codec.filterPendingRows9313(raw, sep) { it != "remove" })
            }
        }
    }

    @Test fun lateOverlongRowOrInvalidAlphabetCannotTouchAnOwner() {
        val limit = ForwardCheckpoint8401.MAX_PENDING_ROW_CHARS_9313
        val oversized = "ok" + sep + "x".repeat(limit + 1)
        val valid = codec.pack("ok" + sep + "x".repeat(limit))
        for ((raw, reason) in listOf(
            oversized to "FORWARD_PENDING_ROW_TOO_LARGE_9313",
            codec.pack(oversized) to "FORWARD_PENDING_ROW_TOO_LARGE_9313",
            valid.dropLast(1) + "漢" to "FORWARD_PENDING_BASE64_INVALID_9313",
            valid.dropLast(2) + "=A" to "FORWARD_PENDING_BASE64_INVALID_9313",
        )) {
            var calls = 0
            val readError = assertThrows(IllegalArgumentException::class.java) {
                codec.validatedPendingRows9313(raw, sep).invoke { calls++ }
            }
            val cleanupError = assertThrows(IllegalArgumentException::class.java) {
                codec.filterPendingRows9313(raw, sep) { calls++; true }
            }
            assertEquals(reason, readError.message)
            assertEquals(reason, cleanupError.message)
            assertEquals(0, calls)
        }
    }
}
