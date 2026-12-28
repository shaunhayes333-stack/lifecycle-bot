package com.lifecyclebot.engine.truth

import android.content.Context
import android.content.SharedPreferences
import com.lifecyclebot.engine.ForensicLogger
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6464 §P0-#5 — TYPED ECONOMIC EVENT SCHEMA.
 *
 * OPERATOR MANDATE:
 *   "Current journal fields sol/cost/pnl are too ambiguous to
 *    independently verify partial-close PnL. Replace with typed:
 *    BUY: executedCostSol, filledQty, fillPrice.
 *    SELL/PARTIAL: soldQty, allocatedCostBasisSol, grossProceedsSol,
 *      exitFeesSol, netProceedsSol, realizedPnlSol, realizedReturnPct,
 *      remainingQty, remainingCostBasisSol.
 *    allocatedCostBasis = preRemainingCostBasis * soldQty / preRemainingQty
 *    realizedPnlSol = netProceedsSol - allocatedCostBasisSol
 *    realizedReturnPct = realizedPnlSol / allocatedCostBasisSol * 100
 *    No generic numeric PNL field may ambiguously represent ratio,
 *    percent, SOL, or proceeds."
 *
 * DESIGN
 * ──────
 * A typed sidecar journal that lives PARALLEL to the legacy Trade
 * history rows. Executor paths call `recordBuy` / `recordSell` at
 * the same convergence points that write to the legacy journal.
 * Consumers (CanonicalPaperReplay6464, learners, EV estimator) prefer
 * this sidecar when reconstructing PnL; the legacy journal remains
 * for UI compatibility.
 *
 * The sidecar is bounded at 8192 rows (typical run) with FIFO
 * eviction. `snapshot()` returns a copy for read-only consumers.
 */
object EconomicEventSchema6464 {

    sealed class Event {
        abstract val atMs: Long
        abstract val mode: String            // "paper" | "live"
        abstract val positionId: String
        abstract val mint: String
        abstract val symbol: String
        abstract val idempotencyKey: String  // sellExecutionId/fillId/signature — buys can reuse a distinct key
    }

    data class Buy(
        override val atMs: Long,
        override val mode: String,
        override val positionId: String,
        override val mint: String,
        override val symbol: String,
        override val idempotencyKey: String,
        val executedCostSol: Double,      // principal token cost; excludes entry fee
        val entryFeesSol: Double = 0.0,    // typed separately for conservation
        val filledQty: java.math.BigInteger,
        // USD per token. The canonical replay validates this against
        // executedCostSol + filledQty and quarantines legacy SOL/token rows.
        val fillPrice: Double,
        val tokenDecimals: Int = 9,        // actual metadata; -1 when unknown
        val quantityScale: Int = tokenDecimals, // immutable raw accounting representation
        /**
         * V5.0.6879 §THE_DURABLE_BUY_EVENT_CARRIED_NO_LANE — this is the last piece
         * of the UNKNOWN cohort.
         *
         * LaneAttributionLedger6427 is the authority on which lane opened a position,
         * and it lived only in memory. V5.0.6855 gave it export/import so it survives
         * a restart, but the ledger is still a side-car: if it is ever cleared,
         * pruned, or missed on a restore ordering, the consumers substitute a
         * placeholder rather than failing loudly — CanonicalPositionAuthority6441 at
         * :1042/:1104/:1142/:1164/:1229 all read
         * `getEntryLane(pid) ?: "UNRESOLVED_OWNER_6741"`.
         *
         * The lane belongs ON the economic event. A Buy is the fact that a lane spent
         * capital; recording the spend without recording who spent it is an
         * incomplete record, and no amount of side-car persistence makes it complete.
         * Defaulted so every existing recordBuy call site compiles unchanged, and
         * recordBuy self-hydrates it from the ledger at write time — which is exactly
         * the moment the in-memory ledger is correct.
         */
        val lane: String = "",
        // V5.0.7258 — durable class identity is required to rebuild the same
        // valuation semantics after process restart. Blank is retained for
        // historical rows and repaired from positionId/lane on replay.
        val assetClassTag: String = "",
    ) : Event()

    data class Sell(
        override val atMs: Long,
        override val mode: String,
        override val positionId: String,
        override val mint: String,
        override val symbol: String,
        override val idempotencyKey: String,
        val partial: Boolean,
        val soldQty: java.math.BigInteger,
        val allocatedCostBasisSol: Double,
        val grossProceedsSol: Double,
        val exitFeesSol: Double,
        val netProceedsSol: Double,
        val realizedPnlSol: Double,
        val realizedReturnPct: Double,
        val remainingQty: java.math.BigInteger,
        val remainingCostBasisSol: Double,
        /**
         * V5.0.7032 §A_SALE_MUST_CARRY_WHAT_PRICED_IT.
         *
         * The mark this sale was priced at (USD per token) and the SOL/USD
         * rate used to express its proceeds in SOL. Both default to 0.0, and
         * that default is load-bearing: a Sell row with solUsdAtExit = 0 was
         * written before 7032 and therefore CANNOT BE RECONSTRUCTED.
         *
         * WHY THIS MATTERS AND WHY IT WAS MISSING. V5.0.7029 found that the
         * paper partial paths computed `sellQty * actualPrice` — tokens times
         * USD per token, i.e. USD — and booked it as SOL proceeds, inflating
         * them by the SOL/USD rate. 7029 fixed the live path and added a
         * commit-boundary check that reconstructs proceeds as quantity x
         * price, which it can do because it holds both.
         *
         * It cannot be done to the rows already on disk. grossProceedsSol is
         * recorded; the mark that produced it is not, and neither is the rate.
         * So a corrupted partial and a genuine 140x runner are, in the stored
         * data, THE SAME ROW. That is why this repair is a quarantine and not
         * a restatement: dividing history by today's SOL price would be
         * inventing the number rather than recovering it, which is the defect
         * class this whole repair exists to remove.
         *
         * Recorded from here on so the question is answerable forever after.
         */
        val exitPriceUsd: Double = 0.0,
        val solUsdAtExit: Double = 0.0,
        val performanceFeeSol8391: Double = 0.0,
        /**
         * V5.0.8418 — proceeds were derived as `soldBasisSol x (1 + pnl%)` (CanonicalPaperTransaction6486.partial, the
         * cross-asset path, checked by 6510's 7066 ratio bound and 7056's basis-derived branch). SOL by construction: there
         * is no SOL/USD rate to record, so solUsdAtExit = 0 on such a row is NOT the pre-7032 "unreconstructible" marker.
         */
        val basisDerived8418: Boolean = false,
        // Only the tx-meta finalizer supplies this; legacy/paper receipts remain non-authorizing.
        val confirmedSignature8422: String = "",
        val exitReason8422: String = "",
    ) : Event()

