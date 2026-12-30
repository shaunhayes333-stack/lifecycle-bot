package com.lifecyclebot.network

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * V5.0.9895 §R941 — a launch's creator and create signature reach LaunchFacts8840 from either create source, first or second.
 * PumpPortal's create frame names its creator as `traderPublicKey` (no `creator` field), so every launch it heard first was
 * dropped there with a blank creator: 29 Dec report creates=284 against NO_CREATE_HEARD_9348=927, and MANIPULATED read no
 * first-block bundle on those coins.
 */
class Aate9895CreateFactsTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val signer = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"
    private val creator = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"

    @Test fun theCreatorIsTheChainCreatorElsePumpPortalsSigner() {
        assertEquals(creator, PumpFunWS.createCreator9895(creator, signer))
        assertEquals("PumpPortal's frame has no creator field", signer, PumpFunWS.createCreator9895("", signer))
        assertEquals(signer, PumpFunWS.createCreator9895("not-a-key", signer))
        assertEquals("", PumpFunWS.createCreator9895("", ""))
    }

    @Test fun everyCreateFrameFilesItsFactsBeforeTheFirstHeardSplit() {
        val ws = src("network/PumpFunWS.kt")
        val frame = ws.substringAfter("private fun launchFrame9723(").substringBefore("private fun graduationFrame9723(")
        assertTrue(frame.indexOf("createFacts9895(mint, j, fromPumpPortal)") in 0 until frame.indexOf("if (!firstHeard9723(mint))"))
        val facts = ws.substringAfter("private fun createFacts9895(").substringBefore("private fun launchFrame9723(")
        assertTrue(facts.contains("val creator = createCreator9895(j.optString(\"creator\", \"\"), j.optString(\"traderPublicKey\", \"\"))"))
        assertTrue(facts.contains("LaunchFacts8840.onCreate8840(mint, creator, j.optString(\"signature\", \"\").trim())"))
        assertTrue(facts.contains("tapeFrame8285(j, mint, vSol / vTokens, sol, tokens, isBuy = true)"))
        // Only one place files a create from the socket.
        assertEquals(1, Regex("LaunchFacts8840\\.onCreate8840\\(").findAll(ws).count())
    }
}
