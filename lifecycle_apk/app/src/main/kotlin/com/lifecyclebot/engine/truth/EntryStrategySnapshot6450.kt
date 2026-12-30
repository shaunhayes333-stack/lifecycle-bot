package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.LearningPersistence
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6450 §P0 — IMMUTABLE ENTRY STRATEGY SNAPSHOT.
 *
 * OPERATOR MANDATE:
 *   "A position must not change strategy identity after entry.
 *    Examples requiring investigation:
 *      COPYTRADE/MENTUM_SWING BUY -> MOONSHOT SELL
 *      RESALE_SNIPE BUY -> MOONSHOT SELL
 *    Do not infer exit lane later from current scanner lane, token
 *    classification, latest tactic, source, symbol, or current watchlist
 *    ownership. Lane reassignment after purchase is forbidden unless an
 *    explicit canonical migration event exists."
 *
 * DESIGN
 * ──────
 * Keyed by canonical positionId. Snapshot is set exactly once on BUY.
 * Any subsequent write is REJECTED and logged (except explicit
 * `migrate()` which requires a reason). Exit paths call `snapshot()` and
 * MUST use its lane/pid/tactic — never the current scanner state.
 */
object EntryStrategySnapshot6450 {

    data class Snapshot(
        val positionId: String,
        val mint: String,
        val entryLane: String,
        val entryStrategyPid: String,
        val entryTactic: String,
        val entryRiskProfile: String,
        val entryExitProfile: String,
        val entrySource: String,
        val entryScore: Int,
        val entryLiquiditySol: Double,
        val entryMarketCapUsd: Double,
        val entryTimestampMs: Long,
        val entryThresholdSnapshot: String,
        val entryMarketRegime: String = "",
        val entryPolicySnapshotId: String = positionId,
        val entryTacticVersion: String = "",
        val v3Components: String = "",
        val brainConsensusVerdict: String = "UNKNOWN",
        val brainConsensusConfidence: Double = 0.0,
        val brainConsensusObjections: String = "",
        val policyAuthority: String = "BOOTSTRAP",
        val policyProbability: Double = 0.5,
        val metaPolicyContext: String = "",
        val specialistContributions: String = "",
        val entryLiquidityUsd: Double = 0.0,
        val entryVolumeVelocity: Double = 0.0,
        val entryBuyPressurePct: Double = 50.0,
        val entrySellPressurePct: Double = 50.0,
        val entryHolderConcentrationPct: Double = 0.0,
        val entryRugEvidence: String = "",
        val entryTokenAgeMs: Long = 0L,
        val entryPriceUsd: Double = 0.0,
        val forwardPWin: Double = 0.5,
        val sizingMultipliers: String = "",
        val authorizationReason: String = "",
        // V5.0.7427 — exact strategy identity. These namespaces are deliberately
        // separate; entryTactic remains only TacticSwitcher.Tactic.
        val entryTradeType: String = "",
        val entrySetup: String = "",
        val entryStyle: String = "",
        val entryEntryStyle: String = "",
        val entryExitStyle: String = "",
        val entryStrategyVariantId: String = "",
        val assetClassTag: String = AssetClass.SOLANA_TOKEN.tag,
        /**
         * V5.0.8085 — the Cortex playbook decision this entry was made under, frozen at decision time:
         * "setup[;fired,...]#O=<Outcome8084>#V=<featureVersion>". Blank = no Cortex decision tag existed for the entry.
         */
        val cortexSetupTag8085: String = "",
        val candidateVersion8090: Long = 0L,
        val mode8090: String = "unknown",
        val runnerEntry: Boolean = false,
        val educationScores8491: String = "",
        val v4EntryContext8491: String = "",
        // Optional, immutable, presence-aware numeric observations captured before this entry executed.
        val adaptiveEntry8527: String = "",
        val entryDeployer: String = "",
        val decisionChart9099: String = "",
        val launchEdge9278: Boolean = false,
        val hunterPickAtMs: Long = 0L,
        val copyEntry9311: com.lifecyclebot.engine.CopyEntryEvidence9311? = null,
        val metaForecast9320: String = "",
        val forecastCredit9553: com.lifecyclebot.engine.ForecastEntryCredit9553.Bound? = null,
        val entryStopSeedPct: Double? = null,
    )

    private val snapshots = ConcurrentHashMap<String, Snapshot>() // positionId -> Snapshot
    private val writes = AtomicLong(0L)
    private val rejects = AtomicLong(0L)
    private val migrations = AtomicLong(0L)
    private val laneChangeAttempts = AtomicLong(0L)

