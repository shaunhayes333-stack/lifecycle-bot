package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.CortexSnapshotArray9866
import com.lifecyclebot.engine.cortex.CortexEntrySeal8395
import com.lifecyclebot.engine.truth.NativeText9729
import org.junit.Assert.*
import org.junit.Test

class Aate9866SnapshotArrayTest {
    @Test fun realNativeWriterRetainsExactJsonButNeverAccumulatesFullArrays() {
        val rows = List(1200) { "{\"pid\":\"$it\",\"utf8\":\"🚀é漢\",\"data\":\"${"a".repeat(2_000)}\"}" }
        // Same old wire representation (each JSONObject row, commas, two complete arrays).
        val oldWire = "{\"bound8076\":" + rows.joinToString(",", "[", "]") +
            ",\"seal8395\":" + rows.joinToString(",", "[", "]") + "}"
        val native = NativeText9729()
        val out = native.buffer()
        var maxBuilder = 0
        fun drain() { maxBuilder = maxOf(maxBuilder, out.length); native.drain() }
        out.append("{\"bound8076\":")
        CortexSnapshotArray9866.append(out, rows, ::drain) { it }
        out.append(",\"seal8395\":")
        CortexSnapshotArray9866.append(out, rows, ::drain) { it }
        out.append('}')
        native.close()
        assertEquals(oldWire, native.toString())
        assertTrue("full arrays together exceed 4MB", oldWire.length > 4_000_000)
        assertTrue("one row plus native drain threshold is < 64Ki chars", maxBuilder < 64 * 1024)
    }
    @Test fun emptyAndSingleRowsUseExactLegacyWire() {
        val sb = StringBuilder()
        CortexSnapshotArray9866.append(sb, emptyList<String>(), {}) { it }
        assertEquals("[]", sb.toString())
        sb.setLength(0)
        CortexSnapshotArray9866.append(sb, listOf("{\"v\":1}"), {}) { it }
        assertEquals("[{\"v\":1}]", sb.toString())
    }
    @Test fun sealSnapshotIsFrozenEvenWhenExactReadFillsBeforeEncoding() {
        val s = CortexEntrySeal8395<String>()
        val k = "mint|PAPER|QUALITY"
        s.seal(k, 41L, null, 1000)
        val capture = s.snapshot()
        assertTrue(s.fillExact(k, 41L, "original", 1001, 5000))
        assertEquals("original", s.resolve(k, 41).read)
        assertNull("captured pending generation cannot see later publication", capture.single().second.read)
        val next = s.snapshot()
        assertEquals("original", next.single().second.read)
    }
}
