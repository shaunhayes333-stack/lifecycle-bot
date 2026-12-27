package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.9.856 — Passive API health tracker.
 *
 * Companion to KeyValidator (V5.9.855). Where KeyValidator answers
 * "is this key still authorized?", ApiHealthMonitor answers
 * "is this host still reachable?".
 *
 * Tracks per-host counters: successes, failures by class (4xx/5xx/network),
 * average latency, last-seen-success timestamp. Snapshot is consumed by
 * UniverseHealthActivity / Pipeline Health panel.
 *
 * USAGE
 * -----
 *   val start = System.currentTimeMillis()
 *   try {
 *       http.newCall(req).execute().use { resp ->
 *           ApiHealthMonitor.record("dexscreener", resp.code, System.currentTimeMillis()-start)
 *           ...
 *       }
 *   } catch (e: Exception) {
 *       ApiHealthMonitor.recordNetworkError("dexscreener", e.message)
 *   }
 *
 * DOCTRINE
 * - Pure observability. Doesn't gate anything by itself — that's KeyValidator's job.
 * - Bounded — keeps recent 50 latency samples per host (sliding window).
 * - Thread-safe — ConcurrentHashMap + Atomics, no locks on hot path.
 */
object ApiHealthMonitor {
    private const val LATENCY_WINDOW = 50

