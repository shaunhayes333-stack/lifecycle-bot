package com.lifecyclebot.engine

import android.content.SharedPreferences
import org.json.JSONObject

/** Canonical whole-position outcomes. The receipt and its mode-specific aggregate commit atomically. */
internal class CopyOutcomeLedger9311(private val preferences: () -> SharedPreferences) {
    data class Totals(val trades: Int = 0, val wins: Int = 0, val losses: Int = 0, val pnlSol: Double = 0.0) {
        fun add(pnl: Double) = Totals(trades + 1, wins + if (pnl > 0) 1 else 0,
            losses + if (pnl <= 0) 1 else 0, pnlSol + pnl)
        fun json() = JSONObject().put("trades", trades).put("wins", wins).put("losses", losses).put("pnlSol", pnlSol).toString()
    }
    enum class Result { APPLIED, DUPLICATE, CONFLICT, RETRY, INVALID, UNTRACKED, UNATTRIBUTED }
    private data class Pending(val receiptKey: String, val receipt: String, val totalKey: String, val totals: Totals)
    private val totals = HashMap<String, Totals>()
    private var pending: Pending? = null

    @Synchronized fun totals(wallet: String, paper: Boolean): Totals = readTotals(totalKey(wallet, if (paper) "PAPER" else "LIVE"))

    @Synchronized fun record(positionId: String, evidence: CopyEntryEvidence9311, pnlSol: Double): Result {
        if (positionId.isBlank() || !pnlSol.isFinite() || !evidence.matches(evidence.mint, evidence.mode, evidence.candidateVersion)) return Result.INVALID
        // Android commit(false) may already have changed its in-memory map. Retry the same transaction
        // before reading that map or admitting another outcome; never mistake that memory value for durability.
        if (!flush()) return Result.RETRY
        val mode = evidence.mode.uppercase(java.util.Locale.ROOT)
        val receiptKey = "position:$mode:$positionId"
        val receipt = JSONObject().put("positionId", positionId).put("copy", evidence.json()).put("pnlSol", pnlSol).toString()
        OffloadedPrefs8501.readStringStrict9311(preferences(), receiptKey)?.let { stored ->
            val same = try {
                val old = JSONObject(stored)
                old.getString("positionId") == positionId &&
                    CopyEntryEvidence9311.decode(old.optJSONObject("copy")) == evidence && old.getDouble("pnlSol") == pnlSol
            } catch (_: Exception) { false }
            return if (same) Result.DUPLICATE else Result.CONFLICT
        }
        val totalKey = totalKey(evidence.wallet, mode)
        val next = readTotals(totalKey).add(pnlSol)
        if (!next.pnlSol.isFinite()) return Result.INVALID
        pending = Pending(receiptKey, receipt, totalKey, next)
        return if (flush()) Result.APPLIED else Result.RETRY
    }

    private fun flush(): Boolean {
        val p = pending ?: return true
        val committed = try { preferences().edit().putString(p.receiptKey, p.receipt).putString(p.totalKey, p.totals.json()).commit() }
            catch (_: Throwable) { false }
        if (!committed) return false
        totals[p.totalKey] = p.totals
        pending = null
        return true
    }

    private fun readTotals(key: String): Totals = totals.getOrPut(key) {
        val raw = OffloadedPrefs8501.readStringStrict9311(preferences(), key) ?: return@getOrPut Totals()
        val j = JSONObject(raw)
        Totals(j.getInt("trades"), j.getInt("wins"), j.getInt("losses"), j.getDouble("pnlSol")).also {
            check(it.trades >= 0 && it.wins >= 0 && it.losses >= 0 && it.wins.toLong() + it.losses == it.trades.toLong() && it.pnlSol.isFinite())
        }
    }
    private fun totalKey(wallet: String, mode: String) = "wallet:$mode:$wallet"
}
