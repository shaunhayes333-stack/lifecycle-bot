package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.network.SharedHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9410 §THE_BUY_DOORS_UNANSWERED_HOLDER_READ_READS_THE_WHOLE_LIST — owner, 11 Dec 04:14: "address all of this now
 * properly". 03:43 report (5.0.9402, 8.6 min): the buy door asked the holder read 39 times and got no answer 20 times
 * (holderRead9401 resolved=19 unavailable=20) while its RPC calls succeeded 4,203 of 4,244 times; the door waited on
 * HOLDER_DISTRIBUTION_PENDING 72 times. The read sees only the 20 largest token accounts (getTokenLargestAccounts' cap), so a
 * coin whose largest accounts are pools, vaults or owners that could not be read shows fewer than ten holders and stays
 * UNKNOWN. When the buy door's own read is still unanswered, this reads EVERY token account of the coin from Helius
 * (getProgramAccountsV2 on the mint's own token program — Tokenkeg or Token-2022 — 1 credit a page; DAS getTokenAccounts
 * only if that call fails, accepted only when its index is within [KeylessRpc8359.STALE_SLOTS_8359] of the mint read's
 * slot), sums balances per owner, checks the total against the mint's supply read in the same pass (any difference stays
 * UNKNOWN, counted), then walks owners from the largest down with the same classifier as the capped read (burns and proven
 * venues excluded, every other owner a holder) until ten holders are counted. The exact top-ten figure goes into the same
 * per-coin cache, and every rule reads it unchanged: no threshold moves. Bounds: one read per coin per [MIN_GAP_MS_9410],
 * one thread, a queue of [QUEUE_9410] (newest kept, oldest dropped and counted), pages of [PAGE_LIMIT_9410], at most
 * [MAX_CALLS_9410] calls; a coin with more accounts than that stays UNKNOWN (tooManyHolders).
 */
object FullHolderRead9410 {
    private const val TOKENKEG_9410 = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
    private const val TOKEN_2022_9410 = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"
    internal const val MIN_GAP_MS_9410 = 30_000L
    internal const val PAGE_LIMIT_9410 = 2_500
    internal const val MAX_CALLS_9410 = 4
    private const val DAS_LIMIT_9410 = 1_000
    private const val DAS_MAX_CALLS_9410 = 4
    private const val QUEUE_9410 = 8

