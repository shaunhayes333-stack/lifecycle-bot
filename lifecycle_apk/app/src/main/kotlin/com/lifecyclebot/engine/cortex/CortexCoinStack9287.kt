package com.lifecyclebot.engine.cortex

import com.lifecyclebot.engine.SpecialistBrainBridge7542
import com.lifecyclebot.engine.truth.CoinGrades9286
import com.lifecyclebot.v3.V3Decision
import com.lifecyclebot.v4.meta.FragilityReport
import com.lifecyclebot.v4.meta.LiquidityFragilityAI
import org.json.JSONObject

/** Each existing producer executes on its original caller and cadence. Only immutable observations are retained. */
object CortexCoinStack9287 {
    internal data class V3(val state: String, val score: Int?, val confidence: Double?, val reason: String, val at: Long, val available: Long = at)
    private val latest = object : LinkedHashMap<Pair<String,String>, V3>(256,0.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String,String>,V3>?) = size > 1024
    }
    private val nativeTimes = object : LinkedHashMap<Pair<String,String>, Long>(256,0.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String,String>,Long>?) = size > 1024
    }
    internal fun result(d: V3Decision, at: Long): V3 = when (d) {
        is V3Decision.Execute -> V3("EXECUTE",d.score,d.confidence,"",at)
        is V3Decision.Watch -> V3("WATCH",d.score,d.confidence.toDouble(),"",at)
        is V3Decision.ShadowOnly -> V3("SHADOW_ONLY",d.score,d.confidence.toDouble(),d.reason,at)
        is V3Decision.Blocked -> V3("BLOCKED",null,null,d.reason,at)
        is V3Decision.BlockFatal -> V3("FATAL",null,null,d.reason,at)
        is V3Decision.Rejected -> V3("REJECTED",null,null,d.reason,at)
        is V3Decision.Error -> V3("ERROR",null,null,d.message,at)
        is V3Decision.NotReady -> V3("NOT_READY",null,null,d.reason,at)
    }

    fun runV3(mint: String, mode: String, evaluate: () -> V3Decision): V3Decision {
        val start = System.currentTimeMillis()
        val decision = try { evaluate() } catch (failure: Exception) {
            publishV3(mint, mode,V3("ERROR",null,null,failure.javaClass.simpleName,start,System.currentTimeMillis()))
            throw failure
        }
        publishV3(mint,mode,result(decision,start).copy(available = System.currentTimeMillis()))
        return decision
    }

    private fun publishV3(mint: String, mode: String, v: V3) {
        val key = mint to mode
        val changed = synchronized(latest) {
            val old = latest[key]
            if (old != null && old.at > v.at) false else {
                latest[key] = v
                old == null || old.state != v.state || old.score != v.score || old.reason != v.reason || old.confidence != v.confidence
            }
        }
        if (changed) CoinGrades9286.note(CoinGrades9286.Event(CoinGrades9286.Key(mint,mode,"","UNKNOWN"),v.at,"V3","",v.available,
            JSONObject().put("state",v.state).put("score",v.score).put("confidence",v.confidence?.takeIf { it.isFinite() }).put("reason",v.reason).toString()))
    }

    fun runV4(mint: String, source: String, evaluate: () -> FragilityReport): FragilityReport {
        val previous = LiquidityFragilityAI.getReportFor(mint,"")
        val current = evaluate()
        if (previous == null || previous.fragilityLevel != current.fragilityLevel) {
            CoinGrades9286.decision(mint,"","","MARKET",current.timestamp,"V4",source,
                JSONObject().put("level",current.fragilityLevel.name).put("fragility",current.fragilityScore.takeIf { it.isFinite() }))
        }
        return current
    }

    fun signals(mint: String, mode: String, evaluate: () -> SpecialistBrainBridge7542.Snapshot): SpecialistBrainBridge7542.Snapshot {
        val snapshot = evaluate()
        val key = mint to mode
        if (snapshot.mint != mint) return snapshot
        val fresh = synchronized(nativeTimes) {
            if ((nativeTimes[key] ?: Long.MIN_VALUE) >= snapshot.evaluatedAtMs) false
            else { nativeTimes[key] = snapshot.evaluatedAtMs; true }
        }
        // V5.0.9413 §A_SIGNALS_ROW_ONLY_WHEN_THE_SIGNALS_CHANGED — owner, 11 Dec 05:09 ("back test everything"; the 04:14
        // repairs): every fresh native evaluation wrote a permanent SIGNALS row (nested JSON of every lane's opinion,
        // toString, queued to the coin-grade writer) — ~490 rows a minute, most identical to the coin's previous row but for
        // the signal time. A row is now written when any gradeable lane's setup, score, scale, eligibility or reason changed
        // since the coin's last row in this mode; an unchanged evaluation is counted (signalsUnchanged9413), not written.
        if (fresh && unchangedSignals9413(key, snapshot)) return snapshot
        if (fresh) {
            val lanes = JSONObject()
            for ((lane,op) in snapshot.originalOpinions8522) {
                if (!op.gradeable) continue
                lanes.put(lane,JSONObject().put("setup",op.firedSetup8535).put("raw",op.rawScore8535)
                    .put("scale",op.scaleMax8535).put("eligible",op.eligible).put("reason",op.reason).put("signalAt",op.signalAtMs8535))
            }
            CoinGrades9286.decision(mint,"","",mode,snapshot.evaluatedAtMs,"SIGNALS",detail = lanes)
        }
        return snapshot
    }

    private val signalHash9413 = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, Int>()
    private val signalsUnchanged9413 = java.util.concurrent.atomic.AtomicLong(0L)
    private val signalsWritten9413 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure (V5.0.9413): the content of a SIGNALS row without its times — gradeable lanes' setup, score, scale, eligibility, reason. */
    internal fun signalsHash9413(opinions: Map<String, SpecialistBrainBridge7542.Opinion>): Int {
        var h = 1
        for ((lane, op) in opinions) {
            if (!op.gradeable) continue
            h = 31 * h + lane.hashCode(); h = 31 * h + op.firedSetup8535.hashCode(); h = 31 * h + op.rawScore8535.hashCode()
            h = 31 * h + op.scaleMax8535.hashCode(); h = 31 * h + op.eligible.hashCode(); h = 31 * h + op.reason.hashCode()
        }
        return h
    }

    private fun unchangedSignals9413(key: Pair<String, String>, snapshot: SpecialistBrainBridge7542.Snapshot): Boolean {
        val h = signalsHash9413(snapshot.originalOpinions8522)
        if (signalHash9413.size > 8_000) signalHash9413.clear()
        val same = signalHash9413.put(key, h) == h
        if (same) signalsUnchanged9413.incrementAndGet() else signalsWritten9413.incrementAndGet()
        return same
    }

    fun signalsLine9413(): String = "signalsRows9413{written=${signalsWritten9413.get()} unchangedNotWritten=${signalsUnchanged9413.get()}}"

    internal fun v3(mint: String, mode: String, at: Long): V3? = synchronized(latest) {
        latest[mint to mode]?.takeIf { at - it.at in 0L..5_000L && it.available <= at }
    }
    internal fun describe(mint: String, mode: String, at: Long): JSONObject {
        val o = JSONObject()
        v3(mint,mode,at)?.let { o.put("v3State",it.state).put("v3At",it.at).put("v3Available",it.available).put("v3Score",it.score).put("v3Reason",it.reason) }
        LiquidityFragilityAI.getReportFor(mint,"")?.takeIf { at - it.timestamp in 0L..5_000L }?.let {
            o.put("v4Level",it.fragilityLevel.name).put("v4At",it.timestamp)
            if (it.fragilityScore.isFinite()) o.put("v4Fragility",it.fragilityScore)
        }
        return o
    }
    /** A missing score or known refusal never becomes a positive Cortex read. Other desks keep their own signals. */
    internal fun supportsStack(detail: JSONObject): Boolean = (detail.optString("v3State") == "EXECUTE" || detail.optString("v3State") == "WATCH") &&
        detail.has("v3Score") && when (detail.optString("v4Level")) {
            "STABLE","MODERATE","FRAGILE" -> true
            else -> false
        }
}
