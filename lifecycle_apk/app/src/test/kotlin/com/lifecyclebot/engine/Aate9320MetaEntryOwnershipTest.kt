package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450 as Entries
import com.lifecyclebot.v3.scoring.MetaCognitionAI as Meta
import com.lifecyclebot.v3.scoring.ScoreComponent
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

class Aate9320MetaEntryOwnershipTest {
    private val fixtures = MetaEntryFixture9320()
    private val mint = "meta9320-same-full-mint"
    private val layer = Meta.AILayer.MOMENTUM_PREDICTOR
    private fun votes(score: Int = 15) = listOf(ScoreComponent("momentum", score, "observed"))
    @Before fun before() { Meta.reset(); fixtures.clear() }
    @After fun after() { Meta.reset(); fixtures.clear() }
    private fun count() = Meta.saveToJson().getInt("totalTradesAnalyzed")
    private fun close(id: String, pnl: Double = 10.0, mode: String = "live", asset: String = mint) =
        Meta.recordTradeOutcome(asset, "META", pnl, 60_000L, "CONFIRMED", positionId8535 = id, mode8535 = mode)
    private fun outcome(id: String, position: String? = null, partial: Boolean = false, trainable: Boolean = true) =
        CanonicalTradeOutcome(id, mint, "META", AssetClass.MEME, TradeMode.STANDARD, TradeSource.V3,
            TradeEnvironment.LIVE, 1_000L, 61_000L, 1.0, 1.1, 1.0, exitSol = 1.1,
            realizedPnlSol = 0.1, realizedPnlPct = 10.0, maxGainPct = null, maxDrawdownPct = null,
            holdSeconds = 60L, result = TradeResult.WIN, executionResult = ExecutionResult.EXECUTED,
            closeReason = "CONFIRMED", parentPositionId = position, isPartial = partial, isTrainable = trainable)

