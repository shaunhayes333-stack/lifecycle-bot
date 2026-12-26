from pathlib import Path
import os,sys,tempfile,subprocess
# Run with the JVM dependency directory as argument. Use the checked out Kotlin sources.
repo = Path(__file__).resolve().parents[2]
cp=os.pathsep.join(str(f.resolve()) for f in Path(sys.argv[1]).glob('*.jar'))
rel=Path('lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine')
def sec(s,a,b):
 i=s.index(a)
 return s[i:s.index(b,i)]
def block(s,a):return sec(s,a,'\n    }')+'\n    }\n'
def emit(i,root):
 b=(root/rel/'SpecialistBrainBridge7542.kt').read_text()
 t=(root/rel/'ToolkitSignalSheet.kt').read_text()
 start='        val shadow = shadowContext()'
 read=sec(b,start,'        val inputs9413')
 pub=sec(b,'        if (stableNativePublication9638(f,','        pruneOnInsert8169(now)')
 code='object Native'+str(i)+' {\n'+sec(b,'    private data class Cached','    private val cache')+'''
 private val cache=ConcurrentHashMap<String,Cached>()
 private const val CACHE_MS=2500L
'''+sec(b,'    internal fun completedCacheReadable9638','    fun snapshotCount8169')+block(b,'    fun cachedSnapshot7650(')+sec(b,'    internal fun completedCacheReusable9638','\n\n')+'\n'+sec(b,'    internal fun stableNativePublication9638','\n\n')+'''
 fun get(ts:TokenState, classification9686:ModeRouter.Classification?, now:Long):Snapshot{
 val paper=RuntimeModeAuthority.isPaper()
 val f=17
 val pre9413=0
 val hunterPickKey9465:String?=null
'''+read+'''
 val snapshot8372=Snapshot(f,null,ts.mint,
  if(ts.mint.startsWith("waiting")) mapOf("MOONSHOT" to Opinion(ChartTurn9727.NATIVE_PRESSURE)) else emptyMap())
 val completedAt9638=now
 val completedPaper9638=paper
 val completedHunter9638=hunterPickKey9465
 val completedFingerprint9638=f
'''+pub+'''
 return snapshot8372
 }
}
'''
 code+='object Sheet'+str(i)+' {\n'+sec(t,'    private const val CACHE_TTL_MS','    private val inFlight')
 code+=sec(t,'    private fun shadowContext()', '\n\n')+'\n'
 code+='''
 fun marketFingerprint(ts:TokenState)=17
 fun fallbackSheet(ts:TokenState, classification:ModeRouter.Classification?)=Sheet()
'''+block(t,'    private fun underMonitor9386(')+sec(t,'    private val lockFreeHits9366','    fun lockFreeLine9366()')+sec(t,'    internal fun electionSheet8522','    internal fun reusableDuringRefresh8491')+'''
 fun get(ts:TokenState,c:ModeRouter.Classification?,lockFree:Boolean):Sheet {
    if(lockFree)lockFreeHit9366(ts,c,false)?.let{return it}
    return underMonitor9386(ts,c,false){Sheet()}
 }
}
'''
 return code.replace('com.lifecyclebot.engine.truth.FdgGate8365.shadowOnly8393()', 'shadowFlag').replace('System.currentTimeMillis()','clock')
src='''import java.util.concurrent.ConcurrentHashMap
var clock=10000L
var shadowFlag=false
object RuntimeModeAuthority{var paper=false;fun isPaper()=paper}
object ModeRouter{enum class TradeType{FRESH_LAUNCH,UNKNOWN};data class Classification(val tradeType:TradeType,val confidence:Double=40.0)}
class TokenState(val mint:String)
class Opinion(val reason:String)
object ChartTurn9727{
 const val NATIVE_PRESSURE="PRESSURE"
 var pressureMint = ""
 fun pressureAvailable(mint:String, nowMs:Long)=mint == pressureMint
}
class Snapshot(val fingerprint:Int,val hunterPickKey9465:String?,val mint:String,
 val originalOpinions8522:Map<String,Opinion> = emptyMap())
class Sheet
object AllocMeter9261{var calls=0;fun end9263(key:String,x:Int){calls++}}
object PipelineHealthCollector{fun labelInc(s:String){}}
object RunnerGrabLane8343{fun refreshNative9499(t:TokenState,k:String,n:Long)=false}
'''+emit(2,repo)+'''
fun main(){
 val types=listOf(null,ModeRouter.Classification(ModeRouter.TradeType.UNKNOWN), ModeRouter.Classification(ModeRouter.TradeType.FRESH_LAUNCH))
 val modes=listOf(false,true)
 for(i in 2..2){
 val native=Native2::get
 val sheet=Sheet2::get
 val read=Native2::cachedSnapshot7650
 var k=0;var wrong=0;var badRead=0;var badSheet=0;var ok=0;var misses=0
 AllocMeter9261.calls=0
 for(a in types)for(b in types)for(p in modes)for(q in modes)for(x in modes)for(y in modes)for(lockFree in modes)for(dt in listOf(-1L,0L,2500L,2501L,5000L,5001L)){
    val ts=TokenState("case"+k++)
    clock=10000L
    RuntimeModeAuthority.paper=p;shadowFlag=x
    val one=native(ts,a,clock)
    val s=sheet(ts,a,lockFree)
    clock+=dt
    RuntimeModeAuthority.paper=q;shadowFlag=y
    val same=p==q && x==y
    val expect=same && a==b && dt in 0L..2500L
    val visible=same && dt in 0L..5000L
    if((read(ts.mint,clock)===one)!=visible)badRead++
    val hit=native(ts,b,clock)===one
    if(hit && !expect)wrong++
    if(!hit && expect)misses++
    if(hit && expect)ok++
    if((sheet(ts,b,lockFree)===s)!=expect)badSheet++
 }
 println("impl=$i pairs=$k correctHits=$ok missedHits=$misses wrongReuse=$wrong mixedRead=$badRead outerMismatch=$badSheet preMeters=${AllocMeter9261.calls}/${k*2}")
 check(wrong+misses+badRead+badSheet==0 && ok==48 && k==1728 && AllocMeter9261.calls==k*2)
 RuntimeModeAuthority.paper=false
 shadowFlag=false
 val waiting=TokenState("waiting-live")
 val before=native(waiting,null,clock)
 ChartTurn9727.pressureMint="other"
 check(native(waiting,null,clock+1)===before)
 ChartTurn9727.pressureMint=waiting.mint
 check(native(waiting,null,clock+2)!==before)
 for ((paper,shadow) in listOf(true to false,false to true)) {
    RuntimeModeAuthority.paper=paper
    shadowFlag=shadow
    val control=TokenState("waiting-$paper-$shadow")
    ChartTurn9727.pressureMint=control.mint
    val original=native(control,null,clock)
    check(native(control,null,clock+2)===original)
 }
 println("pressure cache controls passed")
 }
}
'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'Cache.kt';p.write_text(src)
 subprocess.run(['java','-Xmx384m','-cp',cp,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-nowarn','-no-stdlib','-no-reflect','-classpath',cp,'-d',d,p],check=True)
 subprocess.run(['java','-cp',d+os.pathsep+cp,'CacheKt'],check=True)
