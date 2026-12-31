package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FilterLedger9078
import com.lifecyclebot.engine.truth.LanePocket8934
import com.lifecyclebot.network.QuoteTruth8952
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9110 — a filter stand-down, a pocket and a specialist proven on SOL-curve coins do not speak for paired coins: each
 * market is read on its own book.
 */
class Aate9110MarketBooksTest {
    private val f = FilterLedger9078
    private val t0 = 1_800_000_000_000L
    private val PAIRED = "Book9110paired aaaaaaaaaaaaaaaaaaaaaaaaaapump".replace(" ", "a")
    private val SOL_COIN = "Book9110solaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump"
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private fun row(i: Int, admitted: Boolean, reason: String, net: Double, mkt: String) =
        "{\"t\":${t0 + i * 60_000L},\"horizonMs\":3600000,\"mint\":\"M$i$reason$mkt\",\"lane\":\"EXPRESS\",\"admitted\":$admitted,\"reason\":\"$reason\"," +
            "\"net\":$net,\"cost\":3.0,\"laneExit9077\":{\"basis9286\":1,\"pathBasis9308\":\"OBSERVED_COMPLETION_9308_V1\",\"entryMs9308\":${t0 + i * 60_000L},\"deadlineMs9308\":${t0 + i * 60_000L + 1_200_000L},\"quoteMs9308\":${t0 + i * 60_000L + 60_000L},\"witnessMs9308\":${t0 + i * 60_000L + 60_000L},\"net\":$net,\"kind\":\"TP\",\"heldS\":60,\"resS\":30,\"design\":\"tp30/sl8/20m\"},\"mkt9107\":\"$mkt\"}"

    @Before fun fresh() { f.resetForTest9078(); QuoteTruth8952.resetForTest8952() }
    @After fun back() { f.resetForTest9078(); QuoteTruth8952.resetForTest8952() }

    @Test fun aStandDownIsReadOnTheCoinsOwnMarket() {
        assertEquals("EXPRESS", f.book9110("EXPRESS", "PUMP_SOL"))
        assertEquals("EXPRESS", f.book9110("EXPRESS", ""))
        assertEquals("EXPRESS~PAIRED", f.book9110("EXPRESS", "PUMP_PAIRED_ASSET"))
        for (i in 0 until 120) {
            f.learn9078(row(i, false, "NATIVE_NO_CONTINUATION", if (i % 3 == 0) -10.0 else 15.0, "PUMP_SOL"), load = false)
            if (i % 2 == 0) f.learn9078(row(i, true, "NATIVE_READY", if (i % 4 == 0) -12.0 else 10.0, "PUMP_SOL"), load = false)
        }
        assertTrue(f.refusesWinners9078("NATIVE_NO_CONTINUATION", "EXPRESS", t0, mint9110 = SOL_COIN))
        QuoteTruth8952.noteNonSol8952(PAIRED, QuoteTruth8952.OTHER, Double.NaN, t0)
        // superseded by V5.0.9744 — assertFalse("the SOL record does not stand the rule down for a paired coin", ...): a paired
        // coin whose lane has no paired record yet is read on the lane's pump.fun record (unknown is not "the rule holds")
        assertTrue("no paired record yet: the lane's pump.fun record is read",
            f.refusesWinners9078("NATIVE_NO_CONTINUATION", "EXPRESS", t0, mint9110 = PAIRED))
        // the paired market's own record, once it exists, decides for it: here its refused coins lose, so the rule holds
        for (i in 0 until 120) {
            f.learn9078(row(i, false, "NATIVE_NO_CONTINUATION", if (i % 3 == 0) 10.0 else -15.0, "PUMP_PAIRED_ASSET"), load = false)
            if (i % 2 == 0) f.learn9078(row(i, true, "NATIVE_READY", if (i % 4 == 0) -12.0 else 10.0, "PUMP_PAIRED_ASSET"), load = false)
        }
        assertFalse("its own 100+ graded coins now decide, against the pump.fun record",
            f.refusesWinners9078("NATIVE_NO_CONTINUATION", "EXPRESS", t0 + 1_000_000L, mint9110 = PAIRED))
        assertTrue("a SOL-curve coin is unchanged", f.refusesWinners9078("NATIVE_NO_CONTINUATION", "EXPRESS", t0 + 1_000_000L, mint9110 = SOL_COIN))
        assertTrue(f.statusLine9078().contains("EXPRESS~PAIRED{"))
    }

    /** V5.0.9957 — the ledger comes back from its own file exactly as it was, without the research file being read. */
    @Test fun theLedgerComesBackFromItsOwnFile9957() {
        for (i in 0 until 120) {
            f.learn9078(row(i, false, "NATIVE_NO_CONTINUATION", if (i % 3 == 0) -10.0 else 15.0, "PUMP_SOL"), load = false)
            if (i % 2 == 0) f.learn9078(row(i, true, "NATIVE_READY", if (i % 4 == 0) -12.0 else 10.0, "PUMP_SOL"), load = false)
        }
        val before = f.statusLine9078()
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(bytes).use { f.write9957(it) }
        f.resetForTest9078()
        assertTrue(f.read9957(java.io.DataInputStream(java.io.ByteArrayInputStream(bytes.toByteArray()))))
        assertEquals(before, f.statusLine9078())
        assertTrue(f.refusesWinners9078("NATIVE_NO_CONTINUATION", "EXPRESS", t0, mint9110 = SOL_COIN))
        // a coin already counted stays counted once
        val coins = f.statusLine9078().substringBefore(' ')
        f.learn9078(row(0, false, "NATIVE_NO_CONTINUATION", -10.0, "PUMP_SOL"), load = false)
        assertEquals(coins, f.statusLine9078().substringBefore(' '))
        assertFalse(f.read9957(java.io.DataInputStream(java.io.ByteArrayInputStream(byteArrayOf(0, 0, 0, 1)))))
        assertTrue(src("engine/truth/FilterLedger9078.kt").contains("if (loadSnapshot9957()) {"))
    }

    @Test fun aPairedCoinsPocketsAreItsOwn() {
        assertEquals("origin=PUMP", LanePocket8934.features8934(SOL_COIN, "", "", Double.NaN, Double.NaN, Double.NaN, Double.NaN).first())
        QuoteTruth8952.noteNonSol8952(PAIRED, QuoteTruth8952.OTHER, Double.NaN, t0)
        assertEquals("origin=PUMP_PAIRED", LanePocket8934.features8934(PAIRED, "", "", Double.NaN, Double.NaN, Double.NaN, Double.NaN).first())
    }

    @Test fun wired() {
        assertTrue(src("engine/SpecialistBrainBridge7542.kt").contains("FilterLedger9078.refusesWinners9078(rule, lane, mint9110 = ts.mint)"))
        assertTrue(src("engine/BotService.kt").contains("FilterLedger9078.refusesWinners9078(rule, l, mint9110 = mint)"))
        assertTrue(src("engine/truth/SpecialistMiner7972.kt").contains("put(\"mkt\", try { com.lifecyclebot.network.MarketKey9107.of9107(ts.mint) }"))
    }
}