    data class HostStats(
        val successes: AtomicInteger = AtomicInteger(0),
        val failures4xx: AtomicInteger = AtomicInteger(0),
        val failures5xx: AtomicInteger = AtomicInteger(0),
        val networkErrors: AtomicInteger = AtomicInteger(0),
        val lastSuccessMs: AtomicLong = AtomicLong(0L),
        val lastFailureMs: AtomicLong = AtomicLong(0L),
        val lastErrorMessage: java.util.concurrent.atomic.AtomicReference<String?> =
            java.util.concurrent.atomic.AtomicReference(null),
        val latencyRing: java.util.concurrent.ConcurrentLinkedDeque<Long> =
            java.util.concurrent.ConcurrentLinkedDeque(),
    ) {
        fun avgLatencyMs(): Double {
            val list = latencyRing.toList()
            return if (list.isEmpty()) 0.0 else list.average()
        }

        fun successRate(): Double {
            decay8382(System.currentTimeMillis())
            val total = successes.get() + failures4xx.get() + failures5xx.get() + networkErrors.get()
            return if (total == 0) 1.0 else successes.get().toDouble() / total
        }

        /** V5.0.8382 — the decay clock: the later of the last failure and the last quiet-decay step. */
        val decayAtMs8382: AtomicLong = AtomicLong(0L)

        /**
         * V5.0.8382 §HEALTH_IS_RECENT — these counters were process-lifetime, so a provider that failed early in a session
         * was judged by those failures forever. Gates that stop calling an unhealthy host (BirdeyeBudgetGate brownout,
         * isCircuitBroken, LiveProviderQuorum) then never saw a success again: 5.0.8381 Birdeye sr=26% (22 rate-limit 4xx,
         * 15 timeouts in the first minutes) latched the brownout and skipped every candle seed (BIRDEYE_SEED_SKIPPED_BUDGET
         * =290) with 1.5% of the day's CU spent. Two decays make the rate recent:
         *  - window: past [WINDOW_8382] samples every counter is halved (the rate tracks the last ~100-200 calls);
         *  - quiet: [QUIET_MS_8382] with no new failure halves the failure counters (rounded up, so a failure is never
         *    forgotten outright), letting a gated host be probed again; a failing probe re-arms the gate at once.
         */
        fun decay8382(nowMs: Long) {
            val total = successes.get() + failures4xx.get() + failures5xx.get() + networkErrors.get()
            if (total > WINDOW_8382) {
                for (c in listOf(successes, failures4xx, failures5xx, networkErrors)) c.updateAndGet { it - it / 2 }
            }
            val clock = maxOf(lastFailureMs.get(), decayAtMs8382.get())
            if (clock > 0L && nowMs - clock >= QUIET_MS_8382 && failures4xx.get() + failures5xx.get() + networkErrors.get() > 1) {
                if (decayAtMs8382.compareAndSet(decayAtMs8382.get(), nowMs)) {
                    for (c in listOf(failures4xx, failures5xx, networkErrors)) c.updateAndGet { it - it / 2 }
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("API_HEALTH_QUIET_DECAY_8382") } catch (_: Throwable) {}
                }
            }
        }
    }

    /** V5.0.8382 — the sample window the rate tracks, and the failure-free time that halves old failures. */
    const val WINDOW_8382 = 200
    const val QUIET_MS_8382 = 120_000L

    private val hosts = ConcurrentHashMap<String, HostStats>()

    private fun stats(host: String): HostStats =
        hosts.getOrPut(host.lowercase()) { HostStats() }

    /** Record a completed HTTP response. */
    fun record(host: String, httpStatus: Int, latencyMs: Long = 0L, errorBody: String? = null) {
        val st = stats(host)
        if (errorBody != null) try { com.lifecyclebot.network.RpcCapacityLatch8418.observe8418(host, errorBody) } catch (_: Throwable) {}  // V5.0.8418
        when (httpStatus) {
            in 200..399 -> {
                st.successes.incrementAndGet()
                st.lastSuccessMs.set(System.currentTimeMillis())
            }
            in 400..499 -> {
                st.failures4xx.incrementAndGet()
                st.lastFailureMs.set(System.currentTimeMillis())
                st.lastErrorMessage.set(redactSecrets(errorBody)?.take(140))
            }
            in 500..599 -> {
                st.failures5xx.incrementAndGet()
                st.lastFailureMs.set(System.currentTimeMillis())
                st.lastErrorMessage.set(redactSecrets(errorBody)?.take(140))
            }
            else -> {
                st.networkErrors.incrementAndGet()
                st.lastFailureMs.set(System.currentTimeMillis())
                st.lastErrorMessage.set(redactSecrets(errorBody)?.take(140))
            }
        }
        if (latencyMs > 0L) {
            st.latencyRing.addLast(latencyMs)
            while (st.latencyRing.size > LATENCY_WINDOW) st.latencyRing.pollFirst()
        }
    }

    /**
     * V5.0.7278 — attach the last error body to a host whose response was
     * already counted by HealthAwareHttp. Counts nothing; the snapshot's
     * `last_err` line then says what the provider said (the LLM members had
     * 243 and 29 unexplained 4xx on 5.0.7277).
     */
    fun noteLastError(host: String, errorMessage: String?) {
        if (errorMessage.isNullOrBlank()) return
        try { com.lifecyclebot.network.RpcCapacityLatch8418.observe8418(host, errorMessage) } catch (_: Throwable) {}  // V5.0.8418
        stats(host).lastErrorMessage.set(redactSecrets(errorMessage)?.take(140))
    }

    /** Record a network-layer failure (IOException, timeout, DNS, ConnectException). */
    fun recordNetworkError(host: String, errorMessage: String? = null) {
        val st = stats(host)
        st.networkErrors.incrementAndGet()
        st.lastFailureMs.set(System.currentTimeMillis())
        st.lastErrorMessage.set(redactSecrets(errorMessage)?.take(140))
    }

    // ── V5.9.1484 — SECRET REDACTION ───────────────────────────────────
    // Snapshot 5.0.3490 leaked a Groq API key into the health export: the
    // provider's 4xx error BODY embedded the key, and we stored it verbatim in
    // lastErrorMessage, which is printed in the pipeline-health snapshot. NEVER
    // persist or surface raw provider error bodies — they routinely echo the
    // Authorization header / key. Strip anything that looks like a key/token
    // before it can reach a log, a snapshot, or a journal.
    private val SECRET_PATTERNS = listOf(
        com.lifecyclebot.engine.Rx9764.of("""(?i)(api[_-]?key|key|token|bearer|authorization|secret)\s*[:=]\s*[A-Za-z0-9._\-]{6,}"""),
        com.lifecyclebot.engine.Rx9764.of("""(?i)\bsk-[A-Za-z0-9]{8,}"""),          // OpenAI-style
        com.lifecyclebot.engine.Rx9764.of("""(?i)\bgsk_[A-Za-z0-9]{8,}"""),         // Groq-style
        com.lifecyclebot.engine.Rx9764.of("""\b[A-Za-z0-9_\-]{24,}\b"""),          // long opaque blobs
    )
    // RPC clients sometimes report just the path, truncated below the opaque-token threshold.
    private val rpcPath9496 = Regex("""(?i)/v2/[^/\s?#"']+""")
    private fun redactSecrets(raw: String?): String? {
        if (raw.isNullOrBlank()) return raw
        var out: String = rpcPath9496.replace(raw, "/v2/[REDACTED]")
        for (re in SECRET_PATTERNS) out = re.replace(out) { m ->
            // Keep a short prefix so the error is still debuggable, mask the rest.
            val t = m.value
            val cut = t.indexOfFirst { it == ':' || it == '=' }
            if (cut in 0 until t.length - 1) t.substring(0, cut + 1) + " [REDACTED]"
            else "[REDACTED]"
        }
        return out
    }

    /** UI snapshot. Returns one entry per tracked host. */
    fun snapshot(): Map<String, HostStats> {
        val now = System.currentTimeMillis()
        for (st in hosts.values) st.decay8382(now)   // V5.0.8382 — every reader sees the recent rate
        return hosts.toMap()
    }

    /** V5.0.3676 — convenience helper used by FDG narrative health gate.
     *  Returns 1.0 when no samples (fail-open: don't penalize a brand-new
     *  host as unhealthy). Otherwise returns the host's rolling success
     *  rate (0.0..1.0). Pure observability — never mutates state. */
    fun successRate(host: String): Double {
        val s = hosts[host.lowercase()] ?: return 1.0
        return s.successRate()
    }

    /**
     * Transport availability for endpoints whose 4xx responses are commonly
     * request-scoped (for example a Jupiter quote with no route). A reachable
     * endpoint rejecting a candidate is not a provider outage. The ordinary
     * successRate remains unchanged for route-quality diagnostics.
     */
    fun transportSuccessRate(host: String, requestScoped4xx: Boolean = false): Double {
        val s = hosts[host.lowercase()] ?: return 1.0
        if (!requestScoped4xx) return s.successRate()
        val transportTotal = s.successes.get() + s.failures5xx.get() + s.networkErrors.get()
        return if (transportTotal == 0) {
            if (s.failures4xx.get() > 0) 1.0 else 1.0
        } else s.successes.get().toDouble() / transportTotal.toDouble()
    }

    fun requestAcceptanceRate(host: String): Double = successRate(host)

    /**
     * V5.0.6946 — has this host ever actually been contacted?
     *
     * successRate() deliberately fails OPEN at 1.0 for an unknown host so a
     * brand-new provider is not judged unhealthy before its first call. That is
     * right for a health GATE and wrong for counting a QUORUM: a provider that
     * has never been contacted cannot vouch for a price, but at 1.0 it passes
     * every "healthy" test and silently pads the provider count.
     *
     * LiveProviderQuorum was counting RAYDIUM on exactly this basis — raydium
     * appears nowhere in the operator's API health table, so it had no samples,
     * so it scored 1.0, so it counted as a healthy provider in every live
     * quorum without a single request ever being made.
     *
     * Callers that need "healthy" should use successRate(). Callers that need
     * "proven present" must use this as well.
     */
    /**
     * Pure (V5.0.8418, review 7ce191799): may a host count as HEALTHY in the execution-side LiveProviderQuorum? The 8382 quiet
     * decay halves old failures so a gated discovery host is PROBED again; that is not evidence it works. The quorum needs
     * samples, the >= 0.45 rate, and — once a quiet decay ran — a real success observed after it.
     */
    fun quorumHealthyOf8418(hasSamples: Boolean, rate: Double, lastSuccessMs: Long, lastQuietDecayMs: Long): Boolean =
        hasSamples && rate.isFinite() && rate >= 0.45 && (lastQuietDecayMs <= 0L || lastSuccessMs >= lastQuietDecayMs)

    /** LiveProviderQuorum: [quorumHealthyOf8418] for [host]. */
    fun quorumHealthy8418(host: String): Boolean {
        val s = hosts[host.lowercase()] ?: return false
        val rate = s.successRate()
        return quorumHealthyOf8418(hasSamples(host), rate, s.lastSuccessMs.get(), s.decayAtMs8382.get())
    }

    fun hasSamples(host: String): Boolean {
        val s = hosts[host.lowercase()] ?: return false
        return (s.successes.get() + s.failures4xx.get() + s.failures5xx.get() + s.networkErrors.get()) > 0
    }

    /**
     * V5.0.6251 — CIRCUIT-BREAKER HELPER. Returns true when a provider has
     * proven itself dead (sustained auth-fail or rate-limit) and callers
     * should stop hammering it. Snapshot 6249 showed birdeye sr=0% (401)
     * and helius rate-limited 429 — the bot kept round-tripping to them,
     * paying cycle time for guaranteed-failed calls. Trip when either:
     *   • 4xx failures >= 20 AND success rate < 10%  (bad key / auth)
     *   • 5xx + net failures >= 30 AND success rate < 10%  (dead upstream)
     * Fail-open on any error. Callers using this MUST fall back to a
     * healthy alternative provider — the breaker itself is pure observation.
     */
    fun isCircuitBroken(host: String): Boolean {
        val s = hosts[host.lowercase()] ?: return false
        s.decay8382(System.currentTimeMillis())   // V5.0.8382 — a quiet host is probed again, not tripped forever
        val total = s.successes.get() + s.failures4xx.get() + s.failures5xx.get() + s.networkErrors.get()
        if (total < 10) return false
        val sr = s.successRate()
        val auth = s.failures4xx.get() >= 20 && sr < 0.10
        val dead = (s.failures5xx.get() + s.networkErrors.get()) >= 30 && sr < 0.10
        return auth || dead
    }

    /** Convenience helper for one-line summary tile. */
    fun summary(host: String): String {
        val s = hosts[host.lowercase()] ?: return "[$host] no samples"
        val sr = (s.successRate() * 100).toInt()
        val avg = s.avgLatencyMs().toInt()
        val brk = if (isCircuitBroken(host)) " CIRCUIT_BROKEN_6251" else ""
        return "[$host] sr=$sr%  avg=${avg}ms  s=${s.successes.get()}  4xx=${s.failures4xx.get()}  5xx=${s.failures5xx.get()}  net=${s.networkErrors.get()}$brk"
    }

    /** Reset — exposed so QA can clear state between test runs. */
    fun reset() = hosts.clear()
}
