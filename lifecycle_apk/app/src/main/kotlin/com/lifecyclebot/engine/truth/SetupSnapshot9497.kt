package com.lifecyclebot.engine.truth

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

/**
 * Capture under LiveTruth's existing monitor. Admissions mutate pending, never the close
 * books. Cache only their immutable JSON and invalidate on every close or restore.
 * A writer takes the latest complete image AFTER SQLite grants its write transaction.
 */
internal class SetupSnapshot9497 {
    private var books: String? = null
    val latest = AtomicReference<String?>()
    var rebuilds = 0L
        private set
    var captures = 0L
        private set

    fun invalidate() { books = null }

    private var published = 0L

    // Detach under the book monitor. Encode the changing map and assemble the large payload
    // on the caller outside that monitor. Publication order follows capture, even after a drain.
    fun freeze(history: Map<String, Iterable<DoubleArray>>, pending: Map<String, String>): () -> Unit {
        val encoded = books ?: run {
            val all = JSONObject()
            for ((key, rows) in history) {
                val entries = JSONArray()
                for (r in rows) {
                    require(r[0].isFinite() && r[1].isFinite())
                    entries.put(JSONArray().put(r[0]).put(r[1]))
                }
                all.put(key, entries)
            }
            checkNotNull(all.toString()).also {
                rebuilds++
                if (it.length <= 262144) books = it
            }
        }
        val waiting = JSONObject()
        for ((k, v) in pending) waiting.put(k, v)
        val revision = ++captures
        return {
            val values = checkNotNull(waiting.toString())
            val image = buildString(encoded.length + values.length + 24) {
                append("{\"books\":").append(encoded).append(",\"pending\":").append(values).append('}')
            }
            synchronized(this) {
                if (revision > published) {
                    latest.set(image)
                    published = revision
                }
            }
        }
    }
}
