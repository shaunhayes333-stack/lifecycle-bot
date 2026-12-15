package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EntryStrategySnapshot6450
import org.json.JSONObject

/** The sealed attempt behind a live buy awaiting balance proof, owned by its reserved canonical position. */
internal object LivePendingAttempt7868 {
    data class Binding(
        val attemptId: String,
        val lane: String,
        val atMs: Long,
        val entry7871: EntryStrategySnapshot6450.Snapshot? = null,
        val candidateVersion7876: Long = 0L,
        val positionId: String = "",
        val mint: String = "",
    )

    // Superseded by V5.0.9311: the volatile mint map lost the entry on restart and could bind an older fill
    // to a later attempt. This record is evidence, not a filled entry; promotion still owns setEntry().
    private val book = PendingAttemptBook9311(
        read = LearningPersistence::loadImmutableExecutionEvidenceStrict9311,
        write = LearningPersistence::saveImmutableExecutionEvidence8093,
    )

    fun bind(mint: String, attemptId: String, lane: String, positionId: String,
             nowMs: Long = System.currentTimeMillis(),
             entry7871: EntryStrategySnapshot6450.Snapshot? = null,
             candidateVersion7876: Long = 0L) {
        if (!book.bind(Binding(attemptId, lane, nowMs, entry7871, candidateVersion7876, positionId, mint)))
            try { PipelineHealthCollector.labelInc("PENDING_ENTRY_BINDING_NOT_DURABLE_9311") } catch (_: Throwable) {}
    }

    fun completePromotedEntry9311(mint: String, positionId: String, entryPriceUsd: Double,
                                 entryForPosition: (String) -> EntryStrategySnapshot6450.Snapshot?,
                                 onExecuted: (Binding) -> String,
                                 sealEntry: (EntryStrategySnapshot6450.Snapshot) -> Boolean): Boolean =
        book.completePromotedEntry(mint, positionId, entryPriceUsd, entryForPosition, onExecuted, sealEntry)
}