    data class ReplayCarry6489(
        val established: Boolean = false,
        val cashDeltaSol: Double = 0.0,
        val openCostSol: Double = 0.0,
        val realizedPnlSol: Double = 0.0,
        val feesSol: Double = 0.0,
        val perMintQty: Map<String, java.math.BigInteger> = emptyMap(),
        val perMintCostSol: Map<String, Double> = emptyMap(),
        val perMintTokenDecimals: Map<String, Int> = emptyMap(),
        val perMintQuantityScale: Map<String, Int> = emptyMap(),
    )

    data class ReplayFrame9324(
        val version: Long,
        val events: List<Event>,
        val carry: ReplayCarry6489,
        val exactLots: Map<String, CarryLot9324>,
        val legacyUnattributed: ReplayCarry6489,
        val provenanceComplete: Boolean,
        val provenanceReason: String,
    )

    @Synchronized
    fun replayFrame9324(): ReplayFrame9324 = ReplayFrame9324(eventVersion.get(), snapshot(), replayCarry6489,
        exactLots9324, legacyUnattributed9324, provenanceComplete9324 && loadFailure9324 == null,
        loadFailure9324 ?: provenanceReason9324)

    private const val CAP = 8192
    private const val PREFS = "canonical_economic_events_6486"
    private const val KEY_PREFIX = "event:"
    private const val REPLAY_CARRY_KEY_6489 = "replay_carry_6489"
    // V5.0.7558 — the durable event log itself no longer lives in this
    // SharedPreferences file. See EVENT_LOG_FILE_6558 below; PREFS now only
    // ever holds the single REPLAY_CARRY_KEY_6489 row.
    private const val EVENT_LOG_FILE_6558 = "economic_events_6486.ndjson"
    // Amortizes eviction compaction: rewriting the whole log file on every
    // single eviction would reintroduce the same O(n)-per-write cost this
    // migration exists to remove. Batching keeps it O(1) amortized.
    private const val COMPACT_EVERY_6558 = 512
    private val events = ConcurrentLinkedDeque<Event>()
    private val eventKeys = ConcurrentHashMap.newKeySet<String>()
    // ConcurrentLinkedDeque.size walks the entire deque. Calling it for every
    // restored event made the 8,192-row cold-start path quadratic and could
    // hold service bootstrap past the runtime-smoke deadline.
    private val eventCount = AtomicInteger(0)
    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var eventLogFile6558: java.io.File? = null
    // V5.0.7558 — a single background writer, never the framework's
    // QueuedWork. Android forces QueuedWork.processPendingWork() to run
    // synchronously on the main thread at Activity/Service lifecycle
    // boundaries so a killed process cannot lose an in-flight
    // SharedPreferences.apply(); with up to 8192 economic-event keys stored
    // one-per-row in a single prefs file, every recordBuy/recordSell queued
    // a full-file rewrite there, and that queue is exactly what a later
    // lifecycle transition blocked main on — the device's own ANR sampler
    // attributes the plurality of samples to this stack
    // (QueuedWork.processPendingWork / SharedPreferencesImpl.writeToFile).
    // Writing this log to a private file we own entirely removes it from
    // QueuedWork's reach: appends are cheap (one line), and eviction only
    // rewrites the file in bounded, infrequent batches (COMPACT_EVERY_6558).
    private val ioExecutor6558 = com.lifecyclebot.util.IdleThreads9728.single { r ->
        Thread(r, "EconomicEventLog-6558-IO").apply { isDaemon = true }
    }
    private val pendingEvictions6558 = AtomicInteger(0)
    @Volatile private var initialized = false
    /** An empty snapshot before boot restoration is not proof that canonical sell slices are absent. */
    fun isReady8521(): Boolean = initialized
    @Volatile private var replayCarry6489 = ReplayCarry6489()
    private var exactLots9324: Map<String, CarryLot9324> = emptyMap()
    private var legacyUnattributed9324 = ReplayCarry6489()
    private var provenanceComplete9324 = true
    private var provenanceReason9324 = "EXACT_CHECKPOINT"
    @Volatile private var loadFailure9324: String? = null
    private val storageGeneration9324 = AtomicLong()
    private val storageIoLock9324 = Any()
    private val ordinalByKey9324 = HashMap<String, Long>()
    private var highOrdinal9324 = 0L
    private var throughOrdinal9324 = 0L
    private val checkpointRetry9324 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val recordedBuys = AtomicLong(0L)
    private val recordedSells = AtomicLong(0L)
    private val recordedPartials = AtomicLong(0L)
    private val arithDivergences = AtomicLong(0L)
    private val eventVersion = AtomicLong(0L)

