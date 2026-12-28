package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import com.lifecyclebot.engine.truth.RunnerFunnel8297
import org.json.JSONObject

/** Forecast provenance is execution evidence, never an authorization or a return. */
object ForecastEntryCredit9553 {
    data class Stamp(val mint: String, val lane: String, val mode: String, val version: Long,
                     val at: Long, val score: Int, val regime: String, val quality: String, val phase: String,
                     val predictedPWin: Double = Double.NaN, val expectedPnl: Double = Double.NaN,
                     val policySignals9866: PolicyVector9866? = null)
    data class Bound(val positionId: String, val attempt: String, val sealedAt: Long, val stamp: Stamp) {
        internal fun matches(pid: String, mint: String, lane: String, mode: String, version: Long, terminalAt: Long): Boolean =
            pid.isNotBlank() && positionId == pid && attempt.isNotBlank() &&
                stamp.mode in setOf("LIVE", "PAPER") && stamp.mode.equals(mode, true) &&
                stamp.mint == mint && stamp.lane.equals(lane, true) && version > 0L && stamp.version == version &&
                stamp.at > 0L && sealedAt >= stamp.at && terminalAt >= sealedAt
    }

    internal fun freeze(ticket: ExecutableOpenGate.ExecutionIntent?, pid: String, mint: String, mode: String): Bound? {
        val t = ticket ?: return null
        val stamp = t.forecastCredit9553 ?: return null
        if (!t.fdgAllowed || t.mint != mint || t.mode != mode) return null
        val opened = CanonicalPositionAuthority6441.getPosition(pid) ?: return null
        if (opened.positionId != pid || opened.mint != mint || !opened.lane.equals(t.canonicalLane, true) ||
            !opened.mode.equals(mode, true) || opened.lifecycle != CanonicalPositionAuthority6441.Lifecycle.OPEN) return null
        return Bound(pid, t.attemptId, t.createdAt, stamp).takeIf {
            it.matches(pid, mint, t.canonicalLane, mode, t.candidateVersion, t.createdAt)
        }
    }

    internal fun fromTerminal(env: CanonicalFinalizedTradeBus6464.Envelope): Stamp? {
        if (!env.learningEligible || !RunnerFunnel8297.automatic9499(env) ||
            env.tradeId.isBlank() || env.economicEventId.isBlank() || !env.realizedReturnPct.isFinite()) return null
        val snap = EntryStrategySnapshot6450.snapshot(env.positionId) ?: return null
        if (snap.positionId != env.positionId || snap.mint != env.mint || !snap.mode8090.equals(env.mode, true)) return null
        val bound = snap.forecastCredit9553 ?: return null
        return bound.stamp.takeIf {
            bound.matches(env.positionId, env.mint, env.lane, env.mode, snap.candidateVersion8090, env.atMs)
        }
    }

    internal fun encode(b: Bound) = JSONObject().put("pid", b.positionId).put("attempt", b.attempt).put("seal", b.sealedAt)
        .put("mint", b.stamp.mint).put("lane", b.stamp.lane).put("mode", b.stamp.mode).put("v", b.stamp.version)
        .put("at", b.stamp.at).put("score", b.stamp.score).put("regime", b.stamp.regime)
        .put("quality", b.stamp.quality).put("phase", b.stamp.phase).apply {
            if (b.stamp.predictedPWin.isFinite()) put("pWin", b.stamp.predictedPWin)
            if (b.stamp.expectedPnl.isFinite()) put("ePnl", b.stamp.expectedPnl)
            b.stamp.policySignals9866?.let { put("policySignals9866", org.json.JSONArray(it.values().toList())) }
        }

    internal fun decode(j: JSONObject?): Bound? = j?.let {
        Bound(it.optString("pid"), it.optString("attempt"), it.optLong("seal"),
            Stamp(it.optString("mint"), it.optString("lane"), it.optString("mode"), it.optLong("v"),
                it.optLong("at"), it.optInt("score"), it.optString("regime"), it.optString("quality"), it.optString("phase"),
                it.optDouble("pWin", Double.NaN), it.optDouble("ePnl", Double.NaN),
                it.optJSONArray("policySignals9866")?.takeIf { a -> a.length() == 6 }
                    ?.let { a -> PolicyVector9866.from(DoubleArray(6) { k -> a.optDouble(k, Double.NaN) }) }))
    }
}
