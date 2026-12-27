package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ApiBackoff
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.HealthAwareHttp
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.RuntimeProviderAuthority6685
import com.lifecyclebot.network.SharedHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * V5.0.7379 — top-10 holder concentration read from chain, for when rugcheck has none.
 *
 * Holder data came from Birdeye (key dead, 401) and rugcheck's topHolders.top10Pct,
 * which fresh launches often lack. The pre-trade gate then carried
 * HOLDER_DATA_UNKNOWN / HOLDER_DISTRIBUTION_PENDING on nearly every fresh meme.
 *
 * getTokenLargestAccounts + getTokenSupply answer this on any Solana RPC, free. The
 * catch is that the largest token accounts of a fresh token are its pump.fun bonding
 * curve or its pool vaults, and counting them would read 80%+ and hard-block every
 * launch. Those accounts are owned by program-derived addresses, which by
 * construction are NOT points on the ed25519 curve; a person's wallet always is. So
 * only token accounts whose owner is on-curve are counted, summed per owner, top 10
 * of those as a percentage of supply — the same quantity rugcheck's top10Pct reports.
 *
 * Null when the chain could not be read; the caller keeps its "unknown" path.
 *
 * V5.0.8418 — off-curve is not proof of a pool: only known venue / burn owners are excluded, every other
 * program-owned balance counts, and incomplete account evidence is UNKNOWN (see [verdict8418]).
 */
object OnChainHolderConcentration7379 {