    @Synchronized
    fun init6486(context: Context) {
        if (initialized) return
        check(loadFailure9324 == null) { loadFailure9324.orEmpty() }
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        val f = java.io.File(context.applicationContext.filesDir, EVENT_LOG_FILE_6558)
        eventLogFile6558 = f
        val generation = synchronized(storageIoLock9324) { storageGeneration9324.incrementAndGet() }
        try {
            val lines = if (f.isFile && f.length() > 0L) f.readLines(Charsets.UTF_8).filter { it.isNotBlank() } else emptyList()
            val header = lines.firstOrNull()?.takeIf(EconomicCheckpointCodec9324::isHeader)
            if (header != null) {
                val checkpoint = EconomicCheckpointCodec9324.decodeHeader(header)
                val rows = lines.drop(1).map(EconomicCheckpointCodec9324::decodeRow)
                var expected = checkpoint.throughOrdinal + 1L
                for (row in rows) { require(row.ordinal == expected) { "CHECKPOINT_TAIL_ORDINAL_GAP" }; expected++ }
                require(expected - 1L >= checkpoint.highOrdinal) { "CHECKPOINT_TAIL_TRUNCATED" }
                replayCarry6489 = checkpoint.carry
                exactLots9324 = checkpoint.exactLots
                legacyUnattributed9324 = checkpoint.legacyUnattributed
                provenanceComplete9324 = checkpoint.provenanceComplete
                provenanceReason9324 = checkpoint.provenanceReason
                throughOrdinal9324 = checkpoint.throughOrdinal
                highOrdinal9324 = checkpoint.throughOrdinal
                rows.forEach { require(appendBounded(it.event, persist = false, restoredOrdinal9324 = it.ordinal)) { "CHECKPOINT_DUPLICATE_RECEIPT" } }
            } else {
                val rawCarry = p.getString(REPLAY_CARRY_KEY_6489, null)
                val legacyCarry = decodeReplayCarry6489(rawCarry)
                require(rawCarry.isNullOrBlank() || legacyCarry != null) { "LEGACY_CARRY_UNREADABLE" }
                val legacyKeys = p.all.keys.filter { it.startsWith(KEY_PREFIX) }
                // Legacy has no durable frontier. Keep its original bytes and never guess how often its
                // independently committed carry was already folded. Zero carry is exactly reconstructable.
                val loaded = if (lines.isNotEmpty()) lines.map { requireNotNull(decode6486(it)) { "EVENT_LOG_UNREADABLE" } }
                    else legacyKeys.map { requireNotNull(decode6486(requireNotNull(p.getString(it, null)))) }
                val ordered = loaded.sortedBy { it.atMs }
                val oldCarry = legacyCarry ?: ReplayCarry6489()
                val unknown = !EconomicCheckpointCodec9324.isZero(oldCarry)
                if (unknown) {
                    preserveLegacyBytes9324(f, rawCarry, legacyKeys.associateWith { p.getString(it, null) })
                    replayCarry6489 = immutableCarry9324(oldCarry)
                    legacyUnattributed9324 = replayCarry6489
                    provenanceComplete9324 = false
                    provenanceReason9324 = "LEGACY_CARRY_FRONTIER_UNAVAILABLE"
                    // The old prefix may already be in carry once or several times. Preserve it on disk;
                    // no amount is subtracted, multiplied, assigned to a new lot or counted again here.
                    val omitted = (ordered.size - CAP).coerceAtLeast(0)
                    throughOrdinal9324 = omitted.toLong()
                    highOrdinal9324 = throughOrdinal9324
                    ordered.drop(omitted).forEach { appendBounded(it, persist = false) }
                } else {
                    replayCarry6489 = immutableCarry9324(oldCarry)
                    ordered.forEach { appendBounded(it, persist = false) }
                }
                // First migration is one atomic header+tail replacement before legacy keys are retired.
                check(compactEventLog6558(captureCheckpoint9324(), f, generation)) { "CHECKPOINT_MIGRATION_WRITE_FAILED" }
                if (legacyKeys.isNotEmpty()) {
                    val editor = p.edit()
                    legacyKeys.forEach { editor.remove(it) }
                    editor.apply()
                    try { PipelineHealthCollector.labelInc("ECONOMIC_EVENT_LOG_MIGRATED_FROM_PREFS_6558") } catch (_: Throwable) {}
                    try { PipelineHealthCollector.labelInc("ECONOMIC_EVENT_LEGACY_PREFS_KEYS_PURGED_6558") } catch (_: Throwable) {}
                }
            }
            recordedBuys.set(events.count { it is Buy }.toLong())
            recordedSells.set(events.count { it is Sell && !it.partial }.toLong())
            recordedPartials.set(events.count { it is Sell && it.partial }.toLong())
            loadFailure9324 = null
            initialized = true
            try {
                PipelineHealthCollector.labelInc("ECONOMIC_EVENTS_DURABLE_LOADED_6486")
                ForensicLogger.lifecycle("ECONOMIC_EVENTS_DURABLE_LOADED_6486", "events=${events.size}")
            } catch (_: Throwable) {}
            try { ContaminatedPartialQuarantine7032.scan() } catch (_: Throwable) {}
        } catch (failure: Throwable) {
            // A malformed/truncated checkpoint is unavailable, never an empty successful restore.
            // No fallback writes or compaction may replace its original bytes.
            loadFailure9324 = "CHECKPOINT_UNAVAILABLE:${failure.message.orEmpty().take(100)}"
            provenanceComplete9324 = false
            initialized = false
            try { PipelineHealthCollector.labelInc("ECONOMIC_CHECKPOINT_LOAD_UNAVAILABLE_9324") } catch (_: Throwable) {}
            throw IllegalStateException(loadFailure9324, failure)
        }
    }

    private fun preserveLegacyBytes9324(file: java.io.File, rawCarry: String?, values: Map<String, String?>) {
        if (file.isFile) {
            val backup = java.io.File(file.parentFile, file.name + ".legacy-before-9324")
            if (!backup.exists()) file.copyTo(backup, overwrite = false)
        }
        val metadata = java.io.File(file.parentFile, file.name + ".legacy-carry-before-9324.json")
        if (!metadata.exists()) metadata.writeText(JSONObject().put("rawCarry", rawCarry)
            .put("legacyEventValues", JSONObject(values as Map<*, *>)).toString(), Charsets.UTF_8)
    }

    fun recordBuy(
        mode: String, positionId: String, mint: String, symbol: String,
        idempotencyKey: String, executedCostSol: Double, filledQty: java.math.BigInteger,
        fillPrice: Double, entryFeesSol: Double = 0.0,
        tokenDecimals: Int = 9, quantityScale: Int = tokenDecimals,
        lane: String = "",
        assetClassTag: String = "",
        filledAtMs9727: Long = System.currentTimeMillis(),   // V5.0.9727 — a receipt recovered later keeps its own fill time
    ): Boolean {
        // V5.0.6879 — stamp the originating lane onto the durable event. Callers may
        // pass it explicitly; when they do not, resolve it from
        // LaneAttributionLedger6427 HERE, because a buy is being recorded right now
        // and that is precisely when the in-memory ledger holds the truth. After this
        // the lane is durable on the economic event itself, so a restart no longer
        // depends on a side-car map surviving to know who opened the position.
        val resolvedLane6879 = lane.trim().takeIf { it.isNotBlank() }
            ?: try { LaneAttributionLedger6427.getEntryLane(positionId)?.trim().orEmpty() } catch (_: Throwable) { "" }
        if (resolvedLane6879.isBlank()) {
            try { PipelineHealthCollector.labelInc("ECONOMIC_EVENT_BUY_NO_LANE_6879") } catch (_: Throwable) {}
        }
        val e = Buy(
            atMs = filledAtMs9727, mode = mode.lowercase(),
            positionId = positionId, mint = mint, symbol = symbol,
            idempotencyKey = idempotencyKey.ifBlank { "buy_${System.nanoTime()}" },
            executedCostSol = executedCostSol, entryFeesSol = entryFeesSol.coerceAtLeast(0.0),
            filledQty = filledQty, fillPrice = if (fillPrice.isFinite()) fillPrice else 0.0,
            tokenDecimals = tokenDecimals, quantityScale = quantityScale,
            lane = resolvedLane6879,
            assetClassTag = assetClassTag,
        )
        if (!appendBounded(e)) return false
        recordedBuys.incrementAndGet()
        try { PipelineHealthCollector.labelInc("ECONOMIC_EVENT_BUY_6464") } catch (_: Throwable) {}
        return true
    }

