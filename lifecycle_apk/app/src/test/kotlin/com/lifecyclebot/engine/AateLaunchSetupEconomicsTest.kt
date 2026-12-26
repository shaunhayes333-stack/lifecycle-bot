package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionEdge8180
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Candidate8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Decision8136
import com.lifecyclebot.engine.truth.CandidateAdmission8136.Terminal8136
import com.lifecyclebot.engine.truth.LaunchEdge9275
import org.junit.Assert.*
import org.junit.Test

class AateLaunchSetupEconomicsTest {
    private val edge = LaunchEdge9275
    private val setup = "BUYERS_DOMINATING"
    // WAVE's lane and setup. The report lacks its actual projected gross and cost.
    // Values below exercise both sides of the very same quote and margin.
    private val launch = Candidate8136("7jz4gizeoejwaGJTLQQ4RTQ4pEr1B2HTGpzcqtQ6pump",
        "MOONSHOT", setup, stage = "BASE_START", live = true, expectedGrossPct = 12.0,
        costPct = 6.0, costSizeSol = 0.024, costMargin8391 = 1.5)
    private val refused = Decision8136(Terminal8136.REFUSE, "PER_TOKEN_RANK_LOW_9144",
        true, setup, 6.0, emptyList(), costPct = 6.0, costSizeSol = .024, costMargin8391 = 1.5)

    @Test fun passingLaunchCannotOverruleMissingOrUnprofitableSetupEconomics() {
        val reason = "EXECUTION_ECONOMICS_8136"
        assertTrue(edge.edgeAdvisoryPure9277(reason, launch.costPct, launch.costMargin8391))
        for (gross in listOf(Double.NaN, Double.POSITIVE_INFINITY, -5.0, 0.0, 4.0, 6.0, 8.99)) {
            val d = refused.copy(reason = reason, expectedNetPct = gross - launch.costPct)
            assertNull(edge.pricedPass9277(launch.copy(expectedGrossPct = gross), d))
        }
        assertNull(edge.pricedPass9277(launch.copy(costSizeSol = 0.0), refused))
        assertNull(edge.pricedPass9277(launch.copy(costPct = Double.NaN), refused))
        assertNull(edge.pricedPass9277(launch.copy(live = false), refused))
        assertNull(edge.pricedPass9277(launch, refused.copy(terminal = Terminal8136.DEFER_DATA)))
    }

    @Test fun clearsAtItsOwnMarginAndCarriesOnlyItsOwnMove() {
        for (gross in listOf(9.0, 12.0, 15.0)) {
            val d = requireNotNull(edge.pricedPass9277(launch.copy(expectedGrossPct = gross), refused))
            assertTrue(d.admitted)
            assertEquals(setup, d.chosenSetup)
            assertEquals(gross - launch.costPct, d.expectedNetPct, 0.0)
            assertEquals(launch.costSizeSol, d.costSizeSol, 0.0)
            assertTrue(AdmissionEdge8180.carriesEdge8180(d))
            assertTrue(edge.passesAtGate9277("NO_PLAN_WAIT_7739", d))
            assertFalse(edge.passesAtGate9277("STRUCTURAL_RISK_8136", d))
        }
    }

    @Test fun aLargeProjectionOrMandateCannotExpandTheLaunchBudget() {
        for (gross in listOf(20.0, 50.0)) {
            val d = requireNotNull(edge.pricedPass9277(launch.copy(expectedGrossPct = gross), refused))
            assertEquals(9.95, d.expectedNetPct, 1e-10)
            assertTrue(d.trace.last().contains("projectedNet=${gross - launch.costPct}"))
            assertTrue(d.trace.last().contains("allowedNet=${d.expectedNetPct} capped=LEGACY_LAUNCH_LIMIT_9277"))
        }
        val below = requireNotNull(edge.pricedPass9277(launch, refused))
        assertEquals(6.0, below.expectedNetPct, 0.0)
        assertFalse(below.trace.last().contains("capped="))
        assertNull(edge.pricedPass9277(launch.copy(expectedGrossPct = 50.0, costPct = 15.95, costMargin8391 = 1.0), refused))
    }

    @Test fun alternativeCanOnlyUseItsOwnProjection() {
        val id = "EARLY_SUSTAINED_DEMAND"
        val alternative = refused.copy(chosenSetup = id)
        assertNull(edge.pricedPass9277(launch, alternative))
        assertNull(edge.pricedPass9277(launch.copy(expectedGrossBySetup = mapOf(id to 3.0)), alternative))
        val c = launch.copy(expectedGrossPct = 3.0, expectedGrossBySetup = mapOf(id to 11.0))
        val d = requireNotNull(edge.pricedPass9277(c, alternative))
        assertEquals(id, d.chosenSetup)
        assertEquals(5.0, d.expectedNetPct, 0.0)
    }

    @Test fun aPassMarkerAloneDoesNotSettleTheLaterGate() {
        val d = refused.copy(terminal = Terminal8136.ADMIT, reason = "NATIVE_QUALIFIED_ADMIT_8259",
            trace = listOf("launchEdge9277 admitted"))
        assertTrue(edge.passesAtGate9277("NO_PLAN_WAIT_7739", d))
        for (net in listOf(-1.0, 0.0, 2.99, Double.NaN, Double.POSITIVE_INFINITY))
            assertFalse(edge.passesAtGate9277("NO_PLAN_WAIT_7739", d.copy(expectedNetPct = net)))
        assertFalse(edge.passesAtGate9277("NO_PLAN_WAIT_7739", d.copy(costSizeSol = Double.NaN)))
    }
}
