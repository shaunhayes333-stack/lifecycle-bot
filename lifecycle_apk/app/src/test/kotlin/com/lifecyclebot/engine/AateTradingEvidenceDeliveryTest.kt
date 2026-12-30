package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666 as Buyers
import com.lifecyclebot.engine.truth.ChartTurn9727 as Turns
import com.lifecyclebot.engine.truth.HolderReadQueue9882
import com.lifecyclebot.engine.truth.InputLanded9411 as Inputs
import com.lifecyclebot.engine.truth.OnChainHolderConcentration7379 as Holders
import com.lifecyclebot.engine.truth.ProofLanded9409 as Proof
import com.lifecyclebot.engine.truth.TradeTape8100 as Tape
import com.lifecyclebot.network.HeliusWebSocket
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class AateTradingEvidenceDeliveryTest {
    private val t = 1_798_570_000_000L
    private val mint = "M".repeat(39) + "pump"

    @After fun reset() {
        Proof.rerun9409 = null
        Turns.resetForTest()
        Tape.resetForTest8100()
        Buyers.clearForTest()
    }

    @Test fun birthSupplyAndLiquidityAreDistinctEvenInsideOneMillisecond() {
        val keys = mutableListOf<Long>()
        Proof.rerun9409 = { _, key -> keys += key }
        val m = "three_inputs"
        Inputs.noteOpinions9411(m, listOf("MCAP_UNHYDRATED_DEFER", "LIQ_UNHYDRATED_DEFER", "BIRTH_METADATA_HYDRATING"), t)
        Inputs.landed9411(m, Inputs.MCAP_9411, t + 1, capReadable9422 = false)
        Inputs.landed9411(m, Inputs.BIRTH_9411, t - 1)
        assertTrue(keys.isEmpty())
        for (kind in listOf(Inputs.LIQ_9411, Inputs.MCAP_9411, Inputs.BIRTH_9411)) {
            Inputs.landed9411(m, kind, t + 1)
            Inputs.landed9411(m, kind, t + 2)
        }
        assertEquals(3, keys.size)
        assertEquals(3, keys.toSet().size)
    }

    @Test fun onlyACurrentPositiveReserveCanSpendALiquidityWake() {
        val m = "zero_reserve"
        Inputs.noteOpinions9411(m, listOf("LIQ_UNHYDRATED_DEFER"), t)
        fun answers(at: Long, real: Double) = Inputs.curveAnswers9411(m, Inputs.LIQ_9411, at, real, t)
        assertFalse(answers(t, 0.0))
        assertFalse(answers(t, Double.NaN))
        assertFalse(answers(t + 1, 1.0))
        assertFalse(answers(t - 300_001, 1.0))
        assertTrue(answers(t - 1, 1.0))
    }

    @Test fun repeatedCurveEventsCannotExhaustThePendingBirthReview() {
        val deliveries = mutableListOf<Long>()
        Proof.rerun9409 = { _, key -> deliveries += key }
        val m = "pending_birth"
        Inputs.noteOpinions9411(m, listOf("BIRTH_METADATA_HYDRATING"), t - 300_001L)
        Inputs.noteOpinions9411(m, listOf("BIRTH_METADATA_HYDRATING"), t)
        repeat(6) { i ->
            Inputs.noteOpinions9411(m, listOf("LIQ_UNHYDRATED_DEFER"), t + i * 11_000L)
            Inputs.landed9411(m, Inputs.LIQ_9411, t + i * 11_000L + 1)
        }
        assertEquals(2, deliveries.size)
        Inputs.landed9411(m, Inputs.BIRTH_9411, t + 70_000)
        assertEquals(3, deliveries.size)
    }

    private fun verdict(pct: Double) = Holders.Verdict8418(pct, true, 12, 0, 0, 0)

    @Test fun aReservedFinalReviewBelongsToActualHolderEvidence() {
        val m = "holder_answer"
        val now = System.currentTimeMillis() - 1_000
        val keys = mutableListOf<Long>()
        SafetyProofPriority8310.noteDeferred8310(m, "ADMISSION_HOLDER_DATA_UNKNOWN", now)
        Proof.awaitingHolders(m, now)
        Proof.rerun9409 = { _, key -> keys += key }
        repeat(5) { Proof.landed9409(m, now + it) }
        assertEquals(2, keys.size)
        assertNull(Holders.accept9410(m, verdict(5.0), 0L))
        assertNull(Holders.accept9410(m, verdict(5.0), now + 60_000))
        assertTrue(Proof.stillWaiting(m, now + 4))
        val current = Holders.accept9410(m, verdict(94.0), now + 1)
        assertNotNull(current)
        assertEquals(current, Holders.accept9410(m, verdict(5.0), now))
        assertEquals(94.0, Holders.peek8522(m, 120_000L, now + 4)!!.pct, 0.0)
        Proof.landed9409(m, now + 4)
        Proof.landed9409(m, now + 5)
        assertEquals(3, keys.toSet().size)
        assertFalse(Proof.stillWaiting(m, now + 6))
    }

    @Test fun aFailedDispatchDoesNotConsumeTheLanding() {
        val m = "failed_delivery"
        val reason = listOf("NATIVE_AGE_UNOBSERVED_DEFER")
        Inputs.noteOpinions9411(m, reason, t)
        Proof.rerun9409 = { _, _ -> error("offline") }
        Inputs.landed9411(m, Inputs.BIRTH_9411, t + 1)
        var runs = 0
        Proof.rerun9409 = { _, _ -> runs++ }
        Inputs.landed9411(m, Inputs.BIRTH_9411, t + 2)
        assertEquals(1, runs)
    }

    private class Read(val n: Int) : Runnable { override fun run() {} }

    @Test fun saturatedLiveProofGetsOneBoundedRetryAndExpiredWorkIsReleased() {
        val dropped = mutableListOf<Int>()
        val live = mutableSetOf(1, 2, 3, 4, 5)
        val q = HolderReadQueue9882(2, { (it as Read).n in live }, { dropped += (it as Read).n })
        assertTrue(q.offer(Read(1)))
        assertTrue(q.offer(Read(2)))
        val next = Read(3)
        assertFalse(q.offer(next))
        assertTrue(q.deferLive(next))
        assertFalse(q.deferLive(Read(0)))
        assertTrue(q.deferLive(Read(4)))
        assertFalse(q.deferLive(Read(5)))
        live.remove(4)
        assertEquals(2, (q.poll(10L, TimeUnit.MILLISECONDS) as Read).n)
        assertEquals(3, (q.take() as Read).n)
        assertEquals(1, (q.poll() as Read).n)
        assertEquals(listOf(4), dropped)
        assertTrue(q.isEmpty())
    }

    @Test fun currentPriceWakesOnlyAnExistingMarketWaitAndConsumesOneTurn() {
        var wakes = 0
        Turns.dispatchGreen = { _, wake -> wakes++; wake.taken() }
        Turns.refused(mint, "EXECUTION_ECONOMICS_8136", t)
        assertFalse(Turns.onPriceAdvanced(mint, t, t + 2_000))
        assertFalse(Turns.onPriceAdvanced(mint, t + 3_000, t + 2_000))
        assertFalse(Turns.onPriceAdvanced(mint, t + 1, t + 7_000))
        assertTrue(Turns.onPriceAdvanced(mint, t + 8_000, t + 8_001))
        assertFalse(Turns.onPriceAdvanced(mint, t + 9_000, t + 9_001))
        Turns.refused(mint, Turns.NATIVE_PRESSURE, t + 10_000)
        assertFalse(Turns.onPriceAdvanced(mint, t + 12_000, t + 12_001))
        Turns.refused("another", "SAFETY_REFUSED_8136", t)
        assertFalse(Turns.onPriceAdvanced("another", t + 13_000, t + 13_001))
        assertEquals(1, wakes)
    }

    @Test fun signedDemandCanReopenCurrentStageWithoutAGreenChart() {
        var wakes = 0
        Turns.dispatchGreen = { _, wake -> wakes++; wake.taken() }
        Turns.refused(mint, "NO_PLAN_WAIT_7739:CURRENT_STAGE_NOT_TURNING_UP", t)
        repeat(6) { i ->
            val at = t + 1_000L * i
            Buyers.note(mint, "ABCDEF"[i].toString().repeat(43), 1.0, true, at, "own_$i")
            Tape.note8100(mint, 1e-6, 1.0, true, at)
        }
        assertTrue(Turns.onTrade(mint, t + 5_001) { _, _ -> false })
        assertFalse(Turns.onTrade(mint, t + 6_001) { _, _ -> false })
        assertEquals(1, wakes)
    }

    @Test fun aDesiredMintCanOwnOnlyOnePendingRequestAndOneActiveAck() {
        val ws = HeliusWebSocket(apiKey = "", onSwap = { _, _, _, _, _, _ -> },
            onLargeWalletMove = { _, _, _, _ -> }, onLog = {})
        val now = System.currentTimeMillis()
        assertFalse(ws.reservePendingMint(mint, 91, now))
        ws.subscribeToken(mint)
        assertTrue(ws.reservePendingMint(mint, 91, now))
        assertFalse(ws.reservePendingMint(mint, 92, now + 1))
        val parse = HeliusWebSocket::class.java.getDeclaredMethod("parseMessage", String::class.java)
        parse.isAccessible = true
        parse.invoke(ws, """{"jsonrpc":"2.0","id":91,"result":47}""")
        assertFalse(ws.reservePendingMint(mint, 93, now + 2))
    }
}
