package com.lifecyclebot.engine

import org.json.JSONObject
import java.util.Locale

/**
 * LP ownership is a spending proof, independent from whether a quote can route.
 * Keep the provider's named finding and each pool's observation: neither a
 * positive score nor a locked side pool can erase an unlocked primary pool.
 */
object LiquidityOwnership8522 {
    private const val MIN_LOCKED_PCT = 70.0 // Existing TokenSafetyChecker live policy.
    private const val FRESH_MS = 120_000L

    data class Pool(
        val address: String,
        val marketType: String,
        val lockedPct: Double,
        val depthUsd: Double,
    ) {
        val isCurve: Boolean get() = marketType.equals("pump_fun", ignoreCase = true)
    }

    data class Evidence(
        val mint: String = "",
        val pools: List<Pool> = emptyList(),
        val explicitUnlocked: Boolean = false,
        val riskInventoryComplete: Boolean = false,
    )

    enum class Status { PROVEN, PENDING, BLOCKED }
    data class Result(val status: Status, val reason: String, val detail: String)

    /** Pure (V5.0.8937): the lock a pool counts at — the provider's [providerPct], or its own accounts' proven [chainPct] when higher. */
    fun lockedAt8937(providerPct: Double, chainPct: Double?): Double =
        if (chainPct != null && chainPct.isFinite() && chainPct in MIN_LOCKED_PCT..100.0 && chainPct > providerPct) chainPct else providerPct

    /** Pure (V5.0.8937): is every ordinary pool with depth among [pools] [proven] from its own accounts (and is there one)? */
    fun allDepthPoolsProven8937(pools: List<Pool>, proven: (Pool) -> Boolean): Boolean =
        pools.filter { !it.isCurve && it.depthUsd > 0.0 }.let { d -> d.isNotEmpty() && d.all(proven) }

    /** Account-origin reserve read, bounded by the existing 30-second execution window. */
    fun activeCurveVerified(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val real = try { com.lifecyclebot.engine.truth.CurveReserves7951.accountObservation8522(mint, nowMs)?.realSol }
            catch (_: Throwable) { null }
        // V5.0.9010 — the amount in the curve is a selection rule, not a custody fact: a live armed launch fire answers it
        return com.lifecyclebot.engine.truth.LearntBars9515.curveOk9515(real,   // V5.0.9515 — the bar follows the stake
            com.lifecyclebot.engine.truth.OnChainDepth8038.amountAnswered9260(mint, nowMs, real))   // V5.0.9260 — or an open curve trading now
    }

    /**
     * V5.0.9007 §A_PUMP_FUN_COIN_HAS_NO_LP_TO_PULL — owner, 25 Nov 18:45: "all pumpfun coins have locked liq. unless mayhem
     * mode. all tokens ending in pump have locked liq." On its curve a pump.fun coin's liquidity is in the program's custody;
     * at migration the pool's LP is burned. The suffix alone is not the proof (four characters can be ground on any mint):
     * the proof is the pump.fun program trading it now. A curve reading at most 30 s old that came from the program's own
     * trade / create stream (PumpPortal, the Helius program tape) — not only an account read — shows the curve exists and is
     * live under that program. Until now only an account read inside 30 s counted ([activeCurveVerified]), so a launch
     * seconds old, whose curve had been seen trading but not yet read by RPC, answered LP-proof PENDING and was passed over
     * while it waited. Not for a graduated coin, a curve under [LaneAgeLiquidityTruth8140.CURVE_EXIT_MIN_REAL_SOL_8319]
     * real SOL, or a Mayhem coin (chain supply in the Mayhem band; MayhemMode7943 also refuses those on its own).
     */
    fun pumpCurveByStream9007(mint: String, nowMs: Long = System.currentTimeMillis(), maxAgeMs: Long = 30_000L): Boolean {
        val real = try { com.lifecyclebot.engine.truth.CurveReserves7951.freshRealSol9007(mint, nowMs, maxAgeMs) } catch (_: Throwable) { null } ?: return false
        if (!com.lifecyclebot.engine.truth.LearntBars9515.curveOk9515(real,   // V5.0.9515 — the bar follows the stake
                com.lifecyclebot.engine.truth.OnChainDepth8038.amountAnswered9260(mint, nowMs, real))) return false   // V5.0.9010; V5.0.9260 — or an open curve trading now
        val supply = try { com.lifecyclebot.engine.truth.OnChainSupplyAuthority7075.supplyOf7075(mint) } catch (_: Throwable) { 0.0 }
        return !(supply > 0.0 && MayhemMode7943.mayhemSupply(supply))
    }

