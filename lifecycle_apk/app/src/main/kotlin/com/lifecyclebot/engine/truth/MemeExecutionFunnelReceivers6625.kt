package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * V5.0.6625 — MEME EXECUTION FUNNEL RECEIVERS (P2/P3/P4/P5/P6 of
 * operator's V5.0.6622 forensic). One file, five receiver objects,
 * each addressing a specific defect from the operator's priority
 * list. Consumers wire callsites in the follow-up mechanical rollout.
 */

/**
 * V5.0.6625 §P2 EXPRESS_HANDOFF_TELEMETRY.
 *
 * Operator: "EXPRESS: qualified=634 → ownerSelected=33 → buyIntent=33
 *   → sized=0 → mark=0 → ticket=0 → exec=0. The break is after
 *   specialist intent creation and before canonical executable mark
 *   /sizing. Do not weaken EXPRESS qualification."
 *
 * Every hop after intent creation calls the corresponding record fn.
 * The counters emitted let the operator grep the EXACT 33→0 hop.
 */
object ExpressHandoffFunnel6625 {
    private val intentSeen = AtomicLong(0L)
    private val markAcquired = AtomicLong(0L)
    private val markMissing = AtomicLong(0L)
    private val sizingEntered = AtomicLong(0L)
    private val sizingReturnedZero = AtomicLong(0L)
    private val sizingReturnedPositive = AtomicLong(0L)
    private val ticketSealed = AtomicLong(0L)
    private val executed = AtomicLong(0L)
    // V5.0.6688 — ticket telemetry is an identity set, not a loose counter.
    // EXEC is downstream proof that a ticket existed. Some authoritative
    // publishTicket paths did not emit the optional desk-stage callback, which
    // produced impossible ticket=0 / exec>0 reports. Backfill the causal witness
    // from EXEC without creating a second economic ticket.
    private val ticketIdentities6688 = ConcurrentHashMap.newKeySet<String>()

    // V5.0.6627 §3 EXPRESS_RECEIVER_TERMINAL_ENFORCEMENT (operator Feb 2026:
    //   "It should be impossible for intent > markOK + markRejected +
    //    markMissing + superseded after the handoff TTL expires").
    // Live intents are tracked with wall-clock birth timestamps and a
    // 30s TTL. Reap6627(...) MUST be called from the pipeline dump
    // runtime maintenance cadence and terminalizes every intent that never received a
    // downstream handoff terminal. Adds two invariant counters:
    //   EXPRESS_INTENT_TERMINALIZED_STALE_6627
    //   EXPRESS_INTENT_WITHOUT_HANDOFF_TERMINAL_6627 (alarm only)
    private val liveIntents6627 = ConcurrentHashMap<String, Long>() // attemptId -> birthMs
    private val terminalizedStale6627 = AtomicLong(0L)
    private val superseded6627 = AtomicLong(0L)
    private val terminalRejected6653 = AtomicLong(0L)
    private val invariantAlarms6627 = AtomicLong(0L)
    private const val INTENT_TTL_MS_6627 = 30_000L

    fun onIntentSeen6625(mint: String) {
        intentSeen.incrementAndGet()
        try { PipelineHealthCollector.labelInc("EXPRESS_FUNNEL_INTENT_SEEN_6625") } catch (_: Throwable) {}
        // V5.0.6627 §3 — track live intent for TTL-based terminal enforcement.
        // Same-key re-emit supersedes the previous (only one live intent per
        // attemptId at a time).
        val prev6627 = liveIntents6627.put(mint, System.currentTimeMillis())
        if (prev6627 != null) {
            superseded6627.incrementAndGet()
            try { PipelineHealthCollector.labelInc("EXPRESS_INTENT_SUPERSEDED_6627") } catch (_: Throwable) {}
        }
    }
    fun onMarkAcquisition6625(mint: String, ok: Boolean, reason: String = "") {
        if (ok) {
            markAcquired.incrementAndGet()
            try { PipelineHealthCollector.labelInc("EXPRESS_FUNNEL_MARK_OK_6625") } catch (_: Throwable) {}
        } else {
            markMissing.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("EXPRESS_FUNNEL_MARK_MISSING_6625")
                ForensicLogger.lifecycle("EXPRESS_FUNNEL_MARK_MISSING_6625",
                    "mint=${mint.take(10)} reason=${reason.take(60)}")
            } catch (_: Throwable) {}
        }
        // V5.0.6627 §3 — mark acquisition is a terminal handoff outcome.
        liveIntents6627.remove(mint)
    }
    fun onSizingBridgeEntry6625(mint: String) {
        sizingEntered.incrementAndGet()
        try { PipelineHealthCollector.labelInc("EXPRESS_FUNNEL_SIZING_ENTERED_6625") } catch (_: Throwable) {}
    }
    fun onSizingResult6625(mint: String, sizedSol: Double, reason: String = "") {
        if (sizedSol > 0.0) {
            sizingReturnedPositive.incrementAndGet()
            try { PipelineHealthCollector.labelInc("EXPRESS_FUNNEL_SIZED_POSITIVE_6625") } catch (_: Throwable) {}
        } else {
            sizingReturnedZero.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("EXPRESS_FUNNEL_SIZED_ZERO_6625")
                ForensicLogger.lifecycle("EXPRESS_FUNNEL_SIZED_ZERO_6625",
                    "mint=${mint.take(10)} reason=${reason.take(60)} action=investigate_sizing_bridge")
            } catch (_: Throwable) {}
        }
    }
    fun onTicketSealed6625(mint: String) {
        if (ticketIdentities6688.add(mint)) {
            ticketSealed.incrementAndGet()
            try { PipelineHealthCollector.labelInc("EXPRESS_FUNNEL_TICKET_SEALED_6625") } catch (_: Throwable) {}
        }
        // V5.0.6627 §3 — ticket sealing is also a valid terminal outcome
        // (mark was OK upstream but wasn't recorded via onMarkAcquisition
        // for this handoff path). Idempotent remove.
        liveIntents6627.remove(mint)
    }
    fun onExecuted6625(mint: String) {
        // V5.0.7537 — execution is evidence that execution happened; it is NOT
        // proof that our causal ticket recorder fired. Do not fabricate an
        // upstream ticket witness after the fact. Missing ticket telemetry is a
        // producer-contract fault that must remain visible until the real ticket
        // producer stamps it.
        if (mint !in ticketIdentities6688) {
            try {
                PipelineHealthCollector.labelInc("EXPRESS_EXEC_WITHOUT_TICKET_WITNESS_7537")
                ForensicLogger.lifecycle(
                    "EXPRESS_EXEC_WITHOUT_TICKET_WITNESS_7537",
                    "attempt=${mint.take(48)} action=preserve_missing_predecessor_no_backfill",
                )
            } catch (_: Throwable) {}
        }
        executed.incrementAndGet()
        try { PipelineHealthCollector.labelInc("EXPRESS_FUNNEL_EXECUTED_6625") } catch (_: Throwable) {}
        liveIntents6627.remove(mint)
    }

    fun onTerminalized6625(intentId: String, outcome: String) {
        if (liveIntents6627.remove(intentId) == null) return
        terminalRejected6653.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("EXPRESS_INTENT_TERMINALIZED_${outcome.uppercase()}_6653")
        } catch (_: Throwable) {}
    }

    /**
     * V5.0.6627 §3 — reap intents whose handoff never terminalized within
     * INTENT_TTL_MS_6627. Terminalized as STALE and stamped on the
     * EXPRESS_INTENT_WITHOUT_HANDOFF_TERMINAL_6627 invariant counter so the
     * operator can grep the exact count. Returns the number reaped.
     * Called by BotService maintenance; reports remain read-only.
     */
    fun reap6627(maxAgeMs: Long = INTENT_TTL_MS_6627): Long {
        if (liveIntents6627.isEmpty()) return 0L
        val nowMs = System.currentTimeMillis()
        var n = 0L
        val toRemove = liveIntents6627.entries.filter { nowMs - it.value >= maxAgeMs }
        for (e in toRemove) {
            if (liveIntents6627.remove(e.key, e.value)) {
                n++
                terminalizedStale6627.incrementAndGet()
                invariantAlarms6627.incrementAndGet()
                try {
                    PipelineHealthCollector.labelInc("EXPRESS_INTENT_TERMINALIZED_STALE_6627")
                    PipelineHealthCollector.labelInc("EXPRESS_INTENT_WITHOUT_HANDOFF_TERMINAL_6627")
                } catch (_: Throwable) {}
            }
        }
        return n
    }

    fun statusLine(): String {
        val i = intentSeen.get()
        val ok = markAcquired.get()
        val miss = markMissing.get()
        val sup = superseded6627.get()
        val stale = terminalizedStale6627.get()
        val rejected = terminalRejected6653.get()
        val diff6627 = (i - (ok + miss + sup + stale + rejected)).coerceAtLeast(0L)
        return "intent=$i markOK=$ok markMissing=$miss " +
            "sizedPos=${sizingReturnedPositive.get()} sizedZero=${sizingReturnedZero.get()} " +
            "ticketSealed=${ticketSealed.get()} executed=${executed.get()} " +
            "superseded=$sup rejected=$rejected stale=$stale liveNoTerminal=$diff6627"
    }
    internal fun resetForTest() {
        intentSeen.set(0L); markAcquired.set(0L); markMissing.set(0L)
        sizingEntered.set(0L); sizingReturnedZero.set(0L); sizingReturnedPositive.set(0L)
        ticketSealed.set(0L); executed.set(0L); ticketIdentities6688.clear()
        liveIntents6627.clear(); terminalizedStale6627.set(0L)
        superseded6627.set(0L); invariantAlarms6627.set(0L)
        terminalRejected6653.set(0L)
    }
}

