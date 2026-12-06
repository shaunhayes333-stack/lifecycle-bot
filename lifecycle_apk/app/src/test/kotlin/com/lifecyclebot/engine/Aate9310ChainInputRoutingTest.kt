package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainConfirm8950
import com.lifecyclebot.engine.truth.ChainConfirm8950.Input8950
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class Aate9310ChainInputRoutingTest {
    @Test fun reportedLiquidityWaitRequestsTheMissingAccountData() {
        for (name in listOf("LIQUIDITY_UNKNOWN_PENDING_TOKEN_MAP", "LIQUIDITY_PROOF_PENDING", "PRICE_STALE", "PRICE_PROOF_PENDING", "DEPTH_UNKNOWN")) {
            for (prefix in listOf("", "CRITICAL_", "BUY_DOOR_PROOF_", "CRITICAL_BUY_DOOR_PROOF_")) {
                assertEquals(prefix + name, setOf(Input8950.PRICE_DEPTH),
                    ChainConfirm8950.inputsOf8950(listOf(prefix + name)))
            }
        }
    }

    @Test fun wrappersPreserveSpecificAuthorityHolderSupplyAndPoolReaders() {
        val cases = linkedMapOf(
            "MINT_AUTHORITY_PENDING" to setOf(Input8950.AUTHORITY),
            "HOLDER_DISTRIBUTION_PENDING" to setOf(Input8950.HOLDERS, Input8950.SAFETY),
            "LP_OWNERSHIP_PROOF_PENDING_8522" to setOf(Input8950.LP),
            "POOL_PROOF_STALE" to setOf(Input8950.LP),
            "SUPPLY_PROOF_PENDING" to setOf(Input8950.SUPPLY, Input8950.PRICE_DEPTH),
            "DECIMALS_UNKNOWN" to setOf(Input8950.SUPPLY, Input8950.PRICE_DEPTH),
        )
        for ((name, expected) in cases) {
            assertEquals(name, expected, ChainConfirm8950.inputsOf8950(listOf("BUY_DOOR_PROOF_$name")))
            assertEquals(name, expected, ChainConfirm8950.inputsOf8950(listOf("CRITICAL_BUY_DOOR_PROOF_CRITICAL_$name:UNKNOWN")))
        }
    }

    @Test fun unknownProofKeepsSafetyFallbackAndRepeatedCausesCoalesce() {
        val safety = setOf(Input8950.SAFETY, Input8950.AUTHORITY, Input8950.HOLDERS, Input8950.LP)
        assertEquals(safety, ChainConfirm8950.inputsOf8950(listOf("BUY_DOOR_PROOF_LIVE_CRITICAL_PROOF_PENDING_8373")))
        assertEquals(safety, ChainConfirm8950.inputsOf8950(listOf("BUY_DOOR_PROOF_UNRECOGNISED_REASON")))
        assertEquals(setOf(Input8950.PRICE_DEPTH, Input8950.HOLDERS, Input8950.SAFETY),
            ChainConfirm8950.inputsOf8950(listOf("LIQUIDITY", "PRICE_STALE", "BUY_DOOR_PROOF_LIQUIDITY_PROOF_PENDING", "HOLDERS_UNREAD")))
    }

    @Test fun knownBirthDoesNotMakeMissingLaunchFactsAnUnmappedWait() {
        assertEquals(setOf(Input8950.LAUNCH_FACTS), ChainConfirm8950.inputsOf8950(
            listOf("LAUNCH_FACTS_UNSEEN", "LAUNCH_FACTS_WAIT_9275", "BUY_DOOR_PROOF_LAUNCH_FACTS_UNSEEN")))
        val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChainConfirm8950.kt").readText()
        assertTrue(source.contains("Input8950.LAUNCH_FACTS -> TokenBirthHydrator7441.requestLaunchFacts9310(mint)"))
    }

    @Test fun discoveryCannotReadTheOldPopulationVetoBeforeItsOwnInputs() {
        val source = File("src/main/kotlin/com/lifecyclebot/engine/truth/ChainConfirm8950.kt").readText()
        val entry = source.substringAfter("fun confirm8950(").substringBefore("internal val DISCOVERY_USES_8969")
        assertFalse(entry.contains("MarketCohort8701"))
        assertFalse(entry.contains("skip8969("))
        assertTrue(entry.contains("for (input in inputs) ask8950(local, input, use, nowMs)"))
        assertTrue(source.contains("readQueue9052.offer(key,priority"))
        assertTrue(source.contains("urgentOnly = worker == 0"))
    }
}
