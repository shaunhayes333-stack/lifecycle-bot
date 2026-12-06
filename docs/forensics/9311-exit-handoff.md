# 5.0.9311 protective exit handoff repair

## Evidence boundary

The supplied `aate_pipeline_20261207_043928_355.txt` identifies **5.0.9309@3fc195822**, captured at 04:39 on 7 December 2026. It is not a 9310 or 9311 execution result. Its SHA-256 is `f83e2d46e1891c82505e8ef98afcd3783bd09674c5b14c64ee8c23c2686378aa`.

The OPSEC sell row reports 201.5 s decided-to-call, 5.3 s call-to-send, and 4.0 s send-to-confirmation, totaling 210.8 s. **The existing `ExecTrace9087.sellStart9087` call is inside `Executor.liveSell`, not at public `Executor.requestSell` entry.** The 201.5 s therefore includes everything before liveSell: scheduling, contradiction questions, requestSell safety deferrals and repeated requests. It is not a measured emergency-dispatcher queue delay. The report's session totals include 29 risk-clock exit actions, 28 redispatches and five catastrophe contradiction refusals; they do not associate each refusal with OPSEC's exact position and attempt. No causal allocation of those 201.5 seconds to GC, one queue or one guard is claimed.

The historical handoff acquired no worker ownership before its network proof, captured mutable TokenState, and allowed requestSell's default `expectedLot` to be evaluated after asynchronous work. Those source defects were reproduced independently of the OPSEC timing attribution.

## Reproduced defects and repairs

`ProtectiveExitHandoff9311` owns the interval before CloseLease exists. Its key is full mint, canonical position ID, runtime generation and paper/live mode; its captured lot is passed explicitly to requestSell. The worker checks ownership before proof work and immediately before the request. A same-mint re-entry or a new runtime cannot inherit an earlier queued stop. An updated remaining quantity on the same position remains eligible, preserving partial-sale lifecycle behavior.

Repeated callbacks merge into one active worker. Elapsed retry cadence does not replace a still-running claim. Completion removes only the claim it owns, and coroutine completion releases a claim even if cancellation prevented the body from running. The scheduler still owns retry cadence and its original latch; this repair does not create a second exit decision engine.

Merged intent retains the earliest trigger, the strongest protective kind, and the newest valid source-dated price observation. Price, source and clock travel together. Older, equal-clock, invalid or future-clock updates do not rewrite the observation. The canonical risk read also rejects a future timestamp instead of clamping its age to zero; its 60 s maximum age is unchanged. Runtime fallback carries one synchronized price/source/time snapshot, rejects future data and retains its 15 s maximum age.

Review exposed one additional interleaving: a worker could read STOP, a duplicate could upgrade its intent to CATASTROPHE, and the worker could then select the stronger reason without running its contradiction question. A deterministic scheduling probe reproduced that failure. `Flight.readyForRequest` now atomically selects only an intent whose required preflight has run. If it sees an unchecked upgrade, the same worker asks the catastrophe question once before selecting the request. There is no retry loop and at most one catastrophe proof per worker. The immutable admitted intent supplies the actual request reason; a subsequent mutable snapshot cannot silently upgrade that reason.

The existing catastrophe fan-out remains. A current independent price at least twice the current trigger mark still refuses the exit. Its timestamp must be at or after both the first trigger and the compared mark, within the existing 30 s repair window, and not in the future. Contested multi-source responses do not refute the mark. A pre-collapse repair is no longer a fresh contradiction merely because the cache was written or reread later. Fan-out, curve and held-quote repairs retain their producer observation clocks. A repair producer without a source clock is explicitly unknown for this comparison; it remains available to its pre-existing general price consumers.

Unknown evidence is not proof that the sale is safe. The request still reaches the unchanged `Executor.requestSellCore7948` venue/held-proof, balance, identity, quantity, reservation, lease and signed-finality checks. No entry gate, slippage setting, sell quantity, confirmation requirement or profit-partial rule was relaxed. The risk clock still leaves TAKE_PROFIT and TRAILING_STOP to their existing owners.

## Timing attribution

Worker, request and completed-attempt forensic rows now carry full mint, position ID, runtime generation, mode and original trigger time. They expose queued, worker, proof-complete, public-request and return clocks. Worker/request rows are emitted before completion so a blocked attempt is visible while it is still running. The completed row names the result or refusal. `ExitStageTiming7876` reports dispatch-to-worker, worker-to-proof, proof-to-requestSell and requestSell-to-return independently of its historical trigger-to-SELL_START bucket. The old bucket is retained for comparison; it must not be interpreted as pure queue time.

## Validation

Local JVM validation finished with **26 passing tests**:

- Eleven tests execute the extracted production BotService handoff/risk-mark methods, actual `SellLot`, actual handoff owner and actual timing collector. Controlled boundaries supply provider replies, a mutable runtime/lot, an executor recorder and asynchronous worker scheduling. They cover queued re-entry, re-entry during a blocked proof, restart, repeated callbacks, same-position partials, a genuinely current 2x refusal, an older repair, a newer mark during proof, STOP-to-CATASTROPHE escalation, and canonical/runtime future clocks with unchanged freshness boundaries.
- Twelve committed `Aate9311ProtectiveHandoffTest` cases exercise concurrent claims, exact ownership, late completion, strongest-intent merging, the request admission boundary, dated contradiction evidence and separated phase clocks.
- Three existing canonical risk-mark integration checks pass with their updated source-clock assertions. The affected GoldenTape call-site pins were updated; the full GoldenTape suite was not run by this isolated harness.

