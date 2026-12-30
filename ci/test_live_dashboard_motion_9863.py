"""Transport retry must never masquerade as a complete dashboard frame."""
import os
from pathlib import Path
import struct
import subprocess
import tempfile
import unittest
from unittest.mock import call, patch
import live_dashboard_motion as m


class DashboardFrameTest(unittest.TestCase):
    box = (0, 0, 8, 8)
    frame = struct.pack("<III", 8, 8, 1) + bytes([0, 0, 123, 255]) * 64
    first = call("exec-out", "screencap", timeout=5)
    fallback = call("shell", "-T", "screencap", timeout=5)

    def setUp(self):
        m.TRANSIENT_SCREENSHOT_FAILURES.clear()
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.evidence = Path(temp.name) / "device_checks_8418" / "motion_screenshot_transients.log"
        for mock in (patch.dict(os.environ, {"GITHUB_WORKSPACE": temp.name}), patch.object(m.time, "sleep")):
            mock.start()
            self.addCleanup(mock.stop)

    def test_complete_payload_required(self):
        self.assertTrue(m.raw_orbit_pixels(self.frame, self.box))
        with self.assertRaises(ValueError):
            m.raw_orbit_pixels(self.frame[:32], self.box)
        with patch.object(m, "adb", return_value=self.frame[:32]) as adb:
            with self.assertRaises(RuntimeError) as failed:
                m.orbit_pixels(self.box)
            self.assertIsInstance(failed.exception.__cause__, ValueError)
            self.assertEqual([self.first, self.fallback, self.fallback], adb.call_args_list)
            self.assertEqual(3, len(self.evidence.read_text().splitlines()))

    def test_partial_raw_frame_and_exit_255_use_another_transport_and_retain_errors(self):
        # Reproduce the 9886 short payload, then a transport failure and a fresh complete frame.
        frame = struct.pack("<IIII", 320, 640, 1, 0) + bytes([0, 0, 123, 255]) * (320 * 640)
        box = (179, 187, 237, 245)
        failure = subprocess.CalledProcessError(255, ["adb", "shell", "-T", "screencap"], stderr=b"transport lost")
        with patch.object(m, "adb", side_effect=[frame[:66576], failure, frame]) as adb:
            self.assertEqual(m.raw_orbit_pixels(frame, box), m.orbit_pixels(box))
            self.assertEqual([self.first, self.fallback, self.fallback], adb.call_args_list)
        evidence = self.evidence.read_text()
        self.assertIn("exec-out ValueError", evidence)
        self.assertIn("header -752624", evidence)
        self.assertIn("shell -T CalledProcessError", evidence)
        self.assertIn("255", evidence)
        self.assertIn("transport lost", evidence)

    def test_motion_requires_five_complete_frames_and_two_changes(self):
        bright = struct.pack("<III", 8, 8, 1) + bytes([0, 0, 200, 255]) * 64
        for last, moves in ((bright, True), (self.frame, False)):
            # One transition before the final sample. A second complete change is required to pass.
            samples = [b"", self.frame[:32], bright, self.frame, self.frame, self.frame, last]
            with (
                patch.object(m, "adb", side_effect=samples) as adb,
                patch.object(m, "hierarchy", return_value={"ok": True}),
                patch.object(m, "running_ring", return_value=self.box),
                patch("builtins.print"),
            ):
                if moves:
                    m.check_motion()
                else:
                    with self.assertRaisesRegex(RuntimeError, "No repeatable motion"):
                        m.check_motion()
                self.assertEqual([self.first, self.fallback] + [self.first] * 4, adb.call_args_list[1:])


if __name__ == "__main__":
    unittest.main()
