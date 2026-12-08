package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class Aate9333ForensicLookupAllocationTest {
    private val ledger = StrategyTruthLedger
    private val memoMethod = ledger.javaClass.getDeclaredMethod("forensicVerdictOnce7344", Trade::class.java).apply { isAccessible = true }
    private fun field(name: String): Any = ledger.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(ledger)
    private fun memo(t: Trade): Any = memoMethod.invoke(ledger, t)
    private fun value(o: Any, name: String): Any? = o.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(o)
    private fun row(id: String) = Trade(side = "SELL", mode = "paper", sol = 0.11, price = 1.0, ts = 1_700_000_000_000L,
        reason = "TP", pnlSol = 0.01, pnlPct = 10.0, mint = "full-forensic9333-mint-$id", positionId = "position-$id",
        sig = "sell-$id", entryTsMs = 1_699_999_940_000L, entryCostSol = 0.1, entryPriceSnapshot = 1.0,
        proofState = "PAPER_SIMULATED", tradingMode = "QUALITY")

    private fun isolated(block: (MutableMap<Any, Any>) -> Unit) {
        @Suppress("UNCHECKED_CAST") val book = field("forensicVerdicts7344") as MutableMap<Any, Any>
        val before = synchronized(book) { LinkedHashMap(book).also { book.clear() } }
        val hits = field("forensicVerdictHits7344") as AtomicLong
        val hitBefore = hits.getAndSet(0L)
        val samples = field("unreconciledSamples7164") as java.util.concurrent.atomic.AtomicInteger
        val samplesBefore = samples.get()
        @Suppress("UNCHECKED_CAST") val vectors = field("unreconciledVectors7171") as MutableList<String>
        val vectorsBefore = vectors.toList()
        try { block(book) } finally {
            synchronized(book) { book.clear(); book.putAll(before) }
            hits.set(hitBefore); samples.set(samplesBefore); vectors.clear(); vectors.addAll(vectorsBefore)
        }
    }

    @Test fun repeatedHitsReuseTheOriginalMemoAndKeepExactHitAccounting() = isolated { book ->
        val t = row("repeat")
        val answer = memo(t)
        repeat(100) { assertSame(answer, memo(t.copy())) }
        assertEquals(1, book.size)
        assertEquals(100L, (field("forensicVerdictHits7344") as AtomicLong).get())
        assertNull(value(answer, "rejection"))
    }

    @Test fun allTwentyOriginalFieldsRemainPartOfTheMemoIdentity() = isolated { book ->
        val t = row("identity")
        val first = memo(t)
        val changes = linkedMapOf(
            "mode" to t.copy(mode = "live"), "positionId" to t.copy(positionId = "other-position"),
            "signature" to t.copy(sig = "other-signature"), "time" to t.copy(ts = t.ts + 1),
            "side" to t.copy(side = "BUY"), "reason" to t.copy(reason = "OTHER"),
            "size" to t.copy(sol = 0.12), "pnl" to t.copy(pnlSol = 0.02), "net" to t.copy(netPnlSol = 0.01),
            "percent" to t.copy(pnlPct = 11.0), "fee" to t.copy(feeSol = 0.001),
            "basis" to t.copy(entryCostSol = 0.11), "soldBasis" to t.copy(soldCostBasisSol = 0.1),
            "gross" to t.copy(grossProceedsSol = 0.11), "proof" to t.copy(proofState = "OTHER_PROOF"),
            "event" to t.copy(economicEventId = "other-event"), "consumedRaw" to t.copy(canonicalConsumedRaw = BigInteger.ONE),
            "soldQty" to t.copy(soldQtyToken = 1.0), "mint" to t.copy(mint = "other-full-mint"),
            "entryTime" to t.copy(entryTsMs = t.entryTsMs + 1),
        )
        assertEquals(20, changes.size)
        changes.forEach { (name, changed) -> assertNotSame(name, first, memo(changed)) }
        assertSame(first, memo(t))
        assertEquals(21, book.size)
    }

    @Test fun inPlacePercentageRepairInvalidatesAndReturningToOriginalReusesItsMemo() = isolated {
        val t = row("mutable")
        val original = memo(t)
        t.pnlPct = 400.0
        val changed = memo(t)
        assertNotSame(original, changed)
        assertEquals("PNL_SOL_PERCENT_MISMATCH", value(changed, "rejection"))
        t.pnlPct = 10.0
        assertSame(original, memo(t))
    }

    @Test fun nanPayloadsAndSignedZerosKeepTheOriginalDataClassEquality() = isolated { book ->
        val t = row("floating")
        val a = t.copy(feeSol = java.lang.Double.longBitsToDouble(0x7ff8000000000001L))
        val b = t.copy(feeSol = java.lang.Double.longBitsToDouble(0x7ff8000000000100L))
        val nan = memo(a)
        assertSame(nan, memo(b))
        val positive = memo(t.copy(feeSol = 0.0))
        val negative = memo(t.copy(feeSol = -0.0))
        assertNotSame(positive, negative)
        assertSame(negative, memo(t.copy(feeSol = -0.0)))
        assertSame(positive, memo(t.copy(feeSol = 0.0)))
        assertEquals(3, book.size)
    }

    @Test fun fallbackEntryClockStillSeparatesTerminalAndGenerationIdentity() = isolated {
        val t = row("fallback").copy(positionId = "", sig = "", ts = 0L, entryTsMs = 10L)
        val a = memo(t); val b = memo(t.copy(entryTsMs = 20L))
        assertNotEquals(value(a, "terminalKey"), value(b, "terminalKey"))
        assertNotEquals(value(a, "generationKey"), value(b, "generationKey"))
        assertEquals(value(a, "mintWindowKey"), value(b, "mintWindowKey"))
        assertSame(a, memo(t))
    }

    @Test fun lookupProbeIsNeverStoredAndReleasesAllRowReferences() = isolated { book ->
        val a = row("probe-a"); val b = row("probe-b")
        val first = memo(a)
        val saved = book.keys.single()
        val savedHash = saved.hashCode()
        repeat(50) { memo(b.copy(pnlPct = it.toDouble())) }
        val probe = field("forensicLookupKey9333")
        assertFalse(book.keys.any { it === probe })
        assertEquals(savedHash, saved.hashCode())
        assertSame(first, memo(a))
        for (name in listOf("mode", "positionId", "signature", "side", "reason", "proof", "event", "mint"))
            assertEquals(name, "", value(probe, name))
        assertEquals(BigInteger.ZERO, value(probe, "consumedRaw"))
        assertEquals(a.positionId, value(saved, "positionId"))
    }

    @Test fun accessOrderAndTheOriginal8192EntryBoundRemainUnchanged() = isolated { book ->
        val a = row("lru-a"); val b = row("lru-b")
        val ma = memo(a); val mb = memo(b)
        repeat(8190) { memo(row("lru-$it")) }
        assertEquals(8192, book.size)
        assertSame(ma, memo(a))
        memo(row("lru-overflow"))
        assertEquals(8192, book.size)
        assertSame(ma, memo(a))
        assertNotSame(mb, memo(b))
        assertEquals(8192, book.size)
    }

    @Test fun concurrentHitsCannotReplaceOrMutateAnotherRowsKey() = isolated { book ->
        val rows = (0 until 64).map { row("concurrent-$it") }
        val answers = rows.map(::memo)
        val start = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(8)
        try {
            val futures = (0 until 8).map { worker -> workers.submit {
                check(start.await(5, TimeUnit.SECONDS))
                repeat(1000) { i ->
                    val index = (i * 17 + worker) % rows.size
                    assertSame(answers[index], memo(rows[index]))
                }
            } }
            start.countDown(); futures.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(64, book.size)
            assertEquals(8000L, (field("forensicVerdictHits7344") as AtomicLong).get())
        } finally { start.countDown(); workers.shutdownNow(); assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS)) }
    }

    @Test fun rowCaptureBeforeTheMonitorWaitRemainsTheOriginalObservationBoundary() = isolated { book ->
        val t = row("capture-boundary")
        val original = memo(t)
        val answer = AtomicReference<Any?>(); val failure = AtomicReference<Throwable?>()
        val reader = Thread { try { answer.set(memo(t)) } catch (e: Throwable) { failure.set(e) } }
        try {
            synchronized(book) {
                reader.start()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (reader.state != Thread.State.BLOCKED && System.nanoTime() < deadline) Thread.yield()
                assertEquals(Thread.State.BLOCKED, reader.state)
                t.pnlPct = 400.0
            }
            reader.join(5000L); assertFalse(reader.isAlive); assertNull(failure.get())
            assertSame(original, answer.get())
            assertEquals("PNL_SOL_PERCENT_MISMATCH", value(memo(t), "rejection"))
        } finally { reader.join(5000L) }
    }

    @Test fun reentrantQuantityHashCannotOverwriteTheOuterLookup() = isolated { book ->
        val nested = row("nested-hash")
        val nestedAnswer = AtomicReference<Any?>()
        val once = java.util.concurrent.atomic.AtomicBoolean(true)
        val quantity = object : BigInteger("7") {
            override fun toByte(): Byte = toInt().toByte()
            override fun toShort(): Short = toInt().toShort()
            override fun hashCode(): Int {
                if (once.compareAndSet(true, false)) nestedAnswer.set(memo(nested))
                return super.hashCode()
            }
        }
        val outer = row("outer-hash").copy(canonicalConsumedRaw = quantity)
        val original = memo(outer)
        assertNotNull(nestedAnswer.get())
        assertSame(nestedAnswer.get(), memo(nested))
        assertSame(original, memo(outer.copy(canonicalConsumedRaw = BigInteger.valueOf(7L))))
        assertEquals(2, book.size)
        assertTrue(value(original, "terminalKey").toString().contains(outer.mint))
    }

    @Test fun failedQuantityHashReleasesProbeReferencesAndAllowsTheNextLookup() = isolated { book ->
        val quantity = object : BigInteger("9") {
            override fun toByte(): Byte = toInt().toByte()
            override fun toShort(): Short = toInt().toShort()
            override fun hashCode(): Int = throw IllegalStateException("controlled hash failure")
        }
        try { memo(row("failed-hash").copy(canonicalConsumedRaw = quantity)); fail("The original failure must propagate") }
        catch (failure: java.lang.reflect.InvocationTargetException) {
            assertEquals("controlled hash failure", failure.cause?.message)
        }
        assertTrue(book.isEmpty())
        assertEquals(false, field("forensicLookupInUse9333"))
        val probe = field("forensicLookupKey9333")
        assertEquals("", value(probe, "mint")); assertEquals(BigInteger.ZERO, value(probe, "consumedRaw"))
        val good = row("after-failed-hash")
        val answer = memo(good)
        assertSame(answer, memo(good))
        assertEquals(1, book.size)
    }
}
