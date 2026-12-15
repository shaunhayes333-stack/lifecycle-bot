package com.lifecyclebot.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class Aate9553ConsensusProvenanceTest {
    @Test fun repeatedForecastAndItsMetaConditionStillHaveOneOrigin() {
        val labels = listOf("FORWARD_COMPONENT_NEGATIVE=pWin=.20", "FUSED_LIVE_NEGATIVE=pWin=.21",
            "FUSED_LIVE_NEGATIVE=pWin=.22", "META_POLICY_NEGATIVE=conv=.6")
        assertEquals(1, BrainConsensusGate.independentSoftEvidence9553(labels))
        assertEquals(2, BrainConsensusGate.independentSoftEvidence9553(labels +
            listOf("REALISED_LIVE_NEGATIVE=n=15", "REALISED_LIVE_NEGATIVE=n=20")))
    }

    @Test fun absenceAndCohortDiagnosticsArentIndependentEvidence() {
        assertEquals(0, BrainConsensusGate.independentSoftEvidence9553(emptyList()))
        assertEquals(0, BrainConsensusGate.independentSoftEvidence9553(listOf(
            "LOSING_PATTERN_DANGER_ZONE=CORE", "LEARNED_TOXIC_LANE=CORE",
            "FORWARD_COMPONENT_NEGATIVE_MISSING", "SENTIENCE_ADVISORY=mood=HUMBLED")))
    }
}
