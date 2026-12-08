# Complete memory evidence baseline for 5.0.9335

The memory-first work starts from independently accepted **5.0.9332**, commit `d3a55cd1964827ec7288e6f6309be8eaf0b17bc5`, tree `a6bca50e60dc0a74744e58d55f924d4d4812469f`. Concurrent **5.0.9333** main at `ca46663b474eccc9505c7a740ca431880f685e10` was checked and integrated before preparing this successor. A second recheck integrated 5.0.9334 `69100f5078cae88ccb6b6c49d334c74dbb888ffc`, which adds a shared Jupiter build budget. All concurrent changes and four new audit rows are preserved. All six memory owners were byte-identical at both source baselines; the focused original/current comparisons remain applicable to the integrated owners.

## Complete original reads

The private memory review reads and hashes every local Runtime file for 9332, 9331, 9330, 9329 and the two retained copies of the 9327 control. That is **646 physical files, 968,991,600 bytes and 5,270,792 text lines**, with **459 unique files** after full-byte hashing. Duplicate copies are not counted as independent observations. The exact 9332 archive is independently checked against official artifact ID `16143538705`, Runtime run `48004168730`, SHA256 `5a352533eccbc1cf7c3356486b2246eb5fbd15ff8f352375b1c2595f82bb6c5b`. Every extracted byte/member CRC matches: **107 files, 170,621,571 decoded bytes and 919,748 lines**.

The latest original phone diagnostic is also decompressed and parsed completely: 331 JSON objects, zero JSON errors. It displays version 5.0.9327 without an exact installed commit. Older original heap files named by the preserved analysis manifest are absent locally; their retained 160-owner analysis is explicitly secondary evidence. It is not relabeled as a newly verified original dump.

Canonical private receipts are under `integration9333/memory_evidence/`: `full_memory_read_manifest.json`, `exact9332_archive_verification.json`, `memory_baseline_numbers.json`, `exact9332_per_process_gc.json`, `latest_original_phone_memory.json`, `instrumentation_provenance.json`, `measurement_qualification_contract.json` and the complete README. Original bank/trade evidence and all 104 separate positions remain retained from the preceding full audit; this memory scan does not substitute for those individual histories.

## Exact process and heap identities

The primary 9332 Runtime PID is 6602; the restarted PID is 11538. The primary report header is 8 December 2026, 17:05:11.290 Brisbane at 660 seconds uptime. The restart report header is 17:07:00.188 at 31 seconds. Later report sections read different counters at later times; they are not an atomic process snapshot.

| Report reading | Primary PID 6602 | Restart PID 11538 |
| --- | ---: | ---: |
| Java heap used in later report section | 361 MiB | 393 MiB |
| Java heap maximum | 512 MiB | 512 MiB |
| Native allocator reading | 79 MiB | 153 MiB |
| Total PSS | 653 MiB | 730 MiB |
| Cumulative approximate ART allocated | 39,086 MiB | 2,394 MiB |
| Cumulative blocking-collection duration | 464,563 ms | 13,936 ms |

These columns are different process lifetimes and workloads. They are not a before/after repair comparison.

The heap map is captured at **17:08:24 Brisbane**, PID **11538**, uptime 126 seconds, `gcFirst=false`. Original logcat start/complete records directly bind the PID. The dump reports 7,705,172 application objects and 330.0 MiB of shallow object bytes; 13,560 size-weighted samples represent 330.7 MiB. Its separate starting heap-used reading is 217 MiB. The dump operation's observations must not be forced into one exact same-instant quantity.

The analyzer follows one preferred holder path per object. It is not a dominator/retained-size analysis. Its no-holder terminal admits both objects without a found owner and objects held by the runtime. The 203.3 MiB labeled “GARBAGE” therefore cannot be asserted to be mathematically unreachable or independently reclaimable. The 43.9 MiB assigned to a Java frame may include pending observations also reachable from their map. Removing a reference-only checkpoint list would not prove that all of its attributed payload becomes collectible.

Current paths explicitly identify dense `Snap.x` arrays, expert snapshot map entries and dropped `ForensicKey9067` keys. Older phone figures such as 47.7 MiB for static labeler ownership, 14.1 MiB for LaunchAge rows and 9.6 MiB for the specialist funnel belong to older captures. Current reports say LaunchAge has zero training rows, so clearing that owner cannot be credited with a current 14.1 MiB saving. Historical/replay data was preserved.

## Allocation and GC evidence

The primary report's metered window records 416 passes. Its printed job totals include 734 MiB for toolkit sheet refresh at 1,740 KiB per run and 342 MiB for the labeler at 35,106 KiB per run. The native/tail stages and these jobs overlap and cannot be added as independent process shares. The restarting process has no completed metered window; absence of a window is not zero allocation.

The full unique log selection for PID 6602 contains 286 collection rows. Median total collection duration is 1,783.5 ms, p90 4,482 ms and maximum 9,680 ms. Logged pause durations are a different quantity: median 0.282 ms, maximum 101.78 ms. Separately, 4,026 logged `WaitForGcToComplete` waits have median 346.6405 ms and maximum 5,935 ms; most name allocation waiting on heap trimming. Overlapping logcat copies are deduplicated by their complete displayed row, without pooling PIDs. Log coverage is incomplete and lacks unique GC event IDs, so these descriptive rows do not replace runtime counters.

Android's primary [`Debug.getRuntimeStat` reference](https://developer.android.com/reference/android/os/Debug#getRuntimeStat(java.lang.String)) defines blocking-GC time as the total duration of blocking collections and marks runtime statistics approximate. That counter is not a direct measurement of every thread's or the UI's pause. Collection totals, logged pauses and individual allocation waits must not be summed into invented downtime.

## What the new proofs establish

N101/N103/N105/N106 target specific repeated allocations in complete owners. N102 replaces retained boxed feature maps and also lowers measured owner allocation. N104 reduces retained dense-vector bytes with a disclosed construction-allocation and object-count tradeoff. Populations, raw values, histories, learner inputs, identity, numerical thresholds and safety policies remain.

Host thread allocated bytes, host reachable object graphs, ART Java heap, native allocation and PSS are separate measurements. Shared populations and sampled holder estimates must not be added as independent savings. Exact successor Android/release/runtime/upgrade acceptance remains required. Original R01/R03/R04/R05/R07 phone and complete-history requirements, every-action five-second timing and verified trading outcomes remain active after a source or release pass.
