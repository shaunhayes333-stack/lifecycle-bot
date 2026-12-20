package com.lifecyclebot.engine

import android.content.Context
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.*
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.math.BigInteger
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Actual lifecycle owner and real JSON/files; only Android context and an injected failing stream are substituted. */
class Aate9317LifecyclePersistenceTest {
    private lateinit var dir: File
    private lateinit var context: Context
    private val mint = "HZaqG2tQp82rWueMWVAAvsVdHZh1GUXzbKFqBAdLpump"
    private val workers = Executors.newCachedThreadPool()
    private val releases = mutableListOf<CountDownLatch>()

    private fun field(name: String) = TokenLifecycleTracker::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun job(): Job? = field("persistJob").get(null) as? Job
    private fun context(value: Context?) { field("appCtx").set(null, value) }
    private fun writeNow() = TokenLifecycleTracker::class.java.getDeclaredMethod("saveToDisk").apply { isAccessible = true }
        .invoke(TokenLifecycleTracker)
    private fun restoreNow() = TokenLifecycleTracker::class.java.getDeclaredMethod("restoreFromDisk").apply { isAccessible = true }
        .invoke(TokenLifecycleTracker)
    private fun target() = File(dir, "token_lifecycle.json")
    private fun saved(): JSONObject = JSONArray(target().readText()).let { rows ->
        (0 until rows.length()).map { rows.getJSONObject(it) }.single { it.getString("mint") == mint }
    }
    private fun release() = CountDownLatch(1).also { releases += it }
    private fun await(latch: CountDownLatch, label: String, seconds: Long = 9L) {
        assertTrue(label, latch.await(seconds, TimeUnit.SECONDS))
    }
    private fun eventually(label: String, seconds: Long = 9L, predicate: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (System.nanoTime() < until) {
            if (predicate()) return
            Thread.sleep(10)
        }
        assertTrue(label, predicate())
    }

    @Before fun setup() {
        job()?.let { runBlocking { it.cancelAndJoin() } }
        context(null)
        TokenLifecycleTracker.clearAll()
        field("persistJob").set(null, null)
        // Allows the same behavioral test to run against the frozen old owner.
        for (name in listOf("persistRevision", "writtenRevision")) {
            runCatching { (field(name).get(null) as AtomicLong).set(0L) }
        }
        runCatching { (field("persistDirty").get(null) as AtomicBoolean).set(false) }
        dir = Files.createTempDirectory("aate-lifecycle-9317-").toFile()
        context = mock(Context::class.java)
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(dir)
    }

    @After fun cleanup() {
        releases.forEach { it.countDown() }
        job()?.let { runBlocking { it.cancelAndJoin() } }
        context(null)
        TokenLifecycleTracker.clearAll()
        workers.shutdownNow()
        assertTrue("test workers finish", workers.awaitTermination(4L, TimeUnit.SECONDS))
        dir.deleteRecursively()
    }

    private fun held() {
        TokenLifecycleTracker.onBuyPending(mint, "HZaqG2tQ", "pump.fun", 0.051700)
        TokenLifecycleTracker.onBuyConfirmed(mint, "buy-receipt")
        TokenLifecycleTracker.onTokenLanded(mint, 89183.588923)
        TokenLifecycleTracker.recordEntryMetadata(mint,
            entryPriceSol = 0.0000005797, entryPriceUsd = 0.000032179317,
            entryDecimals = 6, entryTokenRawConfirmed = BigInteger("89183588923"),
            poolLiquidityUsd = 25000.0, poolTokenReservesRaw = BigInteger("987654321000000"),
            poolSolReservesLamports = 800_000_000_000L)
    }

