# 5.0.9308: complete preference reads with less cursor work

This repair builds on the ordered writes, durable commit visibility, migration failure checks and complete-read locking added in 5.0.9307. It changes how durable values are read. It does not change the stored schema, the six offloaded namespaces, trading rules, history retention or the authoritative entry/exit evidence.

## Confirmed defects and repeated work

The unchanged 9307 production class was compiled and exercised against real SQLite through a local Android API adapter. For 1,024 small durable values, individual reads issued 2,048 SQL queries/cursors: one metadata query and one value query per key. Reading the same namespace through `getAll()` issued 2,049, including the initial key-list query. Both paths returned the expected values. These are counts of distinct SQL queries and cursor objects, not counts of native window refills, measured allocated bytes or Android GC savings.

A separate integrity counterexample stored a 400,001-character value: 300,000 `A` characters, an embedded NUL, and 100,000 `B` characters. `commit()` succeeded and every character remained in SQLite. The 9307 reader returned only the 300,000-character prefix. SQLite's text `length()` stops at NUL, and the old text-based chunk reader silently omitted the rest. This is a reproduced storage-read defect; it does not establish that any particular historical trade contained such a value.

## Read changes

Small values now travel with their type and byte length in one query. The projection uses `length(CAST(v AS BLOB))` and includes the text only when its stored byte length is at most 256 KiB. `getAll()` uses one namespace cursor for those small values and records only the keys, types and lengths of larger values. It closes that cursor before reading the larger payloads.

Large values use `substr(CAST(v AS BLOB), offset, count)` with a maximum 256 KiB payload per query. The reader requires every chunk to exist and have its expected byte length, assembles the complete byte sequence, and decodes it once. NUL and Unicode characters crossing a chunk boundary are therefore retained. A missing or short chunk returns the existing failure/default behavior instead of a partial evidence value.

SQLite's text-to-BLOB conversion uses the database encoding. The reader obtains `PRAGMA encoding` on the first large read for each Store and accepts the three documented encodings: UTF-8, UTF-16le and UTF-16be. A successful encoding lookup is cached because the encoding of a nonempty SQLite database cannot change. Missing, unknown or failed lookups do not cache an assumed decoder. No preference value or decoded historical payload is cached.

The Store monitor still covers the metadata, all chunks, and the pending-edit overlay. All production writes for that namespace use that same Store. The 9307 single-writer ordering and synchronous commit visibility are unchanged. A failed bulk scan discards its partial map and falls back to isolated per-key reads; a failed large row does not hide successfully read neighbors.

## Controlled verification

The exact final production class passed 37 local JUnit cases: all 22 storage-integrity cases from 9307 and 15 new read cases. Five affected legacy cases also passed. Only Android/database boundaries and unrelated external callbacks are adapted for local execution; the production Store, Editor, writer and read methods are compiled unchanged. The committed CI fixture uses the repository's Mockito and SQLite JDBC dependencies, while the local adapter executes the same SQL through Python SQLite. Actual Gradle/JDBC and Android runtime acceptance remain separate checks.

The new cases cover individual and bulk query counts, new durable writes after reads, absent keys, mixed small/large values, threshold edges, empty/null/typed/set values, namespace boundaries, pending apply/remove/clear, bulk query and cursor-close failures, large-row failure isolation, invalid scalar types, NUL before and after the first chunk, Unicode across byte boundaries, all three database encodings, transient encoding failure and an unexpectedly short chunk. A controlled 2 MiB row limit checks that a NUL cannot make a huge suffix enter the small-value projection. That limit is a fixture fault model, not a measurement of an Android native CursorWindow.

| Identical workload | 9307 | 9308 |
| --- | ---: | ---: |
| 1,024 separate small-value reads | 2,048 queries/cursors | 1,024 queries/cursors |
| One `getAll()` of those 1,024 rows | 2,049 queries/cursors | 1 query/cursor |
| First 2,500,123-byte ASCII read in a fresh Store | 11 queries/cursors | 12 queries/cursors |
| Later read of the same large ASCII value | 11 queries/cursors | 11 queries/cursors |
| NUL counterexample, returned characters | 300,000, incomplete | 400,001, exact |

The extra cold large-read query establishes the database encoding. Multibyte text may require more byte chunks than the old character-chunk algorithm. Large reads allocate an assembly byte array and a decoded String; `getAll()` still returns every value and therefore retains its complete result map. This change removes repeated small-row query/cursor work and repairs a correctness fault. It does not prove lower end-to-end latency, solved GC, restored LIVE volume or improved profit. Those claims require scoped runtime evidence from the exact build, with process identity and comparable workload.

## Sources and evidence

The baseline is main commit `770a7dd772e34d9de62a639b8aece1af3fb44cd9`; the original `OffloadedPrefs8501.kt` SHA-256 is `9049da5ad3d1b4fa54c6fc63075a25e78e8b146881f6357b64e3e38f96b14328`. Local receipts, counterexamples, adapter sources and final source hashes are recorded in `evidence/offloaded_reads_audit9308/validation.json` in the repair workspace. They are not phone telemetry.

SQLite documents the [NUL-sensitive text length and byte-based BLOB functions](https://www.sqlite.org/lang_corefunc.html), the [database-encoding-dependent CAST behavior](https://www.sqlite.org/lang_expr.html#castexpr), and [encoding values and immutability](https://www.sqlite.org/pragma.html#pragma_encoding). Android's [CursorWindow implementation](https://android.googlesource.com/platform/prebuilts/fullsdk/sources/android-30/+/refs/heads/androidx-camera-release/android/database/CursorWindow.java) describes a bounded, dynamically allocated window. Creating a cursor does not establish that a full 2 MiB was allocated.
