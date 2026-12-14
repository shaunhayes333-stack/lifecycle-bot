package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666 as Flow
import com.lifecyclebot.engine.market.BuyerFlowEvidence9056
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.Random

/** Keep every delivered print and exact decision clock while removing temporary window collections. */
class Aate9508BuyerFlowAllocationTest {
    private val now = 1_800_000L
    @Volatile private var sink: Any? = null
    @Before fun reset() = Flow.clearForTest()

    /** Frozen calculate() from accepted 9507 (7de877394), including its floating-point operation order. */
    private fun legacy(rows: List<Flow.Print>, nowMs: Long): Flow.View? {
        val recent = rows.filter { nowMs - it.atMs in 0L..60_000L && it.sol.isFinite() && it.sol > 0.0 }
        if (recent.isEmpty()) return null
        val last = recent.maxOf { it.atMs }
        if (nowMs - last > 20_000L) return null
        val buys = recent.filter { it.buy }
        val wallets = buys.map { it.wallet }.filter { it.isNotBlank() }.distinct()
        val span = (nowMs - recent.minOf { it.atMs }).coerceAtLeast(15_000L).coerceAtMost(60_000L)
        val recent15 = recent.filter { nowMs - it.atMs < 15_000L }
        val prior15 = recent.filter { nowMs - it.atMs in 15_000L..29_999L }
        val newBuyers = buys.filter { it.firstSeenBuyer && it.wallet.isNotBlank() && nowMs - it.atMs in 0L..14_999L }
            .map { it.wallet }.distinct().size
        val total = recent.sumOf { it.sol }
        val bought = buys.sumOf { it.sol }
        val sold = total - bought
        val recentVolume = recent15.sumOf { it.sol }
        val priorVolume = prior15.sumOf { it.sol }
        val accel = if (prior15.size >= 2 && priorVolume > 0.0) {
            ((recentVolume / priorVolume - 1.0) * 200.0).coerceIn(0.0, 100.0)
        } else Double.NaN
        return Flow.View(
            atMs = last,
            distinctBuyers60s = wallets.size,
            newBuyers15s = newBuyers,
            buyersPerMin = wallets.size * 60_000.0 / span,
            buySharePct = if (recent.size >= 3 && total > 0.0) bought / total * 100.0 else Double.NaN,
            netSol60s = bought - sold,
            buyTx15s = recent15.count { it.buy },
            buyTxPrev15s = prior15.count { it.buy },
            repeatBuyers60s = buys.filter { it.wallet.isNotBlank() }.groupingBy { it.wallet }.eachCount().count { it.value > 1 },
            txPerMin = recent.size.toDouble(),
            volumeAccelScore = accel,
            sustainedDemand = newBuyers >= 2 && prior15.size >= 2 &&
                prior15.sumOf { if (it.buy) it.sol else -it.sol } > 0.0 &&
                recent15.sumOf { if (it.buy) it.sol else -it.sol } > 0.0 &&
                recent15.filter { it.buy }.groupBy { it.wallet }.values.maxOfOrNull { group -> group.sumOf { it.sol } }
                    ?.let { it <= recent15.filter { p -> p.buy }.sumOf { p -> p.sol } * 0.5 } == true,
        )
    }

    private fun sameBits(label: String, expected: Double, actual: Double) =
        assertEquals(label, java.lang.Double.doubleToRawLongBits(expected), java.lang.Double.doubleToRawLongBits(actual))

    private fun same(rows: List<Flow.Print>, clock: Long = now) {
        val expected = legacy(rows, clock)
        val actual = Flow.calculate(rows, clock)
        assertEquals("clock=$clock rows=${rows.size}", expected, actual)
        if (expected != null && actual != null) {
            sameBits("buyersPerMin", expected.buyersPerMin, actual.buyersPerMin)
            sameBits("buySharePct", expected.buySharePct, actual.buySharePct)
            sameBits("netSol60s", expected.netSol60s, actual.netSol60s)
            sameBits("txPerMin", expected.txPerMin, actual.txPerMin)
            sameBits("volumeAccelScore", expected.volumeAccelScore, actual.volumeAccelScore)
        }
    }

