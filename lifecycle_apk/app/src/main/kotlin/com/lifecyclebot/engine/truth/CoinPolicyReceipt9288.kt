package com.lifecyclebot.engine.truth

import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.UnifiedPolicyHead
import org.json.JSONObject

/** The training receipt is separate from cash finality. A delivery without a bound sample receives its own status. */
internal object CoinPolicyReceipt9288 {
    private val features = listOf("mlEntryConf","symGreenLight","evRatio","metaConviction","fwdPWin","candConf")
    fun file(position: String, mint: String, mode: String, pnl: Double, update: UnifiedPolicyHead.Update9288) {
        if (AATEApp.appContextOrNull() == null) return
        val at = System.currentTimeMillis()
        val entry = EntryStrategySnapshot6450.snapshot(position)?.takeIf {
            it.mint == mint && it.entryLane.equals(update.owner,true) && it.mode8090.equals(mode,true)
        }
        val entryAt = entry?.entryTimestampMs?.takeIf { it in 1L..at }
        val body = JSONObject().put("positionId",position).put("status",update.status).put("settledReturnPct",pnl)
            .put("model","UnifiedPolicyHead").put("headBefore",update.beforeHead).put("headAfter",update.afterHead)
            .put("pBeforeUpdate",update.before?.takeIf { it.isFinite() }).put("pAfterUpdate",update.after?.takeIf { it.isFinite() })
            .put("atBasis",if (entryAt == null) "DELIVERY_TIME" else "ENTRY_TIMESTAMP")
        update.features?.let { x ->
            val vector = JSONObject()
            features.forEachIndexed { i, name -> x.getOrNull(i)?.takeIf { it.isFinite() }?.let { vector.put(name,it) } }
            body.put("frozenFeatures",vector)
        }
        val basis = entryAt ?: at
        CoinGrades9286.note(CoinGrades9286.Event(CoinGrades9286.Key(mint,mode,update.owner,entry?.entrySetup?.ifBlank { "UNKNOWN" } ?: "UNKNOWN"),
            basis,"POLICY_UPDATE",position + "|" + update.status,at,body.toString()))
    }
}
