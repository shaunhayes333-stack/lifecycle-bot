# 5.0.9309: reuse the fixed sector classification table

`DynamicAltTokenRegistry.inferSector` previously constructed up to fourteen fixed sets on every call. An unknown symbol traversed all fourteen. This method appears in the mature 9306 and 9307 sampled method lists, but those marginal samples do not attribute a share of total allocations to it.

The method now uses a compiled String `when` over the same 165 distinct symbols. The original `uppercase()` normalization, default `Other`, return strings and first-match ordering are preserved. The overlapping names retain their original answers: `IMX` is `L2`, `MAGIC` is `Gaming`, and `FRAX` is `Lending`. The duplicate `NEAR` in the original L1 set has the same answer. No classification, fee, score, timing window, history row or trading rule is added or changed. There is no new runtime symbol cache.

## Verification

Five regression methods cover every existing symbol with upper/lower/mixed case; the original overlapping names; unknown, whitespace and NUL inputs; Unicode uppercase and locale independence; and 2,000 generated inputs compared against the unchanged prior method. The public production method remains the test target in Android CI. For the local focused run, the complete pure method is extracted verbatim into a minimal holder, because the registry's unrelated Android/network initialization is outside this change. Both source hashes and the extracted methods are retained in the repair receipt.

The paired local allocation experiment uses Kotlin 1.9.24 targeting JVM17, executed on Java 21.0.13.1. Each method is warmed in one process, then receives the same 20,000 inputs per workload. JVM thread allocation counters measure bytes allocated by those calls; output checksums match. This excludes registry initialization and is not Android process or GC measurement.

| 20,000 calls | Prior method, allocated bytes | Repaired method, allocated bytes |
| --- | ---: | ---: |
| Known uppercase symbols in the first group | 27,680,000 | 0 |
| Unknown uppercase symbols | 211,680,416 | 0 |
| Mixed known/unknown and case/Unicode inputs | 111,712,000 | 880,000 |

Lowercase or Unicode normalization can still allocate a new String, as before. Compiled bytecode inspection finds fourteen `setOf` calls in the prior method and none in the repaired method; the latter contains a String lookup switch. The first disassembly command failed because this environment has no `javap` launcher. Running the installed `jdk.jdeps` module directly completed the inspection successfully; the test and allocation runs themselves had already passed.

The baseline is main commit `d053ce3ae419ff88a47e47915630fcf15a24c1b7`. Exact source, test, bytecode and measurement receipts are in the repair workspace's `evidence/sector_allocation_audit9309/validation.json`. Exact final-source Android build/runtime acceptance remains separate. This repair removes one confirmed source of repeated work; it does not establish that overall garbage collection, discovery latency or LIVE volume is fixed.
