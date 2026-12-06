# 9312 — identify retained canonical completed trades truthfully

## Provenance and counterexample

The 9311 runtime run `47691890700`, artifact `16006033753` (`runtime-logcat-7762`),
tested commit `57a95189e5be843e3532d2ae3469486a2c0ef654`. Its archive SHA-256 is
`36857d24d78e0cc28b261591b3ffbdc4d94e585fad0c4b5c37ec7de00dc8b40d`.
The artifact's `device_checks_8418/report_before_restart.txt` reports 4,133
"Lifetime completed trades". `report_after_restart.txt` reports 4,070 under
the same label, while its historical journal section still reports 4,133 closes.
`log_after_restart.txt` independently records the journal restoring 4,133
per-position closes from 8,317 rows.

The runtime fixture begins with 4,096 synthetic closed positions represented by
8,192 economic events. The pre-restart report has 37 additional completed
positions and five partial exits. The 125 journal events beyond the seeded
history displace 62 complete seed pairs and the next seed BUY from the 8,192-event
canonical replay window. Replay skips a SELL whose BUY is absent; the restart log
records `CANONICAL_LOT_SELL_QUARANTINED_6470 reason=NO_MATCHING_BUY` for a seeded
position. The retained-close arithmetic matches the observed count:
`4,096 - 63 + 37 = 4,070`. These seeded historical rows are not new runtime fills.

## Owning correction

`CanonicalTradeCountAuthority6522.capture` counts the canonical authority's
currently retained CLOSED positions. `EconomicEventSchema6464` bounds the replay
window, and `CanonicalPositionAuthority6441.rebuildPaperFromEvents6486` rebuilds
paper positions from that window. Replay carry preserves financial aggregates;
it does not establish a lifetime completed-position count.

The snapshot field is now `retainedCanonicalCompletedTrades`, and the pipeline
report labels it **Retained canonical completed trades**. The obsolete lifetime
field is removed without an alias. The count expression remains `closed.size`;
money, quantities, journal totals and replay retention are unchanged. The old
caption quoted in `FinalizedBusConsumerBridge6465` describes historical evidence,
not a current report producer.

This corrects a scope claim in the report. It does not demonstrate a loss of
funds, alter the historical journal total, or establish an unbounded lifetime
authority. The wider A03 reporting-clarity audit remains open.

## Verification

The existing `V5_0_6522_canonical_quantity_terminal_counts_marks_and_snapshot_contract`
regression assertions use the renamed field and caption. No additional test or
parallel count representation is introduced. The existing method ran unchanged
from the updated test source in an isolated JUnit wrapper: **1/1 passed**. The
wrapper uses the real repository files; this is a source-contract check, not an
Android integration run. Whole-tree reference search found no remaining
`lifetimeCompletedTrades` property, and `git diff --check` passed. Exact-build
compilation and release validation remain part of the successor's normal gates.
