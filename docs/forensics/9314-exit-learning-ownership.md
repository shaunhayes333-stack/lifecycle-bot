# 9314 queued exit-learning ownership

Baseline: published 9313 at `2933b12fb6f7299ad61b8ed853b860806827493b`. Finding N21 extends the complete audit to 108 current items while retaining all 47 historical rows. This is a source-level learner identity defect; its discovery does not establish an OPSEC/FOLD causal join or explain the measured GC pressure.

## Reproduced counterexample

The baseline harness compiles the actual `CortexExit7897.observe`, actual single-thread sampler and `observeNow8567` method with the full production Position class. Its explicit leaf/platform adapters are listed in `validation/cortex_exit9313/manifest.json`.

1. Block the sampler's only worker.
2. Enqueue lot A with caller time 1,000,000, PnL +37% and peak 60%.
3. Replace the same TokenState's position with lot B, lane QUALITY, entry time 1,000,100.
4. Enqueue B's genuine sample at 1,000,200 with PnL about -8.6667% and peak 0%.
5. Release the worker and drain the queue.

The old implementation publishes only one pending row. Its ID and lane are B/QUALITY, but its time/PnL/peak are A's. Its held-time feature is negative because the old sample time precedes B's entry. `freshRead` serves that mixed row to B. The task stamps B's last-sample time, so B's genuine queued sample is suppressed as only 200 ms later. The unchanged-position control publishes A correctly.

These are controlled fixture identities and values, not recovered trade receipts. The original output is preserved at `validation/cortex_exit9313/results.txt`, SHA-256 `c2f33f90b6d18eb6bb4e51cb7560ee644446d46ae550ff867408e4ea3d8c371b`. The extraction/boundary manifest is `45152cfae4064b997927416c59b236f216b8780e5e941d1495be3d7f77128ced`.

The asynchronous mutable-state handoff was introduced by commit `58f760b39db37400ffa965d1ea6909c7048cde95` (5.0.8567, 2026-11-06T09:17:15Z). That change moved expensive exit-learning work off the held-position tick after a reported 63-second block. The scheduling separation remains necessary; this repair corrects the identity carried through that existing queue.

## Ownership contract

The cheap queued sample binds full mint, original position ID and entry time, current runtime generation and original position mode. It freezes the caller's sample time, PnL, peak, raw lane, partial-sold percentage and direct-price value/time. Missing legacy ID and entry time require exact instance ownership; a value-equal replacement is not the original lot.

The worker uses the actual runtime's live-generation check and authoritative account mode. It checks original ownership before expensive readers and after blocking work, before publishing cadence/latest/pending state. The queue reservation, last-sample cadence and latest read use the complete ownership key, so stale work cannot reserve or consume a replacement lot's cadence. A valid partial on the original position remains eligible.

`BotRuntimeController.currentGeneration()` and `isLiveGeneration()` provide the session fence without a runtime snapshot/host refresh. `RuntimeModeAuthority.isPaper()` supplies the current mode. The worker checks again after waiting for each existing fusion/calibration monitor. It retains the original separate monitor scopes and adds no long publication lock to the exit path.

Canonical pending keys length-frame the full mint and position ID, then include entry time, generation, mode and original sample clock. An anonymous legacy lot uses reference equality in memory; its pending row receives an opaque UUID on the worker so distinct anonymous lots sampled at the same clock cannot overwrite one another. The existing `k` JSON field already stores and restores that opaque identity verbatim. No new persisted live-generation authority or pending-row schema is introduced.

Successful samples retain the existing 60,000 ms cadence. If an expensive reader throws, the current original owner keeps that same retry interval; a replaced/stopped/mode-invalid task cannot stamp current cadence. Unavailable load or price paths retain their earlier behavior. Current reads must have nonnegative age within the existing TTL.

Voter reads, fusion, calibration and persistence stay on the existing worker. The historical off-tick contract is preserved; this repair must not restore expensive work to the held-position tick. Sampling interval, numeric model, trade admission, protective-exit classification and financial accounting are unchanged. Restored pending grading history is retained without assigning fabricated current-generation live authority.

This handoff seals identity and the specified cheap input values. It is not a complete historical snapshot of every mutable market feature read asynchronously by the voter registry. That remaining scope must not be described as solved by this change.

The fence observes the captured TokenState's current Position. It does not add a global token-map lookup. Likewise, `BotService.planTickRead7739` receives already-computed PnL and performs other reads before invoking `observe`; this repair cannot prove that those upstream numbers were calculated atomically with the eventual invocation's lot. No failing reproduction of that earlier caller boundary is claimed here.

## Validation receipt

Production source is confined to `lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/cortex/CortexExit7897.kt`, SHA-256 `65f808841911c90ab202897d12e6d10eedca984370a50de072344500cccbbe6e`. `Aate9314CortexExitOwnershipTest` executes 17 focused cases through the actual owner and single-thread queue:

| Boundary | Checked outcome |
| --- | --- |
| Queued A-to-B replacement | A cannot publish B's ID with A's values or suppress B's genuine queued sample. |
| Close, stop, generation and mode before the worker | Invalid original work reaches neither the expensive voter read nor publication/cadence. |
| Replacement, close, stop/new generation and mode during the voter | The post-reader fence rejects the old owner. |
| Replacement while the worker is blocked on its actual fusion monitor | The post-lock fence rejects before fusion/publication; the new lot can sample immediately. |
| Same-position partial update | Original direct price, time, PnL, peak, held time and partial percentage remain paired; the next minute reads the updated partial. |
| Full mint and entry identity | Matching textual position IDs and mint prefixes cannot share latest reads or cadence. |
| Published read followed by stop/restart/mode change | The earlier live read cannot answer for the replacement runtime or account mode; future-dated reads abstain. |
| Anonymous lots plus actual encode/decode | Two distinct references at the same clock retain two history rows; restored history creates no current latest read. |
| Unchanged lot and same-owner throwing reader | Existing numeric values and the one-minute interval remain unchanged. |
| Throwing reader after replacement | Failed old work does not consume the new lot's sampling interval. |

The successor passes 17/17 locally. The same test source against frozen 9313 fails 15 ownership cases; the unchanged-lot and same-owner failure cadence controls pass. The exact final run, source/test hashes and extraction manifest are retained under `validation/cortex_exit9314/`. The original small counterexample remains separately preserved under `validation/cortex_exit9313/`.

The local harness compiles the production module first and the actual repository test source separately with friend visibility. It includes the full production Position class, full BotRuntimeController and RuntimeModeAuthority, full CortexLedger7885 and CortexCalibration7901, and their specified pure models. TokenState is reduced to the fields needed here; voter reads, profile/regime/host/sell leaves and StateFlow/Job plumbing are explicit boundaries. Android unit tests use the real voter registry with latch-controlled leaves. Restore/storage is not exercised by the local owner harness: loaded state and the existing future persistence clock isolate that boundary. Actual pending JSON encode/decode is exercised. Tests use latches and an observed JVM monitor owner, with no sleep-based timing or claim about phone latency.

Historical 8559's source contract still places voter reads off the tick; historical 8187's fallback mark reader and its original clock expression remain intact. No historical source test was changed for this owner repair.

Local JVM controls and their explicit platform boundaries are separate from full Android compilation/regression, release signing, upgrade continuity and the exact-source runtime witness. Neither local checks nor a passing emulator proves a profitable LIVE outcome or a phone timing improvement.
