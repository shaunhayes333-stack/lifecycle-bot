# Build 9465 — canonical Mode learning and original paper-close context

## Result and scope

The new `ENTRY_FACTS_9465` book receives the existing canonical **whole-position terminal**. It preserves the original full position/trade/economic-event identity, original entry lane, entry timestamp, frozen scanner source, phase and depth. PAPER and LIVE have separate cohorts. The return is the canonical net result including earlier partials and fees; it is not the last sale slice. Legitimate large outcomes remain uncapped.

The three active local decision readers now require the explicit entry recipe and runtime environment. Cortex uses its supplied decision timestamp. Lifecycle captures its decision clock once, uses an exact known canonical held-position lane, and contributes no Mode bonus while its flat-token lane is unknown. LaneHunter requires supported observed depth and retains the previous +15% ordering formula.

This repairs attribution, continuity and consumed evidence. It does **not** establish that a trading policy meets the owner's weekly target, increase any live score threshold, create a new veto, or change the existing learner's support counts, ±20 score clamp or symmetric ±1.5% non-scratch classification. The 25–200%, >200%, and ≥100× net-return counts are explicit diagnostics.

## Reproduced defects and controls

The baseline in `analysis_9465_mode_learning/before_witness.json` executes the complete original ModeLearning object and the exact original paper writer with controlled Android/position carriers.

| Controlled case | Original result | Fixed owner result |
|---|---|---|
| Five MOONSHOT entries, then cleared paper projection | STANDARD receives all five; MOONSHOT has no data; empty phase; approximately 29.95 million held minutes instead of two | Exact snapshot lane receives the terminal; no default STANDARD cohort; known original phase/source/depth and two-minute clock retained |
| Hour evidence across restart | +5 before restart, 0 after; hour maps absent from wire | UTC entry-hour maps survive the actual codec and restart; supplied decision clock is independent of local timezone |
| Five unknown-depth winners | Missing/NaN depth becomes the `100k+` bucket; an observed large pool receives +7 | Missing depth contributes no bucket evidence or preferred-depth rank |
| Five −20% losses | Automatic legacy health check replaces all five with an empty book | All five verified new-cohort losses remain, sum −100%; health and maturity do not erase evidence |
| Whole position with earlier partial proceeds 1.10 SOL and final proceeds 0.20 SOL on original 1 SOL cost | The removed Mode writer could grade the final remainder slice (−60%) | Canonical whole result +30% is recorded once; a nonterminal partial is not a terminal lesson |

These are controlled owner witnesses, not reconstructed installed Mode coefficients. No installed `mode_learning_v2` payload was available.

## Existing ownership and durability

`ModeLearning9465` is one additional consumer in `CanonicalFinalizedTradeBus6464`; `FinalizedBusConsumerBridge6465.deliverToMode9465` uses the existing retry/exclusion path. It is subject to the existing exact economic proof, eligibility, quarantine and learning-epoch rules. Missing frozen entry evidence retries during the existing grace period, then remains an explicit coverage exclusion. A later watchlist state cannot substitute for it.

**Superseded integration assumption:** the earlier receipt said “The writer runs under the existing terminal worker.” Final source review showed initial canonical delivery and commit callbacks can run synchronously on the sale caller. The actual pending-9465 owner fixture performed two book reads and one commit inline.

The corrected bus defers only `ModeLearning9465` before its durable ACK lookup unless the existing canonical retry worker has entered an explicit synchronous scope. The Mode adapter also checks this boundary. That same worker, using its existing 31-second retry schedule, serializes book changes and commits the book, full evidence row and exact receipt together through `LearningPersistence.commitOnce8090`. No worker or queue was added. The scope is removed/restored in `finally`, never spans a suspension, and uses no thread-name heuristic. Other consumers keep their original inline path. It acknowledges only committed or already committed receipts. Each retry reads the durable book, so loss of the caller's ACK cannot overwrite a committed observation. The receipt key retains the full identity with collision-safe encoding, including malformed UTF-16; it is not a hash-only identifier. There is no lifetime resident ID set or second outcome worker.

