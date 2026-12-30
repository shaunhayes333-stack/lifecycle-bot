"""Compile the real Cortex scheduling branches with controlled clock, executor and projection boundaries."""
from pathlib import Path
import argparse, subprocess, tempfile
ROOT = Path(__file__).resolve().parents[2]
ENGINE = Path("lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine")

def section(s, a, b):
    i=s.index(a)
    return s[i:s.index(b,i)]

def voters(v, old):
    block=section(v,"    // One stage snapshot","    private fun regime()")
    if old:
        block+='    private fun <T> withinRead(ts:TokenState,lane:String,now:Long,read:()->T):T=read()\n'
    else:
        assert "val out = withinRead(ts, lane, nowMs)" in v
    pair=section(v,'        Voter("FORWARD_MODEL_EV"', '        Voter("SCORE_EXPECTANCY"')
    return ("""
object TokenMetricStageRouter {
    data class Snapshot(val token:TokenState, val time:Long)
    var n=0
    fun snapshot(ts: TokenState, now:Long=999L):Snapshot { n++; return Snapshot(ts,now) }
}
object ForwardReturnLabeler7731 {
    var n=0
    fun signature8051(t:TokenState,lane:String):Pair<String,String> { n++; return lane to t.mint }
}
object ForwardOutcomeModel {
    data class Forecast(val expectedPnl:Double, val pWin:Double, val samples:Long, val source:String)
    var n=0
    fun forecast(l:String,score:Int,quality:String,regime:String,stage:String):Forecast {
        n++
        return if(l=="CORE") Forecast(0.0,.5,2L,"bootstrap") else Forecast(0.0,.5,20L,"fine")
    }
}
object FrameTest {
    private val PCT=doubleArrayOf()
    private val PROB=PCT
    private fun fin(d:Double?)=d?.takeIf { it.isFinite() }
    private fun regime()="REGIME"
"""+section(v,"    class Voter(","    const val FIRST_BLOCK_SUPPLY")+block+"""
    val readers=listOf(
"""+pair+"""
    )
    fun runTests(old:Boolean) {
        val a=TokenState("same")
        val b=TokenState("same")
        val x=withinRead(a,"CORE",11L) {
            val first=stage(a,11L)!!
            repeat(4){ check(stage(a,11L)===first) }
            first
        }
        val y=withinRead(b,"CORE",11L) { stage(b,11L)!! }
        println("second input received first snapshot="+(y.token===a)+" source time="+y.time)
        check((x===y)==old)
        if(!old)check(y.token===b && y.time==11L && TokenMetricStageRouter.n==2)
        fun values(l:String)=withinRead(a,l,11L) { readers.map{it.read(a,l,11L)} }
        val baseline=values("CORE")
        val fine=values("EXPRESS")
        println("bootstrap="+baseline+" measured="+fine+" lookups="+ForwardOutcomeModel.n)
        check(fine==listOf(0.0,.5))
        check(baseline==if(old)fine else listOf(null,null))
        check(ForwardOutcomeModel.n==if(old)4 else 2)
        check(ForwardReturnLabeler7731.n==ForwardOutcomeModel.n)
        if(!old) {
            withinRead(a,"CORE",11L) {
                val outer=stage(a,11L)
                try { withinRead(b,"CORE",11L) { check(stage(b,11L)!!.token===b); error("worker failure") } }
                catch (_:IllegalStateException) {}
                check(stage(a,11L)===outer)
            }
            check(stage(a,11L)!==stage(a,11L))
        }
    }
}
""").replace("com.lifecyclebot.engine.truth.","").replace("com.lifecyclebot.engine.","")