    private val http by lazy {
        SharedHttpClient.builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    data class Observation8522(val pct: Double, val observedAtMs: Long, val top1UnnamedPct: Double = Double.NaN)
    private val cache = ConcurrentHashMap<String, Observation8522>()
    private val missAt = ConcurrentHashMap<String, HolderMiss>()
    private const val TTL_MS = 10 * 60_000L
    private const val SUPPLY_FRESH_MS_9727 = 120_000L
    private const val CLOCK_SLACK_MS_9727 = 5_000L
    private const val MISS_RETRY_MS = 15_000L   // a buy's 3 deferrals in 5 min each get a fresh read (was 60 s: one read for all three)

    // A reused empty list can predate a new trade. Its lookup time must not start
    // another 15 seconds of silence after the original list has aged past the retry gap.
    internal class HolderMiss(val startedMs: Long) {
        private var cachedEmptyMs: Long? = null

        fun noteEmptyList(prior: Pair<JSONObject, Long>?, response: JSONObject) {
            if (prior?.first === response) cachedEmptyMs = prior.second
        }

        fun changedSinceEmpty(mint: String, nowMs: Long): Boolean {
            val listMs = cachedEmptyMs ?: return false
            if (listMs !in 1L..startedMs || nowMs - listMs < MISS_RETRY_MS) return false
            val traded = TradeTape8100.lastExecutedAt9727(mint) ?: return false
            return traded > listMs && traded <= nowMs
        }
    }

    internal fun usable8522(observation: Observation8522, nowMs: Long, maxAgeMs: Long): Boolean =
        observation.pct.isFinite() && observation.pct in 0.0..100.0 && observation.observedAtMs > 0L &&
            nowMs - observation.observedAtMs in 0L..minOf(TTL_MS, maxAgeMs.coerceAtLeast(0L))

    /** V5.0.9727 — an informational caller is told what is known; it never asks the chain (the safety check does, for the same coin). */
    fun top10Pct(mint: String): Double? = peek8522(mint, TTL_MS)?.pct

    fun peek8522(mint: String, maxAgeMs: Long, nowMs: Long = System.currentTimeMillis()): Observation8522? =
        cache[mint]?.takeIf { usable8522(it, nowMs, maxAgeMs) }

    private val pending = ConcurrentHashMap.newKeySet<String>()

    // ── V5.0.9401 §THE_HOLDER_READ_ANSWERS_THE_NEWEST_COIN_FIRST ──────────────────────────────────────────────────────
    // 01:07 report (5.0.9393): HOLDER_DISTRIBUTION_PENDING=324 and HOLDER_DATA_UNKNOWN=324 — the buy door's largest
    // deferral (DEFER_SAFETY_PROOF) waited on this read. The read ran on 2 threads behind a first-in-first-out queue of 32;
    // a full queue dropped the NEW request silently (RejectedExecution, uncounted), so a coin seen seconds ago waited behind
    // coins whose tickets had already expired, and the report could not say how long any read took or how many were lost.
    // Now 4 threads (each read is three to four RPC round trips, I/O bound) take the NEWEST request first; a full queue
    // (64) drops its OLDEST request, counted, and that coin is asked again on its next look. The report line
    // holderRead9401 shows asks, cache hits, queue drops, resolved / unavailable, and the request -> answer wait (p50 / p90).
    private const val THREADS_9401 = 4
    private const val QUEUE_9401 = 64
    private val asked9401 = java.util.concurrent.atomic.AtomicLong(0L)
    private val cached9401 = java.util.concurrent.atomic.AtomicLong(0L)
    private val dropped9401 = java.util.concurrent.atomic.AtomicLong(0L)
    private val resolved9401 = java.util.concurrent.atomic.AtomicLong(0L)
    private val refreshedAfterTrade = java.util.concurrent.atomic.AtomicLong()
    private val unavailable9401 = java.util.concurrent.atomic.AtomicLong(0L)
    private val waits9401 = java.util.concurrent.ConcurrentLinkedDeque<Long>()

    private class Job9401(val mint: String, val askedAtMs: Long, val body: () -> Unit) : Runnable { override fun run() = body() }

    /** Newest first: a new request goes to the head; when full, the oldest (the tail) is dropped and released. */
    private class NewestFirst9401(cap: Int) : java.util.concurrent.LinkedBlockingDeque<Runnable>(cap) {
        override fun offer(e: Runnable): Boolean {
            while (!offerFirst(e)) {
                val old = pollLast() ?: return false
                dropped9401.incrementAndGet()
                (old as? Job9401)?.let { pending.remove(it.mint) }
            }
            return true
        }
    }

    private val refresh by lazy {
        java.util.concurrent.ThreadPoolExecutor(THREADS_9401, THREADS_9401, 0L, java.util.concurrent.TimeUnit.SECONDS,
            NewestFirst9401(QUEUE_9401), java.util.concurrent.ThreadFactory { job ->
                Thread(job, "holder-proof").apply { isDaemon = true }
            }).also { com.lifecyclebot.util.IdleThreads9728.release(it) }
    }

    /** Pure: the [q] quantile of [xs] (ms), or -1 when empty. */
    internal fun quantile9401(xs: List<Long>, q: Double): Long =
        if (xs.isEmpty()) -1L else xs.sorted()[((xs.size - 1) * q.coerceIn(0.0, 1.0)).toInt()]

    // V5.0.9403 §EVERY_UNANSWERED_HOLDER_READ_SAYS_WHY — 03:43 report (5.0.9402, 8.6 min): holderRead9401 asked=39 resolved=19
    // unavailable=20 (p50 1.2 s) while the buy door waited on HOLDER_DISTRIBUTION_PENDING 72 times. Which step failed — the supply
    // read, the largest-accounts read (the public RPCs' heaviest call), the owner read, or an incomplete list that did not decide —
    // was not recorded. Each unanswered read now counts its step (measurement only; the rule and its thresholds are unchanged).
    private val misses9403 = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private fun miss9403(step: String): Verdict8418? {
        misses9403.getOrPut(step) { java.util.concurrent.atomic.AtomicLong() }.incrementAndGet()
        return null
    }

    fun statusLine9401(): String {
        val w = waits9401.toList()
        return "holderRead9401{asked=${asked9401.get()} cached=${cached9401.get()} queueDroppedOldest=${dropped9401.get()} " +
            "resolved=${resolved9401.get()} unavailable=${unavailable9401.get()} pending=${pending.size} " +
            "waitMs p50=${quantile9401(w, 0.5)} p90=${quantile9401(w, 0.9)} n=${w.size} " +
            "freshAfterTrade=${refreshedAfterTrade.get()} unansweredBy9403{" + misses9403.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}=${it.value.get()}" } + "} " +
            "lastUnknown9410[" + unknownRing9410.toList().takeLast(12).joinToString("; ") + "]} " + HolderMemory9727.statusLine()
    }

    fun requestFresh(mint: String, ageMs: Long) {
        if (mint.isBlank()) return
        if (peek8522(mint, ageMs) != null) { cached9401.incrementAndGet(); return }
        if (!pending.add(mint)) return
        asked9401.incrementAndGet()
        val at = System.currentTimeMillis()
        try {
            refresh.execute(Job9401(mint, at) {
                try {
                    val got = observation8522(mint, ageMs, fresh9410 = true)   // V5.0.9410 — the door reads a fresh list, not the 60-s cached one
                    if (got != null) {
                        resolved9401.incrementAndGet()
                        CandidateAdmission8136.evidenceArrived8252(mint, setOf("holders"), System.currentTimeMillis())
                        ProofLanded9409.landed9409(mint)   // V5.0.9409 — the holder proof landed: re-run a coin deferred on it
                    } else {
                        unavailable9401.incrementAndGet()
                        if (!HolderMemory9727.empty(mint, System.currentTimeMillis())) FullHolderRead9410.ask9410(mint)   // V5.0.9410 — still unanswered: read the coin's whole holder list once
                    }
                    waits9401.addLast(System.currentTimeMillis() - at)
                    while (waits9401.size > 500) waits9401.pollFirst()
                } finally { pending.remove(mint) }
            })
        } catch (_: java.util.concurrent.RejectedExecutionException) { pending.remove(mint); dropped9401.incrementAndGet() }
    }

    fun observation8522(mint: String, maxAgeMs: Long = TTL_MS, fresh9410: Boolean = false): Observation8522? {
        if (mint.isBlank()) return null
        val now = System.currentTimeMillis()
        cache[mint]?.let { if (usable8522(it, now, maxAgeMs)) return it }
        if (HolderMemory9727.empty(mint, now)) return null   // V5.0.9727 — nobody holds it and nobody has traded it since: still so
        // V5.0.9727 — one read a coin at a time: a second caller takes the answer of the read already on the wire
        val mine = java.util.concurrent.FutureTask { read9727(mint, maxAgeMs, fresh9410) }
        val running = reading9727.putIfAbsent(mint, mine)
        if (running != null) {
            HolderMemory9727.noteJoined()
            val joined = try { running.get(20, TimeUnit.SECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return null } catch (_: Exception) { return null }
            if (joined != null) return joined.takeIf { usable8522(it, System.currentTimeMillis(), maxAgeMs) }
            // Only a completed cache read invalidated by a later trade can hand off
            // to the waiting proof worker. Never start a second call on timeout.
            if (!fresh9410 || missAt[mint]?.changedSinceEmpty(mint, System.currentTimeMillis()) != true) return null
            if (!reading9727.replace(mint, running, mine) && reading9727.putIfAbsent(mint, mine) != null) return null
        }
        return try { mine.run(); mine.get() } catch (_: java.util.concurrent.ExecutionException) { null } finally { reading9727.remove(mint, mine) }
    }

    private val reading9727 = ConcurrentHashMap<String, java.util.concurrent.FutureTask<Observation8522?>>()

    private fun read9727(mint: String, maxAgeMs: Long, fresh9410: Boolean): Observation8522? {
        val now = System.currentTimeMillis()
        cache[mint]?.let { if (usable8522(it, now, maxAgeMs)) return it }
        missAt[mint]?.let { prior ->
            if (now - prior.startedMs in 0L until MISS_RETRY_MS) {
                if (!fresh9410 || !prior.changedSinceEmpty(mint, now)) {
                    if (fresh9410) miss9403("doorRecentMiss")
                    return null
                }
                refreshedAfterTrade.incrementAndGet()
            }
        }
        val attempt = HolderMiss(now)
        val verdict = try { compute(mint, fresh9410, attempt) } catch (_: Throwable) { miss9403("threw") }   // V5.0.9410 — counted
        val pct = decisive8418(verdict)
        if (pct == null && verdict != null) miss9403(if (verdict.complete) "undecided" else "incompleteNotDecisive")   // V5.0.9403
        if (pct == null) {
            if (missAt.size > 5_000) missAt.clear()
            missAt[mint] = attempt
            try { PipelineHealthCollector.labelInc("ONCHAIN_HOLDER_CONCENTRATION_UNAVAILABLE_7379") } catch (_: Throwable) {}
            return null
        }
        if (cache.size > 5_000) cache.clear()
        // V5.0.9410 — stamped with when its account list was received, so a door's 120-s window is 120 s of real age
        val observation = Observation8522(pct, verdict?.listAtMs9410?.takeIf { it in 1L..now } ?: now, verdict?.takeIf { it.complete }?.top1UnnamedPct ?: Double.NaN)
        cache.merge(mint, observation) { old, new -> if (new.observedAtMs >= old.observedAtMs) new else old }
        try { PipelineHealthCollector.labelInc("ONCHAIN_HOLDER_CONCENTRATION_RESOLVED_7379") } catch (_: Throwable) {}
        return observation
    }

    private fun compute(mint: String, fresh9410: Boolean, attempt: HolderMiss): Verdict8418? {
        // V5.0.9727 — the mint's own supply, read by any part of the app inside the caller's window, is not read again
        val supplyRaw = HolderMemory9727.supply(mint, System.currentTimeMillis(), if (fresh9410) SUPPLY_FRESH_MS_9727 else TTL_MS)
            ?: rpc("getTokenSupply", JSONArray().put(mint), cached = !fresh9410)
                ?.also { if (fresh9410) MintSupply8418.accept8418(MintSupply8418.fromTokenSupplyResult8418(mint, it, System.currentTimeMillis())) }
                ?.optJSONObject("value")?.optString("amount", "")
                ?.toBigIntegerOrNull()?.takeIf { it.signum() > 0 } ?: return miss9403("supply")
        val listNow = System.currentTimeMillis()
        val prior = if (fresh9410) null else com.lifecyclebot.network.KeylessRpc8359.largestCache8359.getAt8418(mint, listNow)
        val listAsked9727 = (prior?.second ?: listNow) - CLOCK_SLACK_MS_9727   // a trade the list may not show counts as later
        val response = rpc("getTokenLargestAccounts", JSONArray().put(mint), cached = !fresh9410)
        val largest = response?.optJSONArray("value") ?: return miss9403("largest")
        val listAt9410 = listAt9410(mint, fresh9410)
        if (largest.length() == 0) return miss9403("largestEmpty")
        // V5.0.8418 — a row the RPC returned but that cannot be read is missing evidence, not a holder of nothing.
        var malformed8418 = 0
        val accounts = (0 until largest.length()).mapNotNull { i ->
            val o = largest.optJSONObject(i) ?: run { malformed8418++; return@mapNotNull null }
            val addr = o.optString("address", "")
            val amt = o.optString("amount", "").toBigIntegerOrNull() ?: run { malformed8418++; return@mapNotNull null }
            if (addr.isBlank()) { malformed8418++; null } else if (amt.signum() <= 0) null else addr to amt
        }
        if (accounts.isEmpty()) return miss9403("noAccounts")
        // V5.0.9727 — a token account keeps its owner: only accounts not seen before are read
        val ownerOf9727 = HolderMemory9727.owners(accounts.map { it.first }, System.currentTimeMillis()) { unseen ->
            rpc("getMultipleAccounts", JSONArray().put(JSONArray(unseen)).put(JSONObject().put("encoding", "jsonParsed")))
                ?.optJSONArray("value")?.let { infos ->
                    unseen.indices.associate { i ->
                        unseen[i] to infos.optJSONObject(i)?.optJSONObject("data")?.optJSONObject("parsed")
                            ?.optJSONObject("info")?.optString("owner", "").orEmpty()
                    }
                }
        } ?: return miss9403("owners")
        val owners = accounts.map { ownerOf9727[it.first].orEmpty() }
        val programs = ownerPrograms8418(owners.filter { it.isNotBlank() && it !in BURN_OWNERS_8418 && it !in VENUE_AUTHORITIES_8418 && !isOnCurve(it) }.distinct())
        val rows = accounts.indices.map { i ->
            val owner = owners[i]
            val read = programs.containsKey(owner)
            Row8418(owner, accounts[i].second, classify8418(owner, programs[owner], read))
        } + List(malformed8418) { Row8418("", BigInteger.ZERO, Holder8418.OWNER_UNREAD) }
        val verdict = verdict8418(supplyRaw, rows, listTruncated = largest.length() >= LARGEST_ACCOUNTS_CAP_8418)
            ?: return miss9403("noWalletHolders").also {
                // V5.0.9727 — a whole list of venues and burned tokens, every owner read: nobody holds this coin
                if (largest.length() < LARGEST_ACCOUNTS_CAP_8418 && rows.none { it.kind == Holder8418.OWNER_UNREAD }) {
                    HolderMemory9727.noteEmpty(mint, listAsked9727)
                    attempt.noteEmptyList(prior, response)
                }
                unknown9410(mint, "noWalletHolders", null, rows.size) }   // V5.0.9405 — every listed account a venue, burn or unread owner
        val pct = decisive8418(verdict)
        if (pct == null) unknown9410(mint, unknownWhy9410(verdict, missingAccounts9410 = owners.count { it.isBlank() }), verdict, rows.size)
        try {
            ForensicLogger.lifecycle(
                "ONCHAIN_HOLDER_CONCENTRATION_7379",
                "mint=${mint.take(10)} top10Pct=${verdict?.let { "%.1f".format(it.pct) } ?: "-"} holders=${verdict?.holders ?: 0} " +
                    "unclassifiedProgramCounted=${verdict?.unclassified ?: 0} venueExcluded=${verdict?.venueExcluded ?: 0} " +
                    "ownerUnread=${verdict?.unread ?: 0} complete=${verdict?.complete ?: false} verdict=${if (pct == null) "UNKNOWN" else "RESOLVED"}",
            )
        } catch (_: Throwable) {}
        if (verdict != null && pct == null) try { PipelineHealthCollector.labelInc("ONCHAIN_HOLDER_EVIDENCE_INCOMPLETE_UNKNOWN_8418") } catch (_: Throwable) {}
        return verdict.copy(listAtMs9410 = listAt9410)
    }

    // ── V5.0.9410 §EVERY_UNKNOWN_HOLDER_VERDICT_NAMES_ITS_CASE_AND_COIN ─────────────────────────────────────────────────
    // An incomplete list that did not decide was one count (incompleteNotDecisive). Now each UNKNOWN verdict names its case —
    // a listed token account that no longer exists (sold and closed since the list), an owner whose program could not be
    // read, or a capped list with fewer than ten holders — and the last [UNKNOWN_RING_9410] coins are kept with their rows,
    // so the report can be read coin by coin. Measurement only.
    private const val UNKNOWN_RING_9410 = 50
    private val unknownRing9410 = java.util.concurrent.ConcurrentLinkedDeque<String>()

    /** Pure: why an UNKNOWN verdict stayed unknown. */
    internal fun unknownWhy9410(v: Verdict8418, missingAccounts9410: Int): String = when {
        v.unread > 0 && missingAccounts9410 > 0 -> "accountMissing"
        v.unread > 0 -> "programUnread"
        !v.complete -> "cappedFewOwners"
        else -> "undecided"
    }

    private fun unknown9410(mint: String, why: String, v: Verdict8418?, rows: Int) {
        miss9403("incompleteWhy.$why")
        unknownRing9410.addLast("${mint.take(6)}:$why rows=$rows" + (v?.let {
            " holders=${it.holders} venue=${it.venueExcluded} unread=${it.unread} pct=${"%.1f".format(it.pct)} upper=${"%.1f".format(it.upperPct)}"
        } ?: ""))
        while (unknownRing9410.size > UNKNOWN_RING_9410) unknownRing9410.pollFirst()
    }

    /** When the largest-accounts list was received: the shared cache's stamp when it came from there, else now. */
    private fun listAt9410(mint: String, fresh: Boolean): Long {
        val now = System.currentTimeMillis()
        if (fresh) return now
        return com.lifecyclebot.network.KeylessRpc8359.largestCache8359.getAt8418(mint, now)?.second ?: now
    }

    // ── V5.0.9410 — the full holder list (FullHolderRead9410) answers with the same classifier and the same cache ──
    /**
     * [byOwner]: every owner's summed balance from the coin's complete account list. Walks owners from the largest down,
     * classifying exactly as the capped read does, until ten holders are counted (every later owner holds no more than the
     * tenth). The list is complete, so the verdict is complete unless an owner's program could not be read.
     */
    internal fun fullVerdict9410(supplyRaw: BigInteger, byOwner: Map<String, BigInteger>): Verdict8418? {
        val sorted = byOwner.entries.sortedByDescending { it.value }
        val rows = ArrayList<Row8418>()
        var holders = 0
        var i = 0
        while (i < sorted.size && holders < 10) {
            val chunk = sorted.subList(i, minOf(sorted.size, i + 50))
            val needRead = chunk.map { it.key }.filter { it !in BURN_OWNERS_8418 && it !in VENUE_AUTHORITIES_8418 && !isOnCurve(it) }
            val programs = ownerPrograms8418(needRead)
            for (e in chunk) {
                if (holders >= 10) break
                val kind = classify8418(e.key, programs[e.key], programs.containsKey(e.key))
                rows.add(Row8418(e.key, e.value, kind))
                if (kind == Holder8418.WALLET || kind == Holder8418.UNCLASSIFIED_PROGRAM) holders++
            }
            i += chunk.size
        }
        return verdict8418(supplyRaw, rows, listTruncated = false)
    }

    /** The full list's verdict into the per-coin cache (only a decisive figure); the coin's miss memory is cleared. */
    internal fun accept9410(mint: String, verdict: Verdict8418, observedAtMs: Long): Observation8522? {
        val pct = decisive8418(verdict) ?: return null
        val now = System.currentTimeMillis()
        if (cache.size > 5_000) cache.clear()
        val observation = Observation8522(pct, observedAtMs.takeIf { it in 1L..now } ?: now, verdict.takeIf { it.complete }?.top1UnnamedPct ?: Double.NaN)
        cache.merge(mint, observation) { old, new -> if (new.observedAtMs >= old.observedAtMs) new else old }
        missAt.remove(mint)
        return observation
    }

    // ── V5.0.8418 §PROGRAM_OWNED_IS_NOT_AUTOMATICALLY_A_POOL ──────────────────
    //
    // 7379 dropped every off-curve owner as "a pool or curve". An off-curve owner is any program's PDA: a team lock, a
    // vesting or multisig vault, a deployer's own program — supply one party controls. Only owners proven to be a known
    // venue (a launch curve or AMM pool: its PDA is owned by that venue's program, or it is the venue's fixed vault
    // authority) or a burn address are excluded; every other program-owned balance is counted as a holder. A row whose
    // owner (or owner's program) could not be read, or a truncated largest-accounts list that does not reach ten
    // holders, makes the figure a lower bound: it is reported only when that lower bound alone is already decisive
    // (> [LOWER_BOUND_DECISIVE_PCT_8418], the hard-block line); otherwise the verdict is UNKNOWN, never clean.

    enum class Holder8418 { WALLET, VENUE, BURN, UNCLASSIFIED_PROGRAM, OWNER_UNREAD }
    data class Row8418(val owner: String, val amount: BigInteger, val kind: Holder8418)
    data class Verdict8418(
        val pct: Double, val complete: Boolean, val holders: Int,
        val venueExcluded: Int, val unclassified: Int, val unread: Int, val top1UnnamedPct: Double = Double.NaN,
        /** V5.0.9387 — the most the top ten can hold on this evidence (unread rows counted as holders, unseen slots at the list's floor). */
        val upperPct: Double = Double.NaN,
        /** V5.0.9410 — when the account list behind this verdict was received (0 = not stamped: the compute time is used). */
        val listAtMs9410: Long = 0L,
    )

    /** getTokenLargestAccounts returns at most this many rows; a full list may have holders beyond it. */
    private const val LARGEST_ACCOUNTS_CAP_8418 = 20
    const val LOWER_BOUND_DECISIVE_PCT_8418 = 80.0

    // Sources (checked V5.0.8418): Raydium ids — raydium-io/raydium-sdk-V2 src/common/programId.ts (AMM_V4, CLMM_PROGRAM_ID,
    // CREATE_CPMM_POOL_PROGRAM, LAUNCHPAD_PROGRAM) and raydium-io/raydium-clmm programs/amm/src/lib.rs declare_id; Meteora
    // DLMM — MeteoraAg/dlmm-sdk idls/dlmm.json "address"; DAMM v1 / dynamic vault — MeteoraAg/damm-v1-sdk
    // ts-client/src/amm/constants.ts (PROGRAM_ID, VAULT_PROGRAM); DAMM v2 — MeteoraAg/damm-v2 programs/cp-amm/src/lib.rs
    // declare_id; DBC — MeteoraAg/dynamic-bonding-curve programs/dynamic-bonding-curve/src/lib.rs declare_id.
    // V5.0.8418 (re-checked): Orca Whirlpool — orca-so/whirlpools programs/whirlpool/src/lib.rs
    // declare_id!("whirLbMiicVdio4qvUfM5KAg6Ct8VwpYzGff3uctyCc"); its vaults are moved with the whirlpool account as authority
    // (programs/whirlpool/src/util/token.rs transfer_from_vault_to_owner), an account owned by that program, so no extra
    // authority entry is needed. pump.fun — pump-fun/pump-public-docs idl/pump.json "address"
    // 6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P; the curve's token account is the ATA of the bonding_curve PDA (seeds
    // "bonding-curve", mint), owned by that program. PumpSwap — pump-fun/pump-public-docs idl/pump_amm.json "address"
    // pAMMBay6oceH9fJKBRHGP5D4bD4sWpmSwMn52FMfXEA; pool_base/quote_token_account are ATAs of the pool PDA (seeds "pool", index,
    // creator, base_mint, quote_mint), owned by that program. All three ids were already correct.
    val VENUE_PROGRAMS_8418: Set<String> = setOf(
        "6EF8rrecthR5Dkzon8Nwu78hRvfCKubJ14M5uBEwF6P", // pump.fun bonding curve
        "pAMMBay6oceH9fJKBRHGP5D4bD4sWpmSwMn52FMfXEA", // PumpSwap
        "675kPX9MHTjS2zt1qfr1NYHuzeLXfQM9H24wFSUt1Mp8", // Raydium AMM v4
        "CPMMoo8L3F4NbTegBCKVNunggL7H1ZpdTHKxQB5qKP1C", // Raydium CPMM
        "CAMMCzo5YL8w4VFF8KVHrK22GGUsp5VTaW7grrKgrWqK", // Raydium CLMM
        "LanMV9sAd7wArD4vJFi2qDdfnVhFxYSUg6eADduJ3uj", // Raydium LaunchLab
        "LBUZKhRxPF3XUpBCjp4YzTKgLccjZhTSDM9YuVaPwxo", // Meteora DLMM
        "Eo7WjKq67rjJQSZxS6z3YkapzY3eMj6Xy8X5EQVn5UaB", // Meteora DAMM v1
        "24Uqj9JCLxUeoC3hGfh5W3s9FM9uCHDS2SG3LYwBpyTi", // Meteora dynamic vault (DAMM v1 reserves)
        "cpamdpZCGKUy5JxQXB4dcpGPiikHawvSWAd6mEn1sGG", // Meteora DAMM v2 (corrected V5.0.8418: damm-v2 lib.rs declare_id)
        "dbcij3LWUppWqq96dh6gJWwBifmcGfLSB5D4DuSMaqN", // Meteora dynamic bonding curve
        "whirLbMiicVdio4qvUfM5KAg6Ct8VwpYzGff3uctyCc", // Orca Whirlpool
        // V5.0.9387 — pump.fun Mayhem Mode (pump.fun docs "Mayhem Mode"; pump-public-docs README): the agent's supply on a
        //    2B-supply coin sits in accounts of this program and is burned after the 24 h window; it is not a holder's bag.
        "MAyhSmzXzV1pTf7LsNkrNwkWKTo4ougAJ1PPg47MD4e", // pump.fun Mayhem program
    )

    /**
     * Venue vault authorities that are PDAs with no account of their own (their program cannot be read from them).
     * Sources (checked V5.0.8418): Raydium CPMM / LaunchLab — raydium-sdk-V2 src/common/programId.ts (CREATE_CPMM_POOL_AUTH,
     * LAUNCHPAD_AUTH); DAMM v2 and DBC — the PDA of seed b"pool_authority" (constants.rs POOL_AUTHORITY_PREFIX, const_pda.rs
     * pool_authority) under each program id, derived offline; the same derivation reproduces the published CPMM, LaunchLab
     * and Raydium v4 ("amm authority") authorities exactly.
     */
    val VENUE_AUTHORITIES_8418: Set<String> = setOf(
        "5Q544fKrFoe6tsEbD7S8EmxGTJYAKtTVhAW5Q5pge4j1", // Raydium AMM v4 authority
        "GpMZbSM2GgvTKHJirzeGfMFoaZ8UR2X7F4v8vHTvxFbL", // Raydium CPMM authority
        "WLHv2UAZm6z4KyaaELi5pjdbJh6RESMva1Rnn8pJVVh", // Raydium LaunchLab authority
        "HLnpSz9h2S4hiLQ43rnSD9XkcUThA7B8hQMKmDaiTLcC", // Meteora DAMM v2 pool authority
        "FhVo3mqL8PW5pH5U2CN4XE33DokiyZnUwuGpH2hmHLuM", // Meteora DBC pool authority
        "BwWK17cbHxwWBKZkUYvzxLcNQ1YVyaFezduWbtm2de6s", // V5.0.9387 — pump.fun Mayhem agent wallet (pump.fun docs "Mayhem Mode")
    )

    val BURN_OWNERS_8418: Set<String> = setOf(
        "1nc1nerator11111111111111111111111111111111",
        "11111111111111111111111111111111",
    )

    /** Pure: what a token account's [owner] is. [ownerProgram] = the program owning the owner account ("" = no account). */
    fun classify8418(owner: String, ownerProgram: String?, ownerProgramRead: Boolean): Holder8418 = when {
        owner.isBlank() -> Holder8418.OWNER_UNREAD
        owner in BURN_OWNERS_8418 -> Holder8418.BURN
        owner in VENUE_AUTHORITIES_8418 -> Holder8418.VENUE
        isOnCurve(owner) -> Holder8418.WALLET
        !ownerProgramRead -> Holder8418.OWNER_UNREAD
        ownerProgram != null && ownerProgram in VENUE_PROGRAMS_8418 -> Holder8418.VENUE
        else -> Holder8418.UNCLASSIFIED_PROGRAM
    }

    /** Pure: top-10 holder share of [supplyRaw] over wallets AND unclassified program owners (summed per owner). */
    fun verdict8418(supplyRaw: BigInteger, rows: List<Row8418>, listTruncated: Boolean): Verdict8418? {
        if (supplyRaw.signum() <= 0) return null
        val byOwner = HashMap<String, BigInteger>()
        for (r in rows) {
            if (r.kind != Holder8418.WALLET && r.kind != Holder8418.UNCLASSIFIED_PROGRAM) continue
            byOwner[r.owner] = (byOwner[r.owner] ?: BigInteger.ZERO).add(r.amount)
        }
        // No verified holders is UNKNOWN, not a trustworthy 0%
        // concentration: all source accounts may be excluded vaults or
        // missing RPC owner data. Never convert missing proof into safe.
        if (byOwner.isEmpty()) return null
        val unread = rows.count { it.kind == Holder8418.OWNER_UNREAD }
        val top10 = byOwner.values.sortedDescending().take(10).fold(BigInteger.ZERO) { a, b -> a.add(b) }
        val pct = top10.toBigDecimal().multiply(java.math.BigDecimal(100))
            .divide(supplyRaw.toBigDecimal(), 4, java.math.RoundingMode.HALF_UP).toDouble().coerceIn(0.0, 100.0)
        val upper9387 = upperBound9387(supplyRaw, byOwner.values.toList(), rows.filter { it.kind == Holder8418.OWNER_UNREAD }.map { it.amount },
            rows.filter { it.amount.signum() > 0 }.minOfOrNull { it.amount }, listTruncated,
            malformed = rows.any { it.kind == Holder8418.OWNER_UNREAD && it.amount.signum() <= 0 })
        return Verdict8418(
            pct = pct,
            complete = unread == 0 && (!listTruncated || byOwner.size >= 10),
            top1UnnamedPct = byOwner.entries.asSequence().filter { !NamedTraders9020.isNamed9020(it.key) }
                .maxOfOrNull { it.value }?.toBigDecimal()?.movePointRight(2)
                ?.divide(supplyRaw.toBigDecimal(), 4, java.math.RoundingMode.HALF_UP)?.toDouble() ?: 0.0,
            holders = byOwner.size,
            upperPct = upper9387,
            venueExcluded = rows.count { it.kind == Holder8418.VENUE },
            unclassified = rows.count { it.kind == Holder8418.UNCLASSIFIED_PROGRAM },
            unread = unread,
        )
    }

    // ── V5.0.9387 §A_CAPPED_LIST_PROVES_A_CEILING — owner, 10 Dec 22:10: "fix all 3 now. properly". The 21:59 report: 37 LIVE coins
    //    carrying proven-pocket evidence -> 0 bought; the buy door's waits criticalProofPending9010{HOLDER_DISTRIBUTION_PENDING=22,
    //    HOLDER_DATA_UNKNOWN=22}. A coin whose 20 largest accounts include pools / vaults (most coins off pump.fun with real
    //    liquidity) shows fewer than ten holders on the capped list, so its top-ten share was UNKNOWN on every read and it waited
    //    until its evidence expired. The capped list proves a ceiling: every account not listed holds no more than the smallest
    //    listed one, so the top ten hold at most the listed holders' total, plus every unread row counted as a holder, plus
    //    each missing slot at that floor. When that ceiling is under the buy door's top-ten line ([UPPER_DECISIVE_PCT_9387],
    //    PreTradeHardGate.TOP_HOLDER_FATAL_PCT) the CEILING is the reading — never the smaller lower bound — and the coin is
    //    judged on it; over the line it stays UNKNOWN unless the lower bound alone crosses 80 % (as before). One owner holding
    //    several unlisted accounts each under the floor is the bound's only blind spot; the single-wallet arm reads complete
    //    evidence only (top1UnnamedPct NaN here, as before). ──
    const val UPPER_DECISIVE_PCT_9387 = 35.0

    /** Pure: the most the top ten can hold — [holders] and [unread] amounts as holders, the unseen slots at [floor] on a capped list. */
    internal fun upperBound9387(supplyRaw: BigInteger, holders: List<BigInteger>, unread: List<BigInteger>, floor: BigInteger?, listTruncated: Boolean,
                                malformed: Boolean = false): Double {
        // a row the RPC returned unreadable has no known amount: no ceiling can be proven
        if (supplyRaw.signum() <= 0 || malformed || (listTruncated && floor == null)) return Double.NaN
        val seen = (holders + unread).sortedDescending().take(10)
        val missing = if (listTruncated) 10 - seen.size else 0
        val ceiling = seen.fold(BigInteger.ZERO) { a, b -> a.add(b) }
            .add((floor ?: BigInteger.ZERO).multiply(BigInteger.valueOf(missing.coerceAtLeast(0).toLong())))
        return ceiling.toBigDecimal().multiply(java.math.BigDecimal(100))
            .divide(supplyRaw.toBigDecimal(), 4, java.math.RoundingMode.UP).toDouble().coerceIn(0.0, 100.0)   // rounded up: a ceiling
    }

    /** Pure: the figure a decision may use — complete evidence, or a lower bound that alone crosses the hard-block line. */
    fun decisive8418(v: Verdict8418?): Double? = when {
        v == null -> null
        v.complete -> v.pct
        v.pct > LOWER_BOUND_DECISIVE_PCT_8418 -> v.pct
        v.upperPct.isFinite() && v.upperPct < UPPER_DECISIVE_PCT_9387 -> v.upperPct   // V5.0.9387 — a proven ceiling under the line
        sameSide9731(v.pct, v.upperPct) -> v.upperPct
        else -> null
    }

    /**
     * V5.0.9731 (R020) §BOTH_BOUNDS_ON_ONE_SIDE_IS_AN_ANSWER — phone, 25 Dec (5.0.9729): 4x5Z3n's top ten were proven to hold between
     * 36.5 % and 36.9 % (16 accounts listed, one closed since) and the read was filed UNKNOWN, so the coin waited on holder
     * data it already had; 14 reads of that run ended this way. The share is between [lowerPct] and [upperPct]; when no line
     * the buy door judges on (35 %, and 50 % beside a known largest wallet) lies between them, every value inside gives the
     * same verdict, and the higher bound is the reading. Bounds that straddle a line stay UNKNOWN.
     */
    internal val DOOR_LINES_9731 = doubleArrayOf(UPPER_DECISIVE_PCT_9387, 50.0)
    internal fun sameSide9731(lowerPct: Double, upperPct: Double): Boolean =
        lowerPct.isFinite() && upperPct.isFinite() && lowerPct in 0.0..upperPct && DOOR_LINES_9731.none { lowerPct < it && upperPct >= it }

    /** owner -> the program that owns that account ("" when it has no account); a key is absent when it was not read. */
    private fun ownerPrograms8418(owners: List<String>): Map<String, String> {
        if (owners.isEmpty()) return emptyMap()
        return HolderMemory9727.programs(owners, System.currentTimeMillis()) { unseen -> programsRead9727(unseen) }
    }

    private fun programsRead9727(owners: List<String>): Map<String, String>? {
        val arr = rpc(
            "getMultipleAccounts",
            JSONArray().put(JSONArray(owners)).put(JSONObject().put("encoding", "base64").put("dataSlice", JSONObject().put("offset", 0).put("length", 0))),
        )?.optJSONArray("value") ?: return null
        if (arr.length() != owners.size) return null
        val out = HashMap<String, String>()
        for (i in owners.indices) {
            out[owners[i]] = if (arr.isNull(i)) "" else arr.optJSONObject(i)?.optString("owner", "").orEmpty()
        }
        return out
    }

    /**
     * V5.0.8359 — holder share is a market read: keyless public nodes first, Helius only behind them, and getTokenSupply /
     * getTokenLargestAccounts come from the shared per-mint cache (10 min / 60 s) every caller reads (KeylessRpc8359).
     */
    private fun rpc(method: String, params: JSONArray, cached: Boolean = true): JSONObject? {
        // V5.0.9410 — the buy door's fresh read skips the shared per-mint cache (cached = false)
        val mintKey8359 = if (cached && (method == "getTokenSupply" || method == "getTokenLargestAccounts")) params.optString(0, "").ifBlank { null } else null
        return com.lifecyclebot.network.KeylessRpc8359.post8359(http, method, params, "holders-7379", maxRungs = 4, cacheKey = mintKey8359)
    }

    // ── ed25519: is this 32-byte public key a point on the curve? ──────────────
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val D: BigInteger = BigInteger.valueOf(-121665).mod(P)
        .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)

    /** True for a normal wallet key; false for a program-derived address (off-curve). */
    internal fun isOnCurve(base58: String): Boolean {
        val bytes = try { io.github.novacrypto.base58.Base58.base58Decode(base58) } catch (_: Throwable) { return true }
        if (bytes.size != 32) return true
        val le = bytes.copyOf()
        le[31] = (le[31].toInt() and 0x7f).toByte()
        val y = BigInteger(1, le.reversedArray())
        if (y >= P) return false
        val y2 = y.multiply(y).mod(P)
        val u = y2.subtract(BigInteger.ONE).mod(P)
        val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
        val x2 = u.multiply(v.modInverse(P)).mod(P)
        if (x2.signum() == 0) return true
        // Euler's criterion: x2 is a square mod p iff x2^((p-1)/2) == 1.
        return x2.modPow(P.subtract(BigInteger.ONE).shiftRight(1), P) == BigInteger.ONE
    }
}