    @Test fun missing_position_seal_never_consumes_a_later_mint_scan() {
        Meta.recordFromScoreCard(mint, "LATER", votes(-15), "live")
        close("missing-old-position", -10.0)
        assertEquals(0, count())
        assertTrue(Meta.getAllLayerPerformance().isEmpty())
    }
    @Test fun missing_seal_does_not_retire_identity_before_late_restore() {
        close("late")
        fixtures.seal("late", mint, votes())
        close("late"); close("late")
        assertEquals(1, count())
        assertEquals(1, Meta.getAllLayerPerformance().getValue(layer).totalPredictions)
    }
    @Test fun wrong_account_mode_cannot_consume_or_retire_the_correct_entry() {
        fixtures.seal("paper", mint, votes(), "paper")
        Meta.recordFromScoreCard(mint, "LATER", votes(-15), "live")
        close("paper", mode = "live")
        assertEquals(0, count())
        close("paper", mode = "paper")
        assertEquals(1, count())
    }
    @Test fun wrong_mint_cannot_consume_or_retire_the_correct_entry() {
        fixtures.seal("position", mint, votes())
        close("position", asset = "another-mint")
        assertEquals(0, count())
        close("position")
        assertEquals(1, count())
    }
    @Test fun wrong_position_payload_in_an_index_slot_is_rejected() {
        val entry = fixtures.seal("real", mint, votes())
        fixtures.put("wrong-slot", entry)
        close("wrong-slot")
        assertEquals(0, count())
        close("real")
        assertEquals(1, count())
    }
    @Test fun interleaved_reentries_use_their_own_opposite_frozen_votes() {
        fixtures.seal("first", mint, votes(15))
        fixtures.seal("second", mint, votes(-15))
        Meta.recordFromScoreCard(mint, "LATER", votes(0), "live")
        close("second", -10.0); close("first", 10.0)
        assertEquals(2, count())
        assertEquals(2, Meta.getAllLayerPerformance().getValue(layer).correctPredictions)
    }
    @Test fun canonical_before_direct_counts_one_position_and_still_trains_its_roster() {
        fixtures.seal("position", mint, votes())
        Meta.onCanonicalOutcome(outcome("fill", "position"))
        close("position")
        assertEquals(1, count())
        assertEquals(1, Meta.getAllLayerPerformance().getValue(layer).totalPredictions)
    }
    @Test fun direct_before_canonical_does_not_suppress_a_different_reentry_on_the_same_mint() {
        fixtures.seal("first", mint, votes())
        close("first")
        Meta.onCanonicalOutcome(outcome("fill-first", "first"))
        Meta.onCanonicalOutcome(outcome("fill-second", "second"))
        assertEquals(2, count())
    }
    @Test fun independent_canonical_trade_ids_on_one_mint_are_distinct_and_idempotent() {
        Meta.onCanonicalOutcome(outcome("one")); Meta.onCanonicalOutcome(outcome("two")); Meta.onCanonicalOutcome(outcome("one"))
        assertEquals(2, count())
        assertTrue(Meta.getAllLayerPerformance().isEmpty())
    }
    @Test fun partial_or_invalid_accounting_does_not_claim_terminal_exposure() {
        Meta.onCanonicalOutcome(outcome("partial", "position", partial = true))
        Meta.onCanonicalOutcome(outcome("bad", "position", trainable = false))
        assertEquals(0, count())
        Meta.onCanonicalOutcome(outcome("final", "position"))
        assertEquals(1, count())
    }
    @Test fun model_state_restart_preserves_both_exposure_and_roster_receipts() {
        fixtures.seal("position", mint, votes()); close("position")
        val saved = Meta.exportState()
        Meta.reset(); Meta.importState(saved)
        close("position"); Meta.onCanonicalOutcome(outcome("fill", "position"))
        assertEquals(1, count())
        assertEquals(1, Meta.getAllLayerPerformance().getValue(layer).totalPredictions)
    }
    @Test fun receipt_capacity_evicts_only_oldest_and_never_clears_the_current_batch() {
        repeat(4_001) { Meta.onCanonicalOutcome(outcome("trade-$it")) }
        Meta.onCanonicalOutcome(outcome("trade-4000"))
        assertEquals(4_001, count())
        assertEquals(4_000, Meta.saveToJson().getJSONArray("countedExposures9320").length())
    }
    @Test fun concurrent_duplicate_delivery_has_one_learning_and_exposure_commit() {
        fixtures.seal("position", mint, votes())
        val start = CountDownLatch(1); val failure = AtomicReference<Throwable?>()
        val workers = List(24) { index -> Thread {
            try { start.await(); if (index % 2 == 0) close("position") else Meta.onCanonicalOutcome(outcome("fill", "position")) }
            catch (t: Throwable) { failure.compareAndSet(null, t) }
        }.apply { start() } }
        start.countDown(); workers.forEach { it.join(10_000L); assertFalse(it.isAlive) }
        failure.get()?.let { throw AssertionError("worker failed", it) }
        assertEquals(1, count()); assertEquals(1, Meta.getAllLayerPerformance().getValue(layer).totalPredictions)
    }
    @Test fun frozen_meta_confidence_is_not_recomputed_after_intervening_outcomes() {
        val comps = listOf("momentum", "narrative", "liquidity").map { ScoreComponent(it, 15, "observed") }
        val first = fixtures.seal("first", mint, comps)
        val frozen = JSONObject(first.metaForecast9320)
        repeat(30) { i -> fixtures.seal("other-$i", "other-mint-$i", comps); close("other-$i", asset = "other-mint-$i") }
        val latest = Meta.calculateMetaConfidence(Meta.predictionsFromComponents8527(comps))
        assertTrue(kotlin.math.abs(frozen.getDouble("confidence") - latest.confidence) > 0.01)
        val before = Meta.saveToJson().getDouble("metaCalibrationError")
        val probability = Meta.upwardProbability8527(frozen.getString("dominantSignal"), frozen.getDouble("confidence"))
        close("first", -10.0)
        assertEquals(before * 0.92 + probability * probability * 0.08, Meta.saveToJson().getDouble("metaCalibrationError"), 1e-12)
    }
    @Test fun legacy_entry_votes_remain_valid_without_inventing_a_historical_meta_forecast() {
        fixtures.seal("legacy", mint, votes(), frozen = false)
        close("legacy")
        assertEquals(1, Meta.getAllLayerPerformance().getValue(layer).correctPredictions)
        assertEquals(0.25, Meta.saveToJson().getDouble("metaCalibrationError"), 0.0)
    }
    @Test fun foreign_or_corrupt_meta_forecast_does_not_calibrate_this_position() {
        val first = fixtures.seal("first", mint, votes())
        val second = fixtures.seal("second", mint, votes())
        fixtures.put("second", second.copy(metaForecast9320 = first.metaForecast9320))
        close("second")
        assertEquals(0.25, Meta.saveToJson().getDouble("metaCalibrationError"), 0.0)
        fixtures.put("first", first.copy(metaForecast9320 = "broken-json")); close("first")
        assertEquals(0.25, Meta.saveToJson().getDouble("metaCalibrationError"), 0.0)
        assertEquals(2, Meta.getAllLayerPerformance().getValue(layer).totalPredictions)
    }
    @Test fun identity_free_close_does_not_borrow_a_forecast_from_the_mint() {
        Meta.recordFromScoreCard(mint, "META", votes(), "live")
        Meta.recordTradeOutcome(mint, "META", 10.0, 60_000L, "LEGACY", mode8535 = "live")
        assertEquals(0, count()); assertTrue(Meta.getAllLayerPerformance().isEmpty())
    }
    @Test fun frozen_entry_survives_snapshot_encoding_and_legacy_rows_stay_unknown() {
        val entry = fixtures.seal("roundtrip", mint, votes())
        val encoded = Entries.encodeSnapshot(entry)
        assertEquals(entry, Entries.decodeSnapshot(encoded.toString(), entry.positionId))
        encoded.remove("metaForecast9320")
        assertEquals("", Entries.decodeSnapshot(encoded.toString(), entry.positionId).metaForecast9320)
    }
    @Test fun first_entry_seal_freezes_once_and_idempotent_reseal_does_not_change_it() {
        val pending = fixtures.seal("seal-once", mint, votes(), frozen = false)
        val sealed = Entries.freezeSnapshot9320(pending, null)
        fixtures.put(pending.positionId, sealed)
        assertTrue(sealed.metaForecast9320.isNotBlank())
        repeat(24) { i -> fixtures.seal("change-$i", "change-$i", votes()); close("change-$i", asset = "change-$i") }
        assertEquals(sealed, Entries.freezeSnapshot9320(pending, sealed))
        assertEquals(sealed, Entries.snapshot(pending.positionId))
    }
    @Test fun canonical_sealed_layer_names_resolve_to_the_same_distinct_live_roster() {
        val raw = listOf(ScoreComponent("momentum", 15, "m"), ScoreComponent("entry", 10, "e"),
            ScoreComponent("volume", 12, "v"), ScoreComponent("orderflow", -12, "f"), ScoreComponent("behavior", 8, "b"))
        val entry = fixtures.seal("canonical-names", mint, raw)
        val restored = requireNotNull(Meta.sealedForecast8535(entry.positionId, mint, "live"))
        val live = Meta.predictionsFromComponents8527(raw)
        assertEquals(live.map { it.layer to it.rawScore }.toSet(), restored.predictions.map { it.layer to it.rawScore }.toSet())
        assertEquals(5, restored.predictions.size)
        assertNotNull(restored.metaAtEntry)
    }

}
