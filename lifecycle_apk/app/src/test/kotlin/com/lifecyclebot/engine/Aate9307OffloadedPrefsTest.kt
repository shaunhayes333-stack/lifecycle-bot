package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntrySnapPersist8332
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Actual production Store/Editor/reader, real SQLite, and deterministic thread scheduling. */
class Aate9307OffloadedPrefsTest {
    private lateinit var fixture: OffloadedPrefsSqlFixture9307
    @Before fun setup() { fixture = OffloadedPrefsSqlFixture9307() }
    @After fun cleanup() { fixture.close() }

    private class Running<T>(val thread: Thread, val result: FutureTask<T>) {
        fun await(): T = result.get(5, TimeUnit.SECONDS)
    }
    private fun <T> start(block: () -> T): Running<T> {
        val task = FutureTask(block)
        val thread = Thread(task, "prefs-9307-caller").apply { isDaemon = true; start() }
        return Running(thread, task)
    }
    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < deadline) Thread.yield()
        assertTrue("scheduled condition did not become true", condition())
    }

    @Test fun commitWaitsForOlderApplyAndCannotBeOverwrittenAfterReturning() {
        val prefs = fixture.store("order")
        val release = fixture.pauseWriter()
        try {
            prefs.edit().putString("k", "old").apply()
            val commit = start { prefs.edit().putString("k", "new").commit() }
            awaitCondition { commit.thread.state == Thread.State.WAITING || commit.result.isDone }
            assertFalse("the previous apply is still queued", commit.result.isDone)
            assertEquals("old", prefs.getString("k", null))
            release()
            assertTrue(commit.await())
            fixture.drain()
            assertEquals("new", prefs.getString("k", null))
            assertEquals("new", fixture.rawValue("order", "k"))
            assertEquals("new", fixture.store("order").getString("k", null))
        } finally { release() }
    }

    @Test fun successfulClearCannotBeUndoneByAnEarlierQueuedApply() {
        val prefs = fixture.store("clear")
        val release = fixture.pauseWriter()
        try {
            prefs.edit().putString("k", "stale").apply()
            val clear = start { prefs.edit().clear().commit() }
            awaitCondition { clear.thread.state == Thread.State.WAITING || clear.result.isDone }
            assertFalse(clear.result.isDone)
            assertEquals("stale", prefs.getString("k", null))
            release()
            assertTrue(clear.await())
            fixture.drain()
            assertTrue(prefs.all.isEmpty())
            assertTrue(fixture.store("clear").all.isEmpty())
        } finally { release() }
    }

    @Test fun aNewerApplyOverlaySurvivesCompletionOfAnOlderEdit() {
        val prefs = fixture.store("overlay")
        val release = fixture.pauseWriter()
        prefs.edit().putString("k", "first").apply()
        val middle = fixture.enqueuePause()
        prefs.edit().putString("k", "second").apply()
        try {
            release(); middle.awaitEntered()
            assertEquals("first", fixture.rawValue("overlay", "k"))
            assertEquals("second", prefs.getString("k", null))
        } finally { release(); middle.release() }
        fixture.drain()
        assertEquals("second", fixture.rawValue("overlay", "k"))
    }

    @Test fun anOlderClearCompletionCannotRevealRowsHiddenByANewerClear() {
        val prefs = fixture.store("clear-owner")
        assertTrue(prefs.edit().putString("base", "old").commit())
        val release = fixture.pauseWriter()
        prefs.edit().clear().putString("first", "one").apply()
        val middle = fixture.enqueuePause()
        prefs.edit().clear().putString("second", "two").apply()
        try {
            release(); middle.awaitEntered()
            assertEquals("one", fixture.rawValue("clear-owner", "first"))
            assertEquals(mapOf("second" to "two"), prefs.all)
            assertFalse(prefs.contains("first"))
        } finally { release(); middle.release() }
        fixture.drain()
        assertEquals(mapOf("second" to "two"), fixture.store("clear-owner").all)
    }

    @Test fun concurrentApplyDurabilityMatchesTheLastPublishedOverlay() {
        val prefs = fixture.store("concurrent")
        val release = fixture.pauseWriter()
        try {
            val startGate = CountDownLatch(1)
            val callers = List(16) { id -> start { startGate.await(); repeat(20) { prefs.edit().putString("k", "$id:$it").apply() } } }
            startGate.countDown(); callers.forEach { it.await() }
            val published = prefs.getString("k", null)
            assertNotNull(published)
            release(); fixture.drain()
            assertEquals(published, fixture.rawValue("concurrent", "k"))
            assertEquals(published, prefs.getString("k", null))
        } finally { release() }
    }

    private fun <T> readWhileWriterWaits(query: String, read: () -> T, write: () -> Boolean): T {
        val paused = CountDownLatch(1)
        val release = CountDownLatch(1)
        fixture.onCursorClose = { sql ->
            if (sql.startsWith(query)) {
                fixture.onCursorClose = null
                paused.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
        }
        val reader = start(read)
        try {
            assertTrue(paused.await(5, TimeUnit.SECONDS))
            val writer = start(write)
            // The read's Store monitor, not a database write transaction or a commit wait, owns the snapshot.
            awaitCondition { writer.thread.state == Thread.State.BLOCKED || writer.result.isDone }
            assertEquals(Thread.State.BLOCKED, writer.thread.state)
            assertFalse(writer.result.isDone)
            release.countDown()
            val value = reader.await()
            assertTrue(writer.await())
            return value
        } finally { release.countDown(); fixture.onCursorClose = null }
    }

    @Test fun chunksCannotMixTwoCommittedVersionsOfOneLargeValue() {
        val prefs = fixture.store("chunks")
        val old = "A".repeat(600_000)
        val newer = "B".repeat(800_000)
        assertTrue(prefs.edit().putString("k", old).commit())
        val read = readWhileWriterWaits("SELECT substr", { prefs.getString("k", null) }, {
            prefs.edit().putString("k", newer).commit()
        })
        assertEquals(old, read)
        assertEquals(newer, prefs.getString("k", null))
        assertEquals(newer, fixture.rawValue("chunks", "k"))
    }

    @Test fun metadataAndSmallTypedValueComeFromTheSameVersion() {
        val prefs = fixture.store("type")
        assertTrue(prefs.edit().putInt("k", 77).commit())
        val read = readWhileWriterWaits("SELECT t, length", { prefs.getInt("k", -1) }, {
            prefs.edit().putString("k", "new-type").commit()
        })
        assertEquals(77, read)
        assertEquals("new-type", prefs.getString("k", null))
    }

    @Test fun getAllKeepsItsKeyListRowsAndOverlayInOneNamespaceSnapshot() {
        val prefs = fixture.store("all")
        assertTrue(prefs.edit().putString("a", "old-a").putString("b", "old-b").commit())
        val read = readWhileWriterWaits("SELECT k, t, length", { prefs.all }, {
            prefs.edit().clear().putString("c", "new-c").commit()
        })
        assertEquals(mapOf("a" to "old-a", "b" to "old-b"), read)
        assertEquals(mapOf("c" to "new-c"), prefs.all)
    }

    @Test fun largeUnicodeAndEveryPreferenceTypeSurviveAReopenedStore() {
        val prefs = fixture.store("types")
        val unicode = "α🚀Z".repeat(200_000)
        val huge = "q".repeat(2_500_123)
        assertTrue(prefs.edit().putString("unicode", unicode).putString("huge", huge)
            .putInt("i", 7).putLong("l", 9_000_000_000L).putFloat("f", 1.5f).putBoolean("b", true)
            .putStringSet("s", mutableSetOf("one", "two")).commit())
        val reopened = fixture.store("types")
        assertEquals(unicode, reopened.getString("unicode", null))
        assertEquals(huge, reopened.getString("huge", null))
        assertEquals(7, reopened.getInt("i", 0)); assertEquals(9_000_000_000L, reopened.getLong("l", 0))
        assertEquals(1.5f, reopened.getFloat("f", 0f), 0f); assertTrue(reopened.getBoolean("b", false))
        val set = reopened.getStringSet("s", null)!!; set += "external"
        assertEquals(setOf("one", "two"), reopened.getStringSet("s", null))
    }

    @Test fun aFailedCommitReportsFalseAndPreservesThePreviouslyDurableView() {
        val prefs = fixture.store("failure")
        assertTrue(prefs.edit().putString("a", "old-a").putString("b", "old-b").commit())
        fixture.sql("CREATE TRIGGER fail9307 BEFORE INSERT ON kv WHEN NEW.k='b' AND NEW.v='bad' BEGIN SELECT RAISE(ABORT,'test failure'); END")
        assertFalse(prefs.edit().putString("a", "new-a").putString("b", "bad").commit())
        assertEquals("old-a", fixture.rawValue("failure", "a"))
        assertEquals("old-b", fixture.rawValue("failure", "b"))
        assertEquals(mapOf("a" to "old-a", "b" to "old-b"), prefs.all)
        fixture.sql("DROP TRIGGER fail9307")
        assertTrue(prefs.edit().putString("a", "new-a").putString("b", "good").commit())
        assertEquals(mapOf("a" to "new-a", "b" to "good"), fixture.store("failure").all)
    }

    @Test fun failedApplyClearDoesNotHideSuccessfulLaterPutsOrInventDurability() {
        val prefs = fixture.store("failed-clear")
        assertTrue(prefs.edit().putString("old", "base").commit())
        fixture.sql("CREATE TRIGGER fail_clear9307 BEFORE DELETE ON kv BEGIN SELECT RAISE(ABORT,'test clear failure'); END")
        prefs.edit().clear().apply()
        fixture.drain()
        assertTrue(prefs.all.isEmpty())
        assertEquals("base", fixture.rawValue("failed-clear", "old"))
        fixture.sql("DROP TRIGGER fail_clear9307")
        assertTrue(prefs.edit().putString("new", "visible").commit())
        assertEquals(mapOf("new" to "visible"), prefs.all)
        assertEquals("visible", fixture.rawValue("failed-clear", "new"))
        assertTrue(prefs.edit().clear().putString("new", "durable").commit())
        assertEquals(mapOf("new" to "durable"), fixture.store("failed-clear").all)
    }

    @Test fun interruptedCommitDoesNotCancelOrDuplicateItsAlreadyQueuedWrite() {
        val prefs = fixture.store("interrupt")
        val release = fixture.pauseWriter()
        try {
            val interrupted = AtomicBoolean(false)
            val caller = start {
                prefs.edit().putString("k", "retained").commit().also { interrupted.set(Thread.currentThread().isInterrupted) }
            }
            awaitCondition { caller.thread.state == Thread.State.WAITING || caller.result.isDone }
            assertNull(prefs.getString("k", null))
            caller.thread.interrupt()
            assertFalse(caller.await()); assertTrue(interrupted.get())
            release(); fixture.drain()
            assertEquals("retained", fixture.store("interrupt").getString("k", null))
        } finally { release() }
    }

    @Test fun unexpectedCompletionFailureCannotStrandTheWaitingCommitOrKillTheWriter() {
        val prefs = fixture.store("cleanup-failure")
        val throwOnce = AtomicBoolean(true)
        val map = object : ConcurrentHashMap<String, Any>() {
            override fun get(key: String): Any? {
                if (throwOnce.getAndSet(false)) throw IllegalStateException("injected completion failure")
                return super.get(key)
            }
        }
        prefs.javaClass.getDeclaredField("pending").apply { isAccessible = true }.set(prefs, map)
        assertFalse(start { prefs.edit().putString("k", "written").commit() }.await())
        assertEquals("written", fixture.rawValue("cleanup-failure", "k"))
        assertTrue(prefs.edit().putString("k", "next").commit())
        assertEquals("next", fixture.store("cleanup-failure").getString("k", null))
    }

    @Test fun namespacesAndPendingRemovalsStayIsolatedWithoutValueCaching() {
        val a = fixture.store("namespace-a")
        val b = fixture.store("namespace-b")
        assertTrue(a.edit().putString("k", "A").commit()); assertTrue(b.edit().putString("k", "B").commit())
        val release = fixture.pauseWriter()
        try {
            a.edit().remove("k").apply()
            assertFalse(a.contains("k")); assertEquals("B", b.getString("k", null))
        } finally { release() }
        fixture.drain()
        assertNull(fixture.rawValue("namespace-a", "k"))
        assertEquals("B", fixture.rawValue("namespace-b", "k"))
        fixture.failNextRead.set(true)
        assertEquals("fallback", b.getString("k", "fallback"))
        assertEquals("B", b.getString("k", null))
    }

    @Test fun inFlightAndFailedCommitsCannotSatisfyTheExistingDurableEntrySkipGuard() {
        val prefs = fixture.store("canonical_entry_evidence_8093")
        val raw = "sealed-entry-proof"
        val release = fixture.pauseWriter()
        try {
            val commit = start { prefs.edit().putString("position", raw).commit() }
            awaitCondition { commit.thread.state == Thread.State.WAITING || commit.result.isDone }
            assertFalse(commit.result.isDone)
            assertNull(prefs.getString("position", null))
            assertFalse(prefs.contains("position")); assertTrue(prefs.all.isEmpty())
            // This is the production skip predicate called by EntryStrategySnapshot6450.persist6567.
            assertTrue(EntrySnapPersist8332.needsWrite8332(prefs.getString("position", null), raw))
            release(); assertTrue(commit.await())
            assertFalse(EntrySnapPersist8332.needsWrite8332(prefs.getString("position", null), raw))
        } finally { release() }
        fixture.sql("CREATE TRIGGER fail_entry9307 BEFORE INSERT ON kv WHEN NEW.k='absent-position' BEGIN SELECT RAISE(ABORT,'entry write failure'); END")
        assertFalse(prefs.edit().putString("absent-position", raw).commit())
        assertNull(prefs.getString("absent-position", null))
        assertFalse(prefs.contains("absent-position")); assertFalse(prefs.all.containsKey("absent-position"))
        assertTrue(EntrySnapPersist8332.needsWrite8332(prefs.getString("absent-position", null), raw))
        assertNull(fixture.rawValue("canonical_entry_evidence_8093", "absent-position"))
    }

    @Test fun successfulCommitCannotRetireAnApplyPublishedAfterThatCommitWasEnqueued() {
        val prefs = fixture.store("later-apply")
        val release = fixture.pauseWriter()
        val commit = start { prefs.edit().putString("k", "commit").commit() }
        awaitCondition { commit.thread.state == Thread.State.WAITING || commit.result.isDone }
        val middle = fixture.enqueuePause()
        prefs.edit().putString("k", "newer-apply").apply()
        try {
            release(); middle.awaitEntered(); assertTrue(commit.await())
            assertEquals("commit", fixture.rawValue("later-apply", "k"))
            assertEquals("newer-apply", prefs.getString("k", null))
        } finally { release(); middle.release() }
        fixture.drain()
        assertEquals("newer-apply", fixture.rawValue("later-apply", "k"))
    }

    @Test fun failedCommitClearPreservesPreviouslyDurableEvidenceForReaders() {
        val prefs = fixture.store("canonical_finality_6486")
        assertTrue(prefs.edit().putString("final:position", "finality").commit())
        fixture.sql("CREATE TRIGGER fail_finality_clear9307 BEFORE DELETE ON kv BEGIN SELECT RAISE(ABORT,'clear failure'); END")
        assertFalse(prefs.edit().clear().commit())
        assertEquals("finality", prefs.getString("final:position", null))
        assertTrue(prefs.contains("final:position"))
        assertEquals(mapOf("final:position" to "finality"), prefs.all)
        fixture.sql("DROP TRIGGER fail_finality_clear9307")
        assertTrue(prefs.edit().clear().commit())
        assertFalse(prefs.contains("final:position"))
    }

    @Test fun failedCommitPreservesAnEarlierApplyOverlayAndSuccessfulRetrySupersedesIt() {
        val prefs = fixture.store("failed-apply")
        assertTrue(prefs.edit().putString("k", "durable-base").commit())
        fixture.sql("CREATE TRIGGER fail_edits9307 BEFORE INSERT ON kv WHEN NEW.v LIKE 'fail-%' BEGIN SELECT RAISE(ABORT,'write failure'); END")
        prefs.edit().putString("k", "fail-apply").apply(); fixture.drain()
        assertEquals("fail-apply", prefs.getString("k", null))
        assertEquals("durable-base", fixture.rawValue("failed-apply", "k"))
        assertFalse(prefs.edit().putString("k", "fail-commit").commit())
        assertEquals("fail-apply", prefs.getString("k", null))
        assertEquals("durable-base", fixture.rawValue("failed-apply", "k"))
        assertTrue(prefs.edit().putString("k", "durable-new").commit())
        assertEquals("durable-new", prefs.getString("k", null))
        assertEquals("durable-new", fixture.store("failed-apply").getString("k", null))
    }

    @Test fun successfulCommitClearCannotRetireANewerApplyClear() {
        val prefs = fixture.store("commit-clear-owner")
        assertTrue(prefs.edit().putString("base", "old").commit())
        val release = fixture.pauseWriter()
        val commit = start { prefs.edit().clear().putString("first", "committed").commit() }
        awaitCondition { commit.thread.state == Thread.State.WAITING || commit.result.isDone }
        val middle = fixture.enqueuePause()
        prefs.edit().clear().putString("second", "newer-apply").apply()
        try {
            release(); middle.awaitEntered(); assertTrue(commit.await())
            assertEquals("committed", fixture.rawValue("commit-clear-owner", "first"))
            assertEquals(mapOf("second" to "newer-apply"), prefs.all)
        } finally { release(); middle.release() }
        fixture.drain()
        assertEquals(mapOf("second" to "newer-apply"), fixture.store("commit-clear-owner").all)
    }

    @Test fun minusOneInsertRollsBackTheClearAndEarlierKeysWithoutClaimingCommitSuccess() {
        val prefs = fixture.store("insert-result")
        assertTrue(prefs.edit().putString("base", "durable").commit())
        // A real SQLite zero-row result, adapted to Android executeInsert's -1 return contract.
        fixture.sql("CREATE TRIGGER ignore_insert9307 BEFORE INSERT ON kv WHEN NEW.k='blocked' BEGIN SELECT RAISE(IGNORE); END")
        assertFalse("a -1 row id must not acknowledge a commit",
            prefs.edit().clear().putString("first", "would-write").putString("blocked", "missing").commit())
        assertEquals(mapOf("base" to "durable"), prefs.all)
        assertEquals("durable", fixture.rawValue("insert-result", "base"))
        assertNull(fixture.rawValue("insert-result", "first")); assertNull(fixture.rawValue("insert-result", "blocked"))
        fixture.sql("DROP TRIGGER ignore_insert9307")
        assertTrue(prefs.edit().clear().putString("first", "saved").putString("blocked", "saved").commit())
        assertEquals(mapOf("first" to "saved", "blocked" to "saved"), fixture.store("insert-result").all)
    }

    @Test fun minusOneMigrationRowRetainsItsSourceAndRollsBackEveryImportedRow() {
        val namespace = "migration-row"
        val legacy = linkedMapOf("first" to "one", "blocked" to "two")
        fixture.sql("CREATE TRIGGER ignore_migration_row9307 BEFORE INSERT ON kv WHEN NEW.k='blocked' BEGIN SELECT RAISE(IGNORE); END")
        assertThrows(IllegalStateException::class.java) { fixture.migrate(namespace, legacy) }
        assertTrue(fixture.legacyExists(namespace)); assertFalse(fixture.migrationMarked(namespace))
        assertNull(fixture.rawValue(namespace, "first")); assertNull(fixture.rawValue(namespace, "blocked"))
        fixture.sql("DROP TRIGGER ignore_migration_row9307")
        fixture.migrate(namespace, legacy)
        assertFalse(fixture.legacyExists(namespace)); assertTrue(fixture.migrationMarked(namespace))
        assertEquals(legacy, fixture.store(namespace).all)
    }

    @Test fun missingMigrationMarkerCannotDeleteTheSourceOrCommitOnlyTheImportedRows() {
        val namespace = "migration-marker"
        val legacy = linkedMapOf("first" to "one", "second" to "two")
        fixture.sql("CREATE TRIGGER ignore_migration_marker9307 BEFORE INSERT ON migrated BEGIN SELECT RAISE(IGNORE); END")
        assertThrows(IllegalStateException::class.java) { fixture.migrate(namespace, legacy) }
        assertTrue(fixture.legacyExists(namespace)); assertFalse(fixture.migrationMarked(namespace))
        assertNull(fixture.rawValue(namespace, "first")); assertNull(fixture.rawValue(namespace, "second"))
        fixture.sql("DROP TRIGGER ignore_migration_marker9307")
        fixture.migrate(namespace, legacy)
        assertFalse(fixture.legacyExists(namespace)); assertTrue(fixture.migrationMarked(namespace))
        assertEquals(legacy, fixture.store(namespace).all)
    }
}
