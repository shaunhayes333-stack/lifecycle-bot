package com.lifecyclebot.network

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream

/** The optional relay protocol, tested off-device before activation.
 * A frame is the original standard-RPC envelope with unchanged event logs. */
object CompactTapeDecode9863 {
    const val MAX_PLAIN = 1_048_576
    const val MAX_ROWS = 256
    data class Batch(val epoch: String, val sequence: Long, val frames: List<JSONObject>)
    fun read(bytes: ByteArray): Batch {
        require(bytes.size <= MAX_PLAIN)
        val out = ByteArrayOutputStream(4096)
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val tmp = ByteArray(8192)
            while (true) {
                val n = input.read(tmp)
                if (n < 0) break
                require(n <= MAX_PLAIN - out.size()) { "compact tape exceeds bound" }
                out.write(tmp, 0, n)
            }
        }
        val doc = JSONArray(out.toString(Charsets.UTF_8.name()))
        require(doc.length() == 4 && doc.getInt(0) == 1)
        val epoch = doc.getString(1)
        val seq = doc.getLong(2)
        val rows = doc.getJSONArray(3)
        require(epoch.isNotBlank() && seq >= 0 && rows.length() <= MAX_ROWS)
        val frames = ArrayList<JSONObject>(rows.length())
        for (i in 0 until rows.length()) {
            val row = rows.getJSONArray(i)
            if (row.optString(0) == "raw") {
                frames += row.getJSONObject(1)
                continue
            }
            require(row.length() == 3)
            val slot = row.getLong(0); val signature = row.getString(1); val logs = row.getJSONArray(2)
            require(slot >= 0 && signature.length in 64..88)
            require(signature.all { it in "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz" })
            for (j in 0 until logs.length()) require(logs.get(j) is String)
            val value = JSONObject().put("signature", signature).put("err", JSONObject.NULL).put("logs", logs)
            val result = JSONObject().put("context", JSONObject().put("slot",slot)).put("value",value)
            frames += JSONObject().put("jsonrpc","2.0").put("method","logsNotification")
                .put("params",JSONObject().put("subscription",0).put("result",result))
        }
        return Batch(epoch,seq,frames)
    }
    /** Callers invalidate coverage before accepting a successor after a sequence/epoch gap. */
    fun follows(previous: Batch, next: Batch): Boolean =
        previous.epoch == next.epoch && previous.sequence < Long.MAX_VALUE && next.sequence == previous.sequence + 1L
}
