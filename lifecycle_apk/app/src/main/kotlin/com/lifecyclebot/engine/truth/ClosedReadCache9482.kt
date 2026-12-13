package com.lifecyclebot.engine.truth

/** Only for already durable, historical rows. Never call out to storage under this lock. */
internal class ClosedReadCache9482<T : Any>(capacity: Int) {
    init { require(capacity > 0) }
    private val rows = object : LinkedHashMap<String, T>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>): Boolean = size > capacity
    }

    @Synchronized fun get(id: String): T? = rows[id]
    @Synchronized fun put(id: String, value: T) { rows[id] = value }
    @Synchronized fun remove(id: String) { rows.remove(id) }
    @Synchronized fun clear() = rows.clear()
    @Synchronized fun size(): Int = rows.size
}
