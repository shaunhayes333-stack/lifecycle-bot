package com.lifecyclebot.engine

import com.lifecyclebot.network.SolanaWallet
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Aate9625RuntimeRepairTest {
    private val families = listOf("DEX", "COINGECKO", "CMC", "RAYDIUM", "BIRDEYE", "SCANNER", "PUMP", "OTHER")

    @Test fun familyQualityIsReadOncePerFamilyNotPerComparison() {
        ScannerDiversityBandit.resetForTest9625()
        val first = ScannerDiversityBandit.orderedFamilies(families)
        assertEquals("one read per sortable family", 6L, ScannerDiversityBandit.qualityReads9625.get())
        val second = ScannerDiversityBandit.orderedFamilies(families)
        assertEquals("the cached scalars serve the next sort", 6L, ScannerDiversityBandit.qualityReads9625.get())
        assertEquals(first, second)
        assertEquals(listOf("PUMP", "OTHER"), first.takeLast(2))
        assertEquals(families.toSet(), first.toSet())
        ScannerDiversityBandit.qualities9625(families.take(3), System.currentTimeMillis() + ScannerDiversityBandit.QUALITY_TTL_MS_9625 + 1)
        assertEquals("expired cache re-reads", 9L, ScannerDiversityBandit.qualityReads9625.get())
    }

    private fun acct(amount: String, state: String = "initialized") = JSONObject().put("account", JSONObject().put("data",
        JSONObject().put("parsed", JSONObject().put("info", JSONObject().put("state", state)
            .put("tokenAmount", JSONObject().put("amount", amount).put("decimals", 6))))))

    @Test fun aMintFilteredReadProvesAbsenceOnlyWhenEveryAccountIsEmptyAndUnfrozen() {
        assertEquals(true, SolanaWallet.absentFromAccounts9625(JSONArray()))
        assertEquals(true, SolanaWallet.absentFromAccounts9625(JSONArray().put(acct("0"))))
        assertEquals(false, SolanaWallet.absentFromAccounts9625(JSONArray().put(acct("28156193598"))))
        assertEquals("frozen is held, not absent", false, SolanaWallet.absentFromAccounts9625(JSONArray().put(acct("0", "frozen"))))
        assertNull(SolanaWallet.absentFromAccounts9625(null))
        assertNull(SolanaWallet.absentFromAccounts9625(JSONArray().put(JSONObject())))
    }

    @Test fun provenZeroNeedsAClosedRowACompleteSnapshotAndASecondRead() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/LiveCanonicalRecovery6686.kt").readText()
        val hook = src.substringAfter("V5.0.9625 — 9624 capture: 2uin5vkW").substringBefore("continue")
        assertTrue(hook.contains("tracker.status.name.startsWith(\"CLOSED\") && completeRead7819"))
        assertTrue(hook.contains("snap?.get(mint) == null"))
        assertTrue(hook.contains("singleMintAbsent9625(mint)"))
        assertTrue(hook.contains("\"COMPLETE_TWO_PROGRAM_SNAPSHOT_ABSENT_9625\", \"MINT_FILTERED_READ_ABSENT_9625\""))
    }

    @Test fun aContradictedImpactFieldIsNotChargedAgainAsCost() {
        val q = SizingQuoteRecheck8153
        // expected +5 %, cost 2 %: the 9624 CqpUBhhS shape — field 1.82 % vs seal 0.01 %, the quote itself +1.21 % over the seal
        val seal = SizingQuoteRecheck8153.SealedEconomics8153(sizeSol = 0.05, expectedGrossPct = 5.0, firstTargetPct = 5.0, costPct = 2.0,
            impactOneWayPct = 0.01, priceUsd = 1.0, atMs = 1_000L)
        assertNull(q.recheck8153(seal, 0.05, 50_000_000L, 1.82, 1.0, 2_000L, executionPriceUsd = 1.0121))
        // an uncontradicted field inside the budget still adds its round trip
        val tight = seal.copy(expectedGrossPct = 3.0)
        assertEquals("PRE_BROADCAST_NET_EV_NONPOSITIVE_8153", q.recheck8153(tight, 0.05, 50_000_000L, 0.6, 1.0, 2_000L, executionPriceUsd = 1.0))
    }

    @Test fun theLocalSellBuildIsBoundedBeforeTheQuotedRoutes() {
        val ex = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        val local = ex.substringAfter("private fun tryLocalPumpSell9206(").substringBefore("val built = b?.built")
        assertTrue(local.contains("val b = localSellBuildBounded9625 { localSellBuild9206("))
        assertTrue(ex.contains("private val LOCAL_SELL_BUILD_BUDGET_MS_9625 = 2_500L"))
    }
}
