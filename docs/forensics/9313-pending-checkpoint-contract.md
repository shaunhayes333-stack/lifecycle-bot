# 9313 pending checkpoint transport and durability

Baseline: published 9312, `0bbea37fa690a6f4c7560f655c9c49fb4ff1e6c0`. This repair concerns the forward labeler's research observations and terminal outbox. It does not change trade entry, exit, sizing, market proof, numerical labels, or learning weights.

## Confirmed defect and its evidence boundary

`ForwardReturnLabeler7731.encodePending7735` could write a valid pending book that the same owner's restore path could not read. The writer streamed up to 6,000 observations into `gzip8401:` text without a matching size contract. Restoration and terminal cleanup subsequently passed that text through the generic Cortex graph reader, whose limits were 1,500,000 packed characters and 6,000,000 decoded characters. Those graph limits protect a different owner from excessive graph inflation and remain necessary.

The reproduction extracted the actual `Obs` declaration, observation-state encoder, pending encoder, label-evidence codec, and checkpoint codec from the published source. These are constructed fixtures; no original phone checkpoint was recovered.

| Actual encoder workload | Rows | Decoded characters | Packed characters | Published source's own reader |
| --- | ---: | ---: | ---: | --- |
| Default observations, no optional leaf snapshots | 6,000 | 9,011,999 | 161,601 | Rejected at the 6,000,000-character graph limit |
| Shaped observations; 173 rows with scale arrays | 2,756 | 6,431,202 | 321,717 | Rejected at the same limit |
| Shaped observations; all rows with scale arrays | 6,000 | 15,224,080 | 656,189 | Rejected at the same limit |

The default 6,000-row case does not call the optional leaf adapters. It is sufficient to reproduce the contract mismatch without assuming the size of an edge or expert snapshot. The 2,756-row fixture uses the count seen in the emulator report, but its contents are synthetic. The serializer and its numerical formatting remain unchanged in this repair.

The relevant source changes are independently identifiable: `b0a59f2a64c04ef25d282738a11e19413b186d56` (8521, 3 November 2026) tied pending persistence to the 6,000-row capacity; `9c47909ea426fb5ac551451b4697cbe5fa880ef7` (8661, 10 November 2026) introduced the bounded generic reader. These identify the incompatible contracts, not the cause of any particular phone incident.

The 9311 seeded PAPER emulator reported 304,098 ms of blocking GC during 618 seconds of uptime, approximately 4,880 MB/min of allocation, and roughly 10,421 KB per labeler run. Its before-restart report showed 2,756 pending observations; the later report showed `restored7735=0`. That association makes the owner worth investigating, but the absent raw checkpoint prevents attributing that restart outcome to this defect. Neither that emulator workload nor this local reproduction establishes the cause of the user's phone GC, OPSEC delay, FOLD send latency, or missed launch verdicts.

## Explicit pending transport contract

The pending book now has a separate bounded row transport. The generic graph reader and its historical caps are unchanged.

| Pending limit | Value | What is counted |
| --- | ---: | --- |
| Rows | 6,000 | Existing pending-book capacity |
| One decoded row | 65,536 characters | Kotlin/Java UTF-16 string length |
| Decoded book | 33,554,432 characters | Rows plus separators |
| Packed value | 8,388,608 characters | ASCII Base64 text including `gzip8401:` |

These are resource budgets, not mathematical maxima of arbitrary free text or a promise that every possible 6,000-observation book fits. The 9.0-million and 15.2-million-character representative books fit. An additional synthetic stress fixture populated both 256-sample windows, both 64-row low histories, all scale arrays, and explicit 96-column/24-column optional leaf payloads. It produced 226,600,546 decoded and 111,503,621 packed characters, with a largest row of 37,899 characters. It exceeds the supported aggregate and packed budgets and must remain unavailable without replacing the previous durable checkpoint. Its optional leaf shapes are stress inputs, not production maximum bounds or captured market data.

Increasing the pending budget to fit that extreme would force a 512 MB process to retain an impractically large encoded preference string. This repair therefore refuses the oversized transport atomically; it does not truncate observations or discard learning rows. If real retained books exceed the explicit budget, a separate chunked storage design is required. The refusal and the resident observations remain visible to their owner.

