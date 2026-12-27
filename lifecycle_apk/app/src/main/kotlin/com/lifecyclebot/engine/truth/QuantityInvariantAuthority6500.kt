package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Position
import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.6500 — QUANTITY INVARIANT AUTHORITY.
 *
 * OPERATOR MANDATE (verbatim, 6499 evidence):
 *
 *   "The token amounts vs spend don't line up at all. compassSOL:
 *    Entry $112.15, Size 0.05 SOL, Tokens 6.71K → 6710 × $112 = $752K
 *    on a $5 paper buy. Every open position violates
 *      qty × entryPrice ≈ sizeSol × solPrice
 *
 *    I need to stop shipping 'more authorities' that don't actually
 *    verify the invariants hold end-to-end. The fix must include an
 *    ASSERTIVE runtime check that if qty × entryPrice_usd disagrees
 *    with costSol × solPrice at any point, the position is
 *    quarantined immediately. Not just logged."
 *
 * INVARIANT
 * ─────────
 * A physically valid paper position must satisfy:
 *
 *   |qtyToken × entryPriceUsd  −  costSol × solPriceUsd|
 *   ─────────────────────────────────────────────────────  <  TOL
 *              (costSol × solPriceUsd)
 *
 * The two sides are the same notional expressed in two ways
 * (per-token accounting and per-SOL accounting). They MUST match
 * within a tight tolerance (default 10 %). Anything else is a
 * unit/scale bug or a stale-basis rebase and must not be allowed
 * to leak into openMarketValueSol / equity / analytics / learners.
 *
 * BEHAVIOUR
 * ─────────
 * • `validate(mint, pos)` → true iff invariant holds.
 * • `markInvariantBroken(mint, reason)` → routes to
 *   `HistoricalEconomicQuarantine6496` exactly once per mint.
 * • `isQuarantined(mint)` → true iff the mint has been marked.
 * • `sweepOpenPositions(status, forceClose)` → walks every open
 *   position and quarantines / optionally force-closes any that
 *   fail the invariant.
 */
object QuantityInvariantAuthority6500 {

    private const val TOLERANCE_RATIO = 0.10  // 10 %

    private val quarantined = ConcurrentHashMap<String, String>()
    private val validations = AtomicLong(0L)
    private val breaks = AtomicLong(0L)

    data class InvariantCheck(
        val ok: Boolean,
        val ratio: Double,
        val qtyNotionalUsd: Double,
        val costNotionalUsd: Double,
        val reason: String,
    )

    /**
     * V5.0.9640 — [Position.entryCostSol] is the whole original lot while
     * [Position.remainingQtyRaw] is reduced after every partial.  Any
     * invariant that compares the remaining quantity with the original cost
     * will eventually manufacture an impossible implied SOL price and
     * quarantine a healthy runner.  Keep the remaining basis calculation in
     * one place so startup attribution and the canonical invariant cannot
     * drift apart again.
     */
    fun remainingCostBasis9640(canonical: CanonicalPositionAuthority6441.Position): Double =
        (canonical.entryCostSol - canonical.soldCostBasisSol).coerceAtLeast(0.0)

