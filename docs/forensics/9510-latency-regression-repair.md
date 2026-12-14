# 9510: remove repeated entry work and retain the background memory turn

## Reference and acceptance

The reference is accepted main `ba6a3c9c465f0e5d62819aa067b30e08d228eced`, version 5.0.9509. Build 49237568026 and runtime 49237568068 passed. The owner's 18:51:50 Brisbane capture on 14 December identifies test-merge tag `2e90e0c116b7fe1edbbd71b39dca88c184e916d6`; its complete source tree is identical to main's `e9d2e81e29fbb8a9d11c9243f8da682ce93d6ff6`. Do not infer a source difference from the merge-base comparison view.

The strict requirement remains **every applicable signal-to-execution interval below 10,000 ms**, from original first hearing. Five-second measurements remain. Late, never-decided, expired, pending and unfilled cases must stay visible. A completed worker or diagnostic counter is neither a decision nor a fill.

The reference fails: first-verdict p50 is 58.2 seconds and p90 never. The strict ten-second population is 447: 40 passed, 233 decided late, 77 never decided, 95 waiting past ten seconds and two still under ten seconds. The single live fill's original-heard-to-confirmation interval is 294.6 seconds, with 280.4 seconds from first decision. These populations are different; do not derive a conversion rate by subtracting unrelated funnel totals.

The same capture reports blocked GC at 37% of uptime. A joined slow pass lasts 120,736 ms, including 72,021 ms in election and 29,411 ms in its tail. The exact private mint/pass join and raw source lines are retained in the repair evidence outside Git. The child intervals overlap their parent. No one function is assigned the whole election interval.

## Changes and their authority

### 1. Launch-flow calculation

`WhaleDetector.launchFlow7401` is read by native setup and forecast consumers. The old calculation built separate time windows, buy/sell lists, grouped wallet lists, distinct sets and a sorted wallet list for the same detached tape on each read.

The replacement computes counts and sums in encounter order, keeps one accumulator per non-creator buyer, and selects the top three wallet totals without a sorted list. It still takes the original synchronized detached tape, purges the original 90-second window, retains the original 512-print per-mint bound and reads the creator on each call. The 8,192 constant is the mint-tape count, not trades per mint.

Every output, timestamp boundary and source observation clock must match the frozen owner. Creator and walletless prints still contribute to total market volume. They do not become independent crowd buyers. Creator sells, repeats, concentration and all floating-point summation orders retain their meaning. No result is cached across passes.

Two independent JVM forks each compare 12,094 complete-owner results. Eight behavior tests include strengthened historical creator/concentration tests, with their existing test identities retained. In the named full-owner fixtures, allocation falls by 82–91%; all five CPU medians improve in both forks. This does not establish total phone allocation or latency.

| Fixture | Parent bytes/read | Candidate bytes/read |
|---|---:|---:|
| 64 prints, repeated wallets | 13,742–13,800 | 1,880–1,912 |
| 512 prints, repeated wallets | 62,776–62,869 | 5,464 |
| 512 prints, unique wallets | 202,584 | 35,488 |
| 512 walletless prints | 39,008 | 4,280 |
| 512 prints, mixed ages | 43,832 | 5,464 |

### 2. Diagnostic observation on an entry worker

The L7 branch of `BotService.laneEvaluationAllowed7951` only records diagnostic labels. Calling `LiveLayerGateRelaxer.currentLiveWrPct()` there could synchronously rebuild the 2,500-position historical leaderboard when the cache expired. That historical result cannot change this branch's trading decision.

The branch now reads one immutable, atomically published completed observation. Cold means absent, and a failed historical scan does not publish a fabricated observation. Existing policy consumers keep the original refresh path and values. Diagnostic labels can describe an older completed observation; they confer no authority.

The complete production owner plus the actual caller helper passes six tests. The frozen-parent control fails exactly the two cases that reproduce the cold historical scan and blocking entry bookkeeping. The other four tests retain warmed labels, boundaries and actual policy refresh.

### 3. Complete authority-table memory lifetime

The old `AuthorityTable8887.run8887` released its exclusive background memory turn immediately after parsing. Its retained rows, grading, table construction and save then ran outside that turn and outside its lowered thread priority. Another heavy batch could start while this job still held and processed its parsed rows.

Parsing, grading, publication and save now remain within the same existing `JobCost8813.measureBackground8817` call. Cooperative checkpoints are added between horizons and every 32 processed rows/cells. They do not bound all grouping, sorting, serialization or IO work. Numerical formulas, missing and quarantined outcomes, deduplication, authority values and publication order are unchanged.

