# 9316: confirmed warm holdings and truthful dataset replay

## Source and capture boundaries

This continuation starts from accepted `5.0.9315`, commit `d568a004e5d5ddb61eb3734f2868c0cc1ce42c14`, tree `2f6c24657b8c40c13242f236bc6f81130dfc4bfe`. The new phone report identifies that build and was captured on 7 December 2026 at 13:33:50.745 Australia/Brisbane, at 2,573 seconds uptime. It is separate from the 04:39 9309 baseline and from emulator reports. The new journal's seven current-session LIVE rows reconcile to the report by position and transaction signature. Earlier rows in the same export remain historical; the pasted journal ends mid-row and is not a complete accounting population.

Input identities, without republishing the private diagnostics:

| Input | Bytes | SHA-256 |
| --- | ---: | --- |
| `aate_pipeline_20261207_133352_893.txt` | 555,181 | `96c7b29eb5ab270e12a70636efcbb551ce510191018150b11de4d20244a58d41` |
| `aate_edge_dataset_8537_1796614437355.jsonl.gz` | 16,759,407 | `43dd04b37d82276ec5da17d3dbfa7336a0b96244aac6e71bc0c4a5c0fc29a7c5` |

The phone still reports 72% cumulative blocking GC and 2,885 MB/min cumulative allocation; its latest interval reports 72% and 3,405 MB/min over 75 seconds. The 511/512 MB header observation, later lower heap readings and lifetime peak are different measurements. The embedded heap map was captured on 9309 at 05:06:44 and must not be attributed to this 9315 process. Process allocation recorded over a job's elapsed interval is an upper bound, not that job's own allocation. The two-window own-thread meter separately identifies substantial native-core, tail, Toolkit and labeler allocation. No single leaf's causal share of the phone's GC has been established.

## N26: the close lease repeats an already satisfied balance read

`Executor.requestSellCore7948` already accepts a current proven holding in `preSellGuard`, but its later non-emergency check, after acquiring `CloseLease`, calls `SellAmountAuthority.resolve` again solely to ask whether the result is a conclusive zero. That call performs another whole-wallet read even when the same mint still has a fresh, nonfrozen, unspent proven holding. It occupies the close lease before `doSell` and `liveSell`.

The current PBTC stale-flat sale records 12,843 ms from decision to call, followed by 4,180 ms to send and 3,253 ms to confirmation. The report's independently defined stop-latency spine records about 13,061 ms in BALANCE after CLOSE_LEASE and 11 ms in the queue. These observations are compatible with the confirmed redundant-read path. They do not identify the exact network call responsible for every millisecond, and they do not prove that this is OPSEC's historical protective-exit cause. Current LAURA and SCHROD exits each record an 8 ms decision-to-call interval; this capture contains no finalized hard/catastrophic exit that can close the original protective-exit acceptance item.

### Repair in the existing owners

`SellAmountAuthority.isConfirmedZeroForExit` answers only the zero question. It uses the existing warm-holding proof authority, re-evaluated after lease acquisition. If that proof is unavailable, it retains the original wallet read and original distinction between `Zero` and `Unknown`. The existing `resolveForExit` shares the same warm-holding helper. No new cache, quantity authority, risk rule or fallback policy is introduced.

The zero check must not call full `resolveForExit`: that resolver may consume a one-shot ready proof or resolve fallback amounts that the later execution owner still needs. Rechecking proof freshness inside the lease also avoids reusing an earlier guard result after a signed spend, expiry or freeze. Emergency exits retain their existing bypass and proof ordering. A confirmed zero still releases the lease and returns `ALREADY_CLOSED`; unknown remains unknown.

`Aate9316WarmExitProofTest` adds ten methods on the actual authority, with the wallet transport mocked. They cover a current holding, absent/expired/future proof, a spend after the earlier guard, unresolved sells, a subsequently frozen account, failed/empty/missing-mint reads, retained one-shot proof, fresh post-partial remainder, emergency ordering, missing wallet and the real Executor's after-lease wiring. Production and test modules compile separately in the host witness. The frozen original owner fails exactly the two no-redundant-read controls for a current holding and a post-partial remainder; the repaired owner passes all ten. The harness uses explicit Android/service adapters and is not the Android release suite.

## N27: nested recipes defeated the refusal shortcut

`EdgeModel8537.refusedUnparsed8863` was designed to avoid building a JSON object for a row that the learner will certainly refuse. Its unfilled shortcut required the line to contain no nested object. Current writer rows all carry nested frozen recipes, so post-epoch `fill=false` rows were fully parsed before being refused.

The repair keeps the existing conservative first-field timestamp recognition and uses a bounded strict text walk only for a candidate refusal. It identifies root `t` and `fill`, distinguishes nested values and string payloads, and validates the JSON shape without creating a JSON tree. Escaped root keys, duplicate relevant keys, unsupported syntax, malformed/trailing input or nesting beyond 32 fall back to the existing parser. The ordinary parser and `replayAccept8642` remain authoritative. Unknown input is never newly refused by this optimization.

