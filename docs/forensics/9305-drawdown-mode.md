# 5.0.9305 — isolate LIVE drawdown evidence from PAPER exploration

## Reproduced producer/consumer defect

At predecessor `e96851e9eaf01694aa92ef96657fa392f0583a3b`, native EXPRESS calls
`SpecialistInputParity8527.express8527` → `ShitCoinExpress.evaluate` →
`DrawdownCircuitAI.getAggression`. The resulting multiplier shapes the proposed
position size before the existing cap. Modern scoring also consumes the circuit;
the CLASSIC drawdown layer is shadow learning. This is an active input, not just
a diagnostic label.

The old circuit selected the last 300 canonical sell-like rows across all modes,
then the last 120 decisive rows. It cached that result for five seconds without
a mode key. One shared balance history compared PAPER and LIVE bankrolls, while
blended lifetime sell counts controlled the 5,000-count maturity clamp and the
learning feature. This contradicts the existing 7706 rule that PAPER exploration
does not measure the LIVE book. The 7205 journal documentation also specifically
identified this circuit's partial-rung maturity denominator; 3984 provides the
existing LIVE terminal-position maturity authority.

A controlled harness compiled the unchanged production class, with journal,
logging and learned-bias boundaries supplied explicitly. It reproduced:

| Controlled change | Before repair |
|---|---|
| Keep the same 20 LIVE winners, append only 300 PAPER losses | Aggression 1.0 / score 0 became 0.25 / score −20 |
| Keep the same rows, change blended lifetime count 4,999 → 5,000 | Aggression 0.70 / score −4 became 0.25 / score −20 |
| Prime a PAPER loss cache, switch immediately to LIVE with a LIVE-winning reader | PAPER's 0.25 survived until the cache was cleared; fresh LIVE was 1.0 |
| Record LIVE balance 1, PAPER balance 100 sixty times, then LIVE balance 1 | Shared history produced 0.25; an unchanged isolated LIVE 1 → 1 book produced 1.0 |

These are deterministic source counterexamples, not reconstructed user trades.
The supplied 9301 per-mint record has not been joined to this defect, and no
particular missed winner or change in actual fill volume is attributed to it.

## Repair and preserved policy

`DrawdownMode9305` holds exactly two mode books. Each retains its own balance
history and journal cache, including its own stale-on-error journal fallback.
Switching modes neither merges nor deletes either history. The two existing
BotService balance producers pass their captured `cfg.paperMode`, so a later
global mode change cannot relabel the balance observation.

LIVE journal selection filters for `mode=live` before taking the 300-row tail.
The 120-decisive-row window, +0.5%/−2% classification, win rate, profit factor,
streak and drawdown calculations are unchanged. Canonical profitable partial
sells remain in this journal population. PAPER keeps its previous blended
journal population and lifetime-count policy.

LIVE maturity uses `LiveMaturityAuthority.liveTerminalCloseCount()`, separately
from the journal's sell-event population. A profitable partial remains a real
cash/return observation; multiple rungs do not create multiple completed
positions for maturity. The numerical 5,000 threshold, 0.70 floor, score bands,
EXPRESS size multipliers, balance drawdown bands, 60/120-sample bootstrap windows
and their 0.50/0.60 floors are unchanged. No accounting row, historical winner,
route, safety, affordability, cost or execution check is removed or weakened.

The existing LIVE maturity reader is a bounded clean terminal-row view of the
in-memory journal, not a newly established durable lifetime archive. Its default
limit is 10,000 terminal rows, and older source rows can be absent from the
journal's retained corpus. The authority itself returns zero on its internal
read failure; this repair preserves that API behavior and does not claim to
distinguish that result from an empty returned population. No new database read,
durable counter or history migration is introduced.

## Cache, concurrency and diagnostic identity

LIVE journal evidence and LIVE maturity reuse require the same existing
`journalRevision7343()` and the existing five-second bound. This includes a
successfully computed journal result with fewer than 20 decisive observations.
Without that explicit empty-result cache, correcting the mode filter could turn
a PAPER-heavy cached book into a thin LIVE book that revalidates all history on
every candidate. New, edited, loaded or cleared rows invalidate reuse through
the existing revision. A revision change during a provider read prevents that
result from being published under the earlier revision.

A thrown provider call does not publish a successful empty journal or maturity
cache. Journal fallback can only use the same mode's last result. This exception
handling does not add a stronger error signal to APIs that already return empty
data or zero internally, including the maturity authority described above.
PAPER retains its existing nonempty five-second journal reuse and fresh lifetime
read; its no-data warming behavior remains unchanged.

Each mode has a separate refresh lock. Cache eligibility is checked again after
claiming it, so simultaneous first readers share successful journal validation
and LIVE maturity work. The refresh locks are distinct from balance locks. No
provider, journal validation or clean-terminal calculation runs under a balance
lock, and no code acquires both modes' refresh locks. There is no new worker or
retry queue. The focused test blocks the provider while confirming that balance
observations still complete, then releases 16 readers and requires one journal
read and one maturity read. Existing provider/validator paths were reviewed for
a callback into the circuit; no new reverse lock dependency was identified.

Each public drawdown read captures `RuntimeModeAuthority` once. A score reuses
one read for aggression, the maturity feature and its diagnostic, even if mode
changes during a provider call. `diagnosticLine` names the captured mode and
either `LIVE_TERMINAL_CLOSES` or `BLENDED_LIFETIME_SELLS`, with the returned count.
Formatting that already captured diagnostic does not read history again.

## Validation scope

The new committed `Aate9305DrawdownModeTest` contains 14 focused tests. They
exercise the production mode state and aggression/maturity functions with
controlled providers: unchanged LIVE winners, genuine LIVE losses, preserved
PAPER behavior, mode/cache/error isolation, partial-sale evidence, canonical
maturity, balance switches, exact numerical boundaries, four-hour expiry,
computed-empty reuse, revision/clear invalidation, concurrent first readers and
the production caller wiring. The existing Golden Tape journal contract follows
the moved calculation into its helper while retaining its assertions.

Additional actual-object comparisons compile the complete production
`DrawdownCircuitAI`, `DrawdownMode9305`, `RuntimeModeAuthority` and
`LiveMaturityAuthority`. They repeat the four pre-fix examples and force a mode
change inside the provider to verify coherent score/features/diagnostic mode.
Journal storage, logging and learned-bias boundaries are controlled; these tests
do not claim to replay an entire historical strategy or verify chain receipts.

Android compilation, the integrated regression suites, exact-source runtime
acceptance and fresh phone observations remain separate requirements. Local
tests cannot establish restored live volume, profit or overall GC improvement.
