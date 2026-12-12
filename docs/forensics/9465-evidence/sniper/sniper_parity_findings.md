# 9465 SNIPER native/election parity receipt

## Implemented boundary repair

Baseline source is f08f4a02466ffa306dc793c0b90671837f9abeec (9464). This receipt describes uncommitted 9465 work; it is not an installed-build or live-profit claim.

The native trader already accepts age zero, uses the current `LaneHunter7297.floorFor` cap floor, and uses `LaneAgeLiquidityTruth8140` including its dated active-curve/amount exception. Election still carried a 15-second wait, $3,000 cap minimum and $2,000 liquidity minimum. Conversely, its old positive-value range tests skipped unread/NaN liquidity even when native deferred. Native's known AdmissionBirth age was also lost by election's `snapshot(ts)` call.

`ProjectSniperAI.marketRefusal9465` now contains the exact former native market block in its original order: existing liquidity/curve authority, native maximum liquidity, current learned cap floor, native cap maximum. `assessTarget` calls it at the original point after age/phase/flow; `isSniperLaunch7393` reads the same method. Executor maximum aliases use the native constants, including its existing public `SNIPER_WINDOW_SECS_8169`. Election passes the resolved age in milliseconds to the existing phase snapshot. No native scorer is called twice. No new retained map, I/O, threshold, ranker, or order authority was added.

Current flow, ordered phase, own ignition setup, graduated exclusion, native price-basis/dumping/already-pumped checks, buy pressure, cooldown, safety, size, price/quote, exact route/depth and final economics remain their existing owners. This parity change only restores a consistent eligibility question; it does not force a buy.

## Verification

- 2,904 native market scenarios: exact reason/null bytes identical before and after, covering runtime LIVE/PAPER, unknown/negative/finite/infinite cap and liquidity, both fluid-floor fixtures, active-curve true/false and learned-band OPEN/CLOSE/NONE.
- All 5,728 retained PROJECT_SNIPER rows whose decision date is 11 December or later were read. Outer and precursor cap/liquidity remain separate: 11,456 snapshots × two explicit floor scenarios × two explicit curve-witness states = 45,824 exact native market comparisons, all identical. These are controlled boundary alternatives; absent historical curve or learned-floor records are not invented.
- 34 actual extracted contract/phase/market cases: eight formerly contradictory native-compatible elections become eligible; two unread-liquidity elections now defer; 24 remain unchanged. Preserved controls cover old/unknown age, insufficient depth/cap, stale or absent curve proof, upper ceilings, graduation, insufficient buyers/share, non-rising flow, later phases and IGNITION lacking its own setup.
- Eight app regression methods are in `Aate9465SniperContractTest`; actual Android integration remains the release CI gate. The focused host shard executes actual owner methods with explicitly controlled birth, flow, curve and learned-book boundaries, not the entire native scorer or historical execution pipeline.

## Retained opportunity and losing-control coverage

There are 194 native-ready horizon rows, representing 68 distinct mint/decision/runtime identities (66 LIVE and 2 PAPER). Of these, 62 conflict with at least one old numeric election rule (60 LIVE and 2 PAPER); the overlapping conflict categories are liquidity 58, age 43, cap 26. All 43 under-15-second identities are LIVE. These rows demonstrate reachable disagreement with the old contract, not 62 missed fills. The current installed 04:32 report's lone session SNIPER-ready observation is a different population and has no exact mint/time join here.

Trading mode9347 is not runtime mode9286. Forty-two of the 68 identities have a known trading-mode row and horizon followups lacking that field; none has two conflicting known trading modes. Original rows and source lines remain in `fresh_sniper_facts.jsonl`; no unknown followup mode is silently promoted to known evidence.

Among the 60 LIVE conflicting identities, original observed prefixes show +25 before stop for nine, stop first for fourteen, unresolved for twenty-three, and no prefix for fourteen. Only seven of the nine target-first and twelve of the fourteen stop-first identities carry the frozen `FORWARD_8366_EDGE_8910_V1` recipe. Missing-recipe cases remain separately labelled. On 11 December the complete-recipe LIVE subset is 5 target-first / 8 stop-first / 10 unresolved / 5 no-prefix; on 12 December it is 2 / 4 / 2 / 1. The two PAPER identities have no usable prefix. Prefix barriers are sparse observed mark order on the original entry/stop/cost basis. They are not executable fills, an exhaustive path, a +10-second fill simulation, or wallet returns.

