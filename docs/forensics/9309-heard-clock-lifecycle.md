# 9309: one heard-clock lifecycle per mint

The heard-to-first-decision clock had separate check, removal and terminal
publication operations. Two concurrent lane callbacks could both pass the
terminal check: one removed the PRINT clock, while the other invented a second
WATCHLIST fallback before either published the resolved state. A controlled test
of the complete pre-change production class recorded two heard records and two
first decisions for one registered PRINT mint.

Two related interleavings used the same gap. A feed could install a new open
clock while the first decision was publishing, leaving the mint both resolved
and waiting. Expiry could remove the open entry while a lane callback took the
WATCHLIST fallback, so the same mint contributed both a NEVER marker and a
completed duration. The production callers cross threads: feed callbacks,
entry/native evaluation, FDG side effects and report-triggered sweeps do not
share one clock lock. The native/sheet publication guard alone does not cover
these other callers.

These are clock bookkeeping defects. The tests do not establish how many of a
captured report's waiting coins were affected, nor prove that a particular LIVE
trade was missed. The previously observed waiting population must not be
reclassified wholesale from this counterexample.

## Preserved behavior and ownership

Hearing, first decision and expiry now transition through the existing open
map's per-mint `compute` operation. Only map, counter and bounded timing-ring
work occurs in that transition. Coin-grade persistence, sweep iteration and
nudge callbacks remain outside it. There is no global scan lock and no provider
or database call while holding a mint transition.

The first accepted callback owns the clock, even if a later callback supplies an
earlier source timestamp. The existing source timestamp is preserved; it is not
replaced by a fabricated physical completion time. A decision without a usable
heard/watchlist time still resolves the mint without adding a timed duration.
An expiry that wins remains NEVER when a later lane callback arrives. A decision
that wins cannot subsequently become expired.

The five-second target, ten-minute expiry, source attribution, ring and map
capacities, pruning windows and nudge policy are unchanged. A nudge still has
its existing one-attempt marker, including when its callback throws. Neither
the repair nor the diagnostic read changes trading eligibility, sizing, exits
or learning authority.

## Waiting identities without another history store

`CoinGrades9286` already stores full-mint HEARD rows with their exact first-heard
timestamp and source. The full manual coin-grade export retains them. Those
rows alone cannot reconstruct the current open map: the clock stops before
the forward labeler can refuse an unpriced observation, while the permanent
OBSERVATION row is emitted later. Launch-hour decision rows additionally require
a known birth within the first hour. Absence of either later row is therefore
not proof that the clock is still waiting.

Automatic diagnostics now project the existing open map directly. They emit at
most 256 `waiting_undecided` rows older than the existing target. Each row keeps
the complete case-sensitive mint, immutable heard source and timestamp, age at
the sample's start, and the existing nudge marker. Lane, mode, setup and candidate
version are null because this clock does not own them. The runtime mode in the
capture header is context for the process, not proof of a mint's LIVE eligibility.

The read is a **weak, non-atomic concurrent-map prefix**, not an oldest-first
sample or a complete census. It checks the live entry identity opportunistically
and omits entries already changed or resolved at that check. A decision may
still follow any successful read. Metadata names the selection order, both
approximate open sizes, inspected count, `waitingPastTargetInInspected`, changed
identities, selected count and stop reason. Inspected count is never presented
as all open entries. Even iterator exhaustion can miss a concurrent insertion:
uninspected entries remain possible, while `iteratorStoppedEarly` separately
reports a row/scan/time stop. An open entry past ten minutes is marked as past the expiry
threshold; the read does not sweep it or claim that a NEVER marker was published.
Exact identities of already expired NEVER records are not invented from the
resolved map.

Preparation uses the caller's existing two-second capture deadline and a
25-millisecond sub-budget, checked between entries, with an additional hard
20,000-entry scan limit. It does not copy or sort the full map, acquire a map bin
lock, flush the grade writer, scan SQLite, dispatch a nudge or mutate the clock.
Scheduling and GC can delay a thread, so the recorded start/end times retain
the actual read interval; the budget is not a real-time guarantee.

The existing 384 KiB uncompressed ceiling and atomic compressed-file save still
apply. Waiting metadata/rows precede the episode rows so that an oversized
episode sample cannot hide every undecided identity. Complete rows are omitted
at the byte ceiling, and the footer separately counts selected and written
waiting rows. The reader checks that written count when present and retains the
partial-sample metadata. Old captures without this projection remain readable.
No new persistent store or remote destination is added.

## Validation and limits

The focused JVM suite compiles the actual complete clock. Controlled contention
on its real terminal map reproduces concurrent decisions, feed reopening,
untimed resolution and both expiry/decision orders. Tests also retain the first
accepted source time, preserve callback-failure behavior, verify scan/row/time
bounds, omit changed iterator identities and prove the projection does not wait
for a held clock transition. Four existing clock test methods are run verbatim
alongside those regressions. The unrelated coin-grade persistence callback is
the only clock boundary replaced in this local harness.

The diagnostic tests compile the actual payload and episode recorder, retain all
earlier diagnostic cases, and verify null trading identity, explicit nudge
uncertainty and complete-row byte omissions. Python reader tests preserve full
mint case and reject a mismatched waiting-row completion receipt. These local
tests establish the state and export contracts; Android compilation and the
unchanged runtime/device gates still need to run for the eventual source commit.
