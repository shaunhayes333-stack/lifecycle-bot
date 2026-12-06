#!/usr/bin/env python3
"""Collector control-flow tests; these do not claim an emulator trace was captured."""
import contextlib
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import runtime_cpu_profile9306 as profile
import live_dashboard_motion as motion


# Minimal command grammar from run 47671735326's saved Android 30 am_help.txt.
# The real command printed the full help and returned 255 (onHelp then -1).
HELP = """Activity manager (activity) commands:
  profile start [--user <USER_ID> current]
          [--sampling INTERVAL | --streaming] <PROCESS> <FILE>
  profile stop [--user <USER_ID> current] <PROCESS>
  dumpheap [--user <USER_ID> current] <PROCESS> <FILE>
"""
TRACE = b"*version\n3\ndata-file-overflow=false\n*threads\n*methods\n*end\nSLOW"


def process(age=240.0, pid=123, ticks=1000):
    return {"pid": pid, "process_start_ticks": ticks, "device_uptime_seconds": age + 10,
            "process_uptime_seconds": age, "host_utc": "controlled"}


class FakeRecorder:
    def __init__(self, output, config):
        self.output = output
        self.config = config
        self.commands = []

    def adb(self, name, *args, timeout=15):
        self.commands.append({"name": name, "args": ["adb", *args]})
        if name in self.config.get("timeouts", ()):
            raise subprocess.TimeoutExpired(["adb", *args], timeout)
        defaults = {"am_help": HELP, "clock_ticks": "100\n",
                    "trace_size": str(len(self.config.get("trace", TRACE)))}
        stdout = self.config.get(name, defaults.get(name, ""))
        if name == "trace_pull":
            Path(args[-1]).write_bytes(self.config.get("trace", TRACE))
        return subprocess.CompletedProcess(["adb", *args], self.config.get(name + "_rc", 0), stdout, "")

    def process(self, name, hz):
        self.commands.append({"name": name, "hz": hz})
        return dict(self.config.get(name, process()))