/**
 * V5.0.6625 §P3 PENDING_INTENT_BACKLOG_DRAINAGE.
 *
 * Operator: "CORE 168, BLUECHIP 51, EXPRESS 33 pending intents. The
 *   168 + 51 backlog should be consumed, rejected with an explicit
 *   economic reason, or superseded. Never remain indefinitely pending."
 *
 * Every specialist intent records its birth here. The reap function
 * evicts intents older than the age threshold (default 30s) and emits
 * PENDING_INTENT_AGED_OUT_<LANE>_6625.
 */
object PendingIntentBacklog6625 {
    private data class PendingEntry(val bornAtMs: Long, val lane: String, val mint: String)
    private val pending = ConcurrentHashMap<String, PendingEntry>()
    private val agedOut = AtomicLong(0L)
    private val consumed = AtomicLong(0L)

    fun record6625(attemptId: String, lane: String, mint: String) {
        pending[attemptId] = PendingEntry(System.currentTimeMillis(), lane, mint)
        try { PipelineHealthCollector.labelInc("PENDING_INTENT_RECORDED_${lane}_6625") } catch (_: Throwable) {}
    }
    fun consume6625(attemptId: String, outcome: String) {
        val e = pending.remove(attemptId) ?: return
        consumed.incrementAndGet()
        try { PipelineHealthCollector.labelInc("PENDING_INTENT_CONSUMED_${e.lane}_6625") } catch (_: Throwable) {}
    }
    fun reap6625(maxAgeMs: Long = 30_000L): Int {
        val now = System.currentTimeMillis()
        var reaped = 0
        val expired = pending.entries.filter { now - it.value.bornAtMs > maxAgeMs }
        for (e in expired) {
            if (!pending.remove(e.key, e.value)) continue
            agedOut.incrementAndGet()
            reaped++
            try {
                PipelineHealthCollector.labelInc("PENDING_INTENT_AGED_OUT_6625")
                PipelineHealthCollector.labelInc("PENDING_INTENT_AGED_OUT_${e.value.lane}_6625")
                ForensicLogger.lifecycle("PENDING_INTENT_AGED_OUT_6625",
                    "attemptId=${e.key} lane=${e.value.lane} " +
                        "mint=${e.value.mint.take(10)} ageMs=${now - e.value.bornAtMs} " +
                        "outcome=STALE_TERMINAL action=runtime_owned_terminal_no_report_dependency")
            } catch (_: Throwable) {}
        }
        return reaped
    }
    fun currentBacklogByLane6625(): Map<String, Int> =
        pending.values.groupingBy { it.lane }.eachCount()
    fun statusLine(): String =
        "pending=${pending.size} agedOut=${agedOut.get()} consumed=${consumed.get()} " +
            "byLane=${currentBacklogByLane6625()}"
    internal fun resetForTest() { pending.clear(); agedOut.set(0L); consumed.set(0L) }
}

/**
 * V5.0.6625 §P4 MOONSHOT_EXIT_FINALITY_WIRING.
 *
 * Operator: "MOONSHOT: 23 sell attempts, sellConfirmedN=0, status=
 *   EXIT_CHOKED. PAPER_CLOSE_STUCK_TTL_RETRY_6071=87. Retries must
 *   resume the same transaction ID, not create competing states."
 *
 * Companion counter to V5.0.6620's MemeSellFinality6620 for the
 * SPECIFIC MOONSHOT surface. Records the transaction ID at first
 * requestSell so retries with the same positionId can be deduplicated
 * and the successful terminal releases occupancy/lock/slot exactly once.
 */