`packRows8521` streams rows through gzip and Base64 into a capped ASCII output buffer. Row count, row length, aggregate length, and ambiguous embedded separators are checked as rows are produced. The encoded cap is enforced before buffer growth, including compression finalization and Base64 padding. The writer does not first produce an unrestricted compressed byte array and then discover that its encoded value is too large. Empty checkpoints preserve the existing empty-value cleanup contract.

`validatedPendingRows9313` first validates the entire immutable input, including bounds, Base64 alphabet/padding, gzip EOF/CRC, and absence of trailing transport data. That pass has no owner callbacks. It then returns a visitor that reads the same input row by row. The two passes avoid a second complete decoded book, a full `split` list, a Base64 substring, and a decoded compressed-byte array. The reader accepts historical plain rows, the single-member `gzip8401:` format emitted by the existing writers, and the valid unpadded Base64 previously accepted by the decoder. The epoch, row fields, and legacy semantic row handling remain unchanged.

Transport validation precedes changes to `pending`, `lastSeenAt`, pending-mint subscriptions, late-entry state, and the nested restore consumers. It validates transport integrity and resource limits; it does not certify market evidence. Existing semantic field parsing and legacy skip behavior remain in the actual `restorePendingRows9313` owner. Obsolete test-only forwarding wrappers were removed; regression tests now invoke the validated visitor and this same production restore method.

Terminal filtering uses that reader too. It evaluates the keep predicate once per row and records at most 6,000 booleans. If every row remains, it returns the unchanged result without recompression. Only an actual removal starts a rewrite. This preserves the existing cleanup performance intent while eliminating generic whole-book inflation. The superseded, uncalled `TerminalOutbox8419.retainedRows8419` implementation was removed.

## Failed restore and write recovery

Pending, paired, and observed-cell checkpoint reads use the existing strict preference read. A failed read is unavailable, not an absent checkpoint. The owner enters a restore hold before exposing its preferences, validates the old transport before publishing restored state, and keeps the original stored bytes on failure. A later save or terminal cleanup cannot overwrite the unread pending book.

Recovery retries occur from the existing attach, tick, persist, and cleanup paths. Automatic restore attempts are bounded to 60 seconds; an explicit attach retry can force another attempt. Restored cell state is not repeatedly applied, and independent learning owners are not reattached or replayed. While the old pending identity is unresolved, only this labeler's new research-observation intake is held, after its existing decision/funnel receipt path. This avoids replacing an old mint/lane obligation with a new one before recovery. No buy or sell gate is loosened or tightened by that hold.

Write refusals have separate status and counters from restore failures. A stable oversized book keeps its previous durable checkpoint and resident observations. A failed automatic write retains its attempt clock, so every subsequent booking or tick does not immediately repeat the same large encoding. Existing forced flushes can explicitly retry. `pendingCheckpoint9313` exposes the restore hold, restore failures, unavailable-observation count, last restore failure, write refusals, last write failure, and unconfirmed-write ownership.

## Terminal durability defects reproduced during integration

The owner tests also found two related defects, tracked separately as N20.

First, a supported Android-style preference implementation can update its in-memory value even when `commit()` returns false. The old cleanup could attempt a filtered checkpoint, fail durability, then observe the filtered cached value on its next call. Seeing no matching row, it skipped the checkpoint commit and deleted the terminal from the separate row store. The reproduction showed one total checkpoint commit across both calls, the old observation still on durable storage, and its acknowledgement already retired. A restart could therefore revive an observation whose terminal no longer existed. The same issue can follow a failed ordinary save.

Both pending writers now set `pendingCheckpointDirty9313` before committing and clear it only after a true result. False results and thrown commits preserve ownership. Cleanup must commit the current pending value while that flag is set before it can delete external terminal rows; cached absence is insufficient. When the book is clean and no row changed, cleanup retains its existing no-rewrite behavior. Automatic cleanup attempts back off for 30 seconds after failure, including large acknowledgement batches, rather than repeatedly rebuilding an unchanged large book.

Second, ordinary successful persistence removed terminal entries from preferences and memory but never deleted their rows from the external row store. Those rows are a disposable outbox and are loaded again on restart. The actual save-path regression observed zero external deletion calls after the checkpoint succeeded. Ordinary persist now waits for successful external deletion before retiring the corresponding in-memory terminal and acknowledgement. A failed deletion leaves both available for cleanup retry. The preference-only fallback still performs its checkpoint and terminal-key removals in the existing commit.

