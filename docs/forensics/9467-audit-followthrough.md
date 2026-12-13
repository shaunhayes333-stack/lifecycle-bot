# AATE audit follow-through — 13 December 2026

## Scope and conclusion

The WXMR inventory correction is one area of the wider AATE audit. It does not close the trading, learning, memory, accounting or release backlog. This follow-through reconciles the complete current register, checks the actual latest-main build, and continues local corrections without publishing code or submitting transactions.

The audited main commit is `c28d35808f29143007da325c9a78e0835b72e8f0`, version 9465. All prior WXMR changes remain in the local working tree. The existing 9464 installed report is evidence about 9464; it does not demonstrate that later source corrections have worked on the phone. The suffix 9467 in this local work identifies the correction and tests, not an installed or accepted release.

## The complete register, with its limits

The baseline inventory preserves 317 current stable IDs: the original 87 and N01–N230. It also preserves 47 historical closure-review IDs and the two numeric continuations 9433/9434, for 366 retained rows. Each row retains its original text, status, closure requirement, exact ledger line, and current disposition. The twenty grouped recovery mappings overlap existing work and are not counted again.

| Baseline current classification | IDs | Interpretation |
|---|---:|---|
| Demonstrated source mechanism still uncorrected | 2 | N209 and N225 are the conservative confirmed set. This does not certify every other implementation. |
| Source work present, wider validation or operation still open | 221 | Includes repairs, diagnostic work and policy changes. Source presence does not establish phone, economic or performance acceptance. |
| Evidence, investigation, compatibility or target still open | 75 | Includes unresolved implementation investigations and operating requirements. These are not automatically distinct production bugs. |
| Narrow historical closure supported | 19 | A bounded historical build, integration, audit or decision obligation; no blanket current-release acceptance. |

These counts describe overlapping obligations, not 317 independent current bugs. A later continuation can supersede an earlier mechanism while leaving the original operating requirement open. The historical 47 are retained review obligations; their implementation owners were not all freshly re-audited in this pass. The baseline inventory is deliberately preserved unchanged. Local follow-through results are recorded separately so they cannot silently rewrite the evidence.

## Latest main failed its release gate

The actual GitHub Build run is **49032862803**, job **150820737352**, against the exact audited commit. It failed the required regression selection and the complete historical suite.

| Executed CI selection | Result |
|---|---|
| Required regression selection | 5,783 tests, 9 failures |
| Complete historical suite | 2,353 suites, 12,896 tests, 19 failures, zero errors or skips |
| Historical identity comparison | 19 new or changed failures; zero missing or skipped baseline methods |
| Separate runtime smoke run 49032862834 | Passed; this does not override the failed regression gate |

The required selection overlaps the historical suite and must not be added to its population. The emitted APK is explicitly named `AATE_v5.0.9465_UNVERIFIED_TESTS_FAILED`. The old compile blockers had already been corrected; these are subsequently executed assertion failures. Nineteen failing test methods are not nineteen assumed production defects.

The complete test-results ZIP was downloaded through the read-only artifact interface and its SHA-256 verified: `43325b89f7293d3a53874f73d83dfac20fb63e1e4ee0aadaa4f7026d759be2237`. The original XML, failure messages, job-log excerpt and triage are retained. No remote rerun was triggered.

## Corrections and validation recorded in this pass

### Historical test contracts

Sixteen failures were source assertions that still named superseded code. Their original repository identities and behavioral assertions are retained. The corrected assertions check the current contract:

- The specialist snapshot carries the hunter identity alongside the original and effective ownership snapshots.
- The birth resolver retains create-frame source-clock provenance separately from an API record, with chain-proof precedence.
- Live profit comparisons use matching current and peak return units; they do not require the old mixed-unit variable names.
- Raw loss confirmation still runs independently, before the ordinary profit branch. The existing catastrophe, hard-risk and protective ticket rules remain.
- The tail still passes through the funding filter. Its ordinary floor comparison has matching units, and missing proof cannot prolong the ordinary hold.
- The resolved cheat-sheet authority is shared by the native witness, setup clock and final refusal branch. A source assertion cannot demand the obsolete second read.

