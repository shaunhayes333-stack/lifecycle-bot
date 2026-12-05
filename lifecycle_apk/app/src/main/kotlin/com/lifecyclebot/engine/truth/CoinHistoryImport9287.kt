package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.LiveWinDNAStore
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/** Recover verifiable historical closes using their original position ID. A missing entry snapshot stays unknown. */
object CoinHistoryImport9287 {
    private val running = AtomicBoolean()
    fun restore(rows: List<LiveWinDNAStore.WinDNA>) {
        if (rows.isEmpty() || !running.compareAndSet(false,true)) return
        Thread({
            try {
                for (row in rows) {
                    if (row.positionId.isBlank() || row.economicEventId.isBlank() || !row.pnlPct.isFinite() ||
                        !row.settledSol9099.isFinite() || row.paperOrLive !in setOf("LIVE","PAPER")) continue
                    val entry = EntryStrategySnapshot6450.snapshot(row.positionId) ?: continue
                    if (entry.mint != row.mint || entry.entryLane != row.lane || entry.entrySetup != row.entrySetup ||
                        entry.entrySetup.isBlank() || entry.entrySetup == "UNKNOWN" || !entry.mode8090.equals(row.paperOrLive,true) ||
                        entry.entryTimestampMs !in 1L..row.ts) continue
                    val proof = CanonicalTerminalProof6699.resolve(row.positionId,row.economicEventId) ?: continue
                    if (proof.positionId != row.positionId || proof.economicEventId != row.economicEventId) continue
                    val detail = JSONObject().put("atBasis","ENTRY_TIMESTAMP").put("economicEventId",proof.economicEventId)
                        .put("entryAt",entry.entryTimestampMs).put("returnPct",row.pnlPct).put("pnlSol",row.settledSol9099)
                        .put("entryPrice",entry.entryPriceUsd.takeIf { it.isFinite() && it > 0 })
                        .put("entryLiq",entry.entryLiquidityUsd.takeIf { it.isFinite() && it > 0 })
                        .put("entryMcap",entry.entryMarketCapUsd.takeIf { it.isFinite() && it > 0 })
                        .put("exitReason",row.exitReason).put("clearedDoors",CoinGrades9286.clearedDoors(entry.authorizationReason))
                    CoinGrades9286.note(CoinGrades9286.Event(CoinGrades9286.Key(row.mint,row.paperOrLive,row.lane,row.entrySetup),
                        entry.entryTimestampMs,"RECOVERED_CLOSE",row.positionId,row.ts,detail.toString(),row.pnlPct))
                }
            } catch (_: Exception) {
                PipelineHealthCollector.labelInc("COIN_HISTORY_IMPORT_RETRY_9287")
            } finally { running.set(false) }
        },"coin-position-history").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
}
