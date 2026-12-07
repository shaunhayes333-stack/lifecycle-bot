package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Actual Store/Editor/migration with real SQLite; only the Android database API is adapted. */
class Aate9318OffloadedBindRetentionTest {
    @Test fun largeUtf8PayloadUsesBlobBindingButRemainsTextForEveryReader() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("large")
            val value = "alpha\u0000中🧪".repeat(160_000)
            var payloadBytes = -1
            var boundBlob = false
            db.onStatement9318 = { sql, arguments ->
                if (sql.startsWith("INSERT OR REPLACE INTO kv")) {
                    boundBlob = arguments.last() is ByteArray
                    payloadBytes = (arguments.last() as? ByteArray)?.size ?: -1
                }
            }
            assertTrue(prefs.edit().putString("record", value).commit())
            assertTrue("large payload must not be a retained String bind", boundBlob)
            assertEquals(value.toByteArray(Charsets.UTF_8).size, payloadBytes)
            assertEquals("text", db.storageType9318("large", "record"))
            assertEquals(value, db.rawValue("large", "record"))
            db.maxRowBytes9308 = 2 * 1024 * 1024
            assertEquals(value, prefs.getString("record", null))
            assertEquals(value, OffloadedPrefs8501.readStringStrict9311(prefs, "record"))
            assertEquals(mapOf("record" to value), prefs.all)
            assertEquals(value, db.store("large").getString("record", null))
        }
    }

    @Test fun encodedTypesAndStringSetsKeepTheirValuesAndNullRemovalSemantics() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("types")
            val set = linkedSetOf("plain", "中🧪", "a\u0000b")
            val expectedSet = set.toSet()
            val blobs = AtomicInteger()
            db.onStatement9318 = { sql, args ->
                if (sql.startsWith("INSERT OR REPLACE INTO kv")) {
                    if (args.last() is ByteArray) blobs.incrementAndGet()
                }
            }
            val edit = prefs.edit().putString("empty", "").putString("nul", "a\u0000b")
                .putInt("int", -17).putLong("long", Long.MAX_VALUE).putFloat("float", -1.25f)
                .putBoolean("boolean", true).putStringSet("set", set)
            set.clear()
            assertTrue(edit.commit())
            assertEquals(7, blobs.get())
            val reopened = db.store("types")
            assertEquals(mapOf("empty" to "", "nul" to "a\u0000b", "int" to -17, "long" to Long.MAX_VALUE,
                "float" to -1.25f, "boolean" to true, "set" to expectedSet), reopened.all)
            expectedSet.forEach { assertTrue(reopened.getStringSet("set", null)!!.contains(it)) }
            assertTrue(reopened.edit().putString("empty", null).putStringSet("set", null).commit())
            assertFalse(reopened.contains("empty")); assertFalse(reopened.contains("set"))
            assertEquals(7, blobs.get())
            for (key in listOf("nul", "int", "long", "float", "boolean")) assertEquals("text", db.storageType9318("types", key))
        }
    }

    @Test fun oldTextAndSqlNullRowsStayReadableWithoutAStorageMigration() {
        OffloadedPrefsSqlFixture9307().use { db ->
            db.legacyString9318("legacy", "small", "old 中🧪")
            db.legacyString9318("legacy", "large", "a\u0000🧪".repeat(100_000))
            db.sql("INSERT INTO kv(ns,k,t,v) VALUES('legacy','null',0,NULL)")
            val prefs = db.store("legacy")
            assertEquals("old 中🧪", prefs.getString("small", null))
            assertEquals("a\u0000🧪".repeat(100_000), OffloadedPrefs8501.readStringStrict9311(prefs, "large"))
            assertEquals("default", prefs.getString("null", "default"))
            assertThrows(IllegalStateException::class.java) { OffloadedPrefs8501.readStringStrict9311(prefs, "null") }
            assertTrue(prefs.edit().putString("small", "new\u0000中🧪").commit())
            assertEquals("new\u0000中🧪", db.rawValue("legacy", "small"))
            assertEquals("text", db.storageType9318("legacy", "small"))
            assertEquals("null", db.storageType9318("legacy", "null"))
        }
    }

    @Test fun utf16DatabasesKeepTheOriginalStringTransportAndReadback() {
        for (encoding in listOf("UTF-16le", "UTF-16be")) {
            OffloadedPrefsSqlFixture9307(encoding).use { db ->
                val prefs = db.store("encoding")
                val value = "a\u0000中🧪".repeat(100_000)
                db.legacyString9318("encoding", "prior", value)
                var seen = false
                db.onStatement9318 = { sql, args ->
                    if (sql.startsWith("INSERT OR REPLACE INTO kv")) {
                        assertSame("fallback must pass the original String to native binding", value, args.last())
                        seen = true
                    }
                }
                assertTrue(prefs.edit().putString("next", value).commit())
                assertTrue(seen)
                assertEquals(db.rawValue("encoding", "prior"), db.rawValue("encoding", "next"))
                assertEquals(value, prefs.getString("next", null))
                assertEquals("text", db.storageType9318("encoding", "next"))
            }
        }
    }

    @Test fun bomAndMalformedUtf16PassTheUnmodifiedStringThroughTheLegacyBoundary() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("exceptional-unicode")
            val values = listOf("\uFEFFstart", "\uFFFEstart", "x\uD800y", "x\uDC00y", "x\uD800", "\uD800\uD801", "\uDC00\uD800")
            for ((i, value) in values.withIndex()) {
                db.legacyString9318("exceptional-unicode", "old-$i", value)
                var seen = false
                db.onStatement9318 = { sql, args ->
                    if (sql.startsWith("INSERT OR REPLACE INTO kv")) { assertSame(value, args.last()); seen = true }
                }
                assertTrue(prefs.edit().putString("new-$i", value).commit())
                assertTrue(seen)
                // The JDBC boundary's legacy conversion is compared to itself, never presented as the
                // Android text16 conversion. The native probe separately checks Android's bind call.
                assertEquals(db.rawValue("exceptional-unicode", "old-$i"), db.rawValue("exceptional-unicode", "new-$i"))
                assertEquals("text", db.storageType9318("exceptional-unicode", "new-$i"))
            }
        }
    }

    @Test fun xmlMigrationUsesTheSameNonRetainingPayloadTransport() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val namespace = "migration-large"
            val value = "migration 中🧪".repeat(100_000)
            var blobWrites = 0
            db.onStatement9318 = { sql, args ->
                if (sql.startsWith("INSERT OR REPLACE INTO kv") && args.last() is ByteArray) blobWrites++
            }
            db.migrate(namespace, mapOf("record" to value))
            assertEquals(1, blobWrites)
            assertTrue(db.migrationMarked(namespace)); assertFalse(db.legacyExists(namespace))
            assertEquals("text", db.storageType9318(namespace, "record"))
            assertEquals(value, OffloadedPrefs8501.readStringStrict9311(db.store(namespace), "record"))
        }
    }

    @Test fun failedBlobTransactionRollsBackAndClosesEachStatementBeforeRetry() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("rollback")
            assertTrue(prefs.edit().putString("old", "durable").commit())
            db.sql("CREATE TRIGGER ignore_blob9318 BEFORE INSERT ON kv WHEN NEW.k='blocked' BEGIN SELECT RAISE(IGNORE); END")
            val closed = AtomicInteger()
            db.onStatementClosed9318 = { closed.incrementAndGet() }
            val value = "🧪".repeat(100_000)
            assertFalse(prefs.edit().clear().putString("large", value).putString("blocked", value).commit())
            assertEquals(2, closed.get())
            assertEquals(mapOf("old" to "durable"), prefs.all)
            db.sql("DROP TRIGGER ignore_blob9318")
            assertTrue(prefs.edit().putString("large", value).commit())
            assertEquals(3, closed.get())
            assertEquals(value, prefs.getString("large", null))
        }
    }

    @Test fun writesProbeEligibilityOnceAndKeepTheExistingReaderCacheBehavior() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("metadata")
            val probes = AtomicInteger()
            db.onCursorClose = { sql -> if (sql == "PRAGMA encoding") probes.incrementAndGet() }
            val first = "first🧪".repeat(100_000)
            val second = "second\u0000中".repeat(100_000)
            assertTrue(prefs.edit().putString("record", first).commit())
            assertEquals(1, probes.get())
            assertEquals(first, prefs.getString("record", null))
            assertEquals(2, probes.get())
            assertTrue(prefs.edit().putString("record", second).commit())
            assertEquals(second, prefs.getString("record", null))
            assertEquals(mapOf("record" to second), prefs.all)
            assertEquals(2, probes.get())
        }
    }

    @Test fun failedEligibilityProbeKeepsNativeStringBindingAndSuccessfulWrites() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("failed-eligibility")
            val value = "durable🧪".repeat(100_000)
            var strings = 0
            db.onStatement9318 = { sql, args ->
                if (sql.startsWith("INSERT OR REPLACE INTO kv")) { assertSame(value, args.last()); strings++ }
            }
            db.failNextEncodingRead9318.set(true)
            assertTrue(prefs.edit().putString("first", value).commit())
            assertTrue(prefs.edit().putString("second", value).commit())
            assertEquals(2, strings)
            assertEquals(value, db.rawValue("failed-eligibility", "first"))
            assertEquals(value, db.rawValue("failed-eligibility", "second"))
        }
    }

    @Test fun failedEligibilityProbeCannotSendAnExistingStoreBackToXml() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val namespace = "copy_outcomes_9311"
            db.migrate(namespace, emptyMap())
            db.legacyString9318(namespace, "existing", "durable evidence")
            db.failNextEncodingRead9318.set(true)
            db.withOpenContext9318(namespace) { context ->
                val prefs = OffloadedPrefs8501.of(context, namespace)
                assertEquals("durable evidence", prefs.getString("existing", null))
                assertTrue(prefs.edit().putString("next", "new evidence").commit())
                assertEquals("new evidence", db.rawValue(namespace, "next"))
            }
        }
    }

    @Test fun migrationMetadataFailureUsesOriginalBindingAndStillCommitsAtomically() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val namespace = "migration-eligibility-failure"
            val value = "preserved🧪".repeat(100_000)
            var seen = false
            db.onStatement9318 = { sql, args ->
                if (sql.startsWith("INSERT OR REPLACE INTO kv")) { assertSame(value, args.last()); seen = true }
            }
            db.failNextEncodingRead9318.set(true)
            db.migrate(namespace, mapOf("record" to value))
            assertTrue(seen)
            assertTrue(db.migrationMarked(namespace)); assertFalse(db.legacyExists(namespace))
            assertEquals(value, db.rawValue(namespace, "record"))
            assertEquals("text", db.storageType9318(namespace, "record"))
        }
    }

    @Test fun unknownWriteEligibilityFallsBackWithoutRelaxingStrictReadErrors() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("unknown-encoding")
            val value = "evidence🧪".repeat(100_000)
            var seen = false
            db.onStatement9318 = { sql, args ->
                if (sql.startsWith("INSERT OR REPLACE INTO kv")) { assertSame(value, args.last()); seen = true }
            }
            db.reportedEncoding9318 = "unsupported-encoding"
            assertTrue(prefs.edit().putString("record", value).commit())
            assertTrue(seen)
            assertEquals(value, db.rawValue("unknown-encoding", "record"))
            assertThrows(IllegalStateException::class.java) { OffloadedPrefs8501.readStringStrict9311(prefs, "record") }
            db.reportedEncoding9318 = null
            assertEquals(value, OffloadedPrefs8501.readStringStrict9311(prefs, "record"))
        }
    }
}
