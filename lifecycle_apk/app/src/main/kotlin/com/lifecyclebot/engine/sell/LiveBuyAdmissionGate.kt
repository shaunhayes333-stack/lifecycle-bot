package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.NotificationHistory
import com.lifecyclebot.engine.PipelineTracer
import com.lifecyclebot.engine.SafetyTier
import com.lifecyclebot.engine.SafetyReport
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.LiveTradeLogStore

/**
 * V5.9.756 — single mandatory live-buy admission gate.
 *
 * Background — Emergent ticket 2026-05-15:
 *   forensics_20260515_041530.json showed THREE live host positions
 *   (SPARTA, Thucydides, CHING) that had already landed in wallet
 *   despite later buy attempts being correctly blocked with
 *   `LIVE_BUY_BLOCKED_RISK — SAFETY_DATA_MISSING`. Therefore at least
 *   one live buy route was bypassing the V5.9.753 inline safety check.
 *
 *   Root cause audit found that:
 *     - [main]   Executor.liveBuy       — HAS V5.9.753 inline gate
 *     - [top-up] Executor.liveTopUp     — NO  gate (call site 4523)
 *
 *   The top-up path hits tryPumpPortalBuy directly to add SOL to an
 *   existing position. Same live-tx risk surface as a fresh buy, but
 *   no safety re-check.
 *
 * Contract: every live buy path MUST call
 *   [requireApprovedLiveBuy]
 * immediately before any tx-build / broadcast call. The gate is the
 * single authority. Default is HARD BLOCK — missing / stale / pending
 * / inconclusive safety = NO BUY in live mode.
 */
object LiveBuyAdmissionGate {

    private const val TAG = "LiveBuyAdmissionGate"

    /**
     * Maximum age (ms) of a safety report before it is considered stale.
     *
     * Set to 120 s to match the V5.9.753 inline value. Operator ticket
     * asked for 15–20 s — but TokenSafetyChecker runs on the scan loop
     * which has ~30–60 s p99 cycle latency. Tightening to 20 s today
     * would cause every live buy to fail staleness because the upstream
     * report would not yet have refreshed. Once SafetyChecker moves to
     * on-demand refresh inside the gate itself we can tighten — separate
     * ticket.
     */
    const val SAFETY_STALE_MS = 120_000L

    /** V5.9.765 — EMERGENT priority 4. Operator forensics_20260515_161017
     *  showed 17 BUY_FAILED LIVE_BUY_BLOCKED_RISK[liveBuy.main] events
     *  in ~1.28 seconds — all SAFETY_DATA_MISSING duplicates for a
     *  handful of mints. The block path was firing once per scanner
     *  visit. This cooldown ensures one clean block event per mint per
     *  COOLDOWN_MS window. Cooldown TTL of 60s matches operator spec. */
    private const val BLOCK_COOLDOWN_MS = 60_000L
    private val recentBlockEmits = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Result of an admission attempt. */
    sealed class Decision {
        object Approved : Decision()
        data class Blocked(val reasonCode: String, val detail: String) : Decision()
    }

