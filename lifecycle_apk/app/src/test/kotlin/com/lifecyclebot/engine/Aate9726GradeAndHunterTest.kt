package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import com.lifecyclebot.engine.truth.HunterSelf9462
import com.lifecyclebot.engine.truth.LabelMark8386
import com.lifecyclebot.engine.truth.OnChainDepth8038
import com.lifecyclebot.network.MayhemMark9726
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.0.9726: a drained pool is graded at what it pays; the hunter learns only from coins stated not to be Mayhem. */
class Aate9726GradeAndHunterTest {
    private val now = 10_000_000L

    @After fun clean() { MayhemMark9726.resetForTest(); HunterSelf9462.resetForTest9462() }

    @Test fun aHealthyPoolIsGradedAtItsPriceExactly() {
        for (q in listOf(2.0, 10.0, 85.0))
            assertEquals(OnChainDepth8038.priceUsd8038(q, 1000.0, 75.0), OnChainDepth8038.sellableUsd9726(q, 1000.0, 75.0), 0.0)
    }

    @Test fun aPoolEmptiedOnBothSidesKeepsItsRatioButNotItsGrade() {
        val before = OnChainDepth8038.priceUsd8038(80.0, 800.0, 75.0)
        assertEquals("the ratio alone still reads the old price", before, OnChainDepth8038.priceUsd8038(0.0001, 0.001, 75.0), 1e-9)
        val after = OnChainDepth8038.sellableUsd9726(0.0001, 0.001, 75.0)
        assertTrue("a small sale is paid almost nothing", after / before < 0.01)
        assertTrue(OnChainDepth8038.sellableUsd9726(0.0, 1.0, 75.0).isNaN())
    }

    @Test fun aVirtualQuotePaysNobody() {
        val spot = OnChainDepth8038.priceUsd8038(30.0, 1000.0, 75.0)
        assertEquals("a young curve's vault covers the sale", spot, OnChainDepth8038.sellableUsd9726(30.0, 1000.0, 75.0, 0.5), 0.0)
        assertEquals("an empty vault caps the payment", spot * 0.01, OnChainDepth8038.sellableUsd9726(30.0, 1000.0, 75.0, 0.0002), 1e-12)
    }

    private fun mark(px: Double, venue: String, at: Long, source: String, chain: Boolean) =
        LabelMark8386("mint", venue, px, at, now, source, independentBasis = chain)

    @Test fun anOldProviderPriceCannotOutrankTheDrainedPool() {
        val read = OnChainDepth8038.Read("pool", 0.0001, 0.001, now - 5_000L)
        val v = ForwardReturnLabeler7731.horizonVaultMark8870("mint", read, 75.0, now)!!
        val dex = mark(7.5, "", now, "DEXSCREENER", false)
        val oldPrint = mark(7.5, "pool", now - 1_000L, "TAPE", true)
        assertEquals(v, ForwardReturnLabeler7731.drainedMark9726(listOf(dex, oldPrint, v), read))
        val elsewhere = mark(6.0, "otherPool", now, "TAPE", true)
        assertNull("a witnessed print in another pool stands", ForwardReturnLabeler7731.drainedMark9726(listOf(dex, elsewhere, v), read))
        assertNull(ForwardReturnLabeler7731.drainedMark9726(listOf(dex, v), read.copy(quoteSol = 85.0, vaultSol = 85.0)))
        assertNull(ForwardReturnLabeler7731.drainedMark9726(listOf(dex), null))
    }

    @Test fun onlyACoinTheProgramStatedOrdinaryCanTeachTheHunter() {
        MayhemMark9726.note("ordinary", false); MayhemMark9726.note("mayhem", true)
        assertEquals(HunterSelf9462.ORDINARY_9726, HunterSelf9462.family9726("ordinary"))
        assertEquals("PUMP_SOL", HunterSelf9462.family9726("mayhem"))
        assertEquals("a coin whose mark was never read cannot claim it", "PUMP_SOL", HunterSelf9462.family9726("unread"))
        fun row(family: String) = HunterSelf9462.Row9462(FloatArray(45), 1f, 1_000L, HunterSelf9462.Observation9465("m", 2_000L, 3_000L, 4_000L, 0,
            "r", HunterSelf9462.FEATURE_RECIPE_9465, HunterSelf9462.TARGET_RECIPE_9465, "g", family, true, DoubleArray(45), 0.0, 1.0))
        assertTrue(HunterSelf9462.ordinary9726(row(HunterSelf9462.ORDINARY_9726)))
        assertFalse(HunterSelf9462.ordinary9726(row("PUMP_SOL")))
        assertFalse(HunterSelf9462.ordinary9726(HunterSelf9462.Row9462(FloatArray(45), 1f, 1_000L)))
    }

    @Test fun theMarkSurvivesARestart() {
        val rows = listOf(HunterSelf9462.ORDINARY_9726, "PUMP_SOL").mapIndexed { i, f -> HunterSelf9462.Row9462(FloatArray(45), 1f, 1_000L,
            HunterSelf9462.Observation9465("m$i", 2_000L, 3_000L, 4_000L, 0, "r$i", HunterSelf9462.FEATURE_RECIPE_9465,
                HunterSelf9462.TARGET_RECIPE_9465, "g", f, true, DoubleArray(45), 0.0, 1.0)) }
        val raw = java.io.ByteArrayOutputStream()
        HunterSelf9462.writeRows9465(java.io.DataOutputStream(raw), rows)
        val back = HunterSelf9462.readRows9465(java.io.DataInputStream(raw.toByteArray().inputStream()))
        assertNotNull(back)
        assertEquals(listOf(true, false), back!!.map { HunterSelf9462.ordinary9726(it) })
    }
}
