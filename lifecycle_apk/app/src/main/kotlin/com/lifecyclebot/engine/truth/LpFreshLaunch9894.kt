package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9894 §THE_LP_LOCK_IS_A_FRESH_LAUNCH_QUESTION (R900). Owner, 28 Dec 2026: "the lp lock rule. alot of big sol tokens even
 * main stream ones sometimes dont yeah? on fresh launches it makes total sense to enforce that rule."
 *
 * Before: the LP lock (TokenSafetyChecker section 4 band, the LP-unlocked rug overlay, LiquidityOwnership8522's
 * LP_UNLOCKED_CONFIRMED / LP_LOCK_BELOW_REQUIRED / own-read 9408 refusals and its ownership-proof wait) applied to every coin
 * pump.fun did not make, at any age: a days-old coin trading on an unlocked pool was refused as a rug for life.
 *
 * Now the lock question is asked of a fresh launch only. A coin is established when this bot holds proof that it existed six
 * hours ago or earlier, read from the coin's own witnesses: its create event, pump.fun record, chain mint init, oldest
 * signature, own curve pair, canonical birth, any pool's creation, a history page's oldest signature, or the bot's own dated
 * sighting (AdmissionBirth8144 / CanonicalTokenBirthTime7440). Six hours is the codebase's established proof: the birth walk
 * stops proving an exact age there (TokenBirthHydrator7441.ESTABLISHED_PROOF_MS_8144, CandidateSnapshot
 * ESTABLISHED_MINIMUM_MINUTES_8527). Nothing is estimated: no proof of six hours is a fresh launch, and the lock applies.
 * A proven Mayhem coin stays under the lock whatever its age (owner's Mayhem rule).
 *
 * Only the LP lock question changes. Mint and freeze authority, holder limits and concentration, RugCheck findings,
 * liquidity floors, sellability, route, depth, the Meteora bar, the Mayhem ban and every exit rule decide as before.
 */
object LpFreshLaunch9894 {
    const val ESTABLISHED_MS_9894 = 6L * 60L * 60_000L
    const val REASON_9894 = "LP_LOCK_NOT_APPLIED_ESTABLISHED_9894"
    private const val MIN_VALID_MS_9894 = 1_577_836_800_000L

    private val notApplied = AtomicLong(0L)
    private val applied = AtomicLong(0L)

    /** Pure: the earliest moment any witness proves the coin existed (epoch ms), or null when none is plausible at [nowMs]. */
    fun earliestProof9894(witnessesMs: List<Long>, nowMs: Long): Long? =
        witnessesMs.filter { it >= MIN_VALID_MS_9894 && it <= nowMs }.minOrNull()

    /** Pure: is a coin first proven to exist at [earliestMs] an established coin at [nowMs] (not a fresh launch)? */
    fun established9894(earliestMs: Long?, mayhem: Boolean, nowMs: Long): Boolean =
        !mayhem && earliestMs != null && nowMs - earliestMs >= ESTABLISHED_MS_9894

    /** Every witness this bot holds for [mint] (0 = none). [extraMs]: a caller's own dated proof, such as a pair's creation. */
    internal fun witnesses9894(mint: String, nowMs: Long, extraMs: Long = 0L): List<Long> {
        val m = mint.trim()
        if (m.isBlank()) return emptyList()
        val out = ArrayList<Long>(10)
        fun add(v: Long?) { if (v != null && v > 0L) out += v }
        add(extraMs)
        try {
            add(AdmissionBirth8144.createFrameMs8169(m))
            add(AdmissionBirth8144.pumpRecordMs8169(m))
            add(AdmissionBirth8144.curvePairMs8169(m))
            add(AdmissionBirth8144.oldestSignatureMs8169(m))
            add(AdmissionBirth8144.chainMintInitMs8179(m))
            add(AdmissionBirth8144.existenceFloorMs8417(m))
        } catch (_: Throwable) {}
        try { add(CanonicalTokenBirthTime7440.peekBirthMs8418(m, nowMs)) } catch (_: Throwable) {}
        return out
    }

    /**
     * Does the LP lock question apply to [mint] now? False only for a coin proven established and not proven Mayhem.
     * TokenSafetyChecker and LiquidityOwnership8522 ask this before every LP lock refusal; PumpLpStamps9380 asks it before
     * it lifts a stored LP-only refusal.
     */
    fun applies9894(mint: String, nowMs: Long = System.currentTimeMillis(), extraMs: Long = 0L): Boolean {
        val m = mint.trim()
        if (m.isBlank()) return true
        val earliest = earliestProof9894(witnesses9894(m, nowMs, extraMs), nowMs)
        if (earliest == null || nowMs - earliest < ESTABLISHED_MS_9894) { applied.incrementAndGet(); return true }
        val mayhem = try { PumpFunCoin9032.mayhemProven9456(m) } catch (_: Throwable) { false }
        val est = established9894(earliest, mayhem, nowMs)
        if (est) notApplied.incrementAndGet() else applied.incrementAndGet()
        return !est
    }

    fun statusLine9894(): String = "lpFreshLaunch9894[notApplied=${notApplied.get()} applied=${applied.get()} " +
        "rule=the LP lock is asked of a fresh launch: a coin proven 6 h+ old (own witnesses), not Mayhem, is not refused on its LP]"
}
