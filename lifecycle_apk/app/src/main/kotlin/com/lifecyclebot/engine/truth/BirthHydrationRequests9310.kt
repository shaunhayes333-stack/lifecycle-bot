package com.lifecyclebot.engine.truth

/**
 * One queued/running birth read per mint. A later launch-facts request promotes the same work;
 * if its birth-only pass has already started, completion returns one continuation for the same
 * bounded executor. There is no independent retry loop and a stale completion cannot erase a
 * replacement request.
 */
internal class BirthHydrationRequests9310(private val prioritize: (Ticket) -> Unit = {}) {
    internal class Ticket(val mint: String, launchFacts: Boolean, generation: Long, recheck: Boolean) {
        @Volatile internal var launchFactsWanted = launchFacts
        internal var launchFactsStartedGeneration: Long? = null
        internal var generation = generation
        @Volatile internal var recheck = recheck
    }
    internal data class Purpose(val launchFacts: Boolean, val generation: Long)
    private val held = HashMap<String, Ticket>()

    @Synchronized fun admit(mint: String, launchFacts: Boolean, generation: Long, recheck: Boolean = false): Ticket? {
        held[mint]?.let {
            if (!recheck) prioritizeLive(it, launchFacts, generation)
            return null
        }
        return Ticket(mint, launchFacts, generation, recheck).also { held[mint] = it }
    }

    /** Upgrading work already in flight does not start a second read or spend a new cooldown slot. */
    @Synchronized fun promote(mint: String, generation: Long, launchFacts: Boolean = true): Boolean {
        val ticket = held[mint] ?: return false
        prioritizeLive(ticket, launchFacts, generation)
        return true
    }

    private fun prioritizeLive(ticket: Ticket, launchFacts: Boolean, generation: Long) {
        if (launchFacts) {
            ticket.launchFactsWanted = true
            ticket.generation = generation
        }
        if (ticket.recheck) {
            ticket.recheck = false
            prioritize(ticket)
        }
    }

    @Synchronized fun begin(ticket: Ticket): Purpose? {
        if (held[ticket.mint] !== ticket) return null
        val facts = ticket.launchFactsWanted
        if (facts) ticket.launchFactsStartedGeneration = ticket.generation
        return Purpose(facts, ticket.generation)
    }

    /** True means the birth pass was promoted while running: queue its one facts pass. */
    @Synchronized fun finish(ticket: Ticket): Boolean {
        if (held[ticket.mint] !== ticket) return false
        if (ticket.launchFactsWanted && ticket.launchFactsStartedGeneration != ticket.generation) return true
        held.remove(ticket.mint)
        return false
    }

    @Synchronized fun drop(ticket: Ticket) {
        if (held[ticket.mint] === ticket) held.remove(ticket.mint)
    }

    @Synchronized operator fun contains(mint: String): Boolean = held.containsKey(mint)
    val size: Int @Synchronized get() = held.size
}
