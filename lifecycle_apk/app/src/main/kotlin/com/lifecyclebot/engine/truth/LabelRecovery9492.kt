package com.lifecyclebot.engine.truth

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** Research only. A missing model label stays missing. Preserve the actual decision for a separate tape read. */
internal object LabelRecovery9492 {
    const val CREATE = "CREATE TABLE IF NOT EXISTS label_gap_9492(m TEXT,t INTEGER,l TEXT,k TEXT,a INTEGER,mode TEXT,reason TEXT,gap TEXT,score INTEGER,signal INTEGER,usd REAL,observed INTEGER,source TEXT,venue TEXT,PRIMARY KEY(m,t,l,k,a,mode,reason,gap,signal))"
    const val INSERT = "INSERT OR IGNORE INTO label_gap_9492(m,t,l,k,a,mode,reason,gap,score,signal,usd,observed,source,venue) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
    const val ROWS = "SELECT m,t,l,k,a,mode,reason,gap,score,signal,usd,observed,source,venue FROM label_gap_9492 WHERE rowid <= ? AND t BETWEEN ? AND ? ORDER BY m,t,l,k,a,mode,reason,gap,signal"
    // One bounded index range. A backfill or an event that the phone had not received cannot stand in for a live print.
    const val PRINT = "SELECT t,r,p,venue,s,side FROM trade WHERE m=? AND t>? AND t<=? AND rowid<=? AND history_only=0 AND p>0 AND length(s)>0 AND length(venue)>0 AND r>=t AND r<=? AND r-t<=30000 ORDER BY r,t,s,side LIMIT 1"
    const val WINDOW = 60_000L
    private val horizons = longArrayOf(300_000L, 3_600_000L, 14_400_000L, 86_400_000L)
    private val offered = AtomicLong()
    private val busy = AtomicLong()
    private val failed = AtomicLong()
    private val committed = AtomicLong()

    fun offered(accepted: Boolean) { if (accepted) offered.incrementAndGet() else busy.incrementAndGet() }
    fun failed(count: Int) { if (count != 0) failed.addAndGet(count.toLong()) }
    fun committed(count: Int) { if (count != 0) committed.addAndGet(count.toLong()) }
    fun line() = "labelRecovery9492[queued=${offered.get()} commitAttemptsOk=${committed.get()} busy=${busy.get()} failed=${failed.get()}]"

    class Print(val event: Long, val received: Long, val price: Double, val venue: String,
                val signature: String, val side: Int) {
        fun valid(target: Long, now: Long) = event > target && event - target <= WINDOW &&
            received in event..minOf(target + WINDOW, now) && received - event <= 30_000L &&
            price.isFinite() && price > 0.0 && venue.isNotBlank() && signature.isNotBlank() && side in 0..1
        fun json(): JSONObject = JSONObject().put("eventMs",event).put("receivedMs",received)
            .put("solPerToken",price).put("venue",venue).put("signature",signature).put("buy",side==1)
    }

    /** The reference and comparison are both SOL/token. Neither is a quote or an executed bot order. */
    fun evidence(at: Long, now: Long, first: (Long) -> Print?): JSONObject {
        fun read(t: Long): Print? = if (t >= now) null else first(t)?.takeIf { it.valid(t, now) }
        val entry = read(at)
        val observations = JSONArray()
        for (h in horizons) {
            val due = at + h
            val mark = read(due)
            val state = when {
                now < due + WINDOW -> "OPEN_WINDOW"
                entry == null -> "MISSING_REFERENCE"
                mark == null -> "MISSING_PRINT"
                entry.venue != mark.venue -> "VENUE_CHANGED"
                entry.signature == mark.signature -> "SAME_TRANSACTION"
                else -> "OBSERVED"
            }
            val change = if (state == "OBSERVED") ((mark!!.price / entry!!.price - 1.0) * 100.0)
                .takeIf { it.isFinite() } else null
            observations.put(JSONObject().put("horizonMs",h).put("state",if (state=="OBSERVED" && change==null) "INVALID_RATIO" else state)
                .put("mark",mark?.json() ?: JSONObject.NULL).put("tapeChangePct",change ?: JSONObject.NULL))
        }
        return JSONObject().put("reference",entry?.json() ?: JSONObject.NULL).put("observations",observations)
    }
}