    fun setEntry(snapIn: Snapshot): Boolean {
        if (snapIn.positionId.isBlank()) { rejects.incrementAndGet(); return false }
        val exact = com.lifecyclebot.engine.StrategyHypothesisEngine.exactEntryIdentity8090(
            snapIn.positionId, snapIn.mint, snapIn.entryLane, snapIn.candidateVersion8090)
        val entryWitness8527 = snapIn.adaptiveEntry8527.ifBlank {
            snapIn.entryThresholdSnapshot.split(';').firstOrNull { it.startsWith("adaptiveEntry8527=") }
                ?.substringAfter('=').orEmpty()
        }
        val frozen8527 = snapIn.copy(adaptiveEntry8527 = entryWitness8527,
            entrySource = ManualTrade9727.sourceFor9727(snapIn.mint, snapIn.entrySource))   // V5.0.9727 — the owner's click stays on the entry
        val candidateSnap9320 = if (exact == null) frozen8527 else frozen8527.copy(
            entryTradeType = exact[0], entrySetup = exact[1], entryStyle = exact[2], entryTactic = exact[3],
            cortexSetupTag8085 = com.lifecyclebot.engine.StrategyHypothesisEngine.entrySetupTag8091(
                snapIn.positionId, snapIn.mint, snapIn.entryLane, snapIn.candidateVersion8090))
        // A missing Cortex tag stays unknown. Looking up the current mint classification
        // here could attach a later decision to an already executed position.
        flushPending8332()   // V5.0.8332 — a seal the store could not take earlier goes first
        missAt8867.remove(candidateSnap9320.positionId)   // V5.0.8867 — this position is about to have an entry
        val restoredPrior6567 = lookup8332(candidateSnap9320.positionId)
        val snap = freezeSnapshot9320(candidateSnap9320, restoredPrior6567)
        val prior = restoredPrior6567 ?: snapshots.putIfAbsent(snap.positionId, snap)
        if (prior != null) {
            // V5.0.8332 — the same entry sealed twice (a retried commit, a replayed fill) is idempotent: durable copy re-checked, no reject.
            if (prior == snap) { persist6567(snap); return false }
            rejects.incrementAndGet()
            val laneChanged = prior.entryLane != snap.entryLane
            if (laneChanged) {
                laneChangeAttempts.incrementAndGet()
                try {
                    ForensicLogger.lifecycle(
                        "ENTRY_STRATEGY_LANE_REASSIGNMENT_REJECTED_6450",
                        "positionId=${snap.positionId.take(12)} priorLane=${prior.entryLane} attemptedLane=${snap.entryLane} mint=${snap.mint.take(10)}",
                    )
                    PipelineHealthCollector.labelInc("ENTRY_STRATEGY_LANE_REASSIGNMENT_REJECTED_6450")
                } catch (_: Throwable) {}
            }
            return false
        }
        writes.incrementAndGet()
        persist6567(snap)
        CoinGrades9286.decision(snap.mint,snap.entryLane,snap.entrySetup,snap.mode8090.uppercase(),snap.entryTimestampMs,
            "ENTRY_SNAPSHOT",snap.positionId,org.json.JSONObject().put("candidateVersion",snap.candidateVersion8090)
                .put("price",snap.entryPriceUsd.takeIf { it.isFinite() && it > 0 })
                .put("mcap",snap.entryMarketCapUsd.takeIf { it.isFinite() && it > 0 })
                .put("liq",snap.entryLiquidityUsd.takeIf { it.isFinite() && it > 0 })
                .put("source",snap.entrySource).put("strategyVariant",snap.entryStrategyVariantId)
                .put("v3",snap.v3Components).put("v4",snap.v4EntryContext8491).put("chart",snap.decisionChart9099))
        // V5.0.7961 — the fill price against the decision price (EntryChase7961).
        try {
            EntryChase7961.onEntry7961(snap.mint, snap.entryLane, snap.entryPriceUsd, snap.entryTimestampMs,
                paperMode = !snap.mode8090.equals("LIVE", true))
        } catch (_: Throwable) {}
        // V5.0.7962 — the market price at this live fill (CostLedger7962 measures the round trip from it).
        try { CostLedger7962.onEntry7962(snap.positionId, snap.mint, snap.entryTimestampMs, !snap.mode8090.equals("LIVE", true)) } catch (_: Throwable) {}
        // V5.0.8092 — a CONFIRMED live fill consumes exploration budget (cold start / runner ticket);
        // failed or deferred attempts release. Snapshots for non-LIVE modes never confirm a ticket.
        if (snap.mode8090.equals("LIVE", true)) try {
            com.lifecyclebot.engine.RunnerTicket8073.confirm8092(snap.positionId, snap.mint)
            com.lifecyclebot.engine.truth.LiveEdgeGate7877.coldStartConfirm8092(snap.mint)
        } catch (_: Throwable) {}
        return true
    }

    internal fun freezeSnapshot9320(candidateSnap9320: Snapshot, restoredPrior6567: Snapshot?): Snapshot =
        candidateSnap9320.copy(metaForecast9320 = candidateSnap9320.metaForecast9320.ifBlank {
            // An idempotent re-seal reuses the original forecast even after the model has learnt other trades.
            restoredPrior6567?.metaForecast9320 ?: try {
                com.lifecyclebot.v3.scoring.MetaCognitionAI.freezeEntryForecast9320(candidateSnap9320.positionId,
                    candidateSnap9320.mint, candidateSnap9320.mode8090, candidateSnap9320.educationScores8491)
            } catch (_: Throwable) { "" }
        })

