package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CostDiagnostic9306
import com.lifecyclebot.engine.truth.NetEdge8030
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class Aate9306CostDiagnosticTest {
    @Test fun anUnreadQuoteDoesNoFormattingAndRepeatedReadsReuseOneReceipt() {
        val formats = AtomicInteger()
        val quote = CostDiagnostic9306 { formats.incrementAndGet(); "captured quote" }
        assertEquals(0, formats.get())
        repeat(100) { assertEquals("captured quote", quote.text()) }
        assertEquals("captured quote", quote.toString())
        assertEquals(1, formats.get())
    }

    @Test fun simultaneousReadersShareTheSameCompletedReceipt() {
        val formats = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val quote = CostDiagnostic9306 {
            formats.incrementAndGet(); entered.countDown()
            check(release.await(3, TimeUnit.SECONDS)); "one quote"
        }
        val pool = Executors.newFixedThreadPool(16)
        try {
            val reads = List(16) { pool.submit<String> { quote.text() } }
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            release.countDown()
            reads.forEach { assertEquals("one quote", it.get(3, TimeUnit.SECONDS)) }
            assertEquals(1, formats.get())
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun aFormatterFailureCannotPublishAnEmptyOrDifferentQuote() {
        val formats = AtomicInteger()
        val quote = CostDiagnostic9306 {
            if (formats.incrementAndGet() == 1) error("formatter failed")
            "original captured quote"
        }
        try { quote.text(); fail("the failed render must remain visible") } catch (_: IllegalStateException) {}
        assertEquals("original captured quote", quote.text())
        assertEquals("original captured quote", quote.text())
        assertEquals(2, formats.get())
    }

    private fun currentQuote(): CostDiagnostic9306 {
        val field = NetEdge8030::class.java.getDeclaredField("tlBreakdown8209").apply { isAccessible = true }
        return (field.get(null) as ThreadLocal<*>).get() as CostDiagnostic9306
    }

    @Test fun numericCostsDoNotRenderAndAnOlderQuoteKeepsItsOwnLaneAndSize() {
        NetEdge8030.costPct8030("LEFT", 0.1234, 25_000.0, "Cost9306Left")
        val left = currentQuote()
        val rendered = CostDiagnostic9306::class.java.getDeclaredField("rendered").apply { isAccessible = true }
        assertNull(rendered.get(left))
        NetEdge8030.costPct8030("RIGHT", 0.5432, 90_000.0, "Cost9306Right")
        val right = currentQuote()
        assertNull(rendered.get(left)); assertNull(rendered.get(right))
        assertTrue(left.text().startsWith("lane=LEFT size=0.1234 "))
        assertTrue(right.text().startsWith("lane=RIGHT size=0.5432 "))
        assertFalse(left.text().contains("lane=RIGHT"))
    }

    @Test fun candidateReceiptsRemainSynchronousAndBelongToTheirCallingThread() {
        val pool = Executors.newFixedThreadPool(8)
        try {
            val results = List(8) { i -> pool.submit<Unit> {
                val lane = "QUOTE$i"
                val size = 0.03 + i * 0.01
                val ts = TokenState(mint = "Cost9306-$i", symbol = "C").apply {
                    lastLiquidityUsd = 25_000.0; lastMcap = 90_000.0
                }
                repeat(20) {
                    val quote = NetEdge8030.entryCost8209(ts, lane, size)
                    assertEquals(size, quote.sizeSol, 0.0)
                    assertTrue(quote.costPct.isFinite())
                    assertTrue(quote.breakdown.startsWith("lane=$lane size=${NetEdge8030.fixed8949(size, 4)} "))
                    assertTrue(quote.breakdown.endsWith("sizeAuthority=CANDIDATE"))
                }
            } }
            results.forEach { it.get(10, TimeUnit.SECONDS) }
        } finally { pool.shutdownNow() }
    }

    @Test fun theReceiptCanUseCapturedSlippageMeasurementState() {
        val allowance = RoundTrip8418.breakdownTail8418(1.0, 2.0, null, false, sidesMeasured9306 = false)
        val realised = RoundTrip8418.breakdownTail8418(1.0, 2.0, null, false, sidesMeasured9306 = true)
        assertTrue(allowance.contains("slipRt=1.00%(allowance)"))
        assertTrue(realised.contains("slipRt=1.00%(realised)"))
        assertEquals(allowance.replace("allowance", "realised"), realised)
    }

    @Test fun productionPublishesTheLocalQuoteAndNeverUsesAnotherQuotesComponents() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/NetEdge8030.kt").readText()
        val cost = source.substringAfter("fun costPct8030(").substringBefore("@Volatile private var lastBreakdown8169")
        assertTrue(cost.contains("val components9306 = tlComponents8252.get()?.copyOf()"))
        assertTrue(cost.contains("val slipMeasured9306 ="))
        assertTrue(cost.contains("lastBreakdown8169 = diagnostic9306"))
        assertTrue(cost.contains("tlBreakdown8209.set(diagnostic9306)"))
        assertFalse(cost.contains("tlBreakdown8209.set(lastBreakdown8169)"))
        val format = source.substringAfter("private fun breakdown8169(").substringBefore("private fun componentsPct8151(")
        assertFalse(format.contains("tlComponents8252.get()"))
        assertFalse(format.contains("lastComponents8169"))
        val entry = source.substringAfter("fun entryCostPct8136(").substringBefore("fun previewCostPct8869(")
        assertTrue(entry.contains("lastEntryBreakdown8169 = tlBreakdown8209.get()"))
        assertFalse(entry.contains("lastEntryBreakdown8169 = lastBreakdown8169"))
    }
}
