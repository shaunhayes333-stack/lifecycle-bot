#!/usr/bin/env python3
"""Fail closed when publication truncates or substitutes the tested Executor source.

This protects source/release identity only.  It is not Android runtime, trading,
latency, heap or financial evidence.
"""
from hashlib import sha256
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
EXECUTOR = ROOT / "app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt"
# Refreshed V5.0.9706 for the V5.0.9703 rehydratePositionFromWallet change (a wallet-rebuilt sale names its own lot; +934 bytes, +10 lines).
EXPECTED_BYTES = 2_256_446
EXPECTED_LINES = 34_113
EXPECTED_SHA256 = '2fb6829a28f3077f040a69c3c7ba777aff726e6cadb1394c9e0f41e7b9ddd670'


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
