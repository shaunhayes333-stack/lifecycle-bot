package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.HeliusSwapCandles7819
import com.lifecyclebot.engine.truth.TradeTape8100
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

/** Tape recovery must not turn an authenticated swap into anonymous volume. */
class Aate9877HeliusBuyerIdentityTest {
    private val mint = "M".repeat(32)
    private val pool = "P".repeat(32)
    @Before fun reset() { BuyerFlow8666.clearForTest(); TradeTape8100.resetForTest8100() }
    @After fun cleanup() = reset()

    private fun transfer(wallet: String, sig: String, time: Long) = JSONObject()
        .put("feePayer", wallet).put("signature", sig).put("timestamp", time / 1000)
        .put("tokenTransfers", JSONArray().put(JSONObject().put("mint", mint)
            .put("fromUserAccount", pool).put("toUserAccount", wallet).put("tokenAmount", 1000)))
        .put("nativeTransfers", JSONArray().put(JSONObject().put("fromUserAccount", wallet)
            .put("toUserAccount", pool).put("amount", 1_000_000_000)))

    private fun parsed(payer: String, owner: String, sig: String, at: Long) = JSONObject()
        .put("feePayer", payer).put("signature", sig).put("timestamp", at / 1000)
        .put("events", JSONObject().put("swap", JSONObject()
            .put("nativeInput", JSONObject().put("account", owner).put("amount", 1_000_000_000))
            .put("tokenOutputs", JSONArray().put(JSONObject().put("mint", mint).put("userAccount", owner)
                .put("rawTokenAmount", JSONObject().put("tokenAmount", "1000000000").put("decimals", 6))))))

    @Test fun payerAloneIsNotBuyerIdentity() {
        val now = System.currentTimeMillis()
        val a = "A".repeat(32); val b = "B".repeat(32)
        val prints = HeliusSwapCandles7819.parseSwapPrints7819(JSONArray()
            .put(parsed(a,a,"direct",now-2000)).put(parsed(a,b,"relayed",now-1000))
            .put(transfer(a,"",now-1000)), mint)
        assertEquals(listOf(a, "", ""), prints.map { it.wallet })
        assertEquals(prints[0].priceSol, prints[1].priceSol, 0.0)
    }

    @Test fun threeVerifiedWalletsReachTheExistingDemandGateWithoutDoubleVolume() {
        val now = System.currentTimeMillis()
        val prints = HeliusSwapCandles7819.parseSwapPrints7819(JSONArray()
            .put(transfer("A".repeat(32),"one",now-8000))
            .put(transfer("B".repeat(32),"two",now-6000))
            .put(parsed("C".repeat(32),"C".repeat(32),"three",now-3000)), mint)
        assertEquals(3, prints.size)
        // Frozen parent discarded these exact identities on delivery.
        assertEquals(3, HeliusSwapCandles7819.tapeBackfill8307(mint, prints.map { it.copy(wallet = "") }, pool))
        val before = BuyerFlow8666.read(mint, now)!!
        assertEquals(0, before.distinctBuyers60s)
        val wave = ChartDirection9607.Wave9735(3, 3.0, 0.0, .85, .15)
        assertEquals(ChartDirection9607.NO_BUYERS_REASON_9735,
            ChartDirection9607.demandWait(ChartDirection9607.walletCapped9826(wave, before.distinctBuyers60s, before.atMs, now)))
        // Existing signed rows acquire their proven identity without another trade.
        assertEquals(0, HeliusSwapCandles7819.tapeBackfill8307(mint, prints, pool))
        val after = BuyerFlow8666.read(mint, System.currentTimeMillis())!!
        assertEquals(3, after.distinctBuyers60s)
        assertEquals(before.netSol60s, after.netSol60s, 0.0)
        assertEquals(before.txPerMin, after.txPerMin, 0.0)
        assertNull(ChartDirection9607.demandWait(ChartDirection9607.walletCapped9826(wave, after.distinctBuyers60s, after.atMs, System.currentTimeMillis())))
    }

    @Test fun repeatedWalletStaysRefused() {
        val now = System.currentTimeMillis()
        val wallet = "A".repeat(32)
        val prints = HeliusSwapCandles7819.parseSwapPrints7819(JSONArray()
            .put(transfer(wallet,"one",now-9000)).put(transfer(wallet,"two",now-6000))
            .put(transfer(wallet,"three",now-3000)), mint)
        assertEquals(3, HeliusSwapCandles7819.tapeBackfill8307(mint, prints, pool))
        val after = BuyerFlow8666.read(mint, System.currentTimeMillis())!!
        assertEquals(1, after.distinctBuyers60s)
        assertEquals(ChartDirection9607.NO_BUYERS_REASON_9735,
            ChartDirection9607.demandWait(ChartDirection9607.walletCapped9826(
                ChartDirection9607.Wave9735(3,3.0,0.0,.85,.15),after.distinctBuyers60s,after.atMs,System.currentTimeMillis())))
    }
}