    internal fun persistenceKey6567(positionId: String) = "entry_strategy_6450_$positionId"
    internal fun encodeSnapshot(snap: Snapshot): JSONObject = JSONObject()
                .put("positionId", snap.positionId).put("mint", snap.mint)
                .put("lane", snap.entryLane).put("pid", snap.entryStrategyPid)
                .put("tactic", snap.entryTactic).put("risk", snap.entryRiskProfile)
                .put("exit", snap.entryExitProfile).put("source", snap.entrySource)
                .put("score", snap.entryScore).put("liq", snap.entryLiquiditySol)
                .put("mcap", snap.entryMarketCapUsd).put("at", snap.entryTimestampMs)
                .put("threshold", snap.entryThresholdSnapshot).put("regime", snap.entryMarketRegime)
                .put("snapshotId", snap.entryPolicySnapshotId).put("tacticVersion", snap.entryTacticVersion)
                .put("educationScores8491", snap.educationScores8491)
                .put("metaForecast9320", snap.metaForecast9320)
                .put("forecastCredit9553", snap.forecastCredit9553?.let { com.lifecyclebot.engine.ForecastEntryCredit9553.encode(it) })
                .put("v4EntryContext8491", snap.v4EntryContext8491)
                .put("adaptiveEntry8527", snap.adaptiveEntry8527)
                .put("v3", snap.v3Components).put("brain", snap.brainConsensusVerdict)
                .put("brainConfidence", snap.brainConsensusConfidence).put("brainObjections", snap.brainConsensusObjections)
                .put("policyAuthority", snap.policyAuthority).put("policyProbability", snap.policyProbability)
                .put("metaPolicy", snap.metaPolicyContext).put("specialists", snap.specialistContributions)
                .put("entryDeployer", snap.entryDeployer).put("liqUsd", snap.entryLiquidityUsd).put("velocity", snap.entryVolumeVelocity)
                .put("buyPressure", snap.entryBuyPressurePct).put("sellPressure", snap.entrySellPressurePct)
                .put("holders", snap.entryHolderConcentrationPct).put("rug", snap.entryRugEvidence)
                .put("ageMs", snap.entryTokenAgeMs).put("priceUsd", snap.entryPriceUsd)
                .put("forwardPWin", snap.forwardPWin).put("sizeMults", snap.sizingMultipliers)
                .put("authorization", snap.authorizationReason)
                .put("tradeType7427", snap.entryTradeType)
                .put("setup7427", snap.entrySetup)
                .put("style7427", snap.entryStyle)
                .put("entryStyle7427", snap.entryEntryStyle)
                .put("exitStyle7427", snap.entryExitStyle)
                .put("variant7427", snap.entryStrategyVariantId)
                .put("assetClass", snap.assetClassTag)
                .put("cortexSetup8085", snap.cortexSetupTag8085)
                .put("candidateVersion8090", snap.candidateVersion8090).put("mode8090", snap.mode8090)
                .put("launchEdge9278", snap.launchEdge9278)
                .put("hunterPickAtMs", snap.hunterPickAtMs)
                .put("runnerEntry", snap.runnerEntry)
                .put("decisionChart9099", snap.decisionChart9099)
                .put("entryStopSeedPct", snap.entryStopSeedPct?.takeIf { it.isFinite() && it > 0.0 })
                .put("copyEntry9311", snap.copyEntry9311?.json())

    private fun persist6567(snap: Snapshot) {
        try {
            val j = encodeSnapshot(snap)
            // The persisted immutable executed entry is a financial audit record,
            // never resettable learning state. Backward-compatible learning mirror
            // remains for readers of older builds.
            val evidence8093 = j.toString()
            // V5.0.8332 — idempotent: an identical durable copy is not rewritten (a re-seal of the same entry is a no-op).
            val stored8332 = try { LearningPersistence.loadImmutableExecutionEvidence8093(snap.positionId) } catch (_: Throwable) { null }
            if (!EntrySnapPersist8332.needsWrite8332(stored8332, evidence8093)) { EntrySnapPersist8332.noteWritten(); durable9193.add(snap.positionId); return }
            if (!durableWrite8332(snap.positionId, evidence8093)) {
                try { PipelineHealthCollector.labelInc("ENTRY_EVIDENCE_DURABLE_WRITE_FAILED_8093") } catch (_: Throwable) {}
                // V5.0.8332 — neither store could take the seal (no context yet / store not open): queued, retried on the next
                // seal or the next miss, so a boot in between never turns a live entry into NO_ENTRY_SNAPSHOT.
                EntrySnapPersist8332.queue8332(snap.positionId, evidence8093)
            } else {
                EntrySnapPersist8332.noteWritten()
                durable9193.add(snap.positionId)   // V5.0.9193
            }
        } catch (_: Throwable) {}
    }

    // ── V5.0.9193 §A_CLOSED_ENTRY_LIVES_ON_DISK — 2 Dec 12:27 automatic heap map (5.0.9181, 114 min, 511 / 512 MB, 425 MB traced):
    //    EntryStrategySnapshot6450.snapshots held 10.6 MB, the largest single static owner; the report's entry snapshot line
    //    counted positions=2,805 — every position ever entered, open or long closed, kept resident. Each entry is written to
    //    both durable stores at its seal and [restore6567] reads it back on a miss. A memory-guard trim now drops from memory
    //    the entries of positions that are closed (or quarantined), durably stored, and entered more than [RESIDENT_MS_9193]
    //    ago (SOFT) / [RESIDENT_HARD_MS_9193] ago (HARD and above); an open, unknown or not-yet-durable position is never
    //    dropped, and a later read restores it from disk exactly as a miss does today. ──
    internal const val RESIDENT_MS_9193 = 2L * 60L * 60_000L
    internal const val RESIDENT_HARD_MS_9193 = 30L * 60_000L
    internal const val ENTRY_BYTES_9193 = 3_800L
    private val durable9193: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val dropped9193 = AtomicLong(0L)

    /** Pure: may an entry be dropped from memory — closed, durable, entered at [enteredAtMs] at least [residentMs] before [nowMs]? */
    internal fun droppable9193(closed: Boolean, durable: Boolean, enteredAtMs: Long, nowMs: Long, residentMs: Long): Boolean =
        closed && durable && enteredAtMs > 0L && nowMs - enteredAtMs >= residentMs