class CpuProfile9306Test(unittest.TestCase):
    def collect(self, config=None, sleep_error=None):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        output = Path(temporary.name)
        self.sleeps = []

        def sleep(seconds):
            self.sleeps.append(seconds)
            if sleep_error:
                raise sleep_error

        with patch.object(profile, "production_identity", return_value={"equivalent_source": True}), \
             patch.object(profile.time, "sleep", side_effect=sleep), contextlib.redirect_stdout(io.StringIO()):
            meta = profile.collect(output, output, lambda path: FakeRecorder(path, config or {}))
        self.assertEqual(meta["status"], json.loads((output / "metadata.json").read_text())["status"])
        return output, meta

    def test_help_and_process_uptime_use_advertised_syntax_and_real_tick_scale(self):
        self.assertTrue(profile.profile_supported(HELP))
        self.assertFalse(profile.profile_supported("profile start <PROCESS> <FILE>\nprofile stop <PROCESS>"))
        self.assertFalse(profile.profile_supported("start --sampling INTERVAL\n"))
        fields = ["S"] + ["0"] * 18 + ["12345"] + ["0"] * 5
        stat = "123 (app name (with) parentheses) " + " ".join(fields)
        self.assertEqual(12345, profile.process_start_ticks(stat))
        self.assertAlmostEqual(76.55, profile.process_age(stat, "200.0 100.0", 100))
        with self.assertRaises(ValueError):
            profile.process_age(stat, "200.0 100.0", 0)
        recorder = profile.Recorder(Path("unused"))
        replies = [subprocess.CompletedProcess([], 0, value, "") for value in ("123", stat, "200.0 100.0")]
        with patch.object(recorder, "adb", side_effect=replies) as adb:
            observed = recorder.process("probe", 100)
        self.assertAlmostEqual(76.55, observed["process_uptime_seconds"])
        self.assertEqual(("probe_stat", "shell", "run-as", profile.PACKAGE, "cat", "/proc/123/stat"), adb.call_args_list[1].args)

    def test_one_sample_stops_before_metadata_pull_and_removes_only_its_file(self):
        output, meta = self.collect()
        self.assertEqual("CAPTURED", meta["status"])
        self.assertEqual([30], self.sleeps)
        names = [c["name"] for c in meta["commands"]]
        self.assertLess(names.index("profile_start"), names.index("profile_stop"))
        self.assertLess(names.index("profile_stop"), names.index("after_profile"))
        self.assertLess(names.index("after_profile"), names.index("trace_pull"))
        start = next(c for c in meta["commands"] if c["name"] == "profile_start")
        self.assertEqual(["adb", "shell", "am", "profile", "start", "--sampling", "20000", "123"], start["args"][:-1])
        self.assertEqual(["adb", "shell", "rm", "-f", start["args"][-1]], meta["commands"][-1]["args"])
        self.assertEqual("100", str(meta["device_clock_ticks_per_second"]))
        self.assertTrue(meta["same_process"])
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertTrue(profile.verify(output))

    def test_warmup_never_exceeds_sixty_seconds_and_reports_young_scope(self):
        _, meta = self.collect({"initial": process(60), "after_warmup": process(120)})
        self.assertEqual([60, 30], self.sleeps)
        self.assertEqual(60, meta["warmup_seconds"])
        self.assertTrue(meta["younger_than_three_minutes"])
        self.assertEqual("CAPTURED", meta["status"])

    def test_warmup_to_three_minutes_does_not_restart_the_process(self):
        _, meta = self.collect({"initial": process(150), "after_warmup": process(180)})
        self.assertEqual([30, 30], self.sleeps)
        self.assertFalse(meta["younger_than_three_minutes"])
        self.assertEqual("CAPTURED", meta["status"])

    def test_unsupported_help_never_profiles_or_uses_an_alternative(self):
        _, meta = self.collect({"am_help": "profile start <PROCESS> <FILE>\nprofile stop <PROCESS>"})
        self.assertEqual("UNSUPPORTED", meta["status"])
        self.assertEqual(["am_help"], [c["name"] for c in meta["commands"]])
        self.assertEqual([], self.sleeps)

    def test_android_help_exit_255_requires_the_advertised_sampling_command(self):
        _, meta = self.collect({"am_help_rc": 255})
        self.assertEqual("CAPTURED", meta["status"])
        self.assertEqual(1, sum(c["name"] == "profile_start" for c in meta["commands"]))
        _, unsupported = self.collect({"am_help_rc": 255, "am_help": "Permission denied"})
        self.assertEqual("UNSUPPORTED", unsupported["status"])
        self.assertEqual(["am_help"], [c["name"] for c in unsupported["commands"]])

    def test_other_help_status_and_nonzero_profile_results_remain_failures(self):
        _, meta = self.collect({"am_help_rc": 1})
        self.assertEqual("HELP_QUERY_FAILED", meta["status"])
        self.assertEqual(["am_help"], [c["name"] for c in meta["commands"]])
        for command in ("profile_start", "profile_stop"):
            with self.subTest(command=command):
                _, refused = self.collect({command + "_rc": 255})
                self.assertEqual("NOT_CAPTURED", refused["status"])

    def test_unknown_clock_scale_is_not_assumed(self):
        _, meta = self.collect({"clock_ticks": "getconf: unavailable", "clock_ticks_rc": 127})
        self.assertEqual("NOT_CAPTURED", meta["status"])
        self.assertIn("CLK_TCK unavailable", meta["error"])
        self.assertNotIn("profile_start", [c["name"] for c in meta["commands"]])

    def test_known_start_refusal_does_not_stop_an_unowned_profiler(self):
        _, meta = self.collect({"profile_start": "Error: process is not debuggable"})
        self.assertEqual("NOT_CAPTURED", meta["status"])
        self.assertNotIn("profile_stop", [c["name"] for c in meta["commands"]])
        self.assertEqual([], self.sleeps)

    def test_ambiguous_start_timeout_attempts_stop_and_cleanup(self):
        _, meta = self.collect({"timeouts": ("profile_start",)})
        self.assertEqual("NOT_CAPTURED", meta["status"])
        self.assertIn("profile_stop", [c["name"] for c in meta["commands"]])
        self.assertEqual("trace_cleanup", meta["commands"][-1]["name"])

    def test_interrupted_sample_still_stops_and_retains_failure_metadata(self):
        _, meta = self.collect(sleep_error=KeyboardInterrupt())
        self.assertEqual("NOT_CAPTURED", meta["status"])
        self.assertIn("KeyboardInterrupt", meta["error"])
        self.assertIn("profile_stop", [c["name"] for c in meta["commands"]])
        self.assertEqual("trace_cleanup", meta["commands"][-1]["name"])

    def test_reused_pid_or_replaced_process_cannot_be_a_valid_capture(self):
        for changed in (process(pid=456), process(ticks=2000)):
            with self.subTest(changed=changed):
                _, meta = self.collect({"after_profile": changed})
                self.assertEqual("NOT_CAPTURED", meta["status"])
                self.assertFalse(meta["same_process"])
                self.assertNotIn("trace_pull", [c["name"] for c in meta["commands"]])

    def test_trace_pull_is_bounded_and_stop_error_is_not_a_success(self):
        _, meta = self.collect({"trace_size": str(profile.MAX_TRACE_BYTES + 1)})
        self.assertEqual("NOT_CAPTURED", meta["status"])
        self.assertNotIn("trace_pull", [c["name"] for c in meta["commands"]])
        _, meta = self.collect({"profile_stop": "Error: PROFILE FAILED"})
        self.assertEqual("NOT_CAPTURED", meta["status"])
        self.assertIn("stop_error", meta)

    def test_overflow_is_explicit_and_verify_rejects_altered_bytes(self):
        output, meta = self.collect({"trace": TRACE.replace(b"overflow=false", b"overflow=true")})
        self.assertEqual("CAPTURED", meta["status"])
        self.assertTrue(meta["trace"]["overflow_reported"])
        (output / "cpu.trace").write_bytes(b"changed")
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertFalse(profile.verify(output))

    def test_device_hook_preserves_exact_original_bytes_and_its_live_process_boundary(self):
        root = Path(__file__).resolve().parents[1]
        script = (root / profile.DEVICE_SCRIPT).read_bytes()
        identity = profile.device_script_identity(script)
        self.assertEqual(profile.DEVICE_SCRIPT_BASE_SHA256, identity["without_exact_hook_sha256"])
        self.assertNotEqual(identity["actual_sha256"], identity["base_sha256"])
        hook = profile.DEVICE_PROFILE_HOOK.encode()
        for changed in (script.replace(hook, b""), script + hook,
                        hook + script.replace(hook, b""), script.replace(b"record heap_map", b"record changed_heap")):
            with self.assertRaises(RuntimeError):
                profile.device_script_identity(changed)

    def test_actual_device_tail_keeps_dashboard_checks_after_capture_even_when_capture_fails(self):
        root = Path(__file__).resolve().parents[1]
        script = (root / profile.DEVICE_SCRIPT).read_text()
        tail = script[script.index(profile.DEVICE_PROFILE_HOOK):]
        prelude = '''set -euo pipefail
FAILED=0
record() {
    printf '%s:%s\\n' "$1" "$2" >> "$CALLS"
    if [ "$2" != "PASS" ]; then FAILED=1; fi
}
python3() {
    case "$1" in
        */runtime_cpu_profile9306.py)
            printf 'profile\\n' >> "$CALLS"
            return "$PROFILE_EXIT" ;;
        */live_dashboard_motion.py)
            printf 'motion\\n' >> "$CALLS"
            return "$MOTION_EXIT" ;;
        *) return 99 ;;
    esac
}
'''
        cases = (("1", profile.BRANCH, 0, 0, True), ("1", profile.BRANCH, 1, 0, True),
                 ("1", profile.BRANCH, 0, 1, True), ("0", profile.BRANCH, 0, 0, False),
                 ("1", "main", 0, 0, False))
        for flag, branch, profile_exit, motion_exit, collects in cases:
            with self.subTest(flag=flag, branch=branch, profile_exit=profile_exit, motion_exit=motion_exit), tempfile.TemporaryDirectory() as temp:
                calls, results = Path(temp) / "calls", Path(temp) / "results"
                results.write_text("")
                env = dict(os.environ, WS=str(root), CALLS=str(calls), RESULTS=str(results),
                           AATE_CPU_PROFILE_9306=flag, GITHUB_REF_NAME=branch,
                           PROFILE_EXIT=str(profile_exit), MOTION_EXIT=str(motion_exit))
                ran = subprocess.run(["bash", "-c", prelude + tail], env=env, text=True, capture_output=True, timeout=5)
                self.assertEqual(motion_exit, ran.returncode, ran.stderr)
                self.assertEqual((["profile"] if collects else []) + ["motion", "live_dashboard_motion:" + ("FAIL" if motion_exit else "PASS")], calls.read_text().splitlines())

    def test_dashboard_original_finally_stops_its_process_and_restores_config(self):
        original = b'<map><boolean name="paper_mode" value="true"/><boolean name="auto_trade" value="true"/></map>'
        for fail in (False, True):
            with self.subTest(fail=fail):
                events, writes = [], []
                def adb(*args, data=None):
                    if args == ("shell", "getprop", "ro.kernel.qemu"): return b"1"
                    if args[:3] == ("shell", "settings", "get"): return b"0"
                    if args[:2] == ("exec-out", "run-as"): return original
                    if args[:3] == ("shell", "am", "force-stop"): events.append("stop")
                    if args[:3] == ("shell", "-T", "run-as"): writes.append(data)
                    return b""
                def check_motion():
                    events.append("motion")
                    if fail: raise RuntimeError("controlled dashboard failure")
                with patch.dict(os.environ, {"GITHUB_ACTIONS": "true"}), patch.object(motion, "adb", side_effect=adb), patch.object(motion, "check_motion", side_effect=check_motion):
                    if fail:
                        with self.assertRaisesRegex(RuntimeError, "controlled dashboard failure"):
                            motion.main()
                    else:
                        motion.main()
                self.assertEqual(["stop", "motion", "stop"], events)
                self.assertEqual(original, writes[-1])
                self.assertNotEqual(original, writes[0])

    def test_collector_main_requires_both_its_branch_and_explicit_flag(self):
        for branch, flag, allowed in ((profile.BRANCH, "1", True), (profile.BRANCH, "0", False), ("main", "1", False)):
            with self.subTest(branch=branch, flag=flag), patch.dict(os.environ, {"GITHUB_REF_NAME": branch, "AATE_CPU_PROFILE_9306": flag}), patch.object(sys, "argv", ["collector", "collect", "unused"]), patch.object(profile, "collect", return_value={"status": "CAPTURED"}) as collect, contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(0, profile.main())
                self.assertEqual(1 if allowed else 0, collect.call_count)


if __name__ == "__main__":
    unittest.main()
