# A11 Metals LIVE unified scorer
Baseline f27c980. Metals previously called PerpsUnifiedScorerBridge.recordClose before requesting
its LIVE close. A mark-based win/loss could consume the symbol's snapshot on a failed close, or
could train on another same-symbol PAPER or LIVE entry. Entry and close now select the same
position-and-mode snapshot while the snapshot's scorer mint remains the original symbol key.

Only a newly applied Markets canonical terminal mutation with a nonblank signature, an exact
negative receipt delta for the opening mint's remaining quantity, and a same-identity terminal row
can supply the unified scorer. This is deliberately stronger than the existing general Markets
close acceptance. After-cost whole-position P&L is used, including prior proceeds and recorded
fees. Pending closes retain the snapshot; a terminal locally accepted close without learning proof
discards it without grading. PAPER keeps its existing percentage after the existing accepted paper
terminal path; no hypothetical LIVE fallback. Venue request, general booking, exposure and risk
are unchanged. No retroactive repair or live confirmation.

The host tests execute the actual witness/economics functions with exact extracted position shape
and inspect the production handoff. They do not exercise Android, the network, or confirm receipt
availability for actual routes. Strict quantity equality intentionally leaves cases lacking exact
input delta ungraded. Other separate Metals outcome consumers (FluidLearningAI/breaker, secondary
pattern/education and trade projections) still use mark-derived economics. Further review is
needed before changing risk input or authority. Native exact snapshots remain in memory only.
