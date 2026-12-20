package com.lifecyclebot.engine.cortex

/** One lazy observation per synchronous readAll call. Never shares across jobs or token revisions. */
internal class AssessmentRead<T>(private val fetch: (String, Long) -> T?) {
    private class Scope<T>(val mint: String, val time: Long) {
        var observed = false
        var value: T? = null
    }
    private val local = ThreadLocal<Scope<T>>()

    fun <R> within(mint: String, time: Long, body: () -> R): R {
        val prior = local.get()
        local.set(Scope(mint, time))
        return try {
            body()
        } finally {
            if (prior == null) local.remove() else local.set(prior)
        }
    }

    fun read(mint: String, time: Long): T? {
        val s = local.get()
        if (s == null || s.mint != mint || s.time != time) return fetch(mint, time)
        if (!s.observed) {
            s.value = fetch(mint, time)
            s.observed = true
        }
        return s.value
    }
}
