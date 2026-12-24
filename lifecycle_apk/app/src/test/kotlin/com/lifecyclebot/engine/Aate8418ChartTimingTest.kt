package com.lifecyclebot.engine

import org.junit.Assert.assertTrue
import org.junit.Test

/** V5.0.8418 §NEVER_BUY_THE_UNRETRACED_IMPULSE / §CHART_TIMING_BINDS_FOR_SPECIALISTS. */
class Aate8418ChartTimingTest {
    private fun src(p: String) = java.io.File("src/main/kotlin/com/lifecyclebot/engine/$p").readText()

    @Test fun evidenceAdmitsReadTheChartFirst() {
        val plan = src("truth/TradePlan7739.kt")
        val body = plan.substringAfter("fun liveBlockReason(").substringBefore("private fun chartPlanRefusal8136(")
        val bars = body.indexOf("val stageBars8849 = barsFrom(ts, nowMs, entry8317 = true)")
        val read = body.indexOf("val read8418 = readForEntry7837(ts, nowMs, stageBars8849)")
        val stage = body.indexOf("val currentStage8849 = stageStands9727(ts.mint, currentStageWait8849(")
        val specificPlan = body.indexOf("if (specific8171?.admitted == true && optionalChartForAdmit(specific8171.specific, read8418.why)) {")
        assertTrue("the same observed chart is read before both stage and evidence admits", bars in 0 until read && read < stage && stage < specificPlan)
        assertTrue("a current sell-off or unretraced impulse must wait before the chart and evidence shortcuts",
            body.indexOf("if (currentStage8849 != null)") in stage until specificPlan)
        assertTrue(body.contains("if (evidenceAdmit8418 && read8418.setup != null)"))
        // 8849 centralises the 8419 unretraced-impulse rule before both alternate approvals.
        assertTrue(plan.contains("if (read.why == \"NO_PULLBACK_YET\" && unretracedImpulse8419(bars, tier))"))
        assertTrue("the chart stop never widens past the graded lane stop", body.contains("val stop8419 = minOf(read8418.stopPct, gradedStopMag8094(lane))"))
    }

    @Test fun theTradePlanBindsALiveSpecialistBuy() {
        val fdg = src("FinalDecisionGate.kt")
        val helper = fdg.substringAfter("private fun specialistAdvisoryBlock7845(").substringBefore("private fun cellProofBlock7731(")
        assertTrue(helper.contains("if (!paper) { try { PipelineHealthCollector.labelInc(\"FDG_TRADE_PLAN_BINDS_SPECIALIST_8418\") } catch (_: Throwable) {}; return plan8418 }"))
        // evaluate() itself is untouched (Aate8418FdgEvaluateTextTest pins its return block)
        assertTrue(fdg.indexOf("private fun specialistAdvisoryBlock7845(") < fdg.indexOf("fun evaluate("))
    }
}