object MoonshotExitTransaction6625 {
    private val liveTransactions = ConcurrentHashMap<String, String>()
    private val firstAttempts = AtomicLong(0L)
    private val duplicateRetries = AtomicLong(0L)
    private val terminated = AtomicLong(0L)

    fun beginOrResumeTransaction6625(positionId: String, txIdIfNew: String): String {
        val existing = liveTransactions.putIfAbsent(positionId, txIdIfNew)
        return if (existing == null) {
            firstAttempts.incrementAndGet()
            try { PipelineHealthCollector.labelInc("MOONSHOT_EXIT_TX_BEGIN_6625") } catch (_: Throwable) {}
            txIdIfNew
        } else {
            duplicateRetries.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("MOONSHOT_EXIT_TX_RETRY_RESUMED_6625")
                ForensicLogger.lifecycle("MOONSHOT_EXIT_TX_RETRY_RESUMED_6625",
                    "positionId=${positionId.take(18)} txId=$existing " +
                        "action=resume_same_transaction_id_do_not_create_competing_state")
            } catch (_: Throwable) {}
            existing
        }
    }
    fun terminate6625(positionId: String) {
        val removed = liveTransactions.remove(positionId) ?: return
        terminated.incrementAndGet()
        try { PipelineHealthCollector.labelInc("MOONSHOT_EXIT_TX_TERMINATED_6625") } catch (_: Throwable) {}
    }
    fun statusLine(): String =
        "live=${liveTransactions.size} firstAttempts=${firstAttempts.get()} " +
            "retries=${duplicateRetries.get()} terminated=${terminated.get()}"
    internal fun resetForTest() {
        liveTransactions.clear(); firstAttempts.set(0L)
        duplicateRetries.set(0L); terminated.set(0L)
    }
}

/**
 * V5.0.6625 §P5 SPECIALIST_CAUSAL_FUNNEL_INTEGRITY.
 *
 * Operator: "It must become impossible to print things such as
 *   fdgAllow=0 exec=113. Its counters need to be keyed from one
 *   identity: runId + mode + mint + lane + authorityVersion +
 *   intentId. Every stage should be derived from that same canonical
 *   record: DISCOVER → QUALIFY → OWNER → INTENT → FDG → MARK → SIZE
 *   → TICKET → EXEC → OPEN → EXIT → SELL → FINALIZE → LEARN."
 *
 * Every stage recorder stamps the same causal key. Reads always
 * derive stage counters from the same record set — no separate
 * independent counters that can drift apart.
 */
object SpecialistCausalFunnel6625 {
    enum class Stage {
        DISCOVER, QUALIFY, OWNER, INTENT, FDG, MARK, SIZE,
        TICKET, EXEC, OPEN, EXIT, SELL, FINALIZE, LEARN,
    }
    private val STAGES_9444: Array<Stage> = Stage.values()   // V5.0.9444 — before any record exists
    private val STAGE_COUNT_9444 = STAGES_9444.size
    data class CausalKey(
        val runId: String, val mode: String, val mint: String,
        val lane: String, val authorityVersion: Long, val intentId: String,
    )
    private data class Record(
        val key: CausalKey,
        val stages: MutableMap<Stage, Long> = StageTimes9444(),   // V5.0.9444 — was mutableMapOf() (a LinkedHashMap of boxed Longs)
        val outcomes: MutableSet<String> = Outcomes9444(),        // V5.0.9444 — was mutableSetOf() (a LinkedHashSet)
    )

    // ── V5.0.9444 §A_FUNNEL_RECORD_IN_ARRAYS — owner, 12 Dec 00:57 ("build all 4 now"; the bot "pretty much dead constantly"
    //    on a full heap). The 23:35 heap map (5.0.9436, 413.7 MB of 512): SpecialistCausalFunnel6625.records 9.0 MB for up to
    //    [RECORD_SOFT_CAP_6899] records — about 750 bytes each, most of it each record's stage map (a LinkedHashMap node and a
    //    boxed Long per stage) and outcome set (a LinkedHashSet node per outcome). The stages are one LongArray by stage
    //    ordinal with a presence mask and their insertion order; the outcomes one array in insertion order, each String
    //    shared through IdPool9029. Same map / set reads (get, in, keys, values, put, +=, forEach), same iteration order,
    //    so every count and report is unchanged. ──
    internal class StageTimes9444 : AbstractMutableMap<Stage, Long>() {
        private val at = LongArray(STAGE_COUNT_9444)
        private val order = ByteArray(STAGE_COUNT_9444)
        private var mask = 0
        private var n = 0
        override val size: Int get() = n
        override fun containsKey(key: Stage): Boolean = mask and (1 shl key.ordinal) != 0
        override fun get(key: Stage): Long? = if (containsKey(key)) at[key.ordinal] else null
        override fun put(key: Stage, value: Long): Long? {
            val i = key.ordinal
            val old = if (containsKey(key)) at[i] else null
            if (old == null) { mask = mask or (1 shl i); order[n++] = i.toByte() }
            at[i] = value
            return old
        }
        override fun remove(key: Stage): Long? {
            if (!containsKey(key)) return null
            val i = key.ordinal
            val old = at[i]
            mask = mask and (1 shl i).inv(); at[i] = 0L
            var w = 0
            for (r in 0 until n) if (order[r].toInt() != i) order[w++] = order[r]
            n = w
            return old
        }
        override fun clear() { java.util.Arrays.fill(at, 0L); mask = 0; n = 0 }
        /** A snapshot in insertion order (readers iterate; nothing writes through it). */
        override val entries: MutableSet<MutableMap.MutableEntry<Stage, Long>>
            get() {
                val out = LinkedHashSet<MutableMap.MutableEntry<Stage, Long>>(n * 2)
                for (r in 0 until n) { val st = STAGES_9444[order[r].toInt()]; out.add(java.util.AbstractMap.SimpleEntry(st, at[st.ordinal])) }
                return out
            }
    }

