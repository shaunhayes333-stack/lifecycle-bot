package com.lifecyclebot.engine

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9112 §RUGCHECK_IS_ONE_OPINION_NOT_THE_ONLY_ONE — owner, 30 Nov 14:01: "cant we use something else other than rug
 * check?", 14:03: "also add on chain checks".
 *
 * RugCheck's report has answered 5XX on every call since 29 Nov afternoon (30 Nov 12:52, 5.0.9110: 15,980 calls, 0
 * reports) and every live buy waited on it (RUGCHECK_PENDING_OR_UNKNOWN 6,044; 2 buys from 68 tickets). When RugCheck's
 * report AND its summary (9111) give nothing, the safety report is built from two other sources, in RugCheck's own shape
 * so every reader (RugcheckScore8399.reportSafety8418, TokenSafetyChecker's risk ladder, LiquidityOwnership8522.parse,
 * rugcheckReportComplete8374) reads it unchanged:
 *
 *  1. ON CHAIN (always asked): the mint account itself (OnChainMintAuthorityProof7248, jsonParsed): mint authority, freeze
 *     authority, every Token-2022 extension that can trap a holder (permanent delegate, pausable, transfer hook, frozen
 *     default state, non-transferable, transfer fee over 10 %) and every extension a live authority can still change
 *     (transfer fee, transfer hook). A chain answer is required: without it no opinion is formed.
 *  2. GoPlus Security's Solana token check (api.gopluslabs.io/api/v1/solana/token_security, keyless; asked at most every
 *     2 s, only for a live coin whose buy is waiting on proof, SafetyProofPriority8310.heliusFirst8310): mintable,
 *     freezable, closable, balance-mutable authority, non-transferable, default account state, transfer hook, transfer
 *     fee, a creator GoPlus lists as malicious, mutable metadata.
 *
 * Findings use RugCheck's names and levels (danger / warn), so the same parser reads them: an active mint or freeze
 * authority, a hostile extension, a balance-mutable or closable mint, a frozen default state, a malicious creator or
 * transfer hook are danger; a mutable fee or hook, a fee, mutable metadata are warn. The score is left at 0 so the
 * findings alone cap it (RugcheckScore8399.findingsSafety8471). Holder concentration is not restated here: the holder
 * rule (35 % top-10 / 5 % one wallet, 9019 / 9020) reads its own chain holder read, and the LP rule its own proofs.
 */
object SafetyOpinion9112 {
    internal const val GOPLUS_GAP_MS_9112 = 2_000L
    internal const val GOPLUS_CACHE_MS_9112 = 90_000L
    private const val GOPLUS_BACKOFF_MS_9112 = 60_000L
    /** GoPlus's own call cap is 5 s; it was asked before the chain. */
    private const val GOPLUS_WAIT_MS_9729 = 5_200L
    private val goplusCache = ConcurrentHashMap<String, Pair<JSONObject, Long>>()
    @Volatile private var goplusLastAskMs = 0L
    @Volatile private var goplusDownUntilMs = 0L
    private val formed = AtomicLong(0L)
    private val withGoplus = AtomicLong(0L)
    private val chainOnly = AtomicLong(0L)
    private val noChain = AtomicLong(0L)
    private val goplusOutcomes = ConcurrentHashMap<String, AtomicLong>()
    private val dangerSeen = AtomicLong(0L)

    data class Chain9112(val mintRevoked: Boolean, val freezeRevoked: Boolean, val hostileExtension: String?,
                         val mutableExtension: String?, val transferFeeBps: Int)

    private fun risk(name: String, level: String, source: String) =
        JSONObject().put("name", name).put("level", level).put("description", "$source (RugCheck unavailable, 9112)")

    /** Pure: the risk list the mint account itself states. */
    internal fun chainRisks9112(c: Chain9112): JSONArray {
        val out = JSONArray()
        out.put(if (c.mintRevoked) risk("Mint Authority disabled", "info", "chain") else risk("Mint Authority still enabled", "danger", "chain"))
        out.put(if (c.freezeRevoked) risk("Freeze Authority disabled", "info", "chain") else risk("Freeze Authority still enabled", "danger", "chain"))
        c.hostileExtension?.let { out.put(risk("Token-2022 extension can trap holders: $it", "danger", "chain")) }
        c.mutableExtension?.let { out.put(risk("Token-2022 extension authority still live: $it", "warn", "chain")) }
        if (c.transferFeeBps > 0 && c.hostileExtension == null) out.put(risk("Transfer fee ${c.transferFeeBps} bps", "warn", "chain"))
        return out
    }

