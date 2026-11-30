package com.lifecyclebot.engine.truth

import com.lifecyclebot.AATEApp
import com.lifecyclebot.engine.JobCost8813
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/** Existing research writer + existing StrategyLab batch permit. No new executor, feed or admission authority. */
internal object SharedRunnerLab9051 {
    private const val FILE = "runner_barrier_9051.tsv"
    private const val MAX_BYTES = 8L * 1024 * 1024
    private const val KEEP_BYTES = 4L * 1024 * 1024
    private const val MAX_ROWS = 6000
    private const val SCOPE_ROWS = 1200
    private const val MODEL_TTL = 24L * 3_600_000L
    private val rawKeys = listOf("age","runup","pxPeak","dd","bp","chg5m","chg1h","volAccel","holderVel","txVel","top","turnover",
        "newBuyers15s8666","agePrice","ageBp","ageChg","ageLiq","ageHolders","secsSincePrint","oppVolAccel","oppTxAccel","oppLiqDelta","liq","mcap","v3","cost","venue")
    private val flowKeys = listOf("buyers60","new15","perMin","buyShare","netSol60","buyTx15","buyTxPrev15","repeat60","txPerMin","accel")
    private val legacyWidth9056 = rawKeys.size + flowKeys.size
    private const val FEATURE_SCHEMA_9056 = "F9056"
    private const val FEATURE_SCHEMA_9058 = "F9058"
    private val evidenceKeys9056 = listOf("coverage60","coverage15","observed60","observedSpanMs","signedShare","receiptLagMs",
        "buy5","net5","net15","netPrev15")
    private val identityKeys9056 = setOf("buyers60","new15","perMin","repeat60")
    private val flowWidth = legacyWidth9056 + evidenceKeys9056.size
    private val chartFrames = listOf("1m" to 60_000L, "5m" to 300_000L, "15m" to 900_000L)
    private val width = flowWidth + 2 * chartFrames.size
    private const val SCHEMA = "F9098"
    val windows = RunnerWindows9098()
    private val history = LinkedHashMap<Triple<String,String,Long>,Scoped>()
    private val pendingWrites = java.util.ArrayDeque<Scoped>()
    private val lanePattern9052 = Regex("[A-Z0-9_]{1,64}")
    private val appended = AtomicLong()
    private val censored = AtomicLong()
    private val writeFailed = AtomicLong()
    private val predicted = AtomicLong()
    private var cursor = 0
    private data class ScopeModel(val published: Long, val heads: Map<Int,RunnerBarrierLearning9051.Fit>)
    @Volatile private var models: Map<String,ScopeModel> = emptyMap()
    @Volatile private var status = "waiting for causal paths"
    private fun file() = AATEApp.appContextOrNull()?.filesDir?.let { File(it,FILE) }
    private fun scope(lane: String): String? {
        if (!lanePattern9052.matches(lane)) return null
        return lane.takeIf { it in EdgeModel8537.LANES || it.startsWith("CRYPTO_") ||
            it.startsWith("PERPS_") || it.startsWith("EVM_") || it.startsWith("XSTOCK_") ||
            it.startsWith("MARKETS_") || it.startsWith("STOCK_") }
    }
    internal fun features(p: JSONObject): DoubleArray? {
        if (!p.optBoolean("rawPresent") || p.optInt("v") != 1) return null
        fun d(k: String) = p.optDouble(k,Double.NaN)
        fun fresh(k: String, seconds: Double) = d(k) in 0.0..seconds
        val decision = p.optLong("atMs")
        val flow = p.optJSONObject("flow")
        val proof = ResearchRows8877.flowEvidence9056(flow, decision)?.takeIf { it.publicationClock9058 }
        fun observed(k: String): Double {
            if (proof == null || flow == null) return Double.NaN
            if (k in identityKeys9056 && !proof.identities60) return Double.NaN
            return flow.optDouble(k,Double.NaN).takeIf { it.isFinite() } ?: Double.NaN
        }
        val v = DoubleArray(width) { i ->
            when {
                i >= flowWidth -> Double.NaN
                i >= legacyWidth9056 -> if (proof == null) Double.NaN else when(evidenceKeys9056[i-legacyWidth9056]) {
                    "coverage60" -> proof.coverage60
                    "coverage15" -> proof.coverage15
                    "observed60" -> proof.n60.toDouble()
                    "observedSpanMs" -> proof.spanMs.toDouble()
                    "signedShare" -> proof.signed60.toDouble()/proof.n60
                    "receiptLagMs" -> (proof.receiptMs-proof.lastEventMs).toDouble()
                    "buy5" -> proof.buy5.toDouble()
                    "net5" -> proof.net5
                    "net15" -> proof.net15
                    "netPrev15" -> proof.netPrev15
                    else -> Double.NaN
                }
                i >= rawKeys.size -> observed(flowKeys[i-rawKeys.size])
                else -> {
                    val k=rawKeys[i]
                    when {
                        k=="newBuyers15s8666" -> observed("new15")
                        k=="bp" && !fresh("ageBp",20.0) -> Double.NaN
                        (k=="chg5m" || k=="chg1h") && !fresh("ageChg",60.0) -> Double.NaN
                        k=="liq" && !fresh("ageLiq",15.0) -> Double.NaN
                        (k=="top" || k=="holderVel") && !fresh("ageHolders",120.0) -> Double.NaN
                        else -> d(k)
                    }
                }
            }
        }
        val charts = p.optJSONObject("charts9097") ?: return v
        val read = charts.optLong("readAt")
        if (read <= 0 || decision-read !in 0L..60_000L || charts.optLong("publishedAt") !in read..decision) return v
        for ((j,frame) in chartFrames.withIndex()) {
            val bar = charts.optJSONObject(frame.first) ?: continue
            val closed = bar.optLong("closedAt")
            if (read-closed !in 0L until frame.second || decision-closed !in 0L until frame.second ||
                bar.optInt("bars") < 3) continue
            val lows = bar.optJSONArray("lows") ?: continue
            if (lows.length() != 3) continue
            for (i in 0..1) {
                val a = lows.optDouble(i)
                val b = lows.optDouble(i+1)
                if (a.isFinite() && b.isFinite() && minOf(a,b)>0.0) {
                    val delta = (b/a-1.0)*100.0
                    if (delta.isFinite()) v[flowWidth+2*j+i] = delta
                }
            }
        }
        return v
    }

