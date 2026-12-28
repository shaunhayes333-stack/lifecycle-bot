package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Per-client, identical unsigned observation GETs only. No retained price or exception after completion. */
internal class ObservationReads {
    private val active = ConcurrentHashMap<String, FutureTask<String>>()

    fun read(url: String, timeoutMs: Long, fetch: () -> String): String {
        val mine = FutureTask<String> { fetch() }
        val owner = active.putIfAbsent(url, mine)
        try {
            if (owner == null) {
                mine.run()
                return mine.get()
            }
            return owner.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ObservationDeferred9743("Observation waiter interrupted")
        } catch (e: TimeoutException) {
            throw ObservationDeferred9743("Observation waiter expired")
        } finally {
            if (owner == null) active.remove(url, mine)
        }
    }
}
