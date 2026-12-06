# 5.0.9309: observed outcomes, complete cohorts and faithful clocks

This repair is based on main `d053ce3ae419ff88a47e47915630fcf15a24c1b7` (5.0.9308).
Source counterexamples were reproduced against its 9307 predecessor; the path/selector/forming code is identical
between those bases. The 9308 storage and diagnostic-clock repairs were reviewed and retained. New path helper
and codec identifiers drafted as 9308 remain stable in the 9309 release; their identity is not a build SHA.
The owner requested implementation of the demonstrated scoring, interpretation and runtime defects. This document
describes the reproducible defects and the resulting behavior. It is not a backtest of a new trading strategy and
does not establish a new LIVE win rate, profit factor or expected return. Stop, target, trail, size limits and R13
statistical thresholds are retained. Exact release acceptance belongs to this repair's own commit and CI receipts.

## Evidence and identity

Six additional retained exports supplied by the owner were compared with the five-upload processing cursor. They
are historical capture evidence, not new phone delivery or proof that 9309 has run on a phone. The full file IDs,
SHA-256 hashes, observation ranges and private joins are retained in the diagnostics report and cursor. Public
examples below are normalized and contain no private position identifiers.

The true-path export `aate_true_path_9266_1796564969529.jsonl.txt` has 5,022 rows. In 214 rows, across 145 distinct
full mints, the path has exactly one print yet `managedNet` is -3%. Those rows are 214 distinct `(mint, decision
time)` observations, not 214 completed trades. By Brisbane date the counts are 31/729 on 5 December and 183/4,293
on 6 December. The file does not identify an owning lane, setup, trading mode or position for these rows. It
supports a label-completion defect, not a named trade's loss or a revised whole-position win rate.

The launch-hour export contains sampled OHLC paths as well as other event records. An OHLC high and low do not
identify which exit was touched first. No exact ordered-print replay is manufactured from that export. The
runner-study export explicitly reports `liveAuthority=false`, indicative route evidence and incomplete quote
coverage. Its peaks and modeled returns are not realized LIVE proceeds. The grade export includes older LIVE
journal entries and finalized positions; no LIVE journal event later than the existing 9301 pipeline cutoff was
found. Position totals are not recomputed from unmatched or partially reconciled receipts.

`docs/forensics/9302-winning-baselines.md` and its app resources remain preservation contracts. The original
private baseline and historical report remain unchanged. Reported 600%/1100% winners are not negated by an
unmatched original receipt; neither a selected winner corpus nor June partial-sale percentages estimate a
whole-position or all-trades win rate.

## 1. Incomplete paths were being taught as completed losses

The former `EdgeTruth9248.managedNet9248` could close an entry-only path at its last observed price and subtract
3% cost. `PerCoinTruth9256.laneNet9274` additionally appended a future timestamp carrying the last price, making
an incomplete tape appear to have reached the full hold. A short rising path could similarly become a completed
positive return. These errors bias both admitted and refused model cohorts.

The replay now keeps completed modeled return, current mark and completion status separate. A stop or trail
requires an actual witnessed observation. A time exit requires a bounded observation at or around the deadline;
the later observation is a coverage witness only, and its future price is never pulled into the earlier horizon.
An entry-only or short open path remains unknown. Invalid or reversed observation clocks cannot publish a
completed return. The existing 5-second entry reaction, entry window, stop 15%, arm 25%, trail 15%, 30-minute hold
and 3% modeled costs remain. This is a modeled print-path result, not an executable quote or a wallet fill.

The underlying trade reader sorts equal chain timestamps by signature, which is not execution ordering. The
replay groups tied observations instead of choosing a convenient signature order. Identical duplicates collapse;
harmless groups can advance when every ordering has the same effect; a fixed target or unique unavoidable stop
can complete when its result is invariant. If entry, first exit or terminal price depends on the unknown order,
the result is AMBIGUOUS_TIME. A previously witnessed completion is retained before later ambiguous observations.
Quiet gaps in a witnessed trade stream are not themselves proof of missing sampled quotes. The on-chain follow
keeps its separate existing cadence-gap rule. Neither OHLC order nor a chain order is fabricated from receipt order.

