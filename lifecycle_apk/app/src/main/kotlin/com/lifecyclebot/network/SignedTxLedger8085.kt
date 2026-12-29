package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8085 §SIGNED_TX_IDENTITY — the one canonical tracker of every locally signed live Solana transaction.
 *
 * WHY. A signed transaction's id is its first signature, which this wallet computes itself (SolanaSigningEnvelope
 * proves the wallet is the sole signer, so slot 0 is ours). Before 8085 that id existed only if a provider echoed it:
 * a send timeout, a blank JSON-RPC result, an HTTP 200 carrying a JSON-RPC error after another transport had already
 * delivered the bytes, or a confirmation-wait throw all surfaced as "NO_SIGNATURE"/"sendTransaction failed" — and the
 * sell ladder built a SECOND sell (or the buy fell through to a second venue) while the first could still land.
 *
 * CONTRACT. The signature is derived from the signed bytes and persisted (with the bytes, recent blockhash, mint,
 * side, raw quantity, position, intent and route) BEFORE any submission. States: BUILT, SIGNED, SUBMIT_ATTEMPTED,
 * ACCEPTED, CONFIRMED, FAILED_ON_CHAIN, EXPIRED_PROVEN, OUTCOME_UNKNOWN. Provider acknowledgement only moves a row to
 * ACCEPTED; CONFIRMED / FAILED_ON_CHAIN come from signature status, EXPIRED_PROVEN from the blockhash being invalid
 * while the signature is unseen. While a row for (mint, side) is unresolved no other transaction may be signed for it.
 */
object SignedTxLedger8085 {
    enum class State { BUILT, SIGNED, SUBMIT_ATTEMPTED, ACCEPTED, CONFIRMED, FAILED_ON_CHAIN, EXPIRED_PROVEN, OUTCOME_UNKNOWN, SUBMIT_REJECTED }

    /** How one submission attempt ended, provider-side only (never economic truth). */
    enum class Submit { ACCEPTED, REJECTED, UNKNOWN }

    class Entry(
        val signature: String, val signedB64: String, val blockhash: String, val mint: String, val side: String,
        val rawQty: Long, val positionId: String, val intentId: String, val route: String, val createdAtMs: Long,
        @Volatile var state: State, @Volatile var updatedAtMs: Long, @Volatile var acceptedBy: String = "",
        @Volatile var detail: String = "",
        // V5.0.8087 — first real submission time (expiry attribution: sign -> submit -> expiry).
        @Volatile var submittedAtMs8087: Long = 0L,
    ) {
        // Process-local observation only. Never an order key, booking flag or recovery authority.
        internal var partialCall: PartialCall? = null
        /** Restoring bytes restores liability evidence, never an unsent entry's in-memory execution authorization. */
        @Volatile internal var recovered9043: Boolean = false
        // Keep the accounting acknowledgement independent of later provider text.
        @Volatile internal var booked8418 = detail == BOOKED_8418 || detail.endsWith(";" + BOOKED_8418)
        internal var evidenceOnly8418 = false
        val unresolved: Boolean get() = state == State.SIGNED || state == State.SUBMIT_ATTEMPTED ||
            state == State.ACCEPTED || state == State.OUTCOME_UNKNOWN
    }

    internal data class PartialCall(val mint: String, val positionId: String, val opened: Long,
                                    val call: Long, val symbol: String, val reason: String)

    /** The caller's intent for the NEXT signature on this thread (consumed once, so it never leaks to a later send). */
    class Intent(val mint: String, val side: String, val rawQty: Long = 0L, val positionId: String = "", val intentId: String = "", val route: String = "") {
        internal var partialCall: PartialCall? = null
        // Route-local only. Never copied into a signed row or persisted.
        internal var buyLookupDone = false
    }

    private val intent = ThreadLocal<Intent?>()
    private val rows = ConcurrentHashMap<String, Entry>()
    private const val MAX_ROWS = 400

    fun intend(i: Intent) { intent.set(i) }
    fun consumeIntent(): Intent? = intent.get().also { intent.set(null) }

    @Volatile var persister: ((List<Entry>) -> Unit)? = null