    // V5.0.9729 — "closed" was asked of the position book alone. A position that has left the book reads null there, which
    // counted as unknown: every old entry a learner re-read from disk was put back in [snapshots] and could never be dropped
    // (5.0.9728, 84 min: resident=3821, dropped=219, +14 MB, the largest grower of the run). Once the book holds positions,
    // one that is absent from it, holds no canonical exposure on its mint and was entered more than a day ago is history.
    internal const val ABSENT_AGE_MS_9729 = 24L * 60L * 60_000L

    /** Pure: is a position with this [lifecycle] (null: not in the book) over, so its durable entry may leave memory? */
    internal fun over9729(lifecycle: CanonicalPositionAuthority6441.Lifecycle?, bookLoaded: Boolean, mintHeld: Boolean, enteredAtMs: Long, nowMs: Long): Boolean =
        when (lifecycle) {
            CanonicalPositionAuthority6441.Lifecycle.CLOSED, CanonicalPositionAuthority6441.Lifecycle.QUARANTINED -> true
            null -> bookLoaded && !mintHeld && enteredAtMs > 0L && nowMs - enteredAtMs >= ABSENT_AGE_MS_9729
            else -> false
        }

    private fun over9729(positionId: String, s: Snapshot, nowMs: Long): Boolean {
        val lifecycle = try { CanonicalPositionAuthority6441.getPosition(positionId)?.lifecycle } catch (_: Throwable) { return false }
        if (lifecycle != null) return over9729(lifecycle, true, true, s.entryTimestampMs, nowMs)
        return try {
            over9729(null, CanonicalPositionAuthority6441.bookLoaded9729(),
                CanonicalPositionAuthority6441.openPositions().any { it.mint == s.mint }, s.entryTimestampMs, nowMs)
        } catch (_: Throwable) { false }
    }

    /** MemoryGuard7977 (census "entrySnapshots9193"): drop the closed, durable, old entries; returns how many were dropped. */
    fun trim9193(hard: Boolean, nowMs: Long = System.currentTimeMillis()): Int {
        val resident = if (hard) RESIDENT_HARD_MS_9193 else RESIDENT_MS_9193
        if (hard) history9482.clear()
        var n = 0
        for ((pid, s) in snapshots.entries) {
            if (droppable9193(over9729(pid, s, nowMs), pid in durable9193, s.entryTimestampMs, nowMs, resident) && snapshots.remove(pid, s)) n++
        }
        if (n > 0) dropped9193.addAndGet(n.toLong())
        return n
    }

    fun residentCount9193(): Int = snapshots.size
    fun line9193(): String = "entryResident9193[resident=${snapshots.size} durable=${durable9193.size} dropped=${dropped9193.get()} history9482=${history9482.size()}]"

    /** V5.0.8332 — both durable copies; true when at least one store took the seal (the reset-proof copy or the open learning store). */
    private fun durableWrite8332(positionId: String, raw: String): Boolean {
        val prefsOk = try { LearningPersistence.saveImmutableExecutionEvidence8093(positionId, raw) } catch (_: Throwable) { false }
        val kvReady = try { LearningPersistence.ready() } catch (_: Throwable) { false }
        try { LearningPersistence.save(persistenceKey6567(positionId), raw) } catch (_: Throwable) {}
        return EntrySnapPersist8332.durable8332(prefsOk, kvReady)
    }

    /** V5.0.8332 — retry the seals the store could not take earlier; each leaves the queue once it is durable. */
    private fun flushPending8332() {
        if (EntrySnapPersist8332.pendingCount8332() == 0) return
        try { EntrySnapPersist8332.flush8332 { pid, raw -> durableWrite8332(pid, raw) } } catch (_: Throwable) {}
    }

    /** V5.0.8332 — the uncounted lookup (memory, then both durable copies). */
    // Closed history can be walked thousands of times by reconciliation. An exact
    // disk read must not undo a memory trim. Keep a bounded working set for repeated
    // reads by adjacent consumers. New, live, unknown or non-durable rows stay hot.
    private val history9482 = ClosedReadCache9482<Snapshot>(128)
    private fun lookup8332(positionId: String): Snapshot? =
        snapshots[positionId] ?: history9482.get(positionId) ?: restore6567(positionId)

    // ── V5.0.8867 §A_POSITION_WITH_NO_ENTRY_IS_ASKED_ONCE ──
    // 5.0.8866 phone, 11 minutes: entrySnap8332 readOk=2,779, missing=15,470. Every miss read both durable stores (the
    // offloaded prefs and the learning database) again: about 23 disk reads a second for positions that have no entry
    // snapshot (wallet-recovered inventory, other books). A durable copy is only ever written by [setEntry] / [migrate],
    // which put it in memory first, so an answered "none" stands until one of them runs for that position or
    // [MISS_TTL_MS_8867] passes. A miss while the store is not open or a read failed is not remembered.
    private const val MISS_TTL_MS_8867 = 5 * 60_000L
    private const val MISS_CAP_8867 = 20_000
    private val missAt8867 = ConcurrentHashMap<String, Long>()
    private val missServed8867 = AtomicLong(0L)

    /** A current authoritative negative entry read, not an unavailable store or a queued seal. */
    internal fun confirmedMissing9864(positionId: String, nowMs: Long): Boolean =
        missStands8867(missAt8867[positionId], nowMs) && EntrySnapPersist8332.pendingCount8332() == 0 &&
            snapshots[positionId] == null

    /** Pure: is a remembered miss at [missAtMs] still the answer at [nowMs]? */
    internal fun missStands8867(missAtMs: Long?, nowMs: Long, ttlMs: Long = MISS_TTL_MS_8867): Boolean =
        missAtMs != null && nowMs - missAtMs in 0L until ttlMs

