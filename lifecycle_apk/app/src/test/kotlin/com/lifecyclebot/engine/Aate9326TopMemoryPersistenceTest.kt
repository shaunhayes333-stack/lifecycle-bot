package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TopMemory9031
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Complete actual memory owner. Only the learning-store/worker boundary is controlled. */
class Aate9326TopMemoryPersistenceTest {
    private class Store : TopMemory9031.Store9326 {
        var available = true
        var unreadable = false
        var readThrows = false
        var durable: String? = null
        var now = 1_000_000L
        var reads = 0
        var starts = 0
        var writes = 0
        var commit = true
        val queue = ArrayDeque<Runnable>()
        val committed = ArrayList<String>()
        var onRead: (() -> Unit)? = null
        var onSave: ((String) -> Unit)? = null
        var onStart: ((Runnable) -> Unit)? = null
        override fun ready() = available
        override fun clockMs() = now
        override fun load(): String? {
            reads++
            onRead?.invoke()
            if (readThrows) throw IOException("read failed")
            return if (unreadable) null else durable
        }
        override fun readFailed() = unreadable
        override fun save(text: String): Boolean {
            writes++
            onSave?.invoke(text)
            if (!commit) return false
            durable = text
            committed.add(text)
            return true
        }
        override fun start(task: Runnable) {
            starts++
            onStart?.let { it(task); return }
            queue.addLast(task)
        }
        fun drain() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }

    private lateinit var store: Store
    private fun book(mint: String = "Saved", p1: Double = 100.0, p2: Double = 90.0) =
        "$mint,1,$p1,$p2,100000.0,90000.0"

    @Before fun before() {
        TopMemory9031.resetForTest9031()
        store = Store()
        TopMemory9031.store9326 = store
    }

    @After fun after() {
        store.drain()
        TopMemory9031.resetForTest9031()
    }

    @Suppress("UNCHECKED_CAST")
    private fun snapshot(): String {
        val f = TopMemory9031.javaClass.getDeclaredField("tops").apply { isAccessible = true }
        val rows = f.get(TopMemory9031) as Map<String, TopMemory9031.Top9031>
        return synchronized(rows) { TopMemory9031.encode9031(rows) }
    }

    private fun note(mint: String, p: Double, cap: Double) = TopMemory9031.note9031(mint, p, cap, store.now)
    private fun state() = TopMemory9031.line9031()

    @Test fun readExceptionCannotDeclareLoadedOrReplaceThePriorBookAndCanRetry() {
        val original = book()
        store.durable = original
        store.readThrows = true
        note("Fresh", 2.0, 2_000.0)
        assertTrue(state(), state().contains("loaded=false"))
        assertTrue(state().contains("restoreFailure=READ_FAILED"))
        assertEquals(0, store.starts)
        assertEquals(original, store.durable)
        store.readThrows = false
        store.now += 5_000L
        assertTrue(TopMemory9031.dead9031("Saved", 10.0, 10_000.0, 5.0))
        note("Fresh", 3.0, 3_000.0)
        store.drain()
        assertTrue(store.durable!!.contains(original))
        assertTrue(store.durable!!.contains("Fresh,"))
    }

    @Test fun aNullReadMarkedFailedIsNotAnEmptySuccessfulRestore() {
        store.durable = book()
        store.unreadable = true
        note("Fresh", 1.0, 1_000.0)
        assertTrue(state().contains("loaded=false"))
        assertEquals(0, store.starts)
        store.unreadable = false
        store.now += 5_000L
        assertTrue(TopMemory9031.dead9031("Saved", 10.0, 10_000.0, 5.0))
        assertTrue(snapshot().contains("Fresh,"))
    }

