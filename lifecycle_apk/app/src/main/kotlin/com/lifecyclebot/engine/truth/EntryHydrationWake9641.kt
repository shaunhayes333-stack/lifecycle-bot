package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9641 §PAIR_HYDRATION_MUST_HAND_ITS_ANSWER_BACK.
 *
 * A no-pair entry pass returns before every lane while [BotService]'s provider cascade runs off-lease. Before 9641 the
 * cascade could commit a provider price to the exact [TokenState], then discard its Boolean result and finish without
 * asking the coin to run again. The mint waited for an unrelated supervisor visit even though the missing causal input
 * was already present.
 *
 * This object decides only whether the hydration accepted a *new usable price*. It grants no admission or execution
 * authority. BotService additionally requires the captured runtime generation, mode and TokenState identity to remain
 * current before it sends the exact mint through the ordinary full pipeline. Unchanged, missing and stale answers are
 * counted and do not wake anything.
 */
object EntryHydrationWake9641 {
    data class Snapshot9641(
        val revision: Long,
        val priceUsd: Double,
        val priceObservedAtMs: Long,
    )

    enum class Outcome9641 { ADVANCED, UNCHANGED, NO_USABLE_PRICE }

    private val completed = AtomicLong(0L)
    private val advanced = AtomicLong(0L)
    private val unchanged = AtomicLong(0L)
    private val noUsablePrice = AtomicLong(0L)
    private val rerun = AtomicLong(0L)
    private val staleGeneration = AtomicLong(0L)
    private val modeChanged = AtomicLong(0L)
    private val tokenReplaced = AtomicLong(0L)
    private val runtimeStopped = AtomicLong(0L)
    private val strictDeadlinePassed = AtomicLong(0L)
    private val noOpenHeardClock = AtomicLong(0L)

    fun snapshot9641(ts: TokenState): Snapshot9641 = Snapshot9641(
        revision = FeatureRevision8283.revision8283(ts.mint),
        priceUsd = ts.lastPrice,
        priceObservedAtMs = ts.lastPriceUpdate,
    )

    /** Pure classification: only a newly accepted positive finite price can advance a pre-lane pair wait. */
    internal fun outcome9641(before: Snapshot9641, after: Snapshot9641): Outcome9641 {
        if (!after.priceUsd.isFinite() || after.priceUsd <= 0.0 || after.priceObservedAtMs <= 0L)
            return Outcome9641.NO_USABLE_PRICE
        val beforeUsable = before.priceUsd.isFinite() && before.priceUsd > 0.0 && before.priceObservedAtMs > 0L
        // Revision includes unrelated pool, safety and flow writes. Only the price itself
        // can end a price wait. Accept same-clock corrections but never an older sample.
        val changed = !beforeUsable || after.priceObservedAtMs > before.priceObservedAtMs ||
            (after.priceObservedAtMs == before.priceObservedAtMs && after.priceUsd != before.priceUsd)
        return if (changed) Outcome9641.ADVANCED else Outcome9641.UNCHANGED
    }

    fun completed9641(before: Snapshot9641, after: Snapshot9641): Outcome9641 {
        completed.incrementAndGet()
        return outcome9641(before, after).also {
            when (it) {
                Outcome9641.ADVANCED -> advanced.incrementAndGet()
                Outcome9641.UNCHANGED -> unchanged.incrementAndGet()
                Outcome9641.NO_USABLE_PRICE -> noUsablePrice.incrementAndGet()
            }
        }
    }

    fun noteRerun9641() { rerun.incrementAndGet() }
    fun noteStaleGeneration9641() { staleGeneration.incrementAndGet() }
    fun noteModeChanged9641() { modeChanged.incrementAndGet() }
    fun noteTokenReplaced9641() { tokenReplaced.incrementAndGet() }
    fun noteRuntimeStopped9641() { runtimeStopped.incrementAndGet() }
    fun noteStrictDeadlinePassed9642() { strictDeadlinePassed.incrementAndGet() }
    fun noteNoOpenHeardClock9642() { noOpenHeardClock.incrementAndGet() }

    fun line9641(): String = "entryHydrationWake9641{completed=${completed.get()} advanced=${advanced.get()} " +
        "unchanged=${unchanged.get()} noUsablePrice=${noUsablePrice.get()} rerun=${rerun.get()} " +
        "refused{generation=${staleGeneration.get()} mode=${modeChanged.get()} token=${tokenReplaced.get()} " +
        "stopped=${runtimeStopped.get()} strictDeadline=${strictDeadlinePassed.get()} " +
        "noOpenClock=${noOpenHeardClock.get()}} rule=new accepted price; current unresolved heard clock; " +
        "same generation/mode/token; full gates rerun}"

    internal fun clearForTest9641() {
        listOf(completed, advanced, unchanged, noUsablePrice, rerun, staleGeneration, modeChanged,
            tokenReplaced, runtimeStopped, strictDeadlinePassed, noOpenHeardClock).forEach { it.set(0L) }
    }
}
