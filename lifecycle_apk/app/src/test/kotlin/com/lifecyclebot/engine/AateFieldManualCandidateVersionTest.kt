package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FieldManual7715.FoundationPrior
import com.lifecyclebot.engine.truth.LearnedAdmissionInputs6909 as Inputs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AateFieldManualCandidateVersionTest {
    @Test fun absentNewVersionDoesNotReuseEitherSignAndFreshOppositeStaysOnOwnVersion() {
        for (sign in listOf(1, -1)) {
            val mint = "manual-version-test-$sign"
            val earlier = FoundationPrior(3.0 * sign, "v7")
            val later = FoundationPrior(-2.0 * sign, "v8")
            val time = System.currentTimeMillis()
            Inputs.retainFoundation7715("EXPRESS", mint, false, 7, earlier, time)
            assertNull(Inputs.cachedFoundation7715("EXPRESS", mint, false, 8, time + 1))
            assertEquals(earlier, Inputs.cachedFoundation7715("EXPRESS", mint, false, 7, time + 1))
            Inputs.retainFoundation7715("EXPRESS", mint, false, 8, later, time + 2)
            assertEquals(later, Inputs.cachedFoundation7715("EXPRESS", mint, false, 8, time + 3))
            assertEquals(earlier, Inputs.cachedFoundation7715("EXPRESS", mint, false, 7, time + 3))
        }
    }

    @Test fun versionMatchStillRequiresExactBookLaneMintAndFreshness() {
        val mint = "manual-version-scope"
        val time = System.currentTimeMillis()
        val prior = FoundationPrior(2.0, "own")
        Inputs.retainFoundation7715("EXPRESS", mint, false, 7, prior, time)
        Inputs.retainFoundation7715("EXPRESS", mint, false, 7, FoundationPrior(-3.0, "older"), time - 1)
        Inputs.retainFoundation7715("EXPRESS", mint, false, 0, prior, time)
        assertNull(Inputs.cachedFoundation7715("EXPRESS", mint, false, 0, time))
        assertNull(Inputs.cachedFoundation7715("EXPRESS", mint, true, 7, time))
        assertNull(Inputs.cachedFoundation7715("MOONSHOT", mint, false, 7, time))
        assertNull(Inputs.cachedFoundation7715("EXPRESS", mint.uppercase(), false, 7, time))
        assertEquals(prior, Inputs.cachedFoundation7715(" express ", mint, false, 7, time + 60_000))
        assertNull(Inputs.cachedFoundation7715("EXPRESS", mint, false, 7, time + 60_001))
    }
}
