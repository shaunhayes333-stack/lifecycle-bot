package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.6658 — source-level acceptance locks for the hot-loop unchoke,
 * TICKET stamp retrieval parity, and decision-aware status detection.
 *
 * The fixes address (from operator Feb 2026 pipeline dump):
 *   • bot loop > 35s per cycle (openPositions() per-mint O(N) scans)
 *   • BLUECHIP / SHITCOIN status=TICKET_CHOKED with size,mark > 0
 *   • QUALITY status=SIZING_CHOKED after V5.0.6657 FDG fanout
 */
class Aate6658HotLoopUnchokeTest {

    @Test
    fun `processTokenCycle uses indexed mint lookup rather than full openPositions scan`() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val helperStart = bot.indexOf("private fun routeCanonicalOpenBeforeDecision9302(mint: String")
        assertTrue("the canonical-open routing helper must exist", helperStart > 0)
        val prelude = bot.substring(helperStart).substringBefore("private fun processTokenCycle(mint: String")
        // The mode-qualified accelerator remains the authority. It now runs in the
        // trace wrapper before an entry-work lease, so slow entry work cannot delay exits.
        assertTrue(
            "canonical-open routing must use a mode-qualified targeted lookup rather than a full scan",
            prelude.contains("CanonicalPositionAuthority6441.firstOpenForMint(") &&
                prelude.contains("if (RuntimeModeAuthority.isLive()) \"live\" else \"paper\""),
        )
        val wrapper = bot.substringAfter("private fun processTokenCycleTraced8869(")
            .substringBefore("private fun finishDecisionCycle9302(")
        val route = wrapper.indexOf("if (routeCanonicalOpenBeforeDecision9302(mint))")
        val lease = wrapper.indexOf("DecisionCycleQueue9302.runtime.enter(")
        val cycle = wrapper.indexOf("processTokenCycle(mint, cfg, wallet, lastSuccessfulPollMs)")
        assertTrue("canonical exits are routed before the entry lease and token pipeline",
            route >= 0 && route < lease && lease < cycle)
        assertTrue("an open routes to its exit sweep and returns before entry work",
            prelude.contains("requestExitSweepCoordinator(reason = \"PROCESS_TOKEN_CANONICAL_OPEN\", full = true, universal = true)") &&
                wrapper.substring(route, lease).contains("return true"))
        // Strip the code comments (// … end of line) so we don't match ourselves
        // — the change-log inside the fix references the old scan by name.
        val code = prelude.lineSequence().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
        assertFalse(
            "processTokenCycle must not re-introduce openPositions().firstOrNull { it.mint == mint }",
            code.contains("CanonicalPositionAuthority6441.openPositions()") &&
                code.substringAfter("CanonicalPositionAuthority6441.openPositions()")
                    .take(200).contains(".firstOrNull { it.mint == mint }"),
        )
    }

    @Test
    fun `firstOpenForMint is defined on the canonical position authority`() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPositionAuthority6441.kt").readText()
        assertTrue(
            "firstOpenForMint accelerator must exist",
            src.contains("fun firstOpenForMint(mint: String): Position?"),
        )
        // V5.0.6743 §CANONICAL_ENUMERATION_TRUTH — the accelerator now
        // consults the truth predicate (isOpenLifecycleWithQty6743) so
        // exit visibility matches openPositions(). The strict 6631
        // filter still exists on openPositionsForValuation() for the
        // hero-equity surface.
        assertTrue(
            "accelerator must reuse the same open-truth authority as openPositions() (no divergent filter)",
            src.substringAfter("fun firstOpenForMint")
                .substringBefore("\n    }\n").contains("isOpenLifecycleWithQty6743(p)"),
        )
    }

    @Test
    fun `specialist ticket stamp fires whether intent was retrieved or created`() {
        // V5.0.7613 / V5.0.7871 — the TICKET stamp moved into ExecutableOpenGate:
        // publishTicket stamps a newly created ticket and reuseSealedIntent7871
        // stamps a retrieved one, both on the intent's own attemptId.
        val gate = File("src/main/kotlin/com/lifecyclebot/engine/ExecutableOpenGate.kt").readText()
        assertTrue(
            "TICKET must be stamped when a specialist ticket is created",
            gate.contains("ToolkitSignalSheet.recordDeskStage(lane7613, \"TICKET\", ticket.attemptId)"),
        )
        assertTrue(
            "TICKET must be stamped when a sealed specialist intent is retrieved",
            gate.contains("ToolkitSignalSheet.recordDeskStage(canonicalLane(intent.canonicalLane.ifBlank { lane }), \"TICKET\", intent.attemptId)"),
        )
    }

    @Test
    fun `specialist role liveness distinguishes fdg-blocked-all from sizing-choked`() {
        val toolkit = File("src/main/kotlin/com/lifecyclebot/engine/ToolkitSignalSheet.kt").readText()
        assertTrue(toolkit.contains("val status = preExecutionStatus8401(pool, qualified, intent, fdgAllow, fdgBlock) ?: when {"))
        assertEquals("FDG_BLOCKED_ALL", ToolkitSignalSheet.preExecutionStatus8401(10, 5, 0, 0, 3))
        assertEquals("FDG_BLOCKED_ALL", ToolkitSignalSheet.preExecutionStatus8401(10, 5, 1, 0, 3))
        assertNull("Only an allowed candidate with intent proceeds to mark/sizing diagnostics",
            ToolkitSignalSheet.preExecutionStatus8401(10, 5, 1, 2, 3))
    }

    @Test
    fun `final decision gate stamps use ExecutionBook-aligned primary lane not TradingModeTag`() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").readText()
        assertTrue(
            "FinalDecisionGate must resolve the ExecutionBook-aligned primary lane at FDG entry",
            src.contains("V5.0.6658 §SPECIALIST_LANE_STAMP_ALIGNMENT"),
        )
        assertTrue(
            "canonicalPrimaryLane6658 must be resolved from the caller's specialistLane (ExecutionBook desk)",
            src.contains("val canonicalPrimaryLane6658 = com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(\n            specialistLane?.takeIf { it.isNotBlank() } ?: tradingModeTag?.name ?: \"CORE\")"),
        )
        assertTrue(
            "executable sizing must receive canonicalPrimaryLane6658 as its lane",
            // Superseded by 9320: the same canonical lane now travels with the exact original proposal receipt.
            src.contains("resolveExecutableSize7835(ts, canonicalPrimaryLane6658, finalSize, config, candidateVersion7623,\n                proposedSizeSol, sizingReceipt9320)"),
        )
    }

    @Test
    fun `executor preflight pins pre-ticket lane to active intent when authority snapshot lags`() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(
            "Executor must consult ExecutableOpenGate.activeExecutionIntent6519 to converge preTicketLane6514",
            src.contains("V5.0.6658 §PRE_TICKET_LANE_INTENT_CONVERGENCE"),
        )
        assertTrue(
            "preTicketLane6514 must prefer the sealed active intent before snapshot and legacy fallbacks",
            src.contains("val preTicketLane6514 = activeIntentLane6658\n            ?: authority6513?.executionLane\n            ?: layerTag"),
        )
        // V5.0.6669 §LAYER_TAG_INTENT_CONVERGENCE — same fix on the derived
        // layerTag so requestedLane sent into canOpenExecutablePosition
        // matches the intent's canonicalLane.
        assertTrue(
            "Executor.layerTag derivation must consult activeIntentLane6658 (V5.0.6669)",
            src.contains("V5.0.6669 §LAYER_TAG_INTENT_CONVERGENCE"),
        )
        assertTrue(
            "layerTag chain must be ticket6513?.primaryLane -> authority6513?.executionLane -> activeIntentLane6658 -> outer layerTag",
            src.contains("val layerTag = ticket6513?.primaryLane\n            ?: authority6513?.executionLane\n            ?: activeIntentLane6658\n            ?: layerTag"),
        )
    }

    @Test
    fun `paper buy rejects sentinel provenance at entry so template prices cannot seal a canonical position`() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/Executor.kt").readText()
        assertTrue(
            "paperBuy must consult MarketDataProvenance6471 before sealing entry",
            src.contains("V5.0.6658 §ENTRY_PRICE_PROVENANCE_ENFORCEMENT"),
        )
        assertTrue(
            "paperBuy must reject when entryProvenance6658 is not AUTHORITATIVE",
            src.contains("MarketDataProvenance6471.classify(") &&
                src.contains("if (entryProvenance6658 != com.lifecyclebot.engine.truth.MarketDataProvenance6471.Provenance.AUTHORITATIVE)"),
        )
        assertTrue(
            "paperBuy must stamp markPaperBuyNotOpened(\"ENTRY_PROVENANCE_...\") to keep finality reconciliation intact",
            src.contains("markPaperBuyNotOpened(\"ENTRY_PROVENANCE_"),
        )
    }

    @Test
    fun `market data provenance flags standalone sentinel prices even when tuple varies`() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/MarketDataProvenance6471.kt").readText()
        assertTrue(
            "SENTINEL_PRICES_STANDALONE_6658 list must exist",
            src.contains("SENTINEL_PRICES_STANDALONE_6658 = doubleArrayOf"),
        )
        assertTrue(
            "classify() must consult the standalone sentinel-price list independent of the (mcap, liquidity) tuple",
            src.contains("V5.0.6658 §SENTINEL_PRICE_STANDALONE") &&
                src.contains("sentinel_price_standalone(\$price)"),
        )
        // The three observed operator sentinel prices must be listed.
        listOf("0.050250000", "0.000052530", "0.000000589600").forEach { p ->
            assertTrue("standalone sentinel-price list must contain $p", src.contains(p))
        }
    }

    @Test
    fun `every BotService caller of FinalDecisionGate wires specialistLane to the ExecutionBook desk`() {
        val bot = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        // Every call site must pass specialistLane so canonicalPrimaryLane6658
        // converges on the funnel desk instead of falling through to
        // tradingModeTag.name. Enumerate the operator lanes explicitly.
        val required = listOf(
            "specialistLane = compounderLane7614",
            "specialistLane = \"QUALITY\"",
            "specialistLane = \"BLUECHIP\"",
            "specialistLane = \"SHITCOIN\"",
            "specialistLane = \"MOONSHOT\"",
            "specialistLane = \"MANIPULATED\"",
            "specialistLane = \"EXPRESS\"",
            "specialistLane = \"DIP_HUNTER\"",
            "specialistLane = \"CORE\"",
        )
        required.forEach { needle ->
            assertTrue(
                "BotService must wire $needle into FinalDecisionGate.evaluate — otherwise the funnel loses stamps",
                bot.contains(needle),
            )
        }
    }
}
