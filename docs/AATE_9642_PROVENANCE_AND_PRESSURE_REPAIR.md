# AATE 5.0.9642 — provenance and pressure repair

## Named baseline and disposition

Baseline is exact main `daae10cd3d184874dff42e0b162366e822559066` (5.0.9641). Its Android build, 6,498-test required suite, 13,886-test complete suite, signer/security checks, upgrade, runtime dependency and release gate passed. The phone result did not: strict original-heard decisions were 289/598 (48.3%) under ten seconds versus 270/522 (51.7%) on 9640; CREATE p50/p90 was 97.1/483.0 seconds versus 88.3/469.8; GC blocked 31% of runtime and allocation was 2,582 MB/min. There were zero LIVE fills, automatic LIVE exits or reconciled LIVE outcomes. This document treats 9641 as the mechanical baseline and an operationally rejected candidate.

## Reproducible defects

1. `FinalDecisionGate` labels specialist desk conviction as `pWin`/`moonshotP`, assigns fixed numeric effects to every gate boolean and pools desk multipliers up to 1.25 after the canonical size resolver. `ExecutableOpenGate` can synthesize 0.65/0.35 probability from the FDG allow boolean. Those values flow through the decision fabric into learner context even though no realized outcome calibrated them. In the full 9641 pre-restart log there are 1,150 `AATE_POLICY` envelopes: 1,002 BUY and 148 BLOCK; 789 carry a non-null `pWin`, while the same window contains no LIVE realized outcome population that could calibrate it.
2. 9641 launched 55 hydration-driven full passes without checking the original unresolved heard clock. The longest retained hydration wake held 13.587 seconds. A late provider answer is still valid state for the ordinary supervisor, but expedited work started after the strict deadline cannot satisfy the owner's under-ten-second acceptance and adds load to the same saturated process.
3. `canonicalExitTokenSnapshot6512()` runs in multiple sub-second exit/stop/floor paths and copied `status.tokens.values.associateBy` on every call. That allocates the entire discovery/watchlist universe to look up only canonical protective inventory. 9641 had 70 PAPER open positions and adverse allocation/GC evidence. The exact byte share of this call is not isolated, so the change is an allocation-complexity repair, not a measured memory-recovery claim.

## Combined change

- Preserve specialist identity for exact terminal credit but leave uncalibrated `pWin`, expected PnL, moonshot probability and gate effect absent/neutral. Keep all named gate outcomes and final BUY/BLOCK action.
- Refuse specialist desk size uplift after canonical resolution. Existing conservative reduction remains bounded to the prior 0.65 floor; this cannot raise exposure or any limit.
- An advanced hydration answer may request expedited full evaluation only while its original unresolved heard clock is still inside the ten-second deadline. Late/no-clock answers remain stored and the ordinary supervisor can read them; no evidence is discarded and no gate is bypassed.
- Snapshot only `status.tokens[canonicalMint]` entries under the existing lock. Canonical position authority, quantity, basis, mark, stop, floor and receipt logic are unchanged.

## Causal predictions and acceptance

| Outcome | Prediction | Required evidence | Current status |
|---|---|---|---|
| Discovery | No late hydration wake consumes fast-lane capacity; accepted price remains available to normal scheduling. | Full mint/source episodes, advanced/late/no-clock counts, first decision and last refusal. | Unproven until phone capture. |
| Qualified/FDG/buys | Removing fabricated probabilities changes learner inputs, not gate verdicts. No desk can enlarge resolved size. | Per-candidate owner, setup, contributors, FDG seal, ticket and exact confirmed receipt; chronological winners, losers and missed runners. | Software boundary test only; no outcome join yet. |
| Decision/buy delay | Expedited hydration work starts only before the original ten-second deadline. | Passed/late/never/pending denominator and all stage clocks; zero exceptions hidden. | Baseline failed; successor unknown. |
| Processing/GC | Canonical exit snapshot allocation scales with protective inventory instead of all discovery rows. | Same-device calls, bytes/jobs, allocation MB/min, GC blocked time, PSS, heap, saturation and lost identities. | Complexity proven; device effect unknown. |
| Profit capture | Exit authority is unchanged and should receive more process capacity, but this is not a floor/stop change. | Exact automatic lot from fresh executable quote through peak/floor/trigger/send/land/applied receipt, with manual sales separate. | No LIVE 9641 population; open. |
| Net equity | No direct claim. Cleaner learning and lower hot-path allocation are prerequisites only. | Independently reconciled LIVE cash, costs, partials, marked open risk, external flows, frequency, losses and drawdown; 25–200% and >200% buckets. | Wholly unproven. |

## Regression and rollback conditions

Reject the build if any production protection is weakened, any size or exposure can increase relative to the sealed canonical result, a comparable mint/stage disappears, accepted hydration evidence is discarded, late work is hidden rather than counted, canonical exit projection changes, Android XML fails, signer/upgrade/runtime/release identity is incomplete, or device allocation/timing worsens without measured causal benefit. A green build cannot close financial, runner, latency or receipt evidence.

The four 9493 cost conflicts, including 2X2Nitaj, remain open because the mint/receipt is absent from the 9641 report. No hindsight runner peak, PAPER result, simulation or successful build is counted as achievement.