    @Test fun blockedPersistenceDoesNotHoldTheProtectiveMutationOrHotReaderAndNewerStateIsSaved() {
        held()
        val firstEntered = CountDownLatch(1)
        val firstRelease = release()
        val secondEntered = CountDownLatch(1)
        val secondRelease = release()
        val calls = AtomicInteger()
        `when`(context.filesDir).thenAnswer {
            when (calls.incrementAndGet()) {
                1 -> { firstEntered.countDown(); check(firstRelease.await(15, TimeUnit.SECONDS)) }
                2 -> { secondEntered.countDown(); check(secondRelease.await(15, TimeUnit.SECONDS)) }
            }
            dir
        }
        context(context)
        TokenLifecycleTracker.onSellPending(mint, "first-pending-signature")
        val owner = job()
        assertNotNull(owner)
        assertEquals("five-second debounce does not write inline", 0, calls.get())
        await(firstEntered, "actual save owner entered blocked directory lookup")
        val mutation = workers.submit {
            TokenLifecycleTracker.onSellPending(mint, "later-protective-signature")
            TokenLifecycleTracker.onSellSettled(mint, "later-protective-signature", 0.018493021, 66887.691693)
        }
        try {
            mutation.get(1, TimeUnit.SECONDS)
            val reader = workers.submit<TokenLifecycleTracker.EntryMetadata?> { TokenLifecycleTracker.getEntryMetadata(mint) }
            assertEquals(BigInteger("89183588923"), reader.get(1, TimeUnit.SECONDS)!!.entryTokenRawConfirmed)
            assertSame("updates coalesce into the one persistence worker", owner, job())
            assertEquals("no concurrent publisher starts behind the blocked writer", 1, calls.get())
        } finally { firstRelease.countDown() }

        await(secondEntered, "update during write owns another save without a further mutation")
        val first = saved()
        assertEquals("SELL_PENDING", first.getString("status"))
        assertEquals(1, first.getJSONArray("sellTxs").length())
        assertEquals("first-pending-signature", first.getJSONArray("sellTxs").getString(0))
        assertEquals("detached scalar state", 89183.588923, first.getDouble("currentWalletTokenQty"), 0.0)
        secondRelease.countDown()
        eventually("latest revision is durably published and writer retires") {
            job() == null && saved().getString("status") == "PARTIAL_SELL"
        }
        val latest = saved()
        assertEquals(2, latest.getJSONArray("sellTxs").length())
        assertEquals(66887.691693, latest.getDouble("currentWalletTokenQty"), 0.0)
        assertEquals(0.018493021, latest.getDouble("solRecovered"), 0.0)
        assertEquals("exactly two serialized generations, never old after new", 2, calls.get())
    }

    @Test fun concurrentUpdatesCoalesceAndContinueAfterTheBlockedWriteWithoutAnotherMutation() {
        held()
        val entered = CountDownLatch(1)
        val unblock = release()
        val calls = AtomicInteger()
        `when`(context.filesDir).thenAnswer {
            if (calls.incrementAndGet() == 1) { entered.countDown(); check(unblock.await(15, TimeUnit.SECONDS)) }
            dir
        }
        context(context)
        TokenLifecycleTracker.onSellPending(mint)
        val owner = job()
        await(entered, "first snapshot is detached")
        try {
            val updates = (1..24).map { n -> workers.submit { TokenLifecycleTracker.onSellPending(mint, "pending-$n") } }
            updates.forEach { it.get(2, TimeUnit.SECONDS) }
            assertSame(owner, job())
            assertEquals(1, calls.get())
        } finally { unblock.countDown() }
        eventually("all concurrent signatures persisted without a later mutation", 9L) {
            job() == null && saved().getJSONArray("sellTxs").length() == 24
        }
        val signatures = saved().getJSONArray("sellTxs")
        assertEquals((1..24).map { "pending-$it" }.toSet(),
            (0 until signatures.length()).map { signatures.getString(it) }.toSet())
        assertEquals(2, calls.get())
    }

    @Test fun partialStreamFailureKeepsPreviousBytesAndTheSameRevisionCanRetry() {
        held()
        context(context)
        writeNow()
        val prior = target().readBytes()
        context(null)
        TokenLifecycleTracker.onSellPending(mint, "newer-sell")
        context(context)
        val opened = AtomicInteger()
        mockConstruction(FileOutputStream::class.java) { stream, construction ->
            val path = construction.arguments()[0] as File
            // Construction mocking is thread-scoped. Open the real destination
            // on a helper so a partial real write reaches the actual file path.
            val real = workers.submit<FileOutputStream> { FileOutputStream(path) }.get(2, TimeUnit.SECONDS)
            opened.incrementAndGet()
            doAnswer { invocation ->
                val bytes = invocation.getArgument<ByteArray>(0)
                real.write(bytes, 0, maxOf(1, bytes.size / 2))
                real.flush()
                throw IOException("injected after a real partial write")
            }.`when`(stream).write(any(ByteArray::class.java))
            doAnswer { real.close(); null }.`when`(stream).close()
        }.use { writeNow() }
        assertEquals(1, opened.get())
        assertArrayEquals("failed publication keeps the previous complete JSON", prior, target().readBytes())
        assertFalse(File(dir, "token_lifecycle.json.tmp").exists())
        writeNow()
        assertEquals("SELL_PENDING", saved().getString("status"))
        assertEquals("newer-sell", saved().getJSONArray("sellTxs").getString(0))
    }

    @Test fun failedPublicationIsRetriedAfterDebounceWithoutAnotherStateChange() {
        held()
        context(context)
        writeNow()
        val prior = target().readBytes()
        val attempted = CountDownLatch(1)
        val calls = AtomicInteger()
        `when`(context.filesDir).thenAnswer {
            if (calls.incrementAndGet() == 1) {
                attempted.countDown()
                throw IOException("injected inaccessible snapshot directory")
            }
            dir
        }
        TokenLifecycleTracker.onSellPending(mint, "retry-without-new-mutation")
        await(attempted, "the scheduled writer attempts publication")
        // The writer's revision is only acknowledged after successful rename.
        eventually("failed attempt remains pending and worker remains owned") {
            job()?.isActive == true && target().readBytes().contentEquals(prior)
        }
        eventually("same pending generation retries and publishes", 10L) {
            job() == null && saved().optJSONArray("sellTxs")?.optString(0) == "retry-without-new-mutation"
        }
        assertEquals("one failed write followed by one automatic retry", 2, calls.get())
        assertFalse(File(dir, "token_lifecycle.json.tmp").exists())
    }

