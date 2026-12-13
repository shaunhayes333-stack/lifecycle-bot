package com.lifecyclebot.engine

import org.json.JSONArray
import org.json.JSONObject

/** A prediction made at a sell attempt, before canonical settlement. It has no veto authority. */
internal class ExitForecast9473 {
    data class Key(val mint: String, val mode: String, val lane: String, val position: String)
    data class Economic(val basis: String, val scope: String, val current: Double, val peak: Double, val at: Long)
    data class Stamp(val time: Long, val entry: Long, val x: DoubleArray, val laneProbability: Double,
                     val examples: Long, val economic: Economic?) {
        fun receipt(): JSONObject {
            val row = JSONObject().put("recipe", LEGACY).put("decision", time).put("entry", entry)
                .put("legacyX", JSONArray(x.toList())).put("laneProbability", laneProbability)
                .put("laneExamplesBefore", examples).put("servesEconomicModel", false)
            economic?.let { mark ->
                // Signed, uncapped percentage points. These must never be passed to the clipped raw-price head.
                row.put("economic", JSONObject().put("recipe", ECONOMIC).put("basis", mark.basis)
                    .put("scope", mark.scope).put("markMs", mark.at)
                    .put("x", JSONArray(listOf(mark.current, mark.peak, x[2], x[3], x[4], x[5]))))
            }
            return row
        }
    }

    private val attempts = object : LinkedHashMap<Key, Stamp>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Stamp>?) = size > 512
    }

    @Synchronized fun add(key: Key, stamp: Stamp) {
        if (key.position.isBlank() || key.mint.isBlank() || key.lane.isBlank() || key.mode !in setOf("PAPER", "LIVE") ||
            stamp.entry <= 0 || stamp.time < stamp.entry || stamp.x.size != 6 || stamp.x.any { it !in 0.0..1.0 } ||
            stamp.laneProbability !in 0.0..1.0 || stamp.examples < 0L) return
        if ((attempts[key]?.time ?: 0L) > stamp.time) return
        val mark = stamp.economic?.takeIf {
            key.mode == "LIVE" && it.basis == "NET_SOL_ON_COST" && it.scope.isNotBlank() &&
                it.at in stamp.entry..stamp.time && it.current.isFinite() && it.peak.isFinite() && it.current <= it.peak
        }
        attempts.remove(key)
        attempts[key] = stamp.copy(x = stamp.x.copyOf(), economic = mark)
    }

    @Synchronized fun take(key: Key, closed: Long): Stamp? {
        val stamp = attempts[key] ?: return null
        if (stamp.time > closed) return null
        return attempts.remove(key)
    }

    companion object {
        const val LEGACY = "RAW_CURRENT_STORED_PEAK_CLIPPED_6009"
        const val ECONOMIC = "MATCHED_SOL_SIGNED_PERCENT_9473"

        /** Use the same ownership precedence as the canonical terminal, including an explicit migration.
         * Stage routing chooses an entry candidate. It cannot reassign an existing position. */
        fun owner9475(mint: String, positionId: String, mode: String,
                      entryId: String?, entryMint: String?, entryLane: String?,
                      lotId: String?, lotMint: String?, lotMode: String?, lotLane: String?,
                      heldLane: String): String? {
            if (mint.isBlank() || positionId.isBlank() || mode !in setOf("LIVE", "PAPER")) return null
            if (entryId != null && (entryId != positionId || entryMint != mint)) return null
            if (lotId != null && (lotId != positionId || lotMint != mint || !mode.equals(lotMode, true))) return null
            val owner = if (entryId != null && !entryLane.isNullOrBlank()) entryLane
                else if (lotId != null && !lotLane.isNullOrBlank()) lotLane else heldLane
            return owner.trim().uppercase().takeUnless { it.isEmpty() || it == "UNKNOWN" }
        }

        fun compatible(model: JSONObject): Boolean =
            model.optInt("modelVersion", 0) == 6009 &&
                (!model.has("featureRecipe9473") || model.optString("featureRecipe9473") == LEGACY)
    }
}