The source-binding harness reproduces all sixteen failures on unchanged main and passes all sixteen with these corrections. Seven are complete source-only methods; nine are source-only projections from mixed methods. No production owner is compiled by this particular harness. The unchanged behavioral assertions remain in the repository and this result does not certify a full Android rerun.

### Mode learning capacity fixture

The positive overflow fixture supplied a 129-character lane but no asset tag. The actual envelope default calls `AssetClass.fromLane`; that artificial lane is `UNKNOWN`. The production Mode guard correctly rejects it before storage. The real canonical producer carries an event or retained-entry asset tag before using the fallback.

The fixture now explicitly carries `SOLANA_TOKEN`. Its original identity remains. Additional controls cover every unknown/non-Solana asset, exact positive/negative/scratch receipts across restart, duplicate delivery, no serving authority from overflow, preservation of ordinary loss history, and the inclusive 128-character boundary. No Mode production rule, schema, archive or reset behavior changed.

The actual-owner baseline reproduces the failure: 27/28 pass, with only the original capacity method failing. The corrected focused suite passes 31/31: 28 repository behavioral tests, one source-wiring check and two independent actual-asset witnesses. Twelve relevant production snapshots are identical before and after. Android persistence and ambient platform boundaries are explicitly controlled. The historical committed 26/26 host claim is superseded for this case; its unavailable adapter implementation prevents a precise retrospective explanation of that disagreement.

### Two historical LIVE runner fixtures

The remaining behavioral failures supplied historical mutable percentages without the current open LIVE lot's typed return proof. `LifecycleEvidence8189` now requires a compatible current/peak return pair before treating a peak as proven. `RunnerLive8153` correctly rejects unknown return units before reaching its separate uncorroborated-print test. The old positive fixtures therefore never reached the behavior they intended to test.

The corrected methods retain their original identities and control assertions and use the existing `LiveProfitFixture9465`. That helper writes the actual canonical position map under its lock/revision discipline, places an exact-lot and quantity-bound held quote, and calls the real ratchet. It does not fabricate a typed-return result. New controls check absent proof, a quote for another lot, a fresh uncorroborated high, accepted proof, green-floor release, emergency bypass and the existing regret count. A missing-proof case still has a valid indicative price so it does not accidentally exercise price repair. The accepted-proof promotion fixture sits clearly above the unchanged threshold, avoiding binary floating-point cancellation in its fee calculation; the original pure threshold controls remain.

The exact-main baseline reproduces both original substantive failures. The corrected run passes **2/2 complete selected methods**, including the unexpected-boundary checks. Every production source and non-test Kotlin input is identical between those two runs. The focused harness executes the complete two selected test methods and their helpers with actual position, quote, typed witness, hold, runner, stop and protective-classifier logic. Whole-book canonical mutation, Android persistence, market providers and unrelated scheduler work are outside the witness. Unexpected provider or persistence calls fail the harness. No production exit rule was changed for either fixture.

### N229: the established-lane liquidity refusal

This is a separate production correction, beyond the test-fixture repairs. On pinned main, the native liquidity owner can pass the current physical liquidity floor and then refuse QUALITY, BLUECHIP or DIP_HUNTER solely because its historical endpoint band says `CLOSE`. That endpoint mean does not establish what the lane's own ordered exit would have done, and the call did not carry the current mint, fired setup, market, mode or original liquidity observation.

The additive correction treats that statistic as a proposal requiring the existing bounded path-evidence book. Both sides of the comparison are scoped to the same current lane, mode, fired setup, SOLANA_SPOT market, liquidity band and lane recipe. Every trial retains its full mint. The book still generalizes over distinct tokens; a newly discovered token does not need a prior winning trade on itself.

The context must match the exact current liquidity scalar and a provider/chain observation with its original timestamp. The decision is at most five seconds old and the underlying observation at most 120 seconds old. Missing, stale, future, cross-market, cross-mode, mismatched-mint or composite-setup context cannot certify this learned refusal. The remaining native checks still run. Unknown liquidity, physical floors, the existing live $500 floor, current pool safety, positive learned/managed openings and runner-lane behavior retain their existing rules.