The independent owner review and detailed mock/storage boundaries are recorded in [9313-checkpoint-owner-regressions.md](9313-checkpoint-owner-regressions.md).

## Local regression and allocation evidence

The focused codec suite passes all nine tests. It covers 6,000 rows beyond the generic graph limit, exact boundary/over-boundary cases, high-entropy packed-output refusal during production, old bytes and Unicode, corrupt final CRC with zero callbacks, Base64 and decoded gzip trailing junk, unpadded legacy input, and unchanged/all-removed/blank-row cleanup. The actual codec and test sources are compiled into separate JVM modules; the run uses a 256 MiB maximum heap.

The owner suite passes eight cases using complete extracted production owner bodies and explicit platform boundaries. It covers typed observation restoration, corrupt-transport atomicity, strict-read recovery, both cleanup commit phases, oversize preservation/cadence, the same-process cached-versus-durable counterexample after either writer, and ordinary-save external deletion failure followed by retry. Its SharedPreferences proxy separates memory and disk; its external row-store adapter checks the requested deletion batch and success/failure, not actual SQLite. It is not an ART or device run.

Twelve historical checks also pass: the complete seven-case `Aate8527ForwardAuthorityEpochTest`, the complete four-case `Aate8410WeightedRevisionTest`, and the changed owner-wiring assertion from `Aate8409LabelerRowStoreTest`. The extracted production declarations and interface adapters are recorded in their manifest. The `Aate8521ForwardLifecycleTest` calls were updated to the same validated reader/restore path; its complete Android-dependent suite remains part of release CI rather than this local twelve-case claim. Historical assertions were updated for equivalent current ownership, not deleted to obtain a pass.

A bounded transport-only allocation probe compared the actual old `unpack` plus `split` read with the validated stream. Its 3,000-row input was 5,386,889 decoded characters and 24,661 packed characters, small enough for both old and new readers. Twelve warmups preceded sixteen measured reads on HotSpot with a 128 MiB maximum heap.

| Same input and checksum | Allocated bytes per read | Milliseconds per read |
| --- | ---: | ---: |
| Actual generic unpack followed by split | 27,878,620 | 11.670878875 |
| Actual validated pending stream | 5,613,224 | 31.610487750 |

This workload allocated about 79.9% fewer bytes in the transport step, while the validation and second pass took about 20 ms more per read. These are specific JVM workload measurements, not universal costs or a demonstrated reduction in total labeler/app GC. The probe does not include the observation decoder, restored objects, cells, SQLite, or Android. The measured source is preserved exactly; its only subsequent codec cleanup removed an unused forwarding wrapper. Numerical formatter candidates were investigated but not shipped because their bounded savings did not justify changing the serializer in this correctness repair.

## Receipts and remaining acceptance

Local receipts are under `/workspace/scratch/49e408b8992d/validation/`:

- `labeler9312/results.txt`, `prepare.py`, and `high-window-results.txt`: original writer/reader counterexample and explicitly synthetic stress shape.
- `labeler9313/run-codec.sh` and `codec-results.txt`: actual codec compilation and nine passing boundary cases.
- `labeler9313/{prepare.py,run.sh,final-manifest.json,results.txt}`: owner extraction, adapter inventory, exact source hashes, and eight owner cases.
- `labeler9313/external-row-before.txt` and `before-persist-delete/persist-external-before.txt`: both pre-repair N20 failures.
- `labeler9313/historical/{prepare.py,run.sh,manifest.json,results.txt}`: twelve historical checks and their explicit extraction boundaries.
- `labeler9313/codec_profile/{ReadAllocation.kt,ForwardCheckpoint8401.measured.kt,results.txt}`: transport-only allocation workload and exact measured codec.
- `labeler9313/exit-final-manifest.json`: final owned production/test/note hashes and receipt hashes for this handoff.

The exact Android required suite, release/upgrade gates, fresh runtime witness, and the user's phone workload remain separate acceptance requirements. These source and JVM tests close the reproduced checkpoint and terminal durability counterexamples within their stated boundaries. They do not establish profitability, resolve all measured allocation pressure, or prove any particular live execution delay has disappeared.
