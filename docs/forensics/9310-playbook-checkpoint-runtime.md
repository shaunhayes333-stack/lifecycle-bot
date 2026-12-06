# 9310: keep checkpoint encoding off the live playbook monitor

## Confirmed defect and history

The owner's 5.0.9307 capture reports a 28,749 ms playbook save, 759 waiting
deliveries, and continuing allocation/GC pressure. The whole-save duration does
not establish the duration of any individual monitor hold. Source review does
establish that `LanePlaybook7907.checkpoint8372` held the live playbook monitor
through every JSON tree construction and serialization, including the episode
sidecar. Many entry selection and timing readers need this same monitor.

The book JSON serialization under that monitor dates to `35b1f4b1a` (8 October).
The whole-method synchronized checkpoint and episode sidecar were introduced in
`d861c2b81` (25 October); the independent decision/grade sidecars expanded in
`bc337e896` (20 November). The subsequent pacing changes in `6125c5511` and
`4b445772c` reduced save frequency but retained serialization inside the live
monitor. The reviewed baseline for this change is main `3fc195822d2617a679f3d1b14c0073e2cd694588`.

The historical `CoinGrades9286.export` crash in the new report belongs to build
9296. Main already replaced that export's per-row JSONObject reparse with a
streaming CharArrayBuffer writer in `78ceb7937` (9300). That older crash is not a
new 9307 crash, and the existing export repair is not credited again here.

## Changed behavior

The checkpoint writer now copies owned values while holding the live monitor,
then releases it before encoding. Mutable statistics are detached with the
existing stat copy routine. Grade contributions, terminal flags, dispositions,
outcome arrays and clocks are copied; immutable decision identities and their
frozen proof values can be shared. The episode store is captured once under its
own monitor. No live model or monitor is consulted by the resulting encoder.

The larger nested JSON trees are replaced by direct text encoding. The existing
JSON field names, restore schema, required/optional number handling, grade sort
order, cap-before-validity behavior, and pending/in-flight union remain. The
existing writer ordering boundary, verified durable write and exact receipt
acknowledgements are unchanged. Decisions made after a frozen capture remain
owned by the current model/producer for the next ordered save. The prior text
length supplies the next buffer's capacity hint; it does not cap saved evidence.

`SnapshotEncoding9310` asserts that no enclosing caller retained the live
monitor during serialization. Encoding failure keeps the existing failed-save
behavior and does not manufacture a durable receipt. This is a runtime/storage
change; no entry, exit, sizing, hold horizon or proof threshold changes.

The previously prepared static setup-menu optimization is also integrated. Its
source, fixture, tests and report matched their saved SHA-256 manifest. It reuses
the twelve fixed ordered menu definitions while evaluating predicates against
the current coin's features on every read. Existing bins and setup identities
are preserved; see `9309-playbook-menu-allocation.md`.

## Validation

- The complete pure-model harness passed **303 tests**, including all 297 prior
  tests and six new checkpoint tests. The actual new helpers, episode store and
  model/stat classes are compiled, with existing unrelated service boundaries.
- New tests compare streamed JSON against the prior codecs, restore it through
  the production restore functions, verify lease/clock/terminal/disposition and
  unknown-number preservation, and mutate original grades after capture to
  prove the saved image is detached.
- Deterministic latch tests hold serialization in progress while another reader
  obtains the live monitor. The frozen earlier winner remains unchanged while a
  newer source observation is recorded. The existing ordered checkpoint still
  serializes later terminal writes/receipts after the earlier snapshot.
- The exact new production `checkpoint8372` method was extracted verbatim into
  a minimal field holder and compiled against those real classes. Its loaded
  and unloaded paths and stat codec passed. This is additional signature/wiring
  validation, not a full Android/service build.
- The integrated menu tests passed **13 tests**, including nine new methods and
  four retained methods. A fresh process confirmed that unknown reads do not
  initialize the menu and sixteen first readers see one complete publication.

## Scoped allocation measurement

A local JVM experiment compared ten complete old and new episode captures and
encodes, including the new freeze work: 2,000 grades with three contributions,
1,000 pending decisions and 3,000 observations. Both parsed JSON results were
schema-equivalent before measurement. The old path allocated **295,743,520
bytes**; the new path allocated **82,935,712 bytes**, about **72% less** for this
workload. This does not measure Android process GC, discovery latency, fill
frequency or trading returns. Numeric text can contain an explicit `.0` where
the older writer omitted it; parsed values and the restore result are identical.

Full Android compilation, exact-source CI/runtime acceptance and a new phone
capture remain separate evidence. The user's 9307 allocation and decision-time
failures are not marked operationally resolved by these local tests.