Qualification reuses `LearnedDoorProof9310`: at least fifty distinct completed mint observations on each side, no missing matured member, adverse refused outcomes beyond the existing uncertainty bound, separation from admitted outcomes, and a durable authority revision. Ordinary admissions continue unchanged; the additional scoped comparator is enrolled only when the admitted decision's final setup matches the currently fired setup. Broad historical admitted rows and endpoint sums cannot certify it. Pending old-recipe trials cannot be relabelled with a future exit recipe. Three immutable recipe identities are cached; no independent observation or proof store is introduced.

Review found and corrected two additional composition problems. DIP_HUNTER appends `basis=ROW_REF_8535` to its native reason. The qualified-negative recognizer now permits that exact existing annotation, so the generic floor waiver cannot erase a properly qualified adverse verdict. Arbitrary suffixes, wrong lanes and invalid band labels do not acquire qualification. The earlier scoped proof key establishes the relationship to the current liquidity band; the reason recognizer does not independently recompute it. A later QUALITY/BLUE_CHIP toolkit rescue used different liquidity prefixes and could reopen the new qualified refusal; an exact guard now preserves it before the rescue. Ordinary soft rescue retains its existing conditions.

The focused actual-owner run passes **41/41**: eighteen repository regression methods, twenty-one runtime cases, and two existing source-wiring methods. The pinned-main differential produces five expected contract failures and six passing controls. Three failures establish the old endpoint-only CLOSE, one for each established lane. Two show why the old toolkit bridge must also change to preserve the newly qualified reason; they do not imply that old main already emitted that new reason. Sixteen preservation checks also pass: thirteen safety/model owners are byte-identical, and all three complete scorer bodies match after removing only the added context plumbing.

A controlled path witness illustrates the defect. Both sequences end at 80 after an entry mark of 100. `100 → 130 → 80` reaches the modeled target first; `100 → 80 → 130 → 80` reaches an observed adverse stop first. The actual ordered grader returns +22% versus −23% for QUALITY/BLUECHIP and +17% versus −23% for DIP_HUNTER, including its modeled 3% cost. The endpoint-only statistic sees the same losing final price. These are synthetic causal controls, not executed trades or estimates of the phone's missed profit.

The harness compiles the actual gate, context validation, proof qualification/enrollment/composition, complete path grader, completion rules and bounded proof book. Native scorer wiring is source-checked; full native scorer classes and the Android app are not compiled. Explicit adapters supply ambient runtime state, endpoint statistics, observation transport, classifier output and checkpoint availability. The frozen inputs, compiler diagnostics and source/extraction hashes disclose that boundary. **N229 is locally source-corrected with focused verification; full Android and installed acceptance remain open.**

## Substantive work that remains open

