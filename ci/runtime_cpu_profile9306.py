#!/usr/bin/env python3
"""One CI-only ART sample after heap-map, before dashboard motion. Never drives the app."""
from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import math
import os
from pathlib import Path
import re
import subprocess
import time

BASE_SHA = "f141fb48e91a007eaad1c4fe04ed587ebb0ee1d8"
BRANCH = "diagnostics/9306-cpu-profile"
PACKAGE = "com.lifecyclebot.aate"
SAMPLE_US = 20_000
CAPTURE_SECONDS = 30
MIN_UPTIME_SECONDS = 180
MAX_WARMUP_SECONDS = 60
MAX_TRACE_BYTES = 64 * 1024 * 1024
EXPECTED_TREES = {
    "lifecycle_apk": "fa84c5e8637c2a075dc3106f51080d458ba19d74",
    "lifecycle_apk/app/src/main": "f7da4123d7e074dd12cc989dfaba6301e9c6a5cb",
    "AATE_VERSION": "3f9efb317836617b8d130a4ec3c52242f3ba33c4",
}
UNCHANGED_CHECKS = {
    "ci/runtime-test.sh": "e1b0e4089dfd7fa98c1bcc049f1e13d58a55fab9c07a2670d441928f18b41bab",
    "ci/runtime_evidence.py": "fd09d1344fcbb681b28b0626f388409f8bb0f69f39a519f39a2a036ca2caee65",
    "ci/runtime_device_checks_8418.py": "8b7636f5c0202f1206cce4c52626ea3cfd78c3e00e04e16249a9139c12530c07",
}
DEVICE_SCRIPT = "ci/runtime_device_checks_8418.sh"
DEVICE_SCRIPT_BASE_SHA256 = "59c0594cad5287084d5f0fd61f85958f19cf03f4340a001ef7d255cc8ea82ed4"
DEVICE_PROFILE_HOOK = '''
# BEGIN isolated 9306 CPU diagnostic hook
if [ "${AATE_CPU_PROFILE_9306:-0}" = "1" ] && [ "${GITHUB_REF_NAME:-}" = "diagnostics/9306-cpu-profile" ]; then
    python3 "$WS/ci/runtime_cpu_profile9306.py" collect "$WS/cpu_profile_9306" || true
fi
# END isolated 9306 CPU diagnostic hook
'''
AOSP_HELP = "https://android.googlesource.com/platform/prebuilts/fullsdk/sources/android-30/+/refs/heads/androidx-activity-release/com/android/server/am/ActivityManagerShellCommand.java"


def utc() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec="milliseconds")


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def profile_supported(help_text: str) -> bool:
    match = re.search(r"(?ms)^\s*profile\s+(?:start|\[start\|stop\]).*?(?=^\s*(?:profile stop|dumpheap)\b|\Z)", help_text)
    return match is not None and "--sampling" in match.group(0)


def process_start_ticks(stat: str) -> int:
    # comm can contain spaces and parentheses. The suffix starts at field 3; starttime is field 22.
    suffix = stat.rsplit(")", 1)[1].split()
    value = int(suffix[19])
    if value < 0:
        raise ValueError("negative process start ticks")
    return value


def process_age(stat: str, uptime: str, ticks_per_second: int) -> float:
    if ticks_per_second <= 0:
        raise ValueError("invalid device CLK_TCK")
    seconds = float(uptime.split()[0]) - process_start_ticks(stat) / ticks_per_second
    if not math.isfinite(seconds) or seconds < 0:
        raise ValueError("invalid process age")
    return seconds


