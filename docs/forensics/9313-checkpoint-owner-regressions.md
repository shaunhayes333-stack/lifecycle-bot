# 9313 pending checkpoint owner regressions

Base: published 9312, `0bbea37fa690a6f4c7560f655c9c49fb4ff1e6c0`. This note records source-level counterexamples and bounded JVM regression evidence. It does not establish phone performance, LIVE execution, or completed release acceptance.

## Reproduced failures

The actual `ForwardReturnLabeler7731` writer could serialize a pending book that its restore reader rejected. The preserved serializer probe at `validation/labeler9312` used the production `Obs`, observation-state encoder, pending encoder, `LabelEvidence8386`, and `ForwardCheckpoint8401` from the published source. Its 6,000 default observations produced 9,011,999 decoded characters, beyond the generic reader's 6,000,000-character limit. A shaped 2,756-row fixture produced 6,431,202 characters. These are constructed fixtures, not a recovered phone checkpoint. The historical 2,756-to-zero pending-count change remains a separate observation without its original checkpoint bytes.

The first owner-level regression run also reproduced rejection in `restorePending7735` and failure to drain terminal cleanup for the larger book. Cleanup needed the same pending-row transport as restoration; repairing only the restore reader would leave the acknowledged outbox blocked.

A second counterexample concerns durability. Android-style `SharedPreferences.commit(false)` can expose changed memory while leaving the old durable checkpoint intact. With an external terminal row store:

1. Cleanup filters a terminal's observation and attempts the checkpoint commit. The commit fails; memory has the filtered value, disk still has the original, and the terminal remains acknowledged.
2. The next cleanup sees no matching observation in cached preferences. Previously it skipped the checkpoint commit and successfully removed the terminal from the separate row store.
3. A restart can restore the old observation after its terminal has already been retired.

The direct reproduction recorded `commits=1` after both cleanup calls, `durableOldRow=true`, and `ackRetired=true`. The same ownership hazard follows an unsuccessful ordinary checkpoint save. The repair retains ownership of an unconfirmed checkpoint write until a commit succeeds. Cached absence alone cannot authorize deleting a terminal receipt.

The ordinary save path also had an independent omission: after committing the pending checkpoint it removed terminal/acknowledgement entries from memory and removed only preference keys. It did not delete terminal rows from the external row store. These rows are an outbox, not archival history; `loadRows8409` reloads them on restart. The added save-path regression reproduced a successful checkpoint followed by **zero** external deletion calls. Both checkpoint writers must now retain the in-memory terminal until its external deletion succeeds.

## Regression coverage

`Aate9313LabelerCheckpointTest` invokes the actual observation owner through the same reflection pattern as `Aate8521ForwardLifecycleTest`.

| Case | Required behavior |
| --- | --- |
| 6,000 pending observations | Restore every identity beyond the generic graph limit; retain typed entry/decision marks, target horizon, late-entry state, sanitized text, subscription tracking, and all three scale arrays. |
| Bad final gzip CRC | Publish none of the earlier valid rows or their `lateFirst`, `lastSeenAt`, and pending-mint state; preserve pre-existing owner state. |
| Either cleanup commit fails | Keep the terminal and its acknowledgement; after a preference restart and retry, restore exactly the 5,999 surviving observations. |
| Attached owner restore fails | Keep the original preference bytes, reject a replacement save, expose failure, and avoid rescanning on every immediate save attempt. The normal bounded cleanup retry recovers the corrected checkpoint without replaying independent learners. |
| Strict pending read fails | Treat the value as unavailable rather than absent; preserve durable bytes and allow a later public `attach` retry to recover it. |
| Same-process failed save/cleanup with external row store | Recommit the unconfirmed checkpoint before retiring the terminal. A subsequent preference restart cannot resurrect the retired observation. |
| Ordinary save with external row store | Delete the acknowledged terminal from its owning store after the checkpoint commits; if deletion fails, retain it in memory for cleanup retry. |
| Oversized observation | Refuse the write before commit, retain the previous durable checkpoint and the resident observation, expose the transport refusal, and keep the normal save cadence instead of rebuilding the same rejected book on every booking. |

The preference fixture explicitly separates memory from disk. A failed commit changes only memory; a later successful commit writes the complete memory state. It is deliberately stricter than a mock that simply returns `false` without exercising the stale durable state.

## Bounds and recovery contract

The pending transport has its own explicit budget: 6,000 rows, 65,536 UTF-16 characters per row, 32 Mi characters in the decoded book, and 8 Mi characters in the encoded value. These are supported transport limits, not proof that every arbitrarily dense 6,000-observation book can be persisted. A book outside them remains unavailable without truncating its rows or replacing the last durable checkpoint. A separate storage design would be needed if real retained books exceed these limits.

The generic Cortex graph reader retains its original 1,500,000 packed-character and 6,000,000 decoded-character guards. Validation of the complete immutable pending transport, including gzip EOF/CRC, precedes owner publication. Reading and writing stream the transport rather than materializing a second whole decoded book or a decoded compressed-byte array.

Failed pending restoration blocks mutation of that unresolved pending book. Retry occurs from the existing owner at a bounded cadence, and forced `attach` retry remains available. Independent funnel receipts and other learning owners continue through their existing paths. The tests establish this owner's preservation and recovery behavior; they do not claim that unavailable observations received grades.

## Local validation and limits

The scratch harness is `validation/labeler9313/{prepare.py,run.sh,manifest.json,results.txt}`. It compiles the production owner slice into one jar and the unchanged repository test source into a second jar, using a friend path for internal access. This represents the app/test Kotlin module boundary that previously exposed the nullable smart-cast defect.

Final local result: **8 tests passed**, zero failures, in 1.544 seconds. The pre-repair ordinary-save check is retained as `validation/labeler9313/before-persist-delete/persist-external-before.txt`: eight cases ran and only the missing external-delete assertion failed. The earlier same-process durability counterexample is retained as `validation/labeler9313/external-row-before.txt`.

The extracted declarations include the complete `Obs` and `Tally` classes and complete pending encode/restore, typed observation encode/restore, selection, attach, retry, persisted-cell restore, persist, checkpoint commit, and terminal cleanup/removal methods. The codec, label evidence, terminal helper, and decay helper are copied in full. The manifest records exact production hashes and every extracted declaration.

The final tests validate the transport and call the same `restorePendingRows9313` visitor used by production recovery. The superseded production `restorePending7735` and codec `forEachPendingRow9313` wrappers were removed after their only remaining callers were found in tests; no compatibility alias remains.

Explicit local boundaries:

- Android `Context`/`SharedPreferences` interfaces are adapters. These cases execute an already attached owner's public `attach` retry; initial context acquisition and SQLite attachment are not exercised locally.
- Unused typed leaf decoders assert their expected empty fixture state. The tested typed entry/decision marks use the actual production label-evidence codec.
- Independent learner snapshot encoders return empty fixture state; the Cortex companion adapter reports its normal not-loaded condition.
- The external row-store tests configure successful or unsuccessful writes and verify the exact deletion batch. Their local adapter models that one mock operation and its call record; it does not execute SQLite or claim to validate Mockito itself.
- The run uses HotSpot, `org.json-20250517`, and a 384 MiB maximum heap. Its wall time and heap setting are not ART or phone measurements.

The exact required Android suite, full historical suite, release/upgrade gates, runtime witness, and owner-phone workload remain separate acceptance requirements. No claim about OPSEC/FOLD latency, launch timing, HZaq's realized return, or profitability is inferred from these persistence tests.
