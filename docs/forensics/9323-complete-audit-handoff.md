# Combined audit and release repair — 5.0.9323

Source parent: `d86678b5469143d44cae903582083bed055a800e` (concurrent 9322). Frozen counterexample baseline: `34f9a630dce637aafaecc138e29413ca017b714b` (9321). Version **5.0.9323 / code 9823**. Accepted installable reference remains `c2e2b59a8f122aab0fd114ec86c1eb6c5df5604a` (9319) until this successor passes its own release gates.

This batch preserves all combined 9320, 9321 and concurrent 9322 source repairs. The concurrent 9322 helper placement, queue-report wrapper and two new test identities are retained verbatim; published N56–N58 are never renumbered. It addresses the actual failed acceptance results and two measured allocation owners together. No strategy threshold, size limit, trading mode or safety rule is changed.

## What failed in 9321

Build **47805180188** compiled and signed, and all **5,122 required methods passed**. The full suite executed **11,984 methods** with two failures: an assertion still expected the old static-mark timestamp expression, and a protected return-text extractor accidentally included a newly extracted helper. The actual failed XML is retained with artifact identities and digests.

Runtime **47805180002** started without the previous ART VerifyError, but failed its current accounting witness and persisted-store report reader. These are distinct problems. The persistence token contained queue text inside its identity brackets, so the unchanged reader could not see the real stored identity. The main accounting witness had old zero deltas but no current proof. A separate post-restart trace showed a real partial receipt rejected as `DUPLICATE_FILL_INDEX`, omitting **0.250946 SOL cash and 0.002207 SOL realized P&L** in the PAPER replay. These are not new LIVE earnings or losses.

## Integrated changes

| Audit item | Actual owner change | Verified local boundary |
| --- | --- | --- |
| N57 | Retain historical test identities and strengthen their assertions for the actual timestamp, sealed return, schema and replay owners. Affected historical classes join the required selection. | Original two failures reproduced; repaired assertions pass and still reject deliberately removed approval/source-clock protections. The sealed return fixture remains byte-identical. Schema and replay pins retain their original contracts. |
| N56 | Preserve `coinGradeStore[identity=…]`; place queue diagnostics after that token. | Actual failed exported reports pass the unchanged reader with the original identity and restored state. Wrong/missing identity and missing shadow state remain failures. Two new owner methods plus retained persistence/queue controls pass. |
| N59 | Remove repeated native-history projection collections while retaining stable source/time selection and independent output lists. | Frozen/repaired full owners pass 19 methods. Complete Read and bounce outputs match across 2,500 cases. Same-input JVM allocation falls 27.8–46.3% across the measured workloads. |
| N60 | Replace full-map copying on each latest-BUY promotion with bounded immutable changes over a detached base. | All 15 historical and nine new public-behavior methods pass on frozen/repaired owners. Immediate visibility, order, nulls, reset/stale fences, concurrent CAS and captured-frame immutability are preserved. A 4,096-buy workload allocates 403,423,984 bytes before and 9,469,488 after, including final iteration. |
| N61 | Persist partial sequence and operation identity through additive SQLite schema 11, the writer and all three readers. Recover old missing PAPER identity only from an exact original position-matching canonical receipt ID. | Six real SQLite schema/writer/reader tests pass; frozen source reproduces both reload and upgrade identity loss. Full production replay restores the observed missing amounts, preserves partial-only remainder, closes final basis/quantity to zero, and never credits a repeated receipt twice. |
| N62 | Return validated journal rows and their revision as one frame; stamp replay and memo identity from that actual frame. | Frozen source reads revision-101 rows but labels them 100. Repaired source labels 101 and reuses that memo. A later mutation still prevents caching, and a failed source remains revision -1. Four new actual-frame methods and the complete production replay controls pass. |

Detailed source hashes, controls, limits and evidence: [native history](9323-native-history-projection.md), [latest BUY](9323-latest-buy-promotion.md), [SQLite receipt persistence](9323-partial-receipt-persistence.md), [journal frame](9323-journal-revision-frame.md), [store reporting](9323-runtime-store-token.md), and [historical assertions](9323-historical-assertions.json).

The 21,620 ms bootstrap observation is a stalled-phase clock with latest-BUY promotion sampled in its stack, not exclusive time spent in that method. All quoted allocation savings are host-JVM equal-input measurements. They do not establish device-wide GC, startup or trading improvement.

## Complete audit retained

The [rolling register](9310-full-audit-ledger.md) preserves **all 192 published predecessor rows verbatim** and adds N59–N62: **149 current and 47 historical stable IDs**. The [complete machine-readable disposition](9323-audit-disposition.json) retains every original identity, owner, source mapping and closure requirement. The prior detailed reviews remain in their original files. All **30 locked rules** remain unchanged.

CORE, CYCLIC, MOONSHOT and PROJECT_SNIPER keep their previously repaired early-source facts, single sizing handoff, sealed approval, actual native fill context and position-specific holding/exit ownership. Every other lane and trader retains its original audit scope. Earlier winner, re-entry, partial-sale, actual-money and per-token learning requirements are not closed by this source release.

## Exact delivery requirements

Source inventory freezes **28 new methods** and retains the concurrent main's **two additional methods**. The expected exact Android totals are **5,167 required / 12,014 full**, preserving all 5,122 / 11,984 predecessor identities. The required count also includes 15 existing historical methods newly selected explicitly. No test is ignored, no prior selector removed, and the historical comparator is unchanged.

The existing build must pass compilation, actual required/full XML, historical method preservation, signing/security/version, API35 in-place upgrade, the original runtime observer, background/doze/screens/restart checks and accepted-byte publication. The independently downloaded accepted APK must match the verifier's SHA-256. Source preparation, host tests and a compiled APK are not accepted delivery.

After publication, record the exact commit/tree, run IDs, artifact IDs, actual XML results, runtime scope and downloaded APK hash. Keep primary-process and restarted-process runtime measurements separate. Do not represent a seeded PAPER test as a funded LIVE trade or the user's installed phone.

## Remaining operational requirements

The complete audit remains open for owner-phone GC and responsiveness, the five-second decision/execution targets, complete historical input coverage, attributable all-lane entry/hold/partial/exit paths and realized after-cost performance. The new replay revision counterexample is proven, but does not by itself prove that every cause of the earlier currentness failure is gone. Exact runtime acceptance is required next.

The previously platform-paused monitor and outstanding browser handoff remain untouched. Authorized foreground repairs and main-branch release work continue without a new generic permission request.
