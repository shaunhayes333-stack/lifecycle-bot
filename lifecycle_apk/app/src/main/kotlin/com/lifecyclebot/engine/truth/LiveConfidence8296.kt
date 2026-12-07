package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8296 §CONFIDENCE_FOLLOWS_THE_LAST_REAL_CLOSES — the recent LIVE record of a lane as a sizing input.
 *
 * Owner: "it's gone from a money printer — doubling the wallet, growing confidence, building bigger trades — to just
 * losing money." LiveRiskPolicy7807's confidence inputs had no recency:
 *  - the expectancy multiplier (growth up to 1.5x) read the lane's last 2,500 clean live closes: a profitable era kept
 *    it at full growth while the newest closes all lost, and an old bleed kept a recovered lane shrunk for thousands of
 *    trades;
 *  - the proven-edge quarter-Kelly share (compounding size) was capped by the lane's whole realised record, so a run
 *    of fresh live losses never revoked it, and a setup whose own live closes lose still compounded on its labels.
 *
 * This object keeps the last [WINDOW_8296] verified live whole-position closes per lane (on-chain finality only:
 * LIVE_FINALIZED / LIVE_RECONCILED, net of every fee — CanonicalTradeFinalizedBus6450), persisted so a restart does
 * not forget them (never reset). Pure rules:
 *  - [recencyAdjusted8296]: a recent net loss or a 3-loss streak caps the expectancy multiplier at 1.0 and shrinks it
 *    by the recent mean (floor [RECENT_FLOOR_8296]); a full window that is statistically positive (mean - SE > 0, net
 *    SOL > 0) may grow it up to [RECENT_GROWTH_MAX_8296] even when older history is negative. Otherwise unchanged.
 *  - [kellyGate8296]: no compounding share while the lane's recent record is losing, or while the selected setup's own
 *    realised live closes average a loss. The gate only removes a size-up; it never adds one.
 * Paper closes never enter (mode filter), so paper results cannot size live orders.
 */
object LiveConfidence8296 {
    const val WINDOW_8296 = 12
    private const val MIN_RECENT_N_8296 = 3
    private const val LOSS_STREAK_8296 = 3
    const val RECENT_FLOOR_8296 = 0.50
    const val RECENT_GROWTH_MAX_8296 = 1.25
    private const val SETUP_MIN_N_8296 = 2.0
    private const val REALISED_ONLY_MIN_N_8296 = 3.0
    private const val CAP_PCT_8296 = 1_000.0
    private const val PERSIST_KEY_8296 = "LIVE_CONFIDENCE_8296"
    private const val MAX_IDS_8296 = 400
    /** Live compound pool (AutoCompoundEngine's live authority): share of a net live win reinvested, threshold, cap. */
    private const val LIVE_COMPOUND_SHARE_8296 = 0.45
    private const val LIVE_COMPOUND_THRESHOLD_SOL_8296 = 0.15
    const val LIVE_COMPOUND_MAX_MULT_8296 = 3.0

    data class Recent8296(val n: Int, val meanPct: Double, val sePct: Double, val netSol: Double, val lossStreak: Int)

    private val lanes8296 = HashMap<String, ArrayDeque<DoubleArray>>()   // lane -> [atMs, netPct, netSol], oldest first
    private val seen8296 = LinkedHashSet<String>()
    @Volatile private var loaded8296 = false
    @Volatile private var livePool8296 = 0.0
    private data class DeferredClose9325(val positionId: String, val lane: String,
        val netPct: Double, val netSol: Double, val atMs: Long, var receiptDuplicate: Boolean = false)
    // Actual terminal closes only. Keep their observed delivery order and exact IDs until
    // the prior book is readable; aggregating their pool deltas loses losses at the zero floor.
    private val deferred9325 = LinkedHashMap<String, DeferredClose9325>()
    // The 400 IDs above are only a hot cache. Every applied effect and its durable
    // per-position receipt are committed in the SAME existing learning transaction.
    private val pendingReceipts9325 = LinkedHashSet<String>()
    private val legacyUnknown9325 = LinkedHashMap<String, DeferredClose9325>()
    private var legacyBoundary9325 = 0L
    private var lastDeliveryAttempt9325 = Long.MIN_VALUE
    private const val RECEIPT_PREFIX_9325 = "LIVE_CONFIDENCE_RECEIPT_9325:"
    private var dirty9325 = false
    private var lastRestoreAttempt9325 = Long.MIN_VALUE
    private var lastWriteAttempt9325 = Long.MIN_VALUE
    private var restoreFailures9325 = 0L
    private const val RETRY_GAP_MS_9325 = 60_000L
    private val accepted8296 = AtomicLong(0)
    private val rejected8296 = AtomicLong(0)
    private val kellyRevoked8296 = AtomicLong(0)

