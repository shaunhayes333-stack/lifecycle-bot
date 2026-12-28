package com.lifecyclebot.engine

import com.lifecyclebot.ui.KeyCardRead
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class KeyCardReadTest {
    @Test fun slowStoreCannotBlockUiOrOverwriteAnEditThenClear() = runBlocking {
        val ui = Thread.currentThread()
        val gate = KeyCardRead()
        val started = CompletableDeferred<Thread>()
        val release = CountDownLatch(1)
        val written = mutableListOf<Pair<Int, String>>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.populate({
                started.complete(Thread.currentThread())
                check(release.await(10, TimeUnit.SECONDS))
                listOf("A", "B", "", "D")
            }, { true }, listOf(1, 2, 3, 4)) { id, value ->
                assertSame(ui, Thread.currentThread())
                written.add(id to value)
            }
        }
        try {
            assertNotSame(ui, withTimeout(5000) { started.await() })
            gate.markEdited(2)
            gate.markEdited(2)
            assertTrue(written.isEmpty())
        } finally { release.countDown() }
        job.join()
        assertEquals(listOf(1 to "A", 4 to "D"), written)
    }

    @Test fun destroyedOrIncompleteDoesNotRender() = runBlocking {
        KeyCardRead().populate({ listOf("A") }, { false }, listOf(1)) { _, _ -> fail() }
        KeyCardRead().populate({ listOf("A") }, { true }, listOf(1, 2)) { _, _ -> fail() }
    }

    @Test fun cancelledReadCannotWriteToOldViews() = runBlocking {
        val start = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            KeyCardRead().populate({
                start.complete(Unit)
                check(release.await(10, TimeUnit.SECONDS))
                listOf("A")
            }, { true }, listOf(1)) { _, _ -> fail() }
        }
        try { withTimeout(5000) { start.await() } } finally { job.cancel(); release.countDown() }
        job.join()
        assertTrue(job.isCancelled)
    }

    @Test fun startupReadsStayInsideLifecycleBoundRequest() {
        val body = File("src/main/kotlin/com/lifecyclebot/ui/DataKeysCard7962.kt").readText()
            .substringAfter("fun bind(").substringBefore("fun save(")
        val read = body.substringAfter("read = {", "").substringBefore("active = {")
        for (key in listOf("marketDataKeys7958(", "current()", "pumpFunApiKey8713(", "heliusDailyCredits8731(")) {
            assertTrue(read.contains(key))
            assertFalse(body.substringBefore("read = {").contains(key))
        }
        for (part in listOf("a.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED)", "request.markEdited(id)", "removeTextChangedListener",
            "!a.isFinishing && !a.isDestroyed", "it.text.isNullOrEmpty() && !it.hasFocus()")) assertTrue(body.contains(part))
    }
}
