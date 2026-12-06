# 5.0.9304 — reduce allocation in historical judgments and fee reads

The production-identical 9303 runtime run `47659946265`, commit
`6d05ca21f5143b974432b2d93e30b274acd4461d`, still showed heavy allocation and blocking GC. Its running-stack sample named
`LearningPnlSanitizer.inspectTrade8167` (4.1%), `StrategyTruthLedger.isRecoveryInventory` (2.7%) and
`Costs8369.typicalUltraFee8418` (2.3%) among the hot application methods. The toolkit sheet owned 16.3% of sampled running
stacks. Those samples identify useful repair targets; they do not measure each method's share of allocated bytes.

This follow-up changes only work whose result was discarded or whose temporary representation was unnecessary:

- Recovery detection tests the same seven markers in the same five uppercased fields. No marker contains the old `|`
  separator, so joining the fields is unnecessary. Unicode uppercase behavior remains intact. Restored wallet inventory
  remains excluded from strategy learning, while ordinary finalized winners retain their original classification.
- Silent percentage validation does not format contextual or numerical log strings when emission is disabled. The
  validator still returns the same numerical verdict and rejection reason. Its pure close-label read is performed only
  where its answer governs the result: trainable partial sells. Accounting partials retain their separate existing rule.
  Silent canonicalization still corrects the realized return first; it skips the label inspection whose only remaining
  effect is optional logging, since labels already preserve the original exit trigger.
- Ultra fee sampling reads the complete existing 30-minute, same-side population into an expandable primitive array.
  It preserves finite-value filtering, the five-sample minimum, inclusive time boundaries, median arithmetic and overflow
  behavior. The key/value traversal avoids one temporary map-entry object per quote. There is no new cache or time bucket.
- When this mint already has a fresh Ultra quote, the route-fee formula does not consume the typical Ultra fee; that
  unused median scan is skipped. The landed route share and current quote fees still feed the unchanged formula.

Six focused tests cover every recovery marker and field, Unicode cases, field boundaries, a synthetic finalized 1100%
winner shape, missing basis, an unproven inconsistent return, trainable versus accounting partials, fee sample counts,
window boundaries, nonfinite values, changed inputs, silent return correction and a map exceeding its ordinary capacity. The synthetic winner is a
regression case, not a claim that the original historical 1100% position has been identified.

The local run compiles the actual production methods, complete sanitizer and actual `Trade` definition. Logging is the
only adapted dependency; the full Android suite separately verifies integration. A warmed JVM allocation comparison
against the preceding source produced equal outputs and these per-call measurements:

| Operation | Previous bytes/call | New bytes/call |
|---|---:|---:|
| Recovery classification of an ordinary historical row | 704 | 72 |
| Silent accounting verdict | 472 | 104 |
| Silent inconsistent-basis rejection | 1,793 | 80 |
| Complete 1,024-quote Ultra median | 90,808 | 8,472 |

These are individual JVM calculations. They do not establish a whole-process allocation rate, Android GC improvement,
decision latency, live fill volume or profitability. Those require fresh runtime observations from the accepted APK.
