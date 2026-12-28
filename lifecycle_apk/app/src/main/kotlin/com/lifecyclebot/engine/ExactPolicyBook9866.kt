package com.lifecyclebot.engine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.ln

/** Pure shadow policy state; no runtime authority. */
internal object ExactPolicyBook9866 {
    internal class Head(
        val w: DoubleArray = DoubleArray(6), val mean: DoubleArray = DoubleArray(6) { .5 },
        var bias: Double = 0.0, var n: Long = 0L, var brierSum: Double = 0.0, var brierN: Long = 0L,
    ) {
        fun predict(x: DoubleArray): Double {
            var z = bias
            for (i in 0..5) z += w[i] * (x[i] - mean[i])
            return 1.0 / (1.0 + exp(-z.coerceIn(-30.0,30.0)))
        }
        fun observe(x: DoubleArray, y: Double, importance: Double) {
            val p = predict(x); val error = (p - y) * importance
            for (i in 0..5) {
                w[i] -= .03 * (error * (x[i] - mean[i]) + 1e-4 * w[i])
                mean[i] += .01 * (x[i] - mean[i])
            }
            bias -= .03 * error; n++
            brierSum += (p-y)*(p-y); brierN++
            if (brierN > 200) { brierSum *= 200.0 / brierN; brierN = 200 }
        }
        fun json() = JSONObject().put("w", JSONArray(w.toList())).put("m", JSONArray(mean.toList()))
            .put("b", bias).put("n", n).put("bs",brierSum).put("bn",brierN)
    }

    internal class Book(val global: Head = Head(), val owners: MutableMap<String, Head> = linkedMapOf()) {
        fun predict(lane: String, vector: PolicyVector9866): Double =
            (owners[lane]?.takeIf { it.n >= 8 } ?: global).predict(vector.values())
        fun update(lane: String, vector: PolicyVector9866, pnlPct: Double, cap: Double): Boolean {
            if (lane.isBlank() || !pnlPct.isFinite() || !cap.isFinite() || cap <= 0 || lane !in owners && owners.size >= 64) return false
            val x = vector.values()
            if (PolicyVector9866.from(x)==null) return false
            val y = if (pnlPct > 0.0) 1.0 else 0.0
            val importance = if (y > 0.0) 1.0 + ln(1.0+pnlPct.coerceIn(0.0,cap)/100.0) else 1.0
            global.observe(x,y,importance)
            val head = owners.getOrPut(lane) { Head(global.w.copyOf(),global.mean.copyOf(),global.bias) }
            head.observe(x,y,importance)
            return true
        }
        fun encode(): String = JSONObject().put("schema",9866).put("global",global.json())
            .put("lanes",JSONObject().apply { owners.forEach { (k,v) -> put(k,v.json()) } }).toString()
    }
    internal fun decode(raw: String?): Book? {
        if (raw == null) return Book()
        return try {
            val o = JSONObject(raw)
            if (o.optInt("schema") != 9866) return null
            fun head(j: JSONObject): Head {
                fun array(k:String): DoubleArray {
                    val a=j.getJSONArray(k); require(a.length()==6)
                    return DoubleArray(6){ a.getDouble(it) }.also { require(it.all(Double::isFinite)) }
                }
                val h=Head(array("w"),array("m"),j.getDouble("b"),j.getLong("n"),j.getDouble("bs"),j.getLong("bn"))
                require(h.bias.isFinite() && h.n>=0 && h.brierSum.isFinite() && h.brierSum>=0 && h.brierN in 0..200)
                return h
            }
            val ls=o.getJSONObject("lanes"); require(ls.length()<=64)
            val b=Book(head(o.getJSONObject("global")))
            for(k in ls.keys()) b.owners[k]=head(ls.getJSONObject(k))
            b
        } catch (_: Throwable) { null }
    }

}