    @Test fun exactWindowsInvalidAmountsBlankIdentitiesAndEncounterOrderMatch9507() {
        val ages = longArrayOf(-1, 0, 4_999, 5_000, 14_999, 15_000, 20_000, 20_001,
            29_999, 30_000, 59_999, 60_000, 60_001, Long.MIN_VALUE, Long.MAX_VALUE)
        val amounts = doubleArrayOf(0.0, -0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY, Double.MIN_VALUE, java.lang.Double.MIN_NORMAL,
            Double.MAX_VALUE, 1e300, 1e-300, 0.1, 0.2, 1.0)
        val wallets = arrayOf("", " ", "\t", "\u2003", "alice", "alice ", "α", "😀")
        same(emptyList())
        for (age in ages) for (amount in amounts) for (wallet in wallets) {
            val rows = listOf(
                Flow.Print(now - 20_000, "prior-a", 0.1, true),
                Flow.Print(now - 15_000, "prior-b", 0.2, true),
                Flow.Print(now - 1, "recent-a", 0.1, true),
                Flow.Print(now, "recent-b", 0.2, true),
                Flow.Print(now - age, wallet, amount, true),
                Flow.Print(now - age, wallet, amount, false),
            )
            same(rows)
            same(rows.reversed())
        }
        for (clock in longArrayOf(0L, -1L, Long.MIN_VALUE, Long.MAX_VALUE)) {
            for (age in ages) same(listOf(Flow.Print(clock - age, "alice", 1.0, true)), clock)
        }
    }

    @Test fun randomWholeWindowsRetainEveryViewFieldAndRawFloatingPointBit() {
        val random = Random(9508L)
        val wallets = arrayOf("", " ", "\t", "\u2003", "alice", "bob", "alice ", "α", "😀")
        val specialAmounts = doubleArrayOf(0.0, -0.0, Double.NaN, Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY, Double.MIN_VALUE, Double.MAX_VALUE, 0.1, 0.2)
        repeat(3_000) { iteration ->
            val clock = when (iteration % 10) { 0 -> Long.MIN_VALUE; 1 -> Long.MAX_VALUE; 2 -> 0L; else -> now }
            val rows = List(random.nextInt(257)) {
                val sol = if (random.nextInt(5) == 0) specialAmounts[random.nextInt(specialAmounts.size)]
                    else java.lang.Math.scalb(random.nextDouble(), random.nextInt(1800) - 900)
                Flow.Print(clock - random.nextInt(65_000) + 2_000L,
                    if (random.nextBoolean()) wallets[random.nextInt(wallets.size)] else "wallet-${random.nextInt(100)}",
                    sol, random.nextBoolean(), random.nextBoolean(), "signature", random.nextBoolean(), random.nextBoolean())
            }
            same(rows, clock)
        }
    }

    @Test fun walletlessConcentrationCannotBeDroppedToManufactureSustainedDemand() {
        val base = listOf(Flow.Print(now - 20_000, "a", 1.0, true), Flow.Print(now - 15_000, "b", 1.0, true),
            Flow.Print(now - 1_000, "c", 1.0, true), Flow.Print(now, "d", 1.0, true))
        assertTrue(Flow.calculate(base, now)!!.sustainedDemand)
        val dominated = base + Flow.Print(now, "", 10.0, true, signed9056 = true)
        same(dominated)
        assertFalse(Flow.calculate(dominated, now)!!.sustainedDemand)
        assertEquals(4, Flow.calculate(dominated, now)!!.distinctBuyers60s)
        val expired = base.map { it.copy(atMs = it.atMs - 20_001) }
        same(expired)
        assertNull(Flow.calculate(expired, now))
    }

