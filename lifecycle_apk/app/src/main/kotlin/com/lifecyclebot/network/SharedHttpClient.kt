package com.lifecyclebot.network

import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.GzipSource
import okio.buffer
import java.util.concurrent.TimeUnit

/**
 * SHARED HTTP CLIENT - V5.9.393 OOM mitigation.
 *
 * One ConnectionPool + Dispatcher reused across the whole app instead of
 * ~50 independent OkHttpClient instances. Each call site keeps its bespoke
 * timeouts/interceptors by routing through `SharedHttpClient.builder()`,
 * which returns `base.newBuilder()` -- shares the underlying pool while
 * letting the caller customise everything else exactly as before.
 *
 * Migration: replace `OkHttpClient.Builder()` with `SharedHttpClient.builder()`
 *
 * V5.9.1030 — RAISE PER-HOST CONCURRENCY for the supervisor chunk path.
 *
 * Operator V5.9.1029 snapshot showed SUPERVISOR_CHUNK_TIMEOUT firing every
 * cycle with `active=32 budgetMs=4800`. Diagnosis: OkHttp's default
 * Dispatcher serialises with `maxRequestsPerHost=5`, so 32 parallel
 * supervisor workers all calling api.dexscreener.com queue 27 of 32
 * requests behind the first 5 active sockets. With a 7% timeout-tail
 * (Birdeye SR=93%, DS SR=96%, helius drops), the slow ~400-700ms p95
 * stacks behind every slow request → workers wedge past 4.8s.
 *
 * Bumping maxRequestsPerHost from 5 → 32 lets every supervisor worker
 * fire its OkHttp call in parallel — the operator is on a paid DexScreener
 * tier so concurrent-request quota is no longer the binding constraint.
 * maxRequests raised proportionally so the global pool isn't the bottleneck.
 *
 * NOTE: Dispatcher is shared via `newBuilder()` (sibling clients reuse it),
 * but each call site keeps its own connect/read/write timeouts intact.
 */
object SharedHttpClient {
    /** Shared dispatcher — single instance, configured once, reused by every client. */
    private val sharedDispatcher: Dispatcher = Dispatcher().apply {
        // V5.9.1032 — RATE-LIMIT BALANCE.
        //
        // V5.9.1030 raised maxRequestsPerHost 5 → 32 to un-choke the
        // supervisor. The fix worked (processed went 0 → 7 of 96) BUT
        // operator V5.9.1031 snapshot exposed the next stair: Birdeye SR
        // crashed from 99% → 56% (424 × 4xx rate-limit responses) and
        // DexScreener went 99% → 71% (37 × 4xx). With Birdeye throttling,
        // 86% of FDG rejections are now low/zero liquidity (the bot can't
        // see liquidity data → rejects every candidate).
        //
        // Drop to 16 per host. Still 3× OkHttp's default of 5, so the
        // supervisor stays un-choked, but half the per-minute burden on
        // Birdeye's free-tier cap (100 RPM @ ~400ms avg latency).
        // maxRequests scaled proportionally.
        // V5.9.1459 — align per-host concurrency with the 48-worker supervisor pool.
        // 16 was tuned (V5.9.1032) to protect Birdeye's free-tier RPM, but it queued
        // 32 of 48 supervisor workers behind active DexScreener sockets → the stall.
        // 24 relieves the queue (only ~24 workers can wait, not 32) while staying
        // well under the burst that crashed Birdeye SR to 56% at 32. The new 7s
        // callTimeout is the real safety net; this just reduces how often it trips.
        // maxRequests scaled so the global pool isn't the new bottleneck.
        maxRequests = 96
        maxRequestsPerHost = 24
    }

