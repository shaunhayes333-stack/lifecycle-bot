# 9468 timing and outcome audit

Base 7ff598aa0. The source changes concern setup evidence and runner validation. They do not establish an improvement to live returns.

## Two concrete historical reversals

The 9174 bank's files/edge_research_8877.jsonl has 197,102 rows. Among one-hour rows for the eight lanes with holds up to one hour, excluding empty, NA, UNKNOWN, NO_SETUP, NO_TRIGGER and NONE setups, 1,260 have both numeric net fields and a basis9286=1 exit with pathBasis9308 present. In 208 the endpoint was nonpositive and the modeled exit positive. In 74 the opposite held. These counts include repeated observations, before current eligibility checks. They do not count trades or unique tokens. None of the 13,022 bundled seed rows contains laneExit9077.

| Mint and setup | Decision ms | Later modeled result | Later endpoint |
|---|---:|---|---:|
| H1XoHZ7MT7dDYKHfcjhzsBSAvRDsve4Pck5qcn3Wpump PROJECT_SNIPER MICRO_CAP_IGNITION | 1796611954270 | SL at 1796612157270, -92.59% | +63.9657% |
| 5AyEx62AEhu1MKwVwmuYkQ5y69eE8UerFUuVy3Cspump TREASURY LAUNCH_CONTINUATION | 1796577845663 | TP at 1796577883601, +12.13% | -95.0317% |

Only the setup and then-current features belong to the decision. Both returns are future observations. There is no matched position, fill or partial sequence in these rows. The stop gap matters. Assuming the nominal stop price would invent a better outcome.

## Changes and limitations

- SetupBand uses the design's recording horizon before the separate LanePocket endpoint filter. The existing modeledNet9290 reader requires current design, basis, cost and path evidence. A missing managed result is counted as unknown. Non-design lanes retain declared endpoint research. Losing seed-only evidence can change both preferences and refusals. Compare each changed selection on fresh tape before attributing improvement.
- Each lane/setup/mint now contributes once per available marginal cap, liquidity, age or mode band. The additional 65,536 long masks cost 512 KiB plus a bounded mode map. Membership still uses 64-bit fingerprints with residual collision risk. At 49,152 distinct identities unseen identities are counted as capacity misses instead of clearing prior votes. Monitor capacityMiss9468 and unknownOutcome9468. Marginal bands are not joint matching.
- Runner receipt V2 uses the first retained bar closing strictly after observation, requires a subsequent bar, and shares its entry across forward, lag and SELF. A delayed receipt at 36s on the restart test enters at 41s rather than 21s, changing -53% to -3%. OHLC order and liquidity remain unknown. Existing fixed three-point modeled cost is not wallet economics. Prior comparisons must be repeated. Old preferences remain separate. The prior shipped record is a temporary fallback until 60 new grades. Paired and lag books warm independently.
- Whole-mint day validation uses exact inputs and timely training rows. Promotion requires the existing complete comparison plus higher modeled win rate, mean and equal-stake sum against nonempty shipped selections, without fewer picks, 25 through 200% wins or above-200% wins. Against zero shipped selections no win rate exists. Model exceptions invalidate the comparison. This does not ensure live fill volume. Training still clips targets and retained windows need not span a week.
- Host JVM checks are focused projections with Android dependencies isolated. Full release, runtime, upgrade, forward memory and volume, signed after-cost SOL, win rate and expected value remain open. Keep N209, N215 and the separate N225 migration on the rolling register.

## 9469 disposition after out-of-sample check

**Do not promote the 9468 setup policy.** The setup changes above are now test-only in SetupBandReplay9468. Both production SetupBand9342 and LanePocket8934 match 7ff598aa0. This removes the added memory cost from the app and preserves the existing decisions, including the unresolved endpoint bias. Hunter receipt and validation changes remain separate and require their own acceptance.

A focused Kotlin projection of the lane outcome reader on the 9174 bank recovered 2,144 named-setup modeled rows. It applied the current horizon, path, cost, design, quality and observation checks and conservatively excluded extreme claims requiring external proof. Of 1,240 paired readings, 268 across 122 mints changed sign relative to endpoint grading. The prior raw 282 count used numeric fields before the reader checks. No wallet outcomes are inferred.

A diagnostic split assigned mints by earliest retained decision. The last 30% of mint identities were held out starting at 1796680000154 ms. Training used rows with nominal horizon end strictly before the cutoff. The archive does not establish actual publication times for every label. A Python reconstruction of the marginal setup rules compared the first decision per held-out mint, lane and setup at the design recording horizon. 5,347 observations across 1,343 mints yielded only 426 known outcomes. No seeded state or subsequent admission, routing, balance, sizing and fill gates were simulated.

| Non-LOSES proxy | All | Known | Positive | Mean modeled net | 25–200% | Above 200% |
|---|---:|---:|---:|---:|---:|---:|
| Baseline endpoint | 3086 | 224 | 116 | -6.81% | 12 | 0 |
| Proposed exit and per-band | 3670 | 289 | 126 | -13.15% | 16 | 0 |

Among 91 known observations moving from LOSES to UNPROVEN, 22 were positive and mean net was -26.42%. The sparse newer book removed useful refusals. The volume proxy and target counts alone would have promoted a regression. Neither result satisfies the requested profitability standard. This is an adverse screening signal, not a live earnings estimate. No authority should be inferred for the archived data or the candidate. N209 stays open.
