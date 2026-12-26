package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.7868 — the wallet/capacity version a live order size was sealed against.
 *
 * 5.0.7867 live: SEALED_SIZE_EXCEEDS_CURRENT_CAP_7835=44 was the dominant live
 * buy failure while the resolver printed final=0.04272 exec=true. FDG resolved
 * the size from WalletManager.cachedSolBalance() and the SOL price at seal time;
 * liveBuy then recomputed routeAwareSpendCap7842 from its own wallet read and the
 * current price and rejected the immutable size against that new, mutable cap
 * (the route floor lift flips on a one-unit wallet when the share guard or the
 * USD route minimum moves a hair).
 *
 * Authority rule: one final size, sealed with the capacity it was proven
 * against. At execution the sealed size is honoured while that capacity still
 * holds (the wallet still funds it above the reserve, no material wallet or SOL
 * price move). A material change invalidates the intent explicitly
 * (SEALED_INTENT_INVALIDATED_CAPACITY_CHANGED_7868) so the next cycle reseals
 * once on the new snapshot. No size is ever inflated; an unfundable size is
 * still refused.
 */
internal object WalletCapacitySeal7868 {
    data class Seal(val sizeSol: Double, val walletSol: Double, val solUsd: Double, val atMs: Long, val candidateVersion: Long = 0L, val lane: String = "", val attemptId: String = "")

    private const val TTL_MS = 10L * 60_000L
    /** Wallet drop beyond this fraction of the sealed wallet is a material capacity change. */
    internal const val MAX_WALLET_DROP_FRAC = 0.15
    /** SOL/USD move beyond this fraction re-prices the route minimum materially. */
    internal const val MAX_SOL_USD_MOVE_FRAC = 0.07

    private val seals = ConcurrentHashMap<String, Seal>()

    // V5.0.9731 (R031) §EACH_TICKET_KEEPS_ITS_OWN_SEAL — phone, 25 Dec 21:11 (5.0.9729): 2PqvVK's first MOONSHOT ticket died at
    // 30 s and its second, one second later, ended SEALED_SIZE_EXCEEDS_CURRENT_CAP_7835. This book held one seal per COIN:
    // [record] kept the first ticket's while that ticket was on file, so the second was bound to nothing, and an unsealed size
    // is judged against the plain wallet share. A second lane sealing the coin before the first ticket was bound replaced the
    // seal the same way. A seal is now kept per (coin, decision, lane) until its ticket is made, then under that ticket.
    // The size, the reserve, the 15 % wallet-drop and 7 % SOL-price tests are unchanged.
    private val decided9731 = ConcurrentHashMap<String, Seal>()
    private val byTicket9731 = ConcurrentHashMap<String, Seal>()
    private fun decisionKey9731(mint: String, version: Long, lane: String) = "$mint|$version|${lane.trim().uppercase()}"
    private fun trim9731(m: ConcurrentHashMap<String, Seal>, nowMs: Long) {
        if (m.size > 2_000) m.entries.removeIf { nowMs - it.value.atMs > TTL_MS }
    }
    /** The seal ticket [attemptId] was made under, or null. */
    internal fun sealOf9731(mint: String, attemptId: String): Seal? = if (attemptId.isBlank()) null else
        byTicket9731["$mint|$attemptId"] ?: seals[mint]?.takeIf { it.attemptId == attemptId }

    @Synchronized
    fun record(mint: String, sizeSol: Double, walletSol: Double, solUsd: Double, nowMs: Long = System.currentTimeMillis(), candidateVersion: Long = 0L, lane: String = "") {
        if (mint.isBlank() || !sizeSol.isFinite() || sizeSol <= 0.0 || !walletSol.isFinite() || walletSol <= 0.0) return
        decided9731[decisionKey9731(mint, candidateVersion, lane)] = Seal(sizeSol, walletSol, solUsd, nowMs, candidateVersion, lane)   // V5.0.9731
        trim9731(decided9731, nowMs)
        val prior = reservations[mint]
        if (prior != null && prior.attemptId.isNotBlank() && prior.candidateVersion == candidateVersion &&
            prior.lane.equals(lane, true) && nowMs - prior.atMs in 0L..RESERVATION_TTL_MS &&
            ExecutableOpenGate.ticketForAttempt(prior.attemptId)?.attemptId == prior.attemptId) return
        val seal = Seal(sizeSol, walletSol, solUsd, nowMs, candidateVersion, lane)
        seals[mint] = seal
        reservations[mint] = seal
        if (seals.size > 2_000) seals.entries.removeIf { nowMs - it.value.atMs > TTL_MS }
        // V5.0.8153 — the decision's economics are bound to this exact sealed size for the pre-broadcast recheck.
        SizingQuoteRecheck8153.bindSeal8153(mint, sizeSol, nowMs, candidateVersion, lane)  // V5.0.8198 — this lane's own economics
    }

