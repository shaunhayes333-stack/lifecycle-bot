#!/usr/bin/env python3
"""Offline discovery scheduling, birth and recovery controls, optionally paired with 0bf026832.

Compiles the actual Kotlin scheduler, hydration and recovery owners. Service, Android,
data budget, HTTP, clock delay, diagnostic sinks and cache are fixtures. The two birth
visits invoke the worker after admission and do not simulate the cooldown timer.
No Android, real-provider latency, execution or trading-performance inference.
"""
from pathlib import Path
import argparse
import os
import subprocess as sp
import tempfile

repo = Path(__file__).resolve().parents[2]
app = repo / "lifecycle_apk/app"
main = app / "src/main/kotlin/com/lifecyclebot"
test = app / "src/test/kotlin/com/lifecyclebot/engine"
eng = main / "engine"
classes = [
    eng / "truth" / f"{n}.kt" for n in (
        "HeardClock9075", "FastLaneRetry9054", "FastLaneClaims9321", "EntryHydrationWake9641",
        "EntryZone9627", "DowntimeRecovery8430", "LabelEvidence8386", "TokenBirthHydrator7441",
        "BirthHydrationRequests9310",
    )
] + [main / "network/OhlcvRequestQueue8401.kt", eng / "DecisionCycleQueue9302.kt"]
tests = [
    "Aate8527BirthHydrationRetryTest", "Aate8527DowntimeRecoveryTest", "Aate8430DowntimeRecoveryTest",
    "Aate9755BirthPriorityTest",
    "Aate9641EntryHydrationWakeTest", "Aate9628OneCheckPerCoinTest", "AateLaunchBreadthTest",
]


