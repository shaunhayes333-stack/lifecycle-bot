# Reconciliation provenance diagnostics — 9324 continuation

Base source: `7b8a2a430eab9afa25577add088fc6ac3dd3a87f` (published 5.0.9323). This is a source-only diagnostic continuation. No version, observer, acceptance gate or accounting rule changes.

## Why the extra fields are needed

The exact 9321 runtime run `47805180002` ended its 155,436 ms execution window with `forensicCurrent=false`. The retained completed sample had zero deltas, but newer journal replays and canonical inventory had already advanced. The old log did not identify the requested, compared, finished and completed revisions for each pass.

The journal publisher's `replayOk=false failures=null` fields referred to the replay withheld by a stale proof, rather than the raw replay result. Those fields alone cannot identify a replay error or a dropped wake. No additional dropped-wake defect was established from that artifact.

## Exact scope

`ForensicReconciliation6635` records one immutable diagnostic frame after a claimed pass finishes: the existing requested key, actual compared replay revision, already-read finish key, coherence/publication outcomes, and monotonic start/finish times. A late recording from an older owner cannot replace a later owner's frame.

The existing health capture supplies its already-read completed, published, before and after keys. Formatting names changed components as `journal`, `position`, `receipt` or `cash`; it separately identifies a missing completed pass, changed publication, unavailable key or movement during capture. A compact `recon9324[...]` field appears early enough for the unchanged 520-character failure excerpt. Full captured keys appear in `reconKeys9324[...]` later in the same health line.

The pass classification describes the recorded pass only. A prior published pass is not proof that its values remain current. Unknown, stale, incomplete and real failed accounting retain their original verdicts.

No journal/list/ledger/receipt reads were added. The hot pass stores references to existing key strings plus primitive timing/outcome fields; key decomposition and strings are created only during existing health/report captures. There is no added lock, worker, retry, timer, log emission or gate. The accounting comparison, currentness predicate and publication fence are byte-identical.

One retained source guard, `Aate7501ForensicPrecomputedReuseTest.unchanged_guard_is_not_conditional_on_missing_precomputed_replay`, now follows the final key captured once before publication. Its identity and earlier requirements remain; it additionally requires exactly two state-key reads in that owner section.

## Verification

The host witness compiled the complete frozen and instrumented forensic/publication owners. External stores and replay input were explicit controlled boundaries; this is not an Android or device result.

| Control | Result |
| --- | --- |
| Current successful pass | Same published proof and all accounting values |
| Each of four changed key components | Same stale rejection; exact changed component named |
| Incomplete pass | Same unpublished, unknown proof |
| Superseded pass | Same rejected publication; requested/row/finish identities retained |
| Current genuine discrepancy | Same current failed verdict and money delta |
| External source reads | Exact counts identical in all eight cases |
| Original health fields | Byte-identical in all eight cases after removing added diagnostic fields |
| Focused and retained publication tests | 38 passed; five new diagnostic methods |

The five new methods also verify movement during health capture, preservation of the existing money fields within the witness excerpt, and rejection of a late older diagnostic record.

The JSON companion records source hashes, unchanged authority-block hashes, each scenario's read counts and result, and the JUnit receipt. Exact Android compilation and runtime acceptance remain open for any successor containing this patch. This instrumentation does not claim to fix N58 or phone GC.