The receipt evidence contains recipe, epoch, runtime, original position/trade/event/mint/lane, original entry time, terminal time, UTC hour, available scanner/phase/depth, whole net percentage/SOL and explicit capacity coverage. Unknown components remain unknown. Scanner keys use the same source precedence as the actual entry capture; price-feed identifiers and later compounded exit-source tags are not substituted.

Restoration is handed off by the existing `LearningPersistence.init` IO completion callback **after** `loadAll` returns and its database work has released. `ModeLearning.init` no longer adds a synchronous new-book database read. `currentStoreReady9465` holds both hydration and recording while an import awaits restart. Decision readers do not perform database I/O. The existing immutable entry owner can release an old closed snapshot from RAM because its durable original remains available; the Mode consumer uses that exact position key.

## Original paper frame

The audit classified **33 executable lines containing 40 `ts.position` property reads** after the paper close had already cleared the projection. The individual classifications are in `post_clear_read_classification.csv`; the scoped source delta is `paper_tail_changes.diff.gz` (lossless compressed original).

The original `pos` reference has mutable lane, policy and peak fields. The repair therefore takes a private pre-clear copy, freezes the canonical original lane and opening time, and gives the separate journal path its own copy. Later clearing or journal mutation cannot replace the private learning frame. The learning tails read that frame and the actual captured close timestamp. The source census has zero remaining post-clear `ts.position` reads in these tails.

The final sale's remaining cost stays explicitly separate from original whole-position economics. TradeRecord's slice fields retain the canonical remaining cost. WalletPositionLock now releases that proved remaining exposure instead of reading zero from the cleared projection; the shutdown branch returns before this ordinary-close tail, and TradeAuthorizer's release does not make a second WalletPositionLock release. The payout calculation and existing finalization/sell owners are unchanged by this tranche.

This is not a claim that every other legacy tail feature recipe has been replaced. Existing close-time features and other learners' label definitions outside the identified clear-state reads remain separate audit work.

## Legacy preservation and N228

The old `mode_learning_v2` working book remains readable as **LEGACY_UNATTRIBUTED_V2**. Before a compatibility save, reset or automatic clear can replace its original payload, `archiveLegacy9465` commits one immutable original copy to `mode_learning_legacy_archive_9465`. An archive write failure prevents erasing the original bytes. Automatic legacy health clearing never clears the new entry-fact book. The existing explicit `LearningEpoch8164` reset starts a new active cohort; pre-epoch terminals cannot teach it again. Startup Best/Worst logs are explicitly labelled legacy/unattributed.

The old BotService aggregate export was not purely a local report. Every sync sent cumulative legacy totals with invented NEUTRAL/MID context to `CollectiveLearning.uploadModePerformance`, whose SQL **added the whole totals again**. N228 supersedes only that BotService hook. All local and remote historical data, other collective feeds, and their readers remain intact. The new entry-fact cohort is not sent through the unqualified old remote schema. A compatible idempotent per-receipt remote schema and repair of prior pooled remote data remain OPEN. No network operation was performed for this audit or patch.

## Verification

- **26/26 actual-owner JUnit tests passed**, 0.382 seconds in the final run (`tests.log`). These cover whole/partial distinction, mode/lane isolation, exact frozen source schema, unknown features, phase conflict, UTC/restart, loss/tail retention, identity/proof conflicts, duplicate/restart/import, failed reads/commits, lost ACK, corrupt checkpoint, delimiter/surrogate identity, cell/key capacity, explicit epoch reset, concurrent delivery, and the source wiring.
- `consumer_receipt.json` executes the exact production Mode bridge adapter with the complete actual Mode owner, actual lane/epoch/proof functions and the exact restore-completion handoff. It covers missing entry/identity, partial versus whole terminal, both modes, unavailable commit, lost ACK, durable entry reload after resident cleanup, repeated delivery, automatic clear versus explicit epoch, archive failure, startup before readiness, and import-held hydration/delivery.
- `git diff --check` is clean for the owned regions.
- Independent `/root/runner_learning` review passed for terminal identity/proof/sign/epoch, entry provenance, UTC, unknowns, atomic receipts/retry/import, snapshot lifetime and old-writer removal. Its scope is source and fixture review.

