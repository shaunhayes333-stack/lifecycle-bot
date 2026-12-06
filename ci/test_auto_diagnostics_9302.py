#!/usr/bin/env python3
import base64
import gzip
import json
from pathlib import Path
import tempfile
import unittest

import read_auto_diagnostics_9302 as reader


def capture(extra=None):
    rows = [{"kind": "capture", "schema": 9302, "capturedAtMs": 123, "build": "5.0.9302",
             "deviceInstanceId": "device-a", "scope": "BOUNDED_SAMPLE_NOT_COMPLETE_SESSION_OR_LIFETIME"}]
    if extra:
        rows.extend(extra if isinstance(extra, list) else [extra])
    rows.append({"kind": "capture_end", "rows": len(rows), "omittedForByteLimit": 0, "timeBudgetReached": False})
    return gzip.compress(("\n".join(json.dumps(row) for row in rows) + "\n").encode())


class DiagnosticReaderTest(unittest.TestCase):
    def test_waiting_rows_keep_identity_and_partial_scope_without_becoming_decisions(self):
        mint = "AbCdEFghJKmNPQrSTuvWXyz123456789abcdefghpump"
        rows, receipt = reader.decode_capture(capture([
            {"kind": "waiting_snapshot", "scope": "CURRENT_PROCESS_WEAK_NON_ATOMIC_SAMPLE",
             "sampleStartedAtMs": 8000, "sampleEndedAtMs": 8002, "rowLimit": 1, "scanLimit": 20000,
             "openSizeBeforeApprox": 500, "openSizeAfterApprox": 499, "inspected": 1,
             "waitingPastTargetInInspected": 1, "rowsSelected": 1, "stopReason": "ROW_LIMIT",
             "selectionOrder": "CONCURRENT_MAP_ITERATION_PREFIX_NOT_OLDEST", "completeOpenCensus": False,
             "uninspectedEntriesPossible": True, "iteratorStoppedEarly": True,
             "nudgeMarkerMeaning": "MARKED_ATTEMPT_NOT_CALLBACK_OR_DECISION_COMPLETION"},
            {"kind": "waiting_undecided", "mint": mint, "heardAtMs": 1000, "firstHeardSource": "PRINT",
             "ageAtSampleStartMs": 7000, "sampleStartedAtMs": 8000, "nudgeMarkerPresent": True,
             "mode": None, "lane": None, "setup": None, "candidateVersion": None}]))
        self.assertEqual(mint, rows[2]["mint"])
        self.assertEqual(1000, rows[2]["heardAtMs"])
        self.assertNotIn("decisionAtMs", rows[2])
        self.assertIsNone(rows[2]["lane"])
        self.assertEqual(1, receipt["waitingUndecidedRows"])
        self.assertTrue(receipt["waitingCaptureAvailable"])
        self.assertEqual(500, receipt["waitingSnapshot"]["openSizeBeforeApprox"])
        self.assertFalse(receipt["waitingSnapshot"]["completeOpenCensus"])
        self.assertEqual("ROW_LIMIT", receipt["waitingSnapshot"]["stopReason"])
        self.assertEqual("NOT_ASSESSED", receipt["waitingTradingEligibility"])
        self.assertFalse(receipt["profitVerified"])

    def test_waiting_rows_with_a_wrong_completion_count_are_rejected(self):
        data = capture({"kind": "waiting_undecided", "mint": "AbC", "heardAtMs": 1000})
        rows = [json.loads(line) for line in gzip.decompress(data).splitlines()]
        rows[-1]["waitingRowsWritten"] = 0
        with self.assertRaisesRegex(ValueError, "Waiting-row completion"):
            reader.decode_capture(gzip.compress(("\n".join(json.dumps(row) for row in rows) + "\n").encode()))

    def test_preserves_case_and_partial_receipt_identity(self):
        rows, receipt = reader.decode_capture(capture({"kind": "journal_row", "mint": "AbC", "positionId": "p1",
            "economicEventId": "e1", "side": "PARTIAL_SELL", "proofState": "LIVE_BROADCAST"}))
        self.assertEqual(rows[1]["mint"], "AbC")
        self.assertEqual(rows[1]["proofState"], "LIVE_BROADCAST")
        self.assertFalse(receipt["waitingCaptureAvailable"])
        self.assertIsNone(receipt["waitingSnapshot"])
        self.assertFalse(receipt["profitVerified"])

    def test_rejects_incomplete_or_oversized_captures(self):
        with self.assertRaises(ValueError):
            reader.decode_capture(gzip.compress(b'{"kind":"capture","schema":9302}\n'))
        with self.assertRaises(ValueError):
            reader.decode_capture(gzip.compress(b"x" * (reader.MAX_PLAIN_BYTES + 1)))

    def test_rejects_credentialed_or_redirectable_origins(self):
        self.assertEqual(reader.configured_origin("libsql://example.turso.io"), "https://example.turso.io")
        for url in ("http://example.turso.io", "https://user:pass@example.turso.io", "https://example.turso.io/path",
                    "https://example.turso.io?secret=x", "https://example.turso.io:444", ""):
            with self.subTest(url=url), self.assertRaises(ValueError):
                reader.configured_origin(url)
        with self.assertRaises(ValueError):
            reader.NoRedirect().redirect_request(None, None, 302, "Moved", {}, "https://other.invalid")

    def test_remote_config_is_explicit_and_queries_are_read_only(self):
        with self.assertRaises(ValueError):
            reader.query_remote("SELECT 1", [], environ={})
        with self.assertRaises(ValueError):
            reader.query_remote("DELETE FROM anything", [], environ={
                "AATE_DIAGNOSTICS_TURSO_URL": "https://example.turso.io",
                "AATE_DIAGNOSTICS_TURSO_READ_TOKEN": "test-token"})

    def test_download_checks_identity_and_never_overwrites_different_evidence(self):
        data = capture()
        row = {"instance_id": "device-a", "snapshot_id": "aate_auto_diagnostics_123.jsonl.gz", "captured_ms": "123",
               "build": "5.0.9302", "encoding": "gzip+base64+jsonl", "payload": base64.b64encode(data).decode()}
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory)
            self.assertEqual(len(reader.save_remote_rows([row], output, "device-a")), 1)
            self.assertEqual(len(reader.save_remote_rows([row], output, "device-a")), 1)
            with self.assertRaises(ValueError):
                reader.save_remote_rows([{**row, "captured_ms": "999"}], output, "device-a")
            with self.assertRaises(ValueError):
                reader.save_remote_rows([{**row, "snapshot_id": "../escape.jsonl.gz"}], output, "device-a")
            with self.assertRaises(ValueError):
                reader.save_remote_rows([row], output, "device-b")
            (output / row["snapshot_id"]).write_bytes(b"different evidence")
            with self.assertRaises(ValueError):
                reader.save_remote_rows([row], output, "device-a")


if __name__ == "__main__":
    unittest.main()
