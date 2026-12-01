package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7697 §FEWER_LARGER_HIGHER_CONVICTION.
 *
 * Operator, after the first 5.0.7696 live hour: "its spreading capital way
 * way too wide. less trades overall but higher conviction and higher
 * probability of profitability would make way more sense."
 *
 * What the stack was doing, from the same snapshots:
 *
 *   - SmartSizerV3's live floor is (tradeable x 10%) clamped into
 *     [routableMin, LIVE_FLOOR_CEILING_SOL_7127 = 0.05]. The band size on a
 *     small wallet is 1-5% of tradeable, always under that floor, so every
 *     live fill was promoted to ~0.042-0.057 SOL (five to six dollars) no
 *     matter what the wallet held: 0.28 SOL became five $5 tickets across
 *     MOONSHOT, BLUECHIP and TREASURY.
 *   - cfg.maxConcurrentLivePositions = 24 (LiveExecutionGate floors it at 24).
 *   - Twelve lanes each hold an advisory ~11% allocation, so the book is
 *     designed to be spread across all of them at once.
 *   - Entry admission is FDG allow + a 15-point score floor; the lane's own
 *     specialist brain (NATIVE_BRAIN_*_7542) is consulted and its verdict
 *     recorded, but a live entry proceeds whether or not it said yes
 *     (MOONSHOT nativeAllow=1858 / nativeReject=8184 in the same hour the
 *     lane's live candidates were sized).
 *
 * A $5 ticket cannot move a 0.3 SOL wallet even when it is right, and each
 * round trip pays the same fixed costs as a real position. This authority is
 * the one place that states the opposite doctrine, and the three surfaces
 * that decide size, count and admission read it:
 *
 *   SLOTS      how many live positions the bot may hold at once: operator
 *              configured ceiling, currently 20. Wallet affordability and
 *              the routeable minimum remain independent sizing constraints;
 *              neither silently lowers the configured slot count.
 *   SHARE      each position is tradeable / slots (never over 50%, never over
 *              MAX_POSITION_SOL), applied as the live floor in SmartSizerV3
 *              and as the share guard, so the sizer stops clamping to 0.05.
 *   CONVICTION a live entry needs the owning lane's specialist to be eligible
 *              for this mint when it has an authoritative opinion, and no
 *              danger-bucket / toxic-lane / proven-dead consensus objection.
 *              Paper is untouched: paper's job is to explore.
 *
 * None of this changes any exit. Fewer, larger, better-chosen entries; the
 * 7693-7696 exit work lets the ones that are right run.
 */
object LiveConcentrationDoctrine7697 {

    const val MAX_SHARE_7697 = 0.50
    /** Hard ceiling on one live position, whatever the wallet. */
    private const val MAX_POSITION_SOL_7697 = 2.0

    private val slotRefusals = AtomicLong(0)
    private val convictionRefusals = AtomicLong(0)
    private val convictionAllows = AtomicLong(0)
    private val floorApplied = AtomicLong(0)
    @Volatile private var lastRefusal: String = ""

    /** Operator's configured concurrent LIVE position ceiling. */
    const val LIVE_SLOT_LIMIT_7728 = 20

    /**
     * V5.0.8435 — owner (30 Oct 2026): "open more live slots. do not let shadow or paper consume a slot a profitable trade
     * could take." The live book may now hold up to this many positions at once. [LIVE_SLOT_LIMIT_7728] stays the SIZING
     * divisor (each position's share, the lane envelopes in LiveRiskPolicy7807), so no position gets smaller; the wallet,
     * the routable minimum and the per-lane cap still bound how many can actually be opened. Paper and shadow never count
     * ([liveOpenCount] reads live canonical rows only).
     */
    const val LIVE_OPEN_LIMIT_8435 = 40

    /**
     * Concurrent live positions the wallet may hold.
     *
     * Slots are an operator capacity setting, not a proxy for current wallet
     * affordability. A low balance can prevent an individual order from
     * reaching the venue minimum or pass the wallet/share guard; it must not
     * rewrite the configured max-open-position count. `tradeableSol` remains
     * in the signature for existing callers and for compatibility.
     */
    @Suppress("UNUSED_PARAMETER")
    fun slots(tradeableSol: Double): Int { return LIVE_SLOT_LIMIT_7728 }

    /** Share of tradeable one live position takes. */
    fun share(tradeableSol: Double): Double = shareFor8714(tradeableSol, fixedRoundTripSolNow8714())

    /**
     * V5.0.8714 — owner: "increase the base entry size to clear the costs". 8712: positionSol=0.0366 on 0.2074 tradeable
     * (5 % = 1/20 slots, lifted to the routable minimum), the two fixed legs 1.6-4.4 % of every ticket. The base ticket is
     * now the size at which the fixed round trip (network fee + tips, both legs, as measured) fits inside the net buffer
     * the exit rule already holds back (NetEdge8030.NET_BUFFER_PCT), never more than MAX_SHARE_7697 of the wallet: fewer,
     * larger positions. A wallet large enough that 1/slots already clears it is sized as before.
     */
    fun costClearingSol8714(fixedRoundTripSol: Double): Double =
        if (fixedRoundTripSol.isFinite() && fixedRoundTripSol > 0.0) fixedRoundTripSol / (NetEdge8030.NET_BUFFER_PCT / 100.0) else 0.0

    /** Pure: the wallet share one live position takes — the larger of 1/slots and the cost-clearing ticket, capped. */
    fun shareFor8714(tradeableSol: Double, fixedRoundTripSol: Double): Double {
        val bySlots = 1.0 / slots(tradeableSol)
        val byCost = if (tradeableSol.isFinite() && tradeableSol > 0.0) costClearingSol8714(fixedRoundTripSol) / tradeableSol else 0.0
        return kotlin.math.min(MAX_SHARE_7697, kotlin.math.max(bySlots, byCost))
    }

    private fun fixedRoundTripSolNow8714(): Double = try {
        com.lifecyclebot.engine.CostMeter8151.roundTripFixedSol8151().takeIf { it.isFinite() && it > 0.0 } ?: FIXED_ROUND_TRIP_COST_SOL_7731
    } catch (_: Throwable) { FIXED_ROUND_TRIP_COST_SOL_7731 }

    /**
     * Target size of one live position, in SOL.
     *
     * V5.0.7706 — the routable minimum is part of the answer, not something
     * the caller bolts on afterwards. 5.0.7699 read positionSol=0.0247 against
     * routableMin=0.0411 on a one-slot wallet: half of a wallet that can only
     * carry one ticket is a ticket no DEX will route. A one-slot wallet's
     * position is the routable minimum; a wallet that cannot carry even that
     * returns 0 (not affordable), which is the sizer's own refusal.
     */
    fun positionSol(tradeableSol: Double, routableMinSol: Double = 0.0): Double {
        val t = if (tradeableSol.isFinite()) tradeableSol.coerceAtLeast(0.0) else 0.0
        val floor = if (routableMinSol.isFinite()) routableMinSol.coerceAtLeast(0.0) else 0.0
        if (floor > t) {
            if (t > 0.0) try { PipelineHealthCollector.labelInc("LIVE_CONCENTRATION_WALLET_BELOW_ONE_ROUTABLE_7706") } catch (_: Throwable) {}
            return 0.0
        }
        val sol = maxOf(t * share(t), floor).coerceAtMost(MAX_POSITION_SOL_7697)
        if (sol > 0.0) floorApplied.incrementAndGet()
        return sol
    }

    /** The routable minimum the sizer would apply right now (0 when the SOL price is unknown). */
    private fun routableMinNow7706(tradeable: Double): Double = try {
        val solUsd = com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
        if (solUsd > 0.0) com.lifecyclebot.v3.sizing.SmartSizerV3.routableCapacityPreflight7224(tradeable, solUsd).routableMinSol else 0.0
    } catch (_: Throwable) { 0.0 }

    /** The figure live sizing uses (LIVE_WALLET_AUTHORITY_6686) less the untouchable reserve. */
    private fun liveTradeableSol(): Double {
        val wallet = try { com.lifecyclebot.engine.BotService.status.walletSol } catch (_: Throwable) { 0.0 }
        val reserve = try { LiveSpendReserveAuthority7255.RESERVE_SOL } catch (_: Throwable) { 0.0 }
        return if (wallet.isFinite()) (wallet - reserve).coerceAtLeast(0.0) else 0.0
    }

    /**
     * V5.0.8083 §LIVE_CAPITAL_IS_THE_WALLET — LIVE capital deployed = remaining cost basis of the canonical LIVE
     * open rows. CanonicalCapitalAuthority6450 is the PAPER account (its header: CASH = PaperCapitalAuthority6577),
     * so live slots / throughput read paper deployment (8077: 0.0967 SOL live wallet sized against 2.3 SOL paper).
     */
    fun liveOpenCostSol8083(): Double = try {
        CanonicalPositionAuthority6441.openPositions()
            .filter { it.mode.equals("live", ignoreCase = true) }
            .sumOf { (it.entryCostSol - it.soldCostBasisSol).takeIf { v -> v.isFinite() && v > 0.0 } ?: 0.0 }
    } catch (_: Throwable) { 0.0 }

    /** V5.0.8083 — live free cash: the wallet, never the paper bankroll. NaN when the wallet is unknown. */
    fun liveCashSol8083(): Double = try {
        com.lifecyclebot.engine.BotService.status.walletSol.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN
    } catch (_: Throwable) { Double.NaN }

    fun liveOpenCount(): Int = try {
        CanonicalPositionAuthority6441.openPositions().count { it.mode.equals("live", ignoreCase = true) }
    } catch (_: Throwable) { 0 }

    data class SlotVerdict(val allow: Boolean, val reason: String, val open: Int, val slots: Int, val tradeableSol: Double)

    /** Live only: refuse a new open once the wallet's slots are taken. */
    fun slotVerdict(openLiveCount: Int = liveOpenCount()): SlotVerdict {
        val tradeable = liveTradeableSol()
        // Slots are judged on the wallet as a whole (cash + what is already
        // deployed), otherwise the second position would read a half-spent
        // wallet and halve itself again.
        val deployed = liveOpenCostSol8083()   // V5.0.8083 — live rows, not the paper account's open value
        val n = maxOf(slots(tradeable + deployed), LIVE_OPEN_LIMIT_8435)   // V5.0.8435 — the open count, not the sizing share
        // V5.0.7708 — inventory adopted from the wallet (WALLET_RECOVERED) is
        // legacy capital being walked back to SOL, not a conviction entry; it
        // does not take one of the doctrine's slots.
        val recovered7708 = try {
            CanonicalPositionAuthority6441.openPositions().count {
                it.mode.equals("live", ignoreCase = true) && it.lane.equals("WALLET_RECOVERED", ignoreCase = true)
            }
        } catch (_: Throwable) { 0 }
        val allow = (openLiveCount - recovered7708).coerceAtLeast(0) < n
        if (!allow) {
            slotRefusals.incrementAndGet()
            lastRefusal = "slots open=$openLiveCount/$n tradeable=${"%.4f".format(tradeable)}"
            try { PipelineHealthCollector.labelInc("LIVE_CONCENTRATION_SLOTS_FULL_7697") } catch (_: Throwable) {}
        }
        return SlotVerdict(allow, if (allow) "OK" else "LIVE_CONCENTRATION_SLOTS_FULL_7697", openLiveCount, n, tradeable)
    }

    data class ConvictionVerdict(val allow: Boolean, val reason: String)

    /**
     * Validate the current owning specialist only. Statistical consensus is resolved
     * upstream by BrainConsensusGate and CandidateAdmission; replaying its objections
     * here would turn an advisory lane prior back into a second execution veto.
     */
    fun convictionVerdict(mint: String, lane: String): ConvictionVerdict {
        val laneKey = lane.trim().uppercase()
        if (laneKey.isNotBlank()) {
            val opinion = try {
                com.lifecyclebot.engine.SpecialistBrainBridge7542.cachedSnapshot7650(mint)?.opinions?.get(laneKey)
            } catch (_: Throwable) { null }
            specialistRejection(opinion)?.let { return refuse(mint, laneKey, it) }
        }
        convictionAllows.incrementAndGet()
        return ConvictionVerdict(true, "OK")
    }

    internal fun specialistRejection(opinion: com.lifecyclebot.engine.SpecialistBrainBridge7542.Opinion?): String? {
        if (opinion == null || !opinion.authoritative || opinion.eligible) return null
        // Capital availability belongs to sizing, not token conviction.
        if (com.lifecyclebot.engine.MemeChokes7951.isCapitalArtefactReason7951(opinion.reason)) return null
        return "SPECIALIST_REJECTS:${opinion.lane}:score=${opinion.score}:${opinion.reason.take(60)}"
    }

    private fun refuse(mint: String, lane: String, reason: String): ConvictionVerdict {
        convictionRefusals.incrementAndGet()
        lastRefusal = "conviction lane=$lane $reason"
        try {
            PipelineHealthCollector.labelInc("LIVE_CONVICTION_REFUSED_7697")
            PipelineHealthCollector.labelInc("LIVE_CONVICTION_REFUSED_7697_${lane.take(20)}")
            ForensicLogger.lifecycle("LIVE_CONVICTION_REFUSED_7697", "mint=${mint.take(10)} lane=$lane reason=$reason")
        } catch (_: Throwable) {}
        return ConvictionVerdict(false, reason)
    }

    /**
     * V5.0.7731 — the fixed per-round-trip venue cost a live position pays
     * whatever its size: two transaction fees plus two priority fees at the
     * bot's usual tip (LaneShadowProof7307 prices the same 0.0008 SOL leg).
     * Printed as a share of the position so the manual's §7.1 rule (cost
     * under half the expected gross) can be read against the slot setting
     * instead of guessed: 5.0.7729 ran twenty slots at 0.042 SOL each.
     */
    const val FIXED_ROUND_TRIP_COST_SOL_7731 = 0.0016

    fun fixedCostSharePct7731(positionSol: Double, fixedRoundTripSol: Double = fixedRoundTripSolNow8714()): Double =
        if (positionSol.isFinite() && positionSol > 0.0) fixedRoundTripSol / positionSol * 100.0 else Double.NaN

    /**
     * V5.0.8988 §THE_BASE_MEME_TICKET_IS_THE_COST_CLEARING_TICKET — owner, 24 Nov 22:14: "increase the base meme coin trade
     * size as you see fit. obviously still scales with wallet size". 21:27 capture (5.0.8984, wallet 0.2773 SOL): this
     * doctrine's position was 0.0626 SOL (8714: the ticket whose fixed round trip fits inside the net buffer) and no live
     * buy was sent at it. The size that reached the resolver was 0.0324 (req=0.03240: 0.52x the position, inside FDG's
     * one bounded shape, 6552: 0.35-1.50x times the 8083 losing-lane prior 0.6), under the routable minimum, and the resolver lifted it to 0.0428: 15 of 18
     * opens ROUTE_MIN_PROMOTED; tickets sent 0.044-0.068 SOL. The route minimum is the smallest ticket a DEX will route,
     * so the two fixed legs take the largest share of it (0.0016 SOL = 3.7 % of 0.0428 against 2.6 % of 0.0626) — the
     * cost 8714 sized the base ticket to clear.
     * A LIVE meme ticket is now never shaped below the doctrine's position; the shape may still raise it (to 1.5x). A
     * candidate whose admission door is proven PAYING on its own live closes (LiveDiscipline8985: n>=6, mean - SE > 0)
     * takes [PAYING_DOOR_MULT_8988] x the base: live money sizes up what live money has proven. A door proven losing is
     * already held to one probe position (8985), so the lane prior's shrink is not what bounds its risk. Unchanged: an
     * absolute pin (size cap, micro probe), the FDG ceiling, MAX_SHARE_7697 of the wallet, the depth / impact caps and
     * the cash and slot limits downstream. Scales with the wallet through [share] (1/20 once that clears the costs).
     */
    const val PAYING_DOOR_MULT_8988 = 1.25
    private val baseLifted8988 = AtomicLong(0)
    private val payingSized8988 = AtomicLong(0)

    /** Pure: the ticket for a shaped [sizeSol] given the doctrine [baseSol], a paying door, the wallet and the ceiling. */
    fun baseFloorFor8988(sizeSol: Double, baseSol: Double, payingDoor: Boolean, tradeableSol: Double, ceilingSol: Double): Double {
        if (!(sizeSol.isFinite() && sizeSol > 0.0) || !(baseSol.isFinite() && baseSol > 0.0)) return sizeSol
        val cap = minOf(if (ceilingSol.isFinite() && ceilingSol > 0.0) ceilingSol else Double.MAX_VALUE,
            if (tradeableSol.isFinite() && tradeableSol > 0.0) tradeableSol * MAX_SHARE_7697 else Double.MAX_VALUE, MAX_POSITION_SOL_7697)
        val target = baseSol * (if (payingDoor) PAYING_DOOR_MULT_8988 else 1.0)
        return maxOf(sizeSol, minOf(target, cap))
    }

    /** FinalDecisionGate (the canonical notional): a LIVE meme ticket after its shape, floored at the doctrine's position. */
    fun baseFloored8988(sizeSol: Double, lane: String, mint: String, paper: Boolean, pinned: Boolean, ceilingSol: Double): Double {
        if (paper || pinned || !(sizeSol.isFinite() && sizeSol > 0.0)) return sizeSol
        return try {
            if (!com.lifecyclebot.engine.TokenMetricStageRouter.memeEntry8506(lane.trim().uppercase(), mint)) return sizeSol
            val t = liveTradeableSol()
            val base = positionSol(t, routableMinNow7706(t))
            val paying = LiveDiscipline8985.doorPaying8988(mint, lane)
            val out = baseFloorFor8988(sizeSol, base, paying, t, ceilingSol)
            if (out > sizeSol + 1e-9) {
                baseLifted8988.incrementAndGet()
                if (paying) payingSized8988.incrementAndGet()
                try { PipelineHealthCollector.labelInc(if (paying) "LIVE_MEME_PAYING_DOOR_TICKET_8988" else "LIVE_MEME_BASE_TICKET_8988") } catch (_: Throwable) {}
            }
            out
        } catch (_: Throwable) { sizeSol }
    }

    fun statusLine(): String {
        val t = liveTradeableSol()
        val rm = routableMinNow7706(t)
        val pos7731 = positionSol(t, rm)
        return "slots=${slots(t)} share=${"%.0f".format(share(t) * 100)}% costClearing8714=${"%.4f".format(costClearingSol8714(fixedRoundTripSolNow8714()))} positionSol=${"%.4f".format(pos7731)} routableMin=${"%.4f".format(rm)} " +
            "fixedCostShare7731=${"%.1f".format(fixedCostSharePct7731(pos7731))}% " +
            "liveOpen=${liveOpenCount()} tradeable=${"%.4f".format(t)} " +
            "slotRefusals=${slotRefusals.get()} convictionAllow=${convictionAllows.get()} convictionRefused=${convictionRefusals.get()} " +
            "floorApplied=${floorApplied.get()} memeBase8988[lifted=${baseLifted8988.get()} payingDoorSized=${payingSized8988.get()} x$PAYING_DOOR_MULT_8988]" +
            (if (lastRefusal.isNotBlank()) " last=[$lastRefusal]" else "") +
            " read=fewer_larger_higher_conviction_live_entries_exits_untouched"
    }
}
