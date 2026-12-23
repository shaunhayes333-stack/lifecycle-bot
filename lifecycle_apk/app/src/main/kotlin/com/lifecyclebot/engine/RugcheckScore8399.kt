package com.lifecyclebot.engine

import org.json.JSONObject

/**
 * V5.0.8399 §RUGCHECK_SEMANTICS — one place where the provider's RISK score becomes this app's SAFETY score.
 *
 * RugCheck (`/v1/tokens/{mint}/report`) returns `score_normalised` 0..100 as a RISK score: 0 = no risks detected,
 * ≤ 30 "Good", 30..60 caution, ≥ 60 danger; raw `score` is the unnormalised risk sum (< 1000 ≈ Good). Every consumer in
 * this app — TokenSafetyChecker's ladder, MoonshotTraderAI's floor, FinalDecisionGate, LifecycleStrategy, HardRugPreFilter,
 * PreTradeHardGate, QuarantineStore, SecondScorer, DataPipeline, the lane adapters' `?: 100` defaults — reads
 * `rugcheckScore` as a SAFETY score: 0 = confirmed rug (hard, both modes), 1 = the app's own PENDING marker, 2..14 risky,
 * 50 neutral default, 100 clean. The raw provider value had been consumed as-is at three ingestion points, so the cleanest
 * launches (risk 0) were hard-blocked as CONFIRMED RUG, risk 1 became "pending", risk 2..14 (RugCheck "Good") was refused as
 * "very risky", and only risk ≥ 15 passed the Moonshot floor — the lane preferred the riskier end of its universe
 * (5.0.8398: LANE_RUGCHECK=1129 of 1689 MOONSHOT pre-intent refusals in ten minutes).
 *
 * safety = 100 - risk; risk ≥ 99 -> 0 (confirmed), so the value 1 never comes from the provider and stays the pending
 * marker; absent / malformed -> -1 (unfetched = pending downstream, never a refusal).
 *
 * V5.0.8471 read the provider's number the other way (high = good). superseded by V5.0.8472 — RESTORED to the risk
 * reading above on the owner's own live data: the 8471 log (rugcheck8471 line, 97 min) shows reports with NO findings
 * averaging score_normalised 1.0 and reports with 2+ danger findings averaging 65.5, and the flipped reading hard-blocked
 * 20 coins as confirmed rugs (SAFETY/HARD=Rugcheck=20) — clean coins scoring ~1. Kept from 8471: the report's own findings
 * cap the number ([findingsSafety8471]: `rugged` 0, danger / warn ceilings), whatever it says.
 */
object RugcheckScore8399 {
    const val CONFIRMED_RISK_8399 = 99.0
    const val RAW_SCORE_DIVISOR_8399 = 100.0   // raw < 1000 ≈ Good -> risk < 10
    /** V5.0.8418 — the highest risk a raw-only (unnormalised) report can carry: very risky (safety 2), not confirmed. */
    const val RAW_ONLY_MAX_RISK_8418 = 98.0

    /** The provider's risk 0..100 (NaN when absent), from `score_normalised`, `scoreNormalized`, or raw `score`. */
    fun risk8399(json: JSONObject?): Double {
        if (json == null) return Double.NaN
        val r = when {
            json.has("score_normalised") -> json.optDouble("score_normalised", Double.NaN)
            json.has("scoreNormalized") -> json.optDouble("scoreNormalized", Double.NaN)
            // V5.0.8418 — the raw score is an uncapped risk SUM: /100 is an approximation of the 0..100 scale, so a raw-only
            // report can read very risky but never reaches the confirmed ceiling (raw 20,000 was a "confirmed rug").
            json.has("score") -> rawRisk8418(json.optDouble("score", Double.NaN))
            else -> Double.NaN
        }
        return if (r.isNaN() || r < 0) Double.NaN else r.coerceIn(0.0, 100.0)
    }

