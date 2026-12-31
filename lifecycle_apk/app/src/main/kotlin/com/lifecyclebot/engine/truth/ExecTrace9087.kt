package com.lifecyclebot.engine.truth

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * V5.0.9087 §EVERY_TRADE_CARRIES_ITS_OWN_CLOCK — owner, 29 Nov 21:02 (chat rule): "all buy and sell decisions must process
 * rapidly so they match the bots decision timing and logic otherwise its always going to lose". And 20:52: analyse each
 * trade, not grouped aggregates.
 *
 * The only execution timing the bot exported was aggregated by exit class (StopLatencyClasses6464, ExitStageTiming7876:
 * 12:18 run, NORMAL_STOP broadcast->confirm avg 16.5 s max 66.7 s, TRAILING_STOP avg 13.1 s max 37.3 s, HARD_STOP 1.1 s,
 * CATASTROPHIC 1.3 s; sellLatency8366 12.1 s), so no single trade in the journal could say where its seconds and its
 * points went (28 Nov: five stops filled 20-28 points past their trigger, -0.085 SOL of the -0.046 SOL net). Each live leg
 * now carries its own clock and prices from the moment the bot decided to the moment the chain confirmed it:
 *   BUY   first lane decision (HeardClock9075) and the heard time -> the buy call -> first submission -> confirmation
 *   SELL  the exit trigger (ExitTelemetryStamper6732) and its reason -> the sell call -> first submission -> confirmation
 * with the price the decision used and how old that price was, the route, and how many submissions it took. Every trade
 * journal row gets them as columns beside its fill price (so "fill vs decision" is per trade), the brief lists the last
 * legs one by one, and the legs are kept in `exec_trace_9087.jsonl` across restarts. Measurement only.
 */
object ExecTrace9087 {
    internal data class SubmittedQuote(val route: String, val quote: Double, val approvedPrice: Double,
                                      val submitMs9465: Long, val callMs9465: Long, val callReason9465: String)
    class Leg9087(val side: String, val mint: String, val symbol: String, val reason: String, val callMs: Long,
                  val decisionPx: Double, val pxAgeMs: Long, val decidedMs: Long, val heardMs: Long,
                  val reference9311: EntryEconomics8329.ApprovedReference9311? = null,
                  val referenceRecorded9311: Boolean = false, val callPriceSource9311: String = "",
                  val attemptId9311: String = "", val candidateVersion9311: Long = 0L, val callObservedAtMs9311: Long = 0L) {
        // `decisionPx` / persisted `px` are the original raw CALL mark, including historical rows. A BUY's decision
        // reference is separately bound to its own sealed ticket; never relabel or overwrite the old raw observation.
        // null = pre-9497 or not a sell. A missing trigger used callMs as the legacy clock origin.
        internal var observedTrigger9497: Boolean? = null
        // Keep the stored call anchor for retries and old journals. A known missing trigger
        // cannot time a decision. Legacy clocks retain their recorded value and remain
        // outside strictFillSpan9564 unless their trigger and send were witnessed.
        internal val reportedDecisionMs9745: Long
            get() = if (side == "SELL" && observedTrigger9497 == false) 0L else decidedMs
        internal var partialPosition: String? = null
        internal var partialOpened = 0L
        internal fun matchesJournal(positionId: String, opened: Long): Boolean =
            partialPosition == null || (positionId.isNotBlank() && partialPosition == positionId && opened > 0 && partialOpened == opened)
        internal var hunter9498: HunterTrace9498.Read? = null
        internal var sheetFence8323: SheetFence8323.Read? = null
        internal fun hunterKey9498() = HunterTrace9498.Key(mint, attemptId9311, candidateVersion9311, decidedMs)
        var confirmedSignature9278 = ""
        internal val sendsBySignature = HashMap<String, SubmittedQuote>()
        @Volatile var submitMs = 0L
        @Volatile var confirmMs = 0L
        @Volatile var route = ""
        @Volatile var submits = 0
        // V5.0.9465 — retain first-send/whole-decision clocks, and bind the successful send to its own signature.
        @Volatile var signatureClockRecorded9465 = true
        @Volatile var confirmedSubmitMs9465 = 0L
        @Volatile var confirmedCallMs9465 = 0L
        @Volatile var confirmedCallReason9465 = ""
        @Volatile var latestCallMs9465 = callMs
        @Volatile var latestCallReason9465 = ""
        @Volatile var calls9465 = 1
        /** V5.0.9114 — a BUY's coin's FIRST lane decision (HeardClock9075). Until 9114 this was the BUY's [decidedMs], so a
         * buy's decision->call read the coin's whole watch time; [decidedMs] is now the buy's own sealed ticket. */
        @Volatile var firstDecidedMs = 0L
        /** V5.0.9114 — the buy ticket's stage clock (EpisodeTrace8395.stageClock9114); "" for a sell or an unbound ticket. */
        @Volatile var stages9114 = ""
        /** V5.0.9115 — every execution step this leg passed after its call ("TOKEN_MAP_OK+0.4s BUY_QUOTE_OK+1.9s ..."). */
        @Volatile var path9115 = ""
        /** V5.0.9190 — the last quote before the send: a BUY's implied USD price per token; a SELL's quoted SOL out. 0 = none. */
        @Volatile var quote9190 = 0.0
        @Volatile var approvedPrice9294 = 0.0
        /** V5.0.9603 — a BUY's admission, kept with the leg: the lane, the door that said yes, the stage read and the coin's
         * share of its own peak at that moment (CoinLife9603.noteAdmit9603). "" for a sell or a buy older than 9603. */
        @Volatile var admit9603 = ""
        /** V5.0.9607 — a BUY's chart read at its admission (ChartDirection9607): the coin's own move over the last 60 s and
         * 5 min, its share of its own high and the state the read gave. "" for a sell or a buy older than 9607. */
        @Volatile var chart9607 = ""
        @Volatile var stage9806 = ""
        /** V5.0.9607 — a SELL's entry basis, read at the sell call while the position was still open: the entry price the
         * stop measured the mark against (the coin's own position) and the ledger's entry beside it, each with its source.
         * 0 / "" = not read (a buy, or a sell older than 9607). Kept on the leg, so a restart cannot blank the row. */
        @Volatile var stopBasis9607 = 0.0
        @Volatile var stopBasisSource9607 = ""
        @Volatile var ledgerEntry9607 = 0.0
        @Volatile var ledgerEntrySource9607 = ""
        private var marks9115 = 0
        private var lastMark9115 = ""
        /** One execution step at [atMs] (a repeat of the last step, or past [MAX_MARKS_9115], is not kept). */
        @Synchronized fun mark9115(label: String, atMs: Long) {
            val l = label.trim().take(40)
            if (l.isBlank() || l == lastMark9115 || marks9115 >= ExecTrace9087.MAX_MARKS_9115 || atMs < callMs) return
            lastMark9115 = l; marks9115++
            val step = "$l+${"%.1f".format(java.util.Locale.US, (atMs - callMs) / 1000.0)}s"
            path9115 = if (path9115.isBlank()) step else "$path9115 $step"
        }
        fun json(): String = JSONObject().apply {
            put("side", side); put("mint", mint); put("sym", symbol); put("reason", reason.take(80)); put("callMs", callMs)
            put("px", decisionPx); put("pxAgeMs", pxAgeMs); put("decidedMs", decidedMs); put("heardMs", heardMs)
            put("submitMs", submitMs); put("confirmMs", confirmMs); put("route", route); put("submits", submits)
            put("confirmedSignature9278", confirmedSignature9278)
            partialPosition?.let { put("partialPosition", it); put("partialOpened", partialOpened) }
            observedTrigger9497?.let { put("observedTrigger9497", it) }
            hunter9498?.let { put("hunter9498", HunterTrace9498.encode(it, hunterKey9498())) }
            sheetFence8323?.let { put("sheetFence8323", JSONObject().put("setup", it.setup).put("use", it.use.name)) }
            put("signatureClockRecorded9465", signatureClockRecorded9465)
            put("confirmedSubmitMs9465", confirmedSubmitMs9465); put("confirmedCallMs9465", confirmedCallMs9465)
            put("confirmedCallReason9465", confirmedCallReason9465); put("calls9465", calls9465)
            put("latestCallMs9465", latestCallMs9465); put("latestCallReason9465", latestCallReason9465)
            put("sends9465", org.json.JSONArray(sendsBySignature.entries.sortedBy { it.value.submitMs9465 }.map { (sig, s) ->
                JSONObject().put("signature", sig).put("submitMs", s.submitMs9465).put("callMs", s.callMs9465)
                    .put("reason", s.callReason9465).put("route", s.route)
                    .put("quote", s.quote.takeIf { it.isFinite() } ?: JSONObject.NULL)
                    .put("approvedPrice", s.approvedPrice.takeIf { it.isFinite() } ?: JSONObject.NULL)
            }))
            put("firstDecidedMs", firstDecidedMs); put("stages9114", stages9114)   // V5.0.9114
            put("path9115", path9115)   // V5.0.9115
            put("admit9603", admit9603)   // V5.0.9603
            put("chart9607", chart9607)   // V5.0.9607
            put("stopBasis9607", stopBasis9607.takeIf { it.isFinite() } ?: JSONObject.NULL); put("stopBasisSource9607", stopBasisSource9607)
            put("ledgerEntry9607", ledgerEntry9607.takeIf { it.isFinite() } ?: JSONObject.NULL); put("ledgerEntrySource9607", ledgerEntrySource9607)
            put("approvedPrice9294", approvedPrice9294.takeIf { it.isFinite() } ?: JSONObject.NULL)
            put("quote9190", quote9190.takeIf { it.isFinite() } ?: JSONObject.NULL)   // V5.0.9190; V5.0.9465 unknown quotes cannot discard a trace.
            put("referenceRecorded9311", referenceRecorded9311)
            put("callPriceSource9311", callPriceSource9311); put("callObservedAtMs9311", callObservedAtMs9311)
            put("attemptId9311", attemptId9311); put("candidateVersion9311", candidateVersion9311)
            reference9311?.let { ref -> put("reference9311", JSONObject().apply {
                put("priceUsd", ref.priceUsd); put("observedAtMs", ref.observedAtMs)
                put("source", ref.source); put("venue", ref.venue); put("basis", ref.basis)
            }) }
        }.toString()
    }