    /**
     * V5.0.9021 §CUSTODY_DOES_NOT_EXPIRE_IN_THIRTY_SECONDS — owner, 26 Nov 00:55: "they have to get buys thru". 5.0.9020,
     * LIVE, 8.6 min: the final gate allowed 0 of 137 meme candidates; criticalProofPending9010 counted
     * LP_OWNERSHIP_PROOF_PENDING_8522=344 and the last wait read "curve label lacks current active-curve proof". 9007 proved
     * a pump.fun curve only from a reading at most 30 s old, so a curve that had not traded for half a minute lost its LP
     * proof on every pass. Whose custody the liquidity is in is a fact of the pump.fun program, not of the last 30 seconds:
     * a curve the program was seen trading (or that was read from its account) stays in the program's custody until it
     * graduates, and at graduation its pool's LP is burned (the owner's rule, 25 Nov: every "pump" mint has locked
     * liquidity unless Mayhem). The LP proof now holds for [PUMP_CUSTODY_MAX_AGE_MS_9021] after the last such reading —
     * same exclusions (graduated, under the exit floor at that reading, Mayhem supply, never seen). Only the LP question:
     * the curve's exit depth, the price and the send itself still need the fresh reading ([activeCurve8881] unchanged),
     * and the door asks the chain for it at once (PreTradeHardGate).
     */
    const val PUMP_CUSTODY_MAX_AGE_MS_9021 = 6L * 60L * 60_000L

    /** (in the pump.fun program's custody, the curve's address) for the LP rule; never for a [migrated] coin. */
    fun pumpCurveCustody9021(mint: String, migrated: Boolean, nowMs: Long = System.currentTimeMillis()): Pair<Boolean, String> {
        if (migrated || !pumpCurveByStream9007(mint, nowMs, PUMP_CUSTODY_MAX_AGE_MS_9021)) return false to ""
        try { PipelineHealthCollector.labelInc("PUMP_CURVE_CUSTODY_KNOWN_9021") } catch (_: Throwable) {}
        return true to (try { com.lifecyclebot.network.PumpCurveKeys7269.canonicalCurveKey7392(mint).orEmpty() } catch (_: Throwable) { "" })
    }

