# Automatic per-coin diagnostics, build 5.0.9302

## Delivery state

Local collection is implemented. Installing this build starts a small capture every five minutes while the bot runtime is active. The first automatic capture is delayed by one minute so startup can finish. The Pipeline Health screen also has **Automatic diagnostics → Capture now** and **Save / delivery → Save latest to Downloads**.

Remote delivery is **off by default**. There is no direct Android-to-ChatGPT ingestion endpoint in this project. A scheduled ChatGPT review can read files already available to it; scheduling a review does not grant access to files on the phone.

An optional route is implemented using the application's existing authenticated Turso connection:

1. The app captures bounded, sanitized evidence locally.
2. After the owner confirms the exact configured private database destination in the app, it uploads to the dedicated `operator_diagnostic_snapshots_9302` table.
3. An authorized reader uses `ci/read_auto_diagnostics_9302.py` with an explicitly provisioned **read-only** database token and retrieves the snapshots for a specific diagnostic device ID.
4. A ChatGPT scheduled review can then analyze those retrieved files when its execution environment has that authorized reader configuration and access.

The currently configured source default hostname is `superbrain-shaunhayes333-stack.aws-ap-northeast-1.turso.io`. The diagnostic code does not assume that this destination belongs to the operator. The app displays the currently configured destination, and consent is pinned to its full HTTPS origin. A change of destination prevents upload until the new destination is authorized. The already-connected client's origin must also match.

The development session did **not** authenticate to this database or verify its ownership. Automatic approval review rejected attempts to read the schema using the existing embedded credential, including the later attempt after broad access authorization. No authenticated read or upload was completed; the connection remains blocked pending database-specific ownership and credential authorization. The reader never reads, extracts or decodes embedded credentials. No private diagnostic data is committed to this public repository.

## What each capture means

Each gzip file contains independent JSON lines with a header and a completion receipt. It is a bounded sample, not a complete session or lifetime export.

| Row kind | Evidence | Limits and interpretation |
| --- | --- | --- |
| `capture` | Build, collection timestamp, random persistent diagnostic device ID, process ID, runtime generation/state/mode and capture-session start | Runtime mode does not substitute for a historical row's own mode. |
| `runtime_health` | Approximate cumulative ART allocation/GC counters, heap, CPU, phase/executor event counts and bounded cycle/first-decision/fill timing rings | Compare counter deltas only within the same process ID. Event counts are not unique trades. No full diagnostic report or learner rebuild runs. |
| `decision_episode` | Full case-sensitive mint, lane, candidate version, episode source timestamps, setup, native source/receipt clocks and result, admission mode/timestamp, sized admission costs/net/margin, trace hash, FDG result, stages and later label receipt | At most 256 recent in-memory episodes. Source times are not stage-completion times. Mode and economics belong to admission; executor quotes and complete gate inputs are not inferred. Stage mode is explicitly marked unrecorded. |
| `journal_row` | Full mint, original mode/lane, position ID, economic event ID, operation ID, partial sequence, signature, proof state, amounts, fees, proceeds, basis and raw token quantities | At most 128 raw recent receipts, including potentially invalid accounting rows. A broadcast is not a finalized fill. Missing earlier buys or partials cannot be treated as zero. |
| `later_labeled_observation` | Selected existing edge/research evidence with original decision timestamp, horizon, observations and available precursor/quality fields | At most 24 complete rows from the last 64 KiB of each source. A future-price label is explicitly not executed profit. |
| `source_window` | Original source size and exact byte window read | Exposes missing files and incomplete history. Partial first/last lines are not exported. |
| `capture_end` | Actual rows written, row omissions from the byte limit, time-budget status and completeness limitations | A missing footer means an incomplete capture, which the reader rejects. |

There are no pooled trading grades or lane-performance conclusions in this export. Every trading observation retains its own token/decision or position identity. Research predictions, later outcomes, paper evidence and live receipts remain distinguishable.

The `captureSessionStartedAtMs` boundary is the existing pipeline collector's session/reset boundary. It is named accordingly; it is not invented from the newest trade or assumed to be lifetime history. A zero/unknown start produces an unknown `inCaptureSession` value.

## Runtime bounds

Collection uses one dedicated low-priority worker, with no overlap and a one-request manual queue. The existing admission episode retains only its already-available mode and primitive economics; there is no new trace serialization or I/O per decision. The decision source copies a bounded snapshot only when requested. The journal accessor takes the last 128 rows under its existing lock before allocating copied records; it does not copy or validate the whole journal.

