#!/usr/bin/env python3
"""Compare the complete authority-table owner with the frozen 9509 parent.

Compiles both owners, their real evidence readers, formulas and JobCost8813.
Only Android runtime observations, file locations and allocation meters are
adapters. The production semaphore proves batch exclusion during grading and
save. These controlled checks do not establish phone latency or trading profit.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

BASELINE = 'a200cad977ba04ea84022f45f28844435bcb36f416ad129cede6273b80d4de6e'

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--deps-dir', required=True, type=Path)
    ap.add_argument('--output-dir', type=Path)
    args = ap.parse_args()
    apk = Path(__file__).resolve().parents[1]
    repo = apk.parent
    src = apk/'app/src/main/kotlin/com/lifecyclebot'
    out = args.output_dir or Path(tempfile.mkdtemp(prefix='aate-authority-9510-'))
    out.mkdir(parents=True, exist_ok=True)
    generated = []
    hashes = {}
    def put(name, content):
        p = out/(name+'.kt'); p.write_text(content); generated.append(p)
    def read(relative):
        text = (src/relative).read_text()
        hashes[relative] = hashlib.sha256(text.encode()).hexdigest()
        return text
    def cut(text, start, end):
        a = text.index(start); return text[a:text.index(end, a)]
    current = read('engine/truth/AuthorityTable8887.kt')
    old = (repo/'ci/fixtures/authority_batch_9510/AuthorityTable9509.kt.inc').read_text()
    assert hashlib.sha256(old.encode()).hexdigest() == BASELINE, 'Frozen parent changed'
    put('AuthorityTable8887', current)
    if 'ResearchRow9729' in current:
        put('ResearchRow9729', read('engine/truth/ResearchRow9729.kt'))
    if 'SharedClock9730' in current:
        put('SharedClock9730', read('util/SharedClock9730.kt'))
    put('LegacyAuthorityTable9509', old.replace('object AuthorityTable8887 {', 'object LegacyAuthorityTable9509 {', 1))
    for name in ['ResearchEvidence9043','ResearchAsset9085','LabelEvidence8386','ForwardLabelRecipe9043',
                 'ForwardLabelCost','RunnerProof9154','ResearchLineReader9291']:
        put(name, read('engine/truth/'+name+'.kt'))
    put('JobCost8813', read('engine/JobCost8813.kt'))
    gate = read('engine/truth/FdgGate8365.kt')
    put('FdgGate8365', 'package com.lifecyclebot.engine.truth\nobject FdgGate8365 {\n'+
        gate[gate.index('    private fun consensusVetoKey8690('):gate.rfind('}')]+ '\n}\n')
    trend = read('perps/CryptoTrend8886.kt')
    formulas = cut(trend, '    fun phi8886(', '    /** Pure: (n, mean, se, profit factor)')
    # Boundary observation only; every expression in both statistical formulas is unchanged.
    formulas = formulas.replace('fun familyZ8886(k: Int): Double {',
        'fun familyZ8886(k: Int): Double {\n        com.lifecyclebot.engine.BatchWitness9510.grade()')
    put('CryptoTrend8886', 'package com.lifecyclebot.perps\nobject CryptoTrend8886 {\n'+formulas+'\n}\n')
    # V5.0.9699 — no lab process answers here, so the harness proves the in-process fallback.
    put('LabBoundary9699', 'package com.lifecyclebot.engine\nobject LabProcess8906 { fun authorityTable9699(nowMs: Long): java.io.File? = null }\n')
    put('AndroidBoundary', '''package android.os
object Debug { fun getRuntimeStat(key: String): String = "0"; fun threadCpuTimeNanos(): Long = System.nanoTime() }
object Process {
    const val THREAD_PRIORITY_BACKGROUND = 10
    fun myTid() = 1
    fun getThreadPriority(tid: Int) = 0
    fun setThreadPriority(tid: Int, priority: Int) {}
}
''')
    put('ApplicationBoundary', '''package com.lifecyclebot
import java.io.File
object AATEApp {
    @Volatile var directory = File(".")
    class Context { val filesDir: File get() {
        com.lifecyclebot.engine.BatchWitness9510.save(); return directory
    } }
    fun appContextOrNull(): Context? = Context()
}
''')
    put('ResearchBoundary', '''package com.lifecyclebot.engine.truth
import java.io.File
object ResearchRows8877 { @Volatile var input: File? = null; fun file8877(): File? = input }
object DatasetReplay8863 { fun await8863() = true }
''')
    put('RuntimeBoundary', '''package com.lifecyclebot.engine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
object RuntimeModeAuthority { fun isPaper() = false; fun isLive() = true }
object MemoryGuard7977 { enum class Pressure { NORMAL }; fun pressure8144() = Pressure.NORMAL }
object LiveFirst9269 { fun pressureNow9269() = "NORMAL" }
object AllocMeter9261 {
    class Own9366
    fun ownBegin9366(name: String): Own9366? = null
    fun ownEnd9366(token: Own9366?): Long = -1
    fun ownSample9366() { BatchWitness9510.samples++ }
}
object BatchWitness9510 {
    private val permit: Semaphore get() {
        val field = JobCost8813::class.java.getDeclaredField("heavyTurn9033")
        field.isAccessible = true; return field.get(JobCost8813) as Semaphore
    }
    var gradeInside = 0; var gradeOutside = 0; var saveInside = 0; var saveOutside = 0; var samples = 0
    var probe = false; var probed = false; var overlap = false; var throwGrade = false
    var contender: Thread? = null
    val entered = AtomicBoolean(false)
    fun free() = permit.availablePermits() == 1
    fun reset() {
        contender?.join(3000); check(contender?.isAlive != true)
        gradeInside=0; gradeOutside=0; saveInside=0; saveOutside=0; samples=0
        probe=false; probed=false; overlap=false; throwGrade=false; contender=null; entered.set(false)
        check(free())
        JobCost8813.seedReadyForTest9043 = { true }
        JobCost8813.pressureForTest9033 = "NORMAL"
        JobCost8813.turnWaitForTest9043 = 3000L
    }
    fun grade() {
        if (free()) gradeOutside++ else gradeInside++
        if (throwGrade) error("injected grading failure")
        if (probe && !probed) {
            probed=true
            val started=CountDownLatch(1); val acquired=CountDownLatch(1)
            contender=Thread {
                started.countDown()
                JobCost8813.measureBackground8817("catchHead9069") { entered.set(true); acquired.countDown() }
            }.apply { start() }
            check(started.await(2, TimeUnit.SECONDS))
            overlap=acquired.await(150, TimeUnit.MILLISECONDS)
        }
    }
    fun save() { if (free()) saveOutside++ else saveInside++ }
}
''')
    put('AuthorityBatchHarness9510', '''package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.*
import com.lifecyclebot.AATEApp
import java.io.File
import org.json.JSONObject

private const val H = 3600000L
private const val NOW = 1800000000000L
private fun assertThat(value: Boolean, detail: String) { check(value) { detail } }
private fun fixture(): String = buildString {
    for (h in longArrayOf(H,4*H,24*H)) for (lane in listOf("CORE","MOONSHOT","EXPRESS","CYCLIC"))
        for (i in 0 until 192) for (episode in 0..1) {
            val at=NOW-h-60000L-i*1000L+episode*10L
            val body=JSONObject().put("mint","mint-$i").put("lane",lane).put("admitted",i%3==0)
                .put("stage",if(i%2==0) "EXPANDING" else "BASE_START")
                .put("setup",if(episode==0) "BASE_BREAK" else "CONTINUATION")
                .put("pred",(i%13-5).toDouble()).put("v3",(i%100).toDouble())
                .put("mcap",2000.0+i*1000).put("liq",1000.0+i*200)
                .put("net",if(i%7==0) JSONObject.NULL else (i%9-3)*25.0)
                .put("reason",if(i%7==0) "NO_PRICE_JUP_8884:DOOR_9000_LIQ" else "DOOR_9000_LIQ")
            if(i%11==0) body.put("quality9043","QUARANTINED")
            append("{\\"t\\":").append(at).append(",\\"horizonMs\\":").append(h).append(',')
            append(body.toString().removePrefix("{")); append('\\n')
        }
    append("not-json\\n")
    append("{\\"t\\":1,\\"horizonMs\\":3600000,\\"lane\\":\\"CORE\\",\\"mint\\":\\"old\\",\\"net\\":500}\\n")
    append("{\\"t\\":1799999999999,\\"horizonMs\\":3600000,\\"lane\\":\\"CORE\\",\\"mint\\":\\"future-outcome\\",\\"net\\":500}\\n")
}
fun main(args: Array<String>) {
    val root=File(args[0]); root.mkdirs()
    val input=File(root,"source.jsonl"); input.writeText(fixture()); ResearchRows8877.input=input
    val oldDir=File(root,"parent").apply { mkdirs() }; val newDir=File(root,"candidate").apply { mkdirs() }
    BatchWitness9510.reset(); BatchWitness9510.probe=true; AATEApp.directory=oldDir
    LegacyAuthorityTable9509.runForTest8887(NOW)
    BatchWitness9510.contender?.join(3000)
    assertThat(BatchWitness9510.gradeOutside>0 && BatchWitness9510.saveOutside>0,"parent must expose unprotected grading/save")
    assertThat(BatchWitness9510.overlap,"negative control must admit competing batch while grading")
    println("PASS parent reproduces unprotected grading and overlap")
    BatchWitness9510.reset(); BatchWitness9510.probe=true; AATEApp.directory=newDir
    AuthorityTable8887.runForTest8887(NOW)
    BatchWitness9510.contender?.join(3000)
    assertThat(BatchWitness9510.gradeInside>0 && BatchWitness9510.gradeOutside==0,"candidate grading must retain batch permit")
    assertThat(BatchWitness9510.saveInside==1 && BatchWitness9510.saveOutside==0,"candidate save must retain batch permit")
    assertThat(!BatchWitness9510.overlap && BatchWitness9510.entered.get(),"competitor runs only after job releases permit")
    assertThat(BatchWitness9510.samples>100,"grading and persistence cooperate in bounded slices")
    println("PASS candidate retains exclusion through grading and save; competitor resumes")
    val parent=JSONObject(File(oldDir,"authority_table_8887.json").readText())
    val candidate=JSONObject(File(newDir,"authority_table_8887.json").readText())
    assertThat(parent.similar(candidate),"complete persisted statistical table must match frozen parent")
    for(h in longArrayOf(H,4*H,24*H)) for(lane in listOf("CORE","MOONSHOT","EXPRESS","CYCLIC")) {
        val before=LegacyAuthorityTable9509.verdict8887(h,lane,"lane","ALL")!!
        val after=AuthorityTable8887.verdict8887(h,lane,"lane","ALL")!!
        assertThat(before.toString()==after.toString(),"published cell differs")
        assertThat(after.n==192,"repeated mint episodes must keep per-cell single identity")
        assertThat(after.unpriced>0 && after.quarantined9043>0,"missing and quarantined outcomes must remain")
        for(v in listOf(0.0,42.0,99.0,Double.NaN))
            assertThat(LegacyAuthorityTable9509.bandOf8887(h,lane,"v3",v)==AuthorityTable8887.bandOf8887(h,lane,"v3",v),"band changed")
    }
    println("PASS all horizon/lane cells, cuts, missing outcomes and saved records preserve parent outputs")
    val retained=AuthorityTable8887.verdict8887(H,"CORE","lane","ALL")
    BatchWitness9510.reset(); BatchWitness9510.throwGrade=true
    AuthorityTable8887.runForTest8887(NOW+1)
    assertThat(BatchWitness9510.free(),"failure must release permit")
    assertThat(retained===AuthorityTable8887.verdict8887(H,"CORE","lane","ALL"),"failed grade must keep previous publication")
    assertThat(JSONObject(File(newDir,"authority_table_8887.json").readText()).similar(candidate),"failed grade must preserve saved table")
    println("PASS failed grading keeps previous authority and releases permit")
    BatchWitness9510.reset(); AuthorityTable8887.runForTest8887(NOW+2)
    assertThat(BatchWitness9510.gradeInside>0 && BatchWitness9510.free(),"subsequent scheduled run remains live")
    println("PASS subsequent complete run succeeds")
}
''')
    deps=args.deps_dir.resolve()
    cp=os.pathsep.join(str(deps/name) for name in ['kotlin-stdlib-1.9.24.jar','annotations-13.0.jar','json-20250517.jar'])
    jar=out/'authority-batch.jar'
    command=['java','-Xmx1536m','-cp',str(deps/'*'),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
             '-jvm-target','17','-no-stdlib','-no-reflect','-classpath',cp,'-d',str(jar),*map(str,generated)]
    compile_result=subprocess.run(command,text=True,capture_output=True)
    (out/'compile.log').write_text(compile_result.stdout+compile_result.stderr)
    if compile_result.returncode:
        print(compile_result.stdout+compile_result.stderr); raise SystemExit(compile_result.returncode)
    result=subprocess.run(['java','-cp',str(jar)+os.pathsep+cp,'com.lifecyclebot.engine.AuthorityBatchHarness9510Kt',str(out/'run')],text=True,capture_output=True)
    (out/'results.log').write_text(result.stdout+result.stderr)
    print(result.stdout+result.stderr)
    (out/'source-witness.json').write_text(json.dumps({'baseline_sha256':BASELINE,'production_sha256':hashes,'exit_code':result.returncode},indent=2))
    raise SystemExit(result.returncode)

if __name__ == '__main__': main()