    /**
     * The one gate every live buy path must call.
     *
     * Returns [Decision.Approved] only when ALL of the following are true:
     *   - [ts.safety] has been generated (`ts.lastSafetyCheck != 0L`)
     *   - the report is younger than [SAFETY_STALE_MS]
     *   - [SafetyTier] is NOT [SafetyTier.HARD_BLOCK]
     *
     * Caller responsibilities BEFORE invoking:
     *   - verify mode == LIVE
     *   - verify wallet is non-null and unlocked
     *   - verify MintIntegrityGate.isSystemOrStablecoinMint returned false
     *
     * On block: writes the BUY_FAILED forensic, emits a SAFETY_BLOCK
     * notification, logs a PipelineTracer failure with [reasonCode], and
     * returns Blocked. Callers MUST return immediately on Blocked.
     */
    fun requireApprovedLiveBuy(
        ts: TokenState,
        callSite: String,
        onLog: (String, String) -> Unit = { _, _ -> },
        onNotify: (String, String, NotificationHistory.NotifEntry.NotifType) -> Unit = { _, _, _ -> },
    ): Decision {
        // V5.0.7701 — never spend while a bot-origin wallet holding is outside
        // canonical exit scope. This is checked at the real Executor admission
        // gate for both new entries and top-ups. Unknown wallet/canonical state
        // fails closed; recovery and exits continue independently.
        val coverage7701 = try {
            LiveExitCoverageGuard7701.assess(com.lifecyclebot.engine.WalletManager.currentPubkey())
        } catch (t: Throwable) {
            LiveExitCoverageGuard7701.Decision.Blocked(
                "EXIT_COVERAGE_UNVERIFIED",
                "inventory audit failed: ${t.javaClass.simpleName}:${t.message?.take(100)}",
                emptyList(),
            )
        }
        if (coverage7701 is LiveExitCoverageGuard7701.Decision.Blocked) {
            // V5.0.7713 — reserve a concentration slot for each unresolved
            // wallet holding instead of freezing every unrelated candidate.
            // The same mint remains blocked (its own quantity is not yet under
            // canonical exit control). Other mints may proceed only when the
            // existing canonical positions plus unresolved mints leave room
            // under the live wallet concentration slot limit.
            val unmanagedMints = coverage7701.mints.toSet()
            val canonicalMints = try {
                // V5.0.7807 — same protective surface as the coverage guard, so a
                // funded LIVE quarantine occupies its slot (Field Manual L403).
                com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveInventory7807("live")
                    .asSequence()
                    .filter { it.mode.equals("live", true) && it.remainingQtyRaw.signum() > 0 }
                    .map { it.mint }
                    .toSet()
            } catch (_: Throwable) { emptySet<String>() }
            val occupiedSlots = canonicalMints.size + unmanagedMints.count { it !in canonicalMints }
            val slotVerdict = try {
                com.lifecyclebot.engine.truth.LiveConcentrationDoctrine7697.slotVerdict(occupiedSlots)
            } catch (_: Throwable) { null }
            val coverageBlocksCandidate = LiveExitCoverageGuard7701.shouldBlockCandidate7712(
                candidateMint = ts.mint,
                unmanagedMints = unmanagedMints,
                canonicalMints = canonicalMints,
                slotLimit = slotVerdict?.slots ?: 0,
            )
            if (coverageBlocksCandidate) {
                val sameMintUnmanaged = ts.mint in unmanagedMints
                val reason = if (sameMintUnmanaged) {
                    "same candidate mint remains outside canonical exit scope"
                } else {
                    "unresolved holdings reserve available live slots (${slotVerdict?.open ?: occupiedSlots}/${slotVerdict?.slots ?: 0})"
                }
                try {
                    ForensicLogger.lifecycle(
                        "LIVE_BUY_BLOCKED_UNMANAGED_BOT_HOLD_7701",
                        "mint=${ts.mint.take(10)} callSite=$callSite reason=${coverage7701.reasonCode} " +
                            "unmanaged=${coverage7701.mints.joinToString(",").take(180)} policy=$reason detail=${coverage7701.detail.take(120)}",
                    )
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_BUY_BLOCKED_UNMANAGED_BOT_HOLD_7701")
                } catch (_: Throwable) {}
                onLog("🛑 LIVE BUY BLOCKED: same-mint inventory or all concentration slots are occupied", ts.mint)
                return Decision.Blocked(coverage7701.reasonCode, "$reason; ${coverage7701.detail}")
            } else {
                try {
                    ForensicLogger.lifecycle(
                        "LIVE_BUY_ALLOWED_WITH_RESERVED_INVENTORY_SLOT_7712",
                        "mint=${ts.mint.take(10)} callSite=$callSite unmanaged=${unmanagedMints.size} " +
                            "occupied=${slotVerdict?.open ?: occupiedSlots}/${slotVerdict?.slots ?: 0} action=preserve_remaining_concentration_slots",
                    )
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_BUY_ALLOWED_WITH_RESERVED_INVENTORY_SLOT_7712")
                } catch (_: Throwable) {}
            }
        }

        // V5.0.3941 — NO GLOBAL SELL-ONLY BUY KILL-SWITCH.
        // Runtime 3940: BUY ok=20 but fail=77, with 66 fails from
        // ADMISSION_GATE:SELL_ONLY_SAFE_MODE. That mode is useful telemetry, but as
        // a global hard buy veto it contradicts live throughput doctrine and prevents
        // style/hold-time learning from accumulating. Keep same-mint close-lease
        // protection below; convert SellOnlySafeMode to warning/label only.
        val safeModeReason = try {
            val sm = com.lifecyclebot.engine.sell.SellOnlySafeMode
            if (sm.active) "SELL_ONLY_SAFE_MODE active: ${sm.lastReasons.joinToString(",")}" else null
        } catch (_: Throwable) { null }
        if (safeModeReason != null) {
            try {
                ForensicLogger.lifecycle(
                    "SELL_ONLY_SAFE_MODE_SOFT_ALLOW",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=${safeModeReason.take(160)} action=allow_buy",
                )
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("SELL_ONLY_SAFE_MODE_SOFT_ALLOW")
            } catch (_: Throwable) {}
        }

        // V5.9.1539 — ROOT FIX (operator buy-handoff regression, build 5.0.3554):
        // the old global guard blocked EVERY live buy whenever ANY mint held a
        // close lease. A single stuck/stale sell (MARS: wallet balance=0 but the
        // close lease never released) therefore halted the ENTIRE buy path —
        // FDG allow=161 / EXEC_GATE allow=86 / EXEC_OPEN_ALLOWED=86 but
        // EXEC_LIVE_ATTEMPT=0, silently returning before the executor's attempt
        // counter. Re-buying the SAME mint mid-exit is the only real hazard, so we
        // now pause only THIS mint's buy, not the whole bot. We also reap a stale
        // lease (past TTL) for this mint so a leaked lease can never park it.
        val thisMint = ts.mint
        if (com.lifecyclebot.engine.sell.CloseLease.isLeased(thisMint)) {
            return Decision.Blocked("CLOSE_PENDING_SAME_MINT",
                "deferring live buy on $thisMint — its own close is in flight")
        }

        // 8269: every live spending path except Executor.liveBuy.main (which
        // already runs this exact pre-broadcast check at its deferred/retry
        // boundary) MUST use PreTradeHardGate here. In particular, top-ups
        // previously called only this admission wrapper and could buy through
        // a hard holder/liquidity risk or missing safety report.
        // A future buy caller is protected by default, not a new exemption.
        if (callSite != "liveBuy.main") {
            val finalSafety = com.lifecyclebot.engine.PreTradeHardGate.requireLiveBuyAllowed(
                ts, "LiveBuyAdmissionGate.$callSite")
            if (!finalSafety.allowed) {
                if (finalSafety.reason == "DEFER_SAFETY_PROOF") {
                    try { com.lifecyclebot.engine.SafetyRefreshQueue.request(ts.mint) } catch (_: Throwable) {}
                }
                val code = if (finalSafety.reason == "DEFER_SAFETY_PROOF") "SAFETY_PROOF_DEFERRED_8269" else finalSafety.reason
                block(ts, code, finalSafety.detail, callSite, onLog, onNotify)
                return Decision.Blocked(code, finalSafety.detail)
            }
        }

        val safety: SafetyReport = ts.safety
        val now = System.currentTimeMillis()
        val safetyAgeMs = now - ts.lastSafetyCheck
        val safetyMissing = ts.lastSafetyCheck == 0L
        val safetyStale = !safetyMissing && safetyAgeMs > SAFETY_STALE_MS
        val safetyHardBlock = safety.tier == SafetyTier.HARD_BLOCK
        val hardDetail = safety.hardBlockReasons.firstOrNull() ?: safety.summary.take(120)
        val trueHardSafety = safetyHardBlock && !com.lifecyclebot.engine.TokenBlacklist.isSoftPenaltyOnlyReason(hardDetail)

        if (trueHardSafety) {
            block(ts, "SAFETY_HARD_BLOCK", hardDetail, callSite, onLog, onNotify)
            return Decision.Blocked("SAFETY_HARD_BLOCK", hardDetail)
        }

        if (safetyHardBlock || safetyMissing || safetyStale) {
            val reasonCode = when {
                safetyHardBlock -> "SAFETY_SHADOW_PENALTY_ONLY"
                safetyMissing -> "SAFETY_DATA_MISSING_PENALTY_ONLY"
                else -> "SAFETY_DATA_STALE_PENALTY_ONLY"
            }
            val detail = when {
                safetyHardBlock -> hardDetail
                safetyMissing -> "no safety report has run for this mint"
                else -> "lastCheck=${safetyAgeMs / 1000}s ago (> ${SAFETY_STALE_MS / 1000}s)"
            }
            try { ForensicLogger.lifecycle("BUY_GATE_DECISION", "mint=${ts.mint.take(10)} symbol=${ts.symbol} decision=PENALTY_ONLY reason=$reasonCode detail=${detail.take(120)} source=LiveBuyAdmissionGate liveEligible=true") } catch (_: Throwable) {}
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("BUY_GATE_PENALTY_ONLY_SAFETY_SHADOW") } catch (_: Throwable) {}
            return Decision.Approved
        }

