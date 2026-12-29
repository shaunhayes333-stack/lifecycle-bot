package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.LanePlaybook7907
import com.lifecyclebot.engine.cortex.SetupAuthority8535
import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.engine.truth.ChartDirection9607
import com.lifecyclebot.engine.truth.StrategyRank8153
import com.lifecyclebot.network.JupiterPriceIds8418
import java.util.concurrent.ConcurrentHashMap

/** The lane owns its live setup. Forward labels, voter seats and other coins' records have no vote here. */
internal object MemeEntrySetups {
    private val structure = setOf("FRESH_DEEP_POOL_8720", "DISTRIBUTED_HOLDERS_8720", "BROAD_DISTRIBUTION")
    private const val FLOW = "NAMED_EVENT_9881"
    private const val STRUCTURE_RUN = "STRUCTURE_WITH_SIGNED_RUN_9881"

    fun applies(mint: String, lane: String): Boolean =
        lane in LanePlaybook7907.menuLanes8383() && JupiterPriceIds8418.solanaMint8418(mint)

    fun confirmedStructure(id: String, pick: StrategyRank8153.Pick8153?): Boolean =
        id in structure && pick?.id == id && pick.basis == STRUCTURE_RUN

    fun select(lane: String, frame: LanePlaybook7907.F?, signedRun: () -> Boolean): StrategyRank8153.Pick8153? {
        if (frame == null) return null
        val events = LanePlaybook7907.matches(lane, frame)?.map { it.id } ?: return null
        return select(lane, events, frame, signedRun)
    }

    /** Preserve a timed entry already firing. Structure alone never opens a position.
     * The input list is the lane's own menu order, before any ordering by historical outcomes. */
    fun select(lane: String, fired: List<String>, frame: LanePlaybook7907.F?,
               signedRun: () -> Boolean): StrategyRank8153.Pick8153? {
        if (frame == null || fired.isEmpty() || LanePlaybook7907.envelope8383(lane, frame) != null) return null
        var watch: String? = null
        for (id in fired) {
            if (!LanePlaybook7907.inMenu9881(lane, id) ||
                LanePlaybook7907.retired8383(lane, id) || LanePlaybook7907.retired8555(lane, id)) continue
            if (id == "SPECIALIST_EDGE" || id == "COLOUR_SEQUENCE") continue
            if (id in structure) {
                if (watch == null && LanePlaybook7907.namedSetupFires9325(lane, id, frame) == true) watch = id
                continue
            }
            if (SetupAuthority8535.executable8535(id, frame) &&
                LanePlaybook7907.namedSetupFires9325(lane, id, frame) == true) return pick(id, FLOW)
        }
        return if (watch != null && signedRun()) pick(watch, STRUCTURE_RUN) else null
    }

    private fun pick(id: String, basis: String) =
        StrategyRank8153.Pick8153(id, StrategyRank8153.Tier8153.UNPROVEN, basis, false, emptyList())

    fun signedRun(ts: com.lifecyclebot.data.TokenState, nowMs: Long): Boolean =
        BuyerFlow8666.signedBreadth9879(ts.mint, nowMs) == 3 && ChartDirection9607.runNow9840(ts, nowMs)

    /** At most one recent named admission per lane. This display is never consulted by the trader. */
    data class Read(val atMs: Long, val lane: String, val mint: String, val setup: String, val verdict: String, val reason: String)
    private val recent = ConcurrentHashMap<String, Read>()
    fun note(mode: String, lane: String, mint: String, setup: String?, verdict: String, reason: String, nowMs: Long) {
        if (mode != "LIVE" || setup.isNullOrBlank() || !applies(mint, lane) ||
            !SetupAuthority8535.namedEvent(setup) || setup.startsWith("NATIVE_")) return
        val read = Read(nowMs, lane, mint, setup, verdict, reason.take(96))
        recent.compute(lane) { _, prior -> if (prior != null && prior.atMs > nowMs) prior else read }
    }
    fun latest(): List<Read> = recent.values.toList().sortedByDescending { it.atMs }
}
