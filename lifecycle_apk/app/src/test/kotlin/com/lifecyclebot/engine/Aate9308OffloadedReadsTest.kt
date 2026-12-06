package com.lifecyclebot.engine

import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.atomic.AtomicInteger

/** Full production Store, real SQLite, exact values and observable query/cursor work. */
class Aate9308OffloadedReadsTest {
    private lateinit var fixture: OffloadedPrefsSqlFixture9307
    private var fixtureOpen = false
    @Before fun setup() { fixture = OffloadedPrefsSqlFixture9307(); fixtureOpen = true }
    @After fun cleanup() { if (fixtureOpen) fixture.close() }

    private fun countQueries(block: () -> Unit): Int {
        val count = AtomicInteger()
        fixture.onCursorClose = { count.incrementAndGet() }
        try { block() } finally { fixture.onCursorClose = null }
        return count.get()
    }

    @Test fun eachSmallDurableValueUsesOneQueryWithoutIntroducingAValueCache() {
        val prefs = fixture.store("small-reads")
        val editor = prefs.edit()
        repeat(128) { editor.putString("k$it", "evidence-$it") }
        assertTrue(editor.commit())
        assertEquals(128, countQueries { repeat(128) { assertEquals("evidence-$it", prefs.getString("k$it", null)) } })
        assertTrue(prefs.edit().putString("k0", "newer-durable").commit())
        assertEquals(1, countQueries { assertEquals("newer-durable", prefs.getString("k0", null)) })
        assertEquals(1, countQueries { assertNull(prefs.getString("missing", null)) })
    }

    @Test fun aThousandSmallHistoryRowsShareOneCursorAndRetainEveryValue() {
        val prefs = fixture.store("bulk-history")
        val expected = (0 until 1024).associate { "position-$it" to "immutable-entry-$it" }
        val editor = prefs.edit()
        expected.forEach { (key, value) -> editor.putString(key, value) }
        assertTrue(editor.commit())
        assertEquals(1, countQueries { assertEquals(expected, prefs.all) })
        assertEquals(1, countQueries { assertEquals(expected, prefs.all) })
    }

    @Test fun mixedLargeRowsKeepTheirCompleteChunkSequencesAndSmallNeighbors() {
        val prefs = fixture.store("mixed")
        val large = "q".repeat(2_500_123)
        val unicode = "α🚀Z".repeat(100_000)
        assertTrue(prefs.edit().putString("small", "preserved").putString("large", large)
            .putString("unicode", unicode).commit())
        val chunks = (large.toByteArray(Charsets.UTF_8).size + 262_143) / 262_144 +
            (unicode.toByteArray(Charsets.UTF_8).size + 262_143) / 262_144
        // One bulk cursor, one immutable database-encoding lookup, then bounded byte chunks.
        assertEquals(2 + chunks, countQueries {
            assertEquals(mapOf("small" to "preserved", "large" to large, "unicode" to unicode), prefs.all)
        })
        assertEquals(11, countQueries { assertEquals(large, prefs.getString("large", null)) })
    }

    @Test fun thresholdEdgesAreExactAndOnlyOversizedValuesNeedChunks() {
        val prefs = fixture.store("threshold")
        val below = "a".repeat(262_143)
        val exact = "b".repeat(262_144)
        val above = "c".repeat(262_145)
        assertTrue(prefs.edit().putString("below", below).putString("exact", exact).putString("above", above).commit())
        assertEquals(1, countQueries { assertEquals(below, prefs.getString("below", null)) })
        assertEquals(1, countQueries { assertEquals(exact, prefs.getString("exact", null)) })
        assertEquals(4, countQueries { assertEquals(above, prefs.getString("above", null)) })
        assertEquals(3, countQueries { assertEquals(mapOf("below" to below, "exact" to exact, "above" to above), prefs.all) })
    }