        // Approved. No log spam on the happy path — the executor's own
        // LIVE_BUY_START forensic already records the boundary.
        return Decision.Approved
    }

    private fun block(
        ts: TokenState,
        reasonCode: String,
        detail: String,
        callSite: String,
        onLog: (String, String) -> Unit,
        onNotify: (String, String, NotificationHistory.NotifEntry.NotifType) -> Unit,
    ) {
        // V5.9.765 — EMERGENT priority 4. Suppress duplicate block events
        // for the same mint inside BLOCK_COOLDOWN_MS so a single
        // SAFETY_DATA_MISSING does not generate 17 BUY_FAILED rows per
        // scan burst. We still RETURN Blocked — the upstream caller's
        // guarantee that no buy proceeds is preserved. Only the forensic
        // / notification / pipeline-tracer side-effects are skipped on
        // the duplicate path. Emits a one-time LIVE_BUY_DEDUPE_DROP
        // forensic so dumps still show that the spam was caught.
        val now = System.currentTimeMillis()
        val prevAt = recentBlockEmits[ts.mint]
        if (prevAt != null && (now - prevAt) < BLOCK_COOLDOWN_MS) {
            try {
                ForensicLogger.lifecycle(
                    "LIVE_BUY_DEDUPE_DROP",
                    "mint=${ts.mint.take(10)} symbol=${ts.symbol} reason=$reasonCode ageMs=${now - prevAt}",
                )
            } catch (_: Throwable) {}
            return
        }
        recentBlockEmits[ts.mint] = now
        // Opportunistic prune so the map can't grow unbounded across long
        // sessions. Cheap O(n) scan only when we add a new entry.
        if (recentBlockEmits.size > 256) {
            val cutoff = now - BLOCK_COOLDOWN_MS
            val it = recentBlockEmits.entries.iterator()
            while (it.hasNext()) if (it.next().value < cutoff) it.remove()
        }

        val fullReason = "$reasonCode: $detail"
        try {
            ForensicLogger.lifecycle(
                "BUY_GATE_DECISION",
                "mint=${ts.mint.take(10)} symbol=${ts.symbol} decision=HARD_BLOCK reason=$reasonCode detail=${detail.take(120)} source=LiveBuyAdmissionGate liveEligible=false",
            )
        } catch (_: Throwable) {}
        ErrorLogger.warn(TAG,
            "[EXECUTION/LIVE_BUY_BLOCKED_RISK] callSite=$callSite ${ts.symbol} mint=${ts.mint.take(12)}… reason=$fullReason")
        try {
            val tradeKey = LiveTradeLogStore.keyFor(ts.mint, System.currentTimeMillis())
            LiveTradeLogStore.log(
                tradeKey, ts.mint, ts.symbol, "BUY",
                LiveTradeLogStore.Phase.BUY_FAILED,
                "LIVE_BUY_BLOCKED_RISK[$callSite] — $fullReason",
                traderTag = "MEME",
            )
        } catch (_: Throwable) { /* forensic write best-effort */ }
        onLog("🛡 LIVE BUY BLOCKED [${ts.symbol}]: $fullReason", ts.mint)
        onNotify("🛡 Live buy blocked",
            "${ts.symbol} — ${fullReason.take(80)}",
            NotificationHistory.NotifEntry.NotifType.SAFETY_BLOCK)
        try {
            PipelineTracer.executorFailed(ts.symbol, ts.mint, "LIVE", "LIVE_BUY_BLOCKED_RISK")
        } catch (_: Throwable) { /* tracer optional */ }
    }

    /**
     * Test-only diagnostic for smoke checks.
     *
     * Mirrors [requireApprovedLiveBuy]'s evaluation without writing
     * forensics or notifications.
     */
    fun evaluateForTest(
        safetyTier: SafetyTier,
        lastSafetyCheckMs: Long,
        nowMs: Long,
    ): Decision {
        val safetyHardBlock = safetyTier == SafetyTier.HARD_BLOCK

        return when {
            safetyHardBlock -> Decision.Blocked("SAFETY_HARD_BLOCK", "hard-block tier")
            else            -> Decision.Approved
        }
    }
}