    /**
     * Pure (V5.0.8153): may an execution of [executedSol] spend under the seal of [sealedSol]? Only the exact sealed
     * notional (one lamport of rounding); a larger size is an inflation after the seal and a smaller one is another
     * ticket. [decide] already honours only the exact size; this names the rule for the immutability audit.
     */
    internal fun sealHonours8153(sealedSol: Double, executedSol: Double): Boolean {
        val s = SizingQuoteRecheck8153.lamports8153(sealedSol)
        val e = SizingQuoteRecheck8153.lamports8153(executedSol)
        return s > 0L && e > 0L && kotlin.math.abs(s - e) <= 1L
    }

    // ── V5.0.7868 capital reservation ─────────────────────────────────────
    // 5.0.7868 live: SEALED_INTENT_INVALIDATED_CAPACITY_CHANGED_7868=11 — two
    // candidates each sealed a full executable unit against the same wallet
    // (0.0734 SOL, unit 0.0427), the first spent it, the second was invalidated.
    // A sealed live size now RESERVES its SOL until the buy reaches pending-proof
    // (the swap has left the wallet), fails, or RESERVATION_TTL_MS lapses; the
    // next seal is sized against wallet minus other candidates' reservations.
    internal const val RESERVATION_TTL_MS = 90_000L
    private val reservations = ConcurrentHashMap<String, Seal>()

    /** Pure: SOL reserved by OTHER live seals still inside the TTL. */
    internal fun reservedExcluding(all: Map<String, Pair<Double, Long>>, mint: String, nowMs: Long): Double =
        all.entries.filter { it.key != mint && nowMs - it.value.second <= RESERVATION_TTL_MS }.sumOf { it.value.first }

    /** Wallet SOL this mint may size against: wallet minus other mints' live reservations. */
    fun freeCashFor(mint: String, walletSol: Double, nowMs: Long = System.currentTimeMillis()): Double {
        if (WalletManager.liveBuyBalancePending()) return 0.0
        if (!walletSol.isFinite()) return walletSol
        // Only a candidate with a live sealed BUY intent holds capital.
        reservations.entries.removeIf { (m, v) ->
            nowMs - v.atMs > RESERVATION_TTL_MS ||
                (try { ExecutableOpenGate.activeExecutionIntent6519("LIVE", m, v.candidateVersion) } catch (_: Throwable) { null }) == null
        }
        val reserved = reservedExcluding(reservations.mapValues { it.value.sizeSol to it.value.atMs }, mint, nowMs)
        if (reserved > 0.0) try { PipelineHealthCollector.labelInc("LIVE_CAPITAL_RESERVED_FOR_SEALED_INTENT_7868") } catch (_: Throwable) {}
        return (walletSol - reserved).coerceAtLeast(0.0)
    }

    /** The swap left the wallet (pending proof), or the buy terminated: release. */
    @Synchronized
    fun bindAttempt8198(intent: ExecutableOpenGate.ExecutionIntent) {
        if (intent.mode != "LIVE") return
        // V5.0.9731 — this ticket's own seal, whichever ticket or lane of the coin holds the reservation
        if (intent.attemptId.isNotBlank()) decided9731[decisionKey9731(intent.mint, intent.candidateVersion, intent.canonicalLane)]
            ?.takeIf { sealHonours8153(it.sizeSol, intent.resolvedSize) }?.let {
                byTicket9731["${intent.mint}|${intent.attemptId}"] = it.copy(attemptId = intent.attemptId)
                trim9731(byTicket9731, System.currentTimeMillis())
            }
        val old = reservations[intent.mint] ?: return
        if (old.candidateVersion != intent.candidateVersion ||
            !old.lane.equals(intent.canonicalLane, true) || !sealHonours8153(old.sizeSol, intent.resolvedSize)) return
        if (old.attemptId.isNotBlank() && old.attemptId != intent.attemptId) return
        val bound = old.copy(attemptId = intent.attemptId)
        reservations.replace(intent.mint, old, bound)
        seals.replace(intent.mint, old, bound)
    }

    internal fun owns8198(seal: Seal, attemptId: String, candidateVersion: Long, lane: String): Boolean =
        if (seal.attemptId.isNotBlank()) attemptId.isNotBlank() && seal.attemptId == attemptId
        else candidateVersion > 0L && seal.candidateVersion == candidateVersion &&
            lane.isNotBlank() && seal.lane.equals(lane, true)