    @Test fun malformedBookNeverPublishesItsValidPrefixOrOverwritesSourceBytes() {
        val invalid = listOf("broken", book() + ";bad", book() + ";" + book(), " ",
            "Bad,-1,1.0,0.0,1.0,0.0", "Bad,1,1.0,Infinity,1.0,0.0", "Bad,1,1.0,0.0,1.0,NaN")
        for (raw in invalid) {
            store.durable = raw
            note("Fresh", 2.0, 2_000.0)
            assertTrue(raw, state().contains("loaded=false"))
            assertTrue(state().contains("restoreFailure=INVALID_BOOK"))
            assertFalse(snapshot().contains("Saved,"))
            assertEquals(raw, store.durable)
            assertEquals(0, store.writes)
            store.now += 5_000L
        }
        store.durable = book()
        assertTrue(TopMemory9031.dead9031("Saved", 10.0, 10_000.0, 5.0))
    }

    @Test fun genuineMissingOrEmptyBookCanRestoreAndCheckpoint() {
        for (empty in listOf<String?>(null, "")) {
            TopMemory9031.resetForTest9031()
            TopMemory9031.store9326 = store
            store.durable = empty
            note("Fresh", 1.0, 1_000.0)
            store.drain()
            assertTrue(state().contains("loaded=true"))
            assertTrue(store.durable!!.startsWith("Fresh,"))
            assertTrue(state().contains("dirty=false"))
        }
    }

    @Test fun completeMaximumBookRestoresExactlyAndAnExtraRowRemainsUnread() {
        val raw = (0 until TopMemory9031.MAX_9031).joinToString(";") { book("Mint$it", it + 2.0, it + 1.0) }
        store.durable = raw
        TopMemory9031.dead9031("absent", 1.0, 1.0, 5.0)
        assertEquals(raw, snapshot())
        assertEquals(0, store.writes)
        TopMemory9031.resetForTest9031()
        TopMemory9031.store9326 = store
        store.durable = raw + ";" + book("overflow")
        TopMemory9031.dead9031("absent", 1.0, 1.0, 5.0)
        assertTrue(state().contains("loaded=false"))
        assertEquals("", snapshot())
        assertEquals(raw + ";" + book("overflow"), store.durable)
    }

    @Test fun preReadyHighsAndStoredConfirmedHighsBothSurviveWithoutInventingConfirmation() {
        store.available = false
        note("Shared", 150.0, 150_000.0)
        note("Fresh", 300.0, 300_000.0)
        store.now += 60_000L
        note("Fresh", 250.0, 250_000.0)
        store.durable = book("Shared") + ";" + book("Single", 200.0, 0.0).replace("90000.0", "0.0")
        note("Single", 200.0, 100_000.0)
        store.available = true
        assertTrue(TopMemory9031.dead9031("Shared", 10.0, 10_000.0, 5.0))
        assertTrue(TopMemory9031.dead9031("Fresh", 10.0, 10_000.0, 5.0))
        assertFalse("separate summaries do not prove distinct minutes", TopMemory9031.dead9031("Single", 1.0, 1.0, 5.0))
        val rows = TopMemory9031.decode9031(snapshot())
        assertEquals(150.0, rows.getValue("Shared").p1, 0.0)
        assertEquals(90.0, rows.getValue("Shared").p2, 0.0)
        assertEquals(250.0, rows.getValue("Fresh").p2, 0.0)
    }

    @Test fun refusedVerifiedWriteKeepsDirtyAndPriorBytesThenRetriesTheSameBook() {
        val original = book()
        store.durable = original
        store.commit = false
        note("Fresh", 2.0, 2_000.0)
        store.drain()
        assertTrue(state().contains("dirty=true"))
        assertEquals(original, store.durable)
        note("Fresh", 2.0, 2_000.0)
        assertEquals(1, store.starts)
        store.now += 5_000L
        store.commit = true
        note("Fresh", 2.0, 2_000.0)
        store.drain()
        assertEquals(2, store.writes)
        assertTrue(state().contains("dirty=false"))
        assertTrue(store.durable!!.contains(original))
        assertTrue(store.durable!!.contains("Fresh,"))
    }