    private val http by lazy {
        SharedHttpClient.builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS).build()
    }

    private val lastAsk = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val counts = ConcurrentHashMap<String, AtomicLong>()
    private val waits = java.util.concurrent.ConcurrentLinkedDeque<Long>()
    private fun inc(key: String, by: Long = 1L) { counts.getOrPut(key) { AtomicLong() }.addAndGet(by) }

    private class Job9410(val mint: String, val body: () -> Unit) : Runnable { override fun run() = body() }

    private fun priority9882(mint: String): Boolean = try {
        com.lifecyclebot.engine.SafetyProofPriority8310.sinceDeferred9409(mint, System.currentTimeMillis())?.let { it in 0L..120_000L } == true ||
            AdmissionProspect8136.isActive8136(mint, System.currentTimeMillis())
    } catch (_: Throwable) { false }

    private val queue9882 = HolderReadQueue9882(QUEUE_9410,
        { (it as? Job9410)?.let { job -> priority9882(job.mint) } == true },
        { old -> (old as? Job9410)?.let { inFlight.remove(it.mint); lastAsk.remove(it.mint); inc("droppedOldest") } })

    private val pool by lazy {
        java.util.concurrent.ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, queue9882,
            java.util.concurrent.ThreadFactory { r -> Thread(r, "holder-full-9410").apply { isDaemon = true } })
            .also { com.lifecyclebot.util.IdleThreads9728.release(it) }
    }

    /** Pure: may [mint] be read now, its last full read having been asked at [lastAskMs]? */
    internal fun due9410(lastAskMs: Long?, nowMs: Long): Boolean = lastAskMs == null || nowMs - lastAskMs !in 0L until MIN_GAP_MS_9410

    /** The buy door's holder read came back unanswered for [mint]: read the coin's whole holder list once (bounded). */
    fun ask9410(mint: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        if (mint in inFlight) {
            if (priority9882(mint)) queue9882.promote { (it as? Job9410)?.mint == mint }
            return
        }
        if (!due9410(lastAsk[mint], nowMs)) { inc("recentlyRead"); return }
        if (!inFlight.add(mint)) return
        if (lastAsk.size > 2_000) lastAsk.entries.removeIf { nowMs - it.value !in 0L until MIN_GAP_MS_9410 }
        lastAsk[mint] = nowMs
        inc("asked")
        val job = Job9410(mint) {
            val at = System.currentTimeMillis()
            try {
                // A fresh short read can finish while this fallback is queued.
                if (OnChainHolderConcentration7379.peek8522(mint, 120_000L, at) == null) run9410(mint)
                else inc("alreadyResolved")
            } catch (_: Throwable) { inc("threw") } finally {
                inFlight.remove(mint)
                waits.addLast(System.currentTimeMillis() - at)
                while (waits.size > 300) waits.pollFirst()
            }
        }
        try { pool.execute(job) } catch (_: java.util.concurrent.RejectedExecutionException) {
            if (pool.isShutdown || !queue9882.deferLive(job)) {
                lastAsk.remove(mint, nowMs)
                inFlight.remove(mint)
                inc("droppedOldest")
            }
        }
    }

    private fun run9410(mint: String) {
        val url = try { com.lifecyclebot.engine.RuntimeProviderAuthority6685.configuredHeliusRpc() } catch (_: Throwable) { "" }
        if (url.isBlank()) { inc("noHelius"); return }
        val mintRead = mintRead9410(url, mint) ?: run { inc("mintUnread"); return }
        val program = mintRead.program
        if (program != TOKENKEG_9410 && program != TOKEN_2022_9410) { inc("notTokenProgram"); return }
        val v2 = programAccounts9410(url, mint, program)
        if (v2 is Pages9410.TooMany) return   // more accounts than the cap: stays UNKNOWN (counted), DAS would be no smaller
        val balances = (v2 as? Pages9410.Read)?.rows ?: das9410(url, mint, mintRead.slot) ?: return
        val total = balances.fold(BigInteger.ZERO) { a, b -> a.add(b.second) }
        if (total != mintRead.supply) { inc("sumMismatch"); return }
        val byOwner = sumByOwner9410(balances)
        val verdict = OnChainHolderConcentration7379.fullVerdict9410(mintRead.supply, byOwner) ?: run { inc("noWalletHolders"); return }
        OnChainHolderConcentration7379.accept9410(mint, verdict, mintRead.readAtMs) ?: run { inc("notDecisive"); return }
        inc("resolved")
        try { PipelineHealthCollector.labelInc("ONCHAIN_HOLDER_FULL_LIST_RESOLVED_9410") } catch (_: Throwable) {}
        CandidateAdmission8136.evidenceArrived8252(mint, setOf("holders"), System.currentTimeMillis())
        ProofLanded9409.landed9409(mint)
    }

    internal data class MintRead9410(val program: String, val supply: BigInteger, val slot: Long, val readAtMs: Long)

    /** The mint's owning token program and its exact supply (u64 at byte 36 of the base mint layout, both programs). */
    private fun mintRead9410(url: String, mint: String): MintRead9410? {
        val params = JSONArray().put(mint).put(JSONObject().put("encoding", "base64")
            .put("dataSlice", JSONObject().put("offset", 36).put("length", 8)))
        val result = call9410(url, "getAccountInfo", params.toString()) ?: return null
        return parseMint9410(result, System.currentTimeMillis())
    }

    /** Pure: a getAccountInfo result (dataSlice 36..44) -> program, supply, slot. */
    internal fun parseMint9410(result: JSONObject, readAtMs: Long): MintRead9410? {
        val value = result.optJSONObject("value") ?: return null
        val program = value.optString("owner", "")
        val raw = decode9410(value.optJSONArray("data")?.optString(0, "")) ?: return null
        if (raw.size != 8 || program.isBlank()) return null
        val supply = u64le9410(raw, 0)
        if (supply.signum() <= 0) return null
        return MintRead9410(program, supply, result.optJSONObject("context")?.optLong("slot", 0L) ?: 0L, readAtMs)
    }

    internal sealed class Pages9410 {
        class Read(val rows: List<Pair<String, BigInteger>>) : Pages9410()
        object Failed : Pages9410()
        object TooMany : Pages9410()
    }

    /** Every token account of [mint] under [program], as (owner, raw amount). */
    private fun programAccounts9410(url: String, mint: String, program: String): Pages9410 {
        val out = ArrayList<Pair<String, BigInteger>>()
        var key: String? = null
        var calls = 0
        while (true) {
            if (calls >= MAX_CALLS_9410) { inc("tooManyHolders"); return Pages9410.TooMany }
            val filters = JSONArray().put(JSONObject().put("memcmp", JSONObject().put("offset", 0).put("bytes", mint)))
            if (program == TOKENKEG_9410) filters.put(JSONObject().put("dataSize", 165))   // Token-2022 accounts carry extensions: size varies
            val cfg = JSONObject().put("encoding", "base64").put("withContext", true).put("limit", PAGE_LIMIT_9410)
                .put("dataSlice", JSONObject().put("offset", 32).put("length", 40)).put("filters", filters)
            if (key != null) cfg.put("paginationKey", key)
            calls++
            inc("pages")
            val result = call9410(url, "getProgramAccountsV2", JSONArray().put(program).put(cfg).toString())
                ?: run { inc("v2Failed"); return Pages9410.Failed }
            val page = parsePage9410(result) ?: run { inc("v2Malformed"); return Pages9410.Failed }
            out.addAll(page.first)
            key = page.second ?: break   // null only on an empty page: the end
        }
        inc("v2Read")
        return Pages9410.Read(out)
    }

    /** Pure: a getProgramAccountsV2 result (withContext, dataSlice 32..72) -> (owner, amount) rows and the next key. */
    internal fun parsePage9410(result: JSONObject): Pair<List<Pair<String, BigInteger>>, String?>? {
        val value = result.optJSONObject("value") ?: result
        val accounts = value.optJSONArray("accounts") ?: return null
        val rows = ArrayList<Pair<String, BigInteger>>(accounts.length())
        for (i in 0 until accounts.length()) {
            val data = accounts.optJSONObject(i)?.optJSONObject("account")?.optJSONArray("data") ?: return null
            val raw = decode9410(data.optString(0, "")) ?: return null
            if (raw.size != 40) return null
            val owner = try { AddressText9729.at(raw, 0) } catch (_: Throwable) { return null }
            rows.add(owner to u64le9410(raw, 32))
        }
        val next = if (value.isNull("paginationKey")) null else value.optString("paginationKey", "").ifBlank { null }
        return rows to next
    }

    /** DAS getTokenAccounts (object params), used only when getProgramAccountsV2 failed. */
    private fun das9410(url: String, mint: String, mintSlot: Long): List<Pair<String, BigInteger>>? {
        val out = ArrayList<Pair<String, BigInteger>>()
        var page = 1
        while (true) {
            if (page > DAS_MAX_CALLS_9410) { inc("tooManyHolders"); return null }
            inc("dasPages")
            val params = JSONObject().put("mint", mint).put("limit", DAS_LIMIT_9410).put("page", page)
                .put("options", JSONObject().put("showZeroBalance", false))
            val result = call9410(url, "getTokenAccounts", params.toString()) ?: run { inc("dasFailed"); return null }
            val indexed = result.optLong("last_indexed_slot", 0L)
            if (com.lifecyclebot.network.KeylessRpc8359.staleSlot8359(indexed, mintSlot) || indexed <= 0L) { inc("dasStale"); return null }
            val rows = parseDas9410(result) ?: run { inc("dasMalformed"); return null }
            if (rows.isEmpty()) break
            out.addAll(rows)
            page++
        }
        inc("dasRead")
        return out
    }

    /** Pure: a DAS getTokenAccounts result -> (owner, amount) rows. */
    internal fun parseDas9410(result: JSONObject): List<Pair<String, BigInteger>>? {
        val arr = result.optJSONArray("token_accounts") ?: return null
        val rows = ArrayList<Pair<String, BigInteger>>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: return null
            val owner = o.optString("owner", "")
            if (owner.isBlank()) return null
            val amount = when (val a = o.opt("amount")) {
                is Int -> BigInteger.valueOf(a.toLong())
                is Long -> BigInteger.valueOf(a)
                is BigInteger -> a
                is String -> a.toBigIntegerOrNull()
                else -> null
            } ?: return null
            rows.add(owner to amount)
        }
        return rows
    }

    /** Pure: balances summed per owner, zero balances dropped. */
    internal fun sumByOwner9410(rows: List<Pair<String, BigInteger>>): Map<String, BigInteger> {
        val out = HashMap<String, BigInteger>()
        for ((owner, amount) in rows) if (amount.signum() > 0) out[owner] = (out[owner] ?: BigInteger.ZERO).add(amount)
        return out
    }

    /** Pure: unsigned 64-bit little-endian at [at]. */
    internal fun u64le9410(b: ByteArray, at: Int): BigInteger {
        val be = ByteArray(8) { b[at + 7 - it] }
        return BigInteger(1, be)
    }

    private fun decode9410(s: String?): ByteArray? =
        if (s.isNullOrEmpty()) null else try { java.util.Base64.getDecoder().decode(s) } catch (_: Throwable) { null }

    /** Helius only (DAS and getProgramAccountsV2 are not served by the public nodes); null on any failure. */
    private fun call9410(url: String, method: String, paramsJson: String): JSONObject? {
        val body = """{"jsonrpc":"2.0","id":"9410","method":"$method","params":$paramsJson}"""
        val req = Request.Builder().url(url).post(body.toRequestBody("application/json".toMediaType()))
            .tag(com.lifecyclebot.network.DataBudget9369.DoorRead9425::class.java, com.lifecyclebot.network.DataBudget9369.DoorRead9425)   // V5.0.9425 — a trading read
            .build()
        return try {
            com.lifecyclebot.engine.HealthAwareHttp.execute(http, req, host = "helius").use { r ->
                // V5.0.9425 — our own refusal (lockout, circuit, budget) is counted apart from Helius answering an error
                if (!r.isSuccessful && com.lifecyclebot.network.HostCircuitInterceptor.isSyntheticBlock(r)) { inc("ownBlock${r.code}"); return@use null }
                if (!r.isSuccessful) { inc("http${r.code}"); return@use null }
                val j = JSONObject(r.body?.string().orEmpty())
                if (j.optJSONObject("error") != null) { inc("rpcError_${method}_${j.optJSONObject("error")?.optInt("code", -1)}"); return@use null }
                j.optJSONObject("result")
            }
        } catch (_: Throwable) { inc("callFailed"); null }
    }

    fun line9410(): String {
        val w = waits.toList()
        return "fullHolders9410{" + counts.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}=${it.value.get()}" } +
            " ms p50=${OnChainHolderConcentration7379.quantile9401(w, 0.5)} p90=${OnChainHolderConcentration7379.quantile9401(w, 0.9)}}"
    }
}