The output ceiling is 384 KiB before compression. Complete rows are omitted when the budget would be exceeded, and the final receipt records omissions. Collection stops adding rows when its two-second budget is reached. Optional source reads each seek directly to at most the last 64 KiB. The worker never builds the large Pipeline Health report, exports the full data bank, scans a complete SQLite database or trains a model.

From 9309, `waiting_snapshot` and `waiting_undecided` rows also expose a bounded prefix of the existing HeardClock open map. This is a weak, non-atomic process sample: at most 256 rows older than the five-second target, at most 20,000 inspected entries, and a 25 ms sub-budget within the existing capture deadline. The read does not sweep, expire, nudge, flush a writer or touch SQLite. Exact full-mint/source/heard-time identity is retained; lane, mode, setup and candidate version are null. The nudge marker records an attempted dispatch, never callback success or a completed decision. Approximate open sizes, inspected/waiting-in-inspected counts, concurrent omissions, selection order and stop reason are explicit. Waiting rows precede episodes and share the same byte ceiling; the footer distinguishes rows selected from rows written. A missing sample or zero written rows cannot establish that the process had no waiting coins. See [the lifecycle and sampling contract](9309-heard-clock-lifecycle.md).

Local retention is at most 24 hours, 288 captures and 32 MiB, whichever bound is reached first. The same single worker removes abandoned partial capture files at app startup, before another capture, and during stopped-bot maintenance; it cannot delete an active capture stream. Cleanup streams directory entries and processes at most 512 incomplete captures per maintenance run. An abnormal backlog or failed deletion stops new capture creation until the next cleanup succeeds. Local source journals and learners are not deleted by this retention. A disconnected reader can therefore miss retained-window data; a later capture is not evidence that the missed interval had no trades.

An episode's later label is attached by the existing labeler to the newest matching mint and lane, without a candidate version or original decision timestamp. The export therefore records `laterLabelMatch=LATEST_MINT_LANE_NOT_EXACT_EPISODE`, keeps the label receipt's observed time separately, leaves its source decision time unknown and explicitly denies an exact episode/outcome match. Admission economics and the later label cannot be treated as one proven trade outcome.

The native, final-gate, ticket, executor and close callbacks retain their supplied source timestamps as primitives. These are the latest callback source values for that candidate version, not stage-completion times or a separate execution-attempt identity. An executor-stage event is explicitly not proof of a confirmed fill. Raw journal position/operation/signature receipts remain necessary to establish a landed trade and reconcile partial sales.

The 5.0.9308 clock clarification preserves the existing `nativeAtMs` value and adds the explicit alias `nativeAssessmentSourceAtMs`. The native producer supplies `SpecialistBrainBridge7542.Snapshot.evaluatedAtMs`, captured before the expensive native assessment. It does not establish when the result became available. `nativeAtClock` names this distinction. A separate diagnostic-only `nativeObservedAtMs` is captured at the start of the episode's native callback body, after acquiring its monitor and before episode lookup or score formatting. It proves receipt at that boundary, which may follow other assessment observers and a lock wait; it is neither the call-site time nor the exact assessment completion time. `nativeCompletedAtMs` stays null. The old authoritative native snapshot time and every trading/learning timestamp are unchanged.

`decisionAtMs` is also retained for compatibility, with `episodeOpenedSourceAtMs` and `decisionClock` identifying it as the first source time recorded for the episode. It is not the first completed lane decision. `lastObservedAtMs` retains the latest callback's supplied source time, with `lastObservedClock` stating that it is not a receipt clock. A repeated native callback updates the native source/receipt pair for the same mint, lane and candidate version without replacing the episode's opening time or admission economics. Do not subtract these source clocks to claim end-to-end decision latency. The existing HeardClock and completed-launch timing metrics remain separate; the reader does not derive decision latency from episode stage fields.

The 5.0.9303 follow-up retains schema 9302 and adds a separate `runtime_health.formingRunProof9302` object. It reports the sampling clock, loaded state, book/written revisions, outstanding persistence and queued/running writer separately. Each of the three eligible lanes has its actual unique-paper count, mean net return, `mean - 2 SE` lower bound, pending/missing/unresolved-matured counts, evidence revision, statistical result, durability and combined trial proof. Empty means and lower bounds are null. `NOT_LOADED` has no invented zero-count lane records and does not trigger a file load. Old pooled research is explicitly non-authoritative. The same fixed three-lane status has an independent full-report line outside the older 900-character clipping path.