    /** V5.0.9007 — [mint]'s pump.fun curve is live: by a fresh account read, or by the program's own stream. */
    fun pumpCurveLive9007(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (activeCurveVerified(mint, nowMs)) return true
        if (!pumpCurveByStream9007(mint, nowMs)) return false
        try { PipelineHealthCollector.labelInc("PUMP_CURVE_PROVEN_BY_PROGRAM_STREAM_9007") } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.8881 — (active, address) of the bonding curve holding [mint]'s liquidity in program custody, for the LP rule: a
     * pump.fun curve by its fresh account read ([activeCurveVerified], unchanged), else a Meteora DBC / Raydium LaunchLab curve
     * proven from its own account and vault (truth.CurveCustody8881). Never active for a [migrated] coin.
     */
    fun activeCurve8881(mint: String, migrated: Boolean, nowMs: Long = System.currentTimeMillis()): Pair<Boolean, String> {
        if (migrated) return false to ""
        if (pumpCurveLive9007(mint, nowMs))
            return true to (try { com.lifecyclebot.network.PumpCurveKeys7269.canonicalCurveKey7392(mint).orEmpty() } catch (_: Throwable) { "" })
        val c = try { com.lifecyclebot.engine.truth.CurveCustody8881.custody8881(mint, nowMs) } catch (_: Throwable) { null }
        return if (c != null) true to c.pool else false to ""
    }

    /** Pure parsing. A response for another mint never contributes safety evidence. */
    fun parse(report: JSONObject?, requestedMint: String): Evidence {
        if (report == null || requestedMint.isBlank()) return Evidence()
        val echoed = report.optString("mint", "")
        if (echoed.isNotBlank() && echoed != requestedMint) return Evidence()
        val risks = report.optJSONArray("risks")
        val unlocked = risks != null && (0 until risks.length()).any { i ->
            val name = risks.optJSONObject(i)?.optString("name", "")
                ?.lowercase(Locale.ROOT).orEmpty().replace('_', ' ').replace('-', ' ')
            (com.lifecyclebot.engine.Rx9764.of("\\blp\\b").containsMatchIn(name) || name.contains("liquidity")) &&
                (name.contains("unlock") || name.contains("not locked"))
        }
        val markets = report.optJSONArray("markets")
        val pools = if (markets == null) emptyList() else (0 until markets.length()).mapNotNull { i ->
            val market = markets.optJSONObject(i) ?: return@mapNotNull null
            val lp = market.optJSONObject("lp")
            val locked = lp?.optDouble("lpLockedPct", Double.NaN)
                ?.takeIf { it.isFinite() && it in 0.0..100.0 } ?: -1.0
            val baseUsd = lp?.optDouble("baseUSD", Double.NaN)?.takeIf { it.isFinite() && it >= 0.0 }
            val quoteUsd = lp?.optDouble("quoteUSD", Double.NaN)?.takeIf { it.isFinite() && it >= 0.0 }
            // Missing balances are not a zero-liquidity observation. Both sides
            // are required before this total can be used as pool-depth proof.
            val depth = if (baseUsd != null && quoteUsd != null && (baseUsd + quoteUsd).isFinite())
                baseUsd + quoteUsd else -1.0
            Pool(
                address = market.optString("pubkey", "").ifBlank { market.optString("address", "") },
                marketType = market.optString("marketType", ""),
                lockedPct = locked,
                depthUsd = depth,
            )
        }
        return Evidence(requestedMint, pools, unlocked, risks != null)
    }

    /** The exact pool's dated depth. Missing balances remain unknown; a new zero cannot borrow older depth. */
    fun observedPoolDepth8522(report: SafetyReport, selectedPoolAddress: String, nowMs: Long,
                             expectedMint: String = ""): Double? {
        val evidence = report.lpOwnership8522
        if (expectedMint.isNotBlank() && evidence.mint.isNotBlank() && evidence.mint != expectedMint) return null
        val pool = selectedPoolAddress.ifBlank {
            evidence.pools.filter { it.depthUsd > 0.0 }.maxByOrNull { it.depthUsd }?.address
                ?: report.liquidityObservedPool8522
        }
        if (pool.isBlank()) return null
        val direct = report.liquidityObservedUsd8522.takeIf {
            report.liquidityObservedPool8522 == pool && report.liquidityObservedAtMs8522 > 0L &&
                nowMs - report.liquidityObservedAtMs8522 in 0L..FRESH_MS && it.isFinite() && it >= 0.0
        }
        if (direct != null) return direct
        if (report.checkedAt <= 0L || nowMs - report.checkedAt !in 0L..FRESH_MS) return null
        return evidence.pools.firstOrNull { it.address == pool }?.depthUsd?.takeIf { it.isFinite() && it >= 0.0 }
    }

    /**
     * [activeCurveVerified] must come from a fresh, active on-chain curve with
     * real exit reserves. A venue name, mint suffix or historical launch source
     * is never sufficient. A selected ordinary AMM still needs its own proof.
     * Missing proof is retryable PENDING, not a token blacklist.
     */
    fun assess(
        report: SafetyReport,
        selectedPoolAddress: String,
        activeCurveVerified: Boolean,
        whitelisted: Boolean = false,
        activeCurveAddress: String = "",
        nowMs: Long = System.currentTimeMillis(),
        expectedMint: String = "",
        chainLock8895: com.lifecyclebot.engine.truth.PoolLock8895.Lock8895? = null,
    ): Result {
        val r = assessPools9032(report, selectedPoolAddress, activeCurveVerified, whitelisted, activeCurveAddress, nowMs, expectedMint, chainLock8895)
        // V5.0.9032 — owner, 26 Nov 21:56: "fix the lp rule on pumpfun coins. only mayhem coins have weird liq. open it up".
        // An answer that is already PROVEN stands as it was (the curve's own reason is read by the depth rules below it). An
        // answer that would wait or refuse is PROVEN for a coin the pump.fun program made that is not Mayhem
        // (truth.PumpFunCoin9032): its liquidity is in the program's custody on the curve and burned LP after graduation,
        // whatever a provider reports for a pool. Only this question changes; depth, holders, RugCheck and authorities decide.
        if (r.status == Status.PROVEN) return r
        val mint9032 = expectedMint.ifBlank { report.lpOwnership8522.mint }
        // V5.0.9380 — the coin's own selected pool at its canonical PumpSwap address proves a graduated pump.fun coin
        if (mint9032.isNotBlank()) com.lifecyclebot.engine.truth.PumpLpStamps9380.ownPool9380(mint9032, selectedPoolAddress)
        if (mint9032.isBlank() || !(try { com.lifecyclebot.engine.truth.PumpFunCoin9032.lpByConstruction9032(mint9032, nowMs) } catch (_: Throwable) { false })) {
            // V5.0.9456 — a proven Mayhem coin is refused by the fact, not left waiting on a pool proof
            if (mint9032.isNotBlank() && com.lifecyclebot.engine.truth.PumpFunCoin9032.mayhemProven9456(mint9032)) {
                try { PipelineHealthCollector.labelInc("PUMP_MAYHEM_REFUSED_9456") } catch (_: Throwable) {}
                return Result(Status.BLOCKED, "PUMP_MAYHEM_REFUSED_9456", "pump.fun Mayhem supply; owner rule: refused")
            }
            // V5.0.9894 (R900) — owner, 28 Dec: "on fresh launches it makes total sense to enforce that rule". A coin proven six
            //    hours old or more from its own witnesses, not Mayhem, is not asked the LP lock question (truth.LpFreshLaunch9894):
            //    the unlocked, under-70 % and ownership-wait answers above are a fresh launch's. Depth, holders, authorities,
            //    sellability and route still decide, below and at the door.
            if (mint9032.isNotBlank() && !com.lifecyclebot.engine.truth.LpFreshLaunch9894.applies9894(mint9032, nowMs)) {
                try { PipelineHealthCollector.labelInc("LP_NOT_APPLIED_ESTABLISHED_9894_WAS_${r.status.name}") } catch (_: Throwable) {}
                return Result(Status.PROVEN, com.lifecyclebot.engine.truth.LpFreshLaunch9894.REASON_9894,
                    "coin proven 6 h+ old, not Mayhem; the pools' own answer was ${r.reason}")
            }
            val unsupported = com.lifecyclebot.engine.truth.PoolLock8895.unsupportedProgram9290(selectedPoolAddress)
            // V5.0.9408 — not "unreadable" while the coin's pump.fun origin read is still open (PumpFunCoin9032.proofOpen9352
            //    also starts that read on this first look); a coin pump.fun did not make is judged exactly as before
            if (r.status == Status.PENDING && unsupported != null && mint9032.isNotBlank() &&
                (try { com.lifecyclebot.engine.truth.PumpFunCoin9032.proofOpen9352(mint9032, nowMs) } catch (_: Throwable) { false })) return r
            // V5.0.9731 (R024) §A_CURVE_WE_CAN_READ_IS_NOT_UNREADABLE — phone, 25 Dec 21:09 (5.0.9729): unboxfi (6zFVNS), admitted and
            // ticketed, was hard-blocked here because its pool is Meteora's launch curve. PoolLock8895 reads LP locks and a curve
            // has no LP; CurveCustody8881 reads whose vault holds the SOL and proved 23 of these in that run, for 30 s each. Between
            // two proofs the coin was refused for good. It now waits for that read (asked at the door on every look). A pool that
            // read answered "not a live SOL curve of this coin" is refused as before, and nothing is bought on a missing proof.
            if (r.status == Status.PENDING && unsupported != null &&
                com.lifecyclebot.engine.truth.CurveCustody8881.canStillProve9731(selectedPoolAddress, unsupported, nowMs)) return r
            if (r.status == Status.PENDING && unsupported != null)
                return Result(Status.BLOCKED, "LP_UNREADABLE_FOR_POOL", "pool=$selectedPoolAddress program=$unsupported")
            return r
        }
        try { PipelineHealthCollector.labelInc("LP_PROVEN_PUMP_FUN_9032_WAS_${r.status.name}") } catch (_: Throwable) {}
        return Result(Status.PROVEN, com.lifecyclebot.engine.truth.PumpFunCoin9032.REASON_9032, "pump.fun coin, not Mayhem; the pools' own answer was ${r.reason}")
    }

    /** The pools' own answer (provider report, curve custody, chain-read locks), as [assess] gave it before 9032. */
    private fun assessPools9032(
        report: SafetyReport,
        selectedPoolAddress: String,
        activeCurveVerified: Boolean,
        whitelisted: Boolean,
        activeCurveAddress: String,
        nowMs: Long,
        expectedMint: String,
        chainLock8895: com.lifecyclebot.engine.truth.PoolLock8895.Lock8895?,
    ): Result {
        val evidence = report.lpOwnership8522
        val hasProviderEvidence = evidence.mint.isNotBlank() || evidence.riskInventoryComplete ||
            evidence.pools.isNotEmpty() || evidence.explicitUnlocked
        if (expectedMint.isNotBlank() && hasProviderEvidence && evidence.mint != expectedMint) {
            return Result(Status.PENDING, "LP_OWNERSHIP_PROOF_PENDING_8522", "ownership evidence belongs to another or unknown mint")
        }
        val primary = evidence.pools.filter { it.depthUsd > 0.0 }.maxByOrNull { it.depthUsd }
        val selected = if (selectedPoolAddress.isBlank()) primary else
            evidence.pools.firstOrNull { it.address.isNotBlank() && it.address == selectedPoolAddress }
        // V5.0.8881 — the pool at the verified curve's own address IS that curve, whatever a provider labels it (a Meteora DBC
        // or Raydium LaunchLab curve is not "pump_fun"); the identity comes only from the account read, never from the label.
        fun curve8881(p: Pool): Boolean = p.isCurve || (activeCurveVerified && activeCurveAddress.isNotBlank() && p.address == activeCurveAddress)
        val ordinaryPrimary = primary?.takeUnless { curve8881(it) }
        val ordinarySelected = selected?.takeUnless { curve8881(it) }
        val curveOnlyEvidence = evidence.pools.none { !curve8881(it) && it.depthUsd > 0.0 }
        val selectedCurveIdentity = selectedPoolAddress.isBlank() ||
            (activeCurveAddress.isNotBlank() && selectedPoolAddress == activeCurveAddress)
        val curveExempt = activeCurveVerified && selectedCurveIdentity && ordinarySelected == null && ordinaryPrimary == null &&
            (selected?.let { curve8881(it) } == true || curveOnlyEvidence)
        // V5.0.8937 — a pool proven 70 %+ locked from its own accounts (PoolLock8895) is not under the lock, whatever the
        // provider's figure for it; the provider's named unlocked finding stands unless every pool with depth is so proven.
        val chainMint8937 = expectedMint.ifBlank { evidence.mint }
        fun chainProven8937(p: Pool): Boolean = p.address.isNotBlank() &&
            ((chainLock8895 != null && com.lifecyclebot.engine.truth.PoolLock8895.proves8895(chainLock8895, chainMint8937, p.address, nowMs)) ||
                // V5.0.8938 — waived by the same 10-minute proof the safety report carries (8937 used the door's 60 s one here, so
                // a pool proven 61 s .. 10 min ago passed the report and was BLOCKED at the door, where a block asks no re-read:
                // stuck until the report itself asked again). Only PROVEN below still needs the fresh 60 s read; between the two
                // the door answers PENDING, which re-reads the pool (PreTradeHardGate / BuyRouteSafety8522).
                (try { com.lifecyclebot.engine.truth.PoolLock8895.reportProof8937(chainMint8937, p.address, nowMs) != null } catch (_: Throwable) { false }))
        val chainAll8937 = allDepthPoolsProven8937(evidence.pools.filterNot { curve8881(it) }) { chainProven8937(it) }

        // Explicit adverse evidence always wins over a good numerical score or
        // a different pool. Curve custody is exempt only on actual curve proof.
        if (evidence.explicitUnlocked && !curveExempt && !chainAll8937) {
            return Result(Status.BLOCKED, "LP_UNLOCKED_CONFIRMED_8522", "provider reports unlocked liquidity; pool=$selectedPoolAddress")
        }
        val unsafePool = listOfNotNull(ordinaryPrimary, ordinarySelected).firstOrNull {
            it.lockedPct.isFinite() && it.lockedPct >= 0.0 && it.lockedPct < MIN_LOCKED_PCT && !chainProven8937(it)
        }
        if (unsafePool != null) {
            return Result(Status.BLOCKED, "LP_LOCK_BELOW_REQUIRED_8522",
                "pool=${unsafePool.address} locked=${unsafePool.lockedPct}% required=$MIN_LOCKED_PCT%")
        }
        // Old/paper reports may carry the number without the new pool record.
        // Their adverse observation must not disappear at the live boundary.
        val reportPool8937 = selected ?: primary
        if (!curveExempt && report.lpLockPct.isFinite() && report.lpLockPct >= 0.0 && report.lpLockPct < MIN_LOCKED_PCT &&
            !(reportPool8937 != null && chainProven8937(reportPool8937)) && !chainAll8937) {
            return Result(Status.BLOCKED, "LP_LOCK_BELOW_REQUIRED_8522", "reportedLocked=${report.lpLockPct}% required=$MIN_LOCKED_PCT%")
        }
        if (curveExempt) return Result(Status.PROVEN, "ACTIVE_CURVE_LP_NOT_APPLICABLE_8522", "fresh active curve reserves")
        if (whitelisted) return Result(Status.PROVEN, "VERIFIED_MAJOR_LP_POLICY_8522", "verified exact mint")
        // V5.0.8895 — the selected pool's lock read from its own accounts (PoolLock8895: Meteora DAMM v2 permanent lock, DLMM
        // positions locked 24 h+): 70 % or more answers what the provider report could not. Only an answer that would be
        // PENDING below changes; every BLOCKED above still refuses, and an unlocked or unread pool stays PENDING.
        val chainPool8895 = selected?.address?.takeIf { it.isNotBlank() } ?: selectedPoolAddress
        if (chainLock8895 != null && com.lifecyclebot.engine.truth.PoolLock8895.proves8895(chainLock8895,
                expectedMint.ifBlank { chainLock8895.mint }, chainPool8895, nowMs))
            return Result(Status.PROVEN, com.lifecyclebot.engine.truth.PoolLock8895.PROVEN_REASON_8895,
                "pool=$chainPool8895 venue=${chainLock8895.venue} locked=${"%.1f".format(chainLock8895.lockedPct)}% ${chainLock8895.detail}")

        // V5.0.9408 — the selected pool's own fresh chain read shows it under 70 % locked: refused now, not held waiting (a
        //    coin pump.fun made is answered by construction above this and never reaches here as BLOCKED; nothing is unlocked)
        val unlocked9408 = com.lifecyclebot.engine.truth.PoolLock8895.unlockedRead9408(expectedMint.ifBlank { report.lpOwnership8522.mint }, chainPool8895, nowMs)
        if (unlocked9408 != null)
            return Result(Status.BLOCKED, "LP_LOCK_BELOW_REQUIRED_8522", "pool=$chainPool8895 venue=${unlocked9408.venue} chainLocked=${"%.1f".format(unlocked9408.lockedPct)}% required=$MIN_LOCKED_PCT% (own read, 9408)")
        val age = nowMs - report.checkedAt
        if (report.checkedAt <= 0L || age !in 0L..FRESH_MS) {
            return Result(Status.PENDING, "LP_OWNERSHIP_PROOF_PENDING_8522", "risk report stale or missing; ageMs=$age")
        }
        if (!evidence.riskInventoryComplete || selected == null || selected.address.isBlank()) {
            return Result(Status.PENDING, "LP_OWNERSHIP_PROOF_PENDING_8522", "selected pool has no complete ownership proof; pool=$selectedPoolAddress")
        }
        if (curve8881(selected)) {
            return Result(Status.PENDING, "LP_OWNERSHIP_PROOF_PENDING_8522", "curve label lacks current active-curve proof; pool=${selected.address}")
        }
        if (!selected.lockedPct.isFinite() || selected.lockedPct !in MIN_LOCKED_PCT..100.0) {
            return Result(Status.PENDING, "LP_OWNERSHIP_PROOF_PENDING_8522", "LP ownership unknown; pool=${selected.address}")
        }
        return Result(Status.PROVEN, "LP_OWNERSHIP_PROVEN_8522", "pool=${selected.address} locked=${selected.lockedPct}%")
    }
}
