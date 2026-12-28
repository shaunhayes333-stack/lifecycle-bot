package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ChainConfirm8950
import org.junit.Assert.assertEquals
import org.junit.Test

/** V5.0.9832 — a launch waiting for its snipers' exit (R281) asks for its trade history, as every other tape wait does. */
class Aate9832SniperWaitAsksTapeTest {
    @Test fun theSniperWaitAsksForTheTape() {
        assertEquals(setOf(ChainConfirm8950.Input8950.HISTORY), ChainConfirm8950.inputsOf8950(listOf("LAUNCH_SNIPERS_WAIT_EXIT_9820")))
        assertEquals(setOf(ChainConfirm8950.Input8950.HISTORY), ChainConfirm8950.inputsOf8950(listOf("SNIPER_EXIT_9820")))
        assertEquals(setOf(ChainConfirm8950.Input8950.LAUNCH_FACTS), ChainConfirm8950.inputsOf8950(listOf("LAUNCH_FACTS_WAIT_9275")))
    }
}
