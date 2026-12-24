#!/usr/bin/env python3
"""Exercise actual pipeline timing/allocator owners without Android or orders.

Compiles complete production CycleClock9238 and AllocMeter9261, with only the
android.os.Debug runtime boundary adapted. Existing clock/allocation gates run
beside the new identity, exception, concurrency and manual-boundary tests.
This proves diagnostic ownership and compatibility, not phone latency.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import subprocess
import tempfile

SCRIPT_DIR = Path(__file__).resolve().parent
PRODUCTION = ["CycleClock9238.kt", "AllocMeter9261.kt", "DecisionAnswers9727.kt"]  # 9727: the clock ends the decision's answers
WIRING = ["BotService.kt", "ToolkitSignalSheet.kt", "SpecialistBrainBridge7542.kt"]
TESTS = [
    "Aate9508PassAttributionTest", "Aate9238PassStagesTest", "Aate9261AllocMeterTest",
    "Aate9263JobAllocTest", "Aate9433NativeSplitMeteredTest",
]
DEPENDENCIES = [
    "kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar", "junit-4.13.2.jar", "hamcrest-core-1.3.jar",
]


def sha256(text: str) -> str:
    return hashlib.sha256(text.encode()).hexdigest()


def run(apk: Path, deps: Path, out: Path) -> None:
    source = apk / "app/src/main/kotlin/com/lifecyclebot/engine"
    tests = apk / "app/src/test/kotlin/com/lifecyclebot/engine"
    cp = os.pathsep.join(str(deps / name) for name in DEPENDENCIES)
    bodies = {name: (source / name).read_text() for name in PRODUCTION}
    test_names = [name + ".kt" for name in TESTS] + ["AllocMeterClosedWindowFixture9467.kt"]
    test_bodies = {name: (tests / name).read_text() for name in test_names}
    manifest = {
        "source_sha256": {name: sha256(body) for name, body in bodies.items()},
        "test_sha256": {name: sha256(body) for name, body in test_bodies.items()},
        "wiring_sha256": {name: sha256((source / name).read_text()) for name in WIRING},
        "tests": TESTS,
        "scope": "Actual diagnostic owners. Android Debug boundary adapted. No phone latency or trading acceptance claim.",
    }
    paths = []
    for name, body in {**bodies, **test_bodies}.items():
        path = out / name
        path.write_text(body)
        paths.append(path)
    adapter = out / "AndroidDebugBoundary9508.kt"
    adapter.write_text('''package android.os
/** No allocation samples are invented by this JVM boundary. */
object Debug {
    fun getRuntimeStat(name: String): String? = null
    fun startAllocCounting() {}
    fun stopAllocCounting() {}
    fun getThreadAllocSize(): Int = 0
}
''')
    jar = out / "tests.jar"
    subprocess.run(["java", "-Xmx768m", "-cp", str(deps / "*"),
                    "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-jvm-target", "17",
                    "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", cp, "-d", str(jar),
                    *map(str, paths), str(adapter)], check=True)
    result = subprocess.run(["java", "-cp", str(jar) + os.pathsep + cp,
                             "org.junit.runner.JUnitCore",
                             *("com.lifecyclebot.engine." + name for name in TESTS)],
                            cwd=apk / "app", text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    (out / "result.log").write_text(result.stdout)
    manifest["exit_code"] = result.returncode
    (out / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(result.stdout, flush=True)
    if result.returncode:
        raise RuntimeError("Pass attribution production tests failed")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", type=Path, default=Path(os.environ.get(
        "CORTEX_JVM_DEPENDENCIES", "/tmp/aate-cortex-jvm-dependencies-1.9.24")))
    parser.add_argument("--output-dir", type=Path)
    args = parser.parse_args()
    deps = args.deps_dir.resolve()
    for name in DEPENDENCIES + ["kotlin-compiler-embeddable-1.9.24.jar"]:
        if not (deps / name).is_file():
            raise SystemExit(f"Missing {name}; run dependency setup or pass --deps-dir")
    if args.output_dir:
        out = args.output_dir.resolve()
        out.mkdir(parents=True, exist_ok=True)
        run(SCRIPT_DIR.parent, deps, out)
    else:
        with tempfile.TemporaryDirectory(prefix="aate-pass-attribution-9508-") as temporary:
            run(SCRIPT_DIR.parent, deps, Path(temporary))


if __name__ == "__main__":
    main()
