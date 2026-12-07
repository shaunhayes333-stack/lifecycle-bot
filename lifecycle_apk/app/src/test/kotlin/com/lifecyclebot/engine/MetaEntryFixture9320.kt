package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import com.lifecyclebot.v3.scoring.MetaCognitionAI as Meta
import com.lifecyclebot.v3.scoring.ScoreComponent
import org.json.JSONObject

/** Exact immutable entry fixtures shared by retained MetaCognition regressions. No production state is persisted. */
internal class MetaEntryFixture9320 {
    private val installed = linkedMapOf<String, EntryStrategySnapshot6450.Snapshot?>()
    @Suppress("UNCHECKED_CAST")
    private fun snapshots() = EntryStrategySnapshot6450.javaClass.getDeclaredField("snapshots").apply { isAccessible = true }
        .get(EntryStrategySnapshot6450) as MutableMap<String, EntryStrategySnapshot6450.Snapshot>
    fun id(mint: String, mode: String = "live") = "meta9320|${mode.lowercase()}|$mint"
    fun record(mint: String, symbol: String, components: List<ScoreComponent>, mode8535: String = "live") {
        Meta.recordFromScoreCard(mint, symbol, components, mode8535)
        seal(id(mint, mode8535), mint, components, mode8535)
    }
    fun seal(positionId: String, mint: String, components: List<ScoreComponent>, mode: String = "live",
             frozen: Boolean = true): EntryStrategySnapshot6450.Snapshot {
        val scores = JSONObject().apply { components.forEach { put(it.name, it.value) } }.toString()
        val entry = EntryStrategySnapshot6450.Snapshot(positionId, mint, "MEME", "fixture", "fixture", "fixture",
            "fixture", "observed_fixture", components.sumOf { it.value }, 20.0, 20_000.0, 1_000L, "",
            mode8090 = mode, educationScores8491 = scores,
            metaForecast9320 = if (frozen) Meta.freezeEntryForecast9320(positionId, mint, mode, scores) else "")
        put(positionId, entry)
        return entry
    }
    fun put(key: String, entry: EntryStrategySnapshot6450.Snapshot) {
        if (!installed.containsKey(key)) installed[key] = snapshots()[key]
        snapshots()[key] = entry
    }
    fun remove(key: String) { if (!installed.containsKey(key)) installed[key] = snapshots()[key]; snapshots().remove(key) }
    fun clear() {
        installed.forEach { (key, old) -> if (old == null) snapshots().remove(key) else snapshots()[key] = old }
        installed.clear()
    }
}
