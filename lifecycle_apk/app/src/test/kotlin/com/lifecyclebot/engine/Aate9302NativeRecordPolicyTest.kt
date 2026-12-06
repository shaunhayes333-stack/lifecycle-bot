package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.NativeRecordPolicy9302
import org.junit.Assert.*
import org.junit.Test

class Aate9302NativeRecordPolicyTest {
    @Test fun absentOptionalClassifierDoesNotRequireAnUnearnedModelVote() {
        for (wait in listOf(null, "", "FLOW_UNOBSERVED", "STAGE_UNRESOLVED", "NO_PHASE_TRIGGER"))
            assertTrue(wait, NativeRecordPolicy9302.allows(true, true, false, wait))
    }

    @Test fun aKnownTimingRefusalOrAuthoritativeNegativeStillBinds() {
        for (wait in listOf("NO_RECLAIM", "FALLING_HOUR", "PRICE_STALE", "NEW_UNKNOWN_WAIT"))
            assertFalse(wait, NativeRecordPolicy9302.allows(true, true, false, wait))
        assertFalse(NativeRecordPolicy9302.allows(true, true, true, null))
        assertFalse(NativeRecordPolicy9302.allows(false, true, false, null))
        assertFalse(NativeRecordPolicy9302.allows(true, false, false, null))
    }
}