    internal class Outcomes9444 : AbstractMutableSet<String>() {
        private var a = arrayOfNulls<String>(4)
        private var n = 0
        override val size: Int get() = n
        override fun contains(element: String): Boolean { for (i in 0 until n) if (a[i] == element) return true; return false }
        override fun add(element: String): Boolean {
            if (contains(element)) return false
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = IdPool9029.canon9029(element)
            return true
        }
        override fun clear() { java.util.Arrays.fill(a, null); n = 0 }
        override fun iterator(): MutableIterator<String> = object : MutableIterator<String> {
            private var i = 0
            private var last = -1
            override fun hasNext(): Boolean = i < n
            override fun next(): String { if (i >= n) throw NoSuchElementException(); last = i; return a[i++]!! }
            override fun remove() {
                check(last >= 0)
                System.arraycopy(a, last + 1, a, last, n - last - 1); a[--n] = null
                i = last; last = -1
            }
        }
    }
    private val records = ConcurrentHashMap<String, Record>()
    // V5.0.7480 — secondary read index only. Canonical causal records remain
    // exactly the same; lane reports/lookups no longer scan every other lane.
    private val recordKeysByLane7480 = ConcurrentHashMap<String, MutableSet<String>>()
    private val rejectedBlankIds = AtomicLong(0L)

    private fun getOrCreateRecord7480(key: CausalKey): Record {
        val ks = keyString(key)
        val rec = records.computeIfAbsent(ks) { Record(key) }
        recordKeysByLane7480.computeIfAbsent(key.lane.uppercase()) {
            ConcurrentHashMap.newKeySet<String>()
        }.add(ks)
        return rec
    }

    private fun deindexRecord7480(ks: String, rec: Record) {
        val laneKey = rec.key.lane.uppercase()
        val keys = recordKeysByLane7480[laneKey] ?: return
        keys.remove(ks)
        if (keys.isEmpty()) recordKeysByLane7480.remove(laneKey, keys)
    }

    private fun laneRecords7480(lane: String): Sequence<Record> {
        val keys = recordKeysByLane7480[lane.uppercase()] ?: return emptySequence()
        return keys.asSequence().mapNotNull { records[it] }
    }

    // V5.0.6899 §THE_CAUSAL_FUNNEL_NEVER_FORGOT_ANYTHING.
    //
    // `records` had no eviction of any kind. Operator 5.0.6892:
    //   §P5 CAUSAL_FUNNEL records=27692
    // after 2005s of uptime, growing monotonically for the life of the
    // process. Two costs, both real on a phone:
    //
    //   * Memory. Every record holds a CausalKey plus a stage map and an
    //     outcome set, and nothing is ever released.
    //   * CPU on the report path. laneSnapshot6647 filters records.values by
    //     lane, and it is called once PER DESK — 13 desks in that snapshot —
    //     for the operator report AND for every acceptance-window capture.
    //     That is ~360k record visits per report, on the main thread, which is
    //     why PipelineHealthActivity.onCreate shows up in the ANR stall
    //     samples next to maxFrameGap=22484ms.
    //
    // A 120-second acceptance window has no use for a record whose last stage
    // landed half an hour ago, so age is the right axis. The sweep is
    // single-flight, runs at most once a minute, and is skipped entirely while
    // the map is small — so the common path pays one size check.
    private const val RECORD_TTL_MS_6899 = 1_800_000L
    private const val RECORD_SOFT_CAP_6899 = 12_000
    private const val SWEEP_MIN_INTERVAL_MS_6899 = 60_000L
    private val lastSweepAtMs6899 = AtomicLong(0L)
    private val sweeping6899 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val evicted6899 = AtomicLong(0L)

    private fun newestStageMs6899(r: Record): Long =
        synchronized(r) { r.stages.values.maxOrNull() ?: 0L }

