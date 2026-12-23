#!/usr/bin/env python3
"""Execute the actual final spent-move selection against accepted 9512 and installed 9526.

Production StrategyMove objects, cost predicates, complete NetEdge spent-cut methods,
and PerCoinTruth binding methods are compiled unchanged except object names/visibility.
Android token fields, margin lookup and proof-store availability/certification are
controlled boundaries. This tests live/no-app branch behavior, not learned proof
calibration, a full gate, executable market returns or phone timing. Private token
identity can be supplied at invocation and is written only to the external manifest.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SOURCE = Path("lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine")
TEST = Path("lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine")
ACCEPTED = "ed4820a9237e9361805907e6cfddd881181e22dc"
INSTALLED = "10824997afff1739cf3dc6078a985e107ecad81a"
INSTALLED_SOURCE = "c9d56465195b40f5af9542ab004b93af34480b73"
# The installed synthetic merge and this retained ancestor have the same complete tree. These four source hashes were
# also compared byte-for-byte locally; CI need not retain GitHub's synthetic merge object.
INSTALLED_SHA256 = {
    "truth/NetEdge8030.kt": "5622c3e4a11ae89389281452aba849815fdf45e2d6272b2214b626d515ed4438",
    "truth/StrategyRunner8153.kt": "0771f0173389507daf57eea91f5dc3ee5439f824b282759a94b0a0054e9bdef5",
    "truth/PerCoinTruth9256.kt": "e8aabe860e52fda58a070488ed7e43d46cf10ed79d59d3fce0212ad37056a698",
    "truth/SpentMove9526.kt": "623a882a7176d56fb5cd376a1c1d0b6483c7e8223e88f9239529bbb4dc06ecaf",
}
DEPS = ["kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar", "junit-4.13.2.jar", "hamcrest-core-1.3.jar"]

TOKEN = '''package com.lifecyclebot.data
class TokenState(val mint:String,val symbol:String="TEST") {
    var lastPrice=1.0;var lastLiquidityUsd=50000.0;var lastMcap=100000.0
    var lastPricePoolAddr="pool";var pairAddress="pool";var lastPriceDex="venue";var source="TEST"
    var addedToWatchlistAt=50L;var lastExitTs=0L
}
'''
TELEMETRY = '''package com.lifecyclebot.engine
object PipelineHealthCollector {
    val labels=mutableListOf<String>()
    var fail=false
    fun labelInc(value:String) { if(fail) error("controlled telemetry failure"); labels.add(value) }
}
'''
BOUNDARY = '''package com.lifecyclebot.engine.truth
object SpentBoundary9527 {
    var app=true;var context=true;var ready=true;var certified=false;var fail=false;var margin=1.5
    var notes=0;var recordNotes=0;var protects=0;var lastSetup:String?=null
    fun reset() { app=true;context=true;ready=true;certified=false;fail=false;margin=1.5
        notes=0;recordNotes=0;protects=0;lastSetup=null
        com.lifecyclebot.engine.PipelineHealthCollector.labels.clear()
        com.lifecyclebot.engine.PipelineHealthCollector.fail=false
    }
}
object LaneGrade9077 { val DESIGNS_9077="EXPRESS MOONSHOT CORE SHITCOIN QUALITY CYCLIC CASHGEN DIP_HUNTER BLUECHIP MANIPULATED PROJECT_SNIPER TREASURY".split(" ").associateWith { 1 } }
'''
PROOF_BOUNDARY = '''
    private val bound=java.util.concurrent.ConcurrentHashMap<String,java.util.concurrent.atomic.AtomicLong>()
    private val stoodAside=java.util.concurrent.ConcurrentHashMap<String,java.util.concurrent.atomic.AtomicLong>()
    private val recordWritten9310=1L
    private fun live9256()=SpentBoundary9527.app
    private fun door9256(reason:String)=reason.takeIf { it==SpentMove9526.DOOR_9526 }
    private fun note9256(mint:String,door:String,nowMs:Long) { SpentBoundary9527.notes++ }
    private fun recordKey9310(door:String,mint:String,lane:String,nowMs:Long,setup:String?,mode:String?):String? {
        if(SpentBoundary9527.fail) error("controlled proof-store failure")
        SpentBoundary9527.lastSetup=setup
        return if(SpentBoundary9527.context) "$lane|$setup" else null
    }
    private fun noteRecord9310(context:String?,mint:String,nowMs:Long) { SpentBoundary9527.recordNotes++ }
    private fun recordReady9310()=SpentBoundary9527.ready
    private val pooledRecordOnly9708=true   // V5.0.9708: production default; only the own-coin mandate door keeps its authority
    private fun pooledRecordDoor9708(door:String)=door!=SpentMove9526.DOOR_9526
    private val CONTEXT_9325="@CTX9325:"   // the 5.0.9708 parent names this marker; the 9709 candidate writes the literal
    private object recordProof9310 {
        fun protects(context:String,nowMs:Long,written:Long):Boolean {
            SpentBoundary9527.protects++; return SpentBoundary9527.certified
        }
    }
'''
NET_BOUNDARY = '''
    private fun margin8391(lane:String,sizeSol:Double,costPct:Double)=SpentBoundary9527.margin
    private fun entryTicket8151()=0.0273
'''

TESTS = '''package com.lifecyclebot.engine.truth
import com.lifecyclebot.data.TokenState
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ActualSpentMove9527Test {
    private val mint=System.getProperty("spent9527.mint","3".repeat(43))
    private val ts=TokenState(mint)
    @Before fun reset() { SpentBoundary9527.reset();SpentMove9526.reset9526() }
    private fun current(cost:Double=6.0,run:Double=99.0,room:Double=0.3,lane:String="EXPRESS",pos:Boolean=true,
                        setup:String?="BREAKOUT_RUNNER"):StrategyMove8153.Move8153 {
        val read=StrategyMove8153.expected8153(30.0,null,false,null,0,Double.NaN,Double.NaN,cost,true,
            inLaunchWindow8418=true,runupFromHourLowPct8529=run,roomToHourHighPct8529=room)
        return NetEdge8030.spentCutGraded9526(ts,lane,setup,cost,read,if(pos)run to room else null,100L)
    }
    private fun installed(cost:Double=6.0,run:Double=99.0,room:Double=0.3,lane:String="EXPRESS",pos:Boolean=true,
                          setup:String?="BREAKOUT_RUNNER"):InstalledStrategyMove9526.Move8153 {
        val read=InstalledStrategyMove9526.expected8153(30.0,null,false,null,0,Double.NaN,Double.NaN,cost,true,
            inLaunchWindow8418=true,runupFromHourLowPct8529=run,roomToHourHighPct8529=room)
        return InstalledNetEdge9526.spentCutGraded9526(ts,lane,setup,cost,read,if(pos)run to room else null,100L)
    }
    private fun same(a:InstalledStrategyMove9526.Move8153,b:StrategyMove8153.Move8153) {
        assertEquals(a.expectedGrossPct,b.expectedGrossPct,0.0);assertEquals(a.uncutGrossPct,b.uncutGrossPct,0.0)
        assertEquals(a.basis,b.basis);assertEquals(a.deferForHistory,b.deferForHistory)
    }
    private fun state(value:String) {
        SpentBoundary9527.reset()
        when(value) {
            "NO_APP"->SpentBoundary9527.app=false
            "CERTIFIED"->SpentBoundary9527.certified=true
            "MISSING_CONTEXT"->SpentBoundary9527.context=false
            "STORE_NOT_READY"->SpentBoundary9527.ready=false
            "STORE_FAILURE"->SpentBoundary9527.fail=true
        }
    }
    @Test fun controlled_same_token_table_executes_all_three_sources() {
        for (proof in listOf("LIVE_UNGRADED","CERTIFIED","MISSING_CONTEXT","NO_APP","STORE_NOT_READY")) {
            state(proof);SpentMove9526.reset9526()
            val accepted=AcceptedStrategyMove9512.expected8153(30.0,null,false,null,0,Double.NaN,Double.NaN,6.0,true,
                inLaunchWindow8418=true,runupFromHourLowPct8529=99.0,roomToHourHighPct8529=0.3)
            val before=installed()
            val after=current()
            assertEquals(0.3,accepted.expectedGrossPct,0.0)
            assertEquals(if(proof=="CERTIFIED"||proof=="NO_APP")0.3 else 30.0,before.expectedGrossPct,0.0)
            assertEquals(accepted.expectedGrossPct,after.expectedGrossPct,0.0)
            assertEquals(before.expectedGrossPct,SpentMove9526.receipts9527().last().first.shadowGross9529,0.0)
            assertTrue(SpentMove9526.receipts9527().last().first.bound)
            println("SPENT9527_TABLE\\t$proof\\t${accepted.expectedGrossPct}\\t${before.expectedGrossPct}\\t${after.expectedGrossPct}"+
                "\\t${AcceptedNetEdge9512.entryClears8030(accepted.expectedGrossPct,6.0,1.5)}"+
                "\\t${InstalledNetEdge9526.entryClears8030(before.expectedGrossPct,6.0,1.5)}"+
                "\\t${NetEdge8030.entryClears8030(after.expectedGrossPct,6.0,1.5)}")
        }
        for ((label,cost,margin) in listOf(Triple("NEGATIVE_COST",-1.0,1.5),Triple("UNAFFORDABLE",104.1,1.5),
            Triple("INVALID_COST",Double.NaN,1.5),Triple("INVALID_MARGIN",6.0,0.5))) {
            state("LIVE_UNGRADED");SpentBoundary9527.margin=margin
            val accepted=AcceptedStrategyMove9512.expected8153(30.0,null,false,null,0,Double.NaN,Double.NaN,cost,true,
                inLaunchWindow8418=true,runupFromHourLowPct8529=99.0,roomToHourHighPct8529=0.3)
            val before=installed(cost=cost);val after=current(cost=cost)
            same(before,after);assertEquals(0.3,after.expectedGrossPct,0.0)
            assertFalse(NetEdge8030.entryClears8030(after.expectedGrossPct,cost,margin))
            println("SPENT9527_COST\\t$label\\t$cost\\t$margin\\t${accepted.expectedGrossPct}"+
                "\\t${before.expectedGrossPct}\\t${after.expectedGrossPct}\\tfalse")
        }
    }
    @Test fun current_final_transform_restores_reference_but_preserves_proof_calls_across_cost_boundaries() {
        for (proof in listOf("LIVE_UNGRADED","CERTIFIED","MISSING_CONTEXT","NO_APP","STORE_NOT_READY","STORE_FAILURE")) {
            for (cost in listOf(-1.0,0.0,6.0,20.0,20.00001,104.1,Double.NaN,Double.POSITIVE_INFINITY)) {
                for(margin in listOf(0.5,1.0,1.5,Double.NaN,Double.POSITIVE_INFINITY)) {
                    state(proof);SpentBoundary9527.margin=margin
                    val before=installed(cost=cost)
                    val beforeCounts=listOf(SpentBoundary9527.notes,SpentBoundary9527.recordNotes,SpentBoundary9527.protects)
                    state(proof);SpentBoundary9527.margin=margin
                    val after=current(cost=cost)
                    if (before.basis=="MANDATE_RUN_ADVISORY_9526") {
                        assertEquals(30.0,before.expectedGrossPct,0.0)
                        assertEquals(0.3,after.expectedGrossPct,0.0)
                        assertFalse(NetEdge8030.entryClears8030(after.expectedGrossPct,cost,margin))
                    } else same(before,after)
                    assertEquals(beforeCounts,listOf(SpentBoundary9527.notes,SpentBoundary9527.recordNotes,SpentBoundary9527.protects))
                }
            }
        }
    }
    @Test fun the_actual_proof_wrapper_exposes_live_missing_binding_and_no_app_without_extra_side_effects() {
        val expected=mapOf("LIVE_UNGRADED" to SpentMove9526.Proof9527.LIVE_UNGRADED,
            "CERTIFIED" to SpentMove9526.Proof9527.CERTIFIED,"MISSING_CONTEXT" to SpentMove9526.Proof9527.MISSING_CONTEXT,
            "NO_APP" to SpentMove9526.Proof9527.NO_APP,"STORE_NOT_READY" to SpentMove9526.Proof9527.LIVE_UNGRADED)
        for ((input,result) in expected) {
            state(input)
            val before=InstalledPerCoinTruth9526.binds9256(SpentMove9526.DOOR_9526,mint,"EXPRESS",100L,"BREAKOUT_RUNNER")
            val counts=listOf(SpentBoundary9527.notes,SpentBoundary9527.recordNotes,SpentBoundary9527.protects)
            state(input)
            val actual=PerCoinTruth9256.bindingState9527(SpentMove9526.DOOR_9526,mint,"EXPRESS",100L,"BREAKOUT_RUNNER")
            assertEquals(result,actual);assertEquals(before,actual.binds)
            assertEquals(counts,listOf(SpentBoundary9527.notes,SpentBoundary9527.recordNotes,SpentBoundary9527.protects))
        }
        state("LIVE_UNGRADED")
        assertEquals(SpentMove9526.Proof9527.NOT_RECORD_DOOR,
            PerCoinTruth9256.bindingState9527("SAFETY_REFUSED_8136",mint,"EXPRESS",100L))
        assertEquals(0,SpentBoundary9527.notes)
    }
    @Test fun absent_position_ungraded_lane_and_first_launch_base_keep_the_same_move() {
        same(installed(pos=false),current(pos=false));assertEquals(0.3,current(pos=false).expectedGrossPct,0.0)
        same(installed(lane="UNLISTED"),current(lane="UNLISTED"))
        assertEquals(0.3,current(lane="UNLISTED").expectedGrossPct,0.0)
        same(installed(run=5.0,room=1.0),current(run=5.0,room=1.0))
        assertEquals("MANDATE",current(run=5.0,room=1.0).basis)
        assertEquals(30.0,current(run=5.0,room=1.0).expectedGrossPct,0.0)
    }
    @Test fun own_chart_strategy_falling_and_unknown_history_reads_cannot_be_restored_as_a_mandate() {
        for(basis in listOf("RANGE","H1","RANGE_SPARSE","STRATEGY","FALLING_HOUR_UNPROVEN","HISTORY_UNOBSERVED")) {
            val read=StrategyMove8153.Move8153(0.3,basis,true,30.0)
            val result=NetEdge8030.spentCutGraded9526(ts,"EXPRESS","BREAKOUT_RUNNER",6.0,read,99.0 to 0.3,100L)
            assertSame(basis,read,result)
        }
        assertEquals(0,SpentBoundary9527.notes)
    }
    @Test fun invalid_negative_and_unaffordable_values_preserve_the_original_instance() {
        val rows=listOf(StrategyMove8153.Move8153(Double.NaN,"MANDATE",false,30.0),
            StrategyMove8153.Move8153(0.0,"MANDATE",false,Double.NaN),
            StrategyMove8153.Move8153(-5.0,"MANDATE",false,-1.0),
            StrategyMove8153.Move8153(30.0,"MANDATE",false,30.0))
        for(read in rows) assertSame(read,NetEdge8030.spentCutGraded9526(ts,"EXPRESS","TEST",6.0,read,99.0 to 0.3,100L))
        val cut=StrategyMove8153.Move8153(0.3,"MANDATE",false,30.0)
        for(cost in listOf(-1.0,20.00001,104.1,Double.NaN,Double.POSITIVE_INFINITY))
            assertSame(cut,NetEdge8030.spentCutGraded9526(ts,"EXPRESS","TEST",cost,cut,99.0 to 0.3,100L))
        assertEquals(0,SpentBoundary9527.notes)
    }
    @Test fun a_binding_negative_proof_and_a_proof_store_failure_preserve_the_cut() {
        state("CERTIFIED");assertEquals(0.3,current().expectedGrossPct,0.0)
        assertEquals(SpentMove9526.Proof9527.CERTIFIED,SpentMove9526.receipts9527().single().first.proof9527)
        SpentMove9526.reset9526();state("STORE_FAILURE")
        same(installed(),current());assertEquals(0.3,current().expectedGrossPct,0.0)
        assertTrue(SpentMove9526.receipts9527().isEmpty())
    }
    @Test fun actual_live_selection_retains_its_first_joined_input_after_later_same_token_reads() {
        SpentMove9526.withEpisode9527(mint,"EXPRESS","LIVE",7L,90L,2L) { current() }
        ts.lastPrice=2.0
        SpentMove9526.withEpisode9527(mint,"EXPRESS","LIVE",7L,900L,2L) { current() }
        val retained=SpentMove9526.receipts9527().single()
        assertTrue(retained.first.bound)
        assertEquals(30.0,retained.first.shadowGross9529,0.0)
        assertEquals(0.3,retained.first.leftPct,0.0)
        assertEquals(90L,retained.first.episode9527!!.candidateAtMs)
        assertEquals(1.0,retained.first.facts.priceUsd,0.0);assertEquals(2.0,retained.latest.facts.priceUsd,0.0)
        assertEquals("BREAKOUT_RUNNER",retained.first.setup9527)
        assertEquals("BREAKOUT_RUNNER",SpentBoundary9527.lastSetup)
        assertEquals(SpentMove9526.Proof9527.LIVE_UNGRADED,retained.first.proof9527)
    }
    @Test fun frozen_installed_receipt_overwrites_original_clock_while_candidate_retains_it() {
        InstalledSpentMove9526.reset9526()
        InstalledSpentMove9526.note9526(mint,"TEST","EXPRESS",99.0,0.3,30.0,0.3,6.0,false,100L)
        InstalledSpentMove9526.note9526(mint,"TEST","EXPRESS",120.0,0.1,30.0,0.1,6.0,false,900L)
        assertEquals(900L,InstalledSpentMove9526.rows9526().single().atMs)
        SpentMove9526.note9526(mint,"TEST","EXPRESS",99.0,0.3,30.0,0.3,6.0,false,100L)
        SpentMove9526.note9526(mint,"TEST","EXPRESS",120.0,0.1,30.0,0.1,6.0,false,900L)
        assertEquals(100L,SpentMove9526.receipts9527().single().first.atMs)
        assertEquals(99.0,SpentMove9526.receipts9527().single().first.runFromLowPct,0.0)
    }
}
'''


def digest(value):
    return hashlib.sha256(value.encode()).hexdigest()


def section(source, start, end):
    begin = source.index(start)
    return source[begin:source.index(end, begin)]


def git_source(ref, name):
    return subprocess.check_output(["git", "show", f"{ref}:{SOURCE / name}"], cwd=ROOT, text=True)


def net_adapter(source, name, spent=True):
    cost = section(source, "    fun entryClears8030(", "    fun margin8391(")
    expected = section(source, "    fun expectedMove8035(", "    /** Pure: the range")
    mult = re.search(r"    const val EDGE_MULT = [^\n]+", source).group(0)
    body = (section(source, "    private fun spentCutGraded9526(", "    private val moves8153")
            .replace("private fun spentCutGraded9526", "internal fun spentCutGraded9526")) if spent else ""
    return ("package com.lifecyclebot.engine.truth\nimport com.lifecyclebot.data.TokenState\n"
            "import com.lifecyclebot.engine.PipelineHealthCollector\n"
            f"object {name} {{\n" + mult + "\n" + cost + expected + NET_BOUNDARY + body + "}\n")


def strategy(source, name):
    body = section(source, "object StrategyMove8153 {", "/** V5.0.8153 — watch-first")
    return "package com.lifecyclebot.engine.truth\n" + body.replace("StrategyMove8153", name)


def proof_adapter(source, name):
    methods = section(source, "    fun binds9256(", "    /** Read-only composition check.")
    return ("package com.lifecyclebot.engine.truth\nimport java.util.concurrent.atomic.AtomicLong\n"
            f"object {name} {{\n" + PROOF_BOUNDARY + methods + "}\n")


def run(deps, out, mint):
    out.mkdir(parents=True, exist_ok=True)
    read = lambda path: (ROOT / SOURCE / path).read_text()
    net, move, proof = [read(p) for p in ("truth/NetEdge8030.kt", "truth/StrategyRunner8153.kt", "truth/PerCoinTruth9256.kt")]
    installed_sources = {path: git_source(INSTALLED_SOURCE, path) for path in INSTALLED_SHA256}
    for path, value in installed_sources.items():
        if digest(value) != INSTALLED_SHA256[path]:
            raise ValueError(f"Installed baseline source changed: {path}")
    old_net, old_move, old_proof, old_spent = installed_sources.values()
    accepted_net, accepted_move = [git_source(ACCEPTED, p) for p in ("truth/NetEdge8030.kt", "truth/StrategyRunner8153.kt")]
    accepted_entry = section(accepted_net, "    fun executableMove8153(", "    private val moves8153")
    if "val m = StrategyMove8153.expected8153(" not in accepted_entry or "return m" not in accepted_entry:
        raise ValueError("Accepted reference no longer returns its actual StrategyMove read directly")
    if "val m = spentCutGraded9526(ts, lane, setup, costPct, read, pos8529, nowMs)" not in net:
        raise ValueError("Production executableMove no longer uses the tested final branch")
    support = re.search(r"internal const val SUPPORT_MIN_N_8153 = [^\n]+", read("truth/StrategyRank8153.kt")).group(0)
    generated = {
        "Token.kt": TOKEN, "Telemetry.kt": TELEMETRY, "Boundary.kt": BOUNDARY,
        "StrategyMove8153.kt": strategy(move, "StrategyMove8153"),
        "AcceptedStrategyMove9512.kt": strategy(accepted_move, "AcceptedStrategyMove9512").replace("NetEdge8030", "AcceptedNetEdge9512"),
        "InstalledStrategyMove9526.kt": strategy(old_move, "InstalledStrategyMove9526").replace("NetEdge8030", "InstalledNetEdge9526"),
        "StrategyRank8153.kt": "package com.lifecyclebot.engine.truth\nobject StrategyRank8153 { " + support + " }\n",
        "NetEdge8030.kt": net_adapter(net, "NetEdge8030"),
        "AcceptedNetEdge9512.kt": net_adapter(accepted_net, "AcceptedNetEdge9512", spent=False),
        "InstalledNetEdge9526.kt": net_adapter(old_net, "InstalledNetEdge9526")
            .replace("StrategyMove8153", "InstalledStrategyMove9526").replace("PerCoinTruth9256", "InstalledPerCoinTruth9526")
            .replace("SpentMove9526", "InstalledSpentMove9526"),
        "PerCoinTruth9256.kt": proof_adapter(proof, "PerCoinTruth9256"),
        "InstalledPerCoinTruth9526.kt": proof_adapter(old_proof, "InstalledPerCoinTruth9526"),
        "InstalledSpentMove9526.kt": old_spent.replace("SpentMove9526", "InstalledSpentMove9526"),
        "ActualSpentMove9527Test.kt": TESTS,
    }
    # Replay the actual declared parent as well as the pinned good and broken controls.
    parent = json.loads((ROOT / "docs/build-evidence.json").read_text())["baseline"]
    def parent_source(name):
        return git_source(parent, "truth/" + name + ".kt")
    names = {"StrategyMove8153":"ParentMove", "NetEdge8030":"ParentNet", "PerCoinTruth9256":"ParentProof",
             "SpentMove9526":"ParentBook", "SpentMoveDecision9527":"ParentDecision"}
    def parent_copy(s):
        for old, new in names.items():
            s = s.replace(old,new)
        return s
    # Use the actual proof class for the same equality contract EntryContinuity8418 checks.
    proof_type = section(read("truth/RunnerAdmission8180.kt"), "    data class Proof8198(", "    private data class Terminal(")
    generated.update({
        "SheetFence8323.kt": read("truth/SheetFence8323.kt"),
        "Proof8198.kt": ("package com.lifecyclebot.engine.truth\n"
                         "object TokenFacts { class Fact }\nobject RunnerHunter9230 { class EntryPick }\n"
                         "object AdmissionEdge8180 {\n" + proof_type + "}\n"),
        "ParentNet.kt": parent_copy(net_adapter(parent_source("NetEdge8030"),"NetEdge8030")),
        "ParentMove.kt": parent_copy(strategy(parent_source("StrategyRunner8153"), "StrategyMove8153")),
        "ParentProof.kt": parent_copy(proof_adapter(parent_source("PerCoinTruth9256"), "PerCoinTruth9256")),
        "ParentBook.kt": parent_copy(parent_source("SpentMove9526")),
        "ParentDecision.kt": parent_copy(parent_source("SpentMoveDecision9527")),
        "EntryReplay9529.kt": (ROOT / "lifecycle_apk/ci/EntryReplay9529.kt.inc").read_text(),
    })
    for name, content in generated.items():
        (out / name).write_text(content)
    sources = [out / name for name in generated] + [ROOT / SOURCE / p for p in (
        "truth/SpentMove9526.kt", "truth/SpentMoveDecision9527.kt", "truth/PerCoinBind9520.kt", "cortex/EntryClock8535.kt")]
    sources += [ROOT / TEST / p for p in ("Aate9526SpentMoveTest.kt", "Aate9527SpentMoveReceiptTest.kt")]
    cp = os.pathsep.join(str(deps / name) for name in DEPS)
    for name in DEPS:
        if not (deps / name).is_file():
            raise ValueError(f"Missing pinned dependency: {deps / name}")
    compile_result = subprocess.run(["java", "-Xmx768m", "-cp", str(deps / "*"),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-jvm-target", "17", "-no-stdlib", "-no-reflect",
        "-classpath", cp, "-d", str(out / "tests.jar"), *map(str, sources)], text=True, capture_output=True)
    if compile_result.returncode:
        print(compile_result.stdout + compile_result.stderr)
        raise SystemExit(compile_result.returncode)
    result = subprocess.run(["java", f"-Dspent9527.mint={mint}", "-cp", str(out / "tests.jar") + os.pathsep + cp,
        "org.junit.runner.JUnitCore", "com.lifecyclebot.engine.truth.ActualSpentMove9527Test",
        "com.lifecyclebot.engine.Aate9526SpentMoveTest", "com.lifecyclebot.engine.Aate9527SpentMoveReceiptTest"],
        text=True, capture_output=True)
    print(result.stdout + result.stderr, end="")
    table = []
    cost_controls = []
    for line in result.stdout.splitlines():
        if "SPENT9527_TABLE\t" in line:
            fields = line.split("SPENT9527_TABLE\t", 1)[1].split("\t")
            table.append(dict(zip(("proof", "accepted9512_gross", "installed9526_gross", "candidate_gross",
                "accepted9512_cost_clears", "installed9526_cost_clears", "candidate_cost_clears"), fields)))
        if "SPENT9527_COST\t" in line:
            fields = line.split("SPENT9527_COST\t", 1)[1].split("\t")
            cost_controls.append(dict(zip(("scenario", "cost_pct", "margin", "accepted9512_gross", "installed9526_gross",
                "candidate_gross", "candidate_cost_clears"), fields)))
    manifest = {"accepted_reference": ACCEPTED, "installed_reference": INSTALLED,
        "installed_source_reference": INSTALLED_SOURCE, "installed_source_sha256": INSTALLED_SHA256, "scope": __doc__,
        "mint": mint, "input": {"run_pct": 99.0, "room_pct": 0.3, "cost_pct": 6.0, "mandate_pct": 30.0, "margin": 1.5},
        "table": table, "cost_controls": cost_controls, "test_exit": result.returncode,
        "source_sha256": {p: digest(read(p)) for p in ("truth/NetEdge8030.kt", "truth/PerCoinTruth9256.kt",
            "truth/SpentMove9526.kt", "truth/SpentMoveDecision9527.kt", "truth/StrategyRunner8153.kt")},
        "extracted_sha256": {name: digest(body) for name, body in generated.items()},
        "outcomes": "Controlled software behavior only. Financial, phone latency and full execution outcomes remain unproven."}
    (out / "spent-move-9527-comparison.json").write_text(json.dumps(manifest, indent=2) + "\n")
    if result.returncode:
        raise SystemExit(result.returncode)
    if len(table) != 5 or len(cost_controls) != 4:
        raise ValueError("Missing executed comparison rows")
    from entry_guard_9529 import exercise
    exercise(out, cp, parent)
    print(f"Spent-move comparison: {out / 'spent-move-9527-comparison.json'}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", type=Path, default=Path(os.environ.get("CORTEX_JVM_DEPENDENCIES", "/tmp/aate-cortex-jvm-dependencies-1.9.24")))
    parser.add_argument("--output-dir", type=Path)
    parser.add_argument("--mint", default="3" * 43)
    args = parser.parse_args()
    run(args.deps_dir.resolve(), (args.output_dir or Path(tempfile.mkdtemp(prefix="spent-move-9527-"))).resolve(), args.mint)
