#!/usr/bin/env python3
"""Execute the production exit snapshot and typed projection checks without Android.

The Kotlin compiler dependency directory is supplied by the caller; this script
does not download dependencies or access a wallet/provider. The current complete
BotService method is extracted without edits. Its frozen 9507 predecessor is a
negative control, with a pinned hash. Position and relevant value classes/guards
also come directly from production; only stores/providers/logging/coroutines are
boundary adapters. This is a focused source witness, not an APK/ART smoke test.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile


BASELINE_SHA256 = "4595c1702993455964aa559657862338ccd395b72b52cbefa6cef04c08d99b98"
MIRROR_BASELINE_SHA256 = "de7e9cf07678d54f8305e549d37de91b65edddadd9c7a5ce82ef10751f5b60e3"


def between(text: str, start: str, end: str) -> str:
    begin = text.index(start)
    return text[begin:text.index(end, begin)]


def digest(text: str) -> str:
    return hashlib.sha256(text.encode()).hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", required=True, type=Path,
                        help="Directory of Kotlin 1.9.24 compiler/stdlib, annotations, JSON and JUnit jars")
    parser.add_argument("--repo-root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--output-dir", type=Path,
                        help="Keep generated Kotlin, compiled jar, logs and source hashes here")
    args = parser.parse_args()
    root = args.repo_root.resolve()
    out = args.output_dir.resolve() if args.output_dir else Path(tempfile.mkdtemp(prefix="aate-exit-9508-"))
    out.mkdir(parents=True, exist_ok=True)
    generated = out / "generated"
    generated.mkdir(exist_ok=True)
    source = root / "lifecycle_apk/app/src/main/kotlin"
    tests = root / "lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine"
    fixtures = root / "ci/fixtures/canonical_exit_9508"
    deps = args.deps_dir.resolve()
    required = ["kotlin-compiler-embeddable-1.9.24.jar", "kotlin-stdlib-1.9.24.jar",
                "kotlin-script-runtime-1.9.24.jar", "kotlin-daemon-embeddable-1.9.24.jar",
                "kotlin-reflect-1.6.10.jar", "trove4j-1.0.20200330.jar", "annotations-13.0.jar",
                "json-20250517.jar", "junit-4.13.2.jar", "hamcrest-core-1.3.jar"]
    absent = [name for name in required if not (deps / name).is_file()]
    if absent:
        parser.error("Missing dependency jars: " + ", ".join(absent))
    compiler = os.pathsep.join(str(deps / name) for name in required)
    runtime_names = ["kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar", "json-20250517.jar",
                     "junit-4.13.2.jar", "hamcrest-core-1.3.jar"]
    runtime = os.pathsep.join(str(deps / name) for name in runtime_names)
    evidence: dict[str, object] = {"scope": "Complete production snapshot, actual Position/projector/value classes; boundary adapters only",
                                 "baseline_commit": "7de8773944d9df42456f053360190b9af131240b",
                                 "source_sha256": {}}
    hashes = evidence["source_sha256"]
    kotlin: list[Path] = []

    def read(relative: str) -> str:
        data = (source / relative).read_text()
        hashes[relative] = digest(data)
        return data

    def write(name: str, text: str) -> None:
        path = generated / name
        path.write_text(text)
        kotlin.append(path)

    sys.path.insert(0, str(fixtures))
    from continuation_generator import generate
    continuation = generate(source, fixtures, write, read, between)
    kotlin.extend(continuation["extra_paths"])
    evidence["continuation_body_sha256"] = continuation["body_sha256"]
    from recovery_generator import generate as generate_recovery
    recovery = generate_recovery(source, fixtures, write, read, between)
    kotlin.extend(recovery["extra_paths"])
    evidence["recovery_body_sha256"] = recovery["body_sha256"]

    bot = read("com/lifecyclebot/engine/BotService.kt")
    method = between(bot, "    private fun canonicalExitTokenSnapshot6512()", "    private fun sweepUniversalExits(")
    baseline = (fixtures / "CanonicalExitSnapshot9507.kt.inc").read_text()
    if digest(baseline) != BASELINE_SHA256:
        raise RuntimeError("Frozen production negative control changed; review its provenance before updating the hash")
    evidence["snapshot_method_sha256"] = digest(method)
    evidence["baseline_method_sha256"] = digest(baseline)
    boundary = (fixtures / "Boundary.kt.inc").read_text()
    boundary = boundary.replace("object TradeHistoryStore {", "object TradeHistoryStore {\n" + continuation["journal_members"])
    write("SnapshotHarness.kt", "package com.lifecyclebot.engine\n" + boundary +
          "\nclass CurrentSnapshotHarness : SnapshotBoundary() {\n" +
          "    fun run() = canonicalExitTokenSnapshot6512()\n" + method + "\n}\n" +
          "\nclass LegacySnapshot9507Harness : SnapshotBoundary() {\n" +
          "    fun run() = canonicalExitTokenSnapshot6512()\n" + baseline + "\n}\n")

    mirror = read("com/lifecyclebot/engine/truth/ExecutorCanonicalMirror6442.kt")
    mirror_method = between(mirror, "    fun mirrorBuyFill(", "    /**\n     * V5.0.7807 — LIVE BUY COMMIT RECOVERY")
    mirror_baseline = (fixtures / "MirrorBuyFill9507.kt.inc").read_text()
    if digest(mirror_baseline) != MIRROR_BASELINE_SHA256:
        raise RuntimeError("Frozen mirror negative control changed")
    evidence["mirror_method_sha256"] = digest(mirror_method)
    evidence["mirror_baseline_sha256"] = digest(mirror_baseline)
    write("MirrorHarness.kt", "package com.lifecyclebot.engine.truth\n" +
          (fixtures / "MirrorBoundary.kt.inc").read_text() +
          "\nclass MirrorHarness : MirrorBoundary() {\n" + mirror_method + "\n}\n" +
          "\nclass LegacyMirrorHarness : MirrorBoundary() {\n" + mirror_baseline + "\n}\n")

    models = read("com/lifecyclebot/data/Models.kt")
    position = between(models, "data class Position(", "data class Trade(")
    evidence["position_class_sha256"] = digest(position)
    write("Position.kt", "package com.lifecyclebot.data\n" + position)
    trade = between(models, "data class Trade(", "data class StrategyMeta(")
    write("Trade.kt", "package com.lifecyclebot.data\nimport java.math.BigInteger\n" + trade)
    write("TokenState.kt", """package com.lifecyclebot.data
