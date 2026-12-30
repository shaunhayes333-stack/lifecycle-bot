package com.lifecyclebot.network

import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Exact read-only GET sharing. Nothing is cached after the provider answers: a later
 * request always obtains its own new observation. Different credentials, endpoint/params,
 * and emergency priority do not share. Never use this for binding buy/sell orders or transactions.
 */
internal object ProviderReadSingleFlight9865 {
    internal data class Key(val provider: String, val url: String, val credential: String = "", val emergency: Boolean = false) {
        override fun toString(): String = "Key(provider=$provider, emergency=$emergency)"
    }
    private val stringReads = ExactProviderReads9865<String>()

    fun read(key: Key, waitMs: Long, request: () -> String?): String? = stringReads.read(key, waitMs, request)
}

/** One typed read surface per instance: a published answer is never mutated or retained. */
internal class ExactProviderReads9865<T> {
    private val active = HashMap<ProviderReadSingleFlight9865.Key, CompletableFuture<T?>>()

    fun read(key: ProviderReadSingleFlight9865.Key, waitMs: Long, request: () -> T?): T? {
        var owns = false
        val flight = synchronized(active) {
            active[key] ?: if (active.size < 128) {
                owns = true
                CompletableFuture<T?>().also { active[key] = it }
            } else null
        }
        // Do not add a provider gate when the table is saturated: distinct requests retain their old behavior.
        if (flight == null) return request()
        // V5.0.9896 (R950) — a joiner whose shared read did not answer in [waitMs] (slow owner, or the owner's request threw)
        // makes its own request, as every caller did before 5.0.9866. 9866 returned null there, so a held coin's exit price
        // fallback (the 500 ms monitor and the 10 s loop ask the same URL) and a paired quote rate came back empty.
        if (!owns) return try {
            flight.get(waitMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: Exception) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PROVIDER_READ_OWN_AFTER_JOIN_9896") } catch (_: Throwable) {}
            request()
        }
        try {
            val answer = request()
            flight.complete(answer)
            return answer
        } catch (t: Throwable) {
            flight.completeExceptionally(t)
            throw t
        } finally {
            synchronized(active) { if (active[key] === flight) active.remove(key) }
        }
    }
}