    private fun restore6567(positionId: String): Snapshot? {
        val now = System.currentTimeMillis()
        if (missStands8867(missAt8867[positionId], now)) { missServed8867.incrementAndGet(); return null }
        return try {
        // Read the reset-proof canonical copy first; only legacy positions may
        // still exist exclusively in the learning database.
        val raw = LearningPersistence.loadImmutableExecutionEvidence8093(positionId)
            ?: LearningPersistence.load(persistenceKey6567(positionId))
        if (raw == null) {
            if (LearningPersistence.ready() && !LearningPersistence.readFailed8086(persistenceKey6567(positionId))) {
                if (missAt8867.size >= MISS_CAP_8867) missAt8867.entries.removeIf { !missStands8867(it.value, now) }
                if (missAt8867.size >= MISS_CAP_8867) missAt8867.clear()
                missAt8867[positionId] = now
            }
            return null
        }
        missAt8867.remove(positionId)
        durable9193.add(positionId)   // V5.0.9193 — read back from disk: durable by definition
        val restored = decodeSnapshot(raw, positionId)
        if (droppable9193(over9729(positionId, restored, now), true, restored.entryTimestampMs, now, RESIDENT_MS_9193)) {
            history9482.put(positionId, restored)
        } else {
            snapshots.putIfAbsent(positionId, restored)
        }
        snapshots[positionId] ?: restored
    } catch (_: Throwable) { null }
    }

    internal fun decodeSnapshot(raw: String, positionId: String): Snapshot {
        val j = JSONObject(raw)
        return Snapshot(
            positionId = j.optString("positionId", positionId), mint = j.optString("mint", ""),
            entryLane = j.optString("lane", ""), entryStrategyPid = j.optString("pid", ""),
            entryTactic = j.optString("tactic", ""), entryRiskProfile = j.optString("risk", ""),
            entryExitProfile = j.optString("exit", ""), entrySource = j.optString("source", ""),
            entryScore = j.optInt("score", 0), entryLiquiditySol = j.optDouble("liq", 0.0),
            entryMarketCapUsd = j.optDouble("mcap", 0.0), entryTimestampMs = j.optLong("at", 0L),
            entryThresholdSnapshot = j.optString("threshold", ""), entryMarketRegime = j.optString("regime", ""),
            entryPolicySnapshotId = j.optString("snapshotId", positionId), entryTacticVersion = j.optString("tacticVersion", ""),
            educationScores8491 = j.optString("educationScores8491", ""),
            metaForecast9320 = j.optString("metaForecast9320", ""),
            forecastCredit9553 = com.lifecyclebot.engine.ForecastEntryCredit9553.decode(j.optJSONObject("forecastCredit9553")),
            v4EntryContext8491 = j.optString("v4EntryContext8491", ""),
            adaptiveEntry8527 = j.optString("adaptiveEntry8527", ""),
            v3Components = j.optString("v3", ""), brainConsensusVerdict = j.optString("brain", "UNKNOWN"),
            brainConsensusConfidence = j.optDouble("brainConfidence", 0.0), brainConsensusObjections = j.optString("brainObjections", ""),
            policyAuthority = j.optString("policyAuthority", "BOOTSTRAP"), policyProbability = j.optDouble("policyProbability", 0.5),
            metaPolicyContext = j.optString("metaPolicy", ""), specialistContributions = j.optString("specialists", ""),
            entryDeployer = j.optString("entryDeployer"), entryLiquidityUsd = j.optDouble("liqUsd", 0.0), entryVolumeVelocity = j.optDouble("velocity", 0.0),
            entryBuyPressurePct = j.optDouble("buyPressure", 50.0), entrySellPressurePct = j.optDouble("sellPressure", 50.0),
            entryHolderConcentrationPct = j.optDouble("holders", 0.0), entryRugEvidence = j.optString("rug", ""),
            entryTokenAgeMs = j.optLong("ageMs", 0L), entryPriceUsd = j.optDouble("priceUsd", 0.0),
            forwardPWin = j.optDouble("forwardPWin", 0.5), sizingMultipliers = j.optString("sizeMults", ""),
            authorizationReason = j.optString("authorization", ""),
            entryTradeType = j.optString("tradeType7427", ""), entrySetup = j.optString("setup7427", ""),
            entryStyle = j.optString("style7427", ""), entryEntryStyle = j.optString("entryStyle7427", ""),
            entryExitStyle = j.optString("exitStyle7427", ""), entryStrategyVariantId = j.optString("variant7427", ""),
            assetClassTag = j.optString("assetClass", AssetClass.SOLANA_TOKEN.tag),
            cortexSetupTag8085 = j.optString("cortexSetup8085", ""),
            candidateVersion8090 = j.optLong("candidateVersion8090"), mode8090 = j.optString("mode8090", "unknown"),
            launchEdge9278 = j.optBoolean("launchEdge9278", false),
            hunterPickAtMs = j.optLong("hunterPickAtMs", 0L),
            runnerEntry = j.optBoolean("runnerEntry", false), decisionChart9099 = j.optString("decisionChart9099"),
            entryStopSeedPct = j.optDouble("entryStopSeedPct", Double.NaN).takeIf { it.isFinite() && it > 0.0 },
            copyEntry9311 = com.lifecyclebot.engine.CopyEntryEvidence9311.decode(j.optJSONObject("copyEntry9311")),
        )
    }

    /** V5.0.8384: management reads sealed, already-hydrated identity without synchronous disk/provider work. */
    internal fun cachedManagement8384(positionId: String): Snapshot? = snapshots[positionId] ?: history9482.get(positionId)

