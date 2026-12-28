#!/usr/bin/env python3
"""Compile the actual heard scheduler and its regression tests before the APK build.

Only CoinGrades persistence and RunnerHunter's fill-notification sink are adapted;
neither feeds a scheduling decision. All clock, claim, queue and retry owners are
compiled in full. Optional reference controls replay the same mechanism test with
the checked-in parent owners and each of the two repairs independently removed.
This is controlled JVM scheduling evidence, not phone latency or fill acceptance.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import subprocess
import tempfile

SCRIPT_DIR = Path(__file__).resolve().parent
PRODUCTION = [
    "NativeDecisionEnrollment8372.kt",
    "truth/HeardClock9075.kt", "truth/FastLaneClaims9321.kt", "truth/FastLaneRetry9054.kt",
    "DecisionCycleQueue9302.kt", "DecisionWait9478.kt", "truth/RunnerWindow9479.kt",
]
TESTS = [
    "Aate9508HeardProgressTest", "Aate9321HeardHandoffTest", "Aate9309HeardClockTest",
    "Aate9478DecisionWaitTest", "Aate9479RunnerWindowTest", "Aate9533HeardRetryBudgetTest", "AateLaunchClockIntegrationTest",
]
DEPENDENCIES = [
    "kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar", "json-20250517.jar",
    "junit-4.13.2.jar", "hamcrest-core-1.3.jar",
    "kotlinx-coroutines-core-jvm-1.8.1.jar", "kotlinx-coroutines-test-jvm-1.8.1.jar",
]


def run(apk_dir: Path, deps: Path, out: Path, reference: str | None) -> None:
    repo = apk_dir.parent
    source_dir = apk_dir / "app/src/main/kotlin/com/lifecyclebot/engine"
    test_dir = apk_dir / "app/src/test/kotlin/com/lifecyclebot/engine"
    cp = os.pathsep.join(str(deps / name) for name in DEPENDENCIES)
    bodies = {name: (source_dir / name).read_text() for name in PRODUCTION}
    hunter = (source_dir / "truth/RunnerHunter9230.kt").read_text()
    origin = re.findall(r'(?m)^\s*const val ORIGIN_9234[^\n]*$', hunter)
    if len(origin) != 1:
        raise ValueError("Expected one actual runner origin constant")
    mark = (source_dir / "truth/CandidateMarkFresh8094.kt").read_text()
    freshness = re.findall(r'(?m)^\s*const val FRESH_MS_8094[^\n]*$', mark)
    if len(freshness) != 1:
        raise ValueError("Expected one actual candidate freshness constant")
    adapters = out / "DiagnosticSinks9508.kt"
    adapters.write_text('''package com.lifecyclebot.engine.truth
object CoinGrades9286 {
    fun decision(mint: String, lane: String, setup: String, mode: String,
                 at: Long, stage: String, detail: org.json.JSONObject) {}
}
object RunnerHunter9230 {
''' + origin[0] + '''
    fun filled9416(mint: String, at: Long) {}
}
object CandidateMarkFresh8094 {
''' + freshness[0] + '''
}
''')
    manifest = {"source_sha256": {name: hashlib.sha256(body.encode()).hexdigest() for name, body in bodies.items()},
                "tests": TESTS, "reference": reference,
                "scope": "Actual JVM scheduling owners; no Android, provider, wallet, order or phone timing claim."}

    def compile_run(name: str, sources: dict[str, str], tests: list[Path], classes: list[str], expect_ok: bool) -> str:
        directory = out / name
        directory.mkdir(parents=True, exist_ok=True)
        paths = []
        for relative, body in sources.items():
            path = directory / Path(relative).name
            path.write_text(body)
            paths.append(path)
        jar = directory / "tests.jar"
        subprocess.run(["java", "-Xmx768m", "-cp", str(deps / "*"),
                        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-jvm-target", "17",
                        "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", cp, "-d", str(jar),
                        *map(str, paths), str(adapters), *map(str, tests)], check=True)
        result = subprocess.run(["java", "-cp", str(jar) + os.pathsep + cp, "org.junit.runner.JUnitCore",
                                 *("com.lifecyclebot.engine." + c for c in classes)],
                                cwd=apk_dir / "app", text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        (directory / "result.log").write_text(result.stdout)
        print(f"{name}:\n{result.stdout}", flush=True)
        if expect_ok != (result.returncode == 0):
            raise RuntimeError(f"{name}: expected {'pass' if expect_ok else 'controlled failure'}")
        return result.stdout

    # Launch and ban owners need the post-9726 clock. Historical arms retain
    # the original scheduler inputs and the same seven-second failure check.
    launch = source_dir.parent / "network/MayhemMark9726.kt"
    actual = {**bodies, launch.name: launch.read_text()}
    manifest["source_sha256"][launch.name] = hashlib.sha256(launch.read_bytes()).hexdigest()
    compile_run("candidate", actual, [test_dir / (name + ".kt") for name in TESTS], TESTS, True)
    if reference:
        def prior(name: str) -> str:
            path = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/" + name
            return subprocess.check_output(["git", "show", f"{reference}:{path}"], cwd=repo, text=True)

        old_clock = prior("truth/HeardClock9075.kt")
        old_claims = prior("truth/FastLaneClaims9321.kt")
        old_bot = prior("BotService.kt")
        caller = old_bot.split("private fun fastLaneEvaluate7277(", 1)[1].split("private fun sealedEntryScore7688(", 1)[0]
        # Before9508 the predicate was inline. Rehome that exact expression so the same
        # test can call it; do not replace any clock, coroutine or claim implementation.
        expressions = re.findall(r"cooldownAfterPass = ([^,\n]+), onFinished =", caller)
        if len(expressions) != 1 or expressions[0] != "replayKey9302 == null":
            raise ValueError("Reference is not the expected pre9508 inline cooldown owner")
        expression = expressions[0].replace("replayKey9302 == null", "!replay")
        marker = "internal class FastLaneClaims9321 {"
        if old_claims.count(marker) != 1:
            raise ValueError("Expected one reference FastLaneClaims9321 class")
        old_claims = old_claims.replace(marker, marker + "\n    companion object {\n" +
            "        internal fun cooldownAfterPass9508(replay: Boolean, heardNudge: Boolean): Boolean = " +
            expression + "\n    }\n", 1)
        # Same test body, projected at the next @Test boundary because the new diagnostic
        # methods do not exist in the reference and are unrelated to this mechanism.
        full_test = (test_dir / "Aate9508HeardProgressTest.kt").read_text()
        start = full_test.index("    @Test fun aReturnedPreLanePassCanReachItsRealDecisionAtSevenSeconds()")
        end = full_test.index("    @Test fun onlyHeardNudgesAndExistingReplaysSkipTheGenericCooldown()", start)
        mechanism = out / "Aate9508HeardProgressMechanism.kt"
        mechanism.write_text(full_test[:end] + "}\n")
        arms = {
            "reference": (old_clock, old_claims),
            "claim_only": (bodies["truth/HeardClock9075.kt"], old_claims),
            "cooldown_only": (old_clock, bodies["truth/FastLaneClaims9321.kt"]),
        }
        control_results = {}
        for name, (clock, claims) in arms.items():
            arm = dict(bodies)
            arm["truth/HeardClock9075.kt"] = clock
            arm["truth/FastLaneClaims9321.kt"] = claims
            result = compile_run(name, arm, [mechanism], ["Aate9508HeardProgressTest"], False)
            if "Tests run: 1,  Failures: 1" not in result or "aReturnedPreLanePassCanReachItsRealDecisionAtSevenSeconds" not in result:
                raise RuntimeError(f"{name}: failure did not reproduce the expected mechanism assertion")
            control_results[name] = "expected mechanism failure"
        manifest["reference_clock_sha256"] = hashlib.sha256(old_clock.encode()).hexdigest()
        manifest["reference_inline_cooldown"] = expressions[0]
        manifest["mechanism_test_sha256"] = hashlib.sha256(full_test[start:end].encode()).hexdigest()
        manifest["controls"] = control_results
    (out / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", type=Path, default=Path(os.environ.get(
        "CORTEX_JVM_DEPENDENCIES", "/tmp/aate-cortex-jvm-dependencies-1.9.24")))
    parser.add_argument("--output-dir", type=Path)
    parser.add_argument("--reference-ref", help="Local git parent for controlled before/partial-repair replay")
    args = parser.parse_args()
    deps = args.deps_dir.resolve()
    for name in DEPENDENCIES + ["kotlin-compiler-embeddable-1.9.24.jar"]:
        if not (deps / name).is_file():
            raise SystemExit(f"Missing {name}; run dependency setup or pass --deps-dir")
    if args.output_dir:
        out = args.output_dir.resolve()
        out.mkdir(parents=True, exist_ok=True)
        run(SCRIPT_DIR.parent, deps, out, args.reference_ref)
    else:
        with tempfile.TemporaryDirectory(prefix="aate-heard-progress-9508-") as temporary:
            run(SCRIPT_DIR.parent, deps, Path(temporary), args.reference_ref)


if __name__ == "__main__":
    main()
