package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.LanePlaybook7907
import org.junit.Assert.*
import org.junit.Test

class AateSetupBoundaryTest {
    @Test fun unknownLabelDoesNotDeclareItselfAnExternalEvent() {
        for (id in listOf("UNREGISTERED_TEST_LABEL", "ALLOW", "NATIVE_READY_8270:UNKNOWN", "NATIVE_RULE_8535:")) {
            assertEquals(false, LanePlaybook7907.namedSetupFires9325("EXPRESS", id, null))
        }
        assertNull(LanePlaybook7907.namedSetupFires9325("EXPRESS", "RUNNER_FORMING_8260", null))
    }

    @Test fun missingCurveDepthCantCreateAChartStage() {
        for (q in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(TokenMetricStageRouter.chartStage8473(5, true, 5.0, 1.0, 40.0, 0.0, 60.0, 40.0, 20.0,
                TokenMetricStageRouter.phaseLiq9742(q, true)))
        }
    }
}