    private fun sweepIfNeeded6899(nowMs: Long) {
        val cap9464 = com.lifecyclebot.engine.LiveHeadroom9464.cap9464(RECORD_SOFT_CAP_6899)   // V5.0.9464
        if (records.size < cap9464) return
        val last = lastSweepAtMs6899.get()
        if (nowMs - last < SWEEP_MIN_INTERVAL_MS_6899) return
        if (!sweeping6899.compareAndSet(false, true)) return
        try {
            lastSweepAtMs6899.set(nowMs)
            var removed = 0L
            val it = records.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                val newest = newestStageMs6899(e.value)
                // A record with no stage timestamp at all is malformed; treat
                // it as evictable rather than immortal.
                if (newest <= 0L || nowMs - newest > RECORD_TTL_MS_6899) {
                    if (records.remove(e.key, e.value)) {
                        deindexRecord7480(e.key, e.value)
                        removed++
                    }
                }
            }
            // V5.0.7099 §THE_SOFT_CAP_NEVER_CAPPED_ANYTHING.
            //
            // 6899 named a soft cap and then only ever used it as a TRIGGER for
            // an age sweep. Age is a 30-minute TTL, so inside the first 30
            // minutes of a process nothing is evictable and the map grows with
            // no bound at all. 5.0.7091, 31 minutes of uptime:
            //
            //     §P5 CAUSAL_FUNNEL records=14839 ... softCap=12000
            //
            // 2839 records over a cap that had no authority to refuse them. And
            // 6899's own header predicted the consequence — laneSnapshot6647
            // visits every record once per desk — which is the same report the
            // device now shows stalling: ANR_HINTS=3, position_parity_audit_6464
            // 6608ms against a 3000ms budget.
            //
            // So the cap binds. Anything still over it after the age pass is
            // evicted oldest-first until it is not. Nothing of value is lost: an
            // acceptance window is 120 seconds and the newest RECORD_SOFT_CAP
            // records are the ones kept. This bounds a diagnostic buffer; it
            // throttles no lane and blocks no trade.
            if (records.size > cap9464) {
                val overflow = records.size - cap9464
                val oldestFirst = records.entries
                    .map { it.key to newestStageMs6899(it.value) }
                    .sortedBy { it.second }
                    .take(overflow)
                var overflowRemoved = 0L
                for ((k, _) in oldestFirst) {
                    val removedRec7480 = records.remove(k)
                    if (removedRec7480 != null) {
                        deindexRecord7480(k, removedRec7480)
                        overflowRemoved++
                    }
                }
                if (overflowRemoved > 0L) {
                    removed += overflowRemoved
                    try {
                        PipelineHealthCollector.labelInc("CAUSAL_FUNNEL_RECORDS_EVICTED_OVER_CAP_7099")
                        ForensicLogger.lifecycle(
                            "CAUSAL_FUNNEL_RECORDS_EVICTED_OVER_CAP_7099",
                            "removedOverCap=$overflowRemoved remaining=${records.size} " +
                                "softCap=$RECORD_SOFT_CAP_6899 action=oldest_first_the_cap_now_binds",
                        )
                    } catch (_: Throwable) {}
                }
            }
            if (removed > 0L) {
                evicted6899.addAndGet(removed)
                try {
                    PipelineHealthCollector.labelInc("CAUSAL_FUNNEL_RECORDS_EVICTED_6899")
                    ForensicLogger.lifecycle(
                        "CAUSAL_FUNNEL_RECORDS_EVICTED_6899",
                        "removed=$removed remaining=${records.size} ttlMs=$RECORD_TTL_MS_6899 " +
                            "softCap=$RECORD_SOFT_CAP_6899 lifetimeEvicted=${evicted6899.get()}",
                    )
                } catch (_: Throwable) {}
            }
        } finally {
            sweeping6899.set(false)
        }
    }

    private fun keyString(k: CausalKey): String =
        "${k.runId}|${k.mode}|${k.mint}|${k.lane}|${k.authorityVersion}|${k.intentId}"

    /**
     * V5.0.7464 — recover only provenance-proven early lineage.
     *
     * Some specialists are elected after the initial Toolkit hypothesis pass.
     * Their scanner/intake lane affinity already exists in GlobalTradeRegistry,
     * but the causal funnel previously started at MARK/SIZE and therefore
     * rejected real TICKET/EXEC/OPEN stages as NO_DISCOVER/NO_INTENT.
     *
     * This is NOT generic predecessor fabrication:
     *   - DISCOVER is added only when the registry proves this exact mint had
     *     this exact specialist lane affinity at intake.
     *   - QUALIFY is added only because the caller is already at OWNER or a
     *     later executable stage for that same immutable causal key.
     *   - INTENT/FDG/MARK/SIZE are never invented here.
     */
    fun ensureAffinityLineage7464(key: CausalKey, downstreamStage: Stage): Boolean {
        if (key.mint.isBlank() || key.lane.isBlank()) return false
        if (downstreamStage.ordinal < Stage.OWNER.ordinal) return false
        // V5.0.7809 — compare canonical lane names on BOTH sides. Scanner/feed
        // producers write raw aliases (CASH_GEN, BLUE_CHIP, DIP, SNIPER, ...)
        // while the causal key is canonical, so a provenance-proven intake was
        // reported NO_DISCOVER. Same proof, same lane — only the spelling is
        // folded (Field Manual L415: reconcile with what actually happened).
        val laneKey = CanonicalLaneIdentity6506.canonical(key.lane)
        val affinity = try {
            com.lifecyclebot.engine.GlobalTradeRegistry.getLaneAffinity(key.mint)
                .map { CanonicalLaneIdentity6506.canonical(it) }
                .toSet()
        } catch (_: Throwable) { emptySet() }

        // V5.0.7815 — the resident specialist book is also first-hand discovery
        // provenance. 7803 deliberately moved specialist hunting out of the
        // generic registry, but 7464 still recognised ONLY registry affinity.
        // A real resident MOONSHOT/SHITCOIN/etc candidate could therefore reach
        // immutable MARK + SIZE + TICKET while the causal recorder said
        // NO_DISCOVER, causing 7810's correct anti-phantom SIZE guard to withhold
        // SIZED_EXECUTABLE and later suppress real EXEC/OPEN as orphan stages.
        //
        // Entry() is lane+mint exact and prunes expired/LOST book state. It does
        // not infer a lane from execution or manufacture a discovery after the
        // fact; it proves the specialist had already made the mint resident.
        val residentProof7815 = try {
            com.lifecyclebot.engine.market.SpecialistCandidateBooks7803
                .entry(laneKey, key.mint)
                ?.takeIf {
                    it.state != com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.State.LOST &&
                        it.state != com.lifecyclebot.engine.market.SpecialistCandidateBooks7803.State.EXPIRED
                }
        } catch (_: Throwable) { null }
        val registryProof7815 = laneKey in affinity
        if (!registryProof7815 && residentProof7815 == null) {
            try { PipelineHealthCollector.labelInc("SPECIALIST_AFFINITY_LINEAGE_NO_PROOF_7464_$laneKey") } catch (_: Throwable) {}
            return false
        }

        val rec = getOrCreateRecord7480(key)
        var discoverAdded = false
        var qualifyAdded = false
        synchronized(rec) {
            val now = System.currentTimeMillis()
            if (Stage.DISCOVER !in rec.stages) {
                rec.stages[Stage.DISCOVER] = now
                rec.outcomes += if (registryProof7815)
                    "DISCOVER_FROM_REGISTRY_AFFINITY_7464"
                else "DISCOVER_FROM_RESIDENT_SPECIALIST_7815"
                discoverAdded = true
            }
            if (Stage.QUALIFY !in rec.stages) {
                rec.stages[Stage.QUALIFY] = now
                rec.outcomes += "QUALIFY_PROVEN_BY_DOWNSTREAM_AUTHORITY_7464"
                qualifyAdded = true
            }
        }
        try {
            if (discoverAdded) {
                PipelineHealthCollector.labelInc("SPECIALIST_DISCOVER_AFFINITY_RECOVERED_7464_$laneKey")
                if (!registryProof7815 && residentProof7815 != null)
                    PipelineHealthCollector.labelInc("SPECIALIST_DISCOVER_RESIDENT_RECOVERED_7815_$laneKey")
            }
            if (qualifyAdded) PipelineHealthCollector.labelInc("SPECIALIST_QUALIFY_AUTHORITY_RECOVERED_7464_$laneKey")
        } catch (_: Throwable) {}
        return discoverAdded || qualifyAdded
    }

    fun stamp6625(key: CausalKey, stage: Stage, outcome: String = stage.name) {
        if (key.intentId.isBlank() || key.mint.isBlank() || key.lane.isBlank()) {
            rejectedBlankIds.incrementAndGet()
            try {
                PipelineHealthCollector.labelInc("SPECIALIST_CAUSAL_BLANK_ID_REJECTED_6647")
                ForensicLogger.lifecycle("SPECIALIST_CAUSAL_BLANK_ID_REJECTED_6647", "stage=$stage lane=${key.lane} mintBlank=${key.mint.isBlank()} intentBlank=${key.intentId.isBlank()}")
            } catch (_: Throwable) {}
            return
        }
        // V5.0.7521 — direct downstream writers (SIZE/TICKET/EXEC/OPEN) do not
        // all flow through ToolkitSignalSheet.recordDeskStage. Recover provenance-
        // proven intake affinity here as well, at the canonical recorder, so a real
        // OPEN cannot be invalidated merely because its caller skipped the helper.
        if (stage.ordinal >= Stage.OWNER.ordinal) {
            try { ensureAffinityLineage7464(key, stage) } catch (_: Throwable) {}
        }
        // V5.0.7508 — every causal record creation path MUST flow
        // through the lane-indexing helper. 7480 accidentally left stamp6625
        // on raw records.computeIfAbsent, which created real records with no
        // lane index and made every specialist report DEAD.
        try { sweepIfNeeded6899(System.currentTimeMillis()) } catch (_: Throwable) {}
        val rec = getOrCreateRecord7480(key)
        var missingPredecessor7537 = ""
        synchronized(rec) {
            val now = System.currentTimeMillis()
            val hasFdgAllow7537 = "FDG_ALLOW" in rec.outcomes || "FDG" in rec.outcomes
            val hasMark7537 = "MARK_READY" in rec.outcomes || "MARK" in rec.outcomes
            val hasSize7537 = "SIZED_EXECUTABLE" in rec.outcomes || "SIZE" in rec.outcomes

            // V5.0.7537 — downstream truth never manufactures upstream truth.
            // Record the raw stage exactly as observed, but keep validated counts
            // dependent on independently stamped predecessors.
            missingPredecessor7537 = when (stage) {
                Stage.TICKET -> when {
                    Stage.INTENT !in rec.stages -> "NO_INTENT"
                    !hasFdgAllow7537 -> "NO_FDG_ALLOW"
                    !hasMark7537 -> "NO_MARK_READY"
                    !hasSize7537 -> "NO_EXECUTABLE_SIZE"
                    else -> ""
                }
                Stage.EXEC -> when {
                    Stage.TICKET !in rec.stages -> "NO_TICKET"
                    Stage.INTENT !in rec.stages -> "NO_INTENT"
                    !hasFdgAllow7537 -> "NO_FDG_ALLOW"
                    !hasMark7537 -> "NO_MARK_READY"
                    !hasSize7537 -> "NO_EXECUTABLE_SIZE"
                    else -> ""
                }
                Stage.OPEN -> when {
                    Stage.EXEC !in rec.stages -> "NO_EXEC"
                    Stage.TICKET !in rec.stages -> "NO_TICKET"
                    Stage.INTENT !in rec.stages -> "NO_INTENT"
                    !hasFdgAllow7537 -> "NO_FDG_ALLOW"
                    !hasMark7537 -> "NO_MARK_READY"
                    !hasSize7537 -> "NO_EXECUTABLE_SIZE"
                    else -> ""
                }
                else -> ""
            }
            rec.stages[stage] = now
            rec.outcomes += outcome.uppercase()
            if (missingPredecessor7537.isNotBlank()) {
                rec.outcomes += "ORPHAN_${stage.name}_${missingPredecessor7537}_7537"
            }
        }
        try {
            PipelineHealthCollector.labelInc("CAUSAL_FUNNEL_STAGE_${stage.name}_${key.lane}_6625")
            if (missingPredecessor7537.isNotBlank()) {
                val lane7537 = key.lane.uppercase()
                PipelineHealthCollector.labelInc("SPECIALIST_CAUSAL_ORPHAN_STAGE_7537")
                PipelineHealthCollector.labelInc("SPECIALIST_CAUSAL_ORPHAN_STAGE_7537_${stage.name}")
                PipelineHealthCollector.labelInc("SPECIALIST_CAUSAL_ORPHAN_STAGE_7537_${lane7537}")
                PipelineHealthCollector.labelInc("SPECIALIST_CAUSAL_ORPHAN_STAGE_7537_${stage.name}_${missingPredecessor7537}")
                ForensicLogger.lifecycle(
                    "SPECIALIST_CAUSAL_ORPHAN_STAGE_7537",
                    "lane=$lane7537 stage=${stage.name} missing=$missingPredecessor7537 " +
                        "mint=${key.mint.take(12)} intent=${key.intentId.take(48)} action=raw_only_no_predecessor_fabrication",
                )
            }
        } catch (_: Throwable) {}
    }
    fun stageCounts6625(lane: String): Map<Stage, Int> {
        val result = mutableMapOf<Stage, Int>()
        for (r in laneRecords7480(lane)) {
            synchronized(r) {
                for (s in r.stages.keys) result[s] = (result[s] ?: 0) + 1
            }
        }
        return result
    }
    data class LaneSnapshot6647(
        val lane: String,
        val counts: Map<Stage, Int>,
        val outcomes: Map<String, Int>,
        val phantomSizedOnly: Int,
        /** V5.0.6883 — which predecessor each phantom record was missing,
         *  keyed "NO_DISCOVER" / "NO_INTENT" / "NO_MARK". A record can be
         *  counted under more than one. */
        val phantomMissing6883: Map<String, Int> = emptyMap(),
        /** V5.0.6883 — one representative orphaned intentId, so the operator
         *  can grep the exact key rather than infer it. */
        val phantomSampleIntentId6883: String = "",
        /**
         * V5.0.7086 §"ticket=0" DID NOT MEAN NO TICKET WAS CREATED.
         *
         * `counts` is CAUSALLY VALIDATED, not raw. A stage is only tallied when
         * the same keyed record also carries its predecessors:
         *
         *     Stage.TICKET -> Stage.INTENT in r.stages && fdgAllowed
         *                     && executableSize && markReady
         *
         * So a record missing Stage.INTENT reports ticket=0 and exec=0 no matter
         * how many tickets it actually reached. The operator's report has
         * QUALITY at sized=20 ticket=0 with phantomMissing MOSTLY NO_INTENT, and
         * PROJECT_SNIPER at 27 phantoms the same way — which is exactly the
         * condition that zeroes the two stages being read as a choke.
         *
         * That makes "TICKET_CHOKED" ambiguous between two very different
         * states: no ticket was built, or a ticket was built and the funnel
         * refused to count it. §1 and §2 of the directive are aimed at the
         * first. Aiming a high-risk authority change at the second would repeat
         * V5.0.7084, where "forced=34" turned out to be a second count of the
         * open book and the target was unreachable by construction.
         *
         * So the raw stage tally is carried alongside the validated one. No
         * behaviour changes; this decides whether §1/§2 have a defect to fix.
         */
        val rawCounts7086: Map<Stage, Int> = emptyMap(),
    )
    fun laneSnapshot6647(lane: String): LaneSnapshot6647 {
        val counts = mutableMapOf<Stage, Int>()
        val outcomes = mutableMapOf<String, Int>()
        var phantom = 0
        // V5.0.6883 §A_PHANTOM_COUNT_NAMES_NO_CULPRIT — phantomSizedOnly has
        // been failing the J_PHANTOM_SIZED_ONLY acceptance invariant since
        // 6845 (42 of 46 runs at 5.0.6881) and the only thing the snapshot
        // reported was the count. Which of the three predecessors was absent,
        // and on which key, was computed here and thrown away — so every
        // diagnosis of it has been inference. Record the breakdown.
        val phantomMissing6883 = mutableMapOf<String, Int>()
        val rawCounts7086 = mutableMapOf<Stage, Int>()
        var phantomSample6883 = ""
        for (r in laneRecords7480(lane)) {
            synchronized(r) {
                r.outcomes.forEach { outcome -> outcomes[outcome] = (outcomes[outcome] ?: 0) + 1 }
                val executableSize = "SIZED_EXECUTABLE" in r.outcomes || "SIZE" in r.outcomes
                val fdgAllowed = "FDG_ALLOW" in r.outcomes || "FDG" in r.outcomes
                val markReady = "MARK_READY" in r.outcomes || "MARK" in r.outcomes
                if (executableSize && (Stage.DISCOVER !in r.stages || Stage.INTENT !in r.stages || !markReady)) {
                    phantom++
                    if (Stage.DISCOVER !in r.stages) phantomMissing6883["NO_DISCOVER"] = (phantomMissing6883["NO_DISCOVER"] ?: 0) + 1
                    if (Stage.INTENT !in r.stages) phantomMissing6883["NO_INTENT"] = (phantomMissing6883["NO_INTENT"] ?: 0) + 1
                    if (!markReady) phantomMissing6883["NO_MARK"] = (phantomMissing6883["NO_MARK"] ?: 0) + 1
                    if (phantomSample6883.isEmpty()) phantomSample6883 = r.key.intentId.take(48)
                }
                for (stage in r.stages.keys) {
                    // V5.0.7086 — the raw tally, recorded before validation so
                    // the two can be compared. This is what the record actually
                    // reached; `counts` below is what it reached WITH a complete
                    // causal lineage.
                    rawCounts7086[stage] = (rawCounts7086[stage] ?: 0) + 1
                    // Later stages are executable telemetry only when the
                    // same keyed record contains its causal predecessors.
                    val valid = when (stage) {
                        Stage.FDG -> fdgAllowed
                        Stage.MARK -> markReady
                        Stage.SIZE -> executableSize && Stage.DISCOVER in r.stages && Stage.INTENT in r.stages && markReady
                        Stage.TICKET -> Stage.INTENT in r.stages && fdgAllowed && executableSize && markReady
                        Stage.EXEC -> Stage.INTENT in r.stages && fdgAllowed && executableSize && markReady && Stage.TICKET in r.stages
                        Stage.OPEN -> Stage.INTENT in r.stages && fdgAllowed && executableSize && markReady && Stage.TICKET in r.stages && Stage.EXEC in r.stages
                        else -> true
                    }
                    if (valid) counts[stage] = (counts[stage] ?: 0) + 1
                }
            }
        }
        return LaneSnapshot6647(
            lane, counts, outcomes, phantom,
            phantomMissing6883 = phantomMissing6883,
            phantomSampleIntentId6883 = phantomSample6883,
            rawCounts7086 = rawCounts7086,
        )
    }

    /**
     * V5.0.7809 §PHANTOM_WAS_A_GAUGE_DELTA (Field Manual L328 — measure the
     * thing, not a proxy). ExecutionSpineAcceptance6647 used to subtract two
     * laneSnapshot6647().phantomSizedOnly gauges. That gauge counts every live
     * record, so (a) a record SIZED milliseconds before the closing sample whose
     * MARK/INTENT stamp was still in flight counted as phantom, and (b) TTL
     * eviction of old phantoms could net out genuinely new ones. This returns
     * the exact population: records whose executable SIZE stamp landed inside
     * [fromInclusiveMs, toInclusiveMs] and that still lack DISCOVER, INTENT or
     * MARK_READY when read. The predicate is identical to laneSnapshot6647's.
     */
    /**
     * V5.0.7810 — executable sizing is a downstream fact, not an advisory
     * calculator output. A SIZED_EXECUTABLE producer may stamp only when this
     * exact immutable causal record already owns DISCOVER + INTENT + MARK_READY.
     * This prevents advisory/resolver sizing from manufacturing executable
     * progress and removes J_PHANTOM_SIZED_ONLY at its producer boundary.
     */
    fun executablePredecessorsReady7810(key: CausalKey): Boolean {
        val rec = records[keyString(key)] ?: return false
        return synchronized(rec) {
            Stage.DISCOVER in rec.stages &&
                Stage.INTENT in rec.stages &&
                ("MARK_READY" in rec.outcomes || "MARK" in rec.outcomes)
        }
    }

    fun phantomSizedInWindow7809(lane: String, fromInclusiveMs: Long, toInclusiveMs: Long): Int {
        var n = 0
        for (r in laneRecords7480(lane)) {
            synchronized(r) {
                val sizedAt = r.stages[Stage.SIZE]
                val executableSize = "SIZED_EXECUTABLE" in r.outcomes || "SIZE" in r.outcomes
                if (sizedAt != null && executableSize && sizedAt in fromInclusiveMs..toInclusiveMs) {
                    val markReady = "MARK_READY" in r.outcomes || "MARK" in r.outcomes
                    if (Stage.DISCOVER !in r.stages || Stage.INTENT !in r.stages || !markReady) n++
                }
            }
        }
        return n
    }

    /** Resolve position/finality telemetry back to the newest keyed record
     * for the same mint and lane without inventing a new aggregate identity. */
    fun latestCandidateVersion6647(mint: String, lane: String): Long? = laneRecords7480(lane)
        .filter { it.key.mint == mint }
        .maxByOrNull { record -> synchronized(record) { record.stages.values.maxOrNull() ?: 0L } }
        ?.key?.intentId?.split(':')?.getOrNull(1)?.toLongOrNull()
    // V5.0.7524 — downstream callbacks can arrive after a newer scanner
    // generation has already created another record for the same mint/lane.
    // "latest" is therefore not the same thing as "the sealed attempt this
    // callback belongs to". Resolve the immutable intent identity first.
    fun keyForIntent7524(mint: String, lane: String, intentId: String, mode: String): CausalKey? =
        laneRecords7480(lane)
            .asSequence()
            .map { it.key }
            .firstOrNull {
                it.mint == mint &&
                    it.intentId == intentId &&
                    it.mode.equals(mode, true)
            }

    fun latestKey6647(mint: String, lane: String): CausalKey? = laneRecords7480(lane)
        .filter { it.key.mint == mint }
        .maxByOrNull { record -> synchronized(record) { record.stages.values.maxOrNull() ?: 0L } }
        ?.key

    /** V5.0.6713 — exact OPEN causal record awaiting canonical terminal finality. */
    fun latestUnfinalizedOpenKey6713(mint: String, lane: String): CausalKey? = laneRecords7480(lane)
        .filter { it.key.mint == mint }
        .filter { record -> synchronized(record) {
            Stage.OPEN in record.stages && Stage.FINALIZE !in record.stages
        } }
        .maxByOrNull { record -> synchronized(record) { record.stages[Stage.OPEN] ?: 0L } }
        ?.key

    /** V5.0.6713 — finalized causal record awaiting a real learner ACK. */
    fun latestFinalizedUnlearnedKey6713(mint: String, lane: String): CausalKey? = laneRecords7480(lane)
        .filter { it.key.mint == mint }
        .filter { record -> synchronized(record) {
            Stage.FINALIZE in record.stages && Stage.LEARN !in record.stages
        } }
        .maxByOrNull { record -> synchronized(record) { record.stages[Stage.FINALIZE] ?: 0L } }
        ?.key

    fun statusLine(): String =
        "records=${records.size} indexedLanes=${recordKeysByLane7480.size} evicted6899=${evicted6899.get()} softCap=$RECORD_SOFT_CAP_6899"
    internal fun resetForTest() {
        records.clear()
        recordKeysByLane7480.clear()
        rejectedBlankIds.set(0L)
    }
}

