package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450 as Entries
import com.lifecyclebot.v3.scoring.MetaCognitionAI as Meta
import com.lifecyclebot.v3.scoring.ScoreComponent
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*

/** These witnesses use only APIs present in frozen 9319, so both original and repaired owners execute them. */
class Aate9320MetaResidualWitnessTest {
    private val old = linkedMapOf<String, Entries.Snapshot?>()
    @Suppress("UNCHECKED_CAST") private fun store() = Entries.javaClass.getDeclaredField("snapshots").apply { isAccessible = true }
        .get(Entries) as MutableMap<String, Entries.Snapshot>
    private fun seal(id: String, scores: String = "{\"ReflexAI\":15}") {
        if (!old.containsKey(id)) old[id] = store()[id]
        store()[id] = Entries.Snapshot(id, "same-mint", "CORE", "test", "test", "test", "test", "observed",
            15, 10.0, 20_000.0, 1_000L, "", mode8090 = "live", educationScores8491 = scores)
    }
    private fun close(id: String = "position") = Meta.recordTradeOutcome("same-mint", "META", 10.0, 60_000L, "CONFIRMED", positionId8535 = id, mode8535 = "live")
    private fun count() = Meta.saveToJson().getInt("totalTradesAnalyzed")
    @Before fun before() = Meta.reset()
    @After fun after() { Meta.reset(); old.forEach { (key, value) -> if(value == null) store().remove(key) else store()[key] = value }; old.clear() }
    @Test fun absent_seal_never_teaches_a_later_scan_as_the_executed_forecast() {
        Meta.recordFromScoreCard("same-mint", "LATER", listOf(ScoreComponent("momentum", -15, "later")), "live")
        close()
        assertEquals(0, count())
    }
    @Test fun unavailable_seal_then_valid_restore_remains_retryable() {
        close(); seal("position"); close()
        assertEquals(1, count())
    }
    @Test fun canonical_names_in_the_real_entry_decoder_are_recognised() {
        seal("position", "{\"momentum\":15}")
        close()
        assertEquals(1, count())
        assertEquals(1, Meta.getAllLayerPerformance().getValue(Meta.AILayer.MOMENTUM_PREDICTOR).correctPredictions)
    }
    @Test fun replay_after_model_restart_does_not_learn_the_same_sealed_position_twice() {
        seal("position"); close()
        val saved = Meta.exportState(); Meta.reset(); Meta.importState(saved); close()
        assertEquals(1, count())
    }
    @Test fun no_position_identity_cannot_borrow_the_last_mint_forecast() {
        Meta.recordFromScoreCard("same-mint", "LATER", listOf(ScoreComponent("momentum", 15, "later")), "live")
        close("")
        assertEquals(0, count())
    }
    @Test fun legacy_sealed_votes_do_not_reconstruct_a_missing_historical_meta_probability() {
        seal("position"); close()
        assertEquals(1, count())
        assertEquals(0.25, Meta.saveToJson().getDouble("metaCalibrationError"), 0.0)
    }
}
