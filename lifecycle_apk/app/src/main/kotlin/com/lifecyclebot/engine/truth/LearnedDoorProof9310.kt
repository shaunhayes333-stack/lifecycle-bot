package com.lifecyclebot.engine.truth

import org.json.JSONArray
import org.json.JSONObject

/** Bounded working windows of identifiable path trials. These are never realized trade receipts. */
internal class LearnedDoorProof9310 {
    data class Key(val mode: String, val lane: String, val setup: String, val door: String)
    data class Context(val mode: String, val lane: String, val setup: String)
    data class Epoch(val context: Context, val at: Long)
    private class ContextState(val at: Long, var windows: Int = 0)
    private fun Key.context() = Context(mode, lane, setup)
    data class Trial(val key: Key, val mint: String, val at: Long, val due: Long,
        val net: Double? = null, val observed: Long = 0L, val nextTry: Long = due)
    data class Summary(val n: Int, val mean: Double, val se: Double, val missingMatured: Boolean,
        val observed: Long, val retained: Int)
    data class Frozen(val revision: Long, val capacityRejected: Long, val trials: List<Trial>, val epochs: List<Epoch>)

    private class Window {
        val rows = LinkedHashMap<String, Trial>()
        var n = 0; var sum = 0.0; var sq = 0.0
        var unresolvedDue = Long.MAX_VALUE; var observed = 0L
        fun rebuild() {
            n = 0; sum = 0.0; sq = 0.0; unresolvedDue = Long.MAX_VALUE; observed = 0L
            for (row in rows.values) {
                observed = maxOf(observed, row.observed)
                if (row.net == null) unresolvedDue = minOf(unresolvedDue, row.due)
                else { n++; sum += row.net; sq += row.net * row.net }
            }
        }
        fun summary(at: Long): Summary {
            val mean = if (n > 0) sum / n else Double.NaN
            val variance = if (n > 1) ((sq - sum * sum / n) / (n - 1)).coerceAtLeast(0.0) else Double.NaN
            return Summary(n, mean, kotlin.math.sqrt(variance / n), unresolvedDue <= at, observed, rows.size)
        }
    }
    // A full cohort retains every unfinished/missing member. Extra enrollment is explicitly declined;
    // fast intake cannot evict a long-hold trial before its deadline, or erase unknown outcomes to prove a door.
    // Only a wholly completed window may roll its oldest member or leave the global working set.
    // The permanent CoinGrades history is independent and is never deleted by these working-window bounds.
    private val windows = LinkedHashMap<Key, Window>()
    private val contexts = LinkedHashMap<Context, ContextState>()
    private val order = LinkedHashMap<Pair<Key, String>, Unit>()
    private var revision = 0L
    private var authorityRevision = 0L
    private var mutationEpoch = 0L
    private var capacityRejected = 0L
    private var cursor = 0
    @Synchronized fun revision() = revision
    @Synchronized fun authorityRevision() = authorityRevision
    @Synchronized fun capacityRejected() = capacityRejected
    @Synchronized fun size() = order.size
    @Synchronized fun cohorts() = windows.size
    @Synchronized fun clearForTest() {
        windows.clear(); contexts.clear(); order.clear(); revision = 0L; authorityRevision = 0L
        capacityRejected = 0L; mutationEpoch++; cursor = 0
    }

    private fun changed(authority: Boolean = false) {
        revision++; mutationEpoch++
        if (authority) authorityRevision = revision
    }
    private fun full(): Boolean { capacityRejected++; changed(); return false }
    private fun retireCompleted(key: Key): Boolean {
        val w = windows[key] ?: return true
        if (w.n != w.rows.size) return false
        windows.remove(key)
        contexts[key.context()]?.let { state -> if (--state.windows == 0) contexts.remove(key.context()) }
        for (mint in w.rows.keys) order.remove(key to mint)
        changed(authority = true)
        return true
    }

    @Synchronized fun offer(t: Trial): Boolean {
        if (!valid(t) || t.net != null || t.observed != 0L) return false
        var window = windows[t.key]
        if (window?.rows?.containsKey(t.mint) == true) return false
        val context = t.key.context()
        // A fixed epoch makes every context finite even if its admitted side keeps producing successful trials.
        val started = contexts[context]?.at
        if (started != null && (t.at < started || t.at - started >= ENTRY_WINDOW)) return full()
        if (window != null && window.rows.size >= MAX_MINTS) {
            if (window.n != window.rows.size) return full()
            val oldest = window.rows.keys.first()
            window.rows.remove(oldest); order.remove(t.key to oldest); window.rebuild()
            changed(authority = true)
        }
        if (window == null && windows.size >= MAX_COHORTS && !retireCompleted(windows.keys.first())) return full()
        if (order.size >= MAX_TRIALS && !retireCompleted(order.keys.first().first)) return full()
        // Global retirement can remove this same (fully completed) context.
        window = windows[t.key]
        if (window == null) {
            window = Window(); windows[t.key] = window
            contexts.getOrPut(context) { ContextState(t.at) }.windows++
        }
        window.rows[t.mint] = t
        order[t.key to t.mint] = Unit
        window.unresolvedDue = minOf(window.unresolvedDue, t.due)
        changed()
        return true
    }

