"""The publication guard must reject even a length-preserving substitution."""
import runpy
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch


class PublicationIdentity(unittest.TestCase):
    def test_real_source_and_three_mismatches(self):
        check = Path(__file__).resolve().parents[1] / "lifecycle_apk/ci/test_publication_integrity_9541.py"
        guard = runpy.run_path(str(check))
        verify = guard["main"]
        verify()
        original = guard["EXECUTOR"].read_bytes()
        with tempfile.TemporaryDirectory() as directory:
            copy = Path(directory) / "Executor.kt"
            with patch.dict(verify.__globals__, EXECUTOR=copy):
                for kind, body in (
                    ("truncated", original[:-1]),
                    ("appended", original + b" "),
                    ("same length and lines", b" " + original[1:] if original[:1] != b" " else b"!" + original[1:]),
                ):
                    with self.subTest(kind=kind):
                        copy.write_bytes(body)
                        with self.assertRaisesRegex(AssertionError, "published Executor differs"):
                            verify()


if __name__ == "__main__":
    unittest.main()
