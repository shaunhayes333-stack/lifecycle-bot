#!/usr/bin/env python3
"""Compile actual growth owners, frozen-parent faults and receipt failure controls.

Complete current growth owners/tests and a renamed complete frozen GrowthObjective
are compiled. Actual target transaction methods are extracted; store and canonical
CORE naming are controlled. This tests diagnostic software, not live selection,
SQLite durability, recipe maturity, paid fills, phone timing or actual equity.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SOURCE = Path("lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth")
TEST = Path("lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine")
FROZEN_PARENT = "fc2c24beb05d462398701e83eb2fa829eec73dba"
DEPS = ("kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar", "junit-4.13.2.jar",
        "hamcrest-core-1.3.jar", "json-20250517.jar")

GATE_TYPE = '''package com.lifecyclebot.engine.truth
object GateOutcome8418 {
    const val ADMIT_GATE_8418 = "FDG_ADMIT"
    class Stat8418 { var n=0.0; var sum=0.0; var sumSq=0.0 }
}
'''
BOUNDARIES = '''package com.lifecyclebot.engine
object LearningPersistence { enum class Commit8090 { COMMITTED, ALREADY_COMMITTED, RETRY } }
'''
LANE_BOUNDARY = '''package com.lifecyclebot.engine.truth
// Fixtures use canonical CORE. No lane normalization policy is replayed.
object CanonicalLaneIdentity6506 { fun desk8392(lane: String) = lane }
'''

def digest(text):
    return hashlib.sha256(text.encode()).hexdigest()

def section(source, start, end):
    begin = source.index(start)
    return source[begin:source.index(end, begin)]

def declaration(source, prefix):
    rows = [line for line in source.splitlines() if line.startswith(prefix)]
    if len(rows) != 1:
        raise ValueError(f"Expected one declaration: {prefix!r}")
    return rows[0] + "\n"

def transaction_adapter(source):
    parts = [
        section(source, "    class Stat8418 {", "    private val book ="),
        section(source, "    internal data class TargetId9465(", "    internal data class TargetCheckpoint9465("),
        section(source, "    private fun storageIdentity9465(", "    /** Tiny in-memory enrollment"),
        section(source, "    internal interface TargetStore9465 {", "    private object DurableTargetStore9465"),
        section(source, "    private data class UncertainTarget9465(", "    /** Same matured population"),
        section(source, "    private fun copyStat9465(", "    private const val COIN_WINDOW_MS_8717"),
        section(source, "    private fun load9465(", "    fun save()"),
    ]
    fields = [
        "    private const val PERSIST_KEY_8418 =", "    private const val MAX_KEYS_8418 =",
        "    private val book =", "    @Volatile private var loaded =", "    private val bookLock9465 =",
        "    private const val TARGET_PREFIX_9462 =", "    private val targetBooked9462 =",
        "    internal const val TARGET_RECIPE_9465 =", "    internal const val TARGET_RETENTION_MS_9465 =",
        "    private const val TARGET_RECEIPT_PREFIX_9465 =", "    private const val TARGET_COIN_PREFIX_9465 =",
        "    private const val COIN_WINDOW_MS_8717 =", "    private fun key(gate:",
    ]
    body = "".join(declaration(source, field) for field in fields) + "\n".join(parts)
    for name in ("commitTarget9465", "resolveUncertain9465"):
        body = body.replace(f"private fun {name}", f"internal fun {name}")
    return '''package com.lifecyclebot.engine.truth
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import com.lifecyclebot.engine.LearningPersistence
import org.json.JSONArray
import org.json.JSONObject
object GateTargetActual9528 {
''' + body + '''
    internal fun resetWitness() = synchronized(bookLock9465) {
        book.clear(); loaded = false; uncertainTarget9465 = null; targetBooked9462.set(0L)
    }
    internal fun witnessCount(key: String) = book[key]?.n ?: 0.0
    internal fun witnessUncertain() = uncertainTarget9465 != null
}
'''

FROZEN_TESTS = r'''package com.lifecyclebot.engine.truth
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import com.lifecyclebot.engine.truth.GrowthFrozenParent9528.Close9512 as OldClose
import com.lifecyclebot.engine.truth.GrowthObjective9512.Close9512 as NewClose
class GrowthFrozenWitness9528Test {
    private fun before(vararg pct: Double) = pct.mapIndexed { i, r -> OldClose(i + 1L, Double.NaN, r) }
    private fun after(vararg pct: Double) = pct.mapIndexed { i, r -> NewClose(i + 1L, Double.NaN, r) }
    private fun value(x: Double): Any = when {
        x.isNaN() -> "UNKNOWN"
        x == Double.NEGATIVE_INFINITY -> "NEGATIVE_INFINITY"
        x == Double.POSITIVE_INFINITY -> "POSITIVE_INFINITY"
        else -> x
    }
    private fun row(name: String, old: Double, new: Double, detail: String) {
        println("GROWTH9528_BASELINE\t" + JSONObject().put("case", name)
            .put("parent", value(old)).put("candidate", value(new)).put("detail", detail))
    }
    @Test fun actualParentTaylorProxyReversesALargeRunner() {
        val old = GrowthFrozenParent9528.doorGrowth9512(1.0, 10_000.0, 100_000_000.0, .12)
        val new = GrowthObjective9512.atFraction9512(after(10_000.0), .12).meanLog
        assertEquals(-60.0, old, 0.0); assertEquals(kotlin.math.ln(13.0), new, 1e-12)
        assertTrue(GrowthObjective9512.doorGrowth9512(1.0, 10_000.0, 100_000_000.0, .12).isNaN())
        row("runner_10000pct_f012", old, new, "Parent pooled Taylor proxy; candidate individual exact return; no live authority")
    }
    @Test fun actualParentClipsRuinToSurvivingCapital() {
        val old = GrowthFrozenParent9528.atFraction9512(before(-100.0), 1.0)
        val new = GrowthObjective9512.atFraction9512(after(-100.0), 1.0)
        assertEquals(kotlin.math.ln(.001), old.meanLog, 1e-12); assertTrue(old.meanLog.isFinite())
        assertEquals(Double.NEGATIVE_INFINITY, new.meanLog, 0.0); assertEquals(1, new.ruined)
        row("total_loss_f1", old.meanLog, new.meanLog, "Candidate retains one observed ruin")
    }
    @Test fun actualParentDropsUnknownPercentReturns() {
        val old = GrowthFrozenParent9528.atFraction9512(before(100.0, Double.NaN, -10.0), .1)
        val new = GrowthObjective9512.atFraction9512(after(100.0, Double.NaN, -10.0), .1)
        assertEquals(2, old.n); assertTrue(old.meanLog.isFinite()); assertTrue(old.toGoal.isFinite())
        assertEquals(2, new.n); assertEquals(1, new.missing); assertTrue(new.meanLog.isNaN()); assertTrue(new.toGoal.isInfinite())
        row("missing_pct", old.meanLog, new.meanLog, "Parent silently uses 2/3; candidate retains 2 observed and 1 unknown")
    }
    @Test fun actualParentTruncatesAnImpossibleEquityWalk() {
        val old = GrowthFrozenParent9528.observed9512(listOf(OldClose(3, .1, 10.0), OldClose(2, 100.0, 100.0), OldClose(1, -.5, -10.0)), 1.0)
        val new = GrowthObjective9512.observed9512(listOf(NewClose(3, .1, 10.0), NewClose(2, 100.0, 100.0), NewClose(1, -.5, -10.0)), 1.0)
        assertEquals(1, old.n); assertTrue(old.meanLog > 0.0)
        assertEquals(1, new.n); assertEquals(2, new.missing); assertTrue(new.meanLog.isNaN())
        row("impossible_equity_walk", old.meanLog, new.meanLog, "Neither realised-only reconstruction establishes actual equity growth")
    }
    @Test fun actualParentSkipsAMissingCashClose() {
        val old = GrowthFrozenParent9528.observed9512(listOf(OldClose(3, .1, 10.0), OldClose(2, Double.NaN, 10.0), OldClose(1, -.5, -10.0)), 1.0)
        val new = GrowthObjective9512.observed9512(listOf(NewClose(3, .1, 10.0), NewClose(2, Double.NaN, 10.0), NewClose(1, -.5, -10.0)), 1.0)
        assertEquals(2, old.n); assertTrue(old.meanLog.isFinite())
        assertEquals(1, new.n); assertEquals(2, new.missing); assertTrue(new.meanLog.isNaN())
        row("missing_cash_walk", old.meanLog, new.meanLog, "Unknown cash prevents reconstructing earlier balances")
    }
    @Test fun actualParentManufacturesPositiveStakeFromContradictorySigns() {
        val old = GrowthFrozenParent9528.medianStake9512(listOf(OldClose(1, -.1, 10.0)))
        val new = GrowthObjective9512.medianStake9512(listOf(NewClose(1, -.1, 10.0)))
        assertEquals(1.0, old, 0.0); assertTrue(new.isNaN())
        row("contradictory_stake_sign", old, new, "Cash loss and positive percentage cannot identify positive stake")
    }
    @Test fun actualParentSilentlyResizesAnUnaffordableTicket() {
        val old = GrowthFrozenParent9528.fractionAt25_9512(1.0, 25.0001)
        val new = GrowthObjective9512.fractionAt25_9512(1.0, 25.0001)
        assertEquals(1.0, old, 0.0); assertTrue(new.isNaN())
        row("over_25usd_ticket", old, new, "Unavailable unlevered scenario; no exposure change")
    }
    @Test fun ordinaryFiniteScenarioAndMeasuredStakeRemainEquivalent() {
        val old = GrowthFrozenParent9528.atFraction9512(before(25.0, -15.0, 200.0), .12)
        val new = GrowthObjective9512.atFraction9512(after(25.0, -15.0, 200.0), .12)
        assertEquals(old.n, new.n); assertEquals(old.meanLog, new.meanLog, 1e-15)
        assertEquals(old.se, new.se, 1e-15); assertEquals(old.toGoal, new.toGoal, 1e-10)
        val oldStake = GrowthFrozenParent9528.medianStake9512(listOf(OldClose(1, -.00515, -10.0), OldClose(2, .0103, 20.0)))
        val newStake = GrowthObjective9512.medianStake9512(listOf(NewClose(1, -.00515, -10.0), NewClose(2, .0103, 20.0)))
        assertEquals(oldStake, newStake, 0.0)
        assertEquals(GrowthFrozenParent9528.fractionAt25_9512(oldStake, 57.27), GrowthObjective9512.fractionAt25_9512(newStake, 57.27), 0.0)
        row("finite_scenario_preservation", old.meanLog, new.meanLog, "Same finite returns, fraction, mean, SE, repeat-sample arithmetic and stake")
    }
}
'''

HOOK_TESTS = r'''package com.lifecyclebot.engine.truth
import com.lifecyclebot.engine.LearningPersistence.Commit8090 as Ack
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
class GrowthCommitHook9528Test {
    private val mint = "3".repeat(43)
    private val id get() = GateTargetActual9528.TargetId9465("GATE", "CORE", mint, 100L,
        provenance = "{\"runtimeMode\":\"LIVE\",\"tradingMode\":\"LIVE_TEST\"}")
    private val pending get() = GateTargetActual9528.PendingTarget9465(id, 105L, true)
    private class Store : GateTargetActual9528.TargetStore9465 {
        val rows = linkedMapOf<String, String>()
        var available = true; var retry = false; var throwBefore = false; var throwAfter = false
        var outcomeReadFailure = false; var commits = 0; var atCommit: (() -> Unit)? = null
        override fun ready() = available
        override fun read(key: String): String? {
            check(available)
            if (outcomeReadFailure && key.endsWith("|outcome")) error("controlled diagnostic read failure")
            return rows[key]
        }
        override fun commit(receipt: String, blobs: Map<String, String>): Ack {
            check(available); commits++; atCommit?.invoke()
            if (throwBefore) { throwBefore = false; error("controlled pre-commit failure") }
            if (retry) return Ack.RETRY
            if (rows.containsKey(receipt)) return Ack.ALREADY_COMMITTED
            rows.putAll(blobs); rows[receipt] = "committed"
            if (throwAfter) { throwAfter = false; error("controlled acknowledgement loss") }
            return Ack.COMMITTED
        }
        override fun save(blobs: Map<String, String>): Boolean { check(available); rows.putAll(blobs); return true }
    }
    private lateinit var store: Store
    @Before fun before() { GateTargetActual9528.resetWitness(); GrowthReplayEvidence9528.clear9528(); store = Store() }
    @After fun after() { GateTargetActual9528.resetWitness(); GrowthReplayEvidence9528.clear9528() }
    private fun raw(net: Double? = 50.0): String = JSONObject().put("recipe", id.recipe)
        .put("decisionAtMs", id.atMs).put("availableAtMs", 500L).put("cutoffMs", 490L)
        .put("status", if (net == null) "NO_TAPE" else "CLOSED").put("known", net != null)
        .also { if (net != null) it.put("net", net) }.toString()
    private fun commit(net: Double? = 50.0, result: String = raw(net)) = GateTargetActual9528.commitTarget9465(pending, net, result, store)
    private fun report() = GrowthReplayEvidence9528.report9528(.12, 32)
    private fun receipt(): JSONObject = JSONObject(report().substringAfter("growthReceipt9528 ").trim())
    private fun noReceipt() { assertTrue(report(), report().contains("retained=0/256")) }
    private fun oneCount() { assertEquals(1.0, GateTargetActual9528.witnessCount("TGT9462|GATE"), 0.0) }

    @Test fun observerRunsAfterCommitAndCannotMultiplyAnExistingReceipt() {
        store.atCommit = { noReceipt(); assertEquals(0.0, GateTargetActual9528.witnessCount("TGT9462|GATE"), 0.0) }
        assertEquals(Ack.COMMITTED, commit()); oneCount(); assertTrue(store.rows.containsKey(id.receipt9465()))
        assertEquals(50.0, receipt().getDouble("netPct"), 0.0); assertEquals(mint, receipt().getString("mint"))
        store.atCommit = null
        assertEquals(Ack.ALREADY_COMMITTED, commit(999.0)); oneCount()
        assertEquals(50.0, receipt().getDouble("netPct"), 0.0)
        assertEquals(50.0, JSONObject(store.rows.getValue(id.receipt9465() + "|outcome")).getDouble("net"), 0.0)
    }
    @Test fun retryWithoutWritePublishesNothingAndAllowsTheLaterCommit() {
        store.retry = true; assertEquals(Ack.RETRY, commit()); assertTrue(store.rows.isEmpty()); noReceipt()
        assertEquals(0.0, GateTargetActual9528.witnessCount("TGT9462|GATE"), 0.0)
        store.retry = false; assertEquals(Ack.COMMITTED, commit()); oneCount(); assertEquals(50.0, receipt().getDouble("netPct"), 0.0)
    }
    @Test fun exceptionBeforeCommitDoesNotInventACommittedOutcome() {
        store.throwBefore = true; assertEquals(Ack.RETRY, commit()); noReceipt(); assertTrue(store.rows.isEmpty())
        assertEquals(Ack.COMMITTED, commit()); oneCount(); assertEquals(50.0, receipt().getDouble("netPct"), 0.0)
    }
    @Test fun lostAcknowledgementPublishesStoredOutcomeNotTheLaterReplay() {
        store.throwAfter = true; assertEquals(Ack.RETRY, commit()); noReceipt(); assertTrue(store.rows.containsKey(id.receipt9465()))
        assertEquals(0.0, GateTargetActual9528.witnessCount("TGT9462|GATE"), 0.0)
        assertEquals(Ack.ALREADY_COMMITTED, commit(999.0)); oneCount()
        assertEquals(50.0, receipt().getDouble("netPct"), 0.0); assertEquals(500L, receipt().getLong("availableAtMs"))
        assertTrue(report().contains("retained=1/256"))
    }
    @Test fun malformedObserverPayloadCannotRollBackOrRetryTheDurableCommit() {
        assertEquals(Ack.COMMITTED, commit(result = "{bad")); oneCount()
        assertTrue(store.rows.containsKey(id.receipt9465())); noReceipt(); assertTrue(report().contains("unreadable=1"))
        assertEquals(Ack.ALREADY_COMMITTED, commit()); oneCount()
    }
    @Test fun failedDiagnosticReadCannotHoldTheTransactionUncertain() {
        store.throwAfter = true; assertEquals(Ack.RETRY, commit()); store.outcomeReadFailure = true
        assertTrue(GateTargetActual9528.resolveUncertain9465()); oneCount(); noReceipt(); assertFalse(GateTargetActual9528.witnessUncertain())
        assertTrue(report().contains("unreadable=1"))
        assertEquals(Ack.ALREADY_COMMITTED, commit(999.0)); oneCount(); noReceipt()
        assertTrue(report().contains("unreadable=1"))
    }
    @Test fun absentCommittedOutcomeIsDisclosedWithoutInventingTheLaterReplay() {
        store.throwAfter = true; assertEquals(Ack.RETRY, commit())
        store.rows.remove(id.receipt9465() + "|outcome")
        assertTrue(GateTargetActual9528.resolveUncertain9465()); oneCount(); noReceipt()
        assertFalse(GateTargetActual9528.witnessUncertain()); assertTrue(report().contains("unreadable=1"))
        assertEquals(Ack.ALREADY_COMMITTED, commit(999.0)); oneCount(); noReceipt()
        assertTrue(report().contains("unreadable=1"))
    }
    @Test fun unavailableStorePreservesUncertaintyWithoutPublishingNewerData() {
        store.throwAfter = true; assertEquals(Ack.RETRY, commit()); store.available = false
        assertFalse(GateTargetActual9528.resolveUncertain9465()); noReceipt(); assertTrue(GateTargetActual9528.witnessUncertain())
        store.available = true; assertTrue(GateTargetActual9528.resolveUncertain9465()); oneCount()
        assertEquals(50.0, receipt().getDouble("netPct"), 0.0)
    }
    @Test fun missingTargetReturnCommitsAsUnknownWithoutBookingZero() {
        assertEquals(Ack.COMMITTED, commit(null)); assertEquals(0.0, GateTargetActual9528.witnessCount("TGT9462|GATE"), 0.0)
        assertTrue(receipt().isNull("netPct")); assertTrue(receipt().isNull("logGrowth"))
        assertEquals("UNKNOWN", receipt().getString("growthState")); assertEquals("NO_TAPE", receipt().getString("status"))
    }
    @Test fun mismatchedReceiptIdentityCannotBecomeAnExactGrowthReading() {
        val other = JSONObject(raw()).put("decisionAtMs", id.atMs + 1L).toString()
        assertEquals(Ack.COMMITTED, commit(result = other)); oneCount(); noReceipt(); assertTrue(report().contains("unreadable=1"))
    }
    @Test fun publicReportLabelsRecipeScenarioAndNeverClaimsAPaidAutomatedLot() {
        assertEquals(Ack.COMMITTED, commit(10_000.0))
        val legacy = GateOutcome8418.Stat8418().also { it.n = 1.0; it.sum = 10_000.0; it.sumSq = 100_000_000.0 }
        val combined = GrowthObjective9512.doorLine9512(listOf("GATE" to legacy), .12)
        assertTrue(combined.contains("exactGrowth=UNKNOWN (individual returns required)"))
        assertTrue(combined.contains("kind=TARGET_REPLAY costs=RECIPE_MODEL authority=NONE"))
        assertTrue(combined.contains("coverage=PROCESS_RECEIPTS_ONLY"))
        assertTrue(combined.contains("fixedFractionScenario=true actualStakeEquityFill=UNJOINED"))
        assertFalse(combined.contains("admit-growth")); assertFalse(combined.contains("protects"))
        assertEquals("UNKNOWN", receipt().getString("setup")); assertEquals("UNJOINED", receipt().getString("positionId"))
        assertEquals(kotlin.math.ln(13.0), receipt().getDouble("logGrowth"), 1e-12); assertEquals(id.provenance, receipt().getString("provenance"))
        val block = GrowthObjective9512.block9512(listOf(GrowthObjective9512.Close9512(1, .05, 50.0)), 1.0, 50.0)
        assertTrue(block.contains("research scenario, not a forecast"))
        assertTrue(block.contains("realisedOnlyReconstruction (flows/open marks not removed)"))
    }
}
'''

def accounting_adapters(events, scorecard, evidence):
    event_types = section(events, "    sealed class Event {", "    data class ReplayCarry6489(")
    row = section(scorecard, "    data class Row9037(", "    /** Pure: the growth")
    # Include the actual leg reconciliation. The unrelated stop-family classifier depends on Android.
    eligibility = evidence[evidence.index("    fun manual("):]
    return {
        "EconomicEventTypes.kt": "package com.lifecyclebot.engine.truth\nobject EconomicEventSchema6464 {\n" + event_types + "}\n",
        "EconomicScorecardRow.kt": "package com.lifecyclebot.engine.truth\nobject EconomicScorecard9037 {\n" +
            declaration(scorecard, "    internal const val FINAL_PROOF_9037 =") + row + "}\n",
        "ExitEvidenceEligibility.kt": "package com.lifecyclebot.engine.truth\nimport java.math.BigInteger\ninternal object ExitEvidence9483 {\n" + eligibility,
    }

def run(deps, output):
    output.mkdir(parents=True, exist_ok=True)
    owners = ("GrowthObjective9512.kt", "GrowthLadder9578.kt", "GrowthReplayEvidence9528.kt", "GrowthCash9528.kt", "GrowthAccounting9528.kt")
    selected_tests = ("Aate9528GrowthObjectiveTest.kt", "Aate9528GrowthCashTest.kt", "Aate9528GrowthAccountingTest.kt")
    adapters = ("GateOutcome8418.kt", "EconomicEventSchema6464.kt", "EconomicScorecard9037.kt", "ExitEvidence9483.kt")
    paths = [SOURCE / name for name in owners + adapters] + [TEST / name for name in selected_tests]
    captured = {str(path): (ROOT / path).read_text() for path in paths}
    read = lambda name: captured[str(SOURCE / name)]
    parent = subprocess.check_output(["git", "show", f"{FROZEN_PARENT}:{SOURCE / 'GrowthObjective9512.kt'}"], cwd=ROOT, text=True)
    head = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    generated = {name: read(name) for name in owners}
    generated.update({name: captured[str(TEST / name)] for name in selected_tests})
    generated.update({
        "GrowthFrozenParent9528.kt": parent.replace("GrowthObjective9512", "GrowthFrozenParent9528"),
        "GateOutcomeType.kt": GATE_TYPE, "GateTargetActual9528.kt": transaction_adapter(read("GateOutcome8418.kt")),
        "LearningPersistenceBoundary.kt": BOUNDARIES, "LaneBoundary.kt": LANE_BOUNDARY,
        "GrowthFrozenWitness9528Test.kt": FROZEN_TESTS, "GrowthCommitHook9528Test.kt": HOOK_TESTS,
    })
    generated.update(accounting_adapters(read("EconomicEventSchema6464.kt"), read("EconomicScorecard9037.kt"), read("ExitEvidence9483.kt")))
    for name, text in generated.items():
        (output / name).write_text(text)
    for name in DEPS + ("kotlin-compiler-embeddable-1.9.24.jar",):
        if not (deps / name).is_file():
            raise ValueError(f"Missing pinned local dependency: {deps / name}")
    cp = os.pathsep.join(str(deps / name) for name in DEPS)
    compile_result = subprocess.run(["java", "-Xmx768m", "-cp", str(deps / "*"),
        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-jvm-target", "17", "-no-stdlib", "-no-reflect",
        "-classpath", cp, "-d", str(output / "tests.jar"), *(str(output / name) for name in generated)], text=True, capture_output=True)
    (output / "compile.log").write_text(compile_result.stdout + compile_result.stderr)
    counts = {name: len(re.findall(r"@Test\s+fun\s+", generated[name])) for name in selected_tests}
    counts["GrowthFrozenWitness9528Test.kt"] = len(re.findall(r"@Test\s+fun\s+", FROZEN_TESTS))
    counts["GrowthCommitHook9528Test.kt"] = len(re.findall(r"@Test\s+fun\s+", HOOK_TESTS))
    manifest = {
        "scope": __doc__, "frozen_parent": FROZEN_PARENT, "candidate_head": head,
        "candidate_sources": "Captured WORKTREE; not necessarily committed HEAD",
        "frozen_parent_source_sha256": digest(parent),
        "source_sha256": {path: digest(text) for path, text in captured.items()},
        "compiled_source_sha256": {name: digest(text) for name, text in generated.items()},
        "script_sha256": hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
        "dependency_sha256": {name: hashlib.sha256((deps / name).read_bytes()).hexdigest() for name in DEPS},
        "test_methods": counts, "compile_exit": compile_result.returncode, "test_exit": None, "executed_comparisons": [],
        "boundaries": ["Tiny GateOutcome.Stat fields adapter for growth rendering",
            "Actual target transaction methods; private visibility opened only",
            "Atomic-store contract and Commit enum; SQLite not exercised", "Canonical CORE lane naming controlled",
            "Actual Event/Buy/Sell and Row declarations; source event writer and canonical bus are not replayed",
            "Actual manual and eligibleOutcome functions; no invented eligibility authority"],
        "outcomes": {"live_selection_change": False, "actual_equity_growth": None, "phone_latency": None,
            "paid_fills": None, "target_recipe_maturity": "not exercised",
            "diagnostic_scope": "Exact supplied-return scenarios, recorded-cash joins and observer software behavior only"},
    }
    destination = output / "growth-objective-9528-comparison.json"
    if compile_result.returncode:
        destination.write_text(json.dumps(manifest, indent=2) + "\n")
        print(compile_result.stdout + compile_result.stderr, end="")
        raise SystemExit(compile_result.returncode)
    classes = ["com.lifecyclebot.engine." + Path(name).stem for name in selected_tests]
    classes += ["com.lifecyclebot.engine.truth.GrowthFrozenWitness9528Test", "com.lifecyclebot.engine.truth.GrowthCommitHook9528Test"]
    result = subprocess.run(["java", "-cp", str(output / "tests.jar") + os.pathsep + cp,
        "org.junit.runner.JUnitCore", *classes], text=True, capture_output=True)
    log = result.stdout + result.stderr
    (output / "junit.log").write_text(log); print(log, end="")
    table = [json.loads(line.split("GROWTH9528_BASELINE\t", 1)[1]) for line in log.splitlines() if "GROWTH9528_BASELINE\t" in line]
    manifest["test_exit"] = result.returncode; manifest["executed_comparisons"] = table
    manifest["source_changed_during_run"] = [path for path, original in captured.items() if (ROOT / path).read_text() != original]
    match = re.search(r"OK \((\d+) tests\)", log)
    manifest["tests_passed"] = int(match.group(1)) if match else None
    destination.write_text(json.dumps(manifest, indent=2) + "\n")
    if result.returncode:
        raise SystemExit(result.returncode)
    if len(table) != 8:
        raise ValueError(f"Expected 8 frozen-parent comparison rows, found {len(table)}")
    if manifest["tests_passed"] != sum(counts.values()):
        raise ValueError(f"Expected {sum(counts.values())} executed tests, found {manifest['tests_passed']}")
    if manifest["source_changed_during_run"]:
        raise ValueError("Source changed during the run; rerun to witness the latest snapshot")
    print(f"Growth comparison manifest: {destination}")

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", type=Path, default=Path(os.environ.get("CORTEX_JVM_DEPENDENCIES", "/tmp/aate-cortex-jvm-dependencies-1.9.24")))
    parser.add_argument("--output-dir", type=Path)
    args = parser.parse_args()
    run(args.deps_dir.resolve(), (args.output_dir or Path(tempfile.mkdtemp(prefix="growth-objective-9528-"))).resolve())
