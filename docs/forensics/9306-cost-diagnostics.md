# 5.0.9306 — keep cost receipts with their quote and format them only when read

The exact 9304 PAPER runtime passed execution/accounting acceptance but retained severe GC pressure. Its pre-restart
report sampled `NetEdge8030.fixed8949` on 2.5% of running stacks and `breakdown8169` on 0.6%. Those marginal CPU samples
do not measure allocated bytes or prove a whole-session causal share. Source tracing nevertheless identified unnecessary
work: every numeric `costPct8030` read built the complete formatted cost receipt, even when no caller consumed it.

## Reproduced correctness defects

An executable harness used the unchanged production `costPct8030`, `componentsPct8151`, `breakdown8169`, `fixed8949`
and round-trip suffix methods. Providers were controlled, and a scheduling hook paused a thread immediately after its
global diagnostic write. Thread LEFT calculated its own cost, published its breakdown and paused. Thread RIGHT then
published its own breakdown. LEFT resumed and populated its thread-local receipt by rereading the global string, so its
receipt named RIGHT's lane, ticket and depth. The numeric cost itself remained LEFT's value. The scalar entry-cost wrapper
had the same global-read pattern for the last entry diagnostic.

A failed component read exposed another receipt defect. The cost method cleared its thread-local component array, but
the formatter then fell back to the global array from a previous successful quote. Its result labelled an unknown
decomposition with the prior quote's venue, route and fixed-leg values. This could misdescribe the evidence for a refusal;
the numeric fallback cost was already independent of that formatter.

These are controlled method-level counterexamples. They do not attribute a named owner-phone refusal or lost profit to
the defects. The scheduler hook changes execution timing at a publication boundary, not the cost arithmetic.

## Repair

`CostDiagnostic9306` represents one quote's captured diagnostic facts. The cost method copies its own component array
and captures the slippage-measurement flag while calculating the quote, then publishes that same local diagnostic object
to the global last-quote slot and its thread-local slot. It never rereads the global slot to establish thread ownership.
The scalar entry-cost wrapper also takes its own thread-local object. A failed component read retains unknown component
values rather than another quote's successful array.

Formatting is deferred until a diagnostic consumer reads the object. A successful render is shared by concurrent readers
and retained once. The captured producer is then released. A throwing render cannot publish an empty or different quote;
the same producer remains available for a later read. The deferred render only formats captured facts and constants. In
particular, the round-trip suffix accepts the slippage-measurement state captured at calculation, so reading the receipt
later cannot relabel that quote using subsequently measured fills.

The existing public string-returning APIs remain string-returning. `entryCost8209` still returns a complete synchronous
receipt with its candidate or preview size authority. Status/report readers still receive the last complete diagnostic.
Only scalar callers that never inspect a receipt avoid the decimal and string work.

No cost, size, fee, rent, impact, slippage, margin, expected-move, exit or affordability calculation changes. The existing
rounding and successful diagnostic text are unchanged. There is no quote-value cache, history deletion, new worker,
timing bucket or relaxation of the final executable-cost check. Retained state is limited to the latest global/entry
objects and the latest object per existing worker thread, as with the prior thread-local strings.

## Validation

Seven committed focused tests cover deferred rendering, one render across sixteen concurrent readers, visible render
failure and retry, a retained quote's lane/ticket after another quote, concurrent candidate receipts, captured slippage
measurement and the production publication wiring. The prior virtual-depth source assertion follows the deferred receipt
while retaining its checks that impact uses virtual depth and fees use real liquidity.

The paired method harness repeats the publication schedule after repair: LEFT receives LEFT's receipt, RIGHT receives
RIGHT's, and failed components remain unknown. It also changes the measurement provider after calculation and before
rendering; the retained receipt still describes the earlier state. The control cost remains 3.7%, and its successful
formatted receipt is identical before and after.

After 3,000 warm-up calls, 10,000 numeric quotes with no diagnostic consumer allocated 81,679,768 JVM thread bytes before
and 2,560,344 after: approximately **8,168 → 256 bytes per quote**. These are controlled per-method JVM allocation
measurements with provider boundaries supplied explicitly. They are not Android allocation totals, on-phone GC results,
latency improvements, fills or profit. Exact-release Android regression and runtime acceptance remain separate gates.
