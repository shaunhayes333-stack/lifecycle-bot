# 5.0.9307: preserve offloaded preference ordering and complete values

## What was reproduced

The full unchanged `OffloadedPrefs8501` class at `f141fb48e91a007eaad1c4fe04ed587ebb0ee1d8` was compiled with controlled Android API boundaries. Its actual single writer, `Editor`, private `Store`, SQL text and chunk reader ran against a synthetic local SQLite database. Source SHA-256: `8ca77754a151b5c51b6363d54b66272566a1ca29c19801c3b21fee2884e8ca8f`.

Two persistence races and one insert-result contract defect were reproduced:

1. While the actual asynchronous worker was paused, `apply(k=old)` published and queued its write. A later `commit(k=new)` wrote synchronously and returned `true`. Releasing the older queued task replaced the new durable value with `old`. A successful clear was similarly undone by an earlier queued apply.
2. A large read obtained the old length, then queried each chunk separately. Replacing 600,000 `A` characters with 800,000 `B` characters between chunk queries returned 786,432 characters: 262,144 from the old version and 524,288 from the new version. Neither committed value matched that result. Replacing the value after the metadata query instead returned a truncated 786,432-character new value. The complete 800,000-character value remained on disk. Both large values read exactly when no writer interleaved.
3. The database insert result was discarded. A controlled SQLite `RAISE(IGNORE)` fault produced zero changed rows, which the Android API boundary correctly maps to `-1`. The original class still acknowledged the commit. Migration also continued after a missing imported row or missing completion marker. These are controlled storage faults; no such trigger or nonthrowing insert failure is claimed on the phone.

These are deterministic source-level counterexamples. They do not identify a particular corrupted live position, explain the measured GC percentage, or establish that an earlier reported winner was lost through this mechanism.

## Ordering and overlay ownership

Both `apply()` and `commit()` enqueue an immutable edit snapshot while holding the owning Store monitor. Only apply publishes an immediate in-memory overlay. A synchronous commit preserves the previous readable view until its database transaction succeeds. The existing single writer therefore receives edits in their invocation order under that monitor. A commit waits for its own task **after releasing that monitor**, so the worker can acquire the monitor and finish all preceding tasks.

Pending apply values and clears carry edit revisions. Successful completion retires only affected overlay entries at or before its own revision; successful clear completion also retires older clear markers and overlays. It preserves every newer apply. An older clear cannot expose a durable row that a later clear is still hiding. If an apply clear fails, later successful synchronous puts become visible above that still-pending clear only after their own writes succeed; their values are not discarded just because their individual database writes succeeded. Later apply edits retain their existing immediate visibility.

`FutureTask` provides completion even if an unexpected exception occurs after the database write, during overlay cleanup. Such a synchronous commit reports failure instead of waiting indefinitely; if its database transaction already succeeded, the actual durable row can still be read. An interrupted commit restores the caller's interrupt flag and returns false; it does not cancel or duplicate the already-enqueued write. SQL write failure rolls back the transaction and leaves the previously readable state unchanged, including any older apply overlay. A failed apply retains its immediate overlay as before. No queued or SQL-failed synchronous edit is published as if it were durable.

This brings ordering into line with Android's [SharedPreferences.Editor contract](https://developer.android.com/reference/android/content/SharedPreferences.Editor): a synchronous commit must wait for preceding asynchronous writes. The custom offloaded store's existing visibility for synchronous writes is also preserved. The repair does not add a retry daemon or erase the older durable record on a failed write.

That visibility is an authority requirement here. `LearningPersistence.loadImmutableExecutionEvidence8093` reads this store directly. `EntryStrategySnapshot6450.persist6567` uses the existing `EntrySnapPersist8332.needsWrite8332` predicate to skip an identical durable seal and mark it durable; `restore6567` also marks a returned record as durable before it may later be trimmed from memory. An initial, unpublished draft of this repair exposed commit overlays and would have violated those assumptions. Final review caught that change, and the final implementation and tests preserve the earlier read behavior. `CanonicalFinalityPersistence6486.record` has a replay-time `contains` shortcut that also must not be satisfied by an unpersisted synchronous edit. These consumers and their authorities remain unchanged. The separate `LearningPersistence.commitOnce8090` receipt transaction uses `learning_kv.db`, not this offloaded store.

## Failed insert results and migration retention