    /**
     * Canonical partial/full sell record. Computes typed fields from
     * preRemainingQty + preRemainingCostBasisSol + fill details so
     * every consumer sees the same numbers.
     */
    fun recordSell(
        mode: String, positionId: String, mint: String, symbol: String,
        idempotencyKey: String, partial: Boolean, soldQty: java.math.BigInteger,
        preRemainingQty: java.math.BigInteger, preRemainingCostBasisSol: Double,
        grossProceedsSol: Double, exitFeesSol: Double,
        // V5.0.7032 — what priced this sale. Defaulted so every existing
        // call site compiles unchanged; a row that leaves them at zero is
        // self-identifying as unreconstructible. See the Sell fields.
        exitPriceUsd: Double = 0.0, solUsdAtExit: Double = 0.0,
        performanceFeeSol8391: Double = 0.0,
        basisDerived8418: Boolean = false,   // V5.0.8418 — see Sell.basisDerived8418
        confirmedSignature8422: String = "", exitReason8422: String = "",
    ) {
        val idKey = idempotencyKey.ifBlank { "sell_${System.nanoTime()}" }
        val gross = grossProceedsSol.coerceAtLeast(0.0)
        val fees = exitFeesSol.coerceAtLeast(0.0)
        val net = (gross - fees).coerceAtLeast(0.0)
        val allocatedCost = if (preRemainingQty > java.math.BigInteger.ZERO && preRemainingCostBasisSol > 0.0) {
            val proportion = soldQty.toDouble() / preRemainingQty.toDouble()
            (preRemainingCostBasisSol * proportion.coerceIn(0.0, 1.0))
        } else 0.0
        // V5.0.6487 — authoritative paper realized is GROSS PnL; fees remain
        // a separate canonical field. Net proceeds are still retained explicitly.
        val realized = gross - allocatedCost
        val ret = if (allocatedCost > 0.0) realized / allocatedCost * 100.0 else 0.0
        val remainingQ = (preRemainingQty - soldQty).coerceAtLeast(java.math.BigInteger.ZERO)
        val remainingCost = (preRemainingCostBasisSol - allocatedCost).coerceAtLeast(0.0)
        val e = Sell(
            atMs = System.currentTimeMillis(), mode = mode.lowercase(),
            positionId = positionId, mint = mint, symbol = symbol,
            idempotencyKey = idKey, partial = partial,
            soldQty = soldQty,
            allocatedCostBasisSol = allocatedCost,
            grossProceedsSol = gross,
            exitFeesSol = fees,
            netProceedsSol = net,
            realizedPnlSol = realized,
            realizedReturnPct = ret,
            remainingQty = remainingQ,
            remainingCostBasisSol = remainingCost,
            exitPriceUsd = exitPriceUsd,
            solUsdAtExit = solUsdAtExit,
            performanceFeeSol8391 = performanceFeeSol8391,
            basisDerived8418 = basisDerived8418,
            confirmedSignature8422 = confirmedSignature8422, exitReason8422 = exitReason8422,
        )
        if (!appendBounded(e)) return
        // The journal is a projection of settlement, not a reward for passing legacy learning guards.
        if (e.mode == "live" && e.confirmedSignature8422.isNotBlank()) try {
            JournalEconomicReplay6619.projectConfirmedSell8422(e)
        } catch (_: Throwable) {
            PipelineHealthCollector.labelInc("LIVE_CONFIRMED_JOURNAL_RETRY_8422")
        }
        if (partial) recordedPartials.incrementAndGet() else recordedSells.incrementAndGet()
        // V5.0.7066 §9 — RE-SCAN ON EVERY SELL, not only on durable load.
        //
        // The quarantine was wired to the load path alone, on the reasoning
        // that "the data and the scan arrive together". That is true of rows
        // written by a PREVIOUS session and false of every row written by this
        // one — which is the entire session. The operator's 5.0.7065 report
        // showed scanned=false against 166 events and 32 partials, so §9 never
        // examined a single sale the bot actually made.
        //
        // A sell is the only event that can introduce a dimensionally corrupt
        // partial, so it is the exact point at which the cohort can change.
        // Scanning here means the contamination epoch opens on the sale that
        // causes it, not on the next app start.
        try { ContaminatedPartialQuarantine7032.scan() } catch (_: Throwable) {}
        try {
            PipelineHealthCollector.labelInc(if (partial) "ECONOMIC_EVENT_PARTIAL_SELL_6464" else "ECONOMIC_EVENT_SELL_6464")
        } catch (_: Throwable) {}
        // Arithmetic self-audit — canonical realized is gross minus allocated cost;
        // consumers wanting net PnL subtract exitFeesSol exactly once.
        val expected = gross - allocatedCost
        if (kotlin.math.abs(expected - realized) > 1e-6) {
            arithDivergences.incrementAndGet()
            try {
                ForensicLogger.lifecycle(
                    "ECONOMIC_EVENT_ARITH_DIVERGENCE_6464",
                    "positionId=${positionId.take(16)} expected=${"%.6f".format(expected)} realized=${"%.6f".format(realized)}",
                )
                PipelineHealthCollector.labelInc("ECONOMIC_EVENT_ARITH_DIVERGENCE_6464")
            } catch (_: Throwable) {}
        }
    }

