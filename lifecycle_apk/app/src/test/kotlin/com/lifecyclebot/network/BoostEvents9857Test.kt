package com.lifecyclebot.network

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9861 (R402) — PumpSwap's boost buy-and-burn, decoded per coin from pump.fun's pump_amm IDL layout. */
class BoostEvents9857Test {
    private fun le(v: Long) = ByteArray(8) { i -> ((v shr (8 * i)) and 0xff).toByte() }
    private val mint = ByteArray(32) { (it + 1).toByte() }
    private val pool = ByteArray(32) { (it + 100).toByte() }
    private val disc = byteArrayOf(63, 69, 28, 22, 48, 92, 194.toByte(), 185.toByte())
    private val tag = byteArrayOf(0xe4.toByte(), 0x45, 0xa5.toByte(), 0x2e, 0x51, 0xcb.toByte(), 0x9a.toByte(), 0x1d)
    // timestamp, mint, bonding_curve, pool, authority, requested, used, burned, virtual_quote_reserves (i128), real_after, base_after, vault_remaining
    private val body = le(1_798_470_000L) + mint + ByteArray(32) + pool + ByteArray(32) + le(5_000_000L) + le(4_900_000L) + le(123_456L) +
        ByteArray(16) + le(1L) + le(2L) + le(77_000_000L)

    @Test fun theLogFormAndTheInnerInstructionFormDecodeTheSameEvent() {
        assertEquals(BoostEvents9857.BOOST_BODY_9857, body.size)
        val e = BoostEvents9857.decode9857(disc + body) as BoostEvents9857.Boost9857
        assertEquals(1_798_470_000L, e.tsSec); assertEquals(4_900_000L, e.usedLamports); assertEquals(123_456L, e.burned)
        assertEquals(77_000_000L, e.vaultRemaining)
        assertEquals(io.github.novacrypto.base58.Base58.base58Encode(mint), e.mint)
        assertEquals(io.github.novacrypto.base58.Base58.base58Encode(pool), e.pool)
        assertEquals(e, BoostEvents9857.decode9857(tag + disc + body))
        assertNull("a short body is not read", BoostEvents9857.decode9857(disc + body.copyOfRange(0, 199)))
    }

    @Test fun aBoostTransactionIsNeverABuyersPrint() {
        val line = "Program data: " + java.util.Base64.getEncoder().encodeToString(disc + body)
        assertTrue(BoostEvents9857.boostTx9857(listOf(line)))
        assertTrue(BoostEvents9857.boostTx9857(listOf(BoostEvents9857.INSTRUCTION_LINE_9857)))
        assertFalse(BoostEvents9857.boostTx9857(listOf("Program log: Instruction: Buy")))
        assertTrue(PumpSwapTape8307.swapsInLogs8307(listOf(BoostEvents9857.INSTRUCTION_LINE_9857, line)).isEmpty())
    }

    @Test fun theEventInATransactionsInnerInstructionsIsRead() {
        val tx = JSONObject().put("meta", JSONObject().put("innerInstructions", JSONArray().put(JSONObject().put("instructions",
            JSONArray().put(JSONObject().put("data", io.github.novacrypto.base58.Base58.base58Encode(tag + disc + body))))))) 
        assertEquals(77_000_000L, BoostEvents9857.innerBoosts9857(tx).single().vaultRemaining)
    }

    @Test fun eachCoinsWindowRunsWhileItsVaultBuysAndEndsWhenItIsEmptyOrQuiet() {
        assertNull("no record: R278's fixed window answers", BoostEvents9857.runningPure9857(0L, 0L, null, 5L))
        assertTrue(BoostEvents9857.runningPure9857(0L, 1_000L, 5L, 30_000L)!!)
        assertFalse("quiet past a minute", BoostEvents9857.runningPure9857(0L, 1_000L, 5L, 1_000L + BoostEvents9857.QUIET_MS_9857 + 1)!!)
        assertFalse("vault empty", BoostEvents9857.runningPure9857(0L, 1_000L, 0L, 2_000L)!!)
        assertTrue("set up, no buy yet", BoostEvents9857.runningPure9857(1_000L, 0L, null, 60_000L)!!)
    }

    @Test fun theChainsWindowAnswersBeforeTheFixedFiveMinutes() {
        val c = com.lifecyclebot.engine.truth.ChartDirection9607
        assertFalse("chain says over inside 5 minutes", c.boostNow9857(false, graduatedAtMs = 1_000L, mayhem = false, nowMs = 60_000L))
        assertTrue("chain says running past 5 minutes", c.boostNow9857(true, graduatedAtMs = 1_000L, mayhem = false, nowMs = 400_000L))
        assertTrue("no chain record: the fixed window", c.boostNow9857(null, graduatedAtMs = 1_000L, mayhem = false, nowMs = 60_000L))
        val ws = File("src/main/kotlin/com/lifecyclebot/network/HeliusWebSocket.kt").readText()
        assertTrue(ws.contains("BoostEvents9857.onLogs9857(mint, sig, (0 until logs.length()).map { logs.optString(it, \"\") }, value.toString().length)) return"))
        assertTrue(File("src/main/kotlin/com/lifecyclebot/network/FreeTape9725.kt").readText()
            .contains("internal fun fullBoostReads9857(nowMs: Long): Boolean = wholeStreamAllowed9813(meteredNow9813(nowMs), mobileOn9813)"))
    }
}
