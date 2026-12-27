package com.lifecyclebot.engine.truth

/**
 * One queued/running birth read per mint. A later launch-facts request promotes the same work;
 * if its birth-only pass has already started, completion returns one continuation for the same
 * bounded executor. There is no independent retry loop and a stale completion cannot erase a
 * replacement request.
 */
internal class BirthHydrationRequests9310 {
    internal class Ticket(val mint: String, launchFacts: Boolean, generation: Long) {
        // A worker can see an upgrade while the ticket is still waiting in the shared deque.
        @Volatile internal var launchFactsWanted = launchFacts
        internal var launchFactsStartedGeneration: Long? = null
        internal var generation = generation
    }
    internal data class Purpose(val launchFacts: Boolean, val generation: Long)
    private val held = HashMap<String, Ticket>()

    @Synchronized fun admit(mint: String, launchFacts: Boolean, generation: Long): Ticket? {
        held[mint]?.let {
            if (launchFacts) { it.launchFactsWanted = true; it.generation = generation }
            return null
        }
        return Ticket(mint, launchFacts, generation).also { held[mint] = it }
    }

    /** Upgrading work already in flight does not start a second read or spend a new cooldown slot. */
    @Synchronized fun promote(mint: String, generation: Long): Boolean {
        val ticket = held[mint] ?: return false
        ticket.launchFactsWanted = true
        ticket.generation = generation
        return true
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