Android documents a `-1` insertion result, and the [AOSP SQLiteDatabase implementation](https://android.googlesource.com/platform/frameworks/base.git/%2B/master/core/java/android/database/sqlite/SQLiteDatabase.java) returns the underlying statement result. Its [native insertion implementation](https://android.googlesource.com/platform/frameworks/base.git/%2B/master/core/jni/android_database_SQLiteConnection.cpp) also returns `-1` when an operation finishes without changing a row. Choosing `CONFLICT_REPLACE` does not remove the need to check that result.

`upsert` now throws on that failure result, so the existing surrounding transaction rolls back a clear and any earlier keys in the same edit. The migration marker result is checked before marking the transaction successful. A missing imported row or marker therefore leaves the legacy XML in place, keeps the migration unstamped, and rolls back the partial import. A later successful retry retains the existing one-time migration behavior. The test adapter returns `-1` for a genuine zero-row result rather than reusing an old `last_insert_rowid`; no error-only production trigger is added.

## Coherent reads without extra SQLite transactions

The same Store monitor now spans the overlay lookup and the complete database read: type, length, and every 256 Ki-character `substr` query. `getAll()` holds it across the key list, each value and the overlay merge. A same-namespace writer cannot change a row halfway through that read. The chunk size and the existing large-value decoder remain unchanged.

This guarantee relies on the actual ownership model, checked before making the change:

- The private `Helper` is the only production opener of `prefs_offload_8501.db`.
- `of()` completes migration under its initialization lock before publishing the unique Store for that namespace.
- Every subsequent write to that namespace runs through that Store and its monitor. All row queries include the namespace and key.
- The current secondary `:lab8906` process does not attach or write any of these six owners; application startup returns before main-process learning/store attachment there.
- The current direct owners do not hold the returned SharedPreferences object's monitor while calling commit. Their checkpoint/object locks are separate. The private worker's SQL/encoding/cleanup and counter path do not call a caller-supplied callback or reenter commit.

This is a guarantee for the current process and ownership arrangement, not a generic multiprocess preference implementation. A future independent writer to this file would require a database-level snapshot design. No SQLite write/exclusive transaction has been added to reads.

## Active owners and scope of attribution

| Owner | Existing use relevant to the repaired behavior |
|---|---|
| `ForwardReturnLabeler7731.attach` / `restoreFresh8169` / `persistLocked8401` | Initialization can queue the fresh-epoch edit and removal through apply; later checkpoints commit the same fresh tally/epoch keys. Checkpoints include large cells, pending observations, paired predictions and research data. The existing checkpoint lock does not drain the offloaded writer. |
| `CanonicalFinalityPersistence6486.record` | Uses apply for ordinary finality rows and commit when a fee assessment requires durable acknowledgement. The bus has its own duplicate protections; no same-position overwrite incident is claimed from merely finding both APIs. |
| `LearningPersistence.saveImmutableExecutionEvidence8093` | Commits immutable execution evidence and reads it back through the offloaded store. This owner is not claimed to mix apply/commit on one position. |
| `ScannerHardRejectStore.persist`, `ChartLibraryBuilder7950`, `WhaleWalletTracker.saveToPrefs` | Use asynchronous edits. Their concurrency and restart data benefit from ordered publication/durability and coherent values. |
| `LearningResetSweep7781.wipe` → `clear8501` | Existing authorized reset flow commits namespace clears. A queued older edit must not repopulate an already completed clear. No reset was invoked as part of this repair or its tests. |

The six namespace names, database filename, `kv`/`migrated` schema, one-time XML migration, 256 Ki-character chunks and reset exclusions are preserved. No trading threshold, mint rule, admission authority, reward, model, journal history, or money calculation changes. Immutable reconciliation evidence retains its existing reset protection.

## Regression verification

`Aate9307OffloadedPrefsTest` exercises the actual production class through a controlled SQLite boundary. The CI fixture uses the existing Mockito and SQLite JDBC dependencies; it supplies Android cursor/ContentValues behavior but executes the actual SQL against a real temporary database. The local receipt runs the exact same 22 test methods and full production class with an Android boundary adapter backed by Python's real SQLite. The entry-evidence check uses the actual production skip predicate. Migration uses the actual method and source-file deletion path, with the platform's legacy-preference decoding supplied at the Android boundary. No production database or credentials are involved. These local checks are separate from the final Android CI/device acceptance counts.

The 22 scenarios cover:

- Apply followed by commit, including durable reopening, and apply followed by a successful clear.
- Newer edit ownership, two overlapping clears, and 16 concurrent publishers whose durable order must match the last published overlay.
- A concurrent writer blocked during a chunk read, scalar type/metadata read, and complete `getAll()` snapshot. The test releases the reader before awaiting the writer, so it does not manufacture a lock/wait deadlock.
- Large Unicode data, a 2,500,123-character value, all preference types and defensive set copies after reopening.
- Actual SQLite rollback, an explicit retry, failed apply clear followed by successful puts, and an interrupted synchronous caller.
- An injected failure during completion cleanup, followed by another successful write on the same worker.
- Same-key namespace isolation, pending removal, and recovery after a transient read failure without caching the default result.
- In-flight and failed synchronous writes stay absent from `getString`, `contains` and `getAll`, and cannot satisfy the actual entry-evidence skip predicate. The same predicate changes only after the real write succeeds.
- A successful commit preserves a newer apply, a failed synchronous clear preserves durable finality records, and a failed commit preserves an older failed apply overlay until a successful replacement is durable.
- A successful synchronous clear preserves a newer apply clear; zero-row insert results roll back clear plus multiple keys; and failed row or marker insertion preserves the migration XML and permits a complete retry.

The existing 8501 ownership source assertion now names edit-revision ownership. The 8503 chunk SQL assertions remain intact.

## Blocking tradeoff and remaining evidence

A synchronous commit now waits behind older work in the existing global writer queue, including another namespace's already-enqueued work. A read holds its namespace monitor across its SQL queries; a writer for that namespace waits for the read to finish. Those waits preserve the requested data ordering and completeness. The queue itself, the existing write transactions, and the stored history have not been expanded into another in-memory mirror.

This repair has not yet established a change in sustained Android GC, discovery latency, trading volume, or actual LIVE profit. Those claims require new, source-identified runtime and phone evidence. A unit-test pass or a clean SQLite counterexample is not a substitute for that measurement.
