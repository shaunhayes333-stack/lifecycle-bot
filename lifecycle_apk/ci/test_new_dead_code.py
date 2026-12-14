import io
import importlib.util
from pathlib import Path
import subprocess
import unittest
from contextlib import redirect_stdout
from unittest import mock

_SPEC = importlib.util.spec_from_file_location(
    "aate_new_dead_code",
    Path(__file__).with_name("new_dead_code.py"),
)
new_dead_code = importlib.util.module_from_spec(_SPEC)
_SPEC.loader.exec_module(new_dead_code)


class NewDeadCodeDiffIntegrityTest(unittest.TestCase):
    def test_valid_utf8_diff_retains_declaration_scan(self):
        diff = (
            b"+++ b/lifecycle_apk/app/src/main/kotlin/example/Sample.kt\n"
            b"+public fun wired9535() = Unit\n"
        )
        completed = subprocess.CompletedProcess([], 0, stdout=diff, stderr=b"")
        with mock.patch.object(new_dead_code.subprocess, "run", return_value=completed):
            declarations, state = new_dead_code.changed_files_and_decls("HEAD~1")
        self.assertEqual("ok", state)
        self.assertEqual(
            [("lifecycle_apk/app/src/main/kotlin/example/Sample.kt", "wired9535")],
            declarations,
        )

    def test_non_utf8_source_diff_fails_closed(self):
        completed = subprocess.CompletedProcess([], 0, stdout=b"+++ b/BotService.kt\n+\xdb", stderr=b"")
        with mock.patch.object(new_dead_code.subprocess, "run", return_value=completed):
            declarations, state = new_dead_code.changed_files_and_decls("HEAD~1")
        self.assertEqual([], declarations)
        self.assertEqual("invalid_utf8", state)

    def test_unavailable_base_remains_distinct_from_corruption(self):
        error = subprocess.CalledProcessError(128, ["git", "diff"])
        with mock.patch.object(new_dead_code.subprocess, "run", side_effect=error):
            declarations, state = new_dead_code.changed_files_and_decls("missing")
        self.assertEqual([], declarations)
        self.assertEqual("unavailable", state)

    def test_main_rejects_corrupt_diff(self):
        output = io.StringIO()
        with mock.patch.object(new_dead_code, "changed_files_and_decls", return_value=([], "invalid_utf8")):
            with redirect_stdout(output):
                result = new_dead_code.main()
        self.assertEqual(1, result)
        self.assertIn("source or transfer corruption", output.getvalue())


if __name__ == "__main__":
    unittest.main()
