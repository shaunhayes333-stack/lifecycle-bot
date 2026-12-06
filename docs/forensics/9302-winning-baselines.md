# 9302: Retain successful behavior and private evidence

Ten successful exported live positions are retained in an unmodified private evidence corpus, with full case-sensitive mint, lane, position ID, source lines, admission/fill/close timestamps, entry cost and realized net. The source bank was recovered only from complete ZIP entries whose CRC and decompressed lengths matched. Original financial records are preserved with the operator; this public repository contains normalized, non-identifying regression cases.

Public fixture: [`winning_positions.json`](../../lifecycle_apk/app/src/test/resources/aate9302/winning_positions.json). Test: `Aate9302WinningBaselineTest`. The fixture records the SHA-256 of its unmodified private source corpus.

## Preserved cases

Each identity is synthetic. Entry cost is scaled to one unit and net proceeds use the same scale, preserving the return. All event clocks are shifted around a synthetic epoch while retaining their ordering and intervals. The following values are retained application accounting results, not new chain verification or estimates of strategy profitability.

| Case | Lane | Retained return |
| --- | --- | ---: |
| 01 | SHITCOIN | +385.293% |
| 02 | MOONSHOT | +190.151% |
| 03 | CORE | +77.581% |
| 04 | EXPRESS | +75.355% |
| 05 | MOONSHOT | +54.098% |
| 06 | MOONSHOT | +34.597% |
| 07 | CASHGEN | +38.674% |
| 08 | EXPRESS | +45.824% |
| 09 | CORE | +32.081% |
| 10 | EXPRESS | +35.058% |

## Behavioral contracts

The tests execute production `RealizedReturn8163`. They preserve the sign and magnitude of a successful return, including large gains; prevent a later forward label from overwriting realized accounting; and reject attempts to manufacture a historical win when cost is absent or current net is negative. Distinct positions keep distinct case identities. The original corpus deduplicated by full position ID and merged timestamped events, without combining re-entries.

The retained successful admission paths include `NATIVE_QUALIFIED_ADMIT_8259`, `EDGE_MODEL_PROVEN_8537` and `SPECIFIC_EDGE_PROVEN_8136`. Separate native-admission regressions exercise current complete synthetic candidate facts and the actual grade producer/downstream role caller. The established positive-forecast path for supported desks is preserved. The current native path can answer classified pooled records without requiring a prior win on a first entry. Exact safety, data, setup identity and execution economics remain binding.

## Evidence limits

Eight retained positions lack a nearby pre-fill feature snapshot. Two have earlier same-mint/same-lane snapshots, but neither snapshot is certified as the final elected entry state. The fixture preserves their relative clocks and incomplete-evidence flag. Later labels remain separate. A label cost estimate is not a final executor quote, and dataset fillability is not a wallet fill.

The original ten cases were selected from positive exported positions for coverage; they are not a random or representative sample. Raw partial-sale receipts and signatures are incomplete, so independently reconciled fees, partials and realized account growth cannot be inferred. The accounting test is not an end-to-end old-versus-new execution replay.

The operator's reported historical600% and1100% wins remain part of the investigation. The current retained corpus does not identify the exact1100% position. Older reports and profitable source baselines are being used to check preserved entry/exit contracts; another large percentage, a partial-sale percentage or a later chart peak must not be substituted for that exact trade.
