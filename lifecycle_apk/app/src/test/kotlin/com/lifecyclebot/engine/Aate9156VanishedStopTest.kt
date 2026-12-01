package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ForwardReturnLabeler7731
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9156 — a collapse-then-silent coin teaches the edge model its stop fill; labels cost at the live ticket. */
class Aate9156VanishedStopTest {
    private val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/ForwardReturnLabeler7731.kt").readText()

    @Test fun live_ticket_cost() {
        assertEquals(3.0, ForwardReturnLabeler7731.COST_SIZE_USD_7731, 0.0)
    }

    @Test fun vanished_dead_learns_the_stop() {
        val dead = src.substringAfter("== Vanished7944.DEAD) {").substringBefore("unavailable8395(")
        assertTrue(dead.contains("learnVanishedStop9156(o)"))
        val body = src.substringAfter("private fun learnVanishedStop9156(o: Obs) {").substringBefore("private val vanishedStopLearned9156")
        assertTrue(body.contains("ForwardLabelRecipe9043.stoppedAt9139(stop, edgeStopFill9139(o, stop)) - o.costPct"))
        assertTrue(body.contains("o.edge8537 = null"))
        assertTrue(body.contains("EdgeModel8537.learn(snap, y, false)"))
        assertTrue(ForwardReturnLabeler7731.edgeTargetLine8915().contains("vanishedStopLearned9156="))
    }
}
