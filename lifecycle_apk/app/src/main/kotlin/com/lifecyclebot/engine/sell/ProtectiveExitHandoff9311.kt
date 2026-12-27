package com.lifecyclebot.engine.sell

import com.lifecyclebot.data.Position
import com.lifecyclebot.engine.truth.ProtectiveExitScheduler6450.TriggerKind
import java.util.concurrent.ConcurrentHashMap

/**
 * Owns work between a risk-clock latch and requestSell, before CloseLease exists.
 * Retry cadence is not a lease: a slow proof must not launch another proof every
 * two seconds. A claim survives until its worker actually finishes. A new runtime
 * or a new position has a different key; an old completion cannot release it.
 */
internal class ProtectiveExitHandoff9311 {
    data class Key(val mint: String, val positionId: String, val generation: Long, val paper: Boolean)
    data class Mark(val price: Double, val observedAtMs: Long, val source: String)
    data class Intent(val kind: TriggerKind, val triggerAtMs: Long, val mark: Mark)

    class Flight internal constructor(val key: Key, val lot: Position, val queuedAtMs: Long, intent: Intent) {
        private var current = intent

        @Synchronized fun snapshot(): Intent = current

        /** Atomically select the request reason after its required preflight. */
        @Synchronized fun readyForRequest(catastropheChecked: Boolean): Intent? =
            current.takeUnless { it.kind == TriggerKind.CATASTROPHE && !catastropheChecked }

        @Synchronized internal fun merge(next: Intent, nowMs: Long) {
            // A retry neither refreshes the original trigger nor downgrades a
            // catastrophe. Price, source and observation time move together.
            val kind = if (current.kind == TriggerKind.CATASTROPHE || next.kind == TriggerKind.CATASTROPHE)
                TriggerKind.CATASTROPHE else current.kind
            val mark = if (next.mark.observedAtMs > current.mark.observedAtMs && next.mark.observedAtMs <= nowMs &&
                next.mark.price.isFinite() && next.mark.price > 0.0) next.mark else current.mark
            current = Intent(kind, minOf(current.triggerAtMs, next.triggerAtMs), mark)
        }
    }

    private val flights = ConcurrentHashMap<Key, Flight>()

    /** Only the caller receiving a new Flight launches work; duplicates merge. */
    fun claim(key: Key, lot: Position, intent: Intent, nowMs: Long): Flight? {
        var created: Flight? = null
        flights.compute(key) { _, prior ->
            if (prior != null) prior.also { it.merge(intent, nowMs) }
            else Flight(key, lot, nowMs, intent).also { created = it }
        }
        return created
    }

    fun current(flight: Flight, lot: Position, generation: Long, paper: Boolean, running: Boolean): Boolean =
        running && generation == flight.key.generation && paper == flight.key.paper &&
            lot.isOpen && lot.isPaperPosition == flight.key.paper && lot.positionId == flight.key.positionId &&
            SellLot.matches(flight.lot, lot) && flights[flight.key] === flight

    fun release(flight: Flight) { flights.remove(flight.key, flight) }

    companion object {
        private const val CONTRADICTION_RATIO_9767 = 2.0

        /**
         * V5.0.9767 §A_CHECK_THAT_CANNOT_CHANGE_THE_ANSWER_IS_ONLY_DELAY — HYP (DjoKmK), 28 Dec, 5.0.9763: its stop was decided
         * 209.7 s into the hold at -26.7 %, worsened to a catastrophe while the worker prepared, and waited 3.6 s before the sell
         * began; it filled at -40.8 %. The provider check can only refuse when a price is [CONTRADICTION_RATIO_9767] times the
         * mark. When the best price this lot ever saw is below that, no price it has traded at could refuse it, so the providers
         * are not asked. A lost or absurd mark (Bg91dS, -97 % on a coin still at its price) is far outside it and is still checked.
         */
        fun worthAsking9767(markPrice: Double, highestHeldPrice: Double, entryPrice: Double): Boolean {
            val best = maxOf(highestHeldPrice.takeIf { it.isFinite() } ?: 0.0, entryPrice.takeIf { it.isFinite() } ?: 0.0)
            return !(markPrice.isFinite() && markPrice > 0.0 && best > 0.0 && best / markPrice < CONTRADICTION_RATIO_9767)
        }

        /** A pre-collapse, future-dated or contested price cannot refute today's stop. */
        fun contradicts(mark: Mark, triggerAtMs: Long, price: Double?, observedAtMs: Long,
                        nowMs: Long, contested: Boolean = false): Boolean =
            !contested && mark.price.isFinite() && mark.price > 0.0 && price != null &&
                price.isFinite() && price > 0.0 && observedAtMs > 0L &&
                observedAtMs >= maxOf(triggerAtMs, mark.observedAtMs) &&
                nowMs - observedAtMs in 0L..30_000L && price / mark.price >= CONTRADICTION_RATIO_9767
    }
}
