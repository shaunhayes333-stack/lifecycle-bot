package com.lifecyclebot.engine.truth

import java.math.BigInteger

/** R13's paper trial. One first decision per full mint and lane; no pooled or repeated-mark seed. */
internal class FormingRunProof9302 {
    data class Entry(val mint: String, val lane: String, val atMs: Long, val observedAtMs: Long = 0L,
                     val netPct: Double? = null, val legacyObservedAtMs: Long = 0L, val legacyNetPct: Double? = null)
    data class Evidence(val side: EdgeTruth9248.Side9248, val pending: Int, val missing: Int,
                        val unresolvedMatured: Int, val latestObservedMs: Long, val nextMaturityMs: Long, val revision: Long,
                        val legacyAwaitingReplay: Int = 0)

    private val entries = LinkedHashMap<String, Entry>()
    private val cached = HashMap<String, Evidence>()
    private var revision = 0L
    private val gradingQueue9308 = java.util.ArrayDeque<String>()
    private val retryAfter9308 = HashMap<String, Long>()
    private var capacityRefusals9308 = 0L

    data class BookDiagnostics9308(val entries: Int, val capacity: Int, val capacityRefusals: Long)
    @Synchronized fun diagnostics9308() = BookDiagnostics9308(entries.size, CAP, capacityRefusals9308)

    @Synchronized fun offer(mint: String, lane: String, atMs: Long, paper: Boolean): Boolean {
        if (!paper || lane !in LANES || atMs <= 0L || !fullMint(mint)) return false
        val key = "$lane|$mint"
        if (entries.containsKey(key)) return false
        if (entries.size >= CAP) { capacityRefusals9308++; return false }
        entries[key] = Entry(mint, lane, atMs)
        gradingQueue9308.addLast(key)
        revision++
        cached.remove(lane)
        return true
    }

    @Synchronized fun due(nowMs: Long): List<Entry> = entries.values.filter {
        it.netPct == null && nowMs >= it.atMs && nowMs - it.atMs >= DUE_MS
    }

    /**
     * A bounded round-robin worker slice. Missing members remain in the cohort, but cannot force a full replay/write
     * every tick or starve later identities. The retry clock is scheduling only and never becomes an outcome clock.
     */
    @Synchronized fun dueForGrading9308(nowMs: Long, limit: Int = GRADE_BATCH_9308): List<Entry> {
        if (limit <= 0) return emptyList()
        val due = ArrayList<Entry>(minOf(limit, GRADE_BATCH_9308))
        val scan = gradingQueue9308.size
        repeat(scan) {
            if (due.size >= minOf(limit, GRADE_BATCH_9308)) return due
            val key = gradingQueue9308.removeFirst()
            val e = entries[key]
            if (e == null || e.netPct != null) { retryAfter9308.remove(key); return@repeat }
            gradingQueue9308.addLast(key)
            if (nowMs < e.atMs || nowMs - e.atMs < DUE_MS || nowMs < (retryAfter9308[key] ?: 0L)) return@repeat
            retryAfter9308[key] = if (nowMs > Long.MAX_VALUE - RETRY_MS_9308) Long.MAX_VALUE else nowMs + RETRY_MS_9308
            due.add(e)
        }
        return due
    }

    @Synchronized fun complete(entry: Entry, netPct: Double?, observedAtMs: Long): Boolean {
        val key = "${entry.lane}|${entry.mint}"
        val current = entries[key] ?: return false
        if (current != entry || current.netPct != null || observedAtMs < current.observedAtMs || observedAtMs < entry.atMs ||
            observedAtMs - entry.atMs < DUE_MS || (netPct != null && !validNet9308(netPct))) return false
        // superseded by V5.0.9308: repeated missing reads do not rewrite the original missing-observation clock,
        // invalidate all three lane caches or enqueue the identical full book for another durable write.
        if (netPct == null && current.observedAtMs > 0L) return false
        entries[key] = entry.copy(observedAtMs = observedAtMs, netPct = netPct)
        if (netPct != null) retryAfter9308.remove(key)
        revision++
        cached.remove(entry.lane)
        return true
    }

    /** A historical decision cannot borrow an outcome the phone had not graded by that clock. */
    @Synchronized fun evidence(lane: String, nowMs: Long): Evidence {
        cached[lane]?.takeIf { nowMs >= it.latestObservedMs && nowMs < it.nextMaturityMs }?.let { return it }
        val side = EdgeTruth9248.Side9248()
        var pending = 0
        var missing = 0
        var latest = 0L
        var unresolved = 0
        var nextMaturity = Long.MAX_VALUE
        var legacyAwaiting = 0
        entries.values.forEach { e ->
            if (e.lane != lane) return@forEach
            latest = maxOf(latest, e.atMs, e.observedAtMs)
            if (e.atMs > nowMs) return@forEach
            val complete = e.observedAtMs in 1L..nowMs && e.netPct != null
            if (!complete) {
                if (e.legacyNetPct != null) legacyAwaiting++
                if (nowMs - e.atMs >= DUE_MS) unresolved++
                else nextMaturity = minOf(nextMaturity, e.atMs + DUE_MS)
            }
            if (e.observedAtMs == 0L || e.observedAtMs > nowMs) pending++
            else if (e.netPct == null) missing++ else side.add(e.netPct)
        }
        return Evidence(side, pending, missing, unresolved, latest, nextMaturity, revision, legacyAwaiting).also { if (nowMs >= latest) cached[lane] = it }
    }

