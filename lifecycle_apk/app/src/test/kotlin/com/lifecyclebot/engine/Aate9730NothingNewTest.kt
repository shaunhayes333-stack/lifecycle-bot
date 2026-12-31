package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.PromoteFate9346
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9730 — a coin is read again when its facts move, not because the sweep came round. */
class Aate9730NothingNewTest {
    private fun fp(revision: Long = 7L, price: Double = 1.2e-5, atMs: Long = 1_000L) =
        PassInputs9414.fold9414(revision, 40, price, 6_000.0, 12_000.0, 55, false, atMs)

    @Test fun `the sweep does not repeat a gate's answer on the same facts`() {
        PassInputs9414.completed9414("Sweep9730a", "SUPERVISOR", fp(), "ENTRY_ZONE_9628")
        assertTrue(PassInputs9414.sweepRepeats9730("Sweep9730a", fp(), held = false))
    }

    @Test fun `any new fact or thirty seconds brings the coin straight back`() {
        PassInputs9414.completed9414("Sweep9730b", "SUPERVISOR", fp(), "ENTRY_ZONE_9628")
        assertFalse(PassInputs9414.sweepRepeats9730("Sweep9730b", fp(revision = 8L), held = false))
        assertFalse(PassInputs9414.sweepRepeats9730("Sweep9730b", fp(price = 1.3e-5), held = false))
        assertFalse(PassInputs9414.sweepRepeats9730("Sweep9730b", fp(atMs = 31_000L), held = false))
        assertFalse(PassInputs9414.sweepRepeats9730("Sweep9730b", null, held = false))
    }

    @Test fun `a coin that reached the lanes, a held coin and a new coin are always read`() {
        PassInputs9414.completed9414("Sweep9730c", "SUPERVISOR", fp(), null)
        assertFalse(PassInputs9414.sweepRepeats9730("Sweep9730c", fp(), held = false))
        PassInputs9414.completed9414("Sweep9730d", "SUPERVISOR", fp(), "ENTRY_ZONE_9628")
        assertFalse(PassInputs9414.sweepRepeats9730("Sweep9730d", fp(), held = true))
        assertFalse(PassInputs9414.sweepRepeats9730("Sweep9730never", fp(), held = false))
    }

    @Test fun `only the regular sweep asks, so every event keeps its own pass`() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        assertTrue(s.contains("if (origin == null && ts9651 != null && PassInputs9414.sweepRepeats9730("))
        assertEquals(1, Regex("sweepRepeats9730\\(mint").findAll(s).count())
    }

    // V5.0.9972 — a plain fast-lane wake is not started on facts its coin's last pass already stopped at a named gate
    @Test fun aPlainWakeOnTheSameFactsIsNotStarted9972() {
        PassInputs9414.completed9414("Wake9972a", "FAST_LANE_OTHER", fp(), "CHART_NOT_GREEN_9607_NO_BUYERS_9735")
        assertTrue(PassInputs9414.firstLookRepeats9972("Wake9972a", fp(), held = false, origin = "LAUNCH_PRINTS_8942_3"))
        assertFalse("a new print", PassInputs9414.firstLookRepeats9972("Wake9972a", fp(revision = 8L), held = false, origin = "LAUNCH_PRINTS_8942_3"))
        assertFalse("thirty seconds on", PassInputs9414.firstLookRepeats9972("Wake9972a", fp(atMs = 31_000L), held = false, origin = "LAUNCH_PRINTS_8942_3"))
        assertFalse("a held coin", PassInputs9414.firstLookRepeats9972("Wake9972a", fp(), held = true, origin = "LAUNCH_PRINTS_8942_3"))
        assertFalse("a fire's own pass", PassInputs9414.firstLookRepeats9972("Wake9972a", fp(), held = false, origin = "LAUNCH_RULE_8949"))
        assertFalse("a copy signal", PassInputs9414.firstLookRepeats9972("Wake9972a", fp(), held = false, origin = "COPY_SIGNAL"))
        assertFalse("a landed stage read", PassInputs9414.firstLookRepeats9972("Wake9972a", fp(), held = false, origin = "STAGE_READ_8950"))
        PassInputs9414.completed9414("Wake9972b", "FAST_LANE_OTHER", fp(), null)
        assertFalse("a coin that reached the lanes", PassInputs9414.firstLookRepeats9972("Wake9972b", fp(), held = false, origin = "LAUNCH_PRINTS_8942_3"))
        val s = File("src/main/kotlin/com/lifecyclebot/engine/BotService.kt").readText()
        val f = s.substringAfter("private fun fastLaneEvaluate7277(").substringBefore("val scheduled9321 =")
        assertTrue(f.contains("heardNudge9321 == null && curveAnswer9327 == null && offer9499 == null && review9499 == null && cross9645 == null"))
        assertTrue(f.contains("PassInputs9414.firstLookRepeats9972(mint,"))
    }

    @Test fun `the old-launch replay lets live trading settle first and paper is unchanged`() {
        assertTrue(LaunchReplay8744.settles9730(0L, live = true))
        assertTrue(LaunchReplay8744.settles9730(LaunchReplay8744.SETTLE_MS_9730 - 1L, live = true))
        assertFalse(LaunchReplay8744.settles9730(LaunchReplay8744.SETTLE_MS_9730, live = true))
        assertFalse(LaunchReplay8744.settles9730(0L, live = false))
    }

    // V5.0.9954 — opening the report in the first eight minutes no longer starts the replay early (5.0.9951: byReport=1, GC 190 s of 474)
    @Test fun theReportsAskWaitsForTheSettleToo9954() {
        val replay = File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchReplay8744.kt").readText()
        val tick = replay.substringAfter("fun tick9581(").substringBefore("\n    }\n")
        assertTrue(tick.contains("if (settles9730(nowMs - firstTickMs9730, live9730)) return"))
        assertFalse(tick.contains("!byReader && settles9730"))
    }

    @Test fun `a banned Mayhem coin is named, and no other refusal is renamed`() {
        assertEquals("MAYHEM_BANNED", PromoteFate9346.fateOf9346(null, 1e-8, 4000.0, 6000.0, bannedMayhem = true))
        assertEquals("INTAKE_REFUSED_PRICED", PromoteFate9346.fateOf9346(null, 1e-8, 4000.0, 6000.0))
    }
}