    // ── pure ──

    /** Pure: the recent record of closes given newest first as [netPct, netSol]; at most [window] are read. */
    fun recentOf8296(newestFirst: List<DoubleArray>, window: Int = WINDOW_8296): Recent8296 {
        val rows = newestFirst.filter { it.size >= 2 && it[0].isFinite() && it[1].isFinite() }.take(window.coerceAtLeast(1))
        if (rows.isEmpty()) return Recent8296(0, 0.0, Double.POSITIVE_INFINITY, 0.0, 0)
        val pcts = rows.map { it[0].coerceIn(-100.0, CAP_PCT_8296) }
        val n = pcts.size
        val mean = pcts.average()
        val se = if (n > 1) kotlin.math.sqrt(pcts.sumOf { (it - mean) * (it - mean) } / (n - 1) / n) else Double.POSITIVE_INFINITY
        var streak = 0
        for (r in rows) { if (r[1] < 0.0) streak++ else break }
        return Recent8296(n, mean, se, rows.sumOf { it[1] }, streak)
    }

    /** Pure: is the recent record losing (net SOL below zero, or a [LOSS_STREAK_8296]-close losing streak)? */
    fun losing8296(r: Recent8296?): Boolean =
        r != null && r.n >= MIN_RECENT_N_8296 && (r.netSol < 0.0 || r.lossStreak >= LOSS_STREAK_8296)

    /** Pure: a full window, statistically positive (mean - SE > 0) and net positive in SOL, with no loss streak. */
    fun provenRecent8296(r: Recent8296?): Boolean =
        r != null && r.n >= WINDOW_8296 && r.netSol > 0.0 && r.sePct.isFinite() && r.meanPct - r.sePct > 0.0 &&
            r.lossStreak < 2

    /** Pure: the lane expectancy multiplier [lifetimeMult] after the recent live record [r]. */
    fun recencyAdjusted8296(lifetimeMult: Double, r: Recent8296?): Double {
        if (!lifetimeMult.isFinite()) return lifetimeMult
        if (losing8296(r)) {
            val rr = r!!
            var m = (1.0 + (if (rr.meanPct.isFinite()) rr.meanPct else 0.0) / 50.0).coerceIn(RECENT_FLOOR_8296, 1.0)
            if (rr.lossStreak >= LOSS_STREAK_8296) m = minOf(m, 0.80)
            return minOf(lifetimeMult, m)
        }
        if (provenRecent8296(r)) {
            val g = (1.0 + r!!.meanPct / 50.0).coerceIn(1.0, RECENT_GROWTH_MAX_8296)
            return maxOf(lifetimeMult, g)
        }
        return lifetimeMult
    }

    /**
     * Pure: the compounding share [frac] after the lane's recent record [laneRecent] and the selected setup's realised
     * live record ([setupN] closes, [setupMeanPct] mean). Zero while either is losing; never raised.
     */
    fun kellyGate8296(frac: Double, laneRecent: Recent8296?, setupN: Double, setupMeanPct: Double): Double {
        if (!frac.isFinite() || frac <= 0.0) return 0.0
        if (losing8296(laneRecent)) return 0.0
        if (setupN.isFinite() && setupN >= SETUP_MIN_N_8296 && setupMeanPct.isFinite() && setupMeanPct < 0.0) return 0.0
        return frac
    }

