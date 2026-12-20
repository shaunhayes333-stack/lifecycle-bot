import importlib.util
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock


MODULE_PATH = Path(__file__).with_name("live_dashboard_motion.py")
SPEC = importlib.util.spec_from_file_location("live_dashboard_motion", MODULE_PATH)
motion = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(motion)


class LiveDashboardMotionEvidenceTest(unittest.TestCase):
    def setUp(self):
        motion.TRANSIENT_HIERARCHY_FAILURES.clear()
        self.temp = tempfile.TemporaryDirectory()
        self.env = mock.patch.dict(os.environ, {"GITHUB_WORKSPACE": self.temp.name})
        self.env.start()

    def tearDown(self):
        self.env.stop()
        self.temp.cleanup()

    def test_adb_captures_stderr_instead_of_leaking_it_into_a_later_pass(self):
        completed = subprocess.CompletedProcess(["adb"], 0, stdout=b"ok", stderr=b"old error")
        with mock.patch.object(subprocess, "run", return_value=completed) as run:
            self.assertEqual(b"ok", motion.adb("shell", "true"))
        self.assertIs(subprocess.PIPE, run.call_args.kwargs["stderr"])

    def test_failed_hierarchy_attempt_is_counted_and_retained_outside_pass_detail(self):
        failure = subprocess.CalledProcessError(1, ["adb"], stderr=b"ERROR: null root node returned")
        with mock.patch.object(motion, "adb", side_effect=[b"", failure]):
            self.assertEqual({}, motion.hierarchy())
        self.assertEqual(1, len(motion.TRANSIENT_HIERARCHY_FAILURES))
        evidence = Path(self.temp.name) / "device_checks_8418" / "motion_hierarchy_transients.log"
        self.assertIn("null root node returned", evidence.read_text())


if __name__ == "__main__":
    unittest.main()
