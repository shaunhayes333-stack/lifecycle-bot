package com.lifecyclebot.engine.truth

import java.math.BigInteger
import java.util.Collections
import org.json.JSONArray
import org.json.JSONObject

/** Original receipts for an active lot in the folded prefix; never a manufactured BUY. */
data class CarryLot9324(
    val positionId: String,
    val mode: String,
    val mint: String,
    val symbol: String,
    val lane: String,
    val assetClassTag: String,
    val openedAtMs: Long,
    val lastMutationMs: Long,
    val tokenDecimals: Int,
    val quantityScale: Int,
    val originalQtyRaw: BigInteger,
    val remainingQtyRaw: BigInteger,
    val entryCostSol: Double,
    val soldCostBasisSol: Double,
    val realizedPnlSol: Double,
    val realizedProceedsSol: Double,
    val feesSol: Double,
    val prefixEvents: List<EconomicEventSchema6464.Event>,
) {
    val remainingCostBasisSol: Double get() = (entryCostSol - soldCostBasisSol).coerceAtLeast(0.0)

    companion object {
        /** All original BUY fields remain available to the canonical owner's existing price/unit guards. */
        fun fromEvents(events: List<EconomicEventSchema6464.Event>): CarryLot9324? {
            val first = events.firstOrNull() as? EconomicEventSchema6464.Buy ?: return null
            if (first.mode != "paper" || first.positionId.isBlank() || first.mint.isBlank()) return null
            if (events.any { it.mode != first.mode || it.positionId != first.positionId || it.mint != first.mint }) return null
            var original = BigInteger.ZERO
            var remaining = BigInteger.ZERO
            var cost = 0.0
            var soldCost = 0.0
            var realized = 0.0
            var proceeds = 0.0
            var fees = 0.0
            for (event in events) when (event) {
                is EconomicEventSchema6464.Buy -> {
                    original += event.filledQty
                    remaining += event.filledQty
                    cost += event.executedCostSol
                    fees += event.entryFeesSol
                }
                is EconomicEventSchema6464.Sell -> {
                    remaining = event.remainingQty
                    soldCost += event.allocatedCostBasisSol
                    realized += event.grossProceedsSol - event.allocatedCostBasisSol
                    proceeds += event.grossProceedsSol
                    fees += event.exitFeesSol
                }
            }
            return CarryLot9324(first.positionId, first.mode, first.mint, first.symbol, first.lane,
                first.assetClassTag, first.atMs, events.last().atMs, first.tokenDecimals, first.quantityScale,
                original, remaining, cost, soldCost, realized, proceeds, fees,
                Collections.unmodifiableList(ArrayList(events)))
        }
    }
}

internal data class StoredEconomicEvent9324(val ordinal: Long, val event: EconomicEventSchema6464.Event)

internal data class EconomicCheckpoint9324(
    val throughOrdinal: Long,
    val highOrdinal: Long,
    val carry: EconomicEventSchema6464.ReplayCarry6489,
    val exactLots: Map<String, CarryLot9324>,
    val legacyUnattributed: EconomicEventSchema6464.ReplayCarry6489,
    val provenanceComplete: Boolean,
    val provenanceReason: String,
)

/** One header and its subsequent ordinal-bearing rows are the complete durable checkpoint. */
internal object EconomicCheckpointCodec9324 {
    private const val RECORD = "economicCheckpoint9324"
    private const val ORDINAL = "storageOrdinal9324"

    fun isHeader(line: String): Boolean = line.contains("\"$RECORD\"")

    fun encodeCarry(carry: EconomicEventSchema6464.ReplayCarry6489): JSONObject = JSONObject().apply {
        put("established", carry.established)
        put("cash", carry.cashDeltaSol); put("open", carry.openCostSol)
        put("realized", carry.realizedPnlSol); put("fees", carry.feesSol)
        put("qty", JSONObject().also { j -> carry.perMintQty.forEach { (k, v) -> j.put(k, v.toString()) } })
        put("cost", JSONObject(carry.perMintCostSol as Map<*, *>))
        put("decimals", JSONObject(carry.perMintTokenDecimals as Map<*, *>))
        put("quantityScale", JSONObject(carry.perMintQuantityScale as Map<*, *>))
    }