    /** Only the existing grader calls this scan. Live decisions read cached scalar summaries. */
    @Synchronized fun due(at: Long, limit: Int = 128): List<Trial> {
        if (windows.isEmpty() || limit <= 0) return emptyList()
        val all = windows.values.flatMap { it.rows.values }
        val out = ArrayList<Trial>(minOf(limit, all.size))
        var visited = 0
        while (visited < all.size && out.size < limit) {
            if (cursor >= all.size) cursor = 0
            val trial = all[cursor++]; visited++
            if (trial.net == null && trial.due <= at && trial.nextTry <= at) out.add(trial)
        }
        return out
    }

    @Synchronized fun complete(t: Trial, net: Double?, observed: Long): Boolean {
        val window = windows[t.key] ?: return false
        val old = window.rows[t.mint] ?: return false
        if (old.at != t.at || old.due != t.due || old.net != null || observed < old.due ||
            (net != null && !validNet(net))) return false
        val retry = if (observed - old.due >= RETRY_FOR) Long.MAX_VALUE else observed + RETRY_EVERY
        if (net == null && old.observed > 0L && old.nextTry == Long.MAX_VALUE) return false
        window.rows[t.mint] = old.copy(net = net, observed = observed, nextTry = retry)
        window.rebuild(); changed(authority = true)
        return true
    }

    @Synchronized fun summary(key: Key, at: Long): Summary? = windows[key]?.summary(at)

    @Synchronized fun protects(key: Key, at: Long, durableRevision: Long = Long.MAX_VALUE): Boolean =
        authorityRevision <= durableRevision && protects(
            windows[key]?.summary(at), windows[key.copy(door = ADMITTED)]?.summary(at), at)

    @Synchronized fun allowsNativeFloor(key: Key, at: Long, durableRevision: Long = Long.MAX_VALUE): Boolean {
        if (authorityRevision > durableRevision) return false
        val refused = windows[key]?.summary(at) ?: return false
        if (!sound(refused, at) || refused.mean - 2.0 * refused.se <= 0.0) return false
        val admitted = windows[key.copy(door = ADMITTED)]?.summary(at)
        if (admitted != null && (admitted.missingMatured || admitted.observed > at)) return false
        return admitted == null || admitted.n < MIN_N ||
            (sound(admitted, at) && refused.mean >= admitted.mean)
    }

    /** Existing background pass only: age out one whole context after every retry horizon, regardless of result.
     * Clearing all doors together preserves the admitted comparison; a missing old member cannot freeze intake forever.
     * The caller archives these identities (including unknowns) before checkpointing the new working window. */
    @Synchronized fun retireExpired(at: Long): List<Trial> {
        val latestDue = LinkedHashMap<Context, Long>()
        for ((key, window) in windows) for (row in window.rows.values)
            latestDue[key.context()] = maxOf(latestDue[key.context()] ?: 0L, row.due)
        val context = latestDue.entries.firstOrNull { (_, due) -> at >= due && at - due >= RETRY_FOR }?.key
            ?: return emptyList()
        val retired = ArrayList<Trial>()
        val iterator = windows.entries.iterator()
        while (iterator.hasNext()) {
            val (key, window) = iterator.next()
            if (key.context() != context) continue
            retired.addAll(window.rows.values)
            for (mint in window.rows.keys) order.remove(key to mint)
            iterator.remove()
        }
        contexts.remove(context)
        changed(authority = true)
        return retired
    }

    /** Freeze immutable references briefly. JSON creation/stringifying never holds the live-read monitor. */
    fun snapshot(encode: (Frozen) -> String = ::encodeSnapshot): Pair<Long, String> {
        val frozen = synchronized(this) { Frozen(revision, capacityRejected, windows.values.flatMap { it.rows.values },
            contexts.map { (key, state) -> Epoch(key, state.at) }) }
        return frozen.revision to encode(frozen)
    }