    /**
     * Pure (AutoCompoundEngine live authority): the live compound pool after one verified close of [netSol]. A net win adds
     * [LIVE_COMPOUND_SHARE_8296] of itself; a net loss drains the pool by its FULL amount (confidence falls faster than it
     * grows), never below zero.
     */
    fun nextPool8296(pool: Double, netSol: Double): Double {
        val p = if (pool.isFinite()) pool.coerceAtLeast(0.0) else 0.0
        if (!netSol.isFinite()) return p
        return if (netSol > 0.0) p + netSol * LIVE_COMPOUND_SHARE_8296 else (p + netSol).coerceAtLeast(0.0)
    }

    /** Pure: the size multiplier a live compound pool earns (AutoCompoundEngine's curve: +0.45x per threshold, max 3x). */
    fun compoundMultiplier8296(pool: Double): Double =
        if (!pool.isFinite() || pool <= 0.0) 1.0
        else minOf(LIVE_COMPOUND_MAX_MULT_8296, 1.0 + pool / LIVE_COMPOUND_THRESHOLD_SOL_8296 * 0.45)

    /** The live compound multiplier, fed only by verified live closes (never paper). */
    fun liveCompoundMultiplier8296(): Double = synchronized(this) {
        if (!ensureLoaded8296()) return@synchronized 1.0
        compoundMultiplier8296(livePool8296)
    }

    /**
     * Pure: the compounding share a setup earns from realised live closes alone — half the lane's mature realised-proof
     * stake [laneRealisedProofFrac] when the selected setup has [REALISED_ONLY_MIN_N_8296]+ of its own live closes averaging
     * a gain; 0 otherwise. Used only where no label-proven share exists.
     */
    fun realisedOnlyFrac8296(laneRealisedProofFrac: Double, setupN: Double, setupMeanPct: Double): Double {
        if (!laneRealisedProofFrac.isFinite() || laneRealisedProofFrac <= 0.0) return 0.0
        if (!setupN.isFinite() || setupN < REALISED_ONLY_MIN_N_8296 || !setupMeanPct.isFinite() || setupMeanPct <= 0.0) return 0.0
        return laneRealisedProofFrac * 0.5
    }

    // ── capture (verified live closes only) ──

    /** CanonicalTradeFinalizedBus6450 subscriber (LiveRiskPolicy7807.ensureSubscribed). */
    fun onLiveClose8296(e: CanonicalTradeFinalizedBus6450.Event) {
        val pct = if (e.netReturnPct.isFinite()) e.netReturnPct else e.returnFraction * 100.0
        note8296(e.mode, e.economicFinality, e.positionId, e.entryLane, pct, e.netRealizedPnlSol, e.settledAtMs)
    }

    /** Retains one verified terminal close, applying it only after the prior durable book is readable. */
    @Synchronized
    fun note8296(mode: String, finality: String, positionId: String, laneRaw: String, netPct: Double, netSol: Double, atMs: Long): Boolean {
        if (!ExactStrategyPerformance7429.terminalEconomicsEligible8081(mode, finality) || !mode.equals("LIVE", true) ||
            positionId.isBlank() || !netPct.isFinite() || !netSol.isFinite() || atMs <= 0L) {
            rejected8296.incrementAndGet(); return false
        }
        val lane = LiveRiskPolicy7807.canonicalLane(laneRaw)
        ensureLoaded8296()
        if (positionId in seen8296 || positionId in pendingReceipts9325 ||
            positionId in legacyUnknown9325 || positionId in deferred9325) return false
        val close = DeferredClose9325(positionId, lane, netPct, netSol, atMs)
        deferred9325[positionId] = close
        if (loaded8296) drainDeferred9325(force = true)
        return !close.receiptDuplicate
    }

    /**
     * Receipt reads can fail independently of the book read. Keep the exact close
     * and delivery order on that failure; no later win may jump ahead of a loss.
     * An unknown pre-migration close is retained for reconciliation, not called a
     * duplicate and not credited against a legacy pool with incomplete receipts.
     */
    private fun drainDeferred9325(force: Boolean = false) {
        if (!loaded8296 || deferred9325.isEmpty()) return
        val now = persistence9325.nowMs()
        if (!force && lastDeliveryAttempt9325 != Long.MIN_VALUE &&
            now - lastDeliveryAttempt9325 in 0L until RETRY_GAP_MS_9325) return
        lastDeliveryAttempt9325 = now
        val it = deferred9325.entries.iterator()
        while (it.hasNext()) {
            val close = it.next().value
            val id = close.positionId
            if (id in seen8296 || id in pendingReceipts9325 || id in legacyUnknown9325) { it.remove(); continue }
            val committed = try { persistence9325.receipt(id) } catch (_: Throwable) { null }
            if (committed == null) break
            if (committed) {
                close.receiptDuplicate = true
                rememberId9325(id)
                it.remove()
                continue
            }
            if (legacyBoundary9325 > 0L && close.atMs <= legacyBoundary9325) {
                legacyUnknown9325[id] = close
                dirty9325 = true
            } else applyClose9325(id, close.lane, close.netPct, close.netSol, close.atMs)
            it.remove()
        }
        persist8296(force = true)
    }

