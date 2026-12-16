#!/usr/bin/env python3
"""Fail closed when publication truncates or substitutes the tested Executor source.

This protects source/release identity only.  It is not Android runtime, trading,
latency, heap or financial evidence.
"""
from hashlib import sha256
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
EXECUTOR = ROOT / "app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt"
EXPECTED_BYTES = 2240329
EXPECTED_LINES = 33900
EXPECTED_SHA256 = 'e5a019c313a35495454f9c0c9897c262814ad1cd589ee7a9455f34de064859a4'


def main() -> None:
    raw = EXECUTOR.read_bytes()
    actual = (len(raw), raw.count(b"\n"), sha256(raw).hexdigest())
    expected = (EXPECTED_BYTES, EXPECTED_LINES, EXPECTED_SHA256)
    if actual != expected:
        raise AssertionError(
            "published Executor differs from the complete tested source: "
            f"bytes={actual[0]}/{EXPECTED_BYTES} lines={actual[1]}/{EXPECTED_LINES} "
            f"sha256={actual[2]}/{EXPECTED_SHA256}"
        )
    for marker in (
        b"private fun rejectPartial9539(",
        b"private fun requestPartialSellWithDelivery8527(",
        b"private fun Double.fmtPct()",
        b"PAPER_BUY_QUOTE_ACCEPTED_9545",
        b"PAPER_SELL_PRICE_RECEIPT_9545",
    ):
        if marker not in raw:
            raise AssertionError(f"published Executor lost required marker {marker!r}")
    print(
        "publicationIntegrity9541 "
        f"bytes={actual[0]} lines={actual[1]} sha256={actual[2]} exact"
    )


if __name__ == "__main__":
    main()