/** Actual worker/heartbeat/queue ownership for each enabled specialist. */
object SpecialistRuntimeRegistry6647 {
    data class Traffic(val stage: String, val eventId: String, val atMs: Long = System.currentTimeMillis())
    data class Snapshot(
        val lane: String,
        val runtimeAlive: Boolean,
        val trafficSeen: Boolean,
        val heartbeatAtMs: Long,
        val queueOwner: String,
        val queueDepth: Int,
    )
    private data class State(
        // V5.0.6653 — this is a liveness sample, not a work queue.  The old
        // former bounded queue accumulated every causal event even though the
        // worker only discarded one item per poll, producing permanent 255/256
        // saturation and misleading "runtime alive" signals.  Stage counters
        // remain lossless in ToolkitSignalSheet; this slot coalesces only the
        // newest heartbeat sample.
        val latestTraffic: AtomicReference<Traffic?> = AtomicReference(null),
        val heartbeat: AtomicLong = AtomicLong(0L),
        val trafficAt: AtomicLong = AtomicLong(0L),
        @Volatile var owner: String = "",
        @Volatile var job: kotlinx.coroutines.Job? = null,
    )
    private val states = ConcurrentHashMap<String, State>()
    private val coalescedEmitAt7411 = ConcurrentHashMap<String, AtomicLong>()
    private const val COALESCED_EMIT_INTERVAL_MS_7411 = 10_000L
    private fun state(lane: String) = states.computeIfAbsent(lane.uppercase()) { State() }
    fun offer(lane: String, stage: String, eventId: String) {
        if (eventId.isBlank()) return
        val s = state(lane)
        val now = System.currentTimeMillis()
        val previous = s.latestTraffic.getAndSet(Traffic(stage, eventId, now))
        s.trafficAt.set(now)
        if (previous != null) {
            val laneKey7411 = lane.uppercase()
            val last = coalescedEmitAt7411.computeIfAbsent(laneKey7411) { AtomicLong(0L) }
            val prior = last.get()
            if (now - prior >= COALESCED_EMIT_INTERVAL_MS_7411 && last.compareAndSet(prior, now)) {
                try { PipelineHealthCollector.labelInc("SPECIALIST_RUNTIME_SAMPLE_COALESCED_6653") } catch (_: Throwable) {}
            }
        }
    }
    fun register(lane: String, owner: String, job: kotlinx.coroutines.Job) { state(lane).apply { this.owner = owner; this.job = job; heartbeat.set(System.currentTimeMillis()) } }
    fun heartbeat(lane: String) { state(lane).heartbeat.set(System.currentTimeMillis()) }
    fun poll(lane: String): Traffic? = state(lane).latestTraffic.getAndSet(null)
    fun stopped(lane: String, job: kotlinx.coroutines.Job) { state(lane).apply { if (this.job === job) this.job = null } }
    fun snapshot(lane: String, nowMs: Long = System.currentTimeMillis()): Snapshot {
        val s = state(lane)
        return Snapshot(lane, s.job?.isActive == true && s.owner.isNotBlank() &&
            nowMs - s.heartbeat.get() <= 15_000L,
            s.trafficAt.get() > 0L, s.heartbeat.get(), s.owner,
            if (s.latestTraffic.get() == null) 0 else 1)
    }
}