    val base: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(sharedDispatcher)
        // V5.0.8009 — 24 idle connections kept 5 minutes (OkHttp's default is 5): ~50 clients
        // and dozens of hosts share this pool, so the execution hosts (Helius RPC / Sender,
        // PumpPortal, Jupiter) were routinely evicted and every trade paid a fresh TLS handshake.
        // V5.0.9965 (R624) — 48: 5.0.9955 ran 33 calls at once across dozens of hosts, so 24 idle sockets were evicted and
        // re-handshaken (NativeCrypto.X509_verify among the running stacks); an idle socket costs far less than a handshake.
        .connectionPool(okhttp3.ConnectionPool(48, 5, TimeUnit.MINUTES))
        .dns(CachedDns9157)   // V5.0.9157 — one system lookup per host per two minutes
        .socketFactory(WireSockets9391.factory)   // V5.0.9391 — every socket's raw bytes by host, as the phone counts them
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        // V5.0.6647 — every provider call has a hard wall-clock ceiling.
        // Individual execution/LLM clients may deliberately override this on
        // their derived builder, but no inherited provider client is allowed
        // to wait forever in DNS, connect, write, redirects, or body reads.
        .callTimeout(12, TimeUnit.SECONDS)
        // V5.0.4170 — HOST CIRCUIT INTERCEPTOR.
        // Every HTTP call across the app routes through SharedHttpClient
        // (BotBrain, BirdeyeSecurityProvider, TokenSafetyChecker, etc.).
        // Adding the circuit here saves bandwidth on EVERY request without
        // touching the 36+ callers individually. Short-circuits NXDOMAIN
        // and 5xx/429 storms with a 599 synthetic response — zero TLS,
        // zero TCP, zero DNS during cool-down.
        // V5.0.8305 — outermost: every (decompressed) body is read through its endpoint's byte cap (HttpBodyCap8305).
        .addInterceptor(com.lifecyclebot.network.HttpBodyCap8305)
        // V5.0.8287 — one DexScreener budget for every caller (before the circuit: a local refusal is never a provider failure).
        // V5.0.9369 — past the day's 2 GB only execution goes out (DataBudget9369); a local refusal is never a provider failure
        .addInterceptor(DataBudget9369.Gate)
        .addInterceptor(com.lifecyclebot.network.DexRateInterceptor8287)
        // V5.0.8382 — one GeckoTerminal budget (~10/min documented): candle reads first, lists from the remainder.
        .addInterceptor(com.lifecyclebot.network.GeckoHostBudget8382)
        .addInterceptor(com.lifecyclebot.network.HostCircuitInterceptor)
        // V5.0.8191 — one shared per-second token bucket for Helius HTTP (429 / Retry-After aware; execution never waits).
        .addInterceptor(com.lifecyclebot.network.HeliusRateInterceptor8191)
        // V5.0.7881 — price every Helius call that reaches the wire (meter only).
        .addInterceptor(com.lifecyclebot.network.HeliusCreditMeterInterceptor7881)
        // V5.0.4170 / V5.0.4173 — EXPLICIT GZIP request + TRANSPARENT DECODE.
        //
        // V5.0.4170 manually added `Accept-Encoding: gzip` to every request to
        // force gzip on call sites that set custom Accept headers without an
        // encoding hint. PROBLEM: OkHttp's BridgeInterceptor only transparently
        // decompresses gzip when IT added the Accept-Encoding header itself.
        // When the application interceptor sets it, BridgeInterceptor hands raw
        // gzipped bytes back to the caller → every JSON parse gets the
        // "Value �     �V�*..." garbled blob (killed all Solana RPC reads in
        // the V5.0.4172 field snapshot — wallet died → bot fully choked).
        //
        // V5.0.4173 fix: keep the explicit `Accept-Encoding: gzip` request
        // header (so we still hit gzip on call sites that previously skipped
        // it) AND decompress the response ourselves when the server replies
        // with `Content-Encoding: gzip`. We strip `Content-Encoding` and
        // `Content-Length` from the response headers so downstream callers
        // see a clean uncompressed body, matching OkHttp's normal transparent
        // behaviour. JSON payloads still compress 60–80% — full bandwidth
        // win restored without breaking the RPCs.
        .addInterceptor { chain ->
            val req = chain.request()
            val r = if (req.header("Accept-Encoding") == null)
                req.newBuilder().header("Accept-Encoding", "gzip").build()
            else req
            val response = chain.proceed(r)
            val encoding = response.header("Content-Encoding")
            val body = response.body
            if (encoding != null && encoding.equals("gzip", ignoreCase = true) && body != null) {
                val decompressed = GzipSource(body.source()).buffer()
                    .asResponseBody(body.contentType(), -1L)
                val cleanHeaders = response.headers.newBuilder()
                    .removeAll("Content-Encoding")
                    .removeAll("Content-Length")
                    .build()
                response.newBuilder()
                    .headers(cleanHeaders)
                    .body(decompressed)
                    .build()
            } else {
                response
            }
        }
        // V5.0.9368 — every call's wire bytes by host (NetBytes9368): the app's data use, owned
        .addNetworkInterceptor(NetBytes9368.Wire)
        .build()

    /**
     * V5.9.1033 — HARD-CANCEL escape hatch for stopBot().
     *
     * Aborts every in-flight OkHttp call AND every queued one on the
     * shared dispatcher RIGHT NOW. Used by stopBot() so a wedged
     * supervisor chunk (32 workers blocked inside .execute()) doesn't
     * stretch UI stop response from "instant" to "30-60 seconds".
     *
     * Safe to call any time — idempotent, swallows all throwables.
     * Existing calls already in flight will see IOException("Canceled")
     * and unwind their callers normally.
     */
    fun cancelAllRequests() {
        try { sharedDispatcher.cancelAll() } catch (_: Throwable) {}
    }

    /** V5.0.8305 — shared dispatcher load for the memory line: async calls queued / running, sync calls running. */
    fun dispatcherLine8305(): String = try {
        "dispatcher8305[queued=${sharedDispatcher.queuedCallsCount()} running=${sharedDispatcher.runningCallsCount()} " +
            "max=${sharedDispatcher.maxRequests}/${sharedDispatcher.maxRequestsPerHost}]"
    } catch (_: Throwable) { "dispatcher8305[-]" }

    /**
     * V5.0.9650 — shared WebSocket dispatcher & client (replaces standalone OkHttpClient.Builder() per stream).
     * Omits the HTTP callTimeout(12s) and HTTP body-cap/rate-limit interceptors while sharing the DNS cache,
     * WireSockets9391 byte counter, connection pool, and a bounded dispatcher. Callers MUST NOT shut down
     * client.dispatcher.executorService on stream stop.
     */
    private val wsDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 16
        maxRequestsPerHost = 6
    }
    private val wsBase: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(wsDispatcher)
        .connectionPool(okhttp3.ConnectionPool(8, 5, TimeUnit.MINUTES))
        .dns(CachedDns9157)
        .socketFactory(WireSockets9391.factory)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    /** Returns a new WebSocket builder backed by the shared WebSocket connection pool/dispatcher. */
    fun wsBuilder(): OkHttpClient.Builder = wsBase.newBuilder()

    /** Returns a new builder backed by the shared connection pool/dispatcher. */
    fun builder(): OkHttpClient.Builder = base.newBuilder()
}
