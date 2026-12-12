from pathlib import Path
import hashlib,json,subprocess,sys
w=Path('/workspace/scratch/c230fc83bfd0');root=w/'aate_9465';out=w/'analysis_9465_active_label_order';h=out/'host'
p=root/'lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/ForwardLabelRecipe9043.kt';(h/p.name).write_bytes(p.read_bytes())
(h/'OrderWitness.kt').write_text('''import com.lifecyclebot.engine.truth.ForwardLabelRecipe9043
fun main(){
 val play=ForwardLabelRecipe9043.Play(20.0,listOf(25.0 to 0.25))
 val r=ForwardLabelRecipe9043(1000000L,play,play,play,true,true,1000L,0L,1.0,20.0,0.75)
 val paths=listOf("early_trail_then_late_loss" to listOf(1.0,2.0,2.0,1.45,1.40,1.38,0.50),
                  "early_stop_then_late_runner" to listOf(1.0,0.75,0.70,2.0,2.0,1.40),
                  "same_endpoint_extrema_reverse_order" to listOf(1.0,0.50,2.0,2.0,1.45,1.40,0.50))
 val line=r.javaClass.getDeclaredMethod("line9043",Double::class.javaPrimitiveType).apply{isAccessible=true}
 for((id,path) in paths){
  val gross=(path.last()-1)*100;val low=(path.min()-1)*100;val high=(path.max()-1)*100
  val old=r.edgeNet9043(gross,low,high,3.0,gross-3.0)
  var peak=1.0;var action="NONE";var trigger=-1;var triggerGain=Double.NaN;var delayed=Double.NaN
  for(i in 1 until path.size){
   val px=path[i];peak=maxOf(peak,px);val floor=if(peak>=1.10)(line.invoke(r,peak)as Double)else Double.NaN
   if(px<=0.80){action="STOP";trigger=i;triggerGain=(px-1)*100-3;break}
   if(floor.isFinite()&&px<=floor){action="TRAIL";trigger=i;triggerGain=(px-1)*100-3;break}
  }
  if(trigger>=0&&trigger+1<path.size)delayed=(path[trigger+1]-1)*100-3
  println("case=$id legacySummaryNet=$old firstObservedAction=$action atSeconds=${trigger*10} triggerMarkNet=$triggerGain next10sMarkNet=$delayed")
  check(old==-23.0)
  if(id=="early_trail_then_late_loss"){check(action=="TRAIL");check(kotlin.math.abs(delayed-37.0)<1e-8)}else{check(action=="STOP")}
 }
 println("ACTUAL_FROZEN_RECIPE_SUMMARY_ORDER_COUNTEREXAMPLES_PASS; chronological reads are controlled mark witnesses, not live fills or the live two-mark/partial policy")
}
''')
deps=Path('/tmp/aate-cortex-jvm-dependencies-1.9.24');cp=':'.join(str(p)for p in deps.glob('*.jar'));jar=out/'order.jar'
r=subprocess.run(['java','-Xmx512m','-cp',cp,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-classpath',cp,'-d',str(jar)]+[str(p)for p in h.glob('*.kt')],capture_output=True,text=True);(out/'compile.log').write_text(r.stdout+r.stderr)
if r.returncode:print(r.stdout+r.stderr);sys.exit(r.returncode)
r=subprocess.run(['java','-cp',str(jar)+':'+cp,'OrderWitnessKt'],capture_output=True,text=True);(out/'witness.log').write_text(r.stdout+r.stderr);print(r.stdout+r.stderr)
(out/'manifest.json').write_text(json.dumps({'owner_path':str(p.relative_to(root)),'owner_sha256':hashlib.sha256(p.read_bytes()).hexdigest(),'caller':'ForwardReturnLabeler7731.edgeTarget8915 -> edgeNet9043 -> EdgeModel8537.learn','legacy_recipe':'FORWARD_8366_EDGE_8910_V1','scope':'Complete actual ForwardLabelRecipe9043; reflection invokes its unchanged private line9043. Controlled chronological mark comparison isolates information lost by min/max summary. The original optional stop-fill argument stays at its actual unknown default, so -23 is the legacy floor estimate, not an observed stop receipt. No production edits, no new trading policy, no raw bank relabel, no execution profitability claim.','required_followthrough':['Version any ordered label recipe; retain legacy labels and trained coefficients as separately identified evidence.','Replay exact source/receipt clocks, the original entry, live two-mark trail, original remaining-quantity partials, same economic denominator and observed delayed quotes.','Migrate every actual training/serving consumer together; endpoint scalar cannot prove chronological stop priority.']},indent=2)+'\n');sys.exit(r.returncode)