This diagnostic read uses the existing book monitor so the three lane records share one book revision. Warm scalar evidence is reused; cold or expired evidence checks at most the existing 20,000 identities per lane without copying entries or price paths. It never grades, starts workers, loads files or queues writes. Formatting happens after releasing the monitor. A writer that finishes after the atomic durable-revision read can leave this sample conservatively showing an outstanding write; the next sample observes completion. Per-lane evidence revisions can precede the book revision when an unchanged cached lane is reused, matching the existing live consumer. A passing trial is managed PAPER-path evidence, not realized profit, and clears only its chase heuristic; current executable costs and the other trade gates still apply.

After explicit upload consent, a single existing-budget HTTP batch sends up to three retained pending captures. Each snapshot has an immutable device/name key and inserts idempotently. A successful statement receipt advances the upload cursor; failures leave files available for retry. Network work has a twelve-second coroutine timeout and uses the existing client's eight-second HTTP timeout. Upload never opens or refreshes the collective connection on the trading path. Remote retention deletes only this diagnostic device's rows in the new disposable snapshot table after seven days.

## Privacy and authorization

The export schema excludes configuration, wallet addresses, private keys, mnemonics, API credentials, arbitrary files and complete database dumps. It contains trading transaction signatures and amounts because those are needed for finality and per-position reconciliation. Free text is scrubbed for configured secrets, credential assignments, bearer tokens, JWTs and URLs. Research nested keys resembling credentials, wallet information or URLs are excluded. The remote route remains separate from the existing hive-sharing switch.

An upload receipt proves only that the private database accepted snapshots. It does not prove that ChatGPT retrieved them. The screen says that a separate reader connection is required.

## Reader

The Python reader uses only the standard library and makes SELECT requests only. It refuses credentialed HTTP origins, non-HTTPS origins, unexpected ports, paths/queries/fragments and redirects. It caps response and decompression sizes, checks snapshot identity and build/time/device metadata, and refuses to overwrite different bytes under the same snapshot name.

For an existing local capture:

```bash
python3 ci/read_auto_diagnostics_9302.py --input /path/to/aate_auto_diagnostics_123.jsonl.gz
```

For a remote connection, provision `AATE_DIAGNOSTICS_TURSO_URL` and `AATE_DIAGNOSTICS_TURSO_READ_TOKEN` through the environment's private configuration. Do not paste credentials into commands, reports, chats or git files. The user must authorize that connection separately.

```bash
python3 ci/read_auto_diagnostics_9302.py --remote --list-instances
python3 ci/read_auto_diagnostics_9302.py --remote --instance <diagnostic-device-id> --since-ms <cursor> --output-dir /private/diagnostics
```

Read at most 24 snapshots per request. After saving a page, advance the cursor to one millisecond after its largest verified `capturedAtMs`, then request another page if needed. Keep the cursor with the review's durable state. Do not recalculate a cursor from a file modification timestamp or suppress a failed page.

The command prints only file receipts and coverage metadata. It does not calculate win rate, EV or net profit from sampled rows. An analysis must reconcile each live position's original buy, all partial sells, terminal proceeds, fees and finality. If those receipts are absent, report the missing evidence and use the full data-bank export.

## Verification

`Aate9302AutoDiagnosticsTest` exercises origin pinning, secret removal, complete-row byte limiting, bounded tail reads with partial lines, raw per-position receipts, session boundaries and the distinction between later labels and executed profit. `ci/test_auto_diagnostics_9302.py` exercises the reader's size/schema checks, preserved identities, explicit credentials, read-only operations and immutable downloaded files.

The HTTP receipt format is checked against the upstream [libSQL HTTP API v2 specification](https://github.com/tursodatabase/libsql/blob/main/docs/HTTP_V2_SPEC.md). The application's existing batch parser can include an additional successful close acknowledgement; diagnostic delivery accepts that trailing receipt while requiring successful results for every statement.

The actual phone-to-database-to-chat route still needs an authorized live connection and an observed upload/read receipt before it can be called operational.

The ART fields use the units and availability defined by [Android Debug runtime statistics](https://developer.android.com/reference/android/os/Debug#getRuntimeStat(java.lang.String)): GC times are cumulative milliseconds, allocations are cumulative bytes, and missing values remain null. A capture has no fabricated GC percentage; the reader can derive a window share from two captures with the same process identity and monotonic elapsed times.
