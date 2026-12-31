package com.lifecyclebot.engine

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.truth.CoinGrades9286
import java.nio.file.Files
import java.sql.DriverManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.stubbing.Answer

/** Complete production writer/publication owner; Android database/context ports use real SQLite JDBC. */
class Aate9320CoinGradePersistenceTest {
    private val owner = CoinGrades9286::class.java
    private fun field(type: Class<*>, name: String) = type.getDeclaredField(name).apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST") private fun <T> read(type: Class<*>, name: String): T = field(type, name).get(null) as T
    private fun write(type: Class<*>, name: String, value: Any?) = field(type, name).set(null, value)
    private fun waitFor(message: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition() && System.nanoTime() < end) Thread.sleep(5)
        assertTrue(message, condition())
    }
    private fun event(id: String, kind: String = "OBSERVATION", at: Long = 100L, observed: Long = at,
                      net: Double? = null, payload: String = "{}") = CoinGrades9286.Event(
        CoinGrades9286.Key("Fixture9320pump", "PAPER", "CORE", "SETUP9320"), at, kind, id, observed, payload, net)
    private class StopFixtureWorker : Error()

    private inner class Fixture : AutoCloseable {
        val dir = Files.createTempDirectory("coin-grade-9320-").toFile()
        val callers = Executors.newCachedThreadPool()
        private val sqlLock = ReentrantLock()
        private val db = DriverManager.getConnection("jdbc:sqlite:${dir.resolve("coin.db")}")
        private var transactionSuccessful = false
        private val stop = AtomicBoolean()
        private val worker = AtomicReference<Thread?>()
        val ioThreads = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val ioCalls = AtomicInteger()
        @Volatile var beforeSql: ((String) -> Unit)? = null
        private val releases = mutableListOf<CountDownLatch>()
        private val app = AATEApp::class.java
        private val oldContext = read<Context?>(app, "_appCtx")
        private val started = read<AtomicBoolean>(owner, "started")
        private val queue = read<Any>(owner, "queue")
        private val oldWriter = runCatching { read<Thread?>(owner, "writer9320") }.getOrNull()
        private val oldStatus = runCatching { read<String>(owner, "storeIdentity9320") }.getOrNull()
        private val delegates = listOf("store\$delegate", "storeIdentity\$delegate").map { name ->
            val value = read<Any>(owner, name)
            Triple(value, field(value.javaClass, "_value"), field(value.javaClass, "_value").get(value))
        }
        private val initializers = delegates.map { (delegate, _, _) ->
            val slot = field(delegate.javaClass, "initializer")
            Triple(delegate, slot, slot.get(delegate))
        }
        @Suppress("UNCHECKED_CAST") private val cache = read<MutableMap<Any, Any>>(owner, "reads")
        private val oldCache = synchronized(cache) { cache.toMap() }
        private val context = mock(Context::class.java, Answer { call -> when (call.method.name) {
            "getFilesDir", "getCacheDir" -> dir
            "getApplicationContext" -> call.mock
            else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
        } })
        private fun enterSql(sql: String) {
            if (Thread.currentThread().name == "coin-grade-writer") {
                worker.compareAndSet(null, Thread.currentThread())
                if (stop.get()) throw StopFixtureWorker()
            }
            ioCalls.incrementAndGet(); ioThreads.add(Thread.currentThread().name)
            beforeSql?.invoke(sql)
        }
        private val database = mock(SQLiteDatabase::class.java, Answer { call -> when (call.method.name) {
            "beginTransaction" -> { sqlLock.lock(); db.autoCommit = false; transactionSuccessful = false; null }
            "setTransactionSuccessful" -> { transactionSuccessful = true; null }
            "endTransaction" -> {
                try { if (transactionSuccessful) db.commit() else db.rollback(); db.autoCommit = true }
                finally { sqlLock.unlock() }; null
            }
            "execSQL" -> {
                val sql = call.arguments[0] as String
                enterSql(sql)
                val args = (call.arguments.getOrNull(1) as? Array<*>)?.toList().orEmpty()
                sqlLock.lock()
                try { db.prepareStatement(sql).use { p -> args.forEachIndexed { n,v -> p.setObject(n+1,v) }; p.executeUpdate() } }
                finally { sqlLock.unlock() }; null
            }
            "rawQuery" -> {
                val sql = call.arguments[0] as String
                enterSql(sql)
                val rows = query(sql, (call.arguments.getOrNull(1) as? Array<*>)?.toList().orEmpty())
                var index = -1
                mock(Cursor::class.java, Answer { c -> when (c.method.name) {
                    "moveToFirst" -> { index = 0; rows.isNotEmpty() }
                    "moveToNext" -> { index++; index < rows.size }
                    "getString" -> rows[index][c.arguments[0] as Int]?.toString()
                    "getLong" -> (rows[index][c.arguments[0] as Int] as Number).toLong()
                    "getInt" -> (rows[index][c.arguments[0] as Int] as Number).toInt()
                    "getDouble" -> (rows[index][c.arguments[0] as Int] as Number).toDouble()
                    "isNull" -> rows[index][c.arguments[0] as Int] == null
                    else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(c)
                } })
            }
            else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
        } })
        private val helper = mock(Class.forName("com.lifecyclebot.engine.truth.CoinGrades9286\$Store")
            .asSubclass(SQLiteOpenHelper::class.java), Answer { call -> when (call.method.name) {
                "getReadableDatabase", "getWritableDatabase" -> database
                "onCreate" -> call.callRealMethod()
                else -> org.mockito.Answers.RETURNS_DEFAULTS.answer(call)
            } })
        init {
            check(!started.get() && oldWriter?.isAlive != true) { "fixture requires an idle grade owner" }
            helper.onCreate(database)
            delegates[0].second.set(delegates[0].first, helper)
            synchronized(cache) { cache.clear() }
            write(app, "_appCtx", context)
            ioCalls.set(0); ioThreads.clear()
        }
        fun latch() = CountDownLatch(1).also { releases.add(it) }
        fun query(sql: String, args: List<Any?> = emptyList()): List<List<Any?>> {
            sqlLock.lock()
            try { return db.prepareStatement(sql).use { p ->
                args.forEachIndexed { n,v -> p.setObject(n+1,v) }
                p.executeQuery().use { rows -> buildList { while (rows.next()) add((1..rows.metaData.columnCount).map { rows.getObject(it) }) } }
            } } finally { sqlLock.unlock() }
        }
        fun put(e: CoinGrades9286.Event) {
            queue.javaClass.methods.single { it.name == "put" && it.parameterCount == 1 }.invoke(queue, e)
        }
        fun fence(): CountDownLatch = CountDownLatch(1).also { put(event("fence").copy(fence=it)) }
        fun settled() { assertTrue("writer commits and processes before ACK", fence().await(5, TimeUnit.SECONDS)) }
        fun writer(): Thread = worker.get() ?: error("writer has not reached storage")
        override fun close() {
            releases.forEach { it.countDown() }; beforeSql = null
            callers.shutdown(); check(callers.awaitTermination(10, TimeUnit.SECONDS))
            if (started.get()) {
                settled()
                stop.set(true)
                val t = writer()
                t.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, e -> if (e !is StopFixtureWorker) throw AssertionError(e) }
                put(event("fixture-stop"))
                t.join(5_000); check(!t.isAlive) { "fixture worker escaped" }
            }
            started.set(false)
            runCatching { write(owner, "writer9320", oldWriter) }
            if (oldStatus != null) write(owner, "storeIdentity9320", oldStatus)
            synchronized(cache) { cache.clear(); cache.putAll(oldCache) }
            delegates.forEach { (delegate, slot, old) -> slot.set(delegate, old) }
            initializers.forEach { (delegate, slot, old) -> slot.set(delegate, old) }
            write(app, "_appCtx", oldContext)
            db.close(); dir.deleteRecursively()
        }
    }

    @Test fun duplicate_finalized_publication_uses_the_sqlite_accepted_economics_and_clocks() {
        Fixture().use { f ->
            val original = event("position", "FINALIZED", net=5688.0, observed=200L,
                payload=JSONObject().put("economicEventId","receipt").put("exitReason","RUNNER").put("net",5688.0).toString())
            CoinGrades9286.note(original); f.settled()
            CoinGrades9286.note(original.copy(at=110L, observed=400L, net=-99.0, payload="{\"net\":-99}")); f.settled()
            val accepted = CoinGrades9286.prior(original.key, 1_000L)!!
            assertEquals(5688.0, accepted.net!!, 0.0)
            assertEquals(100L, accepted.at); assertEquals(200L, accepted.observed)
            assertEquals(5688.0, JSONObject(accepted.payload).getDouble("net"), 0.0)
            assertEquals(1, f.query("SELECT managed_net FROM coin_events WHERE kind='FINALIZED'").size)
        }
    }
    @Test fun recovered_close_rejected_by_finalized_sqlite_never_overwrites_the_accepted_ram_row() {
        Fixture().use { f ->
            val original = event("position", "FINALIZED", net=5688.0, observed=200L, payload="{\"net\":5688}")
            CoinGrades9286.note(original); f.settled()
            CoinGrades9286.note(original.copy(kind="RECOVERED_CLOSE", observed=900L, net=-99.0, payload="{\"net\":-99}"))
            f.settled()
            val accepted = CoinGrades9286.prior(original.key, 1_000L)!!
            assertEquals("FINALIZED", accepted.kind); assertEquals(200L, accepted.observed)
            assertEquals(5688.0, accepted.net!!, 0.0)
            assertEquals(1L, (f.query("SELECT COUNT(*) FROM coin_events").single().single() as Number).toLong())
            assertTrue(f.query("SELECT * FROM coin_events WHERE kind='RECOVERED_CLOSE'").isEmpty())
        }
    }

    @Test fun exact_receipt_can_restore_trigger_without_replacing_the_accepted_return() {
        Fixture().use { f ->
            val original = event("position", "FINALIZED", net=500.0, observed=200L,
                payload="{\"economicEventId\":\"receipt\",\"exitReason\":\"HARD_STOP\",\"net\":500}")
            CoinGrades9286.note(original); f.settled()
            CoinGrades9286.note(original.copy(observed=300L, net=-10.0,
                payload="{\"economicEventId\":\"receipt\",\"exitReason\":\"ACTUAL_TRIGGER_9320\",\"net\":-10}")); f.settled()
            val accepted = CoinGrades9286.prior(original.key, 1_000L)!!
            assertEquals(500.0, accepted.net!!, 0.0); assertEquals(200L, accepted.observed)
            assertEquals("ACTUAL_TRIGGER_9320", JSONObject(accepted.payload).getString("exitReason"))
            assertEquals(500.0, JSONObject(accepted.payload).getDouble("net"), 0.0)
        }
    }
    @Test fun saturated_queue_keeps_all_events_and_runs_heard_and_decision_processing_only_on_writer() {
        Fixture().use { f ->
            val entered = f.latch(); val release = f.latch(); val once = AtomicBoolean()
            val heardReads = AtomicInteger(); val decisionReads = AtomicInteger()
            // V5.0.9968: since 5.0.9961 (R621) a coin with no settled lot is never asked for one, so this coin has one.
            CoinGrades9286.note(event("settled", "FINALIZED", at=50L, observed=50L, net=1.0, payload="{\"net\":1}")); f.settled()
            f.beforeSql = { sql ->
                if (sql.startsWith("INSERT OR IGNORE INTO coin_events") && once.compareAndSet(false,true)) {
                    entered.countDown(); check(release.await(10, TimeUnit.SECONDS))
                }
                if (sql.startsWith("SELECT mode,lane,setup")) heardReads.incrementAndGet()
                if (sql.startsWith("SELECT at_ms,observed_ms,managed_net")) decisionReads.incrementAndGet()
            }
            CoinGrades9286.note(event("blocked")); assertTrue(entered.await(5, TimeUnit.SECONDS))
            repeat(2048) { CoinGrades9286.note(event("queued-$it")) }
            val heard = f.callers.submit { CoinGrades9286.note(event("heard", "HEARD")) }
            val decision = f.callers.submit { CoinGrades9286.note(event("decision", "DECISION")) }
            try {
                waitFor("both saturated producers wait", { CoinGrades9286.storeStatus().contains("producerWaiting=2") })
                assertFalse(heard.isDone); assertFalse(decision.isDone)
                assertEquals(setOf("coin-grade-writer"), f.ioThreads.toSet())
            } finally { release.countDown() }
            heard.get(5, TimeUnit.SECONDS); decision.get(5, TimeUnit.SECONDS); f.settled()
            assertEquals(2052L, (f.query("SELECT COUNT(*) FROM coin_events").single().single() as Number).toLong())
            assertEquals(1, heardReads.get()); assertEquals(1, decisionReads.get())
            assertEquals(setOf("coin-grade-writer"), f.ioThreads.toSet())
        }
    }
    @Test fun failed_write_and_worker_interrupt_never_acknowledge_or_drop_the_retained_batch() {
        Fixture().use { f ->
            val failed = f.latch(); val fail = AtomicBoolean(true)
            f.beforeSql = { sql -> if (sql.startsWith("INSERT OR IGNORE INTO coin_events") && fail.get()) {
                failed.countDown(); throw java.sql.SQLException("controlled unavailable storage")
            } }
            CoinGrades9286.note(event("retain", "FINALIZED", net=500.0, observed=200L))
            val fence = f.fence()
            assertTrue(failed.await(5, TimeUnit.SECONDS)); assertEquals(1L, fence.count)
            assertTrue(f.query("SELECT * FROM coin_events").isEmpty())
            fail.set(false); f.writer().interrupt()
            assertTrue(fence.await(5, TimeUnit.SECONDS))
            assertEquals(1, f.query("SELECT * FROM coin_events").size)
            assertEquals(500.0, CoinGrades9286.prior(event("retain").key, 1_000L)!!.net!!, 0.0)
        }
    }
    @Test fun reentrant_writer_work_cannot_wait_behind_its_own_full_queue() {
        Fixture().use { f ->
            val entered = f.latch(); val release = f.latch(); val reentered = f.latch(); val once = AtomicBoolean()
            // V5.0.9970: since 5.0.9961 (R621) a coin with no settled lot is never asked for one, so this coin has one.
            CoinGrades9286.note(event("settled", "FINALIZED", at=50L, observed=50L, net=1.0, payload="{\"net\":1}")); f.settled()
            f.beforeSql = { sql -> if (sql.startsWith("SELECT mode,lane,setup") && once.compareAndSet(false,true)) {
                entered.countDown(); check(release.await(10, TimeUnit.SECONDS))
                CoinGrades9286.note(event("derived-on-writer")); reentered.countDown()
            } }
            CoinGrades9286.note(event("heard", "HEARD")); assertTrue(entered.await(5, TimeUnit.SECONDS))
            repeat(2048) { CoinGrades9286.note(event("queued-$it")) }
            release.countDown(); assertTrue(reentered.await(5, TimeUnit.SECONDS)); f.settled()
            assertEquals(2051L, (f.query("SELECT COUNT(*) FROM coin_events").single().single() as Number).toLong())
            assertEquals(setOf("coin-grade-writer"), f.ioThreads.toSet())
        }
    }
    /** V5.0.9817 (R275): the report Save exports rows by change number, so a new row and a row that gains its exit both move up. */
    @Test fun every_new_row_and_every_settled_row_takes_the_next_change_number_9817() {
        Fixture().use { f ->
            CoinGrades9286.note(event("a")); CoinGrades9286.note(event("b")); f.settled()
            val first = f.query("SELECT event_id,changed_seq FROM coin_events ORDER BY changed_seq")
            assertEquals(listOf("a", "b"), first.map { it[0] })
            val a = (first[0][1] as Number).toLong(); val b = (first[1][1] as Number).toLong()
            assertTrue(a > 0L && b > a)
            CoinGrades9286.note(event("a", net = 12.0, observed = 300L)); f.settled()
            val settled = (f.query("SELECT changed_seq FROM coin_events WHERE event_id='a'").single().single() as Number).toLong()
            assertTrue("a row that gains its exit leaves in the next Save", settled > b)
            CoinGrades9286.note(event("b")); f.settled()
            assertEquals("a repeat that changes nothing keeps its number", b,
                (f.query("SELECT changed_seq FROM coin_events WHERE event_id='b'").single().single() as Number).toLong())
        }
    }
    @Test fun cold_status_reads_never_initialize_sqlite_on_the_report_caller() {
        Fixture().use { f ->
            CoinGrades9286.storeStatus()
            assertEquals(0, f.ioCalls.get())
        }
    }
}
