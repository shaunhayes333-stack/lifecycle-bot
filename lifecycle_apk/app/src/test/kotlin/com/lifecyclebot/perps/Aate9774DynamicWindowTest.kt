package com.lifecyclebot.perps

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9774DynamicWindowTest {
    private data class Row(val id: String, val score: Int, val record: Int = 0,
                           val route: Boolean = true, val signalAtMs: Long = 101L)

    private fun CryptoDynamicWindow9774<Row>.pick(
        seen: Int, arrivals: List<Row>, final: Boolean = false, current: (Row) -> Boolean = { true },
    ): List<Row> {
        val known = candidates(arrivals, Row::id, current)
        val ordered = CryptoSignalPriority8961.order(known, 25, Row::record, Row::score, { 0 }, Row::route)
        return select(ordered, seen, final, Row::id, Row::route)
    }

    @Test fun firstPricedElectionCanLeaveBeforeTheNextRowAndLaterRowsKeepPlaces() {
        val queue = CryptoDynamicWindow9774<Row>(200, paper = true)
        val rush = Row("solana|SATqS9DYpLQsM2z51P4QCoqJRHa5wboV4qjJerJRUSH", 105)
        assertFalse(queue.due(0, true))
        assertTrue(queue.due(1, true))
        assertSame(rush, queue.pick(1, listOf(rush)).single())
        assertFalse(queue.due(2, true))
        val orca = Row("solana|orcaEKTdK7LKz57vaAYr9QeNsVEPfiu6QeMU1kektZE", 78, record = 1)
        val pyon = Row("solana|75di7CCrMEZCuWRutH5CXHW2pNAmhLCRfWhMZFSBpump", 90)
        assertEquals(listOf(orca), queue.pick(10, listOf(pyon, orca)))
        val next = queue.pick(18, listOf(Row("later", 70), rush))
        assertSame(pyon, next.single())
        assertEquals(101L, next.single().signalAtMs)
    }

    @Test fun allKnownRowsCompeteInOrderWithOneBudgetAcrossTheEntirePass() {
        val queue = CryptoDynamicWindow9774<Row>(200, paper = false)
        val submitted = mutableListOf<Row>()
        val incoming = ArrayList<Row>()
        val pending = ArrayList<Row>()
        for (i in 1..200) {
            val row = Row("mint-$i", i % 9, i % 5, i % 7 != 0)
            incoming += row
            pending += row
            val final = i == 200
            if (!final && !queue.due(i, true)) continue
            val selected = queue.pick(i, incoming, final)
            incoming.clear()
            for (pick in selected) {
                val best = pending.maxWith(compareBy<Row> { it.route }.thenBy { it.record }.thenBy { it.score })
                assertSame("row $i", best, pick)
                pending.remove(pick)
                submitted += pick
            }
            if (!final) assertTrue(submitted.size < 25)
        }
        assertEquals(25, submitted.size)
        assertEquals(25, submitted.map { it.id }.toSet().size)
        assertEquals(175, pending.size)
        assertTrue(queue.hasWaiting())
        assertTrue(queue.pick(200, listOf(Row("new", 999)), true).isEmpty())
    }

    @Test fun liveStudyWaitsForTheTailAndARevokedCandidateCannotDisplaceTheNext() {
        val queue = CryptoDynamicWindow9774<Row>(100, paper = false)
        val study = Row("study", 120, record = 3, route = false)
        val stale = Row("stale", 102)
        val ready = Row("ready", 101)
        assertTrue(queue.pick(1, listOf(study)).isEmpty())
        assertEquals(listOf(ready), queue.pick(2, listOf(stale, ready)) { it !== stale })
        assertEquals(listOf(study), queue.pick(100, emptyList(), true))
        assertFalse(queue.hasWaiting())
    }

    @Test fun aNewGenerationRevokesOnlyTheOldRowsRightToHandoff() {
        val original = DynamicAltTokenRegistry.DynToken(mint = "Aate9774Lease" + System.nanoTime(),
            chainId = "solana", symbol = "LEASE", name = "LEASE", price = 1.0)
        val newer = original.copy(price = 1.2)
        try {
            assertTrue(DynamicAltTokenRegistry.markEvaluationStarted6567(original))
            assertTrue(DynamicAltTokenRegistry.ownsEvaluation9774(original))
            assertTrue(DynamicAltTokenRegistry.markEvaluationStarted6567(newer))
            assertFalse(DynamicAltTokenRegistry.ownsEvaluation9774(original))
            assertFalse(DynamicAltTokenRegistry.releaseEvaluationForRetry7418(original, "REPLACED"))
            assertTrue(DynamicAltTokenRegistry.ownsEvaluation9774(newer))
        } finally {
            DynamicAltTokenRegistry.releaseEvaluationForRetry7418(newer, "DONE")
            DynamicAltTokenRegistry.releaseEvaluationForRetry7418(original, "DONE")
        }
        assertFalse(DynamicAltTokenRegistry.ownsEvaluation9774(newer))
    }

    @Test fun bothBookAndExactOwnerAreCheckedBetweenRefreshAndHandoff() {
        val scan = File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
            .substringAfter("private suspend fun runDynamicTokenScan()").substringBefore("private suspend fun runScanCycle()")
        assertTrue(scan.contains("for ((visited, tok) in (priced9774 + unpriced9774).withIndex())"))
        assertTrue(scan.indexOf("if (window.due(") in 0 until scan.indexOf("refreshPriceForMintBlocking(tok."))
        assertTrue(scan.contains("RuntimeModeAuthority.isPaper() != window.paper"))
        assertTrue(scan.contains("DynamicAltTokenRegistry.ownsEvaluation9774(row)"))
        assertTrue(scan.contains("pending[row.canonicalIdentity6544] === row"))
        val handoff = scan.substringAfter("refreshSelected9764(topDyn)").substringBefore("executeSignal(sig.copy")
        assertTrue(handoff.indexOf("if (!pass.current()) return") in 0 until handoff.indexOf("pending.remove("))
        assertTrue(handoff.lastIndexOf("if (!currentOwner(sig)) continue") in 0 until handoff.indexOf("pending.remove("))
        assertTrue(scan.contains("if (final) uniqueDynSignals6567.filterNot"))
        assertTrue(scan.contains("signalAtMs9774 = s7391.signalAtMs9774"))
        assertTrue(scan.contains("scanEpoch9769 = pass.epoch"))
    }
}
