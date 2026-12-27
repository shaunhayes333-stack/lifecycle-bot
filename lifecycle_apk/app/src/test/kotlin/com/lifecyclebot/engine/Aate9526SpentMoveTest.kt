package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.PerCoinBind9520
import com.lifecyclebot.engine.truth.SpentMove9526
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 14 Dec 22:01 Brisbane (5.0.9511), the runner rows coin by coin: the entry test priced 27 named 4x runners at exactly 0.0 %
 * (their lane's fixed mandate minus their own run), e.g. XRPUP +2124 %, JEMO +909 %, EED2GB +795 %, 29U4x7 +734 %, HhRJEB
 * +626 %, 9Rnuds +613 %. These tests check the rule that decides when that cut may stand. They do not claim any of those coins
 * would have been bought or would have paid: 17 of the 27 rows also carry a safety, structure or creator refusal that this
 * build leaves in force, and the report names no coin that was refused this way and did not run.
 */
class Aate9526SpentMoveTest {
    @Before fun reset() = SpentMove9526.reset9526()

    @Test
    fun the_cut_decides_only_when_the_mandate_clears_cost_and_the_cut_number_does_not() {
        // XRPUP's row: lane mandate 30 %, cut to 0.0 %, cost 6.2 %
        assertTrue(SpentMove9526.cutDecides9526("MANDATE", 30.0, 0.0, uncutClears = true, leftClears = false))
        // the cut left enough to clear: nothing to grade
        assertFalse(SpentMove9526.cutDecides9526("MANDATE", 30.0, 20.0, uncutClears = true, leftClears = true))
        // the mandate itself does not clear the coin's cost (2yYaeR's row: cost 104.1 %): the cost refuses, not the cut
        assertFalse(SpentMove9526.cutDecides9526("MANDATE", 30.0, 0.0, uncutClears = false, leftClears = false))
        // no cut was applied
        assertFalse(SpentMove9526.cutDecides9526("MANDATE", 30.0, 30.0, uncutClears = true, leftClears = true))
    }

    @Test
    fun a_move_priced_on_the_coins_own_hour_is_never_touched() {
        for (basis in listOf("RANGE", "H1", "RANGE_SPARSE", "STRATEGY", "FALLING_HOUR_UNPROVEN", "HISTORY_UNOBSERVED")) {
            assertFalse(basis, SpentMove9526.cutDecides9526(basis, 30.0, 0.0, uncutClears = true, leftClears = false))
        }
        assertFalse(SpentMove9526.cutDecides9526("MANDATE", Double.NaN, 0.0, uncutClears = true, leftClears = false))
        assertFalse(SpentMove9526.cutDecides9526("MANDATE", 30.0, Double.NaN, uncutClears = true, leftClears = false))
    }

    @Test
    fun shadow_value_is_separate_from_live_economics_even_for_ungraded_reads() {
        for (proof in SpentMove9526.Proof9527.values()) {
            SpentMove9526.reset9526()
            SpentMove9526.note9526("mint","test","EXPRESS",99.0,0.3,30.0,0.3,6.0,true,10L,
                proof9527=proof, shadowGross9529=if (proof.binds) 0.3 else 30.0)
            val row=SpentMove9526.receipts9527().single().first
            assertEquals(0.3,row.leftPct,0.0)
            assertEquals(if (proof.binds) 0.3 else 30.0,row.shadowGross9529,0.0)
            assertTrue(row.bound)
        }
    }

    @Test
    fun each_coin_keeps_one_row_with_its_own_numbers() {
        val a = "CUfWcpV5Hb2zJaFk8YbrNmqSqFhnwFZ6vJ1ZMxegpump"
        val b = "3cqJc8AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        SpentMove9526.note9526(a, "XRPUP", "EXPRESS", 70.0, 0.0, 30.0, 0.0, 6.2, bound = false, atMs = 10L)
        SpentMove9526.note9526(b, "JEMO", "BLUECHIP", 41.5, 2.0, 25.0, 2.0, 4.7, bound = true, atMs = 11L)
        // the same coin read again on the next cycle replaces its row, it does not add one
        SpentMove9526.note9526(a, "XRPUP", "EXPRESS", 82.0, 0.0, 30.0, 0.0, 6.2, bound = false, atMs = 12L,
            facts = PerCoinBind9520.Facts9526(0.00031, 52_400.0, 310_000.0, "PoolAddr222", "PUMP SWAP"))
        val rows = SpentMove9526.rows9526()
        assertEquals(2, rows.size)
        assertEquals(82.0, rows.first { it.mint == a }.runFromLowPct, 0.0)
        val line = SpentMove9526.line9526()
        assertTrue(line.startsWith("spentMove9526[advisoryCoins=1 boundCoins=1 rows=2/240 printed=2 door=MANDATE_MOVE_SPENT_9526"))
        assertTrue(line, line.contains("mint=$a sym=XRPUP lane=EXPRESS decisionMs=12 verdict=WALKED_ON door=MANDATE_MOVE_SPENT_9526 " +
            "priceUsd=0.00031 liqUsd=52400 mcapUsd=310000 pool=PoolAddr222 venue=PUMP_SWAP " +
            "run=+82.0% room=+0.0% mandate=+30.0% left=+0.0% cost=+6.2%"))
        assertTrue(line, line.contains("mint=$b sym=JEMO lane=BLUECHIP decisionMs=11 verdict=REFUSE door=MANDATE_MOVE_SPENT_9526 " +
            "priceUsd=- liqUsd=- mcapUsd=- pool=- venue=- run=+41.5% room=+2.0% mandate=+25.0% left=+2.0% cost=+4.7%"))
        assertFalse("no average over the rows", line.contains("mean") || line.contains("avg"))
    }

    @Test
    fun a_coin_whose_record_later_binds_moves_from_advisory_to_bound() {
        val a = "CUfWcpV5Hb2zJaFk8YbrNmqSqFhnwFZ6vJ1ZMxegpump"
        SpentMove9526.note9526(a, "XRPUP", "EXPRESS", 70.0, 0.0, 30.0, 0.0, 6.2, bound = false, atMs = 10L)
        SpentMove9526.note9526(a, "XRPUP", "EXPRESS", 70.0, 0.0, 30.0, 0.0, 6.2, bound = true, atMs = 20L)
        assertTrue(SpentMove9526.line9526().startsWith("spentMove9526[advisoryCoins=0 boundCoins=1 rows=1/240"))
    }

    @Test
    fun a_mint_in_three_lanes_counts_once_per_verdict_across_the_full_snapshot() {
        fun note(lane: String, bound: Boolean) =
            SpentMove9526.note9526("same", "S", lane, 50.0, 1.0, 30.0, 1.0, 6.2, bound, 1L)
        note("EXPRESS", true)
        note("STANDARD", true)
        note("MOONSHOT", true)
        val allBound = SpentMove9526.line9526()
        assertTrue(allBound, allBound.contains("advisoryCoins=0 boundCoins=1 rows=3/240"))
        assertTrue(allBound, allBound.contains("rowUnit=LANE_MINT distinctCoins=1 bothVerdicts=0"))
        note("STANDARD", false)
        repeat(60) { i ->
            SpentMove9526.note9526("other$i", "S", "EXPRESS", 50.0, 1.0, 30.0, 1.0, 6.2, true, 2L)
        }
        val mixed = SpentMove9526.line9526()
        assertTrue(mixed, mixed.contains("advisoryCoins=1 boundCoins=61 rows=63/240 printed=60"))
        assertTrue(mixed, mixed.contains("rowUnit=LANE_MINT distinctCoins=61 bothVerdicts=1"))
    }

    @Test
    fun the_book_is_bounded_and_a_blank_mint_is_ignored() {
        SpentMove9526.note9526("", "X", "EXPRESS", 1.0, 1.0, 30.0, 0.0, 5.0, bound = false, atMs = 1L)
        assertEquals(0, SpentMove9526.rows9526().size)
        repeat(SpentMove9526.MAX_ROWS_9526 + 25) { i ->
            SpentMove9526.note9526("mint$i", "S$i", "MOONSHOT", 30.0, 0.0, 30.0, 0.0, 5.0, bound = false, atMs = i.toLong())
        }
        val rows = SpentMove9526.rows9526()
        assertEquals(SpentMove9526.MAX_ROWS_9526, rows.size)
        assertEquals("mint25", rows.first().mint)
        assertTrue(SpentMove9526.line9526().startsWith("spentMove9526[advisoryCoins=240 boundCoins=0 rows=240/240 printed=60"))
    }
}