    @Test fun completeSmallFieldsRetainEmbeddedNulEmptyNullAndTypedValues() {
        val prefs = fixture.store("typed")
        val nul = "before\u0000after🚀"
        assertTrue(prefs.edit().putString("nul", nul).putString("empty", "").putInt("int", -7)
            .putLong("long", 9_000_000_000L).putFloat("float", 1.5f).putBoolean("bool", true)
            .putStringSet("set", mutableSetOf("α", "🚀")).commit())
        fixture.sql("INSERT INTO kv(ns,k,t,v) VALUES('typed','null',0,NULL)")
        val all = prefs.all
        assertEquals(nul, all["nul"]); assertEquals("", all["empty"]); assertTrue(all.containsKey("null"))
        assertNull(all["null"]); assertFalse(prefs.contains("null")); assertEquals("fallback", prefs.getString("null", "fallback"))
        assertEquals(-7, all["int"]); assertEquals(9_000_000_000L, all["long"])
        assertEquals(1.5f, all["float"]); assertEquals(true, all["bool"])
        assertEquals(setOf("α", "🚀"), all["set"])
        assertEquals(nul, prefs.getString("nul", null))
        val copied = prefs.getStringSet("set", null)!!; copied += "external"
        assertEquals(setOf("α", "🚀"), prefs.getStringSet("set", null))
    }

    @Test fun failedBulkScanFallsBackToFreshPerKeyReads() {
        val prefs = fixture.store("fallback")
        assertTrue(prefs.edit().putString("a", "one").putString("b", "two").commit())
        fixture.failNextRead.set(true)
        assertEquals(mapOf("a" to "one", "b" to "two"), prefs.all)
        assertTrue(prefs.edit().putString("b", "new").commit())
        assertEquals(1, countQueries { assertEquals(mapOf("a" to "one", "b" to "new"), prefs.all) })
    }

    @Test fun aFailedLargeReadDoesNotHideSmallRowsOrCacheAMissingValue() {
        val prefs = fixture.store("large-failure")
        val large = "x".repeat(600_000)
        assertTrue(prefs.edit().putString("small", "kept").putString("large", large).commit())
        fixture.onCursorClose = { sql ->
            if (sql.startsWith("SELECT k, t, length(")) {
                fixture.onCursorClose = null
                fixture.failNextRead.set(true)
            }
        }
        assertEquals(mapOf("small" to "kept", "large" to null), prefs.all)
        assertEquals(large, prefs.getString("large", null))
        assertEquals(mapOf("small" to "kept", "large" to large), prefs.all)
    }

    @Test fun aFailedCompletedCursorDoesNotPublishItsPartialBulkMap() {
        val prefs = fixture.store("cursor-failure")
        assertTrue(prefs.edit().putString("a", "one").putString("b", "two").commit())
        fixture.onCursorClose = { sql ->
            if (sql.startsWith("SELECT k, t, length(")) {
                fixture.onCursorClose = null
                throw IllegalStateException("injected cursor failure")
            }
        }
        assertEquals(mapOf("a" to "one", "b" to "two"), prefs.all)
    }

    @Test fun bulkReadKeepsNamespaceBoundariesAndPendingApplySemantics() {
        val first = fixture.store("first")
        val second = fixture.store("second")
        assertTrue(first.edit().putString("same", "one").putString("remove", "old").commit())
        assertTrue(second.edit().putString("same", "two").commit())
        val release = fixture.pauseWriter()
        try {
            first.edit().remove("remove").putString("new", "pending").apply()
            assertEquals(mapOf("same" to "one", "new" to "pending"), first.all)
            assertEquals(mapOf("same" to "two"), second.all)
            first.edit().clear().putString("only", "pending-clear").apply()
            assertEquals(0, countQueries { assertEquals(mapOf("only" to "pending-clear"), first.all) })
        } finally { release() }
        fixture.drain()
        assertEquals(mapOf("only" to "pending-clear"), fixture.store("first").all)
        assertEquals(mapOf("same" to "two"), fixture.store("second").all)
    }

