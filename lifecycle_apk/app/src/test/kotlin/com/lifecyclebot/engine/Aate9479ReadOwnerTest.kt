package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AdmissionHandoff8144.LaneRead8144
import com.lifecyclebot.engine.truth.AdmissionRunnerTrace8144
import org.junit.Assert.assertEquals
import org.junit.Test

class Aate9479ReadOwnerTest {
    @Test fun useAnActualReadForTheLaneInsteadOfInventingOne() {
        val core = LaneRead8144("CORE", true, 61, "test")
        val express = LaneRead8144("EXPRESS", false, 62, "test")
        val owner = AdmissionRunnerTrace8144
        assertEquals("", owner.readOwner9479(emptyList()))
        assertEquals("CORE", owner.readOwner9479(listOf(express, core)))
        assertEquals("EXPRESS", owner.readOwner9479(listOf(express)))
        assertEquals("EXPRESS", owner.readOwner9479(listOf(core, express.copy(eligible = true))))
    }
}
