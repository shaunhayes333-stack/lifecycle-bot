package com.lifecyclebot.v4.meta

/** Both initializers can win the race. A client identity may schedule one restore. */
internal class HiveBinding<T : Any> {
    private var ready = false
    private var client: T? = null
    private var bound: T? = null
    @Synchronized fun ready(): T? { ready = true; return claim() }
    @Synchronized fun connected(next: T): T? { client = next; return claim() }
    @Synchronized fun active(): T? = bound
    @Synchronized fun detach() { client = null; bound = null; ready = false }
    private fun claim(): T? {
        val current = client ?: return null
        if (!ready || bound === current) return null
        bound = current
        return current
    }
}