    /** Retain older mark labels and independent raw features, but remove unstamped flow and identity fields. */
    internal fun upgradeLegacy9056(x: DoubleArray): DoubleArray? {
        if (x.size!=legacyWidth9056 && x.size!=flowWidth) return null
        return DoubleArray(width) { i ->
            if (i>=rawKeys.size || rawKeys[i]=="newBuyers15s8666") Double.NaN else x[i]
        }
    }

    fun enroll9098(asset: String,lane: String,t: Long,basis: LabelMark8386,recipe: ForwardLabelRecipe9043?,
                   cost: Double,precursor: String) {
        if (scope(lane)==null || recipe==null || recipe.decidedAtMs!=t || asset!=basis.mint ||
            !com.lifecyclebot.network.HeliusSolanaScope7819.isSolanaMint7819(asset)) return
        val p = JSONObject(precursor)
        if (p.optString("assetId")!=asset || p.optString("lane")!=lane || p.optLong("atMs")!=t ||
            p.optDouble("agePrice",Double.NaN) !in 0.0..5.0) return
        val anchor = NativeZoneLab9058.runnerAnchor9098(asset,basis,t) ?: return
        val x = features(p) ?: return
        windows.enroll(RunnerWindows9098.Decision(lane,t,anchor,recipe.entryLatencyMs,recipe.decision.stopPct,cost,x))
    }

    private fun historical(o: JSONObject): Scoped? {
        if (o.optLong("horizonMs")!=RunnerBarrierLearning9051.HOUR || !o.has("runnerPath9049") || !o.has("priceProof9043")) return null
        val p=o.optJSONObject("precursor9049") ?: return null
        val lane=scope(o.optString("lane")) ?: return null
        val asset=p.optString("assetId")
        val t=o.optLong("t")
        if (asset.isBlank() || asset.length>256 || asset.any { it=='\t' || it=='\r' || it=='\n' } ||
            asset!=ResearchAsset9085.identity(o) || p.optString("lane")!=lane || p.optLong("atMs")!=t ||
            t !in 1L..Long.MAX_VALUE-RunnerBarrierLearning9051.HOUR) return null
        val y=pathLabels(o,p,t)
        if (y.none { it>=0 }) return null
        val proof=o.getJSONObject("priceProof9043")
        val available=maxOf(t+RunnerBarrierLearning9051.HOUR,proof.getJSONObject("outcome").getLong("read"),
            proof.getJSONObject("entry").getLong("read"),proof.optJSONObject("peak")?.optLong("read") ?: 0L)
        return Scoped(lane,RunnerBarrierLearning9051.Sample(asset,t,available,features(p) ?: return null,expandedLabels(y) ?: return null))
    }