    /**
     * Pure (V5.0.8418 §RAW_SCORE_BANDS): the provider's raw (unnormalised, uncapped) risk SUM placed on the 0..100 risk scale
     * by RugCheck's own raw bands (< 1000 good, 1000..2500 low, 2500..5000 elevated, >= 5000 danger — the ExternalAlphaFeeds
     * bands of 6411), not by a linear divide: raw / 100 read raw 5000 (danger) as risk 50 = safety 50, the app's NEUTRAL
     * default. Raw >= 5000 lands at the top of the app's very-risky band (risk 98 = safety 2: refused by MOONSHOT, penalised
     * by the ladders); it never reaches the confirmed ceiling (99) — only `rugged` or a complete normalised report does.
     * NaN for absent / negative.
     */
    private fun rawRisk8418(raw: Double): Double = when {
        raw.isNaN() || raw < 0.0 -> Double.NaN
        raw < 1_000.0 -> raw / RAW_SCORE_DIVISOR_8399                                      // 0..10
        raw < 2_500.0 -> 10.0 + (raw - 1_000.0) / 1_500.0 * 20.0                           // 10..30
        raw < RAW_DANGER_8418 -> 30.0 + (raw - 2_500.0) / 2_500.0 * 30.0                   // 30..60
        else -> RAW_ONLY_MAX_RISK_8418                                                       // 98 = safety 2
    }
    private const val RAW_DANGER_8418 = 5_000.0

    /** The app's safety score: -1 unfetched, 0 confirmed rug, 2..100 otherwise (1 is reserved as the pending marker). */
    fun safety8399(risk: Double): Int = when {
        risk.isNaN() -> -1
        risk >= CONFIRMED_RISK_8399 -> 0
        else -> (100.0 - risk).toInt().coerceIn(2, 100)
    }

    fun safety8399(json: JSONObject?): Int {
        val risk = risk8399(json)
        // V5.0.8471 — the report's own danger / warn findings cap the number (scanner, pipeline, creator history read this).
        val s = safety8399(risk).let { v -> findingCounts8471(json)?.let { (d, w) -> if (v >= 0) minOf(v, findingsSafety8471(d, w)) else v } ?: v }
        try {
            PipelineHealthCollector.labelInc("RUGCHECK_RISK_BAND_8399_" + when {
                risk.isNaN() -> "UNFETCHED"; risk >= CONFIRMED_RISK_8399 -> "CONFIRMED"; risk >= 60.0 -> "DANGER"; risk >= 30.0 -> "CAUTION"; else -> "GOOD"
            })
        } catch (_: Throwable) {}
        return s
    }

    /**
     * V5.0.8418 — TokenSafetyChecker's safety score for one /report response about [requestMint]. A report for another mint
     * (echo mismatch) is no evidence about this one (-1, unfetched). `rugged: true` is the confirmed rug (0). The score's
     * confirmed ceiling counts only from a COMPLETE report (risk inventory present, 8374): a score-only answer at the
     * ceiling stays very risky (2) — its live spend is already deferred until the inventory lands — instead of a
     * permanent "CONFIRMED RUG" ban on a response that cannot name a single finding.
     */
    fun reportSafety8418(json: JSONObject?, requestMint: String): Int {
        if (json == null) return -1
        val echoed = json.optString("mint", "")
        if (echoed.isNotBlank() && requestMint.isNotBlank() && echoed != requestMint) return -1
        if (ruggedFlag8399(json)) return 0
        val s = safety8399(json)
        val risksPresent = json.optJSONArray("risks") != null
        if (s == 0 && !risksPresent) return 2
        // V5.0.8471 — the report's own findings cap the number: a coin named with danger-level risks is never read as clean.
        val counts = findingCounts8471(json) ?: return s
        noteDirection8471(json, counts.first, counts.second)
        return if (s < 0) s else minOf(s, findingsSafety8471(counts.first, counts.second))
    }

    /** `rugged: true` from the provider is a hard, mode-independent fact regardless of the score. */
    fun ruggedFlag8399(json: JSONObject?): Boolean = json?.optString("rugged", "")?.lowercase().let { it == "true" || it == "yes" }

    // ── V5.0.8471: the report's findings, a fresh mint RugCheck has not indexed, and the number beside the findings ──

    /** Pure: the safety ceiling (0..100, higher = safer) RugCheck's own findings allow: [danger] / [warn] risk counts. */
    fun findingsSafety8471(danger: Int, warn: Int): Int = when {
        danger >= 3 -> 8
        danger == 2 -> 20
        danger == 1 -> 35
        warn >= 3 -> 60
        warn >= 1 -> 75
        else -> 100
    }

    /** Pure: (danger, warn) counts of a report's `risks`, or null when the report carries no risk inventory. */
    fun findingCounts8471(json: JSONObject?): Pair<Int, Int>? {
        val risks = json?.optJSONArray("risks") ?: return null
        var danger = 0
        var warn = 0
        for (i in 0 until risks.length()) {
            val level = risks.optJSONObject(i)?.optString("level", "")?.lowercase() ?: continue
            if (level.contains("danger")) danger++ else if (level.contains("warn")) warn++
        }
        return danger to warn
    }

