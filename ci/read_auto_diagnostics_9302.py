#!/usr/bin/env python3
"""Read bounded AATE diagnostic captures. Credentials come only from explicit environment configuration.

Local:  python3 ci/read_auto_diagnostics_9302.py --input capture.jsonl.gz
Remote: AATE_DIAGNOSTICS_TURSO_URL=https://your-private-db.turso.io \
        AATE_DIAGNOSTICS_TURSO_READ_TOKEN=<read-only-token> \
        python3 ci/read_auto_diagnostics_9302.py --remote --instance <id> --output-dir <directory>

No embedded/default credentials are read or decoded. Remote operations are SELECT-only.
"""
from __future__ import annotations

import argparse
import base64
import gzip
import io
import json
import os
from pathlib import Path
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import zlib

MAX_PLAIN_BYTES = 384 * 1024
MAX_COMPRESSED_BYTES = MAX_PLAIN_BYTES + 4096
MAX_RESPONSE_BYTES = 16 * 1024 * 1024
TABLE = "operator_diagnostic_snapshots_9302"
SNAPSHOT_NAME = re.compile(r"aate_auto_diagnostics_[0-9]+\.jsonl\.gz\Z")


def configured_origin(raw: str) -> str:
    if raw.startswith("libsql://"):
        raw = "https://" + raw[len("libsql://"):]
    parsed = urllib.parse.urlsplit(raw.strip())
    if (parsed.scheme != "https" or not parsed.hostname or parsed.username is not None
            or parsed.password is not None or parsed.query or parsed.fragment
            or parsed.path not in ("", "/") or parsed.port not in (None, 443)):
        raise ValueError("The diagnostic reader requires a plain HTTPS database origin")
    return "https://" + parsed.hostname.lower()


def decode_capture(data: bytes) -> tuple[list[dict], dict]:
    if len(data) > MAX_COMPRESSED_BYTES:
        raise ValueError("Capture exceeds its compressed byte bound")
    with gzip.GzipFile(fileobj=io.BytesIO(data)) as stream:
        plain = stream.read(MAX_PLAIN_BYTES + 1)
    if len(plain) > MAX_PLAIN_BYTES:
        raise ValueError("Capture exceeds its expanded byte bound")
    if not plain.endswith(b"\n"):
        raise ValueError("Capture is incomplete")
    rows = [json.loads(line) for line in plain.splitlines()]
    if not rows or any(not isinstance(row, dict) for row in rows):
        raise ValueError("Capture contains an invalid row")
    header, footer = rows[0], rows[-1]
    if header.get("kind") != "capture" or header.get("schema") != 9302 or footer.get("kind") != "capture_end":
        raise ValueError("Capture schema or completion receipt is missing")
    if footer.get("rows") != len(rows) - 1:
        raise ValueError("Capture completion row count differs from its contents")
    waiting_rows = sum(row.get("kind") == "waiting_undecided" for row in rows)
    if "waitingRowsWritten" in footer and footer["waitingRowsWritten"] != waiting_rows:
        raise ValueError("Waiting-row completion receipt differs from its contents")
    waiting_snapshot = next((row for row in rows if row.get("kind") == "waiting_snapshot"), None)
    waiting_summary = None if waiting_snapshot is None else {
        key: waiting_snapshot.get(key) for key in (
            "scope", "sampleStartedAtMs", "sampleEndedAtMs", "rowLimit", "scanLimit",
            "openSizeBeforeApprox", "openSizeAfterApprox", "inspected", "waitingPastTargetInInspected",
            "changedBeforeIdentityCheck", "rowsSelected", "stopReason", "selectionOrder",
            "completeOpenCensus", "uninspectedEntriesPossible", "iteratorStoppedEarly", "nudgeMarkerMeaning")
    }
    return rows, {
        "capturedAtMs": header.get("capturedAtMs"), "build": header.get("build"),
        "processId": header.get("processId"), "deviceInstanceId": header.get("deviceInstanceId"),
        "captureSessionStartedAtMs": header.get("captureSessionStartedAtMs"),
        "scope": header.get("scope"), "rows": len(rows), "plainBytes": len(plain),
        "timeBudgetReached": footer.get("timeBudgetReached"),
        "omittedForByteLimit": footer.get("omittedForByteLimit"),
        "waitingCaptureAvailable": waiting_snapshot is not None,
        "waitingSnapshot": waiting_summary, "waitingUndecidedRows": waiting_rows,
        "waitingRowsAvailableInSample": footer.get("waitingRowsAvailableInSample"),
        "waitingTradingEligibility": "NOT_ASSESSED",
        "profitVerified": False,
    }


def load_capture(file: Path) -> bytes:
    if file.stat().st_size > MAX_COMPRESSED_BYTES:
        raise ValueError("Capture file exceeds the compressed byte bound")
    return file.read_bytes()


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, new_url):
        raise ValueError("Refusing to redirect a credentialed diagnostic request")


