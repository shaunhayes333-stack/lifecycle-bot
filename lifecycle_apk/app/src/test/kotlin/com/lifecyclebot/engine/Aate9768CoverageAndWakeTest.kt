package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FloorWatch8856
import com.lifecyclebot.network.CurveTicks7968.PairedReads9768
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9768CoverageAndWakeTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    @After fun clear() { VenuePages9768.resetForTest9768(); FloorWatch8856.onCross9768 = null }

    @Test fun everyVenuePageIsReadInTurnAndAnEmptyVenueRestsButComesBack() {
        VenuePages9768.resetForTest9768()
        val n = VenuePages9768.PAGES_9768.size
        assertEquals(n, VenuePages9768.PAGES_9768.toSet().size)
        assertEquals(VenuePages9768.PAGES_9768, (1..n).map { VenuePages9768.next9768(1_000L) })
        val heaven = "dexes/heaven/pools?page=1"
        VenuePages9768.answered9768(heaven, 0, 1_000L)
        VenuePages9768.answered9768("dexes/orca/pools?page=1", null, 1_000L)   // a failed read is not an empty venue
        val second = (1 until n).map { VenuePages9768.next9768(2_000L) }
        assertTrue(heaven !in second); assertTrue("dexes/orca/pools?page=1" in second)
        assertTrue(heaven in (1..n).map { VenuePages9768.next9768(1_000L + VenuePages9768.EMPTY_REST_MS_9768) })
    }

    @Test fun theVenuePagesRunOnTheirOwnClockAndMeetTheSameFilter() {
        assertTrue(EstablishedIntake9273.isEstablished9273("scanVenuePages9768"))
        val s = src("engine/SolanaMarketScanner.kt")
        assertTrue(s.contains("deepScans += \"scanVenuePages9768\" to { scanVenuePages9768() }"))
        val body = s.substringAfter("private suspend fun scanMeteoraPoolsViaGecko(").take(5_000)
        assertTrue(body.indexOf("if (passesFilter(token))") in 1 until body.indexOf("emitWithRugcheck(token)"))
    }

    @Test fun aPairedReadWaitsForItsRateAndTheNewestReadWins() {
        val w = PairedReads9768(); val a = byteArrayOf(1); val b = byteArrayOf(2)
        w.keep("M", a, 1_000L); w.keep("M", a, 9_000L)
        assertEquals(1, w.due(16_000L).size)
        assertEquals("the same read does not get younger by being retried", 0, w.due(16_001L).size)
        w.keep("M", a, 20_000L); w.keep("M", b, 21_000L)
        assertArrayEquals(b, w.due(22_000L).single().second)
        w.drop("M"); assertEquals(0, w.due(22_000L).size)
        repeat(PairedReads9768.CAP + 5) { w.keep("C$it", a, 30_000L) }
        assertEquals(PairedReads9768.CAP, w.due(30_000L).size)
    }

    @Test fun aCrossingAsksForItsCoinsFullPassThroughTheLaunchDoor() {
        val f = src("engine/truth/FloorWatch8856.kt").substringAfter("private fun seat(").take(1_200)
        assertTrue(f.contains("onCross9768?.invoke(mint)"))
        val b = src("engine/BotService.kt").substringAfter("FloorWatch8856.onCross9768 = { mint ->").take(900)
        assertTrue(b.contains("fastLaneEvaluate7277(mint,") && b.contains("promoteHotLaunchNow7921(mint,"))
    }
}
