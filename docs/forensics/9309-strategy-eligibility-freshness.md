# 5.0.9309: strategy history follows proven quarantine changes

## Reproduced defect

The completed `StrategyTruthLedger` cache identified the journal revision, requested limit and exact ordered row references. It did not identify the mutable mint quarantines read during a clean pass. Those authorities can change without adding or editing a trade. A previously excluded outcome could therefore stay excluded after its owning authority released it; a previously accepted outcome could likewise stay accepted after a new quarantine.

The unchanged source at `d053ce3ae419ff88a47e47915630fcf15a24c1b7` was compiled with the full actual ledger, its read coordinator, and all three actual quarantine authorities. With the same row references, limit 7 and journal revision 1:

| Actual authority transition | Cached result before repair | Forced new-limit control |
| --- | --- | --- |
| `EconomicPurityGate6504.clearUntrusted` | Released winner still absent | Winner present |
| `QuantityInvariantAuthority6500.release` | Released winner still absent | Winner present |
| `LearningQuarantineGate6470.quarantineMint` | Newly quarantined row still present | Row excluded |

The winner in these counterexamples is a synthetic, internally consistent 1,100% return used to check unchanged economic treatment. It is not the user's unmatched historical 1,100% trade and does not prove a phone incident. Canonical-position and journal providers, row/position models and unrelated logging callbacks are adapted in the local harness; the ledger and three authorities are compiled unchanged.

The transitions are reachable in production. `BotService` releases quantity quarantine after successful canonical reconstruction. `QuantityInvariantAuthority6500.check` can release a repaired projection through either its normal path or its existing cached-PASS path. `Executor` clears an untrusted gain only after its existing corroboration checks. The repair does not change any of those proofs or thresholds.

## Repair and concurrency contract

`StrategyEligibility9309` supplies a process-local monotonic revision for the mint-membership inputs already used by the ledger. All relevant writes are covered: economic and projection failure marks, public marks/releases, both projection self-release paths, historical mint quarantine, and test resets. Duplicate marks, blank keys and absent removals do not create an eligibility change. Position-only quarantine records remain outside the ledger's existing mint filter; this patch does not add a new eligibility rule.

The existing corpus key now includes this revision, including its frozen reference list. A read begun after a completed membership transition uses the new key and cannot join work from the previous revision. Cache-hit checks and completed-result publication verify the captured revision. An older in-flight build cannot repopulate the completed cache after membership changes.

Already-started uncached reads retain their existing per-row concurrency semantics: they may straddle a transition. This is not an atomic snapshot of all policy state. No unbounded retry, global history snapshot or provider lock is introduced.

The membership monitor covers only a map mutation and revision increment, or a bounded cache publication. Logging, economic checks, sorting, row forensics and provider calls run outside it. Cache lookups release the clean-cache monitor before checking eligibility; publication orders locks as eligibility monitor then clean-cache monitor. No reverse nested acquisition is introduced. The 16 completed-entry bound, 32 active-read bound, 500 ms coordinator fallback and existing row-forensic memo remain unchanged.

The revision is global to these mint authorities. A change to an unrelated mint can therefore invalidate another corpus's completed result and cause one new clean pass. This deliberately favors correctness over a new retained per-mint dependency index. It does not claim reduced GC or improved runtime throughput under frequent quarantine changes.

## Verification scope

The final local run passed 38 cases: 12 new eligibility cases, 14 retained 9306 cache/memo cases, three unchanged normalized winning-baseline cases and nine affected legacy checks. The two legacy source guards that named the previous four-argument key construction now require the eligibility dimension and its fences as well as the original journal, exact-reference and 16-entry controls.

New tests exercise the actual ledger and actual authorities with unchanged corpus, limit and journal revision. They cover releases, new marks, independent overlapping quarantines, no-op mutations, monotonic resets, the quantity economic-failure path, projection failure and both automatic projection-release paths. Deterministic concurrency cases pause the actual ledger at its existing forensic-memo monitor: a post-transition reader owns a separate in-flight task, and the old task cannot publish a reusable entry. No production test hook is added.

Winning, losing and profitable-partial controls retain their existing amounts and returns. The existing normalized successful-position corpus and its three return-authority tests remain unchanged. These are behavior regressions and retained-source accounting controls, not a complete historical entry replay or evidence of newly profitable LIVE trading.

Local receipts and captured pre-repair source hashes are in `evidence/strategy_eligibility_audit9309/` in the repair workspace. Exact Android compilation, the full regression suite and runtime acceptance remain separate release gates.