    internal fun encode6486(e: Event): String = JSONObject().apply {
        put("type", if (e is Buy) "BUY" else "SELL")
        put("atMs", e.atMs); put("mode", e.mode); put("positionId", e.positionId)
        put("mint", e.mint); put("symbol", e.symbol); put("idempotencyKey", e.idempotencyKey)
        when (e) {
            is Buy -> {
                put("executedCostSol", e.executedCostSol); put("entryFeesSol", e.entryFeesSol)
                put("filledQty", e.filledQty.toString()); put("fillPrice", e.fillPrice)
                put("tokenDecimals", e.tokenDecimals); put("quantityScale", e.quantityScale)
                // V5.0.6879 — the lane must survive the process, not just the session.
                put("lane", e.lane)
                put("assetClassTag", e.assetClassTag)
            }
            is Sell -> {
                put("partial", e.partial); put("soldQty", e.soldQty.toString())
                put("allocatedCostBasisSol", e.allocatedCostBasisSol); put("grossProceedsSol", e.grossProceedsSol)
                put("performanceFeeSol8391", e.performanceFeeSol8391); put("exitFeesSol", e.exitFeesSol); put("netProceedsSol", e.netProceedsSol)
                put("realizedPnlSol", e.realizedPnlSol); put("realizedReturnPct", e.realizedReturnPct)
                put("remainingQty", e.remainingQty.toString()); put("remainingCostBasisSol", e.remainingCostBasisSol)
                put("exitPriceUsd", e.exitPriceUsd); put("solUsdAtExit", e.solUsdAtExit)
                put("confirmedSignature8422", e.confirmedSignature8422); put("exitReason8422", e.exitReason8422)
                if (e.basisDerived8418) put("basisDerived8418", true)   // V5.0.8418 — absent on older rows = false
            }
        }
    }.toString()

    internal fun decode6486(raw: String): Event? = try {
        val j = JSONObject(raw)
        val baseAt = j.getLong("atMs"); val mode = j.getString("mode")
        val pid = j.getString("positionId"); val mint = j.getString("mint")
        val symbol = j.optString("symbol"); val key = j.getString("idempotencyKey")
        if (j.getString("type") == "BUY") Buy(
            baseAt, mode, pid, mint, symbol, key,
            j.getDouble("executedCostSol"), j.optDouble("entryFeesSol", 0.0),
            java.math.BigInteger(j.getString("filledQty")), j.getDouble("fillPrice"),
            j.optInt("tokenDecimals", 9), j.optInt("quantityScale", j.optInt("tokenDecimals", 9)),
            // V5.0.6879 — absent on rows written before this version; blank then
            // falls back to the ledger exactly as before, so old events still load.
            j.optString("lane", ""),
            j.optString("assetClassTag", ""),
        ) else Sell(
            baseAt, mode, pid, mint, symbol, key, j.getBoolean("partial"),
            java.math.BigInteger(j.getString("soldQty")), j.getDouble("allocatedCostBasisSol"),
            j.getDouble("grossProceedsSol"), j.getDouble("exitFeesSol"), j.getDouble("netProceedsSol"),
            j.getDouble("realizedPnlSol"), j.getDouble("realizedReturnPct"),
            java.math.BigInteger(j.getString("remainingQty")), j.getDouble("remainingCostBasisSol"),
            j.optDouble("exitPriceUsd", 0.0), j.optDouble("solUsdAtExit", 0.0), j.optDouble("performanceFeeSol8391", 0.0),
            j.optBoolean("basisDerived8418", false),
            j.optString("confirmedSignature8422", ""), j.optString("exitReason8422", ""),
        )
    } catch (_: Throwable) { null }

    @Synchronized
    private fun appendBounded(e: Event, persist: Boolean = true, restoredOrdinal9324: Long? = null): Boolean {
        check(loadFailure9324 == null) { loadFailure9324.orEmpty() }
        val durableKey = "${e.mode}:${e.idempotencyKey}"
        if (!eventKeys.add(durableKey)) {
            try { PipelineHealthCollector.labelInc("ECONOMIC_EVENT_DUPLICATE_REJECTED_6486") } catch (_: Throwable) {}
            if (restoredOrdinal9324 != null) highOrdinal9324 = restoredOrdinal9324
            return false
        }
        val ordinal = restoredOrdinal9324 ?: (highOrdinal9324 + 1L)
        require(ordinal > highOrdinal9324) { "NONMONOTONIC_STORAGE_ORDINAL" }
        highOrdinal9324 = ordinal
        ordinalByKey9324[durableKey] = ordinal
        events.addFirst(e)
        if (!persist && e is Buy && e.mode == "live" && e.idempotencyKey.startsWith("buy_live_tx_")) {
            restoredLiveBuys9644[e.idempotencyKey] = e
        }
        eventCount.incrementAndGet()
        eventVersion.incrementAndGet()
        if (persist) {
            val line = EconomicCheckpointCodec9324.encodeRow(StoredEconomicEvent9324(ordinal, e))
            val file = eventLogFile6558
            val generation = storageGeneration9324.get()
            if (file != null) ioExecutor6558.execute { appendEventLine6558(line, file, generation) }
        }
        var evictedN = 0
        while (eventCount.get() > CAP) {
            val evicted = events.pollLast() ?: break
            eventCount.decrementAndGet()
            val evictedKey = "${evicted.mode}:${evicted.idempotencyKey}"
            throughOrdinal9324 = requireNotNull(ordinalByKey9324.remove(evictedKey))
            foldEvictedIntoReplayCarry6489(evicted)
            eventKeys.remove(evictedKey)
            if (evicted is Buy && evicted.mode == "live") restoredLiveBuys9644.remove(evicted.idempotencyKey)
            evictedN++
        }
        // The prefix remains only in RAM until ONE atomic checkpoint writes carry and its tail together.
        if (evictedN > 0) pendingEvictions6558.addAndGet(evictedN)
        if (persist && (pendingEvictions6558.get() >= COMPACT_EVERY_6558 || checkpointRetry9324.get())) {
            pendingEvictions6558.set(0)
            queueCheckpoint9324()
        }
        return true
    }

    private data class CheckpointWrite9324(val header: EconomicCheckpoint9324, val rows: List<StoredEconomicEvent9324>)

    private fun captureCheckpoint9324(): CheckpointWrite9324 = CheckpointWrite9324(
        EconomicCheckpoint9324(throughOrdinal9324, highOrdinal9324, replayCarry6489, exactLots9324,
            legacyUnattributed9324, provenanceComplete9324, provenanceReason9324),
        events.toList().asReversed().map { e -> StoredEconomicEvent9324(requireNotNull(ordinalByKey9324["${e.mode}:${e.idempotencyKey}"]), e) },
    )