    /** Called during the existing background seed and research-file scan. Restarts never append duplicate history. */
    fun restore9098(o: JSONObject) {
        val r=historical(o) ?: return
        synchronized(history) {
            history[r.key()] = r
            if (history.size>MAX_ROWS) history.remove(history.keys.first())
        }
    }

    fun note(line: String) {
        if (!line.contains("\"precursor9049\"") || !line.contains("\"horizonMs\":3600000")) return
        try {
            val r=historical(JSONObject(line))
            if (r==null) censored.incrementAndGet() else write(r.copy(row=r.row.copy(available=maxOf(r.row.available,System.currentTimeMillis()))))
        } catch (_: Exception) { writeFailed.incrementAndGet() }
    }

    @Synchronized private fun write(r: Scoped) {
        val dest=file() ?: throw java.io.IOException("runner journal unavailable")
        val s=r.row
        dest.appendText(listOf(r.lane,s.asset,s.decision,s.available,s.features.joinToString(","),s.labels.joinToString(","),SCHEMA).joinToString("\t")+"\n")
        if (appended.incrementAndGet()%128L==0L && dest.length()>MAX_BYTES) trim(dest)
    }

    /** Only the existing background checkpoint and training workers enter this method. Retry the unwritten suffix. */
    @Synchronized fun flush9098() {
        if (pendingWrites.isEmpty()) windows.drain().forEach { pendingWrites.addLast(Scoped(it.lane,it.row)) }
        try {
            while (pendingWrites.isNotEmpty()) { write(pendingWrites.first); pendingWrites.removeFirst() }
        } catch (_: Exception) { writeFailed.incrementAndGet() }
    }

    /** Explicitly observed mark labels. Never infer an early fill from a 55s clamp or an old endpoint. */
    private fun pathLabels(o: JSONObject,p: JSONObject,t: Long): IntArray {
        val unknown=IntArray(RunnerBarrierLearning9051.HEADS){-1}
        if (p.optDouble("agePrice",Double.NaN) !in 0.0..5.0 ||
            RunnerResearchContract9050.sampledEndpoint(o.optString("reason"),o.optString("pathKind9050")) ||
            ResearchEvidence9043.read9043(o).quality!=ResearchEvidence9043.Quality.PRICED) return unknown
        val recipe=ForwardLabelRecipe9043.decode9043(o.optJSONObject("labelRecipe9043")) ?: return unknown
        val path=o.optJSONObject("runnerPath9049") ?: return unknown
        val pathVersion=path.optInt("v")
        if(recipe.decidedAtMs!=t || pathVersion !in 1..3 || path.optString("kind")!="OBSERVED_MARK_ORDER_ONLY" ||
            path.optBoolean("liveAuthority",true) || path.optLong("decisionMs")!=t ||
            path.optLong("horizonMs")!=RunnerBarrierLearning9051.HOUR ||
            abs(path.optDouble("stopPct",Double.NaN)-recipe.decision.stopPct)>1e-8 ||
            !path.optDouble("stopPct",Double.NaN).isFinite() || !recipe.decision.stopPct.isFinite() ||
            !path.optDouble("costPct",Double.NaN).isFinite() ||
            !o.optDouble("cost",Double.NaN).isFinite() ||
            abs(path.optDouble("costPct")-o.optDouble("cost"))>0.001) return unknown
        val proof=o.optJSONObject("priceProof9043") ?: return unknown
        val entry=try { LabelMark8386.decode(proof.getJSONObject("entry")) } catch (_:Exception){return unknown}
        val outcome=try { LabelMark8386.decode(proof.getJSONObject("outcome")) } catch (_:Exception){return unknown}
        if (entry.mint!=p.optString("assetId") || outcome.mint!=entry.mint ||
            entry.observedAtMs!=path.optLong("entryMs") ||
            outcome.observedAtMs<path.optLong("lastMs") ||
            !LabelEvidence8386.extremePairProven9043(entry,outcome,proof.optBoolean("provenMigration"))) return unknown
        val stamps=path.optJSONArray("firstTargetMs") ?: return unknown
        val targetIds=path.optJSONArray("targetsNetPct") ?: return unknown
        val thresholds = if (pathVersion == 3) RunnerBarrierLearning9051.extendedTargets else RunnerBarrierLearning9051.targets
        if(stamps.length()!=thresholds.size || targetIds.length()!=stamps.length())return unknown
        for(i in thresholds.indices)if(targetIds.optDouble(i)!=thresholds[i].toDouble())return unknown
        val hits=LongArray(stamps.length()){if(stamps.isNull(it))0L else stamps.optLong(it,-1L)}
        val entryMs=path.optLong("entryMs")
        val last=path.optLong("lastMs")
        val gap=path.optLong("maxGapMs",-1)
        val n=path.optInt("n",-1)
        val stop=if(path.isNull("firstStopMs"))0L else path.optLong("firstStopMs",-1)
        // Legacy rows retain their conservative grading. No prefix inferred across a historical gap.
        return if (pathVersion>=2) RunnerBarrierLearning9051.prefixLabels9057(t,entryMs,recipe.entryLatencyMs,last,gap,n,stop,hits,
            path.optLong("prefixLast9057",-1),path.optInt("prefixN9057",-1))
        else RunnerBarrierLearning9051.labels(t,entryMs,recipe.entryLatencyMs,last,gap,n,stop,hits)
    }