    /** Pure: RugCheck's answer for a mint it has not indexed yet (a fresh launch): 404, or 400 {"error":"not found"}. */
    fun notIndexed8471(httpCode: Int, body: String?): Boolean =
        httpCode == 404 || (httpCode == 400 && body?.contains("not found", ignoreCase = true) == true)

    /** A not-indexed mint is asked again after this long, not on every safety pass (it cannot be indexed on demand). */
    const val NOT_INDEXED_REASK_MS_8471 = 60_000L
    private val notIndexedAt8471 = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val notIndexedN8471 = java.util.concurrent.atomic.AtomicLong(0)

    fun noteNotIndexed8471(mint: String, nowMs: Long) {
        if (notIndexedAt8471.size > 5_000) notIndexedAt8471.clear()
        notIndexedAt8471[mint] = nowMs
        notIndexedN8471.incrementAndGet()
        try { PipelineHealthCollector.labelInc("RUGCHECK_NOT_INDEXED_8471") } catch (_: Throwable) {}
    }

    fun notIndexedRecently8471(mint: String, nowMs: Long): Boolean =
        notIndexedAt8471[mint]?.let { nowMs - it in 0L until NOT_INDEXED_REASK_MS_8471 } == true

    // The provider's number beside its findings, for the log: mean score_normalised of clean reports vs 2+ danger reports.
    private val findingsN8471 = java.util.concurrent.atomic.AtomicLong(0)
    private var cleanN8471 = 0L
    private var dangerN8471 = 0L
    private var cleanSum8471 = 0.0
    private var dangerSum8471 = 0.0

    private fun noteDirection8471(json: JSONObject, danger: Int, warn: Int) {
        findingsN8471.incrementAndGet()
        val n = json.optDouble("score_normalised", Double.NaN).takeIf { it.isFinite() } ?: return
        synchronized(this) {
            if (danger == 0 && warn == 0) { cleanN8471++; cleanSum8471 += n }
            else if (danger >= 2) { dangerN8471++; dangerSum8471 += n }
        }
    }

    fun statusLine8471(): String = synchronized(this) {
        val cm = if (cleanN8471 > 0) "%.1f".format(cleanSum8471 / cleanN8471) else "-"
        val dm = if (dangerN8471 > 0) "%.1f".format(dangerSum8471 / dangerN8471) else "-"
        "rugcheck8471[reports=${findingsN8471.get()} notIndexed=${notIndexedN8471.get()} scoreNormalised clean=n$cleanN8471/$cm " +
            "danger2+=n$dangerN8471/$dm read=high-is-risk] " + callsLine9074(System.currentTimeMillis())
    }

    // ── V5.0.9074 §RUGCHECK_SAYS_WHY_IT_IS_SILENT — the 29 Nov 15:03 report (5.0.9073, 15 min up): rugcheck8471 reports=0
    //    (5.0.9068 at 12:18: 2,565), RUGCHECK_PENDING_OR_UNKNOWN the largest unread critical proof (4,478) and SafetyChecker
    //    the 8th-largest error-log writer (6,947 rows), with nothing in any export saying what RugCheck answered. Every
    //    call is now counted by its outcome, and a 429 (rate limited) is not retried inside the same check and starts a
    //    back-off (1, 2, 4 ... 15 min) in which no call is sent: retrying a rate-limited host only extends its limit. The
    //    door is unchanged — RugCheck stays a critical live proof; this only makes its silence visible and stops it
    //    being self-inflicted. ──

    private val outcomes9074 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    @Volatile private var limitedStreak9074 = 0
    @Volatile private var backoffUntilMs9074 = 0L
    @Volatile private var last9074 = ""
    @Volatile private var lastAtMs9074 = 0L
    private val skipped9074 = java.util.concurrent.atomic.AtomicLong(0L)
    internal const val BACKOFF_BASE_MS_9074 = 60_000L
    internal const val BACKOFF_MAX_MS_9074 = 15L * 60_000L

