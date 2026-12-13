package com.lifecyclebot.engine

import java.math.BigDecimal

/** Export-only aggregation. Only the already verified terminal field can supply net.
 * No partial is added again, no missing buy is inferred and no fee is deducted twice.
 */
internal class WholeExitExport9499 {
    enum class Owner { MANUAL, AUTOMATIC, MIXED, UNKNOWN }
    private data class Terminal(val mint: String, val event: String, val net: BigDecimal)
    private val finals = LinkedHashMap<String, Terminal>()
    private val events = HashMap<String, String>()
    private val owners = HashMap<String, Owner>()
    private val invalid = HashSet<String>()
    private val missing = HashSet<String>()
    private var anonymous = 0
    private var repeats = 0

    fun add(pid: String, mint: String, event: String, terminal: Boolean, net: String, by: Owner) {
        if (pid.isBlank() || mint.isBlank()) { if (terminal) anonymous++; return }
        val prev = owners[pid]
        owners[pid] = when {
            prev == null || prev == by -> by
            prev == Owner.UNKNOWN || by == Owner.UNKNOWN -> Owner.UNKNOWN
            else -> Owner.MIXED
        }
        if (!terminal) return
        val amount = net.toBigDecimalOrNull()
        if (amount == null || event.isBlank()) { missing.add(pid); return }
        val value = Terminal(mint, event, amount)
        val prior = finals.putIfAbsent(pid, value)
        if (prior == value) repeats++ else if (prior != null) invalid.add(pid)
        val seen = events.putIfAbsent(event, pid)
        if (seen != null && seen != pid) { invalid.add(pid); invalid.add(seen) }
    }

    fun rows(): List<Pair<String, String>> {
        val proven = finals.filterKeys { it !in invalid && it !in missing }
        val result = ArrayList<Pair<String, String>>()
        fun emit(scope: String, amounts: List<BigDecimal>) {
            result.add("$scope count" to amounts.size.toString())
            result.add("$scope net (SOL)" to if (amounts.isEmpty()) "" else
                amounts.fold(BigDecimal.ZERO) { a, b -> a + b }.toPlainString())
            result.add("$scope positive" to amounts.count { it.signum() > 0 }.toString())
            result.add("$scope negative" to amounts.count { it.signum() < 0 }.toString())
        }
        emit("LIVE finalized positions", proven.values.map { it.net })
        for (owner in Owner.values()) emit("LIVE finalized ${owner.name}",
            proven.filterKeys { owners[it] == owner }.values.map { it.net })
        result.add("LIVE unavailable or conflicting terminals" to ((missing + invalid).size + anonymous).toString())
        result.add("LIVE duplicate terminal rows" to repeats.toString())
        return result
    }
}