    private fun rememberId9325(positionId: String) {
        seen8296.add(positionId)
        while (seen8296.size > MAX_IDS_8296) seen8296.remove(seen8296.first())
    }

    /** Caller holds the owner lock. No disk read or write can interleave the restore and these effects. */
    private fun applyClose9325(positionId: String, lane: String, netPct: Double, netSol: Double, atMs: Long): Boolean {
        if (positionId in seen8296 || !pendingReceipts9325.add(positionId)) return false
        rememberId9325(positionId)
        val q = lanes8296.getOrPut(lane) { ArrayDeque() }
        q.addLast(doubleArrayOf(atMs.toDouble(), netPct.coerceIn(-100.0, CAP_PCT_8296), netSol))
        while (q.size > WINDOW_8296) q.removeFirst()
        livePool8296 = nextPool8296(livePool8296, netSol)
        accepted8296.incrementAndGet()
        dirty9325 = true
        return true
    }

    /** The lane's recent verified live record; the canonical bus fills in while the persisted ring is still short. */
    fun recentFor8296(laneRaw: String): Recent8296 {
        val lane = LiveRiskPolicy7807.canonicalLane(laneRaw)
        val ring = synchronized(this) {
            ensureLoaded8296()
            lanes8296[lane]?.toList()?.reversed().orEmpty().map { doubleArrayOf(it[1], it[2]) }
        }
        if (ring.size >= MIN_RECENT_N_8296) return recentOf8296(ring)
        val bus = try {
            CanonicalFinalizedTradeBus6464.terminalEnvelopes7863("live").filter {
                it.learningEligible && LiveRiskPolicy7807.canonicalLane(it.lane) == lane &&
                    ExactStrategyPerformance7429.terminalEconomicsEligible8081(it.mode, it.proofState)
            }.take(WINDOW_8296).map { doubleArrayOf(it.realizedReturnPct, it.realizedPnlSol) }
        } catch (_: Throwable) { emptyList() }
        return recentOf8296(if (bus.size > ring.size) bus else ring)
    }

    fun noteKellyRevoked8296(before: Double, after: Double) {
        if (before > 0.0 && after <= 0.0) {
            kellyRevoked8296.incrementAndGet()
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_CONFIDENCE_KELLY_REVOKED_8296") } catch (_: Throwable) {}
        }
    }

    fun statusLine8296(): String = synchronized(this) {
        ensureLoaded8296()
        val body = lanes8296.keys.sorted().joinToString(" ") { l ->
                val r = recentOf8296(lanes8296[l]?.toList()?.reversed().orEmpty().map { doubleArrayOf(it[1], it[2]) })
                "$l[n${r.n} mean${"%+.1f".format(r.meanPct)}% net${"%+.4f".format(r.netSol)} streakL${r.lossStreak}" +
                    "${if (losing8296(r)) " LOSING" else if (provenRecent8296(r)) " PROVEN" else ""}]"
            }.ifBlank { "no verified live closes yet" }
        "liveConfidence8296[accepted=${accepted8296.get()} rejected=${rejected8296.get()} " +
            "kellyRevoked=${kellyRevoked8296.get()} compoundPool=${"%.4f".format(livePool8296)} " +
            "compoundMult=${"%.2f".format(compoundMultiplier8296(livePool8296))}x " +
            "restore=${if (loaded8296) "READY" else if (restoreFailures9325 > 0) "RETRY" else "WAITING"} " +
            "deferred=${deferred9325.size} dirty=$dirty9325 restoreFailures=$restoreFailures9325 " +
            "receiptsPending=${pendingReceipts9325.size} legacyReceiptUnknown=${legacyUnknown9325.size} " +
            "legacyBoundaryMs=$legacyBoundary9325 $body]"
    }

