package com.lifecyclebot.engine

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.truth.CoinGrades9286
import com.lifecyclebot.engine.truth.TruePathLabel9264
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.stubbing.Answer
import java.io.File
import java.io.StringWriter
import java.nio.file.Files
import java.sql.DriverManager
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Real queue/status owners and SQLite schema/statements. Only the Android storage/context boundary is adapted. */
class Aate9318TruePathPendingTest {
    private val mint = "FE3Ks2qEkpqELyJzGaGPKQePM1wwawTJR6csS1pApump"
    private val otherMint = "HMJBpHAaDYYm3D9mWYQ31wu4oEm7k3xThd3SfBFzpump"
    private fun field(type: Class<*>, name: String) = type.getDeclaredField(name).apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST") private fun <T> read(type: Class<*>, name: String): T = field(type, name).get(null) as T
    private fun write(type: Class<*>, name: String, value: Any?) = field(type, name).set(null, value)
    private fun status(): Map<String, String> = TruePathLabel9264.statusLine9264().substringAfter("hour9266{")
        .substringBefore('}').split(' ').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
    private fun await(message: String, predicate: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < until) { if (predicate()) return; Thread.sleep(10) }
        assertTrue(message, predicate())
    }
    private class StopFixtureWorker : Error()

    private inner class Fixture : AutoCloseable {
        val dir = Files.createTempDirectory("true-path-9318-").toFile()
        private val file = File(dir, "permanent_coin_grades.db")
        private var connection = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")
        private val sqlLock = Any()
        val queries = AtomicInteger()
        val stringReads = AtomicInteger()
        val failReads = AtomicBoolean()
        val failWrites = AtomicBoolean()
        @Volatile var afterQuery: ((String) -> Unit)? = null
        @Volatile var afterWrite: ((String) -> Unit)? = null
        var lastCountQuery: Pair<String, List<Any?>>? = null
        private val stopWorker = AtomicBoolean()
        @Volatile private var startedWorker: Thread? = null
        private val releases = mutableListOf<CountDownLatch>()
        val callers = Executors.newCachedThreadPool()
        private val truth = TruePathLabel9264::class.java
        private val grades = CoinGrades9286::class.java
        private val app = AATEApp::class.java
        private val oldContext = read<Context?>(app, "_appCtx")
        private val oldWorker = read<Thread?>(truth, "worker9266")
        private val oldStatus = read<Any>(truth, "pendingStatus9318")
        private val memory = read<ConcurrentLinkedQueue<Any>>(truth, "pending9266")
        private val oldMemory = memory.toList()
        private val memoryN = read<AtomicInteger>(truth, "pendingN9266")
        private val oldMemoryN = memoryN.get()
        private val keys = read<ConcurrentHashMap<String, Long>>(truth, "keys9266")
        private val oldKeys = keys.toMap()
        private val counters = listOf("queued9266", "written9266", "noTape9266", "dropped9266")
            .associateWith { read<AtomicLong>(truth, it).get() }
        private val revision = read<AtomicLong>(grades, "pathPendingRevision9318")
        private val oldRevision = revision.get()
        private val writes = read<AtomicInteger>(grades, "pathWrites9318")
        private val oldWrites = writes.get()
        private val delegate = read<Any>(grades, "store\$delegate")
        private val lazyValue = field(delegate.javaClass, "_value")
        private val oldStore = lazyValue.get(delegate)
        private val context = mock(Context::class.java, Answer { call -> when (call.method.name) {
            "getFilesDir" -> dir
            "getApplicationContext" -> call.mock
            else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
        } })
        val database: SQLiteDatabase = mock(SQLiteDatabase::class.java, Answer { call ->
            when (call.method.name) {
                "execSQL" -> {
                    if (failWrites.get()) throw java.sql.SQLException("injected unavailable writer")
                    val sql = call.arguments[0] as String
                    val args = (call.arguments.getOrNull(1) as? Array<*>)?.toList().orEmpty()
                    synchronized(sqlLock) {
                        connection.prepareStatement(sql).use { statement ->
                            args.forEachIndexed { i, value -> statement.setObject(i + 1, value) }
                            statement.executeUpdate()
                        }
                    }
                    afterWrite?.invoke(sql)
                    null
                }
                "rawQuery" -> {
                    if (stopWorker.get() && Thread.currentThread() === startedWorker) throw StopFixtureWorker()
                    if (failReads.get()) throw java.sql.SQLException("injected unavailable reader")
                    val sql = call.arguments[0] as String
                    val args = (call.arguments.getOrNull(1) as? Array<*>)?.toList().orEmpty()
                    queries.incrementAndGet()
                    if (sql.startsWith("SELECT COUNT(*)")) lastCountQuery = sql to args
                    val rows = query(sql, args)
                    afterQuery?.invoke(sql)
                    var at = -1
                    mock(Cursor::class.java, Answer { c -> when (c.method.name) {
                        "moveToFirst" -> { at = 0; rows.isNotEmpty() }
                        "moveToNext" -> { at++; at < rows.size }
                        "getLong" -> (rows[at][c.arguments[0] as Int] as Number).toLong()
                        "getInt" -> (rows[at][c.arguments[0] as Int] as Number).toInt()
                        "getString" -> { stringReads.incrementAndGet(); rows[at][c.arguments[0] as Int]?.toString() }
                        "isNull" -> rows[at][c.arguments[0] as Int] == null
                        else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(c)
                    } })
                }
                else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
            }
        })
        private val storeClass = Class.forName("com.lifecyclebot.engine.truth.CoinGrades9286\$Store")
            .asSubclass(SQLiteOpenHelper::class.java)
        private val helper = mock(storeClass, Answer { call -> when (call.method.name) {
            "getReadableDatabase", "getWritableDatabase" -> database
            "onCreate" -> call.callRealMethod()
            else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
        } })

        init {
            check(oldWorker?.isAlive != true && oldWrites == 0) { "fixture requires idle path owners" }
            helper.onCreate(database) // The production schema and partial index, not a test schema copy.
            lazyValue.set(delegate, helper)
            memory.clear(); memoryN.set(0); keys.clear()
            counters.keys.forEach { read<AtomicLong>(truth, it).set(0) }
            revision.set(0); writes.set(0)
            clearSample()
            write(app, "_appCtx", context)
            write(truth, "worker9266", Thread()) // No unattended worker for explicit-pass cases.
        }

        fun release(): CountDownLatch = CountDownLatch(1).also { releases.add(it) }
        fun memoryMode() = write(app, "_appCtx", null)
        fun durableMode() = write(app, "_appCtx", context)
        fun refresh() = TruePathLabel9264.refreshPendingStatus9318()
        fun reopen() = synchronized(sqlLock) { connection.close(); connection = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}") }
        fun query(sql: String, args: List<Any?> = emptyList()): List<List<Any?>> = synchronized(sqlLock) {
            connection.prepareStatement(sql).use { statement ->
                args.forEachIndexed { i, value -> statement.setObject(i + 1, value) }
                statement.executeQuery().use { rows ->
                    buildList { while (rows.next()) add((1..rows.metaData.columnCount).map { rows.getObject(it) }) }
                }
            }
        }
        fun seed(count: Int, from: Int = 0) = synchronized(sqlLock) {
            connection.autoCommit = false
            try {
                connection.prepareStatement("INSERT INTO path_due(mint,at_ms) VALUES(?,?)").use { statement ->
                    for (n in from until from + count) {
                        statement.setString(1, mint); statement.setLong(2, n.toLong() + 1L); statement.addBatch()
                    }
                    statement.executeBatch()
                }
                connection.commit()
            } finally { connection.autoCommit = true }
        }
        fun clearSample(start: Long = 0L, end: Long = 0L, count: Any? = null, state: String = "NOT_SAMPLED") {
            val type = Class.forName("com.lifecyclebot.engine.truth.TruePathLabel9264\$PendingStatus9318")
            val constructor = type.declaredConstructors.single { it.parameterTypes.size == 4 }.apply { isAccessible = true }
            write(truth, "pendingStatus9318", constructor.newInstance(count, state, start, end))
        }
        fun sampleCount(): Any = read<Any>(truth, "pendingStatus9318").let { field(it.javaClass, "count").get(it) }
        fun resetProcessCounters() { counters.keys.forEach { read<AtomicLong>(truth, it).set(0) }; clearSample() }
        fun startWorker(): Thread {
            write(truth, "worker9266", null)
            TruePathLabel9264.start9266()
            return read<Thread>(truth, "worker9266").also { thread ->
                startedWorker = thread
                thread.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error ->
                    if (error !is StopFixtureWorker) throw AssertionError("unexpected fixture worker failure", error)
                }
            }
        }
        override fun close() {
            releases.forEach { it.countDown() }
            afterQuery = null; afterWrite = null
            stopWorker.set(true)
            startedWorker?.let { it.interrupt(); it.join(5_000); check(!it.isAlive) { "fixture worker escaped" } }
            callers.shutdownNow(); check(callers.awaitTermination(5, TimeUnit.SECONDS))
            write(app, "_appCtx", oldContext)
            write(truth, "worker9266", oldWorker)
            write(truth, "pendingStatus9318", oldStatus)
            memory.clear(); memory.addAll(oldMemory); memoryN.set(oldMemoryN)
            keys.clear(); keys.putAll(oldKeys)
            counters.forEach { (name, value) -> read<AtomicLong>(truth, name).set(value) }
            revision.set(oldRevision); writes.set(oldWrites)
            lazyValue.set(delegate, oldStore)
            connection.close(); dir.deleteRecursively()
        }
    }

    @Test fun normalDurableQueueCountsKeysRatherThanMemoryOrRepeatedCallbacks() {
        Fixture().use { f ->
            repeat(3) { TruePathLabel9264.queue9266(mint, 100L) }
            TruePathLabel9264.queue9266(otherMint, 100L)
            f.refresh()
            assertEquals("4", status()["queued"])
            assertEquals("0", status()["memoryPending"])
            assertEquals("2", status()["pending"])
            assertEquals("EXACT", status()["pendingState"])
            assertEquals("PATH_DUE_SNAPSHOT", status()["pendingBasis"])
        }
    }

    @Test fun aRestartReadsRetainedObligationsWithZeroProcessCounters() {
        Fixture().use { f ->
            CoinGrades9286.owePath(mint, 100L); CoinGrades9286.owePath(mint, 200L)
            f.refresh(); f.reopen(); f.resetProcessCounters()
            assertEquals("unknown", status()["pending"])
            f.refresh()
            assertEquals("0", status()["queued"])
            assertEquals("2", status()["pending"])
        }
    }

    @Test fun failedCountReadReplacesAPreviousZeroWithUnknownAndCanRecover() {
        Fixture().use { f ->
            f.refresh(); assertEquals("0", status()["pending"])
            f.failReads.set(true); f.refresh()
            assertEquals("unknown", status()["pending"])
            assertEquals("unknown", status()["pendingSampleCount"])
            assertEquals("UNAVAILABLE", status()["pendingState"])
            f.failReads.set(false); f.refresh()
            assertEquals("0", status()["pending"])
        }
    }

    @Test fun completedAndNoTapeRowsLeavePendingWithoutBeingReenrolledByADuplicate() {
        Fixture().use { f ->
            CoinGrades9286.owePath(mint, 100L); CoinGrades9286.owePath(mint, 200L)
            CoinGrades9286.owePath(mint, 300L)
            CoinGrades9286.settlePath(mint, 100L, "{\"retained\":true}")
            CoinGrades9286.settlePath(mint, 200L, "")
            CoinGrades9286.owePath(mint, 100L); CoinGrades9286.owePath(mint, 200L)
            f.refresh(); assertEquals("1", status()["pending"])
            assertEquals(listOf(mint to 300L), CoinGrades9286.pendingPaths(300L))
            val text = StringWriter()
            text.buffered().use { CoinGrades9286.exportPaths(it) }
            assertEquals("{\"retained\":true}\n", text.toString())
            CoinGrades9286.settlePath(mint, 300L, "")
            assertEquals("unknown", status()["pending"])
            f.refresh(); assertEquals("0", status()["pending"])
        }
    }

    @Test fun cappedCountIsAnExplicitLowerBoundFromThePendingIndex() {
        Fixture().use { f ->
            f.seed(20_000); f.refresh()
            assertEquals("20000", status()["pending"])
            assertEquals("EXACT", status()["pendingState"])
            f.seed(17, 20_000); f.refresh()
            assertEquals(">=20001", status()["pending"])
            assertEquals("LOWER_BOUND", status()["pendingState"])
            assertEquals(0, f.stringReads.get())
            val (sql, args) = requireNotNull(f.lastCountQuery)
            val plan = f.query("EXPLAIN QUERY PLAN $sql", args)
            assertTrue("bounded count walks the existing pending index", plan.any { it.toString().contains("path_pending") })
        }
    }

    @Test fun memoryFallbackAndDurableWorkHaveSeparateCountsAndUnchangedDraining() {
        Fixture().use { f ->
            f.memoryMode(); TruePathLabel9264.queue9266(mint, 100L)
            TruePathLabel9264.queue9266(mint, 100L)
            f.durableMode(); TruePathLabel9264.queue9266(otherMint, 100L)
            f.refresh()
            assertEquals("1", status()["pending"])
            assertEquals("1", status()["memoryPending"])
            var readMint = ""
            TruePathLabel9264.drain9266(4_000_000L, { m, _, _ -> readMint = m; null }) { fail("no tape must not invent a line") }
            assertEquals(mint, readMint)
            assertEquals("0", status()["memoryPending"])
            assertEquals("1", status()["pending"])
        }
    }

    @Test fun committedInsertCannotPublishOldZeroBeforeTheWriterReturns() {
        Fixture().use { f ->
            f.refresh()
            val committed = CountDownLatch(1); val release = f.release()
            f.afterWrite = { sql -> if (sql.startsWith("INSERT OR IGNORE INTO path_due")) {
                committed.countDown(); check(release.await(10, TimeUnit.SECONDS))
            } }
            val writer = f.callers.submit { CoinGrades9286.owePath(mint, 100L) }
            assertTrue(committed.await(5, TimeUnit.SECONDS))
            assertEquals(1L, (f.query("SELECT COUNT(*) FROM path_due").single().single() as Number).toLong())
            assertEquals("unknown", status()["pending"])
            assertEquals("DIRTY", status()["pendingState"])
            f.refresh() // A read during the open writer window cannot certify itself as current.
            assertEquals("unknown", status()["pending"])
            release.countDown(); writer.get(5, TimeUnit.SECONDS)
            assertEquals("unknown", status()["pending"])
            f.refresh(); assertEquals("1", status()["pending"])
        }
    }

    @Test fun aWriteOverlappingAnOlderSampleCannotRestoreItsZero() {
        Fixture().use { f ->
            val sampled = CountDownLatch(1); val release = f.release()
            f.afterQuery = { sql -> if (sql.startsWith("SELECT COUNT(*)")) {
                sampled.countDown(); check(release.await(10, TimeUnit.SECONDS))
            } }
            val reader = f.callers.submit { f.refresh() }
            assertTrue(sampled.await(5, TimeUnit.SECONDS))
            CoinGrades9286.owePath(mint, 100L)
            release.countDown(); reader.get(5, TimeUnit.SECONDS)
            assertEquals("0", status()["pendingSampleCount"])
            assertEquals("unknown", status()["pending"])
            assertEquals("DIRTY", status()["pendingState"])
            f.afterQuery = null; f.refresh(); assertEquals("1", status()["pending"])
        }
    }

    @Test fun anUnsuccessfulWriteAlsoInvalidatesACachedZero() {
        Fixture().use { f ->
            f.refresh(); f.failWrites.set(true)
            try { CoinGrades9286.owePath(mint, 100L); fail("write must fail") } catch (_: java.sql.SQLException) {}
            assertEquals("unknown", status()["pending"])
            assertEquals("DIRTY", status()["pendingState"])
            f.failWrites.set(false); f.refresh(); assertEquals("0", status()["pending"])
        }
    }

    @Test fun statusDoesNotReadStorageOrWaitForABlockedSample() {
        Fixture().use { f ->
            f.refresh()
            val entered = CountDownLatch(1); val release = f.release()
            f.afterQuery = { entered.countDown(); check(release.await(10, TimeUnit.SECONDS)) }
            val reader = f.callers.submit { f.refresh() }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val before = f.queries.get()
            f.callers.submit { repeat(100) { assertEquals("0", status()["pending"]) } }.get(2, TimeUnit.SECONDS)
            assertEquals(before, f.queries.get())
            release.countDown(); reader.get(5, TimeUnit.SECONDS)
        }
    }

    @Test fun expiredOrFutureSamplesNeverClaimACurrentEmptyQueue() {
        Fixture().use { f ->
            f.refresh(); val count = f.sampleCount(); val now = System.currentTimeMillis()
            for (started in listOf(now - 120_001L, now + 120_000L)) {
                f.clearSample(started, started, count, "EXACT")
                assertEquals("unknown", status()["pending"])
                assertEquals("STALE", status()["pendingState"])
                assertEquals("0", status()["pendingSampleCount"])
            }
        }
    }

    @Test fun existingWorkerRefreshesAtStartupAndAfterAFailedDrain() {
        Fixture().use { f ->
            val later = System.currentTimeMillis() + 3_600_000L
            CoinGrades9286.owePath(mint, later)
            val worker = f.startWorker()
            await("boot samples retained work before the first one-minute sleep") { status()["pending"] == "1" }
            CoinGrades9286.owePath(otherMint, later)
            val failed = AtomicBoolean()
            f.afterQuery = { sql -> if (sql.startsWith("SELECT mint,at_ms") && failed.compareAndSet(false, true)) {
                throw java.sql.SQLException("injected drain failure")
            } }
            worker.interrupt() // Wake the existing sleep, with no second worker or production test hook.
            await("finally samples even when draining throws") { failed.get() && status()["pending"] == "2" }
            assertEquals("1", status()["dropped"])
        }
    }
}
