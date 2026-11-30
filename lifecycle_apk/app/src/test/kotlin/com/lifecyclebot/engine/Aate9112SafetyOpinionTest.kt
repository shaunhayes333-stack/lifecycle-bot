package com.lifecyclebot.engine

import com.lifecyclebot.engine.SafetyOpinion9112.Chain9112
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9112 — when RugCheck gives nothing, the safety report is the mint account's own checks plus GoPlus's Solana check,
 * in RugCheck's shape, so every reader reads it as it reads a RugCheck report.
 */
class Aate9112SafetyOpinionTest {
    private val MINT = "So1idCoin9112aaaaaaaaaaaaaaaaaaaaaaaaaapump"
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val clean = Chain9112(mintRevoked = true, freezeRevoked = true, hostileExtension = null, mutableExtension = null, transferFeeBps = 0)

    @Before fun fresh() { SafetyOpinion9112.resetForTest9112() }
    @After fun back() { SafetyOpinion9112.resetForTest9112() }

    @Test fun aCleanMintReadsCleanAndComplete() {
        val r = SafetyOpinion9112.report9112(MINT, clean, null)
        assertEquals(MINT, r.getString("mint"))
        assertEquals("CHAIN", r.getString("source9112"))
        assertEquals(0 to 0, RugcheckScore8399.findingCounts8471(r))
        assertEquals("no findings: clean", 100, RugcheckScore8399.reportSafety8418(r, MINT))
        // the risk names are RugCheck's, so the ladder's parser sets the authorities from them
        val names = (0 until r.getJSONArray("risks").length()).map { r.getJSONArray("risks").getJSONObject(it).getString("name") }
        assertTrue(names.contains("Mint Authority disabled") && names.contains("Freeze Authority disabled"))
        assertTrue("never a holder finding: the holder rule reads its own chain read", names.none { it.uppercase().contains("TOP 10") || it.uppercase().contains("HOLDER") })
    }

    @Test fun whatTheChainCanSeeIsAFinding() {
        val bad = Chain9112(mintRevoked = false, freezeRevoked = false, hostileExtension = "permanentDelegate", mutableExtension = "transferFeeConfig", transferFeeBps = 0)
        val r = SafetyOpinion9112.report9112(MINT, bad, null)
        assertEquals(3 to 1, RugcheckScore8399.findingCounts8471(r))
        assertEquals("three danger findings cap the safety at 8", 8, RugcheckScore8399.reportSafety8418(r, MINT))
        assertEquals(4, SafetyOpinion9112.chainRisks9112(bad).length())
        val fee = SafetyOpinion9112.report9112(MINT, clean.copy(transferFeeBps = 300), null)
        assertEquals(0 to 1, RugcheckScore8399.findingCounts8471(fee))
    }

    @Test fun goplusFindingsAreMergedOnce() {
        val gp = JSONObject("""{"mintable":{"status":"0","authority":[]},"freezable":{"status":"1","authority":[{"address":"F","malicious_address":"0"}]},
            "closable":{"status":"0"},"balance_mutable_authority":{"status":"1"},"non_transferable":"0","default_account_state":"1",
            "transfer_hook":[],"creator":[{"address":"C","malicious_address":"1"}],"metadata_mutable":{"status":"1"},
            "transfer_fee":{"current_fee_rate":{"fee_rate":"200","maximum_fee":"0"}}}""")
        assertEquals(200, SafetyOpinion9112.goplusFeeBps9112(gp))
        val g = SafetyOpinion9112.goplusRisks9112(gp)
        val names = (0 until g.length()).map { g.getJSONObject(it).getString("name") }
        assertEquals(listOf("Freeze Authority still enabled", "Balance mutable authority", "Creator flagged malicious", "Transfer fee 200 bps", "Mutable metadata"), names)
        // chain says freeze enabled too: one finding, not two
        val r = SafetyOpinion9112.report9112(MINT, clean.copy(freezeRevoked = false), gp)
        assertEquals("CHAIN+GOPLUS", r.getString("source9112"))
        assertEquals(3 to 2, RugcheckScore8399.findingCounts8471(r))
        assertTrue(SafetyOpinion9112.goplusRisks9112(JSONObject()).length() == 0)
    }

    @Test fun wired() {
        val t = src("engine/TokenSafetyChecker.kt")
        assertTrue(t.contains("val rugcheck = (fetchRugcheck(mint) ?: try {"))
        assertTrue(t.contains("SafetyOpinion9112.opinion9112(mint, liveWaiting = !isPaperMode && SafetyProofPriority8310.heliusFirst8310(mint))"))
        assertTrue(src("engine/SafetyOpinion9112.kt").contains("https://api.gopluslabs.io/api/v1/solana/token_security?contract_addresses="))
        assertTrue(src("engine/PipelineHealthCollector.kt").contains("SafetyOpinion9112.statusLine9112()"))
        assertTrue(SafetyOpinion9112.statusLine9112().startsWith("safetyOpinion9112[formed=0"))
    }
}
