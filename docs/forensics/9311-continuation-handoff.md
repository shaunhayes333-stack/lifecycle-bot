# AATE 5.0.9311 repair handoff

Source checkpoint: 7 December 2026, Australia/Brisbane. Base: published main `ac936754eec89060e7960e0cbff263e8549ccaf2` (5.0.9310). During release preparation, main advanced to `70ef6dca36951c1234d202e7922d21b11ca39fdd` with a correction to the same checkpoint assertion. Its capture, serializer delegation and publication checks are retained alongside the executable schema check; the release is based on that new head. This document travels with the 9311 repair source. The release artifact must independently identify this exact commit and pass all required acceptance jobs.

## Scope and evidence

The owner's priority is protective exit handoff, then armed launch verdicts, preserving verified whole-position winners and fixing related reproduced defects. The newest recovered 04:39 capture is **9309**, not 9310 or 9311. Its SHA-256 is `f83e2d46e1891c82505e8ef98afcd3783bd09674c5b14c64ee8c23c2686378aa`.

OPSEC records 201.5 seconds before `Executor.liveSell`, then 5.3 seconds to send and 4.0 seconds to confirmation. This is not a measured 201.5-second dispatcher wait: upstream request checks, leases and deferrals also precede that executor clock. FOLD records an immediate executor call, then 53.9 seconds to send and 118.6 seconds total. PQSB's supplied later journal row records 73,289 ms heard-to-decision and 2,591 ms decision-to-confirmed buy. The named unjudged launch fires had original 25-second windows. Blocking GC is 58% cumulative in the report; no named-event GC cause is asserted.

The complete identified-item register remains `docs/forensics/9310-full-audit-ledger.md`: **101 current findings/checks, 47 retained numbered historical items**, earlier recovery mappings and all-lane ownership. New source contracts do not close outstanding device, fill, cost or economic acceptance requirements.

## Repairs delivered in source

| Area | Corrected owner behavior | Preservation requirement |
| --- | --- | --- |
| Protective handoff | One active flight per full position, mint, runtime generation and mode; original lot passed explicitly; duplicates coalesce until completion; stronger catastrophe intent requires its own proof; separate dispatch/proof/request clocks. | Same-position partials remain eligible. Fresh post-trigger independent ≥2× contradiction still refuses; existing held quantity, venue, lease and finality checks remain. |
| Armed-event scheduling | Generic three/five-second cutoffs no longer discard a valid named fire early. Wait uses that exact event's original remaining window; runner identity comes from its original pick. | No window renewal, extra concurrency or gate waiver. Ordinary work retains its previous budgets. |
| Bounded task ownership | Metadata, LP, prewarm, optional echo and migration queues report rejection; cleanup belongs to the exact pending/running task. Migration cooldown starts at actual read start. | Existing queue bounds and cadence; a rejected optional echo cannot change primary signed bytes or block the primary send. |
| Copy delivery and results | Unseen signals survive through protected intake/publication; immutable signal evidence follows the sealed entry and exact pending position; terminal canonical whole-position results commit once per wallet/mode. | Observation is not a fill. Partials and re-entries remain separate; unreadable evidence stays unknown and original bytes are retained. |
| Migrated price provenance | A proven completed curve cannot outvote a current migrated venue through an old cached observation; source, venue and clock remain together. | Unknown provenance, non-Solana assets, independent DEX/vault/quote observations and raw historical records remain distinct. |
| Decision-price diagnostics | The BUY trace carries its ticket's approved price/reference identity separately from the raw mutable call mark. | Approved price selection is unchanged; no tiny-price or return clamp; legacy unproven references stay unknown. |
| Allocation | Stage reads retain the required tail while counting all relevant real observations; buyer top-three concentration avoids a full sort. | Exact ordering/arithmetic and immediate visibility of new history; no stale caches or changed trading thresholds. |
| Carried CI failure | The superseded checkpoint writer assertion now checks current serializer delegation and executes the preserved value schema. | Original restore assertion and all historical tests remain; no failed test is excluded. |

The source rules are pinned in the same build: R22–R28, bringing `locked_rules.json` to 28 rules. DATA_MAP 5.0.9311 records the counterexamples, preserved contracts and evidence limits. The required Android test selection includes every `Aate9311*` test.

## Focused validation at source checkpoint

These scopes overlap; they must not be added together and presented as a count of unique full Android tests. JVM tests use documented Android, provider, runtime or persistence boundary adapters where required. They neither broadcast transactions nor fabricate confirmations.