`LaneGrade9077` applies the same distinction while retaining each lane's own design. It stamps the path basis,
entry, deadline, quote and coverage-witness clocks on its result. `CoinGrades9286`, `FilterLedger9078` through its
existing modeled-return consumer, and native short-hold `LanePocket8934` require those clocks before treating a
lane path as completed managed evidence. A missing later endpoint cannot erase an independently completed early
stop/target, while quarantine, invalid path quality and unreadable evidence still cannot establish a managed
return. A one-hour row does not prove completion of CORE's two-hour, CYCLIC's 90-minute or DIP_HUNTER's six-hour
design. Their finite endpoint research remains explicitly endpoint research, not a completed managed exit;
BLUECHIP's shorter reporting horizon and the crypto endpoint books likewise retain their stated scope.

The intrinsic holding deadline is `actual entry + lane hold`; the reporting horizon can be earlier. Those clocks
are distinct. Delayed-entry MOONSHOT/QUALITY cases reproduced a valid early SL/TP rejected downstream because the
grader stamped the reporting cutoff as the holding deadline. The corrected stamp preserves those early outcomes
while still refusing to call an open shortened report a completed full hold.

Old aggregate path labels cannot be reconstructed into corrected completed outcomes. Their original files and
seed totals are retained as legacy evidence; corrected aggregates use a separate 9308 path basis. Forming trials
retain their unique original identities and old results while awaiting replay. A malformed current snapshot is
reported as unreadable and preserved; it is never silently accepted as an empty successful book.

## 2. Fresh-launch EV omitted neutral outcomes and used later prices

The small fresh-launch ladder included NEITHER outcomes in its denominator but omitted their returns from the
numerator. In a controlled 20-observation cell with six +50% targets, twelve -15% stops and two -10% NEITHER
outcomes, old gross EV was 6%; terminal-aware gross EV is 5%. At 5.5% cost the old code claimed PROVEN and the
corrected code returns NEGATIVE. This reproduces a sign error; the old persisted aggregates do not contain enough
information to assert how many historical cells changed sign.

The small ladder now sums every completed modeled gross outcome. Consumers subtract cost once. The two
first-touch ladders remain +50/-15 and +50/-30; the existing quick-take fractions are unchanged. A source-timed
`LabelMark8386` replaces the untimed cached-price read. Reading a stale price again cannot advance its observation
clock. Post-hour prices cannot trigger in-hour targets, and a post-hour sample only witnesses a nearby boundary:
+5% immediately before the hour and +600% immediately after it produces a +5% NEITHER result, not +600% or TP.

Pending and missing outcomes remain in the cohort. They are neither booked losses nor silently discarded wins.
A positive override or sizing increase must remain positive under the explicit missing-outcome lower bound; a
negative refusal must remain negative when unknown outcomes could change its sign. Otherwise the measured cell
stays LEARNING and existing native/structural paths continue with their own evidence. This bound is not a realized
loss estimate. Original cells remain under `cells_7867`; corrected cells use `cells_9308` with atomic validation.
Interrupted pending identities are not durably resumed by this owner, so their persisted incomplete counts remain
unknown after restart. They are not reclassified as completed outcomes.

The previous 300-cell eviction selected cells by completion count. The complete finite setup vocabulary has 600
combinations; all fit in a bounded book without selectively deleting slow or missing cohorts. NaN/infinite or
out-of-range concentration becomes CONC_NA, not CONC_BROAD. The intentional single-buyer CONC_EARLY treatment,
one observation per mint/hour, structural thresholds and armed-fire behavior are preserved.

## 3. R13 proof could mistake a failed restore for a loaded empty book

Forming restore now validates the complete snapshot before applying any member. Duplicate identities, malformed
counts, impossible clocks and nonfinite totals fail as a whole. `LOAD_FAILED` is distinct from `NOT_LOADED` and
`LOADED`. Failed restore does not enroll new identities over the unreadable source or manufacture proof. A retry
runs on the existing background worker. The legacy file remains untouched and successful migration writes a
separate durable 9308 book.

