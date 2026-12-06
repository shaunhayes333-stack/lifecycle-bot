package com.lifecyclebot.engine

import org.junit.Assert.*
import org.junit.Test

/** Exact attribution must distinguish absent evidence from unreadable durable evidence. */
class Aate9311OffloadedEvidenceTest {
    @Test fun absenceEmptyAndOpaqueEvidenceRemainDistinct() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("strict-evidence")
            assertNull(OffloadedPrefs8501.readStringStrict9311(prefs, "missing"))
            assertTrue(prefs.edit().putString("empty", "").putString("opaque", "{broken-json").commit())
            assertEquals("", OffloadedPrefs8501.readStringStrict9311(prefs, "empty"))
            assertEquals("{broken-json", OffloadedPrefs8501.readStringStrict9311(prefs, "opaque"))
        }
    }

    @Test fun failedReadDoesNotBecomeAnEmptyHistoryAndRetryGetsOriginalEvidence() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("strict-read-failure")
            assertTrue(prefs.edit().putString("position", "original-attribution").commit())
            db.failNextRead.set(true)
            assertThrows(Throwable::class.java) { OffloadedPrefs8501.readStringStrict9311(prefs, "position") }
            assertEquals("original-attribution", db.rawValue("strict-read-failure", "position"))
            assertEquals("original-attribution", OffloadedPrefs8501.readStringStrict9311(prefs, "position"))
            db.failNextRead.set(true)
            assertEquals("legacy-fallback", prefs.getString("position", "legacy-fallback"))
        }
    }

    @Test fun wrongTypeSqlNullAndUnknownTypeCannotPoseAsAbsence() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("strict-types")
            assertTrue(prefs.edit().putInt("number", 7).commit())
            db.sql("INSERT INTO kv(ns,k,t,v) VALUES('strict-types','sql-null',0,NULL)")
            db.sql("INSERT INTO kv(ns,k,t,v) VALUES('strict-types','unknown',99,'retained-raw')")
            for (key in listOf("number", "sql-null", "unknown")) {
                assertThrows(IllegalStateException::class.java) { OffloadedPrefs8501.readStringStrict9311(prefs, key) }
            }
            assertEquals("retained-raw", db.rawValue("strict-types", "unknown"))
            assertEquals(7, prefs.getInt("number", 0))
        }
    }

    @Test fun pendingOverlayKeepsTypesAndRemovalSemantics() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("strict-overlay")
            assertTrue(prefs.edit().putString("record", "durable").commit())
            val release = db.pauseWriter()
            try {
                prefs.edit().putInt("record", 4).apply()
                assertThrows(IllegalStateException::class.java) { OffloadedPrefs8501.readStringStrict9311(prefs, "record") }
                prefs.edit().remove("record").apply()
                assertNull(OffloadedPrefs8501.readStringStrict9311(prefs, "record"))
                prefs.edit().clear().putString("only", "new-overlay").apply()
                assertNull(OffloadedPrefs8501.readStringStrict9311(prefs, "record"))
                assertEquals("new-overlay", OffloadedPrefs8501.readStringStrict9311(prefs, "only"))
            } finally { release() }
            db.drain()
            assertEquals("new-overlay", OffloadedPrefs8501.readStringStrict9311(prefs, "only"))
        }
    }

    @Test fun largeUnicodeAndNulEvidenceIsCompleteThroughStrictRead() {
        OffloadedPrefsSqlFixture9307().use { db ->
            val prefs = db.store("strict-large")
            val raw = "original\u0000" + "🚀α".repeat(100_000)
            assertTrue(prefs.edit().putString("binding", raw).commit())
            assertEquals(raw, OffloadedPrefs8501.readStringStrict9311(prefs, "binding"))
        }
    }
}