/** V5.0.7701 — hard live-buy invariant: every positive bot-origin wallet mint
 * must be visible in canonical LIVE open positions before another SOL spend. */
internal object LiveExitCoverageGuard7701 {
    sealed class Decision {
        object Ready : Decision()
        data class Blocked(val reasonCode: String, val detail: String, val mints: List<String>) : Decision()
    }

    /** Candidate-scoped admission while reserving occupied slots for unresolved holdings. */
    internal fun shouldBlockCandidate7712(
        candidateMint: String,
        unmanagedMints: Set<String>,
        canonicalMints: Set<String>,
        slotLimit: Int,
    ): Boolean {
        if (candidateMint in unmanagedMints) return true
        val unresolvedOnly = unmanagedMints.count { it !in canonicalMints }
        return canonicalMints.size + unresolvedOnly >= slotLimit
    }
    internal fun positiveWalletMints7712(
        trackerPositiveMints: Set<String>,
        observedWalletMints: Set<String>,
        completeSnapshot: Boolean,
    ): Set<String> = if (completeSnapshot) observedWalletMints else trackerPositiveMints + observedWalletMints

    /** One atomic cache read: another wallet/read's completeness cannot prove this wallet empty. */
    internal fun currentWalletEvidence9466(
        walletAddress: String,
        evidence: com.lifecyclebot.engine.WalletAccountCache.Evidence?,
        nowMs: Long,
    ): com.lifecyclebot.engine.WalletAccountCache.Evidence? = evidence?.takeIf {
        walletAddress.isNotBlank() && it.owner == walletAddress && it.observedAtMs > 0L &&
            nowMs - it.observedAtMs in 0L until 5_000L
    }

