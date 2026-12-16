# A12: Metals PAPER terminal ownership

Base 5744eec. The Metals opening path stamps PAPER with lane METALS and asset class METAL.
The closing path previously checked only position ID, mint and PAPER in the canonical reducer.
An eligible same-ID, same-symbol foreign lane or asset class could therefore reach settlement.
If close was rejected, the separate ID-only already-terminal check could instead remove both
local maps based on a foreign finished PAPER row.

Metals now opts into a typed canonical close guard for exact ID, mint, mode, lane and asset class.
It checks under the paper transaction lock, before eligibility side effects or settlement, and
again against the row returned by eligibility. Already-terminal cleanup requires exact same owner,
zero remaining quantity, and existing CLOSED/retired semantics, then removes only the captured
projection. Unknown ownership and legacy mismatched classifications remain unreconciled; this
does not guess or reclassify legacy rows. Exact positive ownership retains existing reducer,
sizing, open and exit economics. Unrelated callers have no default behavior change.

Offline fixtures compile the unmodified production close pre-reducer prefix with deterministic
canonical lookup adapters; they exercise foreign/missing proof and eligibility for the exact
positive case. The full reducer/Android restoration are not exercised. JUnit also checks exact
owner evidence and the actual call-site guards. Forex, Commodities, Stocks, Perps, Metals partials
and post-confirmation/live provenance remain open. In particular the Metals LIVE unified scorer
runs before close proof and the final side effects use mark-derived economics; this patch does
not change that.
