package com.lifecyclebot.engine.truth

/** Every key in an upload can share the same millisecond. SQLite orders ties by the primary key. */
internal data class HiveCursor(val ms: Long, val key: String) {
    fun encode() = "$ms|$key"

    companion object {
        const val WINDOW = "WHERE (updated_ms, k) > (?, ?) ORDER BY updated_ms, k"

        // A legacy timestamp alone may be in the middle of a page. Re-read its boundary.
        fun restore(raw: String?): HiveCursor {
            val ms = raw?.substringBefore('|')?.toLongOrNull()?.takeIf { it > 0L } ?: return HiveCursor(0L, "")
            return HiveCursor(ms, raw.substringAfter('|', ""))
        }

        fun after(row: Map<String, Any?>, column: String = "k"): HiveCursor {
            val ms = row["updated_ms"]?.toString()?.toLongOrNull()
            val key = row[column] as? String
            require(ms != null && ms > 0 && !key.isNullOrBlank())
            return HiveCursor(ms, key)
        }
    }
}
