package com.lifecyclebot.engine.truth

import java.io.DataInputStream
import java.io.DataOutputStream
import org.json.JSONObject

/** Bounded duplicate fence. Independent books are required for each seed
 * pass and for the persisted model. Only the first accepted observation
 * contributes. Later outcomes never replace the original forecast or target. */
internal class EdgeObservationBook9645(private val capacity: Int = 2048) {
    data class Key(val mint: String, val lane: String, val at: Long, val horizon: Long, val mode: String, val epoch: Int)
    data class Outcome(val filled: Boolean, val net: Double, val target: Double, val seen: Boolean, val witnessed: Boolean)
    enum class Result { FIRST, REPEATED, CONFLICT }
    private val booked = LinkedHashMap<Key, Outcome>()
    init { require(capacity > 0) }

    fun record(key: Key, value: Outcome): Result {
        val before = booked[key]
        if (before != null) return if (value == before) Result.REPEATED else Result.CONFLICT
        if (booked.size == capacity) booked.remove(booked.keys.first())
        booked[key] = value
        return Result.FIRST
    }

    /** Call only after this consumer's existing label validity checks. */
    fun record(row: JSONObject, target: Double): Result {
        val key = Key(row.optString("mint"), row.optString("lane").trim().uppercase(), row.optLong("t"),
            row.optLong("horizonMs"), row.optString("mode9645", "UNKNOWN"), row.optInt("modelEpoch"))
        return record(key, Outcome(row.optBoolean("fill"), row.optDouble("targetInputNet9043", row.optDouble("net")),
            target, row.optBoolean("sawLow9204"), row.optBoolean("witness")))
    }

    fun clear() = booked.clear()

    // Appended inside the same model snapshot as the matching statistics.
    // An old checkpoint ends at the conviction block and carries no keys.
    fun write(out: DataOutputStream) {
        out.writeInt(9645)
        out.writeInt(booked.size)
        for ((k, v) in booked) {
            out.writeUTF(k.mint); out.writeUTF(k.lane); out.writeLong(k.at); out.writeLong(k.horizon)
            out.writeUTF(k.mode); out.writeInt(k.epoch)
            out.writeBoolean(v.filled); out.writeDouble(v.net); out.writeDouble(v.target)
            out.writeBoolean(v.seen); out.writeBoolean(v.witnessed)
        }
    }

    fun restore(input: DataInputStream) {
        clear()
        if (input.available() == 0) return
        require(input.readInt() == 9645)
        repeat(input.readInt().also { require(it in 0..capacity) }) {
            val k = Key(input.readUTF(), input.readUTF(), input.readLong(), input.readLong(), input.readUTF(), input.readInt())
            val v = Outcome(input.readBoolean(), input.readDouble(), input.readDouble(), input.readBoolean(), input.readBoolean())
            require(record(k, v) == Result.FIRST)
        }
    }
}

/** Preserve the fitted numeric feature but identify precisely where it
 * came from. Only a matching decision-time Execute/Watch supports a V3 read. */
internal object EdgeScoreSource9645 {
    fun origin(cached: Int?, entry: Double, state: String?, score: Int?): String = when {
        cached == null -> if (entry.isFinite() && entry != 0.0) "ENTRY_SCORE" else "MISSING"
        state == null -> "UNVERIFIED_CACHE"
        state != "EXECUTE" && state != "WATCH" -> "SUPERSEDED"
        cached != score -> "CACHE_MISMATCH"
        else -> state
    }
}