    @Synchronized
    fun release(mint: String, attemptId: String = "", candidateVersion: Long = 0L, lane: String = ""): Boolean {
        val old = reservations[mint] ?: return false
        if (!owns8198(old, attemptId, candidateVersion, lane)) return false
        return reservations.remove(mint, old)
    }

    /** Pure: is the capacity at execution materially different from the capacity at seal? */
    internal fun materiallyChanged(seal: Seal, walletNow: Double, solUsdNow: Double): Boolean {
        if (!walletNow.isFinite() || walletNow < seal.walletSol * (1.0 - MAX_WALLET_DROP_FRAC)) return true
        if (seal.solUsd.isFinite() && seal.solUsd > 0.0 && solUsdNow.isFinite() && solUsdNow > 0.0 &&
            kotlin.math.abs(solUsdNow / seal.solUsd - 1.0) > MAX_SOL_USD_MOVE_FRAC) return true
        return false
    }

    /** Pure decision for the live spend boundary (seal may be null). */
    internal fun decide(
        seal: Seal?, sol: Double, walletNow: Double, solUsdNow: Double, reserveSol: Double,
        baseRefusal: String?, nowMs: Long,
    ): String? {
        if (baseRefusal == null) return null
        if (baseRefusal != "SEALED_SIZE_EXCEEDS_CURRENT_CAP_7835" && baseRefusal != "SEALED_SIZE_BELOW_CURRENT_MINIMUM_7835") return baseRefusal
        if (seal == null || nowMs - seal.atMs > TTL_MS || !sealHonours8153(seal.sizeSol, sol)) return baseRefusal
        if (materiallyChanged(seal, walletNow, solUsdNow)) return "SEALED_INTENT_INVALIDATED_CAPACITY_CHANGED_7868"
        if (sol > (walletNow - reserveSol) + 1e-12) return baseRefusal
        return null
    }

    /** The live spend boundary: the sealed size against the capacity it was sealed on. */
    fun executionRefusal(mint: String, sol: Double, walletNow: Double, capNow: Double, minNow: Double, attemptId8198: String): String? {
        if (WalletManager.liveBuyBalancePending()) {
            WalletRecoveryReviews.waiting(mint, tokens = false)
            release(mint, attemptId = attemptId8198)
            return "WALLET_BALANCE_REFRESH_PENDING_DEFER"
        }
        val base = SealedExecutionSize7835.boundsRefusal(sol, capNow, minNow)
        val verdict = decide(
            sealOf9731(mint, attemptId8198), sol, walletNow, WalletManager.lastKnownSolPrice,
            com.lifecyclebot.engine.truth.LiveSpendReserveAuthority7255.RESERVE_SOL, base, System.currentTimeMillis(),
        )
        if (base != null && verdict == null) try {
            PipelineHealthCollector.labelInc("SEALED_SIZE_HONOURED_AT_SEAL_CAPACITY_7868")
            ForensicLogger.lifecycle(
                "SEALED_SIZE_HONOURED_AT_SEAL_CAPACITY_7868",
                "mint=${mint.take(10)} sol=${"%.6f".format(sol)} capNow=${"%.6f".format(capNow)} minNow=${"%.6f".format(minNow)} wallet=${"%.6f".format(walletNow)} wouldHave=$base",
            )
        } catch (_: Throwable) {}
        if (verdict == "SEALED_INTENT_INVALIDATED_CAPACITY_CHANGED_7868") try {
            PipelineHealthCollector.labelInc(verdict)
        } catch (_: Throwable) {}
        if (verdict != null) release(mint, attemptId = attemptId8198)
        return verdict
    }

    /** Route-floor bridge telemetry for the live spend boundary (moved out of liveBuy). */
    fun noteRouteBridge(mint: String, cap: com.lifecyclebot.engine.truth.LiveRiskPolicy7807.RouteAwareSpendCap7842) {
        if (!cap.routeFloorLifted) return
        try {
            PipelineHealthCollector.labelInc("EXEC_ROUTE_MIN_BRIDGED_WALLET_CAP_7842")
            ForensicLogger.lifecycle(
                "EXEC_ROUTE_MIN_BRIDGED_WALLET_CAP_7842",
                "mint=${mint.take(10)} configured=${"%.6f".format(cap.configuredWalletCapSol)} " +
                    "routeMin=${"%.6f".format(cap.routableMinSol)} cap=${"%.6f".format(cap.maxSpendableSol)}",
            )
        } catch (_: Throwable) {}
    }
}
