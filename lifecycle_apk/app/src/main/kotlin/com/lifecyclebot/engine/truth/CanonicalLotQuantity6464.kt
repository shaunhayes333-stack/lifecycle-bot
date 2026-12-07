package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6464 §P0-#3 — CANONICAL LOT QUANTITY (sell boundary is BLIND fix).
 *
 * OPERATOR MANDATE:
 *   "over-sold mints=6 (example: buyQty=35.140 sellQty=57.632). Yet
 *    runtime overSoldCandidates=0. The boundary guard is validating
 *    the wrong quantity source."
 *
 * DESIGN
 * ──────
 * Per-positionId ledger of confirmed buys, confirmed sells, and reserved
 * pending sells — the sell-side truth boundary. Every sell REQUEST must
 * pass `assertSellable(positionId, requestedQty)` BEFORE it enters the
 * executor mutation.
 *
 *   confirmedBoughtQty       — atomic, incremented on BUY fill
 *   confirmedSoldQty         — atomic, incremented on SELL fill
 *   reservedPendingSellQty   — atomic, held between decision and fill
 *
 *   sellableQty = confirmedBoughtQty - confirmedSoldQty - reservedPendingSellQty
 *
 * Invariant enforced on every mutation:
 *   confirmedSoldQty <= confirmedBoughtQty + ε   (ε = 1 raw unit)
 *
 * Mint aggregation is retained as forensic fallback only — the primary
 * key is positionId. When a sell request references a mint we resolve
 * to the newest OPEN positionId for that mint.
 */
object CanonicalLotQuantity6464 {

    data class Lot(
        val positionId: String,
        val mint: String,
        var confirmedBoughtQty: BigInteger,
        var confirmedSoldQty: BigInteger,
        var reservedPendingSellQty: BigInteger,
    ) {
        fun sellable(): BigInteger =
            (confirmedBoughtQty - confirmedSoldQty - reservedPendingSellQty).coerceAtLeast(BigInteger.ZERO)
    }

    enum class GuardResult { OK, CLAMPED_TO_SELLABLE, REJECTED_NO_LOT, REJECTED_ZERO_SELLABLE }

    data class Guard(val result: GuardResult, val allowedQty: BigInteger, val sellable: BigInteger, val reason: String)

    private val lots = ConcurrentHashMap<String, Lot>()
    private val paperReplayIds9324 = HashSet<String>()

    private val overSellRejects = AtomicLong(0L)
    private val overSellClamps = AtomicLong(0L)
    private val invariantViolations = AtomicLong(0L)
    // V5.0.7948 — violations raised while replaying durable PAPER history at startup
    // are historical residue, not a live producer; counted apart so the dump says so.
    private val replayViolations7948 = AtomicLong(0L)
    private val replaying7948 = ThreadLocal.withInitial { false }

    private fun countViolation7948() {
        invariantViolations.incrementAndGet()
        if (replaying7948.get() == true) replayViolations7948.incrementAndGet()
    }

    // ─── Confirmed fill hooks ──────────────────────────────────────────

    @Synchronized
    fun rebuildPaperFromEvents6486(
        source: List<EconomicEventSchema6464.Event>,
        replayFrame9324: EconomicEventSchema6464.ReplayFrame9324 = EconomicEventSchema6464.replayFrame9324(),
    ): Int {
        val prefix9324 = replayFrame9324.exactLots.values.flatMap { it.prefixEvents }
            .filter { it.mode == "paper" }
        val paperEvents9324 = prefix9324 + source.filter { it.mode == "paper" }.sortedBy { it.atMs }
        val paperIds = paperEvents9324.mapTo(HashSet()) { it.positionId }
        paperReplayIds9324.forEach { lots.remove(it) }
        paperIds.forEach { lots.remove(it) }
        lots.entries.removeIf { it.key.startsWith("PAPER:CARRY6492:") }
        paperReplayIds9324.clear()
        paperReplayIds9324.addAll(paperIds)
        replaying7948.set(true)
        try {
            // A carried BUY must exist before its retained SELL, even across a wall-clock reversal.
            paperEvents9324.forEach { e ->
                when (e) {
                    is EconomicEventSchema6464.Buy -> onBuyFilled(e.positionId, e.mint, e.filledQty)
                    is EconomicEventSchema6464.Sell -> onSellFilled(e.positionId, e.mint, e.soldQty)
                }
            }
        } finally { replaying7948.set(false) }
        // Legacy exposure has no exact receipt owner. Mirror only its separately restored canonical row,
        // including retirement netting; never lend its quantity to another position of the same mint.
        CanonicalPositionAuthority6441.openPositions().filter {
            CanonicalPositionAuthority6441.isUnattributedCarry9324(it) &&
                replayFrame9324.legacyUnattributed.perMintQty.containsKey(it.mint)
        }.forEach { p ->
            onBuyFilled(p.positionId, p.mint, p.remainingQtyRaw)
            paperReplayIds9324.add(p.positionId)
            try { PipelineHealthCollector.labelInc("CANONICAL_CARRY_LOT_RESTORED_6492") } catch (_: Throwable) {}
        }
        try { PipelineHealthCollector.labelInc("CANONICAL_PAPER_LOTS_REBUILT_6486") } catch (_: Throwable) {}
        return paperIds.size
    }