    fun snapshot(positionId: String): Snapshot? {
        // V5.0.8332 — every read is counted (entrySnap8332[readOk, missing]); a miss first retries any seal still queued.
        val s = lookup8332(positionId)
        if (s != null) { EntrySnapPersist8332.noteReadOk(); return s }
        flushPending8332()
        val retried = lookup8332(positionId)
        if (retried != null) EntrySnapPersist8332.noteReadOk() else EntrySnapPersist8332.noteMissing()
        return retried
    }

    /** V5.0.8085 — the newest in-memory entry snapshot for a mint+lane (realised-label identity check). */
    fun latestFor8085(mint: String, lane: String): Snapshot? = snapshots.values
        .filter { it.mint == mint && it.entryLane.equals(lane.trim(), true) }.maxByOrNull { it.entryTimestampMs }

    /**
     * V5.0.7164 — DIAGNOSTIC ONLY. Returns the positionId of any snapshot
     * holding this mint, or null.
     *
     * MemeCausalLearning6568 refuses every close whose positionId has no
     * snapshot — 210 of them on the operator's 5.0.7161, which is 100% of
     * that consumer's traffic. Two very different things produce that
     * refusal: a position we never entered (wallet-recovered inventory,
     * where refusing is exactly right — there is no entry to learn from),
     * and a position we did enter that is being looked up under a different
     * key (a defect, and the class 7158 already found once in the exit
     * latch). The counter could not tell them apart.
     *
     * This answers that one question and nothing else. It is NOT a fallback
     * lookup: the 6450 mandate forbids inferring a position's entry identity
     * from mint state after the fact, and a mint can legitimately hold
     * several positions over a session. Callers may count it. They may not
     * read a lane, tactic or score out of it.
     */
    fun mintHasAnySnapshot7164(mint: String): String? {
        if (mint.isBlank()) return null
        return try { snapshots.entries.firstOrNull { it.value.mint == mint }?.key } catch (_: Throwable) { null }
    }

    /** Explicit canonical migration event. Rare; only used when the
     *  operator confirms a legitimate re-classification via a canonical
     *  migration flag on the position. */
    fun migrate(positionId: String, newLane: String, reason: String): Snapshot? {
        val cur = snapshot(positionId) ?: return null
        val next = cur.copy(entryLane = newLane)
        missAt8867.remove(positionId)
        snapshots[positionId] = next
        history9482.remove(positionId)
        persist6567(next)
        migrations.incrementAndGet()
        try {
            ForensicLogger.lifecycle(
                "ENTRY_STRATEGY_MIGRATED_6450",
                "positionId=${positionId.take(12)} priorLane=${cur.entryLane} newLane=$newLane reason=${reason.take(40)}",
            )
            PipelineHealthCollector.labelInc("ENTRY_STRATEGY_MIGRATED_6450")
        } catch (_: Throwable) {}
        return next
    }

    /** Convenience: caller resolves exit lane strictly from snapshot; if
     *  no snapshot is registered (legacy position), caller falls back to
     *  the current runtime lane and we count it as unresolved. */
    fun resolveExitLane(positionId: String, fallbackLane: String): String {
        val s = snapshot(positionId)
        return if (s != null) {
            s.entryLane
        } else {
            try { PipelineHealthCollector.labelInc("ENTRY_STRATEGY_SNAPSHOT_MISS_6450") } catch (_: Throwable) {}
            fallbackLane
        }
    }

    fun statusLine(): String = "positions=${snapshots.size} writes=${writes.get()} " +
        "rejects=${rejects.get()} laneReassignAttempts=${laneChangeAttempts.get()} migrations=${migrations.get()} " +
        "missRemembered8867=${missAt8867.size} missServed8867=${missServed8867.get()} " +
        EntrySnapPersist8332.statusLine8332() + " " + SpecialistDelivery8332.statusLine8332()
}

/** V5.0.6568 — eligible canonical MEME closes joined to immutable entry snapshots. */
object MemeCausalLearning6568 {
    private data class Row(val lane:String,val tactic:String,val tradeType:String,val setup:String,val style:String,val variantId:String,val win:Boolean,val pnlPct:Double,val score:Double,val liq:Double,val age:Double,val velocity:Double,val pressure:Double,val policy:Double,val fwd:Double,val holders:Double,val hold:Double,val mae:Double,val mfe:Double,val source:String)

    data class ExactStrategyStats7430(
        val sample: Int,
        val wins: Int,
        val meanPnlPct: Double,
        val profitFactor: Double,
    ) {
        val winRatePct: Double get() = if (sample > 0) wins * 100.0 / sample else 0.0
    }
    private val rows = java.util.ArrayDeque<Row>(101)
    private val lock = Any()
    private const val KEY = "meme_causal_learning_6568"
    private val restored = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun ensureRestored() { if (restored.compareAndSet(false, true)) restore() }

