package com.lifecyclebot.engine

/**
 * Coalesce overlapping entry passes, not market observations or admission decisions.
 *
 * A supervisor lease only covers supervisor workers. Event workers previously could run the same
 * mutable token pipeline concurrently with that worker and with each other. An overlapping request
 * now retains one fresh pass with its latest reason. No monitor is held while a pipeline runs.
 *
 * Completing work leaves the pending request here until a worker actually claims it: a fast-lane
 * wake that expires cannot consume the request. The regular supervisor can pick it up. Active leases
 * are never stolen on a timer (a timed-out financial operation may still be running). New runtime
 * generations and modes have separate keys. At capacity, callers keep their original execution path;
 * this scheduling optimization must never become another admission gate.
 */
internal class DecisionCycleQueue9302(private val capacity: Int = 128) {
    data class Key(val mint: String, val generation: Long, val paper: Boolean)
    sealed interface Entry
    class Lease internal constructor(val key: Key, val startedNs: Long, val replayed: Boolean) : Entry
    object Coalesced : Entry
    object Untracked : Entry
    data class Wake(val key: Key, val id: Long, val origin: String)
    private class State(var active: Lease?, var pending: Wake? = null)
    private val states = LinkedHashMap<Key, State>()
    private var sequence = 0L
    private var coalesced = 0L
    private var replayed = 0L
    private var untracked = 0L
    private var highWater = 0

    init { require(capacity > 0) }

    @Synchronized
    fun active9478(key: Key): Boolean = states[key]?.active != null

    // A print already has a full-cycle owner. Keep one replay without joining the slot queue.
    // Preserve an existing wake (especially the chain answer's capacity limit) and its identity.
    @Synchronized
    fun retainPrint9478(key: Key, origin: String): Boolean {
        if (origin != "PUMP_PORTAL_WS" && origin != "PUMP_BAND_ENTRY_8118" &&
            origin != "LAUNCH_PRINTS_8942" && !origin.startsWith("LAUNCH_PRINTS_8942_")) return false
        return retainActive9479(key, origin)
    }

    // A one-shot launch milestone may lose its semaphore slot before a cycle exists.
    // Retain only a normal current-facts read, never the expired fire, its price or authority.
    // Reserve most of the queue for active owners; no increase in worker/candidate capacity.
    @Synchronized
    fun retainMissedMilestone9866(key: Key, origin: String): Boolean {
        if (!origin.startsWith("LAUNCH_PRINTS_8942_")) return false
        val state = states[key]
        if (state != null) {
            if (state.pending == null) state.pending = Wake(key, ++sequence, origin.take(80))
            coalesced++
            return true
        }
        if (states.size >= capacity || states.values.count { it.active == null } >= minOf(32, maxOf(1, capacity / 4))) return false
        states[key] = State(null, Wake(key, ++sequence, origin.take(80)))
        highWater = maxOf(highWater, states.size)
        coalesced++
        return true
    }

    // A heard nudge is acknowledged only on a completed pass. Preserve the active owner's
    // replay, release the unperformed nudge and let the original heard clock govern retry.
    @Synchronized
    fun retainHeard9479(key: Key): Boolean = retainActive9479(key, "HEARD_NUDGE_9079")

    private fun retainActive9479(key: Key, origin: String): Boolean {
        val state = states[key] ?: return false
        if (state.active == null) return false
        if (state.pending == null) state.pending = Wake(key, ++sequence, origin.take(80))
        coalesced++
        return true
    }

    @Synchronized
    fun enter(key: Key, origin: String, nowNs: Long = System.nanoTime(), retainIfBusy: Boolean = true): Entry {
        val state = states[key]
        if (state?.active != null) {
            // A routine supervisor poll has its next regular tick. It must not manufacture a fast
            // replay loop or overwrite the reason of a genuinely fresh event already waiting.
            if (retainIfBusy) state.pending = Wake(key, ++sequence, origin.take(80))
            coalesced++
            return Coalesced
        }
        if (state == null && states.size >= capacity) {
            untracked++
            return Untracked
        }
        val lease = Lease(key, nowNs, state?.pending != null)
        if (lease.replayed) replayed++
        if (state == null) states[key] = State(lease)
        else { state.active = lease; state.pending = null }
        highWater = maxOf(highWater, states.size)
        return lease
    }

    @Synchronized
    fun finish(lease: Lease): Wake? {
        val state = states[lease.key] ?: return null
        if (state.active !== lease) return null
        val wake = state.pending
        if (wake == null) states.remove(lease.key) else state.active = null
        return wake
    }

    @Synchronized
    fun isPending(key: Key, wakeId: Long): Boolean =
        states[key]?.let { it.active == null && it.pending?.id == wakeId } == true

    /** A canonical open needs exit work now; its old pending entry refresh is no longer needed. */
    @Synchronized
    fun clearPendingForOpen(key: Key) {
        val state = states[key] ?: return
        state.pending = null
        if (state.active == null) states.remove(key)
    }

    /** Called by the existing supervisor selector, after its normal eligibility checks. */
    @Synchronized
    fun pendingMints(generation: Long, paper: Boolean, limit: Int): List<String> {
        val out = ArrayList<String>(limit.coerceIn(0, capacity))
        if (limit <= 0) return out
        for ((key, state) in states) {
            if (key.generation == generation && key.paper == paper && state.active == null && state.pending != null) {
                out.add(key.mint)
                if (out.size >= limit) break
            }
        }
        return out
    }

    /** Only discard idle work invalidated by a runtime/mode change or removal from the live universe. */
    @Synchronized
    fun pruneIdle(generation: Long, paper: Boolean, eligibleMints: Set<String>) {
        val it = states.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.value.active == null &&
                (e.key.generation != generation || e.key.paper != paper || e.key.mint !in eligibleMints)) it.remove()
        }
    }

    @Synchronized
    fun statusLine(nowNs: Long = System.nanoTime()): String {
        var active = 0
        var pending = 0
        var oldestMs = 0L
        for (state in states.values) {
            state.active?.let { active++; oldestMs = maxOf(oldestMs, ((nowNs - it.startedNs) / 1_000_000L).coerceAtLeast(0L)) }
            if (state.pending != null) pending++
        }
        return "decisionCycles9302{scope=process active=$active pending=$pending coalesced=$coalesced replayed=$replayed " +
            "untrackedAtCapacity=$untracked highWater=$highWater cap=$capacity oldestActiveMs=$oldestMs}"
    }

    companion object {
        const val REPLAY_ORIGIN = "COALESCED_CYCLE_9302"
        val runtime = DecisionCycleQueue9302()
    }
}
