package com.lifecyclebot.network

import com.lifecyclebot.engine.truth.AddressText9729
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * V5.0.9890 (R700) — owner, 29 Dec 2026 04:51 (Brisbane): "still no "new paired tokens" on pump tuned to crypto and stocks".
 * His 29 Dec 04:46 report (5.0.9842): 66 paired launches in 528 s, 18 born unpriced; the BTC-quoted (9eds7vnM, 5jChmBGz,
 * 3C8UW8bK), SpaceX-quoted (HjDa1xro, B8PUTnCS, 48EEoPTS) and PUMP-quoted (BgaDc5X5, B67cvmiw, 7ADNRVei) coins never reached
 * a lane; 3jJW4yw9 (PUMP-quoted) was promoted twice and ended NO_PRICE both times.
 */
class Aate9890PairedBirthTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    private fun key(seed: Int) = ByteArray(32) { ((it * 7 + seed) % 251 + 1).toByte() }

    /** A CreateEvent laid out as pump.json states it, paired with [quote]. */
    private fun createEvent(quote: ByteArray, vTok: Long, vSol: Long, realTok: Long, supply: Long, vQuote: Long): ByteArray {
        val buf = ByteBuffer.allocate(600).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(byteArrayOf(27, 114, 169.toByte(), 77, 222.toByte(), 235.toByte(), 99, 118))
        for (s in listOf("Coin", "CN", "https://x")) { buf.putInt(s.length); buf.put(s.toByteArray()) }
        buf.put(key(1)); buf.put(key(2)); buf.put(key(3)); buf.put(key(4))   // mint, bonding_curve, user, creator
        buf.putLong(1_798_480_000L); buf.putLong(vTok); buf.putLong(vSol); buf.putLong(realTok); buf.putLong(supply)
        buf.put(key(5)); buf.put(0); buf.put(0)                            // token_program, is_mayhem_mode, is_cashback_enabled
        buf.put(quote); buf.putLong(vQuote); buf.putLong(0L); buf.put(0); buf.put(1)   // quote_mint, virtual_quote, fee bps, holder reward, depth
        return buf.array().copyOf(buf.position())
    }

    @Test fun aPairedCreateStatesItsTokenSideAndItsQuoteSideAtBirth() {
        val quote = key(9)
        val ev = ChainLaunchFeed8179.decodeCreateEvent8840(createEvent(quote, 1_073_000_000_000_000L, 0L, 793_100_000_000_000L,
            1_000_000_000_000_000L, 4_200_000_000_000L))!!
        assertEquals(AddressText9729.at(quote, 0), ev.quoteMint8952)
        assertEquals(1_073_000_000.0, ev.virtualTokens9723, 1e-3)
        assertEquals("real tokens at birth: the curve's progress is 0", 793_100_000.0, ev.realTokens9890, 1e-3)
        assertEquals("the quote's own virtual reserves, raw / 1e9", 4_200.0, ev.virtualQuote9890, 1e-9)
    }

    @Test fun aPairedBirthPriceUsesTheQuoteSideNotTheSolField() {
        assertEquals(4_200.0, OwnFeed9723.birthQuote9890(4_200.0, 30.0), 0.0)
        assertEquals("an older event with no quote side keeps its SOL field", 30.0, OwnFeed9723.birthQuote9890(Double.NaN, 30.0), 0.0)
        assertEquals(30.0, OwnFeed9723.birthQuote9890(0.0, 30.0), 0.0)
    }

    @Test fun theQuoteControlAccountListsEveryAllowedQuote() {
        val buf = ByteBuffer.allocate(8 + 96 + 4 + 3 * 40).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(byteArrayOf(56, 244.toByte(), 35, 238.toByte(), 193.toByte(), 213.toByte(), 162.toByte(), 201.toByte()))
        buf.put(key(1)); buf.put(key(2)); buf.put(ByteArray(32)); buf.putInt(3)
        for (k in 10..12) { buf.put(key(k)); buf.putLong(4_200_000_000_000L) }
        val listed = QuoteTruth8952.quoteControlMints9890(buf.array())!!
        assertEquals((10..12).map { AddressText9729.at(key(it), 0) }, listed)
        assertNull("another account is not a list", QuoteTruth8952.quoteControlMints9890(ByteArray(200)))
        assertNull("a list that runs past its data is refused", QuoteTruth8952.quoteControlMints9890(buf.array().copyOf(150)))
    }

    @Test fun everyListedQuoteNotAlreadyReadIsWarmed() {
        val due = PumpSwapTape8307.listedDue9890(listOf(ChainLaunchFeed8179.USDC_8179, "BTC", "SPCX", "NVDA"), setOf("NVDA")) { it == "SPCX" }
        assertEquals("USDC is a stable, NVDA is read by the in-use loop, SPCX is fresh", listOf("BTC"), due)
    }

    @Test fun theBirthIsWiredThroughTheLaunchPathInPlace() {
        val own = src("network/OwnFeed9723.kt")
        assertTrue(own.contains("if (!pricePaired9890(frame, ev, devBuy, nowMs)) { holdPaired9890(frame, ev, nowMs); continue }"))
        assertTrue("the old SOL-field birth price is gone", !own.contains("fun pricePaired9726("))
        val tape = src("network/HeliusCurveTape8354.kt")
        assertTrue(tape.contains("if (tx.trades.none { it.mint == ev.mint }) try {"))
        assertTrue(tape.contains("CurveProgress9108.note9108(ev.mint, ev.virtualTokens9723, ev.realTokens9890,"))
        val warm = src("network/PumpSwapTape8307.kt")
        assertTrue(warm.contains("OwnFeed9723.retryPaired9890(nowMs)"))
        assertTrue(warm.contains("QuoteTruth8952.readQuoteControlIfDue9890(nowMs)"))
        val bot = src("engine/BotService.kt")
        assertTrue(bot.contains("if (com.lifecyclebot.network.QuoteTruth8952.nonSol8952(mint)) com.lifecyclebot.engine.truth.CurveReserves7951.realSolFor9106(mint, 0.0) * solUsd"))
    }
}
