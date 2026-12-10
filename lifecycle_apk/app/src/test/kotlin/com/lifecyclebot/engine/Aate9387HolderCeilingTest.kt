package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.OnChainHolderConcentration7379 as H
import com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.Holder8418
import com.lifecyclebot.engine.truth.OnChainHolderConcentration7379.Row8418
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/** V5.0.9387 — a capped largest-accounts list proves a top-ten ceiling; under the 35 % line the ceiling is the reading. */
class Aate9387HolderCeilingTest {
    private fun w(i: Int) = "W9387".padEnd(40, 'a' + (i % 26)) + "%04d".format(i)
    private val supply = BigInteger.valueOf(100_000L)

    @Test fun poolsInTheListLeaveACeilingUnderTheLine() {
        // fourteen pools / vaults and six small holders on a capped list: six holders cannot complete the top ten
        val rows = (0 until 14).map { Row8418("pool$it", BigInteger.valueOf(5_000L), Holder8418.VENUE) } +
            (0 until 6).map { Row8418(w(it), BigInteger.valueOf(1_000L), Holder8418.WALLET) }
        val v = H.verdict8418(supply, rows, listTruncated = true)!!
        assertEquals(6.0, v.pct, 1e-9)
        // ceiling: 6 x 1,000 + 4 missing slots x 1,000 (the list's floor) = 10 %
        assertEquals(10.0, v.upperPct, 1e-9)
        assertEquals("the ceiling, never the 6 % lower bound", 10.0, H.decisive8418(v)!!, 1e-9)
    }

    @Test fun aCeilingOverTheLineStaysUnknownAndUnreadRowsCountAsHolders() {
        val rows = (0 until 17).map { Row8418("pool$it", BigInteger.valueOf(5_000L), Holder8418.VENUE) } +
            listOf(Row8418(w(1), BigInteger.valueOf(4_000L), Holder8418.WALLET), Row8418("", BigInteger.valueOf(4_500L), Holder8418.OWNER_UNREAD),
                Row8418(w(2), BigInteger.valueOf(4_000L), Holder8418.WALLET))
        val v = H.verdict8418(supply, rows, listTruncated = true)!!
        // 4,500 + 4,000 + 4,000 + 7 x 4,000 = 40.5 % > 35 %: UNKNOWN as before
        assertEquals(40.5, v.upperPct, 1e-9)
        assertNull(H.decisive8418(v))
        assertTrue(H.upperBound9387(supply, listOf(BigInteger.ONE), emptyList(), BigInteger.ONE, true, malformed = true).isNaN())
    }

    @Test fun theMayhemAgentIsNotAHolder() {
        assertEquals(Holder8418.VENUE, H.classify8418("BwWK17cbHxwWBKZkUYvzxLcNQ1YVyaFezduWbtm2de6s", null, false))
        assertEquals(Holder8418.VENUE, H.classify8418("4wTV1YmiEkRvAtNtsSGPtUrqRYQMe5SKy2uB4Jjaxnjf", "MAyhSmzXzV1pTf7LsNkrNwkWKTo4ougAJ1PPg47MD4e", true))
        assertEquals(35.0, H.UPPER_DECISIVE_PCT_9387, 0.0)
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9387."))
    }
}