def run(deps, wd, parent):
    wd.mkdir(exist_ok=True)

    def truth(owner, begin, end):
        src = (eng / "truth" / (owner + ".kt")).read_text()
        return src[src.index(begin):src.index(end, src.index(begin))]

    def K(name, s):
        (wd / name).write_text(s)

    # The current EntryZone reads the real per-mint buyer tape. The 9644 reference
    # predates that dependency and keeps its own source set.
    demand = [] if parent else [
        eng / "NativeDecisionEnrollment8372.kt",
        eng / "DecisionSnapshot9302.kt", eng / "market/BuyerFlow8666.kt", eng / "truth/NativeCore9765.kt",
        eng / "market/BuyerFlowEvidence9056.kt", eng / "truth/LaunchWindow9292.kt",
    ]
    for path in classes + demand:
        K(path.name, sp.check_output(
            ["git", "show", f"0bf026832:{path.relative_to(repo)}"], cwd=repo, text=True
        ) if parent else path.read_text())

    K('Candle.kt',(main/'data/Models.kt').read_text().split('data class Position(')[0]+'''
 data class TokenState(val mint:String,val symbol:String="",val lastLiquidityUsd:Double=0.0,val lastMcap:Double=9000.0,val lastPrice:Double=0.0,val lastPriceUpdate:Long=0L)
 ''')
    K('Looper.kt','''package android.os
 class Looper(val thread:Thread) {companion object {fun getMainLooper():Looper?=null}}
 ''')
    K('App.kt','''package com.lifecyclebot
 object AATEApp { fun appContextOrNull(): Any?=null }
 ''')
    K('StubOk.kt','''package okhttp3
 import java.util.concurrent.TimeUnit
 class Request(val body: String) { class Builder { var body=""; fun url(s:String)=this;fun header(k:String,v:String)=this;fun post(b:String):Builder{body=b; return this};fun build()=Request(body) } }
 class MediaType { companion object {fun String.toMediaType()="M"} }
 class RequestBody { companion object {fun String.toRequestBody(m:String)=this} }
 class Response(val code:Int,val raw:String=""): AutoCloseable { val isSuccessful get()=code==200;val body get()=this;fun string()=raw;override fun close(){} }
 class Http {fun callTimeout(t:Long,u:TimeUnit)=this;fun connectTimeout(t:Long,u:TimeUnit)=this;fun readTimeout(t:Long,u:TimeUnit)=this;fun build()=this}
 ''')
    K('StubNet.kt','''package com.lifecyclebot.network
 import com.lifecyclebot.data.Candle
 object SharedHttpClient { fun builder()=okhttp3.Http() }
 object DataBudget9369 {fun spent9369()=true}
 object HostCircuitInterceptor {fun isSyntheticBlock(resp:okhttp3.Response) = resp.code==599}
 object PumpCurveKeys7269 {fun isPumpMint8658(m:String)=m.endsWith("pump") /* Fixture recognizes only the suffix used here. */
  /* 5.0.9727: the birth reader derives a create-only address first. Decoding is real; a fixture mint is not a 32-byte key, so
     production takes its malformed-mint path. A 32-byte mint here must fail loudly, never silently skip the read. */
  fun base58Decode7392(s:String):ByteArray? {var n=java.math.BigInteger.ZERO;for(c in s){val i="123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz".indexOf(c);if(i<0)return null;n=n*java.math.BigInteger.valueOf(58)+java.math.BigInteger.valueOf(i.toLong())}
   val body=n.toByteArray().dropWhile{it==0.toByte()}.toByteArray();val out=ByteArray(s.takeWhile{it=='1'}.length)+body;return out.takeIf{it.size==32}}
  fun findProgramAddress7392(seeds:List<ByteArray>,programId:String):String? =throw AssertionError("fixture mint became a real key")}
 object KeylessRpc8359 {var syntheticFailures=0;fun beforeCall8359(s:String)=true;fun afterCall8359(s:String,i:Int,n:Int=0){if(i==599)syntheticFailures++};fun label8359(s:String)=s;fun noteRpcError8441(s:String,n:String,i:Int,r:String){}}
 // Malformed discovery fixtures contain no signed creation events. Compile the actual window
 // reader and reject accidental network use. Aate9755OpeningTest covers signed openings.
 object HeliusCurveTape8354 {const val PUMP_PROGRAM_8354="fixture";fun pumpEmitted9105(logs:List<String>):List<Int> =emptyList()}
 object PumpRoute9118 {fun curveOf9118(m:String):String = error("No curve read in offline discovery")}
 object ChainLaunchFeed8179 {
  const val MARKET_TX_VERSION_9101=1
  class Data(val mint:String,val creator:String)
  class OpeningTrade(val mint:String,val user:String,val isBuy:Boolean,val tokens:Double)
  fun decodeCreateEventLine8840(s:String):Data?=null
  fun openingTrade(s:String):OpeningTrade?=error("Unexpected trade in malformed fixture")
 }
 internal object SolanaOhlcvFeed6916 {
  data class Wait(val cooldown:Boolean=true,val waitMs:Long=12_000)
  fun providerSlotWait7809(n:Long)=Wait()
  fun cachedCandles8253(m:String,t:String,l:Int,nowMs:Long)=listOf(Candle(1799999340000L,0.0025,0.0,0.0,0.0))
  fun fetchAnswer8527(m:String,t:String,l:Int):OhlcvRequestQueue8401.Answer<Candle> =error("No wire permitted")
 }
 ''')
    K('StubCore.kt','''package com.lifecyclebot.engine
 import com.lifecyclebot.data.TokenState
 import org.json.JSONObject
 import okhttp3.Response
 object WalletManager {
  fun getWallet():WalletManager? = error("No wallet in offline discovery")
  fun boundedTradeRead9292(method:String,params:org.json.JSONArray,ms:Long):JSONObject? = error("No wire permitted")
 }
 object PipelineHealthCollector {fun labelSnapshotByPrefix6607(p:String):Map<String,Long> = emptyMap();fun labelInc(s:String){}}
 object BotRuntimeController {fun currentGeneration()=1L;fun isLiveGeneration(n:Long)=true}
 object TokenMetaCache {fun get(a:Any)=this;fun register(mint:String,creationTimeMs:Long,birthProven8418:Boolean=false){}}
 object RuntimeProviderAuthority6685 {fun configuredHeliusRpc()="helius";fun marketReadCandidates8359(a:Any?,m:String)=listOf("public")}
 object MarketDataIntegrity6492 {fun trustedMarketCapUsd(v:Double,s:String,n:String,l:Double)=v}
 object BotService {val status get()=this;val tokens=HashMap<String,TokenState>()}
 object HealthAwareHttp {
  var short=0; var long=0;var oldest=0;var tx=0
  fun execute(http:Any,req:okhttp3.Request,host:String):Response{
   val body=JSONObject(req.body)
   return when(body.getString("method")){
    "getSignaturesForAddress" -> {
       val mint=body.getJSONArray("params").getString(0)
       val n=body.getJSONArray("params").getJSONObject(1).getInt("limit")
       if(n==1000){long++; Response(599)} else if(++short==1)Response(503) else
         Response(200,"""{"result":[{"signature":"real","blockTime":1700000000,"slot":123,"err":null}]}""") }
    "getTransactionsForAddress" -> {oldest++;Response(599)}
    "getTransaction" -> {tx++;Response(200,"""{"result":{"transaction":{"signatures":["real"],"message":{"instructions":[{"program":"spl-token","parsed":{"type":"initializeMint2","info":{"mint":"M"}}}]}},"meta":{"err":null},"blockTime":1700000000}}""")}
    else->error("Unexpected request")
   }
  }
 }
 ''')
    K('StubTruth.kt','''package com.lifecyclebot.engine.truth
 object FeatureRevision8283 {fun revision8283(m:String)=0L}
 object ChainHistoryMark8541 {fun statusLine8541()=""}
 object LaunchEdge9275 {const val MAX_SNIPER_PCT_9275=10.0}
 object LaunchFacts8840 {fun needsCreateRecovery9310(m:String)=false;fun recoveredCreate9289(m:String,c:String,s:String,t:Long){}}
 object ChainConfirm8950 {fun rerun8957(m:String,t:Long,g:Long){}}
 object StoredBirth8418 {fun statusLine8418()=""}
 object CanonicalTokenBirthTime7440 {
    var ages = mapOf<String, Long>()
    fun launchAgeMs7767(ts:com.lifecyclebot.data.TokenState, nowMs:Long):Long? = ages[ts.mint]
    fun statusLine9515()=""
 }   // V5.0.9712: the 5.0.9572 hydrator's status line names the birth owner; the parent never did
 object AdmissionBirth8144 {
  data class Frame(val chainTime:Boolean, val birthMs:Long)
  var created: Map<String,Frame> = emptyMap()
  fun createFrameRead9465(mint:String):Frame?=created[mint]
  var published=0;fun existenceFloorMs8417(m:String):Long?=null;fun epochMs8144(t:Long)=t;fun notePumpCoinRecord8144(m:String,t:Long){};fun noteHistoryFloor8144(m:String,t:Long){};fun noteOldestSignature8144(m:String,t:Long){published++}}
 object MarketEvidence8346 {fun noteWalkSkippedKnown8346(){}}
 object LaunchBirth8169 {class Birth(val birthMs:Long);fun launchBirth8169(m:String,t:Long):Birth?=null}
 object InputLanded9411 {const val BIRTH_9411="b";fun landed9411(m:String,k:String){}}
 ''' + 'object TokenFacts {\n' + truth('TokenFacts', '    fun poolVaultUnderActiveCurve9628(source:', '    private const val CURVE_OWNS_DEPTH_MAX_AGE_MS_9628') + '}\nobject OnChainDepth8038 {\n' + truth('OnChainDepth8038', '    data class Read(', '    private val vaultsOf') + '}\n')
    K('Diagnostics.kt','''package com.lifecyclebot.engine.truth
 object CoinGrades9286 {
     fun decision(mint: String, lane: String, setup: String, mode: String,
                  at: Long, stage: String, detail: org.json.JSONObject) {}
 }
 object RunnerHunter9230 {
     const val ORIGIN_9234 = "RUNNER_PICK_9230"
     fun filled9416(mint: String, at: Long) {}
 }
 object CandidateMarkFresh8094 {
     const val FRESH_MS_8094 = 15_000L
 }
 ''')
    K('StubCortex.kt','''package com.lifecyclebot.engine.cortex
 object LaneCheatSheet8323 { fun mcapMin8323(s:String)=0.0;fun mcapMax8323(s:String)=1e9 }
 ''')
    if not parent:
        # Compile the real caller and its nested trade type together. The
        # standalone witness tests cannot catch Kotlin resolution at the caller.
        service = (eng / "BotService.kt").read_text()
        begin = service.index("    private fun ownTradesDeny9774(")
        end = service.index("    private fun dispatchProtectiveExit7176(", begin)
        K("OwnTradeWitness9774.kt", (eng / "sell/OwnTradeWitness9774.kt").read_text())
        K("TradeInput.kt", """package com.lifecyclebot.engine.truth
object TradeTape8100 {
    data class Print(val atMs: Long, val priceSol: Double, val priceOnly: Boolean)
    var rows = emptyList<Print>()
    fun observedPrints8287(mint: String, now: Long, window: Long) = rows
}
""")
        K("WitnessCaller.kt", """package com.lifecyclebot.engine
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.TradeTape8100
import com.lifecyclebot.engine.truth.TradeTape8100.Print
import org.junit.Assert.*
import org.junit.Test
class WitnessCallerTest {
    private object ForensicLogger { fun lifecycle(tag: String, details: String) {} }
    private class Entry(val entryTime: Long, val entryPrice: Double)
    private val TokenState.position get() = Entry(100000L, 1.0)
""" + service[begin:end] + """
    @Test fun onlyExecutedTradesEnterTheWitness() {
        val token = TokenState("offline")
        val entry = Print(99000L, 1.0, false)
        val recent = Print(139000L, 1.1, false)
        try {
            TradeTape8100.rows = listOf(entry, recent.copy(priceOnly = true))
            assertFalse(ownTradesDeny9774(token, 0.01, 140000L))
            TradeTape8100.rows = listOf(entry, recent)
            assertTrue(ownTradesDeny9774(token, 0.01, 140000L))
            assertFalse(ownTradesDeny9774(token, 0.95, 140000L))
            assertFalse(ownTradesDeny9774(token, 0.01, 160000L))
        } finally { TradeTape8100.rows = emptyList() }
    }
}
""")
        # Exercise the production age predicate and buyer check. The birth store
        # and downstream chart worker are fixtures. No network or Android service.
        hour = truth("ChartDirection9607", "    private const val LAUNCH_HOUR_MS_9744 =", "\n")
        age = truth("ChartDirection9607", "    internal fun launchHour9744(", "    /** V5.0.9764")
        opener = truth("ChartDirection9607", "    internal const val OPENER_MS_9751 =", "\n")
        breadth = truth("ChartTurn9727", "    internal fun launchBreadthNow(", "    private val LAUNCH_BUYER_REASONS_9773")
        K("LaunchScope.kt", '''package com.lifecyclebot.engine.truth
import com.lifecyclebot.data.TokenState
import org.junit.Assert.*
import org.junit.Test

object ChartDirection9607 {
''' + opener + '\n' + hour + '\n' + age + '''
}
object ChartTurn9727 {
''' + breadth + '''
    val calls = mutableListOf<Triple<String, String?, Long>>()
    fun refused(mint: String, reason: String?, nowMs: Long) {
        calls.add(Triple(mint, reason, nowMs))
    }
}
class LaunchScopeTest {
    @Test fun theOpeningBurstAloneDoesNotProveContinuedBuying() {
        val mint = "buyer-scope-pump"
        val birth = 5000000L
        AdmissionBirth8144.created = mapOf(mint to AdmissionBirth8144.Frame(true, birth))
        val buyers = com.lifecyclebot.engine.market.BuyerFlow8666
        try {
            repeat(3) { i ->
                buyers.note(mint, "ABC"[i].toString().repeat(43), 1.0, true, birth + i * 500L, "swap$i")
            }
            assertTrue(ChartTurn9727.launchBreadthNow(mint, birth + 3000L) != 3)
            buyers.note(mint, "D".repeat(43), 1.0, true, birth + 3000L, "after")
            assertEquals(3, ChartTurn9727.launchBreadthNow(mint, birth + 3000L))
        } finally {
            buyers.clearForTest()
            AdmissionBirth8144.created = emptyMap()
        }
    }

    @Test fun buyerWaitReportsItsExactMintReasonAndTime() {
        val coin = TokenState("discovery-fixture-pump", lastMcap = 4097.0)
        val now = 4000000L
        val why = "ENTRY_ZONE_BUYER_EVIDENCE_UNAVAILABLE"
        ChartTurn9727.calls.clear()
        try {
            CanonicalTokenBirthTime7440.ages = mapOf(coin.mint to 3600000L)
            assertTrue(ChartDirection9607.launchHour9744(coin, now))
            assertEquals(why, EntryZone9627.beforeSigning(coin, now))
            assertEquals(listOf(Triple(coin.mint, why, now)), ChartTurn9727.calls)
            CanonicalTokenBirthTime7440.ages = mapOf(coin.mint to 3600001L)
            assertFalse(ChartDirection9607.launchHour9744(coin, now))
            assertEquals("ENTRY_ZONE_PUMP_LAUNCH_BELOW_FLOOR_9673",
                         EntryZone9627.beforeSigning(coin.copy(lastMcap = 1999.0), now))
            assertEquals(1, ChartTurn9727.calls.size)
        } finally {
            ChartTurn9727.calls.clear()
            CanonicalTokenBirthTime7440.ages = emptyMap()
        }
    }
}
''')
    K('Pair.kt','''package com.lifecyclebot.engine
 import com.lifecyclebot.engine.truth.*
 import com.lifecyclebot.network.*
 import java.util.concurrent.Semaphore
 import kotlinx.coroutines.runBlocking
 fun main()=runBlocking {
  for(origin in listOf("ENTRY_HYDRATION_LANDED_9641","ZONE_CROSS_10K_9628","PROOF_LANDED_9409","UNKNOWN")) {
     var ms=0L
     val slots=Semaphore(0)
     val reserve=Semaphore(3)
     val owner=FastLaneRetry9054(Semaphore(2),reserve,{ms*1000000L},{wait->ms+=wait;slots.release()})
     val got=owner.acquire(origin,slots,3000000000L){true}
     if(got) owner.release(origin,slots)
     println("$origin got=$got waitedMs=$ms reserve=${reserve.availablePermits()}")
  }
  val before=EntryHydrationWake9641.Snapshot9641(1,0.02,100)
  for(after in listOf(before.copy(revision=2),before.copy(revision=2,priceObservedAtMs=99),before.copy(priceObservedAtMs=101))) println("hydration $after ${EntryHydrationWake9641.outcome9641(before,after)}")
  val hydrate=TokenBirthHydrator7441.javaClass.getDeclaredMethod("hydrate",String::class.java,Boolean::class.javaPrimitiveType)
  hydrate.isAccessible=true
  repeat(2){hydrate.invoke(TokenBirthHydrator7441,"M",false)}
  println("birth short=${HealthAwareHttp.short} long=${HealthAwareHttp.long} oldest=${HealthAwareHttp.oldest} tx=${HealthAwareHttp.tx} syntheticFailures=${KeylessRpc8359.syntheticFailures} published=${AdmissionBirth8144.published}")
  val boot=1800000000000L
  fun observe(t:Long)=DowntimeRecovery8430.candleMark8430("D",boot-600000L,boot-600000L,boot-450000L,boot,t)
  check(observe(boot+5000).waiting)
  DowntimeRecovery8430.drain8430(boot+6000)
  val r=observe(boot+7000)
  println("cooldown cached mark=${r.mark?.observedAtMs} waiting=${r.waiting}")
 }
 ''')
    cp = os.pathsep.join(str(f) for f in deps.glob("*.jar"))
    sp.run([
        "java", "-Xmx768m", "-cp", str(deps / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-jvm-target", "17", "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", cp,
        "-d", str(wd / "run.jar"), *map(str, wd.glob("*.kt")),
        *([str(test / (n + ".kt")) for n in tests] if not parent else []),
    ], check=True)
    for names in [["com.lifecyclebot.engine.PairKt"]] + (
        [["org.junit.runner.JUnitCore", *["com.lifecyclebot.engine." + n for n in tests],
          "com.lifecyclebot.engine.truth.LaunchScopeTest", "com.lifecyclebot.engine.WitnessCallerTest"]] if not parent else []
    ):
        result = sp.run(["java", "-cp", str(wd / "run.jar") + os.pathsep + cp, *names],
                        cwd=app, text=True, stdout=sp.PIPE)
        print(result.stdout, flush=True)
        result.check_returncode()
        if len(names) == 1:
            verify(parent, result.stdout)


def verify(parent, output):
    acquired = "got=false waitedMs=0" if parent else "got=true waitedMs=75"
    result = "ADVANCED" if parent else "UNCHANGED"
    birth = ("short=1 long=2 oldest=1 tx=0 syntheticFailures=3 published=0" if parent
             else "short=2 long=0 oldest=0 tx=1 syntheticFailures=0 published=1")
    cached = "null waiting=true" if parent else "1799999400000 waiting=false"
    for line in (
        f"ENTRY_HYDRATION_LANDED_9641 {acquired} reserve=3",
        f"ZONE_CROSS_10K_9628 {acquired} reserve=3",
        "PROOF_LANDED_9409 got=true waitedMs=75 reserve=3",
        "UNKNOWN got=false waitedMs=0 reserve=3",
        f"priceObservedAtMs=100) {result}",
        f"priceObservedAtMs=99) {result}",
        "priceObservedAtMs=101) ADVANCED",
        f"birth {birth}",
        f"cooldown cached mark={cached}",
    ):
        if line not in output:
            raise AssertionError(line)

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--deps-dir", type=Path, required=True)
    parser.add_argument("--compare-9644", action="store_true", help="Requires git object 0bf026832")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="discovery-9645-") as folder:
        if args.compare_9644:
            print("Reference 0bf026832", flush=True)
            run(args.deps_dir.resolve(), Path(folder) / "before", True)
        print("Candidate", flush=True)
        run(args.deps_dir.resolve(), Path(folder) / "after", False)