| Research row / full mint | Decision (Brisbane) / setup | Age / cap / liquidity | Old conflicting condition | Original ordered prefix |
|---|---|---|---|---|
| 35294 / `7pmiSPycKEvHU8mACK7J8YJrhq9qof5eRGBW9AScpump` | 2026-12-11T10:56:08.640000+10:00 / PEAK_RECLAIM_8383 | 109.655s / $4,436.64 / $1,300.290 | LEGACY_LIQ_2000_250000 | TARGET_BEFORE_STOP; entry 1796950574242, stop 1796951014648, +25 1796950593255, prefix end 1796950627307 (16 points) |
| 44484 / `2r7rAH9NuHmBBykWGDiKJD3erFQTa3qqzhMuCCmJpump` | 2026-12-11T14:19:20.361000+10:00 / NO_TRIGGER | 46.381s / $6,048.57 / $1,151.860 | LEGACY_LIQ_2000_250000 | TARGET_BEFORE_STOP; entry 1796962776224, stop 1796962801959, +25 1796962797120, prefix end 1796962903389 (19 points) |
| 79746 / `D7wTVwqy3fgXbFUnURieFzAxHLyg3CJyTsESra5Wpump` | 2026-12-11T22:18:48.483000+10:00 / ACCELERATING_TAPE | 26.692s / $3,032.08 / $224.844 | LEGACY_LIQ_2000_250000 | TARGET_BEFORE_STOP; entry 1796991536178, stop 1796991562000, +25 1796991542217, prefix end 1796991668950 (30 points) |
| 79811 / `BKgZiuowYFa6tRFqMXpMZnmbezjKfjg8g1bXRR2npump` | 2026-12-11T22:19:28.228000+10:00 / PRE_IGNITION_BASE | 32.277s / $5,998.72 / $1,595.930 | LEGACY_LIQ_2000_250000 | TARGET_BEFORE_STOP; entry 1796991575937, stop 1796992051687, +25 1796991680410, prefix end 1796991701592 (30 points) |
| 44383 / `NmY8NBQGEwNCUVwdyRHNskbWrr7nb633nf2j5P5pump` | 2026-12-11T14:20:05.312000+10:00 / IGNITION_5M | 13.444s / $2,257.22 / $307.692 | LEGACY_MCAP_3000_500000|LEGACY_LIQ_2000_250000|LEGACY_AGE_15_180 | STOP_BEFORE_TARGET; entry 1796962814507, stop 1796962817781, +25 None, prefix end 1796962894835 (14 points) |
| 82211 / `z4VA9s11iyrV5dfM2vhi7VPiqVun8hyQUUFw4nppump` | 2026-12-11T22:32:05.049000+10:00 / PRE_IGNITION_BASE | 4.919s / $4,232.27 / $1,084.520 | LEGACY_LIQ_2000_250000|LEGACY_AGE_15_180 | STOP_BEFORE_TARGET; entry 1796992337480, stop 1796992396086, +25 None, prefix end 1796992408263 (9 points) |
| 82249 / `25ButT4yPFSrJuzhM7sirdzJ5Ftcgjy5pbTxSMy5pump` | 2026-12-11T22:32:34.962000+10:00 / PRE_IGNITION_BASE | 3.314s / $2,350.14 / $450.674 | LEGACY_MCAP_3000_500000|LEGACY_LIQ_2000_250000|LEGACY_AGE_15_180 | STOP_BEFORE_TARGET; entry 1796992368635, stop 1796992428889, +25 None, prefix end 1796992439225 (17 points) |
| 82357 / `hYMw9FihJhnS2hi5RU58r8hpNH4sQrmWAThMsm4pump` | 2026-12-11T22:33:58.898000+10:00 / NONE | 2.770s / $3,760.79 / $339.884 | LEGACY_LIQ_2000_250000|LEGACY_AGE_15_180 | STOP_BEFORE_TARGET; entry 1796992447650, stop 1796992450796, +25 None, prefix end 1796992504156 (16 points) |
| 82884 / `71PqM3q7SqT8Na7hLJ3y9VFRFHejSjkw4cer6Q7npump` | 2026-12-11T22:52:44.376000+10:00 / QUIET_ACCUMULATION | 11.497s / $17,889.40 / $3,957.330 | LEGACY_AGE_15_180 | NO_PREFIX; entry 1796993570816, stop 1796994284063, +25 1796993602739, prefix end 1796993570816 (0 points) |
| 92009 / `3PYxbc3asqQ36vkhqvmPFKDXPcwKrnvPh5w7fr8suud1` | 2026-12-11T23:26:36.717000+10:00 / LOW_RUNUP_BASE | 8.147s / $5,117.43 / $1,354.070 | LEGACY_LIQ_2000_250000|LEGACY_AGE_15_180 | UNRESOLVED; entry 1796995603455, stop 1796995706076, +25 None, prefix end 1796995632848 (5 points) |

Outer market cap may differ from the precursor cap and the native signal may predate the research decision. Both are retained. Native-ready is a scorer/bridge observation, not authoritative evidence that every current fact remains ready at a later election. Sub-$500 cases require the existing current active-curve/amount witness. `71Pq…` and `3PY…` demonstrate the early-age boundary without proving a profitable prefix; their later chart peaks must not replace the missing prefix. The stop-first controls remain eligible for the same current-fact assessment; no hindsight loss label becomes a new admission veto.

## Exact owners and reproducibility

- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/v3/scoring/ProjectSniperAI.kt:270` — `internal fun marketRefusal9465(`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/v3/scoring/ProjectSniperAI.kt:387` — `marketRefusal9465(ts.mint, ts.lastMcap, ts.lastLiquidityUsd)?.let`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LaneEntryContract6342.kt:148` — `if (com.lifecyclebot.v3.scoring.ProjectSniperAI.marketRefusal9465(`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LaneEntryContract6342.kt:161` — `snapshot(ts, provenAgeMs8535 = ageMs)`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LaneEntryContract6342.kt:110` — `SNIPER_LAUNCH_MAX_AGE_SECS_7393 =`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LaneAgeLiquidityTruth8140.kt:264` — `fun laneLiquidityRefusal8140(lane: String, liquidityUsd: Double, laneFloorUsd: Double, mint: String)`
- `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LaneExecutionCoordinator.kt:366` — `fun readyOwnerForCycleCore8136(`

Run from the scratch root: `python analysis_9465_semantics/sniper_parity/cohort.py`, generate `corpus_market_facts.tsv` as retained in the receipt, then `bash analysis_9465_semantics/sniper_parity/run.sh baseline`, `bash analysis_9465_semantics/sniper_parity/run.sh fixed`, and `python analysis_9465_semantics/sniper_parity/compare_and_report.py`. Baseline copies, exact harness sources, boundary definitions, JSON probes, both complete TSV comparison outputs and hashes are retained. Full source files remain in git; no input bank was edited.
