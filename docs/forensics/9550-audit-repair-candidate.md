# 5.0.9550 audit repair candidate

Candidate for validation on exact 9549 parent. See the [rolling closure index](aate-audit-closure-index.md). This is neither full audit closure nor evidence of a profitable live edge.

- **A07:** Moonshot's stop reads use the actual held position, trading book and lot when known. Shared market ticks update marks in both books without mutating their stops.
- **A09, partial:** LIVE perps entry quota and loss checks no longer read mixed PAPER/LIVE counters. Twenty-nine and thirty live opens and the 15% loss boundary are tested. Existing counters that cannot distinguish the books are not assumed to be zero live loss; new automated live entries fail closed until the next UTC day. Existing closes are not gated. Manual-entry parity, history UI, and durable restart-after-crash replay are still open.
- **A13:** The amount planner's cached balance observation cannot survive a generation change during read. The existing retry and execution guards are unchanged.
- **A15/A16, partial:** Historically graded returns can still guide research and setup consideration; those values no longer supply missing live gross or waive a failed live cost check in the affected admission path. Unknown live moves remain unknown. A supported current-mint move and the existing early-launch rule remain available.
- **A17, partial:** CASHGEN keeps book-local sub-centi-SOL P&L through save and restore. Earlier coarse values are imported once at their existing precision. Exact amounts cannot raise the prior compounding allowance. Existing loss protection may bind on a loss previously lost to rounding. BLUECHIP and SHITCOIN still need separate migration coverage.
- **A29, partial:** Sizing's unsealed gross comes from the mint and is evaluated at the intended ticket's modeled cost; sealed admission gross stays authoritative. Historical evidence continues to bound Kelly weight. Latency impact of the extra fallback read and original lane capital/probe behavior require comparison.
- **A33, partial:** Accepted feature revisions and refreshed admission semantics change the verdict cache key, without copying diagnostic trace text. Separate rescue-slot ranking, performance and runtime verifier remain open.

No live trade was placed and no threshold or route was increased. No confirmed APK or post-build handset evidence yet. A31's hard-cap variant is withheld because offline boundary cases removed viable entries; A02 and A04 await immutable attempt and lot ownership across the whole native management pipeline.
