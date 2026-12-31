package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinCorpus9968
import com.lifecyclebot.engine.truth.NativeCore9765
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** V5.0.9968 (R627) — AATE's own pump.fun corpus: one coin's whole tape as one compact Rust record, kept under a budget. */
class Aate9968CoinCorpusTest {
    @Test fun dayIsUtcCalendarDay() {
        assertEquals("20261231", CoinCorpus9968.dayOf(1_798_675_200_000L + 3_600_000L))   // 31 Dec 2026 01:00 UTC
        assertEquals("19700101", CoinCorpus9968.dayOf(0L))
        assertEquals("20240229", CoinCorpus9968.dayOf(1_709_208_000_000L))
    }

    @Test fun budgetDropsOldestNonRunnersFirstThenRunners() {
        val files = listOf("runner_20261229.bin" to 40L, "other_20261229.bin" to 50L, "other_20261230.bin" to 50L,
            "runner_20261230.bin" to 10L, "launches_20261229.jsonl" to 5L, "launches_20261230.jsonl" to 5L)
        assertEquals(listOf("other_20261229.bin"), CoinCorpus9968.overBudget9968(files, 120L))
        assertEquals(listOf("other_20261229.bin", "other_20261230.bin", "runner_20261229.bin", "launches_20261229.jsonl"),
            CoinCorpus9968.overBudget9968(files, 25L))
        assertEquals(emptyList<String>(), CoinCorpus9968.overBudget9968(files, 1_000L))
    }

    @Test fun rustRecordHoldsEveryTradeAndTheFirstTenMinutes() {
        if (!NativeCore9765.loaded()) return
        val birth = 1_798_675_200_000L
        val t = longArrayOf(birth + 1_000, birth + 2_000, birth + 3_000, birth + 700_000)
        val sol = doubleArrayOf(1.0, 0.5, 0.25, 2.0)
        val tok = doubleArrayOf(1_000_000.0, 400_000.0, 250_000.0, 500_000.0)
        val buy = byteArrayOf(1, 1, 0, 1)
        val wid = intArrayOf(0, 1, 0, 1)
        val ids = ByteArray(4 * 32) { (it / 32 + 1).toByte() }
        val stats = DoubleArray(11)
        val out = ByteArray(1024)
        val n = NativeCore9765.corpusEncode(longArrayOf(birth, birth + 500, 0L, 0L), ids, t, sol, tok, buy, wid, 4, ByteArray(4), out, stats)
        assertTrue(n > 108 + 64)
        val b = ByteBuffer.wrap(out, 0, n).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(n, b.getInt(0)); assertEquals(0x38364341, b.getInt(4))
        assertEquals(birth, b.getLong(76)); assertEquals(birth + 500, b.getLong(84))
        assertEquals(2, b.getInt(100)); assertEquals(4, b.getInt(104))
        assertEquals(4.0, stats[0], 0.0)
        assertEquals(2.0, stats[1], 0.0); assertEquals(1.0, stats[2], 0.0)   // buys and sells in the first 10 minutes
        assertEquals(2.0, stats[3], 0.0); assertEquals(1.0, stats[4], 0.0)   // distinct buyers, sellers
        assertEquals(1.5, stats[5], 1e-12); assertEquals(0.25, stats[6], 1e-12)
        assertEquals(4e-6, stats[7], 1e-15); assertEquals((birth + 700_000).toDouble(), stats[8], 0.0)
        assertEquals(1e-6, stats[9], 1e-15); assertEquals(4e-6, stats[10], 1e-15)
        assertEquals(-1, NativeCore9765.corpusEncode(longArrayOf(birth, 0, 0, 0), ids, t, sol, tok, buy, wid, 4, ByteArray(4), ByteArray(64), stats))
    }

    @Test fun ringFeedsTheWriterAndTheExportCarriesIt() {
        val ring = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/TradeRing9958.kt").readText()
        assertTrue(ring.contains("CoinCorpus9968.start9968()"))
        assertTrue(ring.contains("fun idle9968(nowMs: Long, idleMs: Long, max: Int)"))
        val bank = java.io.File("src/main/kotlin/com/lifecyclebot/engine/BankExport9174.kt").readText()
        assertTrue(bank.contains("\"files\" to app.filesDir"))   // files/corpus_9968/*.bin and *.jsonl leave with the export
    }
}
