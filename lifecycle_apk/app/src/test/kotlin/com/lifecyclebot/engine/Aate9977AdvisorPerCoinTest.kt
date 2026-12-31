package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9977 (R513) — owner, 1 Jan 03:30: "fix it", on the Self-Healing Advisor's "stopLossPct +0.5, exitScoreThreshold +5.0"
 * from CORE's lane totals. The coins are the 5.0.9973 export's own rows.
 */
class Aate9977AdvisorPerCoinTest {
    private fun coin(sym: String, net: Double, peak: Double, landMs: Long, fill: Double, trigS: Double, slip: Double) =
        SelfHealingAdvisor.Coin9977(sym, "${sym}mint", "CORE", net, peak, landMs, fill, trigS, slip, "EXIT")
    private fun faults(c: SelfHealingAdvisor.Coin9977) = SelfHealingAdvisor.classify9977(c).map { it.first }

    @Test fun eachCoinNamesItsOwnFault() {
        // 3d2rAL: buy landed 14.6 s after its decision (3.2 % under its mark); kept +105.7 % of a +138.6 % peak
        assertEquals(listOf(SelfHealingAdvisor.FAULT_LANDING_9977), faults(coin("3d2rAL", 105.7, 138.6, 14_559, -3.23, Double.NaN, Double.NaN)))
        // Forever (6ycv3s): sale confirmed 17.6 s after its stop, its loss against the trigger not recorded
        assertEquals(listOf(SelfHealingAdvisor.FAULT_EXIT_LATE_9977), faults(coin("Forever", -18.97, 5.8, 3_460, -3.71, 17.6, Double.NaN)))
        // Smile.dog (2oKVFq8t): never green after its buy, closed -40.4 %
        assertEquals(listOf(SelfHealingAdvisor.FAULT_ENTRY_9977), faults(coin("Smile", -40.44, -12.0, -1, Double.NaN, 10.6, -1.59)))
        // JDwf31Ye: buy landed in 5.5 s; its last sale 10.8 s after its trigger, 5.3 pts under it
        assertEquals(listOf(SelfHealingAdvisor.FAULT_LANDING_9977, SelfHealingAdvisor.FAULT_EXIT_LATE_9977),
            faults(coin("JDwf31", 85.5, 108.2, 5_520, 1.42, 10.8, -5.29)))
        // GSdYrkMk: nothing to name
        assertTrue(faults(coin("GSdYrk", 5.48, 10.1, 4_377, 1.24, 0.0, Double.NaN)).isEmpty())
        // a coin that peaked +60 % and kept +10 % gave back more than half
        assertEquals(listOf(SelfHealingAdvisor.FAULT_GIVEBACK_9977), faults(coin("x", 10.0, 60.0, 2_000, 0.0, 1.0, 0.0)))
    }

    @Test fun aFindingNamesItsCoinAndIsNeverApplied() {
        val f = SelfHealingAdvisor.findings9977(listOf(coin("Forever", -18.97, 5.8, 3_460, -3.71, 17.6, Double.NaN)), 1L).single()
        assertEquals(listOf("Forevermint"), f.coins)
        assertTrue(f.reason.startsWith("Forever (CORE): sale confirmed 17.6 s after its trigger"))
        assertEquals("high", f.severity)
        assertFalse(SelfHealingAdvisor.applyable9977(f))
        // the advisor's 1 Jan proposal: a lane total, no coin
        assertFalse(SelfHealingAdvisor.applyable9977(SelfHealingAdvisor.Suggestion("a", 1L, "stopLossPct", 0.5, "CORE -5.36 %", "-", "med")))
    }

    @Test fun noSettingMovesWithoutCoinsAndItsReplay() {
        assertNotNull(LlmParameterTuner.evidence9977("stopLossPct", listOf("JDwf31")))          // a locked rule governs it
        assertNotNull(LlmParameterTuner.evidence9977("exitScoreThreshold", listOf("JDwf31")))
        assertEquals("no coins named (R513)", LlmParameterTuner.evidence9977("behaviorAggressionLevel", emptyList()))
        assertNotNull(LlmParameterTuner.evidence9977("behaviorAggressionLevel", listOf("JDwf31")))     // no replay registered
        for (k in LlmParameterTuner.allowedKeys()) assertNotNull(k, LlmParameterTuner.evidence9977(k, listOf("JDwf31")))
    }

    /** Every tuner key read by a file that a locked rule checks is in the governed set. */
    @Test fun theGovernedSetFollowsTheLockedRules() {
        val locked = Regex("\"file\":\\s*\"([^\"]+)\"").findAll(File("../ci/locked_rules.json").readText()).map { it.groupValues[1] }.toSet()
        val main = File("src/main/kotlin")
        val sources = main.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }
            .filterNot { it.name == "LlmParameterTuner.kt" || it.name == "BotConfig.kt" || it.name == "ConfigStore.kt" || it.path.contains("/ui/") }
            .map { "app/" + it.path to it.readText() }.toList()
        for (k in LlmParameterTuner.allowedKeys()) {
            val re = Regex("\\.$k\\b")
            val readers = sources.filter { re.containsMatchIn(it.second) }.map { it.first }
            if (readers.any { it in locked }) assertTrue("$k is read by a locked file: ${readers.filter { it in locked }}", k in LlmParameterTuner.GOVERNED_9977)
        }
    }

    @Test fun theAdvisorsApplyNothingAndTheDialogOffersApplyOnlyForAProposal() {
        val self = File("src/main/kotlin/com/lifecyclebot/engine/SelfHealingAdvisor.kt").readText()
        assertFalse(self.contains("GeminiCopilot"))
        assertTrue(self.contains("if (!applyable9977(suggestion)) return false to \"a per-coin finding: nothing to apply (R513)\""))
        val ui = File("src/main/kotlin/com/lifecyclebot/ui/PipelineHealthActivity.kt").readText()
        assertTrue(ui.contains("if (anyApplyable9977) builder.setPositiveButton(\"Apply ALL\")"))
    }
}