    @Synchronized fun record(signature: String, signedB64: String, blockhash: String, i: Intent?, nowMs: Long = System.currentTimeMillis(), requireDurable: Boolean = false): Entry {
        if (i != null) unresolvedFor(i.mint, i.side, exceptSignature = signature)?.let {
            throw SolanaWallet.DuplicateOrderPrevented8085(it.signature, i.side)
        }
        val e = rows[signature] ?: Entry(signature, signedB64, blockhash, i?.mint.orEmpty(), i?.side.orEmpty(), i?.rawQty ?: 0L,
            owner8418(i), i?.intentId.orEmpty(), i?.route.orEmpty(), nowMs, State.SIGNED, nowMs).also {
                // Never rebind an existing signature when a duplicate record arrives.
                if (it.side == "SELL") it.partialCall = i?.partialCall
            }
        rows[signature] = e
        trim(nowMs)
        if (requireDurable) {
            val writer = persister ?: throw IllegalStateException("SIGNED_ORDER_STORAGE_UNAVAILABLE")
            writer(snapshot8094()) // throws before broadcast; retain the signed identity for retry/proof
        } else persist()
        // The ledger is durable before this hook: recovery can reconstruct the exact rung
        // even if the process dies before its own checkpoint. A changed request cannot sign/send.
        if (e.side == "SELL" && e.intentId.startsWith("RUNG9043:") && e.state == State.SIGNED &&
            !com.lifecyclebot.engine.RunnerLive8153.signed9043(e)) {
            e.state = State.SUBMIT_REJECTED // locally proven unsent: the network boundary has not been entered
            e.detail = "RUNG_SIGNATURE_OWNER_MISMATCH_9043"
            persist()
            throw IllegalStateException(e.detail)
        }
        count("TX_SIGNED_SIGNATURE_PERSISTED_8085")
        if (e.side == "SELL") try { com.lifecyclebot.engine.sell.SellRouteSpine8144.onPhase8144(e.mint, "SIGNED") } catch (_: Throwable) {}  // V5.0.8144
        return e
    }

    fun get(signature: String): Entry? = rows[signature]

    /**
     * V5.0.8418 — the position a signed row belongs to. A sell (or top-up) names the open LIVE canonical position it
     * spends from; the id is persisted with the row so a restart's recovery books the outcome to that position.
     */
    @Volatile var liveOwnerResolver8418: ((String) -> String)? = { mint -> com.lifecyclebot.engine.Settlement8418.liveOwnerOf8418(mint) }

    internal fun owner8418(i: Intent?): String {
        if (i == null) return ""
        if (i.positionId.isNotBlank() || i.side != "SELL" || i.mint.isBlank()) return i.positionId
        return try { liveOwnerResolver8418?.invoke(i.mint).orEmpty() } catch (_: Throwable) { "" }
    }

    /**
     * V5.0.8418 — has this attempt already SPENT a buy (a row still unresolved, or chain-confirmed)? A confirmed buy
     * whose booking failed is reconciled from its receipt, never re-sent: retry / resume / a repeated top-up consult this.
     */
    fun attemptSpent8418(attemptId: String): Entry? =
        if (attemptId.isBlank()) null else rows.values.filter {
            it.intentId == attemptId && it.side == "BUY" && (it.unresolved || it.state == State.CONFIRMED) && !isBooked8418(it)
        }.maxByOrNull { it.createdAtMs }

    /** V5.0.8418 — chain-confirmed rows owned by a position whose receipt was never booked (restart: re-queue them). */
    fun confirmedUnbooked8418(): List<Entry> =
        rows.values.filter { needsReceipt8418(it) }

    private const val BOOKED_8418 = "BOOKED_8418"

    /** V5.0.8418 — this row's receipt has been booked to its position (persisted with the row's detail). */
    fun isBooked8418(e: Entry): Boolean = e.booked8418

    /**
     * V5.0.8418 — record that [signature]'s receipt was booked (once). Returns false when it already was. A booked row
     * no longer blocks a later attempt for its owner: the outcome it held is now on the position.
     */
    @Synchronized fun markBooked8418(signature: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val e = rows[signature] ?: return false
        if (isBooked8418(e)) return false
        e.booked8418 = true
        e.detail = (e.detail.take(120) + ";" + BOOKED_8418).trimStart(';')
        e.updatedAtMs = nowMs
        persist()
        return true
    }

