package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CoinGrades9286
import com.lifecyclebot.engine.truth.LaunchFacts8840
import com.lifecyclebot.engine.truth.LaunchWindow9292
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.HeliusCurveTape8354
import java.io.StringWriter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9300LaunchAndExportTest {
    @Test fun nestedDecisionIsOneJsonLineWithExactIdentity() {
        val out = StringWriter()
        val detail = JSONObject().put("path", "q\"\n\\🟢").put("values", listOf(1, 2))
            .put("large", "x".repeat(80_000)).toString()
        val key = CoinGrades9286.Key("CaseSensitiveMint", "LIVE", "EXPRESS", "quote\"\n\\")
        val buffer = (detail + "leftover").toCharArray()
        CoinGrades9286.writeGradeRow(out, key, 100L, "DECISION", "a\nb", 105L, buffer, detail.length)
        val line = out.toString()
        assertEquals(1, line.count { it == '\n' })
        val row = JSONObject(line)
        assertEquals(key.mint, row.getString("mint"))
        assertEquals(key.setup, row.getString("setup"))
        assertEquals("a\nb", row.getString("event_id"))
        assertEquals(105L, row.getLong("observed_ms"))
        assertEquals("q\"\n\\🟢", row.getJSONObject("detail").getString("path"))
        assertEquals(80_000, row.getJSONObject("detail").getString("large").length)
        assertEquals(2, row.getJSONObject("detail").getJSONArray("values").length())
    }

    @Test fun aPreviouslySeatedMintGetsItsFirstRuntimeRow() {
        assertTrue(IntakeFirstSight8317.needsRuntimeHydration(false, true, false, false))
        assertFalse(IntakeFirstSight8317.needsRuntimeHydration(false, true, false, true))
        assertFalse(IntakeFirstSight8317.needsRuntimeHydration(false, false, false, false))
        assertTrue(IntakeFirstSight8317.needsRuntimeHydration(true, false, false, false))
        assertTrue(IntakeFirstSight8317.needsRuntimeHydration(false, false, true, false))
    }

    @Test fun theFirstLatePrintCannotStandInForCreation() {
        val fold = LaunchFacts8840.Fold8840("creator", "createSig")
        fold.add(120_000, 0.1, 1.0, true, "other", "laterSig")
        assertTrue(fold.sniperShare9278("creator").isNaN())
        val anchored = LaunchFacts8840.Fold8840("creator", "createSig")
        anchored.add(100_000, 0.1, 1.0, true, "creator", "createSig")
        anchored.add(102_000, 1e-8, 1.0, true, "other", "nextSig")
        assertEquals(10.0, anchored.sniperShare9278("creator"), 1e-9)
    }

    @Test fun anAuthenticatedCreateCanStandAloneInTheBracketedHistory() {
        val bytes = ByteBuffer.allocate(8 + 12 + 32 * 4 + 8).order(ByteOrder.LITTLE_ENDIAN)
            .put(byteArrayOf(27, 114, -87, 77, -34, -21, 99, 118))
            .putInt(0).putInt(0).putInt(0)
        for (k in 1..4) bytes.put(ByteArray(32) { k.toByte() })
        bytes.putLong(100L)
        val event = ChainLaunchFeed8179.decodeCreateEvent8840(bytes.array())!!
        assertEquals(100L, event.timestampSec)
        val program = HeliusCurveTape8354.PUMP_PROGRAM_8354
        val logs = listOf("Program $program invoke [1]", "Program data: " + Base64.getEncoder().encodeToString(bytes.array()), "Program $program success")
        val buys = HashMap<String, Pair<Long, Double>>()
        assertTrue(LaunchWindow9292.collectWindowTrade(event.mint, event.creator, true, 100, logs, buys))
        assertTrue(buys.isEmpty())
        assertFalse(LaunchWindow9292.collectWindowTrade(event.mint, event.creator, false, 100, logs, buys))
        assertFalse(LaunchWindow9292.collectWindowTrade(event.mint, event.user, true, 100, logs, buys))
        assertFalse(LaunchWindow9292.collectWindowTrade("different mint", event.creator, true, 100, logs, buys))
        assertFalse(LaunchWindow9292.collectWindowTrade(event.mint, event.creator, true, 100, logs + "Log truncated", buys))
        assertFalse(LaunchWindow9292.collectWindowTrade(event.mint, event.creator, true, 100, logs.drop(1), buys))
    }
}