import com.lifecyclebot.engine.TokenMap
// The provider-facing token container is an adapter. Position itself is production source.
data class TokenState(val mint: String, val symbol: String = "", val name: String = "", val source: String = "",
    var position: Position = Position(), var lastPrice: Double = 0.0, var lastPriceUpdate: Long = 0L,
    var tokenMap: TokenMap = TokenMap(), var phase: String = "",
    var meta: com.lifecyclebot.engine.ContinuationMeta = com.lifecyclebot.engine.ContinuationMeta(),
    var entryScore: Double = 0.0, var exitScore: Double = 0.0, var lastLiquidityUsd: Double = 0.0,
    var safety: com.lifecyclebot.engine.ContinuationSafety = com.lifecyclebot.engine.ContinuationSafety()) {
    @Volatile var decisionCharts9097: com.lifecyclebot.engine.truth.DecisionCharts9097? = null
    @Volatile var mintSupply8418: com.lifecyclebot.engine.truth.MintSupply8418.Supply8418? = null
    val facts8551 = java.util.concurrent.ConcurrentHashMap<com.lifecyclebot.engine.truth.TokenFacts.Field,
        com.lifecyclebot.engine.truth.TokenFacts.Fact>()
    @Volatile var buyPressureObservedAtMs8084: Long = 0L
    @Volatile var priceChangeObservedAtMs8084: Long = 0L
    @Volatile var hourChangeObservedAtMs8506: Long = 0L
}
""")

    canonical = read("com/lifecyclebot/engine/truth/CanonicalPositionAuthority6441.kt")
    canonical_types = between(canonical, "    enum class Lifecycle", "    /** An aggregate legacy prefix")
    mutation_type = next(line for line in canonical.splitlines() if "enum class MutateResult" in line)
    open_predicate = between(canonical, "    private fun isOpenLifecycleWithQty6743(", "    fun closedPositions()")
    quarantine_prefixes = between(canonical, "    private val NON_PROTECTIVE_QUARANTINE_PREFIXES_7807",
                                  "    /** V5.0.7807 — a quarantined row")
    quarantine_predicate = between(canonical, "    internal fun isFundedProtectiveQuarantine7807(",
                                   "    /**\n     * V5.0.7807 — protective inventory")
    exit_scope = between(canonical, "    internal fun exitScopeOf7809(", "    /**\n     * V5.0.7809 — quarantined-row audit")
    strategy = read("com/lifecyclebot/engine/truth/EntryStrategySnapshot6450.kt")
    strategy_type = between(strategy, "    data class Snapshot(", "    private val snapshots")
    # This exit harness treats optional forecast metadata as opaque. Entry
    # ticket identity and codec behavior are covered by Aate9553ForecastCreditTest.
    write("ForecastCreditBoundary.kt",
          "package com.lifecyclebot.engine\nobject ForecastEntryCredit9553 { class Bound }\n")
    write("TruthBoundary.kt", """package com.lifecyclebot.engine.truth
