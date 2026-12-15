# A11 Forex LIVE unified scorer
Base e4bd4fd. The Forex trader fed the mark return to the unified scorer before calling
the real close. The symbol-keyed snapshot could be overwritten by another lot or book.
This change is Forex only: exact position/book key for the scorer's snapshot while the
original scorer asset key remains unchanged. Require an applied terminal mutation, same
LIVE Forex identity and entry ancestry, a signature, and the receipt's negative mint
delta matching the full residual quantity and booked proceeds before grading exact
whole-position return after recorded fees. Missing, foreign, partial and duplicate
receipts cannot train. A failed or pending close keeps the snapshot for later proof;
an accepted close with insufficient learning evidence does not get a fallback grade.
The EURUSD fixture uses the current registry identity; no live provider acceptance or
actual route result was verified. Existing order, risk, sale economics and other
learning outputs are untouched. PAPER still uses its existing locally computed
percentage after accepted PAPER terminal settlement, in a separate scoped snapshot.
Other traders and Forex secondary sinks remain open. Local host controls exercise the
production witness and economy code with a position fixture, and inspect the real handoff;
the Android integrated flow is untested.
