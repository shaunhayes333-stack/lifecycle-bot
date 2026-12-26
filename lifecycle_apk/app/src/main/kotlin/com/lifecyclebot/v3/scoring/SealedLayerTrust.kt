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
    // V1 did not persist event times for individual IDs. Keep those exact keys
    // until reset. Never invent clocks for them from the last delivery.
    private const val LIMIT = 4096
    private val legacy = LinkedHashSet<String>()
    private data class Stamp(val scope: String, val at: Long)
    private val recent = HashMap<String, LinkedHashMap<String, Stamp>>()
    private val retired = HashMap<String, Long>()

    // Called under the learning lock. Retire the oldest batch of a busy lane
    // by event time, never by the arrival time of an unrelated callback.
    private fun remember(mode: String, scope: String, id: String, at: Long): Boolean {
        if (at <= through || at <= (retired[scope] ?: 0L) || id in legacy) return false
        val index = recent.getOrPut(mode) { LinkedHashMap() }
        if (id in index) return false
        index[id] = Stamp(scope, at)
        if (index.size > LIMIT) {
            val busy = index.values.groupingBy { it.scope }.eachCount().maxByOrNull { it.value }!!.key
            val times = index.values.filter { it.scope == busy }.map { it.at }.sorted()
            val cutoff = times[(times.size - 1) / 16]
            retired[busy] = cutoff
            val iter = index.values.iterator()
            while (iter.hasNext()) {
                val stamp = iter.next()
                if (stamp.scope == busy && stamp.at <= cutoff) iter.remove()
            }
        }
        return true
    }
    private var through = 0L
    @Volatile private var epoch = 0L
    @Volatile private var views: Map<String, View> = emptyMap()
    class View(private val inner: Map<String, Double>, private val outer: Map<String, Double>,
               private val originMint: String? = null) {
        // Existing mode/lane publications have no single mint provenance.
        // They stay readable for regression and research only.
        fun forCandidate(mint: String): View? = takeIf { mint.isNotBlank() && originMint == mint }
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
            if (!remember(mode, scope, id, e.atMs)) return false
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
        views = emptyMap(); books.clear(); legacy.clear(); recent.clear(); retired.clear(); through = 0L; epoch = LearningEpoch8164.epochMs8164()
    }
    @Synchronized fun exportState(): String {
        val rows = JSONArray()
        for ((scope, book) in books) for ((name,s) in book)
            rows.put(JSONArray().put(scope).put(name).put(s.n).put(s.mass).put(s.hits))
        val keys = JSONArray()
        val times = JSONArray()
        for (id in legacy) keys.put(id)
        for (index in recent.values) for ((id, stamp) in index) {
            keys.put(id)
            times.put(JSONArray().put(stamp.scope).put(stamp.at))
        }
        // Android exposes a raw Map constructor. Preserve each scoped Long as a JSON number.
        val floors = JSONObject()
        for ((scope, at) in retired) floors.put(scope, at)
        // Older readers use the conservative maximum cutoff and the full key list.
        return JSONObject().put("epoch",epoch).put("seen",keys).put("rows",rows)
            .put("through", maxOf(through, retired.values.maxOrNull() ?: 0L))
            .put("originalThrough", through).put("retired", floors)
            .put("legacySize", legacy.size).put("stamps", times).toString()
    }
    @Synchronized fun importState(raw: String) {
        val o = JSONObject(raw); if (o.getLong("epoch") != LearningEpoch8164.epochMs8164()) return
        val rows = o.getJSONArray("rows"); val ids = o.getJSONArray("seen")
        val next = mutableMapOf<String,MutableMap<String,Stat>>()
        for (i in 0 until rows.length()) {
            val r = rows.getJSONArray(i); val s = Stat(r.getInt(2),r.getDouble(3),r.getDouble(4))
            require(s.n > 0 && s.mass.isFinite() && s.mass >= s.n && s.hits in 0.0..s.mass)
            require(next.getOrPut(r.getString(0)) { mutableMapOf() }.put(r.getString(1), s) == null)
        }
        val scoped = o.has("originalThrough")
        val cutoff = o.getLong(if (scoped) "originalThrough" else "through")
        val legacySize = if (scoped) o.getInt("legacySize") else ids.length()
        val stamps = if (scoped) o.getJSONArray("stamps") else JSONArray()
        val floors = if (scoped) o.getJSONObject("retired") else JSONObject()
        require(cutoff >= 0 && legacySize in 0..LIMIT && ids.length() <= LIMIT * 3 &&
            stamps.length() == ids.length() - legacySize)
        val limits = floors.keys().asSequence().associateWith { key ->
            floors.getLong(key).also { require(key in next && it > cutoff) }
        }
        require(o.getLong("through") == maxOf(cutoff, limits.values.maxOrNull() ?: 0L))
        val old = LinkedHashSet<String>()
        val restored = HashMap<String, LinkedHashMap<String, Stamp>>()
        for (i in 0 until ids.length()) {
            val id = ids.getString(i)
            val mode = id.substringBefore(':')
            require(mode in setOf("LIVE", "PAPER") && id.substringAfter(':', "").isNotBlank())
            if (i < legacySize) { require(old.add(id)); continue }
            val row = stamps.getJSONArray(i - legacySize)
            val scope = row.getString(0)
            val at = row.getLong(1)
            require(scope in next && scope.startsWith("$mode:") && at > (limits[scope] ?: cutoff))
            val index = restored.getOrPut(mode) { LinkedHashMap() }
            require(id !in old && index.size < LIMIT && index.put(id, Stamp(scope, at)) == null)
        }
        clear()
        through = cutoff
        legacy.addAll(old)
        retired.putAll(limits)
        recent.putAll(restored)
        books.putAll(next)
        books.keys.forEach { publish(it) }
    }
}