    // ── persistence (never reset) ──

    internal interface Persistence9325 {
        fun ready(): Boolean
        fun read(): String?
        fun readFailed(): Boolean
        fun receipt(positionId: String): Boolean?
        fun write(raw: String, receipts: Set<String>): Boolean
        fun nowMs(): Long = System.currentTimeMillis()
    }

    private object LivePersistence9325 : Persistence9325 {
        override fun ready() = com.lifecyclebot.engine.LearningPersistence.ready()
        override fun read() = com.lifecyclebot.engine.LearningPersistence.load(PERSIST_KEY_8296)
        override fun readFailed() = com.lifecyclebot.engine.LearningPersistence.readFailed8086(PERSIST_KEY_8296)
        override fun receipt(positionId: String): Boolean? {
            if (!com.lifecyclebot.engine.LearningPersistence.ready()) return null
            val key = RECEIPT_PREFIX_9325 + positionId
            val raw = com.lifecyclebot.engine.LearningPersistence.load(key)
            if (com.lifecyclebot.engine.LearningPersistence.readFailed8086(key)) return null
            return when (raw) { null -> false; "APPLIED" -> true; else -> null }
        }
        override fun write(raw: String, receipts: Set<String>): Boolean {
            val blobs = HashMap<String, String>(receipts.size + 1)
            blobs[PERSIST_KEY_8296] = raw
            receipts.forEach { blobs[RECEIPT_PREFIX_9325 + it] = "APPLIED" }
            return com.lifecyclebot.engine.LearningPersistence.saveTogetherVerified8386(blobs)
        }
    }

    private var persistence9325: Persistence9325 = LivePersistence9325

    private data class Restored9325(val lanes: Map<String, ArrayDeque<DoubleArray>>,
        val ids: LinkedHashSet<String>, val pool: Double, val legacyBoundary: Long,
        val legacyUnknown: LinkedHashMap<String, DeferredClose9325>, val migrateReceipts: Boolean)

    /** Validate every retained row before publishing any part of the prior book. */
    private fun decode9325(raw: String?, now: Long): Restored9325 {
        if (raw == null) return Restored9325(emptyMap(), LinkedHashSet(), 0.0, 0L, LinkedHashMap(), false)
        val o = org.json.JSONObject(raw)
        val j = o.getJSONObject("lanes")
        val a = o.getJSONArray("ids")
        val pool = o.getDouble("livePool")
        require(pool.isFinite() && pool >= 0.0)
        val lanes = HashMap<String, ArrayDeque<DoubleArray>>()
        for (k in j.keys()) {
            require(k.isNotBlank())
            val rows = j.getJSONArray(k)
            val loadedRows = ArrayList<DoubleArray>(rows.length())
            for (i in 0 until rows.length()) {
                val r = rows.getJSONArray(i)
                require(r.length() >= 3)
                val row = doubleArrayOf(r.getDouble(0), r.getDouble(1), r.getDouble(2))
                require(row.all { it.isFinite() })
                loadedRows.add(row)
            }
            lanes[k] = ArrayDeque(loadedRows.sortedBy { it[0] }.takeLast(WINDOW_8296))
        }
        val ids = LinkedHashSet<String>()
        for (i in 0 until a.length()) {
            val id = a.getString(i)
            require(id.isNotBlank() && ids.add(id))
        }
        val migrate = !o.has("receiptVersion9325")
        val boundary: Long
        val unknown = LinkedHashMap<String, DeferredClose9325>()
        if (migrate) {
            // A legacy ring proves only its retained IDs. The rest of its earlier
            // deliveries are unknowable from the aggregate pool. Preserve that
            // pool and retain older unknown deliveries for explicit reconciliation.
            require(now > 0L)
            boundary = now
        } else {
            require(o.getInt("receiptVersion9325") == 1)
            boundary = o.getLong("legacyBoundary9325")
            require(boundary >= 0L)
            val pending = o.getJSONArray("legacyUnknown9325")
            for (i in 0 until pending.length()) {
                val r = pending.getJSONArray(i)
                require(r.length() == 5)
                val close = DeferredClose9325(r.getString(0), r.getString(1), r.getDouble(2), r.getDouble(3), r.getLong(4))
                require(close.positionId.isNotBlank() && close.lane.isNotBlank() && close.netPct.isFinite() &&
                    close.netSol.isFinite() && close.atMs > 0L && boundary > 0L && close.atMs <= boundary &&
                    close.positionId !in ids && unknown.put(close.positionId, close) == null)
            }
        }
        return Restored9325(lanes, ids, pool, boundary, unknown, migrate)
    }