    @Test fun completeLearningEvidenceRetainsCoveragePublicationClockAndUntimedCounts() {
        Flow.note("learning", "prior-a", 2.0, true, now - 20_000, "a", now)
        Flow.note("learning", "prior-b", 1.0, true, now - 15_000, "b", now)
        Flow.note("learning", "recent", 0.75, true, now - 4_999, "c", now)
        Flow.note("learning", "", 0.25, true, now - 1_000, "d", now)
        Flow.note("learning", "seller", 0.125, false, now - 10, "e", now)
        Flow.note("learning", "unknown-buy", 0.5, true, now - 5, "f", now, sourceTimeKnown9058 = false)
        Flow.note("learning", "unknown-sell", 0.25, false, now - 4, "g", now, sourceTimeKnown9058 = false)
        val frozen = Flow.readForLearning9056("learning", now)!!
        val expected = BuyerFlowEvidence9056.Snapshot(cutoffMs = now, lastEventMs = now - 10, receiptMs = now,
            n60 = 5, buy60 = 4, id60 = 3, buy15 = 2, id15 = 1, signed60 = 5, spanMs = 20_000,
            buy5 = 2, net5 = 0.875, net15 = 0.875, netPrev15 = 3.0,
            undated60 = 2, undatedBuy60 = 1, publicationClock9058 = true)
        assertEquals(expected, frozen.evidence9056)
        val actual = frozen.evidence9056!!
        sameBits("net5", expected.net5, actual.net5)
        sameBits("net15", expected.net15, actual.net15)
        sameBits("netPrev15", expected.netPrev15, actual.netPrev15)
        sameBits("coverage60", 0.6, actual.coverage60)
        sameBits("coverage15", Double.NaN, actual.coverage15)
        assertFalse(actual.identities60)
        assertFalse(actual.identities15)
        assertTrue(actual.validFor(now, frozen.atMs))
        assertEquals(5.0, frozen.txPerMin, 0.0)
        assertEquals(7.0, Flow.read("learning", now)!!.txPerMin, 0.0)
        assertEquals(3.875, frozen.netSol60s, 0.0)

        // A newly decoded identity is available only at its own publication time.
        Flow.note("learning", "repaired", 0.25, true, now - 1_000, "d", now + 1)
        assertNull(Flow.readForLearning9056("learning", now))
        val repaired = Flow.readForLearning9056("learning", now + 1)!!
        assertEquals(4, repaired.evidence9056!!.id60)
        assertEquals(2, repaired.evidence9056!!.id15)
        assertEquals(now + 1, repaired.evidence9056!!.receiptMs)
        assertEquals(expected, frozen.evidence9056)
        assertEquals(3, frozen.distinctBuyers60s)
        assertEquals(4, repaired.distinctBuyers60s)
        assertNotNull(Flow.readForLearning9056("learning", now + 19_990))
        assertNull(Flow.readForLearning9056("learning", now + 19_991))
    }

    @Test fun futurePublicationAndUndatedOnlyBooksRemainUnavailableToLearning() {
        Flow.note("future", "alice", 1.0, true, now, "a", now, availableAtMs9058 = now + 2)
        assertNull(Flow.readForLearning9056("future", now))
        assertNull(Flow.readForLearning9056("future", now + 1))
        assertEquals(now + 2, Flow.readForLearning9056("future", now + 2)!!.evidence9056!!.receiptMs)
        Flow.note("unknown", "alice", 1.0, true, now, "b", now, sourceTimeKnown9058 = false)
        assertNotNull(Flow.read("unknown", now))
        assertNull(Flow.readForLearning9056("unknown", now))
    }

    @Test fun wholeWindowCalculationAllocatesLessWithoutCachingItsAnswer() {
        // Reflection keeps JVM-only allocation counters outside the Android compile API.
        val meter = runCatching { Class.forName("java.lang.management.ManagementFactory")
            .getMethod("getThreadMXBean").invoke(null) }.getOrNull()
        val meterType = runCatching { Class.forName("com.sun.management.ThreadMXBean") }.getOrNull()
        val supported = meter != null && meterType?.isInstance(meter) == true &&
            meterType.getMethod("isThreadAllocatedMemorySupported").invoke(meter) == true
        assumeTrue("JVM thread allocation counters available", supported)
        val counterType = meterType!!
        if (counterType.getMethod("isThreadAllocatedMemoryEnabled").invoke(meter) != true)
            counterType.getMethod("setThreadAllocatedMemoryEnabled", Boolean::class.javaPrimitiveType).invoke(meter, true)
        val counter = counterType.getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        val thread = Thread.currentThread().id
        for (unique in listOf(false, true)) {
            val rows = List(256) { i -> Flow.Print(now - (255 - i) * 200L,
                "wallet-${if (unique) i else i % 16}", 0.01 + i % 13 * 0.1, i % 4 != 0, i % 3 == 0) }
            same(rows)
            repeat(300) { sink = legacy(rows, now); sink = Flow.calculate(rows, now) }
            fun bytes(block: () -> Unit): Long {
                val before = counter.invoke(meter, thread) as Long
                repeat(200) { block() }
                return (counter.invoke(meter, thread) as Long) - before
            }
            val oldBytes = bytes { sink = legacy(rows, now) }
            val newBytes = bytes { sink = Flow.calculate(rows, now) }
            assertTrue("unique=$unique old=$oldBytes new=$newBytes", oldBytes > 0 && newBytes < oldBytes / 2)
            println("buyerFlow9508 unique=$unique rows=256 reads=200 oldBytes=$oldBytes newBytes=$newBytes")
            same(rows, now + 1)
            same(rows.dropLast(1))
            same(rows + Flow.Print(now, "new-wallet", 123.0, false))
        }
    }
}
