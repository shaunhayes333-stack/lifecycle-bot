package com.lifecyclebot.perps

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Positions
import com.lifecyclebot.engine.truth.WholePositionEconomics7835
import com.lifecyclebot.perps.crypto.brain.CryptoOutcome8535
import java.util.concurrent.ConcurrentMap
import java.math.BigInteger

/** Consume the existing local position once, after its exact economic owner is terminal. */
internal object CryptoCloseOutcome9320 {
    class CloseLease internal constructor(val positionId: String)
    private val active = HashMap<String, CloseLease>()
    fun begin(positionId: String): CloseLease? = synchronized(active) {
        if (active.containsKey(positionId)) null else CloseLease(positionId).also { active[positionId] = it }
    }
    fun end(lease: CloseLease) = synchronized(active) { active.remove(lease.positionId, lease); Unit }

    /** Terminal housekeeping cannot steal the local lot from its still-running close. */
    fun <T> prune(local: ConcurrentMap<String, T>, positionId: String, lease: CloseLease?,
                  sameLot: (T) -> Boolean, removeSecondary: () -> Unit): Boolean = synchronized(active) {
        if (active[positionId]?.let { it !== lease } == true) return@synchronized false
        var removed = false
        local.computeIfPresent(positionId) { _, current ->
            if (!sameLot(current)) current else { removeSecondary(); removed = true; null }
        }
        removed
    }

    /** Price/peak writers update only a still-owned lot, preserving a concurrent partial's basis. */
    fun <T> update(local: ConcurrentMap<String, T>, positionId: String, sameLot: (T) -> Boolean,
                   transform: (T) -> T, publishSecondary: (T) -> Unit): T? {
        var result: T? = null
        local.computeIfPresent(positionId) { _, current ->
            if (!sameLot(current)) current else transform(current).also { publishSecondary(it); result = it }
        }
        return result
    }

    /** Rehydration reads current canonical ownership while close acquisition is excluded. */
    fun <T> restore(local: ConcurrentMap<String, T>, positionId: String, stillOpen: () -> Boolean,
                    create: () -> T, publishSecondary: (T) -> Unit): Boolean = synchronized(active) {
        if (active.containsKey(positionId) || !stillOpen()) return@synchronized false
        var added = false
        local.computeIfAbsent(positionId) { create().also { publishSecondary(it); added = true } }
        added
    }

    data class LiveLeg(val signature: String, val proceedsSol: Double, val soldQtyRaw: BigInteger,
                       val soldCostBasisSol: Double, val feesSol: Double, val netSol: Double, val returnPct: Double)

    /** Queue acceptance is not durability. Retain the local outcome for an ordinary later close pass. */
    fun journalReady(isDurable: () -> Boolean, projectExactReceipt: () -> Unit): Boolean {
        if (isDurable()) return true
        return try { projectExactReceipt(); isDurable() } catch (_: Exception) { false }
    }

    /** Journal one confirmed leg; whole-position learners use [Consumed.economics] instead. */
    fun liveLeg(canonical: Positions.Position?, positionId: String, signature: String?, proceedsSol: Double,
                soldQtyRaw: BigInteger, soldCostBasisSol: Double, feesSol: Double): LiveLeg? {
        if (canonical == null || canonical.positionId != positionId || !canonical.mode.equals("live", true) ||
            canonical.lifecycle != Positions.Lifecycle.CLOSED || canonical.remainingQtyRaw.signum() != 0 ||
            signature.isNullOrBlank() || soldQtyRaw.signum() <= 0 || soldQtyRaw > canonical.originalQtyRaw ||
            !proceedsSol.isFinite() || proceedsSol < 0.0 || !soldCostBasisSol.isFinite() || soldCostBasisSol <= 0.0 ||
            soldCostBasisSol > canonical.entryCostSol || !feesSol.isFinite() || feesSol < 0.0) return null
        val net = proceedsSol - soldCostBasisSol - feesSol
        val pct = net / soldCostBasisSol * 100.0
        if (!net.isFinite() || !pct.isFinite()) return null
        return LiveLeg(signature, proceedsSol, soldQtyRaw, soldCostBasisSol, feesSol, net, pct)
    }

    data class Consumed<T>(val local: T, val canonical: Positions.Position,
                           val economics: WholePositionEconomics7835.Outcome,
                           val kind: CryptoOutcome8535.Kind)

    fun <T> consume(local: ConcurrentMap<String, T>, positionId: String, paper: Boolean,
                    canonical: Positions.Position?, sameLot: (T) -> Boolean,
                    removeSecondary: () -> Unit): Consumed<T>? {
        if (canonical == null || canonical.positionId != positionId ||
            !canonical.mode.equals(if (paper) "paper" else "live", true) ||
            canonical.lifecycle != Positions.Lifecycle.CLOSED || canonical.remainingQtyRaw.signum() != 0) return null
        val economics = try { WholePositionEconomics7835.from(canonical) } catch (_: IllegalArgumentException) { return null }
        if (!economics.netSol.isFinite() || !economics.returnPct.isFinite() || economics.feesSol < 0.0) return null
        var consumed: Consumed<T>? = null
        local.computeIfPresent(positionId) { _, current ->
            if (!sameLot(current)) current else {
                removeSecondary()
                consumed = Consumed(current, canonical, economics, CryptoOutcome8535.classify(economics.returnPct))
                null
            }
        }
        return consumed
    }

    /** Publish a committed partial under the same map key lock; a late partial cannot recreate a consumed close. */
    fun <T> partial(local: ConcurrentMap<String, T>, positionId: String, paper: Boolean,
                    canonical: Positions.Position?, sameLot: (T) -> Boolean,
                    update: (T, Double) -> T, publishSecondary: (T) -> Unit): Boolean {
        if (canonical == null || canonical.positionId != positionId ||
            !canonical.mode.equals(if (paper) "paper" else "live", true) ||
            canonical.lifecycle != Positions.Lifecycle.PARTIALLY_CLOSED || canonical.remainingQtyRaw.signum() <= 0) return false
        val remaining = canonical.entryCostSol - canonical.soldCostBasisSol
        if (!remaining.isFinite() || remaining <= 0.0) return false
        var applied = false
        local.computeIfPresent(positionId) { _, current ->
            if (!sameLot(current)) current else update(current, remaining).also {
                publishSecondary(it)
                applied = true
            }
        }
        return applied
    }
}
