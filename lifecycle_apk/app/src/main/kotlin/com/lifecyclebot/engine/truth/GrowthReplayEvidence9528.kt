package com.lifecyclebot.engine.truth

import org.json.JSONObject

/**
 * Reporting-only view of existing durable target receipts. The target worker owns writes/maturity;
 * this bounded process-local view has no gate, wallet, learner or sizing authority and performs no I/O.
 * The recipe deducts modelled costs. It is not a paid fill, a live lot or an account-equity observation.
 */
object GrowthReplayEvidence9528 {
    internal const val CAPACITY_9528 = 256
    internal data class Identity9528(val gate: String, val lane: String, val mint: String, val decisionAtMs: Long,
        val recipe: String, val provenance: String)
    internal data class Receipt9528(val identity: Identity9528, val availableAtMs: Long, val cutoffMs: Long,
        val status: String, val netPct: Double?)
    internal class Book9528(private val capacity: Int = CAPACITY_9528) {
        init { require(capacity > 0) }
        private val rows = LinkedHashMap<Identity9528, Receipt9528>()
        private var evicted = 0L
        private var duplicate = 0L
        private var conflicting = 0L
        private var invalid = 0L

        @Synchronized fun note(receipt: Receipt9528) {
            val id = receipt.identity
            if (id.gate.isBlank() || id.lane.isBlank() || id.mint.isBlank() || id.recipe.isBlank() ||
                id.decisionAtMs <= 0L || receipt.cutoffMs < id.decisionAtMs || receipt.availableAtMs < receipt.cutoffMs ||
                (receipt.netPct != null && !receipt.netPct.isFinite())) { invalid++; return }
            val before = rows[id]
            if (before != null) {
                if (before == receipt) duplicate++ else {
                    conflicting++
                    rows[id] = before.copy(status = "CONFLICTING_RECEIPT", netPct = null)
                }
                return
            }
            if (rows.size >= capacity) { rows.remove(rows.keys.first()); evicted++ }
            rows[id] = receipt
        }

        @Synchronized fun unreadable() { invalid++ }
        @Synchronized fun snapshot(): List<Receipt9528> = rows.values.toList()
        @Synchronized fun clear() { rows.clear(); evicted = 0; duplicate = 0; conflicting = 0; invalid = 0 }

        @Synchronized fun report(f: Double, max: Int): String {
            val limit = max.coerceIn(0, 32)
            val shown = rows.values.toList().takeLast(limit)
            val head = "exactTargetGrowth9528 kind=TARGET_REPLAY costs=RECIPE_MODEL authority=NONE " +
                "coverage=PROCESS_RECEIPTS_ONLY retained=${rows.size}/$capacity omitted=${rows.size - shown.size} " +
                "evicted=$evicted duplicates=$duplicate conflicts=$conflicting unreadable=$invalid " +
                "historyRestored=false currentF=${if (f.isFinite()) f.toString() else "UNKNOWN"} " +
                "fixedFractionScenario=true actualStakeEquityFill=UNJOINED"
            return head + shown.joinToString(separator = "", prefix = "") { receipt ->
                val id = receipt.identity
                val log = receipt.netPct?.let { GrowthObjective9512.logGrowth9528(it, f) } ?: Double.NaN
                val state = when {
                    log == Double.NEGATIVE_INFINITY -> "RUIN"
                    !log.isFinite() -> "UNKNOWN"
                    else -> "KNOWN_RECIPE_SCENARIO"
                }
                val row = JSONObject().put("gate", id.gate).put("lane", id.lane).put("mint", id.mint)
                    .put("decisionAtMs", id.decisionAtMs).put("recipe", id.recipe).put("provenance", id.provenance)
                    .put("setup", "UNKNOWN").put("positionId", "UNJOINED")
                    .put("availableAtMs", receipt.availableAtMs).put("cutoffMs", receipt.cutoffMs)
                    .put("status", receipt.status).put("netPct", receipt.netPct ?: JSONObject.NULL).put("growthState", state)
                    .put("logGrowth", if (log.isFinite()) log else JSONObject.NULL)
                "\n    growthReceipt9528 $row"
            }
        }
    }

    private val book = Book9528()

    /** Called only after the existing receipt is durably acknowledged. Missing data cannot become zero return. */
    internal fun committed9528(gate: String, lane: String, mint: String, decisionAtMs: Long,
        recipe: String, provenance: String, raw: String) {
        try {
            val result = JSONObject(raw)
            require(result.getLong("decisionAtMs") == decisionAtMs && result.getString("recipe") == recipe)
            val known = result.getBoolean("known")
            val net = if (known) result.getDouble("net") else null
            require(net == null || net.isFinite())
            val identity = Identity9528(gate, lane, mint, decisionAtMs, recipe, provenance)
            book.note(Receipt9528(identity, result.getLong("availableAtMs"), result.getLong("cutoffMs"),
                result.getString("status"), net))
        } catch (_: Exception) { book.unreadable() }
    }

    internal fun unavailableReceipt9528() = book.unreadable()
    fun report9528(f: Double, max: Int = 14): String = book.report(f, max)
    internal fun clear9528() = book.clear()
}