def device_script_identity(script: bytes) -> dict:
    hook = DEVICE_PROFILE_HOOK.encode("utf-8")
    if script.count(hook) != 1:
        raise RuntimeError("expected exactly one diagnostic device-script hook")
    before, after = script.split(hook, 1)
    if not before.endswith(b'echo "::endgroup::"\n') or not after.startswith(
            b'\nif motion=$(python3 "$WS/ci/live_dashboard_motion.py" 2>&1); then\n'):
        raise RuntimeError("diagnostic hook is not immediately after heap_map and before dashboard cleanup")
    original_hash = hashlib.sha256(before + after).hexdigest()
    if original_hash != DEVICE_SCRIPT_BASE_SHA256:
        raise RuntimeError("removing the exact hook does not reconstruct the unchanged f141 device checks")
    return {"path": DEVICE_SCRIPT, "actual_sha256": hashlib.sha256(script).hexdigest(),
            "without_exact_hook_sha256": original_hash, "base_sha256": DEVICE_SCRIPT_BASE_SHA256,
            "hook_sha256": hashlib.sha256(hook).hexdigest(), "base_checks_byte_equal": True,
            "placement": "AFTER_HEAP_MAP_BEFORE_LIVE_DASHBOARD_MOTION"}


def production_identity(root: Path) -> dict:
    actual = {}
    for path, expected in EXPECTED_TREES.items():
        value = subprocess.check_output(["git", "rev-parse", f"HEAD:{path}"], cwd=root, text=True, timeout=10).strip()
        if value != expected:
            raise RuntimeError(f"production source differs: {path}")
        actual[path] = value
    subprocess.run(["git", "diff", "--exit-code", "HEAD", "--", "lifecycle_apk", "AATE_VERSION"],
                   cwd=root, check=True, capture_output=True, timeout=10)
    checks = {path: sha256(root / path) for path in UNCHANGED_CHECKS}
    if checks != UNCHANGED_CHECKS:
        raise RuntimeError("an existing runtime/check script differs from the production base")
    device_script = device_script_identity((root / DEVICE_SCRIPT).read_bytes())
    apks = [{"path": str(path.relative_to(root)), "bytes": path.stat().st_size, "sha256": sha256(path)}
            for path in sorted((root / "lifecycle_apk/app/build/outputs/apk/debug").glob("*.apk"))]
    return {"base_sha": BASE_SHA, "build_sha": os.environ.get("GITHUB_SHA", "local"),
            "production_trees": actual, "unchanged_checks_sha256": checks,
            "diagnostic_device_script": device_script, "debug_apks": apks,
            "equivalent_source": True,
            "scope": "Existing seeded debug runtime; BuildConfig.GIT_SHA identifies this diagnostic commit, not the base commit."}


class Recorder:
    def __init__(self, output: Path):
        self.output = output
        self.commands: list[dict] = []

    def adb(self, name: str, *args: str, timeout: int = 15) -> subprocess.CompletedProcess:
        command = ["adb", *args]
        record = {"name": name, "args": command, "started_utc": utc()}
        self.commands.append(record)
        try:
            result = subprocess.run(command, text=True, capture_output=True, timeout=timeout)
            record["returncode"] = result.returncode
            (self.output / f"{name}.txt").write_text((result.stdout + result.stderr)[:131_072])
            return result
        except subprocess.TimeoutExpired:
            record["timeout_seconds"] = timeout
            raise
        finally:
            record["ended_utc"] = utc()

    def process(self, name: str, hz: int | None) -> dict:
        pid_result = self.adb(f"{name}_pid", "shell", "pidof", PACKAGE)
        text = pid_result.stdout.strip()
        if pid_result.returncode or not re.fullmatch(r"[0-9]+", text):
            raise RuntimeError(f"expected one existing app process, got {text!r}")
        # Use this existing debug app's UID for its own proc record; do not retry
        # with broader privileges if Android refuses that intended identity.
        stat_result = self.adb(f"{name}_stat", "shell", "run-as", PACKAGE, "cat", f"/proc/{text}/stat")
        up_result = self.adb(f"{name}_uptime", "shell", "cat", "/proc/uptime")
        value = {"pid": int(text), "host_utc": utc(), "process_start_ticks": None,
                 "device_uptime_seconds": None, "process_uptime_seconds": None}
        if stat_result.returncode == 0:
            value["process_start_ticks"] = process_start_ticks(stat_result.stdout)
        if up_result.returncode == 0:
            value["device_uptime_seconds"] = float(up_result.stdout.split()[0])
        if hz and stat_result.returncode == 0 and up_result.returncode == 0:
            value["process_uptime_seconds"] = process_age(stat_result.stdout, up_result.stdout, hz)
        return value