    fun onBuyFilled(positionId: String, mint: String, filledQty: BigInteger) {
        if (positionId.isBlank() || filledQty <= BigInteger.ZERO) return
        val lot = lots.compute(positionId) { _, cur ->
            (cur ?: Lot(positionId, mint, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO)).also {
                it.confirmedBoughtQty = it.confirmedBoughtQty + filledQty
            }
        } ?: return
        checkInvariant(lot, "onBuyFilled")
    }

    fun onSellFilled(positionId: String, mint: String, filledQty: BigInteger) {
        if (positionId.isBlank() || filledQty <= BigInteger.ZERO) return
        // V5.0.6470 §P0 — LOT QUANTITY INVARIANT AT THE SOURCE.
        //
        // Operator dump 6469 showed 28 CANONICAL_LOT_INVARIANT_VIOLATION_6464
        // firings driven by "onSellFilled bought=0 sold=7489167031711" — a
        // phantom lot got materialised by a SELL when no matching BUY had
        // ever recorded against that positionId (position-ID mismatch or
        // orphan generation).
        //
        // We now REJECT any sell against a non-existent or bought=0 lot.
        // The mutation is quarantined at the entry point instead of being
        // laundered into a lot with bought=0 that will trip the invariant
        // check after the fact.
        val existing = lots[positionId]
            ?.takeIf { it.confirmedBoughtQty > BigInteger.ZERO }
            ?: repairLotFromCanonical7807(positionId, mint, filledQty)
        if (existing == null || existing.confirmedBoughtQty <= BigInteger.ZERO) {
            countViolation7948()
            try {
                ForensicLogger.lifecycle(
                    "CANONICAL_LOT_SELL_QUARANTINED_6470",
                    "reason=NO_MATCHING_BUY positionId=${positionId.take(16)} mint=${mint.take(10)} " +
                        "filledQty=$filledQty existingBought=${existing?.confirmedBoughtQty ?: "null"}",
                )
                PipelineHealthCollector.labelInc("CANONICAL_LOT_SELL_QUARANTINED_6470")
                // Notify the learning quarantine gate so downstream learners
                // will drop any finalized event referencing this positionId.
                LearningQuarantineGate6470.quarantinePositionId(
                    positionId = positionId,
                    reason = "LOT_INVARIANT_NO_MATCHING_BUY",
                )
            } catch (_: Throwable) {}
            return
        }
        // Additional invariant: sold + filledQty must not exceed bought.
        if (existing.confirmedSoldQty + filledQty > existing.confirmedBoughtQty + BigInteger.ONE) {
            countViolation7948()
            try {
                ForensicLogger.lifecycle(
                    "CANONICAL_LOT_SELL_QUARANTINED_6470",
                    "reason=OVERSELL positionId=${positionId.take(16)} mint=${mint.take(10)} " +
                        "bought=${existing.confirmedBoughtQty} sold=${existing.confirmedSoldQty} filled=$filledQty",
                )
                PipelineHealthCollector.labelInc("CANONICAL_LOT_SELL_QUARANTINED_6470")
                LearningQuarantineGate6470.quarantinePositionId(
                    positionId = positionId,
                    reason = "LOT_INVARIANT_OVERSELL",
                )
            } catch (_: Throwable) {}
            // V5.0.7807 — a CONFIRMED sell must still reduce actual quantity
            // even when lineage is uncertain (Field Manual L267: each partial
            // must update the remaining quantity). The old early return left
            // the lot's sellable qty un-reduced, so a fully sold position kept
            // phantom sellable inventory. Re-anchor the lot's remaining to the
            // canonical position's post-sale remaining (canonical is mutated
            // before this hook on both live and paper paths); with no canonical
            // row the lot is fully consumed. Learning stays quarantined above.
            val canonicalRemaining7807 = try {
                CanonicalPositionAuthority6441.getPosition(positionId)
                    ?.takeIf { it.mint == mint }?.remainingQtyRaw
            } catch (_: Throwable) { null } ?: BigInteger.ZERO
            lots.computeIfPresent(positionId) { _, cur ->
                cur.also {
                    val keep7807 = canonicalRemaining7807.min(it.confirmedBoughtQty).coerceAtLeast(BigInteger.ZERO)
                    it.confirmedSoldQty = it.confirmedBoughtQty - keep7807
                    it.reservedPendingSellQty = BigInteger.ZERO
                }
            }
            try { PipelineHealthCollector.labelInc("CANONICAL_LOT_OVERSELL_CLAMPED_CONSUMED_7807") } catch (_: Throwable) {}
            return
        }
        val lot = lots.compute(positionId) { _, cur ->
            (cur ?: Lot(positionId, mint, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO)).also {
                it.confirmedSoldQty = it.confirmedSoldQty + filledQty
                // release reservation (never past zero)
                it.reservedPendingSellQty = (it.reservedPendingSellQty - filledQty).coerceAtLeast(BigInteger.ZERO)
            }
        } ?: return
        checkInvariant(lot, "onSellFilled")
    }