    /** Pure: the outcome bucket of one RugCheck answer ([code] -1 = no HTTP answer: transport, timeout, DNS). */
    internal fun bucket9074(code: Int, reportParsed: Boolean): String = when {
        code == -1 -> "TRANSPORT"
        code in 200..299 -> if (reportParsed) "OK" else "OK_NO_REPORT"
        code == 429 -> "429"
        code == 401 || code == 403 -> "AUTH_$code"
        code in 400..499 -> "HTTP_$code"
        code in 500..599 -> "5XX"
        else -> "OTHER"
    }

    /** Pure: the back-off after [streak] consecutive rate-limited answers. */
    internal fun backoffMs9074(streak: Int): Long =
        if (streak <= 0) 0L else minOf(BACKOFF_MAX_MS_9074, BACKOFF_BASE_MS_9074 shl minOf(streak - 1, 10))

    // ── V5.0.9111 §A_FAILING_PROVIDER_IS_NOT_ASKED_170_TIMES_A_MINUTE — owner, 30 Nov 13:02: "the pump tokens paired with
    //    another token like groktimus continue to run while we ignore them completely". The 30 Nov 12:52 report (5.0.9110,
    //    94 min): rugcheckCalls9074{5XX=15980,TRANSPORT=145}, reports=0 — RugCheck's full report has answered 5XX on every
    //    call since 29 Nov afternoon (29 Nov 12:18, 5.0.9068: 2,565 reports; 15:03, 5.0.9073: 0). Only a 429 backed off, so
    //    each safety pass sent the report request up to three times with 500 ms sleeps inside the decision worker, about 170
    //    a minute, for nothing; every live buy waited on RUGCHECK_PENDING_OR_UNKNOWN until the chain substitute
    //    (PreTradeHardGate.chainProvenRugcheckSubstitute8471) could stand in, and the run's buys were sent 17 to 46 minutes
    //    after their decisions. Now: [SERVER_STREAK_9111] consecutive server failures (5XX / no answer) start a back-off of
    //    their own (30 s doubling to 10 min) and are not retried inside a check; while the full report fails, RugCheck's
    //    summary endpoint is asked once instead (the same score, normalised score and risk list the door reads) under its
    //    own outcome count and back-off. Nothing about what the door requires changes. ──
    internal const val SERVER_STREAK_9111 = 10
    internal const val SERVER_BACKOFF_BASE_MS_9111 = 30_000L
    internal const val SERVER_BACKOFF_MAX_MS_9111 = 10L * 60_000L
    @Volatile private var serverStreak9111 = 0
    @Volatile private var serverBackoffUntilMs9111 = 0L
    private val summaryOutcomes9111 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    @Volatile private var summaryStreak9111 = 0
    @Volatile private var summaryBackoffUntilMs9111 = 0L

    /** Pure: the server-failure back-off after [streak] consecutive failures (none under [SERVER_STREAK_9111]). */
    internal fun serverBackoffMs9111(streak: Int): Long =
        if (streak < SERVER_STREAK_9111) 0L
        else minOf(SERVER_BACKOFF_MAX_MS_9111, SERVER_BACKOFF_BASE_MS_9111 shl minOf(streak - SERVER_STREAK_9111, 10))

    /** Pure: is this answer a server failure (5XX, or no HTTP answer at all)? */
    internal fun serverFailure9111(code: Int): Boolean = code == -1 || code in 500..599

    /** TokenSafetyChecker.fetchRugcheck: true while the full report's server failures stand it down (the summary is asked). */
    fun reportDown9111(nowMs: Long): Boolean = nowMs < serverBackoffUntilMs9111

    /** TokenSafetyChecker.fetchRugcheck: true while the summary endpoint's own server failures stand it down. */
    fun summaryDown9111(nowMs: Long): Boolean = nowMs < summaryBackoffUntilMs9111

    /** One answer of the summary endpoint, counted by outcome; a run of server failures backs it off. */
    @Synchronized fun noteSummary9111(code: Int, reportParsed: Boolean, nowMs: Long) {
        summaryOutcomes9111.computeIfAbsent(bucket9074(code, reportParsed)) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
        if (serverFailure9111(code) || code == 429) {
            summaryStreak9111 += 1
            val wait = if (code == 429) backoffMs9074(1) else serverBackoffMs9111(summaryStreak9111)
            if (wait > 0L) summaryBackoffUntilMs9111 = nowMs + wait
        } else summaryStreak9111 = 0
    }

    /** TokenSafetyChecker.fetchRugcheck: true while a rate limit's back-off stands (no call is sent; counted). */
    fun backingOff9074(nowMs: Long): Boolean {
        val on = nowMs < backoffUntilMs9074
        if (on) skipped9074.incrementAndGet()
        return on
    }