Missing outcomes previously could be replayed and rewritten repeatedly. A bounded round-robin batch schedules at
most 256 identities per worker pass, retaining incomplete members and giving later identities a turn. Repeating
the same missing outcome preserves its first missing-observation clock and does not change the evidence revision
or enqueue an identical full-book write. These are scheduling and allocation corrections, not altered economics.
The existing global capacity of 20,000 unique identities remains, with capacity refusals explicitly reported;
unknown members are not evicted to make the proof pass.

Automatic diagnostics retain `runtime_health.formingRunProof9302` and add load failure, path basis, capacity,
process-local capacity refusals and per-lane legacy-replay coverage. The three owning PAPER cohorts, 100 completed
minimum, two-SE lower bound, unresolved-matured coverage and durable write requirements remain. Unresolved-matured
overlaps pending/missing and must not be added as another cohort. No pooled count gains R13 authority.

## 4. Unknown launch prices were affirmative evidence

`LaunchPhaseAuthority7401` used 1.0 for the current/recent-peak ratio when no valid current/peak pair existed.
That is affirmative evidence of trading at the high. The ratio now stays unknown until both inputs are finite
positive prices. Its actual consumers already handle a nonfinite value by abstaining from that feature. A real
known ratio of 1.0 remains 1.0, and other valid launch-ignition evidence is retained. Nonfinite five-minute/hour
changes are not rewritten as an observed zero or treated as an infinite crash. Existing cache scope, cascade and
reversal thresholds remain. This does not claim to repair every default-zero field in upstream token providers.

## 5. Retained 9308 repair: history reads performed avoidable queries and could truncate embedded NUL

The 9307 namespace ordering, pending overlay, durability and coherent read/write monitor remain intact.
`OffloadedPrefs8501` now reads a small value in one query and reads small-key `getAll` in one bounded scan, avoiding
per-key metadata/payload round trips. Large values still use 256 KiB chunks. Byte lengths and BLOB substrings are
assembled completely, then decoded using the database's immutable declared encoding. SQLite TEXT length and
substring semantics are not byte semantics; text length also stops at NUL. The old implementation could return a
prefix of a successfully stored NUL-containing value. Short or missing chunks now fail the read rather than
publishing a truncated success. Encoding metadata is cached, not historical payloads.

Full production Store tests cover ordered writes, concurrent reads, failed insert rollback, migration retention,
NUL, Unicode, UTF-16 and large values. Controlled query counts and byte correctness are distinct from Android GC
or elapsed-time claims. See SQLite's primary documentation: https://www.sqlite.org/lang_corefunc.html and
https://www.sqlite.org/nulinstr.html. Overall GC improvement must be measured in one identified running process.

## 6. Retained 9308 repair: source clocks were labeled as completed decisions

`DecisionEpisode8535.native` receives a timestamp captured before the native assessment. It is not an assessment
completion clock. Diagnostic rows now retain that source timestamp explicitly, record callback observation time
separately and leave `nativeCompletedAtMs` null because no exact completion receipt exists at this boundary.
Existing trading-authority timestamps are unchanged. A controlled 120-second assessment/lock interval proves the
source and callback clocks remain distinct. Callback observation is still not executor submission or fill time.

Compact `firstDecisionTiming` continues to mean birth-to-watchlist and watchlist-to-first-launch-decision. It is
not HeardClock's create/PRINT-to-decision. The old 432.6-second PRINT statistic included waiting/expired episodes
and cannot be compared with completed-decision latency or with the compact timing fields. Build version is not a
Git SHA, and cumulative ART counters are compared only within one process; blocking-GC and total GC stay separate.

## Validation and limits

The retained 297-test Cortex/source-model suite passes, including normalized historical winning-position
accounting. New focused tests compile full changed production owners with controlled Android/provider boundaries;
they include the counterexamples above and downstream consumers. These harnesses do not substitute for Android
compilation, the full historical suite, exact-main runtime smoke, signing or the in-place upgrade gate. Every
`Aate9308*` and `Aate9309*` test is in the required CI selection. No gate is removed or weakened. Older source pins superseded by
the corrected implementation retain their original behavior assertions and document the replacement contract.

No repaired phone capture, new live fill or new realized-profit result is inferred from this change. The remaining
runtime comparison must join a real capture to this commit's accepted artifact and preserve full case-sensitive
mint, lane, setup, mode, decision clock and position identity. Partial sales and re-entries stay separate.
