package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent
import org.json.JSONObject

/**
 * Evidence only. The old signal binder lives inside an unused sizing helper and matches
 * only on mint. Record the actual native verdict for an exact ticket in the existing
 * execution log. No profile registration, multiplier, reward, decision or fill inference.
 */
object HunterTrace9498 {
    data class Read(val mint: String, val scoredMs: Long, val tier: String, val score: Double,
                    val capUsd: Double, val signals: String)

    internal data class Key(val mint: String, val attempt: String, val version: Long, val ticketMs: Long)
    private val pending = LinkedHashMap<Key, Read?>()
    private const val LIMIT = 64

    private fun key(ticket: ExecutionIntent?): Key? {
        val t = ticket ?: return null
        if (t.mode != "LIVE" || !t.fdgAllowed || t.canonicalLane != "MOONSHOT" ||
            t.mint.isBlank() || t.attemptId.isBlank() || t.candidateVersion <= 0L || t.createdAt <= 0L) return null
        return Key(t.mint, t.attemptId, t.candidateVersion, t.createdAt)
    }

    private fun matches(k: Key, r: Read) = r.mint == k.mint && r.scoredMs in 1L..k.ticketMs &&
        r.score.isFinite() && r.capUsd.isFinite() && r.capUsd > 0.0 && r.signals.isNotBlank() &&
        r.signals.length <= 2048 && r.signals.all { it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == ',' } &&
        (r.tier == "NORMAL" || r.tier == "STRONG" || r.tier == "ELITE")

    /** Duplicate staging is idempotent. Two different reads for one key leave an explicit gap. */
    internal fun stage(ticket: ExecutionIntent?, attempt: String, read: Read?) {
        val k = key(ticket) ?: return
        if (k.attempt != attempt || read == null || !matches(k, read)) return
        synchronized(pending) {
            if (pending.containsKey(k)) {
                if (pending[k] != read) pending[k] = null
            } else {
                if (pending.size >= LIMIT) pending.remove(pending.keys.first())
                pending[k] = read
            }
        }
    }

    internal fun take(ticket: ExecutionIntent?): Read? {
        val k = key(ticket) ?: return null
        return synchronized(pending) { pending.remove(k) }
    }

    internal fun clear() = synchronized(pending) { pending.clear() }

    internal fun encode(r: Read, k: Key): JSONObject = JSONObject()
        .put("mint", r.mint).put("attempt", k.attempt).put("version", k.version)
        .put("ticketMs", k.ticketMs).put("scoredMs", r.scoredMs)
        .put("tier", r.tier).put("score", r.score).put("capUsd", r.capUsd).put("signals", r.signals)

    internal fun decode(o: JSONObject?, k: Key): Read? {
        if (o == null || k.mint.isBlank() || k.attempt.isBlank() || k.version <= 0L) return null
        if (o.optString("mint") != k.mint || o.optString("attempt") != k.attempt ||
            o.optLong("version", 0L) != k.version || o.optLong("ticketMs", 0L) != k.ticketMs) return null
        val r = Read(k.mint, o.optLong("scoredMs", 0L), o.optString("tier", ""),
            o.optDouble("score", Double.NaN), o.optDouble("capUsd", Double.NaN), o.optString("signals", ""))
        return r.takeIf { matches(k, it) }
    }
}