    @Synchronized
    private fun queueCheckpoint9324() {
        if (loadFailure9324 != null) return
        val file = eventLogFile6558 ?: return
        val generation = storageGeneration9324.get()
        val frame = captureCheckpoint9324()
        ioExecutor6558.execute { compactEventLog6558(frame, file, generation) }
    }

    private fun appendEventLine6558(line: String, file: java.io.File, generation: Long) = synchronized(storageIoLock9324) {
        if (storageGeneration9324.get() != generation) return@synchronized
        try {
            java.io.FileOutputStream(file, true).use { it.write((line + "\n").toByteArray(Charsets.UTF_8)) }
        } catch (_: Throwable) {
            checkpointRetry9324.set(true)
            try { PipelineHealthCollector.labelInc("ECONOMIC_EVENT_LOG_WRITE_FAILED_9324") } catch (_: Throwable) {}
        }
    }

    private fun compactEventLog6558(frame: CheckpointWrite9324, file: java.io.File, generation: Long): Boolean = synchronized(storageIoLock9324) {
        if (storageGeneration9324.get() != generation) return@synchronized false
        val tmp = java.io.File(file.parentFile, file.name + ".tmp")
        try {
            java.io.FileOutputStream(tmp, false).use { out ->
                out.write((EconomicCheckpointCodec9324.encodeHeader(frame.header) + "\n").toByteArray(Charsets.UTF_8))
                frame.rows.forEach { out.write((EconomicCheckpointCodec9324.encodeRow(it) + "\n").toByteArray(Charsets.UTF_8)) }
                out.fd.sync()
            }
            if (storageGeneration9324.get() != generation) { tmp.delete(); false }
            else {
                check(tmp.renameTo(file)) { "CHECKPOINT_RENAME_FAILED" }
                checkpointRetry9324.set(false)
                try { PipelineHealthCollector.labelInc("ECONOMIC_EVENT_LOG_COMPACTED_6558") } catch (_: Throwable) {}
                true
            }
        } catch (_: Throwable) {
            tmp.delete()
            checkpointRetry9324.set(true)
            try { PipelineHealthCollector.labelInc("ECONOMIC_CHECKPOINT_WRITE_FAILED_9324") } catch (_: Throwable) {}
            false
        }
    }

    private fun immutableCarry9324(carry: ReplayCarry6489): ReplayCarry6489 = carry.copy(
        perMintQty = EconomicCheckpointCodec9324.immutable(carry.perMintQty),
        perMintCostSol = EconomicCheckpointCodec9324.immutable(carry.perMintCostSol),
        perMintTokenDecimals = EconomicCheckpointCodec9324.immutable(carry.perMintTokenDecimals),
        perMintQuantityScale = EconomicCheckpointCodec9324.immutable(carry.perMintQuantityScale),
    )

    @Synchronized
    fun establishReplayCarry6489(
        cashDeltaSol: Double,
        openCostSol: Double,
        realizedPnlSol: Double,
        feesSol: Double,
        perMintQty: Map<String, java.math.BigInteger>,
        perMintCostSol: Map<String, Double>,
    ): Boolean {
        if (replayCarry6489.established) return false
        replayCarry6489 = ReplayCarry6489(true, cashDeltaSol, openCostSol, realizedPnlSol, feesSol,
            perMintQty.filterValues { it != java.math.BigInteger.ZERO },
            perMintCostSol.filterValues { kotlin.math.abs(it) > 1e-12 })
        replayCarry6489 = immutableCarry9324(replayCarry6489)
        legacyUnattributed9324 = replayCarry6489
        if (EconomicCheckpointCodec9324.hasUnattributedLots(legacyUnattributed9324)) {
            provenanceComplete9324 = false
            provenanceReason9324 = "CURRENT_BASELINE_POSITION_IDENTITY_UNAVAILABLE"
        }
        persistReplayCarry6489()
        eventVersion.incrementAndGet()
        try {
            ForensicLogger.lifecycle("REPLAY_CARRY_MIGRATED_FROM_LEDGER_6489",
                "cashOffset=${"%.9f".format(cashDeltaSol)} openOffset=${"%.9f".format(openCostSol)} realizedOffset=${"%.9f".format(realizedPnlSol)}")
            PipelineHealthCollector.labelInc("REPLAY_CARRY_MIGRATED_FROM_LEDGER_6489")
        } catch (_: Throwable) {}
        return true
    }

    fun replayCarry6489(): ReplayCarry6489 = replayCarry6489

    /**
     * V5.0.6502 §3 — Terminal (non-partial) Sell events for ledger rebuild.
     * Returns an immutable snapshot so callers can iterate without
     * holding the deque lock. Filters to `!partial` — partial rows are
     * not decisive realized events.
     */
    data class TerminalSellSnapshot6502(val mint: String, val realizedPnlSol: Double)
    /**
     * V5.0.7807 — PAPER LEDGER REALIZED REPLAY (root of
     * FILL_LOT_REALIZED_DIVERGES_FROM_LEDGER_6504). PaperAccountLedger6430
     * books realized GROSS (Sell.realizedPnlSol is gross since 6487) for EVERY
     * leg, partials included, PAPER only. canonicalRealizedEvents() returned
     * terminal legs only and LIVE rows too — so the 6502 rebuild dropped every
     * partial leg's realized and mixed live capital into the paper ledger, and
     * the 6504 fill-lot FIFO rebuild (paper, all legs) disagreed on every boot.
     * Field Manual L267: each partial must update the realized result.
     * (Terminal-only filtering remains correct for LEARNING samples, not for
     * the capital ledger.)
     */
    fun paperLedgerRealizedEvents7807(): List<TerminalSellSnapshot6502> {
        val rows = events.mapNotNull { ev ->
            (ev as? Sell)?.takeIf { it.mode.equals("paper", true) }?.let {
                TerminalSellSnapshot6502(mint = it.mint, realizedPnlSol = it.realizedPnlSol)
            }
        }
        // Evicted paper legs were folded (gross) into the replay carry; the
        // immutable fill-lot ledger still holds them, so include the carry.
        val carry = replayCarry6489
        return if (carry.established && kotlin.math.abs(carry.realizedPnlSol) > 1e-12)
            rows + TerminalSellSnapshot6502(mint = "", realizedPnlSol = carry.realizedPnlSol)
        else rows
    }

