#!/usr/bin/env python3
"""Actual L7 telemetry caller + complete LiveLayerGateRelaxer, with a controlled history boundary.

The frozen parent control executes its exact former inline branch. The candidate
executes its complete extracted BotService helper; visibility alone is adapted.
No policy, gate, clock, scan implementation or cache algorithm is replaced.
History storage/Android boundaries are observable adapters. This demonstrates that
telemetry no longer scans history on an entry worker, not phone-wide latency.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
PRODUCTION = Path('lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine')
DEPS = ['kotlin-stdlib-1.9.24.jar', 'annotations-13.0.jar', 'junit-4.13.2.jar', 'hamcrest-core-1.3.jar']

ADAPTERS = '''package com.lifecyclebot.engine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
object StrategyTelemetry {
    data class Metric(val strategy:String="CORE",val trades:Int,val wins:Int,
        val isStatisticallyMeaningful:Boolean=true,val totalSolPnl:Double=1.0,val meanPnlPct:Double=1.0) {
        val winRatePct:Double get()=100.0*wins/trades
    }
    @Volatile var rows:List<Metric> = emptyList()
    val calls=AtomicInteger()
    @Volatile var entered:CountDownLatch?=null
    @Volatile var release:CountDownLatch?=null
    fun computeCleanLiveTerminalLeaderboard(limit:Int):List<Metric> {
        calls.incrementAndGet(); entered?.countDown(); release?.await(); return rows
    }
}
object PipelineHealthCollector {
    val labels=java.util.concurrent.CopyOnWriteArrayList<String>()
    fun labelInc(label:String) { labels.add(label) }
}
enum class TradeEnvironment { LIVE,PAPER }
enum class Mode { CORE }
data class CanonicalTradeOutcome(val environment:TradeEnvironment,val realizedPnlPct:Double?,val mode:Mode)
object CanonicalOutcomeBus { fun recentSnapshot():List<CanonicalTradeOutcome> = emptyList() }
object RegimeDetector { enum class Regime { DUMP, NORMAL }; fun currentRegime()=Regime.NORMAL }
object TokenWinMemory { enum class Verdict { NEUTRAL,TOXIC,CATASTROPHIC,GOLD,WINNER } }
object PatternGoldenGoose {
    data class Edge(val verdict:TokenWinMemory.Verdict)
    fun edge(name:String,symbol:String)=Edge(TokenWinMemory.Verdict.NEUTRAL)
}
'''
ANDROID = '''package android.os
class Looper {
    companion object { private val main=Looper(); fun myLooper():Looper?=null; fun getMainLooper()=main }
}
'''
IDENTITY = '''package com.lifecyclebot.engine.truth
object CanonicalLaneIdentity6506 { fun canonical(raw:String?)=raw.orEmpty().uppercase() }
'''
TESTS = '''package com.lifecyclebot.engine
import org.junit.Test
import org.junit.Assert.*
import org.junit.Before
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ActualLaneObservation9510Test {
    private fun set(name:String,value:Any?) {
        LiveLayerGateRelaxer::class.java.getDeclaredField(name).apply { isAccessible=true }.set(LiveLayerGateRelaxer,value)
    }
    @Before fun reset() {
        StrategyTelemetry.entered=null; StrategyTelemetry.release=null
        StrategyTelemetry.rows=emptyList(); StrategyTelemetry.calls.set(0); PipelineHealthCollector.labels.clear()
        set("liveWrCacheStampMs",0L); set("cachedLiveWrPct",100.0); set("cachedLiveTerminalCount",0)
        try { set("publishedLiveObservation9510",null) } catch (_:NoSuchFieldException) {}
    }
    private fun warm(n:Int,wins:Int) {
        StrategyTelemetry.rows=if(n==0) emptyList() else listOf(StrategyTelemetry.Metric(trades=n,wins=wins))
        set("liveWrCacheStampMs",0L)
        LiveLayerGateRelaxer.currentLiveWrPct()
        StrategyTelemetry.calls.set(0)
    }
    @Test fun noSnapshotDoesNotInventAnObservationOrScan() {
        BotObservationOwner9510.run("SHITCOIN")
        assertTrue(PipelineHealthCollector.labels.isEmpty())
        assertEquals("A telemetry-only lane read must not scan historical trades",0,StrategyTelemetry.calls.get())
    }
    @Test fun completedMatureRecordRetainsTheExactLabel() {
        warm(100,20)
        BotObservationOwner9510.run("EXPRESS")
        assertEquals(listOf("L7_LANE_NEGATIVE_EDGE_OBSERVED_6876_EXPRESS"),PipelineHealthCollector.labels)
        assertEquals(0,StrategyTelemetry.calls.get())
    }
    @Test fun completedSmallRecordRetainsTheExactLabel() {
        warm(20,4)
        BotObservationOwner9510.run("DIP_HUNTER")
        assertEquals(listOf("L7_LANE_SOFT_START_ALLOWED_4300_DIP_HUNTER"),PipelineHealthCollector.labels)
        assertEquals(0,StrategyTelemetry.calls.get())
    }
    @Test fun rateAndSampleBoundariesKeepTheirOriginalMeaning() {
        for ((n,wins,expected) in listOf(Triple(40,18,null),Triple(39,17,"L7_LANE_SOFT_START_ALLOWED_4300_SHITCOIN"),
            Triple(40,17,"L7_LANE_NEGATIVE_EDGE_OBSERVED_6876_SHITCOIN"),Triple(0,0,null))) {
            PipelineHealthCollector.labels.clear();warm(n,wins)
            BotObservationOwner9510.run("SHITCOIN")
            assertEquals(if(expected==null)emptyList<String>() else listOf(expected),PipelineHealthCollector.labels)
            assertEquals(0,StrategyTelemetry.calls.get())
        }
    }
    @Test fun expiredTelemetryDoesNotOccupyAnEntryWorkerWithAHistoryScan() {
        warm(100,20);set("liveWrCacheStampMs",0L)
        val entered=CountDownLatch(1);val release=CountDownLatch(1);val done=CountDownLatch(1)
        StrategyTelemetry.entered=entered;StrategyTelemetry.release=release
        val worker=Thread({ try { BotObservationOwner9510.run("EXPRESS") } finally {done.countDown()} },"controlled-entry-worker")
        worker.start()
        val completed=done.await(1,TimeUnit.SECONDS)
        release.countDown();worker.join(2000)
        assertTrue("Entry bookkeeping queued on a historical scan while its result cannot change any gate",completed)
        assertEquals(0,StrategyTelemetry.calls.get())
        assertEquals(listOf("L7_LANE_NEGATIVE_EDGE_OBSERVED_6876_EXPRESS"),PipelineHealthCollector.labels)
    }
    @Test fun actualPolicyReadStillRefreshesAndUsesNewHistory() {
        warm(100,20);set("liveWrCacheStampMs",0L)
        StrategyTelemetry.rows=listOf(StrategyTelemetry.Metric(trades=120,wins=72))
        assertEquals(60.0,LiveLayerGateRelaxer.currentLiveWrPct(),0.0)
        assertEquals(120,LiveLayerGateRelaxer.currentLiveTerminalCount())
        assertEquals(1,StrategyTelemetry.calls.get())
        BotObservationOwner9510.run("EXPRESS")
        assertTrue(PipelineHealthCollector.labels.isEmpty())
    }
}
'''

def digest(value):
    return hashlib.sha256(value.encode()).hexdigest()

def method(body):
    start=body.index('    private fun recordLaneEdgeObservation9510(')
    end=body.index('\n    private val RESCUE_EXCLUDED_8031',start)
    return body[start:end]

def parent_caller(body):
    start=body.index('                val wr = com.lifecyclebot.engine.LiveLayerGateRelaxer.currentLiveWrPct()')
    end=body.index('            } catch (_: Throwable) {}',start)
    branch=body[start:end]
    return '    private fun recordLaneEdgeObservation9510(l:String) {\n        try {\n'+branch+'        } catch (_: Throwable) {}\n    }\n'

def run(repo,deps,out,reference):
    source=repo/PRODUCTION
    bot=(source/'BotService.kt').read_text()
    owner=(source/'LiveLayerGateRelaxer.kt').read_text()
    caller=method(bot)
    # The same production branch is wired only for observation, never as a lane return value.
    branch=bot.split('private fun laneEvaluationAllowed7951(',1)[1].split('val metricFit',1)[0]
    if branch.count('recordLaneEdgeObservation9510(l)')!=1:
        raise ValueError('Expected exact observation call before metric fit')
    cp=os.pathsep.join(str(deps/name) for name in DEPS)
    manifest={'reference':reference,'source_sha256':{'BotService.kt':digest(bot),'LiveLayerGateRelaxer.kt':digest(owner)},
              'caller_sha256':digest(caller),'scope':__doc__}
    arms={'candidate':(owner,caller)}
    if reference:
        def previous(name):
            return subprocess.check_output(['git','show',f'{reference}:{PRODUCTION/name}'],cwd=repo,text=True)
        arms['reference']=(previous('LiveLayerGateRelaxer.kt'),parent_caller(previous('BotService.kt')))
    for name,(body,call) in arms.items():
        directory=out/name;directory.mkdir(parents=True,exist_ok=True)
        generated={
            'LiveLayerGateRelaxer.kt':body,'Boundary9510.kt':ADAPTERS,'AndroidBoundary.kt':ANDROID,
            'CanonicalBoundary.kt':IDENTITY,'ActualLaneObservation9510Test.kt':TESTS,
            'BotObservationOwner9510.kt':'package com.lifecyclebot.engine\nobject BotObservationOwner9510 {\n'+call+
                '\n fun run(l:String)=recordLaneEdgeObservation9510(l)\n}\n',
        }
        for filename,value in generated.items():(directory/filename).write_text(value)
        jar=directory/'tests.jar'
        subprocess.run(['java','-Xmx768m','-cp',str(deps/'*'),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
            '-jvm-target','17','-no-stdlib','-no-reflect','-nowarn','-classpath',cp,'-d',str(jar),
            *(str(directory/p) for p in generated)],check=True)
        result=subprocess.run(['java','-cp',str(jar)+os.pathsep+cp,'org.junit.runner.JUnitCore',
            'com.lifecyclebot.engine.ActualLaneObservation9510Test'],text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
        (directory/'result.log').write_text(result.stdout);print(name+':\n'+result.stdout,flush=True)
        manifest[name]={'exit_code':result.returncode,'owner_sha256':digest(body),'caller_sha256':digest(call)}
        if name=='candidate' and result.returncode:raise RuntimeError('Candidate production observation tests failed')
        if name=='reference' and (result.returncode==0 or 'Tests run: 6,  Failures: 2' not in result.stdout):
            raise RuntimeError('Frozen parent did not fail only the two history-scan witnesses')
    (out/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n')

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--deps-dir',type=Path,default=Path(os.environ.get('CORTEX_JVM_DEPENDENCIES','/tmp/aate-cortex-jvm-dependencies-1.9.24')))
    parser.add_argument('--output-dir',type=Path)
    parser.add_argument('--reference')
    args=parser.parse_args();repo=HERE.parent.parent
    for name in DEPS+['kotlin-compiler-embeddable-1.9.24.jar']:
        if not (args.deps_dir/name).is_file():raise SystemExit('Missing '+name)
    if args.output_dir:
        args.output_dir.mkdir(parents=True,exist_ok=True);run(repo,args.deps_dir.resolve(),args.output_dir.resolve(),args.reference)
    else:
        with tempfile.TemporaryDirectory(prefix='aate-lane-observation-9510-') as temp:
            run(repo,args.deps_dir.resolve(),Path(temp),args.reference)
