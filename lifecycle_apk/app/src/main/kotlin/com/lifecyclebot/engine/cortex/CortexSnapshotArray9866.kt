package com.lifecyclebot.engine.cortex

/**
 * A complete JSON array streamed to the current checkpoint destination one
 * already validated object at a time. Drain can flush a native destination,
 * but the ordinary single-episode StringBuilder can remain in memory.
 */
internal object CortexSnapshotArray9866 {
    inline fun <T> append(out: StringBuilder, rows: Iterable<T>, drain: () -> Unit, encode: (T) -> String) {
        out.append('[')
        var first = true
        for (row in rows) {
            if (!first) out.append(',') else first = false
            out.append(encode(row))
            drain()
        }
        out.append(']')
        drain()
    }
}
