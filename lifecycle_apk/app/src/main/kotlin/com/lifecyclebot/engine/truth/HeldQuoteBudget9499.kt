package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/** One shared, non-blocking allowance across held quote workers. No queued retries.
 * A real 429 on this path pauses it for the existing 30 s observation interval. */
internal class HeldQuoteBudget9499 {
    private val next = AtomicLong(0)
    private val attempts = AtomicLong()
    private val responses = AtomicLong()
    private val limited = AtomicLong()
    private val busy = java.util.concurrent.atomic.AtomicBoolean()

    fun <T : Any> tryOnce(now: Long, ask: () -> T?): T? {
        if (now < next.get() || !busy.compareAndSet(false, true)) return null
        try {
            if (now < next.get()) return null
            next.set(now + 1_000L)
            attempts.incrementAndGet()
            return ask()?.also { responses.incrementAndGet() }
        } catch (e: Exception) {
            if (failure(e) == "HTTP_429") {
                limited.incrementAndGet()
                next.set(now + 30_000L)
            }
            throw e
        } finally { busy.set(false) }
    }

    fun report() = "heldPriority9499[asked=${attempts.get()} answered=${responses.get()} limited=${limited.get()}]"

    companion object {
        // Do not copy request URLs, credentials or provider payloads to the report.
        fun failure(e: Exception): String {
            val m = e.message.orEmpty()
            return when {
                "observation quote yielded" in m -> "OBS_PAUSED"
                "backoff lockout" in m -> "LOCAL_BACKOFF"
                " 429" in m -> "HTTP_429"
                " 401" in m -> "HTTP_401"
                " 503" in m -> "HTTP_503"
                e is java.net.SocketTimeoutException || m.contains("timeout", true) -> "TIMEOUT"
                "identity mismatch" in m -> "IDENTITY"
                else -> "EXCEPTION"
            }
        }
    }
}
