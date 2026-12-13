# 5.0.9473  |  Entry identity, exit credit and cold storage

## N226

The close stamp and learning callback previously used a mint key. A new entry could replace the previous position's pending vector before its final receipt arrived. Calibration recomputed the probability with whatever weights were present at delivery. A missing vector could also count as post-commit credit.

Each identified sell attempt now records the full mint, mode, position ID, lane, entry time, attempt clock, six legacy features and the lane forecast available at that attempt. Canonical delivery must match the same position at or after the forecast. Missing, duplicate or unmatched forecasts receive no credit. A keyed event cannot consume the mint-only compatibility path. A clock tie requires the normal producer-before-delivery ordering. Pending attempts are bounded at 512. An eviction or restart can leave a close unmatched.

The existing 6009 vector remains clipped. Its importer accepts the historical untagged 6009 format and its matching tag. The new signed economic vector records uncapped current and peak percentage points only when the position owner supplies the corresponding verified SOL-on-cost mark and comparison scope. The economic vector is isolated from 6009 training and inference. Inspect permanent EXIT_FORECAST_9473 events alongside the canonical ledger, including partials. Terminal percentage alone cannot establish whole-position profit. A separate economic head still needs comparable full-position outcomes and a held-out per-mint comparison before promotion.

## N203, N204, 9433 and 9434

Between fits, LaunchAge9073 can store its training arrays as lossless 256-row pages. Live scoring keeps its original fitted policy. The TSV format and sample cap are unchanged. Compression is skipped when memory headroom is insufficient or the representation grows. The duplicate guard keeps the mint when a row cutoff splits a launch. The permanent store remains independent of this memory representation.

A host stress fixture with 40,000 synthetic rows and 26 features round-tripped all 1,120,000 double bit patterns, flags, timestamps, ages and mint references. Page bytes were 3,654,024 excluding reference and object overhead. This fixture measures the codec only. Check packedRows9473, packedBytes9473, peak heap while expanding, allocation stalls and blocking GC in installed operation. Other stores remain in scope.
