package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.MintSupply8418
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/**
 * V5.0.9940 (R615) — a pump.fun coin's supply is on record from the program's own CreateEvent (token_total_supply), so its cap is
 * readable from its first trade; it is the weakest source, and the mint account's own read replaces it.
 */
class Aate9940CreateSupplyTest {
    private val MINT = "B6DfUsHYvvDjunsCWFiYcJSNMghfW7W3Hr82wSGqpump"
    private val t0 = 1_760_000_000_000L

    @Test fun theCreateEventsSupplyIsARecordAtSixDecimals() {
        val s = MintSupply8418.fromCreateEvent9940(MINT, 1_000_000_000.0, t0)!!
        assertEquals(BigInteger("1000000000000000"), s.rawAmount)
        assertEquals(6, s.decimals)
        assertEquals(1_000_000_000.0, s.wholeTokens, 0.0)
        assertEquals(MintSupply8418.Source8418.CREATE_EVENT_9940, s.source)
        assertNull(MintSupply8418.fromCreateEvent9940(MINT, Double.NaN, t0))   // an event older than the stated supply: nothing
        assertNull(MintSupply8418.fromCreateEvent9940(MINT, 0.0, t0))
    }

    @Test fun theMintAccountsOwnReadReplacesItAndItNeverReplacesTheAccount() {
        val event = MintSupply8418.fromCreateEvent9940(MINT, 1_000_000_000.0, t0)!!
        val account = MintSupply8418.Supply8418(MINT, BigInteger("999990000000000"), 6, 300_000_000L, t0 + 5_000L, MintSupply8418.Source8418.MINT_ACCOUNT)
        val das = MintSupply8418.Supply8418(MINT, BigInteger("999990000000000"), 6, 0L, t0 + 5_000L, MintSupply8418.Source8418.DAS)
        assertTrue(MintSupply8418.replaces8418(event, account))
        assertTrue(MintSupply8418.replaces8418(event, das))
        assertFalse(MintSupply8418.replaces8418(account, event))
        assertTrue(MintSupply8418.replaces8418(null, event))
    }

    @Test fun theProgramTapesCreateWritesIt() {
        val tape = File("src/main/kotlin/com/lifecyclebot/network/HeliusCurveTape8354.kt").readText()
        val creates = tape.substringAfter("private fun creates9728(").substringBefore("\n    }\n")
        assertTrue(creates.contains("MintSupply8418.fromCreateEvent9940(ev.mint, ev.supply9723, nowMs)"))
        assertTrue(creates.indexOf("fromCreateEvent9940") > creates.indexOf("if (ev.mayhem9726 == true) continue"))
        val supply = File("src/main/kotlin/com/lifecyclebot/engine/truth/MintSupply8418.kt").readText()
        assertTrue(supply.contains("held[mint]?.source == Source8418.CREATE_EVENT_9940"))   // the account is still asked
    }
}