    fun record(env: CanonicalFinalizedTradeBus6464.Envelope): Boolean {
        ensureRestored()
        val snap = EntryStrategySnapshot6450.snapshot(env.positionId) ?: run {
            try { PipelineHealthCollector.labelInc("CAUSAL_ENTRY_SNAPSHOT_MISSING_6568") } catch (_:Throwable) {}
            // V5.0.7164 — say WHICH kind of missing. This consumer refuses
            // 100% of its traffic and the bare counter cannot distinguish a
            // position we never entered from one we entered under another
            // key. See EntryStrategySnapshot6450.mintHasAnySnapshot7164.
            try {
                val recovered7164 = env.lane.uppercase().contains("RECOVER") ||
                    env.exitReason.uppercase().contains("RECOVER") ||
                    env.entrySource.uppercase().contains("RECOVER")
                val otherKey7164 = EntryStrategySnapshot6450.mintHasAnySnapshot7164(env.mint)
                PipelineHealthCollector.labelInc(
                    when {
                        recovered7164 -> "CAUSAL_ENTRY_SNAPSHOT_MISSING_RECOVERED_INVENTORY_7164"
                        otherKey7164 != null -> "CAUSAL_ENTRY_SNAPSHOT_MISSING_MINT_KEYED_ELSEWHERE_7164"
                        else -> "CAUSAL_ENTRY_SNAPSHOT_MISSING_NO_ENTRY_EVIDENCE_7164"
                    },
                )
                if (otherKey7164 != null && !recovered7164) {
                    ForensicLogger.lifecycle(
                        "CAUSAL_ENTRY_SNAPSHOT_KEY_MISMATCH_7164",
                        "mint=${env.mint.take(12)} lane=${env.lane} closeKey=${env.positionId.take(24)} " +
                            "entryKey=${otherKey7164.take(24)} exit=${env.exitReason.take(30)}",
                    )
                }
            } catch (_:Throwable) {}
            return false
        }
        val row = Row(snap.entryLane, snap.entryTactic, snap.entryTradeType, snap.entrySetup, snap.entryStyle, snap.entryStrategyVariantId,
            env.realizedReturnPct > 0.5, env.realizedReturnPct, snap.entryScore.toDouble(), snap.entryLiquidityUsd,
            snap.entryTokenAgeMs.toDouble(), snap.entryVolumeVelocity, snap.entryBuyPressurePct - snap.entrySellPressurePct,
            snap.policyProbability, snap.forwardPWin, snap.entryHolderConcentrationPct, env.holdingTimeMs / 60000.0,
            // V5.0.8082 — observed excursion or NaN (unknown); the final return is not a measured MFE/MAE.
            env.maePct, env.mfePct, snap.entrySource)
        synchronized(lock) {
            rows.addLast(row); while (rows.size > 100) rows.removeFirst()
            persist()
            if (rows.size >= 25 && rows.size % 25 == 0) emitReport(rows.toList())
        }
        return true
    }

    private fun med(v: List<Double>): Double { if (v.isEmpty()) return 0.0; val s=v.sorted(); return s[s.size/2] }
    private fun f(v: Double, n: Int = 1) = java.lang.String.format(java.util.Locale.US, "%.${n}f", v)
    private fun emitReport(all: List<Row>) {
        val w=all.filter{it.win}; val l=all.filter{!it.win}
        fun side(x:List<Row>)="n=${x.size} score=${f(med(x.map{it.score}))} liq=${f(med(x.map{it.liq}))} ageMin=${f(med(x.map{it.age})/60000.0)} velocity=${f(med(x.map{it.velocity}))} pressure=${f(med(x.map{it.pressure}))} policy=${f(med(x.map{it.policy}),3)} fwd=${f(med(x.map{it.fwd}),3)} holders=${f(med(x.map{it.holders}))} hold=${f(med(x.map{it.hold}))} MAE=${f(med(x.map{it.mae}))} MFE=${f(med(x.map{it.mfe}))} source=${x.groupingBy{it.source}.eachCount().maxByOrNull{it.value}?.key ?: "-"} lane=${x.groupingBy{it.lane}.eachCount().maxByOrNull{it.value}?.key ?: "-"} tactic=${x.groupingBy{it.tactic}.eachCount().maxByOrNull{it.value}?.key ?: "-"} type=${x.groupingBy{it.tradeType}.eachCount().maxByOrNull{it.value}?.key ?: "-"} setup=${x.groupingBy{it.setup}.eachCount().maxByOrNull{it.value}?.key ?: "-"} style=${x.groupingBy{it.style}.eachCount().maxByOrNull{it.value}?.key ?: "-"} variant=${x.groupingBy{it.variantId}.eachCount().maxByOrNull{it.value}?.key ?: "-"}"
        try { ForensicLogger.lifecycle("MEME_WINNER_LOSER_CAUSAL_REPORT_6568", "WINNERS ${side(w)} | LOSERS ${side(l)}"); PipelineHealthCollector.labelInc("MEME_WINNER_LOSER_CAUSAL_REPORT_6568") } catch (_:Throwable) {}
    }

    /**
     * V5.0.7430 — exact playbook evidence from canonical terminal outcomes.
     * Used as a bounded prior when an exact hypothesis context is first seen;
     * it is not a veto and it is not re-applied on every evaluation.
     */
    fun exactStrategyStats7430(
        lane: String,
        tradeType: String,
        setup: String,
        style: String,
        tactic: String,
    ): ExactStrategyStats7430? {
        ensureRestored()
        return synchronized(lock) {
            val exact = rows.filter {
                it.lane.equals(lane, true) &&
                    (tradeType.isBlank() || it.tradeType.equals(tradeType, true)) &&
                    (setup.isBlank() || it.setup.equals(setup, true)) &&
                    (style.isBlank() || it.style.equals(style, true)) &&
                    (tactic.isBlank() || it.tactic.equals(tactic, true)) &&
                    it.pnlPct.isFinite()
            }
            if (exact.isEmpty()) return@synchronized null
            val wins = exact.count { it.pnlPct > 0.5 }
            val grossWin = exact.filter { it.pnlPct > 0.0 }.sumOf { it.pnlPct }
            val grossLoss = exact.filter { it.pnlPct < 0.0 }.sumOf { kotlin.math.abs(it.pnlPct) }
            ExactStrategyStats7430(
                sample = exact.size,
                wins = wins,
                meanPnlPct = exact.sumOf { it.pnlPct } / exact.size,
                profitFactor = if (grossLoss > 1e-9) grossWin / grossLoss else if (grossWin > 0.0) 9.99 else 0.0,
            )
        }
    }