    /** TokenSafetyChecker.fetchRugcheck: one answer. Returns true when it was rate limited (do not retry now). */
    @Synchronized fun noteCall9074(code: Int, reportParsed: Boolean, nowMs: Long, requestStartedMs: Long = nowMs): Boolean {
        val b = bucket9074(code, reportParsed)
        outcomes9074.computeIfAbsent(b) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
        last9074 = b; lastAtMs9074 = nowMs
        // Other mints can already be in flight when this host enters backoff.
        // Their replies still count, but only a request after the cooldown can
        // establish another failed round or reset the streak.
        if (requestStartedMs < backoffUntilMs9074) return b == "429"
        if (b == "429") {
            limitedStreak9074 += 1
            backoffUntilMs9074 = maxOf(backoffUntilMs9074, nowMs + backoffMs9074(limitedStreak9074))   // V5.0.9515 — never shortens a Retry-After
            return true
        }
        if (b == "OK" || b == "OK_NO_REPORT" || code == 400 || code == 404) { limitedStreak9074 = 0; serverStreak9111 = 0 }
        // V5.0.9111 — a run of server failures stands the full report down (the summary is asked meanwhile)
        if (serverFailure9111(code)) {
            serverStreak9111 += 1
            val wait = serverBackoffMs9111(serverStreak9111)
            if (wait > 0L) { serverBackoffUntilMs9111 = nowMs + wait; return true }
        }
        return false
    }

    /** TradePath9074: the answers counted so far, by outcome. */
    fun outcomes9074(): Map<String, Long> = outcomes9074.mapValues { it.value.get() }

    /** Pure: RugCheck is silent — 10+ calls this run and not one report. */
    internal fun silent9074(outcomes: Map<String, Long>): Boolean = outcomes.values.sum() >= 10L && (outcomes["OK"] ?: 0L) == 0L

    // ── V5.0.9515 §A_ONE_RUGCHECK_DOOR — 14 Dec 22:01 report: rugcheckCalls9074 counted 768 answers while RugCheck's host
    //    carried 1,148 calls. Four callers asked RugCheck's summary on their own HTTP and never read its back-off: the scanner
    //    (SolanaMarketScanner.quickRugcheck), DataPipeline.fetchRugcheck, HeliusCreatorHistory.fetchRugcheckScore and
    //    ExternalAlphaFeeds.enrichSafety; and no caller read the server's Retry-After. Every one of those asks now goes through
    //    [summary9515]: one answer per coin shared by all callers for [SUMMARY_SHARED_MS_9515], no call while any RugCheck
    //    back-off stands, a Retry-After the server sends extends the host's back-off, and every answer is counted by caller.
    //    TokenSafetyChecker keeps its own report / summary path and now also reads Retry-After ([noteRetryAfter9515]).
    //    Nothing about what the safety door requires changes. ──
    internal const val SUMMARY_SHARED_MS_9515 = 60_000L
    private const val SUMMARY_KEPT_9515 = 2_000
    private val summaryShared9515 = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, JSONObject?>>()
    private val byCaller9515 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private val retryAfterSeen9515 = java.util.concurrent.atomic.AtomicLong(0L)
    /** The scanner's ask keeps its own 2 s wall (it ran its own 2 s client). */
    private val fast9515 by lazy {
        com.lifecyclebot.network.SharedHttpClient.base.newBuilder().callTimeout(2_000L, java.util.concurrent.TimeUnit.MILLISECONDS).build()
    }

    /** Pure: the Retry-After header's wait in ms (delta seconds; an HTTP date or junk is 0), capped at [BACKOFF_MAX_MS_9074]. */
    internal fun retryAfterMs9515(header: String?): Long {
        val s = header?.trim()?.toLongOrNull() ?: return 0L
        return if (s <= 0L) 0L else minOf(BACKOFF_MAX_MS_9074, s * 1000L)
    }

    /** Any RugCheck answer: a Retry-After on a 429 or 503 extends the host's back-off ([backingOff9074]). */
    @Synchronized fun noteRetryAfter9515(code: Int, header: String?, nowMs: Long) {
        if (code != 429 && code != 503) return
        val wait = retryAfterMs9515(header)
        if (wait <= 0L) return
        retryAfterSeen9515.incrementAndGet()
        backoffUntilMs9074 = maxOf(backoffUntilMs9074, nowMs + wait)
    }

