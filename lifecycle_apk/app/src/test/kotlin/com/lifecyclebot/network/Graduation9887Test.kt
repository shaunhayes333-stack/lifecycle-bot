package com.lifecyclebot.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9889 (R404) — pump.fun's CompletePumpAmmMigrationEvent names the coin's pool and the reserves it opens with. */
class Graduation9887Test {
    private fun le(v: Long) = ByteArray(8) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun keyBytes(seed: Int) = ByteArray(32) { (seed + it * 7).toByte() }

    private fun event(mint: ByteArray, pool: ByteArray, quote: ByteArray, tokens: Long, sol: Long): String {
        val b = java.io.ByteArrayOutputStream()
        b.write(byteArrayOf(0xbd.toByte(), 0xe9.toByte(), 0x5d, 0xb9.toByte(), 0x5c, 0x94.toByte(), 0xea.toByte(), 0x94.toByte()))
        b.write(keyBytes(1)); b.write(mint); b.write(le(tokens)); b.write(le(sol)); b.write(le(15_000_000L))
        b.write(keyBytes(3)); b.write(le(1_798_500_000L)); b.write(pool); b.write(quote)
        return "Program data: " + java.util.Base64.getEncoder().encodeToString(b.toByteArray())
    }

    @Test fun theEventStatesPoolQuoteAndOpeningReserves() {
        val wsol = io.github.novacrypto.base58.Base58.base58Decode(ChainLaunchFeed8179.WSOL_8179)
        val line = event(keyBytes(9), keyBytes(5), wsol, 206_900_000_000_000L, 84_990_000_000L)
        val g = Graduation9887.decode9887(line, 1L)!!
        assertEquals(ChainLaunchFeed8179.WSOL_8179, g.quoteMint)
        assertTrue(g.solQuoted)
        assertEquals(84.99, g.quoteSol, 1e-9)
        assertEquals(84.99 / 206_900_000.0, g.priceSol, 1e-15)
        assertEquals(1_798_500_000L, g.atSec)
    }

    @Test fun aRecordedChainGraduationDecodesItsPoolAndQuote() {
        val rec = org.json.JSONObject(File("src/test/resources/own_feed_9723.json").readText()).getJSONArray("graduation")
        val g = (0 until rec.length()).mapNotNull { Graduation9887.decode9887(rec.getString(it), 1L) }.single()
        assertEquals("32L6SC5TcQ9shAsNVsVjvCpfGtHrMtCATuXTop9Apump", g.mint)
        assertEquals("3SBH53Y7ydQEbS2qkMEcatAFoYg8QgEN1C88eWuQzK9P", g.pool)
        assertEquals("EPfa8PHVPt99RMUsFy543qyqyqeuNzgxtxSP9NgYpump", g.quoteMint)   // a coin paired with another pump coin
        assertEquals(21_875_012_877_777L, g.baseRaw)
        assertEquals(56_808_864_884L, g.quoteRaw)
        assertTrue("paired: no SOL price at opening", g.priceSol.isNaN())
    }

    @Test fun aPairedCoinHasItsPoolButNoSolPrice() {
        val g = Graduation9887.decode9887(event(keyBytes(9), keyBytes(5), keyBytes(11), 1_000_000L, 1_000_000L), 1L)!!
        assertTrue(g.priceSol.isNaN())
        assertTrue(g.quoteSol.isNaN())
    }

    @Test fun otherLinesAndShortBodiesAreNotAGraduation() {
        assertNull(Graduation9887.decode9887("Program log: Instruction: Buy"))
        assertNull(Graduation9887.decode9887("Program data: " + java.util.Base64.getEncoder().encodeToString(ByteArray(120))))
    }

    @Test fun theMigrationHandlerAdmitsOnTheEventBeforeTheIndexerWait() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(s.contains("if (graduationAdmit9887(mint, grad9887, streamGeneration)) return@start"))
        assertTrue(s.contains("\"PUMP_GRADUATION_EVENT_9887\", g.pool, liqUsd, g.atSec * 1000L"))
        val f = File("src/main/kotlin/com/lifecyclebot/network/OwnFeed9723.kt").readText()
        assertTrue(f.contains("Graduation9887.decode9887(line, nowMs)?.let { Graduation9887.note9887(it) }"))
    }
}
