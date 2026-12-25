package com.lifecyclebot.v3.scoring

import com.lifecyclebot.engine.truth.*
import org.json.JSONArray
import org.json.JSONObject

/** 8096/8114/8200 education component of the existing scorer. No authority to admit or size.
 * Immutable published weights: scoring never reads disk, mutable outcomes, or a different desk. */
internal object SealedLayerTrust {
    const val KEY = "ENTRY_LAYER_TRUST_8096_V1"
    private data class Stat(var n: Int = 0, var mass: Double = 0.0, var hits: Double = 0.0)
    private val books = mutableMapOf<String, MutableMap<String, Stat>>()
    private val seen = LinkedHashSet<String>()
    private var through = 0L
    @Volatile private var epoch = 0L
    @Volatile private var views: Map<String, View> = emptyMap()
    class View(private val inner: Map<String, Double>, private val outer: Map<String, Double>) {
        fun vote(c: ScoreComponent, outside: Boolean): ScoreComponent {
            if (c.fatal || c.value == 0) return c
            val factor = (if (outside) outer else inner)[EducationSubLayerAI.componentNameToLayer(c.name)] ?: return c
            val value = (c.value * factor).toInt()
            return if (value == c.value || value == 0) c else c.copy(value = value, reason = c.reason + " | scoped education 8096")
        }
    }
    fun view(mode: String, lane: String): View? {
        if (views.isEmpty() || epoch != LearningEpoch8164.epochMs8164()) return null
        return views[mode.uppercase() + ":" + CanonicalLaneIdentity6506.canonical(lane)]
    }
    private fun publish(scope: String) {
        val inner = HashMap<String, Double>(); val outer = HashMap<String, Double>()
        for ((name, s) in books.getValue(scope)) {
            if (s.n < 20) continue
            val accuracy = (s.hits + 2.5) / (s.mass + 5.0)
            val factor = (0.7 + accuracy * 0.8).coerceIn(0.7, 1.5)
            inner[name] = factor
            if (s.n >= 50) outer[name] = factor
        }
        views = views + (scope to View(inner, outer))
    }
    fun terminal(e: CanonicalFinalizedTradeBus6464.Envelope) {
        val seal = EntryStrategySnapshot6450.cachedManagement8384(e.positionId) ?: return
        learn(e, seal)
    }
    internal fun learn(e: CanonicalFinalizedTradeBus6464.Envelope, seal: EntryStrategySnapshot6450.Snapshot): Boolean {
        val mode = e.mode.uppercase(); val lane = CanonicalLaneIdentity6506.canonical(e.lane)
        if (!e.terminal || !e.learningEligible || e.positionId.isBlank() || e.mint.isBlank() || e.tradeId.isBlank() ||
            !AssetClass.fromLane(lane).isSolanaOnChain || !CanonicalLaneIdentity6506.sameLane(lane, seal.entryLane) ||
            e.mint != seal.mint || e.positionId != seal.positionId || !mode.equals(seal.mode8090,true) ||
            seal.entryTimestampMs <= 0L || seal.entryTimestampMs >= e.atMs || LearningEpoch8164.preEpoch8164(seal.entryTimestampMs) ||
            ManualTrade9727.ownersTrade9727(e.exitReason,seal.entrySource) || ManualTrade9727.ownersTrade9727(e.exitReason,e.entrySource) ||
            !ExitEvidence9483.eligibleOutcome(e.exitReason,e.realizedPnlSol,e.realizedReturnPct) || kotlin.math.abs(e.realizedReturnPct) < 1.0) return false
        if (when(mode) {
            "LIVE" -> e.proofState != "LIVE_FINALIZED" && e.proofState != "LIVE_RECONCILED"
            "PAPER" -> e.proofState != "PAPER_SIMULATED"
            else -> true
        }) return false
        val votes = EducationSubLayerAI.decodeEntryScores8491(seal.educationScores8491)
        if (votes.isEmpty() || votes.none { it.value != 0 }) return false
        val scope = "$mode:$lane"; val id = "$mode:${e.positionId}"
        val weight = 1.0 + kotlin.math.abs(e.realizedReturnPct.coerceIn(-95.0,1000.0)) / 25.0
        synchronized(this) {
            if (epoch != LearningEpoch8164.epochMs8164()) clear()
            if (e.atMs <= through || !seen.add(id)) return false
            if (seen.size > 4096) { through = maxOf(through, e.atMs - 1); seen.retainAll(setOf(id)) }
            val book = books.getOrPut(scope) { mutableMapOf() }
            for ((name,v) in votes) if (v != 0) {
                val s = book.getOrPut(name) { Stat() }
                s.n++; s.mass += weight
                if ((v > 0) == (e.realizedPnlSol > 0.0)) s.hits += weight
            }
            publish(scope)
        }
        return true
    }
    @Synchronized fun clear() {
        views = emptyMap(); books.clear(); seen.clear(); through = 0L; epoch = LearningEpoch8164.epochMs8164()
    }
    @Synchronized fun exportState(): String {
        val rows = JSONArray()
        for ((scope, book) in books) for ((name,s) in book)
            rows.put(JSONArray().put(scope).put(name).put(s.n).put(s.mass).put(s.hits))
        return JSONObject().put("epoch",epoch).put("through",through).put("seen",JSONArray(seen.toList())).put("rows",rows).toString()
    }
    @Synchronized fun importState(raw: String) {
        val o = JSONObject(raw); if (o.getLong("epoch") != LearningEpoch8164.epochMs8164()) return
        val rows = o.getJSONArray("rows"); val ids = o.getJSONArray("seen")
        val next = mutableMapOf<String,MutableMap<String,Stat>>()
        for (i in 0 until rows.length()) {
            val r = rows.getJSONArray(i); val s = Stat(r.getInt(2),r.getDouble(3),r.getDouble(4))
            require(s.n > 0 && s.mass.isFinite() && s.mass >= s.n && s.hits in 0.0..s.mass)
            next.getOrPut(r.getString(0)) { mutableMapOf() }[r.getString(1)] = s
        }
        val keys = (0 until ids.length()).map { ids.getString(it) }; val cutoff = o.getLong("through")
        clear(); through = cutoff; seen.addAll(keys); books.putAll(next); books.keys.forEach { publish(it) }
    }
}
