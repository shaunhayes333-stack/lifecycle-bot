package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState

/** RAM-only projection of an exact lot into existing native books; no additional position store. */
object NativeEntryProjection9320 {
    fun read(ts: TokenState, attemptId: String = ""): NativeEntryContext9320.Context? {
        val view = ts.position
        val canonical = CanonicalPositionAuthority6441.getPosition(view.positionId)
        val committed = NativeEntryContext9320.confirmed(
            canonical,
            EntryStrategySnapshot6450.cachedManagement8384(view.positionId),
            view.positionId, ts.mint, view.isPaperPosition, view.entryTime, attemptId)
        if (committed != null) return committed
        return if (view.pendingVerify) NativeEntryContext9320.pending(
            ts.mint, view.isPaperPosition, attemptId, view.entryTime, view.positionId,
            canonical?.takeIf { it.mint == ts.mint && it.mode.equals(if (view.isPaperPosition) "paper" else "live", true) }?.lane
                ?: view.tradingMode) else null
    }

    /** Called after both registration and finality, covering either ordering without a latest-mint lookup. */
    fun refreshVerified(ts: TokenState, attemptId: String) {
        val context = read(ts, attemptId)?.takeIf { it.confirmed } ?: return
        when (context.lane) {
            "MOONSHOT" -> com.lifecyclebot.v3.scoring.MoonshotTraderAI.projectEntry9320(context)
            "PROJECT_SNIPER" -> com.lifecyclebot.v3.scoring.ProjectSniperAI.projectEntry9320(context)
            "QUALITY" -> com.lifecyclebot.v3.scoring.QualityTraderAI.projectEntry9320(context)
            "BLUECHIP" -> com.lifecyclebot.v3.scoring.BlueChipTraderAI.projectEntry9320(context)
            "SHITCOIN" -> com.lifecyclebot.v3.scoring.ShitCoinTraderAI.projectEntry9320(context)
        }
    }
}
