#!/usr/bin/env python3
"""Run latch-controlled queue admission against complete JobCost owners.

The frozen 9509 and current sources compile unchanged in separate JVM artifacts,
with the actual RuntimeModeAuthority. Adapters supply Android timing/priority,
allocation telemetry and dataset/pressure boundaries. No gate, semaphore, mode
decision, queue wait or production control flow is replaced.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile


BASELINE_SHA256 = "0676318838542507c8c670d828e5012aa11966af355e466162fe2683d04a2dfb"
EXPECTED_PARENT_FAILURES = {
    "queuedLiveResearchDefersWhenPressureBecomesHard",
    "queuedLiveResearchDefersWhenPressureBecomesCritical",
}


def sha(text: str) -> str:
    return hashlib.sha256(text.encode()).hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", required=True, type=Path)
    parser.add_argument("--repo-root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--output-dir", type=Path)
    args = parser.parse_args()
    root = args.repo_root.resolve()
    out = args.output_dir.resolve() if args.output_dir else Path(tempfile.mkdtemp(prefix="aate-batch-pressure-9510-"))
    out.mkdir(parents=True, exist_ok=True)
    generated = out / "generated"
    generated.mkdir(exist_ok=True)
    deps = args.deps_dir.resolve()
    required = ["kotlin-compiler-embeddable-1.9.24.jar", "kotlin-stdlib-1.9.24.jar",
                "kotlin-script-runtime-1.9.24.jar", "kotlin-daemon-embeddable-1.9.24.jar",
                "kotlin-reflect-1.6.10.jar", "trove4j-1.0.20200330.jar", "annotations-13.0.jar",
                "junit-4.13.2.jar", "hamcrest-core-1.3.jar"]
    absent = [name for name in required if not (deps / name).is_file()]
    if absent:
        parser.error("Missing dependency jars: " + ", ".join(absent))
    compiler = os.pathsep.join(str(deps / name) for name in required)
    runtime = os.pathsep.join(str(deps / name) for name in
        ["kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar", "junit-4.13.2.jar", "hamcrest-core-1.3.jar"])
    main_source = root / "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine"
    tests = root / "lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/Aate9510BatchPressureAdmissionTest.kt"
    frozen = (root / "ci/fixtures/batch_pressure_9510/JobCost9509.kt.inc").read_text()
    if sha(frozen) != BASELINE_SHA256:
        raise RuntimeError("Frozen 9509 JobCost owner changed")
    current = (main_source / "JobCost8813.kt").read_text()
    evidence = {
        "parent_commit": "ba6a3c9c465f0e5d62819aa067b30e08d228eced",
        "scope": "Complete owners; real semaphore/ThreadLocal/mode/queue control, platform boundaries adapted",
        "source_sha256": {"parent": sha(frozen), "candidate": sha(current),
            "runtime_mode": sha((main_source / "RuntimeModeAuthority.kt").read_text()),
            "behavior_tests": sha(tests.read_text())},
        "owners": {},
        "phone_latency_verified": False,
    }
    boundaries = {
        "AndroidBoundary.kt": """package android.os
object Debug {
    fun getRuntimeStat(key: String): String? = null
    fun threadCpuTimeNanos(): Long = java.lang.management.ManagementFactory.getThreadMXBean().currentThreadCpuTime
}
object Process {
    const val THREAD_PRIORITY_BACKGROUND = 10
    private val priority = ThreadLocal.withInitial { 0 }
    fun myTid(): Int = Thread.currentThread().id.toInt()
    fun getThreadPriority(tid: Int): Int = priority.get()
    fun setThreadPriority(tid: Int, value: Int) { priority.set(value) }
}
""",
        "TelemetryBoundary.kt": """package com.lifecyclebot.engine
object AllocMeter9261 {
    class Own9366
    fun ownBegin9366(name: String): Own9366? = null
    fun ownEnd9366(owner: Own9366?): Long = -1
    fun ownSample9366() {}
}
object MemoryGuard7977 {
    enum class Pressure { NORMAL }
    fun pressure8144(): Pressure = Pressure.NORMAL
}
object LiveFirst9269 { fun pressureNow9269(): String = "NORMAL" }
object ErrorLogger {
    fun warn(tag: String, message: String) {}
    fun debug(tag: String, message: String) {}
}
""",
        "DatasetBoundary.kt": """package com.lifecyclebot.engine.truth
object DatasetReplay8863 { fun await8863(): Boolean = true }
""",
    }
    sources = [tests, main_source / "RuntimeModeAuthority.kt"]
    for name, text in boundaries.items():
        path = generated / name
        path.write_text(text)
        sources.append(path)
    for name, text in (("parent", frozen), ("candidate", current)):
        source = generated / f"JobCost_{name}.kt"
        source.write_text(text)
        jar = out / f"batch-pressure-{name}.jar"
        command = ["java", "-cp", compiler, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect",
                   "-classpath", runtime, "-d", str(jar), str(source)] + list(map(str, sources))
        compiled = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        (out / f"compile-{name}.log").write_text(compiled.stdout)
        if compiled.returncode:
            print(compiled.stdout)
            return compiled.returncode
        runs = []
        for fork in range(1 if name == "parent" else 3):
            result = subprocess.run(["java", "-cp", str(jar) + os.pathsep + runtime, "org.junit.runner.JUnitCore",
                "com.lifecyclebot.engine.Aate9510BatchPressureAdmissionTest"],
                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=60)
            (out / f"test-{name}-{fork + 1}.log").write_text(result.stdout)
            failures = set(re.findall(r"^\d+\) ([^(]+)\(", result.stdout, re.MULTILINE))
            accepted = (result.returncode != 0 and failures == EXPECTED_PARENT_FAILURES and
                        "Tests run: 5,  Failures: 2" in result.stdout) if name == "parent" else (
                            result.returncode == 0 and "OK (5 tests)" in result.stdout)
            runs.append({"exit_code": result.returncode, "failed_methods": sorted(failures),
                         "expected_result": accepted, "junit": result.stdout})
            print(f"{name} fork {fork + 1}: {'expected result PASS' if accepted else 'FAIL'}")
            if not accepted:
                print(result.stdout)
                evidence["owners"][name] = runs
                (out / "source-witness.json").write_text(json.dumps(evidence, indent=2) + "\n")
                return 1
        evidence["owners"][name] = runs
    (out / "source-witness.json").write_text(json.dumps(evidence, indent=2) + "\n")
    print("Parent starts both LIVE callbacks at newer HARD/CRITICAL pressure; candidate defers both.")
    print("PAPER, mandatory datasetSeed, NORMAL and SOFT admission plus exact permit return pass.")
    print("Source witness:", out / "source-witness.json")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
