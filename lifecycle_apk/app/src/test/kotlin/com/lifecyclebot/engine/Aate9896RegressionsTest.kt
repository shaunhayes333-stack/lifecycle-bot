package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.AddressMap9729
import com.lifecyclebot.engine.truth.CoinLife9603
import com.lifecyclebot.engine.truth.HolderReadQueue9882
import com.lifecyclebot.network.CoinSocketRecovery9875
import com.lifecyclebot.network.ExactProviderReads9865
import com.lifecyclebot.network.OwnFeed9723
import com.lifecyclebot.network.ProviderReadSingleFlight9865
import com.lifecyclebot.network.QuoteTruth8952
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * V5.0.9896 (R950) — the regressions found in the 30 Dec rules and data-supply check, each on its own coin or feed:
 * STRUCTURAL_RISK_8136 on curve coins and its pooled record, the quiet wait at signing (R243 / R252), the live new leg's own
 * wave read (R310 / R403), the holder read's order (R76), the free program tape's host, the shared price read, a missed
 * signed trade, the proof re-run after a mode switch, FUeQC7's mark, the quote book's restore and the smart-money regrade.
 */
class Aate9896RegressionsTest {
    private fun src(path: String) = File("src/main/kotlin/com/lifecyclebot/$path").readText()

    @Test fun aCurveCoinIsNeverAThinPoolAndNoPooledRecordDecidesTheStructure() {
        val router = src("engine/TokenMetricStageRouter.kt")
        assertTrue(router.contains("val onActiveCurve8698 = activeCurve9896(ts, now)"))
        assertTrue(router.substringAfter("private fun activeCurve9896(").substringBefore("\n    }").contains("PumpCurveKeys7269.keyFor(ts.mint) != null"))
        val adm = src("engine/truth/CandidateAdmission8136.kt")
        val block = adm.substringAfter("c.structuralRisk?.let {").substringBefore("// 2. candidate-specific loss patterns.")
        assertFalse(block.contains("structureBindsByRecord8755"))
        assertFalse(block.contains("selectionGateRetired8696"))
        assertTrue(adm.contains("structureOwnBuyers9896 = fit?.stage == com.lifecyclebot.engine.TokenMetricStageRouter.Stage.RUG_PRONE &&"))
    }

    @Test fun theQuietReadBindsAtSigning() {
        val send = src("engine/truth/TradePlan7739.kt").substringAfter("private fun stageRefusalNow8850(").substringBefore("val moved =")
        assertTrue(send.contains("val nowMs = if (ChartDirection9607.seeQuiet9771(ts, seenAtMs)) System.currentTimeMillis() else seenAtMs"))
        assertTrue(send.contains("ChartDirection9607.quietOf9771(ts, nowMs)?.let { reason ->"))
        assertFalse(send.contains("ENTRY_QUIET_ADVISORY_9882"))
    }

    @Test fun liveAndPaperReadTheSameNewLeg() {
        val leg = src("engine/truth/SameLeg9847.kt")
        assertFalse(leg.contains("ownDemandNow9882"))
        assertEquals(2, Regex("ChartDirection9607\\.runNow9840\\(ts, nowMs\\)").findAll(leg).count())
    }

    private data class Job(val mint: String) : Runnable { override fun run() {} }

    @Test fun backgroundHolderReadsAreServedNewestFirstAndTheOldestIsDropped() {
        val dropped = mutableListOf<String>()
        val q = HolderReadQueue9882(3, { (it as Job).mint.startsWith("live") }, { dropped += (it as Job).mint })
        assertTrue(q.offer(Job("b1"))); assertTrue(q.offer(Job("b2"))); assertTrue(q.offer(Job("b3")))
        assertEquals("the coin asked last is read first", "b3", (q.poll() as Job).mint)
        assertTrue(q.offer(Job("b4"))); assertTrue(q.offer(Job("b5")))
        assertEquals("full: the oldest background read is dropped", listOf("b1"), dropped)
        assertEquals("b5", (q.poll() as Job).mint)
        assertTrue(q.offer(Job("live1")))
        assertEquals("a read a live coin waits on goes ahead of background reads", "live1", (q.poll() as Job).mint)
        assertEquals("b4", (q.poll() as Job).mint)
        assertEquals("b2", (q.poll() as Job).mint)
    }

    @Test fun theProgramTapeStaysOnTheFreeNodeUntilItLosesALink() {
        val p = CoinSocketRecovery9875()
        val at = 1_800_000_000_000L
        assertEquals(OwnFeed9723.SOCKET_URL, p.freeEndpoint(at, OwnFeed9723.SOCKET_URL))
        assertEquals("a successor while the node carries stays on it", OwnFeed9723.SOCKET_URL, p.freeEndpoint(at + 20_000, OwnFeed9723.SOCKET_URL))
        assertTrue(p.freeLost(at + 30_000, OwnFeed9723.SOCKET_URL, OwnFeed9723.SOCKET_URL))
        assertEquals(CoinSocketRecovery9875.PUBLICNODE, p.freeEndpoint(at + 30_001, OwnFeed9723.SOCKET_URL))
        assertTrue(p.freeLost(at + 40_000, CoinSocketRecovery9875.PUBLICNODE, OwnFeed9723.SOCKET_URL))
        assertEquals(OwnFeed9723.SOCKET_URL, p.freeEndpoint(at + 40_001, OwnFeed9723.SOCKET_URL))
        val tape = src("network/FreeTape9725.kt")
        assertTrue(tape.contains("val endpoint9875 = hosts9896.freeEndpoint(System.currentTimeMillis(), OwnFeed9723.SOCKET_URL)"))
        assertTrue(tape.contains("if (ownLoss && host != null) hosts9896.freeLost(System.currentTimeMillis(), host, OwnFeed9723.SOCKET_URL)"))
    }