| Area and stable IDs | What is established | What completion still requires |
|---|---|---|
| Ordered forward labels — N225 | The active recipe chooses the whole-window stop before an earlier profit exit. Actual unchanged recipe controls collapse distinct event orders to the same −23% estimate. | A separately versioned ordered recipe and compatible capture, checkpoint, both writers, retained loaders, model epoch, training, replay and serving. Preserve missing evidence and actual stop-first losses. |
| Setup/context contribution accounting — N209 | First-context deduplication loses compatible cap/liquidity/age/mode contributions. The earlier proposed correction remains withheld because of its measured retained-memory increase. | Exact bounded contribution identity, retained-data replay and memory evidence. Changed aggregate verdicts alone do not authorize entries. |
| Learned exit-vector compatibility — N226 | A unit change cannot safely reuse the historical feature/label/weight contract. Delivery evidence prevents assuming the model is globally unserved. | Version features, labels and coefficients together; compare the challenger with frozen current serving on causal held-out examples. |
| Remote Mode migration — N228, related N223 | The old cumulative remote export has been stopped. Local typed-entry learning and complete remote historical repair are different obligations. | Idempotent epoch/recipe/receipt/delta schema and explicit handling of incompatible historical rows. No remote rewrite is performed here. |
| Heap and protective latency — N203/N204, R01/D01/X02 | Source reductions exist, but the current installed evidence still shows material retained memory and blocking GC. The embedded heap map belongs to an earlier process/build. | Equal-work same-process allocation/retention evidence and exact source-to-decision-to-send/finality timings, while retaining protective exit priority. |
| Hunter and lane execution joins — N216/N224 | Four current dispatches lack joined candidate rows. Enabled buyers alone do not establish working, profitable lane paths. | Full-mint source/native/setup/qualification/ticket/fill/learner joins, including explicit missing states. |
| Whole-position economics and stop-fill coverage — A01/N214 | Report and return-unit corrections do not reconcile every wallet flow or establish universal stop-fill producer coverage. | Original position principal, every signed slice and fee, current raw remainder and canonical terminal receipt. |
| WXMR actual classification — N230 | The local coverage/heal correction distinguishes authority and reports actual outcomes. Historical prefix warnings and 44 kicks do not supply a current complete owner-bound raw balance. | Full-mint current owner evidence, observed balance, lot/receipt generation and actual recovery disposition. No dust or inventory status is invented. |
| Own-token stop composition and legacy plans — N196/N215 and documented residuals | Own-swing clipping and doctrine composition require separate policy evaluation; legacy plan and principal-funding readers have unresolved compatibility/coverage obligations. | Controlled token-level policy replay with available-at-decision evidence, partials, fees, capital constraints and executable timing. No stop widening or global profit-rule retuning is performed here. |
| Realized weekly trading objectives — N215 | Source fixes and favorable later price paths do not establish the required realized winners. | Complete original-position signed outcomes, feasible capital/concurrency, lane/setup entry coverage and after-cost realized target attainment. |

### Why a one-line label repair is insufficient

The N225 witness compiles the complete unchanged `ForwardLabelRecipe9043` and `FrozenEdgeTarget9043`. Three synthetic paths—profit-line breach before later loss, stop before later runner, and a reordered path with the same final price and extrema—all receive −23% under the default estimate. Supplying a −70% stop fill changes all three to −73%; it does not restore chronology.

The same current target recipe accepts both −23% and +37% under its existing identity. Consequently, replacing the scalar calculation while retaining its recipe tag would silently mix different meanings. The active labeler has a normal writer and a vanished-stop writer. Edge, Tree, Mind, seven replayed ledgers, strategy research and live consumers all participate in the compatibility chain. Current retained summaries do not reconstruct every ordered trigger, quote, fill or partial. This defect remains explicitly open, with its producer/loader/consumer map and exact code references retained.

These are synthetic causal controls, not claims of actual executed returns. No historical loss is relabelled as a win, no old model inherits unearned new authority, and no missing path is filled with an invented quote.

## Verification record

| Check | Baseline / final result | What the result establishes |
|---|---|---|
| Exact-main Android historical CI | 12,896 tests, 19 failures | The existing main release is unaccepted. This remote result is unchanged. |
| Sixteen historical source contracts | 16 failures reproduced; 16/16 corrected bindings pass | Seven complete source-only methods and nine source-only projections. No production owner is compiled by this check. |
| Mode capacity and retained learning | Original capacity failure reproduced; 31/31 corrected focused checks pass | Actual Mode/asset/receipt/worker behavior with explicit storage and platform adapters. |
| Two historical LIVE runner fixtures | 2/2 original failures reproduced; 2/2 corrected complete selected methods pass | Actual quote, quantity, typed-return, hold, runner and protective owner logic with documented ambient boundaries. |
| N229 liquidity and final toolkit composition | Five expected baseline contract failures, six controls pass; 41/41 corrected checks pass | Eighteen app methods, twenty-one runtime owner cases and two historical source bindings; full app/scorer classes are not compiled. |
| N229 source preservation | 16/16 checks pass | Thirteen safety/model owners unchanged; three whole scorer bodies unchanged beyond context plumbing. |
| Original test identities | 1,072/1,072 retained in affected existing files; 52 added across the local patch | No original test identity deleted or renamed. This is enumeration, not execution of 1,124 tests. |
| Static gates | Locked rules, static calls, authority, lane identity, economic units, Kotlin return syntax and method budget pass | Repository source checks only. The lane scan retains its documented known normalizer; it does not claim that all identity debt is resolved. |
| N225 ordering and recipe compatibility | Defect reproduced in unchanged actual owners | The full ordered-label migration remains open; no labels or serving models changed. |