    @Test fun writerExceptionAndEnqueueThenThrowRetainDirtyAndCannotRunAnOrphan() {
        store.durable = book()
        store.onStart = { task -> store.queue.add(task); throw IOException("start failed") }
        note("Fresh", 2.0, 2_000.0)
        assertTrue(state().contains("dirty=true"))
        assertTrue(state().contains("saving=false"))
        store.drain()
        assertEquals(0, store.writes)
        store.onStart = null
        store.now += 5_000L
        store.onSave = { throw IOException("write failed") }
        note("Fresh", 2.0, 2_000.0)
        store.drain()
        assertEquals(book(), store.durable)
        assertTrue(state().contains("dirty=true"))
        store.onSave = null
        store.now += 5_000L
        note("Fresh", 2.0, 2_000.0)
        store.drain()
        assertTrue(store.durable!!.contains("Fresh,"))
        assertTrue(state().contains("dirty=false"))
    }

    @Test fun newerObservationDuringWriteIsNotAcknowledgedByTheOlderRevision() {
        store.durable = book()
        note("Fresh", 2.0, 2_000.0)
        store.onSave = {
            store.onSave = null
            store.now += 60_000L
            note("Fresh", 3.0, 3_000.0)
        }
        store.drain()
        assertTrue(state().contains("dirty=true"))
        assertEquals(2.0, TopMemory9031.decode9031(store.durable).getValue("Fresh").p1, 0.0)
        assertEquals(1, store.starts)
        store.now += TopMemory9031.SAVE_GAP_MS_9031
        note("Fresh", 3.0, 3_000.0)
        store.drain()
        assertEquals(3.0, TopMemory9031.decode9031(store.durable).getValue("Fresh").p1, 0.0)
        assertTrue(state().contains("dirty=false"))
        assertEquals(2, store.committed.size)
    }

    @Test fun blockedReadDoesNotHoldTheLiveBookAndConcurrentObservationIsMerged() {
        store.durable = book()
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val noted = CountDownLatch(1)
        store.onRead = { entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) }
        val reader = Thread { TopMemory9031.dead9031("Saved", 10.0, 10_000.0, 5.0) }
        val writer = Thread { try { note("Fresh", 2.0, 2_000.0) } finally { noted.countDown() } }
        var beforeRelease = false
        try {
            reader.start()
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            writer.start()
            beforeRelease = noted.await(1, TimeUnit.SECONDS)
        } finally { release.countDown(); reader.join(2_000L); writer.join(2_000L) }
        assertFalse(reader.isAlive); assertFalse(writer.isAlive)
        assertTrue("accepted observation must not wait on storage read", beforeRelease)
        assertTrue(snapshot().contains("Saved,")); assertTrue(snapshot().contains("Fresh,"))
    }

    @Test fun submitThrowAfterWorkerStartsCannotReleaseItsRunningSaveClaim() {
        store.durable = book()
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        var worker: Thread? = null
        store.onSave = { entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) }
        store.onStart = { task ->
            worker = Thread(task).also { it.start() }
            check(entered.await(2, TimeUnit.SECONDS))
            throw IOException("start callback threw after the worker claimed its task")
        }
        try {
            note("Fresh", 2.0, 2_000.0)
            assertTrue(state().contains("saving=true"))
            store.now += 60_000L
            note("Fresh", 3.0, 3_000.0)
            assertEquals(1, store.starts)
        } finally { release.countDown(); worker?.join(2_000L) }
        assertFalse(worker!!.isAlive)
        assertTrue(state().contains("dirty=true"))
        assertTrue(state().contains("saving=false"))
        store.onSave = null; store.onStart = null
        store.now += TopMemory9031.SAVE_GAP_MS_9031
        note("Fresh", 3.0, 3_000.0)
        store.drain()
        assertEquals(3.0, TopMemory9031.decode9031(store.durable).getValue("Fresh").p1, 0.0)
    }
}
