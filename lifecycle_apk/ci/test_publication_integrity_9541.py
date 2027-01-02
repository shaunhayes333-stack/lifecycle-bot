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
# Refreshed V5.0.9730: a slice makes way for a stop, an outside build is simulated, a sale is built from file (R221, R224; +8558 bytes, +122 lines).
# Refreshed V5.0.9738: one monotonic clock covers every unsigned exit-quote fallback, queue and retry time included (+161 bytes, +3 lines).
# Private 9738 receipt comparison. Keep the original lot witness through confirmed projections.
# Private 9739 clock witness attached to partial callbacks only (+571 bytes, +7 lines).
# Private lock comparison. Bind the owner immediately and protect setup with the cleanup.
# 9741 preserves the two recovery predicates and extracts paper ledger validation.
# Refreshed V5.0.9742: a confirmed buy is booked on the receipt read since its confirmation; the older poll moved to landedArrival9742; a sale without a blockhash is offered again in 2 s (R230, R231; +2301 bytes, +27 lines).
# Private verifier ownership and single receipt reuse, byte-compared with independent patch application.
# Private ticket setup attribution and explicit paper source (+520 bytes, +7 lines).
# 9746 re-identifies an unnamed sale row. Reconstructed from 9745 plus this single 135-byte insertion.
# Verified post-bank remainder hook, reconstructed from b7063086 with a single 391-byte insertion.
# 9749 reapply the reviewed wallet, unsigned emergency and source-account edits to 9748.
# 9751 reapply the unsigned Jupiter post-proof guard, paper fill clock and local sell fallback budget to 9750.
# Refreshed V5.0.9773: a stop CoinExit9452 owns passes the launch window at both sell doors (R245; +392 bytes, +3 lines).
# 9780 replaces only the 6337 sale-side BUY correction with a signed opening fill check.
# 9781 moves paper recovery and lock credit into the applied partial post-state.
# 9784 adds only the two verified PAPER observations (+571 bytes, +10 lines).
# Refreshed V5.0.9821: the doctrine hold reads no pooled keep (R280; -30 bytes, -1 line).
# Refreshed V5.0.9839: an urgent pump sale pays at least its own coin's accounts' fee level (R297; +346 bytes, +3 lines).
# Refreshed V5.0.9840: one comment's rule number (R296 -> R297; +0 bytes).
# Refreshed V5.0.9842: the buy's own read stores a paired curve converted; paired build stops counted (R302; +1589 bytes, +18 lines).
# Refreshed 9865 for the reviewed exact full/partial paper quote changes in 9864; independently replayed both worker patches from 9863 and byte-compared the complete result.
# 9866 independent complete reconstruction from 9865 + reviewed candidate version and runner bank hunks + same post-commit report extraction.
# 9868 exact terminal caller guards independently applied to 9867, byte-for-byte verified.
# 9869: extract paper refusal logging and deliver both missing failure receipts. Reverse edits reproduce 9868 exactly.
# 9879. Nine sizing and advisory hunks replayed on 9878, full source byte compared.
# 9880. Six unsigned-entry edits applied independently to 5ec8e9b2b and reversed byte for byte.
# 9885. Entry-stop handoff, canonical cash-event ordering and unsigned fallback. Full forward and reverse comparisons against 9884.
# 9886. Guarded unsigned protective build rescue. Four hunks reconstructed forward and reversed against 9885.
# 9897. The paper quarter bank (PaperRunnerBank9864) removed from the partial door (R279; -440 bytes, -5 lines). Four hunks, reversed byte for byte against 9896.
# Refreshed V5.0.9947 for 9946's chase ticket floor on LaunchFacts8840.launchBaseSol9946 (R940; +57 bytes, +0 lines), its one Executor hunk read against ccd270296.
# Refreshed V5.0.9984 for 9983's curve buy slippage (R956): costPumpBuySlip8151's two returns read DecisionWindow9145.MAX_CURVE_BUY_SLIP_PCT_9983 (+43 bytes, +0 lines); the parent 6e37e0ffd..c54a5644e matched the old pin byte for byte.
# Refreshed V5.0.9986: R515, a live coin's sweep take deferred to its own and no take stamped at its buy (+410 bytes, +4 lines).
# Refreshed V5.0.10014: R418, the entry advisors' outside-provider holder and liquidity walks and the cascade-blind label with its 4595 / 6042 bypasses removed; holder and liquidity read from the coin's one record (-9095 bytes, -127 lines).
# Refreshed V5.0.10019: the impact-liquidity fallback reads PreTradeHardGate.liquidityRecord10014 instead of the provider walk, and a blank-id sell asks for canonical adoption (-6 bytes, -5 lines).
EXPECTED_BYTES = 2_252_995
EXPECTED_LINES = 33_933
EXPECTED_SHA256 = '55f4b23eb88c86d8a697c6db435e1877663282aa8c1728ad6b72299d8e6c13d4'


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
        b"LiveProfitLock9499.banked.confirm(reason, settled7835.canonicalSlice8527, partialCompletion8527.afterPosition)",
        b"HeldLotOwner9703.nameRow9746(ts)",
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