/** Bounded resident index; durable rows remain exact execution evidence and are never selected by mint alone. */
internal class PendingAttemptBook9311(
    private val read: (String) -> String?,
    private val write: (String, String) -> Boolean,
) {
    private data class Row(val binding: LivePendingAttempt7868.Binding, val raw: String, var durable: Boolean)
    private val rows = LinkedHashMap<String, Row>()

    @Synchronized fun bind(binding: LivePendingAttempt7868.Binding): Boolean {
        if (!valid(binding)) return false
        val prior = try { lookup(binding.positionId) } catch (_: Throwable) { return false }
        if (prior != null) {
            // A repeated pending notification keeps the first frozen clock and entry; another attempt cannot replace it.
            if (prior.binding.attemptId != binding.attemptId || prior.binding.mint != binding.mint || prior.binding.lane != binding.lane ||
                prior.binding.candidateVersion7876 != binding.candidateVersion7876) return false
            return persist(prior)
        }
        val row = Row(binding, try { encode(binding) } catch (_: Exception) { return false }, false)
        val saved = persist(row)
        trim(binding.atMs)
        if (rows.size < MAX_RESIDENT) rows[binding.positionId] = row
        else {
            // Durable rows can be read back; never grow resident memory indefinitely during a storage outage.
            rows.entries.firstOrNull { it.value.durable }?.let { rows.remove(it.key); rows[binding.positionId] = row }
        }
        return saved
    }

    @Synchronized fun forPosition(mint: String, positionId: String, nowMs: Long): LivePendingAttempt7868.Binding? {
        val row = try { lookup(positionId) } catch (_: Throwable) { null } ?: return null
        val b = row.binding
        if (b.mint != mint || nowMs - b.atMs !in 0L..TTL_MS) return null
        if (!row.durable) persist(row)
        // Do not erase before promotion seals the immutable entry: a failed snapshot write may need this same evidence again.
        return b
    }

    /** Caller supplies an already-confirmed canonical position; this method never promotes or opens one. */
    fun completePromotedEntry(mint: String, positionId: String, entryPriceUsd: Double,
                             entryForPosition: (String) -> EntryStrategySnapshot6450.Snapshot?,
                             onExecuted: (LivePendingAttempt7868.Binding) -> String,
                             sealEntry: (EntryStrategySnapshot6450.Snapshot) -> Boolean,
                             nowMs: Long = System.currentTimeMillis()): Boolean {
        if (entryForPosition(positionId) != null) return false
        val binding = forPosition(mint, positionId, nowMs) ?: return false
        val promoted = promotedEntrySnapshot7871(binding.entry7871, positionId, entryPriceUsd) ?: return false
        val variant = onExecuted(binding)
        return sealEntry(if (variant.isNotBlank()) promoted.copy(entryStrategyVariantId = variant) else promoted)
    }

    private fun lookup(positionId: String): Row? {
        rows[positionId]?.let { return it }
        val raw = read(key(positionId)) ?: return null
        // Present but unreadable is not an empty slot. Preserve the original bytes and refuse a replacement attempt.
        val b = checkNotNull(decode(raw)) { "PENDING_ENTRY_BINDING_INVALID_9311" }
        check(b.positionId == positionId && valid(b)) { "PENDING_ENTRY_BINDING_IDENTITY_9311" }
        return Row(b, raw, true).also { row ->
            trim(System.currentTimeMillis())
            if (rows.size < MAX_RESIDENT) rows[positionId] = row
        }
    }

    private fun persist(row: Row): Boolean {
        if (!row.durable) row.durable = try { write(key(row.binding.positionId), row.raw) } catch (_: Throwable) { false }
        return row.durable
    }

    private fun trim(nowMs: Long) {
        val iterator = rows.entries.iterator()
        while (iterator.hasNext()) {
            val r = iterator.next().value
            if (r.durable && (rows.size > MAX_RESIDENT || nowMs - r.binding.atMs > TTL_MS)) iterator.remove()
        }
    }

    private fun valid(b: LivePendingAttempt7868.Binding): Boolean {
        if (b.mint.isBlank() || b.positionId.isBlank() || b.attemptId.isBlank() || b.lane.isBlank() || b.atMs < 0L) return false
        val e = b.entry7871 ?: return true
        return e.mint == b.mint && (e.positionId.isBlank() || e.positionId == b.positionId) &&
            e.mode8090.equals("LIVE", true) && e.candidateVersion8090 == b.candidateVersion7876 &&
            com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.sameLane(e.entryLane, b.lane) &&
            e.entryPolicySnapshotId == "${b.attemptId}:7871" &&
            (e.copyEntry9311 == null || e.copyEntry9311.matches(b.mint, "LIVE", b.candidateVersion7876))
    }

    private fun encode(b: LivePendingAttempt7868.Binding): String = JSONObject()
        .put("positionId", b.positionId).put("mint", b.mint).put("attempt", b.attemptId).put("lane", b.lane)
        .put("at", b.atMs).put("candidateVersion", b.candidateVersion7876)
        .put("entry", b.entry7871?.let(EntryStrategySnapshot6450::encodeSnapshot)).toString()

    private fun decode(raw: String): LivePendingAttempt7868.Binding? = try {
        val j = JSONObject(raw)
        val pid = j.getString("positionId")
        val entry = if (!j.has("entry") || j.isNull("entry")) null else {
            val encoded = j.getJSONObject("entry")
            EntryStrategySnapshot6450.decodeSnapshot(encoded.toString(), "").also {
                check(!encoded.has("copyEntry9311") || encoded.isNull("copyEntry9311") || it.copyEntry9311 != null)
            }
        }
        LivePendingAttempt7868.Binding(j.getString("attempt"), j.getString("lane"), j.getLong("at"),
            entry,
            j.getLong("candidateVersion"), pid, j.getString("mint"))
    } catch (_: Exception) { null }

    private fun key(positionId: String) = "pending_live_attempt_9311:$positionId"
    companion object { private const val TTL_MS = 30L * 60_000L; private const val MAX_RESIDENT = 500 }
}