    /** V5.0.6498 — repair a stale historical prefix from current canonical
     * ledger + active inventory truth. Refuses if the event stream changed
     * during comparison, so an in-flight trade can never be folded into carry. */
    @Synchronized
    fun reconcileReplayCarry6498(
        expectedEventVersion: Long,
        cashDelta: Double,
        openCostDelta: Double,
        realizedDelta: Double,
        feesDelta: Double,
        perMintQtyCorrection: Map<String, java.math.BigInteger>,
        perMintCostCorrection: Map<String, Double>,
    ): Boolean {
        if (!replayCarry6489.established || eventVersion.get() != expectedEventVersion) return false
        val old = replayCarry6489
        val qty = old.perMintQty.toMutableMap()
        perMintQtyCorrection.forEach { (mint, delta) -> qty[mint] = (qty[mint] ?: java.math.BigInteger.ZERO) + delta }
        val cost = old.perMintCostSol.toMutableMap()
        perMintCostCorrection.forEach { (mint, delta) -> cost[mint] = (cost[mint] ?: 0.0) + delta }
        replayCarry6489 = ReplayCarry6489(
            established = true,
            cashDeltaSol = old.cashDeltaSol - cashDelta,
            openCostSol = old.openCostSol - openCostDelta,
            realizedPnlSol = old.realizedPnlSol - realizedDelta,
            feesSol = old.feesSol - feesDelta,
            perMintQty = qty.filterValues { it != java.math.BigInteger.ZERO },
            perMintCostSol = cost.filterValues { kotlin.math.abs(it) > 1e-12 },
            perMintTokenDecimals = old.perMintTokenDecimals,
            perMintQuantityScale = old.perMintQuantityScale,
        )
        replayCarry6489 = immutableCarry9324(replayCarry6489)
        val legacy = legacyUnattributed9324
        val legacyQty = legacy.perMintQty.toMutableMap()
        perMintQtyCorrection.forEach { (mint, delta) -> legacyQty[mint] = (legacyQty[mint] ?: java.math.BigInteger.ZERO) + delta }
        val legacyCost = legacy.perMintCostSol.toMutableMap()
        perMintCostCorrection.forEach { (mint, delta) -> legacyCost[mint] = (legacyCost[mint] ?: 0.0) + delta }
        legacyUnattributed9324 = immutableCarry9324(legacy.copy(established = true,
            cashDeltaSol = legacy.cashDeltaSol - cashDelta, openCostSol = legacy.openCostSol - openCostDelta,
            realizedPnlSol = legacy.realizedPnlSol - realizedDelta, feesSol = legacy.feesSol - feesDelta,
            perMintQty = legacyQty.filterValues { it != java.math.BigInteger.ZERO },
            perMintCostSol = legacyCost.filterValues { kotlin.math.abs(it) > 1e-12 }))
        if (perMintQtyCorrection.values.any { it.signum() != 0 } || perMintCostCorrection.values.any { it != 0.0 }) {
            provenanceComplete9324 = false
            provenanceReason9324 = "CURRENT_ADJUSTMENT_POSITION_IDENTITY_UNAVAILABLE"
        }
        persistReplayCarry6489(); eventVersion.incrementAndGet()
        try {
            ForensicLogger.lifecycle("REPLAY_CARRY_RECONCILED_6498", "cashCorrection=${"%.9f".format(cashDelta)} openCorrection=${"%.9f".format(openCostDelta)} realizedCorrection=${"%.9f".format(realizedDelta)} qtyMints=${perMintQtyCorrection.size} costMints=${perMintCostCorrection.size}")
            PipelineHealthCollector.labelInc("REPLAY_CARRY_RECONCILED_6498")
        } catch (_: Throwable) {}
        return true
    }

    @Synchronized
    private fun foldEvictedIntoReplayCarry6489(e: Event) {
        if (e.mode != "paper") return
        replayCarry6489 = foldAmounts9324(replayCarry6489, e)
        val existing = exactLots9324[e.positionId]
        val lot = when {
            existing != null -> CarryLot9324.fromEvents(existing.prefixEvents + e)
            e is Buy -> CarryLot9324.fromEvents(listOf(e))
            else -> null
        }
        if (lot == null) {
            legacyUnattributed9324 = foldAmounts9324(legacyUnattributed9324, e)
            provenanceComplete9324 = false
            provenanceReason9324 = "PREFIX_POSITION_IDENTITY_UNAVAILABLE"
        } else {
            val updated = LinkedHashMap(exactLots9324)
            if (lot.remainingQtyRaw.signum() > 0) updated[e.positionId] = lot else updated.remove(e.positionId)
            exactLots9324 = EconomicCheckpointCodec9324.immutable(updated)
        }
    }

    private fun foldAmounts9324(old: ReplayCarry6489, e: Event): ReplayCarry6489 {
        val qty = old.perMintQty.toMutableMap()
        val cost = old.perMintCostSol.toMutableMap()
        val decimals = old.perMintTokenDecimals.toMutableMap()
        val scales = old.perMintQuantityScale.toMutableMap()
        var cash = old.cashDeltaSol
        var open = old.openCostSol
        var realized = old.realizedPnlSol
        var fees = old.feesSol
        when (e) {
            is Buy -> {
                cash -= e.executedCostSol + e.entryFeesSol.coerceAtLeast(0.0)
                open += e.executedCostSol
                fees += e.entryFeesSol.coerceAtLeast(0.0)
                qty[e.mint] = (qty[e.mint] ?: java.math.BigInteger.ZERO) + e.filledQty
                cost[e.mint] = (cost[e.mint] ?: 0.0) + e.executedCostSol
                decimals[e.mint] = e.tokenDecimals
                scales[e.mint] = e.quantityScale
            }
            is Sell -> {
                cash += e.netProceedsSol
                open -= e.allocatedCostBasisSol
                realized += e.grossProceedsSol - e.allocatedCostBasisSol
                fees += e.exitFeesSol
                qty[e.mint] = (qty[e.mint] ?: java.math.BigInteger.ZERO) - e.soldQty
                cost[e.mint] = (cost[e.mint] ?: 0.0) - e.allocatedCostBasisSol
            }
        }
        return immutableCarry9324(ReplayCarry6489(true, cash, open, realized, fees,
            qty.filterValues { it != java.math.BigInteger.ZERO }, cost.filterValues { kotlin.math.abs(it) > 1e-12 },
            decimals, scales))
    }

    private fun persistReplayCarry6489() {
        // Current-run scalar adjustments and their unchanged tail are one durable frame too.
        queueCheckpoint9324()
    }