    /**
     * V5.0.7807 — LOT LINEAGE REPAIR FROM CANONICAL TRUTH (Field Manual L252).
     * Lots are in-memory only and live lots are never rebuilt on restart
     * (rebuildPaperFromEvents6486 is paper-only); wallet-adopted canonical
     * positions never call onBuyFilled. Every live sell after a restart or
     * adoption therefore hit NO_MATCHING_BUY (CANONICAL_LOT_SELL_QUARANTINED_6470)
     * and quarantined learning for a position whose lineage is in fact known.
     * When the SAME positionId exists in CanonicalPositionAuthority6441 for the
     * same mint with a funded original quantity, seed the lot from it. Both
     * callers mutate canonical BEFORE this hook, so quantity sold before this
     * fill = original - remainingNow - filledQty (floored at zero).
     */
    private fun repairLotFromCanonical7807(positionId: String, mint: String, filledQty: BigInteger): Lot? {
        val pos = try { CanonicalPositionAuthority6441.getPosition(positionId) } catch (_: Throwable) { null } ?: return null
        if (pos.mint != mint || pos.originalQtyRaw <= BigInteger.ZERO) return null
        val soldBefore = (pos.originalQtyRaw - pos.remainingQtyRaw - filledQty)
            .coerceAtLeast(BigInteger.ZERO).min(pos.originalQtyRaw)
        val repaired = lots.compute(positionId) { _, cur ->
            (cur ?: Lot(positionId, mint, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO)).also {
                it.confirmedBoughtQty = pos.originalQtyRaw
                it.confirmedSoldQty = soldBefore
            }
        }
        try {
            PipelineHealthCollector.labelInc("CANONICAL_LOT_LINEAGE_REPAIRED_7807")
            ForensicLogger.lifecycle(
                "CANONICAL_LOT_LINEAGE_REPAIRED_7807",
                "positionId=${positionId.take(28)} mint=${mint.take(10)} mode=${pos.mode} original=${pos.originalQtyRaw} " +
                    "remainingNow=${pos.remainingQtyRaw} filled=$filledQty soldBefore=$soldBefore",
            )
        } catch (_: Throwable) {}
        return repaired
    }

    fun hasFundedOpenLot6485(positionId: String): Boolean {
        val lot = lots[positionId] ?: return false
        return lot.confirmedBoughtQty > BigInteger.ZERO && lot.sellable() > BigInteger.ZERO
    }

    fun abortBuy6485(positionId: String) {
        if (positionId.isNotBlank()) lots.remove(positionId)
    }