    private fun trim(dest: File) {
        val tmp=File(dest.path+".tmp9051")
        FileInputStream(dest).use { input ->
            input.channel.position((dest.length()-KEEP_BYTES).coerceAtLeast(0L))
            input.bufferedReader().use { r ->
                r.readLine()  // first row may be partial
                tmp.bufferedWriter().use { w -> r.forEachLine { w.appendLine(it) } }
            }
        }
        if(!tmp.renameTo(dest))tmp.delete()
    }

    private data class Scoped(val lane:String,val row:RunnerBarrierLearning9051.Sample) {
        fun key() = Triple(lane,row.asset,row.decision)
    }
    private fun expandedLabels(stored: IntArray): IntArray? = when (stored.size) {
        RunnerBarrierLearning9051.HEADS -> IntArray(RunnerBarrierLearning9051.extendedHeads) { stored.getOrElse(it) { -1 } }
        RunnerBarrierLearning9051.extendedHeads -> stored
        else -> null
    }

    private fun decode(line:String): Scoped? { return try {
        if(line.length>4096)return null
        val c=line.split('\t')
        if(c.size!=6 && !(c.size==7 && c[6] in setOf(FEATURE_SCHEMA_9056,FEATURE_SCHEMA_9058,SCHEMA)))return null
        val lane=scope(c[0]) ?: return null
        val storedLabels=c[5].split(',').map{it.toInt()}.toIntArray()
        val y = expandedLabels(storedLabels) ?: return null
        if (y.size!=RunnerBarrierLearning9051.extendedHeads || y.none { it>=0 } || y.any { it !in -1..1 }) return null
        val raw=c[4].split(',').map{it.toDouble()}.toDoubleArray()
        val x=if(c.size==6 || c[6]==FEATURE_SCHEMA_9056) upgradeLegacy9056(raw) ?: return null
            else if (c[6]==FEATURE_SCHEMA_9058 && raw.size==flowWidth) DoubleArray(width){ if (it<flowWidth) raw[it] else Double.NaN }
            else if (c[6]==SCHEMA) raw else return null
        if(x.size!=width || y.size!=RunnerBarrierLearning9051.extendedHeads || y.any{it !in -1..1})null
        else Scoped(lane,RunnerBarrierLearning9051.Sample(c[1],c[2].toLong(),c[3].toLong(),x,y))
    } catch (_:Exception){null} }

