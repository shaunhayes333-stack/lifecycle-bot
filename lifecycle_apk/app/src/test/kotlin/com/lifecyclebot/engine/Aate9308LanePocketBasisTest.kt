package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LanePocket8934
import com.lifecyclebot.engine.truth.LanePocketBasis9308
import com.lifecyclebot.engine.truth.LaneGrade9077
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class Aate9308LanePocketBasisTest {
    private val at = 1_800_000_000_000L
    @Before fun reset() { LanePocket8934.resetForTest8934(); LaneGrade9077.resetForTest9077() }
    @After fun cleanup() { LanePocket8934.resetForTest8934(); LaneGrade9077.resetForTest9077() }

    private fun row(lane: String, mint: String, net: Double?, time: Long = at, horizon: Long = 3_600_000L) = JSONObject()
        .put("t", time).put("horizonMs", horizon).put("mint", mint).put("lane", lane)
        .put("stage", "BASE_START").put("setup", "BASE").put("v3", 30.0).put("pred", 12.0)
        .put("liq", 25_000.0).put("mcap", if (lane == "BLUECHIP") 3_000_000.0 else 200_000.0)
        .put("age", 180.0).put("cost", 3.0).put("net", net ?: JSONObject.NULL)
        .put("reason", if (net == null) "NO_PRICE_JUP_8884:x" else "NATIVE_READY")

    @Suppress("UNCHECKED_CAST")
    private fun stored(lane: String, mint: String): LanePocket8934.Coin8934? {
        val books = LanePocket8934::class.java.getDeclaredField("books").apply { isAccessible = true }.get(null)
            as Map<String, Map<String, LanePocket8934.Coin8934>>
        return books[lane]?.get(mint)
    }

    @Test fun setupFollowsItsOwnExitNotTheLaterPrice() {
        val band = com.lifecyclebot.engine.truth.SetupBand9342
        band.resetForTest()
        try {
            for (i in 1..25) {
                val x = row("QUALITY", "stopped$i", 80.0)
                LanePocket8934.fileForTest8934(x)
                LanePocket8934.fileForTest8934(Aate9308PocketFixture.stamp(x, -13.0))
                val y = row("QUALITY", "won$i", -45.0).put("setup", "WIN")
                LanePocket8934.fileForTest8934(Aate9308PocketFixture.stamp(y, 30.0))
            }
            assertEquals("LOSES", band.verdictOf("QUALITY", "BASE", 200000.0).name)
            assertEquals("PAYS", band.verdictOf("QUALITY", "WIN", 200000.0).name)
            assertEquals("UNPROVEN", band.verdictOf("EXPRESS", "WIN", 200000.0).name)
        } finally { band.resetForTest() }
    }

    @Test fun witnessedShortDesignAndDeclaredLongDesignEndpointsHaveDifferentBases() {
        assertTrue(LanePocketBasis9308.requiresManagedExit("QUALITY", 3_600_000L, 3_600_000L))
        assertTrue(LanePocketBasis9308.requiresManagedExit("MOONSHOT", 3_600_000L, 3_600_000L))
        assertFalse(LanePocketBasis9308.requiresManagedExit("CORE", 3_600_000L, 7_200_000L))
        assertFalse(LanePocketBasis9308.requiresManagedExit("BLUECHIP", 14_400_000L, 28_800_000L))
        assertFalse(LanePocketBasis9308.requiresManagedExit("CRYPTO_CORE", 3_600_000L, 3_600_000L))
        assertNull(LanePocketBasis9308.outcome("QUALITY", 3_600_000L, 3_600_000L, 900.0, null))
        assertEquals(-8.0, LanePocketBasis9308.outcome("CORE", 3_600_000L, 7_200_000L, -8.0, 900.0)!!, 0.0)
    }

    @Test fun absentOrLegacyExitCannotCreateAProfitableManagedBookFromUnorderedPeaks() {
        val noExit = row("QUALITY", "missing", 20.0).put("minPct", -8.0).put("heldPeakPct", 1100.0)
        LanePocket8934.fileForTest8934(noExit)
        assertNull(stored("QUALITY", "missing"))
        val oldExit = Aate9308PocketFixture.stamp(row("QUALITY", "old", 20.0))
        oldExit.getJSONObject("laneExit9077").remove("pathBasis9308")
        LanePocket8934.fileForTest8934(oldExit)
        assertNull(stored("QUALITY", "old"))
        assertTrue(LanePocket8934.statusLine8934().contains("unavailableManaged9308=2"))
    }

    @Test fun bothEarlyStopAndEarlyTargetSurviveALaterUnpricedEndpoint() {
        for ((mint, modeled, expected) in listOf(Triple("stop", -13.0, -13.0), Triple("target", 30.0, 22.0))) {
            val complete = Aate9308PocketFixture.stamp(row("QUALITY", mint, 0.0), modeled)
            complete.put("net", JSONObject.NULL).put("reason", "NO_PRICE_JUP_8884:later-endpoint")
            LanePocket8934.fileForTest8934(complete)
            assertEquals(mint, expected, stored("QUALITY", mint)!!.net, 1e-9)
        }
        assertTrue(LanePocket8934.statusLine8934().contains("coins{QUALITY=2}"))
        assertTrue(LanePocket8934.statusLine8934().contains("laneGraded9077=2"))
    }

    @Test fun completeEarlyOutcomesStillRequireOwnQualityCoverageAndCurrentBasis() {
        for ((mint, mutate) in listOf<Pair<String, (JSONObject) -> Unit>>(
            "quarantine" to { it.put("quality9043", "QUARANTINED") },
            "underObserved" to { it.put("diag8891", JSONObject().put("accepted", 1)) },
            "late" to { it.put("reason", "LATE_READ_8884:stale") },
            "foreignLane" to { it.getJSONObject("laneExit9077").put("design", LaneGrade9077.DESIGNS_9077.getValue("CORE").tag()) },
        )) {
            val complete = Aate9308PocketFixture.stamp(row("QUALITY", mint, 0.0), 30.0)
            complete.put("net", JSONObject.NULL).put("reason", "NO_PRICE_JUP_8884:later-endpoint")
            mutate(complete)
            LanePocket8934.fileForTest8934(complete)
            assertNull(mint, stored("QUALITY", mint))
        }
    }

    @Test fun longDesignEndpointIsPreservedAndCannotUseAPeakAsACompletedPosition() {
        val core = row("CORE", "core", -8.0).put("minPct", -8.0).put("heldPeakPct", 1100.0)
            .put("pathKind9050", "SAMPLED_ENDPOINT_ONLY")
        LanePocket8934.fileForTest8934(core)
        assertEquals(-8.0, stored("CORE", "core")!!.net, 0.0)
        LanePocket8934.fileForTest8934(row("CORE", "unknown", null).put("heldPeakPct", 1100.0))
        assertNull(stored("CORE", "unknown"))
        LanePocket8934.fileForTest8934(row("BLUECHIP", "blue", 12.0, horizon = 14_400_000L))
        assertEquals(12.0, stored("BLUECHIP", "blue")!!.net, 0.0)
        assertTrue(LanePocket8934.statusLine8934().contains("exitsGraded8971=0"))
    }

    @Test fun minerPublishesTheCorrectBasisWithoutChangingItsSampleThreshold() {
        val start = System.currentTimeMillis() - 100_000L
        repeat(40) { i ->
            LanePocket8934.fileForTest8934(row("CORE", "core$i", 30.0, start + i * 1000L))
            LanePocket8934.fileForTest8934(Aate9308PocketFixture.stamp(row("QUALITY", "quality$i", 30.0, start + i * 1000L)))
        }
        LanePocket8934.mineForTest8934()
        val now = System.currentTimeMillis()
        fun read(lane: String) = LanePocket8934.context9061("candidate", lane, "BASE", "BASE_START",
            30.0, 12.0, 25_000.0, 200_000.0, 180.0, Double.NaN, now)
        assertEquals(40, read("CORE")!!.n)
        assertFalse(read("CORE")!!.managed)
        assertEquals(40, read("QUALITY")!!.n)
        assertTrue(read("QUALITY")!!.managed)
    }
}
