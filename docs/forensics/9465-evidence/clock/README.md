# 9465 source and decision clock repair

Baseline: f08f4a02466ffa306dc793c0b90671837f9abeec (installed 9464). These are pending source changes in the shared 9465 worktree, not an installed-phone performance claim.

## Verified defects and narrow changes

**Decoded program create time was discarded at the birth handoff.** `HeliusCurveTape8354.creates8840` decoded `CreateEvent8840.timestampSec` and sent it to LaunchFacts, but sent only receipt `nowMs` to AdmissionBirth. The canonical consumer then treated arrival as the creation witness. An authenticated create delivered two hours late therefore looked seconds old. The producer now passes the decoded seconds to the existing birth owner. HeardClock still receives arrival time.

**A supplied feature decision clock was replaced inside its stage read.** `LanePlaybook7907.featuresUnmemoized8399(ts, nowMs)` called the wall-clock-only stage wrapper while other parts of that frame used `nowMs`. The wrapper now accepts the caller clock, with the same wall-clock default, and the playbook supplies it. No phase, stage, setup, score, age-window, liquidity or economics threshold changed.

### Provenance and compatibility

The existing create-frame map retains one immutable `{birthMs, chainTime}` value per mint. The same 8,000-entry bound, earliest-witness choice and oldest-tenth retirement remain. A same-time valid source can improve provenance; a later receipt or source cannot replace an older witness. No second mint map or event history was added.

Program seconds are accepted only from the existing minimum epoch through the receipt second. Validation occurs before multiplication. Missing/old-layout, future, negative, millisecond-as-second, too-early and overflowing values retain arrival fallback. A valid source may be substantially older than receipt; there is no new one-hour source acceptance limit. Seconds are estimated event time, not millisecond-precise wall-clock time.

AdmissionBirth and LaunchBirth distinguish `PROGRAM_CREATE_TIME_9465` from `CREATE_FRAME`. Canonical birth distinguishes it from `PUMP_CREATE_EVENT` fallback. Main Kotlin source-name consumers were reviewed: canonical cache publication now explicitly includes the new source, and the tie rank preserves direct-source preference. Launch-window eligibility uses age/kind, not a source-name allowlist. LaunchPhase and AdmissionRunnerTrace copy names into diagnostics. Existing serialized trace source strings remain readable.

The create-frame map has no serializer/restore reader. Other persistent birth/history formats are unchanged. LaunchHour retains its existing `INSERT OR IGNORE` birth operation and one-hour recording eligibility. Previously recorded rows, prices, labels and frozen decision witnesses are not rewritten. An old source remains old at canonical admission and does not become a new first-hour observation.

## Before/after and controls

The host fixture compiles complete AdmissionBirth and Canonical source. It extracts the exact CreateEvent decoder, authenticated Helius create producer and LaunchBirth reader. Android, provider, persistence and other services are explicit boundaries. The external Base58 codec is a standard host boundary; app tests use the app dependency. The stage probe executes the exact playbook stage call and actual public wrapper with other feature services represented by clock-capture boundaries. This is a handoff test, not a historical trading replay.

| Fixture | Baseline | Repaired | Preserved behavior |
|---|---:|---:|---|
| Create delivered 20.5 s late; decision 9 s after receipt | age 9,000 ms | age 29,500 ms | heard clock remains receipt |
| Create delivered 2 h + 0.5 s late | age 9,000 ms | age 7,209,500 ms | existing 180 s window says PAST_WINDOW |
| Timely create within receipt second | age 9,000 ms | age 9,500 ms | remains IN_WINDOW; source has second precision |
| Missing/future/negative/wrong-unit/overflow timestamp | arrival fallback | same arrival fallback | never reported as precise program time |
| Unrelated/unbracketed program logs | no birth | no birth | authentication still required |
| Feature decision two hours before wall clock | about 240.17 min | exactly 120 min | provider/stage use decision clock |

`baseline/probe.jsonl` and `fixed/probe.jsonl` give exact clocks. Processes run at different wall times; compare their identical relative scenarios, not absolute timestamps across runs.