    /** Exact dispatch only. Another generation on this mint cannot borrow pending status. */
    fun unresolvedAttempt8198(attemptId: String): Entry? =
        if (attemptId.isBlank()) null else rows.values.firstOrNull {
            it.intentId == attemptId && it.side == "BUY" && it.unresolved
        }


    fun historyFor8090(mint: String): List<Entry> = rows.values.filter { it.mint == mint }

    /** V5.0.8144 — every row (in-memory ledger, resolved + unresolved) for the reconciliation classifier. */
    fun allRows8144(): List<Entry> = rows.values.toList()

    @Synchronized fun transition(signature: String, to: State, detail: String = "", acceptedBy: String = "", nowMs: Long = System.currentTimeMillis()) {
        val e = rows[signature] ?: return
        if (to == State.SUBMIT_ATTEMPTED && e.state == State.SUBMIT_REJECTED &&
            (e.detail == "LAUNCH_OPPORTUNITY_EXPIRED_9043" || e.detail == "LAUNCH_LINEAGE_UNMATCHED_9043"))
            throw com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043(e.detail)
        // terminal chain truth never moves back to a provider-side state
        if (e.state == State.CONFIRMED || e.state == State.FAILED_ON_CHAIN || e.state == State.EXPIRED_PROVEN || e.state == State.SUBMIT_REJECTED) return
        if (to == State.SUBMIT_ATTEMPTED && e.state != State.SIGNED) return
        if (to == State.SUBMIT_ATTEMPTED && e.side == "BUY" && e.recovered9043)
            throw com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043("ENTRY_AUTHORITY_LOST_REVALIDATE_9043")
        if (to == State.SUBMIT_ATTEMPTED && e.side == "BUY") {
            com.lifecyclebot.engine.truth.LaunchSniper8748.dispatchRefusal9043(e.intentId, nowMs)?.let { refusal ->
                // No transport has received this signature: this is a local expired authorization, not a failed fill.
                e.state = State.SUBMIT_REJECTED; e.updatedAtMs = nowMs; e.detail = refusal
                persist(); count(refusal)
                throw com.lifecyclebot.engine.truth.LaunchSniper8748.DispatchRefused9043(refusal)
            }
        }
        if (to == State.OUTCOME_UNKNOWN && e.state == State.ACCEPTED && acceptedBy.isBlank()) { e.detail = detail; return }
        if (e.side == "SELL") stage8087(e.mint, to)
        if (to == State.SUBMIT_ATTEMPTED && e.submittedAtMs8087 == 0L) e.submittedAtMs8087 = nowMs
        if (to == State.EXPIRED_PROVEN) attributeExpiry8087(e, detail, nowMs)
        if (to == State.EXPIRED_PROVEN && e.side == "BUY") try { com.lifecyclebot.engine.LandingMeter8169.noteBuyUnlanded8169(e.mint, nowMs) } catch (_: Throwable) {}  // V5.0.8169
        e.state = to; e.updatedAtMs = nowMs
        try {
            val partial = e.partialCall
            if (partial == null) {
                com.lifecyclebot.engine.truth.ExecTrace9087.onTx9087(e.mint, e.side, to.name, e.route, nowMs, e.signature, e.intentId)
            } else if (to == State.CONFIRMED && partial.mint == e.mint && partial.positionId == e.positionId) {
                // A partial must never update the open full-exit trace, even if its own clocks are missing.
                com.lifecyclebot.engine.truth.ExecTrace9087.confirmedPartial(
                    e.mint, e.positionId, partial.opened, partial.symbol, partial.reason, partial.call,
                    e.createdAtMs, e.submittedAtMs8087, nowMs, e.signature, e.route)
            }
        } catch (_: Throwable) {}
        try { com.lifecyclebot.engine.truth.WorkerBudget9574.onTx9574(e.mint, e.side, to.name, nowMs) } catch (_: Throwable) {}   // V5.0.9574 — a sent buy holds its worker
        if (e.side == "BUY") try { com.lifecyclebot.engine.truth.LaunchCohort8173.noteBuyOutcome8173(e.mint, e.route, to.name, nowMs, e.intentId, e.signature) } catch (_: Throwable) {}  // V5.0.9043 exact signed attempt
        if (detail.isNotBlank()) e.detail = try { com.lifecyclebot.engine.SellLanding8368.mergeDetail8368(e.detail, detail) } catch (_: Throwable) { detail.take(160) }  // V5.0.8368 — an expiry keeps the preflight rejection text
        if (acceptedBy.isNotBlank()) e.acceptedBy = (if (e.acceptedBy.isBlank()) acceptedBy else "${e.acceptedBy},$acceptedBy").take(80)
        if (e.side == "SELL") routeLanding8164(e, to)
        if (e.side == "SELL") try { com.lifecyclebot.engine.sell.EmergencySellRoute8308.onSellState8308(e.mint, e.route, to.name, e.createdAtMs, e.submittedAtMs8087, nowMs) } catch (_: Throwable) {}  // V5.0.8308 — per-route timing
        when (to) {
            State.ACCEPTED -> count("TX_RPC_ACCEPTED_8085")
            State.OUTCOME_UNKNOWN -> count("TX_SUBMIT_OUTCOME_UNKNOWN_8085")
            State.EXPIRED_PROVEN -> count("TX_PROVEN_EXPIRED_8085")
            else -> {}
        }
        persist()
        if (e.side == "SELL" && e.intentId.startsWith("RUNG9043:"))
            try { com.lifecyclebot.engine.RunnerLive8153.ledgerState9043(e) } catch (_: Throwable) { count("RUNG_LEDGER_SYNC_FAILED_9043") }
    }

