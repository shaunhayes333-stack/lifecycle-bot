# A29: Missing same-mint gross must not compound from cohort weight

Baseline: exact 5.0.9562, `423897fb97bdbde9c82c2bc210b9984d7e9b00e6`. Original
[A29 closure row](aate-audit-closure-index.md) remains **partial**. Separate from
post-seal economics and setup-selection authority. 9563's staged fill changes
do not alter this runtime input producer.

`LiveRiskPolicy7807.runtimeInputs` already resolves gross from the exact LIVE
mint/lane/generation receipt or independently reprices that mint at the requested
size. Before this repair, a missing gross (`NaN`) still carried a positive
FDG or local historical Kelly fraction into `decide`. Its measured net guard
deliberately ignores unknown gross; `edgeKellyFrac8057` could enlarge the stake
and be eligible for the mature-live drawdown waiver. The existing isolated
risk fixture `Aate8153SizingTest.kellyIsSizedOnTheNetEdgeAtTheSealedSize`
documents this direct-input control: unmeasured gross, 0.2281 SOL equity,
0.02892 SOL proposal and 0.20 Kelly fraction opens at 0.04562 SOL when other
caps permit. That control bypasses runtime input construction by design.

The runtime input now drops the Kelly fraction, record and compounding ceiling
when current gross is not finite and positive. A plan may still obtain ordinary
base sizing where already allowed; the patch does not set a new admission veto
or change any size, wallet or quote limit. Current positive gross still allows
the existing constrained Kelly path and exact-cost logic. The FDG's preliminary
tier-derived wallet-share arithmetic is separate, and this patch does not make
all known-gross position sizes invariant to unrelated historical stats. That
remaining authority, exact integrated Android execution and handset evidence
are not closed.

Three host regressions passed using the exact extracted production eligibility
helper and source wiring, covering varied unrelated weight with unavailable
mint evidence, valid proof, malformed history input, and FDG-supplied vs
fallback Kelly inputs. This is not an Android build or a proof that an order
would have filled. No deployment or live action.
