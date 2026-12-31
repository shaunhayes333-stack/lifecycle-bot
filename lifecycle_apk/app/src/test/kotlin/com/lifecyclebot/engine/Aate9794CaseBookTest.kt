package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9794 — the case book is replaced by the winner memory in 5.0.9987 (R409, Aate9987WinnerMemoryTest). What stays here is the
 * exit side: a coin's stop room is its own (CoinExit9452), and no other coin's record widens it.
 */
class Aate9794CaseBookTest {
    @Test fun theStopRoomIsTheCoinsOwn() {
        val exit = File("src/main/kotlin/com/lifecyclebot/engine/CoinExit9452.kt").readText()
        assertFalse(exit.contains("WinnerMemory9987."))
        assertFalse(exit.contains("roomByMint"))
        assertTrue(exit.contains("seed9832(synchronized(ts.history) { ts.history.filter { it.ts < pos.entryTime }"))
        assertTrue(exit.contains("val own = risk9832(st.closes.toList(), floor9832)"))
        assertEquals(40.0, CoinExit9452.room9794(15.0, 40.0), 0.0)
        assertEquals("never narrowed", 18.0, CoinExit9452.room9794(18.0, 17.0), 0.0)
        assertEquals(15.0, CoinExit9452.room9794(15.0, Double.NaN), 0.0)
    }

    @Test fun cortexSizesNothingFromPooledRecords() {
        val bridge = File("src/main/kotlin/com/lifecyclebot/engine/truth/TraderSizingBridge6444.kt").readText()
        assertFalse(bridge.contains("Cortex7885.convictionMult("))   // V5.0.9923 (R609)
    }
}
