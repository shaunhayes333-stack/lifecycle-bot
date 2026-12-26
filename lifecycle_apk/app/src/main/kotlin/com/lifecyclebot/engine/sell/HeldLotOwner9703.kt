package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.PipelineHealthCollector
import com.lifecyclebot.engine.truth.CanonicalTokenAmount
import com.lifecyclebot.engine.truth.IdempotencyKeyStore6437
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Authority
import com.lifecyclebot.network.SignedTxLedger8085

/**
 * V5.0.9703 — a sale rebuilt from the wallet names the lot it is selling.
 *
 * 23 Dec, 5.0.9700, FKw3bY: the buy confirmed at 21:30:57 and its own position was installed 11 s later. In that gap an exit
 * found an empty runtime row and rebuilt it from the wallet with a quantity and no position id. The buy's callback then saw a
 * funded row that was not its own and stood down, so the fill was never proven, its receipt never written (the journal was
 * backfilled) and the stop was refused REJECTED_BLANK_ID three times while the coin fell. The reservation it belonged to was
 * on the books the whole time.
 *
 * The owner is the mint's one live lot whose quantity is the wallet's, or, when no lot is funded yet, the one reservation
 * whose own buy the chain has confirmed. Two candidates, a foreign quantity or an unconfirmed buy name nobody.
 */
internal object HeldLotOwner9703 {
    /** Pure. [funded] = live lots with quantity, [pending] = live reservations; both already exclude trader-owned rows. */
    fun choose(mint: String, held: CanonicalTokenAmount, funded: List<Authority.Position>,
               pending: List<Authority.Position>, buyConfirmed: Boolean): Authority.Position? {
        fun ours(p: Authority.Position) = p.mint == mint && p.mode.equals("live", true) && p.positionId.isNotBlank()
        if (mint.isBlank() || held.raw.signum() <= 0) return null
        val lots = funded.filter { ours(it) && it.remainingQtyRaw.signum() > 0 }
        if (lots.isNotEmpty()) return lots.singleOrNull()
            ?.takeIf { it.remainingQtyRaw == held.raw && it.quantityScale == held.decimals }
        return if (buyConfirmed) pending.filter(::ours).singleOrNull() else null
    }

    /**
     * V5.0.9746 — POP (2JEc4y, 26 Dec, live): its row was rebuilt from the wallet before the buy was on the books, so no owner was
     * found, and the owner is looked for only while a row is empty. Its stop was refused REJECTED_BLANK_ID at 0.2 s and 32 s and
     * sold at 305 s, triggered at -1.9 % and booked at -21.5 %. Every sale of a live row without an id asks again, from the wallet's
     * own quantity. Only the id and an unknown cost are filled in: the row's clock is what the running sale knows it by.
     */
    fun nameRow9746(ts: com.lifecyclebot.data.TokenState, held: () -> CanonicalTokenAmount?) {
        val requested = ts.position
        if (requested.positionId.isNotBlank() || requested.isPaperPosition || !(requested.qtyToken > 0.0)) return
        // A balance read may finish after a partial or re-entry. Neither may inherit
        // the previous row's answer. Keep harmless updates to the same lot.
        fun stillRequested(row: com.lifecyclebot.data.Position) =
            row.positionId.isBlank() && row.qtyToken == requested.qtyToken && SellLot.matches(requested, row)
        val amount = try { held() } catch (_: Exception) { null } ?: return
        if (!stillRequested(ts.position)) return
        val lot = claim(ts.mint, ts.symbol, amount) ?: return
        synchronized(ts) {
            val row = ts.position
            if (!stillRequested(row)) return
            ts.position = row.copy(positionId = lot.positionId,
                costSol = row.costSol.takeIf { it > 0.0 } ?: lot.entryCostSol.takeIf { it.isFinite() && it > 0.0 } ?: row.costSol)
        }
        PipelineHealthCollector.labelInc("SALE_ROW_NAMED_9746")
    }

    /** Some routes carry only the attempt. An explicit foreign lot always contradicts it. */
    internal fun confirms9747(row: Authority.Position, attempt: String?, buy: SignedTxLedger8085.Entry): Boolean {
        if (buy.state != SignedTxLedger8085.State.CONFIRMED || buy.side != "BUY" || buy.mint != row.mint ||
            buy.signature.isBlank() || row.positionId.isBlank() || row.lifecycle != Authority.Lifecycle.PENDING_ENTRY ||
            row.mode != "live") return false
        if (buy.positionId.isNotBlank() && buy.positionId != row.positionId) return false
        if (!attempt.isNullOrBlank() && buy.intentId.isNotBlank()) return buy.intentId == attempt
        return buy.positionId == row.positionId
    }

    /** The owner of [held], placed under protective ownership first when it is still a reservation. Null leaves the row as it was. */
    fun claim(mint: String, symbol: String, held: CanonicalTokenAmount): Authority.Position? = try {
        val funded = Authority.protectiveInventory7807("live").filter {
            it.mint == mint && Authority.isMemeExecutorExit8866(it) && it.remainingQtyRaw.signum() > 0
        }
        val lot = if (funded.isNotEmpty()) choose(mint, held, funded, emptyList(), false)
            else resolvePending9747(mint, symbol, held)
        if (lot != null) PipelineHealthCollector.labelInc("WALLET_REHYDRATE_OWNED_BY_LOT_9703")
        lot
    } catch (_: Throwable) { null }

    private fun resolvePending9747(mint: String, symbol: String, held: CanonicalTokenAmount): Authority.Position? {
        if (mint.isBlank() || held.raw.signum() <= 0) return null
        val owner = Authority.pendingEntryPositions6461().singleOrNull {
            it.mint == mint && it.mode == "live" && it.positionId.isNotBlank() && Authority.isMemeExecutorExit8866(it)
        } ?: return null
        val history = SignedTxLedger8085.historyFor8090(mint)
        if (history.none { it.side == "BUY" && it.state == SignedTxLedger8085.State.CONFIRMED }) return null
        val attempt = Authority.pendingAttempt9747(owner) ?: IdempotencyKeyStore6437.buyAttempt9747(owner.runId, owner.positionId)
        if (history.none { confirms9747(owner, attempt, it) }) {
            PipelineHealthCollector.labelInc("SALE_PENDING_BUY_UNBOUND_9747")
            return null
        }
        val result = Authority.ensureProtectiveLiveOwnership7807(owner.positionId, mint, symbol, owner.lane, held.raw, held.decimals,
            owner.entryCostSol, owner.entryPriceUsd, "", "WALLET_REHYDRATE_9703", expectedPending9747 = owner)
        if (result != Authority.ProtectiveOwnership7807.ATTACHED_TO_EXISTING_ROW) return null
        return Authority.getPosition(owner.positionId)?.takeIf {
            it.remainingQtyRaw == held.raw && it.quantityScale == held.decimals && it.mint == mint && it.mode == "live"
        }
    }
}