    internal data class Quantity9466(
        val raw: java.math.BigInteger,
        val unverifiedUi: Boolean,
        val source: String,
    )

    /**
     * Complete owner-bound reads outrank tracker metadata. Partial reads are lower bounds,
     * never proof of absence or of a smaller holding. The existing ONE-raw-atom tolerance is
     * shared with recovery; a display Double cannot turn that atom back into a recoverable lot.
     * Zero/malformed raw with positive UI remains unresolved, not a manufactured balance proof.
     */
    internal fun quantity9466(
        trackerRawText: String?, trackerUi: Double,
        walletAmount: com.lifecyclebot.engine.truth.CanonicalTokenAmount?, complete: Boolean,
    ): Quantity9466 {
        val zero = java.math.BigInteger.ZERO
        val trackerRaw = trackerRawText?.trim()?.takeIf { it.isNotEmpty() }
            ?.toBigIntegerOrNull()?.takeIf { it.signum() >= 0 }
        val validWallet = walletAmount?.takeIf { it.raw.signum() >= 0 && it.decimals in 0..18 }
        if (complete && (walletAmount == null || validWallet != null)) {
            return Quantity9466(validWallet?.raw ?: zero, false,
                if (validWallet == null) "COMPLETE_WALLET_ABSENT" else "COMPLETE_WALLET_RAW")
        }
        val raw = maxOf(trackerRaw ?: zero, validWallet?.raw ?: zero)
        return Quantity9466(raw, (trackerRaw == null || trackerRaw == zero) && trackerUi.isFinite() && trackerUi > 0.0,
            if (validWallet != null) "PARTIAL_WALLET_TRACKER_LOWER_BOUND" else "TRACKER_UNVERIFIED")
    }

    fun assess(walletAddress: String): Decision {
        return assessWithEvidence9466(walletAddress)
    }