    /** The unresolved row signed for (mint, side), other than [exceptSignature], or null. */
    fun unresolvedFor(mint: String, side: String, exceptSignature: String = "", nowMs: Long = System.currentTimeMillis()): Entry? {
        if (mint.isBlank()) return null
        return rows.values.filter { it.mint == mint && it.side == side && it.signature != exceptSignature && it.unresolved }.maxByOrNull { it.createdAtMs }
    }

    /**
     * V5.0.9729 — is [signature] proven never to land (failed on chain, expired, or refused before sending), with no other sell of
     * [mint] still open? A failed sell's job kept its dead signature, so the attempt's end read "may still land" and the position
     * stayed CLOSING: 25 Dec DISCOFROG failed at +38.5 s and the retry at +39.1 s was refused ALREADY_CLOSING.
     */
    fun sellDead9729(mint: String, signature: String?): Boolean {
        val s = rows[signature?.trim().orEmpty()]?.state ?: return false
        return (s == State.FAILED_ON_CHAIN || s == State.EXPIRED_PROVEN || s == State.SUBMIT_REJECTED) && unresolvedFor(mint, "SELL") == null
    }

    fun unresolved(nowMs: Long = System.currentTimeMillis()): List<Entry> =
        rows.values.filter { it.unresolved }

    /** Recovery may retry an existing submit, but SIGNED alone is not proof that a first broadcast was authorized. */
    internal fun mayRebroadcast9043(e: Entry): Boolean = e.unresolved && e.state != State.SIGNED

    private fun needsReceipt8418(e: Entry): Boolean =
        e.state == State.CONFIRMED && e.positionId.isNotBlank() && e.mint.isNotBlank() && !isBooked8418(e)

    // Keep the original automatic restore window. Older owned confirmations may already
    // have been applied in-flow. Retain a bounded evidence copy, never requeue it for
    // automatic credit or dispatch. This is not an accounting journal.
    private val review8418 = ConcurrentHashMap<String, Entry>()
    private const val REVIEW_CAP_8418 = 60
    internal fun reviewCount8418(): Int = review8418.size

    private fun forReview8418(e: Entry): Entry = Entry(e.signature, "", e.blockhash, e.mint,
        e.side, e.rawQty, e.positionId, e.intentId, e.route, e.createdAtMs, State.CONFIRMED,
        e.updatedAtMs, e.acceptedBy, e.detail, e.submittedAtMs8087).also {
            it.evidenceOnly8418 = true
            it.booked8418 = false
        }

    private fun trim(nowMs: Long) {
        if (rows.size <= MAX_ROWS) return
        // Retain recent resolved history as well as every unresolved order. Prefer
        // an unbooked owner over expendable history outside the restart window.
        val history = rows.values.filter { !it.unresolved }.sortedByDescending { it.updatedAtMs }
        val excess = rows.size - MAX_ROWS
        var remaining = excess
        // A single history sort, then at most two linear passes over the cold end.
        for (index in history.lastIndex downTo KEEP_RESOLVED_ON_DISK_8094) {
            val e = history[index]
            if (!needsReceipt8418(e) && rows.remove(e.signature, e) && --remaining == 0) return
        }
        for (e in history.asReversed()) {
            if (!rows.remove(e.signature, e)) continue
            if (needsReceipt8418(e)) count("RECEIPT_OWNER_EVICTED_8418")
            if (--remaining == 0) break
        }
    }

