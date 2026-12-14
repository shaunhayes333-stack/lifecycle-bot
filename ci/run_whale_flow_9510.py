#!/usr/bin/env python3
"""Compare complete production launch-flow owners and run their behavior tests.

Supply already installed Kotlin/JUnit/JSON jars. The current WhaleDetector is
compiled unchanged. The frozen 9509 owner differs only in object name so both
execute in the same JVM. TokenState, Candle and creator registry are boundary
adapters. No provider, network, wallet, learned weight or trading rule is changed.
The allocation results describe these fixtures, not phone-wide GC or latency.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile


BASELINE_SHA256 = "adae5acdb19d55ab60b704b146c25d8ae55e8069157e4e73ba1f7d5732e10ca4"


def digest(text: str) -> str:
    return hashlib.sha256(text.encode()).hexdigest()


def between(text: str, start: str, end: str) -> str:
    offset = text.index(start)
    return text[offset:text.index(end, offset)]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", required=True, type=Path)
    parser.add_argument("--repo-root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--output-dir", type=Path)
    parser.add_argument("--forks", type=int, default=2)
    args = parser.parse_args()
    if args.forks < 1:
        parser.error("--forks must be positive")
    root = args.repo_root.resolve()
    out = args.output_dir.resolve() if args.output_dir else Path(tempfile.mkdtemp(prefix="aate-whale-9510-"))
    out.mkdir(parents=True, exist_ok=True)
    generated = out / "generated"
    generated.mkdir(exist_ok=True)
    main_source = root / "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot"
    test_source = root / "lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine"
    fixtures = root / "ci/fixtures/whale_flow_9510"
    deps = args.deps_dir.resolve()
    required = ["kotlin-compiler-embeddable-1.9.24.jar", "kotlin-stdlib-1.9.24.jar",
                "kotlin-script-runtime-1.9.24.jar", "kotlin-daemon-embeddable-1.9.24.jar",
                "kotlin-reflect-1.6.10.jar", "trove4j-1.0.20200330.jar", "annotations-13.0.jar",
                "json-20250517.jar", "junit-4.13.2.jar", "hamcrest-core-1.3.jar"]
    absent = [name for name in required if not (deps / name).is_file()]
    if absent:
        parser.error("Missing dependency jars: " + ", ".join(absent))
    compiler = os.pathsep.join(str(deps / name) for name in required)
    runtime = os.pathsep.join(str(deps / name) for name in
        ["kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar", "json-20250517.jar",
         "junit-4.13.2.jar", "hamcrest-core-1.3.jar"])
    evidence: dict[str, object] = {
        "parent_commit": "ba6a3c9c465f0e5d62819aa067b30e08d228eced",
        "scope": "Complete frozen-parent and current production owners; data/registry boundary adapters only",
        "source_sha256": {},
    }
    sources: list[Path] = []

    def write(name: str, text: str) -> None:
        path = generated / name
        path.write_text(text)
        sources.append(path)

    current = (main_source / "engine/WhaleDetector.kt").read_text()
    prior = (fixtures / "WhaleDetector9509.kt.inc").read_text()
    if digest(prior) != BASELINE_SHA256:
        raise RuntimeError("Frozen 9509 production owner changed")
    evidence["source_sha256"] = {"current_owner": digest(current), "frozen_owner": digest(prior)}
    write("WhaleDetector.kt", current)
    write("FrozenWhaleDetector9509.kt", prior.replace("object WhaleDetector {", "object FrozenWhaleDetector9509 {", 1))
    write("DataBoundary.kt", """package com.lifecyclebot.data
data class Candle(val ts: Long = 0, val buysH1: Int = 0, val vol: Double = 0.0)
class TokenState(val history: MutableList<Candle> = ArrayList())
""")
    write("RegistryBoundary.kt", """package com.lifecyclebot.engine
object OperatorRegistry { fun getDevWallet(mint: String): String? = "creator" }
""")
    sources += [test_source / "Aate9510WhaleFlowTest.kt", fixtures / "WhaleFlow9510Comparison.kt"]
    historical_a = between((test_source / "Aate7450LaunchTapeCausalityTest.kt").read_text(),
        "    @Test fun launch_flow_measures_wallet_concentration_without_claiming_bundle_proof()",
        "    @Test fun launch_phase_carries_smart_money_and_coordination_evidence()")
    historical_b = between((test_source / "Aate7867TokenSelectionTest.kt").read_text(),
        "    @Test fun creatorSeedBuyIsNotBuyerConcentration()", "    @Test fun lpLockIsJudgedOnTheDeepestMarket()")
    write("HistoricalWhaleFlow9510Test.kt", """package com.lifecyclebot.engine
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import com.lifecyclebot.engine.truth.FreshLaunchSelector7737
class HistoricalWhaleFlow9510Test {
    private fun src(rel: String) = File("src/main/kotlin/com/lifecyclebot/$rel").readText()
""" + historical_a + historical_b + "\n}\n")
    selector = (main_source / "engine/truth/FreshLaunchSelector7737.kt").read_text()
    concentration = between(selector, "    fun concentrationBucket(", "    private fun multipleBucket(")
    cells_key = next(line for line in selector.splitlines() if "const val CELLS_KEY_7867" in line)
    write("FreshLaunchSelector7737.kt", "package com.lifecyclebot.engine.truth\nobject FreshLaunchSelector7737 {\n" +
          cells_key + "\n" + concentration + "\n}\n")

    jar = out / "whale-flow-9510.jar"
    command = ["java", "-cp", compiler, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect",
               "-classpath", runtime, "-d", str(jar)] + list(map(str, sources))
    result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    (out / "compile.log").write_text(result.stdout)
    evidence["compile_exit_code"] = result.returncode
    if result.returncode:
        print(result.stdout)
        return result.returncode
    classpath = str(jar) + os.pathsep + runtime
    result = subprocess.run(["java", "-cp", classpath, "org.junit.runner.JUnitCore",
        "com.lifecyclebot.engine.Aate9510WhaleFlowTest", "com.lifecyclebot.engine.HistoricalWhaleFlow9510Test"],
        cwd=root / "lifecycle_apk/app", stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    (out / "test.log").write_text(result.stdout)
    evidence["test_exit_code"] = result.returncode
    evidence["test_result"] = result.stdout
    print(result.stdout)
    if not result.returncode:
        measurements = []
        for fork in range(args.forks):
            result = subprocess.run(["java", "-Xmx512m", "-cp", classpath,
                "com.lifecyclebot.engine.WhaleFlow9510Comparison"],
                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
            (out / f"comparison-{fork + 1}.log").write_text(result.stdout)
            if result.returncode:
                print(result.stdout)
                break
            measured = json.loads(result.stdout)
            measurements.append(measured)
            print(f"Fork {fork + 1}: {measured['full_owner_parity_comparisons']} full-owner parity comparisons")
            for row in measured["measurements"]:
                print(f"  {row['scenario']}: {row['parent_bytes_per_read']} -> {row['candidate_bytes_per_read']} bytes/read")
        evidence["comparison_exit_code"] = result.returncode
        evidence["forks"] = measurements
    (out / "source-witness.json").write_text(json.dumps(evidence, indent=2) + "\n")
    print("Production source witness:", out / "source-witness.json")
    return result.returncode


if __name__ == "__main__":
    raise SystemExit(main())