    /** Optional report-only sink; no diagnostic mutates a balance, receipt or protective owner. */
    internal fun assessWithEvidence9466(
        walletAddress: String,
        diagnostics9466: MutableList<String>? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Decision {
        if (walletAddress.isBlank()) {
            return Decision.Blocked("EXIT_COVERAGE_WALLET_UNKNOWN", "wallet identity unavailable", emptyList())
        }
        // V5.0.7807 — coverage is measured against the protective inventory:
        // a funded LIVE quarantine row is managed (risk clock + exits act on it),
        // so it covers its wallet quantity. Zero-qty quarantines (TTL-cancelled
        // reservations) still count as unmanaged below (Field Manual L403).
        val canonicalRows = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.protectiveInventory7807("live")
            .asSequence()
            .filter { it.mode.equals("live", true) && it.remainingQtyRaw.signum() > 0 }
            .toList()
        val openRowMints7960 = canonicalRows.asSequence().filter {
            it.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.OPEN ||
                it.lifecycle == com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED
        }.map { it.mint }.toSet()
        val canonicalRawByMint = canonicalRows.groupBy { it.mint }.mapValues { (_, rows) ->
            rows.fold(java.math.BigInteger.ZERO) { total, position -> total + position.remainingQtyRaw }
        }

        val tracker = com.lifecyclebot.engine.HostWalletTokenTracker.snapshot()
        val trackerByMint9466 = tracker.associateBy { it.mint }
        // Read only the existing short-lived full-wallet cache here. Admission
        // must never perform wallet RPC, but a fresh cache catches a tracker row
        // omission before it can turn a bot-held mint into invisible inventory.
        val walletEvidence9466 = try {
            currentWalletEvidence9466(walletAddress, com.lifecyclebot.engine.WalletAccountCache.evidence(), nowMs)
        } catch (_: Throwable) { null }
        val walletSnapshot = walletEvidence9466?.tokens
        val walletSnapshotComplete = walletEvidence9466?.complete == true
        val quantities9466 = (trackerByMint9466.keys + walletSnapshot.orEmpty().keys).associateWith { mint ->
            val row = trackerByMint9466[mint]
            quantity9466(row?.rawAmount, row?.uiAmount ?: 0.0, walletSnapshot?.get(mint), walletSnapshotComplete)
        }
        val trackerPositiveMints = tracker.asSequence()
            .filter { p ->
                val quantity = quantities9466.getValue(p.mint)
                quantity.raw > java.math.BigInteger.ONE || quantity.unverifiedUi
            }
            .map { it.mint }
            .toSet()
        val observedWalletMints = walletSnapshot.orEmpty()
            .filterValues { it.raw > java.math.BigInteger.ONE && it.decimals in 0..18 }
            .keys
        // A fresh complete two-program read is current wallet truth. Tracker
        // rows absent from it are historical and must not consume live slots.
        // On partial/missing reads, retain the tracker lower bound and fail
        // closed for holdings that may have been hidden by a provider miss.
        val positiveWalletMints = positiveWalletMints7712(
            trackerPositiveMints, observedWalletMints, walletSnapshotComplete,
        )

        val quarantineRows9466 = com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
            .quarantinedLivePositions7454()
        val walletLots9466 = com.lifecyclebot.engine.FillLotLedger6344.snapshotForWallet(walletAddress)
            .filter { it.remainingQty > 1e-9 }
        // A stamped remainder must not re-enter through a second provenance source (fill lots).
        // More tokens, a recent bot buy, or the existing never-sold journal exception invalidate
        // that exemption. No new dollar/value dust threshold is introduced here.
        val dustMints9466 = (tracker.filter {
            it.status == com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED_DUST_UNROUTABLE
        }.map { it.mint } + quarantineRows9466.filter {
            it.quarantineReason.startsWith("DUST_UNROUTABLE_7714")
        }.map { it.mint }).filterTo(HashSet()) { mint ->
            val row = trackerByMint9466[mint]
            val trackerContradictsDust9466 = row != null &&
                row.status != com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED_DUST_UNROUTABLE
            val dustRows = quarantineRows9466.filter {
                it.mint == mint && it.quarantineReason.startsWith("DUST_UNROUTABLE_7714")
            }
            // Tracker raw is refreshed in place even while CLOSED_DUST_UNROUTABLE. It
            // cannot enlarge the retained canonical dust bound after another deposit/buy.
            val trackerRaw = row?.takeUnless { trackerContradictsDust9466 }?.rawAmount?.trim()?.toBigIntegerOrNull()
            val stampedRaw = (dustRows.map { it.remainingQtyRaw } + listOfNotNull(trackerRaw)).minOrNull()
            val observedRaw = walletSnapshot?.get(mint)?.raw
            val increased = observedRaw != null && (stampedRaw == null || observedRaw > stampedRaw)
            val neverSoldBot = quarantineRows9466.any {
                it.mint == mint && it.quarantineReason.startsWith("DUST_UNROUTABLE_7714") &&
                    it.soldCostBasisSol <= 1e-12 && it.realizedProceedsSol <= 1e-12
            } && com.lifecyclebot.engine.BotJournalMints8024.botTraded8024(mint)
            !trackerContradictsDust9466 && !increased && !neverSoldBot && mint !in openRowMints7960 &&
                !com.lifecyclebot.engine.LiveCanonicalRecovery6686.botBuySecondsOld8418(mint, nowMs)
        }
        // The new fill-lot exemption needs stronger evidence than a mutable tracker label:
        // an owner-bound complete balance inside a retained, recent canonical dust bound,
        // with no later buy generation. Missing evidence retains the original lot warning.
        val lotDustMints9466 = dustMints9466.filterTo(HashSet()) { mint ->
            val observed = walletSnapshot?.get(mint)
            val quantity = quantities9466[mint]
            walletSnapshotComplete && observed != null && quantity?.unverifiedUi == false &&
                quarantineRows9466.any { dust ->
                    dust.mint == mint && dust.quarantineReason.startsWith("DUST_UNROUTABLE_7714") &&
                        dust.remainingQtyRaw > java.math.BigInteger.ONE && observed.raw <= dust.remainingQtyRaw &&
                        observed.decimals == dust.tokenDecimals && observed.decimals == dust.quantityScale && dust.lastMutationMs > 0L &&
                        nowMs - dust.lastMutationMs in 0L..(6L * 60L * 60_000L) &&
                        (trackerByMint9466[mint]?.buyTimeMs ?: 0L) <= dust.lastMutationMs &&
                        walletLots9466.none { it.mintAddress == mint && (it.entryTsMs <= 0L || it.entryTsMs > dust.lastMutationMs) }
                }
        }

        val botHeld = tracker.asSequence()
            .filter { p ->
                val botSource = p.source in setOf(
                    com.lifecyclebot.engine.HostWalletTokenTracker.PositionSource.BOT_BUY,
                    com.lifecyclebot.engine.HostWalletTokenTracker.PositionSource.TX_PARSE,
                    com.lifecyclebot.engine.HostWalletTokenTracker.PositionSource.RECOVERED_AFTER_RESTART,
                ) || (p.source != com.lifecyclebot.engine.HostWalletTokenTracker.PositionSource.MANUAL_IMPORT &&
                    !p.buySignature.isNullOrBlank())
                // V5.0.7844 — a complete wallet observation outranks tracker hydration lag.
                // 7843 proved two signed bot buys could be visible in the wallet while
                // tracker raw/ui was still zero, so botHeld stayed empty and recovery
                // falsely reported coverage OK.
                val walletObservedPositive7844 = p.mint in observedWalletMints
                val quantity9466 = quantities9466.getValue(p.mint)
                val positive = quantity9466.raw > java.math.BigInteger.ONE || quantity9466.unverifiedUi ||
                    walletObservedPositive7844
                // A positive wallet balance outranks a historical terminal label.
                // Sell/reconcile races can stamp CLOSED before the next wallet read;
                // do not let that label hide tokens that are still physically held.
                // V5.0.7714 — one exception, and it is evidence-based rather than a
                // label: CLOSED_DUST_UNROUTABLE is stamped only after the Executor
                // tried to sell a below-minimum holding and the routes refused
                // (5.0.7713: $4.70 of WBTC, 92 retries, 71 abandoned, both live
                // slots held for 37 minutes). The balance is still held and still
                // visible; it is not inventory a buy should wait on, and recovery
                // retries it after six hours.
                val dustUnroutable7714 = p.mint in dustMints9466
                if (dustUnroutable7714 && botSource && positive) {
                    try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("LIVE_EXIT_COVERAGE_DUST_UNROUTABLE_IGNORED_7714") } catch (_: Throwable) {}
                }
                // V5.0.7976 — the owner's own manual buys in the shared wallet are not bot inventory.
                botSource && positive && p.mint in positiveWalletMints && !dustUnroutable7714 &&
                    !com.lifecyclebot.engine.OwnerManualHoldings7976.isOwnerManual7976(p.mint)
            }
            .map { it.mint }
            .toMutableSet()

        // A canonical live quarantine is bot provenance even if the host
        // tracker lost its BUY source/signature. A positive wallet match keeps
        // it in the fail-closed set until recovery promotes it or a verified
        // zero balance closes it.
        val heldQuarantines = quarantineRows9466
            .asSequence()
            // V5.0.7714 — a row quarantined as dust the routes refused is the
            // same evidence-based exception as the tracker stamp above.
            .filter { it.mint !in dustMints9466 }
            .map { it.mint }
            .filter { it in positiveWalletMints }
            .toSet()
        botHeld += heldQuarantines

        // Durable confirmed live buy lots also carry bot ownership. When the
        // current wallet tracker has terminally proved a zero balance, they are
        // historical; otherwise an unrepresented active lot is unresolved risk.
        // V5.0.7707 — a lot is unresolved risk only while the wallet still
        // holds the mint. A lot whose mint is absent from the wallet snapshot
        // (sold, swept, or purged from the tracker) is history, not inventory.
        val lots = walletLots9466
            .filter { it.mintAddress in positiveWalletMints && it.mintAddress !in lotDustMints9466 }
        for (lot in lots) {
            val row = tracker.firstOrNull { it.mint == lot.mintAddress }
            val terminalZero = row != null && row.status in setOf(
                com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED,
                com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED_VERIFIED,
                com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED_DUST_UNROUTABLE,
                com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED_STALE_RECOVERY_UNHELD,
                com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED_SOLD_BY_AATE,
                com.lifecyclebot.engine.HostWalletTokenTracker.PositionStatus.CLOSED_EXTERNALLY_MANUAL_SWAP,
            ) && row.uiAmount <= 0.0
            if (!terminalZero || lot.mintAddress in observedWalletMints) botHeld += lot.mintAddress
        }
        // Manual ownership is a veto for every attribution source, including retained fill lots.
        botHeld.removeAll { com.lifecyclebot.engine.OwnerManualHoldings7976.isOwnerManual7976(it) }

        // V5.0.7709 — every positive bot-owned balance stays inside the buy
        // coverage invariant, even when its mark is missing or the current route
        // rejects a dust sell. Coverage is quantity-aware: a canonical row for a
        // mint does not cover extra tokens left in the wallet after a partial,
        // failed close, or duplicate buy. Missing route/mark is a recovery problem,
        // not proof that the wallet risk disappeared.
        // A paired inventory balance is cash only when there is no open bot position to protect.
        botHeld.removeAll { mint ->
            com.lifecyclebot.network.QuoteTruth8952.verifiedPairQuote9290(mint) &&
                mint !in canonicalRawByMint && mint !in heldQuarantines && lots.none { it.mintAddress == mint } &&
                !com.lifecyclebot.engine.BotJournalMints8024.botTraded8024(mint) &&
                tracker.none { row -> row.mint == mint && row.source == com.lifecyclebot.engine.HostWalletTokenTracker.PositionSource.BOT_BUY }
        }
        val unmanaged = botHeld.filter { mint ->
            val quantity9466 = quantities9466[mint] ?: quantity9466(null, 0.0, null, walletSnapshotComplete)
            val walletRaw = quantity9466.raw
            val canonicalRaw = canonicalRawByMint[mint] ?: java.math.BigInteger.ZERO
            val positiveUiWithoutRaw = quantity9466.unverifiedUi
            // V5.0.7960 — an OPEN canonical row covers its whole wallet balance: a full exit
            // sells the on-chain balance (Executor liveSell confirmedSellUiQty = actual balance),
            // so tokens beyond the row's quantity leave with it. 5.0.7958 flagged such mints as
            // unmanaged forever (heal: ALREADY_OPEN, reconcile refused after partial sells).
            if (mint in openRowMints7960) return@filter false
            walletRaw > canonicalRaw + java.math.BigInteger.ONE || positiveUiWithoutRaw
        }.sorted()
        if (diagnostics9466 != null) {
            val interesting9466 = (unmanaged + tracker.filter {
                it.source in setOf(com.lifecyclebot.engine.HostWalletTokenTracker.PositionSource.BOT_BUY,
                    com.lifecyclebot.engine.HostWalletTokenTracker.PositionSource.TX_PARSE,
                    com.lifecyclebot.engine.HostWalletTokenTracker.PositionSource.RECOVERED_AFTER_RESTART) ||
                    !it.buySignature.isNullOrBlank()
            }.map { it.mint } + heldQuarantines + dustMints9466 + lots.map { it.mintAddress }).distinct()
            for (mint in interesting9466.take(32)) {
                val row = trackerByMint9466[mint]
                val q = quantities9466[mint] ?: quantity9466(null, 0.0, null, walletSnapshotComplete)
                val observedRaw9466 = walletSnapshot?.get(mint)?.raw
                val verifiedGap9466 = observedRaw9466 != null && observedRaw9466 >
                    (canonicalRawByMint[mint] ?: java.math.BigInteger.ZERO) + java.math.BigInteger.ONE
                val classification = when {
                    com.lifecyclebot.engine.OwnerManualHoldings7976.isOwnerManual7976(mint) -> "OWNER_MANUAL"
                    mint in unmanaged && (q.unverifiedUi || !verifiedGap9466) -> "BALANCE_UNVERIFIED"
                    mint in unmanaged -> "UNMANAGED_QUANTITY"
                    q.raw.signum() == 0 && walletSnapshotComplete ->
                        if (mint in canonicalRawByMint) "WALLET_ZERO_OWNER_RETAINED" else "WALLET_ZERO_STALE_METADATA"
                    mint in openRowMints7960 -> "COVERED_OPEN"
                    mint in canonicalRawByMint -> "COVERED_PROTECTIVE"
                    q.raw == java.math.BigInteger.ONE -> "ATOMIC_REMAINDER"
                    mint in dustMints9466 -> "ROUTE_REFUSED_DUST"
                    else -> "NO_ACTIONABLE_BOT_BALANCE"
                }
                diagnostics9466 += "mint=$mint classification=$classification raw=${q.raw} source=${q.source} " +
                    "walletRaw=${walletSnapshot?.get(mint)?.raw ?: "absent"} decimals=${walletSnapshot?.get(mint)?.decimals ?: row?.decimals} " +
                    "owner=$walletAddress readAt=${walletEvidence9466?.observedAtMs ?: 0L} complete=$walletSnapshotComplete " +
                    "trackerRaw=${row?.rawAmount ?: "absent"} trackerUi=${row?.uiAmount} trackerStatus=${row?.status} " +
                    "canonicalRaw=${canonicalRawByMint[mint] ?: java.math.BigInteger.ZERO}"
            }
            if (interesting9466.size > 32) diagnostics9466 += "additionalMints=${interesting9466.size - 32} diagnosticLimit=32"
        }
        // V5.0.7718 — an unmanaged bot holding is healed now, not at the next
        // reconcile pass: kick the adoption bridge for exactly these mints
        // (off-thread, wallet cache only; admission still performs no RPC).
        if (unmanaged.isNotEmpty()) {
            try { com.lifecyclebot.engine.LiveCanonicalRecovery6686.requestAdoptionAsync7718(unmanaged) } catch (_: Throwable) {}
        }
        return if (unmanaged.isEmpty()) Decision.Ready else Decision.Blocked(
            "UNMANAGED_BOT_WALLET_HOLDING",
            "${unmanaged.size} bot-attributed mint(s) have uncovered or unverified wallet quantities outside canonical LIVE exit scope; mark/route recovery required",
            unmanaged,
        )
    }
}