    private fun snapshot8094(): List<Entry> {
        val all = rows.values.toMutableList()
        for (e in review8418.values) if (!rows.containsKey(e.signature)) all.add(e)
        return durableRows8094(all)
    }

    private fun persist() { try { persister?.invoke(snapshot8094()) } catch (_: Throwable) { count("LEDGER_PERSIST_FAILED_8418") } }

    fun durableRows8094(all: List<Entry>): List<Entry> {
        val resolved = all.filter { !it.unresolved && !it.evidenceOnly8418 }.sortedByDescending { it.updatedAtMs }
        val active = all.filterTo(ArrayList()) { it.unresolved }
        active.addAll(resolved.take(KEEP_RESOLVED_ON_DISK_8094))
        if (resolved.size <= KEEP_RESOLVED_ON_DISK_8094 && all.size == active.size) return active
        val review = (resolved.asSequence().drop(KEEP_RESOLVED_ON_DISK_8094) +
            all.asSequence().filter { it.evidenceOnly8418 }).filter { needsReceipt8418(it) }
            .distinctBy { it.signature }.sortedByDescending { it.updatedAtMs }
        val ceiling = active.size + REVIEW_CAP_8418
        for (e in review) {
            if (active.size >= ceiling) {
                count("RECEIPT_REVIEW_OVERFLOW_8418")
                break
            }
            active.add(if (e.evidenceOnly8418) e else forReview8418(e))
        }
        return active
    }

    const val KEEP_RESOLVED_ON_DISK_8094 = 60

    // Only text fields containing a separator need encoding. The suffix distinguishes
    // literal sequences in historical rows. Restore percent last to prevent double decode.
    private fun field8418(v: String): String =
        if ('%' !in v && '|' !in v && '\n' !in v && '\r' !in v) v else
            v.replace("%", "%25").replace("|", "%7C").replace("\r", "%0D").replace("\n", "%0A")
    private fun unfield8418(v: String): String =
        if ('%' !in v) v else v.replace("%0A", "\n").replace("%0D", "\r").replace("%7C", "|").replace("%25", "%")

    fun encode(e: Entry): String = listOf(e.signature, if (e.unresolved) e.signedB64 else "", e.blockhash,
        e.mint, e.side, e.rawQty.toString(), e.positionId, e.intentId, e.route, e.createdAtMs.toString(),
        if (e.evidenceOnly8418) "REVIEW_8418" else e.state.name, e.updatedAtMs.toString(), e.acceptedBy,
        e.detail, e.submittedAtMs8087.toString(), if (e.booked8418) "V2_BOOKED" else "V2")
        .joinToString("|") { field8418(it) }

    fun decode(line: String): Entry? = try {
        val parts = line.split('|')
        val v2 = parts.size == 16 && (parts[15] == "V2" || parts[15] == "V2_BOOKED")
        val f = if (v2) parts.map { unfield8418(it) } else parts
        val review = v2 && f[10] == "REVIEW_8418"
        if (f.size < 14) null else Entry(f[0], if (review) "" else f[1], f[2], f[3], f[4], f[5].toLong(),
            f[6], f[7], f[8], f[9].toLong(), if (review) State.CONFIRMED else State.valueOf(f[10]),
            f[11].toLong(), f[12], f[13], f.getOrNull(14)?.toLongOrNull() ?: 0L).also {
                if (v2) it.booked8418 = f[15] == "V2_BOOKED"
                it.evidenceOnly8418 = review
            }
    } catch (_: Throwable) { null }

