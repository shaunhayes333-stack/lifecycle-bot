"""Transport retry must never masquerade as a complete dashboard frame."""
import os
import struct
import tempfile
import unittest
from unittest.mock import patch
import live_dashboard_motion as m

class DashboardFrameTest(unittest.TestCase):
    def test_complete_payload_required(self):
        frame = struct.pack("<III", 8, 8, 1) + bytes([0, 0, 123, 255])*64
        box=(0,0,8,8)
        self.assertTrue(m.raw_orbit_pixels(frame,box))
        with self.assertRaises(ValueError): m.raw_orbit_pixels(frame[:32],box)
        with tempfile.TemporaryDirectory() as td, patch.dict(os.environ,{"GITHUB_WORKSPACE":td}), patch.object(m.time,"sleep"):
            with patch.object(m,"adb",side_effect=[frame[:32],frame]):
                self.assertEqual(m.raw_orbit_pixels(frame,box),m.orbit_pixels(box))
            with patch.object(m,"adb",return_value=frame[:32]) as adb:
                with self.assertRaises(RuntimeError): m.orbit_pixels(box)
                self.assertEqual(3,adb.call_count)

if __name__ == "__main__":
    unittest.main()