### Independent corpus and allocation checks

The compressed input contains 54,679 valid rows and 128,137,101 decoded bytes. At the report's learning epoch, `1796482363785`, the original prefilter skips 4,259 rows and parses 50,420. The repaired prefilter skips 15,455 and parses 39,224, avoiding 11,196 additional JSON constructions. There are zero false refusals under the independent root-field oracle and the ordered retained-row hash is unchanged. The 39,224 rows are retained for ordinary parsing; this count does not assert that every row passes all later learning guards.

The independent probe compiles the frozen and repaired production prefilter against real `org.json` 20250517 on JDK 21. After warmup, each of three measured passes records 2,057,983,768 versus 1,603,211,016 allocated bytes for the filtering-plus-JSON-body scope: 454,772,752 fewer bytes, or 22.10%. GZIP and line I/O are outside that measurement. This is not an ART measurement, an invocation-frequency measurement or a 22.10% prediction for total phone allocation/GC.

An independent 1,307-case adversarial set, exercised in both consumer modes, records 2,614 checks with no false refusal or unsupported-input overreach. `Aate9316DatasetPrefilterTest` adds twelve methods, including actual writer records, nested/string lookalikes, malformed and nonstandard input, duplicate/escaped root keys, depth bounds, legacy timestamp boundaries and the actual replay consumer's accepted order. The host extraction compiles actual owning methods and uses explicit platform, epoch-loading and unrelated-coordination adapters; its CORE fixture uses a fixed 15-minute horizon. All twelve pass. Exact Android integration remains required.

## N28: restart coverage must retain unfilled admissions

`seedAgeProof9005` previously applied the general filled-only shortcut before its explicit 9006 branch for admitted but unfilled observations. Flat records were skipped while nested current records happened to survive. Restart coverage therefore depended on JSON shape. Extending the general shortcut without repairing this consumer would discard 1,384 admitted-unfilled observations from this input.

Age replay now calls the same prefilter with `requireFilled=false`, then applies the authoritative parsed epoch check before the admitted/fill branch. The parsed epoch guard also covers old unfilled records with noncanonical field order or time representation. Existing AgeProof formulas, thresholds and return accounting are unchanged. An admitted unfilled observation affects coverage; it does not become a made-up return or loss.

In a fixture with three filled admissions, one flat unfilled admission and one nested unfilled admission, the actual frozen seed reports 25% unpriced while warm accounting reports 40%. The repaired seed also reports 40%. Additional checks retain the epoch boundary and exclude old or unadmitted observations. On the supplied corpus, all 11,196 current unfilled rows, including all 1,384 admitted-unfilled rows, survive coverage mode. The latter original row strings retain ordered SHA-256 `a0a9d40089f706e29e72c7e5ac0c5260095064bea9128a9f95e02f92f9910487`.

## Remaining evidence and preserved contracts

ASTEROID's 20.252-second decision-to-confirm interval includes 18.499 seconds after executor entry and before the recorded send. Its `TOKEN_MAP_START` and `TOKEN_MAP_OK` are both at +7.9 seconds: that first delay is before mapping, not evidence that the mapping call took 7.9 seconds. A later failed-buy economics row lacks the attempt identity needed to join it unambiguously to this successful signed lot. Preserve that uncertainty and the sealed impact limit. No entry safety gate is loosened by this release.

The dataset's `fill=true` values are modeled fillability labels, not 41,983 actual live trades. The three repeated row identities differ only in label-observation time and are unfilled/refused. String `"NaN"` stop sentinels are allowed by the frozen-recipe contract; they are not numeric JSON corruption. Legacy and new 9308 completion-basis path labels remain separate. A timestamp cohort is not an explicit per-row build provenance tag.

Preserve HZaq's actual buy, two partials and final sale: recorded basis 0.051700 SOL and proceeds 0.069870400 SOL, about +35.14584% before any separately charged costs. Its canonical after-cost fixture remains separate from that gross-basis result. Preserve the historical OPSEC broad pre-executor interval, FOLD's within-execution/retry failure pattern, the original armed deadlines, immutable lot/attempt identities and distinct quote, mapping and safety-proof failures. Preserve all prior application tests, historical identity mappings and the unchanged 30 locked rules.

These three repairs extend the complete register to 115 current IDs and 47 historical numbered rows. They do not close sustained GC, phone latency, original missed armed windows, every historical learning item or economic acceptance. Release acceptance requires the delivering commit's required/full Android tests, historical comparison, signing, signed API35 upgrade, independent runtime smoke and accepted-publication gate. A fresh owner-phone capture is required for operational claims.