    @Synchronized fun encode(): String = HEADER + "\nbasis=${EdgeTruth9248.PATH_BASIS_9308}\ncount=${entries.size}\n" + entries.values.joinToString("") { encodeEntry(it) }
    @Synchronized fun snapshot(): Pair<Long, String> = revision to encode()
    @Synchronized fun revision(): Long = revision

    /**
     * Validate the entire snapshot before replacing any state. The old snapshot stays on disk and its completed labels
     * are retained as legacy evidence, while their original unique identities await replay on the current path basis.
     * A corrupt snapshot is not an empty successful cohort and must not be overwritten by later enrollment.
     */
    @Synchronized fun restore(text: String): Boolean {
        val lines = text.lineSequence().iterator()
        if (!lines.hasNext()) return false
        val header = lines.next()
        val legacy = header == LEGACY_HEADER_9302
        if (!legacy && header != HEADER) return false
        if (!legacy && (!lines.hasNext() || lines.next() != "basis=${EdgeTruth9248.PATH_BASIS_9308}")) return false
        if (!lines.hasNext()) return false
        val countLine = lines.next()
        if (!countLine.startsWith("count=")) return false
        val count = countLine.removePrefix("count=").toIntOrNull()?.takeIf { it in 0..CAP } ?: return false
        val restored = LinkedHashMap<String, Entry>()
        repeat(count) {
            if (!lines.hasNext()) return false
            val v = lines.next().split(',')
            if (v.size != if (legacy) 5 else 7) return false
            val at = v[2].toLongOrNull() ?: return false
            val observed = v[3].toLongOrNull() ?: return false
            val net = if (v[4] == "-") null else v[4].toDoubleOrNull()?.takeIf { validNet9308(it) } ?: return false
            if (v[0] !in LANES || !fullMint(v[1]) || at <= 0L || observed < 0L ||
                (observed == 0L && net != null) || (observed > 0L && (observed < at || observed - at < DUE_MS))) return false
            val legacyAt = if (legacy) { if (net != null) observed else 0L } else v[5].toLongOrNull() ?: return false
            val legacyNet = if (legacy) net else if (v[6] == "-") null else v[6].toDoubleOrNull()?.takeIf { validNet9308(it) } ?: return false
            if (legacyAt < 0L || (legacyNet == null) != (legacyAt == 0L) ||
                (legacyAt > 0L && (legacyAt < at || legacyAt - at < DUE_MS))) return false
            val entry = if (legacy && net != null) Entry(v[1], v[0], at, legacyObservedAtMs = legacyAt, legacyNetPct = net)
                else Entry(v[1], v[0], at, observed, net, legacyAt, legacyNet)
            if (restored.put("${v[0]}|${v[1]}", entry) != null) return false
        }
        while (lines.hasNext()) if (lines.next().isNotBlank()) return false
        entries.clear(); entries.putAll(restored); cached.clear()
        revision = if (legacy) 1L else 0L
        gradingQueue9308.clear(); retryAfter9308.clear(); capacityRefusals9308 = 0L
        entries.forEach { (key, entry) -> if (entry.netPct == null) gradingQueue9308.addLast(key) }
        return true
    }

    @Synchronized fun clear() {
        entries.clear(); cached.clear(); revision = 0L
        gradingQueue9308.clear(); retryAfter9308.clear(); capacityRefusals9308 = 0L
    }

    companion object {
        const val DOOR = "FORMING_RUN_PASS_9257"
        val LANES = setOf("PROJECT_SNIPER", "MOONSHOT", "CORE")
        const val DUE_MS = 33 * 60_000L
        const val PATH_MS = 32 * 60_000L
        const val HEADER = "FORMING_RUN_PROOF_9308_V1"
        const val LEGACY_HEADER_9302 = "FORMING_RUN_PROOF_9302_V1"
        const val GRADE_BATCH_9308 = 256
        private const val RETRY_MS_9308 = 60_000L
        private const val CAP = 20_000
        // Representability only: protect both sum-of-squares and square-of-sum for the entire bounded book.
        private val MAX_FINITE_NET_9308 = kotlin.math.sqrt(Double.MAX_VALUE) / CAP / 2.0
        private fun validNet9308(net: Double): Boolean = net.isFinite() && kotlin.math.abs(net) <= MAX_FINITE_NET_9308
        private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        private val validMints = object : LinkedHashMap<String, Boolean>(128, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 4096
        }

        fun encodeEntry(e: Entry): String = "${e.lane},${e.mint},${e.atMs},${e.observedAtMs},${e.netPct ?: "-"},${e.legacyObservedAtMs},${e.legacyNetPct ?: "-"}\n"

        fun fullMint(mint: String): Boolean {
            if (mint.length !in 32..44 || mint.any { it !in ALPHABET }) return false
            synchronized(validMints) { if (validMints[mint] == true) return true }
            var value = BigInteger.ZERO
            for (c in mint) value = value.multiply(BigInteger.valueOf(58)).add(BigInteger.valueOf(ALPHABET.indexOf(c).toLong()))
            val bytes = (value.bitLength() + 7) / 8 + mint.takeWhile { it == '1' }.length
            if (bytes != 32) return false
            synchronized(validMints) { validMints[mint] = true }
            return true
        }
    }
}
