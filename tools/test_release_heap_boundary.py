"""Run the exact release shell block with inert Gradle and no signing material."""
import os
from pathlib import Path
import subprocess
import tempfile
import textwrap
import unittest


class ReleaseHeapBoundary(unittest.TestCase):
    def run_build(self, fail):
        workflow = (Path(__file__).resolve().parents[1] / ".github/workflows/build.yml").read_text()
        end = workflow.index("          python3 ci/build_gate_summary.py")
        start = workflow.rindex("          set -o pipefail", 0, end)
        script = textwrap.dedent(workflow[start:end])
        with tempfile.TemporaryDirectory() as tmp:
            stub = Path(tmp, "gradlew")
            stub.write_text('#!/bin/bash\necho "$*" >> calls\necho "task $1"\n[ "$FAIL" != "$1" ]\n')
            stub.chmod(0o700)
            script = script.replace("/tmp/gradle_build.log", "output")
            result = subprocess.run(["bash", "-e", "-c", script], cwd=tmp, capture_output=True,
                                    env=dict(os.environ, FAIL=fail, AATE_BUILD_NUMBER="123", AATE_VERSION_NAME="5.0.123"))
            calls = Path(tmp, "calls").read_text().splitlines()
            for call in calls:
                self.assertEqual(call.split()[1:], ["--no-daemon", "--stacktrace", "-PbuildNumber=123", "-PaateVersionName=5.0.123"])
            return result.returncode, [call.split()[0] for call in calls], Path(tmp, "output").read_text()

    def test_new_process_still_assembles_the_entire_release(self):
        rc, calls, log = self.run_build("")
        self.assertEqual(0, rc)
        self.assertEqual([":app:minifyReleaseWithR8", "assembleRelease"], calls)
        self.assertEqual(["task " + c for c in calls], log.splitlines())

    def test_failed_minification_stops_packaging(self):
        rc, calls, _ = self.run_build(":app:minifyReleaseWithR8")
        self.assertNotEqual(0, rc)
        self.assertEqual([":app:minifyReleaseWithR8"], calls)

    def test_failed_packaging_fails_the_step(self):
        rc, calls, _ = self.run_build("assembleRelease")
        self.assertNotEqual(0, rc)
        self.assertEqual("assembleRelease", calls[-1])


if __name__ == "__main__":
    unittest.main()
