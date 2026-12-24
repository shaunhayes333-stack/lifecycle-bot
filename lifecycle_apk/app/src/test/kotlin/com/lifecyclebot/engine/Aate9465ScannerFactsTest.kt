package com.lifecyclebot.engine

import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Current scanner facts may read compatible history; unknown facts cannot impersonate a cohort. */
class Aate9465ScannerFactsTest {
    private val names = listOf("sourceWins", "sourceLosses", "liqBucketWins", "liqBucketLosses", "ageBucketWins", "ageBucketLosses")
    private val saved = HashMap<String, Map<String, Int>>()
    private var oldContext: Any? = null
    private fun field(name: String) = ScannerLearning.javaClass.getDeclaredField(name).apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST")
    private fun values(name: String) = field(name).get(ScannerLearning) as MutableMap<String, Int>
    @Before fun isolate() {
        oldContext = field("ctx").get(ScannerLearning)
        field("ctx").set(ScannerLearning, null)
        for (name in names) { saved[name] = HashMap(values(name)); values(name).clear() }
    }
    @After fun restore() {
        for (name in names) { values(name).clear(); values(name).putAll(saved.getValue(name)) }
        field("ctx").set(ScannerLearning, oldContext)
    }

    @Test fun absentNegativeAndFutureTimestampsRemainUnknown() {
        val now = 1_797_099_700_000L
        for (stamp in listOf(0L, -1L, Long.MIN_VALUE, now + 1L, Long.MAX_VALUE)) {
            assertTrue(ScannerLearning.observedAgeHours9465(stamp, now).isNaN())
        }
        assertTrue(ScannerLearning.observedAgeHours9465(1L, -1L).isNaN())
        assertEquals(2.0, ScannerLearning.observedAgeHours9465(now - 7_200_000L, now), 0.0)
        assertEquals(0.0, ScannerLearning.observedAgeHours9465(now, now), 0.0)
    }

    @Test fun secondsAreValidatedBeforeMultiplication() {
        val now = 1_797_099_700_000L
        assertEquals(2.0, ScannerLearning.observedAgeSeconds9465(now / 1000L - 7200L, now), 0.0)
        for (seconds in listOf(0L, -1L, now, Long.MAX_VALUE, now / 1000L + 1L)) {
            assertTrue(ScannerLearning.observedAgeSeconds9465(seconds, now).isNaN())
        }
    }

    @Test fun validNewbornAgeIsNotReplacedByTheOneHourCohort() {
        values("ageBucketWins")["age_1_6h"] = 6
        assertEquals(0.0, ScannerLearning.getDiscoveryBonus("UNMEASURED_SOURCE", Double.NaN, 0.0), 0.0)
        assertEquals(7.5, ScannerLearning.getDiscoveryBonus("UNMEASURED_SOURCE", Double.NaN, 1.0), 0.0)
        values("ageBucketWins")["age_0_1h"] = 6
        assertEquals(7.5, ScannerLearning.getDiscoveryBonus("UNMEASURED_SOURCE", Double.NaN, 0.0), 0.0)
    }

    @Test fun missingAgeReadsNeitherYoungNorEstablishedHistory() {
        for (key in listOf("age_0_1h", "age_1_6h", "age_6_24h", "age_24h_plus")) {
            values("ageBucketWins")[key] = 6
        }
        for (age in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.0)) {
            assertTrue(ScannerLearning.observedAgeValue9465(age).isNaN())
            assertEquals(0.0, ScannerLearning.getDiscoveryBonus("UNMEASURED_SOURCE", Double.NaN, age), 0.0)
        }
        for (age in listOf(0.0, 0.5, 1.0, 6.0, 24.0, 300.0)) {
            assertEquals(age, ScannerLearning.observedAgeValue9465(age), 0.0)
            assertEquals(7.5, ScannerLearning.getDiscoveryBonus("UNMEASURED_SOURCE", Double.NaN, age), 0.0)
        }
    }

    @Test fun sentinelZeroDepthDoesNotReadMeasuredShallowPoolHistory() {
        values("liqBucketWins")["liq_0_2k"] = 6
        for (depth in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals(0.0, ScannerLearning.getDiscoveryBonus("UNMEASURED_SOURCE", depth, Double.NaN), 0.0)
        }
        assertEquals(7.5, ScannerLearning.getDiscoveryBonus("UNMEASURED_SOURCE", 1000.0, Double.NaN), 0.0)
        values("liqBucketWins")["liq_0_2k"] = 0
        values("liqBucketLosses")["liq_0_2k"] = 6
        assertEquals(-7.5, ScannerLearning.getDiscoveryBonus("UNMEASURED_SOURCE", 1000.0, Double.NaN), 0.0)
        assertEquals(0.0, ScannerLearning.getDiscoveryBonus("UNMEASURED_SOURCE", 0.0, Double.NaN), 0.0)
    }

    @Test fun independentObservedSourceEvidenceRemainsAvailableWithUnknownMetrics() {
        values("sourceWins")["ACTUAL_SOURCE"] = 6
        assertEquals(10.0, ScannerLearning.getDiscoveryBonus("ACTUAL_SOURCE", 0.0, Double.NaN), 0.0)
        values("sourceWins")["ACTUAL_SOURCE"] = 0
        values("sourceLosses")["ACTUAL_SOURCE"] = 6
        assertEquals(-10.0, ScannerLearning.getDiscoveryBonus("ACTUAL_SOURCE", 0.0, Double.NaN), 0.0)
    }

    @Test fun diagnosticsDoNotDisplayUnknownAsAZeroAgeCoin() {
        assertEquals("UNKNOWN", ScannerLearning.ageDisplay9465(Double.NaN))
        assertEquals("UNKNOWN", ScannerLearning.ageDisplay9465(-1.0, minutes = true))
        assertEquals("0h", ScannerLearning.ageDisplay9465(0.0))
        assertEquals("30m", ScannerLearning.ageDisplay9465(0.5, minutes = true))
    }

    @Test fun actualScannerCallersPreserveObservedFactsAndExistingIdentityAndDepthGuards() {
        val relative = "app/src/main/kotlin/com/lifecyclebot/engine/SolanaMarketScanner.kt"
        val file = listOf(File(relative), File("lifecycle_apk/$relative"), File("../$relative")).firstOrNull { it.isFile }
            ?: error("scanner source unavailable")
        val code = file.readLines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
        // V5.0.9728 (R214) — the score no longer asks what coins of this source and age did, so no unread age reaches it at all
        assertFalse(code.contains("ScannerLearning.getDiscoveryBonus("))
        assertFalse(code.contains("intakeMultiplier("))
        assertTrue(code.contains("AdmissionBirth8144.epochMs8144(createdTs), now)"))
        assertFalse(code.contains("ageHours = if (token.pairCreatedHoursAgo > 0)"))
        assertFalse(code.contains("it else 500.0"))
        assertFalse(code.contains("pairCreatedHoursAgo = 0.5"))
        assertTrue(code.contains("pair?.liquidity?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0"))
        assertTrue(code.contains("if (!ageHours.isFinite()) { skippedUnknownAge9465++; continue }"))
        assertTrue(code.contains("if (ageHours > 6.0) { skippedStale++; continue }"))
        assertTrue(code.contains("!liquidity.isFinite() || liquidity <= 0"))
        assertTrue(code.contains("pair.tokenAddress != mint"))
        assertTrue(code.contains("pair.chainId"))
    }
}