    private fun flag(o: JSONObject?, key: String): Boolean {
        val v = o?.opt(key) ?: return false
        return when (v) {
            is JSONObject -> v.optString("status") == "1"
            is String -> v == "1"
            is Number -> v.toInt() == 1
            else -> false
        }
    }

    private fun anyMalicious(v: Any?): Boolean = when (v) {
        is JSONObject -> v.optString("malicious_address") == "1"
        is JSONArray -> (0 until v.length()).any { anyMalicious(v.opt(it)) }
        else -> false
    }

    private fun present(v: Any?): Boolean = when (v) {
        is JSONObject -> v.optString("address").isNotBlank()
        is JSONArray -> (0 until v.length()).any { present(v.opt(it)) }
        else -> false
    }

    /** Pure: GoPlus's fee rate (parts per ten thousand) on a Solana token, 0 when none. */
    internal fun goplusFeeBps9112(t: JSONObject): Int {
        val fee = t.optJSONObject("transfer_fee") ?: return 0
        return maxOf(fee.optJSONObject("current_fee_rate")?.optString("fee_rate")?.toDoubleOrNull()?.toInt() ?: 0,
            fee.optJSONObject("scheduled_fee_rate")?.optString("fee_rate")?.toDoubleOrNull()?.toInt() ?: 0)
    }

    /** Pure: the risk list GoPlus's answer [t] (one token's object) states. */
    fun goplusRisks9112(t: JSONObject): JSONArray {
        val out = JSONArray()
        if (flag(t, "mintable")) out.put(risk("Mint Authority still enabled", "danger", "GoPlus"))
        if (flag(t, "freezable")) out.put(risk("Freeze Authority still enabled", "danger", "GoPlus"))
        if (flag(t, "balance_mutable_authority")) out.put(risk("Balance mutable authority", "danger", "GoPlus"))
        if (flag(t, "closable")) out.put(risk("Closable mint", "danger", "GoPlus"))
        if (flag(t, "non_transferable")) out.put(risk("Non-transferable token", "danger", "GoPlus"))
        if (t.optString("default_account_state") == "2") out.put(risk("Default account state frozen", "danger", "GoPlus"))
        if (anyMalicious(t.opt("transfer_hook"))) out.put(risk("Malicious transfer hook", "danger", "GoPlus"))
        else if (present(t.opt("transfer_hook"))) out.put(risk("Transfer hook", "warn", "GoPlus"))
        if (anyMalicious(t.opt("creator"))) out.put(risk("Creator flagged malicious", "danger", "GoPlus"))
        if (flag(t, "transfer_fee_upgradable") || flag(t, "transfer_hook_upgradable")) out.put(risk("Transfer fee or hook can be changed", "warn", "GoPlus"))
        val bps = goplusFeeBps9112(t)
        if (bps > 0) out.put(risk("Transfer fee $bps bps", if (bps > 1_000) "danger" else "warn", "GoPlus"))
        if (flag(t, "metadata_mutable")) out.put(risk("Mutable metadata", "warn", "GoPlus"))
        return out
    }

    /** Pure: the report in RugCheck's shape (mint echo, score 0 so the findings cap it, the merged risk list). */
    fun report9112(mint: String, chain: Chain9112, goplus: JSONObject?): JSONObject {
        val risks = JSONArray()
        val seen = HashSet<String>()
        fun add(a: JSONArray) { for (i in 0 until a.length()) { val r = a.getJSONObject(i); if (seen.add(r.optString("name").lowercase())) risks.put(r) } }
        add(chainRisks9112(chain))
        if (goplus != null) add(goplusRisks9112(goplus))
        return JSONObject().put("mint", mint).put("score_normalised", 0).put("risks", risks)
            .put("source9112", if (goplus != null) "CHAIN+GOPLUS" else "CHAIN")
    }

    private val http by lazy {
        com.lifecyclebot.network.SharedHttpClient.builder()
            .connectTimeout(3, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).callTimeout(5, TimeUnit.SECONDS).build()
    }

    private fun count(k: String) { goplusOutcomes.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet() }

