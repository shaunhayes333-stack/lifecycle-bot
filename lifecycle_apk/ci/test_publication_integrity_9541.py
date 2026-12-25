#!/usr/bin/env python3
"""Fail closed when publication truncates or substitutes the tested Executor source.

This protects source/release identity only.  It is not Android runtime, trading,
latency, heap or financial evidence.
"""
from hashlib import sha256
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
EXECUTOR = ROOT / "app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt"
# Refreshed V5.0.9708 for the observeOnlyLiveEntry change (a dropped sealed ticket is filed under its drop; +314 bytes, +2 lines).
# Refreshed V5.0.9722 for the leftover-row retirement and the unbacked sale's wait (LeftoverHold9722; +3672 bytes, +46 lines).
# Refreshed V5.0.9727: stops and profit locks sell on the recorded amount without a proof wait; an unlanded sale is re-sent (P0-04; +1441 bytes, +0 lines).
# Refreshed V5.0.9730: a slice makes way for a stop, an outside build is simulated, a sale is built from file (R221, R224; +1957 bytes, +15 lines).
EXPECTED_BYTES = 2_263_830
EXPECTED_LINES = 34_176
EXPECTED_SHA256 = 'b5b43b6e46d4bb134732e0f72dd6291765450f99d19755d655d4978ae99b53bd'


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