| Scope | Result | Receipt/note |
| --- | ---: | --- |
| Protective owner and extracted asynchronous service paths | 26 passed | `9311-exit-handoff.md`; includes original 4/5 failing baseline and the separately reproduced STOP→CATASTROPHE race. |
| Original armed-event window, exact runner payload and actual bounded waiter | 13 passed | `9311-launch-dispatch.md`; ten new window/identity cases plus three retained runner cases. |
| Metadata/LP/prewarm/echo queues | 7 passed, plus 4 controlled dequeue races | `9311-queue-claim-validation.md`. |
| Migration read lifecycle | 14 passed | `9311-learning-continuation.md`. |
| Migration mark provenance | 12 passed | Same note; original retired-curve counterexamples retained. |
| BUY reference plus retained trace/quote tests | 24 passed | Same note; includes 675 identical original/repaired approved-price selections and separate original-owner diagnostic counterexample. |
| Allocation and exact decision inputs | 10 passed | `9311-runtime-continuation.md`; randomized histories/wallets and 2,000 actual stage projections. |
| Copy owner, signal, outcome and promotion-restart chain | 32 passed | `9311-copy-continuation.md`; includes original 20→0 callback overwrite and exact durable recovery. |
| Full production offloaded Store with real SQLite | 42 passed | 37 existing tests plus 5 strict evidence-read tests; missing, corrupt, failed, typed, pending, large Unicode and NUL cases. |
| Current learned-door production owner harness | 40 passed | Migration/learning note; explicit external boundaries. |
| Repository Cortex pure-model runner | 303 passed | Includes checkpoint schema, restore and concurrency preservation. |
| Revised checkpoint test method and original decoder | 3 passed | Exact-method harness; does not claim all methods of the broader signed-transaction suite ran locally. |

The final source manifest records the exact file hashes tested before publishing. Full Android compilation and required/historical suites remain authoritative integration gates.

## Historical winner and reference preservation

HZaq's actual buy, two partials and final sale reconcile to 89,183,588,923 raw token units, 0.051700 SOL basis and 0.0698704 SOL proceeds. That is approximately +35.14584% on the journal basis. The canonical net is separately +0.0178869 SOL. Neither the last partial, the final sale alone nor a later price peak replaces the whole-position outcome. Sanitized test identities preserve the numbers without inventing historical Copy attribution. Earlier 600%/1100% winner fixtures remain in the historical suite.

GV4's raw journal records -0.002872125 SOL / -5.5553675048%; its canonical net is separately -0.003140847 SOL. The original ExecTrace source reproduces the reported scale of erroneous fill-vs-decision percentage under a controlled wrong-reference input. The recovered historical rows do not identify the original near-zero writer. A corrected source test is not proof that that exact historical cause has been recovered.

## Release and continuation requirements

The 9310 build run `47684902313` compiled and signed its APK but failed required and historical tests on the same stale serializer assertion; it is not an accepted release. Runtime run `47684902314` passed for that exact prior commit. The 9311 release must pass compilation, required regressions, complete historical comparison, signing, prior-install upgrade order/signer checks, emulator upgrade and its own exact-commit runtime job before an artifact is described as accepted.

After release, the next matching device capture must join protective trigger → queued → worker → proof → requestSell → liveSell → send → confirmation by full position. Preserve all attempts and deferrals. For the two unjudged fires, join exact original opportunity → slot → full cycle → lane verdict → sealed attempt; an expired or safety-refused event is not a missing verdict. Measure current-process GC/allocation and queue latency under comparable workload, without substituting synthetic microbenchmarks for phone evidence.

FOLD's within-executor send delay remains open until its builder/send stages are joined. QI's actual no-quote failure, Optus's missing pool mapping and MoneyMon's deferred safety proof remain separate cases. Do not open all three gates to manufacture activity. Continue the existing authorized monitor and repair task from the repository ledger and newly available diagnostics, preserving current work and branch leases. If actual access or approval is blocked, record the precise boundary rather than silently ending in a read-only report.


## Android integration continuation — N15

Build 47691890582 on 57a95189e5be843e3532d2ae3469486a2c0ef654 passed release compilation and signing but failed required unit-test compilation at Aate9311CopyOutcomeTest.kt:237 (public nullable property from a separate Kotlin module cannot be smart-cast). Runtime 47691890700 passed. The test now captures the restored immutable evidence once with requireNotNull and retains both wallet/time assertions, the source equality and negative/legacy decoding checks. A separate-module Kotlin witness reproduced the original compiler error and passed four repaired cases (valid, absent, wrong wallet, wrong time); it is not the Android suite. Diagnostic artifact 16006279344 SHA-256 7ca70d3a8ee212276316f0d6ca0945040a7e0101e5607ed8534035c4bb76abae. No production trading code, gates, signing or version authority changed. Exact successor Android, complete historical, upgrade and runtime acceptance remain mandatory; no accepted APK yet.