    /** Publish the entire recovered set before a zero-delay callback can persist a partial set.
     * Never invoke a runner, resolver or storage callback while holding the restore lock. */
    fun restore(lines: List<String>, onRecovered: (Entry) -> Unit = {}): Int {
        val added = ArrayList<Entry>()
        synchronized(this) {
            for (line in lines) {
                val e = decode(line) ?: continue
                e.recovered9043 = true
                if (e.evidenceOnly8418) {
                    if (review8418.size < REVIEW_CAP_8418 && !rows.containsKey(e.signature))
                        review8418.putIfAbsent(e.signature, e)
                    continue
                }
                if (rows.putIfAbsent(e.signature, e) == null) {
                    review8418.remove(e.signature)
                    added.add(e)
                }
            }
        }
        for (e in added) {
            if (e.side == "SELL" && e.intentId.startsWith("RUNG9043:"))
                try { com.lifecyclebot.engine.RunnerLive8153.recovered9043(e) } catch (_: Throwable) { count("RUNG_LEDGER_RECOVERY_FAILED_9043") }
            if (e.unresolved) { count("TX_SIGNATURE_RECOVERED_8085"); try { onRecovered(e) } catch (_: Throwable) {} }
        }
        return added.size
    }

    // ── pure classification (unit-tested) ──

    /**
     * One JSON-RPC sendTransaction reply. [httpOk] is transport success only; acceptance needs a non-blank result
     * equal to the local signature. An "already processed/known" error is acceptance of these exact bytes.
     */
    fun classifyRpcReply(httpOk: Boolean, result: String?, error: String?, localSignature: String): Submit = when {
        !httpOk -> Submit.UNKNOWN
        !result.isNullOrBlank() -> if (result == localSignature) Submit.ACCEPTED else Submit.UNKNOWN
        !error.isNullOrBlank() -> if (alreadyProcessed(error)) Submit.ACCEPTED else Submit.REJECTED
        else -> Submit.UNKNOWN   // HTTP 200 with neither result nor error: not acceptance, not rejection
    }

    fun alreadyProcessed(msg: String): Boolean {
        val m = msg.lowercase()
        return m.contains("already processed") || m.contains("alreadyprocessed") || m.contains("already known")
    }

    /** A later simulation observes a different bank: it cannot disprove an earlier broadcast. */
    fun rejectionIsDefinite(msg: String, otherCopyMaybeDelivered: Boolean, jitoCopySent: Boolean): Boolean =
        !otherCopyMaybeDelivered && !jitoCopySent

    /** Signature unseen + blockhash no longer valid = the transaction can never land. Unknown validity proves nothing. */
    fun expiredProven(statusSeen: Boolean, blockhashValid: Boolean?): Boolean = !statusSeen && blockhashValid == false

    /** V5.0.8094 — a blockhash lives ~150 slots (~60-90 s); 3 minutes is past any landing. */