import com.lifecyclebot.data.TokenState
import java.math.BigInteger
object CanonicalPositionAuthority6441 {
""" + canonical_types + mutation_type + "\n" + open_predicate + quarantine_prefixes + quarantine_predicate + exit_scope + """
""" + recovery["canonical_members"] + """
    @Volatile var rows = emptyList<Position>()
    fun pendingEntryPositions6461() = rows.filter { it.lifecycle == Lifecycle.PENDING_ENTRY }
    var getHook: ((String) -> Unit)? = null
    var scopeHook: (() -> Unit)? = null
    fun getPosition(positionId: String): Position? { getHook?.invoke(positionId); return rows.firstOrNull { it.positionId == positionId } }
    fun protectiveExitScope7809(mode: String): List<Position> {
        val out = exitScopeOf7809(rows.filter {
        it.mode.equals(mode, true) && (isOpenLifecycleWithQty6743(it) || isFundedProtectiveQuarantine7807(it))
        })
        scopeHook?.invoke()
        return out
    }
    var promoteResult = MutateResult.APPLIED
    fun promotePendingToOpen(positionId: String, actualQtyRaw: BigInteger, actualEntryCostSol: Double,
        actualFeesSol: Double, tokenDecimals: Int, paperMode: Boolean, quantityScale: Int,
        actualEntryPriceUsd: Double, actualEntryPriceSource: String, actualEntryPoolAddress: String,
        actualEntryDex: String, candidateVersion7863: Long) = promotionHook9508?.invoke(positionId) ?: promoteResult
}
object EntryStrategySnapshot6450 {
""" + strategy_type + """
    var profiles = emptyMap<String, Snapshot>()
    var lookupHook: ((String) -> Unit)? = null
    fun cachedManagement8384(positionId: String): Snapshot? { lookupHook?.invoke(positionId); return profiles[positionId] }
}
object QuoteFreshnessGuard6452 { fun isFresh(mint: String, maxAge: Long) = true }
object CrossAssetMarkRouter6530 { fun refreshMark(asset: AssetClass, symbol: String, token: TokenState) = false }
object TokenFacts {
""" + continuation["token_fact_members"] + """
    enum class Rank { AGGREGATE, RESTORE }
    fun writePrice(t: TokenState, price: Double, source: String, rank: Rank, at: Long, pool: String, dex: String) {
        t.lastPrice = price; t.lastPriceUpdate = at
    }
    fun writeLiquidity(t: TokenState, value: Double, source: String, rank: Rank, at: Long) {}
    fun mirror(t: TokenState) {}
}
""")

    copy = read("com/lifecyclebot/engine/CopySignalAttribution9311.kt")
    copy_type = between(copy, "data class CopyEntryEvidence9311(", "/** The token cycle is synchronous.")
    write("CopyEntryEvidence9311.kt", "package com.lifecyclebot.engine\nimport org.json.JSONObject\n" + copy_type)

    # The profit witness carries the exact held-quantity quote. Compile its
    # production value type without loading the provider or quote threads.
    held = read("com/lifecyclebot/engine/truth/HeldExitQuote8189.kt")
    source_constant = next(line for line in held.splitlines() if "const val SOURCE_8189 =" in line)
    quote_type = between(held, "    data class Quote8189(", "    // ── pure")
    write("HeldExitQuote8189.kt", "package com.lifecyclebot.engine.truth\nimport java.math.BigInteger\n" +
          "object HeldExitQuote8189 {\n" + source_constant + "\n" + quote_type + "}\n")

    display = read("com/lifecyclebot/engine/truth/PositionDisplayTruth8078.kt")
    witness_scope = between(display, "    internal data class ProfitScope9465(", "    private fun profitBasis9465(")
    raw_guard = between(display, "    internal fun verifiedRawHigh9465(", "    /** Read-only live profit inputs.")
    reset = next(line for line in display.splitlines() if "internal fun resetProfitWitnessForTest9465()" in line)
    write("PositionDisplayTruth8078.kt", "package com.lifecyclebot.engine.truth\n" +
          "import com.lifecyclebot.data.TokenState\nobject PositionDisplayTruth8078 {\n" +
          witness_scope + raw_guard + reset + "\n}\n")

    for relative in ["com/lifecyclebot/data/PositionProfitWitness9465.kt",
                     "com/lifecyclebot/data/PositionSlidingLock9565.kt",
                     "com/lifecyclebot/data/CanonicalProtectiveLot9508.kt",
                     "com/lifecyclebot/engine/truth/AssetClass.kt",
                     "com/lifecyclebot/engine/truth/ExitReturnBasis9465.kt",
                     "com/lifecyclebot/engine/truth/EntryMcapReconcile8237.kt",
                     "com/lifecyclebot/engine/CanonicalExitProjection9508.kt",
                     "com/lifecyclebot/engine/VerifiedEntryHandoff9508.kt",
                     "com/lifecyclebot/engine/VerifiedBuyContinuation9508.kt"]:
        read(relative)
        kotlin.append(source / relative)
    focused_test = tests / "Aate9508CanonicalExitProjectionTest.kt"
    kotlin.extend([focused_test, fixtures / "ActualSnapshotTest.kt", fixtures / "VerifiedHandoffTest.kt"])
    evidence["focused_test_sha256"] = digest(focused_test.read_text())

    # Keep the historical hydration contract's other assertions in the focused run.
    historical = (tests / "Repair6513AuthorityFinalityAcceptanceTest.kt").read_text()
    hydration = between(historical,
                        "    @Test fun canonicalExitHydrationUsesCanonicalEntryAndFreshTokenMapThenQueuesMissingMark()",
                        "    @Test fun authorityMismatchOutranksProviderDegradation()")
    write("HistoricalHydrationTest.kt", "package com.lifecyclebot.engine\nimport java.io.File\n" +
          "import org.junit.Test\nimport org.junit.Assert.*\nclass HistoricalHydrationTest {\n" + hydration + "\n}\n")

    jar = out / "canonical-exit-projection-9508.jar"
    compile_cmd = ["java", "-cp", compiler, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                   "-no-stdlib", "-no-reflect", "-classpath", runtime, "-d", str(jar)] + list(map(str, kotlin))
    compile_result = subprocess.run(compile_cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    (out / "compile.log").write_text(compile_result.stdout)
    evidence["compile_exit_code"] = compile_result.returncode
    if compile_result.returncode:
        print(compile_result.stdout)
        (out / "source-witness.json").write_text(json.dumps(evidence, indent=2) + "\n")
        return compile_result.returncode

    run_cmd = ["java", "-cp", str(jar) + os.pathsep + runtime, "org.junit.runner.JUnitCore",
               "com.lifecyclebot.engine.Aate9508CanonicalExitProjectionTest",
               "com.lifecyclebot.engine.ActualSnapshotTest",
               "com.lifecyclebot.engine.VerifiedHandoffTest",
               "com.lifecyclebot.engine.HistoricalHydrationTest"] + continuation["junit_classes"] + recovery["junit_classes"]
    result = subprocess.run(run_cmd, cwd=root / "lifecycle_apk/app",
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    (out / "result.log").write_text(result.stdout)
    evidence["test_exit_code"] = result.returncode
    evidence["test_result"] = result.stdout
    (out / "source-witness.json").write_text(json.dumps(evidence, indent=2) + "\n")
    print(result.stdout)
    print("Production source witness:", out / "source-witness.json")
    return result.returncode


if __name__ == "__main__":
    raise SystemExit(main())
