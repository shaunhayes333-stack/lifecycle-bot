# 9320: complete-entry learning, source-clock proposals and bounded launch buffers

This is part of the full audit continuation from accepted 9319 (`c2e2b59a8f122aab0fd114ec86c1eb6c5df5604a`). It addresses historical C03/C04/P2-02 and the demonstrated launch-buffer retention fault. Existing C01/C02/C05/P0-07 contracts were checked again. No strategy threshold, label horizon, fee model, price freshness budget or entry-size target is tuned here.

## C03: the executed position owns its forecast

The old implementation preferred `EntryStrategySnapshot6450` but fell back to the latest `(mode,mint)` scan when the position seal was missing, mismatched or unreadable. It also marked a settlement seen before retrieving that seal. A missing first read could therefore consume another decision's forecast, or permanently suppress a valid retry. The actual Education decoder normalizes component names to class names, several of which MetaCognition did not recognise. That made the fallback reachable even for an existing, correctly sealed entry.

The repair requires the exact position, mint and account mode. Its immutable scores supply the layer roster. Canonical layer class names and live scoring aliases now resolve to the same identities; VolumeProfile and OrderFlowImbalance retain separate votes. The new volume enum is appended to preserve every existing enum order. Historical records are retained as written; this is not a claim that previously mixed volume/order-flow samples have been retrospectively cleaned.

New entry seals include the prospective meta confidence and direction, bound to position, mint, mode and roster. Encoding and decoding retain that field. An idempotent entry re-seal reuses its original value after intervening learning. Old entries still supply their genuinely recorded layer scores, but absent or corrupt historical meta probability remains unknown; a close never invents it by running today's model.

Roster learning claims its receipt only after the exact entry is available. Canonical exposure and roster-learning acknowledgements are separate, so either delivery order counts the position once without suppressing the later valid roster. Canonical partials and invalid accounting cannot claim a terminal exposure. Receipt identities are persisted with model state and retain the newest 4,000 individually instead of clearing the entire set at overflow. This is a bounded replay window, not an assertion of unlimited historical deduplication or transactional durability across every possible process kill.

The old mint staging cache is retired. It has no remaining legitimate executed-position consumer and would otherwise accumulate scans indefinitely. Prospective score observations still flow from all three score modes into `ScoreLedger9121`; unidentified historical/shadow closes do not borrow an unrelated executed forecast. Existing prediction, calibration and identity test method names remain, with real sealed-entry fixtures replacing the earlier unsafe latest-mint fixture.

## C04: context cannot create missing momentum

`MomentumAI` already separated price momentum from buyer pressure, but CALM/HIGH/EXTREME volatility context could still add a positive or negative vote when price momentum was absent or neutral. That modifier now requires an observed nonzero momentum base. Genuine price momentum, buyer confirmation and every numerical scoring band are unchanged. Missing price data cannot become a momentum opinion through context alone.

## P2-02: callback order is not observation order

The earlier proposal-map lock fixed concurrent container mutation, but the deque assumed timestamps arrived in order. A delayed old callback could remain behind a fresh head, count as current, and displace newer valid observations at the 64-record bound. Cleanup now removes expired observations throughout the bounded ring; capacity retires the oldest source timestamp; queries exclude future observations until their time arrives. The existing two-minute window, ten-proposal rule, confidence threshold, 64-per-mint and 4,096-mint bounds are unchanged.

## LaunchAge: stop retaining a permanently unscorable tail

A burst of prints could keep growing five backing arrays beyond RunnerModel8861's existing maximum of 400 prints, although that prefix could never become scorable again. `LaunchAge9073` now evaluates any due age first, then retires the buffer on the first excess print if no result has completed. Exactly 400 prints remain eligible. It does not freeze the first 400 indefinitely and later generate a new score from that stale prefix. Per-mint ownership, sparse-history behavior, SOL-price requirements and model policy are unchanged. A separate overflow counter reports this disposition.

The frozen owner retained 10,000/8,000 prints in deterministic burst/concurrency cases. The corrected owner retains the original 400-point prefix and preserves the six non-overflow controls. This establishes bounded retention in this owner, not the cause or resolution of all measured Android GC.

## Verification

The complete MetaCognition production file is compiled separately from test code. The harness uses the actual Education decoder/normalizer, exact changed entry-seal and serialization methods, actual score arithmetic, native conviction helpers, proposal tracker and momentum scorer. Only unrelated Android I/O/provider ports are adapted; the Android suite uses the full production owners.

- Frozen 9319: all six dedicated Meta residual witnesses fail. Three of five proposal-clock witnesses fail; the unchanged threshold and concurrency controls pass (nine failures across eleven defect/control cases).
- Repaired scoring/entry/proposal suite: **77 methods pass**, including retained C01/C02/C05/P0-07 and historical calibration/pattern/source contracts.
- Repaired full LaunchAge owner: **8 methods pass**; frozen owner fails the two retention witnesses and passes six controls.
- All thirty locked-rule objects are unchanged. Focused source guards are checked again in the final combined tree. Required Android, complete historical XML, signing, upgrade and exact-commit runtime acceptance remain separate release gates.

Local evidence is under `meta-evidence/` and `launch-buffer/` in the work-session receipt bundle, including complete extracted source hashes, separate production/test compiler logs and every failure trace. These fixtures are deterministic synthetic controls, not reconstructed profitable phone trades.

## Continuing audit scope

The accompanying [lane/desk contract inventory](9320-all-lane-contracts.md) names twenty top-level producer groups and retains all 739 native lane/setup menu entries and stable bins. Runtime sub-modes and aliases are not silently treated as separate proven trading paths. M01 still requires positive, negative and unavailable-input end-to-end receipts for every applicable enabled strategy. M08 retains every prior audit ID and its original closure requirement in the full register and the 9320 disposition companion.

The accepted 9319 runtime is functional evidence, not performance closure: its 619-second process measured 50% cumulative blocking GC and 96% in the last 48-second interval; a separate 30-second restarted process measured 34%. R01/R02/R04/R05 and timing targets need comparable workload/process evidence after the combined repair.