    private const val KEEP_9087 = 3_000
    private const val FILE_9087 = "exec_trace_9087.jsonl"
    private const val LEG_MAX_MS_9087 = 10L * 60_000L
    private val triggers = ConcurrentHashMap<String, Pair<Long, String>>()
    private val open = ConcurrentHashMap<String, Leg9087>()   // "SIDE|mint"
    private const val MAX_SIGNED_BUY_LEGS_9555 = 512
    private const val SIGNED_BUY_LEG_TTL_MS_9555 = 30L * 60_000L
    private val buyByAttempt9555 = LinkedHashMap<Pair<String, String>, Leg9087>()

    private fun rememberBuyAttempt9555(leg: Leg9087) {
        if (leg.attemptId9311.isBlank()) return
        synchronized(buyByAttempt9555) {
            val key = leg.mint to leg.attemptId9311
            buyByAttempt9555.remove(key)
            while (buyByAttempt9555.isNotEmpty()) {
                val first = buyByAttempt9555.entries.first()
                if (buyByAttempt9555.size < MAX_SIGNED_BUY_LEGS_9555 &&
                    leg.callMs - first.value.callMs <= SIGNED_BUY_LEG_TTL_MS_9555) break
                buyByAttempt9555.remove(first.key)
            }
            buyByAttempt9555[key] = leg
        }
    }

    private fun signedBuyLeg9555(mint: String, attemptId: String, nowMs: Long): Leg9087? {
        val current = open["BUY|$mint"]
        if (attemptId.isBlank()) return current?.takeIf { it.attemptId9311.isBlank() }
        return synchronized(buyByAttempt9555) {
            buyByAttempt9555[mint to attemptId]?.takeIf { nowMs - it.callMs in 0L..SIGNED_BUY_LEG_TTL_MS_9555 }
        } ?: current?.takeIf { it.attemptId9311 == attemptId && nowMs - it.callMs in 0L..SIGNED_BUY_LEG_TTL_MS_9555 }
    }

    private fun forgetBuyAttempt9555(leg: Leg9087) {
        if (leg.side != "BUY" || leg.attemptId9311.isBlank()) return
        synchronized(buyByAttempt9555) {
            val key = leg.mint to leg.attemptId9311
            if (buyByAttempt9555[key] === leg) buyByAttempt9555.remove(key)
        }
    }

    private val done = java.util.ArrayDeque<Leg9087>()
    private val loaded = AtomicBoolean(false)