    @Test fun legacySchemaAndWinnerPartialsSurviveActualWriteAndRestore() {
        held()
        TokenLifecycleTracker.onSellPending(mint, "partial-one")
        TokenLifecycleTracker.onSellSettled(mint, "partial-one", 0.018493021, 66887.691693)
        TokenLifecycleTracker.onSellPending(mint, "partial-two")
        TokenLifecycleTracker.onSellSettled(mint, "partial-two", 0.013854049, 50165.768770)
        TokenLifecycleTracker.onSellPending(mint, "final-sale")
        TokenLifecycleTracker.onSellSettled(mint, "final-sale", 0.037523330, 0.0)
        val expected = TokenLifecycleTracker.get(mint)!!.copy(sellTxs = TokenLifecycleTracker.get(mint)!!.sellTxs.toMutableList())
        context(context)
        writeNow()
        val fields = saved().keySet()
        assertEquals(setOf("mint", "symbol", "venue", "buyTx", "sellTxs", "entrySolSpent", "entryTokenQtyConfirmed",
            "entryTokenRawConfirmed", "currentWalletTokenQty", "soldTokenQty", "solRecovered", "realizedPnlSol", "status",
            "lastReconcileMs", "openedAtMs", "closedAtMs", "reconcileFailReason", "entryPriceSol", "entryPriceUsd", "entryDecimals",
            "poolLiquidityUsd", "poolTokenReservesRaw", "poolSolReservesLamports", "entryMetadataAtMs", "sellSettlement9645"), fields)
        context(null)
        TokenLifecycleTracker.clearAll()
        context(context)
        restoreNow()
        assertEquals(expected, TokenLifecycleTracker.get(mint))
        assertEquals(0.069870400, TokenLifecycleTracker.get(mint)!!.solRecovered, 1e-12)
        assertEquals(listOf("partial-one", "partial-two", "final-sale"), TokenLifecycleTracker.get(mint)!!.sellTxs)
        assertEquals(0.0, TokenLifecycleTracker.get(mint)!!.currentWalletTokenQty, 0.0)
        assertEquals(TokenLifecycleTracker.Status.CLEARED, TokenLifecycleTracker.get(mint)!!.status)
    }

    @Test fun unknownWalletAndReentryKeepTheirExistingLifecycleAndOptionalFieldContracts() {
        held()
        TokenLifecycleTracker.onSellSettled(mint, "unanswered-wallet", 0.01, null)
        assertEquals(TokenLifecycleTracker.Status.RESIDUAL_HELD, TokenLifecycleTracker.get(mint)!!.status)
        assertFalse(TokenLifecycleTracker.purgeTerminalRecord(mint))
        context(context)
        writeNow()
        assertEquals("RESIDUAL_HELD", saved().getString("status"))
        context(null)
        TokenLifecycleTracker.onSellSettled(mint, "final-old-lot", 0.05, 0.0)
        TokenLifecycleTracker.onBuyPending(mint, "REENTRY", "jupiter", 0.025)
        TokenLifecycleTracker.onBuyConfirmed(mint, "second-buy", 25.0)
        context(context)
        writeNow()
        val reentry = saved()
        assertEquals("second-buy", reentry.getString("buyTx"))
        assertFalse(reentry.has("sellTxs"))
        assertFalse(reentry.has("closedAtMs"))
        assertFalse(reentry.has("reconcileFailReason"))
        assertEquals(0.0, reentry.getDouble("solRecovered"), 0.0)
        assertEquals(0.025, reentry.getDouble("entrySolSpent"), 0.0)
        context(null)
        TokenLifecycleTracker.clearAll()
        context(context)
        restoreNow()
        assertEquals("second-buy", TokenLifecycleTracker.get(mint)!!.buyTx)
        assertTrue(TokenLifecycleTracker.get(mint)!!.sellTxs.isEmpty())
    }

    @Test fun purgeAndClearPublishCompleteEmptyArraysAndRemainRestorable() {
        held()
        TokenLifecycleTracker.forceClearUnheld(mint, "confirmed-wallet-zero")
        assertTrue(TokenLifecycleTracker.purgeTerminalRecord(mint))
        context(context)
        writeNow()
        assertEquals(0, JSONArray(target().readText()).length())
        restoreNow()
        assertNull(TokenLifecycleTracker.get(mint))
        assertFalse(TokenLifecycleTracker.purgeTerminalRecord(mint))
    }
}