    /** Bounded work on the existing strategy-lab batch turn. One eligible lane per cycle; every head is shadow. */
    fun train(nowMs:Long) {
        flush9098()
        val tail=LinkedHashMap<Triple<String,String,Long>,Scoped>()
        fun retain(r: Scoped) {
            if (r.row.available !in r.row.decision..nowMs) return
            val key=r.key()
            val previous=tail[key]
            if (previous!=null && previous.row.available<=r.row.available) return
            tail[key]=r
            if (tail.size>MAX_ROWS) tail.remove(tail.keys.first())
        }
        val restored = synchronized(history) { history.values.toList() }
        restored.forEach(::retain)
        var read=0
        file()?.takeIf { it.isFile }?.useLines { seq -> seq.forEach { line ->
            if(++read%128==0) JobCost8813.cooperate9043()
            decode(line)?.let(::retain)
        } }
        val by=tail.values.groupBy{it.lane}
        val eligible=by.keys.sorted().filter{lane->by.getValue(lane).size>=300}
        if(eligible.isEmpty()){status="waiting rows="+tail.size+" scopes="+by.size;return}
        val lane=eligible[Math.floorMod(cursor++,eligible.size)]
        val rs=by.getValue(lane).map{it.row}.sortedBy{it.decision}.takeLast(SCOPE_ROWS)
        val split=RunnerBarrierLearning9051.split(rs, RunnerBarrierLearning9051.extendedHeads)
        val heads=LinkedHashMap<Int,RunnerBarrierLearning9051.Fit>()
        for(h in 0 until RunnerBarrierLearning9051.extendedHeads){
            JobCost8813.cooperate9043()
            RunnerBarrierLearning9051.fit(split,h,JobCost8813::cooperate9043)?.let{heads[h]=it}
        }
        val published=System.currentTimeMillis()
        val next=models.filterValues { published-it.published in 0L..MODEL_TTL }.toMutableMap()
        if(heads.isEmpty())next.remove(lane) else next[lane]=ScopeModel(published,heads)
        while(next.size>16)next.remove(next.minByOrNull{it.value.published}!!.key)
        models=next.toMap()
        status="lane="+lane+" retained="+rs.size+" split="+split.train.size+"/"+split.valid.size+"/"+split.test.size+
            " distinct="+rs.map{it.asset}.toSet().size+" heads="+heads.size+"/"+RunnerBarrierLearning9051.extendedHeads+" [MARK_PROXY_SHADOW] assetBalanced9055=true "+
            heads.entries.joinToString(" "){(h,fit)->
                val m=fit.metrics
                headName(h)+
                    ":windows"+m.n+"/assets"+m.assets+"/posWindows"+m.positives+"/AP"+round(m.averagePrecision)+"/base"+round(m.baseRate)+
                    "/Brier"+round(m.brier)+"/const"+round(m.constantBrier)
            }
    }
    private fun headName(head: Int): String {
        for ((h, horizon) in RunnerBarrierLearning9051.horizons.withIndex())
            for ((i, target) in RunnerBarrierLearning9051.extendedTargets.withIndex())
                if (RunnerBarrierLearning9051.headIndex(h, i) == head) return "${horizon / 60_000}m+$target"
        error("Unknown runner head $head")
    }

    private fun round(x:Double)=Math.round(x*10000.0)/10000.0

    /** Freeze a shadow prediction at decision time using the same feature contract as training. */
    fun prediction(p:JSONObject):JSONObject? {
        val snapshot=models
        if(snapshot.isEmpty())return null
        val lane=scope(p.optString("lane")) ?: return null
        val model=snapshot[lane] ?: return null
        val at=p.optLong("atMs")
        if(at-model.published !in 0L..MODEL_TTL || p.optDouble("agePrice",Double.NaN) !in 0.0..5.0)return null
        val x=features(p) ?: return null
        val a=JSONArray()
        for(h in 0 until RunnerBarrierLearning9051.extendedHeads)a.put(model.heads[h]?.let{round(it.model.predict(x))} ?: JSONObject.NULL)
        predicted.incrementAndGet()
        return JSONObject().put("kind","MARK_PROXY_SHADOW").put("modelPublishedMs",model.published).put("p",a).put("headSchema",3).put("liveAuthority",false)
    }

    fun statusLine()="sharedRunner9051["+status+" stored="+appended.get()+" censored="+censored.get()+
        " restored="+synchronized(history){history.size}+" direct9098="+windows.status()+" writeFailed="+writeFailed.get()+" predictions="+predicted.get()+" models="+models.size+" authority=NONE]"
}