    /** Parse/validate away from live reads, then publish only if no writer changed the captured book. */
    fun restore(text: String, afterDecode: (() -> Unit)? = null): Boolean {
        val expectedEpoch = synchronized(this) { mutationEpoch }
        return try {
            val root = JSONObject(text)
            val rev = root.getLong("revision")
            val declined = root.optLong("capacityRejected", 0L)
            require(root.getString("basis") == BASIS && rev >= 0L && declined >= 0L)
            val input = root.getJSONArray("rows")
            require(input.length() <= MAX_TRIALS)
            val restored = LinkedHashMap<Key, Window>()
            val restoredContexts = LinkedHashMap<Context, ContextState>()
            val epochs = root.getJSONArray("epochs")
            require(epochs.length() <= MAX_COHORTS)
            for (i in 0 until epochs.length()) {
                val row = epochs.getJSONArray(i)
                require(row.length() == 4)
                val key = Key(row.getString(0), row.getString(1), row.getString(2), ADMITTED)
                val at = row.getLong(3)
                require(validKey(key) && at > 0L && key.context() !in restoredContexts)
                restoredContexts[key.context()] = ContextState(at)
            }
            val restoredOrder = LinkedHashMap<Pair<Key, String>, Unit>()
            for (i in 0 until input.length()) {
                val row = input.getJSONArray(i)
                require(row.length() == 10)
                val key = Key(row.getString(0), row.getString(1), row.getString(2), row.getString(3))
                val t = Trial(key, row.getString(4), row.getLong(5), row.getLong(6),
                    if (row.isNull(7)) null else row.getDouble(7), row.getLong(8), row.getLong(9))
                require(valid(t))
                val epoch = restoredContexts[key.context()] ?: error("Missing context epoch")
                require(t.at >= epoch.at && t.at - epoch.at < ENTRY_WINDOW)
                val w = restored.getOrPut(key) { epoch.windows++; Window() }
                require(restored.size <= MAX_COHORTS && w.rows.size < MAX_MINTS && !w.rows.containsKey(t.mint))
                w.rows[t.mint] = t
            }
            require(rev >= input.length().toLong() && restoredContexts.values.all { it.windows > 0 })
            restored.values.forEach { it.rebuild() }
            restored.values.flatMap { it.rows.values }.sortedBy { it.at }.forEach { restoredOrder[it.key to it.mint] = Unit }
            afterDecode?.invoke()
            synchronized(this) {
                if (mutationEpoch != expectedEpoch) false else {
                    windows.clear(); windows.putAll(restored)
                    contexts.clear(); contexts.putAll(restoredContexts)
                    order.clear(); order.putAll(restoredOrder)
                    revision = rev; authorityRevision = rev; capacityRejected = declined; mutationEpoch++; cursor = 0
                    true
                }
            }
        } catch (_: Exception) { false }
    }

    companion object {
        const val BASIS = "LANE_SETUP_DISTINCT_MINT_PATH_9310_V1"
        const val ADMITTED = "ADMITTED"
        const val MAX_COHORTS = 512
        const val MAX_MINTS = 128
        const val MAX_TRIALS = 8192
        const val MIN_N = 50
        private const val RETRY_EVERY = 5 * 60_000L
        internal const val RETRY_FOR = 24 * 3_600_000L
        internal const val ENTRY_WINDOW = 24 * 3_600_000L
        fun mode(requested: String?, actual: String): String = when {
            requested == "SHADOW" || actual == "SHADOW" -> "SHADOW"
            requested == "LIVE" && actual == "PAPER" -> "SHADOW" // PAPER's hypothetical strict-live verdict
            else -> requested ?: actual
        }
        fun key(mode: String, lane: String, setup: String?, door: String): Key? {
            val primary = setup.orEmpty().substringBefore(';').substringBefore('#').trim()
            val k = Key(mode, lane.trim().uppercase(), primary, door)
            return k.takeIf { validKey(it) }
        }
        fun encodeSnapshot(frozen: Frozen): String {
            val rows = JSONArray()
            for (t in frozen.trials) rows.put(JSONArray().put(t.key.mode).put(t.key.lane).put(t.key.setup).put(t.key.door)
                .put(t.mint).put(t.at).put(t.due).put(t.net ?: JSONObject.NULL).put(t.observed).put(t.nextTry))
            val epochs = JSONArray()
            for (epoch in frozen.epochs) epochs.put(JSONArray().put(epoch.context.mode).put(epoch.context.lane)
                .put(epoch.context.setup).put(epoch.at))
            return JSONObject().put("basis", BASIS).put("revision", frozen.revision)
                .put("capacityRejected", frozen.capacityRejected).put("rows", rows).put("epochs", epochs).toString()
        }
        private fun validKey(k: Key) = (k.mode == "LIVE" || k.mode == "PAPER" || k.mode == "SHADOW") &&
            k.lane.isNotBlank() && k.lane.length <= 48 && k.setup.isNotBlank() &&
            !k.setup.equals("UNKNOWN", true) && !k.setup.equals("NONE", true) && k.setup.length <= 160 && k.door.isNotBlank() && k.door.length <= 128
        private fun validNet(net: Double) = net.isFinite() && net >= -103.0 && net <= MAX_REPRESENTABLE_NET
        private val MAX_REPRESENTABLE_NET = kotlin.math.sqrt(Double.MAX_VALUE) / MAX_TRIALS / 2.0
        private fun valid(t: Trial) = validKey(t.key) && FormingRunProof9302.fullMint(t.mint) &&
            t.at > 0L && t.due > t.at && t.nextTry >= t.due &&
            (t.observed == 0L || t.observed >= t.due) &&
            (t.net == null || (t.observed >= t.due && validNet(t.net)))
        private fun sound(s: Summary, at: Long) = s.n >= MIN_N && !s.missingMatured && s.observed <= at &&
            s.mean.isFinite() && s.se.isFinite()
        fun protects(refused: Summary?, admitted: Summary?, at: Long): Boolean {
            if (refused == null || admitted == null || !sound(refused, at) || !sound(admitted, at)) return false
            val gap = 2.0 * kotlin.math.sqrt(refused.se * refused.se + admitted.se * admitted.se)
            return refused.mean + 2.0 * refused.se < 0.0 && admitted.mean - refused.mean > gap
        }
    }
}