    /** Failed reads/decodes stay read-only and retry on the ordinary owner reads, with a bounded cadence. */
    private fun ensureLoaded8296(): Boolean {
        if (loaded8296) { drainDeferred9325(); persist8296(); return true }
        if (!(try { persistence9325.ready() } catch (_: Throwable) { false })) return false
        val now = persistence9325.nowMs()
        if (lastRestoreAttempt9325 != Long.MIN_VALUE && now - lastRestoreAttempt9325 in 0L until RETRY_GAP_MS_9325) return false
        lastRestoreAttempt9325 = now
        val restored = try {
            val raw = persistence9325.read()
            if (persistence9325.readFailed()) throw IllegalStateException("live confidence read failed")
            decode9325(raw, now)
        } catch (_: Throwable) { restoreFailures9325++; return false }
        lanes8296.clear(); lanes8296.putAll(restored.lanes)
        seen8296.clear(); seen8296.addAll(restored.ids)
        livePool8296 = restored.pool
        legacyBoundary9325 = restored.legacyBoundary
        legacyUnknown9325.clear(); legacyUnknown9325.putAll(restored.legacyUnknown)
        if (restored.migrateReceipts) {
            pendingReceipts9325.addAll(restored.ids)
            dirty9325 = true
        }
        loaded8296 = true
        // Known legacy IDs are committed before their bounded hot-cache entries
        // may roll out. A failed migration write leaves them in pendingReceipts.
        persist8296(force = true)
        drainDeferred9325(force = true)
        return true
    }

    private fun persist8296(force: Boolean = false) {
        if (!loaded8296 || !dirty9325) return
        val now = persistence9325.nowMs()
        if (!force && lastWriteAttempt9325 != Long.MIN_VALUE && now - lastWriteAttempt9325 in 0L until RETRY_GAP_MS_9325) return
        lastWriteAttempt9325 = now
        try {
            val lanes = org.json.JSONObject()
            lanes8296.forEach { (k, q) -> lanes.put(k, org.json.JSONArray(q.map { r -> org.json.JSONArray(r.toList()) })) }
            val json = org.json.JSONObject().put("lanes", lanes).put("ids", org.json.JSONArray(seen8296.toList().takeLast(MAX_IDS_8296)))
                .put("livePool", livePool8296).put("receiptVersion9325", 1)
                .put("legacyBoundary9325", legacyBoundary9325)
                .put("legacyUnknown9325", org.json.JSONArray(legacyUnknown9325.values.map { c ->
                    org.json.JSONArray(listOf(c.positionId, c.lane, c.netPct, c.netSol, c.atMs))
                })).toString()
            if (persistence9325.write(json, pendingReceipts9325.toSet())) {
                dirty9325 = false
                pendingReceipts9325.clear()
            }
        } catch (_: Throwable) {}
    }

    @Synchronized internal fun resetForTest9325(store: Persistence9325? = null) {
        lanes8296.clear(); seen8296.clear(); deferred9325.clear()
        pendingReceipts9325.clear(); legacyUnknown9325.clear(); legacyBoundary9325 = 0L
        lastDeliveryAttempt9325 = Long.MIN_VALUE
        loaded8296 = false; livePool8296 = 0.0; dirty9325 = false
        lastRestoreAttempt9325 = Long.MIN_VALUE; lastWriteAttempt9325 = Long.MIN_VALUE
        restoreFailures9325 = 0L
        accepted8296.set(0); rejected8296.set(0); kellyRevoked8296.set(0)
        persistence9325 = store ?: LivePersistence9325
    }
}