The host fixture controls Android preferences, SQLite transaction services and snapshot storage. It does **not** execute the entire asynchronous terminal bus or full Android Executor. Required Android/integration gates remain the parent build's responsibility; no local result is presented as installed-device acceptance.

## Bounded memory and serialization receipt

The production limits are 128 cohorts, 32 phase and 64 source cells per cohort, 256 UTF-16 units per phase/source key, 128 per lane, and **64 Ki UTF-16 units total across phase/source keys**. Four depth buckets and 24 UTC hours remain fixed. Admission to these storage budgets is outcome-independent. Over-budget features are explicit capacity-unknown, never truncated into another key; the original full terminal evidence remains durable. This is a storage limit, not a trading refusal.

Measured with OpenJDK 21 object instrumentation; all traversed reference fields were accessible. The 30-cohort scale fixture is illustrative, not an observation of the installed population. The two 128-cohort fixtures exercise maximum cell count and maximum accepted label length separately; they are not a proof that every possible object layout has identical bytes.

| Host fixture | Feature cells | Retained increment | Serialized UTF-8 bytes | Complete record allocation / mean time, excluding real disk |
|---|---:|---:|---:|---:|
| 30 cohorts, short keys | 3,720 | 497,912 B | 58,095 B | 5,656,909 B / 5.84 ms |
| 128 cohorts, all cell caps, short keys | 15,872 | 2,124,024 B | 247,704 B | 24,000,273 B / 14.84 ms |
| 128 cohorts, 256-unit non-Latin feature keys and 128-unit lanes, total key budget full | 3,840 | 772,328 B | 317,524 B | 9,448,983 B / 6.38 ms |

Compatible decision reads measured approximately 0.141–0.961 microseconds and 80–356 allocated bytes per call in these fixtures. The whole-book checkpoint has a measurable off-thread allocation cost, especially at the cell cap; this is documented rather than described as a memory reduction. The immutable archive adds the exact original legacy payload and preference overhead; its installed size is unmeasured because the payload was absent. These measurements are not Android retained-heap or GC measurements.

The paper-frame repair adds one additional short-lived `Position` copy per ordinary paper sell so the private learning frame and the mutable journal carrier cannot alias. This per-close carrier cost is separate from the Mode object-graph measurements above; it adds no lifetime retained position/receipt collection.

## Reproduction and evidence

Run `prepare.py`, `run_tests.py`, then `run_receipts.py` in this directory. `extraction.json` records source hashes and the exact extraction boundary; `test_scope.json` identifies compiled sources. `manifest.json` records the frozen owner scope, hashes, test totals, memory results, source anchors and limitations. The complete outputs remain in `tests.log`, `consumer_receipt.json`, `heap_receipt.json`, `post_clear_read_classification.csv` and `paper_tail_changes.diff.gz` (lossless compressed original).

Visibility-only preflight (before the later integration controls): the UTC-hour helper is private because all three actual calls are internal to ModeLearning. That refreshed actual-owner suite was **23/23 passing (0.367s)**; the final suite is **26/26 (0.382s)**; this visibility-only change does not alter features or outcomes.

## Final execution-thread integration correction

