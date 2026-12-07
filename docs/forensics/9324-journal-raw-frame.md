# 9324: reuse the journal's detached raw row frame

**Status: source repaired; exact integrated release and runtime acceptance remain open.**

Base: `7b8a2a430eab9afa25577add088fc6ac3dd3a87f` (published 9323). This change is isolated from that published tree. It does not alter the accounting validator, partial-receipt persistence, replay arithmetic, trading policy, runtime observer or currentness requirements. The machine-readable receipt is `9324-journal-raw-frame.json`.

## Observed owner and actual repeated work

The original 9321 runtime artifact belongs to run `47805180002`, source `34f9a630dce637aafaecc138e29413ca017b714b`, artifact `16057201860`. The downloaded ZIP's SHA-256 is `30b4c45b6706f94e73233387bbba320973d479f1e64bdf5b4e5c460538000e86`.

`device_checks_8418/report_before_restart.txt`, line 1467, samples `TradeHistoryStore.validationSnapshot8794` with `System.arraycopy` on `AATE-ExitUnit`, at 1.2% of CPU stacks. The separate restarted process's report, line 1448, again samples this owner at 1.2%, with `Object.getClass`. These are sampled stack shares, not invocation counts or attributed allocation percentages. They do not establish how much of total GC this owner causes.

The current source still copied the entire retained journal on every call to `validationSnapshot8794()`, even when the rows had not changed. Its worker-side rolling win-rate readers immediately reverse that shallow copy and stop after the newest 50 valid sells. The four-second rolling cache applies to main-thread calls; a worker recomputes synchronously. `Executor` calls the first, second and third partial-trigger readers separately; each can reach `WrRecoveryPartial.stateNow()` and the same rolling journal read. The retained journal permits 10,000 rows.

The raw copy is therefore independent of the bounded result actually requested. A new detached reference array on every unchanged read provides no new evidence. Validation and statistics must still run according to their existing rules.

## Repair and ownership

`TradeHistoryStore` now retains one `RawRowsFrame9324` containing the exact journal revision and an unmodifiable, detached list of row references. The existing journal monitor protects both revision capture and frame publication. Each read still acquires that monitor, so it cannot bypass an in-progress multi-step mutation or return a container halfway through a clear/reload.

An unchanged revision reuses that frame. A changed revision creates a new container. A previously returned container retains its old membership and ordering. The bounded validated reader, full validated-frame builder, all-sells reader and asset breakdown share this owner. The existing validated frame is explicitly stamped with `raw.revision`; it never attaches a separately sampled, newer revision to older rows. Existing configuration capture, validation, replay memo and post-read mutation fences remain in force.

The frame is **structurally immutable**. `Trade.pnlPct` is a mutable property, and the previous snapshots were shallow copies too. The new frame deliberately preserves those same `Trade` references. It does not freeze P&L, memoize a new eligibility verdict or cache a derived win-rate. The tests mutate that property to nonfinite and losing values without changing the row revision; the ordinary rolling reader revalidates it and changes its answer correctly.

All nine existing journal-revision increments remain unchanged and occur with their container mutations under the journal monitor:

| Existing mutation | Captured change |
| --- | --- |
| Initial retention trim | Remove the oldest excess rows |
| `recordTrade` append | Add the accepted row |
| `recordTrade` retention trim | Remove the oldest excess rows |
| `recordTrades` append | Add each accepted linked row |
| `backfillLastBuyEntryQty6311` | Replace the corrected BUY row |
| `clearAllTrades` | Clear the retained rows |
| `fullResetIncludingLifetime` | Clear the retained rows |
| `loadTradesFromDb` | Replace the retained book with loaded rows |
| `migrateFromPrefsIfNeeded` | Add each accepted migrated row |

The already bounded latest-BUY tail capture, bounded diagnostic copies and separately returned raw forensic list retain their existing behavior.

## Behavioral and allocation witnesses

Seven new `Aate9324JournalRawFrameTest` methods execute the actual journal readers. They cover unchanged reuse, shared-container protection, old-view retention across append/replacement/trim/clear/load, atomic capture during a blocked multi-step mutation, mutable-row revalidation, changed-ceiling revalidation, and a caller predicate that permits a concurrent writer to progress without pulling its new row into the captured read.

The repaired local owner passed **24/24 methods**, with no failures or skips: seven new tests and 17 retained validation, revision-frame, lock-isolation and selected Golden methods. The same seven new methods on frozen 9323 fail the two reuse assertions and the immutable-shared-container requirement, while all four pre-existing behavior/concurrency controls pass. The immutable-container requirement makes sharing safe; the predecessor's independently allocated mutable lists were not themselves shared-state corruption.

Historical test method identities and their remaining assertions are preserved. Source pins that required a fresh `ArrayList` now check the same locked row/revision capture and outside-lock validation through the shared owner. Existing reflective fixtures save, clear and restore the additional raw memo when they temporarily replace the journal and rewind its revision.

The host allocation probe executes the same actual raw and rolling-reader method bodies and the actual accounting/label validators, with explicit initialization, configuration/equity and telemetry boundaries. It measures thread-allocated bytes on HotSpot, including identical reflection overhead. Every workload has 8,192 rows and 10,000 reads; the rolling cases consume the latest 50 valid sells, including partials.

| Equal-input workload | Frozen allocated bytes | Repaired allocated bytes | Reduction | Exact output checksum |
| --- | ---: | ---: | ---: | ---: |
| Raw snapshot, unchanged journal | 328,586,336 | 591,424 | 99.82% | 163,830,000 |
| Rolling 50, unchanged journal | 340,202,648 | 13,310,888 | 96.09% | 500,000,000 |
| Rolling 50, row replacement and revision change every 100 reads | 340,033,280 | 16,344,720 | 95.19% | 510,000,000 |

Both owners produce each listed checksum. The probe also checks the exact expected rolling percentage on every call. Timing is retained in the raw receipts but is not used to claim phone latency improvement.

Local evidence is under `/workspace/scratch/c04b7a8d4539/journal-raw-frame9324/`: `run.py`, `AllocationProbe.kt`, and frozen/repaired manifests, test results and allocation JSON. The compiled production blocks match the final source; only an explanatory comment was clarified after compilation. The checked-in JSON records the source and evidence hashes, selected method identities and complete compact result maps. Committed JUnit methods target the complete Android production owner in CI; the local extracted-owner harness is not a full Android build.

Independent review by the accounting/revision owner found no conflict with the 9323 row/revision repair: the shared frame retains exact provenance, all inspected consumers only read the container, and configuration validation remains outside the journal monitor.

## Remaining acceptance

The next integrated artifact still requires the original Android, full historical, signing, upgrade, restart and runtime gates. Same-process, equal-work device measurements must establish the actual allocation, GC and latency effect. This repair does not prove that forensic reconciliation can now catch a continuously changing journal, does not close the currentness witness, and does not establish any change to LIVE trade outcomes.
