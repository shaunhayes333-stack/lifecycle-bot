package com.lifecyclebot.engine.truth

import java.math.BigInteger

/** R13's paper trial. One first decision per full mint and lane; no pooled or repeated-mark seed. */
internal class FormingRunProof9302 {
    data class Entry(val mint: String, val lane: String, val atMs: Long, val observedAtMs: Long = 0L,
                     val netPct: Double? = null)
    data class Evidence(val side: EdgeTruth9248.Side9248, val pending: Int, val missing: Int,
                        val unresolvedMatured: Int, val latestObservedMs: Long, val nextMaturityMs: Long, val revision: Long)

    private val entries = LinkedHashMap<String, Entry>()
    private val cached = HashMap<String, Evidence>()
    private var revision = 0L

    @Synchronized fun offer(mint: String, lane: String, atMs: Long, paper: Boolean): Boolean {
        if (!paper || lane !in LANES || atMs <= 0L || !fullMint(mint) || entries.size >= CAP) return false
        val key = "$lane|$mint"
        if (entries.containsKey(key)) return false
        entries[key] = Entry(mint, lane, atMs)
        revision++
        cached.remove(lane)
        return true
    }

    @Synchronized fun due(nowMs: Long): List<Entry> = entries.values.filter {
        it.netPct == null && nowMs >= it.atMs && nowMs - it.atMs >= DUE_MS
    }

    @Synchronized fun complete(entry: Entry, netPct: Double?, observedAtMs: Long): Boolean {
        val key = "${entry.lane}|${entry.mint}"
        val current = entries[key] ?: return false
        if (current != entry || current.netPct != null || observedAtMs < current.observedAtMs || observedAtMs < entry.atMs ||
            observedAtMs - entry.atMs < DUE_MS || (netPct != null && !netPct.isFinite())) return false
        entries[key] = entry.copy(observedAtMs = observedAtMs, netPct = netPct)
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
        entries.values.forEach { e ->
            if (e.lane != lane) return@forEach
            latest = maxOf(latest, e.atMs, e.observedAtMs)
            if (e.atMs > nowMs) return@forEach
            val complete = e.observedAtMs in 1L..nowMs && e.netPct != null
            if (!complete) {
                if (nowMs - e.atMs >= DUE_MS) unresolved++
                else nextMaturity = minOf(nextMaturity, e.atMs + DUE_MS)
            }
            if (e.observedAtMs == 0L || e.observedAtMs > nowMs) pending++
            else if (e.netPct == null) missing++ else side.add(e.netPct)
        }
        return Evidence(side, pending, missing, unresolved, latest, nextMaturity, revision).also { if (nowMs >= latest) cached[lane] = it }
    }

    @Synchronized fun encode(): String = HEADER + "\ncount=${entries.size}\n" + entries.values.joinToString("") { encodeEntry(it) }
    @Synchronized fun snapshot(): Pair<Long, String> = revision to encode()
    @Synchronized fun revision(): Long = revision

    /** A distinct format prevents old cross-lane, ten-minute totals from acquiring R13 authority. */
    @Synchronized fun restore(text: String) {
        entries.clear(); cached.clear(); revision = 0L
        val lines = text.lineSequence().iterator()
        if (!lines.hasNext() || lines.next() != HEADER) return
        if (!lines.hasNext()) return
        val countLine = lines.next()
        if (!countLine.startsWith("count=")) return
        val count = countLine.removePrefix("count=").toIntOrNull()?.takeIf { it in 0..CAP } ?: return
        val restored = LinkedHashMap<String, Entry>()
        repeat(count) {
            if (!lines.hasNext()) return
            val v = lines.next().split(',')
            if (v.size != 5) return
            val at = v[2].toLongOrNull() ?: return
            val observed = v[3].toLongOrNull() ?: return
            val net = if (v[4] == "-") null else v[4].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return
            if (v[0] !in LANES || !fullMint(v[1]) || at <= 0L || observed < 0L ||
                (observed == 0L && net != null) || (observed > 0L && (observed < at || observed - at < DUE_MS))) return
            if (restored.put("${v[0]}|${v[1]}", Entry(v[1], v[0], at, observed, net)) != null) return
        }
        while (lines.hasNext()) if (lines.next().isNotBlank()) return
        entries.putAll(restored)
    }

    @Synchronized fun clear() { entries.clear(); cached.clear(); revision = 0L }

    companion object {
        const val DOOR = "FORMING_RUN_PASS_9257"
        val LANES = setOf("PROJECT_SNIPER", "MOONSHOT", "CORE")
        const val DUE_MS = 33 * 60_000L
        const val PATH_MS = 32 * 60_000L
        const val HEADER = "FORMING_RUN_PROOF_9302_V1"
        private const val CAP = 20_000
        private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        private val validMints = object : LinkedHashMap<String, Boolean>(128, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > 4096
        }

        fun encodeEntry(e: Entry): String = "${e.lane},${e.mint},${e.atMs},${e.observedAtMs},${e.netPct ?: "-"}\n"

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
