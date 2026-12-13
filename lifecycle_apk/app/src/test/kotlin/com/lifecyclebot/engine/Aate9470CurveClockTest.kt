package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CurveProgress9108 as C
import org.junit.Assert.*
import org.junit.Test

class Aate9470CurveClockTest {
    @Test fun eventAndReceiptMustBothExistAtDecision() {
        C.resetForTest9108()
        try {
            val mint = "X".repeat(43)
            C.note9108(mint, 90.0, 50.0, 0L, 1000L)
            C.note9108(mint, 90.0, 50.0, 2000L, 1000L)
            assertNull(C.reading9108(mint, 2000L))
            C.note9108(mint, 90.0, 50.0, 2000L, 4000L)
            assertNull(C.reading9108(mint, 1999L))
            assertTrue(C.progress9108(mint, 3999L).isNaN())
            assertEquals(4000L, C.reading9108(mint,4000L)!!.receivedMs)
            C.note9108(mint, 90.0, 1.0, 9000L, 5000L)
            C.note9108(mint, 90.0, 2.0, 1999L, 5000L)
            assertEquals(50.0,C.reading9108(mint,5000L)!!.realTokens,0.0)
            assertNull(C.reading9108(mint,3602001L))
        } finally { C.resetForTest9108() }
    }
}
