package com.lifecyclebot.engine.sell

/**
 * V5.0.9727 §HOW_FAST_IS_NOT_HOW_MUCH_SLIPPAGE — P0-04 of the 24 Dec repair order. 8337 took RAPID_FLUID_STOP out of the
 * emergency class because its slippage ladder paid 25-50 %. The same class also decided whether a sell waits for the
 * whole-wallet scan and a balance proof, so a fluid stop, a time stop and a profit lock all lost that too: 24 Dec
 * 3wKcXUXe (RAPID_FLUID_STOP) started +0.4 s, ended "balance unknown" +32.9 s, was parked for the proof poller and sold
 * +122.5 s; 11 Dec LDR (THESIS_TIME_STOP_7739) sold +406 s. A decided stop or profit lock now takes the short balance
 * read and, when that does not answer, the recorded amount clamped to the wallet's last read (StopBroadcast8363).
 * Slippage, routes, lease pre-emption and hold bypass still read [ProtectiveExitClass7807.isEmergency]. A sale into strength is not included.
 */
object SellProof9727 {
    fun sellsWithoutProofWait9727(reason: String?): Boolean {
        if (ProtectiveExitClass7807.isEmergency(reason)) return true
        val r = reason.orEmpty().uppercase()
        if (r.contains("TAKE_PROFIT") || r.contains("PROFIT_TAKE")) return false
        return r.contains("STOP") || com.lifecyclebot.engine.ProfitLock8363.profitLock8363(r)
    }
}