    @Test fun invalidScalarRowsRemainNullAndNeverInvalidateOtherRows() {
        val prefs = fixture.store("invalid-types")
        assertTrue(prefs.edit().putString("good", "value").commit())
        fixture.sql("INSERT INTO kv(ns,k,t,v) VALUES('invalid-types','bad-int',1,'not-an-int')")
        fixture.sql("INSERT INTO kv(ns,k,t,v) VALUES('invalid-types','unknown',99,'unknown')")
        assertEquals(mapOf("good" to "value", "bad-int" to null, "unknown" to null), prefs.all)
        assertEquals(9, prefs.getInt("bad-int", 9)); assertFalse(prefs.contains("unknown"))
    }

    @Test fun aNulAfterTheFirstChunkCannotSilentlyDiscardTheDurableSuffix() {
        val prefs = fixture.store("late-nul")
        val value = "A".repeat(300_000) + '\u0000' + "B".repeat(100_000)
        assertTrue(prefs.edit().putString("record", value).commit())
        assertEquals(value, prefs.getString("record", null))
        assertEquals(mapOf("record" to value), prefs.all)
        assertEquals(value, fixture.rawValue("late-nul", "record"))
    }

    @Test fun anEarlyNulAndLargeSuffixStayWithinTheControlledCursorWindow() {
        val prefs = fixture.store("early-nul")
        val value = "prefix\u0000" + "🚀α".repeat(600_000)
        assertTrue(prefs.edit().putString("huge", value).putString("small", "kept").commit())
        fixture.maxRowBytes9308 = 2 * 1024 * 1024
        assertEquals(value, prefs.getString("huge", null))
        assertEquals(mapOf("huge" to value, "small" to "kept"), prefs.all)
    }

    @Test fun byteBoundariesDoNotSplitUnicodeOrAssumeTheDatabaseEncoding() {
        // The production singleton writer has one thread-local ContentValues construction mock.
        // Release the default fixture before opening the encoding-specific fixtures, one at a time.
        fixture.close()
        fixtureOpen = false
        for (encoding in listOf("UTF-8", "UTF-16le", "UTF-16be")) {
            OffloadedPrefsSqlFixture9307(encoding).use { db ->
                val prefs = db.store("encoding")
                val value = "a".repeat(262_143) + "🚀α\u0000" + "漢字🚀".repeat(100_000)
                assertTrue(prefs.edit().putString("record", value).commit())
                db.maxRowBytes9308 = 2 * 1024 * 1024
                assertEquals(encoding, value, prefs.getString("record", null))
                assertEquals(encoding, mapOf("record" to value), prefs.all)
            }
        }
    }

    @Test fun unknownEncodingOnATransientReadFailureNeverCachesAnAssumedDecoder() {
        val prefs = fixture.store("encoding-failure")
        val value = "🚀".repeat(100_000)
        assertTrue(prefs.edit().putString("record", value).commit())
        fixture.onCursorClose = { sql ->
            if (sql.startsWith("SELECT t, length(")) {
                fixture.onCursorClose = null
                fixture.failNextRead.set(true)
            }
        }
        assertNull(prefs.getString("record", null))
        assertEquals(value, prefs.getString("record", null))
    }

    @Test fun anUnexpectedShortChunkNeverBecomesAPartialEvidenceValue() {
        val prefs = fixture.store("short-chunk")
        val value = "A".repeat(600_000)
        assertTrue(prefs.edit().putString("record", value).commit())
        fixture.onCursorClose = { sql ->
            if (sql.startsWith("SELECT t, length(")) {
                fixture.onCursorClose = null
                // Deliberately bypass the Store's sole-writer contract to inject an unexpected storage change.
                fixture.sql("UPDATE kv SET v='short' WHERE ns='short-chunk' AND k='record'")
            }
        }
        assertNull(prefs.getString("record", null))
        assertEquals("short", fixture.rawValue("short-chunk", "record"))
        assertTrue(prefs.edit().putString("record", value).commit())
        assertEquals(value, prefs.getString("record", null))
    }
}
