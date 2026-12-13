package com.lifecyclebot.engine

/**
 * One immutable decode of the exact stored text. Every read still reads the preference.
 * A concurrent decode can replace the cache, never the answer to a different read.
 * Values must be immutable. Parse failures propagate to the existing diagnostic.
 */
internal class PositionSnapshot9496<T>(private val decode: (String) -> Map<String, T>) {
    private class Snapshot<T>(val text: String, val positions: Map<String, T>)
    @Volatile private var last: Snapshot<T>? = null

    fun read(text: String?): Map<String, T> {
        if (text == null) {
            last = null
            return emptyMap()
        }
        last?.let { if (it.text == text) return it.positions }
        val result = java.util.Collections.unmodifiableMap(LinkedHashMap(decode(text)))
        last = if (text.length <= 1_048_576) Snapshot(text, result) else null
        return result
    }
}
