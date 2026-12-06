package com.lifecyclebot.engine

/** One immutable pure read for one decision instant and complete source revision. No time-to-live:
 * another decision clock or accepted source mutation always builds a new read. The bounded cache
 * cannot retain the discovery universe. Do not use it for a feature bundle with unkeyed providers. */
internal class DecisionSnapshot9302<T : Any>(private val capacity: Int = 512) {
    private data class Held<T>(val atMs: Long, val revision: Long, val value: T)
    private val held = LinkedHashMap<String, Held<T>>(16, .75f, true)
    private val locks = Array(64) { Any() }
    private val hits = java.util.concurrent.atomic.AtomicLong()
    private val builds = java.util.concurrent.atomic.AtomicLong()

    init { require(capacity > 0) }

    fun read(id: String, atMs: Long, revision: () -> Long, build: () -> T): T =
        synchronized(locks[id.hashCode() and (locks.size - 1)]) snapshot@ {
            val before = try { revision() } catch (_: Exception) { builds.incrementAndGet(); return@snapshot build() }
            synchronized(held) {
                held[id]?.let { if (it.atMs == atMs && it.revision == before) { hits.incrementAndGet(); return@snapshot it.value } }
            }
            builds.incrementAndGet()
            val value = build()
            // A read spanning a concurrent source update must not become the memo for the new revision.
            val unchanged = try { revision() == before } catch (_: Exception) { false }
            if (unchanged) synchronized(held) {
                held[id] = Held(atMs, before, value)
                while (held.size > capacity) {
                    val oldest = held.entries.iterator(); oldest.next(); oldest.remove()
                }
            }
            value
        }

    fun size(): Int = synchronized(held) { held.size }
    fun stats(): String = "hits=${hits.get()} builds=${builds.get()} kept=${size()}"
}