`dispatch_receipt.json` executes verbatim production inline delivery, retry, worker-context and Mode adapter bodies with controlled registry/SQLite/ACK/scheduler services. The before fixture removes only the new permission/quota guards from the pending 9465 integration; it is not a claim about published 9464. Initial Mode book access falls from **two reads and one commit to zero reads and zero commits**. Worker delivery commits the original +250% envelope once even when the caller supplies a later mutated -20% copy. The other control consumer still runs inline and is not repeated. Direct unscoped Mode delivery abstains. Retry/readiness/read failure, lost durable ACK plus restart, durable ACK replay, nested exceptions and cross-thread context isolation pass. The platform scheduler runs on a separate host thread; its original 31-second delay/backoff is controlled to avoid wall waits. This does not claim full Android/asynchronous bus execution. The Mode cohort heap and recipe measurements are unchanged; the scoped permission adds no retained outcome queue.

## Final cold-backlog bound and handoff

The same existing retry worker now selects at most **32 pending Mode attempts** and permits at most **one Mode book attempt per pass**. Its scope uses the existing `LiveFirst9269.holds9453("mode_entry9465", 31_000L, path=false)` pressure policy. The temporary batch retains at most 32 envelope references and no new pending queue. The existing retry deadlines preserve progression past temporary failures; existing owner eligibility and original terminal time prioritize current eligible evidence/new arrivals. This scheduling never converts pressure or quota into an exclusion, ACK or failed-delivery label. One real attempted read/commit failure retains ordinary backoff. All other consumers retain their original delivery order and behavior.

A Mode-only handoff check after `retryRunning=false` closes the worker-exit arrival race. Exact worker-function fixtures inject publication (1) after the final pending scan before reset, (2) after reset before recheck, and (3) after recheck. Each creates exactly one next worker, performs zero inline Mode book I/O and records both the original winner and losing control once. Exception and nested-scope controls clear the permission. Repository JVM tests explicitly save, set and restore the existing LiveFirst test-mode override, avoiding dependence on host-only stubs or Android defaults.

The installed 9464 report has 2,870 retained closed positions (line 28),5,451 bus envelopes with standard peers processed 13 / excluded 5,438 (line 3771), and five session completions (line 27). These are distinct populations. The new Mode-eligible backlog cannot be reconstructed without the original current entry/proof tuples; it is **unknown**. The report's historical 9446 OOM stack (lines4–8) names this same retry loop, so off-thread execution alone was not accepted as a sufficient resource fix.

`resource_worker_receipt.json` exercises the actual new worker/batch/Mode owner with a deliberately synthetic 5,451-envelope shape: 5,438 pre-epoch records, 13 eligible records, two missing-entry controls and one later arrival, against a full 128-cohort book. This is a controlled sensitivity, not installed history. It records all 14 known outcomes—seven wins, five losses and two scratches—with three 25–200%, four above 200%, and two at least 100x. Raw sum 22,795.5 percentage points is only a test invariant, not a trading result. Both unknown-entry controls remain unknown and are excluded only after the existing 120-second grace. The later arrival is recorded on the next pass.

The pressure-held pass has zero Mode book reads/commits. No pass exceeds 32 Mode deliveries or one book attempt. Full synthetic legacy cleanup takes 184 additional 31-second passes; eligible outcomes finish in the first 14 of those passes. The measured largest worker pass allocates 32,940,408 bytes and takes 107.47ms on OpenJDK21; total across those passes is 702,892,416 allocated bytes. These include the controlled canonical loop and max-cell Mode book; they are host fixture measurements with SQLite/ACK services controlled, not Android heap peaks or guaranteed production maxima. The source bound prevents a single burst of thousands of book rewrites and applies the existing slower pressure cadence without deleting evidence.

Final independent review by `runner_learning`: **PASS**, no concrete blocker. The reviewer verified the frozen bus/bridge hashes, sole production worker-permission callsite, cleanup/early guards, one-book reserve, 32-envelope batch, unchanged original-envelope identity and other-consumer path, all three handoff arrival controls, and all 184 synthetic resource passes. Scope remains source plus inspected host fixtures; the full Android release gate remains separate. The durable peer receipt is `analysis_9465_semantics/mode_peer_review_runner_learning.json`.