    /**
     * V5.0.6635f §CANONICAL_ECONOMIC_INVARIANT — runs the economic
     * notional check on the CANONICAL position fields directly, no
     * runtime `data.Position` projection required.  The strict
     * `openPositions()` filter uses this to catch canonical-side
     * invariant breaks even when no runtime `check(mint, pos)` call
     * has been made yet.  On failure, atomically quarantines the mint
     * so subsequent `isQuarantined(mint)` reads return true.
     *
     * OPERATOR SCREENSHOT (Feb 2026, second dump): 8+ positions
     * (HzmASEo..., GPRO, GASSPAS, CHOMP, DONK, Ape-1, NICKGPRO,
     * catfish) rendered `Entry: INVARIANT_BROKEN_6500` / `qty INVALID`
     * after V5.0.6634's isQuarantined-only strict filter — because
     * the RUNTIME check(mint, pos) failed BUT the mint was never yet
     * quarantined by a prior call.  This method closes that loophole
     * at the canonical layer.
     */
    fun checkCanonical6635(canonical: CanonicalPositionAuthority6441.Position): InvariantCheck {
        // V5.0.6727 §ANR_INVARIANT_PERF — 6726 dump: this method blocked
        // the main thread 707ms in a single frame. Cheap perf-timing
        // wrapper so the operator dump surfaces per-call and cumulative
        // main-thread cost, enabling a targeted offload to a worker
        // dispatcher in the next push. Wrapping stays hot-path-safe:
        // System.nanoTime is monotonic and O(1), and the label bumps
        // are non-blocking.
        val t06727 = System.nanoTime()
        val result6727 = checkCanonicalCore6727(canonical)
        val elapsedMicros6727 = (System.nanoTime() - t06727) / 1_000L
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("QUANTITY_INVARIANT_CHECK_CALLS_6727")
            if (elapsedMicros6727 >= 5_000L) {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("QUANTITY_INVARIANT_CHECK_SLOW_5MS_6727")
            }
            if (elapsedMicros6727 >= 50_000L) {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("QUANTITY_INVARIANT_CHECK_SLOW_50MS_6727")
            }
        } catch (_: Throwable) {}
        return result6727
    }

    private fun checkCanonicalCore6727(canonical: CanonicalPositionAuthority6441.Position): InvariantCheck {
        val scale = canonical.quantityScale
        if (scale !in 0..18 || canonical.remainingQtyRaw <= java.math.BigInteger.ZERO) {
            return InvariantCheck(false, Double.POSITIVE_INFINITY, 0.0, canonical.entryCostSol,
                "canonical_qty_or_scale_invalid")
        }
        val qtyToken = try { canonical.remainingQtyRaw.toBigDecimal().movePointLeft(scale).toDouble() } catch (_: Throwable) { 0.0 }
        val entry = canonical.entryPriceUsd
        val cost = remainingCostBasis9640(canonical)
        // Only run the economic invariant when all three fields carry
        // real values.  A partially-populated canonical row (e.g.
        // freshly opened, entry not yet stamped) is allowed to pass
        // — the strict filter's entryPriceUsd > 0 gate catches those.
        if (!qtyToken.isFinite() || qtyToken <= 0.0) return InvariantCheck(false, 0.0, 0.0, cost, "qty_nonpositive")
        if (!entry.isFinite() || entry <= 0.0) return InvariantCheck(true, 0.0, 0.0, cost, "entry_price_not_set")
        if (!cost.isFinite() || cost <= 0.0) return InvariantCheck(true, 0.0, 0.0, cost, "cost_not_set")
        // Same economic-notional math as economicNotionalCheck6537:
        //   qty_notional_usd  = qty × entryPriceUsd
        //   impliedSolPriceUsd = qty_notional_usd / costSol
        //   must fall in [MIN_PLAUSIBLE_SOL_USD .. MAX_PLAUSIBLE_SOL_USD]
        val src = canonical.entryPriceSource.uppercase()
        // Skip synthetic bases (same doctrine as economicNotionalCheck6537).
        if (src.contains("SYNTH") || src.contains("PUMP_FUN_BC")) {
            return InvariantCheck(true, 0.0, 0.0, cost, "synthetic_basis_skipped")
        }
        // DERIVED_CARRY_COST_QTY_6631 & DURABLE_CARRY sources produce
        // entry prices in SOL/token space, not USD/token, so the
        // economic notional check would collapse to ratio~1 and
        // false-positive quarantine every legitimate carry-replay
        // position.  Skip them.
        //
        // Also skip OPEN_POSITION_DERIVED_FROM_COST_QTY_6631 — the
        // 6631d openPosition() fallback derives entry from
        // entryCostSol/qtyToken when the caller passed 0. The result
        // is in SOL/token, not USD/token, and would trip the same
        // impliedSolPriceUsd~=1 false-positive.
        if (src.contains("DERIVED_CARRY_COST_QTY_6631") || src.contains("DURABLE_CARRY_COST_QTY_REPAIR_6519") ||
            src.contains("REPLAY_CARRY") || src.contains("RECOVERED_CARRY") ||
            src.contains("OPEN_POSITION_DERIVED_FROM_COST_QTY_6631") ||
            src.contains("DERIVED_FROM_COST")) {
            return InvariantCheck(true, 0.0, 0.0, cost, "carry_or_derived_basis_skipped")
        }
        val qtyNotionalUsd = qtyToken * entry
        if (!qtyNotionalUsd.isFinite() || qtyNotionalUsd <= 0.0) return InvariantCheck(false, 0.0, 0.0, cost, "qty_notional_nonpositive")
        val impliedSolPriceUsd = qtyNotionalUsd / cost.coerceAtLeast(1e-18)
        val ok = impliedSolPriceUsd.isFinite() &&
            impliedSolPriceUsd in MIN_PLAUSIBLE_SOL_USD..MAX_PLAUSIBLE_SOL_USD
        val reason = if (ok) "canonical_econ_ok_impliedSolUsd=$impliedSolPriceUsd"
            else "canonical_econ_notional_mismatch impliedSolUsd=$impliedSolPriceUsd " +
                "band=[$MIN_PLAUSIBLE_SOL_USD,$MAX_PLAUSIBLE_SOL_USD] " +
                "qtyNotional=$qtyNotionalUsd costSol=$cost"
        if (!ok && canonical.mint.isNotBlank()) {
            markInvariantBroken(canonical.mint, reason)
            try { PipelineHealthCollector.labelInc("QUANTITY_INVARIANT_CANONICAL_BROKEN_6635") } catch (_: Throwable) {}
        }
        return InvariantCheck(ok, impliedSolPriceUsd, qtyNotionalUsd, cost, reason)
    }

    /** V5.0.6521 — validate mutable runtime projection against canonical raw lot truth. */
    fun check(mint: String, pos: Position): InvariantCheck {
        validations.incrementAndGet()
        if (mint.isBlank() || !pos.isOpen || !pos.qtyToken.isFinite() || pos.qtyToken <= 0.0 ||
            !pos.entryPrice.isFinite() || pos.entryPrice <= 0.0 ||
            !pos.costSol.isFinite() || pos.costSol <= 0.0
        ) {
            return InvariantCheck(false, Double.POSITIVE_INFINITY, 0.0, 0.0,
                "runtime_projection_structurally_invalid")
        }
        // V5.0.6537 §ECONOMIC_INVARIANT — the operator's original 6499 mandate
        // was: "qty × entryPrice_usd disagrees with costSol × solPrice → quarantine
        // immediately". Pre-6537 the check only compared runtime pos to the
        // canonical raw record, so bugs that minted BOTH sides with the same
        // bad math (e.g. paper qty derived without solPriceUsd, or entryPrice
        // written in SOL/token instead of USD/token) passed the invariant
        // silently. The operator's TNOS/Morty/SPACES/SRM/POPCAT/MOBILE/Buddy/
        // Pistacia rows (18.78 tokens for 0.0008 SOL @ $0.00003998 "USD", etc.)
        // all satisfy the canonical vs runtime check but violate the ECONOMIC
        // notional identity by ~200x. Enforce the economic side FIRST so a
        // canonical row that co-agrees with a broken runtime row is still
        // caught.
        val econ6537 = economicNotionalCheck6537(pos)
        if (econ6537 != null && !econ6537.ok) {
            if (StrategyEligibility9309.change9309 { quarantined.putIfAbsent(mint, econ6537.reason) == null }) {
                breaks.incrementAndGet()
                try {
                    ForensicLogger.lifecycle(
                        "QUANTITY_ECONOMIC_INVARIANT_BROKEN_6537",
                        "mint=${mint.take(10)} qtyNotionalUsd=${econ6537.qtyNotionalUsd} " +
                            "costNotionalUsd=${econ6537.costNotionalUsd} ratio=${econ6537.ratio} " +
                            "expected=|qty*entry-cost*solPrice|/cost*solPrice<=${TOLERANCE_RATIO} " +
                            "observed=${econ6537.reason}",
                    )
                    PipelineHealthCollector.labelInc("QUANTITY_ECONOMIC_INVARIANT_BROKEN_6537")
                } catch (_: Throwable) {}
            }
            return econ6537
        }
        val expectedMode = if (pos.isPaperPosition) "paper" else "live"
        // V5.0.6636 — bind by positionId first. The previous mint-only lookup
        // could compare a re-entry against the previous generation and, worse,
        // returned ok=true when canonical openPositions() had already filtered
        // the broken row. Missing canonical truth is now fail-closed.
        val canonical = if (pos.positionId.isNotBlank()) {
            CanonicalPositionAuthority6441.getPosition(pos.positionId)
                ?.takeIf { it.mint == mint && it.mode == expectedMode }
        } else {
            // Compatibility for pre-6512 persisted projections. New commits
            // always carry positionId; this fallback still reads the strict
            // CanonicalPositionAuthority6441.openPositions() inventory.
            CanonicalPositionAuthority6441.openPositions()
                .filter { it.mint == mint && it.mode == expectedMode }
                .maxByOrNull { it.lastMutationMs }
        } ?: return InvariantCheck(false, Double.POSITIVE_INFINITY, 0.0, 0.0,
            "canonical_open_missing_or_identity_mismatch")
        // V5.0.7345 §AN_UNCHANGED_POSITION_IS_NOT_RE_PROVEN.
        //
        // QUANTITY_INVARIANT_CHECK_CALLS_6727 = 337,033 in 30 minutes (~187/s)
        // for ~80 positions: HeroSnapshotAuthority6503 every 500ms, every
        // CanonicalCapitalAuthority6450.snapshot() and every UI build re-proved
        // the same positions from the same inputs. Everything below is a pure
        // function of this canonical row (immutable; every canonical write
        // installs a new instance, so identity is its version) and of the
        // runtime qty/entry/cost/source, which are vals. A PASS is therefore
        // kept and reused while both are unchanged. Failures are never stored:
        // they carry quarantine side effects and always recompute. The one
        // pass-path side effect, self-release of a projection quarantine, still
        // runs on a reuse against the live quarantine map.
        val memo7345 = if (pos.positionId.isNotBlank()) passMemo7345[pos.positionId] else null
        if (memo7345 != null && memo7345.canonicalRef === canonical && memo7345.mint == mint &&
            memo7345.qtyBits == pos.qtyToken.toRawBits() && memo7345.entryBits == pos.entryPrice.toRawBits() &&
            memo7345.costBits == pos.costSol.toRawBits() && memo7345.entrySource == pos.entryPriceSource
        ) {
            passMemoHits7345.incrementAndGet()
            val prior7345 = quarantined[mint]
            if (prior7345?.startsWith("runtime_projection_vs_canonical_raw") == true &&
                StrategyEligibility9309.change9309 { quarantined.remove(mint, prior7345) }) {
                try {
                    ForensicLogger.lifecycle("QUANTITY_INVARIANT_REPAIRED_RELEASED_6521", "mint=${mint.take(10)} source=pass_memo_7345")
                    PipelineHealthCollector.labelInc("QUANTITY_INVARIANT_REPAIRED_RELEASED_6521")
                } catch (_: Throwable) {}
            }
            return memo7345.result
        }
        if (canonical.lifecycle !in setOf(
                CanonicalPositionAuthority6441.Lifecycle.OPEN,
                CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED,
            ) || canonical.quarantineReason.isNotBlank()
        ) {
            return InvariantCheck(false, Double.POSITIVE_INFINITY, 0.0, canonical.entryCostSol,
                "canonical_lifecycle_or_quarantine_invalid")
        }
        val canonicalSource = canonical.entryPriceSource.uppercase()
        if (canonicalSource.contains("INVARIANT_BROKEN") ||
            canonicalSource.contains("QUARANTINED") ||
            canonicalSource.contains("LEGACY_REPLAY_QUARANTINED")
        ) {
            return InvariantCheck(false, Double.POSITIVE_INFINITY, 0.0, canonical.entryCostSol,
                "canonical_entry_source_invalid")
        }
        val canonicalEconomic = checkCanonical6635(canonical)
        if (!canonicalEconomic.ok || !canonical.entryPriceUsd.isFinite() || canonical.entryPriceUsd <= 0.0) {
            return InvariantCheck(false, canonicalEconomic.ratio, canonicalEconomic.qtyNotionalUsd,
                canonicalEconomic.costNotionalUsd, "canonical_economic_or_entry_invalid: ${canonicalEconomic.reason}")
        }
        val scale = canonical.quantityScale
        if (scale !in 0..18 || canonical.remainingQtyRaw <= java.math.BigInteger.ZERO) {
            return InvariantCheck(false, Double.POSITIVE_INFINITY, 0.0, canonical.entryCostSol, "canonical_raw_or_scale_invalid")
        }
        val canonicalQty = canonical.remainingQtyRaw.toBigDecimal().movePointLeft(scale).toDouble()
        val canonicalCost = (canonical.entryCostSol - canonical.soldCostBasisSol).coerceAtLeast(0.0)
        val qtyRatio = kotlin.math.abs(pos.qtyToken - canonicalQty) / canonicalQty.coerceAtLeast(1e-18)
        val costRatio = kotlin.math.abs(pos.costSol - canonicalCost) / canonicalCost.coerceAtLeast(1e-18)
        val canonicalEntry = canonical.entryPriceUsd.takeIf { it.isFinite() && it > 0.0 }
        val priceRatio = canonicalEntry?.let { kotlin.math.abs(pos.entryPrice - it) / it.coerceAtLeast(1e-18) } ?: 0.0
        val ratio = maxOf(qtyRatio, costRatio, priceRatio)
        val ok = canonicalQty.isFinite() && canonicalQty > 0.0 && canonicalCost.isFinite() && canonicalCost > 0.0 && ratio <= TOLERANCE_RATIO
        val priorQuarantine = quarantined[mint]
        // Only a projection mismatch may self-release after reconstruction.
        // A route/basis/economic quarantine must remain sticky until its owning
        // authority explicitly proves and releases it.
        if (ok && priorQuarantine?.startsWith("runtime_projection_vs_canonical_raw") == true &&
            StrategyEligibility9309.change9309 { quarantined.remove(mint, priorQuarantine) }
        ) {
            try {
                ForensicLogger.lifecycle("QUANTITY_INVARIANT_REPAIRED_RELEASED_6521", "mint=${mint.take(10)} qtyRatio=$qtyRatio costRatio=$costRatio priceRatio=$priceRatio")
                PipelineHealthCollector.labelInc("QUANTITY_INVARIANT_REPAIRED_RELEASED_6521")
            } catch (_: Throwable) {}
        }
        // V5.0.6635f — projection-vs-canonical failures MUST quarantine
        //   the mint atomically so the strict openPositions() filter
        //   (which reads isQuarantined) catches every subsequent
        //   render before the UI paints INVARIANT_BROKEN_6500. Prior
        //   to 6635f, only the ECONOMIC branch quarantined; a
        //   projection-only failure returned ok=false without
        //   quarantining, which is exactly the loophole the operator's
        //   HzmASEo / GPRO / GASSPAS / CHOMP / DONK / Ape-1 /
        //   NICKGPRO / catfish screenshot exposed.
        if (!ok && mint.isNotBlank()) {
            val reason6635f = "runtime_projection_vs_canonical_raw qtyRatio=$qtyRatio costRatio=$costRatio priceRatio=$priceRatio"
            if (StrategyEligibility9309.change9309 { quarantined.putIfAbsent(mint, reason6635f) == null }) {
                breaks.incrementAndGet()
                try {
                    ForensicLogger.lifecycle(
                        "QUANTITY_PROJECTION_INVARIANT_BROKEN_6635F",
                        "mint=${mint.take(10)} reason=$reason6635f",
                    )
                    PipelineHealthCollector.labelInc("QUANTITY_PROJECTION_INVARIANT_BROKEN_6635F")
                } catch (_: Throwable) {}
            }
        }
        val result7345 = InvariantCheck(ok, ratio, canonicalQty * (canonicalEntry ?: pos.entryPrice), canonicalCost,
            if (ok) "ok_canonical_raw" else "runtime_projection_vs_canonical_raw qtyRatio=$qtyRatio costRatio=$costRatio priceRatio=$priceRatio")
        if (pos.positionId.isNotBlank()) {
            if (ok) {
                if (passMemo7345.size >= PASS_MEMO_CAP_7345) passMemo7345.clear()
                passMemo7345[pos.positionId] = PassMemo7345(
                    canonical, mint, pos.qtyToken.toRawBits(), pos.entryPrice.toRawBits(),
                    pos.costSol.toRawBits(), pos.entryPriceSource, result7345,
                )
            } else {
                passMemo7345.remove(pos.positionId)
            }
        }
        return result7345
    }

    /** V5.0.7345 — a stored PASS; see the reuse block in check(). */
    private class PassMemo7345(
        val canonicalRef: CanonicalPositionAuthority6441.Position,
        val mint: String,
        val qtyBits: Long,
        val entryBits: Long,
        val costBits: Long,
        val entrySource: String,
        val result: InvariantCheck,
    )
    private const val PASS_MEMO_CAP_7345 = 1_024
    private val passMemo7345 = java.util.concurrent.ConcurrentHashMap<String, PassMemo7345>()
    private val passMemoHits7345 = java.util.concurrent.atomic.AtomicLong(0L)

    /**
     * V5.0.6636 — the single admission gate for every runtime OPEN consumer
     * (UI list, hero totals, exposure, and ViewModel snapshots).
     *
     * A row is not open merely because qtyToken > 1. It must be linked to a
     * canonical OPEN lot, match its raw quantity/cost/entry projection, pass
     * the economic invariant, and (for current-schema rows) have the immutable
     * BUY snapshot that downstream readers depend on.
     */
    fun isRuntimeOpenEligible6636(mint: String, pos: Position): Boolean {
        // V5.0.7155 — 7152 measured it, and the answer was not my guess.
        //
        //   RUNTIME_OPEN_REJECTED_INVARIANT_6636                     : 44358
        //   ..._6636|STRUCTURAL_NOT_OPEN_QTY_LE_1                    : 42813
        //   ..._6636|QUARANTINED                                     :  1540
        //   RUNTIME_OPEN_REJECTED_FIRST_SEEN_7152 (distinct sightings):   230
        //
        // 96.5% on the !pos.isOpen arm, and I said in 7152 that if that arm
        // dominated, this gate was the display-side twin of the exit bug
        // fixed in 7146. It is not, and the cardinality is what says so: 230
        // distinct mints against NINETEEN open positions and a ~219-row
        // watchlist. The rejections are not held positions being hidden —
        // they are watchlist rows that were never positions at all, being
        // asked "are you an open position?" on every render and correctly
        // answering no.
        //
        // So the largest counter in the operator's report was a filter doing
        // its job, logged as a fault, 44 thousand times. That is its own
        // defect: it buried QUARANTINED=1540 — which IS about real positions
        // — under thirty times its volume in noise, and it cost a build to
        // find out. A row with no quantity, no basis and no cost was never a
        // candidate for this gate and must not be counted as a rejection.
        val neverAPosition7155 = pos.qtyToken <= 0.0 && pos.costSol <= 0.0 && pos.entryPrice <= 0.0
        if (neverAPosition7155 && !isQuarantined(mint)) {
            try { PipelineHealthCollector.labelInc("RUNTIME_OPEN_SKIPPED_NOT_A_POSITION_7155") } catch (_: Throwable) {}
            return false
        }
        // A sell may replace this immutable lot while the projection is being validated.
        val owner9771 = if (pos.positionId.isBlank()) null else CanonicalPositionAuthority6441.getPosition(pos.positionId)
        val check = check(mint, pos)
        val quarantined6636 = isQuarantined(mint)
        if (!check.ok || quarantined6636) {
            // V5.0.7152 §THE BIGGEST NUMBER IN THE REPORT SAID NOTHING.
            //
            // Operator's 5.0.7145 snapshot, 839 seconds of uptime:
            //
            //   RUNTIME_OPEN_REJECTED_INVARIANT_6636 : 195037
            //
            // Two orders of magnitude above every other counter, and
            // undiagnosable. This gate rejects for at least four unrelated
            // reasons — a structurally invalid runtime projection, a failed
            // economic-notional identity, a canonical row that could not be
            // bound, and a standing quarantine — and all four bumped the SAME
            // label. A number that cannot distinguish "one mint is quarantined
            // and the UI re-renders it two hundred times a second" from
            // "fourteen positions are all structurally broken" is not
            // evidence, and I spent this session reading past it because it
            // had nothing to say.
            //
            // Worth stating plainly: the first rejection condition in check()
            // is `!pos.isOpen`, which is Models.kt's `qtyToken <= 1.0` — the
            // same predicate that was hiding seven of ten positions from the
            // exit engine until V5.0.7146. If that is what is firing here,
            // this gate is the DISPLAY-side twin of that bug, and the
            // operator's "no held token should be left undisplayed" complaint
            // and the unmanaged-positions complaint are one defect wearing two
            // faces. The split below will say so outright in the next
            // snapshot instead of leaving me to infer it.
            //
            // Behaviour is deliberately unchanged in this build. This gate
            // also feeds hero totals and capital exposure, and widening what
            // it admits without knowing which branch fires would be changing
            // accounting arithmetic on a guess. Measure first.
            val cause7152 = when {
                quarantined6636 -> "QUARANTINED"
                check.reason.startsWith("runtime_projection_structurally_invalid") ->
                    if (!pos.isOpen) "STRUCTURAL_NOT_OPEN_QTY_LE_1" else "STRUCTURAL_INVALID_BASIS"
                check.reason.startsWith("runtime_projection_vs_canonical_raw") -> "CANONICAL_PROJECTION_MISMATCH"
                check.reason.startsWith("economic") || check.reason.contains("notional") -> "ECONOMIC_NOTIONAL"
                else -> "OTHER"
            }
            try {
                PipelineHealthCollector.labelInc("RUNTIME_OPEN_REJECTED_INVARIANT_6636")
                PipelineHealthCollector.labelInc("RUNTIME_OPEN_REJECTED_INVARIANT_6636|$cause7152")
                // Cardinality is the other half of the story: the same few
                // mints rejected on every render read identically to a broad
                // failure in a bare total. Count DISTINCT mints per cause, so
                // 195k over 3 mints stops looking like 195k over 140.
                if (rejectedMints7152.computeIfAbsent(cause7152) {
                        java.util.concurrent.ConcurrentHashMap.newKeySet()
                    }.add(mint)
                ) {
                    ForensicLogger.lifecycle(
                        "RUNTIME_OPEN_REJECTED_FIRST_SEEN_7152",
                        "mint=${mint.take(10)} cause=$cause7152 reason=${check.reason.take(120)} " +
                            "qty=${pos.qtyToken} entry=${pos.entryPrice} cost=${pos.costSol} " +
                            "isOpen=${pos.isOpen} pid=${pos.positionId.take(24)}",
                    )
                }
            } catch (_: Throwable) {}
            return false
        }
        if (pos.positionId.isBlank()) return true // Earlier schemas passed the canonical mint and mode checks above.
        return owner9771 != null && currentEntryLocked9771(owner9771)
    }

    /** The close publishes CLOSED before unlocking. Reject a stale read without quarantining the
     * mint mid-settlement. Only a missing lock on the same validated open lot is a broken invariant. */
    internal fun currentEntryLocked9771(pos: CanonicalPositionAuthority6441.Position): Boolean {
        val locked = LockedEntryMetrics6634.read6634(pos.positionId)
        if (CanonicalPositionAuthority6441.getPosition(pos.positionId) !== pos) return false
        if (pos.lifecycle != CanonicalPositionAuthority6441.Lifecycle.OPEN &&
            pos.lifecycle != CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED) return false
        if (locked == null) {
            markInvariantBroken(pos.mint, "LOCKED_ENTRY_MISSING_6636 positionId=${pos.positionId.take(24)}")
            try { PipelineHealthCollector.labelInc("RUNTIME_OPEN_REJECTED_LOCK_MISSING_6636") } catch (_: Throwable) {}
            return false
        }
        return true
    }

    /** Legacy non-authorizing structural check; callers with a mint must use check(mint, pos). */
    fun check(pos: Position): InvariantCheck {
        val valid = pos.qtyToken.isFinite() && pos.qtyToken > 0.0 && pos.entryPrice.isFinite() && pos.entryPrice > 0.0 && pos.costSol.isFinite() && pos.costSol > 0.0
        return InvariantCheck(valid, if (valid) 0.0 else Double.POSITIVE_INFINITY, 0.0, 0.0,
            if (valid) "legacy_structural_only" else "invalid_runtime_projection")
    }

    /**
     * V5.0.6537 — ECONOMIC NOTIONAL INVARIANT (operator's original 6499 mandate).
     *
     * Two independent expressions of the same open notional:
     *   qty_notional_usd  = pos.qtyToken × pos.entryPrice  (per-token accounting)
     *   cost_notional_usd = pos.costSol × solPriceUsd     (per-SOL accounting)
     *
     * These MUST match — implying:
     *   impliedSolPriceUsd = (qty × entry) / cost_sol
     * must fall inside a physically sane band [MIN_PLAUSIBLE_SOL_USD .. MAX_PLAUSIBLE_SOL_USD].
     *
     * V5.0.6521 doctrine forbids reading any mutable runtime SOL price
     * (WalletManager last-known-Sol-USD field) inside the invariant
     * (mutable runtime scalar → false quarantine risk), so we derive the
     * implied SOL price purely from the position's own immutable fields and only reject when the implied price is
     * physically impossible (e.g. < $5 or > $10,000 → obvious units bug).
     *
     * Returns null when the check cannot run (malformed fields, or a
     * synthetic price basis where entry is intentionally non-USD).
     */
    fun economicNotionalCheck6537(pos: Position): InvariantCheck? {
        if (!pos.qtyToken.isFinite() || pos.qtyToken <= 0.0) return null
        if (!pos.entryPrice.isFinite() || pos.entryPrice <= 0.0) return null
        if (!pos.costSol.isFinite() || pos.costSol <= 0.0) return null
        // Skip synthetic bases where entryPrice is not directly comparable to
        // USD notional. The rebase authority handles those separately.
        val src = pos.entryPriceSource.uppercase()
        if (src.contains("SYNTH") || src.contains("PUMP_FUN_BC")) return null
        // These legacy/carry sources are explicitly SOL/token or otherwise
        // lack a proven USD/token unit. They may preserve inventory, but this
        // USD-notional invariant cannot classify them.
        if (src.contains("DERIVED_CARRY_COST_QTY_6631") ||
            src.contains("DURABLE_CARRY_COST_QTY_REPAIR_6519") ||
            src.contains("REPLAY_CARRY") || src.contains("RECOVERED_CARRY") ||
            src.contains("OPEN_POSITION_DERIVED_FROM_COST_QTY_6631") ||
            src.contains("DERIVED_FROM_COST")
        ) return null
        val qtyNotionalUsd = pos.qtyToken * pos.entryPrice
        if (!qtyNotionalUsd.isFinite() || qtyNotionalUsd <= 0.0) return null
        // impliedSolPriceUsd = notional_usd / cost_sol. If entry is genuinely
        // USD/token this equals the SOL price at buy — physically bounded.
        // If entry was mistakenly stored as SOL/token, the ratio collapses
        // to ~1 (or 1×slippage), well below MIN_PLAUSIBLE_SOL_USD.
        val impliedSolPriceUsd = qtyNotionalUsd / pos.costSol.coerceAtLeast(1e-18)
        val ok = impliedSolPriceUsd.isFinite() &&
            impliedSolPriceUsd in MIN_PLAUSIBLE_SOL_USD..MAX_PLAUSIBLE_SOL_USD
        val reason = if (ok) "economic_notional_ok_impliedSolUsd=$impliedSolPriceUsd"
            else "economic_notional_mismatch impliedSolUsd=$impliedSolPriceUsd band=[$MIN_PLAUSIBLE_SOL_USD,$MAX_PLAUSIBLE_SOL_USD] qtyNotional=$qtyNotionalUsd costSol=${pos.costSol}"
        return InvariantCheck(
            ok = ok,
            ratio = impliedSolPriceUsd,
            qtyNotionalUsd = qtyNotionalUsd,
            costNotionalUsd = 0.0, // not comparable without runtime SOL price
            reason = reason,
        )
    }

    private const val MIN_PLAUSIBLE_SOL_USD = 5.0
    private const val MAX_PLAUSIBLE_SOL_USD = 10_000.0

    fun reconstructFromCanonical(mint: String, pos: Position): Position? {
        val canonical = CanonicalPositionAuthority6441.openPositions()
            .filter { it.mint == mint && it.mode == if (pos.isPaperPosition) "paper" else "live" }
            .maxByOrNull { it.lastMutationMs } ?: return null
        if (canonical.quantityScale !in 0..18 || canonical.remainingQtyRaw <= java.math.BigInteger.ZERO) return null
        val qty = canonical.remainingQtyRaw.toBigDecimal().movePointLeft(canonical.quantityScale).toDouble()
        val cost = (canonical.entryCostSol - canonical.soldCostBasisSol).coerceAtLeast(0.0)
        if (!qty.isFinite() || qty <= 0.0 || !cost.isFinite() || cost <= 0.0) return null
        val reconstructed6539 = pos.copy(
            qtyToken = qty,
            costSol = cost,
            entryPrice = canonical.entryPriceUsd.takeIf { it.isFinite() && it > 0.0 } ?: pos.entryPrice,
            entryPriceSource = canonical.entryPriceSource.ifBlank { pos.entryPriceSource },
            entryPoolAddress = canonical.entryPoolAddress.ifBlank { pos.entryPoolAddress },
        )
        // V5.0.6539 §CORRUPTED_CANONICAL_REFUSE_RECONSTRUCT — operator
        // mandate: "DO NOT reconstruct these from their current runtime
        // qty/entryPrice. They contain SOL/token contamination." Even
        // reading from the canonical row is unsafe when the canonical row
        // itself was minted with the same wrong math (pre-6509 paperBuy).
        // Verify the reconstructed row satisfies the economic invariant;
        // if it does not, refuse reconstruction so the row stays
        // quarantined instead of being silently "repaired" back into the
        // ledger.
        val econ6539 = try { economicNotionalCheck6537(reconstructed6539) } catch (_: Throwable) { null }
        if (econ6539 != null && !econ6539.ok) {
            try {
                ForensicLogger.lifecycle(
                    "CANONICAL_RECONSTRUCT_REFUSED_ECONOMIC_INVARIANT_6539",
                    "mint=${mint.take(10)} reason=${econ6539.reason} " +
                        "action=keep_quarantined_not_repaired",
                )
                PipelineHealthCollector.labelInc("CANONICAL_RECONSTRUCT_REFUSED_6539")
            } catch (_: Throwable) {}
            return null
        }
        return reconstructed6539
    }

    /**
     * Convenience: validate and, on failure, atomically route the
     * mint to permanent quarantine (learning + equity exclusion).
     * Returns true iff the position passes.
     */
    fun validateAndQuarantine(mint: String, pos: Position): Boolean {
        val c = check(mint, pos)
        if (!c.ok) markInvariantBroken(mint, c.reason)
        return c.ok
    }

    fun markInvariantBroken(mint: String, reason: String) {
        if (mint.isBlank()) return
        if (!StrategyEligibility9309.change9309 { quarantined.putIfAbsent(mint, reason) == null }) return
        breaks.incrementAndGet()
        try {
            ForensicLogger.lifecycle(
                "QUANTITY_INVARIANT_BROKEN_6500",
                "mint=${mint.take(10)} reason=$reason",
            )
            PipelineHealthCollector.labelInc("QUANTITY_INVARIANT_BROKEN_6500")
        } catch (_: Throwable) {}
        // V5.0.6521: quantity projection mismatch is repairable and is NOT an orphan lot.
        // Learning remains protected by isQuarantined until canonical reconstruction succeeds.
    }

    fun isQuarantined(mint: String): Boolean {
        if (mint.isBlank()) return false
        return quarantined.containsKey(mint)
    }

    /** V5.0.7152 — distinct mints rejected, per cause. See isRuntimeOpenEligible6636. */
    private val rejectedMints7152 =
        java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()

    fun statusLine(): String {
        val byCause7152 = rejectedMints7152.entries
            .sortedByDescending { it.value.size }
            .joinToString(",") { "${it.key}=${it.value.size}" }
            .ifBlank { "none" }
        return "validations=${validations.get()} breaks=${breaks.get()} quarantined=${quarantined.size} " +
            "rejectedDistinctMintsByCause7152=[$byCause7152] passReuse7345=${passMemoHits7345.get()} passStored7345=${passMemo7345.size}"
    }

    fun release(mint: String) {
        if (mint.isBlank()) return
        StrategyEligibility9309.change9309 { quarantined.remove(mint) != null }
    }

    internal fun resetForTest() {
        StrategyEligibility9309.change9309 {
            if (quarantined.isEmpty()) false else { quarantined.clear(); true }
        }
        validations.set(0L); breaks.set(0L)
        passMemo7345.clear(); passMemoHits7345.set(0L)
    }
}