    private fun decodeCarry(j: JSONObject): EconomicEventSchema6464.ReplayCarry6489 {
        fun doubles(key: String): Map<String, Double> = LinkedHashMap<String, Double>().also { out ->
            val rows = j.getJSONObject(key)
            for (name in rows.keys()) out[name] = rows.getDouble(name).also { require(it.isFinite()) }
        }
        fun ints(key: String): Map<String, Int> = LinkedHashMap<String, Int>().also { out ->
            val rows = j.getJSONObject(key)
            for (name in rows.keys()) out[name] = rows.getInt(name)
        }
        val quantities = LinkedHashMap<String, BigInteger>()
        val q = j.getJSONObject("qty")
        for (name in q.keys()) quantities[name] = BigInteger(q.getString(name))
        val money = listOf("cash", "open", "realized", "fees").map { j.getDouble(it).also { n -> require(n.isFinite()) } }
        return EconomicEventSchema6464.ReplayCarry6489(j.getBoolean("established"), money[0], money[1], money[2], money[3],
            immutable(quantities), immutable(doubles("cost")), immutable(ints("decimals")), immutable(ints("quantityScale")))
    }

    fun encodeHeader(frame: EconomicCheckpoint9324): String = JSONObject().apply {
        put(RECORD, 1)
        put("through", frame.throughOrdinal); put("high", frame.highOrdinal)
        put("carry", encodeCarry(frame.carry)); put("legacy", encodeCarry(frame.legacyUnattributed))
        put("complete", frame.provenanceComplete); put("reason", frame.provenanceReason)
        put("lots", JSONArray().also { lots -> frame.exactLots.values.forEach { lot ->
            lots.put(JSONObject().put("positionId", lot.positionId).put("events", JSONArray().also { rows ->
                lot.prefixEvents.forEach { rows.put(JSONObject(EconomicEventSchema6464.encode6486(it))) }
            }))
        } })
    }.toString()

    fun decodeHeader(line: String): EconomicCheckpoint9324 {
        val j = JSONObject(line)
        require(j.getInt(RECORD) == 1)
        val through = j.getLong("through"); val high = j.getLong("high")
        require(through >= 0L && high >= through)
        val lots = LinkedHashMap<String, CarryLot9324>()
        val entries = j.getJSONArray("lots")
        for (index in 0 until entries.length()) {
            val entry = entries.getJSONObject(index)
            val rows = entry.getJSONArray("events")
            val events = ArrayList<EconomicEventSchema6464.Event>(rows.length())
            for (n in 0 until rows.length()) events.add(requireNotNull(EconomicEventSchema6464.decode6486(rows.getJSONObject(n).toString())))
            val lot = requireNotNull(CarryLot9324.fromEvents(events))
            require(lot.positionId == entry.getString("positionId") && lot.remainingQtyRaw.signum() > 0)
            require(lots.put(lot.positionId, lot) == null)
        }
        return EconomicCheckpoint9324(through, high, decodeCarry(j.getJSONObject("carry")), immutable(lots),
            decodeCarry(j.getJSONObject("legacy")), j.getBoolean("complete"), j.getString("reason"))
    }

    fun encodeRow(row: StoredEconomicEvent9324): String = JSONObject(EconomicEventSchema6464.encode6486(row.event))
        .put(ORDINAL, row.ordinal).toString()

    fun decodeRow(line: String): StoredEconomicEvent9324 {
        val j = JSONObject(line)
        val ordinal = j.getLong(ORDINAL)
        require(ordinal > 0L)
        return StoredEconomicEvent9324(ordinal, requireNotNull(EconomicEventSchema6464.decode6486(line)))
    }

    fun isZero(carry: EconomicEventSchema6464.ReplayCarry6489): Boolean =
        carry.cashDeltaSol == 0.0 && carry.openCostSol == 0.0 && carry.realizedPnlSol == 0.0 && carry.feesSol == 0.0 &&
            carry.perMintQty.values.all { it.signum() == 0 } && carry.perMintCostSol.values.all { it == 0.0 }

    fun hasUnattributedLots(carry: EconomicEventSchema6464.ReplayCarry6489): Boolean =
        carry.perMintQty.values.any { it.signum() != 0 } || carry.perMintCostSol.values.any { it != 0.0 }

    fun <K, V> immutable(value: Map<K, V>): Map<K, V> = Collections.unmodifiableMap(LinkedHashMap(value))
}