    /** GoPlus's object for [mint]: cached [GOPLUS_CACHE_MS_9112]; at most one ask every [GOPLUS_GAP_MS_9112]. */
    private fun goplus9112(mint: String, nowMs: Long): JSONObject? {
        goplusCache[mint]?.let { (o, at) -> if (nowMs - at in 0L until GOPLUS_CACHE_MS_9112) return o }
        if (nowMs < goplusDownUntilMs) { count("BACKOFF"); return null }
        synchronized(this) {
            if (nowMs - goplusLastAskMs < GOPLUS_GAP_MS_9112) { count("PACED"); return null }
            goplusLastAskMs = nowMs
        }
        return try {
            val req = okhttp3.Request.Builder().url("https://api.gopluslabs.io/api/v1/solana/token_security?contract_addresses=$mint")
                .header("Accept", "application/json").header("User-Agent", "AATE/1.0").build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string()
                if (resp.code == 429 || resp.code in 500..599) { goplusDownUntilMs = System.currentTimeMillis() + GOPLUS_BACKOFF_MS_9112; count("HTTP_${resp.code}"); return null }
                if (!resp.isSuccessful || body == null) { count("HTTP_${resp.code}"); return null }
                val j = JSONObject(body)
                val code = j.optInt("code", -1)
                if (code == 4029) { goplusDownUntilMs = System.currentTimeMillis() + GOPLUS_BACKOFF_MS_9112; count("RATE_LIMITED"); return null }
                val result = j.optJSONObject("result")
                val t = result?.optJSONObject(mint) ?: result?.keys()?.asSequence()?.firstOrNull()?.let { result.optJSONObject(it) }
                if (t == null || t.length() == 0) { count("NO_RESULT"); return null }
                count("OK")
                if (goplusCache.size > 2_000) goplusCache.entries.removeIf { nowMs - it.value.second > GOPLUS_CACHE_MS_9112 }
                goplusCache[mint] = t to nowMs
                t
            }
        } catch (_: Throwable) { count("TRANSPORT"); null }
    }

    /**
     * TokenSafetyChecker: RugCheck gave nothing. The report from the mint account and (for a live coin waiting on proof)
     * GoPlus, or null when the chain did not answer.
     */
    fun opinion9112(mint: String, liveWaiting: Boolean, nowMs: Long = System.currentTimeMillis()): JSONObject? {
        // V5.0.9729 — GoPlus is asked beside the chain, not after it
        val goplus9729 = if (liveWaiting) com.lifecyclebot.engine.truth.HedgedAsk9729.beside { goplus9112(mint, nowMs) } else null
        val proof = try { com.lifecyclebot.engine.truth.OnChainMintAuthorityProof7248.resolve(mint, liveGate8094 = liveWaiting) } catch (_: Throwable) { null }
        if (proof == null) { noChain.incrementAndGet(); return null }
        val chain = Chain9112(proof.mintAuthorityDisabled, proof.freezeAuthorityDisabled, proof.hostileExtension8123,
            proof.mutableExtension8136, proof.transferFeeBps8936)
        val gp = goplus9729?.invoke(GOPLUS_WAIT_MS_9729)
        val r = report9112(mint, chain, gp)
        formed.incrementAndGet()
        if (gp != null) withGoplus.incrementAndGet() else chainOnly.incrementAndGet()
        if ((RugcheckScore8399.findingCounts8471(r)?.first ?: 0) > 0) dangerSeen.incrementAndGet()
        try { PipelineHealthCollector.labelInc("SAFETY_OPINION_9112_" + r.optString("source9112")) } catch (_: Throwable) {}
        return r
    }

    fun statusLine9112(nowMs: Long = System.currentTimeMillis()): String =
        "safetyOpinion9112[formed=${formed.get()} chainAndGoplus=${withGoplus.get()} chainOnly=${chainOnly.get()} noChainAnswer=${noChain.get()} " +
            "withDangerFinding=${dangerSeen.get()} goplus{${goplusOutcomes.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }} " +
            "backoffS=${(goplusDownUntilMs - nowMs).coerceAtLeast(0L) / 1000}} rule=when RugCheck's report and summary give nothing, the safety report is the mint " +
            "account's own authorities and Token-2022 extensions plus GoPlus's Solana check (live coins waiting on proof), in RugCheck's shape; holders and LP keep their own rules]"

    internal fun resetForTest9112() {
        goplusCache.clear(); goplusLastAskMs = 0L; goplusDownUntilMs = 0L; formed.set(0L); withGoplus.set(0L); chainOnly.set(0L)
        noChain.set(0L); goplusOutcomes.clear(); dangerSeen.set(0L)
    }
}
