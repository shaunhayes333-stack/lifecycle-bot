package com.lifecyclebot.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.7814 — autonomous self-healing starts from trade one. */
class Aate7814AutonomousSelfHealingFromTradeOneTest {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/" + rel).readText()

    @Test fun tunerHasNoFiftyTradeDeadZone() {
        val s = src("engine/LlmParameterTuner.kt")
        assertTrue(s.contains("TUNE_BOOTSTRAP_END = 1"))
        assertTrue(s.contains("requires first settled trade"))
        assertFalse(s.contains("TUNE_BOOTSTRAP_END = 50"))
        assertFalse(s.contains("cannot self-adjust until learning phase"))
    }

    @Test fun freeRangeTunerStrengthStartsAtFirstTrade() {
        val s = src("engine/FreeRangeMode.kt")
        assertTrue(s.contains("TUNER_RAMP_START = 1"))
        // superseded by V5.0.8321 — TUNER_RAMP_END = 1: full bounded authority from trade 1 (no 5% ramp).
        assertTrue(s.contains("TUNER_RAMP_END   = 1 "))
    }

    // superseded by V5.0.9977 (R513): no advisor moves a setting by itself; a setting moves only through the tuner's rule.
    @Test fun noAdvisorMovesASettingByItself9977() {
        val advisor = src("engine/truth/AutoPipelineAdvisor6462.kt")
        val self = src("engine/SelfHealingAdvisor.kt")
        assertFalse(advisor.contains("LlmParameterTuner.extractAndApply"))
        assertFalse(self.contains("autoApplySuggestions"))
        assertFalse(self.contains("GeminiCopilot"))
        assertTrue(advisor.contains("SelfHealingAdvisor.maybeAutoAdvise(ctx, \"tick6462\")"))
    }

    @Test fun safetyBoundsAndRollbackRemainIntact() {
        val tuner = src("engine/LlmParameterTuner.kt")
        val advisor = src("engine/truth/AutoPipelineAdvisor6462.kt")
        assertTrue(tuner.contains("ALLOWED_SPECS"))
        assertTrue(tuner.contains("coerceIn(-spec.maxStep * stepCapMultiplier"))
        assertTrue(tuner.contains("coerceIn(spec.min, spec.max)"))
        assertTrue(advisor.contains("autoApplied=0"))
        assertTrue(tuner.contains("if (why9977 != null) { rejected.add(\"\$key: \$why9977\"); continue }"))
    }
}