/**
 * V5.0.6625 §P6 UI_OFF_MAIN_THREAD_AUDIT.
 *
 * Operator: "6.3-second frame gaps. MainActivity.onCreate, token-card
 *   construction, position rendering and MarkAuthorityIntegrityGate
 *   6496.evaluate should not do expensive work on the main thread."
 *
 * Every candidate offender wraps itself with recordMainThreadWork6625
 * (site, durationMs). Long-duration entries emit the counter so the
 * operator can grep which UI operation is holding the Main thread and
 * drive it into a background dispatcher.
 */
object UiOffMainAudit6625 {
    private val longRuns = AtomicLong(0L)
    private val perSite = ConcurrentHashMap<String, AtomicLong>()

    /** Threshold matches an Android frame (~16ms) plus a small slack. */
    private const val LONG_MS = 32L

    fun recordMainThreadWork6625(site: String, durationMs: Long) {
        if (durationMs < LONG_MS) return
        val onMain = try {
            android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
        } catch (_: Throwable) { false }
        if (!onMain) return
        longRuns.incrementAndGet()
        perSite.computeIfAbsent(site) { AtomicLong(0L) }.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("UI_MAIN_THREAD_LONG_RUN_6625")
            PipelineHealthCollector.labelInc("UI_MAIN_THREAD_LONG_RUN_${site.uppercase()}_6625")
            ForensicLogger.lifecycle("UI_MAIN_THREAD_LONG_RUN_6625",
                "site=$site durationMs=$durationMs threshold=${LONG_MS} " +
                    "action=move_to_background_dispatcher")
        } catch (_: Throwable) {}
    }

    fun statusLine(): String {
        val top = perSite.entries.sortedByDescending { it.value.get() }.take(6)
            .joinToString(",") { "${it.key}=${it.value.get()}" }
        return "longRuns=${longRuns.get()} top=[$top]"
    }
    internal fun resetForTest() { longRuns.set(0L); perSite.clear() }
}
