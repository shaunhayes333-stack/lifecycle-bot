package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.Envelope
import org.junit.Assert.*
import org.junit.Test

class Aate9482AdvisorSessionTest {
    @Test fun boundedLiveEvidenceExcludesOldFutureAndPaperWithoutPoolingOrIdentifiers() {
        val bus = CanonicalFinalizedTradeBus6464
        val source = ArrayList<Envelope>()
        fun add(n: Int, mode: String = "LIVE", eligible: Boolean = true) {
            source.add(Envelope("private-id-$n", n.toLong(), 0.01, n.toDouble(),
                "private-mint-$n", "CORE", mode = mode, learningEligible = eligible))
        }
        add(1)
        add(17, "PAPER")
        add(22)
        assertTrue(bus.advisorCloses9482(2, 20, source).isEmpty())
        for (n in 2..12) add(n)
        add(20, eligible = false)
        val text = bus.advisorCloses9482(2, 20, source)
        assertEquals(8, text.lines().size)
        assertTrue(text.lines().first().endsWith("unavailable"))
        assertTrue(text.lines().last().endsWith("returnPct=6.0"))
        assertFalse(text.contains("private-"))
        assertTrue(bus.advisorCloses9482(0, 20, source).isEmpty())
    }
}