def program(root, old):
    path=root/ENGINE/"cortex"
    v=(path/"CortexVoters7885.kt").read_text()
    c=(path/"Cortex7885.kt").read_text()
    a=(root/ENGINE/"truth/CandidateAdmission8136.kt").read_text()
    region=section(a,"if (c.historyUnavailable8283.isNotEmpty()) trace", "if (nativeOptional8213) trace")
    native='\n'.join(x for x in region.splitlines() if x.strip().startswith(("val signedNative =", "val nativeOptional8213 =", "val nativeLive8259 =", "optionalNativeContextClears8213(c, decisionGross)")))
    assert (native.count("optionalNativeContextClears8213(")==(2 if old else 1))
    assert (region.index("val nativeLive8259")>region.index("return done(Terminal8136.DEFER_DATA")) == (not old)
    p=(path/"CortexOpportunityPolarity8522.kt").read_text()
    direction=section(p,"    const val MAX_AGE_MS_8522","    private val lanes")
    evidence=section(p,"    internal fun candidateEvidence8522","    /** Pure projection")
    return voters(v,old)+"""
object CortexRank8325 {
    data class LaneRank8325(val lane:String="CORE", val rows:Int=60, val orderedBy:String="edge",
        val verdict:String="INVERTED", val inversionStable:Boolean=true,
        val refuseCount8527:Int=20, val strongCount8527:Int=20,
        val refuseNetLowerPct8527:Double=1.0, val strongNetUpperPct8527:Double=-1.0)
}
object Cortex7885 {
    class Opinion(val lane:String, val score:Int=0, val eligible:Boolean=true, val gradeable:Boolean=true,
                  val confidence:Int=75, val ownershipConviction7948:Double=0.0)
    class Input(val originalOpinions8522:Map<String,Opinion>?, val v3Score:Int?=80,
                val v3Confidence:Int?=70, val verifiedV3At9645:Long=1, val verifiedV3Available9645:Long=1)
    class Prediction(val earned:java.util.BitSet)
    data class Assessment(val ids:List<String>, val raws:DoubleArray, val prediction8076:Prediction?,
        val opportunitySource8522:Input?, val lane:String="CORE", val inputAtMs8522:Long=5001)
}
object CandidateControl {
    enum class Decision { TAKE_CANDIDATE, REFUSE, ABSTAIN }
"""+direction+evidence+"""
    fun runTests() {
        val r=CortexRank8325.LaneRank8325()
        fun take(x:CortexRank8325.LaneRank8325)=inverseRankVerified8527(x,"CORE",Decision.TAKE_CANDIDATE)
        fun refuse(x:CortexRank8325.LaneRank8325)=inverseRankVerified8527(x,"CORE",Decision.REFUSE)
        check(take(r) && refuse(r))
        check(!take(r.copy(refuseNetLowerPct8527=0.0)) && !refuse(r.copy(strongNetUpperPct8527=0.0)))
        check(!take(r.copy(inversionStable=false)) && !refuse(r.copy(lane="EXPRESS")))
        check(!take(r.copy(rows=59)) && !refuse(r.copy(strongCount8527=19)))
        val bits=java.util.BitSet().apply { set(0,3) }
        val pooled=Cortex7885.Assessment(listOf("FORWARD_MODEL_EV","FORWARD_MODEL_PWIN"),doubleArrayOf(2.0,.6),
            Cortex7885.Prediction(bits), Cortex7885.Input(mapOf("CORE" to Cortex7885.Opinion("CORE"))))
        val pooledPass=candidateEvidence8522(pooled)
        println("pooled forecast alone counts as mint evidence=$pooledPass")
        check(pooledPass==CortexVoters7885.old)
        if (!CortexVoters7885.old) for (id in pooled.ids)
            check(!candidateEvidence8522(pooled.copy(ids=listOf(id), raws=doubleArrayOf(0.6))))
        val direct=pooled.copy(ids=pooled.ids+"V3_SCORE",raws=pooled.raws+80.0)
        check(candidateEvidence8522(direct))
        val only=direct.copy(ids=listOf("V3_SCORE"),raws=doubleArrayOf(80.0))
        check(!candidateEvidence8522(only.copy(inputAtMs8522=5002)))
        check(!candidateEvidence8522(only.copy(raws=doubleArrayOf(79.0))))
        val specialist=only.copy(ids=listOf("SPEC_OWN_SCORE"),raws=doubleArrayOf(0.0))
        check(candidateEvidence8522(specialist))
        check(!candidateEvidence8522(specialist.copy(opportunitySource8522=Cortex7885.Input(
            mapOf("CORE" to Cortex7885.Opinion("CORE",eligible=false))))))
        bits.clear()
        check(!candidateEvidence8522(direct))
    }
}
class TokenState(val mint:String, val entryScore:Double=22.0)
object CortexVoters7885 {
    const val old=OLD
    var clock=100000L
    val laneFree8169=BooleanArray(350)
    val submitted=java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
    private val refreshPool8187=object {
        var fail=false
        fun execute(r:Runnable) { if(fail) error("controlled refusal"); submitted.add(r) }
    }
    var hook:(()->Unit)?=null
    private fun timedRead8187(i:Int,ts:TokenState,lane:String,wall:Long,unused:Any?):Double {
        hook?.invoke()
        return i.toDouble()
    }
""".replace("OLD",str(old).lower())+section(v,"    const val VOTER_CACHE_TTL_MS_8187","    private val refreshPool8187")+"""
    val reject="""+section(v,"java.util.concurrent.RejectedExecutionHandler","    )").strip().rstrip(',')+"\n"+section(v,"    fun cacheFresh8187","    private fun timedRead8187")+section(v,"    private fun scheduleRefresh8187","    // ── V5.0.8289").replace("System.currentTimeMillis()","clock")+"""
    fun runTests(){
        val ts=TokenState("mint")
        fun request(i:Int)=scheduleRefresh8187(i,cacheKey8187(i,ts.mint,"CORE"),ts,"CORE")
        val executor=java.util.concurrent.Executors.newFixedThreadPool(1) as java.util.concurrent.ThreadPoolExecutor
        repeat(32){request(it)}
        check(submitted.size==1)
        val rejected=submitted.remove()
        reject.rejectedExecution(rejected,executor)
        println("rejected claims retained="+refreshQueued8291.size)
        check(refreshQueued8291.size==if(old)32 else 0)
        request(0)
        check(submitted.size==if(old)0 else 1)
        if(!old){
            reject.rejectedExecution(rejected,executor)
            submitted.remove().run()
            check(refreshFilled8291.get()==1L && refreshDropped8187.get()==1L)
        }
        refreshQueued8291.clear()
        voterCache8187.clear()
        refreshPool8187.fail=true
        request(1)
        check(refreshQueued8291.size==if(old)1 else 0)
        refreshPool8187.fail=false
        refreshQueued8291.clear()
        request(2)
        hook={clock+=REFRESH_STALE_MS_8291;request(2)}
        submitted.remove().run()
        hook=null
        println("newer claims retained="+refreshQueued8291.size+" superseded writes="+voterCache8187.size)
        check(refreshQueued8291.size==if(old)0 else 1)
        check(voterCache8187.size==if(old)1 else 0)
        submitted.remove().run()
        check(refreshQueued8291.isEmpty())
        voterCache8187.clear()
        if(!old) {
            val workers=java.util.concurrent.Executors.newFixedThreadPool(12)
            try {
                repeat(100){
                    val gate=java.util.concurrent.CyclicBarrier(12)
                    (0 until 12).map { i -> workers.submit {
                        gate.await(5,java.util.concurrent.TimeUnit.SECONDS)
                        request(i)
                        if (i%3==0) submitted.poll()?.run()
                    } }.forEach { it.get() }
                    while(submitted.isNotEmpty()) submitted.remove().run()
                    check(refreshQueued8291.isEmpty() && refreshJobs8291.isEmpty())
                    check(voterCache8187.size==12)
                    voterCache8187.clear()
                }
            } finally { workers.shutdownNow() }
            println("100 concurrent drains passed")
        }
        executor.shutdownNow()
    }
}
object SpecialistBrainBridge7542 {
    class Opinion
    class Snapshot(val originalOpinions8522: Map<String,Opinion>?)
    fun cachedSnapshot7650(m:String):Snapshot?=null
}
object CortexOpportunityPolarity8522 {
    data class Source(val mint:String,val lane:String,val mode:String,val version:Long,val feature:Long,
        val priceAtMs:Long,val price:Double,val a:Long,val b:Double,val c:Long,val d:Double,val e:Long,val f:Double,
        val g:Int,val h:Long,val j:Double,val k:Int?,val l:Int?)
    data class Projection(val version:Long, val result:String)
    fun appliesToLane8522(lane:String)=lane=="CORE"
    fun note8522(p:Projection)=p
    fun project8522(latest:Source,a:Source?,now:Long,mode:String,rank:Int?,reason:String)=
        Projection(latest.version,when{
            latest.mode!=mode->"MODE_MISMATCH"
            a==null->reason
            latest!=a->"CHANGED"
            rank==null->"NO_RANK"
            else->"BOUND"
        })
}
object rankCache8325 {
    var reads=0
    fun peekFresh8527(now:Long):Map<String,Int>? { reads++;return mapOf("CORE" to 1) }
}
object ProjectionControl {
    var granted=false
    var calls=0
    var schedules=0
    var mode="LIVE"
    var revision=1L
    var change=false
    var flipMode=false
    fun canon(s:String)=s
    fun accountMode8077()=mode
    fun provenOverStack8539(l:String)=granted
    fun operatorSource8522(ts:TokenState,lane:String,m:String,org:Any?,t:Long=1):CortexOpportunityPolarity8522.Source? {
        calls++
        return CortexOpportunityPolarity8522.Source(ts.mint,lane,m,revision,0,1,1.0,1,2.0,1,3.0,1,4.0,0,1,2.0,1,1)
    }
    fun cachedOrSchedule(t:TokenState,l:String,n:Long,onMiss:(String)->Unit,opportunitySource8522:CortexOpportunityPolarity8522.Source): CortexOpportunityPolarity8522.Source? {
        schedules++
        if(change) revision++
        if(flipMode) mode="PAPER"
        return opportunitySource8522
    }
"""+section(c,"    fun operatorOpportunity8522(","    private fun operatorDecision8522(")+"""
    fun runTests(){
        val ts=TokenState("mint")
        repeat(7542){check(operatorOpportunity8522(ts,"CORE","LIVE").result=="LIVE_STACK_UNPROVEN")}
        println("blocked source reads=$calls rank reads="+rankCache8325.reads+" schedules=$schedules")
        check(calls==if(CortexVoters7885.old)15084 else 7542)
        check(schedules==0)
        check(rankCache8325.reads==if(CortexVoters7885.old)7542 else 0)
        check(operatorOpportunity8522(ts,"OUT","LIVE").result=="OUTSIDE_SOLANA_NATIVE_SCOPE")
        check(operatorOpportunity8522(ts,"CORE","PAPER").result=="MODE_MISMATCH")
        granted=true
        check(operatorOpportunity8522(ts,"CORE","LIVE").result=="BOUND")
        change=true
        check(operatorOpportunity8522(ts,"CORE","LIVE").result=="CHANGED")
        flipMode=true
        check(operatorOpportunity8522(ts,"CORE","LIVE").result=="MODE_MISMATCH")
        flipMode=false;change=false;granted=false
        check(operatorOpportunity8522(ts,"CORE","PAPER").result=="BOUND")
        check(schedules==4)
    }
}
class C(val missingInputs:List<String>,val clears:Boolean,val signed:Boolean=false)
val chosen="TEST"
fun signedNative9885(c:C,setup:String,gross:Double):Boolean = c.signed && setup==chosen && gross>0
var checks=0
fun optionalNativeContextClears8213(c:C,gross:Double):Boolean {checks++;return c.clears}
fun admission(c:C,edge:Int?,decisionGross:Double):Pair<Boolean,Boolean>{
"""+native+"""
    return nativeLive8259 to nativeOptional8213
}
fun main(){
    FrameTest.runTests(CortexVoters7885.old)
    CandidateControl.runTests()
    CortexVoters7885.runTests()
    ProjectionControl.runTests()
    for(i in 0..7) {
        val c=C(if(i and 1==0) listOf("optional") else emptyList(),i and 2==0)
        val native=c.clears && i and 4==0
        check(admission(c,if(i and 4==0)null else 1,1.0)==(native to (native && c.missingInputs.isNotEmpty())))
    }
    println("8 native flag pairs matched, calls=$checks")
    check(checks==if(CortexVoters7885.old)6 else 4)
    if (!CortexVoters7885.old) {
        val c=C(listOf("optional"),false,true)
        check(admission(c,null,1.0)==(true to true))
        check(admission(c,1,1.0)==(false to false))
        check(checks==4)
    }
}
"""

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--deps-dir",type=Path,required=True)
    parser.add_argument("--baseline",type=Path)
    args=parser.parse_args()
    with tempfile.TemporaryDirectory() as tmp:
        for root in [args.baseline,ROOT]:
            if not root: continue
            body=Path(tmp)/"Check.kt"
            body.write_text(program(root, root==args.baseline))
            jar=Path(tmp)/"test.jar"
            deps=args.deps_dir
            subprocess.run(["java","-Xmx512m","-cp",str(deps/"*"),"org.jetbrains.kotlin.cli.jvm.K2JVMCompiler","-no-stdlib","-no-reflect","-classpath", str(deps/"kotlin-stdlib-1.9.24.jar"), "-d",jar,body],check=True)
            subprocess.run(["java","-cp",f"{deps}/*:{jar}","CheckKt"],check=True)