    @Test fun aJoinerWhoseSharedReadIsLateMakesItsOwnRead() {
        val reads = ExactProviderReads9865<String>()
        val key = ProviderReadSingleFlight9865.Key("keyless-price:fixture", "/price?ids=late9896")
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val owner = thread { reads.read(key, 5_000L) { entered.countDown(); release.await(5, TimeUnit.SECONDS); "owner" } }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertEquals("its own observation, not null", "own", reads.read(key, 20L) { "own" })
        } finally { release.countDown(); owner.join(5_000) }
    }

    @Test fun aSignedTradeTheBookMissedIsAddedOnce() {
        BuyerFlow8666.clearForTest()
        val mint = "Missed9896aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        val now = System.currentTimeMillis()
        val w = "W".repeat(43)
        fun added() = Regex("missedAdded9896=(\\d+)").find(BuyerFlow8666.statusLine8790())!!.groupValues[1].toLong()
        fun accepted() = Regex("accepted=(\\d+)").find(BuyerFlow8666.statusLine8790())!!.groupValues[1].toLong()
        val a0 = added(); val n0 = accepted()
        assertFalse("no chain time: never dated now", BuyerFlow8666.noteMissedSigned9896(mint, w, "sigA", 0.5, true, 0L, now, now, true))
        assertTrue(BuyerFlow8666.noteMissedSigned9896(mint, w, "sigA", 0.5, true, now - 2_000L, now, now, true))
        assertFalse("already in the book", BuyerFlow8666.noteMissedSigned9896(mint, w, "sigA", 0.5, true, now - 2_000L, now, now, true))
        assertEquals(a0 + 1, added())
        assertEquals("counted once as a trade", n0 + 1, accepted())
        BuyerFlow8666.clearForTest()
    }

    @Test fun aLandedProofRunsTheCoinAfterAModeSwitch() {
        val bs = src("engine/BotService.kt")
        val wire = bs.substringAfter("com.lifecyclebot.engine.truth.ProofLanded9409.rerun9409 = { mint, slot ->").substringBefore("\n        }")
        assertFalse(wire.contains("cfg.paperMode"))
        assertTrue(bs.contains("private fun cycleCfg8779(fallback: BotConfig): BotConfig"))
    }

    @Test fun fUeQC7sLifeIsReadOnItsOwnTrades() {
        // FUeQC7 (+385 % runner): refused at "0.01 of a peak 976 min old" from a USD mark ten times under its own trades.
        // V5.0.9909 (R603) supersedes the 9896 mark mend: the life read takes no mark at all, only the coin's own trades.
        val now = 1_798_480_000_000L
        com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909(); CoinLife9603.resetForTest9603()
        val bg = CoinLife9603.background9603; CoinLife9603.background9603 = false
        try {
            val m = "FUeQC7-9909"
            com.lifecyclebot.engine.truth.CoinRecord9909.trade9909(m, 1.0e-7, now - 1_000 * 60_000L)   // first print
            com.lifecyclebot.engine.truth.CoinRecord9909.trade9909(m, 6.53e-7, now - 976 * 60_000L)    // its peak
            com.lifecyclebot.engine.truth.CoinRecord9909.trade9909(m, 6.4e-7, now - 975 * 60_000L)
            com.lifecyclebot.engine.truth.CoinRecord9909.trade9909(m, 0.63e-7, now - 10_000L)          // its own newest trade
            val life = CoinLife9603.observe9603(m, now)
            assertEquals(0.63 / 6.4, life.share, 1e-9)
        } finally { CoinLife9603.background9603 = bg; CoinLife9603.resetForTest9603(); com.lifecyclebot.engine.truth.CoinRecord9909.resetForTest9909() }
    }

    @Test fun aFullQuoteBookKeepsWhatFitsInsteadOfFailing() {
        val book = QuoteTruth8952.PairBook9729()
        val quote = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"
        val disk = LinkedHashMap<String, String>()
        repeat(48_010) { i -> disk[AddressMap9729.encode(longArrayOf(9L, 8L, 9896L, i.toLong()), 0)] = quote }
        assertEquals("the ten rows past the book's size are left, the rest loaded", 10, book.restoreAbsent9865(disk))
        assertEquals(48_000, book.size)
    }

    @Test fun aRegradeKeepsTheCoinsOwnProvenBuys() {
        val sm = src("engine/truth/SmartMoney8756.kt")
        assertTrue(sm.contains("if (s.grade !== grade) carry9896(s, grade)"))
        assertTrue(sm.contains("s.buys.removeAll { it.second !in grade.wallets }"))
        assertFalse(sm.contains("s.buys.clear(); s.fired = false; s.grade = grade"))
    }
}
