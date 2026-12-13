package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.SetupBand9342 as B
import org.junit.Assert.*
import org.junit.Test
import org.junit.After
import org.junit.Before

class Aate9468SetupTest {
    @Before fun start() = B.resetForTest()
    @After fun end() = B.resetForTest()

    @Test fun missingAndDifferentBandsDoNotConsumeLaterEvidence() {
        repeat(24) { i ->
            B.learn("CORE", "X", "mint$i", 4000.0, -30.0)
            B.learn("CORE", "X", "mint$i", 12000.0, 40.0, 8000.0, 2.0, "FAST")
            repeat(4) { B.learn("CORE", "X", "mint$i", 12000.0, -90.0, 8000.0, 2.0, "FAST") }
        }
        assertEquals(B.Verdict.LOSES, B.verdictOf("CORE","X",4000.0))
        assertEquals(B.Verdict.PAYS, B.verdictOf("CORE","X",12000.0))
        assertEquals(B.Verdict.PAYS, B.verdictOf("CORE","X",Double.NaN,8000.0))
        assertEquals(B.Verdict.PAYS, B.verdictOf("CORE","X",Double.NaN,ageMin=2.0))
        assertEquals(B.Verdict.PAYS, B.verdictOf("CORE","X",Double.NaN,mode="FAST"))
    }

    @Test fun distinctCaseSensitiveMintsAndCapacityCannotManufactureVotes() {
        // "Aa" and "BB" collide under the old polynomial hash.
        repeat(16) { i -> B.learn("CORE","X", (0..3).joinToString("") { if (i and (1 shl it) == 0) "Aa" else "BB" }, 4000.0,-30.0) }
        assertEquals(B.Verdict.LOSES,B.verdictOf("CORE","X",4000.0))
        repeat(50000) { B.learn("CORE","Y","m$it",5000.0,30.0) }
        assertTrue(B.statusLine().contains("capacityMiss9468="))
        assertFalse(B.statusLine().contains("capacityMiss9468=0 "))
        repeat(20) { B.learn("CORE","Y","m0",15000.0,-50.0) }
        assertEquals(B.Verdict.UNPROVEN,B.verdictOf("CORE","Y",15000.0))
    }
}