    fun exactStrategyPriorMultiplier7430(
        lane: String,
        strategyIdentity: String,
    ): Double {
        try { PipelineHealthCollector.labelInc("EXACT_STRATEGY_EV_PRIOR_CONSULTED_7432") } catch (_: Throwable) {}
        val p = strategyIdentity.split('>').map { it.trim() }
        val s = exactStrategyStats7430(
            lane = lane,
            tradeType = p.getOrNull(0).orEmpty(),
            setup = p.getOrNull(1).orEmpty(),
            style = p.getOrNull(2).orEmpty(),
            tactic = p.getOrNull(3).orEmpty(),
        ) ?: run {
            try { PipelineHealthCollector.labelInc("EXACT_STRATEGY_EV_PRIOR_NO_EVIDENCE_7432") } catch (_: Throwable) {}
            return 1.0
        }
        if (s.sample < 5) {
            try { PipelineHealthCollector.labelInc("EXACT_STRATEGY_EV_PRIOR_IMMATURE_7432") } catch (_: Throwable) {}
            return 1.0
        }
        val mult = when {
            s.sample >= 12 && s.meanPnlPct >= 10.0 && s.profitFactor >= 1.30 -> 1.08
            s.meanPnlPct > 0.0 && s.profitFactor >= 1.05 -> 1.03
            s.meanPnlPct <= -10.0 && s.profitFactor < 0.80 -> 0.85
            s.meanPnlPct < 0.0 && s.profitFactor < 1.0 -> 0.93
            else -> 1.0
        }
        try {
            PipelineHealthCollector.labelInc("EXACT_STRATEGY_EV_PRIOR_READ_7430")
            if (mult > 1.0) PipelineHealthCollector.labelInc("EXACT_STRATEGY_EV_PRIOR_POSITIVE_7430")
            if (mult < 1.0) PipelineHealthCollector.labelInc("EXACT_STRATEGY_EV_PRIOR_NEGATIVE_7430")
            if (mult == 1.0) PipelineHealthCollector.labelInc("EXACT_STRATEGY_EV_PRIOR_NEUTRAL_7432")
        } catch (_: Throwable) {}
        return mult
    }

    /** Shaping only: discovery/execution remain active and size never reaches zero. */
    fun sizeMultiplier(lane:String,tactic:String): Double { ensureRestored(); return synchronized(lock) {
        if (rows.size < 20) return@synchronized 1.0
        val wins=rows.count{it.win}; val losses=rows.size-wins
        val grossWin=rows.filter{it.win&&it.mfe.isFinite()}.sumOf{it.mfe.coerceAtLeast(0.0)}
        val grossLoss=rows.filter{!it.win&&it.mae.isFinite()}.sumOf{kotlin.math.abs(it.mae.coerceAtMost(0.0))}
        val wr=wins.toDouble()/rows.size; val pf=if(grossLoss>1e-6) grossWin/grossLoss else 2.0
        if (wr>=0.15 && pf>=0.5) return@synchronized 1.0
        val cohort=rows.filter{it.lane.equals(lane,true)&&it.tactic.equals(tactic,true)}
        val cohortWr=if(cohort.isEmpty()) 0.0 else cohort.count{it.win}.toDouble()/cohort.size
        if (cohort.size>=5 && cohortWr>=wr+0.15) 0.70 else 0.20
    } }

    private fun persist() { try { val a=org.json.JSONArray(); rows.forEach{r->a.put(org.json.JSONObject().put("lane",r.lane).put("tactic",r.tactic).put("tradeType",r.tradeType).put("setup",r.setup).put("style",r.style).put("variantId",r.variantId).put("win",r.win).put("pnl",r.pnlPct).put("score",r.score).put("liq",r.liq).put("age",r.age).put("velocity",r.velocity).put("pressure",r.pressure).put("policy",r.policy).put("fwd",r.fwd).put("holders",r.holders).put("hold",r.hold).apply{if(r.mae.isFinite())put("mae",r.mae);if(r.mfe.isFinite())put("mfe",r.mfe)}.put("source",r.source))}; LearningPersistence.save(KEY,a.toString()) } catch (_:Throwable) {} }
    fun restore() { try { val a=org.json.JSONArray(LearningPersistence.load(KEY)?:return); synchronized(lock){ rows.clear(); for(i in 0 until a.length()){val j=a.getJSONObject(i); rows.addLast(Row(j.optString("lane"),j.optString("tactic"),j.optString("tradeType"),j.optString("setup"),j.optString("style"),j.optString("variantId"),j.optBoolean("win"),j.optDouble("pnl", Double.NaN),j.optDouble("score"),j.optDouble("liq"),j.optDouble("age"),j.optDouble("velocity"),j.optDouble("pressure"),j.optDouble("policy",.5),j.optDouble("fwd",.5),j.optDouble("holders"),j.optDouble("hold"),j.optDouble("mae",Double.NaN),j.optDouble("mfe",Double.NaN),j.optString("source")))}} } catch (_:Throwable) {} }
    internal fun rowCountForTest() = synchronized(lock) { rows.size }
    internal fun resetForTest(){ synchronized(lock){rows.clear()}; restored.set(true) }
}