    /**
     * V5.0.8087 — every proven expiry is attributed: route, signed age at expiry, sign -> submit delay (a stale
     * build signed long after its quote), and whether any provider ever accepted the bytes. 8086 live: 24 proven
     * expiries beside 21 confirmations, with nothing saying which route or which delay produced them.
     */
    private val expiryByRoute8087 = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    private fun attributeExpiry8087(e: Entry, detail: String, nowMs: Long) {
        val route = e.route.ifBlank { "UNKNOWN" }
        val signToSubmitMs = if (e.submittedAtMs8087 > 0L) e.submittedAtMs8087 - e.createdAtMs else -1L
        val ageMs = nowMs - e.createdAtMs
        val accepted = if (e.acceptedBy.isBlank()) "NONE" else e.acceptedBy
        val cause = when {
            signToSubmitMs < 0L -> "NEVER_SUBMITTED"
            signToSubmitMs > 15_000L -> "STALE_AT_SUBMIT"
            e.acceptedBy.isBlank() -> "NO_PROVIDER_ACCEPTED"
            else -> "ACCEPTED_NOT_LANDED"
        }
        expiryByRoute8087.computeIfAbsent("$route|$cause") { java.util.concurrent.atomic.AtomicLong(0) }.incrementAndGet()
        count("TX_EXPIRED_${route}_8087"); count("TX_EXPIRED_CAUSE_${cause}_8087")
        try {
            com.lifecyclebot.engine.ForensicLogger.lifecycle("TX_EXPIRED_ATTRIBUTED_8087",
                "sig=${e.signature.take(16)} mint=${e.mint.take(10)} side=${e.side} route=$route cause=$cause ageMs=$ageMs " +
                    "signToSubmitMs=$signToSubmitMs acceptedBy=$accepted blockhash=${e.blockhash.take(10)} detail=${detail.take(60)}")
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.8164 — a sell's chain outcome reaches the route policy (SellRouteEndpoint8144). Before, the policy heard only
     * HTTP answers: a PumpPortal build counted as OK even when its transaction then expired unseen, so an escalated
     * emergency kept going PumpPortal -> Raydium and never asked Jupiter (5.0.8162 normie: 5 ACCEPTED_NOT_LANDED sells).
     */
    private fun routeLanding8164(e: Entry, to: State) {
        val route = when (e.route.uppercase()) {
            "PUMPPORTAL" -> com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Route8144.PUMPPORTAL
            "RAYDIUM" -> com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Route8144.RAYDIUM
            "JUPITER", "JUPITER_ULTRA" -> com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Route8144.JUPITER
            else -> return
        }
        try {
            when (to) {
                State.EXPIRED_PROVEN -> {
                    com.lifecyclebot.engine.sell.SellRouteEndpoint8144.record8144(
                        e.mint, route, com.lifecyclebot.engine.sell.SellRouteEndpoint8144.Failure8144.UNLANDED, System.currentTimeMillis(),
                    )
                    count("SELL_ROUTE_UNLANDED_${route.name}_8164")
                }
                State.CONFIRMED -> com.lifecyclebot.engine.sell.SellRouteEndpoint8144.landed8164(e.mint, route)
                else -> {}
            }
        } catch (_: Throwable) {}
    }

    /** V5.0.8169 — every row's identity for the per-route landing table (LandingMeter8169). */
    fun landRows8169(): List<com.lifecyclebot.engine.CostLanding8169.LandRow8169> = rows.values.map {
        com.lifecyclebot.engine.CostLanding8169.LandRow8169(it.side, it.route, it.state.name, it.submittedAtMs8087 > 0L, it.acceptedBy)
    }

    /** V5.0.8288 — rows created at/after [sinceMs] as (side, route, state, createdAt), for PumpLanding8288's land rate. */
    fun rows8288(sinceMs: Long): List<com.lifecyclebot.engine.PumpLanding8288.Row8288> =
        rows.values.filter { it.createdAtMs >= sinceMs }.map { com.lifecyclebot.engine.PumpLanding8288.Row8288(it.side, it.route, it.state.name, it.createdAtMs) }

    fun expiryLine8087(): String = expiryByRoute8087.entries.sortedByDescending { it.value.get() }
        .joinToString(" ") { "${it.key}=${it.value.get()}" }.ifBlank { "none" }

    /** V5.0.8087 — one place a live sell's submission / acceptance / chain stage reaches the exit clocks. */
    private fun stage8087(mint: String, to: State) {
        if (mint.isBlank()) return
        try { com.lifecyclebot.engine.sell.SellRouteSpine8144.onPhase8144(mint, to.name) } catch (_: Throwable) {}  // V5.0.8144 — sell spine
        try {
            when (to) {
                State.SUBMIT_ATTEMPTED -> {
                    com.lifecyclebot.engine.truth.ExitTelemetryStamper6732.noteBroadcast7807(mint)
                    com.lifecyclebot.engine.truth.ExitStageTiming7876.onPhase(mint, "TX_SUBMIT_ATTEMPTED")
                }
                State.ACCEPTED -> com.lifecyclebot.engine.truth.ExitStageTiming7876.onPhase(mint, "TX_RPC_ACCEPTED")
                State.CONFIRMED -> com.lifecyclebot.engine.truth.ExitStageTiming7876.onPhase(mint, "SELL_TX_CONFIRMED")
                else -> {}
            }
        } catch (_: Throwable) {}
    }

    private fun count(label: String) { try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(label) } catch (_: Throwable) {} }

    fun statusLine(nowMs: Long = System.currentTimeMillis()): String {
        val by = rows.values.groupingBy { it.state }.eachCount()
        val open = unresolved(nowMs)
        return "rows=${rows.size} ${by.entries.joinToString(",") { "${it.key.name}=${it.value}" }} unresolved=${open.size}" +
            open.take(4).joinToString("") { " [${it.side} ${it.mint.take(6)} ${it.signature.take(10)} ${it.state.name} via=${it.acceptedBy.ifBlank { "-" }}]" } +
            " reviewOnly8418=${reviewCount8418()} expiries=${expiryLine8087()}"
    }

    internal fun resetForTest() { rows.clear(); review8418.clear(); intent.set(null); expiryByRoute8087.clear() }
}
