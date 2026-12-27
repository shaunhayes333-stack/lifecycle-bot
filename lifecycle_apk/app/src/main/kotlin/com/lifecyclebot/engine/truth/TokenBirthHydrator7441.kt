package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.RuntimeProviderAuthority6685
import com.lifecyclebot.engine.TokenMetaCache
import com.lifecyclebot.engine.HealthAwareHttp
import com.lifecyclebot.network.SharedHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object TokenBirthHydrator7441 {
    private const val PAGE_LIMIT = 1000
    private const val PAGES_PER_ATTEMPT = 4
    private const val RETRY_COOLDOWN_MS = 15_000L
    private const val NO_RPC_COOLDOWN_MS = 60_000L
    // V5.0.7770 — a launch has a page of history; a mint still paging after this
    // many is an established token whose pool time is its birth evidence. Without
    // the watchlist-time stand-in every intake token can reach this hydrator, so
    // its RPC demand needs a ceiling.
    private const val MAX_PAGES_7770 = 40
    private const val PAGE_BUDGET_COOLDOWN_MS_7770 = 60L * 60_000L

    internal data class Progress(
        var before: String? = null,
        var oldestBlockMs: Long = Long.MAX_VALUE,
        var pages: Int = 0,
        /** V5.0.8418 — signature of the oldest successful row read so far: the only candidate creation transaction. */
        var oldestOkSig8418: String = "",
        /** Signature paging completed; a missing transaction is retried without spending more history pages. */
        var historyComplete8527: Boolean = false,
        var historyRpc8527: String = "",
        /** V5.0.8951 — the one oldest-first read was asked for this mint (it is not asked again; the page walk follows). */
        var first8951: Boolean = false,
        /** V5.0.9310 — a successful mint proof may still owe its authenticated create log. */
        var launchFactsOwed9310: Boolean = false,
        @Volatile var lastTouchedMs: Long = System.currentTimeMillis(),
        var shortAttempts9645: Int = 0,
        var shortFull9645: Boolean = false,
        /** V5.0.9727 — times the create-only account was asked for this mint; [CREATE_ONLY_DONE_9727] once it answered. */
        var createOnlyAsks9727: Int = 0,
    ) {
        // The 200-row head read is an existing trading read. One unanswered
        // attempt may be retried under the cap, never paginated around it.
        fun canAskShort9645(spent: Boolean): Boolean =
            !historyComplete8527 && !first8951 && pages == 0 && before.isNullOrBlank() &&
                !shortFull9645 && (shortAttempts9645 == 0 || (spent && shortAttempts9645 == 1))
    }
    private val progress = ConcurrentHashMap<String, Progress>()
    // V5.0.7502 — partial birth paging is useful resumable evidence, but a
    // mint that has not been requested for a full day is dormant state, not
    // live trading state. Retire dormant non-inflight progress and cooldown.
    private const val DORMANT_PROGRESS_TTL_MS_7502 = 24L * 60L * 60_000L
    private const val PROGRESS_SOFT_CAP_7502 = 8_000
    private val inFlight = BirthHydrationRequests9310(::promote9515)
    private val cooldownUntil = ConcurrentHashMap<String, Long>()

    private val http by lazy {
        SharedHttpClient.builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun request(mint: String) = request9310(mint, launchFacts = false, recheck9515 = false)

    private val mainThreadSkipped9512 = java.util.concurrent.atomic.AtomicLong(0)
    private fun onMainThread9512(): Boolean = try {
        val main = android.os.Looper.getMainLooper()
        main != null && main.thread === Thread.currentThread()
    } catch (_: Throwable) { false }

    /** A known birth does not answer who created it or who bought its opening two seconds. */
    fun requestLaunchFacts9310(mint: String) = request9310(mint, launchFacts = true, recheck9515 = false)

    /** V5.0.9515 — StoredBirth8418's re-check of a stored unproven row: walked behind every live ask and dropped first. */
    fun requestRecheck9515(mint: String) = request9310(mint, launchFacts = false, recheck9515 = true)

    private fun request9310(mint: String, launchFacts: Boolean, recheck9515: Boolean) {
        val m = mint.trim()
        if (m.length !in 32..44) return
        // V5.0.9512 — 9512 smoke 13:06 ANR: the UI's runner text read a birth on the main thread and waited on the walk
        // queue's lock. A walk is asked from the scanners' threads; the main thread only reads what is already known.
        if (onMainThread9512()) { mainThreadSkipped9512.incrementAndGet(); return }
        val now = System.currentTimeMillis()
        if (establishedWitness8417(m, now)) {
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_WALK_ALREADY_ESTABLISHED_8417") } catch (_: Throwable) {}
            return
        }
        if (launchFacts && !LaunchFacts8840.needsCreateRecovery9310(m)) return
        if (progress.size > PROGRESS_SOFT_CAP_7502 || cooldownUntil.size > PROGRESS_SOFT_CAP_7502) {
            val cutoff7502 = now - DORMANT_PROGRESS_TTL_MS_7502
            val dormant7502 = progress.entries
                .filter { it.value.lastTouchedMs < cutoff7502 && it.key !in inFlight }
                .map { it.key }
            dormant7502.forEach { key ->
                progress.remove(key)
                cooldownUntil.remove(key)
            }
            cooldownUntil.entries.removeIf {
                it.value < cutoff7502 &&
                    !inFlight.contains(it.key) &&
                    !progress.containsKey(it.key)
            }
            if (dormant7502.isNotEmpty()) try {
                PipelineHealthCollector.labelInc("TOKEN_BIRTH_DORMANT_STATE_PRUNED_7502")
            } catch (_: Throwable) {}
        }
        requests8265.incrementAndGet()
        val generation = if (launchFacts) com.lifecyclebot.engine.BotRuntimeController.currentGeneration() else 0L
        if (!recheck9515 && inFlight.promote(m, generation, launchFacts)) return
        if ((cooldownUntil[m] ?: 0L) > now) { cooldownSkips8265.incrementAndGet(); return }
        val ticket = inFlight.admit(m, launchFacts, generation, recheck9515) ?: return
        if (recheck9515) recheckAsked9515.incrementAndGet()
        // V5.0.8287 — the birth walk runs on its own small pool, not the report-only ChokeReliefBus (see [pool8287]).
        launch9310(ticket)
    }

    private fun launch9310(ticket: BirthHydrationRequests9310.Ticket) {
        // Publish or drop the ticket before a same-mint priority upgrade can observe the queue.
        synchronized(inFlight) {
            val launched = try { pool8287.execute(Walk8287(ticket)); true } catch (_: Throwable) { false }
            if (!launched) {
                noteDropped9515(ticket)
                inFlight.drop(ticket)
                busDropped8265.incrementAndGet()
            } else launched8265.incrementAndGet()
        }
    }

    /**
     * V5.0.8287 §A_BIRTH_IS_A_DECISION_INPUT_NOT_A_LOG_LINE. 8286: PROJECT_SNIPER candidateN=0 with
     * NATIVE_BIRTH_METADATA_HYDRATING=470 (+ RECOVERY_BIRTH_UNKNOWN_8168=1325). A witnessed create frame resolves at once
     * (AdmissionBirth8144.createFrames -> CanonicalTokenBirthTime7440); every other launch waits on this walk, and the walk
     * ran on ChokeReliefBus — the bounded REPORT-ONLY side-effect bus (8 low-priority threads shared with every FDG stamp,
     * alert and hook, dropped past 256 in flight). Each walk blocks on up to a dozen seconds of RPC, so a launch's birth
     * queued behind telemetry, or was dropped, until the sniper's ~3-minute window had passed. It now has three daemon
     * threads of its own; when its queue is full the OLDEST request goes (a birth asked minutes ago no longer decides a
     * launch window), the newest launch is walked first.
     */
    private const val POOL_THREADS_8287 = 3
    private const val POOL_QUEUE_8287 = 256
    private val dropped8287 = java.util.concurrent.atomic.AtomicLong(0)
    private val started8509 = java.util.concurrent.atomic.AtomicLong(0)
    private val completed8509 = java.util.concurrent.atomic.AtomicLong(0)

    /** One birth walk; the mint leaves [inFlight] when it ends or when its queued walk is dropped for a newer one. */
    private val slowQueue9645 = java.util.concurrent.atomic.AtomicLong()
    private val slowRead9645 = java.util.concurrent.atomic.AtomicLong()
    private val budgetHeld9645 = java.util.concurrent.atomic.AtomicLong()
    private val governorHeld9645 = java.util.concurrent.atomic.AtomicLong()
    private val synthetic9645 = java.util.concurrent.atomic.AtomicLong()
    private val pageAnswer9645 = java.util.concurrent.atomic.AtomicLong()
    private val pageFailure9645 = java.util.concurrent.atomic.AtomicLong()

    internal interface BirthWalk9755 : Runnable {
        val ticket: BirthHydrationRequests9310.Ticket
    }

    private class Walk8287(override val ticket: BirthHydrationRequests9310.Ticket) : BirthWalk9755 {
        private val offeredNs = System.nanoTime()
        override fun run() {
            val purpose = inFlight.begin(ticket) ?: return
            val startNs = System.nanoTime()
            if (startNs - offeredNs >= 10_000_000_000L) slowQueue9645.incrementAndGet()
            started8509.incrementAndGet()
            try {
                if (!purpose.launchFacts || com.lifecyclebot.engine.BotRuntimeController.isLiveGeneration(purpose.generation))
                    TokenBirthHydrator7441.hydrate(ticket.mint, purpose.launchFacts)
            } catch (_: Throwable) {
            } finally {
                try {
                    if (purpose.launchFacts && com.lifecyclebot.engine.BotRuntimeController.isLiveGeneration(purpose.generation)) {
                        // The existing window reader owns missing sniper evidence. A successful create
                        // read wakes this mint after the answer, even when the original 7 s fallback passed.
                        if (LaunchFacts8840.needsCreateRecovery9310(ticket.mint)) {
                            cooldownUntil[ticket.mint] = maxOf(cooldownUntil[ticket.mint] ?: 0L,
                                System.currentTimeMillis() + RETRY_COOLDOWN_MS)
                        } else {
                            ChainConfirm8950.rerun8957(ticket.mint, System.currentTimeMillis(), purpose.generation)
                        }
                    }
                } catch (_: Throwable) {}
                if (System.nanoTime() - startNs >= 10_000_000_000L) slowRead9645.incrementAndGet()
                completed8509.incrementAndGet()
                if (inFlight.finish(ticket)) launch9310(ticket)
            }
        }
    }

    /** Fresh launch walks must precede queued history walks inside their short admission window. */
    internal class NewestFirstQueue8509(
        capacity: Int,
        private val joinsTail9515: (Runnable) -> Boolean = { false },
    ) : java.util.concurrent.LinkedBlockingDeque<Runnable>(capacity) {
        // V5.0.9515 — a stored-row re-check joins the tail: it runs after every live walk and is the first a full queue drops.
        @Synchronized override fun offer(e: Runnable): Boolean =
            if (joinsTail9515(e)) super.offerLast(e) else super.offerFirst(e)

        private fun facts(e: Runnable) = (e as? BirthWalk9755)?.ticket?.launchFactsWanted == true

        private fun nextFacts(): Runnable? {
            for (e in this) if (facts(e) && super.removeFirstOccurrence(e)) return e
            return null
        }

        override fun poll(): Runnable? = nextFacts() ?: super.poll()
        override fun poll(timeout: Long, unit: TimeUnit): Runnable? = nextFacts() ?: super.poll(timeout, unit)
        override fun take(): Runnable = nextFacts() ?: super.take()

        private fun removeLastOrdinary(): Runnable? {
            val backwards = descendingIterator()
            while (backwards.hasNext()) {
                val e = backwards.next()
                if (!facts(e) && super.removeLastOccurrence(e)) return e
            }
            return null
        }

        override fun pollLast(): Runnable? = removeLastOrdinary() ?: super.pollLast()

        /** Workers only remove. Keep the freed slot through the promoted walk's reinsertion. */
        @Synchronized fun promoteFirstMatching9515(matches: (Runnable) -> Boolean): Boolean {
            val walk = firstOrNull(matches) ?: return false
            if (!remove(walk)) return false
            return super.offerFirst(walk)
        }

        internal data class Admission(val accepted: Boolean, val evicted: Runnable? = null)

        @Synchronized fun admitAfterRejection8287(walk: Runnable): Admission {
            // A worker may have freed capacity since the executor made its decision.
            if (offer(walk)) return Admission(true)
            // Stored work must never displace a queued live request or an older stored recheck.
            if (joinsTail9515(walk)) return Admission(false)
            // A worker may already have taken the last ordinary walk. Try the freed slot
            // in that case and keep queued launch facts intact for an age-only arrival.
            val evicted = if (facts(walk)) pollLast() else removeLastOrdinary()
            return Admission(offer(walk), evicted)
        }
    }

    /** Queue full: the oldest queued walk is dropped (its mint may be asked again), the new one is queued. */
    private val dropOldest8287 = java.util.concurrent.RejectedExecutionHandler { r, ex ->
        if (ex.isShutdown) throw java.util.concurrent.RejectedExecutionException()
        val queue = ex.queue as NewestFirstQueue8509
        val admission = queue.admitAfterRejection8287(r)
        (admission.evicted as? Walk8287)?.let {
            noteDropped9515(it.ticket)
            inFlight.drop(it.ticket)
            dropped8287.incrementAndGet()
        }
        if (!admission.accepted || (ex.isShutdown && queue.remove(r)))
            throw java.util.concurrent.RejectedExecutionException()
    }

    private val pool8287 = java.util.concurrent.ThreadPoolExecutor(
        POOL_THREADS_8287, POOL_THREADS_8287, 30L, TimeUnit.SECONDS,
        NewestFirstQueue8509(POOL_QUEUE_8287) { isRecheckWalk9515(it) },
        java.util.concurrent.ThreadFactory { r -> Thread(r, "birth-hydrate-8287").apply { isDaemon = true } },
        dropOldest8287,
    ).apply { allowCoreThreadTimeOut(true) }

    // V5.0.8265 — 8261: PROJECT_SNIPER refused 1,653 evaluations as BIRTH_METADATA_HYDRATING with no line saying whether
    // this hydrator was asked, launched, dropped by the relief bus, answered by an RPC, or resolved. Now it says.
    private val requests8265 = java.util.concurrent.atomic.AtomicLong(0)
    private val launched8265 = java.util.concurrent.atomic.AtomicLong(0)
    private val busDropped8265 = java.util.concurrent.atomic.AtomicLong(0)
    private val cooldownSkips8265 = java.util.concurrent.atomic.AtomicLong(0)
    private val resolved8265 = java.util.concurrent.atomic.AtomicLong(0)
    private val noRpc8265 = java.util.concurrent.atomic.AtomicLong(0)
    private val noAnswer8265 = java.util.concurrent.atomic.AtomicLong(0)
    /** V5.0.8438 — DiagnosisBrief8438: (walks launched, births resolved). */
    fun launchedResolved8438(): Pair<Long, Long> = launched8265.get() to resolved8265.get()

    /** V5.0.8440 — walks on which no rung answered at all (the brief separates this from walks that end established). */
    fun noAnswer8440(): Long = noAnswer8265.get()

    /** V5.0.9436 — walks waiting for a thread (LaunchFacts8840 asks ahead only while this is short). */
    fun queueDepth9436(): Int = pool8287.queue.size

    fun statusLine7441(): String =
        "birthHydrator7441[requests=${requests8265.get()} launched=${launched8265.get()} busDropped=${busDropped8265.get()} " +
            "cooldownSkips=${cooldownSkips8265.get()} dropped8287=${dropped8287.get()} resolved=${resolved8265.get()} mintInitProven8418=${initProven8418.get()} unproven8418=${initUnproven8418.get()} noRpc=${noRpc8265.get()} noAnswer=${noAnswer8265.get()} " +
            "inFlight=${inFlight.size} queued8509=${pool8287.queue.size} mainThreadSkipped9512=${mainThreadSkipped9512.get()} started8509=${started8509.get()} completed8509=${completed8509.get()} progress=${progress.size} cooling=${cooldownUntil.size} txOtherRung8509=${txFallbackFound8509.get()}/${txFallbackAsked8509.get()} oldestFirst8951=${firstFound8951.get()}/${firstFound8951.get() + firstMissed8951.get()}] ${walkOutcomes8435()} ${txMissLine8717()} ${StoredBirth8418.statusLine8418()} " +
            "${recheckLine9515()} ${CanonicalTokenBirthTime7440.statusLine9515()}"

    /**
     * V5.0.8435 — 8434: launched=1769 resolved=13, and where the other walks ended (another page owed, the page budget, a
     * slot with no time, proven established, a truncated history) was only in counters the export never printed.
     */
    private fun walkOutcomes8435(): String = try {
        val l = PipelineHealthCollector.labelSnapshotByPrefix6607("TOKEN_BIRTH_")
        val keys = listOf("HYDRATE_CONTINUE_7441" to "continue", "HYDRATE_RPC_FAIL_7441" to "rpcFail", "HYDRATE_PAGE_BUDGET_7770" to "pageBudget",
            "SLOT_TIME_PENDING_8144" to "slotTime", "PROVEN_ESTABLISHED_8144" to "established", "HISTORY_TRUNCATED_UNPROVEN_8418" to "truncated",
            "MINT_INIT_TX_PENDING_8418" to "initTxPending", "HYDRATE_NO_BLOCKTIME_7441" to "noBlockTime", "PUMP_RECORD_RESOLVED_8144" to "pumpRecord",
            "WALK_SKIPPED_KNOWN_8346" to "skippedKnown", "HISTORY_NOT_INDEXED_8527" to "historyNotIndexed",
            "PROOF_RETRY_8527" to "proofRetry")
        "walk8435{" + keys.joinToString(" ") { (k, n) -> "$n=${l.entries.firstOrNull { it.key.endsWith(k) }?.value ?: 0L}" } + "}"
    } catch (_: Throwable) { "walk8435{-}" }

    // V5.0.8144 §BIRTH_FROM_EVERY_WITNESS. 5.0.8142: 2,015 PROJECT_SNIPER refusals as BIRTH_METADATA_HYDRATING. Three
    // defects here: (1) the page cursor was the last SUCCESSFUL signature, so a page that ended in failed transactions
    // (a hot launch's failed bot buys) was re-fetched, and a page of only failed ones never advanced until the page
    // budget; (2) the oldest row's missing blockTime ended in NO_BLOCKTIME although its slot answers getBlockTime;
    // (3) nothing learned from a partial read, so a token whose first page already reached back hours stayed "unknown"
    // instead of proven old. pump.fun's own coin record (created_timestamp) is asked first for a pump mint, every page
    // publishes its lower bound (AdmissionBirth8144.noteHistoryFloor8144), and paging stops once the token is proven
    // older than the widest launch window — its exact birth no longer changes any lane's decision.
    private const val ESTABLISHED_PROOF_MS_8144 = 6L * 60L * 60_000L
    /** V5.0.8549 — the oldest age the walk proves exactly; a lane ceiling above it can never be decided. */
    const val BIRTH_PROVABLE_MINUTES_8549 = 360.0
    internal fun establishedWitness8417(mint: String, nowMs: Long): Boolean {
        val existedAt = AdmissionBirth8144.existenceFloorMs8417(mint) ?: return false
        return nowMs - existedAt >= ESTABLISHED_PROOF_MS_8144
    }
    private const val PUMP_RECORD_RETRY_MS_8144 = 10L * 60_000L
    private val pumpRecordAskedAt8144 = ConcurrentHashMap<String, Long>()

    /** One getSignaturesForAddress row: [blockTimeSec] 0 when the node had none; [failed] = the transaction errored. */
    data class SigRow8144(val signature: String, val blockTimeSec: Long, val slot: Long, val failed: Boolean)

    /**
     * A page read: [oldestBlockMs] of its successful rows (Long.MAX_VALUE when none had a time), [oldestOkSlotNoTime] the
     * slot of its oldest successful row when that row had no blockTime (0 otherwise), [cursor] the LAST row's signature
     * whatever its status (the next page starts before it), [complete] = the history ends on this page.
     */
    data class PageScan8144(
        val oldestBlockMs: Long, val oldestOkSlotNoTime: Long, val cursor: String, val complete: Boolean,
        /** V5.0.8418 — the oldest successful row's signature on this page ("" when none succeeded). */
        val oldestOkSignature8418: String = "",
    )

    /** Pure: one page of newest-first signatures for the mint. Failed rows never date the mint, but they do page. */
    fun scanPage8144(rows: List<SigRow8144>, pageLimit: Int): PageScan8144 {
        var oldest = Long.MAX_VALUE
        var lastOk: SigRow8144? = null
        for (r in rows) {
            if (r.failed) continue
            lastOk = r
            if (r.blockTimeSec > 0L) oldest = minOf(oldest, r.blockTimeSec * 1000L)
        }
        val slotNoTime = lastOk?.takeIf { it.blockTimeSec <= 0L && it.slot > 0L }?.slot ?: 0L
        return PageScan8144(oldest, slotNoTime, rows.lastOrNull()?.signature.orEmpty(), rows.size < pageLimit, lastOk?.signature.orEmpty())
    }

    /** Pure: the history read so far reaches back far enough that no launch window can still contain the birth. */
    fun provenEstablished8144(oldestBlockMs: Long, nowMs: Long): Boolean =
        oldestBlockMs != Long.MAX_VALUE && oldestBlockMs > 0L && nowMs - oldestBlockMs > ESTABLISHED_PROOF_MS_8144

    private fun rows8144(page: JSONArray): List<SigRow8144> {
        val out = ArrayList<SigRow8144>(page.length())
        for (i in 0 until page.length()) {
            val row = page.optJSONObject(i) ?: continue
            out += SigRow8144(row.optString("signature", ""), row.optLong("blockTime", 0L), row.optLong("slot", 0L), !row.isNull("err"))
        }
        return out
    }

    /** pump.fun's coin record for a pump mint: its created_timestamp IS the create event. True when it resolved the birth. */
    private fun pumpRecord8144(mint: String): Boolean {
        if (!com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint)) return false
        val now = System.currentTimeMillis()
        val asked = pumpRecordAskedAt8144[mint]
        if (asked != null && now - asked < PUMP_RECORD_RETRY_MS_8144) return false
        if (pumpRecordAskedAt8144.size > PROGRESS_SOFT_CAP_7502) pumpRecordAskedAt8144.entries.removeIf { now - it.value > PUMP_RECORD_RETRY_MS_8144 }
        pumpRecordAskedAt8144[mint] = now
        val req = Request.Builder().url("https://frontend-api-v3.pump.fun/coins/$mint").header("User-Agent", "Mozilla/5.0").build()
        val created = try {
            HealthAwareHttp.execute(http, req, host = "pumpfun").use { resp ->
                if (!resp.isSuccessful) 0L else JSONObject(resp.body?.string() ?: "{}").optLong("created_timestamp", 0L)
            }
        } catch (_: Throwable) { 0L }
        val ms = AdmissionBirth8144.epochMs8144(created)
        if (ms <= 1_577_836_800_000L || ms > now + 60_000L) return false
        AdmissionBirth8144.notePumpCoinRecord8144(mint, ms)
        try {
            val ctx = com.lifecyclebot.AATEApp.appContextOrNull()
            if (ctx != null) TokenMetaCache.get(ctx).register(mint = mint, creationTimeMs = ms)
        } catch (_: Throwable) {}
        progress.remove(mint)
        cooldownUntil.remove(mint)
        try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_PUMP_RECORD_RESOLVED_8144") } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.8439 — each rung's own health label (helius / rpc_<host>), as OnChainMintAuthorityProof7248 and
     * ParallelMarkFanout7088 already do. 8438 (204 s): birth walks launched=1247 resolved=2, rpcFail=404 — every read here
     * was filed under the one label "solana_rpc", so a single 429 from the free public node locked that label for the
     * whole rate-limit window and every later birth read on ANY rung, Helius included, came back as the app's own
     * synthetic 503. PROJECT_SNIPER then refused every launch as BIRTH_METADATA_HYDRATING (330) and qualified none.
     */
    private fun rpcLabel8439(rpc: String): String = com.lifecyclebot.network.KeylessRpc8359.label8359(rpc)

    private fun blockTimeMs8144(rpc: String, slot: Long): Long? {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", "birth8144").put("method", "getBlockTime").put("params", JSONArray().put(slot))
        val req = Request.Builder().url(rpc).header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return try {
            HealthAwareHttp.execute(http, req, host = rpcLabel8439(rpc)).use { resp ->
                if (!resp.isSuccessful) null
                else JSONObject(resp.body?.string() ?: "{}").optLong("result", 0L).takeIf { it > 0L }?.let { it * 1000L }
            }
        } catch (_: Throwable) { null }
    }

    /**
     * Pure (V5.0.8346): a queued walk is spent only when no direct witness has arrived since it was asked. The cheapest
     * certain source wins: a PumpPortal create frame, a chain launch note, pump.fun's coin record or the mint's own
     * bonding-curve pair creation (DexScreener, already fetched for liquidity) IS the birth — no RPC page is paid for it.
     * V5.0.9310: an explicit missing-create request can still owe the signed creation proof after age is known.
     */
    fun walkNeeded8346(directWitnessMs: Long?, requiresCreate9310: Boolean = false): Boolean =
        directWitnessMs == null || requiresCreate9310

    private fun hydrate(mint: String, launchFacts: Boolean = false) {
        // A pool answer may arrive after this walk queued. The same six-hour lower bound already terminates
        // signature paging below; use the evidence we have before spending any provider request.
        if (establishedWitness8417(mint, System.currentTimeMillis())) return
        // V5.0.8346 — 8344: launched 109 / resolved 4. A birth answered by a frame, a launch note or a pair while this walk
        // waited in the queue still cost its pages; now the walk ends here and the witness is the answer.
        val known8346 = try { LaunchBirth8169.launchBirth8169(mint, System.currentTimeMillis())?.birthMs } catch (_: Throwable) { null }
        val needsCreate9310 = launchFacts && LaunchFacts8840.needsCreateRecovery9310(mint)
        // A facts request outside the launch hour has no decision left to answer. Unknown birth
        // follows the existing bounded proof walk; it is never replaced with first-seen time.
        if (launchFacts && known8346 != null && System.currentTimeMillis() - known8346 > 3_600_000L) return
        if (!walkNeeded8346(known8346, needsCreate9310)) {
            // An ordinary age read must not erase the completed transaction still owed by a
            // targeted facts request whose prior response lacked its CreateEvent log.
            if (progress[mint]?.launchFactsOwed9310 != true) progress.remove(mint)
            cooldownUntil.remove(mint)
            try { MarketEvidence8346.noteWalkSkippedKnown8346() } catch (_: Throwable) {}
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_WALK_SKIPPED_KNOWN_8346") } catch (_: Throwable) {}
            return
        }
        if (!needsCreate9310 && pumpRecord8144(mint)) return
        val state = progress.computeIfAbsent(mint) { Progress() }
        if (needsCreate9310) state.launchFactsOwed9310 = true
        state.lastTouchedMs = System.currentTimeMillis()
        // A completed history only owes its creation-transaction proof. Re-reading
        // its last page spent provider capacity and eventually exhausted MAX_PAGES.
        if (resumeCompletedHistory8527(state) { rpc, ready ->
                try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_PROOF_RETRY_8527") } catch (_: Throwable) {}
                proveAndPublish8418(rpc, mint, ready)
            }) return
        // V5.0.9513 — one short newest-first signature page (keyless rungs first: free, or 1 credit on Helius) before the
        // 100-credit oldest-first read: a young launch's whole history fits on it, and its oldest row is proven exactly as below.
        val spent9645 = com.lifecyclebot.network.DataBudget9369.spent9369()
        // V5.0.9727 — a pump.fun mint's birth is one small read whatever its age; any other mint is asked it only when the short
        // page did not end (a suffix-less pump.fun mint is found there), before the 100-credit read and the page walk.
        val pumpName9727 = try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) } catch (_: Throwable) { false }
        if (pumpName9727 && createOnlyBirth9727(mint, state)) return
        if (state.canAskShort9645(spent9645) && shortPage9513(mint, state)) return
        if (!pumpName9727 && createOnlyBirth9727(mint, state)) return
        // 9597 rejects our untagged 1,000-row pages and Helius history locally
        // after the cap. Do not consume public-RPC slots on known refusals, lose
        // the one oldest-first attempt or misreport them as provider failures.
        // The canonical transaction retry above remains available independently.
        if (spent9645) {
            budgetHeld9645.incrementAndGet()
            cooldownUntil[mint] = System.currentTimeMillis() +
                if (state.canAskShort9645(true)) RETRY_COOLDOWN_MS else NO_RPC_COOLDOWN_MS
            return
        }
        // V5.0.8951 — the mint's first successful transaction, read from the chain in ONE call before any page walk
        if (!state.first8951) {
            state.first8951 = true
            val helius8951 = try { RuntimeProviderAuthority6685.configuredHeliusRpc() } catch (_: Throwable) { "" }
            val first = if (helius8951.isBlank()) null else firstTx8951(helius8951, mint)
            if (first != null) {
                firstFound8951.incrementAndGet()
                state.oldestOkSig8418 = first.first
                if (first.second > 0L) state.oldestBlockMs = minOf(state.oldestBlockMs, first.second * 1000L)
                proveAndPublish8418(helius8951, mint, state)
                return
            }
            firstMissed8951.incrementAndGet()
        }
        val rpcCandidates = RuntimeProviderAuthority6685.marketReadCandidates8359(null, "getSignaturesForAddress")   // V5.0.8359 — the birth walk is a market read: keyless first
        if (rpcCandidates.isEmpty()) {
            cooldownUntil[mint] = System.currentTimeMillis() + NO_RPC_COOLDOWN_MS
            noRpc8265.incrementAndGet()
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_HYDRATE_NO_RPC_7441") } catch (_: Throwable) {}
            return
        }

        if (state.pages >= MAX_PAGES_7770) {
            // V5.0.8144 — the budget ends the paging, not the evidence: what was read still proves the age's lower bound.
            if (state.oldestBlockMs != Long.MAX_VALUE) AdmissionBirth8144.noteHistoryFloor8144(mint, state.oldestBlockMs)
            cooldownUntil[mint] = System.currentTimeMillis() + PAGE_BUDGET_COOLDOWN_MS_7770
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_HYDRATE_PAGE_BUDGET_7770") } catch (_: Throwable) {}
            return
        }
        var anyRpcAnswered = false
        var pagesThisAttempt = 0
        var exhaustedCursor9686 = false
        for (rpc in rpcCandidates) {
            if (pagesThisAttempt >= PAGES_PER_ATTEMPT || state.pages >= MAX_PAGES_7770 || exhaustedCursor9686) break
            while (pagesThisAttempt < PAGES_PER_ATTEMPT && state.pages < MAX_PAGES_7770) {
                val page = fetchPage(rpc, mint, state.before) ?: break
                anyRpcAnswered = true
                pagesThisAttempt++
                state.pages++
                state.lastTouchedMs = System.currentTimeMillis()
                if (page.length() == 0) {
                    proveAndPublish8418(rpc, mint, state)
                    return
                }
                // V5.0.8144 — pure page read: the cursor is the last row whatever its status; a missing oldest blockTime
                // is asked of its slot; every page's oldest successful time is a published lower bound of the age.
                val scan = scanPage8144(rows8144(page), PAGE_LIMIT)
                state.oldestBlockMs = minOf(state.oldestBlockMs, scan.oldestBlockMs)
                if (scan.oldestOkSignature8418.isNotBlank()) state.oldestOkSig8418 = scan.oldestOkSignature8418
                if (scan.complete && scan.oldestOkSlotNoTime > 0L) {
                    // The creation row itself had no time: fail over across healthy RPCs before deferring.
                    var bt = blockTimeMs8144(rpc, scan.oldestOkSlotNoTime)
                    if (bt == null) {
                        for (fallbackRpc in rpcCandidates) {
                            if (fallbackRpc == rpc) continue
                            bt = blockTimeMs8144(fallbackRpc, scan.oldestOkSlotNoTime)
                            if (bt != null) break
                        }
                    }
                    if (bt == null) {
                        if (state.oldestBlockMs != Long.MAX_VALUE) AdmissionBirth8144.noteHistoryFloor8144(mint, state.oldestBlockMs)
                        cooldownUntil[mint] = System.currentTimeMillis() + RETRY_COOLDOWN_MS
                        try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_SLOT_TIME_PENDING_8144") } catch (_: Throwable) {}
                        return
                    }
                    state.oldestBlockMs = minOf(state.oldestBlockMs, bt)
                }
                if (scan.complete) {
                    proveAndPublish8418(rpc, mint, state)
                    return
                }
                if (state.oldestBlockMs != Long.MAX_VALUE) AdmissionBirth8144.noteHistoryFloor8144(mint, state.oldestBlockMs)
                if (provenEstablished8144(state.oldestBlockMs, System.currentTimeMillis())) {
                    cooldownUntil[mint] = System.currentTimeMillis() + PAGE_BUDGET_COOLDOWN_MS_7770
                    try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_PROVEN_ESTABLISHED_8144") } catch (_: Throwable) {}
                    return
                }
                if (scan.cursor.isBlank()) {
                    exhaustedCursor9686 = true
                    break
                }
                state.before = scan.cursor
            }
        }

        cooldownUntil[mint] = System.currentTimeMillis() + if (anyRpcAnswered) RETRY_COOLDOWN_MS else NO_RPC_COOLDOWN_MS
        if (!anyRpcAnswered) noAnswer8265.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc(if (anyRpcAnswered) "TOKEN_BIRTH_HYDRATE_CONTINUE_7441" else "TOKEN_BIRTH_HYDRATE_RPC_FAIL_7441")
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.8951 §THE_BIRTH_IN_ONE_READ — owner, 23 Nov 00:03: "audit the full aate stack. apply this [confirm it on chain]
     * where it's going to fix issues". The 23:03 capture: TOKEN_BIRTH_HYDRATION_PENDING_7440 273,577, birth walks launched
     * 1,536 / resolved 184 (cooldownSkips 19,426, progress 277 walks still paging): a coin's age, and with it its lifecycle
     * stage and every launch window, stayed unknown because the walk pages newest-first through up to 40 x 1,000 signatures
     * to reach the first one. Helius getTransactionsForAddress returns them OLDEST first: one call, signatures only,
     * succeeded only, limit 1, is the mint's first successful transaction (its creation). It is then proven exactly as a
     * walked one is (proveAndPublish8418: the transaction must run InitializeMint / InitializeMint2 on this mint), so an
     * unproven answer is still only a lower bound. The page walk runs as before when Helius is not configured or did not
     * answer. ([firstFound8951] / [firstMissed8951] on the status line.)
     */
    private fun firstTx8951(rpc: String, mint: String): Pair<String, Long>? {
        val opts = JSONObject().put("transactionDetails", "signatures").put("sortOrder", "asc").put("limit", 1)
            .put("commitment", "confirmed").put("filters", JSONObject().put("status", "succeeded"))
        val body = JSONObject().put("jsonrpc", "2.0").put("id", "birth8951").put("method", "getTransactionsForAddress")
            .put("params", JSONArray().put(mint).put(opts))
        val req = Request.Builder().url(rpc).header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        if (!com.lifecyclebot.network.KeylessRpc8359.beforeCall8359(rpc)) return null
        return try {
            HealthAwareHttp.execute(http, req, host = rpcLabel8439(rpc)).use { resp ->
                com.lifecyclebot.network.KeylessRpc8359.afterCall8359(rpc, resp.code)
                if (!resp.isSuccessful) return null
                firstRow8951(JSONObject(resp.body?.string() ?: return null))
            }
        } catch (_: Throwable) { null }
    }

    /** Pure (V5.0.8951): the first row of a getTransactionsForAddress answer as (signature, blockTime seconds; 0 = none). */
    internal fun firstRow8951(root: JSONObject?): Pair<String, Long>? {
        val row = root?.optJSONObject("result")?.optJSONArray("data")?.optJSONObject(0) ?: return null
        if (!row.isNull("err") && row.opt("err") != null) return null
        val sig = row.optString("signature", "").trim()
        if (sig.isBlank()) return null
        return sig to row.optLong("blockTime", 0L).coerceAtLeast(0L)
    }
    private val firstFound8951 = java.util.concurrent.atomic.AtomicLong(0L)
    private val firstMissed8951 = java.util.concurrent.atomic.AtomicLong(0L)

    // ── V5.0.9513 §SHORT_PAGE_BEFORE_THE_100_CREDIT_READ ──
    // 14 Dec 22:01 report (5.0.9511): the day's Helius credits 450,882, getTransactionsForAddress 217.0k of them (2,170 calls at
    // 100 credits each, this hydrator's oldest-first read), birthHydrator oldestFirst8951=162/794. A pump.fun launch read in its
    // first minutes has a short history: one newest-first getSignaturesForAddress page of [SHORT_PAGE_9513] rows, asked of the
    // keyless rungs first, holds all of it. When the page is shorter than its limit the history is complete and its oldest
    // successful row is proven by the same InitializeMint check (proveAndPublish8418); a full page (an older or busy coin) or
    // no answer falls through to the 100-credit read unchanged. The walk's own cursor and page count are not touched.
    internal const val SHORT_PAGE_9513 = 200
    private val shortAsked9513 = java.util.concurrent.atomic.AtomicLong(0L)
    private val shortComplete9513 = java.util.concurrent.atomic.AtomicLong(0L)
    private val shortNotEnded9513 = java.util.concurrent.atomic.AtomicLong(0L)
    private val shortNoAnswer9513 = java.util.concurrent.atomic.AtomicLong(0L)

    /**
     * V5.0.9727 §THE_CREATE_IS_THE_ONLY_USE_OF_ONE_ACCOUNT — repair order P0-08. 5.0.9724: 1,565 birth walks, 344 resolved; 28 of the
     * missed runners were held out of SHITCOIN on NATIVE_AGE_UNOBSERVED (4zNvaR +860 % scored 85, 8SvRb9 +347 % scored 85), because a busy
     * coin's create lies behind thousands of its own trades. pump.fun's create_v2 names the mint's "mayhem-state" address for
     * EVERY coin (published program definition), and no trade of an ordinary coin names it again: its signature list is one row, the create.
     * Read on chain 24 Dec for the coins the report had left unproven: 4zNvaR, 8SvRb9, 3hZDcU, B5hLR9, FoZeKd, 3NB4NW, 5CHnBZ, BfaFcj,
     * 6dC6bN, A1LcKs each returned one row; a coin that did trade in Mayhem mode returned its full list with the create last.
     * The row is not trusted by itself: it is proven by the same InitializeMint check as every other birth.
     */
    internal const val MAYHEM_PROGRAM_9727 = "MAyhSmzXzV1pTf7LsNkrNwkWKTo4ougAJ1PPg47MD4e"
    private const val CREATE_ONLY_DONE_9727 = 9
    private val createOnlyAsked9727 = java.util.concurrent.atomic.AtomicLong(0L)
    private val createOnlyFound9727 = java.util.concurrent.atomic.AtomicLong(0L)
    private val createOnlyNone9727 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure: the address create_v2 names for [mint] and an ordinary coin's trades never do, or null for a malformed mint. */
    internal fun createOnlyAccount9727(mint: String): String? = try {
        com.lifecyclebot.network.PumpCurveKeys7269.base58Decode7392(mint.trim())?.takeIf { it.size == 32 }?.let {
            com.lifecyclebot.network.PumpCurveKeys7269.findProgramAddress7392(listOf("mayhem-state".toByteArray(), it), MAYHEM_PROGRAM_9727)
        }
    } catch (_: Throwable) { null }

    /** True when the create-only account answered and the proof has run; false falls through to the reads after it. */
    private fun createOnlyBirth9727(mint: String, state: Progress): Boolean {
        if (state.historyComplete8527 || state.createOnlyAsks9727 >= 2) return false
        val account = createOnlyAccount9727(mint) ?: return false
        state.createOnlyAsks9727++
        val rpcs = try { RuntimeProviderAuthority6685.marketReadCandidates8359(null, "getSignaturesForAddress") } catch (_: Throwable) { emptyList() }
        for (rpc in rpcs) {
            createOnlyAsked9727.incrementAndGet()
            // V5.0.9732 (R038) — phone, 25 Dec (5.0.9729): asked=4023 found=0 notCreateV2=0. This asked for 1,000 rows, the size the day's
            // data budget holds back as research (DataBudget9369.LONG_HISTORY_ROWS_9597), so past the cap no ask left the phone.
            // The account has the coin's create and little else: the short page holds it, and a full one still decides nothing.
            val page = fetchPage(rpc, account, null, SHORT_PAGE_9513) ?: continue
            val scan = scanPage8144(rows8144(page), SHORT_PAGE_9513)
            if (!shortPageEnds9513(scan)) {
                state.createOnlyAsks9727 = CREATE_ONLY_DONE_9727   // not a create_v2 mint, or an unfinished list: the older reads decide
                createOnlyNone9727.incrementAndGet()
                return false
            }
            state.createOnlyAsks9727 = CREATE_ONLY_DONE_9727
            state.first8951 = true
            state.oldestOkSig8418 = scan.oldestOkSignature8418
            state.oldestBlockMs = minOf(state.oldestBlockMs, scan.oldestBlockMs)
            state.lastTouchedMs = System.currentTimeMillis()
            createOnlyFound9727.incrementAndGet()
            proveAndPublish8418(rpc, mint, state)
            return true
        }
        return false
    }

    /** Pure (V5.0.9513): may a short page's [scan] end the birth read (complete history, a successful oldest row with a time)? */
    internal fun shortPageEnds9513(scan: PageScan8144): Boolean =
        scan.complete && scan.oldestOkSignature8418.isNotBlank() && scan.oldestOkSlotNoTime == 0L && scan.oldestBlockMs != Long.MAX_VALUE

    /** True when the short page answered the birth (proof run); false falls through to the oldest-first read. */
    private fun shortPage9513(mint: String, state: Progress): Boolean {
        state.shortAttempts9645++
        val rpcs = try { RuntimeProviderAuthority6685.marketReadCandidates8359(null, "getSignaturesForAddress") } catch (_: Throwable) { emptyList() }
        for (rpc in rpcs) {
            shortAsked9513.incrementAndGet()
            val page = fetchPage(rpc, mint, null, SHORT_PAGE_9513) ?: continue
            state.shortFull9645 = page.length() >= SHORT_PAGE_9513
            val scan = scanPage8144(rows8144(page), SHORT_PAGE_9513)
            if (!shortPageEnds9513(scan)) { shortNotEnded9513.incrementAndGet(); return false }
            shortComplete9513.incrementAndGet()
            state.first8951 = true   // the oldest row is in hand: the 100-credit oldest-first read is not owed
            state.oldestOkSig8418 = scan.oldestOkSignature8418
            state.oldestBlockMs = minOf(state.oldestBlockMs, scan.oldestBlockMs)
            state.lastTouchedMs = System.currentTimeMillis()
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_SHORT_PAGE_9513") } catch (_: Throwable) {}
            proveAndPublish8418(rpc, mint, state)
            return true
        }
        shortNoAnswer9513.incrementAndGet()
        return false
    }

    /** PumpDataCost9513's line: short pages asked / complete (birth answered without the 100-credit read) / not ended (full, empty or untimed) / no rung answered. */
    fun shortPageLine9513(): String = "shortPage9513{asked=${shortAsked9513.get()} complete=${shortComplete9513.get()} " +
        "notEnded=${shortNotEnded9513.get()} noAnswer=${shortNoAnswer9513.get()} rows=$SHORT_PAGE_9513} " +
        "createOnly9727{asked=${createOnlyAsked9727.get()} found=${createOnlyFound9727.get()} notCreateV2=${createOnlyNone9727.get()}} " +
        "birthWait9645{walksHeldForData=${budgetHeld9645.get()} queueGe10s=${slowQueue9645.get()} workerGe10s=${slowRead9645.get()} " +
        "pageRungs{governor=${governorHeld9645.get()} local=${synthetic9645.get()} answered=${pageAnswer9645.get()} failed=${pageFailure9645.get()}}}"

    private fun fetchPage(rpc: String, mint: String, before: String?, limit: Int = PAGE_LIMIT): JSONArray? {
        val opts = JSONObject().put("limit", limit).put("commitment", "confirmed")
        if (!before.isNullOrBlank()) opts.put("before", before)
        val body = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", "birth7441")
            .put("method", "getSignaturesForAddress")
            .put("params", JSONArray().put(mint).put(opts))
        val req = Request.Builder()
            .url(rpc)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        if (!com.lifecyclebot.network.KeylessRpc8359.beforeCall8359(rpc)) {
            governorHeld9645.incrementAndGet()
            return null
        }
        return try {
            HealthAwareHttp.execute(http, req, host = rpcLabel8439(rpc)).use { resp ->
                if (com.lifecyclebot.network.HostCircuitInterceptor.isSyntheticBlock(resp)) {
                    synthetic9645.incrementAndGet()
                    return null
                }
                if (!resp.isSuccessful) {
                    pageFailure9645.incrementAndGet()
                    com.lifecyclebot.network.KeylessRpc8359.afterCall8359(rpc, resp.code)
                    return null
                }
                val root8359 = JSONObject(resp.body?.string().orEmpty())
                // V5.0.8441 — publicnode refuses this indexed method without a key; learned once, its rung leaves the ladder.
                root8359.optJSONObject("error")?.let { e ->
                    com.lifecyclebot.network.KeylessRpc8359.noteRpcError8441(rpc, "getSignaturesForAddress", e.optInt("code", -1), e.optString("message"))
                }
                com.lifecyclebot.network.KeylessRpc8359.afterCall8359(rpc, resp.code, root8359.optJSONObject("error")?.optInt("code", -1) ?: 0)
                val result = if (root8359.optJSONObject("error") == null) root8359.optJSONArray("result") else null
                if (result == null) pageFailure9645.incrementAndGet() else pageAnswer9645.incrementAndGet()
                result
            }
        } catch (_: Throwable) {
            pageFailure9645.incrementAndGet()
            com.lifecyclebot.network.KeylessRpc8359.afterCall8359(rpc, 0)
            null
        }
    }

    /**
     * V5.0.8418 §OLDEST_RETURNED_IS_NOT_CREATION. A history that "ends" on a page is only the history this node kept: a
     * pruned or truncated ledger ends early, and its oldest row is then some later transfer, read as a far younger
     * birth. The creation is proven only by the transaction that ran spl-token / token-2022 InitializeMint or
     * InitializeMint2 on THIS mint. The oldest successful row is fetched; when it initialised the mint its block time is
     * the birth, otherwise what was read stays a lower bound (HISTORY_FLOOR) and the birth stays unproven.
     */
    enum class MintInit8418 { PROVEN, NOT_IN_TRANSACTION, TRANSACTION_UNAVAILABLE }

    private val MINT_INIT_TYPES_8418 = setOf("initializeMint", "initializeMint2")
    private val TOKEN_PROGRAMS_8418 = setOf(
        "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA", "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb",
    )
    private val TOKEN_PROGRAM_NAMES_8418 = setOf("spl-token", "spl-token-2022")

    /** Pure: [tx] (getTransaction "result", jsonParsed) ran InitializeMint / InitializeMint2 on [mint], top level or inner. */
    fun mintInitProof8418(tx: JSONObject?, mint: String): MintInit8418 {
        if (tx == null || mint.isBlank()) return MintInit8418.TRANSACTION_UNAVAILABLE
        if (tx.optJSONObject("meta")?.let { !it.isNull("err") } == true) return MintInit8418.NOT_IN_TRANSACTION
        val ixs = ArrayList<JSONObject>()
        val top = tx.optJSONObject("transaction")?.optJSONObject("message")?.optJSONArray("instructions")
        if (top != null) for (i in 0 until top.length()) top.optJSONObject(i)?.let { ixs.add(it) }
        val inner = tx.optJSONObject("meta")?.optJSONArray("innerInstructions")
        if (inner != null) for (i in 0 until inner.length()) {
            val arr = inner.optJSONObject(i)?.optJSONArray("instructions") ?: continue
            for (j in 0 until arr.length()) arr.optJSONObject(j)?.let { ixs.add(it) }
        }
        for (ix in ixs) {
            val tokenProgram = ix.optString("programId", "") in TOKEN_PROGRAMS_8418 || ix.optString("program", "") in TOKEN_PROGRAM_NAMES_8418
            if (!tokenProgram) continue
            val parsed = ix.optJSONObject("parsed") ?: continue
            if (parsed.optString("type", "") !in MINT_INIT_TYPES_8418) continue
            if (parsed.optJSONObject("info")?.optString("mint", "") == mint) return MintInit8418.PROVEN
        }
        return MintInit8418.NOT_IN_TRANSACTION
    }

    private val initProven8418 = java.util.concurrent.atomic.AtomicLong(0)
    private val initUnproven8418 = java.util.concurrent.atomic.AtomicLong(0)

    private val txFallbackAsked8509 = java.util.concurrent.atomic.AtomicLong(0)
    private val txFallbackFound8509 = java.util.concurrent.atomic.AtomicLong(0)

    /** V5.0.8509 — at most two other rungs (keyless first, then keyed), each one bounded getTransaction. */
    private fun txFromOtherRungs8509(walked: String, signature: String): JSONObject? {
        val others = try { RuntimeProviderAuthority6685.marketReadCandidates8359(null, "getTransaction") } catch (_: Throwable) { emptyList() }
            .filter { it != walked }.take(2)
        for (other in others) {
            txFallbackAsked8509.incrementAndGet()
            val tx = fetchTx8418(other, signature) ?: continue
            txFallbackFound8509.incrementAndGet()
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_MINT_INIT_TX_OTHER_RUNG_8509") } catch (_: Throwable) {}
            return tx
        }
        return null
    }

    /** A mismatched or incomplete transaction is unavailable, never a negative proof for the requested candidate. */
    internal fun matchingTransaction9645(tx: JSONObject?, signature: String): Boolean {
        if (tx == null || signature.isBlank()) return false
        val meta = tx.optJSONObject("meta") ?: return false
        return meta.has("err") && meta.isNull("err") &&
            tx.optJSONObject("transaction")?.optJSONArray("signatures")?.optString(0) == signature
    }

    private fun fetchTx8418(rpc: String, signature: String): JSONObject? {
        val body = JSONObject().put("jsonrpc", "2.0").put("id", "birth8418").put("method", "getTransaction")
            .put("params", JSONArray().put(signature).put(JSONObject().put("encoding", "jsonParsed")
                .put("maxSupportedTransactionVersion", com.lifecyclebot.network.ChainLaunchFeed8179.MARKET_TX_VERSION_9101).put("commitment", "confirmed")))
        val req = Request.Builder().url(rpc).header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        if (!com.lifecyclebot.network.KeylessRpc8359.beforeCall8359(rpc)) { txMiss8717(rpc, "governor"); return null }
        return try {
            HealthAwareHttp.execute(http, req, host = rpcLabel8439(rpc)).use { resp ->
                if (com.lifecyclebot.network.HostCircuitInterceptor.isSyntheticBlock(resp)) { txMiss8717(rpc, "local"); return null }
                if (!resp.isSuccessful) { com.lifecyclebot.network.KeylessRpc8359.afterCall8359(rpc, resp.code); txMiss8717(rpc, "http${resp.code}"); return null }
                val root = JSONObject(resp.body?.string() ?: run { txMiss8717(rpc, "emptyBody"); return null })
                val err = root.optJSONObject("error")
                // V5.0.8717 — a node that does not serve transaction history leaves the getTransaction ladder (as 8441 does
                // for the signature walk); it was asked again for every proof.
                err?.let { e -> com.lifecyclebot.network.KeylessRpc8359.noteRpcError8441(rpc, "getTransaction", e.optInt("code", -1), e.optString("message")) }
                com.lifecyclebot.network.KeylessRpc8359.afterCall8359(rpc, resp.code, err?.optInt("code", -1) ?: 0)
                val tx = root.optJSONObject("result")
                if (err == null && matchingTransaction9645(tx, signature)) tx else {
                    txMiss8717(rpc, when {
                        err != null -> "rpcError${err.optInt("code", -1)}"
                        tx == null -> "nullResult"
                        else -> "unmatchedTransaction"
                    })
                    null
                }
            }
        } catch (t: Throwable) { com.lifecyclebot.network.KeylessRpc8359.afterCall8359(rpc, 0); txMiss8717(rpc, "transport"); null }
    }

    // V5.0.8717 — 8712: initTxPending=1,132, proofRetry=931, other rungs asked 2,264 times and answered none, and nothing
    // recorded WHY a rung returned no transaction (its governor, an HTTP code, an RPC error, a null result). Counted per rung.
    private val txMisses8717 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
    private fun txMiss8717(rpc: String, why: String) {
        txMisses8717.computeIfAbsent("${rpcLabel8439(rpc)}:$why") { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
    }
    private fun txMissLine8717(): String = "txMiss8717{" + txMisses8717.entries.sortedByDescending { it.value.get() }.take(8)
        .joinToString(" ") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } + "}"

    /** A completed read with no successful signature is not a negative creation proof. */
    internal fun rememberCompletedHistory8527(state: Progress, rpc: String): Boolean {
        if (state.oldestOkSig8418.isBlank() || rpc.isBlank()) return false
        state.historyComplete8527 = true
        state.historyRpc8527 = rpc
        return true
    }

    /** Resume the exact candidate proof before applying the signature-page budget. No new page is consumed. */
    internal fun resumeCompletedHistory8527(state: Progress, prove: (String, Progress) -> Unit): Boolean {
        if (!state.historyComplete8527 || state.oldestOkSig8418.isBlank() || state.historyRpc8527.isBlank()) return false
        prove(state.historyRpc8527, state)
        return true
    }

    /**
     * Only this mint's successful signed initialization can supply the missing CreateEvent.
     * A fee payer, metadata creator, late trade, failed transaction or another program's log
     * supplies no creator or sniper observation. Returns true only for the matched event.
     */
    internal fun recoverCreate9310(tx: JSONObject?, mint: String, signature: String,
                                   nowMs: Long = System.currentTimeMillis()): Boolean {
        if (tx == null || signature.isBlank() || mintInitProof8418(tx, mint) != MintInit8418.PROVEN) return false
        val meta = tx.optJSONObject("meta") ?: return false
        if (!meta.has("err") || !meta.isNull("err")) return false
        if (tx.optJSONObject("transaction")?.optJSONArray("signatures")?.optString(0) != signature) return false
        val seconds = tx.optLong("blockTime", 0L)
        if (seconds <= 0L || seconds > Long.MAX_VALUE / 1000L) return false
        val atMs = seconds * 1000L
        if (nowMs - atMs !in 0L..3_600_000L) return false
        val raw = meta.optJSONArray("logMessages") ?: return false
        val logs = List(raw.length()) { raw.optString(it) }
        if (logs.any { it.contains("truncated", ignoreCase = true) }) return false
        for (i in com.lifecyclebot.network.HeliusCurveTape8354.pumpEmitted9105(logs)) {
            val create = com.lifecyclebot.network.ChainLaunchFeed8179.decodeCreateEventLine8840(logs[i]) ?: continue
            if (create.mint != mint || create.creator.isBlank()) continue
            // Publish the signed transaction's contribution before a lane can start its window.
            LaunchWindow9292.rememberCreate9755(mint, create.creator, signature, atMs, tx, logs)
            LaunchFacts8840.recoveredCreate9289(mint, create.creator, signature, atMs)
            return true
        }
        return false
    }

    /** V5.0.8418 — the history reached its end: publish the birth only when its oldest row initialised the mint. */
    private fun proveAndPublish8418(rpc: String, mint: String, state: Progress) {
        // Confirmed/indexed history may lag a newly observed mint. An empty read,
        // or a history containing only failed rows, has no transaction to disprove
        // creation: retry from the head, never impose the truncated-history hour.
        if (!rememberCompletedHistory8527(state, rpc)) {
            progress.remove(mint)
            cooldownUntil[mint] = System.currentTimeMillis() + RETRY_COOLDOWN_MS
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_HISTORY_NOT_INDEXED_8527") } catch (_: Throwable) {}
            return
        }
        val floor = state.oldestBlockMs
        val sig = state.oldestOkSig8418
        // V5.0.8509 — the mint-init transaction is asked of the next market-read rungs when the walking rung returns none.
        // 8507: initTxPending=2,021 of 5,387 walks (the keyless rung that answered getSignaturesForAddress often has no
        // getTransaction for it), resolved=293; each retried every 15 s on the same rung and never proven.
        val tx = fetchTx8418(rpc, sig) ?: txFromOtherRungs8509(rpc, sig)
        val verdict = mintInitProof8418(tx, mint)
        if (verdict == MintInit8418.PROVEN) {
            val txMs = (tx?.optLong("blockTime", 0L) ?: 0L).takeIf { it > 0L }?.let { it * 1000L }
            if (txMs != null) {
                state.oldestBlockMs = minOf(state.oldestBlockMs, txMs)
                recoverCreate9310(tx, mint, sig)
            }
            initProven8418.incrementAndGet()
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_MINT_INIT_PROVEN_8418") } catch (_: Throwable) {}
            publishIfComplete(mint, state)
            if (state.launchFactsOwed9310 && LaunchFacts8840.needsCreateRecovery9310(mint)) {
                // The mint initialization was proven, but its log may be missing or truncated.
                // Retry that exact transaction after the normal cooldown, not its history pages.
                progress[mint] = state
                cooldownUntil[mint] = System.currentTimeMillis() + RETRY_COOLDOWN_MS
            }
            return
        }
        // Unproven: what was read is still a lower bound of the age, never the birth.
        if (floor != Long.MAX_VALUE) AdmissionBirth8144.noteHistoryFloor8144(mint, floor)
        if (verdict == MintInit8418.TRANSACTION_UNAVAILABLE) {
            cooldownUntil[mint] = System.currentTimeMillis() + RETRY_COOLDOWN_MS
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_MINT_INIT_TX_PENDING_8418") } catch (_: Throwable) {}
            return
        }
        initUnproven8418.incrementAndGet()
        progress.remove(mint)
        cooldownUntil[mint] = System.currentTimeMillis() + PAGE_BUDGET_COOLDOWN_MS_7770
        try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_HISTORY_TRUNCATED_UNPROVEN_8418") } catch (_: Throwable) {}
    }

    private fun publishIfComplete(mint: String, state: Progress) {
        val ms = state.oldestBlockMs
        if (ms == Long.MAX_VALUE || ms <= 1_577_836_800_000L) {
            cooldownUntil[mint] = System.currentTimeMillis() + NO_RPC_COOLDOWN_MS
            try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_HYDRATE_NO_BLOCKTIME_7441") } catch (_: Throwable) {}
            return
        }
        try {
            val ctx = com.lifecyclebot.AATEApp.appContextOrNull()
            if (ctx != null) TokenMetaCache.get(ctx).register(mint = mint, creationTimeMs = ms, birthProven8418 = true)   // V5.0.8418 — InitializeMint proven
        } catch (_: Throwable) {}
        AdmissionBirth8144.noteOldestSignature8144(mint, ms)  // V5.0.8144 — in memory too (the meta cache reads disk lazily)
        try { InputLanded9411.landed9411(mint, InputLanded9411.BIRTH_9411) } catch (_: Throwable) {}   // V5.0.9411 — lanes deferred on age run again
        resolved8265.incrementAndGet()
        progress.remove(mint)
        cooldownUntil.remove(mint)
        try { PipelineHealthCollector.labelInc("TOKEN_BIRTH_RPC_RESOLVED_7441") } catch (_: Throwable) {}
    }

    // ── V5.0.9515 §A_LIVE_ASK_IS_WALKED_BEFORE_A_RESTART_RECHECK ──
    // 22:01 capture: a restart queued 2,899 stored rows for proof re-checks (storedBirth8418 unprovenToFloor=2,899) into the
    // same 256-deep newest-first queue as the coins asked now; dropped8287=560 took live asks with them while the hunter
    // dropped 2,468 prints of 120 coins for want of a birth. A re-check now joins the queue's tail, so live asks run first
    // and a full queue drops a re-check before any live ask. A live ask for a mint already waiting as a re-check promotes it.
    private val recheckAsked9515 = java.util.concurrent.atomic.AtomicLong(0L)
    private val droppedRecheck9515 = java.util.concurrent.atomic.AtomicLong(0L)
    private val droppedLive9515 = java.util.concurrent.atomic.AtomicLong(0L)
    private val promoted9515 = java.util.concurrent.atomic.AtomicLong(0L)

    /** A live ask can promote only the queued walk owned by its ticket. */
    private fun promote9515(ticket: BirthHydrationRequests9310.Ticket) {
        val q = pool8287.queue as NewestFirstQueue8509
        if (q.promoteFirstMatching9515 { (it as? Walk8287)?.ticket === ticket }) promoted9515.incrementAndGet()
    }

    private fun isRecheckWalk9515(r: Runnable): Boolean = (r as? Walk8287)?.ticket?.recheck == true

    private fun noteDropped9515(ticket: BirthHydrationRequests9310.Ticket) {
        if (ticket.recheck) droppedRecheck9515.incrementAndGet() else droppedLive9515.incrementAndGet()
    }

    private fun recheckLine9515(): String =
        "recheck9515{asked=${recheckAsked9515.get()} waiting=${pool8287.queue.count(::isRecheckWalk9515)} droppedRecheck=${droppedRecheck9515.get()} " +
            "droppedLive=${droppedLive9515.get()} promoted=${promoted9515.get()}}"
}