    private fun decodeReplayCarry6489(raw: String?): ReplayCarry6489? = try {
        if (raw.isNullOrBlank()) null else JSONObject(raw).let { j ->
            val qj = j.optJSONObject("qty") ?: JSONObject(); val cj = j.optJSONObject("cost") ?: JSONObject()
            val dj = j.optJSONObject("decimals") ?: JSONObject(); val sj = j.optJSONObject("quantityScale") ?: JSONObject()
            val q = mutableMapOf<String, java.math.BigInteger>(); val qi = qj.keys()
            while (qi.hasNext()) { val k = qi.next(); q[k] = java.math.BigInteger(qj.getString(k)) }
            val c = mutableMapOf<String, Double>(); val ci = cj.keys()
            while (ci.hasNext()) { val k = ci.next(); c[k] = cj.getDouble(k) }
            val d = mutableMapOf<String, Int>(); val di = dj.keys()
            while (di.hasNext()) { val k = di.next(); d[k] = dj.getInt(k) }
            val sc = mutableMapOf<String, Int>(); val si = sj.keys()
            while (si.hasNext()) { val k = si.next(); sc[k] = sj.getInt(k) }
            ReplayCarry6489(j.optBoolean("established"), j.optDouble("cash"), j.optDouble("open"),
                j.optDouble("realized"), j.optDouble("fees"), q, c, d, sc)
        }
    } catch (_: Throwable) { null }

    private data class SnapshotCache7499(
        val version: Long,
        val rows: List<Event>,
        val fullTerminalByPosition7500: Map<String, List<Sell>>,
    )
    private val snapshotCache7499 =
        java.util.concurrent.atomic.AtomicReference<SnapshotCache7499?>(null)

    // References to retained LIVE events restored from storage only. A high-water ordinal
    // alone could include pre-initialization writes. Never rescan the entire deque per retry.
    private val restoredLiveBuys9644 = HashMap<String, Buy>()

    @Synchronized
    internal fun restoredBuy9644(positionId: String, signature: String): Buy? {
        if (!initialized || loadFailure9324 != null || signature.isBlank()) return null
        val key = "buy_live_tx_$signature"
        return restoredLiveBuys9644[key]?.takeIf { it.positionId == positionId }
    }

    /** Bound temporary storage to this position when validating one new terminal. */
    @Synchronized
    /** The time of the oldest event still held (0 while nothing has been evicted): a lot opened before it may have lost its buy. */
    internal fun oldestHeldMs9728(): Long = if (events.size >= CAP) events.peekFirst()?.atMs ?: Long.MAX_VALUE else 0L

    internal fun creditLegs(positionId: String): List<Event> = events.filter { it.positionId == positionId }

    @Synchronized
    fun snapshot(): List<Event> {
        val version7499 = eventVersion.get()
        snapshotCache7499.get()?.let { c ->
            if (c.version == version7499) {
                try { PipelineHealthCollector.labelInc("ECONOMIC_EVENT_SNAPSHOT_REUSED_7499") } catch (_: Throwable) {}
                return c.rows
            }
        }
        val rows7499 = java.util.Collections.unmodifiableList(events.toList())
        if (eventVersion.get() == version7499) {
            val fullTerminal7500 = rows7499.asSequence()
                .filterIsInstance<Sell>()
                .filter { !it.partial && it.positionId.isNotBlank() }
                .groupBy { it.positionId }
            snapshotCache7499.set(SnapshotCache7499(version7499, rows7499, fullTerminal7500))
        }
        return rows7499
    }
    // New sale normally sits at deque head; no snapshot/copy or whole-history
    // aggregation. Duplicate event keys cannot stand in for different amounts.
    @Synchronized
    internal fun hasExactPaperSell9865(
        eventId: String, positionId: String, mint: String, terminal: Boolean,
        sold: java.math.BigInteger, remaining: java.math.BigInteger,
        basis: Double, gross: Double, fees: Double,
    ): Boolean {
        if (!eventKeys.contains("paper:$eventId")) return false
        val row = events.firstOrNull { it.mode == "paper" && it.idempotencyKey == eventId } as? Sell ?: return false
        return row.positionId == positionId && row.mint == mint && row.partial != terminal &&
            row.soldQty == sold && row.remainingQty == remaining &&
            PaperSaleCommitWitness9865.same(row.allocatedCostBasisSol, basis) &&
            PaperSaleCommitWitness9865.same(row.grossProceedsSol, gross) &&
            PaperSaleCommitWitness9865.same(row.exitFeesSol, fees)
    }

    fun version(): Long = eventVersion.get()

    /** V5.0.7500 — exact full-terminal SELL index, version-aligned with snapshot(). */
    fun fullTerminalSellsByPosition7500(): Map<String, List<Sell>> {
        snapshot()
        val v = eventVersion.get()
        val cached = snapshotCache7499.get()
        if (cached != null && cached.version == v) return cached.fullTerminalByPosition7500
        // A racing append prevented cache publication; build a one-shot view.
        return events.toList().asSequence()
            .filterIsInstance<Sell>()
            .filter { !it.partial && it.positionId.isNotBlank() }
            .groupBy { it.positionId }
    }

    fun fullTerminalPositionIds7500(): Set<String> = fullTerminalSellsByPosition7500().keys

    fun statusLine(): String =
        "events=${eventCount.get()} buys=${recordedBuys.get()} sells=${recordedSells.get()} " +
            "partials=${recordedPartials.get()} arithDivergences=${arithDivergences.get()}"

    @Synchronized
    internal fun resetForTest() {
        synchronized(storageIoLock9324) { storageGeneration9324.incrementAndGet() }
        initialized = false
        prefs = null
        eventLogFile6558 = null
        exactLots9324 = emptyMap(); legacyUnattributed9324 = ReplayCarry6489()
        provenanceComplete9324 = true; provenanceReason9324 = "EXACT_CHECKPOINT"; loadFailure9324 = null
        ordinalByKey9324.clear(); highOrdinal9324 = 0L; throughOrdinal9324 = 0L
        restoredLiveBuys9644.clear()
        pendingEvictions6558.set(0); checkpointRetry9324.set(false)
        events.clear()
        eventKeys.clear()
        eventCount.set(0)
        recordedBuys.set(0L); recordedSells.set(0L); recordedPartials.set(0L)
        arithDivergences.set(0L); eventVersion.set(0L); replayCarry6489 = ReplayCarry6489(); snapshotCache7499.set(null)
    }
}