def query_remote(sql: str, args: list, *, environ=None, opener=None) -> list[dict]:
    settings = os.environ if environ is None else environ
    origin = configured_origin(settings.get("AATE_DIAGNOSTICS_TURSO_URL", ""))
    token = settings.get("AATE_DIAGNOSTICS_TURSO_READ_TOKEN", "")
    if not token or "\n" in token or "\r" in token:
        raise ValueError("Explicit AATE_DIAGNOSTICS_TURSO_READ_TOKEN is required")
    if not sql.startswith("SELECT "):
        raise ValueError("The diagnostic reader permits SELECT only")
    typed = [{"type": "integer", "value": str(value)} if isinstance(value, int)
             else {"type": "text", "value": str(value)} for value in args]
    payload = {"requests": [{"type": "execute", "stmt": {"sql": sql, "args": typed, "want_rows": True}}, {"type": "close"}]}
    request = urllib.request.Request(origin + "/v2/pipeline", data=json.dumps(payload).encode(),
        headers={"Content-Type": "application/json", "Authorization": "Bearer " + token}, method="POST")
    client = opener or urllib.request.build_opener(NoRedirect())
    with client.open(request, timeout=15) as response:
        body = response.read(MAX_RESPONSE_BYTES + 1)
    if len(body) > MAX_RESPONSE_BYTES:
        raise ValueError("Remote result exceeded the byte bound; use a smaller limit")
    results = json.loads(body).get("results", [])
    if not results:
        raise ValueError("Database returned no query receipt")
    result = results[0]
    if result.get("type") != "ok" or result.get("response", {}).get("type") != "execute":
        # The server's free text may contain SQL/connection details; do not echo it.
        raise ValueError("Database refused the diagnostic SELECT; check read permission and table availability")
    statement = result.get("response", {}).get("result", {})
    columns = [column["name"] for column in statement.get("cols", [])]
    return [{key: cell.get("value") for key, cell in zip(columns, row)} for row in statement.get("rows", [])]


def save_remote_rows(rows: list[dict], destination: Path, expected_instance: str) -> list[dict]:
    destination.mkdir(parents=True, exist_ok=True)
    receipts = []
    for row in rows:
        name = row.get("snapshot_id", "")
        if not SNAPSHOT_NAME.fullmatch(name) or row.get("instance_id") != expected_instance:
            raise ValueError("Unexpected diagnostic identity")
        if row.get("encoding") != "gzip+base64+jsonl":
            raise ValueError("Unsupported diagnostic encoding")
        encoded = row.get("payload", "")
        if len(encoded) > 4 * ((MAX_COMPRESSED_BYTES + 2) // 3):
            raise ValueError("Encoded capture exceeds the byte bound")
        data = base64.b64decode(encoded, validate=True)
        _, receipt = decode_capture(data)
        if (str(receipt["capturedAtMs"]) != str(row.get("captured_ms"))
                or receipt["build"] != row.get("build")
                or receipt["deviceInstanceId"] != expected_instance):
            raise ValueError("Remote metadata differs from the captured evidence")
        file = destination / name
        if file.exists():
            if load_capture(file) != data:
                raise ValueError("Existing capture with the same identity has different bytes")
        else:
            temporary = file.with_suffix(file.suffix + ".tmp")
            temporary.write_bytes(data)
            temporary.replace(file)
        receipts.append({"file": str(file.resolve()), **receipt})
    return receipts


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, nargs="+")
    parser.add_argument("--remote", action="store_true")
    parser.add_argument("--list-instances", action="store_true")
    parser.add_argument("--instance")
    parser.add_argument("--since-ms", type=int, default=int(time.time() * 1000) - 24 * 60 * 60 * 1000)
    parser.add_argument("--limit", type=int, default=24)
    parser.add_argument("--output-dir", type=Path)
    args = parser.parse_args(argv)
    if bool(args.input) == bool(args.remote):
        parser.error("Choose either --input or --remote")
    if args.input:
        result = [{"file": str(file.resolve()), **decode_capture(load_capture(file))[1]} for file in args.input]
    elif args.list_instances:
        result = query_remote(f"SELECT instance_id,MAX(captured_ms) AS latest_capture_ms FROM {TABLE} GROUP BY instance_id LIMIT 64", [])
    else:
        if not args.instance or args.output_dir is None or not 1 <= args.limit <= 24 or args.since_ms < 0:
            parser.error("Remote reads need --instance, --output-dir, nonnegative --since-ms and --limit from 1 to 24")
        rows = query_remote(f"SELECT instance_id,snapshot_id,captured_ms,build,encoding,payload FROM {TABLE} "
                            "WHERE instance_id=? AND captured_ms>=? ORDER BY captured_ms,snapshot_id LIMIT ?",
                            [args.instance, args.since_ms, args.limit])
        result = save_remote_rows(rows, args.output_dir, args.instance)
    print(json.dumps({"captures": result, "interpretation": "Bounded samples; reconcile each position and its partials before claiming realized profit."}, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except urllib.error.HTTPError as error:
        print(f"Diagnostic reader HTTP failure ({error.code}); no credentials printed", file=sys.stderr)
        raise SystemExit(1)
    except (ValueError, OSError, KeyError, TypeError, EOFError, zlib.error) as error:
        print(f"Diagnostic reader failed: {type(error).__name__}; verify configuration, capture schema and permissions", file=sys.stderr)
        raise SystemExit(1)
