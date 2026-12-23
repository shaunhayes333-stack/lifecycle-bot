package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TradeTape8100
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

/** Exercises the real read/cache owner; the original detached tape and venue rules remain authoritative. */
class Aate9333TapeFlowAllocationTest {
    private val now = 4_000_000L
    private val mint = "flow-allocation-9333"

    @Before fun before() { TradeTape8100.resetForTest8100() }
    @After fun after() { TradeTape8100.resetForTest8100() }

    private fun trade(age: Long, sol: Double, buy: Boolean, pool: String = "pool-a", mark: Boolean = false,
                      price: Double = 1.0) =
        TradeTape8100.Trade(now - age, price, sol, buy, priceOnly = mark, pool = pool)

    @Suppress("UNCHECKED_CAST")
    private fun install(rows: List<TradeTape8100.Trade>) {
        val field = TradeTape8100::class.java.getDeclaredField("tapes").apply { isAccessible = true }
        val tapes = field.get(TradeTape8100) as ConcurrentHashMap<String, TradeTape8100.TapeBuf9652>
        val buf = TradeTape8100.TapeBuf9652()
        for (r in rows) {
            buf.insertOrdered(
                r.atMs, r.priceSol, r.sol, r.isBuy, r.priceOnly,
                com.lifecyclebot.engine.truth.MintInterner9650.intern(r.source),
                com.lifecyclebot.engine.truth.MintInterner9650.intern(r.pool),
                r.recvMs, r.tokenQty, r.inferred, r.sourceTimeKnown8386,
            )
        }
        tapes[mint] = buf
    }

    private fun bits(expected: Double, actual: Double?) {
        assertNotNull(actual)
        assertEquals(expected.toRawBits(), actual!!.toRawBits())
    }

    @Test fun exactWindowAndVenueKeepTheirCountsAndVolume() {
        install(listOf(
            trade(300_001L, 100.0, true), trade(300_000L, 2.0, true),
            trade(240_000L, 4.0, false), trade(180_000L, 6.0, true, pool = ""),
            trade(120_000L, 2.0, false), trade(60_000L, 2.0, true), trade(0L, 4.0, false),
            trade(0L, 100.0, true, mark = true), trade(0L, 100.0, true, pool = "pool-b", mark = true),
            trade(-1L, 100.0, true),
        ))
        val read = TradeTape8100.read8100(mint, now)!!
        assertEquals("pool-a", read.venue8285)
        assertEquals(3, read.buys8285); assertEquals(3, read.sells8285)
        bits(50.0, read.bp); bits(50.0, read.bpTx8285)
    }

    @Test fun fewerThanSixRetainsCountsButNoBuyPressure() {
        install(List(5) { trade(it * 10_000L, 2.0, it % 2 == 0) })
        val read = TradeTape8100.read8100(mint, now)!!
        assertEquals(3, read.buys8285); assertEquals(2, read.sells8285)
        assertNull(read.bp); assertNull(read.bpTx8285)
    }

    @Test fun zeroAmountsStillCountAsExecutedSides() {
        install(List(6) { trade(it * 10_000L, if (it % 2 == 0) 0.0 else -0.0, it % 2 == 0) })
        val read = TradeTape8100.read8100(mint, now)!!
        assertEquals(3, read.buys8285); assertEquals(3, read.sells8285)
        assertNull(read.bp); bits(50.0, read.bpTx8285)
    }

    @Test fun malformedAmountsKeepTheOriginalNullInfinityAndNegativeBehavior() {
        for (amount in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -2.0)) {
            TradeTape8100.resetForTest8100()
            install(listOf(trade(0L, amount, true)) + List(5) { trade((it + 1) * 10_000L, 1.0, false) })
            val read = TradeTape8100.read8100(mint, now)!!
            assertEquals(1, read.buys8285); assertEquals(5, read.sells8285)
            bits(100.0 / 6.0, read.bpTx8285)
            when (amount) {
                Double.POSITIVE_INFINITY -> { assertNotNull(read.bp); assertTrue(read.bp!!.isNaN()) }
                -2.0 -> bits(-2.0 / 3.0 * 100.0, read.bp)
                else -> assertNull(read.bp)
            }
        }
    }

    @Test fun totalVolumeKeepsItsOriginalSourceAdditionOrder() {
        // V5.0.9698 — the tape has held its prints in time order since 9652 (insertOrdered), so the large print is the oldest one:
        // added first it absorbs the five small ones; added last they would survive and the pressure would read under 100.
        install(listOf(trade(60_000L, 1e16, true)) + List(5) { trade((it + 1) * 10_000L, 1.0, false) })
        val read = TradeTape8100.read8100(mint, now)!!
        bits(100.0, read.bp)
        bits(100.0 / 6.0, read.bpTx8285)
    }

    @Test fun originalCacheTimeAndAcceptedPrintRevisionStillControlReuse() {
        repeat(6) { TradeTape8100.note8100(mint, 1.0, 1.0, it % 2 == 0, now - it * 10_000L) }
        val original = TradeTape8100.read8100(mint, now)!!
        assertSame(original, TradeTape8100.read8100(mint, now + TradeTape8100.READ_TTL_MS_8681))
        val expired = TradeTape8100.read8100(mint, now + TradeTape8100.READ_TTL_MS_8681 + 1L)!!
        assertNotSame(original, expired)
        assertEquals(original, expired)
        TradeTape8100.note8100(mint, 1.0, 1.0, true, now + 1_002L)
        val changed = TradeTape8100.read8100(mint, now + 1_002L)!!
        assertNotSame(expired, changed)
        assertEquals(4, changed.buys8285); assertEquals(3, changed.sells8285)
    }

    @Test fun staleTapeRemainsUnavailableAndReadingDoesNotMutateSnapshot() {
        val rows = List(6) { trade(300_001L + it, 1.0, true) }
        install(rows)
        assertNull(TradeTape8100.read8100(mint, now))
        TradeTape8100.resetForTest8100()
        val fresh = List(6) { trade(it * 60_000L, 1.0, it % 2 == 0) }
        install(fresh)
        val before = TradeTape8100.prints8128(mint, now, 300_000L)
        TradeTape8100.read8100(mint, now)
        assertEquals(before, TradeTape8100.prints8128(mint, now, 300_000L))
    }
}
