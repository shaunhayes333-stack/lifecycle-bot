package com.lifecyclebot.engine.cortex

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8395 (R9) — the EXACT entry prediction sealed with the immutable execution intent.
 *
 * Cortex7885.entryReads keeps only the latest read per mint|MODE|LANE. Assessment A approves; the token is
 * reassessed (B) before the fill lands; the fill used to bind B. The FDG intent now seals the candidate version's
 * read at publication (first seal wins). The fill binds through the version: SEALED -> exactly that read; PENDING
 * (sealed, the read was still being captured) -> only a read decided no later than the seal can fill it;
 * UNSEALED -> unresolved, never the latest read.
 */
class CortexEntrySeal8395<A>(private val cap: Int = 4_000) {
    enum class State { SEALED, PENDING, UNSEALED }
    data class Resolution<A>(val state: State, val read: A?)
    class Entry<A>(@Volatile var read: A?, val sealedAtMs: Long)

    private val seals = ConcurrentHashMap<String, Entry<A>>()

    fun key(readKey: String, version: Long): String = "$readKey|v$version"

    /** First seal for (read key, version) wins; a later reassessment cannot replace it. */
    fun seal(readKey: String, version: Long, read: A?, sealedAtMs: Long): Boolean {
        if (version <= 0L || readKey.isBlank()) return false
        val id = key(readKey, version)
        if (seals.containsKey(id)) return false
        if (seals.size >= cap) evictOldest()
        return seals.putIfAbsent(id, Entry(read, sealedAtMs)) == null
    }

    /**
     * V5.0.8654: fill ONLY the approving candidate's seal. The former fillLate
     * walked every pending version for a mint/lane, and one async assessment
     * was silently credited to unrelated approved trades. The callback must
     * carry candidateVersion from the FDG winner; timestamps alone cannot
     * establish which of several overlapping intents owned the prediction.
     */
    fun fillExact(readKey: String, version: Long, read: A, completedAtMs: Long, slackMs: Long): Boolean {
        if (version <= 0L || completedAtMs <= 0L || slackMs < 0L) return false
        val e = seals[key(readKey, version)] ?: return false
        if (completedAtMs > e.sealedAtMs + slackMs) return false
        synchronized(e) {
            if (e.read != null) return false
            e.read = read
            return true
        }
    }

    fun resolve(readKey: String, version: Long): Resolution<A> {
        val e = seals[key(readKey, version)] ?: return Resolution(State.UNSEALED, null)
        val r = e.read
        return if (r != null) Resolution(State.SEALED, r) else Resolution(State.PENDING, null)
    }

    fun release(readKey: String, version: Long) { seals.remove(key(readKey, version)) }

    fun size(): Int = seals.size

    fun snapshot(): List<Triple<String, Entry<A>, Long>> =
        // A queued native encoder must not observe a pending seal filling after capture.
        // The read reference has already been detached at registration/publication.
        seals.entries.map { Triple(it.key.substringBeforeLast("|v"), Entry(it.value.read, it.value.sealedAtMs),
            it.key.substringAfterLast("|v").toLongOrNull() ?: 0L) }

    fun restore(readKey: String, version: Long, read: A?, sealedAtMs: Long) { seal(readKey, version, read, sealedAtMs) }

    fun prune(nowMs: Long, maxAgeMs: Long) { seals.entries.removeIf { nowMs - it.value.sealedAtMs > maxAgeMs } }

    private fun evictOldest() {
        seals.entries.sortedBy { it.value.sealedAtMs }.take(cap / 10).forEach { seals.remove(it.key, it.value) }
    }
}


/**
 * The exact FDG candidate's producer may complete either side of publication. Previously
 * publication removed a staged read, then separately made PENDING: a producer arriving
 * between those operations saw UNSEALED and left its completed read stranded forever.
 * Keep staging/consumption and seal publication under one tiny monitor, no voter work
 * or persistence inside. This book never reads a different candidate's prediction.
 */
internal class CortexCandidateReadHandoff9865<A>(
    private val seals: CortexEntrySeal8395<A>,
    private val completedAt: (A) -> Long,
    private val maxAgeMs: Long = 30_000L,
    private val slackMs: Long = 5_000L,
    private val cap: Int = 512,
) {
    enum class Arrival { STAGED, FILLED, TOO_LATE, ALREADY_RESOLVED }
    data class Published(val inserted: Boolean, val hasRead: Boolean)
    private val staged = LinkedHashMap<String, A>()

    @Synchronized fun record(key: String, version: Long, read: A, nowMs: Long): Arrival {
        val at = completedAt(read)
        if (key.isBlank() || version <= 0L || at <= 0L || nowMs - at > maxAgeMs) return Arrival.TOO_LATE
        val id = seals.key(key, version)
        return when (seals.resolve(key, version).state) {
            CortexEntrySeal8395.State.SEALED -> { staged.remove(id); Arrival.ALREADY_RESOLVED }
            CortexEntrySeal8395.State.PENDING -> {
                staged.remove(id)
                if (seals.fillExact(key, version, read, at, slackMs)) Arrival.FILLED else Arrival.TOO_LATE
            }
            CortexEntrySeal8395.State.UNSEALED -> {
                if (staged.size >= cap && !staged.containsKey(id)) {
                    staged.entries.removeIf { nowMs - completedAt(it.value) > maxAgeMs }
                    if (staged.size >= cap) staged.remove(staged.keys.first())
                }
                // The first completed exact read wins, never the last resubmitted capture.
                if (!staged.containsKey(id)) staged[id] = read
                Arrival.STAGED
            }
        }
    }

    /** [currentAtApproval] is an explicitly witnessed same-mode, same-mint/lane fresh
     * read frozen for this new approval. It is not a post-fill or generic fallback. */
    @Synchronized fun publish(key: String, version: Long, nowMs: Long, currentAtApproval: A? = null): Published {
        if (key.isBlank() || version <= 0L) return Published(false, false)
        fun timely(a: A): Boolean = nowMs - completedAt(a) in 0L..maxAgeMs
        val read = staged.remove(seals.key(key, version))?.takeIf(::timely)
            ?: currentAtApproval?.takeIf(::timely)
        return Published(seals.seal(key, version, read, nowMs), read != null)
    }

    @Synchronized fun stagedCountForTest9865() = staged.size
}