These populations overlap. They are deliberately not summed into a single total or represented as the complete historical Android suite. The final source-binding inputs include the final production toolkit guard. Frozen baseline and corrected inputs, method identities, hashes, compiler output, adapter boundaries and logs are retained in the review kit. Earlier diagnostic failures and superseded scope receipts remain distinguishable from accepted local results.

## Review boundaries

The previous WXMR production files remain byte-identical to their reviewed local correction. Ownership, current raw-balance verification, canonical financial receipts and protective exit authority remain separate from the new learned-entry qualification work. Historical tests and receipts are retained rather than deleted.

Local JVM and source-binding results have explicit scopes. A passing focused harness is not an accepted Android APK, current phone memory measurement, proof of completed recovery, or proof of improved realized trading. This environment has no configured Android SDK for the full app build. The patched full Android suite and installed acceptance remain open; no code was published to obtain a remote build.

No code was pushed, no PR or external message was submitted, no remote build was dispatched, and no wallet transaction was signed or submitted.

## Exact current code references

The following anchors refer to the frozen local working tree, based on the audited commit. Each is a single declaration or check; the review manifest also retains repository-relative paths for applying the patch.

| Responsibility | File | Line |
|---|---|---:|
| Current liquidity context | [LaneAgeLiquidityTruth8140.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LaneAgeLiquidityTruth8140.kt) | 28 |
| Exact identity, source and clock checks | [LaneAgeLiquidityTruth8140.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LaneAgeLiquidityTruth8140.kt) | 48 |
| Established-lane statistical CLOSE qualification | [LaneAgeLiquidityTruth8140.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/LaneAgeLiquidityTruth8140.kt) | 234 |
| Compatible comparator key | [PerCoinTruth9256.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt) | 173 |
| Durable existing-book qualification | [PerCoinTruth9256.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt) | 190 |
| Pending old-recipe protection | [PerCoinTruth9256.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt) | 259 |
| Exact composed-refusal recognition | [PerCoinTruth9256.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt) | 202 |
| Ordinary plus scoped admitted enrollment | [PerCoinTruth9256.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/PerCoinTruth9256.kt) | 598 |
| Current fired-setup capture | [SpecialistBrainBridge7542.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/SpecialistBrainBridge7542.kt) | 89 |
| Actual admission comparator call | [CandidateAdmission8136.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CandidateAdmission8136.kt) | 2338 |
| Final toolkit rescue preserves qualified refusal | [BotService.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/BotService.kt) | 14224 |
| QUALITY native gate context | [QualityTraderAI.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/v3/scoring/QualityTraderAI.kt) | 288 |
| BLUECHIP native gate context | [BlueChipTraderAI.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/v3/scoring/BlueChipTraderAI.kt) | 682 |
| DIP_HUNTER native gate context | [DipHunterAI.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/v3/scoring/DipHunterAI.kt) | 332 |
| Ordered-path regression | [Aate9467LiquidityPathAuthorityTest.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/Aate9467LiquidityPathAuthorityTest.kt) | 62 |
| Qualified refusal and retained toolkit wiring regression | [Aate9467LiquidityPathAuthorityTest.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/Aate9467LiquidityPathAuthorityTest.kt) | 200 |
| Mode capacity fixture | [Aate9465ModeLearningTest.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/Aate9465ModeLearningTest.kt) | 200 |
| LIVE hold fixture | [Aate8189ExitBankingTest.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/Aate8189ExitBankingTest.kt) | 69 |
| LIVE promotion fixture | [Aate8521RunnerCapabilityTest.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/Aate8521RunnerCapabilityTest.kt) | 86 |
| Still-open N225 active outcome recipe | [ForwardLabelRecipe9043.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/ForwardLabelRecipe9043.kt) | 35 |

## Preserved ownership, balance and exit authorities