The harness compiles the complete current and frozen authority owners and the real `JobCost8813` semaphore. A competing heavy job enters during the parent's grading; it cannot enter during candidate grading or save and resumes afterward. All published cells, cut points and the whole saved JSON match on a 4,608-row valid input with malformed, expired, future, missing and quarantined cases. An injected grading failure keeps the previous publication/file and releases the permit; a later full run succeeds.

The reference meter attributed 1,794 MB to the authority job's own thread while it was measured. Because grading/save escaped the meter, that figure does not measure the entire former job. The 2,516 MB process-window figure includes other threads. Do not treat either as a promised allocation saving.

### 4. Exact full-exit refusal evidence

The reference QUALITY close has multiple distinct intervals: earlier protective requests deferred to its coin exit owner, then the owner's own stop attempts, then route/send/confirmation. Its successful own-stop attempt reached broadcast in 3,340 ms. The earlier 247,419 ms protective-trigger-to-broadcast interval cannot be assigned entirely to RPC or to that final attempt.

A full fraction sent through the partial door could return only `FAILED_RETRYABLE` because the full-exit path did not populate the partial-door refusal. A previous worker-local refusal is not safe attribution for another attempt. The successor records the immutable lot/entry/mode and exact full-exit attempt with the reason actually observed. Missing downstream causes remain explicitly unknown. The venue check distinguishes missing/pending evidence from a fresh quote that refutes the stop. Trading decisions and return values remain unchanged.

Thirteen focused tests exercise the real fraction-1 caller prefix and complete full-door method against frozen 9509, with unchanged authority results, applied/terminal flags and canonical receipt. They cover lot/mode isolation, nested and supervisor-worker context, stale legacy refusals and immutable receipts after a worker returns. The canonical inventory guard is extracted byte for byte to keep the original method smaller; its conditions and results are retained.

## Preservation and remaining work

No new order authority, capital exposure, safety waiver, slippage allowance, stop threshold, sliding lock, runner reserve or learned weight follows from this repair. FinalDecisionGate is unchanged. Preserve the accepted startup fixes, exact canonical lot projection and heard-clock retry behavior.

The research scan also remains a large allocation source: its own metered thread allocated 4,089 MB across 195,269 parsed lines. Its process-window 17,863 MB includes concurrent work. Follow the actual consumer work across threads before changing scheduling; adding another semaphore around a queued child can deadlock a parent already holding that semaphore. Do not skip evidence or silently delay the initial decision books to improve a counter.

### 5. Recheck pressure after waiting for the batch turn

`JobCost8813.heavyEnter9033` checked pressure before waiting for its permit, potentially for many minutes. It did not recheck when the preceding batch released it. A job queued at NORMAL could therefore begin at HARD or CRITICAL despite the existing LIVE deferral rule.

Recheck the same policy immediately after acquiring the permit and before installing thread-local ownership or starting work. If LIVE research should defer, release the acquired permit exactly once and use the original retry exception. PAPER and mandatory `datasetSeed` retain their existing rules. The candidate test uses the real semaphore and actual mode authority to hold the first job, change pressure while the next is queued and verify whether its callback ran. Check permit reuse as well as the refusal.

The asynchronous lane-pocket consumer and retained-grade importer can also allocate outside the scanner thread's turn. Those separate child-work ownership questions remain open. This build does not move their writer ordering or discard their evidence.

Release acceptance requires every existing required and full historical test, locked rule, oversized-method budget, signing/security check, in-place upgrade, actual API35 release ART/bootstrap/first loop and exact-head runtime test. A green release establishes software acceptance only. A 9510 owner-phone capture is still needed for strict latency, discovery, fills, protected runner capture and after-cost equity. All unresolved items in the rolling register remain active, including the whole-network interpretation audit and $25-to-$1,000,000 research objective.

## Reproduction

From the repository root, with the pinned local dependency directory:

```sh
python3 ci/run_whale_flow_9510.py --deps-dir /path/to/deps --output-dir /private/whale
python3 lifecycle_apk/ci/test_lane_observation_9510.py --deps-dir /path/to/deps --reference ba6a3c9c465f0e5d62819aa067b30e08d228eced --output-dir /private/observation
python3 lifecycle_apk/ci/test_authority_batch_9510.py --deps-dir /path/to/deps --output-dir /private/authority
python3 ci/run_full_exit_refusal_9510.py --deps-dir /path/to/deps --output-dir /private/full-exit
python3 ci/run_batch_pressure_9510.py --deps-dir /path/to/deps --output-dir /private/batch-pressure
python3 ci/run_canonical_exit_projection_9508.py --deps-dir /path/to/deps --output-dir /private/position-preservation
python3 tools/build_evidence.py
python3 -m unittest discover -s tools -p 'test_build_evidence.py'
```

After the exact candidate commit, also run `python3 tools/build_evidence.py --release-check`. Keep raw captures and generated private comparisons outside Git. Rerun the changed mechanism's checks if its production source changes.