def same_process(before: dict, after: dict) -> bool:
    return (before["pid"] == after["pid"] and before["process_start_ticks"] is not None
            and before["process_start_ticks"] == after["process_start_ticks"])


def command_refused(result: subprocess.CompletedProcess) -> bool:
    return bool(result.returncode or re.search(
        r"error:|exception|profile failed|not profileable|not debuggable",
        result.stdout + result.stderr, re.I))


def collect(output: Path, root: Path, recorder_type=Recorder) -> dict:
    output.mkdir(parents=True, exist_ok=True)
    recorder = recorder_type(output)
    meta = {"schema": 9306, "status": "NOT_CAPTURED", "requested_seconds": CAPTURE_SECONDS,
            "sampling_interval_microseconds": SAMPLE_US, "max_warmup_seconds": MAX_WARMUP_SECONDS,
            "minimum_desired_process_uptime_seconds": MIN_UPTIME_SECONDS, "started_utc": utc(),
            "scope": "After smoke/restart/heap-map checks, before the separate dashboard mode test and its force-stop cleanup; one existing process; no restart or trading action.",
            "help_source": AOSP_HELP, "commands": recorder.commands}
    started = False
    ambiguous_start = False
    pid = None
    remote = None
    start_mono = None
    try:
        meta["source"] = production_identity(root)
        help_result = recorder.adb("am_help", "shell", "am", "help")
        # Android 30's BasicShellCommandHandler prints help and returns -1
        # (ADB exit 255). That documented help status is not a profiler failure.
        # Only this help query allows it; profile start/stop remain strict.
        if help_result.returncode not in (0, 255):
            meta["status"] = "HELP_QUERY_FAILED"
            raise RuntimeError(f"am help failed with exit {help_result.returncode}; sampling support unverified")
        if not profile_supported(help_result.stdout + help_result.stderr):
            meta["status"] = "UNSUPPORTED"
            raise RuntimeError("actual emulator am help does not advertise sampling profile support; no workaround attempted")
        hz_result = recorder.adb("clock_ticks", "shell", "getconf", "CLK_TCK")
        hz_text = hz_result.stdout.strip()
        hz = int(hz_text) if hz_result.returncode == 0 and hz_text.isdigit() and int(hz_text) > 0 else None
        meta["device_clock_ticks_per_second"] = hz
        if hz is None:
            raise RuntimeError("device CLK_TCK unavailable; no assumed process-uptime scale used")
        first = recorder.process("initial", hz)
        meta["initial_process"] = first
        before = first
        age = first["process_uptime_seconds"]
        warmup = min(MAX_WARMUP_SECONDS, max(0.0, MIN_UPTIME_SECONDS - age)) if age is not None else 0.0
        meta["warmup_seconds"] = warmup
        if warmup:
            print(f"CPU diagnostic: waiting {warmup:.1f}s; process age is {age:.1f}s", flush=True)
            time.sleep(warmup)
            before = recorder.process("after_warmup", hz)
            if not same_process(first, before):
                raise RuntimeError("process changed during bounded warmup; no replacement process profiled")
        if before["process_start_ticks"] is None:
            raise RuntimeError("process start identity unavailable; refusing an unidentified sample")
        meta["profile_process_before"] = before
        meta["younger_than_three_minutes"] = (before["process_uptime_seconds"] is None
                                              or before["process_uptime_seconds"] < MIN_UPTIME_SECONDS)
        pid = str(before["pid"])
        remote = f"/data/local/tmp/aate_cpu_9306_{pid}_{time.time_ns()}.trace"
        meta["remote_trace"] = remote
        meta["profile_start_requested_utc"] = utc()
        ambiguous_start = True
        start_result = recorder.adb("profile_start", "shell", "am", "profile", "start", "--sampling", str(SAMPLE_US), pid, remote)
        ambiguous_start = False
        if command_refused(start_result):
            raise RuntimeError("am profile start refused or failed; no alternate mechanism attempted")
        started = True
        start_mono = time.monotonic()
        meta["profile_start_ack_utc"] = utc()
        print(f"CPU diagnostic: sampling existing pid {pid} for {CAPTURE_SECONDS}s at {SAMPLE_US}us", flush=True)
        time.sleep(CAPTURE_SECONDS)
    except BaseException as error:
        meta["error"] = f"{type(error).__name__}: {error}"
    finally:
        # The profile is stopped before metadata reads/pull, even after a capture exception.
        if pid and (started or ambiguous_start):
            meta["profile_stop_requested_utc"] = utc()
            if start_mono is not None:
                meta["host_seconds_after_start_ack"] = time.monotonic() - start_mono
            try:
                stop_result = recorder.adb("profile_stop", "shell", "am", "profile", "stop", pid)
                meta["stop_returncode"] = stop_result.returncode
                if command_refused(stop_result):
                    meta["stop_error"] = "am profile stop refused or failed"
            except BaseException as error:
                meta["stop_error"] = f"{type(error).__name__}: {error}"
        try:
            if started:
                after = recorder.process("after_profile", meta.get("device_clock_ticks_per_second"))
                meta["profile_process_after"] = after
                meta["same_process"] = same_process(meta["profile_process_before"], after)
                if not meta["same_process"]:
                    raise RuntimeError("PID/start identity changed during sample; trace is not a same-process observation")
                size_result = recorder.adb("trace_size", "shell", "stat", "-c", "%s", remote)
                size_text = size_result.stdout.strip()
                if size_result.returncode or not size_text.isdigit() or not 0 < int(size_text) <= MAX_TRACE_BYTES:
                    raise RuntimeError(f"trace size missing, empty or above {MAX_TRACE_BYTES} bytes: {size_text!r}")
                trace = output / "cpu.trace"
                pull = recorder.adb("trace_pull", "pull", remote, str(trace), timeout=30)
                if pull.returncode or not trace.is_file() or trace.stat().st_size != int(size_text):
                    raise RuntimeError("trace pull failed or byte count differs")
                with trace.open("rb") as stream:
                    header = stream.read(8192)
                meta["trace"] = {"file": trace.name, "bytes": trace.stat().st_size, "sha256": sha256(trace),
                                 "header_prefix_hex": header[:16].hex(), "overflow_reported": b"data-file-overflow=true" in header}
                if "error" not in meta and meta.get("stop_returncode") == 0 and "stop_error" not in meta:
                    meta["status"] = "CAPTURED"
        except BaseException as error:
            meta["trace_error"] = f"{type(error).__name__}: {error}"
        finally:
            if remote and (started or ambiguous_start):
                try:
                    recorder.adb("trace_cleanup", "shell", "rm", "-f", remote)
                except BaseException as error:
                    meta["cleanup_error"] = f"{type(error).__name__}: {error}"
            meta["ended_utc"] = utc()
            (output / "metadata.json").write_text(json.dumps(meta, indent=2) + "\n")
    return meta


def verify(output: Path) -> bool:
    path = output / "metadata.json"
    if not path.is_file():
        print("CPU diagnostic did not run; no metadata.json")
        return False
    meta = json.loads(path.read_text())
    print(json.dumps({k: meta.get(k) for k in ("status", "error", "trace_error", "stop_error", "younger_than_three_minutes", "trace")}, indent=2))
    trace = output / "cpu.trace"
    return (meta.get("status") == "CAPTURED" and meta.get("same_process") is True
            and trace.is_file() and sha256(trace) == meta.get("trace", {}).get("sha256"))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("collect", "verify"))
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    if args.mode == "verify":
        return 0 if verify(args.output) else 1
    if os.environ.get("GITHUB_REF_NAME") != BRANCH or os.environ.get("AATE_CPU_PROFILE_9306") != "1":
        print("CPU diagnostic skipped without its isolated branch and explicit profile flag")
        return 0
    meta = collect(args.output, Path(os.environ.get("GITHUB_WORKSPACE", ".")))
    print(f"CPU diagnostic status: {meta['status']}")
    return 0 if meta["status"] == "CAPTURED" else 1


if __name__ == "__main__":
    raise SystemExit(main())