    /** Reserve qty before an executor sell mutation (pre-fill). Returns actual reserved qty. */
    fun reserveForSell(positionId: String, mint: String, requestedQty: BigInteger): Guard {
        if (positionId.isBlank() || requestedQty <= BigInteger.ZERO) {
            return Guard(GuardResult.REJECTED_NO_LOT, BigInteger.ZERO, BigInteger.ZERO, "blank_position_or_zero_qty")
        }
        val lot = lots[positionId] ?: run {
            // No lot record — accept but log; mint aggregation is fallback.
            return Guard(GuardResult.REJECTED_NO_LOT, BigInteger.ZERO, BigInteger.ZERO, "no_lot_for_position")
        }
        val sellable = lot.sellable()
        if (sellable <= BigInteger.ZERO) {
            overSellRejects.incrementAndGet()
            try {
                ForensicLogger.lifecycle(
                    "CANONICAL_LOT_SELL_REJECTED_6464",
                    "positionId=${positionId.take(16)} mint=${mint.take(10)} requestedQty=$requestedQty sellable=$sellable " +
                        "bought=${lot.confirmedBoughtQty} sold=${lot.confirmedSoldQty} reserved=${lot.reservedPendingSellQty}",
                )
                PipelineHealthCollector.labelInc("CANONICAL_LOT_SELL_REJECTED_6464")
            } catch (_: Throwable) {}
            return Guard(GuardResult.REJECTED_ZERO_SELLABLE, BigInteger.ZERO, sellable, "zero_sellable")
        }
        val allowed = if (requestedQty > sellable) sellable else requestedQty
        if (allowed < requestedQty) {
            overSellClamps.incrementAndGet()
            try {
                ForensicLogger.lifecycle(
                    "CANONICAL_LOT_SELL_CLAMPED_6464",
                    "positionId=${positionId.take(16)} mint=${mint.take(10)} requestedQty=$requestedQty allowed=$allowed sellable=$sellable",
                )
                PipelineHealthCollector.labelInc("CANONICAL_LOT_SELL_CLAMPED_6464")
            } catch (_: Throwable) {}
        }
        lots.compute(positionId) { _, cur ->
            (cur ?: lot).also { it.reservedPendingSellQty = it.reservedPendingSellQty + allowed }
        }
        val resultKind = if (allowed < requestedQty) GuardResult.CLAMPED_TO_SELLABLE else GuardResult.OK
        return Guard(resultKind, allowed, sellable, "ok")
    }

    /** Release reservation without a fill (e.g., sell rejected pre-executor). */
    fun releaseReservation(positionId: String, qty: BigInteger) {
        if (positionId.isBlank() || qty <= BigInteger.ZERO) return
        lots.compute(positionId) { _, cur ->
            cur?.also {
                it.reservedPendingSellQty = (it.reservedPendingSellQty - qty).coerceAtLeast(BigInteger.ZERO)
            }
        }
    }

    fun sellable(positionId: String): BigInteger =
        lots[positionId]?.sellable() ?: BigInteger.ZERO

    fun purge(positionId: String) { lots.remove(positionId) }

    private fun checkInvariant(lot: Lot, site: String) {
        if (lot.confirmedSoldQty > lot.confirmedBoughtQty + BigInteger.ONE) {
            countViolation7948()
            try {
                ForensicLogger.lifecycle(
                    "CANONICAL_LOT_INVARIANT_VIOLATION_6464",
                    "site=$site positionId=${lot.positionId.take(16)} mint=${lot.mint.take(10)} " +
                        "bought=${lot.confirmedBoughtQty} sold=${lot.confirmedSoldQty}",
                )
                PipelineHealthCollector.labelInc("CANONICAL_LOT_INVARIANT_VIOLATION_6464")
            } catch (_: Throwable) {}
        }
    }

    fun statusLine(): String =
        "lots=${lots.size} overSellRejects=${overSellRejects.get()} overSellClamps=${overSellClamps.get()} " +
            "invariantViolations=${invariantViolations.get()}" + violationScope7948(invariantViolations.get(), replayViolations7948.get())

    /** V5.0.7948 — splits the lot-invariant total into live-runtime vs replayed paper history. */
    internal fun violationScope7948(total: Long, replayed: Long): String {
        val runtime = (total - replayed).coerceAtLeast(0L)
        return " runtime7948=$runtime paperReplayHistory7948=$replayed" +
            (if (replayed > 0L) " [paper replay residue: learning-quarantined, never live inventory]" else "") +
            (if (runtime > 0L) " [RUNTIME: raised by this session's fills, see CANONICAL_LOT_SELL_QUARANTINED_6470]" else "")
    }

    internal fun resetForTest() {
        lots.clear()
        paperReplayIds9324.clear()
        overSellRejects.set(0L); overSellClamps.set(0L); invariantViolations.set(0L); replayViolations7948.set(0L)
    }
}