Seventeen exact production guard anchors are retained in the verification receipt. Each quoted guard still occurs verbatim in the audited base. Eleven financial/exit owner files were also checked byte-for-byte against that base. These are preservation facts; they do not claim a live-wallet or whole-app runtime audit. Principal anchors are:

| Invariant | File | Line |
|---|---|---:|
| Bot evidence is required and owner-manual holdings are excluded | [ReconcileClassifier8144.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/ReconcileClassifier8144.kt) | 172 |
| An existing open owner prevents creation of a second protective row | [CanonicalPositionAuthority6441.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPositionAuthority6441.kt) | 1435 |
| An existing funded protective row prevents duplicate protective ownership | [CanonicalPositionAuthority6441.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/CanonicalPositionAuthority6441.kt) | 1436 |
| Snapshot proof must belong to the same nonblank owner | [WalletHoldingRead8527.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/WalletHoldingRead8527.kt) | 19 |
| Snapshot proof uses its original positive observation time and bounded age | [WalletHoldingRead8527.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/WalletHoldingRead8527.kt) | 20 |
| An unresolved signed sale blocks recovery | [WalletHoldingRead8527.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/WalletHoldingRead8527.kt) | 38 |
| After a sale, proof must match the exact mint and owner | [WalletHoldingRead8527.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/WalletHoldingRead8527.kt) | 40 |
| After a sale, proof quantity and decimal scale must match | [WalletHoldingRead8527.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/WalletHoldingRead8527.kt) | 41 |
| After a sale, proof must be newer than that sale and still fresh | [WalletHoldingRead8527.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/WalletHoldingRead8527.kt) | 42 |
| Protective ranks cannot be held or budget-clamped by the exit arbiter | [ExitTruthArbiter8144.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/ExitTruthArbiter8144.kt) | 127 |
| Protective ranks take the exit ticket ahead of other tranches | [ExitTruthArbiter8144.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/ExitTruthArbiter8144.kt) | 211 |
| Recovery-lock basis hydration yields to a risk exit | [Executor.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt) | 28699 |
| Emergency priority remains reason-based and independent of learners | [ProtectiveExitClass7807.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/sell/ProtectiveExitClass7807.kt) | 141 |
| Indeterminate wallet state without acceptable balance authority returns waiting before broadcast | [Executor.kt](sandbox:/workspace/scratch/2d495003cd3f/lifecycle-bot/lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt) | 28960 |

## Delivery and release status

The complete CSV retains every original ledger row and remaining closure requirement.
The immutable baseline JSON and ten original source documents are retained separately
from this continuation. No historical status is silently rewritten by the local work.

The cumulative patch targets a clean checkout of the audited main commit and already
includes the prior WXMR correction. The original WXMR review kit is preserved inside
the new review archive. Source changes, tests and this report are also present locally
in the repository; no release version was bumped.

Main was rechecked read-only at completion and remained
`c28d35808f29143007da325c9a78e0835b72e8f0`. Its failed
[Build 49032862803](https://github.com/shaunhayes333-stack/lifecycle-bot/actions/runs/49032862803)
remains the authoritative recorded full-suite result. Local correction and focused
verification are complete for the stated scope. Android compilation, the complete
patched historical suite, installed acceptance, current WXMR classification, and the
remaining trading/learning/memory/accounting obligations remain open.


## Authorized main-build continuation — 13 December 2026

After the local audit delivery, the owner explicitly requested main-branch builds on GitHub. That instruction supersedes this report's earlier no-push scope; those earlier statements describe the completed local-only stage. Wallet transactions remain prohibited. Both version authorities now identify 5.0.9467 (versionCode9967). The required CI selection includes the new Aate9466 and Aate9467 classes; every prior selection and the full historical comparator remain intact.

The cumulative source changes and all preserved test identities are the publication candidate. No accepted release is claimed in this source checkpoint. Exact publishing commit, full/required test results, signer and APK hash, predecessor/version comparison, API35 upgrade verdict and same-commit runtime result must be verified from the completed workflow before delivery. Existing installed-evidence and broader unresolved audit obligations remain open.