    private fun file9087(): java.io.File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, FILE_9087) } } catch (_: Throwable) { null }

    /** ExitTelemetryStamper6732.noteTrigger7807: the exit condition for [mint] was first actionable at [atMs] ([reason]). */
    fun sellTrigger9087(mint: String, reason: String, atMs: Long): Pair<Long, String>? {
        if (mint.isBlank() || atMs <= 0L) return null
        val stamp = atMs to reason
        // The first actionable trigger owns the clock. A coalesced launch
        // did not install it and cannot withdraw it on a delayed refusal.
        val active = triggers.merge(mint, stamp) { old, new ->
            if (new.first - old.first > LEG_MAX_MS_9087 || new.first < old.first) new else old
        }
        return stamp.takeIf { active === it }
    }

    /** An older worker finishing after consumption cannot erase the next launch,
     * even if the new reason and millisecond happen to be identical. */
    internal fun withdrawLaunch9747(mint: String, stamp: Pair<Long, String>?) {
        if (stamp != null) triggers.computeIfPresent(mint) { _, active -> if (active === stamp) null else active }
    }

    /**
     * V5.0.9142 §A_WITHDRAWN_TRIGGER_IS_NOT_THE_SELLS_DECISION — deep dive (exits): [sellTrigger9087] kept the earliest trigger
     * for [LEG_MAX_MS_9087], but ExitTelemetryStamper6732 withdraws a deferred (held) trigger and clears a cancelled one in
     * its own maps only. Every deliberate hold then read as decided->call latency, and a later different exit inherited the
     * first trigger's reason (owner's 1 Dec Btp94b4R: "FALLBACK_SHITCOIN_TRAILING_STOP" with decided->call 187 s on a
     * DEEP_CATASTROPHE_NET sell). The stamper now withdraws this trace's trigger with its own.
     */
    fun withdrawTrigger9142(mint: String) {
        if (mint.isNotBlank()) triggers.remove(mint)
    }

    /** Executor.liveSell: the sell call for [mint], deciding at [px] (written [pxAtMs]). */
    fun sellStart9087(mint: String, symbol: String, reason: String, px: Double, pxAtMs: Long, nowMs: Long) {
        if (mint.isBlank()) return
        val key = "SELL|$mint"
        val cur = open[key]
        if (cur != null && nowMs - cur.callMs in 0L until LEG_MAX_MS_9087 && cur.confirmMs == 0L) {
            // superseded by V5.0.9465 — keep the original actionable trigger, but record this retry's own call/reason.
            synchronized(cur) {
                if (cur.confirmMs == 0L) { cur.latestCallMs9465 = nowMs; cur.latestCallReason9465 = reason; cur.calls9465++ }
            }
            return
        }
        val trig = triggers.remove(mint)?.takeIf { nowMs - it.first in 0L..LEG_MAX_MS_9087 }
            ?: SellLane9511.floorClock9879(reason, nowMs)?.let { it to reason }
        open[key] = Leg9087("SELL", mint, symbol, trig?.second ?: reason, nowMs, px, if (pxAtMs > 0L) nowMs - pxAtMs else -1L,
            decidedMs = trig?.first ?: nowMs, heardMs = 0L).also {
                it.observedTrigger9497 = trig != null
                it.latestCallReason9465 = reason
                stampStopBasis9607(it)   // V5.0.9607
                it.stage9806 = try { StageTrail9806.atSell(mint) } catch (_: Throwable) { "" }   // V5.0.9806 (R267)
            }
    }

    /**
     * Executor.liveBuy: the buy call for [mint] at [px] (written [pxAtMs]). V5.0.9114 — the buy's decision is its own sealed
     * ticket ([ticketAtMs9114], ExecutableOpenGate's ExecutionIntent.createdAt: the final gate's allow); the coin's first lane
     * decision and heard times (HeardClock9075) are kept beside it. No ticket = decision unknown (0), never the first decision.
     */
    fun buyStart9087(mint: String, symbol: String, lane: String, px: Double, pxAtMs: Long, nowMs: Long, ticketAtMs9114: Long = 0L,
                     stages9114: String = "", intent9311: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent? = null,
                     callPriceSource9311: String = "") {
        if (mint.isBlank()) return
        val ownTicket = intent9311?.takeIf {
            it.mint == mint && it.mode == "LIVE" && it.createdAt == ticketAtMs9114 && it.createdAt in 1L..nowMs &&
                CanonicalLaneIdentity6506.canonical(it.canonicalLane) == CanonicalLaneIdentity6506.canonical(lane)
        }
        val key = "BUY|$mint"
        val cur = open[key]
        // superseded by V5.0.9201 — a call on a NEW sealed ticket is a new decision and opens its own leg; was
        //   "if (cur != null && nowMs - cur.callMs < LEG_MAX_MS_9087 && cur.confirmMs == 0L) return" for every call
        if (cur != null && nowMs - cur.callMs < LEG_MAX_MS_9087 && cur.confirmMs == 0L &&
            // Different attempts can seal in one millisecond. They cannot inherit the prior signal read.
            (ownTicket == null || (ownTicket.attemptId == cur.attemptId9311 &&
                ownTicket.candidateVersion == cur.candidateVersion9311 && ownTicket.createdAt == cur.decidedMs)) &&
            sameDecision9201(cur.decidedMs, ticketAtMs9114.takeIf { it in 1L..nowMs } ?: 0L)) {
            synchronized(cur) {
                if (cur.confirmMs == 0L) {
                    if (ownTicket == null || !ownTicket.fdgAllowed || nowMs < cur.callMs) cur.hunter9498 = null
                    cur.latestCallMs9465 = nowMs; cur.latestCallReason9465 = lane; cur.calls9465++
                }
            }
            return
        }
        if (cur != null && cur.confirmMs == 0L) refusedLegs9201.incrementAndGet()
        val t = try { HeardClock9075.timingForBuy9496(mint, ticketAtMs9114, nowMs) } catch (_: Throwable) { null }
        open[key] = Leg9087("BUY", mint, symbol, lane, nowMs, px, if (pxAtMs > 0L) nowMs - pxAtMs else -1L,
            decidedMs = ticketAtMs9114.takeIf { it in 1L..nowMs } ?: 0L, heardMs = t?.get(0) ?: 0L,
            reference9311 = ownTicket?.let(EntryEconomics8329::approvedReference9311), referenceRecorded9311 = true,
            callPriceSource9311 = callPriceSource9311, attemptId9311 = ownTicket?.attemptId.orEmpty(),
            candidateVersion9311 = ownTicket?.candidateVersion ?: 0L, callObservedAtMs9311 = pxAtMs.takeIf { it > 0L } ?: 0L
        ).also {
            it.firstDecidedMs = t?.get(1) ?: 0L; it.stages9114 = stages9114.take(200); it.latestCallReason9465 = lane
            it.admit9603 = try { CoinLife9603.admitNote9603(mint, lane) } catch (_: Throwable) { "" }
            it.chart9607 = try { ChartDirection9607.lastCompact9607(mint, nowMs) } catch (_: Throwable) { "" }   // V5.0.9607
            if (ownTicket?.canonicalLane == "MOONSHOT") it.hunter9498 = HunterTrace9498.take(ownTicket)
            it.sheetFence8323 = ownTicket?.let(::boundSheetFence8323)
            rememberBuyAttempt9555(it)
        }
    }

    private fun boundSheetFence8323(intent: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent): SheetFence8323.Read? {
        val proof = intent.admissionProof ?: return null
        if (!intent.fdgAllowed || intent.attemptId.isBlank() || intent.candidateVersion <= 0L ||
            intent.mode != "LIVE" || proof.mode != intent.mode || proof.mint != intent.mint ||
            proof.candidateVersion != intent.candidateVersion || proof.atMs <= 0L ||
            intent.createdAt - proof.atMs !in 0L..AdmissionEdge8180.TTL_MS_8180 ||
            CanonicalLaneIdentity6506.canonical(proof.lane) != CanonicalLaneIdentity6506.canonical(intent.canonicalLane)) return null
        return proof.sheetFence8323
    }

    /**
     * Pure (V5.0.9201): does a new buy call on ticket [newTicketMs] continue the open leg decided at [legTicketMs]? The owner's
     * 12:49 export: DRWcFkXp's leg ran 529 s "call->send" across four tickets (two refused, LIVE_BUY_ABORTED +66.6 s and
     * +168.8 s, before the one that filled at +15.84 % over the FIRST decision's price) and BUFFETT/WEIRDCORE/3giek4YM the
     * same; each later ticket is its own final-gate allow with its own price. A retry of the same ticket (TicketRetry8327)
     * or a call with no ticket clock still continues the leg.
     */
    internal fun sameDecision9201(legTicketMs: Long, newTicketMs: Long): Boolean =
        legTicketMs <= 0L || newTicketMs <= 0L || legTicketMs == newTicketMs
    private val refusedLegs9201 = java.util.concurrent.atomic.AtomicLong(0L)

    /** SignedTxLedger8085.transition: a signed [side] transaction of [mint] reached [state] on [route]. */
    fun onTx9087(mint: String, side: String, state: String, route: String, nowMs: Long, signature: String = "",
                 signedAttemptId9555: String? = null) {
        val normalizedSide = side.uppercase()
        // The ledger explicitly supplies intentId (possibly blank). Only unsigned
        // legacy callers omit the field; a signed BUY may not borrow a newer ticket.
        val leg = (if (normalizedSide == "BUY" && signedAttemptId9555 != null)
            signedBuyLeg9555(mint, signedAttemptId9555, nowMs) else open["$normalizedSide|$mint"]) ?: return
        synchronized(leg) {
            if (leg.confirmMs != 0L) return
            when (state) {
                "SUBMIT_ATTEMPTED" -> {
                    // Only Jupiter emits SELL_QUOTE_OK. A direct fallback cannot inherit its SOL estimate.
                    val quote = if (leg.side == "SELL" && !route.equals("JUPITER", true)) 0.0 else leg.quote9190
                    if (signature.isNotBlank()) leg.sendsBySignature.putIfAbsent(signature, SubmittedQuote(route, quote, leg.approvedPrice9294,
                        nowMs, leg.latestCallMs9465, leg.latestCallReason9465))
                    leg.submits++
                    if (leg.submitMs == 0L) leg.submitMs = nowMs
                    if (route.isNotBlank()) leg.route = route
                }
                "CONFIRMED" -> {
                    val sent = if (signature.isBlank()) null else leg.sendsBySignature[signature] ?: return
                    if (sent == null || sent.submitMs9465 !in leg.callMs..nowMs) leg.hunter9498 = null
                    leg.confirmedSignature9278 = signature
                    leg.confirmMs = nowMs
                    leg.route = sent?.route?.ifBlank { route } ?: route.ifBlank { leg.route }
                    if (sent != null) {
                        leg.quote9190 = sent.quote
                        leg.approvedPrice9294 = sent.approvedPrice
                        leg.confirmedSubmitMs9465 = sent.submitMs9465
                        leg.confirmedCallMs9465 = sent.callMs9465
                        leg.confirmedCallReason9465 = sent.callReason9465
                    }
                    open.remove("${leg.side}|$mint", leg)
                    forgetBuyAttempt9555(leg)
                    close9087(leg)
                }
            }
        }
    }

    // The quote in the bank reason is an observation, not the decision. The first evaluation
    // that offered this quarter is separate from the mint-wide trigger used by full exits.
    private data class BankKey(val mint: String, val pid: String, val opened: Long, val reason: String)
    private val bankOffers = object : LinkedHashMap<BankKey, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BankKey, Long>?) = size > 256
    }

    private fun bankMark(reason: String, opened: Long, through: Long): Long? {
        val prefix = com.lifecyclebot.engine.RunnerBank9499.PREFIX
        if (!reason.startsWith(prefix) || opened <= 0L) return null
        val proof = reason.removePrefix(prefix)
        val mark = proof.substringBefore('_').toLongOrNull() ?: return null
        val epoch = proof.substringAfter('_', "").toLongOrNull() ?: return null
        return mark.takeIf { epoch > 0L && mark in opened..through && proof == "${mark}_$epoch" }
    }

    internal fun bankOffer(mint: String, pid: String, opened: Long, reason: String, evaluated: Long) {
        if (mint.isBlank() || pid.isBlank() || bankMark(reason, opened, evaluated) == null) return
        synchronized(bankOffers) { bankOffers.putIfAbsent(BankKey(mint, pid, opened, reason), evaluated) }
    }

    /** V5.0.9925 — a floor sale's own clock (LiveProfitLock9499): how late its floor saw the coin's fall, beside its send timeline. */
    internal fun floorClock9925(l: Leg9087): String {
        if (l.side != "SELL" || !(l.reason.startsWith("COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR") ||
                l.reason.startsWith("COINEXIT_9452_STOP_FLOOR_GREEN_VENUE"))) return ""
        val c = try { com.lifecyclebot.engine.LiveProfitLock9499.clock9925(l.mint, l.decidedMs.takeIf { it > 0L } ?: l.callMs) } catch (_: Throwable) { null }
        return if (c == null) "" else " " + c.line()
    }

    internal fun bankMarkLine(l: Leg9087): String {
        if (l.partialPosition.isNullOrBlank() || l.side != "SELL" || !validSendTimeline9564(l) ||
            l.sendsBySignature[l.confirmedSignature9278]?.callReason9465 != l.reason) return ""
        val mark = bankMark(l.reason, l.partialOpened, l.callMs) ?: return ""
        return " bankMarkMs=$mark markToConfirmMs=${l.confirmMs - mark}"
    }

    // Each row represents only this confirmed signed leg. No mint-level open state, trigger
    // consumption, replacement call, inferred price or synthetic decision. Other failed tries
    // remain in the ledger. A process restart before confirmation leaves the call unknown.
    internal fun confirmedPartial(mint: String, pid: String, opened: Long, symbol: String, reason: String,
                                  called: Long, signed: Long, sent: Long, confirmed: Long, sig: String, route: String) {
        if (mint.isBlank() || pid.isBlank() || sig.isBlank() || opened <= 0L ||
            opened > called || called > signed || signed > sent || sent > confirmed) return
        val decision = synchronized(bankOffers) { bankOffers[BankKey(mint, pid, opened, reason)] }
            ?.takeIf { it in opened..called }
        val leg = Leg9087("SELL", mint, symbol, reason, called, 0.0, -1L, decision ?: 0L, 0L)
        leg.partialPosition = pid
        leg.partialOpened = opened
        leg.observedTrigger9497 = decision != null
        leg.confirmedSignature9278 = sig
        leg.confirmedSubmitMs9465 = sent
        leg.submitMs = sent
        leg.confirmMs = confirmed
        leg.route = route
        leg.submits = 1
        leg.confirmedCallMs9465 = called
        leg.latestCallReason9465 = reason
        leg.confirmedCallReason9465 = reason
        leg.sendsBySignature[sig] = SubmittedQuote(route, 0.0, 0.0, sent, called, reason)
        close9087(leg)
    }

    private fun close9087(leg: Leg9087) {
        synchronized(done) { done.addLast(leg); while (done.size > KEEP_9087) done.removeFirst() }
        try {
            val f = file9087() ?: return
            TraceFile9087.append(f, leg.json(), KEEP_9087 / 2)
        } catch (_: Throwable) {}
    }

    /** A fill can reach memory and the file before the first report reads the file. Merge by signed
     * transaction, side and full mint only. Legacy unsigned rows lack proof of identity. */
    internal fun mergeHistory9487(history: Collection<Leg9087>, current: java.util.ArrayDeque<Leg9087>) {
        val keys = HashSet<Triple<String, String, String>>()
        fun unseen(l: Leg9087): Boolean = l.confirmedSignature9278.isBlank() ||
            keys.add(Triple(l.side, l.mint, l.confirmedSignature9278))
        current.forEach { unseen(it) }
        for (leg in history.toList().asReversed()) {
            if (current.size >= KEEP_9087) break
            if (unseen(leg)) current.addFirst(leg)
        }
    }

    /**
     * V5.0.10001 — every live sale of the last [windowMs], one short line each with its own clock. The report's leg list holds
     * the newest 16 buys and sales only, so Axon's 04:34 floor sale (5.0.9986 live) was gone from the 6:14 report: its trigger,
     * send and how late its floor saw the fall were not shown. Newest first, at most [max] lines.
     */
    fun saleClocks10001(nowMs: Long, windowMs: Long = 6L * 3_600_000L, max: Int = 120): List<String> {
        ensureLoaded9087()
        fun s(a: Long, b: Long) = if (a > 0L && b >= a) "%.1fs".format(java.util.Locale.US, (b - a) / 1000.0) else "-"
        val legs = synchronized(done) { done.toList() }
        return legs.asReversed().asSequence()
            .filter { it.side == "SELL" && it.confirmMs > 0L && nowMs - it.confirmMs in 0L..windowMs }
            .take(max)
            .map { l -> "${l.symbol.take(10)} ${l.reason.take(48)} trigger->confirmed ${s(l.reportedDecisionMs9745, l.confirmMs)} " +
                "call->confirmed ${s(l.callMs, l.confirmMs)} at=${l.confirmMs}" + floorClock9925(l) }
            .toList()
    }

    private fun tail9487(n: Int): List<Leg9087> = synchronized(done) {
        val count = n.coerceIn(0, done.size)
        val rows = ArrayList<Leg9087>(count)
        val it = done.descendingIterator()
        while (rows.size < count && it.hasNext()) rows.add(it.next())
        rows.reverse()
        rows
    }

    /** The ready bit publishes a completed merge. A missing context or failed read is retryable.
     * Never take this lock from close9087 or hold done across file IO. */
    internal inline fun restoreOnce9087(ready: AtomicBoolean, readAndMerge: () -> Boolean) {
        if (ready.get()) return
        synchronized(ready) {
            if (!ready.get() && readAndMerge()) ready.set(true)
        }
    }

    private fun ensureLoaded9087() {
        try {
            restoreOnce9087(loaded) {
                val f = file9087() ?: return@restoreOnce9087 false
                if (!f.isFile) return@restoreOnce9087 !f.exists()
                val legs = java.util.ArrayDeque<Leg9087>()
                f.forEachLine { line ->
                    val leg = try { readLeg9311(JSONObject(line)) } catch (_: Exception) { null }
                    if (leg != null) {
                        if (legs.size == KEEP_9087) legs.removeFirst()
                        legs.addLast(leg)
                    }
                }
                synchronized(done) { mergeHistory9487(legs, done) }
                true
            }
        } catch (_: Exception) {
            // Leave readiness false. A later reader retries the entire bounded merge.
        }
    }

    /** Preserve the raw legacy call mark; a missing sealed reference stays unknown after restart. */
    internal fun readLeg9311(o: JSONObject): Leg9087 {
        val legacyBuy = o.getString("side") == "BUY" && !o.has("firstDecidedMs")
        val ref = o.optJSONObject("reference9311")?.let { r ->
            EntryEconomics8329.ApprovedReference9311(r.optDouble("priceUsd", 0.0), r.optLong("observedAtMs", 0L),
                r.optString("source", ""), r.optString("venue", ""), r.optString("basis", ""))
        }?.takeIf { it.priceUsd.isFinite() && it.priceUsd > 0.0 && it.basis in setOf("NEWER_SEAL", "SEALED_MARK", "BOUND_ADMISSION", "SEAL_FALLBACK") }
        return Leg9087(o.getString("side"), o.getString("mint"), o.optString("sym"), o.optString("reason"), o.getLong("callMs"),
            o.optDouble("px", 0.0), o.optLong("pxAgeMs", -1L), if (legacyBuy) 0L else o.optLong("decidedMs", 0L), o.optLong("heardMs", 0L),
            reference9311 = ref, referenceRecorded9311 = o.optBoolean("referenceRecorded9311", false),
            callPriceSource9311 = o.optString("callPriceSource9311", ""), attemptId9311 = o.optString("attemptId9311", ""),
            candidateVersion9311 = o.optLong("candidateVersion9311", 0L), callObservedAtMs9311 = o.optLong("callObservedAtMs9311", 0L)).also {
            it.confirmedSignature9278 = o.optString("confirmedSignature9278", "")
            if (o.has("partialPosition") || o.has("partialOpened")) {
                it.partialPosition = o.optString("partialPosition", "")
                it.partialOpened = o.optLong("partialOpened", 0L)
            }
            it.firstDecidedMs = if (legacyBuy) o.optLong("decidedMs", 0L) else o.optLong("firstDecidedMs", 0L)
            it.stages9114 = o.optString("stages9114", ""); it.path9115 = o.optString("path9115", "")
            it.admit9603 = o.optString("admit9603", "")
            it.chart9607 = o.optString("chart9607", "")
            it.stopBasis9607 = o.optDouble("stopBasis9607", 0.0); it.stopBasisSource9607 = o.optString("stopBasisSource9607", "")
            it.ledgerEntry9607 = o.optDouble("ledgerEntry9607", 0.0); it.ledgerEntrySource9607 = o.optString("ledgerEntrySource9607", "")
            it.submitMs = o.optLong("submitMs", 0L); it.confirmMs = o.optLong("confirmMs", 0L)
            it.route = o.optString("route"); it.submits = o.optInt("submits", 0)
            it.approvedPrice9294 = o.optDouble("approvedPrice9294", 0.0); it.quote9190 = o.optDouble("quote9190", 0.0)
            it.observedTrigger9497 = o.opt("observedTrigger9497") as? Boolean

            it.signatureClockRecorded9465 = o.optBoolean("signatureClockRecorded9465", false)
            it.confirmedSubmitMs9465 = o.optLong("confirmedSubmitMs9465", 0L); it.confirmedCallMs9465 = o.optLong("confirmedCallMs9465", 0L)
            it.confirmedCallReason9465 = o.optString("confirmedCallReason9465", ""); it.calls9465 = o.optInt("calls9465", 0)
            it.latestCallMs9465 = o.optLong("latestCallMs9465", 0L); it.latestCallReason9465 = o.optString("latestCallReason9465", "")
            val sends = o.optJSONArray("sends9465")
            if (sends != null) for (i in 0 until sends.length()) sends.optJSONObject(i)?.let { s ->
                val sig = s.optString("signature", "")
                if (sig.isNotBlank()) it.sendsBySignature.putIfAbsent(sig, SubmittedQuote(s.optString("route", ""),
                    s.optDouble("quote", 0.0), s.optDouble("approvedPrice", 0.0), s.optLong("submitMs", 0L),
                    s.optLong("callMs", 0L), s.optString("reason", "")))
            }
            o.optJSONObject("sheetFence8323")?.let { read ->
                if (sheetReceiptSigned8323(it)) {
                    it.sheetFence8323 = SheetFence8323.decode(read.optString("setup"), read.optString("use"))
                }
            }
            if (it.side == "BUY" && it.reason == "MOONSHOT" && o.has("hunter9498") &&
                it.decidedMs in 1L..it.callMs && it.confirmedSignature9278.isNotBlank() &&
                it.sendsBySignature[it.confirmedSignature9278]?.submitMs9465 == it.confirmedSubmitMs9465 &&
                it.confirmedSubmitMs9465 in it.callMs..it.confirmMs) {
                it.hunter9498 = HunterTrace9498.decode(o.optJSONObject("hunter9498"), it.hunterKey9498())
            }
        }
    }

    /** Legacy multi-send legs cannot reveal which signature owned their first send timestamp. Unknown is not zero. */
    internal fun confirmedSendAt9465(leg: Leg9087): Long {
        if (leg.confirmedSignature9278.isBlank()) return 0L
        val exact = leg.confirmedSubmitMs9465
        if (exact > 0L && exact >= leg.callMs && exact <= leg.confirmMs) return exact
        return if (!leg.signatureClockRecorded9465 && leg.submits == 1 && leg.submitMs >= leg.callMs &&
            leg.submitMs > 0L && leg.confirmMs >= leg.submitMs) leg.submitMs else 0L
    }

    internal fun sendClockBasis9465(leg: Leg9087): String = when {
        confirmedSendAt9465(leg) <= 0L -> "UNKNOWN_CONFIRMED_SIGNATURE_SEND"
        leg.confirmedSubmitMs9465 == confirmedSendAt9465(leg) -> "EXACT_CONFIRMED_SIGNATURE"
        else -> "LEGACY_SINGLE_SIGNED_SEND"
    }

    private fun decisionPrice9311(leg: Leg9087): Double = if (leg.side == "BUY") leg.reference9311?.priceUsd ?: 0.0 else leg.decisionPx
    private fun callObservedAt9311(leg: Leg9087): Long = leg.callObservedAtMs9311.takeIf { it > 0L }
        ?: if (leg.pxAgeMs >= 0L && leg.callMs > leg.pxAgeMs) leg.callMs - leg.pxAgeMs else 0L
    private fun decisionObservedAt9311(leg: Leg9087): Long = if (leg.side == "BUY") leg.reference9311?.observedAtMs ?: 0L else callObservedAt9311(leg)
    private fun decisionAge9311(leg: Leg9087): Long = decisionObservedAt9311(leg).let { if (it > 0L && it <= leg.callMs) leg.callMs - it else -1L }
    private fun referenceBasis9311(leg: Leg9087): String = if (leg.partialPosition != null) "UNKNOWN"
        else if (leg.side != "BUY") "SELL_CALL_MARK"
        else leg.reference9311?.basis ?: if (leg.referenceRecorded9311) "UNKNOWN" else "LEGACY_CALL_MARK"

    // ── V5.0.9187 §PAPER_BUYS_AT_THE_PRICE_LIVE_GOT — owner, 2 Dec 14:54-14:55: no SOL left, paper is the only test bed, and he
    //    has asked more than once for paper to trade like live. The owner's 12:49 export: live BUY fill vs decision price
    //    +8.06 % (Warren), +15.84 % (BUFFETT), -0.50 % (Coin), and on 1 Dec +2.60 / +9.13 / +1.55 / +5.45 / -0.69 / +1.63 /
    //    -4.04 / -15.27 / ... ; paper filled at the decision price plus its pool-impact model only. The paper buy now also pays
    //    the measured live drift: the mean fill-vs-decision of the last live buys (the lane's own when it has [MIN_N_9187],
    //    else every lane's), each joined from its confirmed BUY leg to the canonical LIVE position it opened. ──
    internal const val MIN_N_9187 = 8
    internal const val LAST_N_9187 = 30
    private const val DRIFT_CACHE_MS_9187 = 5L * 60_000L
    @Volatile private var drift9187: Pair<Long, Map<String, Double>>? = null

    /** Pure: one live buy's fill against its decision price, in %, bounded to [-50, +100]; null when either is not a price. */
    internal fun drift9187(decisionPx: Double, fillPx: Double): Double? =
        if (decisionPx.isFinite() && fillPx.isFinite() && decisionPx > 0.0 && fillPx > 0.0)
            ((fillPx / decisionPx - 1.0) * 100.0).coerceIn(-50.0, 100.0) else null

    /** Pure: each lane's mean of its last [LAST_N_9187] drifts with at least [MIN_N_9187], and "*" over every lane. */
    internal fun laneMeans9187(rows: List<Pair<String, Double>>): Map<String, Double> {
        val out = HashMap<String, Double>()
        rows.groupBy { it.first }.forEach { (lane, xs) ->
            val last = xs.takeLast(LAST_N_9187).map { it.second }
            if (last.size >= MIN_N_9187) out[lane] = last.average()
        }
        val all = rows.takeLast(LAST_N_9187).map { it.second }
        if (all.size >= MIN_N_9187) out["*"] = all.average()
        return out
    }

    /** The live buys' (lane, drift %), oldest first: each confirmed BUY leg joined to one uniquely signed LIVE receipt. */
    private fun liveDrifts9187(): List<Pair<String, Double>> {
        ensureLoaded9087()
        val legs = synchronized(done) { done.filter { it.side == "BUY" && it.confirmMs > 0L && decisionPrice9311(it) > 0.0 } }
        if (legs.isEmpty()) return emptyList()
        val pos = livePositions9603(legs)
        return legs.sortedBy { it.confirmMs }.mapNotNull { l ->
            val p = pos.buy(l) ?: return@mapNotNull null
            drift9187(decisionPrice9311(l), p.entryPriceUsd)?.let { l.reason.trim().uppercase() to it }
        }
    }

    internal data class LegMoney9607(val entryPriceUsd: Double, val entryPriceSource: String, val entryCostSol: Double,
                                    val realizedProceedsSol: Double = Double.NaN, val feesSol: Double = Double.NaN,
                                    val closed: Boolean = false, val positionId: String = "", val eventMs: Long = 0L)
    internal const val SAVED_EVENT_SOURCE_9607 = "SAVED_BUY_EVENT_6464"
    internal const val NO_BUY_EVENT_SOURCE_9607 = "NO_SAVED_BUY_EVENT"
    private const val JOIN_WINDOW_MS_9607 = 180_000L

    // Index only the mints in this report. Read other live rows once more to detect
    // identity conflicts, including a second claim outside the displayed cohort.
    private class MoneySource9607(events: List<EconomicEventSchema6464.Event>, legs: List<Leg9087>) {
        private val signed = HashMap<String, EconomicEventSchema6464.Event>()
        private val lots = HashMap<String, MutableList<EconomicEventSchema6464.Event>>()
        private val invalid = HashSet<String>()

        private fun signature(e: EconomicEventSchema6464.Event): String = when (e) {
            is EconomicEventSchema6464.Buy -> when {
                e.idempotencyKey.startsWith("buy_live_tx_") -> e.idempotencyKey.removePrefix("buy_live_tx_")
                e.idempotencyKey.startsWith("buy:") -> e.idempotencyKey.removePrefix("buy:")
                else -> ""
            }
            is EconomicEventSchema6464.Sell -> e.confirmedSignature8422
        }

        init {
            val mints = legs.mapTo(HashSet()) { it.mint }
            val keys = HashMap<String, String>()
            for (e in events) {
                if (!e.mode.equals("live", true) || e.mint !in mints) continue
                val id = e.positionId
                if (id.isBlank() || e.idempotencyKey.isBlank() || e.atMs <= 0L) invalid.add(id)
                val lot = lots.getOrPut(id) { ArrayList() }
                if (lot.isNotEmpty() && lot.first().mint != e.mint) invalid.add(id)
                lot.add(e)
                keys.put(e.idempotencyKey, id)?.let { invalid.add(it); invalid.add(id) }
                val sig = signature(e)
                if (sig.isNotBlank()) signed.put(sig, e)?.let { invalid.add(it.positionId); invalid.add(id) }
            }
            for (e in events) {
                if (!e.mode.equals("live", true) || e.mint in mints) continue
                if (e.positionId in lots) invalid.add(e.positionId)
                keys[e.idempotencyKey]?.let { invalid.add(it) }
                signed[signature(e)]?.let { invalid.add(it.positionId) }
            }
        }

        private fun receipt(leg: Leg9087): EconomicEventSchema6464.Event? {
            val sig = leg.confirmedSignature9278
            if (leg.confirmMs <= 0L || leg.mint.isBlank() || sig.isBlank() || sig.trim() != sig) return null
            return signed[sig]?.takeIf { it.mint == leg.mint && it.positionId !in invalid }
        }

        fun buy(leg: Leg9087): LegMoney9607? {
            if (leg.side != "BUY") return null
            val b = receipt(leg) as? EconomicEventSchema6464.Buy ?: return null
            return entry9607(b, SAVED_EVENT_SOURCE_9607)
        }

        fun sale(leg: Leg9087): LegMoney9607? {
            if (leg.side != "SELL") return null
            val sale = receipt(leg) as? EconomicEventSchema6464.Sell ?: return null
            // A partial trace is bound to a position before it is persisted. A signature
            // on another lot of the same mint cannot prove this row's proceeds.
            if (leg.partialPosition != null || leg.partialOpened != 0L) {
                if (leg.partialPosition != sale.positionId || leg.partialOpened !in 1L..leg.callMs ||
                    sale.atMs < leg.partialOpened) return null
            }
            val lot = lots[sale.positionId] ?: return null
            var scale = -1
            var tokens = 0.0
            var weighted = 0.0
            var cost = 0.0
            var basis = 0.0
            var gross = 0.0
            var fees = 0.0
            val times = HashSet<Long>()
            for (e in lot) {
                if (e.atMs > sale.atMs) continue
                if (!times.add(e.atMs)) return null
                when (e) {
                    is EconomicEventSchema6464.Buy -> {
                        if (!validEntry9607(e) || (scale >= 0 && scale != e.quantityScale)) return null
                        scale = e.quantityScale
                        val raw = e.filledQty.toDouble()
                        tokens += raw
                        weighted += raw * e.fillPrice
                        cost += e.executedCostSol + e.entryFeesSol
                        fees += e.entryFeesSol
                    }
                    is EconomicEventSchema6464.Sell -> {
                        if (e !== sale && !e.partial) return null
                        if (e.confirmedSignature8422.isBlank() || e.confirmedSignature8422.trim() != e.confirmedSignature8422 ||
                            e.basisDerived8418 || e.soldQty.signum() <= 0 || e.allocatedCostBasisSol <= 0 ||
                            e.grossProceedsSol < 0 || e.exitFeesSol < 0 || !e.netProceedsSol.isFinite() ||
                            e.netProceedsSol < 0 || kotlin.math.abs(e.grossProceedsSol - e.exitFeesSol - e.netProceedsSol) > 1e-9) return null
                        basis += e.allocatedCostBasisSol
                        gross += e.grossProceedsSol
                        fees += e.exitFeesSol
                    }
                }
            }
            if (!cost.isFinite() || !tokens.isFinite() || !weighted.isFinite() ||
                !gross.isFinite() || !basis.isFinite() || !fees.isFinite()) return null
            // This is a recorded gross prefix. Whole-lot reconciliation remains in GrowthCash9528.
            return LegMoney9607(if (tokens > 0) weighted / tokens else Double.NaN,
                if (tokens > 0) SAVED_EVENT_SOURCE_9607 else NO_BUY_EVENT_SOURCE_9607,
                if (tokens > 0) cost else basis, gross, fees, !sale.partial, sale.positionId, sale.atMs)
        }
    }

    private fun validEntry9607(b: EconomicEventSchema6464.Buy) =
        b.fillPrice.isFinite() && b.fillPrice > 0 && b.filledQty.signum() > 0 && b.quantityScale in 0..18 &&
            b.executedCostSol > 0 && b.entryFeesSol >= 0 && (b.executedCostSol + b.entryFeesSol).isFinite()

    private fun entry9607(b: EconomicEventSchema6464.Buy, source: String): LegMoney9607? =
        if (!validEntry9607(b)) null else LegMoney9607(b.fillPrice, source, b.executedCostSol + b.entryFeesSol,
            feesSol = b.entryFeesSol, positionId = b.positionId, eventMs = b.atMs)

    // Preserve the legacy unsigned price lookup for historical callers only. Live
    // report and drift consumers call the signed index directly and never consume this estimate.
    internal fun buyMoney9607(leg: Leg9087, events: List<EconomicEventSchema6464.Event>): LegMoney9607? {
        if (leg.side != "BUY" || leg.confirmMs <= 0L || leg.mint.isBlank()) return null
        if (leg.confirmedSignature9278.isNotEmpty()) return MoneySource9607(events, listOf(leg)).buy(leg)
        val only = events.asSequence().filterIsInstance<EconomicEventSchema6464.Buy>().singleOrNull {
            it.mode.equals("live", true) && it.mint == leg.mint && it.atMs > 0L &&
                kotlin.math.abs(it.atMs - leg.confirmMs) <= JOIN_WINDOW_MS_9607
        } ?: return null
        return entry9607(only, "UNSIGNED_TIME_ESTIMATE")?.copy(positionId = "", eventMs = 0L,
            entryCostSol = Double.NaN, feesSol = Double.NaN)
    }

    internal fun sellMoney9607(leg: Leg9087, events: List<EconomicEventSchema6464.Event>) =
        MoneySource9607(events, listOf(leg)).sale(leg)

    private fun livePositions9603(legs: List<Leg9087>): MoneySource9607 = MoneySource9607(
        try { EconomicEventSchema6464.snapshot().filter { it.mode.equals("live", ignoreCase = true) } } catch (_: Throwable) { emptyList() },
        legs)

    /** Read at the sell call: the entry the stop measures against (the coin's own position) and the ledger's entry. */
    private fun stampStopBasis9607(leg: Leg9087) {
        try {
            com.lifecyclebot.engine.BotService.status.tokens[leg.mint]?.position?.let { p ->
                if (p.entryPrice.isFinite() && p.entryPrice > 0.0) { leg.stopBasis9607 = p.entryPrice; leg.stopBasisSource9607 = p.entryPriceSource.take(40) }
            }
        } catch (_: Throwable) {}
        try {
            CanonicalPositionAuthority6441.openPositions().filter { it.mint == leg.mint && it.mode.equals("live", ignoreCase = true) && it.entryPriceUsd > 0.0 }
                .maxByOrNull { it.openedAtMs }?.let { p -> leg.ledgerEntry9607 = p.entryPriceUsd; leg.ledgerEntrySource9607 = p.entryPriceSource.take(40) }
        } catch (_: Throwable) {}
    }

    /** Pure: a SELL [leg]'s entry basis as read at its call; "" for a buy. "?" = not read, never 0. */
    internal fun stopBasis9607(leg: Leg9087): String = if (leg.side != "SELL") "" else
        " stopBasis9607{stopEntry=${usd9604(leg.stopBasis9607)}${if (leg.stopBasisSource9607.isNotBlank()) "(${leg.stopBasisSource9607.take(32)})" else ""} " +
            "triggerVsStopEntry=${pct9604(leg.decisionPx, leg.stopBasis9607)} ledgerEntry=${usd9604(leg.ledgerEntry9607)}" +
            "${if (leg.ledgerEntrySource9607.isNotBlank()) "(${leg.ledgerEntrySource9607.take(32)})" else ""}}"

    /**
     * Pure: a BUY [leg]'s prices in one piece. The decision price is the sealed ticket's (its basis named), the call price
     * is the mark the executor was called at, the quote is the last quote before the send, and [fillPx] is the entry price
     * of the position the buy opened ([fillSource] says where that price came from). "?" = not recorded, never 0.
     */
    internal fun buyPrice9603(leg: Leg9087, fillPx: Double, fillSource: String = "", stakeSol: Double = Double.NaN): String {
        fun against(base: Double) = pct9604(fillPx, base)
        val decision = decisionPrice9311(leg)
        return " price9603{decision=${usd9604(decision)}(${referenceBasis9311(leg)}) call=${usd9604(leg.decisionPx)} quote=${usd9604(leg.quote9190)} " +
            "fill=${usd9604(fillPx)}${if (fillSource.isNotBlank()) "(${fillSource.take(32)})" else ""} fillVsDecision=${against(decision)} " +
            "fillVsCall=${against(leg.decisionPx)} fillVsQuote=${against(leg.quote9190)}" +
            (if (stakeSol.isFinite() && stakeSol > 0.0) " stakeSol=${"%.4f".format(java.util.Locale.US, stakeSol)}" else "") + "}" +
            " admit9603{${leg.admit9603.ifBlank { "not recorded" }}}" +
            " chart9607{${leg.chart9607.ifBlank { "not recorded" }}}"   // V5.0.9607
    }

    // ── V5.0.9604 §EVERY_LIVE_SELL_ROW_SHOWS_ITS_PRICES — the other half of 9603's question. 17 Dec 19:38: DuQSvq was sold
    //    46 s after its buy by a -9 % stop and booked -12.2 %; 62d38G, TwEp1d and Matrioshka booked -10.6 to -13.4 % with the
    //    tape at the price they were bought at. The stop measures the mark against the entry; the SELL row printed neither,
    //    so "the mark the stop read was below the entry at once" could not be told from "the fill was dear" or "costs took
    //    it". Each SELL row now prints the entry it was held at, the mark the sell was called at, and the position's SOL. ──
    private fun usd9604(v: Double) = if (v.isFinite() && v > 0.0) java.math.BigDecimal(v).round(java.math.MathContext(4)).stripTrailingZeros().toPlainString() else "?"
    private fun pct9604(px: Double, base: Double) = if (base.isFinite() && base > 0.0 && px.isFinite() && px > 0.0)
        "%+.2f%%".format(java.util.Locale.US, (px / base - 1.0) * 100.0) else "?"

    /**
     * Pure: a SELL [leg]'s prices in one piece. [entryPx] is the entry price of the position it sold from ([entrySource]
     * says where that price came from), the trigger is the mark the sell was called at (the price its stop or target read),
     * and the SOL figures are that position's recorded gross totals so far ([closed] = fully sold). "?" = not recorded, never 0.
     */
    internal fun sellPrice9604(leg: Leg9087, entryPx: Double, entrySource: String = "", costSol: Double = Double.NaN,
                               proceedsSol: Double = Double.NaN, feesSol: Double = Double.NaN, closed: Boolean = false): String {
        fun sol(v: Double) = if (v.isFinite() && v >= 0.0) "%.4f".format(java.util.Locale.US, v) else "?"
        val whole = closed && costSol.isFinite() && costSol > 0.0 && proceedsSol.isFinite() && proceedsSol >= 0.0
        return " sell9604{entry=${usd9604(entryPx)}${if (entrySource.isNotBlank()) "(${entrySource.take(32)})" else ""} trigger=${usd9604(leg.decisionPx)} " +
            "triggerVsEntry=${pct9604(leg.decisionPx, entryPx)} position{costSol=${sol(costSol)} proceedsSol=${sol(proceedsSol)} feesSol=${sol(feesSol)} " +
            "${if (closed) "closed" else if (proceedsSol.isFinite()) "open" else "unknown"} proceedsVsCost=${if (whole) "%+.2f%%".format(java.util.Locale.US, (proceedsSol / costSol - 1.0) * 100.0) else "?"}}}"
    }

    /**
     * The measured live fill drift (%) by lane, cached 5 min. superseded by V5.0.9197 — a paper buy fills at its own Jupiter
     * quote or is not bought, so the drift is measured and shown, never charged; was "fun paperDriftPct9187(lane: String, ...)".
     */
    private fun means9187(nowMs: Long = System.currentTimeMillis()): Map<String, Double> {
        val c = drift9187
        return if (c != null && nowMs - c.first in 0L..DRIFT_CACHE_MS_9187) c.second
            else (try { laneMeans9187(liveDrifts9187()) } catch (_: Throwable) { emptyMap() }).also { drift9187 = nowMs to it }
    }

    fun line9187(): String {
        val m = means9187()
        return "liveFillDrift9187[means{${m.entries.joinToString(",") { "${it.key}=${"%+.2f".format(java.util.Locale.US, it.value)}%" }.ifBlank { "-" }}} " +
            "rule=the mean live fill-vs-decision of the last $LAST_N_9187 live buys with sealed approved references (lane's own at n>=$MIN_N_9187, else all lanes); paper fills at its own quote]"
    }

    /**
     * V5.0.9574 R159 — every (signature, mint) of a [side] leg this bot sent that confirmed on chain, from memory and
     * `exec_trace_9087.jsonl` (kept across restarts). OwnerManualHoldings7976 reads it: BOWIE (23:37) confirmed here but
     * its fill was never booked, and the wallet scan ruled it the owner's hand buy.
     */
    fun confirmedSends9574(side: String): List<Pair<String, String>> {
        ensureLoaded9087()
        return synchronized(done) { done.filter { it.side == side && it.confirmedSignature9278.isNotBlank() }
            .map { it.confirmedSignature9278 to it.mint } }
    }

    /** Only the signed terminal leg already observed in this process or restored.
     * No disk load, timestamp approximation or first-send fallback during close. */
    internal fun uniqueFullExit(mint: String, signature: String): Leg9087? = synchronized(done) {
        if (mint.isBlank() || signature.isBlank()) return@synchronized null
        done.singleOrNull { it.side == "SELL" && it.confirmedSignature9278 == signature }
            ?.takeIf { it.mint == mint && it.partialPosition == null && it.partialOpened == 0L }
    }

    /** A partial and a final sale of one mint can confirm seconds apart. Only the same signed transaction identifies a journal row. */
    fun journalLeg9278(mint: String, side: String, signature: String): Leg9087? {
        if (signature.isBlank()) return null
        ensureLoaded9087()
        val legSide = if (side.contains("SELL", ignoreCase = true)) "SELL" else "BUY"
        return synchronized(done) { done.lastOrNull { it.mint == mint && it.side == legSide && it.confirmedSignature9278 == signature } }
    }

    /** The leg of [mint]'s [side] whose confirmation lies nearest the journal row's [rowTs] (within 3 min). */
    fun legFor9087(mint: String, side: String, rowTs: Long): Leg9087? {
        ensureLoaded9087()
        val s = if (side.uppercase().contains("SELL")) "SELL" else "BUY"
        return synchronized(done) { done.filter { it.mint == mint && it.side == s && kotlin.math.abs(it.confirmMs - rowTs) <= 180_000L } }
            .minByOrNull { kotlin.math.abs(it.confirmMs - rowTs) }
    }

    /** Trace-only: a quote from a sealed LIVE attempt may update only that attempt's own leg. */
    internal fun noteSealedBuyQuote9190(intent: com.lifecyclebot.engine.ExecutableOpenGate.ExecutionIntent,
                                       value: Double, approvedPrice: Double, nowMs: Long) {
        if (intent.mode != "LIVE" || intent.attemptId.isBlank() || intent.candidateVersion <= 0L ||
            intent.createdAt <= 0L || !value.isFinite() || value <= 0.0) return
        val leg = signedBuyLeg9555(intent.mint, intent.attemptId, nowMs) ?: return
        if (leg.candidateVersion9311 != intent.candidateVersion || leg.decidedMs != intent.createdAt) return
        recordQuote9190(leg, value, approvedPrice)
    }

    /**
     * V5.0.9190 §EVERY_FILL_IS_READ_AGAINST_ITS_QUOTE — owner, 2 Dec 15:07: "all buys and sells need to land at the prices they
     * are quoted at". Each live leg keeps the last quote before its send (a BUY's implied price from the pre-broadcast check,
     * a SELL's quoted SOL out from its SELL_QUOTE_OK), and the journal row reads its fill against it.
     */
    fun noteQuote9190(mint: String, side: String, value: Double, approvedPrice: Double = 0.0) {
        if (mint.isBlank() || !(value > 0.0) || !value.isFinite()) return
        val leg = open["${if (side.uppercase().contains("SELL")) "SELL" else "BUY"}|$mint"] ?: return
        // Legacy mint/side data is not authorized to write a known sealed buy leg.
        if (leg.side == "BUY" && leg.attemptId9311.isNotBlank()) return
        recordQuote9190(leg, value, approvedPrice)
    }

    private fun recordQuote9190(leg: Leg9087, value: Double, approvedPrice: Double) {
        synchronized(leg) {
            if (leg.confirmMs != 0L) return
            leg.quote9190 = value
            leg.approvedPrice9294 = approvedPrice.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        }
    }

    internal val SHEET_FENCE_COLUMNS8323 = listOf("Effective Admission Sheet Checked Setup", "Admission Sheet Fence Outcome")

    private fun sheetReceiptSigned8323(leg: Leg9087): Boolean =
        leg.side == "BUY" && leg.attemptId9311.isNotBlank() && leg.candidateVersion9311 > 0L &&
            leg.confirmedSignature9278.isNotBlank() && sendClockBasis9465(leg) == "EXACT_CONFIRMED_SIGNATURE" &&
            leg.sendsBySignature[leg.confirmedSignature9278]?.submitMs9465 == leg.confirmedSubmitMs9465

    internal fun sheetFenceColumns8323(leg: Leg9087?): List<String> {
        val read = leg?.sheetFence8323
        if (read == null || !sheetReceiptSigned8323(leg)) return listOf("", "")
        return listOf(read.setup, read.use.name)
    }

    /** Pure: a BUY's fill price against its quoted price, a SELL's SOL received against its quoted SOL out, in %; "" unknown. */
    internal fun fillVsQuote9190(side: String, quote: Double, fillPx: Double, proceedsSol: Double): String {
        if (!(quote > 0.0)) return ""
        val v = if (side == "SELL") (if (proceedsSol.isFinite() && proceedsSol > 0.0) (proceedsSol / quote - 1.0) * 100.0 else return "")
            else (if (fillPx.isFinite() && fillPx > 0.0) (fillPx / quote - 1.0) * 100.0 else return "")
        return "%.2f".format(java.util.Locale.US, v)
    }

    /** Pure: the journal columns of [leg] against the row's own [fillPx] (a SELL's [proceedsSol] for its quote column). */
    internal fun columns9087(leg: Leg9087?, fillPx: Double, proceedsSol: Double = Double.NaN): List<String> {
        if (leg == null) return List(COLUMNS_9087.size) { "" }
        fun ms(a: Long, b: Long) = if (a > 0L && b > 0L && b >= a) (b - a).toString() else ""
        val decisionPx = decisionPrice9311(leg)
        val priceAge = decisionAge9311(leg)
        val slip = if (decisionPx.isFinite() && decisionPx > 0.0 && fillPx.isFinite() && fillPx > 0.0)
            "%.2f".format(java.util.Locale.US, (fillPx / decisionPx - 1.0) * 100.0) else ""
        return listOf(
            if (decisionPx.isFinite() && decisionPx > 0.0) decisionPx.toString() else "",
            if (priceAge >= 0L) priceAge.toString() else "",
            ms(leg.heardMs, leg.firstDecidedMs.takeIf { it > 0L } ?: leg.decidedMs),   // V5.0.9114 — heard -> the coin's first lane decision
            ms(leg.reportedDecisionMs9745, leg.callMs),
            ms(leg.callMs, leg.submitMs),
            ms(confirmedSendAt9465(leg), leg.confirmMs),   // superseded by V5.0.9465 — first-send span is separate below.
            ms(leg.reportedDecisionMs9745, leg.confirmMs),
            slip,
            leg.route,
            leg.submits.toString(),
            leg.reason.replace(",", ";"),
            ms(leg.firstDecidedMs, leg.decidedMs),   // V5.0.9114 — how long the coin was watched before its buy ticket
            leg.stages9114.replace(",", ";"),
            leg.path9115.replace(",", ";"),   // V5.0.9115
            fillVsQuote9190(leg.side, leg.quote9190, fillPx, proceedsSol),   // V5.0.9190
            referenceBasis9311(leg), decisionObservedAt9311(leg).takeIf { it > 0L }?.toString().orEmpty(),
            leg.reference9311?.source.orEmpty().replace(",", ";"), leg.reference9311?.venue.orEmpty().replace(",", ";"),
            if (leg.decisionPx.isFinite() && leg.decisionPx > 0.0) leg.decisionPx.toString() else "",
            callObservedAt9311(leg).takeIf { it > 0L }?.toString().orEmpty(), leg.callPriceSource9311.replace(",", ";"),
            leg.attemptId9311.replace(",", ";"), leg.candidateVersion9311.takeIf { it > 0L }?.toString().orEmpty(),
        )
    }

    /** Additive columns follow the complete pre-9465 journal schema, never shift its existing columns. */
    internal fun columns9465(leg: Leg9087?): List<String> {
        if (leg == null) return List(COLUMNS_9465.size) { "" }
        fun ms(a: Long, b: Long) = if (a > 0L && b > 0L && b >= a) (b - a).toString() else ""
        return listOf(
            ms(leg.submitMs, leg.confirmMs), confirmedSendAt9465(leg).takeIf { it > 0L }?.toString().orEmpty(), sendClockBasis9465(leg),
            ms(leg.confirmedCallMs9465, confirmedSendAt9465(leg)), leg.calls9465.takeIf { it > 0 }?.toString().orEmpty(),
            leg.confirmedCallReason9465.replace(",", ";"), leg.confirmedCallMs9465.takeIf { it > 0L }?.toString().orEmpty(),
        )
    }

    val COLUMNS_9087 = listOf("Decision Price (USD)", "Decision Price Age (ms)", "Heard->Decision (ms)", "Decision->Call (ms)",
        "Call->Send (ms)", "Send->Confirmed (ms)", "Decision->Confirmed (ms)", "Fill vs Decision (%)", "Exec Route", "Sends", "Decision Reason",
        "First Lane Decision->Ticket (ms)", "Buy Stage Clock", "Exec Path", "Fill vs Quote (%)",
        "Decision Price Basis", "Decision Price Observed At (ms)", "Decision Price Source", "Decision Price Venue",
        "Call Price (USD)", "Call Price Observed At (ms)", "Call Price Source", "Decision Attempt", "Decision Candidate Version")

    val COLUMNS_9465 = listOf("First Send->Confirmed (ms)", "Confirmed Signature Send At (ms)", "Confirmed Send Clock Basis",
        "Confirmed Attempt Call->Send (ms)", "Execution Calls", "Submitted Decision Reason", "Confirmed Attempt Call At (ms)")

    private fun validSendTimeline9564(l: Leg9087): Boolean {
        // Validate both clocks independently. A retry may start after the first send.
        // Retain bad rows in the denominator as unknown. No changes to receipts or dispatch.
        if (!l.signatureClockRecorded9465 || l.submits <= 0 || l.callMs <= 0L ||
            l.submitMs !in l.callMs..l.confirmedSubmitMs9465 ||
            l.confirmedCallMs9465 !in l.callMs..l.confirmedSubmitMs9465) return false
        if (l.sendsBySignature.isNotEmpty()) {
            val sent = l.sendsBySignature[l.confirmedSignature9278] ?: return false
            if (sent.submitMs9465 != l.confirmedSubmitMs9465 || sent.callMs9465 != l.confirmedCallMs9465) return false
        }
        return sendClockBasis9465(l) == "EXACT_CONFIRMED_SIGNATURE"
    }

    internal fun span9497(l: Leg9087): SellTiming9497.Span? {
        if (l.side != "SELL" || !validSendTimeline9564(l)) return null
        return SellTiming9497.from(l.observedTrigger9497, l.decidedMs, l.callMs, l.confirmedCallMs9465,
            l.confirmedSubmitMs9465, l.confirmMs)
    }

    private fun sellCoverage9497(legs: List<Leg9087>): String {
        val sells = legs.filter { it.side == "SELL" }
        val spans = sells.mapNotNull { span9497(it) }
        val fallback = sells.count { it.observedTrigger9497 == false }
        val legacy = sells.count { it.observedTrigger9497 == null }
        return SellTiming9497.summary(spans, fallback, legacy, sells.size - spans.size - fallback - legacy)
    }

    /** The stage trail stores a proposal by mint. Only the signed closed lot can name its recorded setup. */
    internal fun saleStage9886(leg: Leg9087, sold: LegMoney9607?,
                               lookup: (String, String) -> String? = { id, mint ->
                                   CanonicalFinalizedTradeBus6464.reportEntrySetup9886(id, mint)
                               }): String {
        val setup = sold?.takeIf { it.closed }?.let { lookup(it.positionId, leg.mint) }
        val trail = leg.stage9806
        if (trail.isBlank()) return if (setup == null) "" else " stage9806{setup=$setup}"
        return trail.replace(" setup=", " setup=${setup ?: "UNKNOWN"} proposedSetup=")
    }

    /**
     * Brief: the last [n] legs, one per line, newest first. superseded by V5.0.9603 — a BUY row also carries its decision,
     * call, quote and fill prices and the door that admitted it ([buyPrice9603]); was n = 12 rows of clocks and paths only.
     */
    fun recentLines9087(n: Int = 16): List<String> {
        ensureLoaded9087()
        fun s(a: Long, b: Long) = if (a > 0L && b >= a) "%.1fs".format(java.util.Locale.US, (b - a) / 1000.0) else "-"
        val legs = tail9487(n).reversed()
        val pos = if (legs.isNotEmpty()) livePositions9603(legs) else MoneySource9607(emptyList(), emptyList())   // V5.0.9607
        return legs.map { l ->
            val opened = pos.buy(l)
            val sold = pos.sale(l)
            val receipt = opened ?: sold
            "${l.side} ${l.symbol.take(10)} ${l.reason.take(36)}: decided->call ${s(l.reportedDecisionMs9745, l.callMs)} call->send ${s(l.callMs, l.submitMs)} " +
                "send->confirmed ${s(confirmedSendAt9465(l), l.confirmMs)} firstSend->confirmed ${s(l.submitMs, l.confirmMs)} total ${s(l.reportedDecisionMs9745, l.confirmMs)} priceAge ${if (decisionAge9311(l) >= 0) "%.1fs".format(java.util.Locale.US, decisionAge9311(l) / 1000.0) else "-"} " +
                "route=${l.route.ifBlank { "-" }} sends=${l.submits} mint=${l.mint} confirmMs=${l.confirmMs}" +
                (if (l.side == "SELL") " calls=${l.calls9465} firstCall->confirmedCall=${s(l.callMs, l.confirmedCallMs9465)} " +
                    "confirmedCall->send=${s(l.confirmedCallMs9465, confirmedSendAt9465(l))} confirmedReason=${l.confirmedCallReason9465.take(60).ifBlank { "?" }}" else "") +
                (if (l.side == "BUY") " watched->ticket ${s(l.firstDecidedMs, l.decidedMs)}${if (l.stages9114.isNotBlank()) " [${l.stages9114}]" else ""}" else "") +   // V5.0.9114
                (if (l.side == "BUY") buyPrice9603(l, opened?.entryPriceUsd ?: Double.NaN, opened?.entryPriceSource.orEmpty(), opened?.entryCostSol ?: Double.NaN) else "") +   // V5.0.9603
                (if (l.side == "SELL") sellPrice9604(l, sold?.entryPriceUsd ?: Double.NaN, sold?.entryPriceSource.orEmpty(), sold?.entryCostSol ?: Double.NaN,
                    sold?.realizedProceedsSol ?: Double.NaN, sold?.feesSol ?: Double.NaN, sold?.closed == true) + stopBasis9607(l) + saleStage9886(l, sold) else "") +   // V5.0.9604; 9607; 9806
                (if (l.side == "SELL") " sellTiming9497{origin=" + when (l.observedTrigger9497) {
                    null -> "LEGACY_UNKNOWN"
                    false -> if (l.partialPosition != null) "PARTIAL_TRIGGER_UNKNOWN" else "CALL_FALLBACK"
                    true -> "TRIGGER " + (span9497(l)?.line() ?: "EXACT_TIMELINE_UNAVAILABLE")
                } + "}" + bankMarkLine(l) + floorClock9925(l) else "") +
                (if (receipt == null) " receipt9607{UNRESOLVED}" else
                    " receipt9607{SIGNED positionId=${receipt.positionId} eventMs=${receipt.eventMs} eventMinusConfirmMs=${receipt.eventMs - l.confirmMs}}") +
                (l.hunter9498?.let { " hunter9498{nativeScoredMs=${it.scoredMs} tier=${it.tier} signals=${it.signals}}" } ?: "") +
                (if (l.path9115.isNotBlank()) " path{${l.path9115}}" else "")   // V5.0.9115
        }
    }

    // ── V5.0.9115 §FIVE_SECONDS_DECISION_TO_CHAIN — owner, 30 Nov 17:33: "if a buy decision is made it has to arrive on
    //    chain as a confirmed buy within 5 seconds. same as sells. we can watch the coin as long as we like but if a
    //    decision to buy or sell clears safeties it has to be completed within 5 seconds". The decision is the BUY's sealed
    //    ticket (9114) and the SELL's first actionable trigger; every leg is judged against 5 s to its confirmation, and
    //    each execution step it passed is kept on the leg so the slow one is named per trade. ──
    internal const val MAX_MARKS_9115 = 24
    const val BUDGET_MS_9115 = 5_000L

    /** Executor.liveBuy's stages and LiveTradeLogStore's live BUY / SELL phases: [label] reached by [mint]'s open [side] leg. */
    fun mark9115(mint: String, side: String, label: String, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank()) return
        open["${if (side.uppercase().contains("SELL")) "SELL" else "BUY"}|$mint"]?.mark9115(label, nowMs)
    }

    /** Pure: [side]'s 5-second record over [legs] — n timed, within 5 s, p50 / p90 decision->confirmed and each segment's p50. */
    internal fun budget9115(legs: List<Leg9087>, side: String): String {
        val l = legs.filter { it.side == side && it.reportedDecisionMs9745 > 0L && it.confirmMs >= it.decidedMs }
        if (l.isEmpty()) return "$side{n=0}"
        fun q(xs: List<Long>, p: Double): String {
            if (xs.isEmpty()) return "-"
            val sorted = xs.sorted()
            return "%.1fs".format(java.util.Locale.US, sorted[kotlin.math.ceil((sorted.size - 1) * p).toInt()] / 1000.0)
        }
        val total = l.map { it.confirmMs - it.decidedMs }
        fun seg(a: (Leg9087) -> Long, b: (Leg9087) -> Long): List<Long> = l.filter { a(it) > 0L && b(it) >= a(it) }.map { b(it) - a(it) }
        val first = if (side == "BUY") "ticket->call" else "trigger->call"
        return "$side{n=${l.size} within5s=${total.count { it <= BUDGET_MS_9115 }} p50=${q(total, 0.5)} p90=${q(total, 0.9)} " +
            "$first=${q(seg({ it.decidedMs }, { it.callMs }), 0.5)} call->send=${q(seg({ it.callMs }, { it.submitMs }), 0.5)} " +
            "send->confirmed=${q(seg({ confirmedSendAt9465(it) }, { it.confirmMs }), 0.5)} firstSend->confirmed=${q(seg({ it.submitMs }, { it.confirmMs }), 0.5)}}"
    }

    /** Exact retained confirmed legs only. Call-time fallbacks are never accepted as trigger/ticket proof. */
    internal fun strictFillSpan9564(l: Leg9087): Long? {
        if (l.side == "SELL") return span9497(l)?.total
        if (l.side != "BUY" || l.attemptId9311.isBlank() || l.candidateVersion9311 <= 0L ||
            !validSendTimeline9564(l) ||
            l.decidedMs <= 0L || l.decidedMs > l.callMs || l.callMs > l.confirmedSubmitMs9465 ||
            l.confirmedSubmitMs9465 > l.confirmMs) return null
        return l.confirmMs - l.decidedMs
    }

    internal fun strictFillLine9564(legs: List<Leg9087>): String {
        fun part(side: String): String {
            val matching = legs.filter { it.side == side }
            val exact = matching.mapNotNull(::strictFillSpan9564)
            return "$side{retained=${matching.size} exact=${exact.size} " +
                "under10s=${exact.count { it < 10_000L }} atOrOver10s=${exact.count { it >= 10_000L }} unknown=${matching.size - exact.size}} " +
                "${side}ExactWithin5s=${exact.count { it <= BUDGET_MS_9115 }}"
        }
        return "strictFillClock9564{${part("BUY")} ${part("SELL")} scope=retained_confirmed_legs_not_all_qualified_attempts}"
    }

    /** Brief: the 5-second record of the newest live legs (both sides). */
    fun line9115(n: Int = 200): String {
        ensureLoaded9087()
        val legs = tail9487(n)
        return "exec5s9115{${budget9115(legs, "BUY")} ${budget9115(legs, "SELL")} unfilledBuyLegs9201=${refusedLegs9201.get()} rule=decision (buy ticket / sell trigger) -> confirmed on chain, target <= 5 s; segment values are p50, call->send ends at first send, known call fallbacks have unknown totals, legacy clocks retained separately from strict proof} " +
            strictFillLine9564(legs) + " " + sellCoverage9497(legs) + " " +
            try { com.lifecyclebot.engine.LiveSellLane9511.statusLine9511() } catch (_: Throwable) { "liveSellLane9511{-}" } + " " +
            try { com.lifecyclebot.engine.sell.HeldStopReask9727.line9727() } catch (_: Throwable) { "" } + " " +   // V5.0.9511
            try { SellProof9115.statusLine9115() } catch (_: Throwable) { "sellProof9115{-}" } + " " +
            try { com.lifecyclebot.network.QuoteHedge9116.statusLine9116() } catch (_: Throwable) { "quoteHedge9116{-}" } + " " +
            try { com.lifecyclebot.network.PumpLocalProof9117.statusLine9117() } catch (_: Throwable) { "localPump9117{-}" } + " " +
            try { com.lifecyclebot.network.DurableNonce9852.line9852() } catch (_: Throwable) { "durableNonce9852[-]" } + " " +   // V5.0.9854 (R500)
            try { com.lifecyclebot.network.PumpLocalProof9117.statusLine9206() } catch (_: Throwable) { "localRoute9206{-}" } + " " +   // V5.0.9206
            try { com.lifecyclebot.network.LocalProof9119.DBC_9119.statusLine() } catch (_: Throwable) { "localDbc9119{-}" } + " " +
            try { com.lifecyclebot.engine.CashbackClaim9120.statusLine9120() } catch (_: Throwable) { "cashback9120{-}" } + " " +
            try { com.lifecyclebot.engine.sell.ZeroProceedsSale9128.statusLine9128() } catch (_: Throwable) { "zeroProceedsSales9128{-}" } + " " +
            try { ZeroUnattributed9184.line9184() } catch (_: Throwable) { "zeroUnattributed9184[-]" } + " " +
            try { EntryEconomics8329.line9201() } catch (_: Throwable) { "pumpPreBuild9201[-]" } + " " +
            try { line9187() } catch (_: Throwable) { "paperFillDrift9187[-]" } + " " +
            try { PaperQuote9189.line9189() } catch (_: Throwable) { "paperQuote9189[-]" } + " " +
            try { RefusalAnchor9131.statusLine9131() } catch (_: Throwable) { "refusalAnchor9131{-}" } + " " +
            try { com.lifecyclebot.engine.RungRefusal9134.statusLine9134() } catch (_: Throwable) { "rungRefusals9134{-}" } + " " +
            try { StopFill9441.statusLine() } catch (_: Throwable) { "stopFill9441[-]" }   // V5.0.9441
    }

    /** Brief: true when [side]'s p90 decision->confirmed over the newest legs is past 5 s (at least 3 timed legs). */
    fun budgetMissed9115(side: String, n: Int = 200): Boolean {
        ensureLoaded9087()
        val sorted = tail9487(n).asSequence().filter { it.side == side }.mapNotNull(::strictFillSpan9564).sorted().toList()
        if (sorted.size < 3) return false
        return sorted[kotlin.math.ceil((sorted.size - 1) * 0.9).toInt()] > BUDGET_MS_9115
    }

    internal fun resetForTest9087() { synchronized(bankOffers) { bankOffers.clear() }; HunterTrace9498.clear(); triggers.clear(); open.clear(); synchronized(buyByAttempt9555) { buyByAttempt9555.clear() }; synchronized(done) { done.clear() }; loaded.set(true) }
}