The first five owner cases against the verbatim `ac936754e` handoff produced **four failures**: later-lot capture while queued, later-lot capture during proof, execution after restart, and nine proof workers from nine callbacks. The same-position partial case passed. A separate pre-review snapshot reproduced the stronger-intent race as **one failure among 23 cases**. Both counterexamples were repaired before the final 26-case run.

The escalation case inserts one scheduling-only latch immediately after the initial production intent snapshot. Other external behavior is supplied at named boundaries; no network call, token sale, market fill, venue-proof success or chain confirmation is fabricated. The harness is at `/workspace/scratch/49e408b8992d/validation/exit9311`; `run.sh fixed`, `fixed/manifest.json`, `pre-escalation-results.txt` and `final-results.txt` record its scope. There is no local Android SDK, so this is **source/JVM validation, not a full APK build, installation or live latency result**.

## Source provenance and exact validated regions

The retryable risk-clock dispatch was introduced by `cd5f94d604bcc2f38ca91fc28583ec60571f8ad3` (5.0.7176). The undated catastrophe comparison originated in `34cf28a171c5b77fd76fb77087c6e0429378792f` (5.0.7289); the fan-out repair writer that replaced the source clock with cache-write time is present from `2dbe287f090675c8650c5ace6ad0ecde74d76085` (5.0.7298). These identify source history, not proof that a particular historical trade took every branch.

| Validated source/region | SHA-256 |
| --- | --- |
| BotService catastrophe comparison and protective dispatch region, before the test-only scheduling probe | `038448d1386c6cf32dca4913bec61655dc99582a0d1006982f7a8b6e4c926efc` |
| BotService RiskMark7960/riskClockMark7960 region | `58d3c50271a5dfbf48341b75d2588ecda57e50fbc15cb649caf110112090c047` |
| ProtectiveExitHandoff9311.kt | `d549c819dd41f745ea6b2c1798761ab1925c47bc5fbc9db792fdaa203399b2ec` |
| MarkIdentityRepairAuthority7236.kt | `ae0244b28eeb429ebf55a525c4f1ff947979c108a007ff71fdb391c5d3f95cd9` |
| ExitStageTiming7876.kt | `df9a810253483a83c6bceb75cd64fbb3f1ebe36fbf587589c22355737e9cfacb` |
| Aate9311ProtectiveHandoffTest.kt | `c98a5df6e904b49a02934fb0441f35daabb96fd86fcae1bf2e76815498713530` |

BotService region hashes deliberately exclude unrelated concurrent entry and Copy repairs. The final release manifest owns whole-file hashes.

## FOLD and live acceptance remain separate

FOLD's hard-stop row reached liveSell immediately, took 53.9 s to first send, and 118.6 s to final confirmation, with two sends and several attempts in the recorded path. The 3.3 s pending-verification event precedes a transaction-built event at 53.7 s. The report does not isolate the provider or owner consuming that interval. In current source, `tryPumpPortalSell` tries the local builder before the external builder, so the PUMPPORTAL route label alone does not identify which builder waited. **No reproduced FOLD-specific owner defect was established here, and no FOLD timeout, retry, balance or finality policy was changed.** Its 53.9 s send delay remains open.

The HZaqG2tQ whole-position buy/two-partial/final-sale replay belongs to the coordinated finalized-outcome validation. This handoff's same-position partial test is an ownership check, not a replay of that winner and not a profitability claim. Phone acceptance must still establish exact installed version, full-position trigger/request/send/confirmation timestamps, fresh refusal behavior, and preserved canonical partial/final accounting. These source fixes do not prove OPSEC's 201.5 s has been eliminated on device or that future trades will be profitable.


## FOLD follow-through: current evidence and the next join

The retained 9309 path records `SELL_VERIFY_INCONCLUSIVE_PENDING` at +3.3 s, first built/broadcast events at +53.7 s, first actual submission at approximately +53.9 s, another built/broadcast at +108.9 s, and final confirmation at +118.6 s. The principal unexplained pre-build interval is therefore 50.4 s after the pending event; it is not proved to be a single continuous network call. The 24-entry path is full, so absent later entries do not prove absent later work.

`tryPumpPortalSell` may use `localPumpSell9118` before `PumpFunDirectApi.buildSellTx`; both branches receive the wrapper's PUMPPORTAL route label. The independent `tryLocalPumpSell9206` route has its own PUMP_LOCAL label. Build origin cannot be inferred from the wrapper label alone.

`ExecTrace9087` retains the first submit time for the leg but associates the eventual confirmation with `confirmedSignature9278`. With two sends, FOLD's 64.7 s first-send-to-confirmation interval is not necessarily one signature's confirmation latency. Join its exact trace leg to `SignedTxLedger8085` entries and `LiveTradeLogStore` events by full position and each signature. The message behind the +3.3 s pending event can distinguish an earlier unresolved transaction from fresh build work. Retention may have removed those historical raw rows; this is an evidence limit.

If that join remains unavailable, the narrow next measurements belong at the existing local/wrapper builders: monotonic local-build and remote-fallback start/end durations with build source, captured attempt and exact position; then, only if needed, route resolution versus assembly and actual HTTP duration. A first provider-acknowledgement time and the confirmed signature's own submit time must remain distinct from leg-wide timing and chain confirmation. No FOLD route priority, finality, quantity or safety policy is changed by this source checkpoint.