`Aate9465BirthClockTest`: **9/9 host tests pass**, including decoded producer/consumer time, old/timely sources, invalid inputs, unsupported programs, duplicate order, provenance upgrades, older proof priority and immutable prior witness values. `Aate9465FeatureClockTest` adds a full app feature/stage regression and source/history pins; it is added for application JVM CI, not reported as executed by the limited host fixture. The existing 9217 supply-before-create ordering pin now names the typed insertion call.

## Heap receipt

The maximum fixture asserts exactly 8,000 distinct 44-character synthetic mint keys. OpenJDK 21 Instrumentation measures the identity-deduplicated graph rooted at AdmissionBirth static fields; no reference fields were inaccessible.

| Host retained graph | Baseline | Repaired |
|---|---:|---:|
| Bytes | 1,218,208 | 1,218,272 |
| Objects | 32,012 | 32,014 |
| Per-value shallow bytes | boxed Long: 24 | CreateFrame9465: 24 |

The measured difference is **64 bytes**, the shared source-name constant. The earlier conservative 64 KB estimate was not the measured result. This is host layout, not an Android heap receipt. There is no new per-mint map, string, historical receipt or unbounded pool. SetupBand's rejected growth remains excluded.

Reproduction: `run_probe.sh baseline`, `run_probe.sh fixed`, `test_birth.sh`, `measure_heap.sh`. Source snapshots, hashes, logs and class inventories accompany this file.

## Bank consistency evidence and limits

The fresh research bank contains 191,191 physical rows. Among 31,561 rows with finite precursor age and matching delivered-flow cutoff, 1,685 rows/165 mints contain an executed-event window more than five seconds older than reported age. BuyerFlowEvidence9056 defines span as cutoff minus oldest accepted source event. This flags clock consistency; it does not causally assign all165 mints to this producer defect.

For **HShqjTr9csf8eatpqt24QiMMH7LkwzxihcSZPPmUpump**, SHITCOIN/NONE, decision **1797092665213 (13 Dec 02:24:25.213 Brisbane)**, research line188003: age8,705ms versus signed flow span24,213ms. Its raw create payload/receipt is not retained, so an exact token birth correction is not inferred. Its POST_PUMP_FADE also is not disproved by youth: recorded local runup172.19%, peak ratio0.6565 and drawdown34.35% support rollover. No phase threshold changed.

**CfJS9BktWjhdnbmkmQhCLb88khQt98Vi5krAmrg3pump** is a failed control. A later near-peak local window cannot refute phase's retained session peak, developer selling and separate reversal inputs; the exact trigger was not exported. **DQcsAX9sepoiMbGtQb6cNLq3tbJaUxvztZFovVCHpump** has stronger new-buyer/print counts than some runners and still fails its observed early barrier path. High-flow averages do not justify a generic buy rule.

The observed **3YfpedYZsR3TpjoUnexgMUyQd9RDNaSsXVACMm41pump** early runner stays distinct from those controls and from similarly prefixed3Yfwx. Its original entry and later diagnostic entry differ. Early barriers are not wallet fills or executable profits. Exact cases: `../current_metric_cases.csv`; span census: `../birth_vs_executed_window.json`.

The full research census found zero exported native-signal, flow-receipt or flow-cutoff clocks after their decisions. The source handoff defect is proven by source and owner probe; this is not a claim of observed future leakage in the bank. Correct clock forwarding also does not make every mutable TokenState field an immutable as-of snapshot.

## Current source anchors

- `network/HeliusCurveTape8354.kt:688`, `creates8840`: decoded seconds forwarded, receipt retained.
- `engine/truth/AdmissionBirth8144.kt:140`, `createFrame9465`: validation/fallback; `:146`, `putCreateFrame9465`: bound/earliest witness; `:159`, `noteCreateFrame8144`: source versus receipt.
- `engine/truth/CanonicalTokenBirthTime7440.kt:71`, `candidates8418`: typed source; `:97`, cache publication; `:127`, tie rank.
- `engine/truth/LaunchBirth8169.kt:121`, `launchBirth8169`: atomic source read.
- `engine/TokenMetricStageRouter.kt:58`, `snapshot`: caller clock.
- `engine/cortex/LanePlaybook7907.kt:896`, `featuresUnmemoized8399`: forwards decision clock.

Line numbers are the shared worktree before integration; hashes are in `manifest.json`.