    /** Pure: may a summary ask go out now (no rate-limit, Retry-After or summary back-off standing)? */
    internal fun summaryOpen9515(nowMs: Long, backoffUntil: Long, summaryBackoffUntil: Long): Boolean =
        nowMs >= backoffUntil && nowMs >= summaryBackoffUntil

    private fun countCaller9515(caller: String, outcome: String) {
        byCaller9515.computeIfAbsent("$caller:$outcome") { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
    }

    /**
     * RugCheck's summary of [mint] for [caller] (score, normalised score, risks, rugged), or null when backed off, not indexed,
     * failed or scoreless. One answer per coin is shared by every caller for [SUMMARY_SHARED_MS_9515].
     */
    fun summary9515(mint: String, caller: String, nowMs: Long = System.currentTimeMillis(), fast: Boolean = false): JSONObject? {
        val m = mint.trim()
        if (m.isBlank()) return null
        summaryShared9515[m]?.takeIf { nowMs - it.first in 0L until SUMMARY_SHARED_MS_9515 }?.let { countCaller9515(caller, "SHARED"); return it.second }
        if (notIndexedRecently8471(m, nowMs)) { countCaller9515(caller, "NOT_INDEXED_RECENT"); return null }
        if (!summaryOpen9515(nowMs, backoffUntilMs9074, summaryBackoffUntilMs9111)) {
            skipped9074.incrementAndGet(); countCaller9515(caller, "BACKED_OFF"); return null
        }
        var code = -1; var raw: String? = null; var retryAfter: String? = null
        try {
            val req = okhttp3.Request.Builder().url("https://api.rugcheck.xyz/v1/tokens/$m/report/summary")
                .header("User-Agent", "AATE/1.0").header("Accept", "application/json").build()
            (if (fast) fast9515 else com.lifecyclebot.network.SharedHttpClient.base).newCall(req).execute().use { r ->
                code = r.code; retryAfter = r.header("Retry-After"); raw = r.body?.string()
            }
        } catch (_: Exception) { code = -1 }
        val doneMs = System.currentTimeMillis()
        noteRetryAfter9515(code, retryAfter, doneMs)
        val parsed = code in 200..299 && raw != null && (raw!!.contains("\"score\"") || raw!!.contains("\"score_normalised\""))
        noteSummary9111(code, parsed, doneMs)
        countCaller9515(caller, bucket9074(code, parsed))
        if (notIndexed8471(code, raw)) noteNotIndexed8471(m, doneMs)
        val json = if (!parsed) null else try { JSONObject(raw!!) } catch (_: Throwable) { null }
        // a coin's answer (or its definite absence) is shared; a back-off or server failure is not cached as an answer
        if (json != null || code in 400..499 && code != 429) {
            if (summaryShared9515.size >= SUMMARY_KEPT_9515) summaryShared9515.clear()
            summaryShared9515[m] = doneMs to json
        }
        return json
    }

    internal fun sideLine9515(): String = "rugcheckSide9515{" +
        byCaller9515.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
        "} retryAfterSeen9515=${retryAfterSeen9515.get()}"

    internal fun resetForTest9074() {
        summaryShared9515.clear(); byCaller9515.clear(); retryAfterSeen9515.set(0L)
        outcomes9074.clear(); limitedStreak9074 = 0; backoffUntilMs9074 = 0L; skipped9074.set(0L); last9074 = ""; lastAtMs9074 = 0L
        serverStreak9111 = 0; serverBackoffUntilMs9111 = 0L; summaryOutcomes9111.clear(); summaryStreak9111 = 0; summaryBackoffUntilMs9111 = 0L
    }

    fun callsLine9074(nowMs: Long): String {
        val o = outcomes9074.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }
        val wait = (backoffUntilMs9074 - nowMs).coerceAtLeast(0L) / 1000
        return "rugcheckCalls9074{$o} last=${last9074.ifBlank { "-" }}${if (lastAtMs9074 > 0L) "@${(nowMs - lastAtMs9074) / 1000}sAgo" else ""} " +
            "backoffS=$wait skippedInBackoff=${skipped9074.get()} serverBackoffS=${(serverBackoffUntilMs9111 - nowMs).coerceAtLeast(0L) / 1000} " +
            "summary9111{${summaryOutcomes9111.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }} " +
            "backoffS=${(summaryBackoffUntilMs9111 - nowMs).coerceAtLeast(0L) / 1000}} " + sideLine9515()
    }
}
