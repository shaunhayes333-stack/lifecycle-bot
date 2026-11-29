package com.lifecyclebot.engine.truth

/** Discovery priority only. Missing features nominate a read, never prove membership or grant a buy. */
object PocketHunt8961 {
    enum class Match { NONE, NEEDS_READ, FORMING_RESEARCH, MATCHED, FORMING_WATCH, TIMED_SETUP, FORMING_SETUP }

    data class Observation(val features: Set<String>, val observedAtMs: Long)

    fun fresh(observedAtMs: Long, nowMs: Long): Boolean =
        observedAtMs > 0L && nowMs - observedAtMs in 0L..120_000L

    /** Current sweep facts own cap/liquidity; a lane's recent decision supplies only its derived features. */
    fun withDecision(sweep: Set<String>, decision: Observation?, nowMs: Long): Set<String> {
        if (decision == null || !fresh(decision.observedAtMs, nowMs)) return sweep
        val derived = decision.features.filter { it.substringBefore('=') in setOf("stage", "setup", "v3", "pred") }
        val keys = derived.mapTo(HashSet()) { it.substringBefore('=') }
        return sweep.filterNot { it.substringBefore('=') in keys }.toSet() + derived
    }

    private val unresolved = setOf("NA", "NONE", "UNKNOWN", "NO_SETUP", "NO_TRIGGER", "UNCLASSIFIED", "ALLOW")
    private val adverseStages = setOf("stage=PEAK_EXHAUSTION", "stage=DUMPING", "stage=RUG_PRONE")

    /** The pair must describe observations from the same lane decision. */
    internal fun timingPair(features: Collection<String>): List<String>? {
        val stage = features.firstOrNull { it.startsWith("stage=") } ?: return null
        val setup = features.firstOrNull { it.startsWith("setup=") } ?: return null
        if (stage.substringAfter('=').isBlank() || stage.substringAfter('=') in unresolved ||
            setup.substringAfter('=').isBlank() || setup.substringAfter('=') in unresolved) return null
        return listOf(stage, setup)
    }

    /** Research priority for a fresh native trigger, including lanes with no published pocket yet. */
    internal fun formingResearch(decision: Observation?, sweepAt: Long, now: Long): Match {
        if (decision == null || !fresh(sweepAt, now) || !fresh(decision.observedAtMs, now)) return Match.NONE
        val pair = timingPair(decision.features) ?: return Match.NONE
        return if ("stage=BASE_START" in pair || "stage=MID_ACCUMULATION" in pair) Match.FORMING_RESEARCH else Match.NONE
    }

    internal fun applicable(conditions: List<String>, observed: Set<String>): Boolean =
        adverseStages.none { it in observed } || timingPair(conditions) != null

    fun match(conditions: List<String>, observed: Set<String>, observedAtMs: Long, nowMs: Long): Match {
        if (conditions.isEmpty() || !fresh(observedAtMs, nowMs) || !applicable(conditions, observed)) return Match.NONE
        val known = observed.filterNot { it.endsWith("=NA") }.associateBy { it.substringBefore('=') }
        val formation = "stage=BASE_START" in conditions || "stage=MID_ACCUMULATION" in conditions
        if (formation && timingPair(conditions) != null && known["stage"] in conditions &&
            (known["setup"]?.substringAfter('=') ?: "NA") in unresolved) return Match.FORMING_WATCH
        var answered = 0
        for (condition in conditions) {
            val fact = known[condition.substringBefore('=')] ?: continue
            if (fact != condition) return Match.NONE
            answered++
        }
        return when {
            answered == conditions.size && timingPair(conditions) != null ->
                if (formation)
                    Match.FORMING_SETUP else Match.TIMED_SETUP
            answered == conditions.size -> Match.MATCHED
            answered > 0 -> Match.NEEDS_READ
            else -> Match.NONE
        }
    }

    /** A bounded share for the lane's pockets; retain ordinary discovery and its stable rank. */
    private fun preferredPicks(order: List<String>, matches: Map<String, Match>, budget: Int): List<String> {
        val timed = order.filter { matches[it] == Match.FORMING_SETUP } +
            order.filter { matches[it] == Match.TIMED_SETUP } +
            order.filter { matches[it] == Match.FORMING_WATCH }
        val research = order.firstOrNull { matches[it] == Match.FORMING_RESEARCH }
        val preferred = timed + listOfNotNull(research) +
            order.filter { matches[it] == Match.MATCHED } + order.filter { matches[it] == Match.NEEDS_READ }
        return preferred.take(budget.coerceAtLeast(0))
    }

    fun prioritize(order: List<String>, matches: Map<String, Match>, budget: Int = 4): List<String> {
        val preferred = preferredPicks(order, matches, budget)
        return preferred + order.filterNot { it in preferred }
    }

    /** Reads may precede a mandate decision; they never put a failing row into the executable candidate list. */
    fun recoveryPicks(order: List<String>, matches: Map<String, Match>, eligible: Set<String>,
                      missing: Set<String>, budget: Int = 4): List<String> =
        preferredPicks(order.filter { it !in eligible && it in missing }.distinct(), matches, budget)

    /** A shared read budget rotates across lane books, so the first profile cannot consume every sweep. */
    fun recoveryBudget(byLane: Map<String, List<String>>, turn: Int, budget: Int = 4): List<String> {
        val lanes = byLane.values.filter { it.isNotEmpty() }
        if (lanes.isEmpty() || budget <= 0) return emptyList()
        val start = Math.floorMod(turn, lanes.size)
        val rotated = lanes.drop(start) + lanes.take(start)
        return (0 until rotated.maxOf { it.size }).asSequence()
            .flatMap { i -> rotated.asSequence().mapNotNull { it.getOrNull(i) } }
            .distinct().take(budget).toList()
    }

    /** Keep the bounded pocket allocation through fresh-first rotation, respecting cooldown and losing-shape demotion. */
    fun deliveryPicks(order: List<String>, ordinary: List<String>, matches: Map<String, Match>,
                      back: Set<String>, limit: Int, budget: Int = 4): List<String> {
        if (limit <= 0) return emptyList()
        val preferred = preferredPicks(order.filterNot { it in back }, matches, minOf(limit, budget))
        return (preferred + ordinary).distinct().take(limit)
    }

    /** Measured losing setups rank below unmeasured ones; backed setups rank first. No permission or quota is spent. */
    fun recordRank(backed: Boolean, losing: Boolean): Int = when {
        losing -> -1
        backed -> 1
        else -> 0
    }
}
